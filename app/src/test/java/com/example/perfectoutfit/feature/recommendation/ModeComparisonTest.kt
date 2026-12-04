package com.example.perfectoutfit.feature.recommendation

import com.example.perfectoutfit.core.model.ActivityType
import com.example.perfectoutfit.core.model.BodyPart
import com.example.perfectoutfit.core.model.ClothingItem
import com.example.perfectoutfit.core.model.OutfitEntry
import com.example.perfectoutfit.core.model.OutfitEntryWithDetails
import com.example.perfectoutfit.core.model.WeatherSnapshot
import com.example.perfectoutfit.testutil.FakeClothingItemDao
import com.example.perfectoutfit.testutil.FakeOutfitEntryDao
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Test

class ModeComparisonTest {

    private val dao = FakeOutfitEntryDao()
    private val recommendations = Recommendations(dao, FakeClothingItemDao())

    private fun compare(vararg entries: OutfitEntryWithDetails): ModeComparison {
        dao.details.value = entries.toList()
        return runBlocking { recommendations.modeComparison().first() }
    }

    // ── Builders ─────────────────────────────────────────────────────────────

    private var nextId = 1L

    private fun entry(
        rating: Int?,
        actual: Double,
        feelsLike: Double = actual,
        items: List<Long> = listOf(1L),
        activityType: ActivityType = ActivityType.CYCLING
    ): OutfitEntryWithDetails {
        val id = nextId++
        return OutfitEntryWithDetails(
            entry = OutfitEntry(
                id = id,
                weatherSnapshotId = id,
                activityType = activityType,
                comfortRating = rating,
                createdAt = 0
            ),
            weatherSnapshot = WeatherSnapshot(
                id = id,
                timestamp = 0,
                latitude = 0.0,
                longitude = 0.0,
                locationName = "",
                temperatureCelsius = actual,
                apparentTemperatureCelsius = feelsLike,
                windSpeedKmh = 0.0,
                windDirectionDegrees = 0,
                uvIndex = 0,
                cloudCoverPercent = 0,
                precipitationProbabilityPercent = 0
            ),
            clothingItems = items.map { ClothingItem(id = it, bodyPart = BodyPart.HEAD_THROAT, name = "item$it") }
        )
    }

    /**
     * A windy too-cold day and a calm perfect one: actual says the too-cold one was warmer
     * (contradiction), feels-like says it was colder (consistent), so feels-like wins.
     */
    private fun windyAndCalm(
        windyItems: List<Long> = listOf(1L),
        calmItems: List<Long> = listOf(1L),
        windyActivity: ActivityType = ActivityType.CYCLING,
        calmActivity: ActivityType = ActivityType.CYCLING,
        windyRating: Int? = -1,
        calmRating: Int? = 0
    ) = arrayOf(
        entry(rating = windyRating, actual = 8.0, feelsLike = 4.0, items = windyItems, activityType = windyActivity),
        entry(rating = calmRating, actual = 6.0, feelsLike = 5.0, items = calmItems, activityType = calmActivity)
    )

    private val feelsLikeWin = ModeComparison(feelsLikeWins = 1, actualWins = 0)
    private val actualWin = ModeComparison(feelsLikeWins = 0, actualWins = 1)

    // ── Decisive pairs ───────────────────────────────────────────────────────

    @Test
    fun `no entries gives no decisive pairs`() {
        assertEquals(ModeComparison.EMPTY, compare())
    }

    @Test
    fun `feels-like consistent and actual contradictory is a feels-like win`() {
        assertEquals(feelsLikeWin, compare(*windyAndCalm()))
    }

    @Test
    fun `actual consistent and feels-like contradictory is an actual win`() {
        val comparison = compare(
            entry(rating = -1, actual = 5.0, feelsLike = 7.0),
            entry(rating = 0, actual = 9.0, feelsLike = 6.0)
        )
        assertEquals(actualWin, comparison)
    }

    @Test
    fun `both modes consistent is dropped`() {
        val comparison = compare(
            entry(rating = -1, actual = 5.0, feelsLike = 3.0),
            entry(rating = 0, actual = 9.0, feelsLike = 8.0)
        )
        assertEquals(ModeComparison.EMPTY, comparison)
    }

    @Test
    fun `both modes contradictory is dropped`() {
        val comparison = compare(
            entry(rating = -1, actual = 9.0, feelsLike = 8.0),
            entry(rating = 0, actual = 5.0, feelsLike = 3.0)
        )
        assertEquals(ModeComparison.EMPTY, comparison)
    }

