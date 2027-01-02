package com.example.keyboard

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.Drawable
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.widget.ImageButton
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView

/**
 * Modern programmatic Edit Pad panel matching the sleek dark translucent selection &
 * navigation grid: ABC + title + live selection pill, "All clips ›", 4x3 cursor/edit
 * keys with sticky Select On/Off gold toggle, and a 5-key bottom row (All, Word, Undo,
 * Redo, Backspace).
 */
class EditPadView(
    context: Context,
    private val palette: GlassThemePalette,
    private val onHaptic: () -> Unit,
    @Suppress("unused")
    private val onBackToQwerty: () -> Unit,
    private val listenerProvider: () -> GlassKeyboardListener?
) : LinearLayout(context) {

    private val boldTypeface: Typeface = Typeface.create("sans-serif", Typeface.BOLD)
    private val mediumTypeface: Typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)

    private var isSelectMode: Boolean = false
    private var selectedCharCount: Int = 0
    private var canUndo: Boolean = true
    private var canRedo: Boolean = true

    private val goldHighlightPalette: GlassThemePalette = palette.copy(
        furTintColor = Color.rgb(245, 206, 86),
        furPressedMultiplyColor = Color.rgb(245, 206, 86),
        furPressedGlowColor = 0
    )
    private val mutedInkColor: Int = Color.argb(
        105,
        Color.red(palette.keyTextColor),
        Color.green(palette.keyTextColor),
        Color.blue(palette.keyTextColor)
    )

    private lateinit var selectToggleCard: LinearLayout
    private lateinit var selectTitleView: TextView
    private lateinit var selectStateView: TextView
    private lateinit var copyButton: TextView
    private lateinit var cutButton: TextView
    private lateinit var undoButton: ImageButton
    private lateinit var redoButton: ImageButton
    private lateinit var undoIcon: EditPadUndoRedoIconDrawable
    private lateinit var redoIcon: EditPadUndoRedoIconDrawable

    private val mainHandler = Handler(Looper.getMainLooper())
    private var repeatAction: (() -> Unit)? = null
    private val repeatRunnable = object : Runnable {
        override fun run() {
            val action = repeatAction ?: return
            onHaptic()
            action()
            mainHandler.postDelayed(this, REPEAT_INTERVAL_MS)
        }
    }

    init {
        orientation = VERTICAL
        clipChildren = false
        clipToPadding = false
        layoutParams = LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT)
        setPadding(dp(4f), dp(4f), dp(4f), dp(4f))
        buildHierarchy()
        refreshVisualStates()
    }

    override fun onDetachedFromWindow() {
        stopRepeat()
        mainHandler.removeCallbacksAndMessages(null)
        super.onDetachedFromWindow()
    }

    fun resetSelectMode() {
        isSelectMode = false
        refreshVisualStates()
    }

    fun updateSelectionState(
        charCount: Int,
        undoAvailable: Boolean = true,
        redoAvailable: Boolean = true
    ) {
        selectedCharCount = charCount.coerceAtLeast(0)
        canUndo = undoAvailable
        canRedo = redoAvailable
        refreshVisualStates()
    }

    private fun buildHierarchy() {
        // Row 1: [« Previous Word] [⌃ Up] [» Next Word] [Cut] [Copy] [Paste]
        addView(createGridRow(heightDp = 52f).apply {
            addView(
                createIconSublabelKey(
                    icon = EditPadDoubleChevronIconDrawable(palette.keyTextColor, dp(24f), forward = false),
                    sublabel = "Word",
                    description = "Previous word",
                    repeatable = true
                ) {
                    listenerProvider()?.onEditPadWordMove(forward = false, extendSelection = isSelectMode)
                }
            )
            addView(
                createIconOnlyKey(
                    icon = EditPadChevronIconDrawable(palette.keyTextColor, dp(30f), EditPadDirection.UP),
                    description = "Cursor up",
                    repeatable = true
                ) {
                    listenerProvider()?.onEditPadCursorMove(0, -1, extendSelection = isSelectMode)
                }
            )
            addView(
                createIconSublabelKey(
                    icon = EditPadDoubleChevronIconDrawable(palette.keyTextColor, dp(24f), forward = true),
                    sublabel = "Word",
                    description = "Next word",
                    repeatable = true
                ) {
                    listenerProvider()?.onEditPadWordMove(forward = true, extendSelection = isSelectMode)
                }
            )
            cutButton = createActionTextKey(
                label = "Cut",
                description = "Cut selected text"
            ) {
                if (selectedCharCount > 0) {
                    listenerProvider()?.onCut()
                }
            }
            addView(cutButton)

            copyButton = createActionTextKey(
                label = "Copy",
                description = "Copy selected text"
            ) {
                if (selectedCharCount > 0) {
                    listenerProvider()?.onCopy()
                }
            }
            addView(copyButton)

            val pasteBtn = createActionTextKey(
                label = "Paste",
                description = "Paste clipboard text"
            ) {
                listenerProvider()?.onPaste()
            }.apply {
                setTextColor(palette.keyTextColor)
                background = createFurSurface(FurKeyShape.RECT)
            }
            addView(pasteBtn)
        })

        // Row 2: [‹ Left] [Select Off/On] [› Right] [All] [Word] [ABC]
        addView(createGridRow(heightDp = 52f).apply {
            addView(
                createIconOnlyKey(
                    icon = EditPadChevronIconDrawable(palette.keyTextColor, dp(30f), EditPadDirection.LEFT),
                    description = "Cursor left",
                    repeatable = true
                ) {
                    listenerProvider()?.onEditPadCursorMove(-1, 0, extendSelection = isSelectMode)
                }
            )
            selectToggleCard = createSelectToggleKey()
            addView(selectToggleCard)
            addView(
                createIconOnlyKey(
                    icon = EditPadChevronIconDrawable(palette.keyTextColor, dp(30f), EditPadDirection.RIGHT),
                    description = "Cursor right",
                    repeatable = true
                ) {
                    listenerProvider()?.onEditPadCursorMove(1, 0, extendSelection = isSelectMode)
                }
            )
            addView(
                createTwoLineTextKey(
                    title = "All",
                    sublabel = "Select",
                    description = "Select all"
                ) {
                    listenerProvider()?.onSelectAll()
                }
            )
            addView(
                createTwoLineTextKey(
                    title = "Word",
                    sublabel = "Select",
                    description = "Select current word"
                ) {
                    listenerProvider()?.onSelectWord()
                }
            )
            // ABC Back to Qwerty key
            addView(TextView(context).apply {
                text = "ABC"
                textSize = 17f
                typeface = boldTypeface
                setTextColor(palette.keyTextColor)
                setShadowLayer(2f, 0f, 1f, COLOR_FUR_SHADOW)
                gravity = Gravity.CENTER
                includeFontPadding = false
                paint.isFakeBoldText = true
                isClickable = true
                isFocusable = true
                contentDescription = "Back to keyboard"
                background = createFurSurface(FurKeyShape.RECT)
                layoutParams = keyCellParams(1f)
                setOnClickListener {
                    onHaptic()
                    onBackToQwerty()
                }
            })
        })

        // Row 3: [|< Start] [⌄ Down] [>| End] [Undo] [Redo] [⌫ Backspace]
        addView(createGridRow(heightDp = 52f).apply {
            addView(
                createIconSublabelKey(
                    icon = EditPadBoundaryIconDrawable(palette.keyTextColor, dp(22f), toEnd = false),
                    sublabel = "Start",
                    description = "Move to text start",
                    repeatable = false
                ) {
                    listenerProvider()?.onEditPadLineBoundary(toEnd = false, extendSelection = isSelectMode)
                }
            )
            addView(
                createIconOnlyKey(
                    icon = EditPadChevronIconDrawable(palette.keyTextColor, dp(30f), EditPadDirection.DOWN),
                    description = "Cursor down",
                    repeatable = true
                ) {
                    listenerProvider()?.onEditPadCursorMove(0, 1, extendSelection = isSelectMode)
                }
            )
            addView(
                createIconSublabelKey(
                    icon = EditPadBoundaryIconDrawable(palette.keyTextColor, dp(22f), toEnd = true),
                    sublabel = "End",
                    description = "Move to text end",
                    repeatable = false
                ) {
                    listenerProvider()?.onEditPadLineBoundary(toEnd = true, extendSelection = isSelectMode)
                }
            )

            undoIcon = EditPadUndoRedoIconDrawable(palette.keyTextColor, dp(22f), isRedo = false)
            undoButton = createIconOnlyKey(
                icon = undoIcon,
                description = "Undo",
                repeatable = false,
                shape = FurKeyShape.RECT
            ) {
                listenerProvider()?.onUndo()
            }
            addView(undoButton)

            redoIcon = EditPadUndoRedoIconDrawable(palette.keyTextColor, dp(22f), isRedo = true)
            redoButton = createIconOnlyKey(
                icon = redoIcon,
                description = "Redo",
                repeatable = false,
                shape = FurKeyShape.RECT
            ) {
                listenerProvider()?.onRedo()
            }
            addView(redoButton)

            addView(
                createBackspaceKey()
            )
        })
    }

    private fun refreshVisualStates() {
        val hasSelection = selectedCharCount > 0

        // Select On/Off toggle using fluffy fur (gold-tinted fur when ON)
        if (isSelectMode) {
            selectToggleCard.background = KeyboardDrawableFactory.createFurKeyBackground(
                context,
                FurKeyShape.RECT,
                goldHighlightPalette
            )
            selectTitleView.setTextColor(palette.keyTextColor)
            selectStateView.text = "On"
            selectStateView.setTextColor(palette.secondaryTextColor)
        } else {
            selectToggleCard.background = createFurSurface(FurKeyShape.RECT)
            selectTitleView.setTextColor(palette.keyTextColor)
            selectStateView.text = "Off"
            selectStateView.setTextColor(palette.secondaryTextColor)
        }

        // Copy & Cut highlight in gold fluffy fur when text is selected
        val copyCutTextColor = if (hasSelection) palette.keyTextColor else mutedInkColor
        val copyCutPalette = if (hasSelection) goldHighlightPalette else palette
        copyButton.setTextColor(copyCutTextColor)
        copyButton.background = KeyboardDrawableFactory.createFurKeyBackground(
            context,
            FurKeyShape.RECT,
            copyCutPalette
        )
        copyButton.isEnabled = hasSelection

        cutButton.setTextColor(copyCutTextColor)
        cutButton.background = KeyboardDrawableFactory.createFurKeyBackground(
            context,
            FurKeyShape.RECT,
            copyCutPalette
        )
        cutButton.isEnabled = hasSelection

        // Undo / Redo tint
        undoIcon.iconColor = if (canUndo) palette.keyTextColor else mutedInkColor
        redoIcon.iconColor = if (canRedo) palette.keyTextColor else mutedInkColor
        undoButton.isEnabled = canUndo
        redoButton.isEnabled = canRedo
    }

    private fun createGridRow(heightDp: Float): LinearLayout {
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

    private fun createSelectToggleKey(): LinearLayout {
        return LinearLayout(context).apply {
            orientation = VERTICAL
            gravity = Gravity.CENTER
            isClickable = true
            isFocusable = true
            contentDescription = "Toggle text selection mode"
            layoutParams = keyCellParams(1f)

            selectTitleView = TextView(context).apply {
                text = "Select"
                textSize = 18f
                typeface = boldTypeface
                gravity = Gravity.CENTER
                includeFontPadding = false
                setShadowLayer(2f, 0f, 1f, COLOR_FUR_SHADOW)
            }
            selectStateView = TextView(context).apply {
                text = "Off"
                textSize = 13.5f
                typeface = boldTypeface
                gravity = Gravity.CENTER
                includeFontPadding = false
                setPadding(0, dp(1f), 0, 0)
                setShadowLayer(1.6f, 0f, 0.8f, COLOR_FUR_SHADOW)
            }
            addView(selectTitleView)
            addView(selectStateView)

            setOnClickListener {
                onHaptic()
                isSelectMode = !isSelectMode
                refreshVisualStates()
            }
        }
    }

    private fun createTwoLineTextKey(
        title: String,
        sublabel: String,
        description: String,
        onClick: () -> Unit
    ): LinearLayout {
        return LinearLayout(context).apply {
            orientation = VERTICAL
            gravity = Gravity.CENTER
            isClickable = true
            isFocusable = true
            contentDescription = description
            background = createFurSurface(FurKeyShape.SQUARE)
            layoutParams = keyCellParams(1f)

            addView(TextView(context).apply {
                text = title
                textSize = 17.5f
                typeface = boldTypeface
                setTextColor(palette.keyTextColor)
                gravity = Gravity.CENTER
                includeFontPadding = false
                setShadowLayer(2f, 0f, 1f, COLOR_FUR_SHADOW)
            })
            addView(TextView(context).apply {
                text = sublabel
                textSize = 12.5f
                typeface = boldTypeface
                setTextColor(palette.secondaryTextColor)
                gravity = Gravity.CENTER
                includeFontPadding = false
                setPadding(0, dp(1f), 0, 0)
                setShadowLayer(1.5f, 0f, 0.8f, COLOR_FUR_SHADOW)
            })

            setOnClickListener {
                onHaptic()
                onClick()
            }
        }
    }

    @SuppressLint("ClickableViewAccessibility")
    private fun createIconSublabelKey(
        icon: Drawable,
        sublabel: String,
        description: String,
        repeatable: Boolean,
        action: () -> Unit
    ): LinearLayout {
        return LinearLayout(context).apply {
            orientation = VERTICAL
            gravity = Gravity.CENTER
            isClickable = true
            isFocusable = true
            contentDescription = description
            background = createFurSurface(FurKeyShape.RECT)
            layoutParams = keyCellParams(1f)

            addView(ImageView(context).apply {
                setImageDrawable(icon)
                scaleType = ImageView.ScaleType.CENTER
                layoutParams = LayoutParams(dp(26f), dp(26f))
            })
            addView(TextView(context).apply {
                text = sublabel
                textSize = 13.5f
                typeface = boldTypeface
                setTextColor(palette.secondaryTextColor)
                gravity = Gravity.CENTER
                includeFontPadding = false
                setShadowLayer(1.5f, 0f, 0.8f, COLOR_FUR_SHADOW)
            })

            if (repeatable) {
                attachRepeatTouch(this, action)
            } else {
                setOnClickListener {
                    onHaptic()
                    action()
                }
            }
        }
    }

    @SuppressLint("ClickableViewAccessibility")
    private fun createIconOnlyKey(
        icon: Drawable,
        description: String,
        repeatable: Boolean,
        shape: FurKeyShape = FurKeyShape.RECT,
        action: () -> Unit
    ): ImageButton {
        return ImageButton(context).apply {
            setImageDrawable(icon)
            scaleType = ImageView.ScaleType.CENTER
            contentDescription = description
            isClickable = true
            isFocusable = true
            background = createFurSurface(shape)
            layoutParams = keyCellParams(1f)

            if (repeatable) {
                attachRepeatTouch(this, action)
            } else {
                setOnClickListener {
                    onHaptic()
                    action()
                }
            }
        }
    }

    private fun createActionTextKey(
        label: String,
        description: String,
        action: () -> Unit
    ): TextView {
        return TextView(context).apply {
            text = label
            textSize = 18.5f
            typeface = boldTypeface
            gravity = Gravity.CENTER
            isClickable = true
            isFocusable = true
            contentDescription = description
            setShadowLayer(2f, 0f, 1f, COLOR_FUR_SHADOW)
            layoutParams = keyCellParams(1f)
            setOnClickListener {
                onHaptic()
                action()
            }
        }
    }

    @SuppressLint("ClickableViewAccessibility")
    private fun createBackspaceKey(): ImageButton {
        return ImageButton(context).apply {
            setImageDrawable(BackspaceIconDrawable(COLOR_BACKSPACE_ON_FUR, dp(26f)))
            scaleType = ImageView.ScaleType.CENTER
            contentDescription = "Backspace"
            isClickable = true
            isFocusable = true
            background = createFurSurface(FurKeyShape.SQUARE)
            layoutParams = keyCellParams(1f)
            attachRepeatTouch(this) {
                listenerProvider()?.onBackspace()
            }
        }
    }

    private fun createFurSurface(shape: FurKeyShape): Drawable =
        KeyboardDrawableFactory.createFurKeyBackground(context, shape, palette)

    @SuppressLint("ClickableViewAccessibility")
    private fun attachRepeatTouch(view: View, action: () -> Unit) {
        view.setOnTouchListener { v, event ->
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    v.isPressed = true
                    onHaptic()
                    action()
                    startRepeat(action)
                    true
                }
                MotionEvent.ACTION_UP -> {
                    v.isPressed = false
                    stopRepeat()
                    v.performClick()
                    true
                }
                MotionEvent.ACTION_CANCEL -> {
                    v.isPressed = false
                    stopRepeat()
                    true
                }
                else -> false
            }
        }
    }

    private fun startRepeat(action: () -> Unit) {
        stopRepeat()
        repeatAction = action
        mainHandler.postDelayed(repeatRunnable, REPEAT_INITIAL_DELAY_MS)
    }

    private fun stopRepeat() {
        repeatAction = null
        mainHandler.removeCallbacks(repeatRunnable)
    }

    private fun keyCellParams(weight: Float): LayoutParams =
        LayoutParams(0, LayoutParams.MATCH_PARENT, weight).apply {
            val m = dp(3f)
            setMargins(m, 0, m, 0)
        }

    private fun dp(value: Float): Int = KeyboardDrawableFactory.dpToPx(context, value)

    private companion object {
        const val REPEAT_INITIAL_DELAY_MS = 340L
        const val REPEAT_INTERVAL_MS = 65L

        val COLOR_FUR_SHADOW = Color.argb(150, 255, 255, 255)
        val COLOR_BACKSPACE_ON_FUR = Color.rgb(212, 46, 56)
    }
}
