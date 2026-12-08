package com.example.graphics

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.util.Log
import com.example.R
import com.example.geo.GeoMath
import com.example.geo.ProjectedUrbanCenter
import com.example.geo.WorldMapDocument
import com.example.geo.WorldRect
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import kotlin.coroutines.coroutineContext
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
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
    val polarIceH: Int,
    val urbanFabric: Bitmap,
    val urbanFabricPx: IntArray,
    val urbanFabricW: Int,
    val urbanFabricH: Int,
    val terrainMicro: Bitmap,
    val terrainMicroPx: IntArray,
    val terrainMicroW: Int,
    val terrainMicroH: Int,
    val fallbackReasons: List<String> = emptyList()
)

/**
 * Per-tier & LOD relief shading calibration keeping mountains finely detailed, natural,
 * low-profile, and non-intrusive across Low, Medium, High, and Ultra tiers.
 */
data class ReliefCalibration(
    val qualityTier: Int,
    val isRegionalClosePass: Boolean,
    val visualHeightScale: Float,
    val slopeScale: Float,
    val shadeGain: Float,
    val creviceGain: Float,
    val detailWeight: Float,
    val microWeight: Float,
    val minShade: Float,
    val maxShade: Float,
    val urbanBlendStrength: Float,
    val capitalReliefCap: Float
)

/**
 * Geographically exact world-space core textures baked from Natural Earth polygons:
 * - bathymetry: preserved deep navy ocean & smooth coastal shelves (untouched!)
 * - terrainRelief: ARGB_8888 alpha-masked coastlines + Google Earth-grade satellite biomes
 *   + refined low-profile hillshade + biome-matched urban fabric at verified capitals/cities
 */
/** Saída do bake de terreno: cor (sem sombra no modo 3A) e mapa de altura codificado em 16 bits. */
data class TerrainBakeOutput(
    val color: Bitmap,
    val height: Bitmap?
)

data class BakedWorldTextures(
    val bathymetry: Bitmap,
    val terrainRelief: Bitmap,
    val qualityTier: Int,
    val isFullDataset: Boolean,
    val datasetFingerprint: String,
    val requestedQualityTier: Int = qualityTier,
    val isFallback: Boolean = false,
    val fallbackReason: String? = null,
    /** Fase 3A: mapa de altura (16 bits em R,G) para o shader de relevo. Nulo fora do modo Ultra em API 33+. */
    val heightMap: Bitmap? = null
)

object WorldTextureBaker {

    private const val TAG = "WorldTextureBaker"
    const val TILE_GRID_COLS = 8
    const val TILE_GRID_ROWS = 4

    const val TIER_LOW = 0
    const val TIER_MEDIUM = 1
    const val TIER_HIGH = 2
    const val TIER_ULTRA = 3

    private const val DEG_TO_RAD = (PI / 180.0).toFloat()
    // Isotropic scale mapping projected world pixels (9600x5000) to ~equatorial degrees (1:1 X/Y everywhere!)
    private const val INV_WORLD_DEG = 1f / 28f

    private data class MountainSegment(
        val lon1: Float,
        val lat1: Float,
        val lon2: Float,
        val lat2: Float,
        val widthDeg: Float,
        val peakHeight: Float
    )

    private data class PlateauRegion(
        val lon: Float,
        val lat: Float,
        val rx: Float,
        val ry: Float,
        val lift: Float
    )

    /**
     * Satellite-calibrated surface zone with target RGB pigment matching Google Earth imagery
     * (e.g. terracotta Australian Outback, peach-cream Sahara, dark Tibesti/Hoggar massifs,
     * taupe Andes, cool sandy Gobi/Taklamakan, olive-brown Siberian plateau, emerald Amazon).
     */
    private data class SurfacePigmentZone(
        val lon: Float,
        val lat: Float,
        val rx: Float,
        val ry: Float,
        val r: Float,
        val g: Float,
        val b: Float,
        val strength: Float
    )

    private data class GlacierSpot(
        val lon: Float,
        val lat: Float,
        val rx: Float,
        val ry: Float,
        val strength: Float
    )

    // Compact, authentic Canadian glacier spots (Ellesmere, Devon, Baffin, Yukon Kluane/St. Elias)
    private val CANADA_GLACIER_SPOTS = listOf(
        GlacierSpot(-79.5f, 80.4f, 4.2f, 1.85f, 0.94f), // Northern Ellesmere & Axel Heiberg icefields
        GlacierSpot(-83.6f, 75.2f, 2.4f, 1.00f, 0.88f), // Devon Island ice cap
        GlacierSpot(-73.4f, 70.1f, 2.2f, 1.10f, 0.86f), // Barnes Ice Cap (Baffin)
        GlacierSpot(-66.6f, 67.3f, 1.8f, 0.90f, 0.84f), // Penny Ice Cap (Baffin)
        GlacierSpot(-139.4f, 60.7f, 1.55f, 0.82f, 0.78f) // Kluane / Mt. Logan high peaks (Yukon, Canada)
    )

    // Authentic interior glacier caps of Iceland (Vatnajökull, Langjökull/Hofsjökull, Mýrdalsjökull)
    private val ICELAND_GLACIER_SPOTS = listOf(
        GlacierSpot(-16.8f, 64.42f, 1.60f, 0.56f, 0.94f), // Vatnajökull
        GlacierSpot(-19.5f, 64.78f, 1.18f, 0.44f, 0.86f), // Hofsjökull & Langjökull
        GlacierSpot(-19.0f, 63.65f, 0.74f, 0.28f, 0.82f)  // Mýrdalsjökull
    )

