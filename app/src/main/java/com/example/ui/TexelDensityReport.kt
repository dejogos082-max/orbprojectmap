package com.example.ui

import java.util.Locale
import kotlin.math.max

/**
 * Fase 0 (medição): relatório de densidade de texels por pixel de tela, mostrado no overlay de debug do mapa.
 *
 * fator = (texels por unidade do mundo) / (pixels de tela por unidade do mundo)
 *  - fator >= 1,00: cerca de 1 texel por pixel, imagem nítida
 *  - fator <  1,00: a textura está sendo esticada e aparece borrada
 */
object TexelDensityReport {

    fun build(
        zoomPxPerUnit: Float,
        worldWidth: Float,
        terrainTexelsWide: Int?,
        sdfTexelsWide: Int?,
        tileTexelsWide: Int?,
        tileWorldWidth: Float
    ): List<String> {
        val zoom = max(zoomPxPerUnit, 1e-6f)

        fun factor(texelsWide: Int, worldW: Float): Float = (texelsWide / worldW) / zoom
        fun fmt(v: Float): String = String.format(Locale.US, "%.2f", v)

        val lines = ArrayList<String>(6)
        lines.add(String.format(Locale.US, "zoom %.3f px/unidade", zoomPxPerUnit))
        lines.add(
            if (terrainTexelsWide != null) "terreno global  ${fmt(factor(terrainTexelsWide, worldWidth))}"
            else "terreno global  n/d"
        )
        lines.add(
            if (tileTexelsWide != null) "tile HD         ${fmt(factor(tileTexelsWide, tileWorldWidth))}"
            else "tile HD         inativa"
        )
        lines.add(
            if (sdfTexelsWide != null) "oceano (SDF)    ${fmt(factor(sdfTexelsWide, worldWidth))}"
            else "oceano (SDF)    n/d"
        )
        lines.add("contorno       vetor 1dp")
        lines.add("fator>=1 nitido, <1 borrado")
        return lines
    }
}
