package com.example.simulation

import java.util.Locale

/**
 * Centralized bounds, weights, and versioning for Stage 3 Government, Ministries & Public Policies.
 *
 * All rates and indices are strictly bounded and updated deterministically per simulated month
 * (never per render frame).
 */
object GovernmentConfig {
    const val GOVERNMENT_VERSION = 1
    const val DATA_ORIGIN = "scenario_government_v1"

    const val APPROVAL_MIN = 0.0
    const val APPROVAL_MAX = 100.0
    const val STABILITY_MIN = 0.0
    const val STABILITY_MAX = 100.0

    /** Hard monthly caps prevent a single policy or fiscal swing from causing extreme jumps. */
    const val MAX_APPROVAL_DELTA_PER_MONTH = 3.2
    const val MAX_STABILITY_DELTA_PER_MONTH = 2.6

    /** Caps on aggregate policy/ministry economic modifiers so Stage 2 remains stable and auditable. */
    const val MAX_POLICY_GROWTH_BONUS = 0.020
    const val MIN_POLICY_GROWTH_BONUS = -0.015
    const val MAX_POLICY_INFLATION_DELTA = 0.015
    const val MIN_POLICY_INFLATION_DELTA = -0.015
    const val MAX_EXPENSE_REDUCTION_FRACTION = 0.25

    fun formatIndex(value: Double): String {
        val clamped = if (value.isFinite()) value.coerceIn(0.0, 100.0) else 0.0
        return String.format(Locale.US, "%.0f/100", clamped)
    }
}

/**
 * Scenario-level government structure types (never fabricates real current officeholders).
 */
enum class GovernmentType(
    val labelPt: String,
    val defaultLeaderTitlePt: String
) {
    PRESIDENTIAL_REPUBLIC("República Presidencialista", "Presidente"),
    FEDERAL_REPUBLIC("República Federativa", "Presidente"),
    PARLIAMENTARY_REPUBLIC("República Parlamentarista", "Primeiro-Ministro"),
    CONSTITUTIONAL_MONARCHY("Monarquia Constitucional", "Primeiro-Ministro"),
    UNITARY_REPUBLIC("República Unitária", "Chefe de Governo");

    companion object {
        fun fromNameOrDefault(name: String?): GovernmentType =
            entries.firstOrNull { it.name == name } ?: PRESIDENTIAL_REPUBLIC
    }
}

/**
 * Non-interest Stage 2 expense categories composed by the 9 Stage 3 ministries.
 * Debt interest remains exclusively managed by Stage 2 EconomySystem.
 */
enum class ExpenseCategory {
    PUBLIC_ADMINISTRATION,
    BASIC_SERVICES,
    INFRASTRUCTURE_MAINTENANCE,
    DEFENSE_AGGREGATE,
    OTHER
}

/**
 * The 9 functional, configurable Stage 3 ministries.
 *
 * Zero-duplication invariant:
 * Within each ExpenseCategory, the baseCategoryWeight values of all member ministries
 * sum to EXACTLY 1.00. At NORMAL priority (1.0x) and zero active policies, the sum of all
 * ministry budgets equals Stage 2's baseline non-interest expenses exactly.
 */
