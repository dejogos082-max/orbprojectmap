package com.example.ui

import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.Canvas as AndroidCanvas
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.os.Build
import android.os.SystemClock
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
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.BuildConfig
import com.example.geo.Country
import com.example.geo.GeoMath
import com.example.geo.WorldMapDocument
import com.example.geo.WorldRect
import com.example.graphics.BakedWorldTextures
import com.example.graphics.BaseMapTextures
import com.example.graphics.CapitalLandmarkRepository
import com.example.graphics.MapShaders
import com.example.graphics.RegionalTileManager
import com.example.graphics.WorldTextureBaker
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.StateFlow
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

/**
 * High-performance ORBE strategy-map world surface (60-120 FPS zero-stutter pan):
 * 1. Animated deep-navy ocean with real bathymetry & fluid currents/swells (preserved)
 * 2. High-resolution pre-baked ARGB_8888 continents with refined low-profile relief, biome-matched
 *    urban fabric at verified capitals/cities, and crisp pre-baked borders
 * 3. Settled-camera 8x4 Regional HD Tiles for Medium/High (and deep-zoom Ultra when budget permits)
 * 4. Crisp luminous gold vector highlight strictly on the single selected country
 * 5. Strictly fixed screen-space country labels (never zoom-scaled) + discrete capital markers on zoom
 */