    // Comprehensive real-world mountain ranges (including full Russian, Canadian Arctic, Icelandic & Antarctic chains)
    private val MOUNTAIN_RANGES = listOf(
        // South America: Andes, Brazilian Highlands, Guiana Shield
        MountainSegment(-77f, 10f, -76f, -12f, 3.8f, 0.96f),
        MountainSegment(-76f, -12f, -68f, -22f, 5.2f, 1.02f),
        MountainSegment(-68f, -22f, -70f, -36f, 3.6f, 0.96f),
        MountainSegment(-70f, -36f, -73f, -53f, 3.2f, 0.84f),
        MountainSegment(-48f, -12f, -43f, -23f, 5.0f, 0.36f),
        MountainSegment(-66f, 5f, -58f, 3f, 4.4f, 0.36f),

        // North & Central America: Alaska, Yukon/Mackenzie, Arctic Cordillera, Rockies, Sierra Nevada, Sierra Madre, Appalachians
        MountainSegment(-156f, 62.5f, -138f, 60f, 4.4f, 0.94f),
        MountainSegment(-160f, 68f, -142f, 68.5f, 3.2f, 0.62f), // Brooks Range
        MountainSegment(-136f, 65.2f, -125.5f, 61.2f, 3.4f, 0.68f), // Mackenzie Mountains (Canada)
        MountainSegment(-135f, 59f, -118f, 50f, 5.4f, 0.88f),
        MountainSegment(-123f, 48f, -118.5f, 36f, 3.2f, 0.78f), // Cascades & Sierra Nevada
        MountainSegment(-118f, 50f, -106f, 37f, 6.4f, 0.92f), // Rockies
        MountainSegment(-108f, 37f, -104f, 29f, 5.4f, 0.74f),
        MountainSegment(-108f, 29f, -102f, 19f, 4.2f, 0.78f), // Sierra Madre Occidental
        MountainSegment(-101f, 26f, -97f, 18f, 3.4f, 0.76f), // Sierra Madre Oriental & Volcanic Axis
        MountainSegment(-96f, 17f, -83f, 9f, 2.8f, 0.64f),
        MountainSegment(-84f, 35f, -74f, 42f, 3.8f, 0.42f), // Appalachians
        MountainSegment(-74f, 42f, -64f, 47f, 3.4f, 0.38f),
        MountainSegment(-64.5f, 58.8f, -62.5f, 55.2f, 2.4f, 0.48f), // Torngat Mountains (Labrador/Quebec)
        MountainSegment(-77.5f, 72.5f, -63.5f, 65.0f, 3.0f, 0.60f), // Baffin Mountains / Arctic Cordillera
        MountainSegment(-88.5f, 78.6f, -68.0f, 82.0f, 2.8f, 0.58f), // Innuitian Mountains (Ellesmere/Axel Heiberg)

        // Europe & Iceland: Pyrenees, Cantabrian/Betic, Alps, Apennines, Carpathians, Balkans, Scandinavia, Scotland, Iceland
        MountainSegment(-21.2f, 64.5f, -15.2f, 64.9f, 1.6f, 0.56f), // Iceland Central Volcanic Highlands
        MountainSegment(-6f, 43f, -1f, 43f, 1.8f, 0.56f),
        MountainSegment(-2f, 42.6f, 3.2f, 42.4f, 2.0f, 0.78f), // Pyrenees
        MountainSegment(-5f, 37f, -1f, 38f, 1.8f, 0.58f), // Sierra Nevada Spain
        MountainSegment(6f, 45.2f, 15.8f, 47.0f, 2.6f, 0.96f), // Alps
        MountainSegment(10.5f, 44.2f, 16f, 38.8f, 2.0f, 0.58f), // Apennines
        MountainSegment(18.5f, 49.2f, 26f, 45.8f, 2.8f, 0.66f), // Carpathians
        MountainSegment(15.5f, 44.5f, 24.5f, 40f, 3.0f, 0.62f), // Dinaric & Balkans
        MountainSegment(6.5f, 60f, 18.5f, 68.5f, 3.0f, 0.72f), // Scandinavian Mts
        MountainSegment(-5.5f, 56.5f, -3.5f, 58f, 1.8f, 0.46f), // Scottish Highlands

        // Middle East & Caucasus: Pontic, Taurus, Caucasus, Elburz, Zagros, Hindu Kush, Hejaz/Asir
        MountainSegment(28f, 40.5f, 42.5f, 40.8f, 3.2f, 0.70f), // Pontic / N Anatolia
        MountainSegment(29f, 37.2f, 43f, 38.2f, 3.2f, 0.68f), // Taurus / S Anatolia
        MountainSegment(38.5f, 44f, 48.8f, 40.5f, 2.6f, 0.96f), // Caucasus
        MountainSegment(49f, 36.8f, 58f, 36.2f, 2.6f, 0.84f), // Elburz
        MountainSegment(44.5f, 36f, 56.5f, 27.5f, 4.2f, 0.78f), // Zagros
        MountainSegment(62f, 34.5f, 73f, 36.5f, 4.2f, 0.90f), // Hindu Kush / Pamir
        MountainSegment(36f, 28f, 44f, 14f, 2.6f, 0.64f), // Hejaz & Asir Red Sea Rim

        // RUSSIA & SIBERIA (antimeridian-safe Far East & non-stretched Arctic chains!)
        MountainSegment(58.5f, 51.5f, 60.5f, 62f, 2.8f, 0.56f), // Southern & Central Urals
        MountainSegment(60.5f, 62f, 66.5f, 68.5f, 2.6f, 0.58f), // Northern & Polar Urals
        MountainSegment(54.5f, 71f, 66f, 76.5f, 2.2f, 0.52f), // Novaya Zemlya
        MountainSegment(82.5f, 49.5f, 92f, 51.2f, 4.2f, 0.84f), // Altai Mountains
        MountainSegment(92f, 51.2f, 103.5f, 52.5f, 3.8f, 0.78f), // Western & Eastern Sayan
        MountainSegment(104f, 51.5f, 118.5f, 56.5f, 4.6f, 0.64f), // Baikal & Transbaikal Highlands
        MountainSegment(90f, 68.5f, 103f, 68.8f, 3.6f, 0.54f), // Putorana Plateau Escarpment
        MountainSegment(94f, 59f, 112f, 66f, 6.0f, 0.42f), // Central Siberian Plateau Ridges
        MountainSegment(118.5f, 56.5f, 136f, 55.8f, 4.2f, 0.68f), // Stanovoy Range
        MountainSegment(127f, 69.5f, 134f, 64.5f, 3.4f, 0.74f), // Verkhoyansk Range North
        MountainSegment(134f, 64.5f, 139.5f, 61.5f, 3.4f, 0.72f), // Verkhoyansk Range South
        MountainSegment(135.5f, 68.5f, 149f, 63.5f, 3.8f, 0.82f), // Chersky Range
        MountainSegment(149f, 62.5f, 162.5f, 64.8f, 3.8f, 0.64f), // Kolyma Highlands
        MountainSegment(162.5f, 64.8f, 173.5f, 66.8f, 3.4f, 0.58f), // Anadyr / West Chukotka
        MountainSegment(173.5f, 66.8f, -173.5f, 66.0f, 3.0f, 0.52f), // East Chukotka (wraps across ±180°)
        MountainSegment(164f, 60.5f, 173.5f, 62.8f, 2.8f, 0.62f), // Koryak Highlands
        MountainSegment(156.5f, 51.5f, 162.5f, 59.8f, 2.5f, 0.86f), // Kamchatka Volcanic Spine
        MountainSegment(132.5f, 43.5f, 140f, 51.5f, 2.8f, 0.58f), // Sikhote-Alin

        // Central & High Asia: Himalayas, Karakoram, Kunlun, Tian Shan, Qilian, Hengduan
        MountainSegment(72f, 36.2f, 84f, 28.5f, 4.4f, 1.12f), // Karakoram & West Himalayas
        MountainSegment(84f, 28.5f, 97f, 28.2f, 4.6f, 1.10f), // Central & East Himalayas
        MountainSegment(76f, 36.5f, 98f, 35.8f, 4.6f, 0.96f), // Kunlun & Qilian
        MountainSegment(97f, 33.5f, 102.5f, 24.5f, 4.2f, 0.86f), // Hengduan Mts
        MountainSegment(70.5f, 41.2f, 90f, 43.5f, 3.8f, 0.90f), // Tian Shan
        MountainSegment(98f, 47f, 108f, 46.5f, 4.5f, 0.62f), // Khangai / Mongolian Altai

        // South, East & SE Asia: Western Ghats, Indochina, Japan, Taiwan, Borneo, Sumatra, New Guinea
        MountainSegment(73.5f, 20f, 77f, 9f, 2.2f, 0.50f), // Western Ghats
        MountainSegment(98f, 24f, 102f, 14f, 3.4f, 0.54f), // Shan / Annamite
        MountainSegment(137f, 35.5f, 141.5f, 41f, 2.0f, 0.72f), // Japanese Alps
        MountainSegment(96f, 4.5f, 105f, -5.8f, 2.0f, 0.62f), // Sumatra Barisan
        MountainSegment(115f, 2f, 117.5f, 6f, 2.2f, 0.58f), // Borneo Kinabalu / Crocker
        MountainSegment(135.5f, -3.8f, 147.5f, -8.5f, 2.8f, 0.86f), // New Guinea Central Cordillera

        // Africa: Atlas, Tibesti, Hoggar, Ethiopian Highlands, East African Rift, Drakensberg, Madagascar
        MountainSegment(-9f, 31f, 7.5f, 36.2f, 2.8f, 0.74f), // Atlas
        MountainSegment(16.5f, 21.5f, 19.5f, 19.5f, 2.6f, 0.68f), // Tibesti Massif
        MountainSegment(4.5f, 23.5f, 7.5f, 22.5f, 2.8f, 0.56f), // Hoggar / Ahaggar
        MountainSegment(37.5f, 14.5f, 39.5f, 6.5f, 4.4f, 0.86f), // Ethiopian Highlands
        MountainSegment(35.8f, 2f, 33.8f, -12.5f, 4.0f, 0.66f), // East African Rift
        MountainSegment(29.8f, -23.5f, 26.5f, -32.2f, 3.4f, 0.68f), // Drakensberg
        MountainSegment(46.5f, -16f, 47.2f, -23.5f, 2.4f, 0.54f), // Madagascar Highlands
        MountainSegment(14.5f, -10f, 16f, -18f, 3.8f, 0.46f), // Angolan Escarpment

        // Australia & New Zealand
        MountainSegment(145f, -17f, 151.5f, -31f, 3.2f, 0.50f),
        MountainSegment(151.5f, -31f, 146.5f, -37.5f, 2.8f, 0.60f),
        MountainSegment(172.5f, -41.5f, 167.5f, -45.5f, 2.1f, 0.84f), // Southern Alps NZ

        // Antarctica: organic segmented chains (replaces straight horizontal polar bar!)
        MountainSegment(-60f, -64f, -72f, -74f, 3.4f, 0.78f),      // Antarctic Peninsula
        MountainSegment(-87f, -77.5f, -80f, -80.2f, 3.6f, 0.84f),  // Ellsworth / Vinson Massif
        MountainSegment(-32f, -80.5f, -55f, -83.2f, 3.6f, 0.66f),  // Pensacola & Shackleton Range
        MountainSegment(-12f, -72.0f, 24f, -71.5f, 3.6f, 0.64f),   // Queen Maud Land Escarpment
        MountainSegment(62f, -70.5f, 76f, -73.8f, 3.8f, 0.60f),    // Prince Charles Mts
        MountainSegment(74f, -79.5f, 112f, -81.2f, 5.2f, 0.56f),   // Gamburtsev / East Antarctic Dome
        MountainSegment(145f, -83.5f, 162f, -78.5f, 4.2f, 0.74f),  // Transantarctic Central
        MountainSegment(162f, -78.5f, 168f, -71.5f, 3.8f, 0.78f)   // Victoria Land
    )

    // Elevated continental plateaus & shields (gives authentic Google Earth raised relief blocks)
    private val PLATEAU_REGIONS = listOf(
        PlateauRegion(88f, 33.2f, 11.5f, 4.6f, 0.56f),    // Tibetan Plateau
        PlateauRegion(104f, 64.5f, 14.5f, 5.8f, 0.26f),   // Central Siberian Plateau (Russia!)
        PlateauRegion(105f, 44.5f, 12.5f, 4.8f, 0.22f),   // Mongolian Plateau
        PlateauRegion(54f, 32f, 8.5f, 4.5f, 0.28f),       // Iranian Plateau
        PlateauRegion(34f, 39f, 6.2f, 2.4f, 0.24f),       // Anatolian Plateau
        PlateauRegion(-112f, 38.5f, 7.5f, 5.0f, 0.26f),   // Colorado Plateau & Great Basin
        PlateauRegion(-102f, 23.5f, 4.4f, 5.4f, 0.26f),   // Mexican Central Plateau
        PlateauRegion(-68.5f, -18f, 3.0f, 4.8f, 0.42f),   // Andean Altiplano
        PlateauRegion(-47f, -15f, 8.8f, 7.6f, 0.14f),     // Brazilian Highlands
        PlateauRegion(39f, 9.5f, 4.4f, 4.0f, 0.30f),      // Ethiopian Highlands
        PlateauRegion(24.5f, -26f, 7.2f, 6.2f, 0.20f),    // Southern African Highveld
        PlateauRegion(77f, 17f, 4.2f, 5.2f, 0.16f),       // Deccan Plateau
        PlateauRegion(-72f, 54f, 12.5f, 6.0f, 0.14f)      // Canadian Shield Uplands
    )

