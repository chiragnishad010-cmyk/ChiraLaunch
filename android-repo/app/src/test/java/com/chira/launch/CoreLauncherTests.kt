package com.chira.launch

import com.chira.launch.auth.OfflineAuth
import com.chira.launch.auth.TokenRedactor
import com.chira.launch.game.LaunchCommandBuilder
import com.chira.launch.game.LaunchContext
import com.chira.launch.game.RuleEnvironment
import com.chira.launch.install.HashVerifier
import com.chira.launch.net.DownloadArtifact
import com.chira.launch.net.LibraryDownloads
import com.chira.launch.net.LibraryEntry
import com.chira.launch.net.OsRule
import com.chira.launch.net.RuleEntry
import com.chira.launch.net.VersionMetadata
import com.chira.launch.render.ControlProfileSerializer
import com.chira.launch.render.ControlsMath
import com.chira.launch.render.GlfwKeys
import com.chira.launch.render.InputBridge
import com.chira.launch.runtime.LaunchReadiness
import com.chira.launch.runtime.RuntimeManager
import com.chira.launch.update.GitHubUpdater
import net.kdt.pojavlaunch.utils.JREUtils
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class CoreLauncherTests {

    @Test
    fun offlineUuidMatchesMinecraftStandard() {
        // Known RFC 4122 v3 MD5 of "OfflinePlayer:Notch"
        assertEquals("b50ad385-829d-3141-a216-7e7d7539ba7f", OfflineAuth.offlineUuid("Notch"))
        assertTrue(OfflineAuth.isValidUsername("Chira_01"))
        assertFalse(OfflineAuth.isValidUsername("no spaces"))
    }

    @Test
    fun tokenRedactorMasksSensitiveValues() {
        val line = "Authorization: Bearer eyJhbGciOi.secret.token --accessToken tok_123456789"
        val masked = TokenRedactor.mask(line, listOf("myCustomSecret"))
        assertFalse(masked.contains("eyJhbGciOi"))
        assertFalse(masked.contains("tok_123456789"))
        assertTrue(masked.contains("[REDACTED]"))
    }

    @Test
    fun rulesEvaluationHonorsOsAndDisallow() {
        val rules = listOf(
            RuleEntry(action = "allow"),
            RuleEntry(action = "disallow", os = OsRule(name = "osx"))
        )
        assertTrue(LaunchCommandBuilder.matchesRules(rules, RuleEnvironment(osName = "linux", arch = "arm64")))
        assertFalse(LaunchCommandBuilder.matchesRules(rules, RuleEnvironment(osName = "osx", arch = "arm64")))
    }

    @Test
    fun mavenCoordToPathHandlesClassifiersAndExtensions() {
        assertEquals(
            "org/ow2/asm/asm/9.7/asm-9.7.jar",
            LaunchCommandBuilder.mavenCoordToPath("org.ow2.asm:asm:9.7")
        )
        assertEquals(
            "org/lwjgl/lwjgl/3.3.3/lwjgl-3.3.3-natives-linux.jar",
            LaunchCommandBuilder.mavenCoordToPath("org.lwjgl:lwjgl:3.3.3:natives-linux")
        )
        assertEquals(
            "net/minecraftforge/forge/1.20.4/forge-1.20.4-universal.zip",
            LaunchCommandBuilder.mavenCoordToPath("net.minecraftforge:forge:1.20.4:universal@zip")
        )
    }

    @Test
    fun versionMergePrefersChildLibraryVersion() {
        val parent = VersionMetadata(
            id = "1.21.4",
            mainClass = "net.minecraft.client.main.Main",
            libraries = listOf(
                LibraryEntry(name = "org.ow2.asm:asm:9.6"),
                LibraryEntry(name = "com.google.guava:guava:32.1.2-jre")
            )
        )
        val child = VersionMetadata(
            id = "fabric-loader-0.16.9-1.21.4",
            inheritsFrom = "1.21.4",
            mainClass = "net.fabricmc.loader.impl.launch.knot.KnotClient",
            libraries = listOf(
                LibraryEntry(name = "org.ow2.asm:asm:9.7", url = "https://maven.fabricmc.net/")
            )
        )
        val merged = LaunchCommandBuilder.mergeVersions(parent, child)
        assertEquals("net.fabricmc.loader.impl.launch.knot.KnotClient", merged.mainClass)
        assertEquals(2, merged.libraries.size)
        assertTrue(merged.libraries.any { it.name == "org.ow2.asm:asm:9.7" })
        assertFalse(merged.libraries.any { it.name == "org.ow2.asm:asm:9.6" })
    }

    @Test
    fun placeholderSubstitutionReplacesLegacyArgs() {
        val version = VersionMetadata(
            id = "1.12.2",
            minecraftArguments = "--username \${auth_player_name} --version \${version_name} --uuid \${auth_uuid}"
        )
        val cmd = LaunchCommandBuilder.buildCommand(
            javaBinary = "/data/jre-8/bin/java",
            version = version,
            ctx = LaunchContext(
                authPlayerName = "Alex",
                versionName = "1.12.2",
                gameDirectory = "/mc",
                assetsRoot = "/assets",
                assetsIndexName = "1.12",
                authUuid = "0000-1111",
                authAccessToken = "0",
                userType = "legacy",
                versionType = "release",
                nativesDirectory = "/natives",
                classpath = "/mc/client.jar"
            )
        )
        assertTrue(cmd.contains("Alex"))
        assertTrue(cmd.contains("0000-1111"))
        assertFalse(cmd.any { it.contains("\${") })
    }

    @Test
    fun sha1VerifierMatchesKnownDigest() {
        val tmp = File.createTempFile("chira_hash_test", ".txt")
        try {
            tmp.writeText("ChiraLaunch")
            val digest = HashVerifier.digestHex(tmp, "SHA-1")
            assertEquals(40, digest.length)
            assertTrue(HashVerifier.matches(tmp, digest, "SHA-1"))
            assertFalse(HashVerifier.matches(tmp, "0".repeat(40), "SHA-1"))
        } finally {
            tmp.delete()
        }
    }

    @Test
    fun joystickDeadzoneAndSprintLockMath() {
        val idle = ControlsMath.evaluateJoystick(0.05f, -0.05f, deadzone = 0.18f)
        assertFalse(idle.w || idle.a || idle.s || idle.d || idle.sprintLocked)

        val sprint = ControlsMath.evaluateJoystick(0.0f, -0.98f, deadzone = 0.18f, sprintLockEnabled = true)
        assertTrue(sprint.w && sprint.sprintLocked)
        assertFalse(sprint.s)

        val diag = ControlsMath.evaluateJoystick(0.7f, -0.7f, deadzone = 0.18f)
        assertTrue(diag.w && diag.d)
    }

    @Test
    fun comboButtonReleasesInLifoOrder() {
        val events = mutableListOf<Pair<Int, Int>>()
        val fakeBridge = object : InputBridge {
            override fun sendKey(glfwKey: Int, action: Int, mods: Int) { events += glfwKey to action }
            override fun sendMouseButton(button: Int, action: Int) = Unit
            override fun sendCursorPos(x: Double, y: Double) = Unit
            override fun sendScroll(dx: Double, dy: Double) = Unit
            override fun sendChar(codepoint: Int) = Unit
        }
        val combo = listOf(GlfwKeys.KEY_LEFT_CONTROL, GlfwKeys.KEY_LEFT_SHIFT, GlfwKeys.KEY_Q)
        ControlsMath.dispatchCombo(combo, pressed = true, bridge = fakeBridge)
        ControlsMath.dispatchCombo(combo, pressed = false, bridge = fakeBridge)
        assertEquals(
            listOf(
                GlfwKeys.KEY_LEFT_CONTROL to 1,
                GlfwKeys.KEY_LEFT_SHIFT to 1,
                GlfwKeys.KEY_Q to 1,
                GlfwKeys.KEY_Q to 0,
                GlfwKeys.KEY_LEFT_SHIFT to 0,
                GlfwKeys.KEY_LEFT_CONTROL to 0
            ),
            events
        )
    }

    @Test
    fun corruptControlProfileFallsBackSafely() {
        val parsed = ControlProfileSerializer.parseOrDefault("{not valid json!!!")
        assertEquals("default", parsed.id)
        assertTrue(parsed.elements.isNotEmpty())
    }

    @Test
    fun gitHubUpdaterValidatesRepoSlugBranchAndManifest() {
        assertTrue(GitHubUpdater.isValidRepoSlug("chiragnishad010-cmyk/ChiraLaunch"))
        assertFalse(GitHubUpdater.isValidRepoSlug("https://evil.example/repo"))
        assertTrue(GitHubUpdater.isValidBranch("main"))
        assertFalse(GitHubUpdater.isValidBranch("main; rm -rf"))
        assertTrue(GitHubUpdater.isValidSha("358e4e2"))
        assertFalse(GitHubUpdater.isValidSha("local"))

        val manifest = GitHubUpdater.parseManifest(
            """{"repo":"chiragnishad010-cmyk/ChiraLaunch","commitSha":"abcdef1234567","apkFileName":"ChiraLaunch.apk","changedFiles":["app/src/main/java/MainActivity.kt"]}"""
        )
        assertNotNull(manifest)
        assertEquals("ChiraLaunch.apk", manifest?.apkFileName)
        assertEquals(1, manifest?.changedFiles?.size)
    }

    @Test
    fun nativeClassifierLibraryResolvesWithoutPlainJar404() {
        val lwjglNative = LibraryEntry(
            name = "org.lwjgl.lwjgl:lwjgl-platform:2.9.1",
            natives = mapOf("linux" to "natives-linux", "windows" to "natives-windows"),
            rules = listOf(
                RuleEntry(action = "allow"),
                RuleEntry(action = "disallow", os = OsRule(name = "osx"))
            ),
            downloads = LibraryDownloads(
                artifact = null,
                classifiers = mapOf(
                    "natives-linux" to DownloadArtifact(
                        path = "org/lwjgl/lwjgl/lwjgl-platform/2.9.1/lwjgl-platform-2.9.1-natives-linux.jar",
                        sha1 = "aa90d0f3e60870f0",
                        size = 1234L,
                        url = "https://libraries.minecraft.net/org/lwjgl/lwjgl/lwjgl-platform/2.9.1/lwjgl-platform-2.9.1-natives-linux.jar"
                    )
                )
            )
        )
        val resolved = LaunchCommandBuilder.resolveLibraryDownloads(
            lwjglNative,
            RuleEnvironment(osName = "linux", arch = "arm64")
        )
        assertEquals(1, resolved.size)
        assertTrue(resolved.first().url.endsWith("lwjgl-platform-2.9.1-natives-linux.jar"))

        val archRules = listOf(RuleEntry(action = "allow", os = OsRule(name = "linux", arch = "aarch64")))
        assertTrue(LaunchCommandBuilder.matchesRules(archRules, RuleEnvironment(osName = "linux", arch = "arm64")))
    }

    @Test
    fun runtimeInferenceAndReadinessChecks() {
        assertEquals(8, RuntimeManager.inferRequiredJavaMajor("1.8"))
        assertEquals(8, RuntimeManager.inferRequiredJavaMajor("1.16.5"))
        assertEquals(17, RuntimeManager.inferRequiredJavaMajor("1.19.4"))
        assertEquals(17, RuntimeManager.inferRequiredJavaMajor("1.20.4"))
        assertEquals(21, RuntimeManager.inferRequiredJavaMajor("1.20.5"))
        assertEquals(21, RuntimeManager.inferRequiredJavaMajor("1.21.4"))
        assertEquals(21, RuntimeManager.inferRequiredJavaMajor("24w14a"))

        assertEquals("jre", RuntimeManager.jreAssetDirForMajor(8))
        assertEquals("jre-new", RuntimeManager.jreAssetDirForMajor(17))
        assertEquals("jre-21", RuntimeManager.jreAssetDirForMajor(21))
        assertEquals("arm64", RuntimeManager.pickTarballArch(listOf("arm64-v8a", "armeabi-v7a")))
        assertEquals("x86_64", RuntimeManager.pickTarballArch(listOf("x86_64")))

        val tmpDir = File.createTempFile("chira_rt_test", "").apply {
            delete()
            mkdirs()
        }
        try {
            val rm = RuntimeManager(tmpDir)
            val missing = rm.checkReadiness(requiredJavaMajor = 8, rendererId = "gl4es")
            assertTrue(missing is LaunchReadiness.MissingComponents)
            val missingIds = (missing as LaunchReadiness.MissingComponents).missing.map { it.id }
            assertTrue("jre-8-arm64" in missingIds)
            assertTrue("gl4es-arm64" in missingIds)
            assertTrue("glfw-bridge-arm64" in missingIds)
        } finally {
            tmpDir.deleteRecursively()
        }
    }

    @Test
    fun jreUtilsAndSplitCommandDetectLayouts() {
        val jre8Root = File.createTempFile("chira_jre8_layout", "").apply {
            delete()
            File(this, "lib/aarch64/server").mkdirs()
        }
        val jre17Root = File.createTempFile("chira_jre17_layout", "").apply {
            delete()
            File(this, "lib/server").mkdirs()
        }
        try {
            assertEquals("lib/aarch64", JREUtils.findJreLibSubdir(jre8Root.absolutePath))
            assertEquals("lib", JREUtils.findJreLibSubdir(jre17Root.absolutePath))
        } finally {
            jre8Root.deleteRecursively()
            jre17Root.deleteRecursively()
        }

        val version = VersionMetadata(
            id = "1.8",
            mainClass = "net.minecraft.client.main.Main",
            minecraftArguments = "--username \${auth_player_name}"
        )
        val split = LaunchCommandBuilder.buildSplitCommand(
            version = version,
            ctx = LaunchContext(
                authPlayerName = "PlayerOne",
                versionName = "1.8",
                gameDirectory = "/mc",
                assetsRoot = "/assets",
                assetsIndexName = "1.8",
                authUuid = "uuid",
                authAccessToken = "0",
                userType = "legacy",
                versionType = "release",
                nativesDirectory = "/natives",
                classpath = "/mc/client.jar"
            )
        )
        assertEquals("net.minecraft.client.main.Main", split.mainClass)
        assertTrue(split.gameArgs.contains("PlayerOne"))
        assertTrue(split.jvmArgs.contains("-Xmx2048M"))
    }
}
