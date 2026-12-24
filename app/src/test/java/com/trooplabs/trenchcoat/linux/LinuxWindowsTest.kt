package com.trooplabs.trenchcoat.linux

import com.trooplabs.trenchcoat.ui.RecentApps
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class LinuxWindowsTest {
    private val tmp = File("/data/tmp")

    @Test
    fun `reads what linx-windows writes`() {
        val windows = LinuxWindows.parse(
            """[{"id": 27262979, "app": "firefox", "title": "Caf\u00e9 - Mozilla Firefox", "icon": "0a1b.png", "active": true},
               {"id": 4294967299, "app": "Thunar", "title": "Home", "icon": "", "active": false}]""",
            tmp,
        )
        assertEquals(listOf(27262979L, 4294967299L), windows.map { it.id })
        assertEquals("Café - Mozilla Firefox", windows[0].title)
        assertEquals(File(tmp, "linx-icons/0a1b.png"), windows[0].icon)
        assertTrue(windows[0].active)
        assertNull(windows[1].icon)
        assertFalse(windows[1].active)
    }

    @Test
    fun `a half written or missing list is no windows`() {
        assertTrue(LinuxWindows.parse("", tmp).isEmpty())
        assertTrue(LinuxWindows.parse("""[{"id": 12, "app": "fire""", tmp).isEmpty())
    }

    @Test
    fun `an icon stays inside its folder`() {
        assertNull(LinuxWindows.parse("""[{"id": 1, "app": "x", "title": "", "icon": "../../secret"}]""", tmp)[0].icon)
    }

    @Test
    fun `window classes become names`() {
        assertEquals("Files", LinuxWindow.appName("Thunar"))
        assertEquals("Firefox", LinuxWindow.appName("firefox"))
        assertEquals("Terminal", LinuxWindow.appName("Xfce4-terminal"))
        assertEquals("Maps", LinuxWindow.appName("org.gnome.Maps"))
        assertEquals("Settings manager", LinuxWindow.appName("Xfce4-settings-manager"))
    }

    @Test
    fun `a title says only what the name does not`() {
        fun detail(app: String, title: String) = LinuxWindow(1, app, title, null, false).detail
        assertEquals("root", detail("Thunar", "root - Thunar"))
        assertEquals("root@localhost: ~", detail("Xfce4-terminal", "Terminal - root@localhost: ~"))
        assertEquals("", detail("Galculator", "galculator"))
        assertEquals("News - Mozilla Firefox", detail("firefox", "News - Mozilla Firefox"))
    }

    @Test
    fun `an app opened again moves to the front`() {
        assertEquals(listOf("b", "a", "c"), RecentApps.push(listOf("a", "b", "c"), "b"))
        val many = (1..RecentApps.MOST).map { "$it" }
        assertEquals(RecentApps.MOST, RecentApps.push(many, "new").size)
    }
}
