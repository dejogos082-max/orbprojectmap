package com.example.ui

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.VerticalDivider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.example.ui.theme.OrbeColors
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * Dark iOS Liquid Glass specular rim brush: bright icy-white top edge tapering into a refined
 * cyan-tinted hairline border around dark translucent glass panels.
 */
fun iosLiquidGlassBorder(
    accent: Color = OrbeColors.AccentCyanBright,
    intensity: Float = 1f
): Brush = Brush.verticalGradient(
    colors = listOf(
        Color.White.copy(alpha = (0.34f * intensity).coerceIn(0f, 1f)),
        accent.copy(alpha = (0.28f * intensity).coerceIn(0f, 1f)),
        Color.White.copy(alpha = (0.10f * intensity).coerceIn(0f, 1f))
    )
)

/**
 * Subtle internal top-down specular sheen layered inside dark iOS Liquid Glass containers.
 */
fun iosLiquidGlassSheen(accent: Color = OrbeColors.AccentCyanBright): Brush =
    Brush.verticalGradient(
        colors = listOf(
            Color.White.copy(alpha = 0.085f),
            accent.copy(alpha = 0.035f),
            Color.Transparent
        )
    )

/**
 * Native iOS spring press-scale interaction without Android Material ink ripples.
 */
fun Modifier.iosPressClickable(
    enabled: Boolean = true,
    pressedScale: Float = 0.96f,
    role: Role? = Role.Button,
    onClick: () -> Unit
): Modifier = composed {
    val interactionSource = remember { MutableInteractionSource() }
    val pressed by interactionSource.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (pressed && enabled) pressedScale else 1f,
        animationSpec = spring(
            dampingRatio = Spring.DampingRatioMediumBouncy,
            stiffness = Spring.StiffnessMediumLow
        ),
        label = "iosPressScale"
    )
    this
        .graphicsLayer {
            scaleX = scale
            scaleY = scale
        }
        .alpha(if (enabled) 1f else 0.48f)
        .clickable(
            interactionSource = interactionSource,
            indication = null,
            enabled = enabled,
            role = role,
            onClick = onClick
        )
}

/**
 * Authentic 12-petal rotating iOS Activity Indicator (replaces Android CircularProgressIndicator).
 */
@Composable
fun IosActivityIndicator(
    modifier: Modifier = Modifier,
    size: Dp = 16.dp,
    color: Color = OrbeColors.TextPrimary
) {
    val transition = rememberInfiniteTransition(label = "iosActivity")
    val step by transition.animateFloat(
        initialValue = 0f,
        targetValue = 12f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 900, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "iosActivityStep"
    )
    val activeIndex = step.toInt() % 12

    Canvas(modifier = modifier.size(size)) {
        val cx = this.size.width * 0.5f
        val cy = this.size.height * 0.5f
        val outerR = minOf(cx, cy) * 0.94f
        val innerR = outerR * 0.48f
        val strokeW = (outerR * 0.22f).coerceAtLeast(1.4f)

        for (i in 0 until 12) {
            val angle = (i * 30.0 - 90.0) * (PI / 180.0)
            val dist = (activeIndex - i + 12) % 12
            val alpha = (1f - (dist / 12f) * 0.80f).coerceIn(0.18f, 1f)
            val cosA = cos(angle).toFloat()
            val sinA = sin(angle).toFloat()
            drawLine(
                color = color.copy(alpha = alpha),
                start = Offset(cx + cosA * innerR, cy + sinA * innerR),
                end = Offset(cx + cosA * outerR, cy + sinA * outerR),
                strokeWidth = strokeW,
                cap = StrokeCap.Round
            )
        }
    }
}

/**
 * Sleek iOS Liquid Glass pill progress track (replaces Android LinearProgressIndicator).
 */
@Composable
fun IosSlimProgressBar(
    progress: Float,
    modifier: Modifier = Modifier,
    color: Color = OrbeColors.AccentCyanBright,
    trackColor: Color = Color.White.copy(alpha = 0.13f),
    height: Dp = 4.dp
) {
    val clamped = progress.coerceIn(0f, 1f)
    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(height)
            .clip(CircleShape)
            .background(trackColor)
    ) {
        if (clamped > 0.005f) {
            Box(
                modifier = Modifier
                    .fillMaxHeight()
                    .fillMaxWidth(clamped)
                    .clip(CircleShape)
                    .background(
                        Brush.horizontalGradient(
                            listOf(
                                color.copy(alpha = 0.82f),
                                color
                            )
                        )
                    )
            )
        }
    }
}

