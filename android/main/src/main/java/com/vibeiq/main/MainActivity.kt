package com.vibeiq.main

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.remoteconfig.FirebaseRemoteConfig
import kotlinx.coroutines.launch
import kotlinx.coroutines.tasks.await
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import java.net.URI
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

class MainActivity : ComponentActivity() {
    private val auth by lazy { FirebaseAuth.getInstance() }
    private val remoteConfig by lazy { FirebaseRemoteConfig.getInstance() }
    private val http by lazy {
        OkHttpClient.Builder()
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(30, TimeUnit.SECONDS)
            .build()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        remoteConfig.setDefaultsAsync(mapOf("backend_base_url" to ""))

        setContent {
            MaterialTheme {
                MainScreen()
            }
        }
    }

    @Composable
    private fun MainScreen() {
        val scope = rememberCoroutineScope()

        var backendUrl by remember { mutableStateOf("") }
        var email by remember { mutableStateOf("") }
        var password by remember { mutableStateOf("") }

        var providerName by remember { mutableStateOf("") }
        var providerSlug by remember { mutableStateOf("") }
        var providerEndpoint by remember { mutableStateOf("") }
        var apiKey by remember { mutableStateOf("") }
        var providerId by remember { mutableStateOf("") }

        var modelIdentifier by remember { mutableStateOf("") }
        var modelName by remember { mutableStateOf("") }
        var modelCategory by remember { mutableStateOf("chat") }

        var status by remember { mutableStateOf("Loading backend address from Firebase…") }

        LaunchedEffect(Unit) {
            try {
                remoteConfig.fetchAndActivate().await()
                backendUrl = remoteConfig.getString("backend_base_url").trimEnd('/')
                status = if (validBackendUrl(backendUrl)) {
                    "Backend address loaded."
                } else {
                    "Set backend_base_url in Firebase Remote Config."
                }
            } catch (e: Exception) {
                status = "Could not load Firebase configuration: ${e.message}"
            }
        }

        fun runTask(action: suspend () -> String) {
            scope.launch {
                status = "Working…"
                try {
                    status = action()
                } catch (e: Exception) {
                    status = "Error: ${e.message ?: "Request failed"}"
                }
            }
        }

        Surface(modifier = Modifier.fillMaxSize()) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState())
                    .padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text("VibeIQ Main", style = MaterialTheme.typography.headlineMedium)
                Text("Backend: ${if (validBackendUrl(backendUrl)) backendUrl else "not configured"}")
                Text("Status: $status")

                OutlinedTextField(
                    value = email,
                    onValueChange = { email = it },
                    label = { Text("Admin email") },
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = password,
                    onValueChange = { password = it },
                    label = { Text("Password") },
                    modifier = Modifier.fillMaxWidth()
                )
                Button(
                    onClick = {
                        runTask {
                            require(validBackendUrl(backendUrl)) {
                                "Backend URL is missing or must use HTTPS."
                            }
                            auth.signInWithEmailAndPassword(email.trim(), password).await()
                            "Signed in. Backend must authorize this account as an admin."
                        }
                    },
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text("Sign in")
                }

                Text("Add AI provider")
                OutlinedTextField(
                    value = providerName,
                    onValueChange = { providerName = it },
                    label = { Text("Provider name") },
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = providerSlug,
                    onValueChange = { providerSlug = it },
                    label = { Text("Provider ID, e.g. my-provider") },
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = providerEndpoint,
                    onValueChange = { providerEndpoint = it },
                    label = { Text("Provider HTTPS API endpoint") },
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = apiKey,
                    onValueChange = { apiKey = it },
                    label = { Text("Provider API key") },
                    modifier = Modifier.fillMaxWidth()
                )
                Button(
                    onClick = {
                        runTask {
                            val created = post(
                                "/v1/admin/providers",
                                JSONObject()
                                    .put("name", providerName.trim())
                                    .put("slug", providerSlug.trim())
                                    .put("endpoint", providerEndpoint.trim())
                                    .put("adapter", "OPENAI_COMPATIBLE")
                            )
                            providerId = JSONObject(created).getString("id")

                            post(
                                "/v1/admin/providers/$providerId/credentials",
                                JSONObject()
                                    .put("apiKey", apiKey)
                                    .put("keyLabel", "primary")
                            )

                            apiKey = ""
                            "Provider saved. Its API key was sent to the backend and cleared from the form. Provider ID: $providerId"
                        }
                    },
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text("Save provider and key securely")
                }

                Text("Add a model to the provider")
                OutlinedTextField(
                    value = providerId,
                    onValueChange = { providerId = it },
                    label = { Text("Provider ID") },
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = modelIdentifier,
                    onValueChange = { modelIdentifier = it },
                    label = { Text("Model API identifier") },
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = modelName,
                    onValueChange = { modelName = it },
                    label = { Text("Display name") },
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = modelCategory,
                    onValueChange = { modelCategory = it },
                    label = { Text("Category") },
                    modifier = Modifier.fillMaxWidth()
                )
                Button(
                    onClick = {
                        runTask {
                            require(providerId.isNotBlank()) { "Enter the provider ID first." }
                            post(
                                "/v1/admin/providers/$providerId/models",
                                JSONObject()
                                    .put("identifier", modelIdentifier.trim())
                                    .put("name", modelName.trim())
                                    .put("category", modelCategory.trim())
                            )
                            "Model added. The backend can now assign it to authorized app features."
                        }
                    },
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text("Add model")
                }
            }
        }
    }

    private fun validBackendUrl(value: String): Boolean {
        return try {
            val uri = URI(value)
            uri.scheme == "https" && !uri.host.isNullOrBlank()
        } catch (_: Exception) {
            false
        }
    }

    private suspend fun post(path: String, data: JSONObject): String {
        return request(path, "POST", data)
    }

    private suspend fun request(
        path: String,
        method: String,
        data: JSONObject? = null
    ): String = withContext(Dispatchers.IO) {
        check(validBackendUrl(remoteConfig.getString("backend_base_url").trimEnd('/'))) {
            "Backend URL is missing or must use HTTPS."
        }

        val user = auth.currentUser ?: error("Sign in first.")
        val token = user.getIdToken(false).await().token ?: error("Could not get sign-in token.")
        val url = remoteConfig.getString("backend_base_url").trimEnd('/') + path

        val builder = Request.Builder()
            .url(url)
            .header("Authorization", "Bearer $token")

        if (method == "POST") {
            builder.post(
                (data ?: JSONObject()).toString()
                    .toRequestBody("application/json; charset=utf-8".toMediaType())
            )
        } else {
            builder.get()
        }

        http.newCall(builder.build()).execute().use { response ->
            val body = response.body?.string().orEmpty()
            if (!response.isSuccessful) {
                error("Backend returned HTTP ${response.code}: $body")
            }
            body
        }
    }
}
