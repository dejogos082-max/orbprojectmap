package com.example.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.R
import com.example.simulation.CountrySimState
import com.example.simulation.PoliticalConfig
import com.example.simulation.PoliticalHistoryEntry
import com.example.simulation.PoliticalSystem
import com.example.simulation.SocialGroupId
import com.example.ui.theme.OrbeColors
import java.util.Locale
import kotlin.math.abs

private val PolAlertCoral = Color(0xFFE57373)
private val PolStabilityTeal = Color(0xFF34D399)
private val PolTrustSky = Color(0xFF7AB8F5)

/**
 * Stage 5 "Política" sub-tab displayed inside the existing CountryGovernmentTab.
 * Shows Approval, Stability, Trust, Legitimacy, 3 Social Groups, Governance Effects,
 * real calculated monthly drivers, and compact historical evolution.
 */
@Composable
fun CountryPoliticsSubTab(
    countrySim: CountrySimState,
    modifier: Modifier = Modifier
) {
    val pol = countrySim.government.political
    val trends = pol.trends
    val governance = PoliticalSystem.computeGovernanceModifiers(pol)

    Column(
        modifier = modifier
            .fillMaxWidth()
            .testTag("country_politics_subtab"),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        // 1) Core 4 indicators (2x2 grid with live monthly trend badges)
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            PoliticalKpiTile(
                label = stringResource(R.string.gov_approval),
                value = pol.approvalRating,
                delta = trends.approvalDelta,
                testTag = "pol_approval_tile",
                modifier = Modifier.weight(1f)
            )
            PoliticalKpiTile(
                label = stringResource(R.string.gov_stability),
                value = pol.stability,
                delta = trends.stabilityDelta,
                testTag = "pol_stability_tile",
                modifier = Modifier.weight(1f)
            )
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            PoliticalKpiTile(
                label = stringResource(R.string.pol_trust),
                value = pol.governmentTrust,
                delta = trends.trustDelta,
                testTag = "pol_trust_tile",
                modifier = Modifier.weight(1f)
            )
            PoliticalKpiTile(
                label = stringResource(R.string.pol_legitimacy),
                value = pol.institutionalLegitimacy,
                delta = trends.legitimacyDelta,
                testTag = "pol_legitimacy_tile",
                modifier = Modifier.weight(1f)
            )
        }

        // 2) Approval by 3 Social Groups
        Surface(
            shape = RoundedCornerShape(10.dp),
            color = OrbeColors.InputSurface,
            border = BorderStroke(1.dp, OrbeColors.PanelBorder.copy(alpha = 0.45f)),
            modifier = Modifier.testTag("pol_social_groups_card")
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 10.dp, vertical = 7.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Text(
                    text = stringResource(R.string.pol_groups_title),
                    style = MaterialTheme.typography.labelLarge.copy(fontSize = 11.5.sp),
                    color = OrbeColors.TextPrimary
                )
                SocialGroupMeterRow(
                    label = "${SocialGroupId.WORKERS.labelPt} (45%)",
                    value = pol.groupApprovals.workers,
                    delta = trends.workersDelta
                )
                SocialGroupMeterRow(
                    label = "${SocialGroupId.MIDDLE_CLASS.labelPt} (35%)",
                    value = pol.groupApprovals.middleClass,
                    delta = trends.middleClassDelta
                )
                SocialGroupMeterRow(
                    label = "${SocialGroupId.PRODUCTIVE_SECTOR.labelPt} (20%)",
                    value = pol.groupApprovals.productiveSector,
                    delta = trends.productiveSectorDelta
                )
            }
        }

        // 3) Practical Governance Consequences (bounded, transparent)
        Surface(
            shape = RoundedCornerShape(10.dp),
            color = OrbeColors.InputSurface,
            border = BorderStroke(1.dp, OrbeColors.PanelBorder.copy(alpha = 0.45f)),
            modifier = Modifier.testTag("pol_governance_effects_card")
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 10.dp, vertical = 7.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = stringResource(R.string.pol_governance_title),
                        style = MaterialTheme.typography.labelLarge.copy(fontSize = 11.5.sp),
                        color = OrbeColors.TextPrimary
                    )
                    val badgeColor = when (governance.statusLabelPt) {
                        "Forte" -> OrbeColors.AccentEmerald
                        "Equilibrada" -> OrbeColors.AccentGold
                        else -> PolAlertCoral
                    }
                    Text(
                        text = governance.statusLabelPt,
                        style = MaterialTheme.typography.labelSmall.copy(
                            fontSize = 10.5.sp,
                            fontWeight = FontWeight.SemiBold
                        ),
                        color = badgeColor
                    )
                }

                val upfrontText = PoliticalConfig.formatMultiplier(governance.policyUpfrontCostMultiplier)
                val upfrontColor = when {
                    governance.policyUpfrontCostMultiplier > 1.01 -> PolAlertCoral
                    governance.policyUpfrontCostMultiplier < 0.99 -> OrbeColors.AccentEmerald
                    else -> OrbeColors.TextMeta
                }
                GovernanceEffectLine(
                    label = stringResource(R.string.pol_gov_policy_upfront_label),
                    value = upfrontText,
                    valueColor = upfrontColor
                )

                val adminPct = (governance.adminCostMultiplier - 1.0) * 100.0
                val compPct = governance.revenueComplianceDelta * 100.0
                val adminSummary = if (abs(adminPct) < 0.15 && abs(compPct) < 0.05) {
                    stringResource(R.string.pol_gov_admin_normal)
                } else {
                    val aSign = if (adminPct > 0.0) "+" else ""
                    val cSign = if (compPct > 0.0) "+" else ""
                    "${aSign}${String.format(Locale.US, "%.1f", adminPct).replace('.', ',')}% custo · " +
                        "${cSign}${String.format(Locale.US, "%.1f", compPct).replace('.', ',')}% arrec."
                }
                val adminColor = when {
                    adminPct > 0.2 -> PolAlertCoral
                    adminPct < -0.2 -> OrbeColors.AccentEmerald
                    else -> OrbeColors.TextMeta
                }
                GovernanceEffectLine(
                    label = stringResource(R.string.pol_gov_admin_eff_label),
                    value = adminSummary,
                    valueColor = adminColor
                )
            }
        }

        // 4) Real Calculated Factors Explaining Recent Changes
        Surface(
            shape = RoundedCornerShape(10.dp),
            color = OrbeColors.InputSurface,
            border = BorderStroke(1.dp, OrbeColors.PanelBorder.copy(alpha = 0.45f)),
            modifier = Modifier.testTag("pol_recent_factors_card")
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 10.dp, vertical = 7.dp),
                verticalArrangement = Arrangement.spacedBy(5.dp)
            ) {
                Text(
                    text = stringResource(R.string.pol_factors_title),
                    style = MaterialTheme.typography.labelLarge.copy(fontSize = 11.5.sp),
                    color = OrbeColors.TextPrimary
                )
                if (pol.recentFactors.isEmpty()) {
                    Text(
                        text = stringResource(R.string.pol_factors_empty),
                        style = MaterialTheme.typography.bodyMedium.copy(fontSize = 10.5.sp, lineHeight = 14.sp),
                        color = OrbeColors.TextSecondary
                    )
                } else {
                    pol.recentFactors.forEach { factor ->
                        val impactColor = if (factor.impact >= 0.0) OrbeColors.AccentEmerald else PolAlertCoral
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = factor.labelPt,
                                    style = MaterialTheme.typography.bodyMedium.copy(fontSize = 11.sp),
                                    color = OrbeColors.TextPrimary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = "${factor.target.shortLabelPt} · ${PoliticalConfig.formatYearMonthPt(factor.yearMonth)}",
                                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.5.sp),
                                    color = OrbeColors.TextSecondary
                                )
                            }
                            Text(
                                text = PoliticalConfig.formatSignedDelta(factor.impact),
                                style = MaterialTheme.typography.labelSmall.copy(
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.SemiBold
                                ),
                                color = impactColor
                            )
                        }
                    }
                }
            }
        }

        // 5) Political Trend Sparkline & Compact History
        if (pol.history.isNotEmpty()) {
            Surface(
                shape = RoundedCornerShape(10.dp),
                color = OrbeColors.InputSurface,
                border = BorderStroke(1.dp, OrbeColors.PanelBorder.copy(alpha = 0.45f)),
                modifier = Modifier.testTag("pol_history_card")
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 10.dp, vertical = 7.dp),
                    verticalArrangement = Arrangement.spacedBy(5.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = stringResource(R.string.pol_history_title),
                            style = MaterialTheme.typography.labelLarge.copy(fontSize = 11.5.sp),
                            color = OrbeColors.TextPrimary
                        )
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            LegendDot(color = OrbeColors.AccentGold, label = stringResource(R.string.gov_approval))
                            LegendDot(color = PolStabilityTeal, label = stringResource(R.string.gov_stability))
                        }
                    }

                    PoliticalDualSparkline(
                        history = pol.history,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(34.dp)
                    )

                    val recentRows = pol.history.takeLast(4).reversed()
                    if (recentRows.size > 1 || (recentRows.size == 1 && abs(recentRows[0].approvalDelta) >= 0.05)) {
                        HorizontalDivider(color = OrbeColors.PanelBorder.copy(alpha = 0.35f))
                        recentRows.forEach { entry ->
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = "${PoliticalConfig.formatYearMonthPt(entry.yearMonth)} · ${entry.primaryCausePt}",
                                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                                    color = OrbeColors.TextSecondary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f)
                                )
                                val appTxt = PoliticalConfig.formatSignedDelta(entry.approvalDelta)
                                val stabTxt = PoliticalConfig.formatSignedDelta(entry.stabilityDelta)
                                Text(
                                    text = "A $appTxt · E $stabTxt",
                                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.5.sp),
                                    color = OrbeColors.TextMeta
                                )
                            }
                        }
                    }
                }
            }
        }

        // Transparent provenance footer
        Text(
            text = pol.dataOrigin,
            style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.5.sp),
            color = OrbeColors.TextSecondary.copy(alpha = 0.72f)
        )
    }
}

