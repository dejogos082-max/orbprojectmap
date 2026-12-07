package com.example.graphics

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import com.example.R
import com.example.geo.GeoMath
import com.example.geo.WorldMapDocument
import com.example.geo.WorldRect
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import kotlin.coroutines.coroutineContext
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Bundled seamless tileable textures loaded once on Dispatchers.IO with mipmaps enabled,
 * plus cached pixel buffers so on-demand regional HD tiles bake with zero repeated allocations.
 */
data class BaseMapTextures(
    val oceanSurface: Bitmap,
    val terrainDetail: Bitmap,
    val polarIce: Bitmap,
    val cloudWisps: Bitmap,
    val terrainDetailPx: IntArray,
    val terrainDetailW: Int,
    val terrainDetailH: Int,
    val polarIcePx: IntArray,
    val polarIceW: Int,
    val polarIceH: Int
)

/**
 * Geographically exact world-space core textures baked from Natural Earth polygons:
 * - bathymetry: true coastal shelves hugging continents & islands transitioning into deep navy ocean
 * - terrainRelief: ARGB_8888 alpha-masked coastlines + vibrant biomes + hillshade + polar relief
 *   (eliminates per-frame Canvas.clipPath overhead completely)
 */
data class BakedWorldTextures(
    val bathymetry: Bitmap,
    val terrainRelief: Bitmap,
    val qualityTier: Int,
    val isFullDataset: Boolean,
    val datasetFingerprint: String
)

object WorldTextureBaker {

    const val TILE_GRID_COLS = 8
    const val TILE_GRID_ROWS = 4

    private const val DEG_TO_RAD = (PI / 180.0).toFloat()

    private data class MountainSegment(
        val lon1: Float,
        val lat1: Float,
        val lon2: Float,
        val lat2: Float,
        val widthDeg: Float,
        val peakHeight: Float
    )

    private data class BiomeRegion(
        val lon: Float,
        val lat: Float,
        val rx: Float,
        val ry: Float,
        val strength: Float
    )

    // Major real-world mountain ranges & plateaus in geographic (lon, lat)
    private val MOUNTAIN_RANGES = listOf(
        // Andes
        MountainSegment(-77f, 10f, -76f, -12f, 4.0f, 0.94f),
        MountainSegment(-76f, -12f, -68f, -22f, 5.2f, 0.98f),
        MountainSegment(-68f, -22f, -70f, -36f, 3.8f, 0.92f),
        MountainSegment(-70f, -36f, -73f, -53f, 3.4f, 0.80f),
        // Brazilian Highlands & Guiana Shield
        MountainSegment(-48f, -12f, -43f, -23f, 5.2f, 0.36f),
        MountainSegment(-66f, 5f, -58f, 3f, 4.4f, 0.34f),
        // Rockies, Coast Mountains & Sierra Madre
        MountainSegment(-153f, 63f, -135f, 59f, 4.8f, 0.86f),
        MountainSegment(-135f, 59f, -118f, 50f, 6.0f, 0.84f),
        MountainSegment(-118f, 50f, -108f, 39f, 7.2f, 0.88f),
        MountainSegment(-108f, 39f, -104f, 29f, 5.8f, 0.72f),
        MountainSegment(-104f, 29f, -97f, 18f, 4.4f, 0.76f),
        MountainSegment(-97f, 18f, -84f, 10f, 3.0f, 0.60f),
        // Appalachians
        MountainSegment(-84f, 35f, -74f, 42f, 4.0f, 0.42f),
        MountainSegment(-74f, 42f, -65f, 47f, 3.6f, 0.36f),
        // Alps, Pyrenees, Apennines, Carpathians, Balkans
        MountainSegment(-2f, 42.6f, 3f, 42.4f, 2.0f, 0.74f),
        MountainSegment(6f, 45.2f, 15.5f, 47.0f, 2.6f, 0.92f),
        MountainSegment(11f, 44f, 16f, 39f, 2.0f, 0.54f),
        MountainSegment(18.5f, 49.2f, 26f, 45.8f, 2.8f, 0.64f),
        MountainSegment(19f, 43f, 24f, 40f, 3.0f, 0.58f),
        // Scandinavian Mountains
        MountainSegment(6.5f, 60f, 18f, 68.5f, 3.5f, 0.66f),
        // Caucasus, Anatolia & Zagros
        MountainSegment(28f, 39f, 43f, 39.5f, 4.0f, 0.66f),
        MountainSegment(39f, 43.5f, 48.5f, 40.5f, 2.6f, 0.90f),
        MountainSegment(45f, 35.5f, 56f, 27.5f, 4.4f, 0.74f),
        MountainSegment(54f, 36.5f, 66f, 35.5f, 4.6f, 0.78f),
        // Urals
        MountainSegment(58.5f, 52f, 60.5f, 62f, 3.4f, 0.48f),
        MountainSegment(60.5f, 62f, 66f, 67.5f, 3.2f, 0.46f),
        // Himalayas, Karakoram, Kunlun & Tibetan Plateau
        MountainSegment(72f, 36f, 84f, 28.5f, 4.8f, 1.06f),
        MountainSegment(84f, 28.5f, 97f, 28.2f, 5.0f, 1.04f),
        MountainSegment(78f, 35.5f, 99f, 34.5f, 7.0f, 0.92f),
        MountainSegment(97f, 33f, 102f, 25f, 4.4f, 0.78f),
        // Tian Shan, Altai & Eastern Siberia
        MountainSegment(71f, 41.5f, 89f, 43.5f, 4.0f, 0.84f),
        MountainSegment(84f, 49.5f, 102f, 46.5f, 4.6f, 0.70f),
        MountainSegment(112f, 53f, 138f, 60f, 7.2f, 0.56f),
        MountainSegment(138f, 62f, 162f, 66f, 6.2f, 0.58f),
        // Western Ghats & SE Asia
        MountainSegment(73.5f, 20f, 77f, 9f, 2.4f, 0.48f),
        MountainSegment(98f, 24f, 102f, 14f, 3.4f, 0.50f),
        // Japanese Alps & New Guinea
        MountainSegment(137f, 35.5f, 141f, 40.5f, 2.0f, 0.66f),
        MountainSegment(136f, -4f, 146f, -7.5f, 2.6f, 0.78f),
        // Africa: Atlas, Ethiopian Highlands, East African Rift, Drakensberg
        MountainSegment(-9f, 31f, 6f, 36f, 3.0f, 0.68f),
        MountainSegment(37.5f, 14f, 39.5f, 6.5f, 4.6f, 0.82f),
        MountainSegment(36f, 2f, 34f, -12f, 4.2f, 0.62f),
        MountainSegment(29.5f, -24f, 26.5f, -32f, 3.6f, 0.64f),
        MountainSegment(15f, -10f, 16f, -18f, 4.0f, 0.44f),
        // Australia & New Zealand
        MountainSegment(145f, -17f, 151.5f, -31f, 3.4f, 0.48f),
        MountainSegment(151.5f, -31f, 146.5f, -37.5f, 3.0f, 0.54f),
        MountainSegment(172.5f, -41.5f, 167.5f, -45.5f, 2.1f, 0.76f),
        // Antarctica: Peninsula, Ellsworth (Vinson), Transantarctic & East Antarctic Dome
        MountainSegment(-60f, -64f, -72f, -74f, 4.0f, 0.76f),
        MountainSegment(-86f, -78.5f, -81f, -80.5f, 4.5f, 0.82f),
        MountainSegment(-42f, -83f, 150f, -84.5f, 6.5f, 0.70f),
        MountainSegment(152f, -83.5f, 168f, -72f, 5.5f, 0.76f),
        MountainSegment(40f, -76f, 115f, -77f, 9.5f, 0.58f)
    )

