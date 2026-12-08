package com.example.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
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
import com.example.simulation.AgeGroupDistribution
import com.example.simulation.CountrySimState
import com.example.simulation.MonthlyPopulationRecord
import com.example.simulation.PopulationConfig
import com.example.ui.theme.OrbeColors

private val SocietyAlertCoral = Color(0xFFE57373)
private val SocietyAgeYoungColor = Color(0xFF34D399)
private val SocietyAgeWorkingColor = OrbeColors.AccentGold
private val SocietyAgeElderlyColor = Color(0xFF7AB8F5)

/**
 * Compact scrollable Stage 4 Population, Demographics & Society tab
 * rendered inside the selected country card.
 */
@Composable
fun CountrySocietyTab(
    countrySim: CountrySimState,
    modifier: Modifier = Modifier
) {
    val pop = countrySim.populationState
    val scrollState = rememberScrollState()
    val netNatural = pop.birthsPerPeriod - pop.deathsPerPeriod

    Column(
        modifier = modifier
            .fillMaxWidth()
            .heightIn(max = 270.dp)
            .verticalScroll(scrollState)
            .testTag("country_society_tab"),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        // Row 1: Total Population + Annual Growth | Monthly Vital Dynamics
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            SocietyStatTile(
                label = stringResource(R.string.soc_total_population),
                value = PopulationConfig.formatPopulation(pop.totalPopulation),
                subValue = "${stringResource(R.string.soc_annual_growth)} ${PopulationConfig.formatPercent(pop.populationGrowthRate, signed = true)}",
                subColor = if (pop.populationGrowthRate >= 0.0) OrbeColors.AccentEmerald else SocietyAlertCoral,
                modifier = Modifier
                    .weight(1f)
                    .testTag("society_total_population_tile")
            )
            SocietyStatTile(
                label = stringResource(R.string.soc_monthly_vitals),
                value = "+${PopulationConfig.formatPopulation(pop.birthsPerPeriod)} / -${PopulationConfig.formatPopulation(pop.deathsPerPeriod)}",
                subValue = "${stringResource(R.string.soc_natural_balance)} ${PopulationConfig.formatSignedCount(netNatural)}",
                subColor = if (netNatural >= 0L) OrbeColors.AccentEmerald else SocietyAlertCoral,
                modifier = Modifier
                    .weight(1f)
                    .testTag("society_vitals_tile")
            )
        }

        // Age Group Distribution (0-14, 15-64, 65+)
        AgeDistributionCard(ageGroups = pop.ageGroups)

        // Labor Force, Employment & Unemployment
        Surface(
            shape = RoundedCornerShape(10.dp),
            color = OrbeColors.InputSurface,
            border = BorderStroke(1.dp, OrbeColors.PanelBorder.copy(alpha = 0.45f)),
            modifier = Modifier.testTag("society_labor_card")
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
                        text = stringResource(R.string.soc_labor_title),
                        style = MaterialTheme.typography.labelLarge.copy(fontSize = 11.5.sp),
                        color = OrbeColors.TextPrimary
                    )
                    Text(
                        text = "${PopulationConfig.formatPopulation(pop.laborForce)} (${stringResource(R.string.soc_participation_short)} ${PopulationConfig.formatPercent(pop.laborParticipationRate)})",
                        style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.5.sp),
                        color = OrbeColors.TextSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    LaborMiniTile(
                        label = stringResource(R.string.soc_employed),
                        count = PopulationConfig.formatPopulation(pop.employedPopulation),
                        rate = PopulationConfig.formatPercent(pop.employmentRate),
                        accent = OrbeColors.AccentEmerald,
                        modifier = Modifier.weight(1f)
                    )
                    val unempColor = when {
                        pop.unemploymentRate <= 0.075 -> OrbeColors.AccentEmerald
                        pop.unemploymentRate <= 0.145 -> OrbeColors.AccentGold
                        else -> SocietyAlertCoral
                    }
                    LaborMiniTile(
                        label = stringResource(R.string.soc_unemployed),
                        count = PopulationConfig.formatPopulation(pop.unemployedPopulation),
                        rate = PopulationConfig.formatPercent(pop.unemploymentRate),
                        accent = unempColor,
                        modifier = Modifier.weight(1f)
                    )
                }
            }
        }

        // Social Indicators (0-100 bounded bars)
        Surface(
            shape = RoundedCornerShape(10.dp),
            color = OrbeColors.InputSurface,
            border = BorderStroke(1.dp, OrbeColors.PanelBorder.copy(alpha = 0.45f)),
            modifier = Modifier.testTag("society_indicators_card")
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 10.dp, vertical = 7.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Text(
                    text = stringResource(R.string.soc_indicators_title),
                    style = MaterialTheme.typography.labelLarge.copy(fontSize = 11.5.sp),
                    color = OrbeColors.TextPrimary
                )
                SocialMeterRow(
                    label = stringResource(R.string.soc_health),
                    valueText = PopulationConfig.formatIndex(pop.healthIndex),
                    fraction = (pop.healthIndex / 100.0).toFloat().coerceIn(0f, 1f),
                    barColor = indexColor(pop.healthIndex)
                )
                SocialMeterRow(
                    label = stringResource(R.string.soc_education),
                    valueText = PopulationConfig.formatIndex(pop.educationIndex),
                    fraction = (pop.educationIndex / 100.0).toFloat().coerceIn(0f, 1f),
                    barColor = indexColor(pop.educationIndex)
                )
                SocialMeterRow(
                    label = stringResource(R.string.soc_living_standard),
                    valueText = PopulationConfig.formatIndex(pop.livingStandardIndex),
                    fraction = (pop.livingStandardIndex / 100.0).toFloat().coerceIn(0f, 1f),
                    barColor = indexColor(pop.livingStandardIndex)
                )
                SocialMeterRow(
                    label = stringResource(R.string.soc_poverty),
                    valueText = PopulationConfig.formatPovertyPercent(pop.povertyRate),
                    fraction = (pop.povertyRate / 100.0).toFloat().coerceIn(0f, 1f),
                    barColor = povertyColor(pop.povertyRate)
                )
            }
        }

        // Migration status row (disabled by default with conservative structure ready)
        Surface(
            shape = RoundedCornerShape(10.dp),
            color = OrbeColors.InputSurface,
            border = BorderStroke(1.dp, OrbeColors.PanelBorder.copy(alpha = 0.4f))
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 10.dp, vertical = 6.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = stringResource(R.string.soc_migration_label),
                    style = MaterialTheme.typography.labelLarge.copy(fontSize = 11.sp),
                    color = OrbeColors.TextPrimary
                )
                val migrationStatus = if (!pop.migrationEnabled) {
                    stringResource(R.string.soc_migration_disabled_zero)
                } else {
                    "${PopulationConfig.formatSignedCount(pop.migrationBalance)}/mês"
                }
                val migrationColor = when {
                    !pop.migrationEnabled -> OrbeColors.TextSecondary
                    pop.migrationBalance > 0L -> OrbeColors.AccentEmerald
                    pop.migrationBalance < 0L -> SocietyAlertCoral
                    else -> OrbeColors.TextSecondary
                }
                Text(
                    text = migrationStatus,
                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.5.sp),
                    color = migrationColor,
                    maxLines = 1
                )
            }
        }

        // Demographic History Sparkline (up to 60 months)
        if (pop.history.isNotEmpty()) {
            Surface(
                shape = RoundedCornerShape(10.dp),
                color = OrbeColors.InputSurface,
                border = BorderStroke(1.dp, OrbeColors.PanelBorder.copy(alpha = 0.45f))
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 10.dp, vertical = 7.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            text = stringResource(R.string.soc_history_title),
                            style = MaterialTheme.typography.labelLarge.copy(fontSize = 11.5.sp),
                            color = OrbeColors.TextPrimary
                        )
                        Text(
                            text = "${pop.history.size} ${if (pop.history.size == 1) "mês" else "meses"}",
                            style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                            color = OrbeColors.TextSecondary
                        )
                    }
                    PopulationSparkline(
                        history = pop.history,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(32.dp)
                    )
                }
            }
        }

        // Transparent provenance footer
        Text(
            text = pop.dataSource,
            style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.5.sp, lineHeight = 13.sp),
            color = OrbeColors.TextSecondary.copy(alpha = 0.72f)
        )
        Spacer(Modifier.height(2.dp))
    }
}

