package com.chira.launch.auth

import java.nio.charset.StandardCharsets
import java.util.UUID

object OfflineAuth {
    private val usernamePattern = Regex("^[A-Za-z0-9_]{3,16}$")

    fun isValidUsername(username: String): Boolean = usernamePattern.matches(username.trim())

    /**
     * Generates the standard Minecraft offline-mode UUID (RFC 4122 v3 MD5)
     * from the literal UTF-8 bytes of "OfflinePlayer:<username>".
     * Intended strictly for singleplayer worlds and offline-mode servers.
     */
    fun offlineUuid(username: String): String {
        val trimmed = username.trim()
        val seed = "OfflinePlayer:$trimmed".toByteArray(StandardCharsets.UTF_8)
        return UUID.nameUUIDFromBytes(seed).toString()
    }
}

object TokenRedactor {
    private val bearerRegex = Regex("(?i)(Bearer\\s+)[A-Za-z0-9._~+/=-]+")
    private val accessTokenArgRegex = Regex("(--accessToken\\s+)(\\S+)")
    private val jsonTokenRegex = Regex("(?i)(\"(?:access_token|refresh_token|token)\"\\s*:\\s*\")([^\"]+)(\")")

    fun mask(raw: String, explicitSecrets: Collection<String> = emptyList()): String {
        var result = raw
            .replace(bearerRegex, "$1[REDACTED]")
            .replace(accessTokenArgRegex, "$1[REDACTED]")
            .replace(jsonTokenRegex, "$1[REDACTED]$3")

        for (secret in explicitSecrets) {
            if (secret.length >= 6) {
                result = result.replace(secret, "[REDACTED]")
            }
        }
        return result
    }
}
