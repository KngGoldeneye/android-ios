package com.liquidos.launcher

import android.content.Context
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Shader
import android.view.MotionEvent
import android.view.View
import com.liquidos.launcher.core.IosIconPackManager
import com.liquidos.launcher.games.Game
import com.liquidos.launcher.ui.Fonts
import com.liquidos.launcher.ui.Haptics

/** Small custom-drawn pieces of the Games app. */
object GamesIcons {

    /** A game's tile: gradient squircle with its emoji. */
    class GameIcon(ctx: Context, private val g: Game) : View(ctx) {
        private val p = Paint(Paint.ANTI_ALIAS_FLAG)
        private val rim = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; color = 0x2EFFFFFF }
        override fun onDraw(c: Canvas) {
            val s = minOf(width, height).toFloat()
            val path = IosIconPackManager.squircle(s)
            p.shader = LinearGradient(0f, 0f, s * 0.35f, s, g.color1, g.color2, Shader.TileMode.CLAMP)
            c.drawPath(path, p); p.shader = null
            rim.strokeWidth = maxOf(1f, s * 0.012f); c.drawPath(path, rim)
            p.textAlign = Paint.Align.CENTER; p.textSize = s * 0.52f; p.color = 0xFFFFFFFF.toInt()
            val fm = p.fontMetrics
            c.drawText(g.icon, s / 2f, s / 2f - (fm.ascent + fm.descent) / 2f, p)
        }
    }

    /** The magnifying glass in the search field. */
    class Magnifier(ctx: Context, private val u: Float) : View(ctx) {
        private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; color = 0x99FFFFFF.toInt(); strokeCap = Paint.Cap.ROUND }
        override fun onDraw(c: Canvas) {
            val s = minOf(width, height).toFloat(); line.strokeWidth = 1.9f * u
            val r = s * 0.30f; val cx = s * 0.42f; val cy = s * 0.42f
            c.drawCircle(cx, cy, r, line); c.drawLine(cx + r * 0.72f, cy + r * 0.72f, s * 0.9f, s * 0.9f, line)
        }
    }

    /** The round settings button in the page header (a gear drawn as a ring of ticks). */
    class Circle(ctx: Context, private val u: Float, private val click: () -> Unit) : View(ctx) {
        private val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0x24FFFFFF }
        private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; color = 0xFFFFFFFF.toInt(); strokeCap = Paint.Cap.ROUND }
        init { setOnClickListener { Haptics.tick(this); click() } }
        override fun onDraw(c: Canvas) {
            val cx = width / 2f; val cy = height / 2f; val r = width / 2f
            c.drawCircle(cx, cy, r, fill)
            line.strokeWidth = 1.8f * u
            c.drawCircle(cx, cy, r * 0.17f, line)
            for (i in 0 until 8) {
                val a = Math.toRadians(i * 45.0)
                c.drawLine(cx + Math.cos(a).toFloat() * r * 0.36f, cy + Math.sin(a).toFloat() * r * 0.36f, cx + Math.cos(a).toFloat() * r * 0.52f, cy + Math.sin(a).toFloat() * r * 0.52f, line)
            }
        }
    }
}

/** The floating glass tab bar: Home, Together, Library. */
class GamesTabBar(ctx: Context, private val u: Float, private val onSelect: (Int) -> Unit) : View(ctx) {
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xBD303034.toInt() }
    private val rim = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; color = 0x24FFFFFF }
    private val sel = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0x24FFFFFF }
    private val ic = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND }
    private val tp = Paint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER; typeface = Fonts.medium }
    private val labels = listOf("Home", "Together", "Library")
    private var current = 0
    private val r = RectF()

    init { elevation = 8f * u }

    override fun onDraw(c: Canvas) {
        val w = width.toFloat(); val h = height.toFloat()
        r.set(0f, 0f, w, h); c.drawRoundRect(r, h / 2, h / 2, fill)
        rim.strokeWidth = maxOf(1f, u); r.inset(rim.strokeWidth / 2, rim.strokeWidth / 2); c.drawRoundRect(r, h / 2, h / 2, rim)
        val pad = 5f * u; val cw = (w - pad * 2) / 3f
        r.set(pad + current * cw, pad, pad + (current + 1) * cw, h - pad); c.drawRoundRect(r, (h - pad * 2) / 2, (h - pad * 2) / 2, sel)
        for (i in 0 until 3) {
            val cx = pad + cw * (i + .5f); val on = i == current
            val col = if (on) 0xFF0A84FF.toInt() else 0x99FFFFFF.toInt()
            ic.color = col; ic.strokeWidth = 1.7f * u
            drawIcon(c, i, cx, h * 0.39f, 24f * u)
            tp.color = col; tp.textSize = 10.5f * u
            c.drawText(labels[i], cx, h * 0.84f, tp)
        }
    }

    private fun drawIcon(c: Canvas, i: Int, cx: Float, cy: Float, s: Float) {
        val k = s / 24f; val x0 = cx - s / 2; val y0 = cy - s / 2
        fun px(v: Float) = x0 + v * k
        fun py(v: Float) = y0 + v * k
        val path = Path()
        when (i) {
            0 -> { path.moveTo(px(3f), py(11f)); path.lineTo(px(12f), py(3f)); path.lineTo(px(21f), py(11f)); path.moveTo(px(5f), py(10f)); path.lineTo(px(5f), py(20f)); path.lineTo(px(10f), py(20f)); path.lineTo(px(10f), py(14f)); path.lineTo(px(14f), py(14f)); path.lineTo(px(14f), py(20f)); path.lineTo(px(19f), py(20f)); path.lineTo(px(19f), py(10f)); c.drawPath(path, ic) }
            1 -> { c.drawCircle(px(9f), py(8f), 3.2f * k, ic); c.drawCircle(px(17f), py(9.5f), 2.5f * k, ic)
                path.moveTo(px(3f), py(20f)); path.cubicTo(px(3f), py(16.5f), px(5.7f), py(14.5f), px(9f), py(14.5f)); path.cubicTo(px(12.3f), py(14.5f), px(15f), py(16.5f), px(15f), py(20f))
                path.moveTo(px(15f), py(15f)); path.cubicTo(px(18f), py(15f), px(21f), py(16.6f), px(21f), py(19.5f)); c.drawPath(path, ic) }
            else -> for ((a, b) in listOf(3.5f to 3.5f, 13.5f to 3.5f, 3.5f to 13.5f, 13.5f to 13.5f)) c.drawRoundRect(px(a), py(b), px(a + 7f), py(b + 7f), 1.8f * k, 1.8f * k, ic)
        }
    }

    override fun onTouchEvent(e: MotionEvent): Boolean {
        if (e.actionMasked == MotionEvent.ACTION_UP) {
            val pad = 5f * u; val i = ((e.x - pad) / ((width - pad * 2) / 3f)).toInt().coerceIn(0, 2)
            if (i != current) { current = i; Haptics.tick(this); invalidate(); onSelect(i) }
        }
        return true
    }
}
