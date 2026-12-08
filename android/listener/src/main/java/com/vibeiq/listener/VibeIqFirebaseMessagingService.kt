package com.vibeiq.listener

import com.google.firebase.messaging.FirebaseMessagingService
import com.google.firebase.messaging.RemoteMessage

class VibeIqFirebaseMessagingService : FirebaseMessagingService() {
    override fun onMessageReceived(message: RemoteMessage) {
        super.onMessageReceived(message)
    }

    override fun onNewToken(token: String) {
        super.onNewToken(token)
        getSharedPreferences("vibeiq_listener", MODE_PRIVATE).edit().putString("fcm_token", token).apply()
    }
}
