package com.example.simulation

import com.example.geo.WorldMapDocument
import kotlin.math.abs
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.min

/**
 * Stage 7 Diplomacy & International Relations System registered on SimSystemPhase.DIPLOMACY (order 8).
 *
 * Execution cadence:
 * - Daily tick:
 *   1) Completes 30-day embassy constructions whose completion date has arrived.
 *   2) Advances physical diplomatic courier missions (7 days outbound -> target evaluation -> 7 days return -> delivery).
 *   3) Resolves any legacy proposals without an attached courier mission and expires stale counter-proposals.
 * - Monthly tick (`isNewMonth`): Advances active treaty durations, expires finished treaties,
 *   updates bilateral relation drift (including Stage 6 trade partnership goodwill), and refreshes
 *   diplomatic status cleanly without touching frozen/paused states.
 */
class DiplomacySystem : SimTickSystem {

    override val phase: SimSystemPhase = SimSystemPhase.DIPLOMACY
    override val systemId: String = "world_diplomacy_v1"

    override fun onTick(state: GameState, context: SimTickContext): GameState {
        if (state.countries.isEmpty()) return state

        var working = resolveEmbassyConstructionsDaily(state, context.currentDate)
        working = resolveActiveMissionsDaily(working, context.currentDate)
        working = resolveDueProposalsDaily(working, context.currentDate)

        val currentYm = context.currentDate.yearMonthKey
        if (context.isNewMonth && working.diplomacy.lastDiplomacyProcessedYearMonth < currentYm) {
            working = stepMonthlyDiplomacy(working, context.currentDate)
        }

        return working
    }

