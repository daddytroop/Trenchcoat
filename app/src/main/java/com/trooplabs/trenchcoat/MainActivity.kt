package com.trooplabs.trenchcoat

import androidx.compose.material.icons.filled.PowerSettingsNew
import com.trooplabs.trenchcoat.display.QuickSettingsPanel
import android.os.Bundle
import android.view.WindowManager
import android.view.inputmethod.InputMethodManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Gamepad
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Opacity
import androidx.compose.material.icons.filled.Terminal
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.trooplabs.trenchcoat.display.DesktopSurface
import com.trooplabs.trenchcoat.display.DisplayActions
import com.trooplabs.trenchcoat.display.DisplayScreen
import com.trooplabs.trenchcoat.display.DisplaySession
import com.trooplabs.trenchcoat.display.PresentationOn
import com.trooplabs.trenchcoat.display.TrackpadScreen
import com.trooplabs.trenchcoat.display.androidKeyToX11
import com.trooplabs.trenchcoat.display.rememberExternalDisplay
import com.trooplabs.trenchcoat.gamepad.GamepadOverlay
import com.trooplabs.trenchcoat.linux.LinuxPaths
import com.trooplabs.trenchcoat.linux.LinuxRuntime
import com.trooplabs.trenchcoat.linux.Pty
import com.trooplabs.trenchcoat.linux.RootfsInstaller
import com.trooplabs.trenchcoat.ui.AnsiTerminal
import com.trooplabs.trenchcoat.ui.AppCatalog
import com.trooplabs.trenchcoat.ui.AppEntry
import com.trooplabs.trenchcoat.ui.DesktopSize
import com.trooplabs.trenchcoat.ui.DroidDeck
import com.trooplabs.trenchcoat.ui.SettingsScreen
import com.trooplabs.trenchcoat.ui.SetupScreen
import com.trooplabs.trenchcoat.ui.StoreScreen
import com.trooplabs.trenchcoat.ui.TerminalSurface
import com.trooplabs.trenchcoat.ui.UbuntuShell
import com.trooplabs.trenchcoat.ui.UbuntuViewModel
import com.trooplabs.trenchcoat.ui.rememberAppIcon
import com.trooplabs.trenchcoat.ui.shareInstallLog
import com.trooplabs.trenchcoat.ui.shareRunLog
import com.trooplabs.trenchcoat.ui.shareSetupLog
import com.trooplabs.trenchcoat.ui.theme.UbuntuPalette
import com.trooplabs.trenchcoat.ui.theme.UbuntuTheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class MainActivity : ComponentActivity() {

    /**
     * The display session that should receive key events, if one is open.
     * Set while the Linux display is in the foreground.
     */
    private var keyTarget: DisplaySession? = null

    /**
     * What the back button should do.
     *
     * The Linux desktop is the main screen, so the back button leaves it
     * for the app launcher rather than closing the app.
     */
    private var backAction: (() -> Boolean)? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        takeLaunch(intent)
        setContent {
            UbuntuTheme {
                UbuntuApp(
                    keyTarget = { keyTarget = it },
                    registerBack = { action -> backAction = action },
                )
            }
        }
    }

    /**
     * Route key events to the Linux display when it is open.
     *
     * Doing this at the Activity level catches hardware keyboards, Bluetooth
     * keyboards and the soft keyboard alike.
     */
    @android.annotation.SuppressLint("RestrictedApi")
    override fun dispatchKeyEvent(event: android.view.KeyEvent): Boolean {
        if (com.trooplabs.trenchcoat.display.PhoneExtras.locked) return true
        val session = keyTarget
        if (session != null && session.connected) {
            val down = event.action == android.view.KeyEvent.ACTION_DOWN
            // The release must name the key the press did, even if Shift
            // changed in between, or X keeps the key held down.
            val keysym = if (down) {
                keysymFor(event)?.also { pressedKeys[event.keyCode] = it }
            } else {
                pressedKeys.remove(event.keyCode) ?: keysymFor(event)
            }
            if (keysym != null) {
                session.key(keysym, down)
                return true
            }
        } else if (pressedKeys.isNotEmpty()) {
            pressedKeys.clear()
        }
        return super.dispatchKeyEvent(event)
    }

    /** The keysym each key currently held down was sent as. */
    private val pressedKeys = HashMap<Int, Int>()

    /**
     * The keysym for a key event.
     *
     * A printable key is sent as the character it types, with Shift and the
     * keyboard layout applied: Android may report Shift only in the event's
     * meta state (no Shift key event of its own), and X would then type the
     * unshifted character. Ctrl and Alt are left out, so Ctrl+C is still C.
     * Everything else (Enter, the arrows, F1...) has a fixed keysym.
     */
    private fun keysymFor(event: android.view.KeyEvent): Int? {
        val meta = event.metaState and
            (android.view.KeyEvent.META_CTRL_MASK or android.view.KeyEvent.META_ALT_MASK or
                android.view.KeyEvent.META_META_MASK).inv()
        val char = event.getUnicodeChar(meta)
        if (char > 0x20 && char and android.view.KeyCharacterMap.COMBINING_ACCENT == 0) {
            return if (char <= 0xFF) char else 0x01000000 or char
        }
        return androidKeyToX11(event.keyCode)
    }

    override fun onNewIntent(intent: android.content.Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        takeLaunch(intent)
    }

    /** A home-screen shortcut's app (see [pinShortcut]), to open on the desktop. */
    private fun takeLaunch(intent: android.content.Intent?) {
        if (com.trooplabs.trenchcoat.ui.HomeScreen.isHomeIntent(intent)) {
            pendingHome = true
            intent?.action = null
            return
        }
        if (intent?.action == com.trooplabs.trenchcoat.linux.AppUpdate.ACTION_SHOW) {
            pendingAppUpdate = true
            intent.action = null
            return
        }
        if (intent?.action == com.trooplabs.trenchcoat.linux.Updates.ACTION_SHOW) {
            pendingUpdates = true
            intent.action = null
            return
        }
        com.trooplabs.trenchcoat.ui.SharedIn.from(intent)?.let {
            pendingShare = it
            intent?.action = null
            return
        }
        if (intent?.action != ACTION_LAUNCH_APP) return
        val id = intent.getStringExtra(EXTRA_APP_ID) ?: return
        pendingLaunch = id to (intent.getStringExtra(EXTRA_APP_NAME) ?: id)
        intent.action = null
    }

    @Deprecated("the onBackPressedDispatcher is the modern way to do this")
    override fun onBackPressed() {
        if (com.trooplabs.trenchcoat.display.PhoneExtras.locked) return
        if (backAction?.invoke() == true) return
        @Suppress("DEPRECATION")
        super.onBackPressed()
    }
}

/** Which surface is currently on screen. */
private enum class Screen { DESKTOP, TERMINAL, STORE, GAMEPAD, DISPLAY, SETTINGS, ONBOARDING }

/**
 * Port the in-container X display exports its RFB stream on. Not 5901: the
 * app's old name, Mobuntu, uses that, and both may be open while a snapshot
 * moves from one to the other.
 */
private const val DISPLAY_PORT = 5921

/**
 * X display number used inside the container. Not 99, as Mobuntu: the X
 * server also listens on a name every app on the phone shares.
 */
private const val DISPLAY_NUM = 98

const val ACTION_LAUNCH_APP = "com.trooplabs.trenchcoat.LAUNCH_APP"
private const val EXTRA_APP_ID = "app_id"
private const val EXTRA_APP_NAME = "app_name"

/** A Linux app a home-screen shortcut asked for: (id, name), until it is started. */
private var pendingLaunch by mutableStateOf<Pair<String, String>?>(null)

/** Home was pressed with Trenchcoat as the home app: show the app grid. */
private var pendingHome by mutableStateOf(false)

/** The updates notification was tapped: open Software on its Updates tab. */
private var pendingUpdates by mutableStateOf(false)
private var pendingAppUpdate by mutableStateOf(false)

/** Files or a link shared to the app, to open in a Linux app. */
private var pendingShare by mutableStateOf<com.trooplabs.trenchcoat.ui.SharedIn?>(null)

/**
 * Ask the launcher to pin a shortcut that opens a Linux app (by its
 * linx-apps.py id) straight on the desktop, with the app's own icon.
 */
private suspend fun pinShortcut(context: android.content.Context, root: java.io.File, app: com.trooplabs.trenchcoat.ui.AppEntry): Boolean {
    if (!androidx.core.content.pm.ShortcutManagerCompat.isRequestPinShortcutSupported(context)) return false
    val bitmap = withContext(Dispatchers.IO) {
        app.iconPath?.let { com.trooplabs.trenchcoat.ui.decodeAppIcon(root, it, 192) }
    }
    val icon = if (bitmap != null) {
        androidx.core.graphics.drawable.IconCompat.createWithBitmap(bitmap)
    } else {
        androidx.core.graphics.drawable.IconCompat.createWithResource(context, R.mipmap.ic_launcher)
    }
    val intent = android.content.Intent(context, MainActivity::class.java)
        .setAction(ACTION_LAUNCH_APP)
        .putExtra(EXTRA_APP_ID, app.id)
        .putExtra(EXTRA_APP_NAME, app.name)
    val shortcut = androidx.core.content.pm.ShortcutInfoCompat.Builder(context, "linux-${app.id}")
        .setShortLabel(app.name)
        .setIcon(icon)
        .setIntent(intent)
        .build()
    return androidx.core.content.pm.ShortcutManagerCompat.requestPinShortcut(context, shortcut, null)
}

/** The X cursor names toolkits use over text you can type into. */
private val TEXT_CURSORS = setOf("text", "xterm", "ibeam", "IBeam")

