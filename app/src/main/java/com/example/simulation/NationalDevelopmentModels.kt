package com.example.simulation

import java.util.Locale
import kotlin.math.abs

/**
 * Centralized bounds, costs, build durations, and real-world geographic resource endowments
 * for ORBE v1.14's interconnected National Development engine (Assistants, 11 Factories,
 * 6 Power Plant types, 5 Infrastructure pillars, Ecology, and Granular Taxes).
 */
object NationalDevConfig {
    const val DEV_VERSION = 1
    const val MAX_ACTIVE_ASSISTANTS = 3
    const val MAX_FACTORY_LEVEL = 12
    const val MAX_POWER_PLANT_LEVEL = 15
    const val MAX_INFRASTRUCTURE_LEVEL = 10

    const val ECOLOGY_MIN = 0.0
    const val ECOLOGY_MAX = 100.0

    // Real-world Uranium producers (ISO-3)
    val NATIVE_URANIUM_PRODUCERS: Set<String> = setOf(
        "KAZ", "CAN", "AUS", "NAM", "UZB", "RUS", "NER", "CHN", "IND",
        "BRA", "USA", "ZAF", "UKR", "PAK", "IRN", "ARG", "CZE", "MNG"
    )

    // Real-world Coffee producers (tropical coffee belt ISO-3)
    val NATIVE_COFFEE_PRODUCERS: Set<String> = setOf(
        "BRA", "VNM", "COL", "IDN", "ETH", "HND", "IND", "UGA", "MEX",
        "PER", "GTM", "CRI", "KEN", "NIC", "CIV", "TZA", "PNG", "ECU",
        "VEN", "BOL", "SLV", "CMR", "COD", "MDG", "LAO", "THA", "PHL", "YEM"
    )

    // Real-world Cocoa producers (chocolate raw bean belt ISO-3)
    val NATIVE_COCOA_PRODUCERS: Set<String> = setOf(
        "CIV", "GHA", "IDN", "ECU", "CMR", "NGA", "BRA", "PER", "DOM",
        "COL", "MEX", "VEN", "PNG", "UGA", "TZA", "MDG", "MYS", "IND"
    )

    fun formatMw(mw: Double): String {
        val v = if (mw.isFinite()) abs(mw) else 0.0
        return if (v >= 1000.0) {
            "${String.format(Locale.US, "%.2f", v / 1000.0).replace('.', ',')} GW"
        } else {
            "${String.format(Locale.US, "%.0f", v)} MW"
        }
    }
}

/**
 * 10 Presidential Assistants available to hire in the Government Panel (up to 3 active simultaneously).
 * Each assistant provides a focused, balanced stat boost and carries a modest monthly salary.
 */
