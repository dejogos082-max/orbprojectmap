package com.example.ui

import androidx.annotation.DrawableRes
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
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
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AccountBalance
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.DirectionsBoat
import androidx.compose.material.icons.filled.Flight
import androidx.compose.material.icons.filled.Verified
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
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
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.R
import com.example.geo.Country
import com.example.geo.CountryReliefProfile
import com.example.geo.GeoMath
import com.example.simulation.BilateralRelation
import com.example.simulation.CountrySimState
import com.example.simulation.DiplomacyActionQuotes
import com.example.simulation.DiplomacyConfig
import com.example.simulation.DiplomacySystem
import com.example.simulation.DiplomaticMissionPhase
import com.example.simulation.DiplomaticMissionRecord
import com.example.simulation.DiplomaticStatus
import com.example.simulation.DiplomaticTransportMode
import com.example.simulation.EconomyConfig
import com.example.simulation.GameState
import com.example.simulation.GovernmentConfig
import com.example.simulation.PresidentialDecisionRequest
import com.example.simulation.SimCalendarDate
import com.example.simulation.TreatyType
import com.example.ui.theme.OrbeColors
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import java.util.Locale
import java.util.UUID
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * Fluid 4-page horizontally swipeable Country Quick Panel (v1.12):
 * - Page 0 (Rápido): Compact 2×2 action widgets — Construir Embaixada, Aliança Defensiva,
 *   Aliança Ofensiva, Contrato Comercial.
 * - Page 1 (Tratados): Sculpted 3D metallic circular medallions — Dar Suporte, Pedir Ajuda,
 *   Ajuste Fiscal + active treaty summary strip.
 * - Page 2 (Relações): Full bilateral relations console with 3D metallic medallions — Atacar,
 *   Enviar Espiões, Aplicar/Remover Sanções, Aproximar, Aliviar Tensão, Não Agressão.
 * - Page 3 (Resumo): Zero-scroll Overview, Economy, and Relief stats + Assume Government.
 */
