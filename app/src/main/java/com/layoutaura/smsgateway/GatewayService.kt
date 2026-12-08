package com.layoutaura.smsgateway

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Intent
import android.os.IBinder
import android.os.PowerManager
import androidx.core.app.NotificationCompat
import okhttp3.Call
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.io.BufferedReader
import java.io.InputStreamReader
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

class GatewayService : Service() {

    companion object {
        const val CHANNEL_ID = "layoutaura_sms_gateway"
        const val ACTION_STATUS = "com.layoutaura.smsgateway.STATUS"
        const val ACTION_WAKE_POLL = "com.layoutaura.smsgateway.WAKE_POLL"
        const val EXTRA_STATUS = "status"
        const val EXTRA_SENT_COUNT = "sent_count"
    }

    private val executor = Executors.newSingleThreadExecutor()
    private val heartbeatExecutor = Executors.newSingleThreadExecutor()
    private val running = AtomicBoolean(false)
    private var sentCount = 0
    private var wakeLock: PowerManager.WakeLock? = null
    @Volatile
    private var activeCall: Call? = null
    @Volatile
    private var lastError: String? = null

    private val sseClient = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(90, TimeUnit.SECONDS)
        .build()

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        createNotificationChannel()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (running.getAndSet(true)) {
            if (intent?.action == ACTION_WAKE_POLL) {
                val tok = LocalVault(this).get("device_token")
                if (tok != null) {
                    executor.execute { drainPendingTasks(tok) }
                }
            }
            return START_STICKY
        }
        lastError = null
        startForeground(101, buildNotification("Connecting to layoutaura.com..."))

        val pm = getSystemService(PowerManager::class.java)
        wakeLock = pm?.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "LayoutAura::GatewayWakeLock")?.apply {
            acquire(12 * 60 * 60 * 1000L)
        }

        executor.execute {
            val vault = LocalVault(this)
            val deviceToken = vault.get("device_token")
            if (deviceToken == null) {
                broadcastStatus("Error: Not logged in", sentCount)
                running.set(false)
                stopSelf()
                return@execute
            }

            val ntfyTopic: String
            try {
                val sims = SmsSender.getActiveSims(applicationContext)
                val fcmToken = vault.get("fcm_token")
                val res = ApiClient.connectDevice(deviceToken, sims, fcmToken)
                if (!res.optBoolean("ok", false)) {
                    throw IllegalStateException(res.optString("error", "Connection failed"))
                }
                ntfyTopic = res.optString("ntfy_topic", "")
                if (ntfyTopic.isEmpty()) {
                    throw IllegalStateException("Server did not return ntfy_topic")
                }
                updateNotification("Connected • Instant Push Ready")
                broadcastStatus("Connected (ntfy Push)", sentCount)
            } catch (e: Exception) {
                lastError = "Error: ${e.message ?: e.javaClass.simpleName}"
                broadcastStatus(lastError!!, sentCount)
                running.set(false)
                stopSelf()
                return@execute
            }

            // Drain any already-pending tasks on startup, then start independent 45s heartbeat + ntfy SSE stream
            drainPendingTasks(deviceToken)

            heartbeatExecutor.execute {
                while (running.get()) {
                    try {
                        Thread.sleep(45_000)
                        if (running.get()) {
                            ApiClient.heartbeat(deviceToken)
                        }
                    } catch (_: InterruptedException) {
                        break
                    } catch (_: Exception) {
                        // Retry on next 45s tick
                    }
                }
            }

            while (running.get()) {
                try {
                    val req = Request.Builder()
                        .url("https://ntfy.sh/$ntfyTopic/sse")
                        .header("Accept", "text/event-stream")
                        .get()
                        .build()

                    val call = sseClient.newCall(req)
                    activeCall = call
                    call.execute().use { res ->
                        if (!res.isSuccessful) {
                            throw IllegalStateException("ntfy HTTP ${res.code}")
                        }
                        val body = res.body ?: return@use
                        val reader = BufferedReader(InputStreamReader(body.byteStream()))
                        var line: String? = null
                        while (running.get() && reader.readLine().also { line = it } != null) {
                            val current = line ?: continue
                            if (!current.startsWith("data:")) continue
                            val jsonStr = current.removePrefix("data:").trim()
                            if (jsonStr.isEmpty()) continue

                            val evt = runCatching { JSONObject(jsonStr) }.getOrNull() ?: continue
                            when (evt.optString("event", "message")) {
                                "message" -> drainPendingTasks(deviceToken)
                                "keepalive" -> runCatching { ApiClient.heartbeat(deviceToken) }
                            }
                        }
                    }
                } catch (_: Exception) {
                    // Network switched or ntfy stream timed out; reconnect shortly
                }

                if (running.get()) {
                    try {
                        Thread.sleep(3000)
                        drainPendingTasks(deviceToken)
                    } catch (_: InterruptedException) {
                        break
                    }
                }
            }
        }

        return START_STICKY
    }

    private fun drainPendingTasks(deviceToken: String) {
        while (running.get()) {
            try {
                val pendingRes = ApiClient.fetchPendingTask(deviceToken)
                if (!pendingRes.optBoolean("ok", false) || pendingRes.isNull("task")) {
                    break
                }
                val task = pendingRes.getJSONObject("task")
                val taskUuid = task.getString("task_uuid")
                val to = task.getString("recipient")
                val msg = task.getString("message")
                val simSlot = if (task.isNull("sim_slot")) null else task.optInt("sim_slot")

                val dbCheck = ApiClient.verifyTaskInDatabase(deviceToken, taskUuid)
                if (dbCheck.optBoolean("valid", false)) {
                    try {
                        SmsSender.send(applicationContext, to, msg, simSlot)
                        ApiClient.reportTaskStatus(deviceToken, taskUuid, "sent")
                        sentCount++
                        updateNotification("Connected • Sent $sentCount SMS")
                        broadcastStatus("Connected (ntfy Push)", sentCount)
                    } catch (smsErr: Exception) {
                        ApiClient.reportTaskStatus(deviceToken, taskUuid, "failed", smsErr.message)
                    }
                }
            } catch (_: Exception) {
                break
            }
        }
    }

    override fun onDestroy() {
        running.set(false)
        runCatching { activeCall?.cancel() }
        runCatching { if (wakeLock?.isHeld == true) wakeLock?.release() }
        super.onDestroy()
        Executors.newSingleThreadExecutor().execute {
            runCatching {
                val token = LocalVault(this).get("device_token")
                if (token != null) ApiClient.disconnectDevice(token)
            }
        }
        broadcastStatus(lastError ?: "Disconnected", sentCount)
    }

    private fun broadcastStatus(status: String, count: Int) {
        val intent = Intent(ACTION_STATUS).apply {
            setPackage(packageName)
            putExtra(EXTRA_STATUS, status)
            putExtra(EXTRA_SENT_COUNT, count)
        }
        sendBroadcast(intent)
    }

    private fun createNotificationChannel() {
        val channel = NotificationChannel(
            CHANNEL_ID,
            "LayoutAura Notification Engine",
            NotificationManager.IMPORTANCE_LOW
        )
        getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
    }

    private fun buildNotification(text: String): Notification {
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setContentTitle("LayoutAura Notification Engine")
            .setContentText(text)
            .setSmallIcon(android.R.drawable.ic_dialog_email)
            .setOngoing(true)
            .build()
    }

    private fun updateNotification(text: String) {
        getSystemService(NotificationManager::class.java).notify(101, buildNotification(text))
    }
}
