package com.example.geo

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.net.HttpURLConnection
import java.net.URL

/**
 * Loads ORBE's Natural Earth world country boundaries:
 * 1. Immediately returns cached Natural Earth GeoJSON if already downloaded, or the built-in fallback.
 * 2. Downloads and caches Natural Earth 1:110m admin-0 countries GeoJSON in the background.
 */
class WorldMapRepository(private val context: Context) {

    private val cacheFile: File
        get() = File(context.filesDir, "orbe_ne_110m_countries.geojson")

    private val naturalEarthUrls = listOf(
        "https://raw.githubusercontent.com/nvkelso/natural-earth-vector/master/geojson/ne_110m_admin_0_countries.geojson",
        "https://cdn.jsdelivr.net/gh/nvkelso/natural-earth-vector@master/geojson/ne_110m_admin_0_countries.geojson"
    )

    suspend fun loadInitialDocument(): WorldMapDocument = withContext(Dispatchers.Default) {
        val cached = runCatching {
            if (cacheFile.exists() && cacheFile.length() > 10_000L) {
                cacheFile.readText()
            } else {
                null
            }
        }.getOrNull()

        if (cached != null) {
            runCatching { GeoJsonParser.parseNaturalEarthGeoJson(cached, isFullDataset = true) }
                .getOrNull()
                ?.takeIf { it.countries.size >= 50 }
                ?.let { return@withContext it }
        }

        GeoJsonParser.parseNaturalEarthGeoJson(
            FallbackWorldData.buildGeoJsonString(),
            isFullDataset = false
        )
    }

    suspend fun fetchFullNaturalEarthIfNeeded(): WorldMapDocument? = withContext(Dispatchers.IO) {
        for (urlStr in naturalEarthUrls) {
            val downloaded = runCatching { downloadText(urlStr) }.getOrNull() ?: continue
            if (downloaded.length < 50_000) continue
            val doc = runCatching {
                GeoJsonParser.parseNaturalEarthGeoJson(downloaded, isFullDataset = true)
            }.getOrNull()
            if (doc != null && doc.countries.size >= 100) {
                runCatching {
                    val tmp = File(context.filesDir, "${cacheFile.name}.tmp")
                    tmp.writeText(downloaded, Charsets.UTF_8)
                    if (!tmp.renameTo(cacheFile)) {
                        cacheFile.delete()
                        tmp.renameTo(cacheFile)
                    }
                }
                return@withContext doc
            }
        }
        null
    }

    private fun downloadText(urlStr: String): String {
        val conn = (URL(urlStr).openConnection() as HttpURLConnection).apply {
            connectTimeout = 8_000
            readTimeout = 15_000
            requestMethod = "GET"
            setRequestProperty("Accept", "application/json")
        }
        try {
            if (conn.responseCode !in 200..299) {
                throw IllegalStateException("HTTP ${conn.responseCode}")
            }
            return conn.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
        } finally {
            conn.disconnect()
        }
    }
}
