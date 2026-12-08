package com.example.graphics

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import com.example.geo.WorldMapDocument
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import kotlin.coroutines.coroutineContext
import kotlin.math.roundToInt

/**
 * Campo de distância com sinal da costa (SDF) para o oceano do modo Ultra (Fase 1).
 *
 * Formato do bitmap ARGB_8888, com alpha fixo em 255 para o shader nunca receber
 * valores pré-multiplicados:
 *  - R,G: distância com sinal até a costa em 16 bits, no intervalo
 *         [-NEAR_RANGE_TEXELS, +NEAR_RANGE_TEXELS] texels. Positivo = oceano, negativo = terra.
 *         Decodificação no shader: ((R*256 + G) / 65535 - 0.5) * 2 * NEAR_RANGE_TEXELS
 *  - B: distância até a terra (só para o oceano) em 8 bits, em [0, FAR_RANGE_WORLD] unidades do mundo.
 *         Decodificação no shader: B * FAR_RANGE_WORLD
 *
 * O shader faz bilinear manual nos 4 vizinhos depois de decodificar cada amostra,
 * então o contorno continua definido em qualquer zoom, limitado só pela resolução do campo.
 */
object CoastSdf {
    const val NEAR_RANGE_TEXELS = 16f
    const val FAR_RANGE_WORLD = 400f

    // Pesos do chamfer em unidades de 1/3 de texel (aproximação 3-4 da distância euclidiana)
    private const val CHAMFER_UNIT = 3f
    private const val CHAMFER_ORTHO = 3
    private const val CHAMFER_DIAG = 4
    private const val CHAMFER_INF = 30000

    /** Largura do campo por tier; a altura segue a proporção do mundo. */
    fun resolutionWidthFor(qualityTier: Int): Int = when (qualityTier) {
        WorldTextureBaker.TIER_ULTRA -> 3072
        WorldTextureBaker.TIER_HIGH -> 2048
        WorldTextureBaker.TIER_MEDIUM -> 1280
        else -> 1024
    }

    /**
     * Gera o campo da costa. Pesado (algumas centenas de ms no Ultra), então roda em Dispatchers.Default.
     * Cancelável: verifica a coroutine entre as etapas.
     */
    suspend fun bake(doc: WorldMapDocument, qualityTier: Int): Bitmap = withContext(Dispatchers.Default) {
        val w = resolutionWidthFor(qualityTier)
        val h = (w * doc.height / doc.width).roundToInt().coerceAtLeast(2)
        val n = w * h

        val land = rasterizeLand(doc, w, h)
        coroutineContext.ensureActive()

        val ocean = BooleanArray(n) { !land[it] }
        val toLand = chamfer(land, w, h)     // distância de cada pixel até a terra (0 na terra)
        coroutineContext.ensureActive()
        val toOcean = chamfer(ocean, w, h)   // distância de cada pixel até o oceano (0 no oceano)
        coroutineContext.ensureActive()

        val texelWorld = 0.5f * (doc.width / w + doc.height / h)
        val out = IntArray(n)
        for (i in 0 until n) {
            val signedTexels = if (land[i]) {
                -(toOcean[i].toInt() / CHAMFER_UNIT)
            } else {
                toLand[i].toInt() / CHAMFER_UNIT
            }
            val nNorm = (signedTexels.coerceIn(-NEAR_RANGE_TEXELS, NEAR_RANGE_TEXELS) / NEAR_RANGE_TEXELS) * 0.5f + 0.5f
            val n16 = (nNorm * 65535f + 0.5f).toInt().coerceIn(0, 65535)

            val farWorld = if (land[i]) 0f else (toLand[i].toInt() / CHAMFER_UNIT) * texelWorld
            val far8 = ((farWorld / FAR_RANGE_WORLD).coerceIn(0f, 1f) * 255f + 0.5f).toInt()

            out[i] = (0xFF shl 24) or
                ((n16 ushr 8) shl 16) or
                ((n16 and 0xFF) shl 8) or
                far8
        }

        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        bmp.setPixels(out, 0, w, 0, 0, w, h)
        bmp
    }

    /** Máscara de terra rasterizada na resolução do campo (alpha >= 128 = terra). */
    private fun rasterizeLand(doc: WorldMapDocument, w: Int, h: Int): BooleanArray {
        val mask = Bitmap.createBitmap(w, h, Bitmap.Config.ALPHA_8)
        val canvas = Canvas(mask)
        canvas.scale(w / doc.width, h / doc.height)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.FILL
            color = Color.WHITE
        }
        canvas.drawPath(doc.allLandPath, paint)

        val px = IntArray(w * h)
        mask.getPixels(px, 0, w, 0, 0, w, h)
        mask.recycle()
        return BooleanArray(w * h) { ((px[it] ushr 24) and 0xFF) >= 128 }
    }

    /**
     * Distância de chamfer 8-vizinhos em duas passadas (ida e volta).
     * Seeds (true) têm distância 0. Valores em unidades de 1/CHAMFER_UNIT texel.
     */
    private fun chamfer(seed: BooleanArray, w: Int, h: Int): ShortArray {
        val d = ShortArray(w * h)
        for (i in d.indices) {
            d[i] = if (seed[i]) 0.toShort() else CHAMFER_INF.toShort()
        }

        for (y in 0 until h) {
            val row = y * w
            for (x in 0 until w) {
                val i = row + x
                var best = d[i].toInt()
                if (x > 0) best = minOf(best, d[i - 1] + CHAMFER_ORTHO)
                if (y > 0) {
                    val up = i - w
                    best = minOf(best, d[up] + CHAMFER_ORTHO)
                    if (x > 0) best = minOf(best, d[up - 1] + CHAMFER_DIAG)
                    if (x < w - 1) best = minOf(best, d[up + 1] + CHAMFER_DIAG)
                }
                d[i] = minOf(best, CHAMFER_INF).toShort()
            }
        }

        for (y in h - 1 downTo 0) {
            val row = y * w
            for (x in w - 1 downTo 0) {
                val i = row + x
                var best = d[i].toInt()
                if (x < w - 1) best = minOf(best, d[i + 1] + CHAMFER_ORTHO)
                if (y < h - 1) {
                    val down = i + w
                    best = minOf(best, d[down] + CHAMFER_ORTHO)
                    if (x < w - 1) best = minOf(best, d[down + 1] + CHAMFER_DIAG)
                    if (x > 0) best = minOf(best, d[down - 1] + CHAMFER_DIAG)
                }
                d[i] = minOf(best, CHAMFER_INF).toShort()
            }
        }
        return d
    }
}
