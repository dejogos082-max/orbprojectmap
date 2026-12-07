package com.example.ui

import android.graphics.BitmapShader
import android.graphics.Canvas as AndroidCanvas
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.RectF
import android.graphics.RenderNode
import android.graphics.Shader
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
import com.example.graphics.BakedWorldTextures
import com.example.graphics.BaseMapTextures
import com.example.graphics.MapShaders
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

private class PlacedLabel(
    var text: String = "",
    var sx: Float = 0f,
    var baselineY: Float = 0f,
    var textSize: Float = 12f,
    var isChosen: Boolean = false
)

/**
 * Reusable zero-allocation cache for dynamic label placement so 60-120 FPS ocean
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

        val maxPx = 14.5f * density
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
            // Generous margin prevents label crowding at global zoom
            val left = sx - textW * 0.58f
            val top = sy - px * 0.76f
            val right = sx + textW * 0.58f
            val bottom = sy + px * 0.76f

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
 * Hardware RenderNode cache for the continents, terrain relief, coastline contact shadow,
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

    fun needsRecord(
        doc: WorldMapDocument,
        baked: BakedWorldTextures?,
        qualityLevel: Int,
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
        lastSelectedId = selectedCountryId
        lastW = w
        lastH = h
        lastCamX = camX
        lastCamY = camY
        lastCamZoom = camZoom
    }
}

/**
 * Premium strategy-map world surface (60-120 FPS):
 * 1. Continuous deep navy ocean powered by real seamless water texture + real coastal bathymetry
 * 2. Natural Earth continents clipped to rich geographic biome/mountain/hillshade/polar-ice relief
 * 3. Coastal contact shadow + distinct shoreline + fine muted national borders + warm gold selection wash
 * 4. Ultra-subtle orbital cloud wisps ONLY at global zoom (fades out cleanly on zoom-in)
 * 5. Crisp halo-outlined country labels with zero per-frame allocations
 */
