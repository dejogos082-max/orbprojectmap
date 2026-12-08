package com.example.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AccountBalance
import androidx.compose.material.icons.outlined.Cancel
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.FavoriteBorder
import androidx.compose.material.icons.outlined.Handshake
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.Schedule
import androidx.compose.material.icons.outlined.Shield
import androidx.compose.material.icons.outlined.WarningAmber
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.R
import com.example.simulation.BilateralRelation
import com.example.simulation.CountrySimState
import com.example.simulation.DiplomacyConfig
import com.example.simulation.DiplomacySystem
import com.example.simulation.DiplomacyWorldState
import com.example.simulation.DiplomaticEventRecord
import com.example.simulation.DiplomaticProposal
import com.example.simulation.DiplomaticStatus
import com.example.simulation.EconomyConfig
import com.example.simulation.PresidentialDecisionRequest
import com.example.simulation.ProposalStatus
import com.example.simulation.SimCalendarDate
import com.example.simulation.TreatyRecord
import com.example.simulation.TreatyStatus
import com.example.simulation.TreatyType
import com.example.ui.theme.OrbeColors
import java.util.Locale
import java.util.UUID
import kotlin.math.roundToInt

private val DiploCoral = Color(0xFFE57373)
private val DiploAmber = Color(0xFFF0B45A)
private val DiploSky = Color(0xFF7AB8F5)

private enum class DiploDirectoryFilter(val labelPt: String) {
    ALL("Todas"),
    TREATIES("Tratados"),
    EMBASSIES("Embaixadas"),
    TENSION("Tensão")
}

/**
 * Stage 7 "Diplomacia" tab displayed inside the Country Info Card.
 * Connected strictly to live GameState (DiplomacyWorldState + CountrySimState).
 */
