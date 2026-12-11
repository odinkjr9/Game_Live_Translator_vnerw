package com.falah.gametranslator

import android.annotation.SuppressLint
import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioPlaybackCaptureConfiguration
import android.media.AudioRecord
import android.media.projection.MediaProjection
import android.os.Build
import org.json.JSONObject
import org.vosk.Model
import org.vosk.Recognizer
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger

class GameAudioCapturer(
    private val context: Context,
    private val mediaProjection: MediaProjection?,
    private val onStatusChanged: (statusText: String) -> Unit,
    private val onPartialStream: (srcText: String, dstText: String, dirLabel: String) -> Unit,
    private val onTranslated: (srcText: String, dstText: String, dirLabel: String, latencyMs: Long) -> Unit
) {
    companion object {
        private const val SAMPLE_RATE = 16000
        private const val CHUNK_SAMPLES = 320 // 20ms frame
        private const val PARTIAL_TRANSLATE_INTERVAL_MS = 140L
        private const val UI_EMIT_THROTTLE_MS = 110L

        // Natural conversation rhythm thresholds
        private const val SHORT_PHRASE_PAUSE_MS = 680L
        private const val NORMAL_CLAUSE_PAUSE_MS = 520L
        private const val MIN_UTTERANCE_HOLD_MS = 450L
        private const val MAX_UTTERANCE_DURATION_MS = 4200L
        private const val MAX_PARTIAL_WORDS = 24

        private val NOISE_WORDS = setOf(
            "the", "a", "an", "uh", "um", "huh", "oh", "ah", "hmm", "e", "eh", "er", "mhm", "mm",
            "yeah", "hey", "to", "in", "it", "is", "of", "and", "or", "so", "be", "on", "at", "both", "right",
            "yang", "di", "ke", "dari", "ini", "itu", "ya", "nih", "sih", "dong"
        )
    }

    val isEnabled = AtomicBoolean(true)

    @Volatile
    var directionMode: String = "EN→ID"

    private val running = AtomicBoolean(false)
    private val generation = AtomicInteger(0)

    private val partialExecutor = LatestOnlyExecutor()
    private val finalExecutor = Executors.newSingleThreadExecutor { r ->
        Thread(r, "GameFinalTranslate").apply { isDaemon = true }
    }

    private var captureThread: Thread? = null
    private var voskEnModel: Model? = null
    private var voskIdModel: Model? = null

    fun setCaptureEnabled(enabled: Boolean) {
        isEnabled.set(enabled)
        if (!enabled) {
            onStatusChanged("Game OFF")
        } else {
            onStatusChanged("⚡ STANDBY")
        }
    }

    fun setDirection(newMode: String) {
        if (directionMode == newMode) return
        directionMode = newMode
        if (running.get() && isEnabled.get()) {
            restart()
        }
    }

    fun start() {
        if (mediaProjection == null || Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) {
            onStatusChanged("Mic Mode")
            return
        }
        running.set(true)
        val gen = generation.incrementAndGet()

        captureThread = Thread({ runVoskCaptureLoop(gen) }, "VoskGameLoop-$gen").apply {
            priority = Thread.NORM_PRIORITY + 1
            isDaemon = true
            start()
        }
    }

    fun restart() {
        stop()
        Thread.sleep(50)
        start()
    }

    fun stop() {
        running.set(false)
        generation.incrementAndGet()
        captureThread?.interrupt()
    }

    fun releaseResources() {
        stop()
        try {
            captureThread?.join(250L)
        } catch (_: InterruptedException) {
        }
        captureThread = null
        try {
            voskEnModel?.close()
        } catch (_: Exception) {
        }
        voskEnModel = null
        try {
            voskIdModel?.close()
        } catch (_: Exception) {
        }
        voskIdModel = null
        partialExecutor.shutdown()
        finalExecutor.shutdownNow()
    }

    private fun isMeaningfulSpeech(text: String, isFinalCommit: Boolean = false): Boolean {
        val clean = text.trim().lowercase()
        if (clean.length < 3) return false
        val tokens = clean.split(Regex("\\s+")).filter { it.isNotBlank() }
        if (tokens.isEmpty()) return false
        if (tokens.all { NOISE_WORDS.contains(it) }) return false
        if (isFinalCommit && tokens.size == 1 && clean.length < 5) return false
        if (tokens.size >= 3 && tokens.distinct().size == 1) return false
        return true
    }

    @SuppressLint("MissingPermission")
    private fun runVoskCaptureLoop(gen: Int) {
        if (mediaProjection == null || Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return

        val activeMode = directionMode
        val isEnToId = activeMode == "EN→ID"
        val dirLabel = if (isEnToId) "EN → ID" else "ID → EN"

        val model: Model = if (isEnToId) {
            if (!VoskModelManager.isEnglishModelReady(context)) {
                onStatusChanged("Siapkan EN...")
                val ok = VoskModelManager.ensureEnglishModelReady(context) { pct, _ ->
                    if (gen == generation.get()) onStatusChanged("EN $pct%")
                }
                if (!ok || !running.get() || gen != generation.get()) {
                    onStatusChanged("Model EN Err")
                    return
                }
            }
            try {
                voskEnModel ?: Model(VoskModelManager.getEnglishModelDir(context).absolutePath).also { voskEnModel = it }
            } catch (_: Exception) {
                onStatusChanged("Init EN Err")
                return
            }
        } else {
            if (!VoskModelManager.isIndonesianModelReady(context)) {
                onStatusChanged("Siapkan ID...")
                val ok = VoskModelManager.ensureIndonesianModelReady(context) { pct, _ ->
                    if (gen == generation.get()) onStatusChanged("ID $pct%")
                }
                if (!ok || !running.get() || gen != generation.get()) {
                    onStatusChanged("Model ID Err")
                    return
                }
            }
            try {
                voskIdModel ?: Model(VoskModelManager.getIndonesianModelDir(context).absolutePath).also { voskIdModel = it }
            } catch (_: Exception) {
                onStatusChanged("Init ID Err")
                return
            }
        }

        var recognizer: Recognizer? = null
        var recorder: AudioRecord? = null

        try {
            recognizer = Recognizer(model, SAMPLE_RATE.toFloat()).apply {
                setMaxAlternatives(0)
                setWords(false)
            }
            val vocalFilter = GameVocalFilterProcessor(SAMPLE_RATE)

            val config = AudioPlaybackCaptureConfiguration.Builder(mediaProjection)
                .addMatchingUsage(AudioAttributes.USAGE_GAME)
                .addMatchingUsage(AudioAttributes.USAGE_MEDIA)
                .addMatchingUsage(AudioAttributes.USAGE_UNKNOWN)
                .build()

            val audioFormat = AudioFormat.Builder()
                .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                .setSampleRate(SAMPLE_RATE)
                .setChannelMask(AudioFormat.CHANNEL_IN_MONO)
                .build()

            val minBuf = AudioRecord.getMinBufferSize(
                SAMPLE_RATE,
                AudioFormat.CHANNEL_IN_MONO,
                AudioFormat.ENCODING_PCM_16BIT
            )
            val bufferSize = maxOf(minBuf, CHUNK_SAMPLES * 8)

            recorder = AudioRecord.Builder()
                .setAudioFormat(audioFormat)
                .setBufferSizeInBytes(bufferSize)
                .setAudioPlaybackCaptureConfig(config)
                .build()

            if (recorder.state != AudioRecord.STATE_INITIALIZED) {
                onStatusChanged("Audio Err")
                return
            }

            recorder.startRecording()
            onStatusChanged("⚡ STANDBY")

            val shortBuf = ShortArray(CHUNK_SAMPLES)
            var speechStartMs = 0L
            var lastPartialText = ""
            var lastTranslatedPartialSrc = ""
            var lastTranslatedPartialDst = ""
            var lastPartialChangeMs = 0L
            var lastPartialTranslateMs = 0L
            var lastUiEmitMs = 0L
            var lastCommittedText = ""
            var lastCommittedMs = 0L
            var silentFramesCounter = 0

            while (running.get() && gen == generation.get()) {
                if (!isEnabled.get()) {
                    Thread.sleep(60)
                    continue
                }

                val read = recorder.read(shortBuf, 0, CHUNK_SAMPLES)
                if (read <= 0) {
                    Thread.sleep(5)
                    continue
                }

                val now = System.currentTimeMillis()
                val frame = vocalFilter.processFrame(shortBuf, read)

                if (!frame.isVocalActive && lastPartialText.isEmpty()) {
                    silentFramesCounter++
                    if (silentFramesCounter % 4 != 0) {
                        continue
                    }
                } else {
                    silentFramesCounter = 0
                }

                val isFinal = recognizer.acceptWaveForm(
                    frame.filteredPcmBytes,
                    frame.filteredPcmBytes.size
                )

                if (isFinal) {
                    val rawSpoken = extractVoskText(recognizer.result, "text")
                    val spokenText = if (isEnToId) TranslationHelper.repairGameAsrErrors(rawSpoken) else rawSpoken.trim()
                    val startMs = if (speechStartMs > 0L) speechStartMs else now
                    val cachedDst = if (
                        spokenText.equals(lastTranslatedPartialSrc, ignoreCase = true) &&
                        lastTranslatedPartialDst.isNotEmpty()
                    ) {
                        lastTranslatedPartialDst
                    } else {
                        null
                    }
                    speechStartMs = 0L
                    lastPartialText = ""
                    lastTranslatedPartialSrc = ""
                    lastTranslatedPartialDst = ""

                    val isDup = (spokenText.equals(lastCommittedText, ignoreCase = true) && (now - lastCommittedMs < 2200L))
                    if (isMeaningfulSpeech(spokenText, isFinalCommit = true) && !isDup && isEnabled.get()) {
                        lastCommittedText = spokenText
                        lastCommittedMs = now
                        commitFinalSentence(gen, spokenText, isEnToId, dirLabel, cachedDst, startMs)
                    }
                } else {
                    val rawPartial = extractVoskText(recognizer.partialResult, "partial")
                    val partialText = if (isEnToId) TranslationHelper.repairGameAsrErrors(rawPartial) else rawPartial.trim()
                    if (isMeaningfulSpeech(partialText, isFinalCommit = false)) {
                        if (speechStartMs == 0L) {
                            speechStartMs = now
                        }
                        val wordCount = partialText.split(Regex("\\s+")).size
                        val utteranceElapsed = now - speechStartMs
                        val requiredPauseMs = if (wordCount <= 2) SHORT_PHRASE_PAUSE_MS else NORMAL_CLAUSE_PAUSE_MS

                        if (utteranceElapsed >= MAX_UTTERANCE_DURATION_MS || wordCount >= MAX_PARTIAL_WORDS) {
                            val cappedText = partialText
                            val cachedDst = if (
                                cappedText.equals(lastTranslatedPartialSrc, ignoreCase = true) &&
                                lastTranslatedPartialDst.isNotEmpty()
                            ) {
                                lastTranslatedPartialDst
                            } else {
                                null
                            }
                            recognizer.reset()
                            val startMs = speechStartMs
                            speechStartMs = 0L
                            lastPartialText = ""
                            lastTranslatedPartialSrc = ""
                            lastTranslatedPartialDst = ""

                            val isDup = (cappedText.equals(lastCommittedText, ignoreCase = true) && (now - lastCommittedMs < 2200L))
                            if (isMeaningfulSpeech(cappedText, isFinalCommit = true) && !isDup && isEnabled.get()) {
                                lastCommittedText = cappedText
                                lastCommittedMs = now
                                commitFinalSentence(gen, cappedText, isEnToId, dirLabel, cachedDst, startMs)
                            }
                            continue
                        }

                        if (partialText != lastPartialText) {
                            lastPartialText = partialText
                            lastPartialChangeMs = now

                            val instantHit = if (isEnToId) {
                                QuickPhraseCache.getEnToId(partialText)
                            } else {
                                QuickPhraseCache.getIdToEn(partialText)
                            }
                            if (instantHit != null) {
                                lastTranslatedPartialSrc = partialText
                                lastTranslatedPartialDst = instantHit
                                if (now - lastUiEmitMs >= UI_EMIT_THROTTLE_MS) {
                                    lastUiEmitMs = now
                                    onPartialStream(partialText, instantHit, dirLabel)
                                }
                            } else if (now - lastPartialTranslateMs >= PARTIAL_TRANSLATE_INTERVAL_MS) {
                                lastPartialTranslateMs = now
                                val snapshot = partialText
                                if (now - lastUiEmitMs >= UI_EMIT_THROTTLE_MS) {
                                    lastUiEmitMs = now
                                    onPartialStream(snapshot, lastTranslatedPartialDst.ifEmpty { "..." }, dirLabel)
                                }
                                partialExecutor.submitLatest {
                                    val liveDst = if (isEnToId) {
                                        TranslationHelper.translateEnToId(snapshot)
                                    } else {
                                        TranslationHelper.translateIdToEn(snapshot)
                                    }
                                    if (gen == generation.get() && isEnabled.get() && lastPartialText.isNotEmpty()) {
                                        lastTranslatedPartialSrc = snapshot
                                        lastTranslatedPartialDst = liveDst
                                        onPartialStream(snapshot, liveDst, dirLabel)
                                    }
                                }
                            }
                        } else if (
                            !frame.isVocalActive &&
                            (utteranceElapsed >= MIN_UTTERANCE_HOLD_MS) &&
                            (now - lastPartialChangeMs >= requiredPauseMs)
                        ) {
                            val forcedFinal = lastPartialText
                            val cachedDst = if (
                                forcedFinal.equals(lastTranslatedPartialSrc, ignoreCase = true) &&
                                lastTranslatedPartialDst.isNotEmpty()
                            ) {
                                lastTranslatedPartialDst
                            } else {
                                null
                            }
                            recognizer.reset()
                            val startMs = if (speechStartMs > 0L) speechStartMs else now
                            speechStartMs = 0L
                            lastPartialText = ""
                            lastTranslatedPartialSrc = ""
                            lastTranslatedPartialDst = ""

                            val isDup = (forcedFinal.equals(lastCommittedText, ignoreCase = true) && (now - lastCommittedMs < 2200L))
                            if (isMeaningfulSpeech(forcedFinal, isFinalCommit = true) && !isDup && isEnabled.get()) {
                                lastCommittedText = forcedFinal
                                lastCommittedMs = now
                                commitFinalSentence(gen, forcedFinal, isEnToId, dirLabel, cachedDst, startMs)
                            }
                        }
                    } else if (speechStartMs > 0L && (now - speechStartMs > 1800L) && !frame.isVocalActive) {
                        recognizer.reset()
                        speechStartMs = 0L
                        lastPartialText = ""
                        lastTranslatedPartialSrc = ""
                        lastTranslatedPartialDst = ""
                    }
                }
            }
        } catch (_: InterruptedException) {
        } catch (_: Exception) {
            if (gen == generation.get()) {
                onStatusChanged("Game Err")
            }
        } finally {
            try {
                recorder?.stop()
                recorder?.release()
            } catch (_: Exception) {
            }
            try {
                recognizer?.close()
            } catch (_: Exception) {
            }
        }
    }

    private fun commitFinalSentence(
        gen: Int,
        spokenText: String,
        isEnToId: Boolean,
        dirLabel: String,
        preTranslatedDst: String?,
        startMs: Long
    ) {
        val t0 = System.nanoTime()
        if (preTranslatedDst != null && preTranslatedDst.isNotBlank() && preTranslatedDst != "...") {
            val latency = ((System.nanoTime() - t0) / 1_000_000L).coerceIn(2L, 18L)
            if (gen == generation.get() && isEnabled.get()) {
                onTranslated(spokenText, preTranslatedDst, dirLabel, latency)
            }
            return
        }
        finalExecutor.execute {
            val execStart = System.nanoTime()
            val translatedDst = if (isEnToId) {
                TranslationHelper.translateEnToId(spokenText)
            } else {
                TranslationHelper.translateIdToEn(spokenText)
            }
            val latency = ((System.nanoTime() - execStart) / 1_000_000L).coerceAtLeast(4L)
            if (gen == generation.get() && isEnabled.get()) {
                onTranslated(spokenText, translatedDst, dirLabel, latency)
            }
        }
    }

    private fun extractVoskText(jsonStr: String?, key: String): String {
        if (jsonStr.isNullOrBlank()) return ""
        return try {
            JSONObject(jsonStr).optString(key, "").trim()
        } catch (_: Exception) {
            ""
        }
    }
}
