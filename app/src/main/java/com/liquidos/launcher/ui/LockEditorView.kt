package com.liquidos.launcher.ui

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.view.MotionEvent
import android.view.View
import com.liquidos.launcher.core.FocusManager
import com.liquidos.launcher.core.Prefs

/**
 * Lock Screen editor sheet (long-press the Lock Screen): clock font weight tiles, height, Glass | Solid and colour swatches.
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
    private val colors = intArrayOf(0xFFFFFFFF.toInt(), 0xFFFFD60A.toInt(), 0xFFFF9F0A.toInt(), 0xFFFF375F.toInt(), 0xFFBF5AF2.toInt(), 0xFF64D2FF.toInt(), 0xFF30D158.toInt())

    private fun fontFor(i: Int) = when (i) { 0 -> Fonts.thin; 1 -> Fonts.light; 3 -> Fonts.medium; 4 -> Fonts.bold; else -> Fonts.regular }

    fun desiredHeight() = (318 * d).toInt()

    private fun set(block: () -> Unit) { block(); onChange(); invalidate() }

    override fun onDraw(c: Canvas) {
        hits.clear()
        val w = width.toFloat(); val h = height.toFloat()
        path.reset(); path.addRoundRect(RectF(0f, 0f, w, h), 22 * d, 22 * d, Path.Direction.CW)
        glass.draw(c, path, h, dark = true)
        val m = 14 * d
        p.textAlign = Paint.Align.LEFT; p.typeface = Fonts.medium; p.textSize = 12 * d; p.color = 0xCCFFFFFF.toInt()
        c.drawText("Font & Colour", m, 24 * d, p)
        // Done
        val done = RectF(w - m - 54 * d, 8 * d, w - m, 32 * d)
        p.color = 0x33FFFFFF; c.drawRoundRect(done, 12 * d, 12 * d, p)
        p.color = Color_WHITE; p.textAlign = Paint.Align.CENTER; p.typeface = Fonts.bold; p.textSize = 12 * d
        c.drawText("Done", done.centerX(), done.centerY() + 4 * d, p)
        hits.add(done to { onDone() })

        // weights: "12" in each weight
        var y = 40 * d
        val tw = (w - 2 * m - 4 * 6 * d) / 5f; val th = 52 * d
        for (i in 0..4) {
            val r = RectF(m + i * (tw + 6 * d), y, m + i * (tw + 6 * d) + tw, y + th)
            val sel = Prefs.clockWeight == i
            p.color = if (sel) 0x66FFFFFF else 0x26FFFFFF; p.style = Paint.Style.FILL
            c.drawRoundRect(r, 12 * d, 12 * d, p)
            if (sel) { p.style = Paint.Style.STROKE; p.strokeWidth = 1.5f * d; p.color = Color_WHITE; c.drawRoundRect(r, 12 * d, 12 * d, p); p.style = Paint.Style.FILL }
            p.typeface = fontFor(i); p.textSize = 26 * d; p.color = Color_WHITE; p.textAlign = Paint.Align.CENTER
            c.drawText("12", r.centerX(), r.centerY() + 9 * d, p)
            hits.add(r to { set { Prefs.clockWeight = i } })
        }
        // height + Glass|Solid segmented rows
        y += th + 12 * d
        val half = (w - 2 * m - 8 * d) / 2f
        fun seg(x: Float, label: String, sel: Boolean, run: () -> Unit) {
            val r = RectF(x, y, x + half, y + 34 * d)
            p.style = Paint.Style.FILL; p.color = if (sel) 0x66FFFFFF else 0x26FFFFFF
            c.drawRoundRect(r, 17 * d, 17 * d, p)
            p.typeface = Fonts.medium; p.textSize = 13 * d; p.color = Color_WHITE; p.textAlign = Paint.Align.CENTER
            c.drawText(label, r.centerX(), r.centerY() + 4.5f * d, p)
            hits.add(r to run)
        }
        seg(m, "Regular Height", !Prefs.clockTall) { set { Prefs.clockTall = false } }
        seg(m + half + 8 * d, "Tall Height", Prefs.clockTall) { set { Prefs.clockTall = true } }
        y += 34 * d + 8 * d
        val glassOn = Prefs.clockColor == Prefs.CLOCK_GLASS
        seg(m, "Glass", glassOn) { set { Prefs.clockColor = Prefs.CLOCK_GLASS } }
        seg(m + half + 8 * d, "Solid", !glassOn) { set { if (Prefs.clockColor <= 1) Prefs.clockColor = Color_WHITE } }
        y += 34 * d + 14 * d
        // swatches (+ Focus colour when a Focus is on)
        val list = ArrayList<Int>(colors.toList()); FocusManager.active?.let { list.add(it.color) }
        val sr = 13 * d; val gap = (w - 2 * m - list.size * 2 * sr) / (list.size - 1).coerceAtLeast(1)
        list.forEachIndexed { i, col ->
            val cx = m + sr + i * (2 * sr + gap); val cy = y + sr
            p.style = Paint.Style.FILL; p.color = col; c.drawCircle(cx, cy, sr, p)
            if (Prefs.clockColor == col) { p.style = Paint.Style.STROKE; p.strokeWidth = 2 * d; p.color = Color_WHITE; c.drawCircle(cx, cy, sr + 3 * d, p); p.style = Paint.Style.FILL }
            hits.add(RectF(cx - sr, cy - sr, cx + sr, cy + sr) to { set { Prefs.clockColor = col } })
        }
        // date line, widget slot, Focus link
        y += 2 * sr + 14 * d
        fun seg2(x: Float, ww: Float, label: String, sel: Boolean, run: () -> Unit) {
            val r = RectF(x, y, x + ww, y + 34 * d)
            p.style = Paint.Style.FILL; p.color = if (sel) 0x66FFFFFF else 0x26FFFFFF
            c.drawRoundRect(r, 17 * d, 17 * d, p)
            p.typeface = Fonts.medium; p.textSize = 12 * d; p.color = Color_WHITE; p.textAlign = Paint.Align.CENTER
            c.drawText(label, r.centerX(), r.centerY() + 4.2f * d, p)
            hits.add(r to run)
        }
        val dateNames = listOf("Tue Dec 10", "Tuesday 10 December", "10 December")
        seg2(m, half, "Date: " + dateNames[Prefs.getInt("lock_date_style", 0).coerceIn(0, 2)], false) { set { Prefs.putInt("lock_date_style", (Prefs.getInt("lock_date_style", 0) + 1) % 3) } }
        val slotNames = listOf("Weather & Calendar", "Weather", "Calendar", "None")
        seg2(m + half + 8 * d, half, "Widgets: " + slotNames[Prefs.getInt("lock_widget_slot", 0).coerceIn(0, 3)], false) { set { Prefs.putInt("lock_widget_slot", (Prefs.getInt("lock_widget_slot", 0) + 1) % 4) } }
        y += 34 * d + 8 * d
        val link = Prefs.getBool("clock_focus", false)
        seg2(m, w - 2 * m, "Match Focus Colour: " + (if (link) "On" else "Off"), link) { set { Prefs.putBool("clock_focus", !link) } }
    }

    override fun onTouchEvent(e: MotionEvent): Boolean {
        if (e.actionMasked == MotionEvent.ACTION_UP) {
            hits.firstOrNull { it.first.contains(e.x, e.y) }?.let { Haptics.tick(this); it.second() }
        }
        return true
    }

    private companion object { const val Color_WHITE = 0xFFFFFFFF.toInt() }
}
