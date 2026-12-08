package com.example.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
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
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.simulation.DiplomacyActionRequest
import com.example.simulation.DiplomacyActionType
import com.example.simulation.DiplomacyAgreementType
import com.example.simulation.DiplomacyProposalStatus
import com.example.simulation.DiplomacySystem
import com.example.simulation.GameState
import com.example.ui.theme.OrbeColors

/**
 * Stage 7 diplomacy UI embedded as a new horizontally-scrollable country-card tab.
 * Uses the existing card surfaces, typography, colors and shared GameState.
 */
@Composable
fun CountryDiplomacyTab(
    gameState: GameState,
    onAction: (DiplomacyActionRequest) -> Unit,
    modifier: Modifier = Modifier
) {
    val player = gameState.playerCountry
    Column(
        modifier = modifier
            .fillMaxWidth()
            .heightIn(max = 278.dp)
            .testTag("country_diplomacy_tab"),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Surface(
            shape = RoundedCornerShape(10.dp),
            color = OrbeColors.InputSurface,
            border = BorderStroke(1.dp, OrbeColors.PanelBorder.copy(alpha = 0.45f))
        ) {
            Column(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(3.dp)
            ) {
                Text(
                    text = "Diplomacia e relações internacionais",
                    style = MaterialTheme.typography.labelLarge.copy(fontSize = 12.sp, fontWeight = FontWeight.SemiBold),
                    color = OrbeColors.TextPrimary
                )
                Text(
                    text = player?.let { "Governo ativo: ${it.displayName}" } ?: "Assuma o governo de um país para iniciar ações diplomáticas.",
                    style = MaterialTheme.typography.bodySmall.copy(fontSize = 10.5.sp),
                    color = OrbeColors.TextSecondary
                )
            }
        }

        if (player != null) {
            val targets = gameState.countries.values
                .filter { it.countryId != player.countryId }
                .sortedBy { it.displayName }
            LazyColumn(
                modifier = Modifier.fillMaxWidth().weight(1f),
                verticalArrangement = Arrangement.spacedBy(5.dp)
            ) {
                items(targets, key = { it.countryId }) { target ->
                    val relation = DiplomacySystem.relationFor(
                        gameState.diplomacy, player.countryId, target.countryId
                    )
                    val tradeTreaty = gameState.diplomacy.treaties.firstOrNull {
                        it.isActive && it.type == DiplomacyAgreementType.TRADE_PARTNERSHIP &&
                            setOf(it.countryAId, it.countryBId) == setOf(player.countryId, target.countryId)
                    }
                    val nonAggression = gameState.diplomacy.treaties.firstOrNull {
                        it.isActive && it.type == DiplomacyAgreementType.NON_AGGRESSION &&
                            setOf(it.countryAId, it.countryBId) == setOf(player.countryId, target.countryId)
                    }
                    val pending = gameState.diplomacy.proposals.firstOrNull {
                        it.status == DiplomacyProposalStatus.PENDING &&
                            it.fromCountryId == player.countryId && it.toCountryId == target.countryId
                    }
                    Surface(
                        shape = RoundedCornerShape(9.dp),
                        color = OrbeColors.InputSurface,
                        border = BorderStroke(1.dp, OrbeColors.PanelBorder.copy(alpha = 0.4f))
                    ) {
                        Column(
                            modifier = Modifier.fillMaxWidth().padding(horizontal = 9.dp, vertical = 6.dp),
                            verticalArrangement = Arrangement.spacedBy(3.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text(
                                    text = target.displayName,
                                    style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                                    color = OrbeColors.TextPrimary,
                                    modifier = Modifier.weight(1f)
                                )
                                Text(
                                    text = "Relação ${relation.relationScore.toInt()}/100",
                                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                                    color = OrbeColors.AccentGold
                                )
                            }
                            Text(
                                text = "Confiança ${relation.trust.toInt()} · Tensão ${relation.tension.toInt()}",
                                style = MaterialTheme.typography.bodySmall.copy(fontSize = 10.sp),
                                color = OrbeColors.TextSecondary
                            )
                            val status = when {
                                tradeTreaty != null -> "Parceria comercial ativa"
                                nonAggression != null -> "Pacto de não agressão ativo"
                                pending != null -> "Proposta enviada · aguardando resposta"
                                else -> "Sem tratado ativo"
                            }
                            Text(
                                text = status,
                                style = MaterialTheme.typography.bodySmall.copy(fontSize = 10.sp),
                                color = OrbeColors.TextSecondary
                            )
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                TextButton(
                                    onClick = {
                                        onAction(DiplomacyActionRequest(
                                            type = DiplomacyActionType.SEND_GOODWILL_MISSION,
                                            targetCountryId = target.countryId
                                        ))
                                    },
                                    enabled = player.isPlayerCountry
                                ) { Text("Contato", fontSize = 10.sp) }
                                TextButton(
                                    onClick = {
                                        onAction(DiplomacyActionRequest(
                                            type = DiplomacyActionType.PROPOSE_TRADE_PARTNERSHIP,
                                            targetCountryId = target.countryId
                                        ))
                                    },
                                    enabled = player.isPlayerCountry && tradeTreaty == null && pending == null
                                ) { Text("Comércio", fontSize = 10.sp) }
                                TextButton(
                                    onClick = {
                                        onAction(DiplomacyActionRequest(
                                            type = DiplomacyActionType.PROPOSE_NON_AGGRESSION,
                                            targetCountryId = target.countryId
                                        ))
                                    },
                                    enabled = player.isPlayerCountry && nonAggression == null && pending == null
                                ) { Text("Não agressão", fontSize = 10.sp) }
                            }
                        }
                    }
                }
            }
        }
    }
}
