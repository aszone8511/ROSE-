package com.rose.os.ui.screens.office

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.rose.os.core.agents.DepartmentSpec
import com.rose.os.core.agents.RoseEcosystemRegistry
import com.rose.os.core.ai.AgentModelConfig
import com.rose.os.core.ai.ModelRegistry
import com.rose.os.core.ai.ModelRoutingEvent
import com.rose.os.ui.components.GlassCard
import com.rose.os.ui.components.LuminousBadge
import com.rose.os.ui.components.RoseActionButton
import com.rose.os.ui.components.RoseButtonVariant
import com.rose.os.ui.theme.RoseColors

@Composable
fun OfficeRosterTab(
    registry: RoseEcosystemRegistry,
    agentConfigs: Map<String, AgentModelConfig>,
    routingLogs: List<ModelRoutingEvent>,
    onOpenStudioModels: () -> Unit,
    onDispatchDeptTask: (DepartmentSpec) -> Unit
) {
    val specialists = ModelRegistry.defaultSpecialists()

    LazyColumn(modifier = Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        item(key = "roster-hdr") {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("SPECIALIST RUNNERS (${specialists.size})", color = RoseColors.NeuralViolet, style = MaterialTheme.typography.labelMedium)
                    Text("Each runner uses its own bound model, prompt & fallback chain", color = RoseColors.TextMuted, style = MaterialTheme.typography.bodySmall)
                }
                RoseActionButton(
                    label = "Models",
                    accent = RoseColors.NeuralViolet,
                    icon = Icons.Rounded.Tune,
                    variant = RoseButtonVariant.TONAL,
                    compact = true,
                    onClick = onOpenStudioModels
                )
            }
        }

        items(specialists, key = { it.agentId }) { spec ->
            val cfg = agentConfigs[spec.agentId] ?: spec.defaults
            val lastEv = routingLogs.firstOrNull { it.agentId == spec.agentId }
            val boundLabel = cfg.primaryTarget?.label ?: "Global default"
            val accent = if (lastEv?.isFallback == true) RoseColors.Warning else RoseColors.FridayCyan

            GlassCard(accent = accent, cornerRadius = 12.dp, modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(spec.displayName, color = RoseColors.TextPrimary, style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold))
                        LuminousBadge(
                            text = if (lastEv?.isFallback == true) "FALLBACK" else "BOUND",
                            color = accent
                        )
                    }
                    Text(spec.description, color = RoseColors.TextSecondary, style = MaterialTheme.typography.bodySmall)
                    Text(
                        "Model: $boundLabel · temp=${cfg.temperature ?: "auto"} · hist=${cfg.contextPolicy.maxHistoryMessages}" +
                            (if (lastEv != null) " · last=${lastEv.latencyMs}ms" else ""),
                        color = RoseColors.TextMuted,
                        fontSize = 10.sp,
                        fontFamily = FontFamily.Monospace,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }

        item(key = "dept-dir-hdr") {
            Text(
                "DOMAIN DEPARTMENTS (${registry.departments.size})",
                color = RoseColors.TextMuted,
                style = MaterialTheme.typography.labelSmall.copy(letterSpacing = 1.2.sp),
                modifier = Modifier.padding(top = 6.dp)
            )
        }

        items(registry.departments, key = { it.id }) { dept ->
            val count = registry.subAgentsForDepartment(dept.id).size
            GlassCard(accent = Color(dept.accentHex), cornerRadius = 12.dp, modifier = Modifier.fillMaxWidth()) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(10.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                        Text(dept.name, color = Color(dept.accentHex), style = MaterialTheme.typography.labelLarge)
                        Text(
                            "$count role profiles · ${dept.description}",
                            color = RoseColors.TextSecondary,
                            style = MaterialTheme.typography.bodySmall,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    RoseActionButton(
                        label = "Brief",
                        accent = Color(dept.accentHex),
                        compact = true,
                        onClick = { onDispatchDeptTask(dept) }
                    )
                }
            }
        }
    }
}
