package com.example.ui

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.AccountBalance
import androidx.compose.material.icons.filled.Badge
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.outlined.LocationCity
import androidx.compose.material.icons.outlined.TouchApp
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.R
import com.example.geo.CatalogRow
import com.example.geo.Country
import com.example.geo.GeoMath
import com.example.geo.WorldMapDocument
import com.example.simulation.CountrySimState
import com.example.simulation.EconomyConfig
import com.example.simulation.GameState
import com.example.ui.theme.OrbeColors

private val FeaturedNationPriorityIds = listOf(
    "BRA", "USA", "DEU", "JPN", "FRA", "GBR", "CHN", "IND", "ARG", "PRT", "ITA", "CAN"
)

/**
 * Mandatory 2-step nation & presidential identity onboarding flow (iOS frosted glass, zero vertical scroll).
 *
 * Step 1: Pick any country directly on the live interactive world map or via search/quick-picks.
 * Step 2: Inspect compact dossier + choose 1 of 4 pre-generated presidential portraits + enter
 *         President's name + confirm "Assumir Governo".
 */
@Composable
fun NationOnboardingOverlay(
    document: WorldMapDocument?,
    gameState: GameState,
    candidateCountry: Country?,
    presidentName: String,
    selectedAvatarId: Int,
    activeSaveSlot: Int,
    hasOtherOccupiedSlots: Boolean,
    searchQuery: String,
    searchResults: List<CatalogRow>,
    onSearchQueryChanged: (String) -> Unit,
    onPickCountry: (String) -> Unit,
    onPresidentNameChanged: (String) -> Unit,
    onAvatarSelected: (Int) -> Unit,
    onBackToPick: () -> Unit,
    onConfirmAssume: (String) -> Unit,
    onOpenLoadSaves: () -> Unit,
    modifier: Modifier = Modifier
) {
    val isStepTwo = candidateCountry != null

    BackHandler(enabled = isStepTwo) {
        onBackToPick()
    }

    val featuredCountries = remember(document) {
        if (document == null) {
            emptyList()
        } else {
            val byId = document.countries.associateBy { it.id }
            val prioritized = FeaturedNationPriorityIds.mapNotNull { byId[it] }
            if (prioritized.size >= 6) {
                prioritized
            } else {
                (prioritized + document.countries.sortedByDescending { it.pop })
                    .distinctBy { it.id }
                    .take(10)
            }
        }
    }

    Box(modifier = modifier.fillMaxSize()) {
        // TOP-CENTER: Sleek iOS 2-step indicator pill
        Column(
            modifier = Modifier
                .align(Alignment.TopCenter)
                .padding(top = 2.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Surface(
                shape = RoundedCornerShape(24.dp),
                color = OrbeColors.IosGlassSurface,
                border = BorderStroke(1.dp, OrbeColors.AccentGold.copy(alpha = 0.58f)),
                shadowElevation = 10.dp,
                modifier = Modifier.testTag("onboarding_step_banner")
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    StepPillBadge(
                        number = "1",
                        label = stringResource(R.string.onboarding_step1_short),
                        active = !isStepTwo,
                        completed = isStepTwo
                    )
                    Box(
                        modifier = Modifier
                            .size(width = 14.dp, height = 1.dp)
                            .background(OrbeColors.AccentGold.copy(alpha = 0.45f))
                    )
                    StepPillBadge(
                        number = "2",
                        label = stringResource(R.string.onboarding_step2_short),
                        active = isStepTwo,
                        completed = false
                    )
                    Box(
                        modifier = Modifier
                            .size(width = 1.dp, height = 16.dp)
                            .background(OrbeColors.IosGlassHairline)
                    )
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(8.dp))
                            .background(OrbeColors.AccentGold.copy(alpha = 0.16f))
                            .padding(horizontal = 7.dp, vertical = 3.dp)
                    ) {
                        Text(
                            text = stringResource(R.string.slot_badge_short, activeSaveSlot),
                            style = MaterialTheme.typography.labelSmall.copy(
                                fontSize = 10.5.sp,
                                fontWeight = FontWeight.Medium
                            ),
                            color = OrbeColors.AccentGold
                        )
                    }
                }
            }

            if (hasOtherOccupiedSlots) {
                Surface(
                    onClick = onOpenLoadSaves,
                    shape = RoundedCornerShape(16.dp),
                    color = OrbeColors.IosGlassSurface.copy(alpha = 0.88f),
                    border = BorderStroke(1.dp, OrbeColors.IosGlassHairline),
                    modifier = Modifier
                        .heightIn(min = 38.dp)
                        .testTag("onboarding_load_existing_button")
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Filled.FolderOpen,
                            contentDescription = null,
                            tint = OrbeColors.AccentGold,
                            modifier = Modifier.size(14.dp)
                        )
                        Text(
                            text = stringResource(R.string.onboarding_load_saved_campaign),
                            style = MaterialTheme.typography.labelLarge.copy(fontSize = 11.5.sp),
                            color = OrbeColors.TextPrimary
                        )
                    }
                }
            }
        }

        // BOTTOM-CENTER: Animated Step 1 (Interactive Map Picker) <-> Step 2 (Presidential Identity & Dossier)
        AnimatedContent(
            targetState = candidateCountry,
            transitionSpec = {
                (fadeIn(tween(220)) + slideInVertically(tween(240)) { it / 3 })
                    .togetherWith(fadeOut(tween(170)) + slideOutVertically(tween(180)) { it / 3 })
            },
            label = "nation_onboarding_step",
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .widthIn(max = 560.dp)
        ) { target ->
            if (target == null) {
                OnboardingStepOneCard(
                    searchQuery = searchQuery,
                    searchResults = searchResults,
                    featuredCountries = featuredCountries,
                    onSearchQueryChanged = onSearchQueryChanged,
                    onPickCountry = onPickCountry
                )
            } else {
                OnboardingStepTwoPresidentialCard(
                    country = target,
                    countrySim = gameState.countries[target.id],
                    presidentName = presidentName,
                    selectedAvatarId = selectedAvatarId,
                    activeSaveSlot = activeSaveSlot,
                    onPresidentNameChanged = onPresidentNameChanged,
                    onAvatarSelected = onAvatarSelected,
                    onBackToPick = onBackToPick,
                    onConfirmAssume = { onConfirmAssume(target.id) }
                )
            }
        }
    }
}

