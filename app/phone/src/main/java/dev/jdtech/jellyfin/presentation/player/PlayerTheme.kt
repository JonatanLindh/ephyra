package dev.jdtech.jellyfin.presentation.player

import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.TransformOrigin
import dev.jdtech.jellyfin.core.presentation.ephyra.EphyraMotion
import dev.jdtech.jellyfin.presentation.theme.FindroidTheme

/**
 * CE (#1221): the theme of the player's own Compose UI (the quality picker, the subtitle sheet, the
 * episode sheet, the "Up next" card). The player is dark-only (VISION §3.4): the dark scheme, or
 * the wallpaper's dark scheme when Dynamic colours is on, as the player's View dialogs and seek bar
 * get it.
 */
@Composable
fun PlayerTheme(dynamicColor: Boolean, content: @Composable () -> Unit) {
    FindroidTheme(darkTheme = true, dynamicColor = dynamicColor, content = content)
}

/**
 * CE (#1221): the player's Material dialogs (speed, sleep timer, audio) open with Material's fade
 * pattern: fade in while growing from 80 %, with the emphasized decelerate easing, and fade out
 * with the emphasized accelerate one. The player's own dialogs and overlays enter and leave the
 * same way, with VISION's durations. [transformOrigin] is the point they grow from: the centre for
 * a dialog, the docked corner or edge for the others.
 */
object PlayerDialogMotion {
    private const val INITIAL_SCALE = 0.8f

    fun enter(transformOrigin: TransformOrigin = TransformOrigin.Center): EnterTransition =
        fadeIn(tween(EphyraMotion.DURATION_MEDIUM, easing = EphyraMotion.EasingEnter)) +
            scaleIn(
                tween(EphyraMotion.DURATION_MEDIUM, easing = EphyraMotion.EasingEnter),
                initialScale = INITIAL_SCALE,
                transformOrigin = transformOrigin,
            )

    fun exit(): ExitTransition =
        fadeOut(tween(EphyraMotion.DURATION_SHORT, easing = EphyraMotion.EasingExit))
}
