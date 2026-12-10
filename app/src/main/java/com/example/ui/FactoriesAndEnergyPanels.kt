package com.example.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Bolt
import androidx.compose.material.icons.filled.Build
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Remove
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.rememberCoroutineScope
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
import com.example.simulation.FactoryCategory
import com.example.simulation.FactoryType
import com.example.simulation.GameState
import com.example.simulation.NationalDevConfig
import com.example.simulation.NationalDevelopmentSystem
import com.example.simulation.PowerPlantType
import com.example.simulation.PresidentialDecisionRequest
import com.example.ui.theme.OrbeColors
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

/**
 * Button 2 — Painel de Fábricas (2 horizontally swipeable pages):
 * - Page 0 (Indústria de Base): Madeira, Concreto, Ferro, Alumínio, Aço, Urânio.
 * - Page 1 (Consumo & Agro): Chocolate, Fazendas, Fábrica de Água, Café, Alimentação Premium.
 * Supports native/import resource unlocking, pause/resume for energy savings, and simulated-day
 * construction orders with live progress bars.
 */
@Composable
fun FactoriesPanel(
    playerSim: CountrySimState,
    gameState: GameState,
    onExecuteDecision: (PresidentialDecisionRequest) -> Unit
) {
    val pagerState = rememberPagerState(initialPage = 0, pageCount = { 2 })
    val scope = rememberCoroutineScope()
    val dev = playerSim.development

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("factories_panel"),
        verticalArrangement = Arrangement.spacedBy(7.dp)
    ) {
        // Quick status strip showing live factory efficiency & MW draw
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            IosCompactKpiTile(
                label = "Eficiência Fabril",
                value = "${(dev.energyEfficiencyFactor * 100).roundToInt()}%",
                accent = if (dev.hasEnergyDeficit) OrbeColors.IosCoral else OrbeColors.AccentEmerald,
                modifier = Modifier.weight(1f)
            )
            IosCompactKpiTile(
                label = "Índice Industrial",
                value = "${dev.industrialIndex.roundToInt()}/100",
                accent = Color(0xFFFFB74D),
                modifier = Modifier.weight(1f)
            )
            IosCompactKpiTile(
                label = "Obras Ativas",
                value = "${dev.activeConstructions.count { it.category == ConstructionCategory.FACTORY }}",
                accent = OrbeColors.AccentCyanBright,
                modifier = Modifier.weight(1f)
            )
        }

        IosSegmentedControl(
            tabs = listOf(
                "Indústria de Base" to "factories_tab_base",
                "Consumo & Agro" to "factories_tab_consumer"
            ),
            selectedIndex = pagerState.currentPage,
            onSelect = { idx -> scope.launch { pagerState.animateScrollToPage(idx) } },
            accent = Color(0xFFFFB74D)
        )

        HorizontalPager(
            state = pagerState,
            modifier = Modifier.fillMaxWidth()
        ) { page ->
            val metrics = LocalHudMetrics.current
            val category = if (page == 0) FactoryCategory.BASE_EXTRACTIVE else FactoryCategory.CONSUMER_AGRO
            val list = FactoryType.entries.filter { it.category == category }

            LazyColumn(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = metrics.drawerInnerListMaxHeight)
                    .testTag(if (page == 0) "factories_page_base" else "factories_page_consumer"),
                verticalArrangement = Arrangement.spacedBy(metrics.itemGap),
                contentPadding = PaddingValues(bottom = 2.dp)
            ) {
                items(list, key = { it.stableId }) { factoryType ->
                    FactoryRowCard(
                        type = factoryType,
                        playerSim = playerSim,
                        gameState = gameState,
                        onExecuteDecision = onExecuteDecision
                    )
                }
            }
        }
    }
}

