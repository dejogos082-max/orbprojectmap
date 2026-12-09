package com.example.ui

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.AccountBalance
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Gavel
import androidx.compose.material.icons.filled.Groups
import androidx.compose.material.icons.filled.HowToVote
import androidx.compose.material.icons.outlined.Cancel
import androidx.compose.material.icons.outlined.Public
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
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
import com.example.simulation.DiplomacyConfig
import com.example.simulation.DiplomaticStatus
import com.example.simulation.EconomyConfig
import com.example.simulation.GameState
import com.example.simulation.GovernmentCatalog
import com.example.simulation.GovernmentConfig
import com.example.simulation.MinistryId
import com.example.simulation.MinistryPriority
import com.example.simulation.PoliticalConfig
import com.example.simulation.PoliticalSystem
import com.example.simulation.PopulationConfig
import com.example.simulation.PresidentialDecisionRequest
import com.example.simulation.PublicPolicyDefinition
import com.example.simulation.SocialGroupId
import com.example.ui.theme.OrbeColors
import java.util.UUID
import kotlin.math.roundToInt

private val GovSky = Color(0xFF7AB8F5)

/**
 * Reusable zero-scroll horizontal pagination control (`◀  1 / N  ▶` with clickable dots)
 * used across all iOS HUD widgets and dialogs so no screen requires vertical scrolling.
 */
@Composable
internal fun IosPagerBar(
    currentPage: Int,
    totalPages: Int,
    onPageChange: (Int) -> Unit,
    testTagPrefix: String,
    modifier: Modifier = Modifier
) {
    if (totalPages <= 1) return
    val safePage = currentPage.coerceIn(0, totalPages - 1)

    Row(
        modifier = modifier
            .fillMaxWidth()
            .testTag("${testTagPrefix}_pager"),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Surface(
            onClick = { if (safePage > 0) onPageChange(safePage - 1) },
            enabled = safePage > 0,
            shape = CircleShape,
            color = if (safePage > 0) OrbeColors.IosWidgetTile else Color.Transparent,
            border = BorderStroke(
                0.8.dp,
                if (safePage > 0) OrbeColors.AccentGold.copy(alpha = 0.55f) else OrbeColors.IosGlassHairline.copy(alpha = 0.25f)
            ),
            modifier = Modifier
                .size(32.dp)
                .testTag("${testTagPrefix}_prev")
        ) {
            Box(contentAlignment = Alignment.Center) {
                Icon(
                    imageVector = Icons.AutoMirrored.Filled.KeyboardArrowLeft,
                    contentDescription = stringResource(R.string.cd_page_previous),
                    tint = if (safePage > 0) OrbeColors.AccentGold else OrbeColors.TextSecondary.copy(alpha = 0.35f),
                    modifier = Modifier.size(18.dp)
                )
            }
        }

        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            for (idx in 0 until totalPages) {
                val active = idx == safePage
                Box(
                    modifier = Modifier
                        .size(width = if (active) 14.dp else 5.dp, height = 5.dp)
                        .clip(CircleShape)
                        .background(
                            if (active) OrbeColors.AccentGold
                            else OrbeColors.TextSecondary.copy(alpha = 0.35f)
                        )
                )
            }
            Spacer(Modifier.width(3.dp))
            Text(
                text = "${safePage + 1}/$totalPages",
                style = MaterialTheme.typography.labelSmall.copy(
                    fontSize = 10.sp,
                    fontWeight = FontWeight.SemiBold
                ),
                color = OrbeColors.TextMeta
            )
        }

        Surface(
            onClick = { if (safePage < totalPages - 1) onPageChange(safePage + 1) },
            enabled = safePage < totalPages - 1,
            shape = CircleShape,
            color = if (safePage < totalPages - 1) OrbeColors.IosWidgetTile else Color.Transparent,
            border = BorderStroke(
                0.8.dp,
                if (safePage < totalPages - 1) OrbeColors.AccentGold.copy(alpha = 0.55f) else OrbeColors.IosGlassHairline.copy(alpha = 0.25f)
            ),
            modifier = Modifier
                .size(32.dp)
                .testTag("${testTagPrefix}_next")
        ) {
            Box(contentAlignment = Alignment.Center) {
                Icon(
                    imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                    contentDescription = stringResource(R.string.cd_page_next),
                    tint = if (safePage < totalPages - 1) OrbeColors.AccentGold else OrbeColors.TextSecondary.copy(alpha = 0.35f),
                    modifier = Modifier.size(18.dp)
                )
            }
        }
    }
}

