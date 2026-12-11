package com.liquidos.launcher.ui

import android.animation.ValueAnimator
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.view.View
import android.view.animation.OvershootInterpolator
import com.liquidos.launcher.core.Prefs

/**
 * Notification badges drawn on app icons: the red iOS capsule with a white number, or a small red dot
 * (Settings → Notifications → Badges). One implementation shared by the Home Screen, folders and Spotlight tiles.
 */
object Badges {
    private val rect = RectF()

    /** [count] 0 draws nothing. [pop] 0..1.2 scales the badge for the "pop in" animation. */
    fun draw(c: Canvas, p: Paint, count: Int, iconLeft: Float, iconTop: Float, iconSize: Float, pop: Float = 1f) {
        if (count <= 0 || pop <= 0f) return
        val dots = Prefs.badgeStyle == 1
        val r = iconSize * (if (dots) 0.085f else 0.15f)
        val cx = iconLeft + iconSize - r * (if (dots) 0.35f else 0.6f)
        val cy = iconTop + r * (if (dots) 0.35f else 0.6f)
        c.save()
        c.scale(pop, pop, cx, cy)
        // soft contact shadow so the badge reads on light and dark icons alike
        p.style = Paint.Style.FILL
        p.color = 0x33000000; c.drawCircle(cx, cy + r * 0.12f, r * 1.04f, p)
        p.color = 0xFFFF3B30.toInt()
        if (dots) {
            c.drawCircle(cx, cy, r, p)
        } else {
            val text = if (count > 99) "99+" else count.toString()
            p.textSize = r * 1.15f; p.typeface = Fonts.medium; p.textAlign = Paint.Align.CENTER
            val tw = maxOf(r * 2, p.measureText(text) + r)
            rect.set(cx - tw / 2, cy - r, cx + tw / 2, cy + r)
            c.drawRoundRect(rect, r, r, p)
            p.color = 0xFFFFFFFF.toInt()
            val fm = p.fontMetrics
            c.drawText(text, cx, cy - (fm.ascent + fm.descent) / 2, p)
        }
        c.restore()
    }

    /** Drives a view's badge "pop": scale 0 → 1 with a small overshoot, like a new iOS badge. */
    class Pop(private val view: View) {
        var value = 1f; private set
        private var anim: ValueAnimator? = null
        fun start() {
            anim?.cancel()
            if (Prefs.reduceMotion) { value = 1f; view.invalidate(); return }
            anim = ValueAnimator.ofFloat(0f, 1f).apply {
                duration = 320; interpolator = OvershootInterpolator(2.4f)
                addUpdateListener { value = it.animatedValue as Float; view.invalidate() }
                start()
            }
        }
        fun cancel() { anim?.cancel(); value = 1f }
    }
}
