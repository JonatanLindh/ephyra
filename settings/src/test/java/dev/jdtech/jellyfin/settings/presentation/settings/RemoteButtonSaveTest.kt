package dev.jdtech.jellyfin.settings.presentation.settings

import android.content.SharedPreferences
import dev.jdtech.jellyfin.settings.R
import dev.jdtech.jellyfin.settings.domain.AppPreferences
import dev.jdtech.jellyfin.settings.presentation.enums.AppVariant
import dev.jdtech.jellyfin.settings.presentation.models.PreferenceRemoteButton
import java.lang.reflect.Proxy
import kotlin.test.assertEquals
import org.junit.jupiter.api.Test

/** CE (#1216): a remote button does one action, so saving it clears it from the others. */
class RemoteButtonSaveTest {
    private val stored = mutableMapOf<String, Any?>()

    private val sharedPreferences =
        Proxy.newProxyInstance(javaClass.classLoader, arrayOf(SharedPreferences::class.java)) {
            _,
            method,
            args ->
            when (method.name) {
                "getInt" -> stored[args!![0]] ?: args[1]
                "edit" -> editor()
                else -> error("not used: ${method.name}")
            }
        } as SharedPreferences

    private fun editor(): SharedPreferences.Editor {
        val put = mutableMapOf<String, Any?>()
        lateinit var editor: SharedPreferences.Editor
        editor =
            Proxy.newProxyInstance(
                javaClass.classLoader,
                arrayOf(SharedPreferences.Editor::class.java),
            ) { _, method, args ->
                when (method.name) {
                    "putInt" -> {
                        put[args!![0] as String] = args[1]
                        editor
                    }
                    "apply" -> stored.putAll(put)
                    "commit" -> stored.putAll(put).let { true }
                    else -> error("not used: ${method.name}")
                }
            } as SharedPreferences.Editor
        return editor
    }

    private val preferences = AppPreferences(sharedPreferences)
    private val tree = SettingsTree(preferences, AppVariant.TV)

    private fun row(preference: dev.jdtech.jellyfin.settings.domain.models.Preference<Int>) =
        PreferenceRemoteButton(
            nameStringResource = R.string.ce_pref_player_tv_button_next_audio,
            backendPreference = preference,
        )

    @Test
    fun `a button moves from the action that had it`() {
        tree.save(row(preferences.playerTvButtonNextAudio).copy(value = RED))
        tree.save(row(preferences.playerTvButtonSubtitleMenu).copy(value = RED))

        assertEquals(0, preferences.getValue(preferences.playerTvButtonNextAudio))
        assertEquals(RED, preferences.getValue(preferences.playerTvButtonSubtitleMenu))
    }

    @Test
    fun `other buttons stay where they are`() {
        tree.save(row(preferences.playerTvButtonNextAudio).copy(value = RED))
        tree.save(row(preferences.playerTvButtonNextSubtitle).copy(value = GREEN))

        assertEquals(RED, preferences.getValue(preferences.playerTvButtonNextAudio))
        assertEquals(GREEN, preferences.getValue(preferences.playerTvButtonNextSubtitle))
    }

    @Test
    fun `clearing a button clears only that action`() {
        tree.save(row(preferences.playerTvButtonNextAudio).copy(value = RED))
        tree.save(row(preferences.playerTvButtonAudioMenu).copy(value = GREEN))

        tree.save(row(preferences.playerTvButtonAudioMenu).copy(value = 0))

        assertEquals(RED, preferences.getValue(preferences.playerTvButtonNextAudio))
        assertEquals(0, preferences.getValue(preferences.playerTvButtonAudioMenu))
    }

    @Test
    fun `every action has its own preference`() {
        assertEquals(5, preferences.playerTvButtons.map { it.backendName }.toSet().size)
    }

    private companion object {
        // android.view.KeyEvent.KEYCODE_PROG_RED and KEYCODE_PROG_GREEN.
        const val RED = 183
        const val GREEN = 184
    }
}