enum class MinistryId(
    val stableId: String,
    val namePt: String,
    val shortNamePt: String,
    val responsibilityPt: String,
    val expenseCategory: ExpenseCategory,
    val baseCategoryWeight: Double
) {
    ECONOMY_FINANCE(
        stableId = "ministry_economy_finance",
        namePt = "Economia e Finanças",
        shortNamePt = "Economia",
        responsibilityPt = "Disciplina fiscal, arrecadação e incentivos produtivos",
        expenseCategory = ExpenseCategory.PUBLIC_ADMINISTRATION,
        baseCategoryWeight = 0.42
    ),
    PUBLIC_ADMINISTRATION(
        stableId = "ministry_public_admin",
        namePt = "Administração Pública",
        shortNamePt = "Administração",
        responsibilityPt = "Gestão estatal e eficiência institucional",
        expenseCategory = ExpenseCategory.PUBLIC_ADMINISTRATION,
        baseCategoryWeight = 0.38
    ),
    FOREIGN_AFFAIRS(
        stableId = "ministry_foreign_affairs",
        namePt = "Relações Exteriores",
        shortNamePt = "Rel. Exteriores",
        responsibilityPt = "Estrutura diplomática preparatória (Etapa 7)",
        expenseCategory = ExpenseCategory.PUBLIC_ADMINISTRATION,
        baseCategoryWeight = 0.20
    ),
    HEALTH(
        stableId = "ministry_health",
        namePt = "Saúde",
        shortNamePt = "Saúde",
        responsibilityPt = "Assistência médica pública, bem-estar e aprovação",
        expenseCategory = ExpenseCategory.BASIC_SERVICES,
        baseCategoryWeight = 0.52
    ),
    EDUCATION(
        stableId = "ministry_education",
        namePt = "Educação",
        shortNamePt = "Educação",
        responsibilityPt = "Capital humano e crescimento econômico de longo prazo",
        expenseCategory = ExpenseCategory.BASIC_SERVICES,
        baseCategoryWeight = 0.48
    ),
    INFRASTRUCTURE_TRANSPORT(
        stableId = "ministry_infrastructure",
        namePt = "Infraestrutura e Transportes",
        shortNamePt = "Infraestrutura",
        responsibilityPt = "Manutenção viária, logística e base produtiva",
        expenseCategory = ExpenseCategory.INFRASTRUCTURE_MAINTENANCE,
        baseCategoryWeight = 0.58
    ),
    ENERGY_ENVIRONMENT(
        stableId = "ministry_energy_env",
        namePt = "Energia e Meio Ambiente",
        shortNamePt = "Energia",
        responsibilityPt = "Oferta energética nacional e sustentabilidade",
        expenseCategory = ExpenseCategory.INFRASTRUCTURE_MAINTENANCE,
        baseCategoryWeight = 0.42
    ),
    DEFENSE(
        stableId = "ministry_defense",
        namePt = "Defesa",
        shortNamePt = "Defesa",
        responsibilityPt = "Orçamento agregado de defesa (unidades na Etapa 8)",
        expenseCategory = ExpenseCategory.DEFENSE_AGGREGATE,
        baseCategoryWeight = 1.00
    ),
    INTERNAL_SECURITY(
        stableId = "ministry_internal_security",
        namePt = "Segurança Interna",
        shortNamePt = "Seg. Interna",
        responsibilityPt = "Ordem pública e estabilidade institucional interna",
        expenseCategory = ExpenseCategory.OTHER,
        baseCategoryWeight = 1.00
    );

    companion object {
        private val byStableId: Map<String, MinistryId> = entries.associateBy { it.stableId }

        fun fromStableId(id: String?): MinistryId? = if (id != null) byStableId[id] else null
    }
}

enum class MinistryPriority(
    val labelPt: String,
    val budgetMultiplier: Double
) {
    LOW("Baixa", 0.85),
    NORMAL("Normal", 1.00),
    HIGH("Alta", 1.18);

    companion object {
        fun fromNameOrDefault(name: String?): MinistryPriority =
            entries.firstOrNull { it.name == name } ?: NORMAL
    }
}

data class MinistryState(
    val ministryId: String,
    val priority: MinistryPriority = MinistryPriority.NORMAL,
    /** Monthly budget in millions of OB$ (base ministry share + recurring active policy costs). */
    val allocatedBudgetMonthly: Double = 0.0
)

data class PolicyRequirements(
    /** Requires liquid treasury >= upfrontCost * minTreasuryRatioOfUpfront. */
    val minTreasuryRatioOfUpfront: Double = 1.0,
    /** Optional ceiling on debt/GDP ratio (e.g., 1.40 = 140% of GDP). */
    val maxDebtToGdpRatio: Double? = null,
    /** Optional minimum political stability (0..100). */
    val minStability: Double? = null,
    /** Optional minimum approval rating (0..100). */
    val minApproval: Double? = null,
    /** Policies that cannot run simultaneously with this policy. */
    val incompatiblePolicyIds: Set<String> = emptySet()
)

data class PolicyEffectProfile(
    val annualRealGrowthDelta: Double = 0.0,
    val annualInflationDelta: Double = 0.0,
    val revenueComplianceDelta: Double = 0.0,
    val adminExpenseReduction: Double = 0.0,
    val otherExpenseReduction: Double = 0.0,
    val energyProductionBonus: Double = 0.0,
    val allResourcesProductionBonus: Double = 0.0,
    val monthlyApprovalDelta: Double = 0.0,
    val monthlyStabilityDelta: Double = 0.0,
    val summaryPt: String
)