    @Test
    fun `a tie loses to consistent`() {
        // Actual 6° vs 6° can't tell them apart; feels like 3° vs 5° can.
        val comparison = compare(
            entry(rating = -1, actual = 6.0, feelsLike = 3.0),
            entry(rating = 0, actual = 6.0, feelsLike = 5.0)
        )
        assertEquals(feelsLikeWin, comparison)
    }

    @Test
    fun `a tie beats contradictory`() {
        // Feels like 4.4° and 3.6° both round to 4°; actual 9° vs 5° contradicts.
        val comparison = compare(
            entry(rating = -1, actual = 9.0, feelsLike = 4.4),
            entry(rating = 0, actual = 5.0, feelsLike = 3.6)
        )
        assertEquals(feelsLikeWin, comparison)
    }

    @Test
    fun `both modes tied is dropped`() {
        val comparison = compare(
            entry(rating = -1, actual = 6.0, feelsLike = 4.0),
            entry(rating = 0, actual = 6.2, feelsLike = 4.3)
        )
        assertEquals(ModeComparison.EMPTY, comparison)
    }

    @Test
    fun `too hot ranks above perfect`() {
        // Too hot at actual 15° / feels like 8°, perfect at 10° / 9°: only actual is consistent.
        val comparison = compare(
            entry(rating = 1, actual = 15.0, feelsLike = 8.0),
            entry(rating = 0, actual = 10.0, feelsLike = 9.0)
        )
        assertEquals(actualWin, comparison)
    }

    // ── Which entries pair up ────────────────────────────────────────────────

    @Test
    fun `same rating makes no pair`() {
        assertEquals(ModeComparison.EMPTY, compare(*windyAndCalm(windyRating = 0, calmRating = 0)))
    }

    @Test
    fun `unrated entries make no pair`() {
        assertEquals(ModeComparison.EMPTY, compare(*windyAndCalm(calmRating = null)))
    }

    @Test
    fun `different item sets make no pair`() {
        assertEquals(ModeComparison.EMPTY, compare(*windyAndCalm(windyItems = listOf(1L, 2L))))
    }

    @Test
    fun `item order does not matter`() {
        assertEquals(feelsLikeWin, compare(*windyAndCalm(windyItems = listOf(1L, 2L), calmItems = listOf(2L, 1L))))
    }

    @Test
    fun `entries without items make no pair`() {
        assertEquals(ModeComparison.EMPTY, compare(*windyAndCalm(windyItems = emptyList(), calmItems = emptyList())))
    }

    @Test
    fun `pairs never cross activity types`() {
        val comparison = compare(*windyAndCalm(windyActivity = ActivityType.WALKING, calmActivity = ActivityType.RUNNING))
        assertEquals(ModeComparison.EMPTY, comparison)
    }

    @Test
    fun `pairs of all activity types are pooled`() {
        val comparison = compare(
            *windyAndCalm(windyActivity = ActivityType.WALKING, calmActivity = ActivityType.WALKING),
            *windyAndCalm(windyActivity = ActivityType.RUNNING, calmActivity = ActivityType.RUNNING),
            entry(rating = -1, actual = 5.0, feelsLike = 7.0, activityType = ActivityType.CYCLING),
            entry(rating = 0, actual = 9.0, feelsLike = 6.0, activityType = ActivityType.CYCLING)
        )
        assertEquals(ModeComparison(feelsLikeWins = 2, actualWins = 1), comparison)
    }

    // ── Verdict ──────────────────────────────────────────────────────────────

    @Test
    fun `fewer than 8 decisive pairs is not enough data`() {
        assertEquals(ModeVerdict.NOT_ENOUGH_DATA, ModeComparison(feelsLikeWins = 7, actualWins = 0).verdict)
    }

    @Test
    fun `under 75 percent wins is no clear difference`() {
        assertEquals(ModeVerdict.NO_CLEAR_DIFFERENCE, ModeComparison(feelsLikeWins = 5, actualWins = 3).verdict)
        assertEquals(ModeVerdict.NO_CLEAR_DIFFERENCE, ModeComparison(feelsLikeWins = 4, actualWins = 4).verdict)
    }

    @Test
    fun `exactly 75 percent wins gives a verdict for the leader`() {
        assertEquals(ModeVerdict.FEELS_LIKE_BETTER, ModeComparison(feelsLikeWins = 6, actualWins = 2).verdict)
        assertEquals(ModeVerdict.ACTUAL_BETTER, ModeComparison(feelsLikeWins = 2, actualWins = 6).verdict)
    }
}
