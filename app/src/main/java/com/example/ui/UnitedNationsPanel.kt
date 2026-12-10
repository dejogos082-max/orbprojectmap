package com.example.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Gavel
import androidx.compose.material.icons.filled.Public
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material.icons.filled.VolunteerActivism
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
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
import com.example.simulation.CountrySimState
import com.example.simulation.EconomyConfig
import com.example.simulation.GameState
import com.example.simulation.PresidentialDecisionRequest
import com.example.simulation.UnChamber
import com.example.simulation.UnResolutionOutcome
import com.example.simulation.UnResolutionRecord
import com.example.simulation.UnResolutionType
import com.example.simulation.UnVoteChoice
import com.example.simulation.UnitedNationsSystem
import com.example.ui.theme.OrbeColors
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * Button 5 & Quick Toolbar — Painel Realista da ONU (ORBE v1.14):
 * - Tab 0 (Conselho P5): Real P5 permanent members with Veto power + 10 rotating seats +
 *   target nation picker + 4 binding Security Council resolutions + roll-call history with P5 votes.
 * - Tab 1 (Assembleia): Global General Assembly resolutions voted by all world nations.
 * - Tab 2 (Influência/Ajuda): Diplomatic credibility gauge, voluntary UN fund contributions,
 *   and emergency UN/IMF aid packages.
 */
@Composable
fun UnitedNationsPanel(
    playerSim: CountrySimState,
    gameState: GameState,
    onExecuteDecision: (PresidentialDecisionRequest) -> Unit
) {
    var selectedTab by remember { mutableIntStateOf(0) }
    val un = gameState.unitedNations
    val playerId = playerSim.countryId
    val influence = UnitedNationsSystem.effectivePlayerInfluence(gameState)
    val scCooldown = UnitedNationsSystem.chamberCooldownDays(un, UnChamber.SECURITY_COUNCIL, gameState.calendar)
    val gaCooldown = UnitedNationsSystem.chamberCooldownDays(un, UnChamber.GENERAL_ASSEMBLY, gameState.calendar)
    val aidCooldown = UnitedNationsSystem.aidCooldownDays(un, gameState.calendar)

    // Pick sensible default target country for Security Council targeted resolutions
    val targetCandidates = remember(gameState.countries.size, playerId, gameState.selectedCountryId) {
        val list = gameState.countries.values
            .filter { it.countryId != playerId }
            .sortedByDescending { c ->
                val isSelected = if (c.countryId == gameState.selectedCountryId) 1_000_000_000.0 else 0.0
                val isP5 = if (c.countryId in un.permanentP5Ids) 500_000.0 else 0.0
                isSelected + isP5 + c.economy.gdp
            }
            .take(18)
        list
    }
    var selectedTargetId by remember(playerId, gameState.selectedCountryId) {
        mutableStateOf(
            gameState.selectedCountryId?.takeIf { it != playerId && it in gameState.countries }
                ?: targetCandidates.firstOrNull()?.countryId
        )
    }

    val metrics = LocalHudMetrics.current

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("united_nations_panel"),
        verticalArrangement = Arrangement.spacedBy(metrics.sectionGap)
    ) {
        IosSegmentedControl(
            tabs = listOf(
                "Conselho P5" to "un_tab_council",
                "Assembleia" to "un_tab_assembly",
                "Influência" to "un_tab_influence"
            ),
            selectedIndex = selectedTab,
            onSelect = { selectedTab = it },
            accent = Color(0xFF60A5FA)
        )

        when (selectedTab) {
            0 -> SecurityCouncilTab(
                gameState = gameState,
                scCooldownDays = scCooldown,
                targetCandidates = targetCandidates,
                selectedTargetId = selectedTargetId,
                onSelectTarget = { selectedTargetId = it },
                onExecuteDecision = onExecuteDecision
            )
            1 -> GeneralAssemblyTab(
                gameState = gameState,
                gaCooldownDays = gaCooldown,
                onExecuteDecision = onExecuteDecision
            )
            else -> UnInfluenceAndAidTab(
                playerSim = playerSim,
                gameState = gameState,
                effectiveInfluence = influence,
                aidCooldownDays = aidCooldown,
                onExecuteDecision = onExecuteDecision
            )
        }
    }
}

