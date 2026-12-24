package com.trooplabs.trenchcoat.ui

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.material.icons.filled.Block
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Brush
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Code
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.Draw
import androidx.compose.material.icons.filled.Email
import androidx.compose.material.icons.filled.Forum
import androidx.compose.material.icons.filled.Send
import androidx.compose.material.icons.filled.Videocam
import androidx.compose.material.icons.filled.ViewInAr
import androidx.compose.material.icons.filled.Inventory2
import androidx.compose.material.icons.filled.Key
import androidx.compose.material.icons.filled.Movie
import androidx.compose.material.icons.filled.PictureAsPdf
import androidx.compose.material.icons.filled.Public
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Slideshow
import androidx.compose.material.icons.filled.TableChart
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.foundation.border
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.trooplabs.trenchcoat.ui.theme.UbuntuPalette
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** An application the store offers. */
data class StoreApp(
    /** The apt package that marks it as installed. */
    val pkg: String,
    val name: String,
    val summary: String,
    /** How to start it on the desktop; empty for search results. */
    val command: List<String> = emptyList(),
    /** Everything to install (defaults to [pkg]). */
    val packages: List<String> = listOf(pkg),
    /** A script that installs it instead of apt-install.sh (Firefox). */
    val installer: String? = null,
    val icon: ImageVector? = null,
    val accent: Long = 0xFFE95420,
    /** From Flathub: [pkg] is the app id. */
    val flatpak: Boolean = false,
    /** Its icon on Flathub's website. */
    val iconUrl: String? = null,
    val developer: String = "",
    /** False when it is built only for other processors (Steam is PC-only). */
    val available: Boolean = true,
)

/** A Flathub app for the store, from Flathub's website. */
internal fun FlathubHit.toStoreApp() = StoreApp(
    pkg = id, name = name, summary = summary, command = listOf("/usr/bin/flatpak", "run", id),
    installer = flatpakInstaller(id),
    icon = Icons.Default.Inventory2, accent = 0xFF4A86CF, flatpak = true,
    iconUrl = icon, developer = developer, available = runsOn(FlathubApi.deviceArch),
)

/** Why an app is not offered on this phone, in words. */
internal fun notForThisPhone(app: StoreApp, droidDeckInstalled: Boolean = false): String {
    val pc = "This ${app.name} is built only for PC processors (Intel and AMD), so it cannot run on a phone's ARM processor."
    return if (app.pkg in DroidDeck.steamIds) {
        "$pc DroidDeck, a free open-source app, runs Valve's ARM version of Steam and your PC games on Snapdragon phones, " +
            "with Proton and the phone's graphics chip. " +
            if (droidDeckInstalled) "Tap Play to open it." else "Tap Get DroidDeck to download it from its GitHub page, then install it."
    } else {
        "$pc Search for another app that does the same thing."
    }
}

private val VALID_FLATPAK_ID = Regex("^[A-Za-z0-9_.-]+$")
private val VALID_DEB_PKG = Regex("^[a-z0-9][a-z0-9+.-]+$")

internal fun isValidFlatpakId(id: String): Boolean = VALID_FLATPAK_ID.matches(id)
internal fun isValidDebianPackage(pkg: String): Boolean = VALID_DEB_PKG.matches(pkg)

/**
 * Turns Flathub on if it is not yet (linx-flatpak.sh), then installs.
 * Flatpak only prints how far the download is when it writes to a
 * terminal, so it gets one (`script`).
 */
internal fun flatpakInstaller(id: String): String {
    require(isValidFlatpakId(id)) { "Invalid Flathub id: $id" }
    return "/usr/local/lib/linx/linx-flatpak.sh >/dev/null && " +
        "FLATPAK_APP_ID=${shellQuote(id)} COLUMNS=100 script -qfec 'flatpak install -y flathub -- \"\$FLATPAK_APP_ID\"' /dev/null"
}

private fun flathubApp(id: String, name: String, summary: String, icon: ImageVector, accent: Long) = StoreApp(
    pkg = id, name = name, summary = summary, command = listOf("/usr/bin/flatpak", "run", id),
    installer = flatpakInstaller(id), icon = icon, accent = accent, flatpak = true,
)

/**
 * Flathub's front page: well-known apps built for both 64-bit ARM and
 * x86. Flatpak's sandbox needs kernel features proot does not have, so
 * they run through linx-bwrap, which gives them the same file system
 * without the sandbox.
 */
object FlathubCatalog {
    /** The collections' suggested Flathub apps that run on this phone. */
    val featured: List<StoreApp>
        get() = Collections.all.filter { it.pick && it.ubuntu == null && it.runsHere }.map { it.toStoreApp() }
}

/** App id prefixes of the big desktop projects, shown first in a search. */
private val WELL_KNOWN = listOf(
    "org.gnome.", "org.kde.", "org.mozilla.", "org.libreoffice.", "org.gimp.", "org.inkscape.",
    "org.videolan.", "org.blender.", "com.obsproject.", "org.freedesktop.",
)

private enum class StoreSource(val label: String) { FLATHUB("Flathub"), UBUNTU("Ubuntu"), INSTALLED("Installed"), UPDATES("Updates") }

/** An app that can be uninstalled (linx-apps.py --installed). */
internal data class InstalledApp(
    val flatpak: Boolean,
    /** The package, or the Flathub app id. */
    val owner: String,
    val name: String,
    val iconPath: String?,
) {
    companion object {
        fun parse(output: String): List<InstalledApp> = output.lines().mapNotNull { line ->
            val p = line.trim().split("|")
            if (p.size < 5 || p[0] !in setOf("deb", "flatpak") || p[1].isBlank()) null
            else InstalledApp(p[0] == "flatpak", p[1], p[3], p[4].ifBlank { null })
        }
    }
}

