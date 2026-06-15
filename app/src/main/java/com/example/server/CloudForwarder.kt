package com.example.server

import android.content.Context
import android.content.SharedPreferences
import android.util.Log
import com.example.data.SmsMessage
import okhttp3.Call
import okhttp3.Callback
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import java.io.IOException
import java.util.UUID

object CloudForwarder {
    private const val PREFS_NAME = "syncsms_cloud_prefs"
    private const val KEY_ENABLED = "cloud_sync_enabled"
    private const val KEY_TYPE = "cloud_sync_type" // "ntfy" or "telegram"
    private const val KEY_NTFY_TOPIC = "ntfy_topic"
    private const val KEY_TELEGRAM_TOKEN = "telegram_token"
    private const val KEY_TELEGRAM_CHAT_ID = "telegram_chat_id"

    private val client = OkHttpClient()

    private fun getPrefs(context: Context): SharedPreferences {
        return context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    }

    fun isEnabled(context: Context): Boolean {
        return getPrefs(context).getBoolean(KEY_ENABLED, false)
    }

    fun setEnabled(context: Context, enabled: Boolean) {
        getPrefs(context).edit().putBoolean(KEY_ENABLED, enabled).apply()
    }

    fun getSyncType(context: Context): String {
        return getPrefs(context).getString(KEY_TYPE, "ntfy") ?: "ntfy"
    }

    fun setSyncType(context: Context, type: String) {
        getPrefs(context).edit().putString(KEY_TYPE, type).apply()
    }

    fun getNtfyTopic(context: Context): String {
        var topic = getPrefs(context).getString(KEY_NTFY_TOPIC, "") ?: ""
        if (topic.isEmpty()) {
            // Generate a persistent, unique, hard-to-guess topic for this student
            val randomId = UUID.randomUUID().toString().take(8).lowercase()
            topic = "syncsms_$randomId"
            getPrefs(context).edit().putString(KEY_NTFY_TOPIC, topic).apply()
        }
        return topic
    }

    fun setNtfyTopic(context: Context, topic: String) {
        getPrefs(context).edit().putString(KEY_NTFY_TOPIC, topic.trim()).apply()
    }

    fun getTelegramToken(context: Context): String {
        return getPrefs(context).getString(KEY_TELEGRAM_TOKEN, "") ?: ""
    }

    fun setTelegramToken(context: Context, token: String) {
        getPrefs(context).edit().putString(KEY_TELEGRAM_TOKEN, token.trim()).apply()
    }

    fun getTelegramChatId(context: Context): String {
        return getPrefs(context).getString(KEY_TELEGRAM_CHAT_ID, "") ?: ""
    }

    fun setTelegramChatId(context: Context, chatId: String) {
        getPrefs(context).edit().putString(KEY_TELEGRAM_CHAT_ID, chatId.trim()).apply()
    }

    /**
     * Forwards an SMS verification code to the remote PC/account in real time.
     */
    fun forwardSms(context: Context, sms: SmsMessage) {
        if (!isEnabled(context)) {
            Log.d("CloudForwarder", "Remote sync is disabled, skipping forward.")
            return
        }

        val type = getSyncType(context)
        Log.d("CloudForwarder", "Attempting to forward SMS via $type")

        if (type == "ntfy") {
            val topic = getNtfyTopic(context)
            if (topic.isEmpty()) return

            val url = "https://ntfy.sh/$topic"
            val messageTitle = "🔑 Código [${sms.serviceName}]"
            val messageBody = if (sms.extractedCode.isNotEmpty()) {
                "Código: ${sms.extractedCode}\nRemitente: ${sms.sender}\n\n${sms.body}"
            } else {
                "De: ${sms.sender}\n\n${sms.body}"
            }

            // ntfy.sh accepts simple POST body as text, with metadata in headers
            val mediaType = "text/plain; charset=utf-8".toMediaType()
            val requestBody = messageBody.toRequestBody(mediaType)

            val request = Request.Builder()
                .url(url)
                .post(requestBody)
                .addHeader("Title", messageTitle)
                .addHeader("Priority", "high")
                .addHeader("Tags", "key,sms_sync")
                .build()

            client.newCall(request).enqueue(object : Callback {
                override fun onFailure(call: Call, e: IOException) {
                    Log.e("CloudForwarder", "Failed to POST to ntfy.sh", e)
                }

                override fun onResponse(call: Call, response: Response) {
                    response.use {
                        if (it.isSuccessful) {
                            Log.d("CloudForwarder", "Successfully forwarded SMS to ntfy.sh topic: $topic")
                        } else {
                            Log.e("CloudForwarder", "Failed response from ntfy.sh code: ${response.code}")
                        }
                    }
                }
            })
        } else if (type == "telegram") {
            val token = getTelegramToken(context)
            val chatId = getTelegramChatId(context)

            if (token.isEmpty() || chatId.isEmpty()) {
                Log.w("CloudForwarder", "Telegram token or chat id is empty. Skipping.")
                return
            }

            val text = buildString {
                append("🔑 *Código ${sms.serviceName} Interceptado!*\n\n")
                if (sms.extractedCode.isNotEmpty()) {
                    append("💬 Código: `${sms.extractedCode}`\n")
                }
                append("📱 De: `${sms.sender}`\n\n")
                append("_Mensaje completo:_ \n${sms.body}")
            }

            // Create JSON request body for Telegram api
            val jsonMedia = "application/json; charset=utf-8".toMediaType()
            val escapedText = text.replace("\"", "\\\"").replace("\n", "\\n")
            val jsonBody = """
                {
                    "chat_id": "$chatId",
                    "text": "$escapedText",
                    "parse_mode": "Markdown"
                }
            """.trimIndent()

            val requestBody = jsonBody.toRequestBody(jsonMedia)
            val url = "https://api.telegram.org/bot$token/sendMessage"

            val request = Request.Builder()
                .url(url)
                .post(requestBody)
                .build()

            client.newCall(request).enqueue(object : Callback {
                override fun onFailure(call: Call, e: IOException) {
                    Log.e("CloudForwarder", "Failed to send message to Telegram Bot", e)
                }

                override fun onResponse(call: Call, response: Response) {
                    response.use {
                        if (it.isSuccessful) {
                            Log.d("CloudForwarder", "Successfully forwarded SMS to Telegram chat: $chatId")
                        } else {
                            Log.e("CloudForwarder", "Failed response from Telegram: ${response.code} body: ${response.body?.string()}")
                        }
                    }
                }
            })
        }
    }
}
