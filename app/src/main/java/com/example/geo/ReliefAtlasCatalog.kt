package com.example.geo

/**
 * Etapa 2.5 — Curated global relief catalog (transboundary landforms + curated country specs).
 * Coordinates, peak elevations, and physical geography are based on well-established global
 * physical atlases (USGS / SRTM / ETOPO / Natural Earth physical features).
 */
object ReliefAtlasCatalog {

    const val SOURCE_CURATED = "Síntese física (ETOPO/SRTM/Natural Earth) + modelo hipsométrico ORBE"
    const val SOURCE_MACRO = "Amostragem hipsométrica do modelo macro de relevo ORBE sobre polígonos Natural Earth"

    data class CuratedCountrySpec(
        val minM: Int,
        val meanM: Int,
        val maxM: Int,
        val highestPointLabel: String,
        val subregions: List<PhysicalSubregion>,
        val note: String
    )

    val GLOBAL_LANDFORMS: List<GlobalLandform> = listOf(
        // Americas
        GlobalLandform(
            id = "andes",
            name = "Cordilheira dos Andes",
            category = LandformCategory.MOUNTAIN_RANGE,
            countryIds = setOf("VEN", "COL", "ECU", "PER", "BOL", "CHL", "ARG"),
            lon1 = -76f, lat1 = 10f, lon2 = -70f, lat2 = -53f, widthDeg = 4.6f,
            maxElevationMeters = 6961, highestPeakName = "Aconcágua",
            orientation = "Norte–Sul (borda pacífica)",
            continuityNote = "Cadeia contínua da Venezuela à Terra do Fogo, incluindo o Altiplano boliviano-peruano.",
            sourceAttribution = "USGS / SRTM"
        ),
        GlobalLandform(
            id = "amazon_basin",
            name = "Bacia Amazônica",
            category = LandformCategory.PLAIN_BASIN,
            countryIds = setOf("BRA", "PER", "COL", "VEN", "ECU", "BOL", "GUY", "SUR"),
            lon1 = -73f, lat1 = -3f, lon2 = -50f, lat2 = -2f, widthDeg = 10f,
            maxElevationMeters = 250, highestPeakName = null,
            orientation = "Oeste–Leste (equatorial)",
            continuityNote = "Maior planície sedimentar fluvial do planeta, conectando contrafortes andinos ao Atlântico.",
            sourceAttribution = "Natural Earth / ETOPO"
        ),
        GlobalLandform(
            id = "brazilian_highlands",
            name = "Planalto Brasileiro",
            category = LandformCategory.PLATEAU_SHIELD,
            countryIds = setOf("BRA", "URY", "PRY"),
            lon1 = -54f, lat1 = -8f, lon2 = -43f, lat2 = -28f, widthDeg = 8.5f,
            maxElevationMeters = 2891, highestPeakName = "Pico da Bandeira",
            orientation = "Nordeste–Sudoeste",
            continuityNote = "Escudo cristalino e chapadas sedimentares entre o Cerrado, a Serra do Mar e a Serra da Mantiqueira.",
            sourceAttribution = "IBGE / SRTM"
        ),
        GlobalLandform(
            id = "guiana_shield",
            name = "Planalto das Guianas",
            category = LandformCategory.PLATEAU_SHIELD,
            countryIds = setOf("BRA", "VEN", "GUY", "SUR", "COL"),
            lon1 = -67f, lat1 = 5f, lon2 = -53f, lat2 = 3f, widthDeg = 4.5f,
            maxElevationMeters = 2995, highestPeakName = "Pico da Neblina",
            orientation = "Oeste–Leste",
            continuityNote = "Tepuis pré-cambrianos e serras fronteiriças ao norte da Amazônia.",
            sourceAttribution = "USGS / IBGE"
        ),
        GlobalLandform(
            id = "rockies",
            name = "Montanhas Rochosas",
            category = LandformCategory.MOUNTAIN_RANGE,
            countryIds = setOf("CAN", "USA"),
            lon1 = -126f, lat1 = 59f, lon2 = -105f, lat2 = 34f, widthDeg = 6.5f,
            maxElevationMeters = 4401, highestPeakName = "Monte Elbert",
            orientation = "Noroeste–Sudeste",
            continuityNote = "Espinha dorsal ocidental da América do Norte, contínua entre Colúmbia Britânica e Novo México.",
            sourceAttribution = "USGS"
        ),
        GlobalLandform(
            id = "sierra_madre",
            name = "Sierra Madre (Ocidental e Oriental)",
            category = LandformCategory.MOUNTAIN_RANGE,
            countryIds = setOf("MEX", "GTM"),
            lon1 = -108f, lat1 = 30f, lon2 = -96f, lat2 = 16f, widthDeg = 4.6f,
            maxElevationMeters = 5636, highestPeakName = "Pico de Orizaba",
            orientation = "Noroeste–Sudeste",
            continuityNote = "Borda o Planalto Mexicano e converge com o Eixo Neovulcânico Transversal.",
            sourceAttribution = "INEGI / USGS"
        ),
        GlobalLandform(
            id = "great_plains",
            name = "Grandes Planícies",
            category = LandformCategory.PLAIN_BASIN,
            countryIds = setOf("CAN", "USA", "MEX"),
            lon1 = -108f, lat1 = 52f, lon2 = -97f, lat2 = 29f, widthDeg = 8.0f,
            maxElevationMeters = 1600, highestPeakName = null,
            orientation = "Norte–Sul",
            continuityNote = "Rampa sedimentar suave entre as Rochosas e o vale do Mississippi.",
            sourceAttribution = "USGS"
        ),
        GlobalLandform(
            id = "appalachians",
            name = "Montes Apalaches",
            category = LandformCategory.MOUNTAIN_RANGE,
            countryIds = setOf("USA", "CAN"),
            lon1 = -84f, lat1 = 34f, lon2 = -64f, lat2 = 48f, widthDeg = 3.8f,
            maxElevationMeters = 2037, highestPeakName = "Monte Mitchell",
            orientation = "Sudoeste–Nordeste",
            continuityNote = "Cadeia antiga e erodida que acompanha a vertente atlântica norte-americana.",
            sourceAttribution = "USGS"
        ),
        // Europe & Eurasia
        GlobalLandform(
            id = "alps",
            name = "Alpes",
            category = LandformCategory.MOUNTAIN_RANGE,
            countryIds = setOf("FRA", "CHE", "ITA", "AUT", "DEU", "SVN"),
            lon1 = 6f, lat1 = 45.2f, lon2 = 15.5f, lat2 = 47.0f, widthDeg = 2.6f,
            maxElevationMeters = 4808, highestPeakName = "Mont Blanc",
            orientation = "Arco Oeste–Leste",
            continuityNote = "Arco alpino contínuo entre o sudeste francês, Suíça, norte italiano e Áustria.",
            sourceAttribution = "Copernicus / SRTM"
        ),
        GlobalLandform(
            id = "pyrenees",
            name = "Pireneus",
            category = LandformCategory.MOUNTAIN_RANGE,
            countryIds = setOf("ESP", "FRA"),
            lon1 = -2f, lat1 = 43f, lon2 = 3.2f, lat2 = 42.4f, widthDeg = 1.8f,
            maxElevationMeters = 3404, highestPeakName = "Pico Aneto",
            orientation = "Oeste–Leste",
            continuityNote = "Barreira natural entre a Península Ibérica e a planície francesa.",
            sourceAttribution = "Copernicus / SRTM"
        ),
        GlobalLandform(
            id = "north_european_plain",
            name = "Planície Norte-Europeia e Leste-Europeia",
            category = LandformCategory.PLAIN_BASIN,
            countryIds = setOf("FRA", "BEL", "NLD", "DEU", "DNK", "POL", "LTU", "LVA", "EST", "BLR", "UKR", "RUS"),
            lon1 = 2f, lat1 = 52f, lon2 = 48f, lat2 = 55f, widthDeg = 8.5f,
            maxElevationMeters = 340, highestPeakName = null,
            orientation = "Oeste–Leste",
            continuityNote = "Extensa faixa de terras baixas sedimentares e glaciais dos Países Baixos aos Urais.",
            sourceAttribution = "ETOPO"
        ),
        GlobalLandform(
            id = "scandinavian_mts",
            name = "Alpes Escandinavos",
            category = LandformCategory.MOUNTAIN_RANGE,
            countryIds = setOf("NOR", "SWE", "FIN"),
            lon1 = 6.5f, lat1 = 60f, lon2 = 19f, lat2 = 69f, widthDeg = 3.5f,
            maxElevationMeters = 2469, highestPeakName = "Galdhøpiggen",
            orientation = "Sudoeste–Nordeste",
            continuityNote = "Escarpas costeiras recortadas por fiordes na Noruega e declive suave para a Suécia.",
            sourceAttribution = "Copernicus / SRTM"
        ),
        GlobalLandform(
            id = "urals",
            name = "Montes Urais",
            category = LandformCategory.MOUNTAIN_RANGE,
            countryIds = setOf("RUS", "KAZ"),
            lon1 = 58.5f, lat1 = 51f, lon2 = 65f, lat2 = 67.5f, widthDeg = 3.2f,
            maxElevationMeters = 1895, highestPeakName = "Monte Narodnaya",
            orientation = "Norte–Sul",
            continuityNote = "Divisor fisiográfico clássico entre a Planície Russa e a Planície da Sibéria Ocidental.",
            sourceAttribution = "ETOPO / SRTM"
        ),
        GlobalLandform(
            id = "caucasus",
            name = "Cordilheira do Cáucaso",
            category = LandformCategory.MOUNTAIN_RANGE,
            countryIds = setOf("RUS", "GEO", "AZE", "ARM"),
            lon1 = 39f, lat1 = 43.5f, lon2 = 48.5f, lat2 = 40.5f, widthDeg = 2.6f,
            maxElevationMeters = 5642, highestPeakName = "Monte Elbrus",
            orientation = "Noroeste–Sudeste",
            continuityNote = "Elevado dobramento alpino entre o Mar Negro e o Mar Cáspio.",
            sourceAttribution = "SRTM"
        ),
        GlobalLandform(
            id = "central_siberian_plateau",
            name = "Planalto da Sibéria Central e Montes Putorana",
            category = LandformCategory.PLATEAU_SHIELD,
            countryIds = setOf("RUS"),
            lon1 = 92f, lat1 = 68f, lon2 = 114f, lat2 = 62f, widthDeg = 9.5f,
            maxElevationMeters = 1701, highestPeakName = "Monte Kamen (Putorana)",
            orientation = "Planalto tabular entre Ienissei e Lena",
            continuityNote = "Vasto escudo elevado em basaltos e chapadas boreais contrastando com a Planície da Sibéria Ocidental.",
            sourceAttribution = "ETOPO / SRTM"
        ),
        GlobalLandform(
            id = "altai_sayan",
            name = "Montes Altai e Sayan",
            category = LandformCategory.MOUNTAIN_RANGE,
            countryIds = setOf("RUS", "MNG", "KAZ", "CHN"),
            lon1 = 82.5f, lat1 = 49.5f, lon2 = 103.5f, lat2 = 52.5f, widthDeg = 4.2f,
            maxElevationMeters = 4506, highestPeakName = "Monte Belukha",
            orientation = "Oeste–Leste (Sibéria Meridional)",
            continuityNote = "Cadeia alpina fronteiriça contínua com a Mongólia e entorno do Lago Baikal.",
            sourceAttribution = "USGS / SRTM"
        ),
        GlobalLandform(
            id = "verkhoyansk_chersky_kamchatka",
            name = "Cadeias Verkhoyansk, Chersky, Stanovoy e Kamchatka",
            category = LandformCategory.MOUNTAIN_RANGE,
            countryIds = setOf("RUS"),
            lon1 = 127f, lat1 = 68f, lon2 = 160f, lat2 = 55f, widthDeg = 6.5f,
            maxElevationMeters = 4750, highestPeakName = "Klyuchevskaya Sopka (Kamchatka)",
            orientation = "Arcos do Nordeste Siberiano e Pacífico",
            continuityNote = "Extenso complexo de cordilheiras dobradas a leste do rio Lena culminando no arco vulcânico de Kamchatka.",
            sourceAttribution = "USGS / SRTM"
        ),
        GlobalLandform(
            id = "central_siberian_plateau",
            name = "Planalto da Sibéria Central e Montes Putorana",
            category = LandformCategory.PLATEAU_SHIELD,
            countryIds = setOf("RUS"),
            lon1 = 92f, lat1 = 68f, lon2 = 114f, lat2 = 62f, widthDeg = 9.5f,
            maxElevationMeters = 1701, highestPeakName = "Monte Kamen (Putorana)",
            orientation = "Planalto tabular entre Ienissei e Lena",
            continuityNote = "Vasto escudo elevado em basaltos e chapadas boreais contrastando com a Planície da Sibéria Ocidental.",
            sourceAttribution = "ETOPO / SRTM"
        ),
        GlobalLandform(
            id = "altai_sayan",
            name = "Montes Altai e Sayan",
            category = LandformCategory.MOUNTAIN_RANGE,
            countryIds = setOf("RUS", "MNG", "KAZ", "CHN"),
            lon1 = 82.5f, lat1 = 49.5f, lon2 = 103.5f, lat2 = 52.5f, widthDeg = 4.2f,
            maxElevationMeters = 4506, highestPeakName = "Monte Belukha",
            orientation = "Oeste–Leste (Sibéria Meridional)",
            continuityNote = "Cadeia alpina fronteiriça contínua com a Mongólia e entorno do Lago Baikal.",
            sourceAttribution = "USGS / SRTM"
        ),
        GlobalLandform(
            id = "verkhoyansk_chersky_kamchatka",
            name = "Cadeias Verkhoyansk, Chersky, Stanovoy e Kamchatka",
            category = LandformCategory.MOUNTAIN_RANGE,
            countryIds = setOf("RUS"),
            lon1 = 127f, lat1 = 68f, lon2 = 160f, lat2 = 55f, widthDeg = 6.5f,
            maxElevationMeters = 4750, highestPeakName = "Klyuchevskaya Sopka (Kamchatka)",
            orientation = "Arcos do Nordeste Siberiano e Pacífico",
            continuityNote = "Extenso complexo de cordilheiras dobradas a leste do rio Lena culminando no arco vulcânico de Kamchatka.",
            sourceAttribution = "USGS / SRTM"
        ),
        GlobalLandform(
            id = "caspian_depression",
            name = "Depressão do Cáspio",
            category = LandformCategory.DEPRESSION,
            countryIds = setOf("RUS", "KAZ"),
            lon1 = 46f, lat1 = 46.5f, lon2 = 53f, lat2 = 47f, widthDeg = 4.2f,
            maxElevationMeters = -28, highestPeakName = null,
            orientation = "Borda Norte do Cáspio",
            continuityNote = "Planície endorreica abaixo do nível médio do mar na foz do Volga e Ural.",
            sourceAttribution = "ETOPO"
        ),
        GlobalLandform(
            id = "anatolian_zagros",
            name = "Planalto da Anatólia e Montes Zagros",
            category = LandformCategory.PLATEAU_SHIELD,
            countryIds = setOf("TUR", "IRN", "IRQ", "ARM"),
            lon1 = 29f, lat1 = 39f, lon2 = 55f, lat2 = 28f, widthDeg = 4.5f,
            maxElevationMeters = 5610, highestPeakName = "Monte Damavand (Elburz/Irã)",
            orientation = "Noroeste–Sudeste",
            continuityNote = "Cinturão montanhoso contínuo da Anatólia oriental ao planalto iraniano.",
            sourceAttribution = "SRTM"
        ),
        GlobalLandform(
            id = "dead_sea_rift",
            name = "Depressão do Mar Morto / Vale do Jordão",
            category = LandformCategory.DEPRESSION,
            countryIds = setOf("ISR", "JOR", "PSE"),
            lon1 = 35.4f, lat1 = 32.8f, lon2 = 35.5f, lat2 = 30.8f, widthDeg = 1.2f,
            maxElevationMeters = -430, highestPeakName = null,
            orientation = "Norte–Sul (rifte)",
            continuityNote = "Ponto emerso mais baixo da superfície terrestre, integrado ao sistema do Rifte Afro-Árabe.",
            sourceAttribution = "USGS / SRTM"
        ),
        // Asia & Oceania
        GlobalLandform(
            id = "himalayas_tibet",
            name = "Himalaia, Caracórum e Planalto do Tibete",
            category = LandformCategory.MOUNTAIN_RANGE,
            countryIds = setOf("CHN", "IND", "NPL", "BTN", "PAK", "AFG", "TJK"),
            lon1 = 72f, lat1 = 35.5f, lon2 = 98f, lat2 = 29f, widthDeg = 6.5f,
            maxElevationMeters = 8848, highestPeakName = "Monte Everest",
            orientation = "Arco Noroeste–Sudeste",
            continuityNote = "Maior sistema orogênico ativo da Terra, unindo o arco himalaio ao platô tibetano (>4.500 m).",
            sourceAttribution = "USGS / SRTM"
        ),
        GlobalLandform(
            id = "indo_gangetic",
            name = "Planície Indo-Gangética",
            category = LandformCategory.PLAIN_BASIN,
            countryIds = setOf("IND", "PAK", "BGD", "NPL"),
            lon1 = 70f, lat1 = 29f, lon2 = 90f, lat2 = 23f, widthDeg = 4.5f,
            maxElevationMeters = 300, highestPeakName = null,
            orientation = "Oeste–Leste",
            continuityNote = "Vasta bacia aluvial fértil ao sul do Himalaia, encerrando no delta Ganges-Brahmaputra.",
            sourceAttribution = "ETOPO / SRTM"
        ),
        GlobalLandform(
            id = "japanese_volcanic_arc",
            name = "Arco Vulcânico e Alpes Japoneses",
            category = LandformCategory.VOLCANIC_ARC,
            countryIds = setOf("JPN"),
            lon1 = 131f, lat1 = 32f, lon2 = 144f, lat2 = 43f, widthDeg = 2.4f,
            maxElevationMeters = 3776, highestPeakName = "Monte Fuji",
            orientation = "Sudoeste–Nordeste",
            continuityNote = "Arquipélago montanhoso do Círculo de Fogo com planícies costeiras estreitas (Kanto, Kansai).",
            sourceAttribution = "GSI / SRTM"
        ),
        GlobalLandform(
            id = "indonesian_arc",
            name = "Arco Vulcânico da Sonda e Terras Altas da Nova Guiné",
            category = LandformCategory.VOLCANIC_ARC,
            countryIds = setOf("IDN", "PNG", "TLS"),
            lon1 = 96f, lat1 = 4f, lon2 = 146f, lat2 = -7.5f, widthDeg = 3.2f,
            maxElevationMeters = 4884, highestPeakName = "Puncak Jaya",
            orientation = "Oeste–Leste",
            continuityNote = "Cadeia vulcânica insular em Sumatra/Java até a cordilheira central de Papua.",
            sourceAttribution = "SRTM"
        ),
        GlobalLandform(
            id = "great_dividing_range",
            name = "Cordilheira Australiana (Great Dividing Range)",
            category = LandformCategory.MOUNTAIN_RANGE,
            countryIds = setOf("AUS"),
            lon1 = 145f, lat1 = -17f, lon2 = 147f, lat2 = -37.5f, widthDeg = 3.4f,
            maxElevationMeters = 2228, highestPeakName = "Monte Kosciuszko",
            orientation = "Norte–Sul (costa leste)",
            continuityNote = "Escarpas orientais separando a faixa costeira úmida do Outback e Bacia Murray-Darling.",
            sourceAttribution = "Geoscience Australia / SRTM"
        ),
        GlobalLandform(
            id = "southern_alps_nz",
            name = "Alpes do Sul (Nova Zelândia)",
            category = LandformCategory.MOUNTAIN_RANGE,
            countryIds = setOf("NZL"),
            lon1 = 172.5f, lat1 = -41.5f, lon2 = 167.5f, lat2 = -45.5f, widthDeg = 2.1f,
            maxElevationMeters = 3724, highestPeakName = "Aoraki / Monte Cook",
            orientation = "Nordeste–Sudoeste",
            continuityNote = "Cordilheira alpina glacial ao longo da Ilha Sul complementada pelo platô vulcânico da Ilha Norte.",
            sourceAttribution = "LINZ / SRTM"
        ),
        // Africa
        GlobalLandform(
            id = "atlas_mountains",
            name = "Cordilheira do Atlas",
            category = LandformCategory.MOUNTAIN_RANGE,
            countryIds = setOf("MAR", "DZA", "TUN"),
            lon1 = -9f, lat1 = 31f, lon2 = 9f, lat2 = 36.5f, widthDeg = 2.8f,
            maxElevationMeters = 4167, highestPeakName = "Jbel Toubkal",
            orientation = "Sudoeste–Nordeste",
            continuityNote = "Sistema montanhoso do Magrebe separando o Mediterrâneo e o Atlântico do Saara.",
            sourceAttribution = "SRTM"
        ),
        GlobalLandform(
            id = "ethiopian_east_african_rift",
            name = "Planalto Etíope e Grande Vale do Rifte",
            category = LandformCategory.PLATEAU_SHIELD,
            countryIds = setOf("ETH", "ERI", "KEN", "TZA", "UGA", "RWA", "BDI", "MWI", "MOZ"),
            lon1 = 38.5f, lat1 = 14f, lon2 = 35f, lat2 = -13f, widthDeg = 4.6f,
            maxElevationMeters = 5895, highestPeakName = "Monte Kilimanjaro",
            orientation = "Norte–Sul",
            continuityNote = "Planalto vulcânico elevado cortado por fossas tectônicas, grandes lagos e vulcões isolados.",
            sourceAttribution = "USGS / SRTM"
        ),
        GlobalLandform(
            id = "congo_basin",
            name = "Bacia do Congo",
            category = LandformCategory.PLAIN_BASIN,
            countryIds = setOf("COD", "COG", "CAF", "CMR", "GAB", "AGO"),
            lon1 = 15f, lat1 = 1f, lon2 = 26f, lat2 = -3f, widthDeg = 7.5f,
            maxElevationMeters = 500, highestPeakName = null,
            orientation = "Depressão central equatorial",
            continuityNote = "Vasta bacia sedimentar florestada cercada por bordas cristalinas e o Rifte Albertino a leste.",
            sourceAttribution = "ETOPO / SRTM"
        ),
        GlobalLandform(
            id = "drakensberg_escarpment",
            name = "Grande Escarpa e Montes Drakensberg",
            category = LandformCategory.PLATEAU_SHIELD,
            countryIds = setOf("ZAF", "LSO", "SWZ", "NAM"),
            lon1 = 29.5f, lat1 = -24f, lon2 = 26.5f, lat2 = -32f, widthDeg = 3.6f,
            maxElevationMeters = 3482, highestPeakName = "Thabana Ntlenyana",
            orientation = "Arco sul-africano",
            continuityNote = "Borda abrupta que sustenta o planalto interior (Highveld) sobre a estreita planície costeira.",
            sourceAttribution = "SRTM"
        ),
        // Polar Regions
        GlobalLandform(
            id = "greenland_ice_sheet",
            name = "Manto de Gelo da Groenlândia",
            category = LandformCategory.GLACIAL_POLAR,
            countryIds = setOf("GRL"),
            lon1 = -44f, lat1 = 63f, lon2 = -38f, lat2 = 79f, widthDeg = 10f,
            maxElevationMeters = 3694, highestPeakName = "Gunnbjørn Fjeld",
            orientation = "Domo glacial central N–S",
            continuityNote = "Calota glacial interior cercada por montanhas costeiras e fiordes profundos.",
            sourceAttribution = "BedMachine / ETOPO"
        ),
        GlobalLandform(
            id = "transantarctic_dome",
            name = "Montes Transantárticos e Domo Oriental da Antártida",
            category = LandformCategory.GLACIAL_POLAR,
            countryIds = setOf("ATA"),
            lon1 = -62f, lat1 = -68f, lon2 = 160f, lat2 = -78f, widthDeg = 12f,
            maxElevationMeters = 4892, highestPeakName = "Maciço Vinson",
            orientation = "Arco transcontinental + domo polar",
            continuityNote = "Maior planalto glacial da Terra (~2.300 m médios), dividido pelos Montes Transantárticos e plataformas Ross/Ronne.",
            sourceAttribution = "BedMachine Antarctica / ETOPO"
        )
    )

