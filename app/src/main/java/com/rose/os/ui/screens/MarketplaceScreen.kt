package com.rose.os.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.BookmarkAdd
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Extension
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Security
import androidx.compose.material.icons.rounded.TravelExplore
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import com.rose.os.core.extensions.AgentSkillParser
import com.rose.os.core.extensions.CapabilityMarketplaceStore
import com.rose.os.core.extensions.ExtensionEntry
import com.rose.os.core.extensions.ExtensionKind
import com.rose.os.core.extensions.ExtensionStatus
import com.rose.os.core.extensions.GitHubRepoClient
import com.rose.os.core.extensions.McpJsonRpcClient
import com.rose.os.core.extensions.RiskLevel
import com.rose.os.core.extensions.SecurityAuditor
import com.rose.os.core.ui.RoseFormatters
import com.rose.os.ui.components.GlassCard
import com.rose.os.ui.components.LuminousBadge
import com.rose.os.ui.components.RoseActionButton
import com.rose.os.ui.components.RoseButtonVariant
import com.rose.os.ui.components.RoseChip
import com.rose.os.ui.components.RoseCollapsibleCard
import com.rose.os.ui.components.RoseEmptyState
import com.rose.os.ui.components.RoseHudInput
import com.rose.os.ui.components.RoseKpiTile
import com.rose.os.ui.components.RoseSegmentedBar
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
    onDeleteEntry: (String) -> Unit = {},
    onRequestBiometric: (String, (Boolean, String) -> Unit) -> Unit = { _, cb -> cb(true, "Owner verified.") }
) {
    val scope = rememberCoroutineScope()
    var activeTab by remember { mutableStateOf(MarketTab.LIBRARY) }
    var filterKind by remember { mutableStateOf<ExtensionKind?>(null) }
    var libraryQuery by remember { mutableStateOf("") }
    var expandedId by remember { mutableStateOf<String?>(null) }
    var showSnapshotsDialog by remember { mutableStateOf(false) }

    var githubQuery by remember { mutableStateOf("") }
    var mcpEndpoint by remember { mutableStateOf("") }
    var newSkillName by remember { mutableStateOf("") }
    var newSkillDesc by remember { mutableStateOf("") }
    var statusBanner by remember { mutableStateOf("Changes & snapshots persist in SQLite. External tools require audit before activation.") }
    var busy by remember { mutableStateOf(false) }

    val allEntries by marketplace.entriesFlow.collectAsState()
    val snapshots by marketplace.snapshotsFlow.collectAsState()

    val activeCount = allEntries.count { it.status == ExtensionStatus.ACTIVE }
    val highRiskCount = allEntries.count { it.securityReport?.riskLevel == RiskLevel.HIGH }
    val freeOssCount = allEntries.count { it.isFreeOpenSource }

    val items = remember(allEntries, filterKind, libraryQuery) {
        allEntries.filter { entry ->
            val kindOk = filterKind == null || entry.kind == filterKind
            val q = libraryQuery.trim()
            val queryOk = q.isBlank() ||
                entry.name.contains(q, ignoreCase = true) ||
                entry.description.contains(q, ignoreCase = true) ||
                entry.departmentIds.any { it.contains(q, ignoreCase = true) }
            kindOk && queryOk
        }
    }

    Column(modifier = Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        RoseSegmentedBar(
            items = MarketTab.entries,
            selectedItem = activeTab,
            labelFor = { it.label },
            accentFor = {
                when (it) {
                    MarketTab.LIBRARY -> RoseColors.FridayCyan
                    MarketTab.DISCOVER -> RoseColors.JarvisGold
                    MarketTab.CREATE -> RoseColors.RosePrimary
                }
            },
            onSelect = { activeTab = it }
        )

        Text(statusBanner, color = RoseColors.TextSecondary, style = MaterialTheme.typography.bodySmall)

        when (activeTab) {
            MarketTab.DISCOVER -> {
                GlassCard(accent = RoseColors.FridayCyan, showBrackets = true, modifier = Modifier.fillMaxWidth()) {
                    Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text("GITHUB & MCP DISCOVERY", color = RoseColors.FridayCyan, style = MaterialTheme.typography.labelMedium)
                        Text(
                            "Every discovered repository and MCP server is audited with SecurityAuditor before entering your Library.",
                            color = RoseColors.TextMuted,
                            style = MaterialTheme.typography.bodySmall
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(7.dp), verticalAlignment = Alignment.CenterVertically) {
                            RoseHudInput(
                                value = githubQuery,
                                onValueChange = { githubQuery = it },
                                placeholder = "Search GitHub repos (e.g. android agent)",
                                accent = RoseColors.FridayCyan,
                                leadingIcon = Icons.Rounded.TravelExplore,
                                showClear = true,
                                modifier = Modifier.weight(1f)
                            )
                            RoseActionButton(
                                label = if (busy) "..." else "Find",
                                accent = RoseColors.FridayCyan,
                                enabled = !busy && githubQuery.isNotBlank(),
                                onClick = {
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
                            )
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(7.dp), verticalAlignment = Alignment.CenterVertically) {
                            RoseHudInput(
                                value = mcpEndpoint,
                                onValueChange = { mcpEndpoint = it },
                                placeholder = "MCP server URL (https://...)",
                                accent = RoseColors.JarvisGold,
                                showClear = true,
                                modifier = Modifier.weight(1f)
                            )
                            RoseActionButton(
                                label = if (busy) "..." else "Audit MCP",
                                accent = RoseColors.JarvisGold,
                                icon = Icons.Rounded.Security,
                                enabled = !busy && mcpEndpoint.isNotBlank(),
                                onClick = {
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
                            )
                        }
                    }
                }
            }

            MarketTab.CREATE -> {
                GlassCard(accent = RoseColors.RosePrimary, showBrackets = true, modifier = Modifier.fillMaxWidth()) {
                    Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(9.dp)) {
                        Text("CREATE STANDARD SKILL.md", color = RoseColors.RosePrimary, style = MaterialTheme.typography.labelMedium)
                        Text(
                            "Reusable skills follow the open SKILL.md frontmatter standard and are immediately validated before saving.",
                            color = RoseColors.TextMuted,
                            style = MaterialTheme.typography.bodySmall
                        )
                        RoseHudInput(newSkillName, { newSkillName = it }, "Skill name (e.g. study-planner)", RoseColors.RosePrimary, showClear = true)
                        RoseHudInput(newSkillDesc, { newSkillDesc = it }, "What this skill teaches ROSE to do", RoseColors.RosePrimary, singleLine = false)
                        RoseActionButton(
                            label = "Create & Validate Skill",
                            accent = RoseColors.RosePrimary,
                            icon = Icons.Rounded.Add,
                            variant = RoseButtonVariant.PRIMARY,
                            enabled = newSkillName.isNotBlank() && newSkillDesc.isNotBlank(),
                            onClick = {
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
                        )
                    }
                }
            }

            MarketTab.LIBRARY -> {
                // Summary KPI bar
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    RoseKpiTile("${allEntries.size}", "Total", RoseColors.FridayCyan, Modifier.weight(1f))
                    RoseKpiTile("$activeCount", "Active", RoseColors.Success, Modifier.weight(1f))
                    RoseKpiTile("$freeOssCount", "Free OSS", RoseColors.JarvisGold, Modifier.weight(1f))
                    RoseKpiTile("$highRiskCount", "High Risk", if (highRiskCount > 0) RoseColors.UltronCrimson else RoseColors.TextDim, Modifier.weight(1f))
                }

                // Search & Snapshot actions
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                    RoseHudInput(
                        value = libraryQuery,
                        onValueChange = { libraryQuery = it },
                        placeholder = "Search library, dept, or tool...",
                        accent = RoseColors.FridayCyan,
                        leadingIcon = Icons.Rounded.Search,
                        showClear = true,
                        modifier = Modifier.weight(1f)
                    )
                    RoseActionButton(
                        label = "Snap",
                        accent = RoseColors.JarvisGold,
                        icon = Icons.Rounded.BookmarkAdd,
                        compact = true,
                        onClick = {
                            val snap = marketplace.saveSnapshot("Checkpoint ${snapshots.size + 1}")
                            onPersistSnapshots()
                            statusBanner = "Saved snapshot: ${snap.label}"
                        }
                    )
                    if (snapshots.isNotEmpty()) {
                        RoseActionButton(
                            label = "${snapshots.size}",
                            accent = RoseColors.JarvisGold,
                            icon = Icons.Rounded.History,
                            variant = RoseButtonVariant.OUTLINE,
                            compact = true,
                            onClick = { showSnapshotsDialog = true }
                        )
                    }
                }

                // ALL ExtensionKinds (fixes previous .take(5) truncation)
                LazyRow(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                    item { RoseChip("All", filterKind == null, RoseColors.FridayCyan) { filterKind = null } }
                    items(ExtensionKind.entries) { kind ->
                        RoseChip(kind.label, filterKind == kind, RoseColors.FridayCyan) {
                            filterKind = if (filterKind == kind) null else kind
                        }
                    }
                }

                if (items.isEmpty()) {
                    GlassCard(accent = RoseColors.GlassBorder, modifier = Modifier.fillMaxWidth()) {
                        RoseEmptyState(
                            icon = Icons.Rounded.Extension,
                            title = "No matching extensions",
                            subtitle = "Clear your filter/search or discover free GitHub repos and MCP servers in the Discover tab.",
                            accent = RoseColors.FridayCyan,
                            actionLabel = "Reset Filters",
                            onAction = {
                                filterKind = null
                                libraryQuery = ""
                            }
                        )
                    }
                } else {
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
                            val isExpanded = expandedId == entry.id

                            RoseCollapsibleCard(
                                title = entry.name,
                                subtitle = "${entry.kind.label} · ${entry.license} · ★${entry.stars}",
                                accent = statusColor,
                                expanded = isExpanded,
                                onToggle = { expandedId = if (isExpanded) null else entry.id },
                                cornerRadius = 15.dp,
                                trailingBadge = {
                                    LuminousBadge(entry.status.label.uppercase(), statusColor, pulsing = entry.status == ExtensionStatus.ACTIVE)
                                }
                            ) {
                                if (entry.description.isNotBlank()) {
                                    Text(entry.description, color = RoseColors.TextPrimary, style = MaterialTheme.typography.bodySmall)
                                }
                                val risk = entry.securityReport?.riskLevel
                                if (risk != null) {
                                    Text(
                                        "Audit: ${risk.label}" + if (entry.securityReport.hasPaidDependencyHint) " · Possible paid dependency" else "",
                                        color = when (risk) {
                                            RiskLevel.HIGH -> RoseColors.Danger
                                            RiskLevel.MEDIUM -> RoseColors.Warning
                                            RiskLevel.LOW -> RoseColors.Success
                                        },
                                        style = MaterialTheme.typography.labelSmall
                                    )
                                }
                                entry.securityReport?.findings?.forEach { finding ->
                                    Text("⚠ $finding", color = RoseColors.Warning, style = MaterialTheme.typography.bodySmall)
                                }
                                Text(
                                    "Depts: ${entry.departmentIds.joinToString()} · v${entry.version}",
                                    color = RoseColors.TextMuted,
                                    style = MaterialTheme.typography.labelSmall
                                )
                                if (entry.lastMessage.isNotBlank()) {
                                    Text(entry.lastMessage, color = RoseColors.TextDim, fontSize = 10.sp, fontFamily = FontFamily.Monospace)
                                }
                                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.End)) {
                                    RoseActionButton(
                                        label = "Remove",
                                        accent = RoseColors.UltronCrimson,
                                        icon = Icons.Rounded.DeleteOutline,
                                        variant = RoseButtonVariant.DANGER,
                                        compact = true,
                                        onClick = {
                                            if (marketplace.remove(entry.id)) {
                                                onDeleteEntry(entry.id)
                                                statusBanner = "Removed ${entry.name}."
                                            }
                                        }
                                    )
                                    RoseActionButton(
                                        label = "→ ${nextStatus.label}",
                                        accent = statusColor,
                                        variant = RoseButtonVariant.TONAL,
                                        compact = true,
                                        onClick = {
                                            val needsBio = nextStatus == ExtensionStatus.ACTIVE &&
                                                entry.securityReport?.riskLevel == RiskLevel.HIGH
                                            if (needsBio) {
                                                onRequestBiometric("Activate high-risk extension: ${entry.name}") { ok, msg ->
                                                    if (ok) {
                                                        marketplace.transition(entry.id, nextStatus, "Owner approved via biometric")
                                                        onPersist()
                                                        statusBanner = "${entry.name} → ${nextStatus.label} (biometric verified)"
                                                    } else {
                                                        statusBanner = "Activation cancelled: $msg"
                                                    }
                                                }
                                            } else {
                                                marketplace.transition(entry.id, nextStatus, "Owner updated")
                                                onPersist()
                                                statusBanner = "${entry.name} → ${nextStatus.label} (saved)"
                                            }
                                        }
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    if (showSnapshotsDialog) {
        Dialog(onDismissRequest = { showSnapshotsDialog = false }) {
            GlassCard(accent = RoseColors.JarvisGold, showBrackets = true, modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("MARKETPLACE SNAPSHOTS (${snapshots.size})", color = RoseColors.JarvisGold, style = MaterialTheme.typography.labelMedium)
                    Text("Choose a saved checkpoint to restore.", color = RoseColors.TextMuted, style = MaterialTheme.typography.bodySmall)
                    LazyColumn(modifier = Modifier.fillMaxWidth().height(220.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        items(snapshots, key = { it.id }) { snap ->
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(snap.label, color = RoseColors.TextPrimary, style = MaterialTheme.typography.labelLarge)
                                    Text(
                                        "${snap.entries.size} entries · ${RoseFormatters.formatRelativeTime(snap.timestampMs)}",
                                        color = RoseColors.TextMuted,
                                        style = MaterialTheme.typography.labelSmall
                                    )
                                }
                                RoseActionButton("Restore", RoseColors.JarvisGold, compact = true, onClick = {
                                    marketplace.rollback(snap.id)
                                    onPersist()
                                    onPersistSnapshots()
                                    statusBanner = "Rolled back to ${snap.label}"
                                    showSnapshotsDialog = false
                                })
                            }
                        }
                    }
                    RoseActionButton("Close", RoseColors.TextMuted, variant = RoseButtonVariant.GHOST, compact = true, onClick = {
                        showSnapshotsDialog = false
                    })
                }
            }
        }
    }
}
