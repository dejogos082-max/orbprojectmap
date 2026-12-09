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

            var labelPart = mainPart
            val (lx, ly) = run {
                val candidate = if (!labelLon.isNaN() && !labelLat.isNaN()) {
                    val (px, py) = GeoMath.project(labelLon, labelLat, k, dx, dy)
                    if (focusBbox.contains(px, py) && GeoMath.pointInPart(px, py, rings, mainPart.ringIndices)) {
                        px to py
                    } else {
                        null
                    }
                } else {
                    null
                }
                when {
                    candidate != null -> candidate
                    GeoMath.pointInPart(focusBbox.centerX, focusBbox.centerY, rings, mainPart.ringIndices) ->
                        focusBbox.centerX to focusBbox.centerY
                    else -> {
                        GeoMath.findInteriorPoint(rings, mainPart)
                            ?: run {
                                var found: Pair<Float, Float>? = null
                                for (part in parts.sortedByDescending { it.area }) {
                                    val pt = GeoMath.findInteriorPoint(rings, part)
                                    if (pt != null) {
                                        labelPart = part
                                        found = pt
                                        break
                                    }
                                }
                                found ?: (focusBbox.centerX to focusBbox.centerY)
                            }
                    }
                }
            }

            val chord = GeoMath.horizontalChordAt(lx, ly, rings, labelPart.ringIndices)
            val fitw = if (chord > 4f) chord else labelPart.bbox.width * 0.72f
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
     * Extracts ONLY inland international borders (segments shared with or adjacent to another
     * country's boundary) into a 4x2 spatial grid of merged Path objects, excluding ocean
     * coastlines/beaches so beaches blend seamlessly into turquoise shallow water without a
     * dark outline. Active country selection still uses country.strokePath for full highlighting.
     */
    private fun buildSpatialBorderTiles(countries: List<Country>): List<BorderTile> {
        val cols = 4
        val rows = 2
        val tileW = GeoMath.WORLD_W / cols
        val tileH = GeoMath.WORLD_H / rows
        val paths = Array(cols * rows) { Path() }
        val bounds = Array(cols * rows) {
            floatArrayOf(
                Float.POSITIVE_INFINITY,
                Float.POSITIVE_INFINITY,
                Float.NEGATIVE_INFINITY,
                Float.NEGATIVE_INFINITY
            )
        }
        val hasContent = BooleanArray(cols * rows)

        fun packVertex(x: Float, y: Float): Long {
            val qx = (x * 4f + 0.5f).toInt().toLong() and 0xFFFFFFFFL
            val qy = (y * 4f + 0.5f).toInt().toLong() and 0xFFFFFFFFL
            return (qx shl 32) or qy
        }

        // Map undirected quantized segment -> first country index (-2 means shared by >= 2 countries)
        val edgeOwner = HashMap<Long, Int>(16384)
        fun edgeKey(a: Long, b: Long): Long {
            val lo = if (a <= b) a else b
            val hi = if (a <= b) b else a
            return lo * 31L + hi * 1315423911L
        }

        for (cIdx in countries.indices) {
            val rings = countries[cIdx].rings
            for (rIdx in rings.indices) {
                val ring = rings[rIdx]
                val count = ring.size / 2
                if (count < 3) continue
                var prevV = packVertex(ring[(count - 1) * 2], ring[(count - 1) * 2 + 1])
                for (i in 0 until count) {
                    val curV = packVertex(ring[i * 2], ring[i * 2 + 1])
                    if (curV != prevV) {
                        val key = edgeKey(prevV, curV)
                        val existing = edgeOwner[key]
                        if (existing == null) {
                            edgeOwner[key] = cIdx
                        } else if (existing != cIdx) {
                            edgeOwner[key] = -2
                        }
                    }
                    prevV = curV
                }
            }
        }

        // Precompute neighbor candidates per country using slightly padded bounding boxes
        val tolWorld = 1.65f
        val tolSq = tolWorld * tolWorld
        val neighborsByCountry = Array(countries.size) { cIdx ->
            val a = countries[cIdx].bbox
            val list = ArrayList<Int>(8)
            for (oIdx in countries.indices) {
                if (oIdx == cIdx) continue
                val b = countries[oIdx].bbox
                if (a.left - tolWorld <= b.right &&
                    a.right + tolWorld >= b.left &&
                    a.top - tolWorld <= b.bottom &&
                    a.bottom + tolWorld >= b.top
                ) {
                    list.add(oIdx)
                }
            }
            list
        }

        fun distPointToSegSq(px: Float, py: Float, x1: Float, y1: Float, x2: Float, y2: Float): Float {
            val dx = x2 - x1
            val dy = y2 - y1
            val lenSq = dx * dx + dy * dy
            if (lenSq <= 1e-6f) {
                val ex = px - x1
                val ey = py - y1
                return ex * ex + ey * ey
            }
            val t = (((px - x1) * dx + (py - y1) * dy) / lenSq).coerceIn(0f, 1f)
            val cx = x1 + t * dx
            val cy = y1 + t * dy
            val ex = px - cx
            val ey = py - cy
            return ex * ex + ey * ey
        }

        fun isNearNeighborBoundary(cIdx: Int, mx: Float, my: Float): Boolean {
            val neighbors = neighborsByCountry[cIdx]
            for (ni in neighbors.indices) {
                val other = countries[neighbors[ni]]
                for (part in other.parts) {
                    val pb = part.bbox
                    if (mx < pb.left - tolWorld || mx > pb.right + tolWorld ||
                        my < pb.top - tolWorld || my > pb.bottom + tolWorld
                    ) continue
                    for (ri in part.ringIndices) {
                        val ring = other.rings[ri]
                        val count = ring.size / 2
                        if (count < 3) continue
                        var x1 = ring[(count - 1) * 2]
                        var y1 = ring[(count - 1) * 2 + 1]
                        for (i in 0 until count) {
                            val x2 = ring[i * 2]
                            val y2 = ring[i * 2 + 1]
                            if (distPointToSegSq(mx, my, x1, y1, x2, y2) <= tolSq) {
                                return true
                            }
                            x1 = x2
                            y1 = y2
                        }
                    }
                }
            }
            return false
        }

        val emittedExact = HashSet<Long>(8192)
        for (cIdx in countries.indices) {
            val country = countries[cIdx]
            if (neighborsByCountry[cIdx].isEmpty()) continue
            for (part in country.parts) {
                val col = (part.bbox.centerX / tileW).toInt().coerceIn(0, cols - 1)
                val row = (part.bbox.centerY / tileH).toInt().coerceIn(0, rows - 1)
                val idx = row * cols + col
                val targetPath = paths[idx]
                val b = bounds[idx]

                for (ringIndex in part.ringIndices) {
                    val ring = country.rings[ringIndex]
                    val count = ring.size / 2
                    if (count < 3) continue

                    var inRun = false
                    var x1 = ring[(count - 1) * 2]
                    var y1 = ring[(count - 1) * 2 + 1]
                    var v1 = packVertex(x1, y1)
                    for (i in 0 until count) {
                        val x2 = ring[i * 2]
                        val y2 = ring[i * 2 + 1]
                        val v2 = packVertex(x2, y2)
                        val key = edgeKey(v1, v2)
                        val isExactShared = (v1 != v2) && (edgeOwner[key] == -2)
                        val shouldEmit = if (isExactShared) {
                            emittedExact.add(key)
                        } else {
                            val mx = (x1 + x2) * 0.5f
                            val my = (y1 + y2) * 0.5f
                            isNearNeighborBoundary(cIdx, mx, my)
                        }

                        if (shouldEmit) {
                            if (!inRun) {
                                targetPath.moveTo(x1, y1)
                                inRun = true
                            }
                            targetPath.lineTo(x2, y2)
                            if (x1 < b[0]) b[0] = x1
                            if (y1 < b[1]) b[1] = y1
                            if (x1 > b[2]) b[2] = x1
                            if (y1 > b[3]) b[3] = y1
                            if (x2 < b[0]) b[0] = x2
                            if (y2 < b[1]) b[1] = y2
                            if (x2 > b[2]) b[2] = x2
                            if (y2 > b[3]) b[3] = y2
                            hasContent[idx] = true
                        } else {
                            inRun = false
                        }

                        x1 = x2
                        y1 = y2
                        v1 = v2
                    }
                }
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
