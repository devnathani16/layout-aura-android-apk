package com.layoutaura.smsgateway

import android.Manifest
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.graphics.Color
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.view.View
import android.widget.Button
import android.widget.CheckBox
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import com.google.firebase.messaging.FirebaseMessaging
import org.json.JSONArray
import java.util.concurrent.Executors

class MainActivity : AppCompatActivity() {

    private lateinit var vault: LocalVault
    private val executor = Executors.newSingleThreadExecutor()

    private lateinit var loginSection: LinearLayout
    private lateinit var gatewaySection: LinearLayout
    private lateinit var loggedInLabel: TextView
    private lateinit var statusText: TextView
    private lateinit var appsListContainer: LinearLayout

    private val appCheckBoxes = mutableMapOf<String, CheckBox>()

    private val statusReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            val status = intent?.getStringExtra(GatewayService.EXTRA_STATUS) ?: return
            val count = intent.getIntExtra(GatewayService.EXTRA_SENT_COUNT, 0)
            statusText.text = "Status: $status\nSMS Sent (session): $count\nVersion: v${BuildConfig.VERSION_NAME}"
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        vault = LocalVault(this)

        loginSection = findViewById(R.id.loginSection)
        gatewaySection = findViewById(R.id.gatewaySection)
        loggedInLabel = findViewById(R.id.loggedInLabel)
        statusText = findViewById(R.id.statusText)
        appsListContainer = findViewById(R.id.appsListContainer)

        val emailInput = findViewById<EditText>(R.id.emailInput)
        val passwordInput = findViewById<EditText>(R.id.passwordInput)
        val deviceNameInput = findViewById<EditText>(R.id.deviceNameInput)
        deviceNameInput.setText(Build.MODEL ?: "Android Phone")

        findViewById<Button>(R.id.browserLoginBtn).setOnClickListener {
            val devName = deviceNameInput.text.toString().trim().ifEmpty { Build.MODEL ?: "Android Phone" }
            val url = "https://layoutaura.com/android-login?device_name=" + Uri.encode(devName)
            startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
        }

        handleDeepLink(intent)
        initFcmToken()
        checkForAppUpdate()

        findViewById<Button>(R.id.loginBtn).setOnClickListener {
            val email = emailInput.text.toString().trim()
            val pass = passwordInput.text.toString()
            val devName = deviceNameInput.text.toString().trim().ifEmpty { "Android Phone" }

            executor.execute {
                try {
                    val res = ApiClient.deviceLogin(email, pass, devName)
                    if (res.optBoolean("ok", false)) {
                        vault.put("device_token", res.getString("device_token"))
                        vault.put("device_secret", res.getString("device_secret"))
                        vault.put("user_email", email)
                        val apps = res.optJSONArray("apps") ?: JSONArray()
                        runOnUiThread {
                            renderState()
                            renderApps(apps)
                        }
                    } else {
                        val err = res.optString("error", "Login failed")
                        runOnUiThread { Toast.makeText(this, err, Toast.LENGTH_LONG).show() }
                    }
                } catch (e: Exception) {
                    runOnUiThread { Toast.makeText(this, "Error: ${e.message}", Toast.LENGTH_LONG).show() }
                }
            }
        }

        findViewById<Button>(R.id.refreshAppsBtn).setOnClickListener {
            loadAppsFromServer()
        }

        findViewById<Button>(R.id.saveStartBtn).setOnClickListener {
            if (!hasSmsPermission()) {
                requestNeededPermissions()
                return@setOnClickListener
            }
            val token = vault.get("device_token") ?: return@setOnClickListener
            val selected = appCheckBoxes.filter { it.value.isChecked }.keys.toList()
            if (selected.isEmpty()) {
                Toast.makeText(this, "Select at least one App (or create one at layoutaura.com/apps)", Toast.LENGTH_LONG).show()
                return@setOnClickListener
            }

            executor.execute {
                try {
                    val res = ApiClient.setDeviceApps(token, selected)
                    if (res.optBoolean("ok", false)) {
                        runOnUiThread { startGateway() }
                    } else {
                        val err = res.optString("error", "Failed to link apps")
                        runOnUiThread { Toast.makeText(this, err, Toast.LENGTH_LONG).show() }
                    }
                } catch (e: Exception) {
                    runOnUiThread { Toast.makeText(this, "Error: ${e.message}", Toast.LENGTH_LONG).show() }
                }
            }
        }

        findViewById<Button>(R.id.stopBtn).setOnClickListener {
            stopService(Intent(this, GatewayService::class.java))
        }

        findViewById<Button>(R.id.logoutBtn).setOnClickListener {
            stopService(Intent(this, GatewayService::class.java))
            vault.clearAuth()
            renderState()
        }

