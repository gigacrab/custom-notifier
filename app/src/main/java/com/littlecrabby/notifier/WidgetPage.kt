package com.littlecrabby.notifier

import android.appwidget.AppWidgetHostView
import android.appwidget.AppWidgetManager
import android.content.Context
import android.content.Intent
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Typeface
import android.net.Uri
import android.os.Bundle
import android.provider.DocumentsContract
import android.provider.OpenableColumns
import android.view.WindowInsets
import android.widget.FrameLayout
import android.widget.LinearLayout

/** Chooses a widget's note and look. The preview is the real widget, on the real wallpaper. */
class WidgetPage : Page() {
    private var id = AppWidgetManager.INVALID_APPWIDGET_ID
    private lateinit var face: Face
    private lateinit var form: LinearLayout
    private lateinit var stage: FrameLayout
    private var sample = ""
    private val late = Runnable { val f = face; Work.run { Notes.check(applicationContext, intArrayOf(id), redraw = true); if (f.uri.isNotEmpty()) Watch.arm(applicationContext) } }

    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        id = intent.getIntExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, id)
        if (id == AppWidgetManager.INVALID_APPWIDGET_ID) { finish(); return }
        setResult(RESULT_OK, Intent().putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, id))
        face = Store.face(this, id)
        draw()
        if (face.uri.isEmpty() && state == null) choose()
    }

    override fun onResume() {
        super.onResume()
        if (!::face.isInitialized) return
        Work.run { if (face.uri.isNotEmpty()) Notes.check(applicationContext, intArrayOf(id)); val t = Store.note(this, id).takeIf { it.exists() }?.readText().orEmpty(); runOnUiThread { sample = t; show(); info() } }
    }

    private fun edit(change: (Face) -> Face) {
        face = change(face)
        Store.setFace(this, id, face)
        show()
        window.decorView.removeCallbacks(late); window.decorView.postDelayed(late, 250)
    }

    private fun draw() {
        val head = LinearLayout(this).apply { setBackgroundColor(s.bg); addView(top("Widget settings").sized(l = ui.dp(12), r = ui.dp(12), t = ui.dp(6), b = ui.dp(6))) }
        stage = FrameLayout(this)
        val hole = Hole(this, s.bg, ui.dp(16).toFloat(), ui.dp(26).toFloat()).apply { addView(stage, FrameLayout.LayoutParams(FILL, FILL).apply { setMargins(ui.dp(26), ui.dp(10), ui.dp(26), ui.dp(10)) }) }
        form = ui.column()
        val body = scroll(form).apply { setBackgroundColor(s.bg) }
        val root = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; addView(head.sized()); addView(hole.sized(FILL, ui.dp(236))); addView(body.sized(FILL, 0, 1f)) }
        root.setOnApplyWindowInsetsListener { _, all ->
            val i = all.getInsets(WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout())
            head.setPadding(i.left, i.top, i.right, 0); body.setPadding(i.left, ui.dp(12), i.right, i.bottom + ui.dp(20))
            WindowInsets.CONSUMED
        }
        setContentView(root)
        fields()
        show()
    }

    /** Draws the widget exactly as the home screen will. */
    private fun show() {
        val info = AppWidgetManager.getInstance(this).getAppWidgetInfo(id)
        val seen = Store.seen(this, id)
        val view = AppWidgetHostView(this)
        runCatching {
            view.setAppWidget(id, info)
            view.setPadding(0, 0, 0, 0)
            view.updateAppWidget(Notes.views(this, id, face, sample, seen, false, 24))
        }
        val at = (stage.getChildAt(0)?.findViewById<android.widget.ListView>(R.id.list))?.firstVisiblePosition ?: 0
        stage.removeAllViews(); stage.addView(view, FrameLayout.LayoutParams(FILL, FILL))
        if (at > 0) view.post { view.findViewById<android.widget.ListView>(R.id.list)?.setSelection(at) }
    }

    private lateinit var about: FrameLayout

    private fun info() {
        about.removeAllViews()
        val folder = Notes.path(face.uri)?.substringBeforeLast('/', "").orEmpty()
        val stamp = Notes.stamp(this, Store.seen(this, id), false)
        about.addView(ui.row(if (face.uri.isEmpty()) "No note yet" else face.name, listOf(folder, stamp).filter { it.isNotEmpty() }.joinToString("  ·  ").ifEmpty { "Pick any Markdown or text file" }, ui.small(if (face.uri.isEmpty()) "Choose" else "Change") { choose() }, weight = 600))
    }

    private fun fields() {
        form.removeAllViews()
        form.addView(ui.line(
            ui.button("Open in Obsidian", true) { open() }.sized(0, ui.dp(54), 1f),
            ui.button("Refresh now") { Work.run { Notes.check(applicationContext, intArrayOf(id), redraw = true); val t = Store.note(this, id).takeIf { it.exists() }?.readText().orEmpty(); runOnUiThread { sample = t; show(); info(); say("Up to date") } } }.sized(0, ui.dp(54), 1f), gap = 10,
        ).sized(b = ui.dp(12)))
        about = FrameLayout(this)
        val vault = Notes.vault(this, face.uri).takeIf { Notes.obsidian(this) && Notes.folders(face.uri).size > 1 }
        form.addView(ui.rows(*listOfNotNull(
            about,
            vault?.let { v -> ui.value("Obsidian vault", v.substringAfterLast('/')) { askVault { fields() } } },
            ui.toggle("Show title", on = face.showTitle) { v -> edit { it.copy(showTitle = v) } },
            ui.toggle("Show update time", on = face.showTime) { v -> edit { it.copy(showTime = v) } },
            ui.toggle("Show done tasks", on = face.showDone) { v -> edit { it.copy(showDone = v) } },
        ).toTypedArray()))
        info()

        val fonts = listOf("Default" to "", "Serif" to "serif", "Mono" to "monospace", "Narrow" to "sans-serif-condensed")
        form.addView(ui.card(
            ui.head("Text"),
            ui.column(ui.text("Text colour", 15, s.sub), ui.swatches("Text colour", face.text) { c -> edit { it.copy(text = c) } }, gap = 4),
            ui.column(ui.text("Heading colour", 15, s.sub), ui.swatches("Heading colour", face.head) { c -> edit { it.copy(head = c) } }, gap = 4),
            ui.column(ui.text("Link colour (✕ matches headings)", 15, s.sub), ui.swatches("Link colour", face.link, "Same as headings") { c -> edit { it.copy(link = c) } }, gap = 4),
            ui.column(ui.text("Done task colour (✕ fades the text)", 15, s.sub), ui.swatches("Done task colour", face.done, "Faded text") { c -> edit { it.copy(done = c) } }, gap = 4),
            ui.choose(fonts.map { it.first }, fonts.indexOfFirst { it.second == face.font }.coerceAtLeast(0), fonts.map { Typeface.create(it.second.ifEmpty { "sans-serif" }, Typeface.BOLD) }) { i -> edit { it.copy(font = fonts[i].second) } },
            ui.slider("Text size", 8, 36, face.size, { "$it" }) { v -> edit { it.copy(size = v) } },
            ui.slider("Line spacing", 9, 24, face.lead / 10, { "${it / 10}.${it % 10}×" }) { v -> edit { it.copy(lead = v * 10) } },
            ui.choose(listOf("Left", "Centre", "Right"), face.align) { i -> edit { it.copy(align = i) } },
            ui.toggle("Text shadow", on = face.shadow) { v -> edit { it.copy(shadow = v) } }.apply { setPadding(0, 0, 0, 0) },
        ))
        form.addView(ui.card(
            ui.head("Background"),
            ui.swatches("Background colour", face.ground) { c -> edit { it.copy(ground = c) } },
            ui.slider("Transparency", 0, 100, face.clear, { "$it%" }) { v -> edit { it.copy(clear = v) } },
            ui.slider("Corner roundness", 0, 48, face.radius, { "$it" }) { v -> edit { it.copy(radius = v) } },
            ui.slider("Inner spacing", 0, 40, face.pad, { "$it" }) { v -> edit { it.copy(pad = v) } },
        ))
        val others = Notes.widgets(this).filter { it != id }
        form.addView(ui.line(*listOfNotNull(
            if (others.isEmpty()) null else ui.button("Copy to other widgets") {
                others.forEach { o -> val f = Store.face(this, o); Store.setFace(this, o, face.copy(uri = f.uri, name = f.name)) }
                Work.run { Notes.check(applicationContext, others.toIntArray(), redraw = true) }
                say("Copied to ${others.size} ${if (others.size == 1) "widget" else "widgets"}")
            }.sized(0, ui.dp(54), 1f),
            ui.button("Reset look") { edit { Face(uri = it.uri, name = it.name) }; fields() }.sized(if (others.isEmpty()) FILL else ui.dp(130), ui.dp(54)),
        ).toTypedArray(), gap = 10))
    }

    private fun open() {
        if (face.uri.isEmpty()) return choose()
        if (Notes.obsidian(this) && Notes.vault(this, face.uri) == null && Notes.folders(face.uri).size > 1) return askVault { fields(); open() }
        Watch.hurry(this); go(Notes.open(this, face))
    }

    /** Obsidian needs to be told the vault, and the app cannot see which of the folders it is. */
    private fun askVault(done: () -> Unit) {
        val folders = Notes.folders(face.uri)
        val now = Notes.vault(this, face.uri)
        ui.pick("Which folder is your Obsidian vault?", folders, now?.let { it.count { c -> c == '/' } } ?: -1) { i ->
            Store.setVault(this, folders.take(i + 1).joinToString("/"), now); done()
        }
    }

    private fun choose() {
        // Start next to the last note that was chosen, or in Documents, where Obsidian keeps its vaults.
        val near = (listOf(face) + Notes.widgets(this).map { Store.face(this, it) }).firstOrNull { it.uri.isNotEmpty() }?.uri?.let(Uri::parse)
            ?: DocumentsContract.buildDocumentUri("com.android.externalstorage.documents", "primary:Documents")
        val pick = Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("*/*").putExtra(DocumentsContract.EXTRA_INITIAL_URI, near)
        runCatching { startActivityForResult(pick, 1) }.onFailure { say("This phone has no file picker") }
    }

    @Deprecated("The simple way is enough here")
    override fun onActivityResult(code: Int, result: Int, data: Intent?) {
        val uri = data?.data ?: return
        if (result != RESULT_OK) return
        val (name, size) = contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE), null, null, null)?.use { if (it.moveToFirst()) it.getString(0).orEmpty() to it.getLong(1) else null } ?: ("Note" to 0L)
        val type = contentResolver.getType(uri).orEmpty()
        if (size > 5_000_000 || type.startsWith("image/") || type.startsWith("video/") || type.startsWith("audio/") || type == "application/pdf") { say("Choose a Markdown or text file"); return }
        // Only permission to read. The widget never changes the note.
        runCatching { contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION) }
        face = face.copy(uri = uri.toString(), name = name)
        Store.setFace(this, id, face)
        Work.run {
            Notes.check(applicationContext, intArrayOf(id), redraw = true)
            Watch.arm(applicationContext)
            val t = Store.note(this, id).takeIf { it.exists() }?.readText().orEmpty()
            runOnUiThread { sample = t; show(); fields() }
        }
    }
}

/** Fills everything around a rounded window with one colour, so the wallpaper shows through the middle. */
private class Hole(c: Context, private val color: Int, private val side: Float, private val radius: Float) : FrameLayout(c) {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { this.color = this@Hole.color }
    private val path = Path()

    init { setWillNotDraw(false) }

    override fun onDraw(g: Canvas) {
        path.reset(); path.fillType = Path.FillType.EVEN_ODD
        path.addRect(0f, 0f, width.toFloat(), height.toFloat(), Path.Direction.CW)
        path.addRoundRect(side, 0f, width - side, height.toFloat(), radius, radius, Path.Direction.CW)
        g.drawPath(path, paint)
    }
}
