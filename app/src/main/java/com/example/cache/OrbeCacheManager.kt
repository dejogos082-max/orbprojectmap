package com.example.cache

import android.app.ActivityManager
import android.content.Context
import android.graphics.Bitmap
import android.os.Build
import android.util.Log
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.util.zip.CRC32
import java.util.zip.Deflater
import java.util.zip.DeflaterOutputStream
import java.util.zip.InflaterInputStream

/**
 * Dynamic device memory budget estimated via ActivityManager so ORBE never loads
 * the whole planet in high resolution into RAM simultaneously.
 */
data class DeviceMemoryBudget(
    val totalRamMb: Long,
    val availRamMb: Long,
    val memoryClassMb: Int,
    val isLowRamDevice: Boolean,
    val maxRegionalTilesInRam: Int,
    val maxRegionalTilesOnDisk: Int
)

/**
 * Real diagnostic snapshot exposed inside the discreet diagnostics panel.
 */
data class CacheDiagnostics(
    val isWarmHit: Boolean = false,
    val diskBytes: Long = 0L,
    val cachedArtifacts: Int = 0,
    val ramTilesLoaded: Int = 0,
    val ramTilesMax: Int = 12,
    val lastInitMs: Long = 0L,
    val recoveryCount: Int = 0,
    val lastError: String? = null,
    val activeTextureResolution: String = "",
    val validatedCountries: Int = 0,
    val totalCountries: Int = 0,
    val fallbackActive: Boolean = false,
    val fallbackReason: String? = null,
    val coastSdfWidth: Int = 0,
    val cachedSatelliteCapitals: Int = 0
)

/**
 * Atomic, versioned, CRC32-validated persistent disk cache stored strictly in Android's
 * private app cache directory (no storage permissions required).
 *
 * Format (.orb):
 * - 4B magic ("ORBB")
 * - 2B format version (1)
 * - 2B bitmap config (0 = RGB_565, 1 = ARGB_8888)
 * - 4B width, 4B height
 * - 4B CRC32 of raw uncompressed pixel bytes
 * - 4B raw byte length
 * - Deflate-compressed raw pixel buffer
 *
 * Writes always stage to *.tmp, validate free space & flush, and atomically rename.
 * Corrupted/partial files or outdated schema/dataset fingerprints are automatically
 * quarantined and rebuilt without touching user preferences or GeoJSON data.
 */
