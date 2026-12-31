package com.rose.os.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import com.rose.os.core.agents.AgentRuntimeState
import com.rose.os.core.agents.CoreAgentId

object RoseColors {
    // True OLED cinema void & obsidian surfaces
    val Void = Color(0xFF020408)
    val Space = Color(0xFF060A13)
    val Obsidian = Color(0xFF0B1120)
    val Glass = Color(0xCC0A101E)
    val GlassElevated = Color(0xE60D1528)
    val GlassBorder = Color(0x28A3B8E8)
    val TextPrimary = Color(0xFFF6F8FF)
    val TextSecondary = Color(0xFFC6D2EC)
    val TextMuted = Color(0xFF7D8CAE)

    // Refined jewel-luminescent core agent signatures
    val RosePrimary = Color(0xFFFF3B7F)
    val RoseSoft = Color(0xFFFFC2DA)
    val FridayCyan = Color(0xFF00D9FF)
    val FridaySoft = Color(0xFFA6F4FF)
    val JarvisGold = Color(0xFFFFB000)
    val JarvisSoft = Color(0xFFFFE7A3)
    val UltronCrimson = Color(0xFFFF2442)
    val UltronSlate = Color(0xFFCBD5E1)

    val Success = Color(0xFF10E5A5)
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
        AgentRuntimeState.IDLE -> Color(0xFF475569)
        AgentRuntimeState.THINKING -> JarvisGold
        AgentRuntimeState.EXECUTING -> FridayCyan
        AgentRuntimeState.WAITING -> NeuralViolet
        AgentRuntimeState.ERROR -> UltronCrimson
        AgentRuntimeState.DONE -> Success
    }
}

private val RoseDarkScheme = darkColorScheme(
    primary = RoseColors.RosePrimary,
    secondary = RoseColors.FridayCyan,
    tertiary = RoseColors.JarvisGold,
    background = RoseColors.Void,
    surface = RoseColors.Space,
    onPrimary = Color.White,
    onSecondary = Color(0xFF021319),
    onBackground = RoseColors.TextPrimary,
    onSurface = RoseColors.TextPrimary,
    error = RoseColors.UltronCrimson
)

@Composable
fun RoseTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = RoseDarkScheme,
        content = content
    )
}