@Composable
fun CountryQuickSwipePanel(
    country: Country,
    gameStateFlow: StateFlow<GameState>,
    reliefAtlasRevisionFlow: StateFlow<Int>,
    getReliefProfile: (String) -> CountryReliefProfile?,
    onAssumeGovernment: () -> Unit,
    onExecutePresidentialDecision: (PresidentialDecisionRequest) -> Unit,
    onClose: () -> Unit,
    modifier: Modifier = Modifier
) {
    val gameState by gameStateFlow.collectAsStateWithLifecycle()
    val reliefRevision by reliefAtlasRevisionFlow.collectAsStateWithLifecycle()
    val countrySim = gameState.countries[country.id]
    val player = gameState.playerCountry
    val isPlayer = countrySim?.isPlayerCountry == true
    val isBilateral = player != null && countrySim != null && !isPlayer
    val reliefProfile = remember(country.id, reliefRevision) { getReliefProfile(country.id) }

    val initialPage = if (isPlayer) 3 else 0
    val pagerState = rememberPagerState(initialPage = initialPage, pageCount = { 4 })
    val scope = rememberCoroutineScope()

    var showSwitchGovConfirm by remember(country.id) { mutableStateOf(false) }
    var showAttackConfirm by remember(country.id) { mutableStateOf(false) }

    val relation = remember(gameState.diplomacy, player?.countryId, country.id) {
        if (isBilateral) {
            DiplomacySystem.getRelation(gameState.diplomacy, player!!.countryId, country.id)
        } else {
            null
        }
    }
    val activeMission = remember(gameState.diplomacy.activeMissions, player?.countryId, country.id) {
        if (isBilateral) {
            gameState.diplomacy.activeMissionBetween(player!!.countryId, country.id)
        } else {
            null
        }
    }
    val quotes = remember(player, relation, gameState.calendar) {
        if (isBilateral && relation != null) {
            DiplomacySystem.computeActionQuotes(player!!, relation, gameState.calendar)
        } else {
            null
        }
    }

    val statusAccent = when {
        isPlayer -> OrbeColors.AccentEmerald
        relation?.atWar == true -> OrbeColors.IosCoral
        relation?.status == DiplomaticStatus.ALLY -> OrbeColors.AccentEmerald
        relation?.status == DiplomaticStatus.CORDIAL -> OrbeColors.AccentCyanBright
        relation?.status == DiplomaticStatus.HOSTILE || relation?.status == DiplomaticStatus.TENSE -> OrbeColors.IosCoral
        else -> OrbeColors.AccentGold
    }

    val metrics = LocalHudMetrics.current

    BoxWithConstraints(modifier = modifier) {
        val isCompactWidth = metrics.isUltraDense || maxWidth < 360.dp

        Surface(
            shape = RoundedCornerShape(metrics.drawerCornerRadius),
            color = OrbeColors.IosGlassSurface,
            border = BorderStroke(
                0.85.dp,
                iosLiquidGlassBorder(accent = statusAccent, intensity = 1.0f)
            ),
            shadowElevation = 14.dp,
            modifier = Modifier
                .fillMaxWidth()
                .testTag("country_info_card")
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(
                        Brush.verticalGradient(
                            listOf(
                                OrbeColors.AccentCyan.copy(alpha = 0.09f),
                                OrbeColors.AccentGold.copy(alpha = 0.03f),
                                Color.Transparent
                            )
                        )
                    )
                    .padding(
                        horizontal = metrics.drawerPadH,
                        vertical = metrics.drawerPadV
                    ),
                verticalArrangement = Arrangement.spacedBy(metrics.sectionGap)
            ) {
                // Header: ISO + Nation Name + Status/Opinion Badges + Close
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(7.dp),
                        modifier = Modifier.weight(1f)
                    ) {
                        val code = country.iso2.ifEmpty { country.id }
                        Box(
                            contentAlignment = Alignment.Center,
                            modifier = Modifier
                                .clip(RoundedCornerShape(7.dp))
                                .background(
                                    Brush.linearGradient(
                                        listOf(
                                            OrbeColors.AccentGold.copy(alpha = 0.28f),
                                            OrbeColors.AccentCyan.copy(alpha = 0.16f)
                                        )
                                    )
                                )
                                .border(0.75.dp, OrbeColors.AccentGold.copy(alpha = 0.65f), RoundedCornerShape(7.dp))
                                .padding(horizontal = 5.5.dp, vertical = 2.dp)
                        ) {
                            Text(
                                text = code,
                                style = MaterialTheme.typography.labelSmall.copy(
                                    fontSize = metrics.subtitleSp,
                                    fontWeight = FontWeight.Bold
                                ),
                                color = OrbeColors.AccentGold
                            )
                        }
                        Column(modifier = Modifier.weight(1f)) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                Text(
                                    text = country.name,
                                    style = MaterialTheme.typography.titleMedium.copy(
                                        fontSize = metrics.drawerTitleSp,
                                        lineHeight = (metrics.drawerTitleSp.value + 2f).sp,
                                        fontWeight = FontWeight.Bold
                                    ),
                                    color = OrbeColors.TextPrimary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f, fill = false)
                                )
                                if (isBilateral && relation != null) {
                                    StatusMiniChip(
                                        text = if (relation.atWar) stringResource(R.string.country_badge_at_war) else relation.status.labelPt,
                                        accent = statusAccent
                                    )
                                } else if (isPlayer) {
                                    StatusMiniChip(
                                        text = stringResource(R.string.badge_your_government),
                                        accent = OrbeColors.AccentEmerald
                                    )
                                }
                            }
                            val subtitleText = buildString {
                                if (country.capital.isNotEmpty()) append(country.capital)
                                if (isBilateral && relation != null) {
                                    if (isNotEmpty()) append(" · ")
                                    append("Op. ${DiplomacyConfig.formatOpinion(relation.opinionToward(player!!.countryId))}")
                                    append(" · Tensão ${relation.tension.roundToInt()}")
                                } else if (country.continent.isNotEmpty()) {
                                    if (isNotEmpty()) append(" · ")
                                    append(country.continent)
                                }
                            }
                            if (subtitleText.isNotEmpty()) {
                                Text(
                                    text = subtitleText,
                                    style = MaterialTheme.typography.labelSmall.copy(
                                        fontSize = metrics.microSp,
                                        lineHeight = (metrics.microSp.value + 2f).sp
                                    ),
                                    color = OrbeColors.TextSecondary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }

                    Surface(
                        shape = CircleShape,
                        color = OrbeColors.IosWidgetTile,
                        border = BorderStroke(0.75.dp, iosLiquidGlassBorder(OrbeColors.AccentCyanBright, intensity = 0.8f)),
                        modifier = Modifier
                            .size(metrics.actionButtonMinHeight)
                            .iosPressClickable(pressedScale = 0.90f, onClick = onClose)
                            .testTag("close_country_card_button")
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = Icons.Filled.Close,
                                contentDescription = stringResource(R.string.action_close),
                                tint = OrbeColors.TextMeta,
                                modifier = Modifier.size(metrics.iconSizeSmall)
                            )
                        }
                    }
                }

                // Active Diplomatic Mission Banner (7d Outbound + 7d Return, channel locked until return)
                if (activeMission != null) {
                    DiplomaticMissionStatusBanner(
                        mission = activeMission,
                        currentDate = gameState.calendar,
                        isCompact = isCompactWidth
                    )
                }

                // Interactive 4-Page iOS Liquid Glass Segmented Strip (Tap OR Drag horizontally!)
                val pageLabels = listOf(
                    stringResource(R.string.country_page_quick) to "country_page_tab_quick",
                    stringResource(R.string.country_page_treaties) to "country_page_tab_treaties",
                    stringResource(R.string.country_page_relations) to "country_page_tab_relations",
                    stringResource(R.string.country_page_overview) to "country_page_tab_overview"
                )
                TacticalSubTabStrip(
                    tabs = pageLabels,
                    selectedIndex = pagerState.currentPage,
                    onSelect = { idx ->
                        scope.launch { pagerState.animateScrollToPage(idx) }
                    }
                )

                // Fluid HorizontalPager for the 4 Country Panels (height-bounded & scrollable on short landscape screens)
                HorizontalPager(
                    state = pagerState,
                    beyondViewportPageCount = 1,
                    pageSpacing = 8.dp,
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = metrics.countryBodyMaxHeight)
                        .testTag("country_quick_pager")
                ) { pageIndex ->
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .verticalScroll(rememberScrollState())
                    ) {
                        when (pageIndex) {
                            0 -> CountryQuickActionsPage(
                                countrySim = countrySim,
                                player = player,
                                gameState = gameState,
                                relation = relation,
                                activeMission = activeMission,
                                quotes = quotes,
                                isCompact = isCompactWidth,
                                onExecuteDecision = onExecutePresidentialDecision
                            )
                            1 -> CountryTreatiesMedallionPage(
                                countrySim = countrySim,
                                player = player,
                                gameState = gameState,
                                relation = relation,
                                activeMission = activeMission,
                                quotes = quotes,
                                isCompact = isCompactWidth,
                                onExecuteDecision = onExecutePresidentialDecision
                            )
                            2 -> CountryRelationsFullPage(
                                countrySim = countrySim,
                                player = player,
                                gameState = gameState,
                                relation = relation,
                                activeMission = activeMission,
                                quotes = quotes,
                                isCompact = isCompactWidth,
                                onRequestAttack = { showAttackConfirm = true },
                                onExecuteDecision = onExecutePresidentialDecision
                            )
                            else -> CountryOverviewEconomyReliefPage(
                                country = country,
                                countrySim = countrySim,
                                isPlayer = isPlayer,
                                reliefProfile = reliefProfile,
                                onAssumeClick = {
                                    if (gameState.playerCountryId != null || gameState.tickCount > 0L) {
                                        showSwitchGovConfirm = true
                                    } else {
                                        onAssumeGovernment()
                                    }
                                }
                            )
                        }
                    }
                }

                // Subtle swipe dot bar
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.Center
                ) {
                    for (i in 0 until 4) {
                        val active = pagerState.currentPage == i
                        Box(
                            modifier = Modifier
                                .padding(horizontal = 2.5.dp)
                                .size(width = if (active) 14.dp else 4.5.dp, height = 3.5.dp)
                                .clip(CircleShape)
                                .background(
                                    if (active) OrbeColors.AccentCyanBright
                                    else OrbeColors.TextSecondary.copy(alpha = 0.32f)
                                )
                        )
                    }
                }
            }
        }
    }

    if (showSwitchGovConfirm) {
        SwitchGovernmentConfirmDialog(
            targetCountryName = country.name,
            currentCountryName = gameState.playerCountry?.displayName,
            onDismiss = { showSwitchGovConfirm = false },
            onConfirm = {
                showSwitchGovConfirm = false
                onAssumeGovernment()
            }
        )
    }

    if (showAttackConfirm && isBilateral && quotes != null) {
        AttackConfirmDialog(
            targetCountryName = country.name,
            costFormatted = EconomyConfig.formatOrbes(quotes.attackCostMillions),
            onDismiss = { showAttackConfirm = false },
            onConfirm = {
                showAttackConfirm = false
                onExecutePresidentialDecision(
                    PresidentialDecisionRequest.LaunchMilitaryAttack(
                        targetCountryId = country.id,
                        decisionKey = "atk_${player!!.countryId}_${country.id}_${UUID.randomUUID().toString().take(6)}"
                    )
                )
            }
        )
    }
}

// ============================================================================================
// PAGE 0: AÇÕES RÁPIDAS (Embaixada · Aliança Defensiva · Aliança Ofensiva · Contrato Comercial)
// ============================================================================================

