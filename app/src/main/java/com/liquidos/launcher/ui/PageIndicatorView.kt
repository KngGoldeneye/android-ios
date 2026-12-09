package com.liquidos.launcher.ui

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.view.View
import kotlin.math.abs

/**
 * iOS 16+ page control: a small glass "Search" pill at rest that morphs into page dots while
 * swiping. Tapping it opens Spotlight.
 */
class PageIndicatorView(context: Context) : View(context), GlassSampler {
    var pageCount = 1
        set(v) { field = v; invalidate() }
    var position = 0f
        set(v) { field = v; showDots(); invalidate() }
    var dotSize = dp(6f)
    private val p = Paint(Paint.ANTI_ALIAS_FLAG)
    private val glass = GlassPainter(this)
    private val path = Path()
    private val rect = RectF()
    private var dotsAlpha = 0f
    private val fade = ValueAnimator.ofFloat(0f, 1f).apply {
        duration = 260
        addUpdateListener { dotsAlpha = it.animatedValue as Float; invalidate() }
    }
    private val hideDots = Runnable { fade.setFloatValues(dotsAlpha, 0f); fade.start() }

    fun showDots() {
        removeCallbacks(hideDots)
        if (dotsAlpha < 1f && !fade.isRunning) { fade.setFloatValues(dotsAlpha, 1f); fade.start() }
        postDelayed(hideDots, 1200)
    }

    override fun onDraw(c: Canvas) {
        val cx = width / 2f; val cy = height / 2f
        val gap = dotSize * 1.35f
        val dotsW = pageCount * dotSize + (pageCount - 1) * gap
        p.textSize = height * 0.36f; p.typeface = Fonts.medium
        val searchW = p.measureText("Search") + height * 0.9f
        val pillW = dotsW + dotSize * 3 + (searchW - dotsW - dotSize * 3) * (1f - dotsAlpha)
        val pillH = height * 0.66f
        rect.set(cx - pillW / 2, cy - pillH / 2, cx + pillW / 2, cy + pillH / 2)
        path.reset(); path.addRoundRect(rect, pillH / 2, pillH / 2, Path.Direction.CW)
        glass.draw(c, path, height.toFloat())

        // "Search" label with a magnifier
        if (dotsAlpha < 1f) {
            p.color = ((1f - dotsAlpha) * 235).toInt() shl 24 or 0xFFFFFF
            p.textAlign = Paint.Align.LEFT
            val tw = p.measureText("Search")
            val total = tw + height * 0.34f
            val sx = cx - total / 2
            val r = height * 0.09f
            p.style = Paint.Style.STROKE; p.strokeWidth = height * 0.04f
            c.drawCircle(sx + r, cy - r * 0.3f, r, p)
            c.drawLine(sx + r * 1.7f, cy + r * 0.4f, sx + r * 2.4f, cy + r * 1.1f, p)
            p.style = Paint.Style.FILL
            val fm = p.fontMetrics
            c.drawText("Search", sx + height * 0.34f, cy - (fm.ascent + fm.descent) / 2, p)
        }
        if (dotsAlpha > 0f) {
            var x = cx - dotsW / 2 + dotSize / 2
            for (i in 0 until pageCount) {
                val d = 1f - abs(position - i).coerceAtMost(1f)
                val a = (0x66 + (0xFF - 0x66) * d) * dotsAlpha
                p.color = (a.toInt() shl 24) or 0xFFFFFF
                c.drawCircle(x, cy, dotSize / 2, p)
                x += dotSize + gap
            }
        }
    }
}
