package dev.jdtech.jellyfin.architecture

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * R25 (#970, step 14 of ADR 0003). One sender of playback reports, as R16 holds the server switch
 * to one place. In production code:
 * 1. only the reports service, `PlaybackReporter` in `application.playback.service`, calls the
 *    report operations of the `PlaybackReports` role (`postPlaybackStart`, `postPlaybackProgress`,
 *    `postPlaybackStop`). The local player tells the service what happened, and Cast sends what its
 *    own decider returns through it (`sendDecidedStart`, `sendDecidedProgress`, `sendDecidedStop`),
 *    so a rule of the reports is not written twice;
 * 2. only `MediaRepositoryImpl`, which implements those operations over the server, and the server
 *    adapter (`server/jellyfin`) call the report operations of the server's playback port
 *    (`PlaybackPort.reportStart`, `reportProgress`, `reportStopped`), so nothing goes around the
 *    role. `testing` is not production code: it is a test dependency only (R8), and its contract
 *    suites call the port to test an adapter.
 *
 * A text check: a call or a function reference counts, a declaration (`fun postPlaybackStop(`, an
 * extension `fun PlaybackReports.postPlaybackStop(`, an `override`) does not, nor a comment. A
 * string is kept as it is, so a `//` inside `"https://…"` hides nothing after it. The port's names
 * are taken as the port's only when they are called on `playback` (`server.playback.reportStart(`)
 * or in a file that names `PlaybackPort`: `PlaybackReporter.reportStopped` and
 * `UserDataSyncPort.reportStopped` share the name. No baseline: it starts at zero.
 *
 * Until step 14, `CastPlayerControllerImpl` called the role's three operations itself.
 */
class ReportSenderTest {

    @Test
    fun `R25 only the reports service calls the report operations, and only the repository the port's`() {
        val files = ProjectTree.productionKotlinFiles
        listOf(SERVICE, REPOSITORY).forEach {
            assertTrue(it in files, "$it not found, so the rule looks at the wrong file")
        }
        assertEquals(
            OPERATIONS,
            reportCalls(files.getValue(SERVICE).readText()),
            "The reports service does not call every report operation, so the rule looks for " +
                "the wrong names",
        )
        assertEquals(
            PORT_OPERATIONS,
            portCalls(files.getValue(REPOSITORY).readText()),
            "The repository does not call every report operation of the port, so the rule looks " +
                "for the wrong names",
        )

        val violations = buildList {
            files
                .filterKeys { it != SERVICE }
                .mapValues { (_, file) -> reportCalls(file.readText()) }
                .filterValues { it.isNotEmpty() }
                .forEach { (path, names) ->
                    add(
                        "$path calls ${names.joinToString()}. Send playback reports through the " +
                            "reports service, PlaybackReporter: the local player through its " +
                            "events, a player that decides its reports itself (Cast) through " +
                            "sendDecidedStart, sendDecidedProgress and sendDecidedStop.",
                    )
                }
            files
                .filterKeys { path ->
                    path != REPOSITORY && PORT_CALLERS.none { path.startsWith("$it/") }
                }
                .mapValues { (_, file) -> portCalls(file.readText()) }
                .filterValues { it.isNotEmpty() }
                .forEach { (path, names) ->
                    add(
                        "$path calls ${names.joinToString()} of the playback port. Send playback " +
                            "reports through PlaybackReporter, which goes through the " +
                            "PlaybackReports role.",
                    )
                }
        }
        assertTrue(
            violations.isEmpty(),
            "One sender of playback reports (R25):\n" + violations.joinToString("\n"),
        )
    }

    /** The rule finds a call and a reference, and not a declaration, a comment or a longer name. */
    @Test
    fun `R25 finds each call in code only`() {
        val text =
            """
            // reports.postPlaybackStart(itemId, null, false) in a comment
            /** [PlaybackReports.postPlaybackStop] in KDoc. */
            override suspend fun postPlaybackStart(itemId: ItemId, positionTicks: Long?, t: Boolean) {}
            suspend fun postPlaybackStop(
                itemId: ItemId,
                positionTicks: Long,
                playedPercentage: Int?,
            ) {}
            val a = playbackReports.postPlaybackProgress(itemId, 0L, false, false)
            val b = postPlaybackProgressLater(itemId)
            """
                .trimIndent()

        assertEquals(listOf("postPlaybackProgress"), reportCalls(text))
        assertEquals(
            listOf("postPlaybackStart", "postPlaybackStop"),
            reportCalls(
                "scope.launch { repository.postPlaybackStop(id, 0L, null) }\n" +
                    "val send = reports::postPlaybackStart\n" +
                    "postPlaybackStop (id, 0L, 1)",
            ),
        )
        assertEquals(emptyList(), reportCalls("override suspend fun  postPlaybackStop(i: ItemId)"))
        // An extension is a declaration too, with or without type parameters.
        assertEquals(
            emptyList(),
            reportCalls(
                "suspend fun PlaybackReports.postPlaybackStop(i: ItemId) {}\n" +
                    "fun <T> Box<T>.postPlaybackStart() {}\n" +
                    "fun dev.jdtech.Reports?.postPlaybackProgress() {}",
            ),
        )
        // A `//` inside a string starts no comment: the call after it on the line counts.
        assertEquals(
            listOf("postPlaybackStop"),
            reportCalls("""val u = "https://x"; reports.postPlaybackStop(id, 0L, null)"""),
        )
    }

    /** The port's names count when they are called on the port, and not the service's or sync's. */
    @Test
    fun `R25 finds each call of the port and nothing else`() {
        assertEquals(
            listOf("reportStart", "reportStopped"),
            portCalls(
                "server.playback.reportStart(report)\n" +
                    "mediaServer.playback?.reportStopped(report)\n" +
                    "// server.playback.reportProgress(report)",
            ),
        )
        assertEquals(
            listOf("reportProgress"),
            portCalls(
                "class A(private val port: PlaybackPort) { suspend fun f() = port.reportProgress(r) }",
            ),
        )
        assertEquals(
            listOf("reportStart"),
            portCalls("""val u = "http://h"; server.playback.reportStart(r)"""),
        )
        assertEquals(
            emptyList(),
            portCalls(
                "playbackReporter.reportStopped(it)\n" +
                    "port.reportStopped(row.itemId, ticks)\n" +
                    "reportProgress(seq = 1, onlyIfToldPaused = false)",
            ),
        )
        assertEquals(
            emptyList(),
            portCalls(
                "object : PlaybackPort {\n" +
                    "    override suspend fun reportStart(report: PlaybackReport) = unsupported()\n" +
                    "    override suspend fun reportStopped(report: PlaybackReport) = Unit\n" +
                    "}",
            ),
        )
    }

    private companion object {
        const val SERVICE =
            "application/src/main/kotlin/dev/jdtech/jellyfin/application/playback/service/" +
                "PlaybackReporter.kt"

        const val REPOSITORY =
            "application/src/main/kotlin/dev/jdtech/jellyfin/application/catalog/service/MediaRepositoryImpl.kt"

        /** Besides [REPOSITORY]: the adapter that implements the port, and the test-only module. */
        val PORT_CALLERS = listOf(ProjectTree.JELLYFIN_ADAPTER_MODULE, "testing")

        val OPERATIONS = listOf("postPlaybackStart", "postPlaybackProgress", "postPlaybackStop")

        val PORT_OPERATIONS = listOf("reportStart", "reportProgress", "reportStopped")

        /** The operations of [OPERATIONS] that [source] calls or refers to, in that order. */
        fun reportCalls(source: String): List<String> {
            val code = UuidBoundaryTest.withoutComments(source)
            return OPERATIONS.filter { name -> calls(code, name) { true } }
        }

        /**
         * The operations of [PORT_OPERATIONS] that [source] calls on the playback port: on
         * `playback`, or anywhere in a file that names `PlaybackPort`.
         */
        fun portCalls(source: String): List<String> {
            val code = UuidBoundaryTest.withoutComments(source)
            val namesPort = Regex("""\bPlaybackPort\b""").containsMatchIn(code)
            return PORT_OPERATIONS.filter { name ->
                calls(code, name) { before -> namesPort || ON_PLAYBACK.containsMatchIn(before) }
            }
        }

        /** Whether [code] uses [name] other than in a declaration, where [receiver] allows it. */
        fun calls(code: String, name: String, receiver: (String) -> Boolean): Boolean =
            Regex("""\b$name\b""").findAll(code).any { match ->
                val before = code.substring(maxOf(0, match.range.first - 200), match.range.first)
                !DECLARATION.containsMatchIn(before) && receiver(before)
            }

        /**
         * The text before a name that makes it a declaration: `fun`, type parameters, and a
         * receiver type with its dot (an extension).
         */
        val DECLARATION = Regex("""\bfun\s+(?:<[^>]*>\s*)?(?:[\w.<>?, ]+\.)?$""")

        /** The text before a name called on the port: `playback.`, `playback?.` or `playback::`. */
        val ON_PLAYBACK = Regex("""\bplayback\s*(?:\?\.|\.|::)\s*$""")
    }
}
