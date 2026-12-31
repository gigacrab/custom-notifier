package com.littlecrabby.notifier

import android.app.AlarmManager
import android.app.PendingIntent
import android.app.job.JobInfo
import android.app.job.JobParameters
import android.app.job.JobScheduler
import android.app.job.JobService
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import android.net.Uri
import android.os.Bundle
import android.os.PowerManager
import android.os.SystemClock
import android.provider.DocumentsContract
import android.provider.DocumentsContract.Document
import android.provider.MediaStore
import android.text.SpannableString
import android.text.Spanned
import android.text.format.DateFormat
import android.text.format.DateUtils
import android.text.style.BackgroundColorSpan
import android.text.style.ForegroundColorSpan
import android.text.style.StrikethroughSpan
import android.text.style.StyleSpan
import android.text.style.TypefaceSpan
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.widget.RemoteViews
import java.io.ByteArrayOutputStream
import java.io.FileNotFoundException
import java.io.InputStream
import java.util.Date
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.roundToInt

/** The home screen widget. */
class NoteWidget : AppWidgetProvider() {
    override fun onUpdate(c: Context, m: AppWidgetManager, ids: IntArray) = background { Notes.check(c, ids, redraw = true); Watch.arm(c) }

    override fun onAppWidgetOptionsChanged(c: Context, m: AppWidgetManager, id: Int, options: Bundle) = background { Notes.check(c, intArrayOf(id), redraw = true) }

    override fun onDeleted(c: Context, ids: IntArray) { ids.forEach { Store.dropFace(c, it) } }

    override fun onDisabled(c: Context) = Watch.stop(c)

    override fun onRestored(c: Context, old: IntArray, new: IntArray) {
        old.map { Store.face(c, it) }.forEachIndexed { i, face -> Store.setFace(c, new[i], face) }
    }

    private fun background(job: () -> Unit) {
        val pending = goAsync()
        Work.run { try { job() } finally { pending.finish() } }
    }
}

/** Reads the notes and draws them on the widgets. */
object Notes {
    private const val MOST_ROWS = 300
    private const val MOST_BYTES = 1_000_000
    private const val OBSIDIAN = "md.obsidian"

    fun widgets(c: Context): IntArray = AppWidgetManager.getInstance(c).getAppWidgetIds(ComponentName(c, NoteWidget::class.java))

    /** Reads each note again if its file has changed, and draws it if anything is new. */
    @Synchronized fun check(c: Context, ids: IntArray = widgets(c), redraw: Boolean = false, tapped: Boolean = false) {
        for (id in ids) {
            val face = Store.face(c, id)
            if (face.uri.isEmpty()) { if (redraw || tapped) draw(c, id, face, "", Seen()); continue }
            val old = Store.seen(c, id)
            var now = look(c, face.uri)
            if (now.trouble == Trouble.MISSING && old.trouble != Trouble.MISSING) { SystemClock.sleep(700); now = look(c, face.uri) }
            val copy = Store.note(c, id)
            if (now.trouble == Trouble.NONE && (!now.same(old) || now.modified == 0L || !copy.exists())) {
                val text = read(c, face.uri, now.size)
                if (text == null) now = now.copy(trouble = Trouble.MISSING)
                else if (now.modified == 0L && copy.exists() && copy.readText() == text && old.trouble == Trouble.NONE && !redraw && !tapped) continue
                else { copy.writeText(text); now = look(c, face.uri).takeIf { it.trouble == Trouble.NONE } ?: now }
            }
            val news = !now.same(old)
            if (!news && !redraw && !tapped) continue
            now = now.copy(at = if (news || tapped || old.at == 0L) System.currentTimeMillis() else old.at)
            Store.see(c, id, now)
            draw(c, id, face, if (copy.exists()) copy.readText() else "", now)
        }
    }

    private fun look(c: Context, uri: String): Seen = try {
        c.contentResolver.query(Uri.parse(uri), arrayOf(Document.COLUMN_LAST_MODIFIED, Document.COLUMN_SIZE), null, null, null)?.use {
            if (it.moveToFirst()) Seen(if (it.isNull(0)) 0 else it.getLong(0), if (it.isNull(1)) -1 else it.getLong(1)) else null
        } ?: Seen(trouble = Trouble.MISSING)
    } catch (e: SecurityException) {
        Seen(trouble = Trouble.NO_ACCESS)
    } catch (e: Exception) {
        Seen(trouble = Trouble.MISSING)
    }

