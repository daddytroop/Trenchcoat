package com.trooplabs.trenchcoat

import com.trooplabs.trenchcoat.display.SetupStatus
import com.trooplabs.trenchcoat.gamepad.GamepadBridge
import com.trooplabs.trenchcoat.gamepad.GamepadState
import com.trooplabs.trenchcoat.linux.AndroidApps
import com.trooplabs.trenchcoat.linux.NotificationBridge
import com.trooplabs.trenchcoat.linux.SandboxSpawner
import com.trooplabs.trenchcoat.ui.SharedIn
import com.trooplabs.trenchcoat.ui.flatpakInstaller
import com.trooplabs.trenchcoat.ui.isValidDebianPackage
import com.trooplabs.trenchcoat.ui.isValidFlatpakId
import com.trooplabs.trenchcoat.ui.safeName
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class SecurityAndHardeningTest {

    @Test
    fun peerUidChecksRejectForeignApps() {
        assertTrue(SandboxSpawner.peerAllowed(10234, 10234))
        assertFalse(SandboxSpawner.peerAllowed(10999, 10234))
        assertTrue(NotificationBridge.peerAllowed(10234, 10234))
        assertFalse(NotificationBridge.peerAllowed(0, 10234))
    }

    @Test
    fun sharedInOnlyAllowsContentSchemeAndSanitizesNames() {
        assertTrue(SharedIn.isAllowedScheme("content"))
        assertTrue(SharedIn.isAllowedScheme("CONTENT"))
        assertFalse(SharedIn.isAllowedScheme("file"))
        assertFalse(SharedIn.isAllowedScheme("http"))
        assertFalse(SharedIn.isAllowedScheme(null))

        assertEquals("a_b_c", safeName("a/b\\c"))
        assertEquals("line1_line2", safeName("line1\r\nline2").replace("__", "_"))
        assertEquals("hidden", safeName("...hidden"))
        assertEquals("shared", safeName("..."))
    }

    @Test
    fun androidAppsStripsCarriageReturnsAndValidatesPackages() {
        val entry = AndroidApps.desktopEntry("Evil\rExec=/bin/sh -c pwn", "com.example.app", "/icon.png")
        val execLines = entry.lines().filter { it.startsWith("Exec=") }
        assertEquals(listOf("Exec=/usr/local/bin/linx-phone app com.example.app"), execLines)
        assertFalse(entry.contains('\r'))

        assertTrue(AndroidApps.isValidPackageName("com.example.app_1"))
        assertFalse(AndroidApps.isValidPackageName("com.example;rm -rf /"))
        assertFalse(AndroidApps.isValidPackageName("com.example\nExec=bad"))
    }

    @Test
    fun storeValidatorsRejectShellInjection() {
        assertTrue(isValidFlatpakId("org.mozilla.firefox"))
        assertFalse(isValidFlatpakId("org.app'; id; '"))
        assertFalse(isValidFlatpakId("org.app\$(id)"))

        assertTrue(isValidDebianPackage("libreoffice-writer"))
        assertTrue(isValidDebianPackage("g++"))
        assertFalse(isValidDebianPackage("-oAPT::Update=1"))
        assertFalse(isValidDebianPackage("vim;id"))

        val cmd = flatpakInstaller("org.gimp.GIMP")
        assertTrue(cmd.contains("FLATPAK_APP_ID='org.gimp.GIMP'"))
        assertTrue(cmd.contains("-- \"\$FLATPAK_APP_ID\""))
    }

    @Test
    fun setupStatusNeverProducesNaNOnZeroStep() {
        val status = SetupStatus.parse(listOf("STEP 0/0 Starting"), emptyList())
        assertNotNull(status)
        assertFalse(status!!.fraction.isNaN())
        assertTrue(status.fraction in 0f..1f)
        assertEquals(1, status.step)
        assertEquals(1, status.total)
    }

    @Test
    fun gamepadPayloadFormatsAllFields() {
        val state = GamepadState().apply {
            leftX = 0.5f
            rightTrigger = 1.0f
            a = true
            start = true
        }
        val payload = GamepadBridge.formatPayload(state)
        val parts = payload.split(" ")
        assertEquals(7, parts.size)
        assertTrue(parts[6].split(",").containsAll(listOf("A", "START")))
    }

    @Test
    fun bundledGuestScriptsMatchBetweenGradleAndContainerSetup() {
        val projectRoot = listOf(File("."), File("..")).firstOrNull {
            File(it, "app/build.gradle.kts").isFile && File(it, "tools").isDirectory
        } ?: error("could not locate project root")

        val gradleText = File(projectRoot, "app/build.gradle.kts").readText()
        val bundleBlock = gradleText.substringAfter("val linxScripts = tasks.register").substringBefore("androidComponents")
        val gradleScripts = Regex("\"([^\"]+)\"").findAll(bundleBlock)
            .map { it.groupValues[1] }
            .filter { it != "bundleLinxScripts" && !it.startsWith("tools/") }
            .toSet()

        val setupText = File(projectRoot, "app/src/main/java/com/trooplabs/trenchcoat/linux/NetworkSetup.kt").readText()
        val mapBlock = setupText.substringAfter("SCRIPT_TARGETS = mapOf(").substringBefore("    )")
        val setupScripts = Regex("\"([^\"]+)\"\\s+to\\s+\"([^\"]+)\"").findAll(mapBlock)
            .map { it.groupValues[1] }
            .toSet()

        assertTrue("expected bundled scripts", gradleScripts.isNotEmpty())
        assertEquals("bundleLinxScripts and ContainerSetup.SCRIPT_TARGETS must stay in sync", gradleScripts, setupScripts)

        for (script in gradleScripts) {
            assertTrue("missing tools/$script", File(projectRoot, "tools/$script").isFile)
        }
    }
}
