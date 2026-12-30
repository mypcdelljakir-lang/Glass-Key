package com.example.keyboard

import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.StateListDrawable
import android.os.Handler
import android.os.Looper
import android.util.StateSet
import android.util.TypedValue
import android.view.Gravity
import android.view.MotionEvent
import android.view.VelocityTracker
import android.view.View
import android.view.ViewConfiguration
import android.view.animation.DecelerateInterpolator
import android.widget.FrameLayout
import android.widget.ImageButton
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import org.json.JSONArray
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Ultra-fast, smooth pure-Kotlin Emoji Panel:
 * - Instant load: each category page renders all emojis in ONE lightweight Canvas View
 *   (9 Views total instead of ~1,000 TextViews + StateListDrawables).
 * - Strict category isolation: non-active category pages remain View.GONE at rest so
 *   emojis from another tab never bleed or appear on the active screen.
 * - Effortless short-swipe & velocity switching between categories.
 * - Top 9 monochrome category icons (Recent + 8 full categories) synced with active page.
 * - Persistent Recent emojis stored in SharedPreferences.
 */
class EmojiPanelView(
    context: Context,
    private val onHaptic: () -> Unit,
    private val onBackToQwerty: () -> Unit,
    private val listenerProvider: () -> GlassKeyboardListener?
) : LinearLayout(context) {

    private val boldTypeface: Typeface = Typeface.create("sans-serif", Typeface.BOLD)
    private val tabIcons = mutableListOf<EmojiCategoryIconDrawable>()
    private val tabButtons = mutableListOf<ImageButton>()
    private val categoryPageViews = mutableListOf<EmojiPageGridView>()
    private val categoryScrollViews = mutableListOf<ScrollView>()
    private lateinit var pager: ClippedSwipeEmojiPager

    private var activeTabIndex: Int = 1 // Default to Smileys & People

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
        clipChildren = true
        clipToPadding = true
        layoutParams = LayoutParams(LayoutParams.MATCH_PARENT, dp(276f))
        buildShell()
    }

    override fun onDetachedFromWindow() {
        stopBackspaceRepeat()
        mainHandler.removeCallbacksAndMessages(null)
        super.onDetachedFromWindow()
    }

    fun onPanelShown() {
        refreshRecentsPage()
        pager.setCurrentPageImmediate(activeTabIndex)
        syncTabIcons(activeTabIndex)
    }

    private fun buildShell() {
        // 1. Top Monochrome Category Icon Strip (Recent + 8 categories)
        val tabBar = LinearLayout(context).apply {
            orientation = HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutParams = LayoutParams(LayoutParams.MATCH_PARENT, dp(42f))
            setPadding(dp(4f), 0, dp(4f), 0)
        }

        val iconTypes = listOf(
            EmojiCategoryIconType.RECENT,
            EmojiCategoryIconType.SMILEYS,
            EmojiCategoryIconType.NATURE,
            EmojiCategoryIconType.FOOD,
            EmojiCategoryIconType.ACTIVITIES,
            EmojiCategoryIconType.TRAVEL,
            EmojiCategoryIconType.OBJECTS,
            EmojiCategoryIconType.SYMBOLS,
            EmojiCategoryIconType.FLAGS
        )

        iconTypes.forEachIndexed { index, type ->
            val iconDrawable = EmojiCategoryIconDrawable(
                initialColor = if (index == activeTabIndex) COLOR_TAB_ACTIVE else COLOR_TAB_IDLE,
                sizePx = dp(22f),
                type = type
            )
            tabIcons.add(iconDrawable)
            val btn = ImageButton(context).apply {
                setImageDrawable(iconDrawable)
                scaleType = ImageView.ScaleType.CENTER
                contentDescription = if (index == 0) "Recent emojis" else {
                    KeyboardLayoutDefinitions.EMOJI_CATEGORIES.getOrNull(index - 1)?.label ?: "Emojis"
                }
                background = createPillPressedBg(cornerDp = 10f)
                layoutParams = LayoutParams(0, LayoutParams.MATCH_PARENT, 1f)
                setOnClickListener {
                    onHaptic()
                    snapToPage(index)
                }
            }
            tabButtons.add(btn)
            tabBar.addView(btn)
        }
        addView(tabBar)

        // 2. Clipped, isolated horizontal swipe pager with effortless tab switching
        pager = ClippedSwipeEmojiPager(
            context = context,
            initialPage = activeTabIndex,
            onPageChanged = { idx ->
                activeTabIndex = idx
                syncTabIcons(idx)
                if (idx == 0) {
                    refreshRecentsPage()
                }
            }
        ).apply {
            layoutParams = LayoutParams(LayoutParams.MATCH_PARENT, 0, 1f)
        }

        // Page 0: Recent emojis (persisted)
        addCategoryPage(
            emojis = loadRecentEmojis(context),
            emptyHint = "Recently used emojis appear here.\nSwipe left to browse all categories."
        )

        // Pages 1..8: Full emoji categories
        KeyboardLayoutDefinitions.EMOJI_CATEGORIES.forEach { category ->
            addCategoryPage(
                emojis = category.emojis,
                emptyHint = ""
            )
        }

        pager.setCurrentPageImmediate(activeTabIndex)
        addView(pager)

        // 3. Bottom Bar: [ABC]    (active smiley)    [⌫]
        addView(LinearLayout(context).apply {
            orientation = HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutParams = LayoutParams(LayoutParams.MATCH_PARENT, dp(44f))
            setPadding(dp(8f), dp(2f), dp(8f), dp(2f))

            addView(TextView(context).apply {
                text = "ABC"
                textSize = 16.5f
                typeface = boldTypeface
                setTextColor(COLOR_TAB_ACTIVE)
                gravity = Gravity.CENTER
                isClickable = true
                isFocusable = true
                contentDescription = "Back to keyboard"
                background = createPillPressedBg(cornerDp = 12f)
                setPadding(dp(16f), 0, dp(16f), 0)
                layoutParams = LayoutParams(LayoutParams.WRAP_CONTENT, dp(40f))
                setOnClickListener {
                    onHaptic()
                    stopBackspaceRepeat()
                    onBackToQwerty()
                }
            })

            addView(View(context).apply {
                layoutParams = LayoutParams(0, 1, 1f)
            })

            addView(ImageView(context).apply {
                setImageDrawable(EmojiSmileyIconDrawable(COLOR_TAB_ACTIVE, dp(24f)))
                scaleType = ImageView.ScaleType.CENTER
                layoutParams = LayoutParams(dp(40f), dp(40f))
            })

            addView(View(context).apply {
                layoutParams = LayoutParams(0, 1, 1f)
            })

            addView(createBackspaceButton())
        })

        syncTabIcons(activeTabIndex)
    }

    private fun addCategoryPage(
        emojis: List<String>,
        emptyHint: String
    ) {
        val scroll = ScrollView(context).apply {
            isVerticalScrollBarEnabled = false
            isFillViewport = true
            layoutParams = FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT
            )
        }
        val pageView = EmojiPageGridView(
            context = context,
            initialEmojis = emojis,
            emptyMessage = emptyHint,
            onEmojiPicked = { emoji ->
                onHaptic()
                recordRecentEmoji(context, emoji)
                listenerProvider()?.onTextInput(emoji)
            }
        ).apply {
            layoutParams = FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.WRAP_CONTENT
            )
        }
        categoryScrollViews.add(scroll)
        categoryPageViews.add(pageView)
        scroll.addView(pageView)
        pager.addPage(scroll)
    }

    private fun refreshRecentsPage() {
        val recentView = categoryPageViews.firstOrNull() ?: return
        recentView.setEmojis(loadRecentEmojis(context))
    }

    private fun snapToPage(index: Int) {
        val clamped = index.coerceIn(0, tabIcons.lastIndex)
        if (clamped == 0) {
            refreshRecentsPage()
        }
        activeTabIndex = clamped
        syncTabIcons(clamped)
        pager.animateToPage(clamped)
    }

    private fun syncTabIcons(index: Int) {
        val clamped = index.coerceIn(0, tabIcons.lastIndex)
        tabIcons.forEachIndexed { i, icon ->
            icon.iconColor = if (i == clamped) COLOR_TAB_ACTIVE else COLOR_TAB_IDLE
        }
    }

    @SuppressLint("ClickableViewAccessibility")
    private fun createBackspaceButton(): ImageButton {
        return ImageButton(context).apply {
            setImageDrawable(BackspaceIconDrawable(COLOR_TAB_ACTIVE, dp(24f)))
            scaleType = ImageView.ScaleType.CENTER
            contentDescription = "Backspace"
            isClickable = true
            isFocusable = true
            background = createPillPressedBg(cornerDp = 12f)
            layoutParams = LayoutParams(dp(56f), dp(42f))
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

    private fun startBackspaceRepeat() {
        stopBackspaceRepeat()
        isBackspaceRepeating = true
        mainHandler.postDelayed(backspaceRepeatRunnable, BACKSPACE_INITIAL_DELAY_MS)
    }

    private fun stopBackspaceRepeat() {
        isBackspaceRepeating = false
        mainHandler.removeCallbacks(backspaceRepeatRunnable)
    }

    private fun createPillPressedBg(cornerDp: Float): StateListDrawable {
        val r = KeyboardDrawableFactory.dpToPxF(context, cornerDp)
        val pressed = GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = r
            setColor(COLOR_TAB_PRESSED)
        }
        val normal = ColorDrawable(Color.TRANSPARENT)
        return StateListDrawable().apply {
            addState(intArrayOf(android.R.attr.state_pressed), pressed)
            addState(StateSet.WILD_CARD, normal)
        }
    }

    private fun dp(value: Float): Int = KeyboardDrawableFactory.dpToPx(context, value)

    private companion object {
        const val PREFS_NAME = "glasskey_emoji_prefs"
        const val KEY_RECENT = "recent_emojis_json"
        const val MAX_RECENT = 40
        const val BACKSPACE_INITIAL_DELAY_MS = 380L
        const val BACKSPACE_REPEAT_INTERVAL_MS = 55L

        val COLOR_TAB_ACTIVE = Color.rgb(244, 246, 250)
        val COLOR_TAB_IDLE = Color.argb(150, 165, 174, 188)
        val COLOR_TAB_PRESSED = Color.argb(75, 255, 255, 255)

        fun loadRecentEmojis(context: Context): List<String> {
            val raw = context.applicationContext
                .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .getString(KEY_RECENT, null) ?: return emptyList()
            return try {
                val arr = JSONArray(raw)
                buildList {
                    for (i in 0 until arr.length()) {
                        val s = arr.optString(i, "")
                        if (s.isNotEmpty()) add(s)
                    }
                }
            } catch (_: Exception) {
                emptyList()
            }
        }

        fun recordRecentEmoji(context: Context, emoji: String) {
            val list = loadRecentEmojis(context).toMutableList()
            list.remove(emoji)
            list.add(0, emoji)
            val trimmed = list.take(MAX_RECENT)
            val arr = JSONArray()
            trimmed.forEach { arr.put(it) }
            context.applicationContext
                .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .edit()
                .putString(KEY_RECENT, arr.toString())
                .apply()
        }
    }
}

