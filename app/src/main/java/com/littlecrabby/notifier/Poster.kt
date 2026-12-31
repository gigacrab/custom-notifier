package com.littlecrabby.notifier

import android.app.AlarmManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Person
import android.app.RemoteInput
import android.content.BroadcastReceiver
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.pm.ShortcutInfo
import android.content.pm.ShortcutManager
import android.graphics.Bitmap
import android.graphics.drawable.Icon
import android.media.AudioAttributes
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.service.quicksettings.TileService
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.format.DateFormat
import android.text.style.StrikethroughSpan
import android.util.TypedValue
import android.view.View
import android.widget.RemoteViews
import java.time.Duration
import java.time.Instant
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZonedDateTime
import java.util.Date

/** Which buttons a notification shows: its own, or the ones for editing or snoozing it. */
enum class Mode { NORMAL, EDIT, SNOOZE }

/** Puts notifications on screen, and takes them away. */
object Poster {
    private fun manager(c: Context) = c.getSystemService(NotificationManager::class.java)

    fun allowed(c: Context) = manager(c).areNotificationsEnabled()

    /** Android asks whether this app may show notifications as soon as there is a category for them. */
    fun prepare(c: Context) { channel(c, Store.fresh(c)) }

    fun canPin(c: Context) = Build.VERSION.SDK_INT >= 36 && runCatching { manager(c).canPostPromotedNotifications() }.getOrDefault(false)

    private fun pinned(c: Context, item: Item) = item.pin && canPin(c)

    /** Whether the icon stands where the app's logo would be. Only a pinned notification has to show the logo there. */
    fun swapped(c: Context, item: Item) = Store.swap(c) && !pinned(c, item)

    /**
     * Whether the app draws the whole card itself. Android's own layouts take no colours, and the one with the
     * icon on the left, which is meant for chats, has no room for a picture.
     */
    fun drawn(c: Context, item: Item) = !pinned(c, item) && (item.ink != 0 || item.ground != 0 || Store.swap(c) && item.picture.isNotEmpty())

    /** The tag of the notification that stands for a group, see [standIn]. */
    private const val GROUP = "group"

    /** Whether it needs a group of its own, to stay out of Android's stacks. Those leave chats alone, and pinned notifications too. */
    private fun alone(c: Context, item: Item) = !pinned(c, item) && (drawn(c, item) || !swapped(c, item))

    /** Takes it off the screen, along with the notification that stands for its group. */
    private fun hide(c: Context, id: Int) = manager(c).run { cancel(GROUP, id); cancel(id) }

    /** Sends the notification now, with its sound. */
    fun send(c: Context, id: Int) {
        val now = System.currentTimeMillis()
        val item = Store.change(c, id) {
            it.copy(live = Live(now, removeAt = goes(it, now), timerAt = timer(it, now)))
        } ?: return
        manager(c).cancel(id)
        forget(c, id)
        show(c, item, quiet = false)
        ring(c, item)
    }

    /** When it should remove itself, and the time that its timer runs to or from. 0 for neither. */
    fun goes(item: Item, now: Long) = if (item.removeAfter > 0) now + item.removeAfter * 60_000L else 0
    fun timer(item: Item, now: Long) = when (item.timer) { Timer.COUNTDOWN -> now + item.timerMinutes * 60_000L; Timer.STOPWATCH -> now; Timer.OFF -> 0 }

    /** Its snooze is over: shows it again, with its sound. */
    fun wake(c: Context, id: Int) {
        val now = System.currentTimeMillis()
        Store.change(c, id) { it.copy(live = it.live?.copy(snoozedUntil = 0, over = it.live.over || it.live.timerAt in 1..now)) }?.let { show(c, it, quiet = false, again = true) }
    }

    /** Its countdown is over: says so, with its sound. */
    fun timeUp(c: Context, id: Int) { Store.change(c, id) { it.copy(live = it.live?.copy(over = true)) }?.let { show(c, it, quiet = false, again = true) } }

    /** Deletes it, along with its schedule. */
    fun delete(c: Context, id: Int) { done(c, id); Alarms.clear(c, Inbox.DUE, id); Store.remove(c, id) }

    /** Takes it off the screen for good. */
    fun done(c: Context, id: Int) {
        Store.change(c, id) { it.copy(live = null) }
        hide(c, id)
        runCatching { c.getSystemService(ShortcutManager::class.java).removeLongLivedShortcuts(listOf("item_$id")) }
        forget(c, id)
    }