@Composable
private fun PoliticalKpiTile(
    label: String,
    value: Double,
    delta: Double,
    testTag: String,
    modifier: Modifier = Modifier
) {
    val clamped = value.coerceIn(0.0, 100.0)
    val barColor = scoreColor(clamped)
    val (trendSymbol, trendColor) = trendStyle(delta)

    Surface(
        shape = RoundedCornerShape(9.dp),
        color = OrbeColors.InputSurface,
        border = BorderStroke(1.dp, OrbeColors.PanelBorder.copy(alpha = 0.45f)),
        modifier = modifier.testTag(testTag)
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 9.dp, vertical = 6.dp),
            verticalArrangement = Arrangement.spacedBy(3.dp)
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                color = OrbeColors.TextSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = PoliticalConfig.formatIndex(clamped),
                    style = MaterialTheme.typography.labelLarge.copy(
                        fontSize = 12.5.sp,
                        fontWeight = FontWeight.SemiBold
                    ),
                    color = barColor
                )
                Text(
                    text = "$trendSymbol ${PoliticalConfig.formatSignedDelta(delta)}",
                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.8.sp),
                    color = trendColor
                )
            }
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(4.dp)
                    .clip(RoundedCornerShape(3.dp))
                    .background(OrbeColors.PanelBorder.copy(alpha = 0.4f))
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth((clamped / 100.0).toFloat().coerceIn(0.02f, 1f))
                        .fillMaxHeight()
                        .clip(RoundedCornerShape(3.dp))
                        .background(barColor)
                )
            }
        }
    }
}

