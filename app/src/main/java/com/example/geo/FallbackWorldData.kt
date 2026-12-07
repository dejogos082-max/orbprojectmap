package com.example.geo

import org.json.JSONArray
import org.json.JSONObject

/**
 * Compact built-in Natural Earth fallback GeoJSON covering major nations across all 7 continents.
 * Ensures ORBE renders immediately on first launch even offline, before upgrading to the full
 * 177-country Natural Earth 1:110m GeoJSON downloaded and cached by WorldMapRepository.
 */
object FallbackWorldData {

    private data class SeedCountry(
        val id: String,
        val iso2: String,
        val namePt: String,
        val nameEn: String,
        val continent: String,
        val pop: Long,
        val labelLon: Double,
        val labelLat: Double,
        val polygons: List<List<Pair<Double, Double>>>
    )

    fun buildGeoJsonString(): String {
        val features = JSONArray()
        for (c in SEED_COUNTRIES) {
            val props = JSONObject().apply {
                put("ADM0_A3", c.id)
                put("ISO_A2", c.iso2)
                put("NAME_PT", c.namePt)
                put("NAME_EN", c.nameEn)
                put("CONTINENT", c.continent)
                put("POP_EST", c.pop)
                put("LABEL_X", c.labelLon)
                put("LABEL_Y", c.labelLat)
                put("LABELRANK", 2)
            }
            val geom = JSONObject()
            if (c.polygons.size == 1) {
                geom.put("type", "Polygon")
                val polyArr = JSONArray()
                polyArr.put(ringArray(c.polygons[0]))
                geom.put("coordinates", polyArr)
            } else {
                geom.put("type", "MultiPolygon")
                val multiArr = JSONArray()
                for (ring in c.polygons) {
                    val polyArr = JSONArray()
                    polyArr.put(ringArray(ring))
                    multiArr.put(polyArr)
                }
                geom.put("coordinates", multiArr)
            }
            val feat = JSONObject().apply {
                put("type", "Feature")
                put("properties", props)
                put("geometry", geom)
            }
            features.put(feat)
        }
        return JSONObject().apply {
            put("type", "FeatureCollection")
            put("features", features)
        }.toString()
    }

    private fun ringArray(pts: List<Pair<Double, Double>>): JSONArray {
        val arr = JSONArray()
        for ((lon, lat) in pts) {
            val p = JSONArray()
            p.put(lon)
            p.put(lat)
            arr.put(p)
        }
        return arr
    }

