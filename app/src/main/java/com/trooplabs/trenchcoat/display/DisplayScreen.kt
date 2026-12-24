package com.trooplabs.trenchcoat.display

import android.view.KeyEvent
import androidx.compose.animation.togetherWith
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Apps
import androidx.compose.material.icons.filled.Cast
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.Gamepad
import androidx.compose.material.icons.filled.Keyboard
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.ShoppingBag
import androidx.compose.material.icons.filled.Terminal
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.PointerButtons
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.PointerType
import androidx.compose.ui.input.pointer.isPrimaryPressed
import androidx.compose.ui.input.pointer.isSecondaryPressed
import androidx.compose.ui.input.pointer.isTertiaryPressed
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.trooplabs.trenchcoat.linux.BackgroundLimits
import com.trooplabs.trenchcoat.ui.theme.UbuntuPalette
import kotlinx.coroutines.delay
import kotlin.math.abs
import kotlin.math.roundToInt

/** What the display's toolbar can do. */
class DisplayActions(
    val onShowLauncher: () -> Unit = {},
    val onOpenTerminal: () -> Unit = {},
    val onOpenFiles: () -> Unit = {},
    val onOpenStore: () -> Unit = {},
    val onOpenGamepad: () -> Unit = {},
    val onShowKeyboard: () -> Unit = {},
    val onReconnect: () -> Unit = {},
    /** Move the desktop to the external monitor; null when there is none. */
    val onUseMonitor: (() -> Unit)? = null,
    val onOpenBrowser: () -> Unit = {},
    val onOpenSettings: () -> Unit = {},
    /** Turn Linux off, or restart it (the menu's Power). */
    val onPower: () -> Unit = {},
    /** Linux's /tmp, where the list of its open windows is (LinuxWindows). */
    val tmpDir: java.io.File? = null,
    /** What is happening with the browser, e.g. "Installing Firefox…"; null when it is ready. */
    val browserNote: String? = null,
    /** The apps chosen at setup installing; null when there is nothing to show. */
    val setup: SetupStatus? = null,
    val onRetrySetup: () -> Unit = {},
    val onShareSetupLog: (() -> Unit)? = null,
    val onDismissSetup: (() -> Unit)? = null,
    val onQuickSettings: () -> Unit = {},
    val onScreenshot: () -> Unit = {},
    val onLock: () -> Unit = {},
    /** An app started from the launcher whose window has not appeared yet. */
    val opening: String? = null,
)

/**
 * The Linux display: an X11 desktop running inside the Ubuntu container,
 * streamed to the phone over the RFB protocol.
 *
 * The desktop takes the whole screen. Everything that belongs to the app
 * rather than to Linux - the app grid, the store, the keyboard, settings -
 * sits behind one small floating button, which opens a side menu.
 */
@Composable
fun DisplayScreen(
    session: DisplaySession,
    actions: DisplayActions,
    /** Reports the size, in pixels, of the area the desktop is drawn in. */
    onCanvasSize: (IntSize) -> Unit = {},
    modifier: Modifier = Modifier,
    /** Drawn over the desktop, e.g. the gamepad; touches it leaves alone reach the desktop. */
    overlay: @Composable () -> Unit = {},
) {
    androidx.compose.runtime.DisposableEffect(Unit) { onDispose { MenuPlace.open = false } }
    Box(modifier.fillMaxSize().background(Color.Black)) {
        DesktopSurface(
            session = session,
            onCanvasSize = onCanvasSize,
            modifier = Modifier.fillMaxSize(),
            showHint = true,
        )
        overlay()
        SetupBanner(actions.setup, actions.onRetrySetup, Modifier.align(Alignment.TopCenter), actions.onShareSetupLog, actions.onDismissSetup)
        OpeningPill(actions.opening, Modifier.align(Alignment.BottomCenter).padding(bottom = 72.dp))
        MenuHandle(connected = session.connected, onClick = { MenuPlace.open = true })
        DesktopMenu(
            open = MenuPlace.open,
            connected = session.connected,
            actions = actions,
            onDismiss = { MenuPlace.open = false },
        )
    }
}

/**
 * The desktop itself, scaled to fit, with touch and mouse input; or the
 * "starting" panel while there is no picture yet. The phone's screen and an
 * external monitor both show it.
 */
