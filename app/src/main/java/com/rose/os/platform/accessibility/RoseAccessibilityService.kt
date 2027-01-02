package com.rose.os.platform.accessibility

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.graphics.Bitmap
import android.graphics.Path
import android.graphics.Rect
import android.os.Build
import android.os.Bundle
import android.util.Base64
import android.view.Display
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import android.view.accessibility.AccessibilityWindowInfo
import androidx.annotation.RequiresApi
import com.rose.os.core.security.SensitiveActionGuard
import com.rose.os.core.world.UiNodeSnapshotElement
import com.rose.os.core.world.UiScreenState
import com.rose.os.core.world.UiTraceStep
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.suspendCancellableCoroutine
import java.io.ByteArrayOutputStream
import java.util.concurrent.Executor
import kotlin.coroutines.resume

data class ScreenElement(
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

    fun toUiElement(): UiNodeSnapshotElement = UiNodeSnapshotElement(
        text = text,
        contentDesc = contentDesc,
        viewId = viewId,
        className = className,
        clickable = clickable,
        editable = editable,
        boundsLeft = boundsLeft,
        boundsTop = boundsTop,
        boundsRight = boundsRight,
        boundsBottom = boundsBottom,
        isEnabled = isEnabled,
        isChecked = isChecked,
        indexInParent = indexInParent
    )
}

data class ScreenSnapshot(
    val packageName: String,
    val elements: List<ScreenElement>,
    val capturedAtMs: Long = System.currentTimeMillis(),
    val blockedReason: String? = null
) {
    fun summarize(maxItems: Int = 24): String {
        if (!blockedReason.isNullOrBlank()) return blockedReason
        val labels = elements.map { it.label }.filter { it.isNotBlank() }.distinct().take(maxItems)
        return if (labels.isEmpty()) {
            "Package: $packageName (no readable text nodes visible)"
        } else {
            "Package: $packageName\nVisible UI: ${labels.joinToString(" | ")}"
        }
    }

    fun toUiScreenState(activityHint: String = ""): UiScreenState = UiScreenState(
        packageName = packageName,
        activityHint = activityHint,
        elements = elements.map { it.toUiElement() },
        capturedAtMs = capturedAtMs
    )
}

object AccessibilityPrivacyGuard {
    fun isSensitivePackage(packageName: String, userBlocklist: Set<String> = emptySet()): Boolean =
        SensitiveActionGuard.isSensitivePackage(packageName, userBlocklist)
}

class RoseAccessibilityService : AccessibilityService() {

    private var lastSnapshotAtMs = 0L
    private val lastLearnedByPkg = mutableMapOf<String, Long>()

    override fun onServiceConnected() {
        super.onServiceConnected()
        instance = this
        _isConnected.value = true
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        if (event == null) return
        val pkg = event.packageName?.toString().orEmpty()
        if (pkg.isBlank() || pkg == packageName) return

        // Always track foreground package name for independent verification (zero screen text scraped!)
        _currentForegroundPackage.value = pkg

        // Respect privacy: do NOT traverse/scrape window trees passively unless owner explicitly opts in.
        if (!passiveLearningEnabled || AccessibilityPrivacyGuard.isSensitivePackage(pkg, customBlockedPackages)) {
            return
        }

        val now = System.currentTimeMillis()
        val isWindowChange = event.eventType == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED
        if (!isWindowChange || (now - (lastLearnedByPkg[pkg] ?: 0L) < LEARN_COOLDOWN_MS)) {
            return
        }

        val snap = captureSnapshot(maxNodes = 80) ?: return
        lastSnapshotAtMs = now
        _lastSnapshot.value = snap

        // Passive non-ROSE learning strips raw leaf text and retains structural resource/layout hints only.
        val structuralLabels = snap.elements
            .map { it.viewId.substringAfterLast('/').trim() }
            .filter { it.isNotBlank() }
            .distinct()
            .take(20)
        if (structuralLabels.isNotEmpty()) {
            if (lastLearnedByPkg.size > 100) lastLearnedByPkg.clear()
            lastLearnedByPkg[pkg] = now
            onAppStructureLearned?.invoke(pkg, structuralLabels)
        }
    }

