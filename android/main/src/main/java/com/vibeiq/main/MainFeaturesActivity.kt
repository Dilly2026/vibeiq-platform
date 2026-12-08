package com.vibeiq.main

import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.os.Bundle
import android.view.Gravity
import android.view.ViewGroup
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import com.google.android.gms.auth.api.signin.GoogleSignIn
import com.google.android.gms.auth.api.signin.GoogleSignInOptions
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.GoogleAuthProvider
import com.google.firebase.remoteconfig.FirebaseRemoteConfig
import okhttp3.Call
import okhttp3.Callback
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.util.UUID
import java.util.concurrent.TimeUnit

/** Extended owner console. All privileged data/actions remain server-authorized. */
class MainFeaturesActivity : Activity() {
    private val auth by lazy { FirebaseAuth.getInstance() }
    private val http = OkHttpClient.Builder().callTimeout(20, TimeUnit.SECONDS).build()
    private lateinit var root: LinearLayout
    private var baseUrl = ""
    private var busy = false
    private val cache by lazy { getSharedPreferences("main_admin_cache", MODE_PRIVATE) }
    private data class Feature(val title: String, val path: String, val action: String = "")
    private val features = listOf(
        Feature("Dashboard", "/api/v1/main/dashboard"), Feature("Users & Roles", "/api/v1/main/users", "users"),
        Feature("Devices", "/api/v1/main/devices", "devices"), Feature("Subscriptions", "/api/v1/main/subscriptions", "subscriptions"),
        Feature("Payments", "/api/v1/main/payments"), Feature("Payment Requests", "/api/v1/main/payment-requests"),
        Feature("Device Commands", "/api/v1/main/device-commands", "commands"), Feature("Audit Log", "/api/v1/main/audit"),
        Feature("AI Settings", "/api/v1/main/ai", "ai"), Feature("Releases", "/api/v1/main/releases", "releases"),
        Feature("Support", "/api/v1/main/support", "support")
    )
    private var current: Feature = features.first()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.statusBarColor = 0xff101827.toInt(); window.navigationBarColor = 0xff101827.toInt()
        root = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setBackgroundColor(0xfff4f6fa.toInt()) }
        setContentView(root)
        FirebaseRemoteConfig.getInstance().setDefaultsAsync(mapOf("backend_base_url" to ""))
        FirebaseRemoteConfig.getInstance().fetchAndActivate().addOnCompleteListener(this) {
            baseUrl = FirebaseRemoteConfig.getInstance().getString("backend_base_url").trim().trimEnd('/')
            if (auth.currentUser == null) signIn() else verifyOwner()
        }
    }

    private fun signIn(message: String? = null) {
        root.removeAllViews()
        val form = column(24)
        form.addView(label("VibeIQ MAIN", 30f, true)); form.addView(label("Owner administration", 16f))
        message?.let { form.addView(card(it)) }
        val email = field("Email"); val password = field("Password")
        form.addView(email); form.addView(password)
        form.addView(button("Sign in") {
            auth.signInWithEmailAndPassword(email.text.toString().trim(), password.text.toString()).addOnCompleteListener(this) { task ->
                if (task.isSuccessful) verifyOwner() else signIn(task.exception?.localizedMessage ?: "Sign-in failed")
            }
        })
        form.addView(button("Create account") {
            auth.createUserWithEmailAndPassword(email.text.toString().trim(), password.text.toString()).addOnCompleteListener(this) { task ->
                if (task.isSuccessful) verifyOwner() else signIn(task.exception?.localizedMessage ?: "Account creation failed")
            }
        })
        form.addView(button("Continue with Google") { googleSignIn() })
        root.addView(ScrollView(this).apply { addView(form) })
    }

    private fun googleSignIn() {
        val res = resources.getIdentifier("default_web_client_id", "string", packageName)
        if (res == 0) { signIn("Google OAuth client ID is missing in google-services.json."); return }
        val opts = GoogleSignInOptions.Builder(GoogleSignInOptions.DEFAULT_SIGN_IN).requestIdToken(getString(res)).requestEmail().build()
        startActivityForResult(GoogleSignIn.getClient(this, opts).signInIntent, GOOGLE_REQUEST)
    }

    @Deprecated("Google Sign-In activity result")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode != GOOGLE_REQUEST || resultCode != RESULT_OK) return
        try {
            val acct = GoogleSignIn.getSignedInAccountFromIntent(data).result
            auth.signInWithCredential(GoogleAuthProvider.getCredential(acct.idToken, null)).addOnCompleteListener(this) { t ->
                if (t.isSuccessful) verifyOwner() else signIn(t.exception?.localizedMessage ?: "Google sign-in failed")
            }
        } catch (e: Exception) { signIn(e.localizedMessage ?: "Google sign-in failed") }
    }

    private fun verifyOwner() {
        if (!baseUrl.startsWith("https://", true)) { signIn("Publish backend_base_url in Firebase Remote Config."); return }
        request("GET", "/api/v1/main/me", success = { showConsole() }, failure = { signIn(it) })
    }

    private fun showConsole() {
        root.removeAllViews()
        val header = column(12).apply {
            setBackgroundColor(0xff101827.toInt())
            addView(label("VibeIQ MAIN", 22f, true).apply { setTextColor(0xffffffff.toInt()) })
            addView(label(auth.currentUser?.email ?: "Owner", 13f).apply { setTextColor(0xffc7d0de.toInt()) })
            addView(button("Sign out") { auth.signOut(); showSignInForGoogle(); signIn() })
        }
        root.addView(header)
        val navScroll = HorizontalScroller(this)
        val nav = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        features.forEach { feature -> nav.addView(button(feature.title) { open(feature) }) }
        navScroll.addView(nav); root.addView(navScroll)
        val scroll = ScrollView(this); val content = column(16); scroll.addView(content)
        root.addView(scroll, LinearLayout.LayoutParams(-1, 0, 1f))
        render(current, content)
    }

    private fun showSignInForGoogle() {
        try { GoogleSignIn.getClient(this, GoogleSignInOptions.Builder(GoogleSignInOptions.DEFAULT_SIGN_IN).build()).signOut() } catch (_: Exception) { }
    }

    private fun open(feature: Feature) { current = feature; showConsole() }

    private fun render(feature: Feature, content: LinearLayout) {
        content.addView(label(feature.title, 24f, true))
        content.addView(button("Refresh") { open(feature) })
        when (feature.action) {
            "commands" -> content.addView(button("Queue a device command") { createCommand() })
            "ai" -> content.addView(button("Toggle AI / edit model") { editAi() })
            "releases" -> content.addView(button("Create release") { createRelease() })
            "support" -> content.addView(button("Create support ticket") { createTicket() })
        }
        request("GET", feature.path, success = { data ->
            val items = data.optJSONArray("items")
            when {
                feature.action == "ai" -> drawAi(content, data)
                items != null -> drawItems(feature, content, items)
                else -> {
                    content.removeAllViews(); content.addView(label(feature.title, 24f, true))
                    val counts = data.optJSONObject("counts")
                    if (counts != null) counts.keys().forEach { key -> content.addView(card("${key.replace('_', ' ').uppercase()}\n${counts.optInt(key)}")) }
                    else content.addView(card(data.toString(2)))
                }
            }
        }, failure = { error ->
            val cached = cache.getString(feature.path, null)
            if (cached != null) {
                content.addView(card("Offline — showing cached, read-only data.\n$error"))
                try { drawItems(feature, content, JSONObject(cached).optJSONArray("items") ?: JSONArray()) }
                catch (_: Exception) { content.addView(card(cached)) }
            } else content.addView(card(error))
        })
    }

    private fun drawItems(feature: Feature, content: LinearLayout, items: JSONArray) {
        content.removeAllViews(); content.addView(label(feature.title, 24f, true))
        content.addView(label("${items.length()} records in this page", 13f))
        if (items.length() == 0) content.addView(card("No records found."))
        for (i in 0 until items.length()) {
            val item = items.optJSONObject(i) ?: continue
            content.addView(card(prettyItem(item)))
            val id = item.optString("id")
            when (feature.action) {
                "users" -> {
                    val role = item.optString("role", "member")
                    content.addView(button("Change role (current: $role)") { choose(listOf("owner", "admin", "member")) { value ->
                        request("PATCH", "/api/v1/main/roles/$id", JSONObject().put("role", value), success = { toast("Role updated"); open(feature) }, failure = { toast(it) })
                    } })
                    content.addView(button("Disable Firebase account") {
                        confirm("Disable this Firebase account? Sign-in will be blocked.") {
                            request("POST", "/api/v1/main/users/$id/disable", JSONObject(), success = { toast("Firebase account disabled"); open(feature) }, failure = { toast(it) })
                        }
                    })
                }
                "subscriptions" -> content.addView(button("Change subscription status") {
                    choose(listOf("pending", "active", "grace_period", "expired", "suspended", "cancelled")) { value ->
                        request("PATCH", "/api/v1/main/subscriptions/$id", JSONObject().put("status", value), success = { toast("Subscription updated"); open(feature) }, failure = { toast(it) })
                    }
                })
                "support" -> content.addView(button("Update ticket status") {
                    choose(listOf("open", "investigating", "waiting", "resolved", "closed")) { value ->
                        request("PATCH", "/api/v1/main/support/$id", JSONObject().put("status", value), success = { toast("Ticket updated"); open(feature) }, failure = { toast(it) })
                    }
                })
            }
        }
        when (feature.action) {
            "users" -> request("GET", "/api/v1/main/roles", success = { data ->
                val roles = data.optJSONArray("items") ?: return@request
                content.addView(label("Role assignments", 18f, true))
                for (i in 0 until roles.length()) {
                    val row = roles.optJSONObject(i) ?: continue
                    content.addView(card("${row.optString("display_name").ifBlank { row.optString("email") }} — ${row.optString("role", "member")}"))
                }
            }, failure = { })
        }
    }

    private fun prettyItem(item: JSONObject): String {
        val keys = item.keys(); val out = StringBuilder()
        while (keys.hasNext()) {
            val key = keys.next(); val value = item.opt(key)
            if (value is JSONObject || value is JSONArray) continue
            out.append(key.replace('_', ' ').replaceFirstChar { it.uppercase() }).append(": ").append(value).append('\n')
        }
        return out.toString().trim().ifBlank { item.toString() }
    }

    private fun drawAi(content: LinearLayout, data: JSONObject) {
        content.removeAllViews(); content.addView(label("AI Settings", 24f, true))
        val item = data.optJSONObject("item") ?: JSONObject()
        content.addView(card("Enabled: ${item.optBoolean("enabled")}\nModel: ${item.optString("model", "not set")}"))
        content.addView(button("Toggle AI / edit model") { editAi(item) })
    }

    private fun editAi(existing: JSONObject = JSONObject()) {
        val enabled = existing.optBoolean("enabled")
        val model = field("Model name (blank keeps current)")
        AlertDialog.Builder(this).setTitle("AI settings").setView(model)
            .setMessage("AI currently ${if (enabled) "enabled" else "disabled"}. Confirm carefully; this changes the global setting.")
            .setNegativeButton("Cancel", null).setPositiveButton(if (enabled) "Disable" else "Enable") { _, _ ->
                val m = model.text.toString().trim().ifBlank { existing.optString("model").takeIf { it.isNotBlank() } ?: "" }
                request("PATCH", "/api/v1/main/ai", JSONObject().put("enabled", !enabled).put("model", m), success = { toast("AI setting updated"); open(features.first { it.action == "ai" }) }, failure = { toast(it) })
            }.show()
    }

    private fun createCommand() {
        val device = field("Target device UUID (or leave blank for user UUID)")
        val command = field("Command type")
        val payload = field("Payload JSON (optional)")
        val form = column(8).apply { addView(device); addView(command); addView(payload) }
        AlertDialog.Builder(this).setTitle("Queue device command").setView(form).setNegativeButton("Cancel", null)
            .setPositiveButton("Queue") { _, _ ->
                try {
                    val target = device.text.toString().trim()
                    val body = JSONObject().put("command_type", command.text.toString().trim()).put("idempotency_key", UUID.randomUUID().toString()).put("ttl_minutes", 60)
                    if (target.isNotBlank()) body.put("target_device_id", target)
                    val p = payload.text.toString().trim(); body.put("payload", if (p.isBlank()) JSONObject() else JSONObject(p))
                    request("POST", "/api/v1/main/device-commands", body, success = { toast("Command queued. Queueing does not mean delivered or executed."); open(features.first { it.action == "commands" }) }, failure = { toast(it) })
                } catch (_: Exception) { toast("Enter valid command type, UUID, and JSON payload") }
            }.show()
    }

    private fun createRelease() {
        val name = field("Version name"); val code = field("Version code (integer)"); val url = field("Download URL"); val notes = field("Release notes")
        val form = column(6).apply { addView(name); addView(code); addView(url); addView(notes) }
        AlertDialog.Builder(this).setTitle("Create release draft").setView(form).setNegativeButton("Cancel", null).setPositiveButton("Create") { _, _ ->
            val body = JSONObject().put("version_name", name.text.toString()).put("version_code", code.text.toString().toIntOrNull() ?: -1).put("download_url", url.text.toString()).put("notes", notes.text.toString()).put("status", "draft")
            request("POST", "/api/v1/main/releases", body, success = { toast("Release draft created"); open(features.first { it.action == "releases" }) }, failure = { toast(it) })
        }.show()
    }

    private fun createTicket() {
        val subject = field("Subject"); val description = field("Description")
        val form = column(8).apply { addView(subject); addView(description) }
        AlertDialog.Builder(this).setTitle("New support ticket").setView(form).setNegativeButton("Cancel", null).setPositiveButton("Create") { _, _ ->
            request("POST", "/api/v1/main/support", JSONObject().put("subject", subject.text.toString()).put("description", description.text.toString()), success = { toast("Ticket created"); open(features.first { it.action == "support" }) }, failure = { toast(it) })
        }.show()
    }

    private fun request(method: String, path: String, body: JSONObject? = null, success: (JSONObject) -> Unit, failure: (String) -> Unit) {
        val user = auth.currentUser ?: run { failure("Please sign in again."); return }
        if (baseUrl.isBlank()) { failure("Backend URL is not configured."); return }
        user.getIdToken(false).addOnCompleteListener(this) { tokenTask ->
            val token = tokenTask.result?.token
            if (!tokenTask.isSuccessful || token.isNullOrBlank()) { failure("Could not obtain Firebase ID token."); return@addOnCompleteListener }
            try {
                val url = (baseUrl + path).toHttpUrl()
                val builder = Request.Builder().url(url).header("Authorization", "Bearer $token")
                when (method) {
                    "GET" -> builder.get()
                    "POST" -> builder.post((body ?: JSONObject()).toString().toRequestBody(JSON))
                    "PATCH" -> builder.patch((body ?: JSONObject()).toString().toRequestBody(JSON))
                    else -> error("Unsupported request method")
                }
                busy = true
                http.newCall(builder.build()).enqueue(object : Callback {
                    override fun onFailure(call: Call, e: IOException) { runOnUiThread { busy = false; if (!isFinishing) failure(e.localizedMessage ?: "Network request failed") } }
                    override fun onResponse(call: Call, response: Response) {
                        val code = response.code; val raw = response.body?.string().orEmpty(); response.close()
                        runOnUiThread {
                            busy = false; if (isFinishing || isDestroyed) return@runOnUiThread
                            val result = try { JSONObject(raw) } catch (_: Exception) { JSONObject() }
                            if (code in 200..299) {
                                if (method == "GET") cache.edit().putString(path, result.toString()).apply()
                                success(result)
                            } else failure("${result.optString("error").ifBlank { "Request failed" }} (HTTP $code)")
                        }
                    }
                })
            } catch (e: Exception) { failure(e.localizedMessage ?: "Invalid API request") }
        }
    }

    private fun choose(values: List<String>, onSelected: (String) -> Unit) = AlertDialog.Builder(this).setTitle("Choose value").setItems(values.toTypedArray()) { _, i ->
        confirm("Apply ‘${values[i]}’? This operation is audited.") { onSelected(values[i]) }
    }.setNegativeButton("Cancel", null).show()

    private fun confirm(message: String, action: () -> Unit) = AlertDialog.Builder(this).setMessage(message).setNegativeButton("Cancel", null).setPositiveButton("Confirm") { _, _ -> action() }.show()
    private fun column(padding: Int) = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(padding, padding, padding, padding) }
    private fun label(value: String, size: Float, bold: Boolean = false) = TextView(this).apply { text = value; textSize = size; setTextColor(0xff172236.toInt()); if (bold) setTypeface(typeface, android.graphics.Typeface.BOLD); setPadding(0, 5, 0, 5) }
    private fun card(value: String) = TextView(this).apply { text = value; textSize = 14f; setTextColor(0xff263246.toInt()); setPadding(16, 14, 16, 14); setBackgroundColor(0xffffffff.toInt()) }
    private fun field(hintText: String) = EditText(this).apply { hint = hintText; singleLine = true }
    private fun button(title: String, action: () -> Unit) = android.widget.Button(this).apply { text = title; setOnClickListener { if (!busy) action() } }
    private fun toast(value: String) = android.widget.Toast.makeText(this, value, android.widget.Toast.LENGTH_LONG).show()

    override fun onDestroy() { http.dispatcher.cancelAll(); super.onDestroy() }

    private class HorizontalScroller(context: android.content.Context) : android.widget.HorizontalScrollView(context) {
        init { isHorizontalScrollBarEnabled = false }
    }
    companion object { private const val GOOGLE_REQUEST = 6133; private val JSON = "application/json; charset=utf-8".toMediaType() }
}
