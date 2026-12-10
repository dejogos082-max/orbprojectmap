package com.example.simulation

import kotlin.math.abs
import kotlin.math.max

/**
 * Stage 5 Political System (Popular Approval, Social Groups, Government Trust,
 * Institutional Legitimacy & Institutional Stability) registered on SimSystemPhase.POLITICS.
 *
 * Official monthly execution sequence in TickSystemRegistry:
 *   1) SimSystemPhase.ECONOMY (order 2):
 *      Computes monthly revenues, expenses (incorporating bounded political governance
 *      modifiers via GovernmentSystem), treasury, debt, inflation & GDP.
 *   2) SimSystemPhase.GOVERNMENT (order 3):
 *      Advances active policy durations, expirations, cooldowns & syncs ministry budgets.
 *   3) SimSystemPhase.POPULATION (order 4):
 *      Advances births, deaths, cohorts, labor force, employment, unemployment, health,
 *      education, living standard & poverty.
 *   4) SimSystemPhase.POLITICS (order 5):
 *      Reads the freshly updated Economy + Government + Population states ONCE per month
 *      (guarded by lastPoliticalProcessedYearMonth), updates the 3 social groups, general
 *      approval, trust, institutional legitimacy, stability (distinct from approval),
 *      recent calculated factors, trends, and compact history — syncing GovernmentState
 *      as the single source of truth with zero duplication.
 */
class PoliticalSystem : SimTickSystem {

    override val phase: SimSystemPhase = SimSystemPhase.POLITICS
    override val systemId: String = "national_politics_v1"

    override fun onTick(state: GameState, context: SimTickContext): GameState {
        val currentYm = context.currentDate.yearMonthKey
        if (!context.isNewMonth) return state

        var anyChanged = false
        val updatedCountries = LinkedHashMap<String, CountrySimState>(state.countries.size)
        for ((id, country) in state.countries) {
            if (country.government.political.lastPoliticalProcessedYearMonth >= currentYm) {
                updatedCountries[id] = country
                continue
            }
            anyChanged = true
            val devMods = NationalDevelopmentSystem.computeEngineModifiers(country, state)
            val nextPolitical = stepMonthlyCountryPolitics(country, currentYm, state.diplomacy, devMods)
            val syncedGov = GovernmentSystem.syncMinistryBudgets(
                country.government.copy(
                    approvalRating = nextPolitical.approvalRating,
                    stability = nextPolitical.stability,
                    political = nextPolitical
                ),
                country.economy.gdp
            )
            // Keep projected next-month expenses coherent with updated governance efficiency
            val reconciledEcon = GovernmentSystem.reconcileEconomyPreview(country.economy, syncedGov)
            updatedCountries[id] = country.copy(
                economy = reconciledEcon,
                government = syncedGov
            )
        }

        return if (anyChanged) state.copy(countries = updatedCountries) else state
    }

