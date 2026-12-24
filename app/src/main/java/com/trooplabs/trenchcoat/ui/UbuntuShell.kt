package com.trooplabs.trenchcoat.ui

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.interaction.collectIsDraggedAsState
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Code
import androidx.compose.material.icons.filled.EditNote
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.Public
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.DesktopWindows
import androidx.compose.material.icons.filled.ShoppingBag
import androidx.compose.material.icons.filled.Speed
import androidx.compose.material.icons.filled.SportsEsports
import androidx.compose.material.icons.filled.VideogameAsset
import androidx.compose.material.icons.filled.Terminal
import androidx.compose.material.icons.filled.Widgets
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.trooplabs.trenchcoat.R
import com.trooplabs.trenchcoat.display.WindowIcon
import com.trooplabs.trenchcoat.linux.LinuxWindow
import com.trooplabs.trenchcoat.linux.LinuxWindows
import com.trooplabs.trenchcoat.ui.theme.UbuntuPalette
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * The application launcher, shown over the Linux desktop.
 *
 * A search field, what is open on the desktop, the apps opened last and all
 * of them in a grid. It is the Android side of the system, so it
 * follows Android conventions: a back arrow returns to the desktop.
 */
@Composable
fun UbuntuShell(
    apps: List<AppEntry>,
    /** The container's root, where the apps' icon files are. */
    iconRoot: java.io.File? = null,
    /** Put a shortcut to a Linux app on the phone's home screen. */
    onPin: ((AppEntry) -> Unit)? = null,
    wide: Boolean,
    onLaunchApp: (AppEntry) -> Unit,
    onOpenStore: () -> Unit,
    onBack: () -> Unit = {},
    /** Files in the Linux home folder whose names match, as paths in Linux. */
    searchFiles: suspend (String) -> List<String> = { emptyList() },
    /** Open a file found by the search (MainActivity asks which app). */
    onOpenFile: (String) -> Unit = {},
    /** Open Software searching Flathub for this. */
    onSearchStore: (String) -> Unit = { onOpenStore() },
    /**
     * The app is the phone's home screen: every phone app is listed, and
     * the corner button opens the Linux desktop rather than going back.
     */
    homeMode: Boolean = false,
    onOpenSettings: () -> Unit = {},
    /** The desktop is up; [tmpDir], shared with Linux, has its open windows. */
    running: Boolean = false,
    tmpDir: java.io.File? = null,
    modifier: Modifier = Modifier,
) {
    var query by remember { mutableStateOf("") }
    // One search for everything: past the Linux apps, the phone's own apps,
    // files, and Flathub apps that are not installed yet.
    val context = androidx.compose.ui.platform.LocalContext.current
    // Read again whenever the screen comes back, so apps installed or
    // removed meanwhile show (this is the home screen, for some).
    var phoneAppsRead by remember { androidx.compose.runtime.mutableIntStateOf(0) }
    val lifecycle = androidx.lifecycle.compose.LocalLifecycleOwner.current.lifecycle
    androidx.compose.runtime.DisposableEffect(lifecycle) {
        val observer = androidx.lifecycle.LifecycleEventObserver { _, event ->
            if (event == androidx.lifecycle.Lifecycle.Event.ON_RESUME) phoneAppsRead++
        }
        lifecycle.addObserver(observer)
        onDispose { lifecycle.removeObserver(observer) }
    }
    val phoneApps by produceState(PhoneApps.last, phoneAppsRead) {
        value = withContext(Dispatchers.Default) { PhoneApps.list(context) }.also { PhoneApps.last = it }
    }
    val phoneMatches = remember(query, phoneApps) {
        if (query.isBlank()) emptyList() else phoneApps.filter { it.label.contains(query.trim(), ignoreCase = true) }.take(8)
    }
    var fileMatches by remember { mutableStateOf<List<String>>(emptyList()) }
    var storeMatches by remember { mutableStateOf<List<FlathubHit>>(emptyList()) }
    androidx.compose.runtime.LaunchedEffect(query) {
        fileMatches = emptyList()
        storeMatches = emptyList()
        val q = query.trim()
        if (q.length < 2) return@LaunchedEffect
        kotlinx.coroutines.delay(400)
        val installedNames = apps.map { it.name.lowercase() }.toSet()
        coroutineScope {
            val filesJob = async {
                try {
                    searchFiles(q)
                } catch (_: Exception) {
                    emptyList()
                }
            }
            val storeJob = async {
                try {
                    FlathubApi.search(q, onlyThisPhone = true)
                        .filter { it.name.lowercase() !in installedNames }
                        .take(4)
                } catch (_: Exception) {
                    emptyList()
                }
            }
            fileMatches = filesJob.await()
            storeMatches = storeJob.await()
        }
    }
    val filtered = remember(apps, query) {
        if (query.isBlank()) apps
        else apps.filter {
            it.name.contains(query, ignoreCase = true) || it.summary.contains(query, ignoreCase = true)
        }
    }
    val linuxApps = filtered.filter {
        it.category == AppEntry.Category.LINUX || it.category == AppEntry.Category.TERMINAL
    }
    val flatpaks = filtered.filter { it.category == AppEntry.Category.FLATPAK }
    val system = filtered.filter { it.category == AppEntry.Category.SYSTEM }

    val windows = LinuxWindows.watch(tmpDir, running)
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    fun openPhone(app: PhoneApp) {
        RecentApps.opened(context, "phone:" + app.pkg)
        PhoneApps.open(context, app.pkg)
    }
    fun openLinux(app: AppEntry) {
        RecentApps.opened(context, "linux:" + app.id)
        onLaunchApp(app)
    }
    // The list as it was when the screen opened: it does not shuffle under
    // the finger as an app starts.
    androidx.compose.runtime.LaunchedEffect(phoneAppsRead) { RecentApps.load(context) }
    val recent = remember(phoneAppsRead, RecentApps.keys.isEmpty(), apps, phoneApps) {
        RecentApps.keys.mapNotNull { key ->
            val id = key.substringAfter(':')
            if (key.startsWith("phone:")) phoneApps.firstOrNull { it.pkg == id } else apps.firstOrNull { it.id == id }
        }
    }
    // As the home screen: everything, or one side of it.
    var show by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(HomeFilter.ALL) }
    val linuxShown = !homeMode || query.isNotBlank() || show != HomeFilter.PHONE
    val phoneShown = homeMode && query.isBlank() && show != HomeFilter.LINUX

    TrenchcoatScreen(
        title = if (homeMode) rememberClock() else "Apps",
        subtitle = if (homeMode) rememberDay() else null,
        onBack = onBack,
        modifier = modifier,
        backIcon = if (homeMode) Icons.Default.DesktopWindows else Icons.AutoMirrored.Filled.ArrowBack,
        backLabel = if (homeMode) "Open the Linux desktop" else "Back to the desktop",
        trailing = {
            if (!homeMode) {
                Text(rememberClock(), color = Ui.inkSoft, fontSize = 15.sp, fontWeight = FontWeight.Medium)
                Spacer(Modifier.width(12.dp))
            }
            Box(
                Modifier
                    .size(42.dp)
                    .clip(CircleShape)
                    .background(Ui.card)
                    .border(1.dp, Ui.edge, CircleShape)
                    .pressable(onClick = onOpenSettings),
                contentAlignment = Alignment.Center,
            ) {
                Icon(Icons.Default.Settings, contentDescription = "Settings", tint = Ui.ink, modifier = Modifier.size(21.dp))
            }
        },
    ) {
        SearchBar(
            query = query,
            onQueryChange = { query = it },
            hint = "Search apps, files and Flathub",
            modifier = Modifier
                .widthIn(max = Ui.maxWidth)
                .fillMaxWidth()
                .padding(horizontal = Ui.gutter)
                .padding(top = 2.dp, bottom = 6.dp)
                .align(Alignment.CenterHorizontally),
        )

        // The open windows and the recent apps come in above the grid just
        // after it is drawn, and it would stay where it was, below them.
        val grid = rememberLazyGridState()
        var touched by remember { mutableStateOf(false) }
        val dragged by grid.interactionSource.collectIsDraggedAsState()
        androidx.compose.runtime.LaunchedEffect(dragged) { if (dragged) touched = true }
        androidx.compose.runtime.LaunchedEffect(windows.isNotEmpty(), recent.isNotEmpty(), phoneApps.isNotEmpty()) {
            if (!touched) grid.scrollToItem(0)
        }
        LazyVerticalGrid(
            state = grid,
            columns = GridCells.Adaptive(minSize = if (wide) 108.dp else 84.dp),
            modifier = Modifier
                .weight(1f)
                .widthIn(max = 900.dp)
                .align(Alignment.CenterHorizontally)
                .topFade(),
            contentPadding = PaddingValues(start = 10.dp, end = 10.dp, top = 10.dp, bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            if (query.isBlank() && (homeMode || windows.isNotEmpty())) {
                item(key = "desktop", span = { GridItemSpan(maxLineSpan) }) {
                    DesktopCard(running, windows, onOpen = onBack) { w ->
                        scope.launch(Dispatchers.IO) { LinuxWindows.ask("focus", w.id) }
                        onBack()
                    }
                }
            }
            if (query.isBlank() && recent.isNotEmpty()) {
                item(key = "recent", span = { GridItemSpan(maxLineSpan) }) {
                    Column {
                        SectionLabel("Recent")
                        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState())) {
                            recent.forEach { app ->
                                Box(Modifier.width(84.dp)) {
                                    when (app) {
                                        is PhoneApp -> PhoneAppTile(app) { openPhone(app) }
                                        is AppEntry -> AppTile(app = app, iconRoot = iconRoot, onClick = { openLinux(app) }, onPin = onPin.takeIf { app.isLinuxApp })
                                    }
                                }
                            }
                        }
                    }
                }
            }
            if (homeMode && query.isBlank()) {
                item(key = "filter", span = { GridItemSpan(maxLineSpan) }) {
                    Row(
                        Modifier.padding(start = 6.dp, top = 12.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        HomeFilter.entries.forEach { f -> Chip(f.label, show == f) { show = f } }
                    }
                }
            }
            if (phoneShown) {
                item(span = { GridItemSpan(maxLineSpan) }) { SectionLabel("Phone apps") }
                items(phoneApps, key = { "home:" + it.pkg }) { app ->
                    PhoneAppTile(app) { openPhone(app) }
                }
            }
            if (linuxShown && linuxApps.isNotEmpty()) {
                if (query.isBlank()) item(span = { GridItemSpan(maxLineSpan) }) { SectionLabel("Linux apps") }
                items(linuxApps, key = { it.id }) { app ->
                    AppTile(app = app, iconRoot = iconRoot, onClick = { openLinux(app) }, onPin = onPin.takeIf { app.isLinuxApp })
                }
            }
            if (linuxShown && flatpaks.isNotEmpty()) {
                item(span = { GridItemSpan(maxLineSpan) }) { SectionLabel("From Flathub") }
                items(flatpaks, key = { it.id }) { app ->
                    AppTile(app = app, iconRoot = iconRoot, onClick = { openLinux(app) }, onPin = onPin.takeIf { app.isLinuxApp })
                }
            }
            if (linuxShown && system.isNotEmpty()) {
                item(span = { GridItemSpan(maxLineSpan) }) { SectionLabel("System") }
                items(system, key = { it.id }) { app ->
                    AppTile(app = app, iconRoot = iconRoot, onClick = { openLinux(app) }, onPin = onPin.takeIf { app.isLinuxApp })
                }
            }
            if (phoneMatches.isNotEmpty()) {
                item(span = { GridItemSpan(maxLineSpan) }) { SectionLabel("On the phone") }
                items(phoneMatches, key = { "phone:" + it.pkg }) { app ->
                    PhoneAppTile(app) { openPhone(app) }
                }
            }
            if (fileMatches.isNotEmpty()) {
                item(span = { GridItemSpan(maxLineSpan) }) { SectionLabel("Files") }
                items(fileMatches, key = { "file:$it" }, span = { GridItemSpan(maxLineSpan) }) { path ->
                    ResultRow(
                        title = path.substringAfterLast('/'),
                        subtitle = path.substringBeforeLast('/').replace("/root", "Home"),
                        icon = Icons.Default.Description,
                        onClick = { onOpenFile(path) },
                    )
                }
            }
            if (storeMatches.isNotEmpty()) {
                item(span = { GridItemSpan(maxLineSpan) }) { SectionLabel("Install from Flathub") }
                items(storeMatches, key = { "store:" + it.id }, span = { GridItemSpan(maxLineSpan) }) { hit ->
                    ResultRow(
                        title = hit.name,
                        subtitle = hit.summary,
                        icon = Icons.Default.ShoppingBag,
                        onClick = { onSearchStore(hit.name) },
                    )
                }
            }
            if (filtered.isEmpty() && phoneMatches.isEmpty() && fileMatches.isEmpty() && storeMatches.isEmpty()) {
                item(span = { GridItemSpan(maxLineSpan) }) {
                    Column(
                        Modifier
                            .fillMaxWidth()
                            .padding(vertical = 32.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        Text("Nothing matches “$query”", color = Color.White.copy(alpha = 0.8f))
                        Spacer(Modifier.height(12.dp))
                        PillButton("Search Flathub", onOpenStore)
                    }
                }
            }
        }
    }
}