@Composable
fun UbuntuApp(
    keyTarget: (DisplaySession?) -> Unit = {},
    registerBack: (() -> Boolean) -> Unit = {},
    vm: UbuntuViewModel = viewModel(),
) {
    val state by vm.state.collectAsStateWithLifecycle()
    // Default to the real Linux desktop; the Compose app launcher is still
    // available as an overlay/secondary screen.
    var screen by remember { mutableStateOf(Screen.DISPLAY) }

    // The page of Settings being shown; null is the list of them.
    var settingsPage by remember { mutableStateOf<com.trooplabs.trenchcoat.ui.SettingsPage?>(null) }
    LaunchedEffect(screen) { if (screen != Screen.SETTINGS && screen != Screen.ONBOARDING) settingsPage = null }

    // The look chosen at setup (setup.conf), which Settings can change at
    // once; its accent colours this app as well as Linux.
    var look by remember { mutableStateOf<com.trooplabs.trenchcoat.ui.SetupChoices?>(null) }
    fun showAccent(accent: com.trooplabs.trenchcoat.ui.Accent) {
        UbuntuPalette.accent = Color(accent.color)
    }

    // What the back button does. The Linux desktop is the main screen, so
    // the back button leaves it for the app launcher rather than closing
    // the app.
    val homeContext = LocalContext.current
    LaunchedEffect(screen, look) {
        registerBack {
            when (screen) {
                Screen.DISPLAY -> {
                    if (com.trooplabs.trenchcoat.display.MenuPlace.open) com.trooplabs.trenchcoat.display.MenuPlace.open = false
                    else screen = Screen.DESKTOP
                    true
                }
                Screen.SETTINGS -> {
                    if (settingsPage != null) settingsPage = null else screen = Screen.DISPLAY
                    true
                }
                Screen.ONBOARDING -> {
                    look?.let { showAccent(it.accent) }
                    screen = Screen.SETTINGS
                    true
                }
                // As the phone's home screen there is nothing to go back to.
                Screen.DESKTOP -> com.trooplabs.trenchcoat.ui.HomeScreen.isDefault(homeContext)
                else -> {
                    screen = Screen.DISPLAY
                    true
                }
            }
        }
    }

    val context = LocalContext.current
    // The screen stays on while the Linux desktop is in front (a desktop
    // that dims while you read is no good) but not elsewhere: as the
    // phone's home screen the app is on screen most of the day.
    LaunchedEffect(screen) {
        val window = (context as? android.app.Activity)?.window ?: return@LaunchedEffect
        if (screen == Screen.DISPLAY) window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        else window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
    }
    val config = LocalConfiguration.current
    val landscape = config.orientation == android.content.res.Configuration.ORIENTATION_LANDSCAPE
    val wide = config.screenWidthDp >= 600

    // The X screen takes the shape of the area the desktop is drawn in -
    // on the phone (below the status bar and the toolbar) or on a monitor -
    // which the display surfaces measure. Anything else letterboxes the
    // desktop with black bars. When the area changes (the phone rotates,
    // the app is docked or resized) the X screen is resized to match.
    var canvasSize by remember { mutableStateOf<androidx.compose.ui.unit.IntSize?>(null) }

    // The app's own settings (see SettingsScreen).
    val prefs = remember { context.getSharedPreferences("settings", android.content.Context.MODE_PRIVATE) }
    var desktopSize by remember {
        mutableStateOf(
            DesktopSize.entries.firstOrNull { it.name == prefs.getString("desktop_size", null) }
                ?: DesktopSize.STANDARD,
        )
    }
    var fullScreen by remember { mutableStateOf(prefs.getBoolean("full_screen", true)) }
    var performance by remember { mutableStateOf(com.trooplabs.trenchcoat.ui.Performance.saved(prefs, context)) }
    // The desktop's layout: linx-panel.sh reads the file when the desktop
    // starts, and at once when it changes (through the launcher).
    var desktopLayout by remember {
        mutableStateOf(
            com.trooplabs.trenchcoat.ui.DesktopLayout.entries.firstOrNull { it.name == prefs.getString("desktop_layout", null) }
                ?: com.trooplabs.trenchcoat.ui.DesktopLayout.TRENCHCOAT,
        )
    }
    var layoutApplied by remember { mutableStateOf<com.trooplabs.trenchcoat.ui.DesktopLayout?>(null) }
    LaunchedEffect(desktopLayout) {
        withContext(Dispatchers.IO) {
            try {
                vm.paths.sharedTmpDir.mkdirs()
                java.io.File(vm.paths.sharedTmpDir, "linx-desktop-layout").writeText(desktopLayout.id + "\n")
            } catch (_: Exception) {
            }
            if (layoutApplied != null) {
                com.trooplabs.trenchcoat.linux.NotificationBridge.launch(
                    listOf("/bin/bash", "/usr/local/lib/linx/linx-panel.sh", "--restart"),
                    mapOf("DISPLAY" to ":$DISPLAY_NUM"),
                    null,
                )
            }
        }
        layoutApplied = desktopLayout
    }
    // The frame rate here, the rest in Linux (linx-performance.sh reads the
    // file; desktop-start.sh at the next start, the launcher at once).
    var performanceApplied by remember { mutableStateOf<com.trooplabs.trenchcoat.ui.Performance?>(null) }
    LaunchedEffect(performance) {
        com.trooplabs.trenchcoat.display.VncClient.frameIntervalMs = 1000L / performance.fps
        withContext(Dispatchers.IO) {
            try {
                vm.paths.sharedTmpDir.mkdirs()
                java.io.File(vm.paths.sharedTmpDir, "linx-performance").writeText(performance.id + "\n")
            } catch (_: Exception) {
            }
            if (performanceApplied != null) {
                com.trooplabs.trenchcoat.linux.NotificationBridge.launch(
                    listOf("/bin/bash", "/usr/local/lib/linx/linx-performance.sh"),
                    mapOf("DISPLAY" to ":$DISPLAY_NUM"),
                    null,
                )
            }
        }
        performanceApplied = performance
    }

    var monitorSize by remember { mutableStateOf<androidx.compose.ui.unit.IntSize?>(null) }

    // A monitor connected over USB-C or HDMI. The desktop moves there and
    // the phone becomes its trackpad, unless asked to stay on the phone.
    val externalDisplay = rememberExternalDisplay()
    var preferMonitor by remember { mutableStateOf(true) }
    val docked = externalDisplay != null && preferMonitor
    LaunchedEffect(externalDisplay) { if (externalDisplay != null) preferMonitor = true }

    val target: DisplayTarget? = if (docked) {
        monitorSize?.let { displayTargetFor(it, density = 1f, monitor = true, desktopSize.shortSide) }
    } else {
        canvasSize?.let {
            displayTargetFor(it, context.resources.displayMetrics.density, monitor = false, desktopSize.shortSide)
        }
    }
    // The start-up code waits on this, so it has to be state: a plain
    // value is captured once and never seen to change.
    val currentTarget by androidx.compose.runtime.rememberUpdatedState(target)
    // The UI scale the desktop is running with right now.
    var appliedScale by remember { mutableStateOf(2) }

    // Hidden text field used to raise the Android soft keyboard so it can
    // send key events to the VNC session.
    val keyboardFocus = remember { FocusRequester() }
    // The field can only take the focus once the keyboard button asked for
    // it. With a physical keyboard Android leaves touch mode, and Compose
    // then focuses the first thing that can be focused - this field - which
    // brings up the soft keyboard nobody asked for.
    var keyboardWanted by remember { mutableStateOf(false) }

    // Terminal state
    val terminal = remember { AnsiTerminal() }
    var terminalLines by remember { mutableStateOf(listOf<String>()) }
    val scope = rememberCoroutineScope()

    // Owned by UbuntuViewModel so Activity recreation does not kill Linux.
    val session = vm.session
    LaunchedEffect(state.isInstalled) {
        if (state.isInstalled) session.keepConnected()
    }

    // What Linux asks of the phone (linx-phone): quick settings, a
    // screenshot, the lock screen, printing.
    fun takeScreenshot() {
        val shot = session.bitmap?.let { it.copy(android.graphics.Bitmap.Config.ARGB_8888, false) } ?: return
        scope.launch {
            val saved = withContext(Dispatchers.IO) { com.trooplabs.trenchcoat.display.PhoneControls.saveScreenshot(context, shot) }
            android.widget.Toast.makeText(
                context,
                if (saved) "Screenshot saved to Pictures/Screenshots" else "The screenshot could not be saved",
                android.widget.Toast.LENGTH_SHORT,
            ).show()
        }
    }
    LaunchedEffect(Unit) {
        com.trooplabs.trenchcoat.display.PhoneExtras.load(context)
        com.trooplabs.trenchcoat.display.PhoneRequests.events.collect { event ->
            when {
                event == "quick" -> com.trooplabs.trenchcoat.display.PhoneExtras.quickShown = true
                event == "screenshot" -> {
                    // A moment for a menu or the panel to close first.
                    delay(400)
                    takeScreenshot()
                }
                event == "lock" -> com.trooplabs.trenchcoat.display.PhoneExtras.locked = true
                event == "trenchcoat-settings" -> {
                    settingsPage = com.trooplabs.trenchcoat.ui.SettingsPage.SCREEN
                    screen = Screen.SETTINGS
                }
                event.startsWith("print:") -> {
                    // Only PDFs inside sharedTmpDir/linx-print (canonical check blocks symlinks/..).
                    val path = event.removePrefix("print:")
                    val activity = context as? android.app.Activity
                    val file = withContext(Dispatchers.IO) {
                        try {
                            val printRoot = java.io.File(vm.paths.sharedTmpDir, "linx-print").canonicalFile
                            val candidate = java.io.File(vm.paths.sharedTmpDir, path.removePrefix("/tmp/")).canonicalFile
                            if (path.startsWith("/tmp/linx-print/") &&
                                candidate.path.startsWith(printRoot.path + java.io.File.separator) &&
                                candidate.isFile
                            ) candidate else null
                        } catch (_: Exception) {
                            null
                        }
                    }
                    if (file != null && activity != null) com.trooplabs.trenchcoat.display.PhoneControls.print(activity, file)
                }
            }
        }
    }
    // The desktop's brightness, set from quick settings, while it is on screen.
    val extrasWindow = (context as? android.app.Activity)?.window
    LaunchedEffect(screen, com.trooplabs.trenchcoat.display.PhoneExtras.brightness) {
        val window = extrasWindow ?: return@LaunchedEffect
        val wanted = if (screen == Screen.DISPLAY) com.trooplabs.trenchcoat.display.PhoneExtras.brightness else -1f
        window.attributes = window.attributes.apply { screenBrightness = if (wanted < 0) -1f else wanted }
    }
    // Phone notifications go to the desktop only while it is in sight.
    val extrasLifecycle = androidx.lifecycle.compose.LocalLifecycleOwner.current.lifecycle
    var appInFront by remember { mutableStateOf(true) }
    androidx.compose.runtime.DisposableEffect(extrasLifecycle) {
        val observer = androidx.lifecycle.LifecycleEventObserver { _, e ->
            if (e == androidx.lifecycle.Lifecycle.Event.ON_RESUME) appInFront = true
            if (e == androidx.lifecycle.Lifecycle.Event.ON_PAUSE) appInFront = false
        }
        extrasLifecycle.addObserver(observer)
        onDispose { extrasLifecycle.removeObserver(observer) }
    }
    LaunchedEffect(screen, appInFront, externalDisplay, preferMonitor) {
        com.trooplabs.trenchcoat.display.PhoneExtras.desktopVisible =
            (appInFront && screen == Screen.DISPLAY) || (externalDisplay != null && preferMonitor)
    }

    LaunchedEffect(Unit) {
        terminal.setSink { terminalLines = it }
    }

    /**
     * Start the X display inside the Ubuntu container.
     *
     * Xvnc (TigerVNC) runs an X server and exports it over RFB in one
     * process, listening on an app-private Unix socket in /tmp when available
     * (falling back to loopback TCP only for legacy x11vnc).
     */
    suspend fun startLinuxDisplay() {
        val start = kotlinx.coroutines.withTimeoutOrNull(3000) {
            androidx.compose.runtime.snapshotFlow { currentTarget }.first { it != null }
        } ?: context.resources.displayMetrics.let {
            displayTargetFor(
                androidx.compose.ui.unit.IntSize(it.widthPixels, it.heightPixels),
                it.density, monitor = false, desktopSize.shortSide,
            )
        }
        val geometry = "${start.width}x${start.height}"
        appliedScale = start.scale
        withContext(Dispatchers.IO) {
            vm.displayProcess?.destroyForcibly()
            com.trooplabs.trenchcoat.linux.ContainerSetup.syncScripts(context, vm.paths)
            vm.paths.appendLog("starting the Linux display ($geometry)")
            val rfbUnixExport = if (vm.useUnixVncSocket) "LINX_RFB_UNIX=/tmp/linx-vnc.sock " else ""
            vm.displayProcess = vm.runtime.startPersistent(
                listOf(
                    "/bin/bash", "-c",
                    "export LINX_DISPLAY=$DISPLAY_NUM LINX_RFB_PORT=$DISPLAY_PORT ${rfbUnixExport}" +
                        "LINX_GEOMETRY=$geometry LINX_DEPTH=24 LINX_UI_SCALE=${start.scale}; " +
                        "/usr/local/lib/linx/display-start.sh; " +
                        // Keep the container alive: the X server is a child
                        // of this shell, and proot kills its children when
                        // it exits.
                        "exec sleep infinity",
                ),
            )
            if (vm.displayProcess == null) {
                vm.paths.appendLog("the display process could not be started")
                return@withContext
            }
            // Give the server a moment to open the RFB socket/port and start XFCE.
            delay(5000)
            val ready = (vm.useUnixVncSocket && vm.vncSocketFile.exists()) ||
                vm.runtime.shell(
                    "(exec 3<>/dev/tcp/127.0.0.1/$DISPLAY_PORT) 2>/dev/null && echo OPEN || echo CLOSED",
                    30,
                ).output.contains("OPEN")
            vm.paths.appendLog("the RFB server is ${if (ready) "OPEN" else "CLOSED"}")
            if (!ready) {
                vm.runtime.dumpDisplayDiagnostics()
            }
        }
    }

    // Once Ubuntu is installed, boot straight into the real desktop.
    LaunchedEffect(state.isInstalled) {
        if (state.isInstalled && vm.displayProcess == null) {
            startLinuxDisplay()
        }
    }

    // Try again (and the menu's Reconnect), when Android has closed the
    // desktop: what is left of it goes, and it starts afresh.
    DisposableEffect(session) {
        session.serverAlive = { vm.displayProcess?.isAlive != false }
        session.startServer = {
            vm.displayProcess = null
            scope.launch {
                withContext(Dispatchers.IO) {
                    val ended = com.trooplabs.trenchcoat.linux.GuestProcesses.stopDesktop()
                    vm.paths.appendLog("the desktop had gone ($ended processes left of it); starting it again")
                }
                startLinuxDisplay()
            }
        }
        onDispose { session.startServer = null }
    }

    // Follow the drawing area: resize the X screen and, between the phone
    // and a monitor, change the UI scale. A rotation passes through
    // in-between sizes, so wait for it to settle first.
    LaunchedEffect(target) {
        val t = target ?: return@LaunchedEffect
        delay(400)
        session.resize(t.width, t.height)
        if (vm.displayProcess != null && t.scale != appliedScale) {
            appliedScale = t.scale
            vm.paths.appendLog("the desktop is now ${t.width}x${t.height} at scale ${t.scale}")
            withContext(Dispatchers.IO) {
                vm.runtime.shell("/usr/local/lib/linx/display-scale.sh ${t.scale}", 30)
            }
        }
    }

    // What makes the desktop a complete one - sound, Ubuntu's look, Firefox
    // and whatever else onboarding chose - is not in the image: Firefox
    // cannot be (Ubuntu's package is a snap), and the rest keeps the APK
    // small. It is installed the first time the desktop is up, in the
    // background (linx-setup.sh).
    val firefoxBinary = remember { java.io.File(vm.paths.root, "usr/lib/firefox/firefox") }
    var browserInstalled by remember { mutableStateOf<Boolean?>(null) }
    var browserBusy by remember { mutableStateOf(false) }
    var browserNote by remember { mutableStateOf<String?>(null) }
    var setupStatus by remember { mutableStateOf<com.trooplabs.trenchcoat.display.SetupStatus?>(null) }
    var gamepadShown by remember { mutableStateOf(false) }

    // Sound and microphone bridges are owned by UbuntuViewModel.
    val audio = vm.audio
    val mic = vm.mic
    val micPermission = androidx.activity.compose.rememberLauncherForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.RequestPermission(),
    ) { granted -> vm.paths.appendLog("microphone allowed: $granted") }
    DisposableEffect(mic) {
        val main = android.os.Handler(android.os.Looper.getMainLooper())
        mic.onNeedPermission = {
            main.post {
                try {
                    micPermission.launch(android.Manifest.permission.RECORD_AUDIO)
                } catch (_: Exception) {
                }
            }
        }
        onDispose {
            mic.onNeedPermission = {}
            main.removeCallbacksAndMessages(null)
        }
    }
    fun startAudio() {
        if (!java.io.File(vm.paths.root, "usr/bin/pulseaudio").exists()) return
        audio.start()
        mic.start()
        // The sound server; when it runs already, nothing more is started.
        // (What says when Linux wants the microphone runs with the desktop:
        // linx-notify.py.)
        vm.runtime.startPersistent(listOf("/bin/bash", "-c", "exec /usr/local/lib/linx/linx-audio.sh"))
    }

    // What onboarding chose (OnboardingScreen) lives in the container, in
    // /etc/linx/setup.conf; linx-setup.sh copies it to setup.done once
    // everything in it is installed.
    var onboarded by remember { mutableStateOf(prefs.getBoolean("onboarded", false)) }
    val setupConf = remember { java.io.File(vm.paths.root, "etc/linx/setup.conf") }
    val setupDoneFile = remember { java.io.File(vm.paths.root, "etc/linx/setup.done") }
    fun setupDone(): Boolean = try {
        setupDoneFile.isFile && setupDoneFile.readText() == setupConf.readText()
    } catch (_: Exception) {
        false
    }

    suspend fun runSetup() {
        if (browserBusy) return
        browserBusy = true
        browserNote = "Setting up your apps…"
        val log = java.io.File(vm.paths.sharedTmpDir, "linx-setup.log")
        val progressFile = java.io.File(vm.paths.sharedTmpDir, "linx-setup-progress")
        withContext(Dispatchers.IO) {
            val confLines = try {
                setupConf.readText().lines().filter { it.startsWith("LINX_") }
            } catch (_: Exception) {
                emptyList()
            }
            vm.paths.appendLog("setting up: $confLines")
            log.delete()
            progressFile.delete()
        }
        setupStatus = com.trooplabs.trenchcoat.display.SetupStatus(1, 1, "Starting", "", 0f)
        // The script's "STEP n/total what" lines, and apt's and Flatpak's
        // progress, tell how far it got.
        val progress = scope.launch(Dispatchers.IO) {
            while (true) {
                delay(1000)
                val status = try {
                    com.trooplabs.trenchcoat.display.SetupStatus.parse(
                        log.readLines(),
                        if (progressFile.isFile) progressFile.readLines().takeLast(20) else emptyList(),
                    )
                } catch (_: Exception) {
                    null
                } ?: continue
                withContext(Dispatchers.Main) {
                    setupStatus = status
                    browserNote = "Setting up (${status.step} of ${status.total}): ${status.title}…"
                }
            }
        }
        val out = withContext(Dispatchers.IO) {
            vm.runtime.shell("/usr/local/lib/linx/linx-setup.sh > /tmp/linx-setup.log 2>&1; tail -n 1 /tmp/linx-setup.log", 3600).output
        }
        // Joined too: a look at the log that is under way would put its
        // "99%" back after the result, and that stayed on the screen.
        progress.cancel()
        progress.join()
        val (hasFx, done, why) = withContext(Dispatchers.IO) {
            val fx = firefoxBinary.exists()
            val d = setupDone()
            val w = try {
                java.io.File(vm.paths.sharedTmpDir, "linx-setup-error").readText().trim()
            } catch (_: Exception) {
                ""
            }
            Triple(fx, d, w)
        }
        browserInstalled = hasFx
        browserNote = if (done) null else "Setup did not finish" + if (why.isNotEmpty()) ": $why" else ""
        setupStatus = if (done) null else (setupStatus ?: com.trooplabs.trenchcoat.display.SetupStatus(1, 1, "", "", 0f))
            .copy(failed = true, detail = why)
        vm.refreshInstalledApps()
        vm.paths.appendLog("setup: ${out.trim().lines().lastOrNull()}")
        withContext(Dispatchers.IO) {
            vm.runtime.shell("/usr/local/lib/linx/linx-look.sh", 120)
            startAudio()
        }
        browserBusy = false
    }
    LaunchedEffect(session.connected, onboarded) {
        if (!session.connected || !onboarded) return@LaunchedEffect
        browserInstalled = firefoxBinary.exists()
        // Asks, the first time, whether Linux apps may notify.
        com.trooplabs.trenchcoat.linux.NotificationBridge.ensureChannel(context)
        // Linux keeps running when the app leaves the screen.
        com.trooplabs.trenchcoat.linux.LinuxService.start(context)
        withContext(Dispatchers.IO) {
            startAudio()
            // The wallpapers are drawn by the app (once per design change).
            if (com.trooplabs.trenchcoat.ui.Wallpaper.ensure(vm.paths.root) && setupDone()) {
                vm.runtime.shell("/usr/local/lib/linx/linx-look.sh", 120)
            }
        }
        if (!setupDone()) runSetup()
        // Linux in the phone's language: compiled (and translated) once,
        // used from the next start (LinuxRuntime reads /etc/linx/locale).
        val wanted = com.trooplabs.trenchcoat.ui.PhoneLook.localeName()
        val ready = withContext(Dispatchers.IO) {
            try {
                java.io.File(vm.paths.root, "etc/linx/locale").readText().trim()
            } catch (_: Exception) {
                ""
            }
        }
        if (ready != "$wanted.UTF-8" && wanted.matches(Regex("[a-z]{2,3}_[A-Z]{2}"))) {
            withContext(Dispatchers.IO) {
                val out = vm.runtime.shell("/usr/local/lib/linx/linx-locale.sh $wanted", 900).output
                vm.paths.appendLog("language $wanted: ${out.lines().lastOrNull { it.isNotBlank() }}")
            }
        }
        // The phone's apps in the Linux menu ("Phone apps").
        withContext(Dispatchers.IO) {
            try {
                com.trooplabs.trenchcoat.linux.AndroidApps.sync(context, vm.paths.root, state.installedApps.map { it.name }.toSet())
            } catch (e: Exception) {
                vm.paths.appendLog("phone apps: $e")
            }
        }
        // Updates, looked for once a day; the phone says when some are waiting.
        if (setupDone() && System.currentTimeMillis() - prefs.getLong("updates_checked", 0) > 24L * 3600_000) {
            val found = com.trooplabs.trenchcoat.linux.Updates.parse(vm.guestCommand(com.trooplabs.trenchcoat.linux.Updates.CHECK, 600))
            prefs.edit().putLong("updates_checked", System.currentTimeMillis()).apply()
            vm.paths.appendLog("updates: ${found.size}")
            com.trooplabs.trenchcoat.linux.Updates.notify(context, found.size)
        }
    }

    LaunchedEffect(Unit) {
        // Remembered here too, so the app has its colour before Linux is up.
        com.trooplabs.trenchcoat.ui.Accent.entries.firstOrNull { it.id == prefs.getString("accent", null) }
            ?.let { showAccent(it) }
    }
    LaunchedEffect(onboarded, state.isInstalled) {
        if (!onboarded) return@LaunchedEffect
        val text = withContext(Dispatchers.IO) {
            try {
                setupConf.takeIf { it.isFile }?.readText()
            } catch (_: Exception) {
                null
            }
        } ?: return@LaunchedEffect
        val choices = com.trooplabs.trenchcoat.ui.SetupChoices.fromConf(text, desktopSize)
        look = choices
        showAccent(choices.accent)
    }

    // Snapshots: the whole system streamed out of tar (linx-snapshot.sh)
    // into a file the user picks, or back.
    var snapshotNote by remember { mutableStateOf<String?>(null) }
    var snapshotBusy by remember { mutableStateOf(false) }
    var restoreFrom by remember { mutableStateOf<android.net.Uri?>(null) }

    /** Copy [from] to [to], saying how much has gone ("Saving: 820 MB"). */
    suspend fun pump(from: java.io.InputStream, to: java.io.OutputStream, verb: String) = withContext(Dispatchers.IO) {
        val buf = ByteArray(1 shl 16)
        var total = 0L
        var shown = 0L
        while (true) {
            val n = from.read(buf)
            if (n < 0) break
            to.write(buf, 0, n)
            total += n
            if (total - shown > 8L shl 20) {
                shown = total
                withContext(Dispatchers.Main) {
                    snapshotNote = "$verb: ${total shr 20} MB"
                }
            }
        }
        to.flush()
        total
    }

    /**
     * Save a snapshot into [uri]; a failed one is deleted. [background]:
     * the weekly one, which runs while the desktop is in use, so tar and
     * zstd get the processor only when nothing else wants it.
     */
    suspend fun saveSnapshot(uri: android.net.Uri, verb: String, background: Boolean = false): Boolean {
        snapshotBusy = true
        snapshotNote = "$verb…"
        val (ok, note) = withContext(Dispatchers.IO) {
            try {
                val script = listOf("/bin/bash", "/usr/local/lib/linx/linx-snapshot.sh", "--backup")
                val proc = vm.runtime.startPiped(if (background) listOf("nice", "-n", "19") + script else script)
                    ?: error("Linux is not running")
                val size = context.contentResolver.openOutputStream(uri)!!.use { out ->
                    proc.inputStream.use { pump(it, out, verb) }
                }
                val code = proc.waitFor()
                val msg = if (code == 0) "Saved a snapshot of ${size shr 20} MB" else "The snapshot could not be made"
                (code == 0) to msg
            } catch (e: Exception) {
                false to "The snapshot could not be saved: ${e.message}"
            }
        }
        snapshotNote = note
        if (!ok) {
            withContext(Dispatchers.IO) {
                try {
                    android.provider.DocumentsContract.deleteDocument(context.contentResolver, uri)
                } catch (_: Exception) {
                }
            }
        }
        snapshotBusy = false
        return ok
    }

    val backupPicker = androidx.activity.compose.rememberLauncherForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.CreateDocument("application/zstd"),
    ) { uri ->
        if (uri == null || snapshotBusy) return@rememberLauncherForActivityResult
        scope.launch { saveSnapshot(uri, "Saving") }
    }

    // Weekly snapshots, into a folder chosen once (kept with a persistable
    // permission); the last two are kept.
    var autoFolder by remember { mutableStateOf(prefs.getString("auto_snapshot_folder", null)?.let { android.net.Uri.parse(it) }) }
    val folderPicker = androidx.activity.compose.rememberLauncherForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.OpenDocumentTree(),
    ) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        try {
            context.contentResolver.takePersistableUriPermission(
                uri,
                android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION or android.content.Intent.FLAG_GRANT_WRITE_URI_PERMISSION,
            )
        } catch (_: Exception) {
        }
        prefs.edit().putString("auto_snapshot_folder", uri.toString()).putLong("auto_snapshot_last", 0).apply()
        autoFolder = uri
    }
    fun stopAutoSnapshots() {
        autoFolder?.let {
            try {
                context.contentResolver.releasePersistableUriPermission(
                    it,
                    android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION or android.content.Intent.FLAG_GRANT_WRITE_URI_PERMISSION,
                )
            } catch (_: Exception) {
            }
        }
        prefs.edit().remove("auto_snapshot_folder").apply()
        autoFolder = null
    }
    LaunchedEffect(autoFolder, session.connected) {
        val tree = autoFolder ?: return@LaunchedEffect
        if (!session.connected) return@LaunchedEffect
        if (System.currentTimeMillis() - prefs.getLong("auto_snapshot_last", 0) < 7L * 24 * 3600_000) return@LaunchedEffect
        // Let the desktop settle first.
        delay(60_000)
        if (snapshotBusy) return@LaunchedEffect
        val resolver = context.contentResolver
        val folder = android.provider.DocumentsContract.buildDocumentUriUsingTree(
            tree, android.provider.DocumentsContract.getTreeDocumentId(tree),
        )
        val day = java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.US).format(java.util.Date())
        val doc = withContext(Dispatchers.IO) {
            try {
                android.provider.DocumentsContract.createDocument(resolver, folder, "application/zstd", "trenchcoat-weekly-$day.tar.zst")
            } catch (e: Exception) {
                vm.paths.appendLog("weekly snapshot: $e")
                null
            }
        } ?: run {
            snapshotNote = "The weekly snapshot's folder cannot be reached; choose it again."
            return@LaunchedEffect
        }
        if (!saveSnapshot(doc, "Weekly snapshot", background = true)) return@LaunchedEffect
        prefs.edit().putLong("auto_snapshot_last", System.currentTimeMillis()).apply()
        // Keep the newest two.
        withContext(Dispatchers.IO) {
            try {
                val children = android.provider.DocumentsContract.buildChildDocumentsUriUsingTree(
                    tree, android.provider.DocumentsContract.getDocumentId(folder),
                )
                val old = mutableListOf<Pair<String, String>>()
                resolver.query(
                    children,
                    arrayOf(
                        android.provider.DocumentsContract.Document.COLUMN_DOCUMENT_ID,
                        android.provider.DocumentsContract.Document.COLUMN_DISPLAY_NAME,
                    ),
                    null, null, null,
                )?.use { c ->
                    while (c.moveToNext()) {
                        val name = c.getString(1) ?: continue
                        if (name.startsWith("trenchcoat-weekly-")) old += c.getString(0) to name
                    }
                }
                old.sortedByDescending { it.second }.drop(2).forEach { (id, _) ->
                    android.provider.DocumentsContract.deleteDocument(
                        resolver, android.provider.DocumentsContract.buildDocumentUriUsingTree(tree, id),
                    )
                }
            } catch (e: Exception) {
                vm.paths.appendLog("weekly snapshot clean-up: $e")
            }
        }
    }
    val restorePicker = androidx.activity.compose.rememberLauncherForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.OpenDocument(),
    ) { uri -> if (uri != null && !snapshotBusy) restoreFrom = uri }

    fun restoreSnapshot(uri: android.net.Uri) {
        snapshotBusy = true
        snapshotNote = "Restoring…"
        scope.launch {
            val outcome = withContext(Dispatchers.IO) {
                try {
                    val proc = vm.runtime.startPiped(listOf("/bin/bash", "/usr/local/lib/linx/linx-snapshot.sh", "--restore"))
                        ?: error("Linux is not running")
                    context.contentResolver.openInputStream(uri)!!.use { input ->
                        proc.outputStream.use { pump(input, it, "Restoring") }
                    }
                    val result = proc.inputStream.bufferedReader().readText().also { proc.waitFor() }
                    if ("SNAPSHOT_RESTORED" in result) {
                        vm.runtime.shell("/usr/local/lib/linx/linx-look.sh", 120)
                        true to "Restored. Restart the app to use it."
                    } else {
                        false to "That file could not be restored (is it a Trenchcoat or Mobuntu snapshot?)"
                    }
                } catch (e: Exception) {
                    false to "Restoring failed: ${e.message}"
                }
            }
            if (outcome.first) vm.refreshInstalledApps()
            snapshotNote = outcome.second
            snapshotBusy = false
        }
    }
    restoreFrom?.let { uri ->
        androidx.compose.material3.AlertDialog(
            onDismissRequest = { restoreFrom = null },
            title = { Text("Restore this snapshot?") },
            text = {
                Text(
                    "Every file in the snapshot replaces the one in Linux now. Files you made since are kept. " +
                        "Restart the app afterwards.",
                )
            },
            confirmButton = {
                androidx.compose.material3.TextButton(onClick = {
                    restoreFrom = null
                    restoreSnapshot(uri)
                }) { Text("Restore") }
            },
            dismissButton = {
                androidx.compose.material3.TextButton(onClick = { restoreFrom = null }) { Text("Cancel") }
            },
        )
    }

    /** Change the look - dark, accent, wallpaper - without running setup again. */
    fun changeLook(changed: com.trooplabs.trenchcoat.ui.SetupChoices) {
        look = changed
        showAccent(changed.accent)
        prefs.edit().putString("accent", changed.accent.id).apply()
        scope.launch(Dispatchers.IO) {
            try {
                val wasDone = setupDone()
                val saved = com.trooplabs.trenchcoat.ui.SetupChoices.fromConf(setupConf.readText(), desktopSize)
                val text = saved.copy(dark = changed.dark, accent = changed.accent, wallpaper = changed.wallpaper).toConf()
                setupConf.writeText(text)
                // Only the look changed: nothing new to install.
                if (wasDone) setupDoneFile.writeText(text)
            } catch (e: Exception) {
                vm.paths.appendLog("could not save the look: $e")
            }
            com.trooplabs.trenchcoat.ui.Wallpaper.ensure(vm.paths.root)
            vm.runtime.shell("/usr/local/lib/linx/linx-look.sh", 120)
        }
    }

    // "Match my phone": dark mode and the accent follow Android's, checked
    // whenever the app comes back to the front.
    var matchPhone by remember { mutableStateOf(prefs.getBoolean("match_phone", true)) }
    var resumes by remember { androidx.compose.runtime.mutableIntStateOf(0) }
    val uiMode = androidx.compose.ui.platform.LocalConfiguration.current.uiMode
    LaunchedEffect(look != null, matchPhone, resumes, uiMode) {
        val current = look ?: return@LaunchedEffect
        if (!matchPhone) return@LaunchedEffect
        val wanted = current.copy(
            dark = com.trooplabs.trenchcoat.ui.PhoneLook.dark(context),
            accent = com.trooplabs.trenchcoat.ui.PhoneLook.accent(context) ?: current.accent,
        )
        if (wanted != current) changeLook(wanted)
    }

    /** Keep what onboarding chose, and set Linux up to match. */
    fun applyChoices(choices: com.trooplabs.trenchcoat.ui.SetupChoices) {
        desktopSize = choices.desktopSize
        look = choices
        showAccent(choices.accent)
        prefs.edit()
            .putBoolean("onboarded", true)
            .putString("desktop_size", choices.desktopSize.name)
            .putString("accent", choices.accent.id)
            .apply()
        scope.launch(Dispatchers.IO) {
            setupConf.parentFile?.mkdirs()
            setupConf.writeText(choices.toConf())
            com.trooplabs.trenchcoat.ui.Wallpaper.ensure(vm.paths.root)
            withContext(Dispatchers.Main) {
                onboarded = true
                // Already up: the look changes at once, the rest installs.
                if (session.connected && !setupDone()) runSetup()
            }
            vm.runtime.shell("/usr/local/lib/linx/linx-look.sh", 120)
        }
    }

    // The clipboard, shared both ways. Android only lets the app in the
    // foreground read the clipboard, so the phone's is checked whenever the
    // app comes back and whenever it changes while the app is open - and
    // only read when its timestamp says it changed, because reading shows a
    // "pasted from your clipboard" notice on newer Android.
    val clipboard = remember { ContextCompat.getSystemService(context, android.content.ClipboardManager::class.java) }
    val lifecycleOwner = androidx.lifecycle.compose.LocalLifecycleOwner.current
    // Linux apps' notifications go to the phone while the app is in the
    // background (NotificationBridge), with the app's own icon.
    DisposableEffect(lifecycleOwner) {
        val observer = androidx.lifecycle.LifecycleEventObserver { _, event ->
            when (event) {
                androidx.lifecycle.Lifecycle.Event.ON_RESUME -> {
                    com.trooplabs.trenchcoat.linux.NotificationBridge.foreground = true
                    resumes++
                    if (session.connected) com.trooplabs.trenchcoat.linux.LinuxService.start(context)
                }
                androidx.lifecycle.Lifecycle.Event.ON_PAUSE -> com.trooplabs.trenchcoat.linux.NotificationBridge.foreground = false
                else -> {}
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }
    DisposableEffect(state.installedApps) {
        val apps = state.installedApps
        com.trooplabs.trenchcoat.linux.NotificationBridge.iconFor = { name ->
            apps.firstOrNull { it.name.equals(name, ignoreCase = true) || it.id.endsWith(name, ignoreCase = true) }
                ?.iconPath?.let { com.trooplabs.trenchcoat.ui.decodeAppIcon(vm.paths.root, it, 128) }
        }
        onDispose { com.trooplabs.trenchcoat.linux.NotificationBridge.iconFor = { null } }
    }
    DisposableEffect(clipboard, lifecycleOwner) {
        var lastText: String? = null
        var lastStamp = -1L
        val main = android.os.Handler(android.os.Looper.getMainLooper())
        session.onClipboard = { text ->
            main.post {
                lastText = text
                clipboard?.setPrimaryClip(android.content.ClipData.newPlainText("Ubuntu", text))
                lastStamp = clipboard?.primaryClipDescription?.timestamp ?: -1L
            }
        }
        fun pushToLinux() {
            val cm = clipboard ?: return
            val stamp = cm.primaryClipDescription?.timestamp ?: return
            if (stamp == lastStamp) return
            lastStamp = stamp
            val text = cm.primaryClip?.getItemAt(0)?.coerceToText(context)?.toString() ?: return
            if (text != lastText && session.connected) {
                lastText = text
                if (Charsets.ISO_8859_1.newEncoder().canEncode(text)) {
                    session.sendClipboard(text)
                } else {
                    // Beyond Latin-1 (other alphabets, emoji): straight onto
                    // the X clipboard, as UTF-8.
                    scope.launch(Dispatchers.IO) {
                        try {
                            vm.runtime.startPiped(listOf("/usr/bin/python3", "/usr/local/lib/linx/linx-clip.py"))
                                ?.outputStream?.use { it.write(text.toByteArray()) }
                        } catch (e: Exception) {
                            vm.paths.appendLog("clipboard: $e")
                        }
                    }
                }
            }
        }
        val listener = android.content.ClipboardManager.OnPrimaryClipChangedListener { pushToLinux() }
        clipboard?.addPrimaryClipChangedListener(listener)
        val observer = androidx.lifecycle.LifecycleEventObserver { _, event ->
            if (event == androidx.lifecycle.Lifecycle.Event.ON_RESUME) main.postDelayed({ pushToLinux() }, 500)
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            main.removeCallbacksAndMessages(null)
            session.onClipboard = null
            clipboard?.removePrimaryClipChangedListener(listener)
            lifecycleOwner.lifecycle.removeObserver(observer)
        }
    }

    // The phone's own folders (Downloads, Documents, Pictures...) appear in
    // the Linux home folder once the app may read them (linx-folders.sh).
    fun storageGranted(): Boolean =
        ContextCompat.checkSelfPermission(context, android.Manifest.permission.WRITE_EXTERNAL_STORAGE) ==
            android.content.pm.PackageManager.PERMISSION_GRANTED
    var storageAllowed by remember { mutableStateOf(storageGranted()) }
    val storageRequest = androidx.activity.compose.rememberLauncherForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.RequestMultiplePermissions(),
    ) {
        storageAllowed = storageGranted()
        if (storageAllowed) {
            scope.launch(Dispatchers.IO) { vm.runtime.shell("/usr/local/lib/linx/linx-folders.sh", 60) }
        }
    }
    fun askForStorage() {
        storageRequest.launch(
            arrayOf(
                android.Manifest.permission.READ_EXTERNAL_STORAGE,
                android.Manifest.permission.WRITE_EXTERNAL_STORAGE,
            ),
        )
    }
    LaunchedEffect(session.connected, onboarded) {
        // Asked once, the first time the desktop is up; Settings can ask again.
        if (session.connected && onboarded && !storageAllowed && !prefs.getBoolean("storage_asked", false)) {
            prefs.edit().putBoolean("storage_asked", true).apply()
            askForStorage()
        }
    }

    // On a monitor, the desktop.
    if (state.isInstalled && docked && externalDisplay != null) {
        PresentationOn(externalDisplay) {
            Box(Modifier.fillMaxSize()) {
                DesktopSurface(
                    session = session,
                    onCanvasSize = { monitorSize = it },
                    modifier = Modifier.fillMaxSize(),
                )
                com.trooplabs.trenchcoat.display.LockOverlay(onMonitor = true)
            }
        }
    }

    // The desktop gets the whole screen: the status and navigation bars
    // hide until swiped in (unless switched off in Settings).
    val activityWindow = (context as? android.app.Activity)?.window
    val rootView = LocalView.current
    LaunchedEffect(fullScreen, screen, docked, state.isInstalled, onboarded) {
        val window = activityWindow ?: return@LaunchedEffect
        val controller = androidx.core.view.WindowCompat.getInsetsController(window, rootView)
        val bars = androidx.core.view.WindowInsetsCompat.Type.systemBars()
        if (state.isInstalled && onboarded && fullScreen && screen == Screen.DISPLAY && !docked) {
            controller.systemBarsBehavior =
                androidx.core.view.WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            controller.hide(bars)
        } else {
            controller.show(bars)
        }
    }

    // A shell on a PTY, without the desktop. Useful when the display does
    // not come up.
    fun openConsole() {
        screen = Screen.TERMINAL
        if (vm.consolePty?.isRunning == true) return

        val ptySession = Pty(vm.runtime, vm.paths)
        terminal.startOnNewLine()
        try {
            ptySession.startShell(
                rows = 40,
                cols = AnsiTerminal.COLUMNS,
                onEnd = {
                    val note = "\r\n[The shell has ended. The next command starts a new one.]\r\n".toByteArray()
                    terminal.feed(note, note.size)
                },
            ) { data, len ->
                terminal.feed(data, len)
            }
            vm.consolePty = ptySession
        } catch (e: Exception) {
            val message = "!! ${e.message}\n".toByteArray()
            terminal.feed(message, message.size)
        }
    }

    /** Launch a Linux GUI app as a window in the running XFCE desktop. */
    // "Opening Telegram..." from a tap in the launcher until a window
    // appears: some apps (Flatpak ones, the first time) take a while, and
    // without it the tap looked like it did nothing. linx-windows.py
    // touches /tmp/linx-new-window when one does.
    var opening by remember { mutableStateOf<String?>(null) }
    // An app that stopped before showing a window: its name, why (the last
    // telling line of its output) and its log (linx-apps.py's supervise).
    var launchFailure by remember { mutableStateOf<Triple<String, String, java.io.File>?>(null) }
    LaunchedEffect(Unit) { com.trooplabs.trenchcoat.display.TouchInput.load(context) }
    // The menu's Power: turn Linux off or restart it.
    var powerAsked by remember { mutableStateOf(false) }
    if (powerAsked) {
        androidx.compose.material3.AlertDialog(
            onDismissRequest = { powerAsked = false },
            icon = { androidx.compose.material3.Icon(androidx.compose.material.icons.Icons.Default.PowerSettingsNew, contentDescription = null) },
            title = { androidx.compose.material3.Text("Turn off Linux?") },
            text = {
                androidx.compose.material3.Text(
                    "Every Linux app closes, and Linux stops using the battery in the background. " +
                        "Save your work first. Your files and apps stay; open Trenchcoat to start it again.",
                )
            },
            confirmButton = {
                androidx.compose.material3.TextButton({
                    powerAsked = false
                    (context as? android.app.Activity)?.let { com.trooplabs.trenchcoat.linux.LinuxService.powerOff(it, restart = false) }
                }) { androidx.compose.material3.Text("Turn off") }
            },
            dismissButton = {
                androidx.compose.foundation.layout.Row {
                    androidx.compose.material3.TextButton({ powerAsked = false }) { androidx.compose.material3.Text("Cancel") }
                    androidx.compose.material3.TextButton({
                        powerAsked = false
                        (context as? android.app.Activity)?.let { com.trooplabs.trenchcoat.linux.LinuxService.powerOff(it, restart = true) }
                    }) { androidx.compose.material3.Text("Restart") }
                }
            },
        )
    }
    LaunchedEffect(opening) {
        if (opening == null) return@LaunchedEffect
        val since = System.currentTimeMillis()
        val marker = java.io.File(vm.paths.sharedTmpDir, "linx-new-window")
        val failed = java.io.File(vm.paths.sharedTmpDir, "linx-run-failed")
        while (System.currentTimeMillis() - since < 240_000) {
            delay(700)
            // The failure first: its notification on the desktop is a new
            // window too.
            val failure = withContext(Dispatchers.IO) {
                if (failed.lastModified() <= since) return@withContext null
                try {
                    val lines = failed.readLines()
                    Triple(
                        lines.getOrElse(0) { opening ?: "The app" },
                        lines.getOrElse(1) { "" },
                        // The log's path is Linux's: /tmp there is the shared tmp here.
                        java.io.File(vm.paths.sharedTmpDir, lines.getOrElse(2) { "" }.removePrefix("/tmp/")),
                    )
                } catch (_: Exception) {
                    null
                }
            }
            if (failure != null) {
                launchFailure = failure
                break
            }
            if (withContext(Dispatchers.IO) { marker.lastModified() } > since) break
        }
        opening = null
    }
    launchFailure?.let { (name, reason, log) ->
        androidx.compose.material3.AlertDialog(
            onDismissRequest = { launchFailure = null },
            title = { Text("$name did not start") },
            text = {
                Text(
                    reason.ifBlank { "It stopped before opening a window." } +
                        "\n\nSharing the log shows what it printed while starting.",
                )
            },
            confirmButton = {
                androidx.compose.material3.TextButton(onClick = {
                    scope.launch { shareRunLog(context, name, reason, log, vm.paths.sharedTmpDir) }
                    launchFailure = null
                }) { Text("Share log") }
            },
            dismissButton = {
                androidx.compose.material3.TextButton(onClick = { launchFailure = null }) { Text("Close") }
            },
        )
    }

    fun launchOnDisplay(command: List<String>, name: String? = null) {
        // A login shell resets PATH from /etc/profile, so the stand-in
        // bwrap is put in front of it inside the command.
        val argv = listOf(
            "/bin/bash", "-lc",
            "export PATH=/usr/local/lib/linx/nosandbox:\$PATH; exec " +
                command.joinToString(" ") { quote(it) },
        )
        val env = mapOf(
            "DISPLAY" to ":$DISPLAY_NUM",
            // GTK applications take the scale from the desktop's
            // XSETTINGS; Qt ones only read it when they start. Firefox
            // starts through /usr/local/bin/firefox, which sets up what
            // it needs under proot.
            "QT_SCALE_FACTOR" to appliedScale.toString(),
            "FLATPAK_BWRAP" to "/usr/bin/bwrap",
        )
        // From inside the desktop's session when its launcher is there
        // (linx-windows.py): no proot of its own, so one process fewer per
        // app. Otherwise in a proot next to the desktop's: proot shares
        // the network namespace and /tmp, so it reaches the X server too.
        scope.launch(Dispatchers.IO) {
            if (!com.trooplabs.trenchcoat.linux.NotificationBridge.launch(argv, env, name)) {
                vm.runtime.startPersistent(argv, env)
            }
        }
    }

    // A Flathub app about to be opened while Android's child process
    // restrictions are on (see where it is set).
    var limitWarning by remember { mutableStateOf<com.trooplabs.trenchcoat.ui.AppEntry?>(null) }
    limitWarning?.let { entry ->
        val canFix = com.trooplabs.trenchcoat.linux.BackgroundLimits.canTurnOffInSettings
        fun openAnyway() {
            limitWarning = null
            launchOnDisplay(entry.command, entry.name)
            opening = entry.name
            screen = Screen.DISPLAY
        }
        androidx.compose.material3.AlertDialog(
            onDismissRequest = { limitWarning = null },
            title = { Text("Android will close ${entry.name}") },
            text = {
                Text(
                    "Android closes an app's extra programs when there are more than 32, and every Linux program " +
                        "counts. A Flathub app takes Linux past that, so Android closes it as it starts, and often " +
                        "the desktop with it.\n\n" +
                        if (canFix) {
                            "To stop that: in Developer options, search for \"child\" and turn on " +
                                "\"Disable child process restrictions\". Then open ${entry.name} again.\n\n" +
                                "No Developer options? Settings → About phone → Software information → tap Build number 7 times."
                        } else {
                            "This Android version has no switch for it. Apps from Ubuntu's archive use fewer " +
                                "programs than Flathub's and are more likely to stay open."
                        },
                )
            },
            confirmButton = {
                if (canFix) {
                    androidx.compose.material3.TextButton(onClick = {
                        limitWarning = null
                        com.trooplabs.trenchcoat.linux.BackgroundLimits.openDeveloperOptions(context)
                    }) { Text("Open Developer options") }
                } else {
                    androidx.compose.material3.TextButton(onClick = { openAnyway() }) { Text("Open anyway") }
                }
            },
            dismissButton = {
                if (canFix) {
                    androidx.compose.material3.TextButton(onClick = { openAnyway() }) { Text("Open anyway") }
                } else {
                    androidx.compose.material3.TextButton(onClick = { limitWarning = null }) { Text("Cancel") }
                }
            },
        )
    }

    // A home-screen shortcut: open its app once the desktop is up.
    LaunchedEffect(pendingLaunch, session.connected) {
        val (id, name) = pendingLaunch ?: return@LaunchedEffect
        if (!session.connected) return@LaunchedEffect
        // Clearing it restarts this effect, so the work goes on in the
        // screen's scope.
        pendingLaunch = null
        screen = Screen.DISPLAY
        opening = name
        scope.launch {
            // Not before the desktop has finished starting: the app would race
            // the window manager for the processor (and win), and would miss
            // the session bus. desktop-start.sh starts linx-windows.py last.
            val ready = java.io.File(vm.paths.sharedTmpDir, "linx-windows.log")
            val since = System.currentTimeMillis()
            while (!withContext(Dispatchers.IO) { ready.exists() } && System.currentTimeMillis() - since < 120_000) {
                delay(500)
            }
            delay(1500)
            launchOnDisplay(listOf("/usr/bin/python3", "/usr/local/lib/linx/linx-apps.py", "--run", id))
            opening = name
        }
    }

    // Android apps started from Linux open next to the desktop when docked.
    LaunchedEffect(docked, externalDisplay) {
        com.trooplabs.trenchcoat.linux.NotificationBridge.launchDisplayId =
            if (docked) externalDisplay?.displayId else null
    }
    // Apps installed or removed while away: the Linux menu follows.
    LaunchedEffect(resumes, state.installedApps) {
        if (!session.connected) return@LaunchedEffect
        withContext(Dispatchers.IO) {
            try {
                com.trooplabs.trenchcoat.linux.AndroidApps.sync(context, vm.paths.root, state.installedApps.map { it.name }.toSet())
            } catch (_: Exception) {
            }
        }
    }

    // Once, when the desktop is first up: Android's background limits would
    // stop Linux behind the user's back, so say where to lift them.
    var showLimitsHint by remember { mutableStateOf(false) }
    LaunchedEffect(session.connected, onboarded) {
        // Not over setup, which has a page about them.
        if (!session.connected || !onboarded || prefs.getBoolean("limits_hint_shown", false)) return@LaunchedEffect
        delay(3000)
        if (com.trooplabs.trenchcoat.linux.BackgroundLimits.childProcessesLimited(context) ||
            com.trooplabs.trenchcoat.linux.BackgroundLimits.batteryRestricted(context)
        ) {
            showLimitsHint = true
        }
    }
    if (showLimitsHint) {
        fun done() {
            showLimitsHint = false
            prefs.edit().putBoolean("limits_hint_shown", true).apply()
        }
        androidx.compose.material3.AlertDialog(
            onDismissRequest = { done() },
            title = { Text("Keep Linux running") },
            text = {
                Text(
                    "Android stops apps' work in the background, so Linux programs could close while you use other apps. " +
                        "Two settings prevent that; Settings shows how.",
                )
            },
            confirmButton = {
                androidx.compose.material3.TextButton(onClick = {
                    done()
                    settingsPage = com.trooplabs.trenchcoat.ui.SettingsPage.PERFORMANCE
                    screen = Screen.SETTINGS
                }) { Text("Show me") }
            },
            dismissButton = {
                androidx.compose.material3.TextButton(onClick = { done() }) { Text("Later") }
            },
        )
    }

    // Home pressed with Trenchcoat as the home app: the app grid, with phone
    // apps and Linux apps; the Linux desktop is a tap away.
    LaunchedEffect(pendingHome, onboarded) {
        if (!pendingHome || !onboarded) return@LaunchedEffect
        pendingHome = false
        screen = Screen.DESKTOP
    }
    val isHomeApp = remember(resumes) { com.trooplabs.trenchcoat.ui.HomeScreen.isDefault(context) }

    // New versions of Trenchcoat: looked for now and then (AppUpdate), and its
    // notification opens Settings, where the update is.
    LaunchedEffect(Unit) { com.trooplabs.trenchcoat.linux.AppUpdate.check(context, quiet = true) }
    LaunchedEffect(pendingAppUpdate) {
        if (!pendingAppUpdate) return@LaunchedEffect
        pendingAppUpdate = false
        screen = Screen.SETTINGS
    }
    // The updates notification opens Software on its Updates tab.
    var storeOnUpdates by remember { mutableStateOf(false) }
    LaunchedEffect(pendingUpdates) {
        if (!pendingUpdates) return@LaunchedEffect
        pendingUpdates = false
        storeOnUpdates = true
        screen = Screen.STORE
    }
    var storeQuery by remember { mutableStateOf("") }
    LaunchedEffect(screen) {
        if (screen != Screen.STORE) {
            storeOnUpdates = false
            storeQuery = ""
        }
    }

    // Shared from another app: copied into ~/From phone, then opened in the
    // Linux app the user picks (the ones whose menu entries say they open
    // that kind of file, the default first).
    var shareChoice by remember { mutableStateOf<Pair<List<String>, List<AppEntry>>?>(null) }
    suspend fun waitForDesktop() {
        val ready = java.io.File(vm.paths.sharedTmpDir, "linx-windows.log")
        val since = System.currentTimeMillis()
        while (!withContext(Dispatchers.IO) { ready.exists() } && System.currentTimeMillis() - since < 120_000) {
            delay(500)
        }
    }
    LaunchedEffect(pendingShare, state.isInstalled) {
        val share = pendingShare ?: return@LaunchedEffect
        if (!state.isInstalled) return@LaunchedEffect
        // Clearing it restarts this effect, so the work goes on in the
        // screen's scope.
        pendingShare = null
        scope.launch {
            val targets = withContext(Dispatchers.IO) { share.copyInto(context, vm.paths.root) }
            if (targets.isEmpty()) {
                android.widget.Toast.makeText(context, "That could not be opened in Linux", android.widget.Toast.LENGTH_SHORT).show()
                return@launch
            }
            val handlers = AppCatalog.parseInstalled(
                vm.guestCommand("/usr/bin/python3 /usr/local/lib/linx/linx-apps.py --handlers ${quote(targets.first())}", 60),
            )
            shareChoice = targets to handlers
        }
    }
    /** Files in the Linux home (and the phone's folders in it) whose names match. */
    suspend fun searchHome(q: String): List<String> {
        val pattern = q.replace(Regex("[*?\\[\\]\\\\]"), "")
        if (pattern.isBlank()) return emptyList()
        val out = vm.guestCommand(
            "find -L /root -maxdepth 4 -name '.*' -prune -o -iname ${quote("*$pattern*")} -print 2>/dev/null | head -n 12",
            30,
        )
        return out.lines().map { it.trim() }.filter { it.startsWith("/root/") }
    }

    /** A file found by the search: ask which Linux app opens it. */
    fun openFileInLinux(path: String) {
        scope.launch {
            val handlers = AppCatalog.parseInstalled(
                vm.guestCommand("/usr/bin/python3 /usr/local/lib/linx/linx-apps.py --handlers ${quote(path)}", 60),
            )
            shareChoice = listOf(path) to handlers
        }
    }

    fun openShared(targets: List<String>, command: List<String>, name: String) {
        shareChoice = null
        screen = Screen.DISPLAY
        opening = name
        scope.launch {
            waitForDesktop()
            launchOnDisplay(command + targets)
            opening = name
        }
    }
    shareChoice?.let { (targets, handlers) ->
        val what = targets.first().substringAfterLast('/')
        androidx.compose.material3.AlertDialog(
            onDismissRequest = { shareChoice = null },
            title = { Text("Open $what with") },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    if (handlers.isEmpty()) {
                        Text("No Linux app opens this kind of file yet. It is in the ${com.trooplabs.trenchcoat.ui.SHARED_FOLDER} folder in your home folder.")
                    }
                    handlers.forEach { app ->
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(10.dp))
                                .clickable {
                                    openShared(targets, listOf("/usr/bin/python3", "/usr/local/lib/linx/linx-apps.py", "--run", app.id), app.name)
                                }
                                .padding(vertical = 10.dp, horizontal = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            val icon = rememberAppIcon(vm.paths.root, app.iconPath)
                            if (icon != null) {
                                androidx.compose.foundation.Image(icon, contentDescription = null, modifier = Modifier.size(36.dp))
                            } else {
                                Box(Modifier.size(36.dp))
                            }
                            Spacer(Modifier.width(14.dp))
                            Text(app.name, fontSize = 16.sp)
                        }
                    }
                }
            },
            confirmButton = {
                if (!targets.first().contains("://")) {
                    androidx.compose.material3.TextButton(onClick = {
                        openShared(emptyList(), listOf("/usr/bin/thunar", "/root/${com.trooplabs.trenchcoat.ui.SHARED_FOLDER}"), "Files")
                    }) { Text("Show in Files") }
                }
            },
            dismissButton = {
                androidx.compose.material3.TextButton(onClick = { shareChoice = null }) { Text("Cancel") }
            },
        )
    }

    /** Show the Android soft keyboard so key events reach the VNC session. */
    fun showSoftKeyboard(view: android.view.View, ctx: android.content.Context) {
        keyboardWanted = true
        keyboardFocus.requestFocus()
        val imm = ContextCompat.getSystemService(ctx, InputMethodManager::class.java)
        imm?.showSoftInput(view, InputMethodManager.SHOW_IMPLICIT)
    }

    // Onboarding: the first time, or again from Settings. Ubuntu unpacks
    // behind it.
    val failed = state.installPhase == RootfsInstaller.Progress.Phase.FAILED
    if ((!onboarded && !failed) || screen == Screen.ONBOARDING) {
        val again = onboarded
        com.trooplabs.trenchcoat.ui.OnboardingScreen(
            initial = remember {
                val saved = try {
                    setupConf.takeIf { it.isFile }?.readText()
                } catch (_: Exception) {
                    null
                }
                saved?.let { com.trooplabs.trenchcoat.ui.SetupChoices.fromConf(it, desktopSize) }
                    ?: com.trooplabs.trenchcoat.ui.SetupChoices(desktopSize = desktopSize)
            },
            unpackFraction = if (state.isInstalled) null else state.installFraction,
            unpackDetail = state.installDetail,
            onStarted = { if (!state.isInstalled) vm.installUbuntu() },
            onFinish = {
                applyChoices(it)
                screen = Screen.DISPLAY
            },
            again = again,
            onCancel = {
                // Onboarding previews the accent it is showing; put it back.
                look?.let { showAccent(it.accent) }
                screen = Screen.SETTINGS
            },
        )
        return
    }

    // Unpacking Ubuntu failed (or onboarding is done and it is still going).
    if (!state.isInstalled) {
        SetupScreen(
            state = state,
            onInstall = { vm.installUbuntu() },
            onShareLog = { scope.launch { shareInstallLog(context, vm.paths.installLog) } },
        )
        return
    }

    when (screen) {
        // Shown above, before the rest.
        Screen.ONBOARDING -> {}

        Screen.DESKTOP -> {
            // Everything the desktop's menu has, read afresh each time, so
            // what was just installed is there; until the first read, the
            // apps that come with the image.
            LaunchedEffect(Unit) { vm.refreshInstalledApps() }
            val apps = remember(state.installedApps) {
                if (state.installedApps.isEmpty()) AppCatalog.builtin
                else state.installedApps + AppCatalog.device
            }
            UbuntuShell(
                running = appInFront && session.connected,
                tmpDir = vm.paths.sharedTmpDir,
                onOpenSettings = { screen = Screen.SETTINGS },
                apps = apps,
                homeMode = isHomeApp,
                iconRoot = vm.paths.root,
                onPin = { app ->
                    scope.launch {
                        val asked = pinShortcut(context, vm.paths.root, app)
                        if (!asked) {
                            android.widget.Toast.makeText(context, "This home screen does not take shortcuts", android.widget.Toast.LENGTH_SHORT).show()
                        }
                    }
                },
                wide = wide,
                onLaunchApp = { entry ->
                    when (entry.id) {
                        "store" -> screen = Screen.STORE
                        "gamepad" -> screen = Screen.GAMEPAD
                        "steam" -> DroidDeck.open(context)
                        "console" -> openConsole()
                        "browser" -> if (firefoxBinary.exists()) {
                            launchOnDisplay(listOf("firefox"))
                            screen = Screen.DISPLAY
                        } else {
                            screen = Screen.STORE
                        }
                        else -> {
                            // A Flathub app is ten or so more programs, which
                            // takes Linux past what Android allows an app
                            // while its child process restrictions are on:
                            // Android then closes the app, and often the
                            // desktop with it, as it starts. Said first.
                            if (entry.category == com.trooplabs.trenchcoat.ui.AppEntry.Category.FLATPAK &&
                                com.trooplabs.trenchcoat.linux.BackgroundLimits.childProcessesLimited(context)
                            ) {
                                limitWarning = entry
                            } else {
                                // Linux apps open as windows on the desktop, so
                                // go there to see them.
                                launchOnDisplay(entry.command, entry.name)
                                opening = entry.name
                                screen = Screen.DISPLAY
                            }
                        }
                    }
                },
                onOpenStore = { screen = Screen.STORE },
                onSearchStore = { q ->
                    storeQuery = q
                    screen = Screen.STORE
                },
                searchFiles = { q -> searchHome(q) },
                onOpenFile = { path -> openFileInLinux(path) },
                onBack = { screen = Screen.DISPLAY },
                // The backdrop runs under the system bars; the page is padded.
                modifier = Modifier
                    .systemBarsPadding(),
            )
        }

        Screen.TERMINAL -> {
            TerminalSurface(
                lines = terminalLines,
                onClose = {
                    vm.consolePty?.close()
                    vm.consolePty = null
                    screen = Screen.DISPLAY
                },
                onSend = { text ->
                    if (vm.consolePty?.isRunning != true) openConsole()
                    vm.consolePty?.write(text + "\n")
                },
            )
        }

        Screen.STORE -> {
            StoreScreen(
                initialQuery = storeQuery,
                showUpdates = storeOnUpdates,
                onUpdateCount = { com.trooplabs.trenchcoat.linux.Updates.notify(context, it) },
                runGuest = { cmd, timeout -> vm.guestCommand(cmd, timeout) },
                openApp = { command ->
                    launchOnDisplay(command)
                    screen = Screen.DISPLAY
                },
                onClose = { screen = Screen.DISPLAY },
                modifier = Modifier.systemBarsPadding(),
                tmpDir = vm.paths.sharedTmpDir,
                interests = look?.interests.orEmpty(),
                iconRoot = vm.paths.root,
            )
        }

        Screen.SETTINGS -> {
            LaunchedEffect(Unit) { vm.refreshSystemInfo() }
            SettingsScreen(
                page = settingsPage,
                onPage = { settingsPage = it },
                onPower = { powerAsked = true },
                systemInfo = com.trooplabs.trenchcoat.ui.systemInfo(state.guestInfo),
                desktopLayout = desktopLayout,
                onDesktopLayout = {
                    desktopLayout = it
                    prefs.edit().putString("desktop_layout", it.name).apply()
                },
                performance = performance,
                recommendedPerformance = remember { com.trooplabs.trenchcoat.ui.Performance.recommended(context) },
                memoryGb = remember { com.trooplabs.trenchcoat.ui.Performance.memoryGb(context) },
                onPerformance = {
                    performance = it
                    com.trooplabs.trenchcoat.ui.Performance.save(prefs, it)
                },
                desktopSize = desktopSize,
                onDesktopSize = {
                    desktopSize = it
                    prefs.edit().putString("desktop_size", it.name).apply()
                },
                fullScreen = fullScreen,
                onFullScreen = {
                    fullScreen = it
                    prefs.edit().putBoolean("full_screen", it).apply()
                },
                browserInstalled = browserInstalled ?: firefoxBinary.exists(),
                browserBusy = browserBusy,
                browserNote = browserNote,
                onInstallBrowser = { scope.launch { runSetup() } },
                onSetUpAgain = { screen = Screen.ONBOARDING },
                look = look,
                onLook = {
                    // Picking a look by hand stops following the phone.
                    matchPhone = false
                    prefs.edit().putBoolean("match_phone", false).apply()
                    changeLook(it)
                },
                matchPhone = matchPhone,
                onMatchPhone = { on ->
                    matchPhone = on
                    prefs.edit().putBoolean("match_phone", on).apply()
                },
                snapshotNote = snapshotNote,
                snapshotBusy = snapshotBusy,
                onBackup = {
                    val day = java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.US).format(java.util.Date())
                    backupPicker.launch("trenchcoat-$day.tar.zst")
                },
                onRestore = { restorePicker.launch(arrayOf("*/*")) },
                childProcessesLimited = remember(resumes) { com.trooplabs.trenchcoat.linux.BackgroundLimits.childProcessesLimited(context) },
                canTurnOffChildLimits = com.trooplabs.trenchcoat.linux.BackgroundLimits.canTurnOffInSettings,
                batteryRestricted = remember(resumes) { com.trooplabs.trenchcoat.linux.BackgroundLimits.batteryRestricted(context) },
                onOpenDeveloperOptions = { com.trooplabs.trenchcoat.linux.BackgroundLimits.openDeveloperOptions(context) },
                isHomeApp = isHomeApp,
                onHomeApp = { on ->
                    val activity = context as? android.app.Activity
                    if (on && activity != null) com.trooplabs.trenchcoat.ui.HomeScreen.ask(activity)
                    else com.trooplabs.trenchcoat.ui.HomeScreen.stop(context)
                },
                onAskBattery = { com.trooplabs.trenchcoat.linux.BackgroundLimits.askForBattery(context) },
                weeklyFolder = autoFolder?.let { uri ->
                    android.provider.DocumentsContract.getTreeDocumentId(uri).substringAfter(':').ifBlank { "the folder you chose" }
                },
                onWeekly = { on -> if (on) folderPicker.launch(null) else stopAutoSnapshots() },
                storageAllowed = storageAllowed,
                onAllowStorage = { askForStorage() },
                versionName = BuildConfig.VERSION_NAME,
                ubuntuVersion = state.guestInfo.prettyName,
                onClose = { screen = Screen.DISPLAY },
                modifier = Modifier.systemBarsPadding(),
            )
        }

        Screen.GAMEPAD -> {
            // The gamepad is an overlay on the desktop now.
            LaunchedEffect(Unit) {
                gamepadShown = true
                screen = Screen.DISPLAY
            }
        }

        Screen.DISPLAY -> {
            DisposableEffect(Unit) {
                keyTarget(session)
                onDispose { keyTarget(null) }
            }
            // A tap on a text field brings up the keyboard, as in a phone
            // app. X has no "a text field has focus" signal, but the pointer
            // turns into a text cursor over one: linx-windows.py writes the
            // cursor's name to /tmp/linx-cursor whenever it changes.
            val tapView = LocalView.current
            val cursorFile = remember { java.io.File(vm.paths.sharedTmpDir, "linx-cursor") }
            DisposableEffect(session, docked) {
                session.onTapped = if (docked) null else ({
                    scope.launch {
                        // Long enough for the click to land and the cursor to change.
                        delay(250)
                        val name = withContext(Dispatchers.IO) {
                            try {
                                cursorFile.readText().trim()
                            } catch (_: Exception) {
                                ""
                            }
                        }
                        if (name in TEXT_CURSORS) showSoftKeyboard(tapView, context)
                    }
                })
                onDispose { session.onTapped = null }
            }
            // An invisible text field that captures key events for the VNC
            // session. It is shown behind the display so it never blocks
            // touch, but it can receive focus when the keyboard button is
            // pressed.
            val view = LocalView.current
            val actions = DisplayActions(
                onShowLauncher = { screen = Screen.DESKTOP },
                onOpenTerminal = { launchOnDisplay(listOf("/usr/bin/xfce4-terminal")) },
                onOpenFiles = { launchOnDisplay(listOf("/usr/bin/thunar")) },
                onOpenStore = { screen = Screen.STORE },
                onOpenGamepad = { gamepadShown = true },
                onShowKeyboard = { showSoftKeyboard(view, context) },
                onReconnect = { session.retry() },
                onUseMonitor = if (externalDisplay != null && !docked) ({ preferMonitor = true }) else null,
                onOpenBrowser = {
                    if (firefoxBinary.exists()) {
                        launchOnDisplay(listOf("firefox"))
                    } else if (!browserBusy) {
                        scope.launch { runSetup() }
                    }
                },
                onOpenSettings = { screen = Screen.SETTINGS },
                onPower = { powerAsked = true },
                tmpDir = vm.paths.sharedTmpDir,
                browserNote = browserNote,
                setup = setupStatus,
                onRetrySetup = { if (!browserBusy) scope.launch { runSetup() } },
                onShareSetupLog = { scope.launch { shareSetupLog(context, vm.paths.sharedTmpDir) } },
                onDismissSetup = { setupStatus = null; browserNote = null },
                onQuickSettings = { com.trooplabs.trenchcoat.display.PhoneExtras.quickShown = true },
                onScreenshot = { scope.launch { delay(400); takeScreenshot() } },
                onLock = { com.trooplabs.trenchcoat.display.PhoneExtras.locked = true },
                opening = opening,
            )
            Box(Modifier.fillMaxSize().background(Color.Black)) {
                // Whatever the soft keyboard commits is typed into X and
                // the field is left empty again.
                androidx.compose.foundation.text.BasicTextField(
                    value = "",
                    onValueChange = { typed -> if (typed.isNotEmpty()) session.type(typed) },
                    modifier = Modifier
                        .focusProperties { canFocus = keyboardWanted }
                        .focusRequester(keyboardFocus)
                        .size(1.dp),
                    textStyle = androidx.compose.ui.text.TextStyle(color = Color.Transparent),
                    keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(
                        autoCorrectEnabled = false,
                        keyboardType = androidx.compose.ui.text.input.KeyboardType.Password,
                    ),
                )
                val insets = Modifier.windowInsetsPadding(
                    WindowInsets.systemBars.union(WindowInsets.displayCutout),
                )
                if (docked) {
                    TrackpadScreen(
                        session = session,
                        actions = actions,
                        onShowOnPhone = { preferMonitor = false },
                        modifier = insets,
                    )
                    com.trooplabs.trenchcoat.display.SetupBanner(
                        setupStatus,
                        actions.onRetrySetup,
                        insets.align(Alignment.TopCenter),
                        actions.onShareSetupLog,
                        actions.onDismissSetup,
                    )
                    // Docked, the game is on the monitor and the phone is
                    // the controller: the pad takes the whole screen.
                    if (gamepadShown) {
                        GamepadOverlay(vm, session, landscape, overGame = false, onClose = { gamepadShown = false }, modifier = insets)
                    }
                } else {
                    DisplayScreen(
                        session = session,
                        actions = actions,
                        onCanvasSize = { canvasSize = it },
                        modifier = insets,
                        overlay = {
                            if (gamepadShown) {
                                GamepadOverlay(vm, session, landscape, overGame = true, onClose = { gamepadShown = false })
                            }
                        },
                    )
                    com.trooplabs.trenchcoat.display.NightLightOverlay()
                }
                QuickSettingsPanel(onScreenshot = actions.onScreenshot, modifier = insets)
                com.trooplabs.trenchcoat.display.LockOverlay(onMonitor = false)
            }
        }
    }
}

