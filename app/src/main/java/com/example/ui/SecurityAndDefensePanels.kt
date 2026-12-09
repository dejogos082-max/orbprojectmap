package com.example.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material.icons.outlined.GppGood
import androidx.compose.material.icons.outlined.WarningAmber
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.R
import com.example.simulation.CountrySimState
import com.example.simulation.DiplomacyConfig
import com.example.simulation.DiplomacyWorldState
import com.example.simulation.EconomyConfig
import com.example.simulation.EconomySystem
import com.example.simulation.GovernmentCatalog
import com.example.simulation.GovernmentConfig
import com.example.simulation.GovernmentSystem
import com.example.simulation.MinistryId
import com.example.simulation.NationalResourceType
import com.example.simulation.PoliticalConfig
import com.example.simulation.PopulationConfig
import com.example.simulation.PresidentialDecisionRequest
import com.example.simulation.ResourceState
import com.example.simulation.TradeConfig
import com.example.simulation.TradeStance
import com.example.simulation.WorldMarketState
import com.example.ui.theme.OrbeColors
import java.util.Locale
import java.util.UUID
import kotlin.math.max
import kotlin.math.roundToInt

private val TacticalSky = Color(0xFF7AB8F5)

/**
 * ZERO-SCROLL "Recursos" module panel:
 * 3 compact iOS sub-pages: Estoques | Energia | Comércio (with horizontal commodity pager).
 */
