package com.example.ui

import androidx.annotation.DrawableRes
import com.example.R

/**
 * The 5 organized bottom HUD command modules for ORBE's floating iOS presidential bar.
 */
enum class HudCommandModule(val testTag: String) {
    GOVERNO("hud_btn_governo"),
    RECURSOS("hud_btn_recursos"),
    SEGURANCA("hud_btn_seguranca"),
    FINANCAS("hud_btn_financas"),
    DEFESA_NACIONAL("hud_btn_defesa")
}

/**
 * Widget subcategories inside the Gobierno (Government) module so everything is organized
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
 * Sub-tabs inside the discreet top-right Settings & Saves modal.
 */
enum class SettingsSheetTab {
    SAVES,
    GRAPHICS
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
