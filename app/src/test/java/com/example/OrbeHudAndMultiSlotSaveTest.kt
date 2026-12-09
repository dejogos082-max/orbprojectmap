package com.example

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.example.geo.FallbackWorldData
import com.example.geo.GeoJsonParser
import com.example.geo.WorldMapDocument
import com.example.simulation.GovernmentCatalog
import com.example.simulation.MinistryId
import com.example.simulation.MinistryPriority
import com.example.simulation.PresidentialDecisionRequest
import com.example.simulation.SaveGameRepository
import com.example.simulation.SaveLoadResult
import com.example.simulation.SimulationEngine
import kotlinx.coroutines.runBlocking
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

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class OrbeHudAndMultiSlotSaveTest {

    private lateinit var context: Context
    private lateinit var doc: WorldMapDocument
    private lateinit var repo: SaveGameRepository

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        File(context.filesDir, "orbe_saves").deleteRecursively()
        doc = GeoJsonParser.parseNaturalEarthGeoJson(FallbackWorldData.buildGeoJsonString(), isFullDataset = false)
        repo = SaveGameRepository(context)
    }

    @Test
    fun `five save slots persist independently, preserve legacy slot 1 mapping, and support delete cleanly`() = runBlocking {
        // Initially all 5 slots are empty
        val initialSummaries = repo.listSlotSummaries(doc)
        assertEquals(SaveGameRepository.SAVE_SLOT_COUNT, initialSummaries.size)
        assertTrue(initialSummaries.all { !it.isOccupied && !it.isCorrupted })

        // Campaign A in Slot 1 (Brazil)
        val engineA = SimulationEngine()
        engineA.initializeNewMatch(doc)
        assertNull("Fresh match must require mandatory nation selection (playerCountryId == null)", engineA.gameState.value.playerCountryId)
        engineA.assumeGovernment("BRA")
        val save1 = repo.saveToSlot(1, engineA.gameState.value)
        assertTrue(save1.isSuccess)
        assertTrue("Slot 1 must remain mapped to legacy autosave.json primaryFile", repo.primaryFile.exists())

        // Campaign B in Slot 3 (United States)
        val engineB = SimulationEngine()
        engineB.initializeNewMatch(doc)
        engineB.assumeGovernment("USA")
        val save3 = repo.saveToSlot(3, engineB.gameState.value)
        assertTrue(save3.isSuccess)
        assertTrue(repo.slotPrimaryFile(3).exists())

        // Inspect 5 slot summaries
        val summaries = repo.listSlotSummaries(doc)
        assertTrue(summaries[0].isOccupied)
        assertEquals("BRA", summaries[0].countryId)
        assertFalse(summaries[1].isOccupied)
        assertTrue(summaries[2].isOccupied)
        assertEquals("USA", summaries[2].countryId)
        assertFalse(summaries[3].isOccupied)
        assertFalse(summaries[4].isOccupied)

        // Load Slot 3 and verify exact nation restoration
        val loaded3 = repo.loadFromSlot(3, doc)
        assertTrue(loaded3 is SaveLoadResult.Loaded)
        assertEquals("USA", (loaded3 as SaveLoadResult.Loaded).state.playerCountryId)

        // Delete Slot 3 without touching Slot 1
        assertTrue(repo.deleteSlot(3))
        val afterDelete = repo.listSlotSummaries(doc)
        assertTrue("Deleting Slot 3 must preserve Slot 1", afterDelete[0].isOccupied)
        assertFalse("Slot 3 must be empty after deletion", afterDelete[2].isOccupied)
        assertEquals(SaveLoadResult.NotFound, repo.loadFromSlot(3, doc))

        val loaded1 = repo.loadFromSlot(1, doc)
        assertTrue(loaded1 is SaveLoadResult.Loaded)
        assertEquals("BRA", (loaded1 as SaveLoadResult.Loaded).state.playerCountryId)
    }

    @Test
    fun `internal security and national defense policies activate, deduct treasury, and change ministry budgets`() {
        val engine = SimulationEngine()
        engine.initializeNewMatch(doc)
        engine.assumeGovernment("BRA")

        val secPolicies = GovernmentCatalog.policiesForMinistry(MinistryId.INTERNAL_SECURITY)
        val defPolicies = GovernmentCatalog.policiesForMinistry(MinistryId.DEFENSE)
        assertEquals(2, secPolicies.size)
        assertEquals(2, defPolicies.size)

        val beforeTreasury = engine.gameState.value.playerCountry!!.economy.treasury
        val beforeDefenseBudget = engine.gameState.value.playerCountry!!.government
            .ministryState(MinistryId.DEFENSE)!!.allocatedBudgetMonthly

        // Raise Defense Ministry priority to HIGH
        val prioFeedback = engine.executePresidentialDecision(
            PresidentialDecisionRequest.SetMinistryPriority(
                ministryId = MinistryId.DEFENSE.stableId,
                priority = MinistryPriority.HIGH,
                decisionKey = "test_def_high_1"
            )
        )
        assertTrue(prioFeedback.success)

        // Enact Internal Security policy
        val secPolicyId = "policy_public_order_modernization"
        val secFeedback = engine.executePresidentialDecision(
            PresidentialDecisionRequest.ActivatePolicy(
                policyId = secPolicyId,
                decisionKey = "test_sec_pol_1"
            )
        )
        assertTrue(secFeedback.success)

        // Enact Defense Modernization policy
        val defPolicyId = "policy_defense_modernization"
        val defFeedback = engine.executePresidentialDecision(
            PresidentialDecisionRequest.ActivatePolicy(
                policyId = defPolicyId,
                decisionKey = "test_def_pol_1"
            )
        )
        assertTrue(defFeedback.success)

        val playerAfter = engine.gameState.value.playerCountry!!
        assertTrue(playerAfter.government.activePolicyIds.contains(secPolicyId))
        assertTrue(playerAfter.government.activePolicyIds.contains(defPolicyId))
        assertTrue("Enacting upfront policies must reduce treasury", playerAfter.economy.treasury < beforeTreasury)

        val afterDefenseBudget = playerAfter.government.ministryState(MinistryId.DEFENSE)!!.allocatedBudgetMonthly
        assertTrue(
            "Defense budget must increase after HIGH priority + modernization policy",
            afterDefenseBudget > beforeDefenseBudget
        )

        // Deactivate policy cleanly and verify cooldown
        val deactFeedback = engine.executePresidentialDecision(
            PresidentialDecisionRequest.DeactivatePolicy(
                policyId = secPolicyId,
                decisionKey = "test_sec_deact_1"
            )
        )
        assertTrue(deactFeedback.success)
        val afterDeact = engine.gameState.value.playerCountry!!
        assertFalse(afterDeact.government.activePolicyIds.contains(secPolicyId))
        assertNotNull(afterDeact.government.policyCooldowns[secPolicyId])
        assertTrue(afterDeact.government.policyCooldowns[secPolicyId]!! > 0)
    }

    @Test
    fun `presidential profile and unified header play mode persist cleanly across save slots`() = runBlocking {
        val engine = SimulationEngine()
        engine.initializeNewMatch(doc)
        engine.assumeGovernment(
            countryId = "BRA",
            presidentName = "Helena Vasconcelos",
            presidentAvatarId = 2
        )

        val initialState = engine.gameState.value
        assertEquals("Helena Vasconcelos", initialState.presidentName)
        assertEquals(2, initialState.presidentAvatarId)
        assertEquals("Helena Vasconcelos", initialState.playerCountry?.government?.leaderName)

        // Switch play modes cleanly via unified header API: Play 1x -> Fast 2x -> Pause
        engine.setPlayMode(paused = false, speed = com.example.simulation.SimSpeed.X1)
        assertFalse(engine.gameState.value.isPaused)
        assertEquals(com.example.simulation.SimSpeed.X1, engine.gameState.value.speed)

        engine.setPlayMode(paused = false, speed = com.example.simulation.SimSpeed.X2)
        assertFalse(engine.gameState.value.isPaused)
        assertEquals(com.example.simulation.SimSpeed.X2, engine.gameState.value.speed)

        engine.setPlayMode(paused = true, speed = null)
        assertTrue(engine.gameState.value.isPaused)

        // Update presidential profile mid-campaign
        engine.updatePresidentProfile(presidentName = "Carlos Alencar", presidentAvatarId = 4)
        assertEquals("Carlos Alencar", engine.gameState.value.presidentName)
        assertEquals(4, engine.gameState.value.presidentAvatarId)
        assertEquals("Carlos Alencar", engine.gameState.value.playerCountry?.government?.leaderName)

        // Save to Slot 4 and confirm summary & full reload preserve portrait & name
        val saveResult = repo.saveToSlot(4, engine.gameState.value)
        assertTrue(saveResult.isSuccess)

        val summaries = repo.listSlotSummaries(doc)
        val slot4 = summaries[3]
        assertTrue(slot4.isOccupied)
        assertEquals("BRA", slot4.countryId)
        assertEquals("Carlos Alencar", slot4.presidentName)
        assertEquals(4, slot4.presidentAvatarId)

        val loaded4 = repo.loadFromSlot(4, doc)
        assertTrue(loaded4 is SaveLoadResult.Loaded)
        val restored = (loaded4 as SaveLoadResult.Loaded).state
        assertEquals("Carlos Alencar", restored.presidentName)
        assertEquals(4, restored.presidentAvatarId)
    }
}