    override fun onInterrupt() {
        // No continuous audio/vibration feedback to interrupt
    }

    override fun onDestroy() {
        if (instance === this) instance = null
        _isConnected.value = false
        super.onDestroy()
    }

    /**
     * Resolves the foreground application window while skipping IME keyboards and ROSE's own overlay.
     */
    private fun acquireTargetRoot(): AccessibilityNodeInfo? {
        val windowList = runCatching { windows }.getOrNull()
        if (!windowList.isNullOrEmpty()) {
            val candidate = windowList
                .filter { it.type == AccessibilityWindowInfo.TYPE_APPLICATION }
                .sortedByDescending { if (it.isActive) 2 else if (it.isFocused) 1 else 0 }
                .firstNotNullOfOrNull { win ->
                    val root = runCatching { win.root }.getOrNull() ?: return@firstNotNullOfOrNull null
                    val pkg = runCatching { root.packageName?.toString() }.getOrNull().orEmpty()
                    if (pkg.isBlank() || pkg == packageName) {
                        safeRecycle(root)
                        null
                    } else {
                        root
                    }
                }
            if (candidate != null) return candidate
        }
        return runCatching { rootInActiveWindow }.getOrNull()
    }

    private fun safeRecycle(node: AccessibilityNodeInfo?) {
        if (node == null) return
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            @Suppress("DEPRECATION")
            runCatching { node.recycle() }
        }
    }

    fun foregroundPackage(): String {
        val root = acquireTargetRoot()
        val pkg = try {
            runCatching { root?.packageName?.toString() }.getOrNull()
        } finally {
            safeRecycle(root)
        }
        return pkg?.takeIf { it.isNotBlank() && it != packageName } ?: _currentForegroundPackage.value
    }

    fun captureSnapshot(maxNodes: Int = 140): ScreenSnapshot? = runCatching {
        val root = acquireTargetRoot() ?: return null
        try {
            val pkg = root.packageName?.toString().orEmpty()
            if (AccessibilityPrivacyGuard.isSensitivePackage(pkg, customBlockedPackages)) {
                return ScreenSnapshot(
                    packageName = pkg,
                    elements = emptyList(),
                    blockedReason = "Protected app ($pkg) — screen reading is blocked by ROSE Privacy Guard."
                )
            }
            val elements = mutableListOf<ScreenElement>()
            traverse(root, elements, maxNodes = maxNodes, indexInParent = 0)
            ScreenSnapshot(packageName = pkg, elements = elements).also { _lastSnapshot.value = it }
        } finally {
            safeRecycle(root)
        }
    }.getOrNull()

    fun countMatchesByText(query: String): Int = runCatching {
        if (query.isBlank()) return 0
        val root = acquireTargetRoot() ?: return 0
        try {
            val pkg = root.packageName?.toString().orEmpty()
            if (AccessibilityPrivacyGuard.isSensitivePackage(pkg, customBlockedPackages)) return 0
            val matches = root.findAccessibilityNodeInfosByText(query) ?: return 0
            val count = matches.count { node ->
                val text = node.text?.toString().orEmpty()
                val desc = node.contentDescription?.toString().orEmpty()
                text.contains(query, ignoreCase = true) || desc.contains(query, ignoreCase = true)
            }
            matches.forEach { safeRecycle(it) }
            count
        } finally {
            safeRecycle(root)
        }
    }.getOrDefault(0)

    fun clickByText(query: String, enforceSensitiveGuard: Boolean = true): Boolean = runCatching {
        val root = acquireTargetRoot() ?: return false
        try {
            val pkg = root.packageName?.toString().orEmpty()
            if (AccessibilityPrivacyGuard.isSensitivePackage(pkg, customBlockedPackages)) return false
            val matches = root.findAccessibilityNodeInfosByText(query) ?: return false
            if (enforceSensitiveGuard && !SensitiveActionGuard.evaluateAction(
                    packageName = pkg,
                    actionKind = "CLICK",
                    targetLabel = query,
                    elementCount = matches.size.coerceAtLeast(1),
                    customBlockedPackages = customBlockedPackages
                ).allowed
            ) {
                matches.forEach { safeRecycle(it) }
                return false
            }
            var clicked = false
            for (node in matches) {
                if (clicked) {
                    safeRecycle(node)
                    continue
                }
                var cursor: AccessibilityNodeInfo? = node
                var depth = 0
                while (cursor != null && depth < 10) {
                    val isClickable = runCatching { cursor.isClickable && cursor.isEnabled }.getOrDefault(false)
                    if (isClickable && runCatching { cursor.performAction(AccessibilityNodeInfo.ACTION_CLICK) }.getOrDefault(false)) {
                        clicked = true
                        if (cursor !== node) safeRecycle(cursor)
                        break
                    }
                    val parent = runCatching { cursor.parent }.getOrNull()
                    if (cursor !== node) safeRecycle(cursor)
                    cursor = parent
                    depth++
                }
                safeRecycle(node)
            }
            clicked
        } finally {
            safeRecycle(root)
        }
    }.getOrDefault(false)

    fun typeIntoFocused(text: String): Boolean = runCatching {
        val root = acquireTargetRoot() ?: return false
        try {
            val pkg = root.packageName?.toString().orEmpty()
            if (AccessibilityPrivacyGuard.isSensitivePackage(pkg, customBlockedPackages)) return false
            val target = root.findFocus(AccessibilityNodeInfo.FOCUS_INPUT) ?: return false
            try {
                if (target.isPassword) return false
                val args = Bundle().apply {
                    putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, text)
                }
                target.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args)
            } finally {
                safeRecycle(target)
            }
        } finally {
            safeRecycle(root)
        }
    }.getOrDefault(false)

    fun scrollForward(): Boolean = runCatching {
        val root = acquireTargetRoot() ?: return false
        try {
            scrollRecursive(root, AccessibilityNodeInfo.ACTION_SCROLL_FORWARD, depth = 0)
        } finally {
            safeRecycle(root)
        }
    }.getOrDefault(false)

    fun scrollBackward(): Boolean = runCatching {
        val root = acquireTargetRoot() ?: return false
        try {
            scrollRecursive(root, AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD, depth = 0)
        } finally {
            safeRecycle(root)
        }
    }.getOrDefault(false)

    fun performBack(): Boolean = runCatching {
        performGlobalAction(GLOBAL_ACTION_BACK)
    }.getOrDefault(false)

    fun recordRoseTransition(
        actionKind: String,
        targetSelector: String,
        valueArg: String,
        before: ScreenSnapshot?,
        after: ScreenSnapshot?,
        succeeded: Boolean,
        latencyMs: Long
    ) {
        if (before == null || after == null) return
        if (AccessibilityPrivacyGuard.isSensitivePackage(before.packageName, customBlockedPackages)) return
        onRoseTransitionRecorded?.invoke(
            UiTraceStep(
                fromScreen = before.toUiScreenState(),
                actionKind = actionKind,
                targetSelector = targetSelector,
                valueArg = valueArg,
                toScreen = after.toUiScreenState(),
                succeeded = succeeded,
                latencyMs = latencyMs
            )
        )
    }

    fun performSwipe(direction: String): Boolean {
        val metrics = resources.displayMetrics
        val w = metrics.widthPixels.toFloat()
        val h = metrics.heightPixels.toFloat()
        val (sx, sy, ex, ey) = when (direction.lowercase().trim()) {
            "up" -> listOf(w * 0.5f, h * 0.72f, w * 0.5f, h * 0.28f)
            "down" -> listOf(w * 0.5f, h * 0.28f, w * 0.5f, h * 0.72f)
            "left" -> listOf(w * 0.80f, h * 0.5f, w * 0.20f, h * 0.5f)
            "right" -> listOf(w * 0.20f, h * 0.5f, w * 0.80f, h * 0.5f)
            else -> return false
        }
        val path = Path().apply {
            moveTo(sx, sy)
            lineTo(ex, ey)
        }
        val gesture = GestureDescription.Builder()
            .addStroke(GestureDescription.StrokeDescription(path, 0L, 280L))
            .build()
        return runCatching { dispatchGesture(gesture, null, null) }.getOrDefault(false)
    }

    /**
     * Explicit-request-only visual screen capture (Android 11+ / API 30).
     * Never persisted to disk; bitmaps are recycled immediately after JPEG base64 compression.
     */
    suspend fun captureScreenshotBase64(executor: Executor): Result<String> {
        val pkg = foregroundPackage()
        if (AccessibilityPrivacyGuard.isSensitivePackage(pkg, customBlockedPackages)) {
            return Result.failure(SecurityException("FLAG_SECURE: Protected app ($pkg) is blocked by Privacy Guard."))
        }
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) {
            return Result.failure(UnsupportedOperationException("On-demand screenshot capture requires Android 11 (API 30) or newer."))
        }
        return captureScreenshotApi30(executor)
    }

    @RequiresApi(Build.VERSION_CODES.R)
    private suspend fun captureScreenshotApi30(executor: Executor): Result<String> =
        suspendCancellableCoroutine { cont ->
            runCatching {
                takeScreenshot(
                    Display.DEFAULT_DISPLAY,
                    executor,
                    object : TakeScreenshotCallback {
                        override fun onSuccess(result: ScreenshotResult) {
                            var hwBmp: Bitmap? = null
                            var softBmp: Bitmap? = null
                            var scaled: Bitmap? = null
                            try {
                                hwBmp = Bitmap.wrapHardwareBuffer(result.hardwareBuffer, result.colorSpace)
                                result.hardwareBuffer.close()
                                if (hwBmp == null) {
                                    cont.resume(Result.failure(IllegalStateException("Empty screenshot frame returned.")))
                                    return
                                }
                                softBmp = hwBmp.copy(Bitmap.Config.ARGB_8888, false)
                                val maxSide = 768f
                                val scale = (maxSide / maxOf(softBmp.width, softBmp.height)).coerceAtMost(1f)
                                val finalBmp = if (scale < 1f) {
                                    Bitmap.createScaledBitmap(
                                        softBmp,
                                        (softBmp.width * scale).toInt().coerceAtLeast(1),
                                        (softBmp.height * scale).toInt().coerceAtLeast(1),
                                        true
                                    ).also { scaled = it }
                                } else softBmp
                                val out = ByteArrayOutputStream()
                                finalBmp.compress(Bitmap.CompressFormat.JPEG, 76, out)
                                cont.resume(Result.success(Base64.encodeToString(out.toByteArray(), Base64.NO_WRAP)))
                            } catch (e: Exception) {
                                cont.resume(Result.failure(e))
                            } finally {
                                if (scaled != null && scaled !== softBmp) scaled?.recycle()
                                softBmp?.recycle()
                                hwBmp?.recycle()
                            }
                        }

                        override fun onFailure(errorCode: Int) {
                            val msg = when (errorCode) {
                                ERROR_TAKE_SCREENSHOT_SECURE_WINDOW -> "FLAG_SECURE: This app protects its screen from capture."
                                ERROR_TAKE_SCREENSHOT_INTERVAL_TIME_SHORT -> "Please wait a second before taking another screenshot."
                                else -> "Screenshot declined by Android (code $errorCode)."
                            }
                            cont.resume(Result.failure(IllegalStateException(msg)))
                        }
                    }
                )
            }.onFailure { err ->
                if (cont.isActive) cont.resume(Result.failure(err))
            }
        }

    private fun scrollRecursive(node: AccessibilityNodeInfo, action: Int, depth: Int): Boolean {
        if (depth > 18) return false
        if (node.isScrollable && runCatching { node.performAction(action) }.getOrDefault(false)) {
            return true
        }
        val count = runCatching { node.childCount }.getOrDefault(0).coerceAtMost(40)
        for (i in 0 until count) {
            val child = runCatching { node.getChild(i) }.getOrNull() ?: continue
            val scrolled = try {
                scrollRecursive(child, action, depth + 1)
            } finally {
                safeRecycle(child)
            }
            if (scrolled) return true
        }
        return false
    }

    private fun traverse(
        node: AccessibilityNodeInfo,
        out: MutableList<ScreenElement>,
        maxNodes: Int,
        depth: Int = 0,
        indexInParent: Int = 0
    ) {
        if (out.size >= maxNodes || depth > 22) return
        // NEVER capture password / masked field contents
        val isPwd = runCatching { node.isPassword }.getOrDefault(false)
        if (!isPwd) {
            val text = runCatching { node.text?.toString() }.getOrNull().orEmpty().trim()
            val desc = runCatching { node.contentDescription?.toString() }.getOrNull().orEmpty().trim()
            val viewId = runCatching { node.viewIdResourceName }.getOrNull().orEmpty()
            val clickable = runCatching { node.isClickable }.getOrDefault(false)
            val editable = runCatching { node.isEditable }.getOrDefault(false)
            if (text.isNotBlank() || desc.isNotBlank() || clickable || editable) {
                val bounds = Rect()
                runCatching { node.getBoundsInScreen(bounds) }
                out.add(
                    ScreenElement(
                        text = text,
                        contentDesc = desc,
                        viewId = viewId,
                        className = runCatching { node.className?.toString() }.getOrNull().orEmpty(),
                        clickable = clickable,
                        editable = editable,
                        boundsLeft = bounds.left,
                        boundsTop = bounds.top,
                        boundsRight = bounds.right,
                        boundsBottom = bounds.bottom,
                        isEnabled = runCatching { node.isEnabled }.getOrDefault(true),
                        isChecked = runCatching { node.isChecked }.getOrDefault(false),
                        indexInParent = indexInParent
                    )
                )
            }
        }
        val count = runCatching { node.childCount }.getOrDefault(0).coerceAtMost(40)
        for (i in 0 until count) {
            val child = runCatching { node.getChild(i) }.getOrNull() ?: continue
            try {
                traverse(child, out, maxNodes, depth + 1, i)
            } finally {
                safeRecycle(child)
            }
            if (out.size >= maxNodes) return
        }
    }

    companion object {
        private const val LEARN_COOLDOWN_MS = 2_500L

        @Volatile
        var instance: RoseAccessibilityService? = null
            private set

        @Volatile
        var passiveLearningEnabled: Boolean = false

        @Volatile
        var customBlockedPackages: Set<String> = emptySet()

        var onAppStructureLearned: ((packageName: String, labels: List<String>) -> Unit)? = null

        var onRoseTransitionRecorded: ((UiTraceStep) -> Unit)? = null

        private val _currentForegroundPackage = MutableStateFlow("")
        val currentForegroundPackage: StateFlow<String> = _currentForegroundPackage.asStateFlow()

        private val _isConnected = MutableStateFlow(false)
        val isConnected: StateFlow<Boolean> = _isConnected.asStateFlow()

        private val _lastSnapshot = MutableStateFlow<ScreenSnapshot?>(null)
        val lastSnapshot: StateFlow<ScreenSnapshot?> = _lastSnapshot.asStateFlow()
    }
}
