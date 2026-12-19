package dev.jdtech.jellyfin.settings.presentation.settings

import android.os.Build
import dagger.hilt.android.lifecycle.HiltViewModel
import dev.jdtech.jellyfin.settings.R
import dev.jdtech.jellyfin.settings.domain.AppPreferences
import dev.jdtech.jellyfin.settings.presentation.models.PreferenceAppLanguage
import dev.jdtech.jellyfin.settings.presentation.models.PreferenceGroup
import dev.jdtech.jellyfin.settings.presentation.models.PreferenceSelect
import javax.inject.Inject

/** The Language page: the app language and the preferred audio and subtitle languages. */
@HiltViewModel
class LanguageSettingsViewModel @Inject constructor(tree: SettingsTree) :
    SettingsPageViewModel(tree) {

    override val groups: List<PreferenceGroup> =
        listOf(
            PreferenceGroup(
                preferences =
                    listOf(
                        PreferenceAppLanguage(
                            nameStringResource = R.string.app_language,
                            iconDrawableId = R.drawable.ic_languages,
                            enabled = Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU,
                        ),
                    ),
            ),
            PreferenceGroup(
                preferences =
                    listOf(
                        PreferenceSelect(
                            nameStringResource = R.string.settings_preferred_audio_language,
                            iconDrawableId = R.drawable.ic_speaker,
                            backendPreference = appPreferences.preferredAudioLanguage,
                            options = R.array.languages,
                            optionValues = R.array.languages_values,
                            optionsIncludeNull = true,
                            leadingOptions =
                                listOf(
                                    AppPreferences.ORIGINAL_LANGUAGE to
                                        R.string.ce_pref_audio_language_original,
                                ),
                        ),
                        PreferenceSelect(
                            nameStringResource = R.string.settings_preferred_subtitle_language,
                            iconDrawableId = R.drawable.ic_closed_caption,
                            backendPreference = appPreferences.preferredSubtitleLanguage,
                            options = R.array.languages,
                            optionValues = R.array.languages_values,
                            optionsIncludeNull = true,
                        ),
                    ),
            ),
        )
}
