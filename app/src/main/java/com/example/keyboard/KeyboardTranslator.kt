package com.example.keyboard

import android.content.Context
import android.content.SharedPreferences
import com.google.mlkit.common.model.DownloadConditions
import com.google.mlkit.nl.translate.TranslateLanguage
import com.google.mlkit.nl.translate.Translation
import com.google.mlkit.nl.translate.Translator
import com.google.mlkit.nl.translate.TranslatorOptions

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
 * Automatically downloads language models once (works on Wi-Fi or mobile data),
 * caches the active Translator, and stores the user's preferred language pair.
 */
class KeyboardTranslator(context: Context) {

    private val appContext = context.applicationContext
    private var activeTranslator: Translator? = null
    private var activeSourceCode: String? = null
    private var activeTargetCode: String? = null
    private var latestRequestId: Long = 0L

    private fun prefs(): SharedPreferences =
        appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    fun getSavedSourceCode(): String =
        prefs().getString(KEY_SOURCE_LANG, TranslateLanguage.ENGLISH) ?: TranslateLanguage.ENGLISH

    fun getSavedTargetCode(): String =
        prefs().getString(KEY_TARGET_LANG, TranslateLanguage.BENGALI) ?: TranslateLanguage.BENGALI

    fun saveLanguagePair(sourceCode: String, targetCode: String) {
        prefs().edit()
            .putString(KEY_SOURCE_LANG, sourceCode)
            .putString(KEY_TARGET_LANG, targetCode)
            .apply()
    }

    fun ensureModelReady(
        sourceCode: String,
        targetCode: String,
        onState: (TranslationResultState) -> Unit
    ) {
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
    }

    fun close() {
        latestRequestId++
        activeTranslator?.close()
        activeTranslator = null
        activeSourceCode = null
        activeTargetCode = null
    }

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

    companion object {
        private const val PREFS_NAME = "glasskey_translator_prefs"
        private const val KEY_SOURCE_LANG = "source_lang"
        private const val KEY_TARGET_LANG = "target_lang"

        val SUPPORTED_LANGUAGES: List<TranslateLangOption> = listOf(
            TranslateLangOption(TranslateLanguage.ENGLISH, "EN", "English"),
            TranslateLangOption(TranslateLanguage.BENGALI, "BN", "বাংলা"),
            TranslateLangOption(TranslateLanguage.HINDI, "HI", "हिन्दी"),
            TranslateLangOption(TranslateLanguage.ARABIC, "AR", "العربية"),
            TranslateLangOption(TranslateLanguage.URDU, "UR", "اردو"),
            TranslateLangOption(TranslateLanguage.SPANISH, "ES", "Español"),
            TranslateLangOption(TranslateLanguage.FRENCH, "FR", "Français"),
            TranslateLangOption(TranslateLanguage.GERMAN, "DE", "Deutsch"),
            TranslateLangOption(TranslateLanguage.PORTUGUESE, "PT", "Português"),
            TranslateLangOption(TranslateLanguage.TURKISH, "TR", "Türkçe"),
            TranslateLangOption(TranslateLanguage.RUSSIAN, "RU", "Русский"),
            TranslateLangOption(TranslateLanguage.JAPANESE, "JA", "日本語"),
            TranslateLangOption(TranslateLanguage.KOREAN, "KO", "한국어"),
            TranslateLangOption(TranslateLanguage.CHINESE, "ZH", "中文")
        )

        fun findLanguage(code: String): TranslateLangOption =
            SUPPORTED_LANGUAGES.firstOrNull { it.mlKitCode == code } ?: SUPPORTED_LANGUAGES.first()
    }
}
