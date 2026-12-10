package com.example.ui

import android.graphics.Canvas as AndroidCanvas
import android.graphics.Color as AndroidColor
import android.graphics.DashPathEffect
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PorterDuff
import android.graphics.PorterDuffColorFilter
import android.graphics.RectF
import com.example.graphics.DiplomaticVehicleSprites
import com.example.simulation.DiplomacyConfig
import com.example.simulation.DiplomacySystem
import com.example.simulation.DiplomaticMissionPhase
import com.example.simulation.DiplomaticMissionRecord
import com.example.simulation.DiplomaticRoutePlanner
import com.example.simulation.DiplomaticTransportMode
import com.example.simulation.SimCalendarDate
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Zero-allocation native-Canvas renderer for ORBE's active diplomatic transit missions:
 * - Discreet translucent dashed corridor curves (gold for air, soft cyan-pearl for sea)
 * - Animated top-down Presidential Jet (altitude climb/cruise/descent, soft ground shadow,
 *   aerodynamic sway, faint twin contrails)
 * - Animated top-down Diplomatic Vessel (ocean swell roll/heave synchronized with map time,
 *   animated V-shaped white bow/stern foam wake, concentric sea ripples)
 */
internal class DiplomaticMissionOverlayRenderer {

    private val routePath = Path()
    private val wakePath = Path()
    private val destRect = RectF()
    private val shadowRect = RectF()

