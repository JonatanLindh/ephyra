package dev.jdtech.jellyfin.setup.di

import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import dev.jdtech.jellyfin.application.device.port.RuntimePermissions
import dev.jdtech.jellyfin.domain.server.port.ServerSession
import dev.jdtech.jellyfin.settings.domain.AppPreferences
import dev.jdtech.jellyfin.settings.domain.models.PermissionDefinitions
import dev.jdtech.jellyfin.settings.domain.models.Preference
import dev.jdtech.jellyfin.setup.domain.LocalNetworkAccess
import dev.jdtech.jellyfin.setup.domain.LocalNetworkAccessImpl
import dev.jdtech.jellyfin.setup.domain.ServerLocalNetworkBlock
import dev.jdtech.jellyfin.setup.presentation.permission.PermissionDecision
import dev.jdtech.jellyfin.setup.presentation.permission.PermissionRequest
import javax.inject.Singleton
import kotlinx.coroutines.flow.Flow

@Module
@InstallIn(SingletonComponent::class)
object PermissionModule {
    /** The permissions that gate app entry, in the order they are asked. */
    @Provides
    @Singleton
    fun providePermissionRequests(appPreferences: AppPreferences): List<PermissionRequest> =
        listOf(
            PermissionRequest(
                permission = PermissionDefinitions.localNetwork,
                decision =
                    PreferencePermissionDecision(
                        appPreferences,
                        appPreferences.localNetworkPermissionDecided,
                    ),
            ),
        )

    /** CE (#376): the state of the local network permission, for the setup screens. */
    @Provides
    @Singleton
    fun provideLocalNetworkAccess(permissions: RuntimePermissions): LocalNetworkAccess =
        LocalNetworkAccessImpl(permissions)

    /** CE (#571): whether the denied permission is what keeps the server in use out of reach. */
    @Provides
    @Singleton
    fun provideServerLocalNetworkBlock(
        access: LocalNetworkAccess,
        serverSession: ServerSession,
    ): ServerLocalNetworkBlock =
        ServerLocalNetworkBlock(access = access, serverAddress = { serverSession.baseUrl })
}

/** #969: a [PermissionDecision] kept in [preference], read and written on every call. */
private class PreferencePermissionDecision(
    private val preferences: AppPreferences,
    private val preference: Preference<Boolean>,
) : PermissionDecision {
    override val decided: Boolean
        get() = preferences.getValue(preference)

    override fun observe(): Flow<Boolean> = preferences.observe(preference)

    override fun decide() = preferences.setValue(preference, true)
}
