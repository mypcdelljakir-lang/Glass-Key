package com.example.keyboard

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Color
import android.graphics.Typeface
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.MotionEvent
import android.widget.ImageButton
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView

/**
 * Pure-Kotlin programmatic Numeric Pad (Numpad):
 * - Top quick strip with Bengali/English alternate digits (১..০ / 1..0)
 * - Left vertical operator column (+, -, /, .)
 * - Center 4x3 large bold numeric grid (1-9, *, 0, #)
 * - Right column (ABC, ১২৩/123 digit-script toggle, Backspace with hold-repeat, Enter action)
 * - Bottom compact full-width Spacebar
 */
class NumPadView(
    context: Context,
    private val palette: GlassThemePalette,
    private val onHaptic: () -> Unit,
    private val onBackToQwerty: () -> Unit,
    private val listenerProvider: () -> GlassKeyboardListener?
) : LinearLayout(context) {

    private val boldTypeface: Typeface = if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.P) {
        Typeface.create(Typeface.SANS_SERIF, 800, false)
    } else {
        Typeface.create("sans-serif-black", Typeface.BOLD)
    }
    private var useBengaliDigits: Boolean = false
    private var imeActionType: ImeActionType = ImeActionType.ENTER

    private var topQuickRow: LinearLayout? = null
    private val quickStripViews = mutableListOf<TextView>()
    private val mainDigitViews = mutableListOf<Pair<Int, TextView>>()
    private lateinit var scriptToggleButton: TextView
    private lateinit var enterIconDrawable: EnterActionIconDrawable

    private val mainHandler = Handler(Looper.getMainLooper())
    private var isBackspaceRepeating = false
    private val backspaceRepeatRunnable = object : Runnable {
        override fun run() {
            if (!isBackspaceRepeating) return
            onHaptic()
            listenerProvider()?.onBackspace()
            mainHandler.postDelayed(this, BACKSPACE_REPEAT_INTERVAL_MS)
        }
    }

    init {
        orientation = VERTICAL
        clipChildren = false
        clipToPadding = false
        layoutParams = LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT)
        setPadding(dp(4f), dp(2f), dp(4f), dp(4f))
        buildHierarchy()
        syncDigitScript()
    }

    override fun onDetachedFromWindow() {
        stopBackspaceRepeat()
        mainHandler.removeCallbacksAndMessages(null)
        super.onDetachedFromWindow()
    }

    fun updateImeAction(actionType: ImeActionType) {
        imeActionType = actionType
        if (::enterIconDrawable.isInitialized) {
            enterIconDrawable.actionType = actionType
        }
    }

    fun updateShowTopNumberRow(show: Boolean) {
        topQuickRow?.visibility = if (show) VISIBLE else GONE
    }

    private fun buildHierarchy() {
        // 1. Top quick row of alternate digits (Bengali ১..০ when main pad is English, or vice-versa)
        val topRow = LinearLayout(context).apply {
            orientation = HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            clipChildren = false
            clipToPadding = false
            layoutParams = LayoutParams(LayoutParams.MATCH_PARENT, dp(42f)).apply {
                bottomMargin = dp(6f)
            }
        }
        repeat(10) {
            val tv = TextView(context).apply {
                textSize = 23f
                typeface = boldTypeface
                setTextColor(palette.keyTextColor)
                setShadowLayer(2f, 0f, 1f, COLOR_FUR_SHADOW)
                gravity = Gravity.CENTER
                includeFontPadding = false
                paint.isFakeBoldText = true
                isClickable = true
                isFocusable = true
                background = createFurSurface(FurKeyShape.SQUARE)
                layoutParams = LayoutParams(0, LayoutParams.MATCH_PARENT, 1f).apply {
                    val m = dp(2f)
                    setMargins(m, 0, m, 0)
                }
                setOnClickListener {
                    onHaptic()
                    listenerProvider()?.onTextInput(text.toString())
                }
            }
            quickStripViews.add(tv)
            topRow.addView(tv)
        }
        topQuickRow = topRow
        addView(topRow)

        // 2. Main 4x5 grid: Left (+, -, /, .) + Center (1-9, *, 0, #) + Right (ABC, ১২৩, ⌫, ↵)
        val upperBlock = LinearLayout(context).apply {
            orientation = HORIZONTAL
            clipChildren = false
            clipToPadding = false
            layoutParams = LayoutParams(LayoutParams.MATCH_PARENT, dp(188f)).apply {
                bottomMargin = dp(5f)
            }
        }

        // Left single-column operator list (+, -, /, .) matching the 4 rows of the grid
        val operatorColumn = LinearLayout(context).apply {
            orientation = VERTICAL
            clipChildren = false
            clipToPadding = false
            layoutParams = LayoutParams(0, LayoutParams.MATCH_PARENT, LEFT_COL_WEIGHT)

            val ops = listOf("+", "-", "/", ".")
            ops.forEachIndexed { rIdx, sym ->
                addView(TextView(context).apply {
                    text = sym
                    textSize = 25f
                    typeface = boldTypeface
                    setTextColor(palette.keyTextColor)
                    setShadowLayer(2f, 0f, 1f, COLOR_FUR_SHADOW)
                    gravity = Gravity.CENTER
                    includeFontPadding = false
                    paint.isFakeBoldText = true
                    isClickable = true
                    isFocusable = true
                    contentDescription = "Insert $sym"
                    background = createFurSurface(FurKeyShape.RECT)
                    layoutParams = LayoutParams(LayoutParams.MATCH_PARENT, 0, 1f).apply {
                        val m = dp(2.5f)
                        setMargins(m, 0, m, if (rIdx < ops.lastIndex) dp(4f) else 0)
                    }
                    setOnClickListener {
                        onHaptic()
                        listenerProvider()?.onTextInput(sym)
                    }
                })
            }
        }
        upperBlock.addView(operatorColumn)

        // Middle 4x3 grid (1-9, *, 0, #)
        val centerGrid = LinearLayout(context).apply {
            orientation = VERTICAL
            clipChildren = false
            clipToPadding = false
            layoutParams = LayoutParams(0, LayoutParams.MATCH_PARENT, CENTER_BLOCK_WEIGHT)
        }
        val rows = listOf(
            listOf("1", "2", "3"),
            listOf("4", "5", "6"),
            listOf("7", "8", "9"),
            listOf("*", "0", "#")
        )
        rows.forEachIndexed { rIdx, tokens ->
            centerGrid.addView(LinearLayout(context).apply {
                orientation = HORIZONTAL
                clipChildren = false
                clipToPadding = false
                layoutParams = LayoutParams(LayoutParams.MATCH_PARENT, 0, 1f).apply {
                    if (rIdx < rows.lastIndex) bottomMargin = dp(4f)
                }
                for (token in tokens) {
                    val digit = token.toIntOrNull()
                    if (digit != null) {
                        val key = createDigitKey(digit, FurKeyShape.RECT)
                        mainDigitViews.add(digit to key)
                        addView(key)
                    } else {
                        val sizeSp = if (token == "*") 31f else 29f
                        val description = if (token == "*") "Asterisk" else "Hash"
                        addView(createSymbolKey(token, sizeSp, description, FurKeyShape.RECT))
                    }
                }
            })
        }
        upperBlock.addView(centerGrid)

        // Right 4-row utility column (ABC, ১২৩/123, Backspace, Enter)
        val rightColumn = LinearLayout(context).apply {
            orientation = VERTICAL
            clipChildren = false
            clipToPadding = false
            layoutParams = LayoutParams(0, LayoutParams.MATCH_PARENT, RIGHT_COL_WEIGHT)

            addView(TextView(context).apply {
                text = "ABC"
                textSize = 18f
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
                layoutParams = LayoutParams(LayoutParams.MATCH_PARENT, 0, 1f).apply {
                    val m = dp(2.5f)
                    setMargins(m, 0, m, dp(4f))
                }
                setOnClickListener {
                    onHaptic()
                    stopBackspaceRepeat()
                    onBackToQwerty()
                }
            })

            scriptToggleButton = TextView(context).apply {
                textSize = 18f
                typeface = boldTypeface
                setTextColor(palette.keyTextColor)
                setShadowLayer(2f, 0f, 1f, COLOR_FUR_SHADOW)
                gravity = Gravity.CENTER
                includeFontPadding = false
                paint.isFakeBoldText = true
                isClickable = true
                isFocusable = true
                contentDescription = "Toggle Bengali and English digits"
                background = createFurSurface(FurKeyShape.RECT)
                layoutParams = LayoutParams(LayoutParams.MATCH_PARENT, 0, 1f).apply {
                    val m = dp(2.5f)
                    setMargins(m, 0, m, dp(4f))
                }
                setOnClickListener {
                    onHaptic()
                    useBengaliDigits = !useBengaliDigits
                    syncDigitScript()
                }
            }
            addView(scriptToggleButton)

            addView(createBackspaceKey().apply {
                layoutParams = LayoutParams(LayoutParams.MATCH_PARENT, 0, 1f).apply {
                    val m = dp(2.5f)
                    setMargins(m, 0, m, dp(4f))
                }
            })

            enterIconDrawable = EnterActionIconDrawable(palette.keyTextColor, dp(25f)).apply {
                actionType = imeActionType
            }
            addView(ImageButton(context).apply {
                setImageDrawable(enterIconDrawable)
                scaleType = ImageView.ScaleType.CENTER
                contentDescription = "Enter"
                isClickable = true
                isFocusable = true
                background = createFurSurface(FurKeyShape.RECT)
                layoutParams = LayoutParams(LayoutParams.MATCH_PARENT, 0, 1f).apply {
                    val m = dp(2.5f)
                    setMargins(m, 0, m, 0)
                }
                setOnClickListener {
                    onHaptic()
                    listenerProvider()?.onEnterAction()
                }
            })
        }
        upperBlock.addView(rightColumn)
        addView(upperBlock)

        // 3. Compact bottom Spacebar row
        val spaceRow = LinearLayout(context).apply {
            orientation = HORIZONTAL
            clipChildren = false
            clipToPadding = false
            layoutParams = LayoutParams(LayoutParams.MATCH_PARENT, dp(44f))

            addView(ImageButton(context).apply {
                setImageDrawable(SpaceBarIconDrawable(palette.keyTextColor, dp(24f)))
                scaleType = ImageView.ScaleType.CENTER
                contentDescription = "Space"
                isClickable = true
                isFocusable = true
                background = createFurSurface(FurKeyShape.SPACEBAR)
                layoutParams = LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT).apply {
                    val m = dp(2.5f)
                    setMargins(m, 0, m, 0)
                }
                setOnClickListener {
                    onHaptic()
                    listenerProvider()?.onSpace()
                }
            })
        }
        addView(spaceRow)
    }

    private fun createDigitKey(digit: Int, shape: FurKeyShape): TextView {
        return TextView(context).apply {
            textSize = 29f
            typeface = boldTypeface
            setTextColor(palette.keyTextColor)
            setShadowLayer(2f, 0f, 1f, COLOR_FUR_SHADOW)
            gravity = Gravity.CENTER
            includeFontPadding = false
            paint.isFakeBoldText = true
            isClickable = true
            isFocusable = true
            contentDescription = digit.toString()
            background = createFurSurface(shape)
            layoutParams = LayoutParams(0, LayoutParams.MATCH_PARENT, 1f).apply {
                val m = dp(2.5f)
                setMargins(m, 0, m, 0)
            }
            setOnClickListener {
                onHaptic()
                listenerProvider()?.onTextInput(text.toString())
            }
        }
    }

    private fun createSymbolKey(
        symbol: String,
        textSizeSp: Float,
        description: String,
        shape: FurKeyShape
    ): TextView {
        return TextView(context).apply {
            text = symbol
            textSize = textSizeSp
            typeface = boldTypeface
            setTextColor(palette.keyTextColor)
            setShadowLayer(2f, 0f, 1f, COLOR_FUR_SHADOW)
            gravity = Gravity.CENTER
            includeFontPadding = false
            paint.isFakeBoldText = true
            isClickable = true
            isFocusable = true
            contentDescription = description
            background = createFurSurface(shape)
            layoutParams = LayoutParams(0, LayoutParams.MATCH_PARENT, 1f).apply {
                val m = dp(2.5f)
                setMargins(m, 0, m, 0)
            }
            setOnClickListener {
                onHaptic()
                listenerProvider()?.onTextInput(symbol)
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
            background = createFurSurface(FurKeyShape.RECT)
            setOnTouchListener { view, event ->
                when (event.actionMasked) {
                    MotionEvent.ACTION_DOWN -> {
                        view.isPressed = true
                        onHaptic()
                        listenerProvider()?.onBackspace()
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

    private fun createFurSurface(shape: FurKeyShape) =
        KeyboardDrawableFactory.createFurKeyBackground(context, shape, palette)

    private fun syncDigitScript() {
        val mainDigits = if (useBengaliDigits) BENGALI_DIGITS else ENGLISH_DIGITS
        val topDigits = if (useBengaliDigits) ENGLISH_DIGITS else BENGALI_DIGITS
        val topOrder = listOf(1, 2, 3, 4, 5, 6, 7, 8, 9, 0)

        quickStripViews.forEachIndexed { idx, tv ->
            val d = topDigits[topOrder[idx]]
            tv.text = d
            tv.contentDescription = "Insert $d"
        }
        mainDigitViews.forEach { (num, tv) ->
            val d = mainDigits[num]
            tv.text = d
            tv.contentDescription = d
        }
        scriptToggleButton.text = if (useBengaliDigits) "123" else "১২৩"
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

    private fun dp(value: Float): Int = KeyboardDrawableFactory.dpToPx(context, value)

    private companion object {
        const val LEFT_COL_WEIGHT = 1.0f
        const val CENTER_BLOCK_WEIGHT = 3.0f
        const val RIGHT_COL_WEIGHT = 1.0f
        const val BACKSPACE_INITIAL_DELAY_MS = 380L
        const val BACKSPACE_REPEAT_INTERVAL_MS = 55L

        val ENGLISH_DIGITS = listOf("0", "1", "2", "3", "4", "5", "6", "7", "8", "9")
        val BENGALI_DIGITS = listOf("০", "১", "২", "৩", "৪", "৫", "৬", "৭", "৮", "৯")

        val COLOR_FUR_SHADOW = Color.argb(150, 255, 255, 255)
        val COLOR_BACKSPACE_ON_FUR = Color.rgb(212, 46, 56)
    }
}
