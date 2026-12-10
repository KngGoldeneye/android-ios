package com.liquidos.launcher.ui.widgets

import android.Manifest
import android.content.ContentUris
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Shader
import android.os.Handler
import android.os.Looper
import android.provider.MediaStore
import android.text.Layout
import android.text.StaticLayout
import android.text.TextUtils
import android.view.MotionEvent
import com.liquidos.launcher.core.AppRepository
import com.liquidos.launcher.core.Background
import com.liquidos.launcher.core.Prompter
import com.liquidos.launcher.core.StepCounter
import com.liquidos.launcher.core.StocksRepository
import com.liquidos.launcher.core.WidgetItem
import com.liquidos.launcher.ui.Fonts
import com.liquidos.launcher.ui.Glyphs
import com.liquidos.launcher.ui.dp
import java.util.Calendar
import java.util.Locale
import kotlin.math.min

/** Notes: a short note kept in the widget itself (tap to edit). The Android notes app can't be read, so this is the launcher's own note. */
class NotesWidget(ctx: Context, private val item: WidgetItem, private val wide: Boolean) : BaseWidget(ctx) {
    private val yellow = 0xFFFFD60A.toInt()

    override fun onTap() {
        Prompter.text("Note", null, item.options["text"].orEmpty()) { t ->
            if (t.isBlank()) item.options.remove("text") else item.options["text"] = t.take(400)
            AppRepository.commit(); invalidate()
        }
    }

    override fun onDraw(c: Canvas) {
        super.onDraw(c)
        val w = width.toFloat(); val h = height.toFloat(); val pad = min(w, h) * 0.1f
        val note = item.options["text"]
        text(c, "Notes", pad, pad + h * (if (wide) 0.13f else 0.1f), h * (if (wide) 0.13f else 0.1f), Fonts.bold, yellow)
        val body = if (note.isNullOrBlank()) "Tap to write a note" else note
        tp.textSize = h * (if (wide) 0.115f else 0.095f); tp.typeface = Fonts.regular
        tp.color = if (note.isNullOrBlank()) 0x99FFFFFF.toInt() else Color.WHITE; tp.textAlign = Paint.Align.LEFT
        val top = pad + h * (if (wide) 0.22f else 0.2f)
        val avail = h - top - pad
        val lineH = tp.fontSpacing
        val lines = (avail / lineH).toInt().coerceAtLeast(1)
        val layout = StaticLayout.Builder.obtain(body, 0, body.length, tp, (w - pad * 2).toInt().coerceAtLeast(1))
            .setMaxLines(lines).setEllipsize(TextUtils.TruncateAt.END).setAlignment(Layout.Alignment.ALIGN_NORMAL).build()
        c.save(); c.translate(pad, top); layout.draw(c); c.restore()
    }
}

/** Reminders: a checklist stored in the widget ("x|done item" / "o|open item" per line). Tap a row to tick it, the header to add one. */
class RemindersWidget(ctx: Context, private val item: WidgetItem, private val wide: Boolean) : BaseWidget(ctx) {
    private val blue = 0xFF0A84FF.toInt()
    private var rowTop = 0f; private var rowH = 1f

    private fun items(): MutableList<Pair<Boolean, String>> =
        item.options["items"].orEmpty().split('\n').filter { it.length > 2 && it[1] == '|' }.map { (it[0] == 'x') to it.substring(2) }.toMutableList()

    private fun save(l: List<Pair<Boolean, String>>) {
        if (l.isEmpty()) item.options.remove("items") else item.options["items"] = l.joinToString("\n") { (if (it.first) "x|" else "o|") + it.second }
        AppRepository.commit(); invalidate()
    }

    fun add() = Prompter.text("New Reminder", null, "") { t ->
        if (t.isNotBlank()) save(items().also { it.add(0, false to t.trim().take(60)) })
    }

    override fun onTap() {}