@Composable
private fun CountryQuickActionsPage(
    countrySim: CountrySimState?,
    player: CountrySimState?,
    gameState: GameState,
    relation: BilateralRelation?,
    activeMission: DiplomaticMissionRecord?,
    quotes: DiplomacyActionQuotes?,
    isCompact: Boolean,
    onExecuteDecision: (PresidentialDecisionRequest) -> Unit
) {
    if (countrySim == null || player == null || relation == null || quotes == null) {
        OwnCountryDiplomaticSummaryView(countrySim = countrySim, gameState = gameState)
        return
    }

    val activeTreaties = gameState.diplomacy.activeTreatiesBetween(player.countryId, countrySim.countryId)
    val openProposals = gameState.diplomacy.openProposalsBetween(player.countryId, countrySim.countryId)
    val channelBusy = activeMission != null
    val missionDaysLeft = activeMission?.let { DiplomacySystem.missionTotalRemainingDays(it, gameState.calendar) } ?: 0
    val embassyDaysLeft = DiplomacySystem.embassyRemainingDays(relation, gameState.calendar)
    val embassyProgress = if (relation.embassyUnderConstruction) {
        ((DiplomacyConfig.EMBASSY_CONSTRUCTION_DAYS - embassyDaysLeft).toFloat() / DiplomacyConfig.EMBASSY_CONSTRUCTION_DAYS.toFloat()).coerceIn(0.04f, 0.98f)
    } else {
        null
    }

    fun treatyStatusText(type: TreatyType): Pair<String, Color> {
        val active = activeTreaties.any { it.type == type }
        val open = openProposals.any { it.treatyType == type }
        return when {
            active -> "Ativa" to OrbeColors.AccentEmerald
            open -> "Em análise" to OrbeColors.AccentGold
            channelBusy -> "Em trânsito (${missionDaysLeft}d)" to OrbeColors.AccentGold
            relation.embassyUnderConstruction -> "Obra · ${embassyDaysLeft}d" to OrbeColors.AccentGold
            !relation.embassyEstablished -> "Req. embaixada" to OrbeColors.TextSecondary
            relation.atWar || relation.status == DiplomaticStatus.HOSTILE -> "Hostil" to OrbeColors.IosCoral
            else -> "Propor · 7+7d" to OrbeColors.AccentCyanBright
        }
    }

    val defStatus = treatyStatusText(TreatyType.DEFENSIVE_ALLIANCE)
    val offStatus = treatyStatusText(TreatyType.OFFENSIVE_ALLIANCE)
    val tradeStatus = treatyStatusText(TreatyType.TRADE_AGREEMENT)

    val embassyTitle = when {
        relation.embassyEstablished -> stringResource(R.string.country_action_embassy_active)
        relation.embassyUnderConstruction -> stringResource(R.string.country_action_embassy_building)
        else -> stringResource(R.string.diplo_build_embassy)
    }
    val embassySub = when {
        relation.embassyEstablished -> stringResource(R.string.country_action_embassy_active) to OrbeColors.AccentEmerald
        relation.embassyUnderConstruction -> stringResource(R.string.country_action_embassy_days_left, embassyDaysLeft) to OrbeColors.AccentGold
        else -> stringResource(R.string.country_action_embassy_one_month, EconomyConfig.formatOrbes(quotes.embassyCostMillions)) to OrbeColors.AccentGold
    }

    Column(verticalArrangement = Arrangement.spacedBy(if (isCompact) 5.dp else 6.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(if (isCompact) 5.dp else 6.dp)
        ) {
            QuickActionWidgetTile(
                title = embassyTitle,
                subtitle = embassySub.first,
                medallionRes = R.drawable.medallion_governo_1796786332106,
                accent = embassySub.second,
                highlighted = relation.embassyEstablished || relation.embassyUnderConstruction,
                enabled = !relation.embassyEstablished && !relation.embassyUnderConstruction && !relation.atWar,
                progressFraction = embassyProgress,
                isCompact = isCompact,
                testTag = "diplo_build_embassy_button",
                onClick = {
                    onExecuteDecision(
                        PresidentialDecisionRequest.BuildEmbassy(
                            targetCountryId = countrySim.countryId,
                            decisionKey = "emb_${player.countryId}_${countrySim.countryId}_${UUID.randomUUID().toString().take(6)}"
                        )
                    )
                },
                modifier = Modifier.weight(1f)
            )
            QuickActionWidgetTile(
                title = stringResource(R.string.country_action_def_alliance),
                subtitle = defStatus.first,
                medallionRes = R.drawable.medallion_defesa_1796786334627,
                accent = defStatus.second,
                highlighted = activeTreaties.any { it.type == TreatyType.DEFENSIVE_ALLIANCE },
                enabled = !channelBusy && !activeTreaties.any { it.type == TreatyType.DEFENSIVE_ALLIANCE } && !openProposals.any { it.treatyType == TreatyType.DEFENSIVE_ALLIANCE },
                isCompact = isCompact,
                testTag = "quick_defensive_alliance_button",
                onClick = {
                    onExecuteDecision(
                        PresidentialDecisionRequest.ProposeTreaty(
                            targetCountryId = countrySim.countryId,
                            treatyType = TreatyType.DEFENSIVE_ALLIANCE,
                            durationMonths = TreatyType.DEFENSIVE_ALLIANCE.defaultDurationMonths,
                            decisionKey = "def_${player.countryId}_${countrySim.countryId}_${UUID.randomUUID().toString().take(6)}"
                        )
                    )
                },
                modifier = Modifier.weight(1f)
            )
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(if (isCompact) 5.dp else 6.dp)
        ) {
            QuickActionWidgetTile(
                title = stringResource(R.string.country_action_off_alliance),
                subtitle = offStatus.first,
                medallionRes = R.drawable.img_medallion_attack_1796843622148,
                accent = offStatus.second,
                highlighted = activeTreaties.any { it.type == TreatyType.OFFENSIVE_ALLIANCE },
                enabled = !channelBusy && !activeTreaties.any { it.type == TreatyType.OFFENSIVE_ALLIANCE } && !openProposals.any { it.treatyType == TreatyType.OFFENSIVE_ALLIANCE },
                isCompact = isCompact,
                testTag = "quick_offensive_alliance_button",
                onClick = {
                    onExecuteDecision(
                        PresidentialDecisionRequest.ProposeTreaty(
                            targetCountryId = countrySim.countryId,
                            treatyType = TreatyType.OFFENSIVE_ALLIANCE,
                            durationMonths = TreatyType.OFFENSIVE_ALLIANCE.defaultDurationMonths,
                            decisionKey = "off_${player.countryId}_${countrySim.countryId}_${UUID.randomUUID().toString().take(6)}"
                        )
                    )
                },
                modifier = Modifier.weight(1f)
            )
            QuickActionWidgetTile(
                title = stringResource(R.string.country_action_trade_contract),
                subtitle = tradeStatus.first,
                medallionRes = R.drawable.medallion_financas_1796786335077,
                accent = tradeStatus.second,
                highlighted = activeTreaties.any { it.type == TreatyType.TRADE_AGREEMENT },
                enabled = !channelBusy && !activeTreaties.any { it.type == TreatyType.TRADE_AGREEMENT } && !openProposals.any { it.treatyType == TreatyType.TRADE_AGREEMENT },
                isCompact = isCompact,
                testTag = "quick_trade_contract_button",
                onClick = {
                    onExecuteDecision(
                        PresidentialDecisionRequest.ProposeTreaty(
                            targetCountryId = countrySim.countryId,
                            treatyType = TreatyType.TRADE_AGREEMENT,
                            durationMonths = TreatyType.TRADE_AGREEMENT.defaultDurationMonths,
                            decisionKey = "trd_${player.countryId}_${countrySim.countryId}_${UUID.randomUUID().toString().take(6)}"
                        )
                    )
                },
                modifier = Modifier.weight(1f)
            )
        }
    }
}