enum class PresidentialAssistant(
    val stableId: String,
    val namePt: String,
    val rolePt: String,
    val areaPt: String,
    val bonusSummaryPt: String,
    val monthlySalaryGdpShare: Double,
    val minSalaryMillions: Double,
    val gdpGrowthBonus: Double = 0.0,
    val infrastructureBonus: Double = 0.0,
    val energyOutputBonus: Double = 0.0,
    val factoryOutputBonus: Double = 0.0,
    val ecologyMonthlyBonus: Double = 0.0,
    val taxEfficiencyBonus: Double = 0.0,
    val unInfluenceBonus: Double = 0.0,
    val populationGrowthBonus: Double = 0.0,
    val exportBonus: Double = 0.0,
    val approvalStabilityBonus: Double = 0.0
) {
    CHIEF_ECONOMIST(
        stableId = "asst_chief_economist",
        namePt = "Dr. Henrique Valença",
        rolePt = "Economista-Chefe",
        areaPt = "PIB e Finanças",
        bonusSummaryPt = "+0,45% crescimento do PIB e +3% arrecadação",
        monthlySalaryGdpShare = 0.0020,
        minSalaryMillions = 1.2,
        gdpGrowthBonus = 0.0045,
        taxEfficiencyBonus = 0.03
    ),
    INFRASTRUCTURE_ENGINEER(
        stableId = "asst_infra_engineer",
        namePt = "Eng. Marina Duarte",
        rolePt = "Diretora de Infraestrutura",
        areaPt = "Infraestrutura",
        bonusSummaryPt = "+8% eficiência logística e -15% tempo de obra",
        monthlySalaryGdpShare = 0.0018,
        minSalaryMillions = 1.0,
        infrastructureBonus = 0.08
    ),
    ENERGY_DIRECTOR(
        stableId = "asst_energy_director",
        namePt = "Dr. Lucas Andrade",
        rolePt = "Diretor de Energia",
        areaPt = "Energia",
        bonusSummaryPt = "+10% oferta elétrica e +2% matriz limpa",
        monthlySalaryGdpShare = 0.0019,
        minSalaryMillions = 1.1,
        energyOutputBonus = 0.10,
        ecologyMonthlyBonus = 0.25
    ),
    INDUSTRIAL_STRATEGIST(
        stableId = "asst_industrial_strategist",
        namePt = "Helena Monteiro",
        rolePt = "Estrategista Industrial",
        areaPt = "Fábricas",
        bonusSummaryPt = "+10% produtividade fabril e +0,20% PIB",
        monthlySalaryGdpShare = 0.0020,
        minSalaryMillions = 1.2,
        factoryOutputBonus = 0.10,
        gdpGrowthBonus = 0.0020
    ),
    ECOLOGY_ADVISOR(
        stableId = "asst_ecology_advisor",
        namePt = "Dra. Sofia Alencar",
        rolePt = "Assessora Ambiental",
        areaPt = "Ecologia",
        bonusSummaryPt = "+1,2 ecologia/mês e +0,25 aprovação",
        monthlySalaryGdpShare = 0.0017,
        minSalaryMillions = 1.0,
        ecologyMonthlyBonus = 1.20,
        approvalStabilityBonus = 0.25
    ),
    FISCAL_AUDITOR(
        stableId = "asst_fiscal_auditor",
        namePt = "Carlos Nogueira",
        rolePt = "Auditor Fiscal Geral",
        areaPt = "Impostos",
        bonusSummaryPt = "+6% eficiência tributária e combate a déficit",
        monthlySalaryGdpShare = 0.0018,
        minSalaryMillions = 1.0,
        taxEfficiencyBonus = 0.06
    ),
    UN_AMBASSADOR(
        stableId = "asst_un_ambassador",
        namePt = "Emb. Beatriz Teles",
        rolePt = "Embaixadora na ONU",
        areaPt = "ONU e Diplomacia",
        bonusSummaryPt = "+12 influência na ONU e +0,30 estabilidade",
        monthlySalaryGdpShare = 0.0019,
        minSalaryMillions = 1.1,
        unInfluenceBonus = 12.0,
        approvalStabilityBonus = 0.30
    ),
    DEMOGRAPHICS_ADVISOR(
        stableId = "asst_demographics",
        namePt = "Dra. Clara Mendes",
        rolePt = "Conselheira Demográfica",
        areaPt = "População",
        bonusSummaryPt = "+0,18% cresc. populacional e +0,35 aprovação",
        monthlySalaryGdpShare = 0.0017,
        minSalaryMillions = 0.9,
        populationGrowthBonus = 0.0018,
        approvalStabilityBonus = 0.35
    ),
    EXPORT_DIRECTOR(
        stableId = "asst_export_director",
        namePt = "Rafael Vasconcelos",
        rolePt = "Diretor de Exportação",
        areaPt = "Exportação",
        bonusSummaryPt = "+12% volume de exportação e +0,20% PIB",
        monthlySalaryGdpShare = 0.0019,
        minSalaryMillions = 1.1,
        exportBonus = 0.12,
        gdpGrowthBonus = 0.0020
    ),
    CHIEF_OF_STAFF(
        stableId = "asst_chief_of_staff",
        namePt = "Min. Eduardo Prado",
        rolePt = "Chefe de Gabinete",
        areaPt = "Estabilidade",
        bonusSummaryPt = "+0,60 aprovação e estabilidade mensal",
        monthlySalaryGdpShare = 0.0021,
        minSalaryMillions = 1.3,
        approvalStabilityBonus = 0.60
    );

    companion object {
        private val byId = entries.associateBy { it.stableId }
        fun fromStableId(id: String?): PresidentialAssistant? = id?.let { byId[it] }
    }
}

