package com.trooplabs.trenchcoat.display

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.io.OutputStream

class VncScrollTest {

    @Test
    fun sendScrollEmitsPressAndReleaseForEachNotch() {
        // Minimal RFB 3.8 ServerInit stream so VncClient.connect() succeeds without a socket.
        val serverBytes = ByteArrayOutputStream().apply {
            write("RFB 003.008\n".toByteArray(Charsets.US_ASCII))
            write(1) // 1 security type
            write(1) // None
            write(byteArrayOf(0, 0, 0, 0)) // SecurityResult OK
            write(byteArrayOf(0, 10, 0, 10)) // 10x10
            // 16-byte PixelFormat: 32bpp, depth 24, LE, truecolor, 255/255/255, shifts 16/8/0
            write(byteArrayOf(32, 24, 0, 1, 0, -1, 0, -1, 0, -1, 16, 8, 0, 0, 0, 0))
            write(byteArrayOf(0, 0, 0, 1)) // name length = 1
            write('X'.code)
        }.toByteArray()

        val clientOut = ByteArrayOutputStream()
        val fakeTransport = object : VncTransport {
            override val inputStream: InputStream = ByteArrayInputStream(serverBytes)
            override val outputStream: OutputStream = clientOut
            override val isConnected: Boolean = true
            override fun setSoTimeout(timeoutMs: Int) {}
            override fun close() {}
        }

        val client = VncClient(transportFactory = { fakeTransport })
        client.connect()
        clientOut.reset()

        client.sendScroll(100, 200, 2)
        val sent = clientOut.toByteArray()
        // 2 notches * 2 events (press + release) * 6 bytes each = 24 bytes
        assertEquals(24, sent.size)
        val expectedPress = byteArrayOf(5, 8, 0, 100, 0, -56)
        val expectedRelease = byteArrayOf(5, 0, 0, 100, 0, -56)
        assertArrayEquals(expectedPress, sent.copyOfRange(0, 6))
        assertArrayEquals(expectedRelease, sent.copyOfRange(6, 12))
        assertArrayEquals(expectedPress, sent.copyOfRange(12, 18))
        assertArrayEquals(expectedRelease, sent.copyOfRange(18, 24))
    }
}
