package com.littlecrabby.notifier

import java.time.DayOfWeek
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId
import java.time.temporal.ChronoUnit

enum class Repeat { ONCE, DAILY, WEEKDAYS, WEEKLY, MONTHLY, EVERY }

enum class Step { MINUTES, HOURS, DAYS }

/** When a notification should arrive. Times are local, so 08:30 stays 08:30 when the phone changes time zone. */
data class Plan(
    val date: LocalDate,
    val time: LocalTime,
    val repeat: Repeat = Repeat.ONCE,
    val days: Set<DayOfWeek> = emptySet(),
    val every: Int = 4,
    val step: Step = Step.HOURS,
    val until: LocalDate? = null,
    val on: Boolean = true,
) {
    /** The first time strictly after [after], or null when nothing is left. */
    fun next(after: Instant, zone: ZoneId): Instant? {
        val first = at(date, zone)
        if (repeat == Repeat.EVERY && step != Step.DAYS) {
            val gap = if (step == Step.HOURS) Duration.ofHours(every.coerceAtLeast(1).toLong()) else Duration.ofMinutes(every.coerceAtLeast(1).toLong())
            val found = if (first > after) first else first.plus(gap.multipliedBy(Duration.between(first, after).dividedBy(gap) + 1))
            return found.takeIf { until == null || LocalDateTime.ofInstant(it, zone).toLocalDate() <= until }
        }
        if (repeat == Repeat.ONCE) return first.takeIf { it > after }

        val from = maxOf(date, LocalDateTime.ofInstant(after, zone).toLocalDate().minusDays(1))
        if (repeat == Repeat.MONTHLY) {
            var n = maxOf(0L, ChronoUnit.MONTHS.between(date.withDayOfMonth(1), from.withDayOfMonth(1)) - 1)
            repeat(4) {
                val day = date.plusMonths(n++)
                if (until != null && day > until) return null
                val found = at(day, zone)
                if (found > after) return found
            }
            return null
        }
        var day = from
        if (repeat == Repeat.EVERY) {
            val gap = every.coerceAtLeast(1).toLong()
            val gone = ChronoUnit.DAYS.between(date, from).coerceAtLeast(0)
            day = date.plusDays(gone / gap * gap)
        }
        repeat(400) {
            if (until != null && day > until) return null
            if (fits(day)) { val found = at(day, zone); if (found > after) return found }
            day = day.plusDays(if (repeat == Repeat.EVERY) every.coerceAtLeast(1).toLong() else 1L)
        }
        return null
    }

    fun upcoming(after: Instant, zone: ZoneId, count: Int): List<Instant> {
        val out = ArrayList<Instant>()
        var t = after
        while (out.size < count) { t = next(t, zone) ?: break; out += t }
        return out
    }

    private fun fits(day: LocalDate) = when (repeat) {
        Repeat.WEEKDAYS -> day.dayOfWeek.value <= 5
        Repeat.WEEKLY -> day.dayOfWeek in days
        else -> true
    }

    private fun at(day: LocalDate, zone: ZoneId): Instant = LocalDateTime.of(day, time).atZone(zone).toInstant()
}