    /** Reads the file. Another app may be in the middle of writing it, so a short read is tried again. */
    private fun read(c: Context, uri: String, size: Long): String? {
        repeat(4) { round ->
            val bytes = try {
                c.contentResolver.openInputStream(Uri.parse(uri))?.use(::start)
            } catch (e: FileNotFoundException) { null } catch (e: Exception) { null }
            if (bytes != null && (bytes.isNotEmpty() || size == 0L || round == 3) && (size < 0 || bytes.size >= minOf(size, MOST_BYTES.toLong()) || round == 3)) return String(bytes, Charsets.UTF_8)
            SystemClock.sleep(300)
        }
        return null
    }

    /** The first part of a file, so that a huge one cannot fill the phone's memory. */
    private fun start(file: InputStream): ByteArray {
        val out = ByteArrayOutputStream()
        val part = ByteArray(16_384)
        while (out.size() < MOST_BYTES) { val n = file.read(part, 0, minOf(part.size, MOST_BYTES - out.size())); if (n < 0) break; out.write(part, 0, n) }
        return out.toByteArray()
    }

    fun draw(c: Context, id: Int, face: Face, source: String, seen: Seen) {
        var most = MOST_ROWS
        val size = AppWidgetManager.getInstance(c).getAppWidgetOptions(id)   // in dp, or 0 when the home screen has not said
        val wide = size.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH); val tall = size.getInt(AppWidgetManager.OPTION_APPWIDGET_MAX_HEIGHT)
        while (true) {
            try {
                AppWidgetManager.getInstance(c).updateAppWidget(id, views(c, id, face, source, seen, most, wide, tall))
                return
            } catch (e: RuntimeException) {
                if (most < 20) throw e   // too much for one message to the home screen: send fewer rows
                most /= 2
            }
        }
    }

    fun views(c: Context, id: Int, face: Face, source: String, seen: Seen, most: Int = MOST_ROWS, wide: Int = 0, tall: Int = 0): RemoteViews {
        val dp = c.resources.displayMetrics.density
        val size = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, face.size.toFloat(), c.resources.displayMetrics)
        val v = RemoteViews(c.packageName, if (face.shadow) R.layout.widget_shadow else R.layout.widget)
        val picked = face.uri.isNotEmpty()
        val bad = seen.trouble != Trouble.NONE
        val flat = tall in 1..104   // too flat for a title line, so the note gets all the room
        val head = picked && if (flat) bad else face.showTitle || face.showTime

        val gap = inset(c, face, dp)
        v.setViewPadding(android.R.id.background, gap, gap, gap, gap)
        v.setInt(R.id.root, "setBackgroundColor", if (picked) Tone.alpha(face.ground, 1f - face.clear / 100f) else 0xA6000000.toInt())   // dark until a note is chosen, so it can be seen on any wallpaper
        v.setViewOutlinePreferredRadius(R.id.root, if (picked && face.clear == 100) 0f else face.radius.toFloat(), TypedValue.COMPLEX_UNIT_DIP)   // with nothing to round, a round corner would only cut into the words
        val snug = flat && face.even && face.top == Face().top   // nobody has set the margins, and there is little room
        fun margin(side: Int) = ((if (snug) 8 else side) * dp).roundToInt()
        v.setViewPadding(R.id.root, margin(face.left), margin(face.top), margin(face.right), margin(face.bottom))

        val name = if (face.showTitle) title(face.name) else ""
        val time = stamp(c, seen)
        val room = if (wide == 0) Float.MAX_VALUE else wide * dp - margin(face.left) - margin(face.right) - 2 * gap
        val titleLong = length(face, name, size * 1.35f, bold = true)
        val timeLong = length(face, time, size * .78f) + 8 * dp
        // The time stands opposite the title: on the right, or on the left when the note is on the right. It never takes the title's room.
        val timed = bad || face.showTime && (titleLong + timeLong <= room || wide >= 220 && timeLong <= room * .45f)
        val left = timed && face.align == 2
        v.setViewVisibility(R.id.head, if (head) View.VISIBLE else View.GONE)
        v.setTextViewText(R.id.title, styled(face, name, emptyList(), bold = true))
        v.setTextViewTextSize(R.id.title, TypedValue.COMPLEX_UNIT_PX, size * 1.35f)
        v.setTextColor(R.id.title, face.text)
        v.setInt(R.id.title, "setGravity", gravity(face))
        v.setViewVisibility(R.id.time, if (timed && !left) View.VISIBLE else View.GONE)
        v.setViewVisibility(R.id.time_left, if (left) View.VISIBLE else if (timed && face.align == 1 && titleLong + 2 * timeLong <= room) View.INVISIBLE else View.GONE)   // an unseen twin keeps a centred title in the centre
        for (t in listOf(R.id.time, R.id.time_left)) {
            v.setTextViewText(t, styled(face, time, emptyList()))
            v.setTextViewTextSize(t, TypedValue.COMPLEX_UNIT_PX, size * .78f)
            v.setTextColor(t, face.text)
        }

        val tap = if (picked && seen.trouble != Trouble.NO_ACCESS) Inbox.widget(c, id) else settings(c, id)
        v.setOnClickPendingIntent(android.R.id.background, tap)
        v.setPendingIntentTemplate(R.id.list, tap)

        val all = if (picked) Md.parse(source, hideDone = !face.showDone) else emptyList()
        // Many notes begin with their own name. The title line already shows it.
        val twice = head && face.showTitle && all.firstOrNull()?.let { it.kind == Kind.HEADING && it.text.equals(title(face.name), true) } == true
        val rows = if (twice) all.drop(1).dropWhile { it.kind == Kind.GAP } else all
        v.setViewVisibility(R.id.list, if (rows.isEmpty()) View.GONE else View.VISIBLE)
        v.setViewVisibility(R.id.empty, if (rows.isEmpty()) View.VISIBLE else View.GONE)
        if (rows.isEmpty()) {
            v.setTextViewText(R.id.empty, styled(face, when {
                !picked -> "Tap to choose a note"
                seen.trouble == Trouble.NO_ACCESS -> "Tap to choose this note again"
                seen.trouble == Trouble.MISSING -> "This note was moved or deleted"
                source.isBlank() -> "This note is empty"
                else -> "Everything is done"
            }, emptyList()))
            v.setTextViewTextSize(R.id.empty, TypedValue.COMPLEX_UNIT_PX, size)
            v.setTextColor(R.id.empty, if (picked) face.text else Color.WHITE)
        }

        val list = RemoteViews.RemoteCollectionItems.Builder().setHasStableIds(true).setViewTypeCount(2)
        rows.take(most).forEachIndexed { i, r -> list.addItem(i.toLong(), row(c, face, r, size, first = i == 0)) }
        if (rows.size > most) list.addItem(most.toLong(), row(c, face, Row(Kind.TEXT, "${rows.size - most} more lines in the note"), size))
        v.setRemoteAdapter(R.id.list, list.build())
        return v
    }

    /**
     * Home screens cut their own round corners into every widget. This widget asks them not to, and not every
     * home screen listens. So a card with sharper corners stands a little further in, where the cut can't reach it.
     * Without a background there are no corners to save, and the text stands exactly where the margins say.
     */
    private fun inset(c: Context, face: Face, dp: Float): Int {
        val theirs = maxOf(c.resources.getDimension(android.R.dimen.system_app_widget_background_radius) / dp, 28f)
        return if (face.clear == 100 || face.radius >= theirs - 2) 0 else ((theirs - face.radius) * .3f * dp).roundToInt()
    }

    /** How long a piece of text is when it is drawn. */
    private fun length(face: Face, text: String, size: Float, bold: Boolean = false) =
        Paint().apply { textSize = size; typeface = Typeface.create(face.font.ifEmpty { "sans-serif" }, if (bold) Typeface.BOLD else Typeface.NORMAL) }.measureText(text)

    private fun row(c: Context, face: Face, r: Row, size: Float, first: Boolean = false): RemoteViews {
        val scale = if (r.kind == Kind.HEADING) when (r.level) { 1 -> 1.3f; 2 -> 1.15f; 3 -> 1.05f; else -> 1f } else if (r.kind == Kind.CODE) .92f else 1f
        val px = size * scale
        val height = px * 1.18f * face.lead / 100f                    // distance between two lines of text
        val air = (px * 1.18f * (face.lead - 100) / 200f).roundToInt()   // half of the extra space, above and below a row. Below zero, rows move closer together
        if (r.kind == Kind.GAP || r.kind == Kind.RULE) return RemoteViews(c.packageName, R.layout.rule).also {
            val half = (size * (if (r.kind == Kind.GAP) .28f else .45f) * face.lead / Face().lead).roundToInt()
            it.setViewPadding(R.id.row, 0, half, 0, half)
            it.setInt(R.id.bar, "setBackgroundColor", if (r.kind == Kind.GAP) Color.TRANSPARENT else Tone.alpha(face.text, .35f))
            it.setOnClickFillInIntent(R.id.row, Intent())
        }

        val v = RemoteViews(c.packageName, if (face.shadow) R.layout.row_shadow else R.layout.row)
        val list = r.kind == Kind.TASK || r.kind == Kind.BULLET || r.kind == Kind.NUMBER
        val top = if (first) maxOf(0, air) else air
        val inset = if (list || r.level > 0 && r.kind == Kind.TEXT) (r.level * size * 1.45f).roundToInt() else 0
        v.setViewPadding(R.id.row, inset, top + if (r.kind == Kind.HEADING) (size * .15f).roundToInt() else 0, 0, air)
        v.setInt(R.id.row, "setGravity", Gravity.TOP or (gravity(face) and Gravity.RELATIVE_HORIZONTAL_GRAVITY_MASK))

        v.setViewVisibility(R.id.bar, if (r.quote > 0) View.VISIBLE else View.GONE)
        v.setInt(R.id.bar, "setBackgroundColor", Tone.alpha(face.head, .8f))

        val own = r.done && face.done != 0
        val ink = if (own) face.done else if (r.done) Tone.alpha(face.text, .62f) else face.text
        v.setViewVisibility(R.id.box, if (r.kind == Kind.TASK) View.VISIBLE else View.GONE)
        if (r.kind == Kind.TASK) {
            val side = px * 1.02f
            v.setImageViewResource(R.id.box, if (r.done) R.drawable.box_done else R.drawable.box_open)
            v.setInt(R.id.box, "setColorFilter", if (r.done && !own) Tone.alpha(face.head, .85f) else ink)
            v.setViewLayoutWidth(R.id.box, side, TypedValue.COMPLEX_UNIT_PX)
            v.setViewLayoutHeight(R.id.box, side, TypedValue.COMPLEX_UNIT_PX)
            v.setViewLayoutMargin(R.id.box, RemoteViews.MARGIN_END, px * .55f, TypedValue.COMPLEX_UNIT_PX)
            v.setViewLayoutMargin(R.id.box, RemoteViews.MARGIN_TOP, px * .1f, TypedValue.COMPLEX_UNIT_PX)
        }

        val mark = when (r.kind) { Kind.BULLET -> "•"; Kind.NUMBER -> r.mark; else -> "" }
        v.setViewVisibility(R.id.mark, if (mark.isEmpty()) View.GONE else View.VISIBLE)
        v.setTextViewText(R.id.mark, styled(face, mark, emptyList()))
        v.setTextViewTextSize(R.id.mark, TypedValue.COMPLEX_UNIT_PX, px)
        v.setTextColor(R.id.mark, ink)
        v.setViewPadding(R.id.mark, 0, 0, (px * .55f).roundToInt(), 0)

        v.setTextViewText(R.id.text, styled(face, r.text.ifEmpty { " " }, r.bits, bold = r.kind == Kind.HEADING, code = r.kind == Kind.CODE, strike = r.done, link = if (own) face.done else if (face.link != 0) face.link else face.head))
        v.setTextViewTextSize(R.id.text, TypedValue.COMPLEX_UNIT_PX, px)
        v.setTextColor(R.id.text, if (r.kind == Kind.HEADING) face.head else ink)
        v.setInt(R.id.text, "setLineHeight", height.roundToInt().coerceAtLeast(1))
        v.setInt(R.id.text, "setGravity", gravity(face))
        if (r.kind == Kind.TASK) v.setContentDescription(R.id.row, (if (r.done) "Done: " else "To do: ") + r.text)
        else v.setContentDescription(R.id.row, null)
        v.setOnClickFillInIntent(R.id.row, Intent())
        return v
    }

    private fun gravity(face: Face) = when (face.align) { 1 -> Gravity.CENTER_HORIZONTAL; 2 -> Gravity.END; else -> Gravity.START }

    private fun styled(face: Face, text: String, bits: List<Bit>, bold: Boolean = false, code: Boolean = false, strike: Boolean = false, link: Int = face.head): CharSequence {
        val s = SpannableString(text)
        fun put(span: Any, from: Int = 0, to: Int = text.length) { if (to > from) s.setSpan(span, from, to, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE) }
        if (code) put(TypefaceSpan("monospace")) else if (face.font.isNotEmpty()) put(TypefaceSpan(face.font))
        if (bold) put(StyleSpan(Typeface.BOLD))
        if (strike) put(StrikethroughSpan())
        for (b in bits) put(when (b.look) {
            Look.BOLD -> StyleSpan(Typeface.BOLD)
            Look.ITALIC -> StyleSpan(Typeface.ITALIC)
            Look.STRIKE -> StrikethroughSpan()
            Look.CODE -> TypefaceSpan("monospace")
            Look.LINK -> ForegroundColorSpan(link)
            Look.MARK -> BackgroundColorSpan(Tone.alpha(face.head, .35f))
        }, b.from, b.to)
        return s
    }

    fun title(file: String) = file.removeSuffix(".md").removeSuffix(".markdown").removeSuffix(".txt")

    /** When the widget was last brought up to date, or what is wrong. */
    fun stamp(c: Context, seen: Seen): String = when {
        seen.trouble == Trouble.NO_ACCESS -> "No access"
        seen.trouble == Trouble.MISSING -> "Not found"
        seen.at <= 0 -> ""
        DateUtils.isToday(seen.at) -> DateFormat.getTimeFormat(c).format(Date(seen.at))
        else -> DateUtils.formatDateTime(c, seen.at, DateUtils.FORMAT_SHOW_DATE or DateUtils.FORMAT_ABBREV_MONTH or DateUtils.FORMAT_NO_YEAR)
    }

    /** The note's folder, and when the widget was last brought up to date, in one line. */
    fun about(c: Context, id: Int, face: Face): String {
        if (face.uri.isEmpty()) return ""
        val seen = Store.seen(c, id)
        return listOfNotNull(path(c, face.uri)?.substringBeforeLast('/', ""), stamp(c, seen).let { if (seen.trouble == Trouble.NONE && it.isNotEmpty()) "Updated $it" else it }).filter { it.isNotEmpty() }.joinToString("  ·  ")
    }

    /** How large the widget is on the home screen, in points of the screen. */
    fun size(c: Context, id: Int): Pair<Int, Int> {
        val dp = c.resources.displayMetrics.density
        val o = AppWidgetManager.getInstance(c).getAppWidgetOptions(id) ?: Bundle()
        fun side(key: String, other: Int) = ((o.getInt(key).takeIf { it > 0 } ?: other) * dp).roundToInt()
        return side(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH, 320) to side(AppWidgetManager.OPTION_APPWIDGET_MAX_HEIGHT, 220)
    }

    fun settings(c: Context, id: Int): PendingIntent = PendingIntent.getActivity(
        c, id, Intent(c, WidgetPage::class.java).putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, id).setData(Uri.parse("widget:$id")),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
    )

    private val paths = ConcurrentHashMap<String, String>()

    /** "Documents/Vault/To-do.md", when the note is on the phone itself. */
    fun path(c: Context, uri: String): String? = paths[uri] ?: runCatching {
        val u = Uri.parse(uri)
        val id = DocumentsContract.getDocumentId(u)
        when {
            u.authority == "com.android.externalstorage.documents" -> id.substringAfter(':', "")
            id.startsWith("raw:") -> id.substringAfter("/storage/emulated/0/", "")
            // A note picked from "Recent" or from a list of documents is only a number. Android's list of files knows its folder.
            u.authority == "com.android.providers.media.documents" -> MediaStore.getMediaUri(c, u)?.let { m ->
                c.contentResolver.query(m, arrayOf(MediaStore.MediaColumns.RELATIVE_PATH, MediaStore.MediaColumns.DISPLAY_NAME), null, null, null)?.use { if (it.moveToFirst()) it.getString(0).orEmpty() + it.getString(1) else null }
            }
            else -> null
        }
    }.getOrNull()?.takeIf { it.isNotEmpty() }?.also { paths[uri] = it }

    /** The app that opens "obsidian:" links, or null when it is not on this phone. */
    fun obsidian(c: Context): String? = Intent(Intent.ACTION_VIEW, Uri.parse("obsidian://open")).resolveActivity(c.packageManager)?.packageName?.takeIf { it != "android" }
        ?: OBSIDIAN.takeIf { c.packageManager.getLaunchIntentForPackage(it) != null }

    /** The folders above a note, such as "Documents", "Vault". */
    fun folders(c: Context, uri: String): List<String> = path(c, uri)?.split('/')?.dropLast(1).orEmpty()

    /** The folder that is the note's vault, such as "Documents/Vault", or null when that is not known yet. */
    fun vault(c: Context, uri: String): String? {
        val path = path(c, uri) ?: return null
        return Store.vaults(c).filter { path.startsWith("$it/") }.maxByOrNull { it.length } ?: folders(c, uri).singleOrNull()
    }

    /**
     * Opens the note in Obsidian. On a phone, Obsidian only understands the name of the vault and the note's
     * place inside it. When the vault is not known, the note's name alone finds it in the vault that was open last.
     * Without Obsidian, any app that reads text will do.
     */
    fun open(c: Context, face: Face): Intent {
        val app = obsidian(c) ?: return Intent.createChooser(Intent(Intent.ACTION_VIEW).setDataAndType(Uri.parse(face.uri), "text/markdown").addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION), "Open with")
        val root = vault(c, face.uri)
        val file = (if (root == null) face.name else path(c, face.uri)!!.removePrefix("$root/")).removeSuffix(".md")
        val vault = if (root == null) "" else "vault=" + Uri.encode(root.substringAfterLast('/')) + "&"
        return Intent(Intent.ACTION_VIEW, Uri.parse("obsidian://open?" + vault + "file=" + Uri.encode(file))).setPackage(app)
    }
}

