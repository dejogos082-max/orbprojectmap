package com.example.simulation

import com.example.geo.Country
import com.example.geo.GeoMath
import com.example.geo.WorldMapDocument
import kotlin.math.atan2
import kotlin.math.hypot
import kotlin.math.max

/**
 * Planned diplomatic corridor across the real ORBE world map.
 * Pure-ocean shore-to-shore routes select [DiplomaticTransportMode.SHIP];
 * any route crossing land or involving landlocked corridors selects [DiplomaticTransportMode.AIRPLANE].
 */
data class PlannedDiplomaticRoute(
    val transportMode: DiplomaticTransportMode,
    val startWorldX: Float,
    val startWorldY: Float,
    val endWorldX: Float,
    val endWorldY: Float,
    val arcHeightWorld: Float
)

data class RouteSamplePose(
    val worldX: Float,
    val worldY: Float,
    val headingDegrees: Float
)

object DiplomaticRoutePlanner {

    fun planRoute(
        document: WorldMapDocument?,
        originSim: CountrySimState,
        targetSim: CountrySimState
    ): PlannedDiplomaticRoute {
        val originCountry = document?.countries?.firstOrNull { it.id == originSim.countryId }
        val targetCountry = document?.countries?.firstOrNull { it.id == targetSim.countryId }

        val (origX, origY) = resolveAnchor(originCountry, originSim)
        val (targX, targY) = resolveAnchor(targetCountry, targetSim)

        if (document != null && originCountry != null && targetCountry != null) {
            val seaRoute = tryPlanPureWaterRoute(document, originCountry, targetCountry, origX, origY, targX, targY)
            if (seaRoute != null) {
                return seaRoute
            }
        }

        // Air route: graceful elevated arc from capital to capital across countries/continents
        val dist = hypot(targX - origX, targY - origY).coerceAtLeast(1f)
        val arc = (dist * 0.135f).coerceIn(14f, 130f)
        return PlannedDiplomaticRoute(
            transportMode = DiplomaticTransportMode.AIRPLANE,
            startWorldX = origX,
            startWorldY = origY,
            endWorldX = targX,
            endWorldY = targY,
            arcHeightWorld = arc
        )
    }

    private fun resolveAnchor(country: Country?, sim: CountrySimState): Pair<Float, Float> {
        if (country != null) {
            val cap = country.capitalCoord
            if (cap != null && cap.worldX.isFinite() && cap.worldY.isFinite()) {
                return cap.worldX to cap.worldY
            }
            if (country.labelX.isFinite() && country.labelY.isFinite()) {
                return country.labelX to country.labelY
            }
        }
        return GeoMath.project(sim.trade.geoLon, sim.trade.geoLat)
    }

