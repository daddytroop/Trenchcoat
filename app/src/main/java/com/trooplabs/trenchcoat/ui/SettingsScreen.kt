package com.trooplabs.trenchcoat.ui

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.AspectRatio
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.BatterySaver
import androidx.compose.material.icons.filled.Bolt
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.filled.ViewQuilt
import androidx.compose.material.icons.filled.SystemUpdate
import kotlinx.coroutines.launch
import androidx.compose.material.icons.filled.BatteryChargingFull
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Fullscreen
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Memory
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.Palette
import androidx.compose.material.icons.filled.PhoneAndroid
import androidx.compose.material.icons.filled.Public
import androidx.compose.material.icons.filled.Save
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.Draw
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Mouse
import androidx.compose.material.icons.filled.PowerSettingsNew
import androidx.compose.material.icons.filled.TouchApp
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material.icons.filled.Widgets
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.trooplabs.trenchcoat.display.TouchInput
import com.trooplabs.trenchcoat.display.TouchMode

/** How the desktop's bars are laid out (linx-panel.sh does it). */
enum class DesktopLayout(val id: String, val label: String, val detail: String) {
    TRENCHCOAT("trenchcoat", "Trenchcoat", "One bar at the bottom: the app grid, your apps as icons, and the clock."),
    WINDOWS("windows", "Windows", "A taskbar: Start on the left, open windows with their names, the clock on the right."),
    UBUNTU("ubuntu", "Ubuntu", "A top bar with the clock in the middle, and a dock of apps at the bottom."),
}

/**
 * How big the desktop is drawn on the phone. The X screen's short side is
 * this many pixels, with everything doubled; more pixels means smaller
 * text and windows, and more room.
 */
enum class DesktopSize(val label: String, val detail: String, val shortSide: Int) {
    COMPACT("Compact", "Most room; small text", 1080),
    STANDARD("Standard", "Sized for a 6-inch phone", 900),
    LARGE("Large", "Biggest text and buttons", 720),
}

/**
 * The app's own settings, outside the Linux desktop: a list of pages, each
 * saying how it is set now, with what needs attention above them.
 */