/**
 * Notices when a note changes.
 *
 * 1. Android keeps a list of the phone's files and sends a signal when an entry changes. Syncthing
 *    updates that list after every file it writes. A job waits for the signal, even while the app is closed.
 * 2. An app that writes into a file directly may send no signal, so there is also a look at the file's
 *    date every half minute or so while the screen is on. That timer never wakes the phone: it waits
 *    until the phone is awake.
 */
object Watch {
    private const val JOB = 1
    private const val MINUTE = 60_000L

    fun arm(c: Context) {
        if (Notes.widgets(c).isEmpty()) return stop(c)
        val jobs = c.getSystemService(JobScheduler::class.java)
        if (jobs.getPendingJob(JOB) == null) listen(c)
        tick(c)
    }

    /** Waits for the next change to the list of files. Calling this from the job itself renews it without a gap. */
    fun listen(c: Context) {
        val job = JobInfo.Builder(JOB, ComponentName(c, WatchJob::class.java))
            .setTriggerContentUpdateDelay(500).setTriggerContentMaxDelay(1500)
        for (volume in listOf("external_primary", "external"))
            job.addTriggerContentUri(JobInfo.TriggerContentUri(MediaStore.Files.getContentUri(volume), JobInfo.TriggerContentUri.FLAG_NOTIFY_FOR_DESCENDANTS))
        c.getSystemService(JobScheduler::class.java).schedule(job.build())
    }