@Composable
fun WorldMapCanvas(
    document: WorldMapDocument?,
    baseTextures: BaseMapTextures?,
    bakedTextures: BakedWorldTextures?,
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

    var shaderTime by remember { mutableFloatStateOf(0f) }
    var autoQualityLevel by remember { mutableIntStateOf(1) }

    val effectiveQualityLevel = qualityMode.fixedLevel ?: autoQualityLevel

    // AGSL dot-free texture-sampled ocean shader (API 33+)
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

    // Bind BitmapShaders once when textures load/re-bake (ZERO per-frame BitmapShader allocation)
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
    val terrainDetailShader = remember(baseTextures?.terrainDetail) {
        baseTextures?.terrainDetail?.let {
            BitmapShader(it, Shader.TileMode.MIRROR, Shader.TileMode.MIRROR)
        }
    }
    val cloudWispsShader = remember(baseTextures?.cloudWisps) {
        baseTextures?.cloudWisps?.let {
            BitmapShader(it, Shader.TileMode.REPEAT, Shader.TileMode.REPEAT)
        }
    }

    // Bind input shaders into AGSL ocean shader whenever bitmaps update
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

    // Reusable native paints & matrices (zero per-frame allocations)
    val bitmapDrawPaint = remember {
        Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    }
    val fallbackOceanOverlayPaint = remember {
        Paint(Paint.FILTER_BITMAP_FLAG).apply { alpha = 86 }
    }
    val detailOverlayPaint = remember {
        Paint(Paint.FILTER_BITMAP_FLAG).apply {
            xfermode = PorterDuffXfermode(PorterDuff.Mode.OVERLAY)
        }
    }
    val cloudOverlayPaint = remember {
        Paint(Paint.FILTER_BITMAP_FLAG)
    }
    val shaderMatrix = remember { Matrix() }
    val worldDestRect = remember { RectF(0f, 0f, GeoMath.WORLD_W, GeoMath.WORLD_H) }

    val fillPaint = remember {
        Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    }
    val selectedWashPaint = remember {
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.FILL
            color = Color(0x4AE0B15A).toArgb()
        }
    }
    val coastShadowPaint = remember {
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeJoin = Paint.Join.ROUND
            strokeCap = Paint.Cap.ROUND
            color = Color(0x7804111D).toArgb()
        }
    }
    val coastEdgePaint = remember {
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeJoin = Paint.Join.ROUND
            strokeCap = Paint.Cap.ROUND
            color = Color(0xAA0A202E).toArgb()
        }
    }
    val borderStrokePaint = remember {
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeJoin = Paint.Join.ROUND
            strokeCap = Paint.Cap.ROUND
            color = Color(0x66162629).toArgb()
        }
    }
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
                    } else if (smoothFps >= targetHz * 0.92f) {
                        slowAccum = 0f
                        fastAccum += rawDt
                        if (fastAccum >= 4.0f && autoQualityLevel < 2) {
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

        // 1) Coastal contact shadow (subtle grounded depth along real coastlines)
        if (effectiveQualityLevel >= 1) {
            target.save()
            target.translate(1.2f * density * invZoom, 1.5f * density * invZoom)
            coastShadowPaint.strokeWidth = 2.6f * density * invZoom
            target.drawPath(doc.allLandPath, coastShadowPaint)
            target.restore()
        }

        // 2) Continents clipped strictly to real Natural Earth coastlines
        val terrainBmp = bakedTextures?.terrainRelief
        if (terrainBmp != null) {
            target.save()
            target.clipPath(doc.allLandPath)
            target.drawBitmap(terrainBmp, null, worldDestRect, bitmapDrawPaint)

            // Zoom-adaptive topographic micro-relief detail (Ultra / High on regional & close zoom)
            if (terrainDetailShader != null && effectiveQualityLevel >= 1 && zoomRel > 1.25f) {
                val detailFade = ((zoomRel - 1.25f) / 2.2f).coerceIn(0f, 1f)
                val maxAlpha = if (effectiveQualityLevel >= 2) 56 else 36
                detailOverlayPaint.alpha = (detailFade * maxAlpha).toInt()
                shaderMatrix.reset()
                shaderMatrix.setScale(0.75f, 0.75f)
                terrainDetailShader.setLocalMatrix(shaderMatrix)
                detailOverlayPaint.shader = terrainDetailShader
                target.drawRect(
                    visibleWorld.left,
                    visibleWorld.top,
                    visibleWorld.right,
                    visibleWorld.bottom,
                    detailOverlayPaint
                )
            }

            // Ultra-subtle per-country political tint so neighbors remain quietly legible
            val countries = doc.countries
            var selectedRef: Country? = null
            for (i in countries.indices) {
                val country = countries[i]
                if (!country.bbox.intersects(visibleWorld)) continue
                if (country.id == selectedCountryId) {
                    selectedRef = country
                    continue
                }
                val shift = GeoMath.shade(country.id)
                if (shift != 0) {
                    val alpha = (abs(shift) * 2).coerceIn(4, 16)
                    fillPaint.color = if (shift > 0) {
                        (alpha shl 24) or 0x00F6F2E0
                    } else {
                        (alpha shl 24) or 0x000A1B16
                    }
                    target.drawPath(country.fillPath, fillPaint)
                }
            }

            // Translucent warm gold highlight on selected country (keeps mountain relief visible!)
            if (selectedRef != null) {
                target.drawPath(selectedRef.fillPath, selectedWashPaint)
            }
            target.restore()
        } else {
            // Instant startup fallback before ~150ms background terrain bake finishes
            val countries = doc.countries
            for (i in countries.indices) {
                val country = countries[i]
                if (!country.bbox.intersects(visibleWorld)) continue
                val isSelected = country.id == selectedCountryId
                fillPaint.color = (if (isSelected) country.selectedColor else country.baseColor).toArgb()
                target.drawPath(country.fillPath, fillPaint)
            }
        }

        // 3) Thin, elegant national borders (muted dark slate, never thick cartoon white)
        borderStrokePaint.strokeWidth = max(0.85f * density, 0.85f) * invZoom
        val tiles = doc.borderTiles
        for (i in tiles.indices) {
            val tile = tiles[i]
            if (!tile.bbox.intersects(visibleWorld)) continue
            target.drawPath(tile.borderPath, borderStrokePaint)
        }

        // 4) Defined dark-teal coastal shoreline separating land & sea
        coastEdgePaint.strokeWidth = max(1.15f * density, 1.1f) * invZoom
        target.drawPath(doc.allLandPath, coastEdgePaint)

        // 5) Crisp luminous gold border for selected country on top
        if (selectedCountryId != null) {
            val countries = doc.countries
            for (i in countries.indices) {
                val c = countries[i]
                if (c.id == selectedCountryId) {
                    selectedBorderPaint.strokeWidth = (2.1f * density) * invZoom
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
        val doc = document
        val worldW = doc?.width ?: GeoMath.WORLD_W
        val worldH = doc?.height ?: GeoMath.WORLD_H

        // 1) Continuous Deep Navy Ocean + Real Coastal Bathymetry (ZERO dots, ZERO cyan blobs)
        val bathyBmp = bakedTextures?.bathymetry
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            oceanShader != null &&
            oceanAgslPaint != null &&
            oceanSurfaceShader != null &&
            bathymetryShader != null &&
            bathyBmp != null
        ) {
            oceanShader.setFloatUniform("cam_pos", camX, camY)
            oceanShader.setFloatUniform("cam_zoom", camZoom)
            oceanShader.setFloatUniform("view_size", w, h)
            oceanShader.setFloatUniform("world_size", worldW, worldH)
            oceanShader.setFloatUniform("bathy_size", bathyBmp.width.toFloat(), bathyBmp.height.toFloat())
            oceanShader.setFloatUniform("u_time", shaderTime)
            oceanShader.setIntUniform("quality", effectiveQualityLevel)
            drawIntoCanvas { canvas ->
                canvas.nativeCanvas.drawRect(0f, 0f, w, h, oceanAgslPaint)
            }
        } else {
            // Fallback for API 24-32 or initial warmup frame: deep navy + real bathymetry + seamless water
            drawRect(brush = fallbackSeaBrush)
            if (bathyBmp != null) {
                drawIntoCanvas { canvas ->
                    val native = canvas.nativeCanvas
                    worldDestRect.set(0f, 0f, worldW, worldH)
                    native.save()
                    native.translate(w * 0.5f, h * 0.5f)
                    native.scale(camZoom, camZoom)
                    native.translate(-camX, -camY)
                    native.drawBitmap(bathyBmp, null, worldDestRect, bitmapDrawPaint)
                    if (oceanSurfaceShader != null) {
                        val drift = if (effectiveQualityLevel > 0) shaderTime * 6f else 0f
                        shaderMatrix.reset()
                        shaderMatrix.setScale(2.4f, 2.4f)
                        shaderMatrix.postTranslate(drift, drift * 0.35f)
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

        // 2) Strategy-map Continents, Relief, Coastlines & Borders (cached in hardware RenderNode!)
        drawIntoCanvas { canvas ->
            val native = canvas.nativeCanvas
            val node = vectorCache.renderNode
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q && node != null && native.isHardwareAccelerated) {
                if (!node.hasDisplayList() ||
                    vectorCache.needsRecord(doc, bakedTextures, effectiveQualityLevel, camX, camY, camZoom, iw, ih, selectedCountryId)
                ) {
                    node.setPosition(0, 0, iw, ih)
                    val recCanvas = node.beginRecording(iw, ih)
                    drawLandLayer(recCanvas, doc, w, h, zoomRel, visibleWorld)
                    node.endRecording()
                    vectorCache.markRecorded(doc, bakedTextures, effectiveQualityLevel, camX, camY, camZoom, iw, ih, selectedCountryId)
                }
                native.drawRenderNode(node)
            } else {
                drawLandLayer(native, doc, w, h, zoomRel, visibleWorld)
            }
        }

        // 3) Ultra-subtle orbital cloud wisps ONLY at global zoom (zoomRel < 1.85, skipped in Leve)
        if (cloudWispsShader != null && effectiveQualityLevel >= 1 && zoomRel < 1.85f) {
            val fade = (1f - ((zoomRel - 1.05f) / 0.80f).coerceIn(0f, 1f))
            val maxAlpha = if (effectiveQualityLevel >= 2) 38 else 26 // ~10-15% ethereal mist
            val cloudAlpha = (fade * maxAlpha).toInt()
            if (cloudAlpha > 2) {
                drawIntoCanvas { canvas ->
                    val native = canvas.nativeCanvas
                    val scale = 4.2f * camZoom
                    val driftX = (shaderTime * 11f - camX) * camZoom + w * 0.5f
                    val driftY = (shaderTime * 2.5f - camY) * camZoom + h * 0.5f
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

        // 4) Zero-allocation cached country labels with crisp dark halo for high legibility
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
                labelHaloPaint.strokeWidth = max(2.2f, item.textSize * 0.16f)

                labelFillPaint.textSize = item.textSize
                labelFillPaint.typeface = tf
                labelFillPaint.color = if (item.isChosen) selectedLabelColor else normalLabelColor

                native.drawText(item.text, item.sx, item.baselineY, labelHaloPaint)
                native.drawText(item.text, item.sx, item.baselineY, labelFillPaint)
            }
        }
    }
}