/**
 * Zero-scroll iOS Presidential Government Hub:
 * - HUB: 2×2 interactive widget grid separating Government into clean subcategories:
 *   1. Política & Aprovação
 *   2. Gabinete & Ministérios
 *   3. Decretos & Políticas
 *   4. Sociedade & Diplomacia
 * - Tapping any widget smoothly opens its horizontally paginated sub-screen (ZERO vertical scroll).
 */
@Composable
fun GovernmentWidgetsPanel(
    playerSim: CountrySimState,
    gameState: GameState,
    section: GovernmentWidgetSection,
    onSelectSection: (GovernmentWidgetSection) -> Unit,
    onSelectCountryOnMap: (String) -> Unit,
    onExecutePresidentialDecision: (PresidentialDecisionRequest) -> Unit,
    modifier: Modifier = Modifier
) {
    BackHandler(enabled = section != GovernmentWidgetSection.HUB) {
        onSelectSection(GovernmentWidgetSection.HUB)
    }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .testTag("hud_panel_governo"),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        AnimatedContent(
            targetState = section,
            transitionSpec = { fadeIn(tween(170)).togetherWith(fadeOut(tween(130))) },
            label = "gov_widget_section"
        ) { currentSection ->
            when (currentSection) {
                GovernmentWidgetSection.HUB -> GovernmentWidgetHubGrid(
                    playerSim = playerSim,
                    gameState = gameState,
                    onOpenSection = onSelectSection
                )
                GovernmentWidgetSection.POLITICS -> GovernmentPoliticsWidgetScreen(
                    playerSim = playerSim,
                    onBack = { onSelectSection(GovernmentWidgetSection.HUB) }
                )
                GovernmentWidgetSection.MINISTRIES -> GovernmentMinistriesWidgetScreen(
                    playerSim = playerSim,
                    onExecuteDecision = onExecutePresidentialDecision,
                    onBack = { onSelectSection(GovernmentWidgetSection.HUB) }
                )
                GovernmentWidgetSection.POLICIES -> GovernmentPoliciesWidgetScreen(
                    playerSim = playerSim,
                    onExecuteDecision = onExecutePresidentialDecision,
                    onBack = { onSelectSection(GovernmentWidgetSection.HUB) }
                )
                GovernmentWidgetSection.SOCIETY_DIPLOMACY -> GovernmentSocietyDiplomacyWidgetScreen(
                    playerSim = playerSim,
                    gameState = gameState,
                    onSelectCountryOnMap = onSelectCountryOnMap,
                    onBack = { onSelectSection(GovernmentWidgetSection.HUB) }
                )
            }
        }
    }
}

@Composable
private fun GovernmentWidgetHubGrid(
    playerSim: CountrySimState,
    gameState: GameState,
    onOpenSection: (GovernmentWidgetSection) -> Unit
) {
    val gov = playerSim.government
    val pol = gov.political
    val pop = playerSim.populationState
    val totalCabinetBudget = gov.ministries.sumOf { it.allocatedBudgetMonthly }
    val activeTreatiesCount = gameState.diplomacy.activeTreatiesFor(playerSim.countryId).size
    val embassiesCount = gameState.diplomacy.relations.values.count {
        it.involves(playerSim.countryId) && it.embassyEstablished
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("gov_widget_hub"),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        // Compact regime status pill
        Surface(
            shape = RoundedCornerShape(10.dp),
            color = OrbeColors.IosWidgetTile,
            border = BorderStroke(0.75.dp, OrbeColors.IosGlassHairline.copy(alpha = 0.45f)),
            modifier = Modifier.fillMaxWidth()
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 9.dp, vertical = 5.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = gov.governmentType.labelPt,
                    style = MaterialTheme.typography.labelLarge.copy(fontSize = 11.sp, fontWeight = FontWeight.SemiBold),
                    color = OrbeColors.TextPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                Text(
                    text = "${stringResource(R.string.gov_stability)} ${GovernmentConfig.formatIndex(pol.stability)}",
                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.5.sp, fontWeight = FontWeight.SemiBold),
                    color = govMetricColor(pol.stability)
                )
            }
        }

        // Row 1 of 2x2 iOS Widget Grid
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            IosCategoryWidgetCard(
                title = stringResource(R.string.gov_widget_politics_title),
                primaryValue = "${pol.approvalRating.roundToInt()}%",
                secondaryMeta = "${stringResource(R.string.pol_trust)} ${pol.governmentTrust.roundToInt()}% · ${stringResource(R.string.pol_legitimacy)} ${pol.institutionalLegitimacy.roundToInt()}%",
                icon = Icons.Filled.HowToVote,
                accent = govMetricColor(pol.approvalRating),
                onClick = { onOpenSection(GovernmentWidgetSection.POLITICS) },
                testTag = "gov_widget_politics",
                modifier = Modifier.weight(1f)
            )
            IosCategoryWidgetCard(
                title = stringResource(R.string.gov_widget_ministries_title),
                primaryValue = "${gov.ministries.size} pastas",
                secondaryMeta = "${EconomyConfig.formatOrbes(totalCabinetBudget)}/mês",
                icon = Icons.Filled.AccountBalance,
                accent = OrbeColors.AccentGold,
                onClick = { onOpenSection(GovernmentWidgetSection.MINISTRIES) },
                testTag = "gov_widget_ministries",
                modifier = Modifier.weight(1f)
            )
        }

        // Row 2 of 2x2 iOS Widget Grid
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            IosCategoryWidgetCard(
                title = stringResource(R.string.gov_widget_policies_title),
                primaryValue = "${gov.activePolicies.size} ativas",
                secondaryMeta = "${EconomyConfig.formatOrbes(gov.totalRecurringPolicyCost)}/mês",
                icon = Icons.Filled.Gavel,
                accent = OrbeColors.AccentEmerald,
                onClick = { onOpenSection(GovernmentWidgetSection.POLICIES) },
                testTag = "gov_widget_policies",
                modifier = Modifier.weight(1f)
            )
            IosCategoryWidgetCard(
                title = stringResource(R.string.gov_widget_society_diplo_title),
                primaryValue = PopulationConfig.formatPopulation(pop.totalPopulation),
                secondaryMeta = "$embassiesCount emb. · $activeTreatiesCount tratados",
                icon = Icons.Filled.Groups,
                accent = GovSky,
                onClick = { onOpenSection(GovernmentWidgetSection.SOCIETY_DIPLOMACY) },
                testTag = "gov_widget_society_diplo",
                modifier = Modifier.weight(1f)
            )
        }
    }
}