/**
 * Strictly clipped category pager:
 * - Only the active category page is View.VISIBLE at rest (all others are View.GONE),
 *   so emojis from adjacent categories never appear inside the wrong tab.
 * - Light, responsive horizontal swipes (just ~32dp drag or gentle flick) smoothly
 *   slide between categories while keeping vertical scrolling intact.
 */
private class ClippedSwipeEmojiPager(
    context: Context,
    initialPage: Int,
    private val onPageChanged: (Int) -> Unit
) : FrameLayout(context) {

    private val pages = mutableListOf<View>()
    private var currentPage: Int = initialPage
    private var neighborPage: Int? = null
    private var isDragging = false
    private var downX = 0f
    private var downY = 0f
    private var dragStartX = 0f
    private var velocityTracker: VelocityTracker? = null

    private val touchSlop = ViewConfiguration.get(context).scaledTouchSlop
    private val swipeTriggerPx = TypedValue.applyDimension(
        TypedValue.COMPLEX_UNIT_DIP, 32f, resources.displayMetrics
    )
    private val minFlingVelocityPx = TypedValue.applyDimension(
        TypedValue.COMPLEX_UNIT_DIP, 180f, resources.displayMetrics
    )
    private val minFlingDragPx = TypedValue.applyDimension(
        TypedValue.COMPLEX_UNIT_DIP, 10f, resources.displayMetrics
    )
    private val slideInterpolator = DecelerateInterpolator()

    init {
        clipChildren = true
        clipToPadding = true
    }

    fun addPage(page: View) {
        page.visibility = View.GONE
        page.translationX = 0f
        pages.add(page)
        addView(page)
    }

    fun setCurrentPageImmediate(index: Int) {
        if (pages.isEmpty()) return
        cancelAllAnimations()
        currentPage = index.coerceIn(0, pages.lastIndex)
        neighborPage = null
        pages.forEachIndexed { i, v ->
            v.animate().cancel()
            v.translationX = 0f
            v.visibility = if (i == currentPage) View.VISIBLE else View.GONE
        }
    }

    fun animateToPage(targetIndex: Int) {
        if (pages.isEmpty()) return
        val target = targetIndex.coerceIn(0, pages.lastIndex)
        if (target == currentPage && neighborPage == null) {
            setCurrentPageImmediate(target)
            return
        }
        val w = width.coerceAtLeast(1).toFloat()
        if (width <= 0) {
            setCurrentPageImmediate(target)
            return
        }
        cancelAllAnimations()
        val oldPage = currentPage
        val dir = if (target > oldPage) 1 else -1

        pages.forEachIndexed { i, v ->
            if (i != oldPage && i != target) {
                v.visibility = View.GONE
                v.translationX = 0f
            }
        }
        val oldView = pages[oldPage].apply {
            visibility = View.VISIBLE
            translationX = 0f
        }
        val targetView = pages[target].apply {
            visibility = View.VISIBLE
            translationX = dir * w
        }

        currentPage = target
        neighborPage = null
        oldView.animate()
            .translationX(-dir * w)
            .setDuration(SLIDE_DURATION_MS)
            .setInterpolator(slideInterpolator)
            .start()
        targetView.animate()
            .translationX(0f)
            .setDuration(SLIDE_DURATION_MS)
            .setInterpolator(slideInterpolator)
            .setListener(object : AnimatorListenerAdapter() {
                override fun onAnimationEnd(animation: Animator) {
                    finalizePageVisibility()
                }
            })
            .start()
    }

    override fun onInterceptTouchEvent(ev: MotionEvent): Boolean {
        if (pages.size <= 1) return false
        when (ev.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                downX = ev.x
                downY = ev.y
                dragStartX = ev.x
                isDragging = false
                recycleVelocityTracker()
                velocityTracker = VelocityTracker.obtain().apply { addMovement(ev) }
            }
            MotionEvent.ACTION_MOVE -> {
                velocityTracker?.addMovement(ev)
                val dx = ev.x - downX
                val dy = ev.y - downY
                if (abs(dx) > touchSlop && abs(dx) > abs(dy) * 1.05f) {
                    isDragging = true
                    dragStartX = ev.x
                    cancelAllAnimations()
                    parent?.requestDisallowInterceptTouchEvent(true)
                    return true
                }
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                isDragging = false
                recycleVelocityTracker()
            }
        }
        return false
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(ev: MotionEvent): Boolean {
        if (pages.isEmpty()) return false
        velocityTracker?.addMovement(ev)
        val w = width.coerceAtLeast(1).toFloat()

        when (ev.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                downX = ev.x
                downY = ev.y
                dragStartX = ev.x
                return true
            }
            MotionEvent.ACTION_MOVE -> {
                val rawDx = ev.x - dragStartX
                val desiredNeighbor = when {
                    rawDx < 0f && currentPage < pages.lastIndex -> currentPage + 1
                    rawDx > 0f && currentPage > 0 -> currentPage - 1
                    else -> null
                }

                if (neighborPage != desiredNeighbor) {
                    neighborPage?.let { prevN ->
                        if (prevN in pages.indices && prevN != currentPage) {
                            pages[prevN].visibility = View.GONE
                            pages[prevN].translationX = 0f
                        }
                    }
                    neighborPage = desiredNeighbor
                }

                val curView = pages[currentPage]
                if (desiredNeighbor != null) {
                    val nbView = pages[desiredNeighbor]
                    if (nbView.visibility != View.VISIBLE) nbView.visibility = View.VISIBLE
                    val clampedDx = rawDx.coerceIn(-w, w)
                    curView.translationX = clampedDx
                    nbView.translationX = clampedDx + if (rawDx < 0f) w else -w
                } else {
                    curView.translationX = (rawDx * 0.2f).coerceIn(-dpF(36f), dpF(36f))
                }
                return true
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                val tracker = velocityTracker
                var vx = 0f
                if (tracker != null) {
                    tracker.computeCurrentVelocity(1000)
                    vx = tracker.xVelocity
                }
                recycleVelocityTracker()
                isDragging = false
                parent?.requestDisallowInterceptTouchEvent(false)

                val dx = ev.x - dragStartX
                val goNext = ev.actionMasked != MotionEvent.ACTION_CANCEL &&
                    currentPage < pages.lastIndex &&
                    (dx <= -swipeTriggerPx || (vx <= -minFlingVelocityPx && dx < -minFlingDragPx))
                val goPrev = ev.actionMasked != MotionEvent.ACTION_CANCEL &&
                    currentPage > 0 &&
                    (dx >= swipeTriggerPx || (vx >= minFlingVelocityPx && dx > minFlingDragPx))

                val target = when {
                    goNext -> currentPage + 1
                    goPrev -> currentPage - 1
                    else -> currentPage
                }

                completeDragAnimation(target, w)
                return true
            }
        }
        return super.onTouchEvent(ev)
    }

    private fun completeDragAnimation(target: Int, w: Float) {
        val oldPage = currentPage
        val curView = pages[oldPage]
        val nbIndex = neighborPage
        val nbView = if (nbIndex != null && nbIndex in pages.indices) pages[nbIndex] else null

        if (target == oldPage) {
            curView.animate()
                .translationX(0f)
                .setDuration(SNAP_BACK_MS)
                .setInterpolator(slideInterpolator)
                .setListener(object : AnimatorListenerAdapter() {
                    override fun onAnimationEnd(animation: Animator) {
                        finalizePageVisibility()
                    }
                })
                .start()
            if (nbView != null && nbIndex != null) {
                val restX = if (nbIndex > oldPage) w else -w
                nbView.animate()
                    .translationX(restX)
                    .setDuration(SNAP_BACK_MS)
                    .setInterpolator(slideInterpolator)
                    .start()
            }
        } else {
            val dir = if (target > oldPage) 1 else -1
            val targetView = pages[target]
            if (targetView.visibility != View.VISIBLE) {
                targetView.visibility = View.VISIBLE
                targetView.translationX = curView.translationX + dir * w
            }
            currentPage = target
            neighborPage = null
            onPageChanged(target)

            curView.animate()
                .translationX(-dir * w)
                .setDuration(SLIDE_DURATION_MS)
                .setInterpolator(slideInterpolator)
                .start()
            targetView.animate()
                .translationX(0f)
                .setDuration(SLIDE_DURATION_MS)
                .setInterpolator(slideInterpolator)
                .setListener(object : AnimatorListenerAdapter() {
                    override fun onAnimationEnd(animation: Animator) {
                        finalizePageVisibility()
                    }
                })
                .start()
        }
    }

    private fun finalizePageVisibility() {
        neighborPage = null
        pages.forEachIndexed { i, v ->
            v.animate().setListener(null)
            if (i == currentPage) {
                v.visibility = View.VISIBLE
                v.translationX = 0f
            } else {
                v.visibility = View.GONE
                v.translationX = 0f
            }
        }
    }

    private fun cancelAllAnimations() {
        pages.forEach { v ->
            v.animate().setListener(null)
            v.animate().cancel()
        }
    }

    private fun recycleVelocityTracker() {
        velocityTracker?.recycle()
        velocityTracker = null
    }

    private fun dpF(dp: Float): Float = KeyboardDrawableFactory.dpToPxF(context, dp)

    private companion object {
        const val SLIDE_DURATION_MS = 145L
        const val SNAP_BACK_MS = 115L
    }
}

