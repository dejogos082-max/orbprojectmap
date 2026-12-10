package com.example.ui

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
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
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.R
import com.example.simulation.CountrySimState
import com.example.simulation.EconomyConfig
import com.example.simulation.GameState
import com.example.simulation.PresidentialDecisionRequest
import com.example.ui.theme.OrbeColors

/**
 * Map-first ultra-compact bottom command layer (ORBE v1.14):
 * - 5 individually separated circular 3D metallic thematic medallions floating directly above
 *   the interactive map: Governo, Fábricas, Energia, Impostos, ONU.
 * - Cleanly leaves start clearance on compact phones for the bottom-left Radial Quick Toolbar.
 * - Dark iOS Liquid Glass command drawer slides smoothly above the medallions for all 7 modules
 *   (the 5 bottom dock panels + Infraestrutura and Orçamentos opened from the radial quick arc).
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
            .widthIn(max = 500.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        // Dark iOS Liquid Glass Command Drawer directly above the circular medallions
        AnimatedVisibility(
            visible = activeModule != null,
            enter = fadeIn(tween(170)) + slideInVertically(tween(200)) { it / 3 } + expandVertically(),
            exit = fadeOut(tween(140)) + slideOutVertically(tween(160)) { it / 3 } + shrinkVertically()
        ) {
            activeModule?.let { module ->
                TacticalCommandDrawer(
                    module = module,
                    playerSim = playerSim,
                    gameState = gameState,
                    onClose = { onSelectModule(null) },
                    onExecutePresidentialDecision = onExecutePresidentialDecision
                )
            }
        }

        // 5 Separated Floating Circular 3D Metallic Medallions (zero overlap with Bottom-Left Quick Button)
        BoxWithConstraints(
            modifier = Modifier.fillMaxWidth(),
            contentAlignment = Alignment.Center
        ) {
            val isVeryNarrow = maxWidth < 360.dp
            val needsQuickClearance = maxWidth < 460.dp
            val startClearance = if (needsQuickClearance) 52.dp else 0.dp
            val gap = when {
                isVeryNarrow -> 2.dp
                maxWidth < 410.dp -> 5.dp
                else -> 11.dp
            }
            val visualDiameter = if (isVeryNarrow) 38.dp else 43.dp

            Row(
                modifier = Modifier
                    .padding(start = startClearance, end = 2.dp, top = 2.dp, bottom = 2.dp)
                    .testTag("tactical_bottom_hud_dock"),
                horizontalArrangement = Arrangement.spacedBy(gap, Alignment.CenterHorizontally),
                verticalAlignment = Alignment.CenterVertically
            ) {
                HudCommandModule.bottomDockModules.forEach { module ->
                    MedallionCommandButton(
                        module = module,
                        contentDescriptionText = moduleTitle(module),
                        selected = activeModule == module,
                        visualSize = visualDiameter,
                        onClick = { onSelectModule(module) }
                    )
                }
            }
        }
    }
}

@Composable
private fun MedallionCommandButton(
    module: HudCommandModule,
    contentDescriptionText: String,
    selected: Boolean,
    visualSize: Dp,
    onClick: () -> Unit
) {
    val accent = moduleAccentColor(module)
    val liftY by animateDpAsState(
        targetValue = if (selected) (-5).dp else 0.dp,
        animationSpec = spring(
            dampingRatio = Spring.DampingRatioMediumBouncy,
            stiffness = Spring.StiffnessMedium
        ),
        label = "medallion_lift"
    )
    val scale by animateFloatAsState(
        targetValue = if (selected) 1.08f else 1.0f,
        animationSpec = spring(
            dampingRatio = Spring.DampingRatioMediumBouncy,
            stiffness = Spring.StiffnessMedium
        ),
        label = "medallion_scale"
    )

    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier
            .offset(y = liftY)
            .size(48.dp)
            .semantics { contentDescription = contentDescriptionText }
            .clip(CircleShape)
            .clickable(
                role = Role.Button,
                onClickLabel = contentDescriptionText,
                onClick = onClick
            )
            .testTag(module.testTag)
    ) {
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier
                .size(visualSize)
                .graphicsLayer {
                    scaleX = scale
                    scaleY = scale
                }
                .shadow(
                    elevation = if (selected) 14.dp else 8.dp,
                    shape = CircleShape,
                    ambientColor = if (selected) accent else Color.Black,
                    spotColor = if (selected) accent else Color.Black
                )
                .clip(CircleShape)
                .background(OrbeColors.PanelSurfaceSolid)
                .border(
                    width = if (selected) 2.dp else 1.15.dp,
                    color = if (selected) accent else OrbeColors.AccentCyan.copy(alpha = 0.55f),
                    shape = CircleShape
                )
        ) {
            Image(
                painter = painterResource(id = module.medallionDrawableRes),
                contentDescription = contentDescriptionText,
                contentScale = ContentScale.Crop,
                modifier = Modifier
                    .fillMaxSize()
                    .graphicsLayer {
                        scaleX = 1.16f
                        scaleY = 1.16f
                    }
            )
            if (selected) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(
                            Brush.radialGradient(
                                listOf(
                                    Color.Transparent,
                                    accent.copy(alpha = 0.22f)
                                )
                            )
                        )
                )
            }
        }
    }
}

@Composable
private fun TacticalCommandDrawer(
    module: HudCommandModule,
    playerSim: CountrySimState,
    gameState: GameState,
    onClose: () -> Unit,
    onExecutePresidentialDecision: (PresidentialDecisionRequest) -> Unit
) {
    val accent = moduleAccentColor(module)

    Surface(
        shape = RoundedCornerShape(22.dp),
        color = OrbeColors.IosGlassSurface,
        border = BorderStroke(0.95.dp, iosLiquidGlassBorder(accent, intensity = 1.05f)),
        shadowElevation = 18.dp,
        modifier = Modifier
            .fillMaxWidth()
            .testTag("tactical_command_drawer")
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .background(iosLiquidGlassSheen(accent))
                .padding(horizontal = 11.dp, vertical = 9.dp),
            verticalArrangement = Arrangement.spacedBy(7.dp)
        ) {
            // Ultra-compact iOS Liquid Glass Drawer Header
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    Image(
                        painter = painterResource(id = module.medallionDrawableRes),
                        contentDescription = null,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier
                            .size(28.dp)
                            .clip(CircleShape)
                            .border(1.dp, accent.copy(alpha = 0.8f), CircleShape)
                            .graphicsLayer {
                                scaleX = 1.15f
                                scaleY = 1.15f
                            }
                    )
                    Column {
                        Text(
                            text = moduleTitle(module),
                            style = MaterialTheme.typography.titleMedium.copy(
                                fontSize = 14.5.sp,
                                fontWeight = FontWeight.Bold,
                                lineHeight = 17.sp
                            ),
                            color = OrbeColors.TextPrimary,
                            maxLines = 1
                        )
                        Text(
                            text = "${playerSim.displayName} · ${EconomyConfig.formatOrbes(playerSim.economy.treasury)}",
                            style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp, lineHeight = 12.sp),
                            color = accent.copy(alpha = 0.92f),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }

                IosTextActionButton(
                    onClick = onClose,
                    contentColor = OrbeColors.TextSecondary,
                    contentPadding = PaddingValues(horizontal = 6.dp, vertical = 2.dp),
                    modifier = Modifier
                        .heightIn(min = 36.dp)
                        .testTag("close_command_drawer_button")
                ) {
                    Icon(
                        imageVector = Icons.Filled.Close,
                        contentDescription = stringResource(R.string.action_close),
                        modifier = Modifier.size(16.dp)
                    )
                }
            }

            AnimatedContent(
                targetState = module,
                transitionSpec = {
                    fadeIn(tween(160)).togetherWith(fadeOut(tween(120)))
                },
                label = "hud_module_content"
            ) { current ->
                when (current) {
                    HudCommandModule.GOVERNO -> {
                        GovernmentAndAssistantsPanel(
                            playerSim = playerSim,
                            gameState = gameState,
                            onExecuteDecision = onExecutePresidentialDecision
                        )
                    }
                    HudCommandModule.FABRICAS -> {
                        FactoriesPanel(
                            playerSim = playerSim,
                            gameState = gameState,
                            onExecuteDecision = onExecutePresidentialDecision
                        )
                    }
                    HudCommandModule.ENERGIA -> {
                        EnergyPanel(
                            playerSim = playerSim,
                            gameState = gameState,
                            onExecuteDecision = onExecutePresidentialDecision
                        )
                    }
                    HudCommandModule.IMPOSTOS -> {
                        TaxesPanel(
                            playerSim = playerSim,
                            gameState = gameState,
                            onExecuteDecision = onExecutePresidentialDecision
                        )
                    }
                    HudCommandModule.ONU -> {
                        UnitedNationsPanel(
                            playerSim = playerSim,
                            gameState = gameState,
                            onExecuteDecision = onExecutePresidentialDecision
                        )
                    }
                    HudCommandModule.INFRAESTRUTURA -> {
                        InfrastructurePanel(
                            playerSim = playerSim,
                            gameState = gameState,
                            onExecuteDecision = onExecutePresidentialDecision
                        )
                    }
                    HudCommandModule.ORCAMENTOS -> {
                        BudgetPanel(
                            playerSim = playerSim,
                            gameState = gameState,
                            onExecuteDecision = onExecutePresidentialDecision
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun moduleTitle(module: HudCommandModule): String = when (module) {
    HudCommandModule.GOVERNO -> stringResource(R.string.hud_btn_governo)
    HudCommandModule.FABRICAS -> stringResource(R.string.hud_btn_fabricas)
    HudCommandModule.ENERGIA -> stringResource(R.string.hud_btn_energia)
    HudCommandModule.IMPOSTOS -> stringResource(R.string.hud_btn_impostos)
    HudCommandModule.ONU -> stringResource(R.string.hud_btn_onu)
    HudCommandModule.INFRAESTRUTURA -> stringResource(R.string.hud_btn_infraestrutura)
    HudCommandModule.ORCAMENTOS -> stringResource(R.string.hud_btn_orcamentos)
}

private fun moduleAccentColor(module: HudCommandModule): Color = when (module) {
    HudCommandModule.GOVERNO -> OrbeColors.AccentGold
    HudCommandModule.FABRICAS -> Color(0xFFFFB74D)
    HudCommandModule.ENERGIA -> OrbeColors.AccentCyanBright
    HudCommandModule.IMPOSTOS -> OrbeColors.AccentGold
    HudCommandModule.ONU -> Color(0xFF60A5FA)
    HudCommandModule.INFRAESTRUTURA -> OrbeColors.AccentCyanBright
    HudCommandModule.ORCAMENTOS -> OrbeColors.AccentEmerald
}
