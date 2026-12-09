package com.example.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material.icons.outlined.Bolt
import androidx.compose.material.icons.outlined.Cancel
import androidx.compose.material.icons.outlined.GppGood
import androidx.compose.material.icons.outlined.Inventory2
import androidx.compose.material.icons.outlined.MilitaryTech
import androidx.compose.material.icons.outlined.Security
import androidx.compose.material.icons.outlined.WarningAmber
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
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
import com.example.simulation.GovernmentCatalog
import com.example.simulation.GovernmentConfig
import com.example.simulation.MinistryId
import com.example.simulation.MinistryPriority
import com.example.simulation.NationalResourceType
import com.example.simulation.PoliticalConfig
import com.example.simulation.PopulationConfig
import com.example.simulation.PresidentialDecisionRequest
import com.example.simulation.PublicPolicyDefinition
import com.example.simulation.ResourceState
import com.example.simulation.WorldMarketState
import com.example.ui.theme.OrbeColors
import java.util.Locale
import java.util.UUID
import kotlin.math.max

private val TacticalCoral = Color(0xFFE57373)
private val TacticalSky = Color(0xFF7AB8F5)

/**
 * Organized "Recursos" module panel:
 * Sub-tabs: Estoques & Energia | Comércio Exterior
 */
@Composable
fun PlayerResourcesPanel(
    countrySim: CountrySimState,
    worldMarket: WorldMarketState,
    countriesById: Map<String, CountrySimState>,
    onExecuteDecision: (PresidentialDecisionRequest) -> Unit,
    modifier: Modifier = Modifier
) {
    var showTrade by remember { mutableStateOf(false) }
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
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        TacticalSubTabStrip(
            tabs = listOf(
                stringResource(R.string.hud_subtab_stocks_energy) to "res_subtab_stocks",
                stringResource(R.string.hud_subtab_trade_market) to "res_subtab_trade"
            ),
            selectedIndex = if (showTrade) 1 else 0,
            onSelect = { showTrade = it == 1 }
        )

        if (showTrade) {
            CountryTradeTab(
                countrySim = countrySim,
                worldMarket = worldMarket,
                countriesById = countriesById,
                onExecuteDecision = onExecuteDecision
            )
        } else {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 320.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                // Strategic resource stocks & monthly net balance
                TacticalSectionHeader(
                    icon = Icons.Outlined.Inventory2,
                    title = stringResource(R.string.hud_res_strategic_stocks)
                )

                val resources = countrySim.economy.resources
                NationalResourceType.entries.forEach { resType ->
                    val resState = resources.firstOrNull { it.type == resType } ?: ResourceState(
                        type = resType,
                        stock = 0.0,
                        monthlyProduction = 0.0,
                        monthlyConsumption = 0.0
                    )
                    ResourceStockCard(resState = resState)
                }

                HorizontalDivider(color = OrbeColors.PanelBorder.copy(alpha = 0.4f))

                // Energy & Environment Ministry priority control
                MinistryCommandCard(
                    ministryId = MinistryId.ENERGY_ENVIRONMENT,
                    countrySim = countrySim,
                    onExecuteDecision = onExecuteDecision
                )

                // Energy & Production Policies
                TacticalSectionHeader(
                    icon = Icons.Outlined.Bolt,
                    title = stringResource(R.string.hud_res_policies_title)
                )
                energyPolicies.forEach { policy ->
                    FocusedPolicyCard(
                        policy = policy,
                        countrySim = countrySim,
                        onExecuteDecision = onExecuteDecision
                    )
                }
            }
        }
    }
}

/**
 * Organized "Segurança" module panel:
 * Internal Security ministry budget & priority, public order / stability / trust / legitimacy KPIs,
 * social pressure risk indicators, and real Internal Security public policies.
 */
