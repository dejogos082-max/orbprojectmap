package com.example.graphics

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import com.example.R
import com.example.geo.GeoMath
import com.example.geo.WorldMapDocument
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

/**
 * Bundled seamless tileable textures loaded once on Dispatchers.IO with mipmaps enabled.
 */
data class BaseMapTextures(
    val oceanSurface: Bitmap,
    val terrainDetail: Bitmap,
    val polarIce: Bitmap,
    val cloudWisps: Bitmap
)

/**
 * Geographically exact world-space maps baked from the real Natural Earth polygons:
 * - bathymetry: true coastal shelves hugging continents & islands transitioning into deep navy ocean
 * - terrainRelief: vibrant strategy-map biomes + real mountain chains + directional NW->SE hillshade + polar ice
 */
data class BakedWorldTextures(
    val bathymetry: Bitmap,
    val terrainRelief: Bitmap,
    val qualityTier: Int,
    val isFullDataset: Boolean
)

object WorldTextureBaker {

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
        MountainSegment(-77f, 10f, -76f, -12f, 4.2f, 0.92f),
        MountainSegment(-76f, -12f, -68f, -22f, 5.4f, 0.98f),
        MountainSegment(-68f, -22f, -70f, -36f, 4.0f, 0.92f),
        MountainSegment(-70f, -36f, -73f, -53f, 3.6f, 0.80f),
        // Brazilian Highlands & Guiana Shield
        MountainSegment(-48f, -12f, -43f, -23f, 5.5f, 0.36f),
        MountainSegment(-66f, 5f, -58f, 3f, 4.5f, 0.34f),
        // Rockies, Coast Mountains & Sierra Madre
        MountainSegment(-153f, 63f, -135f, 59f, 5.0f, 0.85f),
        MountainSegment(-135f, 59f, -118f, 50f, 6.2f, 0.82f),
        MountainSegment(-118f, 50f, -108f, 39f, 7.5f, 0.88f),
        MountainSegment(-108f, 39f, -104f, 29f, 6.2f, 0.72f),
        MountainSegment(-104f, 29f, -97f, 18f, 4.5f, 0.76f),
        MountainSegment(-97f, 18f, -84f, 10f, 3.2f, 0.60f),
        // Appalachians
        MountainSegment(-84f, 35f, -74f, 42f, 4.2f, 0.42f),
        MountainSegment(-74f, 42f, -65f, 47f, 3.8f, 0.36f),
        // Alps, Pyrenees, Apennines, Carpathians, Balkans
        MountainSegment(-2f, 42.6f, 3f, 42.4f, 2.2f, 0.72f),
        MountainSegment(6f, 45.2f, 15.5f, 47.0f, 2.8f, 0.90f),
        MountainSegment(11f, 44f, 16f, 39f, 2.2f, 0.54f),
        MountainSegment(18.5f, 49.2f, 26f, 45.8f, 3.0f, 0.62f),
        MountainSegment(19f, 43f, 24f, 40f, 3.2f, 0.58f),
        // Scandinavian Mountains
        MountainSegment(6.5f, 60f, 18f, 68.5f, 3.8f, 0.64f),
        // Caucasus, Anatolia & Zagros
        MountainSegment(28f, 39f, 43f, 39.5f, 4.2f, 0.66f),
        MountainSegment(39f, 43.5f, 48.5f, 40.5f, 2.8f, 0.88f),
        MountainSegment(45f, 35.5f, 56f, 27.5f, 4.6f, 0.74f),
        MountainSegment(54f, 36.5f, 66f, 35.5f, 4.8f, 0.78f),
        // Urals
        MountainSegment(58.5f, 52f, 60.5f, 62f, 3.6f, 0.46f),
        MountainSegment(60.5f, 62f, 66f, 67.5f, 3.4f, 0.44f),
        // Himalayas, Karakoram, Kunlun & Tibetan Plateau
        MountainSegment(72f, 36f, 84f, 28.5f, 5.0f, 1.05f),
        MountainSegment(84f, 28.5f, 97f, 28.2f, 5.2f, 1.02f),
        MountainSegment(78f, 35.5f, 99f, 34.5f, 7.2f, 0.90f),
        MountainSegment(97f, 33f, 102f, 25f, 4.5f, 0.78f),
        // Tian Shan, Altai & Eastern Siberia
        MountainSegment(71f, 41.5f, 89f, 43.5f, 4.2f, 0.84f),
        MountainSegment(84f, 49.5f, 102f, 46.5f, 4.8f, 0.70f),
        MountainSegment(112f, 53f, 138f, 60f, 7.5f, 0.56f),
        MountainSegment(138f, 62f, 162f, 66f, 6.5f, 0.58f),
        // Western Ghats & SE Asia
        MountainSegment(73.5f, 20f, 77f, 9f, 2.5f, 0.48f),
        MountainSegment(98f, 24f, 102f, 14f, 3.5f, 0.50f),
        // Japanese Alps & New Guinea
        MountainSegment(137f, 35.5f, 141f, 40.5f, 2.2f, 0.65f),
        MountainSegment(136f, -4f, 146f, -7.5f, 2.8f, 0.78f),
        // Africa: Atlas, Ethiopian Highlands, East African Rift, Drakensberg
        MountainSegment(-9f, 31f, 6f, 36f, 3.2f, 0.68f),
        MountainSegment(37.5f, 14f, 39.5f, 6.5f, 4.8f, 0.82f),
        MountainSegment(36f, 2f, 34f, -12f, 4.5f, 0.62f),
        MountainSegment(29.5f, -24f, 26.5f, -32f, 3.8f, 0.64f),
        MountainSegment(15f, -10f, 16f, -18f, 4.2f, 0.44f),
        // Australia & New Zealand
        MountainSegment(145f, -17f, 151.5f, -31f, 3.5f, 0.48f),
        MountainSegment(151.5f, -31f, 146.5f, -37.5f, 3.2f, 0.54f),
        MountainSegment(172.5f, -41.5f, 167.5f, -45.5f, 2.2f, 0.74f),
        // Transantarctic Mountains
        MountainSegment(-55f, -80f, 165f, -75f, 7.5f, 0.68f)
    )

    // Real arid/desert belts for geographically plausible Sahara, Arabia, Outback, Gobi, etc.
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

    // Major dense lush rainforest basins (Amazon, Congo, SE Asia)
    private val RAINFOREST_REGIONS = listOf(
        BiomeRegion(-62f, -4f, 16f, 10f, 1.00f),     // Amazon Basin
        BiomeRegion(21f, 0f, 12f, 7.5f, 0.96f),      // Congo Basin
        BiomeRegion(112f, 0f, 22f, 10f, 0.94f),      // Maritime SE Asia & New Guinea
        BiomeRegion(-84f, 11f, 8f, 6f, 0.82f)        // Central America
    )

    suspend fun loadBaseTextures(context: Context): BaseMapTextures = withContext(Dispatchers.IO) {
        val ocean = decodeScaled(context, R.drawable.img_ocean_surface_1796646053853, 512, Bitmap.Config.RGB_565)
        val detail = decodeScaled(context, R.drawable.img_terrain_detail_1796646055209, 512, Bitmap.Config.ARGB_8888)
        val ice = decodeScaled(context, R.drawable.img_polar_ice_1796646056650, 512, Bitmap.Config.RGB_565)
        val cloudsRaw = decodeScaled(context, R.drawable.img_cloud_wisps_1796646057320, 512, Bitmap.Config.ARGB_8888)
        val cloudsAlpha = extractCloudAlpha(cloudsRaw)
        if (cloudsAlpha !== cloudsRaw) cloudsRaw.recycle()

        BaseMapTextures(
            oceanSurface = ocean,
            terrainDetail = detail,
            polarIce = ice,
            cloudWisps = cloudsAlpha
        )
    }

    suspend fun bakeWorldTextures(
        doc: WorldMapDocument,
        base: BaseMapTextures,
        qualityTier: Int
    ): BakedWorldTextures = withContext(Dispatchers.Default) {
        val (terrainW, terrainH) = when (qualityTier) {
            2 -> 1800 to 938
            1 -> 1344 to 700
            else -> 960 to 500
        }
        val bathyW = 768
        val bathyH = 400

        val bathymetry = bakeBathymetry(doc, bathyW, bathyH)
        val terrain = bakeTerrainRelief(doc, base, terrainW, terrainH)

        BakedWorldTextures(
            bathymetry = bathymetry,
            terrainRelief = terrain,
            qualityTier = qualityTier,
            isFullDataset = doc.isFullNaturalEarth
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

    /**
     * Converts black-background wispy cloud image into clean white premultiplied alpha texture
     * so clouds blend softly with zero dark box artifacts on all Android versions.
     */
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
            // Soft threshold to keep open sky crystal clear
            val a = ((lum - 24).coerceAtLeast(0) * 255 / 231).coerceIn(0, 255)
            px[i] = (a shl 24) or 0x00F4F8FC
        }
        val out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        out.setPixels(px, 0, w, 0, 0, w, h)
        out.setHasMipMap(true)
        return out
    }

    /**
     * Bakes true geographic coastal bathymetry directly from Natural Earth polygons:
     * real shallow shelves hug continents & islands, transitioning into deep navy ocean.
     */
    private fun bakeBathymetry(doc: WorldMapDocument, w: Int, h: Int): Bitmap {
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

        // Multi-scale separable blurs produce smooth real-world coastal shelves & continental slopes
        boxBlur(nearBuf, tmp, w, h, radius = 4)
        boxBlur(nearBuf, tmp, w, h, radius = 4)

        boxBlur(midBuf, tmp, w, h, radius = 12)
        boxBlur(midBuf, tmp, w, h, radius = 12)

        boxBlur(farBuf, tmp, w, h, radius = 26)
        boxBlur(farBuf, tmp, w, h, radius = 26)

        val outPixels = IntArray(w * h)
        val invH = 1f / h
        val invW = 1f / w

        for (y in 0 until h) {
            val ny = (y + 0.5f) * invH
            val poleLat = abs(ny - 0.5f) * 2f // 0 at equator, 1 at poles
            val rowOff = y * w
            for (x in 0 until w) {
                val nx = (x + 0.5f) * invW
                val idx = rowOff + x

                val shelfClose = smoothstep(0.04f, 0.78f, nearBuf[idx])
                val shelfMid = smoothstep(0.03f, 0.65f, midBuf[idx])
                val basinSlope = smoothstep(0.02f, 0.58f, farBuf[idx])

                // Very broad, subtle oceanic basin shading (no dots, no bright cyan blobs)
                val basinNoise = fbm(nx * 5.5f + 1.3f, ny * 3.2f + 2.7f, 3)

                // Deep abyssal navy -> oceanic mid-blue -> subtle coastal shelf teal-navy
                var r = 6.5f + basinNoise * 4.5f + poleLat * 5.0f
                var g = 23.0f + basinNoise * 8.5f + (1f - poleLat) * 5.0f + poleLat * 6.0f
                var b = 42.0f + basinNoise * 13.0f + (1f - poleLat) * 6.0f + poleLat * 3.0f

                // Continental slope lift
                r += basinSlope * 5.5f
                g += basinSlope * 14.0f
                b += basinSlope * 17.0f

                // Continental shelf (hugs real coastlines and archipelagos)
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
     * Synthesizes geographically faithful strategy-map biomes, mountain ranges, directional NW->SE
     * topographic hillshade, and polar glacial ice strictly aligned with Natural Earth coordinates.
     */
    private fun bakeTerrainRelief(
        doc: WorldMapDocument,
        base: BaseMapTextures,
        w: Int,
        h: Int
    ): Bitmap {
        // Rasterize land mask dilated slightly (2px) so coastline borders never bleed ocean color
        val landMaskBmp = Bitmap.createBitmap(w, h, Bitmap.Config.ALPHA_8)
        val maskCanvas = Canvas(landMaskBmp)
        maskCanvas.scale(w / doc.width, h / doc.height)
        val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.FILL
            color = Color.WHITE
        }
        val dilatePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = (doc.width / w) * 3.5f
            color = Color.WHITE
        }
        maskCanvas.drawPath(doc.allLandPath, fillPaint)
        maskCanvas.drawPath(doc.allLandPath, dilatePaint)

        val maskPx = IntArray(w * h)
        landMaskBmp.getPixels(maskPx, 0, w, 0, 0, w, h)
        landMaskBmp.recycle()

        // Extract pixel arrays from real bundled textures for micro-relief & polar ice
        val detW = base.terrainDetail.width
        val detH = base.terrainDetail.height
        val detPx = IntArray(detW * detH)
        base.terrainDetail.getPixels(detPx, 0, detW, 0, 0, detW, detH)

        val iceW = base.polarIce.width
        val iceH = base.polarIce.height
        val icePx = IntArray(iceW * iceH)
        base.polarIce.getPixels(icePx, 0, iceW, 0, 0, iceW, iceH)

        // Pass 1: Compute heightfield + biome base colors only on land pixels
        val heightBuf = FloatArray(w * h)
        val baseRgb = IntArray(w * h)
        val scaleX = doc.width / w
        val scaleY = doc.height / h

        for (y in 0 until h) {
            val wy = (y + 0.5f) * scaleY
            val rowOff = y * w
            val detY = ((y * 3) % detH + detH) % detH
            val iceY = ((y * 2) % iceH + iceH) % iceH

            for (x in 0 until w) {
                val idx = rowOff + x
                if (((maskPx[idx] ushr 24) and 0xFF) == 0) {
                    baseRgb[idx] = 0xFF1D3A2A.toInt()
                    continue
                }
                val wx = (x + 0.5f) * scaleX
                val (lon, lat) = GeoMath.invert(doc.k, doc.dx, doc.dy, wx, wy)

                val detX = ((x * 3) % detW + detW) % detW
                val detVal = ((detPx[detY * detW + detX] shr 8) and 0xFF) / 255f // 0..1 neutral ~0.5

                val elev = computeElevation(lon, lat, detVal)
                heightBuf[idx] = elev

                val isAntarctica = lat < -60.5f
                val isGreenland = lon in -72f..-14f && lat > 59.5f
                if (isAntarctica || isGreenland) {
                    val iceX = ((x * 2) % iceW + iceW) % iceW
                    val ic = icePx[iceY * iceW + iceX]
                    val ir = ((ic shr 16) and 0xFF).toFloat()
                    val ig = ((ic shr 8) and 0xFF).toFloat()
                    val ib = (ic and 0xFF).toFloat()
                    // Blend glacial ice texture with ice-sheet dome & blue crevasse depth
                    val glacialTint = if (isAntarctica) 0.94f else 0.90f
                    val r = (ir * glacialTint + 8f * elev).coerceIn(140f, 240f).toInt()
                    val g = (ig * (glacialTint + 0.02f) + 10f * elev).coerceIn(160f, 246f).toInt()
                    val b = (ib * (glacialTint + 0.05f) + 12f * elev).coerceIn(178f, 252f).toInt()
                    baseRgb[idx] = (0xFF shl 24) or (r shl 16) or (g shl 8) or b
                } else {
                    baseRgb[idx] = computeBiomeColor(lon, lat, elev, detVal)
                }
            }
        }

        // Pass 2: Directional NW -> SE topographic hillshade + subtle texture relief
        val outPixels = IntArray(w * h)
        for (y in 0 until h) {
            val rowOff = y * w
            val yUp = max(0, y - 1) * w
            val yDn = min(h - 1, y + 1) * w
            val detY = ((y * 3) % detH + detH) % detH

            for (x in 0 until w) {
                val idx = rowOff + x
                val c = baseRgb[idx]
                if (((maskPx[idx] ushr 24) and 0xFF) == 0) {
                    outPixels[idx] = c
                    continue
                }

                val xL = max(0, x - 1)
                val xR = min(w - 1, x + 1)
                val dzdx = (heightBuf[rowOff + xR] - heightBuf[rowOff + xL]) * 4.6f
                val dzdy = (heightBuf[yDn + x] - heightBuf[yUp + x]) * 4.6f

                // Light vector from NW (-0.62, -0.62, 0.48)
                val nx = -dzdx
                val ny = -dzdy
                val nz = 1.0f
                val invLen = 1f / sqrt(nx * nx + ny * ny + nz * nz)
                val ndl = ((nx * -0.62f + ny * -0.62f + nz * 0.48f) * invLen).coerceIn(0f, 1f)

                val detX = ((x * 3) % detW + detW) % detW
                val detLuma = (((detPx[detY * detW + detX] shr 8) and 0xFF) / 255f) - 0.5f

                // Warm sunlight on NW slopes, cool slate-indigo tint in deep valleys
                val shadeDelta = (ndl - 0.48f) * 1.12f + detLuma * 0.24f
                val shadeMul = (1.0f + shadeDelta).coerceIn(0.64f, 1.32f)

                var r = ((c shr 16) and 0xFF) * shadeMul
                var g = ((c shr 8) and 0xFF) * shadeMul
                var b = (c and 0xFF) * shadeMul

                if (shadeDelta < -0.04f) {
                    // Cool atmospheric shadow shift in mountain valleys
                    val cool = (-shadeDelta * 18f).coerceAtMost(14f)
                    b += cool
                    g += cool * 0.35f
                } else if (shadeDelta > 0.08f) {
                    // Subtle warm golden sunlight on sunlit ridges
                    val warm = (shadeDelta * 14f).coerceAtMost(12f)
                    r += warm
                    g += warm * 0.65f
                }

                outPixels[idx] = (0xFF shl 24) or
                    (r.toInt().coerceIn(0, 255) shl 16) or
                    (g.toInt().coerceIn(0, 255) shl 8) or
                    b.toInt().coerceIn(0, 255)
            }
        }

        val out = Bitmap.createBitmap(w, h, Bitmap.Config.RGB_565)
        out.setPixels(outPixels, 0, w, 0, 0, w, h)
        out.setHasMipMap(true)
        return out
    }

    private fun computeElevation(lon: Float, lat: Float, detVal: Float): Float {
        var mountain = 0f
        for (i in MOUNTAIN_RANGES.indices) {
            val seg = MOUNTAIN_RANGES[i]
            // Fast bounding-box reject before segment distance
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

        // Ridged multifractal modulation sculpts realistic mountain ridges & foothills
        val r1 = 1f - abs(fbm(lon * 0.14f + 5.2f, lat * 0.14f + 1.9f, 3) * 2f - 1f)
        val r2 = 1f - abs(fbm(lon * 0.34f - 2.1f, lat * 0.34f + 7.4f, 2) * 2f - 1f)
        val ridge = r1 * 0.68f + r2 * 0.32f
        val gentleHills = fbm(lon * 0.08f + 11f, lat * 0.08f - 4f, 3) * 0.20f

        val sculptedMountain = mountain * (0.48f + 0.72f * ridge * ridge)
        return (gentleHills + sculptedMountain + (detVal - 0.5f) * (0.10f + mountain * 0.18f)).coerceIn(0f, 1.25f)
    }

    private fun computeBiomeColor(lon: Float, lat: Float, elev: Float, detVal: Float): Int {
        val absLat = abs(lat)
        val macroNoise = fbm(lon * 0.045f + 3.1f, lat * 0.045f + 8.4f, 3)
        val microNoise = fbm(lon * 0.18f - 6.2f, lat * 0.18f + 2.3f, 2)

        // Compute arid & lush rainforest influences from real geographic regions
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

        // Base vibrant strategy-map palette by latitude belt
        var r: Float
        var g: Float
        var b: Float
        when {
            absLat < 15f -> { // Equatorial / Tropical
                val t = absLat / 15f
                r = lerp(42f, 64f, t)
                g = lerp(96f, 118f, t)
                b = lerp(52f, 58f, t)
            }
            absLat < 35f -> { // Subtropical / Warm temperate
                val t = (absLat - 15f) / 20f
                r = lerp(64f, 92f, t)
                g = lerp(118f, 130f, t)
                b = lerp(58f, 68f, t)
            }
            absLat < 56f -> { // Temperate forests & plains
                val t = (absLat - 35f) / 21f
                r = lerp(92f, 68f, t)
                g = lerp(130f, 108f, t)
                b = lerp(68f, 70f, t)
            }
            absLat < 68f -> { // Boreal taiga -> tundra
                val t = (absLat - 56f) / 12f
                r = lerp(68f, 126f, t)
                g = lerp(108f, 138f, t)
                b = lerp(70f, 124f, t)
            }
            else -> { // High Arctic tundra / frost
                val t = ((absLat - 68f) / 14f).coerceIn(0f, 1f)
                r = lerp(126f, 184f, t)
                g = lerp(138f, 198f, t)
                b = lerp(124f, 198f, t)
            }
        }

        // Apply rich rainforest canopy
        if (lush > 0.02f) {
            val k = (lush * (0.75f + 0.35f * macroNoise)).coerceIn(0f, 1f)
            r = lerp(r, 34f, k)
            g = lerp(g, 88f, k)
            b = lerp(b, 47f, k)
        }

        // Apply savanna transition & warm ochre desert tones
        val dry = (aridity + (macroNoise - 0.52f) * 0.22f).coerceIn(0f, 1f)
        if (dry > 0.15f) {
            val sav = smoothstep(0.15f, 0.52f, dry)
            r = lerp(r, 154f, sav * 0.72f)
            g = lerp(g, 146f, sav * 0.62f)
            b = lerp(b, 84f, sav * 0.65f)

            val des = smoothstep(0.45f, 0.88f, dry)
            r = lerp(r, 206f + (microNoise - 0.5f) * 18f, des)
            g = lerp(g, 170f + (microNoise - 0.5f) * 14f, des)
            b = lerp(b, 112f + (microNoise - 0.5f) * 12f, des)
        }

        // Natural regional organic variation
        val varShift = (macroNoise - 0.5f) * 18f + (detVal - 0.5f) * 14f
        r += varShift * 0.9f
        g += varShift
        b += varShift * 0.6f

        // Alpine rock & snow-capped peaks on high mountains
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
        // Horizontal pass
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
        // Vertical pass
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
