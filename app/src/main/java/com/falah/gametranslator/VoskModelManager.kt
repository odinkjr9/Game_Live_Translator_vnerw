package com.falah.gametranslator

import android.content.Context
import java.io.BufferedInputStream
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.util.zip.ZipInputStream

object VoskModelManager {
    private const val ASSET_EN_PATH = "models/en"
    private const val EN_DIR_NAME = "vosk-model-small-en"
    private val EN_FALLBACK_URLS = listOf(
        "https://alphacephei.com/vosk/models/vosk-model-small-en-us-0.15.zip",
        "https://huggingface.co/alphacep/vosk-model-small-en-us-0.15/resolve/main/vosk-model-small-en-us-0.15.zip"
    )

    private const val ASSET_ID_PATH = "models/id"
    private const val ID_DIR_NAME = "vosk-model-small-id"
    private val ID_FALLBACK_URLS = listOf(
        "https://alphacephei.com/vosk/models/vosk-model-small-id-0.4.zip",
        "https://alphacephei.com/vosk/models/vosk-model-small-id-0.22.zip",
        "https://huggingface.co/alphacep/vosk-model-small-id-0.4/resolve/main/vosk-model-small-id-0.4.zip",
        "https://huggingface.co/alphacep/vosk-model-small-id-0.22/resolve/main/vosk-model-small-id-0.22.zip"
    )

    fun getEnglishModelDir(context: Context): File = File(context.filesDir, EN_DIR_NAME)
    fun getIndonesianModelDir(context: Context): File = File(context.filesDir, ID_DIR_NAME)

    fun isEnglishModelReady(context: Context): Boolean {
        val dir = getEnglishModelDir(context)
        return dir.exists() && dir.isDirectory && File(dir, "am/final.mdl").exists()
    }

    fun isIndonesianModelReady(context: Context): Boolean {
        val dir = getIndonesianModelDir(context)
        return dir.exists() && dir.isDirectory && File(dir, "am/final.mdl").exists()
    }

    fun areAllModelsReady(context: Context): Boolean {
        return isEnglishModelReady(context) && isIndonesianModelReady(context)
    }

    fun hasBundledAssets(context: Context): Boolean {
        return try {
            val enList = context.assets.list(ASSET_EN_PATH)
            val idList = context.assets.list(ASSET_ID_PATH)
            !enList.isNullOrEmpty() || !idList.isNullOrEmpty()
        } catch (_: Exception) {
            false
        }
    }

    fun ensureEnglishModelReady(
        context: Context,
        onProgress: (percent: Int, status: String) -> Unit
    ): Boolean {
        if (isEnglishModelReady(context)) {
            onProgress(100, "Paket Suara EN siap.")
            return true
        }

        onProgress(15, "Mengekstrak Paket Suara EN...")
        val enDir = getEnglishModelDir(context)
        if (copyAssetFolderRecursive(context, ASSET_EN_PATH, enDir) && isEnglishModelReady(context)) {
            onProgress(100, "Paket Suara EN siap!")
            return true
        }

        for (url in EN_FALLBACK_URLS) {
            val ok = downloadAndExtractFallback(context, url, "vosk_en.zip", enDir, 20, 98, onProgress)
            if (ok) {
                onProgress(100, "Paket Suara EN siap!")
                return true
            }
        }
        onProgress(0, "Gagal mengunduh Paket Suara EN")
        return false
    }

    fun ensureIndonesianModelReady(
        context: Context,
        onProgress: (percent: Int, status: String) -> Unit
    ): Boolean {
        if (isIndonesianModelReady(context)) {
            onProgress(100, "Paket Suara ID siap.")
            return true
        }

        onProgress(15, "Mengekstrak Paket Suara ID...")
        val idDir = getIndonesianModelDir(context)
        if (copyAssetFolderRecursive(context, ASSET_ID_PATH, idDir) && isIndonesianModelReady(context)) {
            onProgress(100, "Paket Suara ID siap!")
            return true
        }

        for (url in ID_FALLBACK_URLS) {
            val ok = downloadAndExtractFallback(context, url, "vosk_id.zip", idDir, 20, 98, onProgress)
            if (ok) {
                onProgress(100, "Paket Suara ID siap!")
                return true
            }
        }
        onProgress(0, "Gagal mengunduh Paket Suara ID")
        return false
    }