@Composable
private fun QuickActionWidgetTile(
    title: String,
    subtitle: String,
    @DrawableRes medallionRes: Int,
    accent: Color,
    highlighted: Boolean,
    enabled: Boolean,
    isCompact: Boolean,
    testTag: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    progressFraction: Float? = null
) {
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = if (highlighted) accent.copy(alpha = 0.16f) else OrbeColors.IosWidgetTile,
        border = BorderStroke(
            width = if (highlighted) 1.0.dp else 0.8.dp,
            brush = iosLiquidGlassBorder(
                accent = accent,
                intensity = if (highlighted) 1.15f else if (enabled) 0.85f else 0.45f
            )
        ),
        modifier = modifier
            .heightIn(min = if (isCompact) 54.dp else 58.dp)
            .iosPressClickable(enabled = enabled, pressedScale = 0.96f, onClick = onClick)
            .testTag(testTag)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .background(iosLiquidGlassSheen(accent))
                .padding(horizontal = if (isCompact) 6.dp else 8.dp, vertical = 6.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(if (isCompact) 6.dp else 8.dp)
            ) {
                MetallicMiniMedallion(
                    drawableRes = medallionRes,
                    accent = accent,
                    diameter = if (isCompact) 32.dp else 36.dp,
                    active = highlighted
                )
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(1.dp)
                ) {
                    Text(
                        text = title,
                        style = MaterialTheme.typography.labelLarge.copy(
                            fontSize = if (isCompact) 10.sp else 11.sp,
                            lineHeight = 12.5.sp,
                            fontWeight = FontWeight.Bold
                        ),
                        color = OrbeColors.TextPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = subtitle,
                        style = MaterialTheme.typography.labelSmall.copy(
                            fontSize = if (isCompact) 8.8.sp else 9.4.sp,
                            lineHeight = 11.sp,
                            fontWeight = FontWeight.SemiBold
                        ),
                        color = accent,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
            if (progressFraction != null) {
                IosSlimProgressBar(
                    progress = progressFraction,
                    color = accent,
                    height = 3.5.dp
                )
            }
        }
    }
}

@Composable
private fun DiplomaticMissionStatusBanner(
    mission: DiplomaticMissionRecord,
    currentDate: SimCalendarDate,
    isCompact: Boolean
) {
    val isAir = mission.transportMode == DiplomaticTransportMode.AIRPLANE
    val isReturning = mission.phase == DiplomaticMissionPhase.RETURNING
    val legRemaining = DiplomacySystem.missionLegRemainingDays(mission, currentDate)
    val totalDays = (DiplomacyConfig.DIPLOMATIC_TRANSIT_LEG_DAYS * 2).coerceAtLeast(1)
    val totalRemaining = DiplomacySystem.missionTotalRemainingDays(mission, currentDate).coerceIn(0, totalDays)
    val elapsedDays = (totalDays - totalRemaining).coerceIn(0, totalDays)
    val progress = (elapsedDays.toFloat() / totalDays.toFloat()).coerceIn(0.06f, 0.98f)
    val accent = if (isAir) OrbeColors.AccentGold else OrbeColors.AccentCyanBright

    val statusText = when {
        isAir && !isReturning -> stringResource(R.string.country_mission_plane_outbound, legRemaining)
        isAir && isReturning -> stringResource(R.string.country_mission_plane_returning, legRemaining)
        !isAir && !isReturning -> stringResource(R.string.country_mission_ship_outbound, legRemaining)
        else -> stringResource(R.string.country_mission_ship_returning, legRemaining)
    }

    Surface(
        shape = RoundedCornerShape(12.dp),
        color = accent.copy(alpha = 0.14f),
        border = BorderStroke(0.85.dp, iosLiquidGlassBorder(accent, intensity = 1.0f)),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("diplomatic_mission_banner")
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 9.dp, vertical = 6.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(7.dp)
            ) {
                Icon(
                    imageVector = if (isAir) Icons.Filled.Flight else Icons.Filled.DirectionsBoat,
                    contentDescription = null,
                    tint = accent,
                    modifier = Modifier.size(if (isCompact) 14.dp else 16.dp)
                )
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = statusText,
                        style = MaterialTheme.typography.labelLarge.copy(
                            fontSize = if (isCompact) 9.8.sp else 10.5.sp,
                            fontWeight = FontWeight.Bold
                        ),
                        color = OrbeColors.TextPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = stringResource(R.string.country_mission_wait_return),
                        style = MaterialTheme.typography.labelSmall.copy(fontSize = 8.6.sp),
                        color = accent,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
            IosSlimProgressBar(
                progress = progress,
                color = accent,
                height = 3.5.dp
            )
        }
    }
}

// ============================================================================================
// PAGE 1: TRATADOS (Medalhões Redondos 3D: Dar Suporte · Pedir Ajuda · Ajuste Fiscal)
// ============================================================================================