@Composable
fun CountryDiplomacyTab(
    countrySim: CountrySimState,
    playerCountry: CountrySimState?,
    diplomacy: DiplomacyWorldState,
    countriesById: Map<String, CountrySimState>,
    currentDate: SimCalendarDate,
    onExecuteDecision: (PresidentialDecisionRequest) -> Unit,
    onSelectCountryOnMap: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val isForeignTargetFromPlayer = playerCountry != null && playerCountry.countryId != countrySim.countryId

    Column(
        modifier = modifier
            .fillMaxWidth()
            .heightIn(max = 360.dp)
            .verticalScroll(rememberScrollState())
            .testTag("country_diplomacy_tab"),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        if (isForeignTargetFromPlayer) {
            BilateralDiplomacyView(
                player = playerCountry!!,
                target = countrySim,
                diplomacy = diplomacy,
                countriesById = countriesById,
                currentDate = currentDate,
                onExecuteDecision = onExecuteDecision
            )
        } else {
            CountryOverviewDiplomacyView(
                country = countrySim,
                isPlayerControlled = (playerCountry?.countryId == countrySim.countryId),
                diplomacy = diplomacy,
                countriesById = countriesById,
                onExecuteDecision = onExecuteDecision,
                onSelectCountryOnMap = onSelectCountryOnMap
            )
        }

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
                text = diplomacy.dataOrigin,
                style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                color = OrbeColors.TextSecondary.copy(alpha = 0.78f),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun BilateralDiplomacyView(
    player: CountrySimState,
    target: CountrySimState,
    diplomacy: DiplomacyWorldState,
    countriesById: Map<String, CountrySimState>,
    currentDate: SimCalendarDate,
    onExecuteDecision: (PresidentialDecisionRequest) -> Unit
) {
    val rel = DiplomacySystem.getRelation(diplomacy, player.countryId, target.countryId)
    val quotes = DiplomacySystem.computeActionQuotes(player, rel, currentDate)
    val playerPower = remember(player.countryId, player.economy.gdp, player.economy.treasury, player.government.political.stability) {
        DiplomacySystem.computeNationalPowerAssessment(player)
    }
    val targetPower = remember(target.countryId, target.economy.gdp, target.economy.treasury, target.government.political.stability) {
        DiplomacySystem.computeNationalPowerAssessment(target)
    }
    val openProposals = diplomacy.openProposalsBetween(player.countryId, target.countryId)
    val activeTreaties = diplomacy.activeTreatiesBetween(player.countryId, target.countryId)
    val pairEvents = diplomacy.events.filter {
        (it.actorId == player.countryId && it.targetId == target.countryId) ||
            (it.actorId == target.countryId && it.targetId == player.countryId)
    }
    var selectedPayment by remember(target.countryId) { mutableStateOf(0.0) }

    val ourOpinion = rel.opinionFrom(player.countryId)
    val theirOpinion = rel.opinionToward(player.countryId)
    val statusColor = statusColorFor(rel.status)
    val heroEmblem = when {
        rel.status == DiplomaticStatus.ALLY -> R.drawable.img_diplo_alliance_1796690876977
        rel.status == DiplomaticStatus.HOSTILE || rel.status == DiplomaticStatus.TENSE -> R.drawable.img_diplo_tension_1796690878001
        rel.embassyEstablished -> R.drawable.img_diplo_embassy_1796690876782
        else -> R.drawable.img_diplo_treaty_1796690876688
    }

    // 1) Bilateral Hero Card (asymmetric opinions, trust, tension, relative power)
    Surface(
        shape = RoundedCornerShape(12.dp),
        color = OrbeColors.InputSurface,
        border = BorderStroke(1.dp, statusColor.copy(alpha = 0.50f)),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("diplo_bilateral_hero_card")
    ) {
        Column(
            modifier = Modifier.padding(10.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Image(
                    painter = painterResource(id = heroEmblem),
                    contentDescription = rel.status.labelPt,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier
                        .size(44.dp)
                        .clip(RoundedCornerShape(10.dp))
                )
                Column(modifier = Modifier.weight(1f)) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        StatusChip(text = rel.status.labelPt, color = statusColor)
                        if (rel.embassyEstablished) {
                            StatusChip(text = stringResource(R.string.diplo_embassy_active), color = OrbeColors.AccentEmerald)
                        }
                    }
                    Spacer(Modifier.height(3.dp))
                    Text(
                        text = "Força: ${playerPower.compositePowerScore.roundToInt()} vs ${targetPower.compositePowerScore.roundToInt()} · Rel. Ext. ${String.format(Locale.US, "%.2fx", quotes.foreignAffairsFactor)}",
                        style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                        color = OrbeColors.TextSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OpinionBox(
                    label = stringResource(R.string.diplo_our_view),
                    opinion = ourOpinion,
                    modifier = Modifier.weight(1f)
                )
                OpinionBox(
                    label = stringResource(R.string.diplo_their_view),
                    opinion = theirOpinion,
                    modifier = Modifier.weight(1f)
                )
            }

            MetricBarRow(
                label = stringResource(R.string.diplo_trust_label),
                value = rel.trust,
                barColor = DiploSky
            )
            MetricBarRow(
                label = stringResource(R.string.diplo_tension_label),
                value = rel.tension,
                barColor = if (rel.tension >= 50.0) DiploCoral else DiploAmber
            )
        }
    }

    // 2) Embassy Gate + Direct Diplomatic Actions
    Surface(
        shape = RoundedCornerShape(12.dp),
        color = OrbeColors.InputSurface,
        border = BorderStroke(1.dp, OrbeColors.PanelBorder.copy(alpha = 0.5f)),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("diplo_actions_card")
    ) {
        Column(
            modifier = Modifier.padding(10.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            if (!rel.embassyEstablished) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Image(
                        painter = painterResource(id = R.drawable.img_diplo_embassy_1796690876782),
                        contentDescription = stringResource(R.string.diplo_embassy_required_title),
                        contentScale = ContentScale.Crop,
                        modifier = Modifier
                            .size(36.dp)
                            .clip(RoundedCornerShape(8.dp))
                    )
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = stringResource(R.string.diplo_embassy_required_title),
                            style = MaterialTheme.typography.labelLarge.copy(fontSize = 12.sp, fontWeight = FontWeight.SemiBold),
                            color = OrbeColors.AccentGold
                        )
                        Text(
                            text = stringResource(R.string.diplo_embassy_required_desc),
                            style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                            color = OrbeColors.TextSecondary
                        )
                    }
                }
                val canAffordEmbassy = player.economy.treasury >= quotes.embassyCostMillions && rel.tension <= 85.0
                ActionButtonSurface(
                    label = "${stringResource(R.string.diplo_build_embassy)} · ${EconomyConfig.formatOrbes(quotes.embassyCostMillions)}",
                    enabled = canAffordEmbassy,
                    highlightGold = true,
                    onClick = {
                        onExecuteDecision(
                            PresidentialDecisionRequest.BuildEmbassy(
                                targetCountryId = target.countryId,
                                decisionKey = "embassy_${player.countryId}_${target.countryId}_${UUID.randomUUID().toString().take(6)}"
                            )
                        )
                    },
                    testTag = "diplo_build_embassy_button"
                )
            }

            if (quotes.cooldownRemainingDays > 0) {
                Text(
                    text = "Próxima missão bilateral disponível em ${quotes.cooldownRemainingDays} dia(s).",
                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                    color = DiploAmber
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                ActionButtonSurface(
                    label = "${stringResource(R.string.diplo_improve_relations)} (${EconomyConfig.formatOrbes(quotes.improveRelationsCostMillions)})",
                    enabled = quotes.cooldownRemainingDays == 0 && player.economy.treasury >= quotes.improveRelationsCostMillions,
                    highlightGold = false,
                    onClick = {
                        onExecuteDecision(
                            PresidentialDecisionRequest.ImproveRelations(
                                targetCountryId = target.countryId,
                                decisionKey = "imp_${player.countryId}_${target.countryId}_${UUID.randomUUID().toString().take(6)}"
                            )
                        )
                    },
                    testTag = "diplo_improve_relations_button",
                    modifier = Modifier.weight(1f)
                )
                ActionButtonSurface(
                    label = "${stringResource(R.string.diplo_reduce_tension)} (${EconomyConfig.formatOrbes(quotes.reduceTensionCostMillions)})",
                    enabled = quotes.cooldownRemainingDays == 0 && rel.tension > 1.0 && player.economy.treasury >= quotes.reduceTensionCostMillions,
                    highlightGold = false,
                    onClick = {
                        onExecuteDecision(
                            PresidentialDecisionRequest.ReduceTension(
                                targetCountryId = target.countryId,
                                decisionKey = "ten_${player.countryId}_${target.countryId}_${UUID.randomUUID().toString().take(6)}"
                            )
                        )
                    },
                    testTag = "diplo_reduce_tension_button",
                    modifier = Modifier.weight(1f)
                )
            }
        }
    }

    // 3) Pending Proposals & Counter-Proposals
    if (openProposals.isNotEmpty()) {
        Text(
            text = stringResource(R.string.diplo_pending_title),
            style = MaterialTheme.typography.labelLarge.copy(fontSize = 11.5.sp, fontWeight = FontWeight.SemiBold),
            color = OrbeColors.TextPrimary
        )
        openProposals.forEach { prop ->
            ProposalCard(
                proposal = prop,
                playerId = player.countryId,
                countriesById = countriesById,
                onRespond = { accept ->
                    onExecuteDecision(
                        PresidentialDecisionRequest.RespondDiplomaticProposal(
                            proposalId = prop.proposalId,
                            accept = accept,
                            decisionKey = "resp_${prop.proposalId}_${accept}_${UUID.randomUUID().toString().take(6)}"
                        )
                    )
                },
                onCancel = {
                    onExecuteDecision(
                        PresidentialDecisionRequest.CancelDiplomaticProposal(
                            proposalId = prop.proposalId,
                            decisionKey = "cancel_${prop.proposalId}_${UUID.randomUUID().toString().take(6)}"
                        )
                    )
                }
            )
        }
    }

    // 4) Active Treaties with Target
    if (activeTreaties.isNotEmpty()) {
        Text(
            text = stringResource(R.string.diplo_active_treaties_title),
            style = MaterialTheme.typography.labelLarge.copy(fontSize = 11.5.sp, fontWeight = FontWeight.SemiBold),
            color = OrbeColors.TextPrimary
        )
        activeTreaties.forEach { tr ->
            ActiveTreatyCard(
                treaty = tr,
                partnerName = target.displayName,
                canTerminate = true,
                onTerminate = {
                    onExecuteDecision(
                        PresidentialDecisionRequest.TerminateTreaty(
                            treatyId = tr.treatyId,
                            decisionKey = "term_${tr.treatyId}_${UUID.randomUUID().toString().take(6)}"
                        )
                    )
                }
            )
        }
    }

    // 5) Propose Treaties Catalog (unlocked after embassy)
    Text(
        text = stringResource(R.string.diplo_propose_treaties_title),
        style = MaterialTheme.typography.labelLarge.copy(fontSize = 11.5.sp, fontWeight = FontWeight.SemiBold),
        color = OrbeColors.TextPrimary
    )

    if (rel.embassyEstablished) {
        // Optional financial contribution selector to strengthen negotiation odds
        val offerOptions = remember(player.economy.gdp) {
            val base = (player.economy.gdp / 12.0 * 0.04).coerceIn(5.0, 250.0)
            listOf(0.0, (base * 0.6).roundToInt().toDouble(), (base * 1.4).roundToInt().toDouble())
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(
                text = stringResource(R.string.diplo_sweetener_label),
                style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                color = OrbeColors.TextSecondary
            )
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                offerOptions.forEach { amt ->
                    val chosen = kotlin.math.abs(selectedPayment - amt) < 0.1
                    Surface(
                        onClick = { selectedPayment = amt },
                        shape = RoundedCornerShape(7.dp),
                        color = if (chosen) OrbeColors.AccentGold.copy(alpha = 0.22f) else OrbeColors.InputSurface,
                        border = BorderStroke(
                            1.dp,
                            if (chosen) OrbeColors.AccentGold.copy(alpha = 0.78f) else OrbeColors.PanelBorder.copy(alpha = 0.4f)
                        ),
                        modifier = Modifier.heightIn(min = 32.dp)
                    ) {
                        Box(contentAlignment = Alignment.Center, modifier = Modifier.padding(horizontal = 7.dp, vertical = 4.dp)) {
                            Text(
                                text = if (amt <= 0.0) "0" else "+${EconomyConfig.formatOrbes(amt)}",
                                style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp, fontWeight = FontWeight.Medium),
                                color = if (chosen) OrbeColors.AccentGold else OrbeColors.TextSecondary
                            )
                        }
                    }
                }
            }
        }
    }

    TreatyType.entries.forEach { type ->
        val alreadyActive = activeTreaties.any { it.type == type }
        val alreadyOpen = openProposals.any { it.treatyType == type }
        val canSubmit = rel.embassyEstablished &&
            !alreadyActive &&
            !alreadyOpen &&
            rel.status != DiplomaticStatus.HOSTILE &&
            player.economy.treasury >= selectedPayment

        TreatyProposalOptionCard(
            type = type,
            embassyReady = rel.embassyEstablished,
            alreadyActive = alreadyActive,
            alreadyOpen = alreadyOpen,
            enabled = canSubmit,
            onPropose = {
                onExecuteDecision(
                    PresidentialDecisionRequest.ProposeTreaty(
                        targetCountryId = target.countryId,
                        treatyType = type,
                        durationMonths = type.defaultDurationMonths,
                        proposedPaymentMillions = selectedPayment,
                        decisionKey = "prop_${player.countryId}_${target.countryId}_${type.name}_${UUID.randomUUID().toString().take(6)}"
                    )
                )
            }
        )
    }

    // 6) Pair History Factors & Events
    if (rel.recentFactors.isNotEmpty() || pairEvents.isNotEmpty()) {
        DiplomaticEventsListCard(
            events = pairEvents.take(5),
            factors = rel.recentFactors
        )
    }
}

