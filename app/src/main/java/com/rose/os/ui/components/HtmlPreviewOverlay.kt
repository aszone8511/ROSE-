package com.rose.os.ui.components

import android.annotation.SuppressLint
import android.content.Intent
import android.net.Uri
import android.webkit.ConsoleMessage
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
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
    var showCode by remember { mutableStateOf(false) }
    var desktopMode by remember { mutableStateOf(false) }
    var reloadNonce by remember { mutableIntStateOf(0) }
    var jsError by remember(filePath, htmlContent, reloadNonce) { mutableStateOf<String?>(null) }
    var webViewRef by remember { mutableStateOf<WebView?>(null) }

    DisposableEffect(showCode) {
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
                .background(Color(0xF8020408))
                .padding(horizontal = 10.dp, vertical = 12.dp)
        ) {
            GlassCard(accent = RoseColors.FridayCyan, showBrackets = true, modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("LIVE PREVIEW", color = RoseColors.FridayCyan, fontSize = 10.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.6.sp)
                            Text(filePath, color = Color.White, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, fontFamily = FontFamily.Monospace)
                        }
                        PreviewBtn("Close", RoseColors.UltronCrimson) { onDismiss() }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.horizontalScroll(rememberScrollState())) {
                        PreviewBtn(if (showCode) "Preview" else "Code", RoseColors.RosePrimary) { showCode = !showCode }
                        if (!showCode) {
                            PreviewBtn(if (desktopMode) "Mobile" else "Desktop", RoseColors.JarvisGold) { desktopMode = !desktopMode }
                            PreviewBtn("Reload", RoseColors.FridayCyan) {
                                jsError = null
                                reloadNonce++
                            }
                        }
                        PreviewBtn("Copy", RoseColors.FridayCyan) { onCopyCode(htmlContent) }
                        PreviewBtn("↓ Downloads", RoseColors.Success) { onExportDownloads(filePath) }
                    }
                    if (!statusNote.isNullOrBlank()) {
                        Text(statusNote, color = RoseColors.Success, fontSize = 10.sp, fontFamily = FontFamily.Monospace)
                    }
                    jsError?.let { err ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(8.dp))
                                .background(RoseColors.UltronCrimson.copy(alpha = 0.22f))
                                .border(0.8.dp, RoseColors.UltronCrimson.copy(alpha = 0.7f), RoundedCornerShape(8.dp))
                                .clickable { jsError = null }
                                .padding(horizontal = 8.dp, vertical = 5.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text("JS: $err", color = Color(0xFFFCA5A5), fontSize = 10.sp, fontFamily = FontFamily.Monospace, modifier = Modifier.weight(1f), maxLines = 2, overflow = TextOverflow.Ellipsis)
                            Text("✕", color = Color.White, fontSize = 11.sp, modifier = Modifier.padding(start = 6.dp))
                        }
                    }
                }
            }

            Spacer(Modifier.height(8.dp))

            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(16.dp))
                    .border(1.dp, RoseColors.FridayCyan.copy(alpha = 0.45f), RoundedCornerShape(16.dp))
                    .background(if (showCode) Color(0xFF050811) else Color.White),
                contentAlignment = Alignment.TopCenter
            ) {
                if (showCode) {
                    val vScroll = rememberScrollState()
                    val hScroll = rememberScrollState()
                    Text(
                        text = htmlContent,
                        color = Color(0xFFE2E8F0),
                        fontSize = 11.sp,
                        fontFamily = FontFamily.Monospace,
                        lineHeight = 16.sp,
                        modifier = Modifier
                            .fillMaxSize()
                            .verticalScroll(vScroll)
                            .horizontalScroll(hScroll)
                            .padding(12.dp)
                    )
                } else {
                    val webViewBlock: @Composable (Modifier) -> Unit = { mod ->
                        AndroidView(
                            modifier = mod,
                            factory = { ctx ->
                                WebView(ctx).apply {
                                    settings.javaScriptEnabled = true
                                    settings.domStorageEnabled = true
                                    settings.allowFileAccess = false
                                    settings.allowContentAccess = false
                                    settings.useWideViewPort = desktopMode
                                    settings.loadWithOverviewMode = desktopMode
                                    webChromeClient = object : WebChromeClient() {
                                        override fun onConsoleMessage(consoleMessage: ConsoleMessage?): Boolean {
                                            if (consoleMessage?.messageLevel() == ConsoleMessage.MessageLevel.ERROR) {
                                                jsError = "${consoleMessage.message()} (line ${consoleMessage.lineNumber()})"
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
                                webView.settings.useWideViewPort = desktopMode
                                webView.settings.loadWithOverviewMode = desktopMode
                                val tagKey = "${filePath}#${htmlContent.hashCode()}#${reloadNonce}#${desktopMode}"
                                if (webView.tag != tagKey) {
                                    webView.tag = tagKey
                                    webView.loadDataWithBaseURL("about:blank", htmlContent, "text/html", "UTF-8", null)
                                }
                            }
                        )
                    }
                    if (desktopMode) {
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

@Composable
private fun PreviewBtn(label: String, color: Color, onClick: () -> Unit) {
    Text(
        label,
        color = Color.White,
        fontSize = 10.sp,
        fontWeight = FontWeight.SemiBold,
        modifier = Modifier
            .clip(RoundedCornerShape(10.dp))
            .background(color.copy(alpha = 0.24f))
            .border(0.8.dp, color.copy(alpha = 0.75f), RoundedCornerShape(10.dp))
            .clickable { onClick() }
            .padding(horizontal = 10.dp, vertical = 6.dp)
    )
}
