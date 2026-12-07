package com.example.ui

import android.graphics.BitmapShader
import android.graphics.Canvas as AndroidCanvas
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.RenderNode
import android.graphics.Shader
import android.graphics.Typeface
import android.os.Build
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.exponentialDecay
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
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
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChanged
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.IntSize
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.example.geo.Country
import com.example.geo.GeoMath
import com.example.geo.WorldMapDocument
import com.example.geo.WorldRect
import com.example.graphics.BakedWorldTextures
import com.example.graphics.BaseMapTextures
import com.example.graphics.MapShaders
import com.example.graphics.RegionalTileManager
import com.example.graphics.WorldTextureBaker
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

private enum class GesturePhase {
    SINGLE_DOWN,
    SINGLE_PAN,
    PINCH_ZOOM,
    PINCH_LOCKED
}

private class PlacedLabel(
    var text: String = "",
    var sx: Float = 0f,
    var baselineY: Float = 0f,
    var textSize: Float = 12f,
    var isChosen: Boolean = false
)

/**
 * Reusable zero-allocation cache for dynamic label placement so 60-120 FPS frames
 * never recompute text collisions or allocate RectF/String/List objects.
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
            abs(lastCamX - camX) < 0.15f &&
            abs(lastCamY - camY) < 0.15f &&
            abs(lastCamZoom - camZoom) < 0.0001f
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

        val maxPx = 14.2f * density
        val minPx = 8.8f * density
        val chosenMinPx = 12.5f * density
        val fillFactor = 0.78f
        val halfW = w * 0.5f
        val halfH = h * 0.5f

        fun tryPlace(country: Country, chosen: Boolean): Boolean {
            if (!visibleWorld.contains(country.labelX, country.labelY) &&
                !country.bbox.intersects(visibleWorld)
            ) return false

            val sx = (country.labelX - camX) * camZoom + halfW
            val sy = (country.labelY - camY) * camZoom + halfH
            if (sx < -100f || sx > w + 100f || sy < -36f || sy > h + 36f) return false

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
            val left = sx - textW * 0.60f
            val top = sy - px * 0.78f
            val right = sx + textW * 0.60f
            val bottom = sy + px * 0.78f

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
            slot.textSize = px
            slot.isChosen = chosen
            count++
            return true
        }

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
            if (count >= 120) break
        }
    }
}

/**
 * Hardware RenderNode cache for the continents, regional HD tiles, coastline shadow,
 * and refined borders (API 29+). Replays the entire landmass in 1 GPU call while stationary.
 */
private class VectorLayerCache {
    val renderNode: RenderNode? =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) RenderNode("orbe_strategy_land") else null

    var lastCamX = Float.NaN
    var lastCamY = Float.NaN
    var lastCamZoom = Float.NaN
    var lastW = -1
    var lastH = -1
    var lastSelectedId: String? = null
    var lastDoc: WorldMapDocument? = null
    var lastBaked: BakedWorldTextures? = null
    var lastQuality: Int = -1
    var lastTileRevision: Int = -1

    fun needsRecord(
        doc: WorldMapDocument,
        baked: BakedWorldTextures?,
        qualityLevel: Int,
        tileRevision: Int,
        camX: Float,
        camY: Float,
        camZoom: Float,
        w: Int,
        h: Int,
        selectedCountryId: String?
    ): Boolean {
        return lastDoc !== doc ||
            lastBaked !== baked ||
            lastQuality != qualityLevel ||
            lastTileRevision != tileRevision ||
            lastSelectedId != selectedCountryId ||
            lastW != w ||
            lastH != h ||
            lastCamX != camX ||
            lastCamY != camY ||
            lastCamZoom != camZoom
    }

    fun markRecorded(
        doc: WorldMapDocument,
        baked: BakedWorldTextures?,
        qualityLevel: Int,
        tileRevision: Int,
        camX: Float,
        camY: Float,
        camZoom: Float,
        w: Int,
        h: Int,
        selectedCountryId: String?
    ) {
        lastDoc = doc
        lastBaked = baked
        lastQuality = qualityLevel
        lastTileRevision = tileRevision
        lastSelectedId = selectedCountryId
        lastW = w
        lastH = h
        lastCamX = camX
        lastCamY = camY
        lastCamZoom = camZoom
    }
}