@Composable
private fun IosCategoryWidgetCard(
    title: String,
    primaryValue: String,
    secondaryMeta: String,
    icon: ImageVector,
    accent: Color,
    onClick: () -> Unit,
    testTag: String,
    modifier: Modifier = Modifier
) {
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(15.dp),
        color = OrbeColors.IosWidgetTile,
        border = BorderStroke(0.9.dp, accent.copy(alpha = 0.42f)),
        shadowElevation = 3.dp,
        modifier = modifier
            .heightIn(min = 78.dp)
            .testTag(testTag)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .background(
                    Brush.verticalGradient(
                        listOf(
                            accent.copy(alpha = 0.12f),
                            Color.Transparent
                        )
                    )
                )
                .padding(horizontal = 9.dp, vertical = 7.dp),
            verticalArrangement = Arrangement.spacedBy(3.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .size(24.dp)
                        .clip(RoundedCornerShape(7.dp))
                        .background(accent.copy(alpha = 0.20f))
                ) {
                    Icon(
                        imageVector = icon,
                        contentDescription = null,
                        tint = accent,
                        modifier = Modifier.size(14.dp)
                    )
                }
                Icon(
                    imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                    contentDescription = null,
                    tint = OrbeColors.TextSecondary,
                    modifier = Modifier.size(15.dp)
                )
            }

            Text(
                text = title,
                style = MaterialTheme.typography.labelLarge.copy(
                    fontSize = 10.8.sp,
                    lineHeight = 12.sp,
                    fontWeight = FontWeight.SemiBold
                ),
                color = OrbeColors.TextPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )

            Text(
                text = primaryValue,
                style = MaterialTheme.typography.titleMedium.copy(
                    fontSize = 14.sp,
                    lineHeight = 16.sp,
                    fontWeight = FontWeight.Bold
                ),
                color = accent,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )

            Text(
                text = secondaryMeta,
                style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.sp, lineHeight = 10.sp),
                color = OrbeColors.TextSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun GovSubScreenHeader(
    title: String,
    subtitle: String,
    onBack: () -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(7.dp)
    ) {
        Surface(
            onClick = onBack,
            shape = RoundedCornerShape(10.dp),
            color = OrbeColors.IosWidgetTile,
            border = BorderStroke(0.85.dp, OrbeColors.AccentGold.copy(alpha = 0.55f)),
            modifier = Modifier
                .heightIn(min = 32.dp)
                .testTag("gov_subscreen_back_button")
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(3.dp)
            ) {
                Icon(
                    imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                    contentDescription = stringResource(R.string.gov_back_to_hub),
                    tint = OrbeColors.AccentGold,
                    modifier = Modifier.size(14.dp)
                )
                Text(
                    text = stringResource(R.string.hud_btn_governo),
                    style = MaterialTheme.typography.labelLarge.copy(fontSize = 11.sp),
                    color = OrbeColors.AccentGold
                )
            }
        }
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.labelLarge.copy(fontSize = 12.sp, fontWeight = FontWeight.Bold),
                color = OrbeColors.TextPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = subtitle,
                style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.5.sp),
                color = OrbeColors.TextSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

