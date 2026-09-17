package de.ble1st.betrachter.ui.viewer

import android.app.Application
import android.graphics.Bitmap
import android.net.Uri
import android.provider.OpenableColumns
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import de.ble1st.betrachter.BetrachterApp
import de.ble1st.betrachter.pdf.PageSize
import de.ble1st.betrachter.pdf.PdfPageRenderer
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

sealed interface PdfViewerState {
    data object Loading : PdfViewerState
    data class Error(val message: String) : PdfViewerState
    data class Ready(val pageCount: Int, val displayName: String) : PdfViewerState
}

private const val MAX_CACHED_PAGES = 6

class PdfViewerViewModel(application: Application, initialUri: Uri) : AndroidViewModel(application) {
    private val app get() = getApplication<BetrachterApp>()

    private val _state = MutableStateFlow<PdfViewerState>(PdfViewerState.Loading)
    val state: StateFlow<PdfViewerState> = _state.asStateFlow()

    private var uri: Uri = initialUri
    private var renderer: PdfPageRenderer? = null
    private val pageSizeCache = mutableMapOf<Int, PageSize>()

    // Nach (Seitenindex, Zielbreite) geschlüsselt: eine geänderte Zielbreite (Rotation,
    // Multi-Window-Resize) muss zu einem Cache-Miss und Neu-Rendering führen statt ein Bitmap in
    // der falschen Größe zurückzugeben.
    private val bitmapCache = object : LinkedHashMap<Pair<Int, Int>, Bitmap>(MAX_CACHED_PAGES, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<Pair<Int, Int>, Bitmap>?): Boolean =
            size > MAX_CACHED_PAGES
    }
    private val pendingRenders = mutableMapOf<Pair<Int, Int>, Deferred<Bitmap>>()
    private val cacheMutex = Mutex()
    private var loadJob: Job? = null

    init {
        loadDocument(initialUri)
    }

    /**
     * Öffnet ein (ggf. neues) Dokument in derselben ViewModel-Instanz. Wird gebraucht, weil bei
     * bereits offenem Viewer und Empfang eines weiteren Dokuments (onNewIntent) derselbe
     * NavBackStackEntry und damit dieselbe ViewModel-Instanz wiederverwendet wird – die an die
     * Factory übergebene Uri würde dabei sonst stillschweigend ignoriert.
     */
    fun open(newUri: Uri) {
        if (newUri == uri) return
        loadDocument(newUri)
    }

    private fun loadDocument(targetUri: Uri) {
        loadJob?.cancel()
        uri = targetUri
        _state.value = PdfViewerState.Loading

        loadJob = viewModelScope.launch {
            // Alte Render-Aufträge/Caches gehören zum vorherigen Dokument und dürfen nicht in das
            // neue Dokument hineinragen.
            cacheMutex.withLock {
                pendingRenders.values.forEach { it.cancel() }
                pendingRenders.clear()
                bitmapCache.clear()
            }
            pageSizeCache.clear()
            renderer?.close()
            renderer = null
            try {
                val opened = PdfPageRenderer.open(getApplication(), targetUri)
                renderer = opened
                val name = displayNameFor(targetUri)
                app.recentFilesStore.record(targetUri.toString(), name)
                _state.value = PdfViewerState.Ready(opened.pageCount, name)
            } catch (e: CancellationException) {
                throw e
            } catch (e: SecurityException) {
                android.util.Log.w("PdfViewerViewModel", "Passwortgeschützt oder Rechteproblem", e)
                _state.value = PdfViewerState.Error(PASSWORD_ERROR)
            } catch (e: Exception) {
                android.util.Log.w("PdfViewerViewModel", "PDF konnte nicht geöffnet werden", e)
                _state.value = PdfViewerState.Error(OPEN_ERROR)
            }
        }
    }

    suspend fun pageSize(index: Int): PageSize? {
        pageSizeCache[index]?.let { return it }
        val size = renderer?.pageSize(index) ?: return null
        pageSizeCache[index] = size
        return size
    }

    suspend fun renderedPage(index: Int, targetWidthPx: Int): Bitmap? {
        val currentRenderer = renderer ?: return null
        val key = index to targetWidthPx

        cacheMutex.withLock { bitmapCache[key] }?.let { return it }

        val deferred = cacheMutex.withLock {
            pendingRenders.getOrPut(key) {
                viewModelScope.async { currentRenderer.renderPage(index, targetWidthPx) }
            }
        }
        val bitmap = deferred.await()
        cacheMutex.withLock {
            bitmapCache[key] = bitmap
            pendingRenders.remove(key)
        }
        return bitmap
    }

    private fun displayNameFor(uri: Uri): String {
        if (uri.scheme == "content") {
            app.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
                if (cursor.moveToFirst()) {
                    val index = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                    if (index >= 0) return cursor.getString(index) ?: uri.lastPathSegment ?: "Dokument.pdf"
                }
            }
        }
        return uri.lastPathSegment ?: "Dokument.pdf"
    }

    override fun onCleared() {
        renderer?.close()
        super.onCleared()
    }

    companion object {
        const val PASSWORD_ERROR = "password"
        const val OPEN_ERROR = "open"
    }

    class Factory(private val application: Application, private val uri: Uri) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : androidx.lifecycle.ViewModel> create(modelClass: Class<T>): T {
            return PdfViewerViewModel(application, uri) as T
        }
    }
}
