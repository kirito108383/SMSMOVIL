package com.example.ui

import android.app.Application
import android.content.Context
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.example.data.SmsDatabase
import com.example.data.SmsMessage
import com.example.data.SmsParser
import com.example.data.SmsRepository
import com.example.server.SmsHttpServer
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

class SmsViewModel(application: Application) : AndroidViewModel(application) {
    private val database = SmsDatabase.getDatabase(application)
    private val repository = SmsRepository(database.smsDao())
    private val server = SmsHttpServer(repository)

    val smsList: StateFlow<List<SmsMessage>> = repository.allMessages.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5000),
        initialValue = emptyList()
    )

    val serverRunning: StateFlow<Boolean> = com.example.server.SmsSyncService.serverRunning
    val serverUrl: StateFlow<String> = com.example.server.SmsSyncService.serverUrl

    init {
        // Automatically start the service on app launch to make it super seamless for the user
        startServer()
    }

    fun startServer() {
        viewModelScope.launch(Dispatchers.IO) {
            com.example.server.SmsSyncService.start(getApplication())
        }
    }

    fun stopServer() {
        viewModelScope.launch(Dispatchers.IO) {
            com.example.server.SmsSyncService.stop(getApplication())
        }
    }

    fun deleteMessage(id: Int) {
        viewModelScope.launch(Dispatchers.IO) {
            repository.deleteById(id)
        }
    }

    fun clearAllMessages() {
        viewModelScope.launch(Dispatchers.IO) {
            repository.clearAll()
        }
    }

    fun importExistingSms(context: Context) {
        viewModelScope.launch(Dispatchers.IO) {
            try {
                val cursor = context.contentResolver.query(
                    android.net.Uri.parse("content://sms/inbox"),
                    arrayOf("_id", "address", "body", "date"),
                    null,
                    null,
                    "date DESC"
                )

                cursor?.use { c ->
                    val addressIdx = c.getColumnIndexOrThrow("address")
                    val bodyIdx = c.getColumnIndexOrThrow("body")
                    val dateIdx = c.getColumnIndexOrThrow("date")

                    var count = 0
                    while (c.moveToNext() && count < 25) {
                        val sender = c.getString(addressIdx) ?: "Desconocido"
                        val body = c.getString(bodyIdx) ?: ""
                        val timestamp = c.getLong(dateIdx)

                        val (serviceName, extractedCode) = SmsParser.extractVerificationDetails(sender, body)

                        // Only import verification/code-related SMS or numeric senders
                        if (extractedCode.isNotEmpty() || 
                            body.lowercase().contains("code") || 
                            body.lowercase().contains("código") || 
                            body.lowercase().contains("verific") ||
                            body.lowercase().contains("clave") ||
                            body.lowercase().contains("token")
                        ) {
                            repository.insert(
                                SmsMessage(
                                    sender = sender,
                                    body = body,
                                    serviceName = serviceName,
                                    extractedCode = extractedCode,
                                    timestamp = timestamp
                                )
                            )
                            count++
                        }
                    }
                }
            } catch (e: Exception) {
                e.printStackTrace()
            }
        }
    }

    fun simulateVerificationCode() {
        viewModelScope.launch(Dispatchers.IO) {
            val sampleServices = listOf("GitHub", "Google", "Facebook", "OpenAI", "Microsoft")
            val selectedService = sampleServices.random()
            val mockupCodes = listOf("829 312", "G-481029", "FB-92182", "551203", "MS-88129")
            val code = mockupCodes[sampleServices.indexOf(selectedService)]
            val sampleMsg = when (selectedService) {
                "GitHub" -> "Your GitHub login verification code is $code. Do not share."
                "Google" -> "Your Google security verification code is $code"
                "Facebook" -> "Use $code as Facebook 2FA verification key"
                "OpenAI" -> "OpenAI verification: $code"
                else -> "Use code $code to verify connection status on SyncSMS."
            }

            // Clear old demo ones if they exist to keep it incredibly neat
            repository.clearAll()

            val demoGoogle = SmsMessage(
                sender = "220-00",
                body = "G-481029 es tu código de verificación de Google.",
                serviceName = "Google",
                extractedCode = "G-481029",
                timestamp = System.currentTimeMillis() - 45000
            )
            val demoGithub = SmsMessage(
                sender = "+1 (650) 555-0123",
                body = "Your GitHub security verification code is 829 312.",
                serviceName = "GitHub",
                extractedCode = "829 312",
                timestamp = System.currentTimeMillis() - 120000
            )
            val simulatedMessage = SmsMessage(
                sender = when (selectedService) {
                    "Google" -> "220-00"
                    "Facebook" -> "32665"
                    "GitHub" -> "+1 (650) 555-0123"
                    else -> "AUTH_SMS"
                },
                body = sampleMsg,
                serviceName = selectedService,
                extractedCode = code,
                timestamp = System.currentTimeMillis()
            )

            repository.insert(demoGoogle)
            repository.insert(demoGithub)
            repository.insert(simulatedMessage)
            com.example.server.CloudForwarder.forwardSms(getApplication(), simulatedMessage)
        }
    }

    override fun onCleared() {
        super.onCleared()
        // The server is hosted on SmsSyncService; we do not stop it here to support background runs.
    }

    class Factory(private val application: Application) : ViewModelProvider.Factory {
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            if (modelClass.isAssignableFrom(SmsViewModel::class.java)) {
                @Suppress("UNCHECKED_CAST")
                return SmsViewModel(application) as T
            }
            throw IllegalArgumentException("Unknown ViewModel class")
        }
    }
}
