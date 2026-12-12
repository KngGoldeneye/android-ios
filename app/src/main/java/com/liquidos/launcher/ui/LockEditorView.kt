package com.liquidos.launcher.ui

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.SweepGradient
import android.view.MotionEvent
import android.view.View
import com.liquidos.launcher.core.FocusManager
import com.liquidos.launcher.core.Prefs

/**
 * The iOS "Font & Color" sheet of the Lock Screen editor: a header (globe = tall / regular numerals, title, right icon =
 * glass / solid), a row of font tiles that scrolls sideways, a row of colour circles and a strength slider.
 * Edits write straight to [Prefs] so the live clock behind the sheet updates as you tap.
 */
class LockEditorView(context: Context) : View(context), GlassSampler {
    var onChange: () -> Unit = {}
    var onDone: () -> Unit = {}

    private val glass = GlassPainter(this)
    private val path = Path()
    private val p = Paint(Paint.ANTI_ALIAS_FLAG)
    private val d = resources.displayMetrics.density
    private val hits = ArrayList<Pair<RectF, () -> Unit>>()
    private val colors = intArrayOf(0xFFFFFFFF.toInt(), 0xFF8EE0FF.toInt(), 0xFFB9C8FF.toInt(), 0xFFE0B8FF.toInt(), 0xFFFF8CE0.toInt(), 0xFFFFD60A.toInt(), 0xFFFF9F0A.toInt(), 0xFFFF375F.toInt(), 0xFF30D158.toInt())
    private val slider = RectF()
    private var sliding = false
    private var fontScroll = 0f
    private var downX = 0f; private var downY = 0f; private var scrolling = false
    private val fontRow = RectF()

    private fun fontFor(i: Int) = when (i) { 0 -> Fonts.thin; 1 -> Fonts.light; 3 -> Fonts.medium; 4 -> Fonts.bold; else -> Fonts.regular }

    fun desiredHeight() = (238 * d).toInt()

    private fun set(block: () -> Unit) { block(); onChange(); invalidate() }

    /** The colour the slider track and selection ring use. */
    private fun accent(): Int = when (val c = Prefs.clockColor) { Prefs.CLOCK_GLASS -> 0xFFB8E4FF.toInt(); Prefs.CLOCK_WALLPAPER -> com.liquidos.launcher.core.GlassEngine.accentLight; else -> c }

