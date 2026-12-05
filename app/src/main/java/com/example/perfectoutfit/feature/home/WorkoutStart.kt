package com.example.perfectoutfit.feature.home

import java.time.LocalDateTime
import java.time.temporal.ChronoUnit

/**
 * Which hour Home's workout starts at (issue #57): a time, never an index, so it survives the
 * hours moving up to a new current hour. See CONTEXT.md, "Workout start".
 */
object WorkoutStart {

    /** The nearest clock hour to [now]: at :30 or later the next one (15:55 → 16:00). */
    fun default(now: LocalDateTime): LocalDateTime =
        now.plusMinutes(30).truncatedTo(ChronoUnit.HOURS)

    /** The last index of [hours] a workout of [durationHours] can start at and still fit whole. */
    fun lastStartIndex(hours: List<HourlyWeather>, durationHours: Int): Int =
        (hours.size - durationHours).coerceAtLeast(0)

    /**
     * The start to use over [hours] (the first is the current hour): [desired] if it still is a
     * valid start; the [default] for [now] when there is none or it has passed; moved back to the
     * last start where the whole workout fits when it lies beyond. With no hours, [desired] as is.
     */
    fun resolve(
        desired: LocalDateTime?,
        hours: List<HourlyWeather>,
        durationHours: Int,
        now: LocalDateTime
    ): LocalDateTime? {
        if (hours.isEmpty()) return desired
        val target = desired?.takeIf { it >= hours.first().time } ?: default(now)
        val last = lastStartIndex(hours, durationHours)
        val index = hours.indexOfFirst { it.time >= target }
        return hours[if (index < 0) last else index.coerceAtMost(last)].time
    }
}