    private val ARID_REGIONS = listOf(
        BiomeRegion(10f, 23f, 28f, 10f, 1.00f),      // Sahara
        BiomeRegion(45f, 23f, 13f, 10f, 0.98f),      // Arabian Desert
        BiomeRegion(57f, 31f, 11f, 7f, 0.82f),       // Iranian / Karakum / Kyzylkum
        BiomeRegion(95f, 42f, 18f, 7f, 0.86f),       // Gobi & Taklamakan
        BiomeRegion(71f, 27f, 6f, 5f, 0.76f),        // Thar
        BiomeRegion(131f, -25f, 17f, 8.5f, 0.92f),   // Australian Outback
        BiomeRegion(18f, -24f, 8.5f, 7.5f, 0.84f),   // Namib & Kalahari
        BiomeRegion(-112f, 32f, 9f, 7.5f, 0.82f),    // Sonoran / Mojave / Great Basin
        BiomeRegion(-69f, -23f, 4f, 8f, 0.88f),      // Atacama
        BiomeRegion(-68f, -44f, 5.5f, 7.5f, 0.62f),  // Patagonia steppe
        BiomeRegion(45f, 6f, 7f, 6f, 0.72f)          // Horn of Africa arid belt
    )

    private val RAINFOREST_REGIONS = listOf(
        BiomeRegion(-62f, -4f, 16f, 10f, 1.00f),     // Amazon Basin
        BiomeRegion(21f, 0f, 12f, 7.5f, 0.96f),      // Congo Basin
        BiomeRegion(112f, 0f, 22f, 10f, 0.94f),      // Maritime SE Asia & New Guinea
        BiomeRegion(-84f, 11f, 8f, 6f, 0.82f)        // Central America
    )

    fun computeDatasetFingerprint(doc: WorldMapDocument): String {
        var vertices = 0
        for (c in doc.countries) {
            for (r in c.rings) {
                vertices += r.size
            }
        }
        return "${if (doc.isFullNaturalEarth) "full" else "base"}_${doc.countries.size}_$vertices"
    }

    fun tileWorldRect(doc: WorldMapDocument, row: Int, col: Int): WorldRect {
        val tileW = doc.width / TILE_GRID_COLS
        val tileH = doc.height / TILE_GRID_ROWS
        val left = col * tileW
        val top = row * tileH
        return WorldRect(left, top, left + tileW, top + tileH)
    }

    fun tileIntersectsLand(doc: WorldMapDocument, row: Int, col: Int): Boolean {
        val rect = tileWorldRect(doc, row, col)
        val countries = doc.countries
        for (i in countries.indices) {
            if (countries[i].bbox.intersects(rect)) return true
        }
        return false
    }

    suspend fun loadBaseTextures(context: Context): BaseMapTextures = withContext(Dispatchers.IO) {
        val ocean = decodeScaled(context, R.drawable.img_ocean_surface_1796646053853, 512, Bitmap.Config.RGB_565)
        val detail = decodeScaled(context, R.drawable.img_terrain_detail_1796646055209, 512, Bitmap.Config.ARGB_8888)
        val ice = decodeScaled(context, R.drawable.img_polar_ice_1796646056650, 512, Bitmap.Config.RGB_565)
        val cloudsRaw = decodeScaled(context, R.drawable.img_cloud_wisps_1796646057320, 512, Bitmap.Config.ARGB_8888)
        val cloudsAlpha = extractCloudAlpha(cloudsRaw)
        if (cloudsAlpha !== cloudsRaw) cloudsRaw.recycle()

        val detW = detail.width
        val detH = detail.height
        val detPx = IntArray(detW * detH)
        detail.getPixels(detPx, 0, detW, 0, 0, detW, detH)

        val iceW = ice.width
        val iceH = ice.height
        val icePx = IntArray(iceW * iceH)
        ice.getPixels(icePx, 0, iceW, 0, 0, iceW, iceH)

        BaseMapTextures(
            oceanSurface = ocean,
            terrainDetail = detail,
            polarIce = ice,
            cloudWisps = cloudsAlpha,
            terrainDetailPx = detPx,
            terrainDetailW = detW,
            terrainDetailH = detH,
            polarIcePx = icePx,
            polarIceW = iceW,
            polarIceH = iceH
        )
    }

