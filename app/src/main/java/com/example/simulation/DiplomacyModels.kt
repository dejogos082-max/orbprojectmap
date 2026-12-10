package com.example.simulation

import java.util.Locale

/**
 * Centralized bounds, costs, and versioning for Stage 7 Diplomacy & International Relations.
 */
object DiplomacyConfig {
    const val DIPLOMACY_VERSION = 1
    const val DATA_ORIGIN = "scenario_diplomacy_v1"

    const val OPINION_MIN = -100.0
    const val OPINION_MAX = 100.0
    const val TRUST_MIN = 0.0
    const val TRUST_MAX = 100.0
    const val TENSION_MIN = 0.0
    const val TENSION_MAX = 100.0

    const val DEFAULT_NEUTRAL_OPINION = 6.0
    const val DEFAULT_NEUTRAL_TRUST = 45.0
    const val DEFAULT_NEUTRAL_TENSION = 15.0

    const val EMBASSY_BUILD_GDP_MONTH_SHARE = 0.065
    const val EMBASSY_BUILD_FLOOR_MILLIONS = 10.0

    const val IMPROVE_RELATIONS_GDP_MONTH_SHARE = 0.024
    const val IMPROVE_RELATIONS_FLOOR_MILLIONS = 4.0

    const val REDUCE_TENSION_GDP_MONTH_SHARE = 0.030
    const val REDUCE_TENSION_FLOOR_MILLIONS = 5.0

    const val SUPPORT_AID_GDP_MONTH_SHARE = 0.055
    const val SUPPORT_AID_FLOOR_MILLIONS = 12.0

    const val FISCAL_ADJUSTMENT_GDP_MONTH_SHARE = 0.035
    const val FISCAL_ADJUSTMENT_FLOOR_MILLIONS = 6.0

    const val ESPIONAGE_GDP_MONTH_SHARE = 0.045
    const val ESPIONAGE_FLOOR_MILLIONS = 9.0

    const val WAR_STRIKE_GDP_MONTH_SHARE = 0.14
    const val WAR_STRIKE_FLOOR_MILLIONS = 25.0

    const val ACTION_COOLDOWN_DAYS = 8
    const val EMBASSY_CONSTRUCTION_DAYS = 30
    const val DIPLOMATIC_TRANSIT_LEG_DAYS = 7
    const val PROPOSAL_MIN_RESPONSE_DAYS = 14
    const val PROPOSAL_MAX_RESPONSE_DAYS = 14
    const val PLAYER_COUNTER_EXPIRY_DAYS = 21

    const val BILATERAL_TARIFF_DISCOUNT_FRACTION = 0.50
    const val MAX_DIPLO_GROWTH_BONUS = 0.008
    const val MAX_DIPLO_APPROVAL_DELTA = 0.85
    const val MAX_DIPLO_STABILITY_DELTA = 0.70

    const val MAX_FACTORS_PER_PAIR = 6
    const val MAX_RECENT_EVENTS = 60
    const val MAX_PROPOSALS_STORED = 80
    const val MAX_INACTIVE_TREATIES_STORED = 60
    const val MAX_ACTIVE_MISSIONS = 48

    fun canonicalKey(id1: String, id2: String): String =
        if (id1 <= id2) "$id1|$id2" else "$id2|$id1"

    fun canonicalPair(id1: String, id2: String): Pair<String, String> =
        if (id1 <= id2) id1 to id2 else id2 to id1

    fun formatOpinion(value: Double): String {
        val v = if (value.isFinite()) value.coerceIn(OPINION_MIN, OPINION_MAX) else 0.0
        val sign = if (v > 0.5) "+" else ""
        return "$sign${String.format(Locale.US, "%.0f", v)}"
    }

    fun formatIndex(value: Double): String {
        val v = if (value.isFinite()) value.coerceIn(0.0, 100.0) else 0.0
        return String.format(Locale.US, "%.0f/100", v)
    }
}

enum class DiplomaticStatus(val labelPt: String) {
    HOSTILE("Hostil"),
    TENSE("Tensa"),
    NEUTRAL("Neutra"),
    CORDIAL("Cordial"),
    ALLY("Aliada");

    companion object {
        fun fromNameOrDefault(name: String?): DiplomaticStatus =
            entries.firstOrNull { it.name == name } ?: NEUTRAL
    }
}

/**
 * Full Stage 7 bilateral treaty catalog.
 * Every treaty requires an established embassy between the two countries.
 */