@Composable
fun PlayerResourcesPanel(
    countrySim: CountrySimState,
    worldMarket: WorldMarketState,
    countriesById: Map<String, CountrySimState>,
    onExecuteDecision: (PresidentialDecisionRequest) -> Unit,
    modifier: Modifier = Modifier
) {
    var subTab by remember { mutableIntStateOf(0) }
    var tradePage by remember { mutableIntStateOf(0) }
    var draftTariff by remember(countrySim.countryId, countrySim.trade.tariffRate) {
        mutableFloatStateOf(countrySim.trade.tariffRate.toFloat())
    }
    val energyPolicies = remember {
        listOfNotNull(
            GovernmentCatalog.getById("policy_energy_expansion"),
            GovernmentCatalog.getById("policy_production_incentive")
        )
    }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .testTag("hud_panel_recursos"),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        TacticalSubTabStrip(
            tabs = listOf(
                stringResource(R.string.hud_res_tab_stocks) to "res_subtab_stocks",
                stringResource(R.string.hud_res_tab_energy) to "res_subtab_energy",
                stringResource(R.string.hud_subtab_trade_market) to "res_subtab_trade"
            ),
            selectedIndex = subTab,
            onSelect = { subTab = it }
        )

        when (subTab) {
            0 -> {
                // 5 strategic resources arranged cleanly in 2+2+1 compact iOS widgets (zero scroll)
                val resources = countrySim.economy.resources
                val allRes = NationalResourceType.entries.map { resType ->
                    resources.firstOrNull { it.type == resType } ?: ResourceState(
                        type = resType,
                        stock = 0.0,
                        monthlyProduction = 0.0,
                        monthlyConsumption = 0.0
                    )
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    CompactResourceWidget(allRes[0], Modifier.weight(1f))
                    CompactResourceWidget(allRes[1], Modifier.weight(1f))
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    CompactResourceWidget(allRes[2], Modifier.weight(1f))
                    CompactResourceWidget(allRes[3], Modifier.weight(1f))
                }
                if (allRes.size > 4) {
                    CompactResourceWidget(allRes[4], Modifier.fillMaxWidth())
                }
            }
            1 -> {
                // Energy Ministry + 2 Production/Energy Policies (fits cleanly without scroll)
                CompactMinistryWidgetRow(
                    ministryId = MinistryId.ENERGY_ENVIRONMENT,
                    countrySim = countrySim,
                    onExecuteDecision = onExecuteDecision
                )
                energyPolicies.forEach { policy ->
                    CompactPolicyWidgetCard(
                        policy = policy,
                        countrySim = countrySim,
                        onExecuteDecision = onExecuteDecision
                    )
                }
            }
            else -> {
                // Zero-scroll Trade & Market: Page 0 (Balance + Tariff), Pages 1..3 (Commodities 2 per page)
                val trade = countrySim.trade
                val commodities = NationalResourceType.entries.toList()
                val totalTradePages = 1 + ((commodities.size + 1) / 2)

                if (tradePage == 0) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        IosCompactKpiTile(
                            label = stringResource(R.string.trade_balance_label),
                            value = EconomyConfig.formatOrbes(trade.tradeBalanceLastMonth, signed = true),
                            subValue = "Exp ${EconomyConfig.formatOrbes(trade.exportsValueLastMonth)} · Imp ${EconomyConfig.formatOrbes(trade.importsValueLastMonth)}",
                            accent = if (trade.tradeBalanceLastMonth >= 0.0) OrbeColors.AccentEmerald else OrbeColors.IosCoral,
                            modifier = Modifier.weight(1.3f)
                        )
                        IosCompactKpiTile(
                            label = stringResource(R.string.trade_logistics_label),
                            value = "${trade.logisticsUsedLastMonth.roundToInt()}/${trade.monthlyLogisticsCapacity.roundToInt()}",
                            subValue = "${trade.surplusCount} exc. · ${trade.shortageCount} esc.",
                            accent = OrbeColors.AccentGold,
                            modifier = Modifier.weight(0.9f)
                        )
                    }

                    // Compact Tariff Slider
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = OrbeColors.IosWidgetTile,
                        border = BorderStroke(0.9.dp, OrbeColors.AccentGold.copy(alpha = 0.5f)),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = stringResource(R.string.trade_tariff_label),
                                    style = MaterialTheme.typography.labelLarge.copy(fontSize = 11.5.sp),
                                    color = OrbeColors.TextPrimary
                                )
                                Text(
                                    text = EconomyConfig.formatPercent(draftTariff.toDouble()),
                                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 12.sp, fontWeight = FontWeight.Bold),
                                    color = OrbeColors.AccentGold
                                )
                            }
                            Slider(
                                value = draftTariff,
                                onValueChange = { draftTariff = it },
                                onValueChangeFinished = {
                                    onExecuteDecision(
                                        PresidentialDecisionRequest.SetTradeTariffRate(
                                            tariffRate = draftTariff.toDouble(),
                                            decisionKey = "tariff_${countrySim.countryId}_${(draftTariff * 1000).roundToInt()}_${UUID.randomUUID().toString().take(6)}"
                                        )
                                    )
                                },
                                valueRange = TradeConfig.MIN_TARIFF_RATE.toFloat()..TradeConfig.MAX_TARIFF_RATE.toFloat(),
                                colors = SliderDefaults.colors(
                                    thumbColor = OrbeColors.AccentGold,
                                    activeTrackColor = OrbeColors.AccentGold,
                                    inactiveTrackColor = OrbeColors.PanelBorder
                                ),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(28.dp)
                                    .testTag("trade_tariff_slider")
                            )
                            Text(
                                text = if (draftTariff > 0.18f) {
                                    stringResource(R.string.trade_tariff_high_hint)
                                } else {
                                    stringResource(R.string.trade_tariff_balanced_hint)
                                },
                                style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                                color = OrbeColors.TextSecondary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                } else {
                    val startIdx = (tradePage - 1) * 2
                    val slice = commodities.drop(startIdx).take(2)
                    slice.forEach { resType ->
                        val market = trade.marketFor(resType)
                        val worldComm = worldMarket.commodityFor(resType)
                        CompactCommodityStanceCard(
                            resType = resType,
                            domesticPrice = market.domesticPrice,
                            worldPrice = worldComm.referencePrice,
                            currentStance = market.stance,
                            onSelectStance = { newStance ->
                                onExecuteDecision(
                                    PresidentialDecisionRequest.SetCommodityTradeStance(
                                        commodityId = resType.stableId,
                                        stance = newStance,
                                        decisionKey = "stance_${countrySim.countryId}_${resType.stableId}_${newStance.name}_${UUID.randomUUID().toString().take(6)}"
                                    )
                                )
                            }
                        )
                    }
                }

                IosPagerBar(
                    currentPage = tradePage,
                    totalPages = totalTradePages,
                    onPageChange = { tradePage = it },
                    testTagPrefix = "res_trade"
                )
            }
        }
    }
}

/**
 * ZERO-SCROLL "Segurança" module panel:
 * Page 1: 2×2 Security KPIs + Social Pressure pill + Internal Security Ministry priority.
 * Page 2: 2 Internal Security Policies + top 3 stability drivers.
 */