    /** Cancels what was planned for the last time it was on screen: the end of a snooze or of a countdown. */
    private fun forget(c: Context, id: Int) {
        Alarms.clear(c, Inbox.TIME_UP, id)
        Alarms.clear(c, Inbox.WAKE, id)
    }

    /** Plans the end of a snooze and the end of a countdown. */
    fun ring(c: Context, item: Item) {
        val live = item.live ?: return
        if (!live.showing) Alarms.set(c, live.snoozedUntil, Inbox.WAKE, item.id)
        if (item.timer == Timer.COUNTDOWN && live.timerAt > 0 && !live.over) Alarms.set(c, live.timerAt, Inbox.TIME_UP, item.id) else Alarms.clear(c, Inbox.TIME_UP, item.id)
    }

    fun snooze(c: Context, id: Int, until: Long) {
        Store.change(c, id) { it.copy(live = (it.live ?: Live(System.currentTimeMillis())).copy(snoozedUntil = until)) } ?: return
        hide(c, id)
        Alarms.set(c, until, Inbox.WAKE, id)
    }

    /** Android needs a moment to list a new notification as shown. Posting it again in that moment would cut off its sound. */
    private val times = java.util.concurrent.ConcurrentHashMap<Int, Long>()
    private fun fresh(id: Int): Boolean = times[id]?.let { SystemClock.elapsedRealtime() - it < 10_000 } ?: false

    /**
     * Shows it once more in a moment, unless something else happens to it first. After words were typed in the
     * bar, Android 17 adds them to the old notification as a reply, and that can land on top of a quick update.
     */
    fun repeat(c: Context, id: Int, after: () -> Unit) {
        val last = times[id]
        Handler(Looper.getMainLooper()).postDelayed({ if (times[id] == last) Store.item(c, id)?.let { show(c, it) }; after() }, 1500)
    }

    /** Puts back everything that should be on screen, without a sound. Used after a restart, and whenever the app is opened. */
    fun restore(c: Context) {
        val now = System.currentTimeMillis()
        val all = manager(c).activeNotifications
        val shown = all.filter { it.tag == null }.map { it.id }.toSet()
        val grouped = all.filter { it.tag == GROUP }.map { it.id }.toSet()
        for (item in Store.items(c)) {
            val live = item.live ?: continue
            when {
                live.removeAt in 1..now -> Store.change(c, item.id) { it.copy(live = null) }
                live.showing && (item.id !in shown || alone(c, item) && item.id !in grouped) && !fresh(item.id) -> show(c, item, quiet = true)
            }
        }
    }

