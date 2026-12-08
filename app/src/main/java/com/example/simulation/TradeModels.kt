package com.example.simulation

import java.util.Locale
import kotlin.math.abs

/**
 * Centralized bounds, constants, and formatters for Stage 6:
 * Trade, World Market, Imports & Exports.
 *
 * Units & Accounting Contract (Zero Duplication):
 * - Physical quantities: unified commodity units ("un") matching EconomyState.resources.
 * - Monetary values: Millions of Orbes (OB$ mi), matching EconomyState.
 * - Export proceeds are credited ONCE to seller's EconomyState.treasury at trade clearing
 *   and tracked in TradeState.tradeBalanceLastMonth (never double-counted in tax revenue).
 * - Import payments (goodsValue + transportCost) are debited ONCE from buyer's treasury
 *   at trade clearing (never double-counted in ExpenseBreakdown).
 * - Trade tariffs (0%..25%) apply to buyer's imported goods value, raise buyer's landed
 *   domestic price, and flow into EconomySystem's fiscal revenue once per month.
 */
object TradeConfig {
    const val TRADE_VERSION = 1
    const val DATA_ORIGIN = "Parâmetros de mercado ORBE v1 · liquidação mensal"

    /** Strict price multiplier bounds relative to commodity baseUnitValueMillions. */
    const val MIN_DOMESTIC_PRICE_MULT = 0.40
    const val MAX_DOMESTIC_PRICE_MULT = 2.60
    const val MIN_WORLD_PRICE_MULT = 0.45
    const val MAX_WORLD_PRICE_MULT = 2.40

    /** Smooth per-month price change caps preventing chaotic spikes or negative prices. */
    const val MAX_WORLD_PRICE_STEP_FRACTION = 0.12
    const val MAX_DOMESTIC_PRICE_STEP_FRACTION = 0.14

    /** Player-configurable trade tariff bounds (0%..25%). */
    const val MIN_TARIFF_RATE = 0.0
    const val MAX_TARIFF_RATE = 0.25
    const val DEFAULT_TARIFF_RATE = 0.05

    /** Safety reserve floors in months of domestic consumption by TradeStance. */
    const val RESERVE_MONTHS_AUTO_ESSENTIAL = 1.5
    const val RESERVE_MONTHS_AUTO_STANDARD = 1.0
    const val RESERVE_MONTHS_PROTECT = 3.0
    const val RESERVE_MONTHS_PRIORITIZE_EXPORT = 0.5

    /** Proportional freight rate bounds derived from real Haversine distance + continent. */
    const val MIN_FREIGHT_RATE = 0.03
    const val MAX_FREIGHT_RATE = 0.11

    /** Maximum fraction of liquid treasury spent on imports in a single month (protects solvency). */
    const val MAX_TREASURY_IMPORT_SHARE = 0.35

    /** Minimum trade chunk quantity to avoid micro-dust transactions. */
    const val MIN_TRADE_QTY = 0.05

    /** Bounded cross-system modifiers exported to Economy, Population, and Politics. */
    const val MIN_TRADE_INFLATION_DELTA = -0.006
    const val MAX_TRADE_INFLATION_DELTA = 0.025
    const val MIN_TRADE_GROWTH_DELTA = -0.008
    const val MAX_TRADE_GROWTH_DELTA = 0.010
    const val MIN_TRADE_LIVING_DELTA = -4.5
    const val MAX_TRADE_LIVING_DELTA = 1.8
    const val MAX_TRADE_POVERTY_DELTA = 3.5

    const val MAX_PRICE_HISTORY_MONTHS = 36
    const val MAX_RECENT_TRANSACTIONS = 24
    const val MAX_TRADE_EVENTS = 20
    const val MAX_TOP_PARTNERS = 6

    fun minDomesticPrice(type: NationalResourceType): Double = type.baseUnitValueMillions * MIN_DOMESTIC_PRICE_MULT
    fun maxDomesticPrice(type: NationalResourceType): Double = type.baseUnitValueMillions * MAX_DOMESTIC_PRICE_MULT
    fun minWorldPrice(type: NationalResourceType): Double = type.baseUnitValueMillions * MIN_WORLD_PRICE_MULT
    fun maxWorldPrice(type: NationalResourceType): Double = type.baseUnitValueMillions * MAX_WORLD_PRICE_MULT

    fun formatUnitPrice(priceMillions: Double): String {
        val safe = if (priceMillions.isFinite() && priceMillions > 0.0) priceMillions else 0.0
        return "OB$ ${String.format(Locale.US, "%.2f", safe).replace('.', ',')}"
    }

