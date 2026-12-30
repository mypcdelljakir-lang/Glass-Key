package com.example.keyboard

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.ColorFilter
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.PorterDuff
import android.graphics.PorterDuffColorFilter
import android.graphics.RectF
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.StateListDrawable
import android.util.StateSet
import android.util.TypedValue
import com.example.R
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin

/**
 * Identifies which of the user-provided fluffy PNG assets backs a given key.
 */
enum class FurKeyShape {
    SQUARE,    // Number row & letter/symbol keys (fur_key_square.png)
    ROUND,     // Punctuation, emoji & cursor arrow keys (fur_key_round.png)
    RECT,      // Shift, Backspace, ?123/ABC, =\<, Enter (fur_key_rect.png)
    WIDE,      // Clipboard cards, Select All, Copy, Paste (fur_key_wide.png)
    SPACEBAR   // Main spacebar & full-width buttons (fur_key_spacebar.png)
}

/**
 * Caches decoded RGBA PNG bitmaps once per application lifecycle to avoid
 * redundant decoding and memory churn when rebuilding keyboard views.
 */
object FurAssetCache {
    @Volatile
    private var bitmaps: Map<FurKeyShape, Bitmap>? = null

    fun getBitmap(context: Context, shape: FurKeyShape): Bitmap {
        val existing = bitmaps
        if (existing != null) {
            return existing.getValue(shape)
        }
        synchronized(this) {
            bitmaps?.let { return it.getValue(shape) }
            val appCtx = context.applicationContext
            val res = appCtx.resources
            val opts = BitmapFactory.Options().apply {
                inPreferredConfig = Bitmap.Config.ARGB_8888
                inScaled = false
            }
            val loaded = mapOf(
                FurKeyShape.SQUARE to BitmapFactory.decodeResource(res, R.drawable.fur_key_square, opts),
                FurKeyShape.ROUND to BitmapFactory.decodeResource(res, R.drawable.fur_key_round, opts),
                FurKeyShape.RECT to BitmapFactory.decodeResource(res, R.drawable.fur_key_rect, opts),
                FurKeyShape.WIDE to BitmapFactory.decodeResource(res, R.drawable.fur_key_wide, opts),
                FurKeyShape.SPACEBAR to BitmapFactory.decodeResource(res, R.drawable.fur_key_spacebar, opts)
            )
            bitmaps = loaded
            return loaded.getValue(shape)
        }
    }
}

/**
 * Pure PNG-backed, completely borderless key Drawable.
 * Draws the user's transparent fur asset directly with zero stroke/box/border,
 * and responds to state_pressed with a tactile plush scale-down and soft multiply shade.
 */
class FurKeyDrawable(
    private val bitmap: Bitmap,
    private val shape: FurKeyShape,
    private val normalTintColor: Int,
    private val pressedMultiplyColor: Int,
    private val pressedGlowColor: Int
) : Drawable() {

    private val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val glowPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val normalFilter: ColorFilter? =
        if (normalTintColor != 0) PorterDuffColorFilter(normalTintColor, PorterDuff.Mode.MULTIPLY) else null
    private val pressedFilter: ColorFilter? =
        if (pressedMultiplyColor != 0) PorterDuffColorFilter(pressedMultiplyColor, PorterDuff.Mode.MULTIPLY) else null

    private val dstRect = RectF()
    private var isPressedState = false
    private var lastGlowWidth = 0f
    private var lastGlowHeight = 0f

    override fun isStateful(): Boolean = true

    override fun onStateChange(state: IntArray): Boolean {
        val nowPressed = state.contains(android.R.attr.state_pressed)
        if (nowPressed != isPressedState) {
            isPressedState = nowPressed
            invalidateSelf()
            return true
        }
        return false
    }

    override fun draw(canvas: Canvas) {
        val b = bounds
        val bw = b.width().toFloat()
        val bh = b.height().toFloat()
        if (bw <= 0f || bh <= 0f || bitmap.isRecycled) return

        val cx = b.exactCenterX()
        val cy = b.exactCenterY()
        val pressScale = if (isPressedState) 0.89f else 1.0f

        when (shape) {
            FurKeyShape.ROUND -> {
                val size = min(bw, bh) * 1.06f * pressScale
                dstRect.set(cx - size / 2f, cy - size / 2f, cx + size / 2f, cy + size / 2f)
            }
            FurKeyShape.SQUARE -> {
                val drawW = bw * 1.12f * pressScale
                val drawH = bh * 1.04f * pressScale
                dstRect.set(cx - drawW / 2f, cy - drawH / 2f, cx + drawW / 2f, cy + drawH / 2f)
            }
            FurKeyShape.RECT -> {
                val drawW = bw * 1.08f * pressScale
                val drawH = bh * 1.06f * pressScale
                dstRect.set(cx - drawW / 2f, cy - drawH / 2f, cx + drawW / 2f, cy + drawH / 2f)
            }
            FurKeyShape.WIDE -> {
                val drawW = bw * 1.04f * pressScale
                val drawH = bh * 1.10f * pressScale
                dstRect.set(cx - drawW / 2f, cy - drawH / 2f, cx + drawW / 2f, cy + drawH / 2f)
            }
            FurKeyShape.SPACEBAR -> {
                val drawW = bw * 1.03f * pressScale
                val drawH = bh * 1.06f * pressScale
                dstRect.set(cx - drawW / 2f, cy - drawH / 2f, cx + drawW / 2f, cy + drawH / 2f)
            }
        }

        // Soft feathered neutral gray ambient click shadow when pressed (zero borders)
        if (isPressedState && pressedGlowColor != 0) {
            val radius = (maxOf(bw, bh) * 0.68f).coerceAtLeast(1f)
            if (lastGlowWidth != bw || lastGlowHeight != bh) {
                glowPaint.shader = android.graphics.RadialGradient(
                    cx,
                    cy,
                    radius,
                    intArrayOf(pressedGlowColor, 0x00000000),
                    floatArrayOf(0.25f, 1.0f),
                    android.graphics.Shader.TileMode.CLAMP
                )
                lastGlowWidth = bw
                lastGlowHeight = bh
            }
            canvas.drawCircle(cx, cy, radius, glowPaint)
        }

        paint.colorFilter = if (isPressedState) pressedFilter else normalFilter
        canvas.drawBitmap(bitmap, null, dstRect, paint)
    }

    override fun setAlpha(alpha: Int) {
        paint.alpha = alpha
        glowPaint.alpha = alpha
        invalidateSelf()
    }

    override fun setColorFilter(colorFilter: ColorFilter?) {
        paint.colorFilter = colorFilter
        invalidateSelf()
    }

    @Deprecated("Deprecated in Java")
    override fun getOpacity(): Int = PixelFormat.TRANSLUCENT
}

