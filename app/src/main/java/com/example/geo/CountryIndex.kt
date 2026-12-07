package com.example.geo

import kotlin.math.floor

/**
 * Spatial grid index per polygon part (port of scripts/country_index.gd).
 * Each island and enclave enters the grid with its own bounding box so clicking
 * Brazil never checks mainland France or Polynesia, and enclaves win over larger hosts.
 */
class CountryIndex(val countries: List<Country>) {

    private class PartRef(
        val countryIndex: Int,
        val partIndex: Int,
        val area: Float,
        val bbox: WorldRect
    )

    private val refs = ArrayList<PartRef>()
    private val grid = HashMap<Long, MutableList<Int>>()
    private val idToIndex = HashMap<String, Int>(countries.size)

    init {
        countries.forEachIndexed { ci, country ->
            idToIndex[country.id] = ci
            country.parts.forEachIndexed { pi, part ->
                val box = part.bbox
                val refIndex = refs.size
                refs.add(PartRef(ci, pi, part.area, box))

                val x0 = floor(box.left / GeoMath.CELL).toInt()
                val y0 = floor(box.top / GeoMath.CELL).toInt()
                val x1 = floor(box.right / GeoMath.CELL).toInt()
                val y1 = floor(box.bottom / GeoMath.CELL).toInt()

                for (x in x0..x1) {
                    for (y in y0..y1) {
                        val key = GeoMath.packCellKey(x, y)
                        grid.getOrPut(key) { ArrayList(4) }.add(refIndex)
                    }
                }
            }
        }
    }

    fun pick(worldX: Float, worldY: Float): Int {
        val bucket = grid[GeoMath.cellKey(worldX, worldY)] ?: return -1
        var best = -1
        var bestArea = Float.POSITIVE_INFINITY
        for (refIdx in bucket) {
            val ref = refs[refIdx]
            if (ref.area >= bestArea) continue
            if (!ref.bbox.contains(worldX, worldY)) continue
            val country = countries[ref.countryIndex]
            val part = country.parts[ref.partIndex]
            if (GeoMath.pointInPart(worldX, worldY, country.rings, part.ringIndices)) {
                best = ref.countryIndex
                bestArea = ref.area
            }
        }
        return best
    }

    fun byId(id: String): Int = idToIndex[id] ?: -1
}