@Composable
private fun CountryTreatiesMedallionPage(
    countrySim: CountrySimState?,
    player: CountrySimState?,
    gameState: GameState,
    relation: BilateralRelation?,
    activeMission: DiplomaticMissionRecord?,
    quotes: DiplomacyActionQuotes?,
    isCompact: Boolean,
    onExecuteDecision: (PresidentialDecisionRequest) -> Unit
) {
    if (countrySim == null || player == null || relation == null || quotes == null) {
        OwnCountryDiplomaticSummaryView(countrySim = countrySim, gameState = gameState)
        return
    }

    val activeTreaties = gameState.diplomacy.activeTreatiesBetween(player.countryId, countrySim.countryId)
    val openProposals = gameState.diplomacy.openProposalsBetween(player.countryId, countrySim.countryId)
    val channelBusy = activeMission != null
    val medallionDiameter = if (isCompact) 48.dp else 54.dp

    Column(verticalArrangement = Arrangement.spacedBy(7.dp)) {
        // 3 Sculpted 3D Metallic Round Medallion Widgets
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = 2.dp),
            horizontalArrangement = Arrangement.SpaceEvenly,
            verticalAlignment = Alignment.Top
        ) {
            RoundMedallionActionWidget(
                label = stringResource(R.string.country_action_give_support),
                subLabel = if (channelBusy) "Em trânsito" else EconomyConfig.formatOrbes(quotes.supportCostMillions),
                drawableRes = R.drawable.img_medallion_support_1796843619584,
                accent = OrbeColors.AccentEmerald,
                diameter = medallionDiameter,
                active = false,
                enabled = !channelBusy && !relation.atWar,
                testTag = "treaty_give_support_button",
                onClick = {
                    onExecuteDecision(
                        PresidentialDecisionRequest.SendSupport(
                            targetCountryId = countrySim.countryId,
                            decisionKey = "sup_${player.countryId}_${countrySim.countryId}_${UUID.randomUUID().toString().take(6)}"
                        )
                    )
                },
                modifier = Modifier.weight(1f)
            )

            RoundMedallionActionWidget(
                label = stringResource(R.string.country_action_request_aid),
                subLabel = if (channelBusy) "Em trânsito" else if (relation.opinionToward(player.countryId) >= 18.0) "Favorável" else "Via aliança",
                drawableRes = R.drawable.img_medallion_request_aid_1796843620751,
                accent = OrbeColors.AccentCyanBright,
                diameter = medallionDiameter,
                active = false,
                enabled = !channelBusy && !relation.atWar && !relation.sanctionsActive,
                testTag = "treaty_request_aid_button",
                onClick = {
                    onExecuteDecision(
                        PresidentialDecisionRequest.RequestAid(
                            targetCountryId = countrySim.countryId,
                            decisionKey = "aid_${player.countryId}_${countrySim.countryId}_${UUID.randomUUID().toString().take(6)}"
                        )
                    )
                },
                modifier = Modifier.weight(1f)
            )

            RoundMedallionActionWidget(
                label = stringResource(R.string.country_action_fiscal_adjust),
                subLabel = if (channelBusy) "Em trânsito" else if (relation.fiscalAccordActive) "Ativo" else EconomyConfig.formatOrbes(quotes.fiscalAdjustmentCostMillions),
                drawableRes = R.drawable.img_medallion_fiscal_1796843621179,
                accent = OrbeColors.AccentGold,
                diameter = medallionDiameter,
                active = relation.fiscalAccordActive,
                enabled = !channelBusy && !relation.atWar && !relation.sanctionsActive,
                testTag = "treaty_fiscal_adjust_button",
                onClick = {
                    onExecuteDecision(
                        PresidentialDecisionRequest.BilateralFiscalAdjustment(
                            targetCountryId = countrySim.countryId,
                            decisionKey = "fisc_${player.countryId}_${countrySim.countryId}_${UUID.randomUUID().toString().take(6)}"
                        )
                    )
                },
                modifier = Modifier.weight(1f)
            )
        }

        // Compact Active Treaty & Pact Footer Strip
        Surface(
            shape = RoundedCornerShape(11.dp),
            color = OrbeColors.InputSurface,
            border = BorderStroke(0.75.dp, OrbeColors.IosGlassHairline.copy(alpha = 0.45f)),
            modifier = Modifier.fillMaxWidth()
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 8.dp, vertical = 5.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                val summary = when {
                    activeTreaties.isNotEmpty() -> "Tratados ativos: ${activeTreaties.joinToString(" · ") { it.type.shortLabelPt }}"
                    openProposals.isNotEmpty() -> "Propostas em análise: ${openProposals.size}"
                    relation.fiscalAccordActive -> "Ajuste fiscal bilateral em vigor"
                    else -> "Nenhum tratado assinado ainda"
                }
                Text(
                    text = summary,
                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.5.sp),
                    color = if (activeTreaties.isNotEmpty() || relation.fiscalAccordActive) OrbeColors.AccentCyanBright else OrbeColors.TextSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                if (!channelBusy && relation.embassyEstablished && activeTreaties.none { it.type == TreatyType.ECONOMIC_COOPERATION }) {
                    Spacer(Modifier.width(6.dp))
                    Surface(
                        shape = RoundedCornerShape(8.dp),
                        color = OrbeColors.AccentCyan.copy(alpha = 0.18f),
                        border = BorderStroke(0.8.dp, iosLiquidGlassBorder(OrbeColors.AccentCyanBright)),
                        modifier = Modifier.iosPressClickable(pressedScale = 0.94f) {
                            onExecuteDecision(
                                PresidentialDecisionRequest.ProposeTreaty(
                                    targetCountryId = countrySim.countryId,
                                    treatyType = TreatyType.ECONOMIC_COOPERATION,
                                    durationMonths = TreatyType.ECONOMIC_COOPERATION.defaultDurationMonths,
                                    decisionKey = "coop_${player.countryId}_${countrySim.countryId}_${UUID.randomUUID().toString().take(6)}"
                                )
                            )
                        }
                    ) {
                        Text(
                            text = "+ Cooperação",
                            style = MaterialTheme.typography.labelSmall.copy(
                                fontSize = 9.sp,
                                fontWeight = FontWeight.Bold
                            ),
                            color = OrbeColors.AccentCyanBright,
                            modifier = Modifier.padding(horizontal = 7.dp, vertical = 3.dp)
                        )
                    }
                }
            }
        }
    }
}

// ============================================================================================
// PAGE 2: RELAÇÕES (Painel Completo: Atacar · Espiões · Sanções · Aproximar · Tensão · Pacto)
// ============================================================================================