@Composable
fun PlayerSecurityPanel(
    countrySim: CountrySimState,
    onExecuteDecision: (PresidentialDecisionRequest) -> Unit,
    modifier: Modifier = Modifier
) {
    var page by remember { mutableIntStateOf(0) }
    val pol = countrySim.government.political
    val pop = countrySim.populationState
    val securityPolicies = remember {
        GovernmentCatalog.policiesForMinistry(MinistryId.INTERNAL_SECURITY)
    }

    val publicOrderIndex = remember(pol.stability, pol.governmentTrust, pop.povertyRate, pop.unemploymentRate) {
        val povertyPenalty = pop.povertyRate * 0.25
        val unempPenalty = (pop.unemploymentRate * 100.0) * 0.65
        (pol.stability * 0.58 + pol.governmentTrust * 0.42 - povertyPenalty * 0.35 - unempPenalty * 0.25)
            .coerceIn(0.0, 100.0)
    }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .testTag("hud_panel_seguranca"),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        if (page == 0) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                IosCompactKpiTile(
                    label = stringResource(R.string.hud_sec_public_order),
                    value = GovernmentConfig.formatIndex(publicOrderIndex),
                    accent = indexColor(publicOrderIndex),
                    modifier = Modifier.weight(1f)
                )
                IosCompactKpiTile(
                    label = stringResource(R.string.gov_stability),
                    value = GovernmentConfig.formatIndex(pol.stability),
                    accent = indexColor(pol.stability),
                    modifier = Modifier.weight(1f)
                )
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                IosCompactKpiTile(
                    label = stringResource(R.string.pol_trust),
                    value = PoliticalConfig.formatIndex(pol.governmentTrust),
                    accent = TacticalSky,
                    modifier = Modifier.weight(1f)
                )
                IosCompactKpiTile(
                    label = stringResource(R.string.pol_legitimacy),
                    value = PoliticalConfig.formatIndex(pol.institutionalLegitimacy),
                    accent = OrbeColors.AccentGold,
                    modifier = Modifier.weight(1f)
                )
            }

            Surface(
                shape = RoundedCornerShape(12.dp),
                color = OrbeColors.IosWidgetTile,
                border = BorderStroke(0.8.dp, OrbeColors.IosGlassHairline.copy(alpha = 0.45f)),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(5.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.GppGood,
                            contentDescription = null,
                            tint = OrbeColors.AccentGold,
                            modifier = Modifier.size(15.dp)
                        )
                        Text(
                            text = stringResource(R.string.hud_sec_social_pressure),
                            style = MaterialTheme.typography.labelLarge.copy(fontSize = 11.sp),
                            color = OrbeColors.TextMeta
                        )
                    }
                    Text(
                        text = "${stringResource(R.string.soc_poverty)} ${PopulationConfig.formatPovertyPercent(pop.povertyRate)} · Des. ${PopulationConfig.formatPercent(pop.unemploymentRate)}",
                        style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                        color = if (pop.povertyRate > 25.0 || pop.unemploymentRate > 0.12) OrbeColors.IosCoral else OrbeColors.TextSecondary
                    )
                }
            }

            CompactMinistryWidgetRow(
                ministryId = MinistryId.INTERNAL_SECURITY,
                countrySim = countrySim,
                onExecuteDecision = onExecuteDecision
            )
        } else {
            securityPolicies.take(2).forEach { policy ->
                CompactPolicyWidgetCard(
                    policy = policy,
                    countrySim = countrySim,
                    onExecuteDecision = onExecuteDecision
                )
            }

            val recentFactors = pol.recentFactors.take(2)
            if (recentFactors.isNotEmpty()) {
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = OrbeColors.IosWidgetTile,
                    border = BorderStroke(0.8.dp, OrbeColors.IosGlassHairline.copy(alpha = 0.45f)),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Text(
                            text = stringResource(R.string.pol_factors_title),
                            style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.5.sp, fontWeight = FontWeight.SemiBold),
                            color = OrbeColors.TextSecondary
                        )
                        recentFactors.forEach { factor ->
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text(
                                    text = factor.labelPt,
                                    style = MaterialTheme.typography.bodyMedium.copy(fontSize = 11.sp),
                                    color = OrbeColors.TextMeta,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f)
                                )
                                Text(
                                    text = PoliticalConfig.formatSignedDelta(factor.impact),
                                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.5.sp, fontWeight = FontWeight.Bold),
                                    color = if (factor.impact >= 0.0) OrbeColors.AccentEmerald else OrbeColors.IosCoral
                                )
                            }
                        }
                    }
                }
            }
        }

        IosPagerBar(
            currentPage = page,
            totalPages = 2,
            onPageChange = { page = it },
            testTagPrefix = "sec"
        )
    }
}