    override fun onTouchEvent(e: MotionEvent): Boolean {
        if (e.actionMasked == MotionEvent.ACTION_UP && isClickable) {
            val all = items()
            val open = all.filter { !it.first }
            val idx = ((e.y - rowTop) / rowH).toInt()
            if (e.y > rowTop && idx in open.indices) {
                val target = open[idx]
                save(all.also { l -> val i = l.indexOf(target); l[i] = true to target.second })
                com.liquidos.launcher.ui.Haptics.tick(this)
                return true
            } else if (e.y < rowTop) { add(); return true }
        }
        return super.onTouchEvent(e)
    }

    override fun onDraw(c: Canvas) {
        super.onDraw(c)
        val w = width.toFloat(); val h = height.toFloat(); val pad = min(w, h) * 0.1f
        val open = items().filter { !it.first }
        text(c, open.size.toString(), pad, pad + h * 0.26f, h * (if (wide) 0.3f else 0.26f), Fonts.light, blue)
        val titleX = if (wide) pad + h * 0.3f else pad
        text(c, "Reminders", titleX, if (wide) pad + h * 0.2f else pad + h * 0.38f, h * 0.095f, Fonts.bold, Color.WHITE)
        rowTop = if (wide) pad + h * 0.34f else pad + h * 0.44f
        rowH = h * 0.17f
        val maxRows = ((h - rowTop - pad * 0.4f) / rowH).toInt().coerceAtLeast(1)
        if (open.isEmpty()) {
            text(c, "All done", pad, rowTop + rowH * 0.7f, h * 0.085f, Fonts.medium, 0x99FFFFFF.toInt())
            return
        }
        open.take(maxRows).forEachIndexed { i, (_, t) ->
            val cy = rowTop + rowH * (i + 0.5f)
            p.style = Paint.Style.STROKE; p.strokeWidth = h * 0.018f; p.color = blue
            c.drawCircle(pad + h * 0.045f, cy, h * 0.045f, p)
            p.style = Paint.Style.FILL
            text(c, t, pad + h * 0.14f, cy + h * 0.03f, h * 0.085f, Fonts.regular, Color.WHITE, maxW = w - pad * 2 - h * 0.14f)
        }
    }
}

/** Photos: a recent picture from the gallery (changes every 30 minutes). Needs the storage permission. */
class PhotosWidget(ctx: Context, private val item: WidgetItem) : BaseWidget(ctx) {
    private var bmp: Bitmap? = null
    private val shaderPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val m = Matrix()
    private val main = Handler(Looper.getMainLooper())
    private var loadedFor = -1L

    private fun granted() = context.checkSelfPermission(Manifest.permission.READ_EXTERNAL_STORAGE) == PackageManager.PERMISSION_GRANTED

    override fun onTap() { if (!granted()) actions?.requestPhotosPermission() else { loadedFor = -1; load() } }

    override fun onAttachedToWindow() { super.onAttachedToWindow(); load() }

    private fun load() {
        if (!granted()) return
        val slot = System.currentTimeMillis() / (30 * 60_000L)
        if (slot == loadedFor && bmp != null) return
        loadedFor = slot
        val app = context.applicationContext
        val target = (resources.displayMetrics.widthPixels * (if (item.spanX >= 4) 1f else 0.5f)).toInt().coerceAtLeast(160)
        Background.io.execute {
            var out: Bitmap? = null
            try {
                val uri = MediaStore.Images.Media.EXTERNAL_CONTENT_URI
                val ids = ArrayList<Long>()
                app.contentResolver.query(uri, arrayOf(MediaStore.Images.Media._ID), null, null, MediaStore.Images.Media.DATE_ADDED + " DESC")?.use { cur ->
                    while (cur.moveToNext() && ids.size < 24) ids.add(cur.getLong(0))
                }
                if (ids.isNotEmpty()) {
                    val id = ids[((slot + item.id.hashCode().toLong().let { Math.abs(it) }) % ids.size).toInt()]
                    val u = ContentUris.withAppendedId(uri, id)
                    val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                    app.contentResolver.openInputStream(u)?.use { BitmapFactory.decodeStream(it, null, o) }
                    var s = 1
                    while (o.outWidth / (s * 2) >= target && o.outHeight / (s * 2) >= target) s *= 2
                    val o2 = BitmapFactory.Options().apply { inSampleSize = s }
                    out = app.contentResolver.openInputStream(u)?.use { BitmapFactory.decodeStream(it, null, o2) }
                }
            } catch (_: Exception) { }
            main.post { if (out != null) { bmp = out; shaderPaint.shader = BitmapShader(out, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP); invalidate() } }
        }
    }

