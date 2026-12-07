package com.vibeiq.main

import android.app.Activity
import android.os.Bundle
import android.view.Gravity
import android.view.ViewGroup
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import com.google.firebase.remoteconfig.FirebaseRemoteConfig
import okhttp3.Call
import okhttp3.Callback
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import org.json.JSONObject
import java.io.IOException
import java.util.concurrent.TimeUnit

/**
 * Phase 1 connectivity screen. This verifies the configured backend health route;
 * it intentionally does not imply that administration APIs are implemented.
 */
class MainActivity : Activity() {
    private val httpClient = OkHttpClient.Builder()
        .callTimeout(15, TimeUnit.SECONDS)
        .build()

    private var healthCall: Call? = null
    private lateinit var statusText: TextView
    private lateinit var detailsText: TextView
    private lateinit var retryButton: Button

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        statusText = TextView(this).apply {
            text = "VibeIQ MAIN\nChecking configuration…"
            textSize = 22f
            gravity = Gravity.CENTER
        }
        detailsText = TextView(this).apply {
            textSize = 16f
            setPadding(0, 24, 0, 24)
        }
        retryButton = Button(this).apply {
            text = "Check backend again"
            setOnClickListener { checkBackend() }
        }

        val content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setPadding(32, 48, 32, 32)
            addView(statusText, LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ))
            addView(detailsText, LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ))
            addView(retryButton, LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ))
        }
        setContentView(ScrollView(this).apply { addView(content) })

        checkBackend()
    }

    private fun checkBackend() {
        healthCall?.cancel()
        retryButton.isEnabled = false
        statusText.text = "VibeIQ MAIN\nLoading Firebase configuration…"
        detailsText.text = ""

        val remoteConfig = FirebaseRemoteConfig.getInstance()
        remoteConfig.setDefaultsAsync(mapOf("backend_base_url" to ""))
        remoteConfig.fetchAndActivate().addOnCompleteListener(this) { task ->
            if (isFinishing || isDestroyed) return@addOnCompleteListener

            if (!task.isSuccessful) {
                showResult(
                    "Configuration unavailable",
                    "Could not fetch Firebase Remote Config. Check the Firebase project, published config, and internet connection."
                )
                return@addOnCompleteListener
            }

            val baseUrl = remoteConfig.getString("backend_base_url")
                .trim()
                .trimEnd('/')
            if (!baseUrl.startsWith("https://", ignoreCase = true)) {
                showResult(
                    "Backend URL missing",
                    "Set and publish the String parameter backend_base_url in Firebase Remote Config."
                )
                return@addOnCompleteListener
            }

            val healthUrl = "$baseUrl/api/health"
            statusText.text = "VibeIQ MAIN\nChecking backend…"
            detailsText.text = "Requesting $healthUrl"

            val request = Request.Builder().url(healthUrl).get().build()
            healthCall = httpClient.newCall(request)
            healthCall?.enqueue(object : Callback {
                override fun onFailure(call: Call, e: IOException) {
                    runOnUiThread {
                        if (!isFinishing && !isDestroyed) {
                            showResult(
                                "Backend unreachable",
                                "The app could not reach $healthUrl. Check the URL, network connection, and Vercel function logs.\n\n${e.message ?: "Network request failed."}"
                            )
                        }
                    }
                }

                override fun onResponse(call: Call, response: Response) {
                    response.use {
                        val body = it.body?.string().orEmpty()
                        val payload = try {
                            JSONObject(body)
                        } catch (_: Exception) {
                            JSONObject()
                        }
                        val isHealthy = it.isSuccessful && payload.optString("status") == "ok"
                        val description = if (isHealthy) {
                            buildString {
                                append("Health check succeeded.\n")
                                append("Service: ${payload.optString("service", "unknown")}\n")
                                val timestamp = payload.optString("timestamp")
                                if (timestamp.isNotBlank()) append("Server time: $timestamp\n")
                                append("\nThis confirms only that the health route responds. Owner authentication, dashboard data, device controls, payments, and other admin APIs are not implemented/verified by this check.")
                            }
                        } else {
                            "Health check failed with HTTP ${it.code}. The backend did not return status=ok."
                        }
                        runOnUiThread {
                            if (!isFinishing && !isDestroyed) {
                                showResult(
                                    if (isHealthy) "Backend reachable" else "Backend check failed",
                                    description
                                )
                            }
                        }
                    }
                }
            })
        }
    }

    private fun showResult(title: String, details: String) {
        statusText.text = "VibeIQ MAIN\n$title"
        detailsText.text = details
        retryButton.isEnabled = true
    }

    override fun onDestroy() {
        healthCall?.cancel()
        super.onDestroy()
    }
}
