package dev.jdtech.jellyfin.setup.presentation.addresses

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import dev.jdtech.jellyfin.domain.common.model.ServerAddressId
import dev.jdtech.jellyfin.domain.common.model.ServerId
import dev.jdtech.jellyfin.domain.common.model.toServerId
import dev.jdtech.jellyfin.models.UiText
import dev.jdtech.jellyfin.setup.R as SetupR
import dev.jdtech.jellyfin.setup.domain.AddressRejected
import dev.jdtech.jellyfin.setup.domain.LocalNetworkAccess
import dev.jdtech.jellyfin.setup.domain.SetupRepository
import dev.jdtech.jellyfin.setup.domain.blocks
import dev.jdtech.jellyfin.utils.LoadErrorText
import javax.inject.Inject
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import timber.log.Timber

@HiltViewModel
class ServerAddressesViewModel
@Inject
constructor(
    private val repository: SetupRepository,
    private val localNetworkAccess: LocalNetworkAccess,
) : ViewModel() {
    private val _state = MutableStateFlow(ServerAddressesState())
    val state = _state.asStateFlow()

    private var currentServerId: ServerId = "".toServerId()

    /**
     * CE (#984): selecting, removing and reading the list run one at a time, so a removal checks
     * the address in use after any selection before it, and a list read before a selection cannot
     * show its old mark after it.
     */
    private val addressWork = Mutex()

    fun loadAddresses(serverId: ServerId) {
        currentServerId = serverId
        viewModelScope.launch { addressWork.withLock { reload(serverId) } }
    }

    private suspend fun reload(serverId: ServerId) {
        try {
            _state.emit(
                ServerAddressesState(
                    addresses = repository.getAddresses(serverId),
                    currentAddressId = repository.getCurrentAddress(serverId)?.id,
                    autoSwitch = repository.getAutoSwitchAddress(serverId),
                ),
            )
        } catch (e: Exception) {
            Timber.e(e)
        }
    }

    /**
     * CE (#984): a tap makes the address the server's current one, as it did before upstream's
     * Compose screen (#1012) left the tap empty. For the server in use the app moves there too.
     */
    fun selectAddress(addressId: ServerAddressId) {
        viewModelScope.launch(Dispatchers.IO) {
            addressWork.withLock {
                _state.emit(_state.value.copy(error = null))
                try {
                    repository.setCurrentAddress(addressId)
                    reload(currentServerId)
                } catch (e: Exception) {
                    Timber.e(e)
                    _state.emit(_state.value.copy(error = listOf(LoadErrorText.reason(e))))
                }
            }
        }
    }

    /** CE (#1167): the order the app tries the addresses in, the first one preferred. */
    fun moveAddress(addressId: ServerAddressId, up: Boolean) {
        viewModelScope.launch(Dispatchers.IO) {
            addressWork.withLock {
                try {
                    repository.moveAddress(currentServerId, addressId, up)
                    reload(currentServerId)
                } catch (e: Exception) {
                    Timber.e(e)
                    _state.emit(_state.value.copy(error = listOf(LoadErrorText.reason(e))))
                }
            }
        }
    }

    fun setAutoSwitch(on: Boolean) {
        viewModelScope.launch(Dispatchers.IO) {
            addressWork.withLock {
                try {
                    repository.setAutoSwitchAddress(currentServerId, on)
                    reload(currentServerId)
                } catch (e: Exception) {
                    Timber.e(e)
                    _state.emit(_state.value.copy(error = listOf(LoadErrorText.reason(e))))
                }
            }
        }
    }

    fun deleteAddress(addressId: ServerAddressId) {
        viewModelScope.launch(Dispatchers.IO) {
            addressWork.withLock {
                _state.emit(_state.value.copy(error = null))
                try {
                    if (!repository.deleteAddress(addressId)) {
                        // CE (#390): say why instead of dropping the removal without a word. The
                        // repository checks it under its own lock (#1167): the automatic switch
                        // may have made this address current since the list was read.
                        reload(currentServerId)
                        setError(SetupR.string.ce_server_address_in_use)
                        return@withLock
                    }
                    reload(currentServerId)
                } catch (e: Exception) {
                    // The repository reads the address first (#1167), which throws when it is
                    // already gone: a second removal of the same row.
                    Timber.e(e)
                    _state.emit(_state.value.copy(error = listOf(LoadErrorText.reason(e))))
                }
            }
        }
    }

    fun addAddress(address: String) {
        viewModelScope.launch(Dispatchers.IO) {
            _state.emit(_state.value.copy(error = null))
            try {
                repository.addAddress(currentServerId, address)
                loadAddresses(currentServerId)
            } catch (e: AddressRejected) {
                when (e.reason) {
                    AddressRejected.Reason.NOT_FOUND ->
                        // CE (#376): an address on the local network, while access to it is
                        // denied, names the permission.
                        setError(
                            if (localNetworkAccess.blocks(address)) {
                                SetupR.string.ce_add_server_error_local_network
                            } else {
                                SetupR.string.add_server_error_not_found
                            },
                        )
                    // CE (#390): the dialog has closed, so say why nothing was added.
                    AddressRejected.Reason.ALREADY_SAVED ->
                        setError(SetupR.string.ce_server_address_already_added)
                }
            } catch (e: Exception) {
                Timber.e(e)
                // CE (#606): plain words, never the exception's own text (#377).
                _state.emit(_state.value.copy(error = listOf(LoadErrorText.reason(e))))
            }
        }
    }

    private suspend fun setError(resId: Int) {
        _state.emit(_state.value.copy(error = listOf(UiText.StringResource(resId))))
    }

    fun onAction(action: ServerAddressesAction) {
        when (action) {
            is ServerAddressesAction.OnServerClick -> {
                selectAddress(action.addressId)
            }
            is ServerAddressesAction.AddAddress -> {
                addAddress(action.address)
            }
            is ServerAddressesAction.DeleteAddress -> {
                deleteAddress(action.addressId)
            }
            is ServerAddressesAction.MoveAddress -> moveAddress(action.addressId, action.up)
            is ServerAddressesAction.SetAutoSwitch -> setAutoSwitch(action.on)
            else -> Unit
        }
    }
}
