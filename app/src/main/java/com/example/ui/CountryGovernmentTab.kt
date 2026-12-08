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
import androidx.compose.material.icons.filled.AccountBalance
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Gavel
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material.icons.outlined.Cancel
import androidx.compose.material.icons.outlined.Schedule
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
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
import com.example.simulation.ActivePolicyState
import com.example.simulation.CountrySimState
import com.example.simulation.EconomyConfig
import com.example.simulation.GovernmentCatalog
import com.example.simulation.GovernmentConfig
import com.example.simulation.MinistryId
import com.example.simulation.MinistryPriority
import com.example.simulation.PresidentialDecisionRequest
import com.example.simulation.PublicPolicyDefinition
import com.example.ui.theme.OrbeColors
import java.util.UUID

private val AlertCoral = Color(0xFFE57373)

private enum class GovernmentSubSection {
    POLITICS,
    POLICIES,
    MINISTRIES
}

private sealed class PendingDecisionDraft {
    data class ActivatePolicy(val policy: PublicPolicyDefinition) : PendingDecisionDraft()
    data class DeactivatePolicy(
        val policy: PublicPolicyDefinition,
        val active: ActivePolicyState
    ) : PendingDecisionDraft()

    data class ChangeMinistryPriority(
        val ministry: MinistryId,
        val currentPriority: MinistryPriority,
        val targetPriority: MinistryPriority,
        val currentBudgetMonthly: Double,
        val estimatedDeltaMonthly: Double
    ) : PendingDecisionDraft()
}

/**
 * Compact scrollable Stage 3 Government, Ministries & Public Policies tab rendered inside
 * the selected country card without obstructing the map.
 */