@Composable
private fun SocialGroupMeterRow(
    label: String,
    value: Double,
    delta: Double
) {
    val clamped = value.coerceIn(0.0, 100.0)
    val barColor = scoreColor(clamped)
    val (trendSymbol, trendColor) = trendStyle(delta)

    Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.bodyMedium.copy(fontSize = 11.sp),
                color = OrbeColors.TextSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )
            Row(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "$trendSymbol ${PoliticalConfig.formatSignedDelta(delta)}",
                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.8.sp),
                    color = trendColor
                )
                Text(
                    text = PoliticalConfig.formatIndex(clamped),
                    style = MaterialTheme.typography.labelSmall.copy(
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Medium
                    ),
                    color = barColor
                )
            }
        }
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(5.dp)
                .clip(RoundedCornerShape(3.dp))
                .background(OrbeColors.PanelBorder.copy(alpha = 0.4f))
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth((clamped / 100.0).toFloat().coerceIn(0.02f, 1f))
                    .fillMaxHeight()
                    .clip(RoundedCornerShape(3.dp))
                    .background(barColor)
            )
        }
    }
}

@Composable
private fun GovernanceEffectLine(
    label: String,
    value: String,
    valueColor: Color
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodyMedium.copy(fontSize = 10.5.sp),
            color = OrbeColors.TextSecondary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f)
        )
        Text(
            text = value,
            style = MaterialTheme.typography.labelSmall.copy(
                fontSize = 10.5.sp,
                fontWeight = FontWeight.Medium
            ),
            color = valueColor,
            maxLines = 1
        )
    }
}

