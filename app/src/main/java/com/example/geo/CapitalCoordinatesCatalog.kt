package com.example.geo

import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min

/**
 * Verifiable geographic coordinate (WGS84 lon/lat) for a national capital or major city.
 * Coordinates are never randomized or inferred arbitrarily; countries without a verified entry
 * cleanly remain without a capital/urban placement until an explicit coordinate exists.
 */
data class VerifiedUrbanEntry(
    val countryId: String,
    val namePt: String,
    val lon: Float,
    val lat: Float,
    val isCapital: Boolean,
    val radiusDeg: Float
)

/**
 * Projected, spatially validated urban point attached to a loaded WorldMapDocument.
 */
data class ProjectedUrbanCenter(
    val countryId: String,
    val namePt: String,
    val lon: Float,
    val lat: Float,
    val worldX: Float,
    val worldY: Float,
    val isCapital: Boolean,
    val radiusWorld: Float
)

/**
 * Explicit, verifiable WGS84 coordinate catalog for national capitals and major global cities,
 * paired with polygon-proximity validation against Natural Earth 1:110m boundaries.
 */
object CapitalCoordinatesCatalog {

    private data class LatLon(val lon: Float, val lat: Float, val radiusDeg: Float = 0.36f)

    /**
     * Real-world WGS84 coordinates (longitude, latitude) for national capitals indexed by ADM0_A3 / ISO_A3.
     * Territories without a permanent sovereign capital (e.g. ATA) are intentionally omitted.
     */
    private val CAPITALS_BY_ID: Map<String, LatLon> = mapOf(
        "AFG" to LatLon(69.17f, 34.53f, 0.38f),
        "AGO" to LatLon(13.23f, -8.84f, 0.40f),
        "ALB" to LatLon(19.82f, 41.33f, 0.28f),
        "ARE" to LatLon(54.37f, 24.47f, 0.36f),
        "ARG" to LatLon(-58.38f, -34.60f, 0.56f),
        "ARM" to LatLon(44.51f, 40.18f, 0.28f),
        "ATF" to LatLon(70.22f, -49.35f, 0.22f),
        "AUS" to LatLon(149.13f, -35.28f, 0.36f),
        "AUT" to LatLon(16.37f, 48.21f, 0.38f),
        "AZE" to LatLon(49.87f, 40.41f, 0.34f),
        "BDI" to LatLon(29.93f, -3.43f, 0.26f),
        "BEL" to LatLon(4.35f, 50.85f, 0.36f),
        "BEN" to LatLon(2.63f, 6.50f, 0.28f),
        "BFA" to LatLon(-1.52f, 12.37f, 0.32f),
        "BGD" to LatLon(90.41f, 23.81f, 0.48f),
        "BGR" to LatLon(23.32f, 42.70f, 0.34f),
        "BHS" to LatLon(-77.35f, 25.05f, 0.24f),
        "BIH" to LatLon(18.41f, 43.86f, 0.28f),
        "BLR" to LatLon(27.57f, 53.90f, 0.36f),
        "BLZ" to LatLon(-88.77f, 17.25f, 0.22f),
        "BOL" to LatLon(-68.15f, -16.50f, 0.36f),
        "BRA" to LatLon(-47.88f, -15.79f, 0.44f),
        "BRN" to LatLon(114.94f, 4.90f, 0.22f),
        "BTN" to LatLon(89.64f, 27.47f, 0.24f),
        "BWA" to LatLon(25.91f, -24.65f, 0.30f),
        "CAF" to LatLon(18.56f, 4.39f, 0.28f),
        "CAN" to LatLon(-75.70f, 45.42f, 0.40f),
        "CHE" to LatLon(7.45f, 46.95f, 0.30f),
        "CHL" to LatLon(-70.65f, -33.45f, 0.44f),
        "CHN" to LatLon(116.40f, 39.90f, 0.62f),
        "CIV" to LatLon(-5.28f, 6.82f, 0.30f),
        "CMR" to LatLon(11.52f, 3.85f, 0.34f),
        "COD" to LatLon(15.31f, -4.32f, 0.48f),
        "COG" to LatLon(15.28f, -4.27f, 0.30f),
        "COL" to LatLon(-74.07f, 4.71f, 0.46f),
        "CRI" to LatLon(-84.08f, 9.93f, 0.28f),
        "CUB" to LatLon(-82.37f, 23.11f, 0.34f),
        "CYP" to LatLon(33.38f, 35.19f, 0.24f),
        "CYN" to LatLon(33.36f, 35.19f, 0.22f),
        "CZE" to LatLon(14.44f, 50.08f, 0.36f),
        "DEU" to LatLon(13.40f, 52.52f, 0.48f),
        "DJI" to LatLon(43.15f, 11.59f, 0.24f),
        "DNK" to LatLon(12.57f, 55.68f, 0.34f),
        "DOM" to LatLon(-69.93f, 18.49f, 0.32f),
        "DZA" to LatLon(3.06f, 36.75f, 0.40f),
        "ECU" to LatLon(-78.47f, -0.18f, 0.34f),
        "EGY" to LatLon(31.24f, 30.04f, 0.56f),
        "ERI" to LatLon(38.93f, 15.33f, 0.28f),
        "ESP" to LatLon(-3.70f, 40.42f, 0.46f),
        "EST" to LatLon(24.75f, 59.44f, 0.28f),
        "ETH" to LatLon(38.76f, 9.03f, 0.40f),
        "FIN" to LatLon(24.94f, 60.17f, 0.34f),
        "FJI" to LatLon(178.44f, -18.14f, 0.22f),
        "FLK" to LatLon(-57.85f, -51.70f, 0.22f),
        "FRA" to LatLon(2.35f, 48.86f, 0.54f),
        "GAB" to LatLon(9.45f, 0.39f, 0.28f),
        "GBR" to LatLon(-0.13f, 51.51f, 0.54f),
        "GEO" to LatLon(44.80f, 41.72f, 0.30f),
        "GHA" to LatLon(-0.19f, 5.56f, 0.36f),
        "GIN" to LatLon(-13.70f, 9.54f, 0.30f),
        "GMB" to LatLon(-16.58f, 13.45f, 0.22f),
        "GNB" to LatLon(-15.60f, 11.86f, 0.24f),
        "GNQ" to LatLon(8.78f, 3.75f, 0.22f),
        "GRC" to LatLon(23.73f, 37.98f, 0.38f),
        "GRL" to LatLon(-51.72f, 64.18f, 0.24f),
        "GTM" to LatLon(-90.51f, 14.63f, 0.32f),
        "GUY" to LatLon(-58.16f, 6.80f, 0.26f),
        "HND" to LatLon(-87.21f, 14.07f, 0.30f),
        "HRV" to LatLon(15.98f, 45.81f, 0.32f),
        "HTI" to LatLon(-72.34f, 18.54f, 0.30f),
        "HUN" to LatLon(19.04f, 47.50f, 0.38f),
        "IDN" to LatLon(106.85f, -6.21f, 0.54f),
        "IND" to LatLon(77.21f, 28.61f, 0.62f),
        "IRL" to LatLon(-6.26f, 53.35f, 0.34f),
        "IRN" to LatLon(51.39f, 35.69f, 0.50f),
        "IRQ" to LatLon(44.37f, 33.31f, 0.44f),
        "ISL" to LatLon(-21.94f, 64.15f, 0.26f),
        "ISR" to LatLon(35.21f, 31.77f, 0.30f),
        "ITA" to LatLon(12.50f, 41.90f, 0.44f),
        "JAM" to LatLon(-76.79f, 18.00f, 0.26f),
        "JOR" to LatLon(35.93f, 31.95f, 0.34f),
        "JPN" to LatLon(139.69f, 35.69f, 0.60f),
        "KAZ" to LatLon(71.43f, 51.17f, 0.38f),
        "KEN" to LatLon(36.82f, -1.29f, 0.38f),
        "KGZ" to LatLon(74.59f, 42.87f, 0.30f),
        "KHM" to LatLon(104.92f, 11.56f, 0.32f),
        "KOR" to LatLon(126.98f, 37.57f, 0.52f),
        "KOS" to LatLon(21.17f, 42.66f, 0.24f),
        "KWT" to LatLon(47.98f, 29.38f, 0.32f),
        "LAO" to LatLon(102.63f, 17.97f, 0.28f),
        "LBN" to LatLon(35.50f, 33.89f, 0.28f),
        "LBR" to LatLon(-10.80f, 6.30f, 0.28f),
        "LBY" to LatLon(13.19f, 32.89f, 0.36f),
        "LKA" to LatLon(79.86f, 6.93f, 0.30f),
        "LSO" to LatLon(27.48f, -29.31f, 0.24f),
        "LTU" to LatLon(25.28f, 54.69f, 0.30f),
        "LUX" to LatLon(6.13f, 49.61f, 0.24f),
        "LVA" to LatLon(24.11f, 56.95f, 0.30f),
        "MAR" to LatLon(-6.85f, 34.02f, 0.36f),
        "MDA" to LatLon(28.86f, 47.01f, 0.28f),
        "MDG" to LatLon(47.51f, -18.88f, 0.34f),
        "MEX" to LatLon(-99.13f, 19.43f, 0.56f),
        "MKD" to LatLon(21.43f, 42.00f, 0.26f),
        "MLI" to LatLon(-8.00f, 12.64f, 0.34f),
        "MMR" to LatLon(96.13f, 19.76f, 0.32f),
        "MNE" to LatLon(19.26f, 42.44f, 0.24f),
        "MNG" to LatLon(106.92f, 47.92f, 0.34f),
        "MOZ" to LatLon(32.57f, -25.97f, 0.34f),
        "MRT" to LatLon(-15.96f, 18.07f, 0.30f),
        "MWI" to LatLon(33.79f, -13.96f, 0.28f),
        "MYS" to LatLon(101.69f, 3.14f, 0.42f),
        "NAM" to LatLon(17.08f, -22.56f, 0.28f),
        "NCL" to LatLon(166.46f, -22.28f, 0.22f),
        "NER" to LatLon(2.11f, 13.51f, 0.30f),
        "NGA" to LatLon(7.49f, 9.06f, 0.40f),
        "NIC" to LatLon(-86.25f, 12.14f, 0.28f),
        "NLD" to LatLon(4.90f, 52.37f, 0.38f),
        "NOR" to LatLon(10.75f, 59.91f, 0.34f),
        "NPL" to LatLon(85.32f, 27.72f, 0.32f),
        "NZL" to LatLon(174.78f, -41.29f, 0.30f),
        "OMN" to LatLon(58.54f, 23.61f, 0.32f),
        "PAK" to LatLon(73.05f, 33.68f, 0.40f),
        "PAN" to LatLon(-79.52f, 8.98f, 0.30f),
        "PER" to LatLon(-77.04f, -12.05f, 0.46f),
        "PHL" to LatLon(120.98f, 14.60f, 0.48f),
        "PNG" to LatLon(147.18f, -9.44f, 0.28f),
        "POL" to LatLon(21.01f, 52.23f, 0.42f),
        "PRI" to LatLon(-66.11f, 18.47f, 0.26f),
        "PRK" to LatLon(125.76f, 39.04f, 0.36f),
        "PRT" to LatLon(-9.14f, 38.72f, 0.36f),
        "PRY" to LatLon(-57.64f, -25.26f, 0.34f),
        "PSX" to LatLon(35.20f, 31.90f, 0.24f),
        "QAT" to LatLon(51.53f, 25.29f, 0.30f),
        "ROU" to LatLon(26.10f, 44.43f, 0.38f),
        "RUS" to LatLon(37.62f, 55.76f, 0.60f),
        "RWA" to LatLon(30.06f, -1.94f, 0.28f),
        "SAH" to LatLon(-13.20f, 27.15f, 0.26f),
        "SAU" to LatLon(46.68f, 24.71f, 0.48f),
        "SDN" to LatLon(32.56f, 15.50f, 0.40f),
        "SDS" to LatLon(31.58f, 4.85f, 0.28f),
        "SEN" to LatLon(-17.44f, 14.72f, 0.34f),
        "SLB" to LatLon(159.95f, -9.43f, 0.22f),
        "SLE" to LatLon(-13.23f, 8.48f, 0.28f),
        "SLV" to LatLon(-89.22f, 13.69f, 0.28f),
        "SOL" to LatLon(44.06f, 9.56f, 0.26f),
        "SOM" to LatLon(45.32f, 2.05f, 0.34f),
        "SRB" to LatLon(20.46f, 44.82f, 0.34f),
        "SUR" to LatLon(-55.20f, 5.85f, 0.26f),
        "SVK" to LatLon(17.11f, 48.15f, 0.30f),
        "SVN" to LatLon(14.51f, 46.06f, 0.28f),
        "SWE" to LatLon(18.07f, 59.33f, 0.38f),
        "SWZ" to LatLon(31.14f, -26.31f, 0.24f),
        "SYR" to LatLon(36.28f, 33.51f, 0.36f),
        "TCD" to LatLon(15.05f, 12.13f, 0.32f),
        "TGO" to LatLon(1.22f, 6.13f, 0.28f),
        "THA" to LatLon(100.50f, 13.76f, 0.50f),
        "TJK" to LatLon(68.78f, 38.56f, 0.28f),
        "TKM" to LatLon(58.38f, 37.96f, 0.30f),
        "TLS" to LatLon(125.57f, -8.56f, 0.22f),
        "TTO" to LatLon(-61.52f, 10.66f, 0.24f),
        "TUN" to LatLon(10.18f, 36.81f, 0.34f),
        "TUR" to LatLon(32.86f, 39.93f, 0.44f),
        "TWN" to LatLon(121.56f, 25.03f, 0.36f),
        "TZA" to LatLon(35.75f, -6.16f, 0.32f),
        "UGA" to LatLon(32.58f, 0.35f, 0.34f),
        "UKR" to LatLon(30.52f, 50.45f, 0.42f),
        "URY" to LatLon(-56.16f, -34.90f, 0.34f),
        "USA" to LatLon(-77.04f, 38.91f, 0.50f),
        "UZB" to LatLon(69.24f, 41.30f, 0.38f),
        "VEN" to LatLon(-66.90f, 10.48f, 0.38f),
        "VNM" to LatLon(105.85f, 21.03f, 0.42f),
        "VUT" to LatLon(168.32f, -17.73f, 0.22f),
        "YEM" to LatLon(44.21f, 15.37f, 0.34f),
        "ZAF" to LatLon(28.23f, -25.75f, 0.44f),
        "ZMB" to LatLon(28.28f, -15.42f, 0.32f),
        "ZWE" to LatLon(31.05f, -17.83f, 0.32f)
    )

