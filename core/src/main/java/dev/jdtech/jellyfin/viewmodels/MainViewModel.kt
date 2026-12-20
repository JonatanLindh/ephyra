package dev.jdtech.jellyfin.viewmodels

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import dev.jdtech.jellyfin.application.profiles.service.ProfileLock
import dev.jdtech.jellyfin.application.server.port.CurrentServerSelection
import dev.jdtech.jellyfin.application.server.port.StoredServers
import dev.jdtech.jellyfin.application.server.port.StoredUsers
import dev.jdtech.jellyfin.application.settings.port.InterfaceSettings
import dev.jdtech.jellyfin.application.settings.port.SignedInUser
import dev.jdtech.jellyfin.core.presentation.spoiler.SpoilerReveals
import dev.jdtech.jellyfin.core.reachability.ServerReachability
import dev.jdtech.jellyfin.domain.catalog.model.PosterSize
import dev.jdtech.jellyfin.domain.server.model.Server
import dev.jdtech.jellyfin.domain.server.model.User
import javax.inject.Inject
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.mapLatest
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

@HiltViewModel
class MainViewModel
@Inject
constructor(
    private val currentServer: CurrentServerSelection,
    private val interfaceSettings: InterfaceSettings,
    private val signedInUser: SignedInUser,
    private val storedServers: StoredServers,
    private val storedUsers: StoredUsers,
    private val profileLock: ProfileLock,
    private val serverReachability: ServerReachability,
) : ViewModel() {
    private val _state = MutableStateFlow(MainState())
    val state = _state.asStateFlow()

    private val bannerDismissal = BannerDismissal()

    /**
     * CE (#281): what the screens show about the server. Apart from [MainState], so a probe result
     * recomposes the banner and not the navigation.
     */
    val serverStatus: StateFlow<ServerStatus> =
        combine(
                serverReachability.state.mapLatest { reachability ->
                    ServerStatus(
                        unreachable = reachability.unreachable,
                        confirmedUnreachable = reachability.confirmedUnreachable,
                        // Only asked when it is shown: the banner points at Downloads when there
                        // are any.
                        hasDownloads = !reachability.unreachable || hasDownloads(),
                    )
                },
                bannerDismissal.dismissed,
            ) { status, dismissed ->
                status.copy(bannerDismissed = dismissed && status.unreachable)
            }
            .stateIn(viewModelScope, SharingStarted.Eagerly, ServerStatus())

    /** The banner's Retry: asks whether the server is there, without waiting for the answer. */
    fun checkServer() = serverReachability.check()

    /** CE (#775): the user swiped or closed the unreachable banner. */
    fun dismissServerBanner() = bannerDismissal.dismiss(serverReachability.state.value.unreachable)

    /** CE (#775): the quiet indicator brings the banner back. */
    fun showServerBanner() = bannerDismissal.show()

    private suspend fun hasDownloads(): Boolean =
        try {
            val serverId = currentServer.get()
            serverId != null && storedServers.hasStoredMoviesOrShows(serverId)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            // Not knowing must not take the way to Downloads away.
            true
        }

    private val _uiState = MutableStateFlow<UiState>(UiState.Loading)
    val uiState = _uiState.asStateFlow()

    sealed class UiState {
        data class Normal(val server: Server?, val user: User?) : UiState()

        data object Loading : UiState()
    }

    init {
        check()
        // CE (#775): a dismissed banner stays away until the server has answered again.
        viewModelScope.launch {
            serverReachability.state
                .map { it.unreachable }
                .distinctUntilChanged()
                .collect(bannerDismissal::onReachability)
        }
        // CE (#618): reveals belong to the user who made them.
        viewModelScope.launch {
            signedInUser.observe().distinctUntilChanged().drop(1).collect { SpoilerReveals.clear() }
        }
    }

    fun loadServerAndUser() {
        viewModelScope.launch {
            val serverId = currentServer.get()
            serverId?.let { id ->
                storedServers.serverWithAddressAndUser(id)?.let { data ->
                    _uiState.emit(UiState.Normal(data.server, data.user))
                }
            }
        }
    }

    /**
     * Continuously derives [MainState] from the underlying preferences and database, so the state
     * (and anything derived from it, e.g. the setup/main navigation condition) reacts to changes as
     * soon as they happen.
     */
    private fun check() {
        viewModelScope.launch {
            _state.emit(MainState(isLoading = true))

            val setupFlags =
                currentServer.observe().flatMapLatest { serverId ->
                    if (serverId == null) {
                        storedServers.observeServersCount().map { serverCount ->
                            SetupFlags(
                                hasServers = serverCount > 0,
                                hasCurrentServer = false,
                                hasCurrentUser = false,
                            )
                        }
                    } else {
                        combine(
                            storedServers.observeServersCount(),
                            storedServers.observeServer(serverId),
                            storedUsers.observeCurrentUserId(serverId),
                        ) { serverCount, server, currentUserId ->
                            SetupFlags(
                                hasServers = serverCount > 0,
                                hasCurrentServer = server != null,
                                hasCurrentUser = currentUserId != null,
                            )
                        }
                    }
                }

            // Asking who is watching only makes sense when there is a choice: more than one saved
            // user on the current server.
            val askUserOnStart =
                combine(
                    interfaceSettings.askUserOnStart,
                    currentServer.observe().flatMapLatest { serverId ->
                        if (serverId == null) flowOf(0) else storedUsers.observeUsersCount(serverId)
                    },
                ) { enabled, usersCount ->
                    enabled && usersCount > 1
                }

            // CE (#299): the current profile has a PIN that this process has not been given yet.
            val profileLocked =
                currentServer.observe().flatMapLatest { serverId ->
                    if (serverId == null) {
                        flowOf(false)
                    } else {
                        combine(
                            storedUsers.observeCurrentUser(serverId),
                            profileLock.unlockedUserIds,
                        ) { user, unlockedUserIds ->
                            ProfileLock.isLockedOnStart(user, unlockedUserIds)
                        }
                    }
                }

            combine(
                    setupFlags,
                    interfaceSettings.dynamicColors,
                    interfaceSettings.showFavoritesTab,
                    askUserOnStart,
                    profileLocked,
                    interfaceSettings.hideSpoilers,
                    interfaceSettings.sideBackdrop,
                    interfaceSettings.posterSize,
                ) { values ->
                    val flags = values[0] as SetupFlags
                    val dynamicColors = values[1] as Boolean
                    val showFavoritesTab = values[2] as Boolean
                    val askUserOnStart = values[3] as Boolean
                    val profileLocked = values[4] as Boolean
                    val hideSpoilers = values[5] as Boolean
                    val sideBackdrop = values[6] as Boolean
                    val posterSize = values[7] as PosterSize
                    MainState(
                        isLoading = false,
                        isDynamicColors = dynamicColors,
                        hasServers = flags.hasServers,
                        hasCurrentServer = flags.hasCurrentServer,
                        hasCurrentUser = flags.hasCurrentUser,
                        showFavoritesTab = showFavoritesTab,
                        askUserOnStart = askUserOnStart,
                        profileLocked = profileLocked,
                        hideSpoilers = hideSpoilers,
                        sideBackdrop = sideBackdrop,
                        posterSize = posterSize,
                    )
                }
                .collect { mainState -> _state.emit(mainState) }
        }
    }

    private data class SetupFlags(
        val hasServers: Boolean,
        val hasCurrentServer: Boolean,
        val hasCurrentUser: Boolean,
    )
}

