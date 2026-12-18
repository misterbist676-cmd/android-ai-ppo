package com.example.android_aippo

/**
 * Сообщение в чате.
 * isSender = true — сообщение пользователя, false — ответ ИИ-агента.
 */
data class ChatMessage(
    val text: String,
    val timestamp: Long = System.currentTimeMillis(),
    val isSender: Boolean = true
) {
    fun toJson(): String {
        return """{"text":"${text.replace("\"", "\\\"")}","timestamp":$timestamp,"isSender":$isSender}"""
    }

    companion object {
        fun fromJson(json: String): ChatMessage? {
            try {
                var text = ""
                var timestamp = System.currentTimeMillis()
                var isSender = true

                // Простой парсер JSON без внешних библиотек
                val textMatch = "\"text\":\"([^\"]*)\"".toRegex().find(json)
                if (textMatch != null) {
                    text = textMatch.groupValues[1].replace("\\\"", "\"")
                }
                val tsMatch = "\"timestamp\":(\\d+)".toRegex().find(json)
                if (tsMatch != null) {
                    timestamp = tsMatch.groupValues[1].toLong()
                }
                val senderMatch = "\"isSender\":(true|false)".toRegex().find(json)
                if (senderMatch != null) {
                    isSender = senderMatch.groupValues[1] == "true"
                }

                return ChatMessage(text, timestamp, isSender)
            } catch (e: Exception) {
                return null
            }
        }
    }
}