/**
 * ZERO-SCROLL "Finanças" module panel:
 * 3 compact iOS tabs: Tesouro & Impostos | Orçamento Mensal | Política Fiscal (paginated).
 */
@Composable
fun PlayerFinancePanel(
    countrySim: CountrySimState,
    onSetPlayerTaxRate: (Double) -> Unit,
    onExecuteDecision: (PresidentialDecisionRequest) -> Unit,
    modifier: Modifier = Modifier
) {
    var subTab by remember { mutableIntStateOf(0) }
    var fiscalPage by remember { mutableIntStateOf(0) }
    val econ = countrySim.economy
    var sliderRate by remember(countrySim.countryId, econ.taxRate) {
        mutableFloatStateOf(econ.taxRate.toFloat())
    }
    val fiscalPolicies = remember {
        listOfNotNull(
            GovernmentCatalog.getById("policy_fiscal_containment"),
            GovernmentCatalog.getById("policy_employment_support"),
            GovernmentCatalog.getById("policy_admin_efficiency")
        )
    }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .testTag("hud_panel_financas"),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        TacticalSubTabStrip(
            tabs = listOf(
                stringResource(R.string.hud_fin_tab_treasury) to "fin_subtab_treasury",
                stringResource(R.string.hud_fin_tab_budget) to "fin_subtab_budget",
                stringResource(R.string.hud_fin_tab_fiscal) to "fin_subtab_fiscal"
            ),
            selectedIndex = subTab,
            onSelect = { subTab = it }
        )

        when (subTab) {
            0 -> {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    IosCompactKpiTile(
                        label = stringResource(R.string.econ_gdp),
                        value = EconomyConfig.formatOrbes(econ.gdp),
                        subValue = "${stringResource(R.string.econ_real_growth)} ${EconomyConfig.formatPercent(econ.economicGrowthRate, signed = true)}",
                        accent = if (econ.economicGrowthRate >= 0.0) OrbeColors.AccentEmerald else OrbeColors.IosCoral,
                        modifier = Modifier.weight(1f)
                    )
                    IosCompactKpiTile(
                        label = stringResource(R.string.econ_treasury),
                        value = EconomyConfig.formatOrbes(econ.treasury),
                        subValue = "${EconomyConfig.formatOrbes(econ.budgetBalance, signed = true)}/m",
                        accent = OrbeColors.AccentGold,
                        modifier = Modifier.weight(1f)
                    )
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    IosCompactKpiTile(
                        label = stringResource(R.string.econ_public_debt),
                        value = EconomyConfig.formatOrbes(econ.publicDebt),
                        subValue = String.format(Locale.US, "%.0f%% PIB", econ.debtToGdpRatio * 100.0),
                        accent = if (econ.debtToGdpRatio <= 0.85) OrbeColors.TextPrimary else OrbeColors.IosCoral,
                        modifier = Modifier.weight(1f)
                    )
                    IosCompactKpiTile(
                        label = stringResource(R.string.econ_inflation),
                        value = EconomyConfig.formatPercent(econ.inflationRate),
                        subValue = "Juros ${EconomyConfig.formatPercent(econ.debtInterestRate)}",
                        accent = if (econ.inflationRate <= 0.06) OrbeColors.TextPrimary else OrbeColors.IosCoral,
                        modifier = Modifier.weight(1f)
                    )
                }

                // Interactive Tax Rate Widget
                val govModifiers = GovernmentSystem.computeEconomicModifiers(countrySim.government)
                val previewRev = EconomySystem.previewMonthlyRevenue(econ, sliderRate.toDouble(), govModifiers)
                val previewBal = previewRev.total - econ.expenses.total
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = OrbeColors.IosWidgetTile,
                    border = BorderStroke(0.9.dp, OrbeColors.AccentGold.copy(alpha = 0.55f)),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp),
                        verticalArrangement = Arrangement.spacedBy(3.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = stringResource(R.string.econ_tax_rate),
                                style = MaterialTheme.typography.labelLarge.copy(fontSize = 11.5.sp),
                                color = OrbeColors.TextPrimary
                            )
                            Text(
                                text = EconomyConfig.formatPercent(sliderRate.toDouble()),
                                style = MaterialTheme.typography.labelSmall.copy(fontSize = 12.5.sp, fontWeight = FontWeight.Bold),
                                color = OrbeColors.AccentGold
                            )
                        }
                        Slider(
                            value = sliderRate,
                            onValueChange = { sliderRate = it },
                            onValueChangeFinished = { onSetPlayerTaxRate(sliderRate.toDouble()) },
                            valueRange = EconomyConfig.MIN_TAX_RATE.toFloat()..EconomyConfig.MAX_TAX_RATE.toFloat(),
                            colors = SliderDefaults.colors(
                                thumbColor = OrbeColors.AccentGold,
                                activeTrackColor = OrbeColors.AccentGold,
                                inactiveTrackColor = OrbeColors.PanelBorder
                            ),
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(26.dp)
                                .testTag("economy_tax_slider")
                        )
                        Text(
                            text = "Receita est.: ${EconomyConfig.formatOrbes(previewRev.total)} · Saldo: ${EconomyConfig.formatOrbes(previewBal, signed = true)}/m",
                            style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                            color = if (previewBal >= 0.0) OrbeColors.AccentEmerald else OrbeColors.IosCoral,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }

            1 -> {
                // Side-by-side Revenue vs Expenses widgets (ZERO scroll!)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(7.dp)
                ) {
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = OrbeColors.IosWidgetTile,
                        border = BorderStroke(0.8.dp, OrbeColors.AccentEmerald.copy(alpha = 0.45f)),
                        modifier = Modifier.weight(1f)
                    ) {
                        Column(
                            modifier = Modifier.padding(horizontal = 9.dp, vertical = 8.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Text(
                                text = stringResource(R.string.econ_revenue_title),
                                style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                                color = OrbeColors.TextSecondary
                            )
                            Text(
                                text = EconomyConfig.formatOrbes(econ.revenue.total),
                                style = MaterialTheme.typography.titleMedium.copy(fontSize = 14.sp, fontWeight = FontWeight.Bold),
                                color = OrbeColors.AccentEmerald
                            )
                            BudgetMiniLine("Atividade", econ.revenue.economicActivity)
                            BudgetMiniLine("Consumo", econ.revenue.consumption)
                            BudgetMiniLine("Recursos", econ.revenue.naturalResources)
                            BudgetMiniLine("Outras", econ.revenue.other)
                        }
                    }

                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = OrbeColors.IosWidgetTile,
                        border = BorderStroke(0.8.dp, OrbeColors.IosCoral.copy(alpha = 0.45f)),
                        modifier = Modifier.weight(1f)
                    ) {
                        Column(
                            modifier = Modifier.padding(horizontal = 9.dp, vertical = 8.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Text(
                                text = stringResource(R.string.econ_expenses_title),
                                style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                                color = OrbeColors.TextSecondary
                            )
                            Text(
                                text = EconomyConfig.formatOrbes(econ.expenses.total),
                                style = MaterialTheme.typography.titleMedium.copy(fontSize = 14.sp, fontWeight = FontWeight.Bold),
                                color = OrbeColors.IosCoral
                            )
                            BudgetMiniLine("Adm/Serv.", econ.expenses.publicAdministration + econ.expenses.basicServices)
                            BudgetMiniLine("Infra", econ.expenses.infrastructureMaintenance)
                            BudgetMiniLine("Defesa", econ.expenses.defenseAggregate)
                            BudgetMiniLine("Juros/Out.", econ.expenses.debtInterest + econ.expenses.other)
                        }
                    }
                }
            }

            else -> {
                // Fiscal Ministry + Paginated Fiscal Policies (2 pages, zero scroll)
                if (fiscalPage == 0) {
                    CompactMinistryWidgetRow(
                        ministryId = MinistryId.ECONOMY_FINANCE,
                        countrySim = countrySim,
                        onExecuteDecision = onExecuteDecision
                    )
                    fiscalPolicies.firstOrNull()?.let { policy ->
                        CompactPolicyWidgetCard(
                            policy = policy,
                            countrySim = countrySim,
                            onExecuteDecision = onExecuteDecision
                        )
                    }
                } else {
                    fiscalPolicies.drop(1).take(2).forEach { policy ->
                        CompactPolicyWidgetCard(
                            policy = policy,
                            countrySim = countrySim,
                            onExecuteDecision = onExecuteDecision
                        )
                    }
                }
                IosPagerBar(
                    currentPage = fiscalPage,
                    totalPages = 2,
                    onPageChange = { fiscalPage = it },
                    testTagPrefix = "fin_fiscal"
                )
            }
        }
    }
}

