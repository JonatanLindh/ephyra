package dev.jdtech.jellyfin.presentation.film

import android.app.Application
import androidx.activity.ComponentActivity
import androidx.compose.ui.test.AndroidComposeUiTest
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.v2.runAndroidComposeUiTest
import dev.jdtech.jellyfin.application.downloads.port.DownloadProgress
import dev.jdtech.jellyfin.core.R as CoreR
import dev.jdtech.jellyfin.core.presentation.dummy.dummyEpisode
import dev.jdtech.jellyfin.domain.common.model.toItemId
import dev.jdtech.jellyfin.domain.downloads.model.DownloadStageView
import dev.jdtech.jellyfin.film.presentation.downloads.ActiveDownload
import dev.jdtech.jellyfin.film.presentation.downloads.DownloadsState
import dev.jdtech.jellyfin.presentation.theme.FindroidTheme
import java.util.UUID
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import org.robolectric.annotation.Config
import org.robolectric.junit.jupiter.RobolectricExtension

/**
 * #546: the Downloads header counts what is still on its way as "Downloading" and the failed
 * downloads apart, on the phone and in the capped row of a tablet.
 */
@ExtendWith(RobolectricExtension::class)
@Config(sdk = [34], application = Application::class)
class DownloadsHeaderTest {
    private val AndroidComposeUiTest<ComponentActivity>.downloading
        get() = activity!!.getString(CoreR.string.downloads_downloading)

    @Test
    fun `every download failed`() =
        runAndroidComposeUiTest<ComponentActivity> {
            show(List(7) { DownloadStageView.FAILED })

            onNodeWithText("7 failed").assertIsDisplayed()
        }

    @Test
    fun `running, waiting and failed downloads`() =
        runAndroidComposeUiTest<ComponentActivity> {
            show(
                listOf(
                    DownloadStageView.RUNNING,
                    DownloadStageView.PAUSED,
                    DownloadStageView.FAILED,
                    DownloadStageView.FAILED,
                    DownloadStageView.FAILED,
                ),
            )

            onNodeWithText("$downloading · 2 · 3 failed").assertIsDisplayed()
        }

    @Test
    fun `nothing failed`() =
        runAndroidComposeUiTest<ComponentActivity> {
            show(List(5) { DownloadStageView.RUNNING })

            onNodeWithText("$downloading · 5").assertIsDisplayed()
        }

    @Test
    @Config(qualifiers = "w1280dp-h800dp-land")
    fun `the tablet's header reads the same`() =
        runAndroidComposeUiTest<ComponentActivity> {
            show(listOf(DownloadStageView.QUEUED, DownloadStageView.FAILED))

            onNodeWithText("$downloading · 1 · 1 failed").assertIsDisplayed()
        }

    private fun AndroidComposeUiTest<ComponentActivity>.show(statuses: List<DownloadStageView>) {
        setContent {
            FindroidTheme {
                DownloadsScreenLayout(
                    state =
                        DownloadsState(
                            queueItems =
                                statuses.map { status ->
                                    ActiveDownload(
                                        item =
                                            dummyEpisode.copy(
                                                id = UUID.randomUUID().toString().toItemId(),
                                            ),
                                        progress = DownloadProgress(stage = status),
                                        downloadId = 1L,
                                    )
                                },
                        ),
                    onItemClick = {},
                    onShowClick = {},
                    onItemsDelete = {},
                    onSortOrderChange = {},
                    onCancelDownload = {},
                    onDismissDownload = {},
                    onRetryDownload = {},
                    onRetryClick = {},
                    onBrowseLibraryClick = {},
                    onStorageClick = {},
                )
            }
        }
    }
}