/** The command that uninstalls [app] in the container; its last lines say how it went. */
internal fun uninstallCommand(flatpak: Boolean, owner: String): String =
    if (flatpak) {
        // Then the runtimes nothing uses any more, which are most of the space.
        "flatpak uninstall -y --noninteractive ${shellQuote(owner)} 2>&1 | grep -v 'No permissions' | tail -n 3; " +
            "flatpak uninstall -y --noninteractive --unused >/dev/null 2>&1; " +
            "flatpak info ${shellQuote(owner)} >/dev/null 2>&1 && echo UNINSTALL_FAILED || echo UNINSTALL_DONE"
    } else {
        "/usr/local/lib/linx/apt-install.sh --remove ${shellQuote(owner)} 2>&1 | tail -n 3"
    }

/**
 * The store's front page: well-known desktop applications that run in the
 * container. They are ordinary Ubuntu packages (Firefox comes from Mozilla's
 * own repository, because Ubuntu's is a snap), so they install with apt.
 */
object StoreCatalog {
    val featured = listOf(
        StoreApp(
            pkg = "firefox", name = "Firefox", summary = "The web browser",
            command = listOf("firefox"), installer = "/usr/local/lib/linx/install-firefox.sh",
            icon = Icons.Default.Public, accent = 0xFFE66000,
        ),
        StoreApp(
            pkg = "libreoffice-writer", name = "LibreOffice Writer", summary = "Documents",
            command = listOf("libreoffice", "--writer"),
            packages = listOf("libreoffice-writer", "libreoffice-gtk3"),
            icon = Icons.Default.Description, accent = 0xFF2A6CB5,
        ),
        StoreApp(
            pkg = "libreoffice-calc", name = "LibreOffice Calc", summary = "Spreadsheets",
            command = listOf("libreoffice", "--calc"),
            packages = listOf("libreoffice-calc", "libreoffice-gtk3"),
            icon = Icons.Default.TableChart, accent = 0xFF26A269,
        ),
        StoreApp(
            pkg = "libreoffice-impress", name = "LibreOffice Impress", summary = "Presentations",
            command = listOf("libreoffice", "--impress"),
            packages = listOf("libreoffice-impress", "libreoffice-gtk3"),
            icon = Icons.Default.Slideshow, accent = 0xFFC64600,
        ),
        StoreApp(
            pkg = "gimp", name = "GIMP", summary = "Photo editing",
            command = listOf("gimp"), icon = Icons.Default.Brush, accent = 0xFF5E5C64,
        ),
        StoreApp(
            pkg = "inkscape", name = "Inkscape", summary = "Vector drawing",
            command = listOf("inkscape"), icon = Icons.Default.Draw, accent = 0xFF3D3846,
        ),
        StoreApp(
            pkg = "vlc", name = "VLC", summary = "Video player",
            command = listOf("vlc"), icon = Icons.Default.Movie, accent = 0xFFE5A50A,
        ),
        StoreApp(
            pkg = "geany", name = "Geany", summary = "Code editor",
            command = listOf("geany"), icon = Icons.Default.Code, accent = 0xFF1C71D8,
        ),
        StoreApp(
            pkg = "evince", name = "Document Viewer", summary = "PDF and documents",
            command = listOf("evince"), icon = Icons.Default.PictureAsPdf, accent = 0xFFC01C28,
        ),
        StoreApp(
            pkg = "keepassxc", name = "KeePassXC", summary = "Password manager",
            command = listOf("keepassxc"), icon = Icons.Default.Key, accent = 0xFF33D17A,
        ),
    )
}

/**
 * "Ubuntu Software": install desktop applications into the container.
 *
 * All the work happens inside Ubuntu (`apt-install.sh`); this screen is a
 * native front end with a featured page and a search of the archive.
 */
