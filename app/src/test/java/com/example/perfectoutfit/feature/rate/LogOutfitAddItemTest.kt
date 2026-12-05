package com.example.perfectoutfit.feature.rate

import com.example.perfectoutfit.core.model.ActivityType
import com.example.perfectoutfit.core.model.BodyPart
import com.example.perfectoutfit.feature.forecast.Forecast
import com.example.perfectoutfit.feature.home.LiveOutfitHandoffStore
import com.example.perfectoutfit.feature.home.LiveOutfitPayload
import com.example.perfectoutfit.testutil.FakeClothingItemDao
import com.example.perfectoutfit.testutil.FakeOpenMeteoApi
import com.example.perfectoutfit.testutil.MutableClock
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneOffset

/** Adding a clothing item to the wardrobe from the log wizard's items step (issue #56). */
@OptIn(ExperimentalCoroutinesApi::class)
class LogOutfitAddItemTest {

    private val day = LocalDate.of(2026, 3, 10)
    private val clock = MutableClock(day.atTime(8, 0).toInstant(ZoneOffset.UTC))
    private val forecast = Forecast(FakeOpenMeteoApi((0..23).map { day.atTime(it, 0) }), clock)
    private val itemDao = FakeClothingItemDao()
    private val dispatcher = UnconfinedTestDispatcher()

    @Before
    fun setUp() = Dispatchers.setMain(dispatcher)

    @After
    fun tearDown() = Dispatchers.resetMain()

    private fun liveRunningHandoff() = LiveOutfitHandoffStore().apply {
        set(
            LiveOutfitPayload(
                selectedHourTime = day.atTime(9, 0),
                activityType = ActivityType.RUNNING,
                windowHours = emptyList(),
                prefillItemIds = emptyList()
            )
        )
    }

    @Test
    fun `an added item belongs to the wizard's activity type plus the extras`() = runTest(dispatcher) {
        forecast.refresh(50.78, 6.08, "Aachen")
        val vm = logOutfitViewModel(forecast, clock, isLive = true, handoff = liveRunningHandoff(), itemDao = itemDao)

        vm.addItem(BodyPart.UPPER_BODY, "  Rain jacket ", setOf(ActivityType.WALKING))

        val added = itemDao.getAll().single()
        assertEquals("Rain jacket", added.name)
        assertEquals(BodyPart.UPPER_BODY, added.bodyPart)
        assertEquals(
            setOf(ActivityType.RUNNING, ActivityType.WALKING),
            itemDao.getActivityTypesOf(listOf(added.id)).map { it.activityType }.toSet()
        )
    }

    @Test
    fun `an added item is selected and offered in a live log`() = runTest(dispatcher) {
        forecast.refresh(50.78, 6.08, "Aachen")
        val vm = logOutfitViewModel(forecast, clock, isLive = true, handoff = liveRunningHandoff(), itemDao = itemDao)
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { vm.availableItems.collect {} }

        vm.addItem(BodyPart.HEAD_THROAT, "Cap", emptySet())

        val id = itemDao.getAll().single().id
        assertEquals(setOf(id), vm.uiState.value.wizard?.itemIds)
        assertEquals(listOf(id), vm.availableItems.value.map { it.id })
    }

    @Test
    fun `an added item is selected in a past log`() = runTest(dispatcher) {
        forecast.refresh(50.78, 6.08, "Aachen")
        val vm = logOutfitViewModel(forecast, clock, isLive = false, itemDao = itemDao)

        vm.addItem(BodyPart.HEAD_THROAT, "Cap", emptySet())

        val added = itemDao.getAll().single()
        assertEquals(setOf(added.id), vm.uiState.value.wizard?.itemIds)
        // Past logs use the stored activity type (CYCLING by default).
        assertEquals(
            listOf(ActivityType.CYCLING),
            itemDao.getActivityTypesOf(listOf(added.id)).map { it.activityType }
        )
    }

    @Test
    fun `an added item stays in the wardrobe when the log is left`() = runTest(dispatcher) {
        forecast.refresh(50.78, 6.08, "Aachen")
        val vm = logOutfitViewModel(forecast, clock, isLive = true, handoff = liveRunningHandoff(), itemDao = itemDao)

        vm.addItem(BodyPart.HEAD_THROAT, "Cap", emptySet())

        assertTrue(vm.back()) // leaves the wizard
        assertEquals(listOf("Cap"), itemDao.getAll().map { it.name })
    }

    @Test
    fun `an invalid item is not added`() = runTest(dispatcher) {
        forecast.refresh(50.78, 6.08, "Aachen")
        val vm = logOutfitViewModel(forecast, clock, isLive = true, handoff = liveRunningHandoff(), itemDao = itemDao)

        vm.addItem(BodyPart.HEAD_THROAT, "   ", emptySet())

        assertTrue(itemDao.getAll().isEmpty())
        assertEquals(emptySet<Long>(), vm.uiState.value.wizard?.itemIds)
    }
}
