package de.ble1st.betrachter.pdf

import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class PdfMathTest {
    @Test
    fun `targetHeightPx skaliert proportional zur Breite`() {
        val height = PdfMath.targetHeightPx(pageWidthPt = 612, pageHeightPt = 792, targetWidthPx = 1224)
        assertEquals(1584, height)
    }

    @Test
    fun `targetHeightPx rundet und bleibt mindestens 1`() {
        val height = PdfMath.targetHeightPx(pageWidthPt = 1000, pageHeightPt = 1, targetWidthPx = 1)
        assertEquals(1, height)
    }

    @Test
    fun `targetHeightPx lehnt nicht-positive Seitenbreite ab`() {
        assertThrows(IllegalArgumentException::class.java) {
            PdfMath.targetHeightPx(pageWidthPt = 0, pageHeightPt = 792, targetWidthPx = 1000)
        }
    }

    @Test
    fun `clampZoom begrenzt auf Standardbereich`() {
        assertEquals(1f, PdfMath.clampZoom(0.2f))
        assertEquals(5f, PdfMath.clampZoom(12f))
        assertEquals(2.5f, PdfMath.clampZoom(2.5f))
    }

    @Test
    fun `clampZoom respektiert eigene Grenzen`() {
        assertEquals(0.5f, PdfMath.clampZoom(0.1f, min = 0.5f, max = 3f))
        assertEquals(3f, PdfMath.clampZoom(10f, min = 0.5f, max = 3f))
    }
}
