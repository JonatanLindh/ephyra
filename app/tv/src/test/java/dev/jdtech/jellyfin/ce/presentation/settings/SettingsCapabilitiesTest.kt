package dev.jdtech.jellyfin.ce.presentation.settings

import android.app.Application
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import dev.jdtech.jellyfin.domain.server.model.ServerCapabilities
import dev.jdtech.jellyfin.settings.R as SettingsR
import dev.jdtech.jellyfin.settings.domain.AppPreferences
import dev.jdtech.jellyfin.settings.domain.Constants
import dev.jdtech.jellyfin.settings.presentation.enums.AppVariant
import dev.jdtech.jellyfin.settings.presentation.models.PreferenceSelect
import dev.jdtech.jellyfin.settings.presentation.settings.InterfaceSettingsViewModel
import dev.jdtech.jellyfin.settings.presentation.settings.PlayerSettingsViewModel
import dev.jdtech.jellyfin.settings.presentation.settings.SettingsTree
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import org.robolectric.annotation.Config
import org.robolectric.junit.jupiter.RobolectricExtension

/**
 * #769: the settings of a feature the server lacks are not shown, on both variants, and the
 * auto-play select has no "Use server setting" for a server without that setting. With
 * [ServerCapabilities.ALL] (Jellyfin) everything is as before. The capabilities are read on every
 * load, so a switch of server shows on the next one.
 */
@OptIn(ExperimentalCoroutinesApi::class)
@ExtendWith(RobolectricExtension::class)
@Config(sdk = [34], application = Application::class)
class SettingsCapabilitiesTest {
    private lateinit var context: Context
    private lateinit var appPreferences: AppPreferences
    private var capabilities = ServerCapabilities.ALL

    @BeforeEach
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        appPreferences =
            AppPreferences(context.getSharedPreferences("capabilities", Context.MODE_PRIVATE))
    }

    private fun tree(variant: AppVariant) = SettingsTree(appPreferences, variant) { capabilities }

    private fun player(variant: AppVariant) = PlayerSettingsViewModel(context, tree(variant))

    private fun interfacePage(variant: AppVariant) =
        InterfaceSettingsViewModel(context, tree(variant))

    private fun PlayerSettingsViewModel.playerGroups(): List<Int?> {
        loadPreferences()
        return state.value.preferenceGroups.map { it.nameStringResource }
    }

    private fun PlayerSettingsViewModel.autoPlayNext(): PreferenceSelect {
        loadPreferences()
        return state.value.preferenceGroups
            .flatMap { it.preferences }
            .filterIsInstance<PreferenceSelect>()
            .first { it.nameStringResource == SettingsR.string.pref_player_autoplay_next }
    }

    private fun InterfaceSettingsViewModel.interfaceSettings(): List<Int> {
        loadPreferences()
        return state.value.preferenceGroups.flatMap { it.preferences }.map { it.nameStringResource }
    }

    @Test
    fun `Jellyfin shows the segment and trickplay settings on both variants`() = runTest {
        for (variant in AppVariant.entries) {
            val groups = player(variant).playerGroups()

            assertTrue(groups.contains(SettingsR.string.media_segments), "$variant")
            assertTrue(groups.contains(SettingsR.string.trickplay), "$variant")
        }
    }

    @Test
    fun `without media segments or trickplay their settings are gone on both variants`() = runTest {
        for (variant in AppVariant.entries) {
            capabilities = ServerCapabilities.ALL.copy(mediaSegments = false)
            val viewModel = player(variant)
            var groups = viewModel.playerGroups()
            assertFalse(groups.contains(SettingsR.string.media_segments), "$variant")
            assertTrue(groups.contains(SettingsR.string.trickplay), "$variant")

            // The next load follows the server in use now.
            capabilities = ServerCapabilities.ALL.copy(trickplay = false)
            groups = viewModel.playerGroups()
            assertTrue(groups.contains(SettingsR.string.media_segments), "$variant")
            assertFalse(groups.contains(SettingsR.string.trickplay), "$variant")
        }
    }

    @Test
    fun `Jellyfin's auto-play select keeps its server choice and summary`() = runTest {
        for (variant in AppVariant.entries) {
            val select = player(variant).autoPlayNext()

            assertEquals(SettingsR.array.player_autoplay_next, select.options)
            assertEquals(SettingsR.array.player_autoplay_next_values, select.optionValues)
            assertEquals(
                SettingsR.string.pref_player_autoplay_next_summary,
                select.descriptionStringRes,
            )
            assertEquals(Constants.PlayerAutoPlayNext.SERVER, select.value)
        }
    }

    @Test
    fun `without the server setting auto-play offers Always and Never`() = runTest {
        capabilities = ServerCapabilities.ALL.copy(autoPlayNextSetting = false)
        for (variant in AppVariant.entries) {
            val select = player(variant).autoPlayNext()

            assertEquals(SettingsR.array.ce_player_autoplay_next_local, select.options)
            assertEquals(
                listOf(Constants.PlayerAutoPlayNext.ON, Constants.PlayerAutoPlayNext.OFF),
                context.resources.getStringArray(select.optionValues).toList(),
            )
            assertNull(select.descriptionStringRes)
            // The stored default follows the server; the player then plays on, as Always.
            assertEquals(Constants.PlayerAutoPlayNext.ON, select.value)
        }
        // Showing it changed nothing that is stored.
        assertEquals(
            Constants.PlayerAutoPlayNext.SERVER,
            appPreferences.getValue(appPreferences.playerAutoPlayNext),
        )
    }

    @Test
    fun `without theme songs the TV has no theme music switch`() = runTest {
        assertTrue(
            interfacePage(AppVariant.TV)
                .interfaceSettings()
                .contains(SettingsR.string.pref_tv_theme_music),
        )

        capabilities = ServerCapabilities.ALL.copy(themeSongs = false)
        val names = interfacePage(AppVariant.TV).interfaceSettings()

        assertFalse(names.contains(SettingsR.string.pref_tv_theme_music))
        // The rest of its group stays.
        assertTrue(names.isNotEmpty())
    }
}
