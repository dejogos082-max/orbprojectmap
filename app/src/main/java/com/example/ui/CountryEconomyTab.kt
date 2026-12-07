package com.example.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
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
import com.example.simulation.EconomyConfig
import com.example.simulation.EconomySystem
import com.example.simulation.MonthlyEconomyRecord
import com.example.ui.theme.OrbeColors
import java.util.Locale

private val DeficitCoral = Color(0xFFE57373)

/**
 * Compact scrollable Stage 2 National Economy tab rendered inside the selected country card.
 * Uses game-owned currency Orbe (OB$) and keeps the map unobstructed.
 */
@Composable
fun CountryEconomyTab(
    countrySim: CountrySimState,
    onSetPlayerTaxRate: (Double) -> Unit,
    modifier: Modifier = Modifier
) {
    val econ = countrySim.economy
    val scrollState = rememberScrollState()
    var sliderRate by remember(countrySim.countryId, econ.taxRate) {
        mutableFloatStateOf(econ.taxRate.toFloat())
    }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .heightIn(max = 265.dp)
            .verticalScroll(scrollState)
            .testTag("country_economy_tab"),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        // Row 1: Primary macro KPIs (GDP + Growth, Treasury, Monthly Balance)
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            MacroStatTile(
                label = stringResource(R.string.econ_gdp),
                value = EconomyConfig.formatOrbes(econ.gdp),
                subValue = "${stringResource(R.string.econ_real_growth)} ${EconomyConfig.formatPercent(econ.economicGrowthRate, signed = true)}",
                subColor = if (econ.economicGrowthRate >= 0.0) OrbeColors.AccentEmerald else DeficitCoral,
                modifier = Modifier.weight(1f)
            )
            MacroStatTile(
                label = stringResource(R.string.econ_treasury),
                value = EconomyConfig.formatOrbes(econ.treasury),
                subValue = EconomyConfig.formatOrbes(econ.budgetBalance, signed = true) + "/mês",
                subColor = if (econ.budgetBalance >= 0.0) OrbeColors.AccentEmerald else DeficitCoral,
                modifier = Modifier.weight(1f)
            )
        }

        // Row 2: Debt + Inflation
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            val debtPct = String.format(Locale.US, "%.0f%% PIB", econ.debtToGdpRatio * 100.0)
            val interestPct = EconomyConfig.formatPercent(econ.debtInterestRate)
            MacroStatTile(
                label = stringResource(R.string.econ_public_debt),
                value = EconomyConfig.formatOrbes(econ.publicDebt),
                subValue = "$debtPct · juros $interestPct",
                subColor = if (econ.debtToGdpRatio <= 0.85) OrbeColors.TextSecondary else DeficitCoral,
                modifier = Modifier.weight(1f)
            )
            MacroStatTile(
                label = stringResource(R.string.econ_inflation),
                value = EconomyConfig.formatPercent(econ.inflationRate),
                subValue = "PIB real ${EconomyConfig.formatOrbes(econ.realGdp)}",
                subColor = if (econ.inflationRate <= 0.06) OrbeColors.TextSecondary else DeficitCoral,
                modifier = Modifier.weight(1f)
            )
        }

        // Tax Rate Control (Interactive for player country, read-only for other nations)
        Surface(
            shape = RoundedCornerShape(10.dp),
            color = OrbeColors.InputSurface,
            border = BorderStroke(
                1.dp,
                if (countrySim.isPlayerCountry) OrbeColors.AccentGold.copy(alpha = 0.55f)
                else OrbeColors.PanelBorder.copy(alpha = 0.5f)
            )
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 10.dp, vertical = 7.dp),
                verticalArrangement = Arrangement.spacedBy(3.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = stringResource(R.string.econ_tax_rate),
                        style = MaterialTheme.typography.labelLarge.copy(fontSize = 12.sp),
                        color = OrbeColors.TextPrimary
                    )
                    Text(
                        text = EconomyConfig.formatPercent(sliderRate.toDouble()),
                        style = MaterialTheme.typography.labelSmall.copy(
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Medium
                        ),
                        color = OrbeColors.AccentGold
                    )
                }

                if (countrySim.isPlayerCountry) {
                    val govModifiers = com.example.simulation.GovernmentSystem.computeEconomicModifiers(countrySim.government)
                    val previewRev = EconomySystem.previewMonthlyRevenue(econ, sliderRate.toDouble(), govModifiers)
                    val previewBal = previewRev.total - econ.expenses.total
                    Slider(
                        value = sliderRate,
                        onValueChange = { sliderRate = it },
                        onValueChangeFinished = { onSetPlayerTaxRate(sliderRate.toDouble()) },
                        valueRange = EconomyConfig.MIN_TAX_RATE.toFloat()..EconomyConfig.MAX_TAX_RATE.toFloat(),
                        colors = SliderDefaults.colors(
                            thumbColor = OrbeColors.AccentGold,
                            activeTrackColor = OrbeColors.AccentGold,
                            inactiveTrackColor = OrbeColors.PanelBorder
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(28.dp)
                            .testTag("economy_tax_slider")
                    )
                    Text(
                        text = "Receita est.: ${EconomyConfig.formatOrbes(previewRev.total)} · Saldo: ${EconomyConfig.formatOrbes(previewBal, signed = true)}",
                        style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.5.sp),
                        color = if (previewBal >= 0.0) OrbeColors.AccentEmerald else DeficitCoral,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    val tradeOffHint = when {
                        sliderRate > 0.36f -> "Alíquota alta amplia arrecadação, mas reduz o crescimento real."
                        sliderRate < 0.20f -> "Alíquota baixa estimula crescimento, mas pode gerar déficit."
                        else -> "Faixa equilibrada entre arrecadação fiscal e crescimento."
                    }
                    Text(
                        text = tradeOffHint,
                        style = MaterialTheme.typography.bodyMedium.copy(fontSize = 10.5.sp, lineHeight = 14.sp),
                        color = OrbeColors.TextSecondary
                    )
                } else {
                    Text(
                        text = stringResource(R.string.econ_readonly_hint),
                        style = MaterialTheme.typography.bodyMedium.copy(fontSize = 10.5.sp, lineHeight = 14.sp),
                        color = OrbeColors.TextSecondary
                    )
                }
            }
        }

        // Monthly Revenue vs Expenses transparent breakdown
        Surface(
            shape = RoundedCornerShape(10.dp),
            color = OrbeColors.InputSurface,
            border = BorderStroke(1.dp, OrbeColors.PanelBorder.copy(alpha = 0.45f))
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 10.dp, vertical = 7.dp),
                verticalArrangement = Arrangement.spacedBy(3.dp)
            ) {
                SectionHeaderWithTotal(
                    title = stringResource(R.string.econ_revenue_title),
                    total = EconomyConfig.formatOrbes(econ.revenue.total),
                    totalColor = OrbeColors.AccentEmerald
                )
                BreakdownRow(stringResource(R.string.econ_rev_activity), econ.revenue.economicActivity)
                BreakdownRow(stringResource(R.string.econ_rev_consumption), econ.revenue.consumption)
                BreakdownRow(stringResource(R.string.econ_rev_resources), econ.revenue.naturalResources)
                BreakdownRow(stringResource(R.string.econ_rev_other), econ.revenue.other)

                HorizontalDivider(
                    modifier = Modifier.padding(vertical = 3.dp),
                    color = OrbeColors.PanelBorder.copy(alpha = 0.4f)
                )

                SectionHeaderWithTotal(
                    title = stringResource(R.string.econ_expenses_title),
                    total = EconomyConfig.formatOrbes(econ.expenses.total),
                    totalColor = DeficitCoral
                )
                BreakdownRow(stringResource(R.string.econ_exp_admin), econ.expenses.publicAdministration)
                BreakdownRow(stringResource(R.string.econ_exp_services), econ.expenses.basicServices)
                BreakdownRow(stringResource(R.string.econ_exp_infra), econ.expenses.infrastructureMaintenance)
                BreakdownRow(stringResource(R.string.econ_exp_defense), econ.expenses.defenseAggregate)
                BreakdownRow(stringResource(R.string.econ_exp_interest), econ.expenses.debtInterest)
                BreakdownRow(stringResource(R.string.econ_exp_other), econ.expenses.other)
            }
        }

        // Historical GDP Sparkline (up to 60 months)
        if (econ.history.isNotEmpty()) {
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
                            text = stringResource(R.string.econ_history_title),
                            style = MaterialTheme.typography.labelLarge.copy(fontSize = 11.5.sp),
                            color = OrbeColors.TextPrimary
                        )
                        Text(
                            text = "${econ.history.size} ${if (econ.history.size == 1) "mês" else "meses"}",
                            style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                            color = OrbeColors.TextSecondary
                        )
                    }
                    EconomySparkline(
                        history = econ.history,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(34.dp)
                    )
                }
            }
        }

        // Aggregate National Resources
        if (econ.resources.isNotEmpty()) {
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
                    Text(
                        text = stringResource(R.string.econ_resources_title),
                        style = MaterialTheme.typography.labelLarge.copy(fontSize = 11.5.sp),
                        color = OrbeColors.TextPrimary
                    )
                    econ.resources.forEach { res ->
                        val flowSign = if (res.netMonthlyFlow >= 0.0) "+" else ""
                        val flowStr = "$flowSign${String.format(Locale.US, "%.1f", res.netMonthlyFlow).replace('.', ',')}/mês"
                        val stockStr = String.format(Locale.US, "%.0f", res.stock)
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = res.type.labelPt,
                                style = MaterialTheme.typography.bodyMedium.copy(fontSize = 11.5.sp),
                                color = OrbeColors.TextMeta
                            )
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                Text(
                                    text = "Est. $stockStr",
                                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.5.sp),
                                    color = OrbeColors.TextSecondary
                                )
                                Text(
                                    text = flowStr,
                                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.5.sp),
                                    color = if (res.netMonthlyFlow >= 0.0) OrbeColors.AccentEmerald else DeficitCoral
                                )
                            }
                        }
                    }
                }
            }
        }

        // Prototype scenario transparency note
        Text(
            text = stringResource(R.string.econ_prototype_note),
            style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.5.sp),
            color = OrbeColors.TextSecondary.copy(alpha = 0.72f)
        )
        Spacer(Modifier.height(2.dp))
    }
}

