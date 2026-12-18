package dev.jdtech.jellyfin.settings.presentation.settings

import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import dev.jdtech.jellyfin.settings.R
import dev.jdtech.jellyfin.settings.domain.AppCaches
import dev.jdtech.jellyfin.settings.presentation.models.PreferenceAction
import dev.jdtech.jellyfin.settings.presentation.models.PreferenceGroup
import dev.jdtech.jellyfin.settings.presentation.models.PreferenceIntInput
import dev.jdtech.jellyfin.settings.presentation.models.PreferenceSwitch
import javax.inject.Inject
import kotlinx.coroutines.launch

/** The Cache page: the image cache, the remembered Home rows and Clear cache. */
@HiltViewModel
class CacheSettingsViewModel
@Inject
constructor(tree: SettingsTree, private val appCaches: AppCaches = AppCaches.None) :
    SettingsPageViewModel(tree) {

    override val groups: List<PreferenceGroup> =
        listOf(
            PreferenceGroup(
                preferences =
                    listOf(
                        PreferenceSwitch(
                            nameStringResource = R.string.settings_use_cache_title,
                            descriptionStringRes = R.string.settings_use_cache_summary,
                            backendPreference = appPreferences.imageCache,
                        ),
                        PreferenceIntInput(
                            nameStringResource = R.string.settings_cache_size,
                            descriptionStringRes = R.string.settings_cache_size_message,
                            dependencies = listOf(appPreferences.imageCache),
                            backendPreference = appPreferences.imageCacheSize,
                            suffixRes = R.string.mb,
                        ),
                        PreferenceSwitch(
                            nameStringResource = R.string.settings_image_display_size_title,
                            descriptionStringRes = R.string.settings_image_display_size_summary,
                            backendPreference = appPreferences.imageDisplaySize,
                        ),
                        // CE (#251): the remembered Home rows, apart from the image cache, for
                        // those who'd rather wait for the server than see yesterday's rows first.
                        PreferenceSwitch(
                            nameStringResource = R.string.settings_home_cache_title,
                            descriptionStringRes = R.string.settings_home_cache_summary,
                            backendPreference = appPreferences.homeCache,
                        ),
                        PreferenceAction(
                            nameStringResource = R.string.settings_clear_cache_title,
                            descriptionStringRes = R.string.settings_clear_cache_summary,
                            onClick = { clearCache() },
                        ),
                    ),
            ),
        )

    private fun clearCache() {
        viewModelScope.launch {
            appCaches.clear()
            send(SettingsEvent.CacheCleared)
        }
    }
}