@Composable
fun StoreScreen(
    /** Runs a command inside the container and returns its output. */
    runGuest: suspend (command: String, timeoutSeconds: Long) -> String,
    /** Starts an installed application on the desktop. */
    openApp: (List<String>) -> Unit,
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
    /** The container's /tmp, where an install says how far it is. */
    tmpDir: java.io.File? = null,
    /** Open on the Updates tab (from the updates notification). */
    showUpdates: Boolean = false,
    /** How many updates are left, after a check or an update. */
    onUpdateCount: (Int) -> Unit = {},
    /** Start with this search (from the launcher's search). */
    initialQuery: String = "",
    /** What setup was told it is for: those collections come first. */
    interests: Set<Interest> = emptySet(),
    /** The container's root, for the installed apps' icons. */
    iconRoot: java.io.File? = null,
) {
    var source by remember { mutableStateOf(if (showUpdates) StoreSource.UPDATES else StoreSource.FLATHUB) }
    LaunchedEffect(showUpdates) {
        if (showUpdates) source = StoreSource.UPDATES
    }
    // Flathub's front page: popular apps, or one category's.
    var category by remember { mutableStateOf<String?>(null) }
    // One of the front page's collections, opened with "See all".
    var collection by remember { mutableStateOf<Interest?>(null) }
    val curated = remember { Collections.all.map { it.toStoreApp() } }
    var flathubList by remember { mutableStateOf<List<StoreApp>>(emptyList()) }
    var flathubLoading by remember { mutableStateOf(false) }
    var flathubOffline by remember { mutableStateOf(false) }
    var details by remember { mutableStateOf<StoreApp?>(null) }
    var progress by remember { mutableStateOf<Int?>(null) }
    var query by remember { mutableStateOf(initialQuery) }
    LaunchedEffect(initialQuery) {
        if (initialQuery.isNotBlank()) query = initialQuery
    }
    var results by remember { mutableStateOf<List<StoreApp>>(emptyList()) }
    var searching by remember { mutableStateOf(false) }
    // Package name (or Flathub app id) -> installed, for everything on screen.
    val installed = remember { mutableStateMapOf<String, Boolean>() }
    var installing by remember { mutableStateOf<String?>(null) }
    var message by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()
    // Uninstalling: the app asked about, and the Installed tab's list.
    var confirmRemove by remember { mutableStateOf<InstalledApp?>(null) }
    var installedApps by remember { mutableStateOf<List<InstalledApp>?>(null) }
    var listVersion by remember { mutableStateOf(0) }

    fun uninstall(app: InstalledApp) {
        scope.launch {
            installing = app.owner
            progress = null
            message = "Uninstalling ${app.name}…"
            val out = runGuest(uninstallCommand(app.flatpak, app.owner), 900)
            val done = out.contains("APT_DONE") || out.contains("UNINSTALL_DONE")
            message = if (done) {
                "${app.name} is uninstalled. Its settings in your home folder are kept, in case it comes back."
            } else {
                "${app.name} could not be uninstalled: " +
                    (out.trim().lines().lastOrNull { it.isNotBlank() && !it.startsWith("APT_FAILED") && !it.startsWith("UNINSTALL") }?.take(200)
                        ?: "no output")
            }
            installed[app.owner] = !done
            installing = null
            listVersion++
        }
    }

    suspend fun refreshStatus(apps: List<StoreApp>) {
        if (apps.isEmpty()) return
        val (flatpaks, debs) = apps.partition { it.flatpak }
        val validDebs = debs.filter { isValidDebianPackage(it.pkg) }
        if (validDebs.isNotEmpty()) {
            val out = runGuest(
                "/usr/local/lib/linx/apt-install.sh --status " + validDebs.joinToString(" ") { shellQuote(it.pkg) },
                60,
            )
            out.lines().forEach { line ->
                val parts = line.trim().split(" ")
                if (parts.size == 2) installed[parts[0]] = parts[1] == "installed"
            }
        }
        if (flatpaks.isNotEmpty()) {
            val ids = runGuest("/usr/local/lib/linx/flatpak-list.sh", 60).lines()
                .map { it.substringBefore('|').trim() }.toSet()
            flatpaks.forEach { installed[it.pkg] = it.pkg in ids }
        }
    }

    LaunchedEffect(source, category) {
        if (source != StoreSource.FLATHUB) {
            refreshStatus(StoreCatalog.featured)
            return@LaunchedEffect
        }
        flathubLoading = true
        flathubList = try {
            val cat = category
            (if (cat == null) FlathubApi.collection("popular") else FlathubApi.category(cat))
                .map { it.toStoreApp() }
                .also { flathubOffline = false }
        } catch (e: Exception) {
            // No internet, or Flathub's website is down: the apps this
            // build knows are still there.
            flathubOffline = true
            FlathubCatalog.featured
        }
        flathubLoading = false
        refreshStatus(flathubList + if (category == null) curated else emptyList())
    }

    // Searching runs apt or Flatpak inside the container, which takes a
    // moment, so it waits for the typing to pause.
    LaunchedEffect(query, source) {
        if (query.isBlank()) {
            results = emptyList()
            return@LaunchedEffect
        }
        delay(500)
        searching = true
        val online = if (source == StoreSource.FLATHUB) {
            try {
                FlathubApi.search(query.trim()).map { it.toStoreApp() }
            } catch (e: Exception) {
                null
            }
        } else null
        results = if (online != null) {
            online
        } else if (source == StoreSource.FLATHUB) {
            // Offline: the catalogue Flatpak itself has, filtered here
            // (Flatpak's own search needs an appstream download).
            val words = query.trim().lowercase().split(Regex("\\s+"))
            runGuest("/usr/local/lib/linx/flatpak-search.sh flathub", 300).lines().mapNotNull { line ->
                val p = line.split("|").map { it.trim() }
                if (p.size < 3 || !isValidFlatpakId(p[0])) return@mapNotNull null
                val text = line.lowercase()
                if (words.any { it !in text }) null
                else {
                    val version = p[1].takeIf { it != "-" && it.isNotBlank() }?.let { " · $it" } ?: ""
                    flathubApp(p[0], p[2], p[0] + version, Icons.Default.Inventory2, 0xFF4A86CF)
                }
            }
                // Well-known projects first, then names that match best.
                .sortedBy { app ->
                    val id = app.pkg.lowercase()
                    val name = app.name.lowercase()
                    var score = 0
                    if (WELL_KNOWN.none { id.startsWith(it) }) score += 4
                    if (!name.startsWith(words.first())) score += 2
                    if (name.length > 24) score += 1
                    score
                }
                .take(40)
        } else {
            runGuest("/usr/local/lib/linx/apt-install.sh --search ${shellQuote(query.trim())}", 300).lines().mapNotNull { line ->
                val p = line.split("|", limit = 2)
                val pkg = p.getOrNull(0)?.trim().orEmpty()
                if (p.size < 2 || !isValidDebianPackage(pkg)) null
                else StoreApp(pkg = pkg, name = pkg, summary = p[1].trim(), command = listOf(pkg))
            }
        }
        refreshStatus(results)
        searching = false
    }

    fun install(app: StoreApp) {
        if (!app.available) {
            details = app
            return
        }
        scope.launch {
            installing = app.pkg
            progress = null
            message = if (app.flatpak) {
                "Installing ${app.name} from Flathub… the first app also brings its runtime, a few hundred MB."
            } else {
                "Installing ${app.name}… the first install also downloads Ubuntu's package lists."
            }
            val cmd = app.installer ?: run {
                val safePkgs = app.packages.filter { isValidDebianPackage(it) }
                if (safePkgs.isEmpty()) {
                    message = "${app.name} could not be installed: invalid package name."
                    installing = null
                    return@launch
                }
                "/usr/local/lib/linx/apt-install.sh " + safePkgs.joinToString(" ") { shellQuote(it) }
            }
            // Flatpak prints "42%" as it downloads; keep the latest where the
            // app can read it.
            val progressFile = tmpDir?.let { java.io.File(it, "linx-store-progress") }
            kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { progressFile?.delete() }
            val watch = if (app.flatpak && progressFile != null) scope.launch(kotlinx.coroutines.Dispatchers.IO) {
                while (true) {
                    delay(700)
                    val last = try {
                        progressFile.readLines().lastOrNull { it.isNotBlank() }
                    } catch (_: Exception) {
                        null
                    }
                    last?.trim()?.removeSuffix("%")?.toIntOrNull()?.let { pct ->
                        kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Main) {
                            progress = pct.coerceIn(0, 100)
                        }
                    }
                }
            } else null
            val out = if (app.flatpak) {
                runGuest(
                    "{ $cmd; } 2>&1 | tee /tmp/linx-store.log | tr '\\r' '\\n' " +
                        "| grep --line-buffered -o '[0-9]\\+%' >/tmp/linx-store-progress; " +
                        "tr '\\r' '\\n' </tmp/linx-store.log | sed 's/\\x1b\\[[0-9;?]*[a-zA-Z]//g' | grep -v '^\\s*$' | tail -n 3",
                    1800,
                )
            } else {
                runGuest("$cmd 2>&1 | tail -n 3", 1800)
            }
            watch?.cancel()
            progress = null
            refreshStatus(listOf(app))
            message = if (installed[app.pkg] == true) {
                "${app.name} is installed. It is in the Applications menu on the desktop."
            } else {
                "${app.name} could not be installed: " +
                    (out.trim().lines().lastOrNull { it.isNotBlank() }?.take(200) ?: "no output")
            }
            installing = null
        }
    }

    TrenchcoatScreen(
        title = "Software",
        subtitle = if (details != null) "From Flathub" else when (source) {
            StoreSource.FLATHUB -> "Linux apps from Flathub"
            StoreSource.UBUNTU -> "Desktop apps from Ubuntu"
            StoreSource.INSTALLED -> "Apps you added, to open or uninstall"
            StoreSource.UPDATES -> "Ubuntu and Flathub, kept up to date"
        },
        onBack = {
            when {
                details != null -> details = null
                collection != null -> collection = null
                else -> onClose()
            }
        },
        modifier = modifier,
    ) {
        if (source != StoreSource.UPDATES && source != StoreSource.INSTALLED && details == null) SearchBar(
            query = query,
            onQueryChange = { query = it },
            hint = if (source == StoreSource.FLATHUB) "Search Flathub" else "Search Ubuntu packages",
            modifier = Modifier
                .widthIn(max = Ui.maxWidth)
                .fillMaxWidth()
                .padding(horizontal = Ui.gutter)
                .padding(top = 2.dp)
                .align(Alignment.CenterHorizontally),
        )
        if (details == null) Segmented(
            StoreSource.entries,
            source,
            { it.label },
            { source = it },
            Modifier
                .widthIn(max = Ui.maxWidth)
                .padding(start = Ui.gutter, end = Ui.gutter, top = 10.dp, bottom = 10.dp)
                .align(Alignment.CenterHorizontally),
        )

        val pct = progress
        if (installing != null && pct != null) {
            LinearProgressIndicator(
                progress = { pct / 100f },
                modifier = Modifier.fillMaxWidth(),
                color = UbuntuPalette.UbuntuOrange,
                trackColor = Ui.cardRaised,
            )
        } else if (searching || installing != null || flathubLoading) {
            LinearProgressIndicator(
                modifier = Modifier.fillMaxWidth(),
                color = UbuntuPalette.UbuntuOrange,
                trackColor = Ui.cardRaised,
            )
        }

        message?.let { msg ->
            Row(
                Modifier
                    .widthIn(max = 720.dp)
                    .fillMaxWidth()
                    .padding(start = 16.dp, end = 16.dp, top = 12.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(Ui.cardRaised)
                    .padding(start = 14.dp, top = 6.dp, bottom = 6.dp, end = 4.dp)
                    .align(Alignment.CenterHorizontally),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    msg,
                    fontSize = 13.sp,
                    color = Ui.ink,
                    modifier = Modifier.weight(1f),
                    maxLines = 4,
                    overflow = TextOverflow.Ellipsis,
                )
                IconButton(onClick = { message = null }) {
                    Icon(Icons.Default.Close, contentDescription = "Dismiss", tint = Ui.inkSoft)
                }
            }
        }

        confirmRemove?.let { app ->
            androidx.compose.material3.AlertDialog(
                onDismissRequest = { confirmRemove = null },
                title = { Text("Uninstall ${app.name}?") },
                text = {
                    Text(
                        if (app.flatpak) "It is removed from Linux, with the Flathub runtimes nothing else uses. Its settings in your home folder stay."
                        else "It is removed from Linux, with what only it needed. Its settings in your home folder stay.",
                    )
                },
                confirmButton = {
                    androidx.compose.material3.TextButton({ confirmRemove = null; uninstall(app) }) { Text("Uninstall") }
                },
                dismissButton = { androidx.compose.material3.TextButton({ confirmRemove = null }) { Text("Cancel") } },
            )
        }

        if (source == StoreSource.INSTALLED && details == null) {
            LaunchedEffect(listVersion) {
                installedApps = InstalledApp.parse(runGuest("python3 /usr/local/lib/linx/linx-apps.py --installed", 120))
            }
            InstalledPane(
                apps = installedApps,
                busy = installing,
                iconRoot = iconRoot,
                onOpen = { app ->
                    openApp(
                        if (app.flatpak) listOf("/usr/bin/flatpak", "run", app.owner)
                        else listOf("/usr/bin/python3", "/usr/local/lib/linx/linx-apps.py", "--run", app.owner),
                    )
                },
                onUninstall = { confirmRemove = it },
                modifier = Modifier
                    .widthIn(max = 720.dp)
                    .align(Alignment.CenterHorizontally),
            )
            return@TrenchcoatScreen
        }

        if (source == StoreSource.UPDATES) {
            UpdatesPane(
                runGuest = runGuest,
                tmpDir = tmpDir,
                onUpdateCount = onUpdateCount,
                modifier = Modifier
                    .widthIn(max = 720.dp)
                    .align(Alignment.CenterHorizontally),
            )
            return@TrenchcoatScreen
        }

        details?.let { app ->
            StoreDetails(
                app = app,
                installed = installed[app.pkg],
                busy = installing == app.pkg,
                progress = if (installing == app.pkg) progress else null,
                enabled = installing == null,
                onInstall = { install(app) },
                onOpen = { openApp(app.command) },
                onUninstall = { confirmRemove = InstalledApp(app.flatpak, app.pkg, app.name, null) },
                modifier = Modifier
                    .widthIn(max = 720.dp)
                    .align(Alignment.CenterHorizontally),
            )
            return@TrenchcoatScreen
        }

        val open = collection
        val showing = when {
            query.isNotBlank() -> results
            source == StoreSource.FLATHUB && open != null -> Collections.of(open).map { it.toStoreApp() }
            source == StoreSource.FLATHUB -> flathubList
            else -> StoreCatalog.featured
        }
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .widthIn(max = 720.dp)
                .align(Alignment.CenterHorizontally),
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            if (source == StoreSource.FLATHUB && query.isBlank()) {
                item {
                    CategoryChips(selected = if (open != null) "" else category, onSelect = { category = it; collection = null })
                }
            }
            if (source == StoreSource.FLATHUB && query.isBlank() && category == null && open == null) {
                item {
                    StoreHome(
                        interests = interests,
                        installed = installed,
                        busy = installing,
                        onInstall = { install(it) },
                        onOpen = { openApp(it.command) },
                        onDetails = { if (it.flatpak) details = it },
                        onSeeAll = { collection = it },
                    )
                }
            }
            if (open?.note != null && query.isBlank()) {
                item {
                    Text(
                        open.note!!,
                        fontSize = 13.sp,
                        color = Ui.inkSoft,
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .background(Ui.cardRaised)
                            .padding(12.dp),
                    )
                }
            }
            item {
                Text(
                    when {
                        query.isBlank() && source == StoreSource.FLATHUB && flathubOffline ->
                            "Flathub's website cannot be reached, so these are the apps this version knows."
                        query.isBlank() && source == StoreSource.FLATHUB && open != null -> open.label
                        query.isBlank() && source == StoreSource.FLATHUB ->
                            FlathubApi.categories.firstOrNull { it.first == category }?.second ?: "Popular on Flathub"
                        query.isBlank() -> "Featured"
                        searching -> "Searching…"
                        results.isEmpty() -> "Nothing matches “$query”."
                        source == StoreSource.FLATHUB -> "Apps"
                        else -> "Packages"
                    },
                    fontSize = 14.sp,
                    fontWeight = FontWeight.Medium,
                    color = Ui.inkSoft,
                    modifier = Modifier.padding(start = 4.dp, bottom = 4.dp),
                )
            }
            items(showing, key = { "list:" + it.pkg }) { app ->
                StoreRow(
                    app = app,
                    installed = installed[app.pkg],
                    busy = installing == app.pkg,
                    enabled = installing == null,
                    onInstall = { install(app) },
                    onOpen = { openApp(app.command) },
                    onDetails = if (app.flatpak) ({ details = app }) else null,
                )
            }
        }
    }
}

