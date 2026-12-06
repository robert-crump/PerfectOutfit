package com.example.perfectoutfit.feature.home

import com.example.perfectoutfit.core.model.Place
import com.example.perfectoutfit.core.model.WorkoutDuration

import androidx.lifecycle.ViewModel
import com.example.perfectoutfit.core.model.roundedReferenceTemp
import androidx.lifecycle.viewModelScope
import com.example.perfectoutfit.core.datastore.PreferencesManager
import com.example.perfectoutfit.core.location.LocationResult
import com.example.perfectoutfit.core.location.LocationSource
import com.example.perfectoutfit.core.model.OutfitEntryWithDetails
import com.example.perfectoutfit.core.model.ActivityType
import com.example.perfectoutfit.core.model.RainClass
import com.example.perfectoutfit.core.model.referenceTemp
import com.example.perfectoutfit.feature.forecast.Forecast
import com.example.perfectoutfit.feature.recommendation.Recommendations
import com.example.perfectoutfit.core.model.LogMode
import com.example.perfectoutfit.feature.outfit.OutfitLogging
import com.example.perfectoutfit.feature.widget.WidgetForecastStore
import com.example.perfectoutfit.feature.widget.WidgetUpdater
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlin.math.roundToInt
import java.io.IOException
import java.time.Clock
import java.time.LocalDateTime
import javax.inject.Inject

enum class WorkoutTab { COLDEST, WARMEST }

/** Where accepting a recommendation stands; Home leaves the result step on [SAVED]. */
enum class AcceptState { IDLE, SAVING, SAVED, FAILED }

/** Why Home has no weather to show; the screen renders [message] and reacts to the type. */
sealed interface HomeError {
    val message: String

    /** Location permission is missing: the screen asks for it, and resuming retries. */
    data object PermissionDenied : HomeError {
        override val message = "Location permission required. Please grant location access."
    }

    data class LocationUnavailable(override val message: String) : HomeError

    data class WeatherFailed(val reason: String?) : HomeError {
        override val message = "Failed to load weather: $reason"
    }
}

