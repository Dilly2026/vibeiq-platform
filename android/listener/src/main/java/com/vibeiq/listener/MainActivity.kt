package com.vibeiq.listener

import android.app.Activity
import android.os.Bundle
import android.widget.TextView
import com.google.firebase.remoteconfig.FirebaseRemoteConfig

class MainActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val status = TextView(this).apply {
            text = "VibeIQ Listener\nWaiting for backend status..."
            textSize = 20f
            setPadding(32, 48, 32, 32)
        }
        setContentView(status)

        val remoteConfig = FirebaseRemoteConfig.getInstance()
        remoteConfig.setDefaultsAsync(
            mapOf("backend_base_url" to "")
        )

        remoteConfig.fetchAndActivate()
            .addOnCompleteListener { task ->
                if (!task.isSuccessful) {
                    status.text = "Could not load Firebase configuration."
                    return@addOnCompleteListener
                }

                val backendUrl =
                    remoteConfig.getString("backend_base_url")

                status.text = if (backendUrl.startsWith("https://")) {
                    "VibeIQ Listener\nFirebase connected.\nBackend: $backendUrl"
                } else {
                    "Firebase connected.\nbackend_base_url is missing or not HTTPS."
                }
            }
    }
}
