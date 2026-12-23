package dev.jdtech.jellyfin.presentation.film.components

import android.app.Application
import android.text.format.Formatter
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.v2.runComposeUiTest
import androidx.test.core.app.ApplicationProvider
import dev.jdtech.jellyfin.core.R as CoreR
import dev.jdtech.jellyfin.core.presentation.dummy.dummyMovie
import dev.jdtech.jellyfin.domain.catalog.model.ItemSource
import dev.jdtech.jellyfin.domain.catalog.model.ItemSourceType
import dev.jdtech.jellyfin.domain.catalog.model.MediaStream
import dev.jdtech.jellyfin.domain.catalog.model.MediaStreamType
import dev.jdtech.jellyfin.domain.catalog.model.VideoRangeType
import dev.jdtech.jellyfin.domain.common.model.asString
import dev.jdtech.jellyfin.domain.common.model.toMediaSourceId
import dev.jdtech.jellyfin.presentation.theme.FindroidTheme
import dev.jdtech.jellyfin.presentation.utils.LocalDownloadConvertsDolbyVision
import dev.jdtech.jellyfin.settings.domain.VideoQualities
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import org.robolectric.annotation.Config
import org.robolectric.junit.jupiter.RobolectricExtension

/** #769: the download quality dialog offers the caps only where the server can transcode to one. */
@ExtendWith(RobolectricExtension::class)
@Config(sdk = [34], application = Application::class)
class DownloadQualityDialogTest {
    private val original =
        ApplicationProvider.getApplicationContext<Application>()
            .getString(CoreR.string.download_quality_original)
    private val caps = VideoQualities.bitrates.mapNotNull { VideoQualities.label(it) }

    private fun ComposeUiTest.shown(capped: Boolean): List<String> {
        setContent {
            FindroidTheme { DownloadQualityDialog(capped = capped, onSelect = {}, onDismiss = {}) }
        }
        waitForIdle()
        return (listOf(original) + caps).filter { label ->
            onAllNodesWithText(label).fetchSemanticsNodes().isNotEmpty()
        }
    }

    @Test
    fun `a server that caps downloads gets the original and every cap`() = runComposeUiTest {
        // The list scrolls, so only check what a lazy list has composed: the first rungs.
        val shown = shown(capped = true)
        assertEquals(original, shown.first())
        assertTrue(shown.size > 1, shown.toString())
        assertEquals(caps.take(shown.size - 1), shown.drop(1))
    }

    @Test
    fun `a server that cannot gets the original only`() = runComposeUiTest {
        assertEquals(listOf(original), shown(capped = false))
    }

    private fun version(name: String, bitrate: Int) =
        ItemSource(
            id = name.toMediaSourceId(),
            name = name,
            type = ItemSourceType.REMOTE,
            path = "",
            size = 1_000_000_000L,
            mediaStreams = emptyList(),
            bitrate = bitrate,
            runtimeTicks = 72_000_000_000L,
        )

    private fun text(id: Int, vararg args: Any) =
        ApplicationProvider.getApplicationContext<Application>().getString(id, *args)

    @Test
    fun `an item with two versions lists each file and the conversions of the smallest`() =
        runComposeUiTest {
            val movie =
                dummyMovie.copy(
                    sources = listOf(version("2160p", 60_000_000), version("1080p", 5_000_000)),
                    runtimeTicks = 72_000_000_000L,
                )
            val picked = mutableListOf<Pair<Int?, String>>()
            setContent {
                FindroidTheme {
                    DownloadQualityDialog(
                        capped = true,
                        onSelect = {},
                        onDismiss = {},
                        item = movie,
                        onSelectVersion = { cap, source -> picked += cap to source.asString() },
                    )
                }
            }
            waitForIdle()

            // The files, by name, and no "Original quality" row for either.
            onNodeWithText("2160p").assertExists()
            onNodeWithText("1080p").assertExists()
            assertEquals(0, onAllNodesWithText(original).fetchSemanticsNodes().size)
            assertEquals(
                2,
                onAllNodesWithText(text(CoreR.string.ce_download_option_file))
                    .fetchSemanticsNodes()
                    .size,
            )
            // 5 Mbps is the smallest version: 4 Mbps and lower are conversions of it, 6 Mbps and
            // up would only give a file again.
            assertEquals(0, onAllNodesWithText("6 Mbps").fetchSemanticsNodes().size)
            onNodeWithText("4 Mbps").assertExists()
            assertTrue(
                onAllNodesWithText(text(CoreR.string.ce_download_option_converted, "1080p"))
                    .fetchSemanticsNodes()
                    .isNotEmpty(),
            )

            onNodeWithText("1080p").performClick()
            onNodeWithText("4 Mbps").performClick()
            assertEquals(listOf(null to "1080p", 4_000_000 to "1080p"), picked)
        }