@Composable
private fun FactoryRowCard(
    type: FactoryType,
    playerSim: CountrySimState,
    gameState: GameState,
    onExecuteDecision: (PresidentialDecisionRequest) -> Unit
) {
    val metrics = LocalHudMetrics.current
    val dev = playerSim.development
    val unit = dev.factoryState(type)
    val order = dev.activeOrderFor(ConstructionCategory.FACTORY, type.stableId)
    val canBuild = NationalDevelopmentSystem.canBuildFactory(type, playerSim, gameState)
    val supplyBadge = NationalDevelopmentSystem.resourceSupplyBadgePt(type, playerSim, gameState)
    val cost = NationalDevelopmentSystem.computeFactoryBuildCost(playerSim, type)
    val days = NationalDevelopmentSystem.computeBuildDays(playerSim, type.buildDays)
    val mwDraw = (unit.level * type.energyDemandMw).roundToInt()

    Surface(
        shape = RoundedCornerShape(metrics.cardCornerRadius),
        color = OrbeColors.IosWidgetTile,
        border = BorderStroke(
            0.8.dp,
            iosLiquidGlassBorder(
                accent = if (order != null) OrbeColors.AccentCyanBright else if (!canBuild) OrbeColors.IosCoral else OrbeColors.AccentGold,
                intensity = 0.72f
            )
        ),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = metrics.cardPadH, vertical = metrics.cardPadV),
            verticalArrangement = Arrangement.spacedBy(3.5.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(0.5.dp)) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Text(
                            text = type.labelPt,
                            style = MaterialTheme.typography.labelLarge.copy(fontSize = metrics.cardTitleSp, fontWeight = FontWeight.Bold),
                            color = OrbeColors.TextPrimary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Surface(
                            shape = RoundedCornerShape(5.dp),
                            color = if (unit.level > 0) OrbeColors.AccentGold.copy(alpha = 0.2f) else Color.White.copy(alpha = 0.08f)
                        ) {
                            Text(
                                text = "Nv.${unit.level}/${NationalDevConfig.MAX_FACTORY_LEVEL}",
                                style = MaterialTheme.typography.labelSmall.copy(fontSize = metrics.microSp, fontWeight = FontWeight.Bold),
                                color = if (unit.level > 0) OrbeColors.AccentGold else OrbeColors.TextSecondary,
                                modifier = Modifier.padding(horizontal = 4.dp, vertical = 0.5.dp)
                            )
                        }
                    }

                    Text(
                        text = "${type.subtitlePt} · ${if (unit.level > 0 && unit.isActive) "${mwDraw} MW" else "${type.energyDemandMw.roundToInt()} MW/nv"}",
                        style = MaterialTheme.typography.labelSmall.copy(fontSize = metrics.subtitleSp),
                        color = OrbeColors.TextSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )

                    if (supplyBadge != null) {
                        Text(
                            text = supplyBadge,
                            style = MaterialTheme.typography.labelSmall.copy(fontSize = metrics.microSp, fontWeight = FontWeight.SemiBold),
                            color = if (canBuild) OrbeColors.AccentEmerald else OrbeColors.IosCoral
                        )
                    }
                }

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    if (unit.level > 0) {
                        IosGlassButton(
                            onClick = {
                                onExecuteDecision(
                                    PresidentialDecisionRequest.ToggleFactoryActive(
                                        factoryTypeId = type.stableId,
                                        decisionKey = "fac_toggle_${type.stableId}_${gameState.tickCount}_${unit.isActive}"
                                    )
                                )
                            },
                            accent = if (unit.isActive) OrbeColors.AccentEmerald else OrbeColors.TextSecondary,
                            minHeight = metrics.actionButtonMinHeight,
                            contentPadding = PaddingValues(horizontal = 6.dp, vertical = 3.dp),
                            modifier = Modifier.testTag("toggle_${type.stableId}")
                        ) {
                            Icon(
                                imageVector = if (unit.isActive) Icons.Filled.Pause else Icons.Filled.PlayArrow,
                                contentDescription = if (unit.isActive) "Pausar fábrica" else "Ativar fábrica",
                                tint = if (unit.isActive) OrbeColors.AccentEmerald else OrbeColors.TextSecondary,
                                modifier = Modifier.size(metrics.iconSizeSmall)
                            )
                        }
                    }

                    if (order == null) {
                        val isMax = unit.level >= NationalDevConfig.MAX_FACTORY_LEVEL
                        IosCapsuleButton(
                            onClick = {
                                onExecuteDecision(
                                    PresidentialDecisionRequest.StartFactoryConstruction(
                                        factoryTypeId = type.stableId,
                                        decisionKey = "fac_build_${type.stableId}_${gameState.tickCount}_${unit.level}"
                                    )
                                )
                            },
                            enabled = canBuild && !isMax && playerSim.economy.treasury >= cost,
                            containerColor = if (unit.level == 0) OrbeColors.AccentEmerald else OrbeColors.AccentGold,
                            contentColor = Color(0xFF0A111C),
                            minHeight = metrics.actionButtonMinHeight,
                            contentPadding = PaddingValues(horizontal = 7.dp, vertical = 3.dp),
                            modifier = Modifier.testTag("build_${type.stableId}")
                        ) {
                            Icon(Icons.Filled.Build, contentDescription = null, modifier = Modifier.size(11.dp))
                            Spacer(Modifier.size(2.5.dp))
                            Text(
                                text = if (isMax) "Máx" else "${EconomyConfig.formatOrbes(cost)} · ${days}d",
                                style = MaterialTheme.typography.labelSmall.copy(fontSize = metrics.subtitleSp, fontWeight = FontWeight.Bold)
                            )
                        }
                    }
                }
            }

            if (order != null) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    IosSlimProgressBar(
                        progress = order.progress01,
                        color = OrbeColors.AccentCyanBright,
                        modifier = Modifier.weight(1f)
                    )
                    Text(
                        text = "Obra · ${order.remainingDays}d",
                        style = MaterialTheme.typography.labelSmall.copy(fontSize = metrics.microSp, fontWeight = FontWeight.Bold),
                        color = OrbeColors.AccentCyanBright
                    )
                }
            }
        }
    }
}

