package com.example.ui

/**
 * The 5 organized bottom HUD command modules for ORBE's floating tactical bar.
 */
enum class HudCommandModule(val testTag: String) {
    GOVERNO("hud_btn_governo"),
    RECURSOS("hud_btn_recursos"),
    SEGURANCA("hud_btn_seguranca"),
    FINANCAS("hud_btn_financas"),
    DEFESA_NACIONAL("hud_btn_defesa")
}

/**
 * Sub-tabs inside the discreet top-right Settings & Saves modal.
 */
enum class SettingsSheetTab {
    SAVES,
    GRAPHICS
}
