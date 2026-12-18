package dev.jdtech.jellyfin.settings.presentation.settings

import dagger.hilt.android.lifecycle.HiltViewModel
import dev.jdtech.jellyfin.settings.R
import dev.jdtech.jellyfin.settings.presentation.enums.DeviceType
import dev.jdtech.jellyfin.settings.presentation.models.PreferenceCategory
import dev.jdtech.jellyfin.settings.presentation.models.PreferenceGroup
import dev.jdtech.jellyfin.settings.presentation.models.PreferenceSwitch
import javax.inject.Inject

/**
 * CE (#332): the Detail pages page, under Interface: what the movie, show and episode pages show.
 */
@HiltViewModel
class DetailPagesSettingsViewModel @Inject constructor(tree: SettingsTree) :
    SettingsPageViewModel(tree) {

    override val groups: List<PreferenceGroup> =
        listOf(
            PreferenceGroup(
                preferences =
                    listOf(
                        PreferenceSwitch(
                            nameStringResource = R.string.ce_pref_detail_critic_rating,
                            descriptionStringRes = R.string.ce_pref_detail_critic_rating_summary,
                            backendPreference = appPreferences.detailCriticRating,
                        ),
                        PreferenceSwitch(
                            nameStringResource = R.string.ce_pref_detail_tagline,
                            descriptionStringRes = R.string.ce_pref_detail_tagline_summary,
                            backendPreference = appPreferences.detailTagline,
                        ),
                        PreferenceSwitch(
                            nameStringResource = R.string.ce_pref_detail_studios,
                            descriptionStringRes = R.string.ce_pref_detail_studios_summary,
                            backendPreference = appPreferences.detailStudios,
                        ),
                        PreferenceSwitch(
                            nameStringResource = R.string.ce_pref_detail_air_schedule,
                            descriptionStringRes = R.string.ce_pref_detail_air_schedule_summary,
                            backendPreference = appPreferences.detailAirSchedule,
                        ),
                        PreferenceSwitch(
                            nameStringResource = R.string.ce_pref_detail_watch_history,
                            descriptionStringRes = R.string.ce_pref_detail_watch_history_summary,
                            backendPreference = appPreferences.detailWatchHistory,
                        ),
                        // A TV has no browser, so its pages have no links.
                        PreferenceSwitch(
                            nameStringResource = R.string.ce_pref_detail_external_links,
                            descriptionStringRes = R.string.ce_pref_detail_external_links_summary,
                            supportedDeviceTypes = listOf(DeviceType.PHONE),
                            backendPreference = appPreferences.detailExternalLinks,
                        ),
                        PreferenceSwitch(
                            nameStringResource = R.string.cast_and_crew,
                            descriptionStringRes = R.string.cast_and_crew_summary,
                            backendPreference = appPreferences.displayCastAndCrew,
                        ),
                        // CE (#510): off by default, and part of the cast and crew.
                        PreferenceSwitch(
                            nameStringResource = R.string.ce_pref_detail_credits,
                            descriptionStringRes = R.string.ce_pref_detail_credits_summary,
                            dependencies = listOf(appPreferences.displayCastAndCrew),
                            backendPreference = appPreferences.detailCredits,
                        ),
                        // CE (#331): MDBList, on a page of its own.
                        PreferenceCategory(
                            nameStringResource = R.string.ce_pref_external_ratings,
                            descriptionStringRes = R.string.ce_pref_external_ratings_summary,
                            onClick = { send(SettingsEvent.NavigateToExternalRatings) },
                        ),
                    ),
            ),
            PreferenceGroup(
                preferences =
                    listOf(
                        PreferenceSwitch(
                            nameStringResource = R.string.ce_pref_detail_extras,
                            descriptionStringRes = R.string.ce_pref_detail_extras_summary,
                            backendPreference = appPreferences.detailExtras,
                        ),
                        PreferenceSwitch(
                            nameStringResource = R.string.ce_pref_detail_collections,
                            descriptionStringRes = R.string.ce_pref_detail_collections_summary,
                            backendPreference = appPreferences.detailCollections,
                        ),
                        PreferenceSwitch(
                            nameStringResource = R.string.ce_pref_detail_similar,
                            descriptionStringRes = R.string.ce_pref_detail_similar_summary,
                            backendPreference = appPreferences.detailSimilar,
                        ),
                    ),
            ),
        )
}
