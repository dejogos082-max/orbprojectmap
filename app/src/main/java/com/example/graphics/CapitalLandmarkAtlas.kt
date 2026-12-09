package com.example.graphics

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.ColorFilter
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Shader
import android.util.Log
import com.example.R
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.util.EnumMap
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

/**
 * All 71 active pre-generated 3D isometric miniature landmark textures packed across 8 offline 3x3 atlases:
 * - 63 dedicated iconic world capital monuments (Palácio da Alvorada strictly exclusive to Brasília / BRA,
 *   White House for USA, Casa Rosada for ARG, La Moneda for CHL, Capitolio Nacional for COL, etc.)
 * - 8 authentic non-Alvorada regional architectural styles (the former Niemeyer-like cell (3,0,0) is
 *   permanently retired so no capital outside Brazil ever resembles Palácio da Alvorada).
 * Zero procedural building geometry is used anywhere.
 */
enum class CapitalLandmarkId(
    val atlasIndex: Int,
    val row: Int,
    val col: Int,
    val displayNamePt: String
) {
    // Atlas 0: Americas & Western Europe (9)
    PALACIO_ALVORADA(0, 0, 0, "Palácio da Alvorada"),
    WHITE_HOUSE(0, 0, 1, "Casa Branca"),
    CASA_ROSADA(0, 0, 2, "Casa Rosada"),
    BELLAS_ARTES(0, 1, 0, "Palacio de Bellas Artes"),
    PARLIAMENT_HILL(0, 1, 1, "Parliament Hill"),
    EIFFEL_TOWER(0, 1, 2, "Torre Eiffel"),
    BIG_BEN(0, 2, 0, "Big Ben & Westminster"),
    REICHSTAG(0, 2, 1, "Reichstag"),
    COLOSSEUM(0, 2, 2, "Coliseu"),

    // Atlas 1: Eastern Europe & Asia (9)
    KREMLIN(1, 0, 0, "Kremlin & São Basílio"),
    ROYAL_PALACE_MADRID(1, 0, 1, "Palácio Real de Madri"),
    BELEM_TOWER(1, 0, 2, "Torre de Belém"),
    PARTHENON(1, 1, 0, "Partenon"),
    TOKYO_IMPERIAL(1, 1, 1, "Palácio Imperial de Tóquio"),
    FORBIDDEN_CITY(1, 1, 2, "Cidade Proibida"),
    RASHTRAPATI_BHAVAN(1, 2, 0, "Rashtrapati Bhavan"),
    GYEONGBOKGUNG(1, 2, 1, "Palácio Gyeongbokgung"),
    GRAND_PALACE_BANGKOK(1, 2, 2, "Grande Palácio de Bangcoc"),

    // Atlas 2: Middle East, Africa, Oceania & Americas (9)
    PYRAMIDS_GIZA(2, 0, 0, "Pirâmides de Gizé"),
    BLUE_MOSQUE(2, 0, 1, "Mesquita Azul"),
    KINGDOM_CENTRE(2, 0, 2, "Kingdom Centre"),
    SHEIKH_ZAYED(2, 1, 0, "Grande Mesquita Sheikh Zayed"),
    SYDNEY_OPERA(2, 1, 1, "Ópera de Sydney"),
    UNION_BUILDINGS(2, 1, 2, "Union Buildings"),
    LIMA_PALACE(2, 2, 0, "Palácio de Governo de Lima"),
    MONAS_JAKARTA(2, 2, 1, "Monas & Palácio Merdeka"),
    PETRONAS_TOWERS(2, 2, 2, "Torres Petronas"),

    // Atlas 3: 8 Regional Architectural Styles (cell (3,0,0) retired to guarantee Alvorada uniqueness)
    REGIONAL_LATIN_COLONIAL(3, 0, 1, "Palácio Colonial Latino-Americano"),
    REGIONAL_WESTERN_EUROPE(3, 0, 2, "Capitólio Clássico Europeu"),
    REGIONAL_NORDIC(3, 1, 0, "Parlamento Nórdico"),
    REGIONAL_EASTERN_EUROPE(3, 1, 1, "Palácio do Leste Europeu"),
    REGIONAL_ISLAMIC_MENA(3, 1, 2, "Palácio Islâmico"),
    REGIONAL_SUB_SAHARAN_AFRICA(3, 2, 0, "Capitólio Africano"),
    REGIONAL_ASIAN_PAVILION(3, 2, 1, "Pavilhão Asiático"),
    REGIONAL_OCEANIC_HALL(3, 2, 2, "Pavilhão da Oceania"),

    // Atlas 4: South & Central America Iconic Capitals (9)
    LA_MONEDA(4, 0, 0, "Palacio de La Moneda"),
    CAPITOLIO_BOGOTA(4, 0, 1, "Capitolio Nacional de Bogotá"),
    PALACIO_LEGISLATIVO_URY(4, 0, 2, "Palacio Legislativo de Montevidéu"),
    PALACIO_FEDERAL_VEN(4, 1, 0, "Palacio Federal Legislativo"),
    CARONDELET_ECU(4, 1, 1, "Palacio de Carondelet"),
    PALACIO_QUEMADO_BOL(4, 1, 2, "Palacio Quemado"),
    PALACIO_LOPEZ_PRY(4, 2, 0, "Palacio de los López"),
    EL_CAPITOLIO_CUB(4, 2, 1, "El Capitolio de Havana"),
    PALACIO_GARZAS_PAN(4, 2, 2, "Palacio de las Garzas"),

    // Atlas 5: Europe Iconic Capitals (9)
    SCHONBRUNN_AUT(5, 0, 0, "Palácio de Schönbrunn"),
    BUNDESHAUS_CHE(5, 0, 1, "Bundeshaus de Berna"),
    ROYAL_PALACE_NLD(5, 0, 2, "Palácio Real de Amsterdã"),
    GRAND_PLACE_BEL(5, 1, 0, "Grand-Place de Bruxelas"),
    ROYAL_CASTLE_POL(5, 1, 1, "Castelo Real de Varsóvia"),
    ST_VITUS_CZE(5, 1, 2, "Catedral de São Vito"),
    HUNGARIAN_PARLIAMENT(5, 2, 0, "Parlamento Húngaro"),
    STOCKHOLM_CITY_HALL(5, 2, 1, "Prefeitura de Estocolmo"),
    SAINT_SOPHIA_UKR(5, 2, 2, "Catedral de Santa Sofia"),

    // Atlas 6: Asia, Middle East, Oceania & Nordic Iconic Capitals (9)
    KHUE_VAN_CAC_VNM(6, 0, 0, "Templo da Literatura de Hanói"),
    MALACANANG_PHL(6, 0, 1, "Palácio de Malacañang"),
    MARINA_BAY_SGP(6, 0, 2, "Marina Bay Sands"),
    FAISAL_MOSQUE_PAK(6, 1, 0, "Mesquita Faisal"),
    AZADI_TOWER_IRN(6, 1, 1, "Torre Azadi"),
    DOME_OF_THE_ROCK_ISR(6, 1, 2, "Cúpula da Rocha"),
    BAITEREK_KAZ(6, 2, 0, "Torre Baiterek"),
    BEEHIVE_NZL(6, 2, 1, "Parlamento Beehive"),
    OSLO_OPERA_NOR(6, 2, 2, "Ópera de Oslo"),

    // Atlas 7: Africa & Nordic Iconic Capitals (9)
    HASSAN_TOWER_MAR(7, 0, 0, "Torre Hassan"),
    ABUJA_MOSQUE_NGA(7, 0, 1, "Mesquita Nacional de Abuja"),
    KICC_TOWER_KEN(7, 0, 2, "Torre KICC de Nairóbi"),
    ST_GEORGE_ETH(7, 1, 0, "Catedral de São Jorge"),
    MAQAM_ECHAHID_DZA(7, 1, 1, "Memorial Maqam Echahid"),
    BLACK_STAR_ARCH_GHA(7, 1, 2, "Arco da Independência"),
    PRESIDENTIAL_PALACE_SEN(7, 2, 0, "Palácio Presidencial de Dacar"),
    CHRISTIANSBORG_DNK(7, 2, 1, "Palácio de Christiansborg"),
    HELSINKI_CATHEDRAL_FIN(7, 2, 2, "Catedral de Helsinque")
}

