package com.trooplabs.trenchcoat.linux

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.util.zip.GZIPOutputStream

/** Whether Ubuntu fits on the phone, and what is said when it does not. */
class FreeSpaceTest {
    @Test
    fun readsTheUnpackedSizeOffTheEndOfTheArchive() {
        val out = ByteArrayOutputStream()
        GZIPOutputStream(out).use { it.write(ByteArray(300_000)) }
        assertEquals(300_000L, FreeSpace.gzipSize(out.toByteArray().takeLast(4).toByteArray()))
        // Above 2 GB, where a signed number would turn negative.
        assertEquals(3_000_000_000L, FreeSpace.gzipSize(byteArrayOf(0x00, 0x5E, 0xD0.toByte(), 0xB2.toByte())))
    }

    @Test
    fun needsTheArchiveAndWhatIsInItTogether() {
        // The arm64 image: 0.41 GB that unpacks to 1.19 GB.
        assertEquals(1_815_519_595L, FreeSpace.needed(407_926_891, 1_188_720_640))
    }

    @Test
    fun saysHowMuchToFree() {
        val text = FreeSpace.message(needed = 1_815_519_595, free = 756_000_000)
        assertTrue(text, text.contains("needs 1.9 GB"))
        assertTrue(text, text.contains("has 0.7 GB free"))
        assertTrue(text, text.contains("Free up at least 1.2 GB"))
    }

    @Test
    fun knowsAFullDiskFromOtherErrors() {
        assertTrue(FreeSpace.isDiskFull(IOException("write failed: ENOSPC (No space left on device)")))
        assertTrue(FreeSpace.isDiskFull(IOException("copy", IOException("No space left on device"))))
        assertFalse(FreeSpace.isDiskFull(IOException("Permission denied")))
        assertFalse(FreeSpace.isDiskFull(null))
    }
}
