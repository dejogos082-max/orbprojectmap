package com.example.ui

import android.graphics.RectF
import com.example.geo.Country
import com.example.geo.WorldMapDocument
import com.example.geo.WorldRect
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.round

/**
 * Screen-space label placement with STRICTLY CONSTANT font size in dp/px regardless of camera zoom.
 */
class PlacedCountryLabel(
    var countryId: String = "",
    var text: String = "",
    var sx: Float = 0f,
    var sy: Float = 0f,
    var baselineY: Float = 0f,
    var textSizePx: Float = 12f,
    var boxHalfW: Float = 0f,
    var boxHalfH: Float = 0f,
    var isSelected: Boolean = false
)

/**
 * Discrete screen-space capital marker revealed progressively on close zoom.
 */
class PlacedCapitalMarker(
    var countryId: String = "",
    var capitalName: String = "",
    var sx: Float = 0f,
    var sy: Float = 0f,
    var alpha: Float = 0f,
    var isSelectedCountry: Boolean = false,
    var showName: Boolean = false,
    var nameBaselineY: Float = 0f
)

/**
 * Zero-allocation screen-space layout engine for ORBE (Stage 7):
 * - Guarantees EVERY country label (selected and non-selected) keeps a fixed constant dp/px size
 *   that NEVER scales with camera zoom.
 * - Selected country label always renders in screen-space priority with HUD safe-margin clamping
 *   (avoiding top bars, bottom bars, and screen-edge clipping) and subpixel stabilization (no jitter).
 * - Places discrete verified capital markers with smooth zoom-based fade-in (zero clutter at far zoom).
 */
class ScreenSpaceLabelEngine {

    companion object {
        const val NORMAL_LABEL_DP = 11.2f
        const val SELECTED_LABEL_DP = 13.4f
        const val CAPITAL_LABEL_DP = 9.4f

        const val CAPITAL_MARKER_FADE_START_ZOOM = 1.90f
        const val CAPITAL_MARKER_FADE_FULL_ZOOM = 2.65f
        const val SELECTED_CAPITAL_FADE_START_ZOOM = 1.50f
        const val SELECTED_CAPITAL_FADE_FULL_ZOOM = 2.10f
        const val CAPITAL_NAME_MIN_ZOOM = 2.85f
        const val SELECTED_CAPITAL_NAME_MIN_ZOOM = 2.15f

        fun fixedCountryLabelPx(density: Float, isSelected: Boolean): Float =
            (if (isSelected) SELECTED_LABEL_DP else NORMAL_LABEL_DP) * density

        fun fixedCapitalLabelPx(density: Float): Float = CAPITAL_LABEL_DP * density

        fun capitalMarkerAlpha(zoomRel: Float, isSelectedCountry: Boolean): Float {
            val start = if (isSelectedCountry) SELECTED_CAPITAL_FADE_START_ZOOM else CAPITAL_MARKER_FADE_START_ZOOM
            val full = if (isSelectedCountry) SELECTED_CAPITAL_FADE_FULL_ZOOM else CAPITAL_MARKER_FADE_FULL_ZOOM
            if (zoomRel <= start) return 0f
            val t = ((zoomRel - start) / (full - start)).coerceIn(0f, 1f)
            return t * t * (3f - 2f * t)
        }
    }

    val placedLabels = ArrayList<PlacedCountryLabel>(144)
    var labelCount: Int = 0

    val placedCapitals = ArrayList<PlacedCapitalMarker>(96)
    var capitalCount: Int = 0

    private val occupiedBoxes = ArrayList<RectF>(240)
    private var boxCount: Int = 0

    private var lastCamX = Float.NaN
    private var lastCamY = Float.NaN
    private var layoutCamX = Float.NaN
    private var layoutCamY = Float.NaN
    private var lastCamZoom = Float.NaN
    private var lastW = 0f
    private var lastH = 0f
    private var lastSelectedId: String? = null
    private var lastDoc: WorldMapDocument? = null

