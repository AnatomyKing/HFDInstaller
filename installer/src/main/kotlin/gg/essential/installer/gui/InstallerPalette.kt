/*
 * Copyright (c) 2024 ModCore Inc. All rights reserved.
 *
 * This code is part of ModCore Inc.’s Essential Installer repository
 * and is protected under copyright registration #TX0009446119. For the
 * full license, see:
 * https://github.com/EssentialGG/EssentialInstaller/blob/main/LICENSE.
 *
 * You may modify, create, fork, and use new versions of our Essential
 * Installer mod in accordance with the GPL-3 License and the additional
 * provisions outlined in the LICENSE file. You may not sell, license,
 * commercialize, or otherwise exploit the works in this file or any
 * other in this repository, all of which is reserved by Essential.
 */

package gg.essential.installer.gui

import gg.essential.installer.gui.image.*
import java.awt.Color

/**
 * Palette for all colors used in the installer, planned to be completely customizable in the future
 */
object InstallerPalette {

    // Base colors
    private val ORANGE = Color(0xBD5E2E)
    private val INK = Color(0x3F1919)
    private val GOLD = Color(0xFAC84A)
    private val COCOA = Color(0x602A1F)

    // Buttons
    val BLUE_BUTTON = INK
    val BLUE_BUTTON_HIGHLIGHT = Color(0x7E3B23)
    val BLUE_BUTTON_DISABLED = Color(0x2B1616)

    val PURPLE_BUTTON = Color(0x5865F2)
    val PURPLE_BUTTON_HIGHLIGHT = Color(0x7581FD)

    val GRAY_BUTTON = INK
    val GRAY_BUTTON_HIGHLIGHT = COCOA
    val GRAY_BUTTON_DISABLED = BLUE_BUTTON_DISABLED

    // Text
    val TEXT = GOLD
    val TEXT_DARK = Color(0xFFF0D8)
    val TEXT_DARKER = COCOA
    val TEXT_DISABLED = Color(0xB9876D)
    val TEXT_DISABLED_BUTTON = Color(0xC79979)

    val TEXT_WARNING = GOLD
    val TEXT_ERROR = Color(0xFFA793)
    val TEXT_ERROR_DISABLED = Color(0xDE9889)

    val TEXT_HIGHLIGHT = TEXT
    val TEXT_HIGHLIGHT_BACKGROUND = Color(0x7E3B23)

    val TEXT_INPUT_BACKGROUND = INK
    val TEXT_INPUT_BACKGROUND_HIGHLIGHT = COCOA

    val TEXT_GREEN = GOLD
    val TEXT_BLUE = GOLD

    // Other
    val BACKGROUND_GRADIENT_TOP = INK
    val BACKGROUND_GRADIENT_BOTTOM = ORANGE

    val TOOLTIP = Color(0x351414)

    val SCROLL_GRADIENT_TOP = BACKGROUND_GRADIENT_TOP
    val SCROLL_GRADIENT_BOTTOM = BACKGROUND_GRADIENT_BOTTOM

    val SCROLLBAR = INK
    val SCROLLBAR_HOVER = GOLD
    val SCROLLBAR_BACKGROUND = COCOA

    val INSTALL_PROGRESS_BAR = GOLD
    val INSTALL_PROGRESS_BAR_BACKGROUND = INK

    val DROPDOWN_HEADLINE = COCOA
    val DROPDOWN_HEADLINE_TEXT = GOLD
    val DROPDOWN_SCROLLBAR = GOLD
    val DROPDOWN_SCROLL_GRADIENT = INK
    val DROPDOWN_BACKGROUND = INK

    val RADIAL_SELECTOR = COCOA
    val RADIAL_SELECTOR_HOVER = GOLD
    val RADIAL_SELECTOR_SELECTED = GOLD
    val RADIAL_SELECTOR_DISABLED = COCOA
    val RADIAL_SELECTOR_INNER = INK

    val WARNING_MESSAGE_BACKGROUND = INK

    // Icons

    val ARROW_UP: ImageFactory = ResourceImageFactory("/gui/arrow-up.png").withColor(GOLD)
    val ARROW_DOWN: ImageFactory = ResourceImageFactory("/gui/arrow-down.png").withColor(GOLD)
    val ARROW_LEFT: ImageFactory = ResourceImageFactory("/gui/arrow-left.png").withColor(GOLD)
    val ARROW_RIGHT: ImageFactory = ResourceImageFactory("/gui/arrow-right.png").withColor(GOLD)

    val CHECKMARK: ImageFactory = ResourceImageFactory("/gui/checkmark.png").withColor(GOLD)

    // Launcher icons

    val MINECRAFT_LAUNCHER: ImageFactory = ResourceImageFactory("/icons/minecraft-launcher.png")
    val PRISM_LAUNCHER: ImageFactory = ResourceImageFactory("/icons/prism-launcher.png")
    val CURSEFORGE: ImageFactory = ResourceImageFactory("/icons/curseforge.png")

    // Images

    val FIRE: ImageFactory = ResourceImageFactory("/images/fire.png")
    val COMMUNITY: ImageFactory = ResourceImageFactory("/images/community.png")

    // Mod

    const val MOD_ICON_PATH = "/icons/mod.png"

}
