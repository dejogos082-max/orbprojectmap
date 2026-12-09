package com.example.ui

import androidx.annotation.DrawableRes
import com.example.R

/**
 * The 5 separated circular 3D metallic medallion HUD modules floating directly above the map.
 */
enum class HudCommandModule(
    val testTag: String,
    @param:DrawableRes val medallionDrawableRes: Int
) {
    GOVERNO(
        testTag = "hud_btn_governo",
        medallionDrawableRes = R.drawable.medallion_governo_1796786332106
    ),
    RECURSOS(
        testTag = "hud_btn_recursos",
        medallionDrawableRes = R.drawable.medallion_recursos_1796786333045
    ),
    SEGURANCA(
        testTag = "hud_btn_seguranca",
        medallionDrawableRes = R.drawable.medallion_seguranca_1796786333063
    ),
    FINANCAS(
        testTag = "hud_btn_financas",
        medallionDrawableRes = R.drawable.medallion_financas_1796786335077
    ),
    DEFESA_NACIONAL(
        testTag = "hud_btn_defesa",
        medallionDrawableRes = R.drawable.medallion_defesa_1796786334627
    )
}

/**
 * Widget subcategories inside the Governo (Government) module so everything is organized
 * in clean iOS widget cards with zero vertical scrolling.
 */
enum class GovernmentWidgetSection {
    HUB,
    POLITICS,
    MINISTRIES,
    POLICIES,
    SOCIETY_DIPLOMACY
}

/**
 * Organized full-screen Settings Page sections (Menu Hub + 4 dedicated widget subcategories).
 */
enum class SettingsSection {
    HUB,
    SAVES,
    GRAPHICS,
    PERFORMANCE,
    PROFILE
}

/**
 * Legacy tab alias kept for clean caller compatibility when opening Settings into a targeted section.
 */
enum class SettingsSheetTab {
    SAVES,
    GRAPHICS;

    fun toSection(): SettingsSection = when (this) {
        SAVES -> SettingsSection.SAVES
        GRAPHICS -> SettingsSection.GRAPHICS
    }
}

data class PresidentialAvatarOption(
    val id: Int,
    @param:DrawableRes val drawableRes: Int,
    val labelPt: String
)

/**
 * Pre-generated editorial presidential portraits bundled offline in res/drawable.
 */
object PresidentialAvatarCatalog {
    val options: List<PresidentialAvatarOption> = listOf(
        PresidentialAvatarOption(
            id = 1,
            drawableRes = R.drawable.img_president_avatar_1_1796782698604,
            labelPt = "Executivo"
        ),
        PresidentialAvatarOption(
            id = 2,
            drawableRes = R.drawable.img_president_avatar_2_1796782698704,
            labelPt = "Estadista"
        ),
        PresidentialAvatarOption(
            id = 3,
            drawableRes = R.drawable.img_president_avatar_3_1796782698944,
            labelPt = "Chanceler"
        ),
        PresidentialAvatarOption(
            id = 4,
            drawableRes = R.drawable.img_president_avatar_4_1796782701242,
            labelPt = "Reformista"
        )
    )

    @DrawableRes
    fun drawableFor(avatarId: Int): Int =
        options.firstOrNull { it.id == avatarId }?.drawableRes ?: options.first().drawableRes
}
