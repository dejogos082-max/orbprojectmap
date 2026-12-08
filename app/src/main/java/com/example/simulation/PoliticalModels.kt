package com.example.simulation

import java.util.Locale
import kotlin.math.abs

/**
 * Centralized bounds, weights, governance modifiers, and formatters for Stage 5:
 * Political System, Popular Approval & Institutional Stability.
 *
 * All indicators live on a consistent [0.0, 100.0] scale, update deterministically
 * once per simulated month (never per render frame), and reuse Stage 1–4 states
 * with zero parallel copies.
 */
object PoliticalConfig {
    const val POLITICAL_VERSION = 1
    const val DATA_ORIGIN = "Parâmetros de cenário ORBE v1 · atualização mensal"

    const val INDEX_MIN = 0.0
    const val INDEX_MAX = 100.0

    /** Weights of the 3 social groups composing general popular approval (sum == 1.00). */
    const val WEIGHT_WORKERS = 0.45
    const val WEIGHT_MIDDLE_CLASS = 0.35
    const val WEIGHT_PRODUCTIVE_SECTOR = 0.20

    /** Monthly variation caps preventing abrupt jumps without explicit causes. */
    const val MAX_GROUP_DELTA_PER_MONTH = 3.2
    const val MAX_APPROVAL_DELTA_PER_MONTH = GovernmentConfig.MAX_APPROVAL_DELTA_PER_MONTH
    const val MAX_STABILITY_DELTA_PER_MONTH = GovernmentConfig.MAX_STABILITY_DELTA_PER_MONTH
    const val MAX_TRUST_DELTA_PER_MONTH = 2.1
    const val MAX_LEGITIMACY_DELTA_PER_MONTH = 1.4

    /**
     * Governance consequence thresholds and strict bounds (confirmed by user):
     * - Neutral governance band [48.0, 72.0] applies 1.00x (zero artificial penalty/bonus).
     * - Below 48.0 gradually raises upfront policy cost (up to 1.25x) and slightly weakens
     *   administrative efficiency & revenue compliance.
     * - Above 72.0 grants a modest governance bonus (down to 0.92x upfront cost and slight
     *   administrative efficiency gain).
     */
    const val GOVERNANCE_NEUTRAL_LOW = 48.0
    const val GOVERNANCE_NEUTRAL_HIGH = 72.0
    const val MIN_POLICY_UPFRONT_MULTIPLIER = 0.92
    const val MAX_POLICY_UPFRONT_MULTIPLIER = 1.25
    const val MIN_ADMIN_COST_MULTIPLIER = 0.95
    const val MAX_ADMIN_COST_MULTIPLIER = 1.08
    const val MIN_REVENUE_COMPLIANCE_DELTA = -0.025
    const val MAX_REVENUE_COMPLIANCE_DELTA = 0.015

    const val MAX_HISTORY_MONTHS = 36
    const val MAX_RECENT_FACTORS = 5
    const val MIN_VISIBLE_FACTOR_ABS = 0.06

    fun formatIndex(value: Double): String {
        val safe = if (value.isFinite()) value.coerceIn(INDEX_MIN, INDEX_MAX) else 0.0
        return String.format(Locale.US, "%.0f/100", safe)
    }

    fun formatSignedDelta(delta: Double): String {
        val safe = if (delta.isFinite()) delta else 0.0
        if (abs(safe) < 0.05) return "0,0"
        val prefix = if (safe > 0.0) "+" else ""
        return "$prefix${String.format(Locale.US, "%.1f", safe).replace('.', ',')}"
    }

    fun formatMultiplier(mult: Double): String {
        val safe = if (mult.isFinite()) mult else 1.0
        return "${String.format(Locale.US, "%.2f", safe).replace('.', ',')}x"
    }

    fun formatYearMonthPt(yearMonth: Int): String {
        val year = yearMonth / 100
        val month = (yearMonth % 100).coerceIn(1, 12)
        return String.format(Locale.US, "%02d/%04d", month, year)
    }
}

enum class SocialGroupId(
    val stableId: String,
    val labelPt: String,
    val weight: Double
) {
    WORKERS("workers", "Trabalhadores", PoliticalConfig.WEIGHT_WORKERS),
    MIDDLE_CLASS("middle_class", "Classe Média", PoliticalConfig.WEIGHT_MIDDLE_CLASS),
    PRODUCTIVE_SECTOR("productive_sector", "Setor Produtivo", PoliticalConfig.WEIGHT_PRODUCTIVE_SECTOR)
}

enum class PoliticalMetricTarget(val shortLabelPt: String) {
    APPROVAL("Aprovação"),
    STABILITY("Estabilidade"),
    TRUST("Confiança"),
    LEGITIMACY("Legitimidade");

