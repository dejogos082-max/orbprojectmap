package com.example.geo

import com.example.graphics.WorldTextureBaker
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sqrt

/**
 * Etapa 2.5 — Builds honest physical relief profiles for 100% of countries in WorldMapDocument
 * by combining curated regional syntheses with real polygon-sampled elevation statistics from
 * ORBE's unified macro relief model (WorldTextureBaker.sampleModelElevationMeters).
 */
class ReliefAtlasRepository {

    @Volatile
    private var profilesById: Map<String, CountryReliefProfile> = emptyMap()

    @Volatile
    private var coverageReport: ReliefAtlasCoverageReport = ReliefAtlasCoverageReport(
        totalCountries = 0,
        curatedRegionalCount = 0,
        macroModelDerivedCount = 0,
        missingCountryIds = emptyList()
    )

    fun buildForDocument(doc: WorldMapDocument): ReliefAtlasCoverageReport {
        val built = LinkedHashMap<String, CountryReliefProfile>(doc.countries.size)
        var curatedCount = 0
        var derivedCount = 0

        for (country in doc.countries) {
            val profile = buildCountryProfile(doc, country)
            built[country.id] = profile
            if (profile.confidence == ReliefDataConfidence.CURATED_REGIONAL) {
                curatedCount++
            } else {
                derivedCount++
            }
        }

        val missing = doc.countries
            .map { it.id }
            .filter { !built.containsKey(it) }

        val report = ReliefAtlasCoverageReport(
            totalCountries = doc.countries.size,
            curatedRegionalCount = curatedCount,
            macroModelDerivedCount = derivedCount,
            missingCountryIds = missing
        )
        profilesById = built
        coverageReport = report
        return report
    }

    fun getProfile(countryId: String): CountryReliefProfile? = profilesById[countryId]

    fun getCoverageReport(): ReliefAtlasCoverageReport = coverageReport

    private fun buildCountryProfile(doc: WorldMapDocument, country: Country): CountryReliefProfile {
        val samples = sampleCountryElevations(doc, country)
        val bandCounts = IntArray(ReliefAltitudeBands.LABELS.size)
        var minSample = Int.MAX_VALUE
        var maxSample = Int.MIN_VALUE
        var sumSample = 0L

        for (m in samples) {
            bandCounts[ReliefAltitudeBands.bandIndex(m)]++
            if (m < minSample) minSample = m
            if (m > maxSample) maxSample = m
            sumSample += m
        }

        val totalSamples = samples.size.coerceAtLeast(1)
        val meanSample = (sumSample / totalSamples).toInt()
        if (minSample == Int.MAX_VALUE) minSample = 0
        if (maxSample == Int.MIN_VALUE) maxSample = meanSample

        val bands = normalizeBands(bandCounts, totalSamples)

        // Coarse landform group percentages from the 7 hypsometric bands
        val rawPlains = (bands[0].percentage + bands[1].percentage).roundToInt()
        val rawPlateaus = (bands[2].percentage + bands[3].percentage).roundToInt()
        val rawMountains = (bands[4].percentage + bands[5].percentage + bands[6].percentage).roundToInt()
        val isPolar = country.id == "ATA" || country.id == "GRL"
        val glacialPct = when {
            country.id == "ATA" -> 98
            country.id == "GRL" -> 81
            abs(country.lat) > 66f -> 18
            bands[6].percentage >= 15f -> 8
            else -> 0
        }
        val (plainsPct, plateausPct, mountainsPct) = normalizeTriplet(rawPlains, rawPlateaus, rawMountains)

        val linkedLandforms = findLinkedLandforms(doc, country)
        val curated = ReliefAtlasCatalog.CURATED_COUNTRIES[country.id]

        return if (curated != null) {
            CountryReliefProfile(
                countryId = country.id,
                displayName = country.name,
                confidence = ReliefDataConfidence.CURATED_REGIONAL,
                dataSource = ReliefAtlasCatalog.SOURCE_CURATED,
                minElevationMeters = curated.minM,
                meanElevationMeters = curated.meanM,
                maxElevationMeters = curated.maxM,
                highestPointLabel = curated.highestPointLabel,
                altitudeBands = bands,
                plainsPct = plainsPct,
                plateausPct = plateausPct,
                mountainsPct = mountainsPct,
                glacialPct = glacialPct,
                subregions = curated.subregions,
                linkedLandforms = linkedLandforms,
                limitationsNote = "${curated.note} As faixas percentuais derivam da amostragem do modelo macro de relevo ORBE sobre a geometria Natural Earth 1:110m."
            )
        } else {
            val synthesizedSubregions = synthesizeSubregions(country, meanSample, maxSample, linkedLandforms, isPolar)
            CountryReliefProfile(
                countryId = country.id,
                displayName = country.name,
                confidence = ReliefDataConfidence.MACRO_MODEL_DERIVED,
                dataSource = ReliefAtlasCatalog.SOURCE_MACRO,
                minElevationMeters = minSample,
                meanElevationMeters = meanSample,
                maxElevationMeters = maxSample,
                highestPointLabel = linkedLandforms.firstOrNull { it.highestPeakName != null }?.let {
                    "${it.highestPeakName} (sistema regional)"
                },
                altitudeBands = bands,
                plainsPct = plainsPct,
                plateausPct = plateausPct,
                mountainsPct = mountainsPct,
                glacialPct = glacialPct,
                subregions = synthesizedSubregions,
                linkedLandforms = linkedLandforms,
                limitationsNote = "Perfil derivado automaticamente do modelo macro de relevo ORBE sobre fronteiras Natural Earth 1:110m (escala continental). Detalhes locais finos dependem de DEM regional de alta resolução."
            )
        }
    }

