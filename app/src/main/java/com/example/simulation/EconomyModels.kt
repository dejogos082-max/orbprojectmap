package com.example.simulation

import java.util.Locale
import kotlin.math.abs

/**
 * Centralized parameters & bounds for Stage 2 National Economy.
 *
 * Units:
 * - Monetary amounts (gdp, realGdp, treasury, revenue, expenses, publicDebt):
 *   Millions of Orbes (OB$). Example: 1_500_000.0 = OB$ 1,50 tri.
 * - Rates (taxRate, inflationRate, economicGrowthRate, debtInterestRate):
 *   Annualized decimal fractions (e.g. 0.26 = 26.0%, 0.03 = 3.0%).
 * - Economic cycle: Monthly (processed strictly once per calendar month transition).
 *
 * Prototype data honesty:
 * Initial economic values are deterministic game-scenario estimates derived from
 * available geographic population/area scales and are clearly marked via DATA_ORIGIN.
 */
object EconomyConfig {
    const val ECONOMY_VERSION = 1
    const val DATA_ORIGIN = "scenario_prototype_estimate_v1"

    const val MIN_TAX_RATE = 0.10
    const val MAX_TAX_RATE = 0.55
    const val DEFAULT_TAX_RATE = 0.26
    const val NEUTRAL_TAX_RATE = 0.26

    const val MIN_REAL_GROWTH_ANNUAL = -0.06
    const val MAX_REAL_GROWTH_ANNUAL = 0.075
    const val BASE_REAL_GROWTH_ANNUAL = 0.022

    const val MIN_INFLATION_ANNUAL = -0.02
    const val MAX_INFLATION_ANNUAL = 0.24
    const val TARGET_INFLATION_ANNUAL = 0.028

    const val MIN_INTEREST_RATE_ANNUAL = 0.018
    const val MAX_INTEREST_RATE_ANNUAL = 0.18
    const val BASE_INTEREST_RATE_ANNUAL = 0.032

    /** Share of monthly surplus automatically directed to amortizing existing public debt. */
    const val SURPLUS_DEBT_PAYDOWN_SHARE = 0.35

    /** Maximum retained monthly history records per country (5 years). */
    const val MAX_HISTORY_MONTHS = 60

    /** Hard numerical ceilings preventing overflow or unrealistic runaway growth. */
    const val MIN_GDP_MILLIONS = 25.0
    const val MAX_GDP_MILLIONS = 1.0e11
    const val MAX_DEBT_TO_GDP_RATIO = 3.5

    /** Aggregate baseline expense shares relative to monthly GDP (configurable scenario weights). */
    const val EXPENSE_ADMIN_GDP_SHARE = 0.052
    const val EXPENSE_SERVICES_GDP_SHARE = 0.098
    const val EXPENSE_INFRA_MAINT_GDP_SHARE = 0.042
    const val EXPENSE_DEFENSE_GDP_SHARE = 0.024
    const val EXPENSE_OTHER_GDP_SHARE = 0.016

    fun formatOrbes(millions: Double, signed: Boolean = false): String {
        val safe = if (millions.isFinite()) millions else 0.0
        val sign = when {
            safe < -0.0001 -> "-"
            signed && safe > 0.0001 -> "+"
            else -> ""
        }
        val v = abs(safe)
        return when {
            v >= 1_000_000.0 -> "${sign}OB$ ${String.format(Locale.US, "%.2f", v / 1_000_000.0).replace('.', ',')} tri"
            v >= 1_000.0 -> "${sign}OB$ ${String.format(Locale.US, "%.2f", v / 1_000.0).replace('.', ',')} bi"
            v >= 1.0 -> "${sign}OB$ ${String.format(Locale.US, "%.1f", v).replace('.', ',')} mi"
            else -> "${sign}OB$ ${String.format(Locale.US, "%.2f", v).replace('.', ',')} mi"
        }
    }

    fun formatPercent(rate: Double, signed: Boolean = false): String {
        val safe = if (rate.isFinite()) rate * 100.0 else 0.0
        val prefix = if (signed && safe > 0.005) "+" else ""
        return "$prefix${String.format(Locale.US, "%.1f", safe).replace('.', ',')}%"
    }
}