@Composable
private fun StepPillBadge(
    number: String,
    label: String,
    active: Boolean,
    completed: Boolean
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier
                .size(20.dp)
                .clip(CircleShape)
                .background(
                    when {
                        active -> OrbeColors.AccentGold
                        completed -> OrbeColors.AccentEmerald
                        else -> OrbeColors.ButtonSurface
                    }
                )
        ) {
            Text(
                text = number,
                style = MaterialTheme.typography.labelSmall.copy(
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Bold
                ),
                color = if (active || completed) Color(0xFF141108) else OrbeColors.TextSecondary
            )
        }
        Text(
            text = label,
            style = MaterialTheme.typography.labelLarge.copy(
                fontSize = 11.5.sp,
                fontWeight = if (active) FontWeight.SemiBold else FontWeight.Normal
            ),
            color = when {
                active -> OrbeColors.AccentGold
                completed -> OrbeColors.AccentEmerald
                else -> OrbeColors.TextSecondary
            },
            maxLines = 1
        )
    }
}

@Composable
private fun OnboardingStepOneCard(
    searchQuery: String,
    searchResults: List<CatalogRow>,
    featuredCountries: List<Country>,
    onSearchQueryChanged: (String) -> Unit,
    onPickCountry: (String) -> Unit
) {
    Surface(
        shape = RoundedCornerShape(24.dp),
        color = OrbeColors.IosGlassSurface,
        border = BorderStroke(1.dp, OrbeColors.AccentGold.copy(alpha = 0.55f)),
        shadowElevation = 14.dp,
        modifier = Modifier
            .fillMaxWidth()
            .testTag("onboarding_step1_card")
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .background(
                    Brush.verticalGradient(
                        listOf(
                            OrbeColors.AccentGold.copy(alpha = 0.07f),
                            Color.Transparent
                        )
                    )
                )
                .padding(horizontal = 14.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(9.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Icon(
                    imageVector = Icons.Outlined.TouchApp,
                    contentDescription = null,
                    tint = OrbeColors.AccentGold,
                    modifier = Modifier.size(18.dp)
                )
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = stringResource(R.string.onboarding_step1_title),
                        style = MaterialTheme.typography.titleMedium.copy(
                            fontSize = 15.sp,
                            fontWeight = FontWeight.Bold
                        ),
                        color = OrbeColors.TextPrimary
                    )
                    Text(
                        text = stringResource(R.string.onboarding_step1_subtitle),
                        style = MaterialTheme.typography.bodyMedium.copy(fontSize = 11.5.sp, lineHeight = 15.sp),
                        color = OrbeColors.TextSecondary
                    )
                }
            }

            Surface(
                shape = RoundedCornerShape(14.dp),
                color = OrbeColors.InputSurface,
                border = BorderStroke(1.dp, OrbeColors.IosGlassHairline),
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 48.dp)
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(
                        imageVector = Icons.Filled.Search,
                        contentDescription = stringResource(R.string.cd_search_icon),
                        tint = OrbeColors.AccentGold.copy(alpha = 0.85f),
                        modifier = Modifier.size(18.dp)
                    )
                    Box(modifier = Modifier.weight(1f)) {
                        if (searchQuery.isEmpty()) {
                            Text(
                                text = stringResource(R.string.onboarding_search_hint),
                                style = MaterialTheme.typography.bodyMedium.copy(fontSize = 13.sp),
                                color = OrbeColors.TextSecondary.copy(alpha = 0.8f),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        BasicTextField(
                            value = searchQuery,
                            onValueChange = onSearchQueryChanged,
                            singleLine = true,
                            textStyle = MaterialTheme.typography.bodyMedium.copy(
                                fontSize = 13.5.sp,
                                color = OrbeColors.TextPrimary
                            ),
                            cursorBrush = SolidColor(OrbeColors.AccentGold),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("onboarding_search_input")
                        )
                    }
                    if (searchQuery.isNotEmpty()) {
                        IconButton(
                            onClick = { onSearchQueryChanged("") },
                            modifier = Modifier
                                .size(36.dp)
                                .testTag("onboarding_clear_search_button")
                        ) {
                            Icon(
                                imageVector = Icons.Filled.Close,
                                contentDescription = stringResource(R.string.action_clear_search),
                                tint = OrbeColors.TextSecondary,
                                modifier = Modifier.size(16.dp)
                            )
                        }
                    }
                }
            }

            if (searchQuery.isNotBlank()) {
                if (searchResults.isEmpty()) {
                    Text(
                        text = stringResource(R.string.search_no_results),
                        style = MaterialTheme.typography.bodyMedium.copy(fontSize = 12.sp),
                        color = OrbeColors.TextSecondary,
                        modifier = Modifier.padding(horizontal = 4.dp)
                    )
                } else {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        searchResults.forEach { row ->
                            NationPickChip(
                                code = row.id.take(3),
                                name = row.name,
                                onClick = { onPickCountry(row.id) },
                                testTag = "onboarding_result_${row.id}"
                            )
                        }
                    }
                }
            } else if (featuredCountries.isNotEmpty()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    featuredCountries.forEach { country ->
                        NationPickChip(
                            code = country.iso2.ifEmpty { country.id.take(3) },
                            name = country.name,
                            onClick = { onPickCountry(country.id) },
                            testTag = "onboarding_featured_${country.id}"
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun NationPickChip(
    code: String,
    name: String,
    onClick: () -> Unit,
    testTag: String
) {
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(14.dp),
        color = OrbeColors.IosWidgetTile,
        border = BorderStroke(1.dp, OrbeColors.IosGlassHairline),
        modifier = Modifier
            .heightIn(min = 44.dp)
            .testTag(testTag)
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 11.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(7.dp)
        ) {
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(6.dp))
                    .background(OrbeColors.AccentGold.copy(alpha = 0.18f))
                    .padding(horizontal = 5.dp, vertical = 2.dp)
            ) {
                Text(
                    text = code,
                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                    color = OrbeColors.AccentGold
                )
            }
            Text(
                text = name,
                style = MaterialTheme.typography.labelLarge.copy(fontSize = 12.5.sp),
                color = OrbeColors.TextPrimary,
                maxLines = 1
            )
        }
    }
}