data class PublicPolicyDefinition(
    val policyId: String,
    val namePt: String,
    val descriptionPt: String,
    val ministryId: MinistryId,
    /** One-time implementation cost as fraction of monthly GDP. */
    val upfrontCostGdpMonthShare: Double,
    /** Minimum upfront cost floor in millions of OB$ for tiny economies. */
    val upfrontCostFloorMillions: Double,
    /** Recurring monthly operating cost as fraction of monthly GDP (charged in ministry's category). */
    val recurringCostGdpMonthShare: Double,
    /** Duration in simulated months; null means continuous until deactivated. */
    val durationMonths: Int?,
    /** Months required before re-enacting after expiration or deactivation. */
    val cooldownMonths: Int,
    val canBeDeactivatedEarly: Boolean = true,
    val requirements: PolicyRequirements = PolicyRequirements(),
    val effects: PolicyEffectProfile,
    val policyVersion: Int = 1
)

data class ActivePolicyState(
    val policyId: String,
    val ministryId: String,
    val startedYearMonth: Int,
    /** Remaining simulated months; null when continuous. */
    val remainingMonths: Int?,
    /** Locked/computed recurring monthly cost in millions of OB$ for transparent HUD display. */
    val monthlyRecurringCost: Double,
    val intensity: Double = 1.0
)

/**
 * Full Stage 3 national government state anchored 1:1 to a stable countryId.
 */
data class GovernmentState(
    val countryId: String,
    val governmentType: GovernmentType,
    val leaderTitle: String,
    /** Optional scenario-only leader name; strictly null by default (never fabricates real leaders). */
    val leaderName: String? = null,
    /** Foreign nations use simplified scenario state without strategic AI. */
    val isSimplifiedScenario: Boolean = true,
    val ministries: List<MinistryState>,
    val activePolicies: List<ActivePolicyState> = emptyList(),
    /** Political approval index strictly bounded within [0.0, 100.0]. */
    val approvalRating: Double = 58.0,
    /** Institutional stability index strictly bounded within [0.0, 100.0]. */
    val stability: Double = 64.0,
    /** Stage 5 unified political state (single source of truth synced with approvalRating & stability). */
    val political: PoliticalState = PoliticalState(
        countryId = countryId,
        approvalRating = approvalRating,
        stability = stability
    ),
    /** Cooldown remaining months keyed by stable policyId. */
    val policyCooldowns: Map<String, Int> = emptyMap(),
    val flags: Set<String> = emptySet(),
    val lastGovernmentProcessedYearMonth: Int = SimCalendarDate.INITIAL.yearMonthKey,
    val governmentVersion: Int = GovernmentConfig.GOVERNMENT_VERSION,
    val dataOrigin: String = GovernmentConfig.DATA_ORIGIN
) {
    val totalRecurringPolicyCost: Double
        get() = activePolicies.sumOf { if (it.monthlyRecurringCost.isFinite() && it.monthlyRecurringCost > 0.0) it.monthlyRecurringCost else 0.0 }

    val activePolicyIds: Set<String>
        get() = activePolicies.mapTo(HashSet(activePolicies.size)) { it.policyId }

    fun ministryState(id: MinistryId): MinistryState? =
        ministries.firstOrNull { it.ministryId == id.stableId }
}

/**
 * Pure modifier bundle synthesized from a country's GovernmentState and passed into Stage 2
 * EconomySystem so ministry priorities and public policies compose existing expenses with
 * zero double-counting.
 */
data class GovernmentEconomicModifiers(
    val publicAdminMultiplier: Double = 1.0,
    val basicServicesMultiplier: Double = 1.0,
    val infraMaintenanceMultiplier: Double = 1.0,
    val defenseMultiplier: Double = 1.0,
    val otherExpenseMultiplier: Double = 1.0,
    val policyRecurringByCategory: Map<ExpenseCategory, Double> = emptyMap(),
    val annualRealGrowthDelta: Double = 0.0,
    val annualInflationDelta: Double = 0.0,
    val revenueComplianceDelta: Double = 0.0,
    val energyProductionBonus: Double = 0.0,
    val allResourcesProductionBonus: Double = 0.0
) {
    fun recurringFor(category: ExpenseCategory): Double =
        policyRecurringByCategory[category]?.takeIf { it.isFinite() && it > 0.0 } ?: 0.0
}

data class PolicyCostQuote(
    val upfrontCost: Double,
    val monthlyRecurringCost: Double
)