@Composable
fun SettingsScreen(
    desktopLayout: DesktopLayout,
    onDesktopLayout: (DesktopLayout) -> Unit,
    performance: Performance,
    recommendedPerformance: Performance,
    /** The phone's memory, to say why that one is recommended. */
    memoryGb: Int,
    onPerformance: (Performance) -> Unit,
    desktopSize: DesktopSize,
    onDesktopSize: (DesktopSize) -> Unit,
    fullScreen: Boolean,
    onFullScreen: (Boolean) -> Unit,
    /** Firefox's state: null while unknown. */
    browserInstalled: Boolean?,
    browserBusy: Boolean,
    browserNote: String?,
    onInstallBrowser: () -> Unit,
    /** Whether Linux can see the phone's folders. */
    storageAllowed: Boolean,
    onAllowStorage: () -> Unit,
    /** Run onboarding again: apps, look and app stores. */
    onSetUpAgain: () -> Unit,
    /** The look chosen at setup, changed here at once: dark, accent, wallpaper. */
    look: SetupChoices? = null,
    onLook: (SetupChoices) -> Unit = {},
    /** Dark mode and the accent follow the phone's. */
    matchPhone: Boolean = false,
    onMatchPhone: (Boolean) -> Unit = {},
    /** A snapshot being saved or restored ("Saving: 820 MB"), or how the last one went. */
    snapshotNote: String? = null,
    snapshotBusy: Boolean = false,
    onBackup: () -> Unit = {},
    onRestore: () -> Unit = {},
    /** Android may kill Linux's processes (BackgroundLimits); null hides the card. */
    childProcessesLimited: Boolean? = null,
    canTurnOffChildLimits: Boolean = true,
    batteryRestricted: Boolean = false,
    onOpenDeveloperOptions: () -> Unit = {},
    onAskBattery: () -> Unit = {},
    /** Trenchcoat is the phone's home screen. */
    isHomeApp: Boolean = false,
    onHomeApp: (Boolean) -> Unit = {},
    /** Where weekly snapshots go, or null when they are off. */
    weeklyFolder: String? = null,
    onWeekly: (Boolean) -> Unit = {},
    /** The page being shown, or null for the list of them. */
    page: SettingsPage?,
    onPage: (SettingsPage?) -> Unit,
    /** Turn Linux off, or restart it. */
    onPower: () -> Unit,
    /** What Linux runs on, for About: names and values. */
    systemInfo: List<Pair<String, String>> = emptyList(),
    versionName: String,
    ubuntuVersion: String,
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
) {
    // What stops Linux from running well comes first, and only while there
    // is something to do about it.
    val needsCare = childProcessesLimited == true || batteryRestricted
    androidx.compose.runtime.key(page) {
        TrenchcoatScreen(
            title = page?.title ?: "Settings",
            onBack = { if (page != null) onPage(null) else onClose() },
            modifier = modifier,
            backLabel = if (page != null) "Back to Settings" else "Back to the desktop",
        ) {
            Column(
                Modifier
                    .fillMaxWidth()
                    .topFade()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = Ui.gutter)
                    .padding(top = 6.dp, bottom = 28.dp)
                    .widthIn(max = Ui.maxWidth)
                    .align(Alignment.CenterHorizontally),
                verticalArrangement = Arrangement.spacedBy(18.dp),
            ) {
                when (page) {
                    null -> {
                        Hero(versionName, ubuntuVersion)
                        AppUpdateCard()
                        if (needsCare) CareCard { onPage(SettingsPage.PERFORMANCE) }
                        val line: (SettingsPage) -> String = {
                            when (it) {
                                SettingsPage.LOOK -> listOfNotNull(
                                    look?.let { l -> if (l.dark) "Dark" else "Light" },
                                    look?.accent?.label,
                                    desktopLayout.label + " layout",
                                ).joinToString(" · ")
                                SettingsPage.SCREEN -> TouchInput.mode.label + " · " + desktopSize.label + if (fullScreen) " · Full screen" else ""
                                SettingsPage.PERFORMANCE -> performance.label + if (needsCare) " · Needs a look" else ""
                                SettingsPage.PHONE -> "Notifications, folders, home screen"
                                SettingsPage.LINUX -> "Setup, app stores, Firefox"
                                SettingsPage.SNAPSHOTS -> if (snapshotBusy) snapshotNote ?: "Working…" else if (weeklyFolder != null) "Saved every week" else "Back up and restore Linux"
                                SettingsPage.ABOUT -> "Version $versionName"
                            }
                        }
                        listOf(
                            listOf(SettingsPage.LOOK, SettingsPage.SCREEN, SettingsPage.PERFORMANCE),
                            listOf(SettingsPage.PHONE, SettingsPage.LINUX, SettingsPage.SNAPSHOTS),
                            listOf(SettingsPage.ABOUT),
                        ).forEach { pages ->
                            GlassCard(padding = 0.dp) {
                                pages.forEachIndexed { i, p ->
                                    if (i > 0) RowDivider()
                                    SettingRow(p.icon, p.title, line(p), tint = p.tint, onClick = { onPage(p) }) { Chevron() }
                                }
                                if (SettingsPage.ABOUT in pages) {
                                    RowDivider()
                                    SettingRow(
                                        Icons.Default.PowerSettingsNew,
                                        "Power",
                                        "Turn Linux off, or restart it",
                                        tint = Color(0xFFEF4444),
                                        onClick = onPower,
                                    ) { Chevron() }
                                }
                            }
                        }
                    }

                    SettingsPage.LOOK -> {
                        if (look != null) {
                            GlassCard(padding = 0.dp) {
                            SettingRow(
                                Icons.Default.AutoAwesome,
                                "Match my phone",
                                "Dark mode and the colour follow Android's. Picking one below turns this off.",
                            ) { AccentSwitch(matchPhone, onMatchPhone) }
                                RowDivider()
                            Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                                Label(Icons.Default.Palette, "Linux's look")
                                Segmented(listOf(false, true), look.dark, { if (it) "Dark" else "Light" }, { onLook(look.copy(dark = it)) })
                                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                    Accent.entries.forEach { accent ->
                                        val selected = look.accent == accent
                                        val grow by animateFloatAsState(if (selected) 1.15f else 1f, spring(dampingRatio = 0.45f), label = "accent")
                                        Box(
                                            Modifier
                                                .graphicsLayer { scaleX = grow; scaleY = grow }
                                                .size(34.dp)
                                                .clip(CircleShape)
                                                .background(Color(accent.color))
                                                .border(if (selected) 3.dp else 0.dp, Color.White, CircleShape)
                                                .clickable { onLook(look.copy(accent = accent)) },
                                            contentAlignment = Alignment.Center,
                                        ) {
                                            if (selected) Icon(Icons.Default.Check, contentDescription = accent.label, tint = Color.White, modifier = Modifier.size(16.dp))
                                        }
                                    }
                                }
                                Row(
                                    Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                                ) {
                                    Wallpaper.entries.forEach { w ->
                                        val selected = look.wallpaper == w
                                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                            WallpaperThumb(
                                                w,
                                                Modifier
                                                    .size(width = 62.dp, height = 100.dp)
                                                    .clip(RoundedCornerShape(14.dp))
                                                    .border(
                                                        if (selected) 3.dp else 1.dp,
                                                        if (selected) Color.White else Ui.edge,
                                                        RoundedCornerShape(14.dp),
                                                    )
                                                    .clickable { onLook(look.copy(wallpaper = w)) },
                                            )
                                            Spacer(Modifier.height(4.dp))
                                            Text(w.label, color = if (selected) Ui.ink else Ui.inkFaint, fontSize = 11.sp)
                                        }
                                    }
                                }
                            }
                            }
                        }
                        GlassCard(padding = 0.dp) {
                            Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                Label(Icons.Default.ViewQuilt, "Layout")
                                Segmented(DesktopLayout.entries, desktopLayout, { it.label }, onDesktopLayout)
                                Text(desktopLayout.detail, color = Ui.inkSoft, fontSize = 12.5.sp)
                            }
                        }
                    }

                    SettingsPage.SCREEN -> {
                        Group("Touch mode") {
                            val context = LocalContext.current
                            TouchMode.entries.forEachIndexed { i, mode ->
                                if (i > 0) RowDivider()
                                ChoiceRow(mode.icon, TouchInput.mode == mode, { TouchInput.set(context, mode) }) {
                                    Text(mode.label, color = Ui.ink, fontSize = 15.sp, fontWeight = FontWeight.Medium)
                                    Text(mode.detail, color = Ui.inkSoft, fontSize = 12.5.sp, lineHeight = 17.sp)
                                }
                            }
                        }
                        Group("Screen") {
                            Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                Label(Icons.Default.AspectRatio, "Size on the phone")
                                Segmented(DesktopSize.entries, desktopSize, { it.label }, onDesktopSize)
                                Text(
                                    desktopSize.detail + ". A monitor always gets a full-size desktop.",
                                    color = Ui.inkSoft,
                                    fontSize = 12.5.sp,
                                )
                            }
                            RowDivider()
                            SettingRow(
                                Icons.Default.Fullscreen,
                                "Full screen",
                                "Hide the status and navigation bars on the desktop. Swipe from an edge to see them.",
                            ) { AccentSwitch(fullScreen, onFullScreen) }
                        }
                    }

                    SettingsPage.PERFORMANCE -> {
                        if (childProcessesLimited != null && needsCare) {
                            KeepRunning(childProcessesLimited, canTurnOffChildLimits, batteryRestricted, onOpenDeveloperOptions, onAskBattery)
                        }
                        Group("Performance") {
                            Text(
                                "Pick the one for your phone. You can switch any time; it changes at once.",
                                color = Ui.inkSoft,
                                fontSize = 12.5.sp,
                                modifier = Modifier.padding(start = 14.dp, end = 14.dp, top = 12.dp),
                            )
                            Performance.entries.forEachIndexed { i, level ->
                                if (i > 0) RowDivider()
                                PerformanceRow(level, level == performance, level == recommendedPerformance, memoryGb) { onPerformance(level) }
                            }
                        }
                        if (childProcessesLimited != null && !needsCare) {
                            KeepRunning(childProcessesLimited, canTurnOffChildLimits, batteryRestricted, onOpenDeveloperOptions, onAskBattery)
                        }
                    }

                    SettingsPage.PHONE -> GlassCard(padding = 0.dp) {
                        PhoneNotificationsRow()
                        RowDivider()
                        SettingRow(
                            Icons.Default.Home,
                            "Use Trenchcoat as the home screen",
                            "Home opens your phone apps and Linux apps in one place, with the Linux desktop a tap away.",
                            tint = Color(0xFF8B5CF6),
                        ) { AccentSwitch(isHomeApp, onHomeApp) }
                        RowDivider()
                        SettingRow(
                            Icons.Default.Folder,
                            "Phone folders",
                            if (storageAllowed) "Downloads, Documents and Pictures are in the Linux home folder, shared with your phone's apps."
                            else "Let Linux apps open and save files in Downloads, Documents and Pictures.",
                            tint = Color(0xFFF59E0B),
                        ) {
                            if (storageAllowed) Done() else GlassButton("Allow", onAllowStorage)
                        }
                    }

                    SettingsPage.LINUX -> GlassCard(padding = 0.dp) {
                        SettingRow(
                            Icons.Default.AutoAwesome,
                            "Apps, look and app stores",
                            "Go through setup again: what it is for, apps, developer tools, Flathub.",
                            tint = Color(0xFFEC4899),
                        ) { GlassButton("Set up", onSetUpAgain) }
                        RowDivider()
                        SettingRow(
                            Icons.Default.Public,
                            "Firefox",
                            browserNote ?: when (browserInstalled) {
                                true -> "Installed, and the desktop's default browser."
                                false -> "Not installed."
                                null -> "Checking…"
                            },
                            tint = Color(0xFFF97316),
                        ) {
                            when {
                                browserBusy -> Busy()
                                browserInstalled == false -> GlassButton("Install", onInstallBrowser)
                                browserInstalled == true -> Done()
                            }
                        }
                    }

                    SettingsPage.SNAPSHOTS -> GlassCard(padding = 0.dp) {
                        SettingRow(
                            Icons.Default.Save,
                            "Snapshots",
                            snapshotNote
                                ?: "Your whole Linux - apps, files, settings - as one file, saved wherever you choose. Save one before big changes.",
                            tint = Color(0xFF10B981),
                        )
                        Row(
                            Modifier.padding(start = 66.dp, end = 14.dp, bottom = 14.dp),
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            if (snapshotBusy) {
                                Busy()
                            } else {
                                GlassButton("Save snapshot", onBackup)
                                GlassButton("Restore", onRestore, primary = false)
                            }
                        }
                        RowDivider()
                        SettingRow(
                            Icons.Default.Schedule,
                            "A snapshot every week",
                            weeklyFolder?.let { "Into $it; the last two are kept." }
                                ?: "Saved by itself, into a folder you choose.",
                            tint = Color(0xFF10B981),
                        ) { AccentSwitch(weeklyFolder != null, onWeekly) }
                    }

                    SettingsPage.ABOUT -> {
                        AppUpdateCard()
                        GlassCard(padding = 0.dp) {
                            AboutLine("Trenchcoat", versionName)
                            RowDivider()
                            CheckForUpdatesRow()
                        }
                        Group("Linux") {
                            AboutLine("System", ubuntuVersion.ifBlank { "Ubuntu" })
                            AboutLine("Desktop", "XFCE on Xvnc")
                            systemInfo.forEach { (label, value) -> AboutLine(label, value) }
                        }
                    }
                }
            }
        }
    }
}

