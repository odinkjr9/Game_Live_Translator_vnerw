package com.falah.gametranslator

import android.app.Activity
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.Color
import android.graphics.PixelFormat
import android.media.projection.MediaProjection
import android.media.projection.MediaProjectionManager
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.PowerManager
import android.speech.tts.TextToSpeech
import android.util.TypedValue
import android.view.Gravity
import android.view.LayoutInflater
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.TextView
import androidx.core.app.NotificationCompat
import java.util.Locale
import java.util.concurrent.atomic.AtomicBoolean

class TranslatorOverlayService : Service() {

    companion object {
        const val ACTION_START = "com.falah.gametranslator.ACTION_START"
        const val ACTION_RESTART = "com.falah.gametranslator.ACTION_RESTART"
        const val ACTION_STOP = "com.falah.gametranslator.ACTION_STOP"

        const val EXTRA_RESULT_CODE = "extra_result_code"
        const val EXTRA_RESULT_DATA = "extra_result_data"

        private const val CHANNEL_ID = "game_translator_v73_antifreeze_channel"
        private const val NOTIF_ID = 7301

        @Volatile
        var isRunning: Boolean = false
            private set
    }

    private data class FeedEntry(
        val sourceType: String,
        val dirLabel: String,
        val latencyMs: Long,
        val srcText: String,
        val dstText: String
    )

    private lateinit var windowManager: WindowManager
    private var overlayView: View? = null
    private var layoutParams: WindowManager.LayoutParams? = null
    private var wakeLock: PowerManager.WakeLock? = null

    private var mediaProjection: MediaProjection? = null
    private var projectionCallback: MediaProjection.Callback? = null
    private val isStopping = AtomicBoolean(false)
    private var gameCapturer: GameAudioCapturer? = null
    private var micRecognizer: MicStandbyRecognizer? = null
    private var ttsEngine: TextToSpeech? = null

    private val mainHandler = Handler(Looper.getMainLooper())
    private val feedHistory = ArrayList<FeedEntry>()

    private var isMinimized = false
    private var isGearOpen = false
    private var showOriginal = true
    private var autoCopy = false
    private var ttsEnabled = false
    private var isZeroBgTextOnly = false
    private var currentFontSp = 14f
    private var currentWidthDp = 345
    private var currentFeedHeightDp = 145
    private var gameDirMode = "EN→ID"
    private var micDirMode = "ID→EN"

    private lateinit var hudRootCard: LinearLayout
    private lateinit var hudSettingsDrawer: LinearLayout
    private lateinit var scrollSubtitleFeed: ScrollView
    private lateinit var feedContainer: LinearLayout
    private lateinit var liveBubbleBox: LinearLayout
    private lateinit var tvLiveMeta: TextView
    private lateinit var tvLiveSrc: TextView
    private lateinit var tvLiveDst: TextView
    private lateinit var btnHudGame: TextView
    private lateinit var btnHudGameDir: TextView
    private lateinit var btnHudMic: TextView
    private lateinit var btnHudMicDir: TextView
    private lateinit var btnHudRestart: TextView
    private lateinit var tvHudLatency: TextView
    private lateinit var btnHudGear: TextView
    private lateinit var btnHudMinimize: TextView
    private lateinit var tvOpacityLabel: TextView
    private lateinit var seekHudAlpha: SeekBar
    private lateinit var btnFontCycle: TextView
    private lateinit var chkNaturalMode: TextView
    private lateinit var chkShowOriginal: TextView
    private lateinit var chkAutoCopy: TextView
    private lateinit var chkTts: TextView

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        windowManager = getSystemService(Context.WINDOW_SERVICE) as WindowManager
        createSilentNotificationChannel()

        try {
            val pm = getSystemService(Context.POWER_SERVICE) as PowerManager
            wakeLock = pm.newWakeLock(
                PowerManager.PARTIAL_WAKE_LOCK,
                "GameLiveTranslator::AudioEngineLock"
            ).apply {
                setReferenceCounted(false)
                acquire(4 * 60 * 60 * 1000L)
            }
        } catch (_: Exception) {
        }

