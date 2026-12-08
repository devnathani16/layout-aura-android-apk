package com.layoutaura.smsgateway

import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.TimeUnit

object ApiClient {
    private const val BASE_URL = "https://layoutaura.com/api"
    private val JSON_MEDIA = "application/json; charset=utf-8".toMediaType()

    private val client = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(20, TimeUnit.SECONDS)
        .build()

    fun deviceLogin(email: String, password: String, deviceName: String): JSONObject {
        val body = JSONObject().apply {
            put("email", email)
            put("password", password)
            put("device_name", deviceName)
        }
        return post("/device/login", body)
    }

    fun exchangeDeviceCode(code: String, deviceName: String): JSONObject {
        val body = JSONObject().apply {
            put("code", code)
            put("device_name", deviceName)
        }
        return post("/device/exchange-code", body)
    }

    fun fetchDeviceApps(deviceToken: String): JSONObject {
        val req = Request.Builder()
            .url("$BASE_URL/device/apps")
            .header("X-Device-Token", deviceToken)
            .get()
            .build()
        client.newCall(req).execute().use { res ->
            return JSONObject(res.body?.string() ?: "{}")
        }
    }

    fun setDeviceApps(deviceToken: String, appUuids: List<String>): JSONObject {
        val arr = JSONArray()
        appUuids.forEach { arr.put(it) }
        val body = JSONObject().apply {
            put("device_token", deviceToken)
            put("app_uuids", arr)
        }
        return post("/device/set-apps", body)
    }

    fun connectDevice(deviceToken: String, sims: JSONArray, fcmToken: String? = null): JSONObject {
        val body = JSONObject().apply {
            put("device_token", deviceToken)
            put("sims", sims)
            if (!fcmToken.isNullOrBlank()) {
                put("fcm_token", fcmToken)
            }
        }
        return post("/device/connect", body)
    }

    fun updateFcmToken(deviceToken: String, fcmToken: String): JSONObject {
        val body = JSONObject().apply {
            put("device_token", deviceToken)
            put("fcm_token", fcmToken)
        }
        return post("/device/fcm-token", body)
    }

    fun fetchLatestApk(): JSONObject {
        val req = Request.Builder()
            .url("$BASE_URL/app/latest-apk")
            .get()
            .build()
        client.newCall(req).execute().use { res ->
            return JSONObject(res.body?.string() ?: "{}")
        }
    }

    fun heartbeat(deviceToken: String): JSONObject {
        val body = JSONObject().apply {
            put("device_token", deviceToken)
        }
        return post("/device/heartbeat", body)
    }

    fun disconnectDevice(deviceToken: String): JSONObject {
        val body = JSONObject().apply {
            put("device_token", deviceToken)
        }
        return post("/device/disconnect", body)
    }

    fun fetchPendingTask(deviceToken: String): JSONObject {
        val req = Request.Builder()
            .url("$BASE_URL/device/pending")
            .header("X-Device-Token", deviceToken)
            .get()
            .build()
        client.newCall(req).execute().use { res ->
            return JSONObject(res.body?.string() ?: "{}")
        }
    }

    fun verifyTaskInDatabase(deviceToken: String, taskUuid: String): JSONObject {
        val req = Request.Builder()
            .url("$BASE_URL/device/verify-task?task_uuid=$taskUuid")
            .header("X-Device-Token", deviceToken)
            .get()
            .build()
        client.newCall(req).execute().use { res ->
            return JSONObject(res.body?.string() ?: "{}")
        }
    }

    fun reportTaskStatus(deviceToken: String, taskUuid: String, status: String, errorMsg: String? = null): JSONObject {
        val body = JSONObject().apply {
            put("device_token", deviceToken)
            put("task_uuid", taskUuid)
            put("status", status)
            if (errorMsg != null) put("error_message", errorMsg)
        }
        return post("/device/report", body)
    }

    private fun post(path: String, json: JSONObject): JSONObject {
        val req = Request.Builder()
            .url(BASE_URL + path)
            .post(json.toString().toRequestBody(JSON_MEDIA))
            .build()
        client.newCall(req).execute().use { res ->
            val raw = res.body?.string() ?: "{}"
            return try {
                JSONObject(raw)
            } catch (_: Exception) {
                JSONObject().apply {
                    put("ok", false)
                    put("error", "HTTP ${res.code}: ${raw.take(120)}")
                }
            }
        }
    }
}
