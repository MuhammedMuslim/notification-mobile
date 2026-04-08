package com.ankabut

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.localbroadcastmanager.content.LocalBroadcastManager
import com.google.firebase.messaging.FirebaseMessagingService
import com.google.firebase.messaging.RemoteMessage
import kotlin.random.Random

class AnkabutFirebaseService : FirebaseMessagingService() {

    override fun onNewToken(token: String) {
        super.onNewToken(token)
        Log.d(TAG, "Refreshed token: $token")
        val prefs = getSharedPreferences(PREF_NAME, MODE_PRIVATE)
        prefs.edit().putString(KEY_FCM_TOKEN, token).apply()
        
        // Broadcast new token
        val intent = Intent(ACTION_NEW_TOKEN)
        intent.putExtra(EXTRA_TOKEN, token)
        LocalBroadcastManager.getInstance(this).sendBroadcast(intent)
    }

    override fun onMessageReceived(remoteMessage: RemoteMessage) {
        super.onMessageReceived(remoteMessage)
        Log.d(TAG, "From: ${remoteMessage.from}")

        val title = remoteMessage.notification?.title ?: "No Title"
        val body = remoteMessage.notification?.body ?: "No Body"
        val navPath = remoteMessage.data["meta.navigationPath"] ?: remoteMessage.data["navigationPath"]

        // Broadcast to MainActivity to show in Activity Stream
        val intent = Intent(ACTION_FCM_MESSAGE)
        intent.putExtra(EXTRA_TITLE, title)
        intent.putExtra(EXTRA_BODY, body)
        intent.putExtra(EXTRA_NAV_PATH, navPath)
        
        LocalBroadcastManager.getInstance(this).sendBroadcast(intent)
        
        // Also show a system-level popup notification
        showSystemNotification(title, body, navPath)
    }

    private fun showSystemNotification(title: String, body: String, navPath: String?) {
        val channelId = "ankabut_fcm_channel"
        val notificationManager = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager

        // Create the notification channel for Android O and above
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                channelId,
                "FCM Notifications",
                NotificationManager.IMPORTANCE_HIGH
            )
            notificationManager.createNotificationChannel(channel)
        }

        // Set intent for notification tap mapping
        val intent = navPath?.let { url ->
            Intent(Intent.ACTION_VIEW, Uri.parse(url))
        } ?: Intent(this, MainActivity::class.java).apply {
            addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP)
        }

        val pendingIntent = PendingIntent.getActivity(
            this, 0, intent,
            PendingIntent.FLAG_ONE_SHOT or PendingIntent.FLAG_IMMUTABLE
        )

        val notificationBuilder = NotificationCompat.Builder(this, channelId)
            .setSmallIcon(android.R.drawable.ic_popup_reminder)
            .setContentTitle(title)
            .setContentText(body)
            .setAutoCancel(true)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setContentIntent(pendingIntent)

        notificationManager.notify(Random.nextInt(), notificationBuilder.build())
    }

    companion object {
        private const val TAG = "AnkabutFCMService"
        const val PREF_NAME = "ankabut_prefs"
        const val KEY_FCM_TOKEN = "fcm_token"
        const val ACTION_NEW_TOKEN = "com.ankabut.NEW_FCM_TOKEN"
        const val EXTRA_TOKEN = "token"
        
        const val ACTION_FCM_MESSAGE = "com.ankabut.FCM_MESSAGE"
        const val EXTRA_TITLE = "title"
        const val EXTRA_BODY = "body"
        const val EXTRA_NAV_PATH = "nav_path"
    }
}