enum class FactoryCategory(val labelPt: String) {
    BASE_EXTRACTIVE("Indústria de Base"),
    CONSUMER_AGRO("Consumo e Agro")
}

/**
 * 11 Industrial & Agro-Consumer Factory Types split cleanly across the 2 swipeable pages
 * of the Factories bottom panel.
 */
enum class FactoryType(
    val stableId: String,
    val labelPt: String,
    val subtitlePt: String,
    val category: FactoryCategory,
    val buildDays: Int,
    val costGdpMonthShare: Double,
    val minCostMillions: Double,
    val energyDemandMw: Double,
    val ecologyImpactPerLevel: Double,
    val gdpWeight: Double,
    val exportWeight: Double,
    val linkedResource: NationalResourceType,
    val requiresUraniumSupply: Boolean = false,
    val requiresCoffeeSupply: Boolean = false
) {
    // Page 1: Indústria de Base & Extrativa
    LUMBER(
        stableId = "fac_lumber",
        labelPt = "Madeira",
        subtitlePt = "Serrarias e celulose certificada",
        category = FactoryCategory.BASE_EXTRACTIVE,
        buildDays = 14,
        costGdpMonthShare = 0.032,
        minCostMillions = 8.0,
        energyDemandMw = 38.0,
        ecologyImpactPerLevel = -0.35,
        gdpWeight = 0.00055,
        exportWeight = 0.075,
        linkedResource = NationalResourceType.MINERALS
    ),
    CONCRETE(
        stableId = "fac_concrete",
        labelPt = "Concreto",
        subtitlePt = "Cimento e pré-moldados para obras",
        category = FactoryCategory.BASE_EXTRACTIVE,
        buildDays = 16,
        costGdpMonthShare = 0.038,
        minCostMillions = 10.0,
        energyDemandMw = 52.0,
        ecologyImpactPerLevel = -0.55,
        gdpWeight = 0.00065,
        exportWeight = 0.060,
        linkedResource = NationalResourceType.MANUFACTURED
    ),
    IRON(
        stableId = "fac_iron",
        labelPt = "Ferro",
        subtitlePt = "Extração e beneficiamento de minério",
        category = FactoryCategory.BASE_EXTRACTIVE,
        buildDays = 18,
        costGdpMonthShare = 0.045,
        minCostMillions = 12.0,
        energyDemandMw = 65.0,
        ecologyImpactPerLevel = -0.65,
        gdpWeight = 0.00075,
        exportWeight = 0.095,
        linkedResource = NationalResourceType.MINERALS
    ),
    ALUMINUM(
        stableId = "fac_aluminum",
        labelPt = "Alumínio",
        subtitlePt = "Metalurgia leve de alta demanda elétrica",
        category = FactoryCategory.BASE_EXTRACTIVE,
        buildDays = 20,
        costGdpMonthShare = 0.050,
        minCostMillions = 14.0,
        energyDemandMw = 95.0,
        ecologyImpactPerLevel = -0.60,
        gdpWeight = 0.00085,
        exportWeight = 0.110,
        linkedResource = NationalResourceType.MANUFACTURED
    ),
    STEEL(
        stableId = "fac_steel",
        labelPt = "Aço",
        subtitlePt = "Siderurgia pesada e exportação industrial",
        category = FactoryCategory.BASE_EXTRACTIVE,
        buildDays = 22,
        costGdpMonthShare = 0.058,
        minCostMillions = 16.0,
        energyDemandMw = 110.0,
        ecologyImpactPerLevel = -0.85,
        gdpWeight = 0.00105,
        exportWeight = 0.135,
        linkedResource = NationalResourceType.MANUFACTURED
    ),
    URANIUM(
        stableId = "fac_uranium",
        labelPt = "Urânio",
        subtitlePt = "Enriquecimento para usinas nucleares",
        category = FactoryCategory.BASE_EXTRACTIVE,
        buildDays = 28,
        costGdpMonthShare = 0.075,
        minCostMillions = 24.0,
        energyDemandMw = 120.0,
        ecologyImpactPerLevel = -0.50,
        gdpWeight = 0.00120,
        exportWeight = 0.160,
        linkedResource = NationalResourceType.TECHNOLOGY,
        requiresUraniumSupply = true
    ),

    // Page 2: Consumo & Agroalimentos
    CHOCOLATE(
        stableId = "fac_chocolate",
        labelPt = "Chocolate",
        subtitlePt = "Beneficiamento de cacau e confeitaria",
        category = FactoryCategory.CONSUMER_AGRO,
        buildDays = 14,
        costGdpMonthShare = 0.036,
        minCostMillions = 9.0,
        energyDemandMw = 36.0,
        ecologyImpactPerLevel = -0.15,
        gdpWeight = 0.00072,
        exportWeight = 0.115,
        linkedResource = NationalResourceType.FOOD
    ),
    FARMS(
        stableId = "fac_farms",
        labelPt = "Fazendas",
        subtitlePt = "Agropecuária moderna e segurança alimentar",
        category = FactoryCategory.CONSUMER_AGRO,
        buildDays = 12,
        costGdpMonthShare = 0.028,
        minCostMillions = 7.0,
        energyDemandMw = 26.0,
        ecologyImpactPerLevel = -0.10,
        gdpWeight = 0.00068,
        exportWeight = 0.105,
        linkedResource = NationalResourceType.FOOD
    ),
    WATER_PLANT(
        stableId = "fac_water",
        labelPt = "Fábrica de Água",
        subtitlePt = "Captação, tratamento e envase mineral",
        category = FactoryCategory.CONSUMER_AGRO,
        buildDays = 12,
        costGdpMonthShare = 0.030,
        minCostMillions = 7.5,
        energyDemandMw = 30.0,
        ecologyImpactPerLevel = 0.35,
        gdpWeight = 0.00050,
        exportWeight = 0.065,
        linkedResource = NationalResourceType.FOOD
    ),
    COFFEE(
        stableId = "fac_coffee",
        labelPt = "Café",
        subtitlePt = "Torrefação e grãos gourmet de exportação",
        category = FactoryCategory.CONSUMER_AGRO,
        buildDays = 15,
        costGdpMonthShare = 0.038,
        minCostMillions = 9.5,
        energyDemandMw = 32.0,
        ecologyImpactPerLevel = 0.10,
        gdpWeight = 0.00080,
        exportWeight = 0.145,
        linkedResource = NationalResourceType.FOOD,
        requiresCoffeeSupply = true
    ),
    PREMIUM_FOOD(
        stableId = "fac_premium_food",
        labelPt = "Alimentação Premium",
        subtitlePt = "Alimentos orgânicos e alto valor agregado",
        category = FactoryCategory.CONSUMER_AGRO,
        buildDays = 18,
        costGdpMonthShare = 0.052,
        minCostMillions = 14.0,
        energyDemandMw = 48.0,
        ecologyImpactPerLevel = 0.15,
        gdpWeight = 0.00095,
        exportWeight = 0.150,
        linkedResource = NationalResourceType.FOOD
    );

    companion object {
        private val byId = entries.associateBy { it.stableId }
        fun fromStableId(id: String?): FactoryType? = id?.let { byId[it] }
    }
}

