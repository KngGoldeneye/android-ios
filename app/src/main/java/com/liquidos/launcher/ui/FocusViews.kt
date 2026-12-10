package com.liquidos.launcher.ui

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.text.TextPaint
import android.view.MotionEvent
import android.view.View
import com.liquidos.launcher.core.FocusManager

fun focusGlyph(key: String): Glyphs.G = when (key) {
    "bed" -> Glyphs.G.ALARM
    "person" -> Glyphs.G.PERSON
    "work" -> Glyphs.G.GRID
    else -> Glyphs.G.MOON
}

/**
 * Long-press the Focus tile: every Focus as a row (tap to turn it on, tap the active one to turn it off), and below them
 * "1 hour / 4 hours / Until tomorrow" for a timed Focus. Changes go straight to [FocusManager].
 */
class FocusPanelView(context: Context) : LiquidGlassView(context) {
    private val p = Paint(Paint.ANTI_ALIAS_FLAG)
    private val tp = TextPaint(Paint.ANTI_ALIAS_FLAG)
    private val chip = RectF()
    private var down = -1
    private val durations = listOf("1 hour" to 60, "4 hours" to 240, "Until tomorrow" to untilTomorrowMinutes())
    var onChanged: (() -> Unit)? = null

    init { glassStyle = STYLE_DARK }
    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) { cornerRadius = w * 0.09f; super.onSizeChanged(w, h, oldw, oldh) }

    private fun untilTomorrowMinutes(): Int {
        val c = java.util.Calendar.getInstance()
        val now = c.get(java.util.Calendar.HOUR_OF_DAY) * 60 + c.get(java.util.Calendar.MINUTE)
        return (24 * 60 - now + 8 * 60).coerceAtLeast(60)
    }

    private fun rows() = FocusManager.list.size
    private fun rowH() = height * 0.8f / (rows() + 0.0001f)

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val w = width.toFloat(); val h = height.toFloat(); val rh = rowH()
        for ((i, f) in FocusManager.list.withIndex()) {
            val on = FocusManager.activeId == f.id
            val cy = rh * (i + 0.5f); val rad = rh * 0.3f; val cx = w * 0.07f + rad
            p.color = if (on) f.color else 0x40FFFFFF
            canvas.drawCircle(cx, cy, rad * (if (down == i) 0.94f else 1f), p)
            Glyphs.draw(canvas, focusGlyph(f.glyph), cx, cy, rad * 1.05f, 0xFFFFFFFF.toInt())
            val tx = cx + rad + w * 0.05f
            tp.color = 0xFFFFFFFF.toInt(); tp.typeface = Fonts.medium; tp.textSize = rh * 0.22f
            canvas.drawText(f.name, tx, cy - rh * 0.02f, tp)
            tp.color = 0x99FFFFFF.toInt(); tp.typeface = Fonts.regular; tp.textSize = rh * 0.17f
            canvas.drawText(if (on) "On" else if (f.schedule.enabled) "Scheduled" else "Off", tx, cy + rh * 0.22f, tp)
            if (i > 0) { p.color = 0x22FFFFFF; canvas.drawRect(w * 0.07f, rh * i - 0.5f, w * 0.93f, rh * i + 0.5f, p) }
        }
        // timed chips
        val top = rh * rows() + h * 0.02f
        val cw = (w - w * 0.14f - w * 0.03f * (durations.size - 1)) / durations.size
        for ((i, d) in durations.withIndex()) {
            val l = w * 0.07f + i * (cw + w * 0.03f)
            chip.set(l, top, l + cw, h - h * 0.035f)
            p.color = if (down == 100 + i) 0x59FFFFFF else 0x33FFFFFF
            canvas.drawRoundRect(chip, chip.height() / 2, chip.height() / 2, p)
            tp.color = 0xFFFFFFFF.toInt(); tp.typeface = Fonts.medium; tp.textSize = chip.height() * 0.3f; tp.textAlign = Paint.Align.CENTER
            canvas.drawText(d.first, chip.centerX(), chip.centerY() + tp.textSize * 0.35f, tp)
            tp.textAlign = Paint.Align.LEFT
        }
    }

    private fun hit(e: MotionEvent): Int {
        val rh = rowH()
        if (e.y < rh * rows()) return (e.y / rh).toInt().coerceIn(0, rows() - 1)
        val cw = (width - width * 0.14f - width * 0.03f * (durations.size - 1)) / durations.size
        for (i in durations.indices) {
            val l = width * 0.07f + i * (cw + width * 0.03f)
            if (e.x >= l && e.x <= l + cw && e.y > rh * rows()) return 100 + i
        }
        return -1
    }

    override fun onTouchEvent(e: MotionEvent): Boolean {
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> { down = hit(e); invalidate() }
            MotionEvent.ACTION_UP -> {
                val d = down; down = -1
                if (d >= 0 && hit(e) == d) {
                    Haptics.tick(this)
                    if (d < 100) {
                        val f = FocusManager.list[d]
                        FocusManager.set(if (FocusManager.activeId == f.id) null else f.id)
                    } else {
                        val mins = durations[d - 100].second
                        val target = FocusManager.activeId ?: FocusManager.list.first().id
                        FocusManager.set(target, mins)
                    }
                    onChanged?.invoke()
                }
                invalidate()
            }
            MotionEvent.ACTION_CANCEL -> { down = -1; invalidate() }
        }
        return true
    }
}

/** "🌙 Sleep" capsule shown above the clock on the Lock Screen while a Focus is on. */
class FocusPillView(context: Context) : View(context), GlassSampler {
    private val glass = GlassPainter(this)
    private val path = Path()
    private val tp = TextPaint(Paint.ANTI_ALIAS_FLAG)
    private val listener: () -> Unit = { updateVisibility(); invalidate() }

    init { updateVisibility() }

    private fun updateVisibility() { visibility = if (FocusManager.active != null) VISIBLE else GONE }

    override fun onAttachedToWindow() { super.onAttachedToWindow(); FocusManager.add(listener); updateVisibility() }
    override fun onDetachedFromWindow() { FocusManager.remove(listener); super.onDetachedFromWindow() }

    override fun onDraw(c: Canvas) {
        val f = FocusManager.active ?: return
        val w = width.toFloat(); val h = height.toFloat()
        path.reset(); path.addRoundRect(RectF(0f, 0f, w, h), h / 2, h / 2, Path.Direction.CW)
        glass.draw(c, path, h)
        Glyphs.draw(c, focusGlyph(f.glyph), h * 0.62f, h / 2, h * 0.5f, 0xFFFFFFFF.toInt())
        tp.color = 0xFFFFFFFF.toInt(); tp.typeface = Fonts.medium; tp.textSize = h * 0.42f
        c.drawText(f.name, h * 1.0f, h / 2 + tp.textSize * 0.35f, tp)
    }

    /** Width this pill wants for the active Focus's name. */
    fun desiredWidth(h: Int): Int {
        val f = FocusManager.active ?: return 0
        tp.typeface = Fonts.medium; tp.textSize = h * 0.42f
        return (h * 1.0f + tp.measureText(f.name) + h * 0.5f).toInt()
    }
}
