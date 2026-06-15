package com.example.data

import androidx.room.Entity
import androidx.room.PrimaryKey
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Entity(tableName = "sms_messages")
data class SmsMessage(
    @PrimaryKey(autoGenerate = true) val id: Int = 0,
    val sender: String,
    val body: String,
    val serviceName: String,
    val extractedCode: String,
    val timestamp: Long = System.currentTimeMillis(),
    val isRead: Boolean = false
) {
    val formattedTime: String
        get() {
            val sdf = SimpleDateFormat("HH:mm", Locale.getDefault())
            return sdf.format(Date(timestamp))
        }

    val formattedDate: String
        get() {
            val sdf = SimpleDateFormat("dd/MM/yyyy", Locale.getDefault())
            return sdf.format(Date(timestamp))
        }
}

object SmsParser {
    fun extractVerificationDetails(sender: String, body: String): Pair<String, String> {
        val cleanBody = body.lowercase()
        val cleanSender = sender.trim()
        
        // 1. Identify Service Name
        val serviceName = when {
            cleanBody.contains("github") -> "GitHub"
            cleanBody.contains("google") || cleanBody.contains("g-") -> "Google"
            cleanBody.contains("facebook") || cleanBody.contains("fb-") || cleanBody.contains("fb ") -> "Facebook"
            cleanBody.contains("openai") || cleanBody.contains("chatgpt") -> "OpenAI"
            cleanBody.contains("microsoft") -> "Microsoft"
            cleanBody.contains("amazon") -> "Amazon"
            cleanBody.contains("whatsapp") -> "WhatsApp"
            cleanBody.contains("gmail") -> "Gmail"
            cleanBody.contains("discord") -> "Discord"
            cleanBody.contains("steam") -> "Steam"
            cleanBody.contains("telegram") -> "Telegram"
            cleanBody.contains("instagram") -> "Instagram"
            cleanBody.contains("netflix") -> "Netflix"
            cleanBody.contains("banco") || cleanBody.contains("tarjeta") || cleanBody.contains("bank") || cleanBody.contains("token") -> "Banco"
            cleanSender.any { it.isLetter() } -> cleanSender
            else -> "SMS"
        }
        
        // 2. Extract Code
        // G-XXXXXX pattern
        val gPattern = Regex("""\b[Gg]-\d{6}\b""")
        gPattern.find(body)?.let { return Pair(serviceName, it.value) }
        
        // XX-XXXX or [letter]{2,3}-XXXXXX
        val prefixPattern = Regex("""\b[A-Za-z]{2,3}-\d{4,8}\b""")
        prefixPattern.find(body)?.let { return Pair(serviceName, it.value) }

        // Group of 3 spaces group of 3 (e.g. 123 456)
        val spaceGroupPattern = Regex("""\b(\d{3})\s(\d{3})\b""")
        spaceGroupPattern.find(body)?.let { return Pair(serviceName, "${it.groupValues[1]} ${it.groupValues[2]}") }

        // Standard 4 to 8 digit numbers
        val numPattern = Regex("""\b\d{4,8}\b""")
        val matches = numPattern.findAll(body).toList()
        
        val keywords = listOf("código", "code", "verificacion", "verify", "verification", "otp", "2fa", "token", "pin")
        var fallbackCode = ""
        
        for (match in matches) {
            val code = match.value
            if (code == "2026") continue // Avoid matching current year if in the text
            fallbackCode = code
            val startIndex = maxOf(0, match.range.first - 30)
            val endIndex = minOf(body.length, match.range.last + 30)
            val context = cleanBody.substring(startIndex, endIndex)
            if (keywords.any { context.contains(it) }) {
                return Pair(serviceName, code)
            }
        }
        
        if (fallbackCode.isNotEmpty()) {
            return Pair(serviceName, fallbackCode)
        }
        
        return Pair(serviceName, "")
    }
}
