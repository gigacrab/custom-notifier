package com.littlecrabby.customnotifier

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.widget.RemoteViews

/**
 * Implementation of App Widget functionality.
 */
class NotesWidget : AppWidgetProvider() {

    override fun onUpdate(
        context: Context,
        appWidgetManager: AppWidgetManager,
        appWidgetIds: IntArray
    ) {
        for (appWidgetId in appWidgetIds) {
            val serviceIntent = Intent(context, MarkdownRemoteViewsService::class.java)

            val views = RemoteViews(context.packageName, R.layout.notes_widget).apply {
                // Title
                val prefs = context.getSharedPreferences("notes_widget", Context.MODE_PRIVATE)
                val title = prefs.getString("file_title", "No file selected")
                setTextViewText(R.id.widget_title, title)

                // Attach scrollable list
                setRemoteAdapter(R.id.widget_list, serviceIntent)

                // Whole widget opens file picker
                val fileIntent = Intent(context, FileActivity::class.java)
                val pendingFileIntent = PendingIntent.getActivity(
                    context,
                    0,
                    fileIntent,
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
                )
                setOnClickPendingIntent(R.id.widget_root, pendingFileIntent)

                // 🔑 List item click = refresh
                val clickIntent = Intent(context, NotesWidget::class.java).apply {
                    action = "com.littlecrabby.customnotifier.ITEM_CLICK"
                }
                val clickPendingIntent = PendingIntent.getBroadcast(
                    context,
                    0,
                    clickIntent,
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
                )
                setPendingIntentTemplate(R.id.widget_list, clickPendingIntent)
            }

            appWidgetManager.updateAppWidget(appWidgetId, views)
        }
    }

    override fun onReceive(context: Context, intent: Intent) {
        super.onReceive(context, intent)

        if (intent.action == "com.littlecrabby.customnotifier.ITEM_CLICK") {
            val prefs = context.getSharedPreferences("notes_widget", Context.MODE_PRIVATE)
            val uriString = prefs.getString("file_uri", null)

            if (uriString != null) {
                val uri = Uri.parse(uriString)

                val newContent = context.contentResolver.openInputStream(uri)
                    ?.bufferedReader()?.use { it.readText() } ?: ""

                // Update prefs
                prefs.edit().putString("file_content", newContent).apply()

                // Force widget to refresh list
                val appWidgetManager = AppWidgetManager.getInstance(context)
                val thisWidget = ComponentName(context, NotesWidget::class.java)
                appWidgetManager.notifyAppWidgetViewDataChanged(
                    appWidgetManager.getAppWidgetIds(thisWidget),
                    R.id.widget_list
                )
            }
        }
    }
}
