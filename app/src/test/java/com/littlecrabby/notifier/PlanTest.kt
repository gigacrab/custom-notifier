package com.littlecrabby.notifier

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.DayOfWeek.FRIDAY
import java.time.DayOfWeek.MONDAY
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId

class PlanTest {
    private val tokyo = ZoneId.of("Asia/Tokyo")
    private fun at(s: String, zone: ZoneId = tokyo): Instant = LocalDateTime.parse(s).atZone(zone).toInstant()
    private fun plan(date: String, time: String, repeat: Repeat = Repeat.ONCE) = Plan(LocalDate.parse(date), LocalTime.parse(time), repeat)
    private fun list(p: Plan, after: String, n: Int, zone: ZoneId = tokyo) = p.upcoming(at(after, zone), zone, n).map { LocalDateTime.ofInstant(it, zone).toString() }

    @Test fun once() {
        val p = plan("2026-12-25", "08:30")
        assertEquals(at("2026-12-25T08:30"), p.next(at("2026-12-24T18:00"), tokyo))
        assertNull(p.next(at("2026-12-25T08:30"), tokyo))
        assertEquals(1, list(p, "2026-12-24T18:00", 5).size)
    }

    @Test fun daily() = assertEquals(
        listOf("2026-12-25T08:30", "2026-12-26T08:30", "2026-12-27T08:30"),
        list(plan("2026-12-20", "08:30", Repeat.DAILY), "2026-12-24T18:00", 3),
    )

    @Test fun notBeforeTheStartDate() = assertEquals(listOf("2027-01-10T07:00"), list(plan("2027-01-10", "07:00", Repeat.DAILY), "2026-12-24T18:00", 1))

    @Test fun weekdaysSkipTheWeekend() = assertEquals(
        listOf("2026-12-25T08:30", "2026-12-28T08:30", "2026-12-29T08:30"),
        list(plan("2026-12-25", "08:30", Repeat.WEEKDAYS), "2026-12-24T18:00", 3),
    )

    @Test fun weekly() {
        val p = plan("2026-12-24", "19:00", Repeat.WEEKLY).copy(days = setOf(MONDAY, FRIDAY))
        assertEquals(listOf("2026-12-25T19:00", "2026-12-28T19:00", "2027-01-01T19:00"), list(p, "2026-12-24T18:00", 3))
        assertTrue(list(p.copy(days = emptySet()), "2026-12-24T18:00", 3).isEmpty())
    }

    @Test fun monthlyUsesTheLastDayInShortMonths() = assertEquals(
        listOf("2027-01-31T09:00", "2027-02-28T09:00", "2027-03-31T09:00", "2027-04-30T09:00"),
        list(plan("2026-12-31", "09:00", Repeat.MONTHLY), "2026-12-31T09:00", 4),
    )

    @Test fun monthlyYearsLater() = assertEquals(listOf("2031-03-15T09:00"), list(plan("2026-12-15", "09:00", Repeat.MONTHLY), "2031-02-20T00:00", 1))

    @Test fun everyFewHours() {
        val p = plan("2026-12-25", "08:00", Repeat.EVERY).copy(every = 5, step = Step.HOURS)
        assertEquals(listOf("2026-12-25T08:00", "2026-12-25T13:00", "2026-12-25T18:00", "2026-12-25T23:00", "2026-12-26T04:00"), list(p, "2026-12-24T18:00", 5))
        assertEquals(listOf("2026-12-25T18:00"), list(p, "2026-12-25T13:00", 1))
        assertEquals(listOf("2026-12-25T13:00"), list(p, "2026-12-25T12:59:59", 1))
    }

    @Test fun everyFewDays() {
        val p = plan("2026-12-20", "08:00", Repeat.EVERY).copy(every = 3, step = Step.DAYS)
        assertEquals(listOf("2026-12-26T08:00", "2026-12-29T08:00"), list(p, "2026-12-24T18:00", 2))
        assertEquals(listOf("2026-12-23T08:00"), list(p, "2026-12-23T07:00", 1))
    }

    @Test fun endDateIsIncluded() = assertEquals(
        listOf("2026-12-25T08:30", "2026-12-26T08:30"),
        list(plan("2026-12-20", "08:30", Repeat.DAILY).copy(until = LocalDate.parse("2026-12-26")), "2026-12-24T18:00", 9),
    )

    @Test fun clocksGoingForwardAndBack() {
        val ny = ZoneId.of("America/New_York")
        val p = plan("2027-03-13", "02:30", Repeat.DAILY)
        assertEquals(listOf("2027-03-13T02:30", "2027-03-14T03:30", "2027-03-15T02:30"), list(p, "2027-03-12T12:00", 3, ny))
        assertEquals(listOf("2026-10-31T01:30", "2026-11-01T01:30", "2026-11-02T01:30"), list(plan("2026-10-31", "01:30", Repeat.DAILY), "2026-10-30T12:00", 3, ny))
    }

    @Test fun localTimeStaysTheSameAfterTravelling() {
        val p = plan("2026-12-20", "08:30", Repeat.DAILY)
        val kl = ZoneId.of("Asia/Kuala_Lumpur")
        assertEquals("2026-12-25T08:30", LocalDateTime.ofInstant(p.next(at("2026-12-24T18:00"), kl)!!, kl).toString())
    }

    @Test fun alwaysMovesForward() {
        val random = java.util.Random(3)
        repeat(4000) {
            val p = Plan(LocalDate.of(2026, 1, 1).plusDays(random.nextInt(900).toLong()), LocalTime.of(random.nextInt(24), random.nextInt(60)), Repeat.entries[random.nextInt(6)],
                setOf(MONDAY.plus(random.nextInt(7).toLong())), 1 + random.nextInt(40), Step.entries[random.nextInt(3)])
            val zone = listOf(tokyo, ZoneId.of("America/New_York"), ZoneId.of("Europe/London"), ZoneId.of("Australia/Lord_Howe"))[random.nextInt(4)]
            var t = at("2026-12-24T18:00")
            repeat(6) { val n = p.next(t, zone); if (n != null) { assertTrue("$p $zone", n > t); t = n } else assertTrue("$p", p.repeat == Repeat.ONCE) }
        }
    }
}
