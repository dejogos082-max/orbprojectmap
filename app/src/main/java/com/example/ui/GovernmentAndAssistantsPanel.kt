package com.example.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AccountBalance
import androidx.compose.material.icons.filled.Bolt
import androidx.compose.material.icons.filled.Campaign
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Construction
import androidx.compose.material.icons.filled.Eco
import androidx.compose.material.icons.filled.Factory
import androidx.compose.material.icons.filled.Groups
import androidx.compose.material.icons.filled.LocalShipping
import androidx.compose.material.icons.filled.Memory
import androidx.compose.material.icons.filled.Public
import androidx.compose.material.icons.filled.ReceiptLong
import androidx.compose.material.icons.filled.TrendingUp
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.simulation.CountrySimState
import com.example.simulation.EconomyConfig
import com.example.simulation.GameState
import com.example.simulation.NationalDevConfig
import com.example.simulation.NationalDevelopmentSystem
import com.example.simulation.PresidentialAssistant
import com.example.simulation.PresidentialDecisionRequest
import com.example.ui.theme.OrbeColors
import kotlinx.coroutines.launch
import java.util.Locale

/**
 * Button 1 — Painel de Governo (2 horizontally swipeable pages):
 * - Page 0: National Dashboard showing PIB, Crescimento Populacional, Déficit/Superávit,
 *   Energia, Infraestrutura, Fábricas, Exportação, Ecologia.
 * - Page 1 (swipe sideways): 10 Presidential Assistants displayed as themed medallions with
 *   role, area, clear stat boost & monthly salary (up to 3 active simultaneously).
 */
@Composable
fun GovernmentAndAssistantsPanel(
    playerSim: CountrySimState,
    gameState: GameState,
    onExecuteDecision: (PresidentialDecisionRequest) -> Unit
) {
    val metrics = LocalHudMetrics.current
    val pagerState = rememberPagerState(initialPage = 0, pageCount = { 2 })
    val scope = rememberCoroutineScope()
    val dev = playerSim.development
    val activeCount = dev.activeAssistantIds.size

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("government_and_assistants_panel"),
        verticalArrangement = Arrangement.spacedBy(metrics.sectionGap)
    ) {
        IosSegmentedControl(
            tabs = listOf(
                "Estatísticas" to "gov_tab_stats",
                "Assistentes ($activeCount/${NationalDevConfig.MAX_ACTIVE_ASSISTANTS})" to "gov_tab_assistants"
            ),
            selectedIndex = pagerState.currentPage,
            onSelect = { idx -> scope.launch { pagerState.animateScrollToPage(idx) } },
            accent = OrbeColors.AccentGold
        )

        HorizontalPager(
            state = pagerState,
            modifier = Modifier.fillMaxWidth()
        ) { page ->
            when (page) {
                0 -> GovernmentStatisticsPage(playerSim = playerSim)
                else -> PresidentialAssistantsPage(
                    playerSim = playerSim,
                    gameState = gameState,
                    onExecuteDecision = onExecuteDecision
                )
            }
        }
    }
}

