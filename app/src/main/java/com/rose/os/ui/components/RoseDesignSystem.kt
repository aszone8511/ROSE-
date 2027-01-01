package com.rose.os.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.rose.os.core.ui.InlineSegment
import com.rose.os.core.ui.MarkdownBlock
import com.rose.os.core.ui.RoseMarkdownParser
import com.rose.os.ui.theme.LocalReducedMotion
import com.rose.os.ui.theme.RoseColors
import com.rose.os.ui.theme.RoseMotion
import com.rose.os.ui.theme.RoseRadii
import kotlinx.coroutines.delay

enum class RoseButtonVariant {
    PRIMARY,
    TONAL,
    OUTLINE,
    DANGER,
    GHOST
}

@Composable
fun RoseActionButton(
    label: String,
    accent: Color,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    icon: ImageVector? = null,
    variant: RoseButtonVariant = RoseButtonVariant.TONAL,
    enabled: Boolean = true,
    compact: Boolean = false
) {
    val reducedMotion = LocalReducedMotion.current
    val haptic = LocalHapticFeedback.current
    val interactionSource = remember { MutableInteractionSource() }
    val pressed by interactionSource.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (pressed && enabled && !reducedMotion) 0.95f else 1f,
        animationSpec = RoseMotion.snappySpring(),
        label = "btn-press"
    )
    val effectiveAccent = if (variant == RoseButtonVariant.DANGER) RoseColors.UltronCrimson else accent
    val bgColor = when {
        !enabled -> RoseColors.Surface1.copy(alpha = 0.6f)
        variant == RoseButtonVariant.PRIMARY -> effectiveAccent
        variant == RoseButtonVariant.TONAL || variant == RoseButtonVariant.DANGER -> effectiveAccent.copy(alpha = 0.18f)
        variant == RoseButtonVariant.OUTLINE -> RoseColors.Void.copy(alpha = 0.55f)
        else -> Color.Transparent
    }
    val borderColor = when {
        !enabled -> RoseColors.GlassBorder.copy(alpha = 0.45f)
        variant == RoseButtonVariant.PRIMARY -> effectiveAccent.copy(alpha = 0.9f)
        variant == RoseButtonVariant.GHOST -> Color.Transparent
        else -> effectiveAccent.copy(alpha = 0.62f)
    }
    val fgColor = when {
        !enabled -> RoseColors.TextDim
        variant == RoseButtonVariant.PRIMARY -> if (effectiveAccent == RoseColors.FridayCyan || effectiveAccent == RoseColors.JarvisGold || effectiveAccent == RoseColors.Success) Color(0xFF031018) else Color.White
        variant == RoseButtonVariant.OUTLINE -> effectiveAccent
        variant == RoseButtonVariant.GHOST -> RoseColors.TextSecondary
        else -> RoseColors.TextPrimary
    }
    val shape = RoundedCornerShape(if (compact) 11.dp else 13.dp)

    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Center,
        modifier = modifier
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
            }
            .clip(shape)
            .background(bgColor)
            .border(0.9.dp, borderColor, shape)
            .clickable(
                interactionSource = interactionSource,
                indication = null,
                enabled = enabled
            ) {
                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                onClick()
            }
            .padding(
                horizontal = if (compact) 9.dp else 12.dp,
                vertical = if (compact) 5.dp else 8.dp
            )
    ) {
        if (icon != null) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = fgColor,
                modifier = Modifier.size(if (compact) 13.dp else 15.dp)
            )
            if (label.isNotEmpty()) Spacer(Modifier.width(5.dp))
        }
        if (label.isNotEmpty()) {
            Text(
                text = label,
                color = fgColor,
                style = MaterialTheme.typography.labelLarge.copy(
                    fontSize = if (compact) 10.5.sp else 11.5.sp
                ),
                maxLines = 1,
                softWrap = false,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
fun RoseChip(
    label: String,
    selected: Boolean,
    accent: Color,
    modifier: Modifier = Modifier,
    icon: ImageVector? = null,
    onClick: () -> Unit
) {
    val reducedMotion = LocalReducedMotion.current
    val haptic = LocalHapticFeedback.current
    val animSpec = tween<Color>(if (reducedMotion) 0 else RoseMotion.FastMs)
    val bg by animateColorAsState(
        if (selected) accent.copy(alpha = 0.24f) else RoseColors.Surface1.copy(alpha = 0.85f),
        animSpec,
        label = "chip-bg"
    )
    val border by animateColorAsState(
        if (selected) accent.copy(alpha = 0.9f) else RoseColors.GlassBorder,
        animSpec,
        label = "chip-border"
    )
    val fg by animateColorAsState(
        if (selected) Color.White else RoseColors.TextMuted,
        animSpec,
        label = "chip-fg"
    )
    val shape = RoundedCornerShape(RoseRadii.pill)

    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
        modifier = modifier
            .clip(shape)
            .background(bg)
            .border(0.85.dp, border, shape)
            .clickable {
                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                onClick()
            }
            .padding(horizontal = 11.dp, vertical = 6.dp)
    ) {
        if (icon != null) {
            Icon(icon, contentDescription = null, tint = if (selected) accent else fg, modifier = Modifier.size(13.dp))
        }
        Text(
            text = label,
            color = fg,
            style = MaterialTheme.typography.labelLarge.copy(
                fontSize = 10.5.sp,
                fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium
            ),
            maxLines = 1,
            softWrap = false,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
fun <T> RoseSegmentedBar(
    items: List<T>,
    selectedItem: T,
    labelFor: (T) -> String,
    accentFor: (T) -> Color,
    onSelect: (T) -> Unit,
    modifier: Modifier = Modifier
) {
    val reducedMotion = LocalReducedMotion.current
    val haptic = LocalHapticFeedback.current
    val containerShape = RoundedCornerShape(16.dp)

    Row(
        modifier = modifier
            .fillMaxWidth()
            .clip(containerShape)
            .background(RoseColors.Void.copy(alpha = 0.72f))
            .border(0.85.dp, RoseColors.GlassBorder, containerShape)
            .padding(3.dp),
        horizontalArrangement = Arrangement.spacedBy(3.dp)
    ) {
        items.forEach { item ->
            val sel = item == selectedItem
            val accent = accentFor(item)
            val animSpec = tween<Color>(if (reducedMotion) 0 else RoseMotion.StandardMs)
            val bg by animateColorAsState(if (sel) accent.copy(alpha = 0.24f) else Color.Transparent, animSpec, label = "seg-bg")
            val stroke by animateColorAsState(if (sel) accent.copy(alpha = 0.85f) else Color.Transparent, animSpec, label = "seg-bd")
            val fg by animateColorAsState(if (sel) Color.White else RoseColors.TextMuted, animSpec, label = "seg-fg")
            val itemShape = RoundedCornerShape(12.dp)

            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .weight(1f)
                    .clip(itemShape)
                    .background(bg)
                    .border(0.85.dp, stroke, itemShape)
                    .clickable {
                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        onSelect(item)
                    }
                    .padding(vertical = 8.dp, horizontal = 4.dp)
            ) {
                Text(
                    text = labelFor(item),
                    color = fg,
                    style = MaterialTheme.typography.labelLarge.copy(
                        fontSize = 11.sp,
                        fontWeight = if (sel) FontWeight.Bold else FontWeight.Medium
                    ),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    textAlign = TextAlign.Center
                )
            }
        }
    }
}

@Composable
fun RoseSectionHeader(
    title: String,
    accent: Color,
    modifier: Modifier = Modifier,
    eyebrow: String? = null,
    trailing: @Composable (() -> Unit)? = null
) {
    Row(
        modifier = modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(1.dp)) {
            if (!eyebrow.isNullOrBlank()) {
                Text(
                    text = eyebrow.uppercase(),
                    color = accent,
                    style = MaterialTheme.typography.labelSmall.copy(letterSpacing = 1.6.sp)
                )
            }
            Text(
                text = title,
                color = RoseColors.TextPrimary,
                style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold)
            )
        }
        trailing?.invoke()
    }
}

@Composable
fun RoseKpiTile(
    value: String,
    label: String,
    accent: Color,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(14.dp))
            .background(RoseColors.Surface1.copy(alpha = 0.88f))
            .border(0.8.dp, accent.copy(alpha = 0.34f), RoundedCornerShape(14.dp))
            .padding(horizontal = 10.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
            Box(
                modifier = Modifier
                    .size(5.dp)
                    .clip(CircleShape)
                    .background(accent)
            )
            Text(
                text = value,
                color = RoseColors.TextPrimary,
                style = MaterialTheme.typography.titleMedium.copy(
                    fontFamily = FontFamily.Monospace,
                    fontFeatureSettings = "tnum",
                    fontWeight = FontWeight.Bold
                ),
                maxLines = 1
            )
        }
        Text(
            text = label.uppercase(),
            color = RoseColors.TextMuted,
            style = MaterialTheme.typography.labelSmall.copy(fontSize = 8.5.sp, letterSpacing = 0.9.sp),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
fun RoseEmptyState(
    icon: ImageVector,
    title: String,
    subtitle: String,
    accent: Color,
    modifier: Modifier = Modifier,
    actionLabel: String? = null,
    onAction: (() -> Unit)? = null
) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 18.dp, vertical = 20.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier
                .size(48.dp)
                .clip(CircleShape)
                .background(accent.copy(alpha = 0.14f))
                .border(1.dp, accent.copy(alpha = 0.45f), CircleShape)
        ) {
            Icon(icon, contentDescription = null, tint = accent, modifier = Modifier.size(22.dp))
        }
        Text(title, color = RoseColors.TextPrimary, style = MaterialTheme.typography.titleMedium, textAlign = TextAlign.Center)
        Text(subtitle, color = RoseColors.TextMuted, style = MaterialTheme.typography.bodySmall, textAlign = TextAlign.Center)
        if (!actionLabel.isNullOrBlank() && onAction != null) {
            Spacer(Modifier.height(2.dp))
            RoseActionButton(actionLabel, accent, onClick = onAction, variant = RoseButtonVariant.TONAL)
        }
    }
}