@Composable
private fun AgeDistributionCard(ageGroups: AgeGroupDistribution) {
    val youngWeight = ageGroups.share0to14.toFloat().coerceAtLeast(0.01f)
    val workingWeight = ageGroups.share15to64.toFloat().coerceAtLeast(0.01f)
    val elderlyWeight = ageGroups.share65Plus.toFloat().coerceAtLeast(0.01f)

    Surface(
        shape = RoundedCornerShape(10.dp),
        color = OrbeColors.InputSurface,
        border = BorderStroke(1.dp, OrbeColors.PanelBorder.copy(alpha = 0.45f)),
        modifier = Modifier.testTag("society_age_groups_card")
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 10.dp, vertical = 7.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Text(
                text = stringResource(R.string.soc_age_distribution_title),
                style = MaterialTheme.typography.labelLarge.copy(fontSize = 11.5.sp),
                color = OrbeColors.TextPrimary
            )

            // Segmented proportional bar
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(8.dp)
                    .clip(RoundedCornerShape(4.dp))
                    .background(OrbeColors.PanelBorder.copy(alpha = 0.35f)),
                horizontalArrangement = Arrangement.spacedBy(1.5.dp)
            ) {
                Box(
                    modifier = Modifier
                        .weight(youngWeight)
                        .fillMaxHeight()
                        .background(SocietyAgeYoungColor)
                )
                Box(
                    modifier = Modifier
                        .weight(workingWeight)
                        .fillMaxHeight()
                        .background(SocietyAgeWorkingColor)
                )
                Box(
                    modifier = Modifier
                        .weight(elderlyWeight)
                        .fillMaxHeight()
                        .background(SocietyAgeElderlyColor)
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                AgeLegendColumn(
                    dotColor = SocietyAgeYoungColor,
                    bandLabel = stringResource(R.string.soc_age_0_14),
                    share = PopulationConfig.formatPercent(ageGroups.share0to14),
                    count = PopulationConfig.formatPopulation(ageGroups.age0to14),
                    modifier = Modifier.weight(1f)
                )
                AgeLegendColumn(
                    dotColor = SocietyAgeWorkingColor,
                    bandLabel = stringResource(R.string.soc_age_15_64),
                    share = PopulationConfig.formatPercent(ageGroups.share15to64),
                    count = PopulationConfig.formatPopulation(ageGroups.age15to64),
                    modifier = Modifier.weight(1f)
                )
                AgeLegendColumn(
                    dotColor = SocietyAgeElderlyColor,
                    bandLabel = stringResource(R.string.soc_age_65_plus),
                    share = PopulationConfig.formatPercent(ageGroups.share65Plus),
                    count = PopulationConfig.formatPopulation(ageGroups.age65Plus),
                    modifier = Modifier.weight(1f)
                )
            }
        }
    }
}

