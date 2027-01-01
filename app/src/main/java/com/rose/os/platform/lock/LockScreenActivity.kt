package com.rose.os.platform.lock

import android.app.NotificationChannel
import android.app.NotificationManager
import android.os.Build
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.biometric.BiometricManager
import androidx.biometric.BiometricPrompt
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import androidx.fragment.app.FragmentActivity
import com.rose.os.R
import com.rose.os.RoseApplication
import com.rose.os.ui.components.LuminousBadge
import com.rose.os.ui.theme.RoseColors
import com.rose.os.ui.theme.RoseTheme
import kotlinx.coroutines.delay
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

class LockScreenActivity : FragmentActivity() {

    private var failedAttempts by mutableIntStateOf(0)
    private var statusMessage by mutableStateOf("Owner verification guards private files, tools & source code.")
    private var guestMode by mutableStateOf(false)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) {
            setShowWhenLocked(true)
            setTurnScreenOn(true)
        } else {
            @Suppress("DEPRECATION")
            window.addFlags(
                WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED or
                    WindowManager.LayoutParams.FLAG_TURN_SCREEN_ON
            )
        }

        val app = application as RoseApplication

        setContent {
            RoseTheme {
                RoseLockScreenView(
                    statusMessage = statusMessage,
                    failedAttempts = failedAttempts,
                    guestMode = guestMode,
                    onOwnerUnlock = { promptBiometricUnlock(app) },
                    onGuestAccess = {
                        guestMode = true
                        app.enterGuestLockSession()
                        statusMessage = "Guest Mode enforced — private memory, files & Termux are locked."
                    },
                    onExit = { finish() }
                )
            }
        }
    }

    private fun promptBiometricUnlock(app: RoseApplication) {
        val manager = BiometricManager.from(this)
        val authenticators = BiometricManager.Authenticators.BIOMETRIC_STRONG or
            BiometricManager.Authenticators.DEVICE_CREDENTIAL
        if (manager.canAuthenticate(authenticators) != BiometricManager.BIOMETRIC_SUCCESS) {
            statusMessage = "No phone PIN/fingerprint configured yet. Set a screen lock in Android Settings."
            return
        }

        val executor = ContextCompat.getMainExecutor(this)
        val prompt = BiometricPrompt(
            this,
            executor,
            object : BiometricPrompt.AuthenticationCallback() {
                override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) {
                    app.db.logSecurityEvent("OWNER_UNLOCK", "Owner authenticated via Android BiometricPrompt")
                    app.unlockOwnerSession()
                    guestMode = false
                    failedAttempts = 0
                    finish()
                }

                override fun onAuthenticationError(errorCode: Int, errString: CharSequence) {
                    failedAttempts += 1
                    app.db.logSecurityEvent("UNLOCK_FAILED", "Attempt #$failedAttempts: $errString")
                    statusMessage = "Verification failed ($failedAttempts): $errString"
                    if (failedAttempts >= 3) sendSecurityAlert(failedAttempts)
                }

                override fun onAuthenticationFailed() {
                    failedAttempts += 1
                    app.db.logSecurityEvent("UNLOCK_MISMATCH", "Unrecognized biometric attempt #$failedAttempts")
                    statusMessage = "Not recognized (attempt #$failedAttempts)."
                    if (failedAttempts >= 3) sendSecurityAlert(failedAttempts)
                }
            }
        )

        val info = BiometricPrompt.PromptInfo.Builder()
            .setTitle("ROSE Security Verification")
            .setSubtitle("Verify owner identity")
            .setAllowedAuthenticators(authenticators)
            .build()
        prompt.authenticate(info)
    }

    private fun sendSecurityAlert(attempts: Int) {
        runCatching {
            val mgr = getSystemService(NotificationManager::class.java) ?: return
            val channel = NotificationChannel(
                "rose_security_alerts",
                getString(R.string.security_channel_name),
                NotificationManager.IMPORTANCE_HIGH
            )
            mgr.createNotificationChannel(channel)
            val note = NotificationCompat.Builder(this, "rose_security_alerts")
                .setSmallIcon(android.R.drawable.ic_lock_idle_lock)
                .setContentTitle("ROSE Security Alert")
                .setContentText("$attempts unsuccessful unlock attempts recorded.")
                .setPriority(NotificationCompat.PRIORITY_HIGH)
                .build()
            mgr.notify(7101, note)
        }
    }
}