    /**
     * Secondary verified metropolitan urban poles (non-capitals) that add realistic subtle
     * urban texture patches without cluttering the map with extra labels or bright lights.
     */
    private val MAJOR_METROS: List<VerifiedUrbanEntry> = listOf(
        VerifiedUrbanEntry("BRA", "São Paulo", -46.63f, -23.55f, false, 0.52f),
        VerifiedUrbanEntry("BRA", "Rio de Janeiro", -43.17f, -22.91f, false, 0.42f),
        VerifiedUrbanEntry("USA", "Nova York", -74.01f, 40.71f, false, 0.56f),
        VerifiedUrbanEntry("USA", "Los Angeles", -118.24f, 34.05f, false, 0.52f),
        VerifiedUrbanEntry("USA", "Chicago", -87.63f, 41.88f, false, 0.42f),
        VerifiedUrbanEntry("CHN", "Xangai", 121.47f, 31.23f, false, 0.58f),
        VerifiedUrbanEntry("CHN", "Cantão", 113.26f, 23.13f, false, 0.52f),
        VerifiedUrbanEntry("IND", "Mumbai", 72.88f, 19.08f, false, 0.52f),
        VerifiedUrbanEntry("IND", "Calcutá", 88.36f, 22.57f, false, 0.44f),
        VerifiedUrbanEntry("TUR", "Istambul", 28.98f, 41.01f, false, 0.46f),
        VerifiedUrbanEntry("JPN", "Osaka", 135.50f, 34.69f, false, 0.44f),
        VerifiedUrbanEntry("NGA", "Lagos", 3.38f, 6.52f, false, 0.48f),
        VerifiedUrbanEntry("AUS", "Sydney", 151.21f, -33.87f, false, 0.42f),
        VerifiedUrbanEntry("AUS", "Melbourne", 144.96f, -37.81f, false, 0.38f),
        VerifiedUrbanEntry("CAN", "Toronto", -79.38f, 43.65f, false, 0.42f),
        VerifiedUrbanEntry("ZAF", "Joanesburgo", 28.05f, -26.20f, false, 0.44f),
        VerifiedUrbanEntry("ZAF", "Cidade do Cabo", 18.42f, -33.92f, false, 0.34f),
        VerifiedUrbanEntry("PAK", "Carachi", 67.01f, 24.86f, false, 0.46f),
        VerifiedUrbanEntry("RUS", "São Petersburgo", 30.34f, 59.93f, false, 0.42f),
        VerifiedUrbanEntry("DEU", "Ruhr · Colônia", 7.01f, 51.45f, false, 0.42f),
        VerifiedUrbanEntry("ITA", "Milão", 9.19f, 45.46f, false, 0.38f),
        VerifiedUrbanEntry("ESP", "Barcelona", 2.17f, 41.39f, false, 0.36f),
        VerifiedUrbanEntry("VNM", "Ho Chi Minh", 106.63f, 10.82f, false, 0.40f),
        VerifiedUrbanEntry("ARE", "Dubai", 55.27f, 25.20f, false, 0.36f),
        VerifiedUrbanEntry("SAU", "Jidá", 39.19f, 21.49f, false, 0.36f),
        VerifiedUrbanEntry("MAR", "Casablanca", -7.59f, 33.57f, false, 0.36f),
        VerifiedUrbanEntry("MEX", "Guadalajara", -103.35f, 20.66f, false, 0.36f),
        VerifiedUrbanEntry("GBR", "Manchester", -2.24f, 53.48f, false, 0.36f)
    )

