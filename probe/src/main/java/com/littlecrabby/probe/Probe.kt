package com.littlecrabby.probe

import android.app.Activity
import android.app.Service
import android.appwidget.AppWidgetHost
import android.appwidget.AppWidgetHostView
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProviderInfo
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.Outline
import android.media.MediaScannerConnection
import android.os.Bundle
import android.util.Log
import android.util.SizeF
import android.view.View
import android.view.ViewGroup
import android.view.ViewOutlineProvider
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.RemoteViews
import java.io.File

private const val TAG = "Probe"

/** A tiny home screen: shows widgets and writes down when each one is redrawn. */
class Host : Activity() {
    private lateinit var host: AppWidgetHost
    private lateinit var page: LinearLayout

    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        host = object : AppWidgetHost(applicationContext, 7) {
            override fun onCreateView(c: Context, id: Int, info: AppWidgetProviderInfo?) = object : AppWidgetHostView(c) {
                override fun updateAppWidget(views: RemoteViews?) { super.updateAppWidget(views); Log.i(TAG, "DRAWN $id ${System.currentTimeMillis()}") }
            }
        }
        page = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(24, 160, 24, 60) }
        setContentView(page)
        host.startListening()
        show(intent)
    }

    override fun onNewIntent(i: Intent) { super.onNewIntent(i); show(i) }

    /** Extras: "add" makes a new widget and opens its settings. "sizes" is a list such as 380x300,180x180. "clip" cuts round corners into every widget, whatever it asks for. */
    private fun show(i: Intent) {
        val manager = AppWidgetManager.getInstance(this)
        val widget = ComponentName("com.littlecrabby.notifier", "com.littlecrabby.notifier.NoteWidget")
        if (i.getBooleanExtra("add", false)) {
            val id = host.allocateAppWidgetId()
            val ok = manager.bindAppWidgetIdIfAllowed(id, widget)
            Log.i(TAG, "BOUND $id $ok")
            if (ok && i.getBooleanExtra("settings", true)) host.startAppWidgetConfigureActivityForResult(this, id, 0, 1, null)
        }
        val sizes = i.getStringExtra("sizes")?.split(',')?.map { s -> s.split('x').map { it.toInt() } } ?: listOf(listOf(380, 330))
        page.removeAllViews()
        val dp = resources.displayMetrics.density
        host.appWidgetIds.forEachIndexed { k, id ->
            val info = manager.getAppWidgetInfo(id) ?: return@forEachIndexed
            val (w, h) = sizes[k % sizes.size]
            val view = host.createView(applicationContext, id, info)
            view.updateAppWidgetSize(Bundle(), listOf(SizeF(w.toFloat(), h.toFloat())))
            view.setPadding(0, 0, 0, 0)
            val clip = i.getIntExtra("clip", 0) * dp
            if (clip > 0) {
                view.outlineProvider = object : ViewOutlineProvider() { override fun getOutline(v: View, o: Outline) = o.setRoundRect(0, 0, v.width, v.height, clip) }
                view.clipToOutline = true
            }
            page.addView(FrameLayout(this).apply { addView(view, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)) }, LinearLayout.LayoutParams((w * dp).toInt(), (h * dp).toInt()).apply { bottomMargin = (12 * dp).toInt() })
        }
        Log.i(TAG, "SHOWN ${host.appWidgetIds.toList()}")
    }

    override fun onDestroy() { host.stopListening(); super.onDestroy() }
}

/** Writes a file the way another app would. "sync" copies Syncthing: a hidden temporary file, a rename, then a scan. "edit" writes straight into the file. */
class Writer : Service() {
    override fun onBind(i: Intent?) = null

    override fun onStartCommand(i: Intent?, flags: Int, start: Int): Int {
        val file = File(i?.getStringExtra("path") ?: return START_NOT_STICKY)
        val text = (i.getStringExtra("text") ?: "").replace("\\n", "\n")
        Thread {
            runCatching {
                file.parentFile?.mkdirs()
                if (i.getStringExtra("how") == "edit") file.writeText(text)
                else {
                    val temp = File(file.parentFile, ".syncthing.${file.name}.tmp")
                    temp.writeText(text)
                    check(temp.renameTo(file)) { "rename failed" }
                    if (i.getStringExtra("how") != "noscan") MediaScannerConnection.scanFile(applicationContext, arrayOf(file.path), null, null)
                }
                Log.i(TAG, "WROTE ${i.getStringExtra("how")} ${System.currentTimeMillis()}")
            }.onFailure { Log.e(TAG, "WRITE FAILED", it) }
            stopSelf(start)
        }.start()
        return START_NOT_STICKY
    }
}
