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
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Fingerprint
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material3.MaterialTheme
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
import com.rose.os.ui.components.GlassCard
import com.rose.os.ui.components.LuminousBadge
import com.rose.os.ui.components.RoseActionButton
import com.rose.os.ui.components.RoseButtonVariant
import com.rose.os.ui.components.SciFiBackdrop
import com.rose.os.ui.theme.LocalReducedMotion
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
    val reducedMotion = LocalReducedMotion.current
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

    val angle: Float
    val scan: Float
    if (reducedMotion) {
        angle = 30f
        scan = 0.5f
    } else {
        val transition = rememberInfiniteTransition(label = "lock-aura")
        val a by transition.animateFloat(0f, 360f, infiniteRepeatable(tween(9500, easing = LinearEasing), RepeatMode.Restart), label = "angle")
        val s by transition.animateFloat(0f, 1f, infiniteRepeatable(tween(3800, easing = LinearEasing), RepeatMode.Reverse), label = "iris-scan")
        angle = a
        scan = s
    }

    val accent = if (failedAttempts >= 3) RoseColors.UltronCrimson else if (guestMode) RoseColors.FridayCyan else RoseColors.RosePrimary

    SciFiBackdrop(accent = accent, isActive = failedAttempts >= 3) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .navigationBarsPadding()
                .padding(horizontal = 24.dp, vertical = 20.dp),
            contentAlignment = Alignment.Center
        ) {
            Column(
                modifier = Modifier.widthIn(max = 420.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                LuminousBadge(
                    text = if (guestMode) "GUEST MODE" else if (failedAttempts >= 3) "ALERT · $failedAttempts FAILED" else "BIOMETRIC SHIELD",
                    color = accent,
                    pulsing = true
                )

                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(nowTime, color = RoseColors.TextPrimary, style = MaterialTheme.typography.displayLarge)
                    Text(nowDate, color = RoseColors.TextMuted, style = MaterialTheme.typography.labelMedium.copy(letterSpacing = 2.8.sp))
                }

                Box(modifier = Modifier.size(226.dp), contentAlignment = Alignment.Center) {
                    Canvas(modifier = Modifier.fillMaxSize()) {
                        val c = Offset(size.width / 2f, size.height / 2f)
                        val r = size.minDimension * 0.44f
                        drawCircle(
                            brush = Brush.radialGradient(listOf(accent.copy(alpha = 0.22f), Color.Transparent), center = c, radius = r * 1.15f),
                            radius = r * 1.15f,
                            center = c
                        )
                        for (i in 0 until 36) {
                            val rad = (i * 10f + angle * 0.2f) * PI / 180.0
                            drawLine(
                                accent.copy(alpha = if (i % 3 == 0) 0.72f else 0.20f),
                                Offset(c.x + cos(rad).toFloat() * (r * 0.89f), c.y + sin(rad).toFloat() * (r * 0.89f)),
                                Offset(c.x + cos(rad).toFloat() * (r * 0.99f), c.y + sin(rad).toFloat() * (r * 0.99f)),
                                if (i % 3 == 0) 2.1f else 1f
                            )
                        }
                        drawArc(accent, startAngle = angle, sweepAngle = 118f, useCenter = false, style = Stroke(4.8f, cap = StrokeCap.Round))
                        drawArc(RoseColors.FridayCyan, startAngle = -angle * 1.35f, sweepAngle = 78f, useCenter = false, style = Stroke(2.8f, cap = StrokeCap.Round))
                        drawCircle(Color.White.copy(alpha = 0.14f), radius = r * 0.72f, center = c, style = Stroke(1f))
                        if (!reducedMotion) {
                            val sy = (c.y - r * 0.65f) + (r * 1.3f * scan)
                            drawRect(
                                brush = Brush.verticalGradient(listOf(Color.Transparent, accent.copy(alpha = 0.46f), Color.Transparent), sy - 9f, sy + 9f),
                                topLeft = Offset(c.x - r * 0.62f, sy - 9f),
                                size = Size(r * 1.24f, 18f)
                            )
                        }
                    }
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text("ROSE", color = Color.White, fontSize = 24.sp, fontWeight = FontWeight.Bold, letterSpacing = 7.sp)
                        Text("NOVA LOCK", color = accent, fontSize = 9.5.sp, fontFamily = FontFamily.Monospace, letterSpacing = 2.4.sp)
                    }
                }

                GlassCard(accent = accent, cornerRadius = 16.dp) {
                    Text(
                        text = statusMessage,
                        color = if (failedAttempts >= 3) Color(0xFFFF98A8) else RoseColors.TextSecondary,
                        style = MaterialTheme.typography.bodyMedium,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp)
                    )
                }

                Spacer(Modifier.height(2.dp))

                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    RoseActionButton(
                        label = "Verify Owner",
                        accent = accent,
                        icon = Icons.Rounded.Fingerprint,
                        variant = RoseButtonVariant.PRIMARY,
                        onClick = onOwnerUnlock
                    )
                    RoseActionButton(
                        label = "Guest Mode",
                        accent = RoseColors.FridayCyan,
                        icon = Icons.Rounded.Shield,
                        variant = RoseButtonVariant.OUTLINE,
                        onClick = onGuestAccess
                    )
                }

                RoseActionButton(
                    label = if (guestMode) "Enter Limited Preview" else "Close Overlay",
                    accent = RoseColors.TextMuted,
                    variant = RoseButtonVariant.GHOST,
                    compact = true,
                    onClick = onExit
                )

                Text(
                    "Operates alongside Android's hardware lock screen.",
                    color = RoseColors.TextMuted,
                    style = MaterialTheme.typography.bodySmall,
                    textAlign = TextAlign.Center
                )
            }
        }
    }
}
