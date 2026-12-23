package com.trooplabs.trenchcoat.linux

import android.util.Log
import java.io.File

/**
 * Clears away what is left of the desktop before it is started again.
 *
 * When Android closes some of the desktop's programs, the rest stay behind:
 * a proot with half a desktop in it, or - when Android took the proot -
 * programs nobody translates system calls for any more. Neither can be used
 * again, and an X server among them would keep the display's port.
 *
 * They are found in /proc rather than through the [Process] that started
 * them: killing that one leaves its programs running.
 */
object GuestProcesses {
    private const val TAG = "GuestProcesses"

    /** The script the desktop's proot runs, which tells it from the others. */
    private const val DISPLAY_SCRIPT = "/usr/local/lib/linx/display-start.sh"

    /** Where proot is (LinuxPaths.binDir): the same folder has more than one full name. */
    private const val BIN = "/files/bin"

    /** One of the app's processes: [tracer] is the proot it belongs to, 0 for none. */
    data class Entry(val pid: Int, val tracer: Int, val exe: String, val command: String)

    /**
     * The processes that belong to the desktop, its proot last, and those
     * whose proot is gone. The console, the sound server and everything
     * else with a proot of its own is left alone.
     */
    fun leftovers(all: List<Entry>): List<Int> {
        val desktops = all.filter { it.exe.endsWith("$BIN/proot") && it.tracer == 0 && it.command.contains(DISPLAY_SCRIPT) }
            .map { it.pid }
        // proot starts every Linux program through its loader, so that is
        // what they all appear as.
        val programs = all.filter { it.exe.contains("$BIN/loader") && (it.tracer == 0 || it.tracer in desktops) }
            .map { it.pid }
        return programs + desktops
    }

    /** End the desktop, whatever state it is in. Returns how many processes that took. */
    fun stopDesktop(): Int {
        val found = leftovers(read())
        found.forEach { android.os.Process.killProcess(it) }
        Log.i(TAG, "ended ${found.size} processes of the last desktop")
        return found.size
    }

    /** The app's own processes: Android shows an app no others. */
    private fun read(): List<Entry> = File("/proc").listFiles().orEmpty().mapNotNull { dir ->
        val pid = dir.name.toIntOrNull() ?: return@mapNotNull null
        try {
            Entry(
                pid = pid,
                tracer = File(dir, "status").readLines().first { it.startsWith("TracerPid:") }
                    .substringAfter(':').trim().toInt(),
                exe = android.system.Os.readlink("$dir/exe"),
                command = File(dir, "cmdline").readText().replace('\u0000', ' '),
            )
        } catch (_: Exception) {
            // It ended meanwhile, or it is not one of ours.
            null
        }
    }
}
