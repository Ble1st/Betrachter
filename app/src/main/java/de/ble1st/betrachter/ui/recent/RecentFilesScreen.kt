package de.ble1st.betrachter.ui.recent

import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.PictureAsPdf
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import de.ble1st.betrachter.R
import de.ble1st.betrachter.data.RecentFile
import de.ble1st.betrachter.ui.settings.LizenzScreen
import de.ble1st.betrachter.ui.theme.BetrachterTheme
import kotlinx.coroutines.launch
import java.text.DateFormat
import java.util.Date

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun RecentFilesScreen(onOpen: (Uri) -> Unit) {
    val viewModel: RecentFilesViewModel = viewModel()
    val recentFiles by viewModel.recentFiles.collectAsStateWithLifecycle()
    val historyEnabled by viewModel.historyEnabled.collectAsStateWithLifecycle()
    var showInfo by remember { mutableStateOf(false) }
    var showSettings by remember { mutableStateOf(false) }
    var showLizenzen by remember { mutableStateOf(false) }

    // Lizenzbildschirm als eigener Vollbildschirm über der Startseite (die App nutzt
    // keinen NavHost); System-Zurück schließt ihn.
    if (showLizenzen) {
        BackHandler { showLizenzen = false }
        LizenzScreen(onBack = { showLizenzen = false })
        return
    }

    val snackbarHostState = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    val permissionExpiredText = stringResource(R.string.recent_permission_expired)

    val pickDocument = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            viewModel.onDocumentPicked(uri, onOpen)
        }
    }

    LaunchedEffect(Unit) {
        viewModel.permissionExpired.collect {
            scope.launch { snackbarHostState.showSnackbar(permissionExpiredText) }
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.recent_title)) },
                actions = {
                    IconButton(onClick = { showSettings = true }) {
                        Icon(Icons.Filled.Settings, contentDescription = stringResource(R.string.settings_title))
                    }
                    IconButton(onClick = { showInfo = true }) {
                        Icon(Icons.Filled.Info, contentDescription = stringResource(R.string.recent_info))
                    }
                },
            )
        },
        floatingActionButton = {
            ExtendedFloatingActionButton(
                text = { Text(stringResource(R.string.recent_open_new)) },
                icon = { Icon(Icons.Filled.PictureAsPdf, contentDescription = null) },
                onClick = { pickDocument.launch(arrayOf("application/pdf")) },
            )
        },
        snackbarHost = { SnackbarHost(snackbarHostState) },
    ) { padding ->
        Box(modifier = Modifier.fillMaxSize().padding(padding)) {
            if (recentFiles.isEmpty()) {
                Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Text(
                        text = stringResource(R.string.recent_empty),
                        style = MaterialTheme.typography.bodyLarge,
                    )
                }
            } else {
                // Auf Tablets/Foldables (ab targetSdk 36 immer im Vollbild) würde eine Zeile sonst über
                // die ganze Breite laufen – Liste mittig auf eine gut lesbare Breite begrenzen.
                LazyColumn(
                    modifier = Modifier
                        .fillMaxSize()
                        .widthIn(max = MAX_CONTENT_WIDTH)
                        .align(Alignment.TopCenter),
                    contentPadding = PaddingValues(vertical = 8.dp),
                ) {
                    items(recentFiles, key = { it.uri }) { entry ->
                        RecentFileRow(
                            entry = entry,
                            onClick = { viewModel.openRecent(entry, onOpen) },
                            onDelete = { viewModel.remove(entry) },
                        )
                    }
                }
            }

            if (showInfo) {
                InfoDialog(onDismiss = { showInfo = false })
            }
            if (showSettings) {
                SettingsDialog(
                    historyEnabled = historyEnabled,
                    hasHistory = recentFiles.isNotEmpty(),
                    onHistoryEnabledChange = viewModel::setHistoryEnabled,
                    onClearHistory = viewModel::clearHistory,
                    onOpenLizenzen = {
                        showSettings = false
                        showLizenzen = true
                    },
                    onDismiss = { showSettings = false },
                )
            }
        }
    }
}

@Composable
private fun RecentFileRow(entry: RecentFile, onClick: () -> Unit, onDelete: () -> Unit) {
    val dateText = remember(entry.lastOpenedMillis) {
        DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT).format(Date(entry.lastOpenedMillis))
    }
    ListItem(
        headlineContent = { Text(entry.displayName, maxLines = 1, overflow = TextOverflow.Ellipsis) },
        supportingContent = { Text(dateText) },
        leadingContent = { Icon(Icons.Filled.PictureAsPdf, contentDescription = null) },
        trailingContent = {
            IconButton(onClick = onDelete) {
                Icon(Icons.Filled.Delete, contentDescription = stringResource(R.string.recent_remove))
            }
        },
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClickLabel = stringResource(R.string.recent_open_action), onClick = onClick),
    )
}

@Composable
private fun SettingsDialog(
    historyEnabled: Boolean,
    hasHistory: Boolean,
    onHistoryEnabledChange: (Boolean) -> Unit,
    onClearHistory: () -> Unit,
    onOpenLizenzen: () -> Unit,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.settings_title)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
                // Ganze Zeile schaltbar und als ein Schalter vorgelesen, nicht nur der kleine Switch.
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.toggleable(
                        value = historyEnabled,
                        role = Role.Switch,
                        onValueChange = onHistoryEnabledChange,
                    ),
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(stringResource(R.string.settings_history), style = MaterialTheme.typography.bodyLarge)
                        Text(stringResource(R.string.settings_history_summary), style = MaterialTheme.typography.bodyMedium)
                    }
                    Switch(checked = historyEnabled, onCheckedChange = null)
                }
                TextButton(onClick = onClearHistory, enabled = hasHistory) {
                    Text(stringResource(R.string.settings_clear_history))
                }
                TextButton(onClick = onOpenLizenzen) {
                    Text(stringResource(R.string.lizenzen_title))
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.settings_close)) }
        },
    )
}

@Composable
private fun InfoDialog(onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.info_title)) },
        text = { Text(stringResource(R.string.info_body)) },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.info_close)) }
        },
    )
}

private val MAX_CONTENT_WIDTH = 840.dp

@Preview(showBackground = true)
@Composable
private fun RecentFileRowPreview() {
    BetrachterTheme(dynamicColor = false) {
        RecentFileRow(
            entry = RecentFile(uri = "content://beispiel/1", displayName = "Rechnung_2026-09.pdf", lastOpenedMillis = 1_790_000_000_000L),
            onClick = {},
            onDelete = {},
        )
    }
}

@Preview
@Composable
private fun SettingsDialogPreview() {
    BetrachterTheme(dynamicColor = false) {
        SettingsDialog(historyEnabled = true, hasHistory = true, onHistoryEnabledChange = {}, onClearHistory = {}, onOpenLizenzen = {}, onDismiss = {})
    }
}