    companion object {

        /**
         * Creates clean initial DiplomacyWorldState at scenario start (Day 1, 01/01/2026).
         */
        fun createInitialDiplomacyState(
            initialYearMonth: Int = SimCalendarDate.INITIAL.yearMonthKey
        ): DiplomacyWorldState = DiplomacyWorldState(
            relations = emptyMap(),
            proposals = emptyList(),
            treaties = emptyList(),
            events = emptyList(),
            activeMissions = emptyList(),
            lastDiplomacyProcessedYearMonth = initialYearMonth,
            diplomacyVersion = DiplomacyConfig.DIPLOMACY_VERSION,
            dataOrigin = DiplomacyConfig.DATA_ORIGIN
        )

        /**
         * Resolves canonical relation between any two countries (returning neutral baseline if sparse).
         */
        fun getRelation(diplomacy: DiplomacyWorldState, id1: String, id2: String): BilateralRelation {
            val key = DiplomacyConfig.canonicalKey(id1, id2)
            val existing = diplomacy.relations[key]
            if (existing != null) return existing
            val (a, b) = DiplomacyConfig.canonicalPair(id1, id2)
            return BilateralRelation(countryA = a, countryB = b)
        }

        /**
         * Returns current cost & Foreign Affairs effectiveness quotes for a country pair.
         */
        fun computeActionQuotes(
            actor: CountrySimState,
            relation: BilateralRelation,
            currentDate: SimCalendarDate
        ): DiplomacyActionQuotes {
            val monthlyGdp = max(actor.economy.gdp, EconomyConfig.MIN_GDP_MILLIONS) / 12.0
            val faPrio = actor.government.ministryState(MinistryId.FOREIGN_AFFAIRS)?.priority ?: MinistryPriority.NORMAL
            val costMult = when (faPrio) {
                MinistryPriority.HIGH -> 0.90
                MinistryPriority.NORMAL -> 1.00
                MinistryPriority.LOW -> 1.12
            }
            val effectFactor = when (faPrio) {
                MinistryPriority.HIGH -> 1.24
                MinistryPriority.NORMAL -> 1.00
                MinistryPriority.LOW -> 0.80
            }
            val embassyCost = max(
                DiplomacyConfig.EMBASSY_BUILD_FLOOR_MILLIONS,
                monthlyGdp * DiplomacyConfig.EMBASSY_BUILD_GDP_MONTH_SHARE * costMult
            )
            val improveCost = max(
                DiplomacyConfig.IMPROVE_RELATIONS_FLOOR_MILLIONS,
                monthlyGdp * DiplomacyConfig.IMPROVE_RELATIONS_GDP_MONTH_SHARE * costMult
            )
            val tensionCost = max(
                DiplomacyConfig.REDUCE_TENSION_FLOOR_MILLIONS,
                monthlyGdp * DiplomacyConfig.REDUCE_TENSION_GDP_MONTH_SHARE * costMult
            )

            val lastDate = relation.lastActionDate
            val cooldownLeft = if (lastDate != null) {
                val daysSince = daysBetween(lastDate, currentDate)
                max(0, DiplomacyConfig.ACTION_COOLDOWN_DAYS - daysSince)
            } else {
                0
            }

            val supportCost = max(
                DiplomacyConfig.SUPPORT_AID_FLOOR_MILLIONS,
                monthlyGdp * DiplomacyConfig.SUPPORT_AID_GDP_MONTH_SHARE
            )
            val fiscalCost = max(
                DiplomacyConfig.FISCAL_ADJUSTMENT_FLOOR_MILLIONS,
                monthlyGdp * DiplomacyConfig.FISCAL_ADJUSTMENT_GDP_MONTH_SHARE * costMult
            )
            val spyCost = max(
                DiplomacyConfig.ESPIONAGE_FLOOR_MILLIONS,
                monthlyGdp * DiplomacyConfig.ESPIONAGE_GDP_MONTH_SHARE * costMult
            )
            val attackCost = max(
                DiplomacyConfig.WAR_STRIKE_FLOOR_MILLIONS,
                monthlyGdp * DiplomacyConfig.WAR_STRIKE_GDP_MONTH_SHARE
            )

            return DiplomacyActionQuotes(
                embassyCostMillions = embassyCost,
                improveRelationsCostMillions = improveCost,
                reduceTensionCostMillions = tensionCost,
                foreignAffairsFactor = effectFactor,
                cooldownRemainingDays = cooldownLeft,
                supportCostMillions = supportCost,
                fiscalAdjustmentCostMillions = fiscalCost,
                espionageCostMillions = spyCost,
                attackCostMillions = attackCost
            )
        }

        /**
         * Synthesizes a deterministic composite National Power & Financial Health assessment from
         * live Stage 1..6 state (never fabricated).
         */
        fun computeNationalPowerAssessment(country: CountrySimState): NationalPowerAssessment {
            val gdp = max(country.economy.gdp, EconomyConfig.MIN_GDP_MILLIONS)
            val treasury = max(0.0, country.economy.treasury)
            val debtRatio = country.economy.debtToGdpRatio.coerceIn(0.0, EconomyConfig.MAX_DEBT_TO_GDP_RATIO)
            val defenseMonthly = max(
                0.0,
                country.government.ministryState(MinistryId.DEFENSE)?.allocatedBudgetMonthly
                    ?: country.economy.expenses.defenseAggregate
            )
            val popMillions = (country.populationState.totalPopulation.coerceAtLeast(1L)) / 1_000_000.0
            val stability = country.government.political.stability.coerceIn(0.0, 100.0)

            val economicScore = (ln(1.0 + gdp / 120.0) * 16.5).coerceIn(2.0, 95.0)
            val treasuryMonths = treasury / max(gdp / 12.0, 1.0)
            val financialHealthScore = (
                (treasuryMonths * 18.0).coerceIn(0.0, 24.0) +
                    ((1.15 - debtRatio) * 20.0).coerceIn(0.0, 22.0)
                ).coerceIn(1.0, 46.0)
            val militaryBudgetScore = (ln(1.0 + defenseMonthly * 0.45) * 12.5).coerceIn(1.0, 65.0)
            val demographicScaleScore = (ln(1.0 + popMillions) * 4.5).coerceIn(0.5, 25.0)
            val stabilityScore = (stability * 0.22).coerceIn(0.0, 22.0)

            val composite = economicScore + financialHealthScore * 0.65 + militaryBudgetScore + demographicScaleScore + stabilityScore
            return NationalPowerAssessment(
                countryId = country.countryId,
                compositePowerScore = composite,
                economicScore = economicScore,
                financialHealthScore = financialHealthScore,
                militaryBudgetScore = militaryBudgetScore,
                stabilityScore = stabilityScore,
                treasuryMillions = treasury,
                gdpMillions = gdp,
                debtToGdpRatio = debtRatio
            )
        }

        /**
         * Returns remaining days until embassy construction completes (0 if not under construction).
         */
        fun embassyRemainingDays(rel: BilateralRelation, currentDate: SimCalendarDate): Int {
            if (!rel.embassyUnderConstruction) return 0
            val due = rel.embassyCompletionDate ?: return 0
            return daysBetween(currentDate, due)
        }

        /**
         * Returns remaining days in the current transit leg (outbound or return) for a diplomatic mission.
         */
        fun missionLegRemainingDays(mission: DiplomaticMissionRecord, currentDate: SimCalendarDate): Int {
            val targetDate = if (mission.phase == DiplomaticMissionPhase.OUTBOUND) {
                mission.outboundArrivalDate
            } else {
                mission.returnArrivalDate
            }
            return daysBetween(currentDate, targetDate)
        }

        /**
         * Returns total remaining days until the aircraft/ship returns home and unlocks a new dispatch.
         */
        fun missionTotalRemainingDays(mission: DiplomaticMissionRecord, currentDate: SimCalendarDate): Int =
            daysBetween(currentDate, mission.returnArrivalDate)

        private fun checkMissionChannelBlocked(
            state: GameState,
            actorId: String,
            targetId: String,
            targetName: String
        ): PresidentialDecisionFeedback? {
            val existing = state.diplomacy.activeMissionBetween(actorId, targetId) ?: return null
            val totalLeft = max(1, missionTotalRemainingDays(existing, state.calendar))
            val vehicle = existing.transportMode.labelPt
            val phaseDesc = if (existing.phase == DiplomaticMissionPhase.OUTBOUND) "em ida" else "retornando"
            return PresidentialDecisionFeedback(
                0L,
                false,
                "Comitiva em trânsito · $targetName",
                "$vehicle $phaseDesc. Aguarde o retorno ($totalLeft dia(s)) para um novo envio."
            )
        }

        private fun createDiplomaticMission(
            state: GameState,
            origin: CountrySimState,
            target: CountrySimState,
            kind: DiplomaticMissionKind,
            document: WorldMapDocument?,
            proposalId: String? = null,
            proposalAccepted: Boolean = false,
            committedCostMillions: Double = 0.0
        ): DiplomaticMissionRecord {
            val route = DiplomaticRoutePlanner.planRoute(document, origin, target)
            val departed = state.calendar
            val outboundArrival = addDays(departed, DiplomacyConfig.DIPLOMATIC_TRANSIT_LEG_DAYS)
            val returnArrival = addDays(outboundArrival, DiplomacyConfig.DIPLOMATIC_TRANSIT_LEG_DAYS)
            val id = "mis_${departed.yearMonthKey}_${state.tickCount}_${origin.countryId}_${target.countryId}_${kind.name}_${state.diplomacy.activeMissions.size}"
            return DiplomaticMissionRecord(
                missionId = id,
                originId = origin.countryId,
                targetId = target.countryId,
                kind = kind,
                transportMode = route.transportMode,
                phase = DiplomaticMissionPhase.OUTBOUND,
                departedDate = departed,
                outboundArrivalDate = outboundArrival,
                returnArrivalDate = returnArrival,
                startWorldX = route.startWorldX,
                startWorldY = route.startWorldY,
                endWorldX = route.endWorldX,
                endWorldY = route.endWorldY,
                arcHeightWorld = route.arcHeightWorld,
                proposalId = proposalId,
                proposalAccepted = proposalAccepted,
                committedCostMillions = committedCostMillions
            )
        }

        /**
         * Starts a 1-month (30 simulated days) embassy construction project between [actorId] and [targetId].
         * Treaties remain locked until construction finishes on day 30.
         */
        fun executeBuildEmbassy(
            state: GameState,
            actorId: String,
            targetId: String
        ): Pair<GameState, PresidentialDecisionFeedback> {
            val actor = state.countries[actorId]
            val target = state.countries[targetId]
            if (actor == null || target == null || actorId == targetId) {
                return state to PresidentialDecisionFeedback(0L, false, "Embaixada indisponível", "País alvo inválido.")
            }

            val curRel = getRelation(state.diplomacy, actorId, targetId)
            if (curRel.embassyEstablished) {
                return state to PresidentialDecisionFeedback(
                    0L,
                    false,
                    "Embaixada · ${target.displayName}",
                    "Já existe embaixada ativa entre os dois países."
                )
            }
            if (curRel.embassyUnderConstruction) {
                val left = max(1, embassyRemainingDays(curRel, state.calendar))
                return state to PresidentialDecisionFeedback(
                    0L,
                    false,
                    "Embaixada em obras · ${target.displayName}",
                    "Construção em andamento. Conclusão prevista em $left dia(s)."
                )
            }

            val quotes = computeActionQuotes(actor, curRel, state.calendar)
            val cost = quotes.embassyCostMillions
            if (actor.economy.treasury < cost) {
                return state to PresidentialDecisionFeedback(
                    0L,
                    false,
                    "Tesouro insuficiente",
                    "São necessários ${EconomyConfig.formatOrbes(cost)} para iniciar a embaixada."
                )
            }
            if (curRel.status == DiplomaticStatus.HOSTILE || curRel.tension > 85.0) {
                return state to PresidentialDecisionFeedback(
                    0L,
                    false,
                    "Tensão extrema",
                    "Reduza a tensão abaixo de 85 antes de construir uma embaixada."
                )
            }

            val nextActor = actor.copy(
                economy = actor.economy.copy(treasury = max(0.0, actor.economy.treasury - cost))
            )
            val completionDate = addDays(state.calendar, DiplomacyConfig.EMBASSY_CONSTRUCTION_DAYS)
            val updatedRel = curRel.copy(
                embassyEstablished = false,
                embassyUnderConstruction = true,
                embassyConstructionStartDate = state.calendar,
                embassyCompletionDate = completionDate,
                lastActionDate = state.calendar,
                recentFactors = (listOf("${state.calendar.formatPtBr()}: Obras da embaixada iniciadas (30 dias)") + curRel.recentFactors)
                    .take(DiplomacyConfig.MAX_FACTORS_PER_PAIR)
            )

            val ev = DiplomaticEventRecord(
                date = state.calendar,
                actorId = actorId,
                targetId = targetId,
                titlePt = "Obra de embaixada: ${target.displayName}",
                detailPt = "Construção iniciada (${EconomyConfig.formatOrbes(cost)}). Inauguração prevista em ${completionDate.formatPtBr()} (1 mês).",
                isPositive = true
            )
            val nextState = applyDiplomacyUpdate(
                state = state,
                updatedCountry = nextActor,
                updatedRelation = updatedRel,
                newEvent = ev
            )
            return nextState to PresidentialDecisionFeedback(
                0L,
                true,
                "Obra Iniciada · ${target.displayName}",
                "Embaixada em construção (${EconomyConfig.formatOrbes(cost)}). Conclusão em 1 mês (${completionDate.formatPtBr()})."
            )
        }

        /**
         * Dispatches a diplomatic mission (airplane or ship, 7d outbound + 7d return) to improve bilateral opinion & trust.
         */
        fun executeImproveRelations(
            state: GameState,
            actorId: String,
            targetId: String,
            document: WorldMapDocument? = null
        ): Pair<GameState, PresidentialDecisionFeedback> {
            val actor = state.countries[actorId]
            val target = state.countries[targetId]
            if (actor == null || target == null || actorId == targetId) {
                return state to PresidentialDecisionFeedback(0L, false, "Ação indisponível", "País alvo inválido.")
            }
            checkMissionChannelBlocked(state, actorId, targetId, target.displayName)?.let { return state to it }
            val curRel = getRelation(state.diplomacy, actorId, targetId)
            val quotes = computeActionQuotes(actor, curRel, state.calendar)
            if (quotes.cooldownRemainingDays > 0) {
                return state to PresidentialDecisionFeedback(
                    0L,
                    false,
                    "Aguardando intervalo",
                    "Nova missão diplomática disponível em ${quotes.cooldownRemainingDays} dia(s)."
                )
            }
            val cost = quotes.improveRelationsCostMillions
            if (actor.economy.treasury < cost) {
                return state to PresidentialDecisionFeedback(
                    0L,
                    false,
                    "Tesouro insuficiente",
                    "Missão diplomática requer ${EconomyConfig.formatOrbes(cost)}."
                )
            }

            val nextActor = actor.copy(
                economy = actor.economy.copy(treasury = max(0.0, actor.economy.treasury - cost))
            )
            val mission = createDiplomaticMission(
                state = state,
                origin = nextActor,
                target = target,
                kind = DiplomaticMissionKind.IMPROVE_RELATIONS,
                document = document,
                committedCostMillions = cost
            )
            val ev = DiplomaticEventRecord(
                date = state.calendar,
                actorId = actorId,
                targetId = targetId,
                titlePt = "${mission.transportMode.labelPt} enviado: ${target.displayName}",
                detailPt = "Missão de aproximação em trânsito (7d ida + 7d volta).",
                isPositive = true
            )
            val nextCountries = LinkedHashMap(state.countries).apply { put(nextActor.countryId, nextActor) }
            val nextState = state.copy(
                countries = nextCountries,
                diplomacy = state.diplomacy.copy(
                    activeMissions = (listOf(mission) + state.diplomacy.activeMissions).take(DiplomacyConfig.MAX_ACTIVE_MISSIONS),
                    events = (listOf(ev) + state.diplomacy.events).take(DiplomacyConfig.MAX_RECENT_EVENTS)
                )
            )
            return nextState to PresidentialDecisionFeedback(
                0L,
                true,
                "${mission.transportMode.labelPt} · ${target.displayName}",
                "Missão de aproximação despachada (${EconomyConfig.formatOrbes(cost)}). Ida 7d + retorno 7d."
            )
        }

        /**
         * Dispatches a crisis de-escalation mission (7d outbound + 7d return) to reduce bilateral tension.
         */
        fun executeReduceTension(
            state: GameState,
            actorId: String,
            targetId: String,
            document: WorldMapDocument? = null
        ): Pair<GameState, PresidentialDecisionFeedback> {
            val actor = state.countries[actorId]
            val target = state.countries[targetId]
            if (actor == null || target == null || actorId == targetId) {
                return state to PresidentialDecisionFeedback(0L, false, "Ação indisponível", "País alvo inválido.")
            }
            checkMissionChannelBlocked(state, actorId, targetId, target.displayName)?.let { return state to it }
            val curRel = getRelation(state.diplomacy, actorId, targetId)
            if (curRel.tension <= 1.0) {
                return state to PresidentialDecisionFeedback(
                    0L,
                    false,
                    "Tensão mínima",
                    "A tensão bilateral já está próxima de zero."
                )
            }
            val quotes = computeActionQuotes(actor, curRel, state.calendar)
            if (quotes.cooldownRemainingDays > 0) {
                return state to PresidentialDecisionFeedback(
                    0L,
                    false,
                    "Aguardando intervalo",
                    "Nova negociação disponível em ${quotes.cooldownRemainingDays} dia(s)."
                )
            }
            val cost = quotes.reduceTensionCostMillions
            if (actor.economy.treasury < cost) {
                return state to PresidentialDecisionFeedback(
                    0L,
                    false,
                    "Tesouro insuficiente",
                    "Reduzir tensão requer ${EconomyConfig.formatOrbes(cost)}."
                )
            }

            val nextActor = actor.copy(
                economy = actor.economy.copy(treasury = max(0.0, actor.economy.treasury - cost))
            )
            val mission = createDiplomaticMission(
                state = state,
                origin = nextActor,
                target = target,
                kind = DiplomaticMissionKind.REDUCE_TENSION,
                document = document,
                committedCostMillions = cost
            )
            val ev = DiplomaticEventRecord(
                date = state.calendar,
                actorId = actorId,
                targetId = targetId,
                titlePt = "${mission.transportMode.labelPt} enviado: ${target.displayName}",
                detailPt = "Comitiva de distensão a caminho (7d ida + 7d volta).",
                isPositive = true
            )
            val nextCountries = LinkedHashMap(state.countries).apply { put(nextActor.countryId, nextActor) }
            val nextState = state.copy(
                countries = nextCountries,
                diplomacy = state.diplomacy.copy(
                    activeMissions = (listOf(mission) + state.diplomacy.activeMissions).take(DiplomacyConfig.MAX_ACTIVE_MISSIONS),
                    events = (listOf(ev) + state.diplomacy.events).take(DiplomacyConfig.MAX_RECENT_EVENTS)
                )
            )
            return nextState to PresidentialDecisionFeedback(
                0L,
                true,
                "${mission.transportMode.labelPt} · ${target.displayName}",
                "Comitiva de distensão despachada (${EconomyConfig.formatOrbes(cost)}). Ida 7d + retorno 7d."
            )
        }

        /**
         * Submits a formal treaty proposal via physical diplomatic courier (7d outbound + 7d return).
         * Enforces completed Embassy prerequisite and blocks new dispatches until the vehicle returns.
         */
        fun executeProposeTreaty(
            state: GameState,
            proposerId: String,
            request: PresidentialDecisionRequest.ProposeTreaty,
            document: WorldMapDocument? = null
        ): Pair<GameState, PresidentialDecisionFeedback> {
            val proposer = state.countries[proposerId]
            val target = state.countries[request.targetCountryId]
            if (proposer == null || target == null || proposerId == request.targetCountryId) {
                return state to PresidentialDecisionFeedback(0L, false, "Proposta inválida", "País alvo inválido.")
            }
            checkMissionChannelBlocked(state, proposerId, target.countryId, target.displayName)?.let { return state to it }

            val rel = getRelation(state.diplomacy, proposerId, request.targetCountryId)
            val treatyType = request.treatyType
            if (treatyType.requiresEmbassy && !rel.embassyEstablished) {
                val msg = if (rel.embassyUnderConstruction) {
                    val left = max(1, embassyRemainingDays(rel, state.calendar))
                    "Embaixada com ${target.displayName} ainda em construção (faltam $left dia(s))."
                } else {
                    "Construa uma embaixada com ${target.displayName} (1 mês) antes de propor ${treatyType.labelPt}."
                }
                return state to PresidentialDecisionFeedback(
                    0L,
                    false,
                    "Embaixada obrigatória",
                    msg
                )
            }

            if (state.diplomacy.activeTreatiesBetween(proposerId, target.countryId).any { it.type == treatyType }) {
                return state to PresidentialDecisionFeedback(
                    0L,
                    false,
                    treatyType.labelPt,
                    "Já existe ${treatyType.labelPt} ativo com ${target.displayName}."
                )
            }
            if (state.diplomacy.openProposalsBetween(proposerId, target.countryId).any { it.treatyType == treatyType }) {
                return state to PresidentialDecisionFeedback(
                    0L,
                    false,
                    treatyType.labelPt,
                    "Já há uma proposta aberta desse tipo com ${target.displayName}."
                )
            }
            if (rel.status == DiplomaticStatus.HOSTILE || rel.atWar) {
                return state to PresidentialDecisionFeedback(
                    0L,
                    false,
                    "Relação hostil",
                    "Reduza a hostilidade com ${target.displayName} antes de negociar tratados."
                )
            }

            val safePayment = if (request.proposedPaymentMillions.isFinite() && request.proposedPaymentMillions > 0.0) {
                request.proposedPaymentMillions.coerceAtMost(proposer.economy.treasury)
            } else 0.0
            if (proposer.economy.treasury < safePayment) {
                return state to PresidentialDecisionFeedback(
                    0L,
                    false,
                    "Tesouro insuficiente",
                    "Fundo ofertado excede o tesouro nacional."
                )
            }

            val safeDuration = request.durationMonths.coerceIn(12, 72)
            val proposerPower = computeNationalPowerAssessment(proposer)
            val targetPower = computeNationalPowerAssessment(target)
            val totalTripDays = DiplomacyConfig.DIPLOMATIC_TRANSIT_LEG_DAYS * 2
            val dueDate = addDays(state.calendar, totalTripDays)
            val pid = "prop_${state.calendar.yearMonthKey}_${state.tickCount}_${proposerId}_${target.countryId}_${treatyType.name}"

            val mission = createDiplomaticMission(
                state = state,
                origin = proposer,
                target = target,
                kind = DiplomaticMissionKind.TREATY_PROPOSAL,
                document = document,
                proposalId = pid
            )

            val proposal = DiplomaticProposal(
                proposalId = pid,
                proposerId = proposerId,
                targetId = target.countryId,
                treatyType = treatyType,
                durationMonths = safeDuration,
                proposedPaymentMillions = safePayment,
                status = ProposalStatus.PENDING_AI_REVIEW,
                createdDate = state.calendar,
                responseDueDate = dueDate,
                aiEvaluationSummaryPt = "${mission.transportMode.labelPt} em rota para ${target.displayName} (7d ida + 7d volta).",
                proposerPowerScore = proposerPower.compositePowerScore,
                targetPowerScore = targetPower.compositePowerScore
            )

            val ev = DiplomaticEventRecord(
                date = state.calendar,
                actorId = proposerId,
                targetId = target.countryId,
                titlePt = "${mission.transportMode.labelPt}: ${treatyType.shortLabelPt}",
                detailPt = "Partiu para ${target.displayName}. Resposta oficial ao retornar em ${dueDate.formatPtBr()} (7d ida + 7d volta).",
                isPositive = true
            )

            val nextDiplo = state.diplomacy.copy(
                proposals = (listOf(proposal) + state.diplomacy.proposals).take(DiplomacyConfig.MAX_PROPOSALS_STORED),
                activeMissions = (listOf(mission) + state.diplomacy.activeMissions).take(DiplomacyConfig.MAX_ACTIVE_MISSIONS),
                events = (listOf(ev) + state.diplomacy.events).take(DiplomacyConfig.MAX_RECENT_EVENTS)
            )
            return state.copy(diplomacy = nextDiplo) to PresidentialDecisionFeedback(
                0L,
                true,
                "${mission.transportMode.labelPt} · ${target.displayName}",
                "${treatyType.labelPt} despachado. 7 dias ida + 7 dias volta (${dueDate.formatPtBr()})."
            )
        }

        /**
         * Player response to an AI counter-proposal (`COUNTER_PROPOSED_TO_PLAYER`).
         * Dispatches the official diplomatic reply by airplane or ship (7d outbound + 7d return).
         */
        fun executeRespondProposal(
            state: GameState,
            playerId: String,
            proposalId: String,
            accept: Boolean,
            document: WorldMapDocument? = null
        ): Pair<GameState, PresidentialDecisionFeedback> {
            val proposal = state.diplomacy.proposals.firstOrNull { it.proposalId == proposalId }
                ?: return state to PresidentialDecisionFeedback(0L, false, "Proposta não encontrada", "Esta proposta não está mais disponível.")
            if (proposal.proposerId != playerId && proposal.targetId != playerId) {
                return state to PresidentialDecisionFeedback(0L, false, "Sem permissão", "Esta proposta não pertence ao seu país.")
            }
            if (proposal.status != ProposalStatus.COUNTER_PROPOSED_TO_PLAYER) {
                return state to PresidentialDecisionFeedback(0L, false, "Proposta encerrada", "Aguardando resposta ou já decidida.")
            }

            val partnerId = if (proposal.proposerId == playerId) proposal.targetId else proposal.proposerId
            val playerCountry = state.countries[playerId]
            val partner = state.countries[partnerId]
            if (playerCountry == null || partner == null) {
                return state to PresidentialDecisionFeedback(0L, false, "País inválido", "Signatário indisponível.")
            }
            checkMissionChannelBlocked(state, playerId, partnerId, partner.displayName)?.let { return state to it }

            val payment = if (accept) proposal.proposedPaymentMillions.coerceAtLeast(0.0) else 0.0
            if (accept && payment > 0.0 && playerCountry.economy.treasury < payment) {
                return state to PresidentialDecisionFeedback(
                    0L,
                    false,
                    "Tesouro insuficiente",
                    "Aceitar a contraproposta requer ${EconomyConfig.formatOrbes(payment)}."
                )
            }

            val nextPlayer = if (accept && payment > 0.0) {
                playerCountry.copy(
                    economy = playerCountry.economy.copy(treasury = max(0.0, playerCountry.economy.treasury - payment))
                )
            } else {
                playerCountry
            }

            val mission = createDiplomaticMission(
                state = state,
                origin = nextPlayer,
                target = partner,
                kind = DiplomaticMissionKind.PROPOSAL_RESPONSE,
                document = document,
                proposalId = proposalId,
                proposalAccepted = accept,
                committedCostMillions = payment
            )

            // Mark proposal as awaiting courier delivery so it cannot be responded to twice
            val updatedProposals = state.diplomacy.proposals.map {
                if (it.proposalId == proposalId) {
                    it.copy(
                        status = ProposalStatus.PENDING_AI_REVIEW,
                        responseDueDate = mission.returnArrivalDate,
                        aiEvaluationSummaryPt = if (accept) {
                            "${mission.transportMode.labelPt} levando assinatura a ${partner.displayName} (7d ida + 7d volta)."
                        } else {
                            "${mission.transportMode.labelPt} levando recusa oficial a ${partner.displayName} (7d ida + 7d volta)."
                        }
                    )
                } else it
            }
            val ev = DiplomaticEventRecord(
                date = state.calendar,
                actorId = playerId,
                targetId = partnerId,
                titlePt = "${mission.transportMode.labelPt}: Resposta enviada",
                detailPt = if (accept) {
                    "Aceite de ${proposal.treatyType.labelPt} enviado a ${partner.displayName} (7d ida + 7d volta)."
                } else {
                    "Recusa da contraproposta enviada a ${partner.displayName} (7d ida + 7d volta)."
                },
                isPositive = accept
            )
            val nextCountries = LinkedHashMap(state.countries).apply { put(nextPlayer.countryId, nextPlayer) }
            val nextState = state.copy(
                countries = nextCountries,
                diplomacy = state.diplomacy.copy(
                    proposals = updatedProposals,
                    activeMissions = (listOf(mission) + state.diplomacy.activeMissions).take(DiplomacyConfig.MAX_ACTIVE_MISSIONS),
                    events = (listOf(ev) + state.diplomacy.events).take(DiplomacyConfig.MAX_RECENT_EVENTS)
                )
            )
            return nextState to PresidentialDecisionFeedback(
                0L,
                true,
                "${mission.transportMode.labelPt} · ${partner.displayName}",
                if (accept) {
                    "Resposta de aceite despachada. Assinatura em 7d e retorno em 14d."
                } else {
                    "Resposta de recusa despachada. Comitiva retorna em 14d."
                }
            )
        }

        /**
         * Cancels an open proposal submitted by the player.
         */
        fun executeCancelProposal(
            state: GameState,
            playerId: String,
            proposalId: String
        ): Pair<GameState, PresidentialDecisionFeedback> {
            val proposal = state.diplomacy.proposals.firstOrNull { it.proposalId == proposalId }
                ?: return state to PresidentialDecisionFeedback(0L, false, "Proposta não encontrada", "Identificador inválido.")
            if (proposal.proposerId != playerId || !proposal.status.isOpen) {
                return state to PresidentialDecisionFeedback(0L, false, "Não cancelável", "Esta proposta não pode ser cancelada.")
            }

            val nextProposals = state.diplomacy.proposals.map {
                if (it.proposalId == proposalId) {
                    it.copy(
                        status = ProposalStatus.CANCELLED,
                        decidedDate = state.calendar,
                        aiEvaluationSummaryPt = "Proposta retirada antes da conclusão."
                    )
                } else it
            }
            return state.copy(diplomacy = state.diplomacy.copy(proposals = nextProposals)) to PresidentialDecisionFeedback(
                0L,
                true,
                "Proposta retirada",
                "${proposal.treatyType.labelPt} cancelado."
            )
        }

        /**
         * Terminates an active bilateral treaty early, applying real diplomatic trust & tension impact.
         */
        fun executeTerminateTreaty(
            state: GameState,
            playerId: String,
            treatyId: String
        ): Pair<GameState, PresidentialDecisionFeedback> {
            val treaty = state.diplomacy.treaties.firstOrNull { it.treatyId == treatyId && it.status == TreatyStatus.ACTIVE }
                ?: return state to PresidentialDecisionFeedback(0L, false, "Tratado não encontrado", "O tratado já expirou ou foi encerrado.")
            if (!treaty.involves(playerId)) {
                return state to PresidentialDecisionFeedback(0L, false, "Sem permissão", "Tratado não pertence ao seu país.")
            }

            val partnerId = treaty.otherCountry(playerId)
            val partnerName = state.countries[partnerId]?.displayName ?: partnerId
            val nextTreaties = state.diplomacy.treaties.map {
                if (it.treatyId == treatyId) {
                    it.copy(
                        status = TreatyStatus.CANCELLED,
                        cancellationReasonPt = "Encerrado unilateralmente em ${state.calendar.formatPtBr()}"
                    )
                } else it
            }

            val curRel = getRelation(state.diplomacy, playerId, partnerId)
            val isAlliance = treaty.type.isAllianceClass
            val nextRel = updateDirectedMetrics(
                rel = curRel,
                actorId = playerId,
                deltaActorToTarget = -6.0,
                deltaTargetToActor = if (isAlliance) -22.0 else -14.0,
                deltaTrust = if (isAlliance) -20.0 else -12.0,
                deltaTension = if (isAlliance) 18.0 else 11.0,
                factorNote = "${state.calendar.formatPtBr()}: Rompimento de ${treaty.type.labelPt}",
                activeTreatiesBetweenOverride = nextTreaties.filter {
                    it.status == TreatyStatus.ACTIVE && it.involvesPair(playerId, partnerId)
                }
            )
            val ev = DiplomaticEventRecord(
                date = state.calendar,
                actorId = playerId,
                targetId = partnerId,
                titlePt = "Tratado encerrado: ${treaty.type.labelPt}",
                detailPt = "Rompimento unilateral com $partnerName reduziu confiança bilateral.",
                isPositive = false
            )

            val updatedState = applyDiplomacyUpdate(
                state = state.copy(diplomacy = state.diplomacy.copy(treaties = nextTreaties)),
                updatedRelation = nextRel,
                newEvent = ev
            )
            return updatedState to PresidentialDecisionFeedback(
                0L,
                true,
                "Tratado encerrado · $partnerName",
                "${treaty.type.labelPt} rescindido. Confiança e relações sofreram desgaste."
            )
        }

        /**
         * Deterministic AI evaluation engine for treaty proposals.
         * Explicitly weights:
         * - National strength comparison (composite power score parity / dominance)
         * - Proposer & target financial solvency (treasury, debt/GDP, financial sweeteners)
         * - Bilateral opinion, trust, and tension
         * - Stage 6 real bilateral trade volume
         * - Already-active treaties between the pair
         */
        fun evaluateProposalByAi(
            state: GameState,
            proposal: DiplomaticProposal
        ): AiProposalEvaluation {
            val proposer = state.countries[proposal.proposerId]
            val target = state.countries[proposal.targetId]
            if (proposer == null || target == null) {
                return AiProposalEvaluation(
                    outcome = ProposalStatus.REJECTED,
                    summaryPt = "Signatário não encontrado.",
                    reasons = listOf("País indisponível no cenário"),
                    adjustedDurationMonths = proposal.durationMonths,
                    counterPaymentMillions = proposal.proposedPaymentMillions
                )
            }

            val rel = getRelation(state.diplomacy, proposer.countryId, target.countryId)
            val type = proposal.treatyType

            if (type.requiresEmbassy && !rel.embassyEstablished) {
                return AiProposalEvaluation(
                    outcome = ProposalStatus.REJECTED,
                    summaryPt = "Recusado: embaixada bilateral necessária.",
                    reasons = listOf("Sem embaixada ativa entre os dois países"),
                    adjustedDurationMonths = proposal.durationMonths,
                    counterPaymentMillions = proposal.proposedPaymentMillions
                )
            }

            val proposerPower = computeNationalPowerAssessment(proposer)
            val targetPower = computeNationalPowerAssessment(target)
            val targetOpinion = rel.opinionFrom(target.countryId)
            val trust = rel.trust
            val tension = rel.tension

            val activePairTreaties = state.diplomacy.activeTreatiesBetween(proposer.countryId, target.countryId)
            val hasTradeOrCoop = activePairTreaties.any {
                it.type == TreatyType.TRADE_AGREEMENT || it.type == TreatyType.ECONOMIC_COOPERATION || it.type == TreatyType.NON_AGGRESSION_PACT
            }

            // 1) Power & military parity evaluation
            val powerRatio = proposerPower.compositePowerScore / max(1.0, targetPower.compositePowerScore)
            val powerScoreTerm = when {
                type.isAllianceClass -> when {
                    powerRatio >= 1.15 -> 16.0
                    powerRatio >= 0.85 -> 10.0
                    powerRatio >= 0.60 -> 2.0
                    else -> -18.0
                }
                else -> when {
                    powerRatio >= 0.90 -> 8.0
                    powerRatio >= 0.55 -> 3.0
                    else -> -5.0
                }
            }

            // 2) Financial health evaluation (treasury, debt, and optional financial sweetener)
            val debtPenalty = max(0.0, proposerPower.debtToGdpRatio - 0.85) * 18.0
            val proposerWealthTerm = (proposerPower.financialHealthScore - 18.0) * 0.45 - debtPenalty
            val targetNeedForFunds = if (targetPower.debtToGdpRatio > 0.70 || targetPower.treasuryMillions < targetPower.gdpMillions * 0.03) 1.35 else 1.0
            val monthlyTargetGdp = targetPower.gdpMillions / 12.0
            val paymentRatio = (proposal.proposedPaymentMillions / max(12.0, monthlyTargetGdp)).coerceIn(0.0, 2.0)
            val paymentBonus = paymentRatio * 18.0 * targetNeedForFunds

            // 3) Stage 6 real trade volume synergy
            val partnerVol = target.trade.topPartners.firstOrNull { it.partnerId == proposer.countryId }?.totalVolume ?: 0.0
            val tradeSynergy = (ln(1.0 + partnerVol) * 2.6).coerceIn(0.0, 12.0)

            // 4) Relation readiness
            val opinionTerm = (targetOpinion - type.minOpinionRequired) * 0.62
            val trustTerm = (trust - type.minTrustRequired) * 0.75
            val tensionPenalty = max(0.0, tension - type.maxTensionAllowed) * 0.95 + tension * 0.14
            val foundationBonus = if (hasTradeOrCoop) 6.5 else 0.0

            val difficultyBase = when (type) {
                TreatyType.NON_AGGRESSION_PACT -> 5.0
                TreatyType.TRADE_AGREEMENT -> 3.0
                TreatyType.ECONOMIC_COOPERATION -> 0.0
                TreatyType.DEFENSIVE_ALLIANCE -> -10.0
                TreatyType.OFFENSIVE_ALLIANCE -> -15.0
                TreatyType.FULL_ALLIANCE -> -22.0
            }

            val totalScore = difficultyBase +
                powerScoreTerm +
                proposerWealthTerm +
                paymentBonus +
                tradeSynergy +
                opinionTerm +
                trustTerm +
                foundationBonus -
                tensionPenalty

            val reasons = ArrayList<String>(4)
            reasons.add(
                if (powerScoreTerm >= 8.0) "Força nacional do proponente compatível (${formatPowerPair(proposerPower, targetPower)})"
                else if (powerScoreTerm < 0.0) "Desequilíbrio de força e capacidade militar/econômica"
                else "Paridade moderada de força nacional"
            )
            reasons.add(
                if (proposerWealthTerm >= 2.0) "Situação fiscal e tesouro sólidos"
                else if (proposerWealthTerm <= -5.0) "Endividamento ou liquidez fragilizada do proponente"
                else "Finanças equilibradas"
            )
            if (tradeSynergy >= 2.5) {
                reasons.add("Forte intercâmbio comercial bilateral")
            }
            if (tension > type.maxTensionAllowed || targetOpinion < type.minOpinionRequired) {
                reasons.add("Opinião (${DiplomacyConfig.formatOpinion(targetOpinion)}) ou tensão (${DiplomacyConfig.formatIndex(tension)}) abaixo do ideal")
            }

            // Hard rejection thresholds: very hostile/tense or huge deficit
            val hardBlock = rel.status == DiplomaticStatus.HOSTILE ||
                tension > (type.maxTensionAllowed + 18.0) ||
                totalScore < -10.0

            if (hardBlock) {
                return AiProposalEvaluation(
                    outcome = ProposalStatus.REJECTED,
                    summaryPt = "${target.displayName} recusou ${type.labelPt} após avaliar força, finanças e relação.",
                    reasons = reasons,
                    adjustedDurationMonths = proposal.durationMonths,
                    counterPaymentMillions = proposal.proposedPaymentMillions
                )
            }

            if (totalScore >= 9.5) {
                return AiProposalEvaluation(
                    outcome = ProposalStatus.ACCEPTED,
                    summaryPt = "${target.displayName} aceitou os termos de ${type.labelPt}.",
                    reasons = reasons,
                    adjustedDurationMonths = proposal.durationMonths,
                    counterPaymentMillions = proposal.proposedPaymentMillions
                )
            }

            // Negotiable middle band [-8.0, +8.0): produce a concrete, actionable COUNTER-PROPOSAL!
            val requestedFunds = max(
                proposal.proposedPaymentMillions + 8.0,
                (monthlyTargetGdp * 0.045 * targetNeedForFunds).coerceIn(8.0, proposerPower.treasuryMillions * 0.35)
            )
            val canOfferFinancialCounter = proposerPower.treasuryMillions >= requestedFunds && requestedFunds > proposal.proposedPaymentMillions + 2.0
            val shorterDuration = min(proposal.durationMonths, if (type.isAllianceClass) 24 else 12)

            val counterReasons = reasons.toMutableList()
            val counterSummary = if (canOfferFinancialCounter && (proposerWealthTerm >= -3.0 || powerScoreTerm < 6.0)) {
                counterReasons.add("Contraproposta solicita aporte de ${EconomyConfig.formatOrbes(requestedFunds)} e vigência de $shorterDuration meses")
                "${target.displayName} enviou contraproposta: aporte de ${EconomyConfig.formatOrbes(requestedFunds)} e prazo de $shorterDuration meses."
            } else {
                counterReasons.add("Contraproposta reduz prazo experimental para $shorterDuration meses")
                "${target.displayName} aceita assinar por prazo reduzido de $shorterDuration meses."
            }

            return AiProposalEvaluation(
                outcome = ProposalStatus.COUNTER_PROPOSED_TO_PLAYER,
                summaryPt = counterSummary,
                reasons = counterReasons,
                adjustedDurationMonths = shorterDuration,
                counterPaymentMillions = if (canOfferFinancialCounter) requestedFunds else proposal.proposedPaymentMillions
            )
        }

        /**
         * Daily check that inaugurates any embassy whose 30-day (1 month) construction window finished.
         */
        private fun resolveEmbassyConstructionsDaily(
            state: GameState,
            currentDate: SimCalendarDate
        ): GameState {
            var nextRelations: LinkedHashMap<String, BilateralRelation>? = null
            var nextEvents: MutableList<DiplomaticEventRecord>? = null

            for ((key, rel) in state.diplomacy.relations) {
                if (!rel.embassyUnderConstruction) continue
                val due = rel.embassyCompletionDate ?: continue
                if (compareDates(currentDate, due) < 0) continue

                val countryA = state.countries[rel.countryA]
                val countryB = state.countries[rel.countryB]
                val actorId = when {
                    state.playerCountryId == rel.countryA -> rel.countryA
                    state.playerCountryId == rel.countryB -> rel.countryB
                    else -> rel.countryA
                }
                val targetId = rel.otherCountry(actorId)
                val actor = state.countries[actorId]
                val target = state.countries[targetId]
                val faFactor = if (actor != null) {
                    computeActionQuotes(actor, rel, currentDate).foreignAffairsFactor
                } else {
                    1.0
                }
                val activePair = state.diplomacy.activeTreatiesBetween(rel.countryA, rel.countryB)
                val completedRel = updateDirectedMetrics(
                    rel = rel,
                    actorId = actorId,
                    deltaActorToTarget = 7.0 * faFactor,
                    deltaTargetToActor = 8.0 * faFactor,
                    deltaTrust = 6.5 * faFactor,
                    deltaTension = -4.0,
                    factorNote = "${currentDate.formatPtBr()}: Embaixada inaugurada após 1 mês de obras",
                    embassyEstablished = true,
                    embassyBuiltDate = currentDate,
                    lastActionDate = currentDate,
                    activeTreatiesBetweenOverride = activePair
                ).copy(
                    embassyUnderConstruction = false,
                    embassyConstructionStartDate = null,
                    embassyCompletionDate = null
                )
                val relMap = nextRelations ?: LinkedHashMap(state.diplomacy.relations).also { nextRelations = it }
                relMap[key] = completedRel
                val evList = nextEvents ?: state.diplomacy.events.toMutableList().also { nextEvents = it }
                val targetName = target?.displayName ?: countryB?.displayName ?: targetId
                evList.add(
                    0,
                    DiplomaticEventRecord(
                        date = currentDate,
                        actorId = actorId,
                        targetId = targetId,
                        titlePt = "Embaixada inaugurada: $targetName",
                        detailPt = "Construção concluída após 1 mês. Tratados bilaterais desbloqueados.",
                        isPositive = true
                    )
                )
            }

            if (nextRelations == null) return state
            var updatedState = state.copy(
                diplomacy = state.diplomacy.copy(
                    relations = nextRelations!!,
                    events = (nextEvents ?: state.diplomacy.events).take(DiplomacyConfig.MAX_RECENT_EVENTS)
                )
            )
            // Emit unified ActionNotifications for player's completed embassies
            for ((key, rel) in nextRelations!!) {
                if (!rel.embassyEstablished || rel.embassyBuiltDate != currentDate) continue
                val pid = state.playerCountryId ?: continue
                if (rel.countryA != pid && rel.countryB != pid) continue
                val targetId = rel.otherCountry(pid)
                val targetName = updatedState.countries[targetId]?.displayName ?: targetId
                updatedState = ActionNotificationSystem.appendNotification(
                    state = updatedState,
                    id = "ntf_emb_${key}_${currentDate.yearMonthKey}_${currentDate.day}",
                    date = currentDate,
                    category = NotificationCategory.DIPLOMACIA,
                    outcome = NotificationOutcome.CONCLUIDO,
                    titlePt = "Embaixada construída: $targetName",
                    detailPt = "Construção concluída após 1 mês. Tratados e alianças bilaterais desbloqueados.",
                    relatedCountryId = targetId
                )
            }
            return updatedState
        }

        /**
         * Daily advancement of physical diplomatic courier missions (Airplane or Ship):
         * - Day 7 (`outboundArrivalDate`): reaches target nation, executes target-side evaluation/receipt,
         *   and flips mission to [DiplomaticMissionPhase.RETURNING] for the 7-day flight/voyage home.
         * - Day 14 (`returnArrivalDate`): arrives back at origin nation, delivers the official diplomatic
         *   response/treaty/outcome, and removes the mission so a new dispatch can be sent.
         */
        private fun resolveActiveMissionsDaily(
            state: GameState,
            currentDate: SimCalendarDate
        ): GameState {
            if (state.diplomacy.activeMissions.isEmpty()) return state

            var working = state
            val remainingMissions = ArrayList<DiplomaticMissionRecord>(state.diplomacy.activeMissions.size)
            var changed = false

            for (mission in state.diplomacy.activeMissions) {
                if (mission.phase == DiplomaticMissionPhase.OUTBOUND &&
                    compareDates(currentDate, mission.outboundArrivalDate) >= 0
                ) {
                    changed = true
                    val (afterArrive, returningMission) = handleMissionOutboundArrival(working, mission, currentDate)
                    working = afterArrive
                    if (returningMission != null) {
                        if (compareDates(currentDate, returningMission.returnArrivalDate) >= 0) {
                            working = handleMissionReturnArrival(working, returningMission, currentDate)
                        } else {
                            remainingMissions.add(returningMission)
                        }
                    }
                } else if (mission.phase == DiplomaticMissionPhase.RETURNING &&
                    compareDates(currentDate, mission.returnArrivalDate) >= 0
                ) {
                    changed = true
                    working = handleMissionReturnArrival(working, mission, currentDate)
                } else {
                    remainingMissions.add(mission)
                }
            }

            if (!changed) return state
            return working.copy(
                diplomacy = working.diplomacy.copy(
                    activeMissions = remainingMissions.take(DiplomacyConfig.MAX_ACTIVE_MISSIONS)
                )
            )
        }

        private fun handleMissionOutboundArrival(
            state: GameState,
            mission: DiplomaticMissionRecord,
            currentDate: SimCalendarDate
        ): Pair<GameState, DiplomaticMissionRecord?> {
            var working = state
            val targetName = working.countries[mission.targetId]?.displayName ?: mission.targetId
            val originName = working.countries[mission.originId]?.displayName ?: mission.originId
            var summaryNote = "${mission.transportMode.labelPt} retornando de $targetName."

            when (mission.kind) {
                DiplomaticMissionKind.TREATY_PROPOSAL -> {
                    val prop = working.diplomacy.proposals.firstOrNull { it.proposalId == mission.proposalId }
                    if (prop != null && prop.status == ProposalStatus.PENDING_AI_REVIEW) {
                        summaryNote = "Resposta oficial de $targetName a bordo (retorno em 7d)."
                        val updatedProps = working.diplomacy.proposals.map {
                            if (it.proposalId == prop.proposalId) {
                                it.copy(
                                    aiEvaluationSummaryPt = "$targetName analisou a proposta; ${mission.transportMode.labelPt.lowercase()} retornando com a resposta (7 dias)."
                                )
                            } else it
                        }
                        val ev = DiplomaticEventRecord(
                            date = currentDate,
                            actorId = mission.targetId,
                            targetId = mission.originId,
                            titlePt = "Comitiva chegou: $targetName",
                            detailPt = "${mission.transportMode.labelPt} retornando com a resposta oficial (7 dias).",
                            isPositive = true
                        )
                        working = working.copy(
                            diplomacy = working.diplomacy.copy(
                                proposals = updatedProps,
                                events = (listOf(ev) + working.diplomacy.events).take(DiplomacyConfig.MAX_RECENT_EVENTS)
                            )
                        )
                    }
                }

                DiplomaticMissionKind.PROPOSAL_RESPONSE -> {
                    val prop = working.diplomacy.proposals.firstOrNull { it.proposalId == mission.proposalId }
                    if (prop != null) {
                        if (mission.proposalAccepted) {
                            working = finalizeAcceptedTreaty(
                                state = working,
                                proposal = prop.copy(proposedPaymentMillions = mission.committedCostMillions),
                                decisionDate = currentDate,
                                summaryPt = "Contraproposta aceita e assinada em $targetName.",
                                paymentAlreadyDeductedFromProposer = true
                            )
                            summaryNote = "Tratado assinado em $targetName; comitiva em retorno."
                        } else {
                            val updatedProps = working.diplomacy.proposals.map {
                                if (it.proposalId == prop.proposalId) {
                                    it.copy(
                                        status = ProposalStatus.REJECTED,
                                        decidedDate = currentDate,
                                        aiEvaluationSummaryPt = "Contraproposta recusada oficialmente."
                                    )
                                } else it
                            }
                            val curRel = getRelation(working.diplomacy, mission.originId, mission.targetId)
                            val nextRel = updateDirectedMetrics(
                                rel = curRel,
                                actorId = mission.originId,
                                deltaActorToTarget = 0.0,
                                deltaTargetToActor = -1.5,
                                deltaTrust = -1.0,
                                deltaTension = 1.0,
                                factorNote = "${currentDate.formatPtBr()}: Recusa oficial entregue em $targetName"
                            )
                            val ev = DiplomaticEventRecord(
                                date = currentDate,
                                actorId = mission.originId,
                                targetId = mission.targetId,
                                titlePt = "Recusa entregue: $targetName",
                                detailPt = "Negociação de ${prop.treatyType.labelPt} encerrada; comitiva em retorno.",
                                isPositive = false
                            )
                            working = applyDiplomacyUpdate(
                                state = working.copy(diplomacy = working.diplomacy.copy(proposals = updatedProps)),
                                updatedRelation = nextRel,
                                newEvent = ev
                            )
                            summaryNote = "Recusa entregue; comitiva retornando a $originName."
                        }
                    }
                }

                DiplomaticMissionKind.SEND_SUPPORT -> {
                    val target = working.countries[mission.targetId]
                    if (target != null && mission.committedCostMillions > 0.0) {
                        val nextTarget = target.copy(
                            economy = target.economy.copy(
                                treasury = (target.economy.treasury + mission.committedCostMillions)
                                    .coerceAtMost(EconomyConfig.MAX_GDP_MILLIONS)
                            )
                        )
                        val nextCountries = LinkedHashMap(working.countries).apply { put(nextTarget.countryId, nextTarget) }
                        working = working.copy(countries = nextCountries)
                        summaryNote = "Apoio entregue em $targetName; comitiva retornando."
                    }
                }

                else -> {
                    summaryNote = "$targetName recebeu a comitiva; retorno em 7 dias."
                }
            }

            val returning = mission.copy(
                phase = DiplomaticMissionPhase.RETURNING,
                pendingSummaryPt = summaryNote
            )
            val pid = working.playerCountryId
            if (pid != null && (mission.originId == pid || mission.targetId == pid)) {
                val otherId = if (mission.originId == pid) mission.targetId else mission.originId
                working = ActionNotificationSystem.appendNotification(
                    state = working,
                    id = "ntf_mis_out_${mission.missionId}",
                    date = currentDate,
                    category = NotificationCategory.DIPLOMACIA,
                    outcome = NotificationOutcome.INFO,
                    titlePt = "Comitiva chegou em $targetName",
                    detailPt = summaryNote,
                    relatedCountryId = otherId
                )
            }
            return working to returning
        }

        private fun handleMissionReturnArrival(
            state: GameState,
            mission: DiplomaticMissionRecord,
            currentDate: SimCalendarDate
        ): GameState {
            var working = state
            val origin = working.countries[mission.originId] ?: return working
            val target = working.countries[mission.targetId] ?: return working
            val curRel = getRelation(working.diplomacy, mission.originId, mission.targetId)
            val quotes = computeActionQuotes(origin, curRel, currentDate)
            val activePair = working.diplomacy.activeTreatiesBetween(mission.originId, mission.targetId)

            when (mission.kind) {
                DiplomaticMissionKind.TREATY_PROPOSAL -> {
                    val idx = working.diplomacy.proposals.indexOfFirst { it.proposalId == mission.proposalId }
                    if (idx >= 0) {
                        val p = working.diplomacy.proposals[idx]
                        if (p.status == ProposalStatus.PENDING_AI_REVIEW) {
                            working = resolveSinglePendingProposal(working, idx, p, currentDate)
                        }
                    }
                }

                DiplomaticMissionKind.PROPOSAL_RESPONSE -> {
                    val ev = DiplomaticEventRecord(
                        date = currentDate,
                        actorId = mission.originId,
                        targetId = mission.targetId,
                        titlePt = "Comitiva retornou: ${target.displayName}",
                        detailPt = "${mission.transportMode.labelPt} retornou à base. Canal diplomático liberado para novo envio.",
                        isPositive = true
                    )
                    working = working.copy(
                        diplomacy = working.diplomacy.copy(
                            events = (listOf(ev) + working.diplomacy.events).take(DiplomacyConfig.MAX_RECENT_EVENTS)
                        )
                    )
                }

                DiplomaticMissionKind.IMPROVE_RELATIONS -> {
                    val targetGain = 7.5 * quotes.foreignAffairsFactor
                    val selfGain = 4.5 * quotes.foreignAffairsFactor
                    val updatedRel = updateDirectedMetrics(
                        rel = curRel,
                        actorId = mission.originId,
                        deltaActorToTarget = selfGain,
                        deltaTargetToActor = targetGain,
                        deltaTrust = 3.0 * quotes.foreignAffairsFactor,
                        deltaTension = -2.0,
                        factorNote = "${currentDate.formatPtBr()}: Missão de aproximação concluída",
                        lastActionDate = mission.departedDate,
                        activeTreatiesBetweenOverride = activePair
                    )
                    val ev = DiplomaticEventRecord(
                        date = currentDate,
                        actorId = mission.originId,
                        targetId = mission.targetId,
                        titlePt = "Relações fortalecidas: ${target.displayName}",
                        detailPt = "${mission.transportMode.labelPt} retornou com resposta positiva. Confiança e opinião subiram.",
                        isPositive = true
                    )
                    working = applyDiplomacyUpdate(working, updatedRelation = updatedRel, newEvent = ev)
                    if (working.playerCountryId == mission.originId) {
                        working = ActionNotificationSystem.appendNotification(
                            state = working,
                            id = "ntf_mis_ret_${mission.missionId}",
                            date = currentDate,
                            category = NotificationCategory.DIPLOMACIA,
                            outcome = NotificationOutcome.CONCLUIDO,
                            titlePt = ev.titlePt,
                            detailPt = ev.detailPt,
                            relatedCountryId = mission.targetId
                        )
                    }
                }

                DiplomaticMissionKind.REDUCE_TENSION -> {
                    val tensionDrop = 10.5 * quotes.foreignAffairsFactor
                    val updatedRel = updateDirectedMetrics(
                        rel = curRel,
                        actorId = mission.originId,
                        deltaActorToTarget = 2.5 * quotes.foreignAffairsFactor,
                        deltaTargetToActor = 3.5 * quotes.foreignAffairsFactor,
                        deltaTrust = 2.2 * quotes.foreignAffairsFactor,
                        deltaTension = -tensionDrop,
                        factorNote = "${currentDate.formatPtBr()}: Distensão diplomática concluída",
                        lastActionDate = mission.departedDate,
                        activeTreatiesBetweenOverride = activePair
                    )
                    val ev = DiplomaticEventRecord(
                        date = currentDate,
                        actorId = mission.originId,
                        targetId = mission.targetId,
                        titlePt = "Tensão reduzida: ${target.displayName}",
                        detailPt = "Comitiva retornou com acordo de desescalada (-${min(curRel.tension, tensionDrop).toInt()} pts).",
                        isPositive = true
                    )
                    working = applyDiplomacyUpdate(working, updatedRelation = updatedRel, newEvent = ev)
                    if (working.playerCountryId == mission.originId) {
                        working = ActionNotificationSystem.appendNotification(
                            state = working,
                            id = "ntf_mis_ret_${mission.missionId}",
                            date = currentDate,
                            category = NotificationCategory.DIPLOMACIA,
                            outcome = NotificationOutcome.CONCLUIDO,
                            titlePt = ev.titlePt,
                            detailPt = ev.detailPt,
                            relatedCountryId = mission.targetId
                        )
                    }
                }

                DiplomaticMissionKind.SEND_SUPPORT -> {
                    val updatedRel = updateDirectedMetrics(
                        rel = curRel,
                        actorId = mission.originId,
                        deltaActorToTarget = 6.0 * quotes.foreignAffairsFactor,
                        deltaTargetToActor = 14.0 * quotes.foreignAffairsFactor,
                        deltaTrust = 8.5 * quotes.foreignAffairsFactor,
                        deltaTension = -10.0,
                        factorNote = "${currentDate.formatPtBr()}: Agradecimento de suporte financeiro",
                        lastActionDate = mission.departedDate,
                        activeTreatiesBetweenOverride = activePair
                    ).copy(sanctionsActive = false)
                    val ev = DiplomaticEventRecord(
                        date = currentDate,
                        actorId = mission.originId,
                        targetId = mission.targetId,
                        titlePt = "Suporte confirmado: ${target.displayName}",
                        detailPt = "Pacote de ${EconomyConfig.formatOrbes(mission.committedCostMillions)} fortaleceu confiança e opinião.",
                        isPositive = true
                    )
                    working = applyDiplomacyUpdate(working, updatedRelation = updatedRel, newEvent = ev)
                }

                DiplomaticMissionKind.REQUEST_AID -> {
                    val targetOpinion = curRel.opinionToward(mission.originId)
                    val hasAlliance = activePair.any { it.type.isAllianceClass }
                    val minOpinion = if (hasAlliance) 5.0 else 18.0
                    val minTrust = if (hasAlliance) 40.0 else 48.0
                    val targetMonthlyGdp = max(target.economy.gdp, EconomyConfig.MIN_GDP_MILLIONS) / 12.0
                    val aidGrant = min(
                        max(DiplomacyConfig.SUPPORT_AID_FLOOR_MILLIONS, targetMonthlyGdp * 0.05),
                        target.economy.treasury * 0.20
                    )
                    val approved = !curRel.atWar &&
                        !curRel.sanctionsActive &&
                        targetOpinion >= minOpinion &&
                        curRel.trust >= minTrust &&
                        curRel.tension <= 45.0 &&
                        aidGrant >= 4.0 &&
                        target.economy.treasury >= aidGrant * 1.4

                    if (approved) {
                        val nextOrigin = origin.copy(
                            economy = origin.economy.copy(
                                treasury = (origin.economy.treasury + aidGrant).coerceAtMost(EconomyConfig.MAX_GDP_MILLIONS)
                            )
                        )
                        val nextTarget = target.copy(
                            economy = target.economy.copy(treasury = max(0.0, target.economy.treasury - aidGrant))
                        )
                        val updatedRel = updateDirectedMetrics(
                            rel = curRel,
                            actorId = mission.originId,
                            deltaActorToTarget = 4.0,
                            deltaTargetToActor = -4.5,
                            deltaTrust = -2.0,
                            deltaTension = 1.5,
                            factorNote = "${currentDate.formatPtBr()}: Assistência financeira entregue",
                            lastActionDate = mission.departedDate,
                            activeTreatiesBetweenOverride = activePair
                        )
                        val ev = DiplomaticEventRecord(
                            date = currentDate,
                            actorId = mission.targetId,
                            targetId = mission.originId,
                            titlePt = "Ajuda recebida: ${target.displayName}",
                            detailPt = "${mission.transportMode.labelPt} retornou com ${EconomyConfig.formatOrbes(aidGrant)} creditados ao tesouro.",
                            isPositive = true
                        )
                        working = applyPairDiplomacyUpdate(working, nextOrigin, nextTarget, updatedRel, ev)
                    } else {
                        val ev = DiplomaticEventRecord(
                            date = currentDate,
                            actorId = mission.targetId,
                            targetId = mission.originId,
                            titlePt = "Ajuda recusada: ${target.displayName}",
                            detailPt = "${target.displayName} não aprovou assistência financeira neste momento.",
                            isPositive = false
                        )
                        working = working.copy(
                            diplomacy = working.diplomacy.copy(
                                events = (listOf(ev) + working.diplomacy.events).take(DiplomacyConfig.MAX_RECENT_EVENTS)
                            )
                        )
                    }
                }

                DiplomaticMissionKind.FISCAL_ADJUSTMENT -> {
                    val cost = mission.committedCostMillions.coerceAtLeast(DiplomacyConfig.FISCAL_ADJUSTMENT_FLOOR_MILLIONS)
                    val dividend = cost * 1.35
                    val nextOrigin = origin.copy(
                        economy = origin.economy.copy(
                            treasury = (origin.economy.treasury + dividend).coerceAtMost(EconomyConfig.MAX_GDP_MILLIONS),
                            economicGrowthRate = (origin.economy.economicGrowthRate + 0.0012).coerceIn(-0.08, 0.10)
                        )
                    )
                    val nextTarget = target.copy(
                        economy = target.economy.copy(
                            economicGrowthRate = (target.economy.economicGrowthRate + 0.0008).coerceIn(-0.08, 0.10)
                        )
                    )
                    val updatedRel = updateDirectedMetrics(
                        rel = curRel,
                        actorId = mission.originId,
                        deltaActorToTarget = 5.0 * quotes.foreignAffairsFactor,
                        deltaTargetToActor = 6.0 * quotes.foreignAffairsFactor,
                        deltaTrust = 5.0 * quotes.foreignAffairsFactor,
                        deltaTension = -4.0,
                        factorNote = "${currentDate.formatPtBr()}: Ajuste fiscal bilateral firmado",
                        lastActionDate = mission.departedDate,
                        activeTreatiesBetweenOverride = activePair
                    ).copy(fiscalAccordActive = true)
                    val ev = DiplomaticEventRecord(
                        date = currentDate,
                        actorId = mission.originId,
                        targetId = mission.targetId,
                        titlePt = "Ajuste fiscal concluído: ${target.displayName}",
                        detailPt = "Comitiva retornou com acordo assinado; ganho líquido de ${EconomyConfig.formatOrbes(dividend - cost)}.",
                        isPositive = true
                    )
                    working = applyPairDiplomacyUpdate(working, nextOrigin, nextTarget, updatedRel, ev)
                }
            }
            return working
        }

        private fun resolveSinglePendingProposal(
            state: GameState,
            idx: Int,
            p: DiplomaticProposal,
            currentDate: SimCalendarDate
        ): GameState {
            var working = state
            val updatedProposals = working.diplomacy.proposals.toMutableList()
            val eval = evaluateProposalByAi(working, p)
            when (eval.outcome) {
                ProposalStatus.ACCEPTED -> {
                    val acceptedProp = p.copy(
                        status = ProposalStatus.ACCEPTED,
                        decidedDate = currentDate,
                        aiEvaluationSummaryPt = eval.summaryPt,
                        aiFactorReasons = eval.reasons
                    )
                    updatedProposals[idx] = acceptedProp
                    working = working.copy(diplomacy = working.diplomacy.copy(proposals = updatedProposals.toList()))
                    working = finalizeAcceptedTreaty(working, acceptedProp, currentDate, eval.summaryPt)
                }

                ProposalStatus.COUNTER_PROPOSED_TO_PLAYER -> {
                    val counterDue = addDays(currentDate, DiplomacyConfig.PLAYER_COUNTER_EXPIRY_DAYS)
                    val counterProp = p.copy(
                        status = ProposalStatus.COUNTER_PROPOSED_TO_PLAYER,
                        durationMonths = eval.adjustedDurationMonths,
                        proposedPaymentMillions = eval.counterPaymentMillions,
                        responseDueDate = counterDue,
                        aiEvaluationSummaryPt = eval.summaryPt,
                        aiFactorReasons = eval.reasons
                    )
                    updatedProposals[idx] = counterProp
                    val targetName = working.countries[p.targetId]?.displayName ?: p.targetId
                    val ev = DiplomaticEventRecord(
                        date = currentDate,
                        actorId = p.targetId,
                        targetId = p.proposerId,
                        titlePt = "Contraproposta recebida: $targetName",
                        detailPt = eval.summaryPt,
                        isPositive = true
                    )
                    working = working.copy(
                        diplomacy = working.diplomacy.copy(
                            proposals = updatedProposals.toList(),
                            events = (listOf(ev) + working.diplomacy.events).take(DiplomacyConfig.MAX_RECENT_EVENTS)
                        )
                    )
                    if (working.playerCountryId == p.proposerId || working.playerCountryId == p.targetId) {
                        working = ActionNotificationSystem.appendNotification(
                            state = working,
                            id = "ntf_prop_cnt_${p.proposalId}",
                            date = currentDate,
                            category = NotificationCategory.ACORDO,
                            outcome = NotificationOutcome.ALERTA,
                            titlePt = "Contraproposta recebida: $targetName",
                            detailPt = "${p.treatyType.labelPt} — ${eval.summaryPt}",
                            relatedCountryId = p.targetId
                        )
                    }
                }

                else -> {
                    updatedProposals[idx] = p.copy(
                        status = ProposalStatus.REJECTED,
                        decidedDate = currentDate,
                        aiEvaluationSummaryPt = eval.summaryPt,
                        aiFactorReasons = eval.reasons
                    )
                    val curRel = getRelation(working.diplomacy, p.proposerId, p.targetId)
                    val nextRel = updateDirectedMetrics(
                        rel = curRel,
                        actorId = p.proposerId,
                        deltaActorToTarget = 0.0,
                        deltaTargetToActor = -1.5,
                        deltaTrust = -1.0,
                        deltaTension = 1.5,
                        factorNote = "${currentDate.formatPtBr()}: Proposta de ${p.treatyType.shortLabelPt} recusada"
                    )
                    val targetName = working.countries[p.targetId]?.displayName ?: p.targetId
                    val ev = DiplomaticEventRecord(
                        date = currentDate,
                        actorId = p.targetId,
                        targetId = p.proposerId,
                        titlePt = "Proposta recusada: $targetName",
                        detailPt = eval.reasons.firstOrNull() ?: eval.summaryPt,
                        isPositive = false
                    )
                    working = applyDiplomacyUpdate(
                        state = working.copy(diplomacy = working.diplomacy.copy(proposals = updatedProposals.toList())),
                        updatedRelation = nextRel,
                        newEvent = ev
                    )
                    if (working.playerCountryId == p.proposerId || working.playerCountryId == p.targetId) {
                        working = ActionNotificationSystem.appendNotification(
                            state = working,
                            id = "ntf_prop_rej_${p.proposalId}",
                            date = currentDate,
                            category = NotificationCategory.ACORDO,
                            outcome = NotificationOutcome.RECUSADO,
                            titlePt = "Acordo recusado: $targetName",
                            detailPt = "${p.treatyType.labelPt} recusado — ${eval.reasons.firstOrNull() ?: eval.summaryPt}",
                            relatedCountryId = p.targetId
                        )
                    }
                }
            }
            return working
        }

        private fun resolveDueProposalsDaily(state: GameState, currentDate: SimCalendarDate): GameState {
            val openProposals = state.diplomacy.proposals.filter { it.status.isOpen }
            if (openProposals.isEmpty()) return state

            var working = state
            val activeMissionProposalIds = working.diplomacy.activeMissions.mapNotNull { it.proposalId }.toSet()
            var changed = false

            for (idx in working.diplomacy.proposals.indices) {
                val p = working.diplomacy.proposals[idx]
                // Skip proposals currently carried by an active diplomatic aircraft/ship
                if (p.proposalId in activeMissionProposalIds) continue
                if (p.status == ProposalStatus.PENDING_AI_REVIEW && compareDates(currentDate, p.responseDueDate) >= 0) {
                    changed = true
                    working = resolveSinglePendingProposal(working, idx, p, currentDate)
                } else if (p.status == ProposalStatus.COUNTER_PROPOSED_TO_PLAYER && compareDates(currentDate, p.responseDueDate) > 0) {
                    changed = true
                    val updatedList = working.diplomacy.proposals.toMutableList()
                    updatedList[idx] = p.copy(
                        status = ProposalStatus.EXPIRED,
                        decidedDate = currentDate,
                        aiEvaluationSummaryPt = "Prazo da contraproposta expirou sem resposta."
                    )
                    val targetName = working.countries[p.targetId]?.displayName ?: p.targetId
                    val ev = DiplomaticEventRecord(
                        date = currentDate,
                        actorId = p.proposerId,
                        targetId = p.targetId,
                        titlePt = "Contraproposta expirada ($targetName)",
                        detailPt = "O prazo de negociação de ${p.treatyType.labelPt} encerrou.",
                        isPositive = false
                    )
                    working = working.copy(
                        diplomacy = working.diplomacy.copy(
                            proposals = updatedList.toList(),
                            events = (listOf(ev) + working.diplomacy.events).take(DiplomacyConfig.MAX_RECENT_EVENTS)
                        )
                    )
                }
            }

            return if (changed) working else state
        }

        private fun finalizeAcceptedTreaty(
            state: GameState,
            proposal: DiplomaticProposal,
            decisionDate: SimCalendarDate,
            summaryPt: String,
            paymentAlreadyDeductedFromProposer: Boolean = false
        ): GameState {
            val proposer = state.countries[proposal.proposerId] ?: return state
            val target = state.countries[proposal.targetId] ?: return state

            // Atomic payment settlement (supports pre-committed payment carried by courier)
            val payment = if (paymentAlreadyDeductedFromProposer) {
                proposal.proposedPaymentMillions.coerceAtLeast(0.0)
            } else {
                min(proposal.proposedPaymentMillions, proposer.economy.treasury).coerceAtLeast(0.0)
            }
            val updatedCountries = LinkedHashMap(state.countries)
            if (payment > 0.0) {
                if (!paymentAlreadyDeductedFromProposer) {
                    updatedCountries[proposer.countryId] = proposer.copy(
                        economy = proposer.economy.copy(treasury = max(0.0, proposer.economy.treasury - payment))
                    )
                }
                updatedCountries[target.countryId] = target.copy(
                    economy = target.economy.copy(treasury = (target.economy.treasury + payment).coerceAtMost(EconomyConfig.MAX_GDP_MILLIONS))
                )
            }

            val (a, b) = DiplomacyConfig.canonicalPair(proposal.proposerId, proposal.targetId)
            val treatyId = "tr_${decisionDate.yearMonthKey}_${state.tickCount}_${a}_${b}_${proposal.treatyType.name}"
            val newTreaty = TreatyRecord(
                treatyId = treatyId,
                countryA = a,
                countryB = b,
                type = proposal.treatyType,
                signedDate = decisionDate,
                durationMonths = proposal.durationMonths,
                remainingMonths = proposal.durationMonths,
                status = TreatyStatus.ACTIVE
            )

            val updatedProposals = state.diplomacy.proposals.map {
                if (it.proposalId == proposal.proposalId) {
                    it.copy(
                        status = ProposalStatus.ACCEPTED,
                        decidedDate = decisionDate,
                        proposedPaymentMillions = payment,
                        aiEvaluationSummaryPt = summaryPt
                    )
                } else it
            }

            val nextTreaties = listOf(newTreaty) + state.diplomacy.treaties
            val pairActive = nextTreaties.filter { it.status == TreatyStatus.ACTIVE && it.involvesPair(a, b) }
            val curRel = getRelation(state.diplomacy, a, b)
            val trustBoost = if (proposal.treatyType.isAllianceClass) 10.0 else 7.0
            val tensionDrop = if (proposal.treatyType == TreatyType.NON_AGGRESSION_PACT || proposal.treatyType.isAllianceClass) 10.0 else 5.0
            val nextRel = updateDirectedMetrics(
                rel = curRel,
                actorId = proposal.proposerId,
                deltaActorToTarget = 8.0,
                deltaTargetToActor = 9.0,
                deltaTrust = trustBoost,
                deltaTension = -tensionDrop,
                factorNote = "${decisionDate.formatPtBr()}: Assinatura de ${proposal.treatyType.labelPt}",
                activeTreatiesBetweenOverride = pairActive
            )

            val ev = DiplomaticEventRecord(
                date = decisionDate,
                actorId = proposal.proposerId,
                targetId = proposal.targetId,
                titlePt = "Tratado assinado: ${proposal.treatyType.labelPt}",
                detailPt = "${proposer.displayName} e ${target.displayName} firmaram acordo por ${proposal.durationMonths} meses.",
                isPositive = true
            )

            val nextRelations = LinkedHashMap(state.diplomacy.relations)
            nextRelations[nextRel.pairKey] = nextRel

            var nextState = state.copy(
                countries = updatedCountries,
                diplomacy = state.diplomacy.copy(
                    relations = nextRelations,
                    proposals = updatedProposals.take(DiplomacyConfig.MAX_PROPOSALS_STORED),
                    treaties = pruneTreaties(nextTreaties),
                    events = (listOf(ev) + state.diplomacy.events).take(DiplomacyConfig.MAX_RECENT_EVENTS)
                )
            )
            val pid = state.playerCountryId
            if (pid != null && (proposal.proposerId == pid || proposal.targetId == pid)) {
                val otherId = if (proposal.proposerId == pid) proposal.targetId else proposal.proposerId
                val otherName = state.countries[otherId]?.displayName ?: otherId
                nextState = ActionNotificationSystem.appendNotification(
                    state = nextState,
                    id = "ntf_tr_$treatyId",
                    date = decisionDate,
                    category = NotificationCategory.ACORDO,
                    outcome = NotificationOutcome.CONCLUIDO,
                    titlePt = "Acordo concluído: $otherName",
                    detailPt = "${proposal.treatyType.labelPt} assinado por ${proposal.durationMonths} meses.",
                    relatedCountryId = otherId
                )
            }
            return nextState
        }

        /**
         * Monthly diplomacy pass executed strictly ONCE per month:
         * - Advances treaty durations & expires completed treaties.
         * - Updates relation drift from Stage 6 trade flows and active treaties.
         * - Recalculates bilateral status cleanly.
         */
        fun stepMonthlyDiplomacy(state: GameState, currentDate: SimCalendarDate): GameState {
            val currentYm = currentDate.yearMonthKey
            val prevEvents = state.diplomacy.events.toMutableList()

            // 1) Advance & expire treaties
            val updatedTreaties = ArrayList<TreatyRecord>(state.diplomacy.treaties.size)
            val pairExpired = HashSet<String>()
            for (tr in state.diplomacy.treaties) {
                if (tr.status == TreatyStatus.ACTIVE) {
                    val rem = tr.remainingMonths - 1
                    if (rem <= 0) {
                        updatedTreaties.add(tr.copy(remainingMonths = 0, status = TreatyStatus.EXPIRED))
                        pairExpired.add(DiplomacyConfig.canonicalKey(tr.countryA, tr.countryB))
                        val nameA = state.countries[tr.countryA]?.displayName ?: tr.countryA
                        val nameB = state.countries[tr.countryB]?.displayName ?: tr.countryB
                        prevEvents.add(
                            0,
                            DiplomaticEventRecord(
                                date = currentDate,
                                actorId = tr.countryA,
                                targetId = tr.countryB,
                                titlePt = "Tratado expirado: ${tr.type.shortLabelPt}",
                                detailPt = "Vigência concluída entre $nameA e $nameB.",
                                isPositive = true
                            )
                        )
                    } else {
                        updatedTreaties.add(tr.copy(remainingMonths = rem))
                    }
                } else {
                    updatedTreaties.add(tr)
                }
            }

            // 2) Active treaties indexed by pair
            val activeByPair = HashMap<String, MutableList<TreatyRecord>>()
            for (tr in updatedTreaties) {
                if (tr.status == TreatyStatus.ACTIVE) {
                    val key = DiplomacyConfig.canonicalKey(tr.countryA, tr.countryB)
                    activeByPair.getOrPut(key) { ArrayList(2) }.add(tr)
                }
            }

            // 3) Incorporate real Stage 6 trade partner goodwill (only for existing relations OR player's top partners)
            val nextRelations = LinkedHashMap(state.diplomacy.relations)
            val playerId = state.playerCountryId
            if (playerId != null) {
                val pCountry = state.countries[playerId]
                if (pCountry != null) {
                    for (partner in pCountry.trade.topPartners.take(5)) {
                        if (partner.totalVolume > 1.0 && state.countries.containsKey(partner.partnerId)) {
                            val key = DiplomacyConfig.canonicalKey(playerId, partner.partnerId)
                            if (!nextRelations.containsKey(key)) {
                                nextRelations[key] = getRelation(state.diplomacy, playerId, partner.partnerId)
                            }
                        }
                    }
                }
            }

            for ((key, rel) in nextRelations.entries.toList()) {
                val activeList = activeByPair[key].orEmpty()
                val cA = state.countries[rel.countryA]
                val cB = state.countries[rel.countryB]
                val tradePairVol = (cA?.trade?.topPartners?.firstOrNull { it.partnerId == rel.countryB }?.totalVolume ?: 0.0) +
                    (cB?.trade?.topPartners?.firstOrNull { it.partnerId == rel.countryA }?.totalVolume ?: 0.0)

                var dOp = 0.0
                var dTrust = 0.0
                var dTension = 0.0
                var note: String? = null

                if (tradePairVol > 2.0) {
                    val tradeBoost = (ln(1.0 + tradePairVol) * 0.25).coerceAtMost(0.9)
                    dOp += tradeBoost
                    dTrust += tradeBoost * 0.6
                }
                if (activeList.any { it.type == TreatyType.NON_AGGRESSION_PACT || it.type.isAllianceClass }) {
                    dTension -= 1.2
                    dTrust += 0.45
                }
                if (activeList.any { it.type == TreatyType.TRADE_AGREEMENT || it.type == TreatyType.ECONOMIC_COOPERATION }) {
                    dOp += 0.5
                    dTrust += 0.35
                }
                if (activeList.isEmpty()) {
                    // Natural gentle drift back toward neutral baseline when no active treaty binds the pair
                    dOp += (DiplomacyConfig.DEFAULT_NEUTRAL_OPINION - rel.mutualOpinionAverage()) * 0.025
                    dTension += (DiplomacyConfig.DEFAULT_NEUTRAL_TENSION - rel.tension) * 0.04
                }
                if (pairExpired.contains(key)) {
                    note = "${currentDate.formatPtBr()}: Vigência de tratado concluída"
                }

                val nextAtoB = (rel.opinionAtoB + dOp).coerceIn(DiplomacyConfig.OPINION_MIN, DiplomacyConfig.OPINION_MAX)
                val nextBtoA = (rel.opinionBtoA + dOp).coerceIn(DiplomacyConfig.OPINION_MIN, DiplomacyConfig.OPINION_MAX)
                val nextTrust = (rel.trust + dTrust).coerceIn(DiplomacyConfig.TRUST_MIN, DiplomacyConfig.TRUST_MAX)
                val nextTension = (rel.tension + dTension).coerceIn(DiplomacyConfig.TENSION_MIN, DiplomacyConfig.TENSION_MAX)
                val nextStatus = if (rel.atWar) {
                    DiplomaticStatus.HOSTILE
                } else {
                    classifyStatus(nextAtoB, nextBtoA, nextTrust, nextTension, activeList)
                }
                val nextFactors = if (note != null) (listOf(note) + rel.recentFactors).take(DiplomacyConfig.MAX_FACTORS_PER_PAIR) else rel.recentFactors

                nextRelations[key] = rel.copy(
                    opinionAtoB = nextAtoB,
                    opinionBtoA = nextBtoA,
                    trust = nextTrust,
                    tension = nextTension,
                    status = nextStatus,
                    recentFactors = nextFactors
                )
            }

            return state.copy(
                diplomacy = state.diplomacy.copy(
                    relations = nextRelations,
                    proposals = pruneProposals(state.diplomacy.proposals),
                    treaties = pruneTreaties(updatedTreaties),
                    events = prevEvents.take(DiplomacyConfig.MAX_RECENT_EVENTS),
                    lastDiplomacyProcessedYearMonth = currentYm
                )
            )
        }

        /**
         * Bounded real-growth modifier fed into Stage 2 EconomySystem for countries with active
         * Economic Cooperation or Full Alliance treaties (zero money duplication).
         */
        fun computeEconomicModifiers(diplomacy: DiplomacyWorldState, countryId: String): DiplomacyEconomicModifiers {
            var count = 0
            for (tr in diplomacy.treaties) {
                if (tr.status == TreatyStatus.ACTIVE && tr.involves(countryId) && tr.type.grantsEconomicCooperation) {
                    count++
                }
            }
            if (count == 0) return DiplomacyEconomicModifiers()
            val bonus = (count * 0.0018).coerceIn(0.0, DiplomacyConfig.MAX_DIPLO_GROWTH_BONUS)
            return DiplomacyEconomicModifiers(
                annualRealGrowthDelta = bonus,
                activeEconomicTreatyCount = count
            )
        }

        /**
         * Bounded non-duplicative political signal fed into Stage 5 PoliticalSystem.
         */
        fun computePoliticalModifiers(diplomacy: DiplomacyWorldState, countryId: String): DiplomacyPoliticalModifiers {
            var allianceCount = 0
            var activeTreatyCount = 0
            for (tr in diplomacy.treaties) {
                if (tr.status == TreatyStatus.ACTIVE && tr.involves(countryId)) {
                    activeTreatyCount++
                    if (tr.type.isAllianceClass) allianceCount++
                }
            }

            var hostilePairs = 0
            for (rel in diplomacy.relations.values) {
                if (rel.involves(countryId) && rel.status == DiplomaticStatus.HOSTILE) {
                    hostilePairs++
                }
            }

            val approvalDelta = (activeTreatyCount * 0.14 - hostilePairs * 0.24)
                .coerceIn(-DiplomacyConfig.MAX_DIPLO_APPROVAL_DELTA, DiplomacyConfig.MAX_DIPLO_APPROVAL_DELTA)
            val stabilityDelta = (allianceCount * 0.16 - hostilePairs * 0.28)
                .coerceIn(-DiplomacyConfig.MAX_DIPLO_STABILITY_DELTA, DiplomacyConfig.MAX_DIPLO_STABILITY_DELTA)

            val label = when {
                hostilePairs > 0 -> "Tensão diplomática externa"
                allianceCount > 0 -> "Alianças diplomáticas ativas"
                activeTreatyCount > 0 -> "Acordos internacionais ativos"
                else -> null
            }
            return DiplomacyPoliticalModifiers(
                approvalDelta = approvalDelta,
                stabilityDelta = stabilityDelta,
                factorLabelPt = label,
                factorImpact = approvalDelta
            )
        }

        /**
         * Defensive sanitizer used when restoring or migrating saves.
         */
        fun sanitizeDiplomacyState(
            raw: DiplomacyWorldState,
            validCountryIds: Set<String>,
            fallbackYearMonth: Int
        ): DiplomacyWorldState {
            val cleanTreaties = raw.treaties
                .filter { it.countryA.isNotBlank() && it.countryB.isNotBlank() && it.countryA != it.countryB }
                .filter { validCountryIds.isEmpty() || (validCountryIds.contains(it.countryA) && validCountryIds.contains(it.countryB)) }
                .map { tr ->
                    val (a, b) = DiplomacyConfig.canonicalPair(tr.countryA, tr.countryB)
                    tr.copy(
                        countryA = a,
                        countryB = b,
                        durationMonths = tr.durationMonths.coerceIn(1, 120),
                        remainingMonths = tr.remainingMonths.coerceIn(0, 120)
                    )
                }

            val activeByPair = cleanTreaties
                .filter { it.status == TreatyStatus.ACTIVE }
                .groupBy { DiplomacyConfig.canonicalKey(it.countryA, it.countryB) }

            val cleanRelations = LinkedHashMap<String, BilateralRelation>(raw.relations.size)
            for ((_, rel) in raw.relations) {
                if (rel.countryA.isBlank() || rel.countryB.isBlank() || rel.countryA == rel.countryB) continue
                if (validCountryIds.isNotEmpty() && (!validCountryIds.contains(rel.countryA) || !validCountryIds.contains(rel.countryB))) continue
                val (a, b) = DiplomacyConfig.canonicalPair(rel.countryA, rel.countryB)
                val swapped = a != rel.countryA
                val rawAtoB = if (swapped) rel.opinionBtoA else rel.opinionAtoB
                val rawBtoA = if (swapped) rel.opinionAtoB else rel.opinionBtoA
                val safeAtoB = finiteCoerce(rawAtoB, DiplomacyConfig.DEFAULT_NEUTRAL_OPINION, DiplomacyConfig.OPINION_MIN, DiplomacyConfig.OPINION_MAX)
                val safeBtoA = finiteCoerce(rawBtoA, DiplomacyConfig.DEFAULT_NEUTRAL_OPINION, DiplomacyConfig.OPINION_MIN, DiplomacyConfig.OPINION_MAX)
                val safeTrust = finiteCoerce(rel.trust, DiplomacyConfig.DEFAULT_NEUTRAL_TRUST, DiplomacyConfig.TRUST_MIN, DiplomacyConfig.TRUST_MAX)
                val safeTension = finiteCoerce(rel.tension, DiplomacyConfig.DEFAULT_NEUTRAL_TENSION, DiplomacyConfig.TENSION_MIN, DiplomacyConfig.TENSION_MAX)
                val key = DiplomacyConfig.canonicalKey(a, b)
                val activePair = activeByPair[key].orEmpty()
                cleanRelations[key] = rel.copy(
                    countryA = a,
                    countryB = b,
                    opinionAtoB = safeAtoB,
                    opinionBtoA = safeBtoA,
                    trust = safeTrust,
                    tension = safeTension,
                    status = if (rel.atWar) DiplomaticStatus.HOSTILE else classifyStatus(safeAtoB, safeBtoA, safeTrust, safeTension, activePair),
                    recentFactors = rel.recentFactors.filter { it.isNotBlank() }.take(DiplomacyConfig.MAX_FACTORS_PER_PAIR),
                    lastIntelReportPt = rel.lastIntelReportPt?.takeIf { it.isNotBlank() }?.take(180)
                )
            }

            val cleanProposals = raw.proposals
                .filter { it.proposerId.isNotBlank() && it.targetId.isNotBlank() && it.proposerId != it.targetId }
                .filter { validCountryIds.isEmpty() || (validCountryIds.contains(it.proposerId) && validCountryIds.contains(it.targetId)) }
                .map { p ->
                    p.copy(
                        durationMonths = p.durationMonths.coerceIn(1, 120),
                        proposedPaymentMillions = if (p.proposedPaymentMillions.isFinite() && p.proposedPaymentMillions >= 0.0) p.proposedPaymentMillions else 0.0
                    )
                }

            val cleanMissions = raw.activeMissions
                .filter { it.originId.isNotBlank() && it.targetId.isNotBlank() && it.originId != it.targetId }
                .filter { validCountryIds.isEmpty() || (validCountryIds.contains(it.originId) && validCountryIds.contains(it.targetId)) }
                .filter { it.startWorldX.isFinite() && it.startWorldY.isFinite() && it.endWorldX.isFinite() && it.endWorldY.isFinite() }
                .take(DiplomacyConfig.MAX_ACTIVE_MISSIONS)

            return raw.copy(
                relations = cleanRelations,
                proposals = pruneProposals(cleanProposals),
                treaties = pruneTreaties(cleanTreaties),
                events = raw.events.take(DiplomacyConfig.MAX_RECENT_EVENTS),
                activeMissions = cleanMissions,
                lastDiplomacyProcessedYearMonth = if (raw.lastDiplomacyProcessedYearMonth > 0) raw.lastDiplomacyProcessedYearMonth else fallbackYearMonth,
                diplomacyVersion = DiplomacyConfig.DIPLOMACY_VERSION,
                dataOrigin = raw.dataOrigin.ifBlank { DiplomacyConfig.DATA_ORIGIN }
            )
        }

        /**
         * Dispatches financial & diplomatic support from [actorId] to [targetId] via airplane or ship
         * (7 days outbound delivery + 7 days return before a new dispatch is allowed).
         */
        fun executeSendSupport(
            state: GameState,
            actorId: String,
            targetId: String,
            document: WorldMapDocument? = null
        ): Pair<GameState, PresidentialDecisionFeedback> {
            val actor = state.countries[actorId]
            val target = state.countries[targetId]
            if (actor == null || target == null || actorId == targetId) {
                return state to PresidentialDecisionFeedback(0L, false, "Suporte indisponível", "País alvo inválido.")
            }
            checkMissionChannelBlocked(state, actorId, targetId, target.displayName)?.let { return state to it }
            val curRel = getRelation(state.diplomacy, actorId, targetId)
            if (curRel.atWar) {
                return state to PresidentialDecisionFeedback(
                    0L,
                    false,
                    "Em conflito armado",
                    "Não é possível enviar suporte financeiro durante hostilidade militar ativa."
                )
            }
            val quotes = computeActionQuotes(actor, curRel, state.calendar)
            if (quotes.cooldownRemainingDays > 0) {
                return state to PresidentialDecisionFeedback(
                    0L,
                    false,
                    "Aguarde o intervalo",
                    "Nova ação diplomática com ${target.displayName} disponível em ${quotes.cooldownRemainingDays} dia(s)."
                )
            }
            val amount = quotes.supportCostMillions
            if (actor.economy.treasury < amount) {
                return state to PresidentialDecisionFeedback(
                    0L,
                    false,
                    "Tesouro insuficiente",
                    "São necessários ${EconomyConfig.formatOrbes(amount)} para enviar pacote de suporte."
                )
            }

            val nextActor = actor.copy(
                economy = actor.economy.copy(treasury = max(0.0, actor.economy.treasury - amount))
            )
            val mission = createDiplomaticMission(
                state = state,
                origin = nextActor,
                target = target,
                kind = DiplomaticMissionKind.SEND_SUPPORT,
                document = document,
                committedCostMillions = amount
            )
            val ev = DiplomaticEventRecord(
                date = state.calendar,
                actorId = actorId,
                targetId = targetId,
                titlePt = "${mission.transportMode.labelPt}: Apoio enviado",
                detailPt = "Pacote de ${EconomyConfig.formatOrbes(amount)} em rota para ${target.displayName} (7d ida + 7d volta).",
                isPositive = true
            )
            val nextCountries = LinkedHashMap(state.countries).apply { put(nextActor.countryId, nextActor) }
            val nextState = state.copy(
                countries = nextCountries,
                diplomacy = state.diplomacy.copy(
                    activeMissions = (listOf(mission) + state.diplomacy.activeMissions).take(DiplomacyConfig.MAX_ACTIVE_MISSIONS),
                    events = (listOf(ev) + state.diplomacy.events).take(DiplomacyConfig.MAX_RECENT_EVENTS)
                )
            )
            return nextState to PresidentialDecisionFeedback(
                0L,
                true,
                "${mission.transportMode.labelPt} · ${target.displayName}",
                "Suporte de ${EconomyConfig.formatOrbes(amount)} despachado. 7 dias ida + 7 dias volta."
            )
        }

        /**
         * Dispatches a strategic financial aid request via airplane or ship (7d outbound + 7d return).
         */
        fun executeRequestAid(
            state: GameState,
            actorId: String,
            targetId: String,
            document: WorldMapDocument? = null
        ): Pair<GameState, PresidentialDecisionFeedback> {
            val actor = state.countries[actorId]
            val target = state.countries[targetId]
            if (actor == null || target == null || actorId == targetId) {
                return state to PresidentialDecisionFeedback(0L, false, "Ajuda indisponível", "País alvo inválido.")
            }
            checkMissionChannelBlocked(state, actorId, targetId, target.displayName)?.let { return state to it }
            val curRel = getRelation(state.diplomacy, actorId, targetId)
            if (curRel.atWar || curRel.sanctionsActive || curRel.status == DiplomaticStatus.HOSTILE) {
                return state to PresidentialDecisionFeedback(
                    0L,
                    false,
                    "Pedido recusado",
                    "${target.displayName} recusa assistência devido ao clima hostil ou sanções."
                )
            }
            val quotes = computeActionQuotes(actor, curRel, state.calendar)
            if (quotes.cooldownRemainingDays > 0) {
                return state to PresidentialDecisionFeedback(
                    0L,
                    false,
                    "Aguarde o intervalo",
                    "Aguarde ${quotes.cooldownRemainingDays} dia(s) para nova solicitação a ${target.displayName}."
                )
            }

            val mission = createDiplomaticMission(
                state = state,
                origin = actor,
                target = target,
                kind = DiplomaticMissionKind.REQUEST_AID,
                document = document
            )
            val ev = DiplomaticEventRecord(
                date = state.calendar,
                actorId = actorId,
                targetId = targetId,
                titlePt = "${mission.transportMode.labelPt}: Pedido de ajuda",
                detailPt = "Solicitação enviada a ${target.displayName}. Resposta oficial em 14 dias (7d ida + 7d volta).",
                isPositive = true
            )
            val nextState = state.copy(
                diplomacy = state.diplomacy.copy(
                    activeMissions = (listOf(mission) + state.diplomacy.activeMissions).take(DiplomacyConfig.MAX_ACTIVE_MISSIONS),
                    events = (listOf(ev) + state.diplomacy.events).take(DiplomacyConfig.MAX_RECENT_EVENTS)
                )
            )
            return nextState to PresidentialDecisionFeedback(
                0L,
                true,
                "${mission.transportMode.labelPt} · ${target.displayName}",
                "Pedido de ajuda despachado. Resposta retorna em 14 dias (7d ida + 7d volta)."
            )
        }

        /**
         * Dispatches a bilateral fiscal/customs alignment delegation via airplane or ship (7d outbound + 7d return).
         */
        fun executeBilateralFiscalAdjustment(
            state: GameState,
            actorId: String,
            targetId: String,
            document: WorldMapDocument? = null
        ): Pair<GameState, PresidentialDecisionFeedback> {
            val actor = state.countries[actorId]
            val target = state.countries[targetId]
            if (actor == null || target == null || actorId == targetId) {
                return state to PresidentialDecisionFeedback(0L, false, "Ajuste fiscal indisponível", "País alvo inválido.")
            }
            checkMissionChannelBlocked(state, actorId, targetId, target.displayName)?.let { return state to it }
            val curRel = getRelation(state.diplomacy, actorId, targetId)
            if (curRel.atWar || curRel.sanctionsActive || curRel.status == DiplomaticStatus.HOSTILE) {
                return state to PresidentialDecisionFeedback(
                    0L,
                    false,
                    "Ajuste fiscal bloqueado",
                    "Suspenda sanções e hostilidades antes de negociar ajuste fiscal bilateral."
                )
            }
            val quotes = computeActionQuotes(actor, curRel, state.calendar)
            if (quotes.cooldownRemainingDays > 0) {
                return state to PresidentialDecisionFeedback(
                    0L,
                    false,
                    "Aguarde o intervalo",
                    "Nova negociação fiscal com ${target.displayName} disponível em ${quotes.cooldownRemainingDays} dia(s)."
                )
            }
            val cost = quotes.fiscalAdjustmentCostMillions
            if (actor.economy.treasury < cost) {
                return state to PresidentialDecisionFeedback(
                    0L,
                    false,
                    "Tesouro insuficiente",
                    "São necessários ${EconomyConfig.formatOrbes(cost)} para estruturar o ajuste fiscal."
                )
            }

            val nextActor = actor.copy(
                economy = actor.economy.copy(treasury = max(0.0, actor.economy.treasury - cost))
            )
            val mission = createDiplomaticMission(
                state = state,
                origin = nextActor,
                target = target,
                kind = DiplomaticMissionKind.FISCAL_ADJUSTMENT,
                document = document,
                committedCostMillions = cost
            )
            val ev = DiplomaticEventRecord(
                date = state.calendar,
                actorId = actorId,
                targetId = targetId,
                titlePt = "${mission.transportMode.labelPt}: Ajuste fiscal",
                detailPt = "Delegação fiscal enviada a ${target.displayName} (7d ida + 7d volta).",
                isPositive = true
            )
            val nextCountries = LinkedHashMap(state.countries).apply { put(nextActor.countryId, nextActor) }
            val nextState = state.copy(
                countries = nextCountries,
                diplomacy = state.diplomacy.copy(
                    activeMissions = (listOf(mission) + state.diplomacy.activeMissions).take(DiplomacyConfig.MAX_ACTIVE_MISSIONS),
                    events = (listOf(ev) + state.diplomacy.events).take(DiplomacyConfig.MAX_RECENT_EVENTS)
                )
            )
            return nextState to PresidentialDecisionFeedback(
                0L,
                true,
                "${mission.transportMode.labelPt} · ${target.displayName}",
                "Comitiva fiscal despachada (${EconomyConfig.formatOrbes(cost)}). 7 dias ida + 7 dias volta."
            )
        }

        /**
         * Launches an offensive military strike / declares state of war against [targetId].
         * Breaks embassy, cancels active courier missions and bilateral treaties, spikes tension to 100.
         */
        fun executeLaunchMilitaryAttack(
            state: GameState,
            actorId: String,
            targetId: String
        ): Pair<GameState, PresidentialDecisionFeedback> {
            val actor = state.countries[actorId]
            val target = state.countries[targetId]
            if (actor == null || target == null || actorId == targetId) {
                return state to PresidentialDecisionFeedback(0L, false, "Ataque indisponível", "País alvo inválido.")
            }
            val curRel = getRelation(state.diplomacy, actorId, targetId)
            val quotes = computeActionQuotes(actor, curRel, state.calendar)
            val cost = quotes.attackCostMillions
            if (actor.economy.treasury < cost) {
                return state to PresidentialDecisionFeedback(
                    0L,
                    false,
                    "Orçamento militar insuficiente",
                    "Mobilização ofensiva exige ao menos ${EconomyConfig.formatOrbes(cost)} no tesouro."
                )
            }

            val actorPower = computeNationalPowerAssessment(actor)
            val targetPower = computeNationalPowerAssessment(target)
            val ratio = (actorPower.militaryBudgetScore / max(1.0, targetPower.militaryBudgetScore)).coerceIn(0.45, 2.2)
            val targetStabilityHit = (8.5 * ratio).coerceIn(4.0, 18.0)
            val actorStabilityHit = (5.5 / ratio).coerceIn(2.5, 11.0)
            val targetTreasuryDamage = target.economy.treasury * (0.06 * ratio).coerceIn(0.03, 0.14)

            val nextActorStab = (actor.government.stability - actorStabilityHit).coerceIn(5.0, 100.0)
            val nextActorApp = (actor.government.approvalRating - 3.5).coerceIn(5.0, 100.0)
            val nextActor = actor.copy(
                economy = actor.economy.copy(
                    treasury = max(0.0, actor.economy.treasury - cost),
                    economicGrowthRate = (actor.economy.economicGrowthRate - 0.004).coerceIn(-0.10, 0.10)
                ),
                government = actor.government.copy(
                    stability = nextActorStab,
                    approvalRating = nextActorApp,
                    political = actor.government.political.copy(
                        stability = nextActorStab,
                        approvalRating = nextActorApp
                    )
                )
            )
            val nextTargetStab = (target.government.stability - targetStabilityHit).coerceIn(5.0, 100.0)
            val nextTarget = target.copy(
                economy = target.economy.copy(
                    treasury = max(0.0, target.economy.treasury - targetTreasuryDamage),
                    economicGrowthRate = (target.economy.economicGrowthRate - 0.008 * ratio).coerceIn(-0.12, 0.10)
                ),
                government = target.government.copy(
                    stability = nextTargetStab,
                    political = target.government.political.copy(stability = nextTargetStab)
                )
            )

            // Cancel all active bilateral treaties, open proposals, and courier missions
            val updatedTreaties = state.diplomacy.treaties.map { tr ->
                if (tr.status == TreatyStatus.ACTIVE && tr.involvesPair(actorId, targetId)) {
                    tr.copy(status = TreatyStatus.CANCELLED, cancellationReasonPt = "Rompido por ataque militar")
                } else tr
            }
            val updatedProposals = state.diplomacy.proposals.map { pr ->
                if (pr.status.isOpen &&
                    ((pr.proposerId == actorId && pr.targetId == targetId) ||
                        (pr.proposerId == targetId && pr.targetId == actorId))
                ) {
                    pr.copy(status = ProposalStatus.CANCELLED, decidedDate = state.calendar)
                } else pr
            }
            val remainingMissions = state.diplomacy.activeMissions.filterNot { it.involvesPair(actorId, targetId) }

            val updatedRel = curRel.copy(
                opinionAtoB = -100.0,
                opinionBtoA = -100.0,
                trust = 0.0,
                tension = 100.0,
                embassyEstablished = false,
                embassyBuiltDate = null,
                embassyUnderConstruction = false,
                embassyConstructionStartDate = null,
                embassyCompletionDate = null,
                status = DiplomaticStatus.HOSTILE,
                lastActionDate = state.calendar,
                sanctionsActive = true,
                atWar = true,
                fiscalAccordActive = false,
                recentFactors = (listOf("${state.calendar.formatPtBr()}: Ofensiva militar iniciada") + curRel.recentFactors)
                    .take(DiplomacyConfig.MAX_FACTORS_PER_PAIR)
            )

            val ev = DiplomaticEventRecord(
                date = state.calendar,
                actorId = actorId,
                targetId = targetId,
                titlePt = "Ofensiva contra ${target.displayName}",
                detailPt = "Ataque lançado (${EconomyConfig.formatOrbes(cost)}). Embaixada e tratados rompidos; estabilidade alvo -${targetStabilityHit.toInt()} pts.",
                isPositive = false
            )
            val nextCountries = LinkedHashMap(state.countries).apply {
                put(nextActor.countryId, nextActor)
                put(nextTarget.countryId, nextTarget)
            }
            val nextRelations = LinkedHashMap(state.diplomacy.relations).apply {
                put(updatedRel.pairKey, updatedRel)
            }
            val nextState = state.copy(
                countries = nextCountries,
                diplomacy = state.diplomacy.copy(
                    relations = nextRelations,
                    treaties = pruneTreaties(updatedTreaties),
                    proposals = pruneProposals(updatedProposals),
                    activeMissions = remainingMissions,
                    events = (listOf(ev) + state.diplomacy.events).take(DiplomacyConfig.MAX_RECENT_EVENTS)
                )
            )
            return nextState to PresidentialDecisionFeedback(
                0L,
                true,
                "Ofensiva · ${target.displayName}",
                "Ataque executado (${EconomyConfig.formatOrbes(cost)}). Estado de hostilidade máxima declarado."
            )
        }

        /**
         * Dispatches covert intelligence agents into [targetId], producing a live strategic
         * dossier (treasury, defense spend, stability) and subtle counter-intelligence risk.
         */
        fun executeSendSpies(
            state: GameState,
            actorId: String,
            targetId: String
        ): Pair<GameState, PresidentialDecisionFeedback> {
            val actor = state.countries[actorId]
            val target = state.countries[targetId]
            if (actor == null || target == null || actorId == targetId) {
                return state to PresidentialDecisionFeedback(0L, false, "Espionagem indisponível", "País alvo inválido.")
            }
            val curRel = getRelation(state.diplomacy, actorId, targetId)
            val quotes = computeActionQuotes(actor, curRel, state.calendar)
            if (quotes.cooldownRemainingDays > 0) {
                return state to PresidentialDecisionFeedback(
                    0L,
                    false,
                    "Rede em resfriamento",
                    "Aguarde ${quotes.cooldownRemainingDays} dia(s) para nova infiltração em ${target.displayName}."
                )
            }
            val cost = quotes.espionageCostMillions
            if (actor.economy.treasury < cost) {
                return state to PresidentialDecisionFeedback(
                    0L,
                    false,
                    "Verba secreta insuficiente",
                    "Operação de espionagem custa ${EconomyConfig.formatOrbes(cost)}."
                )
            }

            val nextActor = actor.copy(
                economy = actor.economy.copy(treasury = max(0.0, actor.economy.treasury - cost))
            )
            val targetDef = target.government.ministryState(MinistryId.DEFENSE)?.allocatedBudgetMonthly
                ?: target.economy.expenses.defenseAggregate
            val intelSummary = "Tesouro ${EconomyConfig.formatOrbes(target.economy.treasury)} · " +
                "Defesa ${EconomyConfig.formatOrbes(targetDef)}/m · " +
                "Estab. ${target.government.stability.toInt()}/100"

            // Deterministic detection check driven by date + target internal security
            val targetSecPrio = target.government.ministryState(MinistryId.INTERNAL_SECURITY)?.priority
                ?: MinistryPriority.NORMAL
            val detectThreshold = when (targetSecPrio) {
                MinistryPriority.HIGH -> 42
                MinistryPriority.NORMAL -> 28
                MinistryPriority.LOW -> 16
            }
            val seed = abs((actorId.hashCode() * 31 + targetId.hashCode() * 17 + state.calendar.day * 13 + state.calendar.month * 7)) % 100
            val detected = seed < detectThreshold

            val nextTargetStab = (target.government.stability - 2.0).coerceIn(5.0, 100.0)
            val nextTarget = target.copy(
                government = target.government.copy(
                    stability = nextTargetStab,
                    political = target.government.political.copy(stability = nextTargetStab)
                )
            )
            val activePair = state.diplomacy.activeTreatiesBetween(actorId, targetId)
            val updatedRel = if (detected) {
                updateDirectedMetrics(
                    rel = curRel,
                    actorId = actorId,
                    deltaActorToTarget = -3.0,
                    deltaTargetToActor = -14.0,
                    deltaTrust = -11.0,
                    deltaTension = 14.0,
                    factorNote = "${state.calendar.formatPtBr()}: Célula de espionagem descoberta",
                    lastActionDate = state.calendar,
                    activeTreatiesBetweenOverride = activePair
                )
            } else {
                curRel.copy(
                    lastActionDate = state.calendar,
                    recentFactors = (listOf("${state.calendar.formatPtBr()}: Inteligência coletada em sigilo") + curRel.recentFactors)
                        .take(DiplomacyConfig.MAX_FACTORS_PER_PAIR)
                )
            }.copy(lastIntelReportPt = intelSummary)

            val ev = DiplomaticEventRecord(
                date = state.calendar,
                actorId = actorId,
                targetId = targetId,
                titlePt = if (detected) "Espiões detectados: ${target.displayName}" else "Relatório secreto: ${target.displayName}",
                detailPt = intelSummary,
                isPositive = !detected
            )
            val nextState = applyPairDiplomacyUpdate(state, nextActor, nextTarget, updatedRel, ev)
            return nextState to PresidentialDecisionFeedback(
                0L,
                true,
                if (detected) "Espionagem Detectada · ${target.displayName}" else "Inteligência · ${target.displayName}",
                if (detected) "$intelSummary (tensão +14)" else "Sigilo mantido · $intelSummary"
            )
        }

        /**
         * Imposes or lifts bilateral economic sanctions on [targetId].
         */
        fun executeToggleSanctions(
            state: GameState,
            actorId: String,
            targetId: String
        ): Pair<GameState, PresidentialDecisionFeedback> {
            val actor = state.countries[actorId]
            val target = state.countries[targetId]
            if (actor == null || target == null || actorId == targetId) {
                return state to PresidentialDecisionFeedback(0L, false, "Sanções indisponíveis", "País alvo inválido.")
            }
            val curRel = getRelation(state.diplomacy, actorId, targetId)
            val activePair = state.diplomacy.activeTreatiesBetween(actorId, targetId)
            val applying = !curRel.sanctionsActive

            val nextTarget = if (applying) {
                target.copy(
                    economy = target.economy.copy(
                        economicGrowthRate = (target.economy.economicGrowthRate - 0.0025).coerceIn(-0.10, 0.10),
                        inflationRate = (target.economy.inflationRate + 0.004).coerceIn(0.0, 0.40)
                    )
                )
            } else {
                target
            }

            val updatedRel = if (applying) {
                updateDirectedMetrics(
                    rel = curRel,
                    actorId = actorId,
                    deltaActorToTarget = -8.0,
                    deltaTargetToActor = -16.0,
                    deltaTrust = -10.0,
                    deltaTension = 18.0,
                    factorNote = "${state.calendar.formatPtBr()}: Sanções econômicas aplicadas",
                    lastActionDate = state.calendar,
                    activeTreatiesBetweenOverride = activePair
                ).copy(sanctionsActive = true, fiscalAccordActive = false)
            } else {
                updateDirectedMetrics(
                    rel = curRel,
                    actorId = actorId,
                    deltaActorToTarget = 4.0,
                    deltaTargetToActor = 7.0,
                    deltaTrust = 4.0,
                    deltaTension = -10.0,
                    factorNote = "${state.calendar.formatPtBr()}: Sanções econômicas suspensas",
                    lastActionDate = state.calendar,
                    activeTreatiesBetweenOverride = activePair
                ).copy(sanctionsActive = false)
            }

            val ev = DiplomaticEventRecord(
                date = state.calendar,
                actorId = actorId,
                targetId = targetId,
                titlePt = if (applying) "Sanções aplicadas: ${target.displayName}" else "Sanções suspensas: ${target.displayName}",
                detailPt = if (applying) "Restrições comerciais e financeiras pressionam a economia alvo." else "Canais comerciais bilaterais reabertos.",
                isPositive = !applying
            )
            val nextState = applyPairDiplomacyUpdate(state, actor, nextTarget, updatedRel, ev)
            return nextState to PresidentialDecisionFeedback(
                0L,
                true,
                if (applying) "Sanções Ativas · ${target.displayName}" else "Sanções Suspensas · ${target.displayName}",
                if (applying) "Bloqueio financeiro e comercial imposto (+tensão)." else "Restrições removidas; tensão bilateral reduzida."
            )
        }

        private fun applyPairDiplomacyUpdate(
            state: GameState,
            updatedActor: CountrySimState,
            updatedTarget: CountrySimState,
            updatedRelation: BilateralRelation,
            newEvent: DiplomaticEventRecord? = null
        ): GameState {
            val nextCountries = LinkedHashMap(state.countries).apply {
                put(updatedActor.countryId, updatedActor)
                put(updatedTarget.countryId, updatedTarget)
            }
            val nextRelations = LinkedHashMap(state.diplomacy.relations).apply {
                put(updatedRelation.pairKey, updatedRelation)
            }
            val nextEvents = if (newEvent != null) {
                (listOf(newEvent) + state.diplomacy.events).take(DiplomacyConfig.MAX_RECENT_EVENTS)
            } else {
                state.diplomacy.events
            }
            return state.copy(
                countries = nextCountries,
                diplomacy = state.diplomacy.copy(
                    relations = nextRelations,
                    events = nextEvents
                )
            )
        }

        private fun applyDiplomacyUpdate(
            state: GameState,
            updatedCountry: CountrySimState? = null,
            updatedRelation: BilateralRelation,
            newEvent: DiplomaticEventRecord? = null
        ): GameState {
            val nextCountries = if (updatedCountry != null) {
                LinkedHashMap(state.countries).apply { put(updatedCountry.countryId, updatedCountry) }
            } else {
                state.countries
            }
            val nextRelations = LinkedHashMap(state.diplomacy.relations).apply {
                put(updatedRelation.pairKey, updatedRelation)
            }
            val nextEvents = if (newEvent != null) {
                (listOf(newEvent) + state.diplomacy.events).take(DiplomacyConfig.MAX_RECENT_EVENTS)
            } else {
                state.diplomacy.events
            }
            return state.copy(
                countries = nextCountries,
                diplomacy = state.diplomacy.copy(
                    relations = nextRelations,
                    events = nextEvents
                )
            )
        }

        private fun updateDirectedMetrics(
            rel: BilateralRelation,
            actorId: String,
            deltaActorToTarget: Double,
            deltaTargetToActor: Double,
            deltaTrust: Double,
            deltaTension: Double,
            factorNote: String,
            embassyEstablished: Boolean = rel.embassyEstablished,
            embassyBuiltDate: SimCalendarDate? = rel.embassyBuiltDate,
            lastActionDate: SimCalendarDate? = rel.lastActionDate,
            activeTreatiesBetweenOverride: List<TreatyRecord>? = null
        ): BilateralRelation {
            val actorIsA = (actorId == rel.countryA)
            val dAtoB = if (actorIsA) deltaActorToTarget else deltaTargetToActor
            val dBtoA = if (actorIsA) deltaTargetToActor else deltaActorToTarget

            val nextAtoB = (rel.opinionAtoB + dAtoB).coerceIn(DiplomacyConfig.OPINION_MIN, DiplomacyConfig.OPINION_MAX)
            val nextBtoA = (rel.opinionBtoA + dBtoA).coerceIn(DiplomacyConfig.OPINION_MIN, DiplomacyConfig.OPINION_MAX)
            val nextTrust = (rel.trust + deltaTrust).coerceIn(DiplomacyConfig.TRUST_MIN, DiplomacyConfig.TRUST_MAX)
            val nextTension = (rel.tension + deltaTension).coerceIn(DiplomacyConfig.TENSION_MIN, DiplomacyConfig.TENSION_MAX)
            val nextStatus = classifyStatus(
                opinionAtoB = nextAtoB,
                opinionBtoA = nextBtoA,
                trust = nextTrust,
                tension = nextTension,
                activeTreaties = activeTreatiesBetweenOverride.orEmpty()
            )
            return rel.copy(
                opinionAtoB = nextAtoB,
                opinionBtoA = nextBtoA,
                trust = nextTrust,
                tension = nextTension,
                embassyEstablished = embassyEstablished,
                embassyBuiltDate = embassyBuiltDate,
                status = nextStatus,
                lastActionDate = lastActionDate,
                recentFactors = (listOf(factorNote) + rel.recentFactors).take(DiplomacyConfig.MAX_FACTORS_PER_PAIR)
            )
        }

        private fun classifyStatus(
            opinionAtoB: Double,
            opinionBtoA: Double,
            trust: Double,
            tension: Double,
            activeTreaties: List<TreatyRecord>
        ): DiplomaticStatus {
            val avgOp = (opinionAtoB + opinionBtoA) * 0.5
            return when {
                activeTreaties.any { it.status == TreatyStatus.ACTIVE && it.type.isAllianceClass } -> DiplomaticStatus.ALLY
                tension >= 72.0 || avgOp <= -45.0 -> DiplomaticStatus.HOSTILE
                tension >= 44.0 || avgOp <= -18.0 -> DiplomaticStatus.TENSE
                (avgOp >= 22.0 && trust >= 52.0 && tension < 34.0) || activeTreaties.isNotEmpty() -> DiplomaticStatus.CORDIAL
                else -> DiplomaticStatus.NEUTRAL
            }
        }

        private fun computeResponseWindowDays(
            proposer: CountrySimState,
            target: CountrySimState,
            rel: BilateralRelation
        ): Int {
            val distKm = TradeSystem.computeHaversineKm(
                proposer.trade.geoLat,
                proposer.trade.geoLon,
                target.trade.geoLat,
                target.trade.geoLon
            )
            val base = when {
                distKm < 2500.0 -> 3
                distKm < 7500.0 -> 4
                distKm < 12000.0 -> 5
                else -> 6
            }
            val tensionExtra = if (rel.tension > 45.0) 1 else 0
            return (base + tensionExtra).coerceIn(
                DiplomacyConfig.PROPOSAL_MIN_RESPONSE_DAYS,
                DiplomacyConfig.PROPOSAL_MAX_RESPONSE_DAYS
            )
        }

        private fun addDays(start: SimCalendarDate, days: Int): SimCalendarDate {
            var cur = start
            repeat(days.coerceAtLeast(0)) { cur = cur.nextDay() }
            return cur
        }

        private fun compareDates(a: SimCalendarDate, b: SimCalendarDate): Int {
            if (a.year != b.year) return a.year.compareTo(b.year)
            if (a.month != b.month) return a.month.compareTo(b.month)
            return a.day.compareTo(b.day)
        }

        private fun daysBetween(earlier: SimCalendarDate, later: SimCalendarDate): Int {
            if (compareDates(earlier, later) >= 0) return 0
            var cur = earlier
            var count = 0
            while (compareDates(cur, later) < 0 && count < 365) {
                cur = cur.nextDay()
                count++
            }
            return count
        }

        private fun pruneProposals(list: List<DiplomaticProposal>): List<DiplomaticProposal> {
            val open = list.filter { it.status.isOpen }
            val closed = list.filter { !it.status.isOpen }
                .take((DiplomacyConfig.MAX_PROPOSALS_STORED - open.size).coerceAtLeast(0))
            return open + closed
        }

        private fun pruneTreaties(list: List<TreatyRecord>): List<TreatyRecord> {
            val active = list.filter { it.status == TreatyStatus.ACTIVE }
            val inactive = list.filter { it.status != TreatyStatus.ACTIVE }
                .take(DiplomacyConfig.MAX_INACTIVE_TREATIES_STORED)
            return active + inactive
        }

        private fun formatPowerPair(a: NationalPowerAssessment, b: NationalPowerAssessment): String =
            "${a.compositePowerScore.toInt()} vs ${b.compositePowerScore.toInt()}"

        private fun finiteCoerce(v: Double, fallback: Double, minVal: Double, maxVal: Double): Double =
            if (v.isFinite()) v.coerceIn(minVal, maxVal) else fallback
    }
}

data class AiProposalEvaluation(
    val outcome: ProposalStatus,
    val summaryPt: String,
    val reasons: List<String>,
    val adjustedDurationMonths: Int,
    val counterPaymentMillions: Double
)