    override fun onDraw(c: Canvas) {
        super.onDraw(c)
        val w = width.toFloat(); val h = height.toFloat()
        val b = bmp
        if (b == null) {
            Glyphs.draw(c, Glyphs.G.PHOTO, w / 2, h * 0.45f, h * 0.3f, 0xCCFFFFFF.toInt())
            text(c, if (granted()) "No photos" else "Tap to allow Photos", w / 2, h * 0.78f, h * 0.085f, Fonts.medium, 0xCCFFFFFF.toInt(), Paint.Align.CENTER, w * 0.9f)
            return
        }
        val s = maxOf(w / b.width, h / b.height)
        m.reset(); m.setScale(s, s); m.postTranslate((w - b.width * s) / 2f, (h - b.height * s) / 2f)
        shaderPaint.shader?.let { (it as BitmapShader).setLocalMatrix(m) }
        c.drawRoundRect(0f, 0f, w, h, cornerRadius, cornerRadius, shaderPaint)
    }
}

/** Activity: concentric rings from the step counter — Move (steps), Exercise (walking minutes) and Distance. */
class ActivityWidget(ctx: Context, private val item: WidgetItem) : BaseWidget(ctx) {
    private val cb: () -> Unit = { invalidate() }
    private val arc = android.graphics.RectF()

    override fun onAttachedToWindow() { super.onAttachedToWindow(); StepCounter.add(context, cb) }
    override fun onDetachedFromWindow() { StepCounter.remove(cb); super.onDetachedFromWindow() }

    override fun onDraw(c: Canvas) {
        super.onDraw(c)
        val w = width.toFloat(); val h = height.toFloat()
        val goal = (item.options["goal"] ?: "8000").toIntOrNull() ?: 8000
        val steps = StepCounter.today
        val cx = w * 0.5f; val cy = h * 0.43f
        val r0 = min(w, h) * 0.34f; val sw = r0 * 0.24f
        val rings = listOf(
            Triple(steps / goal.toFloat(), 0xFFFF2D55.toInt(), r0),
            Triple((steps / 100f) / 30f, 0xFFA6FF00.toInt(), r0 - sw * 1.15f),
            Triple((steps * 0.75f / 1000f) / (goal * 0.75f / 1000f), 0xFF00D4FF.toInt(), r0 - sw * 2.3f))
        p.style = Paint.Style.STROKE; p.strokeWidth = sw; p.strokeCap = Paint.Cap.ROUND
        for ((frac, col, r) in rings) {
            p.color = (col and 0xFFFFFF) or 0x40000000
            c.drawCircle(cx, cy, r, p)
            p.color = col
            arc.set(cx - r, cy - r, cx + r, cy + r)
            c.drawArc(arc, -90f, 360f * frac.coerceIn(0.001f, 1f), false, p)
        }
        p.style = Paint.Style.FILL
        val label = if (!StepCounter.available) "No step sensor" else String.format(Locale.getDefault(), "%,d steps", steps)
        text(c, label, w / 2, h * 0.9f, h * 0.085f, Fonts.medium, Color.WHITE, Paint.Align.CENTER, w * 0.9f)
    }
}

/** Stocks: delayed quotes (stooq.com) for the symbols chosen in Edit Widget. */
class StocksWidget(ctx: Context, private val item: WidgetItem, private val wide: Boolean) : BaseWidget(ctx) {
    private val cb: () -> Unit = { invalidate() }
    private fun symbols() = StocksRepository.parseSymbols(item.options["symbols"])

