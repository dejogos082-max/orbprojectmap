package com.example.simulation

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt

/**
 * Stage 6 Interconnected National Development Engine (ORBE v1.14):
 * Couples Energy (6 power plant types), Industry (11 factories across Base & Consumer/Agro),
 * Infrastructure (5 pillars), Ecology (0..100), Granular Taxes (IRPF, IRPJ, Eco, Import/Export,
 * VAT, Wealth), and 10 Presidential Assistants (up to 3 active) directly into the deterministic
 * daily and monthly simulation tick pipeline.
 */
class NationalDevelopmentSystem : SimTickSystem {

    override val phase: SimSystemPhase = SimSystemPhase.INFRASTRUCTURE
    override val systemId: String = "national_development_system_v1"

    override fun onTick(state: GameState, context: SimTickContext): GameState {
        var working = stepDailyConstructions(state)
        if (context.isNewMonth) {
            working = stepMonthlyNationalDevelopment(working, context.currentDate)
            working = UnitedNationsSystem.stepMonthlyUn(working, context.currentDate)
        }
        return working
    }

    companion object {

        fun createInitialDevelopmentState(
            countryId: String,
            economy: EconomyState,
            government: GovernmentState,
            population: PopulationState,
            trade: TradeState
        ): NationalDevelopmentState {
            val gdpPerCapita = if (population.totalPopulation > 0L) {
                (economy.gdp * 1_000_000.0) / population.totalPopulation.toDouble()
            } else 8_000.0

            val devTier = when {
                gdpPerCapita >= 34_000.0 -> 3
                gdpPerCapita >= 14_000.0 -> 2
                else -> 1
            }

            val nativeUranium = countryId in NationalDevConfig.NATIVE_URANIUM_PRODUCERS
            val nativeCoffee = countryId in NationalDevConfig.NATIVE_COFFEE_PRODUCERS
            val nativeCocoa = countryId in NationalDevConfig.NATIVE_COCOA_PRODUCERS

            val factories = FactoryType.entries.map { type ->
                val baseLvl = when (type) {
                    FactoryType.FARMS, FactoryType.WATER_PLANT -> devTier
                    FactoryType.LUMBER, FactoryType.CONCRETE -> max(1, devTier - 1)
                    FactoryType.IRON, FactoryType.STEEL -> if (devTier >= 2) devTier - 1 else 0
                    FactoryType.ALUMINUM -> if (devTier >= 2) 1 else 0
                    FactoryType.URANIUM -> if (nativeUranium) 1 else 0
                    FactoryType.CHOCOLATE -> if (nativeCocoa || devTier >= 3) 1 else 0
                    FactoryType.COFFEE -> if (nativeCoffee) max(1, devTier - 1) else 0
                    FactoryType.PREMIUM_FOOD -> if (devTier >= 3) 1 else 0
                }
                FactoryUnitState(type = type, level = baseLvl, isActive = true)
            }

            // Seed balanced power plants so every country starts with a comfortable ~115% energy margin
            val popScaleMw = (population.totalPopulation.toDouble() / 1_000_000.0 * 4.2).coerceIn(45.0, 2600.0)
            val facDemandMw = factories.sumOf { it.level * it.type.energyDemandMw }
            val targetSupplyMw = (popScaleMw + facDemandMw + 80.0) * 1.18

            var hydro = if (devTier >= 2 || nativeCoffee) 1 else 0
            var solar = if (devTier >= 2) 1 else 0
            var wind = if (devTier >= 3) 1 else 0
            var thermal = 1
            var nuclear = if (nativeUranium && devTier >= 2) 1 else 0
            var biomass = if (nativeCoffee || nativeCocoa) 1 else 0

            fun currentMw(): Double =
                hydro * PowerPlantType.HYDRO.outputMwPerUnit +
                    solar * PowerPlantType.SOLAR.outputMwPerUnit +
                    wind * PowerPlantType.WIND.outputMwPerUnit +
                    thermal * PowerPlantType.THERMAL.outputMwPerUnit +
                    nuclear * PowerPlantType.NUCLEAR.outputMwPerUnit +
                    biomass * PowerPlantType.BIOMASS.outputMwPerUnit

            var guard = 0
            while (currentMw() < targetSupplyMw && guard < 24) {
                when (guard % 4) {
                    0 -> hydro++
                    1 -> thermal++
                    2 -> solar++
                    else -> wind++
                }
                guard++
            }

            val powerPlants = listOf(
                PowerPlantUnitState(PowerPlantType.HYDRO, hydro.coerceAtMost(NationalDevConfig.MAX_POWER_PLANT_LEVEL)),
                PowerPlantUnitState(PowerPlantType.SOLAR, solar.coerceAtMost(NationalDevConfig.MAX_POWER_PLANT_LEVEL)),
                PowerPlantUnitState(PowerPlantType.WIND, wind.coerceAtMost(NationalDevConfig.MAX_POWER_PLANT_LEVEL)),
                PowerPlantUnitState(PowerPlantType.THERMAL, thermal.coerceAtMost(NationalDevConfig.MAX_POWER_PLANT_LEVEL)),
                PowerPlantUnitState(PowerPlantType.NUCLEAR, nuclear.coerceAtMost(NationalDevConfig.MAX_POWER_PLANT_LEVEL)),
                PowerPlantUnitState(PowerPlantType.BIOMASS, biomass.coerceAtMost(NationalDevConfig.MAX_POWER_PLANT_LEVEL))
            )

            val infraBase = when (devTier) {
                3 -> 4
                2 -> 2
                else -> 1
            }
            val infrastructure = InfrastructureSector.entries.map { sector ->
                InfrastructureLevelState(sector = sector, level = infraBase)
            }

            val taxProfile = GranularTaxProfile.fromLegacyTaxRate(economy.taxRate, trade.tariffRate)
            val initialEcology = (60.0 + (devTier * 3.0) - thermal * 1.8 + (hydro + solar + wind) * 1.2)
                .coerceIn(38.0, 86.0)

            val raw = NationalDevelopmentState(
                countryId = countryId,
                factories = factories,
                powerPlants = powerPlants,
                infrastructure = infrastructure,
                taxProfile = taxProfile,
                activeAssistantIds = emptyList(),
                activeConstructions = emptyList(),
                ecologyIndex = initialEcology,
                nativeUranium = nativeUranium,
                nativeCoffee = nativeCoffee,
                nativeCocoa = nativeCocoa
            )
            return recomputeLiveMetrics(raw, population, trade)
        }

        fun sanitizeDevelopmentState(
            raw: NationalDevelopmentState?,
            countryId: String,
            economy: EconomyState,
            government: GovernmentState,
            population: PopulationState,
            trade: TradeState
        ): NationalDevelopmentState {
            if (raw == null) {
                return createInitialDevelopmentState(countryId, economy, government, population, trade)
            }
            val factories = FactoryType.entries.map { type ->
                val found = raw.factories.firstOrNull { it.type == type }
                FactoryUnitState(
                    type = type,
                    level = (found?.level ?: 0).coerceIn(0, NationalDevConfig.MAX_FACTORY_LEVEL),
                    isActive = found?.isActive ?: true
                )
            }
            val plants = PowerPlantType.entries.map { type ->
                val found = raw.powerPlants.firstOrNull { it.type == type }
                PowerPlantUnitState(
                    type = type,
                    count = (found?.count ?: 0).coerceIn(0, NationalDevConfig.MAX_POWER_PLANT_LEVEL)
                )
            }
            val infra = InfrastructureSector.entries.map { sector ->
                val found = raw.infrastructure.firstOrNull { it.sector == sector }
                InfrastructureLevelState(
                    sector = sector,
                    level = (found?.level ?: 1).coerceIn(1, NationalDevConfig.MAX_INFRASTRUCTURE_LEVEL)
                )
            }
            val cleanAssistants = raw.activeAssistantIds
                .distinct()
                .filter { PresidentialAssistant.fromStableId(it) != null }
                .take(NationalDevConfig.MAX_ACTIVE_ASSISTANTS)
            val cleanOrders = raw.activeConstructions
                .filter { it.totalDays > 0 && it.remainingDays > 0 }
                .take(24)

            val cleaned = raw.copy(
                countryId = countryId,
                factories = factories,
                powerPlants = plants,
                infrastructure = infra,
                taxProfile = raw.taxProfile.sanitized(),
                activeAssistantIds = cleanAssistants,
                activeConstructions = cleanOrders,
                ecologyIndex = if (raw.ecologyIndex.isFinite()) raw.ecologyIndex.coerceIn(0.0, 100.0) else 62.0,
                nativeUranium = countryId in NationalDevConfig.NATIVE_URANIUM_PRODUCERS,
                nativeCoffee = countryId in NationalDevConfig.NATIVE_COFFEE_PRODUCERS,
                nativeCocoa = countryId in NationalDevConfig.NATIVE_COCOA_PRODUCERS
            )
            return recomputeLiveMetrics(cleaned, population, trade)
        }

        /**
         * Determines whether [country] has Uranium supply natively OR via active commercial import/trade accord.
         */
        fun hasUraniumSupply(country: CountrySimState, state: GameState): Boolean {
            if (country.development.nativeUranium) return true
            val minMarket = country.trade.marketFor(NationalResourceType.MINERALS)
            if (minMarket.importedQty > 0.01 || minMarket.stance == TradeStance.PROTECT_STOCK) return true
            return state.diplomacy.activeTreatiesFor(country.countryId).any { tr ->
                tr.type.grantsTariffPreference && tr.otherCountry(country.countryId) in NationalDevConfig.NATIVE_URANIUM_PRODUCERS
            }
        }

        /**
         * Determines whether [country] has Coffee supply natively OR via active commercial import/trade accord.
         */
        fun hasCoffeeSupply(country: CountrySimState, state: GameState): Boolean {
            if (country.development.nativeCoffee) return true
            val foodMarket = country.trade.marketFor(NationalResourceType.FOOD)
            if (foodMarket.importedQty > 0.01 || foodMarket.stance == TradeStance.PROTECT_STOCK) return true
            return state.diplomacy.activeTreatiesFor(country.countryId).any { tr ->
                tr.type.grantsTariffPreference && tr.otherCountry(country.countryId) in NationalDevConfig.NATIVE_COFFEE_PRODUCERS
            }
        }

        fun resourceSupplyBadgePt(factoryType: FactoryType, country: CountrySimState, state: GameState): String? {
            if (factoryType.requiresUraniumSupply) {
                return when {
                    country.development.nativeUranium -> "Reserva nativa"
                    hasUraniumSupply(country, state) -> "Via importação"
                    else -> "Requer reserva ou importação"
                }
            }
            if (factoryType.requiresCoffeeSupply) {
                return when {
                    country.development.nativeCoffee -> "Produção nativa"
                    hasCoffeeSupply(country, state) -> "Via importação"
                    else -> "Requer clima ou importação"
                }
            }
            return null
        }

        fun canBuildFactory(factoryType: FactoryType, country: CountrySimState, state: GameState): Boolean = when {
            factoryType.requiresUraniumSupply -> hasUraniumSupply(country, state)
            factoryType.requiresCoffeeSupply -> hasCoffeeSupply(country, state)
            else -> true
        }

        fun canBuildPowerPlant(plantType: PowerPlantType, country: CountrySimState, state: GameState): Boolean =
            if (plantType.requiresUraniumSupply) hasUraniumSupply(country, state) else true

        fun computeFactoryBuildCost(country: CountrySimState, type: FactoryType): Double {
            val currentLvl = country.development.factoryState(type).level
            val monthlyGdp = max(country.economy.gdp, EconomyConfig.MIN_GDP_MILLIONS) / 12.0
            val levelScale = 1.0 + currentLvl * 0.24
            return max(type.minCostMillions * levelScale, monthlyGdp * type.costGdpMonthShare * levelScale)
        }

        fun computePowerPlantBuildCost(country: CountrySimState, type: PowerPlantType): Double {
            val currentCount = country.development.powerPlantState(type).count
            val monthlyGdp = max(country.economy.gdp, EconomyConfig.MIN_GDP_MILLIONS) / 12.0
            val levelScale = 1.0 + currentCount * 0.16
            return max(type.minCostMillions * levelScale, monthlyGdp * type.costGdpMonthShare * levelScale)
        }

        fun computeInfrastructureBuildCost(country: CountrySimState, sector: InfrastructureSector): Double {
            val currentLvl = country.development.infraState(sector).level
            val monthlyGdp = max(country.economy.gdp, EconomyConfig.MIN_GDP_MILLIONS) / 12.0
            val levelScale = 1.0 + (currentLvl - 1) * 0.30
            return max(sector.minCostMillions * levelScale, monthlyGdp * sector.costGdpMonthShare * levelScale)
        }

        fun computeAssistantMonthlySalary(country: CountrySimState, assistant: PresidentialAssistant): Double {
            val monthlyGdp = max(country.economy.gdp, EconomyConfig.MIN_GDP_MILLIONS) / 12.0
            return max(assistant.minSalaryMillions, monthlyGdp * assistant.monthlySalaryGdpShare)
        }

        fun computeBuildDays(country: CountrySimState, baseDays: Int): Int {
            val hasInfraEng = PresidentialAssistant.INFRASTRUCTURE_ENGINEER.stableId in country.development.activeAssistantIds
            val factor = if (hasInfraEng) 0.85 else 1.0
            return max(5, (baseDays * factor).roundToInt())
        }

        /**
         * Recomputes all live national metrics (MW supply/demand, energy efficiency, clean share,
         * infrastructure index, industrial index, export index) immediately from current state.
         */
        fun recomputeLiveMetrics(
            dev: NationalDevelopmentState,
            population: PopulationState,
            trade: TradeState
        ): NationalDevelopmentState {
            val assistants = dev.activeAssistants()
            val energyAssistantBonus = 1.0 + assistants.sumOf { it.energyOutputBonus }
            val infraAssistantBonus = 1.0 + assistants.sumOf { it.infrastructureBonus }
            val factoryAssistantBonus = 1.0 + assistants.sumOf { it.factoryOutputBonus }
            val exportAssistantBonus = 1.0 + assistants.sumOf { it.exportBonus }

            val gridLevel = dev.infraState(InfrastructureSector.POWER_GRID).level
            val gridEfficiency = 0.94 + (gridLevel * 0.025) // Reduces transmission losses as grid upgrades

            var rawSupply = 0.0
            var cleanSupply = 0.0
            for (unit in dev.powerPlants) {
                val mw = unit.count * unit.type.outputMwPerUnit
                rawSupply += mw
                if (unit.type.isClean) cleanSupply += mw
            }
            val effectiveSupply = (rawSupply * gridEfficiency * energyAssistantBonus).coerceAtLeast(10.0)
            val cleanShare = if (rawSupply > 0.1) (cleanSupply / rawSupply).coerceIn(0.0, 1.0) else 0.0

            val popDemandMw = (population.totalPopulation.toDouble() / 1_000_000.0 * 4.2).coerceIn(45.0, 2600.0)
            val factoryDemandMw = dev.factories.sumOf { if (it.isActive) it.level * it.type.energyDemandMw else 0.0 }
            val infraDemandMw = dev.infrastructure.sumOf { it.level * 12.0 }
            val totalDemand = (popDemandMw + factoryDemandMw + infraDemandMw).coerceAtLeast(30.0)

            // Energy shortage directly throttles national factory efficiency
            val efficiency = if (totalDemand <= effectiveSupply) {
                1.0
            } else {
                (effectiveSupply / totalDemand).coerceIn(0.42, 0.99)
            }

            val avgInfraLevel = dev.infrastructure.map { it.level }.average().coerceIn(1.0, 10.0)
            val infraIdx = ((avgInfraLevel / 10.0) * 90.0 * infraAssistantBonus + 8.0).coerceIn(10.0, 100.0)

            val activeFactoryLevels = dev.factories.sumOf { if (it.isActive) it.level else 0 }
            val industrialIdx = (activeFactoryLevels * 3.8 * efficiency * factoryAssistantBonus + 12.0)
                .coerceIn(5.0, 100.0)

            val portsLevel = dev.infraState(InfrastructureSector.PORTS_LOGISTICS).level
            val factoryExportPower = dev.factories.sumOf { if (it.isActive) it.level * it.type.exportWeight * 22.0 else 0.0 }
            val tariffDrag = (1.0 - dev.taxProfile.exportTariffRate * 1.15).coerceIn(0.65, 1.05)
            val tradeVolumeBoost = (trade.exportsValueLastMonth / max(1.0, trade.importsValueLastMonth + 1.0)).coerceIn(0.4, 1.8) * 14.0
            val exportIdx = ((factoryExportPower * efficiency * (1.0 + portsLevel * 0.06) * exportAssistantBonus * tariffDrag) + tradeVolumeBoost + 10.0)
                .coerceIn(8.0, 100.0)

            return dev.copy(
                energySupplyMw = effectiveSupply,
                energyDemandMw = totalDemand,
                energyEfficiencyFactor = efficiency,
                cleanEnergyShare = cleanShare,
                infrastructureIndex = infraIdx,
                industrialIndex = industrialIdx,
                exportIndex = exportIdx
            )
        }

        /**
         * Instant live tax preview used in the Taxes panel before the monthly fiscal close.
         */
        fun previewTaxImpact(
            country: CountrySimState,
            candidate: GranularTaxProfile,
            state: GameState
        ): TaxImpactPreview {
            val clean = candidate.sanitized()
            val govMods = GovernmentSystem.computeEconomicModifiers(country.government)
            val devMods = computeEngineModifiers(country.copy(development = country.development.copy(taxProfile = clean)), state)
            val combinedMods = combineEconomicModifiers(govMods, devMods)

            val currentRev = country.economy.revenue.total
            val projectedRev = EconomySystem.previewMonthlyRevenue(
                economy = country.economy,
                candidateTaxRate = clean.effectiveCompositeTaxRate(),
                modifiers = combinedMods
            ).total

            // Granular deltas relative to neutral baseline
            val irpjGrowthDelta = (0.22 - clean.irpjRate) * 0.045
            val consumptionGrowthDelta = (0.14 - clean.consumptionTaxRate) * 0.025
            val ecoGrowthDelta = (0.06 - clean.ecoTaxRate) * 0.015
            val annualGdpDelta = (irpjGrowthDelta + consumptionGrowthDelta + ecoGrowthDelta).coerceIn(-0.020, 0.018)

            val irpfApprovalDelta = (0.20 - clean.irpfRate) * 4.2
            val vatApprovalDelta = (0.14 - clean.consumptionTaxRate) * 3.0
            val wealthApprovalDelta = (clean.wealthTaxRate - 0.03) * 1.4
            val monthlyApprovalDelta = (irpfApprovalDelta + vatApprovalDelta + wealthApprovalDelta).coerceIn(-1.8, 1.2)

            val monthlyEcologyDelta = ((clean.ecoTaxRate - 0.04) * 5.2).coerceIn(-0.4, 1.5)
            val exportCompDelta = ((0.04 - clean.exportTariffRate) * 1.2 + (0.08 - clean.importTariffRate) * 0.25)
                .coerceIn(-0.30, 0.15)

            return TaxImpactPreview(
                projectedMonthlyRevenueMillions = projectedRev,
                revenueDeltaMillions = projectedRev - currentRev,
                annualGdpGrowthDelta = annualGdpDelta,
                monthlyApprovalDelta = monthlyApprovalDelta,
                monthlyEcologyDelta = monthlyEcologyDelta,
                exportCompetitivenessDelta = exportCompDelta
            )
        }

        /**
         * Computes the complete monthly simulation modifiers linking Energy, Factories,
         * Infrastructure, Ecology, Granular Taxes, Presidential Assistants, and UN Mandates.
         */
        fun computeEngineModifiers(country: CountrySimState, state: GameState): NationalEngineModifiers {
            val dev = country.development
            val assistants = dev.activeAssistants()
            val tax = dev.taxProfile
            val un = state.unitedNations

            // 1) Energy deficit penalty (explicit user choice: reduces factories, GDP, and approval)
            val energyDeficitSeverity = (1.0 - dev.energyEfficiencyFactor).coerceIn(0.0, 0.58)
            val energyGrowthPenalty = -energyDeficitSeverity * 0.036
            val energyApprovalPenalty = -energyDeficitSeverity * 1.90

            // 2) Active Factories + Infrastructure + Assistants -> GDP growth & commodity production
            val infraFactor = 0.85 + (dev.infrastructureIndex / 100.0) * 0.45
            val facAssistBoost = 1.0 + assistants.sumOf { it.factoryOutputBonus }
            val rawFactoryGrowth = dev.factories.sumOf { unit ->
                if (unit.isActive && unit.level > 0) unit.level * unit.type.gdpWeight else 0.0
            } * dev.energyEfficiencyFactor * infraFactor * facAssistBoost

            val telecomBonus = (dev.infraState(InfrastructureSector.TELECOM_DIGITAL).level - 1) * 0.0007
            val roadsBonus = (dev.infraState(InfrastructureSector.ROADS_LOGISTICS_ALIAS()).level - 1) * 0.0006

            // 3) Granular Tax effects
            val irpjGrowth = (0.22 - tax.irpjRate) * 0.042
            val vatGrowth = (0.14 - tax.consumptionTaxRate) * 0.022
            val ecoTaxGrowth = (0.06 - tax.ecoTaxRate) * 0.012
            val taxApproval = ((0.20 - tax.irpfRate) * 3.6 + (0.14 - tax.consumptionTaxRate) * 2.4 + (tax.wealthTaxRate - 0.03) * 1.1)
                .coerceIn(-1.4, 1.0)
            val taxCompliance = assistants.sumOf { it.taxEfficiencyBonus } +
                (dev.infraState(InfrastructureSector.TELECOM_DIGITAL).level - 1) * 0.006

            // 4) Ecology effect on approval & stability
            val ecologyApproval = when {
                dev.ecologyIndex >= 72.0 -> 0.25
                dev.ecologyIndex < 42.0 -> -(42.0 - dev.ecologyIndex) * 0.028
                else -> 0.0
            }

            // 5) Assistants direct boosts + monthly upkeep
            val assistantGdp = assistants.sumOf { it.gdpGrowthBonus }
            val assistantApproval = assistants.sumOf { it.approvalStabilityBonus }
            val assistantPop = assistants.sumOf { it.populationGrowthBonus }
            val sanitationPop = (dev.infraState(InfrastructureSector.WATER_SANITATION).level - 1) * 0.0006

            val assistantSalaryTotal = assistants.sumOf { computeAssistantMonthlySalary(country, it) }
            val monthlyGdp = max(country.economy.gdp, EconomyConfig.MIN_GDP_MILLIONS) / 12.0
            val powerUpkeep = dev.powerPlants.sumOf { unit ->
                unit.count * max(0.4, monthlyGdp * unit.type.upkeepGdpMonthShare)
            }

            // 6) UN Active Mandates & Multilateral Sanctions
            var unGrowth = 0.0
            var unApproval = 0.0
            var unStability = 0.0
            var unPop = 0.0
            var unExportMult = 1.0
            if (un.hasActiveSanctionOn(country.countryId)) {
                unGrowth -= 0.014
                unApproval -= 0.45
                unExportMult *= 0.72
            }
            if (un.hasActiveGlobalMandate(UnResolutionType.UNGA_FREE_TRADE_CORRIDOR)) {
                unGrowth += 0.0035
                unExportMult *= 1.12
            }
            if (un.hasActiveGlobalMandate(UnResolutionType.UNGA_SUSTAINABLE_DEV)) {
                unGrowth += 0.0025
            }
            if (un.hasActiveGlobalMandate(UnResolutionType.UNGA_FOOD_WATER_FUND)) {
                unApproval += 0.25
                unPop += 0.0012
            }
            if (un.hasActiveGlobalMandate(UnResolutionType.UNGA_CLIMATE_ACCORD) && dev.ecologyIndex >= 60.0) {
                unApproval += 0.20
                unStability += 0.18
            }
            if (un.hasActiveGlobalMandate(UnResolutionType.UNSC_NUCLEAR_NON_PROLIFERATION)) {
                unStability += 0.22
            }

            // 7) Resource production boosts fed into Stage 2/6 commodities
            val resBoosts = LinkedHashMap<NationalResourceType, Double>()
            resBoosts[NationalResourceType.ENERGY] =
                ((dev.energySupplyMw / max(1.0, dev.energyDemandMw)) - 1.0).coerceIn(-0.35, 0.45)
            for (unit in dev.factories) {
                if (!unit.isActive || unit.level <= 0) continue
                val add = unit.level * 0.045 * dev.energyEfficiencyFactor * facAssistBoost
                resBoosts[unit.type.linkedResource] = (resBoosts[unit.type.linkedResource] ?: 0.0) + add
            }

            val totalGrowth = (rawFactoryGrowth + telecomBonus + roadsBonus + irpjGrowth + vatGrowth +
                ecoTaxGrowth + assistantGdp + energyGrowthPenalty + unGrowth)
                .coerceIn(-0.032, 0.030)
            val totalApproval = (energyApprovalPenalty + taxApproval + ecologyApproval + assistantApproval + unApproval)
                .coerceIn(-2.2, 1.5)
            val totalStability = (assistantApproval * 0.65 + unStability + (if (energyDeficitSeverity > 0.15) -0.45 else 0.0))
                .coerceIn(-1.5, 1.2)
            val exportMult = (unExportMult *
                (1.0 + assistants.sumOf { it.exportBonus }) *
                (1.0 + (dev.infraState(InfrastructureSector.PORTS_LOGISTICS).level - 1) * 0.04) *
                (1.0 - tax.exportTariffRate * 0.95) *
                dev.energyEfficiencyFactor)
                .coerceIn(0.45, 1.85)

            val (factorLabel, factorImpact) = when {
                energyDeficitSeverity > 0.05 -> "Déficit de energia elétrica" to energyApprovalPenalty
                un.hasActiveSanctionOn(country.countryId) -> "Sanções da ONU ativas" to -0.65
                taxApproval <= -0.35 -> "Carga tributária elevada (IRPF/IVA)" to taxApproval
                rawFactoryGrowth >= 0.008 -> "Expansão industrial e logística" to 0.40
                dev.ecologyIndex < 42.0 -> "Baixo índice ecológico" to ecologyApproval
                else -> null to 0.0
            }

            return NationalEngineModifiers(
                annualRealGrowthDelta = totalGrowth,
                monthlyApprovalDelta = totalApproval,
                monthlyStabilityDelta = totalStability,
                revenueComplianceDelta = taxCompliance.coerceIn(-0.10, 0.20),
                populationGrowthAnnualDelta = (assistantPop + sanitationPop + unPop).coerceIn(-0.005, 0.008),
                exportCapacityMultiplier = exportMult,
                assistantAndPowerUpkeepMillions = (assistantSalaryTotal + powerUpkeep).coerceAtMost(monthlyGdp * 0.08),
                resourceProductionBoosts = resBoosts,
                primaryFactorLabelPt = factorLabel,
                primaryFactorImpact = factorImpact
            )
        }

        private fun InfrastructureSector.Companion.ROADS_LOGISTICS_ALIAS(): InfrastructureSector =
            InfrastructureSector.ROADS_RAIL

        fun combineEconomicModifiers(
            gov: GovernmentEconomicModifiers,
            dev: NationalEngineModifiers
        ): GovernmentEconomicModifiers {
            val nextRecurring = LinkedHashMap(gov.policyRecurringByCategory)
            if (dev.assistantAndPowerUpkeepMillions.isFinite() && dev.assistantAndPowerUpkeepMillions > 0.0) {
                nextRecurring[ExpenseCategory.OTHER] =
                    (nextRecurring[ExpenseCategory.OTHER] ?: 0.0) + dev.assistantAndPowerUpkeepMillions
            }
            return gov.copy(
                policyRecurringByCategory = nextRecurring,
                annualRealGrowthDelta = (gov.annualRealGrowthDelta + dev.annualRealGrowthDelta).coerceIn(-0.042, 0.042),
                revenueComplianceDelta = (gov.revenueComplianceDelta + dev.revenueComplianceDelta).coerceIn(-0.15, 0.25),
                energyProductionBonus = (gov.energyProductionBonus + (dev.resourceProductionBoosts[NationalResourceType.ENERGY] ?: 0.0)).coerceIn(-0.40, 0.65),
                allResourcesProductionBonus = (gov.allResourcesProductionBonus +
                    ((dev.resourceProductionBoosts[NationalResourceType.MANUFACTURED] ?: 0.0) +
                        (dev.resourceProductionBoosts[NationalResourceType.FOOD] ?: 0.0)) * 0.35)
                    .coerceIn(-0.20, 0.55)
            )
        }

        /**
         * Daily tick: advances all simulated-day construction orders for Factories, Power Plants,
         * and Infrastructure sectors, completing them cleanly when remainingDays hits 0.
         */
        fun stepDailyConstructions(state: GameState): GameState {
            var anyChanged = false
            val completedPlayerOrders = ArrayList<ConstructionOrder>()
            val updatedCountries = LinkedHashMap<String, CountrySimState>(state.countries.size)
            for ((id, country) in state.countries) {
                val orders = country.development.activeConstructions
                if (orders.isEmpty()) {
                    updatedCountries[id] = country
                    continue
                }
                anyChanged = true
                var dev = country.development
                val stillRunning = ArrayList<ConstructionOrder>(orders.size)
                for (order in orders) {
                    val nextRem = order.remainingDays - 1
                    if (nextRem > 0) {
                        stillRunning.add(order.copy(remainingDays = nextRem))
                    } else {
                        dev = applyCompletedConstruction(dev, order)
                        if (id == state.playerCountryId) {
                            completedPlayerOrders.add(order)
                        }
                    }
                }
                val recomputed = recomputeLiveMetrics(
                    dev.copy(activeConstructions = stillRunning),
                    country.populationState,
                    country.trade
                )
                updatedCountries[id] = country.copy(development = recomputed)
            }
            if (!anyChanged) return state
            var nextState = state.copy(countries = updatedCountries)
            for (order in completedPlayerOrders) {
                val prefix = when (order.category) {
                    ConstructionCategory.FACTORY -> "Fábrica concluída"
                    ConstructionCategory.POWER_PLANT -> "Usina inaugurada"
                    ConstructionCategory.INFRASTRUCTURE -> "Infraestrutura concluída"
                }
                nextState = ActionNotificationSystem.appendNotification(
                    state = nextState,
                    id = "ntf_bld_${order.orderId}",
                    date = state.calendar,
                    category = NotificationCategory.CONSTRUCAO,
                    outcome = NotificationOutcome.CONCLUIDO,
                    titlePt = "$prefix: ${order.labelPt}",
                    detailPt = "Obra finalizada após ${order.totalDays} dias e já operando na economia nacional.",
                    relatedCountryId = state.playerCountryId
                )
            }
            return nextState
        }

        private fun applyCompletedConstruction(
            dev: NationalDevelopmentState,
            order: ConstructionOrder
        ): NationalDevelopmentState = when (order.category) {
            ConstructionCategory.FACTORY -> {
                val type = FactoryType.fromStableId(order.targetStableId) ?: return dev
                dev.copy(
                    factories = dev.factories.map { u ->
                        if (u.type == type) u.copy(level = (u.level + 1).coerceAtMost(NationalDevConfig.MAX_FACTORY_LEVEL), isActive = true)
                        else u
                    }
                )
            }
            ConstructionCategory.POWER_PLANT -> {
                val type = PowerPlantType.fromStableId(order.targetStableId) ?: return dev
                dev.copy(
                    powerPlants = dev.powerPlants.map { u ->
                        if (u.type == type) u.copy(count = (u.count + 1).coerceAtMost(NationalDevConfig.MAX_POWER_PLANT_LEVEL))
                        else u
                    }
                )
            }
            ConstructionCategory.INFRASTRUCTURE -> {
                val sector = InfrastructureSector.fromStableId(order.targetStableId) ?: return dev
                dev.copy(
                    infrastructure = dev.infrastructure.map { u ->
                        if (u.sector == sector) u.copy(level = (u.level + 1).coerceAtMost(NationalDevConfig.MAX_INFRASTRUCTURE_LEVEL))
                        else u
                    }
                )
            }
        }

        /**
         * Monthly tick: updates Ecology index, applies assistant/power upkeep cleanly to treasury,
         * and refreshes live energy/industrial/export indices across all countries.
         */
        fun stepMonthlyNationalDevelopment(state: GameState, currentDate: SimCalendarDate): GameState {
            val unClimateActive = state.unitedNations.hasActiveGlobalMandate(UnResolutionType.UNGA_CLIMATE_ACCORD)
            val updated = LinkedHashMap<String, CountrySimState>(state.countries.size)
            for ((id, country) in state.countries) {
                val dev = country.development
                val factoryEco = dev.factories.sumOf { if (it.isActive) it.level * it.type.ecologyImpactPerLevel * 0.22 else 0.0 }
                val plantEco = dev.powerPlants.sumOf { it.count * it.type.ecologyImpactPerUnit * 0.28 }
                val ecoTaxBoost = (dev.taxProfile.ecoTaxRate - 0.04) * 3.8
                val sanitationBoost = (dev.infraState(InfrastructureSector.WATER_SANITATION).level - 1) * 0.14
                val assistantEco = dev.activeAssistants().sumOf { it.ecologyMonthlyBonus }
                val climateBoost = if (unClimateActive) 0.45 else 0.0

                val deltaEco = (factoryEco + plantEco + ecoTaxBoost + sanitationBoost + assistantEco + climateBoost)
                    .coerceIn(-2.8, 2.6)
                val nextEco = (dev.ecologyIndex + deltaEco).coerceIn(NationalDevConfig.ECOLOGY_MIN, NationalDevConfig.ECOLOGY_MAX)

                val recomputed = recomputeLiveMetrics(
                    dev.copy(ecologyIndex = nextEco),
                    country.populationState,
                    country.trade
                )
                updated[id] = country.copy(development = recomputed)
            }
            var nextState = state.copy(countries = updated)
            val playerAfter = state.playerCountryId?.let { updated[it] }
            if (playerAfter != null && playerAfter.development.energyEfficiencyFactor < 0.90) {
                val deficitMw = (playerAfter.development.energyDemandMw - playerAfter.development.energySupplyMw)
                    .coerceAtLeast(1.0).roundToInt()
                nextState = ActionNotificationSystem.appendNotification(
                    state = nextState,
                    id = "ntf_en_def_${currentDate.yearMonthKey}",
                    date = currentDate,
                    category = NotificationCategory.ECONOMIA,
                    outcome = NotificationOutcome.ALERTA,
                    titlePt = "Alerta de déficit energético (-$deficitMw MW)",
                    detailPt = "Consumo supera a geração elétrica. Construa novas usinas para evitar queda nas fábricas e no PIB.",
                    relatedCountryId = playerAfter.countryId
                )
            }
            return nextState
        }

        // ─── Presidential Command Executors ───────────────────────────────────────────────────────

        fun executeHireOrFireAssistant(
            state: GameState,
            playerId: String,
            assistantId: String,
            hire: Boolean
        ): Pair<GameState, PresidentialDecisionFeedback> {
            val country = state.countries[playerId]
                ?: return state to PresidentialDecisionFeedback(0L, false, "Governo inativo", "País inválido.")
            val assistant = PresidentialAssistant.fromStableId(assistantId)
                ?: return state to PresidentialDecisionFeedback(0L, false, "Assistente inválido", "Profissional não encontrado.")

            val active = country.development.activeAssistantIds
            if (hire) {
                if (assistantId in active) {
                    return state to PresidentialDecisionFeedback(0L, false, assistant.rolePt, "Este profissional já está contratado.")
                }
                if (active.size >= NationalDevConfig.MAX_ACTIVE_ASSISTANTS) {
                    return state to PresidentialDecisionFeedback(
                        0L,
                        false,
                        "Gabinete lotado (${active.size}/${NationalDevConfig.MAX_ACTIVE_ASSISTANTS})",
                        "Dispense um assistente antes de contratar outro."
                    )
                }
                val salary = computeAssistantMonthlySalary(country, assistant)
                val nextDev = recomputeLiveMetrics(
                    country.development.copy(activeAssistantIds = active + assistantId),
                    country.populationState,
                    country.trade
                )
                val nextCountries = LinkedHashMap(state.countries).apply { put(playerId, country.copy(development = nextDev)) }
                return state.copy(countries = nextCountries) to PresidentialDecisionFeedback(
                    0L,
                    true,
                    "${assistant.rolePt} contratado",
                    "${assistant.bonusSummaryPt}. Salário: ${EconomyConfig.formatOrbes(salary)}/mês."
                )
            } else {
                if (assistantId !in active) {
                    return state to PresidentialDecisionFeedback(0L, false, assistant.rolePt, "Este profissional não está no gabinete.")
                }
                val nextDev = recomputeLiveMetrics(
                    country.development.copy(activeAssistantIds = active.filterNot { it == assistantId }),
                    country.populationState,
                    country.trade
                )
                val nextCountries = LinkedHashMap(state.countries).apply { put(playerId, country.copy(development = nextDev)) }
                return state.copy(countries = nextCountries) to PresidentialDecisionFeedback(
                    0L,
                    true,
                    "${assistant.rolePt} dispensado",
                    "Vaga liberada no gabinete presidencial."
                )
            }
        }

        fun executeStartFactoryConstruction(
            state: GameState,
            playerId: String,
            factoryTypeId: String
        ): Pair<GameState, PresidentialDecisionFeedback> {
            val country = state.countries[playerId]
                ?: return state to PresidentialDecisionFeedback(0L, false, "Governo inativo", "País inválido.")
            val type = FactoryType.fromStableId(factoryTypeId)
                ?: return state to PresidentialDecisionFeedback(0L, false, "Fábrica inválida", "Tipo industrial desconhecido.")

            if (!canBuildFactory(type, country, state)) {
                return state to PresidentialDecisionFeedback(
                    0L,
                    false,
                    "${type.labelPt} bloqueada",
                    "Seu país não produz este recurso nativamente. Ative importação ou acordo comercial primeiro."
                )
            }
            val unit = country.development.factoryState(type)
            if (unit.level >= NationalDevConfig.MAX_FACTORY_LEVEL) {
                return state to PresidentialDecisionFeedback(0L, false, type.labelPt, "Nível máximo industrial atingido.")
            }
            if (country.development.activeOrderFor(ConstructionCategory.FACTORY, type.stableId) != null) {
                return state to PresidentialDecisionFeedback(0L, false, type.labelPt, "Já existe uma obra em andamento neste setor.")
            }

            val cost = computeFactoryBuildCost(country, type)
            if (country.economy.treasury < cost) {
                return state to PresidentialDecisionFeedback(
                    0L,
                    false,
                    "Tesouro insuficiente",
                    "Construir ${type.labelPt} exige ${EconomyConfig.formatOrbes(cost)}."
                )
            }

            val days = computeBuildDays(country, type.buildDays)
            val order = ConstructionOrder(
                orderId = "ord_fac_${type.stableId}_${state.tickCount}",
                category = ConstructionCategory.FACTORY,
                targetStableId = type.stableId,
                labelPt = "Fábrica · ${type.labelPt}",
                totalDays = days,
                remainingDays = days,
                startedDate = state.calendar
            )
            val nextEcon = country.economy.copy(treasury = max(0.0, country.economy.treasury - cost))
            val nextDev = country.development.copy(activeConstructions = country.development.activeConstructions + order)
            val nextCountries = LinkedHashMap(state.countries).apply {
                put(playerId, country.copy(economy = nextEcon, development = nextDev))
            }
            return state.copy(countries = nextCountries) to PresidentialDecisionFeedback(
                0L,
                true,
                "Obra iniciada · ${type.labelPt}",
                "Investimento de ${EconomyConfig.formatOrbes(cost)}. Conclusão em $days dias simulados."
            )
        }

        fun executeToggleFactoryActive(
            state: GameState,
            playerId: String,
            factoryTypeId: String
        ): Pair<GameState, PresidentialDecisionFeedback> {
            val country = state.countries[playerId]
                ?: return state to PresidentialDecisionFeedback(0L, false, "Governo inativo", "País inválido.")
            val type = FactoryType.fromStableId(factoryTypeId)
                ?: return state to PresidentialDecisionFeedback(0L, false, "Fábrica inválida", "Tipo industrial desconhecido.")
            val unit = country.development.factoryState(type)
            if (unit.level <= 0) {
                return state to PresidentialDecisionFeedback(0L, false, type.labelPt, "Construa ao menos 1 nível antes de operar.")
            }
            val nextActive = !unit.isActive
            val nextDev = recomputeLiveMetrics(
                country.development.copy(
                    factories = country.development.factories.map {
                        if (it.type == type) it.copy(isActive = nextActive) else it
                    }
                ),
                country.populationState,
                country.trade
            )
            val nextCountries = LinkedHashMap(state.countries).apply {
                put(playerId, country.copy(development = nextDev))
            }
            val msg = if (nextActive) "Produção retomada (+${(unit.level * type.energyDemandMw).roundToInt()} MW)."
            else "Fábrica pausada para economizar energia elétrica."
            return state.copy(countries = nextCountries) to PresidentialDecisionFeedback(
                0L,
                true,
                "${type.labelPt} · ${if (nextActive) "Ativa" else "Pausada"}",
                msg
            )
        }

        fun executeStartPowerPlantConstruction(
            state: GameState,
            playerId: String,
            plantTypeId: String
        ): Pair<GameState, PresidentialDecisionFeedback> {
            val country = state.countries[playerId]
                ?: return state to PresidentialDecisionFeedback(0L, false, "Governo inativo", "País inválido.")
            val type = PowerPlantType.fromStableId(plantTypeId)
                ?: return state to PresidentialDecisionFeedback(0L, false, "Usina inválida", "Tipo de usina desconhecido.")

            if (!canBuildPowerPlant(type, country, state)) {
                return state to PresidentialDecisionFeedback(
                    0L,
                    false,
                    "${type.labelPt} bloqueada",
                    "Requer reserva nativa ou importação comercial de Urânio."
                )
            }
            val unit = country.development.powerPlantState(type)
            if (unit.count >= NationalDevConfig.MAX_POWER_PLANT_LEVEL) {
                return state to PresidentialDecisionFeedback(0L, false, type.labelPt, "Capacidade máxima atingida para esta fonte.")
            }
            if (country.development.activeOrderFor(ConstructionCategory.POWER_PLANT, type.stableId) != null) {
                return state to PresidentialDecisionFeedback(0L, false, type.labelPt, "Já existe uma usina deste tipo em construção.")
            }

            val cost = computePowerPlantBuildCost(country, type)
            if (country.economy.treasury < cost) {
                return state to PresidentialDecisionFeedback(
                    0L,
                    false,
                    "Tesouro insuficiente",
                    "Construir ${type.labelPt} exige ${EconomyConfig.formatOrbes(cost)}."
                )
            }

            val days = computeBuildDays(country, type.buildDays)
            val order = ConstructionOrder(
                orderId = "ord_pwr_${type.stableId}_${state.tickCount}",
                category = ConstructionCategory.POWER_PLANT,
                targetStableId = type.stableId,
                labelPt = type.labelPt,
                totalDays = days,
                remainingDays = days,
                startedDate = state.calendar
            )
            val nextEcon = country.economy.copy(treasury = max(0.0, country.economy.treasury - cost))
            val nextDev = country.development.copy(activeConstructions = country.development.activeConstructions + order)
            val nextCountries = LinkedHashMap(state.countries).apply {
                put(playerId, country.copy(economy = nextEcon, development = nextDev))
            }
            return state.copy(countries = nextCountries) to PresidentialDecisionFeedback(
                0L,
                true,
                "Obra energética · ${type.labelPt}",
                "+${NationalDevConfig.formatMw(type.outputMwPerUnit)} em $days dias (${EconomyConfig.formatOrbes(cost)})."
            )
        }

        fun executeDecommissionPowerPlant(
            state: GameState,
            playerId: String,
            plantTypeId: String
        ): Pair<GameState, PresidentialDecisionFeedback> {
            val country = state.countries[playerId]
                ?: return state to PresidentialDecisionFeedback(0L, false, "Governo inativo", "País inválido.")
            val type = PowerPlantType.fromStableId(plantTypeId)
                ?: return state to PresidentialDecisionFeedback(0L, false, "Usina inválida", "Tipo de usina desconhecido.")
            val unit = country.development.powerPlantState(type)
            if (unit.count <= 0) {
                return state to PresidentialDecisionFeedback(0L, false, type.labelPt, "Nenhuma unidade ativa para desativar.")
            }
            val nextDev = recomputeLiveMetrics(
                country.development.copy(
                    powerPlants = country.development.powerPlants.map {
                        if (it.type == type) it.copy(count = it.count - 1) else it
                    }
                ),
                country.populationState,
                country.trade
            )
            val nextCountries = LinkedHashMap(state.countries).apply {
                put(playerId, country.copy(development = nextDev))
            }
            return state.copy(countries = nextCountries) to PresidentialDecisionFeedback(
                0L,
                true,
                "${type.labelPt} desativada",
                "1 unidade removida da matriz elétrica."
            )
        }

        fun executeStartInfrastructureUpgrade(
            state: GameState,
            playerId: String,
            sectorId: String
        ): Pair<GameState, PresidentialDecisionFeedback> {
            val country = state.countries[playerId]
                ?: return state to PresidentialDecisionFeedback(0L, false, "Governo inativo", "País inválido.")
            val sector = InfrastructureSector.fromStableId(sectorId)
                ?: return state to PresidentialDecisionFeedback(0L, false, "Infraestrutura inválida", "Setor desconhecido.")
            val current = country.development.infraState(sector)
            if (current.level >= NationalDevConfig.MAX_INFRASTRUCTURE_LEVEL) {
                return state to PresidentialDecisionFeedback(0L, false, sector.labelPt, "Nível máximo de infraestrutura atingido.")
            }
            if (country.development.activeOrderFor(ConstructionCategory.INFRASTRUCTURE, sector.stableId) != null) {
                return state to PresidentialDecisionFeedback(0L, false, sector.labelPt, "Obra já em andamento neste setor.")
            }
            val cost = computeInfrastructureBuildCost(country, sector)
            if (country.economy.treasury < cost) {
                return state to PresidentialDecisionFeedback(
                    0L,
                    false,
                    "Tesouro insuficiente",
                    "Expandir ${sector.labelPt} exige ${EconomyConfig.formatOrbes(cost)}."
                )
            }
            val days = computeBuildDays(country, sector.buildDays)
            val order = ConstructionOrder(
                orderId = "ord_inf_${sector.stableId}_${state.tickCount}",
                category = ConstructionCategory.INFRASTRUCTURE,
                targetStableId = sector.stableId,
                labelPt = sector.labelPt,
                totalDays = days,
                remainingDays = days,
                startedDate = state.calendar
            )
            val nextEcon = country.economy.copy(treasury = max(0.0, country.economy.treasury - cost))
            val nextDev = country.development.copy(activeConstructions = country.development.activeConstructions + order)
            val nextCountries = LinkedHashMap(state.countries).apply {
                put(playerId, country.copy(economy = nextEcon, development = nextDev))
            }
            return state.copy(countries = nextCountries) to PresidentialDecisionFeedback(
                0L,
                true,
                "Obra pública · ${sector.labelPt}",
                "Nível ${current.level + 1} concluído em $days dias (${EconomyConfig.formatOrbes(cost)})."
            )
        }

        /**
         * Updates the country's Granular Tax Profile immediately in UI preview & state;
         * revenue, trade tariffs, and economic effects settle cleanly on the monthly fiscal close.
         */
        fun executeUpdateTaxProfile(
            state: GameState,
            playerId: String,
            newProfile: GranularTaxProfile
        ): Pair<GameState, PresidentialDecisionFeedback> {
            val country = state.countries[playerId]
                ?: return state to PresidentialDecisionFeedback(0L, false, "Governo inativo", "País inválido.")
            val clean = newProfile.sanitized()
            val compositeTax = clean.effectiveCompositeTaxRate()
            val nextDev = recomputeLiveMetrics(
                country.development.copy(taxProfile = clean),
                country.populationState,
                country.trade.copy(tariffRate = clean.importTariffRate.coerceIn(TradeConfig.MIN_TARIFF_RATE, TradeConfig.MAX_TARIFF_RATE))
            )
            val nextTrade = country.trade.copy(
                tariffRate = clean.importTariffRate.coerceIn(TradeConfig.MIN_TARIFF_RATE, TradeConfig.MAX_TARIFF_RATE)
            )
            val govMods = GovernmentSystem.computeEconomicModifiers(country.government)
            val devMods = computeEngineModifiers(country.copy(development = nextDev, trade = nextTrade), state)
            val combinedMods = combineEconomicModifiers(govMods, devMods)
            val previewRev = EconomySystem.previewMonthlyRevenue(country.economy, compositeTax, combinedMods)
            val nextEcon = country.economy.copy(
                taxRate = compositeTax,
                revenue = previewRev,
                budgetBalance = previewRev.total - country.economy.expenses.total
            )
            val nextCountries = LinkedHashMap(state.countries).apply {
                put(playerId, country.copy(economy = nextEcon, trade = nextTrade, development = nextDev))
            }
            return state.copy(countries = nextCountries) to PresidentialDecisionFeedback(
                0L,
                true,
                "Reforma Tributária Salva",
                "Nova alíquota efetiva ${EconomyConfig.formatPercent(compositeTax)} aplicada no fechamento mensal."
            )
        }
    }
}