/** Software's Updates tab: what is waiting, and one button for all of it. */
@Composable
private fun UpdatesPane(
    runGuest: suspend (command: String, timeoutSeconds: Long) -> String,
    tmpDir: java.io.File?,
    onUpdateCount: (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    var items by remember { mutableStateOf<List<com.trooplabs.trenchcoat.linux.UpdateItem>?>(null) }
    var working by remember { mutableStateOf(false) }
    var progress by remember { mutableStateOf<Int?>(null) }
    var note by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()

    suspend fun check() {
        items = null
        val found = com.trooplabs.trenchcoat.linux.Updates.parse(runGuest(com.trooplabs.trenchcoat.linux.Updates.CHECK, 600))
        items = found
        onUpdateCount(found.size)
    }
    LaunchedEffect(Unit) { check() }

    fun updateAll() {
        scope.launch {
            working = true
            note = null
            val file = tmpDir?.let { java.io.File(it, "linx-updates-progress") }
            kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { file?.delete() }
            val watch = if (file != null) scope.launch(kotlinx.coroutines.Dispatchers.IO) {
                while (true) {
                    delay(700)
                    val last = try {
                        file.readLines().lastOrNull { it.isNotBlank() }
                    } catch (_: Exception) {
                        null
                    }
                    com.trooplabs.trenchcoat.linux.Updates.progress(last)?.let { pct ->
                        kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Main) {
                            progress = pct
                        }
                    }
                }
            } else null
            val out = runGuest(
                "LINX_APT_STATUS=/tmp/linx-updates-progress /usr/local/lib/linx/linx-updates.sh --apply 2>&1 | tail -n 3",
                3600,
            )
            watch?.cancel()
            progress = null
            note = if ("UPDATES_DONE" in out) {
                "Everything is updated. Apps that were open use the new version once they are restarted."
            } else {
                "Not everything updated: " + (out.lines().lastOrNull { it.isNotBlank() }?.removePrefix("UPDATES_FAILED ")?.take(200) ?: "no output")
            }
            check()
            working = false
        }
    }

    Column(modifier.fillMaxSize().padding(16.dp)) {
        val list = items
        val pct = progress
        if (working) {
            LinearProgressIndicator(
                progress = { (pct ?: 0) / 100f },
                modifier = Modifier.fillMaxWidth(),
                color = UbuntuPalette.UbuntuOrange,
                trackColor = Ui.cardRaised,
            )
            Spacer(Modifier.height(8.dp))
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                when {
                    working -> if (pct != null) "Updating… $pct%" else "Updating…"
                    list == null -> "Looking for updates…"
                    list.isEmpty() -> "Everything is up to date."
                    list.size == 1 -> "1 update"
                    else -> "${list.size} updates"
                },
                fontSize = 16.sp,
                fontWeight = FontWeight.Medium,
                color = Ui.ink,
                modifier = Modifier.weight(1f),
            )
            if (list != null && list.isNotEmpty() && !working) {
                Box(
                    Modifier
                        .clip(RoundedCornerShape(20.dp))
                        .background(UbuntuPalette.UbuntuOrange)
                        .clickable { updateAll() }
                        .padding(horizontal = 18.dp, vertical = 9.dp),
                ) {
                    Text("Update all", color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.Medium)
                }
            } else if (list == null || working) {
                CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp, color = UbuntuPalette.UbuntuOrange)
            }
        }
        note?.let {
            Spacer(Modifier.height(10.dp))
            Text(it, fontSize = 13.sp, color = Ui.inkSoft)
        }
        Spacer(Modifier.height(12.dp))
        LazyColumn(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            items(list.orEmpty(), key = { (if (it.flatpak) "f:" else "d:") + it.id }) { item ->
                Row(
                    Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(Ui.card)
                        .padding(horizontal = 14.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(Modifier.weight(1f)) {
                        Text(item.id, fontSize = 14.sp, color = Ui.ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        if (item.version.isNotBlank()) {
                            Text(item.version, fontSize = 12.sp, color = Ui.inkSoft, maxLines = 1)
                        }
                    }
                    Text(
                        if (item.flatpak) "Flathub" else "Ubuntu",
                        fontSize = 12.sp,
                        color = Ui.inkSoft,
                    )
                }
            }
        }
    }
}