    fun lookupCapital(countryId: String, capitalName: String): VerifiedUrbanEntry? {
        if (capitalName.isBlank()) return null
        val coord = CAPITALS_BY_ID[countryId] ?: return null
        return VerifiedUrbanEntry(
            countryId = countryId,
            namePt = capitalName,
            lon = coord.lon,
            lat = coord.lat,
            isCapital = true,
            radiusDeg = coord.radiusDeg
        )
    }

    fun lookupSecondaryMetros(countryId: String): List<VerifiedUrbanEntry> =
        MAJOR_METROS.filter { it.countryId == countryId }

    fun knownCapitalCount(): Int = CAPITALS_BY_ID.size

    /**
     * Projects a verified WGS84 entry and confirms it lies inside the country's geometry
     * or within a tight coastal margin (handles 1:110m simplified coastlines for coastal/island
     * capitals without ever inventing or randomizing coordinates).
     */
    fun projectAndValidate(
        entry: VerifiedUrbanEntry,
        countryRings: List<FloatArray>,
        countryParts: List<CountryPart>,
        countryBbox: WorldRect,
        k: Double,
        dx: Double,
        dy: Double
    ): ProjectedUrbanCenter? {
        if (!entry.lon.isFinite() || !entry.lat.isFinite()) return null
        if (entry.lon < -180f || entry.lon > 180f || entry.lat < -90f || entry.lat > 90f) return null

        val (wx, wy) = GeoMath.project(entry.lon.toDouble(), entry.lat.toDouble(), k, dx, dy)
        if (!wx.isFinite() || !wy.isFinite()) return null

        // Fast bounding-box rejection with tight coastline margin (42 world units out of 9600x5000)
        val coastMargin = 42f
        if (wx < countryBbox.left - coastMargin || wx > countryBbox.right + coastMargin ||
            wy < countryBbox.top - coastMargin || wy > countryBbox.bottom + coastMargin
        ) {
            return null
        }

        // Exact polygon membership OR tight coastal vertex proximity check
        var valid = false
        for (i in countryParts.indices) {
            val part = countryParts[i]
            if (GeoMath.pointInPart(wx, wy, countryRings, part.ringIndices)) {
                valid = true
                break
            }
        }
        if (!valid) {
            val minDist = minDistanceToCountryRings(wx, wy, countryRings)
            valid = minDist <= coastMargin
        }
        if (!valid) return null

        // Convert geographic urban radius in degrees to world pixels (compact & subtle)
        // Capitais: mancha urbana maior e visível em zoom médio; metrópoles secundárias um pouco menores
        val radiusWorld = if (entry.isCapital) {
            (entry.radiusDeg * 40f).coerceIn(18f, 34f)
        } else {
            (entry.radiusDeg * 24f).coerceIn(9f, 20f)
        }
        return ProjectedUrbanCenter(
            countryId = entry.countryId,
            namePt = entry.namePt,
            lon = entry.lon,
            lat = entry.lat,
            worldX = wx,
            worldY = wy,
            isCapital = entry.isCapital,
            radiusWorld = radiusWorld
        )
    }

    private fun minDistanceToCountryRings(wx: Float, wy: Float, rings: List<FloatArray>): Float {
        var bestSq = Float.POSITIVE_INFINITY
        for (r in rings.indices) {
            val ring = rings[r]
            val n = ring.size / 2
            if (n < 2) continue
            for (i in 0 until n) {
                val j = if (i + 1 < n) i + 1 else 0
                val ax = ring[i * 2]
                val ay = ring[i * 2 + 1]
                val bx = ring[j * 2]
                val by = ring[j * 2 + 1]
                val dx = bx - ax
                val dy = by - ay
                val lenSq = dx * dx + dy * dy
                val t = if (lenSq < 1e-5f) 0f else (((wx - ax) * dx + (wy - ay) * dy) / lenSq).coerceIn(0f, 1f)
                val px = ax + t * dx
                val py = ay + t * dy
                val dSq = (wx - px) * (wx - px) + (wy - py) * (wy - py)
                if (dSq < bestSq) bestSq = dSq
            }
        }
        return if (bestSq.isFinite()) kotlin.math.sqrt(max(0f, bestSq)) else Float.POSITIVE_INFINITY
    }
}