/** What the home screen's grid shows. */
private enum class HomeFilter(val label: String) { ALL("All"), PHONE("Phone"), LINUX("Linux") }

/** A launcher app on the phone, for the search. */
data class PhoneApp(val pkg: String, val label: String, val icon: androidx.compose.ui.graphics.ImageBitmap?)

object PhoneApps {
    /** The list as last read, shown at once while it is read again. */
    @Volatile var last: List<PhoneApp> = emptyList()

    fun list(context: android.content.Context): List<PhoneApp> = try {
        val pm = context.packageManager
        pm.queryIntentActivities(
            android.content.Intent(android.content.Intent.ACTION_MAIN).addCategory(android.content.Intent.CATEGORY_LAUNCHER), 0,
        ).filter { it.activityInfo.packageName != context.packageName }
            .distinctBy { it.activityInfo.packageName }
            .map { info ->
                val icon = try {
                    val d = info.loadIcon(pm)
                    val bmp = android.graphics.Bitmap.createBitmap(96, 96, android.graphics.Bitmap.Config.ARGB_8888)
                    d.setBounds(0, 0, 96, 96)
                    d.draw(android.graphics.Canvas(bmp))
                    bmp.asImageBitmap()
                } catch (_: Exception) {
                    null
                }
                PhoneApp(info.activityInfo.packageName, info.loadLabel(pm).toString(), icon)
            }
            .sortedBy { it.label.lowercase() }
    } catch (_: Exception) {
        emptyList()
    }