data class FactoryUnitState(
    val type: FactoryType,
    val level: Int = 0,
    val isActive: Boolean = true
)

/**
 * 6 Power Plant categories for the Energy Management bottom panel.
 */
enum class PowerPlantType(
    val stableId: String,
    val labelPt: String,
    val subtitlePt: String,
    val outputMwPerUnit: Double,
    val buildDays: Int,
    val costGdpMonthShare: Double,
    val minCostMillions: Double,
    val upkeepGdpMonthShare: Double,
    val ecologyImpactPerUnit: Double,
    val isClean: Boolean,
    val requiresUraniumSupply: Boolean = false
) {
    HYDRO(
        stableId = "pwr_hydro",
        labelPt = "Hidroelétrica",
        subtitlePt = "Alta geração limpa e estável de base",
        outputMwPerUnit = 260.0,
        buildDays = 26,
        costGdpMonthShare = 0.062,
        minCostMillions = 18.0,
        upkeepGdpMonthShare = 0.0022,
        ecologyImpactPerUnit = 0.30,
        isClean = true
    ),
    SOLAR(
        stableId = "pwr_solar",
        labelPt = "Usina Solar",
        subtitlePt = "Energia fotovoltaica limpa e rápida",
        outputMwPerUnit = 135.0,
        buildDays = 14,
        costGdpMonthShare = 0.036,
        minCostMillions = 10.0,
        upkeepGdpMonthShare = 0.0014,
        ecologyImpactPerUnit = 0.55,
        isClean = true
    ),
    WIND(
        stableId = "pwr_wind",
        labelPt = "Parque Eólico",
        subtitlePt = "Turbinas limpas de excelente retorno",
        outputMwPerUnit = 165.0,
        buildDays = 16,
        costGdpMonthShare = 0.042,
        minCostMillions = 12.0,
        upkeepGdpMonthShare = 0.0016,
        ecologyImpactPerUnit = 0.50,
        isClean = true
    ),
    THERMAL(
        stableId = "pwr_thermal",
        labelPt = "Termelétrica",
        subtitlePt = "Entrega rápida de MW com alto impacto ambiental",
        outputMwPerUnit = 230.0,
        buildDays = 12,
        costGdpMonthShare = 0.034,
        minCostMillions = 9.0,
        upkeepGdpMonthShare = 0.0028,
        ecologyImpactPerUnit = -1.25,
        isClean = false
    ),
    NUCLEAR(
        stableId = "pwr_nuclear",
        labelPt = "Usina Nuclear",
        subtitlePt = "Geração massiva zero-carbono (requer Urânio)",
        outputMwPerUnit = 520.0,
        buildDays = 36,
        costGdpMonthShare = 0.095,
        minCostMillions = 30.0,
        upkeepGdpMonthShare = 0.0038,
        ecologyImpactPerUnit = 0.25,
        isClean = true,
        requiresUraniumSupply = true
    ),
    BIOMASS(
        stableId = "pwr_biomass",
        labelPt = "Biomassa / Geotérmica",
        subtitlePt = "Renovável contínua integrada ao agronegócio",
        outputMwPerUnit = 150.0,
        buildDays = 18,
        costGdpMonthShare = 0.040,
        minCostMillions = 11.0,
        upkeepGdpMonthShare = 0.0018,
        ecologyImpactPerUnit = 0.40,
        isClean = true
    );

    companion object {
        private val byId = entries.associateBy { it.stableId }
        fun fromStableId(id: String?): PowerPlantType? = id?.let { byId[it] }
    }
}

