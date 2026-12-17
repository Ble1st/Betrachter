package de.ble1st.betrachter.ui.viewer

import android.app.Application
import android.graphics.Bitmap
import android.net.Uri
import android.os.Build
import android.provider.OpenableColumns
import android.util.Log
import android.util.LruCache
import java.io.IOException
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import de.ble1st.betrachter.BetrachterApp
import de.ble1st.betrachter.pdf.PageSize
import de.ble1st.betrachter.pdf.PdfDocumentTooLargeException
import de.ble1st.betrachter.pdf.PdfPasswordRequiredException
import de.ble1st.betrachter.pdf.PdfRendererCrashedException
import de.ble1st.betrachter.pdf.RemotePdfDocument
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

enum class ViewerError { OPEN, CRASHED, TOO_LARGE, PASSWORD_UNSUPPORTED }

sealed interface PdfViewerState {
    data object Loading : PdfViewerState
    data class PasswordRequired(val wrongPassword: Boolean) : PdfViewerState
    data class Error(val kind: ViewerError) : PdfViewerState
    data class Ready(val pageCount: Int, val displayName: String, val lastViewedPage: Int = 0) : PdfViewerState
}

/** Alle Zugriffe auf Caches und [document] laufen auf dem Main-Thread (viewModelScope und
 * LaunchedEffect); das eigentliche Rendern wechselt in [RemotePdfDocument] selbst auf IO. */
class PdfViewerViewModel(application: Application, private val uri: Uri) : AndroidViewModel(application) {
    private val app get() = getApplication<BetrachterApp>()

    private val _state = MutableStateFlow<PdfViewerState>(PdfViewerState.Loading)
    val state: StateFlow<PdfViewerState> = _state.asStateFlow()

    private var document: RemotePdfDocument? = null
    private var generation = 0
    private var loadJob: Job? = null
    private val pageSizeCache = HashMap<Int, PageSize>()

    // Nach Bytes begrenzt statt nach Seitenzahl: beim Zoomen wird eine Seite bis zu ~32 MB groß.
    private val bitmapCache = object : LruCache<Pair<Int, Int>, Bitmap>(cacheBudgetKb()) {
        override fun sizeOf(key: Pair<Int, Int>, value: Bitmap): Int = value.allocationByteCount / 1024
    }
    private val pendingRenders = HashMap<Pair<Int, Int>, Deferred<Bitmap>>()

    init {
        load(password = null)
    }

    /** Nach einem Absturz des Render-Prozesses: startet einen frischen Prozess. */
    fun retry() = load(password = null)

    fun submitPassword(password: String) = load(password)
    
    fun saveLastViewedPage(page: Int) {
        viewModelScope.launch {
            app.recentFilesStore.updateLastViewedPage(uri.toString(), page)
        }
    }

    private fun load(password: String?) {
        loadJob?.cancel()
        releaseDocument()
        _state.value = PdfViewerState.Loading
        val loadGeneration = ++generation

        loadJob = viewModelScope.launch {
            try {
                val opened = RemotePdfDocument.open(app, uri, password) {
                    viewModelScope.launch(Dispatchers.Main) { onRendererDied(loadGeneration) }
                }
                document = opened
                val name = withContext(Dispatchers.IO) { displayNameFor(uri) }
                
                val currentFiles = app.recentFilesStore.recentFiles.first()
                val lastViewedPage = currentFiles.find { it.uri == uri.toString() }?.lastViewedPage ?: 0
                
                app.recentFilesStore.record(uri.toString(), name)
                _state.value = PdfViewerState.Ready(opened.pageCount, name, lastViewedPage)
            } catch (e: CancellationException) {
                throw e
            } catch (e: PdfPasswordRequiredException) {
                _state.value = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.VANILLA_ICE_CREAM) {
                    PdfViewerState.PasswordRequired(wrongPassword = password != null)
                } else {
                    PdfViewerState.Error(ViewerError.PASSWORD_UNSUPPORTED)
                }
            } catch (e: PdfRendererCrashedException) {
                Log.w(TAG, "Render-Prozess beim Öffnen beendet", e)
                _state.value = PdfViewerState.Error(ViewerError.CRASHED)
            } catch (e: PdfDocumentTooLargeException) {
                _state.value = PdfViewerState.Error(ViewerError.TOO_LARGE)
            } catch (e: IOException) {
                Log.w(TAG, "PDF konnte nicht geöffnet werden", e)
                _state.value = PdfViewerState.Error(ViewerError.OPEN)
            } catch (e: SecurityException) {
                Log.w(TAG, "Kein Zugriff auf die gewählte Datei", e)
                _state.value = PdfViewerState.Error(ViewerError.OPEN)
            } catch (e: IllegalArgumentException) {
                Log.w(TAG, "Datei ist kein lesbares PDF", e)
                _state.value = PdfViewerState.Error(ViewerError.OPEN)
            }
        }
    }

    private fun onRendererDied(deadGeneration: Int) {
        if (deadGeneration != generation || document == null) return
        Log.w(TAG, "Render-Prozess während der Anzeige beendet")
        releaseDocument()
        _state.value = PdfViewerState.Error(ViewerError.CRASHED)
    }

    private fun releaseDocument() {
        pendingRenders.values.forEach { it.cancel() }
        pendingRenders.clear()
        bitmapCache.evictAll()
        pageSizeCache.clear()
        document?.close()
        document = null
    }

    suspend fun pageSize(index: Int): PageSize? {
        pageSizeCache[index]?.let { return it }
        val doc = document ?: return null
        val size = doc.pageSize(index)
        if (doc === document) pageSizeCache[index] = size
        return size
    }

    suspend fun renderedPage(index: Int, targetWidthPx: Int): Bitmap? {
        val doc = document ?: return null
        val size = pageSize(index) ?: return null
        val key = index to targetWidthPx
        bitmapCache.get(key)?.let { return it }

        val deferred = pendingRenders.getOrPut(key) {
            viewModelScope.async { doc.renderPage(index, size, targetWidthPx) }
        }
        try {
            val bitmap = deferred.await()
            if (doc === document) bitmapCache.put(key, bitmap)
            return bitmap
        } finally {
            if (deferred.isCompleted && pendingRenders[key] === deferred) pendingRenders.remove(key)
        }
    }

    private fun displayNameFor(uri: Uri): String {
        app.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
            if (cursor.moveToFirst()) {
                val index = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                if (index >= 0) return cursor.getString(index) ?: uri.lastPathSegment ?: "Dokument.pdf"
            }
        }
        return uri.lastPathSegment ?: "Dokument.pdf"
    }

    override fun onCleared() {
        releaseDocument()
        super.onCleared()
    }

    class Factory(private val application: Application, private val uri: Uri) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : androidx.lifecycle.ViewModel> create(modelClass: Class<T>): T {
            return PdfViewerViewModel(application, uri) as T
        }
    }

    private companion object {
        const val TAG = "PdfViewerViewModel"

        fun cacheBudgetKb(): Int = (Runtime.getRuntime().maxMemory() / 4 / 1024).toInt()
    }
}
