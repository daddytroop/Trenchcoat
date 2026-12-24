package com.trooplabs.trenchcoat.ui

import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Terminal
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.trooplabs.trenchcoat.BuildConfig
import com.trooplabs.trenchcoat.linux.RootfsInstaller
import com.trooplabs.trenchcoat.ui.theme.UbuntuPalette
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

/** Send what an app printed while failing to start to another app, as text. */
internal suspend fun shareRunLog(context: Context, name: String, reason: String, log: File, allowedDir: File) {
    val body = withContext(Dispatchers.IO) {
        val safeLog = try {
            val base = allowedDir.canonicalFile
            val cand = log.canonicalFile
            if (cand.path.startsWith(base.path + File.separator) && cand.isFile) cand else null
        } catch (_: Exception) {
            null
        }
        buildString {
            append("Trenchcoat ${BuildConfig.VERSION_NAME}, Android ${Build.VERSION.RELEASE}, ")
            append("${Build.MANUFACTURER} ${Build.MODEL}, ${Build.SUPPORTED_ABIS.firstOrNull()}\n")
            append("$name did not start: $reason\n\n")
            append(
                try {
                    safeLog?.readLines()?.takeLast(200)?.joinToString("\n") ?: "(no log)"
                } catch (_: Exception) {
                    "(no log)"
                },
            )
        }.takeLast(90_000)
    }
    val send = Intent(Intent.ACTION_SEND)
        .setType("text/plain")
        .putExtra(Intent.EXTRA_SUBJECT, "Trenchcoat: $name did not start")
        .putExtra(Intent.EXTRA_TEXT, body)
    context.startActivity(Intent.createChooser(send, "Share the log"))
}

/** Send setup's logs to another app as text. */
internal suspend fun shareSetupLog(context: Context, tmp: File) {
    val body = withContext(Dispatchers.IO) {
        buildString {
            append("Trenchcoat ${BuildConfig.VERSION_NAME}, Android ${Build.VERSION.RELEASE}, ")
            append("${Build.MANUFACTURER} ${Build.MODEL}, ${Build.SUPPORTED_ABIS.firstOrNull()}\n")
            val logs = listOf("linx-setup.log", "linx-setup-error") +
                (tmp.list()?.filter { it.startsWith("linx-setup-") && it.endsWith(".log") }?.sorted() ?: emptyList())
            for (name in logs.distinct()) {
                val f = File(tmp, name)
                if (!f.isFile) continue
                append("\n== $name ==\n")
                append(f.readLines().takeLast(40).joinToString("\n"))
                append("\n")
            }
        }.takeLast(90_000)
    }
    val send = Intent(Intent.ACTION_SEND)
        .setType("text/plain")
        .putExtra(Intent.EXTRA_SUBJECT, "Trenchcoat setup log")
        .putExtra(Intent.EXTRA_TEXT, body)
    context.startActivity(Intent.createChooser(send, "Share the setup log"))
}

/** Send the install log when rootfs provisioning failed. */
internal suspend fun shareInstallLog(context: Context, installLog: File) {
    val body = withContext(Dispatchers.IO) {
        buildString {
            append("Trenchcoat ${BuildConfig.VERSION_NAME}, Android ${Build.VERSION.RELEASE}, ")
            append("${Build.MANUFACTURER} ${Build.MODEL}, ${Build.SUPPORTED_ABIS.firstOrNull()}\n\n")
            append(
                try {
                    installLog.readLines().takeLast(200).joinToString("\n")
                } catch (_: Exception) {
                    "(no install log)"
                },
            )
        }.takeLast(90_000)
    }
    val send = Intent(Intent.ACTION_SEND)
        .setType("text/plain")
        .putExtra(Intent.EXTRA_SUBJECT, "Trenchcoat install log")
        .putExtra(Intent.EXTRA_TEXT, body)
    context.startActivity(Intent.createChooser(send, "Share the install log"))
}