@Composable
private fun AgeLegendColumn(
    dotColor: Color,
    bandLabel: String,
    share: String,
    count: String,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier,
        verticalArrangement = Arrangement.spacedBy(1.dp)
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(6.dp)
                    .clip(CircleShape)
                    .background(dotColor)
            )
            Text(
                text = bandLabel,
                style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                color = OrbeColors.TextSecondary,
                maxLines = 1
            )
        }
        Text(
            text = share,
            style = MaterialTheme.typography.labelLarge.copy(
                fontSize = 11.5.sp,
                fontWeight = FontWeight.SemiBold
            ),
            color = OrbeColors.TextPrimary,
            maxLines = 1
        )
        Text(
            text = count,
            style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.5.sp),
            color = OrbeColors.TextSecondary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
private fun SocietyStatTile(
    label: String,
    value: String,
    subValue: String,
    subColor: Color,
    modifier: Modifier = Modifier
) {
    Surface(
        shape = RoundedCornerShape(9.dp),
        color = OrbeColors.InputSurface,
        border = BorderStroke(1.dp, OrbeColors.PanelBorder.copy(alpha = 0.45f)),
        modifier = modifier
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 9.dp, vertical = 6.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                color = OrbeColors.TextSecondary,
                maxLines = 1
            )
            Text(
                text = value,
                style = MaterialTheme.typography.labelLarge.copy(
                    fontSize = 12.5.sp,
                    fontWeight = FontWeight.SemiBold
                ),
                color = OrbeColors.TextPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = subValue,
                style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.8.sp),
                color = subColor,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun LaborMiniTile(
    label: String,
    count: String,
    rate: String,
    accent: Color,
    modifier: Modifier = Modifier
) {
    Surface(
        shape = RoundedCornerShape(8.dp),
        color = OrbeColors.PanelSurface.copy(alpha = 0.55f),
        border = BorderStroke(1.dp, OrbeColors.PanelBorder.copy(alpha = 0.35f)),
        modifier = modifier
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 5.dp),
            verticalArrangement = Arrangement.spacedBy(1.dp)
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                color = OrbeColors.TextSecondary,
                maxLines = 1
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = rate,
                    style = MaterialTheme.typography.labelLarge.copy(
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold
                    ),
                    color = accent,
                    maxLines = 1
                )
                Text(
                    text = count,
                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                    color = OrbeColors.TextMeta,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

@Composable
private fun SocialMeterRow(
    label: String,
    valueText: String,
    fraction: Float,
    barColor: Color
) {
    Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.bodyMedium.copy(fontSize = 11.sp),
                color = OrbeColors.TextSecondary
            )
            Text(
                text = valueText,
                style = MaterialTheme.typography.labelSmall.copy(
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Medium
                ),
                color = barColor
            )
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
                    .fillMaxWidth(fraction.coerceIn(0.02f, 1f))
                    .fillMaxHeight()
                    .clip(RoundedCornerShape(3.dp))
                    .background(barColor)
            )
        }
    }
}

