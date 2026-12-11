package com.liquidos.launcher.ui

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.text.format.DateFormat
import android.view.MotionEvent
import android.view.View
import android.view.animation.DecelerateInterpolator
import com.liquidos.launcher.core.GlassEngine
import com.liquidos.launcher.core.LockScreens
import com.liquidos.launcher.core.Prefs
import java.util.Calendar
import kotlin.math.abs

/**
 * The iOS Lock Screen chooser: a carousel of Lock Screen previews (swipe sideways, centre one is full size), a Customize
 * pill and a Focus chip under it, "+" to add a screen, a bin to delete one, and Done. Tapping the centre card chooses it.
 */
class LockChooserView(context: Context) : View(context) {
    var onCustomize: (String) -> Unit = {}
    var onChoose: (String) -> Unit = {}
    var onAdd: () -> Unit = {}
    var onDelete: (String) -> Unit = {}
    var onFocus: (String) -> Unit = {}

    private val d = resources.displayMetrics.density
    private val p = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val clip = Path()
    private val m = Matrix()
    private val bmps = HashMap<String, Bitmap>()
    private var pos = 0f
    private var anim: ValueAnimator? = null
    private var downX = 0f; private var downY = 0f; private var lastX = 0f; private var moved = false
    private val hits = ArrayList<Pair<RectF, () -> Unit>>()
    private val cal = Calendar.getInstance()

    /** Opens on [activeId]'s card and fetches every card's wallpaper. */
    fun show(activeId: String) {
        val i = LockScreens.list.indexOfFirst { it.id == activeId }.coerceAtLeast(0)
        pos = i.toFloat(); anim?.cancel()
        for (s in LockScreens.list) LockScreens.wallpaperFor(s, 360, 640) { b -> if (b != null) bmps[s.id] = b else bmps.remove(s.id); invalidate() }
        invalidate()
    }

    fun centeredId(): String = LockScreens.list.getOrNull(pos.toInt().let { Math.round(pos).coerceIn(0, LockScreens.list.size - 1) })?.id ?: LockScreens.activeId
    fun scrollTo(id: String) { val i = LockScreens.list.indexOfFirst { it.id == id }; if (i >= 0) snap(i.toFloat()) }

    private fun snap(target: Float) {
        anim?.cancel()
        anim = ValueAnimator.ofFloat(pos, target).apply { duration = 280; interpolator = DecelerateInterpolator(1.6f); addUpdateListener { pos = it.animatedValue as Float; invalidate() }; start() }
    }

    private fun cardW() = width * 0.56f
    private fun cardH() = minOf(cardW() * GlassEngine.screenH / GlassEngine.screenW.toFloat().coerceAtLeast(1f), height * 0.58f)
    private fun cardCy() = height * 0.40f
    private fun spacing() = cardW() * 0.74f

    override fun onDraw(c: Canvas) {
        hits.clear()
        val w = width.toFloat(); val h = height.toFloat()
        val list = LockScreens.list
        // far cards first so the centre one paints last
        val order = list.indices.sortedByDescending { abs(it - pos) }
        for (i in order) drawCard(c, i, list[i])
        val cur = list.getOrNull(Math.round(pos).coerceIn(0, list.size - 1)) ?: return
        val under = cardCy() + cardH() / 2f
        // Customize pill
        pill(c, RectF(w / 2 - 54 * d, under + 16 * d, w / 2 + 54 * d, under + 48 * d), "Customize", 0x55FFFFFF) { onCustomize(cur.id) }
        // Focus chip
        pill(c, RectF(w / 2 - 70 * d, under + 56 * d, w / 2 + 70 * d, under + 84 * d), "Focus: " + LockScreens.focusName(cur), if (cur.focusId != null) 0x66FFFFFF else 0x33FFFFFF) { onFocus(cur.id) }
        // dots
        if (list.size > 1) for (i in list.indices) { p.color = if (i == Math.round(pos)) 0xFFFFFFFF.toInt() else 0x66FFFFFF; c.drawCircle(w / 2 + (i - (list.size - 1) / 2f) * 12 * d, under + 106 * d, 3 * d, p) }
        // + / bin / Done
        val bs = 44 * d
        val plus = RectF(w - 24 * d - bs, h - 40 * d - bs, w - 24 * d, h - 40 * d)
        p.style = Paint.Style.FILL; p.color = 0x55FFFFFF; c.drawCircle(plus.centerX(), plus.centerY(), bs / 2, p)
        Glyphs.draw(c, Glyphs.G.PLUS, plus.centerX(), plus.centerY(), bs * 0.5f, 0xFFFFFFFF.toInt()); hits.add(plus to { onAdd() })
        if (list.size > 1) {
            val bin = RectF(24 * d, h - 40 * d - bs, 24 * d + bs, h - 40 * d)
            p.color = 0x55FFFFFF; c.drawCircle(bin.centerX(), bin.centerY(), bs / 2, p)
            Glyphs.draw(c, Glyphs.G.TRASH, bin.centerX(), bin.centerY(), bs * 0.5f, 0xFFFF6B6B.toInt()); hits.add(bin to { onDelete(cur.id) })
        }
        pill(c, RectF(w - 24 * d - 70 * d, 44 * d, w - 24 * d, 76 * d), "Done", 0x55FFFFFF) { onChoose(cur.id) }
    }