data class MainState(
    val isLoading: Boolean = true,
    val isDynamicColors: Boolean = true,
    val hasServers: Boolean = false,
    val hasCurrentServer: Boolean = false,
    val hasCurrentUser: Boolean = false,
    val showFavoritesTab: Boolean = true,
    val askUserOnStart: Boolean = false,
    /** CE (#299): the current profile asks for its PIN before Home shows. */
    val profileLocked: Boolean = false,
    /** CE (#618): unwatched episodes hide their still, title and overview. */
    val hideSpoilers: Boolean = false,
    /** CE (#622): item pages show the backdrop at 16:9 beside the text in landscape. */
    val sideBackdrop: Boolean = false,
    /** CE (#1240): how large the posters on Home and in the library grids are. */
    val posterSize: PosterSize = PosterSize.MEDIUM,
)

/**
 * CE (#281): the server as the screens see it.
 *
 * [unreachable] shows the banner. [confirmedUnreachable] also leaves out what needs the server
 * (downloading, trailers): not on one failed probe alone, which a slow server can cause.
 * [hasDownloads] is whether pointing at Downloads makes sense.
 */
data class ServerStatus(
    val unreachable: Boolean = false,
    val confirmedUnreachable: Boolean = false,
    val hasDownloads: Boolean = true,
    /** CE (#775): the user put the banner away for this outage. */
    val bannerDismissed: Boolean = false,
)

/**
 * CE (#775): the unreachable banner, put away by the user. It stays away across tabs, screens and
 * rotations, and comes back with the next outage: the server answering once clears it.
 */
class BannerDismissal {
    private val _dismissed = MutableStateFlow(false)
    val dismissed: StateFlow<Boolean> = _dismissed.asStateFlow()

    /** Only while [unreachable]: a dismissal that lands after the server answered is stale. */
    fun dismiss(unreachable: Boolean) {
        if (unreachable) _dismissed.value = true
    }

    fun show() {
        _dismissed.value = false
    }

    fun onReachability(unreachable: Boolean) {
        if (!unreachable) _dismissed.value = false
    }
}
