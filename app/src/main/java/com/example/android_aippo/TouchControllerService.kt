package com.example.android_aippo

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.graphics.Path
import android.os.Handler
import android.os.Looper
import android.view.accessibility.AccessibilityEvent
import java.util.*

/**
 * AccessibilityService для эмуляции тапов и свайпов через dispatchGesture.
 * Требует включения в Настройки → Доступность → Android AI PPO.
 *
 * Использует синглтон-паттерн, чтобы OverlayService мог вызывать методы
 * управления на системном экземпляре сервиса.
 */
class TouchControllerService : AccessibilityService() {

    companion object {
        @Volatile var instance: TouchControllerService? = null
    }

    private lateinit var handler: Handler

    // Координаты управления (загружаются из SharedPreferences)
    private var stickCenterX = 200f
    private var stickCenterY = 1800f
    private var stickRadius = 120f

    private var cameraCenterX = 880f
    private var cameraCenterY = 1800f

    private var shootX = 900f
    private var shootY = 2100f
    private var jumpX = 700f
    private var jumpY = 2100f
    private var reloadX = 500f
    private var reloadY = 2100f

    private var swipeDurationMs = 200L

    override fun onCreate() {
        super.onCreate()
        instance = this
        handler = Handler(Looper.getMainLooper())
        loadConfig()
    }

    override fun onDestroy() {
        super.onDestroy()
        if (instance === this) {
            instance = null
        }
    }

    private fun loadConfig() {
        // Загрузка координат из SharedPreferences (настраиваются через ButtonConfigActivity)
        val prefs = getSharedPreferences("ai_prefs", MODE_PRIVATE)
        stickCenterX = prefs.getFloat("stick_cx", 200f).toFloat()
        stickCenterY = prefs.getFloat("stick_cy", 1800f).toFloat()
        stickRadius = prefs.getFloat("stick_radius", 120f).toFloat()

        cameraCenterX = prefs.getFloat("camera_cx", 880f).toFloat()
        cameraCenterY = prefs.getFloat("camera_cy", 1800f).toFloat()

        shootX = prefs.getFloat("shoot_x", 900f).toFloat()
        shootY = prefs.getFloat("shoot_y", 2100f).toFloat()
        jumpX = prefs.getFloat("jump_x", 700f).toFloat()
        jumpY = prefs.getFloat("jump_y", 2100f).toFloat()
        reloadX = prefs.getFloat("reload_x", 500f).toFloat()
        reloadY = prefs.getFloat("reload_y", 2100f).toFloat()

        swipeDurationMs = prefs.getLong("swipe_duration", 200)
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        // Не требуется для нашей задачи
    }

    override fun onInterrupt() {
        // Не требуется
    }

    // ---------- Публичные методы для вызова из OverlayService /ゲームループ ----------

    fun tap(x: Float, y: Float) {
        val path = Path().apply { moveTo(x, y) }
        val stroke = GestureDescription.StrokeDescription(
            path, System.currentTimeMillis(), 50 // DOWN -> UP через 50мс
        )
        val gesture = GestureDescription.Builder().addStroke(stroke).build()
        dispatchGesture(gesture, null, null)
    }

    fun swipe(fromX: Float, fromY: Float, toX: Float, toY: Float, durationMs: Long) {
        val path = Path().apply {
            moveTo(fromX, fromY)
            lineTo(toX, toY)
        }
        val stroke = GestureDescription.StrokeDescription(
            path, System.currentTimeMillis(), durationMs
        )
        val gesture = GestureDescription.Builder().addStroke(stroke).build()
        dispatchGesture(gesture, null, null)
    }

    // ---------- Предустановленные действия игрока ----------

    fun moveForward() {
        swipe(stickCenterX, stickCenterY, stickCenterX, stickCenterY - stickRadius * 0.8f, swipeDurationMs)
    }

    fun moveBackward() {
        swipe(stickCenterX, stickCenterY, stickCenterX, stickCenterY + stickRadius * 0.8f, swipeDurationMs)
    }

    fun strafeLeft() {
        swipe(stickCenterX, stickCenterY, stickCenterX - stickRadius * 0.8f, stickCenterY, swipeDurationMs)
    }

    fun strafeRight() {
        swipe(stickCenterX, stickCenterY, stickCenterX + stickRadius * 0.8f, stickCenterY, swipeDurationMs)
    }

    fun cameraLeft(sharp: Boolean = false) {
        val dur = if (sharp) swipeDurationMs / 2 else swipeDurationMs
        swipe(cameraCenterX, cameraCenterY, cameraCenterX - stickRadius, cameraCenterY, dur)
    }

    fun cameraRight(sharp: Boolean = false) {
        val dur = if (sharp) swipeDurationMs / 2 else swipeDurationMs
        swipe(cameraCenterX, cameraCenterY, cameraCenterX + stickRadius, cameraCenterY, dur)
    }

    fun cameraUp() {
        swipe(cameraCenterX, cameraCenterY, cameraCenterX, cameraCenterY - stickRadius * 0.8f, swipeDurationMs)
    }

    fun cameraDown() {
        swipe(cameraCenterX, cameraCenterY, cameraCenterX, cameraCenterY + stickRadius * 0.8f, swipeDurationMs)
    }

    fun shoot() {
        tap(shootX, shootY)
    }

    fun jump() {
        tap(jumpX, jumpY)
    }

    fun reload() {
        tap(reloadX, reloadY)
    }

    fun moveAndTurn(moveAction: () -> Unit, turnAction: () -> Unit) {
        // Выполняем движение и поворот примерно одновременно
        moveAction()
        turnAction()
    }
}
