package com.example.ui

import androidx.annotation.DrawableRes
import com.example.R

/**
 * Unified HUD command modules for ORBE v1.14:
 * - Bottom 5 floating circular 3D metallic medallions:
 *   GOVERNO, FABRICAS, ENERGIA, IMPOSTOS, ONU.
 * - Additional 2 dedicated quick-toolbar modules opened from the bottom-left radial arc:
 *   INFRAESTRUTURA and ORCAMENTOS.
 */
enum class HudCommandModule(
    val testTag: String,
    @param:DrawableRes val medallionDrawableRes: Int,
    val showInBottomDock: Boolean
) {
    GOVERNO(
        testTag = "hud_btn_governo",
        medallionDrawableRes = R.drawable.medallion_governo_1796786332106,
        showInBottomDock = true
    ),
    FABRICAS(
        testTag = "hud_btn_fabricas",
        medallionDrawableRes = R.drawable.img_medallion_factories_1796877248504,
        showInBottomDock = true
    ),
    ENERGIA(
        testTag = "hud_btn_energia",
        medallionDrawableRes = R.drawable.img_medallion_energy_1796877249638,
        showInBottomDock = true
    ),
    IMPOSTOS(
        testTag = "hud_btn_impostos",
        medallionDrawableRes = R.drawable.img_medallion_taxes_1796877250904,
        showInBottomDock = true
    ),
    ONU(
        testTag = "hud_btn_onu",
        medallionDrawableRes = R.drawable.img_medallion_un_1796877249974,
        showInBottomDock = true
    ),
    INFRAESTRUTURA(
        testTag = "hud_btn_infraestrutura",
        medallionDrawableRes = R.drawable.img_medallion_quick_tools_1796877247846,
        showInBottomDock = false
    ),
    ORCAMENTOS(
        testTag = "hud_btn_orcamentos",
        medallionDrawableRes = R.drawable.medallion_financas_1796786335077,
        showInBottomDock = false
    );

    companion object {
        val bottomDockModules: List<HudCommandModule> = entries.filter { it.showInBottomDock }
    }
}

/**
 * Widget subcategories kept for legacy helper compatibility.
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
