package com.falah.gametranslator

import android.content.Context
import com.google.android.gms.tasks.Tasks
import com.google.mlkit.common.model.DownloadConditions
import com.google.mlkit.nl.translate.TranslateLanguage
import com.google.mlkit.nl.translate.Translation
import com.google.mlkit.nl.translate.Translator
import com.google.mlkit.nl.translate.TranslatorOptions
import org.json.JSONArray
import java.io.BufferedReader
import java.io.InputStreamReader
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.util.concurrent.Callable
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

object TranslationHelper {

    @Volatile
    var isOnDeviceReady: Boolean = false
        private set

    private val initStarted = AtomicBoolean(false)

    @Volatile
    private var enToIdLocal: Translator? = null

    @Volatile
    private var idToEnLocal: Translator? = null

    private val racePool = Executors.newCachedThreadPool { r ->
        Thread(r, "LowPingRacePool").apply { isDaemon = true }
    }

    private val gameAsrCorrections: List<Pair<Regex, String>> = listOf(
        Regex("\\b(revive|re vive|re-vive)\\s+me\\b", RegexOption.IGNORE_CASE) to "revive me",
        Regex("\\bheel\\s+me\\b", RegexOption.IGNORE_CASE) to "heal me",
        Regex("\\bcover\\s+my\\s+six\\b", RegexOption.IGNORE_CASE) to "watch my back",
        Regex("\\bwatch\\s+your\\s+sex\\b", RegexOption.IGNORE_CASE) to "watch your six",
        Regex("\\bbehind\\s+you\\b", RegexOption.IGNORE_CASE) to "behind you",
        Regex("\\bhe's\\s+wan\\b|\\bhes\\s+wan\\b", RegexOption.IGNORE_CASE) to "he's one",
        Regex("\\bwan\\s+shot\\b", RegexOption.IGNORE_CASE) to "one shot",
        Regex("\\blet's\\s+go\\b|\\blets\\s+go\\b", RegexOption.IGNORE_CASE) to "let's go",
        Regex("\\bwhat's\\s+up\\b|\\bwhats\\s+up\\b", RegexOption.IGNORE_CASE) to "what's up",
        Regex("\\bno\\s+cap\\b", RegexOption.IGNORE_CASE) to "no cap",
        Regex("\\bfor\\s+real\\b", RegexOption.IGNORE_CASE) to "for real",
        Regex("\\bmy\\s+bed\\b", RegexOption.IGNORE_CASE) to "my bad",
        Regex("\\bgood\\s+game\\b", RegexOption.IGNORE_CASE) to "good game",
        Regex("\\bgg\\s+wp\\b", RegexOption.IGNORE_CASE) to "ggwp",
        Regex("\\btrade\\s+me\\b", RegexOption.IGNORE_CASE) to "trade me",
        Regex("\\badd\\s+me\\b", RegexOption.IGNORE_CASE) to "add me",
        Regex("\\bfollow\\s+me\\b", RegexOption.IGNORE_CASE) to "follow me",
        Regex("\\bcome\\s+here\\b", RegexOption.IGNORE_CASE) to "come here",
        Regex("\\bwait\\s+for\\s+me\\b", RegexOption.IGNORE_CASE) to "wait for me",
        Regex("\\bhold\\s+on\\b", RegexOption.IGNORE_CASE) to "hold on"
    )

    fun warmUpOnDeviceModels(context: Context) {
        QuickPhraseCache.init(context)
        if (!initStarted.compareAndSet(false, true)) return

        try {
            val en2idOpts = TranslatorOptions.Builder()
                .setSourceLanguage(TranslateLanguage.ENGLISH)
                .setTargetLanguage(TranslateLanguage.INDONESIAN)
                .build()
            val id2enOpts = TranslatorOptions.Builder()
                .setSourceLanguage(TranslateLanguage.INDONESIAN)
                .setTargetLanguage(TranslateLanguage.ENGLISH)
                .build()

            val tEnId = Translation.getClient(en2idOpts)
            val tIdEn = Translation.getClient(id2enOpts)
            enToIdLocal = tEnId
            idToEnLocal = tIdEn

            val conditions = DownloadConditions.Builder().build()
            var readyCount = 0
            val markOneReady = {
                synchronized(this) {
                    readyCount++
                    if (readyCount >= 2) {
                        isOnDeviceReady = true
                    }
                }
            }

            tEnId.downloadModelIfNeeded(conditions)
                .addOnSuccessListener { markOneReady() }
            tIdEn.downloadModelIfNeeded(conditions)
                .addOnSuccessListener { markOneReady() }
        } catch (_: Exception) {
        }
    }

    fun repairGameAsrErrors(raw: String): String {
        var s = sanitizeAsrText(raw)
        if (s.isEmpty()) return ""
        for ((regex, rep) in gameAsrCorrections) {
            s = regex.replace(s, rep)
        }
        return s
    }