/**
 * ZERO-SCROLL "Defesa Nacional" module panel:
 * Page 1: 2×2 Defense KPIs + Defense Ministry priority.
 * Page 2: 2 Defense Policies + Active Alliances / External Tensions compact summary.
 */
@Composable
fun PlayerDefensePanel(
    countrySim: CountrySimState,
    diplomacy: DiplomacyWorldState,
    countriesById: Map<String, CountrySimState>,
    onExecuteDecision: (PresidentialDecisionRequest) -> Unit,
    onSelectCountryOnMap: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    var page by remember { mutableIntStateOf(0) }
    val defensePolicies = remember {
        GovernmentCatalog.policiesForMinistry(MinistryId.DEFENSE)
    }
    val defenseMinistry = countrySim.government.ministryState(MinistryId.DEFENSE)
    val defenseBudgetMonthly = defenseMinistry?.allocatedBudgetMonthly
        ?: countrySim.economy.expenses.defenseAggregate
    val monthlyGdp = max(countrySim.economy.gdp, EconomyConfig.MIN_GDP_MILLIONS) / 12.0
    val defenseGdpShare = (defenseBudgetMonthly / monthlyGdp).coerceIn(0.0, 0.25)

    val hasModernization = countrySim.government.activePolicyIds.contains("policy_defense_modernization")
    val hasBorderSurveillance = countrySim.government.activePolicyIds.contains("policy_border_surveillance")
    val readinessIndex = remember(defenseGdpShare, countrySim.government.stability, hasModernization, hasBorderSurveillance) {
        val budgetScore = (defenseGdpShare / 0.032) * 56.0
        val stabilityScore = countrySim.government.stability * 0.28
        val doctrineBonus = (if (hasModernization) 10.0 else 0.0) + (if (hasBorderSurveillance) 7.0 else 0.0)
        (budgetScore + stabilityScore + doctrineBonus).coerceIn(12.0, 100.0)
    }

    val activeAlliances = remember(diplomacy.treaties, countrySim.countryId) {
        diplomacy.activeTreatiesFor(countrySim.countryId)
            .filter { it.type.isAllianceClass }
    }
    val tenseRelations = remember(diplomacy.relations, countrySim.countryId) {
        diplomacy.relations.values
            .filter { it.involves(countrySim.countryId) && it.tension >= 38.0 }
            .sortedByDescending { it.tension }
            .take(2)
    }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .testTag("hud_panel_defesa"),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        if (page == 0) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                IosCompactKpiTile(
                    label = stringResource(R.string.hud_def_readiness),
                    value = GovernmentConfig.formatIndex(readinessIndex),
                    accent = indexColor(readinessIndex),
                    modifier = Modifier.weight(1f)
                )
                IosCompactKpiTile(
                    label = stringResource(R.string.hud_def_budget_monthly),
                    value = EconomyConfig.formatOrbes(defenseBudgetMonthly),
                    accent = OrbeColors.AccentGold,
                    modifier = Modifier.weight(1f)
                )
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                IosCompactKpiTile(
                    label = stringResource(R.string.hud_def_gdp_share),
                    value = EconomyConfig.formatPercent(defenseGdpShare),
                    accent = TacticalSky,
                    modifier = Modifier.weight(1f)
                )
                IosCompactKpiTile(
                    label = stringResource(R.string.hud_def_alliances_count),
                    value = "${activeAlliances.size}",
                    accent = OrbeColors.AccentEmerald,
                    modifier = Modifier.weight(1f)
                )
            }

            CompactMinistryWidgetRow(
                ministryId = MinistryId.DEFENSE,
                countrySim = countrySim,
                onExecuteDecision = onExecuteDecision
            )
        } else {
            defensePolicies.take(2).forEach { policy ->
                CompactPolicyWidgetCard(
                    policy = policy,
                    countrySim = countrySim,
                    onExecuteDecision = onExecuteDecision
                )
            }

            // Compact Alliance / Tension Alert Banner
            if (activeAlliances.isNotEmpty()) {
                val topTreaty = activeAlliances.first()
                val partnerId = topTreaty.otherCountry(countrySim.countryId)
                val partnerName = countriesById[partnerId]?.displayName ?: partnerId
                Surface(
                    onClick = { onSelectCountryOnMap(partnerId) },
                    shape = RoundedCornerShape(11.dp),
                    color = OrbeColors.IosWidgetTile,
                    border = BorderStroke(0.9.dp, OrbeColors.AccentEmerald.copy(alpha = 0.55f)),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Filled.Shield,
                                contentDescription = null,
                                tint = OrbeColors.AccentEmerald,
                                modifier = Modifier.size(14.dp)
                            )
                            Text(
                                text = partnerName,
                                style = MaterialTheme.typography.labelLarge.copy(fontSize = 11.5.sp),
                                color = OrbeColors.TextPrimary
                            )
                        }
                        Text(
                            text = "${topTreaty.type.shortLabelPt} · ${topTreaty.remainingMonths}m",
                            style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                            color = OrbeColors.AccentEmerald
                        )
                    }
                }
            } else if (tenseRelations.isNotEmpty()) {
                val topTension = tenseRelations.first()
                val otherId = topTension.otherCountry(countrySim.countryId)
                val otherName = countriesById[otherId]?.displayName ?: otherId
                Surface(
                    onClick = { onSelectCountryOnMap(otherId) },
                    shape = RoundedCornerShape(11.dp),
                    color = OrbeColors.IosWidgetTile,
                    border = BorderStroke(0.9.dp, OrbeColors.IosCoral.copy(alpha = 0.55f)),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.WarningAmber,
                                contentDescription = null,
                                tint = OrbeColors.IosCoral,
                                modifier = Modifier.size(14.dp)
                            )
                            Text(
                                text = otherName,
                                style = MaterialTheme.typography.labelLarge.copy(fontSize = 11.5.sp),
                                color = OrbeColors.TextPrimary
                            )
                        }
                        Text(
                            text = "Tensão ${DiplomacyConfig.formatIndex(topTension.tension)}",
                            style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                            color = OrbeColors.IosCoral
                        )
                    }
                }
            }
        }

        IosPagerBar(
            currentPage = page,
            totalPages = 2,
            onPageChange = { page = it },
            testTagPrefix = "def"
        )
    }
}

