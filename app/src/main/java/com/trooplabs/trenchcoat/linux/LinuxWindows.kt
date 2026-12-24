package com.trooplabs.trenchcoat.linux

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/** A window open on the Linux desktop. */
data class LinuxWindow(
    /** X's number for it. */
    val id: Long,
    /** Its app, by window class ("firefox"). */
    val app: String,
    val title: String,
    /** Its own icon, a PNG, or null. */
    val icon: File?,
    /** The one in front. */
    val active: Boolean,
) {
    /** The app's name as people write it: "org.gnome.Maps" is Maps, "xfce4-terminal" Terminal. */
    val appName: String get() = appName(app).ifBlank { title }

    /** What its title adds to the app's name: "root - Thunar" is root, "Terminal - ~" just ~. */
    val detail: String get() {
        val names = listOf(appName, app)
        val rest = names.fold(title) { t, name -> t.removeSuffix(" - $name").removePrefix("$name - ") }.trim()
        return if (names.any { it.equals(rest, ignoreCase = true) }) "" else rest
    }

    companion object {
        /** The desktop's own apps, as its menu calls them. */
        private val KNOWN = mapOf("thunar" to "Files", "mousepad" to "Text Editor", "ristretto" to "Image Viewer")

        fun appName(windowClass: String): String {
            KNOWN[windowClass.lowercase()]?.let { return it }
            val last = if (windowClass.count { it == '.' } >= 2) windowClass.substringAfterLast('.') else windowClass
            return last.removePrefix("Xfce4-").removePrefix("xfce4-")
                .replace('-', ' ').replace('_', ' ').trim()
                .replaceFirstChar { it.uppercase() }
        }
    }
}

/**
 * The desktop's open windows, seen from the app. linx-windows.py writes the
 * list to the shared /tmp and does what it is asked with a window; requests
 * go to it through the launcher's connection (NotificationBridge).
 */
object LinuxWindows {
    /** The list in linx-windows.json; its icons are files under [tmp]/linx-icons. */
    fun parse(json: String, tmp: File): List<LinuxWindow> = try {
        val list = JSONArray(json)
        (0 until list.length()).map { i ->
            val w = list.getJSONObject(i)
            LinuxWindow(
                id = w.getLong("id"),
                app = w.optString("app"),
                title = w.optString("title"),
                icon = w.optString("icon")
                    .takeIf { it.isNotEmpty() && '/' !in it && it != "." && it != ".." }
                    ?.let { File(tmp, "linx-icons/$it") },
                active = w.optBoolean("active"),
            )
        }
    } catch (_: Exception) {
        emptyList()
    }

    private fun read(tmp: File): List<LinuxWindow> = try {
        parse(File(tmp, "linx-windows.json").readText(), tmp)
    } catch (_: Exception) {
        emptyList()
    }

    /** "focus" or "close" a window, show the "desktop", or "list" them afresh. Not on the main thread. */
    fun ask(action: String, id: Long? = null): Boolean =
        NotificationBridge.ask(JSONObject().put("window", action).apply { if (id != null) put("id", id) })

    /** The open windows while [watching]; none otherwise. */
    @Composable
    fun watch(tmp: File?, watching: Boolean): List<LinuxWindow> {
        var windows by remember { mutableStateOf<List<LinuxWindow>>(emptyList()) }
        LaunchedEffect(tmp, watching) {
            if (tmp == null || !watching) {
                windows = emptyList()
                return@LaunchedEffect
            }
            while (true) {
                windows = withContext(Dispatchers.IO) { read(tmp) }
                withContext(Dispatchers.IO) { ask("list") }
                delay(150)
                windows = withContext(Dispatchers.IO) { read(tmp) }
                delay(1000)
            }
        }
        return windows
    }
}
