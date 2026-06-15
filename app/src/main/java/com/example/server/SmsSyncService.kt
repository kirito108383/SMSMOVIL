package com.example.server

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Context
import android.content.Intent
import java.net.NetworkInterface
import android.os.Build
import android.os.IBinder
import android.util.Log
import androidx.core.app.NotificationCompat
import com.example.data.SmsDatabase
import com.example.data.SmsRepository
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.net.Inet4Address
import java.util.Collections

class SmsSyncService : Service() {
    private var server: SmsHttpServer? = null
    private var isRunning = false

    override fun onCreate() {
        super.onCreate()
        Log.d("SmsSyncService", "Sync Service Created")
        val db = SmsDatabase.getDatabase(applicationContext)
        val repository = SmsRepository(db.smsDao())
        server = SmsHttpServer(repository)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        Log.d("SmsSyncService", "Sync Service Start Command triggered")
        
        // Show low priority notification to ensure system keeps service alive in background
        createNotificationChannelAndStartForeground()

        if (!isRunning) {
            Thread {
                try {
                    val url = server?.start()
                    if (url != null) {
                        _serverUrl.value = url
                        _serverRunning.value = true
                        isRunning = true
                        Log.d("SmsSyncService", "Server started successfully inside Service at: $url")
                    } else {
                        Log.e("SmsSyncService", "Server start returned null URL")
                    }
                } catch (e: Exception) {
                    Log.e("SmsSyncService", "Failed to start server in Service: ${e.message}", e)
                }
            }.start()
        }

        return START_STICKY
    }

    private fun createNotificationChannelAndStartForeground() {
        val channelId = "sms_sync_service_channel"
        val channelName = "Sincronizador SMS Silencioso"
        
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                channelId,
                channelName,
                NotificationManager.IMPORTANCE_LOW
            )
            val manager = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            manager.createNotificationChannel(channel)
        }

        // Standard notification showing status so Android does not kill the thread
        val notification = NotificationCompat.Builder(this, channelId)
            .setContentTitle("Sincronización SMS Activa")
            .setContentText("El servidor local está listo para recibir códigos reales en tu PC.")
            .setSmallIcon(android.R.drawable.ic_popup_sync)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .build()

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(1337, notification, android.content.pm.ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
        } else {
            startForeground(1337, notification)
        }
    }

    override fun onDestroy() {
        super.onDestroy()
        Log.d("SmsSyncService", "Sync Service Destroyed")
        Thread {
            server?.stop()
            _serverRunning.value = false
            _serverUrl.value = ""
            isRunning = false
        }.start()
    }

    override fun onBind(intent: Intent?): IBinder? {
        return null
    }

    companion object {
        private val _serverRunning = MutableStateFlow(false)
        val serverRunning: StateFlow<Boolean> = _serverRunning.asStateFlow()

        private val _serverUrl = MutableStateFlow("")
        val serverUrl: StateFlow<String> = _serverUrl.asStateFlow()

        fun start(context: Context) {
            try {
                val intent = Intent(context, SmsSyncService::class.java)
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    context.startForegroundService(intent)
                } else {
                    context.startService(intent)
                }
            } catch (e: Exception) {
                Log.e("SmsSyncService", "Failed to start service safely", e)
            }
        }

        fun stop(context: Context) {
            try {
                val intent = Intent(context, SmsSyncService::class.java)
                context.stopService(intent)
            } catch (e: Exception) {
                Log.e("SmsSyncService", "Failed to stop service safely", e)
            }
        }
    }
}
