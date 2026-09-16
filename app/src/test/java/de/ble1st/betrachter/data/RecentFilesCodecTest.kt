package de.ble1st.betrachter.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class RecentFilesCodecTest {
    @Test
    fun `encode und decode sind ein Round-Trip`() {
        val files = listOf(
            RecentFile(uri = "content://a/1", displayName = "eins.pdf", lastOpenedMillis = 1000L),
            RecentFile(uri = "content://a/2", displayName = "zwei.pdf", lastOpenedMillis = 2000L),
        )

        val decoded = RecentFilesCodec.decode(RecentFilesCodec.encode(files))

        assertEquals(files, decoded)
    }

    @Test
    fun `decode leerer String ergibt leere Liste`() {
        assertTrue(RecentFilesCodec.decode("").isEmpty())
    }

    @Test
    fun `decode kaputtes JSON ergibt leere Liste statt Absturz`() {
        assertTrue(RecentFilesCodec.decode("{nicht json").isEmpty())
    }
}
