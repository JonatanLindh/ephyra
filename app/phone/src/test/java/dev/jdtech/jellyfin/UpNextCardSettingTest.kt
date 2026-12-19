package dev.jdtech.jellyfin

import android.app.Application
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import dev.jdtech.jellyfin.settings.domain.AppPreferences
import dev.jdtech.jellyfin.settings.presentation.enums.AppVariant
import dev.jdtech.jellyfin.settings.presentation.models.PreferenceSwitch
import dev.jdtech.jellyfin.settings.presentation.settings.PlayerSettingsViewModel
import dev.jdtech.jellyfin.settings.presentation.settings.SettingsTree
import kotlin.test.assertNotNull
import kotlin.test.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import org.robolectric.annotation.Config
import org.robolectric.junit.jupiter.RobolectricExtension

/** CE (#1222): the switch that hides the "Up next" card, on the phone and on TV. */
@ExtendWith(RobolectricExtension::class)
@Config(sdk = [34], application = Application::class)
class UpNextCardSettingTest {

    private lateinit var context: Context
    private lateinit var appPreferences: AppPreferences

    @BeforeEach
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        val sp = context.getSharedPreferences("up_next_card_test", Context.MODE_PRIVATE)
        appPreferences = AppPreferences(sp)
    }

    private fun upNextSwitch(variant: AppVariant): PreferenceSwitch? {
        val viewModel = PlayerSettingsViewModel(context, SettingsTree(appPreferences, variant))
        viewModel.loadPreferences()
        return viewModel.state.value.preferenceGroups
            .flatMap { it.preferences }
            .filterIsInstance<PreferenceSwitch>()
            .firstOrNull { it.backendPreference == appPreferences.playerUpNextCard }
    }

    @Test
    fun `the phone has the switch, on by default`() {
        val switch = upNextSwitch(AppVariant.PHONE)
        assertNotNull(switch)
        assertTrue(switch.value)
    }

    @Test
    fun `the TV app has the switch, on by default`() {
        val switch = upNextSwitch(AppVariant.TV)
        assertNotNull(switch)
        assertTrue(switch.value)
    }
}
