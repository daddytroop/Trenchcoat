package com.trooplabs.trenchcoat.linux

import android.content.Context
import android.os.storage.StorageManager
import android.util.Log
import java.io.File
import java.io.FileInputStream
import java.io.IOException
import java.util.Locale

/** Not enough room on the phone. The message is shown as it is. */
class NotEnoughSpace(message: String) : IOException(message)

/**
 * Whether Ubuntu fits, asked before unpacking it.
 *
 * Without the question a nearly full phone found out halfway: the unpack
 * stopped with a system error, or left a Linux with files missing.
 */
object FreeSpace {
    private const val TAG = "FreeSpace"

    /** Room for what the first start writes. */
    private const val FIRST_START = 100_000_000L

    /**
     * What unpacking takes while it runs: the archive is copied out of the
     * APK first, and both are there until the end. Files take whole blocks,
     * so [unpacked] - their size in the archive - grows by up to a tenth.
     */
    fun needed(archive: Long, unpacked: Long): Long = archive + unpacked + unpacked / 10 + FIRST_START

    /** What to tell someone whose phone is too full. */
    fun message(needed: Long, free: Long): String {
        // In tenths of a gigabyte, as Android's Settings counts them, and
        // never rounded to the hopeful side. What to free is worked out from
        // the two numbers shown, so that they add up.
        val need = (needed + 99_999_999) / 100_000_000
        val have = free / 100_000_000
        fun gb(tenths: Long) = String.format(Locale.US, "%d.%d GB", tenths / 10, tenths % 10)
        return "There is not enough free space. Unpacking Ubuntu needs ${gb(need)} and the phone has " +
            "${gb(have)} free. Free up at least ${gb(need - have)}, then tap Retry. " +
            "The apps you pick in setup need about 1 GB more."
    }

    /** The unpacked size a gzip file gives in its last four bytes (right below 4 GB). */
    fun gzipSize(tail: ByteArray): Long =
        (0..3).fold(0L) { size, i -> size or ((tail[i].toLong() and 0xFF) shl (8 * i)) }

    /** The size of an asset stored as it is, and its size once unpacked. */
    fun sizes(context: Context, asset: String): Pair<Long, Long> = context.assets.openFd(asset).use { fd ->
        if (fd.length < 4L) return@use fd.length to fd.length
        val tail = ByteArray(4)
        val buf = java.nio.ByteBuffer.wrap(tail)
        FileInputStream(fd.fileDescriptor).channel.let { channel ->
            channel.position(fd.startOffset + fd.length - 4)
            while (buf.hasRemaining()) {
                if (channel.read(buf) <= 0) break
            }
        }
        fd.length to gzipSize(tail)
    }

    /**
     * Make sure [bytes] are free in [dir], or throw [NotEnoughSpace].
     *
     * Android empties other apps' caches for an app that asks, so that is
     * tried before giving up.
     */
    fun require(context: Context, dir: File, bytes: Long) {
        if (dir.usableSpace >= bytes) return
        try {
            val storage = context.getSystemService(StorageManager::class.java)
            storage.allocateBytes(storage.getUuidForPath(dir), bytes)
        } catch (e: Exception) {
            Log.i(TAG, "Android has no more space to give: ${e.message}")
        }
        val free = dir.usableSpace
        if (free < bytes) throw NotEnoughSpace(message(bytes, free))
    }

    /** Whether this is the disk being full, however deep it is wrapped. */
    fun isDiskFull(e: Throwable?): Boolean =
        generateSequence(e) { it.cause }.take(8).any { cause ->
            cause.message.orEmpty().let { it.contains("ENOSPC") || it.contains("No space left", ignoreCase = true) }
        }
}