    fun info(context: android.content.Context, pkg: String) {
        try {
            context.startActivity(
                android.content.Intent(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS, android.net.Uri.parse("package:$pkg"))
                    .addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK),
            )
        } catch (_: Exception) {
        }
    }

    fun open(context: android.content.Context, pkg: String) {
        context.packageManager.getLaunchIntentForPackage(pkg)?.let {
            try {
                context.startActivity(it.addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK))
            } catch (_: Exception) {
            }
        }
    }
}

@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
private fun PhoneAppTile(app: PhoneApp, onClick: () -> Unit) {
    val context = androidx.compose.ui.platform.LocalContext.current
    Column(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(18.dp))
            // Long-press: the app's own page in Android's settings (to uninstall it, for one).
            .combinedClickable(onClick = onClick, onLongClick = { PhoneApps.info(context, app.pkg) })
            .padding(vertical = 10.dp, horizontal = 2.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        if (app.icon != null) {
            androidx.compose.foundation.Image(app.icon, contentDescription = null, modifier = Modifier.size(TILE_ICON))
        } else {
            Box(Modifier.size(TILE_ICON))
        }
        Spacer(Modifier.height(7.dp))
        TileLabel(app.label)
    }
}

@Composable
private fun ResultRow(title: String, subtitle: String, icon: androidx.compose.ui.graphics.vector.ImageVector, onClick: () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 6.dp, vertical = 3.dp)
            .clip(RoundedCornerShape(16.dp))
            .background(Ui.card)
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        IconBadge(icon, size = 34.dp)
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(title, color = Color.White, fontSize = 15.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (subtitle.isNotBlank()) {
                Text(subtitle, color = Color.White.copy(alpha = 0.65f), fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

@Composable
private fun SectionLabel(text: String) {
    Text(
        text.uppercase(),
        color = Ui.inkFaint,
        fontSize = 12.sp,
        fontWeight = FontWeight.SemiBold,
        letterSpacing = 1.2.sp,
        modifier = Modifier.padding(start = 10.dp, top = 18.dp, bottom = 6.dp),
    )
}

/** Every tile's icon is this size, so the grid's rows and columns line up. */
private val TILE_ICON = 54.dp

/** A tile's name: up to two lines, centred, the same height either way. */
@Composable
private fun TileLabel(text: String) {
    Text(
        text,
        color = Ui.ink,
        fontSize = 12.5.sp,
        lineHeight = 15.sp,
        fontWeight = FontWeight.Medium,
        minLines = 2,
        maxLines = 2,
        overflow = TextOverflow.Ellipsis,
        textAlign = TextAlign.Center,
        modifier = Modifier.fillMaxWidth().padding(horizontal = 2.dp),
    )
}

/** The icon the launcher draws for an app. */
private fun iconFor(app: AppEntry): ImageVector = when (app.id) {
    "terminal" -> Icons.Default.Terminal
    "browser" -> Icons.Default.Public
    "files" -> Icons.Default.Folder
    "text-editor" -> Icons.Default.EditNote
    "system-info" -> Icons.Default.Speed
    "settings" -> Icons.Default.Settings
    "store" -> Icons.Default.ShoppingBag
    "gamepad" -> Icons.Default.SportsEsports
    "steam" -> Icons.Default.VideogameAsset
    "console" -> Icons.Default.Code
    else -> Icons.Default.Widgets
}

/** Decoded icons, by path: the grid is rebuilt often, the files do not change. */
private val iconCache = android.util.LruCache<String, ImageBitmap>(96)

/**
 * An app's icon file from the container, as a bitmap; null while it loads
 * or when there is none. PNGs decode directly; SVGs (many themes' only
 * size for some apps) are rendered at 192 pixels.
 */
@Composable
internal fun rememberAppIcon(root: java.io.File?, path: String?): ImageBitmap? {
    val icon by produceState(path?.let { iconCache.get(it) }, root, path) {
        if (value != null || root == null || path == null) return@produceState
        value = withContext(Dispatchers.IO) {
            decodeAppIcon(root, path)?.asImageBitmap()?.also { iconCache.put(path, it) }
        }
    }
    return icon
}

/**
 * An app's icon file from the container (a container path under [root]) as
 * a bitmap, or null. SVGs are rendered at [size] pixels. Slow: off the main
 * thread. Also used for notifications and home-screen shortcuts.
 */
fun decodeAppIcon(root: java.io.File, path: String, size: Int = 192): android.graphics.Bitmap? = try {
    val rootCanonical = root.canonicalFile
    val file = java.io.File(rootCanonical, path.removePrefix("/")).canonicalFile
    if (file.path != rootCanonical.path && !file.path.startsWith(rootCanonical.path + java.io.File.separator)) {
        null
    } else if (path.endsWith(".svg")) {
        val svg = file.inputStream().use { com.caverock.androidsvg.SVG.getFromInputStream(it) }
        // Without a viewBox a resized SVG is drawn at its own size in a corner.
        if (svg.documentViewBox == null && svg.documentWidth > 0f && svg.documentHeight > 0f) {
            svg.setDocumentViewBox(0f, 0f, svg.documentWidth, svg.documentHeight)
        }
        svg.documentWidth = size.toFloat()
        svg.documentHeight = size.toFloat()
        val bmp = android.graphics.Bitmap.createBitmap(size, size, android.graphics.Bitmap.Config.ARGB_8888)
        svg.renderToCanvas(android.graphics.Canvas(bmp))
        bmp
    } else {
        android.graphics.BitmapFactory.decodeFile(file.absolutePath)
    }
} catch (_: Exception) {
    null
} catch (_: OutOfMemoryError) {
    null
}

/** A single app in the grid. */
@Composable
@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
fun AppTile(
    app: AppEntry,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    iconRoot: java.io.File? = null,
    /** A long press offers "Add to home screen". */
    onPin: ((AppEntry) -> Unit)? = null,
) {
    val picture = rememberAppIcon(iconRoot, app.iconPath)
    var menu by remember { mutableStateOf(false) }
    // The menu opens at the tile: it is anchored to the Box around it.
    Box(modifier) {
    androidx.compose.material3.DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
        androidx.compose.material3.DropdownMenuItem(
            text = { Text("Add to home screen") },
            onClick = {
                menu = false
                onPin?.invoke(app)
            },
        )
    }
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(18.dp))
            .combinedClickable(
                onClick = onClick,
                onLongClick = if (onPin != null) ({ menu = true }) else null,
            )
            .padding(vertical = 10.dp, horizontal = 2.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        if (picture != null) {
            // The app's own icon, as the desktop's menu shows it.
            Image(picture, contentDescription = null, modifier = Modifier.size(TILE_ICON))
        } else {
            Box(
                modifier = Modifier
                    .size(TILE_ICON)
                    .clip(RoundedCornerShape(16.dp))
                    .background(
                        Brush.linearGradient(
                            listOf(Color(app.accent), Color(app.accent).copy(alpha = 0.78f)),
                        ),
                    ),
                contentAlignment = Alignment.Center,
            ) {
                Icon(iconFor(app), contentDescription = null, tint = Color.White, modifier = Modifier.size(28.dp))
            }
        }
        Spacer(Modifier.height(7.dp))
        TileLabel(app.name)
    }
    }
}

/** What Linux runs on, for Settings' About. */
fun systemInfo(info: GuestInfo): List<Pair<String, String>> = listOf(
    "Architecture" to info.architecture,
    "Kernel" to info.kernel.substringBefore('-'),
    "Flatpak" to info.flatpakVersion.removePrefix("Flatpak "),
    "Flathub" to if (info.flathubRemotes.isEmpty()) "not configured" else "configured",
    "Storage" to diskSummary(info.diskUsage),
).filter { it.second.isNotBlank() && it.second != "-" }

/** "/dev/block/dm-40 7.8G 2.5G 5.2G 33% /" becomes "5.2G free of 7.8G". */
private fun diskSummary(df: String): String {
    val fields = df.trim().split(Regex("\\s+"))
    return if (fields.size >= 4) "${fields[3]} free of ${fields[1]}" else df.ifBlank { "-" }
}

/**
 * The way to the Linux desktop, with the windows open on it: a tap on one
 * goes straight to it.
 */
@Composable
private fun DesktopCard(running: Boolean, windows: List<LinuxWindow>, onOpen: () -> Unit, onOpenWindow: (LinuxWindow) -> Unit) {
    Column(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 6.dp)
            .clip(Ui.cardShape)
            .background(Brush.linearGradient(listOf(Ui.accent.copy(alpha = 0.42f), Ui.card)))
            .border(1.dp, Ui.edge, Ui.cardShape)
            .clickable(onClick = onOpen)
            .padding(16.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconBadge(Icons.Default.DesktopWindows, size = 42.dp)
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f)) {
                Text("Linux desktop", color = Ui.ink, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
                Text(
                    when {
                        !running -> "Starting…"
                        windows.isEmpty() -> "Running, nothing open"
                        windows.size == 1 -> "1 window open"
                        else -> "${windows.size} windows open"
                    },
                    color = Ui.inkSoft,
                    fontSize = 12.5.sp,
                )
            }
            Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = null, tint = Ui.inkSoft)
        }
        if (windows.isNotEmpty()) {
            Row(
                Modifier.fillMaxWidth().padding(top = 12.dp).horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                windows.forEach { w ->
                    Row(
                        Modifier
                            .clip(RoundedCornerShape(16.dp))
                            .background(Color.Black.copy(alpha = 0.25f))
                            .clickable { onOpenWindow(w) }
                            .padding(start = 8.dp, end = 14.dp, top = 8.dp, bottom = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        WindowIcon(w, 26.dp)
                        Spacer(Modifier.width(8.dp))
                        Text(w.appName, color = Ui.ink, fontSize = 13.sp, maxLines = 1)
                    }
                }
            }
        }
    }
}

