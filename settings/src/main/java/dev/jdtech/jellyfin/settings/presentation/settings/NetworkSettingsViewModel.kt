package dev.jdtech.jellyfin.settings.presentation.settings

import dagger.hilt.android.lifecycle.HiltViewModel
import dev.jdtech.jellyfin.settings.R
import dev.jdtech.jellyfin.settings.presentation.models.PreferenceGroup
import dev.jdtech.jellyfin.settings.presentation.models.PreferenceLongInput
import javax.inject.Inject

/** The Network page: the timeouts of requests to the server. */
@HiltViewModel
class NetworkSettingsViewModel @Inject constructor(tree: SettingsTree) :
    SettingsPageViewModel(tree) {

    override val groups: List<PreferenceGroup> =
        listOf(
            PreferenceGroup(
                preferences =
                    listOf(
                        PreferenceLongInput(
                            nameStringResource = R.string.settings_request_timeout,
                            backendPreference = appPreferences.requestTimeout,
                            suffixRes = R.string.ms,
                        ),
                        PreferenceLongInput(
                            nameStringResource = R.string.settings_connect_timeout,
                            backendPreference = appPreferences.connectTimeout,
                            suffixRes = R.string.ms,
                        ),
                        PreferenceLongInput(
                            nameStringResource = R.string.settings_socket_timeout,
                            backendPreference = appPreferences.socketTimeout,
                            suffixRes = R.string.ms,
                        ),
                    ),
            ),
        )
}