    override fun onDraw(c: Canvas) {
        hits.clear()
        val w = width.toFloat(); val h = height.toFloat()
        path.reset(); val r = 26 * d
        path.addRoundRect(RectF(0f, 0f, w, h + r), floatArrayOf(r, r, r, r, 0f, 0f, 0f, 0f), Path.Direction.CW)
        glass.draw(c, path, h, dark = true)
        val m = 16 * d
        // header: globe | Font & Color | glass-or-solid icon
        val g = RectF(m, 10 * d, m + 32 * d, 42 * d)
        drawGlobe(c, g.centerX(), g.centerY(), 10 * d, if (Prefs.clockTall) 0xFFFFFFFF.toInt() else 0x99FFFFFF.toInt())
        hits.add(g to { set { Prefs.clockTall = !Prefs.clockTall } })
        // thin / thick highlight: a ring drawn with the rim's thickness; tap to switch
        val rb = RectF(g.right + 6 * d, 10 * d, g.right + 38 * d, 42 * d)
        p.style = Paint.Style.STROKE; p.strokeWidth = (if (Prefs.clockThickRim) 3.4f else 1.4f) * d; p.color = 0xFFFFFFFF.toInt()
        c.drawCircle(rb.centerX(), rb.centerY(), 8 * d, p)
        hits.add(rb to { set { Prefs.clockThickRim = !Prefs.clockThickRim } })
        p.textAlign = Paint.Align.CENTER; p.typeface = Fonts.medium; p.textSize = 15 * d; p.color = 0xFFFFFFFF.toInt(); p.style = Paint.Style.FILL
        c.drawText("Font & Color", w / 2, 32 * d, p)
        val ic = RectF(w - m - 32 * d, 10 * d, w - m, 42 * d)
        p.style = Paint.Style.STROKE; p.strokeWidth = 1.6f * d; p.color = if (Prefs.clockColor == Prefs.CLOCK_GLASS) 0xFFFFFFFF.toInt() else 0x99FFFFFF.toInt()
        c.drawRoundRect(RectF(ic.centerX() - 9 * d, ic.centerY() - 6 * d, ic.centerX() + 9 * d, ic.centerY() + 6 * d), 3 * d, 3 * d, p)
        c.drawLine(ic.centerX() - 9 * d, ic.centerY() - 1.5f * d, ic.centerX() + 9 * d, ic.centerY() - 1.5f * d, p)
        hits.add(ic to { set { Prefs.clockColor = if (Prefs.clockColor == Prefs.CLOCK_GLASS) 0xFFFFFFFF.toInt() else Prefs.CLOCK_GLASS } })
        p.style = Paint.Style.FILL
        // Done is a quiet text button under the right icon's row (iOS closes the sheet by tapping outside; we also allow this)
        // font tiles: scrolls sideways
        val top = 54 * d; val th = 62 * d; val tw = (w - 2 * m) / 3.6f; val gap = 10 * d
        fontRow.set(0f, top, w, top + th)
        val total = 5 * tw + 4 * gap
        fontScroll = fontScroll.coerceIn(0f, (total - (w - 2 * m)).coerceAtLeast(0f))
        c.save(); c.clipRect(0f, top - 4 * d, w, top + th + 4 * d)
        for (i in 0..4) {
            val x = m + i * (tw + gap) - fontScroll
            val rr = RectF(x, top, x + tw, top + th)
            val sel = Prefs.clockWeight == i
            if (sel) { p.style = Paint.Style.STROKE; p.strokeWidth = 1.8f * d; p.color = 0xCCFFFFFF.toInt(); c.drawRoundRect(rr, 12 * d, 12 * d, p); p.style = Paint.Style.FILL }
            p.typeface = fontFor(i); p.textSize = 34 * d; p.color = 0xFFFFFFFF.toInt(); p.textAlign = Paint.Align.CENTER
            c.drawText("12", rr.centerX(), rr.centerY() + 12 * d, p)
            hits.add(rr to { set { Prefs.clockWeight = i } })
        }
        c.restore()
        // colour circles
        val list = ArrayList<Int>(); list.add(Prefs.CLOCK_WALLPAPER); list.addAll(colors.toList()); FocusManager.active?.let { list.add(it.color) }
        val cy = top + th + 36 * d
        val sr = minOf(15 * d, (w - 2 * m) / (list.size * 2.6f))
        val gapC = (w - 2 * m - list.size * 2 * sr) / (list.size - 1).coerceAtLeast(1)
        list.forEachIndexed { i, col ->
            val cx = m + sr + i * (2 * sr + gapC)
            p.style = Paint.Style.FILL
            if (col == Prefs.CLOCK_WALLPAPER) {
                p.shader = SweepGradient(cx, cy, intArrayOf(0xFFFF6B6B.toInt(), 0xFFFFD60A.toInt(), 0xFF30D158.toInt(), 0xFF64D2FF.toInt(), 0xFFBF5AF2.toInt(), 0xFFFF6B6B.toInt()), null)
                p.alpha = 150; c.drawCircle(cx, cy, sr, p); p.shader = null; p.alpha = 255
            } else { p.color = col; c.drawCircle(cx, cy, sr, p) }
            if (Prefs.clockColor == col && !(col == Prefs.CLOCK_WALLPAPER && Prefs.clockColor != Prefs.CLOCK_WALLPAPER)) {
                p.style = Paint.Style.STROKE; p.strokeWidth = 2.2f * d; p.color = 0xFFFFFFFF.toInt(); c.drawCircle(cx, cy, sr + 4 * d, p); p.style = Paint.Style.FILL
            }
            hits.add(RectF(cx - sr - 2 * d, cy - sr - 2 * d, cx + sr + 2 * d, cy + sr + 2 * d) to { set { Prefs.clockColor = col; if (col == Prefs.CLOCK_WALLPAPER) Prefs.putBool("clock_focus", false) else if (FocusManager.active?.color == col) Prefs.putBool("clock_focus", true) else Prefs.putBool("clock_focus", false) } })
        }
        // strength slider
        val sy = cy + sr + 30 * d
        slider.set(m, sy - 14 * d, w - m, sy + 14 * d)
        val v = (Prefs.clockOpacity - 0.35f) / 0.65f
        val kx = m + (w - 2 * m) * v
        p.color = 0x40FFFFFF; c.drawRoundRect(m, sy - 3 * d, w - m, sy + 3 * d, 3 * d, 3 * d, p)
        p.color = accent(); c.drawRoundRect(m, sy - 3 * d, kx, sy + 3 * d, 3 * d, 3 * d, p)
        p.color = 0xFFFFFFFF.toInt(); c.drawCircle(kx, sy, 11 * d, p)
    }

    private fun drawGlobe(c: Canvas, cx: Float, cy: Float, r: Float, color: Int) {
        p.style = Paint.Style.STROKE; p.strokeWidth = 1.5f * d; p.color = color
        c.drawCircle(cx, cy, r, p); c.drawOval(RectF(cx - r * 0.45f, cy - r, cx + r * 0.45f, cy + r), p)
        c.drawLine(cx - r, cy, cx + r, cy, p); p.style = Paint.Style.FILL
    }

    private fun slide(x: Float) {
        val m = 16 * d
        val v = ((x - m) / (width - 2 * m)).coerceIn(0f, 1f)
        Prefs.clockOpacity = 0.35f + 0.65f * v; onChange(); invalidate()
    }

    override fun onTouchEvent(e: MotionEvent): Boolean {
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                downX = e.x; downY = e.y; scrolling = false
                sliding = slider.contains(e.x, e.y)
                if (sliding) { parent?.requestDisallowInterceptTouchEvent(true); slide(e.x) }
            }
            MotionEvent.ACTION_MOVE -> {
                if (sliding) slide(e.x)
                else if (fontRow.contains(downX, downY) && (scrolling || Math.abs(e.x - downX) > 8 * d)) {
                    scrolling = true; fontScroll -= (e.x - downX); downX = e.x; invalidate()
                }
            }
            MotionEvent.ACTION_UP -> {
                if (!sliding && !scrolling) hits.firstOrNull { it.first.contains(e.x, e.y) }?.let { Haptics.select(this); it.second() }
                sliding = false; scrolling = false
            }
        }
        return true
    }
}
