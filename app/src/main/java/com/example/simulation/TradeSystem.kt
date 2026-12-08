package com.example.simulation

import com.example.geo.Country
import com.example.geo.GeoMath
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Stage 6 Trade, World Market, Imports & Exports System registered on SimSystemPhase.TRADE.
 *
 * Official monthly execution sequence in TickSystemRegistry:
 *   1) SimSystemPhase.ECONOMY (order 2):
 *      Computes monthly production (with Stage 3 bonuses) & population-driven consumption
 *      (with Stage 4 PopulationState), applies bounded Stage 6 TradeEconomicModifiers
 *      (essential-goods inflation pressure, competitiveness growth delta, prior-month tariff
 *      fiscal revenue), and holds resource stocks as openingStock for atomic clearing.
 *   2) SimSystemPhase.GOVERNMENT (order 3): Advances policy durations, cooldowns & budgets.
 *   3) SimSystemPhase.POPULATION (order 4): Advances demographics & applies TradeSocialModifiers.
 *   4) SimSystemPhase.POLITICS (order 5): Advances approval/stability/trust/legitimacy.
 *   5) SimSystemPhase.TRADE (order 7):
 *      Executes strictly ONCE per calendar month (guarded by lastTradeProcessedYearMonth):
 *      - Aggregates global supply/demand and updates World Reference Prices (bounded & smooth).
 *      - Matches bilateral imports/exports deterministically respecting reserve floors,
 *        logistics capacity, and buyer treasury solvency (no infinite goods or money).
 *      - Transfers physical units and treasury balances atomically with zero duplication.
 *      - Enforces exact stock conservation:
 *          closingStock == openingStock + production + importedQty - actualConsumption - exportedQty
 *      - Updates domestic prices with real calculated causes, top partners, and compact history.
 */
class TradeSystem : SimTickSystem {

    override val phase: SimSystemPhase = SimSystemPhase.TRADE
    override val systemId: String = "world_trade_v1"

    override fun onTick(state: GameState, context: SimTickContext): GameState {
        val currentYm = context.currentDate.yearMonthKey
        if (!context.isNewMonth) return state
        if (state.worldMarket.lastTradeProcessedYearMonth >= currentYm) return state
        if (state.countries.isEmpty()) return state

        return stepMonthlyWorldTrade(state, currentYm)
    }

