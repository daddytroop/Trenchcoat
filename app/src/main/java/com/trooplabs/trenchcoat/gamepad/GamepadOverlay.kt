package com.trooplabs.trenchcoat.gamepad

import android.content.Context
import android.content.res.Configuration
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.trooplabs.trenchcoat.display.DisplaySession
import com.trooplabs.trenchcoat.ui.UbuntuViewModel
import com.trooplabs.trenchcoat.ui.theme.UbuntuPalette
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import java.io.File

/** Window classes that are part of the desktop, not apps with a layout of their own. */
private val NOT_GAMES = setOf("Xfce4-panel", "Xfdesktop", "Wrapper-2.0", "Xfwm4", "Thunar", "Xfce4-terminal")

/**
 * The on-screen gamepad, over the game ([overGame]: see-through, only its
 * controls take touches) or, on a docked phone, as a controller filling the
 * screen. It reaches Linux as a game controller where Linux can have one
 * (/dev/uinput; most phones need root) and as keys otherwise - which every
 * game understands. The pencil opens [GamepadEditor]: move the parts, size,
 * colours, see-through, and which key each button sends.
 */
@Composable
fun GamepadOverlay(
    vm: UbuntuViewModel,
    session: DisplaySession,
    landscape: Boolean,
    overGame: Boolean,
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val prefs = remember { context.getSharedPreferences("settings", Context.MODE_PRIVATE) }
    // The app in front (its X window class, from linx-windows.py): a game
    // can have a layout of its own, which comes up whenever it is in front.
    var activeApp by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(Unit) {
        val file = File(vm.paths.sharedTmpDir, "linx-active-app")
        while (true) {
            val name = withContext(Dispatchers.IO) {
                try {
                    file.readText().trim()
                } catch (_: Exception) {
                    ""
                }
            }
            activeApp = name.takeIf { it.isNotEmpty() && it !in NOT_GAMES }
            delay(1000)
        }
    }
    var perApp by remember(activeApp) {
        mutableStateOf(activeApp?.let { GamepadSettings.hasProfile(prefs, it) } == true)
    }
    var settings by remember(activeApp) {
        mutableStateOf(GamepadSettings.load(prefs, activeApp))
    }
    fun update(changed: GamepadSettings) {
        settings = changed
        changed.save(prefs, if (perApp) activeApp else null)
    }
    var editing by remember { mutableStateOf(false) }
    val pad = remember { GamepadState() }
    val bridge = remember { GamepadBridge(vm.runtime, vm.paths) }
    var bridgeActive by remember { mutableStateOf<Boolean?>(null) }
    val mode = settings.mode ?: if (bridgeActive == true) {
        PadMode.CONTROLLER
    } else {
        PadMode.KEYBOARD
    }

    LaunchedEffect(Unit) {
        bridgeActive = withContext(Dispatchers.IO) { bridge.start() }
    }
    // Keys held down for the pad, so they can be let go.
    val held = remember { mutableSetOf<Int>() }
    fun releaseKeys() {
        held.forEach { session.key(it, false) }
        held.clear()
    }
    DisposableEffect(Unit) {
        onDispose {
            releaseKeys()
            bridge.stop()
            pad.reset()
        }
    }
    // Push the controller state into Linux whenever it changes (non-blocking).
    LaunchedEffect(
        pad.leftX, pad.leftY, pad.rightX, pad.rightY,
        pad.leftTrigger, pad.rightTrigger, pad.pressedButtons(), mode, editing,
    ) {
        if (editing) return@LaunchedEffect
        if (mode == PadMode.CONTROLLER) {
            releaseKeys()
            bridge.pushState(pad)
        } else {
            val want = heldKeys(pad, settings)
            (held - want).forEach { session.key(it, false) }
            (want - held).forEach { session.key(it, true) }
            held.clear()
            held.addAll(want)
        }
    }
    // Keyboard mode: the right stick moves the pointer only while tilted.
    val rightActive = kotlin.math.abs(pad.rightX) > 0.15f || kotlin.math.abs(pad.rightY) > 0.15f
    LaunchedEffect(mode, editing, rightActive) {
        if (mode != PadMode.KEYBOARD || editing || !rightActive) return@LaunchedEffect
        while (true) {
            val x = pad.rightX
            val y = pad.rightY
            if (kotlin.math.abs(x) <= 0.15f && kotlin.math.abs(y) <= 0.15f) break
            session.movePointer((x * 14).toInt(), (y * 14).toInt(), 0)
            delay(16)
        }
    }

    Box(
        modifier
            .fillMaxSize()
            .then(if (overGame) Modifier else Modifier.background(Color(0xFF1C1B1A))),
    ) {
        VirtualGamepad(
            state = pad,
            landscape = landscape,
            settings = if (overGame) settings else settings.copy(opacity = 1f),
            accent = UbuntuPalette.UbuntuOrange,
            editing = editing,
            onMoved = { part, dx, dy ->
                val (x, y) = settings.offset(part)
                update(settings.copy(offsets = settings.offsets + (part to ((x + dx) to (y + dy)))))
            },
            modifier = Modifier.systemBarsPadding(),
        )
        // Out of the way, in the corner: edit, and hide.
        Row(
            Modifier
                .align(Alignment.TopEnd)
                .systemBarsPadding()
                .padding(top = 8.dp, end = 64.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            IconButton(
                onClick = { editing = !editing },
                modifier = Modifier.size(40.dp).clip(RoundedCornerShape(20.dp)).background(Color.Black.copy(alpha = 0.45f)),
            ) {
                Icon(Icons.Default.Edit, contentDescription = "Edit the gamepad", tint = Color.White, modifier = Modifier.size(20.dp))
            }
            IconButton(
                onClick = onClose,
                modifier = Modifier.size(40.dp).clip(RoundedCornerShape(20.dp)).background(Color.Black.copy(alpha = 0.45f)),
            ) {
                Icon(Icons.Default.Close, contentDescription = "Hide the gamepad", tint = Color.White, modifier = Modifier.size(20.dp))
            }
        }
        if (editing) {
            GamepadEditor(
                settings = settings,
                mode = mode,
                controllerAvailable = bridgeActive == true,
                activeApp = activeApp,
                perApp = perApp,
                onPerApp = { only ->
                    val app = activeApp
                    if (app != null) {
                        perApp = only
                        if (only) {
                            settings.save(prefs, app)
                        } else {
                            GamepadSettings.deleteProfile(prefs, app)
                            settings = GamepadSettings.load(prefs)
                        }
                    }
                },
                onChange = { update(it) },
                onDone = { editing = false },
                // In portrait the controls are in the lower half: the
                // editor keeps to the top, so they can still be dragged.
                modifier = Modifier
                    .align(if (landscape) Alignment.Center else Alignment.TopCenter)
                    .systemBarsPadding()
                    .padding(top = if (landscape) 0.dp else 56.dp),
            )
        }
    }
}

/** The gamepad's settings, over the pad while its parts can be dragged. */
@Composable
private fun GamepadEditor(
    settings: GamepadSettings,
    mode: PadMode,
    controllerAvailable: Boolean,
    activeApp: String?,
    perApp: Boolean,
    onPerApp: (Boolean) -> Unit,
    onChange: (GamepadSettings) -> Unit,
    onDone: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val sliderColors = SliderDefaults.colors(
        thumbColor = Color.White,
        activeTrackColor = UbuntuPalette.UbuntuOrange,
        inactiveTrackColor = Color.White.copy(alpha = 0.25f),
    )
    @Composable
    fun Chip(label: String, selected: Boolean, onClick: () -> Unit) {
        Text(
            label,
            color = Color.White,
            fontSize = 13.sp,
            modifier = Modifier
                .clip(RoundedCornerShape(16.dp))
                .background(if (selected) UbuntuPalette.UbuntuOrange else Color.White.copy(alpha = 0.12f))
                .clickable(onClick = onClick)
                .padding(horizontal = 12.dp, vertical = 7.dp),
        )
    }
    @Composable
    fun Label(text: String) {
        Text(text, color = Color.White.copy(alpha = 0.7f), fontSize = 12.sp, modifier = Modifier.padding(top = 10.dp, bottom = 4.dp))
    }
    Column(
        modifier
            .widthIn(max = 380.dp)
            .fillMaxWidth(0.88f)
            .heightIn(max = if (LocalConfiguration.current.orientation == Configuration.ORIENTATION_LANDSCAPE) 520.dp else 330.dp)
            .clip(RoundedCornerShape(20.dp))
            .background(Color(0xF0222222))
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
    ) {
        Text("Edit gamepad", color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.Medium)
        Text("Drag the controls to move them.", color = Color.White.copy(alpha = 0.7f), fontSize = 12.sp)
        if (activeApp != null) {
            Label("Layout for")
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Chip("Every game", !perApp) { onPerApp(false) }
                Chip("Just $activeApp", perApp) { onPerApp(true) }
            }
        }

        Label("See-through")
        Slider(
            value = settings.opacity,
            onValueChange = { onChange(settings.copy(opacity = it)) },
            valueRange = 0.15f..1f,
            colors = sliderColors,
        )
        Label("Size")
        Slider(
            value = settings.size,
            onValueChange = { onChange(settings.copy(size = it)) },
            valueRange = 0.7f..1.4f,
            colors = sliderColors,
        )
        Label("Style")
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            PadStyle.entries.forEach { style ->
                Chip(style.label, settings.style == style) { onChange(settings.copy(style = style)) }
            }
        }
        Label("Linux sees it as")
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            PadMode.entries.forEach { m ->
                Chip(m.label, mode == m) { onChange(settings.copy(mode = m)) }
            }
        }
        if (mode == PadMode.CONTROLLER && !controllerAvailable) {
            Text(
                "This phone does not let apps create a game controller (it needs /dev/uinput, usually root). " +
                    "Keyboard keys work with every game.",
                color = UbuntuPalette.UbuntuOrangeLight,
                fontSize = 12.sp,
                modifier = Modifier.padding(top = 6.dp),
            )
        }
        if (mode == PadMode.KEYBOARD) {
            Label("Stick and D-pad")
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Chip("Arrow keys", !settings.wasd) { onChange(settings.copy(wasd = false)) }
                Chip("WASD", settings.wasd) { onChange(settings.copy(wasd = true)) }
            }
            Label("Buttons (tap to change the key)")
            val names = mapOf("L1" to "LB", "R1" to "RB")
            PadParts.buttons.chunked(2).forEach { pair ->
                Row(Modifier.fillMaxWidth().padding(vertical = 3.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    pair.forEach { button ->
                        var open by remember { mutableStateOf(false) }
                        val key = settings.keys[button] ?: 0
                        Box(Modifier.weight(1f)) {
                            Row(
                                Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(Color.White.copy(alpha = 0.08f))
                                    .clickable { open = true }
                                    .padding(horizontal = 10.dp, vertical = 8.dp),
                            ) {
                                Text(
                                    names[button] ?: button.lowercase().replaceFirstChar { it.uppercase() },
                                    color = Color.White,
                                    fontSize = 13.sp,
                                    modifier = Modifier.weight(1f),
                                )
                                Text(PadParts.label(key), color = UbuntuPalette.UbuntuOrangeLight, fontSize = 13.sp)
                            }
                            DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
                                PadParts.keys.forEach { choice ->
                                    DropdownMenuItem(
                                        text = { Text(choice.label) },
                                        onClick = {
                                            open = false
                                            onChange(settings.copy(keys = settings.keys + (button to choice.keysym)))
                                        },
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
        Row(Modifier.fillMaxWidth().padding(top = 14.dp), horizontalArrangement = Arrangement.End) {
            TextButton(onClick = {
                onChange(GamepadSettings(mode = settings.mode))
            }) { Text("Reset", color = Color.White.copy(alpha = 0.8f)) }
            Spacer(Modifier.width(8.dp))
            TextButton(onClick = onDone) {
                Text("Done", color = UbuntuPalette.UbuntuOrangeLight, fontWeight = FontWeight.Medium)
            }
        }
    }
}