        ttsEngine = TextToSpeech(this) { status ->
            if (status == TextToSpeech.SUCCESS) {
                ttsEngine?.language = Locale.US
            }
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP -> {
                stopAllAndSelf()
                return START_NOT_STICKY
            }

            ACTION_RESTART -> {
                performInstantRestart()
                return START_STICKY
            }

            else -> {
                val resultCode = intent?.getIntExtra(EXTRA_RESULT_CODE, Activity.RESULT_CANCELED)
                    ?: Activity.RESULT_CANCELED
                val resultData: Intent? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    intent?.getParcelableExtra(EXTRA_RESULT_DATA, Intent::class.java)
                } else {
                    @Suppress("DEPRECATION")
                    intent?.getParcelableExtra(EXTRA_RESULT_DATA)
                }

                val hasProjection = (resultCode == Activity.RESULT_OK && resultData != null)
                startAsSilentForeground(hasProjection)

                if (hasProjection && resultData != null) {
                    val mpManager =
                        getSystemService(Context.MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
                    stopAndClearProjection()
                    val projection = mpManager.getMediaProjection(resultCode, resultData)
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE && projection != null) {
                        val cb = object : MediaProjection.Callback() {
                            override fun onStop() {
                                super.onStop()
                                mainHandler.post {
                                    gameCapturer?.setCaptureEnabled(false)
                                    updateGamePillUi(false)
                                }
                            }
                        }
                        projection.registerCallback(cb, mainHandler)
                        projectionCallback = cb
                    }
                    mediaProjection = projection
                }

                if (overlayView == null) {
                    setupOverlayHud()
                }
                startEngines()
                isRunning = true
            }
        }
        return START_STICKY
    }

    private fun startAsSilentForeground(withMediaProjection: Boolean) {
        val openIntent = Intent(this, MainActivity::class.java)
        val pendingOpen = PendingIntent.getActivity(
            this, 0, openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val restartIntent = Intent(this, TranslatorOverlayService::class.java).apply {
            action = ACTION_RESTART
        }
        val pendingRestart = PendingIntent.getService(
            this, 1, restartIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val notification: Notification = NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_btn_speak_now)
            .setContentTitle("Game Live Translator Super")
            .setContentText("Anti-Freeze Watchdog HUD Aktif")
            .setContentIntent(pendingOpen)
            .addAction(android.R.drawable.ic_popup_sync, "Restart", pendingRestart)
            .setPriority(NotificationCompat.PRIORITY_MIN)
            .setSilent(true)
            .setOnlyAlertOnce(true)
            .setOngoing(true)
            .build()

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val fgType = if (withMediaProjection) {
                ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION or
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE
            } else {
                ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE
            }
            try {
                startForeground(NOTIF_ID, notification, fgType)
            } catch (_: Exception) {
                try {
                    startForeground(
                        NOTIF_ID,
                        notification,
                        ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE
                    )
                } catch (_: Exception) {
                    stopSelf()
                }
            }
        } else {
            startForeground(NOTIF_ID, notification)
        }
    }

    private fun dpToPx(dp: Int): Int {
        return TypedValue.applyDimension(
            TypedValue.COMPLEX_UNIT_DIP,
            dp.toFloat(),
            resources.displayMetrics
        ).toInt()
    }

    private fun setupOverlayHud() {
        val inflater = LayoutInflater.from(this)
        val view = inflater.inflate(R.layout.overlay_hud, null)
        overlayView = view

        hudRootCard = view.findViewById(R.id.hudRootCard)
        hudSettingsDrawer = view.findViewById(R.id.hudSettingsDrawer)
        scrollSubtitleFeed = view.findViewById(R.id.scrollSubtitleFeed)
        feedContainer = view.findViewById(R.id.feedContainer)
        liveBubbleBox = view.findViewById(R.id.liveBubbleBox)
        tvLiveMeta = view.findViewById(R.id.tvLiveMeta)
        tvLiveSrc = view.findViewById(R.id.tvLiveSrc)
        tvLiveDst = view.findViewById(R.id.tvLiveDst)
        btnHudGame = view.findViewById(R.id.btnHudGame)
        btnHudGameDir = view.findViewById(R.id.btnHudGameDir)
        btnHudMic = view.findViewById(R.id.btnHudMic)
        btnHudMicDir = view.findViewById(R.id.btnHudMicDir)
        btnHudRestart = view.findViewById(R.id.btnHudRestart)
        tvHudLatency = view.findViewById(R.id.tvHudLatency)
        btnHudGear = view.findViewById(R.id.btnHudGear)
        btnHudMinimize = view.findViewById(R.id.btnHudMinimize)
        tvOpacityLabel = view.findViewById(R.id.tvOpacityLabel)
        seekHudAlpha = view.findViewById(R.id.seekHudAlpha)
        btnFontCycle = view.findViewById(R.id.btnFontCycle)
        chkNaturalMode = view.findViewById(R.id.chkNaturalMode)
        chkShowOriginal = view.findViewById(R.id.chkShowOriginal)
        chkAutoCopy = view.findViewById(R.id.chkAutoCopy)
        chkTts = view.findViewById(R.id.chkTts)

        val btnHudClose = view.findViewById<TextView>(R.id.btnHudClose)
        val hudDragBar = view.findViewById<LinearLayout>(R.id.hudDragBar)

        val btnOp100 = view.findViewById<TextView>(R.id.btnOp100)
        val btnOp75 = view.findViewById<TextView>(R.id.btnOp75)
        val btnOp45 = view.findViewById<TextView>(R.id.btnOp45)
        val btnOp20 = view.findViewById<TextView>(R.id.btnOp20)
        val btnOp0Text = view.findViewById<TextView>(R.id.btnOp0Text)

        val btnSize1Line = view.findViewById<TextView>(R.id.btnSize1Line)
        val btnSizeSmall = view.findViewById<TextView>(R.id.btnSizeSmall)
        val btnSizeMedium = view.findViewById<TextView>(R.id.btnSizeMedium)
        val btnSizeWide = view.findViewById<TextView>(R.id.btnSizeWide)
        val btnDrawerClear = view.findViewById<TextView>(R.id.btnDrawerClear)

        val params = WindowManager.LayoutParams(
            dpToPx(currentWidthDp),
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.END
            x = dpToPx(12)
            y = dpToPx(12)
        }
        layoutParams = params

        applyOpacityPreset(75, textOnly = false)

        var initialX = 0
        var initialY = 0
        var initialTouchX = 0f
        var initialTouchY = 0f

        hudDragBar.setOnTouchListener { _, event ->
            when (event.action) {
                MotionEvent.ACTION_DOWN -> {
                    initialX = params.x
                    initialY = params.y
                    initialTouchX = event.rawX
                    initialTouchY = event.rawY
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    val maxW = resources.displayMetrics.widthPixels - params.width.coerceAtLeast(100)
                    val maxH = resources.displayMetrics.heightPixels - 120
                    params.x = (initialX - (event.rawX - initialTouchX).toInt()).coerceIn(0, maxW.coerceAtLeast(0))
                    params.y = (initialY + (event.rawY - initialTouchY).toInt()).coerceIn(0, maxH.coerceAtLeast(0))
                    try {
                        windowManager.updateViewLayout(view, params)
                    } catch (_: Exception) {
                    }
                    true
                }
                else -> false
            }
        }

        btnHudGame.setOnClickListener {
            val cap = gameCapturer ?: return@setOnClickListener
            val next = !cap.isEnabled.get()
            cap.setCaptureEnabled(next)
            updateGamePillUi(next)
        }

        btnHudMic.setOnClickListener {
            val mic = micRecognizer ?: return@setOnClickListener
            val next = !mic.isEnabled.get()
            mic.setMicEnabled(next)
            updateMicPillUi(next)
        }

        btnHudGameDir.setOnClickListener {
            gameDirMode = if (gameDirMode == "EN→ID") "ID→EN" else "EN→ID"
            btnHudGameDir.text = gameDirMode
            btnHudGameDir.setTextColor(
                if (gameDirMode == "EN→ID") Color.parseColor("#38BDF8") else Color.parseColor("#FBBF24")
            )
            gameCapturer?.setDirection(gameDirMode)
        }

        btnHudMicDir.setOnClickListener {
            micDirMode = if (micDirMode == "ID→EN") "EN→ID" else "ID→EN"
            btnHudMicDir.text = micDirMode
            btnHudMicDir.setTextColor(
                if (micDirMode == "ID→EN") Color.parseColor("#C4B5FD") else Color.parseColor("#34D399")
            )
            micRecognizer?.setDirection(micDirMode)
        }

        btnHudRestart.setOnClickListener {
            performInstantRestart()
        }

        btnHudGear.setOnClickListener {
            isGearOpen = !isGearOpen
            hudSettingsDrawer.visibility = if (isGearOpen) View.VISIBLE else View.GONE
            btnHudGear.setTextColor(
                if (isGearOpen) Color.parseColor("#38BDF8") else Color.parseColor("#9BA3AE")
            )
        }

        btnHudMinimize.setOnClickListener {
            isMinimized = !isMinimized
            if (isMinimized) {
                scrollSubtitleFeed.visibility = View.GONE
                hudSettingsDrawer.visibility = View.GONE
                isGearOpen = false
                btnHudMinimize.text = "□"
            } else {
                scrollSubtitleFeed.visibility = View.VISIBLE
                btnHudMinimize.text = "—"
            }
        }

        btnHudClose.setOnClickListener {
            stopAllAndSelf()
        }

        seekHudAlpha.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(seekBar: SeekBar?, progress: Int, fromUser: Boolean) {
                if (fromUser) {
                    applyOpacityPreset(progress.coerceIn(10, 100), textOnly = false)
                }
            }

            override fun onStartTrackingTouch(seekBar: SeekBar?) {}
            override fun onStopTrackingTouch(seekBar: SeekBar?) {}
        })

        btnOp100.setOnClickListener { applyOpacityPreset(100, textOnly = false) }
        btnOp75.setOnClickListener { applyOpacityPreset(75, textOnly = false) }
        btnOp45.setOnClickListener { applyOpacityPreset(45, textOnly = false) }
        btnOp20.setOnClickListener { applyOpacityPreset(20, textOnly = false) }
        btnOp0Text.setOnClickListener { applyOpacityPreset(0, textOnly = true) }

        btnSize1Line.setOnClickListener { applyHudSize(widthDp = 310, feedHeightDp = 48) }
        btnSizeSmall.setOnClickListener { applyHudSize(widthDp = 265, feedHeightDp = 110) }
        btnSizeMedium.setOnClickListener { applyHudSize(widthDp = 325, feedHeightDp = 145) }
        btnSizeWide.setOnClickListener { applyHudSize(widthDp = 395, feedHeightDp = 175) }

        btnFontCycle.setOnClickListener {
            currentFontSp = when (currentFontSp.toInt()) {
                12 -> 14f
                14 -> 16f
                16 -> 18f
                else -> 12f
            }
            btnFontCycle.text = "Font: ${currentFontSp.toInt()}"
            rebuildFeedViews()
        }

        chkNaturalMode.setOnClickListener {
            val next = !NaturalDailyLocalizer.isNaturalDailyEnabled
            NaturalDailyLocalizer.isNaturalDailyEnabled = next
            chkNaturalMode.text = if (next) "✓ Natural" else "Baku"
            chkNaturalMode.setTextColor(
                if (next) Color.parseColor("#38BDF8") else Color.parseColor("#9BA3AE")
            )
        }

        chkShowOriginal.setOnClickListener {
            showOriginal = !showOriginal
            chkShowOriginal.text = if (showOriginal) "✓ Asli" else "Asli"
            chkShowOriginal.setTextColor(
                if (showOriginal) Color.parseColor("#3FB950") else Color.parseColor("#9BA3AE")
            )
            rebuildFeedViews()
        }

        chkAutoCopy.setOnClickListener {
            autoCopy = !autoCopy
            chkAutoCopy.text = if (autoCopy) "✓ Copy" else "Copy"
            chkAutoCopy.setTextColor(
                if (autoCopy) Color.parseColor("#3FB950") else Color.parseColor("#9BA3AE")
            )
        }

        chkTts.setOnClickListener {
            ttsEnabled = !ttsEnabled
            chkTts.text = if (ttsEnabled) "✓ TTS" else "🔊 TTS"
            chkTts.setTextColor(
                if (ttsEnabled) Color.parseColor("#3FB950") else Color.parseColor("#9BA3AE")
            )
        }

        btnDrawerClear.setOnClickListener {
            feedHistory.clear()
            feedContainer.removeAllViews()
            liveBubbleBox.visibility = View.GONE
            tvHudLatency.text = "⚡ STANDBY"
            tvHudLatency.setTextColor(Color.parseColor("#3FB950"))
        }

        appendFeedEntry(
            FeedEntry(
                sourceType = "MIC",
                dirLabel = "ID → EN",
                latencyMs = 0L,
                srcText = "v8.7 DualMic+DualDir Aktif — Mic Anti-Bentrok Game + Arah Game & Mic Terpisah.",
                dstText = "v8.7 DualMic+DualDir Ready — Concurrent Game Mic + Independent Game/Mic Direction."
            )
        )

        windowManager.addView(view, params)
    }

    private fun updateLiveStreamBubble(sourceType: String, dirLabel: String, srcText: String, dstText: String) {
        if (!::liveBubbleBox.isInitialized) return
        liveBubbleBox.visibility = View.VISIBLE
        val icon = if (sourceType == "MIC") "🎙" else "🔊"
        tvLiveMeta.text = "⚡ LIVE $icon · $dirLabel"
        if (showOriginal) {
            tvLiveSrc.visibility = View.VISIBLE
            tvLiveSrc.text = srcText
            tvLiveSrc.textSize = (currentFontSp - 2.5f).coerceAtLeast(10f)
        } else {
            tvLiveSrc.visibility = View.GONE
        }
        tvLiveDst.text = if (dstText == "...") srcText else dstText
        tvLiveDst.textSize = currentFontSp

        scrollSubtitleFeed.post {
            scrollSubtitleFeed.fullScroll(View.FOCUS_DOWN)
        }
    }

    private fun applyOpacityPreset(percent: Int, textOnly: Boolean) {
        isZeroBgTextOnly = textOnly
        if (textOnly) {
            tvOpacityLabel.text = "Opasitas: 0% Teks"
            hudRootCard.alpha = 1.0f
            hudRootCard.setBackgroundColor(Color.TRANSPARENT)
        } else {
            tvOpacityLabel.text = "Opasitas: $percent%"
            seekHudAlpha.progress = percent
            hudRootCard.setBackgroundResource(R.drawable.bg_hud_card)
            hudRootCard.alpha = (percent.coerceIn(15, 100)) / 100f
        }
    }

    private fun applyHudSize(widthDp: Int, feedHeightDp: Int) {
        currentWidthDp = widthDp
        currentFeedHeightDp = feedHeightDp
        val view = overlayView ?: return
        val params = layoutParams ?: return

        params.width = dpToPx(widthDp)
        val feedLp = scrollSubtitleFeed.layoutParams
        feedLp.height = dpToPx(feedHeightDp)
        scrollSubtitleFeed.layoutParams = feedLp

        try {
            windowManager.updateViewLayout(view, params)
        } catch (_: Exception) {
        }
    }

    private fun updateGamePillUi(enabled: Boolean) {
        if (enabled) {
            btnHudGame.text = "● Game"
            btnHudGame.setTextColor(Color.parseColor("#3FB950"))
            btnHudGame.setBackgroundResource(R.drawable.bg_pill_game_on)
        } else {
            btnHudGame.text = "Game"
            btnHudGame.setTextColor(Color.parseColor("#9BA3AE"))
            btnHudGame.setBackgroundResource(R.drawable.bg_pill_off)
        }
    }

    private fun updateMicPillUi(enabled: Boolean) {
        if (enabled) {
            btnHudMic.text = "🎙 Mic"
            btnHudMic.setTextColor(Color.WHITE)
            btnHudMic.setBackgroundResource(R.drawable.bg_pill_mic_on)
        } else {
            btnHudMic.text = "Mic OFF"
            btnHudMic.setTextColor(Color.parseColor("#9BA3AE"))
            btnHudMic.setBackgroundResource(R.drawable.bg_pill_off)
        }
    }

    private fun updateMicMeterBars(bars: Int) {
        if (!::btnHudMic.isInitialized) return
        val mic = micRecognizer ?: return
        if (!mic.isEnabled.get()) return
        btnHudMic.text = when (bars) {
            3 -> "🎙 ▮▮▮"
            2 -> "🎙 ▮▮"
            1 -> "🎙 ▮"
            else -> "🎙 Mic"
        }
    }

    private fun appendFeedEntry(entry: FeedEntry) {
        if (::liveBubbleBox.isInitialized) {
            liveBubbleBox.visibility = View.GONE
        }

        if (feedHistory.size >= 15) {
            feedHistory.removeAt(0)
        }
        feedHistory.add(entry)
        rebuildFeedViews()

        if (entry.latencyMs > 0L) {
            tvHudLatency.text = "⚡ ${entry.latencyMs} ms"
            tvHudLatency.setTextColor(Color.parseColor("#FBBF24"))
        }

        if (autoCopy && entry.dstText.isNotBlank()) {
            try {
                val cm = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                cm.setPrimaryClip(ClipData.newPlainText("Translated", entry.dstText))
            } catch (_: Exception) {
            }
        }

        if (ttsEnabled && entry.dstText.isNotBlank()) {
            try {
                ttsEngine?.language =
                    if (entry.dirLabel.endsWith("EN")) Locale.US else Locale("id", "ID")
                ttsEngine?.speak(entry.dstText, TextToSpeech.QUEUE_FLUSH, null, "hud_tts")
            } catch (_: Exception) {
            }
        }
    }

    private fun rebuildFeedViews() {
        if (!::feedContainer.isInitialized) return
        feedContainer.removeAllViews()

        for (item in feedHistory) {
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(0, dpToPx(3), 0, dpToPx(5))
            }

            val metaTv = TextView(this).apply {
                val icon = if (item.sourceType == "MIC") "🎙 MIC" else "🔊 GAME"
                val latStr = if (item.latencyMs > 0L) " · ${item.latencyMs} ms" else ""
                text = "$icon · ${item.dirLabel}$latStr"
                textSize = 9.5f
                setTextColor(
                    if (item.sourceType == "MIC") Color.parseColor("#A78BFA")
                    else Color.parseColor("#38BDF8")
                )
                setShadowLayer(2f, 1f, 1f, Color.BLACK)
            }
            row.addView(metaTv)

            if (showOriginal && item.srcText.isNotBlank()) {
                val srcTv = TextView(this).apply {
                    text = item.srcText
                    textSize = (currentFontSp - 2.5f).coerceAtLeast(10f)
                    setTextColor(Color.parseColor("#B0B8C4"))
                    setShadowLayer(2f, 1f, 1f, Color.BLACK)
                }
                row.addView(srcTv)
            }

            val dstTv = TextView(this).apply {
                text = item.dstText
                textSize = currentFontSp
                setTypeface(null, android.graphics.Typeface.BOLD)
                setTextColor(Color.WHITE)
                setShadowLayer(3f, 1f, 1f, Color.BLACK)
            }
            row.addView(dstTv)

            feedContainer.addView(row)
        }

        scrollSubtitleFeed.post {
            scrollSubtitleFeed.fullScroll(View.FOCUS_DOWN)
        }
    }

    private fun startEngines() {
        gameCapturer?.stop()
        micRecognizer?.stop()

        gameCapturer = GameAudioCapturer(
            context = this,
            mediaProjection = mediaProjection,
            onStatusChanged = { status ->
                mainHandler.post {
                    if (::tvHudLatency.isInitialized) {
                        tvHudLatency.text = status
                    }
                }
            },
            onPartialStream = { srcText, dstText, dirLabel ->
                mainHandler.post {
                    updateLiveStreamBubble("GAME", dirLabel, srcText, dstText)
                }
            },
            onTranslated = { srcText, dstText, dirLabel, latencyMs ->
                mainHandler.post {
                    appendFeedEntry(
                        FeedEntry(
                            sourceType = "GAME",
                            dirLabel = dirLabel,
                            latencyMs = latencyMs,
                            srcText = srcText,
                            dstText = dstText
                        )
                    )
                }
            }
        ).also {
            it.directionMode = gameDirMode
            it.start()
        }

        micRecognizer = MicStandbyRecognizer(
            context = this,
            onStatusChanged = { status ->
                mainHandler.post {
                    if (::tvHudLatency.isInitialized) {
                        tvHudLatency.text = status
                        tvHudLatency.setTextColor(Color.parseColor("#3FB950"))
                    }
                }
            },
            onMicLevelChanged = { bars ->
                mainHandler.post {
                    updateMicMeterBars(bars)
                }
            },
            onPartialStream = { srcText, dstText, dirLabel ->
                mainHandler.post {
                    updateLiveStreamBubble("MIC", dirLabel, srcText, dstText)
                }
            },
            onTranslated = { srcText, dstText, dirLabel, latencyMs ->
                mainHandler.post {
                    appendFeedEntry(
                        FeedEntry(
                            sourceType = "MIC",
                            dirLabel = dirLabel,
                            latencyMs = latencyMs,
                            srcText = srcText,
                            dstText = dstText
                        )
                    )
                }
            }
        ).also {
            it.directionMode = micDirMode
            it.start()
        }

        mainHandler.post {
            updateGamePillUi(mediaProjection != null)
            updateMicPillUi(true)
        }
    }

    private fun performInstantRestart() {
        mainHandler.post {
            if (::tvHudLatency.isInitialized) {
                tvHudLatency.text = "↻ RESTART"
                tvHudLatency.setTextColor(Color.parseColor("#FBBF24"))
                btnHudRestart.isEnabled = false
                liveBubbleBox.visibility = View.GONE
            }
        }

        Thread {
            gameCapturer?.restart()
            micRecognizer?.restart()

            mainHandler.postDelayed({
                if (::btnHudRestart.isInitialized) {
                    btnHudRestart.isEnabled = true
                    tvHudLatency.text = "⚡ STANDBY"
                    tvHudLatency.setTextColor(Color.parseColor("#3FB950"))
                }
            }, 220L)
        }.start()
    }

    private fun stopAndClearProjection() {
        val proj = mediaProjection ?: return
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            projectionCallback?.let { cb ->
                try {
                    proj.unregisterCallback(cb)
                } catch (_: Exception) {
                }
            }
        }
        projectionCallback = null
        try {
            proj.stop()
        } catch (_: Exception) {
        }
        mediaProjection = null
    }

    private fun stopAllAndSelf() {
        if (!isStopping.compareAndSet(false, true)) return
        isRunning = false
        gameCapturer?.releaseResources()
        gameCapturer = null
        micRecognizer?.releaseResources()
        micRecognizer = null
        stopAndClearProjection()

        try {
            if (wakeLock?.isHeld == true) {
                wakeLock?.release()
            }
        } catch (_: Exception) {
        }

        try {
            ttsEngine?.stop()
            ttsEngine?.shutdown()
        } catch (_: Exception) {
        }

        overlayView?.let {
            try {
                windowManager.removeView(it)
            } catch (_: Exception) {
            }
        }
        overlayView = null

        try {
            stopForeground(STOP_FOREGROUND_REMOVE)
        } catch (_: Exception) {
        }
        stopSelf()
    }

    override fun onDestroy() {
        stopAllAndSelf()
        super.onDestroy()
    }

    private fun createSilentNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                getString(R.string.notif_channel_name),
                NotificationManager.IMPORTANCE_MIN
            ).apply {
                description = getString(R.string.notif_channel_desc)
                setSound(null, null)
                enableVibration(false)
                enableLights(false)
                setShowBadge(false)
            }
            val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            nm.createNotificationChannel(channel)
        }
    }
}
