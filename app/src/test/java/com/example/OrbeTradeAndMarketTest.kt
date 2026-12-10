package com.example

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.example.geo.FallbackWorldData
import com.example.geo.GeoJsonParser
import com.example.geo.WorldMapDocument
import com.example.simulation.CommodityMarketState
import com.example.simulation.EconomySystem
import com.example.simulation.GameState
import com.example.simulation.MarketSupplyStatus
import com.example.simulation.NationalResourceType
import com.example.simulation.PoliticalSystem
import com.example.simulation.PopulationSystem
import com.example.simulation.PresidentialDecisionRequest
import com.example.simulation.ResourceState
import com.example.simulation.SaveGameRepository
import com.example.simulation.SaveLoadResult
import com.example.simulation.SimCalendarDate
import com.example.simulation.SimSpeed
import com.example.simulation.SimSystemPhase
import com.example.simulation.SimulationConfig
import com.example.simulation.SimulationEngine
import com.example.simulation.TradeConfig
import com.example.simulation.TradeStance
import com.example.simulation.TradeState
import com.example.simulation.TradeSystem
import kotlinx.coroutines.runBlocking
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import java.util.zip.CRC32
import kotlin.math.abs

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class OrbeTradeAndMarketTest {

    private lateinit var context: Context
    private lateinit var doc: WorldMapDocument

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        File(context.filesDir, "orbe_saves").deleteRecursively()
        doc = GeoJsonParser.parseNaturalEarthGeoJson(FallbackWorldData.buildGeoJsonString(), isFullDataset = false)
    }

    @Test
    fun `exact stock conservation, global import-export equality, and bilateral money transfer hold across all countries`() {
        val engine = SimulationEngine()
        assertEquals(
            listOf(
                SimSystemPhase.ECONOMY,
                SimSystemPhase.GOVERNMENT,
                SimSystemPhase.POPULATION,
                SimSystemPhase.POLITICS,
                SimSystemPhase.INFRASTRUCTURE,
                SimSystemPhase.TRADE,
                SimSystemPhase.DIPLOMACY
            ),
            engine.registry.registeredPhases()
        )
        engine.initializeNewMatch(doc)
        engine.setPaused(false)
        engine.setSpeed(SimSpeed.X2)

        // Advance 3 full months so bilateral trade clears repeatedly across the world
        repeat(1200) { engine.advanceByElapsedSeconds(0.2) }
        val state = engine.gameState.value
        assertTrue("World market must process monthly cycles", state.worldMarket.lastTradeProcessedYearMonth >= 202604)

        val globalImportsByType = HashMap<NationalResourceType, Double>()
        val globalExportsByType = HashMap<NationalResourceType, Double>()
        var totalExportsValue = 0.0
        var totalImportsValue = 0.0

        for ((id, country) in state.countries) {
            val trade = country.trade
            assertTradeInvariants(trade, id)
            assertEquals("Economy must hold all 5 unified commodities", 5, country.economy.resources.size)
            assertEquals("Trade markets must mirror all 5 unified commodities", 5, trade.markets.size)

            totalExportsValue += trade.exportsValueLastMonth
            totalImportsValue += trade.importsValueLastMonth
            assertEquals(
                "Trade balance must equal exports - imports for $id",
                trade.exportsValueLastMonth - trade.importsValueLastMonth,
                trade.tradeBalanceLastMonth,
                1e-6
            )

            // Verify EXACT stock balance per commodity:
            // closingStock == openingStock + production + imported - actualConsumption - exported
            for (type in NationalResourceType.entries) {
                val m = trade.marketFor(type)
                val res = country.economy.resources.first { it.type == type }
                assertEquals("ResourceState.stock must mirror Trade closingStock for $id/$type", m.closingStock, res.stock, 1e-6)
                val expectedClosing = m.openingStock + m.productionLastMonth + m.importedQty - m.actualConsumptionLastMonth - m.exportedQty
                assertEquals(
                    "EXACT stock conservation violated for $id/$type",
                    expectedClosing,
                    m.closingStock,
                    1e-6
                )
                globalImportsByType[type] = (globalImportsByType[type] ?: 0.0) + m.importedQty
                globalExportsByType[type] = (globalExportsByType[type] ?: 0.0) + m.exportedQty
            }

            // Verify Stage 3 zero-duplication invariant STILL holds alongside Stage 6!
            val ministrySum = country.government.ministries.sumOf { it.allocatedBudgetMonthly }
            val nonInterestExp = country.economy.expenses.total - country.economy.expenses.debtInterest
            assertEquals("Stage 3 ministry zero-duplication must remain intact for $id", nonInterestExp, ministrySum, 1e-4)
        }

        // Global conservation: sum(imports) == sum(exports) for every commodity & total value!
        for (type in NationalResourceType.entries) {
            assertEquals(
                "Global imported qty must strictly equal global exported qty for $type",
                globalExportsByType[type] ?: 0.0,
                globalImportsByType[type] ?: 0.0,
                1e-6
            )
        }
        assertEquals(
            "Global exports value must strictly equal global imports value",
            totalExportsValue,
            totalImportsValue,
            1e-5
        )
    }

    @Test
    fun `bilateral trade transfers exact treasury amounts between buyer and seller without creating money or selling twice`() {
        val engine = SimulationEngine()
        engine.initializeNewMatch(doc)
        val base = engine.gameState.value
        val bra = base.countries["BRA"]!!
        val fra = base.countries["FRA"]!!

        // Craft clean 2-country world: BRA has big Food surplus, FRA has urgent Food deficit + ample treasury
        val braFood = ResourceState(NationalResourceType.FOOD, stock = 400.0, monthlyProduction = 200.0, monthlyConsumption = 60.0)
        val fraFood = ResourceState(NationalResourceType.FOOD, stock = 5.0, monthlyProduction = 20.0, monthlyConsumption = 100.0)

        val braRes = bra.economy.resources.map { if (it.type == NationalResourceType.FOOD) braFood else it.copy(stock = 100.0, monthlyProduction = 50.0, monthlyConsumption = 50.0) }
        val fraRes = fra.economy.resources.map { if (it.type == NationalResourceType.FOOD) fraFood else it.copy(stock = 100.0, monthlyProduction = 50.0, monthlyConsumption = 50.0) }

        val braStart = bra.copy(economy = bra.economy.copy(treasury = 5000.0, resources = braRes))
        val fraStart = fra.copy(economy = fra.economy.copy(treasury = 5000.0, resources = fraRes))

        val miniState = base.copy(
            countries = linkedMapOf("BRA" to braStart, "FRA" to fraStart),
            worldMarket = TradeSystem.createInitialWorldMarket(linkedMapOf("BRA" to braStart, "FRA" to fraStart))
        )

        val cleared = TradeSystem.stepMonthlyWorldTrade(miniState, 202602)
        val braAfter = cleared.countries["BRA"]!!
        val fraAfter = cleared.countries["FRA"]!!

        val braFoodAfter = braAfter.trade.marketFor(NationalResourceType.FOOD)
        val fraFoodAfter = fraAfter.trade.marketFor(NationalResourceType.FOOD)

        assertTrue("BRA must export positive Food units to FRA", braFoodAfter.exportedQty > 10.0)
        assertEquals("FRA imported qty must strictly equal BRA exported qty", braFoodAfter.exportedQty, fraFoodAfter.importedQty, 1e-6)
        assertEquals(0.0, braFoodAfter.importedQty, 1e-6)
        assertEquals(0.0, fraFoodAfter.exportedQty, 1e-6)

        // Seller treasury rises by EXACT goodsValue; buyer treasury drops by EXACT goodsValue + transportCost
        val sellerDelta = braAfter.economy.treasury - braStart.economy.treasury
        val buyerDelta = fraAfter.economy.treasury - fraStart.economy.treasury
        assertEquals("Seller receives exact exportsValue", braAfter.trade.exportsValueLastMonth, sellerDelta, 1e-6)
        assertEquals(
            "Buyer pays exact importsValue + transportPaid",
            -(fraAfter.trade.importsValueLastMonth + fraAfter.trade.transportPaidLastMonth),
            buyerDelta,
            1e-6
        )
        assertTrue("Transport cost must be positive real freight", fraAfter.trade.transportPaidLastMonth > 0.0)
        assertEquals(
            "Monetary conservation: sellerGain + buyerOutlay + freight == 0",
            0.0,
            sellerDelta + buyerDelta + fraAfter.trade.transportPaidLastMonth,
            1e-6
        )

        // Partner summary populated accurately on both sides
        assertEquals("FRA", braAfter.trade.topPartners.first().partnerId)
        assertEquals("BRA", fraAfter.trade.topPartners.first().partnerId)

        // Exact stock conservation for both sides
        assertEquals(
            braFood.stock + braFood.monthlyProduction + braFoodAfter.importedQty - braFoodAfter.actualConsumptionLastMonth - braFoodAfter.exportedQty,
            braFoodAfter.closingStock,
            1e-6
        )
        assertEquals(
            fraFood.stock + fraFood.monthlyProduction + fraFoodAfter.importedQty - fraFoodAfter.actualConsumptionLastMonth - fraFoodAfter.exportedQty,
            fraFoodAfter.closingStock,
            1e-6
        )
    }

    @Test
    fun `prices respond deterministically to scarcity vs surplus within strict bounds and record real causes`() {
        val engine = SimulationEngine()
        engine.initializeNewMatch(doc)
        val base = engine.gameState.value
        val bra = base.countries["BRA"]!!

        // Scarcity world: consumption far exceeds supply -> prices rise with scarcity cause
        val scarceBra = bra.copy(
            economy = bra.economy.copy(
                resources = bra.economy.resources.map {
                    if (it.type == NationalResourceType.ENERGY) {
                        it.copy(stock = 2.0, monthlyProduction = 20.0, monthlyConsumption = 120.0)
                    } else it
                }
            )
        )
        val scarceWorld = base.copy(
            countries = linkedMapOf("BRA" to scarceBra),
            worldMarket = TradeSystem.createInitialWorldMarket(linkedMapOf("BRA" to scarceBra))
        )
        var sState = scarceWorld
        for (ym in 202602..202605) {
            sState = TradeSystem.stepMonthlyWorldTrade(sState, ym)
        }
        val scarceEnergy = sState.countries["BRA"]!!.trade.marketFor(NationalResourceType.ENERGY)
        val scarceWorldEnergy = sState.worldMarket.commodityFor(NationalResourceType.ENERGY)

        assertTrue("Scarcity must lift domestic Energy price above base", scarceEnergy.domesticPrice > NationalResourceType.ENERGY.baseUnitValueMillions * 1.08)
        assertTrue("Scarcity must lift world Energy price above base", scarceWorldEnergy.referencePrice > NationalResourceType.ENERGY.baseUnitValueMillions * 1.05)
        assertEquals(MarketSupplyStatus.SHORTAGE, scarceEnergy.supplyStatus)
        assertTrue("Scarcity cause must reflect real shortage", scarceEnergy.lastPriceCausePt.contains("Escassez", ignoreCase = true))

        // Surplus world: stock & production far exceed consumption -> prices fall cleanly within bounds
        val surplusBra = bra.copy(
            economy = bra.economy.copy(
                resources = bra.economy.resources.map {
                    if (it.type == NationalResourceType.ENERGY) {
                        it.copy(stock = 1200.0, monthlyProduction = 240.0, monthlyConsumption = 40.0)
                    } else it
                }
            )
        )
        val surplusWorld = base.copy(
            countries = linkedMapOf("BRA" to surplusBra),
            worldMarket = TradeSystem.createInitialWorldMarket(linkedMapOf("BRA" to surplusBra))
        )
        var pState = surplusWorld
        for (ym in 202602..202605) {
            pState = TradeSystem.stepMonthlyWorldTrade(pState, ym)
        }
        val surplusEnergy = pState.countries["BRA"]!!.trade.marketFor(NationalResourceType.ENERGY)
        assertTrue("Surplus must lower domestic Energy price below scarcity price", surplusEnergy.domesticPrice < scarceEnergy.domesticPrice)
        assertEquals(MarketSupplyStatus.SURPLUS, surplusEnergy.supplyStatus)
        assertTrue("Surplus cause must reflect real surplus", surplusEnergy.lastPriceCausePt.contains("Excedente", ignoreCase = true))

        // Bounds check
        assertTrue(scarceEnergy.domesticPrice in TradeConfig.minDomesticPrice(NationalResourceType.ENERGY)..TradeConfig.maxDomesticPrice(NationalResourceType.ENERGY))
        assertTrue(surplusEnergy.domesticPrice in TradeConfig.minDomesticPrice(NationalResourceType.ENERGY)..TradeConfig.maxDomesticPrice(NationalResourceType.ENERGY))
    }

    @Test
    fun `player trade stance controls reserve protection vs export override and tariff decision is authoritative and idempotent`() {
        val engine = SimulationEngine()
        engine.initializeNewMatch(doc)
        engine.assumeGovernment("BRA")

        // Change stance to PROTECT_STOCK and verify idempotency on duplicate decisionKey
        val fb1 = engine.executePresidentialDecision(
            PresidentialDecisionRequest.SetCommodityTradeStance(
                commodityId = NationalResourceType.FOOD.stableId,
                stance = TradeStance.PROTECT_STOCK,
                decisionKey = "k_stance_1"
            )
        )
        assertTrue(fb1.success)
        assertEquals(TradeStance.PROTECT_STOCK, engine.gameState.value.countries["BRA"]!!.trade.marketFor(NationalResourceType.FOOD).stance)

        val fbDup = engine.executePresidentialDecision(
            PresidentialDecisionRequest.SetCommodityTradeStance(
                commodityId = NationalResourceType.FOOD.stableId,
                stance = TradeStance.PRIORITIZE_EXPORT,
                decisionKey = "k_stance_1"
            )
        )
        assertFalse("Duplicate decisionKey must be rejected", fbDup.success)
        assertEquals(TradeStance.PROTECT_STOCK, engine.gameState.value.countries["BRA"]!!.trade.marketFor(NationalResourceType.FOOD).stance)

        // Set trade tariff cleanly clamped within [0..0.25]
        val fbTariff = engine.executePresidentialDecision(
            PresidentialDecisionRequest.SetTradeTariffRate(0.18, "k_tariff_18")
        )
        assertTrue(fbTariff.success)
        assertEquals(0.18, engine.gameState.value.countries["BRA"]!!.trade.tariffRate, 1e-6)

        // Verify PROTECT_STOCK holds 3 months reserve while PRIORITIZE_EXPORT exports down to 0.5 month
        val base = engine.gameState.value
        val bra = base.countries["BRA"]!!
        val fra = base.countries["FRA"]!!
        val braFood = ResourceState(NationalResourceType.FOOD, stock = 120.0, monthlyProduction = 80.0, monthlyConsumption = 60.0)
        val fraFood = ResourceState(NationalResourceType.FOOD, stock = 0.0, monthlyProduction = 10.0, monthlyConsumption = 100.0)

        fun buildPair(stance: TradeStance): GameState {
            val braRes = bra.economy.resources.map { if (it.type == NationalResourceType.FOOD) braFood else it.copy(stock = 100.0, monthlyProduction = 50.0, monthlyConsumption = 50.0) }
            val fraRes = fra.economy.resources.map { if (it.type == NationalResourceType.FOOD) fraFood else it.copy(stock = 100.0, monthlyProduction = 50.0, monthlyConsumption = 50.0) }
            val braT = bra.trade.copy(markets = bra.trade.markets.map { if (it.type == NationalResourceType.FOOD) it.copy(stance = stance) else it })
            val b = bra.copy(economy = bra.economy.copy(treasury = 5000.0, resources = braRes), trade = braT)
            val f = fra.copy(economy = fra.economy.copy(treasury = 5000.0, resources = fraRes))
            val map = linkedMapOf("BRA" to b, "FRA" to f)
            return base.copy(countries = map, worldMarket = TradeSystem.createInitialWorldMarket(map))
        }

        val protectedCleared = TradeSystem.stepMonthlyWorldTrade(buildPair(TradeStance.PROTECT_STOCK), 202602)
        val exportCleared = TradeSystem.stepMonthlyWorldTrade(buildPair(TradeStance.PRIORITIZE_EXPORT), 202602)

        val expProtected = protectedCleared.countries["BRA"]!!.trade.marketFor(NationalResourceType.FOOD).exportedQty
        val expPrioritized = exportCleared.countries["BRA"]!!.trade.marketFor(NationalResourceType.FOOD).exportedQty
        assertEquals("PROTECT_STOCK (3mo reserve = 180) must block export when post-cons stock is 140", 0.0, expProtected, 1e-6)
        assertTrue("PRIORITIZE_EXPORT (0.5mo reserve = 30) must unlock real exports", expPrioritized > 40.0)
    }

    @Test
    fun `consumption scales with existing PopulationState and essential shortages flow into inflation, living standard, and approval`() {
        val engine = SimulationEngine()
        engine.initializeNewMatch(doc)
        val bra = engine.gameState.value.countries["BRA"]!!

        // 1) Population-driven consumption check
        val foodRes = bra.economy.resources.first { it.type == NationalResourceType.FOOD }
        val smallPop = bra.populationState.copy(totalPopulation = 10_000_000L, livingStandardIndex = 45.0)
        val largePop = bra.populationState.copy(totalPopulation = 220_000_000L, livingStandardIndex = 75.0)
        val consSmall = EconomySystem.computePopulationDrivenConsumption(foodRes, bra.economy.gdp, 0.02, smallPop)
        val consLarge = EconomySystem.computePopulationDrivenConsumption(foodRes, bra.economy.gdp, 0.02, largePop)
        assertTrue("Larger, wealthier population must demand more Food ($consLarge vs $consSmall)", consLarge > consSmall)

        // 2) Essential scarcity propagates cleanly into Economy (inflation), Population (living/poverty), and Politics (approval)
        val scarceMarkets = bra.trade.markets.map { m ->
            if (m.type.isEssential) {
                m.copy(
                    domesticPrice = m.type.baseUnitValueMillions * 1.9,
                    desiredConsumptionLastMonth = 100.0,
                    actualConsumptionLastMonth = 65.0,
                    shortageQty = 35.0,
                    supplyStatus = MarketSupplyStatus.SHORTAGE
                )
            } else m
        }
        val scarceTrade = bra.trade.copy(markets = scarceMarkets, tariffRate = 0.20, tradeBalanceLastMonth = -500.0)
        val abundantMarkets = bra.trade.markets.map { m ->
            if (m.type.isEssential) {
                m.copy(
                    domesticPrice = m.type.baseUnitValueMillions * 0.85,
                    desiredConsumptionLastMonth = 100.0,
                    actualConsumptionLastMonth = 100.0,
                    shortageQty = 0.0,
                    supplyStatus = MarketSupplyStatus.SURPLUS
                )
            } else m
        }
        val abundantTrade = bra.trade.copy(markets = abundantMarkets, tariffRate = 0.03, tradeBalanceLastMonth = 500.0)

        val modScarceEcon = TradeSystem.computeEconomicModifiers(scarceTrade, bra.economy.gdp)
        val modAbundEcon = TradeSystem.computeEconomicModifiers(abundantTrade, bra.economy.gdp)
        assertTrue("Essential scarcity + high tariff must increase inflation pressure", modScarceEcon.annualInflationDelta > modAbundEcon.annualInflationDelta + 0.01)

        val scarceCountry = bra.copy(trade = scarceTrade)
        val abundCountry = bra.copy(trade = abundantTrade)

        val popScarce = PopulationSystem.stepMonthlyCountryPopulation(scarceCountry, 202602)
        val popAbund = PopulationSystem.stepMonthlyCountryPopulation(abundCountry, 202602)
        assertTrue("Essential scarcity must lower living standard relative to abundant supply", popScarce.livingStandardIndex < popAbund.livingStandardIndex)
        assertTrue("Essential scarcity must raise poverty relative to abundant supply", popScarce.povertyRate > popAbund.povertyRate)

        val polScarce = PoliticalSystem.stepMonthlyCountryPolitics(scarceCountry, 202602)
        val polAbund = PoliticalSystem.stepMonthlyCountryPolitics(abundCountry, 202602)
        assertTrue("Essential scarcity must pressure approval downward relative to surplus", polScarce.approvalRating < polAbund.approvalRating)
    }

    @Test
    fun `pause freezes trade, monthly clearing executes once per month, FPS does not alter outcome, and 60-country clearing stays fast`() {
        val engine = SimulationEngine()
        engine.initializeNewMatch(doc)

        // Pause freeze
        val beforePause = engine.gameState.value.worldMarket
        engine.setPaused(true)
        repeat(400) { engine.advanceByElapsedSeconds(1.0 / 60.0) }
        assertEquals(beforePause, engine.gameState.value.worldMarket)

        // Single execution per month
        engine.setPaused(false)
        engine.setSpeed(SimSpeed.X2)
        repeat(388) { engine.advanceByElapsedSeconds(0.2) } // Feb 1, 2026
        val feb1World = engine.gameState.value.worldMarket
        val feb1BraTrade = engine.gameState.value.countries["BRA"]!!.trade
        assertEquals(202602, feb1World.lastTradeProcessedYearMonth)
        assertEquals(2, feb1World.history.size)

        repeat(150) { engine.advanceByElapsedSeconds(0.2) } // mid-Feb
        assertEquals(2, engine.gameState.value.calendar.month)
        assertEquals("Trade must NOT re-execute within same month", feb1World, engine.gameState.value.worldMarket)
        assertEquals(feb1BraTrade, engine.gameState.value.countries["BRA"]!!.trade)

        // FPS independence (120 FPS vs 15 FPS over 2+ months)
        val e120 = SimulationEngine().apply { initializeNewMatch(doc); setPaused(false); setSpeed(SimSpeed.X2) }
        val e15 = SimulationEngine().apply { initializeNewMatch(doc); setPaused(false); setSpeed(SimSpeed.X2) }
        val totalSec = 152.0
        repeat((totalSec * 120.0).toInt()) { e120.advanceByElapsedSeconds(1.0 / 120.0) }
        repeat((totalSec * 15.0).toInt()) { e15.advanceByElapsedSeconds(1.0 / 15.0) }
        assertEquals(e120.gameState.value.calendar, e15.gameState.value.calendar)
        assertEquals(e120.gameState.value.worldMarket.totalGlobalTradeVolumeValue, e15.gameState.value.worldMarket.totalGlobalTradeVolumeValue, 1e-6)
        assertEquals(
            e120.gameState.value.countries["BRA"]!!.trade.tradeBalanceLastMonth,
            e15.gameState.value.countries["BRA"]!!.trade.tradeBalanceLastMonth,
            1e-6
        )

        // Performance check with 60 participating countries x 5 commodities
        val template = engine.gameState.value.countries.values.toList()
        val bigMap = LinkedHashMap<String, com.example.simulation.CountrySimState>(60)
        for (i in 0 until 60) {
            val src = template[i % template.size]
            val cid = "C%02d".format(i)
            val res = EconomySystem.createInitialResources(src.economy.gdp * (0.6 + (i % 5) * 0.25), 5.0 + i, 1000 + i * 37)
            val econ = src.economy.copy(countryId = cid, resources = res, treasury = 2500.0)
            val trade = TradeSystem.createFallbackTradeState(cid, econ, src.government).copy(
                geoLat = -40.0 + (i * 1.3),
                geoLon = -120.0 + (i * 4.0),
                continent = if (i % 2 == 0) "América" else "Europa"
            )
            bigMap[cid] = src.copy(countryId = cid, displayName = "País $i", economy = econ, trade = trade)
        }
        val bigState = engine.gameState.value.copy(
            countries = bigMap,
            worldMarket = TradeSystem.createInitialWorldMarket(bigMap)
        )
        val t0 = System.nanoTime()
        val bigCleared = TradeSystem.stepMonthlyWorldTrade(bigState, 202602)
        val elapsedMs = (System.nanoTime() - t0) / 1_000_000L
        assertTrue("60-country world trade clearing must stay fast (<250ms, was ${elapsedMs}ms)", elapsedMs < 250L)
        assertTrue("60-country world market must settle real transactions", bigCleared.worldMarket.totalGlobalTransactions > 0)
    }

    @Test
    fun `save v6 round-trip, same-month reload without duplicate tick, v5-to-v6 migration, and dirty commodity sanitization`() = runBlocking {
        val repo = SaveGameRepository(context)
        val engine = SimulationEngine()
        engine.initializeNewMatch(doc)
        engine.assumeGovernment("BRA")
        engine.executePresidentialDecision(
            PresidentialDecisionRequest.SetTradeTariffRate(0.14, "k_save_tariff")
        )
        engine.executePresidentialDecision(
            PresidentialDecisionRequest.SetCommodityTradeStance(
                NationalResourceType.ENERGY.stableId,
                TradeStance.PROTECT_STOCK,
                "k_save_stance"
            )
        )
        engine.setPaused(false)
        engine.setSpeed(SimSpeed.X2)
        repeat(388) { engine.advanceByElapsedSeconds(0.2) } // Feb 1
        repeat(63) { engine.advanceByElapsedSeconds(0.2) }  // Feb 6

        val beforeSave = engine.gameState.value
        assertTrue(repo.saveAtomically(beforeSave).isSuccess)

        // 1) Round-trip v6 + same-month reload -> zero duplicate trade tick
        val loaded = repo.loadLatest(doc)
        assertTrue(loaded is SaveLoadResult.Loaded)
        val restored = (loaded as SaveLoadResult.Loaded).state
        assertNull("v6 save must not report migration", loaded.migratedFromVersion)
        assertEquals(SimulationConfig.CURRENT_SAVE_VERSION, restored.saveVersion)

        val braBefore = beforeSave.countries["BRA"]!!.trade
        val braRestored = restored.countries["BRA"]!!.trade
        assertEquals(0.14, braRestored.tariffRate, 1e-6)
        assertEquals(TradeStance.PROTECT_STOCK, braRestored.marketFor(NationalResourceType.ENERGY).stance)
        assertEquals(braBefore.tradeBalanceLastMonth, braRestored.tradeBalanceLastMonth, 1e-6)
        assertEquals(beforeSave.worldMarket.lastTradeProcessedYearMonth, restored.worldMarket.lastTradeProcessedYearMonth)

        val engine2 = SimulationEngine()
        engine2.restoreSavedMatch(restored, doc)
        engine2.setPaused(false)
        engine2.setSpeed(SimSpeed.X2)
        repeat(63) { engine2.advanceByElapsedSeconds(0.2) } // Feb 11 (same month)
        assertEquals(beforeSave.worldMarket.history.size, engine2.gameState.value.worldMarket.history.size)

        // 2) Legacy Stage 5 (v5 with only 3 resources & no trade/world_market) -> automatic migration to v6
        repo.backupFile.delete()
        val v5Countries = JSONArray().apply {
            for (c in doc.countries) {
                val sim = beforeSave.countries[c.id]!!
                val legacy3Res = JSONArray().apply {
                    for (r in sim.economy.resources.filter { it.type == NationalResourceType.ENERGY || it.type == NationalResourceType.MINERALS || it.type == NationalResourceType.FOOD }) {
                        put(JSONObject().put("type", r.type.name).put("stock", 321.0).put("prod", 45.0).put("cons", 40.0).put("val", r.baseUnitValue))
                    }
                }
                put(
                    JSONObject()
                        .put("id", c.id)
                        .put("name", c.name)
                        .put("is_player", c.id == "BRA")
                        .put("economy", JSONObject().put("gdp", sim.economy.gdp).put("treasury", 77777.0).put("tax_rate", 0.28).put("resources", legacy3Res))
                )
            }
        }
        val v5Payload = JSONObject()
            .put("match_id", "stage5-legacy-match")
            .put("player_country_id", "BRA")
            .put("year", 2026)
            .put("month", 5)
            .put("day", 14)
            .put("is_paused", true)
            .put("speed", "X1")
            .put("tick_count", 133)
            .put("last_processed_ym", 202605)
            .put("countries", v5Countries)
            .toString()
        val v5Crc = CRC32().apply { update(v5Payload.toByteArray(Charsets.UTF_8)) }.value
        repo.primaryFile.writeText(
            JSONObject()
                .put("save_version", SimulationConfig.STAGE_5_SAVE_VERSION)
                .put("checksum_crc32", v5Crc)
                .put("payload_raw", v5Payload)
                .toString()
        )

        val migrated = repo.loadLatest(doc)
        assertTrue("v5 save must migrate cleanly to v6", migrated is SaveLoadResult.Loaded)
        val mig = migrated as SaveLoadResult.Loaded
        assertEquals(5, mig.migratedFromVersion)
        assertEquals(SimulationConfig.CURRENT_SAVE_VERSION, mig.state.saveVersion)
        val migBra = mig.state.countries["BRA"]!!
        assertEquals(77777.0, migBra.economy.treasury, 1e-6)
        assertEquals("v5->v6 migration must complete all 5 commodities", 5, migBra.economy.resources.size)
        assertEquals("Legacy Energy stock must be preserved", 321.0, migBra.economy.resources.first { it.type == NationalResourceType.ENERGY }.stock, 1e-6)
        assertNotNull(migBra.economy.resources.firstOrNull { it.type == NationalResourceType.MANUFACTURED })
        assertNotNull(migBra.economy.resources.firstOrNull { it.type == NationalResourceType.TECHNOLOGY })
        assertEquals(202605, mig.state.worldMarket.lastTradeProcessedYearMonth)
        assertTradeInvariants(migBra.trade, "BRA_MIG_V5")

        // 3) Dirty v6 save with unknown commodity IDs, negative/extreme prices, and out-of-range tariff recovers safely
        val dirtyTradeJson = JSONObject()
            .put("tariff", 4.5)
            .put(
                "markets",
                JSONArray()
                    .put(JSONObject().put("id", "unknown_commodity_xyz").put("dp", -50.0))
                    .put(JSONObject().put("id", NationalResourceType.FOOD.stableId).put("st", "INVALID_STANCE").put("dp", -99.0))
                    .put(JSONObject().put("id", NationalResourceType.TECHNOLOGY.stableId).put("dp", 99999.0))
            )
        val dirtyPayload = JSONObject()
            .put("match_id", "dirty-v6")
            .put("player_country_id", "BRA")
            .put("year", 2026)
            .put("month", 4)
            .put("day", 1)
            .put("countries", JSONArray().put(JSONObject().put("id", "BRA").put("name", "Brasil").put("is_player", true).put("trade", dirtyTradeJson)))
            .put("world_market", JSONObject().put("commodities", JSONArray().put(JSONObject().put("id", "commodity_food").put("ref", -10.0))))
            .toString()
        val dirtyCrc = CRC32().apply { update(dirtyPayload.toByteArray(Charsets.UTF_8)) }.value
        repo.primaryFile.writeText(
            JSONObject()
                .put("save_version", SimulationConfig.CURRENT_SAVE_VERSION)
                .put("checksum_crc32", dirtyCrc)
                .put("payload_raw", dirtyPayload)
                .toString()
        )

        val cleanResult = repo.loadLatest(doc)
        assertTrue("Dirty v6 save must recover safely", cleanResult is SaveLoadResult.Loaded)
        val cleanState = (cleanResult as SaveLoadResult.Loaded).state
        val cleanTrade = cleanState.countries["BRA"]!!.trade
        assertTradeInvariants(cleanTrade, "BRA_DIRTY_V6")
        assertEquals(TradeConfig.MAX_TARIFF_RATE, cleanTrade.tariffRate, 1e-6)
        assertEquals(TradeStance.AUTO, cleanTrade.marketFor(NationalResourceType.FOOD).stance)
        assertTrue(cleanState.worldMarket.commodityFor(NationalResourceType.FOOD).referencePrice >= TradeConfig.minWorldPrice(NationalResourceType.FOOD))
    }

    private fun assertTradeInvariants(trade: TradeState, id: String) {
        assertTrue("tariffRate in [0, 0.25] for $id", trade.tariffRate.isFinite() && trade.tariffRate in TradeConfig.MIN_TARIFF_RATE..TradeConfig.MAX_TARIFF_RATE)
        assertTrue("monthlyLogisticsCapacity >= 0 for $id", trade.monthlyLogisticsCapacity.isFinite() && trade.monthlyLogisticsCapacity >= 0.0)
        assertTrue("exports >= 0 for $id", trade.exportsValueLastMonth.isFinite() && trade.exportsValueLastMonth >= 0.0)
        assertTrue("imports >= 0 for $id", trade.importsValueLastMonth.isFinite() && trade.importsValueLastMonth >= 0.0)
        assertEquals("Always 5 commodities in TradeState for $id", NationalResourceType.entries.size, trade.markets.size)
        for (m: CommodityMarketState in trade.markets) {
            assertTrue("domesticPrice finite & bounded for $id/${m.type}", m.domesticPrice.isFinite() && m.domesticPrice in TradeConfig.minDomesticPrice(m.type)..TradeConfig.maxDomesticPrice(m.type))
            assertTrue("closingStock >= 0 for $id/${m.type}", m.closingStock.isFinite() && m.closingStock >= 0.0)
            assertTrue("importedQty >= 0 for $id/${m.type}", m.importedQty.isFinite() && m.importedQty >= 0.0)
            assertTrue("exportedQty >= 0 for $id/${m.type}", m.exportedQty.isFinite() && m.exportedQty >= 0.0)
            assertFalse("lastPriceCausePt must not be blank for $id/${m.type}", m.lastPriceCausePt.isBlank())
        }
    }
}
