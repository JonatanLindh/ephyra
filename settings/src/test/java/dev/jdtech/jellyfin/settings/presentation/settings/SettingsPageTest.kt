package dev.jdtech.jellyfin.settings.presentation.settings

import dev.jdtech.jellyfin.settings.R
import kotlin.test.assertEquals
import org.junit.jupiter.api.Test

/** #969: a route's path of names finds the page it was made for, as the one tree walk did. */
class SettingsPageTest {
    @Test
    fun `every page is found again from its own path`() {
        for (page in SettingsPage.entries) {
            assertEquals(page, SettingsPage.of(page.path), "$page")
        }
    }

    @Test
    fun `the paths the screens navigate to`() {
        assertEquals(emptyList(), SettingsPage.ROOT.path)
        assertEquals(listOf(R.string.settings_category_player), SettingsPage.PLAYER.path)
        assertEquals(
            listOf(R.string.settings_category_interface, R.string.ce_settings_detail_pages),
            SettingsPage.DETAIL_PAGES.path,
        )
        assertEquals(
            listOf(R.string.settings_category_player, R.string.mpv_options),
            SettingsPage.MPV.path,
        )
        // The TV opens the subtitle style list from the Player page.
        assertEquals(
            SettingsPage.SUBTITLE_STYLE,
            SettingsPage.of(SettingsPage.PLAYER.path + R.string.subtitle_style),
        )
    }

    @Test
    fun `the top page's own name is the top page`() {
        // The phone opens Settings with the title of the page as its path.
        assertEquals(SettingsPage.ROOT, SettingsPage.of(listOf(R.string.title_settings)))
        assertEquals(SettingsPage.ROOT, SettingsPage.of(emptyList()))
        // And it ends the walk.
        assertEquals(
            SettingsPage.ROOT,
            SettingsPage.of(listOf(R.string.title_settings, R.string.settings_category_player)),
        )
        assertEquals(
            SettingsPage.PLAYER,
            SettingsPage.of(
                listOf(
                    R.string.settings_category_player,
                    R.string.title_settings,
                    R.string.mpv_options,
                ),
            ),
        )
    }

    @Test
    fun `a name that is no page below is skipped`() {
        // Detail pages is under Interface, not at the top.
        assertEquals(SettingsPage.ROOT, SettingsPage.of(listOf(R.string.ce_settings_detail_pages)))
        assertEquals(
            SettingsPage.PLAYER,
            SettingsPage.of(
                listOf(R.string.settings_category_player, R.string.settings_category_network),
            ),
        )
        assertEquals(
            SettingsPage.MPV,
            SettingsPage.of(
                listOf(R.string.settings_category_player, R.string.users, R.string.mpv_options),
            ),
        )
    }

    @Test
    fun `the Downloads screen opens the Downloads page`() {
        assertEquals(SettingsPage.DOWNLOADS, SettingsPage.of(listOf(R.string.title_download)))
    }
}
