package com.example.android_aippo

import android.app.Notification
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.graphics.PixelFormat
import android.os.Build
import android.os.IBinder
import android.view.Gravity
import android.view.LayoutInflater
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.widget.Button
import android.widget.TextView
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.example.android_aippo.databinding.OverlayLayoutBinding

class OverlayService : Service() {

    private lateinit var windowManager: WindowManager
    private lateinit var overlayView: View
    private lateinit var binding: OverlayLayoutBinding
    private lateinit var windowParams: WindowManager.LayoutParams

    private var isTrainingMode = true
    private var stepCount = 0L
    private var episodeCount = 0L
    private var totalReward = 0.0
    private var fps = 0.0

    private lateinit var prefs: SharedPreferences
    private var lastStatsUpdate = 0L

    // Компоненты ИИ-агента (создаются внутри сервиса)
    private lateinit var screenCaptureManager: ScreenCaptureManager
    private var touchController: TouchControllerService? = null
    private lateinit var rlAgent: OnDeviceRLAgent
    private lateinit var rewardDetector: RewardDetector
    private lateinit var gameLoop: GameLoop

    override fun onBind(intent: Intent?): IBinder? {
        return null
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        // Инициализация компонентов
        screenCaptureManager = ScreenCaptureManager.getInstance(this)
        // TouchControllerService — системный AccessibilityService, получаем ссылку на его экземпляр
        touchController = TouchControllerService.instance
            ?: run {
                // Если сервис ещё не запущен системой, создаём заглушку — методы будут неактивны
                // до тех пор, пока пользователь не включит AccessibilityService в настройках
                null
            }
        rlAgent = OnDeviceRLAgent()
        rewardDetector = RewardDetector()

        // Загрузка сохранённых весов, если есть
        val weightsPath = getWeightsPath(this)
        if (rlAgent.loadWeights(weightsPath)) {
            // Веса загружены — продолжение обучения
        }

        gameLoop = GameLoop(
            context = this,
            screenCapture = screenCaptureManager,
            rlAgent = rlAgent,
            touchController = touchController,
            rewardDetector = rewardDetector,
            overlayService = this
        )

        // Восстанавливаем режим обучения из prefs
        prefs = getSharedPreferences("ai_prefs", MODE_PRIVATE)
        isTrainingMode = prefs.getBoolean("training_mode", true)

        createOverlay()
        startForeground(1, buildNotification())
        return START_STICKY
    }

    private fun createOverlay() {
        windowManager = getSystemService(Context.WINDOW_SERVICE) as WindowManager
        prefs = getSharedPreferences("ai_prefs", MODE_PRIVATE)

        binding = OverlayLayoutBinding.inflate(LayoutInflater.from(this))
        overlayView = binding.root

        windowParams = WindowManager.LayoutParams().apply {
            type = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
            } else {
                WindowManager.LayoutParams.TYPE_PHONE
            }
            flags = WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
                WindowManager.LayoutParams.FLAG_WATCH_OUTSIDE_TOUCH
            format = PixelFormat.TRANSLUCENT
            gravity = Gravity.TOP or Gravity.START
            x = 20
            y = 100
            width = WindowManager.LayoutParams.WRAP_CONTENT
            height = WindowManager.LayoutParams.WRAP_CONTENT
        }

        // Кнопка переключения режима
        binding.btnToggleMode.setOnClickListener {
            isTrainingMode = !isTrainingMode
            gameLoop.setTrainingMode(isTrainingMode)
            binding.overlayModeText.text = if (isTrainingMode) getString(R.string.training) else getString(R.string.playing)
            binding.btnToggleMode.text = if (isTrainingMode) getString(R.string.mode_train) else getString(R.string.mode_play)
            binding.overlayModeText.setTextColor(
                ContextCompat.getColor(
                    this,
                    if (isTrainingMode) R.color.textGreen else R.color.colorPrimary
                )
            )
            saveStats()

            // Запускаем игровой цикл при переходе в любой режим
            if (!gameLoop.isRunning()) {
                gameLoop.start()
            }
        }

        // Настройка кнопок
        binding.btnConfigure.setOnClickListener {
            // Открываем режим настройки координат (перетаскивание маркеров)
            val intent = Intent(this, ButtonConfigActivity::class.java)
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            startActivity(intent)
        }

        // + Награда
        binding.btnRewardPlus.setOnClickListener {
            rewardDetector.addManualReward(5.0)
            totalReward += 5.0
            updateStats()
        }

        // - Штраф
        binding.btnRewardMinus.setOnClickListener {
            rewardDetector.addManualReward(-5.0)
            totalReward -= 5.0
            updateStats()
        }

        // Закрыть оверлей
        binding.btnCloseOverlay.setOnClickListener {
            stopSelf()
        }

        windowManager.addView(overlayView, windowParams)
    }

    private fun buildNotification(): Notification {
        val channelId = "overlay_channel"
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = android.app.NotificationChannel(
                channelId,
                "AI PPO Overlay",
                android.app.NotificationManager.IMPORTANCE_LOW
            )
            (getSystemService(Context.NOTIFICATION_SERVICE) as android.app.NotificationManager)
                .createNotificationChannel(channel)
        }

        val intent = Intent(this, MainActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_NEW_TASK)
        val pendingIntent = PendingIntent.getActivity(this, 0, intent,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)

        return NotificationCompat.Builder(this, channelId)
            .setContentTitle(getString(R.string.app_name))
            .setContentText("ИИ-агент активен поверх игры")
            .setSmallIcon(android.R.drawable.ic_dialog_info)
            .setContentIntent(pendingIntent)
            .setOngoing(true)
            .build()
    }

    fun updateStats(steps: Long = 0, episodes: Long = 0, reward: Double = 0.0, fpsVal: Double = 0.0) {
        if (steps > 0) stepCount = steps
        if (episodes > 0) episodeCount = episodes
        if (reward != 0.0) totalReward = reward
        if (fpsVal != 0.0) fps = fpsVal

        val now = System.currentTimeMillis()
        if (now - lastStatsUpdate > 500) {
            binding.overlayStats.text =
                "${getString(R.string.status_steps, stepCount)}\n" +
                "${getString(R.string.status_episodes, episodeCount)}\n" +
                "${getString(R.string.status_reward, totalReward)}\n" +
                "${getString(R.string.status_fps, fps)}"
            lastStatsUpdate = now
        }
    }

    private fun saveStats() {
        prefs.edit().putBoolean("training_mode", isTrainingMode).apply()
    }

    override fun onDestroy() {
        // Останавливаем игровой цикл и сохраняем веса
        try {
            gameLoop.stop()
        } catch (e: Exception) {
            // Игнорируем
        }
        super.onDestroy()
        try {
            windowManager.removeView(overlayView)
        } catch (e: Exception) {
            // Игнорируем
        }
    }
}