@Composable
fun WorldMapCanvas(
    document: WorldMapDocument?,
    baseTextures: BaseMapTextures?,
    bakedTextures: BakedWorldTextures?,
    regionalTileManager: RegionalTileManager?,
    tileRevisionFlow: StateFlow<Int>,
    capitalLandmarkRepository: CapitalLandmarkRepository? = null,
    landmarksLoadedFlow: StateFlow<Boolean>? = null,
    selectedCountryId: String?,
    qualityMode: QualityMode,
    displayRefreshHz: Float,
    flyToRequest: FlyToRequest?,
    resetViewToken: Long,
    zoomStepRequest: ZoomStepRequest?,
    onMapTapped: (Float, Float) -> Unit,
    onGeoMoved: (Float, Float) -> Unit,
    onCameraMovingChanged: (Boolean) -> Unit,
    onViewportChanged: (visibleWorld: WorldRect, zoomRel: Float, panDirX: Float, panDirY: Float) -> Unit,
    onTelemetryUpdated: (fps: Int, frameMs: Float, refreshHz: Int, activeQualityLevel: Int) -> Unit,
    modifier: Modifier = Modifier
) {
    val scope = rememberCoroutineScope()
    val density = LocalDensity.current.density
    val lifecycleOwner = LocalLifecycleOwner.current
    val tileRevision by tileRevisionFlow.collectAsStateWithLifecycle()
    val landmarksLoaded = if (landmarksLoadedFlow != null) {
        landmarksLoadedFlow.collectAsStateWithLifecycle().value
    } else {
        false
    }

    val latestOnTap by rememberUpdatedState(onMapTapped)
    val latestOnGeoMoved by rememberUpdatedState(onGeoMoved)
    val latestOnCameraMoving by rememberUpdatedState(onCameraMovingChanged)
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

    var isGestureActive by remember { mutableStateOf(false) }
    var isAnimatingCamera by remember { mutableStateOf(false) }
    var settledZoomTrigger by remember { mutableIntStateOf(0) }
    val isCameraMoving = isGestureActive || isAnimatingCamera

    var flyJob by remember { mutableStateOf<Job?>(null) }

    // Throttle geo coordinate readout to ~12 Hz while actively panning/pinching/flinging
    val lastGeoEmitMs = remember { longArrayOf(0L) }
    fun emitGeo(wx: Float, wy: Float, force: Boolean = false) {
        val now = SystemClock.uptimeMillis()
        if (force || now - lastGeoEmitMs[0] >= 80L) {
            lastGeoEmitMs[0] = now
            latestOnGeoMoved(wx, wy)
        }
    }

    LaunchedEffect(isCameraMoving) {
        latestOnCameraMoving(isCameraMoving)
    }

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

    val effectiveQualityLevel = qualityMode.tier
    val oceanShaderQuality = bakedTextures?.qualityTier ?: effectiveQualityLevel

    // Coordinated CoastSdf prepared and cached inside MapAssetCoordinator alongside terrain textures
    val coastSdfBitmap = bakedTextures?.coastSdf?.takeIf { !it.isRecycled }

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

    // Bind BitmapShaders synchronously inside remember so the VERY FIRST frame has valid GPU inputs
    val oceanSurfaceShader = remember(baseTextures?.oceanSurface) {
        baseTextures?.oceanSurface?.takeIf { !it.isRecycled }?.let {
            BitmapShader(it, Shader.TileMode.MIRROR, Shader.TileMode.MIRROR)
        }
    }
    val coastSdfShader = remember(coastSdfBitmap) {
        coastSdfBitmap?.takeIf { !it.isRecycled }?.let {
            BitmapShader(it, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP)
        }
    }
    val cloudWispsShader = remember(baseTextures?.cloudWisps) {
        baseTextures?.cloudWisps?.takeIf { !it.isRecycled }?.let {
            BitmapShader(it, Shader.TileMode.REPEAT, Shader.TileMode.REPEAT)
        }
    }

    val oceanShaderReady = remember(oceanShader, oceanSurfaceShader, coastSdfShader) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            oceanShader != null &&
            oceanSurfaceShader != null &&
            coastSdfShader != null
        ) {
            oceanShader.setInputShader("ocean_tex", oceanSurfaceShader)
            oceanShader.setInputShader("coast_sdf", coastSdfShader)
            true
        } else {
            false
        }
    }

    // Fase 3A: relevo sombreado no shader (Ultra em Android 13+) com binding síncrono zero-race
    val reliefShader = remember {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) MapShaders.createReliefShader() else null
    }
    val reliefPaint = remember { Paint() }
    val reliefShaderReady = remember(reliefShader, bakedTextures, baseTextures) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            reliefShader != null &&
            bakedTextures != null &&
            baseTextures != null
        ) {
            val color = bakedTextures.terrainRelief.takeIf { !it.isRecycled }
            val height = bakedTextures.heightMap?.takeIf { !it.isRecycled }
            val detail = baseTextures.terrainDetail.takeIf { !it.isRecycled }
            val micro = baseTextures.terrainMicro.takeIf { !it.isRecycled }
            if (color != null && height != null && detail != null && micro != null) {
                reliefShader.setInputShader("color_tex", BitmapShader(color, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP))
                reliefShader.setInputShader("height_tex", BitmapShader(height, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP))
                reliefShader.setInputShader("detail_tex", BitmapShader(detail, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP))
                reliefShader.setInputShader("micro_tex", BitmapShader(micro, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP))
                true
            } else {
                false
            }
        } else {
            false
        }
    }

    val labelEngine = remember { ScreenSpaceLabelEngine() }

    val normalTypeface = remember { Typeface.create(Typeface.SANS_SERIF, Typeface.NORMAL) }
    val boldTypeface = remember { Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD) }

    // Reusable native paints & rects (zero per-frame allocations)
    val bitmapDrawPaint = remember {
        Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    }
    val landmarkPaint = remember {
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
    val landmarkDestRect = remember { RectF() }
    val placedLandmarkX = remember { FloatArray(192) }
    val placedLandmarkY = remember { FloatArray(192) }
    val placedLandmarkR = remember { FloatArray(192) }
    val drawnLandmarkIds = remember { HashSet<String>(48) }
    val selectedPillRect = remember { RectF() }

    val fillPaint = remember {
        Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    }
    val selectedWashPaint = remember {
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.FILL
            color = Color(0x4AE0B15A).toArgb()
        }
    }
    // Fase 2: contorno vetorial de países e costa (espessura fixa em pixels de tela)
    val vectorBorderPaint = remember {
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeJoin = Paint.Join.ROUND
            strokeCap = Paint.Cap.ROUND
            color = Color(0x6A10212C).toArgb()
        }
    }
    // Fallback border stroke used ONLY briefly if baked bitmap is unavailable
    val fallbackBorderPaint = remember {
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeJoin = Paint.Join.ROUND
            strokeCap = Paint.Cap.ROUND
            color = Color(0x4815262A).toArgb()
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
            color = Color(0xCC071620).toArgb()
            textAlign = Paint.Align.CENTER
            typeface = normalTypeface
        }
    }
    val selectedPillFillPaint = remember {
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.FILL
            color = Color(0xCE081B2C).toArgb()
        }
    }
    val selectedPillBorderPaint = remember {
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            color = Color(0xB8E0B15A).toArgb()
        }
    }
    val capitalOuterPaint = remember {
        Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    }
    val capitalRingPaint = remember {
        Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    }
    val capitalCorePaint = remember {
        Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    }

    val normalLabelColor = remember { Color(0xF2EDF4EE).toArgb() }
    val selectedLabelColor = remember { Color(0xFFFFE7A8).toArgb() }
    val capitalLabelColor = remember { Color(0xE8D8E3DC).toArgb() }
    val selectedCapitalLabelColor = remember { Color(0xF5F2D289).toArgb() }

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
        var sampleAccumSec = 0f
        var sampleFrames = 0

        while (isAppResumed) {
            withFrameNanos { now ->
                if (prevNanos == 0L) {
                    prevNanos = now
                    return@withFrameNanos
                }
                val rawDt = ((now - prevNanos) / 1_000_000_000f).coerceIn(0.0002f, 0.1f)
                prevNanos = now
                shaderTime += rawDt

                sampleAccumSec += rawDt
                sampleFrames++

                val displayHz = latestRefreshHz.coerceAtLeast(60f)
                if (sampleAccumSec >= 0.25f) {
                    val avgFps = (sampleFrames / sampleAccumSec).coerceAtLeast(1f)
                    val avgMs = (sampleAccumSec / sampleFrames) * 1000f
                    val activeQ = latestQualityMode.tier
                    latestOnTelemetry(avgFps.roundToInt(), avgMs, displayHz.roundToInt(), activeQ)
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
        isAnimatingCamera = false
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
        emitGeo(wx, wy, force = true)
        settledZoomTrigger++
    }

    fun resetCameraNow() {
        flyJob?.cancel()
        isAnimatingCamera = false
        camZoom = fitZoom(viewSize, latestDoc)
        camX = (latestDoc?.width ?: GeoMath.WORLD_W) * 0.5f
        camY = (latestDoc?.height ?: GeoMath.WORLD_H) * 0.5f
    }

    // Stream regional HD tiles STRICTLY AFTER camera stops moving (260ms settle debounce; zero CPU work while panning!)
    var prevStreamCamX by remember { mutableFloatStateOf(GeoMath.WORLD_W * 0.5f) }
    var prevStreamCamY by remember { mutableFloatStateOf(GeoMath.WORLD_H * 0.5f) }
    LaunchedEffect(isCameraMoving, settledZoomTrigger, viewSize, document, bakedTextures) {
        if (isCameraMoving) return@LaunchedEffect
        val doc = document ?: return@LaunchedEffect
        if (viewSize.width < 2 || viewSize.height < 2) return@LaunchedEffect
        delay(260L)
        if (isCameraMoving) return@LaunchedEffect
        val baseFit = fitZoom(viewSize, doc)
        val zoomRel = camZoom / max(baseFit, 0.0001f)
        if (zoomRel >= RegionalTileManager.MIN_STREAM_ZOOM_REL) {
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
                isAnimatingCamera = true
                try {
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
                } finally {
                    isAnimatingCamera = false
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
            isAnimatingCamera = true
            try {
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
            } finally {
                isAnimatingCamera = false
            }
        }
    }

    fun drawReliefLayer(target: AndroidCanvas, doc: WorldMapDocument, w: Float, h: Float) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return
        val rs = reliefShader ?: return
        val terrain = bakedTextures?.terrainRelief?.takeIf { !it.isRecycled } ?: return
        val calib = WorldTextureBaker.reliefCalibrationForTier(WorldTextureBaker.TIER_ULTRA, false)
        val bs = baseTextures ?: return
        val detailTex = bs.terrainDetail.takeIf { !it.isRecycled } ?: return
        val microTex = bs.terrainMicro.takeIf { !it.isRecycled } ?: return
        rs.setFloatUniform("det_size", detailTex.width.toFloat(), detailTex.height.toFloat())
        rs.setFloatUniform("mic_size", microTex.width.toFloat(), microTex.height.toFloat())
        rs.setFloatUniform("cam_pos", camX, camY)
        rs.setFloatUniform("cam_zoom", camZoom)
        rs.setFloatUniform("view_size", w, h)
        rs.setFloatUniform("world_size", doc.width, doc.height)
        rs.setFloatUniform("tex_size", terrain.width.toFloat(), terrain.height.toFloat())
        rs.setFloatUniform("shade_gain", calib.shadeGain)
        rs.setFloatUniform("slope_scale", calib.slopeScale)
        rs.setFloatUniform("crevice_gain", calib.creviceGain)
        rs.setFloatUniform("detail_weight", calib.detailWeight)
        rs.setFloatUniform("micro_weight", calib.microWeight)
        rs.setFloatUniform("min_shade", calib.minShade)
        rs.setFloatUniform("max_shade", calib.maxShade)
        reliefPaint.shader = rs
        // Drawn directly in Compose local Canvas screen coordinates (identical to oceanAgslPaint,
        // avoiding RecordingCanvas.setMatrix(Matrix()) which breaks window inset alignment!).
        target.drawRect(0f, 0f, w, h, reliefPaint)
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

        val baked = bakedTextures
        val terrainBmp = baked?.terrainRelief?.takeIf { !it.isRecycled }
        val useAgslRelief = terrainBmp != null &&
            reliefShaderReady &&
            baked.heightMap != null &&
            !baked.heightMap.isRecycled

        // 1a) Ultra AGSL relief layer rendered in local screen space BEFORE world transform
        if (useAgslRelief) {
            drawReliefLayer(target, doc, w, h)
        }

        target.save()
        target.translate(w * 0.5f, h * 0.5f)
        target.scale(camZoom, camZoom)
        target.translate(-camX, -camY)

        if (terrainBmp != null) {
            // 1b) Standard pre-baked ARGB_8888 continents (when not using Ultra AGSL shader)
            if (!useAgslRelief) {
                target.drawBitmap(terrainBmp, null, worldDestRect, bitmapDrawPaint)
            }

            // Regional HD close-zoom tiles for Medium/High (and ultra-close zoom on Ultra)
            val tileMinZoom = if (baked.qualityTier >= WorldTextureBaker.TIER_ULTRA) 3.20f else 2.20f
            if (baked.qualityTier >= WorldTextureBaker.TIER_MEDIUM && zoomRel >= tileMinZoom && regionalTileManager != null) {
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

            // (Capital satellite overlay removed — replaced by pre-generated 3D architectural miniatures in screen pass)

            // Fase 2: fronteiras e costa em vetor, sempre nítidas (1 dp de espessura, independente do zoom)
            vectorBorderPaint.strokeWidth = (1.0f * density) * invZoom
            val borderTilesVec = doc.borderTiles
            for (i in borderTilesVec.indices) {
                val tile = borderTilesVec[i]
                if (!tile.bbox.intersects(visibleWorld)) continue
                target.drawPath(tile.borderPath, vectorBorderPaint)
            }

            // 2) Warm translucent gold wash + luminous gold border strictly on the single selected country
            if (selectedCountryId != null) {
                val countries = doc.countries
                for (i in countries.indices) {
                    val country = countries[i]
                    if (country.id == selectedCountryId) {
                        target.drawPath(country.fillPath, selectedWashPaint)
                        selectedBorderPaint.strokeWidth = (1.95f * density) * invZoom
                        target.drawPath(country.strokePath, selectedBorderPaint)
                        break
                    }
                }
            }

            // 3) Pre-generated 3D miniature landmarks fixed physically in world-space terrain coordinates
            //    (strictly anchored to ground scale — NEVER tracks/inflates with camera zoom)
            drawnLandmarkIds.clear()
            if (capitalLandmarkRepository != null) {
                var placedCount = 0
                val maxPlace = placedLandmarkX.size

                fun tryDrawWorldLandmark(country: Country, isSel: Boolean) {
                    if (placedCount >= maxPlace) return
                    val cap = country.capitalCoord ?: return
                    val minSpan = min(country.bbox.width, country.bbox.height)
                    val worldSize = CapitalLandmarkRepository.computeLandmarkWorldSize(minSpan)
                    val halfW = worldSize * 0.5f

                    // Cull outside visible world bounds
                    if (cap.worldX + halfW < visibleWorld.left ||
                        cap.worldX - halfW > visibleWorld.right ||
                        cap.worldY + worldSize * 0.25f < visibleWorld.top ||
                        cap.worldY - worldSize > visibleWorld.bottom
                    ) return

                    // Purely physical screen projection of the fixed world-space footprint:
                    // stays completely invisible at distant global views, then reveals smoothly
                    // as the ground itself approaches legible scale.
                    val projectedDp = (worldSize * camZoom) / max(density, 0.5f)
                    val alphaF = ((projectedDp - 4.5f) / 6.5f).coerceIn(0f, 1f)
                    if (alphaF <= 0.03f) return

                    // Prevent twin-capital overlap in world coordinates (selected country always wins)
                    if (!isSel) {
                        for (j in 0 until placedCount) {
                            val minWorldDist = (halfW + placedLandmarkR[j]) * 0.65f
                            val ddx = cap.worldX - placedLandmarkX[j]
                            val ddy = cap.worldY - placedLandmarkY[j]
                            if (ddx * ddx + ddy * ddy < minWorldDist * minWorldDist) return
                        }
                    }

                    val bmp = capitalLandmarkRepository.getLandmarkBitmap(country.id, cap.lon, cap.lat) ?: return
                    if (bmp.isRecycled) return

                    // Plant building base & soft NW->SE ground contact shadow directly on (cap.worldX, cap.worldY)
                    val topY = cap.worldY - worldSize * 0.84f
                    landmarkDestRect.set(
                        cap.worldX - halfW,
                        topY,
                        cap.worldX + halfW,
                        topY + worldSize
                    )
                    landmarkPaint.colorFilter = capitalLandmarkRepository.getLandmarkColorFilter(country.id)
                    landmarkPaint.alpha = (alphaF * 255f).roundToInt().coerceIn(0, 255)
                    target.drawBitmap(bmp, null, landmarkDestRect, landmarkPaint)

                    placedLandmarkX[placedCount] = cap.worldX
                    placedLandmarkY[placedCount] = cap.worldY
                    placedLandmarkR[placedCount] = halfW
                    placedCount++
                    if (projectedDp >= 10.0f && alphaF >= 0.45f) {
                        drawnLandmarkIds.add(country.id)
                    }
                }

                // Draw selected country first so its landmark always takes priority in tight capital clusters
                if (selectedCountryId != null) {
                    val selCountry = doc.countries.firstOrNull { it.id == selectedCountryId }
                    if (selCountry != null) {
                        tryDrawWorldLandmark(selCountry, isSel = true)
                    }
                }
                val countries = doc.countries
                for (i in countries.indices) {
                    val c = countries[i]
                    if (c.id == selectedCountryId) continue
                    val cap = c.capitalCoord ?: continue
                    if (!visibleWorld.contains(cap.worldX, cap.worldY) && !c.bbox.intersects(visibleWorld)) continue
                    tryDrawWorldLandmark(c, isSel = false)
                }
                landmarkPaint.colorFilter = null
            }
        } else {
            // Brief startup fallback before baked terrain texture is ready
            drawnLandmarkIds.clear()
            val countries = doc.countries
            for (i in countries.indices) {
                val country = countries[i]
                if (!country.bbox.intersects(visibleWorld)) continue
                val isSelected = country.id == selectedCountryId
                fillPaint.color = (if (isSelected) country.selectedColor else country.baseColor).toArgb()
                target.drawPath(country.fillPath, fillPaint)
            }
            fallbackBorderPaint.strokeWidth = max(0.58f * density, 0.58f) * invZoom
            val tiles = doc.borderTiles
            for (i in tiles.indices) {
                val tile = tiles[i]
                if (!tile.bbox.intersects(visibleWorld)) continue
                target.drawPath(tile.borderPath, fallbackBorderPaint)
            }
        }

        target.restore()
    }

    // Fase 0: overlay de medição de densidade de texels (só em builds de debug)
    val debugTextPaint = remember {
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = android.graphics.Color.WHITE
            typeface = Typeface.MONOSPACE
        }
    }
    val debugBgPaint = remember {
        Paint().apply { color = 0xB0000000.toInt() }
    }
    fun drawTexelDebug(
        native: AndroidCanvas,
        w: Float,
        h: Float,
        zoomRel: Float,
        doc: WorldMapDocument,
        tier: Int,
        terrainTexelsWide: Int?,
        sdfTexelsWide: Int?
    ) {
        val tileActive = tier >= WorldTextureBaker.TIER_MEDIUM &&
            zoomRel >= (if (tier >= WorldTextureBaker.TIER_ULTRA) 3.20f else 2.20f)
        val lines = TexelDensityReport.build(
            zoomPxPerUnit = camZoom,
            worldWidth = doc.width,
            terrainTexelsWide = terrainTexelsWide,
            sdfTexelsWide = sdfTexelsWide,
            tileTexelsWide = if (tileActive) WorldTextureBaker.tileSizeFor(tier) else null,
            tileWorldWidth = doc.width / WorldTextureBaker.TILE_GRID_COLS
        )
        val lineH = 16f * density
        val pad = 8f * density
        debugTextPaint.textSize = 12f * density
        var maxTextW = 0f
        for (line in lines) maxTextW = max(maxTextW, debugTextPaint.measureText(line))
        val boxBottom = h - pad
        val boxTop = boxBottom - (lines.size * lineH + pad * 2f)
        native.drawRect(pad, boxTop, pad * 2f + maxTextW + pad, boxBottom, debugBgPaint)
        for (i in lines.indices) {
            native.drawText(lines[i], pad * 2f, boxTop + pad + (i + 1) * lineH - 4f * density, debugTextPaint)
        }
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
                    isAnimatingCamera = false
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
                            isGestureActive = false
                            val releaseMs = changes.maxOfOrNull { it.uptimeMillis } ?: lastSingleMoveMs
                            when (phase) {
                                GesturePhase.SINGLE_DOWN -> {
                                    val (wx, wy) = screenToWorld(downPos.x, downPos.y)
                                    latestOnTap(wx, wy)
                                }
                                GesturePhase.SINGLE_PAN -> {
                                    emitGeo(camX, camY, force = true)
                                    if (releaseMs - lastSingleMoveMs <= 90L) {
                                        val vel = velocityTracker.calculateVelocity()
                                        val speed = hypot(vel.x, vel.y)
                                        if (speed.isFinite() && speed >= minFlingSpeedPx) {
                                            val clampedSpeed = min(speed, maxFlingSpeedPx)
                                            val dirX = vel.x / speed
                                            val dirY = vel.y / speed
                                            flyJob?.cancel()
                                            flyJob = scope.launch {
                                                isAnimatingCamera = true
                                                try {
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
                                                            emitGeo(cx, cy, force = false)
                                                            if (hitBothBounds) {
                                                                coroutineContext.cancel()
                                                            }
                                                        }
                                                    }
                                                } finally {
                                                    isAnimatingCamera = false
                                                    emitGeo(camX, camY, force = true)
                                                }
                                            }
                                        }
                                    }
                                }
                                GesturePhase.PINCH_ZOOM,
                                GesturePhase.PINCH_LOCKED -> {
                                    emitGeo(camX, camY, force = true)
                                }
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
                                isGestureActive = true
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
                                    emitGeo(wx, wy, force = false)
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
                                    isGestureActive = true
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
                                        emitGeo(wx, wy, force = false)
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
        val sdfBmp = coastSdfBitmap
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            oceanShaderReady &&
            oceanShader != null &&
            oceanAgslPaint != null &&
            sdfBmp != null &&
            !sdfBmp.isRecycled
        ) {
            oceanShader.setFloatUniform("cam_pos", camX, camY)
            oceanShader.setFloatUniform("cam_zoom", camZoom)
            oceanShader.setFloatUniform("view_size", w, h)
            oceanShader.setFloatUniform("world_size", worldW, worldH)
            oceanShader.setFloatUniform("sdf_size", sdfBmp.width.toFloat(), sdfBmp.height.toFloat())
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

        // 2) Continents & Regional HD Tiles
        @Suppress("UNUSED_VARIABLE")
        val observedTileRev = tileRevision
        @Suppress("UNUSED_VARIABLE")
        val observedLandmarks = landmarksLoaded
        drawIntoCanvas { canvas ->
            drawLandLayer(canvas.nativeCanvas, doc, w, h, zoomRel, visibleWorld)
        }

        // 3) Drastically reduced atmospheric veil ONLY at wide global zoom (keeps ocean crystal clean)
        if (cloudWispsShader != null && oceanShaderQuality >= WorldTextureBaker.TIER_MEDIUM && zoomRel < 1.38f) {
            val fade = (1f - ((zoomRel - 0.96f) / 0.42f).coerceIn(0f, 1f))
            val maxAlpha = when {
                oceanShaderQuality >= WorldTextureBaker.TIER_ULTRA -> 10
                oceanShaderQuality >= WorldTextureBaker.TIER_HIGH -> 8
                else -> 6
            }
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

        // 4) Fixed screen-space country labels (NEVER scaled with zoom) + discrete zoom-revealed capitals
        labelEngine.ensureUpToDate(
            doc = doc,
            camX = camX,
            camY = camY,
            camZoom = camZoom,
            zoomRel = zoomRel,
            w = w,
            h = h,
            density = density,
            selectedCountryId = selectedCountryId,
            visibleWorld = visibleWorld,
            isCameraMoving = isCameraMoving
        )
        drawIntoCanvas { canvas ->
            val native = canvas.nativeCanvas

            // 4a) Discrete verified capital markers & names (dots yield cleanly when world-anchored 3D structure is visible)
            val capTotal = labelEngine.capitalCount
            val caps = labelEngine.placedCapitals
            val capTextSize = ScreenSpaceLabelEngine.fixedCapitalLabelPx(density)
            for (i in 0 until capTotal) {
                val cap = caps[i]
                val a255 = (cap.alpha * 255f).roundToInt().coerceIn(0, 255)
                if (a255 <= 4) continue

                val has3dLandmark = drawnLandmarkIds.contains(cap.countryId)
                if (!has3dLandmark) {
                    val outerR = (if (cap.isSelectedCountry) 4.2f else 3.0f) * density
                    val coreR = (if (cap.isSelectedCountry) 1.8f else 1.3f) * density

                    capitalOuterPaint.color = ((a255 * 190 / 255) shl 24) or 0x00071722
                    native.drawCircle(cap.sx, cap.sy, outerR + 0.8f * density, capitalOuterPaint)

                    capitalRingPaint.strokeWidth = (if (cap.isSelectedCountry) 1.25f else 0.95f) * density
                    capitalRingPaint.color = (a255 shl 24) or (if (cap.isSelectedCountry) 0x00F0C56E else 0x00DCE6DF)
                    native.drawCircle(cap.sx, cap.sy, outerR, capitalRingPaint)

                    capitalCorePaint.color = (a255 shl 24) or (if (cap.isSelectedCountry) 0x00FFE8AA else 0x00F5F8F4)
                    native.drawCircle(cap.sx, cap.sy, coreR, capitalCorePaint)
                }

                if (cap.showName) {
                    labelHaloPaint.textSize = capTextSize
                    labelHaloPaint.typeface = normalTypeface
                    labelHaloPaint.strokeWidth = max(1.8f, capTextSize * 0.16f)
                    labelHaloPaint.alpha = (a255 * 205) / 255

                    labelFillPaint.textSize = capTextSize
                    labelFillPaint.typeface = normalTypeface
                    labelFillPaint.color = if (cap.isSelectedCountry) selectedCapitalLabelColor else capitalLabelColor
                    labelFillPaint.alpha = a255

                    native.drawText(cap.capitalName, cap.sx, cap.nameBaselineY, labelHaloPaint)
                    native.drawText(cap.capitalName, cap.sx, cap.nameBaselineY, labelFillPaint)
                }
            }

            // Reset alpha after capital markers
            labelHaloPaint.alpha = 204
            labelFillPaint.alpha = 255

            // 4b) Non-selected country labels first (fixed constant screen-space dp)
            val total = labelEngine.labelCount
            val items = labelEngine.placedLabels
            var selectedSlot: PlacedCountryLabel? = null
            for (i in 0 until total) {
                val item = items[i]
                if (item.isSelected) {
                    selectedSlot = item
                    continue
                }
                labelHaloPaint.textSize = item.textSizePx
                labelHaloPaint.typeface = normalTypeface
                labelHaloPaint.strokeWidth = max(2.0f, item.textSizePx * 0.16f)

                labelFillPaint.textSize = item.textSizePx
                labelFillPaint.typeface = normalTypeface
                labelFillPaint.color = normalLabelColor

                native.drawText(item.text, item.sx, item.baselineY, labelHaloPaint)
                native.drawText(item.text, item.sx, item.baselineY, labelFillPaint)
            }

            // 4c) Selected country fixed screen-space HUD-safe badge on top (never clipped or zoom-scaled)
            if (selectedSlot != null) {
                val pillRadius = 8f * density
                selectedPillRect.set(
                    selectedSlot.sx - selectedSlot.boxHalfW,
                    selectedSlot.sy - selectedSlot.boxHalfH,
                    selectedSlot.sx + selectedSlot.boxHalfW,
                    selectedSlot.sy + selectedSlot.boxHalfH
                )
                native.drawRoundRect(selectedPillRect, pillRadius, pillRadius, selectedPillFillPaint)
                selectedPillBorderPaint.strokeWidth = 1.05f * density
                native.drawRoundRect(selectedPillRect, pillRadius, pillRadius, selectedPillBorderPaint)

                labelFillPaint.textSize = selectedSlot.textSizePx
                labelFillPaint.typeface = boldTypeface
                labelFillPaint.color = selectedLabelColor
                native.drawText(selectedSlot.text, selectedSlot.sx, selectedSlot.baselineY, labelFillPaint)
            }
        }

        if (BuildConfig.DEBUG) {
            drawIntoCanvas { canvas ->
                drawTexelDebug(
                    native = canvas.nativeCanvas,
                    w = w,
                    h = h,
                    zoomRel = zoomRel,
                    doc = doc,
                    tier = oceanShaderQuality,
                    terrainTexelsWide = bakedTextures?.terrainRelief?.width,
                    sdfTexelsWide = coastSdfBitmap?.width
                )
            }
        }
    }
}
