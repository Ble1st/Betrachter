package de.ble1st.betrachter.ui.recent

import android.app.Application
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import de.ble1st.betrachter.BetrachterApp
import de.ble1st.betrachter.data.RecentFile
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

class RecentFilesViewModel(application: Application) : AndroidViewModel(application) {
    private val app get() = getApplication<BetrachterApp>()

    val recentFiles: StateFlow<List<RecentFile>> = app.recentFilesStore.recentFiles
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    private val _permissionExpired = MutableSharedFlow<Unit>()
    val permissionExpired = _permissionExpired.asSharedFlow()

    private fun hasPersistedPermission(uriString: String): Boolean {
        val uri = Uri.parse(uriString)
        return app.contentResolver.persistedUriPermissions.any { it.uri == uri && it.isReadPermission }
    }

    fun openRecent(entry: RecentFile, onOpen: (Uri) -> Unit) {
        if (hasPersistedPermission(entry.uri)) {
            onOpen(Uri.parse(entry.uri))
        } else {
            viewModelScope.launch {
                app.recentFilesStore.remove(entry.uri)
                _permissionExpired.emit(Unit)
            }
        }
    }

    fun remove(entry: RecentFile) {
        viewModelScope.launch { app.recentFilesStore.remove(entry.uri) }
    }

    fun onDocumentPicked(uri: Uri, onOpen: (Uri) -> Unit) {
        try {
            app.contentResolver.takePersistableUriPermission(
                uri,
                android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION,
            )
        } catch (_: SecurityException) {
            // Kein dauerhaftes Recht möglich (z. B. manche Provider) – Datei wird trotzdem
            // für diese Sitzung geöffnet, landet dann aber nicht dauerhaft nutzbar in Recent.
        }
        onOpen(uri)
    }
}
