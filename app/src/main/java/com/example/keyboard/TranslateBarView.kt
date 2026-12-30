package com.example.keyboard

import android.content.Context
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.GradientDrawable
import android.os.Handler
import android.os.Looper
import android.text.TextUtils
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.PopupWindow
import android.widget.ScrollView
import android.widget.TextView

/**
 * Compact inline Translator bar shown above the QWERTY / Symbols deck when Translate is opened
 * from the More Tools menu.
 *
 * Users type normally on GlassKey (or pull selected/existing editor text via "Box"), preview
 * real ML Kit translation output live, and tap "Insert" (or press Enter) to commit directly
 * into the active text box.
 */
class TranslateBarView(
    context: Context,
    private val translator: KeyboardTranslator,
    private val onHaptic: () -> Unit,
    private val onGrabTextRequested: () -> String,
    private val onCommitTranslatedText: (String) -> Unit,
    private val onCloseTranslate: () -> Unit,
    private val onLanguagePairChanged: (TranslateLangOption, TranslateLangOption) -> Unit
) : LinearLayout(context) {

    private val boldTypeface: Typeface = Typeface.create("sans-serif", Typeface.BOLD)
    private val mediumTypeface: Typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
    private val mainHandler = Handler(Looper.getMainLooper())

    var sourceCode: String = translator.getSavedSourceCode()
        private set
    var targetCode: String = translator.getSavedTargetCode()
        private set

    private var draftText: String = ""
    private var latestTranslation: String = ""
    private var currentState: TranslationResultState = TranslationResultState.Idle

    private lateinit var sourceLangBtn: TextView
    private lateinit var swapLangBtn: TextView
    private lateinit var targetLangBtn: TextView
    private lateinit var grabBoxBtn: TextView
    private lateinit var closeBtn: TextView
    private lateinit var draftPreviewLabel: TextView
    private lateinit var outputPreviewLabel: TextView
    private lateinit var insertBtn: TextView

    private var langPickerPopup: PopupWindow? = null
    private var langPickerList: LinearLayout? = null
    private val popupLoc = IntArray(2)

    private val translateDebounceRunnable = Runnable {
        executeTranslationNow()
    }

    init {
        orientation = VERTICAL
        layoutParams = LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply {
            bottomMargin = dp(4f)
        }
        background = GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = dpF(14f)
            setColor(Color.argb(185, 22, 26, 36))
            setStroke(dp(1f).coerceAtLeast(1), Color.argb(72, 148, 163, 184))
        }
        setPadding(dp(8f), dp(6f), dp(8f), dp(6f))
        buildUi()
        syncLanguageButtons()
        renderDraftAndOutput()
    }

    override fun onDetachedFromWindow() {
        mainHandler.removeCallbacks(translateDebounceRunnable)
        dismissLanguagePicker()
        super.onDetachedFromWindow()
    }

    fun onOpened(initialText: String) {
        if (initialText.isNotBlank()) {
            draftText = initialText.trim()
            scheduleTranslation(immediate = true)
        } else {
            renderDraftAndOutput()
            translator.ensureModelReady(sourceCode, targetCode) { state ->
                if (draftText.isEmpty()) {
                    currentState = state
                    renderDraftAndOutput()
                }
            }
        }
    }

    fun appendText(text: String) {
        if (text.isEmpty()) return
        draftText += text
        scheduleTranslation(immediate = false)
    }

    fun backspace() {
        if (draftText.isEmpty()) return
        val len = draftText.length
        draftText = if (len >= 2 && Character.isSurrogatePair(draftText[len - 2], draftText[len - 1])) {
            draftText.dropLast(2)
        } else {
            draftText.dropLast(1)
        }
        scheduleTranslation(immediate = draftText.isEmpty())
    }

    fun commitOrFinish(): Boolean {
        val output = latestTranslation.trim()
        return if (output.isNotEmpty()) {
            onCommitTranslatedText(output)
            clearDraft()
            true
        } else if (draftText.isNotBlank()) {
            onCommitTranslatedText(draftText)
            clearDraft()
            true
        } else {
            false
        }
    }

    fun clearDraft() {
        mainHandler.removeCallbacks(translateDebounceRunnable)
        draftText = ""
        latestTranslation = ""
        currentState = TranslationResultState.Idle
        renderDraftAndOutput()
    }

    fun dismissLanguagePicker() {
        val popup = langPickerPopup ?: return
        if (popup.isShowing) {
            try {
                popup.dismiss()
            } catch (_: IllegalArgumentException) {
                // Detached
            }
        }
    }

    private fun buildUi() {
        // Row 1: Language pair selector + Swap + Grab Box text + Clear/Close
        val topRow = LinearLayout(context).apply {
            orientation = HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutParams = LayoutParams(LayoutParams.MATCH_PARENT, dp(34f))
        }

        sourceLangBtn = createLangChip {
            showLanguagePicker(anchor = sourceLangBtn, isSelectingSource = true)
        }
        topRow.addView(sourceLangBtn)

        swapLangBtn = TextView(context).apply {
            text = "⇄"
            textSize = 16f
            typeface = boldTypeface
            setTextColor(Color.rgb(125, 211, 252))
            gravity = Gravity.CENTER
            isClickable = true
            isFocusable = true
            minimumHeight = dp(34f)
            contentDescription = "Swap languages"
            background = createPillSelector(Color.argb(65, 56, 189, 248), Color.TRANSPARENT, 8f)
            layoutParams = LayoutParams(dp(36f), LayoutParams.MATCH_PARENT).apply {
                setMargins(dp(2f), 0, dp(2f), 0)
            }
            setOnClickListener {
                onHaptic()
                val oldSource = sourceCode
                sourceCode = targetCode
                targetCode = oldSource
                translator.saveLanguagePair(sourceCode, targetCode)
                syncLanguageButtons()
                onLanguagePairChanged(
                    KeyboardTranslator.findLanguage(sourceCode),
                    KeyboardTranslator.findLanguage(targetCode)
                )
                if (draftText.isNotBlank()) {
                    scheduleTranslation(immediate = true)
                }
            }
        }
        topRow.addView(swapLangBtn)

        targetLangBtn = createLangChip {
            showLanguagePicker(anchor = targetLangBtn, isSelectingSource = false)
        }
        topRow.addView(targetLangBtn)

        topRow.addView(View(context).apply {
            layoutParams = LayoutParams(0, LayoutParams.MATCH_PARENT, 1f)
        })

        grabBoxBtn = TextView(context).apply {
            text = "Box"
            textSize = 12f
            typeface = boldTypeface
            setTextColor(Color.rgb(226, 232, 240))
            gravity = Gravity.CENTER
            isClickable = true
            isFocusable = true
            contentDescription = "Translate text from box"
            background = createPillSelector(
                Color.argb(95, 100, 116, 139),
                Color.argb(45, 148, 163, 184),
                9f
            )
            layoutParams = LayoutParams(LayoutParams.WRAP_CONTENT, dp(28f)).apply {
                marginEnd = dp(6f)
            }
            setPadding(dp(10f), 0, dp(10f), 0)
            setOnClickListener {
                onHaptic()
                val grabbed = onGrabTextRequested().trim()
                if (grabbed.isNotEmpty()) {
                    draftText = grabbed
                    scheduleTranslation(immediate = true)
                }
            }
        }
        topRow.addView(grabBoxBtn)

        closeBtn = TextView(context).apply {
            text = "✕"
            textSize = 15f
            typeface = boldTypeface
            setTextColor(Color.rgb(248, 113, 113))
            gravity = Gravity.CENTER
            isClickable = true
            isFocusable = true
            contentDescription = "Close translate"
            background = createPillSelector(Color.argb(80, 248, 113, 113), Color.TRANSPARENT, 9f)
            layoutParams = LayoutParams(dp(34f), dp(30f))
            setOnClickListener {
                onHaptic()
                dismissLanguagePicker()
                onCloseTranslate()
            }
        }
        topRow.addView(closeBtn)
        addView(topRow)

        // Row 2: Live draft input + Live translated output + Insert CTA
        val previewRow = LinearLayout(context).apply {
            orientation = HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutParams = LayoutParams(LayoutParams.MATCH_PARENT, dp(42f)).apply {
                topMargin = dp(4f)
            }
        }

        draftPreviewLabel = TextView(context).apply {
            textSize = 13f
            typeface = mediumTypeface
            gravity = Gravity.CENTER_VERTICAL
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.START
            isClickable = true
            isFocusable = true
            background = createPillSelector(
                Color.argb(85, 71, 85, 105),
                Color.argb(46, 51, 65, 85),
                10f
            )
            layoutParams = LayoutParams(0, LayoutParams.MATCH_PARENT, 1f).apply {
                marginEnd = dp(4f)
            }
            setPadding(dp(10f), 0, dp(10f), 0)
            setOnClickListener {
                if (draftText.isNotEmpty()) {
                    onHaptic()
                    clearDraft()
                }
            }
        }
        previewRow.addView(draftPreviewLabel)

        outputPreviewLabel = TextView(context).apply {
            textSize = 13.5f
            typeface = boldTypeface
            gravity = Gravity.CENTER_VERTICAL
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
            isClickable = true
            isFocusable = true
            background = createPillSelector(
                Color.argb(95, 14, 165, 233),
                Color.argb(46, 30, 58, 138),
                10f
            )
            layoutParams = LayoutParams(0, LayoutParams.MATCH_PARENT, 1.15f).apply {
                marginEnd = dp(6f)
            }
            setPadding(dp(10f), 0, dp(10f), 0)
            setOnClickListener {
                if (latestTranslation.isNotEmpty()) {
                    onHaptic()
                    commitOrFinish()
                }
            }
        }
        previewRow.addView(outputPreviewLabel)

        insertBtn = TextView(context).apply {
            text = "Insert"
            textSize = 12.5f
            typeface = boldTypeface
            setTextColor(Color.WHITE)
            gravity = Gravity.CENTER
            isClickable = true
            isFocusable = true
            contentDescription = "Insert translated text"
            background = createPillSelector(
                Color.rgb(2, 132, 199),
                Color.rgb(26, 140, 255),
                10f
            )
            layoutParams = LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.MATCH_PARENT)
            setPadding(dp(12f), 0, dp(12f), 0)
            setOnClickListener {
                if (draftText.isNotBlank() || latestTranslation.isNotBlank()) {
                    onHaptic()
                    commitOrFinish()
                }
            }
        }
        previewRow.addView(insertBtn)
        addView(previewRow)
    }

    private fun createLangChip(onClick: () -> Unit): TextView {
        return TextView(context).apply {
            textSize = 12.5f
            typeface = boldTypeface
            setTextColor(Color.rgb(241, 245, 249))
            gravity = Gravity.CENTER
            maxLines = 1
            isClickable = true
            isFocusable = true
            background = createPillSelector(
                Color.argb(95, 56, 189, 248),
                Color.argb(56, 51, 65, 85),
                9f
            )
            layoutParams = LayoutParams(LayoutParams.WRAP_CONTENT, dp(28f))
            setPadding(dp(10f), 0, dp(10f), 0)
            setOnClickListener {
                onHaptic()
                onClick()
            }
        }
    }

    private fun syncLanguageButtons() {
        val src = KeyboardTranslator.findLanguage(sourceCode)
        val tgt = KeyboardTranslator.findLanguage(targetCode)
        sourceLangBtn.text = "${src.displayName} ▾"
        targetLangBtn.text = "${tgt.displayName} ▾"
    }

    private fun scheduleTranslation(immediate: Boolean) {
        mainHandler.removeCallbacks(translateDebounceRunnable)
        renderDraftAndOutput()
        if (draftText.isBlank()) {
            latestTranslation = ""
            currentState = TranslationResultState.Idle
            renderDraftAndOutput()
            return
        }
        if (immediate) {
            executeTranslationNow()
        } else {
            currentState = TranslationResultState.Translating
            renderDraftAndOutput()
            mainHandler.postDelayed(translateDebounceRunnable, TRANSLATE_DEBOUNCE_MS)
        }
    }

    private fun executeTranslationNow() {
        val input = draftText
        if (input.isBlank()) {
            latestTranslation = ""
            currentState = TranslationResultState.Idle
            renderDraftAndOutput()
            return
        }
        translator.translate(input, sourceCode, targetCode) { state ->
            currentState = state
            if (state is TranslationResultState.Success) {
                latestTranslation = state.translatedText
            }
            renderDraftAndOutput()
        }
    }

    private fun renderDraftAndOutput() {
        if (draftText.isEmpty()) {
            draftPreviewLabel.text = "Type to translate… (tap here clears)"
            draftPreviewLabel.setTextColor(Color.argb(160, 148, 163, 184))
        } else {
            draftPreviewLabel.text = draftText
            draftPreviewLabel.setTextColor(Color.rgb(248, 250, 252))
        }

        when (val st = currentState) {
            TranslationResultState.Idle -> {
                outputPreviewLabel.text = if (draftText.isEmpty()) {
                    "Translation preview"
                } else {
                    latestTranslation.ifEmpty { "Ready" }
                }
                outputPreviewLabel.setTextColor(Color.argb(175, 186, 230, 253))
            }
            TranslationResultState.DownloadingModel -> {
                outputPreviewLabel.text = "Downloading language pack…"
                outputPreviewLabel.setTextColor(Color.rgb(253, 224, 71))
            }
            TranslationResultState.Translating -> {
                outputPreviewLabel.text = latestTranslation.ifEmpty { "Translating…" }
                outputPreviewLabel.setTextColor(Color.rgb(125, 211, 252))
            }
            is TranslationResultState.Success -> {
                outputPreviewLabel.text = st.translatedText
                outputPreviewLabel.setTextColor(Color.WHITE)
            }
            is TranslationResultState.Error -> {
                outputPreviewLabel.text = st.message
                outputPreviewLabel.setTextColor(Color.rgb(252, 165, 165))
            }
        }

        val canInsert = draftText.isNotBlank() || latestTranslation.isNotBlank()
        insertBtn.alpha = if (canInsert) 1.0f else 0.45f
    }

    private fun showLanguagePicker(anchor: View, isSelectingSource: Boolean) {
        if (!isAttachedToWindow || windowToken == null) return
        val existing = langPickerPopup
        if (existing?.isShowing == true) {
            dismissLanguagePicker()
            return
        }

        val popup = ensureLangPickerPopup()
        val list = langPickerList ?: return
        list.removeAllViews()

        val selectedCode = if (isSelectingSource) sourceCode else targetCode
        KeyboardTranslator.SUPPORTED_LANGUAGES.forEach { option ->
            val isSelected = option.mlKitCode == selectedCode
            list.addView(TextView(context).apply {
                text = "${option.displayName} (${option.shortName})"
                textSize = 14f
                typeface = if (isSelected) boldTypeface else mediumTypeface
                setTextColor(if (isSelected) Color.rgb(56, 189, 248) else Color.rgb(241, 245, 249))
                gravity = Gravity.CENTER_VERTICAL
                isClickable = true
                isFocusable = true
                background = createPillSelector(
                    Color.argb(90, 56, 189, 248),
                    if (isSelected) Color.argb(46, 56, 189, 248) else Color.TRANSPARENT,
                    8f
                )
                layoutParams = LayoutParams(LayoutParams.MATCH_PARENT, dp(40f)).apply {
                    bottomMargin = dp(2f)
                }
                setPadding(dp(12f), 0, dp(12f), 0)
                setOnClickListener {
                    onHaptic()
                    if (isSelectingSource) {
                        if (option.mlKitCode == targetCode) {
                            targetCode = sourceCode
                        }
                        sourceCode = option.mlKitCode
                    } else {
                        if (option.mlKitCode == sourceCode) {
                            sourceCode = targetCode
                        }
                        targetCode = option.mlKitCode
                    }
                    translator.saveLanguagePair(sourceCode, targetCode)
                    syncLanguageButtons()
                    onLanguagePairChanged(
                        KeyboardTranslator.findLanguage(sourceCode),
                        KeyboardTranslator.findLanguage(targetCode)
                    )
                    dismissLanguagePicker()
                    if (draftText.isNotBlank()) {
                        scheduleTranslation(immediate = true)
                    } else {
                        translator.ensureModelReady(sourceCode, targetCode) { st ->
                            if (draftText.isEmpty()) {
                                currentState = st
                                renderDraftAndOutput()
                            }
                        }
                    }
                }
            })
        }

        anchor.getLocationInWindow(popupLoc)
        val popupW = dp(185f)
        val popupH = dp(240f)
        val screenW = resources.displayMetrics.widthPixels
        val x = popupLoc[0].coerceIn(dp(6f), (screenW - popupW - dp(6f)).coerceAtLeast(dp(6f)))
        val y = (popupLoc[1] - popupH - dp(4f)).coerceAtLeast(dp(8f))

        try {
            popup.width = popupW
            popup.height = popupH
            popup.showAtLocation(this, Gravity.NO_GRAVITY, x, y)
        } catch (_: RuntimeException) {
            // Detached
        }
    }

    private fun ensureLangPickerPopup(): PopupWindow {
        langPickerPopup?.let { return it }
        val card = LinearLayout(context).apply {
            orientation = VERTICAL
            background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = dpF(14f)
                setColor(Color.argb(246, 20, 24, 34))
                setStroke(dp(1f).coerceAtLeast(1), Color.argb(95, 148, 163, 184))
            }
            setPadding(dp(6f), dp(6f), dp(6f), dp(6f))
        }
        val scroll = ScrollView(context).apply {
            isVerticalScrollBarEnabled = false
            layoutParams = LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT)
        }
        val list = LinearLayout(context).apply {
            orientation = VERTICAL
            layoutParams = FrameLayout.LayoutParams(
                LayoutParams.MATCH_PARENT,
                LayoutParams.WRAP_CONTENT
            )
        }
        langPickerList = list
        scroll.addView(list)
        card.addView(scroll)

        val popup = PopupWindow(card, dp(185f), dp(240f), false).apply {
            isOutsideTouchable = true
            isFocusable = false
            setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
        }
        langPickerPopup = popup
        return popup
    }

    private fun createPillSelector(pressedColor: Int, normalColor: Int, radiusDp: Float) =
        android.graphics.drawable.StateListDrawable().apply {
            val r = dpF(radiusDp)
            addState(
                intArrayOf(android.R.attr.state_pressed),
                GradientDrawable().apply {
                    shape = GradientDrawable.RECTANGLE
                    cornerRadius = r
                    setColor(pressedColor)
                }
            )
            addState(
                android.util.StateSet.WILD_CARD,
                GradientDrawable().apply {
                    shape = GradientDrawable.RECTANGLE
                    cornerRadius = r
                    setColor(normalColor)
                }
            )
        }

    private fun dp(value: Float): Int =
        TypedValue.applyDimension(
            TypedValue.COMPLEX_UNIT_DIP,
            value,
            context.resources.displayMetrics
        ).toInt()

    private fun dpF(value: Float): Float =
        TypedValue.applyDimension(
            TypedValue.COMPLEX_UNIT_DIP,
            value,
            context.resources.displayMetrics
        )

    private companion object {
        const val TRANSLATE_DEBOUNCE_MS = 280L
    }
}
