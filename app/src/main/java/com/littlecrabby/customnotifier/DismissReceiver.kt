package com.littlecrabby.customnotifier

import android.Manifest
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.util.Log
import android.widget.Toast
import androidx.annotation.RequiresApi
import androidx.core.app.ActivityCompat
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import com.littlecrabby.customnotifier.MainActivity.Companion.sharedPreferences
import com.littlecrabby.customnotifier.ui.notifications.NotificationsFragment

class DismissReceiver : BroadcastReceiver() {
    @RequiresApi(Build.VERSION_CODES.S)
    override fun onReceive(context: Context?, intent: Intent?) {
        if (context != null && intent != null) {
            val id = intent.getIntExtra("NotificationId", -1)
            if (id == 0) {
                setMainNotification(context)
            }
        }
    }

    @RequiresApi(Build.VERSION_CODES.S)
    fun setMainNotification(context: Context) {
        val id = 0
        val intent = Intent(context, MainActivity::class.java).apply {
            putExtra("NotificationId", id)
        }
        val pendingIntent: PendingIntent =
            PendingIntent.getActivity(context, 0, intent, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_MUTABLE)

        val dismissIntent = Intent(context, DismissReceiver::class.java).apply {
            putExtra("NotificationId", id)
        }
        val dismissPendingIntent: PendingIntent =
            PendingIntent.getBroadcast(context, 0, dismissIntent, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_MUTABLE)

        val builder = NotificationCompat.Builder(context, NotificationsFragment.CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_customnotifier_black)
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .setContentTitle("Tap to Create a Notification!")
            .setContentIntent(pendingIntent)
            .setDeleteIntent(dismissPendingIntent)
            .setOnlyAlertOnce(true)
            .setOngoing(true)
        with(NotificationManagerCompat.from(context)) {
            if (ActivityCompat.checkSelfPermission(
                    context,
                    Manifest.permission.POST_NOTIFICATIONS
                ) != PackageManager.PERMISSION_GRANTED
            ) {
                val warning = Toast.makeText(context, "Post Notification permission not granted!", Toast.LENGTH_SHORT)
                warning.show()
                return@with
            }
            notify(id, builder.build())
        }
    }
}