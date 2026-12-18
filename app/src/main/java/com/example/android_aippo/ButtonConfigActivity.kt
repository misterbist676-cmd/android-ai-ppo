package com.example.android_aippo

import android.content.SharedPreferences
import android.os.Bundle
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity

/**
 * Активность настройки координат кнопок через перетаскивание маркеров на экране.
 * Пользователь может перетаскивать маркеры (стик, камера, выстрел, прыжок, перезарядка)
 * и сохранять их позиции в SharedPreferences.
 */
class ButtonConfigActivity : AppCompatActivity() {

    private lateinit var prefs: SharedPreferences
    private lateinit var container: FrameLayout

    private val markers = mutableListOf<MarkerView>()

    data class MarkerView(
        val view: ImageView,
        val name: String,
        var x: Float,
        var y: Float,
        val prefKeyX: String,
        val prefKeyY: String
    )

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        prefs = getSharedPreferences("ai_prefs", MODE_PRIVATE)

        container = FrameLayout(this)
        container.layoutParams = ViewGroup.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.MATCH_PARENT
        )

        val instruction = TextView(this)
        instruction.text = "Перетащите маркеры на нужные кнопки игры, затем нажмите Назад для сохранения"
        instruction.textSize = 16f
        instruction.setPadding(16, 16, 16, 16)
        instruction.setBackgroundColor(0xCC000000.toInt())
        instruction.textColor = 0xFFFFFFFF.toInt()
        container.addView(instruction)

        // Создаём маркеры
        val markerData = listOf(
            Triple("Левый стик", "stick_cx", "stick_cy", prefs.getFloat("stick_cx", 200f), prefs.getFloat("stick_cy", 1800f)),
            Triple("Камера", "camera_cx", "camera_cy", prefs.getFloat("camera_cx", 880f), prefs.getFloat("camera_cy", 1800f)),
            Triple("Выстрел", "shoot_x", "shoot_y", prefs.getFloat("shoot_x", 900f), prefs.getFloat("shoot_y", 2100f)),
            Triple("Прыжок", "jump_x", "jump_y", prefs.getFloat("jump_x", 700f), prefs.getFloat("jump_y", 2100f)),
            Triple("Перезарядка", "reload_x", "reload_y", prefs.getFloat("reload_x", 500f), prefs.getFloat("reload_y", 2100f))
        )

        for ((name, keyX, keyY, startX, startY) in markerData) {
            val marker = ImageView(this)
            marker.setImageResource(android.R.drawable.ic_input_add)
            marker.setColorFilter(0xFF03DAC6.toInt())
            val params = FrameLayout.LayoutParams(60, 60)
            params.leftMargin = (startX - 30).toInt()
            params.topMargin = (startY - 30).toInt()
            marker.layoutParams = params
            marker.tag = name

            val mv = MarkerView(marker, name, startX, startY, keyX, keyY)

            marker.setOnTouchListener { _, event ->
                when (event.action) {
                    MotionEvent.ACTION_DOWN -> true
                    MotionEvent.ACTION_MOVE -> {
                        mv.x = event.rawX
                        mv.y = event.rawY
                        params.leftMargin = (event.rawX - 30).toInt()
                        params.topMargin = (event.rawY - 30).toInt()
                        marker.layoutParams = params
                        true
                    }
                    MotionEvent.ACTION_UP -> {
                        // Сохраняем координаты
                        prefs.edit()
                            .putFloat(mv.prefKeyX, mv.x)
                            .putFloat(mv.prefKeyY, mv.y)
                            .apply()
                        true
                    }
                    else -> false
                }
            }

            container.addView(marker)
            markers.add(mv)
        }

        setContentView(container)
    }

    override fun onBackPressed() {
        super.onBackPressed()
    }
}

// Путь к файлу весов агента во внутренней памяти телефона
fun getWeightsPath(context: android.content.Context): String {
    return context.getExternalFilesDir(null)?.absolutePath
        ?.let { "$it/agent_weights.bin" }
        ?: "/data/data/com.example.android_aippo/files/agent_weights.bin"
}
