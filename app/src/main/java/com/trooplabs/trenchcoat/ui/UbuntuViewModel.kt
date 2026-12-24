package com.trooplabs.trenchcoat.ui

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.trooplabs.trenchcoat.BuildConfig
import com.trooplabs.trenchcoat.display.AudioBridge
import com.trooplabs.trenchcoat.display.DisplaySession
import com.trooplabs.trenchcoat.display.MicBridge
import com.trooplabs.trenchcoat.linux.LinuxPaths
import com.trooplabs.trenchcoat.linux.LinuxRuntime
import com.trooplabs.trenchcoat.linux.Pty
import com.trooplabs.trenchcoat.linux.RootfsInstaller
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

/**
 * Holds the state and long-lived runtime connections of the Ubuntu shell:
 * install progress, guest info, discovered applications, and the VNC/audio/mic
 * display stack so Activity configuration recreations do not tear down Linux.
 */
class UbuntuViewModel(app: Application) : AndroidViewModel(app) {

    val paths = LinuxPaths(app)
    val runtime = LinuxRuntime(paths)
    private val installer = RootfsInstaller(app, paths, runtime)

    /** App-private Unix sockets inside filesDir/tmp (0700). */
    val vncSocketFile: File = File(paths.sharedTmpDir, "linx-vnc.sock")
    val audioSocketFile: File = File(paths.sharedTmpDir, "linx-audio.sock")
    val micSocketFile: File = File(paths.sharedTmpDir, "linx-mic.sock")

    /** Whether the VNC Unix socket path fits within Linux's sun_path limit (108 bytes). */
    val useUnixVncSocket: Boolean = vncSocketFile.absolutePath.toByteArray(Charsets.UTF_8).size < 104

    val session: DisplaySession = DisplaySession(
        host = "127.0.0.1",
        port = DISPLAY_PORT,
        unixSocket = if (useUnixVncSocket) vncSocketFile else null,
    ).apply {
        if (BuildConfig.DEBUG && File(app.filesDir, "vnc-capture").exists()) {
            captureFile = File(app.cacheDir, "vnc-stream.bin")
        }
    }

    val audio: AudioBridge = AudioBridge(socketFile = audioSocketFile)
    val mic: MicBridge = MicBridge(app, File(paths.sharedTmpDir, "linx-mic-wanted"), socketFile = micSocketFile)

    /** Persistent proot process hosting Xvnc/XFCE; survives Activity recreation. */
    @Volatile
    var displayProcess: Process? = null

    /** Interactive fallback console PTY, if open. */
    @Volatile
    var consolePty: Pty? = null

    private val _state = MutableStateFlow(UbuntuState())
    val state: StateFlow<UbuntuState> = _state.asStateFlow()

    init {
        viewModelScope.launch(Dispatchers.IO) {
            com.trooplabs.trenchcoat.linux.SandboxSpawner.start(app.packageName, paths, runtime)
            com.trooplabs.trenchcoat.linux.NotificationBridge.start(app, paths)
        }
        _state.value = _state.value.copy(
            isInstalled = paths.isInstalled,
            isProotReady = paths.isProotReady,
        )
        if (paths.isInstalled) {
            // The phone may have moved to a different network since the
            // container was set up, so refresh the resolver before anything
            // tries to reach the internet.
            viewModelScope.launch(Dispatchers.IO) {
                com.trooplabs.trenchcoat.linux.ContainerSetup.prepare(app, paths)
            }
            refreshSystemInfo()
        }
    }

    override fun onCleared() {
        audio.stop()
        mic.stop()
        consolePty?.close()
        consolePty = null
        session.shutdown()
        val proc = displayProcess
        displayProcess = null
        if (proc != null) {
            Thread({
                try {
                    runtime.shell("/usr/local/lib/linx/display-stop.sh", timeoutSeconds = 20)
                } catch (_: Exception) {
                }
                proc.destroyForcibly()
            }, "display-stop").apply { isDaemon = true }.start()
        }
        super.onCleared()
    }

