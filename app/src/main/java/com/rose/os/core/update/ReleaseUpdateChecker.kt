package com.rose.os.core.update

import com.rose.os.core.ai.HttpTransport
import org.json.JSONObject

data class ReleaseUpdateInfo(
    val tagName: String,
    val versionName: String,
    val releaseName: String,
    val notes: String,
    val htmlUrl: String,
    val apkDownloadUrl: String,
    val apkSizeBytes: Long,
    val sha256AssetUrl: String? = null,
    val expectedSha256Hex: String? = null,
    val etag: String? = null
)

sealed interface UpdateCheckResult {
    data class UpdateAvailable(val info: ReleaseUpdateInfo) : UpdateCheckResult
    data class UpToDate(val currentVersion: String, val latestTag: String, val etag: String?) : UpdateCheckResult
    data class NotModified(val etag: String?) : UpdateCheckResult
    data class RateLimited(val retryAfterSeconds: Long) : UpdateCheckResult
    data class Failed(val reason: String) : UpdateCheckResult
}

object SemVerComparator {
    private val versionRegex = Regex("(\\d+)\\.(\\d+)\\.(\\d+)(?:-[A-Za-z]+(\\d+)?)?")

    fun normalize(raw: String): String = raw.trim().removePrefix("v").removePrefix("V")

    /**
     * Returns > 0 if [remote] is newer than [local], 0 if equal, < 0 if older.
     * Supports tags like "v10.0.0-genesis1" vs "9.0.0-helix1".
     */
    fun compare(remote: String, local: String): Int {
        val rClean = normalize(remote)
        val lClean = normalize(local)
        if (rClean == lClean) return 0
        val r = versionRegex.find(rClean) ?: return rClean.compareTo(lClean)
        val l = versionRegex.find(lClean) ?: return rClean.compareTo(lClean)
        for (i in 1..3) {
            val diff = (r.groupValues[i].toIntOrNull() ?: 0) - (l.groupValues[i].toIntOrNull() ?: 0)
            if (diff != 0) return diff
        }
        val rPre = r.groupValues[4].toIntOrNull()
        val lPre = l.groupValues[4].toIntOrNull()
        return when {
            rPre == null && lPre != null -> 1 // release > prerelease
            rPre != null && lPre == null -> -1
            rPre != null && lPre != null -> rPre - lPre
            else -> rClean.compareTo(lClean)
        }
    }
}

class ReleaseUpdateChecker(
    private val transport: HttpTransport,
    private val ownerRepo: String = "aszone8511/ROSE-",
    private val optionalTokenProvider: () -> String = { "" }
) {
    suspend fun checkLatest(
        currentVersionName: String,
        cachedEtag: String? = null
    ): UpdateCheckResult {
        val url = "https://api.github.com/repos/$ownerRepo/releases/latest"
        val headers = buildMap {
            put("Accept", "application/vnd.github+json")
            put("User-Agent", "ROSE-OS-Android/10.0")
            if (!cachedEtag.isNullOrBlank()) put("If-None-Match", cachedEtag)
            val pat = optionalTokenProvider().trim()
            if (pat.isNotBlank()) put("Authorization", "Bearer $pat")
        }
        val res = transport.get(url, headers)
        if (res.code == 304) return UpdateCheckResult.NotModified(res.header("etag") ?: cachedEtag)
        if (res.code == 403 || res.code == 429) {
            val retry = res.header("retry-after")?.toLongOrNull() ?: 3600L
            return UpdateCheckResult.RateLimited(retry)
        }
        if (res.code !in 200..299) {
            return UpdateCheckResult.Failed("GitHub release check failed (HTTP ${res.code}).")
        }
        return try {
            val json = JSONObject(res.body)
            val tag = json.optString("tag_name")
            if (tag.isBlank()) return UpdateCheckResult.Failed("Latest release has no tag_name.")
            val etag = res.header("etag")
            if (SemVerComparator.compare(tag, currentVersionName) <= 0) {
                return UpdateCheckResult.UpToDate(currentVersionName, tag, etag)
            }
            val assets = json.optJSONArray("assets") ?: return UpdateCheckResult.Failed("Release contains no assets.")
            var apkUrl = ""
            var apkSize = 0L
            var digestHex: String? = null
            var shaAssetUrl: String? = null
            for (i in 0 until assets.length()) {
                val a = assets.getJSONObject(i)
                val name = a.optString("name")
                val dl = a.optString("browser_download_url")
                if (name.endsWith(".apk", ignoreCase = true) && apkUrl.isBlank()) {
                    apkUrl = dl
                    apkSize = a.optLong("size", 0L)
                    val digest = a.optString("digest")
                    if (digest.startsWith("sha256:", ignoreCase = true)) {
                        digestHex = digest.removePrefix("sha256:").removePrefix("SHA256:").trim().lowercase()
                    }
                } else if (name.endsWith(".apk.sha256", ignoreCase = true)) {
                    shaAssetUrl = dl
                }
            }
            if (apkUrl.isBlank()) {
                return UpdateCheckResult.Failed("Release $tag has no APK asset attached.")
            }
            UpdateCheckResult.UpdateAvailable(
                ReleaseUpdateInfo(
                    tagName = tag,
                    versionName = SemVerComparator.normalize(tag),
                    releaseName = json.optString("name", tag),
                    notes = json.optString("body").take(1500),
                    htmlUrl = json.optString("html_url"),
                    apkDownloadUrl = apkUrl,
                    apkSizeBytes = apkSize,
                    sha256AssetUrl = shaAssetUrl,
                    expectedSha256Hex = digestHex,
                    etag = etag
                )
            )
        } catch (e: Exception) {
            UpdateCheckResult.Failed("Could not parse release metadata: ${e.message}")
        }
    }
}
