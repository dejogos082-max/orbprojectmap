package com.example.ui

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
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
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AccountBalance
import androidx.compose.material.icons.filled.AccountBalanceWallet
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Inventory2
import androidx.compose.material.icons.filled.MilitaryTech
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material.icons.outlined.AccountBalance
import androidx.compose.material.icons.outlined.AccountBalanceWallet
import androidx.compose.material.icons.outlined.Inventory2
import androidx.compose.material.icons.outlined.MilitaryTech
import androidx.compose.material.icons.outlined.Shield
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.R
import com.example.simulation.CountrySimState
import com.example.simulation.EconomyConfig
import com.example.simulation.GameState
import com.example.simulation.PresidentialDecisionRequest
import com.example.ui.theme.OrbeColors

/**
 * Floating dark naval-glass & brushed-gold 5-button tactical HUD dock with fluid
 * AnimatedContent command drawers directly above it:
 * 1. Governo
 * 2. Recursos
 * 3. Segurança
 * 4. Finanças
 * 5. Defesa Nacional
 */
@Composable
fun TacticalBottomHudDock(
    gameState: GameState,
    activeModule: HudCommandModule?,
    onSelectModule: (HudCommandModule?) -> Unit,
    onSelectCountryOnMap: (String) -> Unit,
    onExecutePresidentialDecision: (PresidentialDecisionRequest) -> Unit,
    onSetPlayerTaxRate: (Double) -> Unit,
    modifier: Modifier = Modifier
) {
    val playerSim = gameState.playerCountry ?: return

    Column(
        modifier = modifier
            .fillMaxWidth()
            .widthIn(max = 620.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        // Fluid floating Command Drawer above the bottom dock
        AnimatedVisibility(
            visible = activeModule != null,
            enter = fadeIn(tween(180)) + slideInVertically(tween(220)) { it / 3 } + expandVertically(),
            exit = fadeOut(tween(150)) + slideOutVertically(tween(170)) { it / 3 } + shrinkVertically()
        ) {
            activeModule?.let { module ->
                TacticalCommandDrawer(
                    module = module,
                    playerSim = playerSim,
                    gameState = gameState,
                    onClose = { onSelectModule(null) },
                    onSelectCountryOnMap = onSelectCountryOnMap,
                    onExecutePresidentialDecision = onExecutePresidentialDecision,
                    onSetPlayerTaxRate = onSetPlayerTaxRate
                )
            }
        }

        // Floating 5-button Dark Naval Glass + Gold Tactical Command Bar
        Surface(
            shape = RoundedCornerShape(24.dp),
            color = OrbeColors.PanelSurface.copy(alpha = 0.92f),
            border = BorderStroke(1.dp, OrbeColors.AccentGold.copy(alpha = 0.55f)),
            shadowElevation = 14.dp,
            modifier = Modifier
                .fillMaxWidth()
                .testTag("tactical_bottom_hud_dock")
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(
                        Brush.verticalGradient(
                            listOf(
                                OrbeColors.AccentGold.copy(alpha = 0.08f),
                                Color.Transparent
                            )
                        )
                    )
                    .padding(horizontal = 6.dp, vertical = 6.dp),
                horizontalArrangement = Arrangement.spacedBy(4.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                DockCommandButton(
                    label = stringResource(R.string.hud_btn_governo),
                    selectedIcon = Icons.Filled.AccountBalance,
                    unselectedIcon = Icons.Outlined.AccountBalance,
                    selected = activeModule == HudCommandModule.GOVERNO,
                    onClick = { onSelectModule(HudCommandModule.GOVERNO) },
                    testTag = HudCommandModule.GOVERNO.testTag,
                    modifier = Modifier.weight(1f)
                )
                DockCommandButton(
                    label = stringResource(R.string.hud_btn_recursos),
                    selectedIcon = Icons.Filled.Inventory2,
                    unselectedIcon = Icons.Outlined.Inventory2,
                    selected = activeModule == HudCommandModule.RECURSOS,
                    onClick = { onSelectModule(HudCommandModule.RECURSOS) },
                    testTag = HudCommandModule.RECURSOS.testTag,
                    modifier = Modifier.weight(1f)
                )
                DockCommandButton(
                    label = stringResource(R.string.hud_btn_seguranca),
                    selectedIcon = Icons.Filled.Shield,
                    unselectedIcon = Icons.Outlined.Shield,
                    selected = activeModule == HudCommandModule.SEGURANCA,
                    onClick = { onSelectModule(HudCommandModule.SEGURANCA) },
                    testTag = HudCommandModule.SEGURANCA.testTag,
                    modifier = Modifier.weight(1f)
                )
                DockCommandButton(
                    label = stringResource(R.string.hud_btn_financas),
                    selectedIcon = Icons.Filled.AccountBalanceWallet,
                    unselectedIcon = Icons.Outlined.AccountBalanceWallet,
                    selected = activeModule == HudCommandModule.FINANCAS,
                    onClick = { onSelectModule(HudCommandModule.FINANCAS) },
                    testTag = HudCommandModule.FINANCAS.testTag,
                    modifier = Modifier.weight(1f)
                )
                DockCommandButton(
                    label = stringResource(R.string.hud_btn_defesa_short),
                    contentDescriptionOverride = stringResource(R.string.hud_btn_defesa),
                    selectedIcon = Icons.Filled.MilitaryTech,
                    unselectedIcon = Icons.Outlined.MilitaryTech,
                    selected = activeModule == HudCommandModule.DEFESA_NACIONAL,
                    onClick = { onSelectModule(HudCommandModule.DEFESA_NACIONAL) },
                    testTag = HudCommandModule.DEFESA_NACIONAL.testTag,
                    modifier = Modifier.weight(1f)
                )
            }
        }
    }
}

@Composable
private fun DockCommandButton(
    label: String,
    selectedIcon: ImageVector,
    unselectedIcon: ImageVector,
    selected: Boolean,
    onClick: () -> Unit,
    testTag: String,
    modifier: Modifier = Modifier,
    contentDescriptionOverride: String? = null
) {
    val indicatorWidth by animateDpAsState(
        targetValue = if (selected) 22.dp else 0.dp,
        animationSpec = spring(stiffness = Spring.StiffnessMediumLow),
        label = "dock_indicator"
    )

    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(16.dp),
        color = if (selected) OrbeColors.AccentGold.copy(alpha = 0.22f) else Color.Transparent,
        border = if (selected) BorderStroke(1.dp, OrbeColors.AccentGold.copy(alpha = 0.85f)) else null,
        modifier = modifier
            .heightIn(min = 52.dp)
            .testTag(testTag)
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 4.dp, vertical = 6.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(3.dp)
        ) {
            Box(
                modifier = Modifier
                    .width(indicatorWidth)
                    .height(2.dp)
                    .clip(RoundedCornerShape(2.dp))
                    .background(OrbeColors.AccentGold)
            )
            Icon(
                imageVector = if (selected) selectedIcon else unselectedIcon,
                contentDescription = contentDescriptionOverride ?: label,
                tint = if (selected) OrbeColors.AccentGold else OrbeColors.TextMeta,
                modifier = Modifier.size(20.dp)
            )
            Text(
                text = label,
                style = MaterialTheme.typography.labelLarge.copy(
                    fontSize = 10.5.sp,
                    fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium
                ),
                color = if (selected) OrbeColors.AccentGold else OrbeColors.TextSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun TacticalCommandDrawer(
    module: HudCommandModule,
    playerSim: CountrySimState,
    gameState: GameState,
    onClose: () -> Unit,
    onSelectCountryOnMap: (String) -> Unit,
    onExecutePresidentialDecision: (PresidentialDecisionRequest) -> Unit,
    onSetPlayerTaxRate: (Double) -> Unit
) {
    Surface(
        shape = RoundedCornerShape(22.dp),
        color = OrbeColors.PanelSurface.copy(alpha = 0.95f),
        border = BorderStroke(1.1.dp, OrbeColors.AccentGold.copy(alpha = 0.72f)),
        shadowElevation = 16.dp,
        modifier = Modifier
            .fillMaxWidth()
            .testTag("tactical_command_drawer")
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            // Drawer Header with Gold Module Emblem + Player Nation + Quick Treasury + Close
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(9.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier
                            .size(34.dp)
                            .clip(RoundedCornerShape(10.dp))
                            .background(OrbeColors.AccentGold.copy(alpha = 0.18f))
                    ) {
                        Icon(
                            imageVector = moduleIcon(module),
                            contentDescription = null,
                            tint = OrbeColors.AccentGold,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                    Column {
                        Text(
                            text = moduleTitle(module),
                            style = MaterialTheme.typography.titleMedium.copy(
                                fontSize = 16.sp,
                                fontWeight = FontWeight.Bold
                            ),
                            color = OrbeColors.TextPrimary,
                            maxLines = 1
                        )
                        Text(
                            text = "${playerSim.displayName} · ${EconomyConfig.formatOrbes(playerSim.economy.treasury)}",
                            style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.5.sp),
                            color = OrbeColors.AccentGold.copy(alpha = 0.9f),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }

                TextButton(
                    onClick = onClose,
                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
                    colors = ButtonDefaults.textButtonColors(contentColor = OrbeColors.TextSecondary),
                    modifier = Modifier
                        .heightIn(min = 44.dp)
                        .testTag("close_command_drawer_button")
                ) {
                    Icon(
                        imageVector = Icons.Filled.Close,
                        contentDescription = stringResource(R.string.action_close),
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(Modifier.width(4.dp))
                    Text(
                        text = stringResource(R.string.action_close),
                        style = MaterialTheme.typography.labelLarge.copy(fontSize = 12.sp)
                    )
                }
            }

            // Fluid AnimatedContent switching across the 5 organized modules
            AnimatedContent(
                targetState = module,
                transitionSpec = {
                    fadeIn(tween(180)).togetherWith(fadeOut(tween(130)))
                },
                label = "hud_module_content"
            ) { current ->
                when (current) {
                    HudCommandModule.GOVERNO -> {
                        PlayerGovernmentOrganizedPanel(
                            playerSim = playerSim,
                            gameState = gameState,
                            onSelectCountryOnMap = onSelectCountryOnMap,
                            onExecutePresidentialDecision = onExecutePresidentialDecision
                        )
                    }
                    HudCommandModule.RECURSOS -> {
                        PlayerResourcesPanel(
                            countrySim = playerSim,
                            worldMarket = gameState.worldMarket,
                            countriesById = gameState.countries,
                            onExecuteDecision = onExecutePresidentialDecision
                        )
                    }
                    HudCommandModule.SEGURANCA -> {
                        PlayerSecurityPanel(
                            countrySim = playerSim,
                            onExecuteDecision = onExecutePresidentialDecision
                        )
                    }
                    HudCommandModule.FINANCAS -> {
                        PlayerFinancePanel(
                            countrySim = playerSim,
                            onSetPlayerTaxRate = onSetPlayerTaxRate,
                            onExecuteDecision = onExecutePresidentialDecision
                        )
                    }
                    HudCommandModule.DEFESA_NACIONAL -> {
                        PlayerDefensePanel(
                            countrySim = playerSim,
                            diplomacy = gameState.diplomacy,
                            countriesById = gameState.countries,
                            onExecuteDecision = onExecutePresidentialDecision,
                            onSelectCountryOnMap = onSelectCountryOnMap
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun PlayerGovernmentOrganizedPanel(
    playerSim: CountrySimState,
    gameState: GameState,
    onSelectCountryOnMap: (String) -> Unit,
    onExecutePresidentialDecision: (PresidentialDecisionRequest) -> Unit
) {
    var subTabIndex by remember { mutableIntStateOf(0) }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("hud_panel_governo"),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        TacticalSubTabStrip(
            tabs = listOf(
                stringResource(R.string.hud_gov_subtab_cabinet) to "gov_mod_cabinet",
                stringResource(R.string.tab_country_society) to "gov_mod_society",
                stringResource(R.string.tab_country_diplomacy) to "gov_mod_diplomacy"
            ),
            selectedIndex = subTabIndex,
            onSelect = { subTabIndex = it }
        )

        when (subTabIndex) {
            0 -> CountryGovernmentTab(
                countrySim = playerSim,
                onExecuteDecision = onExecutePresidentialDecision
            )
            1 -> CountrySocietyTab(
                countrySim = playerSim
            )
            else -> CountryDiplomacyTab(
                countrySim = playerSim,
                playerCountry = playerSim,
                diplomacy = gameState.diplomacy,
                countriesById = gameState.countries,
                currentDate = gameState.calendar,
                onExecuteDecision = onExecutePresidentialDecision,
                onSelectCountryOnMap = onSelectCountryOnMap
            )
        }
    }
}

@Composable
private fun moduleTitle(module: HudCommandModule): String = when (module) {
    HudCommandModule.GOVERNO -> stringResource(R.string.hud_btn_governo)
    HudCommandModule.RECURSOS -> stringResource(R.string.hud_btn_recursos)
    HudCommandModule.SEGURANCA -> stringResource(R.string.hud_btn_seguranca)
    HudCommandModule.FINANCAS -> stringResource(R.string.hud_btn_financas)
    HudCommandModule.DEFESA_NACIONAL -> stringResource(R.string.hud_btn_defesa)
}

private fun moduleIcon(module: HudCommandModule): ImageVector = when (module) {
    HudCommandModule.GOVERNO -> Icons.Filled.AccountBalance
    HudCommandModule.RECURSOS -> Icons.Filled.Inventory2
    HudCommandModule.SEGURANCA -> Icons.Filled.Shield
    HudCommandModule.FINANCAS -> Icons.Filled.AccountBalanceWallet
    HudCommandModule.DEFESA_NACIONAL -> Icons.Filled.MilitaryTech
}
