package com.rose.os.platform.update

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URI
import java.net.URL

/**
 * Streaming HTTPS binary downloader specifically for GitHub release APKs.
 * Follows 301/302/303/307/308 redirects strictly to allowlisted GitHub asset hosts,
 * stripping Authorization headers whenever host changes.
 */
object ApkDownloader {
    const val MAX_APK_BYTES: Long = 120L * 1024L * 1024L
    const val MAX_REDIRECTS = 5

    val allowedHosts = setOf(
        "github.com",
        "api.github.com",
        "release-assets.githubusercontent.com",
        "objects.githubusercontent.com"
    )

    fun validateAssetUrl(rawUrl: String): Result<URI> = runCatching {
        val uri = URI(rawUrl.trim())
        val scheme = uri.scheme?.lowercase().orEmpty()
        val host = uri.host?.lowercase().orEmpty()
        if (scheme != "https") throw SecurityException("Only HTTPS APK downloads are allowed.")
        if (host !in allowedHosts) throw SecurityException("Blocked non-GitHub download host: $host")
        uri
    }

    fun shouldKeepAuthHeader(initialHost: String, redirectHost: String): Boolean =
        initialHost.equals(redirectHost, ignoreCase = true)

    suspend fun download(
        url: String,
        destFile: File,
        optionalAuthToken: String = "",
        onProgress: (bytesRead: Long, totalBytes: Long) -> Unit = { _, _ -> }
    ): Result<File> = withContext(Dispatchers.IO) {
        runCatching {
            val initialUri = validateAssetUrl(url).getOrThrow()
            var currentUrl = initialUri.toString()
            var sendAuth = optionalAuthToken.isNotBlank()
            val initialHost = initialUri.host.lowercase()

            var hops = 0
            while (hops <= MAX_REDIRECTS) {
                val curUri = validateAssetUrl(currentUrl).getOrThrow()
                val conn = URL(currentUrl).openConnection() as HttpURLConnection
                try {
                    conn.requestMethod = "GET"
                    conn.connectTimeout = 20_000
                    conn.readTimeout = 60_000
                    conn.instanceFollowRedirects = false
                    conn.setRequestProperty("User-Agent", "ROSE-OS-Android/10.0")
                    if (sendAuth && shouldKeepAuthHeader(initialHost, curUri.host.lowercase())) {
                        conn.setRequestProperty("Authorization", "Bearer ${optionalAuthToken.trim()}")
                    }
                    val code = conn.responseCode
                    if (code in setOf(301, 302, 303, 307, 308)) {
                        val loc = conn.getHeaderField("Location")
                            ?: throw IllegalStateException("Redirect HTTP $code missing Location header.")
                        val nextUri = validateAssetUrl(loc).getOrThrow()
                        if (!shouldKeepAuthHeader(initialHost, nextUri.host.lowercase())) {
                            sendAuth = false
                        }
                        currentUrl = nextUri.toString()
                        hops++
                        continue
                    }
                    if (code !in 200..299) {
                        throw IllegalStateException("Download failed (HTTP $code).")
                    }
                    val total = conn.contentLengthLong.takeIf { it > 0L } ?: -1L
                    if (total > MAX_APK_BYTES) {
                        throw SecurityException("APK exceeds max allowed size ($total bytes).")
                    }
                    destFile.parentFile?.mkdirs()
                    val tempFile = File(destFile.parentFile, "${destFile.name}.part")
                    conn.inputStream.use { input ->
                        FileOutputStream(tempFile).use { output ->
                            val buf = ByteArray(16 * 1024)
                            var written = 0L
                            while (true) {
                                val read = input.read(buf)
                                if (read <= 0) break
                                written += read
                                if (written > MAX_APK_BYTES) {
                                    tempFile.delete()
                                    throw SecurityException("Download stream exceeded max APK size.")
                                }
                                output.write(buf, 0, read)
                                onProgress(written, total)
                            }
                        }
                    }
                    if (destFile.exists()) destFile.delete()
                    if (!tempFile.renameTo(destFile)) {
                        tempFile.copyTo(destFile, overwrite = true)
                        tempFile.delete()
                    }
                    return@runCatching destFile
                } finally {
                    conn.disconnect()
                }
            }
            throw IllegalStateException("Too many redirects while downloading APK.")
        }
    }
}
