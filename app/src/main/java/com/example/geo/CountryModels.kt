package com.example.geo

import android.graphics.Path
import androidx.compose.ui.graphics.Color

data class WorldRect(
    val left: Float,
    val top: Float,
    val right: Float,
    val bottom: Float
) {
    val width: Float get() = right - left
    val height: Float get() = bottom - top
    val centerX: Float get() = (left + right) * 0.5f
    val centerY: Float get() = (top + bottom) * 0.5f

    fun contains(x: Float, y: Float): Boolean =
        x in left..right && y in top..bottom

    fun intersects(other: WorldRect): Boolean =
        left < other.right && right > other.left && top < other.bottom && bottom > other.top
}

data class CountryPart(
    val ringIndices: IntArray,
    val area: Float,
    val bbox: WorldRect
)

data class Country(
    val id: String,
    val iso2: String,
    val name: String,
    val en: String,
    val continent: String,
    val pop: Long,
    val areaKm: Long,
    val capital: String,
    val lat: Float,
    val rank: Int,
    val area: Float,
    val bbox: WorldRect,
    val focusBbox: WorldRect,
    val labelX: Float,
    val labelY: Float,
    val fitw: Float,
    val labelUnitWidth: Float,
    val rings: List<FloatArray>,
    val parts: List<CountryPart>,
    val baseColor: Color,
    val selectedColor: Color,
    val hoverColor: Color,
    val fillPath: Path,
    val strokePath: Path,
    val capitalCoord: ProjectedUrbanCenter? = null
)

/**
 * Spatial quadrant batch of full-precision border paths so Skia draws all visible
 * borders in 1..8 batched calls instead of 177 separate stroke passes without simplifying vertices.
 */
data class BorderTile(
    val bbox: WorldRect,
    val borderPath: Path
)

data class CatalogRow(
    val id: String,
    val name: String,
    val en: String,
    val iso2: String,
    val continent: String,
    val fold: String
)

data class WorldMapDocument(
    val width: Float,
    val height: Float,
    val k: Float,
    val dx: Float,
    val dy: Float,
    val countries: List<Country>,
    val labelsByArea: List<Country>,
    val borderTiles: List<BorderTile>,
    val allLandPath: Path,
    val catalog: List<CatalogRow>,
    val isFullNaturalEarth: Boolean,
    val urbanCenters: List<ProjectedUrbanCenter> = emptyList()
)
