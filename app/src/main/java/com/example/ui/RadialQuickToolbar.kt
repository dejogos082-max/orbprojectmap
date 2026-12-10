package com.example.ui

import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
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
import androidx.compose.material.icons.filled.DashboardCustomize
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
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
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
        angleDeg = -82.0,
        testTag = "radial_opt_governo"
    ),
    RadialQuickOption(
        module = HudCommandModule.INFRAESTRUTURA,
        labelPt = "Infraestrutura",
        icon = Icons.Filled.Construction,
        accent = OrbeColors.AccentCyanBright,
        angleDeg = -64.0,
        testTag = "radial_opt_infraestrutura"
    ),
    RadialQuickOption(
        module = HudCommandModule.ORCAMENTOS,
        labelPt = "Orçamentos",
        icon = Icons.Filled.AccountBalanceWallet,
        accent = OrbeColors.AccentEmerald,
        angleDeg = -45.0,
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
        angleDeg = -8.0,
        testTag = "radial_opt_onu"
    )
)

/**
 * Flush Bottom-Left Quarter-Circle Quick Access Menu (ORBE v1.16):
 * - Fills the physical bottom-left screen corner cleanly (0.dp left/bottom margin) with a
 *   sculpted 90° quadrant backed by a custom Nano Banana metallic radial texture and specular arc rim.
 * - Supports BOTH:
 *   1) Press-and-Hold + Drag outward from the corner onto any of the 5 curved radial options.
 *   2) Simple Tap to toggle the concentric quarter-arc open/closed and tap any option directly.
 * - Options: Governo, Infraestrutura, Orçamentos, Impostos, ONU.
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
        label = "radialQuarterExpand"
    )

    val metrics = LocalHudMetrics.current
    val density = LocalDensity.current

    // Quarter-circle corner anchor fills the bottom-left corner comfortably
    val quadrantRadiusDp = (metrics.quickAnchorVisualSize * 1.72f).coerceIn(54.dp, 74.dp)
    val quadrantShape = RoundedCornerShape(
        topStart = 0.dp,
        topEnd = quadrantRadiusDp,
        bottomEnd = 0.dp,
        bottomStart = 0.dp
    )

    // Sweeping concentric arc outside the corner quadrant, bounded strictly below the top header
    val maxSafeArc = ((metrics.availableHeight.value - metrics.headerHeight.value - 44f) * 0.70f)
        .coerceIn(92f, 152f)
    val arcRadiusDp = (metrics.radialRadius.value + 16f).coerceIn(92f, maxSafeArc).dp
    val arcRadiusPx = with(density) { arcRadiusDp.toPx() }
    val nodeVisualDp = metrics.radialNodeVisualSize
    val nodeHalfPx = with(density) { (nodeVisualDp / 2).toPx() }
    val containerSizeDp = if (expandProgress > 0.02f) {
        arcRadiusDp + nodeVisualDp + 34.dp
    } else {
        quadrantRadiusDp
    }

    val cdQuickTools = stringResource(R.string.cd_quick_toolbar)

    Box(
        modifier = modifier.size(containerSizeDp),
        contentAlignment = Alignment.BottomStart
    ) {
        // Concentric glowing quarter-arc backdrop & magnetic selection beam from exact bottom-left corner
        if (expandProgress > 0.02f) {
            Canvas(
                modifier = Modifier
                    .matchParentSize()
                    .alpha(expandProgress)
            ) {
                val origin = Offset(0f, size.height)
                val currentR = arcRadiusPx * expandProgress

                // Translucent dark-glass quarter fan behind the 5 options
                drawArc(
                    brush = Brush.radialGradient(
                        colors = listOf(
                            Color(0xA6061326),
                            Color(0x78061326),
                            Color.Transparent
                        ),
                        center = origin,
                        radius = (currentR + nodeHalfPx * 1.75f).coerceAtLeast(1f)
                    ),
                    startAngle = -90f,
                    sweepAngle = 90f,
                    useCenter = true,
                    topLeft = Offset(origin.x - (currentR + nodeHalfPx * 1.45f), origin.y - (currentR + nodeHalfPx * 1.45f)),
                    size = Size((currentR + nodeHalfPx * 1.45f) * 2f, (currentR + nodeHalfPx * 1.45f) * 2f)
                )

                // Crisp luminous curved track connecting all 5 options
                drawArc(
                    brush = Brush.sweepGradient(
                        0.72f to OrbeColors.AccentGold.copy(alpha = 0.55f),
                        0.88f to OrbeColors.AccentCyanBright.copy(alpha = 0.65f),
                        1.0f to Color(0xFF60A5FA).copy(alpha = 0.55f),
                        center = origin
                    ),
                    startAngle = -86f,
                    sweepAngle = 82f,
                    useCenter = false,
                    topLeft = Offset(origin.x - currentR, origin.y - currentR),
                    size = Size(currentR * 2f, currentR * 2f),
                    style = Stroke(width = 2.dp.toPx(), cap = StrokeCap.Round)
                )

                // Magnetic laser spoke to hovered node
                if (hoveredIndex in QUICK_RADIAL_OPTIONS.indices) {
                    val opt = QUICK_RADIAL_OPTIONS[hoveredIndex]
                    val rad = opt.angleDeg * (PI / 180.0)
                    val end = Offset(
                        x = origin.x + (cos(rad) * currentR).toFloat(),
                        y = origin.y + (sin(rad) * currentR).toFloat()
                    )
                    drawLine(
                        brush = Brush.linearGradient(
                            colors = listOf(opt.accent.copy(alpha = 0.25f), opt.accent.copy(alpha = 0.92f)),
                            start = origin,
                            end = end
                        ),
                        start = origin,
                        end = end,
                        strokeWidth = 2.8.dp.toPx(),
                        cap = StrokeCap.Round
                    )
                }
            }
        }

        // 5 Curved Radial Options fanning smoothly from the Bottom-Left Quarter-Circle
        if (expandProgress > 0.02f) {
            QUICK_RADIAL_OPTIONS.forEachIndexed { idx, opt ->
                val rad = opt.angleDeg * (PI / 180.0)
                val offsetX = (cos(rad) * arcRadiusPx * expandProgress - nodeHalfPx * 0.55f)
                    .roundToInt()
                    .coerceAtLeast(4)
                val offsetY = (sin(rad) * arcRadiusPx * expandProgress + nodeHalfPx * 0.35f)
                    .roundToInt()
                    .coerceAtMost(-4)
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
                            .size(nodeVisualDp)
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
                                if (isHovered) opt.accent.copy(alpha = 0.24f) else Color.Transparent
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

                    Surface(
                        shape = RoundedCornerShape(7.dp),
                        color = if (isHovered) OrbeColors.PanelSurfaceSolid else Color(0xD9061121),
                        border = BorderStroke(
                            0.6.dp,
                            if (isHovered) opt.accent.copy(alpha = 0.88f) else OrbeColors.IosGlassHairline.copy(alpha = 0.45f)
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
                            modifier = Modifier.padding(horizontal = 4.5.dp, vertical = 1.dp)
                        )
                    }
                }
            }
        }

        // Flush Bottom-Left Quarter-Circle Corner Dock (fills the entire bottom-left corner!)
        val cornerGlow by animateFloatAsState(
            targetValue = if (isExpanded) 1f else 0f,
            animationSpec = spring(stiffness = Spring.StiffnessMediumLow),
            label = "cornerGlow"
        )

        Box(
            modifier = Modifier
                .align(Alignment.BottomStart)
                .size(quadrantRadiusDp)
                .clip(quadrantShape)
                .semantics { contentDescription = cdQuickTools }
                .testTag("quick_radial_toolbar_button")
                .pointerInput(arcRadiusPx) {
                    val cornerOrigin = Offset(0f, size.height.toFloat())
                    val dragOpenThresholdPx = 22.dp.toPx()
                    val nodePickDistancePx = 58.dp.toPx()
                    val longPressMs = 210L

                    awaitEachGesture {
                        val down = awaitFirstDown(requireUnconsumed = false)
                        val downPos = down.position
                        val downTime = down.uptimeMillis
                        var draggedOut = false
                        var openedByHoldOrDrag = false
                        val wasExpandedOnDown = isExpanded

                        while (true) {
                            val event = awaitPointerEvent()
                            val change = event.changes.firstOrNull { it.id == down.id } ?: break
                            if (!change.pressed) {
                                if (draggedOut || openedByHoldOrDrag) {
                                    if (hoveredIndex in QUICK_RADIAL_OPTIONS.indices) {
                                        val picked = QUICK_RADIAL_OPTIONS[hoveredIndex].module
                                        isExpanded = false
                                        hoveredIndex = -1
                                        latestOnSelect(picked)
                                    } else {
                                        isExpanded = !draggedOut
                                        hoveredIndex = -1
                                    }
                                } else {
                                    isExpanded = !wasExpandedOnDown
                                    hoveredIndex = -1
                                }
                                break
                            }

                            val dragDelta = change.position - downPos
                            val dragDist = hypot(dragDelta.x, dragDelta.y)
                            val fromCorner = change.position - cornerOrigin
                            val distFromCorner = hypot(fromCorner.x, fromCorner.y)
                            val elapsed = change.uptimeMillis - downTime

                            if (!isExpanded && (dragDist >= dragOpenThresholdPx || elapsed >= longPressMs)) {
                                isExpanded = true
                                openedByHoldOrDrag = true
                            }
                            if (dragDist >= dragOpenThresholdPx) {
                                draggedOut = true
                                change.consume()
                            }

                            if (isExpanded && distFromCorner >= size.width * 0.65f) {
                                var bestIdx = -1
                                var bestDist = Float.MAX_VALUE
                                for (i in QUICK_RADIAL_OPTIONS.indices) {
                                    val rad = QUICK_RADIAL_OPTIONS[i].angleDeg * (PI / 180.0)
                                    val nodePos = Offset(
                                        x = (cos(rad) * arcRadiusPx).toFloat(),
                                        y = (sin(rad) * arcRadiusPx).toFloat()
                                    )
                                    val d = hypot(fromCorner.x - nodePos.x, fromCorner.y - nodePos.y)
                                    if (d < bestDist) {
                                        bestDist = d
                                        bestIdx = i
                                    }
                                }
                                hoveredIndex = if (bestDist <= nodePickDistancePx) bestIdx else -1
                            } else {
                                hoveredIndex = -1
                            }
                        }
                    }
                }
        ) {
            // Custom Nano Banana metallic radial corner texture
            Image(
                painter = painterResource(id = R.drawable.img_corner_quick_quadrant_1796884372833),
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier
                    .fillMaxSize()
                    .graphicsLayer {
                        scaleX = 1.25f
                        scaleY = 1.25f
                    }
            )

            // Dark sapphire Liquid Glass depth veil
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(
                        Brush.radialGradient(
                            colors = listOf(
                                Color(0xCC061326),
                                Color(0x9E081B33),
                                if (isExpanded) OrbeColors.AccentGold.copy(alpha = 0.24f)
                                else OrbeColors.AccentCyan.copy(alpha = 0.14f)
                            ),
                            center = Offset(0f, Float.POSITIVE_INFINITY)
                        )
                    )
            )

            // Sculpted curved outer arc rim along the 90° quarter-circle edge ONLY
            Canvas(modifier = Modifier.fillMaxSize()) {
                val r = size.minDimension - 1.2.dp.toPx()
                val arcTopLeft = Offset(-r, size.height - r)
                val arcSize = Size(r * 2f, r * 2f)

                drawArc(
                    brush = Brush.linearGradient(
                        colors = listOf(
                            if (cornerGlow > 0.3f) OrbeColors.AccentGold else OrbeColors.AccentCyanBright,
                            OrbeColors.AccentGold.copy(alpha = 0.85f)
                        ),
                        start = Offset(0f, 0f),
                        end = Offset(size.width, size.height)
                    ),
                    startAngle = -90f,
                    sweepAngle = 90f,
                    useCenter = false,
                    topLeft = arcTopLeft,
                    size = arcSize,
                    style = Stroke(width = (1.6f + cornerGlow * 0.9f).dp.toPx(), cap = StrokeCap.Round)
                )

                // Subtle inner engraved hairline arc
                val innerR = r * 0.76f
                drawArc(
                    color = OrbeColors.AccentGold.copy(alpha = 0.25f + cornerGlow * 0.22f),
                    startAngle = -88f,
                    sweepAngle = 86f,
                    useCenter = false,
                    topLeft = Offset(-innerR, size.height - innerR),
                    size = Size(innerR * 2f, innerR * 2f),
                    style = Stroke(width = 0.8.dp.toPx())
                )
            }

            // Crisp icon + micro label tucked harmoniously inside the lower-left quadrant sweet spot
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(1.dp),
                modifier = Modifier
                    .align(Alignment.BottomStart)
                    .padding(start = 10.dp, bottom = 7.dp)
            ) {
                Icon(
                    imageVector = Icons.Filled.DashboardCustomize,
                    contentDescription = cdQuickTools,
                    tint = if (isExpanded) OrbeColors.AccentGold else OrbeColors.AccentCyanBright,
                    modifier = Modifier.size((metrics.iconSizeMedium + 3.dp).coerceAtMost(22.dp))
                )
                Text(
                    text = "Acesso",
                    style = MaterialTheme.typography.labelSmall.copy(
                        fontSize = (metrics.microSp.value - 0.3f).coerceAtLeast(6.8f).sp,
                        fontWeight = FontWeight.Bold,
                        lineHeight = 8.sp
                    ),
                    color = if (isExpanded) OrbeColors.AccentGold else OrbeColors.TextPrimary.copy(alpha = 0.92f),
                    maxLines = 1
                )
            }
        }
    }
}
