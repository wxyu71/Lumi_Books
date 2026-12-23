package com.huangder.lumibooks.util

import android.util.Log
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URI
import java.net.URL

/**
 * Remote notice and update checker.
 *
 * Only an explicit manual check reads the fork's static policy configuration and
 * GitHub Releases API. Update availability comes exclusively from a published
 * prerelease containing the signed Community APK, never from an unreleased
 * version string in app-config.json or the original author's server.
 *
 * Config URL:
 * https://raw.githubusercontent.com/wxyu71/Lumi_Books/main/docs/app-config.json
 */
object UpdateChecker {

    private const val TAG = "UpdateChecker"

    /** Community has one release stream: the signed Beta from this fork. */
    enum class Channel(val storageValue: String) {
        STABLE("stable"), BETA("beta");
        companion object {
            fun fromStorage(@Suppress("UNUSED_PARAMETER") value: String?): Channel = BETA
        }
    }

    /** GitHub repository Raw config URL. Do not use a custom domain for mobile reliability. */
    private const val CONFIG_URL = "https://raw.githubusercontent.com/wxyu71/Lumi_Books/main/docs/app-config.json"
    private const val BETA_RELEASES_API = "https://api.github.com/repos/wxyu71/Lumi_Books/releases?per_page=100"
    private const val BETA_RELEASES_URL = "https://github.com/wxyu71/Lumi_Books/releases"

    /** Network request timeout. */
    private const val TIMEOUT_MS = 10_000

    // Public models: keep fields compatible with the old update_config.json and the new app-config.json.

    /** Remote notice config. */
    data class NoticeConfig(
        val id: String,
        val enabled: Boolean,
        val minVersionCode: Long,
        val maxVersionCode: Long,
        val title: String,
        val message: String,
        val imageUrl: String? = null
    )

    /** Remote update config. */
    data class UpdateConfig(
        val latestVersion: String,
        val latestVersionCode: Long,
        val releaseUrl: String,
        val updateTitle: String,
        val updateMessage: String,
        val changelog: String,
        val forceUpdateBelowVersionCode: Long,
        val termsVersion: Int,
        val privacyVersion: Int,
        val notice: NoticeConfig?,
        val remoteFonts: List<RemoteFontConfig> = emptyList(),
        val blockedOpdsUrls: List<String> = emptyList()
    )

    /** Remote downloadable font config (docs/app-config.json "fonts" section). */
    internal data class PublishedBeta(
        val version: String,
        val releaseUrl: String,
        val notes: String,
        val major: Int,
        val minor: Int,
        val patch: Int,
        val betaNumber: Int
    )

    data class RemoteFontConfig(
        val key: String,
        val version: Int,
        val fileName: String,
        val sizeBytes: Long,
        val urls: List<String>
    )

    /** Evaluated remote check result. */
    data class CheckResult(
        val hasAppUpdate: Boolean = false,
        val isForceUpdate: Boolean = false,
        val appVersion: String = "",
        val latestVersionCode: Long = 0L,
        val releaseUrl: String = "",
        val updateTitle: String = "",
        val updateMessage: String = "",
        val changelog: String = "",
        val notice: NoticeConfig? = null,
        val hasTermsUpdate: Boolean = false,
        val termsVersion: Int = 0,
        val hasPrivacyUpdate: Boolean = false,
        val privacyVersion: Int = 0,
        val isNetworkError: Boolean = false,
        val isBeta: Boolean = hasAppUpdate
    )

    // Public models: keep fields compatible with the old update_config.json and the new app-config.json.

    /**
     * Fetch static config from GitHub Raw.
     * @return UpdateConfig on success, or null for network/JSON failures.
     */
    suspend fun fetchUpdateConfig(): UpdateConfig? {
        return withContext(Dispatchers.IO) {
            fetchConfiguredUpdate()
        }
    }

