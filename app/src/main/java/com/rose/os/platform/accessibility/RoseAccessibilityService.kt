package com.rose.os.platform.accessibility

import android.accessibilityservice.AccessibilityService
import android.os.Bundle
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

data class ScreenElement(
    val text: String,
    val contentDesc: String,
    val viewId: String,
    val className: String,
    val clickable: Boolean,
    val editable: Boolean
) {
    val label: String
        get() = text.ifBlank { contentDesc }.ifBlank { viewId.substringAfterLast("/") }
}

data class ScreenSnapshot(
    val packageName: String,
    val elements: List<ScreenElement>,
    val capturedAtMs: Long = System.currentTimeMillis()
) {
    fun summarize(maxItems: Int = 18): String {
        val labels = elements.map { it.label }.filter { it.isNotBlank() }.distinct().take(maxItems)
        return if (labels.isEmpty()) {
            "Package: $packageName (no readable text nodes visible)"
        } else {
            "Package: $packageName\nVisible UI: ${labels.joinToString(" | ")}"
        }
    }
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

        val now = System.currentTimeMillis()
        val isWindowChange = event.eventType == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED
        if (!isWindowChange && now - lastSnapshotAtMs < SNAPSHOT_COOLDOWN_MS) {
            return
        }
        val shouldLearn = isWindowChange && (now - (lastLearnedByPkg[pkg] ?: 0L) >= LEARN_COOLDOWN_MS)
        if (!shouldLearn && now - lastSnapshotAtMs < SNAPSHOT_COOLDOWN_MS) {
            return
        }

        val snap = captureSnapshot() ?: return
        lastSnapshotAtMs = now
        _lastSnapshot.value = snap

        if (shouldLearn) {
            val labels = snap.elements.map { it.label }.filter { it.isNotBlank() }.distinct().take(20)
            if (labels.isNotEmpty()) {
                if (lastLearnedByPkg.size > 100) lastLearnedByPkg.clear()
                lastLearnedByPkg[pkg] = now
                onAppStructureLearned?.invoke(pkg, labels)
            }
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

    fun captureSnapshot(): ScreenSnapshot? = runCatching {
        val root = rootInActiveWindow ?: return null
        val pkg = root.packageName?.toString().orEmpty()
        val elements = mutableListOf<ScreenElement>()
        traverse(root, elements, maxNodes = 80)
        ScreenSnapshot(packageName = pkg, elements = elements)
    }.getOrNull()

    fun clickByText(query: String): Boolean = runCatching {
        val root = rootInActiveWindow ?: return false
        val matches = root.findAccessibilityNodeInfosByText(query) ?: return false
        for (node in matches) {
            var cursor: AccessibilityNodeInfo? = node
            var depth = 0
            while (cursor != null && depth < 10) {
                if (cursor.isClickable && cursor.isEnabled && cursor.performAction(AccessibilityNodeInfo.ACTION_CLICK)) {
                    return true
                }
                cursor = cursor.parent
                depth++
            }
        }
        false
    }.getOrDefault(false)

    fun typeIntoFocused(text: String): Boolean = runCatching {
        val root = rootInActiveWindow ?: return false
        val target = root.findFocus(AccessibilityNodeInfo.FOCUS_INPUT) ?: return false
        val args = Bundle().apply {
            putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, text)
        }
        target.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args)
    }.getOrDefault(false)

    fun scrollForward(): Boolean = runCatching {
        val root = rootInActiveWindow ?: return false
        scrollRecursive(root, AccessibilityNodeInfo.ACTION_SCROLL_FORWARD, depth = 0)
    }.getOrDefault(false)

    fun scrollBackward(): Boolean = runCatching {
        val root = rootInActiveWindow ?: return false
        scrollRecursive(root, AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD, depth = 0)
    }.getOrDefault(false)

    private fun scrollRecursive(node: AccessibilityNodeInfo, action: Int, depth: Int): Boolean {
        if (depth > 18) return false
        if (node.isScrollable && runCatching { node.performAction(action) }.getOrDefault(false)) {
            return true
        }
        val count = runCatching { node.childCount }.getOrDefault(0).coerceAtMost(40)
        for (i in 0 until count) {
            val child = runCatching { node.getChild(i) }.getOrNull() ?: continue
            if (scrollRecursive(child, action, depth + 1)) return true
        }
        return false
    }

    private fun traverse(node: AccessibilityNodeInfo, out: MutableList<ScreenElement>, maxNodes: Int, depth: Int = 0) {
        if (out.size >= maxNodes || depth > 22) return
        val text = runCatching { node.text?.toString() }.getOrNull().orEmpty().trim()
        val desc = runCatching { node.contentDescription?.toString() }.getOrNull().orEmpty().trim()
        val viewId = runCatching { node.viewIdResourceName }.getOrNull().orEmpty()
        val clickable = runCatching { node.isClickable }.getOrDefault(false)
        val editable = runCatching { node.isEditable }.getOrDefault(false)
        if (text.isNotBlank() || desc.isNotBlank() || clickable || editable) {
            out.add(
                ScreenElement(
                    text = text,
                    contentDesc = desc,
                    viewId = viewId,
                    className = runCatching { node.className?.toString() }.getOrNull().orEmpty(),
                    clickable = clickable,
                    editable = editable
                )
            )
        }
        val count = runCatching { node.childCount }.getOrDefault(0).coerceAtMost(40)
        for (i in 0 until count) {
            val child = runCatching { node.getChild(i) }.getOrNull() ?: continue
            traverse(child, out, maxNodes, depth + 1)
            if (out.size >= maxNodes) return
        }
    }

    companion object {
        private const val SNAPSHOT_COOLDOWN_MS = 400L
        private const val LEARN_COOLDOWN_MS = 1_500L

        @Volatile
        var instance: RoseAccessibilityService? = null
            private set

        var onAppStructureLearned: ((packageName: String, labels: List<String>) -> Unit)? = null

        private val _isConnected = MutableStateFlow(false)
        val isConnected: StateFlow<Boolean> = _isConnected.asStateFlow()

        private val _lastSnapshot = MutableStateFlow<ScreenSnapshot?>(null)
        val lastSnapshot: StateFlow<ScreenSnapshot?> = _lastSnapshot.asStateFlow()
    }
}