@Composable
private fun CategoryChips(selected: String?, onSelect: (String?) -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState())
            .padding(bottom = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        (listOf<Pair<String?, String>>(null to "Popular") + FlathubApi.categories).forEach { (id, label) ->
            Chip(label, id == selected) { onSelect(id) }
        }
    }
}

/** An image from the web, or nothing until it has loaded. */
@Composable
private fun rememberWebImage(url: String?, maxWidth: Int = 256): ImageBitmap? {
    var image by remember(url) { mutableStateOf(url?.let { WebImages.cached(it) }) }
    LaunchedEffect(url) {
        if (url != null && image == null) image = WebImages.load(url, maxWidth)
    }
    return image
}

@Composable
private fun AppIcon(app: StoreApp, size: androidx.compose.ui.unit.Dp) {
    val image = rememberWebImage(app.iconUrl)
    if (image != null) {
        Image(
            bitmap = image,
            contentDescription = null,
            modifier = Modifier
                .size(size)
                .clip(RoundedCornerShape(size / 4)),
        )
    } else {
        Box(
            modifier = Modifier
                .size(size)
                .clip(RoundedCornerShape(size / 3.4f))
                .background(Color(app.accent)),
            contentAlignment = Alignment.Center,
        ) {
            Icon(app.icon ?: Icons.Default.Inventory2, contentDescription = null, tint = Color.White)
        }
    }
}