// ---- Sub-screen 1: Política & Aprovação (2 horizontal pages, ZERO vertical scroll) ----

@Composable
private fun GovernmentPoliticsWidgetScreen(
    playerSim: CountrySimState,
    onBack: () -> Unit
) {
    var page by remember { mutableIntStateOf(0) }
    val pol = playerSim.government.political
    val trends = pol.trends
    val governance = PoliticalSystem.computeGovernanceModifiers(pol)

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("gov_screen_politics"),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        GovSubScreenHeader(
            title = stringResource(R.string.gov_widget_politics_title),
            subtitle = governance.statusLabelPt,
            onBack = onBack
        )

        if (page == 0) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                IosCompactKpiTile(
                    label = stringResource(R.string.gov_approval),
                    value = GovernmentConfig.formatIndex(pol.approvalRating),
                    subValue = PoliticalConfig.formatSignedDelta(trends.approvalDelta),
                    accent = govMetricColor(pol.approvalRating),
                    modifier = Modifier.weight(1f)
                )
                IosCompactKpiTile(
                    label = stringResource(R.string.gov_stability),
                    value = GovernmentConfig.formatIndex(pol.stability),
                    subValue = PoliticalConfig.formatSignedDelta(trends.stabilityDelta),
                    accent = govMetricColor(pol.stability),
                    modifier = Modifier.weight(1f)
                )
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                IosCompactKpiTile(
                    label = stringResource(R.string.pol_trust),
                    value = PoliticalConfig.formatIndex(pol.governmentTrust),
                    subValue = PoliticalConfig.formatSignedDelta(trends.trustDelta),
                    accent = GovSky,
                    modifier = Modifier.weight(1f)
                )
                IosCompactKpiTile(
                    label = stringResource(R.string.pol_legitimacy),
                    value = PoliticalConfig.formatIndex(pol.institutionalLegitimacy),
                    subValue = PoliticalConfig.formatSignedDelta(trends.legitimacyDelta),
                    accent = OrbeColors.AccentGold,
                    modifier = Modifier.weight(1f)
                )
            }

            Surface(
                shape = RoundedCornerShape(14.dp),
                color = OrbeColors.IosWidgetTile,
                border = BorderStroke(0.8.dp, OrbeColors.IosGlassHairline.copy(alpha = 0.45f)),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(5.dp)
                ) {
                    Text(
                        text = stringResource(R.string.pol_groups_title),
                        style = MaterialTheme.typography.labelLarge.copy(fontSize = 11.sp),
                        color = OrbeColors.TextPrimary
                    )
                    CompactProgressRow(SocialGroupId.WORKERS.labelPt, pol.groupApprovals.workers)
                    CompactProgressRow(SocialGroupId.MIDDLE_CLASS.labelPt, pol.groupApprovals.middleClass)
                    CompactProgressRow(SocialGroupId.PRODUCTIVE_SECTOR.labelPt, pol.groupApprovals.productiveSector)
                }
            }
        } else {
            Surface(
                shape = RoundedCornerShape(14.dp),
                color = OrbeColors.IosWidgetTile,
                border = BorderStroke(0.8.dp, OrbeColors.AccentGold.copy(alpha = 0.45f)),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Text(
                        text = stringResource(R.string.pol_governance_title),
                        style = MaterialTheme.typography.labelLarge.copy(fontSize = 11.5.sp),
                        color = OrbeColors.AccentGold
                    )
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text(
                            text = stringResource(R.string.pol_gov_policy_upfront_label),
                            style = MaterialTheme.typography.bodyMedium.copy(fontSize = 11.sp),
                            color = OrbeColors.TextSecondary
                        )
                        Text(
                            text = PoliticalConfig.formatMultiplier(governance.policyUpfrontCostMultiplier),
                            style = MaterialTheme.typography.labelSmall.copy(fontSize = 11.sp, fontWeight = FontWeight.Bold),
                            color = OrbeColors.TextPrimary
                        )
                    }
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text(
                            text = stringResource(R.string.pol_gov_admin_eff_label),
                            style = MaterialTheme.typography.bodyMedium.copy(fontSize = 11.sp),
                            color = OrbeColors.TextSecondary
                        )
                        Text(
                            text = governance.statusLabelPt,
                            style = MaterialTheme.typography.labelSmall.copy(fontSize = 11.sp, fontWeight = FontWeight.Bold),
                            color = OrbeColors.AccentEmerald
                        )
                    }
                }
            }

            Surface(
                shape = RoundedCornerShape(14.dp),
                color = OrbeColors.IosWidgetTile,
                border = BorderStroke(0.8.dp, OrbeColors.IosGlassHairline.copy(alpha = 0.45f)),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(5.dp)
                ) {
                    Text(
                        text = stringResource(R.string.pol_factors_title),
                        style = MaterialTheme.typography.labelLarge.copy(fontSize = 11.5.sp),
                        color = OrbeColors.TextPrimary
                    )
                    val factors = pol.recentFactors.take(4)
                    if (factors.isEmpty()) {
                        Text(
                            text = stringResource(R.string.pol_factors_empty),
                            style = MaterialTheme.typography.bodyMedium.copy(fontSize = 11.sp),
                            color = OrbeColors.TextSecondary
                        )
                    } else {
                        factors.forEach { factor ->
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text(
                                    text = factor.labelPt,
                                    style = MaterialTheme.typography.bodyMedium.copy(fontSize = 11.sp),
                                    color = OrbeColors.TextMeta,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f)
                                )
                                Text(
                                    text = PoliticalConfig.formatSignedDelta(factor.impact),
                                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 11.sp, fontWeight = FontWeight.SemiBold),
                                    color = if (factor.impact >= 0.0) OrbeColors.AccentEmerald else OrbeColors.IosCoral
                                )
                            }
                        }
                    }
                }
            }
        }

        IosPagerBar(
            currentPage = page,
            totalPages = 2,
            onPageChange = { page = it },
            testTagPrefix = "gov_politics"
        )
    }
}

