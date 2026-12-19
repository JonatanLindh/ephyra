package dev.jdtech.jellyfin.settings.presentation.settings

import android.content.Context
import androidx.annotation.StringRes
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import dev.jdtech.jellyfin.domain.playback.model.QualityNetwork
import dev.jdtech.jellyfin.models.UiText
import dev.jdtech.jellyfin.settings.R
import dev.jdtech.jellyfin.settings.domain.KeepPlayerLandscape
import dev.jdtech.jellyfin.settings.domain.VideoQualities
import dev.jdtech.jellyfin.settings.domain.models.Preference as PreferenceBackend
import dev.jdtech.jellyfin.settings.presentation.enums.AppVariant
import dev.jdtech.jellyfin.settings.presentation.enums.DeviceType
import dev.jdtech.jellyfin.settings.presentation.models.PreferenceGroup
import dev.jdtech.jellyfin.settings.presentation.models.PreferenceIntInput
import dev.jdtech.jellyfin.settings.presentation.models.PreferenceIntSelect
import dev.jdtech.jellyfin.settings.presentation.models.PreferenceLongInput
import dev.jdtech.jellyfin.settings.presentation.models.PreferenceRemoteButton
import dev.jdtech.jellyfin.settings.presentation.models.PreferenceSelect
import dev.jdtech.jellyfin.settings.presentation.models.PreferenceSwitch
import dev.jdtech.jellyfin.settings.presentation.models.ServerFeature
import javax.inject.Inject

