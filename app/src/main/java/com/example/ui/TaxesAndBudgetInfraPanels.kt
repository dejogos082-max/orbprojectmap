package com.example.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.simulation.ConstructionCategory
import com.example.simulation.CountrySimState
import com.example.simulation.EconomyConfig
import com.example.simulation.GameState
import com.example.simulation.GovernmentCatalog
import com.example.simulation.GranularTaxProfile
import com.example.simulation.InfrastructureSector
import com.example.simulation.MinistryId
import com.example.simulation.MinistryPriority
import com.example.simulation.NationalDevConfig
import com.example.simulation.NationalDevelopmentSystem
import com.example.simulation.PresidentialDecisionRequest
import com.example.ui.theme.OrbeColors
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * Button 4 & Quick Toolbar — Painel de Impostos:
 * Granular Cupertino sliders for IRPF, IRPJ, Eco Imposto, Taxa de Importação,
 * Taxa de Exportação, IVA/Consumo, and Grandes Fortunas, with live immediate preview
 * and monthly fiscal close application.
 */
@Composable
fun TaxesPanel(
    playerSim: CountrySimState,
    gameState: GameState,
    onExecuteDecision: (PresidentialDecisionRequest) -> Unit
) {
    val savedProfile = playerSim.development.taxProfile
    var draft by remember(playerSim.countryId) { mutableStateOf(savedProfile) }

    LaunchedEffect(savedProfile) {
        draft = savedProfile
    }

    val preview = remember(draft, playerSim.economy.gdp, playerSim.economy.revenue.total, gameState.tickCount) {
        NationalDevelopmentSystem.previewTaxImpact(playerSim, draft, gameState)
    }

    val isDirty = abs(draft.irpfRate - savedProfile.irpfRate) > 0.002 ||
        abs(draft.irpjRate - savedProfile.irpjRate) > 0.002 ||
        abs(draft.ecoTaxRate - savedProfile.ecoTaxRate) > 0.002 ||
        abs(draft.importTariffRate - savedProfile.importTariffRate) > 0.002 ||
        abs(draft.exportTariffRate - savedProfile.exportTariffRate) > 0.002 ||
        abs(draft.consumptionTaxRate - savedProfile.consumptionTaxRate) > 0.002 ||
        abs(draft.wealthTaxRate - savedProfile.wealthTaxRate) > 0.002

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("taxes_panel"),
        verticalArrangement = Arrangement.spacedBy(7.dp)
    ) {
        // Immediate live preview header (applied at monthly close)
        Surface(
            shape = RoundedCornerShape(14.dp),
            color = OrbeColors.IosWidgetTile,
            border = BorderStroke(0.9.dp, iosLiquidGlassBorder(OrbeColors.AccentGold, intensity = 0.85f)),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(
                modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "Prévia Fiscal · Fechamento Mensal",
                        style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.8.sp, fontWeight = FontWeight.Bold),
                        color = OrbeColors.AccentGold
                    )
                    Text(
                        text = "Efetiva ${(draft.effectiveCompositeTaxRate() * 100).roundToInt()}%",
                        style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.8.sp, fontWeight = FontWeight.Bold),
                        color = OrbeColors.TextPrimary
                    )
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    val revDeltaSign = if (preview.revenueDeltaMillions >= 0.0) "+" else "-"
                    val revColor = if (preview.revenueDeltaMillions >= 0.0) OrbeColors.AccentEmerald else OrbeColors.IosCoral
                    IosCompactKpiTile(
                        label = "Receita/mês",
                        value = EconomyConfig.formatOrbes(preview.projectedMonthlyRevenueMillions),
                        subValue = "$revDeltaSign${EconomyConfig.formatOrbes(abs(preview.revenueDeltaMillions))}",
                        accent = revColor,
                        modifier = Modifier.weight(1f)
                    )
                    IosCompactKpiTile(
                        label = "PIB / Aprov.",
                        value = String.format(Locale.US, "%+.2f%%", preview.annualGdpGrowthDelta * 100.0),
                        subValue = String.format(Locale.US, "Aprov %+.1f/m", preview.monthlyApprovalDelta),
                        accent = if (preview.annualGdpGrowthDelta >= 0.0) OrbeColors.AccentCyanBright else OrbeColors.IosCoral,
                        modifier = Modifier.weight(1f)
                    )
                    IosCompactKpiTile(
                        label = "Ecologia",
                        value = String.format(Locale.US, "%+.2f/m", preview.monthlyEcologyDelta),
                        subValue = String.format(Locale.US, "Exp %+.0f%%", preview.exportCompetitivenessDelta * 100.0),
                        accent = if (preview.monthlyEcologyDelta >= 0.0) OrbeColors.AccentEmerald else OrbeColors.AccentGold,
                        modifier = Modifier.weight(1f)
                    )
                }
            }
        }

        // 7 Granular iOS Cupertino tax sliders
        LazyColumn(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(max = 205.dp),
            verticalArrangement = Arrangement.spacedBy(5.dp),
            contentPadding = PaddingValues(bottom = 2.dp)
        ) {
            item {
                TaxSliderRow(
                    label = "IRPF (Pessoa Física)",
                    hint = "Afeta aprovação popular e consumo",
                    value = draft.irpfRate.toFloat(),
                    range = 0.05f..0.48f,
                    accent = OrbeColors.AccentCyanBright,
                    testTag = "slider_tax_irpf",
                    onChange = { draft = draft.copy(irpfRate = it.toDouble()) }
                )
            }
            item {
                TaxSliderRow(
                    label = "IRPJ (Empresas e Fábricas)",
                    hint = "Afeta crescimento do PIB e investimento",
                    value = draft.irpjRate.toFloat(),
                    range = 0.05f..0.48f,
                    accent = OrbeColors.AccentGold,
                    testTag = "slider_tax_irpj",
                    onChange = { draft = draft.copy(irpjRate = it.toDouble()) }
                )
            }
            item {
                TaxSliderRow(
                    label = "Eco Imposto (Carbono)",
                    hint = "Eleva Ecologia e reduz emissões",
                    value = draft.ecoTaxRate.toFloat(),
                    range = 0.00f..0.25f,
                    accent = OrbeColors.AccentEmerald,
                    testTag = "slider_tax_eco",
                    onChange = { draft = draft.copy(ecoTaxRate = it.toDouble()) }
                )
            }
            item {
                TaxSliderRow(
                    label = "Taxa de Importação",
                    hint = "Protege indústria e gera receita aduaneira",
                    value = draft.importTariffRate.toFloat(),
                    range = 0.00f..0.35f,
                    accent = Color(0xFF60A5FA),
                    testTag = "slider_tax_import",
                    onChange = { draft = draft.copy(importTariffRate = it.toDouble()) }
                )
            }
            item {
                TaxSliderRow(
                    label = "Taxa de Exportação",
                    hint = "Reduz competitividade externa se elevada",
                    value = draft.exportTariffRate.toFloat(),
                    range = 0.00f..0.25f,
                    accent = Color(0xFFFFB74D),
                    testTag = "slider_tax_export",
                    onChange = { draft = draft.copy(exportTariffRate = it.toDouble()) }
                )
            }
            item {
                TaxSliderRow(
                    label = "IVA / Consumo",
                    hint = "Base ampla com impacto direto no custo de vida",
                    value = draft.consumptionTaxRate.toFloat(),
                    range = 0.04f..0.32f,
                    accent = Color(0xFFA78BFA),
                    testTag = "slider_tax_vat",
                    onChange = { draft = draft.copy(consumptionTaxRate = it.toDouble()) }
                )
            }
            item {
                TaxSliderRow(
                    label = "Grandes Fortunas / Dividendos",
                    hint = "Receita progressiva bem recebida pela população",
                    value = draft.wealthTaxRate.toFloat(),
                    range = 0.00f..0.15f,
                    accent = Color(0xFFF472B6),
                    testTag = "slider_tax_wealth",
                    onChange = { draft = draft.copy(wealthTaxRate = it.toDouble()) }
                )
            }
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            IosGlassButton(
                onClick = { draft = savedProfile },
                enabled = isDirty,
                accent = OrbeColors.TextSecondary,
                minHeight = 40.dp,
                modifier = Modifier.weight(0.38f)
            ) {
                Text("Restaurar", style = MaterialTheme.typography.labelLarge.copy(fontSize = 11.5.sp))
            }
            IosCapsuleButton(
                onClick = {
                    onExecuteDecision(
                        PresidentialDecisionRequest.UpdateGranularTaxProfile(
                            taxProfile = draft.sanitized(),
                            decisionKey = "tax_reform_${gameState.tickCount}_${(draft.effectiveCompositeTaxRate() * 1000).roundToInt()}_${(draft.ecoTaxRate * 1000).roundToInt()}_${(draft.importTariffRate * 1000).roundToInt()}"
                        )
                    )
                },
                enabled = isDirty,
                containerColor = OrbeColors.AccentGold,
                contentColor = Color(0xFF141008),
                minHeight = 40.dp,
                modifier = Modifier
                    .weight(0.62f)
                    .testTag("apply_tax_reform_button")
            ) {
                Text(
                    text = if (isDirty) "Aplicar Reforma Tributária" else "Alíquotas em Vigor",
                    style = MaterialTheme.typography.labelLarge.copy(fontSize = 11.5.sp, fontWeight = FontWeight.Bold)
                )
            }
        }
    }
}