// ---- Sub-screen 2: Gabinete & Ministérios (3 per page × 3 pages = 9, ZERO vertical scroll) ----

@Composable
private fun GovernmentMinistriesWidgetScreen(
    playerSim: CountrySimState,
    onExecuteDecision: (PresidentialDecisionRequest) -> Unit,
    onBack: () -> Unit
) {
    var page by remember { mutableIntStateOf(0) }
    val allMinistries = remember { MinistryId.entries.toList() }
    val pageSize = 3
    val totalPages = (allMinistries.size + pageSize - 1) / pageSize
    val visibleMinistries = allMinistries.drop(page * pageSize).take(pageSize)
    val totalBudget = playerSim.government.ministries.sumOf { it.allocatedBudgetMonthly }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("gov_screen_ministries"),
        verticalArrangement = Arrangement.spacedBy(7.dp)
    ) {
        GovSubScreenHeader(
            title = stringResource(R.string.gov_widget_ministries_title),
            subtitle = "Orçamento total: ${EconomyConfig.formatOrbes(totalBudget)}/mês",
            onBack = onBack
        )

        visibleMinistries.forEach { ministryId ->
            CompactMinistryWidgetRow(
                ministryId = ministryId,
                countrySim = playerSim,
                onExecuteDecision = onExecuteDecision
            )
        }

        IosPagerBar(
            currentPage = page,
            totalPages = totalPages,
            onPageChange = { page = it },
            testTagPrefix = "gov_ministries"
        )
    }
}

// ---- Sub-screen 3: Decretos & Políticas (2 per page × 6 pages = 12, ZERO vertical scroll) ----

@Composable
private fun GovernmentPoliciesWidgetScreen(
    playerSim: CountrySimState,
    onExecuteDecision: (PresidentialDecisionRequest) -> Unit,
    onBack: () -> Unit
) {
    var page by remember { mutableIntStateOf(0) }
    val activeIds = playerSim.government.activePolicyIds
    val orderedPolicies = remember(activeIds) {
        GovernmentCatalog.policies.sortedByDescending { it.policyId in activeIds }
    }
    val pageSize = 2
    val totalPages = ((orderedPolicies.size + pageSize - 1) / pageSize).coerceAtLeast(1)
    val visiblePolicies = orderedPolicies.drop(page * pageSize).take(pageSize)

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("gov_screen_policies"),
        verticalArrangement = Arrangement.spacedBy(7.dp)
    ) {
        GovSubScreenHeader(
            title = stringResource(R.string.gov_widget_policies_title),
            subtitle = "${playerSim.government.activePolicies.size} ativas · ${EconomyConfig.formatOrbes(playerSim.government.totalRecurringPolicyCost)}/mês",
            onBack = onBack
        )

        visiblePolicies.forEach { policy ->
            CompactPolicyWidgetCard(
                policy = policy,
                countrySim = playerSim,
                onExecuteDecision = onExecuteDecision
            )
        }

        IosPagerBar(
            currentPage = page,
            totalPages = totalPages,
            onPageChange = { page = it },
            testTagPrefix = "gov_policies"
        )
    }
}

