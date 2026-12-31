package com.rose.os.platform.lock

import android.app.NotificationChannel
import android.app.NotificationManager
import android.os.Build
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.compose.setContent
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
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import androidx.fragment.app.FragmentActivity
import com.rose.os.R
import com.rose.os.RoseApplication
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Futuristic ROSE security lock overlay that runs alongside Android's hardware lock screen
 * (never replaces or weakens Android's underlying device security).
 */
class LockScreenActivity : FragmentActivity() {

    private var failedAttempts by mutableIntStateOf(0)
    private var statusMessage by mutableStateOf("Owner authentication required for protected ROSE modules.")
    private var guestMode by mutableStateOf(false)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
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
            MaterialTheme {
                RoseLockScreenView(
                    statusMessage = statusMessage,
                    failedAttempts = failedAttempts,
                    guestMode = guestMode,
                    onOwnerUnlock = { promptBiometricUnlock(app) },
                    onGuestAccess = {
                        guestMode = true
                        statusMessage = "Guest mode active: private files, code editing, and settings remain locked."
                        app.db.logSecurityEvent("GUEST_ACCESS", "Guest mode requested on lock overlay")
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
            statusMessage = "Device biometric/PIN not configured. Set a screen lock in Android Settings for full security."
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
                    if (failedAttempts >= 3) {
                        sendSecurityAlert(failedAttempts)
                    }
                }

                override fun onAuthenticationFailed() {
                    failedAttempts += 1
                    app.db.logSecurityEvent("UNLOCK_MISMATCH", "Unrecognized biometric attempt #$failedAttempts")
                    statusMessage = "Identity not recognized (attempt #$failedAttempts)."
                    if (failedAttempts >= 3) {
                        sendSecurityAlert(failedAttempts)
                    }
                }
            }
        )

        val info = BiometricPrompt.PromptInfo.Builder()
            .setTitle("ROSE Security Verification")
            .setSubtitle("Confirm owner identity to access protected systems")
            .setAllowedAuthenticators(authenticators)
            .build()
        prompt.authenticate(info)
    }

    private fun sendSecurityAlert(attempts: Int) {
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
            .setContentText("$attempts unsuccessful unlock attempts recorded on lock overlay.")
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .build()
        mgr.notify(7101, note)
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
    val transition = rememberInfiniteTransition(label = "lock-ring")
    val angle by transition.animateFloat(
        initialValue = 0f,
        targetValue = 360f,
        animationSpec = infiniteRepeatable(tween(9000, easing = LinearEasing), RepeatMode.Restart),
        label = "angle"
    )
    val nowTime = SimpleDateFormat("HH:mm", Locale.getDefault()).format(Date())
    val nowDate = SimpleDateFormat("EEE, MMM d", Locale.getDefault()).format(Date())
    val accent = if (failedAttempts >= 3) Color(0xFFFF2E4C) else if (guestMode) Color(0xFF00E5FF) else Color(0xFFFF4D8D)

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(
                Brush.radialGradient(
                    listOf(accent.copy(alpha = 0.22f), Color(0xFF05070D))
                )
            )
            .padding(24.dp),
        contentAlignment = Alignment.Center
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(18.dp)
        ) {
            Text(nowTime, color = Color.White, fontSize = 54.sp, fontWeight = FontWeight.Light, letterSpacing = 4.sp)
            Text(nowDate.uppercase(), color = Color(0xFFA8B3CF), fontSize = 13.sp, letterSpacing = 3.sp)

            Box(modifier = Modifier.size(210.dp), contentAlignment = Alignment.Center) {
                Canvas(modifier = Modifier.fillMaxSize()) {
                    val c = Offset(size.width / 2f, size.height / 2f)
                    drawCircle(accent.copy(alpha = 0.18f), radius = size.minDimension * 0.44f, center = c, style = Stroke(2f))
                    drawArc(
                        color = accent,
                        startAngle = angle,
                        sweepAngle = 110f,
                        useCenter = false,
                        style = Stroke(6f)
                    )
                    drawArc(
                        color = Color(0xFF00E5FF),
                        startAngle = -angle * 1.4f,
                        sweepAngle = 80f,
                        useCenter = false,
                        style = Stroke(4f)
                    )
                }
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text("ROSE", color = accent, fontSize = 22.sp, fontWeight = FontWeight.Bold, letterSpacing = 6.sp)
                    Text(
                        if (guestMode) "GUEST LOCK" else if (failedAttempts >= 3) "ALERT" else "SHIELD ACTIVE",
                        color = Color.White.copy(alpha = 0.78f),
                        fontSize = 10.sp,
                        letterSpacing = 2.sp
                    )
                }
            }

            Text(
                statusMessage,
                color = if (failedAttempts >= 3) Color(0xFFFF8A9B) else Color(0xFFD7DFEF),
                fontSize = 13.sp
            )

            Spacer(modifier = Modifier.height(6.dp))

            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Button(
                    onClick = onOwnerUnlock,
                    colors = ButtonDefaults.buttonColors(containerColor = accent),
                    shape = RoundedCornerShape(24.dp)
                ) {
                    Text("Unlock as Owner", color = Color.White)
                }
                OutlinedButton(
                    onClick = onGuestAccess,
                    shape = RoundedCornerShape(24.dp)
                ) {
                    Text("Guest Mode", color = Color(0xFF00E5FF))
                }
            }

            if (guestMode) {
                OutlinedButton(onClick = onExit, shape = RoundedCornerShape(20.dp)) {
                    Text("Enter Limited Preview", color = Color.White.copy(alpha = 0.8f))
                }
            }
            Text(
                "Works alongside Android's hardware lock screen.",
                color = Color(0xFF7B87A4),
                fontSize = 11.sp
            )
        }
    }
}
