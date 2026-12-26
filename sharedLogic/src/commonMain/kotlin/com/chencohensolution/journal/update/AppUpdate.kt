package com.chencohensolution.journal.update

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/** A release of the app on GitHub: its version, its APK's address, size and SHA-256. */
data class AppRelease(val version: String, val apkUrl: String, val size: Long, val sha256: String)

/**
 * App updates (docs/releases.md, "Updates on the phone"): the app reads the repository's latest release and offers it
 * when it is newer than itself. The download and the install are the platform's.
 */
object AppUpdate {
    private const val APK = "journal-android.apk"

    private val json = Json { ignoreUnknownKeys = true }

    /**
     * What GitHub's API answered for the latest release ([body]), if it is one to offer the app whose version code is
     * [currentCode]: a dated version (v2026.12.26.2) above it, with an APK at an https address and its SHA-256. Null for
     * anything else; throws when the body isn't JSON (a network's sign-in page), so a check says it failed.
     */
    fun offer(body: String, currentCode: Long): AppRelease? {
        val release = json.decodeFromString<GitHubRelease>(body)
        if (release.draft || release.prerelease) return null
        val version = release.tag.removePrefix("v")
        val code = versionCode(version) ?: return null
        if (code <= currentCode) return null
        val apk = release.assets.firstOrNull { it.name == APK } ?: return null
        if (!apk.url.startsWith("https://")) return null
        val sha = apk.digest?.takeIf { it.startsWith("sha256:") }?.removePrefix("sha256:")?.lowercase() ?: return null
        if (sha.length != 64 || !sha.all { it in '0'..'9' || it in 'a'..'f' }) return null
        return AppRelease(version, apk.url, apk.size, sha)
    }

    /** 2026.12.26 → 2026122600, 2026.12.26.2 → 2026122602, as androidApp/build.gradle.kts and the release count it. */
    fun versionCode(version: String): Long? {
        val match = VERSION.matchEntire(version) ?: return null
        val (year, month, day, number) = match.destructured
        return (year + month + day).toLong() * 100 + (number.toLongOrNull() ?: 0)
    }

    private val VERSION = Regex("""(20\d\d)\.(\d\d)\.(\d\d)(?:\.(\d{1,2}))?""")

    @Serializable
    private data class GitHubRelease(
        @SerialName("tag_name") val tag: String,
        val draft: Boolean = false,
        val prerelease: Boolean = false,
        val assets: List<GitHubAsset> = emptyList(),
    )

    @Serializable
    private data class GitHubAsset(
        val name: String,
        val size: Long = 0,
        val digest: String? = null,
        @SerialName("browser_download_url") val url: String = "",
    )
}
