package dev.jdtech.jellyfin.presentation.player

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.AnimatedVisibilityScope
import androidx.compose.animation.EnterExitState
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.dismiss
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import dev.jdtech.jellyfin.core.presentation.ephyra.EphyraMotion
import dev.jdtech.jellyfin.player.local.R
import dev.jdtech.jellyfin.player.local.domain.NowPlaying
import dev.jdtech.jellyfin.settings.domain.VideoQualities
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first

/**
 * The quality picker over the player. It opens and closes with [visibleState] as the player's
 * Material dialogs do (#1221): the dim fades, the dialog fades in while it grows.
 */
@Composable
internal fun PlayerQualityPicker(
    visibleState: MutableTransitionState<Boolean>,
    selectedBitrate: Int,
    nowPlaying: () -> NowPlaying?,
    onSelect: (Int) -> Unit,
    onDismiss: () -> Unit,
) {
    AnimatedVisibility(
        visibleState = visibleState,
        enter = EnterTransition.None,
        exit = ExitTransition.None,
    ) {
        QualityPickerContent(selectedBitrate, nowPlaying, onSelect, onDismiss)
    }
}

@Composable
private fun AnimatedVisibilityScope.QualityPickerContent(
    selectedBitrate: Int,
    nowPlaying: () -> NowPlaying?,
    onSelect: (Int) -> Unit,
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    val words =
        remember(context) {
            object : NowPlaying.Words {
                override val original: String
                    get() = context.getString(R.string.ce_now_playing_original)

                override val converted: String
                    get() = context.getString(R.string.ce_now_playing_converted)

                override val download: String
                    get() = context.getString(R.string.ce_now_playing_download)

                override fun upTo(bitrate: String) =
                    context.getString(R.string.ce_now_playing_up_to, bitrate)
            }
        }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    // The decoded size can arrive after the picker opens, and playback can advance to another item.
    val playing by
        produceState(nowPlaying(), lifecycle) {
            lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
                while (true) {
                    value = nowPlaying()
                    delay(1_000L)
                }
            }
        }

    val title = stringResource(R.string.select_video_quality)
    val initialFocus = remember { FocusRequester() }
    val focusIndex = VideoQualities.bitrates.indexOf(selectedBitrate).coerceAtLeast(0)
    val listState = rememberLazyListState(initialFirstVisibleItemIndex = focusIndex)
    // Again when the picker opens during its exit animation, which keeps this content.
    val opening = transition.targetState == EnterExitState.Visible
    LaunchedEffect(opening) {
        if (!opening) return@LaunchedEffect
        // The list kept its scroll from before the exit: bring the selected row back.
        listState.scrollToItem(focusIndex)
        snapshotFlow { listState.layoutInfo.visibleItemsInfo.any { it.index == focusIndex } }
            .first { it }
        initialFocus.requestFocus()
    }

    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Spacer(
            Modifier.animateEnterExit(
                    enter =
                        fadeIn(
                            tween(EphyraMotion.DURATION_MEDIUM, easing = EphyraMotion.EasingEnter),
                        ),
                    exit = PlayerDialogMotion.exit(),
                )
                .fillMaxSize()
                .background(MaterialTheme.colorScheme.scrim.copy(alpha = 0.6f))
                .pointerInput(onDismiss) { detectTapGestures { onDismiss() } },
        )
        Surface(
            modifier =
                Modifier.animateEnterExit(
                        enter = PlayerDialogMotion.enter(),
                        exit = PlayerDialogMotion.exit(),
                    )
                    .windowInsetsPadding(WindowInsets.safeDrawing)
                    .padding(24.dp)
                    .widthIn(max = 400.dp)
                    .fillMaxWidth()
                    .semantics {
                        paneTitle = title
                        dismiss {
                            onDismiss()
                            true
                        }
                    },
            shape = MaterialTheme.shapes.extraLarge,
            color = MaterialTheme.colorScheme.surfaceContainerHigh,
        ) {
            Column(Modifier.padding(vertical = 12.dp)) {
                Text(
                    text = title,
                    modifier =
                        Modifier.padding(horizontal = 24.dp, vertical = 6.dp).semantics {
                            heading()
                        },
                    style = MaterialTheme.typography.headlineSmall,
                )
                playing?.text(words)?.let { text ->
                    Text(
                        text = text,
                        modifier = Modifier.padding(horizontal = 24.dp, vertical = 4.dp),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        style = MaterialTheme.typography.labelMedium,
                    )
                }
                LazyColumn(
                    modifier = Modifier.fillMaxWidth().weight(1f, fill = false).selectableGroup(),
                    state = listState,
                ) {
                    itemsIndexed(VideoQualities.bitrates, key = { _, bitrate -> bitrate }) {
                        index,
                        bitrate ->
                        val selected = bitrate == selectedBitrate
                        val focus =
                            if (index == focusIndex) Modifier.focusRequester(initialFocus)
                            else Modifier
                        Row(
                            modifier =
                                focus
                                    .fillMaxWidth()
                                    .heightIn(min = 48.dp)
                                    .selectable(
                                        selected = selected,
                                        role = Role.RadioButton,
                                        onClick = { onSelect(bitrate) },
                                    )
                                    .padding(horizontal = 24.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            RadioButton(selected = selected, onClick = null)
                            Text(
                                text =
                                    VideoQualities.label(bitrate)
                                        ?: stringResource(R.string.video_quality_original),
                                modifier =
                                    Modifier.padding(start = 16.dp, top = 8.dp, bottom = 8.dp),
                                style = MaterialTheme.typography.bodyLarge,
                            )
                        }
                    }
                }
            }
        }
    }
}