@Composable
private fun CountryOverviewDiplomacyView(
    country: CountrySimState,
    isPlayerControlled: Boolean,
    diplomacy: DiplomacyWorldState,
    countriesById: Map<String, CountrySimState>,
    onExecuteDecision: (PresidentialDecisionRequest) -> Unit,
    onSelectCountryOnMap: (String) -> Unit
) {
    var filter by remember(country.countryId) { mutableStateOf(DiploDirectoryFilter.ALL) }
    val allRelations = remember(country.countryId, diplomacy.relations) {
        diplomacy.relations.values
            .filter { it.involves(country.countryId) }
            .sortedWith(
                compareByDescending<BilateralRelation> { it.status == DiplomaticStatus.ALLY }
                    .thenByDescending { it.embassyEstablished }
                    .thenByDescending { it.tension }
                    .thenBy { it.otherCountry(country.countryId) }
            )
    }
    val openProposals = diplomacy.openProposalsFor(country.countryId)
    val activeTreaties = diplomacy.activeTreatiesFor(country.countryId)
    val embassyCount = allRelations.count { it.embassyEstablished }
    val countryEvents = diplomacy.events.filter { it.actorId == country.countryId || it.targetId == country.countryId }.take(6)

    // Hero summary card
    Surface(
        shape = RoundedCornerShape(12.dp),
        color = OrbeColors.InputSurface,
        border = BorderStroke(1.dp, OrbeColors.PanelBorder.copy(alpha = 0.55f)),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("diplo_overview_card")
    ) {
        Column(
            modifier = Modifier.padding(10.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Image(
                    painter = painterResource(id = R.drawable.img_diplo_embassy_1796690876782),
                    contentDescription = stringResource(R.string.tab_country_diplomacy),
                    contentScale = ContentScale.Crop,
                    modifier = Modifier
                        .size(42.dp)
                        .clip(RoundedCornerShape(10.dp))
                )
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = country.displayName,
                        style = MaterialTheme.typography.labelLarge.copy(fontSize = 13.sp, fontWeight = FontWeight.Bold),
                        color = OrbeColors.TextPrimary
                    )
                    Text(
                        text = "$embassyCount embaixada(s) · ${activeTreaties.size} tratado(s) ativo(s) · ${openProposals.size} pendente(s)",
                        style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.5.sp),
                        color = OrbeColors.TextSecondary
                    )
                }
            }
            if (!isPlayerControlled) {
                Text(
                    text = stringResource(R.string.diplo_observer_hint),
                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.5.sp),
                    color = OrbeColors.AccentGold
                )
            }
        }
    }

    if (openProposals.isNotEmpty()) {
        Text(
            text = stringResource(R.string.diplo_pending_title),
            style = MaterialTheme.typography.labelLarge.copy(fontSize = 11.5.sp, fontWeight = FontWeight.SemiBold),
            color = OrbeColors.TextPrimary
        )
        openProposals.forEach { prop ->
            ProposalCard(
                proposal = prop,
                playerId = if (isPlayerControlled) country.countryId else "",
                countriesById = countriesById,
                onRespond = { accept ->
                    onExecuteDecision(
                        PresidentialDecisionRequest.RespondDiplomaticProposal(
                            proposalId = prop.proposalId,
                            accept = accept,
                            decisionKey = "resp_${prop.proposalId}_${accept}_${UUID.randomUUID().toString().take(6)}"
                        )
                    )
                },
                onCancel = {
                    onExecuteDecision(
                        PresidentialDecisionRequest.CancelDiplomaticProposal(
                            proposalId = prop.proposalId,
                            decisionKey = "cancel_${prop.proposalId}_${UUID.randomUUID().toString().take(6)}"
                        )
                    )
                }
            )
        }
    }

    if (activeTreaties.isNotEmpty()) {
        Text(
            text = stringResource(R.string.diplo_active_treaties_title),
            style = MaterialTheme.typography.labelLarge.copy(fontSize = 11.5.sp, fontWeight = FontWeight.SemiBold),
            color = OrbeColors.TextPrimary
        )
        activeTreaties.forEach { tr ->
            val pid = tr.otherCountry(country.countryId)
            val partnerName = countriesById[pid]?.displayName ?: pid
            ActiveTreatyCard(
                treaty = tr,
                partnerName = partnerName,
                canTerminate = isPlayerControlled,
                onTerminate = {
                    onExecuteDecision(
                        PresidentialDecisionRequest.TerminateTreaty(
                            treatyId = tr.treatyId,
                            decisionKey = "term_${tr.treatyId}_${UUID.randomUUID().toString().take(6)}"
                        )
                    )
                }
            )
        }
    }

    // Relations directory + filters
    Text(
        text = stringResource(R.string.diplo_relations_directory_title),
        style = MaterialTheme.typography.labelLarge.copy(fontSize = 11.5.sp, fontWeight = FontWeight.SemiBold),
        color = OrbeColors.TextPrimary
    )

    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        DiploDirectoryFilter.entries.forEach { f ->
            val selected = filter == f
            Surface(
                onClick = { filter = f },
                shape = RoundedCornerShape(8.dp),
                color = if (selected) OrbeColors.AccentGold.copy(alpha = 0.22f) else OrbeColors.InputSurface,
                border = BorderStroke(
                    1.dp,
                    if (selected) OrbeColors.AccentGold.copy(alpha = 0.78f) else OrbeColors.PanelBorder.copy(alpha = 0.35f)
                ),
                modifier = Modifier
                    .weight(1f)
                    .heightIn(min = 34.dp)
            ) {
                Box(contentAlignment = Alignment.Center, modifier = Modifier.padding(vertical = 5.dp)) {
                    Text(
                        text = f.labelPt,
                        style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp, fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium),
                        color = if (selected) OrbeColors.AccentGold else OrbeColors.TextSecondary,
                        maxLines = 1
                    )
                }
            }
        }
    }

    val filtered = allRelations.filter { rel ->
        val otherId = rel.otherCountry(country.countryId)
        when (filter) {
            DiploDirectoryFilter.ALL -> true
            DiploDirectoryFilter.TREATIES -> diplomacy.activeTreatiesBetween(country.countryId, otherId).isNotEmpty()
            DiploDirectoryFilter.EMBASSIES -> rel.embassyEstablished
            DiploDirectoryFilter.TENSION -> rel.tension >= 35.0 || rel.status == DiplomaticStatus.TENSE || rel.status == DiplomaticStatus.HOSTILE
        }
    }

    if (filtered.isEmpty()) {
        Surface(
            shape = RoundedCornerShape(10.dp),
            color = OrbeColors.InputSurface,
            modifier = Modifier.fillMaxWidth()
        ) {
            Text(
                text = stringResource(R.string.diplo_relations_empty),
                style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.5.sp),
                color = OrbeColors.TextSecondary,
                modifier = Modifier.padding(10.dp)
            )
        }
    } else {
        filtered.take(12).forEach { rel ->
            val otherId = rel.otherCountry(country.countryId)
            val otherName = countriesById[otherId]?.displayName ?: otherId
            Surface(
                onClick = { onSelectCountryOnMap(otherId) },
                shape = RoundedCornerShape(10.dp),
                color = OrbeColors.InputSurface,
                border = BorderStroke(1.dp, OrbeColors.PanelBorder.copy(alpha = 0.4f)),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                            Text(
                                text = otherName,
                                style = MaterialTheme.typography.labelLarge.copy(fontSize = 12.sp, fontWeight = FontWeight.SemiBold),
                                color = OrbeColors.TextPrimary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            if (rel.embassyEstablished) {
                                Icon(
                                    imageVector = Icons.Outlined.AccountBalance,
                                    contentDescription = stringResource(R.string.diplo_embassy_active),
                                    tint = OrbeColors.AccentGold,
                                    modifier = Modifier.size(12.dp)
                                )
                            }
                        }
                        Text(
                            text = "Opinião ${DiplomacyConfig.formatOpinion(rel.opinionToward(country.countryId))} · Conf. ${rel.trust.roundToInt()} · Tensão ${rel.tension.roundToInt()}",
                            style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                            color = OrbeColors.TextSecondary
                        )
                    }
                    StatusChip(text = rel.status.labelPt, color = statusColorFor(rel.status))
                }
            }
        }
    }

    DiplomaticEventsListCard(events = countryEvents, factors = emptyList())
}

