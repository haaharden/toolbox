package com.self.phonetodo.ui.components

import android.os.Build
import android.view.HapticFeedbackConstants
import android.view.View
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp

/**
 * Apple-grade spring curves for Phone ToDo.
 */
object TodoMotion {
    val SpringSnappy = spring<Float>(dampingRatio = 0.84f, stiffness = 540f)
    val SpringSmooth = spring<Float>(dampingRatio = 0.78f, stiffness = 360f)
    val SpringBouncy = spring<Float>(dampingRatio = 0.62f, stiffness = 420f)
    val SpringDpSnappy = spring<Dp>(dampingRatio = 0.82f, stiffness = 480f)
    val SpringOffsetPage = spring<IntOffset>(dampingRatio = 0.88f, stiffness = 420f)
    val SpringSizeSmooth = spring<IntSize>(dampingRatio = 0.82f, stiffness = 380f)
}

/**
 * Crisp X-axis linear motor haptics tuned for flagship Android devices (Xiaomi 13 Ultra).
 */
object TodoHaptics {
    fun tick(view: View) {
        view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
    }

    fun tap(view: View) {
        val code = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) {
            HapticFeedbackConstants.TEXT_HANDLE_MOVE
        } else {
            HapticFeedbackConstants.KEYBOARD_TAP
        }
        view.performHapticFeedback(code)
    }

    fun confirm(view: View) {
        val code = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            HapticFeedbackConstants.CONFIRM
        } else {
            HapticFeedbackConstants.CONTEXT_CLICK
        }
        view.performHapticFeedback(code)
    }

    fun reject(view: View) {
        val code = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            HapticFeedbackConstants.REJECT
        } else {
            HapticFeedbackConstants.LONG_PRESS
        }
        view.performHapticFeedback(code)
    }
}

/**
 * Tactile spring press modifier replacing harsh gray ripples with physical scale bounce + linear motor click.
 */
fun Modifier.applePress(
    enabled: Boolean = true,
    scaleDown: Float = 0.965f,
    hapticTick: Boolean = true,
    onClick: () -> Unit,
): Modifier = composed {
    val view = LocalView.current
    val interactionSource = remember { MutableInteractionSource() }
    val pressed by interactionSource.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (pressed && enabled) scaleDown else 1f,
        animationSpec = TodoMotion.SpringSnappy,
        label = "todoApplePress",
    )
    this
        .graphicsLayer {
            scaleX = scale
            scaleY = scale
        }
        .clickable(
            interactionSource = interactionSource,
            indication = null,
            enabled = enabled,
            onClick = {
                if (hapticTick) TodoHaptics.tap(view)
                onClick()
            },
        )
}

/**
 * Things 3 × Apple Reminders completion checkbox:
 * spring pop scale, smooth color fill, animated checkmark path stroke, and crisp CONFIRM haptic.
 */
@Composable
fun AnimatedTodoCheckbox(
    checked: Boolean,
    checkedFillColor: Color,
    checkmarkColor: Color,
    uncheckedBorderColor: Color,
    onToggle: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val view = LocalView.current
    val interactionSource = remember { MutableInteractionSource() }
    val pressed by interactionSource.collectIsPressedAsState()

    val checkProgress by animateFloatAsState(
        targetValue = if (checked) 1f else 0f,
        animationSpec = TodoMotion.SpringBouncy,
        label = "checkProgress",
    )
    val pressScale by animateFloatAsState(
        targetValue = if (pressed) 0.86f else 1f,
        animationSpec = TodoMotion.SpringSnappy,
        label = "checkPressScale",
    )
    val ringColor by animateColorAsState(
        targetValue = if (checked) checkedFillColor else uncheckedBorderColor,
        animationSpec = tween(180),
        label = "checkRingColor",
    )

    Box(
        modifier = modifier
            .size(24.dp)
            .graphicsLayer {
                val pop = 1f + 0.12f * kotlin.math.sin(checkProgress.coerceIn(0f, 1f) * Math.PI).toFloat()
                scaleX = pressScale * pop
                scaleY = pressScale * pop
            }
            .clickable(
                interactionSource = interactionSource,
                indication = null,
                onClick = {
                    if (!checked) TodoHaptics.confirm(view) else TodoHaptics.tick(view)
                    onToggle()
                },
            ),
        contentAlignment = Alignment.Center,
    ) {
        Canvas(modifier = Modifier.size(22.dp)) {
            val radius = size.minDimension / 2f
            val strokePx = 1.7.dp.toPx()

            // Outer ring
            drawCircle(
                color = ringColor,
                radius = radius - strokePx / 2f,
                style = Stroke(width = strokePx),
            )

            // Filled circle scaling from center
            val fillScale = checkProgress.coerceIn(0f, 1f)
            if (fillScale > 0.02f) {
                drawCircle(
                    color = checkedFillColor,
                    radius = radius * fillScale,
                )
            }

            // Smooth progressive checkmark stroke
            if (fillScale > 0.15f) {
                val t = ((fillScale - 0.15f) / 0.85f).coerceIn(0f, 1f)
                val p1 = Offset(size.width * 0.27f, size.height * 0.52f)
                val p2 = Offset(size.width * 0.44f, size.height * 0.69f)
                val p3 = Offset(size.width * 0.74f, size.height * 0.35f)
                val path = Path().apply {
                    moveTo(p1.x, p1.y)
                    if (t < 0.45f) {
                        val seg = t / 0.45f
                        lineTo(p1.x + (p2.x - p1.x) * seg, p1.y + (p2.y - p1.y) * seg)
                    } else {
                        lineTo(p2.x, p2.y)
                        val seg = ((t - 0.45f) / 0.55f).coerceIn(0f, 1f)
                        lineTo(p2.x + (p3.x - p2.x) * seg, p2.y + (p3.y - p2.y) * seg)
                    }
                }
                drawPath(
                    path = path,
                    color = checkmarkColor,
                    style = Stroke(
                        width = 2.dp.toPx(),
                        cap = StrokeCap.Round,
                        join = StrokeJoin.Round,
                    ),
                )
            }
        }
    }
}
