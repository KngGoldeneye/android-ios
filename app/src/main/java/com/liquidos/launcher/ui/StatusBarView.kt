package com.liquidos.launcher.ui

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.text.format.DateFormat
import android.util.AttributeSet
import android.view.View
import com.liquidos.launcher.R
import com.liquidos.launcher.core.SystemStateMonitor
import java.util.Calendar

/**
 * Pixel-drawn iOS 27 status bar: bold tabular clock on the left; cellular bars, Wi-Fi fan and the
 * redesigned capsule battery (percentage inside, green charging / yellow Low Power / red low) on the right.
 */
class StatusBarView @JvmOverloads constructor(
    context: Context, attrs: AttributeSet? = null
) : View(context, attrs), SystemStateMonitor.Listener {

    var darkContent = false
        set(v) { field = v; invalidate() }
    /** Hide the clock (the lock screen shows its own big clock). */
    var showClock = true
        set(v) { field = v; invalidate() }

    private val p = Paint(Paint.ANTI_ALIAS_FLAG or Paint.SUBPIXEL_TEXT_FLAG)
    private val arc = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeCap = Paint.Cap.BUTT }
    private val r = RectF()
    private val bolt = Path()
    private val cal = Calendar.getInstance()

    init {
        if (attrs != null) {
            val a = context.obtainStyledAttributes(attrs, R.styleable.StatusBarView)
            darkContent = a.getBoolean(R.styleable.StatusBarView_sbDarkContent, false)
            a.recycle()
        }
        p.fontFeatureSettings = "tnum"
        p.typeface = Fonts.bold
    }

    override fun onAttachedToWindow() { super.onAttachedToWindow(); SystemStateMonitor.add(this) }
    override fun onDetachedFromWindow() { SystemStateMonitor.remove(this); super.onDetachedFromWindow() }
    override fun onSystemStateChanged() = invalidate()

    override fun onDraw(c: Canvas) {
        val w = width.toFloat(); val h = height.toFloat()
        if (h <= 0f) return
        val s = SystemStateMonitor
        val fg = if (darkContent) 0xFF000000.toInt() else 0xFFFFFFFF.toInt()
        val dimFg = if (darkContent) 0x4D000000 else 0x59FFFFFF
        val cy = h * 0.54f

        // ---- clock
        if (showClock) {
            cal.timeInMillis = System.currentTimeMillis()
            val time = DateFormat.format(if (DateFormat.is24HourFormat(context)) "H:mm" else "h:mm", cal).toString()
            p.color = fg; p.textSize = h * 0.53f; p.textAlign = Paint.Align.CENTER; p.typeface = Fonts.bold
            p.letterSpacing = -0.01f
            val fm = p.fontMetrics
            c.drawText(time, w * 0.1875f, cy - (fm.ascent + fm.descent) / 2f, p)
        }

        // ---- battery capsule (right aligned)
        val bh = h * 0.47f
        val bw = bh * 2.05f
        val capW = h * 0.06f
        val right = w - w * 0.045f - capW
        val left = right - bw
        r.set(left, cy - bh / 2, right, cy + bh / 2)
        val rad = bh * 0.32f
        val level = s.batteryLevel.coerceIn(0, 100)
        val fillColor = when {
            s.charging -> 0xFF34C759.toInt()
            s.powerSave -> 0xFFFFCC00.toInt()
            level <= 20 -> 0xFFFF3B30.toInt()
            else -> fg
        }
        p.color = dimFg; p.style = Paint.Style.FILL
        c.drawRoundRect(r, rad, rad, p)
        // cap
        p.color = dimFg
        c.drawRoundRect(right + h * 0.015f, cy - bh * 0.18f, right + capW, cy + bh * 0.18f, capW, capW, p)
        // level fill
        val fillRight = left + bw * level / 100f
        c.save()
        c.clipRect(left, 0f, fillRight, h)
        p.color = fillColor
        c.drawRoundRect(r, rad, rad, p)
        c.restore()
        // percentage inside: contrasting colour over the fill, foreground colour elsewhere
        p.textSize = bh * 0.78f; p.typeface = Fonts.bold; p.textAlign = Paint.Align.CENTER; p.letterSpacing = -0.03f
        val fm = p.fontMetrics
        val ty = cy - (fm.ascent + fm.descent) / 2f
        val label = level.toString()
        val onFill = if (fillColor == fg) (if (darkContent) 0xFFFFFFFF.toInt() else 0xFF000000.toInt()) else 0xFFFFFFFF.toInt()
        c.save(); c.clipRect(left, 0f, fillRight, h); p.color = onFill; c.drawText(label, r.centerX(), ty, p); c.restore()
        c.save(); c.clipRect(fillRight, 0f, w, h); p.color = fg; c.drawText(label, r.centerX(), ty, p); c.restore()
        var x = left - h * 0.22f
        if (s.charging) {
            val bs = bh * 0.9f
            bolt.reset()
            bolt.moveTo(x - bs * 0.15f, cy - bs * 0.55f)
            bolt.lineTo(x - bs * 0.55f, cy + bs * 0.08f)
            bolt.lineTo(x - bs * 0.3f, cy + bs * 0.08f)
            bolt.lineTo(x - bs * 0.42f, cy + bs * 0.55f)
            bolt.lineTo(x, cy - bs * 0.1f)
            bolt.lineTo(x - bs * 0.26f, cy - bs * 0.1f)
            bolt.close()
            p.color = fg; c.drawPath(bolt, p)
            x -= bs * 0.75f
        }

        // ---- Wi-Fi fan
        val fanH = h * 0.42f
        val fanCx = x - fanH * 0.7f
        val fanBottom = cy + fanH * 0.5f
        val stroke = fanH * 0.2f
        arc.strokeWidth = stroke
        for (i in 0..2) {
            val radius = fanH * (0.42f + 0.29f * i) + 0f
            val active = s.wifiLevel >= i + 1 || (s.wifiLevel >= 0 && i == 0)
            arc.color = if (active) fg else dimFg
            r.set(fanCx - radius, fanBottom - radius, fanCx + radius, fanBottom + radius)
            c.drawArc(r, -135f, 90f, false, arc)
        }
        p.color = if (s.wifiLevel >= 0) fg else dimFg
        r.set(fanCx - fanH * 0.27f, fanBottom - fanH * 0.27f, fanCx + fanH * 0.27f, fanBottom + fanH * 0.27f)
        c.drawArc(r, -135f, 90f, true, p)
        x = fanCx - fanH * 1.05f
        if (!s.wifiEnabled || s.wifiLevel < 0) x = fanCx - fanH * 1.05f

        // ---- cellular bars / airplane
        if (s.airplaneOn) {
            p.color = fg; p.textSize = h * 0.5f; p.textAlign = Paint.Align.RIGHT; p.typeface = Fonts.regular
            c.drawText("✈", x, ty, p)
        } else {
            val barW = h * 0.1f
            val gap = h * 0.055f
            val maxH = h * 0.4f
            var bx = x - (barW * 4 + gap * 3)
            for (i in 0..3) {
                val bhh = maxH * (0.34f + 0.22f * i)
                p.color = if (s.hasSim && s.cellularLevel > i) fg else dimFg
                r.set(bx, cy + maxH / 2 - bhh, bx + barW, cy + maxH / 2)
                c.drawRoundRect(r, barW * 0.35f, barW * 0.35f, p)
                bx += barW + gap
            }
        }
    }
}
