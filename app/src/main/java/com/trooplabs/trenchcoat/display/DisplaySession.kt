package com.trooplabs.trenchcoat.display

import android.graphics.Bitmap
import android.net.LocalSocket
import android.net.LocalSocketAddress
import android.util.Log
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import java.io.File
import java.io.InputStream
import java.io.OutputStream

/** Filesystem Unix socket transport for Android (connects to Xvnc -rfbunixpath). */
internal class UnixVncTransport(socketFile: File) : VncTransport {
    private val socket = LocalSocket(LocalSocket.SOCKET_STREAM).apply {
        connect(LocalSocketAddress(socketFile.absolutePath, LocalSocketAddress.Namespace.FILESYSTEM))
    }
    override val inputStream: InputStream get() = socket.inputStream
    override val outputStream: OutputStream get() = socket.outputStream
    override val isConnected: Boolean get() = socket.isConnected
    override fun setSoTimeout(timeoutMs: Int) { socket.soTimeout = timeoutMs }
    override fun close() { socket.close() }
}

/**
 * Owns the connection to the in-container display and keeps a [Bitmap] that
 * mirrors the X framebuffer.
 *
 * The RFB connection is made from a background thread; frames are copied
 * into the bitmap under a lock so the UI thread can blit them safely.
 */
class DisplaySession(
    private val host: String = "127.0.0.1",
    private val port: Int = 5901,
    /** App-private Unix socket path (Xvnc -rfbunixpath); falls back to TCP when absent. */
    private val unixSocket: File? = null,
) {

    companion object {
        private const val TAG = "DisplaySession"

        /** Connection attempts, a second apart, before giving up. */
        const val MAX_ATTEMPTS = 120

        /**
         * The same after a connection that worked was lost: the server is
         * up already then, so it answers at once or not at all.
         */
        const val LOST_ATTEMPTS = 10
    }

    /** Current frame size. */
    @Volatile
    var width: Int = 0
        private set

    @Volatile
    var height: Int = 0
        private set

    // These three are Compose state, so the screen recomposes when they
    // change. Plain fields were only re-read when something else happened
    // to recompose, and the screen kept showing "not connected" over a
    // live connection. Snapshot state may be written from any thread.

    /** The framebuffer as an Android bitmap, updated in place. */
    var bitmap: Bitmap? by mutableStateOf(null)
        private set

    var connected: Boolean by mutableStateOf(false)
        private set

    var error: String? by mutableStateOf(null)
        private set

    /** True while (re)connecting; [attempt] counts the tries so far. */
    var connecting: Boolean by mutableStateOf(true)
        private set

    var attempt: Int by mutableIntStateOf(0)
        private set

    /** True when the desktop was up and has gone, rather than never having come up. */
    var stopped: Boolean by mutableStateOf(false)
        private set

    /** Starts the server again. [retry] calls it when nothing answers any more. */
    var startServer: (() -> Unit)? = null

    /** Whether the server's process is still there (or being started), so waiting for it makes sense. */
    var serverAlive: () -> Boolean = { true }

    /**
     * Counts the frames received. Anything that draws [bitmap] reads it,
     * so it is redrawn when new pixels arrive - the phone's screen and an
     * external monitor alike.
     */
    var frames: Int by mutableIntStateOf(0)
        private set

    /** Where the X pointer is, for input that moves it relatively (a trackpad). */
    @Volatile
    var pointerX = 0
        private set

    @Volatile
    var pointerY = 0
        private set

    @Volatile
    private var retryRequested = false

    /** Debugging aid: when set, each connection's byte stream is saved next to it, timestamped. */
    var captureFile: java.io.File? = null

    /** Called (on the reader thread) when Linux puts text on its clipboard. */
    var onClipboard: ((String) -> Unit)? = null

    /** Called (on the main thread) after a tap on the phone's screen has clicked in Linux. */
    var onTapped: (() -> Unit)? = null

    /** Called (on the reader thread) whenever a new frame is available. */
    var onFrame: (() -> Unit)? = null

    @Volatile
    private var client: VncClient? = null
    private var reader: Thread? = null

    /**
     * Outgoing messages (input, update requests) are written from this one
     * thread. Android throws NetworkOnMainThreadException for any socket
     * write on the UI thread, and that is where touch and key events come
     * from. A single thread also keeps the events in order.
     */
    private val sender = java.util.concurrent.Executors.newSingleThreadExecutor { r ->
        Thread(r, "vnc-sender").apply { isDaemon = true }
    }

    private fun send(block: (VncClient) -> Unit) {
        val c = client ?: return
        if (sender.isShutdown) return
        try {
            sender.execute {
                try {
                    block(c)
                } catch (e: Exception) {
                    Log.w(TAG, "could not send to the display", e)
                }
            }
        } catch (_: Exception) {
        }
    }

    /** Connect to the server. This blocks on the network: never call it on the main thread. */
    @Synchronized
    fun start(): Boolean {
        if (connected) return true
        var captureStream: java.io.FileOutputStream? = null
        return try {
            requested = null
            captureStream = captureFile?.let {
                java.io.FileOutputStream(File(it.parentFile, "${it.nameWithoutExtension}-${System.currentTimeMillis()}.bin"))
            }
            val transportFactory: (() -> VncTransport)? = unixSocket?.let { sock ->
                if (sock.exists()) ({ UnixVncTransport(sock) }) else null
            }
            val c = VncClient(host, port, captureStream, transportFactory)
            c.connect()
            captureStream = null // ownership transferred to VncClient
            client = c
            width = c.width
            height = c.height
            pointerX = c.width / 2
            pointerY = c.height / 2
            bitmap = Bitmap.createBitmap(c.width, c.height, Bitmap.Config.ARGB_8888)
            // Nothing drawn in it yet: the screen waits for the first frame.
            frames = 0
            error = null

            c.onUpdate = { rects ->
                // Copy the changed regions into the bitmap.
                val bmp = bitmap
                if (bmp != null && bmp.width == c.width && bmp.height == c.height) {
                    val fb = c.framebuffer
                    synchronized(bmp) {
                        for (r in rects) {
                            if (r.x < 0 || r.y < 0 || r.width <= 0 || r.height <= 0) continue
                            if (r.x + r.width > c.width || r.y + r.height > c.height) continue
                            val start = r.y * c.width + r.x
                            val lastRowEnd = (r.y + r.height - 1) * c.width + r.x + r.width
                            if (start < 0 || lastRowEnd > fb.size) continue
                            bmp.setPixels(fb, start, c.width, r.x, r.y, r.width, r.height)
                        }
                    }
                    frames++
                    onFrame?.invoke()
                }
                // The first update says whether the server can resize.
                applyWantedSize()
            }
            c.onClipboard = { text -> onClipboard?.invoke(text) }
            c.onResize = { w, h ->
                // A new bitmap rather than a resized one: the UI thread may
                // be drawing the old one right now.
                width = w
                height = h
                bitmap = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
                Log.i(TAG, "the display is now ${w}x$h")
            }

            val t = Thread({
                try {
                    c.runLoop()
                } catch (e: Exception) {
                    Log.w(TAG, "display reader stopped", e)
                    error = e.message ?: "the display connection was lost"
                }
                // Whatever the reason, the stream is gone: say so, so the
                // screen can reconnect instead of showing a frozen frame.
                if (client === c) {
                    // [keepConnected] is about to, so that is what to show.
                    connecting = true
                    connected = false
                    onFrame?.invoke()
                }
            }, "vnc-reader")
            t.isDaemon = true
            reader = t

            // Ask for the first frame. After that the client keeps exactly
            // one request outstanding by re-requesting after each update.
            c.requestFullUpdate()

            // Before the reader starts, which says so when it is over.
            connecting = false
            connected = true
            t.start()
            Log.i(TAG, "connected to the display (${c.width}x${c.height})")
            true
        } catch (e: Exception) {
            try { captureStream?.close() } catch (_: Exception) {}
            Log.e(TAG, "could not connect to the display", e)
            error = e.message ?: "could not connect"
            connected = false
            false
        }
    }

    @Synchronized
    fun stop() {
        connected = false
        val c = client
        client = null
        reader = null
        try { c?.close() } catch (_: Exception) {}
    }

    /** Permanently release this session's sender thread. */
    fun shutdown() {
        stop()
        sender.shutdownNow()
    }

    /**
     * Connect, and connect again whenever the stream drops (the server
     * restarted, the phone was asleep). Runs until it is cancelled.
     *
     * The X server needs a while before it accepts connections, and on a
     * phone that can be long - the desktop has to start as well - so a
     * refused connection is retried for a couple of minutes before giving
     * up until [retry]. A server that was up and has gone is not waited
     * for: nothing brings it back but [startServer].
     */
    suspend fun keepConnected() {
        var gaveUp = false
        var wasUp = false
        while (true) {
            if (!connected && (!gaveUp || retryRequested)) {
                val asked = retryRequested
                retryRequested = false
                // Whatever is left of the last connection goes first.
                withContext(Dispatchers.IO) { stop() }
                connecting = true
                attempt = 0
                // Asked to try again, and nobody answers after a brief grace
                // window: Android closed the server, so start it again.
                if (asked) {
                    var quickUp = withContext(Dispatchers.IO) { start() }
                    if (!quickUp) {
                        delay(500)
                        quickUp = withContext(Dispatchers.IO) { start() }
                    }
                    if (!quickUp) {
                        wasUp = false
                        startServer?.invoke()
                    }
                }
                val limit = if (wasUp) LOST_ATTEMPTS else MAX_ATTEMPTS
                var up = connected
                while (!up && attempt < limit) {
                    // Network I/O, which Android refuses on the main thread.
                    up = withContext(Dispatchers.IO) { start() }
                    if (up) break
                    attempt++
                    if (!serverAlive()) break
                    delay(1000)
                }
                gaveUp = !up
                if (up) {
                    wasUp = true
                    // Answered already: a tap while it was connecting must
                    // not start the server again the next time it drops.
                    retryRequested = false
                } else {
                    stopped = wasUp || !serverAlive()
                    connecting = false
                }
            }
            delay(1000)
        }
    }

    /**
     * Drop the connection and make a new one, or try again after giving up:
     * then the desktop itself is started again if it has gone.
     */
    fun retry() {
        retryRequested = true
        connecting = true
        if (connected) stop()
    }

    /** Send a pointer event (mouse move / button). */
    fun pointer(x: Int, y: Int, mask: Int) {
        pointerX = x
        pointerY = y
        send { it.sendPointer(x, y, mask) }
    }

    /**
     * Move the pointer by an offset, as a trackpad or a captured mouse
     * does, keeping it on the screen.
     */
    fun movePointer(dx: Int, dy: Int, mask: Int) {
        val x = (pointerX + dx).coerceIn(0, maxOf(width - 1, 0))
        val y = (pointerY + dy).coerceIn(0, maxOf(height - 1, 0))
        pointer(x, y, mask)
    }

    /**
     * Scroll the wheel at a position.
     *
     * A positive number of steps scrolls up, a negative one down.
     */
    fun scroll(x: Int, y: Int, steps: Int) {
        if (steps == 0) return
        send { it.sendScroll(x, y, steps) }
    }

    /** Send a key event. */
    fun key(keysym: Int, down: Boolean) {
        send { it.sendKey(keysym, down) }
    }

    /**
     * Type text, one key press per character.
     *
     * Soft keyboards hand the app committed text rather than key events,
     * so this is how the on-screen keyboard reaches X. Latin-1 characters
     * are their own keysyms; everything else uses the Unicode keysym range.
     */
    fun type(text: String) {
        if (text.isEmpty()) return
        val keysyms = buildList {
            var i = 0
            while (i < text.length) {
                val cp = text.codePointAt(i)
                i += Character.charCount(cp)
                add(
                    when {
                        cp == '\n'.code -> 0xFF0D
                        cp == '\t'.code -> 0xFF09
                        cp in 0x20..0xFF -> cp
                        else -> 0x01000000 or cp
                    },
                )
            }
        }
        send { c ->
            for (keysym in keysyms) {
                c.sendKey(keysym, true)
                c.sendKey(keysym, false)
            }
        }
    }

    /** True when the server can change size on request (Xvnc can, x11vnc cannot). */
    val canResize: Boolean get() = client?.canResize == true

    /**
     * Ask the X server to change the size of the screen, for instance after
     * the phone rotated. The desktop rearranges itself for the new size.
     */
    fun resize(w: Int, h: Int) {
        if (w <= 0 || h <= 0) return
        wanted = w to h
        applyWantedSize()
    }

    /** The size the screen should have, and the last size asked for. */
    @Volatile
    private var wanted: Pair<Int, Int>? = null

    @Volatile
    private var requested: Pair<Int, Int>? = null

    private fun applyWantedSize() {
        val want = wanted ?: return
        val c = client ?: return
        // Until the server's first update it is unknown whether it can.
        if (!c.canResize) return
        // Asking again for a size the server refused would loop.
        if (want == (width to height) || want == requested) return
        requested = want
        send { it.requestDesktopSize(want.first, want.second) }
    }

    /** Put text on Linux's clipboard. */
    fun sendClipboard(text: String) {
        send { it.sendClipboard(text) }
    }

    /** Ask the server for a complete repaint. */
    fun refresh() {
        send { it.requestFullUpdate() }
    }
}