    fun show(c: Context, item: Item, mode: Mode = Mode.NORMAL, quiet: Boolean = true, again: Boolean = false) {
        if (!allowed(c)) return
        val live = item.live ?: return
        val now = System.currentTimeMillis()
        val title = item.title.ifBlank { item.text.substringBefore('\n') }.ifBlank { "Notification" }
        val body: CharSequence = when {
            item.checklist -> checklist(item)
            item.title.isBlank() -> item.text.substringAfter('\n', "")
            else -> item.text
        }
        val short: CharSequence = if (item.checklist) progress(item) else body.toString().substringBefore('\n')
        // Android shows no text boxes in a pinned notification, so it is not pinned while it is edited.
        val pinned = pinned(c, item) && mode != Mode.EDIT
        val drawn = drawn(c, item) && mode != Mode.EDIT   // Android's own layouts have the text boxes for editing
        // Android 17's own notification bar crashes when one text box is used a second time. So there, a notification
        // has a plain layout while it is edited, which makes Android build a new text box for every edit.
        val renew = mode == Mode.EDIT && Build.VERSION.SDK_INT >= 37

        val b = Notification.Builder(c, channel(c, item))
            .setSmallIcon(Images.icon(c, item.icon))
            .setColor(Images.tone(c, item))
            .setContentTitle(title).setContentText(short)
            .setStyle(if (renew) null else Notification.BigTextStyle().bigText(body))
            .setContentIntent(edit(c, item.id))
            .setDeleteIntent(Inbox.of(c, Inbox.GONE, item.id))
            .setVisibility(if (item.lock) Notification.VISIBILITY_PUBLIC else Notification.VISIBILITY_SECRET)
            .setOngoing(item.pin || item.back)
            .setOnlyAlertOnce(!again)
            .setShowWhen(true).setWhen(live.since)
            .setLocalOnly(false)
        val here = manager(c).activeNotifications.filter { it.id == item.id }
        val posted = here.firstOrNull { it.tag == null }?.notification
        val leader = here.firstOrNull { it.tag == GROUP }?.notification
        val alone = alone(c, item)
        // In a group where only the leader may make a sound, this one stays quiet. One that is already on screen keeps the group it has, so it does not fold shut.
        if (alone) b.setGroup("item_${item.id}").setGroupAlertBehavior(if (quiet) Notification.GROUP_ALERT_SUMMARY else Notification.GROUP_ALERT_CHILDREN)
        else if (quiet && (posted == null || posted.group != null)) b.setGroup("quiet_${item.id}").setGroupAlertBehavior(Notification.GROUP_ALERT_SUMMARY)
        if (live.removeAt > 0) b.setTimeoutAfter((live.removeAt - now).coerceAtLeast(1000))

        val over = item.timer == Timer.COUNTDOWN && live.timerAt in 1..now
        if (item.timer == Timer.STOPWATCH && live.timerAt > 0) b.setUsesChronometer(true).setWhen(live.timerAt)
        if (item.timer == Timer.COUNTDOWN && live.timerAt > 0) {
            if (live.timerAt > now) b.setUsesChronometer(true).setChronometerCountDown(true).setWhen(live.timerAt)
            else b.setSubText("Time is up").setWhen(live.timerAt)
        }

        val buttons = when (mode) {
            Mode.NORMAL -> item.acts.mapNotNull { button(c, item, it) }
            Mode.EDIT -> listOf(typed(c, item.id, Inbox.SET_TEXT, "Text", item.text), typed(c, item.id, Inbox.SET_TITLE, "Title", item.title), action(c, "Cancel", Inbox.of(c, Inbox.BACK, item.id)))
            Mode.SNOOZE -> snoozes(c).map { (name, minutes) -> action(c, name, Inbox.of(c, Inbox.SNOOZE_FOR, item.id, minutes)) }
        }
        buttons.forEach(b::addAction)

        val lines = listOfNotNull(if (over) "Time is up" else null, if (item.checklist) short else null, body.ifEmpty { null })
        if (drawn) {
            b.setStyle(null).setContentText(SpannableStringBuilder().also { all -> lines.forEach { if (all.isNotEmpty()) all.append('\n'); all.append(it) } })   // for a watch, which shows no cards of its own
            val face = if (Store.swap(c)) Icon.createWithAdaptiveBitmap(Images.face(c, item)) else null
            val picture = Images.load(c, item.picture)
            b.setCustomContentView(card(c, item, title, lines, buttons, face, picture, Fold.SHUT))
            b.setCustomBigContentView(card(c, item, title, lines, buttons, face, picture, Fold.OPEN))
            b.setCustomHeadsUpContentView(card(c, item, title, lines, buttons, face, picture, Fold.POPUP))
        } else if (!renew && swapped(c, item) && talk(c, b, item, title, lines, live.since)) {
            // The icon is on the left.
        } else Images.load(c, item.picture).let { picture ->
            b.setLargeIcon(Icon.createWithBitmap(picture?.let { Images.fit(it, 256) } ?: Images.face(c, item, spare = false)))
            if (item.bigPicture && picture != null && !pinned && !renew) b.setStyle(Notification.BigPictureStyle().bigPicture(picture).bigLargeIcon(null as Icon?).setSummaryText(body))
        }

        if (pinned) {
            b.addExtras(Bundle().apply { putBoolean("android.requestPromotedOngoing", true) })
            if (Build.VERSION.SDK_INT >= 36 && item.timer != Timer.COUNTDOWN) b.setShortCriticalText(brief(title))
        }
        times[item.id] = SystemClock.elapsedRealtime()
        if (leader != null && !alone) manager(c).cancel(GROUP, item.id)
        manager(c).notify(item.id, b.build())
        if (alone) standIn(c, item, title, short, lines, leader)
    }