    fun translateEnToId(text: String): String {
        val clean = repairGameAsrErrors(text)
        if (clean.isEmpty()) return ""

        if (NaturalDailyLocalizer.isNaturalDailyEnabled) {
            QuickPhraseCache.getEnToId(clean)?.let { return it }
        }

        val normalizedEn = NaturalDailyLocalizer.prepareEnglishForTranslation(clean)
        if (NaturalDailyLocalizer.isNaturalDailyEnabled) {
            QuickPhraseCache.getEnToId(normalizedEn)?.let { return it }
        }

        // Priority 1: On-Device Local Neural Engine (5-35ms latency, zero network ping impact on game!)
        val localOut = translateWithOnDevice(enToIdLocal, normalizedEn, timeoutMs = 240L)
        val rawTranslated = if (localOut.isNotBlank()) {
            localOut
        } else {
            // Priority 2: Parallel Race HTTP (fastest wins, capped at 650ms)
            requestTranslateParallelRace(normalizedEn, "en", "id")
        }

        if (rawTranslated.isBlank()) return clean

        val finalOut = NaturalDailyLocalizer.localizeEnToId(rawTranslated)
        if (NaturalDailyLocalizer.isNaturalDailyEnabled) {
            QuickPhraseCache.putEnToId(clean, finalOut)
        }
        return finalOut
    }

    fun translateIdToEn(text: String): String {
        val clean = sanitizeAsrText(text)
        if (clean.isEmpty()) return ""

        if (NaturalDailyLocalizer.isNaturalDailyEnabled) {
            QuickPhraseCache.getIdToEn(clean)?.let { return it }
        }

        val preparedId = NaturalDailyLocalizer.prepareIndonesianForTranslation(clean)
        if (NaturalDailyLocalizer.isNaturalDailyEnabled) {
            QuickPhraseCache.getIdToEn(preparedId)?.let { return it }
        }

        // Priority 1: On-Device Local Neural Engine (5-35ms latency, zero network ping impact on game!)
        val localOut = translateWithOnDevice(idToEnLocal, preparedId, timeoutMs = 240L)
        val rawTranslated = if (localOut.isNotBlank()) {
            localOut
        } else {
            // Priority 2: Parallel Race HTTP (fastest wins, capped at 650ms)
            requestTranslateParallelRace(preparedId, "id", "en")
        }

        if (rawTranslated.isBlank()) return clean

        val finalOut = NaturalDailyLocalizer.localizeIdToEn(rawTranslated)
        if (NaturalDailyLocalizer.isNaturalDailyEnabled) {
            QuickPhraseCache.putIdToEn(clean, finalOut)
        }
        return finalOut
    }

    private fun translateWithOnDevice(translator: Translator?, text: String, timeoutMs: Long): String {
        if (!isOnDeviceReady || translator == null) return ""
        return try {
            val res = Tasks.await(translator.translate(text), timeoutMs, TimeUnit.MILLISECONDS)
            res?.trim().orEmpty()
        } catch (_: Exception) {
            ""
        }
    }

    private fun sanitizeAsrText(raw: String): String {
        var s = raw.trim().replace(Regex("\\s+"), " ")
        if (s.isEmpty()) return ""
        s = s.replace(Regex("\\b(\\w+)(\\s+\\1){2,}\\b", RegexOption.IGNORE_CASE), "$1 $1")
        s = s.replace(Regex("\\b(the|a|an|uh|um|yang|di|ke)\\s+\\1\\b", RegexOption.IGNORE_CASE), "$1")
        return s.trim()
    }

    private fun requestTranslateParallelRace(text: String, sourceLang: String, targetLang: String): String {
        return try {
            val tasks = listOf(
                Callable {
                    val r = requestTranslate(
                        host = "https://translate.googleapis.com/translate_a/single",
                        text = text,
                        sourceLang = sourceLang,
                        targetLang = targetLang,
                        timeoutMs = 650
                    )
                    if (r.isBlank()) throw RuntimeException("empty")
                    r
                },
                Callable {
                    val r = requestTranslate(
                        host = "https://clients5.google.com/translate_a/t",
                        text = text,
                        sourceLang = sourceLang,
                        targetLang = targetLang,
                        timeoutMs = 650
                    )
                    if (r.isBlank()) throw RuntimeException("empty")
                    r
                }
            )
            racePool.invokeAny(tasks, 720L, TimeUnit.MILLISECONDS)
        } catch (_: Exception) {
            ""
        }
    }

    private fun requestTranslate(
        host: String,
        text: String,
        sourceLang: String,
        targetLang: String,
        timeoutMs: Int
    ): String {
        var conn: HttpURLConnection? = null
        return try {
            val encoded = URLEncoder.encode(text, "UTF-8")
            val urlStr = if (host.contains("clients5")) {
                "$host?client=dict-chrome-ex&sl=$sourceLang&tl=$targetLang&q=$encoded"
            } else {
                "$host?client=gtx&sl=$sourceLang&tl=$targetLang&dt=t&q=$encoded"
            }
            conn = (URL(urlStr).openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = timeoutMs
                readTimeout = timeoutMs
                useCaches = true
                setRequestProperty("Connection", "keep-alive")
                setRequestProperty("User-Agent", "Mozilla/5.0 (Linux; Android 14)")
            }

            if (conn.responseCode == HttpURLConnection.HTTP_OK) {
                val response = BufferedReader(InputStreamReader(conn.inputStream, "UTF-8")).use {
                    it.readText()
                }
                val outer = JSONArray(response)
                if (host.contains("clients5")) {
                    val first = outer.opt(0)
                    if (first is JSONArray) first.optString(0, "").trim() else outer.optString(0, "").trim()
                } else {
                    val sentences = outer.getJSONArray(0)
                    val sb = StringBuilder()
                    for (i in 0 until sentences.length()) {
                        val part = sentences.getJSONArray(i)
                        if (!part.isNull(0)) {
                            sb.append(part.getString(0))
                        }
                    }
                    sb.toString().trim()
                }
            } else {
                ""
            }
        } catch (_: Exception) {
            ""
        } finally {
            conn?.disconnect()
        }
    }
}
