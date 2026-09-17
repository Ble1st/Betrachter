package de.ble1st.betrachter.pdf

import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sqrt

/** Reine Rechenlogik ohne Android-Framework-Abhängigkeit, damit sie als JVM-Unit-Test läuft. */
object PdfMath {
    /** Kleinster/größter von [android.graphics.pdf.PdfRenderer] noch als plausibel akzeptierter
     * Seitenwert in PDF-Punkten. Der PDF-Standard begrenzt Seiten auf 14400pt; die Obergrenze ist
     * hier bewusst großzügiger gewählt, damit valide, nur ungewöhnlich große Dokumente nicht
     * fälschlich abgelehnt werden – rein defekte/manipulierte Werte (z. B. 0 oder Millionen) sollen
     * aber nicht bis zur Bitmap-Allokation durchsickern. */
    const val MIN_PAGE_DIMENSION_PT = 1
    const val MAX_PAGE_DIMENSION_PT = 200_000

    /** Verhindert, dass ein extremes Seitenverhältnis (z. B. 1 x 100000 Punkte) zu einer
     * ins Unermessliche wachsenden Ziel-Bitmap-Höhe führt. */
    const val MAX_ASPECT_RATIO = 200f

    /** Obergrenze je Bitmap-Kante: größere Texturen zeichnen viele GPUs nicht mehr. */
    const val MAX_BITMAP_DIMENSION_PX = 8192

    /** Harte Obergrenze für die Pixelzahl einer gerenderten Seite (≈ 32 MB bei ARGB_8888), auch
     * beim Zoomen – Vorbild ist die 8,4-MP-Grenze des GrapheneOS-PdfViewers. */
    const val MAX_BITMAP_PIXELS = 8_000_000L

    const val MIN_ZOOM = 1f
    const val MAX_ZOOM = 5f

    /** Neu gerendert wird nur in diesen Zoom-Stufen, damit nicht jede Fingerbewegung ein
     * teures Rendering auslöst. */
    private const val ZOOM_RENDER_STEP = 0.5f

    /** Prüft, ob von [android.graphics.pdf.PdfRenderer] gelieferte Seitenmaße plausibel sind. */
    fun isPageSizePlausible(pageWidthPt: Int, pageHeightPt: Int): Boolean {
        if (pageWidthPt < MIN_PAGE_DIMENSION_PT || pageWidthPt > MAX_PAGE_DIMENSION_PT) return false
        if (pageHeightPt < MIN_PAGE_DIMENSION_PT || pageHeightPt > MAX_PAGE_DIMENSION_PT) return false
        val ratio = pageWidthPt.toFloat() / pageHeightPt.toFloat()
        return ratio in (1f / MAX_ASPECT_RATIO)..MAX_ASPECT_RATIO
    }

    fun targetHeightPx(pageWidthPt: Int, pageHeightPt: Int, targetWidthPx: Int): Int {
        require(pageWidthPt > 0) { "pageWidthPt muss positiv sein" }
        val scale = targetWidthPx.toFloat() / pageWidthPt
        return (pageHeightPt * scale).roundToInt().coerceAtLeast(1)
    }

    /** Begrenzt Breite/Höhe proportional auf [MAX_BITMAP_DIMENSION_PX] je Kante und
     * [MAX_BITMAP_PIXELS] insgesamt. Abgerundet, damit das Ergebnis die Grenzen sicher einhält. */
    fun clampBitmapSize(widthPx: Int, heightPx: Int): Pair<Int, Int> {
        val w = widthPx.coerceAtLeast(1).toDouble()
        val h = heightPx.coerceAtLeast(1).toDouble()
        val edgeScale = MAX_BITMAP_DIMENSION_PX / max(w, h)
        val pixelScale = sqrt(MAX_BITMAP_PIXELS / (w * h))
        val scale = min(edgeScale, pixelScale)
        if (scale >= 1.0) return w.toInt() to h.toInt()
        return floor(w * scale).toInt().coerceAtLeast(1) to floor(h * scale).toInt().coerceAtLeast(1)
    }

    /** Endgültige Bitmap-Größe einer Seite für die gewünschte Zielbreite. */
    fun renderSize(pageWidthPt: Int, pageHeightPt: Int, targetWidthPx: Int): Pair<Int, Int> =
        clampBitmapSize(targetWidthPx, targetHeightPx(pageWidthPt, pageHeightPt, targetWidthPx))

    /** Prüfung auf der Seite des Render-Prozesses: dort kommen die Maße über IPC herein. Rechnet
     * in Long, damit ein Überlauf von Breite × Höhe die Grenze nicht umgeht. */
    fun isRenderSizeAllowed(widthPx: Int, heightPx: Int): Boolean =
        widthPx in 1..MAX_BITMAP_DIMENSION_PX &&
            heightPx in 1..MAX_BITMAP_DIMENSION_PX &&
            widthPx.toLong() * heightPx.toLong() <= MAX_BITMAP_PIXELS

    fun clampZoom(scale: Float, min: Float = MIN_ZOOM, max: Float = MAX_ZOOM): Float = scale.coerceIn(min, max)

    /** Rundet den Zoom auf die nächsthöhere Render-Stufe (1, 1,5, 2 …), damit die neu gerenderte
     * Seite nie schärfer angezeigt wird als gerendert. Die kleine Toleranz verhindert, dass
     * Rundungsrauschen knapp über einer Stufe ein unnötiges Rendering auslöst. */
    fun quantizeZoom(scale: Float): Float {
        val clamped = clampZoom(scale)
        val stepped = ceil((clamped - 0.01f) / ZOOM_RENDER_STEP) * ZOOM_RENDER_STEP
        return stepped.coerceIn(MIN_ZOOM, MAX_ZOOM)
    }

    fun zoomedTargetWidthPx(baseWidthPx: Int, zoom: Float): Int =
        (baseWidthPx.coerceAtLeast(1) * zoom.coerceAtLeast(MIN_ZOOM)).roundToInt().coerceAtLeast(1)
}