    private fun pill(c: Canvas, r: RectF, label: String, fill: Int, run: () -> Unit) {
        p.style = Paint.Style.FILL; p.color = fill; c.drawRoundRect(r, r.height() / 2, r.height() / 2, p)
        p.color = 0xFFFFFFFF.toInt(); p.textAlign = Paint.Align.CENTER; p.typeface = Fonts.medium; p.textSize = 13.5f * d
        c.drawText(label, r.centerX(), r.centerY() + 4.8f * d, p); hits.add(r to run)
    }

    private fun drawCard(c: Canvas, i: Int, s: LockScreens.Screen) {
        val off = i - pos
        val near = 1f - minOf(1f, abs(off))
        val sc = 0.82f + 0.18f * near
        val cx = width / 2f + off * spacing()
        val cw = cardW() * sc; val ch = cardH() * sc; val cy = cardCy()
        val r = RectF(cx - cw / 2, cy - ch / 2, cx + cw / 2, cy + ch / 2)
        val rad = cw * 0.12f
        c.save()
        clip.reset(); clip.addRoundRect(r, rad, rad, Path.Direction.CW); c.clipPath(clip)
        val b = bmps[s.id] ?: GlassEngine.wallpaper
        if (b != null && !b.isRecycled) {
            val k = maxOf(r.width() / b.width, r.height() / b.height)
            m.reset(); m.setScale(k, k); m.postTranslate(r.centerX() - b.width * k / 2, r.centerY() - b.height * k / 2)
            p.alpha = 255; c.drawBitmap(b, m, p)
        } else { p.color = 0xFF10131C.toInt(); c.drawRect(r, p) }
        p.alpha = 255
        p.color = ((((1f - near) * 0.5f) * 255).toInt() shl 24); c.drawRect(r, p)      // side cards dim a little
        // date + time like the real Lock Screen (the active screen uses the live font choice)
        cal.timeInMillis = System.currentTimeMillis()
        p.textAlign = Paint.Align.CENTER; p.style = Paint.Style.FILL; p.color = 0xE6FFFFFF.toInt(); p.typeface = Fonts.medium; p.textSize = cw * 0.075f
        c.drawText(DateFormat.format("EEE MMM d", cal).toString(), r.centerX(), r.top + ch * 0.1f, p)
        p.typeface = when (Prefs.clockWeight) { 0 -> Fonts.thin; 1 -> Fonts.light; 3 -> Fonts.medium; 4 -> Fonts.bold; else -> Fonts.regular }
        p.color = 0xCCFFFFFF.toInt(); p.textSize = cw * 0.42f
        c.drawText(DateFormat.format(if (DateFormat.is24HourFormat(context)) "H:mm" else "h:mm", cal).toString(), r.centerX(), r.top + ch * 0.1f + cw * 0.46f, p)
        // torch + camera
        p.color = 0x66000000; val br = cw * 0.075f; val by = r.bottom - ch * 0.06f - br
        c.drawCircle(r.left + cw * 0.14f + br, by, br, p); c.drawCircle(r.right - cw * 0.14f - br, by, br, p)
        c.restore()
        if (near > 0.9f) { p.style = Paint.Style.STROKE; p.strokeWidth = 2f * d; p.color = if (s.id == LockScreens.activeId) 0xFFFFFFFF.toInt() else 0x66FFFFFF; c.drawRoundRect(r, rad, rad, p); p.style = Paint.Style.FILL }
        if (off == 0f || near > 0.5f) hits.add(r to { if (abs(off) < 0.5f) onChoose(s.id) else snap(i.toFloat()) })
        else hits.add(r to { snap(i.toFloat()) })
    }

    override fun onTouchEvent(e: MotionEvent): Boolean {
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> { anim?.cancel(); downX = e.x; downY = e.y; lastX = e.x; moved = false; parent?.requestDisallowInterceptTouchEvent(true) }
            MotionEvent.ACTION_MOVE -> {
                if (!moved && abs(e.x - downX) > 10 * d) moved = true
                if (moved) { pos = (pos - (e.x - lastX) / spacing()).coerceIn(-0.25f, LockScreens.list.size - 0.75f); invalidate() }
                lastX = e.x
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                if (moved) snap(Math.round(pos).coerceIn(0, LockScreens.list.size - 1).toFloat())
                else if (e.actionMasked == MotionEvent.ACTION_UP) hits.lastOrNull { it.first.contains(e.x, e.y) }?.let { Haptics.select(this); it.second() }
                if (moved) Haptics.select(this)
            }
        }
        return true
    }
}