@Composable
private fun PopulationSparkline(
    history: List<MonthlyPopulationRecord>,
    modifier: Modifier = Modifier
) {
    val lineColor = SocietyAgeYoungColor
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

        if (history.size == 1) {
            drawCircle(
                color = lineColor,
                radius = 3.5f,
                center = Offset(w * 0.5f, h * 0.5f)
            )
            return@Canvas
        }

        var minVal = Long.MAX_VALUE
        var maxVal = Long.MIN_VALUE
        for (rec in history) {
            if (rec.totalPopulation < minVal) minVal = rec.totalPopulation
            if (rec.totalPopulation > maxVal) maxVal = rec.totalPopulation
        }
        val span = (maxVal - minVal).toDouble().coerceAtLeast(minVal * 0.004).coerceAtLeast(1.0)
        val padY = 4f
        val drawH = (h - padY * 2f).coerceAtLeast(1f)

        val path = Path()
        history.forEachIndexed { idx, rec ->
            val x = (idx.toFloat() / (history.size - 1).toFloat()) * w
            val norm = ((rec.totalPopulation - minVal).toDouble() / span).toFloat().coerceIn(0f, 1f)
            val y = padY + (1f - norm) * drawH
            if (idx == 0) path.moveTo(x, y) else path.lineTo(x, y)
        }
        drawPath(
            path = path,
            color = lineColor,
            style = Stroke(width = 2.2f, cap = StrokeCap.Round)
        )
    }
}

private fun indexColor(value: Double): Color = when {
    value >= 68.0 -> OrbeColors.AccentEmerald
    value >= 42.0 -> OrbeColors.AccentGold
    else -> SocietyAlertCoral
}

private fun povertyColor(povertyPct: Double): Color = when {
    povertyPct <= 14.0 -> OrbeColors.AccentEmerald
    povertyPct <= 30.0 -> OrbeColors.AccentGold
    else -> SocietyAlertCoral
}