@Composable
fun RoseCollapsibleCard(
    title: String,
    accent: Color,
    expanded: Boolean,
    onToggle: () -> Unit,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    trailingBadge: @Composable (() -> Unit)? = null,
    showBrackets: Boolean = false,
    cornerRadius: Dp = 18.dp,
    content: @Composable ColumnScope.() -> Unit
) {
    val reducedMotion = LocalReducedMotion.current
    val rotation by animateFloatAsState(
        targetValue = if (expanded) 180f else 0f,
        animationSpec = tween(if (reducedMotion) 0 else RoseMotion.StandardMs, easing = RoseMotion.EaseOutExpo),
        label = "chevron"
    )
    GlassCard(accent = accent, cornerRadius = cornerRadius, showBrackets = showBrackets, modifier = modifier.fillMaxWidth()) {
        Column(modifier = Modifier.fillMaxWidth()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { onToggle() }
                    .padding(horizontal = 14.dp, vertical = 12.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f).padding(end = 8.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(title, color = accent, style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold, letterSpacing = 0.8.sp))
                    if (!subtitle.isNullOrBlank()) {
                        Text(subtitle, color = RoseColors.TextMuted, style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                    trailingBadge?.invoke()
                    Icon(
                        imageVector = Icons.Rounded.ExpandMore,
                        contentDescription = if (expanded) "Collapse" else "Expand",
                        tint = RoseColors.TextMuted,
                        modifier = Modifier.size(18.dp).rotate(rotation)
                    )
                }
            }
            AnimatedVisibility(
                visible = expanded,
                enter = if (reducedMotion) fadeIn(tween(0)) else fadeIn(tween(RoseMotion.FastMs)) + expandVertically(tween(RoseMotion.StandardMs)),
                exit = if (reducedMotion) fadeOut(tween(0)) else fadeOut(tween(RoseMotion.FastMs)) + shrinkVertically(tween(RoseMotion.StandardMs))
            ) {
                Column(
                    modifier = Modifier.fillMaxWidth().padding(start = 14.dp, end = 14.dp, bottom = 14.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                    content = content
                )
            }
        }
    }
}

/**
 * Rich, zero-dependency Markdown renderer with optional gentle reveal animation and
 * copyable fenced code blocks. Respects reduced-motion accessibility settings.
 */
@Composable
fun RoseMarkdownText(
    fullText: String,
    animate: Boolean,
    accent: Color,
    modifier: Modifier = Modifier,
    textColor: Color = RoseColors.TextPrimary,
    onCopyCode: ((String) -> Unit)? = null
) {
    val reducedMotion = LocalReducedMotion.current
    val shouldAnimate = animate && !reducedMotion
    var visibleChars by remember(fullText, shouldAnimate) {
        mutableIntStateOf(if (shouldAnimate) 0 else fullText.length)
    }
    LaunchedEffect(fullText, shouldAnimate) {
        if (!shouldAnimate) {
            visibleChars = fullText.length
            return@LaunchedEffect
        }
        val step = (fullText.length / 40).coerceAtLeast(4)
        while (visibleChars < fullText.length) {
            visibleChars = (visibleChars + step).coerceAtMost(fullText.length)
            delay(16)
        }
    }
    val blocks = remember(visibleChars, fullText) {
        RoseMarkdownParser.parseBlocks(fullText.take(visibleChars))
    }
    Column(modifier = modifier, verticalArrangement = Arrangement.spacedBy(6.dp)) {
        blocks.forEach { block ->
            when (block) {
                is MarkdownBlock.Heading -> {
                    val style = when (block.level) {
                        1 -> MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold)
                        2 -> MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold)
                        else -> MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.SemiBold)
                    }
                    Text(
                        text = buildInlineAnnotated(block.text, accent),
                        color = accent.copy(alpha = 0.95f),
                        style = style
                    )
                }
                is MarkdownBlock.Paragraph -> {
                    Text(
                        text = buildInlineAnnotated(block.text, accent),
                        color = textColor,
                        style = MaterialTheme.typography.bodyLarge.copy(fontSize = 13.sp, lineHeight = 19.sp)
                    )
                }
                is MarkdownBlock.Bullet -> {
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.Top) {
                        Text(
                            text = block.marker,
                            color = accent,
                            style = MaterialTheme.typography.bodyLarge.copy(fontSize = 12.5.sp, fontWeight = FontWeight.Bold)
                        )
                        Text(
                            text = buildInlineAnnotated(block.text, accent),
                            color = textColor,
                            style = MaterialTheme.typography.bodyLarge.copy(fontSize = 13.sp, lineHeight = 19.sp),
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
                is MarkdownBlock.CodeBlock -> {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .background(Color(0xFF04070F))
                            .border(0.8.dp, accent.copy(alpha = 0.35f), RoundedCornerShape(12.dp))
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .background(RoseColors.Surface2.copy(alpha = 0.72f))
                                .padding(horizontal = 10.dp, vertical = 5.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = block.language.ifBlank { "code" }.uppercase(),
                                color = accent,
                                style = MaterialTheme.typography.labelSmall
                            )
                            if (onCopyCode != null && visibleChars >= fullText.length) {
                                Icon(
                                    imageVector = Icons.Rounded.ContentCopy,
                                    contentDescription = "Copy code",
                                    tint = RoseColors.TextMuted,
                                    modifier = Modifier
                                        .size(14.dp)
                                        .clickable { onCopyCode(block.code) }
                                )
                            }
                        }
                        Text(
                            text = block.code,
                            color = Color(0xFFDDE7FA),
                            fontFamily = FontFamily.Monospace,
                            fontSize = 11.sp,
                            lineHeight = 16.sp,
                            modifier = Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState())
                                .padding(10.dp)
                        )
                    }
                }
            }
        }
    }
}

private fun buildInlineAnnotated(text: String, accent: Color): AnnotatedString {
    val segments = RoseMarkdownParser.parseInline(text)
    return buildAnnotatedString {
        segments.forEach { seg ->
            when (seg) {
                is InlineSegment.Plain -> append(seg.text)
                is InlineSegment.Bold -> {
                    pushStyle(SpanStyle(fontWeight = FontWeight.Bold, color = RoseColors.TextPrimary))
                    append(seg.text)
                    pop()
                }
                is InlineSegment.Italic -> {
                    pushStyle(SpanStyle(fontStyle = FontStyle.Italic, color = RoseColors.TextSecondary))
                    append(seg.text)
                    pop()
                }
                is InlineSegment.Code -> {
                    pushStyle(
                        SpanStyle(
                            fontFamily = FontFamily.Monospace,
                            fontSize = 11.8.sp,
                            color = accent,
                            background = RoseColors.Surface2.copy(alpha = 0.85f)
                        )
                    )
                    append(" ${seg.text} ")
                    pop()
                }
            }
        }
    }
}
