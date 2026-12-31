package com.littlecrabby.notifier

import org.json.JSONArray
import org.json.JSONObject
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalTime

/** Buttons that a notification can carry. Android shows up to three. */
enum class Act { EDIT, SNOOZE, DONE, COPY, OPEN, TICK }

enum class Alert { POPUP, SOUND, SILENT }

enum class Buzz { OFF, SHORT, LONG, DOUBLE }

enum class Timer { OFF, COUNTDOWN, STOPWATCH }

/** What is on screen right now for a notification that has been sent. */
data class Live(
    val since: Long,
    val ticks: Set<Int> = emptySet(),
    /** Above zero while the notification is hidden by Snooze. */
    val snoozedUntil: Long = 0,
    /** Above zero when it should remove itself. */
    val removeAt: Long = 0,
    /** When a countdown ends, or when a stopwatch began. */
    val timerAt: Long = 0,
    /** Whether the end of the countdown has been announced. */
    val over: Boolean = false,
) {
    val showing get() = snoozedUntil == 0L
}

data class Item(
    val id: Int = 0,
    val title: String = "",
    val text: String = "",
    /** Name of a built-in icon, or "file:" and the name of a saved image. */
    val icon: String = "bell",
    /** Name of a saved image, or empty. */
    val picture: String = "",
    val bigPicture: Boolean = false,
    /** Colours of the icon, the text and the background, with 0 for the app's accent or the phone's own. */
    val tint: Int = 0,
    val ink: Int = 0,
    val ground: Int = 0,
    val acts: List<Act> = listOf(Act.EDIT, Act.SNOOZE, Act.DONE),
    /** A web address, or "app:" and a package name. */
    val link: String = "",
    val alert: Alert = Alert.POPUP,
    /** Empty for the phone's own sound, "none", or a sound's address. */
    val sound: String = "",
    val soundName: String = "",
    val buzz: Buzz = Buzz.SHORT,
    val pin: Boolean = false,
    val back: Boolean = false,
    val lock: Boolean = true,
    /** Minutes, or 0 for never. */
    val removeAfter: Int = 0,
    val timer: Timer = Timer.OFF,
    val timerMinutes: Int = 30,
    val plan: Plan? = null,
    /** The next planned time that was handed to Android, or 0. */
    val due: Long = 0,
    val live: Live? = null,
) {
    /** The lines of a checklist, when the notification has a "Tick next" button. */
    val lines: List<String> get() = text.split('\n').map { it.trim().removePrefix("- [ ]").removePrefix("- ").trim() }.filter { it.isNotEmpty() }
    val checklist get() = Act.TICK in acts && lines.isNotEmpty()
}

/** How one widget looks, and which note it shows. */
data class Face(
    val uri: String = "",
    val name: String = "",
    val showTitle: Boolean = true,
    val showTime: Boolean = true,
    val showDone: Boolean = true,
    val shadow: Boolean = true,
    val text: Int = 0xFFFFFFFF.toInt(),
    val head: Int = 0xFFFFC178.toInt(),
    val ground: Int = 0xFF000000.toInt(),
    /** 0 is solid and 100 is fully transparent. */
    val clear: Int = 100,
    val font: String = "",
    val size: Int = 16,
    /** Line spacing in percent. */
    val lead: Int = 130,
    /** 0 left, 1 centre, 2 right. */
    val align: Int = 0,
    val radius: Int = 26,
    /** The space between the note and each edge. */
    val top: Int = 14,
    val right: Int = 14,
    val bottom: Int = 14,
    val left: Int = 14,
    /** The colour of links, or 0 to match the headings. */
    val link: Int = 0,
    /** The colour of done tasks, or 0 for faded text. */
    val done: Int = 0,
) {
    val even get() = top == right && right == bottom && bottom == left

    /** This look for another widget, which keeps its own note. */
    fun on(other: Face) = copy(uri = other.uri, name = other.name)

    companion object {
        val SIZE = 4..120
        val LEAD = 60..400
        val RADIUS = 0..100
        val MARGIN = 0..150
    }
}

object Json {
    fun write(p: Plan): JSONObject = JSONObject()
        .put("date", p.date.toString()).put("time", p.time.toString()).put("repeat", p.repeat.name)
        .put("days", JSONArray(p.days.map { it.value }.sorted())).put("every", p.every).put("step", p.step.name)
        .put("until", p.until?.toString() ?: "").put("on", p.on)

    fun plan(o: JSONObject): Plan? = runCatching {
        Plan(
            LocalDate.parse(o.getString("date")), LocalTime.parse(o.getString("time")), pick(o, "repeat", Repeat.ONCE),
            o.optJSONArray("days")?.let { a -> (0 until a.length()).map { DayOfWeek.of(a.getInt(it)) }.toSet() } ?: emptySet(),
            o.optInt("every", 4), pick(o, "step", Step.HOURS), o.optString("until").takeIf { it.isNotEmpty() }?.let(LocalDate::parse), o.optBoolean("on", true),
        )
    }.getOrNull()

