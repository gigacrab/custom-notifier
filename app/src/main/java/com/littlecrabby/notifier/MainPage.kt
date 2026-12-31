package com.littlecrabby.notifier

import android.annotation.SuppressLint
import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.content.Intent
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.PowerManager
import android.provider.DocumentsContract
import android.provider.Settings
import android.text.format.DateFormat
import android.text.format.DateUtils
import android.view.Gravity
import android.view.View
import android.view.WindowInsets
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.window.OnBackInvokedCallback
import android.window.OnBackInvokedDispatcher
import java.time.DayOfWeek
import java.time.format.TextStyle
import java.util.Date
import java.util.Locale

/** The app's front page: notifications, widgets and settings. */
class MainPage : Page() {
    private var tab = 0
    private var find: String? = null
    private var list: ScrollView? = null
    private var drawn: List<Item> = emptyList()
    private var picked: Set<Int>? = null   // the notifications that are selected, or null when nothing is being selected

    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        tab = state?.getInt("tab") ?: 0
        if (!Store.asked(this)) { Store.set(this, "asked", true); window.decorView.postDelayed({ Poster.prepare(applicationContext) }, 500) }
    }

    /** Android forgets an app's plans and notifications when the app is force-stopped, so opening it puts them right. */
    override fun onStart() {
        super.onStart()
        Work.run {
            Alarms.armAll(applicationContext, late = true); Poster.restore(applicationContext); Watch.arm(applicationContext); Notes.check(applicationContext); Images.tidy(applicationContext)
            runOnUiThread { if (!isDestroyed && (tab == 1 || Store.items(this) != drawn)) draw() }
        }
    }

    override fun onSaveInstanceState(out: Bundle) { super.onSaveInstanceState(out); out.putInt("tab", tab) }
    override fun onResume() { super.onResume(); draw() }

    /** The notification bar can change things while this page stays open underneath. */
    override fun onWindowFocusChanged(has: Boolean) { super.onWindowFocusChanged(has); if (has && tab == 0 && Store.items(this) != drawn) draw() }

    private fun open(t: Int) { tab = t; find = null; list = null; draw() }

    // Selecting several notifications

    private val stop by lazy { OnBackInvokedCallback { select(null) } }

    private fun select(now: Set<Int>?) {
        if (Build.VERSION.SDK_INT >= 33 && (now == null) != (picked == null)) {
            if (now != null) onBackInvokedDispatcher.registerOnBackInvokedCallback(OnBackInvokedDispatcher.PRIORITY_DEFAULT, stop) else onBackInvokedDispatcher.unregisterOnBackInvokedCallback(stop)
        }
        picked = now
        draw()
    }

    @SuppressLint("GestureBackNavigation")
    @Deprecated("Only used before Android 13")
    override fun onBackPressed() { if (picked != null) select(null) else @Suppress("DEPRECATION") super.onBackPressed() }

    /** What can be done with the selected ones. Only what makes sense for them is offered. */
    private fun actions(): View {
        val all = Store.items(this).filter { it.id in picked.orEmpty() }
        val planned = all.filter { it.plan != null }
        val on = planned.any { it.plan!!.on }
        fun each(said: String, items: List<Item> = all, job: (Item) -> Unit) { items.forEach(job); select(null); say(said.replace("#", if (items.size == 1) "1 notification" else "${items.size} notifications")) }
        val list = listOfNotNull(
            Triple("Send", R.drawable.ui_send) { if (Poster.allowed(this)) each("Sent #") { Poster.send(this, it.id) } else allow() },
            if (all.any { it.live != null }) Triple("Done", R.drawable.ic_tick) { each("Took down #", all.filter { it.live != null }) { Poster.done(this, it.id) } } else null,
            if (planned.isEmpty()) null else Triple(if (on) "Pause" else "Resume", if (on) R.drawable.ui_pause else R.drawable.ic_clock) {
                each(if (on) "Paused #" else "Resumed #", planned) { Store.change(this, it.id) { x -> x.copy(plan = x.plan?.copy(on = !on)) }; Alarms.arm(this, it.id) }
            },
            Triple("Copy", R.drawable.ui_copy) { each("Copied #", all.reversed()) { Store.put(this, it.copy(id = 0, live = null, plan = null, due = 0)) } },
            Triple("Delete", R.drawable.ic_bin) {
                ui.ask(if (all.size == 1) "Delete this notification?" else "Delete ${all.size} notifications?", "They will be removed from your saved list, along with their schedules.", "Delete") { each("Deleted #") { Poster.delete(this, it.id) } }
            },
        )
        return bar(list.map { (name, pic, press) -> cell(name, pic, false) { if (all.isEmpty()) say("Nothing is selected") else press() } }).apply { alpha = if (all.isEmpty()) .45f else 1f }
    }

    private fun draw() {
        val at = list?.scrollY ?: 0
        drawn = Store.items(this)
        val content = when (tab) { 0 -> notifications(); 1 -> widgets(); else -> settings() }
        val page = scroll(content, if (tab == 0) 176 else 108, fade = 80)
        list = page
        val root = FrameLayout(this)
        root.addView(page)
        val over = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; gravity = Gravity.END; clipChildren = false; clipToPadding = false }
        if (tab == 0 && picked == null) over.addView(ui.line(ui.icon(R.drawable.ui_plus, s.ink, 24), ui.text("New", 17, s.ink, 700), gap = 6).apply {
            setPadding(ui.dp(20), 0, ui.dp(26), 0); background = ui.touch(ui.round(s.fill, 30), 30, s.ink); elevation = ui.dp(4).toFloat()
            contentDescription = "New notification"; setOnClickListener { startActivity(Intent(this@MainPage, EditPage::class.java)) }
        }.sized(WRAP, ui.dp(60), b = ui.dp(14)))
        over.addView(if (picked != null) actions() else tabs())
        root.addView(over, FrameLayout.LayoutParams(FILL, WRAP, Gravity.BOTTOM))
        over.setOnApplyWindowInsetsListener { v, i -> val b = i.getInsets(WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout()); v.setPadding(b.left + ui.dp(16), 0, b.right + ui.dp(16), b.bottom + ui.dp(14)); i }
        if (tab == 0 && picked != null) root.addView(stay(page), FrameLayout.LayoutParams(FILL, WRAP, Gravity.TOP))
        page.startAt(at)
        setContentView(root)
    }

    /** A low bar that takes over when the big title, with the number of selected ones, scrolls out of sight. */
    private fun stay(page: ScrollView) = FrameLayout(this).apply {
        addView(count(small = true))
        background = GradientDrawable().apply { orientation = GradientDrawable.Orientation.TOP_BOTTOM; setColors(intArrayOf(s.bg, s.bg, Tone.alpha(s.bg, 0f)), floatArrayOf(0f, .84f, 1f)) }
        visibility = View.INVISIBLE; isClickable = true
        setOnApplyWindowInsetsListener { v, i -> val b = i.getInsets(WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout()); v.setPadding(b.left + ui.dp(16), b.top + ui.dp(4), b.right + ui.dp(16), ui.dp(14)); i }
        page.setOnScrollChangeListener { _, _, y, _, _ -> alpha = ((y - ui.dp(30)) / ui.dp(22).toFloat()).coerceIn(0f, 1f); visibility = if (alpha > 0) View.VISIBLE else View.INVISIBLE }
    }

    private fun tabs() = bar(listOf("Notifications" to R.drawable.ic_bell, "Widgets" to R.drawable.ui_notes, "Settings" to R.drawable.ui_tune).mapIndexed { i, (name, pic) -> cell(name, pic, i == tab) { if (i != tab) open(i) } })

    /** The floating bar at the bottom. */
    private fun bar(cells: List<View>) = LinearLayout(this).apply {
        background = ui.round(if (s.dark) Tone.mix(s.card, 0xFFFFFFFF.toInt(), .05f) else s.card, 36); elevation = ui.dp(4).toFloat()
        setPadding(ui.dp(6), ui.dp(6), ui.dp(6), ui.dp(6))
        cells.forEach { addView(it.sized(0, ui.dp(60), 1f)) }
        sized(FILL)
    }

    private fun cell(name: String, pic: Int, on: Boolean, press: () -> Unit) = ui.column(ui.icon(pic, if (on) s.accent else s.text, 22).sized(ui.dp(22), ui.dp(22)), ui.text(name, 13, if (on) s.accent else s.text, if (on) 700 else 600).sized(WRAP, t = ui.dp(4))).apply {
        gravity = Gravity.CENTER; background = ui.touch(if (on) ui.round(s.chip, 30) else null, 30); isSelected = on
        contentDescription = name; setOnClickListener { press() }
    }

    // Notifications

    /** All notifications, or the ones that match the search. */
    private fun matches(): List<Item> { val f = find; return Store.items(this).filter { f.isNullOrBlank() || it.title.contains(f, true) || it.text.contains(f, true) } }

    private fun head(words: String, vararg end: View) = ui.line(ui.title(words).sized(0, WRAP, 1f, l = ui.dp(12), t = ui.dp(36), b = ui.dp(14)), *end).apply { gravity = Gravity.TOP }

    /** How many are selected, with a way to select all or none, and one to stop. */
    private fun count(small: Boolean): View {
        val all = matches()
        val some = picked.orEmpty()
        val whole = some.size == all.size && all.isNotEmpty()
        val words = if (some.isEmpty()) "Select" else "${some.size} selected"
        val every = ui.line(ui.check(whole, 22), ui.text("All", 16, weight = 600), gap = 8).apply { setPadding(ui.dp(12), 0, ui.dp(12), 0); background = ui.touch(null, 24); contentDescription = if (whole) "Select none" else "Select all"; setOnClickListener { select(if (whole) emptySet() else all.map { it.id }.toSet()) } }
        val stop = ui.tap(R.drawable.ui_close, "Stop selecting") { select(null) }
        val drop = if (small) 0 else ui.dp(32)
        val ends = arrayOf(every.sized(WRAP, ui.dp(48), t = drop), stop.sized(ui.dp(48), ui.dp(48), t = drop))
        return if (small) ui.line(ui.text(words, 21, weight = 700).sized(0, WRAP, 1f, l = ui.dp(12)), *ends) else head(words, *ends)
    }

    private fun notifications(): View {
        val all = matches()
        if (picked != null) return ui.column(count(small = false)).also { fill(it, all) }
        val page = ui.column(head("Notifications", ui.tap(R.drawable.ui_find, "Search") { find = if (find == null) "" else null; draw() }.sized(ui.dp(48), ui.dp(48), t = ui.dp(32))))
        if (find != null) page.addView(ui.field("Search", find!!) { find = it; page.post { refill(page) } }.apply { tag = "find"; requestFocus() }.sized(b = ui.dp(4)))
        fill(page, all)
        return page
    }

    /** Shows the search results without losing the keyboard. */
    private fun refill(page: LinearLayout) {
        while (page.childCount > 2) page.removeViewAt(2)
        if (find != null) fill(page, matches())
    }

    private fun fill(page: LinearLayout, all: List<Item>) {
        if (!Poster.allowed(this)) page.addView(ui.rows(ui.next("Notifications are turned off", "Tap to allow them, so this app can show them") { allow() }))
        val live = all.filter { it.live != null }
        val planned = all.filter { it.plan?.on == true }.sortedBy { it.due }
        val saved = all.filter { it.plan?.on != true && it.live == null }
        val some = picked
        /** One row. Holding it starts selecting, and from then on a tap adds or removes it. */
        fun row(i: Item, below: CharSequence?, end: View, start: View) = if (some == null) ui.row(name(i), below, end, start, 600) { edit(i.id) }.apply { setOnLongClickListener { select(setOf(i.id)); true } }
            else ui.row(name(i), below, ui.check(i.id in some), start, 600) { select(if (i.id in some) some - i.id else some + i.id) }.apply { isSelected = i.id in some; stateDescription = if (i.id in some) "Selected" else "Not selected" }
        if (live.isNotEmpty()) {
            page.addView(ui.section("Showing now"))
            page.addView(ui.rows(*live.map { i ->
                val l = i.live!!
                val state = if (!l.showing) "Snoozed until ${clock(l.snoozedUntil)}" else if (i.pin && Poster.canPin(this)) "Pinned to the Now Bar" else "Since ${clock(l.since)}"
                row(i, state, ui.small("Done", color = s.text) { Poster.done(this, i.id); draw() }, ui.badge(i))
            }.toTypedArray()))
        }
        if (planned.isNotEmpty()) {
            page.addView(ui.section("Upcoming"))
            page.addView(ui.rows(*planned.map { i ->
                val time = ui.column(ui.text(clock(i.due), 19, s.accent, 700), ui.text(day(i.due), 14, s.sub).sized(t = ui.dp(3))).sized(ui.dp(82))
                row(i, repeats(i.plan!!), ui.switch(true) { Store.change(this, i.id) { x -> x.copy(plan = x.plan?.copy(on = false)) }; Alarms.arm(this, i.id); draw(); say("Schedule turned off") }.apply { contentDescription = "Schedule for ${name(i)}" }, time)
            }.toTypedArray()))
        }
        if (saved.isNotEmpty()) {
            page.addView(ui.section("Saved"))
            page.addView(ui.rows(*saved.map { i ->
                val below = when { i.plan != null -> "Schedule off"; i.title.isBlank() -> ""; else -> i.text.replace('\n', ' ') }
                row(i, below, ui.small("Send", true) { send(i.id) }, ui.badge(i))
            }.toTypedArray()))
        }
        if (all.isEmpty()) page.addView(ui.card(ui.head(if (find.isNullOrBlank()) "Nothing here yet" else "No matches"), ui.text(if (find.isNullOrBlank()) "Tap New to write a notification to yourself. Everything you write is kept here, so you can send it again." else "Try fewer letters.", 16, s.sub), gap = 8).apply { (layoutParams as LinearLayout.LayoutParams).topMargin = ui.dp(12) })
    }

    private fun name(i: Item) = i.title.ifBlank { i.text.substringBefore('\n') }.ifBlank { "Untitled" }
    private fun edit(id: Int) = startActivity(Intent(this, EditPage::class.java).putExtra("id", id))
    private fun send(id: Int) { if (Poster.allowed(this)) { Poster.send(this, id); draw() } else allow() }

    private fun allow() = go(Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, packageName))

    private fun clock(t: Long): String = DateFormat.getTimeFormat(this).format(Date(t))
    private fun day(t: Long): String = when {
        DateUtils.isToday(t) -> "Today"
        DateUtils.isToday(t - DateUtils.DAY_IN_MILLIS) -> "Tomorrow"
        t - System.currentTimeMillis() < 6 * DateUtils.DAY_IN_MILLIS -> DateFormat.format("EEE", t).toString()
        else -> DateFormat.format("d MMM", t).toString()
    }

    // Widgets

    private fun widgets(): View {
        val page = ui.column(ui.title("Widgets"))
        val ids = Notes.widgets(this)
        if (ids.isNotEmpty()) page.addView(ui.rows(*ids.map { id ->
            val f = Store.face(this, id)
            ui.next(if (f.uri.isEmpty()) "No note yet" else Notes.title(f.name), Notes.about(this, id, f).ifEmpty { "Tap to choose one" }) { startActivity(Intent(this, WidgetPage::class.java).putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, id)) }
        }.toTypedArray()))
        else page.addView(ui.card(ui.head("Put a note on your home screen"), ui.text("Pick any Markdown file on this phone, such as your Obsidian to-do list. Each widget has its own note, colours and size.", 16, s.sub), gap = 8))
        page.addView(ui.button("Add a widget", true) {
            val m = AppWidgetManager.getInstance(this)
            if (!m.isRequestPinAppWidgetSupported || !m.requestPinAppWidget(ComponentName(this, NoteWidget::class.java), null, null)) say("Hold an empty spot on your home screen, then choose Widgets")
        }.sized(FILL, ui.dp(56)))
        if (ids.isNotEmpty()) page.addView(ui.text("Tap a widget to refresh it. Hold it and choose Settings to change how it looks.", 15, s.sub).sized(l = ui.dp(12), t = ui.dp(16), r = ui.dp(12)))
        return page
    }

    // Settings

    private fun settings(): View {
        fun again() { dress(); draw() }
        val page = ui.column(ui.title("Settings"))
        page.addView(ui.card(
            ui.head("Theme"),
            ui.text("Background", 15, s.sub),
            ui.choose(Skin.grounds, Skin.grounds.indexOf(Store.ground(this))) { Store.set(this, "ground", Skin.grounds[it]); again() },
            ui.text("Accent", 15, s.sub),
            ui.choose(Skin.accents, Skin.accents.indexOf(Store.accent(this))) { i ->
                if (i == 3) ui.colour("Accent colour", Store.custom(this)) { Store.set(this, "custom", it); Store.set(this, "accent", "Custom"); again() }.setOnCancelListener { draw() }
                else { Store.set(this, "accent", Skin.accents[i]); again() }
            },
        ))

        page.addView(ui.section("Permissions"))
        val me = Uri.parse("package:$packageName")
        val allowed = Poster.allowed(this)
        val free = getSystemService(PowerManager::class.java).isIgnoringBatteryOptimizations(packageName)
        page.addView(ui.rows(
            permission("Notifications", "Needed to show anything at all", if (allowed) "Allowed" else "Off") { allow() },
            if (Build.VERSION.SDK_INT >= 36) permission("Now Bar", "Lets you pin one to the lock screen", if (Poster.canPin(this)) "On" else "Off") { go(Intent("android.settings.APP_NOTIFICATION_PROMOTION_SETTINGS").putExtra(Settings.EXTRA_APP_PACKAGE, packageName), Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, packageName)) }
            else ui.row("Now Bar", "Needs Android 16", ui.text("Not here", 15, s.sub, 600)),
            ui.row("Run at startup", "Brings everything back after a restart", ui.text("Automatic", 15, s.sub, 600)),
            permission("Battery", if (free) "Android won't put the app to sleep" else "Choose Unrestricted so updates aren't delayed", if (free) "Unrestricted" else "Change") {
                steps("Keep updates on time", listOf("Tap Open settings", "Tap Battery", "Choose Unrestricted"), Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, me))
            },
        ))

        page.addView(ui.card(ui.line(ui.icon(R.drawable.ui_shield, s.accent, 26), ui.column(ui.text("This app can’t go online", 17, weight = 600), ui.text("It never asks for internet access, so Android blocks it. It can only open the notes you pick.", 15, s.sub).sized(t = ui.dp(5))).sized(0, WRAP, 1f), gap = 14)))

        val notes = contentResolver.persistedUriPermissions
        page.addView(ui.rows(
            ui.next("Notes it can read", if (notes.isEmpty()) "None yet" else "${notes.size} ${if (notes.size == 1) "note" else "notes"}. View or remove access") { access() },
            ui.toggle("My icon instead of the app’s logo", "Works like the profile pictures of chat apps", Store.swap(this)) { on ->
                Store.set(this, "swap", on); Store.items(this).filter { it.live?.showing == true }.forEach { Poster.show(this, it) }
            },
            ui.next("Show full text on the lock screen", "Samsung shows small icons by default") {
                steps("Show full text on the lock screen", listOf("Tap Open settings", "Tap Lock screen notifications", "Choose Cards"), Intent("android.settings.NOTIFICATION_SETTINGS"))
            },
        ))

        page.addView(ui.section("New notifications start with"))
        val acts = Store.acts(this)
        val alerts = listOf("Pop-up", "Sound only", "Silent")
        page.addView(ui.rows(
            ui.value("Buttons", acts.joinToString { EditPage.names[it]!! }.ifEmpty { "None" }) {
                ui.sheet("Buttons to start with") { d ->
                    var now = acts
                    listOf(ui.chips(Act.entries.map { EditPage.names[it]!! }, lit = { Act.entries[it] in now }) { i -> val a = Act.entries[i]; now = if (a in now) now - a else if (now.size < 3) now + a else now },
                        ui.button("Save", true) { Store.set(this, "acts", now.joinToString(",") { it.name }); d.dismiss(); draw() })
                }
            },
            ui.value("When swiped", if (Store.back(this)) "Comes back" else "Goes away") { ui.pick("When swiped", listOf("Goes away", "Comes back"), if (Store.back(this)) 1 else 0) { Store.set(this, "back", it == 1); draw() } },
            ui.value("Alert", alerts[Store.alert(this).ordinal]) { ui.pick("Alert", alerts, Store.alert(this).ordinal) { Store.set(this, "alert", Alert.entries[it].name); draw() } },
            ui.value("Snooze for", Poster.span(Store.snooze(this))) { ui.minutes("Snooze for", listOf(10, 15, 30, 60, 120), Store.snooze(this)) { Store.set(this, "snooze", it); draw() } },
        ))

        page.addView(ui.section("Backup"))
        page.addView(ui.line(
            ui.button("Export") { startActivityForResult(Intent(Intent.ACTION_CREATE_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("application/json").putExtra(Intent.EXTRA_TITLE, "custom-notifier-backup.json").putExtra(DocumentsContract.EXTRA_INITIAL_URI, downloads), EXPORT) }.sized(0, ui.dp(56), 1f),
            ui.button("Import") { startActivityForResult(Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("*/*").putExtra(DocumentsContract.EXTRA_INITIAL_URI, downloads), IMPORT) }.sized(0, ui.dp(56), 1f), gap = 10,
        ))
        page.addView(ui.text("Your notifications stay on this phone. Export a file to keep a copy or move them.", 15, s.sub).sized(l = ui.dp(12), t = ui.dp(12), r = ui.dp(12), b = ui.dp(20)))
        page.addView(ui.rows(ui.next("About Custom Notifier", "What it does and how to use it") { about() }))
        return page
    }

    private fun about() = ui.sheet("Custom Notifier " + packageManager.getPackageInfo(packageName, 0).versionName) { d ->
        fun part(title: String, words: String) = ui.column(ui.text(title, 17, weight = 700), ui.text(words, 16, s.sub).sized(t = ui.dp(4)))
        listOf(
            ui.text("Send notifications to yourself, now or later, and keep your notes on your home screen.", 16),
            part("Notifications", "Tap New to write one. Save keeps it for later, and Schedule sends it when you choose. Hold one in the list to select several. When one is on screen, pull it down to see all of it."),
            part("Widgets", "Hold an empty spot on your home screen, choose Widgets and add a note. Tap the note to refresh it. Hold it to change its style or open it in Obsidian."),
            part("Privacy", "Everything stays on your phone, and the app can’t go online."),
            ui.button("Close", onCard = true) { d.dismiss() },
        )
    }

    private fun permission(name: String, why: String, state: String, press: () -> Unit) = ui.row(name, why, ui.small(state) { press() }.apply { contentDescription = "$name: $state. Change" }, weight = 600)

    /** Shows what to tap, then opens the phone's settings. */
    private fun steps(title: String, list: List<String>, open: Intent) = ui.sheet(title) { d ->
        listOf(
            ui.column(*list.mapIndexed { i, t -> ui.line(ui.text("${i + 1}", 16, s.accent, 700).sized(ui.dp(26)), ui.text(t, 17).sized(0, WRAP, 1f)) }.toTypedArray(), gap = 12),
            ui.button("Open settings", true) { d.dismiss(); go(open, Intent(Settings.ACTION_SETTINGS)) },
        )
    }

    private fun access() {
        val list = contentResolver.persistedUriPermissions.map { it.uri }
        if (list.isEmpty()) { say("Add a widget to choose a note"); return }
        ui.sheet("Notes it can read") { d ->
            listOf(ui.column(*list.map { uri ->
                val path = Notes.path(this, uri.toString()) ?: uri.lastPathSegment ?: uri.toString()
                ui.row(path.substringAfterLast('/'), path.substringBeforeLast('/', ""), ui.small("Remove", color = s.text) {
                    contentResolver.releasePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION); d.dismiss(); Work.run { Notes.check(this) }; draw()
                }).apply { setPadding(0, ui.dp(8), 0, ui.dp(8)) }
            }.toTypedArray()), ui.text("A widget keeps the last copy it read until you pick the note again.", 15, s.sub))
        }
    }

    @Deprecated("The simple way is enough here")
    override fun onActivityResult(code: Int, result: Int, data: Intent?) {
        val uri = data?.data ?: return
        if (result != RESULT_OK) return
        runCatching {
            if (code == EXPORT) { contentResolver.openOutputStream(uri, "wt")!!.use { it.write(Store.export(this).toByteArray()) }; say("Backup saved") }
            else { val n = Store.import(this, contentResolver.openInputStream(uri)!!.use { String(it.readBytes()) }); Alarms.armAll(this, late = false); say("Added $n ${if (n == 1) "notification" else "notifications"}"); draw() }
        }.onFailure { say(if (code == EXPORT) "Couldn't save the backup" else "That file isn't a backup from this app") }
    }

    companion object {
        private const val EXPORT = 2
        private const val IMPORT = 3
        private val downloads = DocumentsContract.buildDocumentUri("com.android.externalstorage.documents", "primary:Download")

        fun repeats(p: Plan): String = when (p.repeat) {
            Repeat.ONCE -> "Once"
            Repeat.DAILY -> "Every day"
            Repeat.WEEKDAYS -> "Weekdays"
            Repeat.WEEKLY -> if (p.days.size == 1) "Every " + p.days.first().getDisplayName(TextStyle.FULL, Locale.ENGLISH) else DayOfWeek.entries.filter { it in p.days }.joinToString { it.getDisplayName(TextStyle.SHORT, Locale.ENGLISH) }
            Repeat.MONTHLY -> "Every month"
            Repeat.EVERY -> "Every " + (if (p.every == 1) "" else "${p.every} ") + when (p.step) { Step.MINUTES -> "minute"; Step.HOURS -> "hour"; Step.DAYS -> "day" } + if (p.every == 1) "" else "s"
        }
    }
}
