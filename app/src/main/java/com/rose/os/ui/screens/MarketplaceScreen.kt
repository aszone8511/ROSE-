package com.rose.os.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.rose.os.core.extensions.AgentSkillParser
import com.rose.os.core.extensions.CapabilityMarketplaceStore
import com.rose.os.core.extensions.ExtensionEntry
import com.rose.os.core.extensions.ExtensionKind
import com.rose.os.core.extensions.ExtensionStatus
import com.rose.os.core.extensions.GitHubRepoClient
import com.rose.os.core.extensions.McpJsonRpcClient
import com.rose.os.core.extensions.RiskLevel
import com.rose.os.core.extensions.SecurityAuditor
import com.rose.os.ui.components.GlassCard
import com.rose.os.ui.components.RoseHudInput
import com.rose.os.ui.theme.RoseColors
import kotlinx.coroutines.launch

private enum class MarketTab(val label: String) {
    LIBRARY("Library"),
    DISCOVER("Discover"),
    CREATE("Skill+")
}

@Composable
fun MarketplaceScreen(
    marketplace: CapabilityMarketplaceStore,
    githubClient: GitHubRepoClient,
    mcpClient: McpJsonRpcClient,
    onPersist: () -> Unit,
    onPersistSnapshots: () -> Unit = {},
    onDeleteEntry: (String) -> Unit = {}
) {
    val scope = rememberCoroutineScope()
    var activeTab by remember { mutableStateOf(MarketTab.LIBRARY) }
    var filterKind by remember { mutableStateOf<ExtensionKind?>(null) }
    var githubQuery by remember { mutableStateOf("") }
    var mcpEndpoint by remember { mutableStateOf("") }
    var newSkillName by remember { mutableStateOf("") }
    var newSkillDesc by remember { mutableStateOf("") }
    var statusBanner by remember { mutableStateOf("Changes & snapshots persist in SQLite. External tools require audit before activation.") }
    var busy by remember { mutableStateOf(false) }

    val allEntries by marketplace.entriesFlow.collectAsState()
    val snapshots by marketplace.snapshotsFlow.collectAsState()
    val items = remember(allEntries, filterKind) {
        allEntries.filter { filterKind == null || it.kind == filterKind }
    }

    Column(modifier = Modifier.fillMaxSize()) {
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            MarketTab.entries.forEach { tab ->
                val sel = tab == activeTab
                Text(
                    tab.label,
                    color = if (sel) Color.White else RoseColors.TextMuted,
                    fontSize = 11.sp,
                    fontWeight = if (sel) FontWeight.Bold else FontWeight.Medium,
                    modifier = Modifier
                        .clip(RoundedCornerShape(14.dp))
                        .background(if (sel) RoseColors.FridayCyan.copy(alpha = 0.28f) else RoseColors.Glass)
                        .border(1.dp, if (sel) RoseColors.FridayCyan else RoseColors.GlassBorder, RoundedCornerShape(14.dp))
                        .clickable { activeTab = tab }
                        .padding(horizontal = 12.dp, vertical = 6.dp)
                )
            }
        }
        Spacer(Modifier.height(6.dp))
        Text(statusBanner, color = RoseColors.TextMuted, fontSize = 10.sp)
        Spacer(Modifier.height(8.dp))

        when (activeTab) {
            MarketTab.DISCOVER -> {
                GlassCard(accent = RoseColors.FridayCyan, showBrackets = true, modifier = Modifier.fillMaxWidth()) {
                    Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("GITHUB & MCP DISCOVERY", color = RoseColors.FridayCyan, fontSize = 11.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.2.sp)
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                            RoseHudInput(
                                value = githubQuery,
                                onValueChange = { githubQuery = it },
                                placeholder = "Search GitHub repos (e.g. android agent)",
                                accent = RoseColors.FridayCyan,
                                modifier = Modifier.weight(1f)
                            )
                            HudBtn("Find", RoseColors.FridayCyan, enabled = !busy && githubQuery.isNotBlank()) {
                                busy = true
                                statusBanner = "Searching GitHub..."
                                scope.launch {
                                    val searchRes = githubClient.searchRepositoriesDetailed(githubQuery.trim(), limit = 4)
                                    searchRes.fold(
                                        onSuccess = { found ->
                                            found.forEach { repo ->
                                                val readme = githubClient.fetchReadme(repo.fullName).take(2000)
                                                val audit = SecurityAuditor.audit(repo.fullName, repo.license, readme)
                                                marketplace.upsert(
                                                    ExtensionEntry(
                                                        id = "gh-${repo.fullName.replace('/', '-')}",
                                                        name = repo.fullName,
                                                        kind = ExtensionKind.GITHUB_REPO,
                                                        sourceUrl = repo.htmlUrl,
                                                        departmentIds = setOf("research", "engineering"),
                                                        version = if (repo.archived) "archived" else "live",
                                                        status = ExtensionStatus.DISCOVERED,
                                                        license = repo.license.ifBlank { "Verify" },
                                                        isFreeOpenSource = true,
                                                        description = repo.description,
                                                        securityReport = audit,
                                                        stars = repo.stars,
                                                        lastMessage = "Discovered via GitHub REST API"
                                                    )
                                                )
                                            }
                                            if (found.isNotEmpty()) {
                                                onPersist()
                                                statusBanner = "Saved ${found.size} repo(s) to Library."
                                                activeTab = MarketTab.LIBRARY
                                            } else {
                                                statusBanner = "No GitHub repos matched '${githubQuery.trim()}'."
                                            }
                                        },
                                        onFailure = { err ->
                                            statusBanner = err.message ?: "GitHub search failed."
                                        }
                                    )
                                    busy = false
                                }
                            }
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                            RoseHudInput(
                                value = mcpEndpoint,
                                onValueChange = { mcpEndpoint = it },
                                placeholder = "MCP server URL (http://...)",
                                accent = RoseColors.JarvisGold,
                                modifier = Modifier.weight(1f)
                            )
                            HudBtn("Test MCP", RoseColors.JarvisGold, enabled = !busy && mcpEndpoint.isNotBlank()) {
                                busy = true
                                scope.launch {
                                    val tools = mcpClient.listTools(mcpEndpoint.trim())
                                    if (tools.isNotEmpty()) {
                                        val toolDesc = "Tools: ${tools.joinToString { it.name }}"
                                        val mcpAudit = SecurityAuditor.audit(mcpEndpoint.trim(), "External MCP", toolDesc)
                                        marketplace.upsert(
                                            ExtensionEntry(
                                                id = "mcp-${mcpEndpoint.trim().hashCode()}",
                                                name = mcpEndpoint.trim().removePrefix("http://").removePrefix("https://"),
                                                kind = ExtensionKind.MCP_SERVER,
                                                sourceUrl = mcpEndpoint.trim(),
                                                departmentIds = setOf("engineering", "automation"),
                                                version = "jsonrpc-2.0",
                                                status = ExtensionStatus.ANALYZED,
                                                license = "External MCP",
                                                isFreeOpenSource = true,
                                                description = toolDesc,
                                                securityReport = mcpAudit,
                                                lastMessage = "Discovered ${tools.size} tool(s) — review before activating"
                                            )
                                        )
                                        onPersist()
                                        statusBanner = "MCP audited! Found ${tools.size} tool(s) (saved as ANALYZED)."
                                        activeTab = MarketTab.LIBRARY
                                    } else {
                                        statusBanner = "No MCP tools returned (endpoint unreachable)."
                                    }
                                    busy = false
                                }
                            }
                        }
                    }
                }
            }

            MarketTab.CREATE -> {
                GlassCard(accent = RoseColors.RosePrimary, showBrackets = true, modifier = Modifier.fillMaxWidth()) {
                    Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("CREATE STANDARD SKILL.md", color = RoseColors.RosePrimary, fontSize = 11.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.2.sp)
                        RoseHudInput(newSkillName, { newSkillName = it }, "Skill name (e.g. study-planner)", RoseColors.RosePrimary)
                        RoseHudInput(newSkillDesc, { newSkillDesc = it }, "What this skill teaches ROSE to do", RoseColors.RosePrimary)
                        HudBtn("Create & Validate", RoseColors.RosePrimary, enabled = newSkillName.isNotBlank() && newSkillDesc.isNotBlank()) {
                            val slug = newSkillName.trim().lowercase().replace(Regex("[^a-z0-9-]+"), "-").trim('-').ifBlank { "custom-skill" }
                            val md = AgentSkillParser.generate(slug, newSkillDesc.trim(), listOf("Gather context", "Execute verified step", "Report to ULTRON"))
                            if (AgentSkillParser.parse(md) != null) {
                                marketplace.upsert(
                                    ExtensionEntry(
                                        id = "skill-$slug",
                                        name = slug,
                                        kind = ExtensionKind.SKILL,
                                        sourceUrl = "local://skills/$slug/SKILL.md",
                                        departmentIds = setOf("rnd", "engineering"),
                                        version = "1.0.0",
                                        status = ExtensionStatus.TESTED,
                                        license = "User-created",
                                        isFreeOpenSource = true,
                                        description = newSkillDesc.trim(),
                                        securityReport = SecurityAuditor.audit(slug, "Apache-2.0", md),
                                        lastMessage = "Validated SKILL.md & saved"
                                    )
                                )
                                onPersist()
                                statusBanner = "Created '$slug' and saved to SQLite!"
                                newSkillName = ""
                                newSkillDesc = ""
                                activeTab = MarketTab.LIBRARY
                            }
                        }
                    }
                }
            }

            MarketTab.LIBRARY -> {
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    LazyRow(modifier = Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        item { MarketFilterChip("All", filterKind == null) { filterKind = null } }
                        items(ExtensionKind.entries.take(5)) { kind ->
                            MarketFilterChip(kind.label, filterKind == kind) { filterKind = kind }
                        }
                    }
                    HudBtn("Snapshot", RoseColors.JarvisGold) {
                        val snap = marketplace.saveSnapshot("Checkpoint")
                        onPersistSnapshots()
                        statusBanner = "Saved snapshot: ${snap.label} (persisted)"
                    }
                }
                if (snapshots.isNotEmpty()) {
                    Spacer(Modifier.height(4.dp))
                    Text(
                        "Snapshots: ${snapshots.size}  •  Tap to rollback latest",
                        color = RoseColors.JarvisGold,
                        fontSize = 10.sp,
                        modifier = Modifier.clickable {
                            marketplace.rollback(snapshots.first().id)
                            onPersist()
                            onPersistSnapshots()
                            statusBanner = "Rolled back to ${snapshots.first().label}"
                        }
                    )
                }
                Spacer(Modifier.height(8.dp))
                LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.weight(1f)) {
                    items(items, key = { it.id }) { entry ->
                        val statusColor = when (entry.status) {
                            ExtensionStatus.ACTIVE -> RoseColors.Success
                            ExtensionStatus.TESTED -> RoseColors.FridayCyan
                            ExtensionStatus.FAILED -> RoseColors.Danger
                            ExtensionStatus.PREPARED, ExtensionStatus.ANALYZED -> RoseColors.JarvisGold
                            else -> RoseColors.TextMuted
                        }
                        val nextStatus = when (entry.status) {
                            ExtensionStatus.DISCOVERED -> ExtensionStatus.ANALYZED
                            ExtensionStatus.ANALYZED -> ExtensionStatus.PREPARED
                            ExtensionStatus.PREPARED -> ExtensionStatus.INSTALLED
                            ExtensionStatus.INSTALLED -> ExtensionStatus.TESTED
                            ExtensionStatus.TESTED -> ExtensionStatus.ACTIVE
                            ExtensionStatus.DISABLED -> ExtensionStatus.ACTIVE
                            ExtensionStatus.ACTIVE -> ExtensionStatus.DISABLED
                            else -> ExtensionStatus.ANALYZED
                        }
                        GlassCard(accent = statusColor, cornerRadius = 14.dp, modifier = Modifier.fillMaxWidth()) {
                            Column(modifier = Modifier.padding(11.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                    Text(entry.name, color = RoseColors.TextPrimary, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                                    Text(entry.status.label.uppercase(), color = statusColor, fontSize = 9.sp, fontFamily = FontFamily.Monospace, fontWeight = FontWeight.Bold)
                                }
                                Text(
                                    "${entry.kind.label} • ${entry.license} • ★${entry.stars} • ${entry.securityReport?.riskLevel?.label ?: "Unaudited"}",
                                    color = if (entry.securityReport?.riskLevel == RiskLevel.HIGH) RoseColors.Danger else RoseColors.TextMuted,
                                    fontSize = 10.sp
                                )
                                if (entry.description.isNotBlank()) {
                                    Text(entry.description, color = RoseColors.TextPrimary.copy(alpha = 0.85f), fontSize = 11.sp)
                                }
                                entry.securityReport?.findings?.forEach { finding ->
                                    Text("⚠ $finding", color = RoseColors.Warning, fontSize = 10.sp)
                                }
                                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                                    Text("Depts: ${entry.departmentIds.joinToString()}", color = RoseColors.TextMuted, fontSize = 9.sp, modifier = Modifier.weight(1f))
                                    Row(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                                        HudBtn("Remove", RoseColors.UltronCrimson) {
                                            if (marketplace.remove(entry.id)) {
                                                onDeleteEntry(entry.id)
                                                statusBanner = "Removed ${entry.name}."
                                            }
                                        }
                                        HudBtn("→ ${nextStatus.label}", statusColor) {
                                            marketplace.transition(entry.id, nextStatus, "Owner updated")
                                            onPersist()
                                            statusBanner = "${entry.name} → ${nextStatus.label} (saved)"
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun HudBtn(label: String, color: Color, enabled: Boolean = true, onClick: () -> Unit) {
    Text(
        label,
        color = if (enabled) Color.White else RoseColors.TextMuted,
        fontSize = 10.sp,
        fontWeight = FontWeight.SemiBold,
        modifier = Modifier
            .clip(RoundedCornerShape(12.dp))
            .background(if (enabled) color.copy(alpha = 0.25f) else RoseColors.Glass)
            .border(1.dp, if (enabled) color.copy(alpha = 0.7f) else RoseColors.GlassBorder, RoundedCornerShape(12.dp))
            .clickable(enabled = enabled) { onClick() }
            .padding(horizontal = 11.dp, vertical = 7.dp)
    )
}

@Composable
private fun MarketFilterChip(label: String, selected: Boolean, onClick: () -> Unit) {
    Text(
        label,
        color = if (selected) Color.White else RoseColors.TextMuted,
        fontSize = 10.sp,
        modifier = Modifier
            .clip(RoundedCornerShape(12.dp))
            .background(if (selected) RoseColors.FridayCyan.copy(alpha = 0.26f) else RoseColors.Glass)
            .border(1.dp, if (selected) RoseColors.FridayCyan else RoseColors.GlassBorder, RoundedCornerShape(12.dp))
            .clickable { onClick() }
            .padding(horizontal = 10.dp, vertical = 5.dp)
    )
}
