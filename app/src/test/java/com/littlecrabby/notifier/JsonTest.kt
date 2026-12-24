package com.littlecrabby.notifier

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalTime

class JsonTest {
    private val full = Item(
        7, "Title “quoted”", "- [ ] Keys\n- Wallet\n\n 📦 ", "file:a.png", "b.png", true, 0xFFAA0000.toInt(), 0xFF010203.toInt(), 0xFFFFFFFF.toInt(), listOf(Act.TICK, Act.OPEN), "https://a.b/?q=1&r=2",
        Alert.SILENT, "content://x/1", "Chime", Buzz.DOUBLE, true, true, false, 90, Timer.COUNTDOWN, 45,
        Plan(LocalDate.of(2026, 12, 25), LocalTime.of(8, 30), Repeat.WEEKLY, setOf(DayOfWeek.MONDAY, DayOfWeek.SUNDAY), 3, Step.DAYS, LocalDate.of(2027, 2, 1), false),
        123456789012L, Live(1, setOf(0, 2), 5, 9, 11, true),
    )

    @Test fun everythingSurvivesSaving() {
        val again = Json.items(JSONArray(Json.write(listOf(full, Item(id = 8))).toString()))
        assertEquals(listOf(full, Item(id = 8)), again)
    }

    @Test fun faceSurvivesSaving() {
        val f = Face("content://n", "To-do.md", false, false, false, false, 1, 2, 3, 40, "serif", 22, 180, 2, 0, 30, 4, 5)
        assertEquals(f, Json.face(JSONObject(Json.write(f).toString())))
        assertEquals(Face(), Json.face(JSONObject("{}")))
    }

    @Test fun missingOrUnknownValuesFallBack() {
        val i = Json.item(JSONObject("""{"id":3,"title":"x","alert":"LOUD","acts":["DONE","NOPE","DONE"],"plan":{"date":"nonsense"}}"""))
        assertEquals(Alert.POPUP, i.alert)
        assertEquals(listOf(Act.DONE), i.acts)
        assertNull(i.plan)
        assertEquals(true, i.lock)
        assertEquals(0, i.tint)
    }

    @Test fun checklistLines() = assertEquals(listOf("Keys", "Wallet", "📦"), full.lines)
}
