package com.example.simulation

import com.example.geo.Country
import kotlin.math.abs
import kotlin.math.max

/**
 * Stage 3 National Government System registered on SimSystemPhase.GOVERNMENT.
 *
 * Runs strictly ONCE per calendar month transition (guarded by lastGovernmentProcessedYearMonth),
 * never per render frame, and completely pauses when simulation is paused.
 *
 * Responsibilities:
 * - Synthesizes pure GovernmentEconomicModifiers for Stage 2 EconomySystem (zero expense duplication).
 * - Advances active policy durations, expirations, and cooldowns deterministically.
 * - Updates bounded basic Approval (0..100) and Stability (0..100) gradually.
 * - Keeps foreign nations on a clearly marked lightweight scenario model (no strategic AI).
 */
class GovernmentSystem : SimTickSystem {

    override val phase: SimSystemPhase = SimSystemPhase.GOVERNMENT
    override val systemId: String = "national_government_v1"

    override fun onTick(state: GameState, context: SimTickContext): GameState {
        val currentYm = context.currentDate.yearMonthKey
        if (!context.isNewMonth) return state

        var anyChanged = false
        val updatedCountries = LinkedHashMap<String, CountrySimState>(state.countries.size)
        for ((id, country) in state.countries) {
            if (country.government.lastGovernmentProcessedYearMonth >= currentYm) {
                updatedCountries[id] = country
                continue
            }
            anyChanged = true
            updatedCountries[id] = stepMonthlyCountryGovernment(country, currentYm)
        }

        return if (anyChanged) state.copy(countries = updatedCountries) else state
    }

