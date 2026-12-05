package com.example.perfectoutfit.feature.home

import com.example.perfectoutfit.core.model.isRainLikely
import java.time.LocalDateTime

/**
 * Rain is likely from [from] on ([startsNow] when that is the current clock hour, not merely
 * the workout's start), peaking at [peakPercent] for the rest of that day.
 */
data class RainAhead(val from: LocalDateTime, val startsNow: Boolean, val peakPercent: Int)

/**
 * When the Home screen's result step shows its UV warning and rain-ahead cards.
 *
 * UV is high at >= 5 (not the WHO "high" band of >= 6) because that is the threshold users
 * already saw on the Home screen (issue #1); see CONTEXT.md.
 */
object WeatherThresholds {
    fun isUvHigh(uvIndex: Int): Boolean = uvIndex >= 5

    /**
     * The first hour, from the workout's start ([startIndex] into [hours], whose first is the
     * current hour) to the end of the start's day, whose rain is likely ([isRainLikely]: at least
     * 50% as displayed), with that day's remaining peak; null if none.
     */
    fun rainAhead(hours: List<HourlyWeather>, startIndex: Int = 0): RainAhead? {
        val start = hours.getOrNull(startIndex) ?: return null
        val restOfDay = hours.drop(startIndex).takeWhile { it.time.toLocalDate() == start.time.toLocalDate() }
        val first = restOfDay.firstOrNull { it.isRainLikely }
            ?: return null
        return RainAhead(
            from = first.time,
            startsNow = first === hours.first(),
            peakPercent = restOfDay.maxOf { it.precipitationProbabilityPercent }
        )
    }
}
