package com.example

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.example.geo.FallbackWorldData
import com.example.geo.GeoJsonParser
import com.example.geo.WorldMapDocument
import com.example.simulation.SaveGameRepository
import com.example.simulation.SaveLoadResult
import com.example.simulation.SimCalendarDate
import com.example.simulation.SimSpeed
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

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class OrbeSimulationAndEconomyTest {

    private lateinit var context: Context
    private lateinit var doc: WorldMapDocument

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        File(context.filesDir, "orbe_saves").deleteRecursively()
        doc = GeoJsonParser.parseNaturalEarthGeoJson(FallbackWorldData.buildGeoJsonString(), isFullDataset = false)
    }

    @Test
    fun `neutral start initializes 01-01-2026 paused with 1-to-1 countries and Normal-2x speed options`() {
        val engine = SimulationEngine()
        engine.initializeNewMatch(doc)
        val state = engine.gameState.value

        assertEquals(SimCalendarDate(2026, 1, 1), state.calendar)
        assertTrue("Match must start paused", state.isPaused)
        assertEquals(SimSpeed.X1, state.speed)
        assertEquals(listOf(SimSpeed.X1, SimSpeed.X2), SimSpeed.entries)
        assertEquals(SimSpeed.X2, SimSpeed.fromNameOrDefault("X5"))
        assertEquals(SimSpeed.X2, SimSpeed.fromNameOrDefault("X10"))
        assertNull("Player country must start neutral (null)", state.playerCountryId)
        assertEquals(doc.countries.size, state.countries.size)
        for (c in doc.countries) {
            val sim = state.countries[c.id]
            assertNotNull("Country ${c.id} missing from GameState", sim)
            assertFalse(sim!!.isPlayerCountry)
            assertTrue("Initial GDP must be positive finite", sim.economy.gdp.isFinite() && sim.economy.gdp > 0.0)
            assertEquals("Initial 5 unified commodities populated", com.example.simulation.NationalResourceType.entries.size, sim.economy.resources.size)
        }
    }

    @Test
    fun `calendar handles month transitions and 2028 leap year accurately`() {
        assertEquals(SimCalendarDate(2026, 2, 1), SimCalendarDate(2026, 1, 31).nextDay())
        assertEquals(SimCalendarDate(2026, 3, 1), SimCalendarDate(2026, 2, 28).nextDay())
        assertEquals(SimCalendarDate(2028, 2, 29), SimCalendarDate(2028, 2, 28).nextDay())
        assertEquals(SimCalendarDate(2028, 3, 1), SimCalendarDate(2028, 2, 29).nextDay())
        assertEquals(SimCalendarDate(2027, 1, 1), SimCalendarDate(2026, 12, 31).nextDay())
    }

    @Test
    fun `time advancement is strictly FPS-independent across 120 FPS and 15 FPS and respects Normal and 2x speeds`() {
        val engine120 = SimulationEngine()
        val engine15 = SimulationEngine()
        engine120.initializeNewMatch(doc)
        engine15.initializeNewMatch(doc)
        engine120.setPaused(false)
        engine15.setPaused(false)

        // Simulate 50.0 real seconds at Normal (1x = 5.0s/day -> 10 simulated days)
        repeat(6000) { engine120.advanceByElapsedSeconds(1.0 / 120.0) }
        repeat(750) { engine15.advanceByElapsedSeconds(1.0 / 15.0) }

        assertEquals(10L, engine120.gameState.value.tickCount)
        assertEquals(engine120.gameState.value.tickCount, engine15.gameState.value.tickCount)
        assertEquals(SimCalendarDate(2026, 1, 11), engine120.gameState.value.calendar)
        assertEquals(engine120.gameState.value.calendar, engine15.gameState.value.calendar)

        // Verify 2x speed advances 10 days in 25.0 real seconds (125 steps of 0.2s)
        engine120.setSpeed(SimSpeed.X2)
        repeat(125) { engine120.advanceByElapsedSeconds(0.2) }
        assertEquals(20L, engine120.gameState.value.tickCount)
        assertEquals(SimCalendarDate(2026, 1, 21), engine120.gameState.value.calendar)

        // Verify pausing freezes ticks completely
        engine120.setPaused(true)
        repeat(50) { engine120.advanceByElapsedSeconds(0.2) }
        assertEquals(20L, engine120.gameState.value.tickCount)
    }

    @Test
    fun `monthly economy executes strictly once per month with auditable balance, tax impact, debt, and inflation`() {
        val engine = SimulationEngine()
        engine.initializeNewMatch(doc)
        engine.assumeGovernment("BRA")
        engine.setPaused(false)
        engine.setSpeed(SimSpeed.X2)

        val initialBra = engine.gameState.value.countries["BRA"]!!
        assertTrue(initialBra.isPlayerCountry)
        val initialHistoryCount = initialBra.economy.history.size

        // Advance 31 days (Jan 1 -> Feb 1): at 2x, 2.5s/day -> 77.5s = 388 steps of 0.2s
        repeat(388) { engine.advanceByElapsedSeconds(0.2) }
        val afterOneMonth = engine.gameState.value
        assertEquals(SimCalendarDate(2026, 2, 1), afterOneMonth.calendar)
        assertEquals(202602, afterOneMonth.lastProcessedYearMonth)

        val braFeb = afterOneMonth.countries["BRA"]!!
        assertEquals(initialHistoryCount + 1, braFeb.economy.history.size)
        assertEquals(
            "Budget balance must exactly equal total revenue minus total expenses",
            braFeb.economy.revenue.total - braFeb.economy.expenses.total,
            braFeb.economy.budgetBalance,
            1e-6
        )
        assertTrue(
            "Nominal GDP, real GDP, debt, inflation must stay finite",
            braFeb.economy.gdp.isFinite() &&
                braFeb.economy.realGdp.isFinite() &&
                braFeb.economy.publicDebt.isFinite() &&
                braFeb.economy.inflationRate.isFinite()
        )

        // Advance 10 more days inside February (25s = 125 steps of 0.2s): MUST NOT duplicate monthly cycle
        repeat(125) { engine.advanceByElapsedSeconds(0.2) }
        assertEquals(SimCalendarDate(2026, 2, 11), engine.gameState.value.calendar)
        assertEquals(
            "No duplicate monthly cycle inside same month",
            initialHistoryCount + 1,
            engine.gameState.value.countries["BRA"]!!.economy.history.size
        )

        // Tax rate sensitivity over 12 months (~365 days = 4563 steps of 0.2s at 2x)
        val lowTaxEngine = SimulationEngine().apply {
            initializeNewMatch(doc)
            assumeGovernment("BRA")
            setPlayerTaxRate(0.15)
            setPaused(false)
            setSpeed(SimSpeed.X2)
        }
        val highTaxEngine = SimulationEngine().apply {
            initializeNewMatch(doc)
            assumeGovernment("BRA")
            setPlayerTaxRate(0.50)
            setPaused(false)
            setSpeed(SimSpeed.X2)
        }

        repeat(4563) {
            lowTaxEngine.advanceByElapsedSeconds(0.2)
            highTaxEngine.advanceByElapsedSeconds(0.2)
        }

        val lowBra = lowTaxEngine.gameState.value.countries["BRA"]!!.economy
        val highBra = highTaxEngine.gameState.value.countries["BRA"]!!.economy
        assertTrue("High taxes should yield higher monthly revenue than very low taxes", highBra.revenue.total > lowBra.revenue.total)
        assertTrue("Very high taxes should slow real GDP growth compared to low taxes", lowBra.realGdp > highBra.realGdp)
        assertTrue("Persistent deficits under 15% tax should raise public debt compared to 50% tax", lowBra.publicDebt > highBra.publicDebt)
    }

    @Test
    fun `atomic save, restart reload, backup corruption recovery, future version guard, and v1-to-v2 migration all succeed`() = runBlocking {
        val repo = SaveGameRepository(context)
        val engine = SimulationEngine()
        engine.initializeNewMatch(doc)
        engine.assumeGovernment("BRA")
        engine.setPlayerTaxRate(0.32)
        engine.setPaused(false)
        engine.setSpeed(SimSpeed.X2)
        repeat(388) { engine.advanceByElapsedSeconds(0.2) } // 31 days -> Feb 1, 2026

        val savedState = engine.gameState.value
        val firstSave = repo.saveAtomically(savedState)
        assertTrue("First atomic save must succeed", firstSave.isSuccess)
        assertTrue(repo.primaryFile.exists())

        // Second save creates .bak backup of the previous valid save
        repeat(63) { engine.advanceByElapsedSeconds(0.2) } // +5 days -> Feb 6
        val secondState = engine.gameState.value
        assertTrue(repo.saveAtomically(secondState).isSuccess)
        assertTrue("Second save must populate backup .bak file", repo.backupFile.exists())

        // 1) Simulate app restart reload
        val loaded = repo.loadLatest(doc)
        assertTrue("Reload after restart must return Loaded", loaded is SaveLoadResult.Loaded)
        val restored = (loaded as SaveLoadResult.Loaded).state
        assertEquals(secondState.calendar, restored.calendar)
        assertEquals("BRA", restored.playerCountryId)
        assertEquals(0.32, restored.countries["BRA"]!!.economy.taxRate, 1e-6)
        assertEquals(secondState.lastProcessedYearMonth, restored.lastProcessedYearMonth)

        // 2) Corrupt primary save -> must automatically recover from .bak without crash
        repo.primaryFile.writeText("{corrupted_json_bytes!!!")
        val recovered = repo.loadLatest(doc)
        assertTrue("Corrupt primary must recover from valid .bak", recovered is SaveLoadResult.RecoveredFromBackup)
        val recState = (recovered as SaveLoadResult.RecoveredFromBackup).state
        assertEquals(savedState.calendar, recState.calendar)

        // 3) Future incompatible save_version -> must reject cleanly without erasing primary file
        val futurePayload = JSONObject().put("year", 2026).put("month", 1).put("day", 1).toString()
        val futureCrc = CRC32().apply { update(futurePayload.toByteArray(Charsets.UTF_8)) }.value
        val futureEnvelope = JSONObject()
            .put("save_version", SimulationConfig.CURRENT_SAVE_VERSION + 5)
            .put("checksum_crc32", futureCrc)
            .put("payload_raw", futurePayload)
            .toString()
        repo.primaryFile.writeText(futureEnvelope)
        val futureResult = repo.loadLatest(doc)
        assertTrue(futureResult is SaveLoadResult.CorruptedOrIncompatible)
        assertTrue((futureResult as SaveLoadResult.CorruptedOrIncompatible).isVersionTooNew)
        assertTrue("Future save file must NOT be deleted automatically", repo.primaryFile.exists())

        // 4) Stage 1 (v1 without economy block, legacy X10 speed) -> Stage 2 (v2, safe X2 fallback) migration
        repo.backupFile.delete()
        val v1Countries = JSONArray().apply {
            for (c in doc.countries) {
                put(JSONObject().put("id", c.id).put("name", c.name).put("is_player", c.id == "BRA"))
            }
        }
        val v1Payload = JSONObject()
            .put("match_id", "legacy-match-01")
            .put("player_country_id", "BRA")
            .put("year", 2026)
            .put("month", 4)
            .put("day", 15)
            .put("is_paused", true)
            .put("speed", "X10")
            .put("tick_count", 104)
            .put("countries", v1Countries)
            .toString()
        val v1Crc = CRC32().apply { update(v1Payload.toByteArray(Charsets.UTF_8)) }.value
        val v1Envelope = JSONObject()
            .put("save_version", 1)
            .put("checksum_crc32", v1Crc)
            .put("payload_raw", v1Payload)
            .toString()
        repo.primaryFile.writeText(v1Envelope)

        val migrated = repo.loadLatest(doc)
        assertTrue("v1 save must migrate cleanly to v2", migrated is SaveLoadResult.Loaded)
        val migLoaded = migrated as SaveLoadResult.Loaded
        assertEquals(1, migLoaded.migratedFromVersion)
        assertEquals(SimCalendarDate(2026, 4, 15), migLoaded.state.calendar)
        assertEquals(SimSpeed.X2, migLoaded.state.speed)
        assertEquals("BRA", migLoaded.state.playerCountryId)
        assertTrue("Hydrated v2 economy must have valid positive GDP", migLoaded.state.countries["BRA"]!!.economy.gdp > 0.0)
    }
}
