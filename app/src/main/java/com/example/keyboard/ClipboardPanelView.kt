package com.example.keyboard

import android.content.Context
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.StateListDrawable
import android.text.TextUtils
import android.util.StateSet
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.ImageButton
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Switch
import android.widget.TextView
import android.widget.Toast

/**
 * Pure-Kotlin programmatic Clipboard Panel embedded in the keyboard deck.
 * - Header: [‹] Clipboard   [Manage] [Switch] [+] [⚙] [🗑]
 * - Utility toolbar stays visible above this panel so switching tabs is instant.
 * - Fixed-height 2-column cards prevent sibling overlap & shifted touch targets.
 * - Every card binds its exact immutable item.id & item.text cleanly so Pin / Paste / Delete
 *   always act on the tapped item.
 * - Inline settings enforce auto-delete duration, max saved copies, layout order, and 1/2-column view.
 */
class ClipboardPanelView(
    context: Context,
    private val onHaptic: () -> Unit,
    private val onBackToQwerty: () -> Unit,
    private val onPasteText: (String) -> Unit,
    private val onOpenManage: () -> Unit
) : FrameLayout(context) {

    private val boldTypeface: Typeface = Typeface.create("sans-serif", Typeface.BOLD)
    private val mediumTypeface: Typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
    private val regularTypeface: Typeface = Typeface.create("sans-serif", Typeface.NORMAL)

    private var clipSettings: ClipboardSettings = ClipboardHistoryStore.loadSettings(context)
    private var showSettings: Boolean = false
    private var actionTargetItem: ClipboardItem? = null

    private lateinit var contentRoot: LinearLayout
    private lateinit var listScroll: ScrollView
    private lateinit var listContainer: LinearLayout
    private lateinit var settingsScroll: ScrollView
    private lateinit var settingsContainer: LinearLayout
    private lateinit var enableSwitch: Switch
    private lateinit var settingsBtn: ImageButton
    private lateinit var actionOverlay: FrameLayout
    private lateinit var actionPreviewText: TextView
    private lateinit var actionPinLabel: TextView
    private lateinit var actionPinIcon: ImageView
    private lateinit var confirmDeleteAllOverlay: FrameLayout
    private lateinit var confirmDeleteCountText: TextView

    init {
        layoutParams = LayoutParams(LayoutParams.MATCH_PARENT, dp(296f))
        buildShell()
        refresh()
    }

    fun refresh() {
        ClipboardHistoryStore.syncFromSystemClipboard(context, forceCapture = false)
        clipSettings = ClipboardHistoryStore.loadSettings(context)
        enableSwitch.setOnCheckedChangeListener(null)
        enableSwitch.isChecked = clipSettings.enabled
        enableSwitch.setOnCheckedChangeListener { _, checked ->
            onHaptic()
            clipSettings = clipSettings.copy(enabled = checked)
            ClipboardHistoryStore.saveSettings(context, clipSettings)
            refreshContentOnly()
            if (showSettings) refreshSettingsCard()
        }
        dismissActionOverlay()
        dismissDeleteAllConfirm()
        refreshModeVisibility()
        refreshContentOnly()
        refreshSettingsCard()
    }

    private fun buildShell() {
        contentRoot = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT)
            setPadding(dp(4f), dp(2f), dp(4f), dp(4f))
        }

        contentRoot.addView(buildHeaderRow())

        listScroll = ScrollView(context).apply {
            isVerticalScrollBarEnabled = false
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                0,
                1f
            )
        }
        listContainer = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT)
            setPadding(dp(2f), dp(2f), dp(2f), dp(10f))
        }
        listScroll.addView(listContainer)
        contentRoot.addView(listScroll)

        settingsScroll = ScrollView(context).apply {
            isVerticalScrollBarEnabled = false
            visibility = View.GONE
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                0,
                1f
            )
        }
        settingsContainer = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT)
            setPadding(dp(2f), dp(4f), dp(2f), dp(10f))
        }
        settingsScroll.addView(settingsContainer)
        contentRoot.addView(settingsScroll)

        addView(contentRoot)

        actionOverlay = buildActionOverlay()
        actionOverlay.visibility = View.GONE
        addView(actionOverlay)

        confirmDeleteAllOverlay = buildDeleteAllConfirmOverlay()
        confirmDeleteAllOverlay.visibility = View.GONE
        addView(confirmDeleteAllOverlay)
    }

    private fun buildHeaderRow(): LinearLayout {
        return LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                dp(44f)
            ).apply {
                bottomMargin = dp(4f)
            }

            // Back circular button
            addView(ImageButton(context).apply {
                setImageDrawable(BackChevronIconDrawable(COLOR_TEXT_PRIMARY, dp(20f)))
                scaleType = ImageView.ScaleType.CENTER
                contentDescription = "Back to keyboard"
                background = createCircleButtonBg(COLOR_HEADER_BTN, COLOR_HEADER_BTN_PRESSED)
                layoutParams = LinearLayout.LayoutParams(dp(36f), dp(36f))
                setOnClickListener {
                    onHaptic()
                    if (dismissDeleteAllConfirm()) {
                        return@setOnClickListener
                    }
                    if (showSettings) {
                        showSettings = false
                        refreshModeVisibility()
                    } else {
                        dismissActionOverlay()
                        onBackToQwerty()
                    }
                }
            })

            addView(TextView(context).apply {
                text = "Clipboard"
                textSize = 15.5f
                typeface = boldTypeface
                setTextColor(COLOR_TEXT_PRIMARY)
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply {
                    marginStart = dp(8f)
                }
            })

            // Manage pill button -> opens full-screen Clipboard Manager with Import / Export
            addView(TextView(context).apply {
                text = "Manage"
                textSize = 11.5f
                typeface = boldTypeface
                setTextColor(COLOR_CHIP_ACTIVE_TEXT)
                gravity = Gravity.CENTER
                isClickable = true
                isFocusable = true
                contentDescription = "Manage clipboard full screen"
                background = createRoundedButtonBg(
                    normalFill = COLOR_CHIP_ACTIVE_BG,
                    pressedFill = COLOR_CHIP_ACTIVE_PRESSED,
                    cornerDp = 999f
                )
                setPadding(dp(10f), dp(5f), dp(10f), dp(5f))
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                    dp(28f)
                ).apply {
                    marginStart = dp(8f)
                }
                setOnClickListener {
                    onHaptic()
                    dismissActionOverlay()
                    onOpenManage()
                }
            })

            addView(View(context).apply {
                layoutParams = LinearLayout.LayoutParams(0, 1, 1f)
            })

            // Enable / disable clipboard history switch
            enableSwitch = Switch(context).apply {
                contentDescription = "Toggle clipboard history"
                isChecked = clipSettings.enabled
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply {
                    marginEnd = dp(2f)
                }
            }
            addView(enableSwitch)

            // Gear settings toggle
            settingsBtn = ImageButton(context).apply {
                setImageDrawable(SettingsGearIconDrawable(COLOR_TEXT_PRIMARY, dp(18f)))
                scaleType = ImageView.ScaleType.CENTER
                contentDescription = "Clipboard settings"
                background = createCircleButtonBg(COLOR_HEADER_BTN, COLOR_HEADER_BTN_PRESSED)
                layoutParams = LinearLayout.LayoutParams(dp(34f), dp(34f)).apply {
                    marginStart = dp(4f)
                }
                setOnClickListener {
                    onHaptic()
                    dismissActionOverlay()
                    dismissDeleteAllConfirm()
                    showSettings = !showSettings
                    refreshModeVisibility()
                    if (showSettings) {
                        refreshSettingsCard()
                        settingsScroll.post { settingsScroll.scrollTo(0, 0) }
                    }
                }
            }
            addView(settingsBtn)

            // Trash delete all clips (shows confirmation dialog before deleting all copied clips)
            addView(ImageButton(context).apply {
                setImageDrawable(TrashIconDrawable(COLOR_TEXT_PRIMARY, dp(17f)))
                scaleType = ImageView.ScaleType.CENTER
                contentDescription = "Delete all clipboard clips"
                background = createCircleButtonBg(COLOR_HEADER_BTN, COLOR_HEADER_BTN_PRESSED)
                layoutParams = LinearLayout.LayoutParams(dp(34f), dp(34f)).apply {
                    marginStart = dp(4f)
                }
                setOnClickListener {
                    onHaptic()
                    dismissActionOverlay()
                    showDeleteAllConfirmDialog()
                }
            })
        }
    }

    private fun buildActionOverlay(): FrameLayout {
        return FrameLayout(context).apply {
            layoutParams = LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT)
            setBackgroundColor(Color.argb(198, 10, 12, 16))
            isClickable = true
            setOnClickListener { dismissActionOverlay() }

            val sheet = LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                layoutParams = LayoutParams(
                    LayoutParams.MATCH_PARENT,
                    LayoutParams.WRAP_CONTENT,
                    Gravity.BOTTOM
                ).apply {
                    setMargins(dp(8f), 0, dp(8f), dp(10f))
                }
                background = GradientDrawable().apply {
                    shape = GradientDrawable.RECTANGLE
                    cornerRadius = dpF(16f)
                    setColor(COLOR_OVERLAY_SURFACE)
                }
                setPadding(dp(12f), dp(12f), dp(12f), dp(8f))
                isClickable = true
            }

            actionPreviewText = TextView(context).apply {
                textSize = 14.5f
                typeface = mediumTypeface
                setTextColor(COLOR_TEXT_PRIMARY)
                maxLines = 2
                ellipsize = TextUtils.TruncateAt.END
                gravity = Gravity.CENTER
                setPadding(dp(8f), dp(4f), dp(8f), dp(10f))
            }
            sheet.addView(actionPreviewText)

            val btnRow = LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    dp(50f)
                )
            }

            val pinPair = createOverlayActionButton("Pin", PinIconDrawable(COLOR_TEXT_PRIMARY, dp(20f), false)) {
                val item = actionTargetItem ?: return@createOverlayActionButton
                onHaptic()
                val nowPinned = ClipboardHistoryStore.togglePin(context, item.id)
                dismissActionOverlay()
                refreshContentOnly()
                if (nowPinned != null) {
                    Toast.makeText(
                        context,
                        if (nowPinned) "Pinned" else "Unpinned",
                        Toast.LENGTH_SHORT
                    ).show()
                }
            }
            actionPinIcon = pinPair.second
            actionPinLabel = pinPair.third
            btnRow.addView(pinPair.first)

            btnRow.addView(createVerticalDivider())

            val pasteBtn = createOverlayActionButton("Paste", ClipboardIconDrawable(COLOR_TEXT_PRIMARY, dp(20f))) {
                val item = actionTargetItem ?: return@createOverlayActionButton
                onHaptic()
                dismissActionOverlay()
                onPasteText(item.text)
            }
            btnRow.addView(pasteBtn.first)

            btnRow.addView(createVerticalDivider())

            val deleteBtn = createOverlayActionButton("Delete", TrashIconDrawable(COLOR_DELETE_RED, dp(20f)), COLOR_DELETE_RED) {
                val item = actionTargetItem ?: return@createOverlayActionButton
                onHaptic()
                ClipboardHistoryStore.deleteItem(context, item.id)
                dismissActionOverlay()
                refreshContentOnly()
            }
            btnRow.addView(deleteBtn.first)

            sheet.addView(btnRow)
            addView(sheet)
        }
    }

    private fun createOverlayActionButton(
        label: String,
        icon: android.graphics.drawable.Drawable,
        textColor: Int = COLOR_TEXT_PRIMARY,
        onClick: () -> Unit
    ): Triple<LinearLayout, ImageView, TextView> {
        lateinit var iconView: ImageView
        lateinit var labelView: TextView
        val container = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            isClickable = true
            isFocusable = true
            background = createRoundedButtonBg(Color.TRANSPARENT, COLOR_CARD_PRESSED, cornerDp = 10f)
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 1f)
            iconView = ImageView(context).apply {
                setImageDrawable(icon)
                scaleType = ImageView.ScaleType.CENTER
                layoutParams = LinearLayout.LayoutParams(dp(22f), dp(22f)).apply {
                    marginEnd = dp(6f)
                }
            }
            labelView = TextView(context).apply {
                text = label
                textSize = 14.5f
                typeface = boldTypeface
                setTextColor(textColor)
            }
            addView(iconView)
            addView(labelView)
            setOnClickListener { onClick() }
        }
        return Triple(container, iconView, labelView)
    }

    private fun createVerticalDivider(): View = View(context).apply {
        setBackgroundColor(Color.argb(65, 255, 255, 255))
        layoutParams = LinearLayout.LayoutParams(dp(1f).coerceAtLeast(1), dp(26f)).apply {
            gravity = Gravity.CENTER_VERTICAL
        }
    }

    private fun showActionOverlay(item: ClipboardItem) {
        actionTargetItem = item
        actionPreviewText.text = item.text
        actionPinLabel.text = if (item.isPinned) "Unpin" else "Pin"
        actionPinIcon.setImageDrawable(
            PinIconDrawable(
                if (item.isPinned) COLOR_CHIP_ACTIVE_BG else COLOR_TEXT_PRIMARY,
                dp(20f),
                filled = item.isPinned
            )
        )
        actionOverlay.visibility = View.VISIBLE
    }

    private fun dismissActionOverlay() {
        actionTargetItem = null
        actionOverlay.visibility = View.GONE
    }

    private fun buildDeleteAllConfirmOverlay(): FrameLayout {
        return FrameLayout(context).apply {
            layoutParams = LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT)
            setBackgroundColor(Color.argb(215, 8, 12, 18))
            isClickable = true
            setOnClickListener { dismissDeleteAllConfirm() }

            val card = LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER_HORIZONTAL
                layoutParams = LayoutParams(
                    LayoutParams.MATCH_PARENT,
                    LayoutParams.WRAP_CONTENT,
                    Gravity.CENTER
                ).apply {
                    setMargins(dp(20f), 0, dp(20f), 0)
                }
                background = GradientDrawable().apply {
                    shape = GradientDrawable.RECTANGLE
                    cornerRadius = dpF(18f)
                    setColor(Color.argb(250, 24, 30, 44))
                    setStroke(dp(1.2f), Color.argb(60, 255, 255, 255))
                }
                setPadding(dp(18f), dp(18f), dp(18f), dp(16f))
                isClickable = true
            }

            // Top header icon + title
            val headerRow = LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply {
                    bottomMargin = dp(8f)
                }
                addView(ImageView(context).apply {
                    setImageDrawable(TrashIconDrawable(Color.argb(255, 248, 113, 113), dp(20f)))
                    layoutParams = LinearLayout.LayoutParams(dp(24f), dp(24f)).apply {
                        marginEnd = dp(8f)
                    }
                })
                addView(TextView(context).apply {
                    text = "Delete All Clips?"
                    textSize = 16.5f
                    typeface = boldTypeface
                    setTextColor(COLOR_TEXT_PRIMARY)
                })
            }
            card.addView(headerRow)

            // Message description
            confirmDeleteCountText = TextView(context).apply {
                text = "All copied clips will be permanently deleted."
                textSize = 13.5f
                typeface = regularTypeface
                setTextColor(Color.argb(215, 203, 213, 225))
                gravity = Gravity.CENTER
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply {
                    bottomMargin = dp(16f)
                }
            }
            card.addView(confirmDeleteCountText)

            // Buttons row: Cancel and Delete All
            val btnRow = LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    dp(44f)
                )
            }

            // Cancel Button
            btnRow.addView(TextView(context).apply {
                text = "Cancel"
                textSize = 14f
                typeface = boldTypeface
                setTextColor(COLOR_TEXT_PRIMARY)
                gravity = Gravity.CENTER
                isClickable = true
                isFocusable = true
                background = createRoundedButtonBg(
                    normalFill = Color.argb(45, 255, 255, 255),
                    pressedFill = Color.argb(85, 255, 255, 255),
                    cornerDp = 10f
                )
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 1f).apply {
                    marginEnd = dp(6f)
                }
                setOnClickListener {
                    onHaptic()
                    dismissDeleteAllConfirm()
                }
            })

            // Delete All Button (Danger Red)
            btnRow.addView(TextView(context).apply {
                text = "Delete All"
                textSize = 14f
                typeface = boldTypeface
                setTextColor(Color.WHITE)
                gravity = Gravity.CENTER
                isClickable = true
                isFocusable = true
                background = createRoundedButtonBg(
                    normalFill = Color.argb(235, 220, 38, 38),
                    pressedFill = Color.argb(255, 185, 28, 28),
                    cornerDp = 10f
                )
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 1f).apply {
                    marginStart = dp(6f)
                }
                setOnClickListener {
                    onHaptic()
                    val count = ClipboardHistoryStore.clearUnpinned(context)
                    dismissDeleteAllConfirm()
                    Toast.makeText(
                        context,
                        if (count > 0) "Deleted $count unpinned clips (pinned kept)" else "No unpinned clips to delete",
                        Toast.LENGTH_SHORT
                    ).show()
                    refreshContentOnly()
                    if (showSettings) refreshSettingsCard()
                }
            })

            card.addView(btnRow)
            addView(card)
        }
    }

    private fun showDeleteAllConfirmDialog() {
        val allItems = ClipboardHistoryStore.loadItems(context)
        val unpinnedCount = allItems.count { !it.isPinned }
        val pinnedCount = allItems.size - unpinnedCount
        if (unpinnedCount == 0) {
            Toast.makeText(
                context,
                if (pinnedCount > 0) "All clips are pinned (staying safe)" else "Clipboard is empty",
                Toast.LENGTH_SHORT
            ).show()
            return
        }
        confirmDeleteCountText.text = if (pinnedCount > 0) {
            "Delete $unpinnedCount unpinned clips? Your $pinnedCount pinned clips will stay safe."
        } else {
            "Are you sure? Delete all $unpinnedCount recent clips?"
        }
        confirmDeleteAllOverlay.visibility = View.VISIBLE
    }

    private fun dismissDeleteAllConfirm(): Boolean {
        if (::confirmDeleteAllOverlay.isInitialized && confirmDeleteAllOverlay.visibility == View.VISIBLE) {
            confirmDeleteAllOverlay.visibility = View.GONE
            return true
        }
        return false
    }

    private fun refreshModeVisibility() {
        listScroll.visibility = if (showSettings) View.GONE else View.VISIBLE
        settingsScroll.visibility = if (showSettings) View.VISIBLE else View.GONE
        settingsBtn.background = if (showSettings) {
            createCircleButtonBg(COLOR_CHIP_ACTIVE_BG, COLOR_CHIP_ACTIVE_BG, strokeColor = COLOR_TEXT_PRIMARY)
        } else {
            createCircleButtonBg(COLOR_HEADER_BTN, COLOR_HEADER_BTN_PRESSED)
        }
        settingsBtn.setImageDrawable(
            SettingsGearIconDrawable(
                if (showSettings) COLOR_CHIP_ACTIVE_TEXT else COLOR_TEXT_PRIMARY,
                dp(18f)
            )
        )
    }

    private fun refreshContentOnly() {
        listContainer.removeAllViews()
        val all = ClipboardHistoryStore.loadItems(context)
        val recent = all.filter { !it.isPinned }
        val pinned = all.filter { it.isPinned }

        if (all.isEmpty()) {
            listContainer.addView(TextView(context).apply {
                text = if (clipSettings.enabled) {
                    "Clipboard is empty.\nCopy any text anywhere and it will appear here."
                } else {
                    "Clipboard history is paused.\nTurn on the switch above to save copied texts."
                }
                textSize = 14f
                typeface = mediumTypeface
                setTextColor(COLOR_TEXT_SECONDARY)
                gravity = Gravity.CENTER
                setPadding(dp(16f), dp(42f), dp(16f), dp(42f))
            })
            return
        }

        val renderRecent = {
            if (recent.isNotEmpty()) {
                val maxTxt = clipSettings.maxCopies.limit?.let { "${recent.size}/$it" } ?: "${recent.size}"
                listContainer.addView(createSectionHeader("Recent ($maxTxt)"))
                renderClipCollection(recent)
                listContainer.addView(TextView(context).apply {
                    text = clipSettings.autoDelete.helperText()
                    textSize = 11f
                    typeface = Typeface.create("sans-serif", Typeface.ITALIC)
                    setTextColor(COLOR_TEXT_SECONDARY)
                    gravity = Gravity.CENTER
                    setPadding(dp(8f), dp(4f), dp(8f), dp(8f))
                })
            }
        }

        val renderPinned = {
            if (pinned.isNotEmpty()) {
                listContainer.addView(createSectionHeader("Pinned (${pinned.size})"))
                renderClipCollection(pinned)
            }
        }

        if (clipSettings.pinnedFirst) {
            renderPinned()
            renderRecent()
        } else {
            renderRecent()
            renderPinned()
        }
        listContainer.requestLayout()
    }

    private fun createSectionHeader(title: String): TextView {
        return TextView(context).apply {
            text = title
            textSize = 13f
            typeface = boldTypeface
            setTextColor(COLOR_TEXT_PRIMARY)
            setPadding(dp(4f), dp(4f), dp(4f), dp(6f))
        }
    }

    private fun renderClipCollection(items: List<ClipboardItem>) {
        if (!clipSettings.twoColumns) {
            for (item in items) {
                listContainer.addView(createClipCard(item, fixedTwoColHeight = false).apply {
                    layoutParams = LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.MATCH_PARENT,
                        LinearLayout.LayoutParams.WRAP_CONTENT
                    ).apply {
                        bottomMargin = dp(7f)
                    }
                })
            }
            return
        }

        var idx = 0
        val cardHeightPx = dp(90f)
        while (idx < items.size) {
            val row = LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                isBaselineAligned = false
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    cardHeightPx
                ).apply {
                    bottomMargin = dp(7f)
                }
            }
            val first = items[idx++]
            row.addView(createClipCard(first, fixedTwoColHeight = true).apply {
                layoutParams = LinearLayout.LayoutParams(0, cardHeightPx, 1f).apply {
                    marginEnd = dp(3.5f)
                }
            })
            if (idx < items.size) {
                val second = items[idx++]
                row.addView(createClipCard(second, fixedTwoColHeight = true).apply {
                    layoutParams = LinearLayout.LayoutParams(0, cardHeightPx, 1f).apply {
                        marginStart = dp(3.5f)
                    }
                })
            } else {
                row.addView(View(context).apply {
                    layoutParams = LinearLayout.LayoutParams(0, cardHeightPx, 1f).apply {
                        marginStart = dp(3.5f)
                    }
                })
            }
            listContainer.addView(row)
        }
    }

    private fun createClipCard(item: ClipboardItem, fixedTwoColHeight: Boolean): FrameLayout {
        val clipId = item.id
        val clipText = item.text
        val clipPinned = item.isPinned

        return FrameLayout(context).apply {
            isClickable = true
            isFocusable = true
            tag = clipId
            background = createRoundedButtonBg(
                normalFill = COLOR_CARD_BG,
                pressedFill = COLOR_CARD_PRESSED,
                strokeColor = if (clipPinned) Color.argb(145, 140, 190, 255) else COLOR_CARD_STROKE,
                cornerDp = 12f
            )
            if (!fixedTwoColHeight) {
                minimumHeight = dp(60f)
            }

            // Text area placed cleanly below the header row (pin button on unpinned, timestamp on all)
            addView(LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                layoutParams = LayoutParams(
                    LayoutParams.MATCH_PARENT,
                    if (fixedTwoColHeight) LayoutParams.MATCH_PARENT else LayoutParams.WRAP_CONTENT
                )
                setPadding(dp(10f), if (clipPinned) dp(26f) else dp(34f), dp(10f), dp(8f))

                addView(TextView(context).apply {
                    text = clipText
                    textSize = 13f
                    typeface = mediumTypeface
                    setTextColor(COLOR_TEXT_PRIMARY)
                    maxLines = if (fixedTwoColHeight) 2 else 3
                    ellipsize = TextUtils.TruncateAt.END
                    setLineSpacing(dpF(1.5f), 1f)
                })
            })

            // Show Pin button ONLY on unpinned items (pinned items can still be unpinned via long-press)
            if (!clipPinned) {
                addView(ImageButton(context).apply {
                    setImageDrawable(
                        PinIconDrawable(
                            color = COLOR_TEXT_SECONDARY,
                            sizePx = dp(14f),
                            filled = false
                        )
                    )
                    scaleType = ImageView.ScaleType.CENTER
                    contentDescription = "Pin clip"
                    background = createCircleButtonBg(
                        normalFill = Color.argb(52, 255, 255, 255),
                        pressedFill = COLOR_HEADER_BTN_PRESSED
                    )
                    layoutParams = LayoutParams(dp(28f), dp(28f), Gravity.TOP or Gravity.START).apply {
                        setMargins(dp(6f), dp(5f), 0, 0)
                    }
                    setOnClickListener {
                        onHaptic()
                        val nowPinned = ClipboardHistoryStore.togglePin(context, clipId)
                        refreshContentOnly()
                        if (nowPinned != null) {
                            Toast.makeText(
                                context,
                                if (nowPinned) "Pinned clip" else "Unpinned clip",
                                Toast.LENGTH_SHORT
                            ).show()
                        }
                    }
                })
            }

            // Subtle timestamp anchored top-right
            addView(TextView(context).apply {
                text = ClipboardHistoryStore.formatRelativeTime(item.timestampMs)
                textSize = 10f
                setTextColor(COLOR_TEXT_SECONDARY)
                layoutParams = LayoutParams(
                    LayoutParams.WRAP_CONTENT,
                    LayoutParams.WRAP_CONTENT,
                    Gravity.TOP or Gravity.END
                ).apply {
                    setMargins(0, dp(10f), dp(9f), 0)
                }
            })

            setOnClickListener {
                onHaptic()
                onPasteText(clipText)
            }
            setOnLongClickListener {
                onHaptic()
                showActionOverlay(item)
                true
            }
        }
    }

    private fun refreshSettingsCard() {
        settingsContainer.removeAllViews()
        val allItems = ClipboardHistoryStore.loadItems(context)
        val pinnedCount = allItems.count { it.isPinned }
        val recentCount = allItems.size - pinnedCount

        val card = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = dpF(16f)
                setColor(COLOR_SETTINGS_BG)
                setStroke(dp(1f).coerceAtLeast(1), COLOR_CARD_STROKE)
            }
            setPadding(dp(12f), dp(10f), dp(12f), dp(10f))
        }

        // Live status summary line
        val maxStr = clipSettings.maxCopies.limit?.toString() ?: "Unlimited"
        card.addView(TextView(context).apply {
            text = "Saved: $recentCount/$maxStr recent • $pinnedCount pinned • Auto-delete: ${clipSettings.autoDelete.label}"
            textSize = 11.5f
            typeface = mediumTypeface
            setTextColor(COLOR_CHIP_ACTIVE_BG)
            setPadding(dp(2f), 0, dp(2f), dp(8f))
        })

        // Section 1: Auto-delete after
        card.addView(createSettingsLabel("Auto-delete after"))
        card.addView(LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply {
                bottomMargin = dp(10f)
            }
            ClipboardAutoDelete.entries.forEach { opt ->
                addView(createPillChip(opt.label, clipSettings.autoDelete == opt) {
                    clipSettings = clipSettings.copy(autoDelete = opt)
                    ClipboardHistoryStore.saveSettings(context, clipSettings)
                    refreshSettingsCard()
                    refreshContentOnly()
                })
            }
        })

        // Section 2: Max saved copies
        card.addView(createSettingsLabel("Max saved copies"))
        card.addView(LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply {
                bottomMargin = dp(10f)
            }
            ClipboardMaxCopies.entries.forEach { opt ->
                addView(createPillChip(opt.label, clipSettings.maxCopies == opt) {
                    clipSettings = clipSettings.copy(maxCopies = opt)
                    ClipboardHistoryStore.saveSettings(context, clipSettings)
                    refreshSettingsCard()
                    refreshContentOnly()
                })
            }
        })

        // Section 3: Layout & order
        card.addView(createSettingsLabel("Layout & order"))
        card.addView(LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply {
                bottomMargin = dp(12f)
            }
            addView(createPillChip("Recent 1st", !clipSettings.pinnedFirst) {
                clipSettings = clipSettings.copy(pinnedFirst = false)
                ClipboardHistoryStore.saveSettings(context, clipSettings)
                refreshSettingsCard()
                refreshContentOnly()
            })
            addView(createPillChip("Pinned 1st", clipSettings.pinnedFirst) {
                clipSettings = clipSettings.copy(pinnedFirst = true)
                ClipboardHistoryStore.saveSettings(context, clipSettings)
                refreshSettingsCard()
                refreshContentOnly()
            })
            addView(createPillChip("List", !clipSettings.twoColumns) {
                clipSettings = clipSettings.copy(twoColumns = false)
                ClipboardHistoryStore.saveSettings(context, clipSettings)
                refreshSettingsCard()
                refreshContentOnly()
            })
            addView(createPillChip("2 columns", clipSettings.twoColumns) {
                clipSettings = clipSettings.copy(twoColumns = true)
                ClipboardHistoryStore.saveSettings(context, clipSettings)
                refreshSettingsCard()
                refreshContentOnly()
            })
        })

        // Bottom row: Full-screen Manage / Import-Export + Done
        card.addView(LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            addView(TextView(context).apply {
                text = "Import / Export & Manage ›"
                textSize = 12.5f
                typeface = boldTypeface
                setTextColor(COLOR_CHIP_ACTIVE_BG)
                gravity = Gravity.CENTER
                isClickable = true
                isFocusable = true
                setPadding(dp(12f), dp(8f), dp(12f), dp(8f))
                background = createRoundedButtonBg(
                    normalFill = Color.argb(65, 184, 214, 255),
                    pressedFill = Color.argb(110, 184, 214, 255),
                    cornerDp = 999f
                )
                setOnClickListener {
                    onHaptic()
                    onOpenManage()
                }
            })
            addView(View(context).apply {
                layoutParams = LinearLayout.LayoutParams(0, 1, 1f)
            })
            addView(TextView(context).apply {
                text = "Done"
                textSize = 13.5f
                typeface = boldTypeface
                setTextColor(COLOR_CHIP_ACTIVE_TEXT)
                gravity = Gravity.CENTER
                isClickable = true
                isFocusable = true
                setPadding(dp(20f), dp(8f), dp(20f), dp(8f))
                background = createRoundedButtonBg(COLOR_CHIP_ACTIVE_BG, COLOR_CHIP_ACTIVE_PRESSED, cornerDp = 999f)
                setOnClickListener {
                    onHaptic()
                    showSettings = false
                    refreshModeVisibility()
                }
            })
        })

        settingsContainer.addView(card)
    }

    private fun createSettingsLabel(label: String): TextView = TextView(context).apply {
        text = label
        textSize = 12.5f
        typeface = boldTypeface
        setTextColor(COLOR_TEXT_SECONDARY)
        setPadding(dp(2f), 0, 0, dp(5f))
    }

    private fun createPillChip(
        label: String,
        selected: Boolean,
        onClick: () -> Unit
    ): TextView {
        return TextView(context).apply {
            text = label
            textSize = 11.5f
            typeface = boldTypeface
            setTextColor(if (selected) COLOR_CHIP_ACTIVE_TEXT else COLOR_TEXT_PRIMARY)
            gravity = Gravity.CENTER
            isClickable = true
            isFocusable = true
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
            setPadding(dp(6f), dp(8f), dp(6f), dp(8f))
            background = createRoundedButtonBg(
                normalFill = if (selected) COLOR_CHIP_ACTIVE_BG else COLOR_CHIP_IDLE_BG,
                pressedFill = if (selected) COLOR_CHIP_ACTIVE_PRESSED else COLOR_CARD_PRESSED,
                cornerDp = 999f
            )
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                setMargins(dp(2f), 0, dp(2f), 0)
            }
            setOnClickListener {
                onHaptic()
                onClick()
            }
        }
    }

    private fun createCircleButtonBg(
        normalFill: Int,
        pressedFill: Int,
        strokeColor: Int = 0
    ): StateListDrawable {
        val strokePx = if (strokeColor != 0) dp(1f).coerceAtLeast(1) else 0
        val pressed = GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            setColor(pressedFill)
            if (strokePx > 0) setStroke(strokePx, strokeColor)
        }
        val normal = GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            setColor(normalFill)
            if (strokePx > 0) setStroke(strokePx, strokeColor)
        }
        return StateListDrawable().apply {
            addState(intArrayOf(android.R.attr.state_pressed), pressed)
            addState(StateSet.WILD_CARD, normal)
        }
    }

    private fun createRoundedButtonBg(
        normalFill: Int,
        pressedFill: Int,
        strokeColor: Int = 0,
        cornerDp: Float = 12f
    ): StateListDrawable {
        val radius = dpF(cornerDp)
        val strokePx = if (strokeColor != 0) dp(1f).coerceAtLeast(1) else 0
        val pressed = GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = radius
            setColor(pressedFill)
            if (strokePx > 0) setStroke(strokePx, strokeColor)
        }
        val normal = GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = radius
            setColor(normalFill)
            if (strokePx > 0) setStroke(strokePx, strokeColor)
        }
        return StateListDrawable().apply {
            addState(intArrayOf(android.R.attr.state_pressed), pressed)
            addState(StateSet.WILD_CARD, normal)
        }
    }

    private fun dp(value: Float): Int = KeyboardDrawableFactory.dpToPx(context, value)
    private fun dpF(value: Float): Float = KeyboardDrawableFactory.dpToPxF(context, value)

    private companion object {
        val COLOR_HEADER_BTN = Color.argb(215, 42, 47, 56)
        val COLOR_HEADER_BTN_PRESSED = Color.argb(245, 70, 78, 92)
        val COLOR_CARD_BG = Color.argb(232, 30, 34, 42)
        val COLOR_CARD_PRESSED = Color.argb(248, 52, 60, 74)
        val COLOR_CARD_STROKE = Color.argb(80, 148, 160, 178)
        val COLOR_SETTINGS_BG = Color.argb(242, 27, 32, 40)
        val COLOR_OVERLAY_SURFACE = Color.argb(248, 42, 47, 56)

        val COLOR_CHIP_ACTIVE_BG = Color.rgb(184, 214, 255)
        val COLOR_CHIP_ACTIVE_PRESSED = Color.rgb(156, 194, 245)
        val COLOR_CHIP_ACTIVE_TEXT = Color.rgb(20, 28, 44)
        val COLOR_CHIP_IDLE_BG = Color.argb(220, 44, 50, 62)

        val COLOR_TEXT_PRIMARY = Color.rgb(244, 246, 250)
        val COLOR_TEXT_SECONDARY = Color.argb(185, 176, 186, 202)
        val COLOR_DELETE_RED = Color.rgb(248, 126, 130)
    }
}
