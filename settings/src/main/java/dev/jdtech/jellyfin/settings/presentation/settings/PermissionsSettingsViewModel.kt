package dev.jdtech.jellyfin.settings.presentation.settings

import dagger.hilt.android.lifecycle.HiltViewModel
import dev.jdtech.jellyfin.settings.domain.models.PermissionDefinitions
import dev.jdtech.jellyfin.settings.presentation.models.PreferenceGroup
import dev.jdtech.jellyfin.settings.presentation.models.PreferencePermission
import javax.inject.Inject

/** The Permissions page: one row per runtime permission the app asks for. */
@HiltViewModel
class PermissionsSettingsViewModel @Inject constructor(tree: SettingsTree) :
    SettingsPageViewModel(tree) {

    override val groups: List<PreferenceGroup> =
        listOf(
            PreferenceGroup(
                preferences =
                    PermissionDefinitions.all.map { permission ->
                        PreferencePermission(permission = permission)
                    },
            ),
        )
}
