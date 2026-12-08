package com.vibeiq.primary

import android.app.Activity
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.view.Gravity
import android.widget.*
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.remoteconfig.FirebaseRemoteConfig
import okhttp3.*
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import java.io.IOException
import java.util.concurrent.TimeUnit

class MainActivity : Activity() {
    private val auth by lazy { FirebaseAuth.getInstance() }
    private val http = OkHttpClient.Builder().callTimeout(15, TimeUnit.SECONDS).build()
    private val handler = Handler(Looper.getMainLooper())
    private lateinit var root: LinearLayout
    private lateinit var status: TextView
    private var baseUrl = ""
    private val deviceUid by lazy { "primary-" + Settings.Secure.getString(contentResolver, Settings.Secure.ANDROID_ID) }

    override fun onCreate(saved: Bundle?) {
        super.onCreate(saved)
        root = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setBackgroundColor(0xfff4f6fa.toInt()) }
        status = TextView(this).apply { textSize = 17f; setPadding(24,24,24,24) }
        root.addView(status)
        setContentView(root)
        FirebaseRemoteConfig.getInstance().setDefaultsAsync(mapOf("backend_base_url" to ""))
        FirebaseRemoteConfig.getInstance().fetchAndActivate().addOnCompleteListener(this) {
            baseUrl = FirebaseRemoteConfig.getInstance().getString("backend_base_url").trim().trimEnd('/')
            if (baseUrl.startsWith("https://")) showAuth() else status.text = "Missing or invalid backend_base_url"
        }
    }

    private fun showAuth() {
        root.removeAllViews()
        val email = EditText(this).apply { hint = "Email" }
        val password = EditText(this).apply { hint = "Password"; inputType = android.text.InputType.TYPE_CLASS_TEXT or android.text.InputType.TYPE_TEXT_VARIATION_PASSWORD }
        val signIn = Button(this).apply { text = "Sign in"; setOnClickListener {
            auth.signInWithEmailAndPassword(email.text.toString().trim(), password.text.toString()).addOnCompleteListener(this@MainActivity) { task ->
                if (task.isSuccessful) startDevice() else statusText("Sign-in failed: ${task.exception?.localizedMessage}")
            }
        } }
        root.addView(email); root.addView(password); root.addView(signIn); root.addView(status)
        if (auth.currentUser != null) startDevice()
    }

    private fun startDevice() {
        root.removeAllViews()
        status = TextView(this).apply { text = "Registering device…\nUID: $deviceUid"; textSize = 17f; setPadding(24,24,24,24) }
        root.addView(status)
        val register = JSONObject().put("device_uid", deviceUid).put("device_type", "primary")
            .put("model", android.os.Build.MODEL).put("android_version", android.os.Build.VERSION.RELEASE)
            .put("app_version", packageManager.getPackageInfo(packageName,0).versionName)
            .put("version_code", packageManager.getPackageInfo(packageName,0).longVersionCode)
        api("POST", "/api/v1/devices/register", register) { ok, data, error ->
            if (!ok) statusText(error ?: "Registration failed") else {
                statusText("Primary active\nUID: $deviceUid")
                pollLoop.run()
            }
        }
    }

    private val pollLoop = object : Runnable {
        override fun run() {
            heartbeat()
            handler.postDelayed(this, 30_000)
        }
    }

    private fun heartbeat() {
        api("POST", "/api/v1/devices/heartbeat", JSONObject().put("device_uid", deviceUid)) { ok, _, error ->
            runOnUiThread { statusText(if (ok) "Primary online\nUID: $deviceUid" else "Offline: ${error ?: "heartbeat failed"}\nUID: $deviceUid") }
            if (ok) pollCommands()
        }
    }

    private fun pollCommands() {
        auth.currentUser?.getIdToken(false)?.addOnCompleteListener(this) { task ->
            val token = task.result?.token ?: return@addOnCompleteListener
            val request = Request.Builder().url((baseUrl + "/api/v1/device-commands/poll?device_uid=" + java.net.URLEncoder.encode(deviceUid, "UTF-8")).toHttpUrl())
                .header("Authorization", "Bearer $token").get().build()
            http.newCall(request).enqueue(object : Callback {
                override fun onFailure(call: Call, e: IOException) = Unit
                override fun onResponse(call: Call, response: Response) {
                    val body = response.body?.string().orEmpty(); response.close()
                    if (!response.isSuccessful) return
                    val data = try { JSONObject(body) } catch (_: Exception) { return }
                    val items = data.optJSONArray("items") ?: return
                    for (i in 0 until items.length()) {
                        val command = items.optJSONObject(i) ?: continue
                        ack(command.optString("id"), "executing", null)
                        execute(command)
                        ack(command.optString("id"), "executed", JSONObject().put("app", "primary"))
                    }
                }
            })
        }
    }

    private fun execute(command: JSONObject) {
        runOnUiThread { statusText("Executing ${command.optString("command_type")}\nUID: $deviceUid") }
    }

    private fun ack(id: String, state: String, result: JSONObject?) {
        val body = JSONObject().put("command_id", id).put("status", state)
        if (result != null) body.put("result", result)
        api("POST", "/api/v1/device-commands/ack", body) { _,_,_ -> }
    }

    private fun api(method: String, path: String, body: JSONObject, callback: (Boolean, JSONObject?, String?) -> Unit) {
        val user = auth.currentUser ?: return callback(false, null, "Please sign in")
        if (baseUrl.isBlank()) return callback(false, null, "Backend URL missing")
        user.getIdToken(false).addOnCompleteListener(this) { task ->
            val token = task.result?.token
            if (!task.isSuccessful || token.isNullOrBlank()) { callback(false, null, "Firebase token unavailable"); return@addOnCompleteListener }
            val requestBuilder = Request.Builder().url((baseUrl + path).toHttpUrl()).header("Authorization", "Bearer $token")
            val media = "application/json; charset=utf-8".toMediaType()
            val request = if (method == "POST") requestBuilder.post(body.toString().toRequestBody(media)).build() else requestBuilder.get().build()
            http.newCall(request).enqueue(object : Callback {
                override fun onFailure(call: Call, e: IOException) { runOnUiThread { callback(false, null, e.localizedMessage) } }
                override fun onResponse(call: Call, response: Response) {
                    val text = response.body?.string().orEmpty(); response.close()
                    val data = try { JSONObject(text) } catch (_: Exception) { JSONObject() }
                    runOnUiThread { callback(response.isSuccessful, data, data.optString("error").ifBlank { "HTTP ${response.code}" }) }
                }
            })
        }
    }

    private fun statusText(text: String) { runOnUiThread { status.text = text } }

    override fun onDestroy() { handler.removeCallbacks(pollLoop); super.onDestroy() }
}