@Composable
fun CountryGovernmentTab(
    countrySim: CountrySimState,
    onExecuteDecision: (PresidentialDecisionRequest) -> Unit,
    modifier: Modifier = Modifier
) {
    val gov = countrySim.government
    val econ = countrySim.economy
    val scrollState = rememberScrollState()
    var subSection by remember(countrySim.countryId) { mutableStateOf(GovernmentSubSection.POLITICS) }
    var pendingDraft by remember(countrySim.countryId) { mutableStateOf<PendingDecisionDraft?>(null) }
    var draftNonce by remember { mutableIntStateOf(0) }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .heightIn(max = 278.dp)
            .verticalScroll(scrollState)
            .testTag("country_government_tab"),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        // 1) Government Summary Card (Regime, Leader Title, Approval, Stability, Recurring Cost)
        Surface(
            shape = RoundedCornerShape(10.dp),
            color = OrbeColors.InputSurface,
            border = BorderStroke(
                1.dp,
                if (countrySim.isPlayerCountry) OrbeColors.AccentGold.copy(alpha = 0.55f)
                else OrbeColors.PanelBorder.copy(alpha = 0.45f)
            )
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 10.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = gov.governmentType.labelPt,
                            style = MaterialTheme.typography.labelLarge.copy(
                                fontSize = 12.sp,
                                fontWeight = FontWeight.SemiBold
                            ),
                            color = OrbeColors.TextPrimary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        val leaderLabel = if (!gov.leaderName.isNullOrBlank()) {
                            "${gov.leaderTitle}: ${gov.leaderName}"
                        } else {
                            "${stringResource(R.string.gov_head_label)}: ${gov.leaderTitle}"
                        }
                        Text(
                            text = leaderLabel,
                            style = MaterialTheme.typography.bodyMedium.copy(fontSize = 10.5.sp),
                            color = OrbeColors.TextSecondary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    Surface(
                        shape = RoundedCornerShape(8.dp),
                        color = if (countrySim.isPlayerCountry) {
                            OrbeColors.AccentGold.copy(alpha = 0.18f)
                        } else {
                            OrbeColors.PanelBorder.copy(alpha = 0.25f)
                        }
                    ) {
                        Text(
                            text = if (countrySim.isPlayerCountry) {
                                stringResource(R.string.gov_mode_player)
                            } else {
                                stringResource(R.string.gov_mode_simplified)
                            },
                            style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.5.sp),
                            color = if (countrySim.isPlayerCountry) OrbeColors.AccentGold else OrbeColors.TextSecondary,
                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 3.dp)
                        )
                    }
                }

                // Approval & Stability bars (0..100) with live Stage 5 trend deltas
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    PoliticalIndexMeter(
                        label = stringResource(R.string.gov_approval),
                        value = gov.approvalRating,
                        delta = gov.political.trends.approvalDelta,
                        testTag = "gov_approval_meter",
                        modifier = Modifier.weight(1f)
                    )
                    PoliticalIndexMeter(
                        label = stringResource(R.string.gov_stability),
                        value = gov.stability,
                        delta = gov.political.trends.stabilityDelta,
                        testTag = "gov_stability_meter",
                        modifier = Modifier.weight(1f)
                    )
                }

                // Active Policies & Recurring Cost strip
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "${stringResource(R.string.gov_active_policies_label)}: ${gov.activePolicies.size}",
                        style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.5.sp),
                        color = OrbeColors.TextSecondary
                    )
                    Text(
                        text = "${stringResource(R.string.gov_recurring_cost_label)}: ${EconomyConfig.formatOrbes(gov.totalRecurringPolicyCost)}/mês",
                        style = MaterialTheme.typography.labelSmall.copy(
                            fontSize = 10.5.sp,
                            fontWeight = FontWeight.Medium
                        ),
                        color = if (gov.totalRecurringPolicyCost > 0.0) OrbeColors.AccentGold else OrbeColors.TextSecondary
                    )
                }
            }
        }

        // 2) Sub-section segmented switcher: Política | Políticas | Ministérios
        Surface(
            shape = RoundedCornerShape(10.dp),
            color = OrbeColors.InputSurface,
            border = BorderStroke(1.dp, OrbeColors.PanelBorder.copy(alpha = 0.45f))
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(3.dp),
                horizontalArrangement = Arrangement.spacedBy(3.dp)
            ) {
                SubSectionChip(
                    label = stringResource(R.string.gov_subtab_politics),
                    selected = subSection == GovernmentSubSection.POLITICS,
                    onClick = { subSection = GovernmentSubSection.POLITICS },
                    testTag = "gov_subtab_politics",
                    modifier = Modifier.weight(1f)
                )
                SubSectionChip(
                    label = "${stringResource(R.string.gov_subtab_policies)} (${gov.activePolicies.size})",
                    selected = subSection == GovernmentSubSection.POLICIES,
                    onClick = { subSection = GovernmentSubSection.POLICIES },
                    testTag = "gov_subtab_policies",
                    modifier = Modifier.weight(1.1f)
                )
                SubSectionChip(
                    label = "${stringResource(R.string.gov_subtab_ministries)} (${gov.ministries.size})",
                    selected = subSection == GovernmentSubSection.MINISTRIES,
                    onClick = { subSection = GovernmentSubSection.MINISTRIES },
                    testTag = "gov_subtab_ministries",
                    modifier = Modifier.weight(1.1f)
                )
            }
        }

        if (!countrySim.isPlayerCountry) {
            Text(
                text = stringResource(R.string.gov_foreign_readonly_hint),
                style = MaterialTheme.typography.bodyMedium.copy(fontSize = 10.5.sp, lineHeight = 14.sp),
                color = OrbeColors.TextSecondary
            )
        }

        when (subSection) {
            GovernmentSubSection.POLITICS -> {
                CountryPoliticsSubTab(countrySim = countrySim)
            }

            GovernmentSubSection.POLICIES -> {
                val activeById = gov.activePolicies.associateBy { it.policyId }
                val activeList = GovernmentCatalog.policies.filter { it.policyId in activeById }
                val availableList = GovernmentCatalog.policies.filter { it.policyId !in activeById }

                if (activeList.isNotEmpty()) {
                    Text(
                        text = stringResource(R.string.gov_section_active_policies),
                        style = MaterialTheme.typography.labelLarge.copy(fontSize = 11.sp),
                        color = OrbeColors.AccentEmerald
                    )
                    activeList.forEach { def ->
                        val active = activeById[def.policyId] ?: return@forEach
                        ActivePolicyRowCard(
                            policy = def,
                            active = active,
                            isPlayer = countrySim.isPlayerCountry,
                            onRequestDeactivate = {
                                draftNonce++
                                pendingDraft = PendingDecisionDraft.DeactivatePolicy(def, active)
                            }
                        )
                    }
                }

                Text(
                    text = stringResource(R.string.gov_section_available_policies),
                    style = MaterialTheme.typography.labelLarge.copy(fontSize = 11.sp),
                    color = OrbeColors.TextPrimary
                )
                availableList.forEach { def ->
                    val validation = GovernmentCatalog.validateActivation(def, countrySim)
                    val cooldown = gov.policyCooldowns[def.policyId] ?: 0
                    AvailablePolicyRowCard(
                        policy = def,
                        validation = validation,
                        cooldownMonths = cooldown,
                        isPlayer = countrySim.isPlayerCountry,
                        onRequestActivate = {
                            draftNonce++
                            pendingDraft = PendingDecisionDraft.ActivatePolicy(def)
                        }
                    )
                }
            }

            GovernmentSubSection.MINISTRIES -> {
                val ministryMap = gov.ministries.associateBy { it.ministryId }
                val activeCountsByMinistry = gov.activePolicies.groupingBy { it.ministryId }.eachCount()
                val totalMinistryBudget = gov.ministries.sumOf { it.allocatedBudgetMonthly }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = stringResource(R.string.gov_ministries_budget_note),
                        style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                        color = OrbeColors.TextSecondary,
                        modifier = Modifier.weight(1f)
                    )
                    Text(
                        text = EconomyConfig.formatOrbes(totalMinistryBudget) + "/mês",
                        style = MaterialTheme.typography.labelSmall.copy(
                            fontSize = 10.5.sp,
                            fontWeight = FontWeight.SemiBold
                        ),
                        color = OrbeColors.AccentGold
                    )
                }

                MinistryId.entries.forEach { mId ->
                    val state = ministryMap[mId.stableId]
                    val currentPrio = state?.priority ?: MinistryPriority.NORMAL
                    val budget = state?.allocatedBudgetMonthly ?: 0.0
                    val activeCount = activeCountsByMinistry[mId.stableId] ?: 0
                    MinistryRowCard(
                        ministry = mId,
                        priority = currentPrio,
                        budgetMonthly = budget,
                        activePolicyCount = activeCount,
                        isPlayer = countrySim.isPlayerCountry,
                        onSelectPriority = { target ->
                            if (target != currentPrio) {
                                val ratioChange = (target.budgetMultiplier - currentPrio.budgetMultiplier) /
                                    currentPrio.budgetMultiplier
                                draftNonce++
                                pendingDraft = PendingDecisionDraft.ChangeMinistryPriority(
                                    ministry = mId,
                                    currentPriority = currentPrio,
                                    targetPriority = target,
                                    currentBudgetMonthly = budget,
                                    estimatedDeltaMonthly = budget * ratioChange
                                )
                            }
                        }
                    )
                }
            }
        }

        Spacer(Modifier.height(2.dp))
    }

    // Presidential Decision Confirmation Dialog (mandatory preview -> confirm/cancel flow)
    pendingDraft?.let { draft ->
        val decisionKey = remember(draftNonce) { "dec_${UUID.randomUUID()}" }
        PresidentialDecisionConfirmDialog(
            draft = draft,
            countrySim = countrySim,
            onDismiss = { pendingDraft = null },
            onConfirm = {
                val request = when (draft) {
                    is PendingDecisionDraft.ActivatePolicy ->
                        PresidentialDecisionRequest.ActivatePolicy(draft.policy.policyId, decisionKey)
                    is PendingDecisionDraft.DeactivatePolicy ->
                        PresidentialDecisionRequest.DeactivatePolicy(draft.policy.policyId, decisionKey)
                    is PendingDecisionDraft.ChangeMinistryPriority ->
                        PresidentialDecisionRequest.SetMinistryPriority(
                            ministryId = draft.ministry.stableId,
                            priority = draft.targetPriority,
                            decisionKey = decisionKey
                        )
                }
                pendingDraft = null
                onExecuteDecision(request)
            }
        )
    }
}

