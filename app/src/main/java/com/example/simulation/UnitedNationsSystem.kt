package com.example.simulation

import kotlin.math.max
import kotlin.math.min

/**
 * Real-world United Nations (ONU) simulation engine for ORBE v1.14:
 * - Authentic Security Council (UNSC) with 5 Permanent Members (P5: USA, CHN, RUS, FRA, GBR)
 *   holding genuine Veto power + 10 rotating non-permanent seats.
 * - Authentic General Assembly (UNGA) where every nation in the world casts a deterministic vote
 *   driven by diplomacy, power, ecology, and active treaties/wars.
 * - Binding global & targeted resolutions (Ceasefire/Peacekeeping, Multilateral Sanctions,
 *   Arms Embargo, Nuclear Safety, Climate Accord, Food & Water Fund, Free Trade, Sustainable Dev).
 * - UN Aid / IMF emergency packages & voluntary contributions boosting global influence.
 */
object UnitedNationsSystem {

    fun createInitialUnState(countries: Map<String, CountrySimState>): UnitedNationsState {
        val p5 = UnitedNationsConfig.PERMANENT_P5_IDS.filter { it in countries.keys }
            .ifEmpty { UnitedNationsConfig.PERMANENT_P5_IDS }
        val rotating = pickRotatingSeats(countries, p5, SimulationConfig.INITIAL_YEAR)
        return UnitedNationsState(
            permanentP5Ids = p5,
            rotatingCouncilIds = rotating,
            lastCouncilRotationYear = SimulationConfig.INITIAL_YEAR,
            resolutions = emptyList(),
            playerInfluenceScore = 54.0
        )
    }

    fun sanitizeUnState(raw: UnitedNationsState?, countries: Map<String, CountrySimState>): UnitedNationsState {
        if (raw == null) return createInitialUnState(countries)
        val p5 = UnitedNationsConfig.PERMANENT_P5_IDS.filter { it in countries.keys }
            .ifEmpty { UnitedNationsConfig.PERMANENT_P5_IDS }
        val validRot = raw.rotatingCouncilIds
            .filter { it in countries.keys && it !in p5 }
            .distinct()
            .take(UnitedNationsConfig.ROTATING_COUNCIL_SEATS)
            .ifEmpty { pickRotatingSeats(countries, p5, raw.lastCouncilRotationYear) }
        val validRes = raw.resolutions.take(UnitedNationsConfig.MAX_HISTORY_RECORDS)
        return raw.copy(
            permanentP5Ids = p5,
            rotatingCouncilIds = validRot,
            resolutions = validRes,
            playerInfluenceScore = if (raw.playerInfluenceScore.isFinite()) raw.playerInfluenceScore.coerceIn(0.0, 100.0) else 54.0,
            totalContributionsMillions = if (raw.totalContributionsMillions.isFinite()) max(0.0, raw.totalContributionsMillions) else 0.0
        )
    }

    private fun pickRotatingSeats(
        countries: Map<String, CountrySimState>,
        p5: List<String>,
        year: Int
    ): List<String> {
        val eligible = countries.values
            .filter { it.countryId !in p5 }
            .sortedByDescending { it.economy.gdp }
        if (eligible.isEmpty()) return emptyList()
        val shift = ((year - SimulationConfig.INITIAL_YEAR).coerceAtLeast(0) / 2) * 3
        val out = ArrayList<String>(UnitedNationsConfig.ROTATING_COUNCIL_SEATS)
        val total = eligible.size
        var idx = shift % total
        var added = 0
        while (added < min(UnitedNationsConfig.ROTATING_COUNCIL_SEATS, total)) {
            out.add(eligible[idx].countryId)
            idx = (idx + 1) % total
            added++
        }
        return out
    }

