package com.example.ui

import android.graphics.Canvas as AndroidCanvas
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.RenderNode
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
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChanged
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.IntSize
import com.example.geo.Country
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
import kotlin.math.roundToInt
import kotlin.random.Random

private class PlacedLabel(
    var text: String = "",
    var sx: Float = 0f,
    var baselineY: Float = 0f,
    var shadowOff: Float = 1f,
    var textSize: Float = 12f,
    var isChosen: Boolean = false
)

/**
 * Reusable zero-allocation cache for dynamic label placement so 120 FPS ocean/cloud
 * frames never recompute text collisions or allocate RectF/String/List objects.
 */
private class LabelLayoutCache {
    val placed = ArrayList<PlacedLabel>(144)
    var count: Int = 0
    private val boxes = ArrayList<RectF>(144)

    var lastCamX = Float.NaN
    var lastCamY = Float.NaN
    var lastCamZoom = Float.NaN
    var lastW = 0f
    var lastH = 0f
    var lastSelectedId: String? = null
    var lastDoc: WorldMapDocument? = null

    fun ensureUpToDate(
        doc: WorldMapDocument,
        camX: Float,
        camY: Float,
        camZoom: Float,
        w: Float,
        h: Float,
        density: Float,
        selectedCountryId: String?,
        visibleWorld: WorldRect
    ) {
        if (lastDoc === doc &&
            lastSelectedId == selectedCountryId &&
            lastW == w &&
            lastH == h &&
            abs(lastCamX - camX) < 0.05f &&
            abs(lastCamY - camY) < 0.05f &&
            abs(lastCamZoom - camZoom) < 0.00005f
        ) {
            return
        }

        lastDoc = doc
        lastSelectedId = selectedCountryId
        lastW = w
        lastH = h
        lastCamX = camX
        lastCamY = camY
        lastCamZoom = camZoom

        count = 0
        var boxCount = 0

        val maxPx = 15f * density
        val minPx = 8.5f * density
        val chosenMinPx = 12.5f * density
        val fillFactor = 0.80f
        val halfW = w * 0.5f
        val halfH = h * 0.5f

        fun tryPlace(country: Country, chosen: Boolean): Boolean {
            if (!visibleWorld.contains(country.labelX, country.labelY) &&
                !country.bbox.intersects(visibleWorld)
            ) return false

            val sx = (country.labelX - camX) * camZoom + halfW
            val sy = (country.labelY - camY) * camZoom + halfH
            if (sx < -120f || sx > w + 120f || sy < -40f || sy > h + 40f) return false

            val unitW = country.labelUnitWidth
            var px = maxPx
            if (country.fitw > 0f) {
                val worldFit = country.fitw * fillFactor / unitW
                px = min(maxPx, worldFit * camZoom)
            }
            if (px < minPx && !chosen) return false
            px = max(px, minPx)
            if (chosen) px = max(px, chosenMinPx)

            val textW = unitW * px
            val left = sx - textW * 0.52f
            val top = sy - px * 0.65f
            val right = sx + textW * 0.52f
            val bottom = sy + px * 0.65f

            if (!chosen) {
                for (i in 0 until boxCount) {
                    val other = boxes[i]
                    if (other.left < right && other.right > left && other.top < bottom && other.bottom > top) {
                        return false
                    }
                }
            }

            if (boxCount < boxes.size) {
                boxes[boxCount].set(left, top, right, bottom)
            } else {
                boxes.add(RectF(left, top, right, bottom))
            }
            boxCount++

            val slot = if (count < placed.size) {
                placed[count]
            } else {
                PlacedLabel().also { placed.add(it) }
            }
            slot.text = country.name
            slot.sx = sx
            slot.baselineY = sy + px * 0.34f
            slot.shadowOff = max(1f, px * 0.08f)
            slot.textSize = px
            slot.isChosen = chosen
            count++
            return true
        }

        // Reserve space for selected country first
        var selectedPlacedId: String? = null
        if (selectedCountryId != null) {
            val list = doc.labelsByArea
            for (i in list.indices) {
                val c = list[i]
                if (c.id == selectedCountryId) {
                    if (tryPlace(c, chosen = true)) {
                        selectedPlacedId = c.id
                    }
                    break
                }
            }
        }

        val list = doc.labelsByArea
        for (i in list.indices) {
            val c = list[i]
            if (c.id == selectedPlacedId) continue
            tryPlace(c, chosen = false)
            if (count >= 140) break
        }
    }
}