    fun tick(c: Context) {
        val awake = c.getSystemService(PowerManager::class.java).isInteractive
        val hurry = System.currentTimeMillis() < Store.time(c, "hurry")
        val wait = if (hurry) 12_000L else if (awake) MINUTE / 2 else MINUTE
        c.getSystemService(AlarmManager::class.java).set(AlarmManager.ELAPSED_REALTIME, SystemClock.elapsedRealtime() + wait, Inbox.look(c))
    }

    /** Looks more often for ten minutes, for when the note has just been opened for editing. */
    fun hurry(c: Context) { Store.set(c, "hurry", System.currentTimeMillis() + 10 * MINUTE); tick(c) }

    fun stop(c: Context) {
        c.getSystemService(JobScheduler::class.java).cancel(JOB)
        c.getSystemService(AlarmManager::class.java).cancel(Inbox.look(c))
    }
}

class WatchJob : JobService() {
    override fun onStartJob(p: JobParameters): Boolean {
        Work.run {
            try { Notes.check(this) } finally { if (Notes.widgets(this).isEmpty()) jobFinished(p, false) else Watch.listen(this) }
        }
        return true
    }

    override fun onStopJob(p: JobParameters) = p.stopReason != JobParameters.STOP_REASON_CANCELLED_BY_APP
}