    override fun onAttachedToWindow() { super.onAttachedToWindow(); StocksRepository.add(cb); StocksRepository.refresh(symbols()) }
    override fun onDetachedFromWindow() { StocksRepository.remove(cb); super.onDetachedFromWindow() }
    override fun onTap() { StocksRepository.refresh(symbols()) }

    override fun onDraw(c: Canvas) {
        super.onDraw(c)
        val w = width.toFloat(); val h = height.toFloat(); val pad = min(w, h) * 0.1f
        val syms = symbols().take(if (wide) 3 else 3)
        val rowH = (h - pad * 2) / (syms.size.coerceAtLeast(1)) 
        syms.forEachIndexed { i, s ->
            val q = StocksRepository.quote(s)
            val cy = pad + rowH * (i + 0.5f)
            text(c, StocksRepository.label(s), pad, cy + h * 0.04f, h * (if (wide) 0.11f else 0.1f), Fonts.bold, Color.WHITE, maxW = w * 0.4f)
            if (q == null) {
                text(c, if (StocksRepository.failed) "Offline" else "…", w - pad, cy + h * 0.04f, h * 0.09f, Fonts.medium, 0x99FFFFFF.toInt(), Paint.Align.RIGHT)
            } else {
                val up = q.changePct >= 0
                val col = if (up) 0xFF30D158.toInt() else 0xFFFF453A.toInt()
                text(c, String.format(Locale.US, "%.2f", q.price), w - pad, cy - h * 0.005f, h * 0.095f, Fonts.medium, Color.WHITE, Paint.Align.RIGHT, w * 0.5f)
                text(c, String.format(Locale.US, "%+.2f%%", q.changePct), w - pad, cy + h * 0.085f, h * 0.075f, Fonts.regular, col, Paint.Align.RIGHT, w * 0.5f)
            }
        }
    }
}

/** Month at a glance (4×4): today circled in the accent colour. */
class CalendarMonthWidget(ctx: Context, private val item: WidgetItem) : BaseWidget(ctx) {
    override fun onTap() { actions?.openCalendar() }

    override fun onDraw(c: Canvas) {
        super.onDraw(c)
        val w = width.toFloat(); val h = height.toFloat(); val pad = w * 0.06f
        val accent = WidgetConfig.accentColor(item.options["accent"])
        val now = Calendar.getInstance()
        val month = now.getDisplayName(Calendar.MONTH, Calendar.LONG, Locale.getDefault())?.uppercase(Locale.getDefault()).orEmpty()
        text(c, month, pad, pad + h * 0.06f, h * 0.06f, Fonts.bold, accent)
        val first = Calendar.getInstance().apply { set(Calendar.DAY_OF_MONTH, 1) }
        val startCol = (first.get(Calendar.DAY_OF_WEEK) - first.firstDayOfWeek + 7) % 7
        val days = now.getActualMaximum(Calendar.DAY_OF_MONTH)
        val cw = (w - pad * 2) / 7f
        val top = pad + h * 0.16f
        val rows = 6
        val ch = (h - top - pad * 0.6f) / rows
        val letters = "SMTWTFS"
        for (i in 0 until 7) {
            val d = (first.firstDayOfWeek - 1 + i) % 7
            text(c, letters[d].toString(), pad + cw * (i + 0.5f), top - h * 0.015f, h * 0.045f, Fonts.medium, 0x99FFFFFF.toInt(), Paint.Align.CENTER)
        }
        for (day in 1..days) {
            val idx = startCol + day - 1
            val col = idx % 7; val row = idx / 7
            val cx = pad + cw * (col + 0.5f); val cy = top + ch * (row + 0.5f)
            val today = day == now.get(Calendar.DAY_OF_MONTH)
            if (today) { p.style = Paint.Style.FILL; p.color = accent; c.drawCircle(cx, cy, min(cw, ch) * 0.42f, p) }
            text(c, day.toString(), cx, cy + h * 0.02f, h * 0.055f, if (today) Fonts.bold else Fonts.regular, Color.WHITE, Paint.Align.CENTER)
        }
    }
}