@Composable
fun PlayerSecurityPanel(
    countrySim: CountrySimState,
    onExecuteDecision: (PresidentialDecisionRequest) -> Unit,
    modifier: Modifier = Modifier
) {
    val gov = countrySim.government
    val pol = gov.political
    val pop = countrySim.populationState
    val securityPolicies = remember {
        GovernmentCatalog.policiesForMinistry(MinistryId.INTERNAL_SECURITY)
    }

    // Deterministic Public Order index derived directly from real simulation state
    val publicOrderIndex = remember(pol.stability, pol.governmentTrust, pop.povertyRate, pop.unemploymentRate) {
        val povertyPenalty = pop.povertyRate * 0.25
        val unempPenalty = (pop.unemploymentRate * 100.0) * 0.65
        (pol.stability * 0.58 + pol.governmentTrust * 0.42 - povertyPenalty * 0.35 - unempPenalty * 0.25)
            .coerceIn(0.0, 100.0)
    }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .heightIn(max = 350.dp)
            .verticalScroll(rememberScrollState())
            .testTag("hud_panel_seguranca"),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        // 2x2 Security & Institutional Order KPIs
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            TacticalKpiBox(
                label = stringResource(R.string.hud_sec_public_order),
                value = GovernmentConfig.formatIndex(publicOrderIndex),
                accent = indexColor(publicOrderIndex),
                modifier = Modifier.weight(1f)
            )
            TacticalKpiBox(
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
            TacticalKpiBox(
                label = stringResource(R.string.pol_trust),
                value = PoliticalConfig.formatIndex(pol.governmentTrust),
                accent = TacticalSky,
                modifier = Modifier.weight(1f)
            )
            TacticalKpiBox(
                label = stringResource(R.string.pol_legitimacy),
                value = PoliticalConfig.formatIndex(pol.institutionalLegitimacy),
                accent = OrbeColors.AccentGold,
                modifier = Modifier.weight(1f)
            )
        }

        // Social risk bar
        Surface(
            shape = RoundedCornerShape(12.dp),
            color = OrbeColors.InputSurface,
            border = BorderStroke(1.dp, OrbeColors.PanelBorder.copy(alpha = 0.45f))
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 10.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Icon(
                        imageVector = Icons.Outlined.GppGood,
                        contentDescription = null,
                        tint = OrbeColors.AccentGold,
                        modifier = Modifier.size(15.dp)
                    )
                    Text(
                        text = stringResource(R.string.hud_sec_social_pressure),
                        style = MaterialTheme.typography.labelLarge.copy(fontSize = 11.5.sp),
                        color = OrbeColors.TextMeta
                    )
                }
                Text(
                    text = "${stringResource(R.string.soc_poverty)} ${PopulationConfig.formatPovertyPercent(pop.povertyRate)} · " +
                        "Desemp. ${PopulationConfig.formatPercent(pop.unemploymentRate)}",
                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.5.sp),
                    color = if (pop.povertyRate > 25.0 || pop.unemploymentRate > 0.12) TacticalCoral else OrbeColors.TextSecondary
                )
            }
        }

        // Internal Security Ministry priority & monthly allocation
        MinistryCommandCard(
            ministryId = MinistryId.INTERNAL_SECURITY,
            countrySim = countrySim,
            onExecuteDecision = onExecuteDecision
        )

        // Internal Security Policies
        TacticalSectionHeader(
            icon = Icons.Outlined.Security,
            title = stringResource(R.string.hud_sec_policies_title)
        )
        securityPolicies.forEach { policy ->
            FocusedPolicyCard(
                policy = policy,
                countrySim = countrySim,
                onExecuteDecision = onExecuteDecision
            )
        }

        // Recent stability factors from PoliticalSystem
        val recentFactors = pol.recentFactors.take(3)
        if (recentFactors.isNotEmpty()) {
            HorizontalDivider(color = OrbeColors.PanelBorder.copy(alpha = 0.4f))
            Text(
                text = stringResource(R.string.pol_factors_title),
                style = MaterialTheme.typography.labelLarge.copy(fontSize = 11.5.sp),
                color = OrbeColors.TextSecondary
            )
            recentFactors.forEach { factor ->
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = factor.labelPt,
                        style = MaterialTheme.typography.bodyMedium.copy(fontSize = 11.5.sp),
                        color = OrbeColors.TextMeta,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                    Text(
                        text = PoliticalConfig.formatSignedDelta(factor.impact),
                        style = MaterialTheme.typography.labelSmall.copy(fontSize = 11.sp),
                        color = if (factor.impact >= 0.0) OrbeColors.AccentEmerald else TacticalCoral
                    )
                }
            }
        }
    }
}

