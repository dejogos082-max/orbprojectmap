package com.example.simulation

import java.util.Locale
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.roundToLong

/**
 * Centralized parameters, bounds, and data provenance tags for Stage 4:
 * Population, Demographics & Society.
 *
 * Units & contracts:
 * - Population counts (totalPopulation, ageGroups, laborForce, employed, unemployed, births, deaths, migration):
 *   Exact integer person counts (Long >= 0, except migrationBalance which is signed Long).
 * - Demographic & labor rates (populationGrowthRate, laborParticipationRate, employmentRate, unemploymentRate):
 *   Decimal fractions (e.g. 0.065 = 6.5%).
 * - Social indices (healthIndex, educationIndex, livingStandardIndex):
 *   Bounded gameplay indices strictly within [0.0, 100.0].
 * - povertyRate:
 *   Bounded percentage strictly within [0.0, 100.0].
 * - Period: Monthly, aligned 1:1 to Stage 1 calendar and Stage 2/3 monthly ticks (never per frame).
 */
object PopulationConfig {
    const val POPULATION_VERSION = 1

    const val DATA_SOURCE_NATURAL_EARTH =
        "População base: Natural Earth 1:110m POP_EST (Domínio Público) · taxas e índices: cenário ORBE v1"
    const val DATA_SOURCE_SCENARIO_FALLBACK =
        "Estimativa de cenário ORBE v1 (território sem população base no dataset)"

    const val INDEX_MIN = 0.0
    const val INDEX_MAX = 100.0

    /** Annualized natural vital rate bounds (prevent runaway explosion or collapse). */
    const val MIN_BIRTH_RATE_ANNUAL = 0.0055
    const val MAX_BIRTH_RATE_ANNUAL = 0.0380
    const val MIN_DEATH_RATE_ANNUAL = 0.0042
    const val MAX_DEATH_RATE_ANNUAL = 0.0220

    /** Working-age (15-64) labor force participation bounds. */
    const val MIN_PARTICIPATION_RATE = 0.48
    const val MAX_PARTICIPATION_RATE = 0.78

    /** Unemployment rate bounds relative to labor force (never negative, never > 100%). */
    const val MIN_UNEMPLOYMENT_RATE = 0.022
    const val MAX_UNEMPLOYMENT_RATE = 0.340

    /** Smooth per-month variation caps preventing abrupt jumps. */
    const val MAX_SOCIAL_INDEX_DELTA_PER_MONTH = 1.35
    const val MAX_POVERTY_DELTA_PER_MONTH = 1.15
    const val MAX_UNEMPLOYMENT_DELTA_PER_MONTH = 0.0065

    /** Bounded cross-system modifiers (prevent circular runaway with Stages 2 & 3). */
    const val MAX_ECON_GROWTH_MODIFIER = 0.0075
    const val MIN_ECON_GROWTH_MODIFIER = -0.0075
    const val MAX_GOV_APPROVAL_MODIFIER = 0.85
    const val MAX_GOV_STABILITY_MODIFIER = 0.75

    /** Maximum retained monthly history records per country (5 years). */
    const val MAX_HISTORY_MONTHS = 60

    /** Migration is prepared with global-population conservation and disabled by default. */
    const val DEFAULT_MIGRATION_ENABLED = false
    const val MAX_MIGRATION_SHARE_PER_MONTH = 0.00045

    fun formatPopulation(count: Long): String {
        val safe = max(0L, count)
        return when {
            safe >= 1_000_000_000L ->
                "${String.format(Locale.US, "%.2f", safe / 1_000_000_000.0).replace('.', ',')} bi"
            safe >= 1_000_000L ->
                "${String.format(Locale.US, "%.2f", safe / 1_000_000.0).replace('.', ',')} mi"
            safe >= 1_000L ->
                "${String.format(Locale.US, "%.1f", safe / 1_000.0).replace('.', ',')} mil"
            else -> safe.toString()
        }
    }

    fun formatSignedCount(delta: Long): String {
        val sign = when {
            delta > 0L -> "+"
            delta < 0L -> "-"
            else -> ""
        }
        return "$sign${formatPopulation(abs(delta))}"
    }

    fun formatPercent(fraction: Double, signed: Boolean = false): String {
        val safe = if (fraction.isFinite()) fraction * 100.0 else 0.0
        val prefix = if (signed && safe > 0.005) "+" else ""
        return "$prefix${String.format(Locale.US, "%.1f", safe).replace('.', ',')}%"
    }

    fun formatIndex(index0to100: Double): String {
        val safe = if (index0to100.isFinite()) index0to100.coerceIn(INDEX_MIN, INDEX_MAX) else 0.0
        return String.format(Locale.US, "%.0f/100", safe)
    }

    fun formatPovertyPercent(poverty0to100: Double): String {
        val safe = if (poverty0to100.isFinite()) poverty0to100.coerceIn(INDEX_MIN, INDEX_MAX) else 0.0
        return "${String.format(Locale.US, "%.1f", safe).replace('.', ',')}%"
    }
}

/**
 * Three-band demographic cohort structure (0-14, 15-64, 65+).
 * Invariant: all bands >= 0L and age0to14 + age15to64 + age65Plus == totalPopulation.
 */