/**
 * Helper functions and custom programmatic Drawables (zero XML layout files required).
 * All paints and paths are initialized per-drawable instance to avoid allocations inside draw().
 */
object KeyboardDrawableFactory {

    fun dpToPx(context: Context, dp: Float): Int =
        TypedValue.applyDimension(
            TypedValue.COMPLEX_UNIT_DIP,
            dp,
            context.resources.displayMetrics
        ).toInt()

    fun dpToPxF(context: Context, dp: Float): Float =
        TypedValue.applyDimension(
            TypedValue.COMPLEX_UNIT_DIP,
            dp,
            context.resources.displayMetrics
        )

    /**
     * Borderless semi-transparent dark backdrop so the white fluffy PNG keys pop cleanly
     * with a faint hint of app content behind the keyboard.
     */
    fun createGlassContainerBackground(
        context: Context,
        palette: GlassThemePalette
    ): GradientDrawable {
        val topRadius = dpToPxF(context, 18f)
        return GradientDrawable(
            GradientDrawable.Orientation.TOP_BOTTOM,
            intArrayOf(palette.bgTopColor, palette.bgBottomColor)
        ).apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadii = floatArrayOf(
                topRadius, topRadius,
                topRadius, topRadius,
                0f, 0f,
                0f, 0f
            )
            // No stroke / border
        }
    }

    /**
     * Creates a borderless FurKeyDrawable backed purely by the requested PNG asset.
     */
    fun createFurKeyBackground(
        context: Context,
        shape: FurKeyShape,
        palette: GlassThemePalette
    ): Drawable {
        val bitmap = FurAssetCache.getBitmap(context, shape)
        return FurKeyDrawable(
            bitmap = bitmap,
            shape = shape,
            normalTintColor = palette.furTintColor,
            pressedMultiplyColor = palette.furPressedMultiplyColor,
            pressedGlowColor = palette.furPressedGlowColor
        )
    }

    /**
     * Creates a pure borderless fluffy fur drawable for the key preview popup
     * with no colored shadow or glow.
     */
    fun createFurPopupDrawable(
        context: Context,
        palette: GlassThemePalette
    ): Drawable {
        val bitmap = FurAssetCache.getBitmap(context, FurKeyShape.SQUARE)
        return FurKeyDrawable(
            bitmap = bitmap,
            shape = FurKeyShape.SQUARE,
            normalTintColor = palette.furTintColor,
            pressedMultiplyColor = palette.furTintColor,
            pressedGlowColor = 0
        )
    }

    /**
     * Creates ONE single wide fluffy fur cushion background for the long-press
     * alternate symbol suggestion popup so all options sit together inside one feather bed.
     */
    fun createFurAltStripBackground(
        context: Context,
        palette: GlassThemePalette,
        itemCount: Int
    ): Drawable {
        val shape = if (itemCount <= 3) FurKeyShape.WIDE else FurKeyShape.SPACEBAR
        val bitmap = FurAssetCache.getBitmap(context, shape)
        return FurKeyDrawable(
            bitmap = bitmap,
            shape = shape,
            normalTintColor = palette.furTintColor,
            pressedMultiplyColor = palette.furTintColor,
            pressedGlowColor = 0
        )
    }

    /**
     * Soft neutral gray rounded pill highlight drawn ONLY behind the currently selected symbol
     * inside the unified fluffy suggestion strip (transparent when not selected).
     */
    fun createAltOptionHighlightDrawable(
        context: Context
    ): StateListDrawable {
        val radius = dpToPxF(context, 12f)
        val selected = GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = radius
            setColor(android.graphics.Color.argb(115, 140, 146, 156))
        }
        val normal = GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = radius
            setColor(0x00000000)
        }
        return StateListDrawable().apply {
            addState(intArrayOf(android.R.attr.state_selected), selected)
            addState(intArrayOf(android.R.attr.state_pressed), selected)
            addState(StateSet.WILD_CARD, normal)
        }
    }

    /**
     * Builds a transparent normal / soft translucent pill highlight background for toolbar & emoji strip items.
     */
    fun createToolbarButtonBackground(
        context: Context,
        pressedColor: Int,
        cornerRadiusDp: Float = 10f
    ): StateListDrawable {
        val radius = dpToPxF(context, cornerRadiusDp)
        val pressedDrawable = GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = radius
            setColor(pressedColor)
        }
        val normalDrawable = GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = radius
            setColor(0x00000000)
        }
        return StateListDrawable().apply {
            addState(intArrayOf(android.R.attr.state_pressed), pressedDrawable)
            addState(intArrayOf(android.R.attr.state_selected), pressedDrawable)
            addState(StateSet.WILD_CARD, normalDrawable)
        }
    }
}

/**
 * Base class for crisp, resolution-independent Canvas icons drawn purely in Kotlin.
 */
abstract class BaseVectorIconDrawable(
    initialColor: Int,
    private val intrinsicSizePx: Int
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

    protected val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = initialColor
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }

    protected val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = initialColor
        style = Paint.Style.FILL
    }

    protected val path = Path()

    override fun getIntrinsicWidth(): Int = intrinsicSizePx
    override fun getIntrinsicHeight(): Int = intrinsicSizePx

    override fun setAlpha(alpha: Int) {
        strokePaint.alpha = alpha
        fillPaint.alpha = alpha
        invalidateSelf()
    }

    override fun setColorFilter(colorFilter: ColorFilter?) {
        strokePaint.colorFilter = colorFilter
        fillPaint.colorFilter = colorFilter
        invalidateSelf()
    }

    @Deprecated("Deprecated in Java")
    override fun getOpacity(): Int = PixelFormat.TRANSLUCENT
}