/**
 * The apps opened last, phone and Linux together, newest first; kept as
 * "linux:firefox" and "phone:com.android.chrome".
 */
object RecentApps {
    private const val KEY = "recent_apps"
    const val MOST = 8

    var keys by mutableStateOf<List<String>>(emptyList())
        private set

    fun load(context: android.content.Context) {
        val saved = context.getSharedPreferences("settings", android.content.Context.MODE_PRIVATE).getString(KEY, null)
        keys = saved.orEmpty().lines().filter { it.isNotBlank() }
    }

    fun opened(context: android.content.Context, key: String) {
        keys = push(keys, key)
        context.getSharedPreferences("settings", android.content.Context.MODE_PRIVATE).edit()
            .putString(KEY, keys.joinToString("\n")).apply()
    }

    fun push(keys: List<String>, key: String): List<String> = (listOf(key) + (keys - key)).take(MOST)
}

/** The app's mark: its launcher icon, in a circle. */
@Composable
fun UbuntuLogo(size: androidx.compose.ui.unit.Dp) {
    Box(Modifier.size(size).clip(CircleShape), contentAlignment = Alignment.Center) {
        // The launcher shows the middle 72dp of the icon's 108dp.
        for (layer in listOf(R.drawable.ic_launcher_background, R.drawable.ic_launcher_foreground)) {
            Image(painterResource(layer), contentDescription = null, Modifier.requiredSize(size * 1.5f))
        }
    }
}

