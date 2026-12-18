package com.example.android_aippo

/**
 * Система подсчёта наград по кадрам экрана.
 * Анализ движения/исследования карты по разнице кадров, отслеживание изменений
 * цвета в настраиваемых зонах HP и индикатора попадания/счёта.
 */
class RewardDetector(
    private val frameWidth: Int = 64,
    private val frameHeight: Int = 64
) {

    private var prevFrame: FloatArray? = null
    private var totalReward: Double = 0.0

    // Пороги (калибруются под свою игру)
    private val motionThreshold = 0.01f      // минимальное движение для награды
    private val motionRewardScale = 0.05f    // коэффициент награды за движение
    private val hitReward = 5.0              // награда за попадание / фраг
    private val damagePenalty = -5.0         // штраф за потерю HP / поражение

    // Настраиваемые зоны (нормализованные 0..1)
    private val hitZoneTop = 0.4f
    private val hitZoneBottom = 0.6f
    private val hitZoneLeft = 0.4f
    private val hitZoneRight = 0.6f

    private val damageZoneTop = 0.3f
    private val damageZoneBottom = 0.7f
    private val damageZoneLeft = 0.3f
    private val damageZoneRight = 0.7f

    private val damageRedThreshold = 150f   // порог ярко-красного для урона

    // -------------------- Основной метод расчёта награды --------------------

    fun computeReward(frame: FloatArray): Float {
        var reward = 0.0

        // 1. Движение / исследование карты (разница кадров)
        if (prevFrame != null) {
            val motion = computeMotionScore(frame, prevFrame!!)
            if (motion > motionThreshold) {
                reward += motion * motionRewardScale
            }
        }
        prevFrame = frame.copyOf()

        // 2. Попадание / фраг (+5) — детекция по яркости в зоне попадания
        //    (например, красная вспышка по центру экрана)
        if (isHitDetected(frame)) {
            reward += hitReward
        }

        // 3. Потеря HP / поражение (-5) — детекция красного затемнения
        if (isDamageDetected(frame)) {
            reward += damagePenalty
        }

        totalReward += reward
        return reward.toFloat()
    }

    private fun computeMotionScore(current: FloatArray, previous: FloatArray): Float {
        var diff = 0.0
        val size = current.size
        for (i in 0 until size) {
            diff += Math.abs(current[i] - previous[i])
        }
        return (diff / size).toFloat() // 0..1 (так как фреймы нормализованы 0..1)
    }

    private fun isHitDetected(frame: FloatArray): Boolean {
        // Зона попадания: средняя яркость в центре экрана
        var sum = 0f
        var count = 0
        val top = (hitZoneTop * frameHeight).toInt().coerceAtLeast(0).coerceAtMost(frameHeight - 1)
        val bottom = (hitZoneBottom * frameHeight).toInt().coerceAtLeast(0).coerceAtMost(frameHeight - 1)
        val left = (hitZoneLeft * frameWidth).toInt().coerceAtLeast(0).coerceAtMost(frameWidth - 1)
        val right = (hitZoneRight * frameWidth).toInt().coerceAtLeast(0).coerceAtMost(frameWidth - 1)

        for (y in top until bottom) {
            for (x in left until right) {
                sum += frame[y * frameWidth + x]
                count++
            }
        }
        if (count == 0) return false
        val mean = sum / count
        return mean > 0.7f // порог вспышки
    }

    private fun isDamageDetected(frame: FloatArray): Boolean {
        // Зона урона: доля ярко-красных пикселей (в grayscale это просто высокая яркость в зоне)
        // Для более точной детекции цвета нужен RGB кадр; здесь упрощённо по яркости
        var sum = 0f
        var count = 0
        val top = (damageZoneTop * frameHeight).toInt().coerceAtLeast(0).coerceAtMost(frameHeight - 1)
        val bottom = (damageZoneBottom * frameHeight).toInt().coerceAtLeast(0).coerceAtMost(frameHeight - 1)
        val left = (damageZoneLeft * frameWidth).toInt().coerceAtLeast(0).coerceAtMost(frameWidth - 1)
        val right = (damageZoneRight * frameWidth).toInt().coerceAtLeast(0).coerceAtMost(frameWidth - 1)

        for (y in top until bottom) {
            for (x in left until right) {
                sum += frame[y * frameWidth + x]
                count++
            }
        }
        if (count == 0) return false
        val mean = sum / count
        return mean > 0.6f // порог красного затемнения
    }

    // -------------------- Ручное подкрепление (кнопки + / - на оверлее) --------------------

    fun addManualReward(amount: Double) {
        totalReward += amount
    }

    fun getTotalReward(): Double = totalReward

    fun reset() {
        prevFrame = null
        totalReward = 0.0
    }

    // -------------------- Настройка зон --------------------

    fun setHitZone(top: Float, bottom: Float, left: Float, right: Float) {
        hitZoneTop = top; hitZoneBottom = bottom; hitZoneLeft = left; hitZoneRight = right
    }

    fun setDamageZone(top: Float, bottom: Float, left: Float, right: Float) {
        damageZoneTop = top; damageZoneBottom = bottom; damageZoneLeft = left; damageZoneRight = right
    }
}