@Composable
private fun OpinionBox(label: String, opinion: Double, modifier: Modifier = Modifier) {
    val color = when {
        opinion >= 20.0 -> OrbeColors.AccentEmerald
        opinion <= -20.0 -> DiploCoral
        else -> OrbeColors.TextPrimary
    }
    Surface(
        shape = RoundedCornerShape(8.dp),
        color = OrbeColors.PanelSurfaceSubtle.copy(alpha = 0.55f),
        modifier = modifier
    ) {
        Column(modifier = Modifier.padding(horizontal = 8.dp, vertical = 5.dp)) {
            Text(text = label, style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp), color = OrbeColors.TextSecondary)
            Text(
                text = DiplomacyConfig.formatOpinion(opinion),
                style = MaterialTheme.typography.labelLarge.copy(fontSize = 13.sp, fontWeight = FontWeight.Bold),
                color = color
            )
        }
    }
}

@Composable
private fun MetricBarRow(label: String, value: Double, barColor: Color) {
    val clamped = (value / 100.0).coerceIn(0.0, 1.0).toFloat()
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(text = label, style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp), color = OrbeColors.TextSecondary)
            Text(
                text = DiplomacyConfig.formatIndex(value),
                style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.5.sp, fontWeight = FontWeight.SemiBold),
                color = barColor
            )
        }
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(5.dp)
                .clip(RoundedCornerShape(3.dp))
                .background(OrbeColors.PanelBorder.copy(alpha = 0.35f))
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth(clamped)
                    .height(5.dp)
                    .clip(RoundedCornerShape(3.dp))
                    .background(barColor)
            )
        }
    }
}