    /**
     * From an app's second notification on, Android folds them all into one grey stack, unless each has a group of its
     * own. A group needs a notification that stands for all of it. As long as there is just one other in the group,
     * Android shows only that other one. This one never makes a sound.
     * From the sixth group on, Android would make a stack all the same, but only if both in a group are of one kind.
     * So this one is silent when the other may make a sound, and a chat when the other is silent.
     */
    private fun standIn(c: Context, item: Item, title: String, short: CharSequence, lines: List<CharSequence>, old: Notification?) {
        val live = item.live ?: return
        val like = listOf(title, short, item.icon, item.lock, item.pin || item.back, item.alert, live.removeAt).joinToString("|")
        if (old?.extras?.getString("like") == like) return
        val b = Notification.Builder(c, channel(c, item.copy(alert = Alert.SILENT)))
            .setSmallIcon(Images.icon(c, item.icon)).setColor(Images.tone(c, item))
            .setContentTitle(title).setContentText(short)
            .setContentIntent(edit(c, item.id))
            .setVisibility(if (item.lock) Notification.VISIBILITY_PUBLIC else Notification.VISIBILITY_SECRET)
            .setOngoing(item.pin || item.back)
            .setShowWhen(true).setWhen(live.since)
            .setGroup("item_${item.id}").setGroupSummary(true).setGroupAlertBehavior(Notification.GROUP_ALERT_CHILDREN)
            .setLocalOnly(true)
            .addExtras(Bundle().apply { putString("like", like) })
        if (live.removeAt > 0) b.setTimeoutAfter((live.removeAt - System.currentTimeMillis()).coerceAtLeast(1000))
        if (item.alert == Alert.SILENT) talk(c, b, item, title, lines, live.since)
        manager(c).notify(GROUP, item.id, b.build())
    }

    /** Turns it into a chat with one message, from somebody whose name is the title and whose picture is the icon. */
    private fun talk(c: Context, b: Notification.Builder, item: Item, title: String, lines: List<CharSequence>, at: Long): Boolean = runCatching {
        val words = SpannableStringBuilder()
        lines.forEach { if (words.isNotEmpty()) words.append('\n'); words.append(it) }
        // Folded, only the first line shows, and Android cuts its end off when more lines follow. These spaces are there to be cut instead of letters.
        words.indexOf('\n').let { if (it > 0) words.insert(it, "\u00A0\u00A0\u00A0") }
        val key = "item_${item.id}"
        val face = Icon.createWithAdaptiveBitmap(Images.face(c, item))
        val from = Person.Builder().setKey(key).setName(title).setIcon(face).build()
        c.getSystemService(ShortcutManager::class.java).pushDynamicShortcut(
            ShortcutInfo.Builder(c, key).setShortLabel(title.take(60)).setLongLived(true).setPerson(from).setIcon(face)
                .setIntent(Intent(c, EditPage::class.java).setAction(Intent.ACTION_VIEW).setData(Uri.parse("item:${item.id}")).putExtra("id", item.id)).build(),
        )
        b.setShortcutId(key).setStyle(Notification.MessagingStyle(Person.Builder().setName("Me").build()).addMessage(words, at, from))
    }.onFailure { android.util.Log.w("Notifier", it) }.isSuccess

    /** As many whole words as fit in the small label in the status bar. */
    fun brief(title: String): String = if (title.length <= 10) title else title.take(11).substringBeforeLast(' ', "").trim().ifEmpty { title.take(10) }

    /** "30 min", "1 hour", and the evening, or tomorrow morning when it is already late. */
    private fun snoozes(c: Context): List<Pair<String, Int>> {
        val now = ZonedDateTime.now()
        val evening = now.with(LocalTime.of(20, 0))
        val late = Duration.between(now, evening).toMinutes() < 90
        val then = if (late) now.plusDays(if (now.hour < 5) 0 else 1).with(LocalTime.of(8, 0)) else evening
        val first = Store.snooze(c)
        val second = if (first == 60) 180 else 60
        return listOf(span(first) to first, span(second) to second, (if (late) "Morning" else "Tonight") to Duration.between(now, then).toMinutes().toInt() + 1)
    }

    fun span(minutes: Int): String = when {
        minutes == 0 -> "Never"
        minutes % 1440 == 0 -> if (minutes == 1440) "1 day" else "${minutes / 1440} days"
        minutes % 60 == 0 -> if (minutes == 60) "1 hour" else "${minutes / 60} hours"
        minutes > 60 -> "${minutes / 60} h ${minutes % 60} min"
        else -> "$minutes min"
    }

