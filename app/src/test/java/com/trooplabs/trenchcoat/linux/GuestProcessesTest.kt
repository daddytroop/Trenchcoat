package com.trooplabs.trenchcoat.linux

import com.trooplabs.trenchcoat.linux.GuestProcesses.Entry
import org.junit.Assert.assertEquals
import org.junit.Test

/** Which of the app's processes go before the desktop is started again. */
class GuestProcessesTest {
    private val bin = "/data/data/app.trooplabs.trenchcoat/files/bin"
    private val display = "proot -r /linux /bin/bash -c export LINX_DISPLAY=98; /usr/local/lib/linx/display-start.sh; exec sleep infinity"

    private val app = Entry(100, 0, "/system/bin/app_process64", "app.trooplabs.trenchcoat")
    private val console = Entry(300, 0, "$bin/proot", "proot -r /linux /bin/bash --login -i")
    private val shell = Entry(301, 300, "$bin/loader", "/bin/bash --login -i")
    private val sharedMemory = Entry(400, 0, "$bin/proot", "proot --shm-helper")

    @Test
    fun theRestOfTheDesktopGoesAndTheConsoleStays() {
        val all = listOf(
            app, console, shell, sharedMemory,
            Entry(200, 0, "$bin/proot", display),
            Entry(201, 200, "$bin/loader", "sleep infinity"),
            Entry(202, 200, "$bin/loader", "dbus-daemon"),
        )
        // Its proot last: what it runs would otherwise be left without one.
        assertEquals(listOf(201, 202, 200), GuestProcesses.leftovers(all))
    }

    @Test
    fun programsWhoseProotIsGoneGoToo() {
        val all = listOf(app, console, shell, sharedMemory, Entry(210, 0, "$bin/loader", "Xtigervnc :98"))
        assertEquals(listOf(210), GuestProcesses.leftovers(all))
    }

    @Test
    fun nothingToClear() {
        assertEquals(emptyList<Int>(), GuestProcesses.leftovers(listOf(app, console, shell, sharedMemory)))
    }
}
