package dev.jdtech.jellyfin.domain.downloads.rule

import dev.jdtech.jellyfin.domain.common.model.asString
import dev.jdtech.jellyfin.domain.common.model.toItemId
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import org.junit.jupiter.api.Test

/**
 * The rules of the orphan sweep `DownloaderImpl.sweepOrphans` asks: [shouldDeleteOrphanFile],
 * [shouldDeleteOrphanArtwork], [shouldPruneEmptyDir], [isUnderMountedRoot], and what becomes of a
 * source row whose file is gone ([isGoneFinishedSource], [sweepActiveSource]). In `domain` since
 * ADR 0003 step 8.
 */
class OrphanSweepHelpersTest {

    private val root = "/storage/emulated/0/Android/data/nl.midasvo.findroid.ce/files/downloads"
    private val now = 1_800_000_000_000L
    private val old = now - ORPHAN_MIN_AGE_MS
    private val fresh = now - ORPHAN_MIN_AGE_MS + 1

    private fun deletes(
        path: String,
        lastModified: Long = old,
        knownPaths: Set<String> = emptySet(),
        livePaths: Set<String> = emptySet(),
        roots: List<String> = listOf(root),
    ) =
        shouldDeleteOrphanFile(
            path = path,
            lastModified = lastModified,
            now = now,
            downloadRoots = roots,
            knownPaths = knownPaths,
            knownFinalPaths = knownPaths.map { it.removeSuffix(".download") }.toSet(),
            livePaths = livePaths,
        )

    // ── shouldDeleteOrphanFile: .download partials (rule unchanged) ───────────

    @Test
    fun `subtitle partial in knownPaths is kept`() {
        val path = "$root/Show.sourceId.uuid.srt.download"
        assertFalse(deletes(path, knownPaths = setOf(path)))
    }

    @Test
    fun `partial actively written by the engine is kept`() {
        val path = "$root/Show/S01/S01E01.mkv.download"
        assertFalse(deletes(path, livePaths = setOf(path)))
    }

    @Test
    fun `untracked partial with no live task is deleted`() {
        assertTrue(deletes("$root/Show/S01/junk.mkv.download"))
    }

    @Test
    fun `untracked partial is deleted whatever its age, as before`() {
        assertTrue(deletes("$root/Show/S01/junk.mkv.download", lastModified = now))
    }

    @Test
    fun `nested untracked partial is deleted`() {
        assertTrue(deletes("$root/Movie (2024)/Movie (2024).mkv.download"))
    }

    // ── shouldDeleteOrphanFile: finished files (#379) ─────────────────────────

    @Test
    fun `untracked finished file a day old is deleted`() {
        assertTrue(deletes("$root/Pioneer One/S01/S01E01 - Earthfall.mkv"))
    }

    @Test
    fun `tracked finished file is kept`() {
        val path = "$root/Pioneer One/S01/S01E01 - Earthfall.mkv"
        assertFalse(deletes(path, knownPaths = setOf(path)))
    }

    @Test
    fun `finished file whose row still has the download path is kept`() {
        // finalizeSource renames the file before it updates the row.
        val path = "$root/Movie (2024)/Movie (2024).mkv"
        assertFalse(deletes(path, knownPaths = setOf("$path.download")))
    }

    @Test
    fun `finished file of a running or just finished engine task is kept`() {
        val path = "$root/Movie (2024)/Movie (2024).mkv"
        assertFalse(deletes(path, livePaths = setOf("$path.download")))
        assertFalse(deletes(path, livePaths = setOf(path)))
    }

    @Test
    fun `untracked finished file younger than a day is kept`() {
        assertFalse(deletes("$root/Movie (2024)/Movie (2024).mkv", lastModified = fresh))
    }

    @Test
    fun `untracked finished file with no or a future modification time is kept`() {
        assertFalse(deletes("$root/Movie (2024)/Movie (2024).mkv", lastModified = 0L))
        assertFalse(deletes("$root/Movie (2024)/Movie (2024).mkv", lastModified = now + 1))
    }

    @Test
    fun `known path that differs only in case keeps the file`() {
        val path = "$root/Pioneer One/S01/S01E01 - Earthfall.mkv"
        assertFalse(deletes(path, knownPaths = setOf(path.uppercase())))
    }

    @Test
    fun `known path with a trailing separator keeps the file`() {
        val path = "$root/Pioneer One/S01/S01E01 - Earthfall.mkv"
        assertFalse(deletes(path, knownPaths = setOf("$path/")))
    }

    @Test
    fun `subtitle next to a tracked video is kept through its own row`() {
        val video = "$root/Pioneer One/S01/S01E01 - Earthfall.mkv"
        val subtitle = "$root/Earthfall.source.0b5c.srt"
        val known = setOf(video, subtitle)
        assertFalse(deletes(video, knownPaths = known))
        assertFalse(deletes(subtitle, knownPaths = known))
    }

    @Test
    fun `untracked old subtitle next to a tracked video is deleted`() {
        val video = "$root/Pioneer One/S01/S01E01 - Earthfall.mkv"
        assertTrue(deletes("$root/Earthfall.source.0b5c.srt", knownPaths = setOf(video)))
    }