    fun chamberCooldownDays(un: UnitedNationsState, chamber: UnChamber, currentDate: SimCalendarDate): Int {
        val due = if (chamber == UnChamber.SECURITY_COUNCIL) un.nextSecurityCouncilDate else un.nextGeneralAssemblyDate
        if (due == null) return 0
        return daysBetween(currentDate, due)
    }

    fun aidCooldownDays(un: UnitedNationsState, currentDate: SimCalendarDate): Int {
        val due = un.nextAidRequestDate ?: return 0
        return daysBetween(currentDate, due)
    }

    fun effectivePlayerInfluence(state: GameState): Double {
        val player = state.playerCountry ?: return state.unitedNations.playerInfluenceScore
        val assistantBonus = player.development.activeAssistants().sumOf { it.unInfluenceBonus }
        return (state.unitedNations.playerInfluenceScore + assistantBonus).coerceIn(0.0, 100.0)
    }

    /**
     * Proposes and votes on a real UN Security Council (with P5 Veto) or General Assembly resolution.
     */
    fun executeProposeResolution(
        state: GameState,
        playerId: String,
        resolutionTypeId: String,
        targetCountryId: String?
    ): Pair<GameState, PresidentialDecisionFeedback> {
        val player = state.countries[playerId]
            ?: return state to PresidentialDecisionFeedback(0L, false, "ONU indisponível", "Assuma um governo primeiro.")
        val type = UnResolutionType.fromStableId(resolutionTypeId)
            ?: return state to PresidentialDecisionFeedback(0L, false, "Resolução inválida", "Tipo de resolução desconhecido.")

        val un = state.unitedNations
        val cooldown = chamberCooldownDays(un, type.chamber, state.calendar)
        if (cooldown > 0) {
            return state to PresidentialDecisionFeedback(
                0L,
                false,
                "Intervalo entre sessões",
                "${type.chamber.labelPt} estará disponível para nova proposta em $cooldown dia(s)."
            )
        }

        val resolvedTargetId = if (type.requiresTargetCountry) {
            val tid = targetCountryId?.takeIf { it in state.countries && it != playerId }
            if (tid == null) {
                return state to PresidentialDecisionFeedback(
                    0L,
                    false,
                    "País alvo obrigatório",
                    "Selecione um país alvo para apresentar ${type.labelPt}."
                )
            }
            tid
        } else null

        if (un.activeResolutions().any { it.type == type && it.targetCountryId == resolvedTargetId }) {
            return state to PresidentialDecisionFeedback(
                0L,
                false,
                "Resolução já vigente",
                "Esta resolução já está em vigor na ONU."
            )
        }

        val influence = effectivePlayerInfluence(state)
        val p5Votes = ArrayList<UnP5VoteBreakdown>()
        var yes = 0
        var no = 0
        var abstain = 0
        var vetoedBy: String? = null

        if (type.chamber == UnChamber.SECURITY_COUNCIL) {
            val councilIds = (un.permanentP5Ids + un.rotatingCouncilIds + listOf(playerId))
                .filter { it in state.countries }
                .distinct()

            for (voterId in councilIds) {
                val isP5 = voterId in un.permanentP5Ids
                val vote = if (voterId == playerId) {
                    UnVoteChoice.YES
                } else {
                    evaluateNationVote(
                        state = state,
                        voterId = voterId,
                        proposerId = playerId,
                        targetId = resolvedTargetId,
                        type = type,
                        proposerInfluence = influence,
                        canVeto = isP5
                    )
                }
                if (isP5) {
                    p5Votes.add(UnP5VoteBreakdown(voterId, vote))
                }
                when (vote) {
                    UnVoteChoice.YES -> yes++
                    UnVoteChoice.NO -> no++
                    UnVoteChoice.ABSTAIN -> abstain++
                    UnVoteChoice.VETO -> {
                        no++
                        if (vetoedBy == null) vetoedBy = voterId
                    }
                }
            }
        } else {
            for (voterId in state.countries.keys) {
                val vote = if (voterId == playerId) {
                    UnVoteChoice.YES
                } else {
                    evaluateNationVote(
                        state = state,
                        voterId = voterId,
                        proposerId = playerId,
                        targetId = resolvedTargetId,
                        type = type,
                        proposerInfluence = influence,
                        canVeto = false
                    )
                }
                when (vote) {
                    UnVoteChoice.YES -> yes++
                    UnVoteChoice.NO, UnVoteChoice.VETO -> no++
                    UnVoteChoice.ABSTAIN -> abstain++
                }
            }
        }

        val outcome = when {
            vetoedBy != null -> UnResolutionOutcome.VETOED
            type.chamber == UnChamber.SECURITY_COUNCIL -> {
                val needed = max(1, ((yes + no + abstain) * 0.60).toInt())
                if (yes >= needed && yes > no) UnResolutionOutcome.PASSED else UnResolutionOutcome.REJECTED
            }
            else -> if (yes > no) UnResolutionOutcome.PASSED else UnResolutionOutcome.REJECTED
        }

        val targetName = resolvedTargetId?.let { state.countries[it]?.displayName ?: it }
        val vetoName = vetoedBy?.let { state.countries[it]?.displayName ?: it }
        val summary = when (outcome) {
            UnResolutionOutcome.VETOED ->
                "Vetada por $vetoName (P5) no Conselho de Segurança ($yes a favor · $no contra · $abstain abst.)."
            UnResolutionOutcome.PASSED ->
                if (targetName != null) "Aprovada sobre $targetName ($yes a favor · $no contra · $abstain abst.)."
                else "Aprovada em plenário ($yes a favor · $no contra · $abstain abst.)."
            UnResolutionOutcome.REJECTED ->
                "Rejeitada em votação ($yes a favor · $no contra · $abstain abst.)."
        }

        val record = UnResolutionRecord(
            resolutionId = "un_${state.calendar.yearMonthKey}_${state.tickCount}_${type.stableId}",
            type = type,
            proposerId = playerId,
            targetCountryId = resolvedTargetId,
            votedDate = state.calendar,
            outcome = outcome,
            yesVotes = yes,
            noVotes = no,
            abstentions = abstain,
            vetoedByCountryId = vetoedBy,
            p5Votes = p5Votes,
            remainingMonths = if (outcome == UnResolutionOutcome.PASSED) type.durationMonths else 0,
            summaryPt = summary
        )

        val nextScDate = if (type.chamber == UnChamber.SECURITY_COUNCIL) {
            addDays(state.calendar, UnitedNationsConfig.SECURITY_COUNCIL_COOLDOWN_DAYS)
        } else un.nextSecurityCouncilDate
        val nextGaDate = if (type.chamber == UnChamber.GENERAL_ASSEMBLY) {
            addDays(state.calendar, UnitedNationsConfig.GENERAL_ASSEMBLY_COOLDOWN_DAYS)
        } else un.nextGeneralAssemblyDate

        val influenceDelta = when (outcome) {
            UnResolutionOutcome.PASSED -> 4.0
            UnResolutionOutcome.VETOED -> -1.5
            UnResolutionOutcome.REJECTED -> -2.0
        }

        var working = state.copy(
            unitedNations = un.copy(
                resolutions = (listOf(record) + un.resolutions).take(UnitedNationsConfig.MAX_HISTORY_RECORDS),
                playerInfluenceScore = (un.playerInfluenceScore + influenceDelta).coerceIn(5.0, 100.0),
                nextSecurityCouncilDate = nextScDate,
                nextGeneralAssemblyDate = nextGaDate
            )
        )

        // Apply immediate binding consequences for Security Council ceasefire / sanctions
        if (outcome == UnResolutionOutcome.PASSED && resolvedTargetId != null) {
            working = applyBindingResolutionImpact(working, playerId, resolvedTargetId, type)
        }

        val title = when (outcome) {
            UnResolutionOutcome.PASSED -> "ONU Aprovada · ${type.labelPt}"
            UnResolutionOutcome.VETOED -> "VETO P5 · ${type.labelPt}"
            UnResolutionOutcome.REJECTED -> "ONU Rejeitada · ${type.labelPt}"
        }
        working = ActionNotificationSystem.appendNotification(
            state = working,
            id = "ntf_un_${record.resolutionId}",
            date = state.calendar,
            category = NotificationCategory.ONU,
            outcome = if (outcome == UnResolutionOutcome.PASSED) NotificationOutcome.CONCLUIDO else NotificationOutcome.RECUSADO,
            titlePt = title,
            detailPt = summary,
            relatedCountryId = resolvedTargetId ?: playerId
        )
        return working to PresidentialDecisionFeedback(0L, true, title, summary)
    }

