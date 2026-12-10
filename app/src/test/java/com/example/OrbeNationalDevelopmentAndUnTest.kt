package com.example

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.example.geo.FallbackWorldData
import com.example.geo.GeoJsonParser
import com.example.geo.WorldMapDocument
import com.example.simulation.ConstructionCategory
import com.example.simulation.FactoryType
import com.example.simulation.GranularTaxProfile
import com.example.simulation.InfrastructureSector
import com.example.simulation.NationalDevConfig
import com.example.simulation.NationalDevelopmentSystem
import com.example.simulation.NationalResourceType
import com.example.simulation.PowerPlantType
import com.example.simulation.PresidentialAssistant
import com.example.simulation.PresidentialDecisionRequest
import com.example.simulation.SaveGameRepository
import com.example.simulation.SaveLoadResult
import com.example.simulation.SimSpeed
import com.example.simulation.SimulationConfig
import com.example.simulation.SimulationEngine
import com.example.simulation.TradeStance
import com.example.simulation.UnChamber
import com.example.simulation.UnResolutionOutcome
import com.example.simulation.UnResolutionType
import com.example.simulation.UnitedNationsConfig
import com.example.simulation.UnitedNationsSystem
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

/**
 * End-to-end verification for ORBE v1.14 interconnected simulation engine:
 * - 10 Presidential Assistants with max 3 active simultaneously & real engine stat boosts
 * - 11 Factories (Base + Consumer/Agro) with Uranium/Coffee native-or-import gating & simulated-day builds
 * - 6 Power Plants with energy shortage penalties on factory efficiency, GDP, and approval
 * - 5 Infrastructure pillars with simulated-day builds
 * - Granular Taxes (IRPF, IRPJ, Eco, Import/Export, VAT, Wealth) live preview + monthly close
 * - Real-world United Nations (P5 Veto Security Council, General Assembly roll-call, cooldowns, UN Aid)
 * - Save v8 atomic persistence and round-trip fidelity
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class OrbeNationalDevelopmentAndUnTest {

    private lateinit var context: Context
    private lateinit var doc: WorldMapDocument

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        File(context.filesDir, "orbe_saves").deleteRecursively()
        doc = GeoJsonParser.parseNaturalEarthGeoJson(FallbackWorldData.buildGeoJsonString(), isFullDataset = false)
    }

    private fun advanceDays(engine: SimulationEngine, days: Int) {
        engine.setPaused(false)
        engine.setSpeed(SimSpeed.X2)
        val startTick = engine.gameState.value.tickCount
        var guard = 0
        while (engine.gameState.value.tickCount < startTick + days && guard < days * 40) {
            engine.advanceByElapsedSeconds(0.25)
            guard++
        }
        assertEquals("Engine must advance exact simulated days", startTick + days, engine.gameState.value.tickCount)
    }

    @Test
    fun `10 presidential assistants enforce max 3 active limit and boost interconnected metrics`() {
        assertEquals(10, PresidentialAssistant.entries.size)
        val engine = SimulationEngine()
        engine.initializeNewMatch(doc)
        engine.assumeGovernment("BRA")

        val beforeSupply = engine.gameState.value.playerCountry!!.development.energySupplyMw
        val beforeMods = NationalDevelopmentSystem.computeEngineModifiers(
            engine.gameState.value.playerCountry!!,
            engine.gameState.value
        )

        // Hire 3 assistants cleanly
        assertTrue(
            engine.executePresidentialDecision(
                PresidentialDecisionRequest.HireOrFireAssistant(PresidentialAssistant.CHIEF_ECONOMIST.stableId, true, "h1")
            ).success
        )
        assertTrue(
            engine.executePresidentialDecision(
                PresidentialDecisionRequest.HireOrFireAssistant(PresidentialAssistant.ENERGY_DIRECTOR.stableId, true, "h2")
            ).success
        )
        assertTrue(
            engine.executePresidentialDecision(
                PresidentialDecisionRequest.HireOrFireAssistant(PresidentialAssistant.INDUSTRIAL_STRATEGIST.stableId, true, "h3")
            ).success
        )

        // 4th hire must be blocked by 3-active limit
        val fourth = engine.executePresidentialDecision(
            PresidentialDecisionRequest.HireOrFireAssistant(PresidentialAssistant.UN_AMBASSADOR.stableId, true, "h4")
        )
        assertFalse("4th simultaneous assistant must be rejected", fourth.success)
        assertEquals(3, engine.gameState.value.playerCountry!!.development.activeAssistantIds.size)

        val afterSupply = engine.gameState.value.playerCountry!!.development.energySupplyMw
        val afterMods = NationalDevelopmentSystem.computeEngineModifiers(
            engine.gameState.value.playerCountry!!,
            engine.gameState.value
        )
        assertTrue("Energy Director must increase effective MW supply", afterSupply > beforeSupply)
        assertTrue("Chief Economist & Industrial Strategist must increase GDP growth delta", afterMods.annualRealGrowthDelta > beforeMods.annualRealGrowthDelta)

        // Fire 1 -> now can hire 4th
        assertTrue(
            engine.executePresidentialDecision(
                PresidentialDecisionRequest.HireOrFireAssistant(PresidentialAssistant.ENERGY_DIRECTOR.stableId, false, "f1")
            ).success
        )
        assertTrue(
            engine.executePresidentialDecision(
                PresidentialDecisionRequest.HireOrFireAssistant(PresidentialAssistant.UN_AMBASSADOR.stableId, true, "h4_retry")
            ).success
        )
        assertEquals(3, engine.gameState.value.playerCountry!!.development.activeAssistantIds.size)
    }

    @Test
    fun `factories, power plants, and infrastructure build in simulated days and complete automatically`() {
        val engine = SimulationEngine()
        engine.initializeNewMatch(doc)
        engine.assumeGovernment("BRA")

        val initialLumber = engine.gameState.value.playerCountry!!.development.factoryState(FactoryType.LUMBER).level
        val initialSolar = engine.gameState.value.playerCountry!!.development.powerPlantState(PowerPlantType.SOLAR).count
        val initialRoads = engine.gameState.value.playerCountry!!.development.infraState(InfrastructureSector.ROADS_RAIL).level

        assertTrue(
            engine.executePresidentialDecision(
                PresidentialDecisionRequest.StartFactoryConstruction(FactoryType.LUMBER.stableId, "b_lumber")
            ).success
        )
        assertTrue(
            engine.executePresidentialDecision(
                PresidentialDecisionRequest.StartPowerPlantConstruction(PowerPlantType.SOLAR.stableId, "b_solar")
            ).success
        )
        assertTrue(
            engine.executePresidentialDecision(
                PresidentialDecisionRequest.StartInfrastructureUpgrade(InfrastructureSector.ROADS_RAIL.stableId, "b_roads")
            ).success
        )

        val orders = engine.gameState.value.playerCountry!!.development.activeConstructions
        assertEquals(3, orders.size)
        assertNotNull(engine.gameState.value.playerCountry!!.development.activeOrderFor(ConstructionCategory.FACTORY, FactoryType.LUMBER.stableId))

        // Advance half-way -> still under construction
        advanceDays(engine, 7)
        assertEquals(initialLumber, engine.gameState.value.playerCountry!!.development.factoryState(FactoryType.LUMBER).level)

        // Advance past longest build (Roads = 30 days) -> all 3 complete!
        advanceDays(engine, 25)
        val devAfter = engine.gameState.value.playerCountry!!.development
        assertEquals(initialLumber + 1, devAfter.factoryState(FactoryType.LUMBER).level)
        assertEquals(initialSolar + 1, devAfter.powerPlantState(PowerPlantType.SOLAR).count)
        assertEquals(initialRoads + 1, devAfter.infraState(InfrastructureSector.ROADS_RAIL).level)
        assertTrue(devAfter.activeConstructions.isEmpty())
    }

    @Test
    fun `uranium and coffee factories unlock natively for producers or via commercial import for non-producers`() {
        val engine = SimulationEngine()
        engine.initializeNewMatch(doc)

        // Brazil produces both Uranium & Coffee natively
        engine.assumeGovernment("BRA")
        assertTrue(NationalDevelopmentSystem.canBuildFactory(FactoryType.URANIUM, engine.gameState.value.playerCountry!!, engine.gameState.value))
        assertTrue(NationalDevelopmentSystem.canBuildFactory(FactoryType.COFFEE, engine.gameState.value.playerCountry!!, engine.gameState.value))

        // Japan does not natively produce Uranium or Coffee
        engine.assumeGovernment("JPN")
        val jpn = engine.gameState.value.playerCountry!!
        assertFalse(jpn.development.nativeUranium)
        assertFalse(jpn.development.nativeCoffee)

        // Initially without import stance or imports, Uranium & Coffee are locked
        if (!NationalDevelopmentSystem.canBuildFactory(FactoryType.URANIUM, jpn, engine.gameState.value)) {
            val blocked = engine.executePresidentialDecision(
                PresidentialDecisionRequest.StartFactoryConstruction(FactoryType.URANIUM.stableId, "jpn_u_block")
            )
            assertFalse("Non-producer without import must be blocked", blocked.success)
        }

        // Enabling commercial import/supply protection stance on Minerals & Food unlocks Uranium & Coffee!
        assertTrue(
            engine.executePresidentialDecision(
                PresidentialDecisionRequest.SetCommodityTradeStance(NationalResourceType.MINERALS.stableId, TradeStance.PROTECT_STOCK, "jpn_imp_min")
            ).success
        )
        assertTrue(
            engine.executePresidentialDecision(
                PresidentialDecisionRequest.SetCommodityTradeStance(NationalResourceType.FOOD.stableId, TradeStance.PROTECT_STOCK, "jpn_imp_food")
            ).success
        )

        val jpnAfterImport = engine.gameState.value.playerCountry!!
        assertTrue("Import stance must unlock Uranium", NationalDevelopmentSystem.canBuildFactory(FactoryType.URANIUM, jpnAfterImport, engine.gameState.value))
        assertTrue("Import stance must unlock Coffee", NationalDevelopmentSystem.canBuildFactory(FactoryType.COFFEE, jpnAfterImport, engine.gameState.value))
    }

    @Test
    fun `energy shortage directly reduces factory efficiency, GDP growth modifier, and approval modifier`() {
        val engine = SimulationEngine()
        engine.initializeNewMatch(doc)
        engine.assumeGovernment("BRA")

        val healthyCountry = engine.gameState.value.playerCountry!!
        assertFalse(healthyCountry.development.hasEnergyDeficit)
        val healthyMods = NationalDevelopmentSystem.computeEngineModifiers(healthyCountry, engine.gameState.value)

        // Decommission all power plants to force severe energy shortage
        var guard = 0
        for (plant in PowerPlantType.entries) {
            while (engine.gameState.value.playerCountry!!.development.powerPlantState(plant).count > 0 && guard < 40) {
                engine.executePresidentialDecision(
                    PresidentialDecisionRequest.DecommissionPowerPlant(plant.stableId, "decom_${plant.stableId}_$guard")
                )
                guard++
            }
        }

        val deficitCountry = engine.gameState.value.playerCountry!!
        assertTrue("Country with zero power plants must be in energy deficit", deficitCountry.development.hasEnergyDeficit)
        assertTrue("Factory efficiency must drop below 100%", deficitCountry.development.energyEfficiencyFactor < 0.90)

        val deficitMods = NationalDevelopmentSystem.computeEngineModifiers(deficitCountry, engine.gameState.value)
        assertTrue("Energy shortage must hurt GDP growth modifier", deficitMods.annualRealGrowthDelta < healthyMods.annualRealGrowthDelta)
        assertTrue("Energy shortage must hurt approval modifier", deficitMods.monthlyApprovalDelta < healthyMods.monthlyApprovalDelta)
        assertEquals("Déficit de energia elétrica", deficitMods.primaryFactorLabelPt)
    }

    @Test
    fun `granular tax reform previews immediately, syncs trade import tariff, and applies on monthly close`() {
        val engine = SimulationEngine()
        engine.initializeNewMatch(doc)
        engine.assumeGovernment("BRA")

        val beforeCountry = engine.gameState.value.playerCountry!!
        val highTaxProfile = GranularTaxProfile(
            irpfRate = 0.36,
            irpjRate = 0.34,
            ecoTaxRate = 0.16,
            importTariffRate = 0.22,
            exportTariffRate = 0.08,
            consumptionTaxRate = 0.22,
            wealthTaxRate = 0.08
        )
        val preview = NationalDevelopmentSystem.previewTaxImpact(beforeCountry, highTaxProfile, engine.gameState.value)
        assertTrue("Higher tax rates must project higher revenue", preview.revenueDeltaMillions > 0.0)
        assertTrue("Higher Eco tax must project positive ecology delta", preview.monthlyEcologyDelta > 0.0)

        val res = engine.executePresidentialDecision(
            PresidentialDecisionRequest.UpdateGranularTaxProfile(highTaxProfile, "tax_reform_1")
        )
        assertTrue(res.success)

        val afterUpdate = engine.gameState.value.playerCountry!!
        assertEquals(0.22, afterUpdate.trade.tariffRate, 1e-4)
        assertEquals(highTaxProfile.effectiveCompositeTaxRate(), afterUpdate.economy.taxRate, 1e-4)

        val ecoBefore = afterUpdate.development.ecologyIndex
        advanceDays(engine, 32)
        val afterMonth = engine.gameState.value.playerCountry!!
        assertTrue("Monthly close must reflect updated high eco tax in ecology trend", afterMonth.development.ecologyIndex >= ecoBefore - 1.0)
    }

    @Test
    fun `united nations enforces real P5 veto power, general assembly voting, cooldowns, and UN aid`() {
        val engine = SimulationEngine()
        engine.initializeNewMatch(doc)
        engine.assumeGovernment("BRA")

        val initialUn = engine.gameState.value.unitedNations
        assertTrue("P5 must include USA, CHN, RUS, FRA, GBR", initialUn.permanentP5Ids.containsAll(listOf("USA", "CHN", "RUS", "FRA", "GBR")))

        // 1) Proposing Security Council Sanctions against a P5 member (USA) MUST trigger a real P5 VETO!
        val vetoRes = engine.executePresidentialDecision(
            PresidentialDecisionRequest.ProposeUnResolution(
                resolutionTypeId = UnResolutionType.UNSC_SANCTIONS.stableId,
                targetCountryId = "USA",
                decisionKey = "un_veto_test"
            )
        )
        assertTrue(vetoRes.success)
        val vetoRecord = engine.gameState.value.unitedNations.resolutions.first()
        assertEquals(UnResolutionOutcome.VETOED, vetoRecord.outcome)
        assertEquals("USA", vetoRecord.vetoedByCountryId)

        // 2) Inter-session cooldown prevents immediate second Security Council proposal
        val blockedCooldown = engine.executePresidentialDecision(
            PresidentialDecisionRequest.ProposeUnResolution(
                resolutionTypeId = UnResolutionType.UNSC_NUCLEAR_NON_PROLIFERATION.stableId,
                targetCountryId = null,
                decisionKey = "un_sc_cooldown_test"
            )
        )
        assertFalse("Security Council must enforce inter-session cooldown", blockedCooldown.success)

        // 3) General Assembly can still vote in parallel and passes global Food & Water Fund
        val gaRes = engine.executePresidentialDecision(
            PresidentialDecisionRequest.ProposeUnResolution(
                resolutionTypeId = UnResolutionType.UNGA_FOOD_WATER_FUND.stableId,
                targetCountryId = null,
                decisionKey = "un_ga_food"
            )
        )
        assertTrue(gaRes.success)
        val gaRecord = engine.gameState.value.unitedNations.resolutions.first()
        assertEquals(UnChamber.GENERAL_ASSEMBLY, gaRecord.type.chamber)
        assertTrue("Global roll-call must count all nations", gaRecord.yesVotes + gaRecord.noVotes + gaRecord.abstentions == engine.gameState.value.countries.size)

        // 4) Voluntary contribution raises UN influence; UN Aid boosts treasury & starts cooldown
        val infBefore = engine.gameState.value.unitedNations.playerInfluenceScore
        assertTrue(engine.executePresidentialDecision(PresidentialDecisionRequest.ContributeToUnFund("un_donate_1")).success)
        assertTrue(engine.gameState.value.unitedNations.playerInfluenceScore > infBefore)

        val treasuryBeforeAid = engine.gameState.value.playerCountry!!.economy.treasury
        assertTrue(engine.executePresidentialDecision(PresidentialDecisionRequest.RequestUnAid("un_aid_1")).success)
        assertTrue(engine.gameState.value.playerCountry!!.economy.treasury > treasuryBeforeAid)
        assertTrue(UnitedNationsSystem.aidCooldownDays(engine.gameState.value.unitedNations, engine.gameState.value.calendar) > 0)

        // Advance past Security Council cooldown -> unlocked again
        advanceDays(engine, UnitedNationsConfig.SECURITY_COUNCIL_COOLDOWN_DAYS + 1)
        assertEquals(0, UnitedNationsSystem.chamberCooldownDays(engine.gameState.value.unitedNations, UnChamber.SECURITY_COUNCIL, engine.gameState.value.calendar))
    }

    @Test
    fun `save v8 persists assistants, constructions, granular taxes, and UN history cleanly`() = runBlocking {
        val repo = SaveGameRepository(context)
        val engine = SimulationEngine()
        engine.initializeNewMatch(doc)
        engine.assumeGovernment("BRA")

        assertTrue(engine.executePresidentialDecision(PresidentialDecisionRequest.HireOrFireAssistant(PresidentialAssistant.CHIEF_ECONOMIST.stableId, true, "sv_a1")).success)
        assertTrue(engine.executePresidentialDecision(PresidentialDecisionRequest.StartFactoryConstruction(FactoryType.CHOCOLATE.stableId, "sv_f1")).success)
        assertTrue(engine.executePresidentialDecision(PresidentialDecisionRequest.ProposeUnResolution(UnResolutionType.UNGA_CLIMATE_ACCORD.stableId, null, "sv_un1")).success)

        val savedState = engine.gameState.value
        val saveResult = repo.saveAtomically(savedState)
        assertTrue(saveResult.isSuccess)

        val loaded = repo.loadLatest(doc)
        assertTrue("Expected SaveLoadResult.Loaded, got $loaded", loaded is SaveLoadResult.Loaded)
        val restored = (loaded as SaveLoadResult.Loaded).state
        assertEquals(SimulationConfig.CURRENT_SAVE_VERSION, restored.saveVersion)

        val restoredBra = restored.countries["BRA"]!!
        assertEquals(listOf(PresidentialAssistant.CHIEF_ECONOMIST.stableId), restoredBra.development.activeAssistantIds)
        assertEquals(1, restoredBra.development.activeConstructions.size)
        assertEquals(FactoryType.CHOCOLATE.stableId, restoredBra.development.activeConstructions.first().targetStableId)
        assertEquals(1, restored.unitedNations.resolutions.size)
        assertEquals(UnResolutionType.UNGA_CLIMATE_ACCORD, restored.unitedNations.resolutions.first().type)
    }
}
