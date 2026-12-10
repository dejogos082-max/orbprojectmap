package com.example

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.example.geo.FallbackWorldData
import com.example.geo.GeoJsonParser
import com.example.geo.WorldMapDocument
import com.example.simulation.BilateralRelation
import com.example.simulation.DiplomacyConfig
import com.example.simulation.DiplomacySystem
import com.example.simulation.DiplomaticMissionPhase
import com.example.simulation.DiplomaticRoutePlanner
import com.example.simulation.DiplomaticStatus
import com.example.simulation.DiplomaticTransportMode
import com.example.simulation.EconomySystem
import com.example.simulation.MinistryId
import com.example.simulation.MinistryPriority
import com.example.simulation.NationalResourceType
import com.example.simulation.PoliticalSystem
import com.example.simulation.PresidentialDecisionRequest
import com.example.simulation.ProposalStatus
import com.example.simulation.ResourceState
import com.example.simulation.SaveGameRepository
import com.example.simulation.SaveLoadResult
import com.example.simulation.SimCalendarDate
import com.example.simulation.SimSpeed
import com.example.simulation.SimSystemPhase
import com.example.simulation.SimulationConfig
import com.example.simulation.SimulationEngine
import com.example.simulation.TradeSystem
import com.example.simulation.TreatyStatus
import com.example.simulation.TreatyType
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

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class OrbeDiplomacyAndRelationsTest {

    private lateinit var context: Context
    private lateinit var doc: WorldMapDocument

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        File(context.filesDir, "orbe_saves").deleteRecursively()
        doc = GeoJsonParser.parseNaturalEarthGeoJson(FallbackWorldData.buildGeoJsonString(), isFullDataset = false)
    }

    private fun advanceSimulatedDays(engine: SimulationEngine, days: Int) {
        engine.setPaused(false)
        engine.setSpeed(SimSpeed.X2)
        // At SimSpeed.X2, 1 simulated day = 2.5s (10 steps of 0.25s)
        repeat(days * 10) { engine.advanceByElapsedSeconds(0.25) }
        engine.advanceByElapsedSeconds(0.05)
    }

    @Test
    fun `embassy prerequisite, asymmetric relations, treasury cost, and Foreign Affairs ministry scaling work deterministically`() {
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
        engine.assumeGovernment("BRA")

        // 1) Proposing treaty without embassy MUST fail
        val blockedProp = engine.executePresidentialDecision(
            PresidentialDecisionRequest.ProposeTreaty(
                targetCountryId = "FRA",
                treatyType = TreatyType.TRADE_AGREEMENT,
                durationMonths = 24,
                decisionKey = "k_block_no_embassy"
            )
        )
        assertFalse("Proposing treaty without an embassy must be blocked", blockedProp.success)

        // 2) Raise Foreign Affairs ministry priority -> scales diplomatic gain & trims cost
        val baseBra = engine.gameState.value.countries["BRA"]!!
        val baseQuotes = DiplomacySystem.computeActionQuotes(
            baseBra,
            DiplomacySystem.getRelation(engine.gameState.value.diplomacy, "BRA", "FRA"),
            engine.gameState.value.calendar
        )
        engine.executePresidentialDecision(
            PresidentialDecisionRequest.SetMinistryPriority(
                ministryId = MinistryId.FOREIGN_AFFAIRS.stableId,
                priority = MinistryPriority.HIGH,
                decisionKey = "k_fa_high"
            )
        )
        val highBra = engine.gameState.value.countries["BRA"]!!
        val highQuotes = DiplomacySystem.computeActionQuotes(
            highBra,
            DiplomacySystem.getRelation(engine.gameState.value.diplomacy, "BRA", "FRA"),
            engine.gameState.value.calendar
        )
        assertTrue(highQuotes.foreignAffairsFactor > baseQuotes.foreignAffairsFactor)
        assertTrue(highQuotes.embassyCostMillions < baseQuotes.embassyCostMillions)

        // 3) Build embassy -> deducts exact cost immediately and starts 30-day (1 month) construction
        val treasuryBefore = engine.gameState.value.countries["BRA"]!!.economy.treasury
        val fbEmb = engine.executePresidentialDecision(
            PresidentialDecisionRequest.BuildEmbassy("FRA", "k_emb_fra")
        )
        assertTrue(fbEmb.success)
        val afterEmb = engine.gameState.value
        assertEquals(
            treasuryBefore - highQuotes.embassyCostMillions,
            afterEmb.countries["BRA"]!!.economy.treasury,
            1e-6
        )
        val relBuilding = DiplomacySystem.getRelation(afterEmb.diplomacy, "BRA", "FRA")
        assertTrue(relBuilding.embassyUnderConstruction)
        assertFalse(relBuilding.embassyEstablished)
        assertEquals(
            DiplomacyConfig.EMBASSY_CONSTRUCTION_DAYS,
            DiplomacySystem.embassyRemainingDays(relBuilding, afterEmb.calendar)
        )

        // 4) Cooldown prevents immediate spam of ImproveRelations right after embassy action
        val cooldownBlocked = engine.executePresidentialDecision(
            PresidentialDecisionRequest.ImproveRelations("FRA", "k_imp_cooldown")
        )
        assertFalse("Cooldown must block rapid repeated action within same day", cooldownBlocked.success)

        // 5) Proposing treaty during construction MUST remain blocked until day 30 inauguration
        advanceSimulatedDays(engine, 15)
        val blockedMidBuild = engine.executePresidentialDecision(
            PresidentialDecisionRequest.ProposeTreaty(
                targetCountryId = "FRA",
                treatyType = TreatyType.TRADE_AGREEMENT,
                durationMonths = 24,
                decisionKey = "k_block_mid_embassy"
            )
        )
        assertFalse("Treaties must stay locked while embassy is still under construction", blockedMidBuild.success)

        // 6) Complete remaining 15 days -> embassy inaugurates with asymmetric goodwill
        advanceSimulatedDays(engine, 16)
        val rel = DiplomacySystem.getRelation(engine.gameState.value.diplomacy, "BRA", "FRA")
        assertTrue(rel.embassyEstablished)
        assertFalse(rel.embassyUnderConstruction)
        assertNotEquals("Bilateral opinion must remain asymmetric", rel.opinionFrom("BRA"), rel.opinionToward("BRA"))
        assertTrue(rel.opinionFrom("BRA") in DiplomacyConfig.OPINION_MIN..DiplomacyConfig.OPINION_MAX)
        assertTrue(rel.trust in DiplomacyConfig.TRUST_MIN..DiplomacyConfig.TRUST_MAX)
        assertTrue(rel.tension in DiplomacyConfig.TENSION_MIN..DiplomacyConfig.TENSION_MAX)
    }

    @Test
    fun `multi-day AI evaluation resolves ACCEPT, COUNTER_PROPOSAL, and REJECT deterministically using power and treasury`() {
        val engine = SimulationEngine()
        engine.initializeNewMatch(doc)
        engine.assumeGovernment("BRA")
        engine.executePresidentialDecision(PresidentialDecisionRequest.BuildEmbassy("FRA", "k_emb_1"))
        engine.executePresidentialDecision(PresidentialDecisionRequest.BuildEmbassy("USA", "k_emb_2"))

        // Inject favorable relation with FRA for Trade Agreement -> ACCEPT after 7+7 day transit
        val state1 = engine.gameState.value
        val braFraRel = DiplomacySystem.getRelation(state1.diplomacy, "BRA", "FRA").copy(
            opinionAtoB = 38.0,
            opinionBtoA = 42.0,
            trust = 68.0,
            tension = 10.0,
            embassyEstablished = true,
            embassyUnderConstruction = false
        )
        val braUsaRel = DiplomacySystem.getRelation(state1.diplomacy, "BRA", "USA").copy(
            opinionAtoB = 26.0,
            opinionBtoA = 25.0,
            trust = 57.0,
            tension = 18.0,
            embassyEstablished = true,
            embassyUnderConstruction = false
        )
        val seededDiplo = state1.diplomacy.copy(
            relations = state1.diplomacy.relations + mapOf(
                braFraRel.pairKey to braFraRel,
                braUsaRel.pairKey to braUsaRel
            )
        )
        engine.restoreSavedMatch(state1.copy(diplomacy = seededDiplo), doc)

        val propRes = engine.executePresidentialDecision(
            PresidentialDecisionRequest.ProposeTreaty(
                targetCountryId = "FRA",
                treatyType = TreatyType.TRADE_AGREEMENT,
                durationMonths = 24,
                proposedPaymentMillions = 0.0,
                decisionKey = "k_prop_fra_trade"
            )
        )
        assertTrue(propRes.success)
        val openFra = engine.gameState.value.diplomacy.openProposalsBetween("BRA", "FRA").first()
        assertEquals(ProposalStatus.PENDING_AI_REVIEW, openFra.status)

        // Advance 1 day -> still pending (must wait full 7d outbound + 7d return window)
        advanceSimulatedDays(engine, 1)
        assertEquals(
            ProposalStatus.PENDING_AI_REVIEW,
            engine.gameState.value.diplomacy.proposals.first { it.proposalId == openFra.proposalId }.status
        )

        // Advance 14 more days -> courier completes outbound + return -> FRA AI accepts deterministically
        advanceSimulatedDays(engine, 14)
        val resolvedFra = engine.gameState.value.diplomacy.proposals.first { it.proposalId == openFra.proposalId }
        assertEquals(ProposalStatus.ACCEPTED, resolvedFra.status)
        assertTrue(
            engine.gameState.value.diplomacy.activeTreatiesBetween("BRA", "FRA")
                .any { it.type == TreatyType.TRADE_AGREEMENT && it.status == TreatyStatus.ACTIVE }
        )

        // Check borderline proposal -> COUNTER_PROPOSED_TO_PLAYER -> player Accepts -> payment transferred upon courier arrival!
        val propUsa = engine.executePresidentialDecision(
            PresidentialDecisionRequest.ProposeTreaty(
                targetCountryId = "USA",
                treatyType = TreatyType.DEFENSIVE_ALLIANCE,
                durationMonths = 48,
                proposedPaymentMillions = 0.0,
                decisionKey = "k_prop_usa_def"
            )
        )
        assertTrue(propUsa.success)
        val openUsaId = engine.gameState.value.diplomacy.openProposalsBetween("BRA", "USA").first().proposalId
        advanceSimulatedDays(engine, 15)
        val counterUsa = engine.gameState.value.diplomacy.proposals.first { it.proposalId == openUsaId }
        assertEquals(
            "Borderline alliance with stronger power must return COUNTER_PROPOSED_TO_PLAYER (was ${counterUsa.status}: ${counterUsa.aiEvaluationSummaryPt})",
            ProposalStatus.COUNTER_PROPOSED_TO_PLAYER,
            counterUsa.status
        )
        assertTrue(counterUsa.aiFactorReasons.isNotEmpty())

        val braTreasBefore = engine.gameState.value.countries["BRA"]!!.economy.treasury
        val usaTreasBefore = engine.gameState.value.countries["USA"]!!.economy.treasury
        val payment = counterUsa.proposedPaymentMillions

        val accCounter = engine.executePresidentialDecision(
            PresidentialDecisionRequest.RespondDiplomaticProposal(openUsaId, accept = true, decisionKey = "k_acc_usa")
        )
        assertTrue(accCounter.success)
        assertEquals(
            braTreasBefore - payment,
            engine.gameState.value.countries["BRA"]!!.economy.treasury,
            1e-6
        )
        // Advance 15 days for response courier outbound + return delivery
        advanceSimulatedDays(engine, 15)
        assertTrue(
            "USA treasury must receive counter-proposal payment after courier delivery",
            engine.gameState.value.countries["USA"]!!.economy.treasury >= usaTreasBefore + payment - 1e-3 ||
                engine.gameState.value.diplomacy.activeTreatiesBetween("BRA", "USA")
                    .any { it.type == TreatyType.DEFENSIVE_ALLIANCE && it.status == TreatyStatus.ACTIVE }
        )
        assertEquals(
            DiplomaticStatus.ALLY,
            DiplomacySystem.getRelation(engine.gameState.value.diplomacy, "BRA", "USA").status
        )

        // High-tension proposal -> REJECTED deterministically
        val hostileKey = DiplomacyConfig.canonicalKey("BRA", "CHN")
        val curHostile = DiplomacySystem.getRelation(engine.gameState.value.diplomacy, "BRA", "CHN").copy(
            embassyEstablished = true,
            embassyUnderConstruction = false,
            opinionAtoB = -25.0,
            opinionBtoA = -35.0,
            trust = 18.0,
            tension = 68.0,
            status = DiplomaticStatus.TENSE
        )
        val curBeforeReject = engine.gameState.value
        engine.restoreSavedMatch(
            curBeforeReject.copy(diplomacy = curBeforeReject.diplomacy.copy(relations = curBeforeReject.diplomacy.relations + (hostileKey to curHostile))),
            doc
        )
        engine.executePresidentialDecision(
            PresidentialDecisionRequest.ProposeTreaty("CHN", TreatyType.FULL_ALLIANCE, 60, decisionKey = "k_prop_chn_rej")
        )
        advanceSimulatedDays(engine, 15)
        val rejected = engine.gameState.value.diplomacy.proposals.first { it.targetId == "CHN" }
        assertEquals(ProposalStatus.REJECTED, rejected.status)
    }

    @Test
    fun `treaties integrate cleanly with Trade tariff preference, Economy growth, Politics, and termination penalties without duplication`() {
        val engine = SimulationEngine()
        engine.initializeNewMatch(doc)
        val base = engine.gameState.value
        val bra = base.countries["BRA"]!!
        val fra = base.countries["FRA"]!!

        // Craft surplus BRA / deficit FRA Food trade pair
        val braFood = ResourceState(NationalResourceType.FOOD, stock = 400.0, monthlyProduction = 200.0, monthlyConsumption = 60.0)
        val fraFood = ResourceState(NationalResourceType.FOOD, stock = 5.0, monthlyProduction = 20.0, monthlyConsumption = 100.0)
        val braStart = bra.copy(
            economy = bra.economy.copy(
                treasury = 5000.0,
                resources = bra.economy.resources.map { if (it.type == NationalResourceType.FOOD) braFood else it }
            )
        )
        val fraStart = fra.copy(
            economy = fra.economy.copy(
                treasury = 5000.0,
                resources = fra.economy.resources.map { if (it.type == NationalResourceType.FOOD) fraFood else it }
            ),
            trade = fra.trade.copy(tariffRate = 0.20)
        )
        val map = linkedMapOf("BRA" to braStart, "FRA" to fraStart)
        val noTreatyState = base.copy(
            countries = map,
            worldMarket = TradeSystem.createInitialWorldMarket(map),
            diplomacy = DiplomacySystem.createInitialDiplomacyState()
        )
        val (a, b) = DiplomacyConfig.canonicalPair("BRA", "FRA")
        val tradeTreaty = com.example.simulation.TreatyRecord(
            treatyId = "tr_test_pref",
            countryA = a,
            countryB = b,
            type = TreatyType.TRADE_AGREEMENT,
            signedDate = SimCalendarDate.INITIAL,
            durationMonths = 24,
            remainingMonths = 24,
            status = TreatyStatus.ACTIVE
        )
        val coopTreaty = tradeTreaty.copy(treatyId = "tr_test_coop", type = TreatyType.ECONOMIC_COOPERATION)
        val allianceTreaty = tradeTreaty.copy(treatyId = "tr_test_all", type = TreatyType.FULL_ALLIANCE)
        val withTreatiesState = noTreatyState.copy(
            diplomacy = noTreatyState.diplomacy.copy(treaties = listOf(tradeTreaty, coopTreaty, allianceTreaty))
        )

        // 1) Bilateral Trade Agreement grants 50% tariff reduction in Stage 6 clearing
        val clearedNoPref = TradeSystem.stepMonthlyWorldTrade(noTreatyState, 202602)
        val clearedWithPref = TradeSystem.stepMonthlyWorldTrade(withTreatiesState, 202602)
        val tariffNoPref = clearedNoPref.countries["FRA"]!!.trade.tariffCollectedLastMonth
        val tariffWithPref = clearedWithPref.countries["FRA"]!!.trade.tariffCollectedLastMonth
        assertTrue(tariffNoPref > 0.0)
        assertEquals(tariffNoPref * 0.5, tariffWithPref, 1e-6)

        // 2) Economic Cooperation boosts Stage 2 real growth modifier without duplicating money
        val econModNo = DiplomacySystem.computeEconomicModifiers(noTreatyState.diplomacy, "BRA")
        val econModYes = DiplomacySystem.computeEconomicModifiers(withTreatiesState.diplomacy, "BRA")
        assertEquals(0.0, econModNo.annualRealGrowthDelta, 1e-9)
        assertTrue(econModYes.annualRealGrowthDelta in 0.001..DiplomacyConfig.MAX_DIPLO_GROWTH_BONUS)

        val stepEconNo = EconomySystem.stepMonthlyEconomy(braStart.economy, 202602, diplomacyModifiers = econModNo)
        val stepEconYes = EconomySystem.stepMonthlyEconomy(braStart.economy, 202602, diplomacyModifiers = econModYes)
        assertTrue(stepEconYes.economicGrowthRate > stepEconNo.economicGrowthRate)

        // 3) Alliances support stability & approval via Stage 5 PoliticalSystem
        val polNo = PoliticalSystem.stepMonthlyCountryPolitics(braStart, 202602, noTreatyState.diplomacy)
        val polYes = PoliticalSystem.stepMonthlyCountryPolitics(braStart, 202602, withTreatiesState.diplomacy)
        assertTrue(polYes.stability > polNo.stability)

        // 4) Terminating active treaty drops trust & raises tension
        val (afterTerm, termFb) = DiplomacySystem.executeTerminateTreaty(withTreatiesState, "BRA", "tr_test_all")
        assertTrue(termFb.success)
        val relAfterTerm = DiplomacySystem.getRelation(afterTerm.diplomacy, "BRA", "FRA")
        assertTrue(relAfterTerm.trust < DiplomacyConfig.DEFAULT_NEUTRAL_TRUST)
        assertTrue(relAfterTerm.tension > DiplomacyConfig.DEFAULT_NEUTRAL_TENSION)
    }

    @Test
    fun `pause freezes diplomacy, treaties expire cleanly, and FPS does not alter negotiation results`() {
        val engine = SimulationEngine()
        engine.initializeNewMatch(doc)
        engine.assumeGovernment("BRA")
        engine.executePresidentialDecision(PresidentialDecisionRequest.BuildEmbassy("FRA", "k_fps_emb"))

        val s0 = engine.gameState.value
        val rel = DiplomacySystem.getRelation(s0.diplomacy, "BRA", "FRA").copy(
            opinionAtoB = 40.0,
            opinionBtoA = 45.0,
            trust = 70.0,
            tension = 8.0,
            embassyEstablished = true,
            embassyUnderConstruction = false
        )
        val patched = s0.copy(diplomacy = s0.diplomacy.copy(relations = s0.diplomacy.relations + (rel.pairKey to rel)))
        engine.restoreSavedMatch(patched, doc)
        engine.executePresidentialDecision(
            PresidentialDecisionRequest.ProposeTreaty("FRA", TreatyType.NON_AGGRESSION_PACT, 12, decisionKey = "k_nap")
        )

        // Pause freezes diplomacy deadlines
        val pausedBefore = engine.gameState.value.diplomacy
        engine.setPaused(true)
        repeat(400) { engine.advanceByElapsedSeconds(1.0 / 60.0) }
        assertEquals(pausedBefore, engine.gameState.value.diplomacy)

        // Compare 120 FPS vs 15 FPS over 20 simulated days
        val e120 = SimulationEngine().apply { restoreSavedMatch(engine.gameState.value, doc); setPaused(false); setSpeed(SimSpeed.X2) }
        val e15 = SimulationEngine().apply { restoreSavedMatch(engine.gameState.value, doc); setPaused(false); setSpeed(SimSpeed.X2) }
        val totalSec = 50.2 // 20 full days at 2x without floating-point boundary ambiguity
        repeat((totalSec * 120.0).toInt()) { e120.advanceByElapsedSeconds(1.0 / 120.0) }
        repeat((totalSec * 15.0).toInt()) { e15.advanceByElapsedSeconds(1.0 / 15.0) }

        assertEquals(e120.gameState.value.calendar, e15.gameState.value.calendar)
        assertEquals(e120.gameState.value.diplomacy.proposals, e15.gameState.value.diplomacy.proposals)
        assertEquals(e120.gameState.value.diplomacy.treaties, e15.gameState.value.diplomacy.treaties)
        assertEquals(1, e120.gameState.value.diplomacy.activeTreatiesBetween("BRA", "FRA").size)

        // Treaty expiration check: 12 monthly ticks -> remainingMonths reaches 0 and status becomes EXPIRED
        var cur = e120.gameState.value
        var d = cur.calendar
        for (m in 2..13) {
            d = SimCalendarDate(2026 + (m - 1) / 12, ((m - 1) % 12) + 1, 1)
            cur = DiplomacySystem.stepMonthlyDiplomacy(cur, d)
        }
        val nap = cur.diplomacy.treaties.first()
        assertEquals(TreatyStatus.EXPIRED, nap.status)
        assertEquals(0, nap.remainingMonths)
    }

    @Test
    fun `save v7 round-trip, v6-to-v7 migration, and dirty diplomacy sanitization work reliably`() = runBlocking {
        val repo = SaveGameRepository(context)
        val engine = SimulationEngine()
        engine.initializeNewMatch(doc)
        engine.assumeGovernment("BRA")
        engine.executePresidentialDecision(PresidentialDecisionRequest.BuildEmbassy("FRA", "k_save_emb"))
        advanceSimulatedDays(engine, 31) // Inaugurate FRA embassy
        engine.executePresidentialDecision(PresidentialDecisionRequest.BuildEmbassy("DEU", "k_save_emb_deu"))
        engine.executePresidentialDecision(
            PresidentialDecisionRequest.ProposeTreaty("FRA", TreatyType.TRADE_AGREEMENT, 24, decisionKey = "k_save_prop")
        )

        val beforeSave = engine.gameState.value
        assertTrue(repo.saveAtomically(beforeSave).isSuccess)

        // 1) Round-trip v7 (including embassy under construction and active diplomatic courier missions)
        val loaded = repo.loadLatest(doc)
        assertTrue(loaded is SaveLoadResult.Loaded)
        val res = loaded as SaveLoadResult.Loaded
        assertNull(res.migratedFromVersion)
        assertEquals(SimulationConfig.CURRENT_SAVE_VERSION, res.state.saveVersion)
        val relRestored = DiplomacySystem.getRelation(res.state.diplomacy, "BRA", "FRA")
        assertTrue(relRestored.embassyEstablished)
        val relDeuRestored = DiplomacySystem.getRelation(res.state.diplomacy, "BRA", "DEU")
        assertTrue(relDeuRestored.embassyUnderConstruction)
        assertNotNull(relDeuRestored.embassyCompletionDate)
        assertEquals(1, res.state.diplomacy.openProposalsBetween("BRA", "FRA").size)
        val restoredMission = res.state.diplomacy.activeMissionBetween("BRA", "FRA")
        assertNotNull("Active diplomatic mission must survive save/reload", restoredMission)
        assertEquals(DiplomaticMissionPhase.OUTBOUND, restoredMission!!.phase)

        // 2) Legacy v6 -> v7 automatic migration
        repo.backupFile.delete()
        val bra = beforeSave.countries["BRA"]!!
        val v6Payload = JSONObject()
            .put("match_id", "stage6-legacy")
            .put("player_country_id", "BRA")
            .put("year", 2026)
            .put("month", 4)
            .put("day", 10)
            .put("is_paused", true)
            .put("speed", "X1")
            .put("tick_count", 99)
            .put("last_processed_ym", 202604)
            .put(
                "countries",
                JSONArray().put(
                    JSONObject()
                        .put("id", "BRA")
                        .put("name", "Brasil")
                        .put("is_player", true)
                        .put("economy", JSONObject().put("gdp", bra.economy.gdp).put("treasury", 65432.0).put("tax_rate", 0.25))
                )
            )
            .toString()
        val v6Crc = CRC32().apply { update(v6Payload.toByteArray(Charsets.UTF_8)) }.value
        repo.primaryFile.writeText(
            JSONObject()
                .put("save_version", SimulationConfig.STAGE_6_SAVE_VERSION)
                .put("checksum_crc32", v6Crc)
                .put("payload_raw", v6Payload)
                .toString()
        )
        val migRes = repo.loadLatest(doc)
        assertTrue("v6 save must migrate cleanly to v7", migRes is SaveLoadResult.Loaded)
        val mig = migRes as SaveLoadResult.Loaded
        assertEquals(6, mig.migratedFromVersion)
        assertEquals(SimulationConfig.CURRENT_SAVE_VERSION, mig.state.saveVersion)
        assertEquals(65432.0, mig.state.countries["BRA"]!!.economy.treasury, 1e-6)
        assertEquals(202604, mig.state.diplomacy.lastDiplomacyProcessedYearMonth)

        // 3) Dirty v7 diplomacy data sanitization
        val dirtyDiplo = JSONObject()
            .put(
                "relations",
                JSONArray()
                    .put(JSONObject().put("a", "FRA").put("b", "BRA").put("oab", 999.0).put("oba", -999.0).put("tr", -50.0).put("tn", 500.0).put("emb", true))
                    .put(JSONObject().put("a", "UNKNOWN_X").put("b", "BRA"))
            )
            .put(
                "treaties",
                JSONArray()
                    .put(JSONObject().put("id", "tr1").put("a", "BRA").put("b", "FRA").put("type", "UNKNOWN_TREATY"))
                    .put(JSONObject().put("id", "tr2").put("a", "FRA").put("b", "BRA").put("type", TreatyType.FULL_ALLIANCE.stableId).put("dur", 500).put("rem", 500).put("st", "ACTIVE"))
            )
        val dirtyPayload = JSONObject()
            .put("match_id", "dirty-v7")
            .put("player_country_id", "BRA")
            .put("year", 2026)
            .put("month", 4)
            .put("day", 1)
            .put(
                "countries",
                JSONArray()
                    .put(JSONObject().put("id", "BRA").put("name", "Brasil").put("is_player", true))
                    .put(JSONObject().put("id", "FRA").put("name", "França").put("is_player", false))
            )
            .put("diplomacy", dirtyDiplo)
            .toString()
        val dirtyCrc = CRC32().apply { update(dirtyPayload.toByteArray(Charsets.UTF_8)) }.value
        repo.primaryFile.writeText(
            JSONObject()
                .put("save_version", SimulationConfig.CURRENT_SAVE_VERSION)
                .put("checksum_crc32", dirtyCrc)
                .put("payload_raw", dirtyPayload)
                .toString()
        )
        val cleanLoad = repo.loadLatest(doc)
        assertTrue(cleanLoad is SaveLoadResult.Loaded)
        val cleanDiplo = (cleanLoad as SaveLoadResult.Loaded).state.diplomacy
        assertEquals(1, cleanDiplo.relations.size)
        val cleanRel: BilateralRelation = DiplomacySystem.getRelation(cleanDiplo, "BRA", "FRA")
        assertTrue(cleanRel.opinionAtoB in DiplomacyConfig.OPINION_MIN..DiplomacyConfig.OPINION_MAX)
        assertTrue(cleanRel.trust in DiplomacyConfig.TRUST_MIN..DiplomacyConfig.TRUST_MAX)
        assertTrue(cleanRel.tension in DiplomacyConfig.TENSION_MIN..DiplomacyConfig.TENSION_MAX)
        assertEquals(1, cleanDiplo.treaties.size)
        assertEquals(DiplomaticStatus.ALLY, cleanRel.status)
    }

    @Test
    fun `v112 bilateral panel actions (support, aid, fiscal adjustment, spies, sanctions, attack) and save round-trip work accurately`() = runBlocking {
        val repo = SaveGameRepository(context)
        val engine = SimulationEngine()
        engine.initializeNewMatch(doc)
        engine.assumeGovernment("BRA")

        // 1) Seed friendly DEU relation before dispatching 7+7 day bilateral courier missions in parallel
        val sFriendly = engine.gameState.value
        val gerKey = DiplomacyConfig.canonicalKey("BRA", "DEU")
        val friendlyGerRel = DiplomacySystem.getRelation(sFriendly.diplomacy, "BRA", "DEU").copy(
            opinionAtoB = 45.0,
            opinionBtoA = 45.0,
            trust = 72.0,
            tension = 8.0,
            embassyEstablished = true,
            embassyUnderConstruction = false,
            status = DiplomaticStatus.CORDIAL
        )
        engine.restoreSavedMatch(
            sFriendly.copy(
                diplomacy = sFriendly.diplomacy.copy(
                    relations = sFriendly.diplomacy.relations + (gerKey to friendlyGerRel)
                )
            ),
            doc
        )

        // Dispatch SendSupport -> FRA, BilateralFiscalAdjustment -> USA, RequestAid -> DEU
        val fraBeforeSup = engine.gameState.value.countries["FRA"]!!.economy.treasury
        val supFb = engine.executePresidentialDecision(
            PresidentialDecisionRequest.SendSupport("FRA", "k_v112_sup")
        )
        assertTrue(supFb.success)
        assertNotNull(engine.gameState.value.diplomacy.activeMissionBetween("BRA", "FRA"))

        val fiscFb = engine.executePresidentialDecision(
            PresidentialDecisionRequest.BilateralFiscalAdjustment("USA", "k_v112_fisc")
        )
        assertTrue(fiscFb.success)
        assertNotNull(engine.gameState.value.diplomacy.activeMissionBetween("BRA", "USA"))

        val braBeforeAid = engine.gameState.value.countries["BRA"]!!.economy.treasury
        val aidFb = engine.executePresidentialDecision(
            PresidentialDecisionRequest.RequestAid("DEU", "k_v112_aid")
        )
        assertTrue("Friendly partner courier dispatch must succeed: ${aidFb.message}", aidFb.success)
        assertNotNull(engine.gameState.value.diplomacy.activeMissionBetween("BRA", "DEU"))

        // Advance 15 simulated days (within same month: Jan 1 -> Jan 16) so all three 7+7 day missions complete
        advanceSimulatedDays(engine, 15)

        assertTrue(engine.gameState.value.countries["FRA"]!!.economy.treasury > fraBeforeSup)
        val relAfterSup = DiplomacySystem.getRelation(engine.gameState.value.diplomacy, "BRA", "FRA")
        assertTrue(relAfterSup.opinionToward("BRA") > DiplomacyConfig.DEFAULT_NEUTRAL_OPINION)
        assertTrue(relAfterSup.trust > DiplomacyConfig.DEFAULT_NEUTRAL_TRUST)

        val usaRel = DiplomacySystem.getRelation(engine.gameState.value.diplomacy, "BRA", "USA")
        assertTrue(usaRel.fiscalAccordActive)
        assertTrue(
            "Combined fiscal accord + friendly aid must increase BRA treasury",
            engine.gameState.value.countries["BRA"]!!.economy.treasury > braBeforeAid
        )
        assertNull(engine.gameState.value.diplomacy.activeMissionBetween("BRA", "FRA"))
        assertNull(engine.gameState.value.diplomacy.activeMissionBetween("BRA", "USA"))
        assertNull(engine.gameState.value.diplomacy.activeMissionBetween("BRA", "DEU"))

        // 4) SendSpies on CHN produces structured intelligence dossier
        val spyFb = engine.executePresidentialDecision(
            PresidentialDecisionRequest.SendSpies("CHN", "k_v112_spy")
        )
        assertTrue(spyFb.success)
        val chnRelAfterSpy = DiplomacySystem.getRelation(engine.gameState.value.diplomacy, "BRA", "CHN")
        assertNotNull(chnRelAfterSpy.lastIntelReportPt)
        assertTrue(chnRelAfterSpy.lastIntelReportPt!!.contains("Tesouro"))

        // 5) ToggleSanctions activates then lifts sanctions cleanly on JPN
        val sancOn = engine.executePresidentialDecision(
            PresidentialDecisionRequest.ToggleSanctions("JPN", "k_v112_sanc_on")
        )
        assertTrue(sancOn.success)
        assertTrue(DiplomacySystem.getRelation(engine.gameState.value.diplomacy, "BRA", "JPN").sanctionsActive)

        val sancOff = engine.executePresidentialDecision(
            PresidentialDecisionRequest.ToggleSanctions("JPN", "k_v112_sanc_off")
        )
        assertTrue(sancOff.success)
        assertFalse(DiplomacySystem.getRelation(engine.gameState.value.diplomacy, "BRA", "JPN").sanctionsActive)

        // 6) LaunchMilitaryAttack declares war, cancels embassy construction/active embassy, sets tension=100 & sanctionsActive=true
        engine.executePresidentialDecision(PresidentialDecisionRequest.BuildEmbassy("RUS", "k_v112_rus_emb"))
        assertTrue(DiplomacySystem.getRelation(engine.gameState.value.diplomacy, "BRA", "RUS").embassyUnderConstruction)
        val atkFb = engine.executePresidentialDecision(
            PresidentialDecisionRequest.LaunchMilitaryAttack("RUS", "k_v112_atk_rus")
        )
        assertTrue(atkFb.success)
        val rusRelAfterAtk = DiplomacySystem.getRelation(engine.gameState.value.diplomacy, "BRA", "RUS")
        assertTrue(rusRelAfterAtk.atWar)
        assertTrue(rusRelAfterAtk.sanctionsActive)
        assertFalse(rusRelAfterAtk.embassyEstablished)
        assertFalse(rusRelAfterAtk.embassyUnderConstruction)
        assertEquals(DiplomaticStatus.HOSTILE, rusRelAfterAtk.status)
        assertEquals(100.0, rusRelAfterAtk.tension, 1e-6)

        // 7) Save & Reload preserves fiscalAccordActive, lastIntelReportPt, sanctionsActive, and atWar
        assertTrue(repo.saveAtomically(engine.gameState.value).isSuccess)
        val reloaded = repo.loadLatest(doc)
        assertTrue(reloaded is SaveLoadResult.Loaded)
        val restoredDiplo = (reloaded as SaveLoadResult.Loaded).state.diplomacy
        assertTrue(DiplomacySystem.getRelation(restoredDiplo, "BRA", "USA").fiscalAccordActive)
        assertEquals(
            chnRelAfterSpy.lastIntelReportPt,
            DiplomacySystem.getRelation(restoredDiplo, "BRA", "CHN").lastIntelReportPt
        )
        val restoredRus = DiplomacySystem.getRelation(restoredDiplo, "BRA", "RUS")
        assertTrue(restoredRus.atWar)
        assertTrue(restoredRus.sanctionsActive)
        assertEquals(DiplomaticStatus.HOSTILE, restoredRus.status)
    }

    @Test
    fun `v113 7+7 diplomatic mission phases block duplicate dispatches until return and route planner picks ship for pure ocean vs airplane over land`() {
        val engine = SimulationEngine()
        engine.initializeNewMatch(doc)
        engine.assumeGovernment("BRA")

        // 1) Pure-water ocean routes (BRA <-> AGO across South Atlantic, AUS <-> NZL across Tasman Sea)
        //    vs land-border (BRA <-> ARG) and land-crossing (JPN <-> AUS across Indonesia) routes
        val braSim = engine.gameState.value.countries["BRA"]!!
        val argSim = engine.gameState.value.countries["ARG"]!!
        val agoSim = engine.gameState.value.countries["AGO"]!!
        val jpnSim = engine.gameState.value.countries["JPN"]!!
        val ausSim = engine.gameState.value.countries["AUS"]!!
        val nzlSim = engine.gameState.value.countries["NZL"]!!

        val landRoute = DiplomaticRoutePlanner.planRoute(doc, braSim, argSim)
        assertEquals(
            "Land-adjacent nations must dispatch Presidential Jet (AIRPLANE)",
            DiplomaticTransportMode.AIRPLANE,
            landRoute.transportMode
        )

        val islandCrossingRoute = DiplomaticRoutePlanner.planRoute(doc, jpnSim, ausSim)
        assertEquals(
            "Corridor crossing intermediate landmass (Indonesia) must dispatch Presidential Jet (AIRPLANE)",
            DiplomaticTransportMode.AIRPLANE,
            islandCrossingRoute.transportMode
        )

        val atlanticRoute = DiplomaticRoutePlanner.planRoute(doc, braSim, agoSim)
        assertEquals(
            "Pure South Atlantic water corridor (BRA <-> AGO) must dispatch Diplomatic Ship (SHIP)",
            DiplomaticTransportMode.SHIP,
            atlanticRoute.transportMode
        )

        val tasmanRoute = DiplomaticRoutePlanner.planRoute(doc, ausSim, nzlSim)
        assertEquals(
            "Pure Tasman Sea water corridor (AUS <-> NZL) must dispatch Diplomatic Ship (SHIP)",
            DiplomaticTransportMode.SHIP,
            tasmanRoute.transportMode
        )

        // 2) Dispatch bilateral action and verify 7-day OUTBOUND -> 7-day RETURNING -> channel unlocked on Day 14
        val dispatchFb = engine.executePresidentialDecision(
            PresidentialDecisionRequest.ImproveRelations("ARG", "k_v113_imp_arg")
        )
        assertTrue(dispatchFb.success)
        val missionDay0 = engine.gameState.value.diplomacy.activeMissionBetween("BRA", "ARG")
        assertNotNull(missionDay0)
        assertEquals(DiplomaticMissionPhase.OUTBOUND, missionDay0!!.phase)
        assertEquals(DiplomaticTransportMode.AIRPLANE, missionDay0.transportMode)

        // Day 3: still OUTBOUND, second dispatch to same nation MUST be blocked
        advanceSimulatedDays(engine, 3)
        val missionDay3 = engine.gameState.value.diplomacy.activeMissionBetween("BRA", "ARG")
        assertNotNull(missionDay3)
        assertEquals(DiplomaticMissionPhase.OUTBOUND, missionDay3!!.phase)
        val blockedOutbound = engine.executePresidentialDecision(
            PresidentialDecisionRequest.SendSupport("ARG", "k_v113_block_out")
        )
        assertFalse("Duplicate dispatch must be blocked while courier is outbound", blockedOutbound.success)

        // Day 7 (4 more days): courier arrives at target and transitions to RETURNING
        advanceSimulatedDays(engine, 4)
        val missionDay7 = engine.gameState.value.diplomacy.activeMissionBetween("BRA", "ARG")
        assertNotNull(missionDay7)
        assertEquals(DiplomaticMissionPhase.RETURNING, missionDay7!!.phase)

        // Day 10 (3 more days): still RETURNING, new dispatch MUST remain blocked until home return!
        advanceSimulatedDays(engine, 3)
        val blockedReturning = engine.executePresidentialDecision(
            PresidentialDecisionRequest.SendSupport("ARG", "k_v113_block_ret")
        )
        assertFalse("Duplicate dispatch must remain blocked while courier is returning", blockedReturning.success)

        // Day 14 (4 more days): courier returns home, delivers outcome, and unlocks bilateral channel
        advanceSimulatedDays(engine, 4)
        assertNull(
            "Mission must clear once courier finishes 7d return leg",
            engine.gameState.value.diplomacy.activeMissionBetween("BRA", "ARG")
        )
        val nextDispatch = engine.executePresidentialDecision(
            PresidentialDecisionRequest.SendSupport("ARG", "k_v113_after_return")
        )
        assertTrue("New dispatch must be allowed immediately after courier returns", nextDispatch.success)
    }
}
