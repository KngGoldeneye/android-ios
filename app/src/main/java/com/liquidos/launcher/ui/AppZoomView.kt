package com.liquidos.launcher.ui

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.view.View
import androidx.dynamicanimation.animation.FloatPropertyCompat
import androidx.dynamicanimation.animation.SpringAnimation

/**
 * The iOS app launch / return transition: the tapped icon's rounded square grows to fill the screen (tinted with the
 * app's own colour, since the launcher can't see the app's window), the icon fades out as it grows, and on return the
 * same shape shrinks back into the icon's slot on the Home Screen.
 *
 * [progress] 0 = exactly over the icon, 1 = full screen. It is driven by a spring ([Springs.APP_OPEN] / [Springs.APP_CLOSE]);
 * with Reduce Motion on the view isn't used at all (the caller skips it).
 */
class AppZoomView(context: Context) : View(context) {
    private val from = RectF()
    private val cur = RectF()
    private var icon: Bitmap? = null
    private var color = Color.BLACK
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val ip = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private var iconCorner = 0f
    private var screenCorner = 0f
    private var closing = false
    private var endCallback: (() -> Unit)? = null

    var progress = 0f
        set(v) { field = v; invalidate() }

    private val spring = SpringAnimation(this, object : FloatPropertyCompat<AppZoomView>("zoom") {
        override fun getValue(o: AppZoomView) = o.progress
        override fun setValue(o: AppZoomView, v: Float) { o.progress = v }
    }).apply {
        setMinimumVisibleChange(0.002f)
        addEndListener { _, canceled, _, _ ->
            if (canceled) return@addEndListener
            if (closing) { visibility = GONE; progress = 0f }
            endCallback?.invoke(); endCallback = null
        }
    }

    init { visibility = GONE; isClickable = false; isFocusable = false }

    private fun prepare(src: RectF, bmp: Bitmap?) {
        from.set(src); icon = bmp
        color = if (bmp != null) averageColor(bmp) else Color.BLACK
        iconCorner = src.width() * 0.225f
        screenCorner = context.dp(10f)
    }

    /** Grow from [src] (the icon's bounds on screen) to full screen. */
    fun open(src: RectF, bmp: Bitmap?, done: (() -> Unit)? = null) {
        prepare(src, bmp); closing = false; endCallback = done
        spring.cancel(); progress = 0f; visibility = VISIBLE
        spring.spring = Springs.force(Springs.APP_OPEN)
        spring.animateToFinalPosition(1f)
    }

    /** Shrink from full screen back into [dst]. */
    fun close(dst: RectF, bmp: Bitmap?, done: (() -> Unit)? = null) {
        prepare(dst, bmp); closing = true; endCallback = done
        spring.cancel(); progress = 1f; visibility = VISIBLE
        spring.spring = Springs.force(Springs.APP_CLOSE)
        spring.animateToFinalPosition(0f)
    }

    /** Remove instantly (the app's own window has appeared). */
    fun hideNow() { spring.cancel(); endCallback = null; visibility = GONE; progress = 0f }

    override fun onDraw(c: Canvas) {
        val w = width.toFloat(); val h = height.toFloat()
        val p = progress.coerceIn(0f, 1.05f)
        cur.set(from.left * (1f - p), from.top * (1f - p), from.right + (w - from.right) * p, from.bottom + (h - from.bottom) * p)
        val r = iconCorner + (screenCorner - iconCorner) * p.coerceAtMost(1f)
        // the launch colour fades in under the icon's own artwork so there's no flash of flat colour at the start
        val colourAlpha = (p * 3f).coerceIn(0f, 1f)
        fill.color = (color and 0xFFFFFF) or ((255 * colourAlpha).toInt() shl 24)
        c.drawRoundRect(cur, r, r, fill)
        icon?.let { b ->
            // the icon itself keeps its size and fades as the screen takes over
            val a = ((1f - p * 1.8f).coerceIn(0f, 1f) * 255).toInt()
            if (a > 0) {
                ip.alpha = a
                val s = from.width()
                val cx = cur.centerX(); val cy = cur.centerY()
                c.drawBitmap(b, null, RectF(cx - s / 2f, cy - s / 2f, cx + s / 2f, cy + s / 2f), ip)
            }
        }
    }

    private fun averageColor(b: Bitmap): Int {
        // 8x8 sample, ignoring transparent pixels; darkened a little so it reads as an app's launch screen
        val s = Bitmap.createScaledBitmap(b, 8, 8, true)
        var r = 0L; var g = 0L; var bl = 0L; var n = 0L
        for (y in 0 until 8) for (x in 0 until 8) {
            val px = s.getPixel(x, y)
            if (Color.alpha(px) < 128) continue
            r += Color.red(px); g += Color.green(px); bl += Color.blue(px); n++
        }
        if (s !== b) s.recycle()
        if (n == 0L) return Color.BLACK
        return Color.rgb((r / n * 0.9f).toInt(), (g / n * 0.9f).toInt(), (bl / n * 0.9f).toInt())
    }
}