    fun ensureAllModelsReady(
        context: Context,
        onProgress: (percent: Int, status: String) -> Unit
    ): Boolean {
        val enOk = ensureEnglishModelReady(context) { pct, st ->
            onProgress(pct / 2, st)
        }
        if (!enOk) return false
        val idOk = ensureIndonesianModelReady(context) { pct, st ->
            onProgress(50 + pct / 2, st)
        }
        if (idOk) {
            onProgress(100, "Paket Suara EN & ID siap!")
        }
        return idOk
    }

    private fun copyAssetFolderRecursive(
        context: Context,
        assetPath: String,
        destDir: File
    ): Boolean {
        return try {
            val entries = context.assets.list(assetPath) ?: return false
            if (entries.isEmpty()) {
                destDir.parentFile?.mkdirs()
                context.assets.open(assetPath).use { input ->
                    FileOutputStream(destDir).use { output ->
                        val buf = ByteArray(32 * 1024)
                        var len: Int
                        while (input.read(buf).also { len = it } != -1) {
                            output.write(buf, 0, len)
                        }
                    }
                }
            } else {
                if (!destDir.exists()) destDir.mkdirs()
                for (entry in entries) {
                    if (!copyAssetFolderRecursive(context, "$assetPath/$entry", File(destDir, entry))) {
                        return false
                    }
                }
            }
            true
        } catch (_: Exception) {
            false
        }
    }

    private fun downloadAndExtractFallback(
        context: Context,
        urlStr: String,
        cacheZipName: String,
        targetDir: File,
        startPct: Int,
        endPct: Int,
        onProgress: (percent: Int, status: String) -> Unit
    ): Boolean {
        val zipFile = File(context.cacheDir, cacheZipName)
        var conn: HttpURLConnection? = null
        return try {
            onProgress(startPct, "Mengunduh model suara...")
            conn = (URL(urlStr).openConnection() as HttpURLConnection).apply {
                connectTimeout = 20000
                readTimeout = 60000
                instanceFollowRedirects = true
                setRequestProperty("User-Agent", "Mozilla/5.0 (Linux; Android 14)")
            }
            if (conn.responseCode != HttpURLConnection.HTTP_OK) return false

            val totalBytes = conn.contentLength.takeIf { it > 0 } ?: (40 * 1024 * 1024)
            var downloaded = 0L

            BufferedInputStream(conn.inputStream).use { input ->
                FileOutputStream(zipFile).use { output ->
                    val buffer = ByteArray(16 * 1024)
                    var read: Int
                    while (input.read(buffer).also { read = it } != -1) {
                        output.write(buffer, 0, read)
                        downloaded += read
                        val span = (endPct - startPct).coerceAtLeast(1)
                        val pct = startPct + ((downloaded * span) / totalBytes).toInt().coerceIn(0, span)
                        onProgress(pct, "Unduh Paket Suara... ${downloaded / (1024 * 1024)}MB")
                    }
                }
            }

            if (zipFile.length() < 5_000_000L) {
                zipFile.delete()
                return false
            }

            if (targetDir.exists()) targetDir.deleteRecursively()
            targetDir.mkdirs()

            ZipInputStream(BufferedInputStream(zipFile.inputStream())).use { zis ->
                var entry = zis.nextEntry
                val buf = ByteArray(16 * 1024)
                while (entry != null) {
                    val slashIdx = entry.name.indexOf('/')
                    val rel = if (slashIdx >= 0) entry.name.substring(slashIdx + 1) else entry.name
                    if (rel.isNotEmpty()) {
                        val outFile = File(targetDir, rel)
                        val canonRoot = targetDir.canonicalPath + File.separator
                        if (!outFile.canonicalPath.startsWith(canonRoot) && outFile.canonicalPath != targetDir.canonicalPath) {
                            throw SecurityException("Invalid zip entry")
                        }
                        if (entry.isDirectory) {
                            outFile.mkdirs()
                        } else {
                            outFile.parentFile?.mkdirs()
                            FileOutputStream(outFile).use { fos ->
                                var len: Int
                                while (zis.read(buf).also { len = it } != -1) {
                                    fos.write(buf, 0, len)
                                }
                            }
                        }
                    }
                    zis.closeEntry()
                    entry = zis.nextEntry
                }
            }
            zipFile.delete()
            File(targetDir, "am/final.mdl").exists()
        } catch (_: Exception) {
            false
        } finally {
            conn?.disconnect()
        }
    }
}
