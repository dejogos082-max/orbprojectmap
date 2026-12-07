package com.example.geo

/**
 * Etapa 2.5 — Geographic Relief Atlas Models.
 * Structured physical geography metadata per country/territory, strictly separated from
 * political economy or simulation mechanics.
 */
enum class LandformCategory(val labelPt: String) {
    MOUNTAIN_RANGE("Cordilheira / Montanhas"),
    PLATEAU_SHIELD("Planalto / Escudo"),
    PLAIN_BASIN("Planície / Bacia"),
    DEPRESSION("Depressão"),
    VOLCANIC_ARC("Arco Vulcânico"),
    COASTAL_DELTA("Delta / Litoral"),
    GLACIAL_POLAR("Manto Glacial / Polar")
}

enum class ReliefDataConfidence(val badgePt: String) {
    CURATED_REGIONAL("Atlas Curado + Modelo ORBE"),
    MACRO_MODEL_DERIVED("Modelo Hipsométrico ORBE")
}

data class GlobalLandform(
    val id: String,
    val name: String,
    val category: LandformCategory,
    val countryIds: Set<String>,
    val lon1: Float,
    val lat1: Float,
    val lon2: Float,
    val lat2: Float,
    val widthDeg: Float,
    val maxElevationMeters: Int?,
    val highestPeakName: String?,
    val orientation: String,
    val continuityNote: String,
    val sourceAttribution: String
)

data class PhysicalSubregion(
    val name: String,
    val relativeLocation: String,
    val dominantForm: LandformCategory,
    val elevationBandLabel: String,
    val description: String,
    val visualNote: String
)

data class AltitudeBandShare(
    val label: String,
    val percentage: Float
)

data class CountryReliefProfile(
    val countryId: String,
    val displayName: String,
    val confidence: ReliefDataConfidence,
    val dataSource: String,
    val coordinateSystem: String = "WGS84 · Fronteiras Natural Earth 1:110m",
    val minElevationMeters: Int,
    val meanElevationMeters: Int,
    val maxElevationMeters: Int,
    val highestPointLabel: String?,
    val altitudeBands: List<AltitudeBandShare>,
    val plainsPct: Int,
    val plateausPct: Int,
    val mountainsPct: Int,
    val glacialPct: Int,
    val subregions: List<PhysicalSubregion>,
    val linkedLandforms: List<GlobalLandform>,
    val limitationsNote: String
)

data class ReliefAtlasCoverageReport(
    val totalCountries: Int,
    val curatedRegionalCount: Int,
    val macroModelDerivedCount: Int,
    val missingCountryIds: List<String>
)

object ReliefAltitudeBands {
    val LABELS = listOf(
        "< 0 m",
        "0–200 m",
        "200–500 m",
        "500–1000 m",
        "1000–2000 m",
        "2000–3000 m",
        "> 3000 m"
    )

    fun bandIndex(meters: Int): Int = when {
        meters < 0 -> 0
        meters < 200 -> 1
        meters < 500 -> 2
        meters < 1000 -> 3
        meters < 2000 -> 4
        meters < 3000 -> 5
        else -> 6
    }
}