    private fun evaluateNationVote(
        state: GameState,
        voterId: String,
        proposerId: String,
        targetId: String?,
        type: UnResolutionType,
        proposerInfluence: Double,
        canVeto: Boolean
    ): UnVoteChoice {
        val voter = state.countries[voterId] ?: return UnVoteChoice.ABSTAIN
        val relProposer = DiplomacySystem.getRelation(state.diplomacy, voterId, proposerId)
        val opinionProposer = relProposer.opinionFrom(voterId)

        // If the voter IS the target of a punitive Security Council resolution -> VETO (if P5) or NO!
        if (targetId != null && voterId == targetId &&
            (type == UnResolutionType.UNSC_SANCTIONS || type == UnResolutionType.UNSC_ARMS_EMBARGO)
        ) {
            return if (canVeto) UnVoteChoice.VETO else UnVoteChoice.NO
        }

        var score = (proposerInfluence - 48.0) * 0.45 + opinionProposer * 0.40 + (relProposer.trust - 45.0) * 0.25

        if (targetId != null) {
            val relTarget = DiplomacySystem.getRelation(state.diplomacy, voterId, targetId)
            val targetOpinion = relTarget.opinionFrom(voterId)
            val alliedWithTarget = state.diplomacy.activeTreatiesBetween(voterId, targetId).any { it.type.isAllianceClass }
            when (type) {
                UnResolutionType.UNSC_SANCTIONS, UnResolutionType.UNSC_ARMS_EMBARGO -> {
                    // Allies of the target strongly oppose or veto sanctions; nations with high tension support them
                    if (alliedWithTarget) score -= 42.0
                    score -= targetOpinion * 0.48
                    score += (relTarget.tension - 20.0) * 0.55
                    if (relTarget.atWar) score += 35.0
                }
                UnResolutionType.UNSC_CEASEFIRE -> {
                    score += 18.0 + (if (relTarget.atWar) 14.0 else 0.0)
                }
                else -> Unit
            }
        } else {
            when (type) {
                UnResolutionType.UNGA_CLIMATE_ACCORD -> {
                    score += (voter.development.cleanEnergyShare * 24.0) + (voter.development.ecologyIndex - 50.0) * 0.35
                }
                UnResolutionType.UNGA_FOOD_WATER_FUND -> {
                    score += 16.0
                }
                UnResolutionType.UNGA_FREE_TRADE_CORRIDOR -> {
                    score += 12.0 - voter.development.taxProfile.importTariffRate * 35.0
                }
                UnResolutionType.UNGA_SUSTAINABLE_DEV -> {
                    score += 14.0 + (60.0 - voter.development.infrastructureIndex) * 0.25
                }
                UnResolutionType.UNSC_NUCLEAR_NON_PROLIFERATION -> {
                    score += 12.0 - (if (voter.development.nativeUranium && voter.government.political.stability < 50.0) 18.0 else 0.0)
                }
                else -> Unit
            }
        }

        return when {
            canVeto && score <= -24.0 -> UnVoteChoice.VETO
            score >= 6.0 -> UnVoteChoice.YES
            score <= -8.0 -> UnVoteChoice.NO
            else -> UnVoteChoice.ABSTAIN
        }
    }

