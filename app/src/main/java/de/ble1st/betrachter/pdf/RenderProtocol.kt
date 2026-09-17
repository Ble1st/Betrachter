package de.ble1st.betrachter.pdf

import android.os.IBinder

/** Handgeschriebenes Binder-Protokoll zwischen App und [PdfRenderService] – bewusst ohne AIDL und
 * nur mit Ints/Strings/Dateideskriptoren, damit die App aus dem nicht vertrauenswürdigen
 * Render-Prozess keine komplexen Objekte (z. B. geparcelte Bitmaps) entpacken muss. */
internal object RenderProtocol {
    const val SERVICE_DESCRIPTOR = "de.ble1st.betrachter.pdf.PdfRenderService"
    const val DOCUMENT_DESCRIPTOR = "de.ble1st.betrachter.pdf.PdfRenderService.Document"

    /** Dienst: öffnet ein Dokument. Rein: FD, Passwort (nullable). Raus: Status, Seitenzahl, Dokument-Binder. */
    const val TX_OPEN = IBinder.FIRST_CALL_TRANSACTION

    /** Dokument: Rein: Seitenindex. Raus: Status, Breite, Höhe (pt). */
    const val TX_PAGE_SIZE = IBinder.FIRST_CALL_TRANSACTION + 1

    /** Dokument: Rein: Seitenindex, Breite, Höhe (px), Schreibende einer Pipe. Raus: Status.
     * Die Pixel (Breite × Höhe × 4 Byte, RGBA) fließen durch die Pipe. */
    const val TX_RENDER = IBinder.FIRST_CALL_TRANSACTION + 2

    /** Dokument: schließt den Renderer. */
    const val TX_CLOSE = IBinder.FIRST_CALL_TRANSACTION + 3

    // STATUS_OK ist absichtlich nicht 0: eine leere oder abgeschnittene Antwort liest sich als 0
    // und darf nie als Erfolg gelten.
    const val STATUS_OK = 1
    const val STATUS_PASSWORD_REQUIRED = 2
    const val STATUS_INVALID = 3

    const val MAX_PAGE_COUNT = 100_000
}