    private fun button(c: Context, item: Item, act: Act): Notification.Action? = when (act) {
        Act.EDIT -> action(c, "Edit", Inbox.of(c, Inbox.EDIT, item.id))
        Act.SNOOZE -> action(c, "Snooze", Inbox.of(c, Inbox.SNOOZE, item.id))
        Act.DONE -> action(c, "Done", Inbox.of(c, Inbox.DONE, item.id))
        Act.COPY -> action(c, "Copy text", Inbox.of(c, Inbox.COPY, item.id))
        Act.TICK -> if (item.lines.isEmpty() || (item.live?.ticks?.size ?: 0) >= item.lines.size) null else action(c, "Tick next", Inbox.of(c, Inbox.TICK, item.id))
        Act.OPEN -> target(c, item.link)?.let { go ->
            action(c, "Open", PendingIntent.getActivity(c, item.id, go, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE))
        }
    }

    /** What the Open button starts. */
    fun target(c: Context, link: String): Intent? = when {
        link.isBlank() -> null
        link.startsWith("app:") -> c.packageManager.getLaunchIntentForPackage(link.removePrefix("app:"))
        else -> Intent(Intent.ACTION_VIEW, Uri.parse(if (Regex("^[a-zA-Z][a-zA-Z0-9+.-]*:").containsMatchIn(link)) link else "https://$link")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    }

    private fun action(c: Context, name: String, go: PendingIntent) = Notification.Action.Builder(Icon.createWithResource(c, R.drawable.mark), name, go).build()

    /** A button that opens a text box inside the notification, offering the current words as a starting point. */
    private fun typed(c: Context, id: Int, what: String, name: String, now: String): Notification.Action {
        val input = RemoteInput.Builder("words").setLabel(now.replace('\n', ' ').ifBlank { "New ${name.lowercase()}" })
        if (now.isNotBlank()) input.setChoices(arrayOf(now)).setEditChoicesBeforeSending(RemoteInput.EDIT_CHOICES_BEFORE_SENDING_ENABLED)
        return Notification.Action.Builder(Icon.createWithResource(c, R.drawable.mark), name, Inbox.of(c, what, id, typed = true))
            .addRemoteInput(input.build()).setAllowGeneratedReplies(false).build()
    }

    fun edit(c: Context, id: Int): PendingIntent = PendingIntent.getActivity(
        c, id, Intent(c, EditPage::class.java).setData(Uri.parse("item:$id")).putExtra("id", id).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
    )

    fun checklist(item: Item): CharSequence {
        val out = SpannableStringBuilder()
        item.lines.forEachIndexed { i, line ->
            if (i > 0) out.append('\n')
            val done = i in (item.live?.ticks ?: emptySet())
            val from = out.length
            out.append(if (done) "☑  " else "☐  ").append(line)
            if (done) out.setSpan(StrikethroughSpan(), from + 3, out.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        }
        return out
    }

    private fun progress(item: Item): String {
        val ticks = item.live?.ticks ?: emptySet()
        val next = item.lines.indices.firstOrNull { it !in ticks }?.let { item.lines[it] }
        return "${ticks.size} of ${item.lines.size}" + if (next == null) ", all done" else ". Next: $next"
    }

    /** The three sizes of a notification: one line, everything, and the one that pops up. */
    private enum class Fold { SHUT, OPEN, POPUP }

    /**
     * A notification from edge to edge, in its own colours. Android only shows it like this for apps that say
     * they are made for Android 11 or older. In newer ones it would squeeze the colour into a box inside its own card.
     * Without a [face] of its own, the app's logo stands on the left.
     */
    private fun card(c: Context, item: Item, title: CharSequence, lines: List<CharSequence>, buttons: List<Notification.Action>, face: Icon?, picture: Bitmap?, fold: Fold): RemoteViews {
        val v = RemoteViews(c.packageName, R.layout.card)
        val live = item.live!!
        val now = System.currentTimeMillis()
        fun see(id: Int, on: Boolean) = v.setViewVisibility(id, if (on) View.VISIBLE else View.GONE)
        fun round(id: Int, radius: Float) = v.setViewOutlinePreferredRadius(id, radius, TypedValue.COMPLEX_UNIT_DIP)
        val ink = if (item.ink != 0) item.ink else if (item.ground != 0) Tone.on(item.ground) else 0   // 0 leaves the phone's own colours
        if (item.ground != 0) for (id in listOf(R.id.card, R.id.fill)) v.setInt(id, "setBackgroundColor", item.ground)

        val logo = Icon.createWithResource(c, R.mipmap.launcher)
        v.setImageViewIcon(R.id.face, face ?: logo)
        if (face != null) v.setImageViewIcon(R.id.badge, logo) else see(R.id.badge, false)

        v.setTextViewText(R.id.title, title)
        val words = SpannableStringBuilder()
        if (fold == Fold.SHUT) lines.firstOrNull()?.let { line -> words.append(line.subSequence(0, line.indexOf('\n').let { if (it < 0) line.length else it })) }
        else lines.forEach { if (words.isNotEmpty()) words.append('\n'); words.append(it) }
        v.setTextViewText(R.id.text, words)
        v.setInt(R.id.text, "setMaxLines", when (fold) { Fold.SHUT -> 1; Fold.OPEN -> 14; Fold.POPUP -> 2 })
        see(R.id.text, words.isNotEmpty())

        val runs = live.timerAt > 0 && (item.timer == Timer.STOPWATCH || item.timer == Timer.COUNTDOWN && live.timerAt > now)
        see(R.id.time, !runs); see(R.id.timer, runs)
        v.setTextViewText(R.id.time, DateFormat.getTimeFormat(c).format(Date(live.since)))
        if (runs) { v.setChronometer(R.id.timer, SystemClock.elapsedRealtime() + live.timerAt - now, null, true); v.setChronometerCountDown(R.id.timer, item.timer == Timer.COUNTDOWN) }

        val large = fold == Fold.OPEN && item.bigPicture && picture != null
        val thumb = if (large) null else picture?.let { Images.middle(it, 1, 176) } ?: if (face != null) null else Images.face(c, item, spare = false)
        if (thumb != null) { see(R.id.thumb, true); v.setImageViewBitmap(R.id.thumb, thumb); round(R.id.thumb, 11f) }
        if (large) { see(R.id.picture, true); v.setImageViewBitmap(R.id.picture, Images.middle(picture, 2, 900)); round(R.id.picture, 16f) }

        if (fold != Fold.SHUT && buttons.isNotEmpty()) {
            see(R.id.buttons, true)
            listOf(R.id.button1, R.id.button2, R.id.button3).zip(buttons).forEach { (id, button) ->
                see(id, true); round(id, 20f)
                v.setTextViewText(id, button.title); v.setOnClickPendingIntent(id, button.actionIntent)
                if (ink != 0) { v.setTextColor(id, ink); v.setInt(id, "setBackgroundColor", Tone.alpha(ink, .14f)) }
            }
        }
        if (ink != 0) { for (id in listOf(R.id.title, R.id.text, R.id.timer)) v.setTextColor(id, ink); v.setTextColor(R.id.time, Tone.alpha(ink, .78f)) }
        return v
    }

    /**
     * Android ties sound, vibration and pop-ups to a "category" instead of to each notification.
     * So there is one category for each combination that is in use, made when it is first needed.
     */
    private fun channel(c: Context, item: Item): String {
        val sound = if (item.alert == Alert.SILENT) "none" else item.sound
        val buzz = if (item.alert == Alert.SILENT) Buzz.OFF else item.buzz
        val id = "v2_${item.alert}_${buzz}_${if (sound.isEmpty()) "default" else if (sound == "none") "none" else Integer.toHexString(sound.hashCode())}"
        val m = manager(c)
        if (m.getNotificationChannel(id) != null) return id
        val name = buildList {
            add(when (item.alert) { Alert.POPUP -> "Pop-up"; Alert.SOUND -> "Sound only"; Alert.SILENT -> "Silent" })
            if (item.alert != Alert.SILENT) {
                add(when (sound) { "" -> "phone sound"; "none" -> "no sound"; else -> item.soundName.ifBlank { "own sound" } })
                add(when (buzz) { Buzz.OFF -> "no vibration"; Buzz.SHORT -> "short vibration"; Buzz.LONG -> "long vibration"; Buzz.DOUBLE -> "double vibration" })
            }
        }.joinToString(", ")
        val channel = NotificationChannel(id, name, when (item.alert) { Alert.POPUP -> NotificationManager.IMPORTANCE_HIGH; Alert.SOUND -> NotificationManager.IMPORTANCE_DEFAULT; Alert.SILENT -> NotificationManager.IMPORTANCE_LOW })
        if (sound == "none") channel.setSound(null, null)
        else if (sound.isNotEmpty()) channel.setSound(Uri.parse(sound), AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_NOTIFICATION).setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build())
        channel.enableVibration(buzz != Buzz.OFF)
        if (buzz != Buzz.OFF) channel.vibrationPattern = when (buzz) { Buzz.LONG -> longArrayOf(0, 900); Buzz.DOUBLE -> longArrayOf(0, 200, 150, 200); else -> longArrayOf(0, 220) }
        channel.lockscreenVisibility = Notification.VISIBILITY_PUBLIC
        m.createNotificationChannel(channel)
        return id
    }
}

/** Planned times, handed to Android's alarm clock. */
object Alarms {
    private const val TWIN = -1