    private val airRoutePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        color = AndroidColor.argb(74, 244, 214, 146)
    }

    private val seaRoutePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        color = AndroidColor.argb(78, 174, 232, 248)
    }

    private val endpointDotPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
    }

    private val contrailPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
    }

    private val wakeFillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
    }

    private val wakeLinePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
    }

    private val ripplePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
    }

    private val spritePaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)

    private val shadowPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG).apply {
        colorFilter = PorterDuffColorFilter(AndroidColor.argb(140, 4, 12, 22), PorterDuff.Mode.SRC_IN)
    }

    private var cachedDashDensity = -1f

    private fun ensureDashEffects(density: Float) {
        if (cachedDashDensity == density) return
        cachedDashDensity = density
        airRoutePaint.pathEffect = DashPathEffect(floatArrayOf(5.5f * density, 5.5f * density), 0f)
        seaRoutePaint.pathEffect = DashPathEffect(floatArrayOf(4.0f * density, 5.0f * density), 0f)
    }

    fun drawMissions(
        canvas: AndroidCanvas,
        missions: List<DiplomaticMissionRecord>,
        currentDate: SimCalendarDate,
        dayProgress: Float,
        sprites: DiplomaticVehicleSprites?,
        camX: Float,
        camY: Float,
        camZoom: Float,
        zoomRel: Float,
        viewWidth: Float,
        viewHeight: Float,
        density: Float,
        shaderTime: Float
    ) {
        if (missions.isEmpty()) return
        ensureDashEffects(density)

        val halfW = viewWidth * 0.5f
        val halfH = viewHeight * 0.5f
        val marginPx = 64f * density

        fun worldToScreenX(wx: Float): Float = (wx - camX) * camZoom + halfW
        fun worldToScreenY(wy: Float): Float = (wy - camY) * camZoom + halfH

        // Subtle zoom-aware vehicle size in screen pixels: always legible, never cluttered
        val zoomFactor = (0.86f + 0.14f * sqrt(zoomRel.coerceIn(0.6f, 6.0f))).coerceIn(0.84f, 1.24f)
        val basePlanePx = 28f * density * zoomFactor
        val baseShipPx = 25f * density * zoomFactor

        for (i in missions.indices) {
            val mission = missions[i]
            val returning = mission.phase == DiplomaticMissionPhase.RETURNING
            val legDays = max(1, DiplomacyConfig.DIPLOMATIC_TRANSIT_LEG_DAYS)
            val legRemaining = DiplomacySystem.missionLegRemainingDays(mission, currentDate).coerceIn(0, legDays)
            val elapsedWholeDays = (legDays - legRemaining).coerceIn(0, legDays)
            val legProgress = ((elapsedWholeDays.toFloat() + dayProgress.coerceIn(0f, 0.999f)) / legDays.toFloat())
                .coerceIn(0f, 1f)

            val sx = worldToScreenX(mission.startWorldX)
            val sy = worldToScreenY(mission.startWorldY)
            val ex = worldToScreenX(mission.endWorldX)
            val ey = worldToScreenY(mission.endWorldY)
            val (ctrlWX, ctrlWY) = DiplomaticRoutePlanner.controlPoint(
                mission.startWorldX,
                mission.startWorldY,
                mission.endWorldX,
                mission.endWorldY,
                mission.arcHeightWorld
            )
            val cx = worldToScreenX(ctrlWX)
            val cy = worldToScreenY(ctrlWY)

            val minX = minOf(sx, ex, cx)
            val maxX = maxOf(sx, ex, cx)
            val minY = minOf(sy, ey, cy)
            val maxY = maxOf(sy, ey, cy)
            if (maxX < -marginPx || minX > viewWidth + marginPx || maxY < -marginPx || minY > viewHeight + marginPx) {
                continue
            }

            // 1) Discreet dashed corridor path
            routePath.reset()
            routePath.moveTo(sx, sy)
            routePath.quadTo(cx, cy, ex, ey)
            val isAir = mission.transportMode == DiplomaticTransportMode.AIRPLANE
            val strokePaint = if (isAir) airRoutePaint else seaRoutePaint
            strokePaint.strokeWidth = (if (isAir) 1.15f else 1.05f) * density
            canvas.drawPath(routePath, strokePaint)

            // Tiny origin & destination markers
            val dotRadius = 2.0f * density
            endpointDotPaint.color = if (isAir) {
                AndroidColor.argb(105, 245, 214, 138)
            } else {
                AndroidColor.argb(110, 178, 236, 250)
            }
            canvas.drawCircle(sx, sy, dotRadius, endpointDotPaint)
            canvas.drawCircle(ex, ey, dotRadius, endpointDotPaint)

            // 2) Evaluate live vehicle world pose & screen projection
            val pose = DiplomaticRoutePlanner.evaluatePose(
                startX = mission.startWorldX,
                startY = mission.startWorldY,
                endX = mission.endWorldX,
                endY = mission.endWorldY,
                arcHeightWorld = mission.arcHeightWorld,
                legProgress01 = legProgress,
                returning = returning
            )
            val vx = worldToScreenX(pose.worldX)
            val vy = worldToScreenY(pose.worldY)
            if (vx < -marginPx || vx > viewWidth + marginPx || vy < -marginPx || vy > viewHeight + marginPx) {
                continue
            }

            val phaseSeed = (((mission.missionId.hashCode() and 0x7FFF) * 0.0137f) % 6.28318f)

            if (isAir) {
                drawPresidentialJet(
                    canvas = canvas,
                    planeBitmap = sprites?.plane,
                    vx = vx,
                    vy = vy,
                    headingDeg = pose.headingDegrees,
                    legProgress = legProgress,
                    sizePx = basePlanePx,
                    density = density,
                    shaderTime = shaderTime,
                    phaseSeed = phaseSeed
                )
            } else {
                drawDiplomaticShip(
                    canvas = canvas,
                    shipBitmap = sprites?.ship,
                    vx = vx,
                    vy = vy,
                    headingDeg = pose.headingDegrees,
                    sizePx = baseShipPx,
                    density = density,
                    shaderTime = shaderTime,
                    phaseSeed = phaseSeed
                )
            }
        }
    }

    private fun drawPresidentialJet(
        canvas: AndroidCanvas,
        planeBitmap: android.graphics.Bitmap?,
        vx: Float,
        vy: Float,
        headingDeg: Float,
        legProgress: Float,
        sizePx: Float,
        density: Float,
        shaderTime: Float,
        phaseSeed: Float
    ) {
        // Smooth takeoff climb -> high cruise -> landing descent altitude curve
        val altitude = sin(legProgress.coerceIn(0f, 1f) * PI).toFloat().coerceIn(0f, 1f)
        val scale = 0.84f + altitude * 0.24f
        val bankDeg = sin(shaderTime * 1.45f + phaseSeed) * 2.1f
        val drawSize = sizePx * scale
        val half = drawSize * 0.5f

        // 1) Faint twin white engine contrails trailing behind the wings
        val trailLen = (16f + altitude * 14f) * density
        canvas.save()
        canvas.translate(vx, vy)
        canvas.rotate(headingDeg + bankDeg)
        val wingTrailOffset = drawSize * 0.16f
        val trailStartY = drawSize * 0.10f
        for (seg in 0 until 4) {
            val t0 = seg / 4f
            val t1 = (seg + 1) / 4f
            val alpha = ((1f - t0) * (54f + altitude * 34f)).toInt().coerceIn(0, 110)
            contrailPaint.color = AndroidColor.argb(alpha, 238, 246, 255)
            contrailPaint.strokeWidth = (1.35f - t0 * 0.65f) * density
            val y0 = trailStartY + t0 * trailLen
            val y1 = trailStartY + t1 * trailLen
            canvas.drawLine(-wingTrailOffset, y0, -wingTrailOffset * (1f + t1 * 0.35f), y1, contrailPaint)
            canvas.drawLine(wingTrailOffset, y0, wingTrailOffset * (1f + t1 * 0.35f), y1, contrailPaint)
        }
        canvas.restore()

        // 2) Soft offset ground shadow proportional to cruising altitude
        val shadowOffset = (2.5f + altitude * 8.5f) * density
        val shadowSize = drawSize * (0.76f + (1f - altitude) * 0.14f)
        val shadowHalf = shadowSize * 0.5f

        if (planeBitmap != null && !planeBitmap.isRecycled) {
            val aspect = planeBitmap.width.toFloat() / max(1, planeBitmap.height).toFloat()
            val bmpW = if (aspect >= 1f) drawSize else drawSize * aspect
            val bmpH = if (aspect >= 1f) drawSize / aspect else drawSize
            val shW = if (aspect >= 1f) shadowSize else shadowSize * aspect
            val shH = if (aspect >= 1f) shadowSize / aspect else shadowSize

            canvas.save()
            canvas.translate(vx + shadowOffset, vy + shadowOffset * 1.15f)
            canvas.rotate(headingDeg + bankDeg)
            shadowPaint.alpha = (95 - (altitude * 34f).toInt()).coerceIn(38, 105)
            shadowRect.set(-shW * 0.5f, -shH * 0.5f, shW * 0.5f, shH * 0.5f)
            canvas.drawBitmap(planeBitmap, null, shadowRect, shadowPaint)
            canvas.restore()

            // 3) Crisp textured white & champagne-gold Presidential Jet sprite
            canvas.save()
            canvas.translate(vx, vy)
            canvas.rotate(headingDeg + bankDeg)
            spritePaint.alpha = 255
            destRect.set(-bmpW * 0.5f, -bmpH * 0.5f, bmpW * 0.5f, bmpH * 0.5f)
            canvas.drawBitmap(planeBitmap, null, destRect, spritePaint)
            canvas.restore()
        } else {
            // Minimal geometric fallback if bitmap is momentarily unavailable
            canvas.save()
            canvas.translate(vx, vy)
            canvas.rotate(headingDeg + bankDeg)
            endpointDotPaint.color = AndroidColor.argb(245, 250, 242, 224)
            canvas.drawCircle(0f, 0f, half * 0.42f, endpointDotPaint)
            canvas.restore()
        }
    }

    private fun drawDiplomaticShip(
        canvas: AndroidCanvas,
        shipBitmap: android.graphics.Bitmap?,
        vx: Float,
        vy: Float,
        headingDeg: Float,
        sizePx: Float,
        density: Float,
        shaderTime: Float,
        phaseSeed: Float
    ) {
        // Gentle ocean swell heave, pitch scale, and roll synchronized with the water shader time
        val swellWave = sin(shaderTime * 2.15f + phaseSeed)
        val crossWave = cos(shaderTime * 1.55f + phaseSeed * 1.4f)
        val rollDeg = swellWave * 2.5f
        val heaveScale = 1f + crossWave * 0.028f
        val lateralBob = crossWave * 0.9f * density

        val drawSize = sizePx * heaveScale

        canvas.save()
        canvas.translate(vx, vy)
        canvas.rotate(headingDeg + rollDeg)
        canvas.translate(lateralBob, 0f)

        // 1) Animated V-shaped white ocean foam wake streaming behind the stern (+Y is aft)
        val wakePulse = 0.88f + 0.12f * sin(shaderTime * 3.8f + phaseSeed)
        val wakeLength = drawSize * (1.28f * wakePulse)
        val wakeSpread = drawSize * 0.44f
        val sternY = drawSize * 0.28f

        wakePath.reset()
        wakePath.moveTo(0f, sternY * 0.35f)
        wakePath.lineTo(-wakeSpread, sternY + wakeLength)
        wakePath.lineTo(0f, sternY + wakeLength * 0.78f)
        wakePath.lineTo(wakeSpread, sternY + wakeLength)
        wakePath.close()
        wakeFillPaint.color = AndroidColor.argb(56, 214, 244, 255)
        canvas.drawPath(wakePath, wakeFillPaint)

        // Crisp twin Kelvin wake arms & frothy propeller wash
        wakeLinePaint.color = AndroidColor.argb(122, 232, 250, 255)
        wakeLinePaint.strokeWidth = 1.25f * density
        canvas.drawLine(-drawSize * 0.09f, sternY * 0.6f, -wakeSpread * 0.92f, sternY + wakeLength * 0.92f, wakeLinePaint)
        canvas.drawLine(drawSize * 0.09f, sternY * 0.6f, wakeSpread * 0.92f, sternY + wakeLength * 0.92f, wakeLinePaint)

        wakeLinePaint.color = AndroidColor.argb(145, 245, 253, 255)
        wakeLinePaint.strokeWidth = 1.5f * density
        canvas.drawLine(0f, sternY * 0.85f, 0f, sternY + wakeLength * 0.56f, wakeLinePaint)

        // 2) Expanding concentric sea ripples drifting aft from the bow
        for (ring in 0 until 2) {
            val cycle = ((shaderTime * 0.62f + phaseSeed * 0.16f + ring * 0.5f) % 1f)
            val rippleAlpha = ((1f - cycle) * 92f).toInt().coerceIn(0, 100)
            ripplePaint.color = AndroidColor.argb(rippleAlpha, 210, 244, 255)
            ripplePaint.strokeWidth = (1.05f - cycle * 0.45f) * density
            val rx = drawSize * (0.20f + cycle * 0.38f)
            val ry = drawSize * (0.42f + cycle * 0.46f)
            val cyOffset = cycle * drawSize * 0.24f
            destRect.set(-rx, -ry * 0.72f + cyOffset, rx, ry * 0.92f + cyOffset)
            canvas.drawOval(destRect, ripplePaint)
        }

        // 3) Subtle water contact shadow + crisp realistic top-down Diplomatic Vessel sprite
        if (shipBitmap != null && !shipBitmap.isRecycled) {
            val aspect = shipBitmap.width.toFloat() / max(1, shipBitmap.height).toFloat()
            val bmpW = if (aspect >= 1f) drawSize else drawSize * aspect
            val bmpH = if (aspect >= 1f) drawSize / aspect else drawSize

            shadowPaint.alpha = 88
            shadowRect.set(
                -bmpW * 0.5f + 1.4f * density,
                -bmpH * 0.5f + 1.8f * density,
                bmpW * 0.5f + 1.4f * density,
                bmpH * 0.5f + 1.8f * density
            )
            canvas.drawBitmap(shipBitmap, null, shadowRect, shadowPaint)

            spritePaint.alpha = 255
            destRect.set(-bmpW * 0.5f, -bmpH * 0.5f, bmpW * 0.5f, bmpH * 0.5f)
            canvas.drawBitmap(shipBitmap, null, destRect, spritePaint)
        } else {
            endpointDotPaint.color = AndroidColor.argb(245, 224, 246, 255)
            canvas.drawCircle(0f, 0f, drawSize * 0.25f, endpointDotPaint)
        }

        canvas.restore()
    }
}