/** The size and UI scale the X screen should have. */
private data class DisplayTarget(val width: Int, val height: Int, val scale: Int)

/**
 * The X screen for a drawing area of [size] pixels.
 *
 * The desktop is laid out in pixels - the panel is 30 pixels tall, the
 * fonts are 10 points - so at the native resolution of a modern handset
 * (1440x3120) it would be far too small to tap. On a phone the X screen is
 * therefore a normal desktop screen with the phone's shape (short side 900
 * pixels by default, see DesktopSize) with everything doubled (scale 2),
 * and the phone scales it to fit.
 *
 * A monitor gets its own resolution at scale 1, a plain desktop; a tablet
 * (or a large window) one pixel per dp, also at scale 1. Either is capped
 * at about 1080p worth of pixels: every pixel is streamed and decoded, and
 * more of them only makes the desktop slower.
 */
private fun displayTargetFor(
    size: androidx.compose.ui.unit.IntSize,
    density: Float,
    monitor: Boolean,
    /** The phone's short side in X pixels (the Settings' desktop size). */
    phoneShortSide: Int,
): DisplayTarget {
    // Round to even numbers: X servers are happier with them.
    fun even(v: Float) = maxOf(2, (v.toInt() / 2) * 2)
    val w = size.width.toFloat().coerceAtLeast(1f)
    val h = size.height.toFloat().coerceAtLeast(1f)
    if (monitor || minOf(w, h) / density >= 600f) {
        val dw = if (monitor) w else w / density
        val dh = if (monitor) h else h / density
        val fit = minOf(1f, kotlin.math.sqrt(1920f * 1200f / (dw * dh)))
        return DisplayTarget(even(dw * fit), even(dh * fit), 1)
    }
    val short = minOf(w, h)
    val fit = if (short > phoneShortSide) phoneShortSide / short else 1f
    return DisplayTarget(even(w * fit), even(h * fit), 2)
}

private fun quote(s: String): String = "'" + s.replace("'", "'\\''") + "'"