@Composable
private fun SecurityCouncilTab(
    gameState: GameState,
    scCooldownDays: Int,
    targetCandidates: List<CountrySimState>,
    selectedTargetId: String?,
    onSelectTarget: (String) -> Unit,
    onExecuteDecision: (PresidentialDecisionRequest) -> Unit
) {
    val un = gameState.unitedNations
    val metrics = LocalHudMetrics.current
    val scResolutions = UnResolutionType.entries.filter { it.chamber == UnChamber.SECURITY_COUNCIL }

    LazyColumn(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(max = metrics.drawerInnerListMaxHeight)
            .testTag("un_security_council_tab"),
        verticalArrangement = Arrangement.spacedBy(metrics.itemGap),
        contentPadding = PaddingValues(bottom = 2.dp)
    ) {
        // P5 Permanent Members (with real Veto power) + Rotating Council Seats
        item {
            Surface(
                shape = RoundedCornerShape(metrics.cardCornerRadius),
                color = OrbeColors.IosWidgetTile,
                border = BorderStroke(0.8.dp, iosLiquidGlassBorder(OrbeColors.AccentGold, 0.85f)),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.padding(horizontal = metrics.cardPadH, vertical = metrics.cardPadV),
                    verticalArrangement = Arrangement.spacedBy(3.dp)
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
                            Icon(Icons.Filled.Shield, contentDescription = null, tint = OrbeColors.AccentGold, modifier = Modifier.size(metrics.iconSizeSmall))
                            Text(
                                text = "Membros Permanentes P5 (Veto)",
                                style = MaterialTheme.typography.labelSmall.copy(fontSize = metrics.subtitleSp, fontWeight = FontWeight.Bold),
                                color = OrbeColors.AccentGold
                            )
                        }
                        if (scCooldownDays > 0) {
                            Text(
                                text = "Sessão em ${scCooldownDays}d",
                                style = MaterialTheme.typography.labelSmall.copy(fontSize = metrics.microSp, fontWeight = FontWeight.Bold),
                                color = OrbeColors.IosCoral
                            )
                        }
                    }

                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        un.permanentP5Ids.forEach { p5Id ->
                            Surface(
                                shape = RoundedCornerShape(7.dp),
                                color = OrbeColors.AccentGold.copy(alpha = 0.16f),
                                border = BorderStroke(0.7.dp, OrbeColors.AccentGold.copy(alpha = 0.6f))
                            ) {
                                Text(
                                    text = "$p5Id·VETO",
                                    style = MaterialTheme.typography.labelSmall.copy(fontSize = metrics.microSp, fontWeight = FontWeight.Bold),
                                    color = OrbeColors.AccentGold,
                                    modifier = Modifier.padding(horizontal = 5.dp, vertical = 1.5.dp)
                                )
                            }
                        }
                    }

                    Text(
                        text = "Rotativos (${un.rotatingCouncilIds.size}): ${un.rotatingCouncilIds.joinToString(", ")}",
                        style = MaterialTheme.typography.labelSmall.copy(fontSize = metrics.microSp),
                        color = OrbeColors.TextSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }

        // Target country selector for targeted resolutions
        if (targetCandidates.isNotEmpty()) {
            item {
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        text = "País alvo da resolução vinculante:",
                        style = MaterialTheme.typography.labelSmall.copy(fontSize = metrics.microSp),
                        color = OrbeColors.TextSecondary
                    )
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        targetCandidates.forEach { c ->
                            val selected = c.countryId == selectedTargetId
                            Surface(
                                shape = RoundedCornerShape(8.dp),
                                color = if (selected) Color(0xFF60A5FA).copy(alpha = 0.24f) else OrbeColors.IosWidgetTile,
                                border = BorderStroke(
                                    0.75.dp,
                                    if (selected) Color(0xFF60A5FA) else OrbeColors.IosGlassHairline.copy(alpha = 0.35f)
                                ),
                                modifier = Modifier
                                    .iosPressClickable(pressedScale = 0.95f) { onSelectTarget(c.countryId) }
                                    .testTag("un_target_${c.countryId}")
                            ) {
                                Text(
                                    text = c.displayName,
                                    style = MaterialTheme.typography.labelSmall.copy(
                                        fontSize = metrics.subtitleSp,
                                        fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium
                                    ),
                                    color = if (selected) OrbeColors.TextPrimary else OrbeColors.TextSecondary,
                                    maxLines = 1,
                                    modifier = Modifier.padding(horizontal = 7.dp, vertical = 3.5.dp)
                                )
                            }
                        }
                    }
                }
            }
        }

        // 4 Binding Security Council Resolutions
        items(scResolutions, key = { it.stableId }) { resType ->
            ResolutionProposalCard(
                type = resType,
                cooldownDays = scCooldownDays,
                targetCountryId = if (resType.requiresTargetCountry) selectedTargetId else null,
                gameState = gameState,
                onExecuteDecision = onExecuteDecision
            )
        }

        // Recent Security Council votes (showing P5 Vetoes!)
        val recentSc = un.resolutions.filter { it.type.chamber == UnChamber.SECURITY_COUNCIL }.take(3)
        if (recentSc.isNotEmpty()) {
            item {
                Text(
                    text = "Votações recentes do Conselho",
                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.6.sp, fontWeight = FontWeight.Bold),
                    color = OrbeColors.TextSecondary,
                    modifier = Modifier.padding(top = 2.dp)
                )
            }
            items(recentSc, key = { it.resolutionId }) { rec ->
                UnVoteRecordCard(record = rec)
            }
        }
    }
}

