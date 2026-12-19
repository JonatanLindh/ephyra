package dev.jdtech.jellyfin.ce.presentation.settings

import android.view.KeyEvent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.tv.material3.Button
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.OutlinedButton
import androidx.tv.material3.Surface
import androidx.tv.material3.SurfaceDefaults
import androidx.tv.material3.Text
import dev.jdtech.jellyfin.ce.presentation.player.TvRemoteButtons
import dev.jdtech.jellyfin.presentation.theme.spacings
import dev.jdtech.jellyfin.settings.R as SettingsR
import dev.jdtech.jellyfin.settings.presentation.models.PreferenceRemoteButton

/**
 * CE (#1216): picks the remote button for [preference] by pressing it. The D-pad, OK and Back still
 * move between Clear and Cancel and close the dialog, so they can't be picked, nor can the media
 * keys ([TvRemoteButtons.isAssignable]). A button another action has asks for a second press, which
 * moves it here. [takenBy] gives the name of the action a button does now, if any.
 */
@Composable
fun TvRemoteButtonDialog(
    preference: PreferenceRemoteButton,
    takenBy: (keyCode: Int) -> Int?,
    onAssign: (keyCode: Int) -> Unit,
    onDismiss: () -> Unit,
) {
    val capture = remember { RemoteButtonCapture(takenBy) }
    var outcome by remember { mutableStateOf<RemoteButtonCapture.Outcome?>(null) }
    val cancelFocus = remember { FocusRequester() }
    LaunchedEffect(Unit) { cancelFocus.requestFocus() }

    Dialog(onDismissRequest = onDismiss) {
        Surface(
            modifier =
                Modifier.width(560.dp).onPreviewKeyEvent { event ->
                    if (event.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                    val key = event.nativeKeyEvent
                    when (val result = capture.onKeyDown(key.keyCode, key.repeatCount)) {
                        RemoteButtonCapture.Outcome.PassThrough -> false
                        RemoteButtonCapture.Outcome.Held -> true
                        is RemoteButtonCapture.Outcome.Assign -> {
                            onAssign(result.keyCode)
                            true
                        }
                        else -> {
                            outcome = result
                            true
                        }
                    }
                },
            shape = RoundedCornerShape(12.dp),
            colors = SurfaceDefaults.colors(containerColor = MaterialTheme.colorScheme.surface),
        ) {
            Column(modifier = Modifier.padding(MaterialTheme.spacings.large)) {
                Text(
                    text = stringResource(preference.nameStringResource),
                    style = MaterialTheme.typography.headlineSmall,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                Spacer(modifier = Modifier.height(MaterialTheme.spacings.medium))
                val message =
                    when (val shown = outcome) {
                        RemoteButtonCapture.Outcome.Reserved ->
                            stringResource(SettingsR.string.ce_tv_button_reserved)
                        is RemoteButtonCapture.Outcome.AlreadyTaken ->
                            stringResource(
                                SettingsR.string.ce_tv_button_in_use,
                                remoteButtonName(shown.keyCode),
                                stringResource(shown.byName),
                            )
                        else -> stringResource(SettingsR.string.ce_tv_button_press)
                    }
                Text(
                    text = message,
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(modifier = Modifier.height(MaterialTheme.spacings.large))
                Row(horizontalArrangement = Arrangement.spacedBy(MaterialTheme.spacings.small)) {
                    OutlinedButton(
                        onClick = { onAssign(0) },
                        enabled = preference.value != 0,
                    ) {
                        Text(text = stringResource(SettingsR.string.ce_tv_button_clear))
                    }
                    Button(
                        onClick = onDismiss,
                        modifier = Modifier.focusRequester(cancelFocus),
                    ) {
                        Text(text = stringResource(SettingsR.string.cancel))
                    }
                }
            }
        }
    }
}

/** CE (#1216): the name of a remote button, as the settings show it. */
@Composable
fun remoteButtonName(keyCode: Int): String =
    when (keyCode) {
        KeyEvent.KEYCODE_PROG_RED -> stringResource(SettingsR.string.ce_tv_button_red)
        KeyEvent.KEYCODE_PROG_GREEN -> stringResource(SettingsR.string.ce_tv_button_green)
        KeyEvent.KEYCODE_PROG_YELLOW -> stringResource(SettingsR.string.ce_tv_button_yellow)
        KeyEvent.KEYCODE_PROG_BLUE -> stringResource(SettingsR.string.ce_tv_button_blue)
        KeyEvent.KEYCODE_CHANNEL_UP -> stringResource(SettingsR.string.ce_tv_button_channel_up)
        KeyEvent.KEYCODE_CHANNEL_DOWN -> stringResource(SettingsR.string.ce_tv_button_channel_down)
        KeyEvent.KEYCODE_MEDIA_AUDIO_TRACK ->
            stringResource(SettingsR.string.ce_tv_button_audio_track)
        KeyEvent.KEYCODE_CAPTIONS -> stringResource(SettingsR.string.ce_tv_button_captions)
        else -> {
            val name = KeyEvent.keyCodeToString(keyCode)
            keyNameLabel(name)
                ?: stringResource(SettingsR.string.ce_tv_button_other, name.removePrefix(PREFIX))
        }
    }

/**
 * A readable label for Android's name of a key ("KEYCODE_INFO" is "Info"), or null for a digit or
 * an unknown key, which Android names by its number: those read as "Button 1".
 */
internal fun keyNameLabel(keyCodeName: String): String? {
    val name = keyCodeName.removePrefix(PREFIX)
    if (name.isEmpty() || name.all { it.isDigit() }) return null
    return name.replace('_', ' ').lowercase().replaceFirstChar { it.uppercase() }
}

private const val PREFIX = "KEYCODE_"

/**
 * CE (#1216): what a key-down in [TvRemoteButtonDialog] does. Plain Kotlin, so it can be tested
 * without Compose.
 */
internal class RemoteButtonCapture(private val takenBy: (keyCode: Int) -> Int?) {
    sealed interface Outcome {
        /** A key the dialog itself needs (moving between its buttons, OK, Back). */
        data object PassThrough : Outcome

        /** A key the player keeps for itself, such as play/pause. */
        data object Reserved : Outcome

        /** A key held down: its repeats are not more presses, so they don't answer the question. */
        data object Held : Outcome

        /** Another action has this button: a second press moves it. */
        data class AlreadyTaken(val keyCode: Int, val byName: Int) : Outcome

        data class Assign(val keyCode: Int) : Outcome
    }

    private var confirming: Int? = null

    fun onKeyDown(keyCode: Int, repeatCount: Int = 0): Outcome {
        if (keyCode in NAVIGATION) return Outcome.PassThrough
        if (repeatCount > 0) return Outcome.Held
        if (!TvRemoteButtons.isAssignable(keyCode)) return Outcome.Reserved
        val other = takenBy(keyCode)
        if (other != null && confirming != keyCode) {
            confirming = keyCode
            return Outcome.AlreadyTaken(keyCode, other)
        }
        return Outcome.Assign(keyCode)
    }

    private companion object {
        val NAVIGATION =
            setOf(
                KeyEvent.KEYCODE_DPAD_UP,
                KeyEvent.KEYCODE_DPAD_DOWN,
                KeyEvent.KEYCODE_DPAD_LEFT,
                KeyEvent.KEYCODE_DPAD_RIGHT,
                KeyEvent.KEYCODE_DPAD_CENTER,
                KeyEvent.KEYCODE_ENTER,
                KeyEvent.KEYCODE_NUMPAD_ENTER,
                KeyEvent.KEYCODE_BACK,
                KeyEvent.KEYCODE_ESCAPE,
            )
    }
}