/**
 * Button 3 — Painel de Energia:
 * - Live national grid balance (Supply vs Demand in MW/GW, clean energy share, shortage warning).
 * - Build (in simulated days with progress bar) or decommission 6 power plant types:
 *   Hidroelétrica, Usina Solar, Parque Eólico, Termelétrica, Usina Nuclear, Biomassa.
 */
@Composable
fun EnergyPanel(
    playerSim: CountrySimState,
    gameState: GameState,
    onExecuteDecision: (PresidentialDecisionRequest) -> Unit
) {
    val metrics = LocalHudMetrics.current
    val dev = playerSim.development
    val loadRatio = (dev.energyDemandMw / dev.energySupplyMw.coerceAtLeast(1.0)).toFloat().coerceIn(0f, 1.4f)
    val gridColor = when {
        dev.hasEnergyDeficit -> OrbeColors.IosCoral
        loadRatio > 0.86f -> OrbeColors.AccentGold
        else -> OrbeColors.AccentEmerald
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("energy_panel"),
        verticalArrangement = Arrangement.spacedBy(metrics.sectionGap)
    ) {
        Surface(
            shape = RoundedCornerShape(metrics.cardCornerRadius),
            color = OrbeColors.IosWidgetTile,
            border = BorderStroke(0.85.dp, iosLiquidGlassBorder(gridColor, intensity = 0.9f)),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(
                modifier = Modifier.padding(horizontal = metrics.cardPadH, vertical = metrics.cardPadV),
                verticalArrangement = Arrangement.spacedBy(3.5.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Icon(
                            imageVector = if (dev.hasEnergyDeficit) Icons.Filled.Warning else Icons.Filled.Bolt,
                            contentDescription = null,
                            tint = gridColor,
                            modifier = Modifier.size(metrics.iconSizeSmall)
                        )
                        Text(
                            text = "${NationalDevConfig.formatMw(dev.energySupplyMw)} / ${NationalDevConfig.formatMw(dev.energyDemandMw)}",
                            style = MaterialTheme.typography.labelLarge.copy(fontSize = metrics.cardTitleSp, fontWeight = FontWeight.Bold),
                            color = OrbeColors.TextPrimary
                        )
                    }
                    Text(
                        text = "${(dev.cleanEnergyShare * 100).roundToInt()}% limpa",
                        style = MaterialTheme.typography.labelSmall.copy(fontSize = metrics.subtitleSp, fontWeight = FontWeight.Bold),
                        color = OrbeColors.AccentEmerald
                    )
                }

                IosSlimProgressBar(
                    progress = (loadRatio / 1.15f).coerceIn(0f, 1f),
                    color = gridColor,
                    height = 4.5.dp
                )

                Text(
                    text = if (dev.hasEnergyDeficit) {
                        "DÉFICIT ELÉTRICO: fábricas em ${(dev.energyEfficiencyFactor * 100).roundToInt()}% (reduz PIB e aprovação)."
                    } else {
                        "Folga +${NationalDevConfig.formatMw(dev.energyBalanceMw)} · Energia limpa eleva Ecologia."
                    },
                    style = MaterialTheme.typography.labelSmall.copy(
                        fontSize = metrics.microSp,
                        lineHeight = (metrics.microSp.value + 1.5f).sp
                    ),
                    color = if (dev.hasEnergyDeficit) OrbeColors.IosCoral else OrbeColors.TextSecondary,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }

        LazyColumn(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(max = metrics.drawerInnerListMaxHeight),
            verticalArrangement = Arrangement.spacedBy(metrics.itemGap),
            contentPadding = PaddingValues(bottom = 2.dp)
        ) {
            items(PowerPlantType.entries, key = { it.stableId }) { plant ->
                val unit = dev.powerPlantState(plant)
                val order = dev.activeOrderFor(ConstructionCategory.POWER_PLANT, plant.stableId)
                val canBuild = NationalDevelopmentSystem.canBuildPowerPlant(plant, playerSim, gameState)
                val cost = NationalDevelopmentSystem.computePowerPlantBuildCost(playerSim, plant)
                val days = NationalDevelopmentSystem.computeBuildDays(playerSim, plant.buildDays)
                val plantAccent = if (plant.isClean) OrbeColors.AccentEmerald else Color(0xFFFFB74D)

                Surface(
                    shape = RoundedCornerShape(metrics.cardCornerRadius),
                    color = OrbeColors.IosWidgetTile,
                    border = BorderStroke(0.75.dp, iosLiquidGlassBorder(plantAccent, intensity = 0.7f)),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = metrics.cardPadH, vertical = metrics.cardPadV),
                        verticalArrangement = Arrangement.spacedBy(3.5.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(0.5.dp)) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                                ) {
                                    Text(
                                        text = plant.labelPt,
                                        style = MaterialTheme.typography.labelLarge.copy(fontSize = metrics.cardTitleSp, fontWeight = FontWeight.Bold),
                                        color = OrbeColors.TextPrimary,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Surface(
                                        shape = RoundedCornerShape(5.dp),
                                        color = plantAccent.copy(alpha = 0.18f)
                                    ) {
                                        Text(
                                            text = "${unit.count}x · +${NationalDevConfig.formatMw(plant.outputMwPerUnit)}",
                                            style = MaterialTheme.typography.labelSmall.copy(fontSize = metrics.microSp, fontWeight = FontWeight.Bold),
                                            color = plantAccent,
                                            modifier = Modifier.padding(horizontal = 4.dp, vertical = 0.5.dp)
                                        )
                                    }
                                }
                                Text(
                                    text = plant.subtitlePt + if (plant.requiresUraniumSupply && !canBuild) " (Requer Urânio)" else "",
                                    style = MaterialTheme.typography.labelSmall.copy(fontSize = metrics.subtitleSp),
                                    color = if (plant.requiresUraniumSupply && !canBuild) OrbeColors.IosCoral else OrbeColors.TextSecondary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }

                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                if (unit.count > 0) {
                                    IosGlassButton(
                                        onClick = {
                                            onExecuteDecision(
                                                PresidentialDecisionRequest.DecommissionPowerPlant(
                                                    plantTypeId = plant.stableId,
                                                    decisionKey = "pwr_del_${plant.stableId}_${gameState.tickCount}_${unit.count}"
                                                )
                                            )
                                        },
                                        accent = OrbeColors.IosCoral,
                                        minHeight = metrics.actionButtonMinHeight,
                                        contentPadding = PaddingValues(horizontal = 6.dp, vertical = 3.dp),
                                        modifier = Modifier.testTag("decommission_${plant.stableId}")
                                    ) {
                                        Icon(
                                            imageVector = Icons.Filled.Remove,
                                            contentDescription = "Desativar usina",
                                            tint = OrbeColors.IosCoral,
                                            modifier = Modifier.size(metrics.iconSizeSmall)
                                        )
                                    }
                                }

                                if (order == null) {
                                    val isMax = unit.count >= NationalDevConfig.MAX_POWER_PLANT_LEVEL
                                    IosCapsuleButton(
                                        onClick = {
                                            onExecuteDecision(
                                                PresidentialDecisionRequest.StartPowerPlantConstruction(
                                                    plantTypeId = plant.stableId,
                                                    decisionKey = "pwr_build_${plant.stableId}_${gameState.tickCount}_${unit.count}"
                                                )
                                            )
                                        },
                                        enabled = canBuild && !isMax && playerSim.economy.treasury >= cost,
                                        containerColor = plantAccent,
                                        contentColor = Color(0xFF0A111C),
                                        minHeight = metrics.actionButtonMinHeight,
                                        contentPadding = PaddingValues(horizontal = 7.dp, vertical = 3.dp),
                                        modifier = Modifier.testTag("build_${plant.stableId}")
                                    ) {
                                        Text(
                                            text = if (isMax) "Máx" else "${EconomyConfig.formatOrbes(cost)} · ${days}d",
                                            style = MaterialTheme.typography.labelSmall.copy(fontSize = metrics.subtitleSp, fontWeight = FontWeight.Bold)
                                        )
                                    }
                                }
                            }
                        }

                        if (order != null) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                IosSlimProgressBar(
                                    progress = order.progress01,
                                    color = plantAccent,
                                    modifier = Modifier.weight(1f)
                                )
                                Text(
                                    text = "Obra · ${order.remainingDays}d",
                                    style = MaterialTheme.typography.labelSmall.copy(fontSize = metrics.microSp, fontWeight = FontWeight.Bold),
                                    color = plantAccent
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}
