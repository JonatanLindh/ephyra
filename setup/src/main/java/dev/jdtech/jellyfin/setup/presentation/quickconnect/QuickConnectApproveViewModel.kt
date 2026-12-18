package dev.jdtech.jellyfin.setup.presentation.quickconnect

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import dev.jdtech.jellyfin.domain.server.model.ServerException
import dev.jdtech.jellyfin.domain.server.port.QuickConnectApproval
import dev.jdtech.jellyfin.domain.server.rule.serverExceptionOrNull
import dev.jdtech.jellyfin.models.UiText
import dev.jdtech.jellyfin.setup.R as SetupR
import dev.jdtech.jellyfin.setup.domain.SetupRepository
import dev.jdtech.jellyfin.utils.LoadErrorText
import javax.inject.Inject
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import timber.log.Timber

/**
 * CE (#855): approves a Quick Connect code that another device (a TV, a browser) shows, as the user
 * signed in here. That device is then signed in as this user, without typing a password on it.
 */
@HiltViewModel
class QuickConnectApproveViewModel @Inject constructor(private val repository: SetupRepository) :
    ViewModel() {
    private val _state = MutableStateFlow(QuickConnectApproveState())
    val state: StateFlow<QuickConnectApproveState> = _state.asStateFlow()

    /**
     * Whether to offer it. A server type without Quick Connect is not asked. When the server cannot
     * be asked, the entry stays: the error then shows when the code is sent.
     */
    fun load() {
        viewModelScope.launch {
            val available =
                repository.capabilities.quickConnect &&
                    try {
                        repository.getIsQuickConnectEnabled()
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        Timber.w(e, "Could not ask whether Quick Connect is on")
                        true
                    }
            _state.update { it.copy(available = available) }
        }
    }

    fun onAction(action: QuickConnectApproveAction) {
        when (action) {
            is QuickConnectApproveAction.OnCodeChange -> changeCode(action.code)
            is QuickConnectApproveAction.OnSubmit -> submit()
            is QuickConnectApproveAction.OnReset ->
                _state.update {
                    // A request in flight still ends in its own status; only its answer is lost.
                    if (it.status is QuickConnectApproveStatus.Busy) it
                    else it.copy(code = "", status = QuickConnectApproveStatus.Idle)
                }
        }
    }

    private fun changeCode(input: String) {
        _state.update { state ->
            if (
                state.status is QuickConnectApproveStatus.Busy ||
                    state.status is QuickConnectApproveStatus.Approved
            ) {
                return@update state
            }
            val code = input.filter { it in '0'..'9' }.take(QuickConnectApproveState.CODE_LENGTH)
            // A changed code is a new attempt: the error of the last one goes.
            if (code == state.code) state
            else state.copy(code = code, status = QuickConnectApproveStatus.Idle)
        }
    }

    private fun submit() {
        val current = _state.value
        if (!current.canSubmit) return
        _state.update { it.copy(status = QuickConnectApproveStatus.Busy) }
        viewModelScope.launch {
            val status =
                try {
                    when (repository.authorizeQuickConnect(current.code)) {
                        QuickConnectApproval.APPROVED -> QuickConnectApproveStatus.Approved
                        QuickConnectApproval.UNKNOWN_CODE ->
                            QuickConnectApproveStatus.Failed(
                                UiText.StringResource(
                                    SetupR.string.ce_quick_connect_approve_unknown,
                                ),
                            )
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    Timber.w(e, "Could not approve the Quick Connect code")
                    QuickConnectApproveStatus.Failed(errorText(e))
                }
            _state.update { it.copy(status = status) }
        }
    }

    /**
     * The server refuses with 401 or 403 when Quick Connect is turned off or this user may not
     * approve codes; anything else is the general text for a failed request (no answer, a status).
     */
    private fun errorText(error: Throwable): UiText {
        val status = (error.serverExceptionOrNull() as? ServerException.HttpStatus)?.status
        return if (status == 401 || status == 403) {
            UiText.StringResource(SetupR.string.ce_quick_connect_approve_refused)
        } else {
            LoadErrorText.reason(error)
        }
    }
}
