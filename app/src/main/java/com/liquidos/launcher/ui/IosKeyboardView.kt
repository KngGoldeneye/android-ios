package com.liquidos.launcher.ui

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.view.MotionEvent
import android.view.View
import com.liquidos.launcher.core.Sounds

/**
 * iOS-style dark keyboard drawn on a Canvas: QWERTY / 123 / #+= pages, shift (tap = once, double-tap = caps lock),
 * backspace with auto-repeat, space, and a return key labelled "search" / "done" / "return".
 * It only produces text: [onText] gets characters, [onBackspace] and [onReturn] the special keys.
 */
class IosKeyboardView(context: Context) : View(context), GlassSampler {
    var onText: (String) -> Unit = {}
    var onBackspace: () -> Unit = {}
    var onReturn: () -> Unit = {}
    var returnLabel = "search"
        set(v) { field = v; invalidate() }

    private val glass = GlassPainter(this)
    private val d = resources.displayMetrics.density
    private val p = Paint(Paint.ANTI_ALIAS_FLAG)
    private val path = Path()

    private enum class Page { LETTERS, NUMBERS, SYMBOLS }
    private var page = Page.LETTERS
    private var shift = 0              // 0 off, 1 once, 2 caps lock
    private var lastShiftTap = 0L

    private class Key(val label: String, val r: RectF, val kind: Kind, val special: Boolean = false)
    private enum class Kind { CHAR, SHIFT, BACK, PAGE, SPACE, RETURN }
    private val keys = ArrayList<Key>()
    private var pressed: Key? = null

    private val rowsLetters = listOf("qwertyuiop", "asdfghjkl", "zxcvbnm")
    private val rowsNumbers = listOf("1234567890", "-/:;()$&@\"", ".,?!'")
    private val rowsSymbols = listOf("[]{}#%^*+=", "_\\|~<>€£¥•", ".,?!'")

    fun desiredHeight(width: Int) = (width * 0.60f + 10 * d).toInt()

    override fun onSizeChanged(w: Int, h: Int, ow: Int, oh: Int) { layoutKeys(); super.onSizeChanged(w, h, ow, oh) }

    private fun layoutKeys() {
        keys.clear()
        val w = width.toFloat(); val h = height.toFloat()
        if (w <= 0f) return
        val pad = 3 * d; val gap = 5 * d
        val rowH = (h - 2 * pad - 3 * gap) / 4f
        val kw = (w - 2 * pad - 9 * gap) / 10f
        val rows = when (page) { Page.LETTERS -> rowsLetters; Page.NUMBERS -> rowsNumbers; Page.SYMBOLS -> rowsSymbols }
        // row 1 & 2 (centred)
        for (ri in 0..1) {
            val row = rows[ri]; val y = pad + ri * (rowH + gap)
            val total = row.length * kw + (row.length - 1) * gap
            var x = (w - total) / 2f
            for (ch in row) { keys.add(Key(ch.toString(), RectF(x, y, x + kw, y + rowH), Kind.CHAR)); x += kw + gap }
        }
        // row 3: shift/page key + 5-7 chars + backspace
        val y3 = pad + 2 * (rowH + gap)
        val row3 = rows[2]
        val sideW = kw * 1.4f
        keys.add(Key(if (page == Page.LETTERS) "shift" else if (page == Page.NUMBERS) "#+=" else "123", RectF(pad, y3, pad + sideW, y3 + rowH),
            if (page == Page.LETTERS) Kind.SHIFT else Kind.PAGE, true))
        val midW = w - 2 * pad - 2 * sideW - 2 * gap * 1.5f
        val kw3 = (midW - (row3.length - 1) * gap) / row3.length
        var x = pad + sideW + gap * 1.5f
        for (ch in row3) { keys.add(Key(ch.toString(), RectF(x, y3, x + kw3, y3 + rowH), Kind.CHAR)); x += kw3 + gap }
        keys.add(Key("back", RectF(w - pad - sideW, y3, w - pad, y3 + rowH), Kind.BACK, true))
        // row 4: 123 / space / return
        val y4 = pad + 3 * (rowH + gap)
        val bw = kw * 2.3f
        keys.add(Key(if (page == Page.LETTERS) "123" else "ABC", RectF(pad, y4, pad + bw, y4 + rowH), Kind.PAGE, true))
        keys.add(Key("space", RectF(pad + bw + gap, y4, w - pad - bw - gap, y4 + rowH), Kind.SPACE))
        keys.add(Key("return", RectF(w - pad - bw, y4, w - pad, y4 + rowH), Kind.RETURN, true))
    }

