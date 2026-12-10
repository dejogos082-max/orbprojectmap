package com.example.ui

import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AccountBalance
import androidx.compose.material.icons.filled.AccountBalanceWallet
import androidx.compose.material.icons.filled.Construction
import androidx.compose.material.icons.filled.Percent
import androidx.compose.material.icons.filled.Public
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.R
import com.example.ui.theme.OrbeColors
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.roundToInt
import kotlin.math.sin

private data class RadialQuickOption(
    val module: HudCommandModule,
    val labelPt: String,
    val icon: ImageVector,
    val accent: Color,
    val angleDeg: Double,
    val testTag: String
)

private val QUICK_RADIAL_OPTIONS: List<RadialQuickOption> = listOf(
    RadialQuickOption(
        module = HudCommandModule.GOVERNO,
        labelPt = "Governo",
        icon = Icons.Filled.AccountBalance,
        accent = OrbeColors.AccentGold,
        angleDeg = -86.0,
        testTag = "radial_opt_governo"
    ),
    RadialQuickOption(
        module = HudCommandModule.INFRAESTRUTURA,
        labelPt = "Infraestrutura",
        icon = Icons.Filled.Construction,
        accent = OrbeColors.AccentCyanBright,
        angleDeg = -66.0,
        testTag = "radial_opt_infraestrutura"
    ),
    RadialQuickOption(
        module = HudCommandModule.ORCAMENTOS,
        labelPt = "Orçamentos",
        icon = Icons.Filled.AccountBalanceWallet,
        accent = OrbeColors.AccentEmerald,
        angleDeg = -46.0,
        testTag = "radial_opt_orcamentos"
    ),
    RadialQuickOption(
        module = HudCommandModule.IMPOSTOS,
        labelPt = "Impostos",
        icon = Icons.Filled.Percent,
        accent = Color(0xFFFFB74D),
        angleDeg = -26.0,
        testTag = "radial_opt_impostos"
    ),
    RadialQuickOption(
        module = HudCommandModule.ONU,
        labelPt = "ONU",
        icon = Icons.Filled.Public,
        accent = Color(0xFF60A5FA),
        angleDeg = -6.0,
        testTag = "radial_opt_onu"
    )
)

/**
 * Bottom-Left Curved Radial Quick Toolbar (ORBE v1.14):
 * - Unique Nano Banana 3D metallic circular medallion in the bottom-left corner.
 * - Supports BOTH:
 *   1) Press-and-Hold + Drag onto any of the 5 curved arc nodes and release to open immediately.
 *   2) Simple Tap to toggle the 5-option curved arc open/closed and tap any node directly.
 * - Options: Painel Governo, Infraestrutura, Orçamentos, Impostos, ONU.
 */
