package com.chira.launch.game

import com.chira.launch.net.ArgumentsBlock
import com.chira.launch.net.LibraryEntry
import com.chira.launch.net.RuleEntry
import com.chira.launch.net.VersionMetadata
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

data class RuleEnvironment(
    val osName: String = "linux",
    val arch: String = "arm64",
    val features: Map<String, Boolean> = emptyMap()
)

data class LaunchContext(
    val authPlayerName: String,
    val versionName: String,
    val gameDirectory: String,
    val assetsRoot: String,
    val assetsIndexName: String,
    val authUuid: String,
    val authAccessToken: String,
    val userType: String,
    val versionType: String,
    val nativesDirectory: String,
    val launcherName: String = "ChiraLaunch",
    val launcherVersion: String = "0.1.0",
    val classpath: String,
    val resolutionWidth: Int = 1280,
    val resolutionHeight: Int = 720,
    val ramMb: Int = 2048,
    val customJvmArgs: List<String> = emptyList(),
    val customGameArgs: List<String> = emptyList()
)

data class ResolvedLibraryArtifact(
    val relativePath: String,
    val url: String,
    val sha1: String = "",
    val size: Long = 0L
)

object LaunchCommandBuilder {

    private fun matchesArch(ruleArch: String?, envArch: String): Boolean {
        if (ruleArch == null) return true
        if (ruleArch.equals(envArch, ignoreCase = true)) return true
        val normRule = if (ruleArch.equals("aarch64", ignoreCase = true)) "arm64" else ruleArch.lowercase()
        val normEnv = if (envArch.equals("aarch64", ignoreCase = true)) "arm64" else envArch.lowercase()
        return normRule == normEnv
    }

    /** Evaluates Mojang rule arrays; empty rules always match. */
    fun matchesRules(rules: List<RuleEntry>, env: RuleEnvironment): Boolean {
        if (rules.isEmpty()) return true
        var allowed = false
        for (rule in rules) {
            val osMatches = rule.os == null || (
                (rule.os.name == null || rule.os.name.equals(env.osName, ignoreCase = true)) &&
                    matchesArch(rule.os.arch, env.arch)
                )
            val featuresMatch = rule.features.all { (key, expected) ->
                (env.features[key] ?: false) == expected
            }
            if (osMatches && featuresMatch) {
                allowed = rule.action == "allow"
            }
        }
        return allowed
    }

    /** Converts Maven coordinates group:artifact:version[:classifier][@ext] to relative repository path. */
    fun mavenCoordToPath(coord: String): String {
        val (base, ext) = if ('@' in coord) {
            val parts = coord.split('@', limit = 2)
            parts[0] to parts[1]
        } else {
            coord to "jar"
        }
        val segments = base.split(':')
        require(segments.size in 3..4) { "Invalid Maven coordinate: $coord" }
        val groupPath = segments[0].replace('.', '/')
        val artifact = segments[1]
        val version = segments[2]
        val classifier = if (segments.size == 4) "-${segments[3]}" else ""
        return "$groupPath/$artifact/$version/$artifact-$version$classifier.$ext"
    }

    /** Key used for deduplicating libraries when merging inheritsFrom child + parent versions. */
    fun libraryDedupeKey(coord: String): String {
        val base = coord.substringBefore('@')
        val parts = base.split(':')
        if (parts.size < 3) return base
        return if (parts.size >= 4) "${parts[0]}:${parts[1]}:${parts[3]}" else "${parts[0]}:${parts[1]}"
    }

    /** Derives a download URL for libraries lacking an explicit downloads.artifact object. */
    fun resolveLibraryUrl(lib: LibraryEntry): String {
        lib.downloads?.artifact?.url?.let { return it }
        val repo = (lib.url ?: "https://libraries.minecraft.net/").trimEnd('/')
        return "$repo/${mavenCoordToPath(lib.name)}"
    }

