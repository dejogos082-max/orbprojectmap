package com.example.simulation

import android.os.SystemClock
import com.example.geo.WorldMapDocument
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.util.UUID
import kotlin.math.min

/**
 * FPS-independent simulation core engine (Stage 1 + Stage 2 Economy + Stage 3 Government).
 *
 * - Owns the single source of truth GameState.
 * - Accumulates monotonic real time scaled by speed (Normal = 1 day per 5.0 real seconds, 2x = 2.5s).
 * - Clamps per-step delta (<= 0.25s) and per-step ticks (<= 4) so FPS drops never speed up
 *   or distort simulation time.
 * - Freezes cleanly when app enters background and discards background elapsed time on resume.
 * - Authoritatively validates and executes Presidential Decisions (preventing duplicate taps/reloads).
 * - Switching to a new country government starts a fresh campaign cleanly from Day 1 (01/01/2026).
 */
class SimulationEngine(
    val registry: TickSystemRegistry = TickSystemRegistry().apply {
        register(EconomySystem())
        register(GovernmentSystem())
        register(PopulationSystem())
        register(PoliticalSystem())
    },
    private val onAutosaveRequested: (GameState) -> Unit = {}
) {

    private val _gameState = MutableStateFlow(GameState())
    val gameState: StateFlow<GameState> = _gameState.asStateFlow()

    private val decisionLock = Any()
    private val processedDecisionKeys = LinkedHashSet<String>()
    private var feedbackCounter: Long = 0L
    private var latestDocument: WorldMapDocument? = null

    private var clockJob: Job? = null
    private var accumulatorSec: Double = 0.0
    private var lastMonotonicNanos: Long = 0L
    private var isAppForeground: Boolean = true
    private var ticksSinceLastAutosave: Long = 0L
    private var hasUnsavedChanges: Boolean = false

    fun initializeNewMatch(doc: WorldMapDocument) {
        synchronized(decisionLock) {
            latestDocument = doc
            processedDecisionKeys.clear()
            val countriesMap = buildCountryMap(doc, existing = emptyMap(), playerCountryId = null)
            accumulatorSec = 0.0
            ticksSinceLastAutosave = 0L
            hasUnsavedChanges = false
            _gameState.value = GameState(
                saveVersion = SimulationConfig.CURRENT_SAVE_VERSION,
                matchId = UUID.randomUUID().toString(),
                playerCountryId = null, // Neutral start — never auto-select a player country
                selectedCountryId = null,
                calendar = SimCalendarDate.INITIAL,
                isPaused = true,
                speed = SimSpeed.X1,
                tickCount = 0L,
                lastProcessedYearMonth = SimCalendarDate.INITIAL.yearMonthKey,
                initialDataVersion = SimulationConfig.INITIAL_DATA_VERSION,
                countries = countriesMap
            )
        }
    }

    fun restoreSavedMatch(savedState: GameState, doc: WorldMapDocument) {
        synchronized(decisionLock) {
            latestDocument = doc
            processedDecisionKeys.clear()
            val synced = buildCountryMap(doc, existing = savedState.countries, playerCountryId = savedState.playerCountryId)
            val validPlayer = savedState.playerCountryId?.takeIf { synced.containsKey(it) }
            val validSelected = savedState.selectedCountryId?.takeIf { synced.containsKey(it) }
            accumulatorSec = 0.0
            ticksSinceLastAutosave = 0L
            hasUnsavedChanges = false
            _gameState.value = savedState.copy(
                saveVersion = SimulationConfig.CURRENT_SAVE_VERSION,
                playerCountryId = validPlayer,
                selectedCountryId = validSelected,
                countries = synced
            )
        }
    }

    /**
     * Seamlessly merges newly upgraded Natural Earth 1:110m countries into an active match
     * without erasing match progress, player country, economies, or government state.
     */
    fun syncCountriesWithDocument(doc: WorldMapDocument) {
        synchronized(decisionLock) {
            latestDocument = doc
            val current = _gameState.value
            val merged = buildCountryMap(doc, existing = current.countries, playerCountryId = current.playerCountryId)
            _gameState.value = current.copy(countries = merged)
        }
    }

    fun startClock(scope: CoroutineScope) {
        if (clockJob?.isActive == true) return
        lastMonotonicNanos = SystemClock.elapsedRealtimeNanos()
        clockJob = scope.launch(Dispatchers.Default) {
            while (isActive) {
                delay(SimulationConfig.CLOCK_POLL_MS)
                val now = SystemClock.elapsedRealtimeNanos()
                if (!isAppForeground) {
                    lastMonotonicNanos = now
                    continue
                }
                val dtSec = if (lastMonotonicNanos > 0L) {
                    (now - lastMonotonicNanos) / 1_000_000_000.0
                } else {
                    0.0
                }
                lastMonotonicNanos = now
                if (dtSec > 0.0) {
                    advanceByElapsedSeconds(dtSec)
                }
            }
        }
    }

    fun stopClock() {
        clockJob?.cancel()
        clockJob = null
    }

    /**
     * Called when app pauses or enters background: suspends accumulation immediately
     * and triggers a safe autosave if any progress changed.
     */
    fun onAppBackgrounded() {
        isAppForeground = false
        lastMonotonicNanos = 0L
        val current = _gameState.value
        if (hasUnsavedChanges && current.countries.isNotEmpty()) {
            hasUnsavedChanges = false
            ticksSinceLastAutosave = 0L
            onAutosaveRequested(current)
        }
    }

    /**
     * Called when app resumes: resets monotonic reference so background wall-clock time
     * is NEVER converted into simulated days.
     */
    fun onAppResumed() {
        lastMonotonicNanos = SystemClock.elapsedRealtimeNanos()
        isAppForeground = true
    }

    fun setPaused(paused: Boolean) {
        val current = _gameState.value
        if (current.isPaused == paused) return
        val next = current.copy(isPaused = paused)
        _gameState.value = next
        if (paused && hasUnsavedChanges) {
            hasUnsavedChanges = false
            ticksSinceLastAutosave = 0L
            onAutosaveRequested(next)
        } else if (!paused) {
            lastMonotonicNanos = SystemClock.elapsedRealtimeNanos()
        }
    }

    fun togglePause() = setPaused(!_gameState.value.isPaused)

    fun setSpeed(speed: SimSpeed) {
        val current = _gameState.value
        if (current.speed == speed) return
        _gameState.value = current.copy(speed = speed)
        hasUnsavedChanges = true
    }

    fun selectCountry(countryId: String?) {
        val current = _gameState.value
        val valid = countryId?.takeIf { current.countries.containsKey(it) }
        if (current.selectedCountryId == valid) return
        _gameState.value = current.copy(selectedCountryId = valid)
    }

    /**
     * Assumes leadership of [countryId].
     *
     * Per confirmed campaign design: switching to / assuming a new government starts a fresh
     * simulation cleanly from zero (01/01/2026, paused, fresh economies, fresh governments,
     * zero active policies/cooldowns, fresh match ID) so every presidency begins fairly.
     * Calling with the already-controlled countryId is a safe no-op.
     */
    fun assumeGovernment(countryId: String) {
        val nextState: GameState = synchronized(decisionLock) {
            val current = _gameState.value
            if (!current.countries.containsKey(countryId)) return
            if (current.playerCountryId == countryId) return

            processedDecisionKeys.clear()
            accumulatorSec = 0.0
            ticksSinceLastAutosave = 0L
            hasUnsavedChanges = false

            val doc = latestDocument
            val freshCountries = if (doc != null) {
                buildCountryMap(doc, existing = emptyMap(), playerCountryId = countryId)
            } else {
                // Fallback if engine was populated synthetically without a WorldMapDocument
                val rebuilt = LinkedHashMap<String, CountrySimState>(current.countries.size)
                for ((id, c) in current.countries) {
                    val isPlayer = (id == countryId)
                    val freshPop = PopulationSystem.createFallbackPopulation(
                        countryId = id,
                        existingPopulation = c.population,
                        economy = c.economy,
                        initialYearMonth = SimCalendarDate.INITIAL.yearMonthKey
                    )
                    val freshGov = GovernmentSystem.createFallbackGovernment(
                        countryId = id,
                        economy = c.economy,
                        isPlayer = isPlayer,
                        initialYearMonth = SimCalendarDate.INITIAL.yearMonthKey,
                        population = freshPop
                    )
                    val reconciledEcon = GovernmentSystem.reconcileEconomyPreview(c.economy, freshGov)
                    rebuilt[id] = c.copy(
                        isPlayerCountry = isPlayer,
                        population = freshPop.totalPopulation,
                        economy = reconciledEcon,
                        government = freshGov,
                        populationState = freshPop
                    )
                }
                rebuilt
            }

            val fresh = GameState(
                saveVersion = SimulationConfig.CURRENT_SAVE_VERSION,
                matchId = UUID.randomUUID().toString(),
                playerCountryId = countryId,
                selectedCountryId = countryId,
                calendar = SimCalendarDate.INITIAL,
                isPaused = true,
                speed = SimSpeed.X1,
                tickCount = 0L,
                lastProcessedYearMonth = SimCalendarDate.INITIAL.yearMonthKey,
                initialDataVersion = SimulationConfig.INITIAL_DATA_VERSION,
                countries = freshCountries
            )
            _gameState.value = fresh
            fresh
        }
        onAutosaveRequested(nextState)
    }

    fun setPlayerTaxRate(newTaxRate: Double) {
        val nextState: GameState = synchronized(decisionLock) {
            val current = _gameState.value
            val playerId = current.playerCountryId ?: return
            val country = current.countries[playerId] ?: return
            val clamped = newTaxRate.coerceIn(EconomyConfig.MIN_TAX_RATE, EconomyConfig.MAX_TAX_RATE)
            if (kotlin.math.abs(country.economy.taxRate - clamped) < 0.0005) return

            val modifiers = GovernmentSystem.computeEconomicModifiers(country.government)
            val previewRev = EconomySystem.previewMonthlyRevenue(country.economy, clamped, modifiers)
            val updatedEcon = country.economy.copy(
                taxRate = clamped,
                revenue = previewRev,
                budgetBalance = previewRev.total - country.economy.expenses.total
            )
            val updatedMap = LinkedHashMap(current.countries)
            updatedMap[playerId] = country.copy(economy = updatedEcon)
            val next = current.copy(countries = updatedMap)
            _gameState.value = next
            hasUnsavedChanges = true
            next
        }
        onAutosaveRequested(nextState)
    }

    /**
     * Authoritative Presidential Decision handler (Stage 3).
     *
     * Guarantees:
     * - UI never mutates economy/treasury directly.
     * - Re-validates all policy requirements, treasury balance, cooldowns, and active state on confirmation.
     * - Deduplicates rapid taps / retries via [PresidentialDecisionRequest.decisionKey].
     * - Enacts immediately on confirmation: debits upfront cost from treasury right away, activates
     *   policy immediately, updates ministry budget breakdown & expense projection without duplicating
     *   monthly charges, and triggers safe autosave.
     */
    fun executePresidentialDecision(request: PresidentialDecisionRequest): PresidentialDecisionFeedback {
        var stateToAutosave: GameState? = null
        val feedback = synchronized(decisionLock) {
            feedbackCounter++
            val fbId = feedbackCounter

            if (request.decisionKey.isNotBlank() && request.decisionKey in processedDecisionKeys) {
                return@synchronized PresidentialDecisionFeedback(
                    id = fbId,
                    success = false,
                    title = "Decisão já processada",
                    message = "Ação duplicada ignorada para proteger o tesouro."
                )
            }

            val current = _gameState.value
            val playerId = current.playerCountryId
            val playerCountry = playerId?.let { current.countries[it] }
            if (playerId == null || playerCountry == null) {
                return@synchronized PresidentialDecisionFeedback(
                    id = fbId,
                    success = false,
                    title = "Sem governo ativo",
                    message = "Assuma o governo de um país para tomar decisões presidenciais."
                )
            }

            when (request) {
                is PresidentialDecisionRequest.ActivatePolicy -> {
                    val def = GovernmentCatalog.getById(request.policyId)
                        ?: return@synchronized PresidentialDecisionFeedback(
                            id = fbId,
                            success = false,
                            title = "Política inválida",
                            message = "Identificador de política desconhecido."
                        )

                    val validation = GovernmentCatalog.validateActivation(def, playerCountry)
                    if (!validation.canActivate) {
                        return@synchronized PresidentialDecisionFeedback(
                            id = fbId,
                            success = false,
                            title = "Requisitos não atendidos",
                            message = validation.blockingReasons.firstOrNull() ?: "Não foi possível aprovar a política."
                        )
                    }

                    recordDecisionKey(request.decisionKey)
                    val quote = validation.costQuote
                    val updatedTreasury = (playerCountry.economy.treasury - quote.upfrontCost).coerceAtLeast(0.0)
                    val newActivePolicy = ActivePolicyState(
                        policyId = def.policyId,
                        ministryId = def.ministryId.stableId,
                        startedYearMonth = current.calendar.yearMonthKey,
                        remainingMonths = def.durationMonths,
                        monthlyRecurringCost = quote.monthlyRecurringCost,
                        intensity = 1.0
                    )

                    val nextGov = GovernmentSystem.syncMinistryBudgets(
                        playerCountry.government.copy(
                            activePolicies = playerCountry.government.activePolicies + newActivePolicy
                        ),
                        playerCountry.economy.gdp
                    )
                    val modifiers = GovernmentSystem.computeEconomicModifiers(nextGov)
                    val previewRev = EconomySystem.previewMonthlyRevenue(
                        playerCountry.economy,
                        playerCountry.economy.taxRate,
                        modifiers
                    )
                    val previewExp = EconomySystem.previewMonthlyExpenses(playerCountry.economy, modifiers)
                    val nextEcon = playerCountry.economy.copy(
                        treasury = updatedTreasury,
                        revenue = previewRev,
                        expenses = previewExp,
                        budgetBalance = previewRev.total - previewExp.total
                    )

                    val updatedMap = LinkedHashMap(current.countries)
                    updatedMap[playerId] = playerCountry.copy(economy = nextEcon, government = nextGov)
                    val next = current.copy(countries = updatedMap)
                    _gameState.value = next
                    hasUnsavedChanges = false
                    ticksSinceLastAutosave = 0L
                    stateToAutosave = next

                    val upfrontText = if (quote.upfrontCost > 0.0) {
                        "Custo inicial de ${EconomyConfig.formatOrbes(quote.upfrontCost)} debitado."
                    } else {
                        "Entrou em vigor sem custo inicial."
                    }
                    PresidentialDecisionFeedback(
                        id = fbId,
                        success = true,
                        title = "${def.namePt} aprovada",
                        message = upfrontText
                    )
                }

                is PresidentialDecisionRequest.DeactivatePolicy -> {
                    val def = GovernmentCatalog.getById(request.policyId)
                        ?: return@synchronized PresidentialDecisionFeedback(
                            id = fbId,
                            success = false,
                            title = "Política inválida",
                            message = "Identificador de política desconhecido."
                        )
                    val existing = playerCountry.government.activePolicies.firstOrNull { it.policyId == def.policyId }
                        ?: return@synchronized PresidentialDecisionFeedback(
                            id = fbId,
                            success = false,
                            title = "Política inativa",
                            message = "Esta política não está em vigor."
                        )
                    if (!def.canBeDeactivatedEarly) {
                        return@synchronized PresidentialDecisionFeedback(
                            id = fbId,
                            success = false,
                            title = "Encerramento indisponível",
                            message = "Esta política precisa cumprir sua duração."
                        )
                    }

                    recordDecisionKey(request.decisionKey)
                    val remainingPolicies = playerCountry.government.activePolicies.filterNot { it.policyId == existing.policyId }
                    val nextCooldowns = LinkedHashMap(playerCountry.government.policyCooldowns)
                    if (def.cooldownMonths > 0) {
                        nextCooldowns[def.policyId] = def.cooldownMonths
                    }

                    val nextGov = GovernmentSystem.syncMinistryBudgets(
                        playerCountry.government.copy(
                            activePolicies = remainingPolicies,
                            policyCooldowns = nextCooldowns
                        ),
                        playerCountry.economy.gdp
                    )
                    val modifiers = GovernmentSystem.computeEconomicModifiers(nextGov)
                    val previewRev = EconomySystem.previewMonthlyRevenue(
                        playerCountry.economy,
                        playerCountry.economy.taxRate,
                        modifiers
                    )
                    val previewExp = EconomySystem.previewMonthlyExpenses(playerCountry.economy, modifiers)
                    val nextEcon = playerCountry.economy.copy(
                        revenue = previewRev,
                        expenses = previewExp,
                        budgetBalance = previewRev.total - previewExp.total
                    )

                    val updatedMap = LinkedHashMap(current.countries)
                    updatedMap[playerId] = playerCountry.copy(economy = nextEcon, government = nextGov)
                    val next = current.copy(countries = updatedMap)
                    _gameState.value = next
                    hasUnsavedChanges = false
                    ticksSinceLastAutosave = 0L
                    stateToAutosave = next

                    PresidentialDecisionFeedback(
                        id = fbId,
                        success = true,
                        title = "${def.namePt} encerrada",
                        message = "Custo recorrente removido da próxima competência mensal."
                    )
                }

                is PresidentialDecisionRequest.SetMinistryPriority -> {
                    val mId = MinistryId.fromStableId(request.ministryId)
                        ?: return@synchronized PresidentialDecisionFeedback(
                            id = fbId,
                            success = false,
                            title = "Ministério inválido",
                            message = "Identificador de ministério desconhecido."
                        )
                    val currentMinistry = playerCountry.government.ministryState(mId)
                    if (currentMinistry?.priority == request.priority) {
                        return@synchronized PresidentialDecisionFeedback(
                            id = fbId,
                            success = false,
                            title = mId.namePt,
                            message = "Prioridade já está definida como ${request.priority.labelPt}."
                        )
                    }

                    recordDecisionKey(request.decisionKey)
                    val updatedMinistries = playerCountry.government.ministries.map { m ->
                        if (m.ministryId == mId.stableId) m.copy(priority = request.priority) else m
                    }
                    val nextGov = GovernmentSystem.syncMinistryBudgets(
                        playerCountry.government.copy(ministries = updatedMinistries),
                        playerCountry.economy.gdp
                    )
                    val modifiers = GovernmentSystem.computeEconomicModifiers(nextGov)
                    val previewRev = EconomySystem.previewMonthlyRevenue(
                        playerCountry.economy,
                        playerCountry.economy.taxRate,
                        modifiers
                    )
                    val previewExp = EconomySystem.previewMonthlyExpenses(playerCountry.economy, modifiers)
                    val nextEcon = playerCountry.economy.copy(
                        revenue = previewRev,
                        expenses = previewExp,
                        budgetBalance = previewRev.total - previewExp.total
                    )

                    val updatedMap = LinkedHashMap(current.countries)
                    updatedMap[playerId] = playerCountry.copy(economy = nextEcon, government = nextGov)
                    val next = current.copy(countries = updatedMap)
                    _gameState.value = next
                    hasUnsavedChanges = false
                    ticksSinceLastAutosave = 0L
                    stateToAutosave = next

                    PresidentialDecisionFeedback(
                        id = fbId,
                        success = true,
                        title = mId.shortNamePt,
                        message = "Prioridade ajustada para ${request.priority.labelPt}."
                    )
                }
            }
        }

        stateToAutosave?.let { onAutosaveRequested(it) }
        return feedback
    }

    fun markSavedTimestamp(epochMs: Long) {
        val current = _gameState.value
        _gameState.value = current.copy(lastSavedAtEpochMs = epochMs)
    }

    /**
     * Pure deterministic tick advancement driven by real elapsed seconds (fully FPS-independent).
     * Exposed publicly for exact unit testing across simulated frame rates.
     *
     * @return number of simulated daily ticks executed in this step.
     */
    fun advanceByElapsedSeconds(rawDeltaSec: Double): Int {
        if (!rawDeltaSec.isFinite() || rawDeltaSec <= 0.0) return 0
        var stateForAutosave: GameState? = null
        val executed = synchronized(decisionLock) {
            val current = _gameState.value
            if (current.isPaused || current.countries.isEmpty()) return 0

            val clampedDelta = min(rawDeltaSec, SimulationConfig.MAX_DELTA_SEC)
            accumulatorSec += clampedDelta * current.speed.multiplier

            var ticksExecuted = 0
            var working = current
            while (accumulatorSec >= SimulationConfig.BASE_TICK_DURATION_SEC &&
                ticksExecuted < SimulationConfig.MAX_TICKS_PER_STEP
            ) {
                accumulatorSec -= SimulationConfig.BASE_TICK_DURATION_SEC
                working = executeSingleDayTick(working)
                ticksExecuted++
            }

            if (ticksExecuted > 0) {
                _gameState.value = working
                hasUnsavedChanges = true
                ticksSinceLastAutosave += ticksExecuted
                if (ticksSinceLastAutosave >= SimulationConfig.AUTOSAVE_INTERVAL_DAYS) {
                    ticksSinceLastAutosave = 0L
                    hasUnsavedChanges = false
                    stateForAutosave = working
                }
            }
            ticksExecuted
        }
        stateForAutosave?.let { onAutosaveRequested(it) }
        return executed
    }

    private fun recordDecisionKey(key: String) {
        if (key.isBlank()) return
        processedDecisionKeys.add(key)
        if (processedDecisionKeys.size > 64) {
            val iter = processedDecisionKeys.iterator()
            if (iter.hasNext()) {
                iter.next()
                iter.remove()
            }
        }
    }

    private fun executeSingleDayTick(state: GameState): GameState {
        val prevDate = state.calendar
        val nextDate = prevDate.nextDay()
        val nextTick = state.tickCount + 1L
        val context = SimTickContext(
            previousDate = prevDate,
            currentDate = nextDate,
            tickCount = nextTick,
            isNewMonth = (nextDate.month != prevDate.month || nextDate.year != prevDate.year),
            isNewYear = (nextDate.year != prevDate.year)
        )
        val advanced = state.copy(
            calendar = nextDate,
            tickCount = nextTick
        )
        return registry.dispatchTick(advanced, context)
    }

    private fun buildCountryMap(
        doc: WorldMapDocument,
        existing: Map<String, CountrySimState>,
        playerCountryId: String?
    ): Map<String, CountrySimState> {
        val map = LinkedHashMap<String, CountrySimState>(doc.countries.size)
        for (country in doc.countries) {
            val prev = existing[country.id]
            val reliablePop = country.pop.takeIf { it > 0L }
            val isPlayer = (country.id == playerCountryId)
            if (prev != null) {
                val syncedGov = GovernmentSystem.sanitizeGovernment(
                    raw = prev.government,
                    economy = prev.economy,
                    isPlayer = isPlayer
                )
                val syncedPop = PopulationSystem.sanitizePopulation(prev.populationState)
                map[country.id] = prev.copy(
                    displayName = country.name,
                    isPlayerCountry = isPlayer,
                    population = syncedPop.totalPopulation,
                    government = syncedGov,
                    populationState = syncedPop
                )
            } else {
                val flags = HashSet<String>(2).apply {
                    add("playable")
                    if (country.id == "ATA" || country.id == "GRL") add("polar_territory")
                }
                val initialEcon = EconomySystem.createInitialEconomy(country)
                val initialPop = PopulationSystem.createInitialPopulation(
                    country = country,
                    economy = initialEcon
                )
                val initialGov = GovernmentSystem.createInitialGovernment(
                    country = country,
                    economy = initialEcon,
                    isPlayer = isPlayer,
                    population = initialPop
                )
                val reconciledEcon = GovernmentSystem.reconcileEconomyPreview(initialEcon, initialGov)
                map[country.id] = CountrySimState(
                    countryId = country.id,
                    displayName = country.name,
                    isPlayerCountry = isPlayer,
                    population = initialPop.totalPopulation,
                    initialDataVersion = SimulationConfig.INITIAL_DATA_VERSION,
                    flags = flags,
                    economy = reconciledEcon,
                    government = initialGov,
                    populationState = initialPop
                )
            }
        }
        return map
    }
}