enum class TreatyType(
    val stableId: String,
    val labelPt: String,
    val shortLabelPt: String,
    val effectSummaryPt: String,
    val defaultDurationMonths: Int,
    val minOpinionRequired: Double,
    val minTrustRequired: Double,
    val maxTensionAllowed: Double,
    val requiresEmbassy: Boolean = true
) {
    TRADE_AGREEMENT(
        stableId = "treaty_trade_agreement",
        labelPt = "Acordo Comercial",
        shortLabelPt = "Comercial",
        effectSummaryPt = "Reduz 50% das tarifas bilaterais de importação e eleva confiança.",
        defaultDurationMonths = 24,
        minOpinionRequired = -5.0,
        minTrustRequired = 35.0,
        maxTensionAllowed = 65.0
    ),
    ECONOMIC_COOPERATION(
        stableId = "treaty_economic_cooperation",
        labelPt = "Cooperação Econômica",
        shortLabelPt = "Cooperação",
        effectSummaryPt = "Impulsiona crescimento real e produtividade bilateral moderada.",
        defaultDurationMonths = 24,
        minOpinionRequired = 5.0,
        minTrustRequired = 42.0,
        maxTensionAllowed = 55.0
    ),
    NON_AGGRESSION_PACT(
        stableId = "treaty_non_aggression",
        labelPt = "Pacto de Não Agressão",
        shortLabelPt = "Não Agressão",
        effectSummaryPt = "Reduz tensão bilateral contínua e estabiliza relações de fronteira.",
        defaultDurationMonths = 36,
        minOpinionRequired = -10.0,
        minTrustRequired = 34.0,
        maxTensionAllowed = 72.0
    ),
    DEFENSIVE_ALLIANCE(
        stableId = "treaty_defensive_alliance",
        labelPt = "Aliança Defensiva",
        shortLabelPt = "Al. Defensiva",
        effectSummaryPt = "Compromisso mútuo de proteção e dissuasão estratégica (Etapa 8/9).",
        defaultDurationMonths = 48,
        minOpinionRequired = 22.0,
        minTrustRequired = 55.0,
        maxTensionAllowed = 38.0
    ),
    OFFENSIVE_ALLIANCE(
        stableId = "treaty_offensive_alliance",
        labelPt = "Aliança Ofensiva",
        shortLabelPt = "Al. Ofensiva",
        effectSummaryPt = "Coordenação estratégica ofensiva e projeção conjunta (Etapa 8/9).",
        defaultDurationMonths = 36,
        minOpinionRequired = 28.0,
        minTrustRequired = 60.0,
        maxTensionAllowed = 34.0
    ),
    FULL_ALLIANCE(
        stableId = "treaty_full_alliance",
        labelPt = "Aliança Plena",
        shortLabelPt = "Aliança Plena",
        effectSummaryPt = "Pacto integral: preferência tarifária, cooperação econômica e defesa mútua.",
        defaultDurationMonths = 60,
        minOpinionRequired = 40.0,
        minTrustRequired = 68.0,
        maxTensionAllowed = 26.0
    );

    val isAllianceClass: Boolean
        get() = this == DEFENSIVE_ALLIANCE || this == OFFENSIVE_ALLIANCE || this == FULL_ALLIANCE

    val grantsTariffPreference: Boolean
        get() = this == TRADE_AGREEMENT || this == FULL_ALLIANCE

    val grantsEconomicCooperation: Boolean
        get() = this == ECONOMIC_COOPERATION || this == FULL_ALLIANCE

    companion object {
        fun fromStableIdOrName(raw: String?): TreatyType? {
            if (raw.isNullOrBlank()) return null
            return entries.firstOrNull { it.stableId == raw || it.name == raw }
        }
    }
}

enum class ProposalStatus(val labelPt: String) {
    PENDING_AI_REVIEW("Em análise"),
    COUNTER_PROPOSED_TO_PLAYER("Contraproposta"),
    ACCEPTED("Aceita"),
    REJECTED("Recusada"),
    EXPIRED("Expirada"),
    CANCELLED("Cancelada");

    val isOpen: Boolean
        get() = this == PENDING_AI_REVIEW || this == COUNTER_PROPOSED_TO_PLAYER

    companion object {
        fun fromNameOrDefault(name: String?): ProposalStatus =
            entries.firstOrNull { it.name == name } ?: REJECTED
    }
}

enum class TreatyStatus(val labelPt: String) {
    ACTIVE("Ativo"),
    EXPIRED("Expirado"),
    CANCELLED("Encerrado");

    companion object {
        fun fromNameOrDefault(name: String?): TreatyStatus =
            entries.firstOrNull { it.name == name } ?: ACTIVE
    }
}

/**
 * Canonical asymmetric bilateral relation between two countries (always stored with countryA < countryB).
 */