/** The pages of Settings, as its first screen lists them. */
enum class SettingsPage(val title: String, val icon: ImageVector, val tint: Color) {
    LOOK("Appearance", Icons.Default.Palette, Color(0xFFEC4899)),
    SCREEN("Touch and screen", Icons.Default.TouchApp, Color(0xFF3B82F6)),
    PERFORMANCE("Performance", Icons.Default.Bolt, Color(0xFFF59E0B)),
    PHONE("Your phone", Icons.Default.PhoneAndroid, Color(0xFF8B5CF6)),
    LINUX("Linux and apps", Icons.Default.Widgets, Color(0xFFF97316)),
    SNAPSHOTS("Snapshots", Icons.Default.Save, Color(0xFF10B981)),
    ABOUT("About and updates", Icons.Default.Info, Color(0xFF64748B)),
}

private val TouchMode.icon: ImageVector
    get() = when (this) {
        TouchMode.TOUCH -> Icons.Default.TouchApp
        TouchMode.TRACKPAD -> Icons.Default.Mouse
        TouchMode.STYLUS -> Icons.Default.Draw
    }

@Composable
private fun Chevron() {
    Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = null, tint = Ui.inkFaint, modifier = Modifier.size(22.dp))
}

/** Android can still stop Linux: a tap goes to where that is turned off. */
@Composable
private fun CareCard(onClick: () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .clip(Ui.cardShape)
            .background(Ui.warn.copy(alpha = 0.14f))
            .border(1.dp, Ui.warn.copy(alpha = 0.45f), Ui.cardShape)
            .clickable(onClick = onClick)
            .padding(16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(Icons.Default.Warning, contentDescription = null, tint = Ui.warn, modifier = Modifier.size(24.dp))
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Text("Android may close Linux", color = Ui.ink, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
            Text("See what to change so it keeps running.", color = Ui.inkSoft, fontSize = 12.5.sp)
        }
        Chevron()
    }
}

