package com.example.geo

import android.graphics.Path
import org.json.JSONArray
import org.json.JSONObject
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/**
 * Parses Natural Earth GeoJSON (e.g. ne_110m_admin_0_countries.geojson) into ORBE's
 * projected WorldMapDocument using exact naturalEarth1 math and dateline splitting.
 */
object GeoJsonParser {

    fun parseNaturalEarthGeoJson(jsonText: String, isFullDataset: Boolean): WorldMapDocument {
        val root = JSONObject(jsonText)
        val features = root.optJSONArray("features") ?: JSONArray()

        val k = GeoMath.DEFAULT_K.toDouble()
        val dx = GeoMath.DEFAULT_DX.toDouble()
        val dy = GeoMath.DEFAULT_DY.toDouble()

        val measurePaint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
            textSize = 100f
            typeface = android.graphics.Typeface.create(android.graphics.Typeface.SANS_SERIF, android.graphics.Typeface.NORMAL)
        }

        val countries = ArrayList<Country>(features.length())

        for (fi in 0 until features.length()) {
            val feature = features.optJSONObject(fi) ?: continue
            val props = feature.optJSONObject("properties") ?: JSONObject()
            val geom = feature.optJSONObject("geometry") ?: continue
            val geomType = geom.optString("type")
            if (geomType != "Polygon" && geomType != "MultiPolygon") continue
            val coordsArr = geom.optJSONArray("coordinates") ?: continue

            val adm0 = props.optString("ADM0_A3", "")
            val iso3 = props.optString("ISO_A3", "")
            val id = when {
                adm0.isNotEmpty() && adm0 != "-99" -> adm0
                iso3.isNotEmpty() && iso3 != "-99" -> iso3
                else -> "C$fi"
            }

            val rawIso2 = props.optString("ISO_A2", "")
            val iso2 = when {
                rawIso2.isNotEmpty() && rawIso2 != "-99" -> rawIso2
                else -> NaturalEarthMeta.ISO2_FIX[id] ?: ""
            }

            val rawNamePt = props.optString("NAME_PT", "")
                .ifEmpty { props.optString("NAME", "") }
                .ifEmpty { props.optString("ADMIN", id) }
            val namePt = NaturalEarthMeta.PT_BR_NAME_FIX[rawNamePt] ?: rawNamePt
            val nameEn = props.optString("NAME_EN", "")
                .ifEmpty { props.optString("ADMIN", namePt) }
            val rawCont = props.optString("CONTINENT", "")
            val continent = NaturalEarthMeta.CONTINENT_PT[rawCont] ?: rawCont
            val pop = max(0L, props.optDouble("POP_EST", 0.0).toLong())
            val extra = NaturalEarthMeta.EXTRA_BY_ID[id]
            val capital = props.optString("CAPITAL_PT", "").ifEmpty { extra?.capital ?: "" }
            val areaKm = props.optLong("AREA_KM", 0L).let { if (it > 0L) it else (extra?.areaKm ?: 0L) }
            val rank = props.optInt("LABELRANK", 6)

            val rings = ArrayList<FloatArray>()
            val parts = ArrayList<CountryPart>()
            val fillPath = Path().apply { fillType = Path.FillType.EVEN_ODD }
            val strokePath = Path()

            val polygonCount = if (geomType == "Polygon") 1 else coordsArr.length()
            for (pi in 0 until polygonCount) {
                val poly = if (geomType == "Polygon") coordsArr else coordsArr.optJSONArray(pi) ?: continue
                val partRingIndices = ArrayList<Int>(poly.length())

                for (ri in 0 until poly.length()) {
                    val ringJson = poly.optJSONArray(ri) ?: continue
                    val cleaned = cleanLonLat(ringJson)
                    if (cleaned.size < 3) continue
                    val pieces = splitDateline(cleaned)

                    for (piece in pieces) {
                        val projected = projectAndDedup(piece, k, dx, dy)
                        if (projected.size < 6) continue
                        val ringIndex = rings.size
                        rings.add(projected)
                        partRingIndices.add(ringIndex)

                        appendRingToPath(fillPath, projected)
                        appendRingToPath(strokePath, projected)
                    }
                }

                if (partRingIndices.isEmpty()) continue
                val outerArea = GeoMath.shoelaceArea(rings[partRingIndices[0]])
                if (outerArea < 0.05f) continue
                val indicesArr = partRingIndices.toIntArray()
                val partBox = bboxOf(rings, indicesArr)
                parts.add(CountryPart(indicesArr, outerArea, partBox))
            }

            if (parts.isEmpty()) continue

            var minX = Float.POSITIVE_INFINITY
            var minY = Float.POSITIVE_INFINITY
            var maxX = Float.NEGATIVE_INFINITY
            var maxY = Float.NEGATIVE_INFINITY
            var totalArea = 0f
            var mainPart = parts[0]

            for (part in parts) {
                totalArea += part.area
                if (part.area > mainPart.area) mainPart = part
                minX = min(minX, part.bbox.left)
                minY = min(minY, part.bbox.top)
                maxX = max(maxX, part.bbox.right)
                maxY = max(maxY, part.bbox.bottom)
            }

            val fullBbox = WorldRect(minX, minY, maxX, maxY)
            val focusBbox = mainPart.bbox

            val labelLon = props.optDouble("LABEL_X", Double.NaN)
            val labelLat = props.optDouble("LABEL_Y", Double.NaN)
            val lat = if (!labelLat.isNaN()) {
                labelLat.toFloat()
            } else {
                GeoMath.invert(GeoMath.DEFAULT_K, GeoMath.DEFAULT_DX, GeoMath.DEFAULT_DY, focusBbox.centerX, focusBbox.centerY).second
            }

            val (lx, ly) = if (!labelLon.isNaN() && !labelLat.isNaN()) {
                val (px, py) = GeoMath.project(labelLon, labelLat, k, dx, dy)
                if (focusBbox.contains(px, py)) px to py else focusBbox.centerX to focusBbox.centerY
            } else {
                focusBbox.centerX to focusBbox.centerY
            }

            val chord = GeoMath.horizontalChordAt(lx, ly, rings, mainPart.ringIndices)
            val fitw = if (chord > 4f) chord else focusBbox.width * 0.72f
            val unitWidth = (measurePaint.measureText(namePt) / 100f).coerceAtLeast(0.1f)

            val verifiedCapital = CapitalCoordinatesCatalog.lookupCapital(id, capital)?.let { entry ->
                CapitalCoordinatesCatalog.projectAndValidate(
                    entry = entry,
                    countryRings = rings,
                    countryParts = parts,
                    countryBbox = fullBbox,
                    k = k,
                    dx = dx,
                    dy = dy
                )
            }

            countries.add(
                Country(
                    id = id,
                    iso2 = iso2,
                    name = namePt,
                    en = nameEn,
                    continent = continent,
                    pop = pop,
                    areaKm = areaKm,
                    capital = capital,
                    lat = lat,
                    rank = rank,
                    area = totalArea,
                    bbox = fullBbox,
                    focusBbox = focusBbox,
                    labelX = lx,
                    labelY = ly,
                    fitw = fitw,
                    labelUnitWidth = unitWidth,
                    rings = rings,
                    parts = parts,
                    baseColor = GeoMath.landColor(id, lat, hot = false, selected = false),
                    selectedColor = GeoMath.landColor(id, lat, hot = false, selected = true),
                    hoverColor = GeoMath.landColor(id, lat, hot = true, selected = false),
                    fillPath = fillPath,
                    strokePath = strokePath,
                    capitalCoord = verifiedCapital
                )
            )
        }