data class HomeUiState(
    val isLoading: Boolean = true,
    val isRefreshing: Boolean = false,
    val loadingMessage: String = "Loading...",
    /** Hours shown in the home screen (current hour → +24 h). */
    val hourlyWeather: List<HourlyWeather> = emptyList(),
    val selectedActivityType: ActivityType = ActivityType.CYCLING,
    val selectedLocationName: String = Place.DEFAULT_NAME,
    val useApparentTemperature: Boolean = true,
    val error: HomeError? = null,
    val workoutDurationHours: Int = HomeViewModel.SINGLE_HOUR,
    val activeWorkoutTab: WorkoutTab = WorkoutTab.COLDEST,
    /** The workout's start hour ([WorkoutStart]); null until hours are known. */
    val startTime: LocalDateTime? = null,
    val coldestRecommendation: OutfitEntryWithDetails? = null,
    val warmestRecommendation: OutfitEntryWithDetails? = null,
    val acceptState: AcceptState = AcceptState.IDLE,
    /** The outfit for the current hours is still being worked out; Home shows a spinner instead. */
    val isPreparingOutfit: Boolean = false,
    /**
     * The start moved and the outfit for it is still being worked out: the previous one stays
     * shown, but can't be used or edited.
     */
    val isOutfitPending: Boolean = false,
) {
    /** Index of [startTime] in [hourlyWeather]; the current hour when it isn't there. */
    val startIndex: Int get() = hourlyWeather.indexOfFirst { it.time == startTime }.coerceAtLeast(0)
    val canStartEarlier: Boolean get() = startIndex > 0
    val canStartLater: Boolean get() =
        startIndex < WorkoutStart.lastStartIndex(hourlyWeather, workoutDurationHours)

    /** Every hour of the workout, from its start on (it may cross midnight): what a log stores. */
    val workoutWindow: List<HourlyWeather> get() =
        hourlyWeather.drop(startIndex).take(workoutDurationHours)

    private val extremes: Pair<Int, Int> get() =
        Recommendations.workoutExtremes(workoutWindow, workoutDurationHours, useApparentTemperature)
    val coldestHourIndex: Int get() = startIndex + extremes.first
    val warmestHourIndex: Int get() = startIndex + extremes.second

    /**
     * The one hour Home dresses for. On the result step it is the start hour, or a long workout's
     * coldest/warmest; on the activity grid (and for Explorer) it is the current hour.
     */
    val activeHourIndex: Int get() = when {
        workoutDurationHours <= HomeViewModel.SINGLE_HOUR -> startIndex
        activeWorkoutTab == WorkoutTab.COLDEST -> coldestHourIndex
        else -> warmestHourIndex
    }
    val activeHour: HourlyWeather? get() = hourlyWeather.getOrNull(activeHourIndex)
    val activeRecommendation: OutfitEntryWithDetails? get() = when {
        activeWorkoutTab == WorkoutTab.COLDEST || workoutDurationHours <= HomeViewModel.SINGLE_HOUR ->
            coldestRecommendation
        else -> warmestRecommendation
    }
    val activeDisplayTemp: Int get() =
        activeHour?.roundedReferenceTemp(useApparentTemperature) ?: 0

    /** The workout window's wettest rain class: what both recommendations were matched for. */
    val windowRainClass: RainClass get() = Recommendations.windowRainClass(workoutWindow, workoutDurationHours)

    /** The current hour's rounded reference temperature: what the activity grid and Explorer show. */
    val currentDisplayTemp: Int? get() = displayTempAt(0)

    /** The rounded reference temperature of the hour at [index], or null if there is none. */
    fun displayTempAt(index: Int): Int? =
        hourlyWeather.getOrNull(index)?.roundedReferenceTemp(useApparentTemperature)
}

