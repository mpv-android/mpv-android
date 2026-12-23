package `is`.xyz.mpv

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.os.Handler
import android.os.Looper
import android.util.AttributeSet
import android.view.View
import androidx.core.content.ContextCompat
import androidx.core.view.isVisible
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.roundToInt

internal class HoldSpeedIndicator(context: Context, attrs: AttributeSet) : View(context, attrs) {
    var onCollapsed: (() -> Unit)? = null
    private val density = resources.displayMetrics.density
    private val dotPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE }
    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        textAlign = Paint.Align.CENTER
        textSize = 13 * resources.displayMetrics.scaledDensity
    }
    private val endpointPaint = Paint(textPaint).apply {
        textSize = 10 * resources.displayMetrics.scaledDensity
        alpha = 180
    }
    private val lockIcon = ContextCompat.getDrawable(context, R.drawable.ic_lock_24dp)?.mutate()?.apply {
        setTint(Color.WHITE)
    }
    private val lockIconSize = (textPaint.textSize * 0.95f).roundToInt()
    private val lockGap = 4 * density
    private val minimumLabel = Utils.formatSpeed(context, TouchGestures.SPEEDS.first(), minimumDecimals = 0)
    private val maximumLabel = Utils.formatSpeed(context, TouchGestures.SPEEDS.last(), minimumDecimals = 0)
    private val handler = Handler(Looper.getMainLooper())
    private var label = ""
    private var isLocked = false
    private var selectedIndex = 0
    private var markerPosition = 0f
    private var hintProgress = 1f
    private var markerAnimator: ValueAnimator? = null
    private var hintAnimator: ValueAnimator? = null
    private val finishFade = Runnable {
        dismiss()
        onCollapsed?.invoke()
    }
    private val fade = Runnable {
        animate().alpha(0f).setDuration(180L).start()
        handler.postDelayed(finishFade, 180L)
    }

    private fun speedPosition(speed: Float): Float {
        val speeds = TouchGestures.SPEEDS
        if (speed <= speeds.first()) return 0f
        if (speed >= speeds.last()) return speeds.lastIndex.toFloat()
        for (i in 0 until speeds.lastIndex) {
            if (speed <= speeds[i + 1])
                return i + (speed - speeds[i]) / (speeds[i + 1] - speeds[i])
        }
        return speeds.lastIndex.toFloat()
    }

    fun showSpeed(speed: Float, hint: Boolean, locked: Boolean = false, autoHide: Boolean = true) {
        val targetPosition = speedPosition(speed)
        val index = TouchGestures.SPEEDS.indices.minBy { abs(TouchGestures.SPEEDS[it] - speed) }
        val wasVisible = isVisible
        handler.removeCallbacks(fade)
        handler.removeCallbacks(finishFade)
        animate().cancel()
        alpha = 1f
        visibility = VISIBLE
        isLocked = locked
        label = Utils.formatSpeed(context, speed)
        contentDescription = if (locked) context.getString(R.string.ui_hold_speed_locked, label) else label
        selectedIndex = index
        markerAnimator?.cancel()
        if (wasVisible && !hint && markerPosition != targetPosition) {
            markerAnimator = ValueAnimator.ofFloat(markerPosition, targetPosition).apply {
                duration = 140L
                addUpdateListener {
                    markerPosition = it.animatedValue as Float
                    invalidate()
                }
                start()
            }
        } else {
            markerPosition = targetPosition
        }
        hintAnimator?.cancel()
        hintProgress = 1f
        if (hint) {
            hintAnimator = ValueAnimator.ofFloat(0f, 1f).apply {
                duration = 600L
                addUpdateListener {
                    hintProgress = it.animatedValue as Float
                    invalidate()
                }
                start()
            }
        }
        invalidate()
        requestLayout()
        if (autoHide)
            handler.postDelayed(fade, 1000L)
    }

    fun dismiss() {
        handler.removeCallbacks(fade)
        handler.removeCallbacks(finishFade)
        animate().cancel()
        markerAnimator?.cancel()
        hintAnimator?.cancel()
        visibility = GONE
        alpha = 1f
    }

    override fun onDetachedFromWindow() {
        dismiss()
        super.onDetachedFromWindow()
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val textHeight = textPaint.fontMetrics.run { bottom - top }
        val rowWidth = endpointPaint.measureText(minimumLabel) + endpointPaint.measureText(maximumLabel) +
            (40 + 18 * (TouchGestures.SPEEDS.size - 1)) * density
        val headerWidth = textPaint.measureText(label) +
            if (isLocked && lockIcon != null) lockIconSize + lockGap else 0f
        setMeasuredDimension(
            resolveSize(kotlin.math.ceil(max(rowWidth, headerWidth + 16 * density)).toInt(), widthMeasureSpec),
            resolveSize((40 * density + textHeight).toInt(), heightMeasureSpec)
        )
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val centerX = width / 2f
        val textTop = 8 * density
        val textBaseline = textTop - textPaint.fontMetrics.top
        if (isLocked && lockIcon != null) {
            val textWidth = textPaint.measureText(label)
            val totalWidth = lockIconSize + lockGap + textWidth
            val headerStartX = centerX - totalWidth / 2f
            val textCenterY = textBaseline + (textPaint.fontMetrics.ascent + textPaint.fontMetrics.descent) / 2f
            val iconLeft = headerStartX.roundToInt()
            val iconTop = (textCenterY - lockIconSize / 2f).roundToInt()
            lockIcon.setBounds(iconLeft, iconTop, iconLeft + lockIconSize, iconTop + lockIconSize)
            lockIcon.draw(canvas)
            canvas.drawText(label, headerStartX + lockIconSize + lockGap + textWidth / 2f, textBaseline, textPaint)
        } else {
            canvas.drawText(label, centerX, textBaseline, textPaint)
        }
        val y = height - 17 * density
        val minimumWidth = endpointPaint.measureText(minimumLabel)
        val maximumWidth = endpointPaint.measureText(maximumLabel)
        val spacing = minOf(18 * density,
            ((width - minimumWidth - maximumWidth - 40 * density) / (TouchGestures.SPEEDS.size - 1))
                .coerceAtLeast(0f))
        val span = spacing * (TouchGestures.SPEEDS.size - 1)
        val startX = (width - span - minimumWidth - maximumWidth - 16 * density) / 2 +
            minimumWidth + 8 * density
        val baseline = y - (endpointPaint.fontMetrics.ascent + endpointPaint.fontMetrics.descent) / 2
        endpointPaint.textAlign = Paint.Align.RIGHT
        canvas.drawText(minimumLabel, startX - 8 * density, baseline, endpointPaint)
        endpointPaint.textAlign = Paint.Align.LEFT
        canvas.drawText(maximumLabel, startX + span + 8 * density, baseline, endpointPaint)
        for (index in TouchGestures.SPEEDS.indices) {
            val distance = abs(index - selectedIndex).toFloat() / TouchGestures.SPEEDS.lastIndex
            val pulse = if (hintProgress < 1f && index != selectedIndex)
                max(0f, 1f - abs(hintProgress - distance) * 5f)
            else 0f
            val baseAlpha = if (TouchGestures.SPEEDS[index] == 1f) 112 else 80
            dotPaint.alpha = (baseAlpha + pulse * 100).toInt()
            canvas.drawCircle(startX + index * spacing, y, (3 + pulse) * density, dotPaint)
        }
        dotPaint.alpha = 255
        canvas.drawCircle(startX + markerPosition * spacing, y, 4.5f * density, dotPaint)
    }
}
