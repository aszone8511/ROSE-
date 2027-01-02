package com.rose.os.ui.screens.evolution

import android.content.Intent
import android.net.Uri
import android.os.BatteryManager
import android.content.IntentFilter
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.CloudDownload
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Science
import androidx.compose.material.icons.rounded.Security
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.rose.os.BuildConfig
import com.rose.os.RoseApplication
import com.rose.os.core.evolution.DryRunSandboxEvalSuite
import com.rose.os.core.evolution.ProposalStatus
import com.rose.os.core.evolution.VariantStatus
import com.rose.os.core.memory.BrierCalibrationCalculator
import com.rose.os.core.update.ReleaseUpdateInfo
import com.rose.os.core.update.UpdateCheckResult
import com.rose.os.platform.update.ApkDownloader
import com.rose.os.platform.update.ApkIntegrityVerifier
import com.rose.os.ui.components.GlassCard
import com.rose.os.ui.components.LuminousBadge
import com.rose.os.ui.components.RoseActionButton
import com.rose.os.ui.components.RoseButtonVariant
import com.rose.os.ui.components.RoseEmptyState
import com.rose.os.ui.components.RoseHudInput
import com.rose.os.ui.components.RoseKpiTile
import com.rose.os.ui.components.RoseSegmentedBar
import com.rose.os.ui.theme.RoseColors
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

private enum class EvolutionTab(val label: String) {
    SCORE("Score"),
    SKILLS("Skills"),
    GEPA("GEPA"),
    PRS("PRs")
}

/**
 * Consolidated ROSE v10 GENESIS Evolution Lab (Obsidian Nebula full-screen view).
 * Opened from quick-access cards in Office -> Pulse and Studio -> AI Brain so existing
 * 4-slot segmented bars never overflow on narrow phones.
 */
