package dev.jdtech.jellyfin.architecture

import com.lemonappdev.konsist.api.Konsist
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * R26 (#1104, ADR 0003). No hidden time in the pure modules: no production file of `domain` names
 * `Dispatchers` or reads a clock (`System.currentTimeMillis`, `System.nanoTime`, the `now()` of the
 * `java.time` types, `Clock.system…`, `TimeSource.Monotonic`), and a file of `application` names
 * them only as the default value of a constructor parameter. So every service takes its dispatcher
 * and its clock from the one who builds it, and a test runs it under `runTest`, in virtual time,
 * with a clock of its own. `delay` and `withTimeout` are fine: virtual time covers them. Comments
 * and the text of strings do not count; a `${…}` template in a string does. An import of the type
 * (`kotlinx.coroutines.Dispatchers`) does not count, its uses do; an import of a member
 * (`java.lang.System.currentTimeMillis`, `kotlinx.coroutines.Dispatchers.IO`) or an alias of one of
 * the types always counts, since its uses no longer name the type. No baseline: it starts at zero.
 *
 * `MediaRepositoryImpl` named `Dispatchers.IO` and the system clock itself until #1104; it takes
 * both now, and `MediaRepositoryModule` in `core` passes them.
 */
class HiddenTimeTest {

    @Test
    fun `R26 domain names no dispatcher and no clock, application only as a constructor default`() {
        val violations = MODULES.flatMap { (module, defaultsAllowed) ->
            val files =
                ProjectTree.productionKotlinFiles.filterKeys { it.startsWith("$module/src/") }
            assertTrue(files.isNotEmpty(), "No production Kotlin file under $module")
            violationsIn(files, defaultsAllowed).map { (path, name) -> "$path names $name" }
        }
        assertTrue(
            violations.isEmpty(),
            violations.joinToString("\n") +
                "\nNo hidden time in domain and application (R26): take the dispatcher or the " +
                "clock (`() -> Long`) as a constructor parameter, and let the composition root " +
                "(a Hilt module) pass Dispatchers.IO or System::currentTimeMillis. In " +
                "application the parameter may default to it; in domain it may not.",
        )
    }

    /**
     * The rule reads the code and the templates in strings, not the comments or the text of the
     * strings, and a member import or an alias. In `application` it passes a name in a constructor
     * default and nothing else.
     */
    @Test
    fun `R26 finds a dispatcher and a clock outside a constructor default`() {
        val tripleQuote = "\"\"\""
        val text =
            """
            package dev.jdtech.jellyfin.fixture

            import kotlinx.coroutines.Dispatchers
            import java.time.LocalDateTime
            import java.lang.System.currentTimeMillis
            import java.time.Instant as Moment
            import kotlinx.coroutines.Dispatchers.IO

            // Dispatchers.IO in a comment
            /* System.currentTimeMillis() in a block comment */
            class Service(
                private val io: CoroutineDispatcher = Dispatchers.IO,
                private val clock: () -> Long = System::currentTimeMillis,
                private val ticks: () -> Long = System.nanoTime(),
            ) {
                constructor(other: Int, at: () -> Long = { Instant.now().toEpochMilli() }) : this()

                val label = "Dispatchers.Default, '$'{x} and \" Instant.now()"
                val raw = ${tripleQuote}LocalDateTime.now()${tripleQuote}
                val stamped = "at ${'$'}{System.currentTimeMillis()}, not Instant.now()"
                val nested = ${tripleQuote}${'$'}{listOf("${'$'}{TimeSource.Monotonic}").map { "}" }}${tripleQuote}
                val short = "at ${'$'}Dispatchers, \${'$'}Instant and ${'$'} alone"
                val commented = "${'$'}{1 /* } */ + System.nanoTime()} ${'$'}{1 /* Instant.now() */}"
                val choice = "${'$'}{if (flag) '}' else System.nanoTime()}"
                val listing = ${tripleQuote}
                import java.lang.System.currentTimeMillis
                ${tripleQuote}
                val quote = '"'
                fun `the user's "clock"`() = Unit

                suspend fun load() = withContext(Dispatchers.IO) { delay(10) }

                val default = kotlinx.coroutines.Dispatchers.Default

                fun stamp(at: Long = System.currentTimeMillis()) = at

                fun today() = java.time.LocalDate.now()

                fun zoned() = ZonedDateTime .now(ZoneId.of("UTC"))

                val clocks = listOf(Clock.systemUTC(), TimeSource.Monotonic, System :: nanoTime)

                fun utc() = (Clock::systemUTC)().millis()
            }
            """
                .trimIndent()
        // Under build/, which no rule reads.
        val file =
            ProjectTree.root.resolve("architecture/build/r26-scanner/Fixture.kt").apply {
                parentFile.mkdirs()
                writeText(text)
            }
        val outsideDefaults =
            listOf(
                "import java.lang.System.currentTimeMillis",
                "import java.time.Instant as Moment",
                "import kotlinx.coroutines.Dispatchers.IO",
                "System.currentTimeMillis",
                "TimeSource.Monotonic",
                "Dispatchers",
                "System.nanoTime",
                "System.nanoTime",
                "Dispatchers",
                "Dispatchers",
                "System.currentTimeMillis",
                "LocalDate.now",
                "ZonedDateTime.now",
                "Clock.systemUTC",
                "TimeSource.Monotonic",
                "System.nanoTime",
                "Clock.systemUTC",
            )
        assertEquals(
            outsideDefaults,
            violationsIn(mapOf("fixture" to file), defaultsAllowed = true).map { it.second },
        )
        // In domain the constructor defaults count too.
        val inDefaults =
            listOf("Dispatchers", "System.currentTimeMillis", "System.nanoTime", "Instant.now")
        assertEquals(
            outsideDefaults.take(3) + inDefaults + outsideDefaults.drop(3),
            violationsIn(mapOf("fixture" to file), defaultsAllowed = false).map { it.second },
        )
    }

    private companion object {
        /** Each module, and whether a constructor parameter's default may name hidden time. */
        val MODULES = listOf("domain" to false, "application" to true)

        /**
         * A dispatcher or a clock, as written in code: `Dispatchers`, `System.nanoTime` and
         * `System::currentTimeMillis`, `now` of a `java.time` type (`Instant.now()`,
         * `LocalDateTime::now`), `Clock.systemUTC()` and the like (also `Clock::systemUTC`),
         * `TimeSource.Monotonic`, also fully qualified. Each alternative has two groups, the type
         * and the member (none for `Dispatchers`).
         */
        val HIDDEN_TIME =
            Regex(
                """(?<!\w)(Dispatchers)\b()|""" +
                    """(?<!\w)(System)\s*(?:\.|::)\s*(currentTimeMillis|nanoTime)\b|""" +
                    """(?<!\w)(Instant|LocalDateTime|LocalDate|LocalTime|ZonedDateTime|""" +
                    """OffsetDateTime|OffsetTime|Year|YearMonth|MonthDay)\s*(?:\.|::)\s*(now)\b|""" +
                    """(?<!\w)(Clock)\s*(?:\.|::)\s*(system\w*|System)\b|""" +
                    """(?<!\w)(TimeSource)\s*(?:\.|::)\s*(Monotonic)\b""",
            )

        /** The types whose alias hides a dispatcher or a clock. */
        val TIME_TYPES =
            setOf(
                "Dispatchers",
                "System",
                "Instant",
                "LocalDateTime",
                "LocalDate",
                "LocalTime",
                "ZonedDateTime",
                "OffsetDateTime",
                "OffsetTime",
                "Year",
                "YearMonth",
                "MonthDay",
                "Clock",
                "TimeSource",
            )

        val IMPORT = Regex("""(?m)^\s*import\s+([\w.`]+)(?:\s+as\s+(\w+))?""")

        val IMPORT_OR_PACKAGE = Regex("""(?m)^\s*(?:import|package)\s.*$""")

        /**
         * The names of hidden time in [code], as `Type.member` (`Dispatchers` alone), after the
         * imports that hide one (see the class).
         */
        fun hiddenTimeIn(code: String): List<String> {
            val withoutText = withoutStringText(UuidBoundaryTest.withoutComments(code))
            val imports =
                IMPORT.findAll(withoutText)
                    .filter { match ->
                        val name = match.groupValues[1].replace("`", "")
                        val alias = match.groupValues[2]
                        val hidden = HIDDEN_TIME.find(name)
                        // A member import: the match is the name's last part, or Dispatchers.<x>.
                        (hidden != null &&
                            (hidden.range.last == name.lastIndex && hidden.value.contains('.') ||
                                name.substringAfter("Dispatchers.", "").isNotEmpty())) ||
                            (alias.isNotEmpty() && name.substringAfterLast('.') in TIME_TYPES)
                    }
                    .map { it.value.trim() }
            val inCode =
                HIDDEN_TIME.findAll(withoutText.replace(IMPORT_OR_PACKAGE, "")).map { match ->
                    match.groupValues.drop(1).filter { it.isNotEmpty() }.joinToString(".")
                }
            return (imports + inCode).toList()
        }

        /**
         * [code] with the text of its strings and character literals blanked out, names in
         * backticks kept as they are, and the expressions of the strings' `${…}` templates kept as
         * code.
         */
        fun withoutStringText(code: String): String {
            val out = StringBuilder(code.length)
            var i = 0
            while (i < code.length) {
                when {
                    code.startsWith(TRIPLE_QUOTE, i) -> i = string(code, i + 3, raw = true, out)
                    code[i] == '"' -> i = string(code, i + 1, raw = false, out)
                    code[i] == '\'' -> {
                        out.append("' '")
                        i = charLiteralEnd(code, i)
                    }
                    // A name in backticks (a test's name) may hold a quote.
                    code[i] == '`' -> {
                        val close = code.indexOf('`', i + 1).let { if (it < 0) code.length else it }
                        out.append(code, i, minOf(close + 1, code.length))
                        i = close + 1
                    }
                    else -> out.append(code[i++])
                }
            }
            return out.toString()
        }

        /** The index after the character literal whose opening quote is at [start]. */
        private fun charLiteralEnd(code: String, start: Int): Int {
            val from = if (code.getOrNull(start + 1) == '\\') start + 3 else start + 2
            val close = code.indexOf('\'', from)
            return if (close < 0) code.length else close + 1
        }

        private const val TRIPLE_QUOTE = "\"\"\""

        /**
         * Reads the string whose text starts at [start] and appends its templates' expressions to
         * [out], without their comments; returns the index after its closing quote.
         */
        private fun string(code: String, start: Int, raw: Boolean, out: StringBuilder): Int {
            out.append('"')
            var i = start
            while (i < code.length) {
                when {
                    raw && code.startsWith(TRIPLE_QUOTE, i) -> {
                        // A raw string may end in more quotes than three: they are its text.
                        var end = i + 3
                        while (code.getOrNull(end) == '"') end++
                        out.append('"')
                        return end
                    }
                    !raw && code[i] == '"' -> {
                        out.append('"')
                        return i + 1
                    }
                    !raw && code[i] == '\\' -> i += 2
                    code.startsWith("\${", i) -> {
                        val end = templateEnd(code, i + 2)
                        val expression =
                            UuidBoundaryTest.withoutComments(code.substring(i + 2, end))
                        out.append(' ').append(withoutStringText(expression)).append(' ')
                        i = end + 1
                    }
                    // A short template, `$name`: the name is code.
                    code[i] == '$' &&
                        code.getOrNull(i + 1)?.let { it.isLetter() || it == '_' } == true -> {
                        var end = i + 1
                        while (
                            end < code.length && (code[end].isLetterOrDigit() || code[end] == '_')
                        ) end++
                        out.append(' ').append(code, i + 1, end).append(' ')
                        i = end
                    }
                    else -> i++
                }
            }
            return i
        }

        /** The index of the brace that closes the template whose expression starts at [start]. */
        private fun templateEnd(code: String, start: Int): Int {
            var depth = 1
            var i = start
            while (i < code.length) {
                when {
                    code.startsWith(TRIPLE_QUOTE, i) ->
                        i = string(code, i + 3, raw = true, StringBuilder())
                    code[i] == '"' -> i = string(code, i + 1, raw = false, StringBuilder())
                    code[i] == '\'' -> i = charLiteralEnd(code, i)
                    code.startsWith("//", i) ->
                        i = code.indexOf('\n', i).let { if (it < 0) code.length else it }
                    code.startsWith("/*", i) ->
                        i = code.indexOf("*/", i + 2).let { if (it < 0) code.length else it + 2 }
                    code[i] == '{' -> {
                        depth++
                        i++
                    }
                    code[i] == '}' -> {
                        if (--depth == 0) return i
                        i++
                    }
                    else -> i++
                }
            }
            return code.length
        }

        /**
         * (path, name) for each hidden time in [files]. With [defaultsAllowed], a name that a
         * constructor parameter's default holds is taken off once per default that holds it.
         */
        fun violationsIn(
            files: Map<String, File>,
            defaultsAllowed: Boolean,
        ): List<Pair<String, String>> {
            // Konsist resolves the paths against the root it finds itself.
            val konsistRoot = File(Konsist.projectRootPath)
            return files.flatMap { (path, file) ->
                val found = hiddenTimeIn(file.readText()).toMutableList()
                if (defaultsAllowed) {
                    constructorDefaults(file, konsistRoot).flatMap(::hiddenTimeIn).forEach {
                        found.remove(it)
                    }
                }
                found.map { path to it }
            }
        }

        /** The default values of the parameters of every constructor of every class in [file]. */
        fun constructorDefaults(file: File, konsistRoot: File): List<String> =
            Konsist.scopeFromFiles(listOf(file.relativeTo(konsistRoot).path))
                .classes(includeNested = true, includeLocal = true)
                .flatMap { it.constructors }
                .flatMap { it.parameters }
                .mapNotNull { it.defaultValue }
    }
}