@Composable
fun RadialQuickToolbar(
    activeModule: HudCommandModule?,
    onSelectModule: (HudCommandModule) -> Unit,
    modifier: Modifier = Modifier
) {
    var isExpanded by remember { mutableStateOf(false) }
    var hoveredIndex by remember { mutableIntStateOf(-1) }
    val latestOnSelect by rememberUpdatedState(onSelectModule)

    val expandProgress by animateFloatAsState(
        targetValue = if (isExpanded) 1f else 0f,
        animationSpec = spring(
            dampingRatio = Spring.DampingRatioMediumBouncy,
            stiffness = Spring.StiffnessMediumLow
        ),
        label = "radialExpand"
    )

    val metrics = LocalHudMetrics.current
    val density = LocalDensity.current
    val radiusDp = metrics.radialRadius
    val radiusPx = with(density) { radiusDp.toPx() }
    val anchorSizeDp = metrics.medallionTouchSize
    val anchorRadiusPx = with(density) { (anchorSizeDp / 2).toPx() }
    val containerSizeDp = if (expandProgress > 0.02f) metrics.radialContainerSize else (anchorSizeDp + 4.dp)

    val cdQuickTools = stringResource(R.string.cd_quick_toolbar)

    Box(
        modifier = modifier.size(containerSizeDp),
        contentAlignment = Alignment.BottomStart
    ) {
        // Curved iOS Liquid Glass radial arc track + active highlight spoke
        if (expandProgress > 0.02f) {
            Canvas(
                modifier = Modifier
                    .matchParentSize()
                    .alpha(expandProgress)
            ) {
                val origin = Offset(anchorRadiusPx + 4.dp.toPx(), size.height - anchorRadiusPx - 4.dp.toPx())
                val currentR = radiusPx * expandProgress

                // Subtle curved arc backdrop connecting all 5 nodes
                drawArc(
                    color = OrbeColors.AccentCyanBright.copy(alpha = 0.22f),
                    startAngle = -88f,
                    sweepAngle = 84f,
                    useCenter = false,
                    topLeft = Offset(origin.x - currentR, origin.y - currentR),
                    size = androidx.compose.ui.geometry.Size(currentR * 2f, currentR * 2f),
                    style = androidx.compose.ui.graphics.drawscope.Stroke(
                        width = 2.dp.toPx(),
                        cap = StrokeCap.Round
                    )
                )

                // Highlighted magnetic beam from hub to hovered option
                if (hoveredIndex in QUICK_RADIAL_OPTIONS.indices) {
                    val opt = QUICK_RADIAL_OPTIONS[hoveredIndex]
                    val rad = opt.angleDeg * (PI / 180.0)
                    val end = Offset(
                        x = origin.x + (cos(rad) * currentR).toFloat(),
                        y = origin.y + (sin(rad) * currentR).toFloat()
                    )
                    drawLine(
                        brush = Brush.linearGradient(
                            colors = listOf(opt.accent.copy(alpha = 0.20f), opt.accent.copy(alpha = 0.85f)),
                            start = origin,
                            end = end
                        ),
                        start = origin,
                        end = end,
                        strokeWidth = 2.6.dp.toPx(),
                        cap = StrokeCap.Round
                    )
                }
            }
        }

        // 5 Curved Radial Options fanning smoothly from Bottom-Left
        if (expandProgress > 0.02f) {
            QUICK_RADIAL_OPTIONS.forEachIndexed { idx, opt ->
                val rad = opt.angleDeg * (PI / 180.0)
                val offsetX = (cos(rad) * radiusPx * expandProgress).roundToInt()
                val offsetY = (sin(rad) * radiusPx * expandProgress).roundToInt()
                val isHovered = hoveredIndex == idx
                val isCurrentModule = activeModule == opt.module
                val nodeScale by animateFloatAsState(
                    targetValue = when {
                        isHovered -> 1.18f
                        isCurrentModule -> 1.07f
                        else -> 1f
                    },
                    animationSpec = spring(
                        dampingRatio = Spring.DampingRatioMediumBouncy,
                        stiffness = Spring.StiffnessMedium
                    ),
                    label = "radialNodeScale_$idx"
                )

                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                    modifier = Modifier
                        .align(Alignment.BottomStart)
                        .padding(start = 2.dp, bottom = 2.dp)
                        .offset { IntOffset(offsetX, offsetY) }
                        .graphicsLayer {
                            scaleX = nodeScale * expandProgress.coerceAtLeast(0.25f)
                            scaleY = nodeScale * expandProgress.coerceAtLeast(0.25f)
                            alpha = expandProgress
                        }
                ) {
                    Surface(
                        shape = CircleShape,
                        color = if (isHovered || isCurrentModule) OrbeColors.PanelSurfaceSolid else OrbeColors.IosGlassSurface,
                        border = BorderStroke(
                            width = if (isHovered || isCurrentModule) 1.5.dp else 0.9.dp,
                            brush = iosLiquidGlassBorder(
                                accent = opt.accent,
                                intensity = if (isHovered || isCurrentModule) 1.35f else 0.9f
                            )
                        ),
                        shadowElevation = if (isHovered) 12.dp else 6.dp,
                        modifier = Modifier
                            .size(metrics.radialNodeVisualSize)
                            .iosPressClickable(pressedScale = 0.92f) {
                                isExpanded = false
                                hoveredIndex = -1
                                latestOnSelect(opt.module)
                            }
                            .testTag(opt.testTag)
                    ) {
                        Box(
                            contentAlignment = Alignment.Center,
                            modifier = Modifier.background(
                                if (isHovered) opt.accent.copy(alpha = 0.22f) else Color.Transparent
                            )
                        ) {
                            Icon(
                                imageVector = opt.icon,
                                contentDescription = opt.labelPt,
                                tint = if (isHovered || isCurrentModule) opt.accent else OrbeColors.TextPrimary,
                                modifier = Modifier.size(metrics.iconSizeMedium)
                            )
                        }
                    }

                    // Crisp floating iOS pill label
                    Surface(
                        shape = RoundedCornerShape(7.dp),
                        color = if (isHovered) OrbeColors.PanelSurfaceSolid else Color(0xCC061121),
                        border = BorderStroke(
                            0.6.dp,
                            if (isHovered) opt.accent.copy(alpha = 0.85f) else OrbeColors.IosGlassHairline.copy(alpha = 0.45f)
                        )
                    ) {
                        Text(
                            text = opt.labelPt,
                            style = MaterialTheme.typography.labelSmall.copy(
                                fontSize = metrics.microSp,
                                fontWeight = if (isHovered) FontWeight.Bold else FontWeight.SemiBold,
                                lineHeight = (metrics.microSp.value + 1.2f).sp
                            ),
                            color = if (isHovered) opt.accent else OrbeColors.TextPrimary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.padding(horizontal = 4.dp, vertical = 1.dp)
                        )
                    }
                }
            }
        }

        // Bottom-Left Anchor Button: Unique Metallic Circular Texture with Hold-Drag + Tap Support
        val anchorScale by animateFloatAsState(
            targetValue = if (isExpanded) 1.07f else 1.0f,
            animationSpec = spring(
                dampingRatio = Spring.DampingRatioMediumBouncy,
                stiffness = Spring.StiffnessMedium
            ),
            label = "quickAnchorScale"
        )

        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier
                .align(Alignment.BottomStart)
                .size(anchorSizeDp)
                .semantics {
                    contentDescription = cdQuickTools
                }
                .testTag("quick_radial_toolbar_button")
                .pointerInput(radiusPx) {
                    val center = Offset(size.width / 2f, size.height / 2f)
                    val dragOpenThresholdPx = 18.dp.toPx()
                    val nodePickDistancePx = 56.dp.toPx()
                    val longPressMs = 220L

                    awaitEachGesture {
                        val down = awaitFirstDown(requireUnconsumed = false)
                        val downTime = down.uptimeMillis
                        var draggedOut = false
                        var openedByHoldOrDrag = false
                        val wasExpandedOnDown = isExpanded

                        while (true) {
                            val event = awaitPointerEvent()
                            val change = event.changes.firstOrNull { it.id == down.id } ?: break
                            if (!change.pressed) {
                                // Finger released!
                                if (draggedOut || openedByHoldOrDrag) {
                                    if (hoveredIndex in QUICK_RADIAL_OPTIONS.indices) {
                                        val picked = QUICK_RADIAL_OPTIONS[hoveredIndex].module
                                        isExpanded = false
                                        hoveredIndex = -1
                                        latestOnSelect(picked)
                                    } else {
                                        // User dragged without picking a node -> keep open if held gently or close if dragged away
                                        isExpanded = !draggedOut
                                        hoveredIndex = -1
                                    }
                                } else {
                                    // Simple tap toggles the curved radial arc open/closed
                                    isExpanded = !wasExpandedOnDown
                                    hoveredIndex = -1
                                }
                                break
                            }

                            val delta = change.position - center
                            val dist = hypot(delta.x, delta.y)
                            val elapsed = change.uptimeMillis - downTime

                            if (!isExpanded && (dist >= dragOpenThresholdPx || elapsed >= longPressMs)) {
                                isExpanded = true
                                openedByHoldOrDrag = true
                            }
                            if (dist >= dragOpenThresholdPx) {
                                draggedOut = true
                                change.consume()
                            }

                            if (isExpanded && dist >= dragOpenThresholdPx) {
                                // Find closest radial node to pointer position
                                var bestIdx = -1
                                var bestDist = Float.MAX_VALUE
                                for (i in QUICK_RADIAL_OPTIONS.indices) {
                                    val rad = QUICK_RADIAL_OPTIONS[i].angleDeg * (PI / 180.0)
                                    val nodePos = Offset(
                                        x = (cos(rad) * radiusPx).toFloat(),
                                        y = (sin(rad) * radiusPx).toFloat()
                                    )
                                    val d = hypot(delta.x - nodePos.x, delta.y - nodePos.y)
                                    if (d < bestDist) {
                                        bestDist = d
                                        bestIdx = i
                                    }
                                }
                                hoveredIndex = if (bestDist <= nodePickDistancePx) bestIdx else -1
                            } else if (dist < dragOpenThresholdPx) {
                                hoveredIndex = -1
                            }
                        }
                    }
                }
        ) {
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .size(metrics.quickAnchorVisualSize)
                    .graphicsLayer {
                        scaleX = anchorScale
                        scaleY = anchorScale
                    }
                    .shadow(
                        elevation = if (isExpanded) 12.dp else 6.dp,
                        shape = CircleShape,
                        ambientColor = if (isExpanded) OrbeColors.AccentCyanBright else Color.Black,
                        spotColor = if (isExpanded) OrbeColors.AccentCyanBright else Color.Black
                    )
                    .clip(CircleShape)
                    .background(OrbeColors.PanelSurfaceSolid)
                    .border(
                        width = if (isExpanded) 1.8.dp else 1.15.dp,
                        color = if (isExpanded) OrbeColors.AccentGold else OrbeColors.AccentCyan.copy(alpha = 0.65f),
                        shape = CircleShape
                    )
            ) {
                Image(
                    painter = painterResource(id = R.drawable.img_medallion_quick_tools_1796877247846),
                    contentDescription = cdQuickTools,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier
                        .fillMaxSize()
                        .graphicsLayer {
                            scaleX = 1.16f
                            scaleY = 1.16f
                        }
                )
            }
        }
    }
}
