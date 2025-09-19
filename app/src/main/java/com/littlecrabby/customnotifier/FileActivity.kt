package com.littlecrabby.customnotifier

import android.app.Activity
import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.provider.OpenableColumns
import android.widget.RemoteViews

class FileActivity : Activity() {
    private val PICK_MD_FILE = 2

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        openFilePicker()
    }

    private fun openFilePicker() {
        val intent = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            type = "*/*"
            putExtra(Intent.EXTRA_MIME_TYPES, arrayOf("text/markdown", "text/plain"))
            flags = Intent.FLAG_GRANT_READ_URI_PERMISSION or
                    Intent.FLAG_GRANT_WRITE_URI_PERMISSION or
                    Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION
        }
        startActivityForResult(intent, PICK_MD_FILE)
    }

    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)

        if (requestCode == PICK_MD_FILE && resultCode == RESULT_OK && data != null) {
            val uri: Uri = data.data ?: return

            val takeFlags: Int = data.flags and
                    (Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION)


            // ✅ Ensure at least one of the required flags before calling
            if (takeFlags != 0) {
                try {
                    // Cast to satisfy lint (these are the only allowed values anyway)
                    //@Suppress("WrongConstant")
                    contentResolver.takePersistableUriPermission(
                        uri,
                        takeFlags or 0  // forces the type into the right constant set
                    )
                } catch (e: SecurityException) {
                    e.printStackTrace()
                }
            }

            // Read file info
            val title = getFileName(uri)
            val content = readFileContent(uri)

            // Save to prefs
            val prefs = getSharedPreferences("notes_widget", MODE_PRIVATE).edit()
            prefs.putString("file_title", title)
            prefs.putString("file_content", content)
            prefs.putString("file_uri", uri.toString())
            prefs.apply()

            // Update widget
            val appWidgetManager = AppWidgetManager.getInstance(this)
            val thisWidget = ComponentName(this, NotesWidget::class.java)
            appWidgetManager.notifyAppWidgetViewDataChanged(
                appWidgetManager.getAppWidgetIds(thisWidget),
                R.id.widget_list
            )
            val views = RemoteViews(packageName, R.layout.notes_widget)
            views.setTextViewText(R.id.widget_title, title)
            appWidgetManager.updateAppWidget(thisWidget, views)
        }

        finish()
    }

    private fun readFileContent(uri: Uri): String {
        return contentResolver.openInputStream(uri)?.bufferedReader().use {
            it?.readText()
        } ?: ""
    }

    private fun getFileName(uri: Uri): String {
        var name = "Untitled"
        contentResolver.query(uri, null, null, null, null)?.use { cursor ->
            if (cursor.moveToFirst()) {
                val index = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                if (index >= 0) {
                    name = cursor.getString(index)
                }
            }
        }
        return name
    }
}
