package com.example.geo

import androidx.compose.ui.graphics.Color
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min

/**
 * Port of ORBE's scripts/geo_math.gd and d3-geo naturalEarth1 projection.
 *
 * Rules preserved from original ORBE:
 * 1. First ring of a polygon is outer boundary; subsequent rings are holes (e.g. Lesotho in ZAF).
 * 2. Point-in-part uses even-odd parity across all rings of that part.
 * 3. When multiple parts contain a point, the part with smallest area wins (enclaves).
 */
object GeoMath {
    const val WORLD_W = 9600f
    const val WORLD_H = 5000f
    const val CELL = 180f

    // Exact d3-geo naturalEarth1 fitExtent([[48, 36], [9552, 4964]]) parameters
    const val DEFAULT_K = 1732.30f
    const val DEFAULT_DX = 4800f
    const val DEFAULT_DY = 2500f

    val BORDER_NORMAL = Color(0.91f, 0.941f, 0.918f, 0.62f)
    val BORDER_STRONG = Color(0.878f, 0.694f, 0.353f, 0.95f)
    val SELECTED_TINT = Color(0.878f, 0.694f, 0.353f, 1f)

    private val DESERT = setOf(
        "DZA", "LBY", "EGY", "SAU", "NER", "MLI",
        "MRT", "TCD", "SDN", "SAH", "OMN", "YEM",
        "JOR", "IRQ", "KWT", "QAT", "ARE", "BHR",
        "DJI", "ERI", "TKM", "UZB", "NAM", "SOM",
        "SOL", "AFG", "IRN", "SYR"
    )

    private const val FOLD_FROM = "áàâãäåéèêëíìîïóòôõöúùûüçñýÿ"
    private const val FOLD_TO = "aaaaaaeeeeiiiiooooouuuucnyy"

    /** Forward d3-geo naturalEarth1 projection from (lon, lat) in degrees to world (px, py). */
    fun project(
        lonDeg: Double,
        latDeg: Double,
        k: Double = DEFAULT_K.toDouble(),
        dx: Double = DEFAULT_DX.toDouble(),
        dy: Double = DEFAULT_DY.toDouble()
    ): Pair<Float, Float> {
        val lambda = lonDeg * PI / 180.0
        val phi = latDeg.coerceIn(-90.0, 90.0) * PI / 180.0
        val phi2 = phi * phi
        val phi4 = phi2 * phi2
        val xProj = lambda * (0.8707 + phi2 * (-0.131979 + phi2 * (-0.013791 + phi2 * phi2 * phi2 * (0.003971 - 0.001529 * phi2))))
        val yProj = phi * (1.007226 + phi2 * (0.015085 + phi4 * (-0.044475 + 0.028874 * phi2 - 0.005916 * phi4)))
        val px = (dx + k * xProj).toFloat()
        val py = (dy - k * yProj).toFloat()
        return px to py
    }

    /** Exact inverse of d3-geo naturalEarth1 via Newton-Raphson (from geo_math.gd). */
    fun invert(k: Float, dx: Float, dy: Float, px: Float, py: Float): Pair<Float, Float> {
        val x = ((px - dx) / k).toDouble()
        val y = ((dy - py) / k).toDouble()
        var phi = y
        for (i in 0 until 25) {
            val phi2 = phi * phi
            val phi4 = phi2 * phi2
            val num = phi * (1.007226 + phi2 * (0.015085 + phi4 * (-0.044475 + 0.028874 * phi2 - 0.005916 * phi4))) - y
            val den = 1.007226 + phi2 * (0.015085 * 3.0 + phi4 * (-0.044475 * 7.0 + 0.028874 * 9.0 * phi2 - 0.005916 * 11.0 * phi4))
            val delta = num / den
            phi -= delta
            if (abs(delta) < 1e-12) break
        }
        val phi2 = phi * phi
        val lambda = x / (0.8707 + phi2 * (-0.131979 + phi2 * (-0.013791 + phi2 * phi2 * phi2 * (0.003971 - 0.001529 * phi2))))
        val lonDeg = (lambda * 180.0 / PI).toFloat()
        val latDeg = (phi * 180.0 / PI).toFloat()
        return lonDeg to latDeg
    }

    fun pointInRing(x: Float, y: Float, ring: FloatArray): Boolean {
        val count = ring.size / 2
        if (count < 3) return false
        var inside = false
        var j = count - 1
        for (i in 0 until count) {
            val xi = ring[i * 2]
            val yi = ring[i * 2 + 1]
            val xj = ring[j * 2]
            val yj = ring[j * 2 + 1]
            if ((yi > y) != (yj > y)) {
                if (x < (xj - xi) * (y - yi) / (yj - yi) + xi) {
                    inside = !inside
                }
            }
            j = i
        }
        return inside
    }

    fun pointInPart(x: Float, y: Float, rings: List<FloatArray>, ringIndices: IntArray): Boolean {
        var inside = false
        for (idx in ringIndices) {
            if (pointInRing(x, y, rings[idx])) {
                inside = !inside
            }
        }
        return inside
    }