class ShiftIconDrawable(
    color: Int,
    sizePx: Int
) : BaseVectorIconDrawable(color, sizePx) {

    var shiftState: ShiftState = ShiftState.OFF
        set(value) {
            if (field != value) {
                field = value
                invalidateSelf()
            }
        }

    override fun draw(canvas: Canvas) {
        val b = bounds
        val size = min(b.width(), b.height()).toFloat()
        if (size <= 0f) return
        val cx = b.exactCenterX()
        val cy = b.exactCenterY()
        val u = size / 24f

        strokePaint.strokeWidth = (2.4f * u).coerceAtLeast(2.6f)
        path.reset()
        val topY = cy - 7.5f * u
        val shoulderY = cy + 0.5f * u
        val baseY = if (shiftState == ShiftState.CAPS_LOCK) cy + 5.2f * u else cy + 6.8f * u
        path.moveTo(cx, topY)
        path.lineTo(cx + 7.5f * u, shoulderY)
        path.lineTo(cx + 3.6f * u, shoulderY)
        path.lineTo(cx + 3.6f * u, baseY)
        path.lineTo(cx - 3.6f * u, baseY)
        path.lineTo(cx - 3.6f * u, shoulderY)
        path.lineTo(cx - 7.5f * u, shoulderY)
        path.close()

        if (shiftState == ShiftState.OFF) {
            canvas.drawPath(path, strokePaint)
        } else {
            canvas.drawPath(path, fillPaint)
            if (shiftState == ShiftState.CAPS_LOCK) {
                canvas.drawLine(
                    cx - 4.2f * u,
                    cy + 8.0f * u,
                    cx + 4.2f * u,
                    cy + 8.0f * u,
                    strokePaint
                )
            }
        }
    }
}

class BackspaceIconDrawable(
    color: Int,
    sizePx: Int
) : BaseVectorIconDrawable(color, sizePx) {

    override fun draw(canvas: Canvas) {
        val b = bounds
        val size = min(b.width(), b.height()).toFloat()
        if (size <= 0f) return
        val cx = b.exactCenterX()
        val cy = b.exactCenterY()
        val u = size / 24f

        strokePaint.strokeWidth = (2.35f * u).coerceAtLeast(2.5f)
        path.reset()
        path.moveTo(cx - 9.5f * u, cy)
        path.lineTo(cx - 4.5f * u, cy - 6.2f * u)
        path.lineTo(cx + 7.8f * u, cy - 6.2f * u)
        path.quadTo(cx + 9.5f * u, cy - 6.2f * u, cx + 9.5f * u, cy - 4.4f * u)
        path.lineTo(cx + 9.5f * u, cy + 4.4f * u)
        path.quadTo(cx + 9.5f * u, cy + 6.2f * u, cx + 7.8f * u, cy + 6.2f * u)
        path.lineTo(cx - 4.5f * u, cy + 6.2f * u)
        path.close()
        canvas.drawPath(path, strokePaint)

        val xCenter = cx + 2.0f * u
        val d = 2.6f * u
        canvas.drawLine(xCenter - d, cy - d, xCenter + d, cy + d, strokePaint)
        canvas.drawLine(xCenter + d, cy - d, xCenter - d, cy + d, strokePaint)
    }
}

class EnterActionIconDrawable(
    color: Int,
    sizePx: Int
) : BaseVectorIconDrawable(color, sizePx) {

    var actionType: ImeActionType = ImeActionType.ENTER
        set(value) {
            if (field != value) {
                field = value
                invalidateSelf()
            }
        }

    override fun draw(canvas: Canvas) {
        val b = bounds
        val size = min(b.width(), b.height()).toFloat()
        if (size <= 0f) return
        val cx = b.exactCenterX()
        val cy = b.exactCenterY()
        val u = size / 24f

        strokePaint.strokeWidth = (2.5f * u).coerceAtLeast(2.6f)

        when (actionType) {
            ImeActionType.SEARCH -> {
                // Classic bold Material magnifying glass
                canvas.drawCircle(cx - 1.6f * u, cy - 1.6f * u, 5.4f * u, strokePaint)
                canvas.drawLine(
                    cx + 2.4f * u,
                    cy + 2.4f * u,
                    cx + 7.4f * u,
                    cy + 7.4f * u,
                    strokePaint
                )
            }
            ImeActionType.DONE -> {
                // Bold checkmark
                path.reset()
                path.moveTo(cx - 6.8f * u, cy + 0.6f * u)
                path.lineTo(cx - 1.8f * u, cy + 5.6f * u)
                path.lineTo(cx + 7.4f * u, cy - 4.8f * u)
                canvas.drawPath(path, strokePaint)
            }
            ImeActionType.SEND -> {
                // Classic paper-plane send icon
                path.reset()
                path.moveTo(cx - 7.8f * u, cy - 6.6f * u)
                path.lineTo(cx + 8.4f * u, cy)
                path.lineTo(cx - 7.8f * u, cy + 6.6f * u)
                path.lineTo(cx - 4.4f * u, cy)
                path.close()
                canvas.drawPath(path, fillPaint)
            }
            ImeActionType.NEXT -> {
                // Standard keyboard Tab / Next icon (right arrow + vertical bar)
                canvas.drawLine(cx - 7.4f * u, cy, cx + 3.6f * u, cy, strokePaint)
                path.reset()
                path.moveTo(cx - 0.8f * u, cy - 4.8f * u)
                path.lineTo(cx + 4.0f * u, cy)
                path.lineTo(cx - 0.8f * u, cy + 4.8f * u)
                canvas.drawPath(path, strokePaint)
                canvas.drawLine(cx + 7.0f * u, cy - 5.2f * u, cx + 7.0f * u, cy + 5.2f * u, strokePaint)
            }
            ImeActionType.GO -> {
                // Standard Go forward arrow
                canvas.drawLine(cx - 7.2f * u, cy, cx + 6.6f * u, cy, strokePaint)
                path.reset()
                path.moveTo(cx + 1.6f * u, cy - 5.2f * u)
                path.lineTo(cx + 7.2f * u, cy)
                path.lineTo(cx + 1.6f * u, cy + 5.2f * u)
                canvas.drawPath(path, strokePaint)
            }
            ImeActionType.ENTER -> {
                // Classic keyboard Return arrow (↵) matching standard keyboards & screenshots
                path.reset()
                path.moveTo(cx + 7.2f * u, cy - 5.4f * u)
                path.lineTo(cx + 7.2f * u, cy + 0.6f * u)
                path.quadTo(cx + 7.2f * u, cy + 2.4f * u, cx + 5.2f * u, cy + 2.4f * u)
                path.lineTo(cx - 6.8f * u, cy + 2.4f * u)
                canvas.drawPath(path, strokePaint)

                path.reset()
                path.moveTo(cx - 2.2f * u, cy - 2.2f * u)
                path.lineTo(cx - 7.0f * u, cy + 2.4f * u)
                path.lineTo(cx - 2.2f * u, cy + 7.0f * u)
                canvas.drawPath(path, strokePaint)
            }
        }
    }
}

