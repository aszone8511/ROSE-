package com.rose.os.platform

import com.rose.os.core.extensions.CapabilityMarketplaceStore
import com.rose.os.core.extensions.ExtensionStatus
import com.rose.os.core.extensions.RiskLevel
import com.rose.os.core.orchestrator.ExecutionOutcome
import com.rose.os.core.orchestrator.ToolExecutor
import com.rose.os.core.orchestrator.VerificationEvidence
import com.rose.os.platform.accessibility.RoseAccessibilityService
import com.rose.os.platform.launcher.AppLauncherRepository
import com.rose.os.platform.termux.TermuxBridge

class AndroidToolExecutor(
    private val appLauncher: AppLauncherRepository,
    private val termuxBridge: TermuxBridge,
    private val marketplace: CapabilityMarketplaceStore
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
                    ?: return ExecutionOutcome(
                        toolName = toolName,
                        claimedSuccess = false,
                        evidence = emptyList(),
                        outputSummary = "Accessibility service is not enabled yet. Enable 'ROSE Screen & Action Engine' in Settings -> System Setup.",
                        error = "MISSING_PERMISSION"
                    )
                val snap = service.captureSnapshot()
                    ?: return ExecutionOutcome(
                        toolName = toolName,
                        claimedSuccess = false,
                        evidence = emptyList(),
                        outputSummary = "No active window content was returned by Android.",
                        error = "NO_WINDOW"
                    )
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

            "termux_run" -> {
                val command = arguments["command"].orEmpty()
                if (command.isBlank()) {
                    return ExecutionOutcome(toolName, false, emptyList(), "No Termux command provided.", "INVALID_ARGUMENT")
                }
                val result = termuxBridge.dispatchCommand(command)
                if (result.isSuccess) {
                    ExecutionOutcome(
                        toolName = toolName,
                        claimedSuccess = true,
                        evidence = listOf(VerificationEvidence("termux_intent_dispatched", command.take(64))),
                        outputSummary = result.getOrThrow()
                    )
                } else {
                    ExecutionOutcome(
                        toolName = toolName,
                        claimedSuccess = false,
                        evidence = emptyList(),
                        outputSummary = result.exceptionOrNull()?.message ?: "Termux dispatch failed.",
                        error = "TERMUX_UNAVAILABLE"
                    )
                }
            }

            "audit_integrations" -> {
                val all = marketplace.listAll()
                val highRisk = all.filter { it.securityReport?.riskLevel == RiskLevel.HIGH }
                val failed = all.filter { it.status == ExtensionStatus.FAILED }
                val summary = buildString {
                    appendLine("Audited ${all.size} tracked extension(s):")
                    appendLine("- Active: ${all.count { it.status == ExtensionStatus.ACTIVE }}")
                    appendLine("- Analyzed/Prepared: ${all.count { it.status == ExtensionStatus.ANALYZED || it.status == ExtensionStatus.PREPARED }}")
                    appendLine("- Discovered (not yet installed): ${all.count { it.status == ExtensionStatus.DISCOVERED }}")
                    appendLine("- Failed: ${failed.size}")
                    appendLine("- High-risk security flags: ${highRisk.size}")
                }.trim()
                ExecutionOutcome(
                    toolName = toolName,
                    claimedSuccess = true,
                    evidence = listOf(VerificationEvidence("registry_audited_count", all.size.toString())),
                    outputSummary = summary
                )
            }

            else -> ExecutionOutcome(
                toolName = toolName,
                claimedSuccess = false,
                evidence = emptyList(),
                outputSummary = "Tool '$toolName' is not installed yet.",
                error = "TOOL_NOT_FOUND"
            )
        }
    }
}