data class PowerPlantUnitState(
    val type: PowerPlantType,
    val count: Int = 0
)

/**
 * 5 National Infrastructure pillars managed from the Quick Toolbar's Infrastructure Panel.
 */
enum class InfrastructureSector(
    val stableId: String,
    val labelPt: String,
    val subtitlePt: String,
    val buildDays: Int,
    val costGdpMonthShare: Double,
    val minCostMillions: Double
) {
    ROADS_RAIL(
        stableId = "infra_roads_rail",
        labelPt = "Rodovias e Ferrovias",
        subtitlePt = "Eleva eficiência das fábricas e escoamento interno",
        buildDays = 22,
        costGdpMonthShare = 0.052,
        minCostMillions = 14.0
    ),
    PORTS_LOGISTICS(
        stableId = "infra_ports",
        labelPt = "Portos e Logística",
        subtitlePt = "Impulsiona volume de exportações e comércio exterior",
        buildDays = 24,
        costGdpMonthShare = 0.056,
        minCostMillions = 16.0
    ),
    POWER_GRID(
        stableId = "infra_grid",
        labelPt = "Rede Elétrica",
        subtitlePt = "Reduz perdas de transmissão e amplia capacidade útil",
        buildDays = 18,
        costGdpMonthShare = 0.044,
        minCostMillions = 12.0
    ),
    WATER_SANITATION(
        stableId = "infra_water",
        labelPt = "Saneamento e Água",
        subtitlePt = "Melhora ecologia, saúde e crescimento populacional",
        buildDays = 20,
        costGdpMonthShare = 0.046,
        minCostMillions = 12.0
    ),
    TELECOM_DIGITAL(
        stableId = "infra_telecom",
        labelPt = "Telecom e Banda Larga",
        subtitlePt = "Acelera crescimento do PIB e eficiência fiscal",
        buildDays = 16,
        costGdpMonthShare = 0.042,
        minCostMillions = 11.0
    );

    companion object {
        private val byId = entries.associateBy { it.stableId }
        fun fromStableId(id: String?): InfrastructureSector? = id?.let { byId[it] }
    }
}