data class PolicyValidationResult(
    val canActivate: Boolean,
    val blockingReasons: List<String>,
    val costQuote: PolicyCostQuote
)

sealed class PresidentialDecisionRequest {
    abstract val decisionKey: String

    data class ActivatePolicy(
        val policyId: String,
        override val decisionKey: String
    ) : PresidentialDecisionRequest()

    data class DeactivatePolicy(
        val policyId: String,
        override val decisionKey: String
    ) : PresidentialDecisionRequest()

    data class SetMinistryPriority(
        val ministryId: String,
        val priority: MinistryPriority,
        override val decisionKey: String
    ) : PresidentialDecisionRequest()

    data class SetCommodityTradeStance(
        val commodityId: String,
        val stance: TradeStance,
        override val decisionKey: String
    ) : PresidentialDecisionRequest()

    data class SetTradeTariffRate(
        val tariffRate: Double,
        override val decisionKey: String
    ) : PresidentialDecisionRequest()

    data class BuildEmbassy(
        val targetCountryId: String,
        override val decisionKey: String
    ) : PresidentialDecisionRequest()

    data class ImproveRelations(
        val targetCountryId: String,
        override val decisionKey: String
    ) : PresidentialDecisionRequest()

    data class ReduceTension(
        val targetCountryId: String,
        override val decisionKey: String
    ) : PresidentialDecisionRequest()

    data class ProposeTreaty(
        val targetCountryId: String,
        val treatyType: TreatyType,
        val durationMonths: Int,
        val proposedPaymentMillions: Double = 0.0,
        override val decisionKey: String
    ) : PresidentialDecisionRequest()

    data class RespondDiplomaticProposal(
        val proposalId: String,
        val accept: Boolean,
        override val decisionKey: String
    ) : PresidentialDecisionRequest()

    data class CancelDiplomaticProposal(
        val proposalId: String,
        override val decisionKey: String
    ) : PresidentialDecisionRequest()

    data class TerminateTreaty(
        val treatyId: String,
        override val decisionKey: String
    ) : PresidentialDecisionRequest()

    data class SendSupport(
        val targetCountryId: String,
        override val decisionKey: String
    ) : PresidentialDecisionRequest()

    data class RequestAid(
        val targetCountryId: String,
        override val decisionKey: String
    ) : PresidentialDecisionRequest()

    data class BilateralFiscalAdjustment(
        val targetCountryId: String,
        override val decisionKey: String
    ) : PresidentialDecisionRequest()

    data class LaunchMilitaryAttack(
        val targetCountryId: String,
        override val decisionKey: String
    ) : PresidentialDecisionRequest()

    data class SendSpies(
        val targetCountryId: String,
        override val decisionKey: String
    ) : PresidentialDecisionRequest()

    data class ToggleSanctions(
        val targetCountryId: String,
        override val decisionKey: String
    ) : PresidentialDecisionRequest()

    data class HireOrFireAssistant(
        val assistantId: String,
        val hire: Boolean,
        override val decisionKey: String
    ) : PresidentialDecisionRequest()

    data class StartFactoryConstruction(
        val factoryTypeId: String,
        override val decisionKey: String
    ) : PresidentialDecisionRequest()

    data class ToggleFactoryActive(
        val factoryTypeId: String,
        override val decisionKey: String
    ) : PresidentialDecisionRequest()

    data class StartPowerPlantConstruction(
        val plantTypeId: String,
        override val decisionKey: String
    ) : PresidentialDecisionRequest()

    data class DecommissionPowerPlant(
        val plantTypeId: String,
        override val decisionKey: String
    ) : PresidentialDecisionRequest()

    data class StartInfrastructureUpgrade(
        val sectorId: String,
        override val decisionKey: String
    ) : PresidentialDecisionRequest()

    data class UpdateGranularTaxProfile(
        val taxProfile: GranularTaxProfile,
        override val decisionKey: String
    ) : PresidentialDecisionRequest()

    data class ProposeUnResolution(
        val resolutionTypeId: String,
        val targetCountryId: String? = null,
        override val decisionKey: String
    ) : PresidentialDecisionRequest()

    data class ContributeToUnFund(
        override val decisionKey: String
    ) : PresidentialDecisionRequest()

    data class RequestUnAid(
        override val decisionKey: String
    ) : PresidentialDecisionRequest()
}

data class PresidentialDecisionFeedback(
    val id: Long,
    val success: Boolean,
    val title: String,
    val message: String
)