@Composable
private fun GovernmentStatisticsPage(playerSim: CountrySimState) {
    val econ = playerSim.economy
    val pop = playerSim.populationState
    val dev = playerSim.development

    val balance = econ.budgetBalance
    val balanceLabel = if (balance >= 0.0) "Superávit" else "Déficit"
    val balanceColor = if (balance >= 0.0) OrbeColors.AccentEmerald else OrbeColors.IosCoral
    val balanceValue = (if (balance >= 0.0) "+" else "-") + EconomyConfig.formatOrbes(kotlin.math.abs(balance))

    val popGrowthPct = String.format(Locale.US, "%+.2f%%/ano", pop.populationGrowthRate * 100.0)
    val gdpGrowthPct = String.format(Locale.US, "%+.2f%%/ano", econ.economicGrowthRate * 100.0)
    val energyColor = if (dev.hasEnergyDeficit) OrbeColors.IosCoral else OrbeColors.AccentCyanBright
    val energySub = if (dev.hasEnergyDeficit) {
        "Déficit ${(dev.energyEfficiencyFactor * 100).toInt()}% efic."
    } else {
        "Demanda ${NationalDevConfig.formatMw(dev.energyDemandMw)}"
    }
    val activeFactories = dev.factories.sumOf { if (it.isActive) it.level else 0 }
    val ecoColor = when {
        dev.ecologyIndex >= 65.0 -> OrbeColors.AccentEmerald
        dev.ecologyIndex >= 42.0 -> OrbeColors.AccentGold
        else -> OrbeColors.IosCoral
    }

    val metrics = LocalHudMetrics.current
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(max = metrics.drawerTallListMaxHeight)
            .verticalScroll(rememberScrollState())
            .testTag("gov_stats_page"),
        verticalArrangement = Arrangement.spacedBy(metrics.itemGap)
    ) {
        // Alert strip if Energy Shortage is throttling national output
        if (dev.hasEnergyDeficit) {
            Surface(
                shape = RoundedCornerShape(metrics.cardCornerRadius),
                color = OrbeColors.IosCoral.copy(alpha = 0.16f),
                border = BorderStroke(0.8.dp, OrbeColors.IosCoral.copy(alpha = 0.65f)),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = metrics.cardPadH, vertical = metrics.cardPadV),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp)
                ) {
                    Icon(
                        imageVector = Icons.Filled.Bolt,
                        contentDescription = null,
                        tint = OrbeColors.IosCoral,
                        modifier = Modifier.size(metrics.iconSizeSmall)
                    )
                    Text(
                        text = "Racionamento: fábricas em ${(dev.energyEfficiencyFactor * 100).toInt()}%, reduzindo PIB e aprovação.",
                        style = MaterialTheme.typography.labelSmall.copy(
                            fontSize = metrics.subtitleSp,
                            lineHeight = (metrics.subtitleSp.value + 1.5f).sp
                        ),
                        color = OrbeColors.TextPrimary
                    )
                }
            }
        }

        // Row 1: PIB + Cresc. População
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            IosCompactKpiTile(
                label = "PIB Nacional",
                value = EconomyConfig.formatOrbes(econ.gdp),
                subValue = gdpGrowthPct,
                accent = OrbeColors.AccentGold,
                modifier = Modifier.weight(1f)
            )
            IosCompactKpiTile(
                label = "Cresc. População",
                value = popGrowthPct,
                subValue = formatCompactPopulation(pop.totalPopulation),
                accent = OrbeColors.AccentCyanBright,
                modifier = Modifier.weight(1f)
            )
        }

        // Row 2: Déficit/Superávit + Energia
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            IosCompactKpiTile(
                label = balanceLabel,
                value = balanceValue,
                subValue = "Dívida ${(econ.debtToGdpRatio * 100).toInt()}% PIB",
                accent = balanceColor,
                modifier = Modifier.weight(1f)
            )
            IosCompactKpiTile(
                label = "Energia",
                value = NationalDevConfig.formatMw(dev.energySupplyMw),
                subValue = energySub,
                accent = energyColor,
                modifier = Modifier.weight(1f)
            )
        }

        // Row 3: Infraestrutura + Fábricas
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            IosCompactKpiTile(
                label = "Infraestrutura",
                value = "${dev.infrastructureIndex.toInt()}/100",
                subValue = "Obras ativas: ${dev.activeConstructions.size}",
                accent = OrbeColors.AccentCyan,
                modifier = Modifier.weight(1f)
            )
            IosCompactKpiTile(
                label = "Fábricas",
                value = "${dev.industrialIndex.toInt()}/100",
                subValue = "$activeFactories plantas ativas",
                accent = Color(0xFFFFB74D),
                modifier = Modifier.weight(1f)
            )
        }

        // Row 4: Exportação + Ecologia
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            IosCompactKpiTile(
                label = "Exportação",
                value = "${dev.exportIndex.toInt()}/100",
                subValue = "Tarifa exp. ${(dev.taxProfile.exportTariffRate * 100).toInt()}%",
                accent = OrbeColors.AccentEmerald,
                modifier = Modifier.weight(1f)
            )
            IosCompactKpiTile(
                label = "Ecologia",
                value = "${dev.ecologyIndex.toInt()}/100",
                subValue = "Limpa ${(dev.cleanEnergyShare * 100).toInt()}%",
                accent = ecoColor,
                modifier = Modifier.weight(1f)
            )
        }

        // Swipe cue to the 10 Presidential Assistants
        Text(
            text = "← Arraste para Assistentes (${dev.activeAssistantIds.size}/${NationalDevConfig.MAX_ACTIVE_ASSISTANTS} ativos)",
            style = MaterialTheme.typography.labelSmall.copy(fontSize = metrics.microSp),
            color = OrbeColors.TextSecondary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
private fun PresidentialAssistantsPage(
    playerSim: CountrySimState,
    gameState: GameState,
    onExecuteDecision: (PresidentialDecisionRequest) -> Unit
) {
    val metrics = LocalHudMetrics.current
    val dev = playerSim.development
    val activeIds = dev.activeAssistantIds
    val medalSize = (31f * metrics.scaleFactor).coerceIn(26f, 36f).dp

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("gov_assistants_page"),
        verticalArrangement = Arrangement.spacedBy(metrics.itemGap)
    ) {
        Text(
            text = "Até ${NationalDevConfig.MAX_ACTIVE_ASSISTANTS} assistentes simultâneos ativos na engine.",
            style = MaterialTheme.typography.labelSmall.copy(fontSize = metrics.microSp),
            color = OrbeColors.TextSecondary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )

        LazyColumn(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(max = (metrics.drawerTallListMaxHeight - 16.dp).coerceAtLeast(92.dp)),
            verticalArrangement = Arrangement.spacedBy(metrics.itemGap),
            contentPadding = PaddingValues(bottom = 2.dp)
        ) {
            items(PresidentialAssistant.entries, key = { it.stableId }) { assistant ->
                val isHired = assistant.stableId in activeIds
                val canHire = !isHired && activeIds.size < NationalDevConfig.MAX_ACTIVE_ASSISTANTS
                val salary = NationalDevelopmentSystem.computeAssistantMonthlySalary(playerSim, assistant)
                val accent = assistantAccent(assistant)

                Surface(
                    shape = RoundedCornerShape(metrics.cardCornerRadius),
                    color = if (isHired) accent.copy(alpha = 0.14f) else OrbeColors.IosWidgetTile,
                    border = BorderStroke(
                        width = if (isHired) 1.15.dp else 0.75.dp,
                        brush = iosLiquidGlassBorder(accent, intensity = if (isHired) 1.2f else 0.65f)
                    ),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = metrics.cardPadH, vertical = metrics.cardPadV),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Box(
                            contentAlignment = Alignment.Center,
                            modifier = Modifier
                                .size(medalSize)
                                .clip(CircleShape)
                                .background(
                                    Brush.radialGradient(
                                        listOf(accent.copy(alpha = 0.36f), OrbeColors.PanelSurfaceSolid)
                                    )
                                )
                                .border(1.1.dp, accent.copy(alpha = 0.85f), CircleShape)
                        ) {
                            Icon(
                                imageVector = assistantIcon(assistant),
                                contentDescription = assistant.rolePt,
                                tint = accent,
                                modifier = Modifier.size(metrics.iconSizeMedium)
                            )
                        }

                        Column(
                            modifier = Modifier.weight(1f),
                            verticalArrangement = Arrangement.spacedBy(1.dp)
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                Text(
                                    text = assistant.rolePt,
                                    style = MaterialTheme.typography.labelLarge.copy(
                                        fontSize = metrics.cardTitleSp,
                                        fontWeight = FontWeight.Bold
                                    ),
                                    color = OrbeColors.TextPrimary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f, fill = false)
                                )
                                Surface(
                                    shape = RoundedCornerShape(5.dp),
                                    color = accent.copy(alpha = 0.18f)
                                ) {
                                    Text(
                                        text = assistant.areaPt,
                                        style = MaterialTheme.typography.labelSmall.copy(fontSize = metrics.microSp),
                                        color = accent,
                                        modifier = Modifier.padding(horizontal = 3.5.dp, vertical = 0.5.dp)
                                    )
                                }
                            }
                            Text(
                                text = assistant.bonusSummaryPt,
                                style = MaterialTheme.typography.labelSmall.copy(
                                    fontSize = metrics.subtitleSp,
                                    lineHeight = (metrics.subtitleSp.value + 1.5f).sp
                                ),
                                color = OrbeColors.AccentEmerald,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = "${EconomyConfig.formatOrbes(salary)}/mês",
                                style = MaterialTheme.typography.labelSmall.copy(fontSize = metrics.microSp),
                                color = OrbeColors.TextSecondary
                            )
                        }

                        if (isHired) {
                            IosGlassButton(
                                onClick = {
                                    onExecuteDecision(
                                        PresidentialDecisionRequest.HireOrFireAssistant(
                                            assistantId = assistant.stableId,
                                            hire = false,
                                            decisionKey = "asst_fire_${assistant.stableId}_${gameState.tickCount}_${activeIds.size}"
                                        )
                                    )
                                },
                                accent = OrbeColors.IosCoral,
                                contentColor = OrbeColors.IosCoral,
                                minHeight = metrics.actionButtonMinHeight,
                                contentPadding = PaddingValues(horizontal = 7.dp, vertical = 3.dp),
                                modifier = Modifier.testTag("fire_${assistant.stableId}")
                            ) {
                                Text("Sair", style = MaterialTheme.typography.labelSmall.copy(fontSize = metrics.subtitleSp, fontWeight = FontWeight.Bold))
                            }
                        } else {
                            IosCapsuleButton(
                                onClick = {
                                    onExecuteDecision(
                                        PresidentialDecisionRequest.HireOrFireAssistant(
                                            assistantId = assistant.stableId,
                                            hire = true,
                                            decisionKey = "asst_hire_${assistant.stableId}_${gameState.tickCount}_${activeIds.size}"
                                        )
                                    )
                                },
                                enabled = canHire,
                                containerColor = accent,
                                contentColor = Color(0xFF0A111C),
                                minHeight = metrics.actionButtonMinHeight,
                                contentPadding = PaddingValues(horizontal = 7.dp, vertical = 3.dp),
                                modifier = Modifier.testTag("hire_${assistant.stableId}")
                            ) {
                                Icon(Icons.Filled.Check, contentDescription = null, modifier = Modifier.size(11.dp))
                                Spacer(Modifier.size(2.dp))
                                Text("Contratar", style = MaterialTheme.typography.labelSmall.copy(fontSize = metrics.subtitleSp, fontWeight = FontWeight.Bold))
                            }
                        }
                    }
                }
            }
        }
    }
}