    private fun applyBindingResolutionImpact(
        state: GameState,
        proposerId: String,
        targetId: String,
        type: UnResolutionType
    ): GameState {
        val updatedRelations = LinkedHashMap(state.diplomacy.relations)
        when (type) {
            UnResolutionType.UNSC_CEASEFIRE -> {
                for ((key, rel) in state.diplomacy.relations) {
                    if (rel.involves(targetId) && (rel.atWar || rel.tension > 45.0)) {
                        updatedRelations[key] = rel.copy(
                            atWar = false,
                            tension = min(rel.tension, 28.0),
                            status = if (rel.status == DiplomaticStatus.HOSTILE) DiplomaticStatus.TENSE else rel.status,
                            recentFactors = (listOf("${state.calendar.formatPtBr()}: Cessar-fogo vinculante da ONU") + rel.recentFactors)
                                .take(DiplomacyConfig.MAX_FACTORS_PER_PAIR)
                        )
                    }
                }
            }
            UnResolutionType.UNSC_SANCTIONS -> {
                val rel = DiplomacySystem.getRelation(state.diplomacy, proposerId, targetId)
                updatedRelations[rel.pairKey] = rel.copy(
                    sanctionsActive = true,
                    recentFactors = (listOf("${state.calendar.formatPtBr()}: Sanções multilaterais da ONU") + rel.recentFactors)
                        .take(DiplomacyConfig.MAX_FACTORS_PER_PAIR)
                )
            }
            else -> Unit
        }
        return state.copy(diplomacy = state.diplomacy.copy(relations = updatedRelations))
    }

