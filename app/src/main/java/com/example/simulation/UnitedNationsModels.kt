package com.example.simulation

/**
 * Constants and real-world structure for ORBE's United Nations (ONU) simulation.
 */
object UnitedNationsConfig {
    const val UN_VERSION = 1

    /** Real permanent members of the UN Security Council (P5) with genuine Veto power. */
    val PERMANENT_P5_IDS: List<String> = listOf("USA", "CHN", "RUS", "FRA", "GBR")

    const val ROTATING_COUNCIL_SEATS = 10
    const val SECURITY_COUNCIL_COOLDOWN_DAYS = 25
    const val GENERAL_ASSEMBLY_COOLDOWN_DAYS = 25
    const val AID_REQUEST_COOLDOWN_DAYS = 60
    const val MAX_HISTORY_RECORDS = 30
    const val MAX_ACTIVE_MANDATES = 12
}

enum class UnChamber(val labelPt: String, val shortLabelPt: String) {
    SECURITY_COUNCIL("Conselho de Segurança", "Conselho P5"),
    GENERAL_ASSEMBLY("Assembleia Geral", "Assembleia");

    companion object {
        fun fromNameOrDefault(name: String?): UnChamber =
            entries.firstOrNull { it.name == name } ?: GENERAL_ASSEMBLY
    }
}

enum class UnResolutionType(
    val stableId: String,
    val chamber: UnChamber,
    val labelPt: String,
    val summaryPt: String,
    val requiresTargetCountry: Boolean,
    val durationMonths: Int
) {
    // Security Council (P5 Veto applies)
    UNSC_CEASEFIRE(
        stableId = "unsc_ceasefire",
        chamber = UnChamber.SECURITY_COUNCIL,
        labelPt = "Cessar-Fogo e Força de Paz",
        summaryPt = "Encerra hostilidades ativas e reduz fortemente a tensão militar.",
        requiresTargetCountry = true,
        durationMonths = 12
    ),
    UNSC_SANCTIONS(
        stableId = "unsc_sanctions",
        chamber = UnChamber.SECURITY_COUNCIL,
        labelPt = "Sanções Multilaterais",
        summaryPt = "Impõe restrições comerciais e pressão econômica internacional ao alvo.",
        requiresTargetCountry = true,
        durationMonths = 18
    ),
    UNSC_ARMS_EMBARGO(
        stableId = "unsc_arms_embargo",
        chamber = UnChamber.SECURITY_COUNCIL,
        labelPt = "Embargo de Armas",
        summaryPt = "Contém escalada militar e reduz risco de conflito regional.",
        requiresTargetCountry = true,
        durationMonths = 18
    ),
    UNSC_NUCLEAR_NON_PROLIFERATION(
        stableId = "unsc_nuclear_pact",
        chamber = UnChamber.SECURITY_COUNCIL,
        labelPt = "Pacto de Segurança Nuclear",
        summaryPt = "Eleva estabilidade global e estabelece inspeções pacíficas de energia.",
        requiresTargetCountry = false,
        durationMonths = 24
    ),

    // General Assembly (All nations vote, simple majority)
    UNGA_CLIMATE_ACCORD(
        stableId = "unga_climate",
        chamber = UnChamber.GENERAL_ASSEMBLY,
        labelPt = "Acordo Climático Global",
        summaryPt = "Eleva a ecologia mundial e premia países com matriz limpa e Eco Imposto.",
        requiresTargetCountry = false,
        durationMonths = 24
    ),
    UNGA_FOOD_WATER_FUND(
        stableId = "unga_food_water",
        chamber = UnChamber.GENERAL_ASSEMBLY,
        labelPt = "Fundo de Água e Alimentos",
        summaryPt = "Melhora segurança alimentar, crescimento populacional e aprovação.",
        requiresTargetCountry = false,
        durationMonths = 18
    ),
    UNGA_FREE_TRADE_CORRIDOR(
        stableId = "unga_free_trade",
        chamber = UnChamber.GENERAL_ASSEMBLY,
        labelPt = "Corredor de Livre Comércio",
        summaryPt = "Expande exportações globais e estimula crescimento real de todos os membros.",
        requiresTargetCountry = false,
        durationMonths = 18
    ),
    UNGA_SUSTAINABLE_DEV(
        stableId = "unga_sustainable_dev",
        chamber = UnChamber.GENERAL_ASSEMBLY,
        labelPt = "Pacto de Desenvolvimento",
        summaryPt = "Fomenta infraestrutura, educação e eficiência produtiva internacional.",
        requiresTargetCountry = false,
        durationMonths = 24
    );

    companion object {
        private val byId = entries.associateBy { it.stableId }
        fun fromStableId(id: String?): UnResolutionType? = id?.let { byId[it] }
    }
}

