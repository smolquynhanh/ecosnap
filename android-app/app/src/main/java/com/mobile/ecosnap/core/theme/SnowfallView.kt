package com.mobile.ecosnap.core.theme

import android.animation.ValueAnimator
import android.os.Build
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.util.AttributeSet
import android.view.View
import kotlin.math.sin
import kotlin.random.Random

class SnowfallView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0,
) : View(context, attrs, defStyleAttr) {

    private data class Flake(
        var xFrac: Float,
        var yFrac: Float,
        val radiusDp: Float,
        val speedPerSec: Float,
        val driftAmpDp: Float,
        val driftFreq: Float,
        val phase: Float,
        val alpha: Int,
    )

    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        style = Paint.Style.FILL
    }

    private val flakes: List<Flake> = run {
        val rng = Random(20261225)
        List(26) {
            Flake(
                xFrac = rng.nextFloat(),
                yFrac = rng.nextFloat(),
                radiusDp = 1.4f + rng.nextFloat() * 2.4f,
                speedPerSec = 0.045f + rng.nextFloat() * 0.07f,
                driftAmpDp = 4f + rng.nextFloat() * 8f,
                driftFreq = 0.8f + rng.nextFloat() * 1.4f,
                phase = rng.nextFloat() * (Math.PI * 2.0).toFloat(),
                alpha = (95 + rng.nextInt(115)),
            )
        }
    }

    private var lastFrameNanos = 0L
    private var elapsedSec = 0f
    private var running = false

    private val ticker = object : Runnable {
        override fun run() {
            if (!running) return
            val now = System.nanoTime()
            if (lastFrameNanos != 0L) {
                val dt = ((now - lastFrameNanos) / 1_000_000_000f).coerceIn(0f, 0.05f)
                elapsedSec += dt
                for (f in flakes) {
                    f.yFrac += f.speedPerSec * dt
                    if (f.yFrac > 1.05f) {
                        f.yFrac = -0.05f
                    }
                }
            }
            lastFrameNanos = now
            invalidate()
            postDelayed(this, FRAME_INTERVAL_MS)
        }
    }

    init {
        isClickable = false
        isFocusable = false
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        updateAnimationState()
    }

    override fun onDetachedFromWindow() {
        stopAnimation()
        super.onDetachedFromWindow()
    }

    override fun onVisibilityChanged(changedView: View, visibility: Int) {
        super.onVisibilityChanged(changedView, visibility)
        updateAnimationState()
    }

    private fun updateAnimationState() {
        val shouldRun = isAttachedToWindow && isShown &&
            (Build.VERSION.SDK_INT < Build.VERSION_CODES.O || ValueAnimator.areAnimatorsEnabled())
        if (shouldRun && !running) {
            running = true
            lastFrameNanos = 0L
            postDelayed(ticker, FRAME_INTERVAL_MS)
        } else if (!shouldRun && running) {
            stopAnimation()
        }
    }

    companion object {
        private const val FRAME_INTERVAL_MS = 33L
    }

    private fun stopAnimation() {
        running = false
        removeCallbacks(ticker)
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0f || h <= 0f) return
        val density = resources.displayMetrics.density

        for (f in flakes) {
            val drift = sin((elapsedSec * f.driftFreq + f.phase).toDouble()).toFloat() * f.driftAmpDp * density
            val cx = (f.xFrac * w + drift).coerceIn(-10f, w + 10f)
            val cy = f.yFrac * h
            paint.alpha = f.alpha
            canvas.drawCircle(cx, cy, f.radiusDp * density, paint)
        }
    }
}