@Composable
private fun GeneralAssemblyTab(
    gameState: GameState,
    gaCooldownDays: Int,
    onExecuteDecision: (PresidentialDecisionRequest) -> Unit
) {
    val un = gameState.unitedNations
    val metrics = LocalHudMetrics.current
    val gaResolutions = UnResolutionType.entries.filter { it.chamber == UnChamber.GENERAL_ASSEMBLY }

    LazyColumn(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(max = metrics.drawerInnerListMaxHeight)
            .testTag("un_general_assembly_tab"),
        verticalArrangement = Arrangement.spacedBy(metrics.itemGap),
        contentPadding = PaddingValues(bottom = 2.dp)
    ) {
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "Plenário Global (${gameState.countries.size} nações)",
                    style = MaterialTheme.typography.labelSmall.copy(fontSize = metrics.subtitleSp, fontWeight = FontWeight.Bold),
                    color = Color(0xFF60A5FA)
                )
                if (gaCooldownDays > 0) {
                    Text(
                        text = "Sessão em ${gaCooldownDays}d",
                        style = MaterialTheme.typography.labelSmall.copy(fontSize = metrics.microSp, fontWeight = FontWeight.Bold),
                        color = OrbeColors.IosCoral
                    )
                }
            }
        }

        items(gaResolutions, key = { it.stableId }) { resType ->
            ResolutionProposalCard(
                type = resType,
                cooldownDays = gaCooldownDays,
                targetCountryId = null,
                gameState = gameState,
                onExecuteDecision = onExecuteDecision
            )
        }

        val recentGa = un.resolutions.filter { it.type.chamber == UnChamber.GENERAL_ASSEMBLY }.take(3)
        if (recentGa.isNotEmpty()) {
            item {
                Text(
                    text = "Atas recentes da Assembleia Geral",
                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.6.sp, fontWeight = FontWeight.Bold),
                    color = OrbeColors.TextSecondary,
                    modifier = Modifier.padding(top = 2.dp)
                )
            }
            items(recentGa, key = { it.resolutionId }) { rec ->
                UnVoteRecordCard(record = rec)
            }
        }
    }
}