/**
 * High-performance ORBE strategy-map world surface (60-120 FPS):
 * 1. Animated deep-navy ocean with real bathymetry & restored multi-scale currents/swells
 * 2. Pre-masked ARGB_8888 alpha-coastline continents (ZERO per-frame clipPath or OVERLAY!)
 * 3. On-demand 8x4 Regional HD Terrain Tiles seamlessly overlaid on close zoom
 * 4. Thin, subtle national borders, clean single-pass shoreline, and warm gold selection highlight
 * 5. Android Lifecycle-aware VSync loop that suspends cleanly in background
 */
@Composable
fun WorldMapCanvas(
    document: WorldMapDocument?,
    baseTextures: BaseMapTextures?,
    bakedTextures: BakedWorldTextures?,
    regionalTileManager: RegionalTileManager?,
    tileRevision: Int,
    selectedCountryId: String?,
    qualityMode: QualityMode,
    displayRefreshHz: Float,
    flyToRequest: FlyToRequest?,
    resetViewToken: Long,
    zoomStepRequest: ZoomStepRequest?,
    onMapTapped: (Float, Float) -> Unit,
    onGeoMoved: (Float, Float) -> Unit,
    onViewportChanged: (visibleWorld: WorldRect, zoomRel: Float, panDirX: Float, panDirY: Float) -> Unit,
    onTelemetryUpdated: (fps: Int, frameMs: Float, refreshHz: Int, activeQualityLevel: Int) -> Unit,
    modifier: Modifier = Modifier
) {
    val scope = rememberCoroutineScope()
    val density = LocalDensity.current.density
    val lifecycleOwner = LocalLifecycleOwner.current

    val latestOnTap by rememberUpdatedState(onMapTapped)
    val latestOnGeoMoved by rememberUpdatedState(onGeoMoved)
    val latestOnViewportChanged by rememberUpdatedState(onViewportChanged)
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

    // Lifecycle-aware pause/resume so ocean animation suspends cleanly when app is paused
    var isAppResumed by remember { mutableStateOf(true) }
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_RESUME -> isAppResumed = true
                Lifecycle.Event.ON_PAUSE, Lifecycle.Event.ON_STOP -> isAppResumed = false
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    var shaderTime by remember { mutableFloatStateOf(0f) }
    var autoQualityLevel by remember { mutableIntStateOf(1) }
    var ultraShaderAdaptiveLevel by remember { mutableIntStateOf(2) }

    val effectiveQualityLevel = qualityMode.fixedLevel ?: autoQualityLevel
    val oceanShaderQuality = if (qualityMode == QualityMode.ULTRA) {
        ultraShaderAdaptiveLevel
    } else {
        effectiveQualityLevel
    }

    // AGSL animated texture-sampled ocean shader (API 33+)
    val oceanShader = remember {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) MapShaders.createOceanShader() else null
    }
    val oceanAgslPaint = remember(oceanShader) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && oceanShader != null) {
            Paint().apply { shader = oceanShader }
        } else {
            null
        }
    }

    // Bind BitmapShaders once when textures load/update (zero per-frame allocation)
    val oceanSurfaceShader = remember(baseTextures?.oceanSurface) {
        baseTextures?.oceanSurface?.let {
            BitmapShader(it, Shader.TileMode.MIRROR, Shader.TileMode.MIRROR)
        }
    }
    val bathymetryShader = remember(bakedTextures?.bathymetry) {
        bakedTextures?.bathymetry?.let {
            BitmapShader(it, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP)
        }
    }
    val cloudWispsShader = remember(baseTextures?.cloudWisps) {
        baseTextures?.cloudWisps?.let {
            BitmapShader(it, Shader.TileMode.REPEAT, Shader.TileMode.REPEAT)
        }
    }

    LaunchedEffect(oceanShader, oceanSurfaceShader, bathymetryShader) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            oceanShader != null &&
            oceanSurfaceShader != null &&
            bathymetryShader != null
        ) {
            oceanShader.setInputShader("ocean_tex", oceanSurfaceShader)
            oceanShader.setInputShader("bathy_tex", bathymetryShader)
        }
    }

    val vectorCache = remember { VectorLayerCache() }
    val labelCache = remember { LabelLayoutCache() }

    val normalTypeface = remember { Typeface.create(Typeface.SANS_SERIF, Typeface.NORMAL) }
    val boldTypeface = remember { Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD) }

    // Reusable native paints & rects (zero per-frame allocations)
    val bitmapDrawPaint = remember {
        Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    }
    val fallbackOceanOverlayPaint = remember {
        Paint(Paint.FILTER_BITMAP_FLAG).apply { alpha = 92 }
    }
    val cloudOverlayPaint = remember {
        Paint(Paint.FILTER_BITMAP_FLAG)
    }
    val shaderMatrix = remember { Matrix() }
    val worldDestRect = remember { RectF(0f, 0f, GeoMath.WORLD_W, GeoMath.WORLD_H) }
    val tileDestRect = remember { RectF() }

    val fillPaint = remember {
        Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    }
    val selectedWashPaint = remember {
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.FILL
            color = Color(0x4EE0B15A).toArgb()
        }
    }
    // Delicate grounded coastal shadow (never thick muddy ring)
    val coastShadowPaint = remember {
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeJoin = Paint.Join.ROUND
            strokeCap = Paint.Cap.ROUND
            color = Color(0x4604101B).toArgb()
        }
    }
    // Clean single-pass shoreline contour
    val coastEdgePaint = remember {
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeJoin = Paint.Join.ROUND
            strokeCap = Paint.Cap.ROUND
            color = Color(0x64091E2A).toArgb()
        }
    }
    // Thinner, lower-contrast national borders in normal state
    val borderStrokePaint = remember {
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeJoin = Paint.Join.ROUND
            strokeCap = Paint.Cap.ROUND
            color = Color(0x4415262A).toArgb()
        }
    }
    // Crisp luminous gold border for selected country
    val selectedBorderPaint = remember {
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeJoin = Paint.Join.ROUND
            strokeCap = Paint.Cap.ROUND
            color = Color(0xF5F0C56E).toArgb()
        }
    }
    val labelFillPaint = remember(normalTypeface) {
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.FILL
            textAlign = Paint.Align.CENTER
            typeface = normalTypeface
        }
    }
    val labelHaloPaint = remember(normalTypeface) {
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeJoin = Paint.Join.ROUND
            color = Color(0xC8071620).toArgb()
            textAlign = Paint.Align.CENTER
            typeface = normalTypeface
        }
    }

    val normalLabelColor = remember { Color(0xF4EEF4EF).toArgb() }
    val selectedLabelColor = remember { Color(0xFFFFE7A8).toArgb() }

    val fallbackSeaBrush = remember {
        Brush.verticalGradient(
            0.0f to Color(0xFF0A2136),
            0.25f to Color(0xFF091E32),
            0.50f to Color(0xFF0D2B44),
            0.75f to Color(0xFF091E32),
            1.0f to Color(0xFF0A2136)
        )
    }

    // VSync frame loop calibrated to Display.refreshRate; suspends cleanly when app pauses
    LaunchedEffect(isAppResumed) {
        if (!isAppResumed) return@LaunchedEffect
        var prevNanos = 0L
        var slowAccum = 0f
        var fastAccum = 0f
        var ultraSlowAccum = 0f
        var ultraFastAccum = 0f
        var sampleAccumSec = 0f
        var sampleFrames = 0
        var smoothFps = latestRefreshHz.coerceAtLeast(60f)

        while (isAppResumed) {
            withFrameNanos { now ->
                if (prevNanos == 0L) {
                    prevNanos = now
                    return@withFrameNanos
                }
                val rawDt = ((now - prevNanos) / 1_000_000_000f).coerceIn(0.001f, 0.1f)
                prevNanos = now
                shaderTime += rawDt

                sampleAccumSec += rawDt
                sampleFrames++

                val targetHz = latestRefreshHz.coerceIn(60f, 240f)
                val instantFps = (1f / rawDt).coerceIn(1f, targetHz)
                smoothFps = smoothFps * 0.92f + instantFps * 0.08f

                when (latestQualityMode) {
                    QualityMode.AUTO -> {
                        // Stable hysteresis avoids rapid preset oscillation
                        if (smoothFps < targetHz * 0.64f) {
                            fastAccum = 0f
                            slowAccum += rawDt
                            if (slowAccum >= 2.5f && autoQualityLevel > 0) {
                                slowAccum = 0f
                                autoQualityLevel -= 1
                            }
                        } else if (smoothFps >= targetHz * 0.92f) {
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
                        ultraShaderAdaptiveLevel = 2
                    }
                    QualityMode.ULTRA -> {
                        // Preserves Ultra terrain & HD tiles; gently eases ocean shader cost only if sustained drop
                        if (smoothFps < targetHz * 0.58f) {
                            ultraFastAccum = 0f
                            ultraSlowAccum += rawDt
                            if (ultraSlowAccum >= 3.0f && ultraShaderAdaptiveLevel > 1) {
                                ultraSlowAccum = 0f
                                ultraShaderAdaptiveLevel = 1
                            }
                        } else if (smoothFps >= targetHz * 0.90f) {
                            ultraSlowAccum = 0f
                            ultraFastAccum += rawDt
                            if (ultraFastAccum >= 5.0f && ultraShaderAdaptiveLevel < 2) {
                                ultraFastAccum = 0f
                                ultraShaderAdaptiveLevel = 2
                            }
                        }
                        slowAccum = 0f
                        fastAccum = 0f
                    }
                    else -> {
                        slowAccum = 0f
                        fastAccum = 0f
                        ultraSlowAccum = 0f
                        ultraFastAccum = 0f
                        ultraShaderAdaptiveLevel = 2
                    }
                }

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

    // Track pan direction & trigger on-demand regional HD tile streaming off the draw thread
    var prevStreamCamX by remember { mutableFloatStateOf(GeoMath.WORLD_W * 0.5f) }
    var prevStreamCamY by remember { mutableFloatStateOf(GeoMath.WORLD_H * 0.5f) }
    LaunchedEffect(camX, camY, camZoom, viewSize, document, bakedTextures) {
        val doc = document ?: return@LaunchedEffect
        if (viewSize.width < 2 || viewSize.height < 2) return@LaunchedEffect
        val baseFit = fitZoom(viewSize, doc)
        val zoomRel = camZoom / max(baseFit, 0.0001f)
        if (zoomRel >= 1.65f) {
            val invZ = 1f / max(camZoom, 0.00001f)
            val halfW = (viewSize.width * 0.5f) * invZ
            val halfH = (viewSize.height * 0.5f) * invZ
            val visible = WorldRect(
                left = camX - halfW,
                top = camY - halfH,
                right = camX + halfW,
                bottom = camY + halfH
            )
            val dx = camX - prevStreamCamX
            val dy = camY - prevStreamCamY
            val mag = hypot(dx, dy)
            val dirX = if (mag > 4f) dx / mag else 0f
            val dirY = if (mag > 4f) dy / mag else 0f
            latestOnViewportChanged(visible, zoomRel, dirX, dirY)
        }
        prevStreamCamX = camX
        prevStreamCamY = camY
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

    fun drawLandLayer(
        target: AndroidCanvas,
        doc: WorldMapDocument,
        w: Float,
        h: Float,
        zoomRel: Float,
        visibleWorld: WorldRect
    ) {
        val invZoom = 1f / max(camZoom, 0.00001f)
        worldDestRect.set(0f, 0f, doc.width, doc.height)

        target.save()
        target.translate(w * 0.5f, h * 0.5f)
        target.scale(camZoom, camZoom)
        target.translate(-camX, -camY)

        // 1) Delicate coastal contact shadow (soft depth without dark heavy rim)
        if (effectiveQualityLevel >= 1) {
            target.save()
            target.translate(0.95f * density * invZoom, 1.15f * density * invZoom)
            coastShadowPaint.strokeWidth = 1.75f * density * invZoom
            target.drawPath(doc.allLandPath, coastShadowPaint)
            target.restore()
        }

        // 2) Pre-masked ARGB_8888 continents (ZERO clipPath, ZERO OVERLAY, ZERO 177 tint paths!)
        val baked = bakedTextures
        val terrainBmp = baked?.terrainRelief
        if (terrainBmp != null && !terrainBmp.isRecycled) {
            target.drawBitmap(terrainBmp, null, worldDestRect, bitmapDrawPaint)

            // Seamlessly composite streamed 8x4 Regional HD Tiles when zoomed in
            if (zoomRel >= 1.55f && regionalTileManager != null) {
                val cols = WorldTextureBaker.TILE_GRID_COLS
                val rows = WorldTextureBaker.TILE_GRID_ROWS
                val tileW = doc.width / cols
                val tileH = doc.height / rows
                val minCol = floor(visibleWorld.left / tileW).toInt().coerceIn(0, cols - 1)
                val maxCol = floor(visibleWorld.right / tileW).toInt().coerceIn(0, cols - 1)
                val minRow = floor(visibleWorld.top / tileH).toInt().coerceIn(0, rows - 1)
                val maxRow = floor(visibleWorld.bottom / tileH).toInt().coerceIn(0, rows - 1)

                for (r in minRow..maxRow) {
                    for (c in minCol..maxCol) {
                        val tile = regionalTileManager.getLoadedTile(
                            row = r,
                            col = c,
                            qualityTier = baked.qualityTier,
                            datasetFingerprint = baked.datasetFingerprint
                        ) ?: continue
                        val tr = tile.worldRect
                        tileDestRect.set(tr.left, tr.top, tr.right, tr.bottom)
                        target.drawBitmap(tile.bitmap, null, tileDestRect, bitmapDrawPaint)
                    }
                }
            }

            // Warm translucent gold wash strictly on the single selected country
            if (selectedCountryId != null) {
                val countries = doc.countries
                for (i in countries.indices) {
                    val country = countries[i]
                    if (country.id == selectedCountryId) {
                        target.drawPath(country.fillPath, selectedWashPaint)
                        break
                    }
                }
            }
        } else {
            val countries = doc.countries
            for (i in countries.indices) {
                val country = countries[i]
                if (!country.bbox.intersects(visibleWorld)) continue
                val isSelected = country.id == selectedCountryId
                fillPaint.color = (if (isSelected) country.selectedColor else country.baseColor).toArgb()
                target.drawPath(country.fillPath, fillPaint)
            }
        }

        // 3) Thin, refined national borders (reduced contrast in normal state)
        borderStrokePaint.strokeWidth = max(0.58f * density, 0.58f) * invZoom
        val tiles = doc.borderTiles
        for (i in tiles.indices) {
            val tile = tiles[i]
            if (!tile.bbox.intersects(visibleWorld)) continue
            target.drawPath(tile.borderPath, borderStrokePaint)
        }

        // 4) Crisp, subtle single-pass shoreline contour
        coastEdgePaint.strokeWidth = max(0.75f * density, 0.75f) * invZoom
        target.drawPath(doc.allLandPath, coastEdgePaint)

        // 5) Prominent luminous gold highlight on selected country
        if (selectedCountryId != null) {
            val countries = doc.countries
            for (i in countries.indices) {
                val c = countries[i]
                if (c.id == selectedCountryId) {
                    selectedBorderPaint.strokeWidth = (1.95f * density) * invZoom
                    target.drawPath(c.strokePath, selectedBorderPaint)
                    break
                }
            }
        }

        target.restore()
    }

    Canvas(
        modifier = modifier
            .fillMaxSize()
            .testTag("world_map_canvas")
            .onSizeChanged { viewSize = it }
            .pointerInput(Unit) {
                val velocityTracker = VelocityTracker()
                val touchSlopPx = 8f * density
                val minPinchSpanPx = 12f * density
                val minFlingSpeedPx = 90f * density
                val maxFlingSpeedPx = 2800f * density
                val prevPinchIds = LongArray(8)

                awaitEachGesture {
                    val firstDown = awaitFirstDown(requireUnconsumed = false)
                    flyJob?.cancel()
                    velocityTracker.resetTracking()

                    var phase = GesturePhase.SINGLE_DOWN
                    val downPos = firstDown.position
                    val activePointerId = firstDown.id
                    var lastSingleMoveMs = firstDown.uptimeMillis
                    var prevPinchCount = 0

                    velocityTracker.addPosition(firstDown.uptimeMillis, firstDown.position)

                    while (true) {
                        val event = awaitPointerEvent()
                        val changes = event.changes
                        var pressedCount = 0
                        for (i in changes.indices) {
                            if (changes[i].pressed) pressedCount++
                        }

                        if (pressedCount == 0) {
                            val releaseMs = changes.maxOfOrNull { it.uptimeMillis } ?: lastSingleMoveMs
                            when (phase) {
                                GesturePhase.SINGLE_DOWN -> {
                                    val (wx, wy) = screenToWorld(downPos.x, downPos.y)
                                    latestOnTap(wx, wy)
                                }
                                GesturePhase.SINGLE_PAN -> {
                                    if (releaseMs - lastSingleMoveMs <= 90L) {
                                        val vel = velocityTracker.calculateVelocity()
                                        val speed = hypot(vel.x, vel.y)
                                        if (speed.isFinite() && speed >= minFlingSpeedPx) {
                                            val clampedSpeed = min(speed, maxFlingSpeedPx)
                                            val dirX = vel.x / speed
                                            val dirY = vel.y / speed
                                            flyJob?.cancel()
                                            flyJob = scope.launch {
                                                val decay = exponentialDecay<Float>(
                                                    frictionMultiplier = 2.4f,
                                                    absVelocityThreshold = 8f
                                                )
                                                val anim = Animatable(0f)
                                                var lastDist = 0f
                                                anim.animateDecay(
                                                    initialVelocity = clampedSpeed,
                                                    animationSpec = decay
                                                ) {
                                                    val deltaDist = value - lastDist
                                                    lastDist = value
                                                    if (deltaDist != 0f) {
                                                        val invZ = 1f / max(camZoom, 0.00001f)
                                                        val nextX = camX - (dirX * deltaDist) * invZ
                                                        val nextY = camY - (dirY * deltaDist) * invZ
                                                        val (cx, cy) = clampCenter(
                                                            nextX,
                                                            nextY,
                                                            camZoom,
                                                            viewSize,
                                                            latestDoc
                                                        )
                                                        val hitBothBounds = (cx == camX && cy == camY)
                                                        camX = cx
                                                        camY = cy
                                                        latestOnGeoMoved(cx, cy)
                                                        if (hitBothBounds) {
                                                            coroutineContext.cancel()
                                                        }
                                                    }
                                                }
                                            }
                                        }
                                    }
                                }
                                GesturePhase.PINCH_ZOOM,
                                GesturePhase.PINCH_LOCKED -> Unit
                            }
                            velocityTracker.resetTracking()
                            break
                        }

                        if (phase == GesturePhase.PINCH_LOCKED) {
                            for (i in changes.indices) {
                                if (changes[i].positionChanged()) changes[i].consume()
                            }
                            continue
                        }

                        if (pressedCount >= 2) {
                            if (phase != GesturePhase.PINCH_ZOOM) {
                                phase = GesturePhase.PINCH_ZOOM
                                velocityTracker.resetTracking()
                                prevPinchCount = 0
                            }

                            var samePinchSet = (pressedCount == prevPinchCount && pressedCount <= prevPinchIds.size)
                            if (samePinchSet) {
                                var idx = 0
                                for (i in changes.indices) {
                                    val c = changes[i]
                                    if (c.pressed) {
                                        if (!c.previousPressed || prevPinchIds[idx] != c.id.value) {
                                            samePinchSet = false
                                            break
                                        }
                                        idx++
                                    }
                                }
                            }

                            if (!samePinchSet) {
                                var idx = 0
                                for (i in changes.indices) {
                                    val c = changes[i]
                                    if (c.pressed && idx < prevPinchIds.size) {
                                        prevPinchIds[idx++] = c.id.value
                                    }
                                }
                                prevPinchCount = idx
                            } else {
                                var prevCx = 0f
                                var prevCy = 0f
                                var currCx = 0f
                                var currCy = 0f
                                var validCount = 0
                                for (i in changes.indices) {
                                    val c = changes[i]
                                    if (c.pressed && c.previousPressed) {
                                        prevCx += c.previousPosition.x
                                        prevCy += c.previousPosition.y
                                        currCx += c.position.x
                                        currCy += c.position.y
                                        validCount++
                                    }
                                }
                                if (validCount >= 2) {
                                    val invCount = 1f / validCount
                                    prevCx *= invCount
                                    prevCy *= invCount
                                    currCx *= invCount
                                    currCy *= invCount

                                    var prevSpan = 0f
                                    var currSpan = 0f
                                    for (i in changes.indices) {
                                        val c = changes[i]
                                        if (c.pressed && c.previousPressed) {
                                            prevSpan += hypot(c.previousPosition.x - prevCx, c.previousPosition.y - prevCy)
                                            currSpan += hypot(c.position.x - currCx, c.position.y - currCy)
                                        }
                                    }
                                    prevSpan *= invCount
                                    currSpan *= invCount

                                    val zoomFactor = if (prevSpan >= minPinchSpanPx && currSpan >= minPinchSpanPx) {
                                        (currSpan / prevSpan).coerceIn(0.75f, 1.35f)
                                    } else {
                                        1f
                                    }

                                    val (anchorWorldX, anchorWorldY) = screenToWorld(prevCx, prevCy)
                                    val newZ = (camZoom * zoomFactor).coerceIn(
                                        minZoom(viewSize, latestDoc),
                                        maxZoom(viewSize, latestDoc)
                                    )
                                    val invNewZ = 1f / max(newZ, 0.00001f)
                                    val rawCamX = anchorWorldX - (currCx - viewSize.width * 0.5f) * invNewZ
                                    val rawCamY = anchorWorldY - (currCy - viewSize.height * 0.5f) * invNewZ
                                    val (cx, cy) = clampCenter(rawCamX, rawCamY, newZ, viewSize, latestDoc)

                                    camZoom = newZ
                                    camX = cx
                                    camY = cy

                                    val (wx, wy) = screenToWorld(currCx, currCy)
                                    latestOnGeoMoved(wx, wy)
                                }
                            }

                            for (i in changes.indices) {
                                if (changes[i].positionChanged()) changes[i].consume()
                            }
                        } else {
                            if (phase == GesturePhase.PINCH_ZOOM) {
                                phase = GesturePhase.PINCH_LOCKED
                                velocityTracker.resetTracking()
                                prevPinchCount = 0
                                for (i in changes.indices) {
                                    if (changes[i].positionChanged()) changes[i].consume()
                                }
                                continue
                            }

                            var activeChange = changes[0]
                            var foundActive = false
                            for (i in changes.indices) {
                                val c = changes[i]
                                if (c.pressed && c.id == activePointerId) {
                                    activeChange = c
                                    foundActive = true
                                    break
                                }
                            }
                            if (!foundActive) {
                                phase = GesturePhase.PINCH_LOCKED
                                velocityTracker.resetTracking()
                                continue
                            }

                            if (phase == GesturePhase.SINGLE_DOWN) {
                                val distFromDown = hypot(
                                    activeChange.position.x - downPos.x,
                                    activeChange.position.y - downPos.y
                                )
                                if (distFromDown > touchSlopPx) {
                                    phase = GesturePhase.SINGLE_PAN
                                }
                            }

                            if (activeChange.previousPressed) {
                                val dx = activeChange.position.x - activeChange.previousPosition.x
                                val dy = activeChange.position.y - activeChange.previousPosition.y
                                if (dx != 0f || dy != 0f) {
                                    velocityTracker.addPosition(activeChange.uptimeMillis, activeChange.position)
                                    lastSingleMoveMs = activeChange.uptimeMillis
                                    if (phase == GesturePhase.SINGLE_PAN) {
                                        val invZ = 1f / max(camZoom, 0.00001f)
                                        val (cx, cy) = clampCenter(
                                            camX - dx * invZ,
                                            camY - dy * invZ,
                                            camZoom,
                                            viewSize,
                                            latestDoc
                                        )
                                        camX = cx
                                        camY = cy
                                        val (wx, wy) = screenToWorld(
                                            activeChange.position.x,
                                            activeChange.position.y
                                        )
                                        latestOnGeoMoved(wx, wy)
                                        activeChange.consume()
                                    }
                                }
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
        val doc = document
        val worldW = doc?.width ?: GeoMath.WORLD_W
        val worldH = doc?.height ?: GeoMath.WORLD_H

        // 1) Animated Deep-Navy Ocean + Real Bathymetry (preserves current palette, restores fluid currents)
        val bathyBmp = bakedTextures?.bathymetry
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            oceanShader != null &&
            oceanAgslPaint != null &&
            oceanSurfaceShader != null &&
            bathymetryShader != null &&
            bathyBmp != null &&
            !bathyBmp.isRecycled
        ) {
            oceanShader.setFloatUniform("cam_pos", camX, camY)
            oceanShader.setFloatUniform("cam_zoom", camZoom)
            oceanShader.setFloatUniform("view_size", w, h)
            oceanShader.setFloatUniform("world_size", worldW, worldH)
            oceanShader.setFloatUniform("bathy_size", bathyBmp.width.toFloat(), bathyBmp.height.toFloat())
            oceanShader.setFloatUniform("u_time", shaderTime)
            oceanShader.setIntUniform("quality", oceanShaderQuality)
            drawIntoCanvas { canvas ->
                canvas.nativeCanvas.drawRect(0f, 0f, w, h, oceanAgslPaint)
            }
        } else {
            drawRect(brush = fallbackSeaBrush)
            if (bathyBmp != null && !bathyBmp.isRecycled) {
                drawIntoCanvas { canvas ->
                    val native = canvas.nativeCanvas
                    worldDestRect.set(0f, 0f, worldW, worldH)
                    native.save()
                    native.translate(w * 0.5f, h * 0.5f)
                    native.scale(camZoom, camZoom)
                    native.translate(-camX, -camY)
                    native.drawBitmap(bathyBmp, null, worldDestRect, bitmapDrawPaint)
                    if (oceanSurfaceShader != null) {
                        val driftX = shaderTime * 18f
                        val driftY = shaderTime * 7f
                        shaderMatrix.reset()
                        shaderMatrix.setScale(2.3f, 2.3f)
                        shaderMatrix.postTranslate(driftX, driftY)
                        oceanSurfaceShader.setLocalMatrix(shaderMatrix)
                        fallbackOceanOverlayPaint.shader = oceanSurfaceShader
                        native.drawRect(-2000f, -2000f, worldW + 2000f, worldH + 2000f, fallbackOceanOverlayPaint)
                    }
                    native.restore()
                }
            }
        }

        if (doc == null) return@Canvas

        val invZoom = 1f / max(camZoom, 0.00001f)
        val halfViewW = (w * 0.5f) * invZoom
        val halfViewH = (h * 0.5f) * invZoom
        val visibleWorld = WorldRect(
            left = camX - halfViewW,
            top = camY - halfViewH,
            right = camX + halfViewW,
            bottom = camY + halfViewH
        )

        val baseFitZoom = fitZoom(IntSize(iw, ih), doc)
        val zoomRel = camZoom / max(baseFitZoom, 0.0001f)

        // 2) Continents, Regional HD Tiles & Refined Borders (cached in hardware RenderNode)
        drawIntoCanvas { canvas ->
            val native = canvas.nativeCanvas
            val node = vectorCache.renderNode
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q && node != null && native.isHardwareAccelerated) {
                if (!node.hasDisplayList() ||
                    vectorCache.needsRecord(
                        doc,
                        bakedTextures,
                        effectiveQualityLevel,
                        tileRevision,
                        camX,
                        camY,
                        camZoom,
                        iw,
                        ih,
                        selectedCountryId
                    )
                ) {
                    node.setPosition(0, 0, iw, ih)
                    val recCanvas = node.beginRecording(iw, ih)
                    drawLandLayer(recCanvas, doc, w, h, zoomRel, visibleWorld)
                    node.endRecording()
                    vectorCache.markRecorded(
                        doc,
                        bakedTextures,
                        effectiveQualityLevel,
                        tileRevision,
                        camX,
                        camY,
                        camZoom,
                        iw,
                        ih,
                        selectedCountryId
                    )
                }
                native.drawRenderNode(node)
            } else {
                drawLandLayer(native, doc, w, h, zoomRel, visibleWorld)
            }
        }

        // 3) Drastically reduced atmospheric veil ONLY at wide global zoom (keeps ocean crystal clean)
        if (cloudWispsShader != null && effectiveQualityLevel >= 1 && zoomRel < 1.38f) {
            val fade = (1f - ((zoomRel - 0.96f) / 0.42f).coerceIn(0f, 1f))
            val maxAlpha = if (effectiveQualityLevel >= 2) 11 else 8
            val cloudAlpha = (fade * maxAlpha).toInt()
            if (cloudAlpha > 1) {
                drawIntoCanvas { canvas ->
                    val native = canvas.nativeCanvas
                    val scale = 4.6f * camZoom
                    val driftX = (shaderTime * 9f - camX) * camZoom + w * 0.5f
                    val driftY = (shaderTime * 2.0f - camY) * camZoom + h * 0.5f
                    shaderMatrix.reset()
                    shaderMatrix.setScale(scale, scale)
                    shaderMatrix.postTranslate(driftX, driftY)
                    cloudWispsShader.setLocalMatrix(shaderMatrix)
                    cloudOverlayPaint.shader = cloudWispsShader
                    cloudOverlayPaint.alpha = cloudAlpha
                    native.drawRect(0f, 0f, w, h, cloudOverlayPaint)
                }
            }
        }

        // 4) Zero-allocation cached country labels with crisp dark halo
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
                labelHaloPaint.textSize = item.textSize
                labelHaloPaint.typeface = tf
                labelHaloPaint.strokeWidth = max(2.0f, item.textSize * 0.15f)

                labelFillPaint.textSize = item.textSize
                labelFillPaint.typeface = tf
                labelFillPaint.color = if (item.isChosen) selectedLabelColor else normalLabelColor

                native.drawText(item.text, item.sx, item.baselineY, labelHaloPaint)
                native.drawText(item.text, item.sx, item.baselineY, labelFillPaint)
            }
        }
    }
}