@Composable
fun DesktopSurface(
    session: DisplaySession,
    onCanvasSize: (IntSize) -> Unit,
    modifier: Modifier = Modifier,
    showHint: Boolean = false,
) {
    // The gesture hint is shown once per run, not every time the desktop
    // comes back from another screen.
    var hintVisible by remember { mutableStateOf(showHint && !hintShown) }
    LaunchedEffect(session.connected) {
        if (session.connected && hintVisible) {
            hintShown = true
            delay(6000)
            hintVisible = false
        }
    }

    BoxWithConstraints(
        modifier = modifier.background(Color.Black),
        contentAlignment = Alignment.Center,
    ) {
        val canvasW = constraints.maxWidth
        val canvasH = constraints.maxHeight
        LaunchedEffect(canvasW, canvasH) { onCanvasSize(IntSize(canvasW, canvasH)) }

        val bmp = session.bitmap
        // Connected, but the new bitmap is still black until the first frame.
        val hasFrame by remember(session) { androidx.compose.runtime.derivedStateOf { session.frames > 0 } }
        if (session.connecting || !session.connected || bmp == null || !hasFrame) {
            ConnectingPanel(
                connecting = session.connecting || (session.connected && !hasFrame),
                attempt = session.attempt,
                stopped = session.stopped,
                onRetry = { session.retry() },
            )
            return@BoxWithConstraints
        }

        if (canvasW <= 0 || canvasH <= 0) return@BoxWithConstraints

        // Fit the framebuffer into the space that is actually available,
        // centred, and keep the mapping so input lands on the right pixel.
        // After a resize the two shapes match and the picture fills it.
        val boxW = canvasW.toFloat()
        val boxH = canvasH.toFloat()
        val scale = minOf(boxW / bmp.width, boxH / bmp.height).coerceAtLeast(0.001f)
        val dstW = (bmp.width * scale).toInt()
        val dstH = (bmp.height * scale).toInt()
        val origin = Offset((boxW - dstW) / 2f, (boxH - dstH) / 2f)
        val imageBitmap = remember(bmp) { bmp.asImageBitmap() }

        fun fbX(p: Offset) = ((p.x - origin.x) / scale).toInt().coerceIn(0, bmp.width - 1)
        fun fbY(p: Offset) = ((p.y - origin.y) / scale).toInt().coerceIn(0, bmp.height - 1)

        // Set while a mouse is in use, so the touch gestures leave its
        // events alone.
        var mouse by remember { mutableStateOf(false) }
        val touchMode = TouchInput.mode

        Canvas(
            modifier = Modifier
                .fillMaxSize()
                .pointerInput(bmp.width, bmp.height, scale, touchMode) {
                    // A mouse (or a touchpad acting as one) is a real
                    // pointer: it moves without a button, has several
                    // buttons and a wheel, so it maps straight onto X.
                    awaitPointerEventScope {
                        while (true) {
                            val event = awaitPointerEvent(PointerEventPass.Initial)
                            val change = event.changes.firstOrNull { it.pressed } ?: event.changes.firstOrNull() ?: continue
                            val pen = change.type == PointerType.Stylus || change.type == PointerType.Eraser
                            mouse = change.type == PointerType.Mouse || (pen && touchMode == TouchMode.STYLUS)
                            if (!mouse) {
                                // Stylus mode: one finger alone does nothing
                                // (a hand resting on the screen); two scroll.
                                if (touchMode == TouchMode.STYLUS && event.changes.count { it.pressed } == 1) {
                                    change.consume()
                                }
                                continue
                            }
                            if (pen) {
                                // Hovering points; touching clicks (or right-
                                // clicks with the pen's button held).
                                val side = event.buttons.isSecondaryPressed || event.buttons.isTertiaryPressed
                                val mask = if (!change.pressed) 0 else if (side) 4 else 1
                                session.pointer(fbX(change.position), fbY(change.position), mask)
                                event.changes.forEach { it.consume() }
                                continue
                            }
                            val x = fbX(change.position)
                            val y = fbY(change.position)
                            if (event.type == PointerEventType.Scroll) {
                                val dy = change.scrollDelta.y
                                val steps = maxOf(1, abs(dy).roundToInt())
                                // Down the screen is negative for X's wheel.
                                if (dy != 0f) session.scroll(x, y, if (dy > 0) -steps else steps)
                            } else {
                                session.pointer(x, y, buttonMask(event.buttons))
                            }
                            event.changes.forEach { it.consume() }
                        }
                    }
                }
                .pointerInput(bmp.width, bmp.height, scale) {
                    // Two fingers scrolling runs before single-finger drag so
                    // two-finger scrolls do not trigger a left-button drag.
                    awaitEachGesture {
                        awaitFirstDown(requireUnconsumed = false)
                        var travelled = 0f
                        var last = 0f
                        do {
                            val event = awaitPointerEvent()
                            val pressed = event.changes.filter { it.pressed }
                            if (pressed.size >= 2) {
                                val centre = (pressed[0].position + pressed[1].position) / 2f
                                if (last != 0f) {
                                    // Fingers moving up push the content up
                                    // (the wheel turning down), as on a phone.
                                    travelled += centre.y - last
                                    val steps = (travelled / 24f).toInt()
                                    if (steps != 0) {
                                        travelled -= steps * 24f
                                        session.scroll(fbX(centre), fbY(centre), steps)
                                    }
                                }
                                last = centre.y
                                event.changes.forEach { it.consume() }
                            } else {
                                last = 0f
                            }
                        } while (event.changes.any { it.pressed })
                    }
                }
                .then(if (touchMode != TouchMode.TOUCH) Modifier else Modifier.pointerInput(bmp.width, bmp.height, scale) {
                    detectTapGestures(
                        onTap = { p ->
                            if (mouse) return@detectTapGestures
                            // A tap is a left click.
                            session.pointer(fbX(p), fbY(p), 0)
                            session.pointer(fbX(p), fbY(p), 1)
                            session.pointer(fbX(p), fbY(p), 0)
                            session.onTapped?.invoke()
                        },
                        onDoubleTap = { p ->
                            if (mouse) return@detectTapGestures
                            val x = fbX(p)
                            val y = fbY(p)
                            repeat(2) {
                                session.pointer(x, y, 1)
                                session.pointer(x, y, 0)
                            }
                        },
                        onLongPress = { p ->
                            if (mouse) return@detectTapGestures
                            // Long press sends a right click.
                            session.pointer(fbX(p), fbY(p), 4)
                            session.pointer(fbX(p), fbY(p), 0)
                        },
                    )
                })
                .then(if (touchMode != TouchMode.TOUCH) Modifier else Modifier.pointerInput(bmp.width, bmp.height, scale) {
                    var last = Offset.Zero
                    var dragging = false
                    detectDragGestures(
                        onDragStart = { p ->
                            dragging = !mouse
                            if (!dragging) return@detectDragGestures
                            last = p
                            session.pointer(fbX(p), fbY(p), 0)
                            session.pointer(fbX(p), fbY(p), 1)
                        },
                        onDrag = { change, _ ->
                            if (!dragging) return@detectDragGestures
                            last = change.position
                            session.pointer(fbX(last), fbY(last), 1)
                        },
                        // Release where the finger was lifted, not at the
                        // corner of the screen.
                        onDragEnd = { if (dragging) session.pointer(fbX(last), fbY(last), 0) },
                        onDragCancel = { if (dragging) session.pointer(fbX(last), fbY(last), 0) },
                    )
                })
                .then(if (touchMode != TouchMode.TRACKPAD) Modifier else Modifier.pointerInput(bmp.width, bmp.height, scale) {
                    trackpad(session, scale, viewConfiguration.touchSlop)
                }),
        ) {
            // Reading `frames` redraws the canvas when new pixels arrive.
            @Suppress("UNUSED_EXPRESSION")
            session.frames
            synchronized(bmp) {
                drawImage(
                    image = imageBitmap,
                    dstOffset = IntOffset(origin.x.toInt(), origin.y.toInt()),
                    dstSize = IntSize(dstW, dstH),
                    filterQuality = FilterQuality.Medium,
                )
            }
        }

        androidx.compose.animation.AnimatedVisibility(
            visible = hintVisible,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(bottom = 20.dp),
        ) {
            Text(
                TouchInput.mode.hint,
                color = Color.White,
                fontSize = 12.sp,
                textAlign = TextAlign.Center,
                modifier = Modifier
                    .clip(RoundedCornerShape(50))
                    .background(Color.Black.copy(alpha = 0.7f))
                    .clickable { hintVisible = false }
                    .padding(horizontal = 14.dp, vertical = 8.dp),
            )
        }
    }
}

