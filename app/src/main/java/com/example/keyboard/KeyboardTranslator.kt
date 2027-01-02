package com.example.keyboard

import android.content.Context
import android.content.SharedPreferences
// Temporarily commented out to reduce APK size (~62 MB saved).
// Uncomment these imports along with `implementation(libs.mlkit.translate)` in app/build.gradle.kts
// and the ML Kit blocks below to re-enable offline/on-device ML Kit translation.
/*
import com.google.mlkit.common.model.DownloadConditions
import com.google.mlkit.nl.translate.TranslateLanguage
import com.google.mlkit.nl.translate.Translation
import com.google.mlkit.nl.translate.Translator
import com.google.mlkit.nl.translate.TranslatorOptions
*/

data class TranslateLangOption(
    val mlKitCode: String,
    val shortName: String,
    val displayName: String
)

sealed class TranslationResultState {
    data object Idle : TranslationResultState()
    data object DownloadingModel : TranslationResultState()
    data object Translating : TranslationResultState()
    data class Success(val translatedText: String) : TranslationResultState()
    data class Error(val message: String) : TranslationResultState()
}

/**
 * On-device ML Kit translator for the inline GlassKey keyboard Translate bar.
 * Currently paused (code preserved in comments) to keep the APK lightweight.
 */
class KeyboardTranslator(context: Context) {

    private val appContext = context.applicationContext
    // private var activeTranslator: Translator? = null
    private var activeSourceCode: String? = null
    private var activeTargetCode: String? = null
    private var latestRequestId: Long = 0L

    private fun prefs(): SharedPreferences =
        appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    fun getSavedSourceCode(): String =
        prefs().getString(KEY_SOURCE_LANG, CODE_ENGLISH) ?: CODE_ENGLISH

    fun getSavedTargetCode(): String =
        prefs().getString(KEY_TARGET_LANG, CODE_BENGALI) ?: CODE_BENGALI

    fun saveLanguagePair(sourceCode: String, targetCode: String) {
        prefs().edit()
            .putString(KEY_SOURCE_LANG, sourceCode)
            .putString(KEY_TARGET_LANG, targetCode)
            .apply()
    }

    fun ensureModelReady(
        @Suppress("UNUSED_PARAMETER") sourceCode: String,
        @Suppress("UNUSED_PARAMETER") targetCode: String,
        onState: (TranslationResultState) -> Unit
    ) {
        onState(TranslationResultState.Idle)
        /*
        if (sourceCode == targetCode) {
            onState(TranslationResultState.Idle)
            return
        }
        val translator = getOrCreateTranslator(sourceCode, targetCode)
        onState(TranslationResultState.DownloadingModel)
        val conditions = DownloadConditions.Builder().build()
        translator.downloadModelIfNeeded(conditions)
            .addOnSuccessListener {
                onState(TranslationResultState.Idle)
            }
            .addOnFailureListener { e ->
                onState(TranslationResultState.Error(e.localizedMessage ?: "Model download failed"))
            }
        */
    }

    fun translate(
        text: String,
        sourceCode: String,
        targetCode: String,
        onState: (TranslationResultState) -> Unit
    ) {
        val trimmed = text.trim()
        if (trimmed.isEmpty()) {
            latestRequestId++
            onState(TranslationResultState.Idle)
            return
        }
        if (sourceCode == targetCode) {
            onState(TranslationResultState.Success(text))
            return
        }
        onState(TranslationResultState.Error("Translate paused to reduce APK size"))
        /*
        val requestId = ++latestRequestId
        val translator = getOrCreateTranslator(sourceCode, targetCode)
        onState(TranslationResultState.DownloadingModel)

        val conditions = DownloadConditions.Builder().build()
        translator.downloadModelIfNeeded(conditions)
            .addOnSuccessListener {
                if (requestId != latestRequestId) return@addOnSuccessListener
                onState(TranslationResultState.Translating)
                translator.translate(text)
                    .addOnSuccessListener { output ->
                        if (requestId != latestRequestId) return@addOnSuccessListener
                        onState(TranslationResultState.Success(output))
                    }
                    .addOnFailureListener { e ->
                        if (requestId != latestRequestId) return@addOnFailureListener
                        onState(
                            TranslationResultState.Error(
                                e.localizedMessage ?: "Translation unavailable"
                            )
                        )
                    }
            }
            .addOnFailureListener { e ->
                if (requestId != latestRequestId) return@addOnFailureListener
                onState(
                    TranslationResultState.Error(
                        e.localizedMessage ?: "Check internet for first model download"
                    )
                )
            }
        */
    }

    fun close() {
        latestRequestId++
        /*
        activeTranslator?.close()
        activeTranslator = null
        */
        activeSourceCode = null
        activeTargetCode = null
    }

    /*
    private fun getOrCreateTranslator(sourceCode: String, targetCode: String): Translator {
        val current = activeTranslator
        if (current != null && activeSourceCode == sourceCode && activeTargetCode == targetCode) {
            return current
        }
        current?.close()
        val options = TranslatorOptions.Builder()
            .setSourceLanguage(sourceCode)
            .setTargetLanguage(targetCode)
            .build()
        val created = Translation.getClient(options)
        activeTranslator = created
        activeSourceCode = sourceCode
        activeTargetCode = targetCode
        return created
    }
    */

    companion object {
        private const val PREFS_NAME = "glasskey_translator_prefs"
        private const val KEY_SOURCE_LANG = "source_lang"
        private const val KEY_TARGET_LANG = "target_lang"

        // Matches com.google.mlkit.nl.translate.TranslateLanguage constants
        private const val CODE_ENGLISH = "en"
        private const val CODE_BENGALI = "bn"

        val SUPPORTED_LANGUAGES: List<TranslateLangOption> = listOf(
            TranslateLangOption("en", "EN", "English"),
            TranslateLangOption("bn", "BN", "বাংলা"),
            TranslateLangOption("hi", "HI", "हिन्दी"),
            TranslateLangOption("ar", "AR", "العربية"),
            TranslateLangOption("ur", "UR", "اردو"),
            TranslateLangOption("es", "ES", "Español"),
            TranslateLangOption("fr", "FR", "Français"),
            TranslateLangOption("de", "DE", "Deutsch"),
            TranslateLangOption("pt", "PT", "Português"),
            TranslateLangOption("tr", "TR", "Türkçe"),
            TranslateLangOption("ru", "RU", "Русский"),
            TranslateLangOption("ja", "JA", "日本語"),
            TranslateLangOption("ko", "KO", "한국어"),
            TranslateLangOption("zh", "ZH", "中文")
        )

        fun findLanguage(code: String): TranslateLangOption =
            SUPPORTED_LANGUAGES.firstOrNull { it.mlKitCode == code } ?: SUPPORTED_LANGUAGES.first()
    }
}
