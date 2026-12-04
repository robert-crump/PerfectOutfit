package com.example.perfectoutfit.feature.settings

import com.example.perfectoutfit.feature.recommendation.ModeComparison
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ModeComparisonHintTest {

    @Test
    fun `not enough data shows nothing`() {
        assertNull(ModeComparison(feelsLikeWins = 7, actualWins = 0).hint())
    }

    @Test
    fun `no clear difference says both fit equally well`() {
        assertEquals(
            "Feels-like and actual temperature fit equally well",
            ModeComparison(feelsLikeWins = 5, actualWins = 3).hint()
        )
    }

    @Test
    fun `a verdict names the leader with its wins of the decisive pairs`() {
        assertEquals("Your ratings fit feels-like better (7 of 9)", ModeComparison(feelsLikeWins = 7, actualWins = 2).hint())
        assertEquals("Your ratings fit actual better (6 of 8)", ModeComparison(feelsLikeWins = 2, actualWins = 6).hint())
    }
}