    private fun fetchConfiguredUpdate(): UpdateConfig? {
        return try {
            val cacheBustedUrl = "$CONFIG_URL?t=${System.currentTimeMillis() / (60 * 60 * 1000)}"
            val json = JSONObject(openJsonConnection(cacheBustedUrl))
            val noticeJson = json.optJSONObject("notice")
            // Fail closed on network/API errors. A version advertised by static JSON
            // must never become an update before its signed GitHub asset exists.
            val published = selectLatestPublishedBeta(JSONArray(openJsonConnection(BETA_RELEASES_API)), android.os.Build.SUPPORTED_ABIS.toList())

            UpdateConfig(
                latestVersion = published?.version.orEmpty(),
                latestVersionCode = 0L, // compare semver + Beta ordinal, not stale JSON versionCode
                releaseUrl = published?.releaseUrl ?: BETA_RELEASES_URL,
                updateTitle = "Lumi Community Beta",
                updateMessage = "",
                changelog = published?.notes.orEmpty(),
                forceUpdateBelowVersionCode = 0L,
                termsVersion = json.optInt("terms_version", 0),
                privacyVersion = json.optInt("privacy_version", 0),
                notice = parseNotice(noticeJson),
                remoteFonts = parseRemoteFonts(json.optJSONArray("fonts")),
                blockedOpdsUrls = json.optJSONArray("blocked_opds_urls")?.let { array ->
                    (0 until array.length()).mapNotNull { index ->
                        array.optString(index).trim().takeIf(String::isNotBlank)
                    }
                }.orEmpty()
            )
        } catch (e: Exception) {
            Log.w(TAG, "Failed to fetch update config: ${e.message}")
            null
        }
    }

    /** Only real, downloadable GitHub Pre-releases are eligible for update prompts. */
    internal fun selectLatestPublishedBeta(releases: JSONArray, supportedAbis: List<String> = emptyList()): PublishedBeta? {
        val tagPattern = Regex("""^v(\d+)\.(\d+)\.(\d+)-beta\.(\d+)$""")
        return (0 until releases.length()).mapNotNull { index ->
            val release = releases.optJSONObject(index) ?: return@mapNotNull null
            if (release.optBoolean("draft", true) || !release.optBoolean("prerelease", false)) {
                return@mapNotNull null
            }
            val tag = release.optString("tag_name", "")
            val match = tagPattern.matchEntire(tag) ?: return@mapNotNull null
            val parts = match.groupValues.drop(1).map {
                it.toIntOrNull() ?: return@mapNotNull null
            }
            val assets = release.optJSONArray("assets") ?: return@mapNotNull null
            val uploaded = (0 until assets.length()).mapNotNull { assetIndex ->
                val asset = assets.optJSONObject(assetIndex) ?: return@mapNotNull null
                asset.optString("name").takeIf {
                    asset.optString("state") == "uploaded" && asset.optLong("size") > 0L
                }
            }.toSet()
            val armNames = listOf("arm64-v8a", "armeabi-v7a").associateWith { "Lumi-Community-$tag-$it.apk" }
            val universal = "Lumi-Community-$tag-universal.apk"
            val hasArmPair = armNames.values.all { it in uploaded } && "SHA256SUMS.txt" in uploaded
            if (!hasArmPair && universal !in uploaded) return@mapNotNull null
            val selected = supportedAbis.firstNotNullOfOrNull { abi ->
                armNames[abi]?.takeIf { hasArmPair && it in uploaded }
            } ?: universal.takeIf { it in uploaded && supportedAbis.isNotEmpty() }
            val destination = selected?.let { "$BETA_RELEASES_URL/download/$tag/$it" }
                ?: "$BETA_RELEASES_URL/tag/$tag"
            PublishedBeta(
                version = tag.removePrefix("v"),
                releaseUrl = destination,
                notes = release.optString("body", "").let { body ->
                    if (body.startsWith("## Download / 下载")) body.substringAfter("## Changes", body).trim() else body
                }.take(1200),
                major = parts[0],
                minor = parts[1],
                patch = parts[2],
                betaNumber = parts[3]
            )
        }.maxWithOrNull(compareBy({ it.major }, { it.minor }, { it.patch }, { it.betaNumber }))
    }

    /** URL block checks share the update config so admins can block reported OPDS catalogs. */
    fun isOpdsUrlBlocked(url: String, blockedUrls: List<String>): Boolean {
        val candidate = normalizeCatalogUrl(url) ?: return false
        return blockedUrls.any { normalizeCatalogUrl(it) == candidate }
    }

    private fun normalizeCatalogUrl(value: String): String? = runCatching {
        val uri = URI(value.trim()).normalize()
        val scheme = uri.scheme?.lowercase() ?: return null
        val host = uri.host?.lowercase() ?: return null
        val port = when {
            uri.port == 80 && scheme == "http" -> -1
            uri.port == 443 && scheme == "https" -> -1
            else -> uri.port
        }
        val path = uri.rawPath.orEmpty().trimEnd('/').ifEmpty { "/" }
        URI(scheme, null, host, port, path, uri.rawQuery, null).toASCIIString()
    }.getOrNull()