class EmojiSmileyIconDrawable(
    color: Int,
    sizePx: Int
) : BaseVectorIconDrawable(color, sizePx) {

    override fun draw(canvas: Canvas) {
        val b = bounds
        val size = min(b.width(), b.height()).toFloat()
        if (size <= 0f) return
        val cx = b.exactCenterX()
        val cy = b.exactCenterY()
        val u = size / 24f

        strokePaint.strokeWidth = (1.95f * u).coerceAtLeast(2f)
        canvas.drawCircle(cx, cy, 8.2f * u, strokePaint)
        canvas.drawCircle(cx - 2.8f * u, cy - 2.0f * u, 1.25f * u, fillPaint)
        canvas.drawCircle(cx + 2.8f * u, cy - 2.0f * u, 1.25f * u, fillPaint)

        val arcBounds = RectF(cx - 4.4f * u, cy - 2.8f * u, cx + 4.4f * u, cy + 4.8f * u)
        canvas.drawArc(arcBounds, 20f, 140f, false, strokePaint)
    }
}

class LanguageBadgeIconDrawable(
    initialColor: Int,
    sizePx: Int
) : BaseVectorIconDrawable(initialColor, sizePx) {

    var badgeText: String = "EN"
        set(value) {
            if (field != value) {
                field = value
                invalidateSelf()
            }
        }

    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = initialColor
        textAlign = Paint.Align.CENTER
        isFakeBoldText = true
    }

    override fun setAlpha(alpha: Int) {
        super.setAlpha(alpha)
        textPaint.alpha = alpha
    }

    override fun setColorFilter(colorFilter: ColorFilter?) {
        super.setColorFilter(colorFilter)
        textPaint.colorFilter = colorFilter
    }

    override fun draw(canvas: Canvas) {
        val b = bounds
        val size = min(b.width(), b.height()).toFloat()
        if (size <= 0f) return
        val cx = b.exactCenterX()
        val cy = b.exactCenterY()
        val u = size / 24f

        strokePaint.strokeWidth = (1.65f * u).coerceAtLeast(1.8f)
        path.reset()
        path.moveTo(cx - 7.0f * u, cy - 7.5f * u)
        path.lineTo(cx + 7.0f * u, cy - 7.5f * u)
        path.lineTo(cx + 7.0f * u, cy + 2.2f * u)
        path.lineTo(cx, cy + 8.5f * u)
        path.lineTo(cx - 7.0f * u, cy + 2.2f * u)
        path.close()
        canvas.drawPath(path, strokePaint)

        textPaint.color = iconColor
        textPaint.textSize = 7.4f * u
        val baseline = cy - (textPaint.descent() + textPaint.ascent()) / 2f - 0.6f * u
        canvas.drawText(badgeText, cx, baseline, textPaint)
    }
}

class CursorControlIconDrawable(
    color: Int,
    sizePx: Int
) : BaseVectorIconDrawable(color, sizePx) {

    override fun draw(canvas: Canvas) {
        val b = bounds
        val size = min(b.width(), b.height()).toFloat()
        if (size <= 0f) return
        val cx = b.exactCenterX()
        val cy = b.exactCenterY()
        val u = size / 24f

        strokePaint.strokeWidth = (1.75f * u).coerceAtLeast(1.8f)
        canvas.drawLine(cx, cy - 7.2f * u, cx, cy + 7.2f * u, strokePaint)
        canvas.drawLine(cx - 2.2f * u, cy - 7.2f * u, cx + 2.2f * u, cy - 7.2f * u, strokePaint)
        canvas.drawLine(cx - 2.2f * u, cy + 7.2f * u, cx + 2.2f * u, cy + 7.2f * u, strokePaint)

        path.reset()
        path.moveTo(cx - 3.6f * u, cy - 3.0f * u)
        path.lineTo(cx - 7.2f * u, cy)
        path.lineTo(cx - 3.6f * u, cy + 3.0f * u)
        path.moveTo(cx + 3.6f * u, cy - 3.0f * u)
        path.lineTo(cx + 7.2f * u, cy)
        path.lineTo(cx + 3.6f * u, cy + 3.0f * u)
        canvas.drawPath(path, strokePaint)
    }
}

class PaletteIconDrawable(
    color: Int,
    sizePx: Int
) : BaseVectorIconDrawable(color, sizePx) {

    override fun draw(canvas: Canvas) {
        val b = bounds
        val size = min(b.width(), b.height()).toFloat()
        if (size <= 0f) return
        val cx = b.exactCenterX()
        val cy = b.exactCenterY()
        val u = size / 24f

        strokePaint.strokeWidth = (1.65f * u).coerceAtLeast(1.8f)
        val oval = RectF(cx - 8.2f * u, cy - 7.5f * u, cx + 8.2f * u, cy + 7.5f * u)
        canvas.drawOval(oval, strokePaint)

        canvas.drawCircle(cx - 3.5f * u, cy - 2.2f * u, 1.3f * u, fillPaint)
        canvas.drawCircle(cx + 0.2f * u, cy - 4.0f * u, 1.3f * u, fillPaint)
        canvas.drawCircle(cx + 4.0f * u, cy - 1.8f * u, 1.3f * u, fillPaint)
        canvas.drawCircle(cx - 2.6f * u, cy + 2.5f * u, 1.4f * u, fillPaint)
        canvas.drawCircle(cx + 3.2f * u, cy + 3.2f * u, 1.8f * u, strokePaint)
    }
}

