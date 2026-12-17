package de.ble1st.betrachter.pdf

import android.app.Service
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.pdf.LoadParams
import android.graphics.pdf.PdfRenderer
import android.os.Binder
import android.os.Build
import android.os.IBinder
import android.os.Parcel
import android.os.ParcelFileDescriptor
import android.util.Log
import java.io.IOException
import java.nio.ByteBuffer
import java.util.Collections

/**
 * Rendert PDF-Seiten in einem eigenen Prozess mit `android:isolatedProcess="true"`: ohne
 * App-Rechte, ohne Zugriff auf App-Daten, ohne Netzwerk. Ein Exploit in pdfium über eine
 * manipulierte PDF erbeutet hier nichts, und ein Absturz trifft nur diesen Prozess, nicht die App.
 * Die Android-Doku zu [PdfRenderer] empfiehlt genau das für Dateien aus unsicheren Quellen.
 *
 * Alles, was von hier zurückkommt, behandelt die App als nicht vertrauenswürdig
 * (siehe [RemotePdfDocument]).
 */
class PdfRenderService : Service() {
    private val documents = Collections.synchronizedSet(mutableSetOf<DocumentBinder>())

    private val serviceBinder = object : Binder() {
        override fun onTransact(code: Int, data: Parcel, reply: Parcel?, flags: Int): Boolean {
            if (code != RenderProtocol.TX_OPEN) return super.onTransact(code, data, reply, flags)
            data.enforceInterface(RenderProtocol.SERVICE_DESCRIPTOR)
            val pfd: ParcelFileDescriptor? = data.readFileDescriptor()
            val password = data.readString()
            if (reply == null) {
                pfd?.close()
                return true
            }
            if (pfd == null) {
                reply.writeInt(RenderProtocol.STATUS_INVALID)
                return true
            }
            openDocument(pfd, password, reply)
            return true
        }
    }

    override fun onBind(intent: Intent?): IBinder = serviceBinder

    override fun onDestroy() {
        synchronized(documents) { documents.toList() }.forEach { it.close() }
        super.onDestroy()
    }

    private fun openDocument(pfd: ParcelFileDescriptor, password: String?, reply: Parcel) {
        val renderer = try {
            if (password != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.VANILLA_ICE_CREAM) {
                PdfRenderer(pfd, LoadParams.Builder().setPassword(password).build())
            } else {
                PdfRenderer(pfd)
            }
        } catch (e: SecurityException) {
            pfd.close()
            reply.writeInt(RenderProtocol.STATUS_PASSWORD_REQUIRED)
            return
        } catch (e: IOException) {
            Log.w(TAG, "PDF konnte nicht gelesen werden", e)
            pfd.close()
            reply.writeInt(RenderProtocol.STATUS_INVALID)
            return
        } catch (e: IllegalArgumentException) {
            Log.w(TAG, "PDF-Daten sind unbrauchbar", e)
            pfd.close()
            reply.writeInt(RenderProtocol.STATUS_INVALID)
            return
        } catch (e: IllegalStateException) {
            Log.w(TAG, "PDF-Renderer nicht nutzbar", e)
            pfd.close()
            reply.writeInt(RenderProtocol.STATUS_INVALID)
            return
        }
        val document = DocumentBinder(renderer)
        documents.add(document)
        reply.writeInt(RenderProtocol.STATUS_OK)
        reply.writeInt(renderer.pageCount)
        reply.writeStrongBinder(document)
    }

    private inner class DocumentBinder(private val renderer: PdfRenderer) : Binder() {
        private val lock = Any()
        private var closed = false

        override fun onTransact(code: Int, data: Parcel, reply: Parcel?, flags: Int): Boolean {
            when (code) {
                RenderProtocol.TX_PAGE_SIZE -> {
                    data.enforceInterface(RenderProtocol.DOCUMENT_DESCRIPTOR)
                    pageSize(data.readInt(), reply)
                }
                RenderProtocol.TX_RENDER -> {
                    data.enforceInterface(RenderProtocol.DOCUMENT_DESCRIPTOR)
                    val index = data.readInt()
                    val widthPx = data.readInt()
                    val heightPx = data.readInt()
                    val out: ParcelFileDescriptor? = data.readFileDescriptor()
                    val status = if (out == null) {
                        RenderProtocol.STATUS_INVALID
                    } else {
                        render(index, widthPx, heightPx, out)
                    }
                    reply?.writeInt(status)
                }
                RenderProtocol.TX_CLOSE -> {
                    data.enforceInterface(RenderProtocol.DOCUMENT_DESCRIPTOR)
                    close()
                }
                else -> return super.onTransact(code, data, reply, flags)
            }
            return true
        }

        private fun pageSize(index: Int, reply: Parcel?) {
            val size = try {
                synchronized(lock) {
                    if (closed || index !in 0 until renderer.pageCount) {
                        null
                    } else {
                        renderer.openPage(index).use { page -> page.width to page.height }
                    }
                }
            } catch (e: Exception) {
                Log.w(TAG, "Seitengröße $index nicht lesbar", e)
                null
            }
            if (size == null) {
                reply?.writeInt(RenderProtocol.STATUS_INVALID)
            } else {
                reply?.writeInt(RenderProtocol.STATUS_OK)
                reply?.writeInt(size.first)
                reply?.writeInt(size.second)
            }
        }

        private fun render(index: Int, widthPx: Int, heightPx: Int, out: ParcelFileDescriptor): Int =
            ParcelFileDescriptor.AutoCloseOutputStream(out).use { stream ->
                try {
                    if (!PdfMath.isRenderSizeAllowed(widthPx, heightPx)) return@use RenderProtocol.STATUS_INVALID
                    val bitmap = synchronized(lock) {
                        if (closed || index !in 0 until renderer.pageCount) return@use RenderProtocol.STATUS_INVALID
                        renderer.openPage(index).use { page ->
                            Bitmap.createBitmap(widthPx, heightPx, Bitmap.Config.ARGB_8888).also {
                                it.eraseColor(Color.WHITE)
                                page.render(it, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                            }
                        }
                    }
                    val buffer = ByteBuffer.allocateDirect(widthPx * heightPx * 4)
                    bitmap.copyPixelsToBuffer(buffer)
                    bitmap.recycle()
                    buffer.flip()
                    val channel = stream.channel
                    while (buffer.hasRemaining()) channel.write(buffer)
                    RenderProtocol.STATUS_OK
                } catch (e: Exception) {
                    Log.w(TAG, "Seite $index konnte nicht gerendert werden", e)
                    RenderProtocol.STATUS_INVALID
                }
            }

        fun close() {
            synchronized(lock) {
                if (closed) return
                closed = true
                renderer.close()
            }
            documents.remove(this)
        }
    }

    private companion object {
        const val TAG = "PdfRenderService"
    }
}
