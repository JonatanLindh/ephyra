package dev.jdtech.jellyfin.presentation.setup.addresses

import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.calculateEndPadding
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.tooling.preview.PreviewScreenSizes
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.jdtech.jellyfin.core.R as CoreR
import dev.jdtech.jellyfin.core.presentation.dummy.dummyServerAddress
import dev.jdtech.jellyfin.domain.common.model.ServerId
import dev.jdtech.jellyfin.domain.server.model.ServerAddress
import dev.jdtech.jellyfin.presentation.theme.FindroidTheme
import dev.jdtech.jellyfin.presentation.theme.spacings
import dev.jdtech.jellyfin.presentation.utils.Layout
import dev.jdtech.jellyfin.presentation.utils.rememberSafePadding
import dev.jdtech.jellyfin.presentation.utils.topAndSideInsets
import dev.jdtech.jellyfin.setup.R as SetupR
import dev.jdtech.jellyfin.setup.presentation.addresses.ServerAddressesAction
import dev.jdtech.jellyfin.setup.presentation.addresses.ServerAddressesState
import dev.jdtech.jellyfin.setup.presentation.addresses.ServerAddressesViewModel

@Composable
fun ServerAddressesScreen(
    serverId: ServerId,
    navigateBack: () -> Unit,
    viewModel: ServerAddressesViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()

    LaunchedEffect(true) { viewModel.loadAddresses(serverId) }

    ServerAddressesLayout(
        state = state,
        onAction = { action ->
            when (action) {
                is ServerAddressesAction.OnBackClick -> navigateBack()
                else -> Unit
            }
            viewModel.onAction(action)
        },
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ServerAddressesLayout(state: ServerAddressesState, onAction: (ServerAddressesAction) -> Unit) {
    val context = LocalContext.current
    val layoutDirection = LocalLayoutDirection.current
    val safePadding = rememberSafePadding()

    val paddingStart = safePadding.start + MaterialTheme.spacings.default
    val paddingTop = MaterialTheme.spacings.default
    val paddingEnd = safePadding.end + MaterialTheme.spacings.default
    val paddingBottom = safePadding.bottom + MaterialTheme.spacings.default

    val scrollBehavior = TopAppBarDefaults.pinnedScrollBehavior()
    var selectedAddress by remember { mutableStateOf<ServerAddress?>(null) }
    var openAddDialog by remember { mutableStateOf(false) }
    var openDeleteDialog by remember { mutableStateOf(false) }

    Scaffold(
        modifier = Modifier.fillMaxSize().nestedScroll(scrollBehavior.nestedScrollConnection),
        topBar = {
            TopAppBar(
                title = { Text(stringResource(SetupR.string.addresses)) },
                navigationIcon = {
                    IconButton(onClick = { onAction(ServerAddressesAction.OnBackClick) }) {
                        Icon(
                            painter = painterResource(CoreR.drawable.ic_arrow_left),
                            contentDescription = null,
                        )
                    }
                },
                windowInsets = topAndSideInsets,
                scrollBehavior = scrollBehavior,
            )
        },
        floatingActionButton = {
            ExtendedFloatingActionButton(
                text = { Text(stringResource(SetupR.string.add_address)) },
                icon = {
                    Icon(
                        painter = painterResource(CoreR.drawable.ic_plus),
                        contentDescription = null,
                    )
                },
                onClick = { openAddDialog = true },
            )
        },
    ) { innerPadding ->
        Column(modifier = Modifier.padding(top = innerPadding.calculateTopPadding())) {
            if (state.error != null) {
                Text(
                    text = state.error!!.joinToString { it.asString(context.resources) },
                    color = MaterialTheme.colorScheme.error,
                    modifier =
                        Modifier.padding(
                            start =
                                paddingStart + innerPadding.calculateStartPadding(layoutDirection),
                            top = paddingTop,
                            end = paddingEnd + innerPadding.calculateEndPadding(layoutDirection),
                        ),
                )
            }
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding =
                    PaddingValues(
                        start = paddingStart + innerPadding.calculateStartPadding(layoutDirection),
                        top = paddingTop,
                        end = paddingEnd + innerPadding.calculateEndPadding(layoutDirection),
                        bottom = paddingBottom + innerPadding.calculateBottomPadding(),
                    ),
                verticalArrangement = Arrangement.spacedBy(MaterialTheme.spacings.medium),
                // The setup cap of the Servers screen it opens from (4-design.md §12).
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                // CE (#1167): with more than one address, the switch and the order matter.
                val ordered = state.addresses.size > 1
                if (ordered) {
                    item(key = "autoSwitch") {
                        AutoSwitchRow(
                            on = state.autoSwitch,
                            onChange = { onAction(ServerAddressesAction.SetAutoSwitch(it)) },
                        )
                    }
                }
                itemsIndexed(items = state.addresses, key = { _, it -> it.id }) { index, address ->
                    val current = address.id == state.currentAddressId
                    Surface(
                        modifier =
                            Modifier.widthIn(max = Layout.formMaxWidth)
                                .fillMaxWidth()
                                .clip(CardDefaults.outlinedShape)
                                // CE (#984): a tap makes the address the one the server uses.
                                .combinedClickable(
                                    onClick = {
                                        onAction(ServerAddressesAction.OnServerClick(address.id))
                                    },
                                    onLongClick = {
                                        selectedAddress = address
                                        openDeleteDialog = true
                                    },
                                )
                                .semantics { selected = current }
                                .padding(MaterialTheme.spacings.small),
                    ) {
                        // The mark of the server sheet's current address (ServerSelectionItem).
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Box(
                                modifier =
                                    Modifier.size(8.dp)
                                        .clip(CircleShape)
                                        .background(
                                            if (current) MaterialTheme.colorScheme.primaryContainer
                                            else Color.Transparent,
                                        ),
                            )
                            Spacer(modifier = Modifier.width(MaterialTheme.spacings.medium))
                            Text(address.address, modifier = Modifier.weight(1f))
                            if (ordered) {
                                MoveButton(
                                    up = true,
                                    enabled = index > 0,
                                    onClick = {
                                        onAction(
                                            ServerAddressesAction.MoveAddress(
                                                address.id,
                                                up = true,
                                            ),
                                        )
                                    },
                                )
                                MoveButton(
                                    up = false,
                                    enabled = index < state.addresses.lastIndex,
                                    onClick = {
                                        onAction(
                                            ServerAddressesAction.MoveAddress(
                                                address.id,
                                                up = false,
                                            ),
                                        )
                                    },
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    if (openAddDialog) {
        AddServerAddressDialog(
            onAdd = { address ->
                onAction(ServerAddressesAction.AddAddress(address))
                openAddDialog = false
            },
            onDismiss = { openAddDialog = false },
        )
    }

    if (openDeleteDialog && selectedAddress != null) {
        DeleteServerAddressDialog(
            address = selectedAddress!!.address,
            onConfirm = {
                onAction(ServerAddressesAction.DeleteAddress(selectedAddress!!.id))
                openDeleteDialog = false
            },
            onDismiss = { openDeleteDialog = false },
        )
    }
}

/** CE (#1167): the server's switch for moving between its addresses by itself. */
@Composable
private fun AutoSwitchRow(on: Boolean, onChange: (Boolean) -> Unit) {
    Row(
        modifier =
            Modifier.widthIn(max = Layout.formMaxWidth)
                .fillMaxWidth()
                .toggleable(value = on, role = Role.Switch, onValueChange = onChange)
                .padding(MaterialTheme.spacings.small),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                stringResource(SetupR.string.ce_address_auto_switch),
                style = MaterialTheme.typography.titleMedium,
            )
            Text(
                stringResource(SetupR.string.ce_address_auto_switch_summary),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Spacer(modifier = Modifier.width(MaterialTheme.spacings.medium))
        Switch(checked = on, onCheckedChange = null)
    }
}

/** CE (#1167): one place earlier or later in the order the app tries the addresses in. */
@Composable
private fun MoveButton(up: Boolean, enabled: Boolean, onClick: () -> Unit) {
    IconButton(onClick = onClick, enabled = enabled) {
        Icon(
            painter =
                painterResource(
                    if (up) CoreR.drawable.ic_chevron_up else CoreR.drawable.ic_chevron_down,
                ),
            contentDescription =
                stringResource(
                    if (up) SetupR.string.ce_address_move_up
                    else SetupR.string.ce_address_move_down,
                ),
        )
    }
}

@PreviewScreenSizes
@Composable
private fun ServerAddressesLayoutPreview() {
    FindroidTheme {
        ServerAddressesLayout(
            state =
                ServerAddressesState(
                    addresses = listOf(dummyServerAddress),
                    currentAddressId = dummyServerAddress.id,
                ),
            onAction = {},
        )
    }
}