/**
 * Authentic Cupertino iOS Slider: slim frosted track, luminous active bar, and crisp elevated
 * white circular thumb with zero Material ripple halo.
 */
@Composable
fun IosCupertinoSlider(
    value: Float,
    onValueChange: (Float) -> Unit,
    modifier: Modifier = Modifier,
    valueRange: ClosedFloatingPointRange<Float> = 0f..1f,
    steps: Int = 0,
    enabled: Boolean = true,
    activeColor: Color = OrbeColors.AccentCyanBright,
    inactiveColor: Color = Color.White.copy(alpha = 0.18f),
    onValueChangeFinished: (() -> Unit)? = null
) {
    val metrics = LocalHudMetrics.current
    val density = LocalDensity.current
    val thumbDiameter = (18.5f * metrics.scaleFactor).coerceIn(15f, 21f).dp
    val sliderHeight = (27f * metrics.scaleFactor).coerceIn(22f, 32f).dp
    val thumbRadiusPx = with(density) { (thumbDiameter / 2).toPx() }
    var trackWidthPx by remember { mutableFloatStateOf(1f) }
    val latestOnChange by rememberUpdatedState(onValueChange)
    val latestOnFinished by rememberUpdatedState(onValueChangeFinished)
    val latestRange by rememberUpdatedState(valueRange)
    val latestSteps by rememberUpdatedState(steps)

    val span = (valueRange.endInclusive - valueRange.start).coerceAtLeast(1e-5f)
    val fraction = ((value - valueRange.start) / span).coerceIn(0f, 1f)

    fun mapPxToValue(xPx: Float): Float {
        val usable = (trackWidthPx - thumbRadiusPx * 2f).coerceAtLeast(1f)
        val rawFrac = ((xPx - thumbRadiusPx) / usable).coerceIn(0f, 1f)
        val steppedFrac = if (latestSteps > 0) {
            val intervals = latestSteps + 1
            (rawFrac * intervals).roundToInt().toFloat() / intervals.toFloat()
        } else {
            rawFrac
        }
        val r = latestRange
        return (r.start + steppedFrac * (r.endInclusive - r.start))
            .coerceIn(r.start, r.endInclusive)
    }

    Box(
        contentAlignment = Alignment.CenterStart,
        modifier = modifier
            .fillMaxWidth()
            .height(sliderHeight)
            .alpha(if (enabled) 1f else 0.45f)
            .onSizeChanged { trackWidthPx = it.width.toFloat().coerceAtLeast(1f) }
            .pointerInput(enabled) {
                if (!enabled) return@pointerInput
                detectTapGestures { offset ->
                    latestOnChange(mapPxToValue(offset.x))
                    latestOnFinished?.invoke()
                }
            }
            .pointerInput(enabled) {
                if (!enabled) return@pointerInput
                detectHorizontalDragGestures(
                    onDragEnd = { latestOnFinished?.invoke() },
                    onDragCancel = { latestOnFinished?.invoke() }
                ) { change, _ ->
                    change.consume()
                    latestOnChange(mapPxToValue(change.position.x))
                }
            }
    ) {
        // Track rail
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = thumbDiameter / 2)
                .height(4.dp)
                .clip(CircleShape)
                .background(inactiveColor)
        ) {
            Box(
                modifier = Modifier
                    .fillMaxHeight()
                    .fillMaxWidth(fraction)
                    .clip(CircleShape)
                    .background(
                        Brush.horizontalGradient(
                            listOf(activeColor.copy(alpha = 0.85f), activeColor)
                        )
                    )
            )
        }

        // Crisp elevated white iOS circular thumb
        val usableDp = with(density) { (trackWidthPx - thumbRadiusPx * 2f).coerceAtLeast(0f).toDp() }
        val thumbOffsetX = usableDp * fraction
        Box(
            modifier = Modifier
                .offset(x = thumbOffsetX)
                .size(thumbDiameter)
                .shadow(elevation = 6.dp, shape = CircleShape, clip = false)
                .clip(CircleShape)
                .background(Color(0xFFFAFBFD))
                .border(0.75.dp, Color.White.copy(alpha = 0.85f), CircleShape)
        )
    }
}

/**
 * Primary iOS Liquid Glass filled capsule button (replaces Android Material Button).
 */