    // Authentic Google Earth satellite surface pigment zones (matched to the 8 screenshots!)
    private val SURFACE_ZONES = listOf(
        // --- Deserts & Arid Plateaus ---
        // Sahara luminous warm peach-sand
        SurfacePigmentZone(10f, 23.5f, 27.5f, 9.2f, 218f, 188f, 158f, 0.96f),
        // Sahara dark volcanic massifs (Tibesti, Hoggar/Ahaggar, Aïr)
        SurfacePigmentZone(18f, 21f, 3.8f, 2.8f, 120f, 102f, 94f, 0.72f),
        SurfacePigmentZone(6f, 23.5f, 4.2f, 3.0f, 126f, 108f, 98f, 0.65f),
        // Arabian Peninsula salmon-cream sand + dark basaltic Hejaz/Asir edge
        SurfacePigmentZone(46f, 22.5f, 11.5f, 8.8f, 214f, 176f, 150f, 0.94f),
        SurfacePigmentZone(39.5f, 22.5f, 3.2f, 7.2f, 134f, 114f, 104f, 0.56f),
        // Iranian / Karakum / Kyzylkum / Kazakh steppe
        SurfacePigmentZone(57f, 32f, 10.5f, 6.8f, 188f, 166f, 142f, 0.84f),
        SurfacePigmentZone(64f, 44.5f, 15.5f, 6.8f, 184f, 164f, 138f, 0.82f),
        // Taklamakan & Gobi pale sand-tan (Photos #2 & #7)
        SurfacePigmentZone(83f, 39.5f, 8.5f, 3.6f, 214f, 194f, 162f, 0.92f),
        SurfacePigmentZone(103f, 42.5f, 14.5f, 6.2f, 192f, 172f, 146f, 0.84f),
        // Tibetan Plateau cool dusty tan-gray (Photos #2 & #7)
        SurfacePigmentZone(88f, 33.2f, 12.2f, 4.8f, 178f, 160f, 144f, 0.82f),
        // Thar Desert
        SurfacePigmentZone(71f, 27f, 5.2f, 4.5f, 198f, 174f, 144f, 0.76f),
        // Australian Outback iconic terracotta-rust red (Photo #5!)
        SurfacePigmentZone(131.5f, -24.5f, 16.5f, 8.0f, 180f, 114f, 92f, 0.92f),
        // Lake Eyre / Central Australian pale salt basin
        SurfacePigmentZone(137.5f, -28.5f, 4.2f, 3.2f, 210f, 190f, 168f, 0.55f),
        // Southern Africa: Namib, Kalahari, Karoo dusty ochre-rose (Photo #3)
        SurfacePigmentZone(19.5f, -25.5f, 8.5f, 7.5f, 174f, 138f, 116f, 0.80f),
        // Horn of Africa arid rose-ochre
        SurfacePigmentZone(45.5f, 6.5f, 6.5f, 5.5f, 178f, 138f, 118f, 0.76f),
        // North America: Sonoran / Mojave / Great Basin / Western Plains (Photo #6)
        SurfacePigmentZone(-111.5f, 33.5f, 9.5f, 8.2f, 176f, 150f, 124f, 0.82f),
        SurfacePigmentZone(-103f, 41f, 8.5f, 8.0f, 146f, 134f, 108f, 0.56f), // Great Plains dry tan-olive
        // South America: Andes dry taupe, Atacama, Altiplano/Salar, Patagonia, NE Brazil Caatinga (Photo #1)
        SurfacePigmentZone(-69.5f, -21.5f, 4.6f, 9.5f, 182f, 158f, 138f, 0.86f),
        SurfacePigmentZone(-67.5f, -20.2f, 2.2f, 2.2f, 224f, 218f, 206f, 0.62f), // Salar de Uyuni glint
        SurfacePigmentZone(-68.5f, -43.5f, 5.2f, 7.5f, 142f, 124f, 108f, 0.68f), // Patagonia
        SurfacePigmentZone(-40f, -9f, 5.8f, 5.2f, 118f, 108f, 82f, 0.54f),       // Caatinga NE Brazil

        // --- Lush Rainforests & River Basins ---
        // Amazon Basin deep satellite emerald (Photo #1)
        SurfacePigmentZone(-62f, -4f, 16.5f, 10.5f, 42f, 76f, 48f, 0.94f),
        // Congo Basin deep equatorial forest (Photo #3)
        SurfacePigmentZone(21.5f, -0.5f, 11.5f, 7.5f, 46f, 78f, 50f, 0.90f),
        // Maritime SE Asia, Borneo, Sumatra, New Guinea (Photo #5)
        SurfacePigmentZone(112f, 0f, 23f, 10.5f, 48f, 82f, 50f, 0.88f),
        SurfacePigmentZone(141f, -5.5f, 9.5f, 4.5f, 44f, 78f, 48f, 0.90f),
        // Nile Valley & Delta fertile green strip
        SurfacePigmentZone(31.2f, 29.8f, 2.0f, 2.8f, 64f, 94f, 56f, 0.72f),

        // --- Russia, Siberia & Boreal Nuances (Photos #2, #4, #7, #8) ---
        // West Siberian Plain muted cool spruce-moss lowlands
        SurfacePigmentZone(74f, 61.5f, 13.5f, 6.8f, 58f, 82f, 68f, 0.68f),
        // Central Siberian Plateau warm olive-brown elevated taiga/rock
        SurfacePigmentZone(104f, 64.5f, 15.0f, 6.2f, 84f, 86f, 68f, 0.66f),
        // Eastern Siberia (Verkhoyansk/Chersky/Kolyma) cool brown-slate alpine taiga
        SurfacePigmentZone(142f, 65f, 18.0f, 6.0f, 92f, 88f, 76f, 0.64f),
        // Northern Canadian Shield mottled dark olive-gray
        SurfacePigmentZone(-82f, 56f, 22f, 7.5f, 72f, 82f, 68f, 0.56f)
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

    suspend fun loadBaseTextures(
        context: Context,
        failAssetNamesForTest: Set<String> = emptySet()
    ): BaseMapTextures = withContext(Dispatchers.IO) {
        val fallbacks = ArrayList<String>(4)

        val ocean = decodeScaledWithFallback(
            context = context,
            resId = R.drawable.img_ocean_surface_1796646053853,
            assetName = "img_ocean_surface",
            targetSize = 512,
            config = Bitmap.Config.RGB_565,
            fallbackColor = Color.rgb(20, 48, 72),
            failAssetNamesForTest = failAssetNamesForTest,
            fallbacksOut = fallbacks
        )
        val detail = decodeScaledWithFallback(
            context = context,
            resId = R.drawable.img_terrain_detail_1796646055209,
            assetName = "img_terrain_detail",
            targetSize = 512,
            config = Bitmap.Config.ARGB_8888,
            fallbackColor = Color.rgb(128, 128, 128),
            failAssetNamesForTest = failAssetNamesForTest,
            fallbacksOut = fallbacks
        )
        val ice = decodeScaledWithFallback(
            context = context,
            resId = R.drawable.img_polar_ice_1796646056650,
            assetName = "img_polar_ice",
            targetSize = 512,
            config = Bitmap.Config.RGB_565,
            fallbackColor = Color.rgb(220, 228, 234),
            failAssetNamesForTest = failAssetNamesForTest,
            fallbacksOut = fallbacks
        )
        val cloudsRaw = decodeScaledWithFallback(
            context = context,
            resId = R.drawable.img_cloud_wisps_1796646057320,
            assetName = "img_cloud_wisps",
            targetSize = 512,
            config = Bitmap.Config.ARGB_8888,
            fallbackColor = Color.rgb(36, 36, 36),
            failAssetNamesForTest = failAssetNamesForTest,
            fallbacksOut = fallbacks
        )
        val cloudsAlpha = extractCloudAlpha(cloudsRaw)
        if (cloudsAlpha !== cloudsRaw) cloudsRaw.recycle()

        val urban = decodeScaledWithFallback(
            context = context,
            resId = R.drawable.img_urban_fabric_hd_1796719064605,
            assetName = "img_urban_fabric_hd",
            targetSize = 512,
            config = Bitmap.Config.RGB_565,
            fallbackColor = Color.rgb(138, 134, 126),
            failAssetNamesForTest = failAssetNamesForTest,
            fallbacksOut = fallbacks
        )
        val micro = decodeScaledWithFallback(
            context = context,
            resId = R.drawable.img_terrain_micro_hd_1796719065757,
            assetName = "img_terrain_micro_hd",
            targetSize = 512,
            config = Bitmap.Config.RGB_565,
            fallbackColor = Color.rgb(128, 128, 128),
            failAssetNamesForTest = failAssetNamesForTest,
            fallbacksOut = fallbacks
        )

        val detW = detail.width
        val detH = detail.height
        val detPx = IntArray(detW * detH)
        detail.getPixels(detPx, 0, detW, 0, 0, detW, detH)

        val iceW = ice.width
        val iceH = ice.height
        val icePx = IntArray(iceW * iceH)
        ice.getPixels(icePx, 0, iceW, 0, 0, iceW, iceH)

        val urbW = urban.width
        val urbH = urban.height
        val urbPx = IntArray(urbW * urbH)
        urban.getPixels(urbPx, 0, urbW, 0, 0, urbW, urbH)

        val micW = micro.width
        val micH = micro.height
        val micPx = IntArray(micW * micH)
        micro.getPixels(micPx, 0, micW, 0, 0, micW, micH)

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
            polarIceH = iceH,
            urbanFabric = urban,
            urbanFabricPx = urbPx,
            urbanFabricW = urbW,
            urbanFabricH = urbH,
            terrainMicro = micro,
            terrainMicroPx = micPx,
            terrainMicroW = micW,
            terrainMicroH = micH,
            fallbackReasons = fallbacks
        )
    }

    suspend fun bakeGlobalBathymetry(doc: WorldMapDocument): Bitmap = withContext(Dispatchers.Default) {
        bakeBathymetryInternal(doc, 768, 400)
    }

    /**
     * Explicit 4-tier global terrain dimensions:
     * - Tier 0 (Low):    1280 x 667  (lightweight & fast)
     * - Tier 1 (Medium): 1920 x 1000 (balanced HD)
     * - Tier 2 (High):   2560 x 1333 (or 2048 x 1067 on <256MB heap)
     * - Tier 3 (Ultra):  4096 x 2133 (or 3840 x 2000 on <384MB heap — true 4K-class)
     */
    fun resolveGlobalTerrainDimensions(
        qualityTier: Int,
        maxHeapMb: Long = Runtime.getRuntime().maxMemory() / (1024L * 1024L)
    ): Pair<Int, Int> = when (qualityTier.coerceIn(TIER_LOW, TIER_ULTRA)) {
        TIER_ULTRA -> if (maxHeapMb >= 384L) 4096 to 2133 else 3840 to 2000
        TIER_HIGH -> if (maxHeapMb >= 256L) 2560 to 1333 else 2048 to 1067
        TIER_MEDIUM -> 1920 to 1000
        else -> 1280 to 667
    }

    /**
     * Returns calibrated, low-profile relief parameters per quality tier and LOD pass.
     * Dramatically lighter and finer than pre-Stage-7 hillshade so mountains read naturally
     * without towering dark walls or obscuring borders and country labels.
     */
    fun reliefCalibrationForTier(
        qualityTier: Int,
        isRegionalClosePass: Boolean = false
    ): ReliefCalibration {
        val tier = qualityTier.coerceIn(TIER_LOW, TIER_ULTRA)
        val base = when (tier) {
            TIER_ULTRA -> ReliefCalibration(
                qualityTier = tier,
                isRegionalClosePass = isRegionalClosePass,
                visualHeightScale = 0.56f,
                slopeScale = 2.75f,
                shadeGain = 0.66f,
                creviceGain = 0.68f,
                detailWeight = 0.085f,
                microWeight = 0.075f,
                minShade = 0.76f,
                maxShade = 1.20f,
                urbanBlendStrength = 0.54f,
                capitalReliefCap = 0.016f
            )
            TIER_HIGH -> ReliefCalibration(
                qualityTier = tier,
                isRegionalClosePass = isRegionalClosePass,
                visualHeightScale = 0.54f,
                slopeScale = 2.40f,
                shadeGain = 0.60f,
                creviceGain = 0.60f,
                detailWeight = 0.075f,
                microWeight = 0.055f,
                minShade = 0.78f,
                maxShade = 1.18f,
                urbanBlendStrength = 0.48f,
                capitalReliefCap = 0.014f
            )
            TIER_MEDIUM -> ReliefCalibration(
                qualityTier = tier,
                isRegionalClosePass = isRegionalClosePass,
                visualHeightScale = 0.50f,
                slopeScale = 2.00f,
                shadeGain = 0.52f,
                creviceGain = 0.50f,
                detailWeight = 0.060f,
                microWeight = 0.030f,
                minShade = 0.81f,
                maxShade = 1.16f,
                urbanBlendStrength = 0.40f,
                capitalReliefCap = 0.012f
            )
            else -> ReliefCalibration(
                qualityTier = tier,
                isRegionalClosePass = isRegionalClosePass,
                visualHeightScale = 0.46f,
                slopeScale = 1.60f,
                shadeGain = 0.42f,
                creviceGain = 0.40f,
                detailWeight = 0.045f,
                microWeight = 0.0f,
                minShade = 0.85f,
                maxShade = 1.13f,
                urbanBlendStrength = 0.30f,
                capitalReliefCap = 0.008f
            )
        }
        if (!isRegionalClosePass) return base
        // Close regional pass reveals finer micro-contours smoothly without growing exaggerated
        return base.copy(
            slopeScale = (base.slopeScale * 1.10f).coerceAtMost(3.05f),
            shadeGain = (base.shadeGain * 1.06f).coerceAtMost(0.70f),
            microWeight = (base.microWeight + 0.025f).coerceAtMost(0.095f),
            minShade = max(0.74f, base.minShade - 0.02f),
            maxShade = min(1.22f, base.maxShade + 0.02f),
            urbanBlendStrength = (base.urbanBlendStrength + 0.08f).coerceAtMost(0.60f)
        )
    }