    fun shoelaceArea(ring: FloatArray): Float {
        val count = ring.size / 2
        if (count < 3) return 0f
        var s = 0.0
        for (i in 0 until count) {
            val next = (i + 1) % count
            val ax = ring[i * 2].toDouble()
            val ay = ring[i * 2 + 1].toDouble()
            val bx = ring[next * 2].toDouble()
            val by = ring[next * 2 + 1].toDouble()
            s += ax * by - bx * ay
        }
        return (abs(s) * 0.5).toFloat()
    }

    /**
     * Computes horizontal chord width inside the polygon part passing through (cx, cy).
     * Used by label renderer to keep country names within country boundaries.
     */
    fun horizontalChordAt(cx: Float, cy: Float, rings: List<FloatArray>, ringIndices: IntArray): Float {
        val xs = ArrayList<Float>(16)
        for (idx in ringIndices) {
            val ring = rings[idx]
            val count = ring.size / 2
            if (count < 3) continue
            var j = count - 1
            for (i in 0 until count) {
                val xi = ring[i * 2]
                val yi = ring[i * 2 + 1]
                val xj = ring[j * 2]
                val yj = ring[j * 2 + 1]
                if ((yi > cy) != (yj > cy)) {
                    val ix = (xj - xi) * (cy - yi) / (yj - yi) + xi
                    xs.add(ix)
                }
                j = i
            }
        }
        if (xs.size < 2) return 0f
        xs.sort()
        var bestSpan = 0f
        var k = 0
        while (k + 1 < xs.size) {
            val left = xs[k]
            val right = xs[k + 1]
            if (cx in left..right) {
                return right - left
            }
            bestSpan = max(bestSpan, right - left)
            k += 2
        }
        return bestSpan
    }

    /**
     * Finds a guaranteed interior point (x, y) inside [part] by sampling scanlines across its
     * bounding box and returning the midpoint of the widest land chord strictly inside [part].
     * Prevents crescent/concave/archipelago landmasses (such as Luzon in PHL) from placing labels
     * or integrity probes over enclosed bays or ocean water.
     */
    fun findInteriorPoint(rings: List<FloatArray>, part: CountryPart): Pair<Float, Float>? {
        val box = part.bbox
        if (!box.left.isFinite() || !box.right.isFinite() || !box.top.isFinite() || !box.bottom.isFinite()) {
            return null
        }
        val width = box.right - box.left
        val height = box.bottom - box.top
        if (width <= 0f || height <= 0f) return null

        findWidestHorizontalMidpoint(rings, part, box, sampleCount = 16)?.let { return it }
        findWidestHorizontalMidpoint(rings, part, box, sampleCount = 64)?.let { return it }
        return findWidestVerticalMidpoint(rings, part, box, sampleCount = 32)
    }

    private fun findWidestHorizontalMidpoint(
        rings: List<FloatArray>,
        part: CountryPart,
        box: WorldRect,
        sampleCount: Int
    ): Pair<Float, Float>? {
        val height = box.bottom - box.top
        var bestX = Float.NaN
        var bestY = Float.NaN
        var bestSpan = -1f
        val xs = ArrayList<Float>(16)

        for (step in 0..sampleCount) {
            val y = if (step == 0) {
                box.centerY
            } else {
                box.top + height * (step.toFloat() / (sampleCount + 1).toFloat())
            }
            xs.clear()
            for (idx in part.ringIndices) {
                val ring = rings[idx]
                val count = ring.size / 2
                if (count < 3) continue
                var j = count - 1
                for (i in 0 until count) {
                    val xi = ring[i * 2]
                    val yi = ring[i * 2 + 1]
                    val xj = ring[j * 2]
                    val yj = ring[j * 2 + 1]
                    if ((yi > y) != (yj > y)) {
                        xs.add((xj - xi) * (y - yi) / (yj - yi) + xi)
                    }
                    j = i
                }
            }
            if (xs.size < 2) continue
            xs.sort()
            var k = 0
            while (k + 1 < xs.size) {
                val left = xs[k]
                val right = xs[k + 1]
                val span = right - left
                if (span > bestSpan) {
                    val mid = (left + right) * 0.5f
                    if (pointInPart(mid, y, rings, part.ringIndices)) {
                        bestSpan = span
                        bestX = mid
                        bestY = y
                    }
                }
                k += 2
            }
        }
        return if (bestSpan > 0f && bestX.isFinite() && bestY.isFinite()) bestX to bestY else null
    }

