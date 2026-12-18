package dev.jdtech.jellyfin.settings.presentation.settings

import android.os.Build
import dagger.hilt.android.lifecycle.HiltViewModel
import dev.jdtech.jellyfin.settings.R
import dev.jdtech.jellyfin.settings.domain.models.PermissionDefinitions
import dev.jdtech.jellyfin.settings.presentation.enums.AppVariant
import dev.jdtech.jellyfin.settings.presentation.enums.DeviceType
import dev.jdtech.jellyfin.settings.presentation.models.PreferenceGroup
import dev.jdtech.jellyfin.settings.presentation.models.PreferenceSwitch
import javax.inject.Inject

/**
 * The top settings page: a row per page below it ([SettingsPage]), the rows that open Users,
 * Servers, the profile lock and About, and the Ask for user on start switch. Each page below has
 * its own view model (#969).
 */
@HiltViewModel
class SettingsViewModel @Inject constructor(tree: SettingsTree) : SettingsPageViewModel(tree) {
    override val groups: List<PreferenceGroup> =
        listOf(
            PreferenceGroup(
                preferences =
                    listOf(
                        pageCategory(
                            SettingsPage.LANGUAGE,
                            iconDrawableId = R.drawable.ic_languages,
                        ),
                    ),
            ),
            PreferenceGroup(
                preferences =
                    listOf(
                        pageCategory(
                            SettingsPage.INTERFACE,
                            iconDrawableId = R.drawable.ic_layout_dashboard,
                        ),
                    ),
            ),
            PreferenceGroup(
                preferences =
                    listOf(pageCategory(SettingsPage.PLAYER, iconDrawableId = R.drawable.ic_play)),
            ),
            PreferenceGroup(
                preferences =
                    listOf(
                        screenCategory(
                            R.string.users,
                            SettingsEvent.NavigateToUsers,
                            iconDrawableId = R.drawable.ic_user,
                        ),
                        PreferenceSwitch(
                            nameStringResource = R.string.pref_ask_user_on_start,
                            descriptionStringRes = R.string.pref_ask_user_on_start_summary,
                            backendPreference = appPreferences.askUserOnStart,
                        ),
                        // CE (#299). Profile lock on phone, where it can be a pattern (#330).
                        screenCategory(
                            if (appVariant == AppVariant.TV) R.string.ce_settings_profile_pin
                            else R.string.ce_settings_profile_lock,
                            SettingsEvent.NavigateToProfilePin,
                            descriptionStringRes = R.string.ce_settings_profile_pin_summary,
                            iconDrawableId = R.drawable.ic_lock,
                        ),
                    ),
            ),
            PreferenceGroup(
                preferences =
                    listOf(
                        screenCategory(
                            R.string.settings_category_servers,
                            SettingsEvent.NavigateToServers,
                            iconDrawableId = R.drawable.ic_server,
                        ),
                    ),
            ),
            PreferenceGroup(
                preferences =
                    listOf(
                        pageCategory(
                            SettingsPage.DOWNLOADS,
                            iconDrawableId = R.drawable.ic_download,
                            supportedDeviceTypes = listOf(DeviceType.PHONE),
                        ),
                    ),
            ),
            PreferenceGroup(
                preferences =
                    listOf(
                        pageCategory(SettingsPage.NETWORK, iconDrawableId = R.drawable.ic_network),
                    ),
            ),
            PreferenceGroup(
                preferences =
                    listOf(
                        pageCategory(SettingsPage.CACHE, iconDrawableId = R.drawable.ic_hard_drive),
                    ),
            ),
        ) +
            // Show the Permissions category only if at least one permission applies on this Android
            // version.
            (if (PermissionDefinitions.all.any { Build.VERSION.SDK_INT >= it.minSdk }) {
                listOf(
                    PreferenceGroup(
                        preferences =
                            listOf(
                                pageCategory(
                                    SettingsPage.PERMISSIONS,
                                    iconDrawableId = R.drawable.ic_shield_check,
                                ),
                            ),
                    ),
                )
            } else {
                emptyList()
            }) +
            listOf(
                PreferenceGroup(
                    preferences =
                        listOf(
                            screenCategory(
                                R.string.about,
                                SettingsEvent.NavigateToAbout,
                                iconDrawableId = R.drawable.ic_info,
                            ),
                        ),
                ),
            )
}