    fun write(i: Item): JSONObject = JSONObject()
        .put("id", i.id).put("title", i.title).put("text", i.text).put("icon", i.icon).put("picture", i.picture).put("bigPicture", i.bigPicture)
        .put("tint", i.tint).put("ink", i.ink).put("ground", i.ground).put("acts", JSONArray(i.acts.map { it.name })).put("link", i.link)
        .put("alert", i.alert.name).put("sound", i.sound).put("soundName", i.soundName).put("buzz", i.buzz.name)
        .put("pin", i.pin).put("back", i.back).put("lock", i.lock).put("removeAfter", i.removeAfter)
        .put("timer", i.timer.name).put("timerMinutes", i.timerMinutes).put("due", i.due)
        .apply {
            i.plan?.let { put("plan", write(it)) }
            i.live?.let { put("live", JSONObject().put("since", it.since).put("ticks", JSONArray(it.ticks.sorted())).put("snoozedUntil", it.snoozedUntil).put("removeAt", it.removeAt).put("timerAt", it.timerAt).put("over", it.over)) }
        }

    fun item(o: JSONObject): Item {
        val d = Item()
        val live = o.optJSONObject("live")
        return Item(
            o.optInt("id"), o.optString("title"), o.optString("text"), o.optString("icon", d.icon), o.optString("picture"), o.optBoolean("bigPicture"),
            o.optInt("tint"), o.optInt("ink"), o.optInt("ground"),
            o.optJSONArray("acts")?.let { a -> (0 until a.length()).mapNotNull { k -> Act.entries.firstOrNull { it.name == a.optString(k) } }.distinct().take(3) } ?: d.acts,
            o.optString("link"), pick(o, "alert", d.alert), o.optString("sound"), o.optString("soundName"), pick(o, "buzz", d.buzz),
            o.optBoolean("pin"), o.optBoolean("back"), o.optBoolean("lock", true), o.optInt("removeAfter"),
            pick(o, "timer", d.timer), o.optInt("timerMinutes", d.timerMinutes), o.optJSONObject("plan")?.let(::plan), o.optLong("due"),
            live?.let { l -> Live(l.optLong("since"), l.optJSONArray("ticks")?.let { a -> (0 until a.length()).map(a::getInt).toSet() } ?: emptySet(), l.optLong("snoozedUntil"), l.optLong("removeAt"), l.optLong("timerAt"), l.optBoolean("over")) },
        )
    }

    fun write(items: List<Item>): JSONArray = JSONArray().apply { items.forEach { put(write(it)) } }

    fun items(a: JSONArray): List<Item> = (0 until a.length()).mapNotNull { a.optJSONObject(it) }.map(::item)

    fun write(f: Face): JSONObject = JSONObject()
        .put("uri", f.uri).put("name", f.name).put("showTitle", f.showTitle).put("showTime", f.showTime).put("showDone", f.showDone).put("shadow", f.shadow)
        .put("text", f.text).put("head", f.head).put("ground", f.ground).put("clear", f.clear).put("font", f.font).put("size", f.size)
        .put("lead", f.lead).put("align", f.align).put("radius", f.radius)
        .put("top", f.top).put("right", f.right).put("bottom", f.bottom).put("left", f.left).put("link", f.link).put("done", f.done)

    fun face(o: JSONObject): Face {
        val d = Face()
        val pad = o.optInt("pad", d.top)   // version 2.0 had one margin for all sides
        fun margin(side: String) = o.optInt(side, pad).coerceIn(Face.MARGIN)
        return Face(
            o.optString("uri"), o.optString("name"), o.optBoolean("showTitle", d.showTitle), o.optBoolean("showTime", d.showTime), o.optBoolean("showDone", d.showDone),
            o.optBoolean("shadow", d.shadow), o.optInt("text", d.text), o.optInt("head", d.head), o.optInt("ground", d.ground), o.optInt("clear", d.clear).coerceIn(0, 100),
            o.optString("font"), o.optInt("size", d.size).coerceIn(Face.SIZE), o.optInt("lead", d.lead).coerceIn(Face.LEAD),
            o.optInt("align", d.align).coerceIn(0, 2), o.optInt("radius", d.radius).coerceIn(Face.RADIUS),
            margin("top"), margin("right"), margin("bottom"), margin("left"),
            o.optInt("link"), o.optInt("done"),
        )
    }

    private inline fun <reified T : Enum<T>> pick(o: JSONObject, key: String, fallback: T): T =
        enumValues<T>().firstOrNull { it.name == o.optString(key) } ?: fallback
}
