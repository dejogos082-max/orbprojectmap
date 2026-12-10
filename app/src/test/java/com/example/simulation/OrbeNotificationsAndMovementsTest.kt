package com.example.simulation

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.example.geo.FallbackWorldData
import com.example.geo.GeoJsonParser
import com.example.geo.WorldMapDocument
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

/**
 * End-to-end verification for ORBE v1.16 unified ActionNotifications,
 * live inter-country movement / construction tracking, and save persistence.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class OrbeNotificationsAndMovementsTest {

    private lateinit var context: Context
    private lateinit var doc: WorldMapDocument

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        File(context.filesDir, "orbe_saves").deleteRecursively()
        doc = GeoJsonParser.parseNaturalEarthGeoJson(
            FallbackWorldData.buildGeoJsonString(),
            isFullDataset = false
        )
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
        assertEquals(startTick + days, engine.gameState.value.tickCount)
    }

    @Test
    fun collectActiveMovementsOrdersInterCountryTransitsFirstAndTracksRemainingDays() {
        val engine = SimulationEngine()
        engine.initializeNewMatch(doc)
        engine.assumeGovernment("BRA")

        val base = engine.gameState.value.copy(calendar = SimCalendarDate(2026, 1, 10))
        val mission = DiplomaticMissionRecord(
            missionId = "m_test_1",
            originId = "BRA",
            targetId = "USA",
            kind = DiplomaticMissionKind.TREATY_PROPOSAL,
            transportMode = DiplomaticTransportMode.AIRPLANE,
            phase = DiplomaticMissionPhase.OUTBOUND,
            departedDate = SimCalendarDate(2026, 1, 7),
            outboundArrivalDate = SimCalendarDate(2026, 1, 14),
            returnArrivalDate = SimCalendarDate(2026, 1, 21),
            startWorldX = 120f,
            startWorldY = 240f,
            endWorldX = 100f,
            endWorldY = 140f,
            arcHeightWorld = 32f
        )
        val embassyRel = BilateralRelation(
            countryA = "BRA",
            countryB = "USA",
            embassyEstablished = false,
            embassyUnderConstruction = true,
            embassyConstructionStartDate = SimCalendarDate(2026, 1, 1),
            embassyCompletionDate = SimCalendarDate(2026, 1, 31)
        )
        val factoryOrder = ConstructionOrder(
            orderId = "ord_steel_1",
            category = ConstructionCategory.FACTORY,
            targetStableId = FactoryType.STEEL.stableId,
            labelPt = "Siderúrgica de Aço",
            totalDays = 20,
            remainingDays = 8,
            startedDate = SimCalendarDate(2026, 1, 1)
        )

        val braWithBuild = base.countries.getValue("BRA").let { c ->
            c.copy(development = c.development.copy(activeConstructions = listOf(factoryOrder)))
        }
        val state = base.copy(
            countries = base.countries + ("BRA" to braWithBuild),
            diplomacy = base.diplomacy.copy(
                activeMissions = listOf(mission),
                relations = base.diplomacy.relations + (embassyRel.pairKey to embassyRel)
            )
        )

        val movements = ActionNotificationSystem.collectActiveMovements(state)
        assertEquals(3, movements.size)

        // Inter-country mission transit must always be prioritized first!
        val first = movements[0]
        assertEquals(ActiveOperationKind.MISSION_TRANSIT, first.kind)
        assertTrue(first.titlePt.contains("Brasil") && first.titlePt.contains("Estados Unidos"))
        assertEquals(4, first.remainingDays)
        assertEquals(DiplomaticTransportMode.AIRPLANE, first.transportMode)
        assertEquals(DiplomaticMissionPhase.OUTBOUND, first.missionPhase)

        // Factory build (8d) comes before embassy build (21d)
        assertEquals(ActiveOperationKind.FACTORY_BUILD, movements[1].kind)
        assertEquals(8, movements[1].remainingDays)
        assertEquals(ActiveOperationKind.EMBASSY_BUILD, movements[2].kind)
        assertEquals(21, movements[2].remainingDays)
    }

    @Test
    fun completedConstructionAndUnResolutionEmitUnreadNotificationsAndPersistInSaveSlot() = runBlocking {
        val repo = SaveGameRepository(context)
        val engine = SimulationEngine()
        engine.initializeNewMatch(doc)
        engine.assumeGovernment("BRA")

        // 1) Start a fast factory build (12 days for Fazendas) and advance to completion
        assertTrue(
            engine.executePresidentialDecision(
                PresidentialDecisionRequest.StartFactoryConstruction(FactoryType.FARMS.stableId, "notif_farms_1")
            ).success
        )
        val buildDays = engine.gameState.value.playerCountry!!
            .development.activeConstructions.first().remainingDays
        advanceDays(engine, buildDays + 1)

        val afterBuild = engine.gameState.value
        assertTrue(
            "Completed factory should emit a CONSTRUCAO notification",
            afterBuild.notifications.any {
                it.category == NotificationCategory.CONSTRUCAO &&
                    it.outcome == NotificationOutcome.CONCLUIDO &&
                    !it.isRead
            }
        )

        // 2) Propose a UN resolution (vetoed by USA) -> emits ONU notification
        assertTrue(
            engine.executePresidentialDecision(
                PresidentialDecisionRequest.ProposeUnResolution(
                    resolutionTypeId = UnResolutionType.UNSC_SANCTIONS.stableId,
                    targetCountryId = "USA",
                    decisionKey = "notif_un_veto"
                )
            ).success
        )
        val afterUn = engine.gameState.value
        assertTrue(
            "Vetoed UN resolution should emit an ONU RECUSADO notification",
            afterUn.notifications.any {
                it.category == NotificationCategory.ONU &&
                    it.outcome == NotificationOutcome.RECUSADO &&
                    !it.isRead
            }
        )

        val unreadBeforeSave = ActionNotificationSystem.unreadCount(afterUn)
        assertTrue(unreadBeforeSave >= 2)

        // 3) Persist to save slot and verify full round-trip
        assertTrue(repo.saveAtomically(afterUn).isSuccess)
        val loaded = repo.loadLatest(doc)
        assertTrue(loaded is SaveLoadResult.Loaded)
        val restored = (loaded as SaveLoadResult.Loaded).state
        assertEquals(afterUn.notifications, restored.notifications)
        assertEquals(unreadBeforeSave, ActionNotificationSystem.unreadCount(restored))

        // 4) Mark all read via engine clears unread counter
        engine.markAllNotificationsRead()
        assertEquals(0, ActionNotificationSystem.unreadCount(engine.gameState.value))
        assertTrue(engine.gameState.value.notifications.all { it.isRead })
    }
}