    fun formatQuantity(qty: Double, signed: Boolean = false): String {
        val safe = if (qty.isFinite()) qty else 0.0
        val sign = when {
            safe < -0.005 -> "-"
            signed && safe > 0.005 -> "+"
            else -> ""
        }
        val v = abs(safe)
        return when {
            v >= 1000.0 -> "$sign${String.format(Locale.US, "%.1f", v / 1000.0).replace('.', ',')} mil"
            v >= 100.0 -> "$sign${String.format(Locale.US, "%.0f", v)}"
            else -> "$sign${String.format(Locale.US, "%.1f", v).replace('.', ',')}"
        }
    }

    fun formatSignedPct(fraction: Double): String {
        val safe = if (fraction.isFinite()) fraction * 100.0 else 0.0
        if (abs(safe) < 0.05) return "0,0%"
        val prefix = if (safe > 0.0) "+" else ""
        return "$prefix${String.format(Locale.US, "%.1f", safe).replace('.', ',')}%"
    }
}

enum class TradeStance(
    val shortLabelPt: String,
    val descriptionPt: String
) {
    AUTO("Auto", "Mantém reserva essencial e exporta excedentes"),
    PROTECT_STOCK("Proteger", "Amplia reserva mínima (3 meses) e segura exportações"),
    PRIORITIZE_EXPORT("Exportar", "Libera estoque acima de 0,5 mês para exportação");

    companion object {
        fun fromNameOrDefault(name: String?): TradeStance =
            entries.firstOrNull { it.name == name } ?: AUTO
    }
}

enum class MarketSupplyStatus(val labelPt: String) {
    SHORTAGE("Escassez"),
    TIGHT("Apertado"),
    BALANCED("Equilibrado"),
    SURPLUS("Excedente");

    companion object {
        fun fromNameOrDefault(name: String?): MarketSupplyStatus =
            entries.firstOrNull { it.name == name } ?: BALANCED
    }
}

/**
 * Per-commodity domestic market state for a single country.
 * Physical stock stays synchronized 1:1 with EconomyState.resources (single source of truth).
 */
data class CommodityMarketState(
    val type: NationalResourceType,
    val stance: TradeStance = TradeStance.AUTO,
    val domesticPrice: Double = type.baseUnitValueMillions,
    val previousDomesticPrice: Double = type.baseUnitValueMillions,
    val openingStock: Double = 0.0,
    val closingStock: Double = 0.0,
    val productionLastMonth: Double = 0.0,
    val desiredConsumptionLastMonth: Double = 0.0,
    val actualConsumptionLastMonth: Double = 0.0,
    val importedQty: Double = 0.0,
    val exportedQty: Double = 0.0,
    val shortageQty: Double = 0.0,
    val surplusQty: Double = 0.0,
    val supplyStatus: MarketSupplyStatus = MarketSupplyStatus.BALANCED,
    val lastPriceCausePt: String = "Equilíbrio inicial de cenário"
) {
    val priceDeltaFraction: Double
        get() = if (previousDomesticPrice > 1e-6) (domesticPrice - previousDomesticPrice) / previousDomesticPrice else 0.0

    val netTradeQty: Double
        get() = exportedQty - importedQty
}

/**
 * Settled bilateral international trade transaction executed cleanly once per month.
 */
data class TradeTransaction(
    val buyerId: String,
    val sellerId: String,
    val commodity: NationalResourceType,
    val quantity: Double,
    val unitPrice: Double,
    val goodsValue: Double,
    val transportCost: Double,
    val tariffAmount: Double,
    val totalPaidByBuyer: Double,
    val yearMonth: Int
)

/**
 * Aggregated monthly bilateral partner summary for UI clarity.
 */
data class TradePartnerSummary(
    val partnerId: String,
    val partnerName: String,
    val exportsToPartner: Double,
    val importsFromPartner: Double,
    val totalVolume: Double,
    val netBalance: Double
)

data class CommodityPricePoint(
    val yearMonth: Int,
    val domesticPrice: Double,
    val worldPrice: Double,
    val causePt: String
)

data class TradeEventRecord(
    val yearMonth: Int,
    val commodity: NationalResourceType,
    val titlePt: String,
    val causePt: String,
    val priceDeltaFraction: Double
)

/**
 * Bounded economic modifiers exported by TradeSystem into Stage 2 EconomySystem.
 */
