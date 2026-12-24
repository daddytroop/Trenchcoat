package com.trooplabs.trenchcoat.display

import android.content.Context
import android.graphics.BitmapFactory
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Apps
import androidx.compose.material.icons.filled.Cast
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.Gamepad
import androidx.compose.material.icons.filled.Keyboard
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Menu
import androidx.compose.material.icons.filled.PowerSettingsNew
import androidx.compose.material.icons.filled.Public
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Screenshot
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.ShoppingBag
import androidx.compose.material.icons.filled.Terminal
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.trooplabs.trenchcoat.linux.LinuxWindow
import com.trooplabs.trenchcoat.linux.LinuxWindows
import com.trooplabs.trenchcoat.ui.IconBadge
import com.trooplabs.trenchcoat.ui.Segmented
import com.trooplabs.trenchcoat.ui.Ui
import com.trooplabs.trenchcoat.ui.UbuntuLogo
import com.trooplabs.trenchcoat.ui.pressable
import com.trooplabs.trenchcoat.ui.theme.UbuntuPalette
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.roundToInt

/**
 * Where the menu's button sits: which side, and how far down (0 to 1). Kept,
 * so it stays where it was put. [open] is here too, for the back button.
 */
object MenuPlace {
    var open by mutableStateOf(false)
    var left by mutableStateOf(false)
        private set
    var down by mutableFloatStateOf(0.33f)
        private set

    fun load(context: Context) {
        val prefs = context.getSharedPreferences("settings", Context.MODE_PRIVATE)
        left = prefs.getBoolean("menu_left", false)
        down = prefs.getFloat("menu_down", 0.33f)
    }

    fun put(context: Context, left: Boolean, down: Float) {
        this.left = left
        this.down = down
        context.getSharedPreferences("settings", Context.MODE_PRIVATE).edit()
            .putBoolean("menu_left", left).putFloat("menu_down", down).apply()
    }
}

/**
 * The small button that opens the app's menu, floating over the desktop at
 * one edge. It can be dragged up and down and to the other side, out of the
 * way of whatever is underneath, and fades while it is not being used.
 */
@Composable
fun MenuHandle(connected: Boolean, onClick: () -> Unit) {
    val context = LocalContext.current
    LaunchedEffect(Unit) { MenuPlace.load(context) }
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val density = LocalDensity.current
        val size = 46.dp
        val edge = 6.dp
        val maxX = with(density) { (maxWidth - size - edge * 2).toPx() }.coerceAtLeast(0f)
        val maxY = with(density) { (maxHeight - size).toPx() }.coerceAtLeast(0f)
        // Where a drag has it; null when it is at rest.
        var held by remember { mutableStateOf<Offset?>(null) }
        val rest = Offset(if (MenuPlace.left) 0f else maxX, MenuPlace.down * maxY)
        val x by animateFloatAsState(held?.x ?: rest.x, if (held != null) snap() else spring(dampingRatio = 0.75f), label = "handle x")
        val y = held?.y ?: rest.y
        var awake by remember { mutableStateOf(true) }
        LaunchedEffect(held, connected) {
            awake = true
            if (held == null && connected) {
                delay(4000)
                awake = false
            }
        }
        val alpha by animateFloatAsState(if (awake) 1f else 0.6f, tween(400), label = "handle")
        Box(
            Modifier
                .offset { IntOffset(x.roundToInt(), y.roundToInt()) }
                .padding(horizontal = edge)
                .size(size)
                .graphicsLayer { this.alpha = alpha }
                .clip(CircleShape)
                .background(Color(0xE6141218))
                .border(1.5.dp, if (connected) Color.White.copy(alpha = 0.35f) else UbuntuPalette.Warning, CircleShape)
                .pointerInput(maxX, maxY) {
                    detectDragGestures(
                        onDragStart = { held = Offset(if (MenuPlace.left) 0f else maxX, MenuPlace.down * maxY) },
                        onDragEnd = {
                            held?.let { MenuPlace.put(context, it.x < maxX / 2, if (maxY > 0f) it.y / maxY else 0f) }
                            held = null
                        },
                        onDragCancel = { held = null },
                    ) { change, drag ->
                        change.consume()
                        held = held?.let { Offset((it.x + drag.x).coerceIn(0f, maxX), (it.y + drag.y).coerceIn(0f, maxY)) }
                    }
                }
                .clickable(onClickLabel = "Open the menu", onClick = onClick),
            contentAlignment = Alignment.Center,
        ) {
            Icon(Icons.Default.Menu, contentDescription = "Menu", tint = Color.White, modifier = Modifier.size(24.dp))
        }
    }
}

/**
 * The app's menu, a panel that slides in from the side its button is on:
 * the windows open in Linux (to switch between them and close them), the
 * apps used most, and the controls. All of it fits a phone's screen without
 * scrolling; Settings and Power are always at the top.
 */