    suspend fun bakeGlobalTerrain(
        doc: WorldMapDocument,
        base: BaseMapTextures,
        qualityTier: Int
    ): Bitmap = withContext(Dispatchers.Default) {
        val (terrainW, terrainH) = resolveGlobalTerrainDimensions(qualityTier)
        bakeTerrainRegionInternal(
            doc = doc,
            base = base,
            region = WorldRect(0f, 0f, doc.width, doc.height),
            w = terrainW,
            h = terrainH,
            qualityTier = qualityTier.coerceIn(TIER_LOW, TIER_ULTRA),
            isRegionalClosePass = false
        ).color
    }

    /** Lado, em texels, de uma tile regional HD para cada tier. */
    fun tileSizeFor(qualityTier: Int): Int = when (qualityTier.coerceIn(TIER_LOW, TIER_ULTRA)) {
        TIER_ULTRA -> 640
        TIER_HIGH -> 512
        TIER_MEDIUM -> 384
        else -> 256
    }

    suspend fun bakeRegionalTile(
        doc: WorldMapDocument,
        base: BaseMapTextures,
        row: Int,
        col: Int,
        qualityTier: Int
    ): Bitmap = withContext(Dispatchers.Default) {
        val tier = qualityTier.coerceIn(TIER_LOW, TIER_ULTRA)
        val tileSize = tileSizeFor(tier)
        val rect = tileWorldRect(doc, row, col)
        bakeTerrainRegionInternal(
            doc = doc,
            base = base,
            region = rect,
            w = tileSize,
            h = tileSize,
            qualityTier = tier,
            isRegionalClosePass = true
        ).color
    }

    /** Fase 3A: sombreamento no shader só no Ultra em Android 13+ (o resto mantém o bake sombreado). */
    fun shaderReliefEnabled(qualityTier: Int): Boolean =
        qualityTier >= TIER_ULTRA && android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.TIRAMISU

    /** Terreno global em camadas (cor + altura no modo 3A). */
    suspend fun bakeGlobalTerrainLayers(
        doc: WorldMapDocument,
        base: BaseMapTextures,
        qualityTier: Int
    ): TerrainBakeOutput = withContext(Dispatchers.Default) {
        val (terrainW, terrainH) = resolveGlobalTerrainDimensions(qualityTier)
        val tier = qualityTier.coerceIn(TIER_LOW, TIER_ULTRA)
        bakeTerrainRegionInternal(
            doc = doc,
            base = base,
            region = WorldRect(0f, 0f, doc.width, doc.height),
            w = terrainW,
            h = terrainH,
            qualityTier = tier,
            isRegionalClosePass = false,
            shadeInShader = shaderReliefEnabled(tier)
        )
    }

    /** Codifica altura normalizada [0,1] em 16 bits (R = byte alto, G = byte baixo). */
    private fun encodeHeight16(heights: FloatArray, w: Int, h: Int): Bitmap {
        val px = IntArray(w * h)
        for (i in px.indices) {
            val v = (heights[i].coerceIn(0f, 1f) * 65535f + 0.5f).toInt().coerceIn(0, 65535)
            px[i] = (0xFF shl 24) or ((v ushr 8) shl 16) or ((v and 0xFF) shl 8)
        }
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        bmp.setPixels(px, 0, w, 0, 0, w, h)
        return bmp
    }

    private fun decodeScaledWithFallback(
        context: Context,
        resId: Int,
        assetName: String,
        targetSize: Int,
        config: Bitmap.Config,
        fallbackColor: Int,
        failAssetNamesForTest: Set<String>,
        fallbacksOut: MutableList<String>
    ): Bitmap {
        if (assetName in failAssetNamesForTest) {
            val msg = "Asset HD '$assetName' indisponível (fallback sintético ativado)"
            Log.e(TAG, msg)
            fallbacksOut.add(msg)
            return createNeutralFallbackBitmap(targetSize.coerceAtMost(256), config, fallbackColor)
        }
        return runCatching {
            val opts = BitmapFactory.Options().apply {
                inPreferredConfig = config
                inScaled = false
            }
            val raw = BitmapFactory.decodeResource(context.resources, resId, opts)
                ?: throw IllegalStateException("BitmapFactory returned null for $assetName (resId=$resId)")
            val scaled = if (raw.width != targetSize || raw.height != targetSize) {
                Bitmap.createScaledBitmap(raw, targetSize, targetSize, true).also {
                    if (it !== raw) raw.recycle()
                }
            } else {
                raw
            }
            scaled.setHasMipMap(true)
            scaled
        }.getOrElse { err ->
            val msg = "Falha ao decodificar asset '$assetName': ${err.message ?: err.javaClass.simpleName} (fallback sintético ativado)"
            Log.e(TAG, msg, err)
            fallbacksOut.add(msg)
            createNeutralFallbackBitmap(targetSize.coerceAtMost(256), config, fallbackColor)
        }
    }

