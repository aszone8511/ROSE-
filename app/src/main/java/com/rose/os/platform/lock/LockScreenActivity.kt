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
import com.rose.os.ui.theme.RoseTheme
import kotlinx.coroutines.delay
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class LockScreenActivity : FragmentActivity() {

    private var failedAttempts by mutableIntStateOf(0)
    private var statusMessage by mutableStateOf("Owner verification protects private files, tools & code.")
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
                        statusMessage = "Guest mode active — private data & settings stay locked."
                        app.db.logSecurityEvent("GUEST_ACCESS", "Guest mode opened on lock overlay")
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
            statusMessage = "No phone PIN/fingerprint set yet. Add a screen lock in Android Settings, or tap Guest Mode to exit preview."
            return
        }

        val executor = ContextCompat.getMainExecutor(this)
        val prompt = BiometricPrompt(
            this,
            executor,
            object : BiometricPrompt.AuthenticationCallback() {
                override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) {
                    app.db.logSecurityEvent("OWNER_UNLOCK", "Owner authenticated via Android BiometricPrompt")
                    guestMode = false
                    failedAttempts = 0
                    finish()
                }

                override fun onAuthenticationError(errorCode: Int, errString: CharSequence) {
                    failedAttempts += 1
                    app.db.logSecurityEvent("UNLOCK_FAILED", "Attempt #$failedAttempts: $errString")
                    statusMessage = "Authentication failed ($failedAttempts): $errString"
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

    val transition = rememberInfiniteTransition(label = "lock-ring")
    val angle by transition.animateFloat(
        initialValue = 0f,
        targetValue = 360f,
        animationSpec = infiniteRepeatable(tween(9500, easing = LinearEasing), RepeatMode.Restart),
        label = "angle"
    )
    val accent = if (failedAttempts >= 3) Color(0xFFFF2E4C) else if (guestMode) Color(0xFF00E5FF) else Color(0xFFFF4D8D)

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(
                Brush.radialGradient(listOf(accent.copy(alpha = 0.24f), Color(0xFF060A14), Color(0xFF04060B)))
            )
            .statusBarsPadding()
            .navigationBarsPadding()
            .padding(24.dp),
        contentAlignment = Alignment.Center
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(18.dp)
        ) {
            Text(nowTime, color = Color.White, fontSize = 60.sp, fontWeight = FontWeight.Thin, fontFamily = FontFamily.Monospace, letterSpacing = 4.sp)
            Text(nowDate, color = Color(0xFFA8B3CF), fontSize = 12.sp, letterSpacing = 3.sp)

            Box(modifier = Modifier.size(216.dp), contentAlignment = Alignment.Center) {
                Canvas(modifier = Modifier.fillMaxSize()) {
                    val c = Offset(size.width / 2f, size.height / 2f)
                    drawCircle(accent.copy(alpha = 0.16f), radius = size.minDimension * 0.45f, center = c, style = Stroke(2f))
                    drawArc(accent, startAngle = angle, sweepAngle = 120f, useCenter = false, style = Stroke(6f, cap = StrokeCap.Round))
                    drawArc(Color(0xFF00E5FF), startAngle = -angle * 1.35f, sweepAngle = 82f, useCenter = false, style = Stroke(3.5f, cap = StrokeCap.Round))
                }
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text("ROSE", color = accent, fontSize = 24.sp, fontWeight = FontWeight.Bold, letterSpacing = 6.sp)
                    Text(
                        if (guestMode) "GUEST MODE" else if (failedAttempts >= 3) "SECURITY ALERT" else "SHIELD ACTIVE",
                        color = Color.White.copy(alpha = 0.82f),
                        fontSize = 10.sp,
                        fontFamily = FontFamily.Monospace,
                        letterSpacing = 2.sp
                    )
                }
            }

            Text(
                statusMessage,
                color = if (failedAttempts >= 3) Color(0xFFFF8A9B) else Color(0xFFD7DFEF),
                fontSize = 13.sp,
                textAlign = TextAlign.Center
            )

            Spacer(Modifier.height(6.dp))

            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(24.dp))
                        .background(accent)
                        .clickable { onOwnerUnlock() }
                        .padding(horizontal = 20.dp, vertical = 12.dp)
                ) {
                    Text("Unlock Owner", color = Color.White, fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
                }
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(24.dp))
                        .border(1.dp, Color(0xFF00E5FF).copy(alpha = 0.6f), RoundedCornerShape(24.dp))
                        .clickable { onGuestAccess() }
                        .padding(horizontal = 18.dp, vertical = 12.dp)
                ) {
                    Text("Guest Mode", color = Color(0xFF00E5FF), fontWeight = FontWeight.Medium, fontSize = 13.sp)
                }
            }

            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(18.dp))
                    .border(1.dp, Color.White.copy(alpha = 0.18f), RoundedCornerShape(18.dp))
                    .clickable { onExit() }
                    .padding(horizontal = 16.dp, vertical = 7.dp)
            ) {
                Text(if (guestMode) "Enter Limited Mode" else "Close Preview", color = Color.White.copy(alpha = 0.72f), fontSize = 11.sp)
            }

            Text(
                "Runs alongside Android's hardware lock screen — never disables phone security.",
                color = Color(0xFF7B87A4),
                fontSize = 11.sp,
                textAlign = TextAlign.Center
            )
        }
    }
}
