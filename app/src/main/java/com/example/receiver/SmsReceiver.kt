package com.example.receiver

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.provider.Telephony
import android.util.Log
import com.example.data.SmsDatabase
import com.example.data.SmsMessage
import com.example.data.SmsParser
import com.example.data.SmsRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

class SmsReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action == Telephony.Sms.Intents.SMS_RECEIVED_ACTION) {
            // Ensure the background service and server are active when an SMS arrives
            com.example.server.SmsSyncService.start(context)

            val messages = Telephony.Sms.Intents.getMessagesFromIntent(intent) ?: return
            val db = SmsDatabase.getDatabase(context)
            val repository = SmsRepository(db.smsDao())

            val pendingResult = goAsync()
            CoroutineScope(Dispatchers.IO).launch {
                try {
                    for (sms in messages) {
                        val sender = sms.originatingAddress ?: "Desconocido"
                        val body = sms.messageBody ?: ""

                        val (serviceName, extractedCode) = SmsParser.extractVerificationDetails(sender, body)

                        val smsMessage = SmsMessage(
                            sender = sender,
                            body = body,
                            serviceName = serviceName,
                            extractedCode = extractedCode,
                            timestamp = System.currentTimeMillis()
                        )

                        repository.insert(smsMessage)
                        Log.d("SmsReceiver", "Saved SMS from $sender, service: $serviceName, code: $extractedCode")
                        com.example.server.CloudForwarder.forwardSms(context, smsMessage)
                    }
                } catch (e: Exception) {
                    Log.e("SmsReceiver", "Failed to insert SMS from broadcast", e)
                } finally {
                    pendingResult.finish()
                }
            }
        }
    }
}