/**
 * Hardware RenderNode cache for the vector country layer (API 29+).
 * When the camera is stationary during 120 FPS ocean/cloud animation, all 177 country fills
 * and spatial border batches replay in a single GPU draw call.
 */
private class VectorLayerCache {
    val renderNode: RenderNode? =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) RenderNode("orbe_land_layer") else null

    var lastCamX = Float.NaN
    var lastCamY = Float.NaN
    var lastCamZoom = Float.NaN
    var lastW = -1
    var lastH = -1
    var lastSelectedId: String? = null
    var lastDoc: WorldMapDocument? = null

    fun needsRecord(
        doc: WorldMapDocument,
        camX: Float,
        camY: Float,
        camZoom: Float,
        w: Int,
        h: Int,
        selectedCountryId: String?
    ): Boolean {
        return lastDoc !== doc ||
            lastSelectedId != selectedCountryId ||
            lastW != w ||
            lastH != h ||
            lastCamX != camX ||
            lastCamY != camY ||
            lastCamZoom != camZoom
    }

    fun markRecorded(
        doc: WorldMapDocument,
        camX: Float,
        camY: Float,
        camZoom: Float,
        w: Int,
        h: Int,
        selectedCountryId: String?
    ) {
        lastDoc = doc
        lastSelectedId = selectedCountryId
        lastW = w
        lastH = h
        lastCamX = camX
        lastCamY = camY
        lastCamZoom = camZoom
    }
}

/**
 * 60-120 FPS optimized landscape world map surface:
 * - Zero per-frame ShaderBrush / Paint / RectF / Typeface / List allocations
 * - Hardware RenderNode vector caching + 4x2 spatial border batching (zero border gaps)
 * - Analytical-normal AGSL ocean & volumetric clouds at 100% native 1:1 resolution
 * - Real Display.refreshRate auto-quality calibration with manual override
 */