@Composable
private fun PoliticalIndexMeter(
    label: String,
    value: Double,
    delta: Double = 0.0,
    testTag: String,
    modifier: Modifier = Modifier
) {
    val clamped = value.coerceIn(0.0, 100.0)
    val barColor = when {
        clamped >= 62.0 -> OrbeColors.AccentEmerald
        clamped >= 40.0 -> OrbeColors.AccentGold
        else -> AlertCoral
    }
    val trendText = when {
        delta >= 0.05 -> " ▲"
        delta <= -0.05 -> " ▼"
        else -> ""
    }
    Column(
        modifier = modifier.testTag(testTag),
        verticalArrangement = Arrangement.spacedBy(3.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                color = OrbeColors.TextSecondary
            )
            Text(
                text = "${GovernmentConfig.formatIndex(clamped)}$trendText",
                style = MaterialTheme.typography.labelSmall.copy(
                    fontSize = 10.5.sp,
                    fontWeight = FontWeight.SemiBold
                ),
                color = barColor
            )
        }
        LinearProgressIndicator(
            progress = { (clamped / 100.0).toFloat() },
            color = barColor,
            trackColor = OrbeColors.PanelBorder.copy(alpha = 0.45f),
            modifier = Modifier
                .fillMaxWidth()
                .height(5.dp)
                .clip(RoundedCornerShape(4.dp))
        )
    }
}