    private fun createNeutralFallbackBitmap(size: Int, config: Bitmap.Config, baseColor: Int): Bitmap {
        val safeSize = size.coerceIn(64, 256)
        val bmp = Bitmap.createBitmap(safeSize, safeSize, config)
        bmp.eraseColor(baseColor)
        bmp.setHasMipMap(true)
        return bmp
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
     * PRESERVED UNCHANGED: true geographic coastal bathymetry & deep navy ocean palette.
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
     * Bakes refined satellite terrain relief with:
     * 1. Crisp anti-aliased alpha coastlines
     * 2. Finer, lower-profile eroded ridges + smooth regional variation (never exaggerated walls)
     * 3. Natural satellite pigments matched to real continental imagery
     * 4. Biome-matched subtle urban fabric & delicate micro-relief at verified capitals/cities
     * 5. Gentle NW -> SE topographic hillshade calibrated per quality tier and LOD
     */
    private suspend fun bakeTerrainRegionInternal(
        doc: WorldMapDocument,
        base: BaseMapTextures,
        region: WorldRect,
        w: Int,
        h: Int,
        qualityTier: Int,
        isRegionalClosePass: Boolean,
        shadeInShader: Boolean = false
    ): TerrainBakeOutput {
        val calib = reliefCalibrationForTier(qualityTier, isRegionalClosePass)
        val highDetailPass = qualityTier >= TIER_HIGH || isRegionalClosePass
        val sx = w / region.width
        val sy = h / region.height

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

        // Spatial grid index for verified urban centers intersecting this region (O(1) per-pixel lookup)
        val urbanGridCols = 16
        val urbanGridRows = 8
        val urbanBuckets = Array<MutableList<ProjectedUrbanCenter>?>(urbanGridCols * urbanGridRows) { null }
        var hasRegionUrban = false
        val regionUrbanPad = 28f
        val allUrban = doc.urbanCenters
        for (i in allUrban.indices) {
            val uc = allUrban[i]
            val reach = uc.radiusWorld * 1.55f
            if (uc.worldX + reach < region.left - regionUrbanPad ||
                uc.worldX - reach > region.right + regionUrbanPad ||
                uc.worldY + reach < region.top - regionUrbanPad ||
                uc.worldY - reach > region.bottom + regionUrbanPad
            ) {
                continue
            }
            val cMin = (((uc.worldX - reach - region.left) / region.width) * urbanGridCols).toInt().coerceIn(0, urbanGridCols - 1)
            val cMax = (((uc.worldX + reach - region.left) / region.width) * urbanGridCols).toInt().coerceIn(0, urbanGridCols - 1)
            val rMin = (((uc.worldY - reach - region.top) / region.height) * urbanGridRows).toInt().coerceIn(0, urbanGridRows - 1)
            val rMax = (((uc.worldY + reach - region.top) / region.height) * urbanGridRows).toInt().coerceIn(0, urbanGridRows - 1)
            for (gr in rMin..rMax) {
                for (gc in cMin..cMax) {
                    val bIdx = gr * urbanGridCols + gc
                    val list = urbanBuckets[bIdx] ?: ArrayList<ProjectedUrbanCenter>(4).also { urbanBuckets[bIdx] = it }
                    list.add(uc)
                    hasRegionUrban = true
                }
            }
        }

        val detPx = base.terrainDetailPx
        val detW = base.terrainDetailW
        val detH = base.terrainDetailH
        val icePx = base.polarIcePx
        val iceW = base.polarIceW
        val iceH = base.polarIceH
        val urbPx = base.urbanFabricPx
        val urbW = base.urbanFabricW
        val urbH = base.urbanFabricH
        val micPx = base.terrainMicroPx
        val micW = base.terrainMicroW
        val micH = base.terrainMicroH

        val heightBuf = FloatArray(w * h)
        val baseRgb = IntArray(w * h)
        val invSx = region.width / w
        val invSy = region.height / h

        // Pass 1: Unified isotropic low-profile elevation + satellite biome color + biome-matched urban fabric
        for (y in 0 until h) {
            if ((y and 31) == 0) coroutineContext.ensureActive()
            val wy = region.top + (y + 0.5f) * invSy
            val iy = (doc.dy - wy) * INV_WORLD_DEG
            val rowOff = y * w
            val gRow = ((y * urbanGridRows) / h).coerceIn(0, urbanGridRows - 1)
            for (x in 0 until w) {
                val idx = rowOff + x
                if (!activeMask[idx]) continue

                val wx = region.left + (x + 0.5f) * invSx
                val ix = (wx - doc.dx) * INV_WORLD_DEG
                val (lon, lat) = GeoMath.invert(doc.k, doc.dx, doc.dy, wx, wy)

                val detVal = sampleDetailSeamless(wx, wy, detPx, detW, detH, highDetailPass)
                val microVal = if (calib.microWeight > 0f) {
                    sampleMicroSeamless(wx, wy, micPx, micW, micH, isRegionalClosePass)
                } else {
                    0.5f
                }

                var elev = computeVisualElevation(
                    lon = lon,
                    lat = lat,
                    ix = ix,
                    iy = iy,
                    detVal = detVal,
                    microVal = microVal,
                    calib = calib,
                    highDetailPass = highDetailPass
                )

                val isAntarctica = lat < -60.5f
                val isGreenland = isGreenlandGeo(lon, lat)
                val isIceland = lon in -25.0f..-13.0f && lat in 63.0f..66.8f
                var rgb = when {
                    isAntarctica -> computeAntarcticaColor(lon, lat, wx, wy, ix, iy, elev, detVal, icePx, iceW, iceH, highDetailPass)
                    isGreenland -> computeGreenlandColor(lat, wx, wy, ix, iy, detVal, exactAlpha, x, y, w, h, icePx, iceW, iceH, highDetailPass)
                    isIceland -> computeIcelandColor(lon, lat, wx, wy, ix, iy, elev, detVal, icePx, iceW, iceH, highDetailPass)
                    else -> computeSatelliteBiomeColor(lon, lat, wx, wy, ix, iy, elev, detVal, icePx, iceW, iceH, highDetailPass)
                }

                // Biome-matched subtle urban fabric & whisper-light capital micro-relief (never a mountain!)
                if (hasRegionUrban && !isAntarctica) {
                    val gCol = ((x * urbanGridCols) / w).coerceIn(0, urbanGridCols - 1)
                    val bucket = urbanBuckets[gRow * urbanGridCols + gCol]
                    if (bucket != null) {
                        var bestMask = 0f
                        var isCap = false
                        for (bi in bucket.indices) {
                            val uc = bucket[bi]
                            val dxU = wx - uc.worldX
                            val dyU = wy - uc.worldY
                            val maxR = uc.radiusWorld * 1.48f
                            val d2 = dxU * dxU + dyU * dyU
                            if (d2 < maxR * maxR) {
                                val dist = sqrt(d2)
                                // Organic silhouette modulation so urban patches follow natural sprawl instead of circles
                                val sprawlNoise = vnoise(wx * 0.24f + uc.worldX * 0.03f, wy * 0.24f - uc.worldY * 0.03f)
                                val effRadius = uc.radiusWorld * (0.76f + sprawlNoise * 0.44f)
                                val radial = (1f - dist / effRadius).coerceIn(0f, 1f)
                                val mask = radial * radial * (3f - 2f * radial)
                                val weighted = if (uc.isCapital) mask else mask * 0.78f
                                if (weighted > bestMask) {
                                    bestMask = weighted
                                    isCap = uc.isCapital
                                }
                            }
                        }
                        if (bestMask > 0.02f) {
                            val urbSample = sampleUrbanFabricSeamless(wx, wy, urbPx, urbW, urbH, highDetailPass)
                            val ur = ((urbSample shr 16) and 0xFF).toFloat()
                            val ug = ((urbSample shr 8) and 0xFF).toFloat()
                            val ub = (urbSample and 0xFF).toFloat()
                            val urbLuma = (ur * 0.30f + ug * 0.59f + ub * 0.11f) / 255f

                            val br = ((rgb shr 16) and 0xFF).toFloat()
                            val bg = ((rgb shr 8) and 0xFF).toFloat()
                            val bb = (rgb and 0xFF).toFloat()

                            // Harmonize urban fabric color with local terrain biome (never identical gray stamps)
                            val isAridBiome = br > bg + 12f && br > 142f
                            val isColdBiome = abs(lat) > 56f || (br > 175f && bg > 180f && bb > 185f)
                            val isLushBiome = bg > br + 10f && bg > 72f

                            val targetR: Float
                            val targetG: Float
                            val targetB: Float
                            when {
                                isAridBiome -> {
                                    // Warm sandstone / sunlit adobe urban grid matching desert palette
                                    targetR = lerp(br * 0.88f, 186f, 0.38f) + (urbLuma - 0.5f) * 34f
                                    targetG = lerp(bg * 0.86f, 162f, 0.38f) + (urbLuma - 0.5f) * 30f
                                    targetB = lerp(bb * 0.84f, 138f, 0.36f) + (urbLuma - 0.5f) * 26f
                                }
                                isColdBiome -> {
                                    // Crisp muted slate-stone Nordic/Arctic urban fabric
                                    targetR = lerp(br * 0.74f, 126f, 0.45f) + (urbLuma - 0.5f) * 28f
                                    targetG = lerp(bg * 0.76f, 130f, 0.45f) + (urbLuma - 0.5f) * 28f
                                    targetB = lerp(bb * 0.80f, 134f, 0.45f) + (urbLuma - 0.5f) * 28f
                                }
                                isLushBiome -> {
                                    // Warm terracotta-stone metropolitan fabric nestled in dense green
                                    targetR = lerp(br * 1.18f, 146f, 0.52f) + (urbLuma - 0.5f) * 34f
                                    targetG = lerp(bg * 1.04f, 136f, 0.50f) + (urbLuma - 0.5f) * 30f
                                    targetB = lerp(bb * 1.06f, 122f, 0.48f) + (urbLuma - 0.5f) * 26f
                                }
                                else -> {
                                    // Temperate warm-limestone & slate metropolitan fabric
                                    targetR = lerp(br * 1.04f, 144f, 0.48f) + (urbLuma - 0.5f) * 32f
                                    targetG = lerp(bg * 1.02f, 138f, 0.48f) + (urbLuma - 0.5f) * 30f
                                    targetB = lerp(bb * 1.00f, 128f, 0.46f) + (urbLuma - 0.5f) * 28f
                                }
                            }

                            val blendAlpha = (bestMask * calib.urbanBlendStrength * (if (isCap) 1.0f else 0.80f))
                                .coerceIn(0f, 0.62f)
                            val outR = lerp(br, targetR, blendAlpha).toInt().coerceIn(0, 255)
                            val outG = lerp(bg, targetG, blendAlpha).toInt().coerceIn(0, 255)
                            val outB = lerp(bb, targetB, blendAlpha).toInt().coerceIn(0, 255)
                            rgb = (0xFF shl 24) or (outR shl 16) or (outG shl 8) or outB

                            // Delicate, strictly low-profile urban relief around capitals (never a mountain!)
                            val urbanMicroRelief = (bestMask * (0.35f + urbLuma * 0.65f) * calib.capitalReliefCap)
                                .coerceIn(0f, calib.capitalReliefCap)
                            elev = (elev + urbanMicroRelief).coerceIn(0f, 0.92f)
                        }
                    }
                }

                heightBuf[idx] = elev
                baseRgb[idx] = rgb
            }
        }

        // Fase 3A: codifica a altura em 16 bits para o shader de relevo (antes de qualquer sombreamento)
        var heightOut: Bitmap? = null
        if (shadeInShader) {
            heightOut = encodeHeight16(heightBuf, w, h)
        }

        // Pass 2: Refined, low-profile NW -> SE hillshade calibrated by quality tier & LOD (in-place into baseRgb)
        val outPixels = baseRgb
        val slopeScale = calib.slopeScale
        for (y in 0 until (if (shadeInShader) 0 else h)) {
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

                val c = outPixels[idx]
                val xL = max(0, x - 1)
                val xR = min(w - 1, x + 1)
                val hC = heightBuf[idx]
                val hL = heightBuf[rowOff + xL]
                val hR = heightBuf[rowOff + xR]
                val hU = heightBuf[yUp + x]
                val hD = heightBuf[yDn + x]

                val dzdx = (hR - hL) * slopeScale
                val dzdy = (hD - hU) * slopeScale

                val nx = -dzdx
                val ny = -dzdy
                val nz = 1.0f
                val invLen = 1f / sqrt(nx * nx + ny * ny + nz * nz)
                // Higher, gentler sun altitude (~50 deg NW) produces natural, soft cartographic relief
                val ndl = ((nx * -0.52f + ny * -0.52f + nz * 0.68f) * invLen).coerceIn(0f, 1f)

                // Soft valley definition without harsh black canyons
                val laplacian = (hC - (hL + hR + hU + hD) * 0.25f).coerceIn(-0.045f, 0.045f)
                val crevice = (laplacian * calib.creviceGain).coerceIn(-0.055f, 0.055f)

                val wx = region.left + (x + 0.5f) * invSx
                val detLuma = sampleDetailSeamless(wx, wy, detPx, detW, detH, highDetailPass) - 0.5f
                val microLuma = if (calib.microWeight > 0f) {
                    sampleMicroSeamless(wx, wy, micPx, micW, micH, isRegionalClosePass) - 0.5f
                } else {
                    0f
                }

                val shadeDelta = (ndl - 0.68f) * calib.shadeGain +
                    crevice +
                    detLuma * calib.detailWeight +
                    microLuma * calib.microWeight
                val shadeMul = (1.0f + shadeDelta).coerceIn(calib.minShade, calib.maxShade)

                var r = ((c shr 16) and 0xFF) * shadeMul
                var g = ((c shr 8) and 0xFF) * shadeMul
                var b = (c and 0xFF) * shadeMul

                // Whisper-subtle atmospheric sky tint on shaded slopes & warm daylight on sunlit slopes
                if (shadeDelta < -0.04f) {
                    val cool = (-shadeDelta * 10f).coerceAtMost(7f)
                    b += cool
                    g += cool * 0.40f
                } else if (shadeDelta > 0.06f) {
                    val warm = (shadeDelta * 8f).coerceAtMost(6f)
                    r += warm
                    g += warm * 0.70f
                }

                outPixels[idx] = (alpha shl 24) or
                    (r.toInt().coerceIn(0, 255) shl 16) or
                    (g.toInt().coerceIn(0, 255) shl 8) or
                    b.toInt().coerceIn(0, 255)
            }
        }

        val out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        out.setPixels(outPixels, 0, w, 0, 0, w, h)

        // Pass 3: Whisper-subtle per-country political tint + crisp pre-baked borders & coastline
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
            if (country.id == "ATA" || country.id == "GRL") continue
            val shift = GeoMath.shade(country.id)
            if (shift != 0) {
                val a = (abs(shift) * 2).coerceIn(3, 11)
                tintPaint.color = if (shift > 0) {
                    (a shl 24) or 0x00F6F2E4
                } else {
                    (a shl 24) or 0x000A1614
                }
                outCanvas.drawPath(country.fillPath, tintPaint)
            }
        }

