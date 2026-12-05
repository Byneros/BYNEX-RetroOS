package org.bynex.retro

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class StorageInfoTest {

    @Test
    fun `formatea bytes con una decimal a partir de KB`() {
        assertEquals("0 B", StorageInfo.formatBytes(0))
        assertEquals("512 B", StorageInfo.formatBytes(512))
        assertEquals("1.0 KB", StorageInfo.formatBytes(1024))
        assertEquals("1.5 MB", StorageInfo.formatBytes(1024L * 1024 + 512 * 1024))
        assertEquals("2.0 GB", StorageInfo.formatBytes(2L * 1024 * 1024 * 1024))
    }

    @Test
    fun `describeFree tolera valores ausentes`() {
        assertEquals("—", StorageInfo.describeFree(0, 0))
        assertTrue(StorageInfo.describeFree(1024, 2048).contains("libres"))
    }
}
