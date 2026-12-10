package com.example.simulation

import com.example.geo.Country
import kotlin.math.abs
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToLong

/**
 * Stage 4 Population, Demographics & Society System registered on SimSystemPhase.POPULATION.
 *
 * Explicit monthly tick execution order in TickSystemRegistry:
 *   1) SimSystemPhase.ECONOMY (order 2):
 *      Computes monthly revenues, ministry-composed expenses, treasury, debt, inflation & GDP
 *      using GovernmentEconomicModifiers (Stage 3) and PopulationEconomicModifiers (Stage 4).
 *   2) SimSystemPhase.GOVERNMENT (order 3):
 *      Updates active policy durations, cooldowns, Approval & Stability (0..100)
 *      using PopulationGovernmentModifiers (Stage 4) within Stage 3 monthly bounds.
 *   3) SimSystemPhase.POPULATION (order 4):
 *      Updates births, deaths, gradual cohort aging (0-14, 15-64, 65+), optional global-conserving
 *      migration, labor force, employment/unemployment, social indices (Health, Education,
 *      Living Standard, Poverty), and compact monthly history.
 *
 * Executes strictly ONCE per calendar month transition (guarded by lastPopulationProcessedYearMonth),
 * pauses completely when simulation is paused, never runs per render frame, and never simulates
 * background device wall-clock time.
 */
