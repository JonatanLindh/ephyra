package dev.jdtech.jellyfin.settings.presentation.settings

import dagger.hilt.android.lifecycle.HiltViewModel
import dev.jdtech.jellyfin.settings.R
import dev.jdtech.jellyfin.settings.presentation.enums.DeviceType
import dev.jdtech.jellyfin.settings.presentation.models.PreferenceFileEdit
import dev.jdtech.jellyfin.settings.presentation.models.PreferenceGroup
import dev.jdtech.jellyfin.settings.presentation.models.PreferenceSelect
import javax.inject.Inject

/** The mpv options page, under Player. */
@HiltViewModel
class MpvSettingsViewModel @Inject constructor(tree: SettingsTree) : SettingsPageViewModel(tree) {

    override val groups: List<PreferenceGroup> =
        listOf(
            PreferenceGroup(
                preferences =
                    listOf(
                        PreferenceSelect(
                            nameStringResource = R.string.pref_player_mpv_hwdec,
                            backendPreference = appPreferences.playerMpvHwdec,
                            options = R.array.mpv_hwdec,
                            optionValues = R.array.mpv_hwdec,
                        ),
                        PreferenceSelect(
                            nameStringResource = R.string.pref_player_mpv_vo,
                            backendPreference = appPreferences.playerMpvVo,
                            options = R.array.mpv_vos,
                            optionValues = R.array.mpv_vos,
                        ),
                        PreferenceSelect(
                            nameStringResource = R.string.pref_player_mpv_ao,
                            backendPreference = appPreferences.playerMpvAo,
                            options = R.array.mpv_aos,
                            optionValues = R.array.mpv_aos,
                        ),
                    ),
            ),
            PreferenceGroup(
                nameStringResource = R.string.advanced,
                preferences =
                    listOf(
                        PreferenceFileEdit(
                            nameStringResource = R.string.edit_file_title,
                            // CE (#421): the TV has no file editor.
                            supportedDeviceTypes = listOf(DeviceType.PHONE),
                            filePath = "mpv/mpv.conf",
                            onClick = {
                                send(SettingsEvent.NavigateToSettingsFileEdit(it.filePath))
                            },
                        ),
                        PreferenceFileEdit(
                            nameStringResource = R.string.edit_file_title,
                            // CE (#421): the TV has no file editor.
                            supportedDeviceTypes = listOf(DeviceType.PHONE),
                            filePath = "mpv/input.conf",
                            onClick = {
                                send(SettingsEvent.NavigateToSettingsFileEdit(it.filePath))
                            },
                        ),
                    ),
            ),
        )
}