    companion object {

        /**
         * Creates a deterministic, scenario-based GovernmentState for any country.
         * Never fabricates real current officeholders (leaderName defaults to null).
         */
        fun createInitialGovernment(
            country: Country,
            economy: EconomyState,
            isPlayer: Boolean = false,
            initialYearMonth: Int = SimCalendarDate.INITIAL.yearMonthKey,
            population: PopulationState? = null
        ): GovernmentState {
            val hash = stableHash(country.id)
            val govType = scenarioGovernmentType(country.id, hash)
            val baseApproval = (54.0 + (hash % 15) - 4.0)
                .coerceIn(GovernmentConfig.APPROVAL_MIN, GovernmentConfig.APPROVAL_MAX)
            val baseStability = (60.0 + ((hash / 7) % 17) - 5.0)
                .coerceIn(GovernmentConfig.STABILITY_MIN, GovernmentConfig.STABILITY_MAX)

            val initialMinistries = MinistryId.entries.map { m ->
                MinistryState(
                    ministryId = m.stableId,
                    priority = MinistryPriority.NORMAL,
                    allocatedBudgetMonthly = 0.0
                )
            }

            val initialPolitical = PoliticalSystem.createInitialPoliticalState(
                countryId = country.id,
                baseApproval = baseApproval,
                baseStability = baseStability,
                economy = economy,
                population = population,
                initialYearMonth = initialYearMonth
            )

            val seed = GovernmentState(
                countryId = country.id,
                governmentType = govType,
                leaderTitle = govType.defaultLeaderTitlePt,
                leaderName = null,
                isSimplifiedScenario = !isPlayer,
                ministries = initialMinistries,
                activePolicies = emptyList(),
                approvalRating = initialPolitical.approvalRating,
                stability = initialPolitical.stability,
                political = initialPolitical,
                policyCooldowns = emptyMap(),
                flags = if (isPlayer) setOf("player_administered") else setOf("simplified_scenario"),
                lastGovernmentProcessedYearMonth = initialYearMonth,
                governmentVersion = GovernmentConfig.GOVERNMENT_VERSION,
                dataOrigin = GovernmentConfig.DATA_ORIGIN
            )

            return syncMinistryBudgets(seed, economy.gdp)
        }

        /**
         * Fallback government constructor used during save migration when a country ID is absent
         * from the current map document.
         */
        fun createFallbackGovernment(
            countryId: String,
            economy: EconomyState,
            isPlayer: Boolean,
            initialYearMonth: Int,
            population: PopulationState? = null
        ): GovernmentState {
            val hash = stableHash(countryId)
            val govType = scenarioGovernmentType(countryId, hash)
            val initialPolitical = PoliticalSystem.createInitialPoliticalState(
                countryId = countryId,
                baseApproval = 56.0,
                baseStability = 62.0,
                economy = economy,
                population = population,
                initialYearMonth = initialYearMonth
            )
            val seed = GovernmentState(
                countryId = countryId,
                governmentType = govType,
                leaderTitle = govType.defaultLeaderTitlePt,
                leaderName = null,
                isSimplifiedScenario = !isPlayer,
                ministries = MinistryId.entries.map { MinistryState(it.stableId, MinistryPriority.NORMAL, 0.0) },
                approvalRating = initialPolitical.approvalRating,
                stability = initialPolitical.stability,
                political = initialPolitical,
                flags = if (isPlayer) setOf("player_administered") else setOf("simplified_scenario"),
                lastGovernmentProcessedYearMonth = initialYearMonth
            )
            return syncMinistryBudgets(seed, economy.gdp)
        }

        /**
         * Synthesizes pure economic modifiers from the 9 ministries and active public policies.
         *
         * Zero-duplication invariant:
         * Each non-interest Stage 2 expense category is multiplied by the weighted sum of its
         * member ministries' priority multipliers (weights sum to 1.00 per category), plus any
         * policy cost reductions and recurring policy costs attributed to that category.
         */
        fun computeEconomicModifiers(gov: GovernmentState): GovernmentEconomicModifiers {
            val priorityByMinistry = gov.ministries.associate { it.ministryId to it.priority }

            fun categoryPriorityMultiplier(category: ExpenseCategory): Double {
                var weighted = 0.0
                for (m in MinistryId.entries) {
                    if (m.expenseCategory == category) {
                        val prio = priorityByMinistry[m.stableId] ?: MinistryPriority.NORMAL
                        weighted += m.baseCategoryWeight * prio.budgetMultiplier
                    }
                }
                return weighted.coerceIn(0.75, 1.30)
            }

            var growthDelta = 0.0
            var inflationDelta = 0.0
            var complianceDelta = 0.0
            var adminReduction = 0.0
            var otherReduction = 0.0
            var energyProdBonus = 0.0
            var allResProdBonus = 0.0
            val recurringByCategory = EnumMapLike.create()

            // Subtle, bounded ministry-priority structural effects (keeps every ministry functional)
            val eduPrio = priorityByMinistry[MinistryId.EDUCATION.stableId] ?: MinistryPriority.NORMAL
            val infraPrio = priorityByMinistry[MinistryId.INFRASTRUCTURE_TRANSPORT.stableId] ?: MinistryPriority.NORMAL
            val energyPrio = priorityByMinistry[MinistryId.ENERGY_ENVIRONMENT.stableId] ?: MinistryPriority.NORMAL
            val econPrio = priorityByMinistry[MinistryId.ECONOMY_FINANCE.stableId] ?: MinistryPriority.NORMAL

            growthDelta += (eduPrio.budgetMultiplier - 1.0) * 0.008
            growthDelta += (infraPrio.budgetMultiplier - 1.0) * 0.007
            energyProdBonus += (energyPrio.budgetMultiplier - 1.0) * 0.035
            complianceDelta += (econPrio.budgetMultiplier - 1.0) * 0.045

            // Active public policies
            for (active in gov.activePolicies) {
                val def = GovernmentCatalog.getById(active.policyId) ?: continue
                val intensity = active.intensity.coerceIn(0.5, 1.5)
                val fx = def.effects

                growthDelta += fx.annualRealGrowthDelta * intensity
                inflationDelta += fx.annualInflationDelta * intensity
                complianceDelta += fx.revenueComplianceDelta * intensity
                adminReduction += fx.adminExpenseReduction * intensity
                otherReduction += fx.otherExpenseReduction * intensity
                energyProdBonus += fx.energyProductionBonus * intensity
                allResProdBonus += fx.allResourcesProductionBonus * intensity

                val recurring = if (active.monthlyRecurringCost.isFinite() && active.monthlyRecurringCost > 0.0) {
                    active.monthlyRecurringCost * intensity
                } else {
                    0.0
                }
                if (recurring > 0.0) {
                    val cat = def.ministryId.expenseCategory
                    recurringByCategory[cat] = (recurringByCategory[cat] ?: 0.0) + recurring
                }
            }

            val clampedAdminReduction = adminReduction.coerceIn(0.0, GovernmentConfig.MAX_EXPENSE_REDUCTION_FRACTION)
            val clampedOtherReduction = otherReduction.coerceIn(0.0, GovernmentConfig.MAX_EXPENSE_REDUCTION_FRACTION)
            val polGovernance = PoliticalSystem.computeGovernanceModifiers(gov.political)

            return GovernmentEconomicModifiers(
                publicAdminMultiplier = (
                    categoryPriorityMultiplier(ExpenseCategory.PUBLIC_ADMINISTRATION) *
                        (1.0 - clampedAdminReduction) *
                        polGovernance.adminCostMultiplier
                    ).coerceIn(0.60, 1.45),
                basicServicesMultiplier = categoryPriorityMultiplier(ExpenseCategory.BASIC_SERVICES),
                infraMaintenanceMultiplier = categoryPriorityMultiplier(ExpenseCategory.INFRASTRUCTURE_MAINTENANCE),
                defenseMultiplier = categoryPriorityMultiplier(ExpenseCategory.DEFENSE_AGGREGATE),
                otherExpenseMultiplier = (categoryPriorityMultiplier(ExpenseCategory.OTHER) * (1.0 - clampedOtherReduction))
                    .coerceIn(0.65, 1.35),
                policyRecurringByCategory = recurringByCategory,
                annualRealGrowthDelta = growthDelta.coerceIn(
                    GovernmentConfig.MIN_POLICY_GROWTH_BONUS,
                    GovernmentConfig.MAX_POLICY_GROWTH_BONUS
                ),
                annualInflationDelta = inflationDelta.coerceIn(
                    GovernmentConfig.MIN_POLICY_INFLATION_DELTA,
                    GovernmentConfig.MAX_POLICY_INFLATION_DELTA
                ),
                revenueComplianceDelta = (complianceDelta + polGovernance.revenueComplianceDelta).coerceIn(-0.06, 0.075),
                energyProductionBonus = energyProdBonus.coerceIn(-0.02, 0.06),
                allResourcesProductionBonus = allResProdBonus.coerceIn(-0.015, 0.04)
            )
        }

        /**
         * Recomputes each ministry's auditable monthly budget in millions of OB$ so that
         * sum(all 9 ministries) == exact Stage 2 non-interest monthly expenses (zero duplication).
         */
        fun syncMinistryBudgets(gov: GovernmentState, annualGdp: Double): GovernmentState {
            val monthlyGdp = max(annualGdp, EconomyConfig.MIN_GDP_MILLIONS) / 12.0
            val priorityByMinistry = gov.ministries.associate { it.ministryId to it.priority }

            var adminReduction = 0.0
            var otherReduction = 0.0
            val recurringByMinistry = HashMap<String, Double>()

            for (active in gov.activePolicies) {
                val def = GovernmentCatalog.getById(active.policyId) ?: continue
                val intensity = active.intensity.coerceIn(0.5, 1.5)
                adminReduction += def.effects.adminExpenseReduction * intensity
                otherReduction += def.effects.otherExpenseReduction * intensity
                val cost = if (active.monthlyRecurringCost.isFinite() && active.monthlyRecurringCost > 0.0) {
                    active.monthlyRecurringCost * intensity
                } else {
                    0.0
                }
                recurringByMinistry[def.ministryId.stableId] =
                    (recurringByMinistry[def.ministryId.stableId] ?: 0.0) + cost
            }
            val polGovernance = PoliticalSystem.computeGovernanceModifiers(gov.political)
            val adminFactor = (1.0 - adminReduction.coerceIn(0.0, GovernmentConfig.MAX_EXPENSE_REDUCTION_FRACTION)) *
                polGovernance.adminCostMultiplier
            val otherFactor = 1.0 - otherReduction.coerceIn(0.0, GovernmentConfig.MAX_EXPENSE_REDUCTION_FRACTION)

            val updatedMinistries = MinistryId.entries.map { m ->
                val prio = priorityByMinistry[m.stableId] ?: MinistryPriority.NORMAL
                val categoryShare = when (m.expenseCategory) {
                    ExpenseCategory.PUBLIC_ADMINISTRATION -> EconomyConfig.EXPENSE_ADMIN_GDP_SHARE
                    ExpenseCategory.BASIC_SERVICES -> EconomyConfig.EXPENSE_SERVICES_GDP_SHARE
                    ExpenseCategory.INFRASTRUCTURE_MAINTENANCE -> EconomyConfig.EXPENSE_INFRA_MAINT_GDP_SHARE
                    ExpenseCategory.DEFENSE_AGGREGATE -> EconomyConfig.EXPENSE_DEFENSE_GDP_SHARE
                    ExpenseCategory.OTHER -> EconomyConfig.EXPENSE_OTHER_GDP_SHARE
                }
                val reductionFactor = when (m.expenseCategory) {
                    ExpenseCategory.PUBLIC_ADMINISTRATION -> adminFactor
                    ExpenseCategory.OTHER -> otherFactor
                    else -> 1.0
                }
                val baseBudget = monthlyGdp * categoryShare * m.baseCategoryWeight * prio.budgetMultiplier * reductionFactor
                val policyRecurring = recurringByMinistry[m.stableId] ?: 0.0
                val totalBudget = (baseBudget + policyRecurring).coerceAtLeast(0.0)
                MinistryState(
                    ministryId = m.stableId,
                    priority = prio,
                    allocatedBudgetMonthly = if (totalBudget.isFinite()) totalBudget else 0.0
                )
            }

            return gov.copy(ministries = updatedMinistries)
        }

        /**
         * Refreshes a country's ExpenseBreakdown and budgetBalance preview immediately after a
         * government decision (without modifying treasury, publicDebt, GDP, or monthly history).
         */
        fun reconcileEconomyPreview(economy: EconomyState, gov: GovernmentState): EconomyState {
            val modifiers = computeEconomicModifiers(gov)
            val updatedExpenses = EconomySystem.previewMonthlyExpenses(economy, modifiers)
            return economy.copy(
                expenses = updatedExpenses,
                budgetBalance = economy.revenue.total - updatedExpenses.total
            )
        }

        /**
         * Advances one country's government state by one simulated month:
         * - Advances policy durations, expirations, and cooldowns.
         * - Syncs ministry budgets cleanly.
         * Note: Popular approval, stability, trust, and legitimacy are updated strictly ONCE per month
         * by Stage 5 PoliticalSystem (SimSystemPhase.POLITICS) after PopulationSystem runs, avoiding
         * any duplicate calculation or stale social data.
         */
        fun stepMonthlyCountryGovernment(country: CountrySimState, yearMonth: Int): CountrySimState {
            val gov = country.government
            val econ = country.economy

            // 1) For simplified foreign scenario countries, mark processed & sync budgets only
            if (gov.isSimplifiedScenario && !country.isPlayerCountry) {
                val syncedForeign = syncMinistryBudgets(
                    gov.copy(lastGovernmentProcessedYearMonth = yearMonth),
                    econ.gdp
                )
                return country.copy(government = syncedForeign)
            }

            // 2) Advance cooldowns (decrement existing cooldowns first)
            val nextCooldowns = LinkedHashMap<String, Int>()
            for ((policyId, monthsLeft) in gov.policyCooldowns) {
                val next = monthsLeft - 1
                if (next > 0) nextCooldowns[policyId] = next
            }

            // 3) Decrement durations on active policies & expire finished ones into cooldown
            val survivingPolicies = ArrayList<ActivePolicyState>(gov.activePolicies.size)
            var anyExpired = false
            for (active in gov.activePolicies) {
                val def = GovernmentCatalog.getById(active.policyId) ?: continue
                val rem = active.remainingMonths
                if (rem == null) {
                    survivingPolicies.add(active)
                } else if (rem > 1) {
                    survivingPolicies.add(active.copy(remainingMonths = rem - 1))
                } else {
                    anyExpired = true
                    if (def.cooldownMonths > 0) {
                        nextCooldowns[def.policyId] = def.cooldownMonths
                    }
                }
            }

            val updatedGov = syncMinistryBudgets(
                gov.copy(
                    activePolicies = survivingPolicies,
                    policyCooldowns = nextCooldowns,
                    lastGovernmentProcessedYearMonth = yearMonth
                ),
                econ.gdp
            )

            val finalEcon = if (anyExpired) {
                reconcileEconomyPreview(econ, updatedGov)
            } else {
                econ
            }

            return country.copy(
                economy = finalEcon,
                government = updatedGov
            )
        }

        /**
         * Deterministic, bounded monthly Approval & Stability update (scale 0..100).
         *
         * Approval factors:
         * - Tax pressure vs EconomyConfig.NEUTRAL_TAX_RATE
         * - Excess inflation above target
         * - Economic growth momentum
         * - Health & Education ministry priorities
         * - Active public policies' monthlyApprovalDelta
         *
         * Stability factors:
         * - Public debt/GDP fiscal pressure & monthly deficit ratio
         * - High inflation drag
         * - Internal Security, Public Administration & Defense priorities
         * - Active public policies' monthlyStabilityDelta
         */
        fun computeNextApprovalAndStability(
            gov: GovernmentState,
            econ: EconomyState,
            popModifiers: PopulationGovernmentModifiers = PopulationGovernmentModifiers()
        ): Pair<Double, Double> {
            val safeApproval = if (gov.approvalRating.isFinite()) gov.approvalRating.coerceIn(0.0, 100.0) else 55.0
            val safeStability = if (gov.stability.isFinite()) gov.stability.coerceIn(0.0, 100.0) else 60.0

            val monthlyGdp = max(econ.gdp, EconomyConfig.MIN_GDP_MILLIONS) / 12.0
            val taxDiff = econ.taxRate - EconomyConfig.NEUTRAL_TAX_RATE
            val excessInflation = max(0.0, econ.inflationRate - EconomyConfig.TARGET_INFLATION_ANNUAL)
            val deficitRatio = max(0.0, -econ.budgetBalance) / monthlyGdp
            val excessDebt = max(0.0, econ.debtToGdpRatio - 0.80)

            // Priority contributions (gentle, bounded)
            val healthPrio = gov.ministryState(MinistryId.HEALTH)?.priority ?: MinistryPriority.NORMAL
            val eduPrio = gov.ministryState(MinistryId.EDUCATION)?.priority ?: MinistryPriority.NORMAL
            val secPrio = gov.ministryState(MinistryId.INTERNAL_SECURITY)?.priority ?: MinistryPriority.NORMAL
            val adminPrio = gov.ministryState(MinistryId.PUBLIC_ADMINISTRATION)?.priority ?: MinistryPriority.NORMAL

            var policyApproval = 0.0
            var policyStability = 0.0
            for (active in gov.activePolicies) {
                val def = GovernmentCatalog.getById(active.policyId) ?: continue
                val intensity = active.intensity.coerceIn(0.5, 1.5)
                policyApproval += def.effects.monthlyApprovalDelta * intensity
                policyStability += def.effects.monthlyStabilityDelta * intensity
            }

            // Approval delta
            val taxApprovalImpact = -taxDiff * 5.2
            val inflationApprovalImpact = -excessInflation * 16.0
            val growthApprovalImpact = (econ.economicGrowthRate - 0.015) * 14.0
            val ministryApprovalImpact = (healthPrio.budgetMultiplier - 1.0) * 1.8 + (eduPrio.budgetMultiplier - 1.0) * 1.1
            val approvalEquilibriumPull = (55.0 - safeApproval) * 0.025

            val rawApprovalDelta = taxApprovalImpact +
                inflationApprovalImpact +
                growthApprovalImpact +
                ministryApprovalImpact +
                policyApproval +
                popModifiers.monthlyApprovalDelta +
                approvalEquilibriumPull

            val boundedApprovalDelta = rawApprovalDelta.coerceIn(
                -GovernmentConfig.MAX_APPROVAL_DELTA_PER_MONTH,
                GovernmentConfig.MAX_APPROVAL_DELTA_PER_MONTH
            )

            // Stability delta
            val fiscalStabilityImpact = -deficitRatio * 4.5 - excessDebt * 1.6
            val inflationStabilityImpact = -excessInflation * 12.0
            val approvalFeedback = ((safeApproval - 45.0) / 100.0) * 0.85
            val ministryStabilityImpact = (secPrio.budgetMultiplier - 1.0) * 2.2 + (adminPrio.budgetMultiplier - 1.0) * 1.2
            val stabilityEquilibriumPull = (62.0 - safeStability) * 0.02

            val rawStabilityDelta = fiscalStabilityImpact +
                inflationStabilityImpact +
                approvalFeedback +
                ministryStabilityImpact +
                policyStability +
                popModifiers.monthlyStabilityDelta +
                stabilityEquilibriumPull

            val boundedStabilityDelta = rawStabilityDelta.coerceIn(
                -GovernmentConfig.MAX_STABILITY_DELTA_PER_MONTH,
                GovernmentConfig.MAX_STABILITY_DELTA_PER_MONTH
            )

            val nextApproval = (safeApproval + boundedApprovalDelta)
                .coerceIn(GovernmentConfig.APPROVAL_MIN, GovernmentConfig.APPROVAL_MAX)
            val nextStability = (safeStability + boundedStabilityDelta)
                .coerceIn(GovernmentConfig.STABILITY_MIN, GovernmentConfig.STABILITY_MAX)

            return nextApproval to nextStability
        }

        /**
         * Ensures a deserialized GovernmentState always contains all 9 ministries with valid IDs,
         * sanitized active policies (known IDs, positive costs), valid cooldowns, and 0..100 bounds.
         */
        fun sanitizeGovernment(
            raw: GovernmentState,
            economy: EconomyState,
            isPlayer: Boolean
        ): GovernmentState {
            val priorityById = HashMap<String, MinistryPriority>(MinistryId.entries.size)
            for (m in raw.ministries) {
                val validId = MinistryId.fromStableId(m.ministryId) ?: continue
                priorityById[validId.stableId] = m.priority
            }
            val completeMinistries = MinistryId.entries.map { id ->
                MinistryState(
                    ministryId = id.stableId,
                    priority = priorityById[id.stableId] ?: MinistryPriority.NORMAL,
                    allocatedBudgetMonthly = 0.0
                )
            }

            val seenPolicies = HashSet<String>()
            val validPolicies = ArrayList<ActivePolicyState>()
            for (p in raw.activePolicies) {
                val def = GovernmentCatalog.getById(p.policyId) ?: continue
                if (!seenPolicies.add(def.policyId)) continue
                val rem = if (def.durationMonths == null) {
                    null
                } else {
                    (p.remainingMonths ?: def.durationMonths).coerceIn(1, def.durationMonths)
                }
                val safeCost = if (p.monthlyRecurringCost.isFinite() && p.monthlyRecurringCost >= 0.0) {
                    p.monthlyRecurringCost
                } else {
                    GovernmentCatalog.quoteCosts(def, economy).monthlyRecurringCost
                }
                validPolicies.add(
                    ActivePolicyState(
                        policyId = def.policyId,
                        ministryId = def.ministryId.stableId,
                        startedYearMonth = p.startedYearMonth,
                        remainingMonths = rem,
                        monthlyRecurringCost = safeCost,
                        intensity = if (p.intensity.isFinite()) p.intensity.coerceIn(0.5, 1.5) else 1.0
                    )
                )
            }

            val validCooldowns = LinkedHashMap<String, Int>()
            for ((pid, months) in raw.policyCooldowns) {
                if (GovernmentCatalog.getById(pid) != null && months > 0 && pid !in seenPolicies) {
                    validCooldowns[pid] = months.coerceAtMost(24)
                }
            }

            val safeApproval = if (raw.approvalRating.isFinite()) {
                raw.approvalRating.coerceIn(GovernmentConfig.APPROVAL_MIN, GovernmentConfig.APPROVAL_MAX)
            } else 55.0
            val safeStability = if (raw.stability.isFinite()) {
                raw.stability.coerceIn(GovernmentConfig.STABILITY_MIN, GovernmentConfig.STABILITY_MAX)
            } else 60.0
            val cleanPolitical = PoliticalSystem.sanitizePolitical(
                raw = raw.political.copy(
                    countryId = raw.countryId,
                    approvalRating = safeApproval,
                    stability = safeStability
                ),
                fallbackApproval = safeApproval,
                fallbackStability = safeStability
            )

            val sanitized = raw.copy(
                leaderTitle = raw.leaderTitle.ifBlank { raw.governmentType.defaultLeaderTitlePt },
                isSimplifiedScenario = !isPlayer,
                ministries = completeMinistries,
                activePolicies = validPolicies,
                policyCooldowns = validCooldowns,
                approvalRating = cleanPolitical.approvalRating,
                stability = cleanPolitical.stability,
                political = cleanPolitical,
                governmentVersion = GovernmentConfig.GOVERNMENT_VERSION
            )

            return syncMinistryBudgets(sanitized, economy.gdp)
        }

        private fun scenarioGovernmentType(countryId: String, hash: Int): GovernmentType = when (countryId) {
            "BRA", "USA", "MEX", "ARG", "COL", "NGA", "RUS" -> GovernmentType.FEDERAL_REPUBLIC
            "GBR", "JPN", "ESP", "SWE", "NOR", "CAN", "AUS", "NZL", "THA", "NLD", "BEL", "DNK" -> GovernmentType.CONSTITUTIONAL_MONARCHY
            "DEU", "IND", "ITA", "POL", "PRT", "GRC", "FIN", "IRL", "AUT" -> GovernmentType.PARLIAMENTARY_REPUBLIC
            "FRA", "KOR", "CHL", "PER", "TUR", "ZAF", "EGY", "IDN", "PHL" -> GovernmentType.PRESIDENTIAL_REPUBLIC
            else -> GovernmentType.entries[hash % GovernmentType.entries.size]
        }

        private fun stableHash(id: String): Int {
            var h = 2166136261L
            for (ch in id) {
                h = (h xor ch.code.toLong()) * 16777619L
            }
            return abs((h and 0x7FFFFFFFL).toInt())
        }
    }

    private object EnumMapLike {
        fun create(): MutableMap<ExpenseCategory, Double> = java.util.EnumMap(ExpenseCategory::class.java)
    }
}
