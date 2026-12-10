package com.example.simulation

import java.util.Locale
import java.util.UUID

/**
 * Centralized simulation core parameters (Stage 1 of 12).
 * All tick timings, speed multipliers, save versions, and catch-up limits live here.
 */
object SimulationConfig {
    const val CURRENT_SAVE_VERSION = 8
    const val STAGE_7_SAVE_VERSION = 7
    const val STAGE_6_SAVE_VERSION = 6
    const val STAGE_5_SAVE_VERSION = 5
    const val STAGE_4_SAVE_VERSION = 4
    const val STAGE_3_SAVE_VERSION = 3
    const val STAGE_2_SAVE_VERSION = 2
    const val STAGE_1_SAVE_VERSION = 1

    const val INITIAL_YEAR = 2026
    const val INITIAL_MONTH = 1
    const val INITIAL_DAY = 1

    /** Confirmed base cadence: 1 simulated day per 5.0 real seconds at 1x speed. */
    const val BASE_TICK_DURATION_SEC = 5.0

    /** Real-time delta cap per step prevents massive jumps after stutters or pauses. */
    const val MAX_DELTA_SEC = 0.25

    /** Maximum simulated ticks allowed in a single simulation step. */
    const val MAX_TICKS_PER_STEP = 4

    /** Internal coroutine clock polling interval (decoupled from rendering FPS). */
    const val CLOCK_POLL_MS = 50L

    /** Periodic safe autosave interval in simulated days while running. */
    const val AUTOSAVE_INTERVAL_DAYS = 7L

    const val INITIAL_DATA_VERSION = "orbe_sim_init_v1"
}

/**
 * Gregorian simulated calendar date independent of device wall clock.
 */
data class SimCalendarDate(
    val year: Int,
    val month: Int,
    val day: Int
) {
    val yearMonthKey: Int
        get() = year * 100 + month

    fun nextDay(): SimCalendarDate {
        val dim = daysInMonth(year, month)
        return when {
            day < dim -> copy(day = day + 1)
            month < 12 -> SimCalendarDate(year, month + 1, 1)
            else -> SimCalendarDate(year + 1, 1, 1)
        }
    }

    fun formatPtBr(): String = String.format(Locale.US, "%02d/%02d/%04d", day, month, year)

    companion object {
        val INITIAL = SimCalendarDate(
            year = SimulationConfig.INITIAL_YEAR,
            month = SimulationConfig.INITIAL_MONTH,
            day = SimulationConfig.INITIAL_DAY
        )

        fun isLeapYear(year: Int): Boolean =
            (year % 4 == 0 && year % 100 != 0) || (year % 400 == 0)

        fun daysInMonth(year: Int, month: Int): Int = when (month) {
            1, 3, 5, 7, 8, 10, 12 -> 31
            4, 6, 9, 11 -> 30
            2 -> if (isLeapYear(year)) 29 else 28
            else -> 30
        }

        fun isValid(year: Int, month: Int, day: Int): Boolean {
            if (year < 1900 || year > 9999) return false
            if (month !in 1..12) return false
            return day in 1..daysInMonth(year, month)
        }
    }
}

enum class SimSpeed(val label: String, val multiplier: Double) {
    X1("Normal", 1.0),
    X2("2x", 2.0);

    companion object {
        fun fromNameOrDefault(name: String?): SimSpeed = when (name) {
            "X1", "NORMAL" -> X1
            "X2", "X5", "X10", "FAST" -> X2
            else -> X1
        }
    }
}

/**
 * Deterministic ordered phases reserved for ORBE's 12-stage roadmap.
 * Only ECONOMY (Stage 2) is active in this milestone; stages 3..11 remain extension points.
 */
enum class SimSystemPhase(val order: Int) {
    ECONOMY(2),
    GOVERNMENT(3),
    POPULATION(4),
    POLITICS(5),
    INFRASTRUCTURE(6),
    TRADE(7),
    DIPLOMACY(8),
    MILITARY(9),
    WAR(10),
    COUNTRY_AI(11),
    EVENT(12)
}

/**
 * Context passed to registered tick systems on each simulated day tick.
 */