data class AgeGroupDistribution(
    val age0to14: Long,
    val age15to64: Long,
    val age65Plus: Long
) {
    val total: Long
        get() = age0to14 + age15to64 + age65Plus

    val share0to14: Double
        get() = if (total > 0L) age0to14.toDouble() / total.toDouble() else 0.0

    val share15to64: Double
        get() = if (total > 0L) age15to64.toDouble() / total.toDouble() else 0.0

    val share65Plus: Double
        get() = if (total > 0L) age65Plus.toDouble() / total.toDouble() else 0.0

    companion object {
        /**
         * Builds a non-negative distribution whose bands sum to EXACTLY [totalPopulation].
         */
        fun fromShares(
            totalPopulation: Long,
            youngShare: Double,
            elderlyShare: Double
        ): AgeGroupDistribution {
            val safeTotal = max(0L, totalPopulation)
            if (safeTotal == 0L) return AgeGroupDistribution(0L, 0L, 0L)

            val yShare = youngShare.coerceIn(0.08, 0.50)
            val eShare = elderlyShare.coerceIn(0.02, 0.36)
            val clampedElder = minOf(eShare, 0.85 - yShare).coerceAtLeast(0.02)

            val young = (safeTotal.toDouble() * yShare).roundToLong().coerceIn(0L, safeTotal)
            val elderly = (safeTotal.toDouble() * clampedElder).roundToLong().coerceIn(0L, safeTotal - young)
            val working = (safeTotal - young - elderly).coerceAtLeast(0L)
            return AgeGroupDistribution(
                age0to14 = young,
                age15to64 = working,
                age65Plus = elderly
            )
        }

        /**
         * Reconciles any raw/deserialized bands to be non-negative and sum strictly to [targetTotal].
         */
        fun reconcile(
            rawYoung: Long,
            rawWorking: Long,
            rawElderly: Long,
            targetTotal: Long
        ): AgeGroupDistribution {
            val safeTarget = max(0L, targetTotal)
            if (safeTarget == 0L) return AgeGroupDistribution(0L, 0L, 0L)

            val y = max(0L, rawYoung)
            val w = max(0L, rawWorking)
            val e = max(0L, rawElderly)
            val rawSum = y + w + e
            if (rawSum == safeTarget) {
                return AgeGroupDistribution(y, w, e)
            }
            if (rawSum <= 0L) {
                return fromShares(safeTarget, 0.24, 0.11)
            }
            val scale = safeTarget.toDouble() / rawSum.toDouble()
            val ny = (y * scale).roundToLong().coerceIn(0L, safeTarget)
            val ne = (e * scale).roundToLong().coerceIn(0L, safeTarget - ny)
            val nw = (safeTarget - ny - ne).coerceAtLeast(0L)
            return AgeGroupDistribution(ny, nw, ne)
        }
    }
}

data class MonthlyPopulationRecord(
    val yearMonth: Int,
    val totalPopulation: Long,
    val births: Long,
    val deaths: Long,
    val migrationBalance: Long,
    val unemploymentRate: Double,
    val livingStandardIndex: Double,
    val povertyRate: Double
)

/**
 * Full Stage 4 national demographic & social state anchored 1:1 to a stable countryId.
 */
data class PopulationState(
    val countryId: String,
    val totalPopulation: Long,
    /** Annualized population growth rate fraction (e.g. 0.0085 = +0.85%/yr). */
    val populationGrowthRate: Double,
    /** Births recorded in the most recent monthly period. */
    val birthsPerPeriod: Long,
    /** Deaths recorded in the most recent monthly period. */
    val deathsPerPeriod: Long,
    val ageGroups: AgeGroupDistribution,
    /** Share of 15-64 working-age population participating in the labor force. */
    val laborParticipationRate: Double,
    val laborForce: Long,
    val employedPopulation: Long,
    val unemployedPopulation: Long,
    /** Employed / LaborForce fraction within [0.0, 1.0]. */
    val employmentRate: Double,
    /** Unemployed / LaborForce fraction within [0.0, 1.0]. */
    val unemploymentRate: Double,
    /** Aggregate gameplay health index [0.0, 100.0]. */
    val healthIndex: Double,
    /** Aggregate gameplay education index [0.0, 100.0]. */
    val educationIndex: Double,
    /** Aggregate gameplay living standard index [0.0, 100.0]. */
    val livingStandardIndex: Double,
    /** Aggregate gameplay poverty percentage [0.0, 100.0]. */
    val povertyRate: Double,
    val migrationEnabled: Boolean = PopulationConfig.DEFAULT_MIGRATION_ENABLED,
    /** Net monthly migration balance (0L when disabled; global sum == 0L when enabled). */
    val migrationBalance: Long = 0L,
    /** Tracks last YYYYMM processed by PopulationSystem so reloads never double-step. */
    val lastPopulationProcessedYearMonth: Int = SimCalendarDate.INITIAL.yearMonthKey,
    val history: List<MonthlyPopulationRecord> = emptyList(),
    val populationVersion: Int = PopulationConfig.POPULATION_VERSION,
    val dataSource: String = PopulationConfig.DATA_SOURCE_NATURAL_EARTH,
    val isScenarioFallbackPopulation: Boolean = false
)

/**
 * Bounded modifier passed into Stage 2 EconomySystem (employment/human-capital productivity).
 * Strictly capped to avoid circular runaway or GDP duplication.
 */
data class PopulationEconomicModifiers(
    val annualRealGrowthDelta: Double = 0.0
)

/**
 * Bounded social modifier passed into Stage 3 GovernmentSystem (Approval & Stability).
 * Strictly capped within Stage 3's existing monthly limits.
 */
data class PopulationGovernmentModifiers(
    val monthlyApprovalDelta: Double = 0.0,
    val monthlyStabilityDelta: Double = 0.0
)
