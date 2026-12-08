package com.example.simulation

import java.util.UUID

object DiplomacyConfig {
    const val DEFAULT_RELATION_SCORE = 50.0
    const val DEFAULT_TRUST = 50.0
    const val DEFAULT_TENSION = 25.0
    const val MAX_HISTORY_ENTRIES = 12
    const val PROPOSAL_VALIDITY_MONTHS = 6
    const val TREATY_DURATION_MONTHS = 12
    const val AI_RESPONSE_DELAY_TICKS = 3L
    const val TRADE_TARIFF_DISCOUNT_FACTOR = 0.5
}

enum class DiplomacyAgreementType(val labelPt: String) {
    TRADE_PARTNERSHIP("Parceria comercial"),
    NON_AGGRESSION("Pacto de não agressão")
}

enum class DiplomacyProposalStatus {
    PENDING, ACCEPTED, REJECTED, EXPIRED, CANCELLED
}

enum class DiplomacyActionType {
    SEND_GOODWILL_MISSION,
    PROPOSE_TRADE_PARTNERSHIP,
    PROPOSE_NON_AGGRESSION,
    ACCEPT_PROPOSAL,
    REJECT_PROPOSAL,
    CANCEL_TREATY
}

data class DiplomacyActionRequest(
    val type: DiplomacyActionType,
    val targetCountryId: String? = null,
    val proposalId: String? = null,
    val treatyId: String? = null
)

data class DiplomacyHistoryEntry(
    val yearMonth: Int,
    val descriptionPt: String,
    val scoreDelta: Double = 0.0
)

data class DiplomacyRelation(
    val countryAId: String,
    val countryBId: String,
    val relationScore: Double = DiplomacyConfig.DEFAULT_RELATION_SCORE,
    val trust: Double = DiplomacyConfig.DEFAULT_TRUST,
    val tension: Double = DiplomacyConfig.DEFAULT_TENSION,
    val lastUpdatedYearMonth: Int = SimCalendarDate.INITIAL.yearMonthKey,
    val history: List<DiplomacyHistoryEntry> = emptyList()
)

data class DiplomacyProposal(
    val id: String = UUID.randomUUID().toString(),
    val fromCountryId: String,
    val toCountryId: String,
    val type: DiplomacyAgreementType,
    val status: DiplomacyProposalStatus = DiplomacyProposalStatus.PENDING,
    val createdYearMonth: Int,
    val expiresYearMonth: Int,
    val createdTickCount: Long,
    val responseNotePt: String? = null
)

data class DiplomacyTreaty(
    val id: String = UUID.randomUUID().toString(),
    val countryAId: String,
    val countryBId: String,
    val type: DiplomacyAgreementType,
    val signedYearMonth: Int,
    val expiresYearMonth: Int,
    val isActive: Boolean = true
)

data class DiplomacyState(
    val relations: Map<String, DiplomacyRelation> = emptyMap(),
    val proposals: List<DiplomacyProposal> = emptyList(),
    val treaties: List<DiplomacyTreaty> = emptyList(),
    val lastProcessedYearMonth: Int = SimCalendarDate.INITIAL.yearMonthKey
)
