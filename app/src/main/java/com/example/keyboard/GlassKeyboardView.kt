package com.example.keyboard

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.text.TextUtils
import android.util.TypedValue
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.animation.DecelerateInterpolator
import android.widget.FrameLayout
import android.widget.ImageButton
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.PopupWindow
import android.widget.ScrollView
import android.widget.TextView
import kotlin.math.abs

/**
 * Programmatic Android keyboard UI built using pure Kotlin View / ViewGroup classes
 * with zero XML layout files.
 *
 * Every keyboard key is rendered purely using the user-provided fluffy PNG assets
 * with zero borders, zero strokes, and zero rectangular box backgrounds.
 */
class GlassKeyboardView(
    context: Context,
    initialSettings: GlassKeyboardSettings = GlassKeyboardPreferences.load(context)
) : LinearLayout(context) {

    var listener: GlassKeyboardListener? = null

    private var settings: GlassKeyboardSettings = initialSettings
    private var palette: GlassThemePalette = GlassKeyboardThemes.findById(initialSettings.themeId)
    private var mode: KeyboardMode = KeyboardMode.QWERTY
    private var shiftState: ShiftState = ShiftState.OFF
    private var isShiftAutoApplied: Boolean = false
    private var imeActionType: ImeActionType = ImeActionType.ENTER
    private var inputLanguage: InputLanguage = InputLanguage.fromId(initialSettings.inputLanguageId)
    private var languageLabel: String = inputLanguage.spaceLabel

    // Pre-allocated views & drawables for fast, zero-recreation state updates
    private val letterKeyViews = mutableListOf<FurKeyView>()
    private var utilityToolbarRow: LinearLayout? = null
    private var numberRowView: LinearLayout? = null
    private var qwertyContainer: LinearLayout? = null
    private var symbolsContainer: LinearLayout? = null
    private var emojiPanelView: EmojiPanelView? = null
    private var clipboardPanelContainer: View? = null
    private var clipboardPanelView: ClipboardPanelView? = null
    private var cursorPadContainer: LinearLayout? = null
    private var editPadView: EditPadView? = null
    private var numPadContainer: View? = null
    private var numPadView: NumPadView? = null
    private var moreToolsContainer: MoreToolsView? = null
    private var translateBarView: TranslateBarView? = null
    private var deckContainer: FrameLayout? = null

    private var selectedCharCount: Int = 0
    private var canUndoState: Boolean = true
    private var canRedoState: Boolean = true
    private var isTranslateMode: Boolean = false
    private val keyboardTranslator: KeyboardTranslator by lazy { KeyboardTranslator(context) }

    private var shiftButton: ImageButton? = null
    private var shiftIconDrawable: ShiftIconDrawable? = null
    private var enterButton: ImageButton? = null
    private var enterIconDrawable: EnterActionIconDrawable? = null
    private var modeSwitchKey: FurKeyView? = null
    private var symbolsModeSwitchKey: FurKeyView? = null
    private var periodKeyView: FurKeyView? = null
    private var symbolsPeriodKeyView: FurKeyView? = null
    private var symbolPageToggleKey: TextView? = null
    private var spaceBarView: TextView? = null
    private var symbolsSpaceBarView: TextView? = null

    // Banglish undo/re-pick state (tapping Backspace once after Space recalls alternate spellings)
    private data class LastBanglishCommit(
        val romanInput: String,
        val committedWord: String,
        val alternates: List<String>,
        val hasTrailingSpace: Boolean
    )
    private var lastBanglishCommit: LastBanglishCommit? = null
    private var rePickReplaceWordLen: Int = 0
    private var consecutiveCommaCount: Int = 0
    private var isFastMessageMode: Boolean = false

    // Dual-state toolbar (Utility icons <-> Live Word Suggestion Bar)
    private var isSuggestionMode: Boolean = false
    private var currentWordPrefix: String = ""
    private var previousWordForNext: String = ""
    private var currentSuggestions: List<String> = emptyList()
    private var swapToolbarBtn: ImageButton? = null
    private var toolbarIconsHost: LinearLayout? = null
    private var suggestionBarHost: LinearLayout? = null
    private val suggestionSlotViews = mutableListOf<TextView>()
    private var suggestionMoreCue: TextView? = null
    private var suggestionPopup: PopupWindow? = null
    private var suggestionPopupGrid: LinearLayout? = null

    // Inline Voice Mode overlay (matching "Speak now" / "Listening..." reference screenshots)
    private var isVoiceMode: Boolean = false
    private var voiceStatusText: String = "Speak now"
    private var toolbarWrapperFrame: FrameLayout? = null
    private var voiceOverlayRow: FrameLayout? = null
    private var voiceStatusLabel: TextView? = null
    private var voiceWavePill: View? = null

    // Toolbar buttons for active indicator tinting
    private var cursorToolbarBtn: ImageButton? = null
    private var emojiToolbarBtn: ImageButton? = null
    private var clipboardToolbarBtn: ImageButton? = null
    private var numpadToolbarBtn: ImageButton? = null
    private var moreToolbarBtn: ImageButton? = null

    // Symbol row references so switching between SYMBOLS_PRIMARY and SYMBOLS_SECONDARY updates in-place
    private val symbolRow1Views = mutableListOf<FurKeyView>()
    private val symbolRow2Views = mutableListOf<FurKeyView>()
    private val symbolRow3Views = mutableListOf<FurKeyView>()

    // Cached bold typeface for uniform crisp bold key labels
    private val boldTypeface: Typeface = Typeface.create("sans-serif", Typeface.BOLD)

    // Main-thread handler for repeat-delete on Backspace and long-press alternate popups
    private val mainHandler = Handler(Looper.getMainLooper())
    private var isBackspaceRepeating = false
    private val backspaceRepeatRunnable = object : Runnable {
        override fun run() {
            if (!isBackspaceRepeating) return
            performKeyHaptic()
            if (rePickReplaceWordLen > 0) {
                lastBanglishCommit = null
                rePickReplaceWordLen = 0
            }
            dispatchBackspace()
            if (currentWordPrefix.isNotEmpty()) {
                currentWordPrefix = currentWordPrefix.dropLast(1)
                if (isSuggestionMode) refreshSuggestions()
            }
            mainHandler.postDelayed(this, BACKSPACE_REPEAT_INTERVAL_MS)
        }
    }

    // Shift double-tap tracking
    private var lastShiftTapTimeMs: Long = 0L

    // Single reusable borderless fluffy fur key preview popup (zero allocation per tap)
    private var keyPreviewPopup: PopupWindow? = null
    private var keyPreviewRoot: FrameLayout? = null
    private var keyPreviewLabel: TextView? = null
    private val anchorLocation = IntArray(2)
    private val dismissPreviewRunnable = Runnable { hideKeyPreview() }

    // Reusable long-press fluffy fur alternate symbol suggestion popup
    private var altPopup: PopupWindow? = null
    private var altPopupRow: LinearLayout? = null
    private val altItemViews = mutableListOf<TextView>()
    private var activeAltItems: List<String> = emptyList()
    private var selectedAltIndex: Int = -1
    private var isAltPopupShowing: Boolean = false
    private var activeLongPressView: FurKeyView? = null
    private var longPressActionConsumed: Boolean = false
    private val altRowScreenLocation = IntArray(2)
    private var activeEnterLongPressView: View? = null
    private var enterLongPressConsumed: Boolean = false
    private val enterLongPressRunnable = Runnable {
        val anchor = activeEnterLongPressView ?: return@Runnable
        if (inputLanguage == InputLanguage.BANGLISH) {
            enterLongPressConsumed = true
            showAltSuggestionPopup(anchor, BanglishEngine.BENGALI_SPECIAL_MARKS)
        }
    }
    private val longPressRunnable = Runnable {
        val anchor = activeLongPressView ?: return@Runnable
        val shortcut = anchor.clipboardShortcut
        if (shortcut != null) {
            longPressActionConsumed = true
            hideKeyPreviewImmediately()
            performKeyHaptic()
            when (shortcut) {
                "x" -> listener?.onCut()
                "c" -> listener?.onCopy()
                "v" -> dispatchPaste()
            }
            return@Runnable
        }
        val items = anchor.alternates
        if (items.isNotEmpty()) {
            showAltSuggestionPopup(anchor, items)
        }
    }

    init {
        orientation = VERTICAL
        layoutParams = LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT)
        clipChildren = false
        clipToPadding = false
        buildCompleteHierarchy()
    }

    override fun onDetachedFromWindow() {
        stopBackspaceRepeat()
        cancelPendingLongPress()
        hideKeyPreviewImmediately()
        hideAltSuggestionPopup()
        dismissSuggestionPopup()
        translateBarView?.dismissLanguagePicker()
        keyboardTranslator.close()
        mainHandler.removeCallbacksAndMessages(null)
        super.onDetachedFromWindow()
    }

    fun updateSettings(newSettings: GlassKeyboardSettings) {
        val themeChanged = newSettings.themeId != settings.themeId
        val structureChanged = newSettings.showNumberRow != settings.showNumberRow
        val langChanged = newSettings.inputLanguageId != settings.inputLanguageId
        settings = newSettings
        if (langChanged) {
            inputLanguage = InputLanguage.fromId(newSettings.inputLanguageId)
            languageLabel = inputLanguage.spaceLabel
        }
        if (themeChanged) {
            palette = GlassKeyboardThemes.findById(newSettings.themeId)
        }
        if (themeChanged || structureChanged) {
            buildCompleteHierarchy()
        } else {
            numPadView?.updateShowTopNumberRow(settings.showNumberRow)
            if (langChanged) {
                syncLanguageUi()
            }
        }
    }

    fun updateImeAction(actionType: ImeActionType) {
        imeActionType = actionType
        enterIconDrawable?.actionType = actionType
        numPadView?.updateImeAction(actionType)
    }

    fun updateLanguageLabel(label: String, @Suppress("UNUSED_PARAMETER") shortBadge: String) {
        languageLabel = label
        spaceBarView?.text = label
        symbolsSpaceBarView?.text = label
    }

    fun updateWordPrefix(prefix: String) {
        updateWordContext(prefix, previousWordForNext)
    }

    fun updateWordContext(prefix: String, previousWord: String) {
        if (isFastMessageMode) return
        val isWordChar: (Char) -> Boolean = {
            it.isLetterOrDigit() || it in '\u0980'..'\u09FF' || it == '\'' || it == '-' || it == '^' || it == ':'
        }
        val cleaned = prefix.takeLastWhile(isWordChar)
        val cleanedPrev = previousWord.trim().takeLastWhile(isWordChar)
        if (cleaned != currentWordPrefix || cleanedPrev != previousWordForNext) {
            currentWordPrefix = cleaned
            previousWordForNext = cleanedPrev
            if (isSuggestionMode) {
                refreshSuggestions()
            }
        }
    }

    fun updateSelectionState(
        selectedCount: Int,
        canUndo: Boolean = true,
        canRedo: Boolean = true
    ) {
        selectedCharCount = selectedCount.coerceAtLeast(0)
        canUndoState = canUndo
        canRedoState = canRedo
        editPadView?.updateSelectionState(selectedCharCount, canUndoState, canRedoState)
    }

    fun updateVoiceMode(active: Boolean, statusText: String = "Speak now") {
        isVoiceMode = active
        if (statusText.isNotEmpty()) {
            voiceStatusText = statusText
        }
        voiceStatusLabel?.text = voiceStatusText
        if (active) {
            dismissSuggestionPopup()
            utilityToolbarRow?.visibility = View.INVISIBLE
            voiceOverlayRow?.visibility = View.VISIBLE
        } else {
            voiceOverlayRow?.visibility = View.GONE
            utilityToolbarRow?.visibility = View.VISIBLE
            updateVoiceRmsLevel(0f)
        }
    }

    fun updateVoiceRmsLevel(normalizedLevel: Float) {
        val wave = voiceWavePill ?: return
        val clamped = normalizedLevel.coerceIn(0f, 1f)
        val minW = dp(52f)
        val maxExtraW = dp(76f)
        val targetW = minW + (maxExtraW * clamped).toInt()
        val lp = wave.layoutParams
        if (lp.width != targetW) {
            lp.width = targetW
            wave.layoutParams = lp
        }
        wave.alpha = if (isVoiceMode) (0.35f + clamped * 0.65f) else 0f
    }

    fun updateAutoCapitalize(shouldCap: Boolean) {
        if (inputLanguage == InputLanguage.BANGLISH) {
            // Banglu-style phonetic typing stays naturally lowercase (zero Shift needed)
            if (shiftState != ShiftState.OFF || isShiftAutoApplied) {
                shiftState = ShiftState.OFF
                isShiftAutoApplied = false
                syncLetterKeyCase()
            }
            return
        }
        if (shiftState == ShiftState.CAPS_LOCK) return
        if (shouldCap) {
            if (shiftState == ShiftState.OFF) {
                shiftState = ShiftState.SHIFTED
                isShiftAutoApplied = true
                syncLetterKeyCase()
            }
        } else if (shiftState == ShiftState.SHIFTED && isShiftAutoApplied) {
            shiftState = ShiftState.OFF
            isShiftAutoApplied = false
            syncLetterKeyCase()
        }
    }

    fun resetToQwerty() {
        mode = KeyboardMode.QWERTY
        shiftState = ShiftState.OFF
        isShiftAutoApplied = false
        currentWordPrefix = ""
        previousWordForNext = ""
        lastBanglishCommit = null
        rePickReplaceWordLen = 0
        consecutiveCommaCount = 0
        isFastMessageMode = false
        isTranslateMode = false
        translateBarView?.clearDraft()
        translateBarView?.dismissLanguagePicker()
        editPadView?.resetSelectMode()
        syncModeVisibility()
        syncLetterKeyCase()
        syncLanguageUi()
    }

    private fun buildCompleteHierarchy() {
        stopBackspaceRepeat()
        cancelPendingLongPress()
        hideKeyPreviewImmediately()
        hideAltSuggestionPopup()
        dismissSuggestionPopup()
        refreshKeyPreviewAppearance()
        refreshAltPopupAppearance()
        removeAllViews()
        letterKeyViews.clear()
        symbolRow1Views.clear()
        symbolRow2Views.clear()
        symbolRow3Views.clear()
        suggestionSlotViews.clear()

        val sidePad = dp(4f)
        val topPad = dp(6f)
        val bottomPad = dp(8f)
        setPadding(sidePad, topPad, sidePad, bottomPad)
        background = KeyboardDrawableFactory.createGlassContainerBackground(context, palette)

        // 1. Utility Toolbar wrapped in a FrameLayout so Voice Listening Mode overlays cleanly flush-right
        val toolbarFrame = FrameLayout(context).apply {
            layoutParams = LayoutParams(LayoutParams.MATCH_PARENT, dp(42f)).apply {
                bottomMargin = dp(4f)
            }
            clipChildren = false
            clipToPadding = false
        }
        val toolbar = buildUtilityToolbar().apply {
            layoutParams = FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT
            )
            visibility = if (isVoiceMode) View.INVISIBLE else View.VISIBLE
        }
        utilityToolbarRow = toolbar
        toolbarFrame.addView(toolbar)

        val voiceOverlay = buildVoiceModeOverlay().apply {
            visibility = if (isVoiceMode) View.VISIBLE else View.GONE
        }
        voiceOverlayRow = voiceOverlay
        toolbarFrame.addView(voiceOverlay)

        toolbarWrapperFrame = toolbarFrame
        addView(toolbarFrame)

        // 2. Optional Live Translate Bar positioned directly below the toolbar when active
        val tBar = buildTranslateBar()
        translateBarView = tBar
        addView(tBar)

        // 3. Keyboard Deck (QWERTY / Symbols / Emoji / Clipboard / Cursor Pad / NumPad / More Tools)
        val deck = FrameLayout(context).apply {
            clipChildren = false
            clipToPadding = false
            layoutParams = LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply {
                topMargin = dp(2f)
            }
        }
        deckContainer = deck

        val qwerty = buildQwertySection()
        qwertyContainer = qwerty
        deck.addView(qwerty)

        val symbols = buildSymbolsSection()
        symbolsContainer = symbols
        deck.addView(symbols)

        val emojiPanel = buildEmojiPanel()
        emojiPanelView = emojiPanel
        deck.addView(emojiPanel)

        val clipboardPanel = buildClipboardPanel()
        clipboardPanelContainer = clipboardPanel
        deck.addView(clipboardPanel)

        val cursorPad = buildCursorPadPanel()
        cursorPadContainer = cursorPad
        deck.addView(cursorPad)

        val numPad = buildNumPadPanel()
        numPadContainer = numPad
        deck.addView(numPad)

        val moreTools = buildMoreToolsPanel()
        moreToolsContainer = moreTools
        deck.addView(moreTools)

        addView(deck)

        syncModeVisibility()
        syncLetterKeyCase()
        syncSymbolKeys()
        syncLanguageUi()
        enterIconDrawable?.actionType = imeActionType
        numPadView?.updateImeAction(imeActionType)
    }

    private fun buildUtilityToolbar(): LinearLayout {
        val iconSizePx = dp(24f)
        return LinearLayout(context).apply {
            orientation = HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutParams = LayoutParams(LayoutParams.MATCH_PARENT, dp(42f)).apply {
                bottomMargin = dp(4f)
            }
            setPadding(dp(2f), 0, dp(2f), 0)

            // 1. Far-left Swap toggle button (rotates 180° to flip Toolbar Icons <-> Suggestion Bar)
            val swapBtn = ImageButton(context).apply {
                setImageDrawable(SwapToolbarIconDrawable(palette.toolbarIconColor, dp(25f)))
                scaleType = ImageView.ScaleType.CENTER
                contentDescription = "Toggle suggestions and toolbar"
                isClickable = true
                isFocusable = true
                minimumHeight = dp(42f)
                background = KeyboardDrawableFactory.createToolbarButtonBackground(
                    context,
                    palette.toolbarPressedColor,
                    cornerRadiusDp = 10f
                )
                layoutParams = LayoutParams(dp(42f), LayoutParams.MATCH_PARENT)
                setOnClickListener { btn ->
                    performKeyHaptic()
                    btn.animate()
                        .rotationBy(180f)
                        .setDuration(260L)
                        .setInterpolator(DecelerateInterpolator())
                        .start()
                    if (mode != KeyboardMode.QWERTY && mode != KeyboardMode.NUMPAD) {
                        mode = KeyboardMode.QWERTY
                        isSuggestionMode = false
                        dismissSuggestionPopup()
                        syncModeVisibility()
                        syncToolbarMode()
                    } else {
                        isSuggestionMode = !isSuggestionMode
                        dismissSuggestionPopup()
                        syncToolbarMode()
                        if (isSuggestionMode) {
                            refreshSuggestions()
                        }
                    }
                }
            }
            swapToolbarBtn = swapBtn
            addView(swapBtn)

            // 2. Center slot A: Utility Toolbar Icons
            val iconsRow = LinearLayout(context).apply {
                orientation = HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                layoutParams = LayoutParams(0, LayoutParams.MATCH_PARENT, 1f)

                val cursorBtn = createToolbarButton(
                    drawable = CursorControlIconDrawable(palette.toolbarIconColor, iconSizePx),
                    description = "Cursor control"
                ) {
                    mode = if (mode == KeyboardMode.CURSOR_PAD) KeyboardMode.QWERTY else KeyboardMode.CURSOR_PAD
                    syncModeVisibility()
                }
                cursorToolbarBtn = cursorBtn
                addView(cursorBtn)

                val emojiBtn = createToolbarButton(
                    drawable = EmojiSmileyIconDrawable(palette.toolbarIconColor, iconSizePx),
                    description = "Toggle emoji panel"
                ) {
                    mode = if (mode == KeyboardMode.EMOJI_PANEL) KeyboardMode.QWERTY else KeyboardMode.EMOJI_PANEL
                    syncModeVisibility()
                }
                emojiToolbarBtn = emojiBtn
                addView(emojiBtn)

                addView(
                    createToolbarButton(
                        drawable = PaletteIconDrawable(palette.toolbarIconColor, iconSizePx),
                        description = "Switch fur tint theme"
                    ) {
                        val next = GlassKeyboardThemes.nextAfter(palette.id)
                        palette = next
                        settings = settings.copy(themeId = next.id)
                        GlassKeyboardPreferences.saveThemeId(context, next.id)
                        listener?.onThemeCycle(next)
                        buildCompleteHierarchy()
                    }
                )

                val clipboardBtn = createToolbarButton(
                    drawable = ClipboardIconDrawable(palette.toolbarIconColor, iconSizePx),
                    description = "Clipboard"
                ) {
                    if (mode == KeyboardMode.CLIPBOARD_PANEL) {
                        mode = KeyboardMode.QWERTY
                    } else {
                        refreshClipboardPanel()
                        mode = KeyboardMode.CLIPBOARD_PANEL
                    }
                    syncModeVisibility()
                }
                clipboardToolbarBtn = clipboardBtn
                addView(clipboardBtn)

                val numpadBtn = createToolbarButton(
                    drawable = NumpadIconDrawable(palette.toolbarIconColor, iconSizePx),
                    description = "Numeric pad"
                ) {
                    mode = if (mode == KeyboardMode.NUMPAD) KeyboardMode.QWERTY else KeyboardMode.NUMPAD
                    syncModeVisibility()
                }
                numpadToolbarBtn = numpadBtn
                addView(numpadBtn)

                addView(
                    createToolbarButton(
                        drawable = SettingsGearIconDrawable(palette.toolbarIconColor, iconSizePx),
                        description = "Keyboard settings"
                    ) {
                        listener?.onOpenSettings()
                    }
                )

                val moreBtn = createToolbarButton(
                    drawable = MoreToolsIconDrawable(palette.toolbarIconColor, iconSizePx),
                    description = "More tools"
                ) {
                    if (mode == KeyboardMode.MORE_TOOLS) {
                        mode = KeyboardMode.QWERTY
                    } else {
                        refreshMoreToolsPanel()
                        mode = KeyboardMode.MORE_TOOLS
                    }
                    syncModeVisibility()
                }
                moreToolbarBtn = moreBtn
                addView(moreBtn)
            }
            toolbarIconsHost = iconsRow
            addView(iconsRow)

            // 3. Center slot B: 3-Slot Live Word Suggestion Bar (shown when Swap is toggled)
            val suggestionRow = LinearLayout(context).apply {
                orientation = HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                visibility = View.GONE
                layoutParams = LayoutParams(0, LayoutParams.MATCH_PARENT, 1f)
                setPadding(dp(2f), dp(2f), dp(2f), dp(2f))

                for (slot in 0 until 3) {
                    if (slot > 0) {
                        addView(View(context).apply {
                            setBackgroundColor(Color.argb(72, 255, 255, 255))
                            layoutParams = LayoutParams(dp(1f).coerceAtLeast(1), dp(22f)).apply {
                                gravity = Gravity.CENTER_VERTICAL
                            }
                        })
                    }

                    val isMiddle = (slot == 1)
                    val slotWrapper = FrameLayout(context).apply {
                        layoutParams = LayoutParams(0, LayoutParams.MATCH_PARENT, if (isMiddle) 1.25f else 1f)
                    }
                    val tv = TextView(context).apply {
                        text = ""
                        textSize = if (isMiddle) 16f else 14.5f
                        typeface = boldTypeface
                        setTextColor(
                            if (isMiddle) Color.rgb(255, 255, 255) else Color.argb(215, 224, 230, 240)
                        )
                        gravity = Gravity.CENTER
                        maxLines = 1
                        ellipsize = TextUtils.TruncateAt.END
                        isClickable = true
                        isFocusable = true
                        background = KeyboardDrawableFactory.createToolbarButtonBackground(
                            context,
                            palette.toolbarPressedColor,
                            cornerRadiusDp = 10f
                        )
                        layoutParams = FrameLayout.LayoutParams(
                            FrameLayout.LayoutParams.MATCH_PARENT,
                            FrameLayout.LayoutParams.MATCH_PARENT
                        )
                        setPadding(dp(6f), 0, dp(6f), if (isMiddle) dp(6f) else 0)
                        setOnClickListener {
                            val word = text?.toString()?.trim().orEmpty()
                            if (word.isNotEmpty()) {
                                performKeyHaptic()
                                commitSuggestionWord(word)
                            }
                        }
                        if (isMiddle) {
                            setOnLongClickListener {
                                performKeyHaptic()
                                toggleSuggestionGridPopup()
                                true
                            }
                        }
                    }
                    suggestionSlotViews.add(tv)
                    slotWrapper.addView(tv)

                    if (isMiddle) {
                        val moreCue = TextView(context).apply {
                            text = "•••"
                            textSize = 9.5f
                            typeface = boldTypeface
                            setTextColor(Color.argb(185, 220, 226, 236))
                            gravity = Gravity.CENTER
                            isClickable = true
                            isFocusable = true
                            contentDescription = "More suggestions"
                            layoutParams = FrameLayout.LayoutParams(
                                dp(42f),
                                dp(16f),
                                Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL
                            )
                            setOnClickListener {
                                performKeyHaptic()
                                toggleSuggestionGridPopup()
                            }
                        }
                        suggestionMoreCue = moreCue
                        slotWrapper.addView(moreCue)
                    }
                    addView(slotWrapper)
                }
            }
            suggestionBarHost = suggestionRow
            addView(suggestionRow)

            // 4. Far-right Mic button (always visible in both modes)
            val micBtn = ImageButton(context).apply {
                setImageDrawable(MicIconDrawable(palette.toolbarIconColor, iconSizePx))
                scaleType = ImageView.ScaleType.CENTER
                contentDescription = "Voice input"
                isClickable = true
                isFocusable = true
                minimumHeight = dp(42f)
                background = KeyboardDrawableFactory.createToolbarButtonBackground(
                    context,
                    palette.toolbarPressedColor,
                    cornerRadiusDp = 10f
                )
                layoutParams = LayoutParams(dp(42f), LayoutParams.MATCH_PARENT)
                setOnClickListener {
                    performKeyHaptic()
                    listener?.onVoiceInputRequested()
                }
            }
            addView(micBtn)

            syncToolbarMode()
        }
    }

    private fun syncToolbarMode() {
        toolbarIconsHost?.visibility = if (isSuggestionMode) View.GONE else View.VISIBLE
        suggestionBarHost?.visibility = if (isSuggestionMode) View.VISIBLE else View.GONE
    }

    private fun refreshSuggestions() {
        val list = if (inputLanguage == InputLanguage.BANGLISH) {
            val pendingCommit = lastBanglishCommit
            when {
                isFastMessageMode -> BanglishEngine.getFastMessages(context)
                rePickReplaceWordLen > 0 && pendingCommit != null -> pendingCommit.alternates
                else -> BanglishEngine.getSuggestions(
                    context = context,
                    prefix = currentWordPrefix,
                    limit = 18,
                    previousWord = previousWordForNext
                )
            }
        } else {
            WordSuggestionEngine.getSuggestions(
                context = context,
                prefix = currentWordPrefix,
                limit = 18,
                previousWord = previousWordForNext
            )
        }
        currentSuggestions = list
        if (suggestionSlotViews.size >= 3) {
            // Order: [2nd candidate] | [1st/best candidate (center bold)] | [3rd candidate]
            suggestionSlotViews[0].text = list.getOrNull(1).orEmpty()
            suggestionSlotViews[1].text = list.getOrNull(0).orEmpty()
            suggestionSlotViews[2].text = list.getOrNull(2).orEmpty()
        }
        suggestionMoreCue?.visibility = if (list.size > 3 || currentWordPrefix.isNotEmpty() || rePickReplaceWordLen > 0) {
            View.VISIBLE
        } else {
            View.INVISIBLE
        }
        if (suggestionPopup?.isShowing == true) {
            populateSuggestionGrid()
        }
    }

    private fun commitSuggestionWord(word: String) {
        val cleaned = word.trim()
        if (cleaned.isEmpty()) return
        val isBanglish = inputLanguage == InputLanguage.BANGLISH
        val pendingCommit = lastBanglishCommit
        val wasFastMessage = isFastMessageMode
        val replaceLen = when {
            wasFastMessage -> 2
            isBanglish && rePickReplaceWordLen > 0 -> rePickReplaceWordLen
            else -> currentWordPrefix.length
        }
        val romanForLearning = if (isBanglish && rePickReplaceWordLen > 0 && pendingCommit != null) {
            pendingCommit.romanInput
        } else {
            currentWordPrefix
        }
        dismissSuggestionPopup()
        if (isBanglish && !wasFastMessage) {
            BanglishEngine.learnSelection(context, romanForLearning, cleaned)
        } else if (!isBanglish) {
            WordSuggestionEngine.learnWord(context, cleaned)
        }
        listener?.onSuggestionSelected(cleaned, replaceLen)
        previousWordForNext = cleaned
        currentWordPrefix = ""
        lastBanglishCommit = null
        rePickReplaceWordLen = 0
        consecutiveCommaCount = 0
        isFastMessageMode = false
        refreshSuggestions()
    }

    private fun toggleSuggestionGridPopup() {
        if (suggestionPopup?.isShowing == true) {
            dismissSuggestionPopup()
            return
        }
        val anchor = utilityToolbarRow ?: return
        if (!isAttachedToWindow || windowToken == null) return

        val popup = ensureSuggestionPopup()
        populateSuggestionGrid()

        anchor.getLocationInWindow(anchorLocation)
        val screenW = resources.displayMetrics.widthPixels
        val popupW = (screenW - dp(12f)).coerceAtLeast(dp(240f))
        val popupH = dp(210f)
        val x = dp(6f)
        val y = (anchorLocation[1] - popupH - dp(4f)).coerceAtLeast(dp(8f))

        try {
            popup.width = popupW
            popup.height = popupH
            popup.showAtLocation(this, Gravity.NO_GRAVITY, x, y)
        } catch (_: RuntimeException) {
            // Ignore transient BadTokenException
        }
    }

    private fun ensureSuggestionPopup(): PopupWindow {
        suggestionPopup?.let { return it }

        val card = LinearLayout(context).apply {
            orientation = VERTICAL
            background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = KeyboardDrawableFactory.dpToPxF(context, 16f)
                setColor(Color.argb(242, 24, 28, 36))
                setStroke(dp(1f).coerceAtLeast(1), Color.argb(90, 148, 160, 178))
            }
            setPadding(dp(8f), dp(8f), dp(8f), dp(8f))
        }

        val scroll = ScrollView(context).apply {
            isVerticalScrollBarEnabled = false
            layoutParams = LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT)
        }
        val grid = LinearLayout(context).apply {
            orientation = VERTICAL
            layoutParams = FrameLayout.LayoutParams(
                LayoutParams.MATCH_PARENT,
                LayoutParams.WRAP_CONTENT
            )
        }
        suggestionPopupGrid = grid
        scroll.addView(grid)
        card.addView(scroll)

        val popup = PopupWindow(card, LayoutParams.MATCH_PARENT, dp(210f), false).apply {
            isOutsideTouchable = true
            isFocusable = false
            setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
        }
        suggestionPopup = popup
        return popup
    }

    private fun populateSuggestionGrid() {
        val grid = suggestionPopupGrid ?: return
        grid.removeAllViews()
        val items = currentSuggestions.take(17).toMutableList()
        val showDelete = currentWordPrefix.isNotEmpty()
        val totalSlots = if (showDelete) items.size + 1 else items.size
        val cols = 3
        var idx = 0

        while (idx < totalSlots) {
            val row = LinearLayout(context).apply {
                orientation = HORIZONTAL
                layoutParams = LayoutParams(LayoutParams.MATCH_PARENT, dp(44f)).apply {
                    bottomMargin = dp(2f)
                }
            }
            for (c in 0 until cols) {
                if (idx < items.size) {
                    val word = items[idx++]
                    row.addView(TextView(context).apply {
                        text = word
                        textSize = 17f
                        typeface = boldTypeface
                        setTextColor(Color.rgb(240, 244, 250))
                        gravity = Gravity.CENTER
                        maxLines = 1
                        ellipsize = TextUtils.TruncateAt.END
                        isClickable = true
                        isFocusable = true
                        background = KeyboardDrawableFactory.createToolbarButtonBackground(
                            context,
                            palette.toolbarPressedColor,
                            cornerRadiusDp = 10f
                        )
                        layoutParams = LayoutParams(0, LayoutParams.MATCH_PARENT, 1f).apply {
                            setMargins(dp(2f), 0, dp(2f), 0)
                        }
                        setOnClickListener {
                            performKeyHaptic()
                            commitSuggestionWord(word)
                        }
                    })
                } else if (showDelete && idx == items.size) {
                    idx++
                    row.addView(TextView(context).apply {
                        text = "Delete"
                        textSize = 17f
                        typeface = boldTypeface
                        setTextColor(Color.rgb(248, 120, 124))
                        gravity = Gravity.CENTER
                        isClickable = true
                        isFocusable = true
                        background = KeyboardDrawableFactory.createToolbarButtonBackground(
                            context,
                            Color.argb(90, 248, 113, 113),
                            cornerRadiusDp = 10f
                        )
                        layoutParams = LayoutParams(0, LayoutParams.MATCH_PARENT, 1f).apply {
                            setMargins(dp(2f), 0, dp(2f), 0)
                        }
                        setOnClickListener {
                            performKeyHaptic()
                            val delLen = currentWordPrefix.length
                            dismissSuggestionPopup()
                            listener?.onDeleteCurrentWord(delLen)
                            currentWordPrefix = ""
                            refreshSuggestions()
                        }
                    })
                } else {
                    row.addView(createRowSpacer(1f))
                }
            }
            grid.addView(row)
        }
    }

    private fun buildVoiceModeOverlay(): FrameLayout {
        val rowHeightPx = dp(42f)
        val micDomeWidthPx = dp(50f)

        return FrameLayout(context).apply {
            layoutParams = FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT
            )
            clipChildren = false
            clipToPadding = false

            // Center cyan/teal bold status ("Speak now" / "Listening..." / live partial transcript)
            val statusLabel = TextView(context).apply {
                text = voiceStatusText
                textSize = 17.5f
                typeface = boldTypeface
                setTextColor(Color.rgb(45, 212, 198))
                gravity = Gravity.CENTER
                maxLines = 1
                ellipsize = TextUtils.TruncateAt.START
                isClickable = true
                isFocusable = true
                layoutParams = FrameLayout.LayoutParams(
                    FrameLayout.LayoutParams.MATCH_PARENT,
                    FrameLayout.LayoutParams.MATCH_PARENT
                ).apply {
                    marginStart = dp(12f)
                    marginEnd = dp(64f)
                }
                setOnClickListener {
                    performKeyHaptic()
                    listener?.onVoiceInputRequested()
                }
            }
            voiceStatusLabel = statusLabel
            addView(statusLabel)

            // Pulsing amber/orange audio-level pill expanding smoothly left from the mic button
            val wavePill = View(context).apply {
                alpha = 0f
                background = GradientDrawable().apply {
                    shape = GradientDrawable.RECTANGLE
                    val r = KeyboardDrawableFactory.dpToPxF(context, 999f)
                    cornerRadii = floatArrayOf(r, r, 0f, 0f, 0f, 0f, r, r)
                    setColor(Color.rgb(245, 166, 35))
                }
                layoutParams = FrameLayout.LayoutParams(
                    dp(52f),
                    rowHeightPx,
                    Gravity.END or Gravity.CENTER_VERTICAL
                )
            }
            voiceWavePill = wavePill
            addView(wavePill)

            // Bright golden-yellow rounded-left pill housing the green microphone icon
            val micStopBtn = ImageButton(context).apply {
                setImageDrawable(MicIconDrawable(Color.rgb(16, 168, 96), dp(24f)))
                scaleType = ImageView.ScaleType.CENTER
                contentDescription = "Stop voice input"
                isClickable = true
                isFocusable = true
                background = GradientDrawable().apply {
                    shape = GradientDrawable.RECTANGLE
                    val r = KeyboardDrawableFactory.dpToPxF(context, 999f)
                    cornerRadii = floatArrayOf(r, r, 0f, 0f, 0f, 0f, r, r)
                    setColor(Color.rgb(255, 214, 0))
                }
                layoutParams = FrameLayout.LayoutParams(
                    micDomeWidthPx,
                    rowHeightPx,
                    Gravity.END or Gravity.CENTER_VERTICAL
                )
                setOnClickListener {
                    performKeyHaptic()
                    listener?.onVoiceInputRequested()
                }
            }
            addView(micStopBtn)
        }
    }

    private fun dismissSuggestionPopup() {
        val popup = suggestionPopup ?: return
        if (popup.isShowing) {
            try {
                popup.dismiss()
            } catch (_: IllegalArgumentException) {
                // Already detached
            }
        }
    }

    private fun createToolbarButton(
        drawable: Drawable,
        description: String,
        onClick: () -> Unit
    ): ImageButton {
        return ImageButton(context).apply {
            setImageDrawable(drawable)
            scaleType = ImageView.ScaleType.CENTER
            contentDescription = description
            isClickable = true
            isFocusable = true
            minimumHeight = dp(40f)
            background = KeyboardDrawableFactory.createToolbarButtonBackground(
                context,
                palette.toolbarPressedColor,
                cornerRadiusDp = 10f
            )
            layoutParams = LayoutParams(0, LayoutParams.MATCH_PARENT, 1f)
            setOnClickListener {
                performKeyHaptic()
                onClick()
            }
        }
    }

    private fun buildQwertySection(): LinearLayout {
        return LinearLayout(context).apply {
            orientation = VERTICAL
            clipChildren = false
            clipToPadding = false
            layoutParams = FrameLayout.LayoutParams(
                LayoutParams.MATCH_PARENT,
                LayoutParams.WRAP_CONTENT
            )

            // Number Row (1..0) — square fluffy fur PNG keys
            val numRow = createKeyRow(heightDp = 45f).apply {
                visibility = if (settings.showNumberRow) View.VISIBLE else View.GONE
                for (digit in KeyboardLayoutDefinitions.NUMBER_ROW) {
                    addView(
                        createCharacterKey(
                            label = digit,
                            weight = 1f,
                            textSizeSp = 23.5f,
                            isLetter = false,
                            furShape = FurKeyShape.SQUARE
                        )
                    )
                }
            }
            numberRowView = numRow
            addView(numRow)

            // Row 1 (q..p) — square fluffy fur PNG keys
            addView(createKeyRow(heightDp = 48f).apply {
                for (ch in KeyboardLayoutDefinitions.QWERTY_ROW_1) {
                    addView(
                        createCharacterKey(
                            label = ch,
                            weight = 1f,
                            textSizeSp = 24.5f,
                            isLetter = true,
                            furShape = FurKeyShape.SQUARE
                        )
                    )
                }
            })

            // Row 2 (0.5 spacer + a..l + 0.5 spacer) — square fluffy fur PNG keys
            addView(createKeyRow(heightDp = 48f).apply {
                addView(createRowSpacer(0.5f))
                for (ch in KeyboardLayoutDefinitions.QWERTY_ROW_2) {
                    addView(
                        createCharacterKey(
                            label = ch,
                            weight = 1f,
                            textSizeSp = 24.5f,
                            isLetter = true,
                            furShape = FurKeyShape.SQUARE
                        )
                    )
                }
                addView(createRowSpacer(0.5f))
            })

            // Row 3 (Shift rect fur + z..m square fur + Backspace rect fur)
            addView(createKeyRow(heightDp = 48f).apply {
                val sDrawable = ShiftIconDrawable(palette.keyTextColor, dp(25f))
                shiftIconDrawable = sDrawable
                val shiftBtn = createModifierIconKey(
                    drawable = sDrawable,
                    weight = 1.5f,
                    description = "Shift",
                    furShape = FurKeyShape.RECT
                ) {
                    handleShiftTap()
                }
                shiftButton = shiftBtn
                addView(shiftBtn)

                for (ch in KeyboardLayoutDefinitions.QWERTY_ROW_3) {
                    addView(
                        createCharacterKey(
                            label = ch,
                            weight = 1f,
                            textSizeSp = 24.5f,
                            isLetter = true,
                            furShape = FurKeyShape.SQUARE
                        )
                    )
                }

                addView(createBackspaceKey(weight = 1.5f))
            })

            // Bottom Row (?123 rect, ',' round, Emoji round, Spacebar wide PNG, '.' round, Enter rect)
            addView(buildBottomRow(isSymbolsMode = false))
        }
    }

    private fun buildSymbolsSection(): LinearLayout {
        return LinearLayout(context).apply {
            orientation = VERTICAL
            clipChildren = false
            clipToPadding = false
            layoutParams = FrameLayout.LayoutParams(
                LayoutParams.MATCH_PARENT,
                LayoutParams.WRAP_CONTENT
            )

            // Top Number Row (1..0) is always visible on the Symbols keyboard (?123 and =\<)
            // even when the number row setting is toggled off for the QWERTY view
            addView(createKeyRow(heightDp = 45f).apply {
                for (digit in KeyboardLayoutDefinitions.NUMBER_ROW) {
                    addView(
                        createCharacterKey(
                            label = digit,
                            weight = 1f,
                            textSizeSp = 23.5f,
                            isLetter = false,
                            furShape = FurKeyShape.SQUARE
                        )
                    )
                }
            })

            addView(createKeyRow(heightDp = 48f).apply {
                for (sym in KeyboardLayoutDefinitions.SYMBOLS_1_ROW_1) {
                    val key = createCharacterKey(
                        label = sym,
                        weight = 1f,
                        textSizeSp = 22.5f,
                        isLetter = false,
                        furShape = FurKeyShape.SQUARE
                    )
                    symbolRow1Views.add(key)
                    addView(key)
                }
            })

            addView(createKeyRow(heightDp = 48f).apply {
                addView(createRowSpacer(0.5f))
                for (sym in KeyboardLayoutDefinitions.SYMBOLS_1_ROW_2) {
                    val key = createCharacterKey(
                        label = sym,
                        weight = 1f,
                        textSizeSp = 22.5f,
                        isLetter = false,
                        furShape = FurKeyShape.SQUARE
                    )
                    symbolRow2Views.add(key)
                    addView(key)
                }
                addView(createRowSpacer(0.5f))
            })

            addView(createKeyRow(heightDp = 48f).apply {
                val toggleKey = createTextActionKey(
                    label = "=\\<",
                    weight = 1.5f,
                    textSizeSp = 16.5f,
                    furShape = FurKeyShape.RECT
                ) {
                    mode = if (mode == KeyboardMode.SYMBOLS_PRIMARY) {
                        KeyboardMode.SYMBOLS_SECONDARY
                    } else {
                        KeyboardMode.SYMBOLS_PRIMARY
                    }
                    syncSymbolKeys()
                }
                symbolPageToggleKey = toggleKey
                addView(toggleKey)

                for (sym in KeyboardLayoutDefinitions.SYMBOLS_1_ROW_3) {
                    val key = createCharacterKey(
                        label = sym,
                        weight = 1f,
                        textSizeSp = 22.5f,
                        isLetter = false,
                        furShape = FurKeyShape.SQUARE
                    )
                    symbolRow3Views.add(key)
                    addView(key)
                }

                addView(createBackspaceKey(weight = 1.5f))
            })

            addView(buildBottomRow(isSymbolsMode = true))
        }
    }

    private fun buildBottomRow(isSymbolsMode: Boolean): LinearLayout {
        return createKeyRow(heightDp = 48f).apply {
            val modeKey = createModeSwitchKey(
                isSymbolsMode = isSymbolsMode,
                weight = 1.45f,
                textSizeSp = 16f
            )
            if (isSymbolsMode) symbolsModeSwitchKey = modeKey else modeSwitchKey = modeKey
            addView(modeKey)

            addView(
                createCharacterKey(
                    label = ",",
                    weight = 1.0f,
                    textSizeSp = 25f,
                    isLetter = false,
                    furShape = FurKeyShape.ROUND
                )
            )

            addView(
                createModifierIconKey(
                    drawable = EmojiSmileyIconDrawable(palette.keyTextColor, dp(23f)),
                    weight = 1.0f,
                    description = "Emoji picker",
                    furShape = FurKeyShape.ROUND
                ) {
                    mode = if (mode == KeyboardMode.EMOJI_PANEL) KeyboardMode.QWERTY else KeyboardMode.EMOJI_PANEL
                    syncModeVisibility()
                }
            )

            val spaceKey = createSpacebarKey(weight = 4.1f)
            if (isSymbolsMode) symbolsSpaceBarView = spaceKey else spaceBarView = spaceKey
            addView(spaceKey)

            val periodKey = createCharacterKey(
                label = if (inputLanguage == InputLanguage.BANGLISH) "।" else ".",
                weight = 1.0f,
                textSizeSp = 25f,
                isLetter = false,
                furShape = FurKeyShape.ROUND
            )
            if (isSymbolsMode) symbolsPeriodKeyView = periodKey else periodKeyView = periodKey
            addView(periodKey)

            val actionDrawable = EnterActionIconDrawable(palette.keyTextColor, dp(25f)).apply {
                actionType = imeActionType
            }
            if (!isSymbolsMode) enterIconDrawable = actionDrawable
            val actionBtn = createEnterActionKey(
                drawable = actionDrawable,
                weight = 1.45f
            )
            if (!isSymbolsMode) enterButton = actionBtn
            addView(actionBtn)
        }
    }

    @SuppressLint("ClickableViewAccessibility")
    private fun createModeSwitchKey(
        isSymbolsMode: Boolean,
        weight: Float,
        textSizeSp: Float
    ): FurKeyView {
        val swipeThresholdPx = dp(22f).toFloat().coerceAtLeast(18f)
        return FurKeyView(context).apply {
            text = if (isSymbolsMode) "ABC" else "?123"
            textSize = textSizeSp
            setTextColor(palette.keyTextColor)
            typeface = boldTypeface
            gravity = Gravity.CENTER
            isClickable = true
            isFocusable = true
            includeFontPadding = false
            applyLegibleFurTextShadow()
            isRoundHint = false
            hintText = inputLanguage.shortBadge
            alternates = emptyList()
            background = KeyboardDrawableFactory.createFurKeyBackground(
                context = context,
                shape = FurKeyShape.RECT,
                palette = palette
            )
            layoutParams = LayoutParams(0, LayoutParams.MATCH_PARENT, weight).apply {
                val hMargin = dp(1f)
                setMargins(hMargin, 0, hMargin, 0)
            }
            contentDescription = if (isSymbolsMode) {
                "ABC, swipe to switch language"
            } else {
                "Symbols, swipe to switch language"
            }

            var downX = 0f
            var didSwipeLang = false

            setOnTouchListener { view, event ->
                when (event.actionMasked) {
                    MotionEvent.ACTION_DOWN -> {
                        view.isPressed = true
                        view.scaleX = 0.96f
                        view.scaleY = 0.96f
                        downX = event.x
                        didSwipeLang = false
                        true
                    }
                    MotionEvent.ACTION_MOVE -> {
                        if (!didSwipeLang && abs(event.x - downX) >= swipeThresholdPx) {
                            didSwipeLang = true
                            performKeyHaptic()
                            toggleInputLanguage()
                        }
                        true
                    }
                    MotionEvent.ACTION_UP -> {
                        view.isPressed = false
                        view.scaleX = 1.0f
                        view.scaleY = 1.0f
                        if (!didSwipeLang) {
                            performKeyHaptic()
                            mode = if (isSymbolsMode) KeyboardMode.QWERTY else KeyboardMode.SYMBOLS_PRIMARY
                            syncModeVisibility()
                            syncSymbolKeys()
                        }
                        view.performClick()
                        true
                    }
                    MotionEvent.ACTION_CANCEL -> {
                        view.isPressed = false
                        view.scaleX = 1.0f
                        view.scaleY = 1.0f
                        didSwipeLang = false
                        true
                    }
                    else -> false
                }
            }
        }
    }

    @SuppressLint("ClickableViewAccessibility")
    private fun createEnterActionKey(drawable: Drawable, weight: Float): ImageButton {
        return ImageButton(context).apply {
            setImageDrawable(drawable)
            scaleType = ImageView.ScaleType.CENTER
            contentDescription = "Enter"
            isClickable = true
            isFocusable = true
            background = KeyboardDrawableFactory.createFurKeyBackground(
                context = context,
                shape = FurKeyShape.RECT,
                palette = palette
            )
            layoutParams = LayoutParams(0, LayoutParams.MATCH_PARENT, weight).apply {
                val hMargin = dp(1f)
                setMargins(hMargin, 0, hMargin, 0)
            }
            setOnTouchListener { view, event ->
                when (event.actionMasked) {
                    MotionEvent.ACTION_DOWN -> {
                        mainHandler.removeCallbacks(enterLongPressRunnable)
                        enterLongPressConsumed = false
                        activeEnterLongPressView = view
                        view.isPressed = true
                        view.scaleX = 0.96f
                        view.scaleY = 0.96f
                        performKeyHaptic()
                        if (inputLanguage == InputLanguage.BANGLISH) {
                            mainHandler.postDelayed(enterLongPressRunnable, LONG_PRESS_TIMEOUT_MS)
                        }
                        true
                    }
                    MotionEvent.ACTION_MOVE -> {
                        if (isAltPopupShowing && activeEnterLongPressView === view) {
                            updateAltSelection(event.rawX)
                        }
                        true
                    }
                    MotionEvent.ACTION_UP -> {
                        mainHandler.removeCallbacks(enterLongPressRunnable)
                        view.isPressed = false
                        view.scaleX = 1.0f
                        view.scaleY = 1.0f
                        if (enterLongPressConsumed) {
                            enterLongPressConsumed = false
                            val picked = activeAltItems.getOrNull(selectedAltIndex)
                            hideAltSuggestionPopup()
                            if (!picked.isNullOrEmpty()) {
                                dispatchTypedText(picked)
                                trackWordChar(picked)
                            }
                        } else {
                            handleEnterTap()
                        }
                        activeEnterLongPressView = null
                        view.performClick()
                        true
                    }
                    MotionEvent.ACTION_CANCEL -> {
                        mainHandler.removeCallbacks(enterLongPressRunnable)
                        enterLongPressConsumed = false
                        view.isPressed = false
                        view.scaleX = 1.0f
                        view.scaleY = 1.0f
                        hideAltSuggestionPopup()
                        activeEnterLongPressView = null
                        true
                    }
                    else -> false
                }
            }
        }
    }

    private fun handleEnterTap() {
        if (inputLanguage == InputLanguage.BANGLISH && !isTranslateMode && !isFastMessageMode && currentWordPrefix.isNotEmpty()) {
            val candidates = BanglishEngine.getSuggestions(
                context = context,
                prefix = currentWordPrefix,
                limit = 6,
                previousWord = previousWordForNext
            )
            val top = candidates.firstOrNull { it != currentWordPrefix }
            if (!top.isNullOrEmpty() && top != currentWordPrefix) {
                listener?.onDeleteCurrentWord(currentWordPrefix.length)
                listener?.onTextInput(top)
            }
        } else if (!isFastMessageMode && currentWordPrefix.length >= 2) {
            WordSuggestionEngine.learnWord(context, currentWordPrefix)
        }
        currentWordPrefix = ""
        lastBanglishCommit = null
        rePickReplaceWordLen = 0
        consecutiveCommaCount = 0
        isFastMessageMode = false
        if (isSuggestionMode) refreshSuggestions()
        dispatchEnterAction()
    }

    private fun toggleInputLanguage() {
        inputLanguage = if (inputLanguage == InputLanguage.ENGLISH) {
            InputLanguage.BANGLISH
        } else {
            InputLanguage.ENGLISH
        }
        languageLabel = inputLanguage.spaceLabel
        settings = settings.copy(inputLanguageId = inputLanguage.id)
        GlassKeyboardPreferences.saveInputLanguageId(context, inputLanguage.id)
        lastBanglishCommit = null
        rePickReplaceWordLen = 0
        consecutiveCommaCount = 0
        isFastMessageMode = false
        if (inputLanguage == InputLanguage.BANGLISH) {
            shiftState = ShiftState.OFF
            isShiftAutoApplied = false
        }
        syncLanguageUi()
        syncLetterKeyCase()
        listener?.onLanguageModeChanged(inputLanguage)
        if (isSuggestionMode) {
            refreshSuggestions()
        }
        android.widget.Toast.makeText(
            context,
            if (inputLanguage == InputLanguage.BANGLISH) "বাং • Banglish Phonetic" else "English (US)",
            android.widget.Toast.LENGTH_SHORT
        ).show()
    }

    private fun syncLanguageUi() {
        val label = inputLanguage.spaceLabel
        languageLabel = label
        spaceBarView?.text = label
        symbolsSpaceBarView?.text = label
        val badge = inputLanguage.shortBadge
        modeSwitchKey?.hintText = badge
        symbolsModeSwitchKey?.hintText = badge
        val isBn = inputLanguage == InputLanguage.BANGLISH
        listOfNotNull(periodKeyView, symbolsPeriodKeyView).forEach { pk ->
            if (isBn) {
                pk.text = "।"
                pk.hintText = "."
                pk.alternates = listOf(".", "…", "!", "?", ",", ":", ";")
                pk.contentDescription = "Dari"
            } else {
                pk.text = "."
                pk.hintText = KeyboardLayoutDefinitions.hintFor(".")
                pk.alternates = KeyboardLayoutDefinitions.alternatesFor(".")
                pk.contentDescription = "."
            }
        }
    }

    private fun buildEmojiPanel(): EmojiPanelView {
        return EmojiPanelView(
            context = context,
            onHaptic = { performKeyHaptic() },
            onBackToQwerty = {
                mode = KeyboardMode.QWERTY
                syncModeVisibility()
            },
            listenerProvider = { listener }
        )
    }

    private fun buildClipboardPanel(): View {
        val panel = ClipboardPanelView(
            context = context,
            onHaptic = { performKeyHaptic() },
            onBackToQwerty = {
                mode = KeyboardMode.QWERTY
                syncModeVisibility()
            },
            onPasteText = { clip ->
                dispatchTypedText(clip)
            },
            onOpenManage = {
                listener?.onOpenClipboardManager()
            }
        ).apply {
            layoutParams = FrameLayout.LayoutParams(
                LayoutParams.MATCH_PARENT,
                dp(296f)
            )
        }
        clipboardPanelView = panel
        return panel
    }

    private fun refreshClipboardPanel() {
        clipboardPanelView?.refresh()
    }

    private fun buildNumPadPanel(): View {
        val pad = NumPadView(
            context = context,
            palette = palette,
            onHaptic = { performKeyHaptic() },
            onBackToQwerty = {
                mode = KeyboardMode.QWERTY
                syncModeVisibility()
            },
            listenerProvider = { listener }
        ).apply {
            layoutParams = FrameLayout.LayoutParams(
                LayoutParams.MATCH_PARENT,
                LayoutParams.WRAP_CONTENT
            )
            updateImeAction(imeActionType)
            updateShowTopNumberRow(settings.showNumberRow)
        }
        numPadView = pad
        return pad
    }

    private fun buildCursorPadPanel(): LinearLayout {
        val pad = EditPadView(
            context = context,
            palette = palette,
            onHaptic = { performKeyHaptic() },
            onBackToQwerty = {
                mode = KeyboardMode.QWERTY
                syncModeVisibility()
            },
            listenerProvider = { listener }
        ).apply {
            layoutParams = FrameLayout.LayoutParams(
                LayoutParams.MATCH_PARENT,
                LayoutParams.WRAP_CONTENT
            )
            updateSelectionState(selectedCharCount, canUndoState, canRedoState)
        }
        editPadView = pad
        return pad
    }

    private fun buildMoreToolsPanel(): MoreToolsView {
        return MoreToolsView(
            context = context,
            palette = palette,
            onHaptic = { performKeyHaptic() },
            onToolSelected = { toolId ->
                handleMoreToolSelection(toolId)
            }
        ).also { panel ->
            panel.refresh(
                settings = settings,
                isTranslateActive = isTranslateMode,
                sourceLang = KeyboardTranslator.findLanguage(keyboardTranslator.getSavedSourceCode()),
                targetLang = KeyboardTranslator.findLanguage(keyboardTranslator.getSavedTargetCode())
            )
        }
    }

    private fun refreshMoreToolsPanel() {
        val bar = translateBarView
        val src = KeyboardTranslator.findLanguage(bar?.sourceCode ?: keyboardTranslator.getSavedSourceCode())
        val tgt = KeyboardTranslator.findLanguage(bar?.targetCode ?: keyboardTranslator.getSavedTargetCode())
        moreToolsContainer?.refresh(
            settings = settings,
            isTranslateActive = isTranslateMode,
            sourceLang = src,
            targetLang = tgt
        )
    }

    private fun buildTranslateBar(): TranslateBarView {
        return TranslateBarView(
            context = context,
            translator = keyboardTranslator,
            onHaptic = { performKeyHaptic() },
            onGrabTextRequested = { listener?.getActiveBoxText().orEmpty() },
            onCommitTranslatedText = { translated ->
                listener?.onTextInput(translated)
            },
            onCloseTranslate = {
                isTranslateMode = false
                translateBarView?.clearDraft()
                syncModeVisibility()
                refreshMoreToolsPanel()
            },
            onLanguagePairChanged = { _, _ ->
                refreshMoreToolsPanel()
            }
        )
    }

    private fun handleMoreToolSelection(toolId: MoreToolId) {
        when (toolId) {
            MoreToolId.TRANSLATE -> {
                isTranslateMode = !isTranslateMode
                mode = KeyboardMode.QWERTY
                syncModeVisibility()
                if (isTranslateMode) {
                    val selected = listener?.getActiveSelectionText().orEmpty()
                    translateBarView?.onOpened(selected)
                } else {
                    translateBarView?.clearDraft()
                    translateBarView?.dismissLanguagePicker()
                }
                refreshMoreToolsPanel()
            }
            MoreToolId.SETTINGS -> {
                mode = KeyboardMode.QWERTY
                syncModeVisibility()
                listener?.onOpenSettings()
            }
            MoreToolId.NUMBER_ROW -> {
                val nextShow = !settings.showNumberRow
                settings = settings.copy(showNumberRow = nextShow)
                GlassKeyboardPreferences.saveShowNumberRow(context, nextShow)
                mode = KeyboardMode.MORE_TOOLS
                buildCompleteHierarchy()
            }
            MoreToolId.THEME -> {
                val next = GlassKeyboardThemes.nextAfter(palette.id)
                palette = next
                settings = settings.copy(themeId = next.id)
                GlassKeyboardPreferences.saveThemeId(context, next.id)
                listener?.onThemeCycle(next)
                mode = KeyboardMode.MORE_TOOLS
                buildCompleteHierarchy()
            }
            MoreToolId.HAPTICS -> {
                val nextHaptic = !settings.hapticEnabled
                settings = settings.copy(hapticEnabled = nextHaptic)
                GlassKeyboardPreferences.saveHapticEnabled(context, nextHaptic)
                refreshMoreToolsPanel()
            }
            MoreToolId.CLIP_MANAGER -> {
                mode = KeyboardMode.QWERTY
                syncModeVisibility()
                listener?.onOpenClipboardManager()
            }
            MoreToolId.EDIT_PAD -> {
                mode = KeyboardMode.CURSOR_PAD
                syncModeVisibility()
            }
            MoreToolId.SELECT_ALL -> {
                mode = KeyboardMode.QWERTY
                syncModeVisibility()
                listener?.onSelectAll()
            }
            MoreToolId.SWITCH_IME -> {
                listener?.onLanguageSwitchRequested()
            }
        }
    }

    private fun createKeyRow(heightDp: Float): LinearLayout {
        return LinearLayout(context).apply {
            orientation = HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            clipChildren = false
            clipToPadding = false
            layoutParams = LayoutParams(LayoutParams.MATCH_PARENT, dp(heightDp)).apply {
                topMargin = dp(2f)
                bottomMargin = dp(2f)
            }
        }
    }

    private fun createRowSpacer(weight: Float): View {
        return View(context).apply {
            layoutParams = LayoutParams(0, LayoutParams.MATCH_PARENT, weight)
        }
    }

    @SuppressLint("ClickableViewAccessibility")
    private fun createCharacterKey(
        label: String,
        weight: Float,
        textSizeSp: Float,
        isLetter: Boolean,
        furShape: FurKeyShape
    ): FurKeyView {
        return FurKeyView(context).apply {
            text = label
            textSize = textSizeSp
            setTextColor(palette.keyTextColor)
            typeface = boldTypeface
            gravity = Gravity.CENTER
            isClickable = true
            isFocusable = true
            includeFontPadding = false
            applyLegibleFurTextShadow()
            isRoundHint = (furShape == FurKeyShape.ROUND)
            val lowerLabel = label.lowercase()
            clipboardShortcut = if (isLetter && (lowerLabel == "x" || lowerLabel == "c" || lowerLabel == "v")) {
                lowerLabel
            } else {
                null
            }
            hintText = KeyboardLayoutDefinitions.hintFor(label)
            alternates = KeyboardLayoutDefinitions.alternatesFor(label)
            background = KeyboardDrawableFactory.createFurKeyBackground(
                context = context,
                shape = furShape,
                palette = palette
            )
            layoutParams = LayoutParams(0, LayoutParams.MATCH_PARENT, weight).apply {
                val hMargin = dp(1f)
                setMargins(hMargin, 0, hMargin, 0)
            }
            contentDescription = label
            if (isLetter) {
                letterKeyViews.add(this)
            }
            setOnTouchListener { view, event ->
                val furKey = view as FurKeyView
                when (event.actionMasked) {
                    MotionEvent.ACTION_DOWN -> {
                        cancelPendingLongPress()
                        hideAltSuggestionPopup()
                        longPressActionConsumed = false
                        activeLongPressView = furKey
                        view.isPressed = true
                        view.scaleX = 0.96f
                        view.scaleY = 0.96f
                        performKeyHaptic()
                        showKeyPreview(view, furKey.text.toString())
                        if (furKey.clipboardShortcut != null || furKey.alternates.isNotEmpty()) {
                            mainHandler.postDelayed(longPressRunnable, LONG_PRESS_TIMEOUT_MS)
                        }
                        true
                    }
                    MotionEvent.ACTION_MOVE -> {
                        if (isAltPopupShowing) {
                            updateAltSelection(event.rawX)
                        }
                        true
                    }
                    MotionEvent.ACTION_UP -> {
                        cancelPendingLongPress()
                        view.isPressed = false
                        view.scaleX = 1.0f
                        view.scaleY = 1.0f
                        if (longPressActionConsumed) {
                            longPressActionConsumed = false
                            hideKeyPreviewImmediately()
                        } else if (isAltPopupShowing) {
                            val picked = activeAltItems.getOrNull(selectedAltIndex)
                            hideAltSuggestionPopup()
                            if (!picked.isNullOrEmpty()) {
                                dispatchTypedText(picked)
                                trackWordChar(picked)
                                if (isLetter && shiftState == ShiftState.SHIFTED &&
                                    picked.firstOrNull()?.isLetter() == true
                                ) {
                                    shiftState = ShiftState.OFF
                                    isShiftAutoApplied = false
                                    syncLetterKeyCase()
                                }
                            }
                        } else {
                            scheduleHideKeyPreview()
                            val committed = furKey.text.toString()
                            dispatchTypedText(committed)
                            trackWordChar(committed)
                            if (isLetter && shiftState == ShiftState.SHIFTED) {
                                shiftState = ShiftState.OFF
                                isShiftAutoApplied = false
                                syncLetterKeyCase()
                            }
                        }
                        activeLongPressView = null
                        view.performClick()
                        true
                    }
                    MotionEvent.ACTION_CANCEL -> {
                        cancelPendingLongPress()
                        longPressActionConsumed = false
                        view.isPressed = false
                        view.scaleX = 1.0f
                        view.scaleY = 1.0f
                        hideKeyPreviewImmediately()
                        hideAltSuggestionPopup()
                        activeLongPressView = null
                        true
                    }
                    else -> false
                }
            }
        }
    }

    private fun createTextActionKey(
        label: String,
        weight: Float,
        textSizeSp: Float,
        furShape: FurKeyShape,
        onClick: () -> Unit
    ): TextView {
        return TextView(context).apply {
            text = label
            textSize = textSizeSp
            setTextColor(palette.keyTextColor)
            typeface = boldTypeface
            gravity = Gravity.CENTER
            isClickable = true
            isFocusable = true
            includeFontPadding = false
            applyLegibleFurTextShadow()
            background = KeyboardDrawableFactory.createFurKeyBackground(
                context = context,
                shape = furShape,
                palette = palette
            )
            layoutParams = LayoutParams(0, LayoutParams.MATCH_PARENT, weight).apply {
                val hMargin = dp(1f)
                setMargins(hMargin, 0, hMargin, 0)
            }
            contentDescription = label
            setOnClickListener {
                performKeyHaptic()
                onClick()
            }
        }
    }

    private fun createModifierIconKey(
        drawable: Drawable,
        weight: Float,
        description: String,
        furShape: FurKeyShape,
        onClick: () -> Unit
    ): ImageButton {
        return ImageButton(context).apply {
            setImageDrawable(drawable)
            scaleType = ImageView.ScaleType.CENTER
            contentDescription = description
            isClickable = true
            isFocusable = true
            background = KeyboardDrawableFactory.createFurKeyBackground(
                context = context,
                shape = furShape,
                palette = palette
            )
            layoutParams = LayoutParams(0, LayoutParams.MATCH_PARENT, weight).apply {
                val hMargin = dp(1f)
                setMargins(hMargin, 0, hMargin, 0)
            }
            setOnClickListener {
                performKeyHaptic()
                onClick()
            }
        }
    }

    @SuppressLint("ClickableViewAccessibility")
    private fun createBackspaceKey(weight: Float): ImageButton {
        return ImageButton(context).apply {
            setImageDrawable(BackspaceIconDrawable(palette.keyTextColor, dp(25f)))
            scaleType = ImageView.ScaleType.CENTER
            contentDescription = "Backspace"
            isClickable = true
            isFocusable = true
            background = KeyboardDrawableFactory.createFurKeyBackground(
                context = context,
                shape = FurKeyShape.RECT,
                palette = palette
            )
            layoutParams = LayoutParams(0, LayoutParams.MATCH_PARENT, weight).apply {
                val hMargin = dp(1f)
                setMargins(hMargin, 0, hMargin, 0)
            }
            setOnTouchListener { view, event ->
                when (event.actionMasked) {
                    MotionEvent.ACTION_DOWN -> {
                        view.isPressed = true
                        performKeyHaptic()
                        val pendingCommit = lastBanglishCommit
                        if (inputLanguage == InputLanguage.BANGLISH &&
                            currentWordPrefix.isEmpty() &&
                            pendingCommit != null &&
                            pendingCommit.hasTrailingSpace &&
                            rePickReplaceWordLen == 0 &&
                            pendingCommit.alternates.size > 1 &&
                            !isTranslateMode
                        ) {
                            // Delete the trailing space and restore alternate Bengali spellings
                            lastBanglishCommit = pendingCommit.copy(hasTrailingSpace = false)
                            rePickReplaceWordLen = pendingCommit.committedWord.length
                            dispatchBackspace()
                            if (!isSuggestionMode && !isVoiceMode && mode == KeyboardMode.QWERTY) {
                                rotateSwapAndSetSuggestionMode(true)
                            } else {
                                refreshSuggestions()
                            }
                        } else {
                            if (isFastMessageMode || consecutiveCommaCount > 0) {
                                isFastMessageMode = false
                                consecutiveCommaCount = 0
                                currentWordPrefix = ""
                            }
                            if (rePickReplaceWordLen > 0) {
                                lastBanglishCommit = null
                                rePickReplaceWordLen = 0
                            }
                            if (currentWordPrefix.isNotEmpty()) {
                                currentWordPrefix = currentWordPrefix.dropLast(1)
                                if (isSuggestionMode) refreshSuggestions()
                            }
                            dispatchBackspace()
                        }
                        startBackspaceRepeat()
                        true
                    }
                    MotionEvent.ACTION_UP -> {
                        view.isPressed = false
                        stopBackspaceRepeat()
                        view.performClick()
                        true
                    }
                    MotionEvent.ACTION_CANCEL -> {
                        view.isPressed = false
                        stopBackspaceRepeat()
                        true
                    }
                    else -> false
                }
            }
        }
    }

    @SuppressLint("ClickableViewAccessibility")
    private fun createSpacebarKey(weight: Float): TextView {
        val touchSlop = ViewConfiguration.get(context).scaledTouchSlop
        val cursorStepPx = dp(18f).toFloat().coerceAtLeast(12f)

        return TextView(context).apply {
            text = languageLabel
            textSize = 16.5f
            setTextColor(palette.secondaryTextColor)
            typeface = boldTypeface
            gravity = Gravity.CENTER
            isClickable = true
            isFocusable = true
            applyLegibleFurTextShadow()
            background = KeyboardDrawableFactory.createFurKeyBackground(
                context = context,
                shape = FurKeyShape.SPACEBAR,
                palette = palette
            )
            layoutParams = LayoutParams(0, LayoutParams.MATCH_PARENT, weight).apply {
                val hMargin = dp(1f)
                setMargins(hMargin, 0, hMargin, 0)
            }
            contentDescription = "Space"

            var downX = 0f
            var lastCursorX = 0f
            var didSlideCursor = false

            setOnTouchListener { view, event ->
                when (event.actionMasked) {
                    MotionEvent.ACTION_DOWN -> {
                        view.isPressed = true
                        downX = event.x
                        lastCursorX = event.x
                        didSlideCursor = false
                        true
                    }
                    MotionEvent.ACTION_MOVE -> {
                        val totalDelta = abs(event.x - downX)
                        if (totalDelta > touchSlop) {
                            didSlideCursor = true
                            val deltaSinceStep = event.x - lastCursorX
                            if (abs(deltaSinceStep) >= cursorStepPx) {
                                val steps = (deltaSinceStep / cursorStepPx).toInt()
                                if (steps != 0) {
                                    listener?.onCursorMove(steps, 0)
                                    lastCursorX += steps * cursorStepPx
                                }
                            }
                        }
                        true
                    }
                    MotionEvent.ACTION_UP -> {
                        view.isPressed = false
                        if (!didSlideCursor) {
                            performKeyHaptic()
                            if (inputLanguage == InputLanguage.BANGLISH && !isTranslateMode && !isFastMessageMode && currentWordPrefix.isNotEmpty()) {
                                val roman = currentWordPrefix
                                val candidates = BanglishEngine.getSuggestions(
                                    context = context,
                                    prefix = roman,
                                    limit = 18,
                                    previousWord = previousWordForNext
                                )
                                val top = candidates.firstOrNull { it != roman } ?: candidates.firstOrNull() ?: roman
                                lastBanglishCommit = LastBanglishCommit(
                                    romanInput = roman,
                                    committedWord = top,
                                    alternates = candidates,
                                    hasTrailingSpace = true
                                )
                                rePickReplaceWordLen = 0
                                consecutiveCommaCount = 0
                                isFastMessageMode = false
                                listener?.onSuggestionSelected(top, roman.length)
                                previousWordForNext = top
                                currentWordPrefix = ""
                                if (isSuggestionMode) refreshSuggestions()
                            } else {
                                if (!isFastMessageMode && currentWordPrefix.length >= 2) {
                                    WordSuggestionEngine.learnWord(context, currentWordPrefix)
                                }
                                lastBanglishCommit = null
                                rePickReplaceWordLen = 0
                                consecutiveCommaCount = 0
                                isFastMessageMode = false
                                currentWordPrefix = ""
                                if (isSuggestionMode) refreshSuggestions()
                                dispatchSpace()
                            }
                            view.performClick()
                        }
                        true
                    }
                    MotionEvent.ACTION_CANCEL -> {
                        view.isPressed = false
                        true
                    }
                    else -> false
                }
            }
        }
    }

    private fun TextView.applyLegibleFurTextShadow() {
        setShadowLayer(2.5f, 0f, 1f, Color.argb(170, 255, 255, 255))
    }

    private fun handleShiftTap() {
        val now = System.currentTimeMillis()
        isShiftAutoApplied = false
        shiftState = when (shiftState) {
            ShiftState.OFF -> ShiftState.SHIFTED
            ShiftState.SHIFTED -> {
                if (now - lastShiftTapTimeMs <= DOUBLE_TAP_WINDOW_MS) {
                    ShiftState.CAPS_LOCK
                } else {
                    ShiftState.OFF
                }
            }
            ShiftState.CAPS_LOCK -> ShiftState.OFF
        }
        lastShiftTapTimeMs = now
        syncLetterKeyCase()
    }

    private fun syncLetterKeyCase() {
        val uppercase = shiftState != ShiftState.OFF
        for (tv in letterKeyViews) {
            val current = tv.text.toString()
            tv.text = if (uppercase) current.uppercase() else current.lowercase()
        }
        shiftIconDrawable?.shiftState = shiftState
    }

    private fun syncSymbolKeys() {
        val isSecondary = mode == KeyboardMode.SYMBOLS_SECONDARY
        val r1 = if (isSecondary) KeyboardLayoutDefinitions.SYMBOLS_2_ROW_1 else KeyboardLayoutDefinitions.SYMBOLS_1_ROW_1
        val r2 = if (isSecondary) KeyboardLayoutDefinitions.SYMBOLS_2_ROW_2 else KeyboardLayoutDefinitions.SYMBOLS_1_ROW_2
        val r3 = if (isSecondary) KeyboardLayoutDefinitions.SYMBOLS_2_ROW_3 else KeyboardLayoutDefinitions.SYMBOLS_1_ROW_3

        symbolRow1Views.forEachIndexed { index, tv ->
            if (index < r1.size) {
                val sym = r1[index]
                tv.text = sym
                tv.hintText = KeyboardLayoutDefinitions.hintFor(sym)
                tv.alternates = KeyboardLayoutDefinitions.alternatesFor(sym)
                tv.contentDescription = sym
            }
        }
        symbolRow2Views.forEachIndexed { index, tv ->
            if (index < r2.size) {
                val sym = r2[index]
                tv.text = sym
                tv.hintText = KeyboardLayoutDefinitions.hintFor(sym)
                tv.alternates = KeyboardLayoutDefinitions.alternatesFor(sym)
                tv.contentDescription = sym
            }
        }
        symbolRow3Views.forEachIndexed { index, tv ->
            if (index < r3.size) {
                val sym = r3[index]
                tv.text = sym
                tv.hintText = KeyboardLayoutDefinitions.hintFor(sym)
                tv.alternates = KeyboardLayoutDefinitions.alternatesFor(sym)
                tv.contentDescription = sym
            }
        }
        symbolPageToggleKey?.text = if (isSecondary) "?123" else "=\\<"
    }

    private fun rotateSwapAndSetSuggestionMode(showSuggestions: Boolean) {
        if (isSuggestionMode == showSuggestions) return
        isSuggestionMode = showSuggestions
        dismissSuggestionPopup()
        swapToolbarBtn?.animate()
            ?.rotationBy(180f)
            ?.setDuration(260L)
            ?.setInterpolator(DecelerateInterpolator())
            ?.start()
        syncToolbarMode()
        if (showSuggestions) {
            refreshSuggestions()
        }
    }

    private fun trackWordChar(text: String) {
        if (isTranslateMode) return
        val ch = text.firstOrNull() ?: return
        // Fast Message trigger: typing `,,` in Banglish mode opens saved Bangla quick messages
        if (inputLanguage == InputLanguage.BANGLISH && text == ",") {
            consecutiveCommaCount++
            currentWordPrefix = ""
            lastBanglishCommit = null
            rePickReplaceWordLen = 0
            if (consecutiveCommaCount >= 2) {
                isFastMessageMode = true
                currentWordPrefix = ",,"
                if (!isSuggestionMode && !isVoiceMode && mode == KeyboardMode.QWERTY) {
                    rotateSwapAndSetSuggestionMode(true)
                } else {
                    refreshSuggestions()
                }
                return
            }
            if (isSuggestionMode) refreshSuggestions()
            return
        }
        consecutiveCommaCount = 0
        isFastMessageMode = false
        val isWordChar = text.length == 1 && (
            ch.isLetterOrDigit() ||
                ch in '\u0980'..'\u09FF' ||
                ch == '\'' || ch == '-' ||
                (inputLanguage == InputLanguage.BANGLISH && (ch == '^' || ch == ':'))
            )
        if (isWordChar) {
            if (rePickReplaceWordLen > 0) {
                lastBanglishCommit = null
                rePickReplaceWordLen = 0
            }
            lastBanglishCommit = null
            currentWordPrefix += ch
            // Automatically rotate Swap button and reveal live suggestion bar while typing
            if (!isSuggestionMode && !isVoiceMode && mode == KeyboardMode.QWERTY) {
                rotateSwapAndSetSuggestionMode(true)
                return
            }
        } else {
            if (currentWordPrefix.length >= 2) {
                if (inputLanguage == InputLanguage.ENGLISH) {
                    WordSuggestionEngine.learnWord(context, currentWordPrefix)
                }
                previousWordForNext = currentWordPrefix
            }
            currentWordPrefix = ""
            lastBanglishCommit = null
            rePickReplaceWordLen = 0
        }
        if (isSuggestionMode) refreshSuggestions()
    }

    private fun dispatchTypedText(text: String) {
        if (isTranslateMode) {
            translateBarView?.appendText(text)
        } else {
            if (inputLanguage == InputLanguage.BANGLISH && text == ",") {
                listener?.onTrimSpaceBeforeComma()
            }
            listener?.onTextInput(text)
        }
    }

    private fun dispatchBackspace() {
        if (isTranslateMode) {
            translateBarView?.backspace()
        } else {
            listener?.onBackspace()
        }
    }

    private fun dispatchSpace() {
        if (isTranslateMode) {
            translateBarView?.appendText(" ")
        } else {
            listener?.onSpace()
        }
    }

    private fun dispatchEnterAction() {
        if (isTranslateMode && translateBarView?.commitOrFinish() == true) {
            return
        }
        listener?.onEnterAction()
    }

    private fun dispatchPaste() {
        if (isTranslateMode) {
            val clip = listener?.getClipboardPreviewItems()?.firstOrNull()
            if (!clip.isNullOrEmpty()) {
                translateBarView?.appendText(clip)
            }
        } else {
            listener?.onPaste()
        }
    }

    private fun syncModeVisibility() {
        val isEditPad = mode == KeyboardMode.CURSOR_PAD
        val isClipboard = mode == KeyboardMode.CLIPBOARD_PANEL
        val isNumpad = mode == KeyboardMode.NUMPAD
        val isEmoji = mode == KeyboardMode.EMOJI_PANEL
        val isMoreTools = mode == KeyboardMode.MORE_TOOLS
        val isTextDeck = mode == KeyboardMode.QWERTY ||
            mode == KeyboardMode.SYMBOLS_PRIMARY ||
            mode == KeyboardMode.SYMBOLS_SECONDARY

        if (isEmoji || isMoreTools) {
            dismissSuggestionPopup()
        }

        // Keep utility toolbar ALWAYS visible on all modes (including Emoji Panel & More Tools)
        toolbarWrapperFrame?.visibility = View.VISIBLE
        utilityToolbarRow?.visibility = if (isVoiceMode) View.INVISIBLE else View.VISIBLE
        voiceOverlayRow?.visibility = if (isVoiceMode) View.VISIBLE else View.GONE

        translateBarView?.visibility = if (isTranslateMode && isTextDeck) View.VISIBLE else View.GONE

        qwertyContainer?.visibility =
            if (mode == KeyboardMode.QWERTY) View.VISIBLE else View.GONE
        symbolsContainer?.visibility =
            if (mode == KeyboardMode.SYMBOLS_PRIMARY || mode == KeyboardMode.SYMBOLS_SECONDARY) {
                View.VISIBLE
            } else {
                View.GONE
            }
        emojiPanelView?.visibility =
            if (isEmoji) View.VISIBLE else View.GONE
        if (isEmoji) {
            emojiPanelView?.onPanelShown()
        }
        clipboardPanelContainer?.visibility =
            if (isClipboard) View.VISIBLE else View.GONE
        cursorPadContainer?.visibility =
            if (isEditPad) View.VISIBLE else View.GONE
        numPadContainer?.visibility =
            if (isNumpad) View.VISIBLE else View.GONE
        moreToolsContainer?.visibility =
            if (isMoreTools) View.VISIBLE else View.GONE

        cursorToolbarBtn?.isSelected = isEditPad
        emojiToolbarBtn?.isSelected = isEmoji
        clipboardToolbarBtn?.isSelected = isClipboard
        numpadToolbarBtn?.isSelected = isNumpad
        moreToolbarBtn?.isSelected = isMoreTools
    }

    private fun startBackspaceRepeat() {
        stopBackspaceRepeat()
        isBackspaceRepeating = true
        mainHandler.postDelayed(backspaceRepeatRunnable, BACKSPACE_INITIAL_DELAY_MS)
    }

    private fun stopBackspaceRepeat() {
        isBackspaceRepeating = false
        mainHandler.removeCallbacks(backspaceRepeatRunnable)
    }

    private fun performKeyHaptic() {
        if (settings.hapticEnabled) {
            performHapticFeedback(
                HapticFeedbackConstants.KEYBOARD_TAP,
                HapticFeedbackConstants.FLAG_IGNORE_VIEW_SETTING
            )
        }
    }

    private fun ensureKeyPreviewPopup(): PopupWindow {
        keyPreviewPopup?.let { return it }

        val popupSizePx = dp(PREVIEW_POPUP_SIZE_DP)
        val furSizePx = dp(PREVIEW_FUR_SIZE_DP)

        val root = FrameLayout(context).apply {
            clipChildren = false
            clipToPadding = false
            background = null
        }
        val label = TextView(context).apply {
            gravity = Gravity.CENTER
            textSize = 50f
            typeface = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                Typeface.create(Typeface.SANS_SERIF, 900, false)
            } else {
                Typeface.create("sans-serif-black", Typeface.BOLD)
            }
            setTextColor(palette.keyTextColor)
            includeFontPadding = false
            applyLegibleFurTextShadow()
            background = KeyboardDrawableFactory.createFurPopupDrawable(context, palette)
            layoutParams = FrameLayout.LayoutParams(furSizePx, furSizePx, Gravity.CENTER)
        }
        root.addView(label)

        val popup = PopupWindow(root, popupSizePx, popupSizePx, false).apply {
            isTouchable = false
            isFocusable = false
            isOutsideTouchable = false
            isClippingEnabled = false
            setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
            animationStyle = 0
        }

        keyPreviewRoot = root
        keyPreviewLabel = label
        keyPreviewPopup = popup
        return popup
    }

    private fun refreshKeyPreviewAppearance() {
        keyPreviewRoot?.background = null
        keyPreviewLabel?.apply {
            setTextColor(palette.keyTextColor)
            background = KeyboardDrawableFactory.createFurPopupDrawable(context, palette)
        }
    }

    private fun showKeyPreview(anchor: View, labelText: String) {
        if (!isAttachedToWindow || windowToken == null || labelText.isEmpty()) return
        mainHandler.removeCallbacks(dismissPreviewRunnable)

        val popup = ensureKeyPreviewPopup()
        keyPreviewLabel?.text = labelText

        anchor.getLocationInWindow(anchorLocation)
        val popupSizePx = dp(PREVIEW_POPUP_SIZE_DP)
        val bottomMarginPx = dp(10f)
        val screenWidth = resources.displayMetrics.widthPixels

        val rawX = anchorLocation[0] + (anchor.width - popupSizePx) / 2
        val targetX = rawX.coerceIn(dp(2f), (screenWidth - popupSizePx - dp(2f)).coerceAtLeast(0))
        val targetY = anchorLocation[1] - popupSizePx - bottomMarginPx

        try {
            if (popup.isShowing) {
                popup.update(targetX, targetY, popupSizePx, popupSizePx)
            } else {
                popup.showAtLocation(this, Gravity.NO_GRAVITY, targetX, targetY)
            }
        } catch (_: RuntimeException) {
            // Gracefully ignore transient BadTokenException during window tear-down
        }
    }

    private fun scheduleHideKeyPreview() {
        mainHandler.removeCallbacks(dismissPreviewRunnable)
        mainHandler.postDelayed(dismissPreviewRunnable, PREVIEW_LINGER_MS)
    }

    private fun hideKeyPreviewImmediately() {
        mainHandler.removeCallbacks(dismissPreviewRunnable)
        hideKeyPreview()
    }

    private fun hideKeyPreview() {
        val popup = keyPreviewPopup ?: return
        if (popup.isShowing) {
            try {
                popup.dismiss()
            } catch (_: IllegalArgumentException) {
                // Window already detached
            }
        }
    }

    private fun cancelPendingLongPress() {
        mainHandler.removeCallbacks(longPressRunnable)
        mainHandler.removeCallbacks(enterLongPressRunnable)
    }

    private fun ensureAltPopup(): PopupWindow {
        altPopup?.let { return it }

        val row = LinearLayout(context).apply {
            orientation = HORIZONTAL
            gravity = Gravity.CENTER
            clipChildren = false
            clipToPadding = false
            // Single big fluffy fur cushion backing ALL alternate symbols together
            setPadding(dp(12f), dp(6f), dp(12f), dp(6f))
        }
        altPopupRow = row

        val popup = PopupWindow(row, LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT, false).apply {
            isTouchable = false
            isFocusable = false
            isOutsideTouchable = false
            isClippingEnabled = false
            setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
            animationStyle = 0
        }
        altPopup = popup
        return popup
    }

    private fun refreshAltPopupAppearance() {
        val count = activeAltItems.size.coerceAtLeast(4)
        altPopupRow?.background = KeyboardDrawableFactory.createFurAltStripBackground(context, palette, count)
        altItemViews.forEach { tv ->
            tv.setTextColor(palette.keyTextColor)
            tv.typeface = boldTypeface
            tv.background = KeyboardDrawableFactory.createAltOptionHighlightDrawable(context)
        }
    }

    private fun showAltSuggestionPopup(anchor: View, items: List<String>) {
        if (!isAttachedToWindow || windowToken == null || items.isEmpty()) return
        hideKeyPreviewImmediately()

        if (settings.hapticEnabled) {
            performHapticFeedback(
                HapticFeedbackConstants.LONG_PRESS,
                HapticFeedbackConstants.FLAG_IGNORE_VIEW_SETTING
            )
        }

        val popup = ensureAltPopup()
        val row = altPopupRow ?: return
        activeAltItems = items

        // ONE single continuous fluffy fur background behind all suggestions
        row.background = KeyboardDrawableFactory.createFurAltStripBackground(context, palette, items.size)

        val hPad = dp(12f)
        val vPad = dp(7f)
        row.setPadding(hPad, vPad, hPad, vPad)

        val screenWidth = resources.displayMetrics.widthPixels
        val sideMargin = dp(6f)
        val maxItemsWidth = (screenWidth - sideMargin * 2 - hPad * 2).coerceAtLeast(dp(120f))
        val itemWidthPx = dp(46f).coerceAtMost((maxItemsWidth / items.size).coerceAtLeast(dp(32f)))
        val itemHeightPx = dp(48f)

        // Reuse pooled TextViews with clean rounded pill highlight (no separate fur ball per option)
        while (altItemViews.size < items.size) {
            val tv = TextView(context).apply {
                textSize = 27f
                typeface = boldTypeface
                setTextColor(palette.keyTextColor)
                gravity = Gravity.CENTER
                includeFontPadding = false
                applyLegibleFurTextShadow()
                background = KeyboardDrawableFactory.createAltOptionHighlightDrawable(context)
            }
            altItemViews.add(tv)
        }

        row.removeAllViews()
        items.forEachIndexed { index, symbol ->
            val tv = altItemViews[index]
            tv.text = symbol
            tv.setTextColor(palette.keyTextColor)
            tv.layoutParams = LayoutParams(itemWidthPx, itemHeightPx)
            row.addView(tv)
        }

        val popupWidthPx = itemWidthPx * items.size + hPad * 2
        val popupHeightPx = itemHeightPx + vPad * 2

        anchor.getLocationInWindow(anchorLocation)
        val anchorCenterX = anchorLocation[0] + anchor.width / 2
        val rawX = anchorCenterX - popupWidthPx / 2
        val targetX = rawX.coerceIn(sideMargin, (screenWidth - popupWidthPx - sideMargin).coerceAtLeast(sideMargin))
        val targetY = anchorLocation[1] - popupHeightPx - dp(4f)

        val defaultIndex = ((anchorCenterX - targetX - hPad).toFloat() / itemWidthPx.coerceAtLeast(1))
            .toInt()
            .coerceIn(0, items.lastIndex)
        selectedAltIndex = defaultIndex

        items.indices.forEach { idx ->
            val tv = altItemViews[idx]
            val selected = (idx == defaultIndex)
            tv.isSelected = selected
            val s = if (selected) 1.12f else 1.0f
            tv.scaleX = s
            tv.scaleY = s
        }

        isAltPopupShowing = true
        try {
            if (popup.isShowing) {
                popup.update(targetX, targetY, popupWidthPx, popupHeightPx)
            } else {
                popup.width = popupWidthPx
                popup.height = popupHeightPx
                popup.showAtLocation(this, Gravity.NO_GRAVITY, targetX, targetY)
            }
        } catch (_: RuntimeException) {
            isAltPopupShowing = false
        }
    }

    private fun updateAltSelection(rawX: Float) {
        val row = altPopupRow ?: return
        if (!isAltPopupShowing || activeAltItems.isEmpty()) return

        row.getLocationOnScreen(altRowScreenLocation)
        val firstWidth = altItemViews.firstOrNull()?.width ?: 0
        val stepW = if (firstWidth > 0) {
            firstWidth.toFloat()
        } else {
            row.width.toFloat() / activeAltItems.size.coerceAtLeast(1)
        }
        val relX = rawX - (altRowScreenLocation[0] + row.paddingLeft)
        val newIndex = (relX / stepW.coerceAtLeast(1f)).toInt().coerceIn(0, activeAltItems.lastIndex)
        if (newIndex != selectedAltIndex) {
            selectedAltIndex = newIndex
            activeAltItems.indices.forEach { idx ->
                val tv = altItemViews[idx]
                val selected = (idx == newIndex)
                tv.isSelected = selected
                val s = if (selected) 1.08f else 1.0f
                tv.scaleX = s
                tv.scaleY = s
            }
            performKeyHaptic()
        }
    }

    private fun hideAltSuggestionPopup() {
        isAltPopupShowing = false
        activeAltItems = emptyList()
        selectedAltIndex = -1
        val popup = altPopup ?: return
        if (popup.isShowing) {
            try {
                popup.dismiss()
            } catch (_: IllegalArgumentException) {
                // Window already detached
            }
        }
    }

    private fun expectedDeckHeightPx(): Int {
        val rowsHeightDp = if (settings.showNumberRow) {
            45f + (48f * 4f) + (4f * 5f)
        } else {
            (48f * 4f) + (4f * 4f)
        }
        return dp(rowsHeightDp)
    }

    private fun dp(value: Float): Int = KeyboardDrawableFactory.dpToPx(context, value)

    /**
     * Lightweight TextView subclass that draws a subtle bold shortcut symbol hint
     * at the top-right corner of the fluffy fur key with zero nested ViewGroup overhead.
     */
    private class FurKeyView(context: Context) : TextView(context) {
        var hintText: String? = null
            set(value) {
                if (field != value) {
                    field = value
                    invalidate()
                }
            }

        var alternates: List<String> = emptyList()
        var isRoundHint: Boolean = false
        var clipboardShortcut: String? = null

        private val hintPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.argb(238, 18, 22, 30)
            textAlign = Paint.Align.RIGHT
            typeface = Typeface.create("sans-serif", Typeface.BOLD)
            textSize = TypedValue.applyDimension(
                TypedValue.COMPLEX_UNIT_SP,
                11f,
                resources.displayMetrics
            )
            setShadowLayer(1.8f, 0f, 0.8f, Color.argb(215, 255, 255, 255))
        }

        private val squareHintMarginRight = TypedValue.applyDimension(
            TypedValue.COMPLEX_UNIT_DIP,
            6.5f,
            resources.displayMetrics
        )
        private val squareHintBaselineY = TypedValue.applyDimension(
            TypedValue.COMPLEX_UNIT_DIP,
            15.5f,
            resources.displayMetrics
        )
        private val roundHintMarginRight = TypedValue.applyDimension(
            TypedValue.COMPLEX_UNIT_DIP,
            8.5f,
            resources.displayMetrics
        )
        private val roundHintBaselineY = TypedValue.applyDimension(
            TypedValue.COMPLEX_UNIT_DIP,
            16.5f,
            resources.displayMetrics
        )

        override fun onDraw(canvas: Canvas) {
            super.onDraw(canvas)
            val hint = hintText
            if (!hint.isNullOrEmpty() && width > 0) {
                val xOffset = if (isRoundHint) roundHintMarginRight else squareHintMarginRight
                val yOffset = if (isRoundHint) roundHintBaselineY else squareHintBaselineY
                canvas.drawText(hint, width - xOffset, yOffset, hintPaint)
            }
        }
    }

    private companion object {
        const val BACKSPACE_INITIAL_DELAY_MS = 380L
        const val BACKSPACE_REPEAT_INTERVAL_MS = 55L
        const val DOUBLE_TAP_WINDOW_MS = 320L
        const val LONG_PRESS_TIMEOUT_MS = 300L
        const val PREVIEW_POPUP_SIZE_DP = 88f
        const val PREVIEW_FUR_SIZE_DP = 80f
        const val PREVIEW_LINGER_MS = 55L
    }
}
