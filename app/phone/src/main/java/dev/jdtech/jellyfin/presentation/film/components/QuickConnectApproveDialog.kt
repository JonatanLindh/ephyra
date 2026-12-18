package dev.jdtech.jellyfin.presentation.film.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import dev.jdtech.jellyfin.core.R as CoreR
import dev.jdtech.jellyfin.models.UiText
import dev.jdtech.jellyfin.presentation.theme.FindroidTheme
import dev.jdtech.jellyfin.presentation.theme.spacings
import dev.jdtech.jellyfin.setup.R as SetupR
import dev.jdtech.jellyfin.setup.presentation.quickconnect.QuickConnectApproveAction
import dev.jdtech.jellyfin.setup.presentation.quickconnect.QuickConnectApproveState
import dev.jdtech.jellyfin.setup.presentation.quickconnect.QuickConnectApproveStatus

/**
 * CE (#855): approves the Quick Connect code another device shows. A six-digit field on the numeric
 * keyboard; while the server answers the field is locked, and after an approval only Close is left.
 */
@Composable
fun QuickConnectApproveDialog(
    state: QuickConnectApproveState,
    onAction: (QuickConnectApproveAction) -> Unit,
    onDismiss: () -> Unit,
) {
    val status = state.status
    val approved = status is QuickConnectApproveStatus.Approved
    val busy = status is QuickConnectApproveStatus.Busy
    val focusRequester = remember { FocusRequester() }
    LaunchedEffect(Unit) { focusRequester.requestFocus() }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(text = stringResource(SetupR.string.ce_quick_connect_approve)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(MaterialTheme.spacings.small)) {
                Text(
                    text = stringResource(SetupR.string.ce_quick_connect_approve_message),
                    style = MaterialTheme.typography.bodyMedium,
                )
                OutlinedTextField(
                    value = state.code,
                    onValueChange = { onAction(QuickConnectApproveAction.OnCodeChange(it)) },
                    label = { Text(stringResource(SetupR.string.ce_quick_connect_approve_code)) },
                    singleLine = true,
                    enabled = !busy && !approved,
                    isError = status is QuickConnectApproveStatus.Failed,
                    keyboardOptions =
                        KeyboardOptions(
                            keyboardType = KeyboardType.NumberPassword,
                            imeAction = ImeAction.Done,
                        ),
                    keyboardActions =
                        KeyboardActions(onDone = { onAction(QuickConnectApproveAction.OnSubmit) }),
                    supportingText =
                        (status as? QuickConnectApproveStatus.Failed)?.let { failed ->
                            { Text(failed.message.asString()) }
                        },
                    modifier =
                        Modifier.fillMaxWidth()
                            .focusRequester(focusRequester)
                            .testTag("ce_quick_connect_code"),
                )
                when (status) {
                    is QuickConnectApproveStatus.Busy ->
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement =
                                Arrangement.spacedBy(MaterialTheme.spacings.small),
                        ) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(20.dp),
                                strokeWidth = 2.dp,
                            )
                            Text(
                                text = stringResource(SetupR.string.ce_quick_connect_approve_busy),
                                style = MaterialTheme.typography.bodyMedium,
                            )
                        }
                    is QuickConnectApproveStatus.Approved ->
                        Text(
                            text = stringResource(SetupR.string.ce_quick_connect_approve_done),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.primary,
                        )
                    else -> Unit
                }
            }
        },
        confirmButton = {
            if (approved) {
                TextButton(onClick = onDismiss) { Text(stringResource(CoreR.string.close)) }
            } else {
                TextButton(
                    onClick = { onAction(QuickConnectApproveAction.OnSubmit) },
                    enabled = state.canSubmit,
                ) {
                    Text(stringResource(SetupR.string.ce_quick_connect_approve_button))
                }
            }
        },
        dismissButton =
            if (approved) null
            else {
                { TextButton(onClick = onDismiss) { Text(stringResource(SetupR.string.cancel)) } }
            },
    )
}

@Preview
@Composable
private fun QuickConnectApproveDialogPreview() {
    FindroidTheme {
        QuickConnectApproveDialog(
            state =
                QuickConnectApproveState(
                    available = true,
                    code = "123456",
                    status =
                        QuickConnectApproveStatus.Failed(
                            UiText.StringResource(SetupR.string.ce_quick_connect_approve_unknown),
                        ),
                ),
            onAction = {},
            onDismiss = {},
        )
    }
}
