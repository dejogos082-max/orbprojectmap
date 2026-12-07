package com.example.ui

import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.os.Build
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateCentroid
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ShaderBrush
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChanged
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.IntSize
import com.example.geo.GeoMath
import com.example.geo.WorldMapDocument
import com.example.geo.WorldRect
import com.example.graphics.MapShaders
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.random.Random

/**
 * Interactive world map surface porting scripts/world_map.gd:
 * - Animated AGSL ocean (sea.gdshader) & volumetric clouds (clouds.gdshader)
 * - Hardware-accelerated EVEN_ODD country fills and crisp 1px hairline borders
 * - Collision-free dynamic labels constrained by horizontal chord (fitw)
 * - Pan, pinch-to-zoom around centroid, tap picking, and cubic ease-out fly-to
 */
@Composable
fun WorldMapCanvas(
    document: WorldMapDocument?,
    selectedCountryId: String?,
    flyToRequest: FlyToRequest?,
    resetViewToken: Long,
    zoomStepRequest: ZoomStepRequest?,
    onMapTapped: (Float, Float) -> Unit,
    onGeoMoved: (Float, Float) -> Unit,
    modifier: Modifier = Modifier
) {
    val scope = rememberCoroutineScope()
    val density = LocalDensity.current.density

    val latestOnTap by rememberUpdatedState(onMapTapped)
    val latestOnGeoMoved by rememberUpdatedState(onGeoMoved)
    val latestDoc by rememberUpdatedState(document)

    var viewSize by remember { mutableStateOf(IntSize.Zero) }
    var lastAspect by remember { mutableFloatStateOf(0f) }
    var initializedCamera by remember { mutableStateOf(false) }

    var camX by remember { mutableFloatStateOf(GeoMath.WORLD_W * 0.5f) }
    var camY by remember { mutableFloatStateOf(GeoMath.WORLD_H * 0.5f) }
    var camZoom by remember { mutableFloatStateOf(0.15f) }

    var flyJob by remember { mutableStateOf<Job?>(null) }

    // Session random seed (from world_map.gd lines 74-77)
    val seedOff = remember { Random.nextFloat() to Random.nextFloat() }
    var shaderTime by remember { mutableFloatStateOf(0f) }
    var qualityLevel by remember { mutableIntStateOf(1) }

    val seaShader = remember {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) MapShaders.createSeaShader() else null
    }
    val cloudShader = remember {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) MapShaders.createCloudShader() else null
    }

    // Continuous frame clock + auto-quality profiler (mirrors _auto_quality in world_map.gd)
    LaunchedEffect(seaShader, cloudShader) {
        if (seaShader == null && cloudShader == null) return@LaunchedEffect
        var firstNanos = 0L
        var prevNanos = 0L
        var slowAccum = 0f
        var fastAccum = 0f
        while (true) {
            withFrameNanos { now ->
                if (firstNanos == 0L) {
                    firstNanos = now
                    prevNanos = now
                }
                val dt = ((now - prevNanos) / 1_000_000_000f).coerceIn(0f, 0.25f)
                prevNanos = now
                shaderTime = (now - firstNanos) / 1_000_000_000f

                if (dt > 0.032f) { // < ~31 FPS
                    fastAccum = 0f
                    slowAccum += dt
                    if (slowAccum >= 1.5f && qualityLevel > 0) {
                        slowAccum = 0f
                        qualityLevel -= 1
                    }
                } else if (dt < 0.0185f) { // >= ~54 FPS
                    slowAccum = 0f
                    fastAccum += dt
                    if (fastAccum >= 6.0f && qualityLevel < 2) {
                        fastAccum = 0f
                        qualityLevel += 1
                    }
                } else {
                    slowAccum = 0f
                    fastAccum = 0f
                }
            }
        }
    }

    fun fitZoom(size: IntSize, doc: WorldMapDocument?): Float {
        if (size.width < 2 || size.height < 2) return 0.12f
        val w = doc?.width ?: GeoMath.WORLD_W
        val h = doc?.height ?: GeoMath.WORLD_H
        return min(size.width / w, size.height / h) * 0.94f
    }

    fun minZoom(size: IntSize, doc: WorldMapDocument?): Float = fitZoom(size, doc) * 0.86f

    fun maxZoom(size: IntSize, doc: WorldMapDocument?): Float = max(minZoom(size, doc) * 24f, 4.0f)

    fun clampAxis(c: Float, visibleSpan: Float, worldSize: Float): Float {
        if (visibleSpan >= worldSize) return worldSize * 0.5f
        val margin = visibleSpan * 0.15f
        return c.coerceIn(-margin, worldSize + margin)
    }

    fun clampCenter(cx: Float, cy: Float, z: Float, size: IntSize, doc: WorldMapDocument?): Pair<Float, Float> {
        val safeZ = max(z, 0.00001f)
        val viewW = size.width / safeZ
        val viewH = size.height / safeZ
        val worldW = doc?.width ?: GeoMath.WORLD_W
        val worldH = doc?.height ?: GeoMath.WORLD_H
        return clampAxis(cx, viewW, worldW) to clampAxis(cy, viewH, worldH)
    }

    fun screenToWorld(sx: Float, sy: Float): Pair<Float, Float> {
        val wx = camX + (sx - viewSize.width * 0.5f) / max(camZoom, 0.00001f)
        val wy = camY + (sy - viewSize.height * 0.5f) / max(camZoom, 0.00001f)
        return wx to wy
    }

    fun zoomAt(screenX: Float, screenY: Float, factor: Float) {
        flyJob?.cancel()
        val (beforeX, beforeY) = screenToWorld(screenX, screenY)
        val newZ = (camZoom * factor).coerceIn(minZoom(viewSize, latestDoc), maxZoom(viewSize, latestDoc))
        camZoom = newZ
        val (afterX, afterY) = screenToWorld(screenX, screenY)
        val (clampedX, clampedY) = clampCenter(
            camX + (beforeX - afterX),
            camY + (beforeY - afterY),
            newZ,
            viewSize,
            latestDoc
        )
        camX = clampedX
        camY = clampedY
        val (wx, wy) = screenToWorld(screenX, screenY)
        latestOnGeoMoved(wx, wy)
    }

    fun resetCameraNow() {
        flyJob?.cancel()
        val z = fitZoom(viewSize, latestDoc)
        camZoom = z
        camX = (latestDoc?.width ?: GeoMath.WORLD_W) * 0.5f
        camY = (latestDoc?.height ?: GeoMath.WORLD_H) * 0.5f
    }

    // Fit camera when viewport becomes available or rotates
    LaunchedEffect(viewSize, document?.width, document?.height) {
        if (viewSize.width < 2 || viewSize.height < 2) return@LaunchedEffect
        val aspect = viewSize.width.toFloat() / max(viewSize.height, 1)
        val rotated = lastAspect > 0f && abs(aspect / lastAspect - 1f) > 0.15f
        lastAspect = aspect
        val minZ = minZoom(viewSize, document)
        if (!initializedCamera || rotated || camZoom < minZ) {
            initializedCamera = true
            resetCameraNow()
        } else {
            val (cx, cy) = clampCenter(camX, camY, camZoom, viewSize, document)
            camX = cx
            camY = cy
        }
    }

    // Handle Mundo (world reset) button
    LaunchedEffect(resetViewToken) {
        if (resetViewToken > 0L && viewSize.width > 1) {
            flyJob?.cancel()
            val targetZ = fitZoom(viewSize, latestDoc)
            val targetX = (latestDoc?.width ?: GeoMath.WORLD_W) * 0.5f
            val targetY = (latestDoc?.height ?: GeoMath.WORLD_H) * 0.5f
            val startX = camX
            val startY = camY
            val startZ = camZoom
            flyJob = scope.launch {
                val anim = Animatable(0f)
                anim.animateTo(
                    targetValue = 1f,
                    animationSpec = tween(durationMillis = 380, easing = CubicBezierEasing(0.22f, 1f, 0.36f, 1f))
                ) {
                    val t = value
                    camX = startX + (targetX - startX) * t
                    camY = startY + (targetY - startY) * t
                    camZoom = startZ + (targetZ - startZ) * t
                }
            }
        }
    }

    // Handle + / - zoom buttons
    LaunchedEffect(zoomStepRequest?.id) {
        val req = zoomStepRequest ?: return@LaunchedEffect
        if (viewSize.width > 1 && viewSize.height > 1) {
            zoomAt(viewSize.width * 0.5f, viewSize.height * 0.5f, req.factor)
        }
    }

    // Handle fly-to country selected from search (exact port of _fly_to in world_map.gd)
    LaunchedEffect(flyToRequest?.id) {
        val req = flyToRequest ?: return@LaunchedEffect
        if (viewSize.width < 2 || viewSize.height < 2) return@LaunchedEffect
        val box = req.focusBbox
        val spanX = max(box.width, 24f)
        val spanY = max(box.height, 24f)
        val rawZ = min(viewSize.width / spanX, viewSize.height / spanY) * 0.72f
        val targetZ = rawZ.coerceIn(minZoom(viewSize, latestDoc), maxZoom(viewSize, latestDoc))
        val (targetX, targetY) = clampCenter(box.centerX, box.centerY, targetZ, viewSize, latestDoc)

        val startX = camX
        val startY = camY
        val startZ = camZoom
        flyJob?.cancel()
        flyJob = scope.launch {
            val anim = Animatable(0f)
            anim.animateTo(
                targetValue = 1f,
                animationSpec = tween(durationMillis = 420, easing = CubicBezierEasing(0.22f, 1f, 0.36f, 1f))
            ) {
                val t = value
                camX = startX + (targetX - startX) * t
                camY = startY + (targetY - startY) * t
                camZoom = startZ + (targetZ - startZ) * t
            }
        }
    }

    // Reusable native paints for fast 60fps Canvas drawing
    val fillPaint = remember {
        Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    }
    val strokePaint = remember {
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeJoin = Paint.Join.ROUND
            strokeCap = Paint.Cap.ROUND
        }
    }
    val labelPaint = remember {
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color(0xEDEFF5EF).toArgb()
            textAlign = Paint.Align.CENTER
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.NORMAL)
        }
    }
    val labelShadowPaint = remember {
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color(0xCC051217).toArgb()
            textAlign = Paint.Align.CENTER
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.NORMAL)
        }
    }

    val fallbackSeaBrush = remember {
        Brush.verticalGradient(
            0.0f to Color(0xFF193342),
            0.22f to Color(0xFF042236),
            0.50f to Color(0xFF063A52),
            0.78f to Color(0xFF042236),
            1.0f to Color(0xFF193342)
        )
    }

    Canvas(
        modifier = modifier
            .fillMaxSize()
            .testTag("world_map_canvas")
            .onSizeChanged { viewSize = it }
            .pointerInput(Unit) {
                awaitEachGesture {
                    val firstDown = awaitFirstDown(requireUnconsumed = false)
                    flyJob?.cancel()
                    val downPos = firstDown.position
                    var moved = false
                    var lastPos = downPos
                    var multiTouch = false

                    while (true) {
                        val event = awaitPointerEvent()
                        val pressedChanges = event.changes.filter { it.pressed }
                        if (pressedChanges.isEmpty()) {
                            if (!moved && !multiTouch) {
                                val (wx, wy) = screenToWorld(downPos.x, downPos.y)
                                latestOnTap(wx, wy)
                            }
                            break
                        }

                        if (pressedChanges.size >= 2) {
                            multiTouch = true
                            moved = true
                            val zoomChange = event.calculateZoom()
                            val panChange = event.calculatePan()
                            val centroid = event.calculateCentroid(useCurrent = true)
                            if (centroid != Offset.Unspecified) {
                                if (zoomChange != 1f && zoomChange.isFinite()) {
                                    zoomAt(centroid.x, centroid.y, zoomChange)
                                }
                                if (panChange != Offset.Zero) {
                                    val (cx, cy) = clampCenter(
                                        camX - panChange.x / max(camZoom, 0.00001f),
                                        camY - panChange.y / max(camZoom, 0.00001f),
                                        camZoom,
                                        viewSize,
                                        latestDoc
                                    )
                                    camX = cx
                                    camY = cy
                                }
                                val (wx, wy) = screenToWorld(centroid.x, centroid.y)
                                latestOnGeoMoved(wx, wy)
                            }
                            event.changes.forEach { if (it.positionChanged()) it.consume() }
                        } else {
                            val change = pressedChanges.first()
                            val delta = change.position - lastPos
                            lastPos = change.position
                            if (hypot(change.position.x - downPos.x, change.position.y - downPos.y) > 8f * density) {
                                moved = true
                            }
                            if (moved && delta != Offset.Zero) {
                                val (cx, cy) = clampCenter(
                                    camX - delta.x / max(camZoom, 0.00001f),
                                    camY - delta.y / max(camZoom, 0.00001f),
                                    camZoom,
                                    viewSize,
                                    latestDoc
                                )
                                camX = cx
                                camY = cy
                                val (wx, wy) = screenToWorld(change.position.x, change.position.y)
                                latestOnGeoMoved(wx, wy)
                                change.consume()
                            }
                        }
                    }
                }
            }
    ) {
        val w = size.width
        val h = size.height
        if (w < 2f || h < 2f) return@Canvas

        // 1) Ocean layer (AGSL shader on API 33+, gradient fallback on older APIs)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && seaShader != null) {
            seaShader.setFloatUniform("cam_pos", camX, camY)
            seaShader.setFloatUniform("cam_zoom", camZoom)
            seaShader.setFloatUniform("view_size", w, h)
            seaShader.setFloatUniform("u_time", shaderTime)
            seaShader.setFloatUniform("seed_off", seedOff.first, seedOff.second)
            seaShader.setIntUniform("quality", qualityLevel)
            drawRect(brush = ShaderBrush(seaShader))
        } else {
            drawRect(brush = fallbackSeaBrush)
        }

        val doc = document ?: return@Canvas

        val halfViewW = (w * 0.5f) / max(camZoom, 0.00001f)
        val halfViewH = (h * 0.5f) / max(camZoom, 0.00001f)
        val visibleWorld = WorldRect(
            left = camX - halfViewW,
            top = camY - halfViewH,
            right = camX + halfViewW,
            bottom = camY + halfViewH
        )

        // 2) & 3) Countries fill + hairline borders in world coordinates
        drawIntoCanvas { canvas ->
            val native = canvas.nativeCanvas
            native.save()
            native.translate(w * 0.5f, h * 0.5f)
            native.scale(camZoom, camZoom)
            native.translate(-camX, -camY)

            // Draw fills
            var selectedRef: com.example.geo.Country? = null
            for (country in doc.countries) {
                if (!country.bbox.intersects(visibleWorld)) continue
                val isSelected = country.id == selectedCountryId
                if (isSelected) selectedRef = country
                fillPaint.color = (if (isSelected) country.selectedColor else country.baseColor).toArgb()
                native.drawPath(country.fillPath, fillPaint)
            }

            // Draw subtle 1px hairline borders
            val hairlinePx = max(1f * density, 1f) / max(camZoom, 0.00001f)
            strokePaint.strokeWidth = hairlinePx
            strokePaint.color = GeoMath.BORDER_NORMAL.toArgb()
            for (country in doc.countries) {
                if (!country.bbox.intersects(visibleWorld)) continue
                if (country.id == selectedCountryId) continue
                native.drawPath(country.strokePath, strokePaint)
            }

            // Draw highlighted golden border for selected country on top
            if (selectedRef != null) {
                strokePaint.strokeWidth = (2.2f * density) / max(camZoom, 0.00001f)
                strokePaint.color = GeoMath.BORDER_STRONG.toArgb()
                native.drawPath(selectedRef.strokePath, strokePaint)
            }

            native.restore()
        }

        // 4) Volumetric Clouds layer (AGSL shader on API 33+, fades out smoothly when zooming in)
        val baseFitZoom = fitZoom(IntSize(w.toInt(), h.toInt()), doc)
        val zoomRel = camZoom / max(baseFitZoom, 0.0001f)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && cloudShader != null && zoomRel < 4.05f) {
            cloudShader.setFloatUniform("cam_pos", camX, camY)
            cloudShader.setFloatUniform("cam_zoom", camZoom)
            cloudShader.setFloatUniform("view_size", w, h)
            cloudShader.setFloatUniform("zoom_rel", zoomRel)
            cloudShader.setFloatUniform("u_time", shaderTime)
            cloudShader.setFloatUniform("seed_off", seedOff.first, seedOff.second)
            cloudShader.setIntUniform("quality", qualityLevel)
            drawRect(brush = ShaderBrush(cloudShader))
        }

        // 5) Crisp screen-space dynamic labels (port of LabelNode in world_map.gd)
        drawIntoCanvas { canvas ->
            val native = canvas.nativeCanvas
            val maxPx = 15f * density
            val minPx = 8.5f * density
            val fillFactor = 0.80f
            val placed = ArrayList<RectF>(96)
            var shown = 0

            // Draw selected country label first so it always reserves space
            val orderedLabels = if (selectedCountryId != null) {
                val chosen = doc.labelsByArea.firstOrNull { it.id == selectedCountryId }
                if (chosen != null) listOf(chosen) + doc.labelsByArea else doc.labelsByArea
            } else {
                doc.labelsByArea
            }

            val drawnIds = HashSet<String>(128)
            for (country in orderedLabels) {
                if (!drawnIds.add(country.id)) continue
                if (!visibleWorld.contains(country.labelX, country.labelY) &&
                    !country.bbox.intersects(visibleWorld)
                ) continue

                val chosen = country.id == selectedCountryId
                val sx = (country.labelX - camX) * camZoom + w * 0.5f
                val sy = (country.labelY - camY) * camZoom + h * 0.5f
                if (sx < -120f || sx > w + 120f || sy < -40f || sy > h + 40f) continue

                labelPaint.textSize = 100f
                val unitW = labelPaint.measureText(country.name) / 100f
                if (unitW <= 0f) continue

                var px = maxPx
                if (country.fitw > 0f) {
                    val worldFit = country.fitw * fillFactor / unitW
                    px = min(maxPx, worldFit * camZoom)
                }
                if (px < minPx && !chosen) continue
                px = max(px, minPx)
                if (chosen) px = max(px, 12.5f * density)

                val textW = unitW * px
                val box = RectF(
                    sx - textW * 0.52f,
                    sy - px * 0.65f,
                    sx + textW * 0.52f,
                    sy + px * 0.65f
                )

                if (!chosen) {
                    var clash = false
                    for (other in placed) {
                        if (RectF.intersects(other, box)) {
                            clash = true
                            break
                        }
                    }
                    if (clash) continue
                }
                placed.add(box)

                labelPaint.textSize = px
                labelPaint.typeface = if (chosen) {
                    Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
                } else {
                    Typeface.create(Typeface.SANS_SERIF, Typeface.NORMAL)
                }
                labelPaint.color = if (chosen) Color(0xFFFFE5A8).toArgb() else Color(0xF0EEF5EE).toArgb()

                labelShadowPaint.textSize = px
                labelShadowPaint.typeface = labelPaint.typeface

                val shadowOff = max(1f, px * 0.08f)
                val baselineY = sy + px * 0.34f
                native.drawText(country.name, sx + shadowOff, baselineY + shadowOff, labelShadowPaint)
                native.drawText(country.name, sx, baselineY, labelPaint)

                shown++
                if (shown >= 140 && !chosen) break
            }
        }
    }
}