    suspend fun bakeGlobalBathymetry(doc: WorldMapDocument): Bitmap = withContext(Dispatchers.Default) {
        bakeBathymetryInternal(doc, 768, 400)
    }

    suspend fun bakeGlobalTerrain(
        doc: WorldMapDocument,
        base: BaseMapTextures,
        qualityTier: Int
    ): Bitmap = withContext(Dispatchers.Default) {
        val (terrainW, terrainH) = when (qualityTier) {
            2 -> 1600 to 834
            1 -> 1280 to 667
            else -> 960 to 500
        }
        bakeTerrainRegionInternal(
            doc = doc,
            base = base,
            region = WorldRect(0f, 0f, doc.width, doc.height),
            w = terrainW,
            h = terrainH,
            highDetailPass = qualityTier >= 2
        )
    }

    /**
     * Bakes a crisp regional HD tile (1/8 x 1/4 of the globe, equivalent to 4096x2048 global
     * resolution in Ultra/High) with anti-aliased alpha coastlines and micro-relief built in.
     */
    suspend fun bakeRegionalTile(
        doc: WorldMapDocument,
        base: BaseMapTextures,
        row: Int,
        col: Int,
        qualityTier: Int
    ): Bitmap = withContext(Dispatchers.Default) {
        val tileSize = if (qualityTier >= 1) 512 else 384
        val rect = tileWorldRect(doc, row, col)
        bakeTerrainRegionInternal(
            doc = doc,
            base = base,
            region = rect,
            w = tileSize,
            h = tileSize,
            highDetailPass = true
        )
    }

    private fun decodeScaled(context: Context, resId: Int, targetSize: Int, config: Bitmap.Config): Bitmap {
        val opts = BitmapFactory.Options().apply {
            inPreferredConfig = config
            inScaled = false
        }
        val raw = BitmapFactory.decodeResource(context.resources, resId, opts)
        val scaled = if (raw.width != targetSize || raw.height != targetSize) {
            Bitmap.createScaledBitmap(raw, targetSize, targetSize, true).also {
                if (it !== raw) raw.recycle()
            }
        } else {
            raw
        }
        scaled.setHasMipMap(true)
        return scaled
    }

    private fun extractCloudAlpha(src: Bitmap): Bitmap {
        val w = src.width
        val h = src.height
        val px = IntArray(w * h)
        src.getPixels(px, 0, w, 0, 0, w, h)
        for (i in px.indices) {
            val c = px[i]
            val r = (c shr 16) and 0xFF
            val g = (c shr 8) and 0xFF
            val b = c and 0xFF
            val lum = ((r * 3 + g * 6 + b) / 10)
            val a = ((lum - 36).coerceAtLeast(0) * 255 / 219).coerceIn(0, 255)
            px[i] = (a shl 24) or 0x00EEF5FA
        }
        val out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        out.setPixels(px, 0, w, 0, 0, w, h)
        out.setHasMipMap(true)
        return out
    }

    /**
     * Bakes true geographic coastal bathymetry directly from Natural Earth polygons:
     * preserves ORBE's beloved deep navy palette and smooth continental shelves.
     */
    private suspend fun bakeBathymetryInternal(doc: WorldMapDocument, w: Int, h: Int): Bitmap {
        val maskBmp = Bitmap.createBitmap(w, h, Bitmap.Config.ALPHA_8)
        val maskCanvas = Canvas(maskBmp)
        maskCanvas.scale(w / doc.width, h / doc.height)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.FILL
            color = Color.WHITE
        }
        maskCanvas.drawPath(doc.allLandPath, paint)

        val maskPx = IntArray(w * h)
        maskBmp.getPixels(maskPx, 0, w, 0, 0, w, h)
        maskBmp.recycle()

        val nearBuf = FloatArray(w * h) { i -> if (((maskPx[i] ushr 24) and 0xFF) > 127) 1f else 0f }
        val midBuf = nearBuf.copyOf()
        val farBuf = nearBuf.copyOf()
        val tmp = FloatArray(w * h)

        boxBlur(nearBuf, tmp, w, h, radius = 4)
        boxBlur(nearBuf, tmp, w, h, radius = 4)
        coroutineContext.ensureActive()

        boxBlur(midBuf, tmp, w, h, radius = 12)
        boxBlur(midBuf, tmp, w, h, radius = 12)
        coroutineContext.ensureActive()

        boxBlur(farBuf, tmp, w, h, radius = 26)
        boxBlur(farBuf, tmp, w, h, radius = 26)

        val outPixels = IntArray(w * h)
        val invH = 1f / h
        val invW = 1f / w