@Composable
private fun ActionButtonSurface(
    label: String,
    enabled: Boolean,
    highlightGold: Boolean,
    onClick: () -> Unit,
    testTag: String,
    modifier: Modifier = Modifier
) {
    Surface(
        onClick = { if (enabled) onClick() },
        enabled = enabled,
        shape = RoundedCornerShape(9.dp),
        color = when {
            !enabled -> OrbeColors.PanelSurfaceSubtle.copy(alpha = 0.35f)
            highlightGold -> OrbeColors.AccentGold.copy(alpha = 0.22f)
            else -> OrbeColors.ButtonSurface
        },
        border = BorderStroke(
            1.dp,
            when {
                !enabled -> OrbeColors.PanelBorder.copy(alpha = 0.25f)
                highlightGold -> OrbeColors.AccentGold.copy(alpha = 0.8f)
                else -> OrbeColors.PanelBorder.copy(alpha = 0.55f)
            }
        ),
        modifier = modifier
            .heightIn(min = 48.dp)
            .testTag(testTag)
    ) {
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 6.dp)
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.5.sp, fontWeight = FontWeight.SemiBold),
                color = when {
                    !enabled -> OrbeColors.TextSecondary.copy(alpha = 0.45f)
                    highlightGold -> OrbeColors.AccentGold
                    else -> OrbeColors.TextPrimary
                },
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun ProposalCard(
    proposal: DiplomaticProposal,
    playerId: String,
    countriesById: Map<String, CountrySimState>,
    onRespond: (Boolean) -> Unit,
    onCancel: () -> Unit
) {
    val targetName = countriesById[proposal.targetId]?.displayName ?: proposal.targetId
    val isCounter = proposal.status == ProposalStatus.COUNTER_PROPOSED_TO_PLAYER
    val canRespond = isCounter && (proposal.proposerId == playerId || proposal.targetId == playerId)
    val canCancel = proposal.status == ProposalStatus.PENDING_AI_REVIEW && proposal.proposerId == playerId

    Surface(
        shape = RoundedCornerShape(11.dp),
        color = OrbeColors.InputSurface,
        border = BorderStroke(1.dp, if (isCounter) OrbeColors.AccentGold.copy(alpha = 0.7f) else DiploSky.copy(alpha = 0.45f)),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("proposal_card_${proposal.proposalId}")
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
                Text(
                    text = "${proposal.treatyType.labelPt} · $targetName",
                    style = MaterialTheme.typography.labelLarge.copy(fontSize = 12.sp, fontWeight = FontWeight.SemiBold),
                    color = OrbeColors.TextPrimary,
                    modifier = Modifier.weight(1f)
                )
                StatusChip(
                    text = proposal.status.labelPt,
                    color = if (isCounter) OrbeColors.AccentGold else DiploSky
                )
            }
            Text(
                text = proposal.aiEvaluationSummaryPt,
                style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.5.sp),
                color = OrbeColors.TextSecondary
            )
            Text(
                text = "Prazo: ${proposal.durationMonths} meses · Resposta até ${proposal.responseDueDate.formatPtBr()}" +
                    if (proposal.proposedPaymentMillions > 0.0) " · Aporte ${EconomyConfig.formatOrbes(proposal.proposedPaymentMillions)}" else "",
                style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                color = OrbeColors.TextMeta
            )
            if (proposal.aiFactorReasons.isNotEmpty()) {
                proposal.aiFactorReasons.take(3).forEach { r ->
                    Text(
                        text = "• $r",
                        style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.5.sp),
                        color = OrbeColors.TextSecondary
                    )
                }
            }
            if (canRespond) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    TextButton(
                        onClick = { onRespond(true) },
                        colors = ButtonDefaults.textButtonColors(contentColor = OrbeColors.AccentEmerald),
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 48.dp)
                            .testTag("accept_counter_${proposal.proposalId}")
                    ) {
                        Icon(Icons.Outlined.CheckCircle, contentDescription = null, modifier = Modifier.size(14.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("Aceitar", style = MaterialTheme.typography.labelLarge.copy(fontSize = 11.5.sp))
                    }
                    TextButton(
                        onClick = { onRespond(false) },
                        colors = ButtonDefaults.textButtonColors(contentColor = DiploCoral),
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 48.dp)
                            .testTag("reject_counter_${proposal.proposalId}")
                    ) {
                        Icon(Icons.Outlined.Cancel, contentDescription = null, modifier = Modifier.size(14.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("Recusar", style = MaterialTheme.typography.labelLarge.copy(fontSize = 11.5.sp))
                    }
                }
            } else if (canCancel) {
                TextButton(
                    onClick = onCancel,
                    colors = ButtonDefaults.textButtonColors(contentColor = DiploAmber),
                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .testTag("cancel_proposal_${proposal.proposalId}")
                ) {
                    Text("Retirar proposta", style = MaterialTheme.typography.labelSmall.copy(fontSize = 11.sp))
                }
            }
        }
    }
}

