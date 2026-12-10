package com.example.graphics

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Matrix
import android.graphics.Paint
import androidx.annotation.DrawableRes
import com.example.R
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Holds crisp transparent top-down sprites for ORBE's diplomatic transport fleet:
 * - Presidential Jet (white & champagne gold, facing straight UP / 0°)
 * - Diplomatic Vessel (realistic white/navy/gold ship, facing straight UP / 0°)
 *
 * Textures are generated via Nano Banana on a pure chroma-key #00FF00 background and
 * decoded once off the main thread with smooth edge feathering and green-spill removal.
 */
data class DiplomaticVehicleSprites(
    val plane: Bitmap?,
    val ship: Bitmap?
)

class DiplomaticVehicleRepository(private val appContext: Context) {

    @Volatile
    private var cachedSprites: DiplomaticVehicleSprites? = null

    private val _isLoaded = MutableStateFlow(false)
    val isLoaded: StateFlow<Boolean> = _isLoaded.asStateFlow()

    fun currentSprites(): DiplomaticVehicleSprites? = cachedSprites

    suspend fun ensureLoaded(): DiplomaticVehicleSprites = withContext(Dispatchers.IO) {
        val existing = cachedSprites
        if (existing != null &&
            existing.plane != null && !existing.plane.isRecycled &&
            existing.ship != null && !existing.ship.isRecycled
        ) {
            _isLoaded.value = true
            return@withContext existing
        }

        val planeBmp = decodeChromaKeySprite(
            resId = R.drawable.img_diplomatic_plane_1796867342275,
            targetMaxDim = 224
        )
        val shipBmp = decodeChromaKeySprite(
            resId = R.drawable.img_diplomatic_ship_1796867342892,
            targetMaxDim = 224
        )

        val result = DiplomaticVehicleSprites(plane = planeBmp, ship = shipBmp)
        cachedSprites = result
        _isLoaded.value = true
        result
    }

    fun release() {
        val current = cachedSprites
        cachedSprites = null
        _isLoaded.value = false
        current?.plane?.takeIf { !it.isRecycled }?.recycle()
        current?.ship?.takeIf { !it.isRecycled }?.recycle()
    }

    private fun decodeChromaKeySprite(@DrawableRes resId: Int, targetMaxDim: Int): Bitmap? {
        val boundsOpts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeResource(appContext.resources, resId, boundsOpts)
        val rawW = boundsOpts.outWidth
        val rawH = boundsOpts.outHeight
        if (rawW <= 0 || rawH <= 0) return null

        var sampleSize = 1
        while ((rawW / sampleSize) > 512 || (rawH / sampleSize) > 512) {
            sampleSize *= 2
        }

        val decodeOpts = BitmapFactory.Options().apply {
            inSampleSize = sampleSize
            inPreferredConfig = Bitmap.Config.ARGB_8888
            inMutable = true
        }
        val decoded = BitmapFactory.decodeResource(appContext.resources, resId, decodeOpts) ?: return null
        val src = if (decoded.config == Bitmap.Config.ARGB_8888 && decoded.isMutable) {
            decoded
        } else {
            val copy = decoded.copy(Bitmap.Config.ARGB_8888, true)
            decoded.recycle()
            copy
        }

        val w = src.width
        val h = src.height
        val pixels = IntArray(w * h)
        src.getPixels(pixels, 0, w, 0, 0, w, h)

        var minX = w
        var minY = h
        var maxX = -1
        var maxY = -1

        for (y in 0 until h) {
            val rowOffset = y * w
            for (x in 0 until w) {
                val argb = pixels[rowOffset + x]
                var r = (argb ushr 16) and 0xFF
                var g = (argb ushr 8) and 0xFF
                var b = argb and 0xFF

                // Measure pure chroma-key green dominance over red and blue
                val maxRB = max(r, b)
                val greenExcess = g - maxRB

                val alpha: Int = when {
                    greenExcess >= 58 && g >= 115 -> 0
                    greenExcess >= 22 && g >= 85 -> {
                        val t = ((greenExcess - 22f) / 36f).coerceIn(0f, 1f)
                        ((1f - t) * 255f).roundToInt().coerceIn(0, 255)
                    }
                    else -> 255
                }

                if (alpha == 0) {
                    pixels[rowOffset + x] = 0
                } else {
                    // Suppress green edge spill on translucent fringe pixels so hull/wings stay crisp
                    if (greenExcess > 12) {
                        val spill = (greenExcess - 12).coerceAtMost(g)
                        g = (g - (spill * 0.85f).roundToInt()).coerceAtLeast(maxRB)
                        // Slightly brighten neutralized white/gold fringe pixels
                        val lift = (spill * 0.12f).roundToInt()
                        r = (r + lift).coerceAtMost(255)
                        b = (b + lift).coerceAtMost(255)
                    }
                    pixels[rowOffset + x] = (alpha shl 24) or (r shl 16) or (g shl 8) or b
                    if (alpha > 28) {
                        if (x < minX) minX = x
                        if (x > maxX) maxX = x
                        if (y < minY) minY = y
                        if (y > maxY) maxY = y
                    }
                }
            }
        }

        src.setPixels(pixels, 0, w, 0, 0, w, h)

        if (maxX <= minX || maxY <= minY) {
            return src
        }

        // Crop cleanly to the centered vehicle silhouette with a 6% safety margin
        val cropW = maxX - minX + 1
        val cropH = maxY - minY + 1
        val pad = max(4, (max(cropW, cropH) * 0.06f).roundToInt())
        val left = max(0, minX - pad)
        val top = max(0, minY - pad)
        val right = min(w, maxX + 1 + pad)
        val bottom = min(h, maxY + 1 + pad)
        val finalW = (right - left).coerceAtLeast(1)
        val finalH = (bottom - top).coerceAtLeast(1)

        val scale = min(1f, targetMaxDim.toFloat() / max(finalW, finalH).toFloat())
        val outW = max(1, (finalW * scale).roundToInt())
        val outH = max(1, (finalH * scale).roundToInt())

        val out = Bitmap.createBitmap(outW, outH, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(out)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
        val matrix = Matrix().apply {
            postTranslate(-left.toFloat(), -top.toFloat())
            postScale(scale, scale)
        }
        canvas.drawBitmap(src, matrix, paint)
        src.recycle()
        return out
    }
}
