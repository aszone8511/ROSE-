package com.rose.os.ui.components

import android.annotation.SuppressLint
import android.content.Intent
import android.net.Uri
import android.webkit.ConsoleMessage
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.BugReport
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Code
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.DesktopWindows
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.PhoneAndroid
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.rose.os.ui.theme.RoseColors

private enum class PreviewTab(val label: String) {
    RENDER("Live"),
    CODE("Source")
}

private enum class ViewportMode(val label: String) {
    MOBILE("Mobile"),
    DESKTOP("1024px")
}

@SuppressLint("SetJavaScriptEnabled")
@Composable
fun HtmlPreviewOverlay(
    filePath: String,
    htmlContent: String,
    onDismiss: () -> Unit,
    onCopyCode: (String) -> Unit,
    onExportDownloads: (String) -> Unit,
    statusNote: String? = null
) {
    val context = LocalContext.current
    var activeTab by remember { mutableStateOf(PreviewTab.RENDER) }
    var viewportMode by remember { mutableStateOf(ViewportMode.MOBILE) }
    var reloadNonce by remember { mutableIntStateOf(0) }
    var consoleOpen by remember { mutableStateOf(false) }
    val consoleErrors = remember(filePath, htmlContent, reloadNonce) { mutableStateListOf<String>() }
    var webViewRef by remember { mutableStateOf<WebView?>(null) }

    DisposableEffect(activeTab) {
        onDispose {
            runCatching {
                webViewRef?.stopLoading()
                webViewRef?.destroy()
            }
            webViewRef = null
        }
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .background(Color(0xF8020409))
                .padding(horizontal = 10.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            // Browser-chrome control frame
            GlassCard(accent = RoseColors.FridayCyan, showBrackets = true, modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(11.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        // Subtle window beacon dots
                        Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                            Box(Modifier.size(7.dp).clip(CircleShape).background(RoseColors.UltronCrimson.copy(alpha = 0.85f)))
                            Box(Modifier.size(7.dp).clip(CircleShape).background(RoseColors.JarvisGold.copy(alpha = 0.85f)))
                            Box(Modifier.size(7.dp).clip(CircleShape).background(RoseColors.Success.copy(alpha = 0.85f)))
                        }
                        // Path address bar
                        Row(
                            modifier = Modifier
                                .weight(1f)
                                .clip(RoundedCornerShape(10.dp))
                                .background(RoseColors.Void.copy(alpha = 0.8f))
                                .border(0.75.dp, RoseColors.GlassBorder, RoundedCornerShape(10.dp))
                                .padding(horizontal = 9.dp, vertical = 5.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(5.dp)
                        ) {
                            Icon(
                                imageVector = if (activeTab == PreviewTab.RENDER) Icons.Rounded.Visibility else Icons.Rounded.Code,
                                contentDescription = null,
                                tint = RoseColors.FridayCyan,
                                modifier = Modifier.size(13.dp)
                            )
                            Text(
                                text = "sandbox://$filePath",
                                color = RoseColors.TextPrimary,
                                fontSize = 11.sp,
                                fontFamily = FontFamily.Monospace,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        RoseActionButton(
                            label = "",
                            accent = RoseColors.UltronCrimson,
                            icon = Icons.Rounded.Close,
                            variant = RoseButtonVariant.DANGER,
                            compact = true,
                            onClick = onDismiss
                        )
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        RoseSegmentedBar(
                            items = PreviewTab.entries,
                            selectedItem = activeTab,
                            labelFor = { it.label },
                            accentFor = { if (it == PreviewTab.RENDER) RoseColors.FridayCyan else RoseColors.RosePrimary },
                            onSelect = { activeTab = it },
                            modifier = Modifier.weight(1.1f)
                        )
                        if (activeTab == PreviewTab.RENDER) {
                            RoseSegmentedBar(
                                items = ViewportMode.entries,
                                selectedItem = viewportMode,
                                labelFor = { it.label },
                                accentFor = { RoseColors.JarvisGold },
                                onSelect = { viewportMode = it },
                                modifier = Modifier.weight(1f)
                            )
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        if (activeTab == PreviewTab.RENDER) {
                            RoseActionButton("Reload", RoseColors.FridayCyan, icon = Icons.Rounded.Refresh, compact = true, onClick = {
                                consoleErrors.clear()
                                reloadNonce++
                            })
                            RoseActionButton(
                                label = "Console${if (consoleErrors.isNotEmpty()) " (${consoleErrors.size})" else ""}",
                                accent = if (consoleErrors.isNotEmpty()) RoseColors.UltronCrimson else RoseColors.TextMuted,
                                icon = Icons.Rounded.BugReport,
                                variant = if (consoleErrors.isNotEmpty()) RoseButtonVariant.DANGER else RoseButtonVariant.OUTLINE,
                                compact = true,
                                onClick = { consoleOpen = !consoleOpen }
                            )
                        }
                        RoseActionButton("Copy", RoseColors.FridayCyan, icon = Icons.Rounded.ContentCopy, compact = true, onClick = { onCopyCode(htmlContent) })
                        RoseActionButton("Downloads", RoseColors.Success, icon = Icons.Rounded.Download, compact = true, onClick = { onExportDownloads(filePath) })
                        if (viewportMode == ViewportMode.DESKTOP && activeTab == PreviewTab.RENDER) {
                            Icon(Icons.Rounded.DesktopWindows, contentDescription = null, tint = RoseColors.JarvisGold, modifier = Modifier.size(14.dp))
                        } else if (activeTab == PreviewTab.RENDER) {
                            Icon(Icons.Rounded.PhoneAndroid, contentDescription = null, tint = RoseColors.TextMuted, modifier = Modifier.size(14.dp))
                        }
                    }

                    if (!statusNote.isNullOrBlank()) {
                        Text(statusNote, color = RoseColors.Success, style = MaterialTheme.typography.labelSmall)
                    }

                    AnimatedVisibility(visible = consoleOpen || (consoleErrors.isNotEmpty() && activeTab == PreviewTab.RENDER)) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(10.dp))
                                .background(Color(0xFF0A060A))
                                .border(
                                    0.8.dp,
                                    (if (consoleErrors.isNotEmpty()) RoseColors.UltronCrimson else RoseColors.GlassBorder).copy(alpha = 0.65f),
                                    RoundedCornerShape(10.dp)
                                )
                                .padding(8.dp),
                            verticalArrangement = Arrangement.spacedBy(3.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = "JS CONSOLE (${consoleErrors.size} ERRORS)",
                                    color = if (consoleErrors.isNotEmpty()) RoseColors.Danger else RoseColors.TextMuted,
                                    style = MaterialTheme.typography.labelSmall
                                )
                                if (consoleErrors.isNotEmpty()) {
                                    Text(
                                        "Clear",
                                        color = RoseColors.TextMuted,
                                        style = MaterialTheme.typography.labelSmall,
                                        modifier = Modifier.clickable { consoleErrors.clear(); consoleOpen = false }
                                    )
                                }
                            }
                            if (consoleErrors.isEmpty()) {
                                Text("No JavaScript errors logged.", color = RoseColors.Success, fontSize = 10.sp, fontFamily = FontFamily.Monospace)
                            } else {
                                consoleErrors.takeLast(5).forEach { err ->
                                    Text("• $err", color = Color(0xFFFCA5A5), fontSize = 10.sp, fontFamily = FontFamily.Monospace, lineHeight = 14.sp)
                                }
                            }
                        }
                    }
                }
            }

            // Viewport surface
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(18.dp))
                    .border(0.95.dp, RoseColors.FridayCyan.copy(alpha = 0.45f), RoundedCornerShape(18.dp))
                    .background(if (activeTab == PreviewTab.CODE) Color(0xFF050811) else Color.White),
                contentAlignment = Alignment.TopCenter
            ) {
                if (activeTab == PreviewTab.CODE) {
                    val vScroll = rememberScrollState()
                    val hScroll = rememberScrollState()
                    val numberedLines = remember(htmlContent) { htmlContent.lines() }
                    Row(
                        modifier = Modifier
                            .fillMaxSize()
                            .verticalScroll(vScroll)
                            .padding(vertical = 10.dp)
                    ) {
                        Column(
                            modifier = Modifier
                                .background(RoseColors.Surface1.copy(alpha = 0.7f))
                                .padding(horizontal = 8.dp),
                            horizontalAlignment = Alignment.End
                        ) {
                            numberedLines.forEachIndexed { idx, _ ->
                                Text(
                                    text = "${idx + 1}",
                                    color = RoseColors.TextDim,
                                    fontSize = 10.5.sp,
                                    lineHeight = 16.sp,
                                    fontFamily = FontFamily.Monospace
                                )
                            }
                        }
                        Spacer(Modifier.width(8.dp))
                        Text(
                            text = htmlContent,
                            color = Color(0xFFE2E8F0),
                            fontSize = 11.sp,
                            fontFamily = FontFamily.Monospace,
                            lineHeight = 16.sp,
                            modifier = Modifier
                                .weight(1f)
                                .horizontalScroll(hScroll)
                                .padding(end = 12.dp)
                        )
                    }
                } else {
                    val desktop = viewportMode == ViewportMode.DESKTOP
                    val webViewBlock: @Composable (Modifier) -> Unit = { mod ->
                        AndroidView(
                            modifier = mod,
                            factory = { ctx ->
                                WebView(ctx).apply {
                                    settings.javaScriptEnabled = true
                                    settings.domStorageEnabled = true
                                    settings.allowFileAccess = false
                                    settings.allowContentAccess = false
                                    settings.useWideViewPort = desktop
                                    settings.loadWithOverviewMode = desktop
                                    webChromeClient = object : WebChromeClient() {
                                        override fun onConsoleMessage(consoleMessage: ConsoleMessage?): Boolean {
                                            if (consoleMessage?.messageLevel() == ConsoleMessage.MessageLevel.ERROR) {
                                                val msg = "${consoleMessage.message()} (line ${consoleMessage.lineNumber()})"
                                                if (consoleErrors.lastOrNull() != msg) {
                                                    consoleErrors.add(msg)
                                                    if (consoleErrors.size > 20) consoleErrors.removeAt(0)
                                                }
                                            }
                                            return true
                                        }
                                    }
                                    webViewClient = object : WebViewClient() {
                                        override fun shouldOverrideUrlLoading(view: WebView?, request: WebResourceRequest?): Boolean {
                                            val url = request?.url ?: return false
                                            val scheme = url.scheme.orEmpty()
                                            if (scheme == "http" || scheme == "https") {
                                                runCatching {
                                                    context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url.toString())).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                                                }
                                                return true
                                            }
                                            return false
                                        }
                                    }
                                    webViewRef = this
                                }
                            },
                            update = { webView ->
                                webView.settings.useWideViewPort = desktop
                                webView.settings.loadWithOverviewMode = desktop
                                val tagKey = "${filePath}#${htmlContent.hashCode()}#${reloadNonce}#${desktop}"
                                if (webView.tag != tagKey) {
                                    webView.tag = tagKey
                                    webView.loadDataWithBaseURL("about:blank", htmlContent, "text/html", "UTF-8", null)
                                }
                            }
                        )
                    }
                    if (desktop) {
                        Box(modifier = Modifier.fillMaxSize().horizontalScroll(rememberScrollState())) {
                            webViewBlock(Modifier.width(1024.dp).fillMaxHeight())
                        }
                    } else {
                        webViewBlock(Modifier.fillMaxSize())
                    }
                }
            }
        }
    }
}
