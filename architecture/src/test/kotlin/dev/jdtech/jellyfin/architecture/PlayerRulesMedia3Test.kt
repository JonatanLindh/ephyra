package dev.jdtech.jellyfin.architecture

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * R27 (#970, ADR 0003, after step 18). The player's rules name no media3: no production file of
 * `player/local` outside the packages that talk to media3 by their nature names a media3 package.
 * Those packages, under `dev.jdtech.jellyfin.player.local`:
 * - `engine`: ExoPlayer, mpv and what they share (R6);
 * - `mapping`: what turns media3's values into ours and back (track names and kinds, subtitle MIME
 *   types, the end of an item's player states, the error codes of a lost connection);
 * - `presentation`: the view model, which wires the player;
 * - `di`: the Hilt modules.
 *
 * What is left, the `domain` package above all, holds the player's rules, which take our own types.
 * The rules of `domain` and `application` cannot name media3 at all (R5, R19).
 *
 * A text check, so a full name without an import counts too; comments do not. The files that name
 * media3 outside these packages for a reason are listed in
 * `architecture/baseline/player-media3.txt` with the reason; the list is exact.
 */
class PlayerRulesMedia3Test {

    @Test
    fun `R27 no file of the local player outside engine, mapping, presentation and di names media3`() {
        val files = ProjectTree.productionKotlinFiles.filterKeys { it.startsWith("$MODULE/src/") }
        assertTrue(
            files.keys.any { it.contains("/$PACKAGE_PATH/domain/") },
            "No production file found in the player's domain package, so the rule looks in the " +
                "wrong place",
        )
        assertTrue(
            files.values.any { usesMedia3(it.readText()) },
            "No file of $MODULE names media3, so the rule looks for the wrong name",
        )

        val violations =
            files
                .filter { (_, file) ->
                    val text = file.readText()
                    val pkg = PACKAGE.find(text)?.groupValues?.get(1)
                    !(pkg != null && ALLOWED.any { inPackage(pkg, "$ROOT.$it") }) &&
                        usesMedia3(text)
                }
                .keys

        Baseline("player-media3.txt")
            .assertExactly(
                violations,
                unlisted = {
                    "$it names media3 (R27). A rule of the player takes our own types: map media3's " +
                        "values in the view model or in $ROOT.mapping, and keep the engine's work in " +
                        "$ROOT.engine."
                },
            )
    }

    /** The rule finds an import and a full name in code, and not a comment or another package. */
    @Test
    fun `R27 finds media3 in code only`() {
        assertEquals(true, usesMedia3("import androidx.media3.common.C\n"))
        assertEquals(true, usesMedia3("val s = androidx.media3.common.Player.STATE_READY"))
        assertEquals(
            false,
            usesMedia3(
                "// androidx.media3.common.C in a comment\n" +
                    "/** [androidx.media3.common.Player] in KDoc. */\n" +
                    "import androidx.media.AudioAttributesCompat\n",
            ),
        )
    }

    private fun inPackage(pkg: String, parent: String) = pkg == parent || pkg.startsWith("$parent.")

    private companion object {
        const val MODULE = "player/local"
        const val ROOT = "dev.jdtech.jellyfin.player.local"
        val PACKAGE_PATH = ROOT.replace('.', '/')

        /** The packages under [ROOT] that may name media3. */
        val ALLOWED = listOf("engine", "mapping", "presentation", "di")

        val PACKAGE = Regex("""(?m)^package\s+([\w.]+)""")

        val MEDIA3 = Regex("""\bandroidx\.media3\.""")

        fun usesMedia3(source: String): Boolean =
            MEDIA3.containsMatchIn(UuidBoundaryTest.withoutComments(source))
    }
}