    private fun dolbyVision(name: String) =
        version(name, 60_000_000)
            .copy(
                mediaStreams =
                    listOf(
                        MediaStream(
                            title = "",
                            displayTitle = null,
                            language = "",
                            type = MediaStreamType.VIDEO,
                            codec = "hevc",
                            profile = null,
                            isExternal = false,
                            path = null,
                            channelLayout = null,
                            videoRangeType = VideoRangeType.DOVI_WITH_HDR10,
                            height = 2160,
                            width = 3840,
                            videoDoViTitle = "DV Profile 8.1",
                        ),
                    ),
            )

    /** The texts of the dialog for a movie with one Dolby Vision version, 1 GB on the server. */
    private fun ComposeUiTest.dolbyVisionDialog(convert: Boolean, capped: Boolean = true) {
        val movie = dummyMovie.copy(sources = listOf(dolbyVision("2160p DV")))
        setContent {
            FindroidTheme {
                CompositionLocalProvider(LocalDownloadConvertsDolbyVision provides { convert }) {
                    DownloadQualityDialog(
                        capped = capped,
                        onSelect = {},
                        onDismiss = {},
                        item = movie,
                    )
                }
            }
        }
        waitForIdle()
    }

    private val file by lazy { text(CoreR.string.ce_download_option_file) }
    /** The size of the version on the server, as the row of a file shows it. */
    private val fileSize by lazy {
        Formatter.formatShortFileSize(
            ApplicationProvider.getApplicationContext<Application>(),
            1_000_000_000L,
        )
    }
    private val dolbyVisionConverted by lazy {
        text(CoreR.string.ce_download_option_dolby_vision) +
            " · " +
            text(CoreR.string.ce_download_option_converted_single)
    }

    @Test
    fun `a Dolby Vision version says it is converted when the setting is on`() = runComposeUiTest {
        dolbyVisionDialog(convert = true)

        // #1308: not "File on the server" with the size of the original.
        onNodeWithText(dolbyVisionConverted).assertExists()
        assertEquals(0, onAllNodesWithText(file).fetchSemanticsNodes().size)
        assertEquals(0, onAllNodesWithText(fileSize).fetchSemanticsNodes().size)
        // Still the one version of the item: the row is the original's.
        onNodeWithText(original).assertExists()
    }

    @Test
    fun `a Dolby Vision version is a file when the setting is off, or the server cannot convert`() {
        for ((convert, capped) in listOf(false to true, true to false)) {
            runComposeUiTest {
                dolbyVisionDialog(convert, capped)

                onNodeWithText(file).assertExists()
                assertEquals(
                    0,
                    onAllNodesWithText(dolbyVisionConverted).fetchSemanticsNodes().size,
                )
                onNodeWithText(fileSize).assertExists()
            }
        }
    }

    @Test
    fun `an item with one version lists the original and the conversions below it`() =
        runComposeUiTest {
            val movie = dummyMovie.copy(sources = listOf(version("Movie", 5_000_000)))
            setContent {
                FindroidTheme {
                    DownloadQualityDialog(
                        capped = true,
                        onSelect = {},
                        onDismiss = {},
                        item = movie,
                    )
                }
            }
            waitForIdle()

            onNodeWithText(original).assertExists()
            assertEquals(0, onAllNodesWithText("Movie").fetchSemanticsNodes().size)
            assertEquals(0, onAllNodesWithText("6 Mbps").fetchSemanticsNodes().size)
            onNodeWithText("4 Mbps").assertExists()
            assertTrue(
                onAllNodesWithText(text(CoreR.string.ce_download_option_converted_single))
                    .fetchSemanticsNodes()
                    .isNotEmpty(),
            )
        }

    @Test
    fun `for a season the dialog says the sizes are the first episode's`() = runComposeUiTest {
        val first =
            dummyMovie.copy(
                sources = listOf(version("2160p", 60_000_000), version("1080p", 5_000_000)),
            )
        setContent {
            FindroidTheme {
                DownloadQualityDialog(
                    capped = true,
                    onSelect = {},
                    onDismiss = {},
                    item = first,
                    firstOfSeveral = true,
                )
            }
        }
        waitForIdle()

        onNodeWithText(text(CoreR.string.ce_download_option_first_episode)).assertExists()
        onNodeWithText("1080p").assertExists()
    }

    @Test
    fun `without the first episode's versions a season gets the caps and no note`() =
        runComposeUiTest {
            setContent {
                FindroidTheme {
                    DownloadQualityDialog(
                        capped = true,
                        onSelect = {},
                        onDismiss = {},
                        item = null,
                        firstOfSeveral = true,
                    )
                }
            }
            waitForIdle()

            onNodeWithText(original).assertExists()
            assertEquals(
                0,
                onAllNodesWithText(text(CoreR.string.ce_download_option_first_episode))
                    .fetchSemanticsNodes()
                    .size,
            )
        }
}