    fun executeContributeToUnFund(
        state: GameState,
        playerId: String
    ): Pair<GameState, PresidentialDecisionFeedback> {
        val player = state.countries[playerId]
            ?: return state to PresidentialDecisionFeedback(0L, false, "ONU indisponível", "País inválido.")
        val monthlyGdp = max(player.economy.gdp, EconomyConfig.MIN_GDP_MILLIONS) / 12.0
        val amount = max(12.0, monthlyGdp * 0.045)
        if (player.economy.treasury < amount) {
            return state to PresidentialDecisionFeedback(
                0L,
                false,
                "Tesouro insuficiente",
                "Contribuir para o Fundo da ONU requer ${EconomyConfig.formatOrbes(amount)}."
            )
        }
        val nextEcon = player.economy.copy(treasury = max(0.0, player.economy.treasury - amount))
        val nextDev = player.development.copy(ecologyIndex = (player.development.ecologyIndex + 1.8).coerceAtMost(100.0))
        val nextCountries = LinkedHashMap(state.countries).apply {
            put(playerId, player.copy(economy = nextEcon, development = nextDev))
        }
        val nextUn = state.unitedNations.copy(
            playerInfluenceScore = (state.unitedNations.playerInfluenceScore + 7.5).coerceAtMost(100.0),
            totalContributionsMillions = state.unitedNations.totalContributionsMillions + amount
        )
        return state.copy(countries = nextCountries, unitedNations = nextUn) to PresidentialDecisionFeedback(
            0L,
            true,
            "Contribuição à ONU",
            "${EconomyConfig.formatOrbes(amount)} destinados a programas globais (+7,5 influência e +1,8 ecologia)."
        )
    }

