package com.example.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.LocalShipping
import androidx.compose.material.icons.outlined.Public
import androidx.compose.material.icons.outlined.SwapHoriz
import androidx.compose.material.icons.outlined.WarningAmber
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.R
import com.example.simulation.CommodityMarketState
import com.example.simulation.CommodityPricePoint
import com.example.simulation.CountrySimState
import com.example.simulation.EconomyConfig
import com.example.simulation.MarketSupplyStatus
import com.example.simulation.NationalResourceType
import com.example.simulation.PoliticalConfig
import com.example.simulation.PresidentialDecisionRequest
import com.example.simulation.TradeConfig
import com.example.simulation.TradeStance
import com.example.simulation.WorldMarketState
import com.example.ui.theme.OrbeColors
import java.util.UUID
import kotlin.math.abs
import kotlin.math.roundToInt

private val TradeCoral = Color(0xFFE57373)
private val TradeAmber = Color(0xFFF0B45A)
private val TradeSky = Color(0xFF7AB8F5)

/**
 * Stage 6 "Comércio" tab displayed inside the Country Info Card.
 * Connected strictly to live GameState (CountrySimState.trade + GameState.worldMarket).
 */
@Composable
fun CountryTradeTab(
    countrySim: CountrySimState,
    worldMarket: WorldMarketState,
    countriesById: Map<String, CountrySimState>,
    onExecuteDecision: (PresidentialDecisionRequest) -> Unit,
    modifier: Modifier = Modifier
) {
    val trade = countrySim.trade
    val isPlayer = countrySim.isPlayerCountry
    var selectedCommodity by remember(countrySim.countryId) { mutableStateOf(NationalResourceType.FOOD) }
    var draftTariff by remember(countrySim.countryId, trade.tariffRate) {
        mutableFloatStateOf(trade.tariffRate.toFloat())
    }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .heightIn(max = 360.dp)
            .verticalScroll(rememberScrollState())
            .testTag("country_trade_tab"),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        // 1) Trade Balance & Logistics Hero Summary
        TradeBalanceHeroCard(
            tradeBalance = trade.tradeBalanceLastMonth,
            exportsVal = trade.exportsValueLastMonth,
            importsVal = trade.importsValueLastMonth,
            logisticsUsed = trade.logisticsUsedLastMonth,
            logisticsCap = trade.monthlyLogisticsCapacity,
            shortageCount = trade.shortageCount,
            surplusCount = trade.surplusCount
        )

        // 2) Player Commercial Tariff Control (only for player's controlled nation)
        if (isPlayer) {
            PlayerTariffControlCard(
                currentTariff = trade.tariffRate,
                draftTariff = draftTariff,
                onDraftChange = { draftTariff = it },
                onApplyTariff = { target ->
                    onExecuteDecision(
                        PresidentialDecisionRequest.SetTradeTariffRate(
                            tariffRate = target,
                            decisionKey = "tariff_${countrySim.countryId}_${(target * 1000).roundToInt()}_${UUID.randomUUID().toString().take(6)}"
                        )
                    )
                }
            )
        }

        // 3) 5-Commodity Market Matrix
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(
                text = stringResource(R.string.trade_products_title),
                style = MaterialTheme.typography.labelLarge.copy(fontSize = 11.5.sp, fontWeight = FontWeight.SemiBold),
                color = OrbeColors.TextPrimary
            )
            Text(
                text = stringResource(R.string.trade_world_ref_hint),
                style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                color = OrbeColors.TextSecondary
            )
        }

        for (type in NationalResourceType.entries) {
            val market = trade.marketFor(type)
            val worldComm = worldMarket.commodityFor(type)
            CommodityMarketCard(
                market = market,
                worldPrice = worldComm.referencePrice,
                worldDeltaPct = worldComm.priceDeltaFraction,
                selected = (selectedCommodity == type),
                isPlayer = isPlayer,
                onSelect = { selectedCommodity = type },
                onStanceSelected = { newStance ->
                    onExecuteDecision(
                        PresidentialDecisionRequest.SetCommodityTradeStance(
                            commodityId = type.stableId,
                            stance = newStance,
                            decisionKey = "stance_${countrySim.countryId}_${type.stableId}_${newStance.name}_${UUID.randomUUID().toString().take(6)}"
                        )
                    )
                }
            )
        }

        // 4) Comparative Price History Sparkline for selected commodity
        val selectedSeries = trade.priceHistory[selectedCommodity].orEmpty()
        CommodityPriceHistoryCard(
            commodity = selectedCommodity,
            series = selectedSeries
        )

        // 5) Top Trading Partners
        TradingPartnersCard(partners = trade.topPartners)

        // 6) Recent Transactions & Price Change Events
        RecentTradeLogCard(
            countryId = countrySim.countryId,
            countriesById = countriesById,
            transactions = trade.recentTransactions,
            events = trade.recentEvents
        )

        // Provenance note
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 2.dp, vertical = 2.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp)
        ) {
            Icon(
                imageVector = Icons.Outlined.Info,
                contentDescription = null,
                tint = OrbeColors.TextSecondary.copy(alpha = 0.72f),
                modifier = Modifier.size(13.dp)
            )
            Text(
                text = trade.dataOrigin,
                style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                color = OrbeColors.TextSecondary.copy(alpha = 0.78f),
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun TradeBalanceHeroCard(
    tradeBalance: Double,
    exportsVal: Double,
    importsVal: Double,
    logisticsUsed: Double,
    logisticsCap: Double,
    shortageCount: Int,
    surplusCount: Int
) {
    val balanceColor = when {
        tradeBalance > 0.01 -> OrbeColors.AccentEmerald
        tradeBalance < -0.01 -> TradeCoral
        else -> OrbeColors.TextPrimary
    }
    val utilPct = if (logisticsCap > 1e-6) ((logisticsUsed / logisticsCap) * 100.0).coerceIn(0.0, 100.0) else 0.0

    Surface(
        shape = RoundedCornerShape(12.dp),
        color = OrbeColors.InputSurface,
        border = BorderStroke(1.dp, OrbeColors.PanelBorder.copy(alpha = 0.55f)),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("trade_balance_card")
    ) {
        Column(
            modifier = Modifier.padding(10.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Icon(
                        imageVector = Icons.Outlined.SwapHoriz,
                        contentDescription = stringResource(R.string.trade_balance_label),
                        tint = OrbeColors.AccentGold,
                        modifier = Modifier.size(16.dp)
                    )
                    Text(
                        text = stringResource(R.string.trade_balance_label),
                        style = MaterialTheme.typography.labelLarge.copy(fontSize = 12.sp),
                        color = OrbeColors.TextSecondary
                    )
                }
                Text(
                    text = EconomyConfig.formatOrbes(tradeBalance, signed = true),
                    style = MaterialTheme.typography.labelLarge.copy(fontSize = 14.sp, fontWeight = FontWeight.Bold),
                    color = balanceColor
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                TradeMiniKpi(
                    label = stringResource(R.string.trade_exports_short),
                    value = EconomyConfig.formatOrbes(exportsVal),
                    valueColor = OrbeColors.AccentEmerald,
                    modifier = Modifier.weight(1f)
                )
                TradeMiniKpi(
                    label = stringResource(R.string.trade_imports_short),
                    value = EconomyConfig.formatOrbes(importsVal),
                    valueColor = TradeSky,
                    modifier = Modifier.weight(1f)
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Icon(
                        imageVector = Icons.Outlined.LocalShipping,
                        contentDescription = stringResource(R.string.trade_logistics_label),
                        tint = OrbeColors.TextSecondary,
                        modifier = Modifier.size(13.dp)
                    )
                    Text(
                        text = "${stringResource(R.string.trade_logistics_label)}: ${TradeConfig.formatQuantity(logisticsUsed)}/${TradeConfig.formatQuantity(logisticsCap)} (${utilPct.roundToInt()}%)",
                        style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.5.sp),
                        color = OrbeColors.TextSecondary
                    )
                }
                if (shortageCount > 0 || surplusCount > 0) {
                    Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        if (shortageCount > 0) {
                            AlertBadge(
                                text = "$shortageCount ${stringResource(R.string.trade_shortage_short)}",
                                tint = TradeCoral
                            )
                        }
                        if (surplusCount > 0) {
                            AlertBadge(
                                text = "$surplusCount ${stringResource(R.string.trade_surplus_short)}",
                                tint = OrbeColors.AccentEmerald
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun TradeMiniKpi(
    label: String,
    value: String,
    valueColor: Color,
    modifier: Modifier = Modifier
) {
    Surface(
        shape = RoundedCornerShape(8.dp),
        color = OrbeColors.PanelSurfaceSubtle.copy(alpha = 0.6f),
        modifier = modifier
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 5.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                color = OrbeColors.TextSecondary,
                maxLines = 1
            )
            Text(
                text = value,
                style = MaterialTheme.typography.labelLarge.copy(fontSize = 12.sp, fontWeight = FontWeight.SemiBold),
                color = valueColor,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun PlayerTariffControlCard(
    currentTariff: Double,
    draftTariff: Float,
    onDraftChange: (Float) -> Unit,
    onApplyTariff: (Double) -> Unit
) {
    val roundedDraft = ((draftTariff * 100f).roundToInt() / 100.0)
        .coerceIn(TradeConfig.MIN_TARIFF_RATE, TradeConfig.MAX_TARIFF_RATE)
    val dirty = abs(roundedDraft - currentTariff) >= 0.005

    Surface(
        shape = RoundedCornerShape(12.dp),
        color = OrbeColors.InputSurface,
        border = BorderStroke(1.dp, OrbeColors.AccentGold.copy(alpha = 0.45f)),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("trade_tariff_card")
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = stringResource(R.string.trade_tariff_label),
                    style = MaterialTheme.typography.labelLarge.copy(fontSize = 11.5.sp, fontWeight = FontWeight.SemiBold),
                    color = OrbeColors.TextPrimary
                )
                Text(
                    text = EconomyConfig.formatPercent(roundedDraft),
                    style = MaterialTheme.typography.labelLarge.copy(fontSize = 12.5.sp, fontWeight = FontWeight.Bold),
                    color = OrbeColors.AccentGold
                )
            }
            Slider(
                value = draftTariff,
                onValueChange = onDraftChange,
                valueRange = TradeConfig.MIN_TARIFF_RATE.toFloat()..TradeConfig.MAX_TARIFF_RATE.toFloat(),
                steps = 24,
                colors = SliderDefaults.colors(
                    thumbColor = OrbeColors.AccentGold,
                    activeTrackColor = OrbeColors.AccentGold,
                    inactiveTrackColor = OrbeColors.PanelBorder.copy(alpha = 0.5f)
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(34.dp)
                    .testTag("trade_tariff_slider")
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = if (roundedDraft > 0.12) {
                        stringResource(R.string.trade_tariff_high_hint)
                    } else {
                        stringResource(R.string.trade_tariff_balanced_hint)
                    },
                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                    color = if (roundedDraft > 0.12) TradeAmber else OrbeColors.TextSecondary,
                    modifier = Modifier.weight(1f)
                )
                TextButton(
                    onClick = { onApplyTariff(roundedDraft) },
                    enabled = dirty,
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                    colors = ButtonDefaults.textButtonColors(
                        contentColor = OrbeColors.AccentGold,
                        disabledContentColor = OrbeColors.TextSecondary.copy(alpha = 0.4f)
                    ),
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .testTag("apply_trade_tariff_button")
                ) {
                    Text(
                        text = stringResource(R.string.trade_apply_tariff),
                        style = MaterialTheme.typography.labelLarge.copy(fontSize = 11.5.sp)
                    )
                }
            }
        }
    }
}

@Composable
private fun CommodityMarketCard(
    market: CommodityMarketState,
    worldPrice: Double,
    worldDeltaPct: Double,
    selected: Boolean,
    isPlayer: Boolean,
    onSelect: () -> Unit,
    onStanceSelected: (TradeStance) -> Unit
) {
    val statusColor = when (market.supplyStatus) {
        MarketSupplyStatus.SHORTAGE -> TradeCoral
        MarketSupplyStatus.TIGHT -> TradeAmber
        MarketSupplyStatus.SURPLUS -> OrbeColors.AccentEmerald
        MarketSupplyStatus.BALANCED -> TradeSky
    }
    val deltaArrow = when {
        market.priceDeltaFraction > 0.005 -> "▲"
        market.priceDeltaFraction < -0.005 -> "▼"
        else -> "•"
    }
    val deltaColor = when {
        market.priceDeltaFraction > 0.005 -> TradeAmber
        market.priceDeltaFraction < -0.005 -> OrbeColors.AccentEmerald
        else -> OrbeColors.TextSecondary
    }

    Surface(
        shape = RoundedCornerShape(11.dp),
        color = if (selected) OrbeColors.ButtonSurface else OrbeColors.InputSurface,
        border = BorderStroke(
            1.dp,
            if (selected) OrbeColors.AccentGold.copy(alpha = 0.72f)
            else OrbeColors.PanelBorder.copy(alpha = 0.45f)
        ),
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onSelect)
            .testTag("commodity_card_${market.type.stableId}")
    ) {
        Column(
            modifier = Modifier.padding(9.dp),
            verticalArrangement = Arrangement.spacedBy(5.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    Text(
                        text = market.type.labelPt,
                        style = MaterialTheme.typography.labelLarge.copy(fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold),
                        color = OrbeColors.TextPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = market.type.categoryPt,
                        style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.5.sp),
                        color = OrbeColors.TextSecondary
                    )
                }
                AlertBadge(text = market.supplyStatus.labelPt, tint = statusColor)
            }

            // Domestic vs World price row
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = "${stringResource(R.string.trade_price_dom_short)} ${TradeConfig.formatUnitPrice(market.domesticPrice)} $deltaArrow ${TradeConfig.formatSignedPct(market.priceDeltaFraction)}",
                    style = MaterialTheme.typography.labelMedium.copy(fontSize = 11.sp, fontWeight = FontWeight.Medium),
                    color = deltaColor
                )
                Text(
                    text = "${stringResource(R.string.trade_price_world_short)} ${TradeConfig.formatUnitPrice(worldPrice)} (${TradeConfig.formatSignedPct(worldDeltaPct)})",
                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                    color = TradeSky
                )
            }

            // Production / Consumption / Stock / Net Trade
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = "Prod ${TradeConfig.formatQuantity(market.productionLastMonth)} · Cons ${TradeConfig.formatQuantity(market.desiredConsumptionLastMonth)}",
                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                    color = OrbeColors.TextSecondary
                )
                Text(
                    text = "Est ${TradeConfig.formatQuantity(market.closingStock)} · Saldo ${TradeConfig.formatQuantity(market.netTradeQty, signed = true)}",
                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp, fontWeight = FontWeight.Medium),
                    color = when {
                        market.netTradeQty > 0.05 -> OrbeColors.AccentEmerald
                        market.netTradeQty < -0.05 -> TradeSky
                        else -> OrbeColors.TextSecondary
                    }
                )
            }

            // Real calculated cause line
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                if (market.supplyStatus == MarketSupplyStatus.SHORTAGE) {
                    Icon(
                        imageVector = Icons.Outlined.WarningAmber,
                        contentDescription = stringResource(R.string.trade_shortage_short),
                        tint = TradeCoral,
                        modifier = Modifier.size(12.dp)
                    )
                }
                Text(
                    text = market.lastPriceCausePt,
                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                    color = if (market.supplyStatus == MarketSupplyStatus.SHORTAGE) TradeCoral else OrbeColors.TextSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }

            // Player per-commodity trade stance controls
            if (isPlayer) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    for (stance in TradeStance.entries) {
                        val active = market.stance == stance
                        Surface(
                            onClick = { onStanceSelected(stance) },
                            shape = RoundedCornerShape(8.dp),
                            color = if (active) OrbeColors.AccentGold.copy(alpha = 0.22f) else OrbeColors.PanelSurfaceSubtle.copy(alpha = 0.55f),
                            border = BorderStroke(
                                1.dp,
                                if (active) OrbeColors.AccentGold.copy(alpha = 0.8f) else OrbeColors.PanelBorder.copy(alpha = 0.35f)
                            ),
                            modifier = Modifier
                                .weight(1f)
                                .heightIn(min = 36.dp)
                                .testTag("stance_${market.type.stableId}_${stance.name.lowercase()}")
                        ) {
                            Box(
                                contentAlignment = Alignment.Center,
                                modifier = Modifier.padding(horizontal = 4.dp, vertical = 6.dp)
                            ) {
                                Text(
                                    text = stance.shortLabelPt,
                                    style = MaterialTheme.typography.labelSmall.copy(
                                        fontSize = 10.5.sp,
                                        fontWeight = if (active) FontWeight.SemiBold else FontWeight.Medium
                                    ),
                                    color = if (active) OrbeColors.AccentGold else OrbeColors.TextSecondary,
                                    maxLines = 1
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun CommodityPriceHistoryCard(
    commodity: NationalResourceType,
    series: List<CommodityPricePoint>
) {
    Surface(
        shape = RoundedCornerShape(12.dp),
        color = OrbeColors.InputSurface,
        border = BorderStroke(1.dp, OrbeColors.PanelBorder.copy(alpha = 0.45f)),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("trade_price_history_card")
    ) {
        Column(
            modifier = Modifier.padding(10.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = "${stringResource(R.string.trade_price_history_title)} · ${commodity.labelPt}",
                    style = MaterialTheme.typography.labelLarge.copy(fontSize = 11.5.sp, fontWeight = FontWeight.SemiBold),
                    color = OrbeColors.TextPrimary
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    LegendDot(label = stringResource(R.string.trade_price_dom_short), color = OrbeColors.AccentGold)
                    LegendDot(label = stringResource(R.string.trade_price_world_short), color = TradeSky)
                }
            }

            if (series.size < 2) {
                Text(
                    text = stringResource(R.string.trade_history_empty),
                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.5.sp),
                    color = OrbeColors.TextSecondary
                )
            } else {
                Canvas(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(64.dp)
                ) {
                    val allPrices = series.flatMap { listOf(it.domesticPrice, it.worldPrice) }
                    val minP = (allPrices.minOrNull() ?: 0.1) * 0.94
                    val maxP = (allPrices.maxOrNull() ?: 1.0) * 1.06
                    val span = (maxP - minP).coerceAtLeast(0.05)

                    // Subtle baseline grid
                    drawLine(
                        color = Color.White.copy(alpha = 0.10f),
                        start = Offset(0f, size.height * 0.5f),
                        end = Offset(size.width, size.height * 0.5f),
                        strokeWidth = 1f
                    )

                    val domPath = Path()
                    val worldPath = Path()
                    val stepX = size.width / (series.size - 1).coerceAtLeast(1)
                    series.forEachIndexed { idx, pt ->
                        val x = idx * stepX
                        val yDom = size.height - (((pt.domesticPrice - minP) / span).toFloat().coerceIn(0f, 1f) * size.height)
                        val yWorld = size.height - (((pt.worldPrice - minP) / span).toFloat().coerceIn(0f, 1f) * size.height)
                        if (idx == 0) {
                            domPath.moveTo(x, yDom)
                            worldPath.moveTo(x, yWorld)
                        } else {
                            domPath.lineTo(x, yDom)
                            worldPath.lineTo(x, yWorld)
                        }
                    }

                    drawPath(worldPath, color = TradeSky, style = Stroke(width = 2.dp.toPx(), cap = StrokeCap.Round))
                    drawPath(domPath, color = OrbeColors.AccentGold, style = Stroke(width = 2.4.dp.toPx(), cap = StrokeCap.Round))
                }
                val latest = series.last()
                Text(
                    text = "${PoliticalConfig.formatYearMonthPt(latest.yearMonth)}: ${latest.causePt}",
                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                    color = OrbeColors.TextSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

@Composable
private fun TradingPartnersCard(
    partners: List<com.example.simulation.TradePartnerSummary>
) {
    Surface(
        shape = RoundedCornerShape(12.dp),
        color = OrbeColors.InputSurface,
        border = BorderStroke(1.dp, OrbeColors.PanelBorder.copy(alpha = 0.45f)),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("trade_partners_card")
    ) {
        Column(
            modifier = Modifier.padding(10.dp),
            verticalArrangement = Arrangement.spacedBy(5.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(5.dp)
            ) {
                Icon(
                    imageVector = Icons.Outlined.Public,
                    contentDescription = stringResource(R.string.trade_partners_title),
                    tint = OrbeColors.AccentGold,
                    modifier = Modifier.size(14.dp)
                )
                Text(
                    text = stringResource(R.string.trade_partners_title),
                    style = MaterialTheme.typography.labelLarge.copy(fontSize = 11.5.sp, fontWeight = FontWeight.SemiBold),
                    color = OrbeColors.TextPrimary
                )
            }

            if (partners.isEmpty()) {
                Text(
                    text = stringResource(R.string.trade_partners_empty),
                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.5.sp),
                    color = OrbeColors.TextSecondary
                )
            } else {
                partners.take(5).forEachIndexed { idx, p ->
                    if (idx > 0) {
                        HorizontalDivider(color = OrbeColors.PanelBorder.copy(alpha = 0.25f))
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            text = p.partnerName,
                            style = MaterialTheme.typography.bodyMedium.copy(fontSize = 11.5.sp),
                            color = OrbeColors.TextPrimary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f)
                        )
                        Spacer(Modifier.width(6.dp))
                        Text(
                            text = EconomyConfig.formatOrbes(p.netBalance, signed = true),
                            style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.5.sp, fontWeight = FontWeight.SemiBold),
                            color = if (p.netBalance >= 0.0) OrbeColors.AccentEmerald else TradeCoral
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun RecentTradeLogCard(
    countryId: String,
    countriesById: Map<String, CountrySimState>,
    transactions: List<com.example.simulation.TradeTransaction>,
    events: List<com.example.simulation.TradeEventRecord>
) {
    Surface(
        shape = RoundedCornerShape(12.dp),
        color = OrbeColors.InputSurface,
        border = BorderStroke(1.dp, OrbeColors.PanelBorder.copy(alpha = 0.45f)),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("trade_log_card")
    ) {
        Column(
            modifier = Modifier.padding(10.dp),
            verticalArrangement = Arrangement.spacedBy(5.dp)
        ) {
            Text(
                text = stringResource(R.string.trade_log_title),
                style = MaterialTheme.typography.labelLarge.copy(fontSize = 11.5.sp, fontWeight = FontWeight.SemiBold),
                color = OrbeColors.TextPrimary
            )

            if (transactions.isEmpty() && events.isEmpty()) {
                Text(
                    text = stringResource(R.string.trade_log_empty),
                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.5.sp),
                    color = OrbeColors.TextSecondary
                )
            } else {
                events.take(3).forEach { ev ->
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "${PoliticalConfig.formatYearMonthPt(ev.yearMonth)} · ${ev.titlePt}",
                                style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.5.sp, fontWeight = FontWeight.Medium),
                                color = OrbeColors.TextPrimary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = ev.causePt,
                                style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.5.sp),
                                color = OrbeColors.TextSecondary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        Text(
                            text = TradeConfig.formatSignedPct(ev.priceDeltaFraction),
                            style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp, fontWeight = FontWeight.SemiBold),
                            color = if (ev.priceDeltaFraction > 0.0) TradeAmber else OrbeColors.AccentEmerald
                        )
                    }
                }

                if (events.isNotEmpty() && transactions.isNotEmpty()) {
                    HorizontalDivider(color = OrbeColors.PanelBorder.copy(alpha = 0.3f))
                }

                transactions.take(4).forEach { tx ->
                    val isExport = tx.sellerId == countryId
                    val partnerId = if (isExport) tx.buyerId else tx.sellerId
                    val partnerName = countriesById[partnerId]?.displayName ?: partnerId
                    val dirLabel = if (isExport) "EXP" else "IMP"
                    val dirColor = if (isExport) OrbeColors.AccentEmerald else TradeSky
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "${PoliticalConfig.formatYearMonthPt(tx.yearMonth)} · $dirLabel ${tx.commodity.labelPt} (${TradeConfig.formatQuantity(tx.quantity)}) · $partnerName",
                            style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                            color = OrbeColors.TextMeta,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f)
                        )
                        Spacer(Modifier.width(4.dp))
                        Text(
                            text = EconomyConfig.formatOrbes(if (isExport) tx.goodsValue else -tx.totalPaidByBuyer, signed = true),
                            style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp, fontWeight = FontWeight.SemiBold),
                            color = dirColor
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun AlertBadge(text: String, tint: Color) {
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(6.dp))
            .background(tint.copy(alpha = 0.16f))
            .padding(horizontal = 6.dp, vertical = 2.dp)
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.5.sp, fontWeight = FontWeight.SemiBold),
            color = tint,
            maxLines = 1
        )
    }
}

@Composable
private fun LegendDot(label: String, color: Color) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(3.dp)
    ) {
        Box(
            modifier = Modifier
                .size(6.dp)
                .clip(CircleShape)
                .background(color)
        )
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.5.sp),
            color = OrbeColors.TextSecondary
        )
    }
}