// ---- Sub-screen 4: Sociedade & Diplomacia (2 horizontal pages, ZERO vertical scroll) ----

@Composable
private fun GovernmentSocietyDiplomacyWidgetScreen(
    playerSim: CountrySimState,
    gameState: GameState,
    onSelectCountryOnMap: (String) -> Unit,
    onBack: () -> Unit
) {
    var page by remember { mutableIntStateOf(0) }
    val pop = playerSim.populationState
    val diplomacy = gameState.diplomacy
    val activeTreaties = remember(diplomacy.treaties, playerSim.countryId) {
        diplomacy.activeTreatiesFor(playerSim.countryId)
    }
    val openProposals = remember(diplomacy.proposals, playerSim.countryId) {
        diplomacy.openProposalsFor(playerSim.countryId)
    }
    val topRelations = remember(diplomacy.relations, playerSim.countryId) {
        diplomacy.relations.values
            .filter { it.involves(playerSim.countryId) }
            .sortedWith(
                compareByDescending<com.example.simulation.BilateralRelation> { it.status == DiplomaticStatus.ALLY }
                    .thenByDescending { it.embassyEstablished }
                    .thenByDescending { it.opinionToward(playerSim.countryId) }
            )
            .take(3)
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("gov_screen_society_diplo"),
        verticalArrangement = Arrangement.spacedBy(7.dp)
    ) {
        GovSubScreenHeader(
            title = if (page == 0) stringResource(R.string.tab_country_society) else stringResource(R.string.tab_country_diplomacy),
            subtitle = if (page == 0) {
                "${PopulationConfig.formatPopulation(pop.totalPopulation)} · ${PopulationConfig.formatPercent(pop.populationGrowthRate, signed = true)}/ano"
            } else {
                "${activeTreaties.size} tratados · ${openProposals.size} propostas"
            },
            onBack = onBack
        )

        if (page == 0) {
            // Society & Demographics widgets
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                IosCompactKpiTile(
                    label = stringResource(R.string.soc_employed),
                    value = PopulationConfig.formatPercent(pop.employmentRate),
                    subValue = PopulationConfig.formatPopulation(pop.employedPopulation),
                    accent = OrbeColors.AccentEmerald,
                    modifier = Modifier.weight(1f)
                )
                IosCompactKpiTile(
                    label = stringResource(R.string.soc_unemployed),
                    value = PopulationConfig.formatPercent(pop.unemploymentRate),
                    subValue = PopulationConfig.formatPopulation(pop.unemployedPopulation),
                    accent = if (pop.unemploymentRate <= 0.10) OrbeColors.AccentGold else OrbeColors.IosCoral,
                    modifier = Modifier.weight(1f)
                )
            }
            Surface(
                shape = RoundedCornerShape(14.dp),
                color = OrbeColors.IosWidgetTile,
                border = BorderStroke(0.8.dp, OrbeColors.IosGlassHairline.copy(alpha = 0.45f)),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(5.dp)
                ) {
                    CompactProgressRow(stringResource(R.string.soc_health), pop.healthIndex)
                    CompactProgressRow(stringResource(R.string.soc_education), pop.educationIndex)
                    CompactProgressRow(stringResource(R.string.soc_living_standard), pop.livingStandardIndex)
                    CompactProgressRow(
                        label = stringResource(R.string.soc_poverty),
                        value = pop.povertyRate,
                        invertColor = true
                    )
                }
            }
        } else {
            // Diplomacy widgets
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                IosCompactKpiTile(
                    label = stringResource(R.string.diplo_active_treaties_title),
                    value = "${activeTreaties.size}",
                    accent = OrbeColors.AccentEmerald,
                    modifier = Modifier.weight(1f)
                )
                IosCompactKpiTile(
                    label = stringResource(R.string.diplo_pending_title),
                    value = "${openProposals.size}",
                    accent = OrbeColors.AccentGold,
                    modifier = Modifier.weight(1f)
                )
            }
            if (topRelations.isEmpty()) {
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = OrbeColors.IosWidgetTile,
                    border = BorderStroke(0.8.dp, OrbeColors.IosGlassHairline.copy(alpha = 0.45f)),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = stringResource(R.string.diplo_relations_empty),
                        style = MaterialTheme.typography.bodyMedium.copy(fontSize = 11.sp),
                        color = OrbeColors.TextSecondary,
                        modifier = Modifier.padding(10.dp)
                    )
                }
            } else {
                topRelations.forEach { rel ->
                    val otherId = rel.otherCountry(playerSim.countryId)
                    val otherName = gameState.countries[otherId]?.displayName ?: otherId
                    Surface(
                        onClick = { onSelectCountryOnMap(otherId) },
                        shape = RoundedCornerShape(12.dp),
                        color = OrbeColors.IosWidgetTile,
                        border = BorderStroke(0.8.dp, OrbeColors.IosGlassHairline.copy(alpha = 0.45f)),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                modifier = Modifier.weight(1f)
                            ) {
                                Icon(
                                    imageVector = Icons.Outlined.Public,
                                    contentDescription = null,
                                    tint = OrbeColors.AccentGold,
                                    modifier = Modifier.size(14.dp)
                                )
                                Text(
                                    text = otherName,
                                    style = MaterialTheme.typography.labelLarge.copy(fontSize = 12.sp),
                                    color = OrbeColors.TextPrimary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            Text(
                                text = "${rel.status.labelPt} · ${DiplomacyConfig.formatOpinion(rel.opinionToward(playerSim.countryId))}",
                                style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.5.sp),
                                color = OrbeColors.AccentGold
                            )
                        }
                    }
                }
            }
        }

        IosPagerBar(
            currentPage = page,
            totalPages = 2,
            onPageChange = { page = it },
            testTagPrefix = "gov_soc_diplo"
        )
    }
}

