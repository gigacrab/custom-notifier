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
import android.view.MotionEvent
import android.view.View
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
    private var typing = false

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
        if (::face.isInitialized) read { if (face.uri.isNotEmpty()) Notes.check(applicationContext, intArrayOf(id)) }
    }

    /** Leaving counts as "done" for a number that is still being typed. */
    override fun onPause() { super.onPause(); currentFocus?.clearFocus() }

    /** Does something to the widget, then shows the note as it is now. */
    private fun read(first: () -> Unit) = Work.run {
        first()
        val t = copy(id)
        runOnUiThread { if (!isDestroyed) { sample = t; show(); info() } }
    }

    private fun copy(widget: Int) = Store.note(this, widget).takeIf { it.exists() }?.readText().orEmpty()

    private fun edit(change: (Face) -> Face) {
        face = change(face)
        Store.setFace(this, id, face)
        show()
        window.decorView.removeCallbacks(late); window.decorView.postDelayed(late, 250)
    }

    private fun draw() {
        val head = LinearLayout(this).apply { setBackgroundColor(s.bg); addView(top("Widget settings", ui.small("Done", true) { finish() }).sized(l = ui.dp(12), r = ui.dp(12), t = ui.dp(6), b = ui.dp(6))) }
        stage = FrameLayout(this)
        val hole = Hole(this, s.bg, ui.dp(16).toFloat(), ui.dp(26).toFloat()).apply { addView(stage, FrameLayout.LayoutParams(FILL, FILL).apply { setMargins(ui.dp(26), ui.dp(10), ui.dp(26), ui.dp(10)) }) }
        form = ui.column()
        val body = scroll(form).apply { setBackgroundColor(s.bg) }
        val root = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; addView(head.sized()); addView(hole.sized(FILL, ui.dp(236))); addView(body.sized(FILL, 0, 1f)) }
        root.setOnApplyWindowInsetsListener { _, all ->
            val i = all.getInsets(WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout())
            val keys = all.getInsets(WindowInsets.Type.ime()).bottom
            head.setPadding(i.left, i.top, i.right, 0); body.setPadding(i.left, ui.dp(12), i.right, (if (keys > 0) 0 else i.bottom) + ui.dp(20)); root.setPadding(0, 0, 0, keys)
            if (typing && keys == 0) currentFocus?.clearFocus()   // the keyboard was closed, so the number is finished
            typing = keys > 0
            WindowInsets.CONSUMED
        }
        root.isFocusableInTouchMode = true
        setContentView(root)
        fields()
        show()
    }

    /** Draws the widget exactly as the home screen will. */
    private fun show() {
        val view = picture(id, face, sample, resources.configuration.screenWidthDp - 52)
        val at = (stage.getChildAt(0)?.findViewById<android.widget.ListView>(R.id.list))?.firstVisiblePosition ?: 0
        stage.removeAllViews(); stage.addView(view, FrameLayout.LayoutParams(FILL, FILL))
        if (at > 0) view.post { view.findViewById<android.widget.ListView>(R.id.list)?.setSelection(at) }
    }

    private fun picture(widget: Int, look: Face, words: String, wide: Int) = AppWidgetHostView(this).apply {
        runCatching {
            setAppWidget(widget, AppWidgetManager.getInstance(this@WidgetPage).getAppWidgetInfo(widget))
            setPadding(0, 0, 0, 0)
            updateAppWidget(Notes.views(this@WidgetPage, widget, look, words, Store.seen(this@WidgetPage, widget), 24, wide))
        }
    }

    private lateinit var about: FrameLayout

    private fun info() {
        about.removeAllViews()
        about.addView(ui.row(if (face.uri.isEmpty()) "No note yet" else face.name, Notes.about(this, id, face).ifEmpty { "Pick any Markdown or text file" }, ui.small(if (face.uri.isEmpty()) "Choose" else "Change") { choose() }, weight = 600))
    }

    private fun fields() {
        form.removeAllViews()
        form.addView(ui.line(
            ui.button("Open in Obsidian", true) { open() }.sized(0, ui.dp(54), 1f),
            ui.button("Refresh now") { read { Notes.check(applicationContext, intArrayOf(id), tapped = true) }; say("Up to date") }.sized(0, ui.dp(54), 1f), gap = 10,
        ).sized(b = ui.dp(12)))
        about = FrameLayout(this)
        val vault = Notes.vault(this, face.uri).takeIf { Notes.obsidian(this) != null && Notes.folders(this, face.uri).size > 1 }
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
            ui.slider("Text size", Face.SIZE, face.size) { v -> edit { it.copy(size = v) } },
            ui.slider("Line spacing", Face.LEAD, face.lead, "×", whole = 100, step = 5) { v -> edit { it.copy(lead = v) } },
            ui.choose(listOf("Left", "Centre", "Right"), face.align) { i -> edit { it.copy(align = i) } },
            ui.toggle("Text shadow", on = face.shadow) { v -> edit { it.copy(shadow = v) } }.apply { setPadding(0, 0, 0, 0) },
        ))
        form.addView(ui.card(
            ui.head("Background"),
            ui.swatches("Background colour", face.ground) { c -> edit { it.copy(ground = c) } },
            ui.slider("Transparency", 0..100, face.clear, "%") { v -> edit { it.copy(clear = v) } },
            ui.slider("Corner roundness", Face.RADIUS, face.radius) { v -> edit { it.copy(radius = v) } },
        ))
        form.addView(margins())
        val others = Notes.widgets(this).filter { it != id }
        form.addView(ui.line(*listOfNotNull(
            if (others.isEmpty()) null else ui.button("Copy style to other widgets") { give(others) }.sized(0, ui.dp(58), 1f),
            ui.button("Reset style") { ui.ask("Reset the style?", "Colours, text, background and margins go back to how they were at the start. The note stays.", "Reset") { edit { Face(uri = it.uri, name = it.name) }; fields() } }.sized(if (others.isEmpty()) FILL else ui.dp(130), ui.dp(58)),
        ).toTypedArray(), gap = 10))
    }

    /** The space around the note: one number for all sides, or one for each. */
    private fun margins(): View {
        val sides = ui.column(gap = 12)
        fun fill(same: Boolean) {
            sides.removeAllViews()
            fun side(name: String, now: Int, change: Face.(Int) -> Face) = sides.addView(ui.slider(name, Face.MARGIN, now) { v -> edit { it.change(v) } })
            if (same) side("All sides", face.top) { copy(top = it, right = it, bottom = it, left = it) }
            else {
                side("Top", face.top) { copy(top = it) }
                side("Bottom", face.bottom) { copy(bottom = it) }
                side("Left", face.left) { copy(left = it) }
                side("Right", face.right) { copy(right = it) }
            }
        }
        fill(face.even)
        return ui.card(ui.head("Margins"), ui.toggle("Same on all sides", on = face.even) { same ->
            if (same) edit { it.copy(right = it.top, bottom = it.top, left = it.top) }
            fill(same)
        }.apply { setPadding(0, 0, 0, 0) }, sides)
    }

    /** Copies this widget's style to the ones that are picked. */
    private fun give(others: List<Int>) {
        val picked = if (others.size == 1) others.toMutableSet() else mutableSetOf()
        ui.sheet("Copy style to") { d ->
            val list = ui.column()
            fun fill() {
                list.removeAllViews()
                fun row(name: String, below: String?, on: Boolean, start: View?, press: () -> Unit) = list.addView(ui.row(name, below, ui.check(on), start, 600) { press(); fill() }.apply { setPadding(ui.dp(4), ui.dp(8), ui.dp(4), ui.dp(8)); isSelected = on })
                if (others.size > 1) row("All of them", null, picked.size == others.size, null) { if (picked.size == others.size) picked.clear() else picked += others }
                others.forEach { o ->
                    val f = Store.face(this, o)
                    val size = Notes.size(this, o)
                    row(if (f.uri.isEmpty()) "No note yet" else Notes.title(f.name), Notes.folders(this, f.uri).lastOrNull(), o in picked, Small(this, picture(o, f, copy(o), (size.first / resources.displayMetrics.density).toInt()), size).sized(ui.dp(112), ui.dp(76))) { if (!picked.remove(o)) picked += o }
                }
            }
            fill()
            listOf(ui.text("Only the look is copied. Each widget keeps its own note.", 16, s.sub), list, ui.line(
                ui.button("Cancel", onCard = true) { d.dismiss() }.sized(0, ui.dp(52), 1f),
                ui.button("Copy style", true) {
                    if (picked.isEmpty()) say("Choose at least one widget")
                    else {
                        val to = picked.toIntArray()
                        to.forEach { Store.setFace(this, it, face.on(Store.face(this, it))) }
                        Work.run { Notes.check(applicationContext, to, redraw = true) }
                        d.dismiss(); say("Style copied to ${to.size} ${if (to.size == 1) "widget" else "widgets"}")
                    }
                }.sized(0, ui.dp(52), 1f), gap = 10))
        }
    }

    private fun open() {
        if (face.uri.isEmpty()) return choose()
        if (Notes.obsidian(this) == null) say("Obsidian isn’t on this phone")
        else if (Notes.vault(this, face.uri) == null && Notes.folders(this, face.uri).size > 1) return askVault { fields(); open() }
        Watch.hurry(this); go(Notes.open(this, face))
    }

    /** Obsidian needs to be told the vault, and the app cannot see which of the folders it is. */
    private fun askVault(done: () -> Unit) {
        val folders = Notes.folders(this, face.uri)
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
            val t = copy(id)
            runOnUiThread { sample = t; show(); fields() }
        }
    }
}

/** A whole widget at its real size, shown small. It can be looked at, not used. */
private class Small(c: Context, private val view: View, private val real: Pair<Int, Int>) : FrameLayout(c) {
    init { addView(view); setWillNotDraw(false); setBackgroundColor(0xFF5B6B7C.toInt()); outlineProvider = Round(12 * resources.displayMetrics.density); clipToOutline = true; importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS }

    override fun onMeasure(w: Int, h: Int) {
        view.measure(MeasureSpec.makeMeasureSpec(real.first, MeasureSpec.EXACTLY), MeasureSpec.makeMeasureSpec(real.second, MeasureSpec.EXACTLY))
        setMeasuredDimension(MeasureSpec.getSize(w), MeasureSpec.getSize(h))
    }

    override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
        view.layout(0, 0, real.first, real.second)
        val share = minOf(width / real.first.toFloat(), height / real.second.toFloat())
        view.pivotX = 0f; view.pivotY = 0f; view.scaleX = share; view.scaleY = share
        view.translationX = (width - real.first * share) / 2; view.translationY = (height - real.second * share) / 2
    }

    override fun onInterceptTouchEvent(e: MotionEvent) = true
    @Suppress("ClickableViewAccessibility") override fun onTouchEvent(e: MotionEvent) = false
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
