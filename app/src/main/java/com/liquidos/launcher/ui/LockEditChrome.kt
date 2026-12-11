package com.liquidos.launcher.ui

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.view.MotionEvent
import android.view.View
import kotlin.math.abs

/**
 * Lock Screen edit mode, drawn over the live Lock Screen like iOS: Cancel and Done pills at the top, outlines around the
 * date and the clock (tap the clock for Font & Color, the date to change its format) and a hint. Swiping sideways changes
 * this screen's wallpaper.
 */
class LockEditChrome(context: Context) : View(context) {
    var onCancel: () -> Unit = {}
    var onDone: () -> Unit = {}
    var onClock: () -> Unit = {}
    var onDate: () -> Unit = {}
    var onSwipe: (Int) -> Unit = {}
    /** Outlines in this view's coordinates; set by the overlay after it lays out the clock. */
    val dateBox = RectF(); val clockBox = RectF()
    var hint: String = "Swipe left or right to change the wallpaper"

    private val d = resources.displayMetrics.density
    private val p = Paint(Paint.ANTI_ALIAS_FLAG)
    private val cancel = RectF(); private val done = RectF()
    private var downX = 0f; private var downY = 0f

    override fun onDraw(c: Canvas) {
        val w = width.toFloat()
        cancel.set(14 * d, 40 * d, 14 * d + 76 * d, 72 * d); done.set(w - 14 * d - 64 * d, 40 * d, w - 14 * d, 72 * d)
        for ((r, t, hi) in listOf(Triple(cancel, "Cancel", false), Triple(done, "Done", true))) {
            p.style = Paint.Style.FILL; p.color = if (hi) 0xFF3A8DFF.toInt() else 0x59FFFFFF
            c.drawRoundRect(r, r.height() / 2, r.height() / 2, p)
            p.color = 0xFFFFFFFF.toInt(); p.textAlign = Paint.Align.CENTER; p.typeface = Fonts.bold; p.textSize = 13.5f * d
            c.drawText(t, r.centerX(), r.centerY() + 4.8f * d, p)
        }
        p.style = Paint.Style.STROKE; p.strokeWidth = 1.4f * d; p.color = 0x99FFFFFF.toInt()
        if (!dateBox.isEmpty) c.drawRoundRect(dateBox, 14 * d, 14 * d, p)
        if (!clockBox.isEmpty) { p.color = 0xBFFFFFFF.toInt(); c.drawRoundRect(clockBox, 24 * d, 24 * d, p) }
        p.style = Paint.Style.FILL; p.color = 0xB3FFFFFF.toInt(); p.textAlign = Paint.Align.CENTER; p.typeface = Fonts.regular; p.textSize = 11.5f * d
        c.drawText(hint, w / 2, height - 108 * d, p)
    }

    override fun onTouchEvent(e: MotionEvent): Boolean {
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> { downX = e.x; downY = e.y }
            MotionEvent.ACTION_UP -> {
                val dx = e.x - downX; val dy = e.y - downY
                if (abs(dx) > 70 * d && abs(dx) > abs(dy) * 1.6f) { Haptics.select(this); onSwipe(if (dx < 0) 1 else -1); return true }
                if (abs(dx) < 12 * d && abs(dy) < 12 * d) {
                    Haptics.tick(this)
                    when {
                        cancel.contains(e.x, e.y) -> onCancel()
                        done.contains(e.x, e.y) -> onDone()
                        clockBox.contains(e.x, e.y) -> onClock()
                        dateBox.contains(e.x, e.y) -> onDate()
                    }
                }
            }
        }
        return true
    }
}