    /**
     * Scans outward from origin and target toward each other to find open-water shoreline points.
     * Succeeds ONLY when both nations exit directly into ocean water on the connecting corridor
     * and every sampled intermediate point between the two coastal points lies strictly over water.
     */
    private fun tryPlanPureWaterRoute(
        document: WorldMapDocument,
        originCountry: Country,
        targetCountry: Country,
        origX: Float,
        origY: Float,
        targX: Float,
        targY: Float
    ): PlannedDiplomaticRoute? {
        // Nations whose primary landmasses physically share a land border always travel overland by air
        if (countriesShareLandBorder(document, originCountry, targetCountry, origX, origY, targX, targY)) return null

        val dx = targX - origX
        val dy = targY - origY
        val fullDist = hypot(dx, dy)
        if (fullDist < 12f) return null

        val steps = 56
        var originWaterIdx = -1
        for (i in 1 until steps) {
            val t = i.toFloat() / steps.toFloat()
            val px = origX + dx * t
            val py = origY + dy * t
            if (pointInsideCountry(originCountry, px, py)) continue
            // First point outside origin territory: if it immediately lands in another country, it's a land border!
            val hit = findLandCountryAt(document, px, py)
            if (hit != null) return null
            originWaterIdx = i
            break
        }
        if (originWaterIdx < 0) return null

        var targetWaterIdx = -1
        for (i in (steps - 1) downTo 1) {
            val t = i.toFloat() / steps.toFloat()
            val px = origX + dx * t
            val py = origY + dy * t
            if (pointInsideCountry(targetCountry, px, py)) continue
            val hit = findLandCountryAt(document, px, py)
            if (hit != null) return null
            targetWaterIdx = i
            break
        }
        if (targetWaterIdx < 0 || targetWaterIdx <= originWaterIdx) return null

        val tStart = originWaterIdx.toFloat() / steps.toFloat()
        val tEnd = targetWaterIdx.toFloat() / steps.toFloat()
        val startWX = origX + dx * tStart
        val startWY = origY + dy * tStart
        val endWX = origX + dx * tEnd
        val endWY = origY + dy * tEnd
        val seaDist = hypot(endWX - startWX, endWY - startWY)
        if (seaDist < 8f) return null

        // Verify the entire water corridor between coastal points contains ZERO land hits
        val waterChecks = 36
        for (i in 0..waterChecks) {
            val u = i.toFloat() / waterChecks.toFloat()
            val px = startWX + (endWX - startWX) * u
            val py = startWY + (endWY - startWY) * u
            if (findLandCountryAt(document, px, py) != null) {
                return null
            }
        }

        // Try a subtle graceful oceanic curve if it stays 100% over open water; otherwise straight sea lane
        val candidateArc = (seaDist * 0.055f).coerceIn(4f, 40f)
        val chosenArc = when {
            isArcStrictlyWater(document, startWX, startWY, endWX, endWY, candidateArc) -> candidateArc
            isArcStrictlyWater(document, startWX, startWY, endWX, endWY, -candidateArc) -> -candidateArc
            else -> 0f
        }

        return PlannedDiplomaticRoute(
            transportMode = DiplomaticTransportMode.SHIP,
            startWorldX = startWX,
            startWorldY = startWY,
            endWorldX = endWX,
            endWorldY = endWY,
            arcHeightWorld = chosenArc
        )
    }

    private fun countriesShareLandBorder(
        document: WorldMapDocument,
        origin: Country,
        target: Country,
        origX: Float,
        origY: Float,
        targX: Float,
        targY: Float
    ): Boolean {
        val partA = primaryPart(origin, origX, origY) ?: return false
        val partB = primaryPart(target, targX, targY) ?: return false
        val tol = (document.width * 0.0011f).coerceIn(2.0f, 12.0f)
        val a = partA.bbox
        val b = partB.bbox
        if (a.right + tol < b.left || b.right + tol < a.left || a.bottom + tol < b.top || b.bottom + tol < a.top) {
            return false
        }
        val tolSq = tol * tol
        for (ringIdxA in partA.ringIndices) {
            val ringA = origin.rings.getOrNull(ringIdxA) ?: continue
            var ia = 0
            while (ia + 1 < ringA.size) {
                val ax = ringA[ia]
                val ay = ringA[ia + 1]
                if (ax >= b.left - tol && ax <= b.right + tol && ay >= b.top - tol && ay <= b.bottom + tol) {
                    for (ringIdxB in partB.ringIndices) {
                        val ringB = target.rings.getOrNull(ringIdxB) ?: continue
                        var ib = 0
                        while (ib + 1 < ringB.size) {
                            val ddx = ax - ringB[ib]
                            val ddy = ay - ringB[ib + 1]
                            if (ddx * ddx + ddy * ddy <= tolSq) return true
                            ib += 2
                        }
                    }
                }
                ia += 2
            }
        }
        return false
    }

    private fun primaryPart(country: Country, anchorX: Float, anchorY: Float) =
        country.parts.firstOrNull { part ->
            part.bbox.contains(anchorX, anchorY) &&
                GeoMath.pointInPart(anchorX, anchorY, country.rings, part.ringIndices)
        } ?: country.parts.maxByOrNull { it.area }