// ---- Reusable iOS Frosted-Glass Sub-Components ----

@Composable
internal fun TacticalSubTabStrip(
    tabs: List<Pair<String, String>>,
    selectedIndex: Int,
    onSelect: (Int) -> Unit
) {
    BoxWithConstraints(modifier = Modifier.fillMaxWidth()) {
        val isCompact = maxWidth < 320.dp
        Surface(
            shape = RoundedCornerShape(11.dp),
            color = OrbeColors.InputSurface,
            border = BorderStroke(0.8.dp, OrbeColors.IosGlassHairline.copy(alpha = 0.55f)),
            modifier = Modifier.fillMaxWidth()
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(2.dp),
                horizontalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                tabs.forEachIndexed { idx, (label, tag) ->
                    val selected = idx == selectedIndex
                    Surface(
                        onClick = { onSelect(idx) },
                        shape = RoundedCornerShape(9.dp),
                        color = if (selected) OrbeColors.AccentCyan.copy(alpha = 0.22f) else Color.Transparent,
                        border = if (selected) BorderStroke(0.9.dp, OrbeColors.AccentCyanBright.copy(alpha = 0.85f)) else null,
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = if (isCompact) 29.dp else 32.dp)
                            .testTag(tag)
                    ) {
                        Box(
                            modifier = Modifier.padding(
                                horizontal = if (isCompact) 2.dp else 4.dp,
                                vertical = 4.dp
                            ),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = label,
                                style = MaterialTheme.typography.labelLarge.copy(
                                    fontSize = if (isCompact) 9.5.sp else 10.5.sp,
                                    fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium
                                ),
                                color = if (selected) OrbeColors.AccentCyanBright else OrbeColors.TextSecondary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun CompactResourceWidget(
    resState: ResourceState,
    modifier: Modifier = Modifier
) {
    val net = resState.netMonthlyFlow
    val ratio = if (resState.monthlyConsumption > 0.01) {
        (resState.monthlyProduction / resState.monthlyConsumption).toFloat().coerceIn(0f, 1.5f) / 1.5f
    } else {
        1f
    }
    Surface(
        shape = RoundedCornerShape(12.dp),
        color = OrbeColors.IosWidgetTile,
        border = BorderStroke(0.75.dp, OrbeColors.IosGlassHairline.copy(alpha = 0.45f)),
        modifier = modifier
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 5.dp),
            verticalArrangement = Arrangement.spacedBy(3.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = resState.type.labelPt,
                    style = MaterialTheme.typography.labelLarge.copy(fontSize = 11.sp),
                    color = OrbeColors.TextPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                Spacer(Modifier.width(4.dp))
                Text(
                    text = "${String.format(Locale.US, "%.0f", resState.stock)} ${resState.type.unitLabel}",
                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.5.sp, fontWeight = FontWeight.Bold),
                    color = OrbeColors.AccentGold
                )
            }
            LinearProgressIndicator(
                progress = { ratio },
                color = if (net >= 0.0) OrbeColors.AccentEmerald else OrbeColors.IosCoral,
                trackColor = OrbeColors.PanelBorder.copy(alpha = 0.35f),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(3.dp)
                    .clip(RoundedCornerShape(3.dp))
            )
            val sign = if (net > 0.05) "+" else ""
            Text(
                text = "$sign${String.format(Locale.US, "%.1f", net)}/mês",
                style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.sp, fontWeight = FontWeight.Medium),
                color = if (net >= 0.0) OrbeColors.AccentEmerald else OrbeColors.IosCoral
            )
        }
    }
}

@Composable
private fun CompactCommodityStanceCard(
    resType: NationalResourceType,
    domesticPrice: Double,
    worldPrice: Double,
    currentStance: TradeStance,
    onSelectStance: (TradeStance) -> Unit
) {
    Surface(
        shape = RoundedCornerShape(12.dp),
        color = OrbeColors.IosWidgetTile,
        border = BorderStroke(0.75.dp, OrbeColors.IosGlassHairline.copy(alpha = 0.45f)),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 9.dp, vertical = 6.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = resType.labelPt,
                    style = MaterialTheme.typography.labelLarge.copy(fontSize = 11.5.sp, fontWeight = FontWeight.SemiBold),
                    color = OrbeColors.TextPrimary
                )
                Text(
                    text = "Nac. ${String.format(Locale.US, "%.1f", domesticPrice)} · Mund. ${String.format(Locale.US, "%.1f", worldPrice)}",
                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.5.sp),
                    color = OrbeColors.AccentGold
                )
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                TradeStance.entries.forEach { stance ->
                    val selected = currentStance == stance
                    Surface(
                        onClick = { if (!selected) onSelectStance(stance) },
                        shape = RoundedCornerShape(8.dp),
                        color = if (selected) OrbeColors.AccentEmerald.copy(alpha = 0.22f) else OrbeColors.InputSurface,
                        border = BorderStroke(
                            0.85.dp,
                            if (selected) OrbeColors.AccentEmerald else OrbeColors.PanelBorder.copy(alpha = 0.45f)
                        ),
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 30.dp)
                    ) {
                        Box(contentAlignment = Alignment.Center, modifier = Modifier.padding(vertical = 3.dp)) {
                            Text(
                                text = stance.shortLabelPt,
                                style = MaterialTheme.typography.labelSmall.copy(
                                    fontSize = 9.5.sp,
                                    fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal
                                ),
                                color = if (selected) OrbeColors.AccentEmerald else OrbeColors.TextSecondary,
                                maxLines = 1
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun BudgetMiniLine(label: String, value: Double) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.5.sp),
            color = OrbeColors.TextSecondary,
            maxLines = 1
        )
        Text(
            text = EconomyConfig.formatOrbes(value),
            style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.8.sp, fontWeight = FontWeight.Medium),
            color = OrbeColors.TextPrimary,
            maxLines = 1
        )
    }
}

private fun indexColor(value: Double): Color = when {
    value >= 65.0 -> OrbeColors.AccentEmerald
    value >= 42.0 -> OrbeColors.AccentGold
    else -> OrbeColors.IosCoral
}