    companion object {
        fun fromNameOrDefault(name: String?): PoliticalMetricTarget =
            entries.firstOrNull { it.name == name } ?: APPROVAL
    }
}

/**
 * Approval breakdown across the 3 core social groups (all strictly bounded in [0, 100]).
 * Weighted average transparently composes the general popular approval rating.
 */
data class SocialGroupApprovals(
    val workers: Double = 56.0,
    val middleClass: Double = 56.0,
    val productiveSector: Double = 56.0
) {
    val weightedApproval: Double
        get() = (
            workers * PoliticalConfig.WEIGHT_WORKERS +
                middleClass * PoliticalConfig.WEIGHT_MIDDLE_CLASS +
                productiveSector * PoliticalConfig.WEIGHT_PRODUCTIVE_SECTOR
            ).coerceIn(PoliticalConfig.INDEX_MIN, PoliticalConfig.INDEX_MAX)

    fun sanitized(): SocialGroupApprovals = SocialGroupApprovals(
        workers = if (workers.isFinite()) workers.coerceIn(0.0, 100.0) else 55.0,
        middleClass = if (middleClass.isFinite()) middleClass.coerceIn(0.0, 100.0) else 55.0,
        productiveSector = if (productiveSector.isFinite()) productiveSector.coerceIn(0.0, 100.0) else 55.0
    )
}

/**
 * Signed monthly deltas for all core political indicators and social groups.
 */
data class PoliticalTrends(
    val approvalDelta: Double = 0.0,
    val stabilityDelta: Double = 0.0,
    val trustDelta: Double = 0.0,
    val legitimacyDelta: Double = 0.0,
    val workersDelta: Double = 0.0,
    val middleClassDelta: Double = 0.0,
    val productiveSectorDelta: Double = 0.0
) {
    fun sanitized(): PoliticalTrends = PoliticalTrends(
        approvalDelta = finiteOrZero(approvalDelta).coerceIn(-10.0, 10.0),
        stabilityDelta = finiteOrZero(stabilityDelta).coerceIn(-10.0, 10.0),
        trustDelta = finiteOrZero(trustDelta).coerceIn(-10.0, 10.0),
        legitimacyDelta = finiteOrZero(legitimacyDelta).coerceIn(-10.0, 10.0),
        workersDelta = finiteOrZero(workersDelta).coerceIn(-10.0, 10.0),
        middleClassDelta = finiteOrZero(middleClassDelta).coerceIn(-10.0, 10.0),
        productiveSectorDelta = finiteOrZero(productiveSectorDelta).coerceIn(-10.0, 10.0)
    )

    private fun finiteOrZero(v: Double): Double = if (v.isFinite()) v else 0.0
}

/**
 * Auditable explanation factor derived directly from the real computed terms of a monthly tick.
 */
data class PoliticalFactorImpact(
    val factorKey: String,
    val labelPt: String,
    val target: PoliticalMetricTarget,
    val impact: Double,
    val yearMonth: Int
)

/**
 * Compact monthly record capturing political evolution and the main calculated driver.
 */
data class PoliticalHistoryEntry(
    val yearMonth: Int,
    val approval: Double,
    val stability: Double,
    val trust: Double,
    val legitimacy: Double,
    val approvalDelta: Double,
    val stabilityDelta: Double,
    val primaryCausePt: String,
    val primaryCauseImpact: Double
)

/**
 * Bounded, transparent governance effects exported into Stage 2 EconomySystem (via GovernmentSystem)
 * and Stage 3 GovernmentCatalog policy cost quotes — never mutates economy directly.
 */
data class PoliticalGovernanceModifiers(
    val policyUpfrontCostMultiplier: Double = 1.0,
    val adminCostMultiplier: Double = 1.0,
    val revenueComplianceDelta: Double = 0.0,
    val statusLabelPt: String = "Equilibrada"
)

/**
 * Unified Stage 5 Political State embedded inside GovernmentState (single source of truth).
 * approvalRating and stability stay synchronized 1:1 with GovernmentState.approvalRating / stability.
 */
data class PoliticalState(
    val countryId: String,
    val approvalRating: Double = 58.0,
    val stability: Double = 64.0,
    val governmentTrust: Double = 57.0,
    val institutionalLegitimacy: Double = 65.0,
    val groupApprovals: SocialGroupApprovals = SocialGroupApprovals(),
    val trends: PoliticalTrends = PoliticalTrends(),
    val recentFactors: List<PoliticalFactorImpact> = emptyList(),
    val history: List<PoliticalHistoryEntry> = emptyList(),
    val lastPoliticalProcessedYearMonth: Int = SimCalendarDate.INITIAL.yearMonthKey,
    val politicalVersion: Int = PoliticalConfig.POLITICAL_VERSION,
    val dataOrigin: String = PoliticalConfig.DATA_ORIGIN
)
