package com.layoutaura.smsgateway

import android.content.Intent
import androidx.core.content.ContextCompat
import com.google.firebase.messaging.FirebaseMessagingService
import com.google.firebase.messaging.RemoteMessage
import java.util.concurrent.Executors

class FcmService : FirebaseMessagingService() {

    private val executor = Executors.newSingleThreadExecutor()

    override fun onNewToken(token: String) {
        super.onNewToken(token)
        val vault = LocalVault(applicationContext)
        vault.put("fcm_token", token)
        val deviceToken = vault.get("device_token") ?: return
        executor.execute {
            try {
                ApiClient.updateFcmToken(deviceToken, token)
            } catch (_: Exception) {
            }
        }
    }

    override fun onMessageReceived(message: RemoteMessage) {
        super.onMessageReceived(message)
        if (message.data["type"] == "sms_wake") {
            val vault = LocalVault(applicationContext)
            if (vault.get("device_token") == null) return
            val wakeIntent = Intent(applicationContext, GatewayService::class.java).apply {
                action = GatewayService.ACTION_WAKE_POLL
            }
            try {
                ContextCompat.startForegroundService(applicationContext, wakeIntent)
            } catch (_: Exception) {
            }
        }
    }
}
