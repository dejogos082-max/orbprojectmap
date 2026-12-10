package com.example

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.example.cache.OrbeCacheManager
import com.example.geo.Country
import com.example.geo.FallbackWorldData
import com.example.geo.GeoJsonParser
import com.example.geo.WorldMapDocument
import com.example.graphics.WorldTextureBaker
import com.example.simulation.AgeGroupDistribution
import com.example.simulation.CountrySimState
import com.example.simulation.MinistryId
import com.example.simulation.MinistryPriority
import com.example.simulation.PopulationConfig
import com.example.simulation.PopulationState
import com.example.simulation.PopulationSystem
import com.example.simulation.PresidentialDecisionRequest
import com.example.simulation.SaveGameRepository
import com.example.simulation.SaveLoadResult
import com.example.simulation.SimCalendarDate
import com.example.simulation.SimSpeed
import com.example.simulation.SimSystemPhase
import com.example.simulation.SimulationConfig
import com.example.simulation.SimulationEngine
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
class OrbePopulationAndSocietyTest {

    private lateinit var context: Context
    private lateinit var doc: WorldMapDocument

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        File(context.filesDir, "orbe_saves").deleteRecursively()
        doc = GeoJsonParser.parseNaturalEarthGeoJson(FallbackWorldData.buildGeoJsonString(), isFullDataset = false)
    }

    @Test
    fun `population initializes validly for all countries reusing Natural Earth POP_EST and scenario fallback when missing`() {
        val engine = SimulationEngine()
        assertEquals(
            "Explicit deterministic tick order must be ECONOMY -> GOVERNMENT -> POPULATION -> POLITICS -> INFRASTRUCTURE -> TRADE -> DIPLOMACY",
            listOf(SimSystemPhase.ECONOMY, SimSystemPhase.GOVERNMENT, SimSystemPhase.POPULATION, SimSystemPhase.POLITICS, SimSystemPhase.INFRASTRUCTURE, SimSystemPhase.TRADE, SimSystemPhase.DIPLOMACY),
            engine.registry.registeredPhases()
        )
        engine.initializeNewMatch(doc)
        val state = engine.gameState.value

        for (c in doc.countries) {
            val sim = state.countries[c.id]!!
            val pop = sim.populationState
            assertEquals(c.id, pop.countryId)
            assertEquals("CountrySimState.population must mirror populationState.totalPopulation", pop.totalPopulation, sim.population)
            assertTrue("Population must be non-negative for ${c.id}", pop.totalPopulation > 0L)
            assertPopulationInvariants(pop, c.id)

            if (c.pop > 0L) {
                assertEquals("Must reuse Natural Earth POP_EST for ${c.id}", c.pop, pop.totalPopulation)
                assertFalse(pop.isScenarioFallbackPopulation)
                assertEquals(PopulationConfig.DATA_SOURCE_NATURAL_EARTH, pop.dataSource)
            } else {
                assertTrue("Zero-pop territory ${c.id} must be explicitly marked as scenario fallback", pop.isScenarioFallbackPopulation)
                assertEquals(PopulationConfig.DATA_SOURCE_SCENARIO_FALLBACK, pop.dataSource)
            }

            assertFalse("Migration must be disabled by default", pop.migrationEnabled)
            assertEquals("Migration balance must be strictly zero when disabled", 0L, pop.migrationBalance)
        }

        // Explicitly verify zero-pop synthetic territory gets valid non-zero fallback
        val emptyPopTerritory = doc.countries.first().copy(
            id = "ATA",
            iso2 = "AQ",
            name = "Antártida",
            pop = 0L
        )
        val econSample = state.countries.values.first().economy
        val ataPop = PopulationSystem.createInitialPopulation(emptyPopTerritory, econSample)
        assertTrue(ataPop.isScenarioFallbackPopulation)
        assertEquals(4_500L, ataPop.totalPopulation)
        assertPopulationInvariants(ataPop, "ATA")
    }

    @Test
    fun `monthly vital dynamics, cohort aging, pause freeze, single monthly cycle, and FPS independence hold across 24 months`() {
        val engine120 = SimulationEngine()
        val engine15 = SimulationEngine()
        engine120.initializeNewMatch(doc)
        engine15.initializeNewMatch(doc)
        engine120.assumeGovernment("BRA")
        engine15.assumeGovernment("BRA")

        val pausedBefore = engine120.gameState.value.countries["BRA"]!!.populationState
        // Engine starts paused -> advancing elapsed time MUST freeze population & history completely
        repeat(100) { engine120.advanceByElapsedSeconds(0.2) }
        val pausedAfter = engine120.gameState.value.countries["BRA"]!!.populationState
        assertEquals(pausedBefore, pausedAfter)

        // Unpause both engines at 2x speed and verify strict FPS independence over 1 month (31 days = 77.5s)
        engine120.setPaused(false)
        engine15.setPaused(false)
        engine120.setSpeed(SimSpeed.X2)
        engine15.setSpeed(SimSpeed.X2)

        // Advance 78.0 real seconds at 2x (31.2 simulated days -> Feb 1, 2026) at 120 FPS vs 15 FPS
        repeat(9360) { engine120.advanceByElapsedSeconds(1.0 / 120.0) } // 120 FPS
        repeat(1170) { engine15.advanceByElapsedSeconds(1.0 / 15.0) }   // 15 FPS

        assertEquals(SimCalendarDate(2026, 2, 1), engine120.gameState.value.calendar)
        assertEquals(engine120.gameState.value.calendar, engine15.gameState.value.calendar)

        val bra120Feb = engine120.gameState.value.countries["BRA"]!!.populationState
        val bra15Feb = engine15.gameState.value.countries["BRA"]!!.populationState
        assertEquals("Demographics must be strictly FPS-independent", bra120Feb.totalPopulation, bra15Feb.totalPopulation)
        assertEquals(bra120Feb.ageGroups, bra15Feb.ageGroups)
        assertEquals(bra120Feb.healthIndex, bra15Feb.healthIndex, 1e-9)
        assertEquals(2, bra120Feb.history.size)
        assertEquals(202602, bra120Feb.lastPopulationProcessedYearMonth)

        // Check single-month variation caps
        assertTrue(abs(bra120Feb.healthIndex - pausedBefore.healthIndex) <= PopulationConfig.MAX_SOCIAL_INDEX_DELTA_PER_MONTH + 1e-6)
        assertTrue(abs(bra120Feb.educationIndex - pausedBefore.educationIndex) <= PopulationConfig.MAX_SOCIAL_INDEX_DELTA_PER_MONTH + 1e-6)
        assertTrue(abs(bra120Feb.livingStandardIndex - pausedBefore.livingStandardIndex) <= PopulationConfig.MAX_SOCIAL_INDEX_DELTA_PER_MONTH + 1e-6)
        assertTrue(abs(bra120Feb.povertyRate - pausedBefore.povertyRate) <= PopulationConfig.MAX_POVERTY_DELTA_PER_MONTH + 1e-6)

        // Advance 10 more days inside February (25s) -> MUST NOT trigger duplicate monthly population cycle
        repeat(125) { engine120.advanceByElapsedSeconds(0.2) }
        assertEquals(SimCalendarDate(2026, 2, 11), engine120.gameState.value.calendar)
        assertEquals(
            "Same month must never run PopulationSystem twice",
            2,
            engine120.gameState.value.countries["BRA"]!!.populationState.history.size
        )

        // Advance 23 more months (~700 days = 8750 steps of 0.2s at 2x) -> check long-horizon stability across ALL countries
        repeat(8750) { engine120.advanceByElapsedSeconds(0.2) }
        val finalState = engine120.gameState.value
        for ((id, sim) in finalState.countries) {
            assertPopulationInvariants(sim.populationState, id)
            assertTrue("GDP must remain finite without runaway for $id", sim.economy.gdp.isFinite() && sim.economy.gdp > 0.0)
            assertTrue("Approval bounded for $id", sim.government.approvalRating in 0.0..100.0)
            assertTrue("Stability bounded for $id", sim.government.stability in 0.0..100.0)
            assertTrue("History bounded to <= 60 months", sim.populationState.history.size <= PopulationConfig.MAX_HISTORY_MONTHS)
        }
    }

    @Test
    fun `Stage 3 policies and ministry priorities gradually improve health, education, and employment without duplicating expenses`() {
        val baseline = SimulationEngine().apply {
            initializeNewMatch(doc)
            assumeGovernment("BRA")
            setPaused(false)
            setSpeed(SimSpeed.X2)
        }
        val investing = SimulationEngine().apply {
            initializeNewMatch(doc)
            assumeGovernment("BRA")
            assertTrue(
                executePresidentialDecision(
                    PresidentialDecisionRequest.SetMinistryPriority(MinistryId.HEALTH.stableId, MinistryPriority.HIGH, "k_h_hi")
                ).success
            )
            assertTrue(
                executePresidentialDecision(
                    PresidentialDecisionRequest.SetMinistryPriority(MinistryId.EDUCATION.stableId, MinistryPriority.HIGH, "k_e_hi")
                ).success
            )
            assertTrue(
                executePresidentialDecision(
                    PresidentialDecisionRequest.ActivatePolicy("policy_health_investment", "k_pol_h")
                ).success
            )
            assertTrue(
                executePresidentialDecision(
                    PresidentialDecisionRequest.ActivatePolicy("policy_education_program", "k_pol_e")
                ).success
            )
            assertTrue(
                executePresidentialDecision(
                    PresidentialDecisionRequest.ActivatePolicy("policy_employment_support", "k_pol_emp")
                ).success
            )
            setPaused(false)
            setSpeed(SimSpeed.X2)
        }

        // Simulate 12 months (~365 days = 4563 steps of 0.2s at 2x)
        repeat(4563) {
            baseline.advanceByElapsedSeconds(0.2)
            investing.advanceByElapsedSeconds(0.2)
        }

        val baseBra = baseline.gameState.value.countries["BRA"]!!
        val invBra = investing.gameState.value.countries["BRA"]!!

        assertTrue(
            "Health investment + high Health priority must gradually raise healthIndex",
            invBra.populationState.healthIndex > baseBra.populationState.healthIndex
        )
        assertTrue(
            "Education program + high Education priority must gradually raise educationIndex",
            invBra.populationState.educationIndex > baseBra.populationState.educationIndex
        )
        assertTrue(
            "Employment support must gradually reduce unemploymentRate",
            invBra.populationState.unemploymentRate < baseBra.populationState.unemploymentRate
        )
        assertTrue(
            "Combined social investment must lift livingStandardIndex",
            invBra.populationState.livingStandardIndex > baseBra.populationState.livingStandardIndex
        )
        assertTrue(
            "Combined social investment must lower povertyRate",
            invBra.populationState.povertyRate < baseBra.populationState.povertyRate
        )

        // Verify ZERO expense duplication between Stage 2, Stage 3, and Stage 4
        val ministrySum = invBra.government.ministries.sumOf { it.allocatedBudgetMonthly }
        val nonInterestExp = invBra.economy.expenses.total - invBra.economy.expenses.debtInterest
        assertEquals(
            "Stage 4 must NEVER duplicate ministry or policy expenses in Stage 2",
            nonInterestExp,
            ministrySum,
            1e-5
        )
    }

    @Test
    fun `cross-system modifiers into Economy and Government remain strictly bounded even under extreme inputs`() {
        val engine = SimulationEngine()
        engine.initializeNewMatch(doc)
        val samplePop = engine.gameState.value.countries["BRA"]!!.populationState

        val extremeBest = samplePop.copy(
            unemploymentRate = 0.0,
            educationIndex = 100.0,
            healthIndex = 100.0,
            livingStandardIndex = 100.0,
            povertyRate = 0.0
        )
        val extremeWorst = samplePop.copy(
            unemploymentRate = 1.0,
            educationIndex = 0.0,
            healthIndex = 0.0,
            livingStandardIndex = 0.0,
            povertyRate = 100.0
        )
        val nanPop = samplePop.copy(
            unemploymentRate = Double.NaN,
            educationIndex = Double.POSITIVE_INFINITY,
            healthIndex = Double.NEGATIVE_INFINITY,
            livingStandardIndex = Double.NaN,
            povertyRate = Double.NaN
        )

        val bestEcon = PopulationSystem.computeEconomicModifiers(extremeBest)
        val worstEcon = PopulationSystem.computeEconomicModifiers(extremeWorst)
        val nanEcon = PopulationSystem.computeEconomicModifiers(nanPop)

        assertTrue(bestEcon.annualRealGrowthDelta in PopulationConfig.MIN_ECON_GROWTH_MODIFIER..PopulationConfig.MAX_ECON_GROWTH_MODIFIER)
        assertTrue(worstEcon.annualRealGrowthDelta in PopulationConfig.MIN_ECON_GROWTH_MODIFIER..PopulationConfig.MAX_ECON_GROWTH_MODIFIER)
        assertTrue(bestEcon.annualRealGrowthDelta > worstEcon.annualRealGrowthDelta)
        assertTrue(nanEcon.annualRealGrowthDelta.isFinite())

        val bestGov = PopulationSystem.computeGovernmentModifiers(extremeBest)
        val worstGov = PopulationSystem.computeGovernmentModifiers(extremeWorst)
        val nanGov = PopulationSystem.computeGovernmentModifiers(nanPop)

        assertTrue(abs(bestGov.monthlyApprovalDelta) <= PopulationConfig.MAX_GOV_APPROVAL_MODIFIER + 1e-9)
        assertTrue(abs(worstGov.monthlyApprovalDelta) <= PopulationConfig.MAX_GOV_APPROVAL_MODIFIER + 1e-9)
        assertTrue(abs(bestGov.monthlyStabilityDelta) <= PopulationConfig.MAX_GOV_STABILITY_MODIFIER + 1e-9)
        assertTrue(abs(worstGov.monthlyStabilityDelta) <= PopulationConfig.MAX_GOV_STABILITY_MODIFIER + 1e-9)
        assertTrue(bestGov.monthlyApprovalDelta > worstGov.monthlyApprovalDelta)
        assertTrue(nanGov.monthlyApprovalDelta.isFinite() && nanGov.monthlyStabilityDelta.isFinite())
    }

    @Test
    fun `optional aggregate migration strictly conserves global population when enabled`() {
        val engine = SimulationEngine()
        engine.initializeNewMatch(doc)
        val baseCountries = engine.gameState.value.countries

        // Create clear living-standard & stability divergence with migration enabled
        val enabledMap = LinkedHashMap<String, CountrySimState>(baseCountries.size)
        var idx = 0
        for ((id, sim) in baseCountries) {
            val highAttr = (idx % 2 == 0)
            val tweakedPop = sim.populationState.copy(
                migrationEnabled = true,
                livingStandardIndex = if (highAttr) 88.0 else 28.0,
                employmentRate = if (highAttr) 0.96 else 0.72,
                unemploymentRate = if (highAttr) 0.04 else 0.28
            )
            val tweakedGov = sim.government.copy(
                stability = if (highAttr) 85.0 else 30.0
            )
            enabledMap[id] = sim.copy(populationState = tweakedPop, government = tweakedGov)
            idx++
        }

        val balances = PopulationSystem.computeConservativeMigrationBalances(
            countries = enabledMap,
            eligibleIds = enabledMap.keys.toList()
        )
        assertTrue("Diverging countries with migration enabled should produce non-zero transfers", balances.values.any { it != 0L })
        assertEquals(
            "Global net migration balance MUST strictly equal 0 (exact global population conservation)",
            0L,
            balances.values.sum()
        )
    }

    @Test
    fun `save v4 round-trip, same-month reload without duplicate cycle, v3-to-v4 migration, and dirty demographic sanitization`() = runBlocking {
        val repo = SaveGameRepository(context)
        val engine = SimulationEngine()
        engine.initializeNewMatch(doc)
        engine.assumeGovernment("BRA")
        engine.setPaused(false)
        engine.setSpeed(SimSpeed.X2)
        repeat(388) { engine.advanceByElapsedSeconds(0.2) } // Feb 1, 2026
        repeat(63) { engine.advanceByElapsedSeconds(0.2) }  // Feb 6, 2026

        val beforeSave = engine.gameState.value
        val popBefore = beforeSave.countries["BRA"]!!.populationState
        assertEquals(202602, popBefore.lastPopulationProcessedYearMonth)
        assertEquals(2, popBefore.history.size)

        assertTrue(repo.saveAtomically(beforeSave).isSuccess)

        // 1) Reload v4 in SAME month (Feb 6) -> advance 5 days inside Feb -> ZERO duplicate demographic cycle
        val loaded = repo.loadLatest(doc)
        assertTrue(loaded is SaveLoadResult.Loaded)
        val restored = (loaded as SaveLoadResult.Loaded).state
        assertNull("v4 save must not report migration", loaded.migratedFromVersion)
        assertEquals(SimulationConfig.CURRENT_SAVE_VERSION, restored.saveVersion)

        val restoredPop = restored.countries["BRA"]!!.populationState
        assertEquals(popBefore.totalPopulation, restoredPop.totalPopulation)
        assertEquals(popBefore.ageGroups, restoredPop.ageGroups)
        assertEquals(popBefore.healthIndex, restoredPop.healthIndex, 1e-6)
        assertEquals(popBefore.educationIndex, restoredPop.educationIndex, 1e-6)
        assertEquals(popBefore.livingStandardIndex, restoredPop.livingStandardIndex, 1e-6)
        assertEquals(popBefore.povertyRate, restoredPop.povertyRate, 1e-6)

        val engine2 = SimulationEngine()
        engine2.restoreSavedMatch(restored, doc)
        engine2.setPaused(false)
        engine2.setSpeed(SimSpeed.X2)
        repeat(63) { engine2.advanceByElapsedSeconds(0.2) } // Feb 11 (same month)
        val popAfterSameMonth = engine2.gameState.value.countries["BRA"]!!.populationState
        assertEquals(popBefore.history.size, popAfterSameMonth.history.size)
        assertEquals(popBefore.totalPopulation, popAfterSameMonth.totalPopulation)

        // 2) Legacy Stage 3 (v3 without population_state) -> automatic migration to v4 without losing economy/gov
        repo.backupFile.delete()
        val v3Countries = JSONArray().apply {
            for (c in doc.countries) {
                val sim = beforeSave.countries[c.id]!!
                put(
                    JSONObject()
                        .put("id", c.id)
                        .put("name", c.name)
                        .put("is_player", c.id == "BRA")
                        .put("economy", JSONObject().put("gdp", sim.economy.gdp).put("treasury", 44444.0).put("tax_rate", 0.29))
                        .put("government", JSONObject().put("approval", 66.5).put("stability", 71.0))
                )
            }
        }
        val v3Payload = JSONObject()
            .put("match_id", "stage3-legacy-match")
            .put("player_country_id", "BRA")
            .put("year", 2026)
            .put("month", 5)
            .put("day", 14)
            .put("is_paused", true)
            .put("speed", "X1")
            .put("tick_count", 133)
            .put("last_processed_ym", 202605)
            .put("countries", v3Countries)
            .toString()
        val v3Crc = CRC32().apply { update(v3Payload.toByteArray(Charsets.UTF_8)) }.value
        repo.primaryFile.writeText(
            JSONObject()
                .put("save_version", SimulationConfig.STAGE_3_SAVE_VERSION)
                .put("checksum_crc32", v3Crc)
                .put("payload_raw", v3Payload)
                .toString()
        )

        val migrated = repo.loadLatest(doc)
        assertTrue("v3 save must migrate cleanly to v4", migrated is SaveLoadResult.Loaded)
        val mig = migrated as SaveLoadResult.Loaded
        assertEquals(3, mig.migratedFromVersion)
        assertEquals(SimulationConfig.CURRENT_SAVE_VERSION, mig.state.saveVersion)
        assertEquals(SimCalendarDate(2026, 5, 14), mig.state.calendar)
        val migBra = mig.state.countries["BRA"]!!
        assertEquals(44444.0, migBra.economy.treasury, 1e-6)
        assertEquals(66.5, migBra.government.approvalRating, 1e-6)
        assertEquals(202605, migBra.populationState.lastPopulationProcessedYearMonth)
        assertPopulationInvariants(migBra.populationState, "BRA")

        // 3) Corrupted/invalid demographic fields inside v4 save are safely sanitized instead of crashing
        val dirtyPopJson = JSONObject()
            .put("total", -5000L)
            .put("age_0_14", 999999L)
            .put("age_15_64", -20L)
            .put("age_65_plus", 10L)
            .put("labor", 999999999L)
            .put("emp", 500000L)
            .put("health", 500.0)
            .put("edu", -99.0)
            .put("living", 250.0)
            .put("poverty", -12.0)
            .put("mig_en", false)
            .put("mig_bal", 12345L)
        val dirtyPayload = JSONObject()
            .put("match_id", "dirty-v4")
            .put("player_country_id", "BRA")
            .put("year", 2026)
            .put("month", 4)
            .put("day", 1)
            .put("countries", JSONArray().put(JSONObject().put("id", "BRA").put("name", "Brasil").put("is_player", true).put("population_state", dirtyPopJson)))
            .toString()
        val dirtyCrc = CRC32().apply { update(dirtyPayload.toByteArray(Charsets.UTF_8)) }.value
        repo.primaryFile.writeText(
            JSONObject()
                .put("save_version", SimulationConfig.CURRENT_SAVE_VERSION)
                .put("checksum_crc32", dirtyCrc)
                .put("payload_raw", dirtyPayload)
                .toString()
        )

        val sanitizedResult = repo.loadLatest(doc)
        assertTrue("Dirty demographic save must recover safely", sanitizedResult is SaveLoadResult.Loaded)
        val cleanPop = (sanitizedResult as SaveLoadResult.Loaded).state.countries["BRA"]!!.populationState
        assertPopulationInvariants(cleanPop, "BRA")
        assertEquals("Disabled migration must sanitize non-zero balance back to 0", 0L, cleanPop.migrationBalance)
        assertEquals(100.0, cleanPop.healthIndex, 1e-6)
        assertEquals(0.0, cleanPop.educationIndex, 1e-6)
        assertEquals(100.0, cleanPop.livingStandardIndex, 1e-6)
        assertEquals(0.0, cleanPop.povertyRate, 1e-6)
    }

    @Test
    fun `ultra quality tier resolves full-world Ultra HD 4K global map dimensions cleanly`() {
        val (uW4k, uH4k) = WorldTextureBaker.resolveGlobalTerrainDimensions(
            qualityTier = WorldTextureBaker.TIER_ULTRA,
            maxHeapMb = 512L
        )
        val (uWStd, uHStd) = WorldTextureBaker.resolveGlobalTerrainDimensions(
            qualityTier = WorldTextureBaker.TIER_ULTRA,
            maxHeapMb = 256L
        )
        val (highW, _) = WorldTextureBaker.resolveGlobalTerrainDimensions(
            qualityTier = WorldTextureBaker.TIER_HIGH,
            maxHeapMb = 512L
        )
        val (medW, _) = WorldTextureBaker.resolveGlobalTerrainDimensions(
            qualityTier = WorldTextureBaker.TIER_MEDIUM,
            maxHeapMb = 512L
        )
        val (lowW, _) = WorldTextureBaker.resolveGlobalTerrainDimensions(
            qualityTier = WorldTextureBaker.TIER_LOW,
            maxHeapMb = 512L
        )

        assertEquals(4096, uW4k)
        assertEquals(2133, uH4k)
        assertEquals(3840, uWStd)
        assertEquals(2000, uHStd)
        assertTrue("High tier stays faster than 4K Ultra", highW in 2048..2560)
        assertTrue("Medium tier sits cleanly between Low and High", medW in 1600..2048)
        assertTrue("Low tier stays lightweight", lowW <= 1440)
        assertTrue("Cache schema bumped for Stage 7 HD & relief artifacts", OrbeCacheManager.CURRENT_SCHEMA_VERSION >= 8)
    }

    private fun assertPopulationInvariants(pop: PopulationState, id: String) {
        assertTrue("totalPopulation >= 0 for $id", pop.totalPopulation >= 0L)
        assertTrue("births >= 0 for $id", pop.birthsPerPeriod >= 0L)
        assertTrue("deaths >= 0 for $id", pop.deathsPerPeriod >= 0L)
        assertTrue("age0to14 >= 0 for $id", pop.ageGroups.age0to14 >= 0L)
        assertTrue("age15to64 >= 0 for $id", pop.ageGroups.age15to64 >= 0L)
        assertTrue("age65Plus >= 0 for $id", pop.ageGroups.age65Plus >= 0L)
        assertEquals(
            "Age groups MUST sum strictly to totalPopulation for $id",
            pop.totalPopulation,
            pop.ageGroups.total
        )
        assertTrue("laborForce <= age15to64 for $id", pop.laborForce in 0L..pop.ageGroups.age15to64)
        assertTrue("employed >= 0 for $id", pop.employedPopulation >= 0L)
        assertTrue("unemployed >= 0 for $id", pop.unemployedPopulation >= 0L)
        assertEquals("employed + unemployed == laborForce for $id", pop.laborForce, pop.employedPopulation + pop.unemployedPopulation)
        assertTrue("employmentRate in [0,1] for $id", pop.employmentRate.isFinite() && pop.employmentRate in 0.0..1.0)
        assertTrue("unemploymentRate in [0,1] for $id", pop.unemploymentRate.isFinite() && pop.unemploymentRate in 0.0..1.0)
        if (pop.laborForce > 0L) {
            assertEquals("employmentRate + unemploymentRate == 1.0 for $id", 1.0, pop.employmentRate + pop.unemploymentRate, 1e-6)
        }
        assertTrue("healthIndex in [0,100] for $id", pop.healthIndex.isFinite() && pop.healthIndex in 0.0..100.0)
        assertTrue("educationIndex in [0,100] for $id", pop.educationIndex.isFinite() && pop.educationIndex in 0.0..100.0)
        assertTrue("livingStandardIndex in [0,100] for $id", pop.livingStandardIndex.isFinite() && pop.livingStandardIndex in 0.0..100.0)
        assertTrue("povertyRate in [0,100] for $id", pop.povertyRate.isFinite() && pop.povertyRate in 0.0..100.0)
        assertTrue("populationGrowthRate finite for $id", pop.populationGrowthRate.isFinite())
    }
}