/** The app at a glance, at the top. */
@Composable
private fun Hero(versionName: String, ubuntuVersion: String) {
    Row(
        Modifier
            .fillMaxWidth()
            .clip(Ui.cardShape)
            .background(Brush.linearGradient(listOf(Ui.accent.copy(alpha = 0.42f), Ui.card)))
            .border(1.dp, Ui.edge, Ui.cardShape)
            .padding(18.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        UbuntuLogo(54.dp)
        Spacer(Modifier.width(16.dp))
        Column {
            Text("Trenchcoat", color = Ui.ink, fontSize = 22.sp, fontWeight = FontWeight.Bold)
            Text(
                listOf(ubuntuVersion.ifBlank { "Ubuntu" }, "version $versionName").joinToString(" · "),
                color = Ui.inkSoft,
                fontSize = 13.sp,
            )
        }
    }
}

/** Android's two ways of stopping Linux, and whether each is out of the way. */
@Composable
private fun KeepRunning(
    childProcessesLimited: Boolean,
    canTurnOffChildLimits: Boolean,
    batteryRestricted: Boolean,
    onOpenDeveloperOptions: () -> Unit,
    onAskBattery: () -> Unit,
) {
    Group("Keep Linux running") {
        LimitRow(
            icon = Icons.Default.Memory,
            title = "Child process restrictions",
            ok = !childProcessesLimited,
            okText = "Off: Android leaves Linux's programs alone.",
            fixText = if (canTurnOffChildLimits) {
                "On: Android may close Linux programs at random. In Developer options, search for \"child\" and turn on \"Disable child process restrictions\". " +
                    "No Developer options? Settings → About phone → Software information → tap Build number 7 times."
            } else {
                "This Android version limits how many programs an app may run; it has no switch for it."
            },
            action = if (canTurnOffChildLimits) "Open" else null,
            onAction = onOpenDeveloperOptions,
        )
        RowDivider()
        LimitRow(
            icon = Icons.Default.BatteryChargingFull,
            title = "Battery optimisation",
            ok = !batteryRestricted,
            okText = "Off for Trenchcoat: it may run in the background.",
            fixText = "On: Android may stop Trenchcoat, and Linux with it, to save battery.",
            action = "Allow",
            onAction = onAskBattery,
        )
    }
}

@Composable
private fun LimitRow(icon: ImageVector, title: String, ok: Boolean, okText: String, fixText: String, action: String?, onAction: () -> Unit) {
    SettingRow(icon, title, if (ok) okText else fixText, tint = if (ok) Color(0xFF16A34A) else Color(0xFFD97706)) {
        when {
            ok -> Done()
            action != null -> GlassButton(action, onAction)
            else -> Icon(Icons.Default.Warning, contentDescription = "Needs attention", tint = Ui.warn, modifier = Modifier.size(22.dp))
        }
    }
}

/** Phone notifications on the desktop: read afresh when coming back from Android's settings. */
@Composable
private fun PhoneNotificationsRow() {
    val context = LocalContext.current
    var resumed by remember { mutableIntStateOf(0) }
    val lifecycle = androidx.lifecycle.compose.LocalLifecycleOwner.current.lifecycle
    DisposableEffect(lifecycle) {
        val o = androidx.lifecycle.LifecycleEventObserver { _, e ->
            if (e == androidx.lifecycle.Lifecycle.Event.ON_RESUME) resumed++
        }
        lifecycle.addObserver(o)
        onDispose { lifecycle.removeObserver(o) }
    }
    val granted = remember(resumed) { com.trooplabs.trenchcoat.linux.PhoneNotifications.granted(context) }
    var on by remember { mutableStateOf(com.trooplabs.trenchcoat.linux.PhoneNotifications.enabled(context)) }
    SettingRow(
        Icons.Default.Notifications,
        "Phone notifications on the desktop",
        if (granted) "Messages pop up on the desktop and wait in the panel's bell. The phone still gets them too."
        else "Android asks you to allow Trenchcoat to read notifications first.",
        tint = Color(0xFFEF4444),
    ) {
        AccentSwitch(on && granted) { want ->
            on = want
            com.trooplabs.trenchcoat.linux.PhoneNotifications.setEnabled(context, want)
            if (want && !granted) com.trooplabs.trenchcoat.linux.PhoneNotifications.askForAccess(context)
        }
    }
}

/** A small heading inside a card, for a block of controls. */
@Composable
private fun Label(icon: ImageVector, text: String) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Icon(icon, contentDescription = null, tint = Ui.inkSoft, modifier = Modifier.size(18.dp))
        Spacer(Modifier.width(8.dp))
        Text(text, color = Ui.ink, fontSize = 15.sp, fontWeight = FontWeight.Medium)
    }
}

