package com.example

import com.example.geo.FallbackWorldData
import com.example.geo.GeoJsonParser
import com.example.geo.ReliefAtlasRepository
import com.example.geo.ReliefDataConfidence
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import kotlin.math.abs

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class OrbeReliefAtlasTest {

    @Test
    fun `relief atlas covers 100 percent of countries with valid hypsometric bands and transboundary continuity`() {
        val doc = GeoJsonParser.parseNaturalEarthGeoJson(FallbackWorldData.buildGeoJsonString(), isFullDataset = false)
        val repo = ReliefAtlasRepository()
        val report = repo.buildForDocument(doc)

        assertEquals(doc.countries.size, report.totalCountries)
        assertTrue("Every country in WorldMapDocument must have a relief profile", report.missingCountryIds.isEmpty())
        assertTrue("Major countries should have curated regional profiles", report.curatedRegionalCount >= 10)
        assertEquals(report.totalCountries, report.curatedRegionalCount + report.macroModelDerivedCount)

        for (country in doc.countries) {
            val profile = repo.getProfile(country.id)
            assertNotNull("Profile missing for ${country.id}", profile)
            assertEquals("Must have 7 altitude bands", 7, profile!!.altitudeBands.size)

            val bandSum = profile.altitudeBands.sumOf { it.percentage.toDouble() }
            assertTrue(
                "Altitude bands for ${country.id} must sum to ~100% (got $bandSum)",
                abs(bandSum - 100.0) < 1.5
            )
            assertTrue("Must contain at least 1 physical subregion", profile.subregions.isNotEmpty())
            assertTrue("Min <= Max elevation for ${country.id}", profile.minElevationMeters <= profile.maxElevationMeters)
            assertTrue("Limitations note must be non-empty", profile.limitationsNote.isNotBlank())
        }

        // Verify curated major countries & transboundary landform continuity
        val bra = repo.getProfile("BRA")!!
        assertEquals(ReliefDataConfidence.CURATED_REGIONAL, bra.confidence)
        assertTrue(bra.linkedLandforms.any { it.id == "amazon_basin" })
        assertTrue(bra.linkedLandforms.any { it.id == "brazilian_highlands" })

        val arg = repo.getProfile("ARG")!!
        val chl = repo.getProfile("CHL")!!
        val per = repo.getProfile("PER")!!
        assertTrue("Andes continuity across ARG/CHL/PER",
            arg.linkedLandforms.any { it.id == "andes" } &&
                chl.linkedLandforms.any { it.id == "andes" } &&
                per.linkedLandforms.any { it.id == "andes" }
        )

        val chn = repo.getProfile("CHN")!!
        val ind = repo.getProfile("IND")!!
        assertTrue("Himalayas continuity across CHN/IND",
            chn.linkedLandforms.any { it.id == "himalayas_tibet" } &&
                ind.linkedLandforms.any { it.id == "himalayas_tibet" }
        )

        // Verify polar regions (Antarctica & Greenland)
        val ata = repo.getProfile("ATA")
        if (ata != null) {
            assertTrue("Antarctica glacial coverage must be dominant", ata.glacialPct >= 90)
            assertTrue("Antarctica mean elevation must reflect polar dome", ata.meanElevationMeters >= 2000)
        }
        val grl = repo.getProfile("GRL")
        if (grl != null) {
            assertTrue("Greenland glacial coverage must be high", grl.glacialPct >= 75)
        }
    }
}