@Composable
private fun TaxSliderRow(
    label: String,
    hint: String,
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    accent: Color,
    testTag: String,
    onChange: (Float) -> Unit
) {
    Surface(
        shape = RoundedCornerShape(12.dp),
        color = OrbeColors.IosWidgetTile,
        border = BorderStroke(0.7.dp, OrbeColors.IosGlassHairline.copy(alpha = 0.4f)),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 9.dp, vertical = 5.dp),
            verticalArrangement = Arrangement.spacedBy(1.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = label,
                    style = MaterialTheme.typography.labelLarge.copy(fontSize = 11.sp, fontWeight = FontWeight.SemiBold),
                    color = OrbeColors.TextPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                Text(
                    text = "${(value * 100f).roundToInt()}%",
                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 11.sp, fontWeight = FontWeight.Bold),
                    color = accent
                )
            }
            Text(
                text = hint,
                style = MaterialTheme.typography.labelSmall.copy(fontSize = 8.9.sp),
                color = OrbeColors.TextSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            IosCupertinoSlider(
                value = value,
                onValueChange = onChange,
                valueRange = range,
                activeColor = accent,
                modifier = Modifier.testTag(testTag)
            )
        }
    }
}

/**
 * Quick Toolbar Option 2 — Painel de Infraestrutura:
 * Manage and expand 5 national infrastructure pillars in simulated days with progress bars.
 */