data class InfrastructureLevelState(
    val sector: InfrastructureSector,
    val level: Int = 1
)

enum class ConstructionCategory {
    FACTORY,
    POWER_PLANT,
    INFRASTRUCTURE;

    companion object {
        fun fromNameOrDefault(name: String?): ConstructionCategory =
            entries.firstOrNull { it.name == name } ?: FACTORY
    }
}

/**
 * Simulated-day construction order tracked with a live progress bar on Factories,
 * Power Plants, and Infrastructure sectors.
 */
data class ConstructionOrder(
    val orderId: String,
    val category: ConstructionCategory,
    val targetStableId: String,
    val labelPt: String,
    val totalDays: Int,
    val remainingDays: Int,
    val startedDate: SimCalendarDate
) {
    val progress01: Float
        get() = if (totalDays <= 0) 1f else ((totalDays - remainingDays).toFloat() / totalDays.toFloat()).coerceIn(0.04f, 0.99f)
}

/**
 * Granular national tax code (IRPF, IRPJ, Eco Tax, Import/Export Tariffs, VAT/Consumption, Wealth).
 * Instant preview is rendered in the Taxes panel; actual economic effects settle on the monthly cycle.
 */
data class GranularTaxProfile(
    val irpfRate: Double = 0.20,          // 0.05..0.45 Personal income tax
    val irpjRate: Double = 0.22,          // 0.05..0.45 Corporate income tax
    val ecoTaxRate: Double = 0.06,        // 0.00..0.30 Carbon / environmental levy
    val importTariffRate: Double = 0.08,  // 0.00..0.40 Import tariff (synced with TradeSystem)
    val exportTariffRate: Double = 0.04,  // 0.00..0.25 Export levy
    val consumptionTaxRate: Double = 0.14,// 0.04..0.30 IVA / sales tax
    val wealthTaxRate: Double = 0.03      // 0.00..0.20 Dividends & high wealth tax
) {
    fun sanitized(): GranularTaxProfile = copy(
        irpfRate = if (irpfRate.isFinite()) irpfRate.coerceIn(0.05, 0.45) else 0.20,
        irpjRate = if (irpjRate.isFinite()) irpjRate.coerceIn(0.05, 0.45) else 0.22,
        ecoTaxRate = if (ecoTaxRate.isFinite()) ecoTaxRate.coerceIn(0.00, 0.30) else 0.06,
        importTariffRate = if (importTariffRate.isFinite()) importTariffRate.coerceIn(0.00, 0.40) else 0.08,
        exportTariffRate = if (exportTariffRate.isFinite()) exportTariffRate.coerceIn(0.00, 0.25) else 0.04,
        consumptionTaxRate = if (consumptionTaxRate.isFinite()) consumptionTaxRate.coerceIn(0.04, 0.30) else 0.14,
        wealthTaxRate = if (wealthTaxRate.isFinite()) wealthTaxRate.coerceIn(0.00, 0.20) else 0.03
    )

    /**
     * Maps the 7 granular levies into an auditable composite rate within [MIN_TAX_RATE, MAX_TAX_RATE]
     * so EconomySystem computes zero-duplication monthly revenue smoothly.
     */
    fun effectiveCompositeTaxRate(): Double {
        val raw = irpfRate * 0.34 +
            irpjRate * 0.32 +
            consumptionTaxRate * 0.24 +
            ecoTaxRate * 0.10 +
            exportTariffRate * 0.12 +
            wealthTaxRate * 0.12 +
            importTariffRate * 0.08 +
            0.055
        return raw.coerceIn(EconomyConfig.MIN_TAX_RATE, EconomyConfig.MAX_TAX_RATE)
    }

    companion object {
        fun fromLegacyTaxRate(taxRate: Double, tariffRate: Double): GranularTaxProfile {
            val scale = (taxRate / EconomyConfig.DEFAULT_TAX_RATE).coerceIn(0.55, 1.85)
            return GranularTaxProfile(
                irpfRate = (0.20 * scale).coerceIn(0.05, 0.45),
                irpjRate = (0.22 * scale).coerceIn(0.05, 0.45),
                ecoTaxRate = 0.06,
                importTariffRate = tariffRate.coerceIn(0.00, 0.40),
                exportTariffRate = 0.04,
                consumptionTaxRate = (0.14 * scale).coerceIn(0.04, 0.30),
                wealthTaxRate = 0.03
            )
        }
    }
}