@Composable
private fun SubSectionChip(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    testTag: String,
    modifier: Modifier = Modifier
) {
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(8.dp),
        color = if (selected) OrbeColors.AccentGold.copy(alpha = 0.22f) else Color.Transparent,
        border = if (selected) BorderStroke(1.dp, OrbeColors.AccentGold.copy(alpha = 0.72f)) else null,
        modifier = modifier
            .heightIn(min = 34.dp)
            .testTag(testTag)
    ) {
        Box(
            modifier = Modifier.padding(horizontal = 6.dp, vertical = 5.dp),
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelLarge.copy(
                    fontSize = 11.sp,
                    fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium
                ),
                color = if (selected) OrbeColors.AccentGold else OrbeColors.TextSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun ActivePolicyRowCard(
    policy: PublicPolicyDefinition,
    active: ActivePolicyState,
    isPlayer: Boolean,
    onRequestDeactivate: () -> Unit
) {
    val remText = active.remainingMonths?.let { m ->
        "$m ${if (m == 1) "mês" else "meses"} rest."
    } ?: stringResource(R.string.gov_policy_continuous)

    Surface(
        shape = RoundedCornerShape(10.dp),
        color = OrbeColors.AccentEmerald.copy(alpha = 0.10f),
        border = BorderStroke(1.dp, OrbeColors.AccentEmerald.copy(alpha = 0.55f)),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("active_policy_${policy.policyId}")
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
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = policy.namePt,
                        style = MaterialTheme.typography.labelLarge.copy(fontSize = 11.5.sp),
                        color = OrbeColors.TextPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = "${policy.ministryId.shortNamePt} · $remText · ${EconomyConfig.formatOrbes(active.monthlyRecurringCost)}/mês",
                        style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                        color = OrbeColors.TextSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                if (isPlayer && policy.canBeDeactivatedEarly) {
                    TextButton(
                        onClick = onRequestDeactivate,
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
                        modifier = Modifier
                            .heightIn(min = 38.dp)
                            .testTag("deactivate_policy_${policy.policyId}")
                    ) {
                        Text(
                            text = stringResource(R.string.gov_action_deactivate),
                            style = MaterialTheme.typography.labelSmall.copy(fontSize = 11.sp),
                            color = AlertCoral
                        )
                    }
                }
            }
            Text(
                text = policy.effects.summaryPt,
                style = MaterialTheme.typography.bodyMedium.copy(fontSize = 10.sp),
                color = OrbeColors.AccentEmerald
            )
        }
    }
}

