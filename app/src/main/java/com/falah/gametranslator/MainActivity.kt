package com.falah.gametranslator

import android.Manifest
import android.annotation.SuppressLint
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.media.projection.MediaProjectionManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.PowerManager
import android.provider.Settings
import android.widget.Button
import android.widget.ProgressBar
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat

class MainActivity : AppCompatActivity() {

    private lateinit var tvMicPermStatus: TextView
    private lateinit var tvOverlayPermStatus: TextView
    private lateinit var tvBatteryStatus: TextView
    private lateinit var tvModelStatus: TextView
    private lateinit var btnDownloadModel: Button
    private lateinit var pbModelDownload: ProgressBar
    private lateinit var tvMainStatus: TextView

    @Volatile
    private var isPreparingModels = false

    private val audioPermLauncher = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) {
        refreshStatusUi()
    }

    private val overlayPermLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) {
        refreshStatusUi()
    }

    private val mediaProjectionLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        if (result.resultCode == Activity.RESULT_OK && result.data != null) {
            startTranslatorService(result.resultCode, result.data)
            tvMainStatus.text = "Status: Anti-Freeze HUD Aktif (Game + Mic)"
        } else {
            Toast.makeText(
                this,
                "Izin audio game dibatalkan — menjalankan Mode Mic.",
                Toast.LENGTH_SHORT
            ).show()
            startTranslatorService(Activity.RESULT_CANCELED, null)
            tvMainStatus.text = "Status: Anti-Freeze HUD Aktif (Mode Mic)"
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)
        TranslationHelper.warmUpOnDeviceModels(this)

        tvMicPermStatus = findViewById(R.id.tvMicPermStatus)
        tvOverlayPermStatus = findViewById(R.id.tvOverlayPermStatus)
        tvBatteryStatus = findViewById(R.id.tvBatteryStatus)
        tvModelStatus = findViewById(R.id.tvModelStatus)
        btnDownloadModel = findViewById(R.id.btnDownloadModel)
        pbModelDownload = findViewById(R.id.pbModelDownload)
        tvMainStatus = findViewById(R.id.tvMainStatus)

        val btnGrantMic = findViewById<Button>(R.id.btnGrantMic)
        val btnGrantOverlay = findViewById<Button>(R.id.btnGrantOverlay)
        val btnGrantBattery = findViewById<Button>(R.id.btnGrantBattery)
        val btnStartFullOverlay = findViewById<Button>(R.id.btnStartFullOverlay)
        val btnStartMicOnly = findViewById<Button>(R.id.btnStartMicOnly)
        val btnRestartService = findViewById<Button>(R.id.btnRestartService)
        val btnStopService = findViewById<Button>(R.id.btnStopService)

        btnGrantMic.setOnClickListener { requestAudioAndNotifPermissions() }
        btnGrantOverlay.setOnClickListener { openOverlayPermissionSettings() }
        btnGrantBattery.setOnClickListener { requestIgnoreBatteryOptimization() }

        btnDownloadModel.setOnClickListener {
            startPrepareBundledModels()
        }

        btnStartFullOverlay.setOnClickListener {
            if (!ensureAllBasePermissions()) return@setOnClickListener
            val mpManager =
                getSystemService(Context.MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
            mediaProjectionLauncher.launch(mpManager.createScreenCaptureIntent())
        }

        btnStartMicOnly.setOnClickListener {
            if (!ensureAllBasePermissions()) return@setOnClickListener
            startTranslatorService(Activity.RESULT_CANCELED, null)
            tvMainStatus.text = "Status: Anti-Freeze HUD Aktif (Mode Mic)"
        }

        btnRestartService.setOnClickListener {
            if (!TranslatorOverlayService.isRunning) {
                Toast.makeText(this, "HUD belum berjalan. Klik Buka HUD dulu.", Toast.LENGTH_SHORT)
                    .show()
                return@setOnClickListener
            }
            val restartIntent = Intent(this, TranslatorOverlayService::class.java).apply {
                action = TranslatorOverlayService.ACTION_RESTART
            }
            startService(restartIntent)
            tvMainStatus.text = "Status: Engine berhasil di-Restart!"
        }

        btnStopService.setOnClickListener {
            val stopIntent = Intent(this, TranslatorOverlayService::class.java).apply {
                action = TranslatorOverlayService.ACTION_STOP
            }
            startService(stopIntent)
            tvMainStatus.text = "Status: HUD ditutup."
        }

        if (!VoskModelManager.areAllModelsReady(this) && VoskModelManager.hasBundledAssets(this)) {
            startPrepareBundledModels()
        }
    }

    override fun onResume() {
        super.onResume()
        refreshStatusUi()
    }

    private fun startPrepareBundledModels() {
        if (VoskModelManager.areAllModelsReady(this) || isPreparingModels) {
            refreshStatusUi()
            return
        }
        isPreparingModels = true
        btnDownloadModel.isEnabled = false
        pbModelDownload.visibility = android.view.View.VISIBLE
        pbModelDownload.progress = 20

        Thread {
            val ok = VoskModelManager.ensureAllModelsReady(this) { pct, status ->
                runOnUiThread {
                    pbModelDownload.progress = pct
                    tvModelStatus.text = "📦 $status"
                }
            }
            isPreparingModels = false
            runOnUiThread {
                btnDownloadModel.isEnabled = true
                pbModelDownload.visibility = android.view.View.GONE
                if (ok || VoskModelManager.isEnglishModelReady(this)) {
                    refreshStatusUi()
                } else {
                    tvModelStatus.text = "📦 Gagal mengunduh (Cek Koneksi / Klik Siapkan)"
                    tvModelStatus.setTextColor(Color.parseColor("#F85149"))
                }
            }
        }.start()
    }

    private fun hasMicPermission(): Boolean {
        return ContextCompat.checkSelfPermission(
            this,
            Manifest.permission.RECORD_AUDIO
        ) == PackageManager.PERMISSION_GRANTED
    }

    private fun hasOverlayPermission(): Boolean {
        return Settings.canDrawOverlays(this)
    }

    private fun isIgnoringBatteryOptimizations(): Boolean {
        val pm = getSystemService(Context.POWER_SERVICE) as PowerManager
        return pm.isIgnoringBatteryOptimizations(packageName)
    }

    private fun refreshStatusUi() {
        if (hasMicPermission()) {
            tvMicPermStatus.text = "🎙️ Mikrofon: ✓ Sudah Aktif"
            tvMicPermStatus.setTextColor(Color.parseColor("#3FB950"))
        } else {
            tvMicPermStatus.text = "🎙️ Mikrofon: Belum Aktif"
            tvMicPermStatus.setTextColor(Color.parseColor("#FBBF24"))
        }

        if (hasOverlayPermission()) {
            tvOverlayPermStatus.text = "🪟 Tampil di Atas Game: ✓ Sudah Aktif"
            tvOverlayPermStatus.setTextColor(Color.parseColor("#3FB950"))
        } else {
            tvOverlayPermStatus.text = "🪟 Tampil di Atas Game: Belum Aktif"
            tvOverlayPermStatus.setTextColor(Color.parseColor("#FBBF24"))
        }

        if (isIgnoringBatteryOptimizations()) {
            tvBatteryStatus.text = "🔋 Baterai Tanpa Batas: ✓ Sudah Aktif"
            tvBatteryStatus.setTextColor(Color.parseColor("#3FB950"))
        } else {
            tvBatteryStatus.text = "🔋 Baterai Tanpa Batas: Disarankan"
            tvBatteryStatus.setTextColor(Color.parseColor("#FBBF24"))
        }

        if (VoskModelManager.areAllModelsReady(this)) {
            tvModelStatus.text = "📦 Paket Suara EN & ID: ✓ Siap"
            tvModelStatus.setTextColor(Color.parseColor("#3FB950"))
            btnDownloadModel.text = "Siap"
            btnDownloadModel.isEnabled = false
        } else if (VoskModelManager.isEnglishModelReady(this)) {
            tvModelStatus.text = "📦 Paket Suara EN: ✓ Siap (ID Opsional)"
            tvModelStatus.setTextColor(Color.parseColor("#3FB950"))
            btnDownloadModel.text = "Lengkapi ID"
            btnDownloadModel.isEnabled = true
        } else if (!isPreparingModels) {
            tvModelStatus.text = "📦 Paket Suara EN & ID: Siap Diekstrak/Unduh"
            tvModelStatus.setTextColor(Color.parseColor("#38BDF8"))
            btnDownloadModel.text = "Siapkan"
            btnDownloadModel.isEnabled = true
        }
    }

    private fun requestAudioAndNotifPermissions() {
        val perms = mutableListOf(Manifest.permission.RECORD_AUDIO)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            perms.add(Manifest.permission.POST_NOTIFICATIONS)
        }
        audioPermLauncher.launch(perms.toTypedArray())
    }

    private fun openOverlayPermissionSettings() {
        val intent = Intent(
            Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
            Uri.parse("package:$packageName")
        )
        overlayPermLauncher.launch(intent)
    }

    @SuppressLint("BatteryLife")
    private fun requestIgnoreBatteryOptimization() {
        try {
            val intent = Intent(
                Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS,
                Uri.parse("package:$packageName")
            )
            startActivity(intent)
        } catch (_: Exception) {
            try {
                startActivity(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS))
            } catch (_: Exception) {
            }
        }
    }

    private fun ensureAllBasePermissions(): Boolean {
        if (!hasMicPermission()) {
            requestAudioAndNotifPermissions()
            Toast.makeText(this, "Izinkan akses Mikrofon terlebih dahulu.", Toast.LENGTH_SHORT)
                .show()
            return false
        }
        if (!hasOverlayPermission()) {
            openOverlayPermissionSettings()
            Toast.makeText(
                this,
                "Aktifkan izin 'Tampil di atas aplikasi lain' lalu kembali.",
                Toast.LENGTH_LONG
            ).show()
            return false
        }
        return true
    }

    private fun startTranslatorService(resultCode: Int, data: Intent?) {
        val serviceIntent = Intent(this, TranslatorOverlayService::class.java).apply {
            action = TranslatorOverlayService.ACTION_START
            putExtra(TranslatorOverlayService.EXTRA_RESULT_CODE, resultCode)
            if (data != null) {
                putExtra(TranslatorOverlayService.EXTRA_RESULT_DATA, data)
            }
        }
        ContextCompat.startForegroundService(this, serviceIntent)
    }
}
