package com.example.keyboard

import android.content.Context
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.Drawable
import android.text.TextUtils
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView

enum class MoreToolId {
    TRANSLATE,
    SETTINGS,
    NUMBER_ROW,
    THEME,
    HAPTICS,
    CLIP_MANAGER,
    SELECT_ALL,
    EDIT_PAD,
    SWITCH_IME
}

/**
 * Expandable "More items" grid panel opened from the More icon after Settings in the utility toolbar.
 * Built programmatically using fluffy fur feather tiles and crisp vector icons.
 */
class MoreToolsView(
    context: Context,
    private val palette: GlassThemePalette,
    private val onHaptic: () -> Unit,
    private val onToolSelected: (MoreToolId) -> Unit
) : LinearLayout(context) {

    private data class ToolDescriptor(
        val id: MoreToolId,
        val title: String,
        val icon: Drawable,
        val statusText: String? = null,
        val isHighlighted: Boolean = false
    )

    private val boldTypeface: Typeface = Typeface.create("sans-serif", Typeface.BOLD)
    private val mediumTypeface: Typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)

    private val activeHighlightPalette: GlassThemePalette = palette.copy(
        furTintColor = Color.rgb(245, 206, 86),
        furPressedMultiplyColor = Color.rgb(245, 206, 86),
        furPressedGlowColor = 0
    )

    private val gridContainer: LinearLayout

    init {
        orientation = VERTICAL
        clipChildren = false
        clipToPadding = false
        layoutParams = LayoutParams(LayoutParams.MATCH_PARENT, dp(276f))
        setPadding(dp(4f), dp(4f), dp(4f), dp(4f))

        val scroll = ScrollView(context).apply {
            isVerticalScrollBarEnabled = false
            clipChildren = false
            clipToPadding = false
            layoutParams = LayoutParams(LayoutParams.MATCH_PARENT, 0, 1f)
        }
        gridContainer = LinearLayout(context).apply {
            orientation = VERTICAL
            clipChildren = false
            clipToPadding = false
            layoutParams = android.widget.FrameLayout.LayoutParams(
                LayoutParams.MATCH_PARENT,
                LayoutParams.WRAP_CONTENT
            )
        }
        scroll.addView(gridContainer)
        addView(scroll)
    }

    fun refresh(
        settings: GlassKeyboardSettings,
        isTranslateActive: Boolean,
        sourceLang: TranslateLangOption,
        targetLang: TranslateLangOption
    ) {
        gridContainer.removeAllViews()
        val iconPx = dp(24f)
        val themeName = GlassKeyboardThemes.findById(settings.themeId).displayName
            .replace(" Fur", "")

        val tools = listOf(
            ToolDescriptor(
                id = MoreToolId.TRANSLATE,
                title = "Translate",
                icon = TranslateIconDrawable(palette.keyTextColor, iconPx),
                statusText = "${sourceLang.shortName} ⇄ ${targetLang.shortName}",
                isHighlighted = isTranslateActive
            ),
            ToolDescriptor(
                id = MoreToolId.SETTINGS,
                title = "Settings",
                icon = SettingsGearIconDrawable(palette.keyTextColor, iconPx),
                statusText = "Preferences"
            ),
            ToolDescriptor(
                id = MoreToolId.NUMBER_ROW,
                title = "Numbers",
                icon = NumpadIconDrawable(palette.keyTextColor, iconPx),
                statusText = if (settings.showNumberRow) "On" else "Off",
                isHighlighted = settings.showNumberRow
            ),
            ToolDescriptor(
                id = MoreToolId.THEME,
                title = "Theme",
                icon = PaletteIconDrawable(palette.keyTextColor, iconPx),
                statusText = themeName
            ),
            ToolDescriptor(
                id = MoreToolId.HAPTICS,
                title = "Haptics",
                icon = HapticIconDrawable(palette.keyTextColor, iconPx),
                statusText = if (settings.hapticEnabled) "On" else "Off",
                isHighlighted = settings.hapticEnabled
            ),
            ToolDescriptor(
                id = MoreToolId.CLIP_MANAGER,
                title = "Clipboard",
                icon = ClipboardIconDrawable(palette.keyTextColor, iconPx),
                statusText = "Manager"
            ),
            ToolDescriptor(
                id = MoreToolId.EDIT_PAD,
                title = "Edit Pad",
                icon = CursorControlIconDrawable(palette.keyTextColor, iconPx),
                statusText = "Cursor"
            ),
            ToolDescriptor(
                id = MoreToolId.SELECT_ALL,
                title = "Select All",
                icon = EditPadDoubleChevronIconDrawable(palette.keyTextColor, iconPx, forward = true),
                statusText = "Box Text"
            ),
            ToolDescriptor(
                id = MoreToolId.SWITCH_IME,
                title = "Switch IME",
                icon = GlobeSwitchIconDrawable(palette.keyTextColor, iconPx),
                statusText = "Keyboard"
            )
        )

        val cols = 3
        var idx = 0
        while (idx < tools.size) {
            val row = LinearLayout(context).apply {
                orientation = HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                clipChildren = false
                clipToPadding = false
                layoutParams = LayoutParams(LayoutParams.MATCH_PARENT, dp(82f)).apply {
                    topMargin = dp(2f)
                    bottomMargin = dp(4f)
                }
            }
            for (c in 0 until cols) {
                if (idx < tools.size) {
                    row.addView(createToolTile(tools[idx++]))
                } else {
                    row.addView(View(context).apply {
                        layoutParams = LayoutParams(0, LayoutParams.MATCH_PARENT, 1f)
                    })
                }
            }
            gridContainer.addView(row)
        }
    }

    private fun createToolTile(tool: ToolDescriptor): LinearLayout {
        val tilePalette = if (tool.isHighlighted) activeHighlightPalette else palette
        return LinearLayout(context).apply {
            orientation = VERTICAL
            gravity = Gravity.CENTER
            isClickable = true
            isFocusable = true
            contentDescription = tool.title
            minimumHeight = dp(48f)
            background = KeyboardDrawableFactory.createFurKeyBackground(
                context = context,
                shape = FurKeyShape.RECT,
                palette = tilePalette
            )
            layoutParams = LayoutParams(0, LayoutParams.MATCH_PARENT, 1f).apply {
                setMargins(dp(3f), 0, dp(3f), 0)
            }
            setPadding(dp(8f), dp(6f), dp(8f), dp(6f))

            addView(ImageView(context).apply {
                setImageDrawable(tool.icon)
                scaleType = ImageView.ScaleType.CENTER
                layoutParams = LayoutParams(dp(26f), dp(26f))
            })

            addView(TextView(context).apply {
                text = tool.title
                textSize = 13.5f
                typeface = boldTypeface
                setTextColor(palette.keyTextColor)
                gravity = Gravity.CENTER
                maxLines = 1
                ellipsize = TextUtils.TruncateAt.END
                includeFontPadding = false
                setShadowLayer(2f, 0f, 1f, Color.argb(170, 255, 255, 255))
                layoutParams = LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT).apply {
                    topMargin = dp(3f)
                }
            })

            val status = tool.statusText
            if (!status.isNullOrEmpty()) {
                addView(TextView(context).apply {
                    text = status
                    textSize = 11f
                    typeface = mediumTypeface
                    setTextColor(palette.secondaryTextColor)
                    gravity = Gravity.CENTER
                    maxLines = 1
                    ellipsize = TextUtils.TruncateAt.END
                    includeFontPadding = false
                    setShadowLayer(2f, 0f, 1f, Color.argb(165, 255, 255, 255))
                    layoutParams = LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT).apply {
                        topMargin = dp(1f)
                    }
                })
            }

            setOnClickListener {
                onHaptic()
                onToolSelected(tool.id)
            }
        }
    }

    private fun dp(value: Float): Int =
        TypedValue.applyDimension(
            TypedValue.COMPLEX_UNIT_DIP,
            value,
            context.resources.displayMetrics
        ).toInt()
}