@HiltViewModel
class HomeViewModel @Inject constructor(
    private val locationSource: LocationSource,
    private val forecast: Forecast,
    private val liveOutfitHandoffStore: LiveOutfitHandoffStore,
    private val outfitLogging: OutfitLogging,
    private val recommendations: Recommendations,
    private val preferencesManager: PreferencesManager,
    private val widgetForecastStore: WidgetForecastStore,
    private val widgetUpdater: WidgetUpdater,
    private val clock: Clock
) : ViewModel() {

    private val _uiState = MutableStateFlow(HomeUiState())
    val uiState: StateFlow<HomeUiState> = _uiState.asStateFlow()

    /**
     * The in-flight current-location request. A new request cancels it, so a slow stale result
     * (location + reverse geocode + weather) can never overwrite a more recent one.
     */
    private var locationJob: Job? = null

    /** A [catchUpWithClock] fetch is in flight; outfits worked out meanwhile keep the spinner up. */
    private var catchingUp = false

    init {
        // GPS is now the only source of location; kick off a fetch immediately.
        fetchCurrentLocationWeather()

        // A custom outfit saved in the live log wizard ends Home's flow like an accepted one.
        viewModelScope.launch {
            liveOutfitHandoffStore.outfitSaved.collect { saved ->
                if (saved && liveOutfitHandoffStore.takeSaved()) {
                    _uiState.value = _uiState.value.copy(acceptState = AcceptState.SAVED)
                }
            }
        }
        viewModelScope.launch {
            forecast.locationFlow.collect { location ->
                if (location != null) {
                    _uiState.value = _uiState.value.copy(selectedLocationName = location.name)
                }
            }
        }
        // selectedActivityType is deliberately not observed from preferences: a tile tap sets it
        // before the result step shows, and a late preference emission would overwrite that pick.
        viewModelScope.launch {
            preferencesManager.useApparentTemperature.collect { useApparent ->
                _uiState.value = _uiState.value.copy(useApparentTemperature = useApparent)
                refreshRecommendation()
            }
        }
    }

    fun selectActivityType(activityType: ActivityType, workoutDurationHours: Int = SINGLE_HOUR) {
        val duration = if (workoutDurationHours <= SINGLE_HOUR) SINGLE_HOUR
        else workoutDurationHours.coerceIn(MIN_LONG_WORKOUT_HOURS, MAX_LONG_WORKOUT_HOURS)
        // A widget tap can land on a Home kept alive since an earlier hour.
        val hours = currentDisplayWindow()
        val fetching = _uiState.value.isLoading || catchingUp
        _uiState.value = _uiState.value.copy(
            hourlyWeather = hours,
            isPreparingOutfit = true,
            // While weather is still on its way, the spinner keeps saying so.
            loadingMessage = if (fetching) _uiState.value.loadingMessage else PREPARING_MESSAGE,
            selectedActivityType = activityType,
            workoutDurationHours = duration,
            activeWorkoutTab = WorkoutTab.COLDEST,
            // A tile or widget tap always starts afresh, on the nearest hour.
            startTime = WorkoutStart.resolve(null, hours, duration, now()),
            coldestRecommendation = null,
            warmestRecommendation = null,
            isOutfitPending = false
        )
        viewModelScope.launch {
            preferencesManager.setSelectedActivityType(activityType)
            refreshRecommendation()
        }
    }

    fun selectWorkoutTab(tab: WorkoutTab) {
        _uiState.value = _uiState.value.copy(activeWorkoutTab = tab)
    }

    /**
     * Moves the workout's start [hours] later (or earlier, when negative), within the current hour
     * and the last start where the whole workout fits. The weather follows at once; the outfit
     * for the new window is pending until it is worked out.
     */
    fun shiftStart(hours: Int) {
        val state = _uiState.value
        if (state.hourlyWeather.isEmpty()) return
        val last = WorkoutStart.lastStartIndex(state.hourlyWeather, state.workoutDurationHours)
        val index = (state.startIndex + hours).coerceIn(0, last)
        if (index == state.startIndex) return
        _uiState.value = state.copy(
            startTime = state.hourlyWeather[index].time,
            activeWorkoutTab = WorkoutTab.COLDEST,
            isOutfitPending = true
        )
        viewModelScope.launch { refreshRecommendation() }
    }

    /**
     * Accept recommendation: saves a new outfit entry and schedules a rating notification.
     * [HomeUiState.acceptState] reports the outcome; a second accept while one is saving is ignored.
     */
    fun acceptRecommendation(recommendation: OutfitEntryWithDetails) {
        val state = _uiState.value
        // While the start's outfit is pending, the shown one belongs to the previous start.
        if (state.acceptState == AcceptState.SAVING || state.isOutfitPending) return
        val weather = state.activeHour
        val location = forecast.location
        if (weather == null || location == null) {
            _uiState.value = state.copy(acceptState = AcceptState.FAILED)
            return
        }
        _uiState.value = state.copy(acceptState = AcceptState.SAVING)
        viewModelScope.launch {
            val saved = try {
                outfitLogging.log(
                    hour = weather,
                    location = location,
                    activityType = state.selectedActivityType,
                    clothingItemIds = recommendation.clothingItems.map { it.id },
                    windowHours = state.workoutWindow,
                    mode = LogMode.LIVE
                )
                true
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                false
            }
            _uiState.value = _uiState.value.copy(
                acceptState = if (saved) AcceptState.SAVED else AcceptState.FAILED
            )
        }
    }

    /** Called once Home has shown a [AcceptState.SAVED] or [AcceptState.FAILED] outcome. */
    fun onAcceptHandled() {
        _uiState.value = _uiState.value.copy(acceptState = AcceptState.IDLE)
    }

    /**
     * Hands the shown hour over to the log wizard; false, with nothing handed over, while the
     * start's outfit is pending, since the shown outfit and hour may not match yet.
     */
    fun prepareCustomOutfit(): Boolean {
        if (_uiState.value.isOutfitPending) return false
        liveOutfitHandoffStore.set(buildHandoffPayload(prefillItemIds = emptyList()))
        return true
    }

    /** Like [prepareCustomOutfit], prefilled with the recommended outfit's items. */
    fun prepareEditOutfit(): Boolean {
        if (_uiState.value.isOutfitPending) return false
        val itemIds = _uiState.value.activeRecommendation?.clothingItems?.map { it.id } ?: emptyList()
        liveOutfitHandoffStore.set(buildHandoffPayload(prefillItemIds = itemIds))
        return true
    }

    private fun buildHandoffPayload(prefillItemIds: List<Long>) = LiveOutfitPayload(
        selectedHourTime = _uiState.value.activeHour?.time,
        activityType = _uiState.value.selectedActivityType,
        windowHours = _uiState.value.workoutWindow,
        prefillItemIds = prefillItemIds
    )

    private fun fetchCurrentLocationWeather() {
        locationJob?.cancel()
        locationJob = viewModelScope.launch {
            _uiState.value = _uiState.value.copy(
                isLoading = true,
                loadingMessage = "Determining location...",
                error = null
            )
            when (val result = locationSource.current()) {
                is LocationResult.Found ->
                    fetchWeather(result.place.lat, result.place.lon, result.place.displayName)
                LocationResult.PermissionDenied ->
                    failWithError(HomeError.PermissionDenied)
                is LocationResult.Unavailable -> failWithError(HomeError.LocationUnavailable(result.message))
            }
        }
    }

    private fun failWithError(error: HomeError) {
        _uiState.value = _uiState.value.copy(
            isLoading = false,
            isRefreshing = false,
            error = error
        )
    }

    private suspend fun fetchWeather(lat: Double, lon: Double, locationName: String) {
        // A pull to refresh keeps the shown outfit until the new one is ready.
        val keepOutfit = _uiState.value.isRefreshing
        _uiState.value = _uiState.value.copy(
            isLoading = !_uiState.value.isRefreshing,
            loadingMessage = "Loading weather data...",
            error = null
        )

        try {
            forecast.refresh(lat, lon, locationName)
            saveForWidget()
            val displayHours = forecast.displayWindow()
            _uiState.value = _uiState.value.copy(
                isLoading = false,
                isRefreshing = false,
                hourlyWeather = displayHours,
                startTime = resolveStart(displayHours),
                isPreparingOutfit = !keepOutfit,
                loadingMessage = PREPARING_MESSAGE,
                error = null
            )
            refreshRecommendation()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            _uiState.value = _uiState.value.copy(
                isLoading = false,
                isRefreshing = false,
                error = HomeError.WeatherFailed(e.message)
            )
        }
    }

    /** The widget follows the last place Home resolved; a failed save only leaves it on the previous one. */
    private suspend fun saveForWidget() {
        val location = forecast.location ?: return
        try {
            widgetForecastStore.save(location, forecast.hours.first())
            widgetUpdater.redraw()
        } catch (e: IOException) {
            // Keep showing the weather; the widget catches up on the next refresh.
        }
    }

    private suspend fun refreshRecommendation() {
        val activityType = _uiState.value.selectedActivityType
        val useApparent = _uiState.value.useApparentTemperature
        val duration = _uiState.value.workoutDurationHours
        val hours = _uiState.value.hourlyWeather
        val start = _uiState.value.startTime
        val isCurrent = {
            _uiState.value.selectedActivityType == activityType &&
                _uiState.value.workoutDurationHours == duration &&
                _uiState.value.hourlyWeather === hours &&
                _uiState.value.startTime == start
        }

        // Discarded if activityType, duration, the hours or the start changed while it queried:
        // a newer refresh is then on its way and settles the spinner instead.
        val window = recommendations.findForWorkoutWindow(
            activityType = activityType,
            hours = _uiState.value.workoutWindow,
            durationHours = duration,
            useApparent = useApparent,
            isCurrent = isCurrent
        )
        if (!isCurrent()) return

        // The window's coldest/warmest hours are derived from the state (HomeUiState.extremes).
        val state = _uiState.value.copy(isPreparingOutfit = catchingUp, isOutfitPending = false)
        _uiState.value = when {
            window == null -> state
            duration <= SINGLE_HOUR -> state.copy(coldestRecommendation = window.coldest)
            else -> state.copy(
                coldestRecommendation = window.coldest,
                warmestRecommendation = window.warmest
            )
        }
    }

    /** Called when the screen resumes; retries weather load if a permission error is showing. */
    fun onLocationPermissionMaybeGranted() {
        if (_uiState.value.error == HomeError.PermissionDenied) {
            refreshWeather()
        }
    }

    /**
     * Called when the screen resumes: moves the shown hours up to the current clock hour, first
     * fetching a new forecast if the known one is [Forecast.STALE_AFTER] old. The outfit stays
     * hidden until it matches; a failed fetch falls back to the known forecast.
     */
    fun catchUpWithClock() {
        val state = _uiState.value
        val location = forecast.location
        // Nothing shown yet, or a fetch is already on its way.
        if (location == null || state.isLoading || state.isRefreshing || catchingUp) return
        val stale = forecast.isStale()
        val hourMoved = currentDisplayWindow().firstOrNull()?.time != state.hourlyWeather.firstOrNull()?.time
        if (!stale && !hourMoved) return

        _uiState.value = state.copy(
            isPreparingOutfit = true,
            loadingMessage = if (stale) "Updating weather..." else PREPARING_MESSAGE
        )
        if (stale) catchingUp = true
        viewModelScope.launch {
            if (stale) {
                try {
                    forecast.refresh(location.lat, location.lon, location.name)
                    saveForWidget()
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    // Offline: the known forecast, moved up to the current hour, still serves.
                } finally {
                    catchingUp = false
                }
            }
            val hours = currentDisplayWindow()
            val start = resolveStart(hours)
            val tab = _uiState.value.activeWorkoutTab
            _uiState.value = _uiState.value.copy(
                hourlyWeather = hours,
                startTime = start,
                // A start that had to move gets a new window, so its coldest hour comes first.
                activeWorkoutTab = if (start == _uiState.value.startTime) tab else WorkoutTab.COLDEST
            )
            refreshRecommendation()
        }
    }

    /** The shown start over new [hours]: kept while still valid, else moved (see [WorkoutStart.resolve]). */
    private fun resolveStart(hours: List<HourlyWeather>): LocalDateTime? = WorkoutStart.resolve(
        _uiState.value.startTime, hours, _uiState.value.workoutDurationHours, now()
    )

    private fun now(): LocalDateTime = LocalDateTime.now(clock)

    /** The forecast's window from the current clock hour, or the shown hours while none is known. */
    private fun currentDisplayWindow(): List<HourlyWeather> =
        if (forecast.location == null) _uiState.value.hourlyWeather else forecast.displayWindow()

    fun refreshWeather() {
        viewModelScope.launch {
            _uiState.value = _uiState.value.copy(isRefreshing = true)
            val location = forecast.location
            if (location != null) {
                fetchWeather(location.lat, location.lon, location.name)
            } else {
                fetchCurrentLocationWeather()
            }
        }
    }

    companion object {
        /** A workout of one hour needs no long-workout picker. */
        const val SINGLE_HOUR = 1
        const val MIN_LONG_WORKOUT_HOURS = 2
        const val MAX_LONG_WORKOUT_HOURS = WorkoutDuration.MAX_HOURS
        const val DEFAULT_LONG_WORKOUT_HOURS = MIN_LONG_WORKOUT_HOURS

        private const val PREPARING_MESSAGE = "Finding your outfit..."
    }
}