@Composable
fun WorldMapCanvas(
    document: WorldMapDocument?,
    selectedCountryId: String?,
    qualityMode: QualityMode,
    displayRefreshHz: Float,
    flyToRequest: FlyToRequest?,
    resetViewToken: Long,
    zoomStepRequest: ZoomStepRequest?,
    onMapTapped: (Float, Float) -> Unit,
    onGeoMoved: (Float, Float) -> Unit,
    onTelemetryUpdated: (fps: Int, frameMs: Float, refreshHz: Int, activeQualityLevel: Int) -> Unit,
    modifier: Modifier = Modifier
) {
    val scope = rememberCoroutineScope()
    val density = LocalDensity.current.density

    val latestOnTap by rememberUpdatedState(onMapTapped)
    val latestOnGeoMoved by rememberUpdatedState(onGeoMoved)
    val latestOnTelemetry by rememberUpdatedState(onTelemetryUpdated)
    val latestDoc by rememberUpdatedState(document)
    val latestQualityMode by rememberUpdatedState(qualityMode)
    val latestRefreshHz by rememberUpdatedState(displayRefreshHz)

    var viewSize by remember { mutableStateOf(IntSize.Zero) }
    var initializedCamera by remember { mutableStateOf(false) }

    var camX by remember { mutableFloatStateOf(GeoMath.WORLD_W * 0.5f) }
    var camY by remember { mutableFloatStateOf(GeoMath.WORLD_H * 0.5f) }
    var camZoom by remember { mutableFloatStateOf(0.15f) }

    var flyJob by remember { mutableStateOf<Job?>(null) }

    val seedOff = remember { Random.nextFloat() to Random.nextFloat() }
    var shaderTime by remember { mutableFloatStateOf(0f) }
    var autoQualityLevel by remember { mutableIntStateOf(1) }

    val effectiveQualityLevel = qualityMode.fixedLevel ?: autoQualityLevel

    val seaShader = remember {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) MapShaders.createSeaShader() else null
    }
    val cloudShader = remember {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) MapShaders.createCloudShader() else null
    }

    // Persistent shader paints: ZERO ShaderBrush allocations per frame
    val seaPaint = remember(seaShader) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && seaShader != null) {
            Paint().apply { shader = seaShader }
        } else {
            null
        }
    }
    val cloudPaint = remember(cloudShader) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && cloudShader != null) {
            Paint().apply { shader = cloudShader }
        } else {
            null
        }
    }

    val vectorCache = remember { VectorLayerCache() }
    val labelCache = remember { LabelLayoutCache() }

    val normalTypeface = remember { Typeface.create(Typeface.SANS_SERIF, Typeface.NORMAL) }
    val boldTypeface = remember { Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD) }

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
    val labelPaint = remember(normalTypeface) {
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
            textAlign = Paint.Align.CENTER
            typeface = normalTypeface
        }
    }
    val labelShadowPaint = remember(normalTypeface) {
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color(0xCC051217).toArgb()
            textAlign = Paint.Align.CENTER
            typeface = normalTypeface
        }
    }

    val normalLabelColor = remember { Color(0xF0EEF5EE).toArgb() }
    val selectedLabelColor = remember { Color(0xFFFFE5A8).toArgb() }
    val borderNormalArgb = remember { GeoMath.BORDER_NORMAL.toArgb() }
    val borderStrongArgb = remember { GeoMath.BORDER_STRONG.toArgb() }

    val fallbackSeaBrush = remember {
        Brush.verticalGradient(
            0.0f to Color(0xFF193342),
            0.22f to Color(0xFF042236),
            0.50f to Color(0xFF063A52),
            0.78f to Color(0xFF042236),
            1.0f to Color(0xFF193342)
        )
    }

    // VSync frame loop calibrated to true device Display.refreshRate (60/90/120 Hz)
    LaunchedEffect(Unit) {
        var firstNanos = 0L
        var prevNanos = 0L
        var slowAccum = 0f
        var fastAccum = 0f
        var sampleAccumSec = 0f
        var sampleFrames = 0
        var smoothFps = latestRefreshHz.coerceAtLeast(60f)

        while (true) {
            withFrameNanos { now ->
                if (firstNanos == 0L) {
                    firstNanos = now
                    prevNanos = now
                }
                val rawDt = ((now - prevNanos) / 1_000_000_000f).coerceIn(0.001f, 0.25f)
                prevNanos = now
                shaderTime = (now - firstNanos) / 1_000_000_000f

                sampleAccumSec += rawDt
                sampleFrames++

                val targetHz = latestRefreshHz.coerceIn(60f, 240f)
                val instantFps = (1f / rawDt).coerceIn(1f, targetHz)
                smoothFps = smoothFps * 0.9f + instantFps * 0.1f

                if (latestQualityMode == QualityMode.AUTO) {
                    if (smoothFps < targetHz * 0.60f) {
                        fastAccum = 0f
                        slowAccum += rawDt
                        if (slowAccum >= 1.5f && autoQualityLevel > 0) {
                            slowAccum = 0f
                            autoQualityLevel -= 1
                        }
                    } else if (smoothFps >= targetHz * 0.95f) {
                        slowAccum = 0f
                        fastAccum += rawDt
                        if (fastAccum >= 6.0f && autoQualityLevel < 2) {
                            fastAccum = 0f
                            autoQualityLevel += 1
                        }
                    } else {
                        slowAccum = 0f
                        fastAccum = 0f
                    }
                } else {
                    slowAccum = 0f
                    fastAccum = 0f
                }

                // Publish telemetry at ~4 Hz into isolated StateFlow (zero map recomposition)
                if (sampleAccumSec >= 0.25f) {
                    val avgFps = (sampleFrames / sampleAccumSec).coerceAtMost(targetHz)
                    val avgMs = (sampleAccumSec / sampleFrames) * 1000f
                    val activeQ = latestQualityMode.fixedLevel ?: autoQualityLevel
                    latestOnTelemetry(avgFps.roundToInt(), avgMs, targetHz.roundToInt(), activeQ)
                    sampleAccumSec = 0f
                    sampleFrames = 0
                }
            }
        }
    }

    fun fitZoom(size: IntSize, doc: WorldMapDocument?): Float {
        if (size.width < 2 || size.height < 2) return 0.12f
        val w = doc?.width ?: GeoMath.WORLD_W
        val h = doc?.height ?: GeoMath.WORLD_H
        return min(size.width / w, size.height / h) * 0.95f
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
        val invZ = 1f / max(camZoom, 0.00001f)
        val wx = camX + (sx - viewSize.width * 0.5f) * invZ
        val wy = camY + (sy - viewSize.height * 0.5f) * invZ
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
        camZoom = fitZoom(viewSize, latestDoc)
        camX = (latestDoc?.width ?: GeoMath.WORLD_W) * 0.5f
        camY = (latestDoc?.height ?: GeoMath.WORLD_H) * 0.5f
    }

    LaunchedEffect(viewSize, document?.width, document?.height) {
        if (viewSize.width < 2 || viewSize.height < 2) return@LaunchedEffect
        val minZ = minZoom(viewSize, document)
        if (!initializedCamera || camZoom < minZ) {
            initializedCamera = true
            resetCameraNow()
        } else {
            val (cx, cy) = clampCenter(camX, camY, camZoom, viewSize, document)
            camX = cx
            camY = cy
        }
    }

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

    LaunchedEffect(zoomStepRequest?.id) {
        val req = zoomStepRequest ?: return@LaunchedEffect
        if (viewSize.width > 1 && viewSize.height > 1) {
            zoomAt(viewSize.width * 0.5f, viewSize.height * 0.5f, req.factor)
        }
    }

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

    fun drawVectorLayer(
        target: AndroidCanvas,
        doc: WorldMapDocument,
        w: Float,
        h: Float,
        visibleWorld: WorldRect
    ) {
        target.save()
        target.translate(w * 0.5f, h * 0.5f)
        target.scale(camZoom, camZoom)
        target.translate(-camX, -camY)

        val countries = doc.countries
        var selectedRef: Country? = null
        for (i in countries.indices) {
            val country = countries[i]
            if (!country.bbox.intersects(visibleWorld)) continue
            val isSelected = country.id == selectedCountryId
            if (isSelected) selectedRef = country
            fillPaint.color = (if (isSelected) country.selectedColor else country.baseColor).toArgb()
            target.drawPath(country.fillPath, fillPaint)
        }

        // Batched spatial border tiles (1..8 calls instead of 177 separate stroke passes)
        val invZoom = 1f / max(camZoom, 0.00001f)
        strokePaint.strokeWidth = max(1f * density, 1f) * invZoom
        strokePaint.color = borderNormalArgb
        val tiles = doc.borderTiles
        for (i in tiles.indices) {
            val tile = tiles[i]
            if (!tile.bbox.intersects(visibleWorld)) continue
            target.drawPath(tile.borderPath, strokePaint)
        }

        // Highlighted golden border on top for selected country
        if (selectedRef != null) {
            strokePaint.strokeWidth = (2.2f * density) * invZoom
            strokePaint.color = borderStrongArgb
            target.drawPath(selectedRef.strokePath, strokePaint)
        }

        target.restore()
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
                                    val invZ = 1f / max(camZoom, 0.00001f)
                                    val (cx, cy) = clampCenter(
                                        camX - panChange.x * invZ,
                                        camY - panChange.y * invZ,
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
                                val invZ = 1f / max(camZoom, 0.00001f)
                                val (cx, cy) = clampCenter(
                                    camX - delta.x * invZ,
                                    camY - delta.y * invZ,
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
        val iw = w.toInt()
        val ih = h.toInt()

        // 1) Ocean layer (persistent native shader Paint — ZERO ShaderBrush allocation!)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && seaShader != null && seaPaint != null) {
            seaShader.setFloatUniform("cam_pos", camX, camY)
            seaShader.setFloatUniform("cam_zoom", camZoom)
            seaShader.setFloatUniform("view_size", w, h)
            seaShader.setFloatUniform("u_time", shaderTime)
            seaShader.setFloatUniform("seed_off", seedOff.first, seedOff.second)
            seaShader.setIntUniform("quality", effectiveQualityLevel)
            drawIntoCanvas { canvas ->
                canvas.nativeCanvas.drawRect(0f, 0f, w, h, seaPaint)
            }
        } else {
            drawRect(brush = fallbackSeaBrush)
        }

        val doc = document ?: return@Canvas

        val invZoom = 1f / max(camZoom, 0.00001f)
        val halfViewW = (w * 0.5f) * invZoom
        val halfViewH = (h * 0.5f) * invZoom
        val visibleWorld = WorldRect(
            left = camX - halfViewW,
            top = camY - halfViewH,
            right = camX + halfViewW,
            bottom = camY + halfViewH
        )

        // 2) & 3) Country fills + batched hairline borders (hardware RenderNode cached when stationary!)
        drawIntoCanvas { canvas ->
            val native = canvas.nativeCanvas
            val node = vectorCache.renderNode
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q && node != null && native.isHardwareAccelerated) {
                if (!node.hasDisplayList() || vectorCache.needsRecord(doc, camX, camY, camZoom, iw, ih, selectedCountryId)) {
                    node.setPosition(0, 0, iw, ih)
                    val recCanvas = node.beginRecording(iw, ih)
                    drawVectorLayer(recCanvas, doc, w, h, visibleWorld)
                    node.endRecording()
                    vectorCache.markRecorded(doc, camX, camY, camZoom, iw, ih, selectedCountryId)
                }
                native.drawRenderNode(node)
            } else {
                drawVectorLayer(native, doc, w, h, visibleWorld)
            }
        }

        // 4) Volumetric Clouds layer (persistent native shader Paint + early zoom-fade skip)
        val baseFitZoom = fitZoom(IntSize(iw, ih), doc)
        val zoomRel = camZoom / max(baseFitZoom, 0.0001f)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            cloudShader != null &&
            cloudPaint != null &&
            zoomRel < 4.02f
        ) {
            cloudShader.setFloatUniform("cam_pos", camX, camY)
            cloudShader.setFloatUniform("cam_zoom", camZoom)
            cloudShader.setFloatUniform("view_size", w, h)
            cloudShader.setFloatUniform("zoom_rel", zoomRel)
            cloudShader.setFloatUniform("u_time", shaderTime)
            cloudShader.setFloatUniform("seed_off", seedOff.first, seedOff.second)
            cloudShader.setIntUniform("quality", effectiveQualityLevel)
            drawIntoCanvas { canvas ->
                canvas.nativeCanvas.drawRect(0f, 0f, w, h, cloudPaint)
            }
        }

        // 5) Zero-allocation cached dynamic labels
        labelCache.ensureUpToDate(
            doc = doc,
            camX = camX,
            camY = camY,
            camZoom = camZoom,
            w = w,
            h = h,
            density = density,
            selectedCountryId = selectedCountryId,
            visibleWorld = visibleWorld
        )
        drawIntoCanvas { canvas ->
            val native = canvas.nativeCanvas
            val total = labelCache.count
            val items = labelCache.placed
            for (i in 0 until total) {
                val item = items[i]
                val tf = if (item.isChosen) boldTypeface else normalTypeface
                labelPaint.textSize = item.textSize
                labelPaint.typeface = tf
                labelPaint.color = if (item.isChosen) selectedLabelColor else normalLabelColor

                labelShadowPaint.textSize = item.textSize
                labelShadowPaint.typeface = tf

                native.drawText(
                    item.text,
                    item.sx + item.shadowOff,
                    item.baselineY + item.shadowOff,
                    labelShadowPaint
                )
                native.drawText(item.text, item.sx, item.baselineY, labelPaint)
            }
        }
    }
}
