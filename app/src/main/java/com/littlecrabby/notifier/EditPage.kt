package com.littlecrabby.notifier

import android.Manifest
import android.annotation.SuppressLint
import android.app.DatePickerDialog
import android.app.PendingIntent
import android.content.Intent
import android.graphics.drawable.GradientDrawable
import android.media.RingtoneManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.MediaStore
import android.provider.Settings
import android.text.InputType
import android.text.format.DateFormat
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.WindowInsets
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.GridLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.window.OnBackInvokedCallback
import android.window.OnBackInvokedDispatcher
import org.json.JSONObject
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.format.TextStyle
import java.util.Date
import java.util.Locale

/** Writes a new notification, or changes a saved one. */
class EditPage : Page() {
    private lateinit var item: Item
    private lateinit var preview: FrameLayout
    private lateinit var form: LinearLayout
    private lateinit var start: Item
    private var allIcons = false
    private var sendAfterAsking = false

    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        val saved = state?.getString("item")
        start = Store.item(this, intent.getIntExtra("id", 0)) ?: Store.fresh(this)
        item = when {
            saved != null -> Json.item(JSONObject(saved))
            intent.action == Intent.ACTION_SEND -> shared(intent)
            else -> start
        }
        draw()
        if (item.title.isEmpty() && item.text.isEmpty()) { form.findViewWithTag<View>("Title")?.requestFocus(); window.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_VISIBLE or WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE) }
    }

    override fun onSaveInstanceState(out: Bundle) { super.onSaveInstanceState(out); out.putString("item", Json.write(item).toString()) }

    override fun onNewIntent(i: Intent) { super.onNewIntent(i); intent = i; start = Store.item(this, i.getIntExtra("id", 0)) ?: Store.fresh(this); item = start; draw() }

    /** Text that was shared from another app. */
    private fun shared(i: Intent): Item {
        val text = i.getCharSequenceExtra(Intent.EXTRA_TEXT)?.toString()?.trim().orEmpty()
        val title = i.getCharSequenceExtra(Intent.EXTRA_SUBJECT)?.toString()?.trim().orEmpty()
        val link = Regex("https?://\\S+").find(text)?.value.orEmpty()
        val base = Store.fresh(this).copy(title = title, text = text, link = link)
        return if (link.isEmpty() || Act.OPEN in base.acts) base else base.copy(acts = (base.acts - Act.EDIT).take(2) + Act.OPEN)
    }

    private fun edit(change: (Item) -> Item) { item = change(item); show() }

    // Leaving with changes that are not saved

    private var guarded = false
    private val ask by lazy { OnBackInvokedCallback {
        val keys = WindowInsets.Type.ime()
        if (window.decorView.rootWindowInsets?.isVisible(keys) == true) window.insetsController?.hide(keys) else leave()   // the first Back closes the keyboard
    } }

    /** Android decides beforehand what the Back gesture will do, so it needs to know whenever there is something to save. */
    private fun guard() {
        val on = item != start
        if (Build.VERSION.SDK_INT < 33 || on == guarded) return
        guarded = on
        if (on) onBackInvokedDispatcher.registerOnBackInvokedCallback(OnBackInvokedDispatcher.PRIORITY_DEFAULT, ask) else onBackInvokedDispatcher.unregisterOnBackInvokedCallback(ask)
    }

    @SuppressLint("GestureBackNavigation")
    @Deprecated("Only used before Android 13")
    override fun onBackPressed() = leave()

    override fun leave() {
        if (item == start) return finish()
        ui.sheet("Save your changes?") { d ->
            listOf(ui.line(
                ui.button("Discard", onCard = true) { d.dismiss(); finish() }.sized(0, ui.dp(52), 1f),
                ui.button("Save", true) { d.dismiss(); save() }.sized(0, ui.dp(52), 1f), gap = 10,
            ))
        }
    }

    private fun draw() {
        preview = FrameLayout(this)
        form = ui.column()
        val more = if (item.id == 0) emptyArray() else arrayOf<View>(ui.tap(R.drawable.ui_copy, "Duplicate", s.sub) { duplicate() }, ui.tap(R.drawable.ic_bin, "Delete", s.sub) { delete() })
        val page = ui.column(top(if (item.id == 0) "New notification" else "Edit notification", *more), preview.sized(b = ui.dp(12)), form)
        val foot = ui.line(
            ui.button("Save") { save() }.sized(0, ui.dp(56), 1f),
            ui.button("Schedule") { plan() }.sized(0, ui.dp(56), 1.25f),
            ui.button("Send now", true) { send() }.sized(0, ui.dp(56), 1.45f), gap = 10,
        )
        val body = scroll(page, 0)
        val root = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; addView(body.sized(FILL, 0, 1f)); addView(foot) }
        root.setOnApplyWindowInsetsListener { _, all ->
            val i = all.getInsets(WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout())
            val keys = all.getInsets(WindowInsets.Type.ime()).bottom
            foot.setPadding(i.left + ui.dp(16), ui.dp(10), i.right + ui.dp(16), maxOf(i.bottom, keys) + ui.dp(if (keys > 0) 8 else 12))
            body.setPadding(i.left, i.top, i.right, 0)
            WindowInsets.CONSUMED
        }
        setContentView(root)
        fields()
        show()
    }

    /** The picture of the finished notification at the top. */
    private fun show() {
        val ground = if (item.ground != 0) item.ground else if (s.dark) 0xFF2A2A2D.toInt() else s.card
        val ink = if (item.ink != 0) item.ink else if (item.ground != 0) Tone.on(item.ground) else s.text
        val words = if (item.checklist) Poster.checklist(item.copy(live = null)) else item.text
        val card = ui.column().apply { background = ui.round(ground, 26); setPadding(ui.dp(18), ui.dp(16), ui.dp(18), ui.dp(12)) }
        val main = ui.column(ui.text(item.title.ifBlank { "Title" }, 17, if (item.title.isBlank()) Tone.alpha(ink, .55f) else ink, 700))
        if (words.isNotEmpty() || item.title.isBlank()) main.addView(ui.text(words.ifEmpty { "Text" }, 16, if (words.isEmpty()) Tone.alpha(ink, .55f) else ink).apply { maxLines = 8 }.sized(t = ui.dp(3)))
        val chat = Poster.chat(this, item)
        val left = if (!chat) ui.logo(40) else FrameLayout(this).apply {   // the icon, with the app's logo as a small mark on its corner
            addView(ui.badge(item, 40), FrameLayout.LayoutParams(ui.dp(40), ui.dp(40)))
            addView(ui.logo(16), FrameLayout.LayoutParams(ui.dp(16), ui.dp(16), Gravity.BOTTOM or Gravity.END))
        }
        val line = LinearLayout(this).apply { addView(left.sized(ui.dp(43), ui.dp(43), r = ui.dp(12))); addView(main.sized(0, WRAP, 1f)) }
        if (!chat) (Images.load(this, item.picture) ?: Images.face(this, item, spare = false)).let { p ->
            line.addView(ImageView(this).apply { setImageBitmap(p); scaleType = ImageView.ScaleType.CENTER_CROP; background = ui.round(0, 12); outlineProvider = object : android.view.ViewOutlineProvider() { override fun getOutline(v: View, o: android.graphics.Outline) = o.setRoundRect(0, 0, v.width, v.height, ui.dp(12).toFloat()) }; clipToOutline = true }.sized(ui.dp(48), ui.dp(48), l = ui.dp(12)))
        }
        card.addView(line)
        if (item.acts.isNotEmpty()) card.addView(LinearLayout(this).apply { setPadding(ui.dp(54), ui.dp(12), 0, ui.dp(4)); item.acts.forEach { addView(ui.text(names[it]!!, 16, ink, 700).sized(WRAP, r = ui.dp(22))) } })
        val all = ui.column(card)
        if (Store.swap(this) && !chat) all.addView(ui.text("The app’s logo is on the left when a notification is pinned, coloured or has a picture.", 14, s.sub).sized(l = ui.dp(12), t = ui.dp(8), r = ui.dp(12)))
        preview.removeAllViews(); preview.addView(all, FrameLayout.LayoutParams(FILL, WRAP))
        preview.contentDescription = "Preview"
        guard()
    }

    private fun fields() {
        form.removeAllViews()
        form.addView(ui.card(
            ui.field("Title", item.title) { t -> edit { it.copy(title = t) } }.apply { tag = "Title" },
            ui.field(if (Act.TICK in item.acts) "One checklist item per line" else "Text", item.text, 2) { t -> edit { it.copy(text = t) } }, pad = 16, gap = 10,
        ))
        form.addView(icons())
        form.addView(ui.card(ui.head("Colours"),
            ui.column(ui.text("Icon", 15, s.sub), ui.swatches("Icon colour", item.tint, "Phone default") { c -> edit { it.copy(tint = c) } }, gap = 4),
            ui.column(ui.text("Text", 15, s.sub), ui.swatches("Text colour", item.ink, "Phone default") { c -> edit { it.copy(ink = c) } }, gap = 4),
            ui.column(ui.text("Background", 15, s.sub), ui.swatches("Background colour", item.ground, "Phone default") { c -> edit { it.copy(ground = c) } }, gap = 4), pad = 16))

        val count = ui.text("", 15, s.sub)
        fun counted() { count.text = "${item.acts.size} of 3 chosen" }
        counted()
        val link = FrameLayout(this)
        fun linked() {
            link.removeAllViews()
            if (Act.OPEN in item.acts) link.addView(ui.row("Open", end = ui.text(target(), 16, s.accent, 600).apply { maxWidth = ui.dp(190); maxLines = 1; ellipsize = android.text.TextUtils.TruncateAt.END }, weight = 400) { chooseTarget { linked() } }.apply { setPadding(0, 0, 0, 0) })
        }
        linked()
        form.addView(ui.card(ui.line(ui.head("Buttons").sized(0, WRAP, 1f), count), ui.chips(Act.entries.map { names[it]!! }, lit = { Act.entries[it] in item.acts }) { i ->
            val a = Act.entries[i]
            val had = Act.TICK in item.acts
            if (a !in item.acts && item.acts.size == 3) say("Android shows up to three buttons. Turn one off first")
            else edit { it.copy(acts = if (a in it.acts) it.acts - a else it.acts + a) }
            counted(); linked()
            if (had != (Act.TICK in item.acts)) form.post { fields() }
        }, link, pad = 16))

        form.addView(ui.card(ui.head("Alert"), ui.choose(listOf("Pop-up", "Sound only", "Silent"), item.alert.ordinal) { i -> edit { it.copy(alert = Alert.entries[i]) }; form.post { fields() } }, pad = 16).apply {
            if (item.alert != Alert.SILENT) {
                addView(ui.value("Sound", when (item.sound) { "" -> "Phone default"; "none" -> "None"; else -> item.soundName.ifBlank { "My sound" } }) { sound() }.apply { setPadding(0, 0, 0, 0) }.sized(t = ui.dp(6)))
                val list = listOf("None", "Short", "Long", "Double")
                addView(ui.value("Vibration", list[item.buzz.ordinal]) { ui.pick("Vibration", list, item.buzz.ordinal) { i -> edit { it.copy(buzz = Buzz.entries[i]) }; fields() } }.apply { setPadding(0, 0, 0, 0) })
            }
        })

        val timers = when (item.timer) { Timer.OFF -> "Off"; Timer.COUNTDOWN -> "Down from ${Poster.span(item.timerMinutes)}"; Timer.STOPWATCH -> "Counts up" }
        form.addView(ui.rows(*listOfNotNull(
            if (Build.VERSION.SDK_INT >= 36) ui.toggle("Pin to the Now Bar", if (item.pin && (item.ink != 0 || item.ground != 0)) "Pinned ones use the phone's own colours" else null, item.pin) { v -> edit { it.copy(pin = v) }; form.post { fields() } } else null,
            ui.toggle("Comes back if swiped away", on = item.back) { v -> edit { it.copy(back = v) } },
            ui.toggle("Show on the lock screen", on = item.lock) { v -> edit { it.copy(lock = v) } },
            ui.value("Remove by itself after", Poster.span(item.removeAfter)) { ui.minutes("Remove by itself after", listOf(0, 10, 60, 180, 720, 1440), item.removeAfter) { m -> edit { it.copy(removeAfter = m) }; fields() } },
            ui.value("Countdown or timer", timers) {
                ui.pick("Countdown or timer", listOf("Off", "Count down", "Count up"), item.timer.ordinal) { i ->
                    if (i == 1) ui.minutes("Count down from", listOf(5, 10, 25, 30, 60, 120), item.timerMinutes) { m -> edit { it.copy(timer = Timer.COUNTDOWN, timerMinutes = m) }; fields() }
                    else { edit { it.copy(timer = Timer.entries[i]) }; fields() }
                }
            },
            item.plan?.let { p -> ui.value("Schedule", if (p.on) "${MainPage.repeats(p)}, ${PlanPage.clock(this, p.time)}" else "Off") { plan() } },
        ).toTypedArray()))
    }

    private fun icons(): View {
        val all = Images.icons.keys.toList()
        val some = if (allIcons || item.icon in all.drop(11)) all else all.take(11)
        val grid = GridLayout(this).apply { columnCount = 6 }
        fun cell(view: ImageView, on: Boolean, name: String, press: () -> Unit) {
            view.scaleType = ImageView.ScaleType.CENTER_INSIDE
            view.background = ui.touch(ui.round(if (on) s.fill else s.chip, 16), 16, if (on) s.ink else s.text)
            view.setColorFilter(if (on) s.ink else s.text); view.contentDescription = name; view.isSelected = on
            view.setPadding(ui.dp(12), ui.dp(12), ui.dp(12), ui.dp(12)); view.setOnClickListener { press() }
            grid.addView(view, GridLayout.LayoutParams(GridLayout.spec(GridLayout.UNDEFINED), GridLayout.spec(GridLayout.UNDEFINED, 1f)).apply { width = 0; height = ui.dp(50); setMargins(ui.dp(3), ui.dp(3), ui.dp(3), ui.dp(3)) })
        }
        some.forEach { n -> cell(ImageView(this).apply { setImageResource(Images.icons[n]!!) }, item.icon == n, "$n icon") { edit { it.copy(icon = n) }; fields() } }
        if (some.size < all.size) cell(ImageView(this).apply { setImageResource(R.drawable.ui_plus) }, false, "More icons") { allIcons = true; fields() }
        val own = item.icon.startsWith("file:")
        return ui.card(ui.head("Icon"), grid,
            ui.value("My own icon", if (own) "Change" else "Choose image") { image(ICON) }.apply { setPadding(0, 0, 0, 0) },
            ui.value("Picture on the right", if (item.picture.isEmpty()) "Add" else "Change") {
                if (item.picture.isEmpty()) image(PICTURE)
                else ui.pick("Picture on the right", listOf("Choose another", "Remove"), -1) { if (it == 0) image(PICTURE) else { edit { x -> x.copy(picture = "") }; fields() } }
            }.apply { setPadding(0, 0, 0, 0) },
            pad = 16, gap = 8).apply {
            if (item.picture.isNotEmpty()) addView(ui.toggle("Show it large when opened", on = item.bigPicture) { v -> edit { it.copy(bigPicture = v) } }.apply { setPadding(0, 0, 0, 0) })
        }
    }

    // Choosing things from the phone

    private fun image(code: Int) {
        val pick = if (Build.VERSION.SDK_INT >= 33) Intent(MediaStore.ACTION_PICK_IMAGES) else Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("image/*")
        runCatching { startActivityForResult(pick, code) }.onFailure { say("No app here can pick images") }
    }

    private fun sound() = startActivityForResult(Intent(RingtoneManager.ACTION_RINGTONE_PICKER)
        .putExtra(RingtoneManager.EXTRA_RINGTONE_TYPE, RingtoneManager.TYPE_NOTIFICATION)
        .putExtra(RingtoneManager.EXTRA_RINGTONE_SHOW_DEFAULT, true).putExtra(RingtoneManager.EXTRA_RINGTONE_SHOW_SILENT, true)
        .putExtra(RingtoneManager.EXTRA_RINGTONE_DEFAULT_URI, Settings.System.DEFAULT_NOTIFICATION_URI)
        .putExtra(RingtoneManager.EXTRA_RINGTONE_EXISTING_URI, when (item.sound) { "" -> Settings.System.DEFAULT_NOTIFICATION_URI; "none" -> null; else -> Uri.parse(item.sound) }), SOUND)

    private fun target() = when {
        item.link.isEmpty() -> "Choose"
        item.link.startsWith("app:") -> runCatching { packageManager.getApplicationLabel(packageManager.getApplicationInfo(item.link.removePrefix("app:"), 0)).toString() }.getOrDefault("App")
        else -> item.link.removePrefix("https://")
    }

    private fun chooseTarget(done: () -> Unit) = ui.pick("Open button", listOf("A web link", "An app"), if (item.link.startsWith("app:")) 1 else if (item.link.isEmpty()) -1 else 0) { k ->
        if (k == 0) ui.sheet("Web link") { d ->
            var t = if (item.link.startsWith("app:")) "" else item.link
            listOf(ui.field("https://", t, type = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_URI) { t = it }, ui.button("Save", true) { d.dismiss(); edit { it.copy(link = t.trim()) }; done() })
        } else {
            val apps = packageManager.queryIntentActivities(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER), 0)
                .map { it.loadLabel(packageManager).toString() to it.activityInfo.packageName }.distinctBy { it.second }.sortedBy { it.first.lowercase() }
            ui.pick("Open which app?", apps.map { it.first }, apps.indexOfFirst { "app:" + it.second == item.link }) { i -> edit { it.copy(link = "app:" + apps[i].second) }; done() }
        }
    }

    @Deprecated("The simple way is enough here")
    override fun onActivityResult(code: Int, result: Int, data: Intent?) {
        if (result != RESULT_OK || data == null) return
        when (code) {
            ICON, PICTURE -> {
                val uri = data.data ?: return
                Work.run {
                    val name = runCatching { Images.add(this, uri, if (code == ICON) 192 else 1024, code == ICON) }.getOrNull()
                    runOnUiThread { if (name == null) say("That image couldn't be opened") else { edit { if (code == ICON) it.copy(icon = "file:$name") else it.copy(picture = name) }; fields() } }
                }
            }
            SOUND -> {
                @Suppress("DEPRECATION") val uri = data.getParcelableExtra<Uri>(RingtoneManager.EXTRA_RINGTONE_PICKED_URI)
                val name = uri?.let { runCatching { RingtoneManager.getRingtone(this, it).getTitle(this) }.getOrNull() }.orEmpty()
                edit { it.copy(sound = when (uri) { null -> "none"; Settings.System.DEFAULT_NOTIFICATION_URI -> ""; else -> uri.toString() }, soundName = name) }
                fields()
            }
            PLAN -> {
                val plan = data.getStringExtra("plan")?.let { Json.plan(JSONObject(it)) }
                edit { it.copy(plan = plan) }
                keep()
                val next = Store.item(this, item.id)?.due ?: 0
                say(if (next > 0) "Scheduled for ${DateFormat.format("EEE d MMM", next)}, ${DateFormat.getTimeFormat(this).format(Date(next))}" else if (plan == null) "Schedule removed" else "That time has already passed")
                if (next > 0) finish() else fields()
            }
        }
    }

    // Finishing

    private fun ready(): Boolean {
        if (item.title.isBlank() && item.text.isBlank()) { say("Write a title first"); return false }
        if (Act.OPEN in item.acts && item.link.isBlank()) { say("Choose what the Open button opens"); return false }
        return true
    }

    /** Saves the notification, and updates it if it is on screen now. */
    private fun keep() {
        val old = Store.item(this, item.id)
        val now = System.currentTimeMillis()
        // What is on screen keeps running as it was, except for the parts that were changed.
        var live = old?.live
        if (old?.text != item.text) live = live?.copy(ticks = emptySet())
        if (old?.timer != item.timer || old.timerMinutes != item.timerMinutes) live = live?.copy(timerAt = Poster.timer(item, now), over = false)
        if (old?.removeAfter != item.removeAfter) live = live?.copy(removeAt = Poster.goes(item, now))
        item = Store.put(this, item.copy(title = item.title.trim(), text = item.text.trimEnd(), live = live))
        Alarms.arm(this, item.id)
        Poster.ring(this, item)
        start = item
        if (live?.showing == true) Store.item(this, item.id)?.let { Poster.show(this, it) }
    }

    private fun save() { if (ready()) { keep(); say("Saved"); finish() } }

    private fun plan() { if (ready()) startActivityForResult(Intent(this, PlanPage::class.java).putExtra("name", item.title.ifBlank { item.text }).putExtra("plan", item.plan?.let { Json.write(it).toString() }), PLAN) }

    private fun send() {
        if (!ready()) return
        if (!Poster.allowed(this)) {
            keep()
            if (Build.VERSION.SDK_INT >= 33) { sendAfterAsking = true; requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 1) } else go(Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, packageName))
            return
        }
        keep(); Poster.send(this, item.id); finish()
    }

    override fun onRequestPermissionsResult(code: Int, names: Array<out String>, results: IntArray) {
        if (!sendAfterAsking) return
        sendAfterAsking = false
        if (Poster.allowed(this)) { Poster.send(this, item.id); finish() }
        else ui.ask("Notifications are off", "It's saved, but Android won't show it until you allow notifications.", "Open settings") { go(Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, packageName)) }
    }

    /** Turns this page into a new notification with the same contents. A schedule stays with the first one. */
    private fun duplicate() {
        item = item.copy(id = 0, plan = null, due = 0, live = null)
        start = Store.fresh(this)
        draw()
        say("This is a copy. Save or send it")
    }

    private fun delete() = ui.ask("Delete this notification?", "It will be removed from your saved list, along with its schedule.", "Delete") {
        Poster.done(this, item.id)
        Alarms.clear(this, Inbox.DUE, item.id)
        Store.remove(this, item.id)
        finish()
    }

    companion object {
        val names = mapOf(Act.EDIT to "Edit", Act.SNOOZE to "Snooze", Act.DONE to "Done", Act.COPY to "Copy text", Act.OPEN to "Open link", Act.TICK to "Tick next")
        private const val ICON = 1; private const val PICTURE = 2; private const val SOUND = 3; private const val PLAN = 4
    }
}