@Composable
private fun ResolutionProposalCard(
    type: UnResolutionType,
    cooldownDays: Int,
    targetCountryId: String?,
    gameState: GameState,
    onExecuteDecision: (PresidentialDecisionRequest) -> Unit
) {
    val metrics = LocalHudMetrics.current
    val alreadyActive = gameState.unitedNations.activeResolutions().any {
        it.type == type && it.targetCountryId == (if (type.requiresTargetCountry) targetCountryId else null)
    }
    val accent = if (type.chamber == UnChamber.SECURITY_COUNCIL) Color(0xFF60A5FA) else OrbeColors.AccentEmerald

    Surface(
        shape = RoundedCornerShape(metrics.cardCornerRadius),
        color = if (alreadyActive) accent.copy(alpha = 0.14f) else OrbeColors.IosWidgetTile,
        border = BorderStroke(0.75.dp, iosLiquidGlassBorder(accent, if (alreadyActive) 1.1f else 0.7f)),
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = metrics.cardPadH, vertical = metrics.cardPadV),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(1.dp)) {
                Text(
                    text = type.labelPt,
                    style = MaterialTheme.typography.labelLarge.copy(fontSize = metrics.cardTitleSp, fontWeight = FontWeight.Bold),
                    color = OrbeColors.TextPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = type.summaryPt,
                    style = MaterialTheme.typography.labelSmall.copy(fontSize = metrics.microSp, lineHeight = (metrics.microSp.value + 2f).sp),
                    color = OrbeColors.TextSecondary,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }

            IosCapsuleButton(
                onClick = {
                    onExecuteDecision(
                        PresidentialDecisionRequest.ProposeUnResolution(
                            resolutionTypeId = type.stableId,
                            targetCountryId = targetCountryId,
                            decisionKey = "un_prop_${type.stableId}_${targetCountryId ?: "global"}_${gameState.tickCount}"
                        )
                    )
                },
                enabled = cooldownDays <= 0 && !alreadyActive && (!type.requiresTargetCountry || targetCountryId != null),
                containerColor = accent,
                contentColor = Color(0xFF041422),
                minHeight = metrics.actionButtonMinHeight,
                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 3.dp),
                modifier = Modifier.testTag("propose_${type.stableId}")
            ) {
                Icon(Icons.Filled.Gavel, contentDescription = null, modifier = Modifier.size(metrics.iconSizeSmall))
                Text(
                    text = if (alreadyActive) " Ativa" else " Propor",
                    style = MaterialTheme.typography.labelSmall.copy(fontSize = metrics.subtitleSp, fontWeight = FontWeight.Bold)
                )
            }
        }
    }
}

