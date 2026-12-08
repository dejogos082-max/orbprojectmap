package com.example

import com.example.simulation.DiplomacyAgreementType
import com.example.simulation.DiplomacyConfig
import com.example.simulation.DiplomacyRelation
import com.example.simulation.DiplomacyState
import com.example.simulation.DiplomacySystem
import com.example.simulation.DiplomacyTreaty
import com.example.simulation.SimCalendarDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class OrbeDiplomacyTest {
    @Test
    fun relationKeyIsStableRegardlessOfArgumentOrder() {
        assertEquals(
            DiplomacySystem.relationKey("AAA", "BBB"),
            DiplomacySystem.relationKey("BBB", "AAA")
        )
    }

    @Test
    fun absentRelationUsesNeutralDefaults() {
        val relation = DiplomacySystem.relationFor(DiplomacyState(), "AAA", "BBB")
        assertEquals(DiplomacyConfig.DEFAULT_RELATION_SCORE, relation.relationScore, 0.0)
        assertEquals(DiplomacyConfig.DEFAULT_TRUST, relation.trust, 0.0)
        assertEquals(DiplomacyConfig.DEFAULT_TENSION, relation.tension, 0.0)
    }

    @Test
    fun tradeTreatyOnlyAppliesToItsTwoSignatoriesAndWhileActive() {
        val treaty = DiplomacyTreaty(
            countryAId = "AAA",
            countryBId = "BBB",
            type = DiplomacyAgreementType.TRADE_PARTNERSHIP,
            signedYearMonth = 202601,
            expiresYearMonth = 202701,
            isActive = true
        )
        val state = DiplomacyState(treaties = listOf(treaty))
        assertTrue(DiplomacySystem.hasActiveTradeAgreement(state, "AAA", "BBB"))
        assertTrue(DiplomacySystem.hasActiveTradeAgreement(state, "BBB", "AAA"))
        assertFalse(DiplomacySystem.hasActiveTradeAgreement(state, "AAA", "CCC"))
        assertFalse(DiplomacySystem.hasActiveTradeAgreement(
            state.copy(treaties = listOf(treaty.copy(isActive = false))), "AAA", "BBB"
        ))
    }

    @Test
    fun treatyDurationRollsAcrossYearBoundary() {
        assertEquals(202701, DiplomacySystem.addMonths(202601, 12))
        assertEquals(202602, DiplomacySystem.addMonths(202512, 2))
    }

    @Test
    fun sanitizeDropsRelationsForMissingCountriesAndClampsValues() {
        val raw = DiplomacyState(relations = mapOf(
            "AAA\u001fBBB" to DiplomacyRelation(
                countryAId = "AAA",
                countryBId = "BBB",
                relationScore = 140.0,
                trust = -5.0,
                tension = Double.NaN
            ),
            "AAA\u001fXXX" to DiplomacyRelation("AAA", "XXX")
        ))
        val safe = DiplomacySystem.sanitize(raw, setOf("AAA", "BBB"), SimCalendarDate.INITIAL.yearMonthKey)
        assertEquals(1, safe.relations.size)
        val relation = safe.relations.values.single()
        assertEquals(100.0, relation.relationScore, 0.0)
        assertEquals(0.0, relation.trust, 0.0)
        assertEquals(DiplomacyConfig.DEFAULT_TENSION, relation.tension, 0.0)
    }
}