        // Fase 2: fronteiras e contorno da costa NÃO são mais gravados no bitmap.
        // São desenhados em vetor pelo WorldMapCanvas, com espessura fixa em pixels de tela.

        // Grounded coastal contact shadow drawn strictly BEHIND land alpha (blends over animated ocean)
        outCanvas.save()
        outCanvas.translate(1.05f / sx, 1.20f / sy)
        val coastShadowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeJoin = Paint.Join.ROUND
            strokeCap = Paint.Cap.ROUND
            strokeWidth = (1.85f / sx).coerceIn(1.9f, 9.5f)
            color = 0x3E04101B
            xfermode = PorterDuffXfermode(PorterDuff.Mode.DST_OVER)
        }
        outCanvas.drawPath(doc.allLandPath, coastShadowPaint)
        outCanvas.restore()

        out.setHasMipMap(true)
        return TerrainBakeOutput(out, heightOut)
    }

    private fun sampleDetailSeamless(
        wx: Float,
        wy: Float,
        detPx: IntArray,
        detW: Int,
        detH: Int,
        highDetailPass: Boolean
    ): Float {
        val u1 = wx * 0.72f
        val v1 = wy * 0.72f
        val s1 = sampleMirrorBilinearGreen(detPx, detW, detH, u1, v1)
        if (!highDetailPass) return s1

        val u2 = wx * 2.15f + 137f
        val v2 = wy * 2.15f + 71f
        val s2 = sampleMirrorBilinearGreen(detPx, detW, detH, u2, v2)
        return s1 * 0.56f + s2 * 0.44f
    }

    private fun sampleMicroSeamless(
        wx: Float,
        wy: Float,
        micPx: IntArray,
        micW: Int,
        micH: Int,
        isRegionalClosePass: Boolean
    ): Float {
        val s1 = sampleMirrorBilinearGreen(micPx, micW, micH, wx * 1.45f + 43f, wy * 1.45f + 89f)
        if (!isRegionalClosePass) return s1
        val s2 = sampleMirrorBilinearGreen(micPx, micW, micH, wx * 3.60f + 193f, wy * 3.60f - 61f)
        return s1 * 0.55f + s2 * 0.45f
    }

    private fun sampleUrbanFabricSeamless(
        wx: Float,
        wy: Float,
        urbPx: IntArray,
        urbW: Int,
        urbH: Int,
        highDetailPass: Boolean
    ): Int {
        val c1 = sampleMirrorBilinearRgb(urbPx, urbW, urbH, wx * 3.10f + 51f, wy * 3.10f + 117f)
        if (!highDetailPass) return c1
        val c2 = sampleMirrorBilinearRgb(urbPx, urbW, urbH, wx * 6.20f - 83f, wy * 6.20f + 29f)
        val r = (((c1 shr 16) and 0xFF) * 62 + ((c2 shr 16) and 0xFF) * 38) / 100
        val g = (((c1 shr 8) and 0xFF) * 62 + ((c2 shr 8) and 0xFF) * 38) / 100
        val b = ((c1 and 0xFF) * 62 + (c2 and 0xFF) * 38) / 100
        return (0xFF shl 24) or (r shl 16) or (g shl 8) or b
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

    private fun sampleMirrorBilinearRgb(px: IntArray, w: Int, h: Int, u: Float, v: Float): Int {
        val x0 = floor(u).toInt()
        val y0 = floor(v).toInt()
        val fx = u - x0
        val fy = v - y0
        val mx0 = mirrorIndex(x0, w)
        val mx1 = mirrorIndex(x0 + 1, w)
        val my0 = mirrorIndex(y0, h)
        val my1 = mirrorIndex(y0 + 1, h)

        val c00 = px[my0 * w + mx0]
        val c10 = px[my0 * w + mx1]
        val c01 = px[my1 * w + mx0]
        val c11 = px[my1 * w + mx1]

        val r = lerp(
            lerp(((c00 shr 16) and 0xFF).toFloat(), ((c10 shr 16) and 0xFF).toFloat(), fx),
            lerp(((c01 shr 16) and 0xFF).toFloat(), ((c11 shr 16) and 0xFF).toFloat(), fx),
            fy
        ).toInt().coerceIn(0, 255)
        val g = lerp(
            lerp(((c00 shr 8) and 0xFF).toFloat(), ((c10 shr 8) and 0xFF).toFloat(), fx),
            lerp(((c01 shr 8) and 0xFF).toFloat(), ((c11 shr 8) and 0xFF).toFloat(), fx),
            fy
        ).toInt().coerceIn(0, 255)
        val b = lerp(
            lerp((c00 and 0xFF).toFloat(), (c10 and 0xFF).toFloat(), fx),
            lerp((c01 and 0xFF).toFloat(), (c11 and 0xFF).toFloat(), fx),
            fy
        ).toInt().coerceIn(0, 255)
        return (0xFF shl 24) or (r shl 16) or (g shl 8) or b
    }

    private fun sampleIceSeamlessRgb(
        wx: Float,
        wy: Float,
        icePx: IntArray,
        iceW: Int,
        iceH: Int,
        highDetailPass: Boolean
    ): Int {
        val c1 = sampleMirrorBilinearRgb(icePx, iceW, iceH, wx * 0.44f + 128f, wy * 0.44f + 96f)
        if (!highDetailPass) return c1
        val c2 = sampleMirrorBilinearRgb(icePx, iceW, iceH, wx * 1.18f + 211f, wy * 1.18f + 53f)
        val r = (((c1 shr 16) and 0xFF) * 65 + ((c2 shr 16) and 0xFF) * 35) / 100
        val g = (((c1 shr 8) and 0xFF) * 65 + ((c2 shr 8) and 0xFF) * 35) / 100
        val b = ((c1 and 0xFF) * 65 + (c2 and 0xFF) * 35) / 100
        return (0xFF shl 24) or (r shl 16) or (g shl 8) or b
    }

    /**
     * Isotropic world-space Antarctica texturing (exact 1:1 X/Y ratio, ZERO horizontal stretching).
     */
    private fun computeAntarcticaColor(
        lon: Float,
        lat: Float,
        wx: Float,
        wy: Float,
        ix: Float,
        iy: Float,
        elev: Float,
        detVal: Float,
        icePx: IntArray,
        iceW: Int,
        iceH: Int,
        highDetailPass: Boolean
    ): Int {
        val ic = sampleIceSeamlessRgb(wx, wy, icePx, iceW, iceH, highDetailPass)
        val ir = ((ic shr 16) and 0xFF).toFloat()
        val ig = ((ic shr 8) and 0xFF).toFloat()
        val ib = (ic and 0xFF).toFloat()

        val iceNoise = fbm(ix * 0.19f + 3.4f, iy * 0.19f - 1.7f, 3)

        val isRossShelf = (lon > 160f || lon < -148f) && lat < -77.5f && lat > -85.5f
        val isRonneShelf = lon in -65f..-32f && lat < -74.5f && lat > -82.5f
        val shelfFactor = if (isRossShelf || isRonneShelf) 0.30f else 0f

        var r = lerp(206f, ir * 0.96f, 0.38f) + (iceNoise - 0.5f) * 14f + elev * 10f
        var g = lerp(218f, ig * 0.97f, 0.38f) + (iceNoise - 0.5f) * 13f + elev * 9f
        var b = lerp(228f, ib * 0.99f, 0.38f) + (iceNoise - 0.5f) * 11f + elev * 8f

        if (shelfFactor > 0f) {
            r = lerp(r, 168f, shelfFactor)
            g = lerp(g, 192f, shelfFactor)
            b = lerp(b, 214f, shelfFactor)
        }

        if (elev > 0.58f) {
            val nunatak = smoothstep(0.58f, 0.88f, elev) * (0.45f + detVal * 0.55f)
            r = lerp(r, 108f, nunatak * 0.66f)
            g = lerp(g, 118f, nunatak * 0.66f)
            b = lerp(b, 128f, nunatak * 0.66f)
        }

        return (0xFF shl 24) or
            (r.toInt().coerceIn(112, 240) shl 16) or
            (g.toInt().coerceIn(122, 244) shl 8) or
            b.toInt().coerceIn(134, 248)
    }

    /**
     * Isotropic Google Earth-faithful Greenland: luminous ivory-white central ice dome
     * ringed by crisp dark grey-brown rocky coastal fjords (ZERO horizontal stretching).
     */
    private fun computeGreenlandColor(
        lat: Float,
        wx: Float,
        wy: Float,
        ix: Float,
        iy: Float,
        detVal: Float,
        exactAlpha: IntArray,
        x: Int,
        y: Int,
        w: Int,
        h: Int,
        icePx: IntArray,
        iceW: Int,
        iceH: Int,
        highDetailPass: Boolean
    ): Int {
        val ic = sampleIceSeamlessRgb(wx, wy, icePx, iceW, iceH, highDetailPass)
        val ir = ((ic shr 16) and 0xFF).toFloat()
        val ig = ((ic shr 8) and 0xFF).toFloat()
        val ib = (ic and 0xFF).toFloat()

        // Detect proximity to coast for authentic dark rocky fjord rim around Greenland
        val step = if (w >= 512) 4 else 2
        var coastHits = 0
        val dirs = arrayOf(-step to 0, step to 0, 0 to -step, 0 to step, -step to -step, step to step)
        for ((dx, dy) in dirs) {
            val sx = (x + dx).coerceIn(0, w - 1)
            val sy = (y + dy).coerceIn(0, h - 1)
            if (exactAlpha[sy * w + sx] < 120) coastHits++
        }
        val fjordNoise = fbm(ix * 0.36f + 2.1f, iy * 0.36f - 1.3f, 3)
        val coastalRock = ((coastHits / 3.2f) * (0.62f + fjordNoise * 0.64f) + smoothstep(63.2f, 59.8f, lat) * 0.48f)
            .coerceIn(0f, 1f)

        var r = lerp(228f, ir, 0.26f) + (detVal - 0.5f) * 9f
        var g = lerp(233f, ig, 0.26f) + (detVal - 0.5f) * 9f
        var b = lerp(236f, ib, 0.26f) + (detVal - 0.5f) * 8f

        if (coastalRock > 0.08f) {
            val rockK = smoothstep(0.08f, 0.72f, coastalRock)
            r = lerp(r, 94f + (detVal - 0.5f) * 24f, rockK)
            g = lerp(g, 98f + (detVal - 0.5f) * 22f, rockK)
            b = lerp(b, 92f + (detVal - 0.5f) * 18f, rockK)
        }

        return (0xFF shl 24) or
            (r.toInt().coerceIn(74, 244) shl 16) or
            (g.toInt().coerceIn(78, 246) shl 8) or
            b.toInt().coerceIn(78, 248)
    }

    /**
     * Isotropic Iceland volcanic basalt & mossy lowlands with crisp interior glacier ice caps
     * (Vatnajökull, Langjökull/Hofsjökull, Mýrdalsjökull).
     */
    private fun computeIcelandColor(
        lon: Float,
        lat: Float,
        wx: Float,
        wy: Float,
        ix: Float,
        iy: Float,
        elev: Float,
        detVal: Float,
        icePx: IntArray,
        iceW: Int,
        iceH: Int,
        highDetailPass: Boolean
    ): Int {
        val n1 = fbm(ix * 0.28f + 4.3f, iy * 0.28f - 2.9f, 3)
        val n2 = fbm(ix * 0.75f - 1.5f, iy * 0.75f + 5.1f, 2)

        // Base volcanic moss-green & dark basalt-slate terrain
        var r = lerp(74f, 106f, n1) + (detVal - 0.5f) * 18f
        var g = lerp(90f, 108f, n1) + (detVal - 0.5f) * 16f
        var b = lerp(72f, 94f, n1) + (detVal - 0.5f) * 14f

        if (elev > 0.34f) {
            val basalt = smoothstep(0.34f, 0.68f, elev)
            r = lerp(r, 112f + (n2 - 0.5f) * 20f, basalt * 0.72f)
            g = lerp(g, 108f + (n2 - 0.5f) * 18f, basalt * 0.72f)
            b = lerp(b, 104f + (n2 - 0.5f) * 18f, basalt * 0.72f)
        }

        val glacier = evaluateGlacierSpots(lon, lat, n1, n2, ICELAND_GLACIER_SPOTS)
        if (glacier > 0.04f) {
            val ic = sampleIceSeamlessRgb(wx, wy, icePx, iceW, iceH, highDetailPass)
            val iceR = lerp(228f, ((ic shr 16) and 0xFF).toFloat(), 0.24f)
            val iceG = lerp(234f, ((ic shr 8) and 0xFF).toFloat(), 0.24f)
            val iceB = lerp(238f, (ic and 0xFF).toFloat(), 0.24f)
            val k = smoothstep(0.08f, 0.62f, glacier)
            r = lerp(r, iceR, k)
            g = lerp(g, iceG, k)
            b = lerp(b, iceB, k)
        }

        return (0xFF shl 24) or
            (r.toInt().coerceIn(58, 244) shl 16) or
            (g.toInt().coerceIn(66, 246) shl 8) or
            b.toInt().coerceIn(62, 248)
    }

    private fun evaluateGlacierSpots(
        lon: Float,
        lat: Float,
        macroNoise: Float,
        microNoise: Float,
        spots: List<GlacierSpot>
    ): Float {
        val warpLon = lon + (macroNoise - 0.5f) * 1.15f + (microNoise - 0.5f) * 0.45f
        val warpLat = lat + (microNoise - 0.5f) * 0.75f + (macroNoise - 0.5f) * 0.35f
        var best = 0f
        for (i in spots.indices) {
            val s = spots[i]
            val dx = wrapDeltaLon(warpLon, s.lon) / s.rx
            val dy = (warpLat - s.lat) / s.ry
            val d2 = dx * dx + dy * dy
            if (d2 < 2.2f) {
                val w = (exp(-d2 * 1.65f) * s.strength).coerceIn(0f, 1f)
                if (w > best) best = w
            }
        }
        return best
    }

    /**
     * Finer, lower-profile visual elevation field for map rendering (Stage 7):
     * keeps mountain ranges geographically faithful while significantly reducing visual height,
     * tightening ridge frequency, and smoothing transitions into calm regional plains.
     */
    private fun computeVisualElevation(
        lon: Float,
        lat: Float,
        ix: Float,
        iy: Float,
        detVal: Float,
        microVal: Float,
        calib: ReliefCalibration,
        highDetailPass: Boolean
    ): Float {
        var mountain = 0f
        for (i in MOUNTAIN_RANGES.indices) {
            val seg = MOUNTAIN_RANGES[i]
            val narrowWidth = seg.widthDeg * 0.84f
            val pad = narrowWidth * 2.15f
            if (lat < min(seg.lat1, seg.lat2) - pad || lat > max(seg.lat1, seg.lat2) + pad) continue
            val segHalfLon = abs(wrapDeltaLon(seg.lon2, seg.lon1)) * 0.5f
            val midLon = seg.lon1 + wrapDeltaLon(seg.lon2, seg.lon1) * 0.5f
            if (abs(wrapDeltaLon(lon, midLon)) > segHalfLon + pad * 1.40f) continue

            val dist = pointToSegmentDistWrapped(lon, lat, seg.lon1, seg.lat1, seg.lon2, seg.lat2)
            if (dist < pad) {
                val falloff = exp(-(dist * dist) / (narrowWidth * narrowWidth))
                val h = falloff * seg.peakHeight
                if (h > mountain) mountain = h
            }
        }

        var plateau = 0f
        for (i in PLATEAU_REGIONS.indices) {
            val p = PLATEAU_REGIONS[i]
            val dx = wrapDeltaLon(lon, p.lon) / p.rx
            val dy = (lat - p.lat) / p.ry
            val d2 = dx * dx + dy * dy
            if (d2 < 2.5f) {
                val w = exp(-(d2 * d2) * 0.90f) * p.lift * 0.72f
                if (w > plateau) plateau = w
            }
        }

        // Keep lowlands genuinely calm with organic regional variation (no uniform bumps)
        var lowlandSuppress = 1f
        val wspDx = wrapDeltaLon(lon, 74f) / 12.5f
        val wspDy = (lat - 61.5f) / 6.5f
        val wspD2 = wspDx * wspDx + wspDy * wspDy
        if (wspD2 < 1.8f) {
            lowlandSuppress = 1f - 0.62f * exp(-wspD2 * 1.4f)
        }

        // Finer-scale isotropic ridged multifractal so ridges look crisp & delicate instead of giant blobs
        val r1 = 1f - abs(fbm(ix * 0.30f + 5.2f, iy * 0.30f + 1.9f, 3) * 2f - 1f)
        val r2 = 1f - abs(fbm(ix * 0.72f - 2.1f, iy * 0.72f + 7.4f, if (highDetailPass) 3 else 2) * 2f - 1f)
        val r3 = if (highDetailPass) {
            1f - abs(vnoise(ix * 1.65f + 13.7f, iy * 1.65f - 5.3f) * 2f - 1f)
        } else {
            r2
        }
        val ridge = r1 * 0.48f + r2 * 0.34f + r3 * 0.18f
        val fineRidge = ridge * ridge

        val regionalVar = 0.65f + 0.50f * fbm(ix * 0.055f - 3.7f, iy * 0.055f + 6.1f, 2)
        val gentleHills = fbm(ix * 0.14f + 11f, iy * 0.14f - 4f, 3) * 0.072f * lowlandSuppress * regionalVar
        val plateauCarve = plateau * (0.70f + 0.24f * r1)
        val sculptedMountain = mountain * (0.34f + 0.58f * fineRidge) * calib.visualHeightScale
        val microBlend = (microVal - 0.5f) * (if (highDetailPass) 0.045f else 0.020f)
        val detailAmp = if (highDetailPass) {
            0.045f + (mountain + plateau * 0.5f) * 0.085f
        } else {
            0.032f + (mountain + plateau * 0.4f) * 0.065f
        }

        return (gentleHills +
            max(plateauCarve, sculptedMountain) +
            min(plateauCarve, sculptedMountain) * 0.22f +
            (detVal - 0.5f) * detailAmp +
            microBlend)
            .coerceIn(0f, 0.88f)
    }

    /**
     * Multi-scale physical elevation field preserved for Stage 2.5 Relief Atlas altitude estimates.
     */
    private fun computeElevation(
        lon: Float,
        lat: Float,
        ix: Float,
        iy: Float,
        detVal: Float,
        highDetailPass: Boolean
    ): Float {
        var mountain = 0f
        for (i in MOUNTAIN_RANGES.indices) {
            val seg = MOUNTAIN_RANGES[i]
            val pad = seg.widthDeg * 2.25f
            if (lat < min(seg.lat1, seg.lat2) - pad || lat > max(seg.lat1, seg.lat2) + pad) continue
            val segHalfLon = abs(wrapDeltaLon(seg.lon2, seg.lon1)) * 0.5f
            val midLon = seg.lon1 + wrapDeltaLon(seg.lon2, seg.lon1) * 0.5f
            if (abs(wrapDeltaLon(lon, midLon)) > segHalfLon + pad * 1.45f) continue

            val dist = pointToSegmentDistWrapped(lon, lat, seg.lon1, seg.lat1, seg.lon2, seg.lat2)
            if (dist < pad) {
                val falloff = exp(-(dist * dist) / (seg.widthDeg * seg.widthDeg))
                val h = falloff * seg.peakHeight
                if (h > mountain) mountain = h
            }
        }

        var plateau = 0f
        for (i in PLATEAU_REGIONS.indices) {
            val p = PLATEAU_REGIONS[i]
            val dx = wrapDeltaLon(lon, p.lon) / p.rx
            val dy = (lat - p.lat) / p.ry
            val d2 = dx * dx + dy * dy
            if (d2 < 2.6f) {
                // Flat-topped steep-edged plateau curve (super-Gaussian)
                val w = exp(-(d2 * d2) * 0.95f) * p.lift
                if (w > plateau) plateau = w
            }
        }

        // Keep West Siberian Plain genuinely low and flat for crisp contrast with Urals & Central Siberia
        var lowlandSuppress = 1f
        val wspDx = wrapDeltaLon(lon, 74f) / 12.5f
        val wspDy = (lat - 61.5f) / 6.5f
        val wspD2 = wspDx * wspDx + wspDy * wspDy
        if (wspD2 < 1.8f) {
            lowlandSuppress = 1f - 0.55f * exp(-wspD2 * 1.4f)
        }

        // Isotropic world-space ridged multifractal: exact 1:1 X/Y aspect ratio from Equator to Poles!
        val r1 = 1f - abs(fbm(ix * 0.17f + 5.2f, iy * 0.17f + 1.9f, 3) * 2f - 1f)
        val r2 = 1f - abs(fbm(ix * 0.44f - 2.1f, iy * 0.44f + 7.4f, if (highDetailPass) 3 else 2) * 2f - 1f)
        val r3 = if (highDetailPass) {
            1f - abs(vnoise(ix * 1.12f + 13.7f, iy * 1.12f - 5.3f) * 2f - 1f)
        } else {
            r2
        }
        val ridge = r1 * 0.52f + r2 * 0.34f + r3 * 0.14f
        val sharpRidge = ridge * ridge

        val gentleHills = fbm(ix * 0.095f + 11f, iy * 0.095f - 4f, 3) * 0.16f * lowlandSuppress
        val plateauCarve = plateau * (0.76f + 0.36f * r1)
        val sculptedMountain = mountain * (0.44f + 0.84f * sharpRidge)
        val detailAmp = if (highDetailPass) 0.14f + (mountain + plateau * 0.6f) * 0.24f else 0.10f + (mountain + plateau * 0.5f) * 0.19f

        return (gentleHills + max(plateauCarve, sculptedMountain) + min(plateauCarve, sculptedMountain) * 0.28f + (detVal - 0.5f) * detailAmp)
            .coerceIn(0f, 1.32f)
    }

    /**
     * Read-only elevation estimator in meters derived from ORBE's unified macro relief model.
     */
    fun sampleModelElevationMeters(lon: Float, lat: Float): Int {
        val deadSeaDist = ((lon - 35.5f) * (lon - 35.5f) / 0.35f) + ((lat - 31.4f) * (lat - 31.4f) / 0.65f)
        if (deadSeaDist < 1.0f) return (-420f * (1f - deadSeaDist)).toInt()

        val caspianDist = ((lon - 49.5f) * (lon - 49.5f) / 22f) + ((lat - 46.8f) * (lat - 46.8f) / 7.5f)
        if (caspianDist < 1.0f) return (-28f * (1f - caspianDist)).toInt()

        val qattaraDist = ((lon - 27.3f) * (lon - 27.3f) / 4.2f) + ((lat - 29.5f) * (lat - 29.5f) / 1.5f)
        if (qattaraDist < 1.0f) return (-133f * (1f - qattaraDist)).toInt()

        val afarDist = ((lon - 40.3f) * (lon - 40.3f) / 1.8f) + ((lat - 14.0f) * (lat - 14.0f) / 1.6f)
        if (afarDist < 1.0f) return (-125f * (1f - afarDist)).toInt()

        val (wx, wy) = GeoMath.project(lon.toDouble(), lat.toDouble())
        val ix = (wx - GeoMath.DEFAULT_DX) * INV_WORLD_DEG
        val iy = (GeoMath.DEFAULT_DY - wy) * INV_WORLD_DEG
        val norm = computeElevation(lon, lat, ix, iy, detVal = 0.5f, highDetailPass = false)
        val meters = when {
            norm < 0.16f -> (norm / 0.16f) * 210f
            norm < 0.36f -> 210f + ((norm - 0.16f) / 0.20f) * 620f
            norm < 0.65f -> 830f + ((norm - 0.36f) / 0.29f) * 1650f
            else -> 2480f + ((norm - 0.65f) / 0.67f) * 4420f
        }
        val polarDomeBoost = when {
            lat < -68f -> smoothstep(-68f, -82f, lat) * 2250f
            lon in -58f..-22f && lat in 63f..80f -> smoothstep(63f, 73f, lat) * 1750f
            else -> 0f
        }
        return (meters + polarDomeBoost).toInt().coerceIn(-430, 8848)
    }

    /**
     * Google Earth summer natural satellite biome palette (100% isotropic):
     * muted realistic forest greens, region-specific deserts, earthy summer Arctic tundra,
     * alpine rock, and selective snow ONLY on compact Canadian Arctic glacier spots
     * (Antarctica, Greenland, and Iceland are handled by their dedicated snow/ice functions;
     * Russia and the rest of the world follow pure snow-free satellite relief).
     */
    private fun computeSatelliteBiomeColor(
        lon: Float,
        lat: Float,
        wx: Float,
        wy: Float,
        ix: Float,
        iy: Float,
        elev: Float,
        detVal: Float,
        icePx: IntArray,
        iceW: Int,
        iceH: Int,
        highDetailPass: Boolean
    ): Int {
        val absLat = abs(lat)
        val macroNoise = fbm(ix * 0.058f + 3.1f, iy * 0.058f + 8.4f, 3)
        val microNoise = fbm(ix * 0.26f - 6.2f, iy * 0.26f + 2.3f, if (highDetailPass) 3 else 2)

        // Summer natural satellite latitude vegetation gradient (earthy Arctic tundra above 67° — never snowy washout)
        var r: Float
        var g: Float
        var b: Float
        when {
            absLat < 16f -> {
                val t = absLat / 16f
                r = lerp(46f, 68f, t)
                g = lerp(80f, 94f, t)
                b = lerp(52f, 58f, t)
            }
            absLat < 38f -> {
                val t = (absLat - 16f) / 22f
                r = lerp(68f, 84f, t)
                g = lerp(94f, 102f, t)
                b = lerp(58f, 66f, t)
            }
            absLat < 56f -> {
                val t = (absLat - 38f) / 18f
                r = lerp(84f, 62f, t)
                g = lerp(102f, 86f, t)
                b = lerp(66f, 66f, t)
            }
            absLat < 67f -> {
                val t = (absLat - 56f) / 11f
                r = lerp(62f, 94f, t)
                g = lerp(86f, 96f, t)
                b = lerp(66f, 74f, t)
            }
            else -> {
                val t = ((absLat - 67f) / 14f).coerceIn(0f, 1f)
                // Summer Arctic tundra & lichen-slate rock (no white snow washout on Russia or mainland Canada)
                r = lerp(94f, 112f, t)
                g = lerp(96f, 106f, t)
                b = lerp(74f, 90f, t)
            }
        }

        // Organic isotropic blending of regional Google Earth surface pigment zones (antimeridian-safe)
        val warpLon = lon + (macroNoise - 0.5f) * 3.4f
        val warpLat = lat + (microNoise - 0.5f) * 2.2f
        for (i in SURFACE_ZONES.indices) {
            val z = SURFACE_ZONES[i]
            val dx = wrapDeltaLon(warpLon, z.lon) / z.rx
            val dy = (warpLat - z.lat) / z.ry
            val d2 = dx * dx + dy * dy
            if (d2 < 3.4f) {
                val w = (exp(-d2 * 1.18f) * z.strength * (0.82f + 0.34f * macroNoise)).coerceIn(0f, 0.96f)
                if (w > 0.02f) {
                    r = lerp(r, z.r, w)
                    g = lerp(g, z.g, w)
                    b = lerp(b, z.b, w)
                }
            }
        }

        // Natural isotropic satellite mottling (river basins, agricultural patchwork, dune streaks, soil variation)
        val varShift = (macroNoise - 0.5f) * 20f + (microNoise - 0.5f) * 13f + (detVal - 0.5f) * 15f
        r += varShift * 0.92f
        g += varShift * 0.95f
        b += varShift * 0.72f

        // Mountain rock exposure (warm taupe-slate alpine rock — snow-free across Russia & rest of world)
        if (elev > 0.42f) {
            val rock = smoothstep(0.42f, 0.82f, elev)
            val rockR = 138f + (microNoise - 0.5f) * 24f
            val rockG = 128f + (microNoise - 0.5f) * 22f
            val rockB = 118f + (microNoise - 0.5f) * 20f
            r = lerp(r, rockR, rock * 0.80f)
            g = lerp(g, rockG, rock * 0.80f)
            b = lerp(b, rockB, rock * 0.80f)
        }

        // Selective minimal snow spots ONLY in specific Canadian Arctic & Kluane glacier zones
        if (lat > 59.0f && lon in -141.0f..-61.0f) {
            val canGlacier = evaluateGlacierSpots(lon, lat, macroNoise, microNoise, CANADA_GLACIER_SPOTS)
            if (canGlacier > 0.14f) {
                val ic = sampleIceSeamlessRgb(wx, wy, icePx, iceW, iceH, highDetailPass)
                val iceR = lerp(226f, ((ic shr 16) and 0xFF).toFloat(), 0.24f)
                val iceG = lerp(232f, ((ic shr 8) and 0xFF).toFloat(), 0.24f)
                val iceB = lerp(236f, (ic and 0xFF).toFloat(), 0.24f)
                val snowBlend = smoothstep(0.16f, 0.64f, canGlacier) * (0.78f + 0.22f * smoothstep(0.18f, 0.62f, elev))
                r = lerp(r, iceR, snowBlend.coerceIn(0f, 0.94f))
                g = lerp(g, iceG, snowBlend.coerceIn(0f, 0.94f))
                b = lerp(b, iceB, snowBlend.coerceIn(0f, 0.94f))
            }
        }

        return (0xFF shl 24) or
            (r.toInt().coerceIn(0, 255) shl 16) or
            (g.toInt().coerceIn(0, 255) shl 8) or
            b.toInt().coerceIn(0, 255)
    }

    /**
     * Exact Davis Strait / Baffin Bay / Nares Strait boundary separating Greenland from
     * Canada's Baffin, Devon, and Ellesmere islands so Greenland ice never spills onto Canada.
     */
    private fun isGreenlandGeo(lon: Float, lat: Float): Boolean {
        if (lat <= 59.4f || lon > -11.5f || lon < -73.8f) return false
        val westBoundary = when {
            lat <= 66.0f -> -56.0f
            lat <= 77.5f -> lerp(-56.0f, -73.2f, (lat - 66.0f) / 11.5f)
            else -> lerp(-73.2f, -60.0f, ((lat - 77.5f) / 4.8f).coerceIn(0f, 1f))
        }
        return lon >= westBoundary
    }

    private fun wrapDeltaLon(a: Float, b: Float): Float {
        var d = a - b
        if (d > 180f) d -= 360f
        else if (d < -180f) d += 360f
        return d
    }

    /**
     * Exact Natural Earth 1 horizontal-to-vertical degree aspect ratio at latitude [lat]
     * so mountain widths remain visually circular/isotropic across all latitudes.
     */
    private fun ne1LonScale(lat: Float): Float {
        val phi = (abs(lat).coerceIn(0f, 89f)) * DEG_TO_RAD
        val t = (phi / (PI.toFloat() * 0.5f)).coerceIn(0f, 1f)
        return lerp(0.86f, 0.75f, t * t)
    }

    /**
     * Antimeridian-safe, projection-scaled distance from (lon, lat) to segment (lon1, lat1)-(lon2, lat2).
     */
    private fun pointToSegmentDistWrapped(
        lon: Float,
        lat: Float,
        lon1: Float,
        lat1: Float,
        lon2: Float,
        lat2: Float
    ): Float {
        val midLat = (lat1 + lat2) * 0.5f
        val lonScale = ne1LonScale(midLat)
        val px = wrapDeltaLon(lon, lon1) * lonScale
        val py = lat - lat1
        val dx = wrapDeltaLon(lon2, lon1) * lonScale
        val dy = lat2 - lat1
        val lenSq = dx * dx + dy * dy
        if (lenSq < 1e-6f) return sqrt(px * px + py * py)
        val t = ((px * dx + py * dy) / lenSq).coerceIn(0f, 1f)
        val cx = t * dx
        val cy = t * dy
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