/**
 * Organized "Defesa Nacional" module panel:
 * Defense Ministry priority & budget (% of GDP + OB$/mês), deterministic Strategic Readiness &
 * Deterrence score, Defense policies, and active defensive alliances / tensions overview.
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
    val defensePolicies = remember {
        GovernmentCatalog.policiesForMinistry(MinistryId.DEFENSE)
    }
    val defenseMinistry = countrySim.government.ministryState(MinistryId.DEFENSE)
    val defenseBudgetMonthly = defenseMinistry?.allocatedBudgetMonthly
        ?: countrySim.economy.expenses.defenseAggregate
    val monthlyGdp = max(countrySim.economy.gdp, EconomyConfig.MIN_GDP_MILLIONS) / 12.0
    val defenseGdpShare = (defenseBudgetMonthly / monthlyGdp).coerceIn(0.0, 0.25)

    // Deterministic readiness & deterrence index from real economy, priority, policies & stability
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
            .take(3)
    }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .heightIn(max = 350.dp)
            .verticalScroll(rememberScrollState())
            .testTag("hud_panel_defesa"),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        // 2x2 Defense KPIs
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            TacticalKpiBox(
                label = stringResource(R.string.hud_def_readiness),
                value = GovernmentConfig.formatIndex(readinessIndex),
                accent = indexColor(readinessIndex),
                modifier = Modifier.weight(1f)
            )
            TacticalKpiBox(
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
            TacticalKpiBox(
                label = stringResource(R.string.hud_def_gdp_share),
                value = EconomyConfig.formatPercent(defenseGdpShare),
                accent = TacticalSky,
                modifier = Modifier.weight(1f)
            )
            TacticalKpiBox(
                label = stringResource(R.string.hud_def_alliances_count),
                value = "${activeAlliances.size}",
                accent = OrbeColors.AccentEmerald,
                modifier = Modifier.weight(1f)
            )
        }

        // Defense Ministry priority & allocation
        MinistryCommandCard(
            ministryId = MinistryId.DEFENSE,
            countrySim = countrySim,
            onExecuteDecision = onExecuteDecision
        )

        // Defense strategic policies
        TacticalSectionHeader(
            icon = Icons.Outlined.MilitaryTech,
            title = stringResource(R.string.hud_def_policies_title)
        )
        defensePolicies.forEach { policy ->
            FocusedPolicyCard(
                policy = policy,
                countrySim = countrySim,
                onExecuteDecision = onExecuteDecision
            )
        }

        // Strategic Alliances & Frontier Alerts
        HorizontalDivider(color = OrbeColors.PanelBorder.copy(alpha = 0.4f))
        TacticalSectionHeader(
            icon = Icons.Filled.Shield,
            title = stringResource(R.string.hud_def_alliances_title)
        )
        if (activeAlliances.isEmpty()) {
            Text(
                text = stringResource(R.string.hud_def_no_alliances),
                style = MaterialTheme.typography.bodyMedium.copy(fontSize = 11.5.sp),
                color = OrbeColors.TextSecondary
            )
        } else {
            activeAlliances.forEach { treaty ->
                val partnerId = treaty.otherCountry(countrySim.countryId)
                val partnerName = countriesById[partnerId]?.displayName ?: partnerId
                Surface(
                    onClick = { onSelectCountryOnMap(partnerId) },
                    shape = RoundedCornerShape(10.dp),
                    color = OrbeColors.InputSurface,
                    border = BorderStroke(1.dp, OrbeColors.AccentEmerald.copy(alpha = 0.45f)),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = partnerName,
                            style = MaterialTheme.typography.labelLarge.copy(fontSize = 12.sp),
                            color = OrbeColors.TextPrimary
                        )
                        Text(
                            text = "${treaty.type.shortLabelPt} · ${treaty.remainingMonths}m",
                            style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.5.sp),
                            color = OrbeColors.AccentEmerald
                        )
                    }
                }
            }
        }

        if (tenseRelations.isNotEmpty()) {
            TacticalSectionHeader(
                icon = Icons.Outlined.WarningAmber,
                title = stringResource(R.string.hud_def_tensions_title)
            )
            tenseRelations.forEach { rel ->
                val otherId = rel.otherCountry(countrySim.countryId)
                val otherName = countriesById[otherId]?.displayName ?: otherId
                Surface(
                    onClick = { onSelectCountryOnMap(otherId) },
                    shape = RoundedCornerShape(10.dp),
                    color = OrbeColors.InputSurface,
                    border = BorderStroke(1.dp, TacticalCoral.copy(alpha = 0.45f)),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = otherName,
                            style = MaterialTheme.typography.labelLarge.copy(fontSize = 12.sp),
                            color = OrbeColors.TextPrimary
                        )
                        Text(
                            text = "Tensão ${DiplomacyConfig.formatIndex(rel.tension)}",
                            style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.5.sp),
                            color = TacticalCoral
                        )
                    }
                }
            }
        }
    }
}

/**
 * Organized "Finanças" module panel:
 * Sub-tabs: Tesouro & Impostos (CountryEconomyTab) | Política Fiscal (Economy Ministry & Fiscal Policies)
 */
