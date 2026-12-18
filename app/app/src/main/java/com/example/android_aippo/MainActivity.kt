package com.example.android_aippo

import android.Manifest
import android.app.ActivityManager
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.media.projection.MediaProjectionManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.view.accessibility.AccessibilityManager
import androidx.appcompat.app.AppCompatActivity
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import com.example.android_aippo.databinding.ActivityMainBinding

class MainActivity : AppCompatActivity() {

    private lateinit var binding: ActivityMainBinding

    // Коды запросов разрешений
    private const val REQUEST_OVERLAY = 1001
    private const val REQUEST_ACCESSIBILITY = 1002
    private const val REQUEST_MEDIA_PROJECTION = 1003

    private lateinit var prefs: SharedPreferences
    private lateinit var mediaProjectionManager: MediaProjectionManager

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityMainBinding.inflate(layoutInflater)
        setContentView(binding.root)

        prefs = getSharedPreferences("ai_prefs", MODE_PRIVATE)
        mediaProjectionManager = getSystemService(MEDIA_PROJECTION_SERVICE) as MediaProjectionManager

        // Настройка кнопок разрешений
        binding.btnGrantOverlay.setOnClickListener {
            requestOverlayPermission()
        }
        binding.btnGrantAccessibility.setOnClickListener {
            openAccessibilitySettings()
        }
        binding.btnGrantMediaProjection.setOnClickListener {
            requestMediaProjectionPermission()
        }

        binding.startButton.setOnClickListener {
            if (checkAllPermissions()) {
                startOverlayService()
            } else {
                // Показываем невыданные разрешения
                if (!isOverlayPermissionGranted()) requestOverlayPermission()
                if (!isAccessibilityServiceEnabled()) openAccessibilitySettings()
                if (!isMediaProjectionPermissionGranted()) requestMediaProjectionPermission()
            }
        }

        binding.chatButton.setOnClickListener {
            val intent = Intent(this, ChatActivity::class.java)
            startActivity(intent)
        }

        // Обновляем статус разрешений при старте
        updatePermissionStatus()
    }

    override fun onResume() {
        super.onResume()
        updatePermissionStatus()
    }

    // ---------- Разрешение: OVERLAY (SYSTEM_ALERT_WINDOW) ----------
    private fun isOverlayPermissionGranted(): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            Settings.canDrawOverlays(this)
        } else {
            true
        }
    }

    private fun requestOverlayPermission() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            if (!Settings.canDrawOverlays(this)) {
                val intent = Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                    Uri.parse("package:$packageName"))
                startActivityForResult(intent, REQUEST_OVERLAY)
            }
        }
    }

    // ---------- Разрешение: ACCESSIBILITY ----------
    private fun isAccessibilityServiceEnabled(): Boolean {
        val am = getSystemService(Context.ACCESSIBILITY_SERVICE) as AccessibilityManager
        return am.getEnabledAccessibilityServiceList(AccessibilityManager.FEEDBACK_GENERIC)
            .any { it.id?.contains(packageName) == true }
    }

    private fun openAccessibilitySettings() {
        val intent = Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)
        startActivity(intent)
    }

    // ---------- Разрешение: MEDIA PROJECTION ----------
    private fun isMediaProjectionPermissionGranted(): Boolean {
        return prefs.getBoolean("media_projection_granted", false)
    }

    private fun requestMediaProjectionPermission() {
        // MediaProjection разрешение запрашивается через ScreenCaptureService
        val intent = Intent(this, ScreenCaptureService::class.java)
        intent.action = "REQUEST_MEDIA_PROJECTION"
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            startForegroundService(intent)
        } else {
            startService(intent)
        }
    }

    private fun checkAllPermissions(): Boolean {
        return isOverlayPermissionGranted() &&
            isAccessibilityServiceEnabled() &&
            isMediaProjectionPermissionGranted()
    }

    private fun updatePermissionStatus() {
        binding.permOverlayStatus.text = if (isOverlayPermissionGranted()) {
            getString(R.string.permission_granted)
        } else {
            getString(R.string.permission_denied)
        }
        binding.permOverlayStatus.setTextColor(
            if (isOverlayPermissionGranted()) R.color.textGreen else R.color.textRed
        )

        binding.permAccessibilityStatus.text = if (isAccessibilityServiceEnabled()) {
            getString(R.string.permission_granted)
        } else {
            getString(R.string.permission_denied)
        }
        binding.permAccessibilityStatus.setTextColor(
            if (isAccessibilityServiceEnabled()) R.color.textGreen else R.color.textRed
        )

        binding.permMediaProjectionStatus.text = if (isMediaProjectionPermissionGranted()) {
            getString(R.string.permission_granted)
        } else {
            getString(R.string.permission_denied)
        }
        binding.permMediaProjectionStatus.setTextColor(
            if (isMediaProjectionPermissionGranted()) R.color.textGreen else R.color.textRed
        )
    }

    private fun startOverlayService() {
        val intent = Intent(this, OverlayService::class.java)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            startForegroundService(intent)
        } else {
            startService(intent)
        }
    }

    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        when (requestCode) {
            REQUEST_OVERLAY -> {
                updatePermissionStatus()
                if (isOverlayPermissionGranted()) {
                    // Разрешение оверлея получено
                }
            }
            REQUEST_MEDIA_PROJECTION -> {
                // Результат запроса захвата экрана (MediaProjection)
                if (resultCode == RESULT_OK && data != null) {
                    prefs.edit().putBoolean("media_projection_granted", true).apply()
                    updatePermissionStatus()

                    // Передаём MediaProjection в ScreenCaptureManager
                    val screenCapture = ScreenCaptureManager.getInstance(this)
                    screenCapture.initMediaProjection(
                        mediaProjectionManager,
                        resultCode,
                        data,
                        { obs ->
                            // Коллбэк с новым наблюдением (4x64x64) — будет использоваться OverlayService/GameLoop
                        }
                    )
                } else {
                    prefs.edit().putBoolean("media_projection_granted", false).apply()
                    updatePermissionStatus()
                }
            }
        }
    }
}
