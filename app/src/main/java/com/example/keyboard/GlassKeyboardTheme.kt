package com.example.keyboard

import android.graphics.Color

/**
 * Defines deeper hazy translucent ARGB backdrop palettes and fur-tint / contrast colors
 * for the borderless PNG fur keyboard.
 *
 * Key backgrounds are rendered exclusively from the user-provided fluffy PNG assets
 * (zero GradientDrawable borders or solid key boxes).
 * Pressing any key gently shrinks it for tactile feedback while preserving the original
 * fur color with zero glow or overlay tint.
 */
data class GlassThemePalette(
    val id: String,
    val displayName: String,
    val bgTopColor: Int,
    val bgBottomColor: Int,
    val furTintColor: Int,
    val furPressedMultiplyColor: Int,
    val furPressedGlowColor: Int,
    val keyTextColor: Int,
    val secondaryTextColor: Int,
    val toolbarIconColor: Int,
    val toolbarPressedColor: Int,
    val accentDotColor: Int
)

object GlassKeyboardThemes {

    /**
     * Default Natural White Fur theme over a deeper hazy dark translucent backdrop
     * so content underneath looks softly blurred/faint rather than sharply readable.
     */
    val DARK_GLASS = GlassThemePalette(
        id = "dark_glass",
        displayName = "Pure Snow Fur",
        bgTopColor = Color.argb(224, 18, 20, 26),
        bgBottomColor = Color.argb(242, 10, 12, 16),
        furTintColor = 0,
        furPressedMultiplyColor = 0,
        furPressedGlowColor = 0,
        keyTextColor = Color.argb(250, 20, 24, 32),
        secondaryTextColor = Color.argb(235, 32, 38, 50),
        toolbarIconColor = Color.argb(240, 240, 243, 248),
        toolbarPressedColor = Color.argb(56, 255, 255, 255),
        accentDotColor = Color.argb(255, 232, 238, 246)
    )

    val MIDNIGHT_SAPPHIRE = GlassThemePalette(
        id = "midnight_sapphire",
        displayName = "Ice Blue Fur",
        bgTopColor = Color.argb(224, 12, 22, 42),
        bgBottomColor = Color.argb(242, 7, 13, 26),
        furTintColor = Color.argb(255, 210, 230, 255),
        furPressedMultiplyColor = Color.argb(255, 210, 230, 255),
        furPressedGlowColor = 0,
        keyTextColor = Color.argb(250, 14, 28, 56),
        secondaryTextColor = Color.argb(235, 24, 42, 74),
        toolbarIconColor = Color.argb(240, 226, 240, 255),
        toolbarPressedColor = Color.argb(56, 147, 197, 253),
        accentDotColor = Color.argb(255, 125, 211, 252)
    )

    val WARM_SMOKED = GlassThemePalette(
        id = "warm_smoked",
        displayName = "Blush Peach Fur",
        bgTopColor = Color.argb(224, 36, 20, 23),
        bgBottomColor = Color.argb(242, 19, 11, 13),
        furTintColor = Color.argb(255, 255, 224, 218),
        furPressedMultiplyColor = Color.argb(255, 255, 224, 218),
        furPressedGlowColor = 0,
        keyTextColor = Color.argb(250, 58, 24, 28),
        secondaryTextColor = Color.argb(235, 76, 36, 40),
        toolbarIconColor = Color.argb(240, 255, 236, 230),
        toolbarPressedColor = Color.argb(56, 255, 210, 190),
        accentDotColor = Color.argb(255, 253, 164, 175)
    )

    val EMERALD_FROST = GlassThemePalette(
        id = "emerald_frost",
        displayName = "Mint Frost Fur",
        bgTopColor = Color.argb(224, 14, 31, 29),
        bgBottomColor = Color.argb(242, 8, 18, 17),
        furTintColor = Color.argb(255, 212, 248, 234),
        furPressedMultiplyColor = Color.argb(255, 212, 248, 234),
        furPressedGlowColor = 0,
        keyTextColor = Color.argb(250, 14, 46, 38),
        secondaryTextColor = Color.argb(235, 24, 62, 52),
        toolbarIconColor = Color.argb(240, 226, 250, 244),
        toolbarPressedColor = Color.argb(56, 167, 243, 208),
        accentDotColor = Color.argb(255, 110, 231, 183)
    )

    val ALL = listOf(DARK_GLASS, MIDNIGHT_SAPPHIRE, WARM_SMOKED, EMERALD_FROST)

    fun findById(id: String?): GlassThemePalette =
        ALL.firstOrNull { it.id == id } ?: DARK_GLASS

    fun nextAfter(currentId: String): GlassThemePalette {
        val index = ALL.indexOfFirst { it.id == currentId }
        val nextIndex = if (index < 0) 0 else (index + 1) % ALL.size
        return ALL[nextIndex]
    }
}
