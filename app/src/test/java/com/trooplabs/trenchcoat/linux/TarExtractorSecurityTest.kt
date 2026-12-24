package com.trooplabs.trenchcoat.linux

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.file.Files

class TarExtractorSecurityTest {

    private fun tarEntry(name: String, content: ByteArray = ByteArray(0), type: Char = '0', linkName: String = ""): ByteArray {
        val header = ByteArray(512)
        fun putStr(offset: Int, maxLen: Int, value: String) {
            val bytes = value.toByteArray(Charsets.UTF_8)
            System.arraycopy(bytes, 0, header, offset, minOf(bytes.size, maxLen))
        }
        fun putOctal(offset: Int, len: Int, value: Long) {
            val s = value.toString(8).padStart(len - 1, '0')
            putStr(offset, len - 1, s)
            header[offset + len - 1] = 0
        }
        putStr(0, 100, name)
        putOctal(100, 8, 0x1A4) // 0644
        putOctal(108, 8, 0)
        putOctal(116, 8, 0)
        putOctal(124, 12, content.size.toLong())
        putOctal(136, 12, 0)
        for (i in 148 until 156) header[i] = ' '.code.toByte()
        header[156] = type.code.toByte()
        putStr(157, 100, linkName)
        putStr(257, 6, "ustar")
        putStr(263, 2, "00")
        val checksum = header.sumOf { it.toInt() and 0xFF }.toLong()
        putOctal(148, 7, checksum)
        header[155] = ' '.code.toByte()

        val out = ByteArrayOutputStream()
        out.write(header)
        if (content.isNotEmpty()) {
            out.write(content)
            val pad = (512 - (content.size % 512)) % 512
            if (pad > 0) out.write(ByteArray(pad))
        }
        return out.toByteArray()
    }

    @Test
    fun blocksPathTraversalAndKeepsStreamAligned() {
        val parent = Files.createTempDirectory("tar-sec-test").toFile()
        val dest = File(parent, "rootfs").apply { mkdirs() }
        try {
            val tar = ByteArrayOutputStream().apply {
                write(tarEntry("../escaped.txt", "evil".toByteArray()))
                write(tarEntry("etc/hello.txt", "safe content".toByteArray()))
                write(tarEntry("etc/hello-link.txt", type = '1', linkName = "etc/hello.txt"))
                write(ByteArray(1024)) // end of archive
            }.toByteArray()

            val result = TarExtractor(dest).extract(ByteArrayInputStream(tar))

            assertFalse("traversal file must not be written outside destination", File(parent, "escaped.txt").exists())
            assertEquals(1L, result.failedEntries)
            assertTrue(File(dest, "etc/hello.txt").isFile)
            assertEquals("safe content", File(dest, "etc/hello.txt").readText())
            assertTrue(File(dest, "etc/hello-link.txt").isFile)
            assertEquals("safe content", File(dest, "etc/hello-link.txt").readText())
        } finally {
            deleteTree(parent)
        }
    }
}