    companion object {

        /**
         * Creates deterministic initial PoliticalState derived coherently from existing
         * Stage 2 Economy, Stage 3 Government, and Stage 4 Population scenario data.
         * Never fabricates real-world political facts; explicitly tagged as scenario parameters.
         */
        fun createInitialPoliticalState(
            countryId: String,
            baseApproval: Double,
            baseStability: Double,
            economy: EconomyState,
            population: PopulationState?,
            initialYearMonth: Int = SimCalendarDate.INITIAL.yearMonthKey
        ): PoliticalState {
            val safeApp = sanitizeIndex(baseApproval, 56.0)
            val safeStab = sanitizeIndex(baseStability, 62.0)

            val unemp = population?.unemploymentRate?.takeIf { it.isFinite() } ?: 0.075
            val living = population?.livingStandardIndex?.takeIf { it.isFinite() } ?: 58.0
            val taxDiff = (economy.taxRate - EconomyConfig.NEUTRAL_TAX_RATE).coerceIn(-0.20, 0.25)
            val growthDiff = (economy.economicGrowthRate - EconomyConfig.BASE_REAL_GROWTH_ANNUAL).coerceIn(-0.04, 0.04)

            // Calibrate 3 social groups around baseApproval with centered, headroom-scaled offsets
            // so weightedApproval ALWAYS matches safeApp across the entire [0.0, 100.0] domain.
            val rawWOff = ((0.075 - unemp) * 55.0 + (living - 58.0) * 0.14).coerceIn(-10.0, 10.0)
            val rawMOff = (-taxDiff * 24.0 + (living - 58.0) * 0.12).coerceIn(-10.0, 10.0)
            val rawPOff = (-taxDiff * 42.0 + growthDiff * 140.0).coerceIn(-10.0, 10.0)
            val weightedOff = rawWOff * PoliticalConfig.WEIGHT_WORKERS +
                rawMOff * PoliticalConfig.WEIGHT_MIDDLE_CLASS +
                rawPOff * PoliticalConfig.WEIGHT_PRODUCTIVE_SECTOR
            var cw = rawWOff - weightedOff
            var cm = rawMOff - weightedOff
            var cp = rawPOff - weightedOff
            val maxAbsOff = maxOf(abs(cw), abs(cm), abs(cp))
            val headroom = minOf(safeApp - PoliticalConfig.INDEX_MIN, PoliticalConfig.INDEX_MAX - safeApp)
            if (maxAbsOff > headroom && maxAbsOff > 1e-9) {
                val scale = (headroom / maxAbsOff).coerceIn(0.0, 1.0)
                cw *= scale
                cm *= scale
                cp *= scale
            }
            val groups = SocialGroupApprovals(
                workers = (safeApp + cw).coerceIn(PoliticalConfig.INDEX_MIN, PoliticalConfig.INDEX_MAX),
                middleClass = (safeApp + cm).coerceIn(PoliticalConfig.INDEX_MIN, PoliticalConfig.INDEX_MAX),
                productiveSector = (safeApp + cp).coerceIn(PoliticalConfig.INDEX_MIN, PoliticalConfig.INDEX_MAX)
            )
            val calibratedApproval = groups.weightedApproval

            val initTrust = (calibratedApproval * 0.55 + safeStab * 0.45)
                .coerceIn(PoliticalConfig.INDEX_MIN, PoliticalConfig.INDEX_MAX)
            val initLegitimacy = (safeStab * 0.72 + initTrust * 0.28 + 3.0)
                .coerceIn(PoliticalConfig.INDEX_MIN, PoliticalConfig.INDEX_MAX)

            val seedHistory = listOf(
                PoliticalHistoryEntry(
                    yearMonth = initialYearMonth,
                    approval = calibratedApproval,
                    stability = safeStab,
                    trust = initTrust,
                    legitimacy = initLegitimacy,
                    approvalDelta = 0.0,
                    stabilityDelta = 0.0,
                    primaryCausePt = "Início do cenário ORBE",
                    primaryCauseImpact = 0.0
                )
            )

            return PoliticalState(
                countryId = countryId,
                approvalRating = calibratedApproval,
                stability = safeStab,
                governmentTrust = initTrust,
                institutionalLegitimacy = initLegitimacy,
                groupApprovals = groups,
                trends = PoliticalTrends(),
                recentFactors = emptyList(),
                history = seedHistory,
                lastPoliticalProcessedYearMonth = initialYearMonth,
                politicalVersion = PoliticalConfig.POLITICAL_VERSION,
                dataOrigin = PoliticalConfig.DATA_ORIGIN
            )
        }

        /**
         * Computes bounded, documented governance consequences from current PoliticalState.
         *
         * - Neutral band [48..72]: 1.00x upfront cost, 1.00x admin overhead, 0% compliance delta.
         * - Weak governance (<48): up to 1.25x upfront policy cost, +8% admin overhead, -2.5% compliance.
         * - Strong governance (>72): down to 0.92x upfront policy cost, -5% admin overhead, +1.5% compliance.
         */
        fun computeGovernanceModifiers(political: PoliticalState): PoliticalGovernanceModifiers {
            val app = sanitizeIndex(political.approvalRating, 56.0)
            val stab = sanitizeIndex(political.stability, 62.0)
            val trust = sanitizeIndex(political.governmentTrust, 57.0)

            // Policy friction reflects both political capital (approval) and institutional steadiness (stability)
            val policyGovernanceScore = app * 0.55 + stab * 0.45
            val upfrontMult = when {
                policyGovernanceScore < PoliticalConfig.GOVERNANCE_NEUTRAL_LOW -> {
                    val t = ((PoliticalConfig.GOVERNANCE_NEUTRAL_LOW - policyGovernanceScore) / PoliticalConfig.GOVERNANCE_NEUTRAL_LOW)
                        .coerceIn(0.0, 1.0)
                    1.0 + t * (PoliticalConfig.MAX_POLICY_UPFRONT_MULTIPLIER - 1.0)
                }
                policyGovernanceScore > PoliticalConfig.GOVERNANCE_NEUTRAL_HIGH -> {
                    val t = ((policyGovernanceScore - PoliticalConfig.GOVERNANCE_NEUTRAL_HIGH) / (100.0 - PoliticalConfig.GOVERNANCE_NEUTRAL_HIGH))
                        .coerceIn(0.0, 1.0)
                    1.0 - t * (1.0 - PoliticalConfig.MIN_POLICY_UPFRONT_MULTIPLIER)
                }
                else -> 1.0
            }.coerceIn(PoliticalConfig.MIN_POLICY_UPFRONT_MULTIPLIER, PoliticalConfig.MAX_POLICY_UPFRONT_MULTIPLIER)

            // Administrative efficiency reflects institutional stability & trust (distinct from raw popularity)
            val adminGovernanceScore = stab * 0.60 + trust * 0.40
            val adminCostMult = when {
                adminGovernanceScore < PoliticalConfig.GOVERNANCE_NEUTRAL_LOW -> {
                    val t = ((PoliticalConfig.GOVERNANCE_NEUTRAL_LOW - adminGovernanceScore) / PoliticalConfig.GOVERNANCE_NEUTRAL_LOW)
                        .coerceIn(0.0, 1.0)
                    1.0 + t * (PoliticalConfig.MAX_ADMIN_COST_MULTIPLIER - 1.0)
                }
                adminGovernanceScore > PoliticalConfig.GOVERNANCE_NEUTRAL_HIGH -> {
                    val t = ((adminGovernanceScore - PoliticalConfig.GOVERNANCE_NEUTRAL_HIGH) / (100.0 - PoliticalConfig.GOVERNANCE_NEUTRAL_HIGH))
                        .coerceIn(0.0, 1.0)
                    1.0 - t * (1.0 - PoliticalConfig.MIN_ADMIN_COST_MULTIPLIER)
                }
                else -> 1.0
            }.coerceIn(PoliticalConfig.MIN_ADMIN_COST_MULTIPLIER, PoliticalConfig.MAX_ADMIN_COST_MULTIPLIER)

            val complianceDelta = when {
                adminGovernanceScore < PoliticalConfig.GOVERNANCE_NEUTRAL_LOW -> {
                    val t = ((PoliticalConfig.GOVERNANCE_NEUTRAL_LOW - adminGovernanceScore) / PoliticalConfig.GOVERNANCE_NEUTRAL_LOW)
                        .coerceIn(0.0, 1.0)
                    t * PoliticalConfig.MIN_REVENUE_COMPLIANCE_DELTA
                }
                adminGovernanceScore > PoliticalConfig.GOVERNANCE_NEUTRAL_HIGH -> {
                    val t = ((adminGovernanceScore - PoliticalConfig.GOVERNANCE_NEUTRAL_HIGH) / (100.0 - PoliticalConfig.GOVERNANCE_NEUTRAL_HIGH))
                        .coerceIn(0.0, 1.0)
                    t * PoliticalConfig.MAX_REVENUE_COMPLIANCE_DELTA
                }
                else -> 0.0
            }.coerceIn(PoliticalConfig.MIN_REVENUE_COMPLIANCE_DELTA, PoliticalConfig.MAX_REVENUE_COMPLIANCE_DELTA)

            val label = when {
                policyGovernanceScore < 34.0 || adminGovernanceScore < 34.0 -> "Pressionada"
                policyGovernanceScore < PoliticalConfig.GOVERNANCE_NEUTRAL_LOW ||
                    adminGovernanceScore < PoliticalConfig.GOVERNANCE_NEUTRAL_LOW -> "Desgastada"
                policyGovernanceScore > PoliticalConfig.GOVERNANCE_NEUTRAL_HIGH &&
                    adminGovernanceScore > PoliticalConfig.GOVERNANCE_NEUTRAL_HIGH -> "Forte"
                else -> "Equilibrada"
            }

            return PoliticalGovernanceModifiers(
                policyUpfrontCostMultiplier = upfrontMult,
                adminCostMultiplier = adminCostMult,
                revenueComplianceDelta = complianceDelta,
                statusLabelPt = label
            )
        }

        /**
         * Deterministic, bounded single-month update of the entire political state for one country.
         * Reads real values from EconomyState, GovernmentState, and PopulationState without
         * double-counting overlapping metrics.
         */
        fun stepMonthlyCountryPolitics(
            country: CountrySimState,
            yearMonth: Int,
            diplomacy: DiplomacyWorldState = DiplomacyWorldState(),
            devModifiers: NationalEngineModifiers = NationalEngineModifiers()
        ): PoliticalState {
            val gov = country.government
            val econ = country.economy
            val pop = country.populationState
            val cur = sanitizePolitical(gov.political, gov.approvalRating, gov.stability)

            val monthlyGdp = max(econ.gdp, EconomyConfig.MIN_GDP_MILLIONS) / 12.0
            val taxDiff = (econ.taxRate - EconomyConfig.NEUTRAL_TAX_RATE).coerceIn(-0.20, 0.30)
            val excessInflation = max(0.0, econ.inflationRate - EconomyConfig.TARGET_INFLATION_ANNUAL)
            val lowInflationBonus = if (econ.inflationRate in 0.012..0.036) 0.14 else 0.0
            val growthDiff = (econ.economicGrowthRate - 0.016).coerceIn(-0.05, 0.05)
            val deficitRatio = max(0.0, -econ.budgetBalance) / monthlyGdp
            val surplusRatio = max(0.0, econ.budgetBalance) / monthlyGdp
            val excessDebt = max(0.0, econ.debtToGdpRatio - 0.78)

            // Safe Stage 4 population/social inputs (handles incomplete/fallback territories safely)
            val unemp = if (pop.unemploymentRate.isFinite()) pop.unemploymentRate.coerceIn(0.0, 1.0) else 0.075
            val health = sanitizeIndex(pop.healthIndex, 58.0)
            val education = sanitizeIndex(pop.educationIndex, 58.0)
            val living = sanitizeIndex(pop.livingStandardIndex, 58.0)
            val poverty = sanitizeIndex(pop.povertyRate, 20.0)

            // Stage 3 ministry priorities
            val healthPrio = gov.ministryState(MinistryId.HEALTH)?.priority ?: MinistryPriority.NORMAL
            val eduPrio = gov.ministryState(MinistryId.EDUCATION)?.priority ?: MinistryPriority.NORMAL
            val secPrio = gov.ministryState(MinistryId.INTERNAL_SECURITY)?.priority ?: MinistryPriority.NORMAL
            val adminPrio = gov.ministryState(MinistryId.PUBLIC_ADMINISTRATION)?.priority ?: MinistryPriority.NORMAL
            val infraPrio = gov.ministryState(MinistryId.INFRASTRUCTURE_TRANSPORT)?.priority ?: MinistryPriority.NORMAL
            val energyPrio = gov.ministryState(MinistryId.ENERGY_ENVIRONMENT)?.priority ?: MinistryPriority.NORMAL

            // Stage 3 active policies decomposed cleanly by affected groups & stability
            var policyWorkers = 0.0
            var policyMiddle = 0.0
            var policyProductive = 0.0
            var policyStability = 0.0
            var topPolicyLabel: String? = null
            var topPolicyAbs = 0.0
            var topPolicySigned = 0.0

            for (active in gov.activePolicies) {
                val def = GovernmentCatalog.getById(active.policyId) ?: continue
                val intensity = active.intensity.coerceIn(0.5, 1.5)
                val baseApp = def.effects.monthlyApprovalDelta * intensity
                val baseStab = def.effects.monthlyStabilityDelta * intensity
                policyStability += baseStab

                val (wMult, mMult, pMult) = when (def.policyId) {
                    "policy_employment_support" -> Triple(1.35, 0.85, 0.50)
                    "policy_health_investment" -> Triple(1.25, 1.00, 0.45)
                    "policy_education_program" -> Triple(0.95, 1.25, 0.75)
                    "policy_production_incentive" -> Triple(0.60, 0.85, 1.65)
                    "policy_infra_maintenance" -> Triple(0.70, 0.90, 1.45)
                    "policy_energy_expansion" -> Triple(0.65, 0.95, 1.45)
                    "policy_admin_efficiency" -> Triple(0.55, 1.15, 1.25)
                    "policy_fiscal_containment" -> Triple(1.30, 0.95, -0.45) // austerity hurts workers, slightly reassures investors
                    else -> Triple(1.0, 1.0, 1.0)
                }
                val wEff = baseApp * wMult
                val mEff = baseApp * mMult
                val pEff = baseApp * pMult
                policyWorkers += wEff
                policyMiddle += mEff
                policyProductive += pEff

                val weightedEff = wEff * PoliticalConfig.WEIGHT_WORKERS +
                    mEff * PoliticalConfig.WEIGHT_MIDDLE_CLASS +
                    pEff * PoliticalConfig.WEIGHT_PRODUCTIVE_SECTOR
                if (abs(weightedEff) > topPolicyAbs) {
                    topPolicyAbs = abs(weightedEff)
                    topPolicySigned = weightedEff
                    topPolicyLabel = def.namePt
                }
            }

            // ---- 1) 3 SOCIAL GROUPS (transparent, non-duplicative factor contributions) ----

            // Factor A: Inflation & cost of living (hits Workers & Middle Class hardest)
            val inflWorkers = -excessInflation * 18.5 + lowInflationBonus
            val inflMiddle = -excessInflation * 15.5 + lowInflationBonus
            val inflProd = -excessInflation * 9.0 + lowInflationBonus * 0.5

            // Factor B: Employment & unemployment (strongest on Workers, moderate on Middle Class)
            val empWorkers = (0.078 - unemp) * 9.5
            val empMiddle = (0.075 - unemp) * 4.5
            val empProd = (0.070 - unemp) * 1.6

            // Factor C: Economic growth (strongest on Productive Sector & Middle Class)
            val growthWorkers = growthDiff * 9.0
            val growthMiddle = growthDiff * 13.0
            val growthProd = growthDiff * 24.0

            // Factor D: Tax burden (strongest on Productive Sector & Middle Class, lighter on Workers)
            val taxWorkers = -taxDiff * 3.0
            val taxMiddle = -taxDiff * 5.8
            val taxProd = -taxDiff * 9.5

            // Factor E: Public services (Health & Education quality + ministry priorities)
            val servicesScore = ((health - 56.0) * 0.011 + (education - 56.0) * 0.010)
            val prioServices = (healthPrio.budgetMultiplier - 1.0) * 2.0 + (eduPrio.budgetMultiplier - 1.0) * 1.3
            val prioProdInfra = (infraPrio.budgetMultiplier - 1.0) * 1.8 + (energyPrio.budgetMultiplier - 1.0) * 1.2
            val servWorkers = servicesScore + prioServices
            val servMiddle = servicesScore * 0.95 + prioServices * 0.9
            val servProd = (education - 56.0) * 0.006 + prioProdInfra

            // Factor F: Living standard & poverty (non-redundant with raw health/edu via direct poverty/living gap)
            val livWorkers = (living - 56.0) * 0.010 - max(0.0, poverty - 18.0) * 0.018
            val livMiddle = (living - 56.0) * 0.012 - max(0.0, poverty - 22.0) * 0.008
            val livProd = 0.0

            // Factor G: Fiscal discipline / debt signal + Stage 6 trade competitiveness (non-duplicative)
            val tradePol = TradeSystem.computePoliticalModifiers(country.trade, econ.gdp)
            val fiscalProd = -deficitRatio * 3.8 - excessDebt * 1.6 + minOf(surplusRatio * 1.5, 0.25) +
                tradePol.productiveCompetitivenessDelta

            // Gentle mean-reversion damping prevents runaway saturation at 0 or 100
            val dampWorkers = (55.0 - cur.groupApprovals.workers) * 0.026
            val dampMiddle = (56.0 - cur.groupApprovals.middleClass) * 0.026
            val dampProd = (57.0 - cur.groupApprovals.productiveSector) * 0.026

            val diploPol = DiplomacySystem.computePoliticalModifiers(diplomacy, country.countryId)
            val rawWorkersDelta = (
                inflWorkers + empWorkers + growthWorkers + taxWorkers + servWorkers + livWorkers +
                    tradePol.supplySecurityDelta + devModifiers.monthlyApprovalDelta + policyWorkers + dampWorkers
                ).coerceIn(-PoliticalConfig.MAX_GROUP_DELTA_PER_MONTH, PoliticalConfig.MAX_GROUP_DELTA_PER_MONTH)
            val rawMiddleDelta = (
                inflMiddle + empMiddle + growthMiddle + taxMiddle + servMiddle + livMiddle +
                    tradePol.supplySecurityDelta * 0.5 + diploPol.approvalDelta + devModifiers.monthlyApprovalDelta + policyMiddle + dampMiddle
                ).coerceIn(-PoliticalConfig.MAX_GROUP_DELTA_PER_MONTH, PoliticalConfig.MAX_GROUP_DELTA_PER_MONTH)
            val rawProdDelta = (
                inflProd + empProd + growthProd + taxProd + servProd + fiscalProd +
                    devModifiers.monthlyApprovalDelta * 0.85 + policyProductive + dampProd
                ).coerceIn(-PoliticalConfig.MAX_GROUP_DELTA_PER_MONTH, PoliticalConfig.MAX_GROUP_DELTA_PER_MONTH)

            val nextWorkers = (cur.groupApprovals.workers + rawWorkersDelta).coerceIn(0.0, 100.0)
            val nextMiddle = (cur.groupApprovals.middleClass + rawMiddleDelta).coerceIn(0.0, 100.0)
            val nextProd = (cur.groupApprovals.productiveSector + rawProdDelta).coerceIn(0.0, 100.0)

            val nextGroups = SocialGroupApprovals(
                workers = nextWorkers,
                middleClass = nextMiddle,
                productiveSector = nextProd
            )
            val rawNextApproval = nextGroups.weightedApproval
            val approvalDelta = (rawNextApproval - cur.approvalRating)
                .coerceIn(-PoliticalConfig.MAX_APPROVAL_DELTA_PER_MONTH, PoliticalConfig.MAX_APPROVAL_DELTA_PER_MONTH)
            val nextApproval = (cur.approvalRating + approvalDelta)
                .coerceIn(PoliticalConfig.INDEX_MIN, PoliticalConfig.INDEX_MAX)

            // ---- 2) GOVERNMENT TRUST (credibility: slower than approval, tied to inflation, fiscal soundness & admin) ----
            val trustApprovalPull = (nextApproval - cur.governmentTrust) * 0.065
            val trustInflationImpact = -excessInflation * 11.0 + lowInflationBonus * 0.7
            val trustFiscalImpact = -deficitRatio * 3.0 - excessDebt * 1.15 + minOf(surplusRatio * 1.2, 0.20)
            val trustAdminImpact = (adminPrio.budgetMultiplier - 1.0) * 1.4 +
                (if ("policy_admin_efficiency" in gov.activePolicyIds) 0.35 else 0.0)
            val trustDamp = (57.0 - cur.governmentTrust) * 0.015

            val rawTrustDelta = (
                trustApprovalPull + trustInflationImpact + trustFiscalImpact + trustAdminImpact + trustDamp
                ).coerceIn(-PoliticalConfig.MAX_TRUST_DELTA_PER_MONTH, PoliticalConfig.MAX_TRUST_DELTA_PER_MONTH)
            val nextTrust = (cur.governmentTrust + rawTrustDelta)
                .coerceIn(PoliticalConfig.INDEX_MIN, PoliticalConfig.INDEX_MAX)
            val actualTrustDelta = nextTrust - cur.governmentTrust

            // ---- 3) INSTITUTIONAL LEGITIMACY (slowest structural anchor) ----
            val legitTrustPull = (nextTrust - cur.institutionalLegitimacy) * 0.032
            val legitStabilityPull = (cur.stability - cur.institutionalLegitimacy) * 0.028
            val legitCapacityImpact = (adminPrio.budgetMultiplier - 1.0) * 0.9 + (secPrio.budgetMultiplier - 1.0) * 0.7
            val legitSocialStrain = -max(0.0, poverty - 28.0) * 0.014 - max(0.0, excessInflation - 0.04) * 5.0
            val legitDamp = (64.0 - cur.institutionalLegitimacy) * 0.012

            val rawLegitDelta = (
                legitTrustPull + legitStabilityPull + legitCapacityImpact + legitSocialStrain + legitDamp
                ).coerceIn(-PoliticalConfig.MAX_LEGITIMACY_DELTA_PER_MONTH, PoliticalConfig.MAX_LEGITIMACY_DELTA_PER_MONTH)
            val nextLegitimacy = (cur.institutionalLegitimacy + rawLegitDelta)
                .coerceIn(PoliticalConfig.INDEX_MIN, PoliticalConfig.INDEX_MAX)
            val actualLegitDelta = nextLegitimacy - cur.institutionalLegitimacy

            // ---- 4) INSTITUTIONAL STABILITY (explicitly distinct from popular approval) ----
            val stabFiscalImpact = -deficitRatio * 4.2 - excessDebt * 1.7 + minOf(surplusRatio * 1.0, 0.18)
            val stabInflationTension = -max(0.0, econ.inflationRate - 0.045) * 13.0
            val stabSocialTension = -max(0.0, unemp - 0.105) * 6.5 - max(0.0, poverty - 25.0) * 0.016
            val stabInstitutionalAnchor = (nextLegitimacy - cur.stability) * 0.040 + (nextTrust - cur.stability) * 0.030
            // Moderate damped feedback from popular approval so approval & stability stay distinct
            val stabApprovalFeedback = ((nextApproval - 46.0) / 100.0) * 0.65
            val stabMinistryImpact = (secPrio.budgetMultiplier - 1.0) * 2.1 + (adminPrio.budgetMultiplier - 1.0) * 1.1
            val stabDamp = (62.0 - cur.stability) * 0.016

            val rawStabilityDelta = (
                stabFiscalImpact +
                    stabInflationTension +
                    stabSocialTension +
                    stabInstitutionalAnchor +
                    stabApprovalFeedback +
                    stabMinistryImpact +
                    policyStability +
                    diploPol.stabilityDelta +
                    devModifiers.monthlyStabilityDelta +
                    stabDamp
                ).coerceIn(-PoliticalConfig.MAX_STABILITY_DELTA_PER_MONTH, PoliticalConfig.MAX_STABILITY_DELTA_PER_MONTH)
            val nextStability = (cur.stability + rawStabilityDelta)
                .coerceIn(PoliticalConfig.INDEX_MIN, PoliticalConfig.INDEX_MAX)
            val actualStabilityDelta = nextStability - cur.stability

            // ---- 5) REAL CALCULATED EXPLANATORY FACTORS (zero invented copy) ----
            val wInfl = inflWorkers * PoliticalConfig.WEIGHT_WORKERS + inflMiddle * PoliticalConfig.WEIGHT_MIDDLE_CLASS + inflProd * PoliticalConfig.WEIGHT_PRODUCTIVE_SECTOR
            val wEmp = empWorkers * PoliticalConfig.WEIGHT_WORKERS + empMiddle * PoliticalConfig.WEIGHT_MIDDLE_CLASS + empProd * PoliticalConfig.WEIGHT_PRODUCTIVE_SECTOR
            val wGrowth = growthWorkers * PoliticalConfig.WEIGHT_WORKERS + growthMiddle * PoliticalConfig.WEIGHT_MIDDLE_CLASS + growthProd * PoliticalConfig.WEIGHT_PRODUCTIVE_SECTOR
            val wTax = taxWorkers * PoliticalConfig.WEIGHT_WORKERS + taxMiddle * PoliticalConfig.WEIGHT_MIDDLE_CLASS + taxProd * PoliticalConfig.WEIGHT_PRODUCTIVE_SECTOR
            val wServ = servWorkers * PoliticalConfig.WEIGHT_WORKERS + servMiddle * PoliticalConfig.WEIGHT_MIDDLE_CLASS + servProd * PoliticalConfig.WEIGHT_PRODUCTIVE_SECTOR
            val wLiv = livWorkers * PoliticalConfig.WEIGHT_WORKERS + livMiddle * PoliticalConfig.WEIGHT_MIDDLE_CLASS
            val wPolicy = policyWorkers * PoliticalConfig.WEIGHT_WORKERS + policyMiddle * PoliticalConfig.WEIGHT_MIDDLE_CLASS + policyProductive * PoliticalConfig.WEIGHT_PRODUCTIVE_SECTOR

            val candidates = ArrayList<PoliticalFactorImpact>(10).apply {
                add(
                    PoliticalFactorImpact(
                        factorKey = "inflation",
                        labelPt = if (wInfl < 0.0) "Inflação e custo de vida" else "Inflação sob controle",
                        target = PoliticalMetricTarget.APPROVAL,
                        impact = wInfl,
                        yearMonth = yearMonth
                    )
                )
                add(
                    PoliticalFactorImpact(
                        factorKey = "employment",
                        labelPt = if (wEmp < 0.0) "Desemprego elevado" else "Mercado de trabalho favorável",
                        target = PoliticalMetricTarget.APPROVAL,
                        impact = wEmp,
                        yearMonth = yearMonth
                    )
                )
                add(
                    PoliticalFactorImpact(
                        factorKey = "growth",
                        labelPt = if (wGrowth >= 0.0) "Crescimento econômico" else "Desaceleração do PIB",
                        target = PoliticalMetricTarget.APPROVAL,
                        impact = wGrowth,
                        yearMonth = yearMonth
                    )
                )
                add(
                    PoliticalFactorImpact(
                        factorKey = "taxes",
                        labelPt = if (wTax < 0.0) "Carga tributária elevada" else "Alívio tributário",
                        target = PoliticalMetricTarget.APPROVAL,
                        impact = wTax,
                        yearMonth = yearMonth
                    )
                )
                add(
                    PoliticalFactorImpact(
                        factorKey = "services",
                        labelPt = if (wServ >= 0.0) "Saúde e educação públicas" else "Pressão nos serviços públicos",
                        target = PoliticalMetricTarget.APPROVAL,
                        impact = wServ,
                        yearMonth = yearMonth
                    )
                )
                add(
                    PoliticalFactorImpact(
                        factorKey = "living_poverty",
                        labelPt = if (wLiv >= 0.0) "Padrão de vida" else "Pobreza e poder de compra",
                        target = PoliticalMetricTarget.APPROVAL,
                        impact = wLiv,
                        yearMonth = yearMonth
                    )
                )
                if (abs(wPolicy) >= PoliticalConfig.MIN_VISIBLE_FACTOR_ABS) {
                    val polLabel = if (gov.activePolicies.size == 1 && topPolicyLabel != null) {
                        topPolicyLabel
                    } else if (wPolicy >= 0.0) {
                        "Políticas públicas ativas"
                    } else {
                        "Desgaste de medidas fiscais"
                    }
                    add(
                        PoliticalFactorImpact(
                            factorKey = "policies",
                            labelPt = polLabel,
                            target = PoliticalMetricTarget.APPROVAL,
                            impact = wPolicy,
                            yearMonth = yearMonth
                        )
                    )
                }
                add(
                    PoliticalFactorImpact(
                        factorKey = "fiscal_stability",
                        labelPt = if (stabFiscalImpact < 0.0) "Pressão fiscal e dívida pública" else "Equilíbrio fiscal",
                        target = PoliticalMetricTarget.STABILITY,
                        impact = stabFiscalImpact,
                        yearMonth = yearMonth
                    )
                )
                if (abs(stabMinistryImpact + policyStability) >= PoliticalConfig.MIN_VISIBLE_FACTOR_ABS) {
                    val instImpact = stabMinistryImpact + policyStability
                    add(
                        PoliticalFactorImpact(
                            factorKey = "institutional_capacity",
                            labelPt = if (instImpact >= 0.0) "Capacidade institucional e segurança" else "Redução na gestão e segurança",
                            target = PoliticalMetricTarget.STABILITY,
                            impact = instImpact,
                            yearMonth = yearMonth
                        )
                    )
                }
                if (abs(stabSocialTension) >= PoliticalConfig.MIN_VISIBLE_FACTOR_ABS) {
                    add(
                        PoliticalFactorImpact(
                            factorKey = "social_tension",
                            labelPt = "Tensão social (emprego e pobreza)",
                            target = PoliticalMetricTarget.STABILITY,
                            impact = stabSocialTension,
                            yearMonth = yearMonth
                        )
                    )
                }
                if (tradePol.factorLabelPt != null && abs(tradePol.factorImpact) >= PoliticalConfig.MIN_VISIBLE_FACTOR_ABS) {
                    add(
                        PoliticalFactorImpact(
                            factorKey = "trade_market",
                            labelPt = tradePol.factorLabelPt,
                            target = PoliticalMetricTarget.APPROVAL,
                            impact = tradePol.factorImpact,
                            yearMonth = yearMonth
                        )
                    )
                }
                if (diploPol.factorLabelPt != null && abs(diploPol.factorImpact) >= PoliticalConfig.MIN_VISIBLE_FACTOR_ABS) {
                    add(
                        PoliticalFactorImpact(
                            factorKey = "diplomacy_relations",
                            labelPt = diploPol.factorLabelPt,
                            target = PoliticalMetricTarget.APPROVAL,
                            impact = diploPol.factorImpact,
                            yearMonth = yearMonth
                        )
                    )
                }
                if (devModifiers.primaryFactorLabelPt != null && abs(devModifiers.primaryFactorImpact) >= PoliticalConfig.MIN_VISIBLE_FACTOR_ABS) {
                    add(
                        PoliticalFactorImpact(
                            factorKey = "national_development",
                            labelPt = devModifiers.primaryFactorLabelPt,
                            target = PoliticalMetricTarget.APPROVAL,
                            impact = devModifiers.primaryFactorImpact,
                            yearMonth = yearMonth
                        )
                    )
                }
            }

            val topFactors = candidates
                .filter { abs(it.impact) >= PoliticalConfig.MIN_VISIBLE_FACTOR_ABS }
                .sortedByDescending { abs(it.impact) }
                .take(PoliticalConfig.MAX_RECENT_FACTORS)

            val mainDriver = topFactors.firstOrNull()
            val primaryCausePt = mainDriver?.labelPt ?: "Cenário político estável"
            val primaryCauseImpact = mainDriver?.impact ?: 0.0

            val nextTrends = PoliticalTrends(
                approvalDelta = nextApproval - cur.approvalRating,
                stabilityDelta = actualStabilityDelta,
                trustDelta = actualTrustDelta,
                legitimacyDelta = actualLegitDelta,
                workersDelta = nextWorkers - cur.groupApprovals.workers,
                middleClassDelta = nextMiddle - cur.groupApprovals.middleClass,
                productiveSectorDelta = nextProd - cur.groupApprovals.productiveSector
            )

            val record = PoliticalHistoryEntry(
                yearMonth = yearMonth,
                approval = nextApproval,
                stability = nextStability,
                trust = nextTrust,
                legitimacy = nextLegitimacy,
                approvalDelta = nextTrends.approvalDelta,
                stabilityDelta = nextTrends.stabilityDelta,
                primaryCausePt = primaryCausePt,
                primaryCauseImpact = primaryCauseImpact
            )

            val trimmedHistory = if (cur.history.size >= PoliticalConfig.MAX_HISTORY_MONTHS) {
                cur.history.drop(cur.history.size - PoliticalConfig.MAX_HISTORY_MONTHS + 1) + record
            } else {
                cur.history + record
            }

            return cur.copy(
                approvalRating = nextApproval,
                stability = nextStability,
                governmentTrust = nextTrust,
                institutionalLegitimacy = nextLegitimacy,
                groupApprovals = nextGroups,
                trends = nextTrends,
                recentFactors = topFactors,
                history = trimmedHistory,
                lastPoliticalProcessedYearMonth = yearMonth,
                politicalVersion = PoliticalConfig.POLITICAL_VERSION
            )
        }

        /**
         * Defensive sanitizer enforcing [0, 100] bounds, finite values, valid group weights,
         * and synchronization with parent GovernmentState.
         */
        fun sanitizePolitical(
            raw: PoliticalState,
            fallbackApproval: Double = 56.0,
            fallbackStability: Double = 62.0
        ): PoliticalState {
            val safeGroups = raw.groupApprovals.sanitized()
            val safeApp = if (raw.approvalRating.isFinite()) {
                raw.approvalRating.coerceIn(PoliticalConfig.INDEX_MIN, PoliticalConfig.INDEX_MAX)
            } else {
                sanitizeIndex(fallbackApproval, safeGroups.weightedApproval)
            }
            val safeStab = if (raw.stability.isFinite()) {
                raw.stability.coerceIn(PoliticalConfig.INDEX_MIN, PoliticalConfig.INDEX_MAX)
            } else {
                sanitizeIndex(fallbackStability, 62.0)
            }
            val safeTrust = if (raw.governmentTrust.isFinite()) {
                raw.governmentTrust.coerceIn(PoliticalConfig.INDEX_MIN, PoliticalConfig.INDEX_MAX)
            } else {
                (safeApp * 0.55 + safeStab * 0.45).coerceIn(0.0, 100.0)
            }
            val safeLegit = if (raw.institutionalLegitimacy.isFinite()) {
                raw.institutionalLegitimacy.coerceIn(PoliticalConfig.INDEX_MIN, PoliticalConfig.INDEX_MAX)
            } else {
                (safeStab * 0.72 + safeTrust * 0.28).coerceIn(0.0, 100.0)
            }
            val cleanFactors = raw.recentFactors
                .filter { it.labelPt.isNotBlank() && it.impact.isFinite() }
                .take(PoliticalConfig.MAX_RECENT_FACTORS)
            val cleanHistory = raw.history
                .map { h ->
                    h.copy(
                        approval = sanitizeIndex(h.approval, safeApp),
                        stability = sanitizeIndex(h.stability, safeStab),
                        trust = sanitizeIndex(h.trust, safeTrust),
                        legitimacy = sanitizeIndex(h.legitimacy, safeLegit),
                        approvalDelta = if (h.approvalDelta.isFinite()) h.approvalDelta.coerceIn(-10.0, 10.0) else 0.0,
                        stabilityDelta = if (h.stabilityDelta.isFinite()) h.stabilityDelta.coerceIn(-10.0, 10.0) else 0.0,
                        primaryCausePt = h.primaryCausePt.ifBlank { "Cenário político estável" },
                        primaryCauseImpact = if (h.primaryCauseImpact.isFinite()) h.primaryCauseImpact.coerceIn(-10.0, 10.0) else 0.0
                    )
                }
                .takeLast(PoliticalConfig.MAX_HISTORY_MONTHS)

            return raw.copy(
                approvalRating = safeApp,
                stability = safeStab,
                governmentTrust = safeTrust,
                institutionalLegitimacy = safeLegit,
                groupApprovals = safeGroups,
                trends = raw.trends.sanitized(),
                recentFactors = cleanFactors,
                history = cleanHistory,
                politicalVersion = PoliticalConfig.POLITICAL_VERSION,
                dataOrigin = raw.dataOrigin.ifBlank { PoliticalConfig.DATA_ORIGIN }
            )
        }

        private fun sanitizeIndex(v: Double, fallback: Double): Double =
            if (v.isFinite()) v.coerceIn(PoliticalConfig.INDEX_MIN, PoliticalConfig.INDEX_MAX)
            else fallback.coerceIn(PoliticalConfig.INDEX_MIN, PoliticalConfig.INDEX_MAX)
    }
}
