package com.example

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.example.geo.FallbackWorldData
import com.example.geo.GeoJsonParser
import com.example.geo.WorldMapDocument
import com.example.simulation.EconomyConfig
import com.example.simulation.ExpenseCategory
import com.example.simulation.GovernmentCatalog
import com.example.simulation.GovernmentConfig
import com.example.simulation.GovernmentSystem
import com.example.simulation.MinistryId
import com.example.simulation.MinistryPriority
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
import org.junit.Assert.assertNotEquals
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
class OrbeGovernmentAndPoliciesTest {

    private lateinit var context: Context
    private lateinit var doc: WorldMapDocument

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        File(context.filesDir, "orbe_saves").deleteRecursively()
        doc = GeoJsonParser.parseNaturalEarthGeoJson(FallbackWorldData.buildGeoJsonString(), isFullDataset = false)
    }

    @Test
    fun `government initializes cleanly for all countries with 9 stable ministries, 8 policies, and zero expense duplication`() {
        val engine = SimulationEngine()
        assertEquals(
            "Registry must run ECONOMY, GOVERNMENT, POPULATION, POLITICS, INFRASTRUCTURE, TRADE, then DIPLOMACY deterministically",
            listOf(SimSystemPhase.ECONOMY, SimSystemPhase.GOVERNMENT, SimSystemPhase.POPULATION, SimSystemPhase.POLITICS, SimSystemPhase.INFRASTRUCTURE, SimSystemPhase.TRADE, SimSystemPhase.DIPLOMACY),
            engine.registry.registeredPhases()
        )
        engine.initializeNewMatch(doc)
        val state = engine.gameState.value

        // Verify unique stable IDs for all 9 ministries and 8 policies
        assertEquals(9, MinistryId.entries.size)
        assertEquals(9, MinistryId.entries.map { it.stableId }.toSet().size)
        assertEquals(12, GovernmentCatalog.policies.size)
        assertEquals(12, GovernmentCatalog.policies.map { it.policyId }.toSet().size)

        // Verify base ministry category weights sum to exactly 1.00 per non-interest expense category
        for (cat in ExpenseCategory.entries) {
            val weightSum = MinistryId.entries.filter { it.expenseCategory == cat }.sumOf { it.baseCategoryWeight }
            assertEquals("Category $cat ministry weights must sum to 1.0", 1.0, weightSum, 1e-9)
        }

        for (c in doc.countries) {
            val sim = state.countries[c.id]!!
            val gov = sim.government
            assertEquals(c.id, gov.countryId)
            assertNull("Never fabricate real current political leaders", gov.leaderName)
            assertTrue("Uncontrolled countries must be marked simplified scenario", gov.isSimplifiedScenario)
            assertEquals(9, gov.ministries.size)
            assertTrue(gov.approvalRating in GovernmentConfig.APPROVAL_MIN..GovernmentConfig.APPROVAL_MAX)
            assertTrue(gov.stability in GovernmentConfig.STABILITY_MIN..GovernmentConfig.STABILITY_MAX)

            // Zero-duplication invariant: sum of 9 ministry budgets == exact non-interest Stage 2 expenses
            val ministrySum = gov.ministries.sumOf { it.allocatedBudgetMonthly }
            val nonInterestExp = sim.economy.expenses.total - sim.economy.expenses.debtInterest
            assertEquals(
                "Sum of ministry budgets must exactly match non-interest Stage 2 expenses for ${c.id}",
                nonInterestExp,
                ministrySum,
                1e-5
            )
        }
    }

    @Test
    fun `presidential decisions validate requirements, deduct upfront cost once, prevent duplicates, and compose expenses without duplication`() {
        val engine = SimulationEngine()
        engine.initializeNewMatch(doc)
        engine.assumeGovernment("BRA")

        val braBefore = engine.gameState.value.countries["BRA"]!!
        assertFalse("Player country must leave simplified scenario mode", braBefore.government.isSimplifiedScenario)

        val healthDef = GovernmentCatalog.getById("policy_health_investment")!!
        val quote = GovernmentCatalog.quoteCosts(healthDef, braBefore.economy)
        val treasuryBefore = braBefore.economy.treasury
        val servicesBefore = braBefore.economy.expenses.basicServices

        // 1) Activate policy immediately with unique key
        val key = "decision_health_001"
        val res1 = engine.executePresidentialDecision(
            PresidentialDecisionRequest.ActivatePolicy(healthDef.policyId, key)
        )
        assertTrue("Valid policy activation must succeed", res1.success)

        val braAfter = engine.gameState.value.countries["BRA"]!!
        assertEquals(
            "Upfront cost must be debited immediately from treasury",
            treasuryBefore - quote.upfrontCost,
            braAfter.economy.treasury,
            1e-5
        )
        assertEquals(1, braAfter.government.activePolicies.size)
        assertEquals(
            "Recurring cost must appear strictly once in owning ministry category (basicServices)",
            servicesBefore + quote.monthlyRecurringCost,
            braAfter.economy.expenses.basicServices,
            1e-5
        )
        val ministrySumAfter = braAfter.government.ministries.sumOf { it.allocatedBudgetMonthly }
        val nonInterestAfter = braAfter.economy.expenses.total - braAfter.economy.expenses.debtInterest
        assertEquals("Zero expense duplication after activating policy", nonInterestAfter, ministrySumAfter, 1e-5)

        // 2) Rapid-tap duplicate with SAME key -> must be ignored without charging treasury again
        val dupKeyRes = engine.executePresidentialDecision(
            PresidentialDecisionRequest.ActivatePolicy(healthDef.policyId, key)
        )
        assertFalse("Duplicate decision key must be rejected", dupKeyRes.success)
        assertEquals(
            "Treasury must not be charged twice on duplicate tap",
            braAfter.economy.treasury,
            engine.gameState.value.countries["BRA"]!!.economy.treasury,
            1e-6
        )

        // 3) Duplicate activation with DIFFERENT key while already active -> rejected by re-validation
        val dupActiveRes = engine.executePresidentialDecision(
            PresidentialDecisionRequest.ActivatePolicy(healthDef.policyId, "decision_health_002")
        )
        assertFalse("Already-active policy cannot be activated twice", dupActiveRes.success)

        // 4) Incompatible policy enforcement (employment support vs fiscal containment)
        val empRes = engine.executePresidentialDecision(
            PresidentialDecisionRequest.ActivatePolicy("policy_employment_support", "decision_emp_001")
        )
        assertTrue(empRes.success)
        val containmentRes = engine.executePresidentialDecision(
            PresidentialDecisionRequest.ActivatePolicy("policy_fiscal_containment", "decision_cont_001")
        )
        assertFalse("Incompatible policy must be blocked", containmentRes.success)

        // 5) Ministry priority adjustment updates category budget without duplicating expenses
        val prioRes = engine.executePresidentialDecision(
            PresidentialDecisionRequest.SetMinistryPriority(
                ministryId = MinistryId.DEFENSE.stableId,
                priority = MinistryPriority.HIGH,
                decisionKey = "decision_def_high_001"
            )
        )
        assertTrue(prioRes.success)
        val braAfterPrio = engine.gameState.value.countries["BRA"]!!
        val defenseBudget = braAfterPrio.government.ministryState(MinistryId.DEFENSE)!!.allocatedBudgetMonthly
        assertEquals(
            "Defense ministry budget must exactly equal Stage 2 defenseAggregate expense",
            braAfterPrio.economy.expenses.defenseAggregate,
            defenseBudget,
            1e-5
        )
        val totalMinAfterPrio = braAfterPrio.government.ministries.sumOf { it.allocatedBudgetMonthly }
        val totalNonIntAfterPrio = braAfterPrio.economy.expenses.total - braAfterPrio.economy.expenses.debtInterest
        assertEquals("Zero duplication after ministry priority change", totalNonIntAfterPrio, totalMinAfterPrio, 1e-5)

        // 6) Early deactivation removes policy and sets cooldown
        val deactRes = engine.executePresidentialDecision(
            PresidentialDecisionRequest.DeactivatePolicy("policy_employment_support", "decision_emp_off_001")
        )
        assertTrue(deactRes.success)
        val braDeact = engine.gameState.value.countries["BRA"]!!
        assertFalse(braDeact.government.activePolicyIds.contains("policy_employment_support"))
        assertEquals(3, braDeact.government.policyCooldowns["policy_employment_support"])

        // Attempting re-activation during cooldown must fail
        val duringCd = engine.executePresidentialDecision(
            PresidentialDecisionRequest.ActivatePolicy("policy_employment_support", "decision_emp_cd_fail")
        )
        assertFalse("Policy in cooldown cannot be re-activated", duringCd.success)
    }

    @Test
    fun `policy duration expires cleanly into cooldown, approval and stability stay bounded, and pause freezes everything`() {
        val engine = SimulationEngine()
        engine.initializeNewMatch(doc)
        engine.assumeGovernment("BRA")

        val healthRes = engine.executePresidentialDecision(
            PresidentialDecisionRequest.ActivatePolicy("policy_health_investment", "k_health_dur")
        )
        assertTrue(healthRes.success)

        val beforePause = engine.gameState.value.countries["BRA"]!!
        // Engine is paused -> advancing time must NOT mutate approval, stability, remaining months, or treasury
        repeat(100) { engine.advanceByElapsedSeconds(0.2) }
        val stillPaused = engine.gameState.value.countries["BRA"]!!
        assertEquals(beforePause.government.approvalRating, stillPaused.government.approvalRating, 1e-9)
        assertEquals(beforePause.government.stability, stillPaused.government.stability, 1e-9)
        assertEquals(12, stillPaused.government.activePolicies.first().remainingMonths)

        // Unpause and advance 1 month (31 days at 2x = 388 steps of 0.2s)
        engine.setPaused(false)
        engine.setSpeed(SimSpeed.X2)
        val appBefore = stillPaused.government.approvalRating
        val stabBefore = stillPaused.government.stability
        repeat(388) { engine.advanceByElapsedSeconds(0.2) }

        val febState = engine.gameState.value
        assertEquals(SimCalendarDate(2026, 2, 1), febState.calendar)
        val braFeb = febState.countries["BRA"]!!
        assertEquals(11, braFeb.government.activePolicies.first().remainingMonths)
        assertTrue(
            "Single-month approval change must stay bounded within MAX_APPROVAL_DELTA_PER_MONTH",
            abs(braFeb.government.approvalRating - appBefore) <= GovernmentConfig.MAX_APPROVAL_DELTA_PER_MONTH + 1e-6
        )
        assertTrue(
            "Single-month stability change must stay bounded within MAX_STABILITY_DELTA_PER_MONTH",
            abs(braFeb.government.stability - stabBefore) <= GovernmentConfig.MAX_STABILITY_DELTA_PER_MONTH + 1e-6
        )

        // Advance 11 more months (~335 days at 2x = 4190 steps of 0.2s) -> 12-month policy must expire into cooldown
        repeat(4190) { engine.advanceByElapsedSeconds(0.2) }
        val braAfterYear = engine.gameState.value.countries["BRA"]!!
        assertFalse(
            "12-month policy must expire after 12 monthly cycles",
            braAfterYear.government.activePolicyIds.contains("policy_health_investment")
        )
        assertTrue(braAfterYear.government.approvalRating in 0.0..100.0)
        assertTrue(braAfterYear.government.stability in 0.0..100.0)
    }

    @Test
    fun `switching to a new country government resets the match cleanly from zero while re-selecting same country is a no-op`() {
        val engine = SimulationEngine()
        engine.initializeNewMatch(doc)
        engine.assumeGovernment("BRA")
        val braMatchId = engine.gameState.value.matchId

        engine.executePresidentialDecision(
            PresidentialDecisionRequest.ActivatePolicy("policy_health_investment", "k_reset_test")
        )
        engine.setPaused(false)
        engine.setSpeed(SimSpeed.X2)
        repeat(388) { engine.advanceByElapsedSeconds(0.2) } // Advance to Feb 1, 2026

        assertEquals(SimCalendarDate(2026, 2, 1), engine.gameState.value.calendar)
        assertEquals(1, engine.gameState.value.countries["BRA"]!!.government.activePolicies.size)

        // Calling assumeGovernment on the ALREADY controlled country must NOT wipe progress
        engine.assumeGovernment("BRA")
        assertEquals(braMatchId, engine.gameState.value.matchId)
        assertEquals(SimCalendarDate(2026, 2, 1), engine.gameState.value.calendar)
        assertEquals(1, engine.gameState.value.countries["BRA"]!!.government.activePolicies.size)

        // Switching to a NEW country (FRA) MUST restart the entire game from zero
        engine.assumeGovernment("FRA")
        val resetState = engine.gameState.value
        assertNotEquals("New government must create a fresh matchId", braMatchId, resetState.matchId)
        assertEquals("FRA", resetState.playerCountryId)
        assertEquals(SimCalendarDate(2026, 1, 1), resetState.calendar)
        assertEquals(0L, resetState.tickCount)
        assertTrue("Fresh campaign starts paused", resetState.isPaused)
        assertEquals(SimSpeed.X1, resetState.speed)
        assertTrue("Previous player country policies must be cleared", resetState.countries["BRA"]!!.government.activePolicies.isEmpty())
        assertTrue("Previous player country reverts to simplified scenario", resetState.countries["BRA"]!!.government.isSimplifiedScenario)
        assertFalse("New player country is directly administered", resetState.countries["FRA"]!!.government.isSimplifiedScenario)
        assertTrue(resetState.countries["FRA"]!!.government.activePolicies.isEmpty())
    }

    @Test
    fun `save v3 round-trip, same-month reload without duplicate billing, v2-to-v3 migration, and invalid data sanitization`() = runBlocking {
        val repo = SaveGameRepository(context)
        val engine = SimulationEngine()
        engine.initializeNewMatch(doc)
        engine.assumeGovernment("BRA")
        engine.executePresidentialDecision(
            PresidentialDecisionRequest.SetMinistryPriority(MinistryId.EDUCATION.stableId, MinistryPriority.HIGH, "k_edu_high")
        )
        engine.executePresidentialDecision(
            PresidentialDecisionRequest.ActivatePolicy("policy_health_investment", "k_health_save")
        )
        engine.setPaused(false)
        engine.setSpeed(SimSpeed.X2)
        repeat(388) { engine.advanceByElapsedSeconds(0.2) } // Feb 1, 2026 (1 monthly charge applied)
        repeat(63) { engine.advanceByElapsedSeconds(0.2) }  // Feb 6, 2026

        val beforeSave = engine.gameState.value
        assertEquals(SimCalendarDate(2026, 2, 6), beforeSave.calendar)
        assertEquals(202602, beforeSave.lastProcessedYearMonth)
        assertEquals(202602, beforeSave.countries["BRA"]!!.government.lastGovernmentProcessedYearMonth)
        val historyLenBeforeSave = beforeSave.countries["BRA"]!!.economy.history.size
        val treasuryBeforeSave = beforeSave.countries["BRA"]!!.economy.treasury
        val remBeforeSave = beforeSave.countries["BRA"]!!.government.activePolicies.first().remainingMonths

        assertTrue(repo.saveAtomically(beforeSave).isSuccess)

        // 1) Reload in SAME month (Feb 6) and advance 5 more days inside Feb -> ZERO duplicate charges or duration decrements
        val loaded = repo.loadLatest(doc)
        assertTrue(loaded is SaveLoadResult.Loaded)
        val restoredState = (loaded as SaveLoadResult.Loaded).state
        assertNull("v3 save should not report migration", loaded.migratedFromVersion)

        val engine2 = SimulationEngine()
        engine2.restoreSavedMatch(restoredState, doc)
        engine2.setPaused(false)
        engine2.setSpeed(SimSpeed.X2)
        repeat(63) { engine2.advanceByElapsedSeconds(0.2) } // Feb 11, 2026 (same month)

        val braAfterReload = engine2.gameState.value.countries["BRA"]!!
        assertEquals(SimCalendarDate(2026, 2, 11), engine2.gameState.value.calendar)
        assertEquals("Same-month reload must NOT duplicate monthly economy record", historyLenBeforeSave, braAfterReload.economy.history.size)
        assertEquals("Same-month reload must NOT double-charge treasury", treasuryBeforeSave, braAfterReload.economy.treasury, 1e-6)
        assertEquals("Same-month reload must NOT double-decrement policy duration", remBeforeSave, braAfterReload.government.activePolicies.first().remainingMonths)
        assertEquals(MinistryPriority.HIGH, braAfterReload.government.ministryState(MinistryId.EDUCATION)!!.priority)

        // 2) Stage 2 (v2 without government block) -> Stage 3 (v3) migration preserves economy & match progress
        repo.backupFile.delete()
        val v2Countries = JSONArray().apply {
            for (c in doc.countries) {
                val econ = beforeSave.countries[c.id]!!.economy
                put(
                    JSONObject()
                        .put("id", c.id)
                        .put("name", c.name)
                        .put("is_player", c.id == "BRA")
                        .put(
                            "economy",
                            JSONObject()
                                .put("gdp", econ.gdp)
                                .put("real_gdp", econ.realGdp)
                                .put("treasury", 12345.0)
                                .put("tax_rate", 0.31)
                                .put("debt", econ.publicDebt)
                        )
                )
            }
        }
        val v2Payload = JSONObject()
            .put("match_id", "stage2-legacy-match")
            .put("player_country_id", "BRA")
            .put("year", 2026)
            .put("month", 5)
            .put("day", 12)
            .put("is_paused", true)
            .put("speed", "X2")
            .put("tick_count", 131)
            .put("last_processed_ym", 202605)
            .put("countries", v2Countries)
            .toString()
        val v2Crc = CRC32().apply { update(v2Payload.toByteArray(Charsets.UTF_8)) }.value
        val v2Envelope = JSONObject()
            .put("save_version", SimulationConfig.STAGE_2_SAVE_VERSION)
            .put("checksum_crc32", v2Crc)
            .put("payload_raw", v2Payload)
            .toString()
        repo.primaryFile.writeText(v2Envelope)

        val migrated = repo.loadLatest(doc)
        assertTrue("v2 save must migrate cleanly to v3", migrated is SaveLoadResult.Loaded)
        val mig = migrated as SaveLoadResult.Loaded
        assertEquals(2, mig.migratedFromVersion)
        assertEquals(SimulationConfig.CURRENT_SAVE_VERSION, mig.state.saveVersion)
        assertEquals(SimCalendarDate(2026, 5, 12), mig.state.calendar)
        assertEquals("BRA", mig.state.playerCountryId)
        assertEquals(12345.0, mig.state.countries["BRA"]!!.economy.treasury, 1e-6)
        assertEquals(0.31, mig.state.countries["BRA"]!!.economy.taxRate, 1e-6)
        assertEquals(9, mig.state.countries["BRA"]!!.government.ministries.size)
        assertFalse(mig.state.countries["BRA"]!!.government.isSimplifiedScenario)
        assertEquals(202605, mig.state.countries["BRA"]!!.government.lastGovernmentProcessedYearMonth)

        // 3) Invalid / corrupted government fields inside a v3 save are safely sanitized instead of crashing
        val dirtyGov = JSONObject()
            .put("type", "UNKNOWN_REGIME")
            .put("approval", 999.0)
            .put("stability", -50.0)
            .put(
                "ministries",
                JSONArray()
                    .put(JSONObject().put("id", "fake_ministry_id").put("prio", "ULTRA_HIGH"))
                    .put(JSONObject().put("id", MinistryId.HEALTH.stableId).put("prio", "HIGH"))
            )
            .put(
                "active_policies",
                JSONArray()
                    .put(JSONObject().put("id", "non_existent_policy").put("cost", -100.0))
                    .put(JSONObject().put("id", "policy_health_investment").put("rem", 999).put("cost", 5.0))
            )
        val dirtyBra = JSONObject()
            .put("id", "BRA")
            .put("name", "Brasil")
            .put("is_player", true)
            .put("government", dirtyGov)
        val dirtyPayload = JSONObject()
            .put("match_id", "dirty-v3")
            .put("player_country_id", "BRA")
            .put("year", 2026)
            .put("month", 3)
            .put("day", 1)
            .put("countries", JSONArray().put(dirtyBra))
            .toString()
        val dirtyCrc = CRC32().apply { update(dirtyPayload.toByteArray(Charsets.UTF_8)) }.value
        repo.primaryFile.writeText(
            JSONObject()
                .put("save_version", 3)
                .put("checksum_crc32", dirtyCrc)
                .put("payload_raw", dirtyPayload)
                .toString()
        )

        val sanitizedResult = repo.loadLatest(doc)
        assertTrue("Save with invalid ministry/policy IDs must recover safely", sanitizedResult is SaveLoadResult.Loaded)
        val cleanBra = (sanitizedResult as SaveLoadResult.Loaded).state.countries["BRA"]!!
        assertEquals(9, cleanBra.government.ministries.size)
        assertEquals(MinistryPriority.HIGH, cleanBra.government.ministryState(MinistryId.HEALTH)!!.priority)
        assertEquals(100.0, cleanBra.government.approvalRating, 1e-6)
        assertEquals(0.0, cleanBra.government.stability, 1e-6)
        assertEquals(1, cleanBra.government.activePolicies.size)
        assertEquals("policy_health_investment", cleanBra.government.activePolicies.first().policyId)
        assertEquals(12, cleanBra.government.activePolicies.first().remainingMonths)
    }
}