/** Install, Open, Installed, or why it is not for this phone. */
@Composable
private fun StoreButton(
    app: StoreApp,
    installed: Boolean?,
    busy: Boolean,
    enabled: Boolean,
    onInstall: () -> Unit,
    onOpen: () -> Unit,
) {
    val canOpen = installed == true && app.command.isNotEmpty()
    val blocked = !app.available && installed != true
    if (blocked && app.pkg in DroidDeck.steamIds) {
        val context = androidx.compose.ui.platform.LocalContext.current
        val has = DroidDeck.isInstalled(context)
        Box(
            modifier = Modifier
                .clip(RoundedCornerShape(20.dp))
                .background(UbuntuPalette.UbuntuOrange)
                .clickable { DroidDeck.open(context) }
                .padding(horizontal = 18.dp, vertical = 9.dp),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                if (has) "Play" else "Get DroidDeck",
                color = Color.White,
                fontSize = 13.sp,
                fontWeight = FontWeight.Medium,
            )
        }
        return
    }
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(20.dp))
            .background(
                when {
                    busy -> Ui.cardRaised
                    blocked -> Ui.cardRaised
                    canOpen -> Color.White.copy(alpha = 0.2f)
                    installed == true -> Ui.cardRaised
                    enabled -> UbuntuPalette.UbuntuOrange
                    else -> Ui.edge
                },
            )
            .clickable(enabled = !busy && (blocked || canOpen || (installed != true && enabled))) {
                if (canOpen) onOpen() else onInstall()
            }
            .padding(horizontal = 18.dp, vertical = 9.dp),
        contentAlignment = Alignment.Center,
    ) {
        when {
            busy -> CircularProgressIndicator(
                modifier = Modifier.size(16.dp),
                strokeWidth = 2.dp,
                color = UbuntuPalette.UbuntuOrange,
            )
            blocked -> Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Default.Block, contentDescription = null, tint = Ui.inkSoft, modifier = Modifier.size(14.dp))
                Spacer(Modifier.width(6.dp))
                Text("PC only", color = Ui.inkSoft, fontSize = 13.sp)
            }
            canOpen -> Text("Open", color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.Medium)
            installed == true -> Text("Installed", color = Ui.ink, fontSize = 13.sp)
            else -> Text("Install", color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.Medium)
        }
    }
}