    fun executeRequestUnAid(
        state: GameState,
        playerId: String
    ): Pair<GameState, PresidentialDecisionFeedback> {
        val player = state.countries[playerId]
            ?: return state to PresidentialDecisionFeedback(0L, false, "ONU indisponível", "País inválido.")
        val un = state.unitedNations
        val cooldown = aidCooldownDays(un, state.calendar)
        if (cooldown > 0) {
            return state to PresidentialDecisionFeedback(
                0L,
                false,
                "Ajuda ONU em carência",
                "Novo pacote humanitário/FMI disponível em $cooldown dia(s)."
            )
        }
        if (un.hasActiveSanctionOn(playerId)) {
            return state to PresidentialDecisionFeedback(
                0L,
                false,
                "Ajuda bloqueada",
                "Países sob sanções do Conselho de Segurança não podem receber pacotes da ONU."
            )
        }
        val influence = effectivePlayerInfluence(state)
        if (influence < 35.0) {
            return state to PresidentialDecisionFeedback(
                0L,
                false,
                "Influência insuficiente",
                "Eleve sua credibilidade na ONU acima de 35 para solicitar ajuda."
            )
        }
        val monthlyGdp = max(player.economy.gdp, EconomyConfig.MIN_GDP_MILLIONS) / 12.0
        val grant = max(18.0, monthlyGdp * (0.06 + (influence / 100.0) * 0.08))
        val nextEcon = player.economy.copy(
            treasury = (player.economy.treasury + grant).coerceAtMost(EconomyConfig.MAX_GDP_MILLIONS)
        )
        val nextCountries = LinkedHashMap(state.countries).apply {
            put(playerId, player.copy(economy = nextEcon))
        }
        val nextUn = un.copy(
            playerInfluenceScore = (un.playerInfluenceScore - 3.0).coerceAtLeast(10.0),
            nextAidRequestDate = addDays(state.calendar, UnitedNationsConfig.AID_REQUEST_COOLDOWN_DAYS)
        )
        return state.copy(countries = nextCountries, unitedNations = nextUn) to PresidentialDecisionFeedback(
            0L,
            true,
            "Pacote ONU / FMI aprovado",
            "${EconomyConfig.formatOrbes(grant)} creditados ao tesouro nacional."
        )
    }

    fun stepMonthlyUn(state: GameState, currentDate: SimCalendarDate): GameState {
        val un = state.unitedNations
        val updatedResolutions = un.resolutions.map { res ->
            if (res.isActive) res.copy(remainingMonths = max(0, res.remainingMonths - 1)) else res
        }
        val player = state.playerCountry
        var nextInfluence = un.playerInfluenceScore
        if (player != null) {
            if (player.development.ecologyIndex >= 70.0) nextInfluence += 0.45
            else if (player.development.ecologyIndex < 38.0) nextInfluence -= 0.55
            val atWarAny = state.diplomacy.relations.values.any { it.involves(player.countryId) && it.atWar }
            if (atWarAny) nextInfluence -= 1.2
        }
        val shouldRotate = currentDate.year - un.lastCouncilRotationYear >= 2
        val nextRotating = if (shouldRotate) {
            pickRotatingSeats(state.countries, un.permanentP5Ids, currentDate.year)
        } else un.rotatingCouncilIds

        return state.copy(
            unitedNations = un.copy(
                resolutions = updatedResolutions,
                rotatingCouncilIds = nextRotating,
                lastCouncilRotationYear = if (shouldRotate) currentDate.year else un.lastCouncilRotationYear,
                playerInfluenceScore = nextInfluence.coerceIn(5.0, 100.0)
            )
        )
    }

    private fun addDays(start: SimCalendarDate, days: Int): SimCalendarDate {
        var d = start
        repeat(days.coerceAtLeast(0)) {
            d = d.nextDay()
        }
        return d
    }

    private fun daysBetween(from: SimCalendarDate, to: SimCalendarDate): Int {
        if (to.year < from.year) return 0
        if (to.year == from.year && to.month < from.month) return 0
        if (to.year == from.year && to.month == from.month && to.day <= from.day) return 0
        var cursor = from
        var count = 0
        while (count < 730 && (cursor.year != to.year || cursor.month != to.month || cursor.day != to.day)) {
            cursor = cursor.nextDay()
            count++
        }
        return count
    }
}
