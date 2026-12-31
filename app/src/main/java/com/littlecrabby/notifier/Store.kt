package com.littlecrabby.notifier

import android.content.Context
import android.content.SharedPreferences
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.concurrent.Executors

/** Slow work, such as reading files, goes here one piece at a time. */
object Work {
    private val thread = Executors.newSingleThreadExecutor()
    fun run(job: () -> Unit) { thread.execute { runCatching(job).onFailure { android.util.Log.w("Notifier", it) } } }
}

/** Why a note could not be read. */
enum class Trouble { NONE, NO_ACCESS, MISSING }

/** What the widget last read, and when it was last brought up to date: by a change in the note, or by a tap. */
data class Seen(val modified: Long = 0, val size: Long = -1, val trouble: Trouble = Trouble.NONE, val at: Long = 0) {
    fun same(o: Seen) = modified == o.modified && size == o.size && trouble == o.trouble
}

/** Everything the app remembers. It never leaves the app's own storage on this phone. */
object Store {
    private const val ITEMS = "items"
    private var cache: List<Item>? = null

    private fun prefs(c: Context): SharedPreferences = c.applicationContext.getSharedPreferences("store", Context.MODE_PRIVATE)

    // Notifications

    @Synchronized fun items(c: Context): List<Item> =
        cache ?: runCatching { Json.items(JSONArray(prefs(c).getString(ITEMS, "[]"))) }.getOrDefault(emptyList()).also { cache = it }

    fun item(c: Context, id: Int): Item? = items(c).firstOrNull { it.id == id }

    @Synchronized private fun save(c: Context, items: List<Item>) {
        cache = items
        prefs(c).edit().putString(ITEMS, Json.write(items).toString()).commit()
    }

    /** Saves the item, giving it a number if it is new. */
    @Synchronized fun put(c: Context, item: Item): Item {
        val all = items(c)
        if (item.id != 0 && all.any { it.id == item.id }) { save(c, all.map { if (it.id == item.id) item else it }); return item }
        val last = maxOf(prefs(c).getInt("last", 0), all.maxOfOrNull { it.id } ?: 0) + 1
        prefs(c).edit().putInt("last", last).commit()
        return item.copy(id = last).also { save(c, listOf(it) + all) }
    }

    @Synchronized fun change(c: Context, id: Int, edit: (Item) -> Item): Item? {
        val old = item(c, id) ?: return null
        return edit(old).also { if (it != old) put(c, it) }
    }

    @Synchronized fun remove(c: Context, id: Int) = save(c, items(c).filter { it.id != id })

    /** An empty notification that starts with the choices made in Settings. */
    fun fresh(c: Context) = Item(acts = acts(c), back = back(c), alert = alert(c))

    // Settings

    fun ground(c: Context) = prefs(c).getString("ground", "Black")!!
    fun accent(c: Context) = prefs(c).getString("accent", "Orange")!!
    fun custom(c: Context) = prefs(c).getInt("custom", 0xFFC7B4F5.toInt())
    fun acts(c: Context) = prefs(c).getString("acts", "EDIT,SNOOZE,DONE")!!.split(',').mapNotNull { n -> Act.entries.firstOrNull { it.name == n } }
    fun back(c: Context) = prefs(c).getBoolean("back", false)
    /** Whether a notification's icon takes the place of the app's logo. */
    fun swap(c: Context) = prefs(c).getBoolean("swap", true)
    fun alert(c: Context) = Alert.entries.firstOrNull { it.name == prefs(c).getString("alert", "") } ?: Alert.POPUP
    fun snooze(c: Context) = prefs(c).getInt("snooze", 30)
    fun asked(c: Context) = prefs(c).getBoolean("asked", false)

    fun set(c: Context, key: String, value: Any) = prefs(c).edit().apply {
        when (value) { is String -> putString(key, value); is Int -> putInt(key, value); is Boolean -> putBoolean(key, value); is Long -> putLong(key, value) }
    }.apply()

    fun time(c: Context, key: String) = prefs(c).getLong(key, 0)

    /** The folders that are Obsidian vaults, such as "Documents/Vault". */
    fun vaults(c: Context): List<String> = prefs(c).getString("vaults", "")!!.split('\n').filter { it.isNotEmpty() }
    fun setVault(c: Context, folder: String, instead: String?) = set(c, "vaults", (vaults(c) - instead.orEmpty() - folder + folder).filter { it.isNotEmpty() }.joinToString("\n"))

    // Widgets

    fun face(c: Context, widget: Int): Face = prefs(c).getString("face_$widget", null)?.let { runCatching { Json.face(JSONObject(it)) }.getOrNull() } ?: Face()

    fun setFace(c: Context, widget: Int, face: Face) {
        val old = face(c, widget)
        prefs(c).edit().putString("face_$widget", Json.write(face).toString()).commit()
        if (old.uri != face.uri) { see(c, widget, Seen()); note(c, widget).delete() }
    }

    fun dropFace(c: Context, widget: Int) {
        prefs(c).edit().remove("face_$widget").remove("seen_$widget").apply()
        note(c, widget).delete()
    }

    fun seen(c: Context, widget: Int): Seen {
        val parts = prefs(c).getString("seen_$widget", "")!!.split(',')
        return if (parts.size < 3) Seen() else Seen(parts[0].toLongOrNull() ?: 0, parts[1].toLongOrNull() ?: -1, Trouble.entries.firstOrNull { it.name == parts[2] } ?: Trouble.NONE, parts.getOrNull(3)?.toLongOrNull() ?: 0)
    }

    fun see(c: Context, widget: Int, seen: Seen) { prefs(c).edit().putString("seen_$widget", "${seen.modified},${seen.size},${seen.trouble},${seen.at}").commit() }

    /** The last copy of the note, so the widget still shows something if the file goes away. */
    fun note(c: Context, widget: Int) = File(c.filesDir, "note_$widget.md")

    // Backup

    fun export(c: Context): String {
        val pictures = JSONObject()
        items(c).flatMap(Images::files).toSet()
            .forEach { name -> Images.file(c, name).takeIf { it.exists() }?.let { pictures.put(name, android.util.Base64.encodeToString(it.readBytes(), android.util.Base64.NO_WRAP)) } }
        return JSONObject().put("app", "Custom Notifier").put("version", 2)
            .put("items", Json.write(items(c).map { it.copy(live = null, due = 0) })).put("pictures", pictures).toString(1)
    }

    /** Adds the notifications in a backup to the ones already here. Returns how many. */
    fun import(c: Context, text: String): Int {
        val o = JSONObject(text)
        require(o.optString("app") == "Custom Notifier") { "Not a backup from this app" }
        o.optJSONObject("pictures")?.let { p -> p.keys().forEach { name ->
            if (Images.safe(name)) Images.file(c, name).writeBytes(android.util.Base64.decode(p.getString(name), android.util.Base64.DEFAULT))
        } }
        val new = Json.items(o.getJSONArray("items"))
        new.reversed().forEach { put(c, it.copy(id = 0, live = null, due = 0)) }
        return new.size
    }
}
