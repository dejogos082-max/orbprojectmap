package com.example.simulation

import java.util.UUID
import kotlin.math.max

/**
 * Stage 7 diplomacy system. All data is part of the shared GameState and runs after
 * the monthly world trade settlement, so trade-partner relations use actual settled trade.
 */
class DiplomacySystem : SimTickSystem {
    override val phase: SimSystemPhase = SimSystemPhase.DIPLOMACY
    override val systemId: String = "diplomacy_relations_v1"

    override fun onTick(state: GameState, context: SimTickContext): GameState {
        if (state.countries.isEmpty()) return state
        val yearMonth = context.currentDate.yearMonthKey
        var diplomacy = state.diplomacy

        if (context.isNewMonth && diplomacy.lastProcessedYearMonth < yearMonth) {
            diplomacy = processMonth(state, diplomacy, yearMonth)
        }
        diplomacy = resolveProposals(state, diplomacy, context)

        return if (diplomacy == state.diplomacy) state else state.copy(diplomacy = diplomacy)
    }

    companion object {
        fun relationKey(countryOneId: String, countryTwoId: String): String {
            require(countryOneId.isNotBlank() && countryTwoId.isNotBlank())
            require(countryOneId != countryTwoId)
            val (a, b) = if (countryOneId <= countryTwoId) countryOneId to countryTwoId else countryTwoId to countryOneId
            return "$a\u001f$b"
        }

        fun relationFor(state: DiplomacyState, countryOneId: String, countryTwoId: String): DiplomacyRelation {
            require(countryOneId != countryTwoId)
            val (a, b) = if (countryOneId <= countryTwoId) countryOneId to countryTwoId else countryTwoId to countryOneId
            return state.relations[relationKey(a, b)] ?: DiplomacyRelation(a, b)
        }

        fun hasActiveTradeAgreement(
            state: DiplomacyState,
            countryOneId: String,
            countryTwoId: String,
            yearMonth: Int? = null
        ): Boolean {
            if (countryOneId == countryTwoId) return false
            return state.treaties.any { treaty ->
                treaty.isActive &&
                    (yearMonth == null || yearMonth < treaty.expiresYearMonth) &&
                    treaty.type == DiplomacyAgreementType.TRADE_PARTNERSHIP &&
                    setOf(treaty.countryAId, treaty.countryBId) == setOf(countryOneId, countryTwoId)
            }
        }

        fun hasActiveNonAggressionPact(state: DiplomacyState, countryOneId: String, countryTwoId: String): Boolean {
            if (countryOneId == countryTwoId) return false
            return state.treaties.any { treaty ->
                treaty.isActive &&
                    treaty.type == DiplomacyAgreementType.NON_AGGRESSION &&
                    setOf(treaty.countryAId, treaty.countryBId) == setOf(countryOneId, countryTwoId)
            }
        }

        fun addMonths(yearMonth: Int, months: Int): Int {
            val year = yearMonth / 100
            val month = (yearMonth % 100).coerceIn(1, 12)
            val total = year * 12 + (month - 1) + months
            return (total / 12) * 100 + (total % 12) + 1
        }

        fun sanitize(
            raw: DiplomacyState,
            validCountryIds: Set<String>,
            fallbackYearMonth: Int
        ): DiplomacyState {
            val relations = LinkedHashMap<String, DiplomacyRelation>()
            raw.relations.values.forEach { relation ->
                if (relation.countryAId !in validCountryIds ||
                    relation.countryBId !in validCountryIds ||
                    relation.countryAId == relation.countryBId
                ) return@forEach
                val a = minOf(relation.countryAId, relation.countryBId)
                val b = maxOf(relation.countryAId, relation.countryBId)
                val normalized = relation.copy(
                    countryAId = a,
                    countryBId = b,
                    relationScore = safeIndex(relation.relationScore, DiplomacyConfig.DEFAULT_RELATION_SCORE),
                    trust = safeIndex(relation.trust, DiplomacyConfig.DEFAULT_TRUST),
                    tension = safeIndex(relation.tension, DiplomacyConfig.DEFAULT_TENSION),
                    history = relation.history.takeLast(DiplomacyConfig.MAX_HISTORY_ENTRIES)
                )
                relations[relationKey(a, b)] = normalized
            }
            val proposals = raw.proposals.filter {
                it.fromCountryId in validCountryIds &&
                    it.toCountryId in validCountryIds &&
                    it.fromCountryId != it.toCountryId &&
                    it.id.isNotBlank()
            }.takeLast(500)
            val treaties = raw.treaties.filter {
                it.countryAId in validCountryIds &&
                    it.countryBId in validCountryIds &&
                    it.countryAId != it.countryBId &&
                    it.id.isNotBlank()
            }.takeLast(500)
            return DiplomacyState(
                relations = relations,
                proposals = proposals,
                treaties = treaties,
                lastProcessedYearMonth = max(raw.lastProcessedYearMonth, fallbackYearMonth)
            )
        }

        fun applyAction(state: GameState, playerCountryId: String, request: DiplomacyActionRequest): GameState? {
            if (playerCountryId !in state.countries) return null
            val diplomacy = state.diplomacy
            val yearMonth = state.calendar.yearMonthKey
            var next = diplomacy

            when (request.type) {
                DiplomacyActionType.SEND_GOODWILL_MISSION -> {
                    val target = request.targetCountryId ?: return null
                    if (target !in state.countries || target == playerCountryId) return null
                    val relation = relationFor(next, playerCountryId, target)
                    next = putRelation(
                        next,
                        relation.copy(
                            relationScore = safeIndex(relation.relationScore + 6.0, relation.relationScore),
                            trust = safeIndex(relation.trust + 3.0, relation.trust),
                            tension = safeIndex(relation.tension - 4.0, relation.tension),
                            lastUpdatedYearMonth = yearMonth,
                            history = appendHistory(relation.history, DiplomacyHistoryEntry(yearMonth, "Contato diplomático", 6.0))
                        )
                    )
                }

                DiplomacyActionType.PROPOSE_TRADE_PARTNERSHIP,
                DiplomacyActionType.PROPOSE_NON_AGGRESSION -> {
                    val target = request.targetCountryId ?: return null
                    if (target !in state.countries || target == playerCountryId) return null
                    val type = if (request.type == DiplomacyActionType.PROPOSE_TRADE_PARTNERSHIP) {
                        DiplomacyAgreementType.TRADE_PARTNERSHIP
                    } else DiplomacyAgreementType.NON_AGGRESSION
                    if (next.proposals.any {
                            it.status == DiplomacyProposalStatus.PENDING &&
                                it.fromCountryId == playerCountryId && it.toCountryId == target && it.type == type
                        }) return null
                    if (next.treaties.any {
                            it.isActive && it.type == type &&
                                setOf(it.countryAId, it.countryBId) == setOf(playerCountryId, target)
                        }) return null
                    val proposal = DiplomacyProposal(
                        id = UUID.randomUUID().toString(),
                        fromCountryId = playerCountryId,
                        toCountryId = target,
                        type = type,
                        createdYearMonth = yearMonth,
                        expiresYearMonth = addMonths(yearMonth, DiplomacyConfig.PROPOSAL_VALIDITY_MONTHS),
                        createdTickCount = state.tickCount
                    )
                    next = next.copy(proposals = (next.proposals + proposal).takeLast(500))
                }

                DiplomacyActionType.ACCEPT_PROPOSAL,
                DiplomacyActionType.REJECT_PROPOSAL -> {
                    val id = request.proposalId ?: return null
                    val proposal = next.proposals.firstOrNull {
                        it.id == id &&
                            it.status == DiplomacyProposalStatus.PENDING &&
                            it.toCountryId == playerCountryId
                    } ?: return null
                    val accepted = request.type == DiplomacyActionType.ACCEPT_PROPOSAL
                    next = resolveProposalManually(next, proposal, accepted, yearMonth)
                }

                DiplomacyActionType.CANCEL_TREATY -> {
                    val id = request.treatyId ?: return null
                    val treaty = next.treaties.firstOrNull {
                        it.id == id && it.isActive &&
                            (it.countryAId == playerCountryId || it.countryBId == playerCountryId)
                    } ?: return null
                    next = next.copy(treaties = next.treaties.map {
                        if (it.id == id) it.copy(isActive = false) else it
                    })
                    val other = if (treaty.countryAId == playerCountryId) treaty.countryBId else treaty.countryAId
                    val relation = relationFor(next, playerCountryId, other)
                    next = putRelation(next, relation.copy(
                        relationScore = safeIndex(relation.relationScore - 4.0, relation.relationScore),
                        tension = safeIndex(relation.tension + 5.0, relation.tension),
                        lastUpdatedYearMonth = yearMonth,
                        history = appendHistory(relation.history, DiplomacyHistoryEntry(yearMonth, "Acordo encerrado", -4.0))
                    ))
                }
            }
            return state.copy(diplomacy = next)
        }

        private fun processMonth(state: GameState, raw: DiplomacyState, yearMonth: Int): DiplomacyState {
            val relations = LinkedHashMap(raw.relations)
            val processedTradePairs = HashSet<String>()
            state.countries.values.forEach { country ->
                country.trade.topPartners.forEach partnerLoop@ { partner ->
                    if (partner.partnerId !in state.countries || partner.partnerId == country.countryId) return@partnerLoop
                    if (partner.totalVolume <= 0.0) return@partnerLoop
                    val pairKey = relationKey(country.countryId, partner.partnerId)
                    if (!processedTradePairs.add(pairKey)) return@partnerLoop
                    val relation = relationFor(raw.copy(relations = relations), country.countryId, partner.partnerId)
                    val updated = relation.copy(
                        relationScore = safeIndex(relation.relationScore + 0.15, relation.relationScore),
                        trust = safeIndex(relation.trust + 0.10, relation.trust),
                        tension = safeIndex(relation.tension - 0.10, relation.tension),
                        lastUpdatedYearMonth = yearMonth
                    )
                    relations[relationKey(updated.countryAId, updated.countryBId)] = updated
                }
            }
            relations.entries.toList().forEach { (key, relation) ->
                val a = state.countries[relation.countryAId]
                val b = state.countries[relation.countryBId]
                val lowStability = listOfNotNull(a?.government?.stability, b?.government?.stability)
                    .filter { it < 25.0 }.size
                if (lowStability > 0) {
                    relations[key] = relation.copy(
                        relationScore = safeIndex(relation.relationScore - 0.10 * lowStability, relation.relationScore),
                        tension = safeIndex(relation.tension + 0.25 * lowStability, relation.tension),
                        lastUpdatedYearMonth = yearMonth
                    )
                }
            }
            val proposals = raw.proposals.map { proposal ->
                if (proposal.status == DiplomacyProposalStatus.PENDING && yearMonth >= proposal.expiresYearMonth) {
                    proposal.copy(status = DiplomacyProposalStatus.EXPIRED, responseNotePt = "Proposta expirou")
                } else proposal
            }
            val treaties = raw.treaties.map { treaty ->
                if (treaty.isActive && yearMonth >= treaty.expiresYearMonth) treaty.copy(isActive = false) else treaty
            }
            return raw.copy(
                relations = relations,
                proposals = proposals,
                treaties = treaties,
                lastProcessedYearMonth = yearMonth
            )
        }

        private fun resolveProposals(
            state: GameState,
            raw: DiplomacyState,
            context: SimTickContext
        ): DiplomacyState {
            val playerId = state.playerCountryId ?: return raw
            var next = raw
            val ready = raw.proposals.filter {
                it.status == DiplomacyProposalStatus.PENDING &&
                    it.fromCountryId == playerId &&
                    it.toCountryId != playerId &&
                    context.tickCount >= it.createdTickCount + DiplomacyConfig.AI_RESPONSE_DELAY_TICKS
            }
            ready.forEach { proposal ->
                val target = state.countries[proposal.toCountryId] ?: return@forEach
                val relation = relationFor(next, proposal.fromCountryId, proposal.toCountryId)
                val score = relation.relationScore * 0.55 +
                    relation.trust * 0.25 +
                    target.government.stability.coerceIn(0.0, 100.0) * 0.20 -
                    relation.tension * 0.10
                val threshold = if (proposal.type == DiplomacyAgreementType.TRADE_PARTNERSHIP) 43.0 else 49.0
                next = resolveProposalManually(
                    next,
                    proposal,
                    accepted = score >= threshold,
                    yearMonth = context.currentDate.yearMonthKey
                )
            }
            return next
        }

        private fun resolveProposalManually(
            raw: DiplomacyState,
            proposal: DiplomacyProposal,
            accepted: Boolean,
            yearMonth: Int
        ): DiplomacyState {
            val status = if (accepted) DiplomacyProposalStatus.ACCEPTED else DiplomacyProposalStatus.REJECTED
            var next = raw.copy(proposals = raw.proposals.map {
                if (it.id == proposal.id) it.copy(
                    status = status,
                    responseNotePt = if (accepted) "Proposta aceita" else "Proposta recusada"
                ) else it
            })
            val relation = relationFor(next, proposal.fromCountryId, proposal.toCountryId)
            if (accepted) {
                val treaty = DiplomacyTreaty(
                    id = UUID.randomUUID().toString(),
                    countryAId = minOf(proposal.fromCountryId, proposal.toCountryId),
                    countryBId = maxOf(proposal.fromCountryId, proposal.toCountryId),
                    type = proposal.type,
                    signedYearMonth = yearMonth,
                    expiresYearMonth = addMonths(yearMonth, DiplomacyConfig.TREATY_DURATION_MONTHS)
                )
                next = next.copy(treaties = (next.treaties + treaty).takeLast(500))
                next = putRelation(next, relation.copy(
                    relationScore = safeIndex(relation.relationScore + 5.0, relation.relationScore),
                    trust = safeIndex(relation.trust + 4.0, relation.trust),
                    tension = safeIndex(relation.tension - 5.0, relation.tension),
                    lastUpdatedYearMonth = yearMonth,
                    history = appendHistory(relation.history, DiplomacyHistoryEntry(yearMonth, proposal.type.labelPt + " assinado", 5.0))
                ))
            } else {
                next = putRelation(next, relation.copy(
                    relationScore = safeIndex(relation.relationScore - 2.0, relation.relationScore),
                    tension = safeIndex(relation.tension + 3.0, relation.tension),
                    lastUpdatedYearMonth = yearMonth,
                    history = appendHistory(relation.history, DiplomacyHistoryEntry(yearMonth, proposal.type.labelPt + " recusado", -2.0))
                ))
            }
            return next
        }

        private fun putRelation(state: DiplomacyState, relation: DiplomacyRelation): DiplomacyState {
            val a = minOf(relation.countryAId, relation.countryBId)
            val b = maxOf(relation.countryAId, relation.countryBId)
            val normalized = relation.copy(countryAId = a, countryBId = b)
            return state.copy(relations = state.relations + (relationKey(a, b) to normalized))
        }

        private fun appendHistory(
            history: List<DiplomacyHistoryEntry>,
            entry: DiplomacyHistoryEntry
        ): List<DiplomacyHistoryEntry> =
            (history + entry).takeLast(DiplomacyConfig.MAX_HISTORY_ENTRIES)

        private fun safeIndex(value: Double, fallback: Double): Double =
            (if (value.isFinite()) value else fallback).coerceIn(0.0, 100.0)
    }
}