/** Chooses when a notification arrives. */
class PlanPage : Page() {
    private lateinit var plan: Plan
    private var old = false

    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        val given = (state?.getString("plan") ?: intent.getStringExtra("plan"))?.let { Json.plan(JSONObject(it)) }
        old = intent.getStringExtra("plan") != null
        val soon = java.time.LocalDateTime.now().plusHours(1).withMinute(0)
        plan = given?.copy(on = true) ?: Plan(soon.toLocalDate(), soon.toLocalTime().withSecond(0).withNano(0))
        if (given != null && given.repeat == Repeat.ONCE && given.next(Instant.now(), ZoneId.systemDefault()) == null) plan = plan.copy(date = if (LocalTime.now() < plan.time) LocalDate.now() else LocalDate.now().plusDays(1))
        draw()
    }

    override fun onSaveInstanceState(out: Bundle) { super.onSaveInstanceState(out); out.putString("plan", Json.write(plan).toString()) }
    override fun onResume() { super.onResume(); draw() }

    private var arrive: LinearLayout? = null
    private var body: ScrollView? = null
    private fun edit(redraw: Boolean = false, change: (Plan) -> Plan) { plan = change(plan); if (redraw) draw() else tell() }

    private fun draw() {
        val at = body?.scrollY ?: 0
        val page = ui.column(top("Schedule “${intent.getStringExtra("name").orEmpty().lineSequence().first().take(40)}”"))
        val hour24 = DateFormat.is24HourFormat(this)
        val hours = ui.wheel("Hour", 0, 23, plan.time.hour, { if (hour24) "%02d".format(it) else "${(it + 11) % 12 + 1} ${if (it < 12) "am" else "pm"}" }) { h -> edit { it.copy(time = it.time.withHour(h)) } }
        val minutes = ui.wheel("Minute", 0, 59, plan.time.minute, { "%02d".format(it) }) { m -> edit { it.copy(time = it.time.withMinute(m)) } }
        page.addView(ui.card(
            LinearLayout(this).apply { gravity = Gravity.CENTER; addView(hours.sized(ui.dp(if (hour24) 100 else 140), ui.dp(180))); addView(ui.text(":", 34, weight = 600).sized(WRAP, l = ui.dp(6), r = ui.dp(6))); addView(minutes.sized(ui.dp(100), ui.dp(180))) },
            ui.value(if (plan.repeat == Repeat.ONCE) "Date" else "Starts", date(plan.date)) { day(plan.date) { d -> edit(true) { it.copy(date = d) } } }.apply { setPadding(0, 0, 0, 0) }, pad = 10, gap = 4,
        ))

        val kinds = listOf("Once", "Daily", "Weekdays", "Weekly", "Monthly", "Every…")
        val repeat = ui.card(ui.head("Repeat"), ui.chips(kinds, lit = { Repeat.entries[it] == plan.repeat }) { i ->
            edit(true) { p -> p.copy(repeat = Repeat.entries[i], days = if (Repeat.entries[i] == Repeat.WEEKLY && p.days.isEmpty()) setOf(p.date.dayOfWeek) else p.days) }
        }, pad = 16)
        val lit = when (plan.repeat) { Repeat.DAILY -> DayOfWeek.entries.toSet(); Repeat.WEEKDAYS -> DayOfWeek.entries.filter { it.value <= 5 }.toSet(); Repeat.WEEKLY -> plan.days; else -> null }
        if (lit != null) repeat.addView(LinearLayout(this).apply {
            val first = java.time.temporal.WeekFields.of(Locale.getDefault()).firstDayOfWeek
            (0L..6L).map { first.plus(it) }.forEachIndexed { k, d ->
                val on = d in lit
                addView(Press(this@PlanPage).apply {
                    text = d.getDisplayName(TextStyle.NARROW, Locale.ENGLISH); textSize = 15f; typeface = ui.face(700); gravity = Gravity.CENTER; setTextColor(if (on) s.ink else s.text)
                    background = ui.touch(ui.round(if (on) s.fill else s.chip, 23), 23, if (on) s.ink else s.text); isSelected = on
                    contentDescription = d.getDisplayName(TextStyle.FULL, Locale.ENGLISH)
                    setOnClickListener { edit(true) { it.copy(repeat = Repeat.WEEKLY, days = if (on) lit - d else lit + d) } }
                }.sized(0, ui.dp(46), 1f, l = if (k > 0) ui.dp(5) else 0))
            }
        }.sized(t = ui.dp(12)))
        if (plan.repeat == Repeat.EVERY) {
            val limits = mapOf(Step.MINUTES to 5..720, Step.HOURS to 1..72, Step.DAYS to 1..365)
            fun fit(n: Int, step: Step) = n.coerceIn(limits[step]!!)
            repeat.addView(ui.line(
                ui.small("−", color = s.text) { edit(true) { it.copy(every = fit(it.every - if (it.step == Step.MINUTES) 5 else 1, it.step)) } }.apply { contentDescription = "Less" },
                ui.text("${plan.every}", 22, weight = 700).apply { gravity = Gravity.CENTER; minWidth = ui.dp(56) },
                ui.small("+", color = s.text) { edit(true) { it.copy(every = fit(it.every + if (it.step == Step.MINUTES) 5 else 1, it.step)) } }.apply { contentDescription = "More" }, gap = 8,
            ).apply { gravity = Gravity.CENTER }.sized(t = ui.dp(12)))
            repeat.addView(ui.choose(listOf("Minutes", "Hours", "Days"), plan.step.ordinal) { i -> edit(true) { it.copy(step = Step.entries[i], every = if (Step.entries[i] == Step.MINUTES) 30 else fit(it.every, Step.entries[i])) } }.sized(t = ui.dp(12)))
        }
        if (plan.repeat != Repeat.ONCE) repeat.addView(ui.value("Ends", plan.until?.let(::date) ?: "Never") {
            ui.pick("Ends", listOf("Never", "On a date"), if (plan.until == null) 0 else 1) { i -> if (i == 0) edit(true) { it.copy(until = null) } else day(plan.until ?: plan.date.plusMonths(1)) { d -> edit(true) { it.copy(until = d) } } }
        }.apply { setPadding(0, 0, 0, 0) }.sized(t = ui.dp(4)))
        page.addView(repeat)

        val next = ui.card(ui.head("It will arrive"), pad = 16, gap = 8)
        arrive = next
        page.addView(next)
        if (!Alarms.exact(this)) page.addView(ui.rows(ui.next("This could arrive late", "Tap to allow exact alarms, so it arrives on the minute") {
            go(Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM, Uri.parse("package:$packageName")), Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$packageName")))
        }))
        val foot = ui.line(*listOfNotNull(
            if (old) ui.button("Remove") { finish(null) }.sized(0, ui.dp(56), 1f) else null,
            ui.button("Save schedule", true) { finish(plan) }.sized(0, ui.dp(56), 2f),
        ).toTypedArray(), gap = 10)
        val scroll = scroll(page, 0)
        val root = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; addView(scroll.sized(FILL, 0, 1f)); addView(foot) }
        root.setOnApplyWindowInsetsListener { _, all ->
            val i = all.getInsets(WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout())
            foot.setPadding(i.left + ui.dp(16), ui.dp(10), i.right + ui.dp(16), i.bottom + ui.dp(12))
            scroll.setPadding(i.left, i.top, i.right, 0)
            WindowInsets.CONSUMED
        }
        body = scroll
        setContentView(root)
        tell()
        if (at > 0) scroll.post { scroll.scrollTo(0, at) }
    }

    private fun times() = plan.upcoming(Instant.now(), ZoneId.systemDefault(), 3)

    private fun tell() {
        val box = arrive ?: return
        while (box.childCount > 1) box.removeViewAt(1)
        val list = times().map { val t = it.toEpochMilli(); "${DateFormat.format("EEE d MMM", t)}, ${DateFormat.getTimeFormat(this).format(Date(t))}" }
        (list.ifEmpty { listOf(if (plan.repeat == Repeat.WEEKLY && plan.days.isEmpty()) "Pick at least one day" else "Never. That time has already passed") }).forEach { box.addView(ui.text(it, 17).sized(t = ui.dp(8))) }
    }

    private fun date(d: LocalDate) = DateFormat.format("EEE d MMM yyyy", Date.from(d.atTime(12, 0).atZone(ZoneId.systemDefault()).toInstant())).toString()

    private fun day(now: LocalDate, done: (LocalDate) -> Unit) = DatePickerDialog(
        this, if (s.dark) android.R.style.Theme_DeviceDefault_Dialog_Alert else android.R.style.Theme_DeviceDefault_Light_Dialog_Alert,
        { _, y, m, d -> done(LocalDate.of(y, m + 1, d)) }, now.year, now.monthValue - 1, now.dayOfMonth,
    ).show()

    private fun finish(p: Plan?) {
        if (p != null && times().isEmpty()) { say("Choose a time that hasn't passed"); return }
        setResult(RESULT_OK, Intent().putExtra("plan", p?.let { Json.write(it).toString() }))
        finish()
    }

    companion object {
        fun clock(c: android.content.Context, t: LocalTime): String = DateFormat.getTimeFormat(c).format(Date.from(LocalDate.now().atTime(t).atZone(ZoneId.systemDefault()).toInstant()))
    }
}
