package com.example.simulation

import com.example.geo.Country
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow

/**
 * Stage 2 National Economy System registered on SimSystemPhase.ECONOMY.
 *
 * Executes strictly ONCE per calendar month transition (verified by lastProcessedYearMonth)
 * and never runs per render frame. All formulas are deterministic, bounded, and auditable.
 */
class EconomySystem : SimTickSystem {

    override val phase: SimSystemPhase = SimSystemPhase.ECONOMY
    override val systemId: String = "national_economy_v1"

    override fun onTick(state: GameState, context: SimTickContext): GameState {
        val currentYm = context.currentDate.yearMonthKey
        if (!context.isNewMonth || currentYm <= state.lastProcessedYearMonth) {
            return state
        }

        val updatedCountries = LinkedHashMap<String, CountrySimState>(state.countries.size)
        for ((id, countryState) in state.countries) {
            val govModifiers = GovernmentSystem.computeEconomicModifiers(countryState.government)
            val devModifiers = NationalDevelopmentSystem.computeEngineModifiers(countryState, state)
            val combinedGovModifiers = NationalDevelopmentSystem.combineEconomicModifiers(govModifiers, devModifiers)
            val popModifiers = PopulationSystem.computeEconomicModifiers(countryState.populationState)
            val tradeModifiers = TradeSystem.computeEconomicModifiers(countryState.trade, countryState.economy.gdp)
            val diploModifiers = DiplomacySystem.computeEconomicModifiers(state.diplomacy, id)
            val nextEcon = stepMonthlyEconomy(
                current = countryState.economy,
                yearMonth = currentYm,
                modifiers = combinedGovModifiers,
                popModifiers = popModifiers,
                population = countryState.populationState,
                tradeModifiers = tradeModifiers,
                diplomacyModifiers = diploModifiers,
                deferStockClearingToTrade = true
            )
            updatedCountries[id] = countryState.copy(economy = nextEcon)
        }

        return state.copy(
            lastProcessedYearMonth = currentYm,
            countries = updatedCountries
        )
    }