class PopulationSystem(
    private val migrationEnabledByDefault: Boolean = PopulationConfig.DEFAULT_MIGRATION_ENABLED
) : SimTickSystem {

    override val phase: SimSystemPhase = SimSystemPhase.POPULATION
    override val systemId: String = "national_population_v1"

    override fun onTick(state: GameState, context: SimTickContext): GameState {
        val currentYm = context.currentDate.yearMonthKey
        if (!context.isNewMonth) return state

        val pendingIds = ArrayList<String>(state.countries.size)
        var anyMigrationActive = false
        for ((id, country) in state.countries) {
            if (country.populationState.lastPopulationProcessedYearMonth < currentYm) {
                pendingIds.add(id)
                if (country.populationState.migrationEnabled) {
                    anyMigrationActive = true
                }
            }
        }
        if (pendingIds.isEmpty()) return state

        val migrationBalances: Map<String, Long> = if (anyMigrationActive) {
            computeConservativeMigrationBalances(state.countries, pendingIds)
        } else {
            emptyMap()
        }

        val updatedCountries = LinkedHashMap<String, CountrySimState>(state.countries.size)
        for ((id, country) in state.countries) {
            if (country.populationState.lastPopulationProcessedYearMonth >= currentYm) {
                updatedCountries[id] = country
                continue
            }
            val migNet = migrationBalances[id] ?: 0L
            val devMods = NationalDevelopmentSystem.computeEngineModifiers(country, state)
            val nextPop = stepMonthlyCountryPopulation(
                country = country,
                yearMonth = currentYm,
                netMigration = migNet,
                developmentPopGrowthAnnualDelta = devMods.populationGrowthAnnualDelta
            )
            updatedCountries[id] = country.copy(
                population = nextPop.totalPopulation,
                populationState = nextPop
            )
        }

        return state.copy(countries = updatedCountries)
    }

    companion object {

        /**
         * Initializes deterministic Stage 4 PopulationState anchored to [country.id].
         * Reuses reliable Natural Earth POP_EST when available; countries without population data
         * receive a small, valid, explicitly tagged scenario fallback.
         */
        fun createInitialPopulation(
            country: Country,
            economy: EconomyState,
            initialYearMonth: Int = SimCalendarDate.INITIAL.yearMonthKey,
            migrationEnabled: Boolean = PopulationConfig.DEFAULT_MIGRATION_ENABLED
        ): PopulationState {
            val hash = stableHash(country.id)
            val hasRealPop = country.pop > 0L
            val initialTotal = when {
                hasRealPop -> country.pop
                country.id == "ATA" -> 4_500L // Seasonal scientific stations scenario fallback
                else -> (150_000L + (hash % 450_000L)).coerceAtLeast(25_000L)
            }
            val dataSource = if (hasRealPop) {
                PopulationConfig.DATA_SOURCE_NATURAL_EARTH
            } else {
                PopulationConfig.DATA_SOURCE_SCENARIO_FALLBACK
            }

            return buildInitialPopulationState(
                countryId = country.id,
                totalPopulation = initialTotal,
                economy = economy,
                latAbs = abs(country.lat).toDouble(),
                hash = hash,
                initialYearMonth = initialYearMonth,
                dataSource = dataSource,
                isFallback = !hasRealPop,
                migrationEnabled = migrationEnabled
            )
        }

        /**
         * Safe fallback initializer for save migration when a country is absent from the map doc.
         */
        fun createFallbackPopulation(
            countryId: String,
            existingPopulation: Long?,
            economy: EconomyState,
            initialYearMonth: Int
        ): PopulationState {
            val hash = stableHash(countryId)
            val hasPop = existingPopulation != null && existingPopulation > 0L
            val total = if (hasPop) existingPopulation!! else (250_000L + (hash % 500_000L))
            return buildInitialPopulationState(
                countryId = countryId,
                totalPopulation = total,
                economy = economy,
                latAbs = 25.0,
                hash = hash,
                initialYearMonth = initialYearMonth,
                dataSource = if (hasPop) PopulationConfig.DATA_SOURCE_NATURAL_EARTH else PopulationConfig.DATA_SOURCE_SCENARIO_FALLBACK,
                isFallback = !hasPop,
                migrationEnabled = PopulationConfig.DEFAULT_MIGRATION_ENABLED
            )
        }

        private fun buildInitialPopulationState(
            countryId: String,
            totalPopulation: Long,
            economy: EconomyState,
            latAbs: Double,
            hash: Int,
            initialYearMonth: Int,
            dataSource: String,
            isFallback: Boolean,
            migrationEnabled: Boolean
        ): PopulationState {
            val gdpPerCapitaThousands = computeGdpPerCapitaThousands(economy.gdp, totalPopulation)
            val devScore = (ln(1.0 + gdpPerCapitaThousands) / ln(1.0 + 75.0)).coerceIn(0.15, 0.96)

            // Age structure calibrated by scenario development tier (no abrupt extremes)
            val youngShare = (0.37 - devScore * 0.21 + ((hash % 7) - 3) * 0.008).coerceIn(0.12, 0.44)
            val elderlyShare = (0.04 + devScore * 0.16 + (((hash / 5) % 5) - 2) * 0.006).coerceIn(0.03, 0.26)
            val ageGroups = AgeGroupDistribution.fromShares(totalPopulation, youngShare, elderlyShare)

            // Initial gameplay social indices (clearly tagged as ORBE scenario parameters)
            val health = (46.0 + devScore * 40.0 + ((hash % 9) - 4) * 0.8)
                .coerceIn(PopulationConfig.INDEX_MIN, PopulationConfig.INDEX_MAX)
            val education = (44.0 + devScore * 42.0 + (((hash / 3) % 9) - 4) * 0.8)
                .coerceIn(PopulationConfig.INDEX_MIN, PopulationConfig.INDEX_MAX)

            val participation = (0.58 + devScore * 0.10 + ((hash % 7) - 3) * 0.008)
                .coerceIn(PopulationConfig.MIN_PARTICIPATION_RATE, PopulationConfig.MAX_PARTICIPATION_RATE)
            val laborForce = (ageGroups.age15to64.toDouble() * participation).roundToLong()
                .coerceIn(0L, ageGroups.age15to64)
            val initialUnemployment = (0.115 - devScore * 0.055 + ((hash % 7) - 3) * 0.006)
                .coerceIn(PopulationConfig.MIN_UNEMPLOYMENT_RATE, PopulationConfig.MAX_UNEMPLOYMENT_RATE)
            val unemployed = (laborForce.toDouble() * initialUnemployment).roundToLong().coerceIn(0L, laborForce)
            val employed = (laborForce - unemployed).coerceAtLeast(0L)
            val empRate = if (laborForce > 0L) employed.toDouble() / laborForce.toDouble() else 0.0
            val unempRate = if (laborForce > 0L) unemployed.toDouble() / laborForce.toDouble() else 0.0

            val livingStandard = computeTargetLivingStandard(
                gdpPerCapitaThousands = gdpPerCapitaThousands,
                employmentRate = empRate,
                inflationRate = economy.inflationRate,
                healthIndex = health,
                educationIndex = education
            )
            val poverty = computeTargetPovertyRate(
                livingStandard = livingStandard,
                unemploymentRate = unempRate,
                inflationRate = economy.inflationRate
            )

            // Initial representative monthly vital estimates (consistent with first-period display)
            val annualBirthRate = computeAnnualBirthRate(livingStandard, education, latAbs)
            val annualDeathRate = computeAnnualDeathRate(health, ageGroups.share65Plus)
            val initBirths = (ageGroups.age15to64.toDouble() * (annualBirthRate / 12.0) * 1.48).roundToLong().coerceAtLeast(0L)
            val initDeaths = (totalPopulation.toDouble() * (annualDeathRate / 12.0)).roundToLong().coerceAtLeast(0L)
            val growthAnnual = if (totalPopulation > 0L) {
                ((initBirths - initDeaths).toDouble() / totalPopulation.toDouble()) * 12.0
            } else 0.0

            val seedRecord = MonthlyPopulationRecord(
                yearMonth = initialYearMonth,
                totalPopulation = totalPopulation,
                births = initBirths,
                deaths = initDeaths,
                migrationBalance = 0L,
                unemploymentRate = unempRate,
                livingStandardIndex = livingStandard,
                povertyRate = poverty
            )

            return PopulationState(
                countryId = countryId,
                totalPopulation = totalPopulation,
                populationGrowthRate = growthAnnual.coerceIn(-0.04, 0.04),
                birthsPerPeriod = initBirths,
                deathsPerPeriod = initDeaths,
                ageGroups = ageGroups,
                laborParticipationRate = participation,
                laborForce = laborForce,
                employedPopulation = employed,
                unemployedPopulation = unemployed,
                employmentRate = empRate,
                unemploymentRate = unempRate,
                healthIndex = health,
                educationIndex = education,
                livingStandardIndex = livingStandard,
                povertyRate = poverty,
                migrationEnabled = migrationEnabled,
                migrationBalance = 0L,
                lastPopulationProcessedYearMonth = initialYearMonth,
                history = listOf(seedRecord),
                populationVersion = PopulationConfig.POPULATION_VERSION,
                dataSource = dataSource,
                isScenarioFallbackPopulation = isFallback
            )
        }

        /**
         * Bounded productivity modifier passed into Stage 2 EconomySystem.
         * Higher employment and education gently lift real GDP growth; high unemployment drags it.
         * Never duplicates GDP and never causes infinite growth.
         */
        fun computeEconomicModifiers(pop: PopulationState): PopulationEconomicModifiers {
            val safeUnemp = if (pop.unemploymentRate.isFinite()) {
                pop.unemploymentRate.coerceIn(0.0, 1.0)
            } else 0.07
            val safeEdu = if (pop.educationIndex.isFinite()) pop.educationIndex.coerceIn(0.0, 100.0) else 60.0
            val safeHealth = if (pop.healthIndex.isFinite()) pop.healthIndex.coerceIn(0.0, 100.0) else 60.0

            val employmentContrib = (0.075 - safeUnemp) * 0.036
            val humanCapitalContrib = ((safeEdu - 58.0) * 0.000055) + ((safeHealth - 58.0) * 0.000035)
            val delta = (employmentContrib + humanCapitalContrib).coerceIn(
                PopulationConfig.MIN_ECON_GROWTH_MODIFIER,
                PopulationConfig.MAX_ECON_GROWTH_MODIFIER
            )
            return PopulationEconomicModifiers(annualRealGrowthDelta = delta)
        }

        /**
         * Bounded social impact passed into Stage 3 GovernmentSystem (Approval & Stability).
         * Respects Stage 3's monthly hard caps and avoids abrupt political swings.
         */
        fun computeGovernmentModifiers(pop: PopulationState): PopulationGovernmentModifiers {
            val safeUnemp = if (pop.unemploymentRate.isFinite()) pop.unemploymentRate.coerceIn(0.0, 1.0) else 0.07
            val safeLiving = if (pop.livingStandardIndex.isFinite()) pop.livingStandardIndex.coerceIn(0.0, 100.0) else 55.0
            val safePoverty = if (pop.povertyRate.isFinite()) pop.povertyRate.coerceIn(0.0, 100.0) else 18.0

            val approvalTerm = (
                (0.075 - safeUnemp) * 4.5 +
                    (safeLiving - 55.0) * 0.012 -
                    max(0.0, safePoverty - 20.0) * 0.014
                ).coerceIn(-PopulationConfig.MAX_GOV_APPROVAL_MODIFIER, PopulationConfig.MAX_GOV_APPROVAL_MODIFIER)

            val stabilityTerm = (
                (0.085 - safeUnemp) * 3.8 +
                    (safeLiving - 50.0) * 0.009 -
                    max(0.0, safePoverty - 22.0) * 0.016
                ).coerceIn(-PopulationConfig.MAX_GOV_STABILITY_MODIFIER, PopulationConfig.MAX_GOV_STABILITY_MODIFIER)

            return PopulationGovernmentModifiers(
                monthlyApprovalDelta = approvalTerm,
                monthlyStabilityDelta = stabilityTerm
            )
        }

        /**
         * Conservative global-population-conserving migration calculation (used only when
         * migrationEnabled is active). Guarantee: sum of all returned balances == 0L.
         */
        fun computeConservativeMigrationBalances(
            countries: Map<String, CountrySimState>,
            eligibleIds: List<String>
        ): Map<String, Long> {
            val participating = eligibleIds.mapNotNull { id ->
                val c = countries[id]
                if (c != null && c.populationState.migrationEnabled && c.populationState.totalPopulation > 10_000L) {
                    c
                } else null
            }
            if (participating.size < 2) return emptyMap()

            val scores = HashMap<String, Double>(participating.size)
            var avgScore = 0.0
            for (c in participating) {
                val p = c.populationState
                val score = (p.livingStandardIndex * 0.45) +
                    (p.employmentRate * 100.0 * 0.30) +
                    (c.government.stability * 0.25)
                scores[c.countryId] = score
                avgScore += score
            }
            avgScore /= participating.size.toDouble()

            val rawOutflows = LinkedHashMap<String, Long>()
            val receiverWeights = LinkedHashMap<String, Double>()
            var totalOutflow = 0L
            var totalReceiverWeight = 0.0

            for (c in participating) {
                val score = scores[c.countryId] ?: avgScore
                val diff = score - avgScore
                if (diff < -2.0) {
                    val pushFactor = ((-diff - 2.0) / 50.0).coerceIn(0.0, 1.0)
                    val maxOut = (c.populationState.totalPopulation.toDouble() * PopulationConfig.MAX_MIGRATION_SHARE_PER_MONTH).roundToLong()
                    val out = (maxOut.toDouble() * pushFactor).roundToLong().coerceIn(0L, maxOut)
                    if (out > 0L) {
                        rawOutflows[c.countryId] = out
                        totalOutflow += out
                    }
                } else if (diff > 2.0) {
                    val weight = (diff - 2.0) * ln(1.0 + c.populationState.totalPopulation.toDouble() / 1_000_000.0).coerceAtLeast(0.5)
                    receiverWeights[c.countryId] = weight
                    totalReceiverWeight += weight
                }
            }

            if (totalOutflow <= 0L || totalReceiverWeight <= 1e-6 || receiverWeights.isEmpty()) {
                return emptyMap()
            }

            val result = LinkedHashMap<String, Long>(rawOutflows.size + receiverWeights.size)
            for ((id, out) in rawOutflows) {
                result[id] = -out
            }

            var distributed = 0L
            val receivers = receiverWeights.entries.toList()
            for (i in receivers.indices) {
                val (id, w) = receivers[i]
                val share = if (i == receivers.lastIndex) {
                    (totalOutflow - distributed).coerceAtLeast(0L)
                } else {
                    ((totalOutflow.toDouble() * (w / totalReceiverWeight)).roundToLong())
                        .coerceIn(0L, totalOutflow - distributed)
                }
                if (share > 0L) {
                    result[id] = share
                    distributed += share
                }
            }

            // Final exact conservation check: trim any residual mismatch from largest outflow if needed
            val residual = totalOutflow - distributed
            if (residual != 0L && rawOutflows.isNotEmpty()) {
                val firstSender = rawOutflows.keys.first()
                result[firstSender] = (result[firstSender] ?: 0L) + residual
            }

            return result
        }

        /**
         * Advances one country's demographic and social state by exactly ONE simulated month.
         */
        fun stepMonthlyCountryPopulation(
            country: CountrySimState,
            yearMonth: Int,
            netMigration: Long = 0L,
            developmentPopGrowthAnnualDelta: Double = 0.0
        ): PopulationState {
            val cur = country.populationState
            val econ = country.economy
            val gov = country.government

            val safePop = max(0L, cur.totalPopulation)
            val safeGroups = AgeGroupDistribution.reconcile(
                cur.ageGroups.age0to14,
                cur.ageGroups.age15to64,
                cur.ageGroups.age65Plus,
                safePop
            )

            // 1) Update Health & Education gradually using existing Stage 3 ministry priorities & active policies (ZERO double billing)
            val healthPrio = gov.ministryState(MinistryId.HEALTH)?.priority ?: MinistryPriority.NORMAL
            val eduPrio = gov.ministryState(MinistryId.EDUCATION)?.priority ?: MinistryPriority.NORMAL
            val econPrio = gov.ministryState(MinistryId.ECONOMY_FINANCE)?.priority ?: MinistryPriority.NORMAL
            val activeIds = gov.activePolicyIds

            val gdpPerCapitaThousands = computeGdpPerCapitaThousands(econ.gdp, max(1L, safePop))
            val econDevAnchor = (44.0 + (ln(1.0 + gdpPerCapitaThousands) / ln(1.0 + 75.0)).coerceIn(0.10, 0.98) * 44.0)

            val healthPolicyBonus = if ("policy_health_investment" in activeIds) 6.5 else 0.0
            val healthPrioBonus = (healthPrio.budgetMultiplier - 1.0) * 28.0
            val targetHealth = (econDevAnchor + healthPolicyBonus + healthPrioBonus)
                .coerceIn(PopulationConfig.INDEX_MIN, PopulationConfig.INDEX_MAX)
            val nextHealth = stepBounded(cur.healthIndex, targetHealth, 0.08, PopulationConfig.MAX_SOCIAL_INDEX_DELTA_PER_MONTH)
                .coerceIn(PopulationConfig.INDEX_MIN, PopulationConfig.INDEX_MAX)

            val eduPolicyBonus = if ("policy_education_program" in activeIds) 7.0 else 0.0
            val eduPrioBonus = (eduPrio.budgetMultiplier - 1.0) * 28.0
            val targetEducation = (econDevAnchor + eduPolicyBonus + eduPrioBonus)
                .coerceIn(PopulationConfig.INDEX_MIN, PopulationConfig.INDEX_MAX)
            val nextEducation = stepBounded(cur.educationIndex, targetEducation, 0.07, PopulationConfig.MAX_SOCIAL_INDEX_DELTA_PER_MONTH)
                .coerceIn(PopulationConfig.INDEX_MIN, PopulationConfig.INDEX_MAX)

            // 2) Monthly Births & Deaths (coupled with Sanitation, Social Assistants & UN Food/Water Fund)
            val safeDevPopDelta = if (developmentPopGrowthAnnualDelta.isFinite()) {
                developmentPopGrowthAnnualDelta.coerceIn(-0.008, 0.010)
            } else 0.0
            val annualBirthRate = (computeAnnualBirthRate(cur.livingStandardIndex, nextEducation, 25.0) + max(0.0, safeDevPopDelta * 0.65))
                .coerceIn(PopulationConfig.MIN_BIRTH_RATE_ANNUAL, PopulationConfig.MAX_BIRTH_RATE_ANNUAL)
            val annualDeathRate = (computeAnnualDeathRate(nextHealth, safeGroups.share65Plus) - max(0.0, safeDevPopDelta * 0.35))
                .coerceIn(PopulationConfig.MIN_DEATH_RATE_ANNUAL, PopulationConfig.MAX_DEATH_RATE_ANNUAL)

            val births = (safeGroups.age15to64.toDouble() * (annualBirthRate / 12.0) * 1.48)
                .roundToLong()
                .coerceAtLeast(0L)
            val deaths = (safePop.toDouble() * (annualDeathRate / 12.0))
                .roundToLong()
                .coerceIn(0L, safePop)

            val appliedMigration = if (cur.migrationEnabled) {
                netMigration.coerceAtLeast(-(safePop + births - deaths))
            } else {
                0L
            }
            val nextTotal = (safePop + births - deaths + appliedMigration).coerceAtLeast(0L)

            // 3) Simplified continuous monthly cohort aging (0-14 -> 15-64 -> 65+)
            //    Documented approximation: 1/(15*12) of 0-14 ages into 15-64 each month;
            //    1/(50*12) of 15-64 ages into 65+ each month. Deaths weighted 68% elderly, 27% working, 5% young.
            val agingYoungToWorking = (safeGroups.age0to14.toDouble() / (15.0 * 12.0)).roundToLong()
                .coerceIn(0L, safeGroups.age0to14)
            val agingWorkingToElderly = (safeGroups.age15to64.toDouble() / (50.0 * 12.0)).roundToLong()
                .coerceIn(0L, safeGroups.age15to64)

            val deathsElderly = min(safeGroups.age65Plus, (deaths * 0.68).roundToLong())
            val deathsWorking = min(safeGroups.age15to64, (deaths * 0.27).roundToLong())
            val deathsYoung = (deaths - deathsElderly - deathsWorking).coerceIn(0L, safeGroups.age0to14)

            val migYoung = (appliedMigration * 0.18).roundToLong()
            val migElderly = (appliedMigration * 0.08).roundToLong()
            val migWorking = appliedMigration - migYoung - migElderly

            val rawNextYoung = (safeGroups.age0to14 + births - agingYoungToWorking - deathsYoung + migYoung).coerceAtLeast(0L)
            val rawNextWorking = (safeGroups.age15to64 + agingYoungToWorking - agingWorkingToElderly - deathsWorking + migWorking).coerceAtLeast(0L)
            val rawNextElderly = (safeGroups.age65Plus + agingWorkingToElderly - deathsElderly + migElderly).coerceAtLeast(0L)
            val nextAgeGroups = AgeGroupDistribution.reconcile(rawNextYoung, rawNextWorking, rawNextElderly, nextTotal)

            // 4) Labor force, employment & unemployment (strictly relative to working-age labor force)
            val targetParticipation = (cur.laborParticipationRate + (nextEducation - 60.0) * 0.0001)
                .coerceIn(PopulationConfig.MIN_PARTICIPATION_RATE, PopulationConfig.MAX_PARTICIPATION_RATE)
            val nextLaborForce = (nextAgeGroups.age15to64.toDouble() * targetParticipation)
                .roundToLong()
                .coerceIn(0L, nextAgeGroups.age15to64)

            val growthGap = econ.economicGrowthRate - EconomyConfig.BASE_REAL_GROWTH_ANNUAL
            val empPolicyRelief =
                (if ("policy_employment_support" in activeIds) -0.018 else 0.0) +
                    (if ("policy_production_incentive" in activeIds) -0.009 else 0.0) +
                    (if ("policy_infra_maintenance" in activeIds) -0.006 else 0.0) +
                    (if ("policy_fiscal_containment" in activeIds) 0.008 else 0.0)
            val prioRelief = -(econPrio.budgetMultiplier - 1.0) * 0.025
            val structuralBaseUnemp = (0.108 - (nextEducation / 100.0) * 0.048)
            val targetUnempRate = (structuralBaseUnemp - growthGap * 0.85 + empPolicyRelief + prioRelief)
                .coerceIn(PopulationConfig.MIN_UNEMPLOYMENT_RATE, PopulationConfig.MAX_UNEMPLOYMENT_RATE)

            val prevUnemp = if (cur.unemploymentRate.isFinite()) {
                cur.unemploymentRate.coerceIn(PopulationConfig.MIN_UNEMPLOYMENT_RATE, PopulationConfig.MAX_UNEMPLOYMENT_RATE)
            } else targetUnempRate
            val nextUnempTarget = stepBounded(prevUnemp, targetUnempRate, 0.14, PopulationConfig.MAX_UNEMPLOYMENT_DELTA_PER_MONTH)
                .coerceIn(PopulationConfig.MIN_UNEMPLOYMENT_RATE, PopulationConfig.MAX_UNEMPLOYMENT_RATE)

            val nextUnemployed = (nextLaborForce.toDouble() * nextUnempTarget).roundToLong().coerceIn(0L, nextLaborForce)
            val nextEmployed = (nextLaborForce - nextUnemployed).coerceAtLeast(0L)
            val actualEmpRate = if (nextLaborForce > 0L) nextEmployed.toDouble() / nextLaborForce.toDouble() else 0.0
            val actualUnempRate = if (nextLaborForce > 0L) nextUnemployed.toDouble() / nextLaborForce.toDouble() else 0.0

            // 5) Living Standard (0..100) & Poverty Rate (0..100%) — non-circular, smooth, bounded
            val tradeSocial = TradeSystem.computeSocialModifiers(country.trade)
            val nextGdpPerCapitaThousands = computeGdpPerCapitaThousands(econ.gdp, max(1L, nextTotal))
            val targetLiving = (
                computeTargetLivingStandard(
                    gdpPerCapitaThousands = nextGdpPerCapitaThousands,
                    employmentRate = actualEmpRate,
                    inflationRate = econ.inflationRate,
                    healthIndex = nextHealth,
                    educationIndex = nextEducation
                ) + tradeSocial.livingStandardDelta
                ).coerceIn(PopulationConfig.INDEX_MIN, PopulationConfig.INDEX_MAX)
            val nextLiving = stepBounded(cur.livingStandardIndex, targetLiving, 0.10, PopulationConfig.MAX_SOCIAL_INDEX_DELTA_PER_MONTH)
                .coerceIn(PopulationConfig.INDEX_MIN, PopulationConfig.INDEX_MAX)

            val targetPoverty = (
                computeTargetPovertyRate(
                    livingStandard = nextLiving,
                    unemploymentRate = actualUnempRate,
                    inflationRate = econ.inflationRate
                ) + tradeSocial.povertyRateDelta
                ).coerceIn(PopulationConfig.INDEX_MIN, PopulationConfig.INDEX_MAX)
            val nextPoverty = stepBounded(cur.povertyRate, targetPoverty, 0.10, PopulationConfig.MAX_POVERTY_DELTA_PER_MONTH)
                .coerceIn(PopulationConfig.INDEX_MIN, PopulationConfig.INDEX_MAX)

            val annualizedGrowth = if (safePop > 0L) {
                (((nextTotal - safePop).toDouble() / safePop.toDouble()) * 12.0).coerceIn(-0.06, 0.06)
            } else 0.0

            val record = MonthlyPopulationRecord(
                yearMonth = yearMonth,
                totalPopulation = nextTotal,
                births = births,
                deaths = deaths,
                migrationBalance = appliedMigration,
                unemploymentRate = actualUnempRate,
                livingStandardIndex = nextLiving,
                povertyRate = nextPoverty
            )
            val trimmedHistory = if (cur.history.size >= PopulationConfig.MAX_HISTORY_MONTHS) {
                cur.history.drop(cur.history.size - PopulationConfig.MAX_HISTORY_MONTHS + 1) + record
            } else {
                cur.history + record
            }

            return cur.copy(
                totalPopulation = nextTotal,
                populationGrowthRate = annualizedGrowth,
                birthsPerPeriod = births,
                deathsPerPeriod = deaths,
                ageGroups = nextAgeGroups,
                laborParticipationRate = targetParticipation,
                laborForce = nextLaborForce,
                employedPopulation = nextEmployed,
                unemployedPopulation = nextUnemployed,
                employmentRate = actualEmpRate,
                unemploymentRate = actualUnempRate,
                healthIndex = nextHealth,
                educationIndex = nextEducation,
                livingStandardIndex = nextLiving,
                povertyRate = nextPoverty,
                migrationBalance = appliedMigration,
                lastPopulationProcessedYearMonth = yearMonth,
                history = trimmedHistory,
                populationVersion = PopulationConfig.POPULATION_VERSION
            )
        }

        /**
         * Defensive sanitizer ensuring any deserialized PopulationState upholds all invariants:
         * non-negative totals, exact age-group sum, labor force & employment bounds, and 0..100 indices.
         */
        fun sanitizePopulation(raw: PopulationState): PopulationState {
            val safeTotal = max(0L, raw.totalPopulation)
            val safeGroups = AgeGroupDistribution.reconcile(
                raw.ageGroups.age0to14,
                raw.ageGroups.age15to64,
                raw.ageGroups.age65Plus,
                safeTotal
            )
            val participation = if (raw.laborParticipationRate.isFinite()) {
                raw.laborParticipationRate.coerceIn(PopulationConfig.MIN_PARTICIPATION_RATE, PopulationConfig.MAX_PARTICIPATION_RATE)
            } else 0.62

            val safeLabor = raw.laborForce.coerceIn(0L, safeGroups.age15to64).let { lf ->
                if (lf == 0L && safeGroups.age15to64 > 0L) {
                    (safeGroups.age15to64.toDouble() * participation).roundToLong().coerceIn(0L, safeGroups.age15to64)
                } else lf
            }
            val safeEmployed = raw.employedPopulation.coerceIn(0L, safeLabor)
            val safeUnemployed = (safeLabor - safeEmployed).coerceAtLeast(0L)
            val empRate = if (safeLabor > 0L) safeEmployed.toDouble() / safeLabor.toDouble() else 0.0
            val unempRate = if (safeLabor > 0L) safeUnemployed.toDouble() / safeLabor.toDouble() else 0.0

            return raw.copy(
                totalPopulation = safeTotal,
                populationGrowthRate = if (raw.populationGrowthRate.isFinite()) raw.populationGrowthRate.coerceIn(-0.08, 0.08) else 0.0,
                birthsPerPeriod = max(0L, raw.birthsPerPeriod),
                deathsPerPeriod = max(0L, raw.deathsPerPeriod),
                ageGroups = safeGroups,
                laborParticipationRate = participation,
                laborForce = safeLabor,
                employedPopulation = safeEmployed,
                unemployedPopulation = safeUnemployed,
                employmentRate = empRate,
                unemploymentRate = unempRate,
                healthIndex = if (raw.healthIndex.isFinite()) raw.healthIndex.coerceIn(0.0, 100.0) else 55.0,
                educationIndex = if (raw.educationIndex.isFinite()) raw.educationIndex.coerceIn(0.0, 100.0) else 55.0,
                livingStandardIndex = if (raw.livingStandardIndex.isFinite()) raw.livingStandardIndex.coerceIn(0.0, 100.0) else 55.0,
                povertyRate = if (raw.povertyRate.isFinite()) raw.povertyRate.coerceIn(0.0, 100.0) else 20.0,
                migrationBalance = if (raw.migrationEnabled) raw.migrationBalance else 0L,
                history = raw.history.takeLast(PopulationConfig.MAX_HISTORY_MONTHS),
                populationVersion = PopulationConfig.POPULATION_VERSION
            )
        }

        private fun computeGdpPerCapitaThousands(annualGdpMillions: Double, population: Long): Double {
            val safeGdp = if (annualGdpMillions.isFinite() && annualGdpMillions > 0.0) annualGdpMillions else EconomyConfig.MIN_GDP_MILLIONS
            val popMillions = max(population.toDouble() / 1_000_000.0, 0.001)
            return (safeGdp / popMillions).coerceIn(0.2, 250.0)
        }

        private fun computeAnnualBirthRate(livingStandard: Double, education: Double, latAbs: Double): Double {
            val socioFactor = ((livingStandard * 0.55 + education * 0.45) / 100.0).coerceIn(0.0, 1.0)
            val latAdjustment = if (latAbs > 42.0) -0.002 else 0.0
            return (0.031 - socioFactor * 0.020 + latAdjustment)
                .coerceIn(PopulationConfig.MIN_BIRTH_RATE_ANNUAL, PopulationConfig.MAX_BIRTH_RATE_ANNUAL)
        }

        private fun computeAnnualDeathRate(healthIndex: Double, share65Plus: Double): Double {
            val healthFactor = (healthIndex / 100.0).coerceIn(0.0, 1.0)
            return (0.0135 - healthFactor * 0.0068 + share65Plus * 0.024)
                .coerceIn(PopulationConfig.MIN_DEATH_RATE_ANNUAL, PopulationConfig.MAX_DEATH_RATE_ANNUAL)
        }

        private fun computeTargetLivingStandard(
            gdpPerCapitaThousands: Double,
            employmentRate: Double,
            inflationRate: Double,
            healthIndex: Double,
            educationIndex: Double
        ): Double {
            val gdpScore = (ln(1.0 + gdpPerCapitaThousands) / ln(1.0 + 75.0)).coerceIn(0.0, 1.0) * 100.0
            val empScore = employmentRate.coerceIn(0.0, 1.0) * 100.0
            val inflationPenalty = max(0.0, inflationRate - EconomyConfig.TARGET_INFLATION_ANNUAL) * 85.0
            return (gdpScore * 0.34 + empScore * 0.20 + healthIndex * 0.23 + educationIndex * 0.23 - inflationPenalty)
                .coerceIn(PopulationConfig.INDEX_MIN, PopulationConfig.INDEX_MAX)
        }

        private fun computeTargetPovertyRate(
            livingStandard: Double,
            unemploymentRate: Double,
            inflationRate: Double
        ): Double {
            val baseFromLiving = (100.0 - livingStandard) * 0.54
            val unempBoost = unemploymentRate.coerceIn(0.0, 1.0) * 48.0
            val inflationBoost = max(0.0, inflationRate - 0.04) * 55.0
            return (baseFromLiving + unempBoost + inflationBoost - 4.0)
                .coerceIn(1.5, 85.0)
        }

        private fun stepBounded(current: Double, target: Double, blend: Double, maxDelta: Double): Double {
            val safeCur = if (current.isFinite()) current else target
            val delta = ((target - safeCur) * blend).coerceIn(-maxDelta, maxDelta)
            return safeCur + delta
        }

        private fun stableHash(id: String): Int {
            var h = 2166136261L
            for (ch in id) {
                h = (h xor ch.code.toLong()) * 16777619L
            }
            return abs((h and 0x7FFFFFFFL).toInt())
        }
    }
}
