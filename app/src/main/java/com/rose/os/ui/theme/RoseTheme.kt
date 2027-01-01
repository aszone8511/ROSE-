package com.rose.os.ui.theme

import android.provider.Settings
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.rose.os.core.agents.AgentRuntimeState
import com.rose.os.core.agents.CoreAgentId

/**
 * Obsidian Nebula Design Tokens — v8.0.0-nova1
 *
 * Calm OLED obsidian depth (90%) punctuated by calibrated jewel-luminescent
 * core-agent signatures (10%) so color always communicates live state.
 */
object RoseColors {
    // Layered OLED void & obsidian glass surfaces
    val Void = Color(0xFF020409)
    val Space = Color(0xFF060B16)
    val Surface1 = Color(0xFF0A1020)
    val Surface2 = Color(0xFF0F182D)
    val Surface3 = Color(0xFF15213C)
    val Obsidian = Surface1
    val Glass = Color(0xD40A1121)
    val GlassElevated = Color(0xEB0E172C)
    val GlassDock = Color(0xEC070C18)
    val GlassBorder = Color(0x28A8BFE8)
    val GlassBorderStrong = Color(0x42B9CEEE)
    val SpecularTop = Color(0x18FFFFFF)

    // WCAG-conscious text hierarchy
    val TextPrimary = Color(0xFFF6F8FF)
    val TextSecondary = Color(0xFFCBD6EE)
    val TextMuted = Color(0xFF8B9AB9)
    val TextDim = Color(0xFF637394)

    // Calibrated core-agent signatures
    val RosePrimary = Color(0xFFFF3D81)
    val RoseSoft = Color(0xFFFFC2DA)
    val FridayCyan = Color(0xFF00D9FF)
    val FridaySoft = Color(0xFFA6F4FF)
    val JarvisGold = Color(0xFFFFB820)
    val JarvisSoft = Color(0xFFFFE7A3)
    val UltronCrimson = Color(0xFFFF314F)
    val UltronSlate = Color(0xFFCBD5E1)

    // Semantic system states
    val Success = Color(0xFF16E0A3)
    val Warning = Color(0xFFFFC233)
    val Danger = Color(0xFFFF3B5C)
    val NeuralViolet = Color(0xFFA78BFA)

    fun accentFor(core: CoreAgentId): Color = when (core) {
        CoreAgentId.ROSE -> RosePrimary
        CoreAgentId.FRIDAY -> FridayCyan
        CoreAgentId.JARVIS -> JarvisGold
        CoreAgentId.ULTRON -> UltronCrimson
    }

    fun secondaryFor(core: CoreAgentId): Color = when (core) {
        CoreAgentId.ROSE -> RoseSoft
        CoreAgentId.FRIDAY -> FridaySoft
        CoreAgentId.JARVIS -> JarvisSoft
        CoreAgentId.ULTRON -> UltronSlate
    }

    fun stateColor(state: AgentRuntimeState): Color = when (state) {
        AgentRuntimeState.IDLE -> Color(0xFF566580)
        AgentRuntimeState.THINKING -> JarvisGold
        AgentRuntimeState.EXECUTING -> FridayCyan
        AgentRuntimeState.WAITING -> NeuralViolet
        AgentRuntimeState.ERROR -> UltronCrimson
        AgentRuntimeState.DONE -> Success
    }
}

object RoseSpacing {
    val xxs = 2.dp
    val xs = 4.dp
    val sm = 8.dp
    val md = 12.dp
    val lg = 16.dp
    val xl = 20.dp
    val xxl = 28.dp
    val dockReserve = 86.dp
}

object RoseRadii {
    val xs = 8.dp
    val sm = 12.dp
    val md = 16.dp
    val lg = 20.dp
    val xl = 26.dp
    val pill = 999.dp
}

object RoseMotion {
    const val FastMs = 160
    const val StandardMs = 260
    const val SpatialMs = 420
    const val AccentTransitionMs = 520

    val EaseOutExpo = CubicBezierEasing(0.16f, 1f, 0.3f, 1f)
    val EaseInOutStandard = CubicBezierEasing(0.2f, 0f, 0f, 1f)

    fun <T> snappySpring() = spring<T>(
        dampingRatio = 0.78f,
        stiffness = Spring.StiffnessMediumLow
    )

    fun <T> spatialSpring() = spring<T>(
        dampingRatio = 0.72f,
        stiffness = 210f
    )
}