@Composable
fun IosCapsuleButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    containerColor: Color = OrbeColors.AccentGold,
    contentColor: Color = Color(0xFF141008),
    shape: Shape = RoundedCornerShape(14.dp),
    minHeight: Dp = 44.dp,
    contentPadding: PaddingValues = PaddingValues(horizontal = 14.dp, vertical = 9.dp),
    content: @Composable RowScope.() -> Unit
) {
    val bgBrush = Brush.verticalGradient(
        colors = listOf(
            containerColor.copy(alpha = 1f),
            containerColor.copy(alpha = 0.88f)
        )
    )
    Box(
        contentAlignment = Alignment.Center,
        modifier = modifier
            .heightIn(min = minHeight)
            .clip(shape)
            .background(bgBrush)
            .border(
                width = 0.8.dp,
                brush = Brush.verticalGradient(
                    listOf(Color.White.copy(alpha = 0.42f), Color.White.copy(alpha = 0.08f))
                ),
                shape = shape
            )
            .iosPressClickable(enabled = enabled, onClick = onClick)
            .padding(contentPadding)
    ) {
        androidx.compose.runtime.CompositionLocalProvider(
            androidx.compose.material3.LocalContentColor provides contentColor
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.Center,
                content = content
            )
        }
    }
}

/**
 * Frosted dark iOS Liquid Glass secondary button (replaces Android Material OutlinedButton).
 */
@Composable
fun IosGlassButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    accent: Color = OrbeColors.AccentCyanBright,
    containerColor: Color = OrbeColors.IosWidgetTile,
    contentColor: Color = OrbeColors.TextPrimary,
    shape: Shape = RoundedCornerShape(14.dp),
    minHeight: Dp = 44.dp,
    contentPadding: PaddingValues = PaddingValues(horizontal = 12.dp, vertical = 9.dp),
    content: @Composable RowScope.() -> Unit
) {
    Box(
        contentAlignment = Alignment.Center,
        modifier = modifier
            .heightIn(min = minHeight)
            .clip(shape)
            .background(containerColor)
            .background(iosLiquidGlassSheen(accent))
            .border(0.85.dp, iosLiquidGlassBorder(accent, intensity = 0.9f), shape)
            .iosPressClickable(enabled = enabled, onClick = onClick)
            .padding(contentPadding)
    ) {
        androidx.compose.runtime.CompositionLocalProvider(
            androidx.compose.material3.LocalContentColor provides contentColor
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.Center,
                content = content
            )
        }
    }
}

/**
 * Borderless iOS inline action button with tactile scale (replaces Android Material TextButton).
 */
@Composable
fun IosTextActionButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    contentColor: Color = OrbeColors.AccentCyanBright,
    contentPadding: PaddingValues = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
    content: @Composable RowScope.() -> Unit
) {
    Box(
        contentAlignment = Alignment.Center,
        modifier = modifier
            .clip(RoundedCornerShape(10.dp))
            .iosPressClickable(enabled = enabled, pressedScale = 0.94f, onClick = onClick)
            .padding(contentPadding)
    ) {
        androidx.compose.runtime.CompositionLocalProvider(
            androidx.compose.material3.LocalContentColor provides contentColor
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.Center,
                content = content
            )
        }
    }
}

/**
 * Native dark iOS Liquid Glass segmented control with animated sliding glass pill indicator.
 */
@Composable
fun IosSegmentedControl(
    tabs: List<Pair<String, String>>,
    selectedIndex: Int,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier,
    accent: Color = OrbeColors.AccentCyanBright
) {
    if (tabs.isEmpty()) return
    val metrics = LocalHudMetrics.current
    val clampedIndex = selectedIndex.coerceIn(0, tabs.lastIndex)
    val segHeight = metrics.segmentedHeight
    val outerRadius = (metrics.cardCornerRadius + 1.dp)
    val innerRadius = (metrics.cardCornerRadius - 1.dp).coerceAtLeast(6.dp)

    BoxWithConstraints(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(outerRadius))
            .background(Color(0xB8061020))
            .border(0.75.dp, iosLiquidGlassBorder(accent, intensity = 0.65f), RoundedCornerShape(outerRadius))
            .padding(2.dp)
    ) {
        val segmentWidth = maxWidth / tabs.size
        val indicatorOffset by animateDpAsState(
            targetValue = segmentWidth * clampedIndex,
            animationSpec = spring(
                dampingRatio = Spring.DampingRatioNoBouncy,
                stiffness = Spring.StiffnessMedium
            ),
            label = "iosSegmentThumb"
        )

        // Sliding Liquid Glass active pill
        Box(
            modifier = Modifier
                .offset(x = indicatorOffset)
                .width(segmentWidth)
                .height(segHeight)
                .clip(RoundedCornerShape(innerRadius))
                .background(
                    Brush.verticalGradient(
                        listOf(
                            Color.White.copy(alpha = 0.16f),
                            accent.copy(alpha = 0.22f)
                        )
                    )
                )
                .border(0.75.dp, iosLiquidGlassBorder(accent, intensity = 1.0f), RoundedCornerShape(innerRadius))
        )

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(segHeight),
            verticalAlignment = Alignment.CenterVertically
        ) {
            tabs.forEachIndexed { idx, (label, tag) ->
                val selected = idx == clampedIndex
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight()
                        .clip(RoundedCornerShape(innerRadius))
                        .iosPressClickable(pressedScale = 0.96f, onClick = { onSelect(idx) })
                        .testTag(tag)
                ) {
                    Text(
                        text = label,
                        style = MaterialTheme.typography.labelLarge.copy(
                            fontSize = metrics.bodySp,
                            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium
                        ),
                        color = if (selected) OrbeColors.TextPrimary else OrbeColors.TextSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(horizontal = 3.dp)
                    )
                }
            }
        }
    }
}