/**
 * Trackpad mode: the screen is a laptop's trackpad, as in Chrome Remote
 * Desktop. One finger sliding moves the pointer (faster the faster it
 * slides); a tap clicks where the pointer is; a two-finger tap, or holding
 * still, right-clicks; a double tap whose second touch slides drags with
 * the button held. Two fingers moving scroll (the scroll handler).
 */
private suspend fun androidx.compose.ui.input.pointer.PointerInputScope.trackpad(
    session: DisplaySession,
    scale: Float,
    slop: Float,
) {
    var lastTapUp = 0L
    var restX = 0f
    var restY = 0f
    awaitEachGesture {
        val down = awaitFirstDown(requireUnconsumed = false)
        if (down.type == PointerType.Mouse) return@awaitEachGesture
        val start = down.uptimeMillis
        // The second touch of a double tap, soon after the first: a drag.
        val dragging = start - lastTapUp < 300
        if (dragging) session.movePointer(0, 0, 1)
        var last = down.position
        var travelled = 0f
        var most = 1
        var end = start
        do {
            val event = awaitPointerEvent()
            val pressed = event.changes.filter { it.pressed }
            most = maxOf(most, pressed.size)
            end = event.changes.maxOf { it.uptimeMillis }
            if (pressed.size >= 2) {
                travelled += pressed.maxOf { (it.position - it.previousPosition).getDistance() }
            } else if (pressed.size == 1 && most == 1) {
                val p = pressed[0].position
                val d = p - last
                last = p
                val dist = d.getDistance()
                travelled += dist
                // Slow moves are exact, fast ones cross the screen.
                val gain = (1f + dist / 24f).coerceAtMost(2.75f) / scale
                restX += d.x * gain
                restY += d.y * gain
                val dx = restX.toInt()
                val dy = restY.toInt()
                if (dx != 0 || dy != 0) {
                    restX -= dx
                    restY -= dy
                    session.movePointer(dx, dy, if (dragging) 1 else 0)
                }
                pressed[0].consume()
            }
        } while (event.changes.any { it.pressed })
        val held = end - start
        val still = travelled < slop
        when {
            dragging -> session.movePointer(0, 0, 0)
            most >= 2 && still && held < 350 -> {
                session.movePointer(0, 0, 4)
                session.movePointer(0, 0, 0)
            }
            most == 1 && still && held >= 550 -> {
                session.movePointer(0, 0, 4)
                session.movePointer(0, 0, 0)
            }
            most == 1 && still -> {
                session.movePointer(0, 0, 1)
                session.movePointer(0, 0, 0)
                session.onTapped?.invoke()
                lastTapUp = end
            }
        }
    }
}

