package de.ble1st.betrachter.pdf

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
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

    @Test
    fun `clampBitmapSize laesst normale Seiten unveraendert`() {
        assertEquals(1080 to 1527, PdfMath.clampBitmapSize(1080, 1527))
    }

    @Test
    fun `clampBitmapSize haelt Pixelobergrenze beim Zoomen ein und behaelt Seitenverhaeltnis`() {
        val (w, h) = PdfMath.clampBitmapSize(5400, 7637)
        assertTrue(w.toLong() * h <= PdfMath.MAX_BITMAP_PIXELS)
        assertEquals(5400.0 / 7637.0, w.toDouble() / h, 0.001)
        // Nicht unnötig klein: mindestens 99 % des erlaubten Budgets.
        assertTrue(w.toLong() * h >= PdfMath.MAX_BITMAP_PIXELS * 99 / 100)
    }

    @Test
    fun `clampBitmapSize begrenzt jede Kante`() {
        val (w, h) = PdfMath.clampBitmapSize(20_000, 100)
        assertTrue(w <= PdfMath.MAX_BITMAP_DIMENSION_PX)
        assertTrue(h >= 1)
    }

    @Test
    fun `renderSize ist immer vom Render-Prozess erlaubt`() {
        listOf(1080 to 1f, 1080 to 5f, 1440 to 5f, 3000 to 5f).forEach { (base, zoom) ->
            val width = PdfMath.zoomedTargetWidthPx(base, zoom)
            listOf(612 to 792, 792 to 612, 100 to 20_000, 14_400 to 72).forEach { (pw, ph) ->
                val (w, h) = PdfMath.renderSize(pw, ph, width)
                assertTrue("$pw x $ph bei $width px → $w x $h", PdfMath.isRenderSizeAllowed(w, h))
            }
        }
    }

    @Test
    fun `isRenderSizeAllowed lehnt ungueltige und ueberlaufende Masse ab`() {
        assertFalse(PdfMath.isRenderSizeAllowed(0, 100))
        assertFalse(PdfMath.isRenderSizeAllowed(100, -1))
        assertFalse(PdfMath.isRenderSizeAllowed(100_000, 100_000))
        assertFalse(PdfMath.isRenderSizeAllowed(65_536, 65_536))
        assertTrue(PdfMath.isRenderSizeAllowed(2000, 4000))
        assertFalse(PdfMath.isRenderSizeAllowed(2000, 4001))
    }

    @Test
    fun `quantizeZoom rundet auf die naechste Render-Stufe`() {
        assertEquals(1f, PdfMath.quantizeZoom(0.5f))
        assertEquals(1f, PdfMath.quantizeZoom(1f))
        assertEquals(1f, PdfMath.quantizeZoom(1.005f))
        assertEquals(1.5f, PdfMath.quantizeZoom(1.2f))
        assertEquals(1.5f, PdfMath.quantizeZoom(1.5f))
        assertEquals(2f, PdfMath.quantizeZoom(1.6f))
        assertEquals(5f, PdfMath.quantizeZoom(4.9f))
        assertEquals(5f, PdfMath.quantizeZoom(12f))
    }

    @Test
    fun `zoomedTargetWidthPx skaliert die Basisbreite`() {
        assertEquals(1080, PdfMath.zoomedTargetWidthPx(1080, 1f))
        assertEquals(2160, PdfMath.zoomedTargetWidthPx(1080, 2f))
        assertEquals(1080, PdfMath.zoomedTargetWidthPx(1080, 0.5f))
    }
}