/** One app's page: what it is, what it looks like, and Install. */
@Composable
private fun StoreDetails(
    app: StoreApp,
    installed: Boolean?,
    busy: Boolean,
    progress: Int?,
    enabled: Boolean,
    onInstall: () -> Unit,
    onOpen: () -> Unit,
    onUninstall: () -> Unit = {},
    modifier: Modifier = Modifier,
) {
    var info by remember(app.pkg) { mutableStateOf<FlathubDetails?>(null) }
    var failed by remember(app.pkg) { mutableStateOf(false) }
    LaunchedEffect(app.pkg) {
        info = try {
            FlathubApi.details(app.pkg)
        } catch (_: Exception) {
            failed = true
            null
        }
    }
    Column(
        modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            AppIcon(app, 72.dp)
            Spacer(Modifier.width(16.dp))
            Column(Modifier.weight(1f)) {
                Text(app.name, fontSize = 22.sp, fontWeight = FontWeight.Medium, color = Ui.ink)
                if (app.developer.isNotBlank()) {
                    Text(app.developer, fontSize = 13.sp, color = Ui.inkSoft)
                }
                Spacer(Modifier.height(10.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    StoreButton(app, installed, busy, enabled, onInstall, onOpen)
                    if (installed == true && !busy) UninstallButton(enabled, onUninstall)
                }
            }
        }
        if (busy) {
            Spacer(Modifier.height(12.dp))
            Text(
                if (progress != null) "Downloading… $progress%" else "Installing…",
                fontSize = 13.sp,
                color = Ui.inkSoft,
            )
        }
        if (!app.available && installed != true) {
            Spacer(Modifier.height(16.dp))
            Text(
                notForThisPhone(app, DroidDeck.isInstalled(androidx.compose.ui.platform.LocalContext.current)),
                fontSize = 14.sp,
                color = Ui.ink,
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .background(Ui.cardRaised)
                    .padding(14.dp),
            )
        }
        Spacer(Modifier.height(16.dp))
        Text(app.summary, fontSize = 16.sp, fontWeight = FontWeight.Medium, color = Ui.ink)
        val shots = info?.screenshots.orEmpty()
        if (shots.isNotEmpty()) {
            Spacer(Modifier.height(14.dp))
            LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                items(shots) { url ->
                    val shot = rememberWebImage(url, maxWidth = 800)
                    Box(
                        Modifier
                            .height(200.dp)
                            .width(300.dp)
                            .clip(RoundedCornerShape(12.dp))
                            .background(Ui.cardRaised),
                    ) {
                        if (shot != null) {
                            Image(shot, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
                        }
                    }
                }
            }
        }
        Spacer(Modifier.height(14.dp))
        Text(
            info?.description ?: if (failed) "" else "Loading…",
            fontSize = 14.sp,
            lineHeight = 20.sp,
            color = Ui.ink,
        )
        info?.license?.takeIf { it.isNotBlank() && !it.startsWith("LicenseRef") }?.let {
            Spacer(Modifier.height(12.dp))
            Text("Licence: $it", fontSize = 12.sp, color = Ui.inkSoft)
        }
        Spacer(Modifier.height(4.dp))
        Text("From Flathub · ${app.pkg}", fontSize = 12.sp, color = Ui.inkSoft)
    }
}

private fun shellQuote(s: String): String = "'" + s.replace("'", "'\\''") + "'"