/** Whether the gesture hint has been shown in this run of the app. */
private var hintShown = false

/** The RFB button mask for the mouse buttons that are down. */
fun buttonMask(buttons: PointerButtons): Int =
    (if (buttons.isPrimaryPressed) 1 else 0) or
        (if (buttons.isTertiaryPressed) 2 else 0) or
        (if (buttons.isSecondaryPressed) 4 else 0)

@Composable
fun StatusDot(connected: Boolean) {
    Box(
        Modifier
            .size(8.dp)
            .clip(CircleShape)
            .background(if (connected) UbuntuPalette.Success else UbuntuPalette.Warning),
    )
}

@Composable
fun MenuEntry(label: String, icon: ImageVector, onClick: () -> Unit) {
    DropdownMenuItem(
        text = { Text(label) },
        leadingIcon = { Icon(icon, contentDescription = null) },
        onClick = onClick,
    )
}

/** Things worth knowing, shown one at a time while the desktop starts. */
private val STARTUP_TIPS = listOf(
    "Tip: plug in a USB-C monitor for a full-size desktop",
    "Tip: on a monitor, the phone becomes the trackpad",
    "Tip: a Bluetooth mouse and keyboard work as on a PC",
    "Tip: the Software store has thousands of apps",
    "Tip: click the battery or Wi-Fi icon for quick settings",
    "Tip: Super+L locks the desktop",
    "Tip: Print Screen saves a screenshot to your Pictures",
)

