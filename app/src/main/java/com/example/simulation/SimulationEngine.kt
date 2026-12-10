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
        register(NationalDevelopmentSystem())
        register(TradeSystem())
        register(DiplomacySystem())
    },
    private val onAutosaveRequested: (GameState) -> Unit = {}
) {

    private val _gameState = MutableStateFlow(GameState())
    val gameState: StateFlow<GameState> = _gameState.asStateFlow()

    private val _dayProgress = MutableStateFlow(0f)
    val dayProgress: StateFlow<Float> = _dayProgress.asStateFlow()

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
            val initialWorldMarket = TradeSystem.createInitialWorldMarket(countriesMap)
            val initialDiplomacy = DiplomacySystem.createInitialDiplomacyState()
            val initialUn = UnitedNationsSystem.createInitialUnState(countriesMap)
            accumulatorSec = 0.0
            _dayProgress.value = 0f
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
                countries = countriesMap,
                worldMarket = initialWorldMarket,
                diplomacy = initialDiplomacy,
                unitedNations = initialUn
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
            val syncedWorld = if (savedState.worldMarket.commodities.any { it.globalSupply > 0.0 || it.globalDemand > 0.0 }) {
                TradeSystem.sanitizeWorldMarket(savedState.worldMarket, savedState.lastProcessedYearMonth)
            } else {
                TradeSystem.createInitialWorldMarket(synced, savedState.lastProcessedYearMonth)
            }
            val syncedDiplomacy = DiplomacySystem.sanitizeDiplomacyState(
                raw = savedState.diplomacy,
                validCountryIds = synced.keys,
                fallbackYearMonth = savedState.lastProcessedYearMonth
            )
            val syncedUn = UnitedNationsSystem.sanitizeUnState(savedState.unitedNations, synced)
            accumulatorSec = 0.0
            _dayProgress.value = 0f
            ticksSinceLastAutosave = 0L
            hasUnsavedChanges = false
            _gameState.value = savedState.copy(
                saveVersion = SimulationConfig.CURRENT_SAVE_VERSION,
                playerCountryId = validPlayer,
                selectedCountryId = validSelected,
                countries = synced,
                worldMarket = syncedWorld,
                diplomacy = syncedDiplomacy,
                unitedNations = syncedUn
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
            val nextWorld = if (current.worldMarket.commodities.any { it.globalSupply > 0.0 || it.globalDemand > 0.0 }) {
                TradeSystem.sanitizeWorldMarket(current.worldMarket, current.lastProcessedYearMonth)
            } else {
                TradeSystem.createInitialWorldMarket(merged, current.lastProcessedYearMonth)
            }
            val nextDiplomacy = DiplomacySystem.sanitizeDiplomacyState(
                raw = current.diplomacy,
                validCountryIds = merged.keys,
                fallbackYearMonth = current.lastProcessedYearMonth
            )
            val nextUn = UnitedNationsSystem.sanitizeUnState(current.unitedNations, merged)
            _gameState.value = current.copy(
                countries = merged,
                worldMarket = nextWorld,
                diplomacy = nextDiplomacy,
                unitedNations = nextUn
            )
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

    /**
     * Direct header control for iOS segmented speed bar: Pause / Play 1x / Play 2x.
     */
    fun setPlayMode(paused: Boolean, speed: SimSpeed? = null) {
        val current = _gameState.value
        val targetSpeed = speed ?: current.speed
        if (current.isPaused == paused && current.speed == targetSpeed) return
        val next = current.copy(isPaused = paused, speed = targetSpeed)
        _gameState.value = next
        if (paused && hasUnsavedChanges) {
            hasUnsavedChanges = false
            ticksSinceLastAutosave = 0L
            onAutosaveRequested(next)
        } else if (!paused) {
            lastMonotonicNanos = SystemClock.elapsedRealtimeNanos()
            hasUnsavedChanges = true
        }
    }

    fun markAllNotificationsRead() {
        synchronized(decisionLock) {
            val current = _gameState.value
            val updated = ActionNotificationSystem.markAllRead(current)
            if (updated !== current) {
                _gameState.value = updated
                hasUnsavedChanges = true
            }
        }
    }

    fun markNotificationRead(notificationId: String) {
        synchronized(decisionLock) {
            val current = _gameState.value
            val updated = ActionNotificationSystem.markRead(current, notificationId)
            if (updated !== current) {
                _gameState.value = updated
                hasUnsavedChanges = true
            }
        }
    }

    fun updatePresidentProfile(presidentName: String, presidentAvatarId: Int) {
        val nextState: GameState = synchronized(decisionLock) {
            val current = _gameState.value
            val cleanName = presidentName.trim().take(32)
            val safeAvatar = presidentAvatarId.coerceIn(1, 4)
            val playerId = current.playerCountryId
            val updatedCountries = if (playerId != null && current.countries.containsKey(playerId)) {
                val player = current.countries.getValue(playerId)
                val updatedGov = player.government.copy(
                    leaderName = cleanName.ifBlank { null }
                )
                current.countries + (playerId to player.copy(government = updatedGov))
            } else {
                current.countries
            }
            val next = current.copy(
                presidentName = cleanName,
                presidentAvatarId = safeAvatar,
                countries = updatedCountries
            )
            _gameState.value = next
            next
        }
        if (nextState.playerCountryId != null) {
            onAutosaveRequested(nextState)
        }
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
    fun assumeGovernment(
        countryId: String,
        presidentName: String = "",
        presidentAvatarId: Int = 1
    ) {
        val nextState: GameState = synchronized(decisionLock) {
            val current = _gameState.value
            if (!current.countries.containsKey(countryId)) return
            if (current.playerCountryId == countryId) return

            val cleanName = presidentName.trim().take(32)
            val safeAvatar = presidentAvatarId.coerceIn(1, 4)

            processedDecisionKeys.clear()
            accumulatorSec = 0.0
            ticksSinceLastAutosave = 0L
            hasUnsavedChanges = false

            val doc = latestDocument
            val baseCountries = if (doc != null) {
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
                    val freshTrade = TradeSystem.createFallbackTradeState(
                        countryId = id,
                        economy = reconciledEcon,
                        government = freshGov,
                        initialYearMonth = SimCalendarDate.INITIAL.yearMonthKey
                    )
                    val freshDev = NationalDevelopmentSystem.createInitialDevelopmentState(
                        countryId = id,
                        economy = reconciledEcon,
                        government = freshGov,
                        population = freshPop,
                        trade = freshTrade
                    )
                    rebuilt[id] = c.copy(
                        isPlayerCountry = isPlayer,
                        population = freshPop.totalPopulation,
                        economy = reconciledEcon,
                        government = freshGov,
                        populationState = freshPop,
                        trade = freshTrade,
                        development = freshDev
                    )
                }
                rebuilt
            }

            val freshCountries = if (cleanName.isNotBlank() && baseCountries.containsKey(countryId)) {
                val player = baseCountries.getValue(countryId)
                baseCountries + (countryId to player.copy(government = player.government.copy(leaderName = cleanName)))
            } else {
                baseCountries
            }

            val freshWorldMarket = TradeSystem.createInitialWorldMarket(freshCountries)
            val freshDiplomacy = DiplomacySystem.createInitialDiplomacyState()
            val freshUn = UnitedNationsSystem.createInitialUnState(freshCountries)
            val fresh = GameState(
                saveVersion = SimulationConfig.CURRENT_SAVE_VERSION,
                matchId = UUID.randomUUID().toString(),
                playerCountryId = countryId,
                selectedCountryId = countryId,
                presidentName = cleanName,
                presidentAvatarId = safeAvatar,
                calendar = SimCalendarDate.INITIAL,
                isPaused = true,
                speed = SimSpeed.X1,
                tickCount = 0L,
                lastProcessedYearMonth = SimCalendarDate.INITIAL.yearMonthKey,
                initialDataVersion = SimulationConfig.INITIAL_DATA_VERSION,
                countries = freshCountries,
                worldMarket = freshWorldMarket,
                diplomacy = freshDiplomacy,
                unitedNations = freshUn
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

            val syncedProfile = GranularTaxProfile.fromLegacyTaxRate(clamped, country.trade.tariffRate)
            val nextDev = country.development.copy(taxProfile = syncedProfile)
            val govMods = GovernmentSystem.computeEconomicModifiers(country.government)
            val devMods = NationalDevelopmentSystem.computeEngineModifiers(country.copy(development = nextDev), current)
            val modifiers = NationalDevelopmentSystem.combineEconomicModifiers(govMods, devMods)
            val previewRev = EconomySystem.previewMonthlyRevenue(country.economy, clamped, modifiers)
            val updatedEcon = country.economy.copy(
                taxRate = clamped,
                revenue = previewRev,
                budgetBalance = previewRev.total - country.economy.expenses.total
            )
            val updatedMap = LinkedHashMap(current.countries)
            updatedMap[playerId] = country.copy(economy = updatedEcon, development = nextDev)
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

                is PresidentialDecisionRequest.SetCommodityTradeStance -> {
                    val commodity = NationalResourceType.fromStableIdOrName(request.commodityId)
                        ?: return@synchronized PresidentialDecisionFeedback(
                            id = fbId,
                            success = false,
                            title = "Produto inválido",
                            message = "Identificador de commodity desconhecido."
                        )
                    val curMarket = playerCountry.trade.marketFor(commodity)
                    if (curMarket.stance == request.stance) {
                        return@synchronized PresidentialDecisionFeedback(
                            id = fbId,
                            success = false,
                            title = commodity.labelPt,
                            message = "Postura comercial já definida como ${request.stance.shortLabelPt}."
                        )
                    }

                    recordDecisionKey(request.decisionKey)
                    val nextMarkets = playerCountry.trade.markets.map { m ->
                        if (m.type == commodity) m.copy(stance = request.stance) else m
                    }
                    val nextTrade = playerCountry.trade.copy(markets = nextMarkets)
                    val updatedMap = LinkedHashMap(current.countries)
                    updatedMap[playerId] = playerCountry.copy(trade = nextTrade)
                    val next = current.copy(countries = updatedMap)
                    _gameState.value = next
                    hasUnsavedChanges = false
                    ticksSinceLastAutosave = 0L
                    stateToAutosave = next

                    val warning = if (request.stance == TradeStance.PRIORITIZE_EXPORT && commodity.isEssential) {
                        " Aviso: reserva essencial reduzida para 0,5 mês."
                    } else ""
                    PresidentialDecisionFeedback(
                        id = fbId,
                        success = true,
                        title = "Comércio · ${commodity.labelPt}",
                        message = "Postura alterada para ${request.stance.shortLabelPt}.$warning"
                    )
                }

                is PresidentialDecisionRequest.SetTradeTariffRate -> {
                    val clamped = if (request.tariffRate.isFinite()) {
                        request.tariffRate.coerceIn(TradeConfig.MIN_TARIFF_RATE, TradeConfig.MAX_TARIFF_RATE)
                    } else TradeConfig.DEFAULT_TARIFF_RATE
                    if (kotlin.math.abs(playerCountry.trade.tariffRate - clamped) < 0.0005) {
                        return@synchronized PresidentialDecisionFeedback(
                            id = fbId,
                            success = false,
                            title = "Tarifa comercial",
                            message = "A alíquota já está em ${EconomyConfig.formatPercent(clamped)}."
                        )
                    }

                    recordDecisionKey(request.decisionKey)
                    val nextTrade = playerCountry.trade.copy(tariffRate = clamped)
                    val updatedMap = LinkedHashMap(current.countries)
                    updatedMap[playerId] = playerCountry.copy(trade = nextTrade)
                    val next = current.copy(countries = updatedMap)
                    _gameState.value = next
                    hasUnsavedChanges = false
                    ticksSinceLastAutosave = 0L
                    stateToAutosave = next

                    PresidentialDecisionFeedback(
                        id = fbId,
                        success = true,
                        title = "Tarifa comercial atualizada",
                        message = "Nova alíquota de ${EconomyConfig.formatPercent(clamped)} aplicada às próximas importações."
                    )
                }

                is PresidentialDecisionRequest.BuildEmbassy -> {
                    val (nextState, rawFb) = DiplomacySystem.executeBuildEmbassy(current, playerId, request.targetCountryId)
                    if (rawFb.success) {
                        recordDecisionKey(request.decisionKey)
                        _gameState.value = nextState
                        hasUnsavedChanges = false
                        ticksSinceLastAutosave = 0L
                        stateToAutosave = nextState
                    }
                    rawFb.copy(id = fbId)
                }

                is PresidentialDecisionRequest.ImproveRelations -> {
                    val (nextState, rawFb) = DiplomacySystem.executeImproveRelations(current, playerId, request.targetCountryId, latestDocument)
                    if (rawFb.success) {
                        recordDecisionKey(request.decisionKey)
                        _gameState.value = nextState
                        hasUnsavedChanges = false
                        ticksSinceLastAutosave = 0L
                        stateToAutosave = nextState
                    }
                    rawFb.copy(id = fbId)
                }

                is PresidentialDecisionRequest.ReduceTension -> {
                    val (nextState, rawFb) = DiplomacySystem.executeReduceTension(current, playerId, request.targetCountryId, latestDocument)
                    if (rawFb.success) {
                        recordDecisionKey(request.decisionKey)
                        _gameState.value = nextState
                        hasUnsavedChanges = false
                        ticksSinceLastAutosave = 0L
                        stateToAutosave = nextState
                    }
                    rawFb.copy(id = fbId)
                }

                is PresidentialDecisionRequest.ProposeTreaty -> {
                    val (nextState, rawFb) = DiplomacySystem.executeProposeTreaty(current, playerId, request, latestDocument)
                    if (rawFb.success) {
                        recordDecisionKey(request.decisionKey)
                        _gameState.value = nextState
                        hasUnsavedChanges = false
                        ticksSinceLastAutosave = 0L
                        stateToAutosave = nextState
                    }
                    rawFb.copy(id = fbId)
                }

                is PresidentialDecisionRequest.RespondDiplomaticProposal -> {
                    val (nextState, rawFb) = DiplomacySystem.executeRespondProposal(current, playerId, request.proposalId, request.accept, latestDocument)
                    if (rawFb.success) {
                        recordDecisionKey(request.decisionKey)
                        _gameState.value = nextState
                        hasUnsavedChanges = false
                        ticksSinceLastAutosave = 0L
                        stateToAutosave = nextState
                    }
                    rawFb.copy(id = fbId)
                }

                is PresidentialDecisionRequest.CancelDiplomaticProposal -> {
                    val (nextState, rawFb) = DiplomacySystem.executeCancelProposal(current, playerId, request.proposalId)
                    if (rawFb.success) {
                        recordDecisionKey(request.decisionKey)
                        _gameState.value = nextState
                        hasUnsavedChanges = false
                        ticksSinceLastAutosave = 0L
                        stateToAutosave = nextState
                    }
                    rawFb.copy(id = fbId)
                }

                is PresidentialDecisionRequest.TerminateTreaty -> {
                    val (nextState, rawFb) = DiplomacySystem.executeTerminateTreaty(current, playerId, request.treatyId)
                    if (rawFb.success) {
                        recordDecisionKey(request.decisionKey)
                        _gameState.value = nextState
                        hasUnsavedChanges = false
                        ticksSinceLastAutosave = 0L
                        stateToAutosave = nextState
                    }
                    rawFb.copy(id = fbId)
                }

                is PresidentialDecisionRequest.SendSupport -> {
                    val (nextState, rawFb) = DiplomacySystem.executeSendSupport(current, playerId, request.targetCountryId, latestDocument)
                    if (rawFb.success) {
                        recordDecisionKey(request.decisionKey)
                        _gameState.value = nextState
                        hasUnsavedChanges = false
                        ticksSinceLastAutosave = 0L
                        stateToAutosave = nextState
                    }
                    rawFb.copy(id = fbId)
                }

                is PresidentialDecisionRequest.RequestAid -> {
                    val (nextState, rawFb) = DiplomacySystem.executeRequestAid(current, playerId, request.targetCountryId, latestDocument)
                    if (rawFb.success) {
                        recordDecisionKey(request.decisionKey)
                        _gameState.value = nextState
                        hasUnsavedChanges = false
                        ticksSinceLastAutosave = 0L
                        stateToAutosave = nextState
                    }
                    rawFb.copy(id = fbId)
                }

                is PresidentialDecisionRequest.BilateralFiscalAdjustment -> {
                    val (nextState, rawFb) = DiplomacySystem.executeBilateralFiscalAdjustment(current, playerId, request.targetCountryId, latestDocument)
                    if (rawFb.success) {
                        recordDecisionKey(request.decisionKey)
                        _gameState.value = nextState
                        hasUnsavedChanges = false
                        ticksSinceLastAutosave = 0L
                        stateToAutosave = nextState
                    }
                    rawFb.copy(id = fbId)
                }

                is PresidentialDecisionRequest.LaunchMilitaryAttack -> {
                    val (nextState, rawFb) = DiplomacySystem.executeLaunchMilitaryAttack(current, playerId, request.targetCountryId)
                    if (rawFb.success) {
                        recordDecisionKey(request.decisionKey)
                        _gameState.value = nextState
                        hasUnsavedChanges = false
                        ticksSinceLastAutosave = 0L
                        stateToAutosave = nextState
                    }
                    rawFb.copy(id = fbId)
                }

                is PresidentialDecisionRequest.SendSpies -> {
                    val (nextState, rawFb) = DiplomacySystem.executeSendSpies(current, playerId, request.targetCountryId)
                    if (rawFb.success) {
                        recordDecisionKey(request.decisionKey)
                        _gameState.value = nextState
                        hasUnsavedChanges = false
                        ticksSinceLastAutosave = 0L
                        stateToAutosave = nextState
                    }
                    rawFb.copy(id = fbId)
                }

                is PresidentialDecisionRequest.ToggleSanctions -> {
                    val (nextState, rawFb) = DiplomacySystem.executeToggleSanctions(current, playerId, request.targetCountryId)
                    if (rawFb.success) {
                        recordDecisionKey(request.decisionKey)
                        _gameState.value = nextState
                        hasUnsavedChanges = false
                        ticksSinceLastAutosave = 0L
                        stateToAutosave = nextState
                    }
                    rawFb.copy(id = fbId)
                }

                is PresidentialDecisionRequest.HireOrFireAssistant -> {
                    val (nextState, rawFb) = NationalDevelopmentSystem.executeHireOrFireAssistant(
                        current, playerId, request.assistantId, request.hire
                    )
                    if (rawFb.success) {
                        recordDecisionKey(request.decisionKey)
                        _gameState.value = nextState
                        hasUnsavedChanges = false
                        ticksSinceLastAutosave = 0L
                        stateToAutosave = nextState
                    }
                    rawFb.copy(id = fbId)
                }

                is PresidentialDecisionRequest.StartFactoryConstruction -> {
                    val (nextState, rawFb) = NationalDevelopmentSystem.executeStartFactoryConstruction(
                        current, playerId, request.factoryTypeId
                    )
                    if (rawFb.success) {
                        recordDecisionKey(request.decisionKey)
                        _gameState.value = nextState
                        hasUnsavedChanges = false
                        ticksSinceLastAutosave = 0L
                        stateToAutosave = nextState
                    }
                    rawFb.copy(id = fbId)
                }

                is PresidentialDecisionRequest.ToggleFactoryActive -> {
                    val (nextState, rawFb) = NationalDevelopmentSystem.executeToggleFactoryActive(
                        current, playerId, request.factoryTypeId
                    )
                    if (rawFb.success) {
                        recordDecisionKey(request.decisionKey)
                        _gameState.value = nextState
                        hasUnsavedChanges = false
                        ticksSinceLastAutosave = 0L
                        stateToAutosave = nextState
                    }
                    rawFb.copy(id = fbId)
                }

                is PresidentialDecisionRequest.StartPowerPlantConstruction -> {
                    val (nextState, rawFb) = NationalDevelopmentSystem.executeStartPowerPlantConstruction(
                        current, playerId, request.plantTypeId
                    )
                    if (rawFb.success) {
                        recordDecisionKey(request.decisionKey)
                        _gameState.value = nextState
                        hasUnsavedChanges = false
                        ticksSinceLastAutosave = 0L
                        stateToAutosave = nextState
                    }
                    rawFb.copy(id = fbId)
                }

                is PresidentialDecisionRequest.DecommissionPowerPlant -> {
                    val (nextState, rawFb) = NationalDevelopmentSystem.executeDecommissionPowerPlant(
                        current, playerId, request.plantTypeId
                    )
                    if (rawFb.success) {
                        recordDecisionKey(request.decisionKey)
                        _gameState.value = nextState
                        hasUnsavedChanges = false
                        ticksSinceLastAutosave = 0L
                        stateToAutosave = nextState
                    }
                    rawFb.copy(id = fbId)
                }

                is PresidentialDecisionRequest.StartInfrastructureUpgrade -> {
                    val (nextState, rawFb) = NationalDevelopmentSystem.executeStartInfrastructureUpgrade(
                        current, playerId, request.sectorId
                    )
                    if (rawFb.success) {
                        recordDecisionKey(request.decisionKey)
                        _gameState.value = nextState
                        hasUnsavedChanges = false
                        ticksSinceLastAutosave = 0L
                        stateToAutosave = nextState
                    }
                    rawFb.copy(id = fbId)
                }

                is PresidentialDecisionRequest.UpdateGranularTaxProfile -> {
                    val (nextState, rawFb) = NationalDevelopmentSystem.executeUpdateTaxProfile(
                        current, playerId, request.taxProfile
                    )
                    if (rawFb.success) {
                        recordDecisionKey(request.decisionKey)
                        _gameState.value = nextState
                        hasUnsavedChanges = false
                        ticksSinceLastAutosave = 0L
                        stateToAutosave = nextState
                    }
                    rawFb.copy(id = fbId)
                }

                is PresidentialDecisionRequest.ProposeUnResolution -> {
                    val (nextState, rawFb) = UnitedNationsSystem.executeProposeResolution(
                        current, playerId, request.resolutionTypeId, request.targetCountryId
                    )
                    if (rawFb.success) {
                        recordDecisionKey(request.decisionKey)
                        _gameState.value = nextState
                        hasUnsavedChanges = false
                        ticksSinceLastAutosave = 0L
                        stateToAutosave = nextState
                    }
                    rawFb.copy(id = fbId)
                }

                is PresidentialDecisionRequest.ContributeToUnFund -> {
                    val (nextState, rawFb) = UnitedNationsSystem.executeContributeToUnFund(current, playerId)
                    if (rawFb.success) {
                        recordDecisionKey(request.decisionKey)
                        _gameState.value = nextState
                        hasUnsavedChanges = false
                        ticksSinceLastAutosave = 0L
                        stateToAutosave = nextState
                    }
                    rawFb.copy(id = fbId)
                }

                is PresidentialDecisionRequest.RequestUnAid -> {
                    val (nextState, rawFb) = UnitedNationsSystem.executeRequestUnAid(current, playerId)
                    if (rawFb.success) {
                        recordDecisionKey(request.decisionKey)
                        _gameState.value = nextState
                        hasUnsavedChanges = false
                        ticksSinceLastAutosave = 0L
                        stateToAutosave = nextState
                    }
                    rawFb.copy(id = fbId)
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
            _dayProgress.value = (accumulatorSec / SimulationConfig.BASE_TICK_DURATION_SEC)
                .toFloat()
                .coerceIn(0f, 0.9999f)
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
                val syncedTrade = TradeSystem.sanitizeTradeState(
                    raw = if (prev.trade.continent.isBlank() && country.continent.isNotBlank()) {
                        val (lonDeg, latDeg) = com.example.geo.GeoMath.invert(
                            com.example.geo.GeoMath.DEFAULT_K,
                            com.example.geo.GeoMath.DEFAULT_DX,
                            com.example.geo.GeoMath.DEFAULT_DY,
                            country.labelX,
                            country.labelY
                        )
                        prev.trade.copy(
                            geoLat = if (latDeg.isFinite()) latDeg.toDouble().coerceIn(-89.0, 89.0) else country.lat.toDouble(),
                            geoLon = if (lonDeg.isFinite()) lonDeg.toDouble().coerceIn(-180.0, 180.0) else 0.0,
                            continent = country.continent
                        )
                    } else prev.trade,
                    economy = prev.economy,
                    government = syncedGov
                )
                val syncedDev = NationalDevelopmentSystem.sanitizeDevelopmentState(
                    raw = prev.development.takeIf { it.factories.isNotEmpty() && it.powerPlants.isNotEmpty() },
                    countryId = country.id,
                    economy = prev.economy,
                    government = syncedGov,
                    population = syncedPop,
                    trade = syncedTrade
                )
                map[country.id] = prev.copy(
                    displayName = country.name,
                    isPlayerCountry = isPlayer,
                    population = syncedPop.totalPopulation,
                    government = syncedGov,
                    populationState = syncedPop,
                    trade = syncedTrade,
                    development = syncedDev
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
                val initialTrade = TradeSystem.createInitialTradeState(
                    country = country,
                    economy = reconciledEcon,
                    government = initialGov
                )
                val initialDev = NationalDevelopmentSystem.createInitialDevelopmentState(
                    countryId = country.id,
                    economy = reconciledEcon,
                    government = initialGov,
                    population = initialPop,
                    trade = initialTrade
                )
                map[country.id] = CountrySimState(
                    countryId = country.id,
                    displayName = country.name,
                    isPlayerCountry = isPlayer,
                    population = initialPop.totalPopulation,
                    initialDataVersion = SimulationConfig.INITIAL_DATA_VERSION,
                    flags = flags,
                    economy = reconciledEcon,
                    government = initialGov,
                    populationState = initialPop,
                    trade = initialTrade,
                    development = initialDev
                )
            }
        }
        return map
    }
}