    /**
     * Samples up to ~64 interior points across the country's actual polygon parts so altitude
     * statistics reflect the real territory shape rather than empty ocean inside its bounding box.
     */
    private fun sampleCountryElevations(doc: WorldMapDocument, country: Country): IntArray {
        val collected = ArrayList<Int>(48)

        // Always sample the country's visual label anchor (guaranteed interior point)
        val (anchorLon, anchorLat) = GeoMath.invert(doc.k, doc.dx, doc.dy, country.labelX, country.labelY)
        collected.add(WorldTextureBaker.sampleModelElevationMeters(anchorLon, anchorLat))

        // Sample interior grid over the largest polygon parts
        val topParts = country.parts.sortedByDescending { it.area }.take(3)
        for (part in topParts) {
            val box = part.bbox
            if (box.width <= 0.001f || box.height <= 0.001f) continue
            val cols = if (topParts.size == 1) 8 else 6
            val rows = if (topParts.size == 1) 8 else 5
            for (r in 0 until rows) {
                val wy = box.top + ((r + 0.5f) / rows) * box.height
                for (c in 0 until cols) {
                    val wx = box.left + ((c + 0.5f) / cols) * box.width
                    if (GeoMath.pointInPart(wx, wy, country.rings, part.ringIndices)) {
                        val (lon, lat) = GeoMath.invert(doc.k, doc.dx, doc.dy, wx, wy)
                        collected.add(WorldTextureBaker.sampleModelElevationMeters(lon, lat))
                    }
                }
            }
        }
        return collected.toIntArray()
    }

    private fun findLinkedLandforms(doc: WorldMapDocument, country: Country): List<GlobalLandform> {
        val (anchorLon, anchorLat) = GeoMath.invert(doc.k, doc.dx, doc.dy, country.labelX, country.labelY)
        val result = ArrayList<GlobalLandform>()
        for (lf in ReliefAtlasCatalog.GLOBAL_LANDFORMS) {
            if (country.id in lf.countryIds) {
                result.add(lf)
            } else {
                val dist = pointToSegmentDist(anchorLon, anchorLat, lf.lon1, lf.lat1, lf.lon2, lf.lat2)
                if (dist <= lf.widthDeg * 0.85f) {
                    result.add(lf)
                }
            }
        }
        return result.distinctBy { it.id }.take(5)
    }

    private fun synthesizeSubregions(
        country: Country,
        meanM: Int,
        maxM: Int,
        linkedLandforms: List<GlobalLandform>,
        isPolar: Boolean
    ): List<PhysicalSubregion> {
        val list = ArrayList<PhysicalSubregion>(3)
        for (lf in linkedLandforms.take(2)) {
            list.add(
                PhysicalSubregion(
                    name = lf.name,
                    relativeLocation = lf.orientation,
                    dominantForm = lf.category,
                    elevationBandLabel = lf.maxElevationMeters?.let { "até ${formatMeters(it)}" } ?: "Macroestrutura regional",
                    description = lf.continuityNote,
                    visualNote = "Continuidade transfronteiriça preservada no relevo global."
                )
            )
        }
        val dominantCat = when {
            isPolar -> LandformCategory.GLACIAL_POLAR
            maxM >= 1800 -> LandformCategory.MOUNTAIN_RANGE
            meanM >= 450 -> LandformCategory.PLATEAU_SHIELD
            else -> LandformCategory.PLAIN_BASIN
        }
        val desc = when (dominantCat) {
            LandformCategory.GLACIAL_POLAR -> "Domínio polar e glacial com cobertura criosférica predominante."
            LandformCategory.MOUNTAIN_RANGE -> "Relevo acidentado com elevações expressivas e encostas de maior declividade."
            LandformCategory.PLATEAU_SHIELD -> "Predomínio de planaltos, colinas e superfícies cristalinas ou sedimentares elevadas."
            else -> "Predomínio de terras baixas, bacias sedimentares ou planícies costeiras."
        }
        list.add(
            PhysicalSubregion(
                name = "Síntese Territorial (${country.continent.ifEmpty { "Regional" }})",
                relativeLocation = "Território nacional",
                dominantForm = dominantCat,
                elevationBandLabel = "Média estimada ~${formatMeters(meanM)}",
                description = desc,
                visualNote = "Alinhado ao sombreamento direcional e bioma exibidos no mapa."
            )
        )
        return list
    }

    private fun normalizeBands(counts: IntArray, total: Int): List<AltitudeBandShare> {
        val pcts = FloatArray(counts.size) { i -> (counts[i] * 100f) / total }
        val sum = pcts.sum()
        if (sum > 0f) {
            val scale = 100f / sum
            for (i in pcts.indices) pcts[i] *= scale
        }
        return ReliefAltitudeBands.LABELS.mapIndexed { i, label ->
            AltitudeBandShare(label = label, percentage = (pcts[i] * 10f).roundToInt() / 10f)
        }
    }

    private fun normalizeTriplet(a: Int, b: Int, c: Int): Triple<Int, Int, Int> {
        val sum = a + b + c
        if (sum <= 0) return Triple(100, 0, 0)
        val na = ((a * 100f) / sum).roundToInt()
        val nb = ((b * 100f) / sum).roundToInt()
        val nc = (100 - na - nb).coerceAtLeast(0)
        return Triple(na, nb, nc)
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

    private fun formatMeters(m: Int): String {
        val absM = abs(m)
        val formatted = if (absM >= 1000) {
            "${absM / 1000}.${(absM % 1000).toString().padStart(3, '0')} m"
        } else {
            "$absM m"
        }
        return if (m < 0) "-$formatted" else formatted
    }
}