    companion object {

        /**
         * Creates deterministic initial TradeState anchored 1:1 to a map Country, reusing its
         * real projected coordinates (via GeoMath.invert) and EconomyState.resources stocks.
         */
        fun createInitialTradeState(
            country: Country,
            economy: EconomyState,
            government: GovernmentState,
            initialYearMonth: Int = SimCalendarDate.INITIAL.yearMonthKey
        ): TradeState {
            val (lonDeg, latDeg) = GeoMath.invert(
                GeoMath.DEFAULT_K,
                GeoMath.DEFAULT_DX,
                GeoMath.DEFAULT_DY,
                country.labelX,
                country.labelY
            )
            val safeLat = if (latDeg.isFinite()) latDeg.toDouble().coerceIn(-89.0, 89.0) else country.lat.toDouble().coerceIn(-89.0, 89.0)
            val safeLon = if (lonDeg.isFinite()) lonDeg.toDouble().coerceIn(-180.0, 180.0) else 0.0
            return buildInitialTradeState(
                countryId = country.id,
                economy = economy,
                government = government,
                geoLat = safeLat,
                geoLon = safeLon,
                continent = country.continent,
                initialYearMonth = initialYearMonth
            )
        }

        /**
         * Safe fallback TradeState initializer for save migration or countries without map metadata.
         */
        fun createFallbackTradeState(
            countryId: String,
            economy: EconomyState,
            government: GovernmentState,
            initialYearMonth: Int = SimCalendarDate.INITIAL.yearMonthKey
        ): TradeState = buildInitialTradeState(
            countryId = countryId,
            economy = economy,
            government = government,
            geoLat = 0.0,
            geoLon = 0.0,
            continent = "",
            initialYearMonth = initialYearMonth
        )

        private fun buildInitialTradeState(
            countryId: String,
            economy: EconomyState,
            government: GovernmentState,
            geoLat: Double,
            geoLon: Double,
            continent: String,
            initialYearMonth: Int
        ): TradeState {
            val resByType = economy.resources.associateBy { it.type }
            val markets = ArrayList<CommodityMarketState>(NationalResourceType.entries.size)
            val priceHist = LinkedHashMap<NationalResourceType, List<CommodityPricePoint>>(NationalResourceType.entries.size)

            for (type in NationalResourceType.entries) {
                val res = resByType[type]
                val stock = sanitizeNonNegative(res?.stock ?: 0.0)
                val prod = sanitizeNonNegative(res?.monthlyProduction ?: 0.0)
                val cons = sanitizeNonNegative(res?.monthlyConsumption ?: 0.0)
                val ratio = if (cons > 1e-6) prod / cons else 1.0
                val initPrice = (type.baseUnitValueMillions * (1.0 + (1.0 - ratio).coerceIn(-0.22, 0.25) * 0.45))
                    .coerceIn(TradeConfig.minDomesticPrice(type), TradeConfig.maxDomesticPrice(type))
                val status = classifySupplyStatus(stock, cons, shortageQty = 0.0)
                markets.add(
                    CommodityMarketState(
                        type = type,
                        stance = TradeStance.AUTO,
                        domesticPrice = initPrice,
                        previousDomesticPrice = initPrice,
                        openingStock = stock,
                        closingStock = stock,
                        productionLastMonth = prod,
                        desiredConsumptionLastMonth = cons,
                        actualConsumptionLastMonth = cons,
                        importedQty = 0.0,
                        exportedQty = 0.0,
                        shortageQty = 0.0,
                        surplusQty = max(0.0, prod - cons),
                        supplyStatus = status,
                        lastPriceCausePt = "Equilíbrio inicial de cenário"
                    )
                )
                priceHist[type] = listOf(
                    CommodityPricePoint(
                        yearMonth = initialYearMonth,
                        domesticPrice = initPrice,
                        worldPrice = type.baseUnitValueMillions,
                        causePt = "Início do cenário ORBE"
                    )
                )
            }

            return TradeState(
                countryId = countryId,
                tariffRate = TradeConfig.DEFAULT_TARIFF_RATE,
                geoLat = geoLat,
                geoLon = geoLon,
                continent = continent,
                monthlyLogisticsCapacity = computeMonthlyLogisticsCapacity(economy, government),
                logisticsUsedLastMonth = 0.0,
                exportsValueLastMonth = 0.0,
                importsValueLastMonth = 0.0,
                transportPaidLastMonth = 0.0,
                tariffCollectedLastMonth = 0.0,
                tradeBalanceLastMonth = 0.0,
                markets = markets,
                topPartners = emptyList(),
                recentTransactions = emptyList(),
                priceHistory = priceHist,
                recentEvents = emptyList(),
                lastTradeProcessedYearMonth = initialYearMonth,
                tradeVersion = TradeConfig.TRADE_VERSION,
                dataOrigin = TradeConfig.DATA_ORIGIN
            )
        }

        /**
         * Creates deterministic initial WorldMarketState aggregated from all countries.
         */
        fun createInitialWorldMarket(
            countries: Map<String, CountrySimState>,
            initialYearMonth: Int = SimCalendarDate.INITIAL.yearMonthKey
        ): WorldMarketState {
            val commodities = NationalResourceType.entries.map { type ->
                var supply = 0.0
                var demand = 0.0
                for (c in countries.values) {
                    val res = c.economy.resources.firstOrNull { it.type == type } ?: continue
                    supply += sanitizeNonNegative(res.monthlyProduction)
                    demand += sanitizeNonNegative(res.monthlyConsumption)
                }
                WorldCommodityState(
                    type = type,
                    referencePrice = type.baseUnitValueMillions,
                    previousReferencePrice = type.baseUnitValueMillions,
                    globalSupply = supply,
                    globalDemand = demand,
                    globalTradedVolume = 0.0,
                    lastCausePt = "Preço de referência inicial"
                )
            }
            val seedHistory = WorldMarketHistoryEntry(
                yearMonth = initialYearMonth,
                referencePrices = commodities.associate { it.type to it.referencePrice },
                totalTradeValue = 0.0,
                transactionCount = 0
            )
            return WorldMarketState(
                commodities = commodities,
                totalGlobalTradeVolumeValue = 0.0,
                totalGlobalTransactions = 0,
                lastTradeProcessedYearMonth = initialYearMonth,
                history = listOf(seedHistory),
                tradeVersion = TradeConfig.TRADE_VERSION
            )
        }

        /**
         * Computes bounded economic modifiers passed into Stage 2 EconomySystem.
         * - Essential goods price elevation & shortages gently raise inflation.
         * - Healthy trade balance & supply adequacy gently lift real growth.
         * - Prior-month settled import tariffs feed fiscal revenue ONCE without duplicating trade value.
         */
        fun computeEconomicModifiers(trade: TradeState, annualGdp: Double): TradeEconomicModifiers {
            var essentialPriceRatioSum = 0.0
            var essentialCount = 0
            var essentialShortageRatio = 0.0

            for (m in trade.markets) {
                if (m.type.isEssential) {
                    val ratio = if (m.type.baseUnitValueMillions > 1e-6) {
                        m.domesticPrice / m.type.baseUnitValueMillions
                    } else 1.0
                    essentialPriceRatioSum += ratio
                    essentialCount++
                    if (m.desiredConsumptionLastMonth > 1e-6 && m.shortageQty > 0.0) {
                        essentialShortageRatio += (m.shortageQty / m.desiredConsumptionLastMonth).coerceIn(0.0, 1.0)
                    }
                }
            }

            val avgEssPriceRatio = if (essentialCount > 0) essentialPriceRatioSum / essentialCount else 1.0
            val avgEssShortage = if (essentialCount > 0) essentialShortageRatio / essentialCount else 0.0

            val inflationDelta = (
                (avgEssPriceRatio - 1.0) * 0.016 +
                    avgEssShortage * 0.024 +
                    max(0.0, trade.tariffRate - 0.08) * 0.030
                ).coerceIn(TradeConfig.MIN_TRADE_INFLATION_DELTA, TradeConfig.MAX_TRADE_INFLATION_DELTA)

            val monthlyGdp = max(annualGdp, EconomyConfig.MIN_GDP_MILLIONS) / 12.0
            val balanceShare = (trade.tradeBalanceLastMonth / monthlyGdp).coerceIn(-0.20, 0.20)
            val growthDelta = (balanceShare * 0.040 - avgEssShortage * 0.014)
                .coerceIn(TradeConfig.MIN_TRADE_GROWTH_DELTA, TradeConfig.MAX_TRADE_GROWTH_DELTA)

            val tariffRev = sanitizeNonNegative(trade.tariffCollectedLastMonth)
                .coerceAtMost(monthlyGdp * 0.04)

            return TradeEconomicModifiers(
                annualInflationDelta = inflationDelta,
                annualRealGrowthDelta = growthDelta,
                monthlyTariffRevenue = tariffRev
            )
        }

        /**
         * Computes bounded social modifiers passed into Stage 4 PopulationSystem.
         * Essential-goods shortages and elevated food/energy prices gradually erode living standard
         * and push poverty up; abundant affordable essentials give a modest lift.
         */
        fun computeSocialModifiers(trade: TradeState): TradeSocialModifiers {
            var essPriceRatio = 0.0
            var essShortage = 0.0
            var essCount = 0
            for (m in trade.markets) {
                if (m.type.isEssential) {
                    essPriceRatio += (m.domesticPrice / max(m.type.baseUnitValueMillions, 1e-6))
                    if (m.desiredConsumptionLastMonth > 1e-6) {
                        essShortage += (m.shortageQty / m.desiredConsumptionLastMonth).coerceIn(0.0, 1.0)
                    }
                    essCount++
                }
            }
            if (essCount == 0) return TradeSocialModifiers()
            val avgPriceRatio = essPriceRatio / essCount
            val avgShortage = essShortage / essCount

            val livingDelta = ((1.0 - avgPriceRatio) * 2.2 - avgShortage * 5.0)
                .coerceIn(TradeConfig.MIN_TRADE_LIVING_DELTA, TradeConfig.MAX_TRADE_LIVING_DELTA)
            val povertyDelta = (max(0.0, avgPriceRatio - 1.05) * 2.8 + avgShortage * 4.2)
                .coerceIn(0.0, TradeConfig.MAX_TRADE_POVERTY_DELTA)

            return TradeSocialModifiers(
                livingStandardDelta = livingDelta,
                povertyRateDelta = povertyDelta,
                essentialShortageSeverity = avgShortage
            )
        }

        /**
         * Computes a non-duplicative political signal for Stage 5 PoliticalSystem:
         * - Productive Sector reacts to trade competitiveness & export balance.
         * - Workers react mildly to direct supply shortages (inflation & living standard are
         *   already read separately by PoliticalSystem, so this stays tightly bounded).
         */
        fun computePoliticalModifiers(trade: TradeState, annualGdp: Double): TradePoliticalModifiers {
            val monthlyGdp = max(annualGdp, EconomyConfig.MIN_GDP_MILLIONS) / 12.0
            val balanceShare = (trade.tradeBalanceLastMonth / monthlyGdp).coerceIn(-0.18, 0.18)
            val prodDelta = (balanceShare * 2.4).coerceIn(-0.45, 0.45)

            var essShortage = 0.0
            var essCount = 0
            for (m in trade.markets) {
                if (m.type.isEssential && m.desiredConsumptionLastMonth > 1e-6) {
                    essShortage += (m.shortageQty / m.desiredConsumptionLastMonth).coerceIn(0.0, 1.0)
                    essCount++
                }
            }
            val avgShortage = if (essCount > 0) essShortage / essCount else 0.0
            val supplyDelta = (-avgShortage * 0.85).coerceIn(-0.60, 0.0)

            val netWeighted = supplyDelta * PoliticalConfig.WEIGHT_WORKERS + prodDelta * PoliticalConfig.WEIGHT_PRODUCTIVE_SECTOR
            val label = when {
                avgShortage > 0.05 -> "Escassez no abastecimento essencial"
                balanceShare > 0.025 -> "Superávit comercial"
                balanceShare < -0.035 -> "Déficit na balança comercial"
                else -> null
            }
            return TradePoliticalModifiers(
                productiveCompetitivenessDelta = prodDelta,
                supplySecurityDelta = supplyDelta,
                factorLabelPt = label,
                factorImpact = netWeighted
            )
        }

        /**
         * Computes monthly physical trade logistics capacity from country scale + Stage 3
         * Infrastructure ministry priority & active maintenance policy.
         */
        fun computeMonthlyLogisticsCapacity(economy: EconomyState, government: GovernmentState): Double {
            var totalDomesticActivity = 0.0
            for (r in economy.resources) {
                totalDomesticActivity += sanitizeNonNegative(r.monthlyProduction) + sanitizeNonNegative(r.monthlyConsumption)
            }
            val infraPrio = government.ministryState(MinistryId.INFRASTRUCTURE_TRANSPORT)?.priority ?: MinistryPriority.NORMAL
            val prioMult = when (infraPrio) {
                MinistryPriority.LOW -> 0.88
                MinistryPriority.NORMAL -> 1.00
                MinistryPriority.HIGH -> 1.15
            }
            val policyMult = if ("policy_infra_maintenance" in government.activePolicyIds) 1.12 else 1.0
            return sanitizeNonNegative((totalDomesticActivity * 0.42 + 10.0) * prioMult * policyMult)
        }

        /**
         * Real spherical distance (Haversine km) derived from verified map centroid coordinates.
         */
        fun computeHaversineKm(lat1: Double, lon1: Double, lat2: Double, lon2: Double): Double {
            val r = 6371.0
            val dLat = (lat2 - lat1) * PI / 180.0
            val dLon = (lon2 - lon1) * PI / 180.0
            val a = sin(dLat * 0.5) * sin(dLat * 0.5) +
                cos(lat1 * PI / 180.0) * cos(lat2 * PI / 180.0) *
                sin(dLon * 0.5) * sin(dLon * 0.5)
            val c = 2.0 * atan2(sqrt(a.coerceIn(0.0, 1.0)), sqrt((1.0 - a).coerceIn(0.0, 1.0)))
            return r * c
        }

        /**
         * Deterministic freight cost fraction [3%..11%] using verified coordinates and continent.
         */
        fun computeFreightRate(buyer: TradeState, seller: TradeState): Double {
            val hasCoords = (abs(buyer.geoLat) > 0.01 || abs(buyer.geoLon) > 0.01) &&
                (abs(seller.geoLat) > 0.01 || abs(seller.geoLon) > 0.01)
            val distNorm = if (hasCoords) {
                (computeHaversineKm(buyer.geoLat, buyer.geoLon, seller.geoLat, seller.geoLon) / 18_000.0)
                    .coerceIn(0.0, 1.0)
            } else {
                0.45
            }
            val sameContinentBonus = if (buyer.continent.isNotBlank() && buyer.continent == seller.continent) -0.012 else 0.0
            return (0.040 + distNorm * 0.072 + sameContinentBonus)
                .coerceIn(TradeConfig.MIN_FREIGHT_RATE, TradeConfig.MAX_FREIGHT_RATE)
        }

        /**
         * Runs the full deterministic monthly World Market & bilateral clearing pass across all
         * countries, updating stocks, treasuries, domestic/world prices, partners, and history.
         */
        fun stepMonthlyWorldTrade(state: GameState, yearMonth: Int): GameState {
            val sortedIds = state.countries.keys.sorted()
            val countryCount = sortedIds.size
            if (countryCount == 0) return state

            // Mutable working buffers per country (deterministic, single-pass, zero GC churn)
            class WorkingCountry(
                val id: String,
                val base: CountrySimState,
                val sanitizedTrade: TradeState,
                val resMap: LinkedHashMap<NationalResourceType, ResourceState>,
                val openingStock: DoubleArray,
                val production: DoubleArray,
                val desiredCons: DoubleArray,
                val importedQty: DoubleArray,
                val exportedQty: DoubleArray,
                val importFreightWeighted: DoubleArray,
                var remainingLogistics: Double,
                val totalLogisticsCap: Double,
                var remainingImportBudget: Double,
                var treasuryDelta: Double = 0.0,
                var exportsValue: Double = 0.0,
                var importsValue: Double = 0.0,
                var transportPaid: Double = 0.0,
                var tariffCollected: Double = 0.0,
                val partnerExports: LinkedHashMap<String, Double> = LinkedHashMap(),
                val partnerImports: LinkedHashMap<String, Double> = LinkedHashMap(),
                val newTransactions: ArrayList<TradeTransaction> = ArrayList()
            ) {
                val isParticipating: Boolean
                    get() = base.economy.gdp >= EconomyConfig.MIN_GDP_MILLIONS && base.economy.resources.isNotEmpty()
            }

            val types = NationalResourceType.entries
            val typeCount = types.size
            val workers = LinkedHashMap<String, WorkingCountry>(countryCount)

            for (id in sortedIds) {
                val c = state.countries[id] ?: continue
                val cleanTrade = sanitizeTradeState(c.trade, c.economy, c.government)
                val resMap = LinkedHashMap<NationalResourceType, ResourceState>(typeCount)
                for (r in c.economy.resources) {
                    resMap[r.type] = r
                }
                val openArr = DoubleArray(typeCount)
                val prodArr = DoubleArray(typeCount)
                val consArr = DoubleArray(typeCount)
                for (tIdx in 0 until typeCount) {
                    val t = types[tIdx]
                    val r = resMap[t]
                    openArr[tIdx] = sanitizeNonNegative(r?.stock ?: 0.0)
                    prodArr[tIdx] = sanitizeNonNegative(r?.monthlyProduction ?: 0.0)
                    consArr[tIdx] = sanitizeNonNegative(r?.monthlyConsumption ?: 0.0)
                }
                val logCap = computeMonthlyLogisticsCapacity(c.economy, c.government)
                val importBudget = sanitizeNonNegative(c.economy.treasury * TradeConfig.MAX_TREASURY_IMPORT_SHARE)
                workers[id] = WorkingCountry(
                    id = id,
                    base = c,
                    sanitizedTrade = cleanTrade,
                    resMap = resMap,
                    openingStock = openArr,
                    production = prodArr,
                    desiredCons = consArr,
                    importedQty = DoubleArray(typeCount),
                    exportedQty = DoubleArray(typeCount),
                    importFreightWeighted = DoubleArray(typeCount),
                    remainingLogistics = logCap,
                    totalLogisticsCap = logCap,
                    remainingImportBudget = importBudget
                )
            }

            // 1) Compute Global Supply, Global Demand, and updated World Reference Price per commodity
            val prevWorld = state.worldMarket
            val nextWorldPrices = DoubleArray(typeCount)
            val worldSupplyArr = DoubleArray(typeCount)
            val worldDemandArr = DoubleArray(typeCount)
            val worldTradedArr = DoubleArray(typeCount)
            val worldCauseArr = Array(typeCount) { "Mercado mundial equilibrado" }

            for (tIdx in 0 until typeCount) {
                val type = types[tIdx]
                var gSupply = 0.0
                var gDemand = 0.0
                for (w in workers.values) {
                    if (!w.isParticipating) continue
                    val avail = w.openingStock[tIdx] + w.production[tIdx]
                    val stance = w.sanitizedTrade.marketFor(type).stance
                    val minRes = reserveFloorFor(type, stance, w.desiredCons[tIdx])
                    gSupply += w.production[tIdx] + max(0.0, avail - w.desiredCons[tIdx] - minRes) * 0.25
                    gDemand += w.desiredCons[tIdx]
                }
                worldSupplyArr[tIdx] = gSupply
                worldDemandArr[tIdx] = gDemand

                val prevPrice = prevWorld.commodityFor(type).referencePrice
                    .takeIf { it.isFinite() && it > 0.0 }
                    ?.coerceIn(TradeConfig.minWorldPrice(type), TradeConfig.maxWorldPrice(type))
                    ?: type.baseUnitValueMillions

                val imbalance = if (gDemand > 1e-6) ((gDemand - gSupply) / gDemand).coerceIn(-0.65, 0.65) else 0.0
                val targetPrice = (type.baseUnitValueMillions * (1.0 + imbalance * 0.72))
                    .coerceIn(TradeConfig.minWorldPrice(type), TradeConfig.maxWorldPrice(type))
                val maxStep = prevPrice * TradeConfig.MAX_WORLD_PRICE_STEP_FRACTION
                val delta = ((targetPrice - prevPrice) * 0.28).coerceIn(-maxStep, maxStep)
                val nextPrice = (prevPrice + delta).coerceIn(TradeConfig.minWorldPrice(type), TradeConfig.maxWorldPrice(type))
                nextWorldPrices[tIdx] = nextPrice

                val deltaFrac = if (prevPrice > 1e-6) (nextPrice - prevPrice) / prevPrice else 0.0
                worldCauseArr[tIdx] = when {
                    imbalance > 0.08 -> "Escassez global (demanda > oferta)"
                    imbalance < -0.08 -> "Excedente global de oferta"
                    deltaFrac >= 0.015 -> "Demanda mundial aquecida"
                    deltaFrac <= -0.015 -> "Acomodação da oferta mundial"
                    else -> "Mercado mundial equilibrado"
                }
            }

            // 2) Deterministic Bilateral Market Clearing per commodity
            //    Guarantee: every physical unit traded at most ONCE; buyer treasury never goes negative;
            //    seller never exports below its configured reserve floor.
            var totalGlobalTradeValue = 0.0
            var totalGlobalTransactions = 0

            for (tIdx in 0 until typeCount) {
                val type = types[tIdx]
                val worldRef = nextWorldPrices[tIdx]

                // Build deterministic lists of exporters (surplus above reserve floor) and importers (deficit or low buffer)
                class Offer(val w: WorkingCountry, var remainingQty: Double, val askPrice: Double)
                class Bid(val w: WorkingCountry, var remainingQty: Double, val urgency: Double)

                val sellers = ArrayList<Offer>()
                val buyers = ArrayList<Bid>()

                for (w in workers.values) {
                    if (!w.isParticipating || w.remainingLogistics <= TradeConfig.MIN_TRADE_QTY) continue
                    val market = w.sanitizedTrade.marketFor(type)
                    val avail = w.openingStock[tIdx] + w.production[tIdx]
                    val cons = w.desiredCons[tIdx]
                    val minReserve = reserveFloorFor(type, market.stance, cons)
                    val exportable = max(0.0, avail - cons - minReserve)

                    if (exportable > TradeConfig.MIN_TRADE_QTY) {
                        val askPrice = (market.domesticPrice * 0.45 + worldRef * 0.55)
                            .coerceIn(TradeConfig.minWorldPrice(type), TradeConfig.maxWorldPrice(type))
                        sellers.add(Offer(w, exportable, askPrice))
                    } else {
                        val targetBuffer = if (type.isEssential) cons * 1.4 else cons * 0.9
                        val urgentDeficit = max(0.0, cons - avail)
                        val desiredReplenish = max(0.0, (cons + targetBuffer) - avail)
                        val importNeed = if (urgentDeficit > TradeConfig.MIN_TRADE_QTY) {
                            desiredReplenish
                        } else if (avail < cons + targetBuffer * 0.65) {
                            desiredReplenish * 0.55
                        } else {
                            0.0
                        }
                        if (importNeed > TradeConfig.MIN_TRADE_QTY && w.remainingImportBudget > 0.01) {
                            val urgencyScore = if (cons > 1e-6) urgentDeficit / cons + (if (type.isEssential) 1.0 else 0.0) else 0.0
                            buyers.add(Bid(w, importNeed, urgencyScore))
                        }
                    }
                }

                if (sellers.isEmpty() || buyers.isEmpty()) continue

                // Deterministic ordering: most urgent buyers first, cheapest/largest sellers first
                buyers.sortWith(compareByDescending<Bid> { it.urgency }.thenBy { it.w.id })
                sellers.sortWith(compareBy<Offer> { it.askPrice }.thenByDescending { it.remainingQty }.thenBy { it.w.id })

                for (bid in buyers) {
                    val buyer = bid.w
                    if (bid.remainingQty <= TradeConfig.MIN_TRADE_QTY ||
                        buyer.remainingLogistics <= TradeConfig.MIN_TRADE_QTY ||
                        buyer.remainingImportBudget <= 0.01
                    ) continue

                    // Rank eligible sellers for this buyer by landed cost (price + real freight), breaking ties deterministically by id
                    val candidateSellers = sellers
                        .filter { it.w.id != buyer.id && it.remainingQty > TradeConfig.MIN_TRADE_QTY && it.w.remainingLogistics > TradeConfig.MIN_TRADE_QTY }
                        .sortedWith(
                            compareBy<Offer> { it.askPrice * (1.0 + computeFreightRate(buyer.sanitizedTrade, it.w.sanitizedTrade)) }
                                .thenBy { it.w.id }
                        )

                    for (offer in candidateSellers) {
                        if (bid.remainingQty <= TradeConfig.MIN_TRADE_QTY ||
                            buyer.remainingLogistics <= TradeConfig.MIN_TRADE_QTY ||
                            buyer.remainingImportBudget <= 0.01
                        ) break

                        val seller = offer.w
                        if (offer.remainingQty <= TradeConfig.MIN_TRADE_QTY ||
                            seller.remainingLogistics <= TradeConfig.MIN_TRADE_QTY
                        ) continue

                        val freightRate = computeFreightRate(buyer.sanitizedTrade, seller.sanitizedTrade)
                        val unitPrice = ((offer.askPrice + worldRef) * 0.5)
                            .coerceIn(TradeConfig.minWorldPrice(type), TradeConfig.maxWorldPrice(type))
                        val unitOutlayForBuyer = unitPrice * (1.0 + freightRate)
                        if (unitOutlayForBuyer <= 1e-9) continue

                        val maxAffordableQty = buyer.remainingImportBudget / unitOutlayForBuyer
                        val qty = minOf(
                            bid.remainingQty,
                            offer.remainingQty,
                            buyer.remainingLogistics,
                            seller.remainingLogistics,
                            maxAffordableQty
                        )
                        if (qty <= TradeConfig.MIN_TRADE_QTY) continue

                        val goodsValue = qty * unitPrice
                        val transportCost = goodsValue * freightRate
                        val totalPaid = goodsValue + transportCost
                        val effectiveTariff = if (DiplomacySystem.hasActiveTradeAgreement(state.diplomacy, buyer.id, seller.id, state.calendar.yearMonthKey)) {
                            buyer.sanitizedTrade.tariffRate * DiplomacyConfig.TRADE_TARIFF_DISCOUNT_FACTOR
                        } else buyer.sanitizedTrade.tariffRate
                        val tariffAmount = goodsValue * effectiveTariff

                        // Atomic single-pass deduction & settlement (ZERO duplication)
                        bid.remainingQty -= qty
                        offer.remainingQty -= qty
                        buyer.remainingLogistics = max(0.0, buyer.remainingLogistics - qty)
                        seller.remainingLogistics = max(0.0, seller.remainingLogistics - qty)
                        buyer.remainingImportBudget = max(0.0, buyer.remainingImportBudget - totalPaid)

                        buyer.importedQty[tIdx] += qty
                        buyer.importFreightWeighted[tIdx] += qty * freightRate
                        seller.exportedQty[tIdx] += qty

                        buyer.treasuryDelta -= totalPaid
                        seller.treasuryDelta += goodsValue

                        buyer.importsValue += goodsValue
                        buyer.transportPaid += transportCost
                        buyer.tariffCollected += tariffAmount
                        seller.exportsValue += goodsValue

                        buyer.partnerImports[seller.id] = (buyer.partnerImports[seller.id] ?: 0.0) + goodsValue
                        seller.partnerExports[buyer.id] = (seller.partnerExports[buyer.id] ?: 0.0) + goodsValue

                        val tx = TradeTransaction(
                            buyerId = buyer.id,
                            sellerId = seller.id,
                            commodity = type,
                            quantity = qty,
                            unitPrice = unitPrice,
                            goodsValue = goodsValue,
                            transportCost = transportCost,
                            tariffAmount = tariffAmount,
                            totalPaidByBuyer = totalPaid,
                            yearMonth = yearMonth
                        )
                        buyer.newTransactions.add(tx)
                        seller.newTransactions.add(tx)

                        worldTradedArr[tIdx] += qty
                        totalGlobalTradeValue += goodsValue
                        totalGlobalTransactions++
                    }
                }
            }

            // 3) Finalize exact stock balance, domestic pricing with real causes, partners & treasuries
            val updatedCountries = LinkedHashMap<String, CountrySimState>(countryCount)

            for (id in sortedIds) {
                val w = workers[id] ?: continue
                val prevTrade = w.sanitizedTrade
                val nextResources = ArrayList<ResourceState>(typeCount)
                val nextMarkets = ArrayList<CommodityMarketState>(typeCount)
                val nextPriceHistory = LinkedHashMap<NationalResourceType, List<CommodityPricePoint>>(typeCount)
                val monthEvents = ArrayList<TradeEventRecord>()

                for (tIdx in 0 until typeCount) {
                    val type = types[tIdx]
                    val prevRes = w.resMap[type]
                    val prevMarket = prevTrade.marketFor(type)
                    val openStock = w.openingStock[tIdx]
                    val prod = w.production[tIdx]
                    val desiredCons = w.desiredCons[tIdx]
                    val imp = w.importedQty[tIdx]
                    val exp = w.exportedQty[tIdx]

                    // EXACT STOCK CONSERVATION:
                    // totalAvailable = openStock + prod + imp - exp (>= 0 guaranteed by export cap)
                    // actualCons = min(desiredCons, totalAvailable)
                    // closingStock = totalAvailable - actualCons
                    // => closingStock == openStock + prod + imp - actualCons - exp
                    val totalAvailable = max(0.0, openStock + prod + imp - exp)
                    val actualCons = min(desiredCons, totalAvailable)
                    val shortage = max(0.0, desiredCons - actualCons)
                    val closingStock = max(0.0, totalAvailable - actualCons)
                    val surplus = max(0.0, (prod + imp) - (desiredCons + exp))

                    nextResources.add(
                        ResourceState(
                            type = type,
                            stock = closingStock,
                            monthlyProduction = prod,
                            monthlyConsumption = desiredCons,
                            baseUnitValue = prevRes?.baseUnitValue ?: type.baseUnitValueMillions
                        )
                    )

                    // Domestic price formation from real calculated terms
                    val prevDomPrice = prevMarket.domesticPrice
                        .takeIf { it.isFinite() && it > 0.0 }
                        ?.coerceIn(TradeConfig.minDomesticPrice(type), TradeConfig.maxDomesticPrice(type))
                        ?: type.baseUnitValueMillions
                    val worldRef = nextWorldPrices[tIdx]

                    val monthsCover = if (desiredCons > 1e-6) closingStock / desiredCons else 6.0
                    val shortageFrac = if (desiredCons > 1e-6) (shortage / desiredCons).coerceIn(0.0, 1.0) else 0.0
                    val shortageTerm = shortageFrac * 0.55 + max(0.0, 1.0 - monthsCover) * 0.18
                    val surplusTerm = -max(0.0, monthsCover - 4.5).coerceAtMost(8.0) * 0.032
                    val importShare = if (desiredCons > 1e-6) (imp / desiredCons).coerceIn(0.0, 1.0) else 0.0
                    val avgFreight = if (imp > 1e-6) w.importFreightWeighted[tIdx] / imp else 0.0
                    val effectiveTariffRate = if (w.importsValue > 1e-6) {
                        (w.tariffCollected / w.importsValue).coerceIn(0.0, 1.0)
                    } else prevTrade.tariffRate
                    val tariffFreightTerm = importShare * (effectiveTariffRate + avgFreight)

                    val domesticEquilibrium = type.baseUnitValueMillions * (1.0 + shortageTerm + surplusTerm)
                    val landedWorld = worldRef * (1.0 + tariffFreightTerm)
                    val targetDomPrice = (domesticEquilibrium * 0.55 + landedWorld * 0.45)
                        .coerceIn(TradeConfig.minDomesticPrice(type), TradeConfig.maxDomesticPrice(type))

                    val maxDomStep = prevDomPrice * TradeConfig.MAX_DOMESTIC_PRICE_STEP_FRACTION
                    val domDelta = ((targetDomPrice - prevDomPrice) * 0.32).coerceIn(-maxDomStep, maxDomStep)
                    val nextDomPrice = (prevDomPrice + domDelta)
                        .coerceIn(TradeConfig.minDomesticPrice(type), TradeConfig.maxDomesticPrice(type))

                    val domDeltaFrac = if (prevDomPrice > 1e-6) (nextDomPrice - prevDomPrice) / prevDomPrice else 0.0
                    val worldPullMag = abs((worldRef - prevDomPrice) / max(prevDomPrice, 1e-6)) * 0.45

                    val causePt = when {
                        shortage > TradeConfig.MIN_TRADE_QTY || shortageTerm > 0.14 ->
                            "Escassez doméstica (oferta insuficiente)"
                        surplusTerm < -0.10 ->
                            "Excedente de estoque doméstico"
                        tariffFreightTerm > 0.05 && domDelta > 0.0 ->
                            "Tarifa e frete de importação"
                        worldPullMag > 0.06 && worldRef > prevDomPrice ->
                            "Alta no preço internacional"
                        worldPullMag > 0.06 && worldRef < prevDomPrice ->
                            "Queda no preço internacional"
                        imp > TradeConfig.MIN_TRADE_QTY && shortage <= TradeConfig.MIN_TRADE_QTY ->
                            "Abastecimento estabilizado por importações"
                        exp > TradeConfig.MIN_TRADE_QTY ->
                            "Exportação de excedente produtivo"
                        else ->
                            "Equilíbrio oferta e demanda"
                    }

                    val status = classifySupplyStatus(closingStock, desiredCons, shortage)
                    nextMarkets.add(
                        CommodityMarketState(
                            type = type,
                            stance = prevMarket.stance,
                            domesticPrice = nextDomPrice,
                            previousDomesticPrice = prevDomPrice,
                            openingStock = openStock,
                            closingStock = closingStock,
                            productionLastMonth = prod,
                            desiredConsumptionLastMonth = desiredCons,
                            actualConsumptionLastMonth = actualCons,
                            importedQty = imp,
                            exportedQty = exp,
                            shortageQty = shortage,
                            surplusQty = surplus,
                            supplyStatus = status,
                            lastPriceCausePt = causePt
                        )
                    )

                    val prevSeries = prevTrade.priceHistory[type].orEmpty()
                    val nextPoint = CommodityPricePoint(
                        yearMonth = yearMonth,
                        domesticPrice = nextDomPrice,
                        worldPrice = worldRef,
                        causePt = causePt
                    )
                    nextPriceHistory[type] = (prevSeries + nextPoint).takeLast(TradeConfig.MAX_PRICE_HISTORY_MONTHS)

                    if (status == MarketSupplyStatus.SHORTAGE || abs(domDeltaFrac) >= 0.03) {
                        val title = when {
                            status == MarketSupplyStatus.SHORTAGE -> "Alerta de escassez: ${type.labelPt}"
                            domDeltaFrac > 0.0 -> "Alta de preço: ${type.labelPt}"
                            else -> "Queda de preço: ${type.labelPt}"
                        }
                        monthEvents.add(
                            TradeEventRecord(
                                yearMonth = yearMonth,
                                commodity = type,
                                titlePt = title,
                                causePt = causePt,
                                priceDeltaFraction = domDeltaFrac
                            )
                        )
                    }
                }

                // Build top trading partners deterministically
                val partnerIds = LinkedHashSet<String>()
                partnerIds.addAll(w.partnerExports.keys)
                partnerIds.addAll(w.partnerImports.keys)
                val partners = partnerIds.map { pid ->
                    val expVal = w.partnerExports[pid] ?: 0.0
                    val impVal = w.partnerImports[pid] ?: 0.0
                    TradePartnerSummary(
                        partnerId = pid,
                        partnerName = state.countries[pid]?.displayName ?: pid,
                        exportsToPartner = expVal,
                        importsFromPartner = impVal,
                        totalVolume = expVal + impVal,
                        netBalance = expVal - impVal
                    )
                }.sortedWith(compareByDescending<TradePartnerSummary> { it.totalVolume }.thenBy { it.partnerId })
                    .take(TradeConfig.MAX_TOP_PARTNERS)

                val mergedTx = (w.newTransactions + prevTrade.recentTransactions)
                    .take(TradeConfig.MAX_RECENT_TRANSACTIONS)
                val mergedEvents = (monthEvents + prevTrade.recentEvents)
                    .take(TradeConfig.MAX_TRADE_EVENTS)

                val logisticsUsed = (w.totalLogisticsCap - w.remainingLogistics).coerceIn(0.0, w.totalLogisticsCap)
                val nextTrade = prevTrade.copy(
                    monthlyLogisticsCapacity = w.totalLogisticsCap,
                    logisticsUsedLastMonth = logisticsUsed,
                    exportsValueLastMonth = w.exportsValue,
                    importsValueLastMonth = w.importsValue,
                    transportPaidLastMonth = w.transportPaid,
                    tariffCollectedLastMonth = w.tariffCollected,
                    tradeBalanceLastMonth = w.exportsValue - w.importsValue,
                    markets = nextMarkets,
                    topPartners = partners,
                    recentTransactions = mergedTx,
                    priceHistory = nextPriceHistory,
                    recentEvents = mergedEvents,
                    lastTradeProcessedYearMonth = yearMonth,
                    tradeVersion = TradeConfig.TRADE_VERSION
                )

                val nextTreasury = (w.base.economy.treasury + w.treasuryDelta)
                    .coerceIn(0.0, EconomyConfig.MAX_GDP_MILLIONS)
                val nextEconomy = w.base.economy.copy(
                    treasury = nextTreasury,
                    resources = nextResources
                )

                updatedCountries[id] = w.base.copy(
                    economy = nextEconomy,
                    trade = nextTrade
                )
            }

            // 4) Finalize WorldMarketState
            val nextWorldCommodities = types.mapIndexed { tIdx, type ->
                val prev = prevWorld.commodityFor(type)
                WorldCommodityState(
                    type = type,
                    referencePrice = nextWorldPrices[tIdx],
                    previousReferencePrice = prev.referencePrice.takeIf { it.isFinite() && it > 0.0 } ?: type.baseUnitValueMillions,
                    globalSupply = worldSupplyArr[tIdx],
                    globalDemand = worldDemandArr[tIdx],
                    globalTradedVolume = worldTradedArr[tIdx],
                    lastCausePt = worldCauseArr[tIdx]
                )
            }
            val worldHistEntry = WorldMarketHistoryEntry(
                yearMonth = yearMonth,
                referencePrices = nextWorldCommodities.associate { it.type to it.referencePrice },
                totalTradeValue = totalGlobalTradeValue,
                transactionCount = totalGlobalTransactions
            )
            val nextWorldMarket = prevWorld.copy(
                commodities = nextWorldCommodities,
                totalGlobalTradeVolumeValue = totalGlobalTradeValue,
                totalGlobalTransactions = totalGlobalTransactions,
                lastTradeProcessedYearMonth = yearMonth,
                history = (prevWorld.history + worldHistEntry).takeLast(TradeConfig.MAX_PRICE_HISTORY_MONTHS),
                tradeVersion = TradeConfig.TRADE_VERSION
            )

            return state.copy(
                countries = updatedCountries,
                worldMarket = nextWorldMarket
            )
        }

        /**
         * Defensive sanitizer guaranteeing valid 5-commodity structure, finite bounded prices,
         * valid tariff rate, and synchronization with EconomyState.resources.
         */
        fun sanitizeTradeState(
            raw: TradeState,
            economy: EconomyState,
            government: GovernmentState
        ): TradeState {
            val resByType = economy.resources.associateBy { it.type }
            val rawByType = raw.markets.associateBy { it.type }
            val safeTariff = if (raw.tariffRate.isFinite()) {
                raw.tariffRate.coerceIn(TradeConfig.MIN_TARIFF_RATE, TradeConfig.MAX_TARIFF_RATE)
            } else TradeConfig.DEFAULT_TARIFF_RATE

            val cleanMarkets = NationalResourceType.entries.map { type ->
                val res = resByType[type]
                val m = rawByType[type]
                val stock = sanitizeNonNegative(res?.stock ?: m?.closingStock ?: 0.0)
                val prod = sanitizeNonNegative(res?.monthlyProduction ?: m?.productionLastMonth ?: 0.0)
                val cons = sanitizeNonNegative(res?.monthlyConsumption ?: m?.desiredConsumptionLastMonth ?: 0.0)
                val domPrice = m?.domesticPrice?.takeIf { it.isFinite() && it > 0.0 }
                    ?.coerceIn(TradeConfig.minDomesticPrice(type), TradeConfig.maxDomesticPrice(type))
                    ?: type.baseUnitValueMillions
                val prevPrice = m?.previousDomesticPrice?.takeIf { it.isFinite() && it > 0.0 }
                    ?.coerceIn(TradeConfig.minDomesticPrice(type), TradeConfig.maxDomesticPrice(type))
                    ?: domPrice
                val shortage = sanitizeNonNegative(m?.shortageQty ?: 0.0)
                CommodityMarketState(
                    type = type,
                    stance = m?.stance ?: TradeStance.AUTO,
                    domesticPrice = domPrice,
                    previousDomesticPrice = prevPrice,
                    openingStock = sanitizeNonNegative(m?.openingStock ?: stock),
                    closingStock = stock,
                    productionLastMonth = prod,
                    desiredConsumptionLastMonth = cons,
                    actualConsumptionLastMonth = sanitizeNonNegative(m?.actualConsumptionLastMonth ?: cons),
                    importedQty = sanitizeNonNegative(m?.importedQty ?: 0.0),
                    exportedQty = sanitizeNonNegative(m?.exportedQty ?: 0.0),
                    shortageQty = shortage,
                    surplusQty = sanitizeNonNegative(m?.surplusQty ?: max(0.0, prod - cons)),
                    supplyStatus = classifySupplyStatus(stock, cons, shortage),
                    lastPriceCausePt = m?.lastPriceCausePt?.ifBlank { "Equilíbrio oferta e demanda" } ?: "Equilíbrio inicial de cenário"
                )
            }

            val cleanHistory = LinkedHashMap<NationalResourceType, List<CommodityPricePoint>>(NationalResourceType.entries.size)
            for (type in NationalResourceType.entries) {
                val points = raw.priceHistory[type].orEmpty()
                    .map { pt ->
                        pt.copy(
                            domesticPrice = pt.domesticPrice.takeIf { it.isFinite() && it > 0.0 }
                                ?.coerceIn(TradeConfig.minDomesticPrice(type), TradeConfig.maxDomesticPrice(type))
                                ?: type.baseUnitValueMillions,
                            worldPrice = pt.worldPrice.takeIf { it.isFinite() && it > 0.0 }
                                ?.coerceIn(TradeConfig.minWorldPrice(type), TradeConfig.maxWorldPrice(type))
                                ?: type.baseUnitValueMillions,
                            causePt = pt.causePt.ifBlank { "Equilíbrio de mercado" }
                        )
                    }
                    .takeLast(TradeConfig.MAX_PRICE_HISTORY_MONTHS)
                cleanHistory[type] = points
            }

            val cap = computeMonthlyLogisticsCapacity(economy, government)
            val expVal = sanitizeNonNegative(raw.exportsValueLastMonth)
            val impVal = sanitizeNonNegative(raw.importsValueLastMonth)

            return raw.copy(
                tariffRate = safeTariff,
                geoLat = if (raw.geoLat.isFinite()) raw.geoLat.coerceIn(-89.0, 89.0) else 0.0,
                geoLon = if (raw.geoLon.isFinite()) raw.geoLon.coerceIn(-180.0, 180.0) else 0.0,
                monthlyLogisticsCapacity = cap,
                logisticsUsedLastMonth = sanitizeNonNegative(raw.logisticsUsedLastMonth).coerceAtMost(cap),
                exportsValueLastMonth = expVal,
                importsValueLastMonth = impVal,
                transportPaidLastMonth = sanitizeNonNegative(raw.transportPaidLastMonth),
                tariffCollectedLastMonth = sanitizeNonNegative(raw.tariffCollectedLastMonth),
                tradeBalanceLastMonth = expVal - impVal,
                markets = cleanMarkets,
                topPartners = raw.topPartners.take(TradeConfig.MAX_TOP_PARTNERS),
                recentTransactions = raw.recentTransactions.take(TradeConfig.MAX_RECENT_TRANSACTIONS),
                priceHistory = cleanHistory,
                recentEvents = raw.recentEvents.take(TradeConfig.MAX_TRADE_EVENTS),
                tradeVersion = TradeConfig.TRADE_VERSION,
                dataOrigin = raw.dataOrigin.ifBlank { TradeConfig.DATA_ORIGIN }
            )
        }

        fun sanitizeWorldMarket(raw: WorldMarketState, fallbackYearMonth: Int): WorldMarketState {
            val byType = raw.commodities.associateBy { it.type }
            val cleanCommodities = NationalResourceType.entries.map { type ->
                val cur = byType[type]
                val ref = cur?.referencePrice?.takeIf { it.isFinite() && it > 0.0 }
                    ?.coerceIn(TradeConfig.minWorldPrice(type), TradeConfig.maxWorldPrice(type))
                    ?: type.baseUnitValueMillions
                val prev = cur?.previousReferencePrice?.takeIf { it.isFinite() && it > 0.0 }
                    ?.coerceIn(TradeConfig.minWorldPrice(type), TradeConfig.maxWorldPrice(type))
                    ?: ref
                WorldCommodityState(
                    type = type,
                    referencePrice = ref,
                    previousReferencePrice = prev,
                    globalSupply = sanitizeNonNegative(cur?.globalSupply ?: 0.0),
                    globalDemand = sanitizeNonNegative(cur?.globalDemand ?: 0.0),
                    globalTradedVolume = sanitizeNonNegative(cur?.globalTradedVolume ?: 0.0),
                    lastCausePt = cur?.lastCausePt?.ifBlank { "Mercado mundial equilibrado" } ?: "Preço de referência inicial"
                )
            }
            return raw.copy(
                commodities = cleanCommodities,
                totalGlobalTradeVolumeValue = sanitizeNonNegative(raw.totalGlobalTradeVolumeValue),
                totalGlobalTransactions = raw.totalGlobalTransactions.coerceAtLeast(0),
                lastTradeProcessedYearMonth = if (raw.lastTradeProcessedYearMonth > 0) raw.lastTradeProcessedYearMonth else fallbackYearMonth,
                history = raw.history.takeLast(TradeConfig.MAX_PRICE_HISTORY_MONTHS),
                tradeVersion = TradeConfig.TRADE_VERSION
            )
        }

        private fun reserveFloorFor(type: NationalResourceType, stance: TradeStance, monthlyConsumption: Double): Double {
            val months = when (stance) {
                TradeStance.PROTECT_STOCK -> TradeConfig.RESERVE_MONTHS_PROTECT
                TradeStance.PRIORITIZE_EXPORT -> TradeConfig.RESERVE_MONTHS_PRIORITIZE_EXPORT
                TradeStance.AUTO -> if (type.isEssential) {
                    TradeConfig.RESERVE_MONTHS_AUTO_ESSENTIAL
                } else {
                    TradeConfig.RESERVE_MONTHS_AUTO_STANDARD
                }
            }
            return sanitizeNonNegative(monthlyConsumption * months)
        }

        private fun classifySupplyStatus(stock: Double, desiredCons: Double, shortageQty: Double): MarketSupplyStatus {
            if (shortageQty > TradeConfig.MIN_TRADE_QTY) return MarketSupplyStatus.SHORTAGE
            if (desiredCons <= 1e-6) return MarketSupplyStatus.BALANCED
            val cover = stock / desiredCons
            return when {
                cover < 0.75 -> MarketSupplyStatus.SHORTAGE
                cover < 1.5 -> MarketSupplyStatus.TIGHT
                cover > 4.2 -> MarketSupplyStatus.SURPLUS
                else -> MarketSupplyStatus.BALANCED
            }
        }

        private fun sanitizeNonNegative(v: Double): Double =
            if (v.isFinite() && v > 0.0) v else 0.0
    }
}