data class BilateralRelation(
    val countryA: String,
    val countryB: String,
    val opinionAtoB: Double = DiplomacyConfig.DEFAULT_NEUTRAL_OPINION,
    val opinionBtoA: Double = DiplomacyConfig.DEFAULT_NEUTRAL_OPINION,
    val trust: Double = DiplomacyConfig.DEFAULT_NEUTRAL_TRUST,
    val tension: Double = DiplomacyConfig.DEFAULT_NEUTRAL_TENSION,
    val embassyEstablished: Boolean = false,
    val embassyBuiltDate: SimCalendarDate? = null,
    val embassyUnderConstruction: Boolean = false,
    val embassyConstructionStartDate: SimCalendarDate? = null,
    val embassyCompletionDate: SimCalendarDate? = null,
    val status: DiplomaticStatus = DiplomaticStatus.NEUTRAL,
    val lastActionDate: SimCalendarDate? = null,
    val recentFactors: List<String> = emptyList(),
    val sanctionsActive: Boolean = false,
    val atWar: Boolean = false,
    val fiscalAccordActive: Boolean = false,
    val lastIntelReportPt: String? = null
) {
    val pairKey: String
        get() = DiplomacyConfig.canonicalKey(countryA, countryB)

    fun involves(id: String): Boolean = countryA == id || countryB == id

    fun otherCountry(id: String): String = if (countryA == id) countryB else countryA

    /** Returns how [viewerId] sees [otherCountry(viewerId)]. */
    fun opinionFrom(viewerId: String): Double =
        if (viewerId == countryA) opinionAtoB else opinionBtoA

    /** Returns how the partner sees [viewerId]. */
    fun opinionToward(viewerId: String): Double =
        if (viewerId == countryA) opinionBtoA else opinionAtoB

    fun mutualOpinionAverage(): Double = (opinionAtoB + opinionBtoA) * 0.5
}

data class DiplomaticProposal(
    val proposalId: String,
    val proposerId: String,
    val targetId: String,
    val treatyType: TreatyType,
    val durationMonths: Int,
    val proposedPaymentMillions: Double = 0.0,
    val status: ProposalStatus = ProposalStatus.PENDING_AI_REVIEW,
    val createdDate: SimCalendarDate,
    val responseDueDate: SimCalendarDate,
    val decidedDate: SimCalendarDate? = null,
    val aiEvaluationSummaryPt: String = "Proposta em análise diplomática.",
    val aiFactorReasons: List<String> = emptyList(),
    val proposerPowerScore: Double = 0.0,
    val targetPowerScore: Double = 0.0
)

data class TreatyRecord(
    val treatyId: String,
    val countryA: String,
    val countryB: String,
    val type: TreatyType,
    val signedDate: SimCalendarDate,
    val durationMonths: Int,
    val remainingMonths: Int,
    val status: TreatyStatus = TreatyStatus.ACTIVE,
    val cancellationReasonPt: String? = null
) {
    fun involves(id: String): Boolean = countryA == id || countryB == id

    fun involvesPair(id1: String, id2: String): Boolean =
        (countryA == id1 && countryB == id2) || (countryA == id2 && countryB == id1)

    fun otherCountry(id: String): String = if (countryA == id) countryB else countryA
}

data class DiplomaticEventRecord(
    val date: SimCalendarDate,
    val actorId: String,
    val targetId: String,
    val titlePt: String,
    val detailPt: String,
    val isPositive: Boolean
)

/**
 * Deterministic national power & financial solvency snapshot synthesized from Stages 1..6.
 * Used by simulation AI when judging treaty proposals, power parity, and counter-offers.
 */
data class NationalPowerAssessment(
    val countryId: String,
    val compositePowerScore: Double,
    val economicScore: Double,
    val financialHealthScore: Double,
    val militaryBudgetScore: Double,
    val stabilityScore: Double,
    val treasuryMillions: Double,
    val gdpMillions: Double,
    val debtToGdpRatio: Double
)

data class DiplomacyEconomicModifiers(
    val annualRealGrowthDelta: Double = 0.0,
    val activeEconomicTreatyCount: Int = 0
)

data class DiplomacyPoliticalModifiers(
    val approvalDelta: Double = 0.0,
    val stabilityDelta: Double = 0.0,
    val factorLabelPt: String? = null,
    val factorImpact: Double = 0.0
)

data class DiplomacyActionQuotes(
    val embassyCostMillions: Double,
    val improveRelationsCostMillions: Double,
    val reduceTensionCostMillions: Double,
    val foreignAffairsFactor: Double,
    val cooldownRemainingDays: Int,
    val supportCostMillions: Double = 0.0,
    val fiscalAdjustmentCostMillions: Double = 0.0,
    val espionageCostMillions: Double = 0.0,
    val attackCostMillions: Double = 0.0
)

enum class DiplomaticTransportMode(val labelPt: String) {
    AIRPLANE("Avião Presidencial"),
    SHIP("Navio Diplomático");

