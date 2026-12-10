package com.liquidos.launcher.ui

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.text.TextPaint
import android.view.View

/**
 * The "Silent Mode / On" (and "Ring / On") banner iOS drops from the top when the ringer switch flips: a 394 x 99px glass pill
 * (on the 750px reference) with a red slashed bell on the left and two centred translucent lines of text.
 */
class RingerHudView(context: Context) : LiquidGlassView(context) {
    private var silent = true
    private val p = Paint(Paint.ANTI_ALIAS_FLAG)
    private val tp = TextPaint(Paint.ANTI_ALIAS_FLAG or Paint.SUBPIXEL_TEXT_FLAG)
    private val hide = Runnable {
        animate().alpha(0f).translationY(-height * 0.6f).setDuration(240).withEndAction { visibility = View.GONE }.start()
    }

    init { glassStyle = STYLE_DARK; visibility = View.GONE; alpha = 0f }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        cornerRadius = h / 2f
        super.onSizeChanged(w, h, oldw, oldh)
    }

    fun show(isSilent: Boolean) {
        silent = isSilent
        removeCallbacks(hide)
        animate().cancel()
        if (visibility != View.VISIBLE) { visibility = View.VISIBLE; translationY = -height * 0.6f; alpha = 0f }
        animate().alpha(1f).translationY(0f).setDuration(260).start()
        invalidate(); invalidateGlass()
        postDelayed(hide, 2200)
    }

    override fun onDraw(c: Canvas) {
        super.onDraw(c)
        val k = width / 394f
        val cy = height / 2f
        // bell at x=50 (reference: centre 228 of a pill starting at 178), slashed and red in silent mode
        val bx = 50f * k
        val col = if (silent) 0xFFFF453A.toInt() else 0xCCFFFFFF.toInt()
        Glyphs.draw(c, Glyphs.G.BELL, bx, cy, 42f * k, col)
        if (silent) {
            p.color = col; p.style = Paint.Style.STROKE; p.strokeWidth = 4.2f * k; p.strokeCap = Paint.Cap.ROUND
            c.drawLine(bx - 17f * k, cy - 20f * k, bx + 17f * k, cy + 21f * k, p)
            p.style = Paint.Style.FILL
        }
        tp.textAlign = Paint.Align.CENTER; tp.typeface = Fonts.medium; tp.textSize = 26f * k; tp.color = 0x99FFFFFF.toInt()
        c.drawText(if (silent) "Silent Mode" else "Ring", width / 2f, cy - 7f * k, tp)
        c.drawText(if (silent) "On" else "On", width / 2f, cy + 26f * k, tp)
    }
}
