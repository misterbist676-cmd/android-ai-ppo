package com.example.android_aippo

import android.content.Context
import android.os.Handler
import android.os.Looper
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Основной игровой цикл. Связывает все компоненты:
 *  ScreenCaptureManager -> OnDeviceRLAgent -> TouchControllerService -> RewardDetector
 *
 * Работает автономно на телефоне без ПК и USB.
 */
class GameLoop(
    private val context: Context,
    private val screenCapture: ScreenCaptureManager,
    private val rlAgent: OnDeviceRLAgent,
    private val touchController: TouchControllerService?,
    private val rewardDetector: RewardDetector,
    private val overlayService: OverlayService?
) {

    private val running = AtomicBoolean(false)
    private val handler = Handler(Looper.getMainLooper())
    private var loopTask: Runnable? = null

    private var stepCount = 0L
    private var episodeCount = 0L
    private var totalReward = 0.0

    private var isTraining = true
    private var lastObs: FloatArray? = null

    fun start() {
        if (running.get()) return
        running.set(true)
        stepCount = 0
        totalReward = 0.0
        rewardDetector.reset()
        rlAgent.resetEpisode()
        screenCapture.resetStack()
        lastObs = null

        // Запуск захвата экрана
        screenCapture.startCapture()

        loopTask = Runnable {
            while (running.get()) {
                try {
                    val obs = screenCapture.getObservation() // 4x64x64, 0..1

                    // Выбор действия
                    val action = if (isTraining) rlAgent.act(obs) else rlAgent.actDeterministic(obs)

                    // Выполнение действия в игре
                    executeAction(action)

                    // Небольшая задержка для выполнения действия в игре
                    Thread.sleep(150)

                    // Захват следующего кадра для расчёта награды
                    val nextObs = screenCapture.getObservation()
                    val reward = rewardDetector.computeReward(nextObs)

                    // Обучение агента (A2C) — передаём предыдущее наблюдение для корректного backprop
                    if (isTraining) {
                        rlAgent.learn(reward.toFloat(), done = false, nextObs = nextObs, prevObs = lastObs)
                    }

                    lastObs = nextObs.copyOf()
                    stepCount++
                    totalReward += reward

                    // Каждые 100 шагов сохраняем веса
                    if (stepCount % 100 == 0) {
                        episodeCount++
                        rlAgent.saveWeights(getWeightsPath())
                    }

                    // Обновление оверлея
                    handler.post {
                        overlayService?.updateStats(
                            steps = stepCount,
                            episodes = episodeCount,
                            reward = totalReward,
                            fpsVal = 30.0
                        )
                    }

                    // Пауза между шагами (~30 FPS)
                    Thread.sleep(33)

                } catch (e: Exception) {
                    e.printStackTrace()
                    Thread.sleep(100)
                }
            }
        }

        val thread = Thread(loopTask)
        thread.isDaemon = true
        thread.start()
    }

    fun stop() {
        running.set(false)
        screenCapture.stopCapture()
        rlAgent.saveWeights(getWeightsPath())
    }

    fun setTrainingMode(training: Boolean) {
        isTraining = training
    }

    private fun executeAction(action: Int) {
        val tc = touchController ?: return // Если AccessibilityService не включён, действия не выполняются
        when (action) {
            0 -> { /* стоять — ничего не делать */ }
            1 -> tc.moveForward()
            2 -> tc.strafeLeft()
            3 -> tc.strafeRight()
            4 -> tc.cameraLeft(sharp = false)
            5 -> tc.cameraRight(sharp = false)
            6 -> tc.cameraLeft(sharp = true)
            7 -> tc.cameraRight(sharp = true)
            8 -> tc.shoot()
            9 -> tc.jump()
            10 -> tc.reload()
        }
    }

    private fun getWeightsPath(): String {
        // Путь к файлу весов во внутренней памяти приложения (работает без root)
        return context.getExternalFilesDir(null)?.absolutePath
            ?.let { "$it/agent_weights.bin" }
            ?: context.filesDir.absolutePath.let { "$it/agent_weights.bin" }
    }

    fun isRunning(): Boolean = running.get()
}