/**
 * Decodes, slices, chroma-keys (via border-connected flood-fill protecting interior white marble),
 * strips any isolated studio caption text via connected-component filtering, and caches all 71
 * pre-generated 3D architectural miniature sprites in RAM for O(1) world-anchored rendering
 * on WorldMapCanvas — 100% offline with zero network calls and zero procedural building geometry.
 */
class CapitalLandmarkRepository(
    private val context: Context
) {

    companion object {
        private const val TAG = "CapitalLandmarkRepo"
        const val SPRITE_SIZE_PX = 160
        private const val GRID_DIM = 3

        private val ATLAS_DRAWABLE_IDS = intArrayOf(
            R.drawable.img_landmarks_atlas_1_hd_1796779246375,
            R.drawable.img_landmarks_atlas_2_hd_1796779251558,
            R.drawable.img_landmarks_atlas_3_hd_1796779251822,
            R.drawable.img_landmarks_atlas_4_hd_1796779250606,
            R.drawable.img_landmarks_atlas_5_hd_1796780157409,
            R.drawable.img_landmarks_atlas_6_hd_1796780161488,
            R.drawable.img_landmarks_atlas_7_hd_1796780164159,
            R.drawable.img_landmarks_atlas_8_hd_1796780163933
        )

        /**
         * 63 iconic sovereign capitals mapped exclusively to their own authentic pre-generated 3D
         * architectural landmark. PALACIO_ALVORADA appears strictly and ONLY for "BRA" (Brasília).
         */
        private val ICONIC_COUNTRY_MAP: Map<String, CapitalLandmarkId> = mapOf(
            // Atlas 0
            "BRA" to CapitalLandmarkId.PALACIO_ALVORADA,
            "USA" to CapitalLandmarkId.WHITE_HOUSE,
            "ARG" to CapitalLandmarkId.CASA_ROSADA,
            "MEX" to CapitalLandmarkId.BELLAS_ARTES,
            "CAN" to CapitalLandmarkId.PARLIAMENT_HILL,
            "FRA" to CapitalLandmarkId.EIFFEL_TOWER,
            "GBR" to CapitalLandmarkId.BIG_BEN,
            "DEU" to CapitalLandmarkId.REICHSTAG,
            "ITA" to CapitalLandmarkId.COLOSSEUM,
            // Atlas 1
            "RUS" to CapitalLandmarkId.KREMLIN,
            "ESP" to CapitalLandmarkId.ROYAL_PALACE_MADRID,
            "PRT" to CapitalLandmarkId.BELEM_TOWER,
            "GRC" to CapitalLandmarkId.PARTHENON,
            "JPN" to CapitalLandmarkId.TOKYO_IMPERIAL,
            "CHN" to CapitalLandmarkId.FORBIDDEN_CITY,
            "IND" to CapitalLandmarkId.RASHTRAPATI_BHAVAN,
            "KOR" to CapitalLandmarkId.GYEONGBOKGUNG,
            "THA" to CapitalLandmarkId.GRAND_PALACE_BANGKOK,
            // Atlas 2
            "EGY" to CapitalLandmarkId.PYRAMIDS_GIZA,
            "TUR" to CapitalLandmarkId.BLUE_MOSQUE,
            "SAU" to CapitalLandmarkId.KINGDOM_CENTRE,
            "ARE" to CapitalLandmarkId.SHEIKH_ZAYED,
            "AUS" to CapitalLandmarkId.SYDNEY_OPERA,
            "ZAF" to CapitalLandmarkId.UNION_BUILDINGS,
            "PER" to CapitalLandmarkId.LIMA_PALACE,
            "IDN" to CapitalLandmarkId.MONAS_JAKARTA,
            "MYS" to CapitalLandmarkId.PETRONAS_TOWERS,
            // Atlas 4: South & Central America
            "CHL" to CapitalLandmarkId.LA_MONEDA,
            "COL" to CapitalLandmarkId.CAPITOLIO_BOGOTA,
            "URY" to CapitalLandmarkId.PALACIO_LEGISLATIVO_URY,
            "VEN" to CapitalLandmarkId.PALACIO_FEDERAL_VEN,
            "ECU" to CapitalLandmarkId.CARONDELET_ECU,
            "BOL" to CapitalLandmarkId.PALACIO_QUEMADO_BOL,
            "PRY" to CapitalLandmarkId.PALACIO_LOPEZ_PRY,
            "CUB" to CapitalLandmarkId.EL_CAPITOLIO_CUB,
            "PAN" to CapitalLandmarkId.PALACIO_GARZAS_PAN,
            // Atlas 5: Europe
            "AUT" to CapitalLandmarkId.SCHONBRUNN_AUT,
            "CHE" to CapitalLandmarkId.BUNDESHAUS_CHE,
            "NLD" to CapitalLandmarkId.ROYAL_PALACE_NLD,
            "BEL" to CapitalLandmarkId.GRAND_PLACE_BEL,
            "POL" to CapitalLandmarkId.ROYAL_CASTLE_POL,
            "CZE" to CapitalLandmarkId.ST_VITUS_CZE,
            "HUN" to CapitalLandmarkId.HUNGARIAN_PARLIAMENT,
            "SWE" to CapitalLandmarkId.STOCKHOLM_CITY_HALL,
            "UKR" to CapitalLandmarkId.SAINT_SOPHIA_UKR,
            // Atlas 6: Asia, Middle East, Oceania & Nordic
            "VNM" to CapitalLandmarkId.KHUE_VAN_CAC_VNM,
            "PHL" to CapitalLandmarkId.MALACANANG_PHL,
            "SGP" to CapitalLandmarkId.MARINA_BAY_SGP,
            "PAK" to CapitalLandmarkId.FAISAL_MOSQUE_PAK,
            "IRN" to CapitalLandmarkId.AZADI_TOWER_IRN,
            "ISR" to CapitalLandmarkId.DOME_OF_THE_ROCK_ISR,
            "KAZ" to CapitalLandmarkId.BAITEREK_KAZ,
            "NZL" to CapitalLandmarkId.BEEHIVE_NZL,
            "NOR" to CapitalLandmarkId.OSLO_OPERA_NOR,
            // Atlas 7: Africa & Nordic
            "MAR" to CapitalLandmarkId.HASSAN_TOWER_MAR,
            "NGA" to CapitalLandmarkId.ABUJA_MOSQUE_NGA,
            "KEN" to CapitalLandmarkId.KICC_TOWER_KEN,
            "ETH" to CapitalLandmarkId.ST_GEORGE_ETH,
            "DZA" to CapitalLandmarkId.MAQAM_ECHAHID_DZA,
            "GHA" to CapitalLandmarkId.BLACK_STAR_ARCH_GHA,
            "SEN" to CapitalLandmarkId.PRESIDENTIAL_PALACE_SEN,
            "DNK" to CapitalLandmarkId.CHRISTIANSBORG_DNK,
            "FIN" to CapitalLandmarkId.HELSINKI_CATHEDRAL_FIN
        )

        // Curated explicit disambiguation for remaining South American & Caribbean neighbors so
        // no adjacent nations repeat the same building silhouette (and ZERO use Palácio da Alvorada)
        private val CURATED_NEIGHBOR_MAP: Map<String, CapitalLandmarkId> = mapOf(
            "GUY" to CapitalLandmarkId.REGIONAL_OCEANIC_HALL,
            "SUR" to CapitalLandmarkId.REGIONAL_WESTERN_EUROPE,
            "FLK" to CapitalLandmarkId.REGIONAL_NORDIC,
            "CRI" to CapitalLandmarkId.REGIONAL_LATIN_COLONIAL,
            "GTM" to CapitalLandmarkId.CARONDELET_ECU,
            "HND" to CapitalLandmarkId.PALACIO_GARZAS_PAN,
            "NIC" to CapitalLandmarkId.PALACIO_QUEMADO_BOL,
            "SLV" to CapitalLandmarkId.CAPITOLIO_BOGOTA,
            "BLZ" to CapitalLandmarkId.REGIONAL_OCEANIC_HALL,
            "DOM" to CapitalLandmarkId.EL_CAPITOLIO_CUB,
            "HTI" to CapitalLandmarkId.PRESIDENTIAL_PALACE_SEN,
            "JAM" to CapitalLandmarkId.REGIONAL_WESTERN_EUROPE,
            "BHS" to CapitalLandmarkId.PALACIO_GARZAS_PAN,
            "TTO" to CapitalLandmarkId.REGIONAL_NORDIC,
            "PRI" to CapitalLandmarkId.REGIONAL_LATIN_COLONIAL
        )

        // Diverse regional fallback pools (NEVER includes PALACIO_ALVORADA!)
        private val POOL_NORDIC = arrayOf(
            CapitalLandmarkId.REGIONAL_NORDIC,
            CapitalLandmarkId.REGIONAL_WESTERN_EUROPE,
            CapitalLandmarkId.REGIONAL_OCEANIC_HALL
        )
        private val POOL_WESTERN_EUROPE = arrayOf(
            CapitalLandmarkId.REGIONAL_WESTERN_EUROPE,
            CapitalLandmarkId.REGIONAL_EASTERN_EUROPE,
            CapitalLandmarkId.REGIONAL_NORDIC
        )
        private val POOL_EASTERN_EUROPE = arrayOf(
            CapitalLandmarkId.REGIONAL_EASTERN_EUROPE,
            CapitalLandmarkId.REGIONAL_WESTERN_EUROPE,
            CapitalLandmarkId.REGIONAL_NORDIC
        )
        private val POOL_ISLAMIC_MENA = arrayOf(
            CapitalLandmarkId.REGIONAL_ISLAMIC_MENA,
            CapitalLandmarkId.REGIONAL_SUB_SAHARAN_AFRICA,
            CapitalLandmarkId.REGIONAL_LATIN_COLONIAL
        )
        private val POOL_SUB_SAHARAN_AFRICA = arrayOf(
            CapitalLandmarkId.REGIONAL_SUB_SAHARAN_AFRICA,
            CapitalLandmarkId.PRESIDENTIAL_PALACE_SEN,
            CapitalLandmarkId.REGIONAL_ISLAMIC_MENA,
            CapitalLandmarkId.REGIONAL_LATIN_COLONIAL
        )
        private val POOL_LATIN_CARIBBEAN = arrayOf(
            CapitalLandmarkId.REGIONAL_LATIN_COLONIAL,
            CapitalLandmarkId.REGIONAL_WESTERN_EUROPE,
            CapitalLandmarkId.REGIONAL_OCEANIC_HALL
        )
        private val POOL_ASIA = arrayOf(
            CapitalLandmarkId.REGIONAL_ASIAN_PAVILION,
            CapitalLandmarkId.REGIONAL_OCEANIC_HALL,
            CapitalLandmarkId.REGIONAL_ISLAMIC_MENA
        )
        private val POOL_OCEANIA = arrayOf(
            CapitalLandmarkId.REGIONAL_OCEANIC_HALL,
            CapitalLandmarkId.REGIONAL_NORDIC,
            CapitalLandmarkId.REGIONAL_ASIAN_PAVILION
        )

        private val NORDIC_CODES = setOf("ISL", "GRL")
        private val WESTERN_EUROPE_CODES = setOf(
            "IRL", "LUX", "AND", "MCO", "SMR", "VAT", "LIE", "MLT", "CYP", "CYN"
        )
        private val EASTERN_EUROPE_CODES = setOf(
            "ALB", "ARM", "AZE", "BGR", "BIH", "BLR", "EST", "GEO", "HRV",
            "KOS", "LTU", "LVA", "MDA", "MKD", "MNE", "ROU", "SRB", "SVK", "SVN"
        )
        private val ISLAMIC_MENA_CODES = setOf(
            "AFG", "BHR", "IRQ", "JOR", "KGZ", "KWT", "LBN",
            "LBY", "MRT", "OMN", "PSE", "QAT", "SDN", "SOM", "SYR", "TJK",
            "TKM", "TUN", "UZB", "YEM", "ESH", "DJI", "SOL"
        )
        private val ASIAN_CODES = setOf(
            "BGD", "BRN", "BTN", "KHM", "LAO", "LKA", "MMR", "MNG", "NPL", "PRK", "TLS", "TWN"
        )
        private val OCEANIC_CODES = setOf("FJI", "NCL", "PNG", "SLB", "VUT", "WSM", "TON", "ATF")

        // Subtle zero-allocation architectural stone/roof tint filters for non-iconic countries so
        // every capital feels visually distinct even within the same regional style family.
        private val REGIONAL_TINT_FILTERS: Array<ColorMatrixColorFilter?> = arrayOf(
            null, // Natural original studio palette
            buildSubtlePaletteFilter(1.06f, 1.00f, 0.93f, 0.96f), // Warm sandstone
            buildSubtlePaletteFilter(0.94f, 0.99f, 1.06f, 0.94f), // Cool coastal limestone
            buildSubtlePaletteFilter(1.05f, 0.97f, 0.91f, 1.06f), // Terracotta ochre
            buildSubtlePaletteFilter(0.96f, 1.03f, 0.97f, 0.92f), // Patina sage-stone
            buildSubtlePaletteFilter(1.03f, 1.02f, 0.96f, 0.88f)  // Pale ivory marble
        )

        private fun buildSubtlePaletteFilter(
            rScale: Float,
            gScale: Float,
            bScale: Float,
            sat: Float
        ): ColorMatrixColorFilter {
            val cm = ColorMatrix()
            cm.setSaturation(sat)
            val tint = ColorMatrix(
                floatArrayOf(
                    rScale, 0f, 0f, 0f, 0f,
                    0f, gScale, 0f, 0f, 0f,
                    0f, 0f, bScale, 0f, 0f,
                    0f, 0f, 0f, 1f, 0f
                )
            )
            cm.postConcat(tint)
            return ColorMatrixColorFilter(cm)
        }

        private fun stableCountryHash(countryId: String): Int {
            var h = 2166136261L
            for (i in countryId.indices) {
                h = (h xor countryId[i].code.toLong()) * 16777619L
            }
            return (h and 0x7FFFFFFFL).toInt()
        }

        fun isDedicatedIconicCountry(countryId: String): Boolean = ICONIC_COUNTRY_MAP.containsKey(countryId)

        /**
         * Fixed physical world-space size (in GeoMath world units, strictly independent of camZoom)
         * for each capital's 3D miniature so structures stay discretely planted on the terrain and
         * scale strictly with the map ground itself rather than following the camera zoom.
         */
        fun computeLandmarkWorldSize(countryMinSpanWorld: Float): Float {
            return (countryMinSpanWorld * 0.14f).coerceIn(18f, 34f)
        }

        /**
         * Deterministically maps ANY country (ISO-A3 + WGS84 coordinates) to either its dedicated
         * iconic 3D landmark miniature or a regionally matched, deterministically varied 3D structure.
         * GUARANTEES: CapitalLandmarkId.PALACIO_ALVORADA is returned ONLY for "BRA" (Brasília).
         */
        fun resolveLandmarkId(countryId: String, lon: Float, lat: Float): CapitalLandmarkId {
            ICONIC_COUNTRY_MAP[countryId]?.let { return it }
            CURATED_NEIGHBOR_MAP[countryId]?.let { return it }

            val h = stableCountryHash(countryId)
            val pool = when (countryId) {
                in NORDIC_CODES -> POOL_NORDIC
                in WESTERN_EUROPE_CODES -> POOL_WESTERN_EUROPE
                in EASTERN_EUROPE_CODES -> POOL_EASTERN_EUROPE
                in ISLAMIC_MENA_CODES -> POOL_ISLAMIC_MENA
                in ASIAN_CODES -> POOL_ASIA
                in OCEANIC_CODES -> POOL_OCEANIA
                else -> when {
                    lon < -30f -> POOL_LATIN_CARIBBEAN
                    lon in -25f..35f && lat >= 55f -> POOL_NORDIC
                    lon in -15f..18f && lat in 35f..55f -> POOL_WESTERN_EUROPE
                    lon in 18f..55f && lat in 35f..60f -> POOL_EASTERN_EUROPE
                    lon in -18f..75f && lat in 14f..42f -> POOL_ISLAMIC_MENA
                    lon in -20f..55f && lat < 14f -> POOL_SUB_SAHARAN_AFRICA
                    lon > 120f && lat < -10f -> POOL_OCEANIA
                    else -> POOL_ASIA
                }
            }
            return pool[h % pool.size]
        }

        /**
         * Returns a subtle zero-allocation architectural tone filter for non-iconic countries so
         * neighboring secondary capitals have distinct stone/roof warmth. Dedicated iconic landmarks
         * always return null to preserve their 100% authentic real-world colors.
         */
        fun resolveColorFilter(countryId: String): ColorFilter? {
            if (ICONIC_COUNTRY_MAP.containsKey(countryId)) return null
            val h = stableCountryHash(countryId)
            return REGIONAL_TINT_FILTERS[(h / 7) % REGIONAL_TINT_FILTERS.size]
        }

        /**
         * Slices a single cell (row, col) from a 3x3 pre-generated 3D landmark atlas, removes its
         * uniform dark charcoal studio background via border-connected flood-fill (so internal
         * white marble, stone, and dark windows stay 100% solid), strips any detached studio caption
         * letters via connected-component filtering, crops tightly around the building, normalizes
         * base alignment, and renders a soft elliptical contact shadow directly underneath.
         */
        internal fun extractCellSprite(
            atlas: Bitmap,
            row: Int,
            col: Int,
            targetSize: Int = SPRITE_SIZE_PX
        ): Bitmap {
            val cellW = atlas.width / GRID_DIM
            val cellH = atlas.height / GRID_DIM
            // Inset slightly to skip subtle 1-2px hairline dividers on the 3x3 sheet
            val marginX = max(6, cellW / 38)
            val marginY = max(6, cellH / 38)
            val x0 = (col * cellW + marginX).coerceIn(0, atlas.width - 2)
            val y0 = (row * cellH + marginY).coerceIn(0, atlas.height - 2)
            val w = (cellW - marginX * 2).coerceIn(1, atlas.width - x0)
            val h = (cellH - marginY * 2).coerceIn(1, atlas.height - y0)

            val px = IntArray(w * h)
            atlas.getPixels(px, 0, w, x0, y0, w, h)

            // Sample studio background reference color from the 4 cell corners
            val cornerSamples = intArrayOf(
                px[0],
                px[w - 1],
                px[(h - 1) * w],
                px[(h - 1) * w + (w - 1)]
            )
            var bgR = 0f
            var bgG = 0f
            var bgB = 0f
            for (c in cornerSamples) {
                bgR += (c shr 16) and 0xFF
                bgG += (c shr 8) and 0xFF
                bgB += c and 0xFF
            }
            bgR /= 4f
            bgG /= 4f
            bgB /= 4f

            // Border-connected flood-fill marks exterior dark studio background + soft ground falloff
            val visited = BooleanArray(w * h)
            val isBg = BooleanArray(w * h)
            val queue = IntArray(w * h)
            var qHead = 0
            var qTail = 0

            fun trySeed(idx: Int) {
                if (visited[idx]) return
                visited[idx] = true
                if (isStudioBackgroundPixel(px[idx], bgR, bgG, bgB, threshold = 32f)) {
                    isBg[idx] = true
                    queue[qTail++] = idx
                }
            }

            for (x in 0 until w) {
                trySeed(x)
                trySeed((h - 1) * w + x)
            }
            for (y in 0 until h) {
                trySeed(y * w)
                trySeed(y * w + (w - 1))
            }

            while (qHead < qTail) {
                val curr = queue[qHead++]
                val cx = curr % w
                val cy = curr / w

                if (cx > 0) {
                    val n = curr - 1
                    if (!visited[n]) {
                        visited[n] = true
                        if (isStudioBackgroundPixel(px[n], bgR, bgG, bgB, threshold = 30f)) {
                            isBg[n] = true
                            queue[qTail++] = n
                        }
                    }
                }
                if (cx + 1 < w) {
                    val n = curr + 1
                    if (!visited[n]) {
                        visited[n] = true
                        if (isStudioBackgroundPixel(px[n], bgR, bgG, bgB, threshold = 30f)) {
                            isBg[n] = true
                            queue[qTail++] = n
                        }
                    }
                }
                if (cy > 0) {
                    val n = curr - w
                    if (!visited[n]) {
                        visited[n] = true
                        if (isStudioBackgroundPixel(px[n], bgR, bgG, bgB, threshold = 30f)) {
                            isBg[n] = true
                            queue[qTail++] = n
                        }
                    }
                }
                if (cy + 1 < h) {
                    val n = curr + w
                    if (!visited[n]) {
                        visited[n] = true
                        if (isStudioBackgroundPixel(px[n], bgR, bgG, bgB, threshold = 30f)) {
                            isBg[n] = true
                            queue[qTail++] = n
                        }
                    }
                }
            }

            // Connected-component pass on remaining foreground pixels to cleanly strip any detached
            // studio caption glyphs (small isolated components in the bottom margin) while preserving
            // 100% of every building, tower, staircase, and multi-pavilion complex.
            val compId = IntArray(w * h)
            var nextComp = 1
            val compAreaList = ArrayList<Int>(64)
            val compMinYList = ArrayList<Int>(64)
            compAreaList.add(0)
            compMinYList.add(h)
            var largestArea = 0

            for (idx in 0 until w * h) {
                if (isBg[idx] || compId[idx] != 0) continue
                val id = nextComp++
                var area = 0
                var cMinY = h
                qHead = 0
                qTail = 0
                compId[idx] = id
                queue[qTail++] = idx
                while (qHead < qTail) {
                    val curr = queue[qHead++]
                    area++
                    val cx = curr % w
                    val cy = curr / w
                    if (cy < cMinY) cMinY = cy
                    if (cx > 0) {
                        val n = curr - 1
                        if (!isBg[n] && compId[n] == 0) {
                            compId[n] = id
                            queue[qTail++] = n
                        }
                    }
                    if (cx + 1 < w) {
                        val n = curr + 1
                        if (!isBg[n] && compId[n] == 0) {
                            compId[n] = id
                            queue[qTail++] = n
                        }
                    }
                    if (cy > 0) {
                        val n = curr - w
                        if (!isBg[n] && compId[n] == 0) {
                            compId[n] = id
                            queue[qTail++] = n
                        }
                    }
                    if (cy + 1 < h) {
                        val n = curr + w
                        if (!isBg[n] && compId[n] == 0) {
                            compId[n] = id
                            queue[qTail++] = n
                        }
                    }
                }
                compAreaList.add(area)
                compMinYList.add(cMinY)
                if (area > largestArea) largestArea = area
            }

            if (largestArea > 0 && nextComp > 2) {
                val captionCutY = (h * 0.68f).toInt()
                val captionMaxArea = max(650, (largestArea * 0.08f).toInt())
                val dropComp = BooleanArray(nextComp)
                for (id in 1 until nextComp) {
                    val area = compAreaList[id]
                    val cMinY = compMinYList[id]
                    // Remove any small glyph/caption cluster in the lower third OR microscopic stray dust
                    if ((cMinY >= captionCutY && area <= captionMaxArea) || area < 18) {
                        dropComp[id] = true
                    }
                }
                for (i in 0 until w * h) {
                    val id = compId[i]
                    if (id > 0 && dropComp[id]) {
                        isBg[i] = true
                    }
                }
            }

            // Clear exterior background and feather 1px anti-aliased fringe cleanly
            var minX = w
            var minY = h
            var maxX = -1
            var maxY = -1

            for (y in 0 until h) {
                val rowOff = y * w
                for (x in 0 until w) {
                    val i = rowOff + x
                    if (isBg[i]) {
                        px[i] = 0
                        continue
                    }
                    // Check if adjacent to background for clean anti-aliased perimeter de-fringing
                    val touchesBg = (x > 0 && isBg[i - 1]) ||
                        (x + 1 < w && isBg[i + 1]) ||
                        (y > 0 && isBg[i - w]) ||
                        (y + 1 < h && isBg[i + w])
                    if (touchesBg) {
                        val dist = colorDist(px[i], bgR, bgG, bgB)
                        val alphaFrac = ((dist - 22f) / 28f).coerceIn(0f, 1f)
                        val a = (alphaFrac * 255f + 0.5f).toInt().coerceIn(0, 255)
                        if (a <= 12) {
                            px[i] = 0
                            continue
                        }
                        px[i] = (a shl 24) or (px[i] and 0x00FFFFFF)
                    } else {
                        px[i] = (0xFF shl 24) or (px[i] and 0x00FFFFFF)
                    }

                    if (x < minX) minX = x
                    if (x > maxX) maxX = x
                    if (y < minY) minY = y
                    if (y > maxY) maxY = y
                }
            }

            // Safety fallback if mask was degenerate
            if (maxX <= minX || maxY <= minY) {
                minX = 0; minY = 0; maxX = w - 1; maxY = h - 1
            }

            val cropped = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
            cropped.setPixels(px, 0, w, 0, 0, w, h)

            val contentW = (maxX - minX + 1).coerceAtLeast(1)
            val contentH = (maxY - minY + 1).coerceAtLeast(1)

            // Composite onto uniform targetSize square with bottom-center base alignment + soft ground shadow
            val out = Bitmap.createBitmap(targetSize, targetSize, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(out)

            val usableW = targetSize * 0.88f
            val usableH = targetSize * 0.84f
            val scale = min(usableW / contentW, usableH / contentH)
            val drawW = contentW * scale
            val drawH = contentH * scale
            val drawLeft = (targetSize - drawW) * 0.5f
            val baseY = targetSize * 0.90f
            val drawTop = baseY - drawH

            // Soft realistic NW -> SE contact ground shadow anchored underneath the building footprint
            val shadowCx = targetSize * 0.525f
            val shadowCy = baseY - drawH * 0.09f
            val shadowRx = (drawW * 0.50f).coerceIn(targetSize * 0.18f, targetSize * 0.45f)
            val shadowRy = (shadowRx * 0.34f).coerceIn(targetSize * 0.06f, targetSize * 0.16f)
            val shadowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                shader = RadialGradient(
                    shadowCx,
                    shadowCy,
                    shadowRx,
                    intArrayOf(0x820A1218.toInt(), 0x3C0A1218, 0x000A1218),
                    floatArrayOf(0f, 0.58f, 1f),
                    Shader.TileMode.CLAMP
                )
            }
            canvas.save()
            canvas.scale(1f, shadowRy / shadowRx, shadowCx, shadowCy)
            canvas.drawCircle(shadowCx, shadowCy, shadowRx, shadowPaint)
            canvas.restore()

            val srcRect = Rect(minX, minY, maxX + 1, maxY + 1)
            val dstRect = RectF(drawLeft, drawTop, drawLeft + drawW, drawTop + drawH)
            val bmpPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
            canvas.drawBitmap(cropped, srcRect, dstRect, bmpPaint)
            cropped.recycle()

            out.setHasMipMap(true)
            return out
        }

        private fun isStudioBackgroundPixel(c: Int, bgR: Float, bgG: Float, bgB: Float, threshold: Float): Boolean {
            val r = ((c shr 16) and 0xFF).toFloat()
            val g = ((c shr 8) and 0xFF).toFloat()
            val b = (c and 0xFF).toFloat()
            val maxCh = max(r, max(g, b))
            val minCh = min(r, min(g, b))
            val chroma = maxCh - minCh
            // Studio dark charcoal & soft studio floor shadow around the building base are dark & low-chroma
            val dist = colorDist(c, bgR, bgG, bgB)
            if (dist <= threshold && chroma < 24f) return true
            if (maxCh < 38f && chroma < 16f && abs(r - bgR) < 28f && abs(g - bgG) < 28f) return true
            return false
        }

        private fun colorDist(c: Int, refR: Float, refG: Float, refB: Float): Float {
            val dr = ((c shr 16) and 0xFF) - refR
            val dg = ((c shr 8) and 0xFF) - refG
            val db = (c and 0xFF) - refB
            return sqrt(dr * dr + dg * dg + db * db)
        }
    }

    private val loadMutex = Mutex()
    private val sprites = EnumMap<CapitalLandmarkId, Bitmap>(CapitalLandmarkId::class.java)
    private val _isLoaded = MutableStateFlow(false)
    val isLoaded: StateFlow<Boolean> = _isLoaded.asStateFlow()

    /**
     * Decodes and slices all 8 pre-generated 3D landmark atlases once on Dispatchers.IO.
     * Also cleans up any obsolete legacy capital satellite cache directory.
     */
    suspend fun ensureLoaded(): Int = loadMutex.withLock {
        if (sprites.size == CapitalLandmarkId.entries.size && sprites.values.none { it.isRecycled }) {
            _isLoaded.value = true
            return@withLock sprites.size
        }

        withContext(Dispatchers.IO) {
            // Purge obsolete satellite capitals disk cache from earlier versions
            runCatching {
                val legacySatDir = File(File(context.cacheDir, "orbe_cache"), "capitals")
                if (legacySatDir.exists()) legacySatDir.deleteRecursively()
            }

            val opts = BitmapFactory.Options().apply {
                inScaled = false
                inPreferredConfig = Bitmap.Config.ARGB_8888
            }

            val byAtlas = CapitalLandmarkId.entries.groupBy { it.atlasIndex }
            var decodedCount = 0
            for (atlasIdx in ATLAS_DRAWABLE_IDS.indices) {
                val entries = byAtlas[atlasIdx] ?: continue
                val rawAtlas = runCatching {
                    BitmapFactory.decodeResource(context.resources, ATLAS_DRAWABLE_IDS[atlasIdx], opts)
                }.onFailure { err ->
                    Log.e(TAG, "Failed decoding landmark atlas #$atlasIdx: ${err.message}", err)
                }.getOrNull() ?: continue

                try {
                    for (id in entries) {
                        val sprite = extractCellSprite(rawAtlas, id.row, id.col, SPRITE_SIZE_PX)
                        synchronized(sprites) {
                            sprites[id]?.takeIf { !it.isRecycled }?.recycle()
                            sprites[id] = sprite
                        }
                        decodedCount++
                    }
                } finally {
                    if (!rawAtlas.isRecycled) rawAtlas.recycle()
                }
            }
            Log.i(TAG, "Decoded $decodedCount/${CapitalLandmarkId.entries.size} pre-generated 3D capital landmark sprites")
            _isLoaded.value = decodedCount > 0
            decodedCount
        }
    }

    /**
     * Zero-I/O synchronous O(1) lookup used directly on every WorldMapCanvas draw frame.
     */
    fun getLandmarkBitmap(countryId: String, lon: Float, lat: Float): Bitmap? {
        val id = resolveLandmarkId(countryId, lon, lat)
        return getLandmarkBitmap(id)
    }

    fun getLandmarkBitmap(id: CapitalLandmarkId): Bitmap? {
        val bmp = synchronized(sprites) { sprites[id] }
        return if (bmp != null && !bmp.isRecycled) bmp else null
    }

    fun getLandmarkColorFilter(countryId: String): ColorFilter? = resolveColorFilter(countryId)

    fun loadedCount(): Int = synchronized(sprites) {
        sprites.values.count { !it.isRecycled }
    }

    fun release() {
        synchronized(sprites) {
            for (bmp in sprites.values) {
                if (!bmp.isRecycled) runCatching { bmp.recycle() }
            }
            sprites.clear()
        }
        _isLoaded.value = false
    }
}