    @Test
    fun `file outside a downloads root is never a candidate`() {
        val other = "/storage/emulated/0/Android/data/nl.midasvo.findroid.ce/files/mpv/mpv.conf"
        assertFalse(deletes(other))
        assertFalse(deletes("/storage/emulated/0/Android/data/x/files/junk.mkv.download"))
        assertFalse(deletes("$root/Movie.mkv", roots = emptyList()))
    }

    // ── shouldDeleteOrphanArtwork ─────────────────────────────────────────────

    private val itemId = "158fe3fa-2f4f-73fa-c381-57483068d1c1".toItemId()

    @Test
    fun `artwork of an item without a row is deleted once a day old`() {
        assertTrue(shouldDeleteOrphanArtwork(itemId.asString(), old, now, emptySet()))
    }

    @Test
    fun `artwork of a stored item is kept`() {
        assertFalse(shouldDeleteOrphanArtwork(itemId.asString(), old, now, setOf(itemId)))
    }

    @Test
    fun `artwork with a fresh, missing or future newest file is kept`() {
        assertFalse(shouldDeleteOrphanArtwork(itemId.asString(), fresh, now, emptySet()))
        assertFalse(shouldDeleteOrphanArtwork(itemId.asString(), 0L, now, emptySet()))
        assertFalse(shouldDeleteOrphanArtwork(itemId.asString(), now + 1, now, emptySet()))
    }

    @Test
    fun `folder whose name is not an item id is kept`() {
        assertFalse(shouldDeleteOrphanArtwork("home-cache", old, now, emptySet()))
        assertFalse(shouldDeleteOrphanArtwork("1-2-3-4-5", old, now, emptySet()))
    }

    // ── shouldPruneEmptyDir ───────────────────────────────────────────────────

    @Test
    fun `old empty folder under the root is pruned`() {
        assertTrue(shouldPruneEmptyDir("$root/Bluey/S01", true, old, now, listOf(root)))
    }

    @Test
    fun `root, non-empty and fresh folders are kept`() {
        assertFalse(shouldPruneEmptyDir(root, true, old, now, listOf(root)))
        assertFalse(shouldPruneEmptyDir("$root/Bluey/S01", false, old, now, listOf(root)))
        // A folder a new download has just made, before its file exists.
        assertFalse(shouldPruneEmptyDir("$root/Bluey/S01", true, fresh, now, listOf(root)))
    }

    // ── isUnderMountedRoot ────────────────────────────────────────────────────

    @Test
    fun `path under mounted root returns true`() {
        assertTrue(isUnderMountedRoot("$root/Show/S01/S01E01.mkv.download", listOf(root)))
    }

    @Test
    fun `path not under any mounted root returns false`() {
        assertFalse(
            isUnderMountedRoot(
                path =
                    "/storage/sdcard1/Android/data/nl.midasvo.findroid.ce/files/downloads/Movie.mkv",
                mountedRoots = listOf(root),
            ),
        )
    }

    @Test
    fun `empty mounted roots list returns false`() {
        assertFalse(isUnderMountedRoot("$root/anything.mkv.download", emptyList()))
    }

    @Test
    fun `path equal to root but without trailing slash does not match`() {
        assertFalse(isUnderMountedRoot(root, listOf(root)))
    }

    // ── source rows whose file is gone (ADR 0003 step 8) ──────────────────────

    private val ejected = "/storage/sdcard1/Android/data/nl.midasvo.findroid.ce/files/downloads"

    @Test
    fun `a finished download whose file is gone goes, one whose file is there stays`() {
        assertTrue(isGoneFinishedSource("$root/Movie/Movie.mkv", false, listOf(root)))
        assertFalse(isGoneFinishedSource("$root/Movie/Movie.mkv", true, listOf(root)))
    }

    @Test
    fun `a finished download on a volume the sweep cannot see stays`() {
        assertFalse(isGoneFinishedSource("$ejected/Movie/Movie.mkv", false, listOf(root)))
    }

    /** One row per case of `sweepOrphans`'s loop over the downloads in progress. */
    @Test
    fun `a download in progress is skipped, finalized, removed or kept, in that order`() {
        val path = "$root/Movie/Movie.mkv.download"
        fun sweep(
            path: String = "$root/Movie/Movie.mkv.download",
            renamed: Boolean = false,
            alive: Boolean = false,
            exists: Boolean = false,
        ) = sweepActiveSource(path, listOf(root), renamed, alive, exists)

        // A volume it cannot see comes first, whatever else holds.
        assertEquals(
            ActiveSourceSweep.SKIP,
            sweep(path = "$ejected/M.mkv.download", renamed = true),
        )
        // Renamed before the stop: the finalize is finished (#848), even with no file left.
        assertEquals(ActiveSourceSweep.FINISH_FINALIZE, sweep(path, renamed = true))
        assertEquals(ActiveSourceSweep.REMOVE, sweep(path))
        assertEquals(ActiveSourceSweep.KEEP, sweep(path, alive = true))
        assertEquals(ActiveSourceSweep.KEEP, sweep(path, exists = true))
        assertEquals(ActiveSourceSweep.KEEP, sweep(path, alive = true, exists = true))
    }
}