@Composable
private fun CountryRelationsFullPage(
    countrySim: CountrySimState?,
    player: CountrySimState?,
    gameState: GameState,
    relation: BilateralRelation?,
    activeMission: DiplomaticMissionRecord?,
    quotes: DiplomacyActionQuotes?,
    isCompact: Boolean,
    onRequestAttack: () -> Unit,
    onExecuteDecision: (PresidentialDecisionRequest) -> Unit
) {
    if (countrySim == null || player == null || relation == null || quotes == null) {
        OwnCountryDiplomaticSummaryView(countrySim = countrySim, gameState = gameState)
        return
    }

    val activeTreaties = gameState.diplomacy.activeTreatiesBetween(player.countryId, countrySim.countryId)
    val hasNonAggression = activeTreaties.any { it.type == TreatyType.NON_AGGRESSION_PACT }
    val channelBusy = activeMission != null
    val medallionDiameter = if (isCompact) 38.dp else 42.dp

    Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
        // Live Bilateral Intel / Metrics Strip
        Surface(
            shape = RoundedCornerShape(10.dp),
            color = OrbeColors.InputSurface,
            border = BorderStroke(0.75.dp, OrbeColors.IosGlassHairline.copy(alpha = 0.45f)),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(
                modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                verticalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "Opinião ${DiplomacyConfig.formatOpinion(relation.opinionToward(player.countryId))} · Conf. ${relation.trust.roundToInt()} · Tensão ${relation.tension.roundToInt()}",
                        style = MaterialTheme.typography.labelSmall.copy(
                            fontSize = if (isCompact) 8.8.sp else 9.5.sp,
                            fontWeight = FontWeight.SemiBold
                        ),
                        color = OrbeColors.TextMeta,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    if (relation.sanctionsActive) {
                        StatusMiniChip(
                            text = stringResource(R.string.country_badge_sanctioned),
                            accent = OrbeColors.IosCoral
                        )
                    }
                }
                relation.lastIntelReportPt?.let { intel ->
                    Text(
                        text = "${stringResource(R.string.country_intel_prefix)} $intel",
                        style = MaterialTheme.typography.labelSmall.copy(fontSize = 8.8.sp),
                        color = OrbeColors.AccentCyanBright,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.testTag("relations_intel_report")
                    )
                }
            }
        }

        // Row 1: Hostile & Covert Strategic Operations (Atacar · Enviar Espiões · Aplicar Sanções)
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceEvenly
        ) {
            RoundMedallionActionWidget(
                label = stringResource(R.string.country_action_attack),
                subLabel = if (relation.atWar) "Atacar+" else EconomyConfig.formatOrbes(quotes.attackCostMillions),
                drawableRes = R.drawable.img_medallion_attack_1796843622148,
                accent = OrbeColors.IosCoral,
                diameter = medallionDiameter,
                active = relation.atWar,
                enabled = true,
                compactText = true,
                testTag = "relations_attack_button",
                onClick = onRequestAttack,
                modifier = Modifier.weight(1f)
            )

            RoundMedallionActionWidget(
                label = stringResource(R.string.country_action_spies),
                subLabel = EconomyConfig.formatOrbes(quotes.espionageCostMillions),
                drawableRes = R.drawable.img_medallion_espionage_1796843622150,
                accent = OrbeColors.AccentCyanBright,
                diameter = medallionDiameter,
                active = relation.lastIntelReportPt != null,
                enabled = true,
                compactText = true,
                testTag = "relations_spies_button",
                onClick = {
                    onExecuteDecision(
                        PresidentialDecisionRequest.SendSpies(
                            targetCountryId = countrySim.countryId,
                            decisionKey = "spy_${player.countryId}_${countrySim.countryId}_${UUID.randomUUID().toString().take(6)}"
                        )
                    )
                },
                modifier = Modifier.weight(1f)
            )

            RoundMedallionActionWidget(
                label = if (relation.sanctionsActive) {
                    stringResource(R.string.country_action_lift_sanctions)
                } else {
                    stringResource(R.string.country_action_sanctions)
                },
                subLabel = if (relation.sanctionsActive) "Suspender" else "Bloqueio",
                drawableRes = R.drawable.medallion_financas_1796786335077,
                accent = if (relation.sanctionsActive) OrbeColors.AccentGold else OrbeColors.IosCoral,
                diameter = medallionDiameter,
                active = relation.sanctionsActive,
                enabled = true,
                compactText = true,
                testTag = "relations_sanctions_button",
                onClick = {
                    onExecuteDecision(
                        PresidentialDecisionRequest.ToggleSanctions(
                            targetCountryId = countrySim.countryId,
                            decisionKey = "sanc_${player.countryId}_${countrySim.countryId}_${UUID.randomUUID().toString().take(6)}"
                        )
                    )
                },
                modifier = Modifier.weight(1f)
            )
        }

        // Row 2: Diplomatic Stabilization (Aproximar · Aliviar Tensão · Não Agressão)
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceEvenly
        ) {
            RoundMedallionActionWidget(
                label = stringResource(R.string.country_action_improve_short),
                subLabel = if (channelBusy) "Em trânsito" else EconomyConfig.formatOrbes(quotes.improveRelationsCostMillions),
                drawableRes = R.drawable.img_medallion_support_1796843619584,
                accent = OrbeColors.AccentEmerald,
                diameter = medallionDiameter,
                active = false,
                enabled = !channelBusy,
                compactText = true,
                testTag = "diplo_improve_relations_button",
                onClick = {
                    onExecuteDecision(
                        PresidentialDecisionRequest.ImproveRelations(
                            targetCountryId = countrySim.countryId,
                            decisionKey = "imp_${player.countryId}_${countrySim.countryId}_${UUID.randomUUID().toString().take(6)}"
                        )
                    )
                },
                modifier = Modifier.weight(1f)
            )

            RoundMedallionActionWidget(
                label = stringResource(R.string.country_action_ease_short),
                subLabel = if (channelBusy) "Em trânsito" else EconomyConfig.formatOrbes(quotes.reduceTensionCostMillions),
                drawableRes = R.drawable.medallion_seguranca_1796786333063,
                accent = OrbeColors.AccentCyan,
                diameter = medallionDiameter,
                active = false,
                enabled = !channelBusy && relation.tension > 1.0,
                compactText = true,
                testTag = "diplo_reduce_tension_button",
                onClick = {
                    onExecuteDecision(
                        PresidentialDecisionRequest.ReduceTension(
                            targetCountryId = countrySim.countryId,
                            decisionKey = "ten_${player.countryId}_${countrySim.countryId}_${UUID.randomUUID().toString().take(6)}"
                        )
                    )
                },
                modifier = Modifier.weight(1f)
            )

            RoundMedallionActionWidget(
                label = stringResource(R.string.country_action_non_aggression),
                subLabel = if (hasNonAggression) "Ativo" else if (channelBusy) "Em trânsito" else "Pacto 7+7d",
                drawableRes = R.drawable.medallion_defesa_1796786334627,
                accent = if (hasNonAggression) OrbeColors.AccentEmerald else OrbeColors.AccentGold,
                diameter = medallionDiameter,
                active = hasNonAggression,
                enabled = !channelBusy && !hasNonAggression,
                compactText = true,
                testTag = "relations_non_aggression_button",
                onClick = {
                    onExecuteDecision(
                        PresidentialDecisionRequest.ProposeTreaty(
                            targetCountryId = countrySim.countryId,
                            treatyType = TreatyType.NON_AGGRESSION_PACT,
                            durationMonths = TreatyType.NON_AGGRESSION_PACT.defaultDurationMonths,
                            decisionKey = "nap_${player.countryId}_${countrySim.countryId}_${UUID.randomUUID().toString().take(6)}"
                        )
                    )
                },
                modifier = Modifier.weight(1f)
            )
        }
    }
}

// ============================================================================================
// PAGE 3: RESUMO, ECONOMIA & RELEVO (Zero-Scroll)
// ============================================================================================

