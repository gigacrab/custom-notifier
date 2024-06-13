package com.littlecrabby.customnotifier

import android.Manifest
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.widget.Toast
import androidx.annotation.RequiresApi
import androidx.core.app.ActivityCompat
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.app.RemoteInput
import com.littlecrabby.customnotifier.ui.notifications.NotificationsFragment

class EditReceiver : BroadcastReceiver() {
    @RequiresApi(Build.VERSION_CODES.S)
    override fun onReceive(context: Context?, intent: Intent?) {
        if (context != null && intent != null) {
            val remoteInput = RemoteInput.getResultsFromIntent(intent)
            if (remoteInput != null) {
                val titleText = remoteInput.getCharSequence(NotificationsFragment.KEY_TEXT_TITLE)
                val descText = remoteInput.getCharSequence(NotificationsFragment.KEY_TEXT_DESC)
                var newText = ""
                if(titleText != null) {
                    newText = "T$titleText"
                } else if (descText != null) {
                    newText = "D$descText"
                }
                val notificationId = intent.getIntExtra("NotificationId", 0)
                val notificationTitle = intent.getStringExtra("NotificationTitle")
                val notificationDesc = intent.getStringExtra("NotificationDesc")
                if (notificationId != 0 && notificationTitle != null && notificationDesc != null) {
                    updateNotificationTitle(newText, notificationTitle, notificationDesc, notificationId, context)
                }
            }
        }
    }

    private fun getEditIntent(notificationId: Int, notificationTitle: String, notificationDesc: String, context: Context): Intent {
        return Intent(context, EditReceiver::class.java).apply {
            putExtra("NotificationId", notificationId)
            putExtra("NotificationTitle", notificationTitle)
            putExtra("NotificationDesc", notificationDesc)
        }
    }

    @RequiresApi(Build.VERSION_CODES.S)
    fun updateNotificationTitle(newText: String, oldTitle: String, oldDesc: String, id: Int, context: Context) {
        var title = oldTitle
        var desc = oldDesc
        if(newText[0] == 'T') {
            title = newText.substring(1, newText.length)
        } else if (newText[0] == 'D') {
            desc = newText.substring(1, newText.length)
        }
        val editor = context.getSharedPreferences("NotificationList", Context.MODE_PRIVATE).edit()

        val deleteLabel = "Delete"
        val deleteIntent = Intent(context, DeleteReceiver::class.java).apply {
            putExtra("NotificationId", id)
        }
        val deletePendingIntent: PendingIntent =
            PendingIntent.getBroadcast(context, 0, deleteIntent, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_MUTABLE)
        val deleteAction: NotificationCompat.Action = NotificationCompat.Action.Builder(R.drawable.ic_home_black_24dp, deleteLabel, deletePendingIntent)
            .build()

        val editTitleLabel = "Edit Title"
        val remoteTitleInput: RemoteInput = RemoteInput.Builder(NotificationsFragment.KEY_TEXT_TITLE).run {
            setLabel(editTitleLabel)
            build()
        }
        val editTitlePendingIntent: PendingIntent =
            PendingIntent.getBroadcast(context, id, getEditIntent(id, title, desc, context), PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_MUTABLE)
        val titleAction: NotificationCompat.Action = NotificationCompat.Action.Builder(R.drawable.ic_home_black_24dp, editTitleLabel, editTitlePendingIntent)
                .addRemoteInput(remoteTitleInput)
                .build()

        val editDescLabel = "Edit Desc"
        val remoteDescInput: RemoteInput = RemoteInput.Builder(NotificationsFragment.KEY_TEXT_DESC).run {
            setLabel(editDescLabel)
            build()
        }
        val editDescPendingIntent: PendingIntent =
            PendingIntent.getBroadcast(context, id, getEditIntent(id, title, desc, context), PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_MUTABLE)
        val descAction: NotificationCompat.Action = NotificationCompat.Action.Builder(R.drawable.ic_home_black_24dp, editDescLabel, editDescPendingIntent)
            .addRemoteInput(remoteDescInput)
            .build()

        val intent = Intent(context, MainActivity::class.java).apply {
            putExtra("NotificationId", id)
        }
        val pendingIntent: PendingIntent =
            PendingIntent.getActivity(context, 0, intent, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_MUTABLE)

        val builder = NotificationCompat.Builder(context, NotificationsFragment.CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_customnotifier_black)
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .setContentTitle(title)
            .setContentText(desc)
            .setStyle(NotificationCompat.BigTextStyle().bigText(desc))
            .setContentIntent(pendingIntent)
            .setOnlyAlertOnce(true)
            .addAction(titleAction)
            .addAction(descAction)
            .addAction(deleteAction)
            //.setAutoCancel(true)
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
            val notificationDetails = mutableSetOf("T$title", "D$desc")
            editor.putStringSet(id.toString(), notificationDetails)
            editor.apply()
            notify(id, builder.build())
        }

    }


}