@Composable
fun DesktopMenu(
    open: Boolean,
    connected: Boolean,
    actions: DisplayActions,
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val windows = LinuxWindows.watch(actions.tmpDir, open && connected)
    val left = MenuPlace.left
    fun window(action: String, id: Long? = null) {
        scope.launch(Dispatchers.IO) { LinuxWindows.ask(action, id) }
    }
    AnimatedVisibility(visible = open, enter = fadeIn(), exit = fadeOut()) {
        Box(
            Modifier
                .fillMaxSize()
                .background(Color.Black.copy(alpha = 0.5f))
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    onClick = onDismiss,
                ),
        )
    }
    Box(Modifier.fillMaxSize(), contentAlignment = if (left) Alignment.CenterStart else Alignment.CenterEnd) {
        AnimatedVisibility(
            visible = open,
            enter = slideInHorizontally(spring(dampingRatio = 0.9f, stiffness = 500f)) { if (left) -it else it } + fadeIn(),
            exit = slideOutHorizontally(tween(180)) { if (left) -it else it } + fadeOut(),
        ) {
            val shape = if (left) RoundedCornerShape(topEnd = 28.dp, bottomEnd = 28.dp) else RoundedCornerShape(topStart = 28.dp, bottomStart = 28.dp)
            Column(
                Modifier
                    .fillMaxHeight()
                    .widthIn(max = 430.dp) // before the fraction, or it has no effect
                    .fillMaxWidth(0.88f)
                    .clip(shape)
                    .background(
                        Brush.verticalGradient(
                            listOf(
                                lerp(Ui.accent, Color(0xFF101014), 0.78f),
                                Color(0xFF16141A),
                                Color(0xFF131117),
                            ),
                        ),
                    )
                    .border(1.dp, Ui.edge, shape)
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        onClick = {},
                    ),
            ) {
                fun go(action: () -> Unit): () -> Unit = {
                    onDismiss()
                    action()
                }

                Row(
                    Modifier.padding(start = 18.dp, end = 14.dp, top = 18.dp, bottom = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    UbuntuLogo(38.dp)
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Text("Trenchcoat", color = Ui.ink, fontSize = 19.sp, fontWeight = FontWeight.Bold, maxLines = 1)
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Box(Modifier.size(7.dp).clip(CircleShape).background(if (connected) Ui.good else Ui.warn))
                            Spacer(Modifier.width(6.dp))
                            Text(if (connected) "Linux is running" else "Starting…", color = Ui.inkSoft, fontSize = 12.sp, maxLines = 1)
                        }
                    }
                    RoundButton(Icons.Default.Settings, "Settings", go(actions.onOpenSettings))
                    Spacer(Modifier.width(8.dp))
                    RoundButton(Icons.Default.PowerSettingsNew, "Power", go(actions.onPower))
                }

                Column(
                    Modifier
                        .weight(1f)
                        .verticalScroll(rememberScrollState())
                        .padding(horizontal = 14.dp)
                        .padding(bottom = 18.dp),
                ) {
                    MenuSection("Open windows") {
                        if (windows.isNotEmpty()) {
                            Text(
                                "Show desktop",
                                color = UbuntuPalette.UbuntuOrangeLight,
                                fontSize = 12.5.sp,
                                fontWeight = FontWeight.SemiBold,
                                modifier = Modifier
                                    .clip(RoundedCornerShape(12.dp))
                                    .clickable(onClick = go { window("desktop") })
                                    .padding(horizontal = 8.dp, vertical = 6.dp),
                            )
                        }
                    }
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        windows.forEach { w ->
                            WindowRow(w, onOpen = go { window("focus", w.id) }, onClose = { window("close", w.id) })
                        }
                        if (windows.isEmpty()) {
                            Text(
                                "Nothing is open. Apps you open show here, to switch between them.",
                                color = Ui.inkFaint,
                                fontSize = 12.5.sp,
                                lineHeight = 17.sp,
                                modifier = Modifier.padding(horizontal = 6.dp),
                            )
                        }
                    }

                    MenuSection("Apps")
                    Row(Modifier.fillMaxWidth()) {
                        AppShortcut(Icons.Default.Apps, "All apps", go(actions.onShowLauncher))
                        AppShortcut(Icons.Default.Public, "Firefox", go(actions.onOpenBrowser))
                        AppShortcut(Icons.Default.Folder, "Files", go(actions.onOpenFiles))
                        AppShortcut(Icons.Default.Terminal, "Terminal", go(actions.onOpenTerminal))
                        AppShortcut(Icons.Default.ShoppingBag, "Software", go(actions.onOpenStore))
                    }
                    actions.browserNote?.let {
                        Text(it, color = Ui.inkSoft, fontSize = 12.sp, modifier = Modifier.padding(start = 6.dp, top = 6.dp))
                    }

                    MenuSection("Touch mode")
                    Segmented(TouchMode.entries, TouchInput.mode, { it.label }, { TouchInput.set(context, it) })
                    Text(
                        TouchInput.mode.hint,
                        color = Ui.inkFaint,
                        fontSize = 12.sp,
                        lineHeight = 16.sp,
                        modifier = Modifier.padding(start = 6.dp, top = 8.dp),
                    )

                    MenuSection("Controls")
                    val tiles = listOfNotNull(
                        Triple(Icons.Default.Keyboard, "Keyboard", go(actions.onShowKeyboard)),
                        Triple(Icons.Default.Tune, "Quick settings", go(actions.onQuickSettings)),
                        Triple(Icons.Default.Gamepad, "Gamepad", go(actions.onOpenGamepad)),
                        Triple(Icons.Default.Screenshot, "Screenshot", go(actions.onScreenshot)),
                        Triple(Icons.Default.Lock, "Lock", go(actions.onLock)),
                        Triple(Icons.Default.Refresh, "Reconnect", go(actions.onReconnect)),
                        actions.onUseMonitor?.let { Triple(Icons.Default.Cast, "Use monitor", go(it)) },
                    )
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        tiles.chunked(2).forEach { row ->
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                row.forEach { (icon, label, onClick) -> ControlTile(icon, label, onClick) }
                                if (row.size == 1) Spacer(Modifier.weight(1f))
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun RoundButton(icon: ImageVector, label: String, onClick: () -> Unit) {
    Box(
        Modifier
            .size(44.dp)
            .clip(CircleShape)
            .background(Ui.cardRaised)
            .pressable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Icon(icon, contentDescription = label, tint = Ui.ink, modifier = Modifier.size(22.dp))
    }
}

@Composable
private fun MenuSection(title: String, trailing: @Composable () -> Unit = {}) {
    Row(
        Modifier.fillMaxWidth().padding(start = 6.dp, top = 14.dp).heightIn(min = 30.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            title.uppercase(),
            color = Ui.inkFaint,
            fontSize = 11.5.sp,
            fontWeight = FontWeight.SemiBold,
            letterSpacing = 1.2.sp,
            modifier = Modifier.weight(1f),
        )
        trailing()
    }
}

/** A window open in Linux: a tap brings it to the front, the cross closes it. */
@Composable
private fun WindowRow(window: LinuxWindow, onOpen: () -> Unit, onClose: () -> Unit) {
    val shape = RoundedCornerShape(16.dp)
    Row(
        Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(if (window.active) Ui.accent.copy(alpha = 0.26f) else Ui.card)
            .border(1.dp, if (window.active) Ui.accent.copy(alpha = 0.7f) else Color.Transparent, shape)
            .clickable(onClickLabel = "Switch to it", onClick = onOpen)
            .padding(start = 12.dp, end = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        WindowIcon(window, 32.dp)
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f).padding(vertical = 9.dp)) {
            Text(window.appName, color = Ui.ink, fontSize = 14.5.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (window.detail.isNotBlank()) {
                Text(window.detail, color = Ui.inkSoft, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
        Box(
            Modifier.size(44.dp).clip(CircleShape).clickable(onClick = onClose),
            contentAlignment = Alignment.Center,
        ) {
            Icon(Icons.Default.Close, contentDescription = "Close ${window.appName}", tint = Ui.inkSoft, modifier = Modifier.size(18.dp))
        }
    }
}

private val windowIconCache = android.util.LruCache<String, ImageBitmap>(64)

/** A window's own icon, or its app's first letter. */
@Composable
internal fun WindowIcon(window: LinuxWindow, size: Dp) {
    val path = window.icon?.absolutePath
    val picture by produceState<ImageBitmap?>(path?.let { windowIconCache.get(it) }, path) {
        if (path == null) {
            value = null
        } else {
            value = windowIconCache.get(path) ?: withContext(Dispatchers.IO) {
                BitmapFactory.decodeFile(path)?.asImageBitmap()?.also { windowIconCache.put(path, it) }
            }
        }
    }
    picture?.let {
        Image(it, contentDescription = null, modifier = Modifier.size(size))
        return
    }
    Box(
        Modifier.size(size).clip(RoundedCornerShape(size * 0.3f)).background(Ui.accent),
        contentAlignment = Alignment.Center,
    ) {
        Text(window.appName.take(1).uppercase(), color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.Bold)
    }
}

@Composable
private fun RowScope.AppShortcut(icon: ImageVector, label: String, onClick: () -> Unit) {
    Column(
        Modifier
            .weight(1f)
            .clip(RoundedCornerShape(16.dp))
            .clickable(onClick = onClick)
            .padding(vertical = 6.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        IconBadge(icon, size = 44.dp)
        Spacer(Modifier.height(6.dp))
        Text(label, color = Ui.ink, fontSize = 11.5.sp, maxLines = 1)
    }
}

@Composable
private fun RowScope.ControlTile(icon: ImageVector, label: String, onClick: () -> Unit) {
    Row(
        Modifier
            .weight(1f)
            .height(50.dp)
            .clip(RoundedCornerShape(16.dp))
            .background(Ui.card)
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(icon, contentDescription = null, tint = UbuntuPalette.UbuntuOrangeLight, modifier = Modifier.size(20.dp))
        Spacer(Modifier.width(10.dp))
        Text(label, color = Ui.ink, fontSize = 13.5.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}