    /** Install Ubuntu 26.04 if it is not present yet. */
    fun installUbuntu() {
        // A failed attempt must be retryable, otherwise the Retry button
        // silently does nothing.
        val phase = _state.value.installPhase
        if (phase != RootfsInstaller.Progress.Phase.IDLE &&
            phase != RootfsInstaller.Progress.Phase.FAILED
        ) {
            return
        }
        viewModelScope.launch {
            installer.install { progress ->
                _state.value = _state.value.copy(
                    installPhase = progress.phase,
                    installFraction = progress.fraction,
                    installDetail = progress.detail,
                )
            }.onSuccess {
                _state.value = _state.value.copy(
                    isInstalled = true,
                    installPhase = RootfsInstaller.Progress.Phase.DONE,
                    installDetail = "",
                )
                viewModelScope.launch(Dispatchers.IO) {
                    com.trooplabs.trenchcoat.linux.SandboxSpawner.start(getApplication<Application>().packageName, paths, runtime)
                    com.trooplabs.trenchcoat.linux.NotificationBridge.start(getApplication(), paths)
                }
                refreshSystemInfo()
            }.onFailure { e ->
                _state.value = _state.value.copy(
                    installPhase = RootfsInstaller.Progress.Phase.FAILED,
                    installDetail = e.message ?: "Install failed",
                )
            }
        }
    }

    /** Read OS details from the guest. */
    fun refreshSystemInfo() {
        viewModelScope.launch {
            val info = withContext(Dispatchers.IO) {
                // If the Flathub remote is not there yet, add it: the
                // first-boot script can fail for reasons that have nothing
                // to do with Flatpak, and the store needs the remote.
                val remotesBefore = runtime.shell("flatpak remotes 2>/dev/null | head -5", 60)
                if (remotesBefore.output.lines().none { it.startsWith("flathub") }) {
                    com.trooplabs.trenchcoat.linux.ContainerSetup.ensureFlathub(runtime)
                }
                val release = runtime.shell("cat /etc/os-release 2>/dev/null | grep PRETTY_NAME | cut -d= -f2- | tr -d '\"'", 60)
                val kernel = runtime.shell("uname -sr 2>/dev/null", 60)
                val arch = runtime.shell("uname -m 2>/dev/null", 60)
                val flatpak = runtime.shell("flatpak --version 2>/dev/null", 60)
                val remotes = runtime.shell("flatpak remotes 2>/dev/null | head -5", 60)
                val disk = runtime.shell("df -h / 2>/dev/null | tail -1", 60)
                GuestInfo(
                    prettyName = release.output.trim().ifEmpty { "Ubuntu 26.04 LTS" },
                    kernel = kernel.output.trim().ifEmpty { "-" },
                    architecture = arch.output.trim().ifEmpty { "-" },
                    flatpakVersion = flatpak.output.trim().ifEmpty { "not installed" },
                    flathubRemotes = remotes.output.lines()
                        .filter { it.isNotBlank() }
                        .map { it.substringBefore('\t').trim() },
                    diskUsage = disk.output.trim().ifEmpty { "-" },
                )
            }
            _state.value = _state.value.copy(guestInfo = info)
            refreshInstalledApps()
        }
    }

    /** Read the desktop's applications (linx-apps.py) so they appear in the grid. */
    fun refreshInstalledApps() {
        viewModelScope.launch {
            val apps = withContext(Dispatchers.IO) {
                val res = runtime.shell("python3 /usr/local/lib/linx/linx-apps.py 2>/dev/null", 60)
                AppCatalog.parseInstalled(res.output)
            }
            if (apps.isNotEmpty()) _state.value = _state.value.copy(installedApps = apps)
        }
    }

    /** Run a one-off guest command and return its output (used by the store). */
    suspend fun guestCommand(cmd: String, timeout: Long = 120): String =
        withContext(Dispatchers.IO) { runtime.shell(cmd, timeout).output }

    companion object {
        const val DISPLAY_PORT = 5921
    }
}

/** Snapshot of the shell state. */
data class UbuntuState(
    val isInstalled: Boolean = false,
    val isProotReady: Boolean = false,
    val installPhase: RootfsInstaller.Progress.Phase = RootfsInstaller.Progress.Phase.IDLE,
    val installFraction: Float = 0f,
    val installDetail: String = "",
    val guestInfo: GuestInfo = GuestInfo(),
    val installedApps: List<AppEntry> = emptyList(),
)

/** Details read out of the running Ubuntu system. */
data class GuestInfo(
    val prettyName: String = "Ubuntu 26.04 LTS",
    val kernel: String = "-",
    val architecture: String = "-",
    val flatpakVersion: String = "-",
    val flathubRemotes: List<String> = emptyList(),
    val diskUsage: String = "-",
)