    val CURATED_COUNTRIES: Map<String, CuratedCountrySpec> = mapOf(
        "BRA" to CuratedCountrySpec(
            minM = 0, meanM = 320, maxM = 2995, highestPointLabel = "Pico da Neblina (2.995 m)",
            subregions = listOf(
                PhysicalSubregion("Planície Amazônica", "Norte", LandformCategory.PLAIN_BASIN, "0–200 m", "Vasta bacia sedimentar fluvial de baixíssima declividade.", "Verde equatorial contínuo com drenagem ampla."),
                PhysicalSubregion("Planalto das Guianas", "Extremo Norte", LandformCategory.PLATEAU_SHIELD, "500–2995 m", "Escudo cristalino com serras e tepuis fronteiriços.", "Relevo escarpado junto à fronteira com Venezuela e Guiana."),
                PhysicalSubregion("Planalto Central e Serras Atlânticas", "Centro-Oeste, Sudeste e Sul", LandformCategory.PLATEAU_SHIELD, "500–2891 m", "Chapadas do Cerrado, Serra do Mar, Mantiqueira e Espinhaço.", "Relevo ondulado e escarpas iluminadas no leste/sudeste."),
                PhysicalSubregion("Planície do Pantanal e Costeira", "Oeste e Litoral", LandformCategory.COASTAL_DELTA, "0–200 m", "Depressão alagável do Pantanal e restingas litorâneas.", "Faixas baixas costeiras e depressão sul-mato-grossense.")
            ),
            note = "Combina grandes bacias sedimentares (Amazônia, Pantanal) com escudos cristalinos antigos e escarpas atlânticas."
        ),
        "USA" to CuratedCountrySpec(
            minM = -86, meanM = 760, maxM = 6190, highestPointLabel = "Denali (6.190 m)",
            subregions = listOf(
                PhysicalSubregion("Cordilheira Ocidental e Rochosas", "Oeste e Alasca", LandformCategory.MOUNTAIN_RANGE, "1000–6190 m", "Rochosas, Serra Nevada, Cascatas e Cordilheira do Alasca.", "Faixa montanhosa contínua com neves em altitude."),
                PhysicalSubregion("Grandes Planícies e Bacia do Mississippi", "Centro", LandformCategory.PLAIN_BASIN, "0–1200 m", "Extensas planícies interiores entre o Golfo do México e os Grandes Lagos.", "Gradiente suave de terras baixas para oeste."),
                PhysicalSubregion("Montes Apalaches e Planície Atlântica", "Leste", LandformCategory.MOUNTAIN_RANGE, "0–2037 m", "Cadeia antiga desgastada e faixa costeira atlântica.", "Cristas moderadas paralelas ao litoral leste.")
            ),
            note = "Inclui contraste extremo entre o Vale da Morte (-86 m) e o Denali (6.190 m) no Alasca."
        ),
        "CHN" to CuratedCountrySpec(
            minM = -154, meanM = 1840, maxM = 8848, highestPointLabel = "Monte Everest (8.848 m)",
            subregions = listOf(
                PhysicalSubregion("Planalto do Tibete e Himalaia", "Sudoeste", LandformCategory.MOUNTAIN_RANGE, "> 3000 m", "Degrau superior acima de 4.000 m cercado por Himalaia e Kunlun.", "Grande massa alpina e glacial no sudoeste."),
                PhysicalSubregion("Bacias Interiores e Planaltos", "Noroeste e Centro", LandformCategory.DEPRESSION, "-154–2000 m", "Bacia de Tarim, Depressão de Turpan e Planalto de Loess.", "Faixas áridas entre cadeias de Tian Shan e Altai."),
                PhysicalSubregion("Planícies do Norte e Delta do Yangtze", "Leste", LandformCategory.PLAIN_BASIN, "0–200 m", "Terras baixas aluviais densamente povoadas voltadas ao Pacífico.", "Planícies férteis costeiras a leste.")
            ),
            note = "Organizada classicamente em três grandes degraus topográficos descendo de oeste para leste."
        ),
        "IND" to CuratedCountrySpec(
            minM = -2, meanM = 620, maxM = 8586, highestPointLabel = "Kangchenjunga (8.586 m)",
            subregions = listOf(
                PhysicalSubregion("Arco do Himalaia", "Norte", LandformCategory.MOUNTAIN_RANGE, "> 3000 m", "Muralha alpina jovem na fronteira setentrional.", "Cristas de altíssima elevação com neve permanente."),
                PhysicalSubregion("Planície Indo-Gangética", "Centro-Norte", LandformCategory.PLAIN_BASIN, "0–200 m", "Ampla planície aluvial dos rios Ganges e Brahmaputra.", "Corredor verde contínuo abaixo do Himalaia."),
                PhysicalSubregion("Planalto do Decão e Gates", "Centro e Sul", LandformCategory.PLATEAU_SHIELD, "300–2695 m", "Escudo peninsular emoldurado pelos Gates Ocidentais e Orientais.", "Planalto triangular com escarpa ocidental marcada.")
            ),
            note = "Transição abrupta entre o arco himalaio, a planície aluvial e o escudo cristalino do Decão."
        ),
        "RUS" to CuratedCountrySpec(
            minM = -28, meanM = 600, maxM = 5642, highestPointLabel = "Monte Elbrus (5.642 m)",
            subregions = listOf(
                PhysicalSubregion("Planície Europeia e Sibéria Ocidental", "Oeste e Centro-Oeste", LandformCategory.PLAIN_BASIN, "-28–300 m", "Vastas planícies sedimentares e depressão do Cáspio, separadas pela espinha Norte–Sul dos Montes Urais.", "Terras baixas verde-oliva/musgo contrastando com os Urais."),
                PhysicalSubregion("Planalto da Sibéria Central e Putorana", "Centro-Norte", LandformCategory.PLATEAU_SHIELD, "500–1701 m", "Imenso platô elevado entalhado entre os rios Ienissei e Lena.", "Bloco elevado em tons oliva-amarronzados com forte relevo tabular."),
                PhysicalSubregion("Montes Altai, Sayan e Transbaikal", "Sul da Sibéria", LandformCategory.MOUNTAIN_RANGE, "1000–4506 m", "Cordilheiras meridionais alpinas cercando a depressão do Lago Baikal.", "Cristas acentuadas com neve em altitude na fronteira sul."),
                PhysicalSubregion("Verkhoyansk, Chersky, Stanovoy e Kamchatka", "Nordeste e Extremo Oriente", LandformCategory.VOLCANIC_ARC, "1000–4750 m", "Cinturões montanhosos do extremo nordeste siberiano e arco vulcânico ativo de Kamchatka.", "Relevo rugoso contínuo até o Pacífico e ilhas árticas (Novaya Zemlya).")
            ),
            note = "Extensão transcontinental completa: planícies ocidentais, Urais, Planalto da Sibéria Central, Cáucaso, Altai/Sayan e cordilheiras orientais."
        ),
        "ARG" to CuratedCountrySpec(
            minM = -105, meanM = 595, maxM = 6961, highestPointLabel = "Aconcágua (6.961 m)",
            subregions = listOf(
                PhysicalSubregion("Andes Argentinos", "Oeste", LandformCategory.MOUNTAIN_RANGE, "2000–6961 m", "Cordilheira alta e árida ao norte até picos glaciais austrais.", "Parede montanhosa contínua na fronteira com o Chile."),
                PhysicalSubregion("Pampa e Chaco", "Centro-Leste e Norte", LandformCategory.PLAIN_BASIN, "0–200 m", "Imensa planície fértil da bacia do Prata.", "Terras baixas abertas voltadas ao Atlântico."),
                PhysicalSubregion("Mesetas Patagônicas", "Sul", LandformCategory.PLATEAU_SHIELD, "200–1000 m", "Patamares escalonados áridos descendo dos Andes ao mar.", "Textura estépica com depressões fechadas (Laguna del Carbón).")
            ),
            note = "Abriga tanto o ponto mais alto das Américas (Aconcágua) quanto o ponto mais baixo do hemisfério sul (-105 m)."
        ),
        "CHL" to CuratedCountrySpec(
            minM = 0, meanM = 1871, maxM = 6893, highestPointLabel = "Ojos del Salado (6.893 m)",
            subregions = listOf(
                PhysicalSubregion("Cordilheira dos Andes", "Leste", LandformCategory.MOUNTAIN_RANGE, "> 3000 m", "Espinha dorsal vulcânica e alpina ao longo de todo o país.", "Faixa vertical contínua com forte sombreamento."),
                PhysicalSubregion("Depressão Intermediária e Atacama", "Centro e Norte", LandformCategory.PLATEAU_SHIELD, "500–2500 m", "Deserto hiperárido ao norte e vales férteis no centro.", "Contraste seco no norte e vales estreitos centrais."),
                PhysicalSubregion("Fiordes e Arquipélagos Austrais", "Sul", LandformCategory.GLACIAL_POLAR, "0–2500 m", "Litoral recortado por geleiras e campos de gelo patagônicos.", "Costa fragmentada de alta latitude.")
            ),
            note = "Relevo marcadamente longitudinal comprimido entre a fossa do Pacífico e os Andes."
        ),
        "PER" to CuratedCountrySpec(
            minM = -34, meanM = 1555, maxM = 6768, highestPointLabel = "Huascarán (6.768 m)",
            subregions = listOf(
                PhysicalSubregion("Costa Desértica Pacífica", "Oeste", LandformCategory.PLAIN_BASIN, "0–200 m", "Faixa litorânea estreita e árida cortada por oásis fluviais.", "Margem clara ao longo do Pacífico."),
                PhysicalSubregion("Sierra Andina e Altiplano", "Centro", LandformCategory.MOUNTAIN_RANGE, "> 3000 m", "Cordilheiras Branca e Negra e entorno do Lago Titicaca.", "Cadeia central proeminente e de elevada altitude."),
                PhysicalSubregion("Selva Amazônica", "Leste", LandformCategory.PLAIN_BASIN, "100–500 m", "Contrafortes orientais descendo para a planície amazônica.", "Verde florestal denso no interior leste.")
            ),
            note = "Três grandes domínios físicos clássicos: Costa, Sierra e Selva."
        ),
        "COL" to CuratedCountrySpec(
            minM = 0, meanM = 593, maxM = 5700, highestPointLabel = "Sierra Nevada de Santa Marta (~5.700 m)",
            subregions = listOf(
                PhysicalSubregion("Três Cordilheiras Andinas", "Centro-Oeste", LandformCategory.MOUNTAIN_RANGE, "1000–5400 m", "Ramos Ocidental, Central e Oriental separados por vales profundos.", "Feixe montanhoso ramificado no oeste."),
                PhysicalSubregion("Llanos e Amazônia Colombiana", "Leste e Sudeste", LandformCategory.PLAIN_BASIN, "100–350 m", "Planícies sedimentares do Orinoco e Amazônia.", "Terras baixas abertas no leste."),
                PhysicalSubregion("Planícies do Caribe e Pacífico", "Norte e Litoral Oeste", LandformCategory.COASTAL_DELTA, "0–200 m", "Deltas do Magdalena e maciço costeiro de Santa Marta.", "Litoral duplo caribenho e pacífico.")
            ),
            note = "Bifurcação tripla dos Andes setentrionais combinada a planícies orientais extensas."
        ),
        "MEX" to CuratedCountrySpec(
            minM = -10, meanM = 1111, maxM = 5636, highestPointLabel = "Pico de Orizaba (5.636 m)",
            subregions = listOf(
                PhysicalSubregion("Planalto Mexicano e Sierras Madres", "Centro e Norte", LandformCategory.PLATEAU_SHIELD, "1000–2500 m", "Altiplano árido a temperado ladeado pelas Sierras Madres.", "Corredor elevado central entre duas cadeias."),
                PhysicalSubregion("Eixo Neovulcânico Transversal", "Centro-Sul", LandformCategory.VOLCANIC_ARC, "2000–5636 m", "Cinturão vulcânico ativo de costa a costa.", "Picos vulcânicos elevados no centro-sul."),
                PhysicalSubregion("Península de Yucatán e Planícies do Golfo", "Leste e Sudeste", LandformCategory.PLAIN_BASIN, "0–200 m", "Plataforma cárstica baixa e planícies litorâneas.", "Terras baixas planas no golfo e Caribe.")
            ),
            note = "Forte predominância de planaltos elevados e cadeias vulcânicas ativas."
        ),
        "CAN" to CuratedCountrySpec(
            minM = 0, meanM = 487, maxM = 5959, highestPointLabel = "Monte Logan (5.959 m)",
            subregions = listOf(
                PhysicalSubregion("Escudo Canadense", "Centro e Nordeste", LandformCategory.PLATEAU_SHIELD, "200–500 m", "Rochas pré-cambrianas esculpidas por glaciações e milhares de lagos.", "Relevo moderado e drenagem glacial extensa."),
                PhysicalSubregion("Cordilheira Ocidental", "Oeste e Yukon", LandformCategory.MOUNTAIN_RANGE, "1000–5959 m", "Rochosas Canadenses, Montanhas Costeiras e Santo Elias.", "Faixa alpina marcante junto ao Pacífico."),
                PhysicalSubregion("Pradarias e Arquipélago Ártico", "Centro-Oeste e Norte", LandformCategory.PLAIN_BASIN, "0–1000 m", "Planícies interiores e ilhas árticas glaciais.", "Transição de pradarias para tundra e gelo polar.")
            ),
            note = "Relevo profundamente modelado pelas glaciações quaternárias."
        ),
        "FRA" to CuratedCountrySpec(
            minM = -2, meanM = 375, maxM = 4808, highestPointLabel = "Mont Blanc (4.808 m)",
            subregions = listOf(
                PhysicalSubregion("Bacia de Paris e Planície Atlântica", "Norte e Oeste", LandformCategory.PLAIN_BASIN, "0–200 m", "Terras baixas sedimentares ligadas à Planície Norte-Europeia.", "Planícies suaves do Canal da Mancha à Aquitânia."),
                PhysicalSubregion("Maciço Central", "Centro-Sul", LandformCategory.PLATEAU_SHIELD, "500–1885 m", "Planalto cristalino e cones vulcânicos extintos.", "Relevo médio no interior centro-sul."),
                PhysicalSubregion("Alpes e Pireneus", "Sudeste e Sudoeste", LandformCategory.MOUNTAIN_RANGE, "1500–4808 m", "Cadeias alpinas jovens nas fronteiras italiana, suíça e espanhola.", "Cristas altas no sudeste e sul.")
            ),
            note = "Equilíbrio entre grandes bacias sedimentares, maciços antigos e cadeias alpinas."
        ),
        "DEU" to CuratedCountrySpec(
            minM = -4, meanM = 263, maxM = 2962, highestPointLabel = "Zugspitze (2.962 m)",
            subregions = listOf(
                PhysicalSubregion("Planície Norte-Alemã", "Norte", LandformCategory.PLAIN_BASIN, "0–200 m", "Terras baixas glaciais voltadas ao Mar do Norte e Báltico.", "Faixa baixa contínua ao norte."),
                PhysicalSubregion("Terras Altas Centrais (Mittelgebirge)", "Centro", LandformCategory.PLATEAU_SHIELD, "300–1493 m", "Floresta Negra, Harz e maciços hercinianos.", "Colinas e planaltos intermediários."),
                PhysicalSubregion("Alpes Bávaros", "Extremo Sul", LandformCategory.MOUNTAIN_RANGE, "1000–2962 m", "Borda setentrional dos Alpes na fronteira austríaca.", "Elevação acentuada apenas no limite sul.")
            ),
            note = "Gradiente topográfico claro crescendo de norte para sul."
        ),
        "ITA" to CuratedCountrySpec(
            minM = -3, meanM = 538, maxM = 4808, highestPointLabel = "Mont Blanc / Monte Bianco (4.808 m)",
            subregions = listOf(
                PhysicalSubregion("Arco Alpino Italiano", "Norte", LandformCategory.MOUNTAIN_RANGE, "1500–4808 m", "Vertente meridional dos Alpes com vales glaciais.", "Barreira alpina contínua ao norte."),
                PhysicalSubregion("Planície do Pó", "Norte-Centro", LandformCategory.PLAIN_BASIN, "0–200 m", "Ampla bacia aluvial entre os Alpes e os Apeninos.", "Planície fértil abrindo ao Adriático."),
                PhysicalSubregion("Apeninos e Arcos Vulcânicos", "Centro e Sul", LandformCategory.MOUNTAIN_RANGE, "500–2912 m", "Dorsal peninsular com vulcões ativos (Etna, Vesúvio).", "Espinha dorsal alongada por toda a península.")
            ),
            note = "Predominantemente montanhosa e colinosa, com a Planície do Pó como principal planície."
        ),
        "ESP" to CuratedCountrySpec(
            minM = 0, meanM = 660, maxM = 3715, highestPointLabel = "Teide (3.715 m, Canárias) / Mulhacén (3.479 m)",
            subregions = listOf(
                PhysicalSubregion("Meseta Central", "Interior", LandformCategory.PLATEAU_SHIELD, "500–1000 m", "Planalto elevado cortado pelo Sistema Central.", "Núcleo planáltico elevado no interior ibérico."),
                PhysicalSubregion("Pireneus, Cantábrica e Sistemas Béticos", "Norte e Sul", LandformCategory.MOUNTAIN_RANGE, "1500–3479 m", "Cordilheiras periféricas cercando a Meseta.", "Anéis montanhosos marcantes ao norte e sudeste."),
                PhysicalSubregion("Depressões do Ebro e Guadalquivir", "Nordeste e Sudoeste", LandformCategory.PLAIN_BASIN, "0–300 m", "Vales sedimentares abrindo ao Mediterrâneo e Atlântico.", "Corredores baixos contrastando com as serras.")
            ),
            note = "Um dos países de maior altitude média da Europa devido à extensão da Meseta Central."
        ),
        "CHE" to CuratedCountrySpec(
            minM = 193, meanM = 1350, maxM = 4634, highestPointLabel = "Pico Dufour (4.634 m)",
            subregions = listOf(
                PhysicalSubregion("Alpes Suíços", "Centro e Sul", LandformCategory.MOUNTAIN_RANGE, "> 2000 m", "Núcleo alpino com glaciares, passos e picos acima de 4.000 m.", "Forte relevo alpino e neve de altitude."),
                PhysicalSubregion("Planalto Suíço (Mittelland)", "Centro-Norte", LandformCategory.PLATEAU_SHIELD, "400–800 m", "Corredor colinoso entre o Lago de Genebra e Constança.", "Faixa intermediária entre Alpes e Jura."),
                PhysicalSubregion("Montanhas do Jura", "Noroeste", LandformCategory.MOUNTAIN_RANGE, "800–1679 m", "Cadeia calcária dobrada na fronteira francesa.", "Cristas suaves no noroeste.")
            ),
            note = "País interior sem litoral dominado pelo sistema alpino."
        ),
        "NOR" to CuratedCountrySpec(
            minM = 0, meanM = 460, maxM = 2469, highestPointLabel = "Galdhøpiggen (2.469 m)",
            subregions = listOf(
                PhysicalSubregion("Alpes Escandinavos e Fiordes", "Oeste e Norte", LandformCategory.MOUNTAIN_RANGE, "500–2469 m", "Platôs altos (vidda) profundamente entalhados por fiordes glaciais.", "Costa atlântica escarpada e serrilhada."),
                PhysicalSubregion("Vales Orientais (Østlandet)", "Sudeste", LandformCategory.PLATEAU_SHIELD, "0–500 m", "Vertente menos abrupta descendo ao fiorde de Oslo.", "Transição gradual rumo à Suécia.")
            ),
            note = "Forte assinatura glacial em fiordes, geleiras de planalto e ilhas costeiras."
        ),
        "TUR" to CuratedCountrySpec(
            minM = 0, meanM = 1132, maxM = 5137, highestPointLabel = "Monte Ararate (5.137 m)",
            subregions = listOf(
                PhysicalSubregion("Planalto da Anatólia Central", "Interior", LandformCategory.PLATEAU_SHIELD, "800–1500 m", "Platô semiárido emoldurado pelos Montes Pônticos e Tauro.", "Interior elevado e relativamente plano."),
                PhysicalSubregion("Anatólia Oriental", "Leste", LandformCategory.MOUNTAIN_RANGE, "1500–5137 m", "Convergência montanhosa com picos vulcânicos elevados.", "Relevo rugoso contínuo com Cáucaso e Zagros.")
            ),
            note = "Ponte fisiográfica elevada entre os Bálcãs, o Cáucaso e o Planalto Iraniano."
        ),
        "IRN" to CuratedCountrySpec(
            minM = -28, meanM = 1305, maxM = 5610, highestPointLabel = "Monte Damavand (5.610 m)",
            subregions = listOf(
                PhysicalSubregion("Montes Zagros e Elburz", "Oeste e Norte", LandformCategory.MOUNTAIN_RANGE, "1500–5610 m", "Duas grandes cadeias emoldurando o planalto central.", "Cristas longas paralelas ao Golfo Pérsico e Cáspio."),
                PhysicalSubregion("Planalto Iraniano e Desertos", "Centro e Leste", LandformCategory.PLATEAU_SHIELD, "800–1500 m", "Bacias endorreicas secas (Dasht-e Kavir e Lut).", "Bacias áridas em altitude intermediária.")
            ),
            note = "Forte contraste entre a margem baixa do Cáspio (-28 m) e a muralha do Elburz."
        ),
        "EGY" to CuratedCountrySpec(
            minM = -133, meanM = 321, maxM = 2629, highestPointLabel = "Monte Catarina (2.629 m, Sinai)",
            subregions = listOf(
                PhysicalSubregion("Deserto Ocidental e Depressão de Qattara", "Oeste", LandformCategory.DEPRESSION, "-133–500 m", "Platôs desérticos do Saara com oásis e depressões profundas.", "Vasta extensão árida com platôs baixos."),
                PhysicalSubregion("Vale e Delta do Nilo", "Centro-Norte", LandformCategory.COASTAL_DELTA, "0–150 m", "Corredor aluvial estreito abrindo em delta no Mediterrâneo.", "Faixa fértil cortando o deserto."),
                PhysicalSubregion("Colinas do Mar Vermelho e Sinai", "Leste", LandformCategory.MOUNTAIN_RANGE, "500–2629 m", "Escarpas cristalinas elevadas ao longo do Mar Vermelho.", "Relevo acidentado na península do Sinai.")
            ),
            note = "Predomínio de planaltos desérticos e depressões, com relevo elevado concentrado a leste."
        ),
        "ETH" to CuratedCountrySpec(
            minM = -125, meanM = 1330, maxM = 4550, highestPointLabel = "Ras Dashen (4.550 m)",
            subregions = listOf(
                PhysicalSubregion("Planalto Etíope", "Centro e Oeste", LandformCategory.PLATEAU_SHIELD, "1500–4550 m", "Vasto maciço vulcânico elevado conhecido como o Teto da África.", "Grande bloco elevado visível em escala continental."),
                PhysicalSubregion("Depressão de Afar / Danakil", "Nordeste", LandformCategory.DEPRESSION, "-125–300 m", "Fossa tectônica hiperárida da junção tríplice do Rifte.", "Queda brusca para abaixo do nível do mar.")
            ),
            note = "Um dos maiores desníveis topográficos do continente africano."
        ),
        "ZAF" to CuratedCountrySpec(
            minM = 0, meanM = 1034, maxM = 3450, highestPointLabel = "Mafadi (3.450 m)",
            subregions = listOf(
                PhysicalSubregion("Planalto Interior (Highveld e Karoo)", "Interior", LandformCategory.PLATEAU_SHIELD, "1000–1800 m", "Grande platô continental semiárido a temperado.", "Núcleo planáltico elevado ocupando a maior parte do país."),
                PhysicalSubregion("Grande Escarpa e Drakensberg", "Leste e Sul", LandformCategory.MOUNTAIN_RANGE, "1500–3450 m", "Muralha escarpada descendo rapidamente ao Índico.", "Degrau marcante paralelo à costa sudeste.")
            ),
            note = "Estrutura clássica em platô interior cercado por escarpa periférica."
        ),
        "COD" to CuratedCountrySpec(
            minM = 0, meanM = 726, maxM = 5109, highestPointLabel = "Monte Stanley / Ruwenzori (5.109 m)",
            subregions = listOf(
                PhysicalSubregion("Bacia Central do Congo", "Centro-Oeste", LandformCategory.PLAIN_BASIN, "300–500 m", "Depressão equatorial úmida drenada pelo rio Congo.", "Floresta equatorial densa de relevo suave."),
                PhysicalSubregion("Borda Oriental e Rifte Albertino", "Leste", LandformCategory.MOUNTAIN_RANGE, "1500–5109 m", "Montes Ruwenzori, Virunga e escarpas dos grandes lagos.", "Cadeia elevada na fronteira oriental.")
            ),
            note = "Vasta bacia interior cercada por planaltos e pelo setor ocidental do Rifte Africano."
        ),
        "MAR" to CuratedCountrySpec(
            minM = -55, meanM = 909, maxM = 4167, highestPointLabel = "Jbel Toubkal (4.167 m)",
            subregions = listOf(
                PhysicalSubregion("Cordilheira do Atlas e Rif", "Centro e Norte", LandformCategory.MOUNTAIN_RANGE, "1000–4167 m", "Alto Atlas, Médio Atlas e Rif paralelos ao litoral.", "Cadeia oblíqua nítida separando o Atlântico do Saara."),
                PhysicalSubregion("Planícies Atlânticas e Pré-Saara", "Noroeste e Sul", LandformCategory.PLAIN_BASIN, "0–600 m", "Planícies costeiras férteis e platôs áridos ao sul.", "Contraste verde atlântico vs ocre saariano.")
            ),
            note = "O Alto Atlas funciona como barreira climática e hidrográfica fundamental do Magrebe."
        ),
        "JPN" to CuratedCountrySpec(
            minM = -4, meanM = 438, maxM = 3776, highestPointLabel = "Monte Fuji (3.776 m)",
            subregions = listOf(
                PhysicalSubregion("Alpes Japoneses e Arcos Vulcânicos", "Interior das Ilhas", LandformCategory.VOLCANIC_ARC, "500–3776 m", "Mais de 70% do território composto por cadeias montanhosas jovens.", "Espinha dorsal montanhosa contínua em Honshu, Hokkaido e Kyushu."),
                PhysicalSubregion("Planícies Costeiras (Kanto, Kansai, Nobi)", "Litoral", LandformCategory.PLAIN_BASIN, "0–200 m", "Bolsões aluviais estreitos voltados ao Pacífico e Mar do Japão.", "Faixas costeiras limitadas.")
            ),
            note = "Arquipélago tectonicamente ativo com declives acentuados até o litoral."
        ),
        "IDN" to CuratedCountrySpec(
            minM = 0, meanM = 367, maxM = 4884, highestPointLabel = "Puncak Jaya (4.884 m)",
            subregions = listOf(
                PhysicalSubregion("Arco Vulcânico de Sumatra, Java e Sunda", "Oeste e Sul", LandformCategory.VOLCANIC_ARC, "500–3805 m", "Cinturão de estratovulcões alinhados ao longo da fossa de Sunda.", "Ilhas alongadas com eixo montanhoso central."),
                PhysicalSubregion("Terras Altas de Papua e Planícies de Bornéu", "Centro e Leste", LandformCategory.MOUNTAIN_RANGE, "0–4884 m", "Planícies equatoriais em Kalimantan/Sumatra leste e cordilheira alta em Papua.", "Relevo alpino equatorial no extremo leste.")
            ),
            note = "Combina extensas planícies tropicais de plataforma rasa com arcos vulcânicos e picos glaciais em Papua."
        ),
        "AUS" to CuratedCountrySpec(
            minM = -15, meanM = 330, maxM = 2228, highestPointLabel = "Monte Kosciuszko (2.228 m)",
            subregions = listOf(
                PhysicalSubregion("Escudo Ocidental e Outback", "Oeste e Centro", LandformCategory.PLATEAU_SHIELD, "200–600 m", "Cráton antigo, árido e pouco dissecado com inselbergs.", "Imenso platô árido de tons ocres."),
                PhysicalSubregion("Bacias Centrais (Lago Eyre e Murray-Darling)", "Centro-Leste", LandformCategory.PLAIN_BASIN, "-15–200 m", "Terras baixas interiores e bacia hidrográfica principal.", "Depressão interior seca ao sul e bacia fluvial."),
                PhysicalSubregion("Cordilheira Australiana (Great Dividing Range)", "Leste", LandformCategory.MOUNTAIN_RANGE, "500–2228 m", "Escarpas costeiras e Alpes Australianos no sudeste.", "Faixa verde e sombreada acompanhando o Pacífico.")
            ),
            note = "Continente mais baixo e plano da Terra, resultado de longa estabilidade tectônica."
        ),
        "NZL" to CuratedCountrySpec(
            minM = 0, meanM = 388, maxM = 3724, highestPointLabel = "Aoraki / Monte Cook (3.724 m)",
            subregions = listOf(
                PhysicalSubregion("Alpes do Sul", "Ilha Sul", LandformCategory.MOUNTAIN_RANGE, "1000–3724 m", "Cordilheira alpina escarpada com geleiras e fiordes a sudoeste.", "Espinha dorsal acentuada na Ilha Sul."),
                PhysicalSubregion("Planalto Vulcânico Central", "Ilha Norte", LandformCategory.VOLCANIC_ARC, "300–2797 m", "Caldeiras, cones vulcânicos ativos e colinas costeiras.", "Relevo vulcânico moderado na Ilha Norte.")
            ),
            note = "Forte contraste geomorfológico entre a Ilha Norte vulcânica e a Ilha Sul alpina."
        ),
        "GRL" to CuratedCountrySpec(
            minM = 0, meanM = 1792, maxM = 3694, highestPointLabel = "Gunnbjørn Fjeld (3.694 m)",
            subregions = listOf(
                PhysicalSubregion("Manto de Gelo Interior (Inlandsis)", "Interior", LandformCategory.GLACIAL_POLAR, "1500–3200 m", "Calota glacial cobrindo ~80% da ilha em formato de domo suave.", "Superfície glacial contínua sem distorção polar."),
                PhysicalSubregion("Fiordes e Cadeias Costeiras", "Bordas Leste e Oeste", LandformCategory.MOUNTAIN_RANGE, "0–3694 m", "Montanhas rochosas e fiordes recortados na margem ártica.", "Orla rochosa de tundra ao sul e margens escarpadas.")
            ),
            note = "Elevação média altíssima determinada pela espessura da calota de gelo."
        ),
        "ATA" to CuratedCountrySpec(
            minM = 0, meanM = 2300, maxM = 4892, highestPointLabel = "Maciço Vinson (4.892 m)",
            subregions = listOf(
                PhysicalSubregion("Planalto Polar Oriental", "Antártida Oriental", LandformCategory.GLACIAL_POLAR, "2000–4093 m", "Imenso domo de gelo continental acima de 2.500 m.", "Superfície polar em projeção azimutal suave."),
                PhysicalSubregion("Montes Transantárticos e Península Antártica", "Faixa Transcontinental e Oeste", LandformCategory.MOUNTAIN_RANGE, "1000–4892 m", "Cordilheira divisória com nunataks expostos e Maciço Vinson.", "Cristas rochosas emergindo do gelo."),
                PhysicalSubregion("Plataformas de Gelo Ross e Filchner-Ronne", "Margens Costeiras", LandformCategory.GLACIAL_POLAR, "0–200 m", "Extensas plataformas flutuantes acopladas ao continente.", "Tonalidade azul-acinzentada glacial nas baías austrais.")
            ),
            note = "Continente de maior altitude média do planeta; mapa utiliza projeção azimutal polar para preservar sua textura."
        ),
        "GBR" to CuratedCountrySpec(
            minM = -4, meanM = 162, maxM = 1345, highestPointLabel = "Ben Nevis (1.345 m)",
            subregions = listOf(
                PhysicalSubregion("Terras Altas da Escócia e Gales", "Norte e Oeste", LandformCategory.PLATEAU_SHIELD, "300–1345 m", "Maciços antigos esculpidos por glaciações e vales em U.", "Relevo montanhoso moderado ao norte."),
                PhysicalSubregion("Terras Baixas Inglesas", "Sul e Leste", LandformCategory.PLAIN_BASIN, "0–200 m", "Planícies sedimentares e colinas suaves voltadas ao Mar do Norte.", "Terras baixas abertas no sudeste.")
            ),
            note = "Divisão clássica entre terras altas antigas a noroeste e planícies a sudeste."
        ),
        "PRT" to CuratedCountrySpec(
            minM = 0, meanM = 372, maxM = 2351, highestPointLabel = "Montanha do Pico (2.351 m, Açores) / Torre (1.993 m)",
            subregions = listOf(
                PhysicalSubregion("Serras e Planaltos do Norte e Centro", "Norte e Interior", LandformCategory.PLATEAU_SHIELD, "400–1993 m", "Serra da Estrela e borda ocidental da Meseta Ibérica.", "Relevo acidentado ao norte do Tejo."),
                PhysicalSubregion("Planícies do Alentejo e Litoral", "Sul e Oeste", LandformCategory.PLAIN_BASIN, "0–300 m", "Penillanuras suaves do sul e bacias do Tejo e Sado.", "Terras mais abertas e baixas ao sul.")
            ),
            note = "Contraste claro entre o relevo serrano setentrional e as planícies suaves ao sul do Tejo."
        ),
        "SAU" to CuratedCountrySpec(
            minM = 0, meanM = 665, maxM = 3015, highestPointLabel = "Jabal Ferwa / Sawda (~3.000 m)",
            subregions = listOf(
                PhysicalSubregion("Montes Hejaz e Asir", "Oeste e Sudoeste", LandformCategory.MOUNTAIN_RANGE, "1000–3015 m", "Escarpas paralelas ao Mar Vermelho alcançando 3.000 m.", "Borda ocidental elevada ao longo do rifte."),
                PhysicalSubregion("Planalto de Najd e Desertos (Rub' al-Khali)", "Interior e Leste", LandformCategory.PLATEAU_SHIELD, "200–1000 m", "Planalto inclinado suavemente rumo ao Golfo Pérsico.", "Extenso escudo árido e mares de areia.")
            ),
            note = "Escudo árabe inclinado de oeste (escarpa do Mar Vermelho) para leste."
        ),
        "NGA" to CuratedCountrySpec(
            minM = 0, meanM = 380, maxM = 2419, highestPointLabel = "Chappal Waddi (2.419 m)",
            subregions = listOf(
                PhysicalSubregion("Delta do Níger e Planícies Costeiras", "Sul", LandformCategory.COASTAL_DELTA, "0–200 m", "Extenso delta tropical e faixa litorânea do Golfo da Guiné.", "Terras baixas úmidas ao sul."),
                PhysicalSubregion("Planalto de Jos e Terras Altas Orientais", "Centro e Leste", LandformCategory.PLATEAU_SHIELD, "500–2419 m", "Planalto cristalino central e borda montanhosa de Camarões.", "Elevações moderadas no centro-leste.")
            ),
            note = "Drenada pelo sistema Níger-Benue entre planaltos interiores e o grande delta costeiro."
        )
    )
}