@Composable
private fun MacroStatTile(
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
                    fontSize = 13.sp,
                    fontWeight = FontWeight.SemiBold
                ),
                color = OrbeColors.TextPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = subValue,
                style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                color = subColor,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun SectionHeaderWithTotal(title: String, total: String, totalColor: Color) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = title,
            style = MaterialTheme.typography.labelLarge.copy(fontSize = 11.5.sp),
            color = OrbeColors.TextPrimary
        )
        Text(
            text = total,
            style = MaterialTheme.typography.labelSmall.copy(fontSize = 11.5.sp, fontWeight = FontWeight.Medium),
            color = totalColor
        )
    }
}

@Composable
private fun BreakdownRow(label: String, amountMillions: Double) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodyMedium.copy(fontSize = 11.sp),
            color = OrbeColors.TextSecondary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f)
        )
        Text(
            text = EconomyConfig.formatOrbes(amountMillions),
            style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.5.sp),
            color = OrbeColors.TextMeta
        )
    }
}

@Composable
private fun EconomySparkline(
    history: List<MonthlyEconomyRecord>,
    modifier: Modifier = Modifier
) {
    val lineColor = OrbeColors.AccentGold
    val gridColor = OrbeColors.PanelBorder.copy(alpha = 0.4f)

    Canvas(modifier = modifier.background(Color.Transparent)) {
        val w = size.width
        val h = size.height
        if (w <= 2f || h <= 2f || history.isEmpty()) return@Canvas

        // Baseline midline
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

        var minVal = Double.POSITIVE_INFINITY
        var maxVal = Double.NEGATIVE_INFINITY
        for (rec in history) {
            if (rec.gdp < minVal) minVal = rec.gdp
            if (rec.gdp > maxVal) maxVal = rec.gdp
        }
        val span = (maxVal - minVal).coerceAtLeast(minVal * 0.015).coerceAtLeast(1.0)
        val padY = 4f
        val drawH = (h - padY * 2f).coerceAtLeast(1f)

        val path = Path()
        history.forEachIndexed { idx, rec ->
            val x = (idx.toFloat() / (history.size - 1).toFloat()) * w
            val norm = ((rec.gdp - minVal) / span).toFloat().coerceIn(0f, 1f)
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