/** Shown while the X server and the desktop are still starting. */
@Composable
private fun ConnectingPanel(
    connecting: Boolean,
    attempt: Int,
    stopped: Boolean,
    onRetry: () -> Unit,
) {
    // Whether Android's limit on an app's programs may be what closed it.
    val context = androidx.compose.ui.platform.LocalContext.current
    var limited by remember { mutableStateOf(false) }
    LaunchedEffect(connecting) {
        if (!connecting) {
            limited = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                BackgroundLimits.childProcessesLimited(context)
            }
        }
    }
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        com.trooplabs.trenchcoat.ui.AuroraBackground(UbuntuPalette.UbuntuOrange)
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            modifier = Modifier.padding(horizontal = 32.dp),
        ) {
            com.trooplabs.trenchcoat.ui.AnimatedLogo(64.dp, UbuntuPalette.UbuntuOrange, spinning = connecting)
            Spacer(Modifier.height(24.dp))
            Text(
                when {
                    connecting -> "Starting the desktop"
                    stopped -> "The desktop stopped"
                    else -> "The desktop did not start"
                },
                color = Color.White,
                fontSize = 18.sp,
                fontWeight = FontWeight.Medium,
            )
            Spacer(Modifier.height(8.dp))
            Text(
                when {
                    connecting && attempt < 15 -> "Starting the X server and the panel…"
                    connecting -> "This is taking longer than usual…"
                    limited && BackgroundLimits.canTurnOffInSettings ->
                        "Android limits how many programs an app may run, and probably closed it. To stop that, " +
                            "turn on “Disable child process restrictions” in Developer options."
                    limited -> "Android limits how many programs an app may run, and probably closed it."
                    stopped -> "Linux programs that were open have closed. Your saved files are still there."
                    else -> "It took too long to answer."
                },
                color = Color.White.copy(alpha = 0.7f),
                fontSize = 13.sp,
                textAlign = TextAlign.Center,
            )
            if (connecting) {
                Spacer(Modifier.height(36.dp))
                androidx.compose.animation.AnimatedContent(
                    targetState = (attempt / 4) % STARTUP_TIPS.size,
                    transitionSpec = {
                        (androidx.compose.animation.fadeIn(androidx.compose.animation.core.tween(500)) +
                            androidx.compose.animation.slideInVertically { it / 2 }) togetherWith
                            androidx.compose.animation.fadeOut(androidx.compose.animation.core.tween(300))
                    },
                    label = "tip",
                ) { i ->
                    Text(
                        STARTUP_TIPS[i],
                        color = Color.White.copy(alpha = 0.6f),
                        fontSize = 13.sp,
                        textAlign = TextAlign.Center,
                    )
                }
            }
            if (!connecting) {
                Spacer(Modifier.height(20.dp))
                Text(
                    "Try again",
                    color = Color.White,
                    fontWeight = FontWeight.Medium,
                    modifier = Modifier
                        .clip(RoundedCornerShape(50))
                        .background(UbuntuPalette.UbuntuOrange)
                        .clickable(onClick = onRetry)
                        .padding(horizontal = 24.dp, vertical = 10.dp),
                )
                if (limited && BackgroundLimits.canTurnOffInSettings) {
                    Spacer(Modifier.height(8.dp))
                    Text(
                        "Open Developer options",
                        color = Color.White,
                        fontSize = 14.sp,
                        modifier = Modifier
                            .clip(RoundedCornerShape(50))
                            .clickable { BackgroundLimits.openDeveloperOptions(context) }
                            .padding(horizontal = 24.dp, vertical = 12.dp),
                    )
                }
            }
        }
    }
}

/**
 * Map an Android key event to an X11 keysym.
 *
 * Covers the keys of a full PC keyboard, so a USB or Bluetooth keyboard
 * works in Linux applications as it would on a desktop.
 */