    override fun onDraw(c: Canvas) {
        if (keys.isEmpty()) layoutKeys()
        path.reset(); path.addRect(0f, 0f, width.toFloat(), height.toFloat(), Path.Direction.CW)
        glass.draw(c, path, height.toFloat(), dark = true, extraTint = 0.35f)
        for (k in keys) drawKey(c, k)
    }

    private fun drawKey(c: Canvas, k: Key) {
        val isP = k === pressed
        val rr = 6 * d
        val special = k.special || k.kind == Kind.SPACE && false
        p.style = Paint.Style.FILL
        p.color = when {
            k.kind == Kind.RETURN -> if (isP) 0xFF0A6FE0.toInt() else 0xFF0A84FF.toInt()
            k.kind == Kind.SHIFT && shift > 0 -> 0xFFFFFFFF.toInt()
            isP -> if (special) 0x66FFFFFF else 0x44FFFFFF
            special -> 0x40FFFFFF
            else -> 0x66FFFFFF
        }
        c.drawRoundRect(k.r, rr, rr, p)
        val cx = k.r.centerX(); val cy = k.r.centerY()
        p.textAlign = Paint.Align.CENTER
        val fg = if (k.kind == Kind.SHIFT && shift > 0) 0xFF000000.toInt() else 0xFFFFFFFF.toInt()
        when (k.kind) {
            Kind.CHAR -> {
                val t = if (page == Page.LETTERS && shift > 0) k.label.uppercase() else k.label
                p.typeface = Fonts.regular; p.color = fg; p.textSize = k.r.height() * 0.5f
                c.drawText(t, cx, cy + p.textSize * 0.35f, p)
                if (isP && k.kind == Kind.CHAR) drawPopup(c, k, t)
            }
            Kind.SPACE -> { p.typeface = Fonts.regular; p.color = fg; p.textSize = k.r.height() * 0.3f; c.drawText("space", cx, cy + p.textSize * 0.35f, p) }
            Kind.RETURN -> { p.typeface = Fonts.medium; p.color = 0xFFFFFFFF.toInt(); p.textSize = k.r.height() * 0.32f; c.drawText(returnLabel, cx, cy + p.textSize * 0.35f, p) }
            Kind.PAGE -> { p.typeface = Fonts.regular; p.color = fg; p.textSize = k.r.height() * 0.32f; c.drawText(k.label, cx, cy + p.textSize * 0.35f, p) }
            Kind.SHIFT -> drawShift(c, cx, cy, k.r.height() * 0.42f, fg)
            Kind.BACK -> drawBack(c, cx, cy, k.r.height() * 0.46f, fg)
        }
    }

    private fun drawPopup(c: Canvas, k: Key, t: String) {
        val r = RectF(k.r.left - k.r.width() * 0.25f, k.r.top - k.r.height() * 1.15f, k.r.right + k.r.width() * 0.25f, k.r.top - 2 * d)
        if (r.top < 0) { val dy = -r.top; r.offset(0f, dy) }
        p.color = 0xFF6B6B6F.toInt(); c.drawRoundRect(r, 8 * d, 8 * d, p)
        p.color = 0xFFFFFFFF.toInt(); p.textSize = k.r.height() * 0.75f; p.typeface = Fonts.regular
        c.drawText(t, r.centerX(), r.centerY() + p.textSize * 0.35f, p)
    }