@Composable
private fun OnboardingStepTwoPresidentialCard(
    country: Country,
    countrySim: CountrySimState?,
    presidentName: String,
    selectedAvatarId: Int,
    activeSaveSlot: Int,
    onPresidentNameChanged: (String) -> Unit,
    onAvatarSelected: (Int) -> Unit,
    onBackToPick: () -> Unit,
    onConfirmAssume: () -> Unit
) {
    val livePop = countrySim?.populationState?.totalPopulation ?: country.pop
    val gdp = countrySim?.economy?.gdp ?: 0.0
    val treasury = countrySim?.economy?.treasury ?: 0.0

    Surface(
        shape = RoundedCornerShape(24.dp),
        color = OrbeColors.IosGlassSurface,
        border = BorderStroke(1.2.dp, OrbeColors.AccentGold.copy(alpha = 0.80f)),
        shadowElevation = 16.dp,
        modifier = Modifier
            .fillMaxWidth()
            .testTag("onboarding_step2_dossier")
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .background(
                    Brush.verticalGradient(
                        listOf(
                            OrbeColors.AccentGold.copy(alpha = 0.10f),
                            Color.Transparent
                        )
                    )
                )
                .padding(horizontal = 14.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(9.dp)
        ) {
            // Compact Nation Header + 3 Inline KPIs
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
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(9.dp))
                            .background(OrbeColors.AccentGold.copy(alpha = 0.22f))
                            .padding(horizontal = 8.dp, vertical = 4.dp)
                    ) {
                        Text(
                            text = country.iso2.ifEmpty { country.id.take(3) },
                            style = MaterialTheme.typography.labelSmall.copy(
                                fontSize = 11.5.sp,
                                fontWeight = FontWeight.Bold
                            ),
                            color = OrbeColors.AccentGold
                        )
                    }
                    Column {
                        Text(
                            text = country.name,
                            style = MaterialTheme.typography.titleMedium.copy(
                                fontSize = 16.5.sp,
                                fontWeight = FontWeight.Bold
                            ),
                            color = OrbeColors.TextPrimary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        if (country.capital.isNotEmpty()) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Outlined.LocationCity,
                                    contentDescription = null,
                                    tint = OrbeColors.AccentGold.copy(alpha = 0.85f),
                                    modifier = Modifier.size(12.dp)
                                )
                                Text(
                                    text = "${country.capital} · Slot $activeSaveSlot",
                                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.5.sp),
                                    color = OrbeColors.TextMeta,
                                    maxLines = 1
                                )
                            }
                        }
                    }
                }

                // Compact KPI pill strip
                Row(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                    CompactMiniKpi(
                        label = stringResource(R.string.econ_treasury),
                        value = EconomyConfig.formatOrbes(treasury),
                        accent = OrbeColors.AccentEmerald
                    )
                    CompactMiniKpi(
                        label = stringResource(R.string.econ_gdp),
                        value = EconomyConfig.formatOrbes(gdp),
                        accent = OrbeColors.AccentGold
                    )
                    CompactMiniKpi(
                        label = "Pop.",
                        value = GeoMath.formatPopulation(livePop),
                        accent = OrbeColors.TextPrimary
                    )
                }
            }

            // Portrait Picker (4 Pre-Generated Editorial Presidential Avatars)
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(
                    text = stringResource(R.string.onboarding_choose_portrait),
                    style = MaterialTheme.typography.labelSmall.copy(
                        fontSize = 10.5.sp,
                        letterSpacing = 0.5.sp
                    ),
                    color = OrbeColors.TextSecondary
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    PresidentialAvatarCatalog.options.forEach { avatar ->
                        val selected = selectedAvatarId == avatar.id
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(3.dp),
                            modifier = Modifier
                                .weight(1f)
                                .clip(RoundedCornerShape(14.dp))
                                .background(
                                    if (selected) OrbeColors.AccentGold.copy(alpha = 0.16f)
                                    else OrbeColors.IosWidgetTile
                                )
                                .border(
                                    width = if (selected) 1.5.dp else 1.dp,
                                    color = if (selected) OrbeColors.AccentGold else OrbeColors.IosGlassHairline,
                                    shape = RoundedCornerShape(14.dp)
                                )
                                .clickable { onAvatarSelected(avatar.id) }
                                .padding(vertical = 6.dp, horizontal = 4.dp)
                                .testTag("onboarding_avatar_${avatar.id}")
                        ) {
                            Image(
                                painter = painterResource(id = avatar.drawableRes),
                                contentDescription = avatar.labelPt,
                                contentScale = ContentScale.Crop,
                                modifier = Modifier
                                    .size(44.dp)
                                    .clip(CircleShape)
                                    .border(
                                        width = if (selected) 2.dp else 1.dp,
                                        color = if (selected) OrbeColors.AccentGold else OrbeColors.PanelBorder,
                                        shape = CircleShape
                                    )
                            )
                            Text(
                                text = avatar.labelPt,
                                style = MaterialTheme.typography.labelSmall.copy(
                                    fontSize = 9.5.sp,
                                    fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal
                                ),
                                color = if (selected) OrbeColors.AccentGold else OrbeColors.TextSecondary,
                                maxLines = 1
                            )
                        }
                    }
                }
            }

            // President Name Input
            Surface(
                shape = RoundedCornerShape(14.dp),
                color = OrbeColors.InputSurface,
                border = BorderStroke(1.dp, OrbeColors.AccentGold.copy(alpha = 0.45f)),
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 48.dp)
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(
                        imageVector = Icons.Filled.Badge,
                        contentDescription = null,
                        tint = OrbeColors.AccentGold,
                        modifier = Modifier.size(18.dp)
                    )
                    Box(modifier = Modifier.weight(1f)) {
                        if (presidentName.isEmpty()) {
                            Text(
                                text = stringResource(R.string.onboarding_president_name_hint),
                                style = MaterialTheme.typography.bodyMedium.copy(fontSize = 13.sp),
                                color = OrbeColors.TextSecondary.copy(alpha = 0.8f),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        BasicTextField(
                            value = presidentName,
                            onValueChange = onPresidentNameChanged,
                            singleLine = true,
                            textStyle = MaterialTheme.typography.bodyMedium.copy(
                                fontSize = 13.5.sp,
                                fontWeight = FontWeight.Medium,
                                color = OrbeColors.TextPrimary
                            ),
                            cursorBrush = SolidColor(OrbeColors.AccentGold),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("onboarding_president_name_input")
                        )
                    }
                    if (presidentName.isNotEmpty()) {
                        IconButton(
                            onClick = { onPresidentNameChanged("") },
                            modifier = Modifier.size(34.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Filled.Close,
                                contentDescription = stringResource(R.string.action_clear_search),
                                tint = OrbeColors.TextSecondary,
                                modifier = Modifier.size(15.dp)
                            )
                        }
                    }
                }
            }

            // Footer Actions: Trocar País | Assumir Governo
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                OutlinedButton(
                    onClick = onBackToPick,
                    shape = RoundedCornerShape(14.dp),
                    border = BorderStroke(1.dp, OrbeColors.IosGlassHairline),
                    colors = ButtonDefaults.outlinedButtonColors(contentColor = OrbeColors.TextPrimary),
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp),
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .testTag("onboarding_change_country_button")
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(Modifier.width(6.dp))
                    Text(
                        text = stringResource(R.string.onboarding_change_country),
                        style = MaterialTheme.typography.labelLarge.copy(fontSize = 12.5.sp)
                    )
                }

                Button(
                    onClick = onConfirmAssume,
                    shape = RoundedCornerShape(14.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = OrbeColors.AccentGold,
                        contentColor = Color(0xFF171206)
                    ),
                    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 48.dp)
                        .testTag("onboarding_confirm_assume_button")
                ) {
                    Icon(
                        imageVector = Icons.Filled.AccountBalance,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(
                        text = stringResource(R.string.action_assume_government),
                        style = MaterialTheme.typography.labelLarge.copy(
                            fontSize = 13.5.sp,
                            fontWeight = FontWeight.Bold
                        )
                    )
                }
            }
        }
    }
}

@Composable
private fun CompactMiniKpi(
    label: String,
    value: String,
    accent: Color
) {
    Surface(
        shape = RoundedCornerShape(10.dp),
        color = OrbeColors.InputSurface,
        border = BorderStroke(1.dp, OrbeColors.IosGlassHairline)
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 7.dp, vertical = 4.dp),
            horizontalAlignment = Alignment.End
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall.copy(fontSize = 8.5.sp),
                color = OrbeColors.TextSecondary,
                maxLines = 1
            )
            Text(
                text = value,
                style = MaterialTheme.typography.labelSmall.copy(
                    fontSize = 10.sp,
                    fontWeight = FontWeight.Bold
                ),
                color = accent,
                maxLines = 1
            )
        }
    }
}