@Composable
internal fun CompactMinistryWidgetRow(
    ministryId: MinistryId,
    countrySim: CountrySimState,
    onExecuteDecision: (PresidentialDecisionRequest) -> Unit
) {
    val state = countrySim.government.ministryState(ministryId)
    val currentPriority = state?.priority ?: MinistryPriority.NORMAL
    val budget = state?.allocatedBudgetMonthly ?: 0.0

    Surface(
        shape = RoundedCornerShape(14.dp),
        color = OrbeColors.IosWidgetTile,
        border = BorderStroke(0.9.dp, OrbeColors.IosGlassHairline.copy(alpha = 0.5f)),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("ministry_card_${ministryId.stableId}")
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 9.dp, vertical = 6.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = ministryId.namePt,
                    style = MaterialTheme.typography.labelLarge.copy(fontSize = 11.5.sp, fontWeight = FontWeight.SemiBold),
                    color = OrbeColors.TextPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                Text(
                    text = "${EconomyConfig.formatOrbes(budget)}/m",
                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.5.sp, fontWeight = FontWeight.Bold),
                    color = OrbeColors.AccentGold
                )
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                MinistryPriority.entries.forEach { priority ->
                    val selected = currentPriority == priority
                    Surface(
                        onClick = {
                            if (!selected) {
                                onExecuteDecision(
                                    PresidentialDecisionRequest.SetMinistryPriority(
                                        ministryId = ministryId.stableId,
                                        priority = priority,
                                        decisionKey = "prio_${ministryId.stableId}_${priority.name}_${UUID.randomUUID()}"
                                    )
                                )
                            }
                        },
                        shape = RoundedCornerShape(8.dp),
                        color = if (selected) OrbeColors.AccentGold.copy(alpha = 0.24f) else OrbeColors.InputSurface,
                        border = BorderStroke(
                            0.85.dp,
                            if (selected) OrbeColors.AccentGold else OrbeColors.PanelBorder.copy(alpha = 0.45f)
                        ),
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 30.dp)
                            .testTag("ministry_prio_${ministryId.stableId}_${priority.name}")
                    ) {
                        Box(contentAlignment = Alignment.Center, modifier = Modifier.padding(vertical = 4.dp)) {
                            Text(
                                text = priority.labelPt,
                                style = MaterialTheme.typography.labelSmall.copy(
                                    fontSize = 10.sp,
                                    fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium
                                ),
                                color = if (selected) OrbeColors.AccentGold else OrbeColors.TextSecondary
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
internal fun CompactPolicyWidgetCard(
    policy: PublicPolicyDefinition,
    countrySim: CountrySimState,
    onExecuteDecision: (PresidentialDecisionRequest) -> Unit
) {
    val active = countrySim.government.activePolicies.firstOrNull { it.policyId == policy.policyId }
    val validation = remember(policy.policyId, countrySim) {
        GovernmentCatalog.validateActivation(policy, countrySim)
    }

    Surface(
        shape = RoundedCornerShape(14.dp),
        color = OrbeColors.IosWidgetTile,
        border = BorderStroke(
            0.9.dp,
            if (active != null) OrbeColors.AccentEmerald.copy(alpha = 0.72f)
            else OrbeColors.IosGlassHairline.copy(alpha = 0.45f)
        ),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("focused_policy_${policy.policyId}")
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 9.dp, vertical = 6.dp),
            verticalArrangement = Arrangement.spacedBy(3.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = policy.namePt,
                    style = MaterialTheme.typography.labelLarge.copy(fontSize = 11.5.sp, fontWeight = FontWeight.SemiBold),
                    color = if (active != null) OrbeColors.AccentEmerald else OrbeColors.TextPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                if (active != null) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(3.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Filled.CheckCircle,
                            contentDescription = null,
                            tint = OrbeColors.AccentEmerald,
                            modifier = Modifier.size(12.dp)
                        )
                        Text(
                            text = active.remainingMonths?.let { "${it}m" }
                                ?: stringResource(R.string.gov_policy_continuous),
                            style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.5.sp),
                            color = OrbeColors.AccentEmerald
                        )
                    }
                }
            }

            Text(
                text = policy.effects.summaryPt,
                style = MaterialTheme.typography.bodyMedium.copy(fontSize = 10.sp, lineHeight = 13.sp),
                color = OrbeColors.TextMeta,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = if (active != null) {
                        "Rec. ${EconomyConfig.formatOrbes(active.monthlyRecurringCost)}/m"
                    } else {
                        "Ini. ${EconomyConfig.formatOrbes(validation.costQuote.upfrontCost)} · ${EconomyConfig.formatOrbes(validation.costQuote.monthlyRecurringCost)}/m"
                    },
                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.5.sp),
                    color = OrbeColors.TextSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )

                if (active != null && policy.canBeDeactivatedEarly) {
                    OutlinedButton(
                        onClick = {
                            onExecuteDecision(
                                PresidentialDecisionRequest.DeactivatePolicy(
                                    policyId = policy.policyId,
                                    decisionKey = "deact_${policy.policyId}_${UUID.randomUUID()}"
                                )
                            )
                        },
                        shape = RoundedCornerShape(8.dp),
                        border = BorderStroke(0.9.dp, OrbeColors.IosCoral.copy(alpha = 0.7f)),
                        colors = ButtonDefaults.outlinedButtonColors(contentColor = OrbeColors.IosCoral),
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 1.dp),
                        modifier = Modifier
                            .heightIn(min = 30.dp)
                            .testTag("policy_deactivate_${policy.policyId}")
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.Cancel,
                            contentDescription = null,
                            modifier = Modifier.size(12.dp)
                        )
                        Spacer(Modifier.width(3.dp))
                        Text(
                            text = stringResource(R.string.gov_action_deactivate),
                            style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp, fontWeight = FontWeight.SemiBold)
                        )
                    }
                } else if (active == null) {
                    Button(
                        onClick = {
                            onExecuteDecision(
                                PresidentialDecisionRequest.ActivatePolicy(
                                    policyId = policy.policyId,
                                    decisionKey = "act_${policy.policyId}_${UUID.randomUUID()}"
                                )
                            )
                        },
                        enabled = validation.canActivate,
                        shape = RoundedCornerShape(8.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = OrbeColors.AccentGold,
                            contentColor = Color(0xFF171206),
                            disabledContainerColor = OrbeColors.InputSurface,
                            disabledContentColor = OrbeColors.TextSecondary
                        ),
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 1.dp),
                        modifier = Modifier
                            .heightIn(min = 30.dp)
                            .testTag("policy_activate_${policy.policyId}")
                    ) {
                        Text(
                            text = stringResource(R.string.hud_action_enact_policy),
                            style = MaterialTheme.typography.labelSmall.copy(
                                fontSize = 10.sp,
                                fontWeight = FontWeight.Bold
                            )
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun CompactProgressRow(
    label: String,
    value: Double,
    invertColor: Boolean = false
) {
    val clamped = value.coerceIn(0.0, 100.0)
    val barColor = if (invertColor) {
        when {
            clamped <= 15.0 -> OrbeColors.AccentEmerald
            clamped <= 30.0 -> OrbeColors.AccentGold
            else -> OrbeColors.IosCoral
        }
    } else {
        govMetricColor(clamped)
    }
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                color = OrbeColors.TextMeta
            )
            Text(
                text = "${clamped.roundToInt()}%",
                style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp, fontWeight = FontWeight.Bold),
                color = barColor
            )
        }
        LinearProgressIndicator(
            progress = { (clamped / 100.0).toFloat() },
            color = barColor,
            trackColor = OrbeColors.PanelBorder.copy(alpha = 0.35f),
            modifier = Modifier
                .fillMaxWidth()
                .height(4.dp)
                .clip(RoundedCornerShape(4.dp))
        )
    }
}

private fun govMetricColor(value: Double): Color = when {
    value >= 62.0 -> OrbeColors.AccentEmerald
    value >= 42.0 -> OrbeColors.AccentGold
    else -> OrbeColors.IosCoral
}
