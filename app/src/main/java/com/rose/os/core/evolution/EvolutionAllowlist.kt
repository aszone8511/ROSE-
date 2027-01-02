package com.rose.os.core.evolution

/**
 * Explicit narrow allowlist for Tier-3 autonomous Kotlin PRs.
 * Mirrored strictly by `.github/workflows/evolution-guard.yml` on `pull_request_target`.
 * Anything NOT listed here is denied implicitly.
 */
object EvolutionAllowlist {

    const val MAX_FILES_PER_PR = 3
    const val MAX_PATCH_BYTES = 25_000

    val ALLOWED_MODIFY_PREFIXES: List<String> = listOf(
        "app/src/main/java/com/rose/os/core/orchestrator/skills/",
        "app/src/main/java/com/rose/os/core/prompts/",
        "app/src/main/java/com/rose/os/core/proactive/",
        "app/src/main/java/com/rose/os/core/ui/"
    )

    val ALLOWED_NEW_ONLY_PREFIXES: List<String> = listOf(
        "app/src/test/java/com/rose/os/evolution/"
    )

    private val EXPLICIT_DENY_SUBSTRINGS = listOf(
        "security", "keyvault", "accessibilityservice", "otainstaller", "apkintegrity",
        "apkdownloader", "githubevolution", "evolutionproposal", "evolutionallowlist",
        "gepapromptevolver", "paretofrontier", "dryrunsandbox", "mainactivity",
        "lockscreenactivity", "communicationpolicy", "extensionsengine", "androidtoolexecutor",
        "rosedatabasehelper", "modelregistry", "build.gradle", "settings.gradle",
        "gradle.properties", "androidmanifest.xml", ".github/"
    )

    data class ValidationResult(
        val allowed: Boolean,
        val reason: String? = null
    )

    fun normalizePath(rawPath: String): String? {
        if (rawPath.isBlank() || rawPath.contains('\u0000')) return null
        val slash = rawPath.replace('\\', '/').trim()
        if (slash.startsWith("/") || slash.contains("..") || slash.contains("//")) return null
        if (slash.split('/').any { it.startsWith(".") }) return null
        return slash
    }

    /**
     * @param status GitHub file status: `"added"`, `"modified"`, `"removed"`, `"renamed"`.
     */
    fun isFileAllowed(rawPath: String, status: String = "modified"): ValidationResult {
        val norm = normalizePath(rawPath)
            ?: return ValidationResult(false, "Unsafe or invalid path '$rawPath'.")
        val lower = norm.lowercase()
        val normStatus = status.lowercase().trim()

        if (normStatus == "removed" || normStatus == "renamed") {
            return ValidationResult(false, "Autonomous PRs may not delete or rename files ($norm).")
        }
        if (!norm.endsWith(".kt") && !norm.endsWith(".md")) {
            return ValidationResult(false, "Only Kotlin (.kt) or docs (.md) files are allowed ($norm).")
        }
        if (EXPLICIT_DENY_SUBSTRINGS.any { lower.contains(it) }) {
            return ValidationResult(false, "Path matches protected security/build surface ($norm).")
        }
        if (ALLOWED_NEW_ONLY_PREFIXES.any { norm.startsWith(it) }) {
            return if (normStatus == "added") {
                ValidationResult(true)
            } else {
                ValidationResult(false, "Existing test files may never be modified ($norm).")
            }
        }
        if (ALLOWED_MODIFY_PREFIXES.any { norm.startsWith(it) }) {
            return ValidationResult(true)
        }
        return ValidationResult(false, "Path is outside the Tier-3 EvolutionAllowlist ($norm).")
    }

    fun validateBatch(files: List<Triple<String, String, Int>>): ValidationResult {
        if (files.isEmpty()) return ValidationResult(false, "Proposal contains zero files.")
        if (files.size > MAX_FILES_PER_PR) {
            return ValidationResult(false, "Proposal modifies ${files.size} files (max $MAX_FILES_PER_PR).")
        }
        var totalBytes = 0
        for ((path, status, byteSize) in files) {
            if (byteSize < 0 || byteSize > MAX_PATCH_BYTES) {
                return ValidationResult(false, "File '$path' exceeds $MAX_PATCH_BYTES byte limit.")
            }
            totalBytes += byteSize
            val check = isFileAllowed(path, status)
            if (!check.allowed) return check
        }
        if (totalBytes > MAX_PATCH_BYTES) {
            return ValidationResult(false, "Total patch size ($totalBytes B) exceeds $MAX_PATCH_BYTES B.")
        }
        return ValidationResult(true)
    }
}