@Composable
private fun RoseLockScreenView(
    statusMessage: String,
    failedAttempts: Int,
    guestMode: Boolean,
    onOwnerUnlock: () -> Unit,
    onGuestAccess: () -> Unit,
    onExit: () -> Unit
) {
    val timeFmt = remember { SimpleDateFormat("HH:mm", Locale.getDefault()) }
    val dateFmt = remember { SimpleDateFormat("EEE, MMM d", Locale.getDefault()) }
    var nowTime by remember { mutableStateOf(timeFmt.format(Date())) }
    var nowDate by remember { mutableStateOf(dateFmt.format(Date()).uppercase()) }

    LaunchedEffect(Unit) {
        while (true) {
            val now = Date()
            nowTime = timeFmt.format(now)
            nowDate = dateFmt.format(now).uppercase()
            delay(15_000)
        }
    }

    val transition = rememberInfiniteTransition(label = "lock-aura")
    val angle by transition.animateFloat(0f, 360f, infiniteRepeatable(tween(9000, easing = LinearEasing), RepeatMode.Restart), label = "angle")
    val scan by transition.animateFloat(0f, 1f, infiniteRepeatable(tween(3800, easing = LinearEasing), RepeatMode.Reverse), label = "iris-scan")
    val accent = if (failedAttempts >= 3) RoseColors.UltronCrimson else if (guestMode) RoseColors.FridayCyan else RoseColors.RosePrimary

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Brush.radialGradient(listOf(accent.copy(alpha = 0.22f), Color(0xFF060A14), RoseColors.Void)))
            .statusBarsPadding()
            .navigationBarsPadding()
            .padding(24.dp),
        contentAlignment = Alignment.Center
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(16.dp)) {
            LuminousBadge(
                text = if (guestMode) "GUEST MODE" else if (failedAttempts >= 3) "ALERT · $failedAttempts FAILED" else "BIOMETRIC SHIELD",
                color = accent,
                pulsing = true
            )
            Text(nowTime, color = Color.White, fontSize = 68.sp, fontWeight = FontWeight.Thin, fontFamily = FontFamily.Monospace, letterSpacing = 4.sp)
            Text(nowDate, color = RoseColors.TextMuted, fontSize = 11.sp, letterSpacing = 3.sp)

            Box(modifier = Modifier.size(230.dp), contentAlignment = Alignment.Center) {
                Canvas(modifier = Modifier.fillMaxSize()) {
                    val c = Offset(size.width / 2f, size.height / 2f)
                    val r = size.minDimension * 0.44f
                    // Outer iris ticks
                    for (i in 0 until 32) {
                        val rad = (i * 11.25f + angle * 0.2f) * PI / 180.0
                        drawLine(
                            accent.copy(alpha = if (i % 4 == 0) 0.7f else 0.22f),
                            Offset(c.x + cos(rad).toFloat() * (r * 0.90f), c.y + sin(rad).toFloat() * (r * 0.90f)),
                            Offset(c.x + cos(rad).toFloat() * (r * 0.98f), c.y + sin(rad).toFloat() * (r * 0.98f)),
                            if (i % 4 == 0) 2.2f else 1f
                        )
                    }
                    drawArc(accent, startAngle = angle, sweepAngle = 118f, useCenter = false, style = Stroke(5f, cap = StrokeCap.Round))
                    drawArc(RoseColors.FridayCyan, startAngle = -angle * 1.4f, sweepAngle = 78f, useCenter = false, style = Stroke(3f, cap = StrokeCap.Round))
                    // Sweeping horizontal biometric laser scanline
                    val sy = (c.y - r * 0.65f) + (r * 1.3f * scan)
                    drawRect(
                        brush = Brush.verticalGradient(listOf(Color.Transparent, accent.copy(alpha = 0.5f), Color.Transparent), sy - 10f, sy + 10f),
                        topLeft = Offset(c.x - r * 0.65f, sy - 10f),
                        size = Size(r * 1.3f, 20f)
                    )
                }
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text("ROSE", color = Color.White, fontSize = 24.sp, fontWeight = FontWeight.Bold, letterSpacing = 7.sp)
                    Text("AURA LOCK", color = accent, fontSize = 9.sp, fontFamily = FontFamily.Monospace, letterSpacing = 2.sp)
                }
            }

            Text(statusMessage, color = if (failedAttempts >= 3) Color(0xFFFF8A9B) else RoseColors.TextSecondary, fontSize = 12.5.sp, textAlign = TextAlign.Center)

            Spacer(Modifier.height(4.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(24.dp))
                        .background(accent)
                        .clickable { onOwnerUnlock() }
                        .padding(horizontal = 22.dp, vertical = 12.dp)
                ) { Text("Verify Owner", color = Color.White, fontWeight = FontWeight.SemiBold, fontSize = 13.sp) }
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(24.dp))
                        .border(1.dp, RoseColors.FridayCyan.copy(alpha = 0.65f), RoundedCornerShape(24.dp))
                        .clickable { onGuestAccess() }
                        .padding(horizontal = 18.dp, vertical = 12.dp)
                ) { Text("Guest Mode", color = RoseColors.FridayCyan, fontWeight = FontWeight.Medium, fontSize = 13.sp) }
            }

            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(18.dp))
                    .border(0.8.dp, Color.White.copy(alpha = 0.2f), RoundedCornerShape(18.dp))
                    .clickable { onExit() }
                    .padding(horizontal = 16.dp, vertical = 7.dp)
            ) { Text(if (guestMode) "Enter Limited Preview" else "Close Overlay", color = Color.White.copy(alpha = 0.72f), fontSize = 11.sp) }

            Text("Operates alongside Android's hardware lock screen.", color = RoseColors.TextMuted, fontSize = 10.sp)
        }
    }
}
