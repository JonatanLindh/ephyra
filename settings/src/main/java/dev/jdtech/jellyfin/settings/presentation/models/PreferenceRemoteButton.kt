package dev.jdtech.jellyfin.settings.presentation.models

import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import dev.jdtech.jellyfin.settings.domain.models.Preference as PreferenceBackend
import dev.jdtech.jellyfin.settings.presentation.enums.DeviceType

/**
 * CE (#1216): a remote button for a player action, picked by pressing it on the remote. [value] is
 * the Android key code, 0 when no button is set. Saving one clears the same button from the other
 * actions (`SettingsTree.save`), so a button does one thing. TV only.
 */
data class PreferenceRemoteButton(
    @param:StringRes override val nameStringResource: Int,
    @param:StringRes override val descriptionStringRes: Int? = null,
    @param:DrawableRes override val iconDrawableId: Int? = null,
    override val enabled: Boolean = true,
    override val dependencies: List<PreferenceBackend<Boolean>> = emptyList(),
    override val supportedDeviceTypes: List<DeviceType> = listOf(DeviceType.TV),
    val backendPreference: PreferenceBackend<Int>,
    val value: Int = 0,
) : Preference