    /**
     * An app that says it is made for Android 11 may set exact alarms without asking. If a phone refuses all the
     * same, it may hold an alarm back for up to an hour. So then there is a second one with the shortest wait
     * Android allows, ten minutes. The first of the two to come does the work.
     */
    fun set(c: Context, at: Long, what: String, id: Int) {
        val m = c.getSystemService(AlarmManager::class.java)
        clear(c, what, id)
        if (m.canScheduleExactAlarms()) return m.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, Inbox.of(c, what, id))
        m.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, Inbox.of(c, what, id))
        m.setWindow(AlarmManager.RTC_WAKEUP, at, 600_000, Inbox.of(c, what, id, TWIN))
    }

    fun clear(c: Context, what: String, id: Int) = c.getSystemService(AlarmManager::class.java).run { cancel(Inbox.of(c, what, id)); cancel(Inbox.of(c, what, id, TWIN)) }

    /** Plans the next time for one notification, or cancels it when there is none. */
    fun arm(c: Context, id: Int, after: Instant = Instant.now()): Long {
        val plan = Store.item(c, id)?.plan
        val next = plan?.takeIf { it.on }?.next(after, ZoneId.systemDefault())?.toEpochMilli() ?: 0
        Store.change(c, id) { it.copy(due = next, plan = if (next == 0L && it.plan?.on == true) it.plan.copy(on = false) else it.plan) }
        if (next > 0) set(c, next, Inbox.DUE, id) else clear(c, Inbox.DUE, id)
        return next
    }

    /**
     * Does everything whose time has come: schedules, and the ends of snoozes and countdowns. Alarms lead
     * here, and so does the widget's timer, because Android can hold an alarm back. Whichever is first
     * does the work, and leaves nothing for the next. A schedule from longer than [back] ago is skipped.
     */
    @Synchronized fun catchUp(c: Context, back: Long = Long.MAX_VALUE) {
        val now = System.currentTimeMillis() + 500
        val from = maxOf(1, now - back)
        for (item in Store.items(c)) {
            val live = item.live
            if (item.plan?.on == true && item.due in from..now) { Poster.send(c, item.id); arm(c, item.id, Instant.ofEpochMilli(maxOf(now, item.due))) }
            else if (live == null) continue
            else if (!live.showing) { if (live.snoozedUntil <= now) Poster.wake(c, item.id) }
            else if (item.timer == Timer.COUNTDOWN && live.timerAt in 1..now && !live.over) Poster.timeUp(c, item.id)
        }
    }

    /**
     * After a restart, or when the clock or the time zone changed. With [late], a time that passed while the
     * phone was off is sent now, once. After a clock change only the last few minutes count as missed.
     */
    fun armAll(c: Context, late: Boolean) {
        if (late) catchUp(c) else catchUp(c, back = 600_000)
        for (item in Store.items(c)) { Poster.ring(c, item); if (item.plan?.on == true) arm(c, item.id) }
    }
}

