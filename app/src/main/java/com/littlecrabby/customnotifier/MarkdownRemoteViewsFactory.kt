package com.littlecrabby.customnotifier

import android.content.Context
import android.content.Intent
import android.widget.RemoteViews
import android.widget.RemoteViewsService

class MarkdownRemoteViewsFactory(private val context: Context) : RemoteViewsService.RemoteViewsFactory {

    private var lines: List<String> = emptyList()

    override fun onCreate() {}

    override fun onDataSetChanged() {
        // Load cached file content from SharedPreferences
        val prefs = context.getSharedPreferences("notes_widget", Context.MODE_PRIVATE)
        val content = prefs.getString("file_content", "") ?: ""
        lines = content.split("\n")
    }

    override fun onDestroy() {}

    override fun getCount() = lines.size

    override fun getViewAt(position: Int): RemoteViews {
        val rv = RemoteViews(context.packageName, R.layout.widget_list_item)
        rv.setTextViewText(R.id.widget_item_text, lines[position])

        // Trigger refresh on click
        rv.setOnClickFillInIntent(R.id.widget_item_text, Intent())
        return rv
    }



    override fun getLoadingView(): RemoteViews? = null
    override fun getViewTypeCount() = 1
    override fun getItemId(position: Int) = position.toLong()
    override fun hasStableIds() = true


}