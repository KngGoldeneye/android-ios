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
        // everything is sized from the screen WIDTH (like iOS points) so a tall camera-hole status bar can't blow it up,
        // and centred on the Dynamic Island so the clock / indicators sit in the two "ears" either side of it
        val isl = Island.rect(w)
        val cy = if (isl.centerY() > h) h * 0.5f else isl.centerY()
        val earL = isl.left / 2f
        val earR = (isl.right + w) / 2f
        val ts = w * 0.0465f     // clock text
        val bh = w * 0.034f      // battery height
        val bw = bh * 2.1f
        val capW = bh * 0.14f
        val gap = w * 0.014f

        // ---- clock (left ear)
        if (showClock) {
            cal.timeInMillis = System.currentTimeMillis()
            val time = DateFormat.format(if (DateFormat.is24HourFormat(context)) "H:mm" else "h:mm", cal).toString()
            p.color = fg; p.textSize = ts; p.textAlign = Paint.Align.CENTER; p.typeface = Fonts.bold; p.letterSpacing = -0.01f
            val fm = p.fontMetrics
            c.drawText(time, earL, cy - (fm.ascent + fm.descent) / 2f, p)
        }

        // ---- right ear group: cellular · Wi-Fi · battery, measured then centred
        val barW = w * 0.0105f; val barGap = w * 0.0055f; val maxH = w * 0.03f
        val cellW = barW * 4 + barGap * 3
        val fanH = w * 0.032f
        val wifiW = fanH * 1.5f
        val boltW = if (s.charging) bh * 0.8f else 0f
        val total = cellW + gap + wifiW + gap + boltW + bw + capW
        var x = (earR - total / 2f).coerceAtLeast(isl.right + gap)
        // cellular / airplane
        if (s.airplaneOn) {
            Glyphs.draw(c, Glyphs.G.AIRPLANE, x + cellW / 2f, cy, bh * 1.25f, fg)
        } else {
            for (i in 0..3) {
                val bhh = maxH * (0.34f + 0.22f * i)
                p.style = Paint.Style.FILL
                p.color = if (s.hasSim && s.cellularLevel > i) fg else dimFg
                r.set(x + i * (barW + barGap), cy + maxH / 2 - bhh, x + i * (barW + barGap) + barW, cy + maxH / 2)
                c.drawRoundRect(r, barW * 0.35f, barW * 0.35f, p)
            }
        }
        x += cellW + gap
        // Wi-Fi fan (iOS 27): a pie wedge at the point plus two thick, round-ended bands, 90 degrees wide
        val fanCx = x + wifiW / 2f
        val apexY = cy + fanH * 0.5f
        val t = fanH * 0.17f; val gp = fanH * 0.115f
        arc.strokeWidth = t; arc.strokeCap = Paint.Cap.ROUND
        for (i in 1..2) {
            val radius = fanH - t / 2f - (2 - i) * (t + gp) - 0f
            val active = s.wifiLevel >= i + 1
            arc.color = if (active) fg else dimFg
            r.set(fanCx - radius, apexY - radius, fanCx + radius, apexY + radius)
            c.drawArc(r, -135f, 90f, false, arc)
        }
        val rs = fanH - 2 * (t + gp) - fanH * 0.06f
        p.style = Paint.Style.FILL; p.color = if (s.wifiLevel >= 0) fg else dimFg
        r.set(fanCx - rs, apexY - rs, fanCx + rs, apexY + rs)
        c.drawArc(r, -135f, 90f, true, p)
        x += wifiW + gap
        // charging bolt
        if (s.charging) {
            val bs = bh * 0.9f; val bx = x + boltW * 0.55f
            bolt.reset()
            bolt.moveTo(bx + bs * 0.1f, cy - bs * 0.55f); bolt.lineTo(bx - bs * 0.3f, cy + bs * 0.08f); bolt.lineTo(bx - bs * 0.05f, cy + bs * 0.08f)
            bolt.lineTo(bx - bs * 0.17f, cy + bs * 0.55f); bolt.lineTo(bx + bs * 0.25f, cy - bs * 0.1f); bolt.lineTo(bx - bs * 0.01f, cy - bs * 0.1f); bolt.close()
            p.color = fg; c.drawPath(bolt, p)
            x += boltW
        }
        // battery capsule with the percentage inside
        val left = x; val right = x + bw
        r.set(left, cy - bh / 2, right, cy + bh / 2)
        val rad = bh * 0.32f
        val level = s.batteryLevel.coerceIn(0, 100)
        val fillColor = when {
            s.charging -> 0xFF34C759.toInt()
            s.powerSave -> 0xFFFFCC00.toInt()
            level <= 20 -> 0xFFFF3B30.toInt()
            else -> fg
        }
        p.color = dimFg
        c.drawRoundRect(r, rad, rad, p)
        c.drawRoundRect(right + bh * 0.06f, cy - bh * 0.18f, right + capW, cy + bh * 0.18f, capW, capW, p)
        val fillRight = left + bw * level / 100f
        c.save(); c.clipRect(left, 0f, fillRight, h); p.color = fillColor; c.drawRoundRect(r, rad, rad, p); c.restore()
        p.textSize = bh * 0.74f; p.typeface = Fonts.bold; p.textAlign = Paint.Align.CENTER; p.letterSpacing = -0.03f
        val fm = p.fontMetrics
        val ty = cy - (fm.ascent + fm.descent) / 2f
        val label = level.toString()
        val onFill = if (fillColor == fg) (if (darkContent) 0xFFFFFFFF.toInt() else 0xFF000000.toInt()) else 0xFFFFFFFF.toInt()
        c.save(); c.clipRect(left, 0f, fillRight, h); p.color = onFill; c.drawText(label, r.centerX(), ty, p); c.restore()
        c.save(); c.clipRect(fillRight, 0f, w, h); p.color = fg; c.drawText(label, r.centerX(), ty, p); c.restore()
        p.letterSpacing = 0f
    }
}