/** The Player page. Subtitle style and mpv options are pages of their own. */
@HiltViewModel
class PlayerSettingsViewModel
@Inject
constructor(
    @ApplicationContext context: Context,
    tree: SettingsTree,
    castBuild: CastBuild = CastBuild.None,
) : SettingsPageViewModel(tree) {
    /**
     * CE (#363): only where the player can get a wide window. Worked out once: a foldable shows it
     * folded or not (its hinge sensor), so folding does not change the answer.
     */
    private val keepLandscapeDeviceTypes =
        if (appVariant == AppVariant.PHONE && KeepPlayerLandscape.isShown(context)) {
            listOf(DeviceType.PHONE)
        } else {
            emptyList()
        }

    /** CE (#626): only in a build that has Cast, see [CastBuild]. */
    private val castDeviceTypes =
        if (appVariant == AppVariant.PHONE && castBuild.isIncluded()) {
            listOf(DeviceType.PHONE)
        } else {
            emptyList()
        }

    /** CE (#837): the player's quality ladder, labelled as the player's quality picker has it. */
    private val qualityOptions: List<Pair<Int, UiText>> =
        VideoQualities.bitrates.map { bitrate ->
            bitrate to
                (VideoQualities.label(bitrate)?.let { UiText.DynamicString(it) }
                    ?: UiText.StringResource(R.string.ce_pref_player_quality_original))
        }

    override val groups: List<PreferenceGroup> =
        listOf(
            PreferenceGroup(
                preferences =
                    listOf(
                        // The phone opens its own subtitle style screen; the TV turns this event
                        // into the Subtitle style page (SubtitleStyleSettingsViewModel).
                        screenCategory(
                            R.string.subtitle_style,
                            SettingsEvent.NavigateToSubtitleStyle,
                            descriptionStringRes = R.string.subtitle_style_summary,
                            iconDrawableId = R.drawable.ic_closed_caption,
                        ),
                    ),
            ),
            // CE (#837): a default quality per kind of network. A TV has no mobile data, and keeps
            // the one value it had.
            PreferenceGroup(
                nameStringResource = R.string.ce_pref_player_quality_group,
                preferences =
                    listOf(
                        PreferenceIntSelect(
                            nameStringResource = R.string.ce_pref_player_quality_wifi,
                            descriptionStringRes = R.string.ce_pref_player_quality_wifi_summary,
                            supportedDeviceTypes = listOf(DeviceType.PHONE),
                            backendPreference = appPreferences.maxBitrate(QualityNetwork.WIFI),
                            options = qualityOptions,
                        ),
                        PreferenceIntSelect(
                            nameStringResource = R.string.ce_pref_player_quality_mobile,
                            descriptionStringRes = R.string.ce_pref_player_quality_mobile_summary,
                            supportedDeviceTypes = listOf(DeviceType.PHONE),
                            backendPreference = appPreferences.maxBitrate(QualityNetwork.MOBILE),
                            options = qualityOptions,
                        ),
                    ),
            ),
            PreferenceGroup(
                preferences =
                    listOf(
                        PreferenceSelect(
                            nameStringResource = R.string.pref_player_backend,
                            backendPreference = appPreferences.playerBackend,
                            options = R.array.player_backend_names,
                            optionValues = R.array.player_backends,
                        ),
                        PreferenceSwitch(
                            nameStringResource = R.string.pref_player_direct_play_dovi,
                            descriptionStringRes = R.string.pref_player_direct_play_dovi_summary,
                            backendPreference = appPreferences.playerDirectPlayDolbyVision,
                        ),
                        PreferenceSwitch(
                            nameStringResource = R.string.pref_player_tv_match_refresh_rate,
                            descriptionStringRes =
                                R.string.pref_player_tv_match_refresh_rate_summary,
                            supportedDeviceTypes = listOf(DeviceType.TV),
                            backendPreference = appPreferences.playerTvMatchRefreshRate,
                        ),
                        PreferenceSwitch(
                            nameStringResource = R.string.ce_pref_player_keep_landscape,
                            descriptionStringRes = R.string.ce_pref_player_keep_landscape_summary,
                            supportedDeviceTypes = keepLandscapeDeviceTypes,
                            backendPreference = appPreferences.playerKeepLandscape,
                        ),
                        pageCategory(SettingsPage.MPV),
                    ),
            ),
            PreferenceGroup(
                nameStringResource = R.string.gestures,
                preferences =
                    listOf(
                        PreferenceSwitch(
                            nameStringResource = R.string.player_gestures,
                            backendPreference = appPreferences.playerGestures,
                            supportedDeviceTypes = listOf(DeviceType.PHONE),
                        ),
                        PreferenceSwitch(
                            nameStringResource = R.string.player_gestures_vb,
                            descriptionStringRes = R.string.player_gestures_vb_summary,
                            dependencies = listOf(appPreferences.playerGestures),
                            supportedDeviceTypes = listOf(DeviceType.PHONE),
                            backendPreference = appPreferences.playerGesturesVB,
                        ),
                        PreferenceSwitch(
                            nameStringResource = R.string.player_gestures_seek,
                            descriptionStringRes = R.string.player_gestures_seek_summary,
                            dependencies = listOf(appPreferences.playerGestures),
                            supportedDeviceTypes = listOf(DeviceType.PHONE),
                            backendPreference = appPreferences.playerGesturesSeek,
                        ),
                        PreferenceSwitch(
                            nameStringResource = R.string.player_gestures_zoom,
                            descriptionStringRes = R.string.player_gestures_zoom_summary,
                            dependencies = listOf(appPreferences.playerGestures),
                            supportedDeviceTypes = listOf(DeviceType.PHONE),
                            backendPreference = appPreferences.playerGesturesZoom,
                        ),
                        PreferenceSelect(
                            nameStringResource = R.string.player_gestures_hold,
                            dependencies = listOf(appPreferences.playerGestures),
                            supportedDeviceTypes = listOf(DeviceType.PHONE),
                            backendPreference = appPreferences.playerGesturesHold,
                            options = R.array.player_gestures_hold,
                            optionValues = R.array.player_gestures_hold_values,
                        ),
                        PreferenceSwitch(
                            nameStringResource = R.string.player_brightness_remember,
                            dependencies =
                                listOf(
                                    appPreferences.playerGestures,
                                    appPreferences.playerGesturesVB,
                                ),
                            supportedDeviceTypes = listOf(DeviceType.PHONE),
                            backendPreference = appPreferences.playerGesturesBrightnessRemember,
                        ),
                        PreferenceSwitch(
                            nameStringResource = R.string.player_start_maximized,
                            descriptionStringRes = R.string.player_start_maximized_summary,
                            dependencies = listOf(appPreferences.playerGestures),
                            supportedDeviceTypes = listOf(DeviceType.PHONE),
                            backendPreference = appPreferences.playerGesturesStartMaximized,
                        ),
                    ),
            ),
            // CE (#1224): the buttons at the top right of the phone player, one switch each.
            PreferenceGroup(
                nameStringResource = R.string.ce_pref_player_buttons,
                preferences =
                    listOf(
                            R.string.ce_pref_player_button_lock to appPreferences.playerButtonLock,
                            R.string.ce_pref_player_button_pip to appPreferences.playerButtonPip,
                            R.string.ce_pref_player_button_quality to
                                appPreferences.playerButtonQuality,
                            R.string.ce_pref_player_button_speed to
                                appPreferences.playerButtonSpeed,
                            R.string.ce_pref_player_button_sleep_timer to
                                appPreferences.playerButtonSleepTimer,
                            R.string.ce_pref_player_button_audio to
                                appPreferences.playerButtonAudio,
                            R.string.ce_pref_player_button_subtitles to
                                appPreferences.playerButtonSubtitles,
                        )
                        .map { (name, preference) ->
                            PreferenceSwitch(
                                nameStringResource = name,
                                supportedDeviceTypes = listOf(DeviceType.PHONE),
                                backendPreference = preference,
                            )
                        },
            ),
            PreferenceGroup(
                nameStringResource = R.string.seeking,
                preferences =
                    listOf(
                        // CE (#127): TV uses the step selects below.
                        PreferenceLongInput(
                            nameStringResource = R.string.seek_back_increment,
                            supportedDeviceTypes = listOf(DeviceType.PHONE),
                            backendPreference = appPreferences.playerSeekBackInc,
                            suffixRes = R.string.ms,
                        ),
                        PreferenceLongInput(
                            nameStringResource = R.string.seek_forward_increment,
                            supportedDeviceTypes = listOf(DeviceType.PHONE),
                            backendPreference = appPreferences.playerSeekForwardInc,
                            suffixRes = R.string.ms,
                        ),
                        // CE (#126): the TV remote's steps and OK key.
                        PreferenceSelect(
                            nameStringResource = R.string.seek_back_increment,
                            supportedDeviceTypes = listOf(DeviceType.TV),
                            backendPreference = appPreferences.playerTvSeekBackInc,
                            options = R.array.player_tv_seek_steps,
                            optionValues = R.array.player_tv_seek_steps_values,
                        ),
                        PreferenceSelect(
                            nameStringResource = R.string.seek_forward_increment,
                            supportedDeviceTypes = listOf(DeviceType.TV),
                            backendPreference = appPreferences.playerTvSeekForwardInc,
                            options = R.array.player_tv_seek_steps,
                            optionValues = R.array.player_tv_seek_steps_values,
                        ),
                        PreferenceSwitch(
                            nameStringResource = R.string.pref_player_tv_ok_pauses,
                            descriptionStringRes = R.string.pref_player_tv_ok_pauses_summary,
                            supportedDeviceTypes = listOf(DeviceType.TV),
                            backendPreference = appPreferences.playerTvOkPauses,
                        ),
                        PreferenceSwitch(
                            nameStringResource = R.string.pref_player_chapter_markers,
                            descriptionStringRes = R.string.pref_player_chapter_markers_summary,
                            backendPreference = appPreferences.playerChapterMarkers,
                        ),
                    ),
            ),
            // CE (#1216): remote buttons for player actions, set by pressing them. TV only.
            PreferenceGroup(
                nameStringResource = R.string.ce_pref_player_tv_buttons,
                preferences =
                    listOf(
                            R.string.ce_pref_player_tv_button_next_audio to
                                appPreferences.playerTvButtonNextAudio,
                            R.string.ce_pref_player_tv_button_next_subtitle to
                                appPreferences.playerTvButtonNextSubtitle,
                            R.string.ce_pref_player_tv_button_toggle_subtitles to
                                appPreferences.playerTvButtonToggleSubtitles,
                            R.string.ce_pref_player_tv_button_audio_menu to
                                appPreferences.playerTvButtonAudioMenu,
                            R.string.ce_pref_player_tv_button_subtitle_menu to
                                appPreferences.playerTvButtonSubtitleMenu,
                        )
                        .map { (name, preference) ->
                            PreferenceRemoteButton(
                                nameStringResource = name,
                                descriptionStringRes = R.string.ce_pref_player_tv_button_summary,
                                backendPreference = preference,
                            )
                        },
            ),
            PreferenceGroup(
                nameStringResource = R.string.media_segments,
                serverFeature = ServerFeature.MEDIA_SEGMENTS,
                preferences =
                    listOf(
                        // CE (#681): the segments on the seek bar.
                        PreferenceSwitch(
                            nameStringResource = R.string.pref_player_media_segments_on_seek_bar,
                            descriptionStringRes =
                                R.string.pref_player_media_segments_on_seek_bar_summary,
                            backendPreference = appPreferences.playerMediaSegmentsOnSeekBar,
                        ),
                        // CE (#271): one action per segment type is the only per-type control. The
                        // old global switches and type lists were migrated into these once
                        // (AppPreferences.migrateMediaSegmentActions).
                        mediaSegmentActionSelect(
                            R.string.pref_player_media_segments_action_intro,
                            appPreferences.playerMediaSegmentsIntroAction,
                        ),
                        mediaSegmentActionSelect(
                            R.string.pref_player_media_segments_action_outro,
                            appPreferences.playerMediaSegmentsOutroAction,
                        ),
                        mediaSegmentActionSelect(
                            R.string.pref_player_media_segments_action_recap,
                            appPreferences.playerMediaSegmentsRecapAction,
                        ),
                        mediaSegmentActionSelect(
                            R.string.pref_player_media_segments_action_preview,
                            appPreferences.playerMediaSegmentsPreviewAction,
                        ),
                        mediaSegmentActionSelect(
                            R.string.pref_player_media_segments_action_commercial,
                            appPreferences.playerMediaSegmentsCommercialAction,
                        ),
                        // Shared by phone and TV; TV shows it read-only, like its other number
                        // settings.
                        PreferenceLongInput(
                            nameStringResource =
                                R.string.pref_player_media_segments_skip_button_duration,
                            backendPreference =
                                appPreferences.playerMediaSegmentsSkipButtonDuration,
                            suffixRes = R.string.seconds,
                        ),
                        PreferenceSelect(
                            nameStringResource = R.string.pref_player_media_segments_auto_skip_mode,
                            supportedDeviceTypes = listOf(DeviceType.PHONE),
                            backendPreference = appPreferences.playerMediaSegmentsAutoSkipMode,
                            options = R.array.media_segments_auto_skip,
                            optionValues = R.array.media_segments_auto_skip_values,
                        ),
                        PreferenceLongInput(
                            nameStringResource =
                                R.string.pref_player_media_segments_next_episode_threshold,
                            backendPreference =
                                appPreferences.playerMediaSegmentsNextEpisodeThreshold,
                            suffixRes = R.string.ms,
                        ),
                    ),
            ),
            PreferenceGroup(
                nameStringResource = R.string.trickplay,
                serverFeature = ServerFeature.TRICKPLAY,
                preferences =
                    listOf(
                        PreferenceSwitch(
                            nameStringResource = R.string.pref_player_trickplay,
                            descriptionStringRes = R.string.pref_player_trickplay_summary,
                            // CE (#134): the TV player shows thumbnails while seeking too.
                            supportedDeviceTypes = listOf(DeviceType.PHONE, DeviceType.TV),
                            backendPreference = appPreferences.playerTrickplay,
                        ),
                        PreferenceSwitch(
                            nameStringResource = R.string.pref_player_gestures_seek_trickplay,
                            descriptionStringRes =
                                R.string.pref_player_gestures_seek_trickplay_summary,
                            dependencies = listOf(appPreferences.playerTrickplay),
                            supportedDeviceTypes = listOf(DeviceType.PHONE),
                            backendPreference = appPreferences.playerGesturesSeekTrickplay,
                        ),
                    ),
            ),
            PreferenceGroup(
                nameStringResource = R.string.pref_player_next_episode,
                preferences =
                    listOf(
                        PreferenceSelect(
                            nameStringResource = R.string.pref_player_autoplay_next,
                            descriptionStringRes = R.string.pref_player_autoplay_next_summary,
                            backendPreference = appPreferences.playerAutoPlayNext,
                            options = R.array.player_autoplay_next,
                            optionValues = R.array.player_autoplay_next_values,
                        ),
                        // CE (#1222): the card can be turned off; autoplay above stays as it is.
                        PreferenceSwitch(
                            nameStringResource = R.string.ce_pref_player_up_next_card,
                            descriptionStringRes = R.string.ce_pref_player_up_next_card_summary,
                            backendPreference = appPreferences.playerUpNextCard,
                        ),
                    ),
            ),
            PreferenceGroup(
                nameStringResource = R.string.pref_player_still_watching,
                preferences =
                    listOf(
                        PreferenceSwitch(
                            nameStringResource = R.string.pref_player_still_watching,
                            descriptionStringRes = R.string.pref_player_still_watching_summary,
                            backendPreference = appPreferences.stillWatchingEnabled,
                        ),
                        PreferenceIntInput(
                            nameStringResource = R.string.pref_player_still_watching_after_episodes,
                            descriptionStringRes =
                                R.string.pref_player_still_watching_after_episodes_summary,
                            dependencies = listOf(appPreferences.stillWatchingEnabled),
                            backendPreference = appPreferences.stillWatchingAfterEpisodes,
                            suffixRes = R.string.episodes,
                            suffixPluralsRes = R.plurals.ce_episodes_count,
                            zeroLabelRes = R.string.ce_number_off,
                        ),
                        PreferenceIntInput(
                            nameStringResource = R.string.pref_player_still_watching_after_minutes,
                            descriptionStringRes =
                                R.string.pref_player_still_watching_after_minutes_summary,
                            dependencies = listOf(appPreferences.stillWatchingEnabled),
                            backendPreference = appPreferences.stillWatchingAfterMinutes,
                            suffixRes = R.string.minutes,
                            zeroLabelRes = R.string.ce_number_off,
                        ),
                        PreferenceIntInput(
                            nameStringResource = R.string.pref_player_still_watching_prompt_timeout,
                            descriptionStringRes =
                                R.string.pref_player_still_watching_prompt_timeout_summary,
                            dependencies = listOf(appPreferences.stillWatchingEnabled),
                            backendPreference = appPreferences.stillWatchingPromptTimeoutSeconds,
                            suffixRes = R.string.seconds,
                        ),
                    ),
            ),
            PreferenceGroup(
                nameStringResource = R.string.picture_in_picture,
                preferences =
                    listOf(
                        PreferenceSwitch(
                            nameStringResource = R.string.picture_in_picture_gesture,
                            descriptionStringRes = R.string.picture_in_picture_gesture_summary,
                            supportedDeviceTypes = listOf(DeviceType.PHONE),
                            backendPreference = appPreferences.playerPipGesture,
                        ),
                    ),
            ),
            // CE (#626)
            PreferenceGroup(
                nameStringResource = R.string.ce_pref_cast_group,
                preferences =
                    listOf(
                        PreferenceSwitch(
                            nameStringResource = R.string.ce_pref_cast_enabled,
                            descriptionStringRes = R.string.ce_pref_cast_enabled_summary,
                            supportedDeviceTypes = castDeviceTypes,
                            backendPreference = appPreferences.castEnabled,
                        ),
                        PreferenceIntInput(
                            nameStringResource = R.string.ce_pref_cast_max_bitrate,
                            descriptionStringRes = R.string.ce_pref_cast_max_bitrate_summary,
                            dependencies = listOf(appPreferences.castEnabled),
                            supportedDeviceTypes = castDeviceTypes,
                            backendPreference = appPreferences.castMaxBitrateMbps,
                            suffixRes = R.string.ce_pref_cast_max_bitrate_suffix,
                            zeroLabelRes = R.string.ce_number_no_limit,
                        ),
                        PreferenceSwitch(
                            nameStringResource = R.string.ce_pref_cast_hevc,
                            descriptionStringRes = R.string.ce_pref_cast_hevc_summary,
                            dependencies = listOf(appPreferences.castEnabled),
                            supportedDeviceTypes = castDeviceTypes,
                            backendPreference = appPreferences.castReceiverHevc,
                        ),
                    ),
            ),
            PreferenceGroup(
                nameStringResource = R.string.pref_player_background_group,
                preferences =
                    listOf(
                        PreferenceSwitch(
                            nameStringResource = R.string.pref_player_background_audio,
                            descriptionStringRes = R.string.pref_player_background_audio_summary,
                            supportedDeviceTypes = listOf(DeviceType.PHONE),
                            backendPreference = appPreferences.playerBackgroundAudio,
                        ),
                    ),
            ),
        )

    /** A Skip automatically / Ask to skip / Do nothing select for one media segment type. */
    private fun mediaSegmentActionSelect(
        @StringRes nameStringResource: Int,
        backendPreference: PreferenceBackend<String>,
    ) =
        PreferenceSelect(
            nameStringResource = nameStringResource,
            backendPreference = backendPreference,
            options = R.array.media_segments_action,
            optionValues = R.array.media_segments_action_values,
        )
}