@Composable
private fun ActiveTreatyCard(
    treaty: TreatyRecord,
    partnerName: String,
    canTerminate: Boolean,
    onTerminate: () -> Unit
) {
    val emblemRes = if (treaty.type.isAllianceClass || treaty.type == TreatyType.NON_AGGRESSION_PACT) {
        R.drawable.img_diplo_alliance_1796690876977
    } else {
        R.drawable.img_diplo_treaty_1796690876688
    }

    Surface(
        shape = RoundedCornerShape(11.dp),
        color = OrbeColors.InputSurface,
        border = BorderStroke(1.dp, OrbeColors.AccentEmerald.copy(alpha = 0.48f)),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("active_treaty_${treaty.treatyId}")
    ) {
        Row(
            modifier = Modifier.padding(9.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Image(
                painter = painterResource(id = emblemRes),
                contentDescription = treaty.type.labelPt,
                contentScale = ContentScale.Crop,
                modifier = Modifier
                    .size(34.dp)
                    .clip(RoundedCornerShape(8.dp))
            )
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "${treaty.type.labelPt} · $partnerName",
                    style = MaterialTheme.typography.labelLarge.copy(fontSize = 11.5.sp, fontWeight = FontWeight.SemiBold),
                    color = OrbeColors.TextPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = "${treaty.remainingMonths}/${treaty.durationMonths} meses restantes",
                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                    color = OrbeColors.AccentEmerald
                )
            }
            if (canTerminate) {
                TextButton(
                    onClick = onTerminate,
                    colors = ButtonDefaults.textButtonColors(contentColor = DiploCoral),
                    contentPadding = PaddingValues(horizontal = 6.dp, vertical = 2.dp),
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .testTag("terminate_treaty_${treaty.treatyId}")
                ) {
                    Text("Encerrar", style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.5.sp))
                }
            }
        }
    }
}