@Composable
private fun UnVoteRecordCard(record: UnResolutionRecord) {
    val metrics = LocalHudMetrics.current
    val outcomeColor = when (record.outcome) {
        UnResolutionOutcome.PASSED -> OrbeColors.AccentEmerald
        UnResolutionOutcome.VETOED -> OrbeColors.IosCoral
        UnResolutionOutcome.REJECTED -> OrbeColors.AccentGold
    }
    Surface(
        shape = RoundedCornerShape(metrics.cardCornerRadius),
        color = Color(0xB8081629),
        border = BorderStroke(0.75.dp, outcomeColor.copy(alpha = 0.55f)),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(horizontal = metrics.cardPadH, vertical = metrics.cardPadV),
            verticalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = record.type.labelPt,
                    style = MaterialTheme.typography.labelSmall.copy(fontSize = metrics.bodySp, fontWeight = FontWeight.Bold),
                    color = OrbeColors.TextPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                Text(
                    text = when (record.outcome) {
                        UnResolutionOutcome.PASSED -> "APROV. (${record.remainingMonths}m)"
                        UnResolutionOutcome.VETOED -> "VETO (${record.vetoedByCountryId})"
                        UnResolutionOutcome.REJECTED -> "REJEITADA"
                    },
                    style = MaterialTheme.typography.labelSmall.copy(fontSize = metrics.microSp, fontWeight = FontWeight.Bold),
                    color = outcomeColor
                )
            }
            Text(
                text = record.summaryPt,
                style = MaterialTheme.typography.labelSmall.copy(fontSize = metrics.microSp, lineHeight = (metrics.microSp.value + 2f).sp),
                color = OrbeColors.TextSecondary,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
            if (record.p5Votes.isNotEmpty()) {
                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    record.p5Votes.forEach { pv ->
                        val c = when (pv.vote) {
                            UnVoteChoice.YES -> OrbeColors.AccentEmerald
                            UnVoteChoice.VETO -> OrbeColors.IosCoral
                            UnVoteChoice.NO -> OrbeColors.AccentGold
                            UnVoteChoice.ABSTAIN -> OrbeColors.TextSecondary
                        }
                        Text(
                            text = "${pv.countryId}:${pv.vote.labelPt}",
                            style = MaterialTheme.typography.labelSmall.copy(fontSize = metrics.microSp, fontWeight = FontWeight.Bold),
                            color = c
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun UnInfluenceAndAidTab(
    playerSim: CountrySimState,
    gameState: GameState,
    effectiveInfluence: Double,
    aidCooldownDays: Int,
    onExecuteDecision: (PresidentialDecisionRequest) -> Unit
) {
    val un = gameState.unitedNations
    val metrics = LocalHudMetrics.current
    val monthlyGdp = max(playerSim.economy.gdp, 120.0) / 12.0
    val donationCost = max(12.0, monthlyGdp * 0.045)
    val sanctioned = un.hasActiveSanctionOn(playerSim.countryId)

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(max = metrics.drawerInnerListMaxHeight)
            .verticalScroll(rememberScrollState())
            .testTag("un_influence_tab"),
        verticalArrangement = Arrangement.spacedBy(metrics.sectionGap)
    ) {
        Surface(
            shape = RoundedCornerShape(metrics.cardCornerRadius),
            color = OrbeColors.IosWidgetTile,
            border = BorderStroke(0.8.dp, iosLiquidGlassBorder(Color(0xFF60A5FA), 0.9f)),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(
                modifier = Modifier.padding(horizontal = metrics.cardPadH, vertical = metrics.cardPadV),
                verticalArrangement = Arrangement.spacedBy(4.dp)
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
                        Icon(Icons.Filled.Public, contentDescription = null, tint = Color(0xFF60A5FA), modifier = Modifier.size(metrics.iconSizeSmall))
                        Text(
                            text = "Influência Diplomática ONU",
                            style = MaterialTheme.typography.labelLarge.copy(fontSize = metrics.cardTitleSp, fontWeight = FontWeight.Bold),
                            color = OrbeColors.TextPrimary
                        )
                    }
                    Text(
                        text = "${effectiveInfluence.roundToInt()}/100",
                        style = MaterialTheme.typography.labelLarge.copy(fontSize = metrics.kpiValueSp, fontWeight = FontWeight.Bold),
                        color = Color(0xFF60A5FA)
                    )
                }
                IosSlimProgressBar(
                    progress = (effectiveInfluence / 100.0).toFloat(),
                    color = Color(0xFF60A5FA),
                    height = 5.dp
                )
                Text(
                    text = "Contribuições: ${EconomyConfig.formatOrbes(un.totalContributionsMillions)} · Mandatos ativos: ${un.activeResolutions().size}",
                    style = MaterialTheme.typography.labelSmall.copy(fontSize = metrics.microSp),
                    color = OrbeColors.TextSecondary
                )
            }
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(metrics.itemGap)
        ) {
            IosCapsuleButton(
                onClick = {
                    onExecuteDecision(
                        PresidentialDecisionRequest.ContributeToUnFund(
                            decisionKey = "un_contrib_${gameState.tickCount}_${un.totalContributionsMillions.roundToInt()}"
                        )
                    )
                },
                enabled = playerSim.economy.treasury >= donationCost,
                containerColor = Color(0xFF60A5FA),
                contentColor = Color(0xFF041422),
                minHeight = metrics.actionButtonMinHeight,
                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
                modifier = Modifier
                    .weight(1f)
                    .testTag("un_contribute_button")
            ) {
                Icon(Icons.Filled.VolunteerActivism, contentDescription = null, modifier = Modifier.size(metrics.iconSizeSmall))
                Text(
                    text = " Doar ${EconomyConfig.formatOrbes(donationCost)}",
                    style = MaterialTheme.typography.labelSmall.copy(fontSize = metrics.subtitleSp, fontWeight = FontWeight.Bold),
                    maxLines = 1
                )
            }

            IosGlassButton(
                onClick = {
                    onExecuteDecision(
                        PresidentialDecisionRequest.RequestUnAid(
                            decisionKey = "un_aid_${gameState.tickCount}"
                        )
                    )
                },
                enabled = aidCooldownDays <= 0 && !sanctioned && effectiveInfluence >= 35.0,
                accent = OrbeColors.AccentEmerald,
                contentColor = OrbeColors.AccentEmerald,
                minHeight = metrics.actionButtonMinHeight,
                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
                modifier = Modifier
                    .weight(1f)
                    .testTag("un_request_aid_button")
            ) {
                Text(
                    text = when {
                        sanctioned -> "Bloqueado"
                        aidCooldownDays > 0 -> "Em ${aidCooldownDays}d"
                        else -> "Ajuda ONU/FMI"
                    },
                    style = MaterialTheme.typography.labelSmall.copy(fontSize = metrics.subtitleSp, fontWeight = FontWeight.Bold),
                    maxLines = 1
                )
            }
        }
    }
}
