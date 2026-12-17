package de.ble1st.betrachter.pdf

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.graphics.Bitmap
import android.net.Uri
import android.os.Build
import android.os.IBinder
import android.os.Parcel
import android.os.ParcelFileDescriptor
import android.os.RemoteException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.runInterruptible
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import java.io.Closeable
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.nio.ByteBuffer
import java.nio.channels.ReadableByteChannel
import java.util.concurrent.atomic.AtomicInteger
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

data class PageSize(val widthPt: Int, val heightPt: Int)

class PdfPasswordRequiredException : IOException("PDF verlangt ein Passwort")
class PdfRendererCrashedException(cause: Throwable? = null) : IOException("Render-Prozess beendet", cause)
class PdfDocumentTooLargeException : IOException("PDF ist zu groß")

/**
 * App-seitiger Zugang zu einem Dokument im isolierten [PdfRenderService]. Jede Antwort aus dem
 * Render-Prozess wird geprüft (Status, Seitenzahl, Seitenmaße, exakte Pixelmenge), weil ein über
 * eine manipulierte PDF übernommener Render-Prozess beliebige Werte liefern könnte.
 */
class RemotePdfDocument private constructor(
    private val appContext: Context,
    private val connection: ServiceConnection,
    private val document: IBinder,
    private val deathRecipient: IBinder.DeathRecipient,
    val pageCount: Int,
) : Closeable {
    @Volatile
    private var closed = false

    suspend fun pageSize(index: Int): PageSize = withContext(Dispatchers.IO) {
        val size = call(RenderProtocol.TX_PAGE_SIZE, write = { writeInt(index) }) {
            if (readInt() != RenderProtocol.STATUS_OK) throw IOException("Seite $index nicht lesbar")
            PageSize(readInt(), readInt())
        }
        if (!PdfMath.isPageSizePlausible(size.widthPt, size.heightPt)) {
            throw IOException("Unplausible Seitengröße: ${size.widthPt}x${size.heightPt}pt")
        }
        size
    }

    suspend fun renderPage(index: Int, size: PageSize, targetWidthPx: Int): Bitmap = withContext(Dispatchers.IO) {
        coroutineScope { renderPageBlocking(index, size, targetWidthPx) }
    }

    // Throwable wird hier nur gefangen, um die Pipe-Leseseite abzubrechen, und danach unveraendert
    // weitergereicht: auch Errors und Abbruchsignale muessen die Gegenstelle sauber loesen.
    @Suppress("TooGenericExceptionCaught")
    private suspend fun CoroutineScope.renderPageBlocking(index: Int, size: PageSize, targetWidthPx: Int): Bitmap {
        val (widthPx, heightPx) = PdfMath.renderSize(size.widthPt, size.heightPt, targetWidthPx)
        val byteCount = widthPx * heightPx * 4
        val (readEnd, writeEnd) = ParcelFileDescriptor.createPipe()
        // Lesen und Binder-Aufruf müssen gleichzeitig laufen: der Render-Prozess blockiert beim
        // Schreiben, sobald der Pipe-Puffer voll ist. UNDISPATCHED stellt sicher, dass `use` den
        // Leseteil auch dann schließt, wenn der Auftrag vor dem Start abgebrochen wird.
        val pixels = async(start = CoroutineStart.UNDISPATCHED) {
            ParcelFileDescriptor.AutoCloseInputStream(readEnd).use { input ->
                runInterruptible(Dispatchers.IO) { readExactly(input.channel, byteCount) }
            }
        }
        val status = try {
            call(RenderProtocol.TX_RENDER, write = {
                writeInt(index)
                writeInt(widthPx)
                writeInt(heightPx)
                writeFileDescriptor(writeEnd.fileDescriptor)
            }) { readInt() }
        } catch (e: Throwable) {
            pixels.cancel()
            throw e
        } finally {
            // Erst jetzt schließen: das Binder-Framework dupliziert den FD beim transact(). Danach
            // sorgt das Schließen dafür, dass der Leser bei zu wenig Daten EOF statt Stillstand sieht.
            writeEnd.close()
        }
        if (status != RenderProtocol.STATUS_OK) {
            pixels.cancel()
            throw IOException("Seite $index konnte nicht gerendert werden")
        }
        val buffer = pixels.await()
        return Bitmap.createBitmap(widthPx, heightPx, Bitmap.Config.ARGB_8888).apply {
            copyPixelsFromBuffer(buffer)
        }
    }

    private fun readExactly(channel: ReadableByteChannel, byteCount: Int): ByteBuffer {
        val buffer = ByteBuffer.allocateDirect(byteCount)
        while (buffer.hasRemaining()) {
            if (channel.read(buffer) < 0) throw IOException("Unvollständige Seitendaten")
        }
        buffer.flip()
        return buffer
    }

    private inline fun <T> call(code: Int, write: Parcel.() -> Unit, read: Parcel.() -> T): T {
        if (closed) throw IOException("Dokument ist geschlossen")
        val data = Parcel.obtain()
        val reply = Parcel.obtain()
        try {
            data.writeInterfaceToken(RenderProtocol.DOCUMENT_DESCRIPTOR)
            data.write()
            try {
                if (!document.transact(code, data, reply, 0)) throw PdfRendererCrashedException()
            } catch (e: RemoteException) {
                throw PdfRendererCrashedException(e)
            }
            return reply.read()
        } finally {
            data.recycle()
            reply.recycle()
        }
    }

    override fun close() {
        if (closed) return
        closed = true
        document.unlinkToDeath(deathRecipient, 0)
        val data = Parcel.obtain()
        try {
            data.writeInterfaceToken(RenderProtocol.DOCUMENT_DESCRIPTOR)
            // oneway: close() läuft u. a. aus onCleared() auf dem Main-Thread und darf nicht auf
            // einen hängenden Render-Prozess warten.
            document.transact(RenderProtocol.TX_CLOSE, data, null, IBinder.FLAG_ONEWAY)
        } catch (_: RemoteException) {
        } finally {
            data.recycle()
        }
        unbindQuietly(appContext, connection)
    }

    companion object {
        private const val BIND_TIMEOUT_MS = 10_000L
        private const val TEMP_DIR = "render"
        private const val STALE_TEMP_AGE_MS = 60_000L

        /** Obergrenze für die Kopie, die der Render-Prozess liest. */
        const val MAX_DOCUMENT_BYTES = 512L * 1024 * 1024

        private val instanceCounter = AtomicInteger()

        /**
         * Öffnet [uri] im Render-Prozess. [onRendererDied] wird aufgerufen (Binder-Thread!), wenn
         * der Render-Prozess abstürzt oder beendet wird.
         *
         * @throws PdfPasswordRequiredException ohne oder mit falschem Passwort
         * @throws PdfRendererCrashedException wenn der Render-Prozess beim Öffnen stirbt
         * @throws PdfDocumentTooLargeException über [MAX_DOCUMENT_BYTES]
         */
        // Wie in renderPageBlocking: Throwable nur zum Entbinden und Weiterwerfen.
        @Suppress("TooGenericExceptionCaught")
        suspend fun open(
            context: Context,
            uri: Uri,
            password: String?,
            onRendererDied: () -> Unit,
        ): RemotePdfDocument {
            val appContext = context.applicationContext
            val pfd = withContext(Dispatchers.IO) { privateCopyOf(appContext, uri) }
            try {
                val (connection, service) = bind(appContext)
                try {
                    return withContext(Dispatchers.IO) {
                        openInService(appContext, connection, service, pfd, password, onRendererDied)
                    }
                } catch (e: Throwable) {
                    unbindQuietly(appContext, connection)
                    throw e
                }
            } finally {
                // Der Render-Prozess hält ein eigenes Duplikat des Deskriptors.
                pfd.close()
            }
        }

        /**
         * Der Render-Prozess bekommt nie den Deskriptor des fremden Content-Providers, sondern eine
         * app-eigene Kopie: isolierte Prozesse dürfen laut SELinux-Richtlinie nicht jeden Dateityp
         * lesen (z. B. FUSE-Speicher), und PdfRenderer braucht einen durchsuchbaren Deskriptor, den
         * manche Provider (Pipes von Cloud-Apps) nicht liefern. Die Datei wird sofort nach dem
         * Öffnen gelöscht; der offene Deskriptor bleibt bis zum Schließen gültig.
         */
        private fun privateCopyOf(context: Context, uri: Uri): ParcelFileDescriptor {
            val dir = File(context.cacheDir, TEMP_DIR).apply { mkdirs() }
            val now = System.currentTimeMillis()
            dir.listFiles()?.filter { now - it.lastModified() > STALE_TEMP_AGE_MS }?.forEach { it.delete() }

            val temp = File.createTempFile("doc", ".pdf", dir)
            try {
                val input = try {
                    context.contentResolver.openInputStream(uri) ?: throw IOException("Datei konnte nicht geöffnet werden")
                } catch (e: SecurityException) {
                    throw IOException("Kein Zugriff auf die Datei", e)
                }
                input.use { source ->
                    FileOutputStream(temp).use { target ->
                        val chunk = ByteArray(64 * 1024)
                        var total = 0L
                        while (true) {
                            val read = source.read(chunk)
                            if (read < 0) break
                            total += read
                            if (total > MAX_DOCUMENT_BYTES) throw PdfDocumentTooLargeException()
                            target.write(chunk, 0, read)
                        }
                    }
                }
                return ParcelFileDescriptor.open(temp, ParcelFileDescriptor.MODE_READ_ONLY)
            } finally {
                temp.delete()
            }
        }

        private suspend fun bind(context: Context): Pair<ServiceConnection, IBinder> =
            withTimeout(BIND_TIMEOUT_MS) {
                suspendCancellableCoroutine { continuation ->
                    val connection = object : ServiceConnection {
                        override fun onServiceConnected(name: ComponentName?, service: IBinder) {
                            if (continuation.isActive) continuation.resume(this to service)
                        }

                        override fun onServiceDisconnected(name: ComponentName?) = Unit

                        override fun onBindingDied(name: ComponentName?) {
                            if (continuation.isActive) continuation.resumeWithException(PdfRendererCrashedException())
                        }

                        override fun onNullBinding(name: ComponentName?) {
                            if (continuation.isActive) continuation.resumeWithException(PdfRendererCrashedException())
                        }
                    }
                    val intent = Intent(context, PdfRenderService::class.java)
                    val bound = try {
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                            // Eigene Prozess-Instanz je Dokument: eine manipulierte PDF sieht so nicht
                            // einmal andere gleichzeitig geöffnete Dokumente.
                            context.bindIsolatedService(
                                intent,
                                Context.BIND_AUTO_CREATE,
                                "doc${instanceCounter.incrementAndGet()}",
                                context.mainExecutor,
                                connection,
                            )
                        } else {
                            context.bindService(intent, connection, Context.BIND_AUTO_CREATE)
                        }
                    } catch (e: SecurityException) {
                        false
                    }
                    if (!bound) {
                        unbindQuietly(context, connection)
                        continuation.resumeWithException(IOException("Render-Dienst nicht verfügbar"))
                    }
                    continuation.invokeOnCancellation { unbindQuietly(context, connection) }
                }
            }

        private fun openInService(
            context: Context,
            connection: ServiceConnection,
            service: IBinder,
            pfd: ParcelFileDescriptor,
            password: String?,
            onRendererDied: () -> Unit,
        ): RemotePdfDocument {
            val data = Parcel.obtain()
            val reply = Parcel.obtain()
            try {
                data.writeInterfaceToken(RenderProtocol.SERVICE_DESCRIPTOR)
                data.writeFileDescriptor(pfd.fileDescriptor)
                data.writeString(password)
                try {
                    if (!service.transact(RenderProtocol.TX_OPEN, data, reply, 0)) throw PdfRendererCrashedException()
                } catch (e: RemoteException) {
                    throw PdfRendererCrashedException(e)
                }
                when (reply.readInt()) {
                    RenderProtocol.STATUS_OK -> Unit
                    RenderProtocol.STATUS_PASSWORD_REQUIRED -> throw PdfPasswordRequiredException()
                    else -> throw IOException("PDF konnte nicht geladen werden")
                }
                val pageCount = reply.readInt()
                if (pageCount !in 1..RenderProtocol.MAX_PAGE_COUNT) throw IOException("Unplausible Seitenzahl: $pageCount")
                val document = reply.readStrongBinder() ?: throw IOException("Kein Dokument erhalten")
                val deathRecipient = IBinder.DeathRecipient { onRendererDied() }
                try {
                    document.linkToDeath(deathRecipient, 0)
                } catch (e: RemoteException) {
                    throw PdfRendererCrashedException(e)
                }
                return RemotePdfDocument(context, connection, document, deathRecipient, pageCount)
            } finally {
                data.recycle()
                reply.recycle()
            }
        }

        /** Unbind beendet den isolierten Prozess und verhindert, dass BIND_AUTO_CREATE einen
         * abgestürzten Render-Prozess von selbst neu startet. */
        private fun unbindQuietly(context: Context, connection: ServiceConnection) {
            try {
                context.unbindService(connection)
            } catch (_: IllegalArgumentException) {
            }
        }
    }
}