    /**
     * Resolves all downloadable artifacts for a library entry in the given [env],
     * including legacy Mojang native classifiers (e.g. lwjgl-platform natives-linux)
     * without falling back to nonexistent plain JAR URLs.
     */
    fun resolveLibraryDownloads(
        lib: LibraryEntry,
        env: RuleEnvironment = RuleEnvironment()
    ): List<ResolvedLibraryArtifact> {
        if (!matchesRules(lib.rules, env)) return emptyList()
        val resolved = mutableListOf<ResolvedLibraryArtifact>()
        val downloads = lib.downloads
        if (downloads == null) {
            if (lib.natives.isEmpty()) {
                resolved += ResolvedLibraryArtifact(
                    relativePath = mavenCoordToPath(lib.name),
                    url = resolveLibraryUrl(lib)
                )
            } else {
                val nativeTemplate = lib.natives[env.osName]
                if (!nativeTemplate.isNullOrBlank()) {
                    val classifier = nativeTemplate.replace("\${arch}", "64")
                    val repo = (lib.url ?: "https://libraries.minecraft.net/").trimEnd('/')
                    val path = mavenCoordToPath("${lib.name}:$classifier")
                    resolved += ResolvedLibraryArtifact(relativePath = path, url = "$repo/$path")
                }
            }
            return resolved
        }

        downloads.artifact?.let { artifact ->
            if (artifact.url.isNotBlank()) {
                resolved += ResolvedLibraryArtifact(
                    relativePath = artifact.path?.takeIf { it.isNotBlank() } ?: mavenCoordToPath(lib.name),
                    url = artifact.url,
                    sha1 = artifact.sha1,
                    size = artifact.size
                )
            }
        }

        val nativeTemplate = lib.natives[env.osName]
        if (!nativeTemplate.isNullOrBlank()) {
            val classifierKey = nativeTemplate.replace("\${arch}", "64")
            val classifierArtifact = downloads.classifiers[classifierKey]
            if (classifierArtifact != null && classifierArtifact.url.isNotBlank()) {
                resolved += ResolvedLibraryArtifact(
                    relativePath = classifierArtifact.path?.takeIf { it.isNotBlank() }
                        ?: mavenCoordToPath("${lib.name}:$classifierKey"),
                    url = classifierArtifact.url,
                    sha1 = classifierArtifact.sha1,
                    size = classifierArtifact.size
                )
            }
        }
        return resolved
    }

    /** Merges a loader version JSON (child) over its Mojang parent, with child libraries winning. */
    fun mergeVersions(parent: VersionMetadata, child: VersionMetadata): VersionMetadata {
        val deduped = LinkedHashMap<String, LibraryEntry>()
        for (lib in child.libraries) {
            deduped[libraryDedupeKey(lib.name)] = lib
        }
        for (lib in parent.libraries) {
            deduped.putIfAbsent(libraryDedupeKey(lib.name), lib)
        }

        val mergedArgs = if (parent.arguments != null || child.arguments != null) {
            ArgumentsBlock(
                jvm = (parent.arguments?.jvm.orEmpty()) + (child.arguments?.jvm.orEmpty()),
                game = (parent.arguments?.game.orEmpty()) + (child.arguments?.game.orEmpty())
            )
        } else null

        return parent.copy(
            id = child.id,
            inheritsFrom = null,
            type = child.type,
            mainClass = child.mainClass.ifBlank { parent.mainClass },
            libraries = deduped.values.toList(),
            minecraftArguments = child.minecraftArguments ?: parent.minecraftArguments,
            arguments = mergedArgs,
            javaVersion = child.javaVersion ?: parent.javaVersion
        )
    }

    fun substitute(template: String, values: Map<String, String>): String {
        var out = template
        for ((k, v) in values) {
            out = out.replace("\${$k}", v)
        }
        return out
    }

    data class SplitCommand(
        val jvmArgs: List<String>,
        val mainClass: String,
        val gameArgs: List<String>
    )

