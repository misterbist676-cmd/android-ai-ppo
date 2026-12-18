package com.example.android_aippo

import android.content.SharedPreferences
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.*
import androidx.appcompat.app.AppCompatActivity
import com.example.android_aippo.databinding.ActivityChatBinding

/**
 * Экран чата для общения с ИИ-агентом.
 * Сообщения хранятся локально в SharedPreferences (без сервера, без интернета).
 */
class ChatActivity : AppCompatActivity() {

    private lateinit var binding: ActivityChatBinding
    private lateinit var prefs: SharedPreferences

    private val messages = mutableListOf<ChatMessage>()
    private val handler = Handler(Looper.getMainLooper())

    private const val PREFS_KEY = "chat_messages"
    private const val MAX_MESSAGES = 100

    // Предустановленные ответы ИИ-агента (на основе событий в игре)
    private val aiResponses = listOf(
        "Понял,continue обучение.",
        "Я заметил действие в игре.",
        "Награда получена. Продолжаю.",
        "Эпизод завершён. Сохраняю веса.",
        "Готов к следующей команде.",
        "ИИ-агент онлайн.",
        "Обучение в процессе...",
        "Команда принята."
    )

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityChatBinding.inflate(layoutInflater)
        setContentView(binding.root)

        prefs = getSharedPreferences("ai_chat", MODE_PRIVATE)

        loadMessages()

        // Отправка сообщения по кнопке
        binding.btnSend.setOnClickListener {
            sendMessage(binding.inputMessage.text.toString())
        }

        // Отправка по клавише Enter
        binding.inputMessage.setOnEditorActionListener { _, actionId, _ ->
            if (actionId == android.view.inputmethod.EditorInfo.IME_ACTION_SEND) {
                sendMessage(binding.inputMessage.text.toString())
                true
            } else {
                false
            }
        }

        // Кнопка очистки чата
        binding.btnClear.setOnClickListener {
            clearChat()
        }

        scrollToBottom()
    }

    private fun sendMessage(text: String) {
        if (TextUtils.isEmpty(text.trim())) return

        binding.inputMessage.text.clear()

        // Добавляем сообщение пользователя
        val userMsg = ChatMessage(text, isSender = true)
        addMessage(userMsg)
        saveMessages()

        // Получаем ответ от ИИ-агента
        val aiResponse = getAIResponse(text)
        handler.postDelayed({
            addMessage(ChatMessage(aiResponse, isSender = false))
            saveMessages()
        }, 800)
    }

    private fun getAIResponse(userText: String): String {
        val lower = userText.lowercase()

        // Простая реакция на ключевые слова
        return when {
            lower.contains("обуч") || lower.contains("учи") ->
                "ИИ-агент обучается методом PPO. Возможно, стоит запустить обучение через оверлей."
            lower.contains("статус") || lower.contains("прогресс") ->
                "Прогресс обучения можно посмотреть на плавающей панели (оверлей)."
            lower.contains("координат") || lower.contains("кнопк") ->
                "Настройте координаты кнопок через «Настроить кнопки» на оверлее."
            lower.contains("помощь") || lower.contains("хелп") ->
                "Доступные команды: статус, координаты, обучение, сброс. Или просто напишите сообщение."
            lower.contains("сброс") || lower.contains("рестарт") ->
                "Сброс весов агента доступен через оверлей (остановка и повторный запуск)."
            else -> aiResponses.random()
        }
    }

    private fun addMessage(message: ChatMessage) {
        messages.add(message)
        if (messages.size > MAX_MESSAGES) {
            messages.removeAt(0)
        }

        val container = binding.messagesContainer
        val msgView = createMessageView(message)
        container.addView(msgView)

        scrollToBottom()
    }

    private fun createMessageView(message: ChatMessage): TextView {
        val tv = TextView(this)
        val time = java.text.SimpleDateFormat("HH:mm", java.util.Locale.getDefault())
            .format(java.util.Date(message.timestamp))

        val displayText = if (message.isSender) {
            "Вы [$time]\n${message.text}"
        } else {
            "ИИ [$time]\n${message.text}"
        }

        tv.text = displayText
        tv.textSize = 14f
        tv.setPadding(16, 12, 16, 12)
        tv.layoutParams = ViewGroup.MarginLayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.WRAP_CONTENT
        )

        if (message.isSender) {
            // Сообщение пользователя — справа, пузырь отправленного
            tv.setBackgroundResource(R.drawable.chat_bubble_sent)
            tv.setTextColor(android.graphics.Color.WHITE)
            tv.gravity = Gravity.END
            val params = tv.layoutParams as ViewGroup.MarginLayoutParams
            params.setMargins(60, 4, 16, 4)
        } else {
            // Сообщение ИИ — слева, пузырь полученного
            tv.setBackgroundResource(R.drawable.chat_bubble_received)
            tv.setTextColor(android.graphics.Color.WHITE)
            tv.gravity = Gravity.START
            val params = tv.layoutParams as ViewGroup.MarginLayoutParams
            params.setMargins(16, 4, 60, 4)
        }

        return tv
    }

    private fun scrollToBottom() {
        binding.messagesContainer.post {
            binding.scrollView.fullScroll(View.FOCUS_DOWN)
        }
    }

    private fun saveMessages() {
        val jsonList = messages.map { it.toJson() }.toTypedArray()
        prefs.edit().putStringSet(PREFS_KEY, jsonList.toSet()).apply()
    }

    private fun loadMessages() {
        val jsonSet = prefs.getStringSet(PREFS_KEY, emptySet()) ?: return
        messages.clear()
        for (json in jsonSet) {
            ChatMessage.fromJson(json)?.let { messages.add(it) }
        }

        // Восстанавливаем view
        val container = binding.messagesContainer
        container.removeAllViews()
        for (msg in messages) {
            container.addView(createMessageView(msg))
        }
        scrollToBottom()
    }

    private fun clearChat() {
        messages.clear()
        binding.messagesContainer.removeAllViews()
        prefs.edit().remove(PREFS_KEY).apply()
    }

    override fun onDestroy() {
        saveMessages()
        super.onDestroy()
    }
}