@Composable
private fun AvailablePolicyRowCard(
    policy: PublicPolicyDefinition,
    validation: com.example.simulation.PolicyValidationResult,
    cooldownMonths: Int,
    isPlayer: Boolean,
    onRequestActivate: () -> Unit
) {
    val quote = validation.costQuote
    val durText = policy.durationMonths?.let { "$it meses" } ?: stringResource(R.string.gov_policy_continuous)
    Surface(
        shape = RoundedCornerShape(10.dp),
        color = OrbeColors.InputSurface,
        border = BorderStroke(1.dp, OrbeColors.PanelBorder.copy(alpha = 0.5f)),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("policy_card_${policy.policyId}")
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
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = policy.namePt,
                        style = MaterialTheme.typography.labelLarge.copy(fontSize = 11.5.sp),
                        color = OrbeColors.TextPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = "${policy.ministryId.shortNamePt} · $durText",
                        style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                        color = OrbeColors.TextSecondary
                    )
                }
                if (isPlayer) {
                    Surface(
                        onClick = onRequestActivate,
                        shape = RoundedCornerShape(8.dp),
                        color = if (validation.canActivate) {
                            OrbeColors.AccentGold.copy(alpha = 0.22f)
                        } else {
                            OrbeColors.PanelBorder.copy(alpha = 0.25f)
                        },
                        border = BorderStroke(
                            1.dp,
                            if (validation.canActivate) OrbeColors.AccentGold else OrbeColors.PanelBorder.copy(alpha = 0.5f)
                        ),
                        modifier = Modifier
                            .heightIn(min = 36.dp)
                            .testTag("activate_policy_${policy.policyId}")
                    ) {
                        Box(
                            modifier = Modifier.padding(horizontal = 9.dp, vertical = 6.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = if (cooldownMonths > 0) "${cooldownMonths}m" else stringResource(R.string.gov_action_review),
                                style = MaterialTheme.typography.labelSmall.copy(
                                    fontSize = 10.5.sp,
                                    fontWeight = FontWeight.SemiBold
                                ),
                                color = if (validation.canActivate) OrbeColors.AccentGold else OrbeColors.TextSecondary
                            )
                        }
                    }
                }
            }
            Text(
                text = policy.effects.summaryPt,
                style = MaterialTheme.typography.bodyMedium.copy(fontSize = 10.sp, lineHeight = 13.sp),
                color = OrbeColors.TextMeta
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = "Inicial: ${EconomyConfig.formatOrbes(quote.upfrontCost)}",
                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.5.sp),
                    color = OrbeColors.TextSecondary
                )
                Text(
                    text = "Mensal: ${EconomyConfig.formatOrbes(quote.monthlyRecurringCost)}",
                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.5.sp),
                    color = OrbeColors.TextSecondary
                )
            }
            if (isPlayer && !validation.canActivate && validation.blockingReasons.isNotEmpty()) {
                Text(
                    text = validation.blockingReasons.first(),
                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.5.sp),
                    color = AlertCoral,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

@Composable
private fun MinistryRowCard(
    ministry: MinistryId,
    priority: MinistryPriority,
    budgetMonthly: Double,
    activePolicyCount: Int,
    isPlayer: Boolean,
    onSelectPriority: (MinistryPriority) -> Unit
) {
    Surface(
        shape = RoundedCornerShape(10.dp),
        color = OrbeColors.InputSurface,
        border = BorderStroke(1.dp, OrbeColors.PanelBorder.copy(alpha = 0.45f)),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("ministry_card_${ministry.stableId}")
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
                    text = ministry.namePt,
                    style = MaterialTheme.typography.labelLarge.copy(fontSize = 11.5.sp),
                    color = OrbeColors.TextPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                Text(
                    text = "${EconomyConfig.formatOrbes(budgetMonthly)}/mês",
                    style = MaterialTheme.typography.labelSmall.copy(
                        fontSize = 10.5.sp,
                        fontWeight = FontWeight.Medium
                    ),
                    color = OrbeColors.AccentGold
                )
            }
            Text(
                text = ministry.responsibilityPt,
                style = MaterialTheme.typography.bodyMedium.copy(fontSize = 10.sp, lineHeight = 13.sp),
                color = OrbeColors.TextSecondary,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = if (activePolicyCount > 0) {
                        "$activePolicyCount ${if (activePolicyCount == 1) "política ativa" else "políticas ativas"}"
                    } else {
                        stringResource(R.string.gov_ministry_priority_label)
                    },
                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.5.sp),
                    color = if (activePolicyCount > 0) OrbeColors.AccentEmerald else OrbeColors.TextSecondary
                )

                if (isPlayer) {
                    Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        MinistryPriority.entries.forEach { option ->
                            val isSelected = (option == priority)
                            Surface(
                                onClick = { onSelectPriority(option) },
                                shape = RoundedCornerShape(7.dp),
                                color = if (isSelected) OrbeColors.AccentGold.copy(alpha = 0.22f) else Color.Transparent,
                                border = BorderStroke(
                                    1.dp,
                                    if (isSelected) OrbeColors.AccentGold else OrbeColors.PanelBorder.copy(alpha = 0.55f)
                                ),
                                modifier = Modifier
                                    .heightIn(min = 32.dp)
                                    .testTag("ministry_prio_${ministry.stableId}_${option.name}")
                            ) {
                                Box(
                                    modifier = Modifier.padding(horizontal = 7.dp, vertical = 4.dp),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Text(
                                        text = option.labelPt,
                                        style = MaterialTheme.typography.labelSmall.copy(
                                            fontSize = 10.sp,
                                            fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Normal
                                        ),
                                        color = if (isSelected) OrbeColors.AccentGold else OrbeColors.TextSecondary
                                    )
                                }
                            }
                        }
                    }
                } else {
                    Text(
                        text = priority.labelPt,
                        style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                        color = OrbeColors.TextMeta
                    )
                }
            }
        }
    }
}