@Composable
fun PlayerFinancePanel(
    countrySim: CountrySimState,
    onSetPlayerTaxRate: (Double) -> Unit,
    onExecuteDecision: (PresidentialDecisionRequest) -> Unit,
    modifier: Modifier = Modifier
) {
    var showFiscalPolicies by remember { mutableStateOf(false) }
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
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        TacticalSubTabStrip(
            tabs = listOf(
                stringResource(R.string.hud_subtab_treasury_taxes) to "fin_subtab_treasury",
                stringResource(R.string.hud_subtab_fiscal_policies) to "fin_subtab_fiscal"
            ),
            selectedIndex = if (showFiscalPolicies) 1 else 0,
            onSelect = { showFiscalPolicies = it == 1 }
        )

        if (!showFiscalPolicies) {
            CountryEconomyTab(
                countrySim = countrySim,
                onSetPlayerTaxRate = onSetPlayerTaxRate
            )
        } else {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 320.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                MinistryCommandCard(
                    ministryId = MinistryId.ECONOMY_FINANCE,
                    countrySim = countrySim,
                    onExecuteDecision = onExecuteDecision
                )
                fiscalPolicies.forEach { policy ->
                    FocusedPolicyCard(
                        policy = policy,
                        countrySim = countrySim,
                        onExecuteDecision = onExecuteDecision
                    )
                }
            }
        }
    }
}

// ---- Reusable Tactical Components ----

