package com.rose.os.ui.screens.studio

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.CloudDone
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Save
import androidx.compose.material.icons.rounded.Science
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.rose.os.RoseApplication
import com.rose.os.core.ai.AiProviderConfig
import com.rose.os.core.ai.AiRouter
import com.rose.os.core.ai.AiSanitizer
import com.rose.os.core.ai.FreeProviderPresets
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

fun LazyListScope.studioAiTabContent(
    app: RoseApplication,
    scope: CoroutineScope,
    cachedProviders: List<AiProviderConfig>,
    preferredId: String,
    smartKey: String,
    onSmartKeyChange: (String) -> Unit,
    smartBusy: Boolean,
    onSmartBusyChange: (Boolean) -> Unit,
    modelsMap: Map<String, List<String>>,
    onModelsMapChange: (Map<String, List<String>>) -> Unit,
    testResultMap: Map<String, Pair<Boolean, String>>,
    onTestResultMapChange: (Map<String, Pair<Boolean, String>>) -> Unit,
    expandedProviderId: String?,
    onToggleProviderExpand: (String) -> Unit,
    tick: Int,
    onBumpTick: () -> Unit,
    onStatusNote: (String) -> Unit,
    agentConfigs: Map<String, com.rose.os.core.ai.AgentModelConfig> = emptyMap(),
    expandedAgentId: String? = null,
    onToggleAgentExpand: ((String) -> Unit)? = null,
    onOpenEvolutionLab: (() -> Unit)? = null
) {
    if (onOpenEvolutionLab != null) {
        item(key = "studio-evolution-lab-entry") {
            GlassCard(
                accent = RoseColors.NeuralViolet,
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { onOpenEvolutionLab() }
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 10.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(9.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.weight(1f)
                    ) {
                        Icon(Icons.Rounded.Science, contentDescription = null, tint = RoseColors.NeuralViolet, modifier = Modifier.size(19.dp))
                        Column(verticalArrangement = Arrangement.spacedBy(1.dp)) {
                            Text(
                                "EVOLUTION LAB · v10 GENESIS",
                                color = RoseColors.NeuralViolet,
                                style = MaterialTheme.typography.labelMedium.copy(letterSpacing = 1.1.sp)
                            )
                            Text(
                                "Scorecard · Skills · GEPA · Tier-3 PRs · OTA Updates",
                                color = RoseColors.TextSecondary,
                                style = MaterialTheme.typography.bodySmall
                            )
                        }
                    }
                    Icon(Icons.Rounded.ChevronRight, contentDescription = "Open Evolution Lab", tint = RoseColors.TextMuted, modifier = Modifier.size(18.dp))
                }
            }
        }
    }

    item(key = "smart-connect-hero") {
        GlassCard(accent = RoseColors.FridayCyan, showBrackets = true, modifier = Modifier.fillMaxWidth()) {
            Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(9.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Rounded.Bolt, contentDescription = null, tint = RoseColors.FridayCyan, modifier = Modifier.size(17.dp))
                        Text("SMART CONNECT", color = RoseColors.FridayCyan, style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold, letterSpacing = 1.4.sp))
                    }
                    LuminousBadge("AUTO-DETECT", RoseColors.FridayCyan)
                }
                Text(
                    "Paste any free cloud key (OpenRouter sk-or-..., Gemini AIza..., Groq gsk_..., NVIDIA nvapi-...). ROSE detects the provider, fetches live models, tests latency, and saves securely.",
                    color = RoseColors.TextSecondary,
                    style = MaterialTheme.typography.bodySmall
                )
                Row(horizontalArrangement = Arrangement.spacedBy(7.dp), verticalAlignment = Alignment.CenterVertically) {
                    RoseHudInput(
                        value = smartKey,
                        onValueChange = onSmartKeyChange,
                        placeholder = "Paste free API key here...",
                        accent = RoseColors.FridayCyan,
                        isPassword = true,
                        showClear = true,
                        modifier = Modifier.weight(1f)
                    )
                    RoseActionButton(
                        label = if (smartBusy) "Testing..." else "Connect",
                        accent = RoseColors.FridayCyan,
                        icon = Icons.Rounded.AutoAwesome,
                        variant = RoseButtonVariant.PRIMARY,
                        enabled = !smartBusy && smartKey.isNotBlank(),
                        onClick = {
                            onSmartBusyChange(true)
                            val raw = smartKey
                            onStatusNote("Detecting provider & fetching live models...")
                            scope.launch {
                                val result = AiRouter(emptyList(), app.transport).autoConnect(raw)
                                if (result.availableModels.isNotEmpty()) {
                                    onModelsMapChange(modelsMap + (result.provider.id to result.availableModels))
                                    app.saveDiscoveredModels(result.provider.id, result.availableModels)
                                }
                                if (result.success) {
                                    app.saveProviderConfig(result.provider.id, result.provider.apiKey, result.provider.model, result.provider.baseUrl)
                                    app.setPreferredProvider(result.provider.id)
                                    onSmartKeyChange("")
                                    onTestResultMapChange(testResultMap + (result.provider.id to (true to result.message)))
                                    onStatusNote(result.message)
                                    onBumpTick()
                                } else {
                                    onTestResultMapChange(testResultMap + (result.provider.id to (false to result.message)))
                                    onStatusNote(result.message)
                                }
                                onSmartBusyChange(false)
                            }
                        }
                    )
                }
                if (smartKey.isNotBlank()) {
                    val guessed = AiSanitizer.detectProviderId(smartKey)
                    Text(
                        "Detected key type: ${FreeProviderPresets.defaults().firstOrNull { it.id == guessed }?.displayName ?: guessed}",
                        color = RoseColors.Success,
                        style = MaterialTheme.typography.labelSmall
                    )
                }
            }
        }
    }

    items(cachedProviders.size, key = { cachedProviders[it].id }) { idx ->
        val context = LocalContext.current
        val preset = cachedProviders[idx]
        val isDefault = preset.id == preferredId || (preferredId.isBlank() && preset.apiKey.isNotBlank() && idx == cachedProviders.indexOfFirst { it.apiKey.isNotBlank() })
        var keyText by remember(preset.id, tick) { mutableStateOf(preset.apiKey) }
        var modelText by remember(preset.id, tick) { mutableStateOf(preset.model) }
        var urlText by remember(preset.id, tick) { mutableStateOf(preset.baseUrl) }
        var busy by remember(preset.id) { mutableStateOf(false) }
        val liveModels = modelsMap[preset.id].orEmpty()
        val testOutcome = testResultMap[preset.id]
        val cardAccent = if (isDefault) RoseColors.Success else if (preset.apiKey.isNotBlank()) RoseColors.JarvisGold else RoseColors.GlassBorder
        val expanded = expandedProviderId == preset.id

        RoseCollapsibleCard(
            title = preset.displayName,
            subtitle = if (preset.apiKey.isNotBlank()) "Model: ${modelText.substringAfterLast("/")}" else "No key saved · tap to configure",
            accent = cardAccent,
            expanded = expanded,
            showBrackets = isDefault,
            onToggle = { onToggleProviderExpand(preset.id) },
            trailingBadge = {
                when {
                    isDefault -> LuminousBadge("DEFAULT", RoseColors.Success)
                    preset.apiKey.isNotBlank() -> LuminousBadge("SAVED", RoseColors.JarvisGold)
                    else -> LuminousBadge("EMPTY", RoseColors.TextDim)
                }
            }
        ) {
            if (preset.getKeyUrl.isNotBlank()) {
                Row(
                    modifier = Modifier.clickable {
                        runCatching {
                            context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(preset.getKeyUrl)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                        }
                    },
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(Icons.AutoMirrored.Rounded.OpenInNew, contentDescription = null, tint = RoseColors.FridayCyan, modifier = Modifier.size(14.dp))
                    Text("Get free API key", color = RoseColors.FridayCyan, style = MaterialTheme.typography.labelLarge)
                }
            }
            RoseHudInput(keyText, { keyText = it }, "Paste API key", cardAccent, isPassword = true, showClear = true)
            RoseHudInput(modelText, { modelText = it }, "Model ID (or tap Fetch)", cardAccent, showClear = true)
            if (preset.id == "custom-openai") {
                RoseHudInput(urlText, { urlText = it }, "OpenAI-compatible Base URL", cardAccent, showClear = true)
            }
            if (liveModels.isNotEmpty()) {
                LazyRow(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                    items(liveModels.take(18)) { mId ->
                        RoseChip(
                            label = mId.substringAfterLast("/"),
                            selected = mId == modelText.trim(),
                            accent = RoseColors.FridayCyan,
                            onClick = { modelText = mId }
                        )
                    }
                }
            }
            LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                item {
                    RoseActionButton("Fetch", RoseColors.JarvisGold, icon = Icons.Rounded.Refresh, compact = true, enabled = !busy, onClick = {
                        busy = true
                        val cand = preset.copy(apiKey = AiSanitizer.cleanApiKey(keyText), baseUrl = AiSanitizer.cleanBaseUrl(urlText))
                        onStatusNote("Fetching live models from ${preset.displayName}...")
                        scope.launch {
                            val res = AiRouter(emptyList(), app.transport).fetchAvailableModels(cand)
                            res.onSuccess { list ->
                                onModelsMapChange(modelsMap + (preset.id to list))
                                app.saveDiscoveredModels(preset.id, list)
                                if (list.isNotEmpty() && modelText !in list) modelText = list.first()
                                onStatusNote("Found ${list.size} active model(s) on ${preset.displayName}!")
                                onTestResultMapChange(testResultMap + (preset.id to (true to "Loaded ${list.size} live models — tap a chip to select.")))
                            }.onFailure { err ->
                                onTestResultMapChange(testResultMap + (preset.id to (false to (err.message ?: "Failed to fetch models"))))
                                onStatusNote(err.message ?: "Failed to fetch models.")
                            }
                            busy = false
                        }
                    })
                }
                item {
                    RoseActionButton("Test", RoseColors.FridayCyan, icon = Icons.Rounded.CloudDone, compact = true, enabled = !busy, onClick = {
                        busy = true
                        val cand = preset.copy(
                            apiKey = AiSanitizer.cleanApiKey(keyText),
                            model = AiSanitizer.cleanModelId(modelText),
                            baseUrl = AiSanitizer.cleanBaseUrl(urlText)
                        )
                        onTestResultMapChange(testResultMap + (preset.id to (true to "Pinging ${cand.model}...")))
                        scope.launch {
                            val res = AiRouter(listOf(cand), app.transport).testProvider(cand)
                            onTestResultMapChange(testResultMap + (preset.id to (res.success to res.text)))
                            onStatusNote(res.text)
                            if (res.success) {
                                app.saveProviderConfig(cand.id, cand.apiKey, cand.model, cand.baseUrl)
                                onBumpTick()
                            }
                            busy = false
                        }
                    })
                }
                item {
                    RoseActionButton("Save", RoseColors.RosePrimary, icon = Icons.Rounded.Save, compact = true, onClick = {
                        app.saveProviderConfig(preset.id, keyText, modelText, urlText)
                        onStatusNote("Saved ${preset.displayName} (${AiSanitizer.cleanModelId(modelText)}).")
                        onBumpTick()
                    })
                }
                if (!isDefault && keyText.isNotBlank()) {
                    item {
                        RoseActionButton("Use", RoseColors.Success, icon = Icons.Rounded.Check, variant = RoseButtonVariant.PRIMARY, compact = true, onClick = {
                            app.saveProviderConfig(preset.id, keyText, modelText, urlText)
                            app.setPreferredProvider(preset.id)
                            onStatusNote("Switched default AI to ${preset.displayName}!")
                            onBumpTick()
                        })
                    }
                }
            }
            if (testOutcome != null) {
                Text(
                    testOutcome.second,
                    color = if (testOutcome.first) RoseColors.Success else RoseColors.Danger,
                    fontSize = 10.5.sp,
                    fontFamily = FontFamily.Monospace
                )
            }
        }
    }

    if (onToggleAgentExpand != null) {
        studioAgentModelsSection(
            app = app,
            scope = scope,
            providers = cachedProviders,
            agentConfigs = agentConfigs,
            modelsMap = modelsMap,
            expandedAgentId = expandedAgentId,
            onToggleAgentExpand = onToggleAgentExpand,
            onStatusNote = onStatusNote
        )
    }
}
