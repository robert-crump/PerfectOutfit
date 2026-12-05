package com.example.perfectoutfit.feature.home

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.LocalDateTime

class WorkoutStartTest {

    private val noon = LocalDateTime.of(2026, 12, 5, 12, 0)

    /** [count] consecutive hours from noon (the current hour). */
    private fun hours(count: Int) = (0 until count).map { i ->
        HourlyWeather(
            time = noon.plusHours(i.toLong()),
            temperatureCelsius = 5.0,
            apparentTemperatureCelsius = 5.0,
            windSpeedKmh = 0.0,
            windDirectionDegrees = 0,
            uvIndex = 0,
            cloudCoverPercent = 0,
            precipitationProbabilityPercent = 0
        )
    }

    @Test
    fun `the default is the nearest hour, the next one from half past`() {
        assertEquals(noon, WorkoutStart.default(noon.plusMinutes(29)))
        assertEquals(noon.plusHours(1), WorkoutStart.default(noon.plusMinutes(30)))
        assertEquals(noon.plusHours(1), WorkoutStart.default(noon.plusMinutes(55)))
    }

    @Test
    fun `without a start the default is used`() {
        assertEquals(noon.plusHours(1), WorkoutStart.resolve(null, hours(24), 1, noon.plusMinutes(55)))
    }

    @Test
    fun `a start still ahead is kept`() {
        assertEquals(noon.plusHours(5), WorkoutStart.resolve(noon.plusHours(5), hours(24), 1, noon.plusMinutes(55)))
    }

    @Test
    fun `a start that has passed falls back to the default`() {
        val desired = noon.minusHours(2)
        assertEquals(noon.plusHours(1), WorkoutStart.resolve(desired, hours(24), 1, noon.plusMinutes(40)))
        assertEquals(noon, WorkoutStart.resolve(desired, hours(24), 1, noon.plusMinutes(10)))
    }

    @Test
    fun `a start too late for the whole workout moves back to the last that fits`() {
        // 12 known hours (12:00–23:00): a 3 h workout starts at 21:00 at the latest.
        assertEquals(noon.plusHours(9), WorkoutStart.resolve(noon.plusHours(11), hours(12), 3, noon))
        assertEquals(9, WorkoutStart.lastStartIndex(hours(12), 3))
    }

    @Test
    fun `a workout longer than the known hours starts now`() {
        assertEquals(noon, WorkoutStart.resolve(null, hours(2), 5, noon.plusMinutes(50)))
    }

    @Test
    fun `without hours the start is kept as it is`() {
        assertNull(WorkoutStart.resolve(null, emptyList(), 1, noon))
        assertEquals(noon, WorkoutStart.resolve(noon, emptyList(), 1, noon))
    }
}