    companion object {

        /**
         * Builds a deterministic, valid game-scenario EconomyState for any country in the map.
         * Values are explicitly tagged as scenario prototype estimates (EconomyConfig.DATA_ORIGIN)
         * and derived coherently from available Natural Earth population/area scale.
         */
        fun createInitialEconomy(country: Country, initialYearMonth: Int = SimCalendarDate.INITIAL.yearMonthKey): EconomyState {
            val hash = stableHash(country.id)
            val popMillions = if (country.pop > 0L) country.pop / 1_000_000.0 else 0.0
            val areaScale = if (country.areaKm > 0L) (country.areaKm / 100_000.0).coerceIn(0.05, 180.0) else 0.5

            // Scenario-estimate GDP per capita band (in thousands of OB$) by deterministic prototype tier
            val devFactor = when {
                country.id == "ATA" -> 0.4
                abs(country.lat) >= 42f -> 26.0 + (hash % 18)
                abs(country.lat) >= 24f -> 14.0 + (hash % 22)
                else -> 7.5 + (hash % 16)
            }

            val rawGdp = when {
                country.id == "ATA" -> 120.0 // Antarctic scientific/logistics base estimate
                popMillions > 0.0 -> (popMillions * devFactor * 1_000.0 * 0.55)
                else -> (180.0 + areaScale * 420.0)
            }.coerceIn(EconomyConfig.MIN_GDP_MILLIONS, EconomyConfig.MAX_GDP_MILLIONS)

            val taxRate = (EconomyConfig.DEFAULT_TAX_RATE + ((hash % 9) - 4) * 0.01)
                .coerceIn(EconomyConfig.MIN_TAX_RATE, EconomyConfig.MAX_TAX_RATE)

            val debtRatio = (0.34 + (hash % 42) * 0.01).coerceIn(0.15, 0.95)
            val publicDebt = sanitizePositive(rawGdp * debtRatio)
            val treasury = sanitizePositive(rawGdp * (0.045 + (hash % 5) * 0.008))
            val inflation = (EconomyConfig.TARGET_INFLATION_ANNUAL + ((hash % 7) - 3) * 0.004)
                .coerceIn(EconomyConfig.MIN_INFLATION_ANNUAL, EconomyConfig.MAX_INFLATION_ANNUAL)
            val growth = (EconomyConfig.BASE_REAL_GROWTH_ANNUAL + ((hash % 7) - 3) * 0.003)
                .coerceIn(EconomyConfig.MIN_REAL_GROWTH_ANNUAL, EconomyConfig.MAX_REAL_GROWTH_ANNUAL)
            val interestRate = computeInterestRate(debtRatio, inflation)

            val resources = createInitialResources(rawGdp, areaScale, hash)
            val revenue = computeMonthlyRevenue(rawGdp, taxRate, resources)
            val expenses = computeMonthlyExpenses(rawGdp, publicDebt, interestRate)
            val balance = revenue.total - expenses.total

            val seedRecord = MonthlyEconomyRecord(
                yearMonth = initialYearMonth,
                gdp = rawGdp,
                realGdp = rawGdp,
                revenue = revenue.total,
                expenses = expenses.total,
                budgetBalance = balance,
                publicDebt = publicDebt,
                inflationRate = inflation,
                growthRate = growth
            )

            return EconomyState(
                countryId = country.id,
                gdp = rawGdp,
                realGdp = rawGdp,
                treasury = treasury,
                taxRate = taxRate,
                revenue = revenue,
                expenses = expenses,
                budgetBalance = balance,
                publicDebt = publicDebt,
                debtInterestRate = interestRate,
                inflationRate = inflation,
                economicGrowthRate = growth,
                resources = resources,
                history = listOf(seedRecord),
                economyVersion = EconomyConfig.ECONOMY_VERSION,
                dataOrigin = EconomyConfig.DATA_ORIGIN
            )
        }

        /**
         * Pure preview helper for UI feedback while the player adjusts the tax slider.
         */
        fun previewMonthlyRevenue(
            economy: EconomyState,
            candidateTaxRate: Double,
            modifiers: GovernmentEconomicModifiers = GovernmentEconomicModifiers()
        ): RevenueBreakdown {
            val safeTax = candidateTaxRate.coerceIn(EconomyConfig.MIN_TAX_RATE, EconomyConfig.MAX_TAX_RATE)
            return computeMonthlyRevenue(economy.gdp, safeTax, economy.resources, modifiers)
        }

        /**
         * Pure preview helper computing monthly expenses from current economy + Stage 3 government
         * modifiers using the exact same formula as the monthly tick (zero duplication).
         */
        fun previewMonthlyExpenses(
            economy: EconomyState,
            modifiers: GovernmentEconomicModifiers = GovernmentEconomicModifiers()
        ): ExpenseBreakdown = computeMonthlyExpenses(
            annualGdp = economy.gdp,
            publicDebt = economy.publicDebt,
            annualInterestRate = economy.debtInterestRate,
            modifiers = modifiers
        )

        /**
         * Advances one country's economy by exactly one simulated month.
         */
        fun stepMonthlyEconomy(
            current: EconomyState,
            yearMonth: Int,
            modifiers: GovernmentEconomicModifiers = GovernmentEconomicModifiers(),
            popModifiers: PopulationEconomicModifiers = PopulationEconomicModifiers(),
            population: PopulationState? = null,
            tradeModifiers: TradeEconomicModifiers = TradeEconomicModifiers(),
            diplomacyModifiers: DiplomacyEconomicModifiers = DiplomacyEconomicModifiers(),
            deferStockClearingToTrade: Boolean = false
        ): EconomyState {
            val safeGdp = sanitizeRange(current.gdp, EconomyConfig.MIN_GDP_MILLIONS, EconomyConfig.MAX_GDP_MILLIONS)
            val safeRealGdp = sanitizeRange(current.realGdp, EconomyConfig.MIN_GDP_MILLIONS, EconomyConfig.MAX_GDP_MILLIONS)
            val safeTax = sanitizeRange(current.taxRate, EconomyConfig.MIN_TAX_RATE, EconomyConfig.MAX_TAX_RATE)
            var debt = sanitizeRange(current.publicDebt, 0.0, safeGdp * EconomyConfig.MAX_DEBT_TO_GDP_RATIO)
            var treasury = sanitizeRange(current.treasury, 0.0, EconomyConfig.MAX_GDP_MILLIONS)
            val prevInflation = sanitizeRange(current.inflationRate, EconomyConfig.MIN_INFLATION_ANNUAL, EconomyConfig.MAX_INFLATION_ANNUAL)
            val prevGrowth = sanitizeRange(current.economicGrowthRate, EconomyConfig.MIN_REAL_GROWTH_ANNUAL, EconomyConfig.MAX_REAL_GROWTH_ANNUAL)

            // 1) Update 5-commodity monthly production (with Stage 3 bonuses) & population-driven consumption
            //    When running inside the full engine tick, stock stays at openingStock so TradeSystem
            //    executes the single atomic conservation balance: open + prod + imp - actualCons - exp.
            val nextResources = current.resources.map { res ->
                val resBonus = modifiers.allResourcesProductionBonus +
                    if (res.type == NationalResourceType.ENERGY) modifiers.energyProductionBonus else 0.0
                val prod = sanitizePositive(res.monthlyProduction * (1.0 + prevGrowth / 12.0 + resBonus / 12.0))
                val cons = computePopulationDrivenConsumption(
                    res = res,
                    annualGdp = safeGdp,
                    prevGrowth = prevGrowth,
                    population = population
                )
                val nextStock = if (deferStockClearingToTrade) {
                    sanitizePositive(res.stock)
                } else {
                    val maxStock = max(250.0, prod * 24.0)
                    (res.stock + prod - cons).coerceIn(0.0, maxStock)
                }
                res.copy(
                    stock = sanitizePositive(nextStock),
                    monthlyProduction = prod,
                    monthlyConsumption = cons
                )
            }

            // 2) Compute monthly revenues & expenses (ministries compose baseline expenses; tariffs enter revenue once)
            val debtRatioBefore = debt / max(safeGdp, EconomyConfig.MIN_GDP_MILLIONS)
            val interestRate = computeInterestRate(debtRatioBefore, prevInflation)
            val revenue = computeMonthlyRevenue(safeGdp, safeTax, nextResources, modifiers, tradeModifiers)
            val expenses = computeMonthlyExpenses(safeGdp, debt, interestRate, modifiers)
            val balance = revenue.total - expenses.total

            // 3) Apply fiscal balance to treasury and public debt
            if (balance >= 0.0) {
                val debtPaydown = if (debt > 0.0) {
                    min(debt, balance * EconomyConfig.SURPLUS_DEBT_PAYDOWN_SHARE)
                } else {
                    0.0
                }
                debt = sanitizePositive(debt - debtPaydown)
                treasury = sanitizeRange(treasury + (balance - debtPaydown), 0.0, EconomyConfig.MAX_GDP_MILLIONS)
            } else {
                val deficit = -balance
                val fromTreasury = min(treasury, deficit)
                treasury = sanitizePositive(treasury - fromTreasury)
                val newBorrowing = deficit - fromTreasury
                debt = sanitizeRange(debt + newBorrowing, 0.0, safeGdp * EconomyConfig.MAX_DEBT_TO_GDP_RATIO)
            }

            // 4) Update real growth rate (bounded tax, debt, inflation, policies, population & trade competitiveness)
            val taxGrowthEffect = (EconomyConfig.NEUTRAL_TAX_RATE - safeTax) * 0.085
            val debtRatioAfter = debt / max(safeGdp, EconomyConfig.MIN_GDP_MILLIONS)
            val debtDrag = max(0.0, debtRatioAfter - 0.65) * 0.018
            val inflationDrag = max(0.0, prevInflation - 0.06) * 0.14
            val targetGrowth = (
                EconomyConfig.BASE_REAL_GROWTH_ANNUAL +
                    taxGrowthEffect +
                    modifiers.annualRealGrowthDelta +
                    popModifiers.annualRealGrowthDelta +
                    tradeModifiers.annualRealGrowthDelta +
                    diplomacyModifiers.annualRealGrowthDelta -
                    debtDrag -
                    inflationDrag
                ).coerceIn(EconomyConfig.MIN_REAL_GROWTH_ANNUAL, EconomyConfig.MAX_REAL_GROWTH_ANNUAL)
            val nextGrowth = (prevGrowth * 0.72 + targetGrowth * 0.28)
                .coerceIn(EconomyConfig.MIN_REAL_GROWTH_ANNUAL, EconomyConfig.MAX_REAL_GROWTH_ANNUAL)

            // 5) Update national inflation (deficit, overheating, policies & essential-goods trade price/scarcity pressure)
            val monthlyGdp = max(safeGdp / 12.0, 1.0)
            val deficitPressure = max(0.0, -balance) / monthlyGdp
            val overheating = max(0.0, nextGrowth - 0.032) * 0.40
            val targetInflation = (
                EconomyConfig.TARGET_INFLATION_ANNUAL +
                    deficitPressure * 0.055 +
                    overheating +
                    modifiers.annualInflationDelta +
                    tradeModifiers.annualInflationDelta
                ).coerceIn(EconomyConfig.MIN_INFLATION_ANNUAL, EconomyConfig.MAX_INFLATION_ANNUAL)
            val nextInflation = (prevInflation * 0.78 + targetInflation * 0.22)
                .coerceIn(EconomyConfig.MIN_INFLATION_ANNUAL, EconomyConfig.MAX_INFLATION_ANNUAL)

            // 6) Advance real GDP (production volume) separately from nominal GDP (volume + price level)
            val nextRealGdp = sanitizeRange(
                safeRealGdp * (1.0 + nextGrowth / 12.0),
                EconomyConfig.MIN_GDP_MILLIONS,
                EconomyConfig.MAX_GDP_MILLIONS
            )
            val nextNominalGdp = sanitizeRange(
                safeGdp * (1.0 + (nextGrowth + nextInflation) / 12.0),
                EconomyConfig.MIN_GDP_MILLIONS,
                EconomyConfig.MAX_GDP_MILLIONS
            )

            val record = MonthlyEconomyRecord(
                yearMonth = yearMonth,
                gdp = nextNominalGdp,
                realGdp = nextRealGdp,
                revenue = revenue.total,
                expenses = expenses.total,
                budgetBalance = balance,
                publicDebt = debt,
                inflationRate = nextInflation,
                growthRate = nextGrowth
            )

            val trimmedHistory = if (current.history.size >= EconomyConfig.MAX_HISTORY_MONTHS) {
                current.history.drop(current.history.size - EconomyConfig.MAX_HISTORY_MONTHS + 1) + record
            } else {
                current.history + record
            }

            return current.copy(
                gdp = nextNominalGdp,
                realGdp = nextRealGdp,
                treasury = treasury,
                taxRate = safeTax,
                revenue = revenue,
                expenses = expenses,
                budgetBalance = balance,
                publicDebt = debt,
                debtInterestRate = computeInterestRate(debt / max(nextNominalGdp, EconomyConfig.MIN_GDP_MILLIONS), nextInflation),
                inflationRate = nextInflation,
                economicGrowthRate = nextGrowth,
                resources = nextResources,
                history = trimmedHistory,
                economyVersion = EconomyConfig.ECONOMY_VERSION
            )
        }

        private fun computeMonthlyRevenue(
            annualGdp: Double,
            taxRate: Double,
            resources: List<ResourceState>,
            modifiers: GovernmentEconomicModifiers = GovernmentEconomicModifiers(),
            tradeModifiers: TradeEconomicModifiers = TradeEconomicModifiers()
        ): RevenueBreakdown {
            val monthlyGdp = max(annualGdp, EconomyConfig.MIN_GDP_MILLIONS) / 12.0
            // Gentle diminishing compliance at high tax rates prevents infinite-tax exploits
            val compliance = (1.0 - max(0.0, taxRate - 0.35) * 0.42 + modifiers.revenueComplianceDelta)
                .coerceIn(0.80, 1.06)
            val economicActivity = sanitizePositive(monthlyGdp * taxRate * 0.56 * compliance)
            val consumption = sanitizePositive(monthlyGdp * taxRate * 0.36 * compliance)

            var resourceRoyalties = 0.0
            for (i in resources.indices) {
                val r = resources[i]
                // Royalties apply strictly to primary domestic production (never double-counting trade sales)
                if (r.type == NationalResourceType.ENERGY || r.type == NationalResourceType.MINERALS || r.type == NationalResourceType.FOOD) {
                    resourceRoyalties += r.monthlyProduction * r.baseUnitValue * 0.14
                }
            }
            val naturalResources = sanitizePositive(resourceRoyalties)
            // Bounded tariff revenue enters fiscal revenue ONCE via `other` (never adding gross export value)
            val other = sanitizePositive(monthlyGdp * 0.008 + sanitizePositive(tradeModifiers.monthlyTariffRevenue))

            return RevenueBreakdown(
                economicActivity = economicActivity,
                consumption = consumption,
                naturalResources = naturalResources,
                other = other
            )
        }

        private fun computeMonthlyExpenses(
            annualGdp: Double,
            publicDebt: Double,
            annualInterestRate: Double,
            modifiers: GovernmentEconomicModifiers = GovernmentEconomicModifiers()
        ): ExpenseBreakdown {
            val monthlyGdp = max(annualGdp, EconomyConfig.MIN_GDP_MILLIONS) / 12.0
            return ExpenseBreakdown(
                publicAdministration = sanitizePositive(
                    monthlyGdp * EconomyConfig.EXPENSE_ADMIN_GDP_SHARE * modifiers.publicAdminMultiplier +
                        modifiers.recurringFor(ExpenseCategory.PUBLIC_ADMINISTRATION)
                ),
                basicServices = sanitizePositive(
                    monthlyGdp * EconomyConfig.EXPENSE_SERVICES_GDP_SHARE * modifiers.basicServicesMultiplier +
                        modifiers.recurringFor(ExpenseCategory.BASIC_SERVICES)
                ),
                infrastructureMaintenance = sanitizePositive(
                    monthlyGdp * EconomyConfig.EXPENSE_INFRA_MAINT_GDP_SHARE * modifiers.infraMaintenanceMultiplier +
                        modifiers.recurringFor(ExpenseCategory.INFRASTRUCTURE_MAINTENANCE)
                ),
                defenseAggregate = sanitizePositive(
                    monthlyGdp * EconomyConfig.EXPENSE_DEFENSE_GDP_SHARE * modifiers.defenseMultiplier +
                        modifiers.recurringFor(ExpenseCategory.DEFENSE_AGGREGATE)
                ),
                debtInterest = sanitizePositive(publicDebt * (annualInterestRate / 12.0)),
                other = sanitizePositive(
                    monthlyGdp * EconomyConfig.EXPENSE_OTHER_GDP_SHARE * modifiers.otherExpenseMultiplier +
                        modifiers.recurringFor(ExpenseCategory.OTHER)
                )
            )
        }

        private fun computeInterestRate(debtToGdpRatio: Double, inflationRate: Double): Double {
            val riskSpread = max(0.0, debtToGdpRatio - 0.45) * 0.048
            val inflationPassThrough = max(0.0, inflationRate - 0.02) * 0.45
            return (EconomyConfig.BASE_INTEREST_RATE_ANNUAL + riskSpread + inflationPassThrough)
                .coerceIn(EconomyConfig.MIN_INTEREST_RATE_ANNUAL, EconomyConfig.MAX_INTEREST_RATE_ANNUAL)
        }

        /**
         * Derives monthly commodity consumption directly from existing Stage 4 PopulationState
         * (without recreating PopulationState) and national GDP scale, keeping smooth continuity.
         */
        fun computePopulationDrivenConsumption(
            res: ResourceState,
            annualGdp: Double,
            prevGrowth: Double,
            population: PopulationState?
        ): Double {
            if (population == null || population.totalPopulation <= 0L) {
                return sanitizePositive(res.monthlyConsumption * (1.0 + max(0.0, prevGrowth) / 14.0))
            }
            val popMillions = population.totalPopulation.toDouble() / 1_000_000.0
            val popScale = popMillions.pow(0.58)
            val livingFactor = (0.72 + (population.livingStandardIndex.coerceIn(0.0, 100.0) / 100.0) * 0.58)
            val eduFactor = (0.65 + (population.educationIndex.coerceIn(0.0, 100.0) / 100.0) * 0.70)
            val gdpScale = annualGdp.coerceAtLeast(EconomyConfig.MIN_GDP_MILLIONS).pow(0.42) * 0.36

            val structuralTarget = when (res.type) {
                NationalResourceType.FOOD -> (popScale * 18.5 * livingFactor + 4.0)
                NationalResourceType.ENERGY -> (popScale * 13.0 * livingFactor + gdpScale * 0.55 + 4.0)
                NationalResourceType.MINERALS -> (gdpScale * 0.72 + popScale * 5.5 + 3.0)
                NationalResourceType.MANUFACTURED -> (popScale * 10.5 * livingFactor + gdpScale * 0.45 + 3.0)
                NationalResourceType.TECHNOLOGY -> (gdpScale * 0.58 * eduFactor + popScale * 4.0 + 2.0)
            }.coerceIn(2.0, 4000.0)

            // Smooth convergence (18%/month) + real population growth rate prevents abrupt jumps
            val popGrowthMonthly = population.populationGrowthRate.coerceIn(-0.04, 0.04) / 12.0
            val baselineNext = res.monthlyConsumption * (1.0 + popGrowthMonthly + max(0.0, prevGrowth) / 18.0)
            return sanitizePositive(baselineNext * 0.82 + structuralTarget * 0.18)
        }

        /**
         * Creates deterministic initial 5-commodity endowments with realistic comparative
         * advantage so countries naturally specialize, export surpluses, and import deficits.
         */
        fun createInitialResources(gdpMillions: Double, areaScale: Double, hash: Int): List<ResourceState> {
            val scale = (gdpMillions.pow(0.45) * 0.45 + areaScale * 2.5).coerceIn(8.0, 2200.0)
            val techTier = ((gdpMillions / max(areaScale * 2500.0, 250.0)).coerceIn(0.25, 2.5)).pow(0.30)
            return NationalResourceType.entries.mapIndexed { idx, type ->
                // Comparative advantage variance [0.62 .. 1.44] creates real international surpluses & deficits
                val rawAffinity = 0.64 + ((hash + idx * 29) % 80) * 0.01
                val typeMod = when (type) {
                    NationalResourceType.ENERGY -> 0.88 + (areaScale / 60.0).coerceAtMost(0.32)
                    NationalResourceType.MINERALS -> 0.84 + (areaScale / 50.0).coerceAtMost(0.38)
                    NationalResourceType.FOOD -> 0.90 + (areaScale / 55.0).coerceAtMost(0.28)
                    NationalResourceType.MANUFACTURED -> 0.78 * techTier
                    NationalResourceType.TECHNOLOGY -> 0.68 * techTier
                }
                val prod = sanitizePositive(scale * rawAffinity * typeMod * when (type) {
                    NationalResourceType.MANUFACTURED -> 0.82
                    NationalResourceType.TECHNOLOGY -> 0.62
                    else -> 1.0
                })
                val cons = sanitizePositive(scale * (0.90 + ((hash + idx * 11) % 20) * 0.01) * when (type) {
                    NationalResourceType.MANUFACTURED -> 0.80
                    NationalResourceType.TECHNOLOGY -> 0.62
                    else -> 1.0
                })
                val initialStock = if (prod < cons) {
                    // Structural net importer: safe >1 month coverage with production, lean enough to trigger real imports from Month 1
                    val coverageRatio = (prod / max(cons, 1e-6)).coerceIn(0.35, 0.99)
                    sanitizePositive(cons * (0.42 + coverageRatio * 0.34))
                } else {
                    // Structural net exporter: healthy inventory above reserve floor to supply world market
                    sanitizePositive(max(prod * 3.8, cons * 3.2))
                }
                ResourceState(
                    type = type,
                    stock = initialStock,
                    monthlyProduction = prod,
                    monthlyConsumption = cons,
                    baseUnitValue = type.baseUnitValueMillions
                )
            }
        }

        private fun stableHash(id: String): Int {
            var h = 2166136261L
            for (ch in id) {
                h = (h xor ch.code.toLong()) * 16777619L
            }
            return abs((h and 0x7FFFFFFFL).toInt())
        }

        private fun sanitizePositive(v: Double): Double =
            if (v.isFinite() && v > 0.0) v else 0.0

        private fun sanitizeRange(v: Double, minVal: Double, maxVal: Double): Double =
            if (v.isFinite()) v.coerceIn(minVal, maxVal) else minVal
    }
}
