package com.example.keyboard

import android.content.Context
import android.content.SharedPreferences

/**
 * Lightweight SharedPreferences persistence shared between the companion app
 * and GlassKeyboardService so appearance/behavior settings sync immediately.
 */
data class GlassKeyboardSettings(
    val themeId: String = GlassKeyboardThemes.DARK_GLASS.id,
    val hapticEnabled: Boolean = true,
    val showNumberRow: Boolean = true,
    val showEmojiStrip: Boolean = true,
    val inputLanguageId: String = InputLanguage.ENGLISH.id
)

object GlassKeyboardPreferences {
    private const val PREFS_NAME = "glasskey_preferences"
    private const val KEY_THEME_ID = "theme_id"
    private const val KEY_HAPTIC = "haptic_enabled"
    private const val KEY_NUMBER_ROW = "show_number_row"
    private const val KEY_EMOJI_STRIP = "show_emoji_strip"
    private const val KEY_INPUT_LANGUAGE = "input_language_id"

    private fun prefs(context: Context): SharedPreferences =
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    fun load(context: Context): GlassKeyboardSettings {
        val p = prefs(context)
        return GlassKeyboardSettings(
            themeId = p.getString(KEY_THEME_ID, GlassKeyboardThemes.DARK_GLASS.id)
                ?: GlassKeyboardThemes.DARK_GLASS.id,
            hapticEnabled = p.getBoolean(KEY_HAPTIC, true),
            showNumberRow = p.getBoolean(KEY_NUMBER_ROW, true),
            showEmojiStrip = p.getBoolean(KEY_EMOJI_STRIP, true),
            inputLanguageId = p.getString(KEY_INPUT_LANGUAGE, InputLanguage.ENGLISH.id)
                ?: InputLanguage.ENGLISH.id
        )
    }

    fun saveThemeId(context: Context, themeId: String) {
        prefs(context).edit().putString(KEY_THEME_ID, themeId).apply()
    }

    fun saveHapticEnabled(context: Context, enabled: Boolean) {
        prefs(context).edit().putBoolean(KEY_HAPTIC, enabled).apply()
    }

    fun saveShowNumberRow(context: Context, show: Boolean) {
        prefs(context).edit().putBoolean(KEY_NUMBER_ROW, show).apply()
    }

    fun saveShowEmojiStrip(context: Context, show: Boolean) {
        prefs(context).edit().putBoolean(KEY_EMOJI_STRIP, show).apply()
    }

    fun saveInputLanguageId(context: Context, languageId: String) {
        prefs(context).edit().putString(KEY_INPUT_LANGUAGE, languageId).apply()
    }
}
