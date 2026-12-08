package com.vibeiq.main

import android.app.Activity
import android.app.AlertDialog
import android.os.Bundle
import android.view.Gravity
import android.view.ViewGroup
import android.view.inputmethod.EditorInfo
import android.widget.Button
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
import org.json.JSONObject
import java.io.IOException
import java.util.concurrent.TimeUnit

/** MAIN owner console. Authorization is enforced by the backend on every API request. */
class MainActivity : Activity() {
    private val auth by lazy { FirebaseAuth.getInstance() }
    private val http = OkHttpClient.Builder().callTimeout(20, TimeUnit.SECONDS).build()
    private val inFlight = mutableSetOf<Call>()
    private lateinit var root: LinearLayout
    private var baseUrl = ""
    private var activePage = Page.DASHBOARD
    private var loading = false

    private enum class Page { DASHBOARD, USERS, DEVICES }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.statusBarColor = 0xff101827.toInt()
        window.navigationBarColor = 0xff101827.toInt()
        root = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setBackgroundColor(0xfff4f6fa.toInt()) }
        setContentView(root)
        FirebaseRemoteConfig.getInstance().setDefaultsAsync(mapOf("backend_base_url" to ""))
        loadBackendConfig()
    }

    private fun loadBackendConfig() {
        FirebaseRemoteConfig.getInstance().fetchAndActivate().addOnCompleteListener(this) {
            baseUrl = FirebaseRemoteConfig.getInstance().getString("backend_base_url").trim().trimEnd('/')
            if (auth.currentUser != null) verifyOwner() else showSignIn()
        }
    }

    private fun verifyOwner() {
        if (baseUrl.isBlank() || !baseUrl.startsWith("https://", true)) {
            showSignIn("Backend URL is not configured. Publish backend_base_url in Firebase Remote Config.")
            return
        }
        setScreen("Verifying owner access…")
        api("GET", "/api/v1/main/me", onSuccess = { activePage = Page.DASHBOARD; showConsole() }, onError = ::showSignIn)
    }

    private fun showSignIn(message: String? = null) {
        root.removeAllViews()
        val content = column(24).apply {
            gravity = Gravity.CENTER_VERTICAL
            addView(text("VibeIQ MAIN", 30f, 0xff101827.toInt(), true))
            addView(text("Owner administration", 16f, 0xff657184.toInt()))
            if (!message.isNullOrBlank()) addView(cardText(message))
            val email = EditText(this@MainActivity).apply {
                hint = "Email"
                inputType = android.text.InputType.TYPE_CLASS_TEXT or android.text.InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS
                singleLine = true
            }
            val password = EditText(this@MainActivity).apply {
                hint = "Password"
                inputType = android.text.InputType.TYPE_CLASS_TEXT or android.text.InputType.TYPE_TEXT_VARIATION_PASSWORD
                singleLine = true
                imeOptions = EditorInfo.IME_ACTION_DONE
            }
            addView(email, matchWrap()); addView(password, matchWrap())
            addView(button("Sign in") {
                val e = email.text.toString().trim(); val p = password.text.toString()
                if (e.isBlank() || p.isBlank()) toast("Enter your email and password")
                else auth.signInWithEmailAndPassword(e, p).addOnCompleteListener(this@MainActivity) { task ->
                    if (task.isSuccessful) verifyOwner() else showSignIn(task.exception?.localizedMessage ?: "Sign-in failed")
                }
            })
            addView(button("Create account") {
                val e = email.text.toString().trim(); val p = password.text.toString()
                if (e.isBlank() || p.length < 6) toast("Enter an email and a password of at least 6 characters")
                else auth.createUserWithEmailAndPassword(e, p).addOnCompleteListener(this@MainActivity) { task ->
                    if (task.isSuccessful) verifyOwner() else showSignIn(task.exception?.localizedMessage ?: "Account creation failed")
                }
            })
            addView(button("Continue with Google") { beginGoogleSignIn() })
            addView(text("A Firebase account is not automatically an administrator. The backend verifies the owner UID allowlist.", 13f, 0xff657184.toInt()))
        }
        root.addView(ScrollView(this).apply { addView(content) }, LinearLayout.LayoutParams(-1, 0, 1f))
    }

    private fun beginGoogleSignIn() {
        val id = resources.getIdentifier("default_web_client_id", "string", packageName)
        val clientId = if (id != 0) getString(id) else ""
        if (clientId.isBlank()) {
            showSignIn("Google sign-in client ID is missing. Verify google-services.json and the Firebase OAuth configuration.")
            return
        }
        val options = GoogleSignInOptions.Builder(GoogleSignInOptions.DEFAULT_SIGN_IN)
            .requestIdToken(clientId).requestEmail().build()
        startActivityForResult(GoogleSignIn.getClient(this, options).signInIntent, GOOGLE_SIGN_IN_REQUEST)
    }

    @Deprecated("Google Sign-In legacy activity result API")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: android.content.Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode != GOOGLE_SIGN_IN_REQUEST || resultCode != RESULT_OK) return
        try {
            val account = GoogleSignIn.getSignedInAccountFromIntent(data).result
            val credential = GoogleAuthProvider.getCredential(account.idToken, null)
            auth.signInWithCredential(credential).addOnCompleteListener(this) { task ->
                if (task.isSuccessful) verifyOwner() else showSignIn(task.exception?.localizedMessage ?: "Google sign-in failed")
            }
        } catch (e: Exception) { showSignIn(e.localizedMessage ?: "Google sign-in failed") }
    }

    private fun showConsole() {
        root.removeAllViews()
        val header = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL; setPadding(20, 20, 20, 12); setBackgroundColor(0xff101827.toInt())
            addView(text("VibeIQ MAIN", 23f, 0xffffffff.toInt(), true))
            addView(text(auth.currentUser?.email ?: "Owner console", 13f, 0xffc7d0de.toInt()))
            val nav = LinearLayout(this@MainActivity).apply {
                orientation = LinearLayout.HORIZONTAL
                addView(button("Dashboard") { open(Page.DASHBOARD) }, LinearLayout.LayoutParams(0, -2, 1f))
                addView(button("Users") { open(Page.USERS) }, LinearLayout.LayoutParams(0, -2, 1f))
                addView(button("Devices") { open(Page.DEVICES) }, LinearLayout.LayoutParams(0, -2, 1f))
            }
            addView(nav)
            addView(button("Sign out") {
                auth.signOut()
                GoogleSignIn.getClient(this@MainActivity, GoogleSignInOptions.Builder(GoogleSignInOptions.DEFAULT_SIGN_IN).build()).signOut()
                showSignIn()
            })
        }
        root.addView(header)
        val body = ScrollView(this); val pageContent = column(16); body.addView(pageContent)
        root.addView(body, LinearLayout.LayoutParams(-1, 0, 1f))
        when (activePage) { Page.DASHBOARD -> loadDashboard(pageContent); Page.USERS -> loadUsers(pageContent); Page.DEVICES -> loadDevices(pageContent) }
    }

    private fun open(page: Page) { activePage = page; showConsole() }

    private fun loadDashboard(content: LinearLayout) {
        content.addView(text("Dashboard", 25f, 0xff101827.toInt(), true))
        content.addView(button("Refresh") { showConsole() })
        api("GET", "/api/v1/main/dashboard", onSuccess = { data ->
            content.removeAllViews(); content.addView(text("Dashboard", 25f, 0xff101827.toInt(), true))
            val counts = data.optJSONObject("counts") ?: JSONObject()
            listOf("users", "devices", "subscriptions", "payment_requests", "payments", "device_commands").forEach { key ->
                content.addView(cardText("${key.replace('_', ' ').replaceFirstChar { it.uppercase() }}\n${counts.optInt(key, 0)} records"))
            }
            content.addView(text(data.optString("note"), 13f, 0xff657184.toInt()))
            content.addView(text("Updated: ${data.optString("generatedAt", "—")}", 12f, 0xff657184.toInt()))
        }, onError = { content.addView(cardText(it)) })
    }

    private fun loadUsers(content: LinearLayout) {
        content.addView(text("Users", 25f, 0xff101827.toInt(), true))
        val search = EditText(this).apply { hint = "Search email, name, or Firebase UID"; singleLine = true }
        content.addView(search, matchWrap())
        content.addView(button("Search users") { fetchUsers(content, search.text.toString()) })
        fetchUsers(content, "")
    }

    private fun fetchUsers(content: LinearLayout, search: String) {
        api("GET", "/api/v1/main/users", mapOf("search" to search, "limit" to "50", "offset" to "0"), onSuccess = { data ->
            val items = data.optJSONArray("items")
            if (content.childCount > 2) content.removeViews(2, content.childCount - 2)
            content.addView(text("${data.optInt("total")} users", 14f, 0xff657184.toInt()))
            if (items == null || items.length() == 0) content.addView(cardText("No users found."))
            else for (i in 0 until items.length()) {
                val user = items.optJSONObject(i) ?: continue; val id = user.optString("id")
                content.addView(cardText("${user.optString("display_name").ifBlank { "Unnamed user" }}\n${user.optString("email")}\nStatus: ${user.optString("status")}\nUID: ${user.optString("firebase_uid")}"))
                content.addView(button("Change user status") { chooseStatus(USER_STATUSES) { status ->
                    api("PATCH", "/api/v1/main/users/$id", body = JSONObject().put("status", status), onSuccess = { toast("User status updated"); fetchUsers(content, search) }, onError = { toast(it) })
                } })
            }
        }, onError = { content.addView(cardText(it)) })
    }

    private fun loadDevices(content: LinearLayout) {
        content.addView(text("Devices", 25f, 0xff101827.toInt(), true))
        val type = EditText(this).apply { hint = "Filter by device type"; singleLine = true }
        content.addView(type, matchWrap())
        content.addView(button("Load devices") { fetchDevices(content, type.text.toString()) })
        fetchDevices(content, "")
    }

    private fun fetchDevices(content: LinearLayout, type: String) {
        api("GET", "/api/v1/main/devices", mapOf("type" to type, "limit" to "50", "offset" to "0"), onSuccess = { data ->
            val items = data.optJSONArray("items")
            if (content.childCount > 2) content.removeViews(2, content.childCount - 2)
            content.addView(text("${data.optInt("total")} devices", 14f, 0xff657184.toInt()))
            if (items == null || items.length() == 0) content.addView(cardText("No devices found."))
            else for (i in 0 until items.length()) {
                val device = items.optJSONObject(i) ?: continue; val id = device.optString("id")
                content.addView(cardText("${device.optString("model").ifBlank { device.optString("device_type") }}\nUID: ${device.optString("device_uid")}\nStatus: ${device.optString("status")} · Pairing: ${device.optString("pairing_status")}\nApp: ${device.optString("app_version")} · Last online: ${device.optString("last_online_at")}"))
                content.addView(button("Change device status") { chooseStatus(DEVICE_STATUSES) { status ->
                    api("PATCH", "/api/v1/main/devices/$id", body = JSONObject().put("status", status), onSuccess = { toast("Device status updated"); fetchDevices(content, type) }, onError = { toast(it) })
                } })
            }
        }, onError = { content.addView(cardText(it)) })
    }

    private fun chooseStatus(options: Array<String>, selected: (String) -> Unit) {
        AlertDialog.Builder(this).setTitle("Select status").setItems(options) { _, which ->
            AlertDialog.Builder(this).setTitle("Confirm status change?")
                .setMessage("Set status to ‘${options[which]}’? This change is audited by the backend.")
                .setNegativeButton("Cancel", null).setPositiveButton("Update") { _, _ -> selected(options[which]) }.show()
        }.setNegativeButton("Cancel", null).show()
    }

    private fun api(method: String, path: String, query: Map<String, String> = emptyMap(), body: JSONObject? = null, onSuccess: (JSONObject) -> Unit, onError: (String) -> Unit) {
        val user = auth.currentUser
        if (user == null) { onError("Please sign in again."); return }
        if (baseUrl.isBlank()) { onError("Backend URL is not configured."); return }
        loading = true
        user.getIdToken(false).addOnCompleteListener(this) { tokenTask ->
            val token = tokenTask.result?.token
            if (!tokenTask.isSuccessful || token.isNullOrBlank()) {
                loading = false; onError(tokenTask.exception?.localizedMessage ?: "Could not get Firebase ID token"); return@addOnCompleteListener
            }
            try {
                val url = (baseUrl + path).toHttpUrl().newBuilder().apply {
                    query.filterValues { it.isNotBlank() }.forEach { (key, value) -> addQueryParameter(key, value) }
                }.build()
                val builder = Request.Builder().url(url).header("Authorization", "Bearer $token")
                when (method) { "GET" -> builder.get(); "PATCH" -> builder.patch((body ?: JSONObject()).toString().toRequestBody(JSON)); else -> error("Unsupported request method") }
                val call = http.newCall(builder.build()); inFlight.add(call)
                call.enqueue(object : Callback {
                    override fun onFailure(call: Call, e: IOException) {
                        inFlight.remove(call); runOnUiThread { loading = false; if (!isFinishing && !isDestroyed) onError(e.localizedMessage ?: "Network request failed") }
                    }
                    override fun onResponse(call: Call, response: Response) {
                        val code = response.code; val text = response.body?.string().orEmpty(); response.close(); inFlight.remove(call)
                        runOnUiThread {
                            loading = false
                            if (isFinishing || isDestroyed) return@runOnUiThread
                            val payload = try { JSONObject(text) } catch (_: Exception) { JSONObject() }
                            if (code in 200..299) onSuccess(payload) else onError("${payload.optString("error").ifBlank { "HTTP $code" }} (HTTP $code)")
                        }
                    }
                })
            } catch (e: Exception) { loading = false; onError(e.localizedMessage ?: "Could not create API request") }
        }
    }

    private fun setScreen(message: String) {
        root.removeAllViews(); root.addView(text(message, 20f, 0xff101827.toInt()).apply { gravity = Gravity.CENTER }, LinearLayout.LayoutParams(-1, -1))
    }
    private fun column(padding: Int) = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(padding, padding, padding, padding) }
    private fun text(value: String, size: Float, color: Int, bold: Boolean = false) = TextView(this).apply {
        text = value; textSize = size; setTextColor(color); if (bold) setTypeface(typeface, android.graphics.Typeface.BOLD); setPadding(0, 4, 0, 4)
    }
    private fun cardText(value: String) = TextView(this).apply { text = value; textSize = 14f; setTextColor(0xff263246.toInt()); setPadding(16, 14, 16, 14); setBackgroundColor(0xffffffff.toInt()) }
    private fun button(label: String, action: () -> Unit) = Button(this).apply { text = label; setOnClickListener { if (!loading) action() } }
    private fun matchWrap() = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { bottomMargin = 8 }
    private fun toast(message: String) = android.widget.Toast.makeText(this, message, android.widget.Toast.LENGTH_LONG).show()

    override fun onDestroy() { inFlight.forEach { it.cancel() }; inFlight.clear(); super.onDestroy() }

    companion object {
        private const val GOOGLE_SIGN_IN_REQUEST = 7412
        private val JSON = "application/json; charset=utf-8".toMediaType()
        private val USER_STATUSES = arrayOf("active", "suspended", "pending", "disabled")
        private val DEVICE_STATUSES = arrayOf("active", "offline", "disabled", "revoked", "pending_approval", "update_required", "subscription_expired", "suspended")
    }
}