data class TaxImpactPreview(
    val projectedMonthlyRevenueMillions: Double,
    val revenueDeltaMillions: Double,
    val annualGdpGrowthDelta: Double,
    val monthlyApprovalDelta: Double,
    val monthlyEcologyDelta: Double,
    val exportCompetitivenessDelta: Double
)

/**
 * Full per-country v1.14 national development state interconnected with Economy, Trade,
 * Government, Population, Politics, and United Nations systems.
 */
data class NationalDevelopmentState(
    val countryId: String,
    val factories: List<FactoryUnitState> = FactoryType.entries.map { FactoryUnitState(it, 0, true) },
    val powerPlants: List<PowerPlantUnitState> = PowerPlantType.entries.map { PowerPlantUnitState(it, 0) },
    val infrastructure: List<InfrastructureLevelState> = InfrastructureSector.entries.map { InfrastructureLevelState(it, 1) },
    val taxProfile: GranularTaxProfile = GranularTaxProfile(),
    val activeAssistantIds: List<String> = emptyList(),
    val activeConstructions: List<ConstructionOrder> = emptyList(),
    val ecologyIndex: Double = 64.0,
    val energySupplyMw: Double = 400.0,
    val energyDemandMw: Double = 320.0,
    val energyEfficiencyFactor: Double = 1.0,
    val cleanEnergyShare: Double = 0.45,
    val infrastructureIndex: Double = 42.0,
    val industrialIndex: Double = 35.0,
    val exportIndex: Double = 38.0,
    val nativeUranium: Boolean = false,
    val nativeCoffee: Boolean = false,
    val nativeCocoa: Boolean = false,
    val devVersion: Int = NationalDevConfig.DEV_VERSION
) {
    fun factoryState(type: FactoryType): FactoryUnitState =
        factories.firstOrNull { it.type == type } ?: FactoryUnitState(type, 0, true)

    fun powerPlantState(type: PowerPlantType): PowerPlantUnitState =
        powerPlants.firstOrNull { it.type == type } ?: PowerPlantUnitState(type, 0)

    fun infraState(sector: InfrastructureSector): InfrastructureLevelState =
        infrastructure.firstOrNull { it.sector == sector } ?: InfrastructureLevelState(sector, 1)

    fun activeOrderFor(category: ConstructionCategory, stableId: String): ConstructionOrder? =
        activeConstructions.firstOrNull { it.category == category && it.targetStableId == stableId }

    fun activeAssistants(): List<PresidentialAssistant> =
        activeAssistantIds.mapNotNull { PresidentialAssistant.fromStableId(it) }

    val energyBalanceMw: Double
        get() = energySupplyMw - energyDemandMw

    val hasEnergyDeficit: Boolean
        get() = energyDemandMw > energySupplyMw + 1.0
}

/**
 * Aggregated monthly simulation modifiers emitted by NationalDevelopmentSystem + UnitedNationsSystem
 * so EconomySystem, GovernmentSystem, PopulationSystem, PoliticalSystem, and TradeSystem remain
 * cleanly coupled without circular dependencies or monetary duplication.
 */
data class NationalEngineModifiers(
    val annualRealGrowthDelta: Double = 0.0,
    val monthlyApprovalDelta: Double = 0.0,
    val monthlyStabilityDelta: Double = 0.0,
    val revenueComplianceDelta: Double = 0.0,
    val populationGrowthAnnualDelta: Double = 0.0,
    val exportCapacityMultiplier: Double = 1.0,
    val assistantAndPowerUpkeepMillions: Double = 0.0,
    val resourceProductionBoosts: Map<NationalResourceType, Double> = emptyMap(),
    val primaryFactorLabelPt: String? = null,
    val primaryFactorImpact: Double = 0.0
)