fun androidKeyToX11(keyCode: Int): Int? = when (keyCode) {
    KeyEvent.KEYCODE_ENTER -> 0xFF0D
    KeyEvent.KEYCODE_DEL -> 0xFF08
    KeyEvent.KEYCODE_FORWARD_DEL -> 0xFFFF
    KeyEvent.KEYCODE_TAB -> 0xFF09
    KeyEvent.KEYCODE_ESCAPE -> 0xFF1B
    KeyEvent.KEYCODE_SPACE -> 0x0020
    KeyEvent.KEYCODE_DPAD_LEFT -> 0xFF51
    KeyEvent.KEYCODE_DPAD_RIGHT -> 0xFF53
    KeyEvent.KEYCODE_DPAD_UP -> 0xFF52
    KeyEvent.KEYCODE_DPAD_DOWN -> 0xFF54
    KeyEvent.KEYCODE_CTRL_LEFT -> 0xFFE3
    KeyEvent.KEYCODE_CTRL_RIGHT -> 0xFFE4
    KeyEvent.KEYCODE_SHIFT_LEFT -> 0xFFE1
    KeyEvent.KEYCODE_SHIFT_RIGHT -> 0xFFE2
    KeyEvent.KEYCODE_ALT_LEFT -> 0xFFE9
    KeyEvent.KEYCODE_ALT_RIGHT -> 0xFFEA
    // The Windows key: XFCE opens its menu with Super.
    KeyEvent.KEYCODE_META_LEFT -> 0xFFEB
    KeyEvent.KEYCODE_META_RIGHT -> 0xFFEC
    KeyEvent.KEYCODE_CAPS_LOCK -> 0xFFE5
    KeyEvent.KEYCODE_NUM_LOCK -> 0xFF7F
    KeyEvent.KEYCODE_SCROLL_LOCK -> 0xFF14
    KeyEvent.KEYCODE_MENU -> 0xFF67
    KeyEvent.KEYCODE_INSERT -> 0xFF63
    KeyEvent.KEYCODE_SYSRQ -> 0xFF61
    KeyEvent.KEYCODE_BREAK -> 0xFF13
    KeyEvent.KEYCODE_MOVE_HOME -> 0xFF50
    KeyEvent.KEYCODE_MOVE_END -> 0xFF57
    KeyEvent.KEYCODE_PAGE_UP -> 0xFF55
    KeyEvent.KEYCODE_PAGE_DOWN -> 0xFF56
    in KeyEvent.KEYCODE_F1..KeyEvent.KEYCODE_F12 -> 0xFFBE + (keyCode - KeyEvent.KEYCODE_F1)
    in KeyEvent.KEYCODE_NUMPAD_0..KeyEvent.KEYCODE_NUMPAD_9 -> 0xFFB0 + (keyCode - KeyEvent.KEYCODE_NUMPAD_0)
    KeyEvent.KEYCODE_NUMPAD_ENTER -> 0xFF8D
    KeyEvent.KEYCODE_NUMPAD_ADD -> 0xFFAB
    KeyEvent.KEYCODE_NUMPAD_SUBTRACT -> 0xFFAD
    KeyEvent.KEYCODE_NUMPAD_MULTIPLY -> 0xFFAA
    KeyEvent.KEYCODE_NUMPAD_DIVIDE -> 0xFFAF
    KeyEvent.KEYCODE_NUMPAD_DOT -> 0xFFAE
    else -> keyEventToUnicode(keyCode)?.code
}

private fun keyEventToUnicode(keyCode: Int): Char? {
    if (keyCode in KeyEvent.KEYCODE_0..KeyEvent.KEYCODE_9) {
        return '0' + (keyCode - KeyEvent.KEYCODE_0)
    }
    if (keyCode in KeyEvent.KEYCODE_A..KeyEvent.KEYCODE_Z) {
        // X11 keysyms for Latin letters are their lower-case code points;
        // the server applies Shift itself.
        return 'a' + (keyCode - KeyEvent.KEYCODE_A)
    }
    return when (keyCode) {
        KeyEvent.KEYCODE_MINUS -> '-'
        KeyEvent.KEYCODE_EQUALS -> '='
        KeyEvent.KEYCODE_PERIOD -> '.'
        KeyEvent.KEYCODE_COMMA -> ','
        KeyEvent.KEYCODE_SLASH -> '/'
        KeyEvent.KEYCODE_BACKSLASH -> '\\'
        KeyEvent.KEYCODE_SEMICOLON -> ';'
        KeyEvent.KEYCODE_APOSTROPHE -> '\''
        KeyEvent.KEYCODE_GRAVE -> '`'
        KeyEvent.KEYCODE_LEFT_BRACKET -> '['
        KeyEvent.KEYCODE_RIGHT_BRACKET -> ']'
        KeyEvent.KEYCODE_AT -> '@'
        KeyEvent.KEYCODE_POUND -> '#'
        KeyEvent.KEYCODE_STAR -> '*'
        KeyEvent.KEYCODE_PLUS -> '+'
        else -> null
    }
}