@Composable
private fun Done() {
    Icon(Icons.Default.CheckCircle, contentDescription = "Done", tint = Ui.good, modifier = Modifier.size(24.dp))
}

@Composable
private fun Busy() {
    CircularProgressIndicator(modifier = Modifier.size(22.dp), color = Ui.accent, trackColor = Ui.edge, strokeWidth = 2.5.dp)
}

@Composable
private fun AboutLine(label: String, value: String) {
    Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 13.dp)) {
        Text(label, fontSize = 14.5.sp, color = Ui.inkSoft, modifier = Modifier.weight(1f))
        Text(value, fontSize = 14.5.sp, color = Ui.ink, fontWeight = FontWeight.Medium)
    }
}

/** One performance level: what phones it is for, what it does, and a tick. */
@Composable
private fun PerformanceRow(level: Performance, selected: Boolean, recommended: Boolean, memoryGb: Int, onClick: () -> Unit) {
    val icon = when (level) {
        Performance.BASIC -> Icons.Default.BatterySaver
        Performance.BALANCED -> Icons.Default.Tune
        Performance.FAST -> Icons.Default.Bolt
    }
    ChoiceRow(icon, selected, onClick) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(level.label, color = Ui.ink, fontSize = 15.sp, fontWeight = FontWeight.Medium)
            Text(" · " + level.phones, color = Ui.inkSoft, fontSize = 13.sp)
        }
        if (recommended) {
            Text(
                "Recommended for this phone ($memoryGb GB)",
                color = Ui.good,
                fontSize = 12.sp,
                fontWeight = FontWeight.Medium,
            )
        }
        Text(level.detail, color = Ui.inkSoft, fontSize = 12.5.sp, lineHeight = 17.sp)
    }
}