/** The first-run screen that provisions Ubuntu. */
@Composable
internal fun SetupScreen(
    state: UbuntuState,
    onInstall: () -> Unit,
    onShareLog: (() -> Unit)? = null,
) {
    Box(Modifier.fillMaxSize()) {
        AuroraBackground(UbuntuPalette.UbuntuOrange)
        Column(
            modifier = Modifier.fillMaxSize().systemBarsPadding().padding(28.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
        ) {
            AnimatedLogo(64.dp, UbuntuPalette.UbuntuOrange)
            Spacer(Modifier.height(8.dp))
            Text("Ubuntu 26.04", color = Color.White, fontSize = 30.sp, fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(6.dp))
            Text(
                "A complete Linux system on your phone",
                color = Color.White.copy(alpha = 0.85f),
                fontSize = 15.sp,
                textAlign = TextAlign.Center,
            )
            Spacer(Modifier.height(36.dp))

            when (state.installPhase) {
                RootfsInstaller.Progress.Phase.IDLE -> {
                    Text(
                        "Ubuntu ships inside the app, with Flatpak and Flathub\n" +
                            "ready to go. Setting it up unpacks about 1.2 GB\n" +
                            "and takes a minute or two. No download needed.",
                        color = Color.White.copy(alpha = 0.8f),
                        fontSize = 13.sp,
                        textAlign = TextAlign.Center,
                    )
                    Spacer(Modifier.height(24.dp))
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(24.dp))
                            .background(UbuntuPalette.UbuntuOrange)
                            .clickable(onClick = onInstall)
                            .padding(horizontal = 32.dp, vertical = 12.dp),
                    ) {
                        Text("Install Ubuntu", color = Color.White, fontWeight = FontWeight.SemiBold)
                    }
                }

                RootfsInstaller.Progress.Phase.DONE -> {
                    CircularProgressIndicator(color = Color.White)
                    Spacer(Modifier.height(16.dp))
                    Text("Ubuntu 26.04 is ready", color = Color.White)
                }

                RootfsInstaller.Progress.Phase.FAILED -> {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(
                            "The Ubuntu install did not finish",
                            color = Color.White,
                            fontSize = 18.sp,
                            fontWeight = FontWeight.SemiBold,
                        )
                        Spacer(Modifier.height(10.dp))
                        Text(
                            state.installDetail,
                            color = Color.White.copy(alpha = 0.85f),
                            fontSize = 13.sp,
                            textAlign = TextAlign.Center,
                            modifier = Modifier.padding(horizontal = 12.dp),
                        )
                        Spacer(Modifier.height(18.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                            Box(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(24.dp))
                                    .background(UbuntuPalette.UbuntuOrange)
                                    .clickable(onClick = onInstall)
                                    .padding(horizontal = 32.dp, vertical = 12.dp),
                            ) {
                                Text("Retry", color = Color.White, fontWeight = FontWeight.SemiBold)
                            }
                            if (onShareLog != null) {
                                TextButton(onClick = onShareLog) {
                                    Text("Share log", color = Color.White.copy(alpha = 0.85f))
                                }
                            }
                        }
                        Spacer(Modifier.height(12.dp))
                        Text(
                            "Retrying reuses the parts that already worked.",
                            color = Color.White.copy(alpha = 0.6f),
                            fontSize = 12.sp,
                            textAlign = TextAlign.Center,
                        )
                    }
                }

                else -> {
                    Text(
                        state.installDetail.ifBlank { "Preparing…" },
                        color = Color.White,
                        fontSize = 14.sp,
                    )
                    Spacer(Modifier.height(16.dp))
                    LinearProgressIndicator(
                        progress = { state.installFraction },
                        modifier = Modifier.fillMaxWidth(),
                        color = UbuntuPalette.UbuntuOrange,
                        trackColor = Color.White.copy(alpha = 0.2f),
                    )
                    Spacer(Modifier.height(10.dp))
                    Text(
                        "${(state.installFraction * 100).toInt()}%",
                        color = Color.White.copy(alpha = 0.75f),
                        fontSize = 12.sp,
                    )
                }
            }
        }
    }
}

/** Terminal surface with a header bar. */
@Composable
internal fun TerminalSurface(
    lines: List<String>,
    onClose: () -> Unit,
    onSend: (String) -> Unit,
) {
    Column(
        Modifier
            .fillMaxSize()
            .background(UbuntuPalette.TerminalBackground)
            .systemBarsPadding()
            .imePadding(),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(Color.Black.copy(alpha = 0.45f))
                .padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(Icons.Default.Terminal, contentDescription = null, tint = Color.White)
            Spacer(Modifier.width(8.dp))
            Text(
                "Terminal — bash",
                color = Color.White,
                fontSize = 14.sp,
                fontWeight = FontWeight.Medium,
                modifier = Modifier.weight(1f),
            )
            IconButton(onClick = onClose) {
                Icon(Icons.Default.Close, contentDescription = "Close", tint = Color.White)
            }
        }
        TerminalScreen(
            lines = lines,
            onInput = onSend,
            modifier = Modifier.weight(1f),
        )
        TerminalInputBar(onSend = onSend)
    }
}

/** Simple command entry row under the terminal. */
@Composable
private fun TerminalInputBar(onSend: (String) -> Unit) {
    var text by remember { mutableStateOf("") }
    fun run() {
        if (text.isBlank()) return
        onSend(text)
        text = ""
    }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(Color.Black.copy(alpha = 0.45f))
            .padding(horizontal = 12.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text("$", color = UbuntuPalette.TerminalGreen, fontSize = 15.sp, fontFamily = FontFamily.Monospace)
        Spacer(Modifier.width(8.dp))
        BasicTextField(
            value = text,
            onValueChange = { text = it },
            modifier = Modifier.weight(1f),
            textStyle = TextStyle(
                color = UbuntuPalette.TerminalForeground,
                fontSize = 15.sp,
                fontFamily = FontFamily.Monospace,
            ),
            singleLine = true,
            keyboardOptions = KeyboardOptions(
                capitalization = KeyboardCapitalization.None,
                autoCorrectEnabled = false,
                keyboardType = KeyboardType.Password,
                imeAction = ImeAction.Send,
            ),
            keyboardActions = KeyboardActions(onSend = { run() }),
            cursorBrush = SolidColor(UbuntuPalette.TerminalForeground),
            decorationBox = { inner ->
                Box {
                    if (text.isEmpty()) {
                        Text(
                            "type a command…",
                            color = Color.White.copy(alpha = 0.4f),
                            fontSize = 15.sp,
                            fontFamily = FontFamily.Monospace,
                        )
                    }
                    inner()
                }
            },
        )
        Spacer(Modifier.width(8.dp))
        Box(
            modifier = Modifier
                .clip(RoundedCornerShape(8.dp))
                .background(UbuntuPalette.UbuntuOrange)
                .clickable { run() }
                .padding(horizontal = 14.dp, vertical = 6.dp),
        ) {
            Text("Run", color = Color.White, fontSize = 13.sp)
        }
    }
}
