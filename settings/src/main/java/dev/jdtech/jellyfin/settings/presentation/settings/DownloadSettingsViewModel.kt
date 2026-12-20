package dev.jdtech.jellyfin.settings.presentation.settings

import android.content.Context
import android.os.StatFs
import android.text.format.Formatter
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import dev.jdtech.jellyfin.models.UiText
import dev.jdtech.jellyfin.settings.R
import dev.jdtech.jellyfin.settings.domain.VideoQualities
import dev.jdtech.jellyfin.settings.presentation.enums.DeviceType
import dev.jdtech.jellyfin.settings.presentation.models.PreferenceDynamicSelect
import dev.jdtech.jellyfin.settings.presentation.models.PreferenceGroup
import dev.jdtech.jellyfin.settings.presentation.models.PreferenceIntInput
import dev.jdtech.jellyfin.settings.presentation.models.PreferenceIntSelect
import dev.jdtech.jellyfin.settings.presentation.models.PreferenceSwitch
import javax.inject.Inject
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** The Downloads page (phone only). */
@HiltViewModel
class DownloadSettingsViewModel(
    private val context: Context,
    tree: SettingsTree,
    /** Where the storage is read; a test passes its own, so it knows when the read is done. */
    private val ioDispatcher: CoroutineDispatcher,
) : SettingsPageViewModel(tree) {
    @Inject
    constructor(
        @ApplicationContext context: Context,
        tree: SettingsTree,
    ) : this(context, tree, Dispatchers.IO)

    override val groups: List<PreferenceGroup> =
        listOf(
            PreferenceGroup(
                preferences =
                    listOf(
                        PreferenceSwitch(
                            nameStringResource = R.string.download_mobile_data,
                            supportedDeviceTypes = listOf(DeviceType.PHONE),
                            backendPreference = appPreferences.downloadOverMobileData,
                        ),
                        PreferenceSwitch(
                            nameStringResource = R.string.download_roaming,
                            dependencies = listOf(appPreferences.downloadOverMobileData),
                            supportedDeviceTypes = listOf(DeviceType.PHONE),
                            backendPreference = appPreferences.downloadWhenRoaming,
                        ),
                    ),
            ),
            PreferenceGroup(
                preferences =
                    listOf(
                        PreferenceDynamicSelect(
                            nameStringResource = R.string.pref_download_storage_location,
                            iconDrawableId = R.drawable.ic_hard_drive,
                            supportedDeviceTypes = listOf(DeviceType.PHONE),
                            backendPreference = appPreferences.downloadStorageIndex,
                            dynamicOptions =
                                emptyList(), // filled in on each load, see dynamicOptions()
                        ),
                        // CE (#1241): a quality for every download, so the dialog stops asking.
                        PreferenceIntSelect(
                            nameStringResource = R.string.ce_pref_download_quality,
                            descriptionStringRes = R.string.ce_pref_download_quality_summary,
                            supportedDeviceTypes = listOf(DeviceType.PHONE),
                            backendPreference = appPreferences.downloadQuality,
                            options = downloadQualityOptions,
                        ),
                        PreferenceIntInput(
                            nameStringResource = R.string.pref_download_max_concurrent,
                            supportedDeviceTypes = listOf(DeviceType.PHONE),
                            backendPreference = appPreferences.maxConcurrentDownloads,
                        ),
                        PreferenceSwitch(
                            nameStringResource = R.string.pref_download_smart,
                            descriptionStringRes = R.string.pref_download_smart_summary,
                            supportedDeviceTypes = listOf(DeviceType.PHONE),
                            backendPreference = appPreferences.smartDownloads,
                        ),
                        PreferenceIntInput(
                            nameStringResource = R.string.pref_download_smart_keep,
                            descriptionStringRes = R.string.pref_download_smart_keep_summary,
                            dependencies = listOf(appPreferences.smartDownloads),
                            supportedDeviceTypes = listOf(DeviceType.PHONE),
                            backendPreference = appPreferences.smartDownloadsKeepReady,
                            suffixRes = R.string.episodes,
                            suffixPluralsRes = R.plurals.ce_episodes_count,
                        ),
                        PreferenceSwitch(
                            nameStringResource = R.string.pref_download_transcode_dovi,
                            descriptionStringRes = R.string.pref_download_transcode_dovi_summary,
                            supportedDeviceTypes = listOf(DeviceType.PHONE),
                            backendPreference = appPreferences.downloadTranscodeDolbyVision,
                        ),
                    ),
            ),
        )

    /** CE (#1241): ask each time, then the ladder, labelled as the download dialog has it. */
    private val downloadQualityOptions: List<Pair<Int, UiText>>
        get() =
            listOf(
                VideoQualities.ASK_FOR_DOWNLOAD to
                    UiText.StringResource(R.string.ce_pref_download_quality_ask),
            ) +
                VideoQualities.bitrates.map { bitrate ->
                    bitrate to
                        (VideoQualities.label(bitrate)?.let { UiText.DynamicString(it) }
                            ?: UiText.StringResource(R.string.ce_pref_player_quality_original))
                }

    /** The storage to download to, with the free space of each. Disk calls: off the main thread. */
    override suspend fun dynamicOptions(): List<Pair<String?, String>> =
        withContext(ioDispatcher) { storageOptions() }

    private fun storageOptions(): List<Pair<String?, String>> {
        val dirs = context.getExternalFilesDirs(null)
        return dirs.mapIndexedNotNull { index, dir ->
            if (dir == null) return@mapIndexedNotNull null
            val free =
                try {
                    Formatter.formatFileSize(context, StatFs(dir.path).availableBytes)
                } catch (_: Exception) {
                    return@mapIndexedNotNull null
                }
            val label =
                if (index == 0) {
                    context.getString(R.string.pref_download_internal_storage, free)
                } else {
                    // index + 1 for 1-based display ("SD card 1", "SD card 2", ...)
                    context.getString(R.string.pref_download_sd_card, index + 1, free)
                }
            Pair(index.toString(), label)
        }
    }

    override fun onAction(action: SettingsAction) {
        if (
            action is SettingsAction.OnUpdate &&
                action.preference is PreferenceSwitch &&
                action.preference.backendPreference == appPreferences.smartDownloads &&
                action.preference.value
        ) {
            // Smart Downloads only removes what is watched from this moment on.
            appPreferences.setValue(appPreferences.smartDownloadsSince, System.currentTimeMillis())
        }
        super.onAction(action)
    }
}
