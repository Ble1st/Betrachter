package de.ble1st.betrachter.pdf

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.pdf.PdfRenderer
import android.net.Uri
import android.os.ParcelFileDescriptor
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.Closeable
import java.io.IOException

data class PageSize(val widthPt: Int, val heightPt: Int)

/**
 * Kapselt [PdfRenderer] – reine Framework-API, kein Fremdcode, rendert Seiten ausschließlich als
 * Bitmap. Es kann immer nur eine Seite gleichzeitig offen sein, deshalb serialisiert ein [Mutex]
 * jeden Zugriff.
 */
class PdfPageRenderer private constructor(
    private val pfd: ParcelFileDescriptor,
    private val renderer: PdfRenderer,
) : Closeable {
    private val mutex = Mutex()

    val pageCount: Int get() = renderer.pageCount

    suspend fun pageSize(index: Int): PageSize = withContext(Dispatchers.IO) {
        mutex.withLock {
            renderer.openPage(index).use { page ->
                requirePlausibleSize(page.width, page.height)
                PageSize(page.width, page.height)
            }
        }
    }

    suspend fun renderPage(index: Int, targetWidthPx: Int): Bitmap = withContext(Dispatchers.IO) {
        mutex.withLock {
            renderer.openPage(index).use { page ->
                requirePlausibleSize(page.width, page.height)
                val rawHeightPx = PdfMath.targetHeightPx(page.width, page.height, targetWidthPx)
                // Kappt die tatsächliche Allokation, damit auch plausible, aber sehr große Seiten
                // (oder ein extremes Seitenverhältnis) nicht zu einem OutOfMemoryError führen.
                val (safeWidthPx, safeHeightPx) = PdfMath.clampBitmapSize(targetWidthPx, rawHeightPx)
                val bitmap = Bitmap.createBitmap(safeWidthPx, safeHeightPx, Bitmap.Config.ARGB_8888)
                bitmap.eraseColor(Color.WHITE)
                page.render(bitmap, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                bitmap
            }
        }
    }

    /** Wirft eine [IOException], wenn PdfRenderer für diese Seite unplausible Maße liefert – so
     * bricht eine defekte/manipulierte Seite kontrolliert ab statt in einer Exception tief in der
     * Bitmap-Berechnung oder einer riesigen Allokation zu enden. */
    private fun requirePlausibleSize(widthPt: Int, heightPt: Int) {
        if (!PdfMath.isPageSizePlausible(widthPt, heightPt)) {
            throw IOException("Unplausible Seitengröße: ${widthPt}x${heightPt}pt")
        }
    }

    override fun close() {
        renderer.close()
        pfd.close()
    }

    companion object {
        /** Wirft SecurityException NUR wenn PdfRenderer selbst ein Passwort verlangt – eine
         * SecurityException von openFileDescriptor (fehlende/abgelaufene Leseberechtigung) wird
         * bewusst in eine IOException umgewandelt, damit die aufrufende Seite die beiden Fälle
         * nicht verwechselt (sonst würde ein reiner Berechtigungsfehler fälschlich als
         * "passwortgeschützt" angezeigt). Schließt den Filedescriptor auch, wenn PdfRenderer beim
         * Öffnen scheitert, statt ihn offen zu lassen. */
        suspend fun open(context: Context, uri: Uri): PdfPageRenderer = withContext(Dispatchers.IO) {
            val pfd = try {
                context.contentResolver.openFileDescriptor(uri, "r")
                    ?: throw IOException("Datei konnte nicht geöffnet werden")
            } catch (e: SecurityException) {
                throw IOException("Kein Zugriff auf die Datei", e)
            }
            val renderer = try {
                PdfRenderer(pfd)
            } catch (e: Exception) {
                pfd.close()
                throw e
            }
            PdfPageRenderer(pfd, renderer)
        }
    }
}
