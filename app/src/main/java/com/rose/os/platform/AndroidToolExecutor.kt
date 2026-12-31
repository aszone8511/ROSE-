package com.rose.os.platform

import android.accessibilityservice.AccessibilityService
import com.rose.os.core.extensions.CapabilityMarketplaceStore
import com.rose.os.core.extensions.ExtensionStatus
import com.rose.os.core.extensions.RiskLevel
import com.rose.os.core.orchestrator.ExecutionOutcome
import com.rose.os.core.orchestrator.SafeMathEvaluator
import com.rose.os.core.orchestrator.ToolExecutor
import com.rose.os.core.orchestrator.VerificationEvidence
import com.rose.os.platform.accessibility.RoseAccessibilityService
import com.rose.os.platform.launcher.AppLauncherRepository
import com.rose.os.platform.storage.RoseDatabaseHelper
import com.rose.os.platform.system.RoseNotificationListenerService
import com.rose.os.platform.system.SystemControlBridge
import com.rose.os.platform.termux.TermuxBridge
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class AndroidToolExecutor(
    private val appLauncher: AppLauncherRepository,
    private val termuxBridge: TermuxBridge,
    private val marketplace: CapabilityMarketplaceStore,
    private val db: RoseDatabaseHelper,
    private val systemBridge: SystemControlBridge,
    private val configuredAiCount: () -> Int
) : ToolExecutor {

    override suspend fun execute(toolName: String, arguments: Map<String, String>): ExecutionOutcome {
        return when (toolName) {
            "open_app" -> {
                val query = arguments["app_query"].orEmpty()
                if (query.isBlank()) {
                    ExecutionOutcome(toolName, false, emptyList(), "No app name specified.", "INVALID_ARGUMENT")
                } else {
                    appLauncher.launchByQuery(query)
                }
            }

            "read_screen" -> {
                val service = RoseAccessibilityService.instance
                    ?: return missingAccessibility(toolName)
                val snap = service.captureSnapshot()
                    ?: return ExecutionOutcome(toolName, false, emptyList(), "No active window content returned.", "NO_WINDOW")
                ExecutionOutcome(
                    toolName = toolName,
                    claimedSuccess = true,
                    evidence = listOf(
                        VerificationEvidence("accessibility_package", snap.packageName),
                        VerificationEvidence("node_count", snap.elements.size.toString())
                    ),
                    outputSummary = snap.summarize()
                )
            }

            "tap_element" -> {
                val target = arguments["target"].orEmpty()
                val service = RoseAccessibilityService.instance ?: return missingAccessibility(toolName)
                val ok = service.clickByText(target)
                if (ok) {
                    ExecutionOutcome(toolName, true, listOf(VerificationEvidence("clicked_text", target)), "Tapped '$target'.")
                } else {
                    ExecutionOutcome(toolName, false, emptyList(), "Couldn't find a clickable element matching '$target'.", "ELEMENT_NOT_FOUND")
                }
            }

            "scroll_screen" -> {
                val service = RoseAccessibilityService.instance ?: return missingAccessibility(toolName)
                val ok = service.scrollForward()
                if (ok) {
                    ExecutionOutcome(toolName, true, listOf(VerificationEvidence("scrolled", "forward")), "Scrolled screen forward.")
                } else {
                    ExecutionOutcome(toolName, false, emptyList(), "No scrollable container found on screen.", "NOT_SCROLLABLE")
                }
            }

            "type_text" -> {
                val text = arguments["text"].orEmpty()
                val service = RoseAccessibilityService.instance ?: return missingAccessibility(toolName)
                val ok = service.typeIntoFocused(text)
                if (ok) {
                    ExecutionOutcome(toolName, true, listOf(VerificationEvidence("typed_length", text.length.toString())), "Typed into the focused input.")
                } else {
                    ExecutionOutcome(toolName, false, emptyList(), "No editable field is currently focused.", "NO_FOCUS")
                }
            }

            "press_back" -> {
                val service = RoseAccessibilityService.instance ?: return missingAccessibility(toolName)
                val ok = service.performGlobalAction(AccessibilityService.GLOBAL_ACTION_BACK)
                ExecutionOutcome(
                    toolName,
                    ok,
                    if (ok) listOf(VerificationEvidence("global_action", "BACK")) else emptyList(),
                    if (ok) "Pressed Back." else "Android declined global Back action."
                )
            }

            "press_home" -> {
                val service = RoseAccessibilityService.instance ?: return missingAccessibility(toolName)
                val ok = service.performGlobalAction(AccessibilityService.GLOBAL_ACTION_HOME)
                ExecutionOutcome(
                    toolName,
                    ok,
                    if (ok) listOf(VerificationEvidence("global_action", "HOME")) else emptyList(),
                    if (ok) "Returned to Home screen." else "Android declined global Home action."
                )
            }

            "notifications_read" -> {
                if (!RoseNotificationListenerService.isConnected.value) {
                    return ExecutionOutcome(
                        toolName,
                        false,
                        emptyList(),
                        "Notification access is off. Enable it in More → Phone → Notifications.",
                        "MISSING_PERMISSION"
                    )
                }
                val notes = RoseNotificationListenerService.notifications.value.take(6)
                val summary = if (notes.isEmpty()) {
                    "No recent notifications captured since ROSE started."
                } else {
                    notes.joinToString("\n") { "• ${it.title}: ${it.text}" }
                }
                ExecutionOutcome(toolName, true, listOf(VerificationEvidence("notification_count", notes.size.toString())), summary)
            }

            "clipboard_read" -> {
                val text = systemBridge.readClipboard()
                val summary = if (text.isBlank()) "Clipboard is empty." else "Clipboard: \"${text.take(280)}\""
                ExecutionOutcome(toolName, true, listOf(VerificationEvidence("clipboard_length", text.length.toString())), summary)
            }

            "device_status" -> {
                val bat = systemBridge.batteryPercent()
                val free = "%.1f".format(systemBridge.freeStorageGb().coerceAtLeast(0.0))
                val acc = if (RoseAccessibilityService.isConnected.value) "ON" else "OFF"
                val notif = if (RoseNotificationListenerService.isConnected.value) "ON" else "OFF"
                val termux = if (termuxBridge.isTermuxInstalled()) "INSTALLED" else "MISSING"
                val aiCount = configuredAiCount()
                val summary = """
                    ROSE OS Status:
                    • Battery: ${if (bat >= 0) "$bat%" else "Unknown"}
                    • Free storage: $free GB
                    • AI providers ready: $aiCount (free tiers)
                    • Accessibility: $acc | Notifications: $notif
                    • Termux: $termux
                    • Saved memories: ${db.listMemories(100).size} | Learned apps: ${db.listLearnedApps().size}
                """.trimIndent()
                ExecutionOutcome(toolName, true, listOf(VerificationEvidence("telemetry_read", "bat=$bat,ai=$aiCount")), summary)
            }

            "time_date" -> {
                val now = SimpleDateFormat("EEEE, MMMM d, yyyy • h:mm a", Locale.getDefault()).format(Date())
                ExecutionOutcome(toolName, true, listOf(VerificationEvidence("system_clock", now)), "It's $now.")
            }

            "remember_fact" -> {
                val fact = arguments["fact"].orEmpty().trim()
                if (fact.isBlank()) {
                    ExecutionOutcome(toolName, false, emptyList(), "Tell me what you'd like me to remember.", "INVALID_ARGUMENT")
                } else {
                    val id = db.addMemory("user", fact)
                    ExecutionOutcome(toolName, true, listOf(VerificationEvidence("sqlite_memory_id", id.toString())), "Saved to long-term memory: \"$fact\"")
                }
            }

            "recall_memory" -> {
                val items = db.listMemories(10)
                val summary = if (items.isEmpty()) {
                    "Nothing saved yet. Say \"Remember my exam is Friday\" to save your first memory."
                } else {
                    "Here's what I remember:\n" + items.joinToString("\n") { "• ${it.content}" }
                }
                ExecutionOutcome(toolName, true, listOf(VerificationEvidence("memory_count", items.size.toString())), summary)
            }

            "learned_apps" -> {
                val apps = db.listLearnedApps().take(10)
                val summary = if (apps.isEmpty()) {
                    "No app layouts learned yet. Enable Accessibility and open your favorite apps so ROSE maps their buttons."
                } else {
                    apps.joinToString("\n") { "• ${it.appLabel} (${it.visitCount} visits): ${it.knownElements.take(5).joinToString(", ")}" }
                }
                ExecutionOutcome(toolName, true, listOf(VerificationEvidence("learned_apps_count", apps.size.toString())), summary)
            }

            "calculate" -> {
                val expr = arguments["expression"].orEmpty()
                val value = SafeMathEvaluator.evaluate(expr)
                if (value != null) {
                    val clean = if (value % 1.0 == 0.0) value.toLong().toString() else "%.4f".format(value).trimEnd('0').trimEnd('.')
                    ExecutionOutcome(toolName, true, listOf(VerificationEvidence("math_result", clean)), "Result: $clean")
                } else {
                    ExecutionOutcome(toolName, false, emptyList(), "Couldn't evaluate '$expr'.", "INVALID_MATH")
                }
            }

            "help" -> {
                val summary = """
                    Built-in commands (work offline, \$0):
                    • Open <app> — launch any installed app
                    • Check battery / status / time / date
                    • Calculate 25 * 48
                    • Remember <note> / What do you remember
                    • Read screen / Tap <button> / Scroll down / Type <text> / Go back
                    • Read clipboard / Read my notifications
                    • Show me the whole structure / Open the office
                    • ULTRON, audit all installed integrations
                """.trimIndent()
                ExecutionOutcome(toolName, true, listOf(VerificationEvidence("builtin_catalog", "12_commands")), summary)
            }

            "termux_run" -> {
                val command = arguments["command"].orEmpty()
                if (command.isBlank()) {
                    return ExecutionOutcome(toolName, false, emptyList(), "No Termux command provided.", "INVALID_ARGUMENT")
                }
                val result = termuxBridge.dispatchCommand(command)
                if (result.isSuccess) {
                    ExecutionOutcome(toolName, true, listOf(VerificationEvidence("termux_intent_dispatched", command.take(64))), result.getOrThrow())
                } else {
                    ExecutionOutcome(toolName, false, emptyList(), result.exceptionOrNull()?.message ?: "Termux dispatch failed.", "TERMUX_UNAVAILABLE")
                }
            }

            "audit_integrations" -> {
                val all = marketplace.listAll()
                val highRisk = all.filter { it.securityReport?.riskLevel == RiskLevel.HIGH }
                val failed = all.filter { it.status == ExtensionStatus.FAILED }
                val summary = buildString {
                    appendLine("Audited ${all.size} tracked extension(s):")
                    appendLine("• Active: ${all.count { it.status == ExtensionStatus.ACTIVE }}")
                    appendLine("• Analyzed/Prepared: ${all.count { it.status == ExtensionStatus.ANALYZED || it.status == ExtensionStatus.PREPARED }}")
                    appendLine("• Discovered (not installed): ${all.count { it.status == ExtensionStatus.DISCOVERED }}")
                    appendLine("• Failed: ${failed.size} | High-risk: ${highRisk.size}")
                }.trim()
                ExecutionOutcome(toolName, true, listOf(VerificationEvidence("registry_audited_count", all.size.toString())), summary)
            }

            else -> ExecutionOutcome(toolName, false, emptyList(), "Tool '$toolName' is not installed yet.", "TOOL_NOT_FOUND")
        }
    }

    private fun missingAccessibility(toolName: String) = ExecutionOutcome(
        toolName = toolName,
        claimedSuccess = false,
        evidence = emptyList(),
        outputSummary = "Accessibility service is off. Turn on 'ROSE Screen & Action Engine' in More → Phone → Accessibility.",
        error = "MISSING_PERMISSION"
    )
}