    internal fun resolveUpdateDownloadUrl(update: JSONObject?, legacyUrl: String): String {
        val fallback = update.optStringCompat(arrayOf("download_url", "release_url"), legacyUrl)
        val candidate = (update?.opt("github_apk_url") as? String)?.trim().orEmpty()
        val uri = runCatching { URI(candidate) }.getOrNull() ?: return fallback
        val path = uri.path ?: return fallback
        val prefix = "/wxyu71/Lumi_Books/releases/download/"
        val asset = path.removePrefix(prefix).split('/')
        if (!"https".equals(uri.scheme, ignoreCase = true) ||
            !"github.com".equals(uri.rawAuthority, ignoreCase = true) ||
            !path.startsWith(prefix) ||
            asset.size != 2 || asset[0].isBlank() || asset[0] == "." || asset[0] == ".." ||
            asset[1] != "app-universal-release.apk" ||
            uri.rawQuery != null || uri.rawFragment != null
        ) return fallback

        val releasePrefix = "/wxyu71/Lumi_Books/releases/tag/"
        val release = runCatching { URI(fallback) }.getOrNull()
        val releasePath = release?.path
        if ("github.com".equals(release?.host, ignoreCase = true) &&
            releasePath?.startsWith(releasePrefix) == true &&
            releasePath.removePrefix(releasePrefix) != asset[0]
        ) return fallback
        return candidate
    }

    internal fun parseNotice(json: JSONObject?): NoticeConfig? {
        if (json == null) return null
        val id = json.optString("id", "").trim()
        val title = json.optString("title", "").trim()
        val message = json.optString("message", "").trim()
        if (id.isBlank() || title.isBlank() || message.isBlank()) return null
        return NoticeConfig(
            id = id,
            enabled = json.optBoolean("enabled", false),
            minVersionCode = json.optLong("min_version_code", 0L),
            maxVersionCode = json.optLong("max_version_code", Long.MAX_VALUE),
            title = title,
            message = message,
            imageUrl = (json.opt("image_url") as? String)?.trim()?.takeIf { value ->
                val uri = runCatching { URI(value) }.getOrNull()
                uri != null && uri.scheme.equals("https", ignoreCase = true) &&
                    uri.host != null && uri.userInfo == null
            }
        )
    }

    private fun parseRemoteFonts(array: JSONArray?): List<RemoteFontConfig> {
        if (array == null) return emptyList()
        return (0 until array.length()).mapNotNull { index ->
            val item = array.optJSONObject(index) ?: return@mapNotNull null
            val urls = item.optJSONArray("urls")?.let { urlArray ->
                (0 until urlArray.length()).mapNotNull { urlArray.optString(it).trim().takeIf(String::isNotBlank) }
            }.orEmpty()
            val key = item.optString("key", "").trim()
            if (key.isBlank() || urls.isEmpty()) return@mapNotNull null
            RemoteFontConfig(
                key = key,
                version = item.optInt("version", 0),
                fileName = item.optString("fileName", ""),
                sizeBytes = item.optLong("sizeBytes", 0L),
                urls = urls
            )
        }
    }

    private fun openJsonConnection(urlString: String): String {
        val conn = URL(urlString).openConnection() as HttpURLConnection
        conn.connectTimeout = TIMEOUT_MS
        conn.readTimeout = TIMEOUT_MS
        conn.requestMethod = "GET"
        conn.setRequestProperty("Accept", "application/json")
        conn.setRequestProperty("User-Agent", "LumiBooks-Android")
        conn.setRequestProperty("Cache-Control", "no-cache")

        return try {
            if (conn.responseCode != HttpURLConnection.HTTP_OK) {
                throw IllegalStateException("HTTP ${conn.responseCode}")
            }
            conn.inputStream.bufferedReader().use { reader -> reader.readText() }
        } finally {
            conn.disconnect()
        }
    }