@Composable
private fun CountryOverviewEconomyReliefPage(
    country: Country,
    countrySim: CountrySimState?,
    isPlayer: Boolean,
    reliefProfile: CountryReliefProfile?,
    onAssumeClick: () -> Unit
) {
    var subTab by remember(country.id) { mutableIntStateOf(0) }

    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        TacticalSubTabStrip(
            tabs = listOf(
                stringResource(R.string.tab_country_general) to "tab_country_general",
                stringResource(R.string.tab_country_economy) to "tab_country_economy",
                stringResource(R.string.tab_country_relief) to "tab_country_relief"
            ),
            selectedIndex = subTab,
            onSelect = { subTab = it }
        )

        AnimatedContent(
            targetState = subTab,
            transitionSpec = { fadeIn(tween(140)).togetherWith(fadeOut(tween(110))) },
            label = "country_overview_subtab"
        ) { current ->
            when (current) {
                0 -> {
                    val livePop = countrySim?.populationState?.totalPopulation ?: country.pop
                    Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(5.dp)
                        ) {
                            IosCompactKpiTile(
                                label = stringResource(R.string.label_population),
                                value = GeoMath.formatPopulation(livePop),
                                accent = OrbeColors.TextPrimary,
                                modifier = Modifier.weight(1f)
                            )
                            IosCompactKpiTile(
                                label = stringResource(R.string.label_area),
                                value = if (country.areaKm > 0L) "${GeoMath.formatAreaKm(country.areaKm)} km²" else "—",
                                accent = OrbeColors.AccentCyanBright,
                                modifier = Modifier.weight(1f)
                            )
                        }
                        if (countrySim != null) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(5.dp)
                            ) {
                                IosCompactKpiTile(
                                    label = stringResource(R.string.onboarding_metric_regime),
                                    value = countrySim.government.governmentType.labelPt,
                                    accent = OrbeColors.AccentGold,
                                    modifier = Modifier.weight(1.3f)
                                )
                                IosCompactKpiTile(
                                    label = stringResource(R.string.gov_approval),
                                    value = GovernmentConfig.formatIndex(countrySim.government.approvalRating),
                                    accent = OrbeColors.AccentEmerald,
                                    modifier = Modifier.weight(0.7f)
                                )
                            }
                        }
                        if (isPlayer) {
                            Surface(
                                shape = RoundedCornerShape(10.dp),
                                color = OrbeColors.AccentEmerald.copy(alpha = 0.16f),
                                border = BorderStroke(0.9.dp, OrbeColors.AccentEmerald.copy(alpha = 0.65f)),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("player_government_badge")
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.Center
                                ) {
                                    Icon(
                                        imageVector = Icons.Filled.Verified,
                                        contentDescription = null,
                                        tint = OrbeColors.AccentEmerald,
                                        modifier = Modifier.size(15.dp)
                                    )
                                    Spacer(Modifier.width(6.dp))
                                    Text(
                                        text = stringResource(R.string.badge_your_government),
                                        style = MaterialTheme.typography.labelLarge.copy(fontSize = 11.5.sp),
                                        color = OrbeColors.AccentEmerald
                                    )
                                }
                            }
                        } else {
                            Surface(
                                onClick = onAssumeClick,
                                shape = RoundedCornerShape(10.dp),
                                color = OrbeColors.ButtonSurface,
                                border = BorderStroke(1.dp, OrbeColors.AccentGold.copy(alpha = 0.72f)),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .heightIn(min = 40.dp)
                                    .testTag("assume_government_button")
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.Center
                                ) {
                                    Icon(
                                        imageVector = Icons.Filled.AccountBalance,
                                        contentDescription = null,
                                        tint = OrbeColors.AccentGold,
                                        modifier = Modifier.size(15.dp)
                                    )
                                    Spacer(Modifier.width(6.dp))
                                    Text(
                                        text = stringResource(R.string.action_assume_government),
                                        style = MaterialTheme.typography.labelLarge.copy(fontSize = 11.5.sp),
                                        color = OrbeColors.TextPrimary
                                    )
                                }
                            }
                        }
                    }
                }
                1 -> {
                    val econ = countrySim?.economy
                    if (econ != null) {
                        Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(5.dp)
                            ) {
                                IosCompactKpiTile(
                                    label = stringResource(R.string.econ_gdp),
                                    value = EconomyConfig.formatOrbes(econ.gdp),
                                    subValue = EconomyConfig.formatPercent(econ.economicGrowthRate, signed = true),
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
                                horizontalArrangement = Arrangement.spacedBy(5.dp)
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
                                    subValue = "Imp. ${EconomyConfig.formatPercent(econ.taxRate)}",
                                    accent = if (econ.inflationRate <= 0.06) OrbeColors.AccentCyanBright else OrbeColors.IosCoral,
                                    modifier = Modifier.weight(1f)
                                )
                            }
                        }
                    }
                }
                else -> {
                    if (reliefProfile == null) {
                        Text(
                            text = stringResource(R.string.relief_loading),
                            style = MaterialTheme.typography.bodyMedium.copy(fontSize = 11.sp),
                            color = OrbeColors.TextSecondary
                        )
                    } else {
                        Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(5.dp)
                            ) {
                                IosCompactKpiTile(
                                    label = stringResource(R.string.relief_min_alt),
                                    value = formatElevationCompactMeters(reliefProfile.minElevationMeters),
                                    accent = OrbeColors.AccentCyanBright,
                                    modifier = Modifier.weight(1f)
                                )
                                IosCompactKpiTile(
                                    label = stringResource(R.string.relief_mean_alt),
                                    value = formatElevationCompactMeters(reliefProfile.meanElevationMeters),
                                    accent = OrbeColors.AccentGold,
                                    modifier = Modifier.weight(1f)
                                )
                                IosCompactKpiTile(
                                    label = stringResource(R.string.relief_max_alt),
                                    value = formatElevationCompactMeters(reliefProfile.maxElevationMeters),
                                    accent = OrbeColors.AccentEmerald,
                                    modifier = Modifier.weight(1f)
                                )
                            }
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(5.dp)
                            ) {
                                IosCompactKpiTile(
                                    label = stringResource(R.string.relief_plains),
                                    value = "${reliefProfile.plainsPct}%",
                                    accent = OrbeColors.TextPrimary,
                                    modifier = Modifier.weight(1f)
                                )
                                IosCompactKpiTile(
                                    label = stringResource(R.string.relief_plateaus),
                                    value = "${reliefProfile.plateausPct}%",
                                    accent = OrbeColors.AccentGold,
                                    modifier = Modifier.weight(1f)
                                )
                                IosCompactKpiTile(
                                    label = stringResource(R.string.relief_mountains),
                                    value = "${reliefProfile.mountainsPct}%",
                                    accent = OrbeColors.AccentCyan,
                                    modifier = Modifier.weight(1f)
                                )
                            }
                            reliefProfile.highestPointLabel?.let { peak ->
                                Text(
                                    text = "${stringResource(R.string.relief_highest_point)}: $peak",
                                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.8.sp),
                                    color = OrbeColors.TextSecondary,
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
}

