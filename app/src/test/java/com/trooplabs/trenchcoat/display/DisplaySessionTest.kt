package com.trooplabs.trenchcoat.display

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.net.ServerSocket

/** Try again brings back a desktop that Android has closed. */
class DisplaySessionTest {
    private val display = ServerSocket(0).use { it.localPort }
    private val session = DisplaySession("127.0.0.1", display)

    private fun running(block: suspend CoroutineScope.() -> Unit) = runBlocking(Dispatchers.Default) {
        val job = launch { session.keepConnected() }
        try {
            withTimeout(40_000) { block() }
        } catch (e: kotlinx.coroutines.TimeoutCancellationException) {
            throw AssertionError("connected=${session.connected} connecting=${session.connecting} error=${session.error}", e)
        } finally {
            job.cancel()
            session.stop()
        }
    }

    private suspend fun until(what: () -> Boolean) {
        while (!what()) delay(20)
    }

    @Test
    fun tryAgainStartsADesktopThatHasGone() = running {
        val first = FakeVncServer().apply { start(display) }
        until { session.connected }
        var starts = 0
        var second: FakeVncServer? = null
        session.startServer = {
            starts++
            second = FakeVncServer().apply { start(display) }
        }

        // The X server dies and its proot lives on, so the process says
        // nothing: it has to be noticed all the same, and before long.
        first.drop()
        until { !session.connected }
        assertTrue("not yet given up on", session.connecting)
        until { !session.connecting }
        assertTrue("it was up, and has stopped", session.stopped)
        assertEquals("nothing starts by itself", 0, starts)

        session.retry()
        assertTrue("the tap shows at once", session.connecting)
        until { session.connected }
        assertEquals(1, starts)
        second?.drop()
    }

    @Test
    fun aDesktopWhoseProcessEndedIsNotWaitedFor() = running {
        var alive = false
        session.serverAlive = { alive }
        until { !session.connecting }
        assertTrue(session.stopped)
        assertTrue("two minutes of waiting would be for nothing", session.attempt <= 2)

        var server: FakeVncServer? = null
        session.startServer = {
            alive = true
            // A phone takes a few seconds to bring the X server up.
            launch {
                delay(2500)
                server = FakeVncServer().apply { start(display) }
            }
        }
        session.retry()
        until { session.connected }
        assertFalse(session.connecting)
        server?.drop()
    }

    @Test
    fun reconnectWithTheDesktopUpStartsNothing() = running {
        val server = FakeVncServer().apply { start(display, connections = 2) }
        until { session.connected }
        var starts = 0
        session.startServer = { starts++ }
        session.retry()
        assertFalse(session.connected)
        until { session.connected }
        assertEquals(0, starts)
        server.drop()
    }
}