@Composable
fun EvolutionLabScreen(
    app: RoseApplication,
    isGuestLocked: Boolean,
    onClose: () -> Unit,
    onRequestBiometric: (String, (Boolean, String) -> Unit) -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var activeTab by remember { mutableStateOf(EvolutionTab.SCORE) }
    var refreshTick by remember { mutableIntStateOf(0) }
    var statusNote by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }

    var updateInfo by remember { mutableStateOf<ReleaseUpdateInfo?>(null) }
    var updateBadge by remember { mutableStateOf("v${BuildConfig.VERSION_NAME}") }
    var patInput by remember { mutableStateOf("") }
    var repoSlug by remember { mutableStateOf(app.vault.getString("github_evolution_repo", "aszone8511/ROSE-")) }
    var autoPromoteTier2 by remember { mutableStateOf(app.vault.getString("auto_promote_tier2", "true") != "false") }
    var dreamCapText by remember { mutableStateOf(app.vault.getString("dream_daily_http_cap", "12")) }

    val episodes = remember(refreshTick) { app.episodeRepo.listEpisodes(250, includeGuest = false) }
    val scorecard = remember(episodes) { BrierCalibrationCalculator.scorecard(episodes) }
    val skills = remember(refreshTick) { app.skillRepo.listSkills(enabledOnly = false, limit = 100) }
    val uiNodes = remember(refreshTick) { app.uiWorldGraph.listNodes(limit = 200) }
    val uiEdges = remember(refreshTick) { app.uiWorldGraph.listAllEdges(limit = 300) }
    val variants = remember(refreshTick) { app.evolutionRepo.listPromptVariants(limit = 100) }
    val evalRuns = remember(refreshTick) { app.evolutionRepo.listEvalRuns(limit = 60) }
    val insights = remember(refreshTick) { app.evolutionRepo.listDreamInsights(limit = 60) }
    val proposals = remember(refreshTick) { app.evolutionRepo.listProposals(limit = 60) }
    val patSaved = remember(refreshTick) { app.vault.getSecret("github_evolution_pat").isNotBlank() }
    val attemptsUsed = remember(refreshTick) { app.dreamBudgetStore.getAttemptsToday() }
    val capNum = remember(refreshTick, dreamCapText) { (dreamCapText.toIntOrNull() ?: 12).coerceIn(2, 40) }

    LaunchedEffect(Unit) {
        statusNote = if (isGuestLocked) "Guest Mode active — evolution & private stats are paused." else ""
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(RoseColors.Void)
            .statusBarsPadding()
            .navigationBarsPadding()
    ) {
        Column(
            modifier = Modifier.fillMaxSize().padding(horizontal = 14.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(
                        Icons.AutoMirrored.Rounded.ArrowBack,
                        contentDescription = "Back",
                        tint = RoseColors.FridayCyan,
                        modifier = Modifier.size(22.dp).clickable { onClose() }
                    )
                    Column {
                        Text(
                            "EVOLUTION LAB",
                            color = RoseColors.FridayCyan,
                            style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold, letterSpacing = 1.6.sp)
                        )
                        Text(
                            "GENESIS v${BuildConfig.VERSION_NAME} · Verified Self-Improvement",
                            color = RoseColors.TextMuted,
                            style = MaterialTheme.typography.labelSmall,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
                LuminousBadge(if (isGuestLocked) "LOCKED" else "ACTIVE", if (isGuestLocked) RoseColors.Warning else RoseColors.Success)
            }

            if (statusNote.isNotBlank()) {
                GlassCard(accent = RoseColors.FridayCyan, cornerRadius = 10.dp, modifier = Modifier.fillMaxWidth()) {
                    Text(
                        statusNote,
                        color = RoseColors.TextPrimary,
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp)
                    )
                }
            }

            RoseSegmentedBar(
                items = EvolutionTab.entries,
                selectedItem = activeTab,
                labelFor = { it.label },
                accentFor = {
                    when (it) {
                        EvolutionTab.SCORE -> RoseColors.FridayCyan
                        EvolutionTab.SKILLS -> RoseColors.Success
                        EvolutionTab.GEPA -> RoseColors.NeuralViolet
                        EvolutionTab.PRS -> RoseColors.JarvisGold
                    }
                },
                onSelect = { activeTab = it }
            )

            Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
                when (activeTab) {
                    EvolutionTab.SCORE -> LazyColumn(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        item(key = "kpis") {
                            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    RoseKpiTile("${(scorecard.sys1HitRate * 100).toInt()}%", "Sys-1 Hits", RoseColors.FridayCyan, Modifier.weight(1f))
                                    RoseKpiTile("${(scorecard.verifiedPassRate * 100).toInt()}%", "Pass Rate", RoseColors.Success, Modifier.weight(1f))
                                    RoseKpiTile(scorecard.brierScore?.let { "%.2f".format(it) } ?: "—", "Brier ↓", RoseColors.NeuralViolet, Modifier.weight(1f))
                                }
                                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    RoseKpiTile("${scorecard.totalEpisodes}", "Episodes", RoseColors.TextPrimary, Modifier.weight(1f))
                                    RoseKpiTile("${scorecard.estimatedTokensSaved}", "Tok Saved", RoseColors.JarvisGold, Modifier.weight(1f))
                                    RoseKpiTile("$attemptsUsed/$capNum", "Dream Cap", if (attemptsUsed >= capNum) RoseColors.Warning else RoseColors.Success, Modifier.weight(1f))
                                }
                            }
                        }

                        item(key = "actions") {
                            GlassCard(accent = RoseColors.NeuralViolet, modifier = Modifier.fillMaxWidth()) {
                                Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Text("SANDBOX & DREAM CYCLE", color = RoseColors.NeuralViolet, style = MaterialTheme.typography.labelMedium)
                                    Text(
                                        "Deterministic eval runs 24 local checks (0 API calls). Dream Cycle clusters failures, checks regressions, and evolves prompts within your daily HTTP cap.",
                                        color = RoseColors.TextSecondary,
                                        style = MaterialTheme.typography.bodySmall
                                    )
                                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                        RoseActionButton(
                                            label = "Run 0-Call Eval",
                                            accent = RoseColors.FridayCyan,
                                            icon = Icons.Rounded.Science,
                                            variant = RoseButtonVariant.OUTLINE,
                                            enabled = !busy,
                                            modifier = Modifier.weight(1f),
                                            onClick = {
                                                busy = true
                                                scope.launch(Dispatchers.IO) {
                                                    val run = DryRunSandboxEvalSuite.runDeterministicSuite("manual", "planner", 0)
                                                    app.evolutionRepo.upsertEvalRun(run)
                                                    withContext(Dispatchers.Main) {
                                                        statusNote = "Deterministic suite: ${(run.passRate * 100).toInt()}% passed (${run.detailsJson}) in ${run.avgLatencyMs.toInt()}ms · 0 tokens."
                                                        refreshTick++
                                                        busy = false
                                                    }
                                                }
                                            }
                                        )
                                        RoseActionButton(
                                            label = "Run Dream",
                                            accent = RoseColors.NeuralViolet,
                                            icon = Icons.Rounded.AutoAwesome,
                                            variant = RoseButtonVariant.PRIMARY,
                                            enabled = !busy && !isGuestLocked,
                                            modifier = Modifier.weight(1f),
                                            onClick = {
                                                busy = true
                                                statusNote = "Running budgeted Dream Cycle..."
                                                scope.launch(Dispatchers.IO) {
                                                    val bat = context.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
                                                    val lvl = bat?.getIntExtra(BatteryManager.EXTRA_LEVEL, -1) ?: -1
                                                    val scl = bat?.getIntExtra(BatteryManager.EXTRA_SCALE, 100) ?: 100
                                                    val pct = if (lvl >= 0 && scl > 0) (lvl * 100) / scl else 80
                                                    val summary = app.dreamCycleEngine.runOnce(
                                                        isGuestLocked = isGuestLocked,
                                                        batteryPercent = pct,
                                                        isCharging = true,
                                                        bypassPowerGate = true,
                                                        defaultModels = app.defaultModelByAccountMap()
                                                    )
                                                    withContext(Dispatchers.Main) {
                                                        statusNote = summary.gepaOutcome?.message
                                                            ?: summary.skipReason
                                                            ?: "Dream done: ${summary.insightsRecorded} insight(s), ${summary.httpAttemptsConsumed} HTTP call(s)."
                                                        refreshTick++
                                                        busy = false
                                                    }
                                                }
                                            }
                                        )
                                    }
                                    if (scorecard.topErrorClass != null) {
                                        Text(
                                            "Top recurring error: ${scorecard.topErrorClass.name}",
                                            color = RoseColors.Warning,
                                            style = MaterialTheme.typography.labelSmall
                                        )
                                    }
                                }
                            }
                        }

                        item(key = "ota-card") {
                            GlassCard(accent = RoseColors.Success, showBrackets = updateInfo != null, modifier = Modifier.fillMaxWidth()) {
                                Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Text("VERIFIED OTA SELF-UPDATE", color = RoseColors.Success, style = MaterialTheme.typography.labelMedium)
                                        LuminousBadge(updateBadge, if (updateInfo != null) RoseColors.JarvisGold else RoseColors.Success)
                                    }
                                    val info = updateInfo
                                    Text(
                                        if (info != null) "Update ready: ${info.tagName} (${info.apkSizeBytes / 1024 / 1024} MB). Verified via SHA-256 + signing certificate pin."
                                        else "Checks public GitHub Releases with zero PAT required. Verifies SHA-256 checksum and signing certificate before installing.",
                                        color = RoseColors.TextSecondary,
                                        style = MaterialTheme.typography.bodySmall
                                    )
                                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                        RoseActionButton(
                                            label = "Check Releases",
                                            accent = RoseColors.FridayCyan,
                                            icon = Icons.Rounded.Refresh,
                                            variant = RoseButtonVariant.OUTLINE,
                                            enabled = !busy,
                                            modifier = Modifier.weight(1f),
                                            onClick = {
                                                busy = true
                                                scope.launch(Dispatchers.IO) {
                                                    val etag = app.vault.getString("github_releases_etag", "").takeIf { it.isNotBlank() }
                                                    val res = app.releaseUpdateChecker.checkLatest(BuildConfig.VERSION_NAME, etag)
                                                    withContext(Dispatchers.Main) {
                                                        when (res) {
                                                            is UpdateCheckResult.UpdateAvailable -> {
                                                                updateInfo = res.info
                                                                updateBadge = "NEW ${res.info.tagName}"
                                                                res.info.etag?.let { app.vault.putString("github_releases_etag", it) }
                                                                statusNote = "New release ${res.info.tagName} available."
                                                            }
                                                            is UpdateCheckResult.UpToDate -> {
                                                                updateInfo = null
                                                                updateBadge = "UP TO DATE"
                                                                res.etag?.let { app.vault.putString("github_releases_etag", it) }
                                                                statusNote = "Already on latest release (${res.latestTag})."
                                                            }
                                                            is UpdateCheckResult.NotModified -> {
                                                                updateBadge = "UP TO DATE"
                                                                statusNote = "Release metadata unchanged (HTTP 304)."
                                                            }
                                                            is UpdateCheckResult.RateLimited -> {
                                                                updateBadge = "429 WAIT"
                                                                statusNote = "GitHub rate limit hit; retry in ${res.retryAfterSeconds}s."
                                                            }
                                                            is UpdateCheckResult.Failed -> {
                                                                updateBadge = "CHECK"
                                                                statusNote = "Update check failed: ${res.reason}"
                                                            }
                                                        }
                                                        busy = false
                                                    }
                                                }
                                            }
                                        )
                                        if (info != null) {
                                            RoseActionButton(
                                                label = "Download & Install",
                                                accent = RoseColors.Success,
                                                icon = Icons.Rounded.CloudDownload,
                                                variant = RoseButtonVariant.PRIMARY,
                                                enabled = !busy,
                                                modifier = Modifier.weight(1f),
                                                onClick = {
                                                    if (!app.otaInstaller.canInstallPackages()) {
                                                        context.startActivity(app.otaInstaller.openUnknownSourcesSettings())
                                                        statusNote = "Grant 'Install unknown apps' permission, then tap Download & Install again."
                                                        return@RoseActionButton
                                                    }
                                                    busy = true
                                                    statusNote = "Downloading ${info.tagName}..."
                                                    scope.launch(Dispatchers.IO) {
                                                        val dest = File(context.cacheDir, "rose-ota-${info.versionName}.apk")
                                                        var expectedSha = info.expectedSha256Hex
                                                        if (expectedSha.isNullOrBlank() && !info.sha256AssetUrl.isNullOrBlank()) {
                                                            val shaRes = app.transport.get(info.sha256AssetUrl)
                                                            if (shaRes.code in 200..299) {
                                                                expectedSha = ApkIntegrityVerifier.parseSha256Text(shaRes.body)
                                                            }
                                                        }
                                                        val dl = ApkDownloader.download(info.apkDownloadUrl, dest)
                                                        val msg = dl.fold(
                                                            onSuccess = { apk ->
                                                                val ver = ApkIntegrityVerifier.verifyApk(
                                                                    context = context,
                                                                    apkFile = apk,
                                                                    expectedSha256Hex = expectedSha,
                                                                    pinnedCertSha256 = BuildConfig.OTA_EXPECTED_CERT_SHA256
                                                                )
                                                                if (!ver.ok) {
                                                                    apk.delete()
                                                                    "Blocked OTA: ${ver.reason}"
                                                                } else {
                                                                    app.otaInstaller.installVerifiedApk(apk).getOrElse { "Install failed: ${it.message}" }
                                                                }
                                                            },
                                                            onFailure = { "Download failed: ${it.message}" }
                                                        )
                                                        withContext(Dispatchers.Main) {
                                                            statusNote = msg
                                                            busy = false
                                                        }
                                                    }
                                                }
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }

                    EvolutionTab.SKILLS -> LazyColumn(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        item(key = "graph-stats") {
                            GlassCard(accent = RoseColors.Success, modifier = Modifier.fillMaxWidth()) {
                                Row(
                                    modifier = Modifier.fillMaxWidth().padding(12.dp),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Column {
                                        Text("EAM UI WORLD GRAPH", color = RoseColors.Success, style = MaterialTheme.typography.labelMedium)
                                        Text(
                                            "${uiNodes.size} nodes · ${uiEdges.size} edges · ${uiEdges.count { it.isSensitive }} guarded sensitive",
                                            color = RoseColors.TextSecondary,
                                            style = MaterialTheme.typography.bodySmall
                                        )
                                    }
                                    LuminousBadge("${skills.size} SKILLS", RoseColors.FridayCyan)
                                }
                            }
                        }
                        if (skills.isEmpty()) {
                            item(key = "skills-empty") {
                                GlassCard(accent = RoseColors.GlassBorder, modifier = Modifier.fillMaxWidth()) {
                                    RoseEmptyState(
                                        icon = Icons.Rounded.PlayArrow,
                                        title = "No compiled skills yet",
                                        subtitle = "After ROSE completes a verified UI workflow twice (Owner mode only), it compiles into a zero-token skill here.",
                                        accent = RoseColors.Success
                                    )
                                }
                            }
                        } else {
                            items(skills, key = { it.skillId }) { sk ->
                                GlassCard(accent = if (sk.enabled) RoseColors.Success else RoseColors.TextDim, cornerRadius = 12.dp, modifier = Modifier.fillMaxWidth()) {
                                    Column(modifier = Modifier.padding(11.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            horizontalArrangement = Arrangement.SpaceBetween,
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            Column(modifier = Modifier.weight(1f)) {
                                                Text(sk.name, color = RoseColors.TextPrimary, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                                Text(sk.intentPattern, color = RoseColors.FridayCyan, fontSize = 11.sp, fontFamily = FontFamily.Monospace)
                                            }
                                            Switch(
                                                checked = sk.enabled,
                                                onCheckedChange = { on ->
                                                    app.skillRepo.upsertSkill(sk.copy(enabled = on))
                                                    refreshTick++
                                                }
                                            )
                                        }
                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            horizontalArrangement = Arrangement.SpaceBetween,
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            Text(
                                                "${sk.steps.size} steps · ${(sk.reliability * 100).toInt()}% reliable · ${sk.packageName.substringAfterLast('.')}",
                                                color = RoseColors.TextMuted,
                                                style = MaterialTheme.typography.labelSmall
                                            )
                                            Icon(
                                                Icons.Rounded.Delete,
                                                contentDescription = "Delete skill",
                                                tint = RoseColors.UltronCrimson,
                                                modifier = Modifier.size(18.dp).clickable {
                                                    app.skillRepo.deleteSkill(sk.skillId)
                                                    statusNote = "Deleted skill '${sk.name}'."
                                                    refreshTick++
                                                }
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }

                    EvolutionTab.GEPA -> LazyColumn(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        item(key = "gepa-settings") {
                            GlassCard(accent = RoseColors.NeuralViolet, modifier = Modifier.fillMaxWidth()) {
                                Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Column(modifier = Modifier.weight(1f)) {
                                            Text("Auto-promote Tier-2 winners", color = RoseColors.TextPrimary, style = MaterialTheme.typography.labelLarge)
                                            Text("Non-security prompts only; 1-tap Rollback always kept", color = RoseColors.TextMuted, style = MaterialTheme.typography.labelSmall)
                                        }
                                        Switch(
                                            checked = autoPromoteTier2,
                                            onCheckedChange = { on ->
                                                autoPromoteTier2 = on
                                                app.vault.putString("auto_promote_tier2", if (on) "true" else "false")
                                            }
                                        )
                                    }
                                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                                        RoseHudInput(
                                            value = dreamCapText,
                                            onValueChange = { dreamCapText = it.filter(Char::isDigit).take(2) },
                                            placeholder = "Daily HTTP cap (12)",
                                            accent = RoseColors.NeuralViolet,
                                            modifier = Modifier.weight(1f)
                                        )
                                        RoseActionButton(
                                            label = "Save Cap",
                                            accent = RoseColors.NeuralViolet,
                                            variant = RoseButtonVariant.OUTLINE,
                                            onClick = {
                                                val safe = (dreamCapText.toIntOrNull() ?: 12).coerceIn(2, 40)
                                                dreamCapText = safe.toString()
                                                app.vault.putString("dream_daily_http_cap", safe.toString())
                                                statusNote = "Dream daily HTTP cap set to $safe."
                                                refreshTick++
                                            }
                                        )
                                    }
                                }
                            }
                        }

                        if (variants.isEmpty()) {
                            item(key = "gepa-empty") {
                                GlassCard(accent = RoseColors.GlassBorder, modifier = Modifier.fillMaxWidth()) {
                                    RoseEmptyState(
                                        icon = Icons.Rounded.AutoAwesome,
                                        title = "No evolved prompt variants yet",
                                        subtitle = "GEPA-lite reflects on failure clusters during the charging Dream Cycle and logs Pareto candidates here.",
                                        accent = RoseColors.NeuralViolet
                                    )
                                }
                            }
                        } else {
                            items(variants, key = { it.variantId }) { v ->
                                val linkedRun = evalRuns.firstOrNull { it.runId == v.evalRunId }
                                val accent = when (v.status) {
                                    VariantStatus.PROMOTED -> RoseColors.Success
                                    VariantStatus.ROLLED_BACK -> RoseColors.Warning
                                    else -> RoseColors.NeuralViolet
                                }
                                GlassCard(accent = accent, cornerRadius = 12.dp, modifier = Modifier.fillMaxWidth()) {
                                    Column(modifier = Modifier.padding(11.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                                            Text("${v.agentId.uppercase()} · ${v.variantId.takeLast(6)}", color = accent, style = MaterialTheme.typography.labelLarge)
                                            LuminousBadge(v.status.name, accent)
                                        }
                                        Text(v.instructions, color = RoseColors.TextSecondary, style = MaterialTheme.typography.bodySmall, maxLines = 4, overflow = TextOverflow.Ellipsis)
                                        if (linkedRun != null) {
                                            Text(
                                                "Pass ${(linkedRun.passRate * 100).toInt()}% · ${linkedRun.promptChars} chars · ${linkedRun.judgeMode.name}",
                                                color = RoseColors.TextMuted,
                                                fontSize = 10.sp,
                                                fontFamily = FontFamily.Monospace
                                            )
                                        }
                                        if (v.status == VariantStatus.PROMOTED) {
                                            RoseActionButton(
                                                label = "Rollback to Snapshot",
                                                accent = RoseColors.Warning,
                                                icon = Icons.Rounded.History,
                                                variant = RoseButtonVariant.OUTLINE,
                                                onClick = {
                                                    val ok = app.gepaEvolver.rollbackVariant(v.variantId)
                                                    statusNote = if (ok) "Rolled back ${v.agentId} to pre-promotion snapshot." else "Snapshot unavailable."
                                                    refreshTick++
                                                }
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }

                    EvolutionTab.PRS -> LazyColumn(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        item(key = "pat-setup") {
                            GlassCard(accent = RoseColors.JarvisGold, modifier = Modifier.fillMaxWidth()) {
                                Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(7.dp)) {
                                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                                        Text("GITHUB TIER-3 PR SETUP (OPTIONAL)", color = RoseColors.JarvisGold, style = MaterialTheme.typography.labelMedium)
                                        LuminousBadge(if (patSaved) "PAT SAVED" else "ZERO-PAT OK", if (patSaved) RoseColors.Success else RoseColors.TextMuted)
                                    }
                                    Text(
                                        "Optional fine-grained PAT scoped ONLY to this repo with Contents: RW, Pull requests: RW, Actions: R. Never needed for OTA updates or Tiers 1–2.",
                                        color = RoseColors.TextSecondary,
                                        style = MaterialTheme.typography.bodySmall
                                    )
                                    RoseHudInput(repoSlug, { repoSlug = it }, "owner/repo", RoseColors.JarvisGold)
                                    RoseHudInput(patInput, { patInput = it }, "Fine-grained GitHub PAT (stored in Keystore)", RoseColors.JarvisGold, isPassword = true)
                                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                        RoseActionButton(
                                            label = "Save Repo & PAT",
                                            accent = RoseColors.JarvisGold,
                                            icon = Icons.Rounded.Security,
                                            variant = RoseButtonVariant.PRIMARY,
                                            onClick = {
                                                app.vault.putString("github_evolution_repo", repoSlug.trim().ifBlank { "aszone8511/ROSE-" })
                                                if (patInput.isNotBlank()) {
                                                    app.vault.putSecret("github_evolution_pat", patInput.trim())
                                                    patInput = ""
                                                }
                                                statusNote = "Saved GitHub Evolution settings securely."
                                                refreshTick++
                                            }
                                        )
                                        if (patSaved) {
                                            RoseActionButton(
                                                label = "Clear PAT",
                                                accent = RoseColors.UltronCrimson,
                                                variant = RoseButtonVariant.OUTLINE,
                                                onClick = {
                                                    app.vault.putSecret("github_evolution_pat", "")
                                                    statusNote = "Cleared saved GitHub PAT."
                                                    refreshTick++
                                                }
                                            )
                                        }
                                    }
                                }
                            }
                        }

                        if (insights.isNotEmpty()) {
                            item(key = "insights-hdr") {
                                Text("DREAM INSIGHTS (${insights.size})", color = RoseColors.TextMuted, style = MaterialTheme.typography.labelSmall)
                            }
                            items(insights.take(8), key = { it.insightId }) { ins ->
                                GlassCard(accent = RoseColors.FridayCyan, cornerRadius = 10.dp, modifier = Modifier.fillMaxWidth()) {
                                    Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                        Text("${ins.kind.name} · ${ins.evidenceCount} obs", color = RoseColors.FridayCyan, style = MaterialTheme.typography.labelSmall)
                                        Text(ins.hypothesis, color = RoseColors.TextPrimary, style = MaterialTheme.typography.bodySmall)
                                    }
                                }
                            }
                        }

                        if (proposals.isEmpty()) {
                            item(key = "prs-empty") {
                                GlassCard(accent = RoseColors.GlassBorder, modifier = Modifier.fillMaxWidth()) {
                                    RoseEmptyState(
                                        icon = Icons.Rounded.Security,
                                        title = "No evolution proposals yet",
                                        subtitle = "Tier-2 auto-promotions and Tier-3 allowlisted Draft PRs appear here with CI badges and biometric approval.",
                                        accent = RoseColors.JarvisGold
                                    )
                                }
                            }
                        } else {
                            items(proposals, key = { it.proposalId }) { p ->
                                val accent = when (p.status) {
                                    ProposalStatus.APPROVED, ProposalStatus.AUTO_APPLIED -> RoseColors.Success
                                    ProposalStatus.REJECTED, ProposalStatus.ROLLED_BACK -> RoseColors.UltronCrimson
                                    else -> RoseColors.JarvisGold
                                }
                                GlassCard(accent = accent, cornerRadius = 12.dp, modifier = Modifier.fillMaxWidth()) {
                                    Column(modifier = Modifier.padding(11.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                                            Text("T${p.tier} · ${p.title}", color = RoseColors.TextPrimary, style = MaterialTheme.typography.labelLarge, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                                            LuminousBadge(p.ciStatus.ifBlank { p.status.name }, accent)
                                        }
                                        Text(p.rationale, color = RoseColors.TextSecondary, style = MaterialTheme.typography.bodySmall)
                                        if (p.diffSummary.isNotBlank()) {
                                            Text(p.diffSummary, color = RoseColors.TextMuted, fontSize = 10.sp, fontFamily = FontFamily.Monospace)
                                        }
                                        if (p.tier == 3 && p.status == ProposalStatus.PENDING) {
                                            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                                RoseActionButton(
                                                    label = "Poll CI",
                                                    accent = RoseColors.FridayCyan,
                                                    variant = RoseButtonVariant.OUTLINE,
                                                    onClick = {
                                                        scope.launch(Dispatchers.IO) {
                                                            val res = app.evolutionProposalManager.refreshProposalCi(p.proposalId)
                                                            withContext(Dispatchers.Main) {
                                                                statusNote = res.fold(
                                                                    onSuccess = { "CI status: ${it.ciStatus}" },
                                                                    onFailure = { "CI poll failed: ${it.message}" }
                                                                )
                                                                refreshTick++
                                                            }
                                                        }
                                                    }
                                                )
                                                RoseActionButton(
                                                    label = "Approve & Merge",
                                                    accent = RoseColors.Success,
                                                    variant = RoseButtonVariant.PRIMARY,
                                                    onClick = {
                                                        onRequestBiometric("Merge Tier-3 PR: ${p.title}") { ok, msg ->
                                                            if (!ok) {
                                                                statusNote = "Merge cancelled: $msg"
                                                                return@onRequestBiometric
                                                            }
                                                            scope.launch(Dispatchers.IO) {
                                                                val res = app.evolutionProposalManager.approveAndMerge(p.proposalId, biometricApproved = true)
                                                                withContext(Dispatchers.Main) {
                                                                    statusNote = res.fold(
                                                                        onSuccess = { it },
                                                                        onFailure = { "Merge refused: ${it.message}" }
                                                                    )
                                                                    refreshTick++
                                                                }
                                                            }
                                                        }
                                                    }
                                                )
                                                if (!p.prUrl.isNullOrBlank()) {
                                                    RoseActionButton(
                                                        label = "PR",
                                                        accent = RoseColors.JarvisGold,
                                                        variant = RoseButtonVariant.OUTLINE,
                                                        onClick = {
                                                            runCatching {
                                                                context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(p.prUrl)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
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
                }
            }
            Spacer(Modifier.height(2.dp))
        }
    }
}
