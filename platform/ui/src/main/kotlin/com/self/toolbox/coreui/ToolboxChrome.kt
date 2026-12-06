package com.self.toolbox.coreui

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.GridView
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.SwitchColors
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp

/**
 * Standard top-left plugin rail trigger shared across all Toolbox plugins.
 */
@Composable
fun ToolboxSwitcherButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    showDot: Boolean = false,
) {
    ToolboxHeaderIconButton(
        icon = Icons.Rounded.GridView,
        contentDescription = "切换插件",
        onClick = onClick,
        modifier = modifier,
        showDot = showDot,
    )
}

/**
 * Standard top-right plugin settings button shared across all Toolbox plugins.
 */
@Composable
fun ToolboxSettingsButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    showDot: Boolean = false,
) {
    ToolboxHeaderIconButton(
        icon = Icons.Rounded.Settings,
        contentDescription = "插件设置",
        onClick = onClick,
        modifier = modifier,
        showDot = showDot,
    )
}

/**
 * Unified 38dp square-rounded header action trigger used across Toolbox shell & plugins.
 */
@Composable
fun ToolboxHeaderIconButton(
    icon: ImageVector,
    contentDescription: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    showDot: Boolean = false,
) {
    val ext = ToolboxTheme.colors
    val shape = RoundedCornerShape(10.dp)
    Surface(
        shape = shape,
        color = ext.surfaceSubtle,
        border = BorderStroke(0.5.dp, ext.border),
        shadowElevation = 0.dp,
        tonalElevation = 0.dp,
        modifier = modifier
            .size(38.dp)
            .clip(shape)
            .clickable(onClick = onClick),
    ) {
        Box(contentAlignment = Alignment.Center) {
            Icon(
                imageVector = icon,
                contentDescription = contentDescription,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(19.dp),
            )
            if (showDot) {
                Box(
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .offset(x = (-6).dp, y = 6.dp)
                        .size(7.dp)
                        .clip(CircleShape)
                        .background(ext.warm),
                )
            }
        }
    }
}

/**
 * Calm editorial top bar with built-in left rail switcher button for Toolbox plugins.
 */
@Composable
fun ToolboxPluginTopBar(
    title: String,
    subtitle: String? = null,
    onOpenSwitcher: () -> Unit,
    highlightSubtitle: Boolean = false,
    actions: @Composable RowScope.() -> Unit = {},
) {
    val ext = ToolboxTheme.colors
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = 14.dp, end = 12.dp, top = 14.dp, bottom = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        ToolboxSwitcherButton(onClick = onOpenSwitcher)
        Spacer(Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.headlineMedium,
                color = MaterialTheme.colorScheme.onBackground,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (!subtitle.isNullOrBlank()) {
                Spacer(Modifier.height(2.dp))
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    fontWeight = if (highlightSubtitle) FontWeight.SemiBold else FontWeight.Normal,
                    color = if (highlightSubtitle) {
                        ext.warning
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    },
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        actions()
    }
}

/**
 * Reusable flat, hairline-bordered settings section card matching Toolbox's Warm Studio visual language.
 */
@Composable
fun ToolboxSettingsGroup(
    title: String,
    caption: String? = null,
    content: @Composable () -> Unit,
) {
    val ext = ToolboxTheme.colors
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Column(modifier = Modifier.padding(horizontal = 4.dp)) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.onBackground,
            )
            if (!caption.isNullOrBlank()) {
                Spacer(Modifier.height(2.dp))
                Text(
                    text = caption,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        Surface(
            shape = RoundedCornerShape(14.dp),
            color = MaterialTheme.colorScheme.surface,
            border = BorderStroke(0.5.dp, ext.border),
            shadowElevation = 0.dp,
            tonalElevation = 0.dp,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Column(modifier = Modifier.fillMaxWidth()) {
                content()
            }
        }
    }
}

/**
 * Warm Studio segmented control with a single GPU-translated sliding pill.
 * Uses graphicsLayer translationX on one pill behind labels to avoid color crossfade or shadow snap artifacts.
 */
@Composable
fun ToolboxSegmentedBar(
    items: List<String>,
    selectedIndex: Int,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    if (items.isEmpty()) return
    val ext = ToolboxTheme.colors
    val colors = MaterialTheme.colorScheme
    val count = items.size
    val clampedIndex = selectedIndex.coerceIn(0, count - 1)
    val animatedIndex by animateFloatAsState(
        targetValue = clampedIndex.toFloat(),
        animationSpec = spring(
            dampingRatio = 0.86f,
            stiffness = Spring.StiffnessMedium,
        ),
        label = "toolboxSegmentPillIndex",
    )
    val layoutDirection = LocalLayoutDirection.current
    val trackShape = RoundedCornerShape(11.dp)
    val pillShape = RoundedCornerShape(8.dp)

    Box(
        modifier = modifier
            .height(38.dp)
            .clip(trackShape)
            .background(ext.segmentTrack)
            .border(0.5.dp, ext.border, trackShape)
            .padding(3.dp),
    ) {
        BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
            val segmentWidthDp = maxWidth / count
            val segmentWidthPx = constraints.maxWidth.toFloat() / count

            Box(
                modifier = Modifier
                    .width(segmentWidthDp)
                    .fillMaxHeight()
                    .graphicsLayer {
                        val rawOffset = animatedIndex * segmentWidthPx
                        translationX = if (layoutDirection == LayoutDirection.Rtl) -rawOffset else rawOffset
                    }
                    .clip(pillShape)
                    .background(ext.segmentActive)
                    .border(0.5.dp, ext.controlBorder, pillShape),
            )

            Row(modifier = Modifier.fillMaxSize()) {
                items.forEachIndexed { index, label ->
                    val isSelected = index == clampedIndex
                    val textColor by animateColorAsState(
                        targetValue = if (isSelected) colors.onSurface else colors.onSurfaceVariant,
                        animationSpec = tween(durationMillis = 150),
                        label = "toolboxSegmentLabelColor",
                    )
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxHeight()
                            .clip(pillShape)
                            .semantics {
                                role = Role.Tab
                                selected = isSelected
                            }
                            .clickable(
                                interactionSource = remember { MutableInteractionSource() },
                                indication = null,
                                onClick = { if (!isSelected) onSelect(index) },
                            ),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            text = label,
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Medium,
                            color = textColor,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.padding(horizontal = 6.dp),
                        )
                    }
                }
            }
        }
    }
}

/**
 * High-contrast Warm Studio Switch colors tailored for monochrome ink primary buttons.
 */
@Composable
fun toolboxSwitchColors(): SwitchColors {
    val colors = MaterialTheme.colorScheme
    val ext = ToolboxTheme.colors
    val isDark = colors.background.luminance() < 0.5f
    return SwitchDefaults.colors(
        checkedThumbColor = colors.onPrimary,
        checkedTrackColor = colors.primary,
        checkedBorderColor = Color.Transparent,
        uncheckedThumbColor = if (isDark) colors.onSurfaceVariant else colors.surface,
        uncheckedTrackColor = if (isDark) colors.surfaceVariant else ext.segmentTrack,
        uncheckedBorderColor = ext.borderStrong,
    )
}