@Composable
fun PillButton(label: String, onClick: () -> Unit) {
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(20.dp))
            .background(Color.White.copy(alpha = 0.18f))
            .clickable { onClick() }
            .padding(horizontal = 16.dp, vertical = 8.dp),
    ) {
        Text(label, color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.Medium)
    }
}

/** Simple clock shown in the top bar. */
@Composable
fun rememberClock(): String {
    var text by remember { mutableStateOf("") }
    androidx.compose.runtime.LaunchedEffect(Unit) {
        val format = java.text.DateFormat.getTimeInstance(java.text.DateFormat.SHORT)
        while (true) {
            text = format.format(java.util.Date())
            kotlinx.coroutines.delay(10_000)
        }
    }
    return text
}

/** Today, for the home screen: "Wednesday 23 December", the way the phone's language writes it. */
@Composable
private fun rememberDay(): String {
    var text by remember { mutableStateOf("") }
    androidx.compose.runtime.LaunchedEffect(Unit) {
        val locale = java.util.Locale.getDefault()
        val format = java.text.SimpleDateFormat(android.text.format.DateFormat.getBestDateTimePattern(locale, "EEEEdMMMM"), locale)
        while (true) {
            text = format.format(java.util.Date())
            kotlinx.coroutines.delay(30_000)
        }
    }
    return text
}