    private fun findWidestVerticalMidpoint(
        rings: List<FloatArray>,
        part: CountryPart,
        box: WorldRect,
        sampleCount: Int
    ): Pair<Float, Float>? {
        val width = box.right - box.left
        var bestX = Float.NaN
        var bestY = Float.NaN
        var bestSpan = -1f
        val ys = ArrayList<Float>(16)

        for (step in 0..sampleCount) {
            val x = if (step == 0) {
                box.centerX
            } else {
                box.left + width * (step.toFloat() / (sampleCount + 1).toFloat())
            }
            ys.clear()
            for (idx in part.ringIndices) {
                val ring = rings[idx]
                val count = ring.size / 2
                if (count < 3) continue
                var j = count - 1
                for (i in 0 until count) {
                    val xi = ring[i * 2]
                    val yi = ring[i * 2 + 1]
                    val xj = ring[j * 2]
                    val yj = ring[j * 2 + 1]
                    if ((xi > x) != (xj > x)) {
                        ys.add((yj - yi) * (x - xi) / (xj - xi) + yi)
                    }
                    j = i
                }
            }
            if (ys.size < 2) continue
            ys.sort()
            var k = 0
            while (k + 1 < ys.size) {
                val top = ys[k]
                val bottom = ys[k + 1]
                val span = bottom - top
                if (span > bestSpan) {
                    val mid = (top + bottom) * 0.5f
                    if (pointInPart(x, mid, rings, part.ringIndices)) {
                        bestSpan = span
                        bestX = x
                        bestY = mid
                    }
                }
                k += 2
            }
        }
        return if (bestSpan > 0f && bestX.isFinite() && bestY.isFinite()) bestX to bestY else null
    }

    fun shade(id: String): Int {
        var h = 0
        for (ch in id) {
            h = (h * 33 + ch.code) % 997
        }
        return (h % 17) - 8
    }

    private fun baseRgb(id: String, lat: Float): Triple<Float, Float, Float> {
        if (id == "ATA") return Triple(214f, 222f, 220f)
        if (id == "GRL") return Triple(176f, 196f, 190f)
        if (id == "AUS") return Triple(176f, 156f, 96f)
        if (id in DESERT) return Triple(196f, 164f, 104f)
        val pole = abs(lat)
        if (pole >= 62f) return Triple(168f, 184f, 168f)
        if (pole <= 12f) return Triple(74f, 122f, 64f)
        if (pole <= 28f) return Triple(108f, 142f, 72f)
        return Triple(122f, 150f, 84f)
    }

    fun landColor(id: String, lat: Float, hot: Boolean, selected: Boolean): Color {
        val (r0, g0, b0) = baseRgb(id, lat)
        val delta = shade(id).toFloat()
        var r = ((r0 + delta).coerceIn(0f, 255f)) / 255f
        var g = ((g0 + delta).coerceIn(0f, 255f)) / 255f
        var b = ((b0 + delta).coerceIn(0f, 255f)) / 255f
        if (selected) {
            r += (SELECTED_TINT.red - r) * 0.28f
            g += (SELECTED_TINT.green - g) * 0.28f
            b += (SELECTED_TINT.blue - b) * 0.28f
        } else if (hot) {
            r = min(1f, r + (1f - r) * 0.12f)
            g = min(1f, g + (1f - g) * 0.12f)
            b = min(1f, b + (1f - b) * 0.12f)
        }
        return Color(r, g, b, 1f)
    }

    fun fold(value: String): String {
        val lower = value.lowercase()
        val sb = StringBuilder(lower.length)
        for (ch in lower) {
            val at = FOLD_FROM.indexOf(ch)
            sb.append(if (at >= 0) FOLD_TO[at] else ch)
        }
        return sb.toString()
    }

    fun cellKey(x: Float, y: Float): Long {
        val cx = floor(x / CELL).toInt()
        val cy = floor(y / CELL).toInt()
        return packCellKey(cx, cy)
    }

    fun packCellKey(cx: Int, cy: Int): Long {
        return (cx.toLong() shl 32) or (cy.toLong() and 0xffffffffL)
    }

    fun formatPopulation(pop: Long): String {
        if (pop <= 0L) return "—"
        val n = pop.toDouble()
        return when {
            n >= 1.0e9 -> String.format(java.util.Locale.US, "%.1f bi", n / 1.0e9).replace(".", ",")
            n >= 1.0e6 -> String.format(java.util.Locale.US, "%.1f mi", n / 1.0e6).replace(".", ",")
            n >= 1.0e3 -> String.format(java.util.Locale.US, "%.0f mil", n / 1.0e3).replace(".", ",")
            else -> pop.toString()
        }
    }

    fun formatAreaKm(areaKm: Long): String {
        val raw = areaKm.toString()
        val sb = StringBuilder(raw.length + 4)
        var count = 0
        for (i in raw.length - 1 downTo 0) {
            if (count > 0 && count % 3 == 0) sb.append('.')
            sb.append(raw[i])
            count++
        }
        return sb.reverse().toString()
    }

    fun formatGeo(lon: Float, lat: Float): String {
        if (lat.isNaN() || lon.isNaN()) return ""
        val ns = if (lat >= 0f) "N" else "S"
        val ew = if (lon >= 0f) "L" else "O"
        return String.format(java.util.Locale.US, "%.1f° %s    %.1f° %s", abs(lat), ns, abs(lon), ew)
    }
}