/** One of several to pick from: an icon, what it is, and a tick on the chosen one. */
@Composable
private fun ChoiceRow(icon: ImageVector, selected: Boolean, onClick: () -> Unit, content: @Composable ColumnScope.() -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .background(if (selected) Ui.accent.copy(alpha = 0.10f) else Color.Transparent)
            .padding(horizontal = 14.dp, vertical = 13.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        IconBadge(icon, if (selected) Ui.accent else Color(0xFF64748B))
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp), content = content)
        Spacer(Modifier.width(10.dp))
        Box(
            Modifier
                .size(24.dp)
                .clip(CircleShape)
                .border(2.dp, if (selected) Ui.accent else Ui.edge, CircleShape)
                .background(if (selected) Ui.accent else Color.Transparent),
            contentAlignment = Alignment.Center,
        ) {
            if (selected) Icon(Icons.Default.Check, contentDescription = "Selected", tint = Color.White, modifier = Modifier.size(15.dp))
        }
    }
}

/** A new version of Trenchcoat, while there is one: download, install, progress. */
@Composable
private fun AppUpdateCard() {
    val context = androidx.compose.ui.platform.LocalContext.current
    val lifecycle = androidx.lifecycle.compose.LocalLifecycleOwner.current.lifecycle
    var canInstall by remember { mutableStateOf(com.trooplabs.trenchcoat.linux.AppUpdate.canInstall(context)) }
    androidx.compose.runtime.DisposableEffect(lifecycle) {
        val obs = androidx.lifecycle.LifecycleEventObserver { _, event ->
            if (event == androidx.lifecycle.Lifecycle.Event.ON_RESUME) {
                canInstall = com.trooplabs.trenchcoat.linux.AppUpdate.canInstall(context)
            }
        }
        lifecycle.addObserver(obs)
        onDispose { lifecycle.removeObserver(obs) }
    }
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    val state = com.trooplabs.trenchcoat.linux.AppUpdate.state
    val release = when (state) {
        is com.trooplabs.trenchcoat.linux.AppUpdate.State.Available -> state.release
        is com.trooplabs.trenchcoat.linux.AppUpdate.State.Downloading -> state.release
        is com.trooplabs.trenchcoat.linux.AppUpdate.State.Installing -> state.release
        is com.trooplabs.trenchcoat.linux.AppUpdate.State.Failed -> state.release
        else -> null
    } ?: return
    fun start() {
        if (!com.trooplabs.trenchcoat.linux.AppUpdate.canInstall(context)) {
            com.trooplabs.trenchcoat.linux.AppUpdate.openInstallPermission(context)
            return
        }
        scope.launch { com.trooplabs.trenchcoat.linux.AppUpdate.install(context, release) }
    }
    val mb = release.size / 1_000_000
    Column(
        Modifier
            .fillMaxWidth()
            .clip(Ui.cardShape)
            .background(Brush.linearGradient(listOf(Ui.good.copy(alpha = 0.22f), Ui.card)))
            .border(1.dp, Ui.good.copy(alpha = 0.45f), Ui.cardShape)
            .padding(18.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconBadge(Icons.Default.SystemUpdate, Ui.good)
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f)) {
                Text("Trenchcoat ${release.version} is available", color = Ui.ink, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
                Text("You have ${com.trooplabs.trenchcoat.linux.AppUpdate.current()}", color = Ui.inkSoft, fontSize = 12.5.sp)
            }
        }
        val notes = remember(release.notes) {
            release.notes.lines()
                .map { it.trim().trimStart('#', '-', '*', ' ').replace("**", "") }
                .filter { it.isNotBlank() && !it.startsWith("app-") && it != "Download" }
                .take(5)
                .joinToString("\n")
        }
        if (notes.isNotBlank()) {
            Text(notes, color = Ui.inkSoft, fontSize = 12.5.sp, lineHeight = 17.sp, maxLines = 6)
        }
        when (state) {
            is com.trooplabs.trenchcoat.linux.AppUpdate.State.Downloading -> {
                androidx.compose.material3.LinearProgressIndicator(
                    progress = { state.fraction },
                    modifier = Modifier.fillMaxWidth().height(6.dp).clip(RoundedCornerShape(3.dp)),
                    color = Ui.good,
                    trackColor = Color.White.copy(alpha = 0.12f),
                )
                Text(
                    "Downloading: ${(state.fraction * 100).toInt()}% of $mb MB. Keep Trenchcoat open.",
                    color = Ui.inkSoft,
                    fontSize = 12.5.sp,
                )
            }
            is com.trooplabs.trenchcoat.linux.AppUpdate.State.Installing ->
                Text("Android is installing it. Trenchcoat closes for a moment; a notification says when it is updated.", color = Ui.inkSoft, fontSize = 12.5.sp)
            is com.trooplabs.trenchcoat.linux.AppUpdate.State.Failed -> {
                Text(state.message, color = Ui.warn, fontSize = 12.5.sp)
                GlassButton("Try again", { start() }, icon = Icons.Default.SystemUpdate)
            }
            else -> {
                Text(
                    "$mb MB download. Linux, your apps and files stay as they are; Linux restarts once it is installed." +
                        if (canInstall) "" else " Android asks once to allow updates from Trenchcoat: turn it on, then come back and tap Update again.",
                    color = Ui.inkSoft,
                    fontSize = 12.5.sp,
                    lineHeight = 17.sp,
                )
                GlassButton("Update", { start() }, icon = Icons.Default.SystemUpdate)
            }
        }
    }
}