@Composable
private fun PresidentialDecisionConfirmDialog(
    draft: PendingDecisionDraft,
    countrySim: CountrySimState,
    onDismiss: () -> Unit,
    onConfirm: () -> Unit
) {
    var confirmConsumed by remember(draft) { mutableStateOf(false) }

    val title: String
    val subtitle: String
    val canConfirm: Boolean
    val details: List<Pair<String, String>>
    val effectsText: String
    val blockers: List<String>

    when (draft) {
        is PendingDecisionDraft.ActivatePolicy -> {
            val validation = GovernmentCatalog.validateActivation(draft.policy, countrySim)
            val govMods = com.example.simulation.PoliticalSystem.computeGovernanceModifiers(countrySim.government.political)
            title = draft.policy.namePt
            subtitle = draft.policy.descriptionPt
            canConfirm = validation.canActivate
            blockers = validation.blockingReasons
            effectsText = draft.policy.effects.summaryPt
            val durText = draft.policy.durationMonths?.let { "$it meses" } ?: stringResource(R.string.gov_policy_continuous)
            val rows = mutableListOf(
                stringResource(R.string.gov_decision_ministry) to draft.policy.ministryId.namePt,
                stringResource(R.string.gov_decision_upfront) to EconomyConfig.formatOrbes(validation.costQuote.upfrontCost),
                stringResource(R.string.gov_decision_recurring) to "${EconomyConfig.formatOrbes(validation.costQuote.monthlyRecurringCost)}/mês",
                stringResource(R.string.gov_decision_duration) to durText,
                stringResource(R.string.gov_decision_cooldown) to "${draft.policy.cooldownMonths} meses"
            )
            if (validation.costQuote.upfrontCost > 0.0 && kotlin.math.abs(govMods.policyUpfrontCostMultiplier - 1.0) >= 0.005) {
                rows.add(
                    stringResource(R.string.pol_gov_policy_upfront_label) to
                        "${com.example.simulation.PoliticalConfig.formatMultiplier(govMods.policyUpfrontCostMultiplier)} (${govMods.statusLabelPt})"
                )
            }
            details = rows
        }

        is PendingDecisionDraft.DeactivatePolicy -> {
            title = "${stringResource(R.string.gov_action_deactivate)}: ${draft.policy.namePt}"
            subtitle = stringResource(R.string.gov_decision_deactivate_desc)
            canConfirm = true
            blockers = emptyList()
            effectsText = "Custo recorrente de ${EconomyConfig.formatOrbes(draft.active.monthlyRecurringCost)}/mês será encerrado na próxima competência mensal."
            details = listOf(
                stringResource(R.string.gov_decision_ministry) to draft.policy.ministryId.namePt,
                stringResource(R.string.gov_decision_cooldown) to "${draft.policy.cooldownMonths} meses"
            )
        }

        is PendingDecisionDraft.ChangeMinistryPriority -> {
            title = "${draft.ministry.namePt}: ${draft.targetPriority.labelPt}"
            subtitle = draft.ministry.responsibilityPt
            canConfirm = true
            blockers = emptyList()
            effectsText = "Ajusta a parcela deste ministério nas despesas existentes sem duplicar gastos."
            details = listOf(
                "Prioridade atual" to draft.currentPriority.labelPt,
                "Nova prioridade" to draft.targetPriority.labelPt,
                "Orçamento estimado" to "${EconomyConfig.formatOrbes(draft.currentBudgetMonthly + draft.estimatedDeltaMonthly)}/mês",
                "Variação mensal" to "${EconomyConfig.formatOrbes(draft.estimatedDeltaMonthly, signed = true)}/mês"
            )
        }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = OrbeColors.PanelSurface,
        titleContentColor = OrbeColors.TextPrimary,
        textContentColor = OrbeColors.TextMeta,
        icon = {
            Icon(
                imageVector = Icons.Filled.Gavel,
                contentDescription = null,
                tint = OrbeColors.AccentGold
            )
        },
        title = {
            Text(
                text = title,
                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                color = OrbeColors.TextPrimary
            )
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = OrbeColors.TextSecondary
                )
                HorizontalDivider(color = OrbeColors.PanelBorder.copy(alpha = 0.5f))
                details.forEach { (k, v) ->
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            text = k,
                            style = MaterialTheme.typography.labelSmall,
                            color = OrbeColors.TextSecondary
                        )
                        Text(
                            text = v,
                            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                            color = OrbeColors.TextPrimary
                        )
                    }
                }
                Surface(
                    shape = RoundedCornerShape(8.dp),
                    color = OrbeColors.InputSurface,
                    border = BorderStroke(1.dp, OrbeColors.PanelBorder.copy(alpha = 0.45f))
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(8.dp),
                        verticalArrangement = Arrangement.spacedBy(3.dp)
                    ) {
                        Text(
                            text = stringResource(R.string.gov_decision_expected_effects),
                            style = MaterialTheme.typography.labelSmall,
                            color = OrbeColors.AccentGold
                        )
                        Text(
                            text = effectsText,
                            style = MaterialTheme.typography.bodySmall,
                            color = OrbeColors.TextPrimary
                        )
                    }
                }
                if (blockers.isNotEmpty()) {
                    blockers.forEach { reason ->
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.Cancel,
                                contentDescription = null,
                                tint = AlertCoral,
                                modifier = Modifier.size(15.dp)
                            )
                            Text(
                                text = reason,
                                style = MaterialTheme.typography.labelSmall,
                                color = AlertCoral
                            )
                        }
                    }
                } else {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.Schedule,
                            contentDescription = null,
                            tint = OrbeColors.AccentEmerald,
                            modifier = Modifier.size(14.dp)
                        )
                        Text(
                            text = stringResource(R.string.gov_decision_immediate_note),
                            style = MaterialTheme.typography.labelSmall,
                            color = OrbeColors.AccentEmerald
                        )
                    }
                }
            }
        },
        dismissButton = {
            TextButton(
                onClick = onDismiss,
                modifier = Modifier
                    .heightIn(min = 48.dp)
                    .testTag("decision_cancel_button")
            ) {
                Text(
                    text = stringResource(R.string.action_cancel),
                    color = OrbeColors.TextSecondary
                )
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    if (!confirmConsumed) {
                        confirmConsumed = true
                        onConfirm()
                    }
                },
                enabled = canConfirm && !confirmConsumed,
                colors = ButtonDefaults.buttonColors(
                    containerColor = OrbeColors.AccentGold,
                    contentColor = Color(0xFF0E1621)
                ),
                modifier = Modifier
                    .heightIn(min = 48.dp)
                    .testTag("decision_confirm_button")
            ) {
                Text(
                    text = stringResource(R.string.gov_decision_confirm),
                    style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold)
                )
            }
        }
    )
}

