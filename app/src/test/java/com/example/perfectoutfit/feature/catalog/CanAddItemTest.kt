package com.example.perfectoutfit.feature.catalog

import com.example.perfectoutfit.core.model.ActivityType
import com.example.perfectoutfit.core.model.BodyPart
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CanAddItemTest {

    @Test
    fun `needs a category, a name and an activity type`() {
        assertTrue(canAddItem(BodyPart.HEAD_THROAT, "Cap", setOf(ActivityType.RUNNING), lockedActivityType = null))
        assertFalse(canAddItem(null, "Cap", setOf(ActivityType.RUNNING), lockedActivityType = null))
        assertFalse(canAddItem(BodyPart.HEAD_THROAT, "  ", setOf(ActivityType.RUNNING), lockedActivityType = null))
        assertFalse(canAddItem(BodyPart.HEAD_THROAT, "Cap", emptySet(), lockedActivityType = null))
    }

    @Test
    fun `the locked activity type always counts`() {
        assertTrue(canAddItem(BodyPart.HEAD_THROAT, "Cap", emptySet(), lockedActivityType = ActivityType.RUNNING))
    }
}
