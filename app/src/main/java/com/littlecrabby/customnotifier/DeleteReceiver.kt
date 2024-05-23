package com.littlecrabby.customnotifier

import android.app.NotificationManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build
import android.util.Log
import androidx.annotation.RequiresApi

class DeleteReceiver : BroadcastReceiver() {
    @RequiresApi(Build.VERSION_CODES.S)
    override fun onReceive(context: Context?, intent: Intent?) {
        if (context != null && intent != null) {
            val id = intent.getIntExtra("NotificationId", 0)
            Log.d("hellyah", id.toString())
            if (id != 0) {
                val notificationManager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
                notificationManager.cancel(id)
                val editor = MainActivity.sharedPreferences.edit()
                editor.remove(id.toString())
                editor.apply()
            }
        }
    }
}