enum class NationalResourceType(
    val stableId: String,
    val labelPt: String,
    val categoryPt: String,
    val unitLabel: String,
    val baseUnitValueMillions: Double,
    val isEssential: Boolean
) {
    ENERGY(
        stableId = "commodity_energy",
        labelPt = "Energia",
        categoryPt = "Essencial",
        unitLabel = "un",
        baseUnitValueMillions = 0.45,
        isEssential = true
    ),
    MINERALS(
        stableId = "commodity_minerals",
        labelPt = "Minerais",
        categoryPt = "Primário",
        unitLabel = "un",
        baseUnitValueMillions = 0.38,
        isEssential = false
    ),
    FOOD(
        stableId = "commodity_food",
        labelPt = "Alimentos",
        categoryPt = "Essencial",
        unitLabel = "un",
        baseUnitValueMillions = 0.30,
        isEssential = true
    ),
    MANUFACTURED(
        stableId = "commodity_manufactured",
        labelPt = "Manufaturados",
        categoryPt = "Industrial",
        unitLabel = "un",
        baseUnitValueMillions = 0.62,
        isEssential = false
    ),
    TECHNOLOGY(
        stableId = "commodity_technology",
        labelPt = "Tecnologia",
        categoryPt = "Avançado",
        unitLabel = "un",
        baseUnitValueMillions = 0.95,
        isEssential = false
    );

    companion object {
        fun fromStableIdOrName(raw: String?): NationalResourceType? {
            if (raw.isNullOrBlank()) return null
            return entries.firstOrNull { it.stableId == raw || it.name == raw }
        }
    }
}

data class ResourceState(
    val type: NationalResourceType,
    val stock: Double,
    val monthlyProduction: Double,
    val monthlyConsumption: Double,
    val baseUnitValue: Double = type.baseUnitValueMillions
) {
    val netMonthlyFlow: Double
        get() = monthlyProduction - monthlyConsumption
}

data class RevenueBreakdown(
    val economicActivity: Double = 0.0,
    val consumption: Double = 0.0,
    val naturalResources: Double = 0.0,
    val other: Double = 0.0
) {
    val total: Double
        get() = economicActivity + consumption + naturalResources + other
}

data class ExpenseBreakdown(
    val publicAdministration: Double = 0.0,
    val basicServices: Double = 0.0,
    val infrastructureMaintenance: Double = 0.0,
    val defenseAggregate: Double = 0.0,
    val debtInterest: Double = 0.0,
    val other: Double = 0.0
) {
    val total: Double
        get() = publicAdministration + basicServices + infrastructureMaintenance +
            defenseAggregate + debtInterest + other
}

data class MonthlyEconomyRecord(
    val yearMonth: Int,
    val gdp: Double,
    val realGdp: Double,
    val revenue: Double,
    val expenses: Double,
    val budgetBalance: Double,
    val publicDebt: Double,
    val inflationRate: Double,
    val growthRate: Double
)

/**
 * Full Stage 2 national economic state bound to a stable countryId.
 */
data class EconomyState(
    val countryId: String,
    /** Nominal annual GDP in millions of Orbes (OB$). */
    val gdp: Double,
    /** Real annual GDP (base 01/2026 prices) in millions of Orbes (OB$). */
    val realGdp: Double,
    /** Liquid government treasury reserves in millions of Orbes (OB$). */
    val treasury: Double,
    /** General tax rate fraction within [0.10, 0.55]. */
    val taxRate: Double,
    val revenue: RevenueBreakdown,
    val expenses: ExpenseBreakdown,
    val budgetBalance: Double,
    val publicDebt: Double,
    val debtInterestRate: Double,
    val inflationRate: Double,
    val economicGrowthRate: Double,
    val resources: List<ResourceState>,
    val history: List<MonthlyEconomyRecord>,
    val economyVersion: Int = EconomyConfig.ECONOMY_VERSION,
    val dataOrigin: String = EconomyConfig.DATA_ORIGIN
) {
    val revenuePerPeriod: Double get() = revenue.total
    val expensesPerPeriod: Double get() = expenses.total
    val debtToGdpRatio: Double get() = if (gdp > 1e-6) publicDebt / gdp else 0.0
}
