package com.chira.launch.net

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement

object ChiraJson {
    val instance: Json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
        prettyPrint = true
    }
}

@Serializable
data class VersionManifestV2(
    val latest: LatestVersions,
    val versions: List<VersionSummary>
)

@Serializable
data class LatestVersions(
    val release: String,
    val snapshot: String
)

@Serializable
data class VersionSummary(
    val id: String,
    val type: String,
    val url: String,
    val time: String,
    val releaseTime: String,
    val sha1: String = "",
    val complianceLevel: Int = 0
)

@Serializable
data class VersionMetadata(
    val id: String,
    val inheritsFrom: String? = null,
    val type: String = "release",
    val mainClass: String = "net.minecraft.client.main.Main",
    val assets: String? = null,
    val assetIndex: AssetIndexRef? = null,
    val javaVersion: JavaVersionSpec? = null,
    val downloads: VersionDownloads? = null,
    val libraries: List<LibraryEntry> = emptyList(),
    val minecraftArguments: String? = null,
    val arguments: ArgumentsBlock? = null
)

@Serializable
data class AssetIndexRef(
    val id: String,
    val sha1: String,
    val size: Long,
    val totalSize: Long = 0L,
    val url: String
)

@Serializable
data class JavaVersionSpec(
    val component: String = "java-runtime-delta",
    val majorVersion: Int = 21
)

@Serializable
data class VersionDownloads(
    val client: DownloadArtifact? = null
)

@Serializable
data class DownloadArtifact(
    val path: String? = null,
    val sha1: String = "",
    val size: Long = 0L,
    val url: String
)

@Serializable
data class LibraryEntry(
    val name: String,
    val url: String? = null,
    val downloads: LibraryDownloads? = null,
    val rules: List<RuleEntry> = emptyList(),
    val natives: Map<String, String> = emptyMap(),
    val extract: ExtractRules? = null
)

@Serializable
data class LibraryDownloads(
    val artifact: DownloadArtifact? = null,
    val classifiers: Map<String, DownloadArtifact> = emptyMap()
)

@Serializable
data class ExtractRules(
    val exclude: List<String> = emptyList()
)

@Serializable
data class RuleEntry(
    val action: String, // "allow" or "disallow"
    val os: OsRule? = null,
    val features: Map<String, Boolean> = emptyMap()
)

@Serializable
data class OsRule(
    val name: String? = null,
    val arch: String? = null,
    val version: String? = null
)

@Serializable
data class ArgumentsBlock(
    val game: List<JsonElement> = emptyList(),
    val jvm: List<JsonElement> = emptyList()
)

@Serializable
data class ModrinthSearchResponse(
    val hits: List<ModrinthProjectHit> = emptyList(),
    val offset: Int = 0,
    val limit: Int = 20,
    @SerialName("total_hits") val totalHits: Int = 0
)

@Serializable
data class ModrinthProjectHit(
    @SerialName("project_id") val projectId: String,
    val slug: String,
    val title: String,
    val description: String = "",
    val author: String = "",
    val downloads: Long = 0L,
    @SerialName("icon_url") val iconUrl: String? = null,
    val categories: List<String> = emptyList(),
    val versions: List<String> = emptyList()
)

@Serializable
data class ModrinthVersion(
    val id: String,
    @SerialName("project_id") val projectId: String = "",
    val name: String = "",
    @SerialName("version_number") val versionNumber: String = "",
    @SerialName("game_versions") val gameVersions: List<String> = emptyList(),
    val loaders: List<String> = emptyList(),
    val files: List<ModrinthFile> = emptyList()
)

@Serializable
data class ModrinthFile(
    val hashes: ModrinthHashes = ModrinthHashes(),
    val url: String,
    val filename: String,
    val primary: Boolean = false,
    val size: Long = 0L
)

@Serializable
data class ModrinthHashes(
    val sha512: String = "",
    val sha1: String = ""
)
