package com.vibeiq.main

import android.app.Activity
import android.os.Bundle
import android.widget.TextView
import com.google.firebase.remoteconfig.FirebaseRemoteConfig

class MainActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val message = TextView(this).apply {
            text = "VibeIQ Main\nLoading Firebase configuration…"
            textSize = 20f
            setPadding(32, 48, 32, 32)
        }
        setContentView(message)

        val remoteConfig = FirebaseRemoteConfig.getInstance()
        remoteConfig.setDefaultsAsync(mapOf("backend_base_url" to ""))

        remoteConfig.fetchAndActivate().addOnCompleteListener { task ->
            message.text = if (task.isSuccessful) {
                val url = remoteConfig.getString("backend_base_url")
                if (url.startsWith("https://")) {
                    "VibeIQ Main\nFirebase connected.\nBackend: $url"
                } else {
                    "Firebase connected, but backend_base_url is missing or not HTTPS."
                }
            } else {
                "Could not load Firebase Remote Config. Check your Firebase setup and internet connection."
            }
        }
    }
}
