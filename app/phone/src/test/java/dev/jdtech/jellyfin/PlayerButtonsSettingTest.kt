package dev.jdtech.jellyfin

import android.app.Application
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import dev.jdtech.jellyfin.settings.R as SettingsR
import dev.jdtech.jellyfin.settings.domain.AppPreferences
import dev.jdtech.jellyfin.settings.presentation.enums.AppVariant
import dev.jdtech.jellyfin.settings.presentation.models.PreferenceGroup
import dev.jdtech.jellyfin.settings.presentation.models.PreferenceSwitch
import dev.jdtech.jellyfin.settings.presentation.settings.PlayerSettingsViewModel
import dev.jdtech.jellyfin.settings.presentation.settings.SettingsTree
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import org.robolectric.annotation.Config
import org.robolectric.junit.jupiter.RobolectricExtension

/** CE (#1224): a switch per button at the top right of the phone player. */
@ExtendWith(RobolectricExtension::class)
@Config(sdk = [34], application = Application::class)
class PlayerButtonsSettingTest {

    private lateinit var context: Context
    private lateinit var appPreferences: AppPreferences

    @BeforeEach
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        val sp = context.getSharedPreferences("player_buttons_test", Context.MODE_PRIVATE)
        appPreferences = AppPreferences(sp)
    }

    private fun buttonsGroup(variant: AppVariant): PreferenceGroup? {
        val viewModel = PlayerSettingsViewModel(context, SettingsTree(appPreferences, variant))
        viewModel.loadPreferences()
        return viewModel.state.value.preferenceGroups.firstOrNull {
            it.nameStringResource == SettingsR.string.ce_pref_player_buttons
        }
    }

    @Test
    fun `the phone has a switch for each of the seven buttons, all on`() {
        val switches = buttonsGroup(AppVariant.PHONE)!!.preferences.map { it as PreferenceSwitch }

        assertEquals(
            listOf(
                appPreferences.playerButtonLock,
                appPreferences.playerButtonPip,
                appPreferences.playerButtonQuality,
                appPreferences.playerButtonSpeed,
                appPreferences.playerButtonSleepTimer,
                appPreferences.playerButtonAudio,
                appPreferences.playerButtonSubtitles,
            ),
            switches.map { it.backendPreference },
        )
        assertTrue(switches.all { it.value })
    }

    @Test
    fun `the TV player has no such buttons, so no group`() {
        assertNull(buttonsGroup(AppVariant.TV))
    }
}
