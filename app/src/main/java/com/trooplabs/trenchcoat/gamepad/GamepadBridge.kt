package com.trooplabs.trenchcoat.gamepad

import android.util.Log
import com.trooplabs.trenchcoat.linux.LinuxPaths
import com.trooplabs.trenchcoat.linux.LinuxRuntime
import java.io.File
import java.io.FileOutputStream
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Bridges the on-screen gamepad to the Linux session via `gamepad-helper.py`.
 *
 * When `/dev/uinput` is accessible to the app, this launches the helper inside
 * the container and streams state lines directly into the shared `/tmp` FIFO
 * (`paths.sharedTmpDir/linx-gamepad.fifo`) from a dedicated background thread
 * — never blocking the UI thread or spawning `proot` per input event.
 *
 * On standard unrooted Android devices where `/dev/uinput` is unavailable,
 * [start] returns `false` so the gamepad falls back to keyboard mode cleanly.
 */
class GamepadBridge(
    private val runtime: LinuxRuntime,
    private val paths: LinuxPaths,
) {

    private val running = AtomicBoolean(false)
    @Volatile private var helperProcess: Process? = null
    private val queue = LinkedBlockingQueue<String>(64)
    private var writerThread: Thread? = null

    private val fifoFile: File get() = File(paths.sharedTmpDir, "linx-gamepad.fifo")

    /**
     * Verify `/dev/uinput` is usable and start the in-guest helper.
     * Must be called off the main thread.
     */
    @Synchronized
    fun start(): Boolean {
        if (running.get()) return true
        return try {
            val check = runtime.shell(
                "test -f /usr/local/lib/linx/gamepad-helper.py && test -w /dev/uinput && echo READY || echo UNAVAILABLE",
                timeoutSeconds = 15,
            )
            if (!check.output.contains("READY")) {
                Log.i(TAG, "uinput not available; using keyboard gamepad mode")
                return false
            }
            val proc = runtime.startPersistent(listOf("python3", "/usr/local/lib/linx/gamepad-helper.py"))
                ?: return false
            helperProcess = proc
            // Wait briefly for the helper to create the FIFO (or exit on failure).
            var ready = false
            repeat(30) {
                if (!proc.isAlive) return@repeat
                if (fifoFile.exists()) {
                    ready = true
                    return@repeat
                }
                Thread.sleep(100)
            }
            if (!ready || !proc.isAlive) {
                proc.destroyForcibly()
                helperProcess = null
                return false
            }
            running.set(true)
            writerThread = Thread({ writeLoop() }, "gamepad-writer").apply {
                isDaemon = true
                start()
            }
            true
        } catch (e: Exception) {
            Log.e(TAG, "failed to start gamepad bridge", e)
            stop()
            false
        }
    }

    /**
     * Queue the current controller state for delivery to the guest (non-blocking).
     */
    fun pushState(state: GamepadState) {
        if (!running.get()) return
        val payload = formatPayload(state)
        // Drop oldest queued frame if writer is behind so inputs stay fresh.
        while (!queue.offer(payload)) {
            queue.poll()
        }
    }

    private fun writeLoop() {
        var out: FileOutputStream? = null
        try {
            while (running.get()) {
                val line = queue.poll(500, TimeUnit.MILLISECONDS) ?: continue
                try {
                    if (out == null) out = FileOutputStream(fifoFile)
                    out.write((line + "\n").toByteArray(Charsets.US_ASCII))
                    out.flush()
                } catch (e: Exception) {
                    Log.w(TAG, "gamepad fifo write failed", e)
                    try { out?.close() } catch (_: Exception) {}
                    out = null
                    if (helperProcess?.isAlive != true) {
                        running.set(false)
                        break
                    }
                }
            }
        } catch (_: InterruptedException) {
        } finally {
            try { out?.close() } catch (_: Exception) {}
        }
    }

    @Synchronized
    fun stop() {
        running.set(false)
        writerThread?.interrupt()
        writerThread = null
        queue.clear()
        try { helperProcess?.destroyForcibly() } catch (_: Exception) {}
        helperProcess = null
    }

    companion object {
        private const val TAG = "GamepadBridge"

        internal fun formatPayload(state: GamepadState): String = buildString {
            append(state.leftX).append(' ')
            append(state.leftY).append(' ')
            append(state.rightX).append(' ')
            append(state.rightY).append(' ')
            append(state.leftTrigger).append(' ')
            append(state.rightTrigger).append(' ')
            append(state.pressedButtons().joinToString(","))
        }
    }
}
