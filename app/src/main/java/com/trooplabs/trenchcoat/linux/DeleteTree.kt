package com.trooplabs.trenchcoat.linux

import java.io.File
import java.io.IOException
import java.nio.file.FileVisitResult
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.SimpleFileVisitor
import java.nio.file.attribute.BasicFileAttributes

/**
 * Delete a folder and what is in it, and never anything a link in it
 * points to.
 *
 * Kotlin's File.deleteRecursively goes through links to folders. In Linux's
 * home folder those are the phone's own Downloads, Pictures and so on
 * (linx-folders.sh), so it would delete the photos along with Linux.
 *
 * [makeWritable] is called with every folder before it is read: one left
 * read-only cannot be emptied. What cannot be deleted is skipped; the
 * result says whether everything went.
 */
fun deleteTree(root: File, makeWritable: (File) -> Unit = {}): Boolean {
    var complete = true
    fun delete(path: Path) {
        try {
            Files.deleteIfExists(path)
        } catch (_: IOException) {
            complete = false
        }
    }
    try {
        // Without FOLLOW_LINKS a link is visited as a file, and deleting it
        // deletes the link.
        Files.walkFileTree(
            root.toPath(),
            object : SimpleFileVisitor<Path>() {
                override fun preVisitDirectory(dir: Path, attrs: BasicFileAttributes): FileVisitResult {
                    makeWritable(dir.toFile())
                    return FileVisitResult.CONTINUE
                }

                override fun visitFile(file: Path, attrs: BasicFileAttributes): FileVisitResult {
                    delete(file)
                    return FileVisitResult.CONTINUE
                }

                override fun visitFileFailed(file: Path, e: IOException): FileVisitResult {
                    delete(file)
                    return FileVisitResult.CONTINUE
                }

                override fun postVisitDirectory(dir: Path, e: IOException?): FileVisitResult {
                    delete(dir)
                    return FileVisitResult.CONTINUE
                }
            },
        )
    } catch (_: IOException) {
        complete = false
    }
    return complete
}
