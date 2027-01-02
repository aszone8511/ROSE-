package com.rose.os.platform.update

import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import java.io.File
import java.security.MessageDigest

data class ApkVerificationResult(
    val ok: Boolean,
    val sha256Hex: String,
    val certMatch: Boolean?,
    val reason: String
)

/**
 * Pure JVM SHA-256 helpers plus Android PackageManager signing-certificate verification.
 */
object ApkIntegrityVerifier {
    private val hexRegex = Regex("^[0-9a-fA-F]{64}$")

    fun sha256Hex(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        file.inputStream().use { input ->
            val buf = ByteArray(16 * 1024)
            while (true) {
                val read = input.read(buf)
                if (read <= 0) break
                digest.update(buf, 0, read)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }

    fun parseSha256Text(raw: String): String? {
        val token = raw.trim().split(Regex("\\s+")).firstOrNull()?.trim().orEmpty()
        return token.lowercase().takeIf { hexRegex.matches(it) }
    }

    fun verifyChecksum(file: File, expectedSha256Hex: String?): Result<String> {
        if (!file.exists() || file.length() <= 0L) {
            return Result.failure(IllegalArgumentException("Downloaded APK file is missing or empty."))
        }
        val actual = sha256Hex(file)
        if (expectedSha256Hex.isNullOrBlank()) {
            return Result.failure(SecurityException("Release is missing a SHA-256 checksum; refusing unverified APK install."))
        }
        val expected = parseSha256Text(expectedSha256Hex)
            ?: return Result.failure(SecurityException("Malformed SHA-256 checksum format."))
        if (!actual.equals(expected, ignoreCase = true)) {
            return Result.failure(SecurityException("APK SHA-256 mismatch (expected ${expected.take(12)}…, got ${actual.take(12)}…)."))
        }
        return Result.success(actual)
    }

    fun verifyApk(
        context: Context,
        apkFile: File,
        expectedSha256Hex: String?,
        pinnedCertSha256: String = ""
    ): ApkVerificationResult {
        val shaRes = verifyChecksum(apkFile, expectedSha256Hex)
        val actualSha = shaRes.getOrElse { err ->
            return ApkVerificationResult(false, "", null, err.message ?: "Checksum verification failed.")
        }
        val normalizedPin = pinnedCertSha256.trim().replace(":", "").lowercase()
        val archiveCert = readSigningCertSha256(context, apkFile.absolutePath)
        val installedCert = readInstalledCertSha256(context)
        val requiredPin = normalizedPin.takeIf { hexRegex.matches(it) }

        if (requiredPin != null) {
            if (archiveCert == null || !archiveCert.equals(requiredPin, ignoreCase = true)) {
                return ApkVerificationResult(
                    ok = false,
                    sha256Hex = actualSha,
                    certMatch = false,
                    reason = "APK signing certificate does not match pinned release certificate."
                )
            }
            return ApkVerificationResult(true, actualSha, true, "SHA-256 and pinned signing certificate verified.")
        }

        // No compile-time pin configured yet — verify consistency with currently installed cert when available.
        if (installedCert != null && archiveCert != null && !installedCert.equals(archiveCert, ignoreCase = true)) {
            return ApkVerificationResult(
                ok = false,
                sha256Hex = actualSha,
                certMatch = false,
                reason = "APK signing certificate differs from the currently installed ROSE build (Android will reject in-place upgrade)."
            )
        }
        val matched = if (installedCert != null && archiveCert != null) true else null
        return ApkVerificationResult(true, actualSha, matched, "SHA-256 verified (cert pin not yet configured in CI secrets).")
    }

    fun verifyCertMatch(expectedCertSha256: String, candidateCertSha256: String): Boolean {
        val a = expectedCertSha256.trim().replace(":", "").lowercase()
        val b = candidateCertSha256.trim().replace(":", "").lowercase()
        return hexRegex.matches(a) && a == b
    }

    @Suppress("DEPRECATION")
    private fun readInstalledCertSha256(context: Context): String? = runCatching {
        val pm = context.packageManager
        val info = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            pm.getPackageInfo(context.packageName, PackageManager.GET_SIGNING_CERTIFICATES)
        } else {
            pm.getPackageInfo(context.packageName, PackageManager.GET_SIGNATURES)
        }
        extractFirstCertSha256(info)
    }.getOrNull()

    @Suppress("DEPRECATION")
    private fun readSigningCertSha256(context: Context, apkPath: String): String? = runCatching {
        val pm = context.packageManager
        val info = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            pm.getPackageArchiveInfo(apkPath, PackageManager.GET_SIGNING_CERTIFICATES)
        } else {
            pm.getPackageArchiveInfo(apkPath, PackageManager.GET_SIGNATURES)
        } ?: return null
        extractFirstCertSha256(info)
    }.getOrNull()

    @Suppress("DEPRECATION")
    private fun extractFirstCertSha256(info: android.content.pm.PackageInfo): String? {
        val sigBytes = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            val s = info.signingInfo ?: return null
            val arr = if (s.hasMultipleSigners()) s.apkContentsSigners else s.signingCertificateHistory
            arr.firstOrNull()?.toByteArray()
        } else {
            info.signatures?.firstOrNull()?.toByteArray()
        } ?: return null
        return MessageDigest.getInstance("SHA-256").digest(sigBytes).joinToString("") { "%02x".format(it) }
    }
}