/**
 * Single lightweight View drawing an entire emoji category grid directly on Canvas.
 * Instant load time (0ms) and smooth 60/120fps scrolling even with 150+ emojis per page.
 */
private class EmojiPageGridView(
    context: Context,
    initialEmojis: List<String>,
    private val emptyMessage: String,
    private val onEmojiPicked: (String) -> Unit
) : View(context) {

    private var emojis: List<String> = initialEmojis
    private var pressedIndex: Int = -1
    private var downX: Float = 0f
    private var downY: Float = 0f
    private val touchSlop = ViewConfiguration.get(context).scaledTouchSlop

    private val cols = 10
    private val rowHeightPx = TypedValue.applyDimension(
        TypedValue.COMPLEX_UNIT_DIP, 32f, resources.displayMetrics
    ).roundToInt()
    private val sidePadPx = TypedValue.applyDimension(
        TypedValue.COMPLEX_UNIT_DIP, 2f, resources.displayMetrics
    )
    private val topPadPx = TypedValue.applyDimension(
        TypedValue.COMPLEX_UNIT_DIP, 2f, resources.displayMetrics
    )
    private val highlightRect = RectF()
    private val highlightRadius = TypedValue.applyDimension(
        TypedValue.COMPLEX_UNIT_DIP, 6f, resources.displayMetrics
    )

    private val emojiPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.CENTER
        textSize = TypedValue.applyDimension(
            TypedValue.COMPLEX_UNIT_SP, 22f, resources.displayMetrics
        )
    }

    private val emptyPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.CENTER
        color = Color.argb(170, 176, 186, 202)
        textSize = TypedValue.applyDimension(
            TypedValue.COMPLEX_UNIT_SP, 13.5f, resources.displayMetrics
        )
    }

    private val pressedPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.argb(75, 255, 255, 255)
        style = Paint.Style.FILL
    }

    fun setEmojis(newList: List<String>) {
        if (emojis != newList) {
            emojis = newList
            pressedIndex = -1
            requestLayout()
            invalidate()
        }
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val w = MeasureSpec.getSize(widthMeasureSpec)
        val rows = if (emojis.isEmpty()) 6 else ceil(emojis.size.toFloat() / cols).toInt()
        val h = (topPadPx * 2 + rows * rowHeightPx).roundToInt().coerceAtLeast(rowHeightPx * 6)
        setMeasuredDimension(w, h)
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        if (emojis.isEmpty()) {
            if (emptyMessage.isNotEmpty()) {
                val lines = emptyMessage.split("\n")
                val cx = width / 2f
                val startY = height / 2f - (lines.size - 1) * 20f
                lines.forEachIndexed { idx, line ->
                    canvas.drawText(line, cx, startY + idx * 42f, emptyPaint)
                }
            }
            return
        }

        val usableW = (width - sidePadPx * 2).coerceAtLeast(1f)
        val cellW = usableW / cols
        val fm = emojiPaint.fontMetrics
        val textCenterOffset = -(fm.ascent + fm.descent) / 2f

        for (i in emojis.indices) {
            val row = i / cols
            val col = i % cols
            val left = sidePadPx + col * cellW
            val top = topPadPx + row * rowHeightPx
            if (i == pressedIndex) {
                highlightRect.set(left + 2f, top + 1.5f, left + cellW - 2f, top + rowHeightPx - 1.5f)
                canvas.drawRoundRect(highlightRect, highlightRadius, highlightRadius, pressedPaint)
            }
            val cx = left + cellW / 2f
            val cy = top + rowHeightPx / 2f + textCenterOffset
            canvas.drawText(emojis[i], cx, cy, emojiPaint)
        }
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (emojis.isEmpty()) return false
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                downX = event.x
                downY = event.y
                pressedIndex = indexAt(event.x, event.y)
                invalidate()
                return true
            }
            MotionEvent.ACTION_MOVE -> {
                if (abs(event.x - downX) > touchSlop || abs(event.y - downY) > touchSlop) {
                    if (pressedIndex != -1) {
                        pressedIndex = -1
                        invalidate()
                    }
                }
                return true
            }
            MotionEvent.ACTION_UP -> {
                val picked = if (pressedIndex in emojis.indices) emojis[pressedIndex] else null
                pressedIndex = -1
                invalidate()
                if (picked != null) {
                    onEmojiPicked(picked)
                    performClick()
                }
                return true
            }
            MotionEvent.ACTION_CANCEL -> {
                pressedIndex = -1
                invalidate()
                return true
            }
        }
        return super.onTouchEvent(event)
    }

    private fun indexAt(x: Float, y: Float): Int {
        val usableW = (width - sidePadPx * 2).coerceAtLeast(1f)
        val col = ((x - sidePadPx) / (usableW / cols)).toInt()
        val row = ((y - topPadPx) / rowHeightPx).toInt()
        if (col !in 0 until cols || row < 0) return -1
        val idx = row * cols + col
        return if (idx in emojis.indices) idx else -1
    }
}