/**
 * Authentic dark iOS Liquid Glass Alert Modal: centered title & message, hairline 0.6dp dividers,
 * and full-width split iOS system buttons (replaces Android Material AlertDialog).
 */
@Composable
fun IosAlertDialog(
    title: String,
    message: String? = null,
    confirmLabel: String,
    dismissLabel: String,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
    confirmColor: Color = OrbeColors.AccentCyanBright,
    confirmDestructive: Boolean = false,
    confirmTestTag: String? = null,
    dismissTestTag: String? = null,
    dialogTestTag: String? = null,
    extraContent: (@Composable ColumnScope.() -> Unit)? = null
) {
    val resolvedConfirmColor = if (confirmDestructive) OrbeColors.IosCoral else confirmColor
    val dividerColor = Color.White.copy(alpha = 0.14f)

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Surface(
            shape = RoundedCornerShape(22.dp),
            color = OrbeColors.IosGlassSurface,
            border = BorderStroke(
                width = 0.95.dp,
                brush = iosLiquidGlassBorder(
                    accent = if (confirmDestructive) OrbeColors.IosCoral else OrbeColors.AccentCyanBright,
                    intensity = 1.1f
                )
            ),
            shadowElevation = 22.dp,
            modifier = Modifier
                .fillMaxWidth(0.86f)
                .widthIn(max = 330.dp)
                .then(if (dialogTestTag != null) Modifier.testTag(dialogTestTag) else Modifier)
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(iosLiquidGlassSheen(resolvedConfirmColor)),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 18.dp, vertical = 18.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        text = title,
                        style = MaterialTheme.typography.titleMedium.copy(
                            fontSize = 16.sp,
                            fontWeight = FontWeight.Bold
                        ),
                        color = OrbeColors.TextPrimary,
                        textAlign = TextAlign.Center
                    )
                    if (!message.isNullOrBlank()) {
                        Text(
                            text = message,
                            style = MaterialTheme.typography.bodyMedium.copy(
                                fontSize = 12.8.sp,
                                lineHeight = 17.5.sp
                            ),
                            color = OrbeColors.TextMeta,
                            textAlign = TextAlign.Center
                        )
                    }
                    if (extraContent != null) {
                        extraContent()
                    }
                }

                HorizontalDivider(thickness = 0.65.dp, color = dividerColor)

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxHeight()
                            .iosPressClickable(pressedScale = 0.97f, onClick = onDismiss)
                            .then(if (dismissTestTag != null) Modifier.testTag(dismissTestTag) else Modifier)
                    ) {
                        Text(
                            text = dismissLabel,
                            style = MaterialTheme.typography.labelLarge.copy(
                                fontSize = 14.5.sp,
                                fontWeight = FontWeight.Medium
                            ),
                            color = OrbeColors.TextSecondary,
                            maxLines = 1
                        )
                    }

                    VerticalDivider(thickness = 0.65.dp, color = dividerColor)

                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxHeight()
                            .iosPressClickable(pressedScale = 0.97f, onClick = onConfirm)
                            .then(if (confirmTestTag != null) Modifier.testTag(confirmTestTag) else Modifier)
                    ) {
                        Text(
                            text = confirmLabel,
                            style = MaterialTheme.typography.labelLarge.copy(
                                fontSize = 14.5.sp,
                                fontWeight = FontWeight.Bold
                            ),
                            color = resolvedConfirmColor,
                            maxLines = 1
                        )
                    }
                }
            }
        }
    }
}