@Composable
private fun LegendDot(color: Color, label: String) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(3.dp)
    ) {
        Box(
            modifier = Modifier
                .size(6.dp)
                .clip(CircleShape)
                .background(color)
        )
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.5.sp),
            color = OrbeColors.TextSecondary
        )
    }
}

@Composable
private fun PoliticalDualSparkline(
    history: List<PoliticalHistoryEntry>,
    modifier: Modifier = Modifier
) {
    val approvalColor = OrbeColors.AccentGold
    val stabilityColor = PolStabilityTeal
    val gridColor = OrbeColors.PanelBorder.copy(alpha = 0.4f)

    Canvas(modifier = modifier.background(Color.Transparent)) {
        val w = size.width
        val h = size.height
        if (w <= 2f || h <= 2f || history.isEmpty()) return@Canvas

        drawLine(
            color = gridColor,
            start = Offset(0f, h * 0.5f),
            end = Offset(w, h * 0.5f),
            strokeWidth = 1f
        )

        val padY = 4f
        val drawH = (h - padY * 2f).coerceAtLeast(1f)

        if (history.size == 1) {
            val yApp = padY + (1f - (history[0].approval / 100.0).toFloat().coerceIn(0f, 1f)) * drawH
            val yStab = padY + (1f - (history[0].stability / 100.0).toFloat().coerceIn(0f, 1f)) * drawH
            drawCircle(color = stabilityColor, radius = 3.2f, center = Offset(w * 0.5f, yStab))
            drawCircle(color = approvalColor, radius = 3.2f, center = Offset(w * 0.5f, yApp))
            return@Canvas
        }

        val appPath = Path()
        val stabPath = Path()
        history.forEachIndexed { idx, rec ->
            val x = (idx.toFloat() / (history.size - 1).toFloat()) * w
            val yApp = padY + (1f - (rec.approval / 100.0).toFloat().coerceIn(0f, 1f)) * drawH
            val yStab = padY + (1f - (rec.stability / 100.0).toFloat().coerceIn(0f, 1f)) * drawH
            if (idx == 0) {
                appPath.moveTo(x, yApp)
                stabPath.moveTo(x, yStab)
            } else {
                appPath.lineTo(x, yApp)
                stabPath.lineTo(x, yStab)
            }
        }
        drawPath(path = stabPath, color = stabilityColor, style = Stroke(width = 2.0f, cap = StrokeCap.Round))
        drawPath(path = appPath, color = approvalColor, style = Stroke(width = 2.2f, cap = StrokeCap.Round))
    }
}

private fun scoreColor(value: Double): Color = when {
    value >= 62.0 -> OrbeColors.AccentEmerald
    value >= 40.0 -> OrbeColors.AccentGold
    else -> PolAlertCoral
}

private fun trendStyle(delta: Double): Pair<String, Color> = when {
    delta >= 0.05 -> "▲" to OrbeColors.AccentEmerald
    delta <= -0.05 -> "▼" to PolAlertCoral
    else -> "•" to OrbeColors.TextSecondary
}