class ClipboardIconDrawable(
    color: Int,
    sizePx: Int
) : BaseVectorIconDrawable(color, sizePx) {

    override fun draw(canvas: Canvas) {
        val b = bounds
        val size = min(b.width(), b.height()).toFloat()
        if (size <= 0f) return
        val cx = b.exactCenterX()
        val cy = b.exactCenterY()
        val u = size / 24f

        strokePaint.strokeWidth = (1.65f * u).coerceAtLeast(1.8f)
        val board = RectF(cx - 6.4f * u, cy - 6.2f * u, cx + 6.4f * u, cy + 8.2f * u)
        canvas.drawRoundRect(board, 2.0f * u, 2.0f * u, strokePaint)

        val clip = RectF(cx - 3.0f * u, cy - 8.4f * u, cx + 3.0f * u, cy - 4.8f * u)
        canvas.drawRoundRect(clip, 1.2f * u, 1.2f * u, fillPaint)

        canvas.drawLine(cx - 3.2f * u, cy - 0.8f * u, cx + 3.2f * u, cy - 0.8f * u, strokePaint)
        canvas.drawLine(cx - 3.2f * u, cy + 2.6f * u, cx + 3.2f * u, cy + 2.6f * u, strokePaint)
        canvas.drawLine(cx - 3.2f * u, cy + 5.6f * u, cx + 1.2f * u, cy + 5.6f * u, strokePaint)
    }
}

class SettingsGearIconDrawable(
    color: Int,
    sizePx: Int
) : BaseVectorIconDrawable(color, sizePx) {

    override fun draw(canvas: Canvas) {
        val b = bounds
        val size = min(b.width(), b.height()).toFloat()
        if (size <= 0f) return
        val cx = b.exactCenterX()
        val cy = b.exactCenterY()
        val u = size / 24f

        strokePaint.strokeWidth = (1.7f * u).coerceAtLeast(1.8f)
        val innerR = 5.3f * u
        val outerR = 8.0f * u
        val teeth = 8
        path.reset()
        for (i in 0 until teeth * 2) {
            val angle = Math.toRadians((i * 360.0 / (teeth * 2)) - 90.0)
            val r = if (i % 2 == 0) outerR else innerR
            val x = cx + (r * cos(angle)).toFloat()
            val y = cy + (r * sin(angle)).toFloat()
            if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
        }
        path.close()
        canvas.drawPath(path, strokePaint)
        canvas.drawCircle(cx, cy, 2.4f * u, strokePaint)
    }
}

class MicIconDrawable(
    color: Int,
    sizePx: Int
) : BaseVectorIconDrawable(color, sizePx) {

    override fun draw(canvas: Canvas) {
        val b = bounds
        val size = min(b.width(), b.height()).toFloat()
        if (size <= 0f) return
        val cx = b.exactCenterX()
        val cy = b.exactCenterY()
        val u = size / 24f

        strokePaint.strokeWidth = (1.7f * u).coerceAtLeast(1.8f)
        val capsule = RectF(cx - 2.6f * u, cy - 8.2f * u, cx + 2.6f * u, cy + 1.4f * u)
        canvas.drawRoundRect(capsule, 2.6f * u, 2.6f * u, fillPaint)

        val cradle = RectF(cx - 5.4f * u, cy - 3.6f * u, cx + 5.4f * u, cy + 4.6f * u)
        canvas.drawArc(cradle, 0f, 180f, false, strokePaint)
        canvas.drawLine(cx, cy + 4.6f * u, cx, cy + 8.0f * u, strokePaint)
        canvas.drawLine(cx - 3.2f * u, cy + 8.0f * u, cx + 3.2f * u, cy + 8.0f * u, strokePaint)
    }
}

enum class EditPadDirection {
    LEFT, RIGHT, UP, DOWN
}

class EditPadChevronIconDrawable(
    color: Int,
    sizePx: Int,
    private val direction: EditPadDirection
) : BaseVectorIconDrawable(color, sizePx) {

    override fun draw(canvas: Canvas) {
        val b = bounds
        val size = min(b.width(), b.height()).toFloat()
        if (size <= 0f) return
        val cx = b.exactCenterX()
        val cy = b.exactCenterY()
        val u = size / 24f

        strokePaint.strokeWidth = (3.6f * u).coerceAtLeast(3.2f)
        path.reset()
        when (direction) {
            EditPadDirection.LEFT -> {
                path.moveTo(cx + 4.8f * u, cy - 8.2f * u)
                path.lineTo(cx - 4.8f * u, cy)
                path.lineTo(cx + 4.8f * u, cy + 8.2f * u)
            }
            EditPadDirection.RIGHT -> {
                path.moveTo(cx - 4.8f * u, cy - 8.2f * u)
                path.lineTo(cx + 4.8f * u, cy)
                path.lineTo(cx - 4.8f * u, cy + 8.2f * u)
            }
            EditPadDirection.UP -> {
                path.moveTo(cx - 8.2f * u, cy + 4.8f * u)
                path.lineTo(cx, cy - 4.8f * u)
                path.lineTo(cx + 8.2f * u, cy + 4.8f * u)
            }
            EditPadDirection.DOWN -> {
                path.moveTo(cx - 8.2f * u, cy - 4.8f * u)
                path.lineTo(cx, cy + 4.8f * u)
                path.lineTo(cx + 8.2f * u, cy - 4.8f * u)
            }
        }
        canvas.drawPath(path, strokePaint)
    }
}

class EditPadDoubleChevronIconDrawable(
    color: Int,
    sizePx: Int,
    private val forward: Boolean
) : BaseVectorIconDrawable(color, sizePx) {

    override fun draw(canvas: Canvas) {
        val b = bounds
        val size = min(b.width(), b.height()).toFloat()
        if (size <= 0f) return
        val cx = b.exactCenterX()
        val cy = b.exactCenterY()
        val u = size / 24f

        strokePaint.strokeWidth = (2.8f * u).coerceAtLeast(2.8f)
        path.reset()
        if (forward) {
            path.moveTo(cx - 5.8f * u, cy - 6.2f * u)
            path.lineTo(cx - 0.6f * u, cy)
            path.lineTo(cx - 5.8f * u, cy + 6.2f * u)

            path.moveTo(cx + 1.2f * u, cy - 6.2f * u)
            path.lineTo(cx + 6.4f * u, cy)
            path.lineTo(cx + 1.2f * u, cy + 6.2f * u)
        } else {
            path.moveTo(cx + 5.8f * u, cy - 6.2f * u)
            path.lineTo(cx + 0.6f * u, cy)
            path.lineTo(cx + 5.8f * u, cy + 6.2f * u)

            path.moveTo(cx - 1.2f * u, cy - 6.2f * u)
            path.lineTo(cx - 6.4f * u, cy)
            path.lineTo(cx - 1.2f * u, cy + 6.2f * u)
        }
        canvas.drawPath(path, strokePaint)
    }
}