private fun assistantIcon(assistant: PresidentialAssistant): ImageVector = when (assistant) {
    PresidentialAssistant.CHIEF_ECONOMIST -> Icons.Filled.TrendingUp
    PresidentialAssistant.ENERGY_DIRECTOR -> Icons.Filled.Bolt
    PresidentialAssistant.INFRASTRUCTURE_ENGINEER -> Icons.Filled.Construction
    PresidentialAssistant.INDUSTRIAL_STRATEGIST -> Icons.Filled.Factory
    PresidentialAssistant.EXPORT_DIRECTOR -> Icons.Filled.LocalShipping
    PresidentialAssistant.ECOLOGY_ADVISOR -> Icons.Filled.Eco
    PresidentialAssistant.FISCAL_AUDITOR -> Icons.Filled.ReceiptLong
    PresidentialAssistant.DEMOGRAPHICS_ADVISOR -> Icons.Filled.Groups
    PresidentialAssistant.UN_AMBASSADOR -> Icons.Filled.Public
    PresidentialAssistant.CHIEF_OF_STAFF -> Icons.Filled.Memory
}

private fun assistantAccent(assistant: PresidentialAssistant): Color = when (assistant) {
    PresidentialAssistant.CHIEF_ECONOMIST -> OrbeColors.AccentGold
    PresidentialAssistant.ENERGY_DIRECTOR -> OrbeColors.AccentCyanBright
    PresidentialAssistant.INFRASTRUCTURE_ENGINEER -> Color(0xFF60A5FA)
    PresidentialAssistant.INDUSTRIAL_STRATEGIST -> Color(0xFFFFB74D)
    PresidentialAssistant.EXPORT_DIRECTOR -> OrbeColors.AccentEmerald
    PresidentialAssistant.ECOLOGY_ADVISOR -> Color(0xFF4ADE80)
    PresidentialAssistant.FISCAL_AUDITOR -> Color(0xFFF59E0B)
    PresidentialAssistant.DEMOGRAPHICS_ADVISOR -> Color(0xFFF472B6)
    PresidentialAssistant.UN_AMBASSADOR -> Color(0xFF38BDF8)
    PresidentialAssistant.CHIEF_OF_STAFF -> Color(0xFFA78BFA)
}

private fun formatCompactPopulation(pop: Long): String = when {
    pop >= 1_000_000_000L -> String.format(Locale.US, "%.2fB hab.", pop / 1_000_000_000.0)
    pop >= 1_000_000L -> String.format(Locale.US, "%.1fM hab.", pop / 1_000_000.0)
    pop >= 1_000L -> String.format(Locale.US, "%.0fk hab.", pop / 1_000.0)
    else -> "$pop hab."
}
