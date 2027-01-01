package com.rose.os.ui.screens.studio

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CloudDone
import androidx.compose.material.icons.rounded.RestartAlt
import androidx.compose.material.icons.rounded.Save
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.rose.os.RoseApplication
import com.rose.os.core.ai.AgentModelConfig
import com.rose.os.core.ai.AiProviderConfig
import com.rose.os.core.ai.ChatMessage
import com.rose.os.core.ai.ModelRegistry
import com.rose.os.core.ai.ModelTarget
import com.rose.os.ui.components.GlassCard
import com.rose.os.ui.components.LuminousBadge
import com.rose.os.ui.components.RoseActionButton
import com.rose.os.ui.components.RoseButtonVariant
import com.rose.os.ui.components.RoseChip
import com.rose.os.ui.components.RoseCollapsibleCard
import com.rose.os.ui.components.RoseHudInput
import com.rose.os.ui.theme.RoseColors
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

/**
 * Per-agent independent model binding matrix inside Studio → AI Brain.
 * Allows every specialist runner to bind its own provider account, model ID,
 * fallback model, temperature, max output tokens, and global fallback policy.
 */
fun LazyListScope.studioAgentModelsSection(
    app: RoseApplication,
    scope: CoroutineScope,
    providers: List<AiProviderConfig>,
    agentConfigs: Map<String, AgentModelConfig>,
    modelsMap: Map<String, List<String>>,
    expandedAgentId: String?,
    onToggleAgentExpand: (String) -> Unit,
    onStatusNote: (String) -> Unit
) {
    val specialists = ModelRegistry.defaultSpecialists()
    val configuredAccounts = providers.filter { it.apiKey.isNotBlank() }

    item(key = "agent-models-header") {
        GlassCard(accent = RoseColors.NeuralViolet, showBrackets = true, modifier = Modifier.fillMaxWidth()) {
            Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("AGENT MODEL ASSIGNMENTS", color = RoseColors.NeuralViolet, style = MaterialTheme.typography.labelMedium)
                    LuminousBadge("${specialists.size} RUNNERS", RoseColors.NeuralViolet)
                }
                Text(
                    "Assign different free providers & models per specialist (e.g. Gemini for Vision, Qwen/DeepSeek for Coder, fast model for Automation). Fallback events are always recorded.",
                    color = RoseColors.TextSecondary,
                    style = MaterialTheme.typography.bodySmall
                )
            }
        }
    }

    items(specialists, key = { "spec-${it.agentId}" }) { spec ->
        val saved = agentConfigs[spec.agentId] ?: spec.defaults
        val isExpanded = expandedAgentId == spec.agentId

        var selectedAccountId by remember(spec.agentId, saved) { mutableStateOf(saved.primaryTarget?.accountId.orEmpty()) }
        var modelId by remember(spec.agentId, saved) { mutableStateOf(saved.primaryTarget?.modelId.orEmpty()) }
        var fbAccountId by remember(spec.agentId, saved) { mutableStateOf(saved.fallbackTargets.firstOrNull()?.accountId.orEmpty()) }
        var fbModelId by remember(spec.agentId, saved) { mutableStateOf(saved.fallbackTargets.firstOrNull()?.modelId.orEmpty()) }
        var tempValue by remember(spec.agentId, saved) { mutableFloatStateOf(saved.temperature ?: 0.35f) }
        var allowGlobal by remember(spec.agentId, saved) { mutableStateOf(saved.allowGlobalFallback) }
        var testBusy by remember(spec.agentId) { mutableStateOf(false) }
        var testNote by remember(spec.agentId) { mutableStateOf<Pair<Boolean, String>?>(null) }

        val badgeText = saved.primaryTarget?.let { it.modelId.substringAfterLast('/').take(12) } ?: "GLOBAL"
        val badgeColor = if (saved.primaryTarget != null) RoseColors.Success else RoseColors.TextMuted

        RoseCollapsibleCard(
            title = spec.displayName,
            subtitle = spec.description,
            accent = badgeColor,
            expanded = isExpanded,
            onToggle = { onToggleAgentExpand(spec.agentId) },
            trailingBadge = { LuminousBadge(badgeText, badgeColor) }
        ) {
            Text("Primary Provider Account", color = RoseColors.TextMuted, style = MaterialTheme.typography.labelSmall)
            if (configuredAccounts.isEmpty()) {
                Text("Save at least one API key above to pin a custom provider per agent.", color = RoseColors.Warning, style = MaterialTheme.typography.bodySmall)
            } else {
                LazyRow(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                    item {
                        RoseChip("Global default", selectedAccountId.isBlank(), RoseColors.NeuralViolet) {
                            selectedAccountId = ""
                            modelId = ""
                        }
                    }
                    items(configuredAccounts, key = { "${spec.agentId}-p-${it.id}" }) { p ->
                        RoseChip(p.displayName.substringBefore(" "), selectedAccountId == p.id, RoseColors.FridayCyan) {
                            selectedAccountId = p.id
                            val discovered = modelsMap[p.id].orEmpty()
                            if (modelId.isBlank()) modelId = discovered.firstOrNull() ?: p.model
                        }
                    }
                }
            }

            if (selectedAccountId.isNotBlank()) {
                RoseHudInput(modelId, { modelId = it }, "Primary model ID", RoseColors.FridayCyan, showClear = true)
                val cachedModels = modelsMap[selectedAccountId].orEmpty()
                if (cachedModels.isNotEmpty()) {
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                        items(cachedModels.take(12)) { m ->
                            RoseChip(m.substringAfterLast('/'), m == modelId, RoseColors.FridayCyan) { modelId = m }
                        }
                    }
                }
            }

            Text("Optional Fallback Target", color = RoseColors.TextMuted, style = MaterialTheme.typography.labelSmall)
            if (configuredAccounts.isNotEmpty()) {
                LazyRow(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                    item {
                        RoseChip("None", fbAccountId.isBlank(), RoseColors.TextDim) {
                            fbAccountId = ""
                            fbModelId = ""
                        }
                    }
                    items(configuredAccounts, key = { "${spec.agentId}-fb-${it.id}" }) { p ->
                        RoseChip(p.displayName.substringBefore(" "), fbAccountId == p.id, RoseColors.JarvisGold) {
                            fbAccountId = p.id
                            if (fbModelId.isBlank()) fbModelId = p.model
                        }
                    }
                }
            }
            if (fbAccountId.isNotBlank()) {
                RoseHudInput(fbModelId, { fbModelId = it }, "Fallback model ID", RoseColors.JarvisGold, showClear = true)
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("Temperature", color = RoseColors.TextSecondary, style = MaterialTheme.typography.labelSmall)
                Text("${(tempValue * 100).roundToInt() / 100f}", color = RoseColors.FridayCyan, fontSize = 11.sp, fontFamily = FontFamily.Monospace)
            }
            Slider(
                value = tempValue,
                onValueChange = { tempValue = it },
                valueRange = 0f..1.2f,
                colors = SliderDefaults.colors(thumbColor = RoseColors.FridayCyan, activeTrackColor = RoseColors.FridayCyan)
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("Allow global fallback if unavailable", color = RoseColors.TextSecondary, style = MaterialTheme.typography.bodySmall)
                Switch(
                    checked = allowGlobal,
                    onCheckedChange = { allowGlobal = it },
                    colors = SwitchDefaults.colors(checkedThumbColor = RoseColors.Success)
                )
            }

            LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                item {
                    RoseActionButton("Save", RoseColors.Success, icon = Icons.Rounded.Save, variant = RoseButtonVariant.PRIMARY, compact = true, onClick = {
                        val primary = if (selectedAccountId.isNotBlank() && modelId.isNotBlank()) ModelTarget(selectedAccountId, modelId.trim()) else null
                        val fallbacks = if (fbAccountId.isNotBlank() && fbModelId.isNotBlank()) listOf(ModelTarget(fbAccountId, fbModelId.trim())) else emptyList()
                        app.saveAgentModelConfig(
                            saved.copy(
                                primaryTarget = primary,
                                fallbackTargets = fallbacks,
                                temperature = (tempValue * 100).roundToInt() / 100f,
                                allowGlobalFallback = allowGlobal
                            )
                        )
                        onStatusNote("Saved model binding for ${spec.displayName}.")
                    })
                }
                item {
                    RoseActionButton(
                        label = if (testBusy) "Testing..." else "Test",
                        accent = RoseColors.FridayCyan,
                        icon = Icons.Rounded.CloudDone,
                        compact = true,
                        enabled = !testBusy,
                        onClick = {
                            testBusy = true
                            scope.launch {
                                val res = app.modelRegistry.completeForAgent(
                                    agentId = spec.agentId,
                                    messages = listOf(ChatMessage("user", "Reply with OK only.")),
                                    taskId = "diag-${spec.agentId}",
                                    defaultModelByAccount = app.defaultModelByAccountMap()
                                )
                                val note = if (res.success) {
                                    "✓ ${res.model ?: res.providerId} (${res.latencyMs}ms)" + (if (res.fallbackUsed) " [fallback]" else "")
                                } else {
                                    "✗ ${res.error ?: res.text.take(90)}"
                                }
                                testNote = res.success to note
                                onStatusNote("${spec.displayName}: $note")
                                testBusy = false
                            }
                        }
                    )
                }
                item {
                    RoseActionButton("Reset", RoseColors.TextMuted, icon = Icons.Rounded.RestartAlt, variant = RoseButtonVariant.GHOST, compact = true, onClick = {
                        app.resetAgentModelConfig(spec.agentId)
                        testNote = null
                        onStatusNote("Reset ${spec.displayName} to global default.")
                    })
                }
            }
            if (testNote != null) {
                Text(
                    testNote!!.second,
                    color = if (testNote!!.first) RoseColors.Success else RoseColors.Danger,
                    fontSize = 10.sp,
                    fontFamily = FontFamily.Monospace
                )
            }
        }
    }
}