@Composable
fun InfrastructurePanel(
    playerSim: CountrySimState,
    gameState: GameState,
    onExecuteDecision: (PresidentialDecisionRequest) -> Unit
) {
    val dev = playerSim.development

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("infrastructure_panel"),
        verticalArrangement = Arrangement.spacedBy(7.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            IosCompactKpiTile(
                label = "Índice Nacional",
                value = "${dev.infrastructureIndex.roundToInt()}/100",
                accent = OrbeColors.AccentCyanBright,
                modifier = Modifier.weight(1f)
            )
            IosCompactKpiTile(
                label = "Obras Públicas",
                value = "${dev.activeConstructions.count { it.category == ConstructionCategory.INFRASTRUCTURE }}",
                accent = OrbeColors.AccentGold,
                modifier = Modifier.weight(1f)
            )
        }

        LazyColumn(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(max = 264.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
            contentPadding = PaddingValues(bottom = 2.dp)
        ) {
            items(InfrastructureSector.entries, key = { it.stableId }) { sector ->
                val state = dev.infraState(sector)
                val order = dev.activeOrderFor(ConstructionCategory.INFRASTRUCTURE, sector.stableId)
                val cost = NationalDevelopmentSystem.computeInfrastructureBuildCost(playerSim, sector)
                val days = NationalDevelopmentSystem.computeBuildDays(playerSim, sector.buildDays)
                val isMax = state.level >= NationalDevConfig.MAX_INFRASTRUCTURE_LEVEL

                Surface(
                    shape = RoundedCornerShape(13.dp),
                    color = OrbeColors.IosWidgetTile,
                    border = BorderStroke(0.85.dp, iosLiquidGlassBorder(OrbeColors.AccentCyanBright, intensity = 0.72f)),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 9.dp, vertical = 7.dp),
                        verticalArrangement = Arrangement.spacedBy(5.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(1.dp)) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(5.dp)
                                ) {
                                    Text(
                                        text = sector.labelPt,
                                        style = MaterialTheme.typography.labelLarge.copy(fontSize = 11.6.sp, fontWeight = FontWeight.Bold),
                                        color = OrbeColors.TextPrimary
                                    )
                                    Surface(
                                        shape = RoundedCornerShape(6.dp),
                                        color = OrbeColors.AccentCyan.copy(alpha = 0.2f)
                                    ) {
                                        Text(
                                            text = "Nv. ${state.level}/${NationalDevConfig.MAX_INFRASTRUCTURE_LEVEL}",
                                            style = MaterialTheme.typography.labelSmall.copy(fontSize = 8.6.sp, fontWeight = FontWeight.Bold),
                                            color = OrbeColors.AccentCyanBright,
                                            modifier = Modifier.padding(horizontal = 5.dp, vertical = 1.dp)
                                        )
                                    }
                                }
                                Text(
                                    text = sector.subtitlePt,
                                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.3.sp),
                                    color = OrbeColors.TextSecondary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }

                            if (order == null) {
                                IosCapsuleButton(
                                    onClick = {
                                        onExecuteDecision(
                                            PresidentialDecisionRequest.StartInfrastructureUpgrade(
                                                sectorId = sector.stableId,
                                                decisionKey = "infra_${sector.stableId}_${gameState.tickCount}_${state.level}"
                                            )
                                        )
                                    },
                                    enabled = !isMax && playerSim.economy.treasury >= cost,
                                    containerColor = OrbeColors.AccentCyanBright,
                                    contentColor = Color(0xFF041422),
                                    minHeight = 36.dp,
                                    contentPadding = PaddingValues(horizontal = 9.dp, vertical = 4.dp),
                                    modifier = Modifier.testTag("upgrade_${sector.stableId}")
                                ) {
                                    Text(
                                        text = if (isMax) "Máx" else "${EconomyConfig.formatOrbes(cost)} · ${days}d",
                                        style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.4.sp, fontWeight = FontWeight.Bold)
                                    )
                                }
                            }
                        }

                        if (order != null) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                IosSlimProgressBar(
                                    progress = order.progress01,
                                    color = OrbeColors.AccentCyanBright,
                                    modifier = Modifier.weight(1f)
                                )
                                Text(
                                    text = "Obra · ${order.remainingDays}d",
                                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.2.sp, fontWeight = FontWeight.Bold),
                                    color = OrbeColors.AccentCyanBright
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

