package com.example.women_security_app

import android.app.NotificationManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.widget.Toast

class AlertCancelReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context?, intent: Intent?) {
        // This code runs when the "CANCEL" button on the notification is tapped
        context?.let {
            HomeFragment.countdownTimer?.cancel()
            val notificationManager = it.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            notificationManager.cancel(HomeFragment.NOTIFICATION_ID)
            HomeFragment.isAlertActive = false
            Toast.makeText(it, "Alert Canceled.", Toast.LENGTH_SHORT).show()
        }
    }
}