package com.example

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.example.geo.FallbackWorldData
import com.example.geo.GeoJsonParser
import com.example.geo.WorldMapDocument
import com.example.simulation.GovernmentCatalog
import com.example.simulation.GovernmentSystem
import com.example.simulation.MinistryId
import com.example.simulation.MinistryPriority
import com.example.simulation.PoliticalConfig
import com.example.simulation.PoliticalMetricTarget
import com.example.simulation.PoliticalState
import com.example.simulation.PoliticalSystem
import com.example.simulation.PopulationSystem
import com.example.simulation.PresidentialDecisionRequest
import com.example.simulation.SaveGameRepository
import com.example.simulation.SaveLoadResult
import com.example.simulation.SimCalendarDate
import com.example.simulation.SimSpeed
import com.example.simulation.SimSystemPhase
import com.example.simulation.SimulationConfig
import com.example.simulation.SimulationEngine
import com.example.simulation.SocialGroupApprovals
import kotlinx.coroutines.runBlocking
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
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
class OrbePoliticalSystemTest {

    private lateinit var context: Context
    private lateinit var doc: WorldMapDocument

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        File(context.filesDir, "orbe_saves").deleteRecursively()
        doc = GeoJsonParser.parseNaturalEarthGeoJson(FallbackWorldData.buildGeoJsonString(), isFullDataset = false)
    }

    @Test
    fun `politics initializes cleanly for all countries as single source of truth including incomplete territories`() {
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
        val state = engine.gameState.value

        for (c in doc.countries) {
            val sim = state.countries[c.id]!!
            val gov = sim.government
            val pol = gov.political
            assertPoliticalInvariants(pol, c.id)
            assertEquals("Government.approvalRating must mirror PoliticalState.approvalRating", gov.approvalRating, pol.approvalRating, 1e-6)
            assertEquals("Government.stability must mirror PoliticalState.stability", gov.stability, pol.stability, 1e-6)
            assertEquals("Weighted average of 3 groups must equal approvalRating on Day 1", pol.groupApprovals.weightedApproval, pol.approvalRating, 1e-6)
            assertEquals(1, pol.history.size)
            assertEquals(SimCalendarDate.INITIAL.yearMonthKey, pol.lastPoliticalProcessedYearMonth)
        }

        // Verify fallback/incomplete territory (pop = 0L) initializes with valid bounded political indicators
        val antarctica = doc.countries.first().copy(id = "ATA", iso2 = "AQ", name = "Antártida", pop = 0L)
        val sampleEcon = state.countries.values.first().economy
        val ataPop = PopulationSystem.createInitialPopulation(antarctica, sampleEcon)
        val ataGov = GovernmentSystem.createInitialGovernment(antarctica, sampleEcon, isPlayer = false, population = ataPop)
        assertPoliticalInvariants(ataGov.political, "ATA")
        assertEquals(ataGov.approvalRating, ataGov.political.approvalRating, 1e-6)
        assertEquals(ataGov.stability, ataGov.political.stability, 1e-6)
    }

    @Test
    fun `popular approval and 3 social groups respond coherently to real economic, policy, and demographic drivers`() {
        val engine = SimulationEngine()
        engine.initializeNewMatch(doc)
        val baseBra = engine.gameState.value.countries["BRA"]!!

        // Scenario A: Severe economic/social stress (high inflation, high unemployment, heavy taxes, high poverty)
        val stressedBra = baseBra.copy(
            economy = baseBra.economy.copy(
                inflationRate = 0.14,
                taxRate = 0.44,
                economicGrowthRate = -0.015,
                budgetBalance = -baseBra.economy.gdp / 12.0 * 0.10,
                publicDebt = baseBra.economy.gdp * 1.25
            ),
            populationState = baseBra.populationState.copy(
                unemploymentRate = 0.16,
                employmentRate = 0.84,
                healthIndex = 42.0,
                educationIndex = 44.0,
                livingStandardIndex = 40.0,
                povertyRate = 38.0
            )
        )

        // Scenario B: Favorable economy + strong public services + active health policy
        val healthDef = GovernmentCatalog.getById("policy_health_investment")!!
        val healthyGov = baseBra.government.copy(
            ministries = baseBra.government.ministries.map {
                when (it.ministryId) {
                    MinistryId.HEALTH.stableId, MinistryId.EDUCATION.stableId -> it.copy(priority = MinistryPriority.HIGH)
                    else -> it
                }
            },
            activePolicies = listOf(
                com.example.simulation.ActivePolicyState(
                    policyId = healthDef.policyId,
                    ministryId = healthDef.ministryId.stableId,
                    startedYearMonth = 202601,
                    remainingMonths = 12,
                    monthlyRecurringCost = 100.0
                )
            )
        )
        val favorableBra = baseBra.copy(
            economy = baseBra.economy.copy(
                inflationRate = 0.024,
                taxRate = 0.24,
                economicGrowthRate = 0.038,
                budgetBalance = baseBra.economy.gdp / 12.0 * 0.02,
                publicDebt = baseBra.economy.gdp * 0.45
            ),
            government = healthyGov,
            populationState = baseBra.populationState.copy(
                unemploymentRate = 0.045,
                employmentRate = 0.955,
                healthIndex = 78.0,
                educationIndex = 76.0,
                livingStandardIndex = 75.0,
                povertyRate = 8.0
            )
        )

        val stressedNext = PoliticalSystem.stepMonthlyCountryPolitics(stressedBra, 202602)
        val favorableNext = PoliticalSystem.stepMonthlyCountryPolitics(favorableBra, 202602)

        assertPoliticalInvariants(stressedNext, "BRA_STRESSED")
        assertPoliticalInvariants(favorableNext, "BRA_FAVORABLE")

        assertTrue(
            "Stressed economy/society must pull approval downward (delta=${stressedNext.trends.approvalDelta})",
            stressedNext.trends.approvalDelta < -0.5
        )
        assertTrue(
            "Favorable economy + health/education policies must raise approval (delta=${favorableNext.trends.approvalDelta})",
            favorableNext.trends.approvalDelta > 0.5
        )
        assertTrue(
            "Monthly approval change must respect MAX_APPROVAL_DELTA_PER_MONTH cap",
            abs(stressedNext.trends.approvalDelta) <= PoliticalConfig.MAX_APPROVAL_DELTA_PER_MONTH + 1e-6 &&
                abs(favorableNext.trends.approvalDelta) <= PoliticalConfig.MAX_APPROVAL_DELTA_PER_MONTH + 1e-6
        )

        // Verify real calculated factors exist and match the true direction of stress vs favorability
        assertTrue("Stressed month must report real negative factors", stressedNext.recentFactors.any { it.impact < 0.0 })
        assertTrue("Favorable month must report real positive factors", favorableNext.recentFactors.any { it.impact > 0.0 })
        assertTrue(
            "High inflation must appear as a real negative factor under 14% inflation",
            stressedNext.recentFactors.any { it.factorKey == "inflation" && it.impact < 0.0 }
        )

        // Verify social groups react differentially (isolate high unemployment from balanced fiscal/group baseline)
        val neutralGroups = SocialGroupApprovals(58.0, 58.0, 58.0)
        val highUnempOnly = baseBra.copy(
            economy = baseBra.economy.copy(
                inflationRate = 0.025,
                taxRate = com.example.simulation.EconomyConfig.NEUTRAL_TAX_RATE,
                economicGrowthRate = 0.016,
                budgetBalance = 0.0,
                publicDebt = baseBra.economy.gdp * 0.50
            ),
            government = baseBra.government.copy(
                approvalRating = 58.0,
                political = baseBra.government.political.copy(
                    approvalRating = 58.0,
                    groupApprovals = neutralGroups
                )
            ),
            populationState = baseBra.populationState.copy(
                unemploymentRate = 0.16,
                employmentRate = 0.84,
                healthIndex = 58.0,
                educationIndex = 58.0,
                livingStandardIndex = 58.0,
                povertyRate = 16.0
            )
        )
        val unempNext = PoliticalSystem.stepMonthlyCountryPolitics(highUnempOnly, 202602)
        assertTrue(
            "High unemployment must hit Workers harder than Productive Sector (w=${unempNext.trends.workersDelta}, p=${unempNext.trends.productiveSectorDelta})",
            unempNext.trends.workersDelta < unempNext.trends.productiveSectorDelta
        )
    }

    @Test
    fun `stability is genuinely distinct from popular approval and legitimacy evolves slower than raw approval`() {
        val engine = SimulationEngine()
        engine.initializeNewMatch(doc)
        val baseBra = engine.gameState.value.countries["BRA"]!!

        // Start both cases from identical approval/stability/trust/legitimacy
        val alignedPol = baseBra.government.political.copy(
            approvalRating = 58.0,
            stability = 60.0,
            governmentTrust = 58.0,
            institutionalLegitimacy = 62.0,
            groupApprovals = SocialGroupApprovals(58.0, 58.0, 58.0)
        )
        val alignedGov = baseBra.government.copy(approvalRating = 58.0, stability = 60.0, political = alignedPol)

        // Country A: High fiscal distress & weak internal security/admin -> hits stability hard
        val unstableCase = baseBra.copy(
            economy = baseBra.economy.copy(
                budgetBalance = -baseBra.economy.gdp / 12.0 * 0.12,
                publicDebt = baseBra.economy.gdp * 1.40,
                inflationRate = 0.09
            ),
            government = alignedGov.copy(
                ministries = alignedGov.ministries.map {
                    if (it.ministryId == MinistryId.INTERNAL_SECURITY.stableId || it.ministryId == MinistryId.PUBLIC_ADMINISTRATION.stableId) {
                        it.copy(priority = MinistryPriority.LOW)
                    } else it
                }
            )
        )

        // Country B: Disciplined finances + high internal security/admin priority -> strengthens stability
        val stableCase = baseBra.copy(
            economy = baseBra.economy.copy(
                budgetBalance = baseBra.economy.gdp / 12.0 * 0.02,
                publicDebt = baseBra.economy.gdp * 0.42,
                inflationRate = 0.025
            ),
            government = alignedGov.copy(
                ministries = alignedGov.ministries.map {
                    if (it.ministryId == MinistryId.INTERNAL_SECURITY.stableId || it.ministryId == MinistryId.PUBLIC_ADMINISTRATION.stableId) {
                        it.copy(priority = MinistryPriority.HIGH)
                    } else it
                }
            )
        )

        val nextUnstable = PoliticalSystem.stepMonthlyCountryPolitics(unstableCase, 202602)
        val nextStable = PoliticalSystem.stepMonthlyCountryPolitics(stableCase, 202602)

        assertTrue(
            "Fiscal crisis + low security must reduce stability relative to disciplined + high security (u=${nextUnstable.stability}, s=${nextStable.stability})",
            nextUnstable.stability < nextStable.stability - 0.8
        )
        assertNotEquals(
            "Stability and approval must NOT be identical copies",
            nextStable.approvalRating,
            nextStable.stability,
            0.05
        )
        assertTrue(
            "Institutional legitimacy must move slower than raw approval under shock",
            abs(nextUnstable.trends.legitimacyDelta) <= PoliticalConfig.MAX_LEGITIMACY_DELTA_PER_MONTH + 1e-6 &&
                abs(nextUnstable.trends.legitimacyDelta) < abs(nextUnstable.trends.approvalDelta) + 0.5
        )
    }

    @Test
    fun `governance modifiers affect policy upfront cost and admin efficiency within bounds without duplicating ministry expenses`() {
        val engine = SimulationEngine()
        engine.initializeNewMatch(doc)
        val bra = engine.gameState.value.countries["BRA"]!!
        val healthDef = GovernmentCatalog.getById("policy_health_investment")!!

        val neutralPol = bra.government.political.copy(
            approvalRating = 58.0,
            stability = 60.0,
            governmentTrust = 58.0,
            institutionalLegitimacy = 62.0
        )
        val weakPol = neutralPol.copy(
            approvalRating = 24.0,
            stability = 28.0,
            governmentTrust = 25.0,
            institutionalLegitimacy = 38.0
        )
        val strongPol = neutralPol.copy(
            approvalRating = 86.0,
            stability = 88.0,
            governmentTrust = 84.0,
            institutionalLegitimacy = 85.0
        )

        val neutralMod = PoliticalSystem.computeGovernanceModifiers(neutralPol)
        val weakMod = PoliticalSystem.computeGovernanceModifiers(weakPol)
        val strongMod = PoliticalSystem.computeGovernanceModifiers(strongPol)

        assertEquals(1.0, neutralMod.policyUpfrontCostMultiplier, 1e-9)
        assertEquals(1.0, neutralMod.adminCostMultiplier, 1e-9)
        assertEquals(0.0, neutralMod.revenueComplianceDelta, 1e-9)

        assertTrue(
            "Weak governance must raise policy upfront multiplier within (1.0, 1.25]",
            weakMod.policyUpfrontCostMultiplier > 1.05 &&
                weakMod.policyUpfrontCostMultiplier <= PoliticalConfig.MAX_POLICY_UPFRONT_MULTIPLIER + 1e-9
        )
        assertTrue(
            "Weak governance must raise admin cost multiplier within (1.0, 1.08]",
            weakMod.adminCostMultiplier > 1.02 &&
                weakMod.adminCostMultiplier <= PoliticalConfig.MAX_ADMIN_COST_MULTIPLIER + 1e-9
        )
        assertTrue(
            "Weak governance must modestly reduce revenue compliance within [-0.025, 0.0)",
            weakMod.revenueComplianceDelta < -0.005 &&
                weakMod.revenueComplianceDelta >= PoliticalConfig.MIN_REVENUE_COMPLIANCE_DELTA - 1e-9
        )

        assertTrue(
            "Strong governance must slightly discount policy upfront multiplier within [0.92, 1.0)",
            strongMod.policyUpfrontCostMultiplier < 0.98 &&
                strongMod.policyUpfrontCostMultiplier >= PoliticalConfig.MIN_POLICY_UPFRONT_MULTIPLIER - 1e-9
        )
        assertTrue(
            "Strong governance must slightly improve admin efficiency within [0.95, 1.0)",
            strongMod.adminCostMultiplier < 0.99 &&
                strongMod.adminCostMultiplier >= PoliticalConfig.MIN_ADMIN_COST_MULTIPLIER - 1e-9
        )

        // Policy quote reflects governance upfront cost multiplier cleanly
        val (upNeutral, recNeutral) = GovernmentCatalog.quoteCosts(healthDef, bra.economy, neutralPol)
        val (upWeak, recWeak) = GovernmentCatalog.quoteCosts(healthDef, bra.economy, weakPol)
        val (upStrong, recStrong) = GovernmentCatalog.quoteCosts(healthDef, bra.economy, strongPol)
        assertTrue("Weak governance raises policy upfront cost", upWeak > upNeutral * 1.05)
        assertTrue("Strong governance discounts policy upfront cost", upStrong < upNeutral * 0.98)
        assertEquals("Recurring policy cost remains transparent and unmultiplied", recNeutral, recWeak, 1e-6)
        assertEquals(recNeutral, recStrong, 1e-6)

        // Zero-duplication invariant: sum(9 ministry budgets) == non-interest Stage 2 expenses under weak, neutral & strong governance!
        for ((label, pol) in listOf("weak" to weakPol, "neutral" to neutralPol, "strong" to strongPol)) {
            val syncedGov = GovernmentSystem.syncMinistryBudgets(
                bra.government.copy(approvalRating = pol.approvalRating, stability = pol.stability, political = pol),
                bra.economy.gdp
            )
            val reconciledEcon = GovernmentSystem.reconcileEconomyPreview(bra.economy, syncedGov)
            val ministrySum = syncedGov.ministries.sumOf { it.allocatedBudgetMonthly }
            val nonInterestExp = reconciledEcon.expenses.total - reconciledEcon.expenses.debtInterest
            assertEquals(
                "Zero-duplication invariant MUST hold under $label governance",
                nonInterestExp,
                ministrySum,
                1e-5
            )
        }
    }

    @Test
    fun `pause freezes politics completely, monthly update executes strictly once per month, and FPS does not alter outcome`() {
        val engine = SimulationEngine()
        engine.initializeNewMatch(doc)
        engine.assumeGovernment("BRA")

        // 1) Pause freeze
        val pausedBefore = engine.gameState.value.countries["BRA"]!!.government.political
        engine.setPaused(true)
        repeat(600) { engine.advanceByElapsedSeconds(1.0 / 60.0) }
        val pausedAfter = engine.gameState.value.countries["BRA"]!!.government.political
        assertEquals("Pause must freeze political state identically", pausedBefore, pausedAfter)

        // 2) Single execution per month (advance through Feb 1 -> Feb 15 -> still only 1 monthly update for 202602)
        engine.setPaused(false)
        engine.setSpeed(SimSpeed.X2)
        repeat(388) { engine.advanceByElapsedSeconds(0.2) } // Feb 1, 2026
        val feb1Pol = engine.gameState.value.countries["BRA"]!!.government.political
        assertEquals(SimCalendarDate(2026, 2, 1), engine.gameState.value.calendar)
        assertEquals(202602, feb1Pol.lastPoliticalProcessedYearMonth)
        assertEquals(2, feb1Pol.history.size)

        repeat(180) { engine.advanceByElapsedSeconds(0.2) } // ~Feb 15, 2026 (still February)
        val febMidPol = engine.gameState.value.countries["BRA"]!!.government.political
        assertEquals(2, engine.gameState.value.calendar.month)
        assertEquals("Additional days in same month must NOT re-run monthly political tick", feb1Pol, febMidPol)

        // 3) FPS independence: 120 FPS vs 15 FPS over 2 full simulated months produce identical political states
        val engine120 = SimulationEngine()
        val engine15 = SimulationEngine()
        engine120.initializeNewMatch(doc)
        engine15.initializeNewMatch(doc)
        engine120.setPaused(false)
        engine15.setPaused(false)
        engine120.setSpeed(SimSpeed.X2)
        engine15.setSpeed(SimSpeed.X2)

        val totalSeconds = 152.0 // 60.8 simulated days at X2 (safely mid-day past Feb 1 & Mar 1 -> avoids exact int boundary)
        val steps120 = (totalSeconds * 120.0).toInt()
        val steps15 = (totalSeconds * 15.0).toInt()
        repeat(steps120) { engine120.advanceByElapsedSeconds(1.0 / 120.0) }
        repeat(steps15) { engine15.advanceByElapsedSeconds(1.0 / 15.0) }

        assertEquals(engine120.gameState.value.calendar, engine15.gameState.value.calendar)
        val pol120 = engine120.gameState.value.countries["BRA"]!!.government.political
        val pol15 = engine15.gameState.value.countries["BRA"]!!.government.political
        assertEquals("120 FPS and 15 FPS must produce identical approval", pol120.approvalRating, pol15.approvalRating, 1e-9)
        assertEquals("120 FPS and 15 FPS must produce identical stability", pol120.stability, pol15.stability, 1e-9)
        assertEquals("120 FPS and 15 FPS must produce identical trust", pol120.governmentTrust, pol15.governmentTrust, 1e-9)
        assertEquals("120 FPS and 15 FPS must produce identical legitimacy", pol120.institutionalLegitimacy, pol15.institutionalLegitimacy, 1e-9)
        assertEquals("120 FPS and 15 FPS must produce identical history length", pol120.history.size, pol15.history.size)
        assertEquals(3, pol120.history.size) // Jan seed + Feb + Mar
    }

    @Test
    fun `save v5 round-trip, same-month reload without duplicate tick, v4-to-v5 migration, and dirty political sanitization`() = runBlocking {
        val repo = SaveGameRepository(context)
        val engine = SimulationEngine()
        engine.initializeNewMatch(doc)
        engine.assumeGovernment("BRA")
        engine.executePresidentialDecision(
            PresidentialDecisionRequest.ActivatePolicy("policy_health_investment", "k_pol_save")
        )
        engine.setPaused(false)
        engine.setSpeed(SimSpeed.X2)
        repeat(388) { engine.advanceByElapsedSeconds(0.2) } // Feb 1, 2026
        repeat(63) { engine.advanceByElapsedSeconds(0.2) }  // Feb 6, 2026

        val beforeSave = engine.gameState.value
        val polBefore = beforeSave.countries["BRA"]!!.government.political
        assertEquals(202602, polBefore.lastPoliticalProcessedYearMonth)
        assertEquals(2, polBefore.history.size)
        assertTrue(repo.saveAtomically(beforeSave).isSuccess)

        // 1) Round-trip v5 + same-month reload -> ZERO duplicate political cycle
        val loaded = repo.loadLatest(doc)
        assertTrue(loaded is SaveLoadResult.Loaded)
        val restored = (loaded as SaveLoadResult.Loaded).state
        assertNull("v5 save must not report migration", loaded.migratedFromVersion)
        assertEquals(SimulationConfig.CURRENT_SAVE_VERSION, restored.saveVersion)

        val restoredPol = restored.countries["BRA"]!!.government.political
        assertEquals(polBefore.approvalRating, restoredPol.approvalRating, 1e-6)
        assertEquals(polBefore.stability, restoredPol.stability, 1e-6)
        assertEquals(polBefore.governmentTrust, restoredPol.governmentTrust, 1e-6)
        assertEquals(polBefore.institutionalLegitimacy, restoredPol.institutionalLegitimacy, 1e-6)
        assertEquals(polBefore.groupApprovals.workers, restoredPol.groupApprovals.workers, 1e-6)
        assertEquals(polBefore.groupApprovals.middleClass, restoredPol.groupApprovals.middleClass, 1e-6)
        assertEquals(polBefore.groupApprovals.productiveSector, restoredPol.groupApprovals.productiveSector, 1e-6)
        assertEquals(polBefore.history.size, restoredPol.history.size)
        assertEquals(polBefore.recentFactors.size, restoredPol.recentFactors.size)

        val engine2 = SimulationEngine()
        engine2.restoreSavedMatch(restored, doc)
        engine2.setPaused(false)
        engine2.setSpeed(SimSpeed.X2)
        repeat(63) { engine2.advanceByElapsedSeconds(0.2) } // Feb 11 (same month)
        val polAfterSameMonth = engine2.gameState.value.countries["BRA"]!!.government.political
        assertEquals(polBefore.history.size, polAfterSameMonth.history.size)
        assertEquals(polBefore.approvalRating, polAfterSameMonth.approvalRating, 1e-9)
        assertEquals(polBefore.stability, polAfterSameMonth.stability, 1e-9)

        // 2) Legacy Stage 4 (v4 without "political" block) -> automatic migration to v5
        repo.backupFile.delete()
        val v4Countries = JSONArray().apply {
            for (c in doc.countries) {
                val sim = beforeSave.countries[c.id]!!
                put(
                    JSONObject()
                        .put("id", c.id)
                        .put("name", c.name)
                        .put("is_player", c.id == "BRA")
                        .put("economy", JSONObject().put("gdp", sim.economy.gdp).put("treasury", 55555.0).put("tax_rate", 0.30))
                        .put("government", JSONObject().put("approval", 63.5).put("stability", 69.0).put("last_ym", 202605))
                )
            }
        }
        val v4Payload = JSONObject()
            .put("match_id", "stage4-legacy-match")
            .put("player_country_id", "BRA")
            .put("year", 2026)
            .put("month", 5)
            .put("day", 14)
            .put("is_paused", true)
            .put("speed", "X1")
            .put("tick_count", 133)
            .put("last_processed_ym", 202605)
            .put("countries", v4Countries)
            .toString()
        val v4Crc = CRC32().apply { update(v4Payload.toByteArray(Charsets.UTF_8)) }.value
        repo.primaryFile.writeText(
            JSONObject()
                .put("save_version", SimulationConfig.STAGE_4_SAVE_VERSION)
                .put("checksum_crc32", v4Crc)
                .put("payload_raw", v4Payload)
                .toString()
        )

        val migrated = repo.loadLatest(doc)
        assertTrue("v4 save must migrate cleanly to v5", migrated is SaveLoadResult.Loaded)
        val mig = migrated as SaveLoadResult.Loaded
        assertEquals(4, mig.migratedFromVersion)
        assertEquals(SimulationConfig.CURRENT_SAVE_VERSION, mig.state.saveVersion)
        val migBra = mig.state.countries["BRA"]!!
        assertEquals(55555.0, migBra.economy.treasury, 1e-6)
        assertEquals(63.5, migBra.government.approvalRating, 1e-6)
        assertEquals(63.5, migBra.government.political.approvalRating, 1e-6)
        assertEquals(69.0, migBra.government.stability, 1e-6)
        assertEquals(69.0, migBra.government.political.stability, 1e-6)
        assertEquals(202605, migBra.government.political.lastPoliticalProcessedYearMonth)
        assertPoliticalInvariants(migBra.government.political, "BRA_MIGRATED")

        // 3) Corrupted/invalid political fields inside v5 save recover cleanly via sanitization
        val dirtyPolJson = JSONObject()
            .put("app", 550.0)
            .put("stab", -42.0)
            .put("trust", 999.0)
            .put("legit", -88.0)
            .put("groups", JSONObject().put("w", 250.0).put("m", -10.0).put("p", 120.0))
            .put("factors", JSONArray().put(JSONObject().put("k", "bad").put("lbl", "Teste").put("tgt", "INVALID_ENUM").put("imp", 1.5).put("ym", 202604)))
        val dirtyGovJson = JSONObject()
            .put("approval", 550.0)
            .put("stability", -42.0)
            .put("political", dirtyPolJson)
        val dirtyPayload = JSONObject()
            .put("match_id", "dirty-v5")
            .put("player_country_id", "BRA")
            .put("year", 2026)
            .put("month", 4)
            .put("day", 1)
            .put("countries", JSONArray().put(JSONObject().put("id", "BRA").put("name", "Brasil").put("is_player", true).put("government", dirtyGovJson)))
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
        assertTrue("Dirty v5 save must recover safely", sanitizedResult is SaveLoadResult.Loaded)
        val cleanBra = (sanitizedResult as SaveLoadResult.Loaded).state.countries["BRA"]!!
        val cleanPol = cleanBra.government.political
        assertPoliticalInvariants(cleanPol, "BRA_DIRTY_V5")
        assertEquals(100.0, cleanPol.approvalRating, 1e-6)
        assertEquals(0.0, cleanPol.stability, 1e-6)
        assertEquals(100.0, cleanPol.governmentTrust, 1e-6)
        assertEquals(0.0, cleanPol.institutionalLegitimacy, 1e-6)
        assertEquals(100.0, cleanPol.groupApprovals.workers, 1e-6)
        assertEquals(0.0, cleanPol.groupApprovals.middleClass, 1e-6)
        assertEquals(100.0, cleanPol.groupApprovals.productiveSector, 1e-6)
        assertEquals(PoliticalMetricTarget.APPROVAL, cleanPol.recentFactors.first().target)
    }

    private fun assertPoliticalInvariants(pol: PoliticalState, id: String) {
        assertTrue("approvalRating in [0,100] for $id", pol.approvalRating.isFinite() && pol.approvalRating in 0.0..100.0)
        assertTrue("stability in [0,100] for $id", pol.stability.isFinite() && pol.stability in 0.0..100.0)
        assertTrue("governmentTrust in [0,100] for $id", pol.governmentTrust.isFinite() && pol.governmentTrust in 0.0..100.0)
        assertTrue("institutionalLegitimacy in [0,100] for $id", pol.institutionalLegitimacy.isFinite() && pol.institutionalLegitimacy in 0.0..100.0)
        assertTrue("workers in [0,100] for $id", pol.groupApprovals.workers.isFinite() && pol.groupApprovals.workers in 0.0..100.0)
        assertTrue("middleClass in [0,100] for $id", pol.groupApprovals.middleClass.isFinite() && pol.groupApprovals.middleClass in 0.0..100.0)
        assertTrue("productiveSector in [0,100] for $id", pol.groupApprovals.productiveSector.isFinite() && pol.groupApprovals.productiveSector in 0.0..100.0)
        assertTrue("history bounded <= MAX_HISTORY_MONTHS for $id", pol.history.size <= PoliticalConfig.MAX_HISTORY_MONTHS)
        assertTrue("recentFactors bounded <= MAX_RECENT_FACTORS for $id", pol.recentFactors.size <= PoliticalConfig.MAX_RECENT_FACTORS)
        assertFalse("dataOrigin must not be blank for $id", pol.dataOrigin.isBlank())
    }
}
