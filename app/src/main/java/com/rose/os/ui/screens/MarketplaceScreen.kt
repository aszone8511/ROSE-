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
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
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
import com.rose.os.ui.theme.RoseColors
import kotlinx.coroutines.launch

@Composable
fun MarketplaceScreen(
    marketplace: CapabilityMarketplaceStore,
    githubClient: GitHubRepoClient,
    mcpClient: McpJsonRpcClient
) {
    val scope = rememberCoroutineScope()
    var refreshTick by remember { mutableIntStateOf(0) }
    var filterKind by remember { mutableStateOf<ExtensionKind?>(null) }
    var githubQuery by remember { mutableStateOf("") }
    var mcpEndpoint by remember { mutableStateOf("") }
    var newSkillName by remember { mutableStateOf("") }
    var newSkillDesc by remember { mutableStateOf("") }
    var statusBanner by remember { mutableStateOf("Free & open-source priority active. External tools are audited before activation.") }
    var busy by remember { mutableStateOf(false) }

    val items = remember(refreshTick, filterKind) {
        marketplace.listAll().filter { filterKind == null || it.kind == filterKind }
    }
    val snapshots = remember(refreshTick) { marketplace.snapshots() }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 14.dp, vertical = 10.dp)
            .padding(bottom = 78.dp)
    ) {
        Text("CAPABILITY MARKETPLACE", color = RoseColors.FridayCyan, fontSize = 18.sp, fontWeight = FontWeight.Bold, letterSpacing = 2.sp)
        Text(statusBanner, color = RoseColors.TextMuted, fontSize = 11.sp)

        Spacer(Modifier.height(8.dp))

        // Live GitHub discovery search
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
            OutlinedTextField(
                value = githubQuery,
                onValueChange = { githubQuery = it },
                placeholder = { Text("Search GitHub repos (free/open-source)", fontSize = 12.sp) },
                singleLine = true,
                modifier = Modifier.weight(1f)
            )
            Button(
                enabled = !busy && githubQuery.isNotBlank(),
                onClick = {
                    busy = true
                    statusBanner = "Searching GitHub for '$githubQuery'..."
                    scope.launch {
                        val found = githubClient.searchRepositories(githubQuery.trim(), limit = 4)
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
                        statusBanner = if (found.isEmpty()) "No GitHub results (check network or rate limit)." else "Discovered ${found.size} repo(s). Audit before preparing."
                        refreshTick++
                        busy = false
                    }
                }
            ) {
                Text("Find", fontSize = 12.sp)
            }
        }

        Spacer(Modifier.height(6.dp))

        // Quick MCP inspect + Skill creator row
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
            OutlinedTextField(
                value = mcpEndpoint,
                onValueChange = { mcpEndpoint = it },
                placeholder = { Text("MCP server URL (http://...)", fontSize = 11.sp) },
                singleLine = true,
                modifier = Modifier.weight(1f)
            )
            OutlinedButton(
                enabled = !busy && mcpEndpoint.isNotBlank(),
                onClick = {
                    busy = true
                    scope.launch {
                        val tools = mcpClient.listTools(mcpEndpoint.trim())
                        if (tools.isNotEmpty()) {
                            val id = "mcp-${mcpEndpoint.hashCode()}"
                            marketplace.upsert(
                                ExtensionEntry(
                                    id = id,
                                    name = mcpEndpoint.trim().removePrefix("http://").removePrefix("https://"),
                                    kind = ExtensionKind.MCP_SERVER,
                                    sourceUrl = mcpEndpoint.trim(),
                                    departmentIds = setOf("engineering", "automation"),
                                    version = "jsonrpc-2.0",
                                    status = ExtensionStatus.TESTED,
                                    license = "External MCP",
                                    isFreeOpenSource = true,
                                    description = "Tools found: ${tools.joinToString { it.name }}",
                                    lastMessage = "Verified tools/list returned ${tools.size} tool(s)"
                                )
                            )
                            statusBanner = "MCP verified! Discovered ${tools.size} tool(s)."
                        } else {
                            statusBanner = "No MCP tools returned (endpoint unreachable or invalid)."
                        }
                        refreshTick++
                        busy = false
                    }
                }
            ) {
                Text("Test MCP", fontSize = 11.sp)
            }
        }

        Spacer(Modifier.height(6.dp))

        // Autonomous Skill Creator
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
            OutlinedTextField(
                value = newSkillName,
                onValueChange = { newSkillName = it },
                placeholder = { Text("New skill-name", fontSize = 11.sp) },
                singleLine = true,
                modifier = Modifier.weight(0.45f)
            )
            OutlinedTextField(
                value = newSkillDesc,
                onValueChange = { newSkillDesc = it },
                placeholder = { Text("What it teaches ROSE", fontSize = 11.sp) },
                singleLine = true,
                modifier = Modifier.weight(0.55f)
            )
            OutlinedButton(
                enabled = newSkillName.isNotBlank() && newSkillDesc.isNotBlank(),
                onClick = {
                    val slug = newSkillName.trim().lowercase().replace(" ", "-")
                    val md = AgentSkillParser.generate(slug, newSkillDesc.trim(), listOf("Understand context", "Run verified action", "Report outcome to ULTRON"))
                    val valid = AgentSkillParser.parse(md) != null
                    if (valid) {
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
                                lastMessage = "Generated & validated SKILL.md"
                            )
                        )
                        statusBanner = "Created and validated SKILL.md '$slug'."
                        newSkillName = ""
                        newSkillDesc = ""
                        refreshTick++
                    }
                }
            ) {
                Text("Skill+", fontSize = 11.sp)
            }
        }

        Spacer(Modifier.height(8.dp))

        // Kind filters & snapshot rollback button
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            LazyRow(modifier = Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                item {
                    FilterChipText("All", filterKind == null) { filterKind = null }
                }
                items(ExtensionKind.entries.take(5)) { kind ->
                    FilterChipText(kind.label, filterKind == kind) { filterKind = kind }
                }
            }
            OutlinedButton(
                onClick = {
                    val snap = marketplace.saveSnapshot("Manual checkpoint")
                    statusBanner = "Saved rollback snapshot: ${snap.label}"
                    refreshTick++
                }
            ) {
                Text("Snapshot", fontSize = 10.sp)
            }
        }

        if (snapshots.isNotEmpty()) {
            Spacer(Modifier.height(4.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("Snapshots: ${snapshots.size}", color = RoseColors.TextMuted, fontSize = 10.sp)
                Text(
                    "Rollback latest",
                    color = RoseColors.JarvisGold,
                    fontSize = 10.sp,
                    modifier = Modifier.clickable {
                        marketplace.rollback(snapshots.first().id)
                        statusBanner = "Rolled back to ${snapshots.first().label}"
                        refreshTick++
                    }
                )
            }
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
                val risk = entry.securityReport?.riskLevel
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
                GlassCard(accent = statusColor, modifier = Modifier.fillMaxWidth()) {
                    Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            Text(entry.name, color = RoseColors.TextPrimary, fontSize = 13.sp, fontWeight = FontWeight.Bold)
                            Text(entry.status.label.uppercase(), color = statusColor, fontSize = 10.sp, fontWeight = FontWeight.Bold)
                        }
                        Text(
                            "${entry.kind.label} • License: ${entry.license} • ★${entry.stars} • ${risk?.label ?: "Unaudited"}",
                            color = if (risk == RiskLevel.HIGH) RoseColors.Danger else RoseColors.TextMuted,
                            fontSize = 10.sp
                        )
                        if (entry.description.isNotBlank()) {
                            Text(entry.description, color = RoseColors.TextPrimary.copy(alpha = 0.85f), fontSize = 11.sp)
                        }
                        entry.securityReport?.findings?.forEach { finding ->
                            Text("⚠ $finding", color = RoseColors.Warning, fontSize = 10.sp)
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text("Depts: ${entry.departmentIds.joinToString()}", color = RoseColors.TextMuted, fontSize = 10.sp)
                            Button(
                                onClick = {
                                    val ok = marketplace.transition(entry.id, nextStatus, "Owner tapped ${nextStatus.label}")
                                    statusBanner = if (ok) "${entry.name} -> ${nextStatus.label}" else "Lifecycle transition blocked."
                                    refreshTick++
                                },
                                colors = ButtonDefaults.buttonColors(containerColor = statusColor.copy(alpha = 0.25f))
                            ) {
                                Text("Move -> ${nextStatus.label}", fontSize = 10.sp, color = Color.White)
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun FilterChipText(label: String, selected: Boolean, onClick: () -> Unit) {
    Text(
        label,
        color = if (selected) Color.White else RoseColors.TextMuted,
        fontSize = 10.sp,
        modifier = Modifier
            .clip(RoundedCornerShape(14.dp))
            .background(if (selected) RoseColors.FridayCyan.copy(alpha = 0.28f) else RoseColors.Glass)
            .border(1.dp, if (selected) RoseColors.FridayCyan else RoseColors.GlassBorder, RoundedCornerShape(14.dp))
            .clickable { onClick() }
            .padding(horizontal = 10.dp, vertical = 6.dp)
    )
}
