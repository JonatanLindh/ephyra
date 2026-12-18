package dev.jdtech.jellyfin.architecture

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * R28 (#998). What the app asks Android about the networks and the permissions goes through the
 * device adapter: no production file outside `device` and the apps (`app/phone`, `app/tv`) names
 * `ConnectivityManager` (or its `Compat`), `checkSelfPermission`, `checkCallingOrSelfPermission`,
 * `checkPermission` or `getGroupOfPlatformPermission`. The rest of the app takes the ports of
 * `application` that `device` implements: `NetworkConnectivity` (online, metered, roaming),
 * `NetworkSignals` (is there a network, tell me when it changes) and `RuntimePermissions` (granted,
 * the name of the permission's group). The apps are the composition root and may ask Android
 * themselves, as `MainActivity` and the settings' permission cards do.
 *
 * Until #998 the reachability (`core`), the player's wait for the network (`player/local`) and the
 * local network check (`setup`) asked Android directly. A text check, as R17: an import, a call and
 * a type all count; comments do not. No baseline.
 */
class DeviceAdapterTest {

    @Test
    fun `R28 no production file outside device and the apps asks Android about networks or permissions`() {
        val files = ProjectTree.productionKotlinFiles
        assertTrue(
            files.any { (path, file) ->
                path.startsWith("device/") && askedAndroid(file.readText()).isNotEmpty()
            },
            "No file of device names ConnectivityManager or checkSelfPermission, so the rule " +
                "looks for the wrong text or at the wrong files",
        )

        val violations =
            files
                .filterKeys { path -> ALLOWED.none { path.startsWith("$it/") } }
                .mapValues { (_, file) -> askedAndroid(file.readText()) }
                .filterValues { it.isNotEmpty() }
        assertTrue(
            violations.isEmpty(),
            violations.entries.joinToString("\n") { (path, names) ->
                "$path names ${names.joinToString()}. Outside device and the apps, ask through " +
                    "the ports device implements (R28): NetworkConnectivity, NetworkSignals or " +
                    "RuntimePermissions; add to one of them if something is missing."
            },
        )
    }

    /** The rule finds each name in code, and not in a comment or inside a longer name. */
    @Test
    fun `R28 finds each name in code only`() {
        val text =
            """
            import android.net.ConnectivityManager
            // context.checkSelfPermission(id) in a comment
            /** [getGroupOfPlatformPermission] in KDoc. */
            val granted = ContextCompat.checkSelfPermission(context, id)
            val longer = MyConnectivityManagerish()
            """
                .trimIndent()

        assertEquals(listOf("ConnectivityManager", "checkSelfPermission"), askedAndroid(text))
        assertEquals(
            listOf("getGroupOfPlatformPermission"),
            askedAndroid("pm.getGroupOfPlatformPermission(id, executor) { }"),
        )
        assertEquals(emptyList(), askedAndroid("// ConnectivityManager\nval a = 1\n"))
        assertEquals(
            listOf("ConnectivityManagerCompat", "checkCallingOrSelfPermission", "checkPermission"),
            askedAndroid(
                "ConnectivityManagerCompat.isActiveNetworkMetered(cm)\n" +
                    "context.checkCallingOrSelfPermission(id)\npm.checkPermission(id, pkg)",
            ),
        )
    }

    private companion object {
        /** The modules that may ask Android: the adapter and the composition root. */
        val ALLOWED = listOf("device", "app/phone", "app/tv")

        val NAMES =
            listOf(
                "ConnectivityManager",
                "ConnectivityManagerCompat",
                "checkSelfPermission",
                "checkCallingOrSelfPermission",
                "checkPermission",
                "getGroupOfPlatformPermission",
            )

        /** The names of [NAMES] that [source] uses in code, in the order of [NAMES]. */
        fun askedAndroid(source: String): List<String> {
            val code = UuidBoundaryTest.withoutComments(source)
            return NAMES.filter { Regex("""\b$it\b""").containsMatchIn(code) }
        }
    }
}