data class SimTickContext(
    val previousDate: SimCalendarDate,
    val currentDate: SimCalendarDate,
    val tickCount: Long,
    val isNewMonth: Boolean,
    val isNewYear: Boolean
)

/**
 * Extensible contract for deterministic simulation systems registered in TickSystemRegistry.
 */
interface SimTickSystem {
    val phase: SimSystemPhase
    val systemId: String
    fun onTick(state: GameState, context: SimTickContext): GameState
}

/**
 * Ordered registry for simulation tick systems (Stages 2..11).
 */
class TickSystemRegistry {
    private val systems = ArrayList<SimTickSystem>(10)

    fun register(system: SimTickSystem) {
        systems.removeAll { it.phase == system.phase && it.systemId == system.systemId }
        systems.add(system)
        systems.sortBy { it.phase.order }
    }

    fun registeredPhases(): List<SimSystemPhase> = systems.map { it.phase }

    fun dispatchTick(state: GameState, context: SimTickContext): GameState {
        var current = state
        for (i in systems.indices) {
            current = systems[i].onTick(current, context)
        }
        return current
    }
}

/**
 * Strongly typed placeholder markers reserving per-country extension slots for Stages 3..11
 * without implementing premature mechanics or using untyped Any fields.
 */
data class CountrySimExtensions(
    val governmentPlaceholder: String? = null,
    val populationPlaceholder: String? = null,
    val infrastructurePlaceholder: String? = null,
    val tradePlaceholder: String? = null,
    val diplomacyPlaceholder: String? = null,
    val militaryPlaceholder: String? = null
)

/**
 * Typed simulation state for a single country, anchored 1:1 to the stable geographic countryId.
 */
data class CountrySimState(
    val countryId: String,
    val displayName: String,
    val isPlayerCountry: Boolean = false,
    /** Reliable population from Natural Earth POP_EST; null when unavailable (never fabricated). */
    val population: Long? = null,
    val initialDataVersion: String = SimulationConfig.INITIAL_DATA_VERSION,
    val flags: Set<String> = emptySet(),
    val economy: EconomyState,
    val government: GovernmentState,
    val populationState: PopulationState,
    val trade: TradeState = TradeState(countryId = countryId),
    val development: NationalDevelopmentState = NationalDevelopmentState(countryId = countryId),
    val extensions: CountrySimExtensions = CountrySimExtensions()
)

/**
 * Single source of truth for an ORBE strategic simulation session.
 * Completely independent from camera, shaders, textures, and Jetpack Compose UI.
 */
data class GameState(
    val saveVersion: Int = SimulationConfig.CURRENT_SAVE_VERSION,
    val matchId: String = UUID.randomUUID().toString(),
    val playerCountryId: String? = null,
    val selectedCountryId: String? = null,
    val presidentName: String = "",
    val presidentAvatarId: Int = 1,
    val calendar: SimCalendarDate = SimCalendarDate.INITIAL,
    val isPaused: Boolean = true,
    val speed: SimSpeed = SimSpeed.X1,
    val tickCount: Long = 0L,
    /** Tracks last yearMonth (YYYYMM) processed by monthly systems to prevent duplicate runs. */
    val lastProcessedYearMonth: Int = SimCalendarDate.INITIAL.yearMonthKey,
    val initialDataVersion: String = SimulationConfig.INITIAL_DATA_VERSION,
    val lastSavedAtEpochMs: Long = 0L,
    val countries: Map<String, CountrySimState> = emptyMap(),
    val worldMarket: WorldMarketState = WorldMarketState(),
    val diplomacy: DiplomacyWorldState = DiplomacyWorldState(),
    val unitedNations: UnitedNationsState = UnitedNationsState(),
    val notifications: List<ActionNotification> = emptyList()
) {
    val playerCountry: CountrySimState?
        get() = playerCountryId?.let { countries[it] }
}

enum class AutosaveBadgeState {
    IDLE,
    SAVING,
    SAVED,
    ERROR
}

data class SaveRecoveryNotice(
    val message: String,
    val isFatalToActiveSave: Boolean,
    val canStartFreshPreservingCorrupt: Boolean = false
)