// ============================================================================================
// Reusable 3D Metallic Circular Medallion Widgets & Supporting Dialogs
// ============================================================================================

@Composable
private fun RoundMedallionActionWidget(
    label: String,
    subLabel: String,
    @DrawableRes drawableRes: Int,
    accent: Color,
    diameter: Dp,
    active: Boolean,
    enabled: Boolean,
    testTag: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    compactText: Boolean = false
) {
    val scale by animateFloatAsState(
        targetValue = if (active) 1.05f else 1.0f,
        animationSpec = spring(dampingRatio = Spring.DampingRatioMediumBouncy, stiffness = Spring.StiffnessMedium),
        label = "round_medallion_scale"
    )
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(3.dp),
        modifier = modifier
            .clip(RoundedCornerShape(12.dp))
            .iosPressClickable(
                enabled = enabled,
                pressedScale = 0.93f,
                role = Role.Button,
                onClick = onClick
            )
            .semantics { contentDescription = "$label · $subLabel" }
            .padding(horizontal = 2.dp, vertical = 2.dp)
            .testTag(testTag)
    ) {
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier
                .size(diameter)
                .graphicsLayer {
                    scaleX = scale
                    scaleY = scale
                }
                .shadow(
                    elevation = if (active) 12.dp else 7.dp,
                    shape = CircleShape,
                    ambientColor = if (active) accent else Color.Black,
                    spotColor = if (active) accent else Color.Black
                )
                .clip(CircleShape)
                .background(OrbeColors.PanelSurfaceSolid)
                .border(
                    width = if (active) 2.dp else 1.2.dp,
                    color = if (active) accent else accent.copy(alpha = 0.65f),
                    shape = CircleShape
                )
        ) {
            Image(
                painter = painterResource(id = drawableRes),
                contentDescription = label,
                contentScale = ContentScale.Crop,
                modifier = Modifier
                    .fillMaxSize()
                    .graphicsLayer {
                        scaleX = 1.16f
                        scaleY = 1.16f
                    }
            )
            if (active) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(
                            Brush.radialGradient(
                                listOf(Color.Transparent, accent.copy(alpha = 0.25f))
                            )
                        )
                )
            }
        }
        Text(
            text = label,
            style = MaterialTheme.typography.labelLarge.copy(
                fontSize = if (compactText) 9.4.sp else 10.5.sp,
                lineHeight = 11.5.sp,
                fontWeight = FontWeight.Bold
            ),
            color = OrbeColors.TextPrimary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            textAlign = TextAlign.Center
        )
        Text(
            text = subLabel,
            style = MaterialTheme.typography.labelSmall.copy(
                fontSize = if (compactText) 8.2.sp else 9.sp,
                lineHeight = 10.sp,
                fontWeight = FontWeight.SemiBold
            ),
            color = accent,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            textAlign = TextAlign.Center
        )
    }
}

@Composable
private fun MetallicMiniMedallion(
    @DrawableRes drawableRes: Int,
    accent: Color,
    diameter: Dp,
    active: Boolean
) {
    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier
            .size(diameter)
            .shadow(elevation = if (active) 8.dp else 5.dp, shape = CircleShape)
            .clip(CircleShape)
            .background(OrbeColors.PanelSurfaceSolid)
            .border(
                width = if (active) 1.6.dp else 1.dp,
                color = if (active) accent else accent.copy(alpha = 0.6f),
                shape = CircleShape
            )
    ) {
        Image(
            painter = painterResource(id = drawableRes),
            contentDescription = null,
            contentScale = ContentScale.Crop,
            modifier = Modifier
                .fillMaxSize()
                .graphicsLayer {
                    scaleX = 1.16f
                    scaleY = 1.16f
                }
        )
    }
}

@Composable
private fun OwnCountryDiplomaticSummaryView(
    countrySim: CountrySimState?,
    gameState: GameState
) {
    if (countrySim == null) return
    val embassies = gameState.diplomacy.relations.values.count {
        it.involves(countrySim.countryId) && it.embassyEstablished
    }
    val treaties = gameState.diplomacy.activeTreatiesFor(countrySim.countryId).size
    val allies = gameState.diplomacy.relations.values.count {
        it.involves(countrySim.countryId) && it.status == DiplomaticStatus.ALLY
    }
    val wars = gameState.diplomacy.relations.values.count {
        it.involves(countrySim.countryId) && it.atWar
    }

    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            IosCompactKpiTile(
                label = "Embaixadas",
                value = "$embassies",
                accent = OrbeColors.AccentGold,
                modifier = Modifier.weight(1f)
            )
            IosCompactKpiTile(
                label = "Tratados",
                value = "$treaties",
                accent = OrbeColors.AccentCyanBright,
                modifier = Modifier.weight(1f)
            )
            IosCompactKpiTile(
                label = if (wars > 0) "Conflitos" else "Aliados",
                value = if (wars > 0) "$wars" else "$allies",
                accent = if (wars > 0) OrbeColors.IosCoral else OrbeColors.AccentEmerald,
                modifier = Modifier.weight(1f)
            )
        }
        Text(
            text = stringResource(R.string.diplo_tap_foreign_hint),
            style = MaterialTheme.typography.bodyMedium.copy(fontSize = 10.5.sp, lineHeight = 14.sp),
            color = OrbeColors.TextSecondary,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
private fun StatusMiniChip(
    text: String,
    accent: Color
) {
    Surface(
        shape = RoundedCornerShape(6.dp),
        color = accent.copy(alpha = 0.18f),
        border = BorderStroke(0.75.dp, accent.copy(alpha = 0.7f))
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelSmall.copy(
                fontSize = 8.8.sp,
                fontWeight = FontWeight.Bold
            ),
            color = accent,
            maxLines = 1,
            modifier = Modifier.padding(horizontal = 5.dp, vertical = 1.5.dp)
        )
    }
}

@Composable
private fun AttackConfirmDialog(
    targetCountryName: String,
    costFormatted: String,
    onDismiss: () -> Unit,
    onConfirm: () -> Unit
) {
    IosAlertDialog(
        title = stringResource(R.string.country_attack_confirm_title),
        message = stringResource(R.string.country_attack_confirm_body, targetCountryName, costFormatted),
        confirmLabel = stringResource(R.string.country_attack_confirm_action),
        dismissLabel = stringResource(R.string.action_cancel),
        onConfirm = onConfirm,
        onDismiss = onDismiss,
        confirmDestructive = true,
        confirmTestTag = "attack_confirm_launch_button",
        dialogTestTag = "attack_confirm_dialog"
    )
}

private fun formatElevationCompactMeters(meters: Int): String {
    val absM = abs(meters)
    val base = if (absM >= 1000) {
        "${absM / 1000}.${(absM % 1000).toString().padStart(3, '0')}m"
    } else {
        "${absM}m"
    }
    return if (meters < 0) "-$base" else base
}