        val urbanCenters = ArrayList<ProjectedUrbanCenter>(countries.size + 32)
        for (c in countries) {
            c.capitalCoord?.let { urbanCenters.add(it) }
            val secondary = CapitalCoordinatesCatalog.lookupSecondaryMetros(c.id)
            for (metro in secondary) {
                CapitalCoordinatesCatalog.projectAndValidate(
                    entry = metro,
                    countryRings = c.rings,
                    countryParts = c.parts,
                    countryBbox = c.bbox,
                    k = k,
                    dx = dx,
                    dy = dy
                )?.let { urbanCenters.add(it) }
            }
        }

        val labelsByArea = countries.sortedByDescending { it.area }
        val borderTiles = buildSpatialBorderTiles(countries)
        val allLandPath = Path().apply {
            fillType = Path.FillType.WINDING
            for (c in countries) {
                addPath(c.fillPath)
            }
        }
        val catalog = countries.map { c ->
            CatalogRow(
                id = c.id,
                name = c.name,
                en = c.en,
                iso2 = c.iso2,
                continent = c.continent,
                fold = GeoMath.fold("${c.name} ${c.en} ${c.id} ${c.iso2}")
            )
        }.sortedBy { it.name.lowercase() }

        return WorldMapDocument(
            width = GeoMath.WORLD_W,
            height = GeoMath.WORLD_H,
            k = GeoMath.DEFAULT_K,
            dx = GeoMath.DEFAULT_DX,
            dy = GeoMath.DEFAULT_DY,
            countries = countries,
            labelsByArea = labelsByArea,
            borderTiles = borderTiles,
            allLandPath = allLandPath,
            catalog = catalog,
            isFullNaturalEarth = isFullDataset,
            urbanCenters = urbanCenters
        )
    }

    /**
     * Groups all country polygon rings into a 4x2 spatial grid of merged Path objects
     * based on each part's centroid so shared borders stay 100% intact with zero vertex
     * simplification while cutting per-frame stroke draw calls from ~177 down to 1..8.
     */
    private fun buildSpatialBorderTiles(countries: List<Country>): List<BorderTile> {
        val cols = 4
        val rows = 2
        val tileW = GeoMath.WORLD_W / cols
        val tileH = GeoMath.WORLD_H / rows
        val paths = Array(cols * rows) { Path() }
        val bounds = Array(cols * rows) { floatArrayOf(Float.POSITIVE_INFINITY, Float.POSITIVE_INFINITY, Float.NEGATIVE_INFINITY, Float.NEGATIVE_INFINITY) }
        val hasContent = BooleanArray(cols * rows)

        for (country in countries) {
            for (part in country.parts) {
                val col = (part.bbox.centerX / tileW).toInt().coerceIn(0, cols - 1)
                val row = (part.bbox.centerY / tileH).toInt().coerceIn(0, rows - 1)
                val idx = row * cols + col
                val targetPath = paths[idx]
                for (ringIndex in part.ringIndices) {
                    appendRingToPath(targetPath, country.rings[ringIndex])
                }
                val b = bounds[idx]
                if (part.bbox.left < b[0]) b[0] = part.bbox.left
                if (part.bbox.top < b[1]) b[1] = part.bbox.top
                if (part.bbox.right > b[2]) b[2] = part.bbox.right
                if (part.bbox.bottom > b[3]) b[3] = part.bbox.bottom
                hasContent[idx] = true
            }
        }

        val tiles = ArrayList<BorderTile>(cols * rows)
        for (i in paths.indices) {
            if (!hasContent[i]) continue
            val b = bounds[i]
            tiles.add(BorderTile(WorldRect(b[0], b[1], b[2], b[3]), paths[i]))
        }
        return tiles
    }

    private fun cleanLonLat(ringJson: JSONArray): List<Pair<Double, Double>> {
        val out = ArrayList<Pair<Double, Double>>(ringJson.length())
        for (i in 0 until ringJson.length()) {
            val pt = ringJson.optJSONArray(i) ?: continue
            if (pt.length() < 2) continue
            val lon = pt.optDouble(0, Double.NaN)
            val lat = pt.optDouble(1, Double.NaN)
            if (!lon.isFinite() || !lat.isFinite()) continue
            if (lat < -90.0 || lat > 90.0 || lon < -180.0 || lon > 180.0) continue
            if (out.isNotEmpty()) {
                val prev = out[out.size - 1]
                if (abs(prev.first - lon) < 1e-8 && abs(prev.second - lat) < 1e-8) continue
            }
            out.add(lon to lat)
        }
        if (out.size > 1) {
            val first = out[0]
            val last = out[out.size - 1]
            if (abs(first.first - last.first) < 1e-8 && abs(first.second - last.second) < 1e-8) {
                out.removeAt(out.size - 1)
            }
        }
        return out
    }

    /** Port of splitDateline from tools/build_map_data.mjs */
    private fun splitDateline(ring: List<Pair<Double, Double>>): List<List<Pair<Double, Double>>> {
        var jump = false
        for (i in 1 until ring.size) {
            if (abs(ring[i].first - ring[i - 1].first) > 180.0) {
                jump = true
                break
            }
        }
        if (!jump) return listOf(ring)

        val parts = ArrayList<List<Pair<Double, Double>>>()
        var cur = ArrayList<Pair<Double, Double>>()
        cur.add(ring[0])
        for (i in 1 until ring.size) {
            val a = ring[i - 1]
            val b = ring[i]
            val d = b.first - a.first
            if (d > 180.0 || d < -180.0) {
                val edgeA = if (a.first > 0.0) 180.0 else -180.0
                val edgeB = if (b.first > 0.0) 180.0 else -180.0
                val span = if (d > 0.0) d - 360.0 else d + 360.0
                val t = if (span == 0.0) 0.0 else ((edgeA - a.first) / span).coerceIn(0.0, 1.0)
                val lat = a.second + (b.second - a.second) * t
                cur.add(edgeA to lat)
                if (cur.size >= 3) parts.add(cur)
                cur = ArrayList()
                cur.add(edgeB to lat)
                cur.add(b)
            } else {
                cur.add(b)
            }
        }
        if (cur.size >= 3) parts.add(cur)
        return if (parts.isEmpty()) listOf(ring) else parts
    }

    private fun projectAndDedup(
        piece: List<Pair<Double, Double>>,
        k: Double,
        dx: Double,
        dy: Double
    ): FloatArray {
        val raw = FloatArray(piece.size * 2)
        var n = 0
        for ((lon, lat) in piece) {
            val (px, py) = GeoMath.project(lon, lat, k, dx, dy)
            if (!px.isFinite() || !py.isFinite()) continue
            if (n > 0) {
                val prevX = raw[(n - 1) * 2]
                val prevY = raw[(n - 1) * 2 + 1]
                if (abs(prevX - px) < 0.05f && abs(prevY - py) < 0.05f) continue
            }
            raw[n * 2] = px
            raw[n * 2 + 1] = py
            n++
        }
        if (n > 2 && abs(raw[0] - raw[(n - 1) * 2]) < 0.05f && abs(raw[1] - raw[(n - 1) * 2 + 1]) < 0.05f) {
            n--
        }
        return raw.copyOf(n * 2)
    }

    private fun appendRingToPath(path: Path, ring: FloatArray) {
        val count = ring.size / 2
        if (count < 3) return
        path.moveTo(ring[0], ring[1])
        for (i in 1 until count) {
            path.lineTo(ring[i * 2], ring[i * 2 + 1])
        }
        path.close()
    }

    private fun bboxOf(rings: List<FloatArray>, indices: IntArray): WorldRect {
        var minX = Float.POSITIVE_INFINITY
        var minY = Float.POSITIVE_INFINITY
        var maxX = Float.NEGATIVE_INFINITY
        var maxY = Float.NEGATIVE_INFINITY
        for (idx in indices) {
            val ring = rings[idx]
            var i = 0
            while (i < ring.size) {
                val x = ring[i]
                val y = ring[i + 1]
                if (x < minX) minX = x
                if (y < minY) minY = y
                if (x > maxX) maxX = x
                if (y > maxY) maxY = y
                i += 2
            }
        }
        return WorldRect(minX, minY, maxX, maxY)
    }
}