data class TradeEconomicModifiers(
    val annualInflationDelta: Double = 0.0,
    val annualRealGrowthDelta: Double = 0.0,
    val monthlyTariffRevenue: Double = 0.0
)

/**
 * Bounded social modifiers exported by TradeSystem into Stage 4 PopulationSystem.
 */
data class TradeSocialModifiers(
    val livingStandardDelta: Double = 0.0,
    val povertyRateDelta: Double = 0.0,
    val essentialShortageSeverity: Double = 0.0
)

/**
 * Non-duplicative political signal exported by TradeSystem into Stage 5 PoliticalSystem.
 */
data class TradePoliticalModifiers(
    val productiveCompetitivenessDelta: Double = 0.0,
    val supplySecurityDelta: Double = 0.0,
    val factorLabelPt: String? = null,
    val factorImpact: Double = 0.0
)

/**
 * Full Stage 6 per-country trade state anchored 1:1 to a stable countryId.
 */
data class TradeState(
    val countryId: String,
    val tariffRate: Double = TradeConfig.DEFAULT_TARIFF_RATE,
    val geoLat: Double = 0.0,
    val geoLon: Double = 0.0,
    val continent: String = "",
    val monthlyLogisticsCapacity: Double = 100.0,
    val logisticsUsedLastMonth: Double = 0.0,
    val exportsValueLastMonth: Double = 0.0,
    val importsValueLastMonth: Double = 0.0,
    val transportPaidLastMonth: Double = 0.0,
    val tariffCollectedLastMonth: Double = 0.0,
    val tradeBalanceLastMonth: Double = 0.0,
    val markets: List<CommodityMarketState> = NationalResourceType.entries.map { CommodityMarketState(type = it) },
    val topPartners: List<TradePartnerSummary> = emptyList(),
    val recentTransactions: List<TradeTransaction> = emptyList(),
    val priceHistory: Map<NationalResourceType, List<CommodityPricePoint>> = emptyMap(),
    val recentEvents: List<TradeEventRecord> = emptyList(),
    val lastTradeProcessedYearMonth: Int = SimCalendarDate.INITIAL.yearMonthKey,
    val tradeVersion: Int = TradeConfig.TRADE_VERSION,
    val dataOrigin: String = TradeConfig.DATA_ORIGIN
) {
    fun marketFor(type: NationalResourceType): CommodityMarketState =
        markets.firstOrNull { it.type == type } ?: CommodityMarketState(type = type)

    val logisticsUtilization: Double
        get() = if (monthlyLogisticsCapacity > 1e-6) {
            (logisticsUsedLastMonth / monthlyLogisticsCapacity).coerceIn(0.0, 1.0)
        } else 0.0

    val shortageCount: Int
        get() = markets.count { it.supplyStatus == MarketSupplyStatus.SHORTAGE }

    val surplusCount: Int
        get() = markets.count { it.supplyStatus == MarketSupplyStatus.SURPLUS }
}

/**
 * Global reference market state for a single commodity.
 */
data class WorldCommodityState(
    val type: NationalResourceType,
    val referencePrice: Double = type.baseUnitValueMillions,
    val previousReferencePrice: Double = type.baseUnitValueMillions,
    val globalSupply: Double = 0.0,
    val globalDemand: Double = 0.0,
    val globalTradedVolume: Double = 0.0,
    val lastCausePt: String = "Preço de referência inicial"
) {
    val priceDeltaFraction: Double
        get() = if (previousReferencePrice > 1e-6) (referencePrice - previousReferencePrice) / previousReferencePrice else 0.0
}

/**
 * Compact global monthly snapshot stored in WorldMarketState.history.
 */
data class WorldMarketHistoryEntry(
    val yearMonth: Int,
    val referencePrices: Map<NationalResourceType, Double>,
    val totalTradeValue: Double,
    val transactionCount: Int
)

/**
 * Unified World Market state stored directly on GameState (single source of truth).
 */
data class WorldMarketState(
    val commodities: List<WorldCommodityState> = NationalResourceType.entries.map { WorldCommodityState(type = it) },
    val totalGlobalTradeVolumeValue: Double = 0.0,
    val totalGlobalTransactions: Int = 0,
    val lastTradeProcessedYearMonth: Int = SimCalendarDate.INITIAL.yearMonthKey,
    val history: List<WorldMarketHistoryEntry> = emptyList(),
    val tradeVersion: Int = TradeConfig.TRADE_VERSION
) {
    fun commodityFor(type: NationalResourceType): WorldCommodityState =
        commodities.firstOrNull { it.type == type } ?: WorldCommodityState(type = type)
}
