package com.example.perfectoutfit.feature.recommendation

import com.example.perfectoutfit.core.model.OutfitEntryWithDetails
import com.example.perfectoutfit.core.model.roundedReferenceTemp

/**
 * Which temperature basis fits the user's ratings better (see "Mode comparison" in CONTEXT.md):
 * per mode, how many decisive pairs it won.
 */
data class ModeComparison(
    val feelsLikeWins: Int,
    val actualWins: Int
) {
    val decisivePairs: Int get() = feelsLikeWins + actualWins

    val verdict: ModeVerdict
        get() {
            val leaderWins = maxOf(feelsLikeWins, actualWins)
            return when {
                decisivePairs < MIN_DECISIVE_PAIRS -> ModeVerdict.NOT_ENOUGH_DATA
                leaderWins * 100 < MIN_WIN_PERCENT * decisivePairs -> ModeVerdict.NO_CLEAR_DIFFERENCE
                feelsLikeWins > actualWins -> ModeVerdict.FEELS_LIKE_BETTER
                else -> ModeVerdict.ACTUAL_BETTER
            }
        }

    companion object {
        const val MIN_DECISIVE_PAIRS = 8
        const val MIN_WIN_PERCENT = 75
        val EMPTY = ModeComparison(0, 0)
    }
}

enum class ModeVerdict { NOT_ENOUGH_DATA, NO_CLEAR_DIFFERENCE, FEELS_LIKE_BETTER, ACTUAL_BETTER }

internal object ModeComparisonPolicy {

    /**
     * Pairs are two rated entries of one activity type with exactly the same (non-empty) item
     * set and different ratings. Per mode a pair is consistent (the warmer entry has the
     * warmer rating), tied (both round to the same degree) or contradictory. A pair is
     * decisive when the modes judge it differently; the better judgement wins it.
     */
    fun compare(entries: List<OutfitEntryWithDetails>): ModeComparison {
        var feelsLikeWins = 0
        var actualWins = 0
        entries
            .filter { it.entry.rating != null }
            .groupBy { entry -> entry.entry.activityType to entry.clothingItems.map { it.id }.toSet() }
            .filterKeys { (_, items) -> items.isNotEmpty() }
            .values
            .forEach { sameOutfit ->
                for (i in sameOutfit.indices) {
                    for (j in i + 1 until sameOutfit.size) {
                        val a = sameOutfit[i]
                        val b = sameOutfit[j]
                        val ratingOrder = a.entry.rating!!.compareTo(b.entry.rating!!)
                        if (ratingOrder == 0) continue
                        val feelsLike = contradiction(a, b, ratingOrder, useApparent = true)
                        val actual = contradiction(a, b, ratingOrder, useApparent = false)
                        if (feelsLike < actual) feelsLikeWins++
                        if (actual < feelsLike) actualWins++
                    }
                }
            }
        return ModeComparison(feelsLikeWins, actualWins)
    }

    /** 0 consistent, 1 tied, 2 contradictory. */
    private fun contradiction(
        a: OutfitEntryWithDetails,
        b: OutfitEntryWithDetails,
        ratingOrder: Int,
        useApparent: Boolean
    ): Int {
        val tempOrder = a.weatherSnapshot.roundedReferenceTemp(useApparent)
            .compareTo(b.weatherSnapshot.roundedReferenceTemp(useApparent))
        return when {
            tempOrder == 0 -> 1
            tempOrder.sign() == ratingOrder.sign() -> 0
            else -> 2
        }
    }

    private fun Int.sign(): Int = compareTo(0)
}