class EditPadBoundaryIconDrawable(
    color: Int,
    sizePx: Int,
    private val toEnd: Boolean
) : BaseVectorIconDrawable(color, sizePx) {

    override fun draw(canvas: Canvas) {
        val b = bounds
        val size = min(b.width(), b.height()).toFloat()
        if (size <= 0f) return
        val cx = b.exactCenterX()
        val cy = b.exactCenterY()
        val u = size / 24f

        strokePaint.strokeWidth = (2.8f * u).coerceAtLeast(2.8f)
        path.reset()
        if (toEnd) {
            path.moveTo(cx - 5.0f * u, cy - 6.2f * u)
            path.lineTo(cx + 0.8f * u, cy)
            path.lineTo(cx - 5.0f * u, cy + 6.2f * u)
            canvas.drawPath(path, strokePaint)
            canvas.drawLine(cx + 5.2f * u, cy - 7.0f * u, cx + 5.2f * u, cy + 7.0f * u, strokePaint)
        } else {
            canvas.drawLine(cx - 5.2f * u, cy - 7.0f * u, cx - 5.2f * u, cy + 7.0f * u, strokePaint)
            path.moveTo(cx + 5.0f * u, cy - 6.2f * u)
            path.lineTo(cx - 0.8f * u, cy)
            path.lineTo(cx + 5.0f * u, cy + 6.2f * u)
            canvas.drawPath(path, strokePaint)
        }
    }
}

class EditPadUndoRedoIconDrawable(
    color: Int,
    sizePx: Int,
    private val isRedo: Boolean
) : BaseVectorIconDrawable(color, sizePx) {

    override fun draw(canvas: Canvas) {
        val b = bounds
        val size = min(b.width(), b.height()).toFloat()
        if (size <= 0f) return
        val cx = b.exactCenterX()
        val cy = b.exactCenterY()
        val u = size / 24f

        strokePaint.strokeWidth = (2.25f * u).coerceAtLeast(2.3f)
        path.reset()
        if (!isRedo) {
            // Curved undo arrow pointing left
            path.moveTo(cx - 2.0f * u, cy - 6.8f * u)
            path.lineTo(cx - 6.8f * u, cy - 2.2f * u)
            path.lineTo(cx - 2.0f * u, cy + 2.4f * u)
            canvas.drawPath(path, strokePaint)

            val curve = RectF(cx - 5.8f * u, cy - 2.2f * u, cx + 7.2f * u, cy + 8.6f * u)
            canvas.drawArc(curve, 180f, 165f, false, strokePaint)
        } else {
            // Curved redo arrow pointing right
            path.moveTo(cx + 2.0f * u, cy - 6.8f * u)
            path.lineTo(cx + 6.8f * u, cy - 2.2f * u)
            path.lineTo(cx + 2.0f * u, cy + 2.4f * u)
            canvas.drawPath(path, strokePaint)

            val curve = RectF(cx - 7.2f * u, cy - 2.2f * u, cx + 5.8f * u, cy + 8.6f * u)
            canvas.drawArc(curve, 0f, -165f, false, strokePaint)
        }
    }
}

class NumpadIconDrawable(
    initialColor: Int,
    sizePx: Int
) : BaseVectorIconDrawable(initialColor, sizePx) {

    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = initialColor
        textAlign = Paint.Align.CENTER
        isFakeBoldText = true
    }

    override fun setAlpha(alpha: Int) {
        super.setAlpha(alpha)
        textPaint.alpha = alpha
    }

    override fun setColorFilter(colorFilter: ColorFilter?) {
        super.setColorFilter(colorFilter)
        textPaint.colorFilter = colorFilter
    }

    override fun draw(canvas: Canvas) {
        val b = bounds
        val size = min(b.width(), b.height()).toFloat()
        if (size <= 0f) return
        val cx = b.exactCenterX()
        val cy = b.exactCenterY()
        val u = size / 24f

        strokePaint.strokeWidth = (1.65f * u).coerceAtLeast(1.8f)
        val rect = RectF(cx - 9.0f * u, cy - 6.6f * u, cx + 9.0f * u, cy + 6.6f * u)
        canvas.drawRoundRect(rect, 3.0f * u, 3.0f * u, strokePaint)

        textPaint.color = iconColor
        textPaint.textSize = 7.4f * u
        val baseline = cy - (textPaint.descent() + textPaint.ascent()) / 2f
        canvas.drawText("123", cx, baseline, textPaint)
    }
}

class SpaceBarIconDrawable(
    color: Int,
    sizePx: Int
) : BaseVectorIconDrawable(color, sizePx) {

    override fun draw(canvas: Canvas) {
        val b = bounds
        val size = min(b.width(), b.height()).toFloat()
        if (size <= 0f) return
        val cx = b.exactCenterX()
        val cy = b.exactCenterY()
        val u = size / 24f

        strokePaint.strokeWidth = (2.3f * u).coerceAtLeast(2.3f)
        path.reset()
        path.moveTo(cx - 8.2f * u, cy - 2.0f * u)
        path.lineTo(cx - 8.2f * u, cy + 3.0f * u)
        path.lineTo(cx + 8.2f * u, cy + 3.0f * u)
        path.lineTo(cx + 8.2f * u, cy - 2.0f * u)
        canvas.drawPath(path, strokePaint)
    }
}