@Composable
private fun TreatyProposalOptionCard(
    type: TreatyType,
    embassyReady: Boolean,
    alreadyActive: Boolean,
    alreadyOpen: Boolean,
    enabled: Boolean,
    onPropose: () -> Unit
) {
    val emblemRes = if (type.isAllianceClass || type == TreatyType.NON_AGGRESSION_PACT) {
        R.drawable.img_diplo_alliance_1796690876977
    } else {
        R.drawable.img_diplo_treaty_1796690876688
    }

    Surface(
        shape = RoundedCornerShape(10.dp),
        color = OrbeColors.InputSurface,
        border = BorderStroke(
            1.dp,
            if (alreadyActive) OrbeColors.AccentEmerald.copy(alpha = 0.55f) else OrbeColors.PanelBorder.copy(alpha = 0.42f)
        ),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("treaty_option_${type.stableId}")
    ) {
        Row(
            modifier = Modifier.padding(8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Image(
                painter = painterResource(id = emblemRes),
                contentDescription = type.labelPt,
                contentScale = ContentScale.Crop,
                modifier = Modifier
                    .size(32.dp)
                    .clip(RoundedCornerShape(7.dp))
            )
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = type.labelPt,
                    style = MaterialTheme.typography.labelLarge.copy(fontSize = 11.5.sp, fontWeight = FontWeight.SemiBold),
                    color = OrbeColors.TextPrimary
                )
                Text(
                    text = type.effectSummaryPt,
                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.5.sp),
                    color = OrbeColors.TextSecondary,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = "Vigência ${type.defaultDurationMonths}m · Opinião ≥ ${type.minOpinionRequired.toInt()} · Conf. ≥ ${type.minTrustRequired.toInt()}",
                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.sp),
                    color = OrbeColors.TextMeta
                )
            }
            val btnLabel = when {
                alreadyActive -> "Ativo"
                alreadyOpen -> "Enviada"
                !embassyReady -> "Embaixada"
                else -> "Propor"
            }
            TextButton(
                onClick = onPropose,
                enabled = enabled,
                colors = ButtonDefaults.textButtonColors(
                    contentColor = OrbeColors.AccentGold,
                    disabledContentColor = if (alreadyActive) OrbeColors.AccentEmerald else OrbeColors.TextSecondary.copy(alpha = 0.45f)
                ),
                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
                modifier = Modifier
                    .heightIn(min = 48.dp)
                    .testTag("propose_${type.stableId}")
            ) {
                Text(btnLabel, style = MaterialTheme.typography.labelLarge.copy(fontSize = 11.sp))
            }
        }
    }
}

