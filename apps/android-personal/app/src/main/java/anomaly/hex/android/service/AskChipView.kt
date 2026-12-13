package anomaly.hex.android.service

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.os.SystemClock
import android.view.View
import kotlin.math.sin

/**
 * The second overlay button: one tap asks OpenCode what to say or do. It is a
 * separate window from the dictation bubble, so it is added only when OpenCode
 * is set up and the bubble is already showing; the dictation bubble itself is
 * untouched.
 */
class AskChipView(
    context: Context,
    private val listener: Listener,
) : View(context) {
    enum class Mode { Idle, Listening, Busy }

    interface Listener {
        fun onAskTap()
    }

    var mode: Mode = Mode.Idle
        set(value) {
            field = value
            contentDescription = when (value) {
                Mode.Idle -> "Ask OpenCode"
                Mode.Listening -> "Listening for OpenCode"
                Mode.Busy -> "Asking OpenCode"
            }
            invalidate()
        }

    private val density = resources.displayMetrics.density
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xEE17191D.toInt() }
    private val border = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 1f * density
        color = 0x33FFFFFF
    }
    private val ink = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFFEDEDF2.toInt() }
    private val warm = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFFFF9F0A.toInt() }
    private val label = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.CENTER
        textSize = 11f * density
        typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
    }
    private val dot = Paint(Paint.ANTI_ALIAS_FLAG)
    private val bounds = RectF()

    init {
        isClickable = true
        isFocusable = false
        contentDescription = "Ask OpenCode"
        setOnClickListener { listener.onAskTap() }
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        setMeasuredDimension(
            (WIDTH_DP * density).toInt(),
            (HEIGHT_DP * density).toInt(),
        )
    }

    override fun onDraw(canvas: Canvas) {
        val radius = 11f * density
        bounds.set(1f, 1f, width - 1f, height - 1f)
        canvas.drawRoundRect(bounds, radius, radius, fill)
        canvas.drawRoundRect(bounds, radius, radius, border)

        val cx = width / 2f
        val cy = height / 2f
        when (mode) {
            Mode.Idle -> {
                label.color = ink.color
                dot.color = warm.color
                canvas.drawCircle(10f * density, cy, 2.4f * density, dot)
                canvas.drawText("ask", cx + 5f * density, cy + 4f * density, label)
            }

            Mode.Listening -> {
                label.color = warm.color
                dot.color = warm.color
                canvas.drawCircle(10f * density, cy, 2.4f * density, dot)
                canvas.drawText("ask", cx + 5f * density, cy + 4f * density, label)
            }

            Mode.Busy -> {
                dot.color = ink.color
                val phase = (SystemClock.uptimeMillis() % 1000L) / 1000.0 * 2.0 * Math.PI
                for (index in 0 until 3) {
                    val alpha = 0.3 + 0.7 * ((sin(phase + index * 0.9) + 1.0) / 2.0)
                    dot.alpha = (alpha * 255).toInt()
                    canvas.drawCircle(
                        cx + (index - 1) * 8f * density,
                        cy,
                        2.8f * density,
                        dot,
                    )
                }
                dot.alpha = 255
                postInvalidateDelayed(80)
            }
        }
    }

    companion object {
        const val WIDTH_DP = 52
        const val HEIGHT_DP = 34
    }
}
