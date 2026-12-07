package com.example.simulation

import android.os.SystemClock
import com.example.geo.WorldMapDocument
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlin.math.min

/**
 * FPS-independent simulation core engine (Stage 1 + Stage 2 registry).
 *
 * - Owns the single source of truth GameState.
 * - Accumulates monotonic real time scaled by speed (1x = 1 day per 5.0 real seconds).
 * - Clamps per-step delta (<= 0.25s) and per-step ticks (<= 4) so FPS drops never speed up
 *   or distort simulation time.
 * - Freezes cleanly when app enters background and discards background elapsed time on resume.
 */
class SimulationEngine(
    val registry: TickSystemRegistry = TickSystemRegistry().apply {
        register(EconomySystem())
    },
    private val onAutosaveRequested: (GameState) -> Unit = {}
) {

    private val _gameState = MutableStateFlow(GameState())
    val gameState: StateFlow<GameState> = _gameState.asStateFlow()

    private var clockJob: Job? = null
    private var accumulatorSec: Double = 0.0
    private var lastMonotonicNanos: Long = 0L
    private var isAppForeground: Boolean = true
    private var ticksSinceLastAutosave: Long = 0L
    private var hasUnsavedChanges: Boolean = false

    fun initializeNewMatch(doc: WorldMapDocument) {
        val countriesMap = buildCountryMap(doc, existing = emptyMap(), playerCountryId = null)
        accumulatorSec = 0.0
        ticksSinceLastAutosave = 0L
        hasUnsavedChanges = false
        _gameState.value = GameState(
            saveVersion = SimulationConfig.CURRENT_SAVE_VERSION,
            playerCountryId = null, // Neutral start — never auto-select a player country
            selectedCountryId = null,
            calendar = SimCalendarDate.INITIAL,
            isPaused = true,
            speed = SimSpeed.X1,
            tickCount = 0L,
            lastProcessedYearMonth = SimCalendarDate.INITIAL.yearMonthKey,
            initialDataVersion = SimulationConfig.INITIAL_DATA_VERSION,
            countries = countriesMap
        )
    }

    fun restoreSavedMatch(savedState: GameState, doc: WorldMapDocument) {
        val synced = buildCountryMap(doc, existing = savedState.countries, playerCountryId = savedState.playerCountryId)
        val validPlayer = savedState.playerCountryId?.takeIf { synced.containsKey(it) }
        val validSelected = savedState.selectedCountryId?.takeIf { synced.containsKey(it) }
        accumulatorSec = 0.0
        ticksSinceLastAutosave = 0L
        hasUnsavedChanges = false
        _gameState.value = savedState.copy(
            saveVersion = SimulationConfig.CURRENT_SAVE_VERSION,
            playerCountryId = validPlayer,
            selectedCountryId = validSelected,
            countries = synced
        )
    }

    /**
     * Seamlessly merges newly upgraded Natural Earth 1:110m countries into an active match
     * without erasing match progress, player country, or existing economies.
     */
    fun syncCountriesWithDocument(doc: WorldMapDocument) {
        val current = _gameState.value
        val merged = buildCountryMap(doc, existing = current.countries, playerCountryId = current.playerCountryId)
        _gameState.value = current.copy(countries = merged)
    }

    fun startClock(scope: CoroutineScope) {
        if (clockJob?.isActive == true) return
        lastMonotonicNanos = SystemClock.elapsedRealtimeNanos()
        clockJob = scope.launch(Dispatchers.Default) {
            while (isActive) {
                delay(SimulationConfig.CLOCK_POLL_MS)
                val now = SystemClock.elapsedRealtimeNanos()
                if (!isAppForeground) {
                    lastMonotonicNanos = now
                    continue
                }
                val dtSec = if (lastMonotonicNanos > 0L) {
                    (now - lastMonotonicNanos) / 1_000_000_000.0
                } else {
                    0.0
                }
                lastMonotonicNanos = now
                if (dtSec > 0.0) {
                    advanceByElapsedSeconds(dtSec)
                }
            }
        }
    }

    fun stopClock() {
        clockJob?.cancel()
        clockJob = null
    }

    /**
     * Called when app pauses or enters background: suspends accumulation immediately
     * and triggers a safe autosave if any progress changed.
     */
    fun onAppBackgrounded() {
        isAppForeground = false
        lastMonotonicNanos = 0L
        val current = _gameState.value
        if (hasUnsavedChanges && current.countries.isNotEmpty()) {
            hasUnsavedChanges = false
            ticksSinceLastAutosave = 0L
            onAutosaveRequested(current)
        }
    }

    /**
     * Called when app resumes: resets monotonic reference so background wall-clock time
     * is NEVER converted into simulated days.
     */
    fun onAppResumed() {
        lastMonotonicNanos = SystemClock.elapsedRealtimeNanos()
        isAppForeground = true
    }

    fun setPaused(paused: Boolean) {
        val current = _gameState.value
        if (current.isPaused == paused) return
        val next = current.copy(isPaused = paused)
        _gameState.value = next
        if (paused && hasUnsavedChanges) {
            hasUnsavedChanges = false
            ticksSinceLastAutosave = 0L
            onAutosaveRequested(next)
        } else if (!paused) {
            lastMonotonicNanos = SystemClock.elapsedRealtimeNanos()
        }
    }

    fun togglePause() = setPaused(!_gameState.value.isPaused)

    fun setSpeed(speed: SimSpeed) {
        val current = _gameState.value
        if (current.speed == speed) return
        _gameState.value = current.copy(speed = speed)
        hasUnsavedChanges = true
    }

    fun selectCountry(countryId: String?) {
        val current = _gameState.value
        val valid = countryId?.takeIf { current.countries.containsKey(it) }
        if (current.selectedCountryId == valid) return
        _gameState.value = current.copy(selectedCountryId = valid)
    }

    fun assumeGovernment(countryId: String) {
        val current = _gameState.value
        if (!current.countries.containsKey(countryId)) return
        val updated = LinkedHashMap<String, CountrySimState>(current.countries.size)
        for ((id, c) in current.countries) {
            val isPlayer = (id == countryId)
            updated[id] = if (c.isPlayerCountry == isPlayer) c else c.copy(isPlayerCountry = isPlayer)
        }
        val next = current.copy(
            playerCountryId = countryId,
            selectedCountryId = countryId,
            countries = updated
        )
        _gameState.value = next
        hasUnsavedChanges = false
        ticksSinceLastAutosave = 0L
        onAutosaveRequested(next)
    }

    fun setPlayerTaxRate(newTaxRate: Double) {
        val current = _gameState.value
        val playerId = current.playerCountryId ?: return
        val country = current.countries[playerId] ?: return
        val clamped = newTaxRate.coerceIn(EconomyConfig.MIN_TAX_RATE, EconomyConfig.MAX_TAX_RATE)
        if (kotlin.math.abs(country.economy.taxRate - clamped) < 0.0005) return

        val previewRev = EconomySystem.previewMonthlyRevenue(country.economy, clamped)
        val updatedEcon = country.economy.copy(
            taxRate = clamped,
            revenue = previewRev,
            budgetBalance = previewRev.total - country.economy.expenses.total
        )
        val updatedMap = HashMap(current.countries)
        updatedMap[playerId] = country.copy(economy = updatedEcon)
        val next = current.copy(countries = updatedMap)
        _gameState.value = next
        hasUnsavedChanges = true
        onAutosaveRequested(next)
    }

    fun markSavedTimestamp(epochMs: Long) {
        val current = _gameState.value
        _gameState.value = current.copy(lastSavedAtEpochMs = epochMs)
    }

    /**
     * Pure deterministic tick advancement driven by real elapsed seconds (fully FPS-independent).
     * Exposed internally/publicly for exact unit testing across simulated frame rates.
     *
     * @return number of simulated daily ticks executed in this step.
     */
    fun advanceByElapsedSeconds(rawDeltaSec: Double): Int {
        if (!rawDeltaSec.isFinite() || rawDeltaSec <= 0.0) return 0
        val current = _gameState.value
        if (current.isPaused || current.countries.isEmpty()) return 0

        val clampedDelta = min(rawDeltaSec, SimulationConfig.MAX_DELTA_SEC)
        accumulatorSec += clampedDelta * current.speed.multiplier

        var ticksExecuted = 0
        var working = current
        while (accumulatorSec >= SimulationConfig.BASE_TICK_DURATION_SEC &&
            ticksExecuted < SimulationConfig.MAX_TICKS_PER_STEP
        ) {
            accumulatorSec -= SimulationConfig.BASE_TICK_DURATION_SEC
            working = executeSingleDayTick(working)
            ticksExecuted++
        }

        if (ticksExecuted > 0) {
            _gameState.value = working
            hasUnsavedChanges = true
            ticksSinceLastAutosave += ticksExecuted
            if (ticksSinceLastAutosave >= SimulationConfig.AUTOSAVE_INTERVAL_DAYS) {
                ticksSinceLastAutosave = 0L
                hasUnsavedChanges = false
                onAutosaveRequested(working)
            }
        }
        return ticksExecuted
    }

    private fun executeSingleDayTick(state: GameState): GameState {
        val prevDate = state.calendar
        val nextDate = prevDate.nextDay()
        val nextTick = state.tickCount + 1L
        val context = SimTickContext(
            previousDate = prevDate,
            currentDate = nextDate,
            tickCount = nextTick,
            isNewMonth = (nextDate.month != prevDate.month || nextDate.year != prevDate.year),
            isNewYear = (nextDate.year != prevDate.year)
        )
        val advanced = state.copy(
            calendar = nextDate,
            tickCount = nextTick
        )
        return registry.dispatchTick(advanced, context)
    }

    private fun buildCountryMap(
        doc: WorldMapDocument,
        existing: Map<String, CountrySimState>,
        playerCountryId: String?
    ): Map<String, CountrySimState> {
        val map = LinkedHashMap<String, CountrySimState>(doc.countries.size)
        for (country in doc.countries) {
            val prev = existing[country.id]
            val reliablePop = country.pop.takeIf { it > 0L }
            if (prev != null) {
                map[country.id] = prev.copy(
                    displayName = country.name,
                    isPlayerCountry = (country.id == playerCountryId),
                    population = reliablePop ?: prev.population
                )
            } else {
                val flags = HashSet<String>(2).apply {
                    add("playable")
                    if (country.id == "ATA" || country.id == "GRL") add("polar_territory")
                }
                map[country.id] = CountrySimState(
                    countryId = country.id,
                    displayName = country.name,
                    isPlayerCountry = (country.id == playerCountryId),
                    population = reliablePop,
                    initialDataVersion = SimulationConfig.INITIAL_DATA_VERSION,
                    flags = flags,
                    economy = EconomySystem.createInitialEconomy(country)
                )
            }
        }
        return map
    }
}