class PinIconDrawable(
    color: Int,
    sizePx: Int,
    private val filled: Boolean = false
) : BaseVectorIconDrawable(color, sizePx) {

    override fun draw(canvas: Canvas) {
        val b = bounds
        val size = min(b.width(), b.height()).toFloat()
        if (size <= 0f) return
        val cx = b.exactCenterX()
        val cy = b.exactCenterY()
        val u = size / 24f

        canvas.save()
        canvas.rotate(38f, cx, cy)
        strokePaint.strokeWidth = (1.75f * u).coerceAtLeast(1.7f)

        path.reset()
        path.moveTo(cx - 4.0f * u, cy - 7.0f * u)
        path.lineTo(cx + 4.0f * u, cy - 7.0f * u)
        path.lineTo(cx + 2.8f * u, cy - 2.0f * u)
        path.lineTo(cx + 5.2f * u, cy + 1.5f * u)
        path.lineTo(cx - 5.2f * u, cy + 1.5f * u)
        path.lineTo(cx - 2.8f * u, cy - 2.0f * u)
        path.close()
        canvas.drawPath(path, if (filled) fillPaint else strokePaint)
        canvas.drawLine(cx, cy + 1.5f * u, cx, cy + 8.2f * u, strokePaint)
        canvas.restore()
    }
}

class TrashIconDrawable(
    color: Int,
    sizePx: Int
) : BaseVectorIconDrawable(color, sizePx) {

    override fun draw(canvas: Canvas) {
        val b = bounds
        val size = min(b.width(), b.height()).toFloat()
        if (size <= 0f) return
        val cx = b.exactCenterX()
        val cy = b.exactCenterY()
        val u = size / 24f

        strokePaint.strokeWidth = (1.85f * u).coerceAtLeast(1.8f)
        // Lid
        canvas.drawLine(cx - 7.4f * u, cy - 5.6f * u, cx + 7.4f * u, cy - 5.6f * u, strokePaint)
        val handle = RectF(cx - 2.6f * u, cy - 8.4f * u, cx + 2.6f * u, cy - 5.6f * u)
        canvas.drawRect(handle, strokePaint)
        // Bin body
        val body = RectF(cx - 5.6f * u, cy - 5.2f * u, cx + 5.6f * u, cy + 8.0f * u)
        canvas.drawRoundRect(body, 1.8f * u, 1.8f * u, strokePaint)
        // Inner vertical lines
        canvas.drawLine(cx - 2.0f * u, cy - 1.8f * u, cx - 2.0f * u, cy + 4.8f * u, strokePaint)
        canvas.drawLine(cx + 2.0f * u, cy - 1.8f * u, cx + 2.0f * u, cy + 4.8f * u, strokePaint)
    }
}

class PlusIconDrawable(
    color: Int,
    sizePx: Int
) : BaseVectorIconDrawable(color, sizePx) {

    override fun draw(canvas: Canvas) {
        val b = bounds
        val size = min(b.width(), b.height()).toFloat()
        if (size <= 0f) return
        val cx = b.exactCenterX()
        val cy = b.exactCenterY()
        val u = size / 24f

        strokePaint.strokeWidth = (2.3f * u).coerceAtLeast(2.2f)
        canvas.drawLine(cx - 6.6f * u, cy, cx + 6.6f * u, cy, strokePaint)
        canvas.drawLine(cx, cy - 6.6f * u, cx, cy + 6.6f * u, strokePaint)
    }
}

class BackChevronIconDrawable(
    color: Int,
    sizePx: Int
) : BaseVectorIconDrawable(color, sizePx) {

    override fun draw(canvas: Canvas) {
        val b = bounds
        val size = min(b.width(), b.height()).toFloat()
        if (size <= 0f) return
        val cx = b.exactCenterX()
        val cy = b.exactCenterY()
        val u = size / 24f

        strokePaint.strokeWidth = (2.4f * u).coerceAtLeast(2.3f)
        path.reset()
        path.moveTo(cx + 2.8f * u, cy - 5.6f * u)
        path.lineTo(cx - 3.0f * u, cy)
        path.lineTo(cx + 2.8f * u, cy + 5.6f * u)
        canvas.drawPath(path, strokePaint)
    }
}

/**
 * Circular twin-arrow toggle icon placed at the far left of the toolbar to swap
 * smoothly between utility toolbar icons and the live word suggestion bar.
 */
class SwapToolbarIconDrawable(
    initialColor: Int,
    sizePx: Int
) : BaseVectorIconDrawable(initialColor, sizePx) {

    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = initialColor
        textAlign = Paint.Align.CENTER
        isFakeBoldText = true
    }

    override fun setAlpha(alpha: Int) {
        super.setAlpha(alpha)
        textPaint.alpha = alpha
    }

    override fun setColorFilter(colorFilter: ColorFilter?) {
        super.setColorFilter(colorFilter)
        textPaint.colorFilter = colorFilter
    }

    override fun draw(canvas: Canvas) {
        val b = bounds
        val size = min(b.width(), b.height()).toFloat()
        if (size <= 0f) return
        val cx = b.exactCenterX()
        val cy = b.exactCenterY()
        val u = size / 24f

        strokePaint.strokeWidth = (1.9f * u).coerceAtLeast(1.9f)
        val arcRect = RectF(cx - 8.2f * u, cy - 8.2f * u, cx + 8.2f * u, cy + 8.2f * u)
        // Top arc + right arrowhead
        canvas.drawArc(arcRect, 200f, 130f, false, strokePaint)
        path.reset()
        path.moveTo(cx + 4.4f * u, cy - 7.8f * u)
        path.lineTo(cx + 7.4f * u, cy - 4.0f * u)
        path.lineTo(cx + 3.2f * u, cy - 3.6f * u)
        canvas.drawPath(path, strokePaint)

        // Bottom arc + left arrowhead
        canvas.drawArc(arcRect, 20f, 130f, false, strokePaint)
        path.reset()
        path.moveTo(cx - 4.4f * u, cy + 7.8f * u)
        path.lineTo(cx - 7.4f * u, cy + 4.0f * u)
        path.lineTo(cx - 3.2f * u, cy + 3.6f * u)
        canvas.drawPath(path, strokePaint)

        textPaint.color = iconColor
        textPaint.textSize = 9.0f * u
        val baseline = cy - (textPaint.descent() + textPaint.ascent()) / 2f
        canvas.drawText("T", cx, baseline, textPaint)
    }
}

/**
 * Crisp 2x2 rounded-tile grid icon used for the expandable "More items" toolbar button.
 */