        requestNeededPermissions()
        renderState()
        if (vault.get("device_token") != null) {
            loadAppsFromServer()
        }
    }

    private fun loadAppsFromServer() {
        val token = vault.get("device_token") ?: return
        executor.execute {
            try {
                val res = ApiClient.fetchDeviceApps(token)
                if (res.optBoolean("ok", false)) {
                    val apps = res.optJSONArray("apps") ?: JSONArray()
                    runOnUiThread { renderApps(apps) }
                }
            } catch (_: Exception) {
            }
        }
    }

    private fun renderApps(apps: JSONArray) {
        appsListContainer.removeAllViews()
        appCheckBoxes.clear()

        if (apps.length() == 0) {
            val tv = TextView(this).apply {
                text = "No Apps found. Create an App at layoutaura.com/apps first, then tap Refresh Apps."
                setTextColor(Color.parseColor("#71717A"))
                textSize = 12f
                setPadding(8, 12, 8, 12)
            }
            appsListContainer.addView(tv)
            return
        }

        for (i in 0 until apps.length()) {
            val item = apps.getJSONObject(i)
            val uuid = item.getString("app_uuid")
            val name = item.getString("name")
            val connected = item.optInt("connected", 0) == 1

            val cb = CheckBox(this).apply {
                text = "$name ($uuid)"
                isChecked = connected
                setTextColor(Color.parseColor("#09090B"))
                textSize = 13f
                setBackgroundResource(R.drawable.glass_input)
                setPadding(16, 22, 16, 22)
            }
            val lp = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply {
                bottomMargin = 14
            }
            appsListContainer.addView(cb, lp)
            appCheckBoxes[uuid] = cb
        }
    }

    override fun onStart() {
        super.onStart()
        val filter = IntentFilter(GatewayService.ACTION_STATUS)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            registerReceiver(statusReceiver, filter, RECEIVER_NOT_EXPORTED)
        } else {
            registerReceiver(statusReceiver, filter)
        }
    }

    override fun onStop() {
        super.onStop()
        unregisterReceiver(statusReceiver)
    }

    private fun renderState() {
        val loggedIn = vault.get("device_token") != null
        loginSection.visibility = if (loggedIn) View.GONE else View.VISIBLE
        gatewaySection.visibility = if (loggedIn) View.VISIBLE else View.GONE

        if (loggedIn) {
            loggedInLabel.text = "Account: ${vault.get("user_email")}"
        }
    }

    private fun hasSmsPermission(): Boolean {
        return ContextCompat.checkSelfPermission(this, Manifest.permission.SEND_SMS) == PackageManager.PERMISSION_GRANTED
    }

    private fun requestNeededPermissions() {
        val perms = mutableListOf(Manifest.permission.SEND_SMS, Manifest.permission.READ_PHONE_STATE)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            perms.add(Manifest.permission.READ_PHONE_NUMBERS)
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            perms.add(Manifest.permission.POST_NOTIFICATIONS)
        }
        ActivityCompat.requestPermissions(this, perms.toTypedArray(), 200)
    }

    override fun onNewIntent(intent: Intent?) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleDeepLink(intent)
        initFcmToken()
        checkForAppUpdate()
    }

    private fun handleDeepLink(intent: Intent?) {
        val data = intent?.data ?: return
        if (data.scheme != "layoutaura" || data.host != "auth") return
        val code = data.getQueryParameter("code")?.trim() ?: return
        if (code.isEmpty()) return

        val devName = findViewById<EditText>(R.id.deviceNameInput).text.toString().trim().ifEmpty { Build.MODEL ?: "Android Phone" }
        executor.execute {
            try {
                val res = ApiClient.exchangeDeviceCode(code, devName)
                if (res.optBoolean("ok", false)) {
                    val userObj = res.optJSONObject("user")
                    val email = userObj?.optString("email", "") ?: ""
                    vault.put("device_token", res.getString("device_token"))
                    vault.put("device_secret", res.getString("device_secret"))
                    if (email.isNotEmpty()) vault.put("user_email", email)
                    val apps = res.optJSONArray("apps") ?: JSONArray()
                    runOnUiThread {
                        Toast.makeText(this, "Connected as $email", Toast.LENGTH_SHORT).show()
                        renderState()
                        renderApps(apps)
                    }
                } else {
                    val err = res.optString("error", "Browser login failed")
                    runOnUiThread { Toast.makeText(this, err, Toast.LENGTH_LONG).show() }
                }
            } catch (e: Exception) {
                runOnUiThread { Toast.makeText(this, "Error: ${e.message}", Toast.LENGTH_LONG).show() }
            }
        }
    }

    private fun startGateway() {
        val intent = Intent(this, GatewayService::class.java)
        ContextCompat.startForegroundService(this, intent)
        statusText.text = "Status: Connecting to layoutaura.com...\nVersion: v${BuildConfig.VERSION_NAME}"
    }

    private fun initFcmToken() {
        try {
            FirebaseMessaging.getInstance().token.addOnSuccessListener { token ->
                if (!token.isNullOrBlank()) {
                    vault.put("fcm_token", token)
                    val deviceToken = vault.get("device_token")
                    if (!deviceToken.isNullOrBlank()) {
                        executor.execute {
                            try {
                                ApiClient.updateFcmToken(deviceToken, token)
                            } catch (_: Exception) {
                            }
                        }
                    }
                }
            }
        } catch (_: Throwable) {
            // Firebase not initialized yet (google-services.json not bundled)
        }
    }

    private fun checkForAppUpdate() {
        executor.execute {
            try {
                val res = ApiClient.fetchLatestApk()
                if (!res.optBoolean("ok", false)) return@execute
                val remoteCode = res.optInt("version_code", 0)
                val remoteName = res.optString("version_name", "")
                val downloadUrl = res.optString("download_url", "https://github.com/devnathani16/layout-aura-android-apk/releases/latest/download/layoutaura-sms.apk")
                val notes = res.optString("release_notes", "A new version of LayoutAura SMS Gateway is available.")
                if (remoteCode > BuildConfig.VERSION_CODE && !isFinishing) {
                    runOnUiThread {
                        if (isFinishing) return@runOnUiThread
                        AlertDialog.Builder(this)
                            .setTitle("Update Available (v$remoteName)")
                            .setMessage(notes)
                            .setPositiveButton("Download Update") { _, _ ->
                                startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(downloadUrl)))
                            }
                            .setNegativeButton("Later", null)
                            .show()
                    }
                }
            } catch (_: Exception) {
            }
        }
    }
}