/** About's row: this version, and a way to look for a newer one. */
@Composable
private fun CheckForUpdatesRow() {
    val context = androidx.compose.ui.platform.LocalContext.current
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    val state = com.trooplabs.trenchcoat.linux.AppUpdate.state
    val detail = when (state) {
        is com.trooplabs.trenchcoat.linux.AppUpdate.State.Checking -> "Checking..."
        is com.trooplabs.trenchcoat.linux.AppUpdate.State.UpToDate -> "You have the latest version."
        is com.trooplabs.trenchcoat.linux.AppUpdate.State.Failed -> if (state.release == null) state.message else "Version ${state.release.version} is available, above."
        is com.trooplabs.trenchcoat.linux.AppUpdate.State.Idle -> "Trenchcoat looks for new versions by itself, too."
        else -> "A new version is available, above."
    }
    SettingRow(Icons.Default.SystemUpdate, "Updates", detail, tint = Ui.good) {
        if (state is com.trooplabs.trenchcoat.linux.AppUpdate.State.Idle ||
            state is com.trooplabs.trenchcoat.linux.AppUpdate.State.UpToDate ||
            (state is com.trooplabs.trenchcoat.linux.AppUpdate.State.Failed && state.release == null)
        ) {
            GlassButton("Check", { scope.launch { com.trooplabs.trenchcoat.linux.AppUpdate.check(context, quiet = false) } }, primary = false)
        }
    }
}
