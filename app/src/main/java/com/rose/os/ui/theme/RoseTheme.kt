package com.rose.os.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import com.rose.os.core.agents.AgentRuntimeState
import com.rose.os.core.agents.CoreAgentId

object RoseColors {
    val Void = Color(0xFF05070D)
    val Space = Color(0xFF0A0F1C)
    val Glass = Color(0xCC0E1628)
    val GlassBorder = Color(0x337A90C2)
    val TextPrimary = Color(0xFFF3F6FF)
    val TextMuted = Color(0xFF91A0C0)

    val RosePrimary = Color(0xFFFF4D8D)
    val RoseSoft = Color(0xFFFFB3C6)
    val FridayCyan = Color(0xFF00E5FF)
    val FridaySoft = Color(0xFF7CFFFF)
    val JarvisGold = Color(0xFFFFB300)
    val JarvisSoft = Color(0xFFFFE082)
    val UltronCrimson = Color(0xFFFF2E4C)
    val UltronSlate = Color(0xFFB0BEC5)

    val Success = Color(0xFF34D399)
    val Warning = Color(0xFFFBBF24)
    val Danger = Color(0xFFFF4D6D)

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
        AgentRuntimeState.THINKING -> Color(0xFFFFB300)
        AgentRuntimeState.EXECUTING -> Color(0xFF00E5FF)
        AgentRuntimeState.WAITING -> Color(0xFFA78BFA)
        AgentRuntimeState.ERROR -> Color(0xFFFF2E4C)
        AgentRuntimeState.DONE -> Color(0xFF34D399)
    }
}

private val RoseDarkScheme = darkColorScheme(
    primary = RoseColors.RosePrimary,
    secondary = RoseColors.FridayCyan,
    tertiary = RoseColors.JarvisGold,
    background = RoseColors.Void,
    surface = RoseColors.Space,
    onPrimary = Color.White,
    onSecondary = Color(0xFF03131A),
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