@Composable
private fun StoreRow(
    app: StoreApp,
    installed: Boolean?,
    busy: Boolean,
    enabled: Boolean,
    onInstall: () -> Unit,
    onOpen: () -> Unit,
    onDetails: (() -> Unit)? = null,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(Ui.card)
            .then(if (onDetails != null) Modifier.clickable(onClick = onDetails) else Modifier)
            .padding(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        AppIcon(app, 48.dp)
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Text(
                app.name,
                fontSize = 16.sp,
                fontWeight = FontWeight.Medium,
                color = if (app.available) Ui.ink else Ui.inkSoft,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                app.summary,
                fontSize = 12.sp,
                color = Ui.inkSoft,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Spacer(Modifier.width(8.dp))
        StoreButton(app, installed, busy, enabled, onInstall, onOpen)
    }
}

/** A Flathub application (still used by the launcher's installed-app list). */
data class FlatpakApp(
    val id: String,
    val name: String,
    val version: String = "",
)

/**
 * The store's front page, as in GNOME Software: one app in the spotlight,
 * then a row of apps for each collection (Gaming, Work and school, ...),
 * those setup was told about first.
 */
@Composable
private fun StoreHome(
    interests: Set<Interest>,
    installed: Map<String, Boolean>,
    busy: String?,
    onInstall: (StoreApp) -> Unit,
    onOpen: (StoreApp) -> Unit,
    onDetails: (StoreApp) -> Unit,
    onSeeAll: (Interest) -> Unit,
) {
    val order = remember(interests) { interests.sortedBy { it.ordinal } + Interest.entries.filter { it !in interests } }
    // The spotlight: a suggested app not installed yet, a different one each day.
    val spotlight = remember(interests, installed.size) {
        val pool = Collections.all.filter { it.pick && it.runsHere && it.ubuntu == null }
            .filter { interests.isEmpty() || it.interest in interests }
            .filter { installed[it.id] != true }
            .ifEmpty { Collections.all.filter { it.pick && it.runsHere && it.ubuntu == null } }
        val day = (System.currentTimeMillis() / 86_400_000L).toInt()
        pool.getOrNull(day % pool.size.coerceAtLeast(1))
    }
    Column(verticalArrangement = Arrangement.spacedBy(18.dp), modifier = Modifier.padding(bottom = 12.dp)) {
        spotlight?.let { pick ->
            val app = remember(pick) { pick.toStoreApp() }
            Spotlight(app, pick.interest, installed[app.pkg], busy == app.pkg, busy == null, { onInstall(app) }, { onOpen(app) }) {
                onDetails(app)
            }
        }
        order.forEach { interest ->
            val apps = remember(interest) { Collections.of(interest).map { it.toStoreApp() } }
            Column {
                Row(
                    Modifier.fillMaxWidth().padding(start = 4.dp, bottom = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(interest.icon, contentDescription = null, tint = Color(interest.color), modifier = Modifier.size(20.dp))
                    Spacer(Modifier.width(8.dp))
                    Column(Modifier.weight(1f)) {
                        Text(
                            interest.label + if (interest in interests) " · for you" else "",
                            fontSize = 16.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = Ui.ink,
                        )
                        Text(interest.detail, fontSize = 12.sp, color = Ui.inkSoft)
                    }
                    Text(
                        "See all",
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Medium,
                        color = UbuntuPalette.UbuntuOrange,
                        modifier = Modifier
                            .clip(RoundedCornerShape(12.dp))
                            .clickable { onSeeAll(interest) }
                            .padding(horizontal = 10.dp, vertical = 6.dp),
                    )
                }
                androidx.compose.foundation.lazy.LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    items(apps, key = { interest.id + ":" + it.pkg }) { app ->
                        AppCard(app, installed[app.pkg], busy == app.pkg, busy == null, { onInstall(app) }, { onOpen(app) }) {
                            onDetails(app)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun Spotlight(
    app: StoreApp,
    interest: Interest,
    installed: Boolean?,
    busy: Boolean,
    enabled: Boolean,
    onInstall: () -> Unit,
    onOpen: () -> Unit,
    onClick: () -> Unit,
) {
    Row(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(20.dp))
            .background(
                androidx.compose.ui.graphics.Brush.linearGradient(
                    listOf(Color(interest.color), Color(interest.color).copy(alpha = 0.55f), Ui.accent.copy(alpha = 0.35f)),
                ),
            )
            .clickable(onClick = onClick)
            .padding(18.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text("SPOTLIGHT · ${interest.label.uppercase()}", color = Color.White.copy(alpha = 0.75f), fontSize = 11.sp, letterSpacing = 1.sp)
            Spacer(Modifier.height(6.dp))
            Text(app.name, color = Color.White, fontSize = 24.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(app.summary, color = Color.White.copy(alpha = 0.85f), fontSize = 14.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Spacer(Modifier.height(12.dp))
            StoreButton(app, installed, busy, enabled, onInstall, onOpen)
        }
        Spacer(Modifier.width(12.dp))
        AppIcon(app, 84.dp)
    }
}

/** An app in a collection's row: icon, name, what it is, and its button. */
@Composable
private fun AppCard(
    app: StoreApp,
    installed: Boolean?,
    busy: Boolean,
    enabled: Boolean,
    onInstall: () -> Unit,
    onOpen: () -> Unit,
    onClick: () -> Unit,
) {
    Column(
        Modifier
            .width(148.dp)
            .clip(RoundedCornerShape(16.dp))
            .background(Ui.card)
            .clickable(onClick = onClick)
            .padding(12.dp),
    ) {
        AppIcon(app, 52.dp)
        Spacer(Modifier.height(10.dp))
        Text(app.name, fontSize = 14.sp, fontWeight = FontWeight.Medium, color = Ui.ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Text(
            app.summary,
            fontSize = 12.sp,
            color = Ui.inkSoft,
            maxLines = 2,
            minLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
        Spacer(Modifier.height(10.dp))
        StoreButton(app, installed, busy, enabled, onInstall, onOpen)
    }
}

/** Uninstall, quietly: a red outline rather than a filled button. */
@Composable
private fun UninstallButton(enabled: Boolean, onClick: () -> Unit) {
    val red = Color(0xFFF87171)
    Box(
        Modifier
            .clip(RoundedCornerShape(18.dp))
            .border(1.dp, red.copy(alpha = if (enabled) 0.7f else 0.25f), RoundedCornerShape(18.dp))
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 8.dp),
    ) {
        Text("Uninstall", color = if (enabled) red else red.copy(alpha = 0.4f), fontSize = 13.sp, fontWeight = FontWeight.Medium)
    }
}

/** Software's Installed tab: the apps added to Linux, each to open or uninstall. */
@Composable
private fun InstalledPane(
    apps: List<InstalledApp>?,
    busy: String?,
    iconRoot: java.io.File?,
    onOpen: (InstalledApp) -> Unit,
    onUninstall: (InstalledApp) -> Unit,
    modifier: Modifier = Modifier,
) {
    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        item {
            Text(
                when {
                    apps == null -> "Looking…"
                    apps.isEmpty() -> "Nothing added yet. Apps you install from Flathub or Ubuntu show up here."
                    else -> (if (apps.size == 1) "1 app" else "${apps.size} apps") + ". The desktop's own (Terminal, Files, settings) are not listed."
                },
                fontSize = 14.sp,
                fontWeight = FontWeight.Medium,
                color = Ui.inkSoft,
                modifier = Modifier.padding(start = 4.dp, bottom = 4.dp),
            )
        }
        items(apps.orEmpty(), key = { (if (it.flatpak) "f:" else "d:") + it.owner }) { app ->
            Row(
                Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(16.dp))
                    .background(Ui.card)
                    .clickable(enabled = busy == null) { onOpen(app) }
                    .padding(12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                val icon = rememberAppIcon(iconRoot, app.iconPath)
                Box(
                    Modifier.size(44.dp).clip(RoundedCornerShape(12.dp)).background(Ui.cardRaised),
                    contentAlignment = Alignment.Center,
                ) {
                    if (icon != null) {
                        androidx.compose.foundation.Image(icon, contentDescription = null, modifier = Modifier.size(36.dp))
                    } else {
                        Icon(Icons.Default.Inventory2, contentDescription = null, tint = Ui.inkSoft, modifier = Modifier.size(24.dp))
                    }
                }
                Spacer(Modifier.width(14.dp))
                Column(Modifier.weight(1f)) {
                    Text(app.name, fontSize = 16.sp, fontWeight = FontWeight.Medium, color = Ui.ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(
                        if (busy == app.owner) "Uninstalling…" else if (app.flatpak) "Flathub" else "Ubuntu",
                        fontSize = 12.sp,
                        color = Ui.inkSoft,
                    )
                }
                Spacer(Modifier.width(8.dp))
                UninstallButton(enabled = busy == null) { onUninstall(app) }
            }
        }
    }
}
