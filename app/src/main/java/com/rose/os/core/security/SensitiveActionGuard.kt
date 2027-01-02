package com.rose.os.core.security

data class GuardDecision(
    val allowed: Boolean,
    val reason: String? = null,
    val riskTag: String? = null
)

/**
 * Single canonical guard shared by AccessibilityService, UiWorldGraph, and SkillReplayEngine.
 *
 * Honest Android limitation: Accessibility API cannot inspect FLAG_SECURE directly without
 * slow, rate-limited API 30+ screenshots, so protection relies on package checks, canonical
 * destructive-label detection, ambiguous-match blocking, and user-approved auto-replay apps.
 */
object SensitiveActionGuard {

    val SENSITIVE_PACKAGE_KEYWORDS: List<String> = listOf(
        "bank", "upi", "paytm", "phonepe", "google.android.apps.nbu.paisa", "gpay",
        "paypal", "stripe", "razorpay", "wallet", "crypto", "binance", "coinbase",
        "bitwarden", "1password", "keepass", "lastpass", "dashlane", "authy",
        "authenticator", "password", "keyguard", "biometric"
    )

    val DESTRUCTIVE_LABELS: List<String> = listOf(
        "place order",
        "verify code",
        "checkout",
        "uninstall",
        "purchase",
        "transfer",
        "confirm",
        "submit",
        "delete",
        "send",
        "post",
        "pay",
        "buy",
        "otp",
        "pin"
    )

    private val destructiveRegexes: List<Pair<String, Regex>> = DESTRUCTIVE_LABELS.map { phrase ->
        phrase to Regex("(?i)(?:^|[^a-z0-9])${Regex.escape(phrase)}(?:$|[^a-z0-9])")
    }

    private val sensitiveDataRegex = Regex(
        "(?i)\\b(otp|one[-\\s]?time\\s*password|cvv|pin\\s*code|password|passcode|upi\\s*pin|bearer\\s+[a-z0-9._-]+|sk-[a-z0-9]{10,}|ghp_[a-z0-9]{10,}|github_pat_[a-z0-9_]{10,})\\b"
    )

    fun isSensitivePackage(packageName: String, userBlocklist: Set<String> = emptySet()): Boolean {
        val lower = packageName.trim().lowercase()
        if (lower.isBlank()) return false
        if (userBlocklist.any { it.trim().lowercase() == lower }) return true
        return SENSITIVE_PACKAGE_KEYWORDS.any { lower.contains(it) }
    }

    fun matchedDestructiveLabel(label: String): String? {
        val trimmed = label.trim()
        if (trimmed.isBlank()) return null
        return destructiveRegexes.firstOrNull { (_, rx) -> rx.containsMatchIn(trimmed) }?.first
    }

    fun isSensitiveLabel(label: String): Boolean = matchedDestructiveLabel(label) != null

    fun looksLikeSensitiveText(text: String): Boolean {
        if (text.isBlank()) return false
        return sensitiveDataRegex.containsMatchIn(text)
    }

    fun isSafeForPassiveLearning(packageName: String, userBlocklist: Set<String> = emptySet()): Boolean {
        return packageName.isNotBlank() && !isSensitivePackage(packageName, userBlocklist)
    }

    fun evaluateAction(
        packageName: String,
        actionKind: String,
        targetLabel: String,
        elementCount: Int = 1,
        expectedPackage: String? = null,
        customBlockedPackages: Set<String> = emptySet(),
        allowDestructive: Boolean = false
    ): GuardDecision {
        val pkg = packageName.trim()
        val action = actionKind.trim().uppercase()

        if (pkg.isBlank()) {
            return GuardDecision(false, "Cannot verify foreground package before '$action'.", "UNKNOWN_PACKAGE")
        }
        if (isSensitivePackage(pkg, customBlockedPackages)) {
            return GuardDecision(
                allowed = false,
                reason = "Protected app ($pkg) is blocked by ROSE SensitiveActionGuard.",
                riskTag = "SENSITIVE_PACKAGE"
            )
        }
        if (!expectedPackage.isNullOrBlank() && !pkg.equals(expectedPackage.trim(), ignoreCase = true)) {
            return GuardDecision(
                allowed = false,
                reason = "Foreground app drifted to $pkg (expected $expectedPackage).",
                riskTag = "PACKAGE_DRIFT"
            )
        }

        if (action == "CLICK" || action == "TAP_ELEMENT") {
            if (targetLabel.isBlank()) {
                return GuardDecision(
                    allowed = false,
                    reason = "Refusing to auto-click an unlabeled icon-only button.",
                    riskTag = "UNLABELED_TARGET"
                )
            }
            if (elementCount > 1) {
                return GuardDecision(
                    allowed = false,
                    reason = "Target '$targetLabel' matched $elementCount elements; refusing ambiguous click.",
                    riskTag = "AMBIGUOUS_TARGET"
                )
            }
            if (elementCount == 0) {
                return GuardDecision(
                    allowed = false,
                    reason = "Target '$targetLabel' is not currently visible on screen.",
                    riskTag = "MISSING_TARGET"
                )
            }
        }

        if (!allowDestructive) {
            val hit = matchedDestructiveLabel(targetLabel)
            if (hit != null) {
                return GuardDecision(
                    allowed = false,
                    reason = "Blocked sensitive action matching '$hit' ('$targetLabel'). Explicit user confirmation required.",
                    riskTag = "DESTRUCTIVE_LABEL:$hit"
                )
            }
        }

        return GuardDecision(allowed = true)
    }
}