/**
 * Confirmation dialog shown when switching to a new country government (or starting over
 * after time has already progressed), making clear that the new campaign begins from zero.
 */
@Composable
fun SwitchGovernmentConfirmDialog(
    targetCountryName: String,
    currentCountryName: String?,
    onDismiss: () -> Unit,
    onConfirm: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = OrbeColors.PanelSurface,
        titleContentColor = OrbeColors.TextPrimary,
        textContentColor = OrbeColors.TextMeta,
        icon = {
            Icon(
                imageVector = Icons.Filled.Warning,
                contentDescription = null,
                tint = OrbeColors.AccentGold
            )
        },
        title = {
            Text(
                text = stringResource(R.string.gov_switch_title, targetCountryName),
                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                color = OrbeColors.TextPrimary
            )
        },
        text = {
            val body = if (currentCountryName != null) {
                stringResource(R.string.gov_switch_body_existing, currentCountryName, targetCountryName)
            } else {
                stringResource(R.string.gov_switch_body_fresh, targetCountryName)
            }
            Text(
                text = body,
                style = MaterialTheme.typography.bodySmall,
                color = OrbeColors.TextMeta
            )
        },
        dismissButton = {
            TextButton(
                onClick = onDismiss,
                modifier = Modifier
                    .heightIn(min = 48.dp)
                    .testTag("switch_gov_cancel_button")
            ) {
                Text(
                    text = stringResource(R.string.action_cancel),
                    color = OrbeColors.TextSecondary
                )
            }
        },
        confirmButton = {
            Button(
                onClick = onConfirm,
                colors = ButtonDefaults.buttonColors(
                    containerColor = OrbeColors.AccentGold,
                    contentColor = Color(0xFF0E1621)
                ),
                modifier = Modifier
                    .heightIn(min = 48.dp)
                    .testTag("switch_gov_confirm_button")
            ) {
                Text(
                    text = stringResource(R.string.gov_switch_confirm),
                    style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold)
                )
            }
        }
    )
}