@Composable
internal fun TacticalSubTabStrip(
    tabs: List<Pair<String, String>>,
    selectedIndex: Int,
    onSelect: (Int) -> Unit
) {
    Surface(
        shape = RoundedCornerShape(12.dp),
        color = OrbeColors.InputSurface,
        border = BorderStroke(1.dp, OrbeColors.PanelBorder.copy(alpha = 0.5f)),
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(3.dp),
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            tabs.forEachIndexed { idx, (label, tag) ->
                val selected = idx == selectedIndex
                Surface(
                    onClick = { onSelect(idx) },
                    shape = RoundedCornerShape(9.dp),
                    color = if (selected) OrbeColors.AccentGold.copy(alpha = 0.22f) else Color.Transparent,
                    border = if (selected) BorderStroke(1.dp, OrbeColors.AccentGold.copy(alpha = 0.78f)) else null,
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 38.dp)
                        .testTag(tag)
                ) {
                    Box(
                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 6.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = label,
                            style = MaterialTheme.typography.labelLarge.copy(
                                fontSize = 11.5.sp,
                                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium
                            ),
                            color = if (selected) OrbeColors.AccentGold else OrbeColors.TextSecondary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun TacticalSectionHeader(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    title: String
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = OrbeColors.AccentGold,
            modifier = Modifier.size(15.dp)
        )
        Text(
            text = title,
            style = MaterialTheme.typography.labelLarge.copy(
                fontSize = 12.sp,
                fontWeight = FontWeight.SemiBold
            ),
            color = OrbeColors.TextPrimary
        )
    }
}

@Composable
private fun TacticalKpiBox(
    label: String,
    value: String,
    accent: Color,
    modifier: Modifier = Modifier
) {
    Surface(
        shape = RoundedCornerShape(12.dp),
        color = OrbeColors.InputSurface,
        border = BorderStroke(1.dp, OrbeColors.PanelBorder.copy(alpha = 0.5f)),
        modifier = modifier
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp),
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
                style = MaterialTheme.typography.labelLarge.copy(
                    fontSize = 13.5.sp,
                    fontWeight = FontWeight.Bold
                ),
                color = accent,
                maxLines = 1
            )
        }
    }
}

@Composable
private fun ResourceStockCard(resState: ResourceState) {
    val net = resState.netMonthlyFlow
    val ratio = if (resState.monthlyConsumption > 0.01) {
        (resState.monthlyProduction / resState.monthlyConsumption).toFloat().coerceIn(0f, 1.5f) / 1.5f
    } else {
        1f
    }
    Surface(
        shape = RoundedCornerShape(12.dp),
        color = OrbeColors.InputSurface,
        border = BorderStroke(1.dp, OrbeColors.PanelBorder.copy(alpha = 0.45f)),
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
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Text(
                        text = resState.type.labelPt,
                        style = MaterialTheme.typography.labelLarge.copy(fontSize = 12.5.sp),
                        color = OrbeColors.TextPrimary
                    )
                    Text(
                        text = resState.type.categoryPt,
                        style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.5.sp),
                        color = OrbeColors.TextSecondary
                    )
                }
                Text(
                    text = "Estoque ${String.format(Locale.US, "%.0f", resState.stock)} ${resState.type.unitLabel}",
                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 11.sp),
                    color = OrbeColors.AccentGold
                )
            }
            LinearProgressIndicator(
                progress = { ratio },
                color = if (net >= 0.0) OrbeColors.AccentEmerald else TacticalCoral,
                trackColor = OrbeColors.PanelBorder.copy(alpha = 0.35f),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(4.dp)
                    .clip(RoundedCornerShape(4.dp))
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = "Prod. +${String.format(Locale.US, "%.1f", resState.monthlyProduction)}/m · " +
                        "Cons. -${String.format(Locale.US, "%.1f", resState.monthlyConsumption)}/m",
                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                    color = OrbeColors.TextSecondary
                )
                val sign = if (net > 0.05) "+" else ""
                Text(
                    text = "$sign${String.format(Locale.US, "%.1f", net)}/mês",
                    style = MaterialTheme.typography.labelSmall.copy(
                        fontSize = 10.5.sp,
                        fontWeight = FontWeight.Medium
                    ),
                    color = if (net >= 0.0) OrbeColors.AccentEmerald else TacticalCoral
                )
            }
        }
    }
}