@Composable
private fun DiplomaticEventsListCard(
    events: List<DiplomaticEventRecord>,
    factors: List<String>
) {
    Surface(
        shape = RoundedCornerShape(11.dp),
        color = OrbeColors.InputSurface,
        border = BorderStroke(1.dp, OrbeColors.PanelBorder.copy(alpha = 0.45f)),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("diplo_events_card")
    ) {
        Column(
            modifier = Modifier.padding(10.dp),
            verticalArrangement = Arrangement.spacedBy(5.dp)
        ) {
            Text(
                text = stringResource(R.string.diplo_events_title),
                style = MaterialTheme.typography.labelLarge.copy(fontSize = 11.5.sp, fontWeight = FontWeight.SemiBold),
                color = OrbeColors.TextPrimary
            )
            if (events.isEmpty() && factors.isEmpty()) {
                Text(
                    text = stringResource(R.string.diplo_events_empty),
                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                    color = OrbeColors.TextSecondary
                )
            } else {
                factors.take(3).forEach { f ->
                    Text(
                        text = "• $f",
                        style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                        color = DiploSky
                    )
                }
                if (factors.isNotEmpty() && events.isNotEmpty()) {
                    HorizontalDivider(color = OrbeColors.PanelBorder.copy(alpha = 0.25f))
                }
                events.forEach { ev ->
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalAlignment = Alignment.Top
                    ) {
                        Icon(
                            imageVector = if (ev.isPositive) Icons.Outlined.Handshake else Icons.Outlined.WarningAmber,
                            contentDescription = null,
                            tint = if (ev.isPositive) OrbeColors.AccentEmerald else DiploCoral,
                            modifier = Modifier
                                .size(13.dp)
                                .padding(top = 2.dp)
                        )
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "${ev.date.formatPtBr()} · ${ev.titlePt}",
                                style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.5.sp, fontWeight = FontWeight.Medium),
                                color = OrbeColors.TextPrimary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = ev.detailPt,
                                style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.5.sp),
                                color = OrbeColors.TextSecondary,
                                maxLines = 2,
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
private fun StatusChip(text: String, color: Color) {
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(6.dp))
            .background(color.copy(alpha = 0.16f))
            .padding(horizontal = 6.dp, vertical = 2.dp)
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.5.sp, fontWeight = FontWeight.SemiBold),
            color = color,
            maxLines = 1
        )
    }
}

private fun statusColorFor(status: DiplomaticStatus): Color = when (status) {
    DiplomaticStatus.HOSTILE -> DiploCoral
    DiplomaticStatus.TENSE -> DiploAmber
    DiplomaticStatus.NEUTRAL -> OrbeColors.TextSecondary
    DiplomaticStatus.CORDIAL -> DiploSky
    DiplomaticStatus.ALLY -> OrbeColors.AccentEmerald
}