    /**
     * Evaluate whether current local state should show update, notice, or policy dialogs.
     *
     * @param currentVersion     Current app versionName; fallback only when versionCode is unavailable.
     * @param currentVersionCode Current app versionCode; preferred for update comparison.
     * @param acceptedTerms      Terms version accepted by the user.
     * @param acceptedPrivacy    Privacy policy version accepted by the user.
     */
    fun evaluate(
        config: UpdateConfig,
        currentVersion: String,
        currentVersionCode: Long = 0L,
        acceptedTerms: Int,
        acceptedPrivacy: Int,
        @Suppress("UNUSED_PARAMETER") channel: Channel = Channel.BETA
    ): CheckResult {
        val hasAppUpdate = if (config.latestVersionCode > 0L && currentVersionCode > 0L) {
            config.latestVersionCode > currentVersionCode
        } else {
            config.latestVersion.isNotEmpty() && isRemoteVersionNewer(config.latestVersion, currentVersion)
        }

        val isForceUpdate = config.forceUpdateBelowVersionCode > 0L &&
                currentVersionCode > 0L &&
                currentVersionCode < config.forceUpdateBelowVersionCode

        val hasTermsUpdate = config.termsVersion > acceptedTerms
        val hasPrivacyUpdate = config.privacyVersion > acceptedPrivacy
        val eligibleNotice = config.notice?.takeIf { notice ->
            notice.enabled &&
                    currentVersionCode >= notice.minVersionCode &&
                    currentVersionCode <= notice.maxVersionCode
        }

        return CheckResult(
            hasAppUpdate = hasAppUpdate || isForceUpdate,
            isForceUpdate = isForceUpdate,
            appVersion = config.latestVersion,
            latestVersionCode = config.latestVersionCode,
            releaseUrl = config.releaseUrl,
            updateTitle = config.updateTitle,
            updateMessage = config.updateMessage,
            changelog = config.changelog,
            notice = eligibleNotice,
            hasTermsUpdate = hasTermsUpdate,
            termsVersion = config.termsVersion,
            hasPrivacyUpdate = hasPrivacyUpdate,
            privacyVersion = config.privacyVersion
        )
    }

    /**
     * Compare dotted numeric version names instead of checking whether their text differs.
     * A server configuration can temporarily lag behind a locally installed build, which
     * must never be reported as an available update.
     */
    private fun isRemoteVersionNewer(remoteVersion: String, currentVersion: String): Boolean {
        val remoteCore = remoteVersion.trim().substringBefore("-")
        val currentCore = currentVersion.trim().substringBefore("-")
        val remoteParts = parseVersionParts(remoteCore)
        val currentParts = parseVersionParts(currentCore)
        val partCount = maxOf(remoteParts.size, currentParts.size)
        for (index in 0 until partCount) {
            val remotePart = remoteParts.getOrElse(index) { 0 }
            val currentPart = currentParts.getOrElse(index) { 0 }
            if (remotePart != currentPart) return remotePart > currentPart
        }
        val betaNumber = Regex("""-beta\.(\d+)$""", RegexOption.IGNORE_CASE)
        val remoteBeta = betaNumber.find(remoteVersion.trim())?.groupValues?.get(1)?.toIntOrNull()
        val currentBeta = betaNumber.find(currentVersion.trim())?.groupValues?.get(1)?.toIntOrNull()
        return when {
            remoteBeta != null && currentBeta != null -> remoteBeta > currentBeta
            remoteBeta == null && currentBeta != null -> true // Stable beats prerelease
            else -> false // A prerelease never supersedes an already-installed stable
        }
    }

    private fun parseVersionParts(version: String): List<Int> =
        version.trim()
            .removePrefix("v")
            .removePrefix("V")
            .split('.')
            .map { part -> part.takeWhile { it.isDigit() }.toIntOrNull() ?: 0 }

    private fun JSONObject?.optStringCompat(keys: Array<String>, fallback: String): String {
        if (this == null) return fallback
        for (key in keys) {
            val value = optString(key, "").trim()
            if (value.isNotBlank()) return value
        }
        return fallback
    }

    private fun JSONObject?.optLongCompat(keys: Array<String>, fallback: Long): Long {
        if (this == null) return fallback
        for (key in keys) {
            if (has(key)) return optLong(key, fallback)
        }
        return fallback
    }

    private fun JSONObject?.optChangelog(fallback: String): String {
        if (this == null) return fallback
        optString("changelog", "").trim().takeIf { it.isNotBlank() }?.let { return it }
        optString("release_notes", "").trim().takeIf { it.isNotBlank() }?.let { return it }
        val array = optJSONArray("changelog_items") ?: optJSONArray("release_note_items")
        return array?.joinLines().orEmpty().ifBlank { fallback }
    }

    private fun JSONArray.joinLines(): String {
        val lines = mutableListOf<String>()
        for (index in 0 until length()) {
            optString(index, "").trim().takeIf { it.isNotBlank() }?.let { lines += "- $it" }
        }
        return lines.joinToString("\n")
    }
}
