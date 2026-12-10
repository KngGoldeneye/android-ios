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
 * Pixel-drawn iOS status bar. Without a camera hole (the reference home-button iPhone) it is the classic layout: signal +
 * carrier + Wi-Fi on the left, a centred "9:52 PM" clock and the capsule battery on the right (all sized from the 750px capture).
 * With a camera hole / virtual island it keeps the Dynamic-Island layout: clock in the left ear, indicators in the right ear.
 * [ccStyle] is the Control Center strip: dots + carrier + Wi-Fi on the left, "3%" + battery on the right.
 */
class StatusBarView @JvmOverloads constructor(
    context: Context, attrs: AttributeSet? = null
) : View(context, attrs), SystemStateMonitor.Listener {

    var darkContent = false
        set(v) { field = v; invalidate() }
    /** Control Center status strip (carrier left, percentage + battery right) instead of the home status bar. */
    var ccStyle = false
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

    /** "SOS only" / "No SIM" / the operator, as iOS words it. */
    private fun carrierText(): String {
        val s = SystemStateMonitor
        return when {
            s.airplaneOn -> ""
            !s.hasSim -> "No SIM"
            s.carrier.isNotEmpty() -> s.carrier
            else -> "SOS only"
        }
    }

    /** Cellular signal as [dots] dots (Control Center) or rising bars (status bar); returns the width used. */
    private fun drawSignal(c: Canvas, x: Float, cy: Float, k: Float, dots: Boolean, fg: Int, dimFg: Int): Float {
        val s = SystemStateMonitor
        p.style = Paint.Style.FILL
        if (dots) {
            val d = 8f * k; val gap = 4.5f * k
            for (i in 0..3) {
                p.color = if (s.hasSim && s.cellularLevel > i) fg else dimFg
                c.drawCircle(x + d / 2 + i * (d + gap), cy, d / 2, p)
            }
            return 4 * d + 3 * gap
        }
        val bw = 6f * k; val gap = 3.2f * k; val mh = 19f * k
        for (i in 0..3) {
            val bh = mh * (0.38f + 0.2f * i)
            p.color = if (s.hasSim && s.cellularLevel > i) fg else dimFg
            r.set(x + i * (bw + gap), cy + mh / 2 - bh, x + i * (bw + gap) + bw, cy + mh / 2)
            c.drawRoundRect(r, bw * 0.3f, bw * 0.3f, p)
        }
        return 4 * bw + 3 * gap
    }

    /** The Wi-Fi fan, [wd] wide, with its baseline dot on the vertical centre line [cy]; returns [wd]. */
    private fun drawWifi(c: Canvas, x: Float, cy: Float, wd: Float, fg: Int): Float {
        val fanH = wd / 1.5f
        val fanCx = x + wd / 2f
        val fanBottom = cy + fanH * 0.55f
        arc.strokeWidth = fanH * 0.2f
        arc.color = fg
        for (i in 0..2) {
            val radius = fanH * (0.42f + 0.29f * i)
            r.set(fanCx - radius, fanBottom - radius, fanCx + radius, fanBottom + radius)
            c.drawArc(r, -135f, 90f, false, arc)
        }
        p.style = Paint.Style.FILL; p.color = fg
        r.set(fanCx - fanH * 0.27f, fanBottom - fanH * 0.27f, fanCx + fanH * 0.27f, fanBottom + fanH * 0.27f)
        c.drawArc(r, -135f, 90f, true, p)
        return wd
    }

    /** Capsule battery, [bw] x [bh] with its cap; the fill is clipped to the charge (with a minimum sliver, so 2% shows red). */
    private fun drawBatteryBody(c: Canvas, left: Float, cy: Float, bw: Float, bh: Float, k: Float, fg: Int) {
        val s = SystemStateMonitor
        val level = s.batteryLevel.coerceIn(0, 100)
        val bodyColor = if (darkContent) 0x66000000 else 0x99FFFFFF.toInt()
        val fillColor = when {
            s.charging -> 0xFF34C759.toInt()
            s.powerSave -> 0xFFFFCC00.toInt()
            level <= 20 -> 0xFFFF3B30.toInt()
            else -> fg
        }
        val rad = bh * 0.34f
        r.set(left, cy - bh / 2, left + bw, cy + bh / 2)
        p.style = Paint.Style.FILL
        p.color = bodyColor
        c.drawRoundRect(r, rad, rad, p)
        c.drawRoundRect(left + bw + 1.2f * k, cy - bh * 0.19f, left + bw + 1.2f * k + 3f * k, cy + bh * 0.19f, 1.5f * k, 1.5f * k, p)
        val fillRight = left + maxOf(bw * level / 100f, bh * 0.18f)
        c.save(); c.clipRect(left, 0f, fillRight, height.toFloat())
        p.color = fillColor; c.drawRoundRect(r, rad, rad, p)
        c.restore()
        if (s.charging) {
            val bs = bh * 0.72f; val bx = left + bw / 2f
            bolt.reset()
            bolt.moveTo(bx + bs * 0.1f, cy - bs * 0.55f); bolt.lineTo(bx - bs * 0.3f, cy + bs * 0.08f); bolt.lineTo(bx - bs * 0.05f, cy + bs * 0.08f)
            bolt.lineTo(bx - bs * 0.17f, cy + bs * 0.55f); bolt.lineTo(bx + bs * 0.25f, cy - bs * 0.1f); bolt.lineTo(bx - bs * 0.01f, cy - bs * 0.1f); bolt.close()
            p.color = 0xFF000000.toInt(); c.drawPath(bolt, p)
        }
    }

    /** Home status bar of a phone without a camera hole. Metrics are the 750px reference (k = width / 750). */
    private fun drawClassic(c: Canvas, w: Float, h: Float) {
        val s = SystemStateMonitor
        val k = w / 750f
        val fg = if (darkContent) 0xFF000000.toInt() else 0xFFFFFFFF.toInt()
        val dimFg = if (darkContent) 0x4D000000 else 0x66FFFFFF
        val cy = h / 2f
        // left: [signal] carrier [Wi-Fi]
        var x = 16f * k
        p.typeface = Fonts.regular; p.textAlign = Paint.Align.LEFT; p.letterSpacing = 0f; p.style = Paint.Style.FILL; p.color = fg
        if (s.airplaneOn) {
            Glyphs.draw(c, Glyphs.G.AIRPLANE, x + 11f * k, cy, 24f * k, fg); x += 30f * k
        } else {
            if (s.hasSim && s.cellularLevel > 0) x += drawSignal(c, x, cy, k, false, fg, dimFg) + 9f * k
            p.textSize = 23.5f * k
            val txt = carrierText()
            val fm = p.fontMetrics
            c.drawText(txt, x, cy - (fm.ascent + fm.descent) / 2f, p)
            x += p.measureText(txt) + 10f * k
        }
        if (s.wifiLevel >= 0) drawWifi(c, x, cy, 28f * k, fg)
        // centre: 9:52 PM
        if (showClock) {
            cal.timeInMillis = System.currentTimeMillis()
            val time = DateFormat.format(if (DateFormat.is24HourFormat(context)) "H:mm" else "h:mm a", cal).toString()
            p.color = fg; p.textSize = 22f * k; p.textAlign = Paint.Align.CENTER; p.typeface = Fonts.bold; p.letterSpacing = 0f
            val fm = p.fontMetrics
            c.drawText(time, w / 2f, cy - (fm.ascent + fm.descent) / 2f, p)
        }
        // right: battery, right edge 9px from the screen edge
        val bw = 44f * k; val bh = 23f * k
        val left = w - 9f * k - 4.2f * k - bw
        drawBatteryBody(c, left, cy, bw, bh, k, fg)
    }

    /** Control Center strip: ···· SOS only [Wi-Fi]   3% [battery]. */
    private fun drawCc(c: Canvas, w: Float, h: Float) {
        val s = SystemStateMonitor
        val k = w / 750f
        val fg = if (darkContent) 0xFF000000.toInt() else 0xFFFFFFFF.toInt()
        val dimFg = if (darkContent) 0x4D000000 else 0x66FFFFFF
        val cy = h / 2f
        var x = 100f * k
        p.style = Paint.Style.FILL; p.typeface = Fonts.regular; p.textAlign = Paint.Align.LEFT; p.letterSpacing = 0f; p.color = fg
        if (s.airplaneOn) {
            Glyphs.draw(c, Glyphs.G.AIRPLANE, x + 13f * k, cy, 28f * k, fg); x += 36f * k
        } else {
            x += drawSignal(c, x, cy, k, true, fg, dimFg) + 10f * k
            p.textSize = 26.5f * k
            val txt = carrierText()
            val fm = p.fontMetrics
            c.drawText(txt, x, cy - (fm.ascent + fm.descent) / 2f, p)
            x += p.measureText(txt) + 10f * k
        }
        if (s.wifiLevel >= 0) drawWifi(c, x, cy, 32f * k, fg)
        // right: percentage then the battery (cap ends 100px from the right edge)
        val bw = 48f * k; val bh = 25f * k
        val left = w - 100f * k - 4.2f * k - bw
        drawBatteryBody(c, left, cy, bw, bh, k, fg)
        p.color = fg; p.textAlign = Paint.Align.RIGHT; p.textSize = 27f * k; p.typeface = Fonts.regular; p.letterSpacing = 0f
        val fm = p.fontMetrics
        c.drawText(s.batteryLevel.coerceIn(0, 100).toString() + "%", left - 9f * k, cy - (fm.ascent + fm.descent) / 2f, p)
    }

    override fun onDraw(c: Canvas) {
        val w = width.toFloat(); val h = height.toFloat()
        if (h <= 0f) return
        if (ccStyle) { drawCc(c, w, h); return }
        if (!Island.active) { drawClassic(c, w, h); return }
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
        // Wi-Fi fan
        val fanCx = x + wifiW / 2f
        val fanBottom = cy + fanH * 0.5f
        arc.strokeWidth = fanH * 0.2f
        for (i in 0..2) {
            val radius = fanH * (0.42f + 0.29f * i)
            val active = s.wifiLevel >= i + 1 || (s.wifiLevel >= 0 && i == 0)
            arc.color = if (active) fg else dimFg
            r.set(fanCx - radius, fanBottom - radius, fanCx + radius, fanBottom + radius)
            c.drawArc(r, -135f, 90f, false, arc)
        }
        p.style = Paint.Style.FILL
        p.color = if (s.wifiLevel >= 0) fg else dimFg
        r.set(fanCx - fanH * 0.27f, fanBottom - fanH * 0.27f, fanCx + fanH * 0.27f, fanBottom + fanH * 0.27f)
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