enum class UnVoteChoice(val labelPt: String) {
    YES("A favor"),
    NO("Contra"),
    ABSTAIN("Abstenção"),
    VETO("VETO P5");

    companion object {
        fun fromNameOrDefault(name: String?): UnVoteChoice =
            entries.firstOrNull { it.name == name } ?: ABSTAIN
    }
}

enum class UnResolutionOutcome(val labelPt: String) {
    PASSED("Aprovada"),
    REJECTED("Rejeitada"),
    VETOED("Vetada pelo P5");

    companion object {
        fun fromNameOrDefault(name: String?): UnResolutionOutcome =
            entries.firstOrNull { it.name == name } ?: REJECTED
    }
}

data class UnP5VoteBreakdown(
    val countryId: String,
    val vote: UnVoteChoice
)

/**
 * Record of a passed, rejected, or P5-vetoed UN resolution with full transparent roll-call counts.
 */
data class UnResolutionRecord(
    val resolutionId: String,
    val type: UnResolutionType,
    val proposerId: String,
    val targetCountryId: String? = null,
    val votedDate: SimCalendarDate,
    val outcome: UnResolutionOutcome,
    val yesVotes: Int,
    val noVotes: Int,
    val abstentions: Int,
    val vetoedByCountryId: String? = null,
    val p5Votes: List<UnP5VoteBreakdown> = emptyList(),
    val remainingMonths: Int = 0,
    val summaryPt: String = ""
) {
    val isActive: Boolean
        get() = outcome == UnResolutionOutcome.PASSED && remainingMonths > 0
}

/**
 * Global United Nations state stored directly in GameState and persisted atomically in Save v8.
 */
data class UnitedNationsState(
    val permanentP5Ids: List<String> = UnitedNationsConfig.PERMANENT_P5_IDS,
    val rotatingCouncilIds: List<String> = emptyList(),
    val lastCouncilRotationYear: Int = SimulationConfig.INITIAL_YEAR,
    val resolutions: List<UnResolutionRecord> = emptyList(),
    val playerInfluenceScore: Double = 52.0,
    val nextSecurityCouncilDate: SimCalendarDate? = null,
    val nextGeneralAssemblyDate: SimCalendarDate? = null,
    val nextAidRequestDate: SimCalendarDate? = null,
    val totalContributionsMillions: Double = 0.0,
    val unVersion: Int = UnitedNationsConfig.UN_VERSION
) {
    fun activeResolutions(): List<UnResolutionRecord> =
        resolutions.filter { it.isActive }

    fun hasActiveSanctionOn(countryId: String): Boolean =
        resolutions.any { it.isActive && it.type == UnResolutionType.UNSC_SANCTIONS && it.targetCountryId == countryId }

    fun hasActiveArmsEmbargoOn(countryId: String): Boolean =
        resolutions.any { it.isActive && it.type == UnResolutionType.UNSC_ARMS_EMBARGO && it.targetCountryId == countryId }

    fun hasActiveGlobalMandate(type: UnResolutionType): Boolean =
        resolutions.any { it.isActive && it.type == type }
}
