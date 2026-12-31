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

    override fun onServiceConnected() {
        super.onServiceConnected()
        instance = this
        _isConnected.value = true
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        if (event == null) return
        val pkg = event.packageName?.toString().orEmpty()
        if (pkg.isBlank() || pkg == packageName) return

        val snap = captureSnapshot()
        if (snap != null) {
            _lastSnapshot.value = snap
            if (event.eventType == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) {
                val labels = snap.elements.map { it.label }.filter { it.isNotBlank() }.distinct().take(20)
                if (labels.isNotEmpty()) {
                    onAppStructureLearned?.invoke(pkg, labels)
                }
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

    fun captureSnapshot(): ScreenSnapshot? {
        val root = rootInActiveWindow ?: return null
        val pkg = root.packageName?.toString().orEmpty()
        val elements = mutableListOf<ScreenElement>()
        traverse(root, elements, maxNodes = 80)
        return ScreenSnapshot(packageName = pkg, elements = elements)
    }

    fun clickByText(query: String): Boolean {
        val root = rootInActiveWindow ?: return false
        val matches = root.findAccessibilityNodeInfosByText(query)
        for (node in matches) {
            var cursor: AccessibilityNodeInfo? = node
            while (cursor != null) {
                if (cursor.isClickable && cursor.performAction(AccessibilityNodeInfo.ACTION_CLICK)) {
                    return true
                }
                cursor = cursor.parent
            }
        }
        return false
    }

    fun typeIntoFocused(text: String): Boolean {
        val root = rootInActiveWindow ?: return false
        val target = root.findFocus(AccessibilityNodeInfo.FOCUS_INPUT) ?: return false
        val args = Bundle().apply {
            putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, text)
        }
        return target.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args)
    }

    fun scrollForward(): Boolean {
        val root = rootInActiveWindow ?: return false
        return scrollRecursive(root)
    }

    private fun scrollRecursive(node: AccessibilityNodeInfo): Boolean {
        if (node.isScrollable && node.performAction(AccessibilityNodeInfo.ACTION_SCROLL_FORWARD)) {
            return true
        }
        for (i in 0 until node.childCount) {
            val child = node.getChild(i) ?: continue
            if (scrollRecursive(child)) return true
        }
        return false
    }

    private fun traverse(node: AccessibilityNodeInfo, out: MutableList<ScreenElement>, maxNodes: Int) {
        if (out.size >= maxNodes) return
        val text = node.text?.toString().orEmpty().trim()
        val desc = node.contentDescription?.toString().orEmpty().trim()
        val viewId = node.viewIdResourceName.orEmpty()
        if (text.isNotBlank() || desc.isNotBlank() || node.isClickable || node.isEditable) {
            out.add(
                ScreenElement(
                    text = text,
                    contentDesc = desc,
                    viewId = viewId,
                    className = node.className?.toString().orEmpty(),
                    clickable = node.isClickable,
                    editable = node.isEditable
                )
            )
        }
        for (i in 0 until node.childCount) {
            val child = node.getChild(i) ?: continue
            traverse(child, out, maxNodes)
        }
    }

    companion object {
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