val RoseTypography = Typography(
    displayLarge = TextStyle(
        fontFamily = FontFamily.Monospace,
        fontWeight = FontWeight.Thin,
        fontSize = 64.sp,
        lineHeight = 68.sp,
        letterSpacing = 3.sp,
        fontFeatureSettings = "tnum"
    ),
    displaySmall = TextStyle(
        fontFamily = FontFamily.Monospace,
        fontWeight = FontWeight.Light,
        fontSize = 36.sp,
        lineHeight = 40.sp,
        letterSpacing = 2.sp,
        fontFeatureSettings = "tnum"
    ),
    headlineMedium = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Bold,
        fontSize = 20.sp,
        lineHeight = 26.sp,
        letterSpacing = 1.4.sp
    ),
    headlineSmall = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Bold,
        fontSize = 16.sp,
        lineHeight = 22.sp,
        letterSpacing = 1.2.sp
    ),
    titleMedium = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.SemiBold,
        fontSize = 14.sp,
        lineHeight = 20.sp,
        letterSpacing = 0.2.sp
    ),
    titleSmall = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.SemiBold,
        fontSize = 12.5.sp,
        lineHeight = 18.sp,
        letterSpacing = 0.3.sp
    ),
    bodyLarge = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Normal,
        fontSize = 13.5.sp,
        lineHeight = 20.sp
    ),
    bodyMedium = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Normal,
        fontSize = 12.5.sp,
        lineHeight = 18.sp
    ),
    bodySmall = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Normal,
        fontSize = 11.sp,
        lineHeight = 16.sp
    ),
    labelLarge = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.SemiBold,
        fontSize = 11.5.sp,
        lineHeight = 15.sp,
        letterSpacing = 0.4.sp
    ),
    labelMedium = TextStyle(
        fontFamily = FontFamily.Monospace,
        fontWeight = FontWeight.Bold,
        fontSize = 10.sp,
        lineHeight = 13.sp,
        letterSpacing = 1.1.sp,
        fontFeatureSettings = "tnum"
    ),
    labelSmall = TextStyle(
        fontFamily = FontFamily.Monospace,
        fontWeight = FontWeight.Medium,
        fontSize = 9.5.sp,
        lineHeight = 12.sp,
        letterSpacing = 0.7.sp,
        fontFeatureSettings = "tnum"
    )
)

val RoseShapes = Shapes(
    extraSmall = RoundedCornerShape(RoseRadii.xs),
    small = RoundedCornerShape(RoseRadii.sm),
    medium = RoundedCornerShape(RoseRadii.md),
    large = RoundedCornerShape(RoseRadii.lg),
    extraLarge = RoundedCornerShape(RoseRadii.xl)
)

/**
 * Ambient reduced-motion preference derived from Android's system animator scale.
 */
val LocalReducedMotion = staticCompositionLocalOf { false }

@Composable
fun rememberSystemReducedMotion(): Boolean {
    val context = LocalContext.current
    return remember(context) {
        runCatching {
            val scale = Settings.Global.getFloat(
                context.contentResolver,
                Settings.Global.ANIMATOR_DURATION_SCALE,
                1f
            )
            scale <= 0.05f
        }.getOrDefault(false)
    }
}

private val RoseDarkScheme = darkColorScheme(
    primary = RoseColors.RosePrimary,
    secondary = RoseColors.FridayCyan,
    tertiary = RoseColors.JarvisGold,
    background = RoseColors.Void,
    surface = RoseColors.Space,
    surfaceVariant = RoseColors.Surface2,
    outline = RoseColors.GlassBorder,
    outlineVariant = RoseColors.GlassBorderStrong,
    onPrimary = Color.White,
    onSecondary = Color(0xFF021319),
    onTertiary = Color(0xFF1A1000),
    onBackground = RoseColors.TextPrimary,
    onSurface = RoseColors.TextPrimary,
    onSurfaceVariant = RoseColors.TextSecondary,
    error = RoseColors.UltronCrimson
)

@Composable
fun RoseTheme(
    forceReducedMotion: Boolean? = null,
    content: @Composable () -> Unit
) {
    val sysReduced = rememberSystemReducedMotion()
    val reduced = forceReducedMotion ?: sysReduced
    CompositionLocalProvider(LocalReducedMotion provides reduced) {
        MaterialTheme(
            colorScheme = RoseDarkScheme,
            typography = RoseTypography,
            shapes = RoseShapes,
            content = content
        )
    }
}