private enum class EmojiCategoryIconType {
    RECENT, SMILEYS, NATURE, FOOD, ACTIVITIES, TRAVEL, OBJECTS, SYMBOLS, FLAGS
}

/**
 * Crisp monochrome vector icons for the top Emoji category bar.
 */
private class EmojiCategoryIconDrawable(
    initialColor: Int,
    private val sizePx: Int,
    private val type: EmojiCategoryIconType
) : Drawable() {

    var iconColor: Int = initialColor
        set(value) {
            if (field != value) {
                field = value
                strokePaint.color = value
                fillPaint.color = value
                invalidateSelf()
            }
        }

    private val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = initialColor
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }
    private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = initialColor
        style = Paint.Style.FILL
    }
    private val path = Path()

    override fun getIntrinsicWidth(): Int = sizePx
    override fun getIntrinsicHeight(): Int = sizePx

    override fun draw(canvas: Canvas) {
        val b = bounds
        val size = min(b.width(), b.height()).toFloat()
        if (size <= 0f) return
        val cx = b.exactCenterX()
        val cy = b.exactCenterY()
        val u = size / 24f
        strokePaint.strokeWidth = (1.7f * u).coerceAtLeast(1.7f)

        when (type) {
            EmojiCategoryIconType.RECENT -> {
                canvas.drawCircle(cx, cy, 8.0f * u, strokePaint)
                canvas.drawLine(cx, cy - 4.4f * u, cx, cy, strokePaint)
                canvas.drawLine(cx, cy, cx + 3.8f * u, cy + 2.2f * u, strokePaint)
            }
            EmojiCategoryIconType.SMILEYS -> {
                canvas.drawCircle(cx, cy, 8.0f * u, fillPaint)
                val eyeCut = Paint(fillPaint).apply { color = Color.rgb(22, 26, 34) }
                canvas.drawCircle(cx - 2.8f * u, cy - 1.8f * u, 1.3f * u, eyeCut)
                canvas.drawCircle(cx + 2.8f * u, cy - 1.8f * u, 1.3f * u, eyeCut)
                val mouth = RectF(cx - 4.4f * u, cy - 2.6f * u, cx + 4.4f * u, cy + 4.8f * u)
                val mouthPaint = Paint(strokePaint).apply { color = Color.rgb(22, 26, 34); strokeWidth = 1.8f * u }
                canvas.drawArc(mouth, 18f, 144f, false, mouthPaint)
            }
            EmojiCategoryIconType.NATURE -> {
                for (i in 0 until 6) {
                    val ang = Math.toRadians(i * 60.0)
                    val px = cx + (Math.cos(ang) * 4.4f * u).toFloat()
                    val py = cy + (Math.sin(ang) * 4.4f * u).toFloat()
                    canvas.drawCircle(px, py, 2.5f * u, strokePaint)
                }
                canvas.drawCircle(cx, cy, 2.0f * u, fillPaint)
            }
            EmojiCategoryIconType.FOOD -> {
                val base = RectF(cx - 7.0f * u, cy + 0.5f * u, cx + 7.0f * u, cy + 7.5f * u)
                canvas.drawRoundRect(base, 1.4f * u, 1.4f * u, strokePaint)
                val top = RectF(cx - 5.2f * u, cy - 3.6f * u, cx + 5.2f * u, cy + 0.5f * u)
                canvas.drawRect(top, strokePaint)
                canvas.drawLine(cx, cy - 7.5f * u, cx, cy - 3.6f * u, strokePaint)
            }
            EmojiCategoryIconType.ACTIVITIES -> {
                canvas.drawCircle(cx, cy, 7.8f * u, strokePaint)
                canvas.drawLine(cx - 7.8f * u, cy, cx + 7.8f * u, cy, strokePaint)
                canvas.drawLine(cx, cy - 7.8f * u, cx, cy + 7.8f * u, strokePaint)
            }
            EmojiCategoryIconType.TRAVEL -> {
                val body = RectF(cx - 7.8f * u, cy - 0.8f * u, cx + 7.8f * u, cy + 5.2f * u)
                canvas.drawRoundRect(body, 2.0f * u, 2.0f * u, strokePaint)
                path.reset()
                path.moveTo(cx - 5.2f * u, cy - 0.8f * u)
                path.lineTo(cx - 3.2f * u, cy - 5.4f * u)
                path.lineTo(cx + 3.2f * u, cy - 5.4f * u)
                path.lineTo(cx + 5.2f * u, cy - 0.8f * u)
                canvas.drawPath(path, strokePaint)
                canvas.drawCircle(cx - 4.4f * u, cy + 5.8f * u, 1.6f * u, fillPaint)
                canvas.drawCircle(cx + 4.4f * u, cy + 5.8f * u, 1.6f * u, fillPaint)
            }
            EmojiCategoryIconType.OBJECTS -> {
                path.reset()
                path.moveTo(cx - 7.4f * u, cy + 5.6f * u)
                path.lineTo(cx - 7.4f * u, cy - 3.2f * u)
                path.lineTo(cx - 3.0f * u, cy + 0.8f * u)
                path.lineTo(cx, cy - 5.6f * u)
                path.lineTo(cx + 3.0f * u, cy + 0.8f * u)
                path.lineTo(cx + 7.4f * u, cy - 3.2f * u)
                path.lineTo(cx + 7.4f * u, cy + 5.6f * u)
                path.close()
                canvas.drawPath(path, strokePaint)
            }
            EmojiCategoryIconType.SYMBOLS -> {
                path.reset()
                path.moveTo(cx, cy - 7.2f * u)
                path.lineTo(cx + 7.4f * u, cy + 6.2f * u)
                path.lineTo(cx - 7.4f * u, cy + 6.2f * u)
                path.close()
                canvas.drawPath(path, fillPaint)
            }
            EmojiCategoryIconType.FLAGS -> {
                canvas.drawLine(cx - 5.4f * u, cy - 7.6f * u, cx - 5.4f * u, cy + 8.0f * u, strokePaint)
                path.reset()
                path.moveTo(cx - 5.0f * u, cy - 7.2f * u)
                path.lineTo(cx + 6.6f * u, cy - 3.4f * u)
                path.lineTo(cx + 6.6f * u, cy + 2.0f * u)
                path.lineTo(cx - 5.0f * u, cy + 1.2f * u)
                path.close()
                canvas.drawPath(path, strokePaint)
            }
        }
    }

    override fun setAlpha(alpha: Int) {
        strokePaint.alpha = alpha
        fillPaint.alpha = alpha
        invalidateSelf()
    }

    override fun setColorFilter(colorFilter: android.graphics.ColorFilter?) {
        strokePaint.colorFilter = colorFilter
        fillPaint.colorFilter = colorFilter
        invalidateSelf()
    }

    @Deprecated("Deprecated in Java")
    override fun getOpacity(): Int = PixelFormat.TRANSLUCENT
}
