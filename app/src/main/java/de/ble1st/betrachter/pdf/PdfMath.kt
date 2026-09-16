package de.ble1st.betrachter.pdf

import kotlin.math.roundToInt

/** Reine Rechenlogik ohne Android-Framework-Abhängigkeit, damit sie als JVM-Unit-Test läuft. */
object PdfMath {
    fun targetHeightPx(pageWidthPt: Int, pageHeightPt: Int, targetWidthPx: Int): Int {
        require(pageWidthPt > 0) { "pageWidthPt muss positiv sein" }
        val scale = targetWidthPx.toFloat() / pageWidthPt
        return (pageHeightPt * scale).roundToInt().coerceAtLeast(1)
    }

    fun clampZoom(scale: Float, min: Float = 1f, max: Float = 5f): Float = scale.coerceIn(min, max)
}