    fun ensureUpToDate(
        doc: WorldMapDocument,
        camX: Float,
        camY: Float,
        camZoom: Float,
        zoomRel: Float,
        w: Float,
        h: Float,
        density: Float,
        selectedCountryId: String?,
        visibleWorld: WorldRect,
        isCameraMoving: Boolean
    ) {
        val sameContext = lastDoc === doc &&
            lastSelectedId == selectedCountryId &&
            lastW == w &&
            lastH == h &&
            abs(lastCamZoom - camZoom) < 0.0001f

        if (sameContext && selectedCountryId == null) {
            if (abs(lastCamX - camX) < 0.15f && abs(lastCamY - camY) < 0.15f) {
                val settledDriftPx = hypot((camX - layoutCamX) * camZoom, (camY - layoutCamY) * camZoom)
                if (isCameraMoving || settledDriftPx < 24f * density) {
                    return
                }
            } else {
                val driftPx = hypot((camX - layoutCamX) * camZoom, (camY - layoutCamY) * camZoom)
                val maxFastPanDrift = if (isCameraMoving) 140f * density else 24f * density
                if (driftPx < maxFastPanDrift) {
                    val shiftX = (lastCamX - camX) * camZoom
                    val shiftY = (lastCamY - camY) * camZoom
                    for (i in 0 until labelCount) {
                        val slot = placedLabels[i]
                        slot.sx = snapHalfPixel(slot.sx + shiftX)
                        slot.sy = snapHalfPixel(slot.sy + shiftY)
                        slot.baselineY = snapHalfPixel(slot.sy + slot.textSizePx * 0.35f)
                    }
                    for (i in 0 until capitalCount) {
                        val cap = placedCapitals[i]
                        cap.sx = snapHalfPixel(cap.sx + shiftX)
                        cap.sy = snapHalfPixel(cap.sy + shiftY)
                        cap.nameBaselineY = snapHalfPixel(cap.sy + 14f * density)
                    }
                    lastCamX = camX
                    lastCamY = camY
                    return
                }
            }
        }

        lastDoc = doc
        lastSelectedId = selectedCountryId
        lastW = w
        lastH = h
        lastCamX = camX
        lastCamY = camY
        layoutCamX = camX
        layoutCamY = camY
        lastCamZoom = camZoom

        labelCount = 0
        capitalCount = 0
        boxCount = 0

        val halfW = w * 0.5f
        val halfH = h * 0.5f
        val normalPx = fixedCountryLabelPx(density, isSelected = false)
        val selectedPx = fixedCountryLabelPx(density, isSelected = true)
        val capitalPx = fixedCapitalLabelPx(density)

        // Safe HUD insets keeping the selected country label clear of top bar, bottom bar & screen edges
        val hudSafeTop = min(h * 0.22f, 82f * density)
        val hudSafeBottom = max(hudSafeTop + selectedPx * 2f, h - min(h * 0.22f, 82f * density))
        val edgePadX = 14f * density

        fun addOccupied(left: Float, top: Float, right: Float, bottom: Float) {
            if (boxCount < occupiedBoxes.size) {
                occupiedBoxes[boxCount].set(left, top, right, bottom)
            } else {
                occupiedBoxes.add(RectF(left, top, right, bottom))
            }
            boxCount++
        }

        fun collides(left: Float, top: Float, right: Float, bottom: Float): Boolean {
            for (i in 0 until boxCount) {
                val other = occupiedBoxes[i]
                if (other.left < right && other.right > left && other.top < bottom && other.bottom > top) {
                    return true
                }
            }
            return false
        }

        fun tryPlaceCountry(country: Country, selected: Boolean): Boolean {
            if (!visibleWorld.contains(country.labelX, country.labelY) &&
                !country.bbox.intersects(visibleWorld)
            ) return false

            val rawSx = (country.labelX - camX) * camZoom + halfW
            val rawSy = (country.labelY - camY) * camZoom + halfH

            val textPx = if (selected) selectedPx else normalPx
            val textW = country.labelUnitWidth * textPx
            val padX = if (selected) 10f * density else 4f * density
            val padY = if (selected) 6f * density else 3f * density
            val boxHalfW = textW * 0.5f + padX
            val boxHalfH = textPx * 0.62f + padY

            val sx: Float
            val sy: Float
            if (selected) {
                // Selected country label stays cleanly clamped inside visible HUD-safe screen area
                val minX = min(halfW, boxHalfW + edgePadX)
                val maxX = max(halfW, w - boxHalfW - edgePadX)
                sx = snapHalfPixel(rawSx.coerceIn(minX, maxX))
                sy = snapHalfPixel(rawSy.coerceIn(hudSafeTop + boxHalfH, hudSafeBottom - boxHalfH))
            } else {
                if (rawSx < -boxHalfW || rawSx > w + boxHalfW || rawSy < hudSafeTop * 0.55f || rawSy > h - 22f * density) {
                    return false
                }
                // Density gating without ever changing font size: small countries unlock naturally on zoom-in
                val countrySpanScreenPx = max(country.fitw, country.focusBbox.width * 0.65f) * camZoom
                val minSpanRatio = if (zoomRel >= 2.4f) 0.24f else 0.48f
                if (countrySpanScreenPx < textW * minSpanRatio && zoomRel < 3.6f) {
                    return false
                }
                sx = snapHalfPixel(rawSx)
                sy = snapHalfPixel(rawSy)
            }

            val left = sx - boxHalfW
            val top = sy - boxHalfH
            val right = sx + boxHalfW
            val bottom = sy + boxHalfH

            if (!selected && collides(left, top, right, bottom)) {
                return false
            }

            addOccupied(left, top, right, bottom)

            val slot = if (labelCount < placedLabels.size) {
                placedLabels[labelCount]
            } else {
                PlacedCountryLabel().also { placedLabels.add(it) }
            }
            slot.countryId = country.id
            slot.text = country.name
            slot.sx = sx
            slot.sy = sy
            slot.baselineY = snapHalfPixel(sy + textPx * 0.35f)
            slot.textSizePx = textPx
            slot.boxHalfW = boxHalfW
            slot.boxHalfH = boxHalfH
            slot.isSelected = selected
            labelCount++
            return true
        }

        // 1) Selected country always gets first priority in fixed screen space
        var selectedPlacedId: String? = null
        if (selectedCountryId != null) {
            val list = doc.labelsByArea
            for (i in list.indices) {
                val c = list[i]
                if (c.id == selectedCountryId) {
                    if (tryPlaceCountry(c, selected = true)) {
                        selectedPlacedId = c.id
                    }
                    break
                }
            }
        }

        // 2) Remaining country labels in fixed screen space (by area priority)
        val list = doc.labelsByArea
        for (i in list.indices) {
            val c = list[i]
            if (c.id == selectedPlacedId) continue
            tryPlaceCountry(c, selected = false)
            if (labelCount >= 110) break
        }

        // 3) Discrete verified capital markers revealed smoothly at closer zoom (never cluttering far zoom)
        if (zoomRel >= SELECTED_CAPITAL_FADE_START_ZOOM) {
            val markerRadius = 6f * density
            for (i in list.indices) {
                val c = list[i]
                val cap = c.capitalCoord ?: continue
                val isSel = (c.id == selectedCountryId)
                val alpha = capitalMarkerAlpha(zoomRel, isSel)
                if (alpha <= 0.02f) continue
                if (!visibleWorld.contains(cap.worldX, cap.worldY)) continue

                val csx = snapHalfPixel((cap.worldX - camX) * camZoom + halfW)
                val csy = snapHalfPixel((cap.worldY - camY) * camZoom + halfH)
                if (csx < 16f * density || csx > w - 16f * density || csy < hudSafeTop * 0.7f || csy > hudSafeBottom) {
                    continue
                }

                // Avoid stacking two capital dots on top of each other when not selected
                if (!isSel && collides(csx - markerRadius, csy - markerRadius, csx + markerRadius, csy + markerRadius)) {
                    // Still allow dot if it only collides with a country label? Check against other capital dots softly:
                    var tooCloseToCapital = false
                    for (k in 0 until capitalCount) {
                        val otherCap = placedCapitals[k]
                        if (abs(otherCap.sx - csx) < 12f * density && abs(otherCap.sy - csy) < 12f * density) {
                            tooCloseToCapital = true
                            break
                        }
                    }
                    if (tooCloseToCapital) continue
                }

                // Decide if compact capital name fits cleanly below marker without colliding with country labels
                val allowName = (isSel && zoomRel >= SELECTED_CAPITAL_NAME_MIN_ZOOM) ||
                    (!isSel && zoomRel >= CAPITAL_NAME_MIN_ZOOM)
                var showName = false
                val nameBaseline = snapHalfPixel(csy + 13.5f * density)
                if (allowName && cap.namePt.isNotBlank()) {
                    val estW = cap.namePt.length * capitalPx * 0.54f
                    val nLeft = csx - estW * 0.5f - 3f * density
                    val nRight = csx + estW * 0.5f + 3f * density
                    val nTop = nameBaseline - capitalPx * 0.9f
                    val nBottom = nameBaseline + capitalPx * 0.35f
                    if (!collides(nLeft, nTop, nRight, nBottom)) {
                        showName = true
                        addOccupied(nLeft, nTop, nRight, nBottom)
                    }
                }

                val slot = if (capitalCount < placedCapitals.size) {
                    placedCapitals[capitalCount]
                } else {
                    PlacedCapitalMarker().also { placedCapitals.add(it) }
                }
                slot.countryId = c.id
                slot.capitalName = cap.namePt
                slot.sx = csx
                slot.sy = csy
                slot.alpha = alpha
                slot.isSelectedCountry = isSel
                slot.showName = showName
                slot.nameBaselineY = nameBaseline
                capitalCount++
                if (capitalCount >= 72) break
            }
        }
    }

    private fun snapHalfPixel(v: Float): Float = round(v * 2f) * 0.5f
}
