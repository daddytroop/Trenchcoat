package com.trooplabs.trenchcoat.linux

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.nio.file.Files

/** Deleting Linux must not reach the phone's folders linked into it. */
class DeleteTreeTest {
    @get:Rule
    val tmp = TemporaryFolder()

    /** A link to a folder, as Linux and Android have them. Windows only lets some users make one. */
    private fun link(at: File, to: File): Boolean = try {
        Files.createSymbolicLink(at.toPath(), to.toPath())
        true
    } catch (_: Exception) {
        false
    }

    @Test
    fun deletesLinksAndNotWhatTheyPointTo() {
        val photos = tmp.newFolder("sdcard", "Pictures")
        val photo = File(photos, "photo.jpg").apply { writeText("a photo") }
        val linux = tmp.newFolder("linux")
        File(linux, "root").mkdirs()
        File(linux, "usr/bin").mkdirs()
        File(linux, "usr/bin/bash").writeText("bash")
        assumeTrue("no links on this computer", link(File(linux, "root/Pictures"), photos))
        assertTrue(File(linux, "root/Pictures/photo.jpg").exists())

        assertTrue(deleteTree(linux))
        assertFalse(linux.exists())
        assertEquals("a photo", photo.readText())
    }

    @Test
    fun aLinkByItselfAndNothingAtAll() {
        val photos = tmp.newFolder("Pictures")
        val photo = File(photos, "photo.jpg").apply { writeText("a photo") }
        val at = File(tmp.root, "link")
        assumeTrue("no links on this computer", link(at, photos))
        assertTrue(deleteTree(at))
        assertFalse(at.exists())
        assertTrue(photo.exists())
        assertTrue(deleteTree(File(tmp.root, "never there")))
    }

    @Test
    fun opensFoldersBeforeEmptyingThem() {
        val linux = tmp.newFolder("linux")
        File(linux, "a/b").mkdirs()
        val opened = mutableListOf<String>()
        assertTrue(deleteTree(linux) { opened += it.name })
        assertEquals(listOf("linux", "a", "b"), opened)
    }
}