        for (y in 0 until h) {
            if ((y and 31) == 0) coroutineContext.ensureActive()
            val ny = (y + 0.5f) * invH
            val poleLat = abs(ny - 0.5f) * 2f
            val rowOff = y * w
            for (x in 0 until w) {
                val nx = (x + 0.5f) * invW
                val idx = rowOff + x

                val shelfClose = smoothstep(0.04f, 0.78f, nearBuf[idx])
                val shelfMid = smoothstep(0.03f, 0.65f, midBuf[idx])
                val basinSlope = smoothstep(0.02f, 0.58f, farBuf[idx])

                val basinNoise = fbm(nx * 5.5f + 1.3f, ny * 3.2f + 2.7f, 3)

                var r = 6.5f + basinNoise * 4.5f + poleLat * 5.0f
                var g = 23.0f + basinNoise * 8.5f + (1f - poleLat) * 5.0f + poleLat * 6.0f
                var b = 42.0f + basinNoise * 13.0f + (1f - poleLat) * 6.0f + poleLat * 3.0f

                r += basinSlope * 5.5f
                g += basinSlope * 14.0f
                b += basinSlope * 17.0f

                r += shelfMid * 7.0f + shelfClose * 8.0f
                g += shelfMid * 20.0f + shelfClose * 21.0f
                b += shelfMid * 21.0f + shelfClose * 17.0f

                val ri = r.toInt().coerceIn(0, 255)
                val gi = g.toInt().coerceIn(0, 255)
                val bi = b.toInt().coerceIn(0, 255)
                outPixels[idx] = (0xFF shl 24) or (ri shl 16) or (gi shl 8) or bi
            }
        }