/** Receives button presses, planned times and widget taps. */
class Inbox : BroadcastReceiver() {
    override fun onReceive(c: Context, i: Intent) {
        val id = i.getIntExtra("id", 0)
        when (i.action) {
            TAP -> later { Notes.check(c, intArrayOf(id), tapped = true); Watch.arm(c) }
            LOOK -> later { Alarms.catchUp(c); Notes.check(c); Watch.arm(c) }
            DUE, WAKE, TIME_UP -> Alarms.catchUp(c)
            EDIT -> show(c, id, Mode.EDIT)
            SNOOZE -> show(c, id, Mode.SNOOZE)
            BACK -> show(c, id, Mode.NORMAL)
            SNOOZE_FOR -> Poster.snooze(c, id, System.currentTimeMillis() + i.getIntExtra("minutes", 30) * 60_000L)
            DONE -> Poster.done(c, id)
            COPY -> Store.item(c, id)?.let { c.getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText(it.title, it.text.ifBlank { it.title })) }
            TICK -> Store.change(c, id) { item ->
                val ticks = item.live?.ticks ?: emptySet()
                val next = item.lines.indices.firstOrNull { it !in ticks }
                if (next == null) item else item.copy(live = (item.live ?: Live(System.currentTimeMillis())).copy(ticks = ticks + next))
            }?.let { Poster.show(c, it) }
            SET_TITLE, SET_TEXT -> {
                val words = RemoteInput.getResultsFromIntent(i)?.getCharSequence("words")?.toString()?.trim()
                if (!words.isNullOrEmpty()) Store.change(c, id) { if (i.action == SET_TITLE) it.copy(title = words) else it.copy(text = words, live = it.live?.copy(ticks = emptySet())) }
                show(c, id, Mode.NORMAL)
                val pending = goAsync()
                Poster.repeat(c, id) { pending.finish() }
            }
            GONE -> {
                val item = Store.item(c, id) ?: return
                val live = item.live ?: return
                val expired = live.removeAt > 0 && System.currentTimeMillis() >= live.removeAt - 1500
                if (item.back && !expired && live.showing) Poster.show(c, item) else if (live.showing) Poster.done(c, id)
            }
        }
    }

    private fun show(c: Context, id: Int, mode: Mode) { Store.item(c, id)?.let { Poster.show(c, it, mode) } }

    private fun later(job: () -> Unit) {
        val pending = goAsync()
        Work.run { try { job() } finally { pending.finish() } }
    }

    companion object {
        const val TAP = "tap"; const val LOOK = "look"; const val DUE = "due"; const val WAKE = "wake"; const val TIME_UP = "time_up"
        const val EDIT = "edit"; const val SNOOZE = "snooze"; const val BACK = "back"; const val SNOOZE_FOR = "snooze_for"; const val DONE = "done"
        const val COPY = "copy"; const val TICK = "tick"; const val SET_TITLE = "set_title"; const val SET_TEXT = "set_text"; const val GONE = "gone"

        /** Each notification and button gets an address of its own, so one can never act on another. */
        fun of(c: Context, what: String, id: Int, minutes: Int = 0, typed: Boolean = false): PendingIntent = PendingIntent.getBroadcast(
            c, 0, Intent(c, Inbox::class.java).setAction(what).setData(Uri.parse("item:$id/$minutes")).putExtra("id", id).putExtra("minutes", minutes),
            PendingIntent.FLAG_UPDATE_CURRENT or if (typed) PendingIntent.FLAG_MUTABLE else PendingIntent.FLAG_IMMUTABLE,
        )

        fun widget(c: Context, id: Int): PendingIntent = PendingIntent.getBroadcast(
            c, 0, Intent(c, Inbox::class.java).setAction(TAP).setData(Uri.parse("widget:$id")).putExtra("id", id), PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

        fun look(c: Context): PendingIntent = PendingIntent.getBroadcast(c, 0, Intent(c, Inbox::class.java).setAction(LOOK), PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
    }
}

/** Hears from Android after a restart, an app update or a clock change. */
class Wake : BroadcastReceiver() {
    override fun onReceive(c: Context, i: Intent) {
        val pending = goAsync()
        Work.run {
            try {
                when (i.action) {
                    Intent.ACTION_BOOT_COMPLETED, Intent.ACTION_MY_PACKAGE_REPLACED -> {
                        Alarms.armAll(c, late = true)
                        Poster.restore(c)
                        Notes.check(c, redraw = true)
                        Watch.arm(c)
                    }
                    Intent.ACTION_TIMEZONE_CHANGED, Intent.ACTION_TIME_CHANGED -> Alarms.armAll(c, late = false)
                }
            } finally { pending.finish() }
        }
    }
}

/** The "New notification" button in the Quick Settings panel. */
class NewTile : TileService() {
    override fun onStartListening() { qsTile?.apply { state = android.service.quicksettings.Tile.STATE_INACTIVE; updateTile() } }

    @Suppress("DEPRECATION", "StartActivityAndCollapseDeprecated")
    override fun onClick() {
        val go = Intent(this, EditPage::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
        if (Build.VERSION.SDK_INT >= 34) startActivityAndCollapse(PendingIntent.getActivity(this, 0, go, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE))
        else startActivityAndCollapse(go)
    }
}