    private fun isArcStrictlyWater(
        document: WorldMapDocument,
        sx: Float,
        sy: Float,
        ex: Float,
        ey: Float,
        arcHeight: Float
    ): Boolean {
        val samples = 20
        for (i in 1 until samples) {
            val t = i.toFloat() / samples.toFloat()
            val pose = evaluatePose(sx, sy, ex, ey, arcHeight, t, returning = false)
            if (findLandCountryAt(document, pose.worldX, pose.worldY) != null) {
                return false
            }
        }
        return true
    }

    private fun findLandCountryAt(document: WorldMapDocument, x: Float, y: Float): Country? {
        val countries = document.countries
        for (i in countries.indices) {
            val c = countries[i]
            if (pointInsideCountry(c, x, y)) return c
        }
        return null
    }

    private fun pointInsideCountry(country: Country, x: Float, y: Float): Boolean {
        if (!country.bbox.contains(x, y)) return false
        val parts = country.parts
        for (i in parts.indices) {
            val p = parts[i]
            if (!p.bbox.contains(x, y)) continue
            if (GeoMath.pointInPart(x, y, country.rings, p.ringIndices)) return true
        }
        return false
    }

    /**
     * Computes quadratic Bezier control point perpendicular to the route chord.
     * Positive [arcHeightWorld] arches slightly northward/upward on screen for intuitive visual reading.
     */
    fun controlPoint(
        startX: Float,
        startY: Float,
        endX: Float,
        endY: Float,
        arcHeightWorld: Float
    ): Pair<Float, Float> {
        val midX = (startX + endX) * 0.5f
        val midY = (startY + endY) * 0.5f
        if (arcHeightWorld == 0f) return midX to midY
        val dx = endX - startX
        val dy = endY - startY
        val len = max(1f, hypot(dx, dy))
        // Pick the perpendicular normal pointing upward (smaller Y) by default
        var nx = -dy / len
        var ny = dx / len
        if (ny > 0f) {
            nx = -nx
            ny = -ny
        }
        return (midX + nx * arcHeightWorld) to (midY + ny * arcHeightWorld)
    }

    /**
     * Evaluates position and compass heading (0° = straight UP/North, matching our top-down sprites)
     * at normalized progress [legProgress01] in 0..1 for either OUTBOUND (start -> end) or RETURNING (end -> start).
     */
    fun evaluatePose(
        startX: Float,
        startY: Float,
        endX: Float,
        endY: Float,
        arcHeightWorld: Float,
        legProgress01: Float,
        returning: Boolean
    ): RouteSamplePose {
        val u = legProgress01.coerceIn(0f, 1f)
        val t = if (returning) 1f - u else u
        val oneMinusT = 1f - t
        val (cx, cy) = controlPoint(startX, startY, endX, endY, arcHeightWorld)

        val x = oneMinusT * oneMinusT * startX + 2f * oneMinusT * t * cx + t * t * endX
        val y = oneMinusT * oneMinusT * startY + 2f * oneMinusT * t * cy + t * t * endY

        // Derivative dP/dt
        var vx = 2f * oneMinusT * (cx - startX) + 2f * t * (endX - cx)
        var vy = 2f * oneMinusT * (cy - startY) + 2f * t * (endY - cy)
        if (returning) {
            vx = -vx
            vy = -vy
        }
        if (hypot(vx, vy) < 1e-4f) {
            vx = if (returning) startX - endX else endX - startX
            vy = if (returning) startY - endY else endY - startY
        }
        // Sprite faces straight UP (0, -1), so heading 0° = -Y, 90° = +X
        val headingDeg = (Math.toDegrees(atan2(vy.toDouble(), vx.toDouble())) + 90.0).toFloat()
        return RouteSamplePose(x, y, headingDeg)
    }
}