/**
 * Compact translucent HUD pill allowing 1-tap access to the player's Government tab
 * without obstructing the map or cluttering the minimalist ORBE HUD.
 */
@Composable
fun QuickGovernmentHudButton(
    countryCode: String,
    approvalRating: Double,
    activePoliciesCount: Int,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(22.dp),
        color = OrbeColors.PanelSurface,
        border = BorderStroke(1.dp, OrbeColors.AccentGold.copy(alpha = 0.72f)),
        shadowElevation = 5.dp,
        modifier = modifier
            .heightIn(min = 48.dp)
            .testTag("quick_government_hud_button")
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(7.dp)
        ) {
            Icon(
                imageVector = Icons.Filled.AccountBalance,
                contentDescription = stringResource(R.string.cd_open_government),
                tint = OrbeColors.AccentGold,
                modifier = Modifier.size(16.dp)
            )
            Text(
                text = "${stringResource(R.string.tab_country_government)} · $countryCode",
                style = MaterialTheme.typography.labelLarge.copy(
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold
                ),
                color = OrbeColors.TextPrimary,
                maxLines = 1
            )
            val pct = "${approvalRating.coerceIn(0.0, 100.0).toInt()}%"
            val dotColor = when {
                approvalRating >= 62.0 -> OrbeColors.AccentEmerald
                approvalRating >= 40.0 -> OrbeColors.AccentGold
                else -> AlertCoral
            }
            Text(
                text = if (activePoliciesCount > 0) "$pct · ${activePoliciesCount}p" else pct,
                style = MaterialTheme.typography.labelSmall.copy(
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Medium
                ),
                color = dotColor,
                maxLines = 1
            )
        }
    }
}

/**
 * Discreet transient feedback pill reporting the authoritative result of a Presidential Decision.
 */
@Composable
fun DecisionFeedbackPill(
    title: String,
    message: String,
    success: Boolean,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier
) {
    val accent = if (success) OrbeColors.AccentEmerald else AlertCoral
    Surface(
        onClick = onDismiss,
        shape = RoundedCornerShape(14.dp),
        color = OrbeColors.PanelSurface,
        border = BorderStroke(1.dp, accent.copy(alpha = 0.75f)),
        shadowElevation = 6.dp,
        modifier = modifier.testTag("decision_feedback_pill")
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 11.dp, vertical = 7.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(7.dp)
        ) {
            Icon(
                imageVector = if (success) Icons.Filled.CheckCircle else Icons.Filled.Warning,
                contentDescription = null,
                tint = accent,
                modifier = Modifier.size(16.dp)
            )
            Column {
                Text(
                    text = title,
                    style = MaterialTheme.typography.labelSmall.copy(
                        fontSize = 11.sp,
                        fontWeight = FontWeight.SemiBold
                    ),
                    color = OrbeColors.TextPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = message,
                    style = MaterialTheme.typography.bodyMedium.copy(fontSize = 10.sp),
                    color = OrbeColors.TextSecondary,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}
