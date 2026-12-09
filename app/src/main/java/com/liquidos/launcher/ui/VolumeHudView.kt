package com.liquidos.launcher.ui

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.view.View

/**
 * iOS volume HUD: a slim glass pill on the left edge whose white fill rises with the level.
 * Shown by MainActivity when a volume key is pressed (replaces Android's volume panel while the launcher is on screen).
 */
class VolumeHudView(context: Context) : LiquidGlassView(context) {
    var level = 0.5f
        set(v) { field = v.coerceIn(0f, 1f); invalidate() }
    /** Called while the user drags the pill. */
    var onLevel: ((Float) -> Unit)? = null
    private val p = Paint(Paint.ANTI_ALIAS_FLAG)
    private val clip = Path()
    private val hide = Runnable { animate().alpha(0f).translationX(-width * 0.4f).setDuration(220).withEndAction { visibility = View.GONE }.start() }

    init { glassStyle = STYLE_DARK; visibility = View.GONE; alpha = 0f; isClickable = true }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        cornerRadius = w * 0.5f
        super.onSizeChanged(w, h, oldw, oldh)
        clip.reset(); clip.addRoundRect(RectF(0f, 0f, w.toFloat(), h.toFloat()), w * 0.5f, w * 0.5f, Path.Direction.CW)
    }

    fun show(newLevel: Float) {
        level = newLevel
        removeCallbacks(hide)
        if (visibility != View.VISIBLE) { visibility = View.VISIBLE; translationX = -width * 0.4f; alpha = 0f }
        animate().cancel()
        animate().alpha(1f).translationX(0f).setDuration(160).start()
        invalidateGlass()
        postDelayed(hide, 1600)
    }

    @android.annotation.SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(e: android.view.MotionEvent): Boolean {
        when (e.actionMasked) {
            android.view.MotionEvent.ACTION_DOWN, android.view.MotionEvent.ACTION_MOVE -> {
                removeCallbacks(hide)
                parent?.requestDisallowInterceptTouchEvent(true)
                level = 1f - e.y / height
                onLevel?.invoke(level)
            }
            android.view.MotionEvent.ACTION_UP, android.view.MotionEvent.ACTION_CANCEL -> postDelayed(hide, 1600)
        }
        return true
    }

    override fun onDraw(c: Canvas) {
        super.onDraw(c)
        val w = width.toFloat(); val h = height.toFloat()
        c.save(); c.clipPath(clip)
        p.color = 0xF2FFFFFF.toInt()
        c.drawRect(0f, h * (1f - level), w, h, p)
        c.restore()
        val gy = h - w * 0.62f
        val over = level * h > h - gy + w * 0.3f
        Glyphs.draw(c, Glyphs.G.SPEAKER, w / 2, gy, w * 0.5f, if (over) 0xFF6D6D72.toInt() else 0xFFFFFFFF.toInt())
        if (level <= 0.001f) {
            p.color = if (over) 0xFF6D6D72.toInt() else 0xFFFFFFFF.toInt(); p.style = Paint.Style.STROKE; p.strokeWidth = w * 0.06f; p.strokeCap = Paint.Cap.ROUND
            c.drawLine(w * 0.3f, gy - w * 0.28f, w * 0.7f, gy + w * 0.28f, p); p.style = Paint.Style.FILL
        }
    }
}