        val out = Bitmap.createBitmap(w, h, Bitmap.Config.RGB_565)
        out.setPixels(outPixels, 0, w, 0, 0, w, h)
        out.setHasMipMap(true)
        return out
    }

    /**
     * Bakes an arbitrary world-space rectangle (entire globe OR a single HD regional tile)
     * into an ARGB_8888 bitmap with:
     * 1. Crisp anti-aliased alpha coastlines (eliminating per-frame Canvas.clipPath)
     * 2. Azimuthal polar UV mapping for Antarctica (eliminating horizontal stretching)
     * 3. Geographically faithful mountain ranges, biomes, and directional NW->SE hillshade
     * 4. Pre-applied subtle per-country shade whisper (eliminating 177 drawPath calls/frame)
     */
    private suspend fun bakeTerrainRegionInternal(
        doc: WorldMapDocument,
        base: BaseMapTextures,
        region: WorldRect,
        w: Int,
        h: Int,
        highDetailPass: Boolean
    ): Bitmap {
        val sx = w / region.width
        val sy = h / region.height

        // Exact anti-aliased coastline alpha mask
        val exactMaskBmp = Bitmap.createBitmap(w, h, Bitmap.Config.ALPHA_8)
        val exactCanvas = Canvas(exactMaskBmp)
        exactCanvas.scale(sx, sy)
        exactCanvas.translate(-region.left, -region.top)
        val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.FILL
            color = Color.WHITE
        }
        exactCanvas.drawPath(doc.allLandPath, fillPaint)

        val maskPx = IntArray(w * h)
        exactMaskBmp.getPixels(maskPx, 0, w, 0, 0, w, h)
        exactMaskBmp.recycle()

        // Extract exact alpha and dilate active computation by 1px for smooth coastal hillshade normals
        val exactAlpha = IntArray(w * h) { i -> (maskPx[i] ushr 24) and 0xFF }
        val activeMask = BooleanArray(w * h)
        for (y in 0 until h) {
            val rowOff = y * w
            val yUp = max(0, y - 1) * w
            val yDn = min(h - 1, y + 1) * w
            for (x in 0 until w) {
                val idx = rowOff + x
                if (exactAlpha[idx] > 0) {
                    activeMask[idx] = true
                    if (x > 0) activeMask[idx - 1] = true
                    if (x + 1 < w) activeMask[idx + 1] = true
                    activeMask[yUp + x] = true
                    activeMask[yDn + x] = true
                }
            }
        }

        val detPx = base.terrainDetailPx
        val detW = base.terrainDetailW
        val detH = base.terrainDetailH
        val icePx = base.polarIcePx
        val iceW = base.polarIceW
        val iceH = base.polarIceH

        val heightBuf = FloatArray(w * h)
        val baseRgb = IntArray(w * h)
        val invSx = region.width / w
        val invSy = region.height / h

        // Pass 1: Elevation + geographically faithful biomes + non-stretched polar mapping
        for (y in 0 until h) {
            if ((y and 31) == 0) coroutineContext.ensureActive()
            val wy = region.top + (y + 0.5f) * invSy
            val rowOff = y * w
            for (x in 0 until w) {
                val idx = rowOff + x
                if (!activeMask[idx]) continue

                val wx = region.left + (x + 0.5f) * invSx
                val (lon, lat) = GeoMath.invert(doc.k, doc.dx, doc.dy, wx, wy)

                // World-locked detail sampling so global map & HD regional tiles align seamlessly
                val detVal = sampleDetailSeamless(wx, wy, detPx, detW, detH, highDetailPass)
                val elev = computeElevation(lon, lat, detVal, highDetailPass)
                heightBuf[idx] = elev

                val isAntarctica = lat < -60.5f
                val isGreenland = lon in -72f..-14f && lat > 59.5f
                baseRgb[idx] = when {
                    isAntarctica -> computeAntarcticaColor(lon, lat, elev, detVal, icePx, iceW, iceH)
                    isGreenland -> computeGreenlandColor(lon, lat, elev, detVal, icePx, iceW, iceH)
                    else -> computeBiomeColor(lon, lat, elev, detVal, highDetailPass)
                }
            }
        }

        // Pass 2: Directional NW -> SE topographic hillshade + alpha-masked coastlines
        val outPixels = IntArray(w * h)
        val slopeScale = if (highDetailPass) 5.2f else 4.5f
        for (y in 0 until h) {
            if ((y and 31) == 0) coroutineContext.ensureActive()
            val rowOff = y * w
            val yUp = max(0, y - 1) * w
            val yDn = min(h - 1, y + 1) * w
            val wy = region.top + (y + 0.5f) * invSy

            for (x in 0 until w) {
                val idx = rowOff + x
                val alpha = exactAlpha[idx]
                if (alpha == 0) {
                    outPixels[idx] = 0
                    continue
                }

                val c = baseRgb[idx]
                val xL = max(0, x - 1)
                val xR = min(w - 1, x + 1)
                val dzdx = (heightBuf[rowOff + xR] - heightBuf[rowOff + xL]) * slopeScale
                val dzdy = (heightBuf[yDn + x] - heightBuf[yUp + x]) * slopeScale

                val nx = -dzdx
                val ny = -dzdy
                val nz = 1.0f
                val invLen = 1f / sqrt(nx * nx + ny * ny + nz * nz)
                val ndl = ((nx * -0.62f + ny * -0.62f + nz * 0.48f) * invLen).coerceIn(0f, 1f)

                val wx = region.left + (x + 0.5f) * invSx
                val detLuma = sampleDetailSeamless(wx, wy, detPx, detW, detH, highDetailPass) - 0.5f

                val detailWeight = if (highDetailPass) 0.28f else 0.21f
                val shadeDelta = (ndl - 0.48f) * 1.15f + detLuma * detailWeight
                val shadeMul = (1.0f + shadeDelta).coerceIn(0.66f, 1.30f)

                var r = ((c shr 16) and 0xFF) * shadeMul
                var g = ((c shr 8) and 0xFF) * shadeMul
                var b = (c and 0xFF) * shadeMul

                if (shadeDelta < -0.04f) {
                    val cool = (-shadeDelta * 16f).coerceAtMost(13f)
                    b += cool
                    g += cool * 0.35f
                } else if (shadeDelta > 0.08f) {
                    val warm = (shadeDelta * 13f).coerceAtMost(11f)
                    r += warm
                    g += warm * 0.65f
                }

                outPixels[idx] = (alpha shl 24) or
                    (r.toInt().coerceIn(0, 255) shl 16) or
                    (g.toInt().coerceIn(0, 255) shl 8) or
                    b.toInt().coerceIn(0, 255)
            }
        }

        val out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        out.setPixels(outPixels, 0, w, 0, 0, w, h)

        // Pass 3: Bake ultra-subtle per-country political tint via SRC_ATOP (preserves exact alpha coastlines!)
        // Eliminates drawing ~177 separate country paths on every pan/zoom frame.
        val outCanvas = Canvas(out)
        outCanvas.scale(sx, sy)
        outCanvas.translate(-region.left, -region.top)
        val tintPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.FILL
            xfermode = PorterDuffXfermode(PorterDuff.Mode.SRC_ATOP)
        }
        val countries = doc.countries
        for (i in countries.indices) {
            val country = countries[i]
            if (!country.bbox.intersects(region)) continue
            if (country.id == "ATA") continue // Keep Antarctica glacial sheet pure
            val shift = GeoMath.shade(country.id)
            if (shift != 0) {
                val a = (abs(shift) * 2).coerceIn(4, 15)
                tintPaint.color = if (shift > 0) {
                    (a shl 24) or 0x00F6F2E0
                } else {
                    (a shl 24) or 0x000A1B16
                }
                outCanvas.drawPath(country.fillPath, tintPaint)
            }
        }

        out.setHasMipMap(true)
        return out
    }

    /**
     * World-locked seamless texture sampler (with bilinear interpolation on high-detail pass)
     * so regional HD tiles match global relief edges without any seam.
     */
    private fun sampleDetailSeamless(
        wx: Float,
        wy: Float,
        detPx: IntArray,
        detW: Int,
        detH: Int,
        highDetailPass: Boolean
    ): Float {
        // Primary topographic ridge scale + sharper micro-grain on regional HD tiles
        val u1 = wx * 0.48f
        val v1 = wy * 0.48f
        val s1 = sampleMirrorBilinearGreen(detPx, detW, detH, u1, v1)
        if (!highDetailPass) return s1

        val u2 = wx * 1.45f + 137f
        val v2 = wy * 1.45f + 71f
        val s2 = sampleMirrorBilinearGreen(detPx, detW, detH, u2, v2)
        return s1 * 0.62f + s2 * 0.38f
    }

    private fun sampleMirrorBilinearGreen(px: IntArray, w: Int, h: Int, u: Float, v: Float): Float {
        val x0 = floor(u).toInt()
        val y0 = floor(v).toInt()
        val fx = u - x0
        val fy = v - y0
        val mx0 = mirrorIndex(x0, w)
        val mx1 = mirrorIndex(x0 + 1, w)
        val my0 = mirrorIndex(y0, h)
        val my1 = mirrorIndex(y0 + 1, h)

        val g00 = ((px[my0 * w + mx0] shr 8) and 0xFF) / 255f
        val g10 = ((px[my0 * w + mx1] shr 8) and 0xFF) / 255f
        val g01 = ((px[my1 * w + mx0] shr 8) and 0xFF) / 255f
        val g11 = ((px[my1 * w + mx1] shr 8) and 0xFF) / 255f

        return lerp(lerp(g00, g10, fx), lerp(g01, g11, fx), fy)
    }

    private fun mirrorIndex(i: Int, size: Int): Int {
        val period = size * 2
        val m = ((i % period) + period) % period
        return if (m < size) m else (period - 1 - m)
    }

    /**
     * Polar azimuthal Antarctica texturing (zero horizontal stretching at high southern latitudes!),
     * realistic ice shelves (Ross & Filchner-Ronne), East Antarctic dome, and subtle rock outcrops.
     */
    private fun computeAntarcticaColor(
        lon: Float,
        lat: Float,
        elev: Float,
        detVal: Float,
        icePx: IntArray,
        iceW: Int,
        iceH: Int
    ): Int {
        val poleDist = (90f + lat).coerceIn(0f, 32f)
        val lonRad = lon * DEG_TO_RAD
        val polarX = poleDist * cos(lonRad)
        val polarY = poleDist * sin(lonRad)

        val iu = polarX * 26f + 256f
        val iv = polarY * 26f + 256f
        val ix = mirrorIndex(floor(iu).toInt(), iceW)
        val iy = mirrorIndex(floor(iv).toInt(), iceH)
        val ic = icePx[iy * iceW + ix]

        val ir = ((ic shr 16) and 0xFF).toFloat()
        val ig = ((ic shr 8) and 0xFF).toFloat()
        val ib = (ic and 0xFF).toFloat()

        // Smooth glacial macro variation in polar azimuthal space (no horizontal banding)
        val polarNoise = fbm(polarX * 0.22f + 3.4f, polarY * 0.22f - 1.7f, 3)

        // Subtle blue-grey tint on major floating ice shelves (Ross & Filchner-Ronne)
        val isRossShelf = (lon > 160f || lon < -148f) && lat < -77.5f && lat > -85.5f
        val isRonneShelf = lon in -65f..-32f && lat < -74.5f && lat > -82.5f
        val shelfFactor = if (isRossShelf || isRonneShelf) 0.34f else 0f

        // Blend polar ice texture into natural muted glacial white-blue (never blinding flat white)
        var r = lerp(176f, ir * 0.92f, 0.55f) + (polarNoise - 0.5f) * 20f + elev * 16f
        var g = lerp(196f, ig * 0.95f, 0.55f) + (polarNoise - 0.5f) * 18f + elev * 14f
        var b = lerp(212f, ib * 0.98f, 0.55f) + (polarNoise - 0.5f) * 14f + elev * 12f

        if (shelfFactor > 0f) {
            r = lerp(r, 154f, shelfFactor)
            g = lerp(g, 182f, shelfFactor)
            b = lerp(b, 204f, shelfFactor)
        }

        // Exposed dark slate rock ridges on Antarctic Peninsula & Transantarctic peaks
        if (elev > 0.62f) {
            val nunatak = smoothstep(0.62f, 0.92f, elev) * (0.45f + detVal * 0.55f)
            r = lerp(r, 118f, nunatak * 0.60f)
            g = lerp(g, 130f, nunatak * 0.60f)
            b = lerp(b, 144f, nunatak * 0.60f)
        }

        return (0xFF shl 24) or
            (r.toInt().coerceIn(124, 228) shl 16) or
            (g.toInt().coerceIn(144, 236) shl 8) or
            b.toInt().coerceIn(162, 244)
    }

    private fun computeGreenlandColor(
        lon: Float,
        lat: Float,
        elev: Float,
        detVal: Float,
        icePx: IntArray,
        iceW: Int,
        iceH: Int
    ): Int {
        // Cosine-latitude compensation avoids horizontal stretching near 70-82 N
        val cosLat = cos(lat * DEG_TO_RAD).coerceAtLeast(0.18f)
        val u = lon * cosLat * 24f + 256f
        val v = lat * 24f + 256f
        val ix = mirrorIndex(floor(u).toInt(), iceW)
        val iy = mirrorIndex(floor(v).toInt(), iceH)
        val ic = icePx[iy * iceW + ix]

        val ir = ((ic shr 16) and 0xFF).toFloat()
        val ig = ((ic shr 8) and 0xFF).toFloat()
        val ib = (ic and 0xFF).toFloat()

        // Coastal rocky tundra rim around southern Greenland edges
        val coastalRim = smoothstep(66f, 60f, lat) * 0.55f
        var r = lerp(172f, ir * 0.91f, 0.55f) + elev * 14f + (detVal - 0.5f) * 14f
        var g = lerp(192f, ig * 0.94f, 0.55f) + elev * 14f + (detVal - 0.5f) * 14f
        var b = lerp(206f, ib * 0.97f, 0.55f) + elev * 12f + (detVal - 0.5f) * 10f

        if (coastalRim > 0.05f) {
            r = lerp(r, 126f, coastalRim)
            g = lerp(g, 140f, coastalRim)
            b = lerp(b, 134f, coastalRim)
        }

        return (0xFF shl 24) or
            (r.toInt().coerceIn(115, 226) shl 16) or
            (g.toInt().coerceIn(130, 234) shl 8) or
            b.toInt().coerceIn(136, 240)
    }

    private fun computeElevation(
        lon: Float,
        lat: Float,
        detVal: Float,
        highDetailPass: Boolean
    ): Float {
        var mountain = 0f
        for (i in MOUNTAIN_RANGES.indices) {
            val seg = MOUNTAIN_RANGES[i]
            val pad = seg.widthDeg * 2.2f
            if (lon < min(seg.lon1, seg.lon2) - pad || lon > max(seg.lon1, seg.lon2) + pad) continue
            if (lat < min(seg.lat1, seg.lat2) - pad || lat > max(seg.lat1, seg.lat2) + pad) continue

            val dist = pointToSegmentDist(lon, lat, seg.lon1, seg.lat1, seg.lon2, seg.lat2)
            if (dist < pad) {
                val falloff = exp(-(dist * dist) / (seg.widthDeg * seg.widthDeg))
                val h = falloff * seg.peakHeight
                if (h > mountain) mountain = h
            }
        }

        // Latitude-compensated coordinates prevent stretched ridges near poles
        val cosLat = cos(lat * DEG_TO_RAD).coerceAtLeast(0.22f)
        val gx = lon * cosLat
        val gy = lat

        val r1 = 1f - abs(fbm(gx * 0.16f + 5.2f, gy * 0.16f + 1.9f, 3) * 2f - 1f)
        val r2 = 1f - abs(fbm(gx * 0.42f - 2.1f, gy * 0.42f + 7.4f, if (highDetailPass) 3 else 2) * 2f - 1f)
        val ridge = r1 * 0.64f + r2 * 0.36f
        val gentleHills = fbm(gx * 0.09f + 11f, gy * 0.09f - 4f, 3) * 0.21f

        val sculptedMountain = mountain * (0.48f + 0.74f * ridge * ridge)
        val detailAmp = if (highDetailPass) 0.14f + mountain * 0.22f else 0.10f + mountain * 0.18f
        return (gentleHills + sculptedMountain + (detVal - 0.5f) * detailAmp).coerceIn(0f, 1.25f)
    }

    /**
     * Read-only elevation estimator in meters derived from ORBE's unified macro relief model.
     * Used by the Etapa 2.5 Geographic Relief Atlas so physical country profiles stay coherent
     * with the rendered topographic model without altering a single pixel of the baked map.
     */
    fun sampleModelElevationMeters(lon: Float, lat: Float): Int {
        // Known major continental endorheic depressions below sea level
        val deadSeaDist = ((lon - 35.5f) * (lon - 35.5f) / 0.35f) + ((lat - 31.4f) * (lat - 31.4f) / 0.65f)
        if (deadSeaDist < 1.0f) return (-420f * (1f - deadSeaDist)).toInt()

        val caspianDist = ((lon - 49.5f) * (lon - 49.5f) / 22f) + ((lat - 46.8f) * (lat - 46.8f) / 7.5f)
        if (caspianDist < 1.0f) return (-28f * (1f - caspianDist)).toInt()

        val qattaraDist = ((lon - 27.3f) * (lon - 27.3f) / 4.2f) + ((lat - 29.5f) * (lat - 29.5f) / 1.5f)
        if (qattaraDist < 1.0f) return (-133f * (1f - qattaraDist)).toInt()

        val afarDist = ((lon - 40.3f) * (lon - 40.3f) / 1.8f) + ((lat - 14.0f) * (lat - 14.0f) / 1.6f)
        if (afarDist < 1.0f) return (-125f * (1f - afarDist)).toInt()

        val norm = computeElevation(lon, lat, detVal = 0.5f, highDetailPass = false)
        // Non-linear physical hypsometric mapping: plains 0..350m, plateaus 350..1800m, cordilleras up to ~6800m
        val meters = when {
            norm < 0.16f -> (norm / 0.16f) * 210f
            norm < 0.34f -> 210f + ((norm - 0.16f) / 0.18f) * 590f
            norm < 0.62f -> 800f + ((norm - 0.34f) / 0.28f) * 1650f
            else -> 2450f + ((norm - 0.62f) / 0.63f) * 4350f
        }
        // Polar ice sheet domes have high physical surface elevation (Antarctica mean ~2300m, Greenland ~1700m)
        val polarDomeBoost = when {
            lat < -68f -> smoothstep(-68f, -82f, lat) * 2250f
            lon in -58f..-22f && lat in 63f..80f -> smoothstep(63f, 73f, lat) * 1750f
            else -> 0f
        }
        return (meters + polarDomeBoost).toInt().coerceIn(-430, 8848)
    }

    private fun computeBiomeColor(
        lon: Float,
        lat: Float,
        elev: Float,
        detVal: Float,
        highDetailPass: Boolean
    ): Int {
        val absLat = abs(lat)
        val cosLat = cos(lat * DEG_TO_RAD).coerceAtLeast(0.22f)
        val gx = lon * cosLat
        val macroNoise = fbm(gx * 0.055f + 3.1f, lat * 0.055f + 8.4f, 3)
        val microNoise = fbm(gx * 0.24f - 6.2f, lat * 0.24f + 2.3f, if (highDetailPass) 3 else 2)

        var aridity = 0f
        for (i in ARID_REGIONS.indices) {
            val reg = ARID_REGIONS[i]
            val dx = (lon - reg.lon) / reg.rx
            val dy = (lat - reg.lat) / reg.ry
            val d2 = dx * dx + dy * dy
            if (d2 < 3.5f) {
                val w = exp(-d2 * 1.15f) * reg.strength
                if (w > aridity) aridity = w
            }
        }

        var lush = 0f
        for (i in RAINFOREST_REGIONS.indices) {
            val reg = RAINFOREST_REGIONS[i]
            val dx = (lon - reg.lon) / reg.rx
            val dy = (lat - reg.lat) / reg.ry
            val d2 = dx * dx + dy * dy
            if (d2 < 3.5f) {
                val w = exp(-d2 * 1.1f) * reg.strength
                if (w > lush) lush = w
            }
        }

        var r: Float
        var g: Float
        var b: Float
        when {
            absLat < 15f -> {
                val t = absLat / 15f
                r = lerp(42f, 64f, t)
                g = lerp(96f, 118f, t)
                b = lerp(52f, 58f, t)
            }
            absLat < 35f -> {
                val t = (absLat - 15f) / 20f
                r = lerp(64f, 92f, t)
                g = lerp(118f, 130f, t)
                b = lerp(58f, 68f, t)
            }
            absLat < 56f -> {
                val t = (absLat - 35f) / 21f
                r = lerp(92f, 68f, t)
                g = lerp(130f, 108f, t)
                b = lerp(68f, 70f, t)
            }
            absLat < 68f -> {
                val t = (absLat - 56f) / 12f
                r = lerp(68f, 126f, t)
                g = lerp(108f, 138f, t)
                b = lerp(70f, 124f, t)
            }
            else -> {
                val t = ((absLat - 68f) / 14f).coerceIn(0f, 1f)
                r = lerp(126f, 180f, t)
                g = lerp(138f, 194f, t)
                b = lerp(124f, 196f, t)
            }
        }

        if (lush > 0.02f) {
            val k = (lush * (0.75f + 0.35f * macroNoise)).coerceIn(0f, 1f)
            r = lerp(r, 34f, k)
            g = lerp(g, 88f, k)
            b = lerp(b, 47f, k)
        }

        val dry = (aridity + (macroNoise - 0.52f) * 0.22f).coerceIn(0f, 1f)
        if (dry > 0.15f) {
            val sav = smoothstep(0.15f, 0.52f, dry)
            r = lerp(r, 154f, sav * 0.72f)
            g = lerp(g, 146f, sav * 0.62f)
            b = lerp(b, 84f, sav * 0.65f)

            val des = smoothstep(0.45f, 0.88f, dry)
            r = lerp(r, 206f + (microNoise - 0.5f) * 20f, des)
            g = lerp(g, 170f + (microNoise - 0.5f) * 16f, des)
            b = lerp(b, 112f + (microNoise - 0.5f) * 14f, des)
        }

        val varShift = (macroNoise - 0.5f) * 18f + (microNoise - 0.5f) * 10f + (detVal - 0.5f) * 16f
        r += varShift * 0.9f
        g += varShift
        b += varShift * 0.6f

        if (elev > 0.44f) {
            val rock = smoothstep(0.44f, 0.78f, elev)
            r = lerp(r, 134f, rock * 0.78f)
            g = lerp(g, 127f, rock * 0.78f)
            b = lerp(b, 118f, rock * 0.78f)
        }
        val snowLine = (0.86f - (absLat / 90f) * 0.30f).coerceIn(0.54f, 0.90f)
        if (elev > snowLine) {
            val snow = smoothstep(snowLine, snowLine + 0.20f, elev)
            r = lerp(r, 224f, snow * 0.88f)
            g = lerp(g, 234f, snow * 0.88f)
            b = lerp(b, 240f, snow * 0.88f)
        }

        return (0xFF shl 24) or
            (r.toInt().coerceIn(0, 255) shl 16) or
            (g.toInt().coerceIn(0, 255) shl 8) or
            b.toInt().coerceIn(0, 255)
    }

    private fun pointToSegmentDist(px: Float, py: Float, x1: Float, y1: Float, x2: Float, y2: Float): Float {
        val dx = x2 - x1
        val dy = y2 - y1
        val lenSq = dx * dx + dy * dy
        if (lenSq < 1e-6f) return sqrt((px - x1) * (px - x1) + (py - y1) * (py - y1))
        val t = (((px - x1) * dx + (py - y1) * dy) / lenSq).coerceIn(0f, 1f)
        val cx = x1 + t * dx
        val cy = y1 + t * dy
        return sqrt((px - cx) * (px - cx) + (py - cy) * (py - cy))
    }

    private fun boxBlur(data: FloatArray, tmp: FloatArray, w: Int, h: Int, radius: Int) {
        val diam = (radius * 2 + 1).toFloat()
        for (y in 0 until h) {
            val row = y * w
            var acc = 0f
            for (k in -radius..radius) {
                acc += data[row + k.coerceIn(0, w - 1)]
            }
            for (x in 0 until w) {
                tmp[row + x] = acc / diam
                val removeX = (x - radius).coerceIn(0, w - 1)
                val addX = (x + radius + 1).coerceIn(0, w - 1)
                acc += data[row + addX] - data[row + removeX]
            }
        }
        for (x in 0 until w) {
            var acc = 0f
            for (k in -radius..radius) {
                acc += tmp[k.coerceIn(0, h - 1) * w + x]
            }
            for (y in 0 until h) {
                data[y * w + x] = acc / diam
                val removeY = (y - radius).coerceIn(0, h - 1)
                val addY = (y + radius + 1).coerceIn(0, h - 1)
                acc += tmp[addY * w + x] - tmp[removeY * w + x]
            }
        }
    }

    private fun hash2(ix: Int, iy: Int): Float {
        var n = ix * 374761393 + iy * 668265263
        n = (n xor (n ushr 13)) * 1274126177
        return ((n xor (n ushr 16)) and 0x7FFFFFFF) / 2147483647f
    }

    private fun vnoise(x: Float, y: Float): Float {
        val ix = floor(x).toInt()
        val iy = floor(y).toInt()
        val fx = x - ix
        val fy = y - iy
        val ux = fx * fx * (3f - 2f * fx)
        val uy = fy * fy * (3f - 2f * fy)
        val a = hash2(ix, iy)
        val b = hash2(ix + 1, iy)
        val c = hash2(ix, iy + 1)
        val d = hash2(ix + 1, iy + 1)
        return lerp(lerp(a, b, ux), lerp(c, d, ux), uy)
    }

    private fun fbm(x: Float, y: Float, octaves: Int): Float {
        var px = x
        var py = y
        var v = 0f
        var a = 0.5f
        var norm = 0f
        for (i in 0 until octaves) {
            v += a * vnoise(px, py)
            norm += a
            px = px * 2.03f + 1.7f
            py = py * 2.03f + 9.2f
            a *= 0.5f
        }
        return v / norm
    }

    private fun lerp(a: Float, b: Float, t: Float): Float = a + (b - a) * t

    private fun smoothstep(edge0: Float, edge1: Float, x: Float): Float {
        val t = ((x - edge0) / (edge1 - edge0)).coerceIn(0f, 1f)
        return t * t * (3f - 2f * t)
    }
}