@Composable
private fun MinistryCommandCard(
    ministryId: MinistryId,
    countrySim: CountrySimState,
    onExecuteDecision: (PresidentialDecisionRequest) -> Unit
) {
    val state = countrySim.government.ministryState(ministryId)
    val currentPriority = state?.priority ?: MinistryPriority.NORMAL
    val budget = state?.allocatedBudgetMonthly ?: 0.0

    Surface(
        shape = RoundedCornerShape(14.dp),
        color = OrbeColors.InputSurface,
        border = BorderStroke(1.dp, OrbeColors.AccentGold.copy(alpha = 0.4f)),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("ministry_card_${ministryId.stableId}")
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 9.dp),
            verticalArrangement = Arrangement.spacedBy(7.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = ministryId.namePt,
                        style = MaterialTheme.typography.labelLarge.copy(
                            fontSize = 12.5.sp,
                            fontWeight = FontWeight.SemiBold
                        ),
                        color = OrbeColors.TextPrimary
                    )
                    Text(
                        text = ministryId.responsibilityPt,
                        style = MaterialTheme.typography.bodyMedium.copy(fontSize = 11.sp, lineHeight = 14.sp),
                        color = OrbeColors.TextSecondary,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Spacer(Modifier.width(8.dp))
                Text(
                    text = "${EconomyConfig.formatOrbes(budget)}/m",
                    style = MaterialTheme.typography.labelSmall.copy(
                        fontSize = 11.5.sp,
                        fontWeight = FontWeight.Medium
                    ),
                    color = OrbeColors.AccentGold
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                MinistryPriority.entries.forEach { priority ->
                    val selected = currentPriority == priority
                    Surface(
                        onClick = {
                            if (!selected) {
                                onExecuteDecision(
                                    PresidentialDecisionRequest.SetMinistryPriority(
                                        ministryId = ministryId.stableId,
                                        priority = priority,
                                        decisionKey = "prio_${ministryId.stableId}_${priority.name}_${UUID.randomUUID()}"
                                    )
                                )
                            }
                        },
                        shape = RoundedCornerShape(10.dp),
                        color = if (selected) OrbeColors.AccentGold.copy(alpha = 0.22f) else OrbeColors.ButtonSurface,
                        border = BorderStroke(
                            1.dp,
                            if (selected) OrbeColors.AccentGold else OrbeColors.PanelBorder.copy(alpha = 0.6f)
                        ),
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 38.dp)
                            .testTag("ministry_prio_${ministryId.stableId}_${priority.name}")
                    ) {
                        Box(contentAlignment = Alignment.Center, modifier = Modifier.padding(vertical = 6.dp)) {
                            Text(
                                text = priority.labelPt,
                                style = MaterialTheme.typography.labelLarge.copy(
                                    fontSize = 11.5.sp,
                                    fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal
                                ),
                                color = if (selected) OrbeColors.AccentGold else OrbeColors.TextSecondary
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun FocusedPolicyCard(
    policy: PublicPolicyDefinition,
    countrySim: CountrySimState,
    onExecuteDecision: (PresidentialDecisionRequest) -> Unit
) {
    val active = countrySim.government.activePolicies.firstOrNull { it.policyId == policy.policyId }
    val validation = remember(policy.policyId, countrySim) {
        GovernmentCatalog.validateActivation(policy, countrySim)
    }

    Surface(
        shape = RoundedCornerShape(13.dp),
        color = OrbeColors.InputSurface,
        border = BorderStroke(
            1.dp,
            if (active != null) OrbeColors.AccentEmerald.copy(alpha = 0.7f)
            else OrbeColors.PanelBorder.copy(alpha = 0.55f)
        ),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("focused_policy_${policy.policyId}")
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 9.dp),
            verticalArrangement = Arrangement.spacedBy(5.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = policy.namePt,
                    style = MaterialTheme.typography.labelLarge.copy(
                        fontSize = 12.5.sp,
                        fontWeight = FontWeight.SemiBold
                    ),
                    color = if (active != null) OrbeColors.AccentEmerald else OrbeColors.TextPrimary,
                    modifier = Modifier.weight(1f)
                )
                if (active != null) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Filled.CheckCircle,
                            contentDescription = null,
                            tint = OrbeColors.AccentEmerald,
                            modifier = Modifier.size(14.dp)
                        )
                        Text(
                            text = active.remainingMonths?.let { "${it}m" }
                                ?: stringResource(R.string.gov_policy_continuous),
                            style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.5.sp),
                            color = OrbeColors.AccentEmerald
                        )
                    }
                }
            }

            Text(
                text = policy.effects.summaryPt,
                style = MaterialTheme.typography.bodyMedium.copy(fontSize = 11.5.sp, lineHeight = 15.sp),
                color = OrbeColors.TextMeta
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = if (active != null) {
                        "Recorrente ${EconomyConfig.formatOrbes(active.monthlyRecurringCost)}/m"
                    } else {
                        "Inicial ${EconomyConfig.formatOrbes(validation.costQuote.upfrontCost)} · " +
                            "${EconomyConfig.formatOrbes(validation.costQuote.monthlyRecurringCost)}/m"
                    },
                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                    color = OrbeColors.TextSecondary,
                    modifier = Modifier.weight(1f)
                )

                if (active != null && policy.canBeDeactivatedEarly) {
                    OutlinedButton(
                        onClick = {
                            onExecuteDecision(
                                PresidentialDecisionRequest.DeactivatePolicy(
                                    policyId = policy.policyId,
                                    decisionKey = "deact_${policy.policyId}_${UUID.randomUUID()}"
                                )
                            )
                        },
                        shape = RoundedCornerShape(10.dp),
                        border = BorderStroke(1.dp, TacticalCoral.copy(alpha = 0.65f)),
                        colors = ButtonDefaults.outlinedButtonColors(contentColor = TacticalCoral),
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                        modifier = Modifier
                            .heightIn(min = 38.dp)
                            .testTag("policy_deactivate_${policy.policyId}")
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.Cancel,
                            contentDescription = null,
                            modifier = Modifier.size(14.dp)
                        )
                        Spacer(Modifier.width(4.dp))
                        Text(
                            text = stringResource(R.string.gov_action_deactivate),
                            style = MaterialTheme.typography.labelLarge.copy(fontSize = 11.sp)
                        )
                    }
                } else if (active == null) {
                    Button(
                        onClick = {
                            onExecuteDecision(
                                PresidentialDecisionRequest.ActivatePolicy(
                                    policyId = policy.policyId,
                                    decisionKey = "act_${policy.policyId}_${UUID.randomUUID()}"
                                )
                            )
                        },
                        enabled = validation.canActivate,
                        shape = RoundedCornerShape(10.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = OrbeColors.AccentGold,
                            contentColor = Color(0xFF171206),
                            disabledContainerColor = OrbeColors.ButtonSurface,
                            disabledContentColor = OrbeColors.TextSecondary
                        ),
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp),
                        modifier = Modifier
                            .heightIn(min = 38.dp)
                            .testTag("policy_activate_${policy.policyId}")
                    ) {
                        Text(
                            text = stringResource(R.string.hud_action_enact_policy),
                            style = MaterialTheme.typography.labelLarge.copy(
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Bold
                            )
                        )
                    }
                }
            }

            if (active == null && validation.blockingReasons.isNotEmpty()) {
                Text(
                    text = validation.blockingReasons.first(),
                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                    color = TacticalCoral
                )
            }
        }
    }
}

private fun indexColor(value: Double): Color = when {
    value >= 65.0 -> OrbeColors.AccentEmerald
    value >= 42.0 -> OrbeColors.AccentGold
    else -> TacticalCoral
}