    private fun drawShift(c: Canvas, cx: Float, cy: Float, s: Float, color: Int) {
        p.color = color; p.style = if (shift > 0) Paint.Style.FILL else Paint.Style.STROKE; p.strokeWidth = 1.6f * d; p.strokeJoin = Paint.Join.ROUND
        path.reset()
        path.moveTo(cx, cy - s * 0.5f); path.lineTo(cx + s * 0.55f, cy + s * 0.05f); path.lineTo(cx + s * 0.22f, cy + s * 0.05f)
        path.lineTo(cx + s * 0.22f, cy + s * 0.5f); path.lineTo(cx - s * 0.22f, cy + s * 0.5f); path.lineTo(cx - s * 0.22f, cy + s * 0.05f)
        path.lineTo(cx - s * 0.55f, cy + s * 0.05f); path.close()
        c.drawPath(path, p)
        if (shift == 2) { p.style = Paint.Style.FILL; p.color = 0xFF000000.toInt(); c.drawRect(cx - s * 0.18f, cy + s * 0.28f, cx + s * 0.18f, cy + s * 0.36f, p) }
        p.style = Paint.Style.FILL
    }

    private fun drawBack(c: Canvas, cx: Float, cy: Float, s: Float, color: Int) {
        p.color = color; p.style = Paint.Style.STROKE; p.strokeWidth = 1.6f * d; p.strokeJoin = Paint.Join.ROUND
        path.reset()
        path.moveTo(cx - s * 0.6f, cy); path.lineTo(cx - s * 0.2f, cy - s * 0.4f); path.lineTo(cx + s * 0.6f, cy - s * 0.4f)
        path.lineTo(cx + s * 0.6f, cy + s * 0.4f); path.lineTo(cx - s * 0.2f, cy + s * 0.4f); path.close()
        c.drawPath(path, p)
        c.drawLine(cx + s * 0.05f, cy - s * 0.15f, cx + s * 0.35f, cy + s * 0.15f, p)
        c.drawLine(cx + s * 0.35f, cy - s * 0.15f, cx + s * 0.05f, cy + s * 0.15f, p)
        p.style = Paint.Style.FILL
    }

    private val repeat = object : Runnable { override fun run() { if (pressed?.kind == Kind.BACK) { onBackspace(); Sounds.keyTock(); postDelayed(this, 60) } } }

    override fun onTouchEvent(e: MotionEvent): Boolean {
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN, MotionEvent.ACTION_MOVE -> {
                val k = keys.firstOrNull { it.r.contains(e.x, e.y) }
                if (k !== pressed) {
                    removeCallbacks(repeat)
                    pressed = k; invalidate()
                    if (k != null) {
                        if (k.kind == Kind.CHAR || k.kind == Kind.SPACE) Sounds.keyClick() else Sounds.keyTock()
                        if (k.kind == Kind.BACK) { onBackspace(); postDelayed(repeat, 400) }
                    }
                }
            }
            MotionEvent.ACTION_UP -> {
                removeCallbacks(repeat)
                val k = pressed; pressed = null
                if (k != null) commit(k)
                invalidate()
            }
            MotionEvent.ACTION_CANCEL -> { removeCallbacks(repeat); pressed = null; invalidate() }
        }
        return true
    }

    private fun commit(k: Key) {
        when (k.kind) {
            Kind.CHAR -> {
                onText(if (page == Page.LETTERS && shift > 0) k.label.uppercase() else k.label)
                if (shift == 1) { shift = 0 }
            }
            Kind.SPACE -> onText(" ")
            Kind.RETURN -> onReturn()
            Kind.SHIFT -> {
                val now = System.currentTimeMillis()
                shift = if (shift == 2) 0 else if (shift == 1 && now - lastShiftTap < 400) 2 else if (shift == 1) 0 else 1
                lastShiftTap = now
            }
            Kind.PAGE -> {
                page = when {
                    k.label == "ABC" -> Page.LETTERS
                    k.label == "123" -> Page.NUMBERS
                    k.label == "#+=" -> Page.SYMBOLS
                    else -> Page.NUMBERS
                }
                layoutKeys()
            }
            Kind.BACK -> {}
        }
    }
}
