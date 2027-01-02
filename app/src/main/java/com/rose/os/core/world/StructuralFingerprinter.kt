package com.rose.os.core.world

import com.rose.os.core.security.SensitiveActionGuard
import java.security.MessageDigest

data class UiNodeSnapshotElement(
    val text: String,
    val contentDesc: String,
    val viewId: String,
    val className: String,
    val clickable: Boolean,
    val editable: Boolean,
    val boundsLeft: Int = 0,
    val boundsTop: Int = 0,
    val boundsRight: Int = 0,
    val boundsBottom: Int = 0,
    val isEnabled: Boolean = true,
    val isChecked: Boolean = false,
    val indexInParent: Int = 0
) {
    val label: String
        get() = text.ifBlank { contentDesc }.ifBlank { viewId.substringAfterLast("/") }
}

data class UiScreenState(
    val packageName: String,
    val activityHint: String = "",
    val elements: List<UiNodeSnapshotElement>,
    val capturedAtMs: Long = System.currentTimeMillis()
)

data class UiFingerprint(
    val nodeHash: String,
    val structuralSig: String,
    val anchorLabels: List<String>
)

/**
 * Generates layout-stable structural screen fingerprints resilient to dynamic text changes
 * (timestamps, counters, notification badges, chat bodies).
 */
object StructuralFingerprinter {

    private val dynamicTextRegex = Regex("^([0-9:.,/+\\-\\s%$]+|.*@.*|.{29,})$")

    fun fingerprint(screen: UiScreenState, stripLeafText: Boolean = false): UiFingerprint {
        val pkg = screen.packageName.trim().lowercase()
        val hint = screen.activityHint.trim().lowercase()

        val maxBottom = screen.elements.maxOfOrNull { it.boundsBottom }?.takeIf { it > 0 } ?: 1000
        val tokens = screen.elements
            .take(60)
            .map { el ->
                val shortClass = el.className.substringAfterLast('.').ifBlank { "View" }
                val resId = el.viewId.substringAfterLast('/').ifBlank { "_" }
                val band = verticalBand(el.boundsTop, maxBottom)
                val flags = buildString {
                    if (el.clickable) append('C')
                    if (el.editable) append('E')
                    if (el.isChecked) append('K')
                    if (!el.isEnabled) append('D')
                }.ifBlank { "V" }
                "$shortClass:$resId:$flags:$band"
            }
            .distinct()
            .sorted()
            .take(40)

        val structuralSig = tokens.joinToString("|")
        val anchors = if (stripLeafText) {
            screen.elements
                .map { it.viewId.substringAfterLast('/').trim() }
                .filter { it.isNotBlank() && it.length <= 28 }
                .distinct()
                .take(10)
        } else {
            screen.elements
                .mapNotNull { el ->
                    val candidate = el.label.trim()
                    when {
                        candidate.isBlank() -> null
                        dynamicTextRegex.matches(candidate) -> null
                        SensitiveActionGuard.looksLikeSensitiveText(candidate) -> null
                        el.editable && el.text.isNotBlank() -> null // Never anchor on typed input text
                        else -> candidate
                    }
                }
                .distinct()
                .take(10)
        }

        val hashInput = "$pkg|$hint|$structuralSig"
        val nodeHash = sha256Hex(hashInput).take(24)
        return UiFingerprint(
            nodeHash = nodeHash,
            structuralSig = structuralSig.take(600),
            anchorLabels = anchors
        )
    }

    fun sha256Hex(value: String): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(value.toByteArray(Charsets.UTF_8))
        val sb = StringBuilder(digest.size * 2)
        for (b in digest) {
            val hex = Integer.toHexString(b.toInt() and 0xFF)
            if (hex.length == 1) sb.append('0')
            sb.append(hex)
        }
        return sb.toString()
    }

    private fun verticalBand(top: Int, maxBottom: Int): String {
        if (maxBottom <= 0 || top <= 0) return "M"
        val ratio = top.toFloat() / maxBottom.toFloat()
        return when {
            ratio < 0.25f -> "T"
            ratio < 0.72f -> "M"
            else -> "B"
        }
    }
}