    companion object {
        fun fromNameOrDefault(name: String?): DiplomaticTransportMode =
            entries.firstOrNull { it.name == name } ?: AIRPLANE
    }
}

enum class DiplomaticMissionPhase(val labelPt: String) {
    OUTBOUND("Em rota de ida"),
    RETURNING("Retornando com resposta");

    companion object {
        fun fromNameOrDefault(name: String?): DiplomaticMissionPhase =
            entries.firstOrNull { it.name == name } ?: OUTBOUND
    }
}

enum class DiplomaticMissionKind(val labelPt: String) {
    TREATY_PROPOSAL("Proposta de Tratado"),
    PROPOSAL_RESPONSE("Resposta Diplomática"),
    IMPROVE_RELATIONS("Aproximação"),
    REDUCE_TENSION("Distensão"),
    SEND_SUPPORT("Apoio Financeiro"),
    REQUEST_AID("Pedido de Ajuda"),
    FISCAL_ADJUSTMENT("Ajuste Fiscal");

    companion object {
        fun fromNameOrDefault(name: String?): DiplomaticMissionKind? =
            entries.firstOrNull { it.name == name }
    }
}

/**
 * Physical diplomatic courier mission traveling across the interactive world map.
 * - Outbound leg: 7 simulated days (origin -> destination). Target evaluates upon arrival.
 * - Return leg: 7 simulated days (destination -> origin). Response is delivered upon return.
 * - A new mission to the same target country cannot be sent until the courier returns.
 */
data class DiplomaticMissionRecord(
    val missionId: String,
    val originId: String,
    val targetId: String,
    val kind: DiplomaticMissionKind,
    val transportMode: DiplomaticTransportMode,
    val phase: DiplomaticMissionPhase = DiplomaticMissionPhase.OUTBOUND,
    val departedDate: SimCalendarDate,
    val outboundArrivalDate: SimCalendarDate,
    val returnArrivalDate: SimCalendarDate,
    val startWorldX: Float,
    val startWorldY: Float,
    val endWorldX: Float,
    val endWorldY: Float,
    val arcHeightWorld: Float,
    val proposalId: String? = null,
    val proposalAccepted: Boolean = false,
    val committedCostMillions: Double = 0.0,
    val pendingSummaryPt: String = ""
) {
    fun involvesPair(id1: String, id2: String): Boolean =
        (originId == id1 && targetId == id2) || (originId == id2 && targetId == id1)
}

/**
 * Global Diplomacy state held in GameState.
 * Sparse canonical relation map avoids O(N^2) allocations while keeping exact asymmetry.
 */
data class DiplomacyWorldState(
    val relations: Map<String, BilateralRelation> = emptyMap(),
    val proposals: List<DiplomaticProposal> = emptyList(),
    val treaties: List<TreatyRecord> = emptyList(),
    val events: List<DiplomaticEventRecord> = emptyList(),
    val activeMissions: List<DiplomaticMissionRecord> = emptyList(),
    val lastDiplomacyProcessedYearMonth: Int = SimCalendarDate.INITIAL.yearMonthKey,
    val diplomacyVersion: Int = DiplomacyConfig.DIPLOMACY_VERSION,
    val dataOrigin: String = DiplomacyConfig.DATA_ORIGIN
) {
    fun relationOrNull(id1: String, id2: String): BilateralRelation? =
        relations[DiplomacyConfig.canonicalKey(id1, id2)]

    fun activeTreatiesBetween(id1: String, id2: String): List<TreatyRecord> =
        treaties.filter { it.status == TreatyStatus.ACTIVE && it.involvesPair(id1, id2) }

    fun activeTreatiesFor(countryId: String): List<TreatyRecord> =
        treaties.filter { it.status == TreatyStatus.ACTIVE && it.involves(countryId) }

    fun openProposalsBetween(id1: String, id2: String): List<DiplomaticProposal> =
        proposals.filter {
            it.status.isOpen && ((it.proposerId == id1 && it.targetId == id2) || (it.proposerId == id2 && it.targetId == id1))
        }

    fun openProposalsFor(countryId: String): List<DiplomaticProposal> =
        proposals.filter { it.status.isOpen && (it.proposerId == countryId || it.targetId == countryId) }

    fun activeMissionBetween(id1: String, id2: String): DiplomaticMissionRecord? =
        activeMissions.firstOrNull { it.involvesPair(id1, id2) }

    fun hasActiveMissionBetween(id1: String, id2: String): Boolean =
        activeMissions.any { it.involvesPair(id1, id2) }

    fun hasTariffPreferenceBetween(id1: String, id2: String): Boolean =
        treaties.any { it.status == TreatyStatus.ACTIVE && it.involvesPair(id1, id2) && it.type.grantsTariffPreference }
}