class MoreToolsIconDrawable(
    color: Int,
    sizePx: Int
) : BaseVectorIconDrawable(color, sizePx) {

    override fun draw(canvas: Canvas) {
        val b = bounds
        val size = min(b.width(), b.height()).toFloat()
        if (size <= 0f) return
        val cx = b.exactCenterX()
        val cy = b.exactCenterY()
        val u = size / 24f

        strokePaint.strokeWidth = (1.7f * u).coerceAtLeast(1.8f)
        val gap = 1.6f * u
        val box = 6.2f * u
        val r = 1.7f * u

        val tl = RectF(cx - gap - box, cy - gap - box, cx - gap, cy - gap)
        val tr = RectF(cx + gap, cy - gap - box, cx + gap + box, cy - gap)
        val bl = RectF(cx - gap - box, cy + gap, cx - gap, cy + gap + box)
        val br = RectF(cx + gap, cy + gap, cx + gap + box, cy + gap + box)

        canvas.drawRoundRect(tl, r, r, strokePaint)
        canvas.drawRoundRect(tr, r, r, strokePaint)
        canvas.drawRoundRect(bl, r, r, strokePaint)
        canvas.drawRoundRect(br, r, r, fillPaint)
    }
}

/**
 * Crisp bilingual Translate icon (two overlapping rounded cards with "A" & glyphs).
 */
class TranslateIconDrawable(
    initialColor: Int,
    sizePx: Int
) : BaseVectorIconDrawable(initialColor, sizePx) {

    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = initialColor
        textAlign = Paint.Align.CENTER
        isFakeBoldText = true
    }

    override fun setAlpha(alpha: Int) {
        super.setAlpha(alpha)
        textPaint.alpha = alpha
    }

    override fun setColorFilter(colorFilter: ColorFilter?) {
        super.setColorFilter(colorFilter)
        textPaint.colorFilter = colorFilter
    }

    override fun draw(canvas: Canvas) {
        val b = bounds
        val size = min(b.width(), b.height()).toFloat()
        if (size <= 0f) return
        val cx = b.exactCenterX()
        val cy = b.exactCenterY()
        val u = size / 24f

        strokePaint.strokeWidth = (1.6f * u).coerceAtLeast(1.7f)
        textPaint.color = iconColor

        // Top-left card ("A")
        val leftCard = RectF(cx - 8.2f * u, cy - 8.2f * u, cx + 1.2f * u, cy + 1.2f * u)
        canvas.drawRoundRect(leftCard, 2.0f * u, 2.0f * u, strokePaint)
        textPaint.textSize = 7.4f * u
        val topBaseline = leftCard.centerY() - (textPaint.descent() + textPaint.ascent()) / 2f
        canvas.drawText("A", leftCard.centerX(), topBaseline, textPaint)

        // Bottom-right card ("文")
        val rightCard = RectF(cx - 1.2f * u, cy - 1.2f * u, cx + 8.2f * u, cy + 8.2f * u)
        canvas.drawRoundRect(rightCard, 2.0f * u, 2.0f * u, fillPaint)

        textPaint.color = android.graphics.Color.argb(245, 22, 28, 38)
        if (android.graphics.Color.red(iconColor) < 90 &&
            android.graphics.Color.green(iconColor) < 90 &&
            android.graphics.Color.blue(iconColor) < 90
        ) {
            textPaint.color = android.graphics.Color.WHITE
        }
        textPaint.textSize = 7.2f * u
        val botBaseline = rightCard.centerY() - (textPaint.descent() + textPaint.ascent()) / 2f
        canvas.drawText("文", rightCard.centerX(), botBaseline, textPaint)

        // Tiny swap arrow in bottom-left
        path.reset()
        path.moveTo(cx - 7.4f * u, cy + 3.6f * u)
        path.quadTo(cx - 7.4f * u, cy + 7.2f * u, cx - 3.8f * u, cy + 7.2f * u)
        canvas.drawPath(path, strokePaint)
    }
}

/**
 * Vibration / haptic feedback phone icon with outer pulses.
 */
class HapticIconDrawable(
    color: Int,
    sizePx: Int
) : BaseVectorIconDrawable(color, sizePx) {

    override fun draw(canvas: Canvas) {
        val b = bounds
        val size = min(b.width(), b.height()).toFloat()
        if (size <= 0f) return
        val cx = b.exactCenterX()
        val cy = b.exactCenterY()
        val u = size / 24f

        strokePaint.strokeWidth = (1.65f * u).coerceAtLeast(1.7f)
        val phone = RectF(cx - 3.8f * u, cy - 6.8f * u, cx + 3.8f * u, cy + 6.8f * u)
        canvas.drawRoundRect(phone, 1.8f * u, 1.8f * u, strokePaint)

        // Vibration lines on left & right
        canvas.drawLine(cx - 6.4f * u, cy - 3.8f * u, cx - 6.4f * u, cy + 3.8f * u, strokePaint)
        canvas.drawLine(cx - 8.8f * u, cy - 1.8f * u, cx - 8.8f * u, cy + 1.8f * u, strokePaint)
        canvas.drawLine(cx + 6.4f * u, cy - 3.8f * u, cx + 6.4f * u, cy + 3.8f * u, strokePaint)
        canvas.drawLine(cx + 8.8f * u, cy - 1.8f * u, cx + 8.8f * u, cy + 1.8f * u, strokePaint)
    }
}

/**
 * Globe icon for Input Method switcher in More Tools.
 */
class GlobeSwitchIconDrawable(
    color: Int,
    sizePx: Int
) : BaseVectorIconDrawable(color, sizePx) {

    override fun draw(canvas: Canvas) {
        val b = bounds
        val size = min(b.width(), b.height()).toFloat()
        if (size <= 0f) return
        val cx = b.exactCenterX()
        val cy = b.exactCenterY()
        val u = size / 24f

        strokePaint.strokeWidth = (1.65f * u).coerceAtLeast(1.7f)
        val r = 8.0f * u
        canvas.drawCircle(cx, cy, r, strokePaint)
        val meridian = RectF(cx - 3.8f * u, cy - r, cx + 3.8f * u, cy + r)
        canvas.drawOval(meridian, strokePaint)
        canvas.drawLine(cx - r, cy, cx + r, cy, strokePaint)
    }
}




