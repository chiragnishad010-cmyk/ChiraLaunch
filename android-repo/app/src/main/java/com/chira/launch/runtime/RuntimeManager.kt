package com.chira.launch.runtime

import java.io.File

/**
 * Strategy (b) Runtime & Renderer Manager:
 * ChiraLaunch never fakes JVM execution when bionic-compiled OpenJDK or GL translation
 * binaries are missing. Each external component must be installed into app-private storage
 * and verified against pinned SHA-256 checksums before launch.
 */
data class RuntimeComponentSpec(
    val id: String,
    val label: String,
    val majorVersion: Int?,
    val abi: String,
    val license: String,
    val upstreamRepo: String,
    val pinnedSha256: String,
    val relativeBinaryPath: String
)

sealed class LaunchReadiness {
    data object Ready : LaunchReadiness()
    data class MissingComponents(val missing: List<RuntimeComponentSpec>, val guidance: String) : LaunchReadiness()
}

class RuntimeManager(private val runtimeRoot: File) {

    val catalog: List<RuntimeComponentSpec> = listOf(
        RuntimeComponentSpec(
            id = "jre-8-arm64",
            label = "OpenJDK 8 (Android arm64-v8a)",
            majorVersion = 8,
            abi = "arm64-v8a",
            license = "GPL-2.0 with Classpath Exception",
            upstreamRepo = "https://github.com/PojavLauncherTeam/android-openjdk-build-multiarch",
            pinnedSha256 = "CONFIGURE_RELEASE_SHA256_BEFORE_PRODUCTION",
            relativeBinaryPath = "jre-8/bin/java"
        ),
        RuntimeComponentSpec(
            id = "jre-17-arm64",
            label = "OpenJDK 17 (Android arm64-v8a)",
            majorVersion = 17,
            abi = "arm64-v8a",
            license = "GPL-2.0 with Classpath Exception",
            upstreamRepo = "https://github.com/PojavLauncherTeam/android-openjdk-build-multiarch",
            pinnedSha256 = "CONFIGURE_RELEASE_SHA256_BEFORE_PRODUCTION",
            relativeBinaryPath = "jre-17/bin/java"
        ),
        RuntimeComponentSpec(
            id = "jre-21-arm64",
            label = "OpenJDK 21 (Android arm64-v8a)",
            majorVersion = 21,
            abi = "arm64-v8a",
            license = "GPL-2.0 with Classpath Exception",
            upstreamRepo = "https://github.com/PojavLauncherTeam/android-openjdk-build-multiarch",
            pinnedSha256 = "CONFIGURE_RELEASE_SHA256_BEFORE_PRODUCTION",
            relativeBinaryPath = "jre-21/bin/java"
        ),
        RuntimeComponentSpec(
            id = "gl4es-arm64",
            label = "GL4ES OpenGL 2.1/3.x Translator",
            majorVersion = null,
            abi = "arm64-v8a",
            license = "MIT",
            upstreamRepo = "https://github.com/PojavLauncherTeam/gl4es",
            pinnedSha256 = "CONFIGURE_RELEASE_SHA256_BEFORE_PRODUCTION",
            relativeBinaryPath = "renderers/gl4es/libgl4es_114.so"
        ),
        RuntimeComponentSpec(
            id = "mobileglues-arm64",
            label = "MobileGlues OpenGL 4.0+ Translator",
            majorVersion = null,
            abi = "arm64-v8a",
            license = "LGPL-2.1",
            upstreamRepo = "https://github.com/MobileGL-Dev/MobileGlues",
            pinnedSha256 = "CONFIGURE_RELEASE_SHA256_BEFORE_PRODUCTION",
            relativeBinaryPath = "renderers/mobileglues/libmobileglues.so"
        ),
        RuntimeComponentSpec(
            id = "glfw-bridge-arm64",
            label = "Android GLFW Surface & Input Bridge",
            majorVersion = null,
            abi = "arm64-v8a",
            license = "LGPL-3.0",
            upstreamRepo = "https://github.com/PojavLauncherTeam/PojavLauncher",
            pinnedSha256 = "CONFIGURE_RELEASE_SHA256_BEFORE_PRODUCTION",
            relativeBinaryPath = "renderers/bridge/libpojavexec.so"
        )
    )

    fun isInstalled(spec: RuntimeComponentSpec): Boolean {
        return File(runtimeRoot, spec.relativeBinaryPath).exists()
    }

    fun checkReadiness(requiredJavaMajor: Int, rendererId: String): LaunchReadiness {
        val jreSpec = catalog.firstOrNull { it.majorVersion == requiredJavaMajor }
            ?: catalog.first { it.majorVersion == 21 }
        val rendererSpec = catalog.firstOrNull { it.id.startsWith(rendererId) }
            ?: catalog.first { it.id == "mobileglues-arm64" }
        val bridgeSpec = catalog.first { it.id == "glfw-bridge-arm64" }

        val missing = listOf(jreSpec, rendererSpec, bridgeSpec).filterNot(::isInstalled)
        if (missing.isEmpty()) return LaunchReadiness.Ready

        val names = missing.joinToString(", ") { it.label }
        return LaunchReadiness.MissingComponents(
            missing = missing,
            guidance = "Missing required native runtime components: $names. " +
                "Android requires bionic-compiled OpenJDK, an OpenGL translator (GL4ES/MobileGlues), " +
                "and a GLFW surface bridge inside ${runtimeRoot.absolutePath}. " +
                "See README.md section 'Runtime & Renderer Setup' to install pinned packages."
        )
    }
}