class OrbeCacheManager(
    private val context: Context,
    private val schemaVersion: Int = CURRENT_SCHEMA_VERSION,
    private val appVersionCode: Long = readAppVersionCode(context)
) {

    companion object {
        private const val TAG = "OrbeCacheManager"
        const val CURRENT_SCHEMA_VERSION = 10
        private const val MAGIC = 0x4F524242 // "ORBB"
        private const val FORMAT_VERSION: Short = 1
        private const val CONFIG_RGB_565: Short = 0
        private const val CONFIG_ARGB_8888: Short = 1
        private const val MIN_FREE_SPACE_BYTES = 20L * 1024L * 1024L // 20 MB safety floor
        private const val MANIFEST_NAME = "cache_manifest.json"
        private const val TILES_SUBDIR = "tiles"

        private fun readAppVersionCode(context: Context): Long {
            return runCatching {
                val pm = context.packageManager
                val pkgInfo = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    pm.getPackageInfo(
                        context.packageName,
                        android.content.pm.PackageManager.PackageInfoFlags.of(0)
                    )
                } else {
                    @Suppress("DEPRECATION")
                    pm.getPackageInfo(context.packageName, 0)
                }
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                    pkgInfo.longVersionCode
                } else {
                    @Suppress("DEPRECATION")
                    pkgInfo.versionCode.toLong()
                }
            }.getOrDefault(1L)
        }
    }

    val rootDir: File = File(context.cacheDir, "orbe_cache")
    val tilesDir: File = File(rootDir, TILES_SUBDIR)
    private val manifestFile: File = File(rootDir, MANIFEST_NAME)

    @Volatile
    private var recoveryCounter: Int = 0

    @Volatile
    private var lastErrorMessage: String? = null

    fun estimateMemoryBudget(): DeviceMemoryBudget {
        val am = context.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager
        val memInfo = ActivityManager.MemoryInfo()
        val hasMemInfo = runCatching { am?.getMemoryInfo(memInfo) }.isSuccess
        val totalMb = if (hasMemInfo && memInfo.totalMem > 0L) memInfo.totalMem / (1024L * 1024L) else 4096L
        val availMb = if (hasMemInfo && memInfo.availMem > 0L) memInfo.availMem / (1024L * 1024L) else 1536L
        val memClass = runCatching { am?.memoryClass ?: 256 }.getOrDefault(256)
        val isLowRam = runCatching { am?.isLowRamDevice ?: false }.getOrDefault(false)

        // Each 512x512 ARGB_8888 regional HD tile uses ~1.0 MB of RAM.
        // Keep RAM footprint strictly bounded per device class.
        val maxRamTiles = when {
            isLowRam || totalMb < 2500L || memClass < 192 -> 6
            totalMb < 4500L || memClass < 256 -> 12
            totalMb < 7000L -> 16
            else -> 22
        }
        val maxDiskTiles = if (isLowRam) 24 else 40
        return DeviceMemoryBudget(
            totalRamMb = totalMb,
            availRamMb = availMb,
            memoryClassMb = memClass,
            isLowRamDevice = isLowRam,
            maxRegionalTilesInRam = maxRamTiles,
            maxRegionalTilesOnDisk = maxDiskTiles
        )
    }

    /**
     * Quick non-blocking check used on startup to decide whether warm-start can bypass
     * the full step-by-step loading overlay.
     */
    fun hasValidWarmCache(
        datasetFingerprint: String,
        qualityTier: Int,
        requireHeightMap: Boolean = false,
        requireCoastSdf: Boolean = false
    ): Boolean {
        if (!manifestFile.exists()) return false
        val manifest = readManifest() ?: return false
        if (!manifestMatches(manifest, datasetFingerprint)) return false
        val bathy = artifactFile(bathymetryKey())
        val terrain = artifactFile(globalTerrainKey(qualityTier))
        if (!bathy.exists() || bathy.length() <= 64L || !terrain.exists() || terrain.length() <= 64L) {
            return false
        }
        if (requireHeightMap) {
            val hFile = artifactFile(globalHeightKey(qualityTier))
            if (!hFile.exists() || hFile.length() <= 64L) return false
        }
        if (requireCoastSdf) {
            val sdfFile = artifactFile(coastSdfKey(qualityTier))
            if (!sdfFile.exists() || sdfFile.length() <= 64L) return false
        }
        return true
    }

    /**
     * Validates cache directory & manifest against current schema/app/dataset version.
     * Cleans orphan .tmp files and invalidates stale artifacts safely without touching
     * user data or GeoJSON files.
     *
     * @return true if existing cache matched and stayed intact; false if it was initialized/rebuilt.
     */
    suspend fun prepareAndValidate(datasetFingerprint: String): Boolean = withContext(Dispatchers.IO) {
        ensureDirectories()
        cleanOrphanTempFiles(rootDir)
        cleanOrphanTempFiles(tilesDir)

        val existing = readManifest()
        if (existing != null && manifestMatches(existing, datasetFingerprint)) {
            return@withContext true
        }

        if (existing != null) {
            recoveryCounter++
            Log.i(TAG, "Cache invalidated due to version/dataset change; clearing stale derived files")
        }
        clearDerivedCacheFiles()
        writeManifest(datasetFingerprint)
        false
    }

    /**
     * Explicit user-triggered or error-triggered recovery: wipes ONLY derived cache files
     * and writes a fresh manifest for the current dataset.
     */
    suspend fun clearAllDerivedCache(datasetFingerprint: String? = null) = withContext(Dispatchers.IO) {
        ensureDirectories()
        clearDerivedCacheFiles()
        recoveryCounter++
        if (datasetFingerprint != null) {
            writeManifest(datasetFingerprint)
        }
    }

    fun bathymetryKey(): String = "bathymetry_global"

    fun globalTerrainKey(qualityTier: Int): String = "terrain_global_q$qualityTier"

    fun globalHeightKey(qualityTier: Int): String = "terrain_height_q$qualityTier"

    fun coastSdfKey(qualityTier: Int): String = "coast_sdf_q$qualityTier"

    fun regionalTileKey(row: Int, col: Int, qualityTier: Int): String =
        "$TILES_SUBDIR/tile_r${row}_c${col}_q$qualityTier"

    suspend fun loadBitmap(key: String): Bitmap? = withContext(Dispatchers.IO) {
        val file = artifactFile(key)
        if (!file.exists() || file.length() < 24L) return@withContext null

        val decoded = runCatching { decodeOrbBitmap(file) }.onFailure { err ->
            lastErrorMessage = "Cache corrompido ($key): ${err.message}"
            Log.w(TAG, "Corrupted cache entry $key; deleting for clean rebuild", err)
        }.getOrNull()

        if (decoded == null) {
            recoveryCounter++
            runCatching { file.delete() }
        }
        decoded
    }

    suspend fun saveBitmapAtomic(
        key: String,
        bitmap: Bitmap,
        datasetFingerprint: String,
        maxDiskTiles: Int = 36
    ): Boolean = withContext(Dispatchers.IO) {
        ensureDirectories()
        val usable = runCatching { rootDir.usableSpace }.getOrDefault(Long.MAX_VALUE)
        if (usable < MIN_FREE_SPACE_BYTES) {
            lastErrorMessage = "Espaço insuficiente para gravar cache"
            Log.w(TAG, "Skipping cache write for $key: low disk space ($usable bytes)")
            return@withContext false
        }

        val target = artifactFile(key)
        target.parentFile?.mkdirs()
        val tmp = File(target.parentFile, "${target.name}.tmp")

        val success = runCatching {
            writeOrbBitmap(tmp, bitmap)
            // Verify staged file header before atomic swap
            if (!tmp.exists() || tmp.length() < 24L) {
                throw IllegalStateException("Staged cache file empty")
            }
            atomicReplace(tmp, target)
            if (!manifestFile.exists()) {
                writeManifest(datasetFingerprint)
            }
            if (key.startsWith("$TILES_SUBDIR/")) {
                pruneExcessDiskTiles(maxDiskTiles)
            }
            true
        }.onFailure { err ->
            lastErrorMessage = "Falha ao gravar cache ($key): ${err.message}"
            Log.w(TAG, "Failed atomic cache write for $key", err)
            runCatching { tmp.delete() }
        }.getOrDefault(false)

        success
    }

    fun collectDiagnostics(
        isWarmHit: Boolean,
        ramTilesLoaded: Int,
        ramTilesMax: Int,
        lastInitMs: Long
    ): CacheDiagnostics {
        var bytes = 0L
        var count = 0
        fun scan(dir: File) {
            val list = dir.listFiles() ?: return
            for (f in list) {
                if (f.isDirectory) {
                    scan(f)
                } else if (f.name.endsWith(".orb")) {
                    bytes += f.length()
                    count++
                }
            }
        }
        if (rootDir.exists()) scan(rootDir)
        return CacheDiagnostics(
            isWarmHit = isWarmHit,
            diskBytes = bytes,
            cachedArtifacts = count,
            ramTilesLoaded = ramTilesLoaded,
            ramTilesMax = ramTilesMax,
            lastInitMs = lastInitMs,
            recoveryCount = recoveryCounter,
            lastError = lastErrorMessage
        )
    }

    private fun artifactFile(key: String): File = File(rootDir, "$key.orb")

    private fun ensureDirectories() {
        if (!rootDir.exists()) rootDir.mkdirs()
        if (!tilesDir.exists()) tilesDir.mkdirs()
    }

    private fun cleanOrphanTempFiles(dir: File) {
        val files = dir.listFiles() ?: return
        for (f in files) {
            if (f.isFile && f.name.endsWith(".tmp")) {
                runCatching { f.delete() }
            }
        }
    }

    private fun clearDerivedCacheFiles() {
        fun purge(dir: File) {
            val files = dir.listFiles() ?: return
            for (f in files) {
                if (f.isDirectory) {
                    purge(f)
                } else {
                    runCatching { f.delete() }
                }
            }
        }
        if (rootDir.exists()) purge(rootDir)
    }

    private fun readManifest(): JSONObject? {
        if (!manifestFile.exists() || manifestFile.length() == 0L) return null
        return runCatching {
            JSONObject(manifestFile.readText(Charsets.UTF_8))
        }.onFailure {
            recoveryCounter++
            runCatching { manifestFile.delete() }
        }.getOrNull()
    }

    private fun manifestMatches(manifest: JSONObject, datasetFingerprint: String): Boolean {
        return manifest.optInt("schemaVersion", -1) == schemaVersion &&
            manifest.optLong("appVersionCode", -1L) == appVersionCode &&
            manifest.optString("datasetFingerprint", "") == datasetFingerprint
    }

    private fun writeManifest(datasetFingerprint: String) {
        ensureDirectories()
        val json = JSONObject().apply {
            put("schemaVersion", schemaVersion)
            put("appVersionCode", appVersionCode)
            put("datasetFingerprint", datasetFingerprint)
            put("updatedAtMs", System.currentTimeMillis())
        }
        val tmp = File(rootDir, "$MANIFEST_NAME.tmp")
        runCatching {
            tmp.writeText(json.toString(), Charsets.UTF_8)
            atomicReplace(tmp, manifestFile)
        }.onFailure {
            runCatching { tmp.delete() }
        }
    }

    private fun atomicReplace(tmp: File, target: File) {
        if (tmp.renameTo(target)) return
        // Fallback when target exists on filesystems that do not overwrite in renameTo
        if (target.exists() && !target.delete()) {
            throw IllegalStateException("Cannot replace existing cache file ${target.name}")
        }
        if (!tmp.renameTo(target)) {
            throw IllegalStateException("Atomic rename failed for ${target.name}")
        }
    }

    private fun pruneExcessDiskTiles(maxTiles: Int) {
        val list = tilesDir.listFiles { f -> f.isFile && f.name.endsWith(".orb") } ?: return
        if (list.size <= maxTiles) return
        list.sortBy { it.lastModified() }
        val toDelete = list.size - maxTiles
        for (i in 0 until toDelete) {
            runCatching { list[i].delete() }
        }
    }

    private fun writeOrbBitmap(dest: File, bitmap: Bitmap) {
        val configCode = when (bitmap.config) {
            Bitmap.Config.RGB_565 -> CONFIG_RGB_565
            Bitmap.Config.ARGB_8888 -> CONFIG_ARGB_8888
            else -> throw IllegalArgumentException("Unsupported bitmap config: ${bitmap.config}")
        }
        val w = bitmap.width
        val h = bitmap.height
        val pixels = IntArray(w * h)
        bitmap.getPixels(pixels, 0, w, 0, 0, w, h)

        val rawBytes: ByteArray = if (configCode == CONFIG_RGB_565) {
            ByteArray(pixels.size * 2).also { out ->
                var o = 0
                for (i in pixels.indices) {
                    val c = pixels[i]
                    val r = (c shr 16) and 0xFF
                    val g = (c shr 8) and 0xFF
                    val b = c and 0xFF
                    val rgb565 = ((r and 0xF8) shl 8) or ((g and 0xFC) shl 3) or (b ushr 3)
                    out[o++] = (rgb565 ushr 8).toByte()
                    out[o++] = (rgb565 and 0xFF).toByte()
                }
            }
        } else {
            ByteArray(pixels.size * 4).also { out ->
                var o = 0
                for (i in pixels.indices) {
                    val c = pixels[i]
                    out[o++] = (c ushr 24).toByte()
                    out[o++] = (c ushr 16).toByte()
                    out[o++] = (c ushr 8).toByte()
                    out[o++] = c.toByte()
                }
            }
        }

        val byteCount = rawBytes.size
        val crc = CRC32().apply { update(rawBytes) }.value.toInt()

        FileOutputStream(dest).use { fos ->
            BufferedOutputStream(fos, 32 * 1024).use { bos ->
                val dos = DataOutputStream(bos)
                dos.writeInt(MAGIC)
                dos.writeShort(FORMAT_VERSION.toInt())
                dos.writeShort(configCode.toInt())
                dos.writeInt(w)
                dos.writeInt(h)
                dos.writeInt(crc)
                dos.writeInt(byteCount)
                dos.flush()

                // Fast Deflate level 1 gives ~3x compression with minimal CPU overhead
                val deflater = Deflater(Deflater.BEST_SPEED)
                DeflaterOutputStream(bos, deflater, 32 * 1024).use { zos ->
                    zos.write(rawBytes)
                    zos.finish()
                }
                deflater.end()
            }
            runCatching { fos.fd.sync() }
        }
    }

    private fun decodeOrbBitmap(file: File): Bitmap {
        FileInputStream(file).use { fis ->
            BufferedInputStream(fis, 32 * 1024).use { bis ->
                val dis = DataInputStream(bis)
                val magic = dis.readInt()
                if (magic != MAGIC) throw IllegalStateException("Bad magic")
                val version = dis.readShort()
                if (version != FORMAT_VERSION) throw IllegalStateException("Unsupported format $version")
                val configCode = dis.readShort()
                val w = dis.readInt()
                val h = dis.readInt()
                val expectedCrc = dis.readInt()
                val expectedLen = dis.readInt()

                if (w <= 0 || h <= 0 || w > 4096 || h > 4096) {
                    throw IllegalStateException("Invalid dimensions ${w}x${h}")
                }
                val config = when (configCode) {
                    CONFIG_RGB_565 -> Bitmap.Config.RGB_565
                    CONFIG_ARGB_8888 -> Bitmap.Config.ARGB_8888
                    else -> throw IllegalStateException("Unknown config $configCode")
                }
                val bytesPerPx = if (config == Bitmap.Config.RGB_565) 2 else 4
                if (expectedLen != w * h * bytesPerPx) {
                    throw IllegalStateException("Length mismatch $expectedLen vs ${w * h * bytesPerPx}")
                }

                val baos = ByteArrayOutputStream(expectedLen)
                InflaterInputStream(bis).use { zis ->
                    val chunk = ByteArray(32 * 1024)
                    while (true) {
                        val read = zis.read(chunk)
                        if (read <= 0) break
                        baos.write(chunk, 0, read)
                        if (baos.size() > expectedLen) {
                            throw IllegalStateException("Decompressed payload overflow")
                        }
                    }
                }
                val rawBytes = baos.toByteArray()
                if (rawBytes.size != expectedLen) {
                    throw IllegalStateException("Truncated payload ${rawBytes.size} != $expectedLen")
                }

                val actualCrc = CRC32().apply { update(rawBytes) }.value.toInt()
                if (actualCrc != expectedCrc) {
                    throw IllegalStateException("CRC32 mismatch")
                }

                val pixels = IntArray(w * h)
                if (configCode == CONFIG_RGB_565) {
                    var o = 0
                    for (i in pixels.indices) {
                        val hi = rawBytes[o++].toInt() and 0xFF
                        val lo = rawBytes[o++].toInt() and 0xFF
                        val rgb565 = (hi shl 8) or lo
                        val r5 = (rgb565 ushr 11) and 0x1F
                        val g6 = (rgb565 ushr 5) and 0x3F
                        val b5 = rgb565 and 0x1F
                        val r = (r5 shl 3) or (r5 ushr 2)
                        val g = (g6 shl 2) or (g6 ushr 4)
                        val b = (b5 shl 3) or (b5 ushr 2)
                        pixels[i] = (0xFF shl 24) or (r shl 16) or (g shl 8) or b
                    }
                } else {
                    var o = 0
                    for (i in pixels.indices) {
                        val a = rawBytes[o++].toInt() and 0xFF
                        val r = rawBytes[o++].toInt() and 0xFF
                        val g = rawBytes[o++].toInt() and 0xFF
                        val b = rawBytes[o++].toInt() and 0xFF
                        pixels[i] = (a shl 24) or (r shl 16) or (g shl 8) or b
                    }
                }

                val bmp = Bitmap.createBitmap(w, h, config)
                bmp.setPixels(pixels, 0, w, 0, 0, w, h)
                bmp.setHasMipMap(true)
                return bmp
            }
        }
    }
}
