package de.ble1st.betrachter.pdf

import kotlin.math.roundToInt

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

    /** Harte Obergrenze für die tatsächlich allozierte Bitmap-Kantenlänge, unabhängig von der
     * rechnerisch ermittelten Zielgröße – schützt vor OutOfMemoryError bei technisch validen, aber
     * extrem großen Seiten. */
    const val MAX_BITMAP_DIMENSION_PX = 4096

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

    /** Begrenzt Breite/Höhe proportional auf [MAX_BITMAP_DIMENSION_PX], damit die tatsächliche
     * Bitmap-Allokation auch bei plausiblen, aber sehr großen Seiten nicht in einem OOM endet. */
    fun clampBitmapSize(widthPx: Int, heightPx: Int): Pair<Int, Int> {
        val safeWidth = widthPx.coerceAtLeast(1)
        val safeHeight = heightPx.coerceAtLeast(1)
        val maxDim = maxOf(safeWidth, safeHeight)
        if (maxDim <= MAX_BITMAP_DIMENSION_PX) return safeWidth to safeHeight
        val downscale = MAX_BITMAP_DIMENSION_PX.toFloat() / maxDim
        val newWidth = (safeWidth * downscale).roundToInt().coerceAtLeast(1)
        val newHeight = (safeHeight * downscale).roundToInt().coerceAtLeast(1)
        return newWidth to newHeight
    }

    fun clampZoom(scale: Float, min: Float = 1f, max: Float = 5f): Float = scale.coerceIn(min, max)
}