/**
 * Quick Toolbar Option 3 — Painel de Orçamentos:
 * Live Revenue vs Expenses summary, 9 Ministry priority allocations, and Public Policies.
 */
@Composable
fun BudgetPanel(
    playerSim: CountrySimState,
    gameState: GameState,
    onExecuteDecision: (PresidentialDecisionRequest) -> Unit
) {
    var tab by remember { mutableIntStateOf(0) }
    val econ = playerSim.economy
    val gov = playerSim.government
    val bal = econ.budgetBalance
    val balColor = if (bal >= 0.0) OrbeColors.AccentEmerald else OrbeColors.IosCoral

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("budget_panel"),
        verticalArrangement = Arrangement.spacedBy(7.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            IosCompactKpiTile(
                label = "Receita/mês",
                value = EconomyConfig.formatOrbes(econ.revenue.total),
                accent = OrbeColors.AccentEmerald,
                modifier = Modifier.weight(1f)
            )
            IosCompactKpiTile(
                label = "Despesa/mês",
                value = EconomyConfig.formatOrbes(econ.expenses.total),
                accent = Color(0xFFFFB74D),
                modifier = Modifier.weight(1f)
            )
            IosCompactKpiTile(
                label = "Saldo",
                value = (if (bal >= 0.0) "+" else "-") + EconomyConfig.formatOrbes(abs(bal)),
                accent = balColor,
                modifier = Modifier.weight(1f)
            )
        }

        IosSegmentedControl(
            tabs = listOf(
                "Ministérios" to "budget_tab_ministries",
                "Políticas (${gov.activePolicies.size})" to "budget_tab_policies"
            ),
            selectedIndex = tab,
            onSelect = { tab = it },
            accent = OrbeColors.AccentEmerald
        )

        if (tab == 0) {
            LazyColumn(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 236.dp),
                verticalArrangement = Arrangement.spacedBy(5.dp),
                contentPadding = PaddingValues(bottom = 2.dp)
            ) {
                items(MinistryId.entries, key = { it.stableId }) { ministry ->
                    val mState = gov.ministryState(ministry)
                    val curPrio = mState?.priority ?: MinistryPriority.NORMAL
                    val allocated = mState?.allocatedBudgetMonthly ?: 0.0

                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = OrbeColors.IosWidgetTile,
                        border = BorderStroke(0.75.dp, OrbeColors.IosGlassHairline.copy(alpha = 0.45f)),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 9.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = ministry.shortNamePt,
                                    style = MaterialTheme.typography.labelLarge.copy(fontSize = 11.2.sp, fontWeight = FontWeight.Bold),
                                    color = OrbeColors.TextPrimary
                                )
                                Text(
                                    text = "${EconomyConfig.formatOrbes(allocated)}/mês",
                                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.3.sp),
                                    color = OrbeColors.TextSecondary
                                )
                            }
                            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                MinistryPriority.entries.forEach { prio ->
                                    val selected = prio == curPrio
                                    val tint = when (prio) {
                                        MinistryPriority.LOW -> OrbeColors.TextSecondary
                                        MinistryPriority.NORMAL -> OrbeColors.AccentCyanBright
                                        MinistryPriority.HIGH -> OrbeColors.AccentGold
                                    }
                                    Surface(
                                        shape = RoundedCornerShape(8.dp),
                                        color = if (selected) tint.copy(alpha = 0.24f) else Color.Transparent,
                                        border = BorderStroke(0.8.dp, if (selected) tint else OrbeColors.IosGlassHairline.copy(alpha = 0.35f)),
                                        modifier = Modifier
                                            .iosPressClickable(pressedScale = 0.94f) {
                                                onExecuteDecision(
                                                    PresidentialDecisionRequest.SetMinistryPriority(
                                                        ministryId = ministry.stableId,
                                                        priority = prio,
                                                        decisionKey = "prio_${ministry.stableId}_${prio.name}_${gameState.tickCount}"
                                                    )
                                                )
                                            }
                                            .testTag("prio_${ministry.stableId}_${prio.name}")
                                    ) {
                                        Text(
                                            text = prio.labelPt,
                                            style = MaterialTheme.typography.labelSmall.copy(
                                                fontSize = 9.2.sp,
                                                fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium
                                            ),
                                            color = if (selected) tint else OrbeColors.TextSecondary,
                                            modifier = Modifier.padding(horizontal = 7.dp, vertical = 5.dp)
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        } else {
            LazyColumn(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 236.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
                contentPadding = PaddingValues(bottom = 2.dp)
            ) {
                items(GovernmentCatalog.policies, key = { it.policyId }) { def ->
                    val isActive = def.policyId in gov.activePolicyIds
                    val validation = GovernmentCatalog.validateActivation(def, playerSim)
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = if (isActive) OrbeColors.AccentEmerald.copy(alpha = 0.14f) else OrbeColors.IosWidgetTile,
                        border = BorderStroke(
                            0.8.dp,
                            iosLiquidGlassBorder(if (isActive) OrbeColors.AccentEmerald else OrbeColors.AccentCyanBright, 0.7f)
                        ),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 9.dp, vertical = 7.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(1.dp)) {
                                Text(
                                    text = def.namePt,
                                    style = MaterialTheme.typography.labelLarge.copy(fontSize = 11.2.sp, fontWeight = FontWeight.Bold),
                                    color = OrbeColors.TextPrimary
                                )
                                Text(
                                    text = def.effects.summaryPt,
                                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.2.sp),
                                    color = OrbeColors.TextSecondary,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            if (isActive) {
                                IosGlassButton(
                                    onClick = {
                                        onExecuteDecision(
                                            PresidentialDecisionRequest.DeactivatePolicy(
                                                policyId = def.policyId,
                                                decisionKey = "pol_off_${def.policyId}_${gameState.tickCount}"
                                            )
                                        )
                                    },
                                    accent = OrbeColors.IosCoral,
                                    contentColor = OrbeColors.IosCoral,
                                    minHeight = 36.dp,
                                    contentPadding = PaddingValues(horizontal = 9.dp, vertical = 4.dp)
                                ) {
                                    Text("Encerrar", style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.6.sp, fontWeight = FontWeight.Bold))
                                }
                            } else {
                                IosCapsuleButton(
                                    onClick = {
                                        onExecuteDecision(
                                            PresidentialDecisionRequest.ActivatePolicy(
                                                policyId = def.policyId,
                                                decisionKey = "pol_on_${def.policyId}_${gameState.tickCount}"
                                            )
                                        )
                                    },
                                    enabled = validation.canActivate,
                                    containerColor = OrbeColors.AccentEmerald,
                                    contentColor = Color(0xFF061A12),
                                    minHeight = 36.dp,
                                    contentPadding = PaddingValues(horizontal = 9.dp, vertical = 4.dp)
                                ) {
                                    Text(
                                        text = EconomyConfig.formatOrbes(validation.costQuote.upfrontCost),
                                        style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.4.sp, fontWeight = FontWeight.Bold)
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