    private val SEED_COUNTRIES = listOf(
        // South America
        SeedCountry(
            "BRA", "BR", "Brasil", "Brazil", "South America", 214_300_000, -52.0, -11.0,
            listOf(listOf(
                -73.8 to -7.4, -70.0 to -4.2, -67.0 to 1.8, -60.0 to 5.2, -51.5 to 4.2,
                -49.0 to 0.0, -44.0 to -2.5, -35.0 to -5.8, -34.8 to -9.5, -38.5 to -13.0,
                -39.2 to -18.0, -41.0 to -22.9, -48.5 to -25.5, -53.4 to -33.7, -57.6 to -30.2,
                -54.6 to -25.5, -58.0 to -20.1, -60.5 to -16.0, -65.3 to -10.5, -70.0 to -11.0
            ))
        ),
        SeedCountry(
            "ARG", "AR", "Argentina", "Argentina", "South America", 46_200_000, -64.5, -35.0,
            listOf(listOf(
                -66.5 to -22.0, -62.5 to -22.2, -57.6 to -25.3, -53.6 to -26.2, -57.8 to -30.2,
                -58.2 to -34.8, -57.0 to -37.5, -62.0 to -39.0, -65.0 to -43.0, -67.5 to -48.0,
                -68.5 to -54.8, -71.5 to -52.0, -72.8 to -46.0, -71.5 to -39.0, -70.0 to -33.0,
                -69.0 to -27.0
            ))
        ),
        SeedCountry(
            "CHL", "CL", "Chile", "Chile", "South America", 19_600_000, -71.2, -34.0,
            listOf(listOf(
                -70.3 to -18.3, -68.5 to -20.0, -68.2 to -27.0, -70.0 to -33.0, -71.5 to -39.0,
                -72.8 to -46.0, -71.5 to -52.0, -68.5 to -54.8, -73.0 to -54.0, -75.2 to -47.0,
                -73.6 to -39.0, -71.6 to -32.0, -70.7 to -24.0
            ))
        ),
        SeedCountry(
            "COL", "CO", "Colômbia", "Colombia", "South America", 51_800_000, -73.5, 4.0,
            listOf(listOf(
                -78.0 to 8.5, -75.5 to 10.8, -71.5 to 12.2, -70.0 to 7.0, -67.0 to 2.0,
                -70.0 to -4.2, -75.2 to -0.5, -79.0 to 1.5, -77.5 to 5.5
            ))
        ),
        SeedCountry(
            "PER", "PE", "Peru", "Peru", "South America", 34_000_000, -75.0, -9.8,
            listOf(listOf(
                -81.3 to -4.6, -75.2 to -0.5, -70.0 to -4.2, -73.8 to -7.4, -70.0 to -11.0,
                -69.0 to -14.5, -70.3 to -18.3, -75.0 to -15.5, -77.5 to -12.0, -80.5 to -6.5
            ))
        ),
        SeedCountry(
            "VEN", "VE", "Venezuela", "Venezuela", "South America", 28_300_000, -66.0, 7.5,
            listOf(listOf(
                -71.5 to 12.2, -62.0 to 10.5, -60.0 to 8.5, -60.5 to 5.2, -67.0 to 1.8, -70.0 to 7.0
            ))
        ),
        SeedCountry(
            "BOL", "BO", "Bolívia", "Bolivia", "South America", 12_200_000, -64.5, -16.5,
            listOf(listOf(
                -69.5 to -11.0, -65.3 to -10.5, -60.5 to -16.0, -58.0 to -20.1, -62.5 to -22.2,
                -67.0 to -22.8, -69.5 to -17.5
            ))
        ),
        // North America
        SeedCountry(
            "USA", "US", "Estados Unidos", "United States of America", "North America", 333_300_000, -98.5, 39.5,
            listOf(
                listOf(
                    -124.7 to 48.4, -110.0 to 49.0, -95.0 to 49.0, -83.0 to 46.0, -75.0 to 45.0,
                    -67.0 to 47.0, -70.0 to 42.0, -75.5 to 36.0, -80.5 to 25.2, -82.5 to 29.5,
                    -90.0 to 29.0, -97.2 to 26.0, -106.5 to 31.8, -117.1 to 32.5, -122.5 to 38.0,
                    -124.5 to 43.0
                ),
                listOf(
                    -166.0 to 60.0, -165.0 to 66.0, -156.0 to 71.2, -141.0 to 69.6, -141.0 to 60.2,
                    -152.0 to 59.0, -162.0 to 55.5
                )
            )
        ),
        SeedCountry(
            "CAN", "CA", "Canadá", "Canada", "North America", 39_000_000, -104.0, 58.0,
            listOf(listOf(
                -141.0 to 60.2, -141.0 to 69.6, -125.0 to 70.0, -95.0 to 71.0, -78.0 to 62.5,
                -64.0 to 60.0, -55.6 to 52.0, -60.0 to 46.0, -67.0 to 47.0, -75.0 to 45.0,
                -83.0 to 46.0, -95.0 to 49.0, -110.0 to 49.0, -124.7 to 48.4, -130.5 to 54.5
            ))
        ),
        SeedCountry(
            "MEX", "MX", "México", "Mexico", "North America", 127_500_000, -102.0, 23.5,
            listOf(listOf(
                -117.1 to 32.5, -106.5 to 31.8, -97.2 to 26.0, -96.0 to 19.0, -87.0 to 21.4,
                -88.3 to 17.8, -92.2 to 14.5, -99.0 to 16.8, -105.5 to 20.5, -110.0 to 24.5,
                -114.5 to 29.0
            ))
        ),
        SeedCountry(
            "GRL", "GL", "Groenlândia", "Greenland", "North America", 56_600, -42.0, 72.0,
            listOf(listOf(
                -53.0 to 60.0, -44.0 to 60.0, -35.0 to 66.0, -21.0 to 73.0, -18.0 to 81.5,
                -42.0 to 83.2, -62.0 to 81.0, -72.0 to 77.0, -56.0 to 70.0
            ))
        ),
        // Europe
        SeedCountry(
            "PRT", "PT", "Portugal", "Portugal", "Europe", 10_400_000, -8.1, 39.6,
            listOf(listOf(-9.3 to 37.0, -7.4 to 37.2, -6.4 to 41.8, -8.8 to 42.0, -9.5 to 38.8))
        ),
        SeedCountry(
            "ESP", "ES", "Espanha", "Spain", "Europe", 47_600_000, -3.7, 40.3,
            listOf(listOf(
                -9.2 to 43.0, -1.8 to 43.4, 3.2 to 42.4, 0.5 to 39.5, -2.0 to 36.7,
                -5.6 to 36.0, -7.4 to 37.2, -6.4 to 41.8, -8.8 to 42.0
            ))
        ),
        SeedCountry(
            "FRA", "FR", "França", "France", "Europe", 67_900_000, 2.3, 46.7,
            listOf(
                listOf(
                    -4.8 to 48.4, 2.5 to 51.0, 8.2 to 49.0, 7.5 to 46.0, 7.4 to 43.8,
                    3.2 to 42.4, -1.8 to 43.4, -1.5 to 46.5
                ),
                listOf(-54.5 to 5.7, -51.6 to 4.1, -52.5 to 2.2, -54.2 to 3.4)
            )
        ),
        SeedCountry(
            "GBR", "GB", "Reino Unido", "United Kingdom", "Europe", 67_500_000, -2.2, 54.0,
            listOf(listOf(-5.6 to 50.1, 1.7 to 51.4, -1.8 to 55.8, -3.1 to 58.6, -5.8 to 57.5, -4.8 to 53.0))
        ),
        SeedCountry(
            "DEU", "DE", "Alemanha", "Germany", "Europe", 83_800_000, 10.4, 51.2,
            listOf(listOf(6.0 to 51.0, 9.0 to 54.8, 14.3 to 53.9, 15.0 to 51.0, 13.8 to 48.5, 10.2 to 47.4, 7.6 to 47.6, 6.2 to 49.5))
        ),
        SeedCountry(
            "ITA", "IT", "Itália", "Italy", "Europe", 58_900_000, 12.6, 42.8,
            listOf(listOf(7.4 to 43.8, 7.6 to 46.0, 13.8 to 46.5, 13.6 to 44.5, 18.4 to 40.3, 15.7 to 38.0, 13.0 to 41.2, 10.2 to 44.0))
        ),
        SeedCountry(
            "POL", "PL", "Polônia", "Poland", "Europe", 37_500_000, 19.3, 52.1,
            listOf(listOf(14.3 to 53.9, 19.5 to 54.5, 23.8 to 53.5, 24.0 to 50.0, 19.0 to 49.2, 15.0 to 51.0))
        ),
        SeedCountry(
            "UKR", "UA", "Ucrânia", "Ukraine", "Europe", 41_000_000, 31.2, 49.0,
            listOf(listOf(24.0 to 51.5, 33.0 to 52.3, 40.2 to 49.2, 36.5 to 45.2, 30.0 to 46.0, 23.0 to 48.5))
        ),
        SeedCountry(
            "NOR", "NO", "Noruega", "Norway", "Europe", 5_460_000, 9.5, 61.5,
            listOf(listOf(5.0 to 59.0, 10.8 to 59.5, 15.0 to 66.0, 28.0 to 71.0, 31.0 to 70.0, 18.0 to 69.5, 8.0 to 63.5))
        ),
        SeedCountry(
            "SWE", "SE", "Suécia", "Sweden", "Europe", 10_500_000, 15.5, 62.5,
            listOf(listOf(11.0 to 58.0, 13.0 to 55.4, 18.5 to 59.5, 23.5 to 66.0, 20.5 to 69.0, 15.0 to 66.0, 12.0 to 61.0))
        ),
        SeedCountry(
            "FIN", "FI", "Finlândia", "Finland", "Europe", 5_560_000, 26.0, 64.2,
            listOf(listOf(21.0 to 60.2, 27.5 to 60.5, 30.5 to 64.0, 29.0 to 69.8, 21.0 to 69.0, 23.5 to 65.5, 21.0 to 63.0))
        ),
        SeedCountry(
            "RUS", "RU", "Rússia", "Russia", "Europe", 143_400_000, 94.0, 62.0,
            listOf(listOf(
                28.0 to 60.0, 30.5 to 69.0, 50.0 to 69.5, 70.0 to 72.5, 105.0 to 76.5,
                140.0 to 73.0, 179.0 to 66.5, 162.0 to 55.0, 141.0 to 54.0, 135.0 to 43.0,
                120.0 to 50.0, 100.0 to 52.0, 82.0 to 50.5, 55.0 to 51.0, 44.0 to 43.0,
                38.0 to 47.0, 33.0 to 52.3, 28.0 to 56.0
            ))
        ),
        // Africa
        SeedCountry(
            "MAR", "MA", "Marrocos", "Morocco", "Africa", 37_500_000, -6.5, 32.0,
            listOf(listOf(-9.8 to 29.5, -5.5 to 35.8, -2.0 to 35.1, -3.0 to 31.5, -8.5 to 27.7))
        ),
        SeedCountry(
            "DZA", "DZ", "Argélia", "Algeria", "Africa", 44_900_000, 2.8, 28.0,
            listOf(listOf(-8.5 to 27.7, -2.0 to 35.1, 8.6 to 36.9, 11.9 to 23.5, 4.0 to 19.2, -4.5 to 25.0))
        ),
        SeedCountry(
            "LBY", "LY", "Líbia", "Libya", "Africa", 6_800_000, 17.5, 27.0,
            listOf(listOf(10.0 to 33.1, 25.0 to 31.6, 25.0 to 20.0, 15.0 to 22.5, 10.5 to 24.0))
        ),
        SeedCountry(
            "EGY", "EG", "Egito", "Egypt", "Africa", 110_900_000, 30.0, 26.8,
            listOf(listOf(25.0 to 31.6, 34.2 to 31.2, 36.8 to 22.0, 25.0 to 22.0))
        ),
        SeedCountry(
            "NGA", "NG", "Nigéria", "Nigeria", "Africa", 218_500_000, 8.2, 9.6,
            listOf(listOf(2.8 to 6.4, 3.6 to 13.7, 13.5 to 13.7, 14.2 to 10.5, 9.0 to 4.5, 5.5 to 4.5))
        ),
        SeedCountry(
            "ETH", "ET", "Etiópia", "Ethiopia", "Africa", 123_400_000, 39.5, 8.8,
            listOf(listOf(33.5 to 6.0, 37.0 to 14.5, 42.5 to 11.5, 47.8 to 8.0, 42.0 to 4.0, 35.0 to 4.5))
        ),
        SeedCountry(
            "COD", "CD", "República Democrática do Congo", "Democratic Republic of the Congo", "Africa", 99_000_000, 23.6, -2.8,
            listOf(listOf(12.2 to -5.8, 18.5 to 4.5, 30.8 to 4.2, 29.8 to -8.0, 28.5 to -13.0, 22.0 to -11.0, 16.5 to -6.0))
        ),
        SeedCountry(
            "AGO", "AO", "Angola", "Angola", "Africa", 35_600_000, 17.5, -12.2,
            listOf(listOf(12.2 to -6.0, 16.5 to -6.0, 23.9 to -11.0, 23.5 to -17.5, 11.8 to -17.2, 13.2 to -12.0))
        ),
        SeedCountry(
            "ZAF", "ZA", "África do Sul", "South Africa", "Africa", 59_900_000, 24.5, -29.0,
            listOf(listOf(16.5 to -28.6, 20.0 to -24.7, 29.5 to -22.2, 32.8 to -26.8, 28.0 to -33.0, 18.4 to -34.4))
        ),
        SeedCountry(
            "MDG", "MG", "Madagascar", "Madagascar", "Africa", 29_600_000, 46.8, -19.0,
            listOf(listOf(44.0 to -25.0, 47.0 to -25.2, 50.4 to -15.5, 49.3 to -12.0, 44.2 to -18.5))
        ),
        // Asia
        SeedCountry(
            "TUR", "TR", "Turquia", "Turkey", "Asia", 85_300_000, 35.0, 39.0,
            listOf(listOf(26.2 to 39.8, 28.0 to 41.8, 41.5 to 41.5, 44.5 to 37.5, 36.0 to 36.5, 27.5 to 36.8))
        ),
        SeedCountry(
            "SAU", "SA", "Arábia Saudita", "Saudi Arabia", "Asia", 36_400_000, 45.0, 24.0,
            listOf(listOf(35.0 to 29.5, 42.0 to 31.8, 50.5 to 26.5, 55.5 to 22.0, 43.0 to 16.5, 39.0 to 21.5))
        ),
        SeedCountry(
            "IRN", "IR", "Irã", "Iran", "Asia", 88_500_000, 53.5, 32.5,
            listOf(listOf(44.5 to 39.5, 54.0 to 37.5, 61.0 to 36.0, 61.5 to 25.2, 56.5 to 27.0, 48.0 to 30.0))
        ),
        SeedCountry(
            "KAZ", "KZ", "Cazaquistão", "Kazakhstan", "Asia", 19_600_000, 67.0, 48.0,
            listOf(listOf(47.0 to 49.0, 55.0 to 51.0, 75.0 to 54.5, 87.0 to 49.0, 80.5 to 42.5, 66.0 to 41.5, 52.0 to 42.0))
        ),
        SeedCountry(
            "IND", "IN", "Índia", "India", "Asia", 1_417_000_000, 79.0, 22.0,
            listOf(listOf(
                68.5 to 23.5, 74.5 to 34.5, 80.0 to 31.0, 88.0 to 27.5, 96.5 to 28.0,
                93.0 to 22.0, 87.5 to 21.5, 80.2 to 13.0, 77.5 to 8.1, 73.0 to 19.0
            ))
        ),
        SeedCountry(
            "CHN", "CN", "China", "China", "Asia", 1_412_000_000, 104.0, 35.5,
            listOf(listOf(
                74.0 to 39.5, 87.0 to 49.0, 100.0 to 42.0, 120.0 to 50.0, 134.5 to 48.2,
                124.0 to 40.0, 121.8 to 31.0, 117.0 to 23.5, 108.0 to 21.5, 98.0 to 24.0,
                88.0 to 27.5, 79.0 to 32.0
            ))
        ),
        SeedCountry(
            "JPN", "JP", "Japão", "Japan", "Asia", 125_100_000, 138.5, 36.5,
            listOf(
                listOf(130.0 to 31.5, 131.5 to 33.8, 139.8 to 35.5, 141.5 to 41.3, 139.0 to 39.0, 135.0 to 35.5, 130.5 to 33.2),
                listOf(140.0 to 41.5, 145.5 to 43.3, 142.0 to 45.4, 140.5 to 43.0)
            )
        ),
        SeedCountry(
            "IDN", "ID", "Indonésia", "Indonesia", "Asia", 275_500_000, 114.0, -1.5,
            listOf(
                listOf(95.3 to 5.5, 105.8 to -5.8, 103.5 to -4.5, 97.5 to 2.0),
                listOf(105.5 to -6.2, 114.5 to -8.4, 114.0 to -7.4, 106.0 to -6.0),
                listOf(109.0 to 1.5, 117.8 to 4.2, 116.5 to -3.8, 110.5 to -3.0),
                listOf(131.0 to -1.5, 141.0 to -2.6, 141.0 to -8.5, 135.0 to -4.5)
            )
        ),
        // Oceania
        SeedCountry(
            "AUS", "AU", "Austrália", "Australia", "Oceania", 26_000_000, 134.0, -25.0,
            listOf(listOf(
                114.0 to -22.0, 129.0 to -14.5, 136.5 to -12.2, 142.5 to -10.8, 153.5 to -28.0,
                150.0 to -37.5, 140.0 to -38.0, 130.0 to -31.8, 115.0 to -34.3
            ))
        ),
        SeedCountry(
            "NZL", "NZ", "Nova Zelândia", "New Zealand", "Oceania", 5_120_000, 172.5, -41.5,
            listOf(
                listOf(173.0 to -34.5, 178.5 to -37.7, 175.3 to -41.5, 174.0 to -39.0),
                listOf(173.8 to -41.2, 170.5 to -46.0, 166.5 to -46.2, 171.2 to -42.5)
            )
        ),
        // Antarctica
        SeedCountry(
            "ATA", "AQ", "Antártida", "Antarctica", "Antarctica", 0, 0.0, -82.0,
            listOf(listOf(
                -180.0 to -73.0, -135.0 to -74.0, -90.0 to -73.0, -60.0 to -64.0, -35.0 to -76.0,
                0.0 to -70.0, 45.0 to -68.0, 90.0 to -66.5, 135.0 to -66.5, 170.0 to -72.0,
                180.0 to -75.0, 180.0 to -85.5, -180.0 to -85.5
            ))
        )
    )
}