    fun buildSplitCommand(
        version: VersionMetadata,
        ctx: LaunchContext,
        env: RuleEnvironment = RuleEnvironment()
    ): SplitCommand {
        val placeholders = mapOf(
            "auth_player_name" to ctx.authPlayerName,
            "version_name" to ctx.versionName,
            "game_directory" to ctx.gameDirectory,
            "assets_root" to ctx.assetsRoot,
            "game_assets" to ctx.assetsRoot,
            "assets_index_name" to ctx.assetsIndexName,
            "auth_uuid" to ctx.authUuid,
            "auth_access_token" to ctx.authAccessToken,
            "auth_session" to "token:${ctx.authAccessToken}:${ctx.authUuid}",
            "user_type" to ctx.userType,
            "user_properties" to "{}",
            "version_type" to ctx.versionType,
            "natives_directory" to ctx.nativesDirectory,
            "launcher_name" to ctx.launcherName,
            "launcher_version" to ctx.launcherVersion,
            "classpath" to ctx.classpath,
            "classpath_separator" to ":",
            "resolution_width" to ctx.resolutionWidth.toString(),
            "resolution_height" to ctx.resolutionHeight.toString()
        )

        val jvmArgs = mutableListOf<String>()
        val xms = (ctx.ramMb / 2).coerceAtLeast(256)
        jvmArgs += "-Xms${xms}M"
        jvmArgs += "-Xmx${ctx.ramMb}M"
        jvmArgs += ctx.customJvmArgs.filter { it.isNotBlank() }

        val modern = version.arguments
        if (modern != null && modern.jvm.isNotEmpty()) {
            jvmArgs += flattenArguments(modern.jvm, env).map { substitute(it, placeholders) }
        } else {
            jvmArgs += "-Djava.library.path=${ctx.nativesDirectory}"
            jvmArgs += "-cp"
            jvmArgs += ctx.classpath
        }

        val gameArgs = mutableListOf<String>()
        if (modern != null && modern.game.isNotEmpty()) {
            gameArgs += flattenArguments(modern.game, env).map { substitute(it, placeholders) }
        } else if (!version.minecraftArguments.isNullOrBlank()) {
            gameArgs += version.minecraftArguments
                .trim()
                .split(Regex("\\s+"))
                .map { substitute(it, placeholders) }
        }
        gameArgs += ctx.customGameArgs.filter { it.isNotBlank() }

        return SplitCommand(
            jvmArgs = jvmArgs,
            mainClass = version.mainClass,
            gameArgs = gameArgs
        )
    }

    fun buildCommand(
        javaBinary: String,
        version: VersionMetadata,
        ctx: LaunchContext,
        env: RuleEnvironment = RuleEnvironment()
    ): List<String> {
        val split = buildSplitCommand(version, ctx, env)
        return buildList {
            add(javaBinary)
            addAll(split.jvmArgs)
            add(split.mainClass)
            addAll(split.gameArgs)
        }
    }

    private fun flattenArguments(elements: List<kotlinx.serialization.json.JsonElement>, env: RuleEnvironment): List<String> {
        val result = mutableListOf<String>()
        for (el in elements) {
            when (el) {
                is JsonPrimitive -> result += el.content
                is JsonObject -> {
                    val rulesArray = el["rules"]?.jsonArray.orEmpty().mapNotNull { parseRule(it.jsonObject) }
                    if (!matchesRules(rulesArray, env)) continue
                    when (val value = el["value"]) {
                        is JsonPrimitive -> result += value.content
                        is JsonArray -> value.forEach { item -> result += item.jsonPrimitive.content }
                        else -> Unit
                    }
                }
                else -> Unit
            }
        }
        return result
    }

    private fun parseRule(obj: JsonObject): RuleEntry? {
        val action = obj["action"]?.jsonPrimitive?.content ?: return null
        val osObj = obj["os"]?.jsonObject
        val os = osObj?.let {
            com.chira.launch.net.OsRule(
                name = it["name"]?.jsonPrimitive?.content,
                arch = it["arch"]?.jsonPrimitive?.content,
                version = it["version"]?.jsonPrimitive?.content
            )
        }
        val features = obj["features"]?.jsonObject
            ?.mapValues { (_, v) -> v.jsonPrimitive.booleanOrNull ?: false }
            .orEmpty()
        return RuleEntry(action = action, os = os, features = features)
    }
}
