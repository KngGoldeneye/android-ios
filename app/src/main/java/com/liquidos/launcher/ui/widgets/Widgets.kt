package com.liquidos.launcher.ui.widgets

import android.Manifest
import android.content.ContentUris
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Shader
import android.os.Handler
import android.os.Looper
import android.provider.CalendarContract
import android.text.TextPaint
import android.text.TextUtils
import android.text.format.DateFormat
import com.liquidos.launcher.core.LauncherNotificationService
import com.liquidos.launcher.core.SystemStateMonitor
import com.liquidos.launcher.core.WeatherRepository
import com.liquidos.launcher.core.WidgetItem
import com.liquidos.launcher.core.WidgetType
import com.liquidos.launcher.ui.Fonts
import com.liquidos.launcher.ui.Glyphs
import com.liquidos.launcher.ui.LiquidGlassView
import com.liquidos.launcher.ui.dp
import java.util.Calendar
import java.util.Locale
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin

/** Next calendar event (cached; refreshed off the main thread once a minute). */
object CalendarRepository {
    data class Event(val title: String, val begin: Long, val allDay: Boolean)
    var next: Event? = null; private set
    private val io = com.liquidos.launcher.core.Background.serial()
    private val main = Handler(Looper.getMainLooper())
    private var lastQuery = 0L

    fun hasPermission(ctx: Context) = ctx.checkSelfPermission(Manifest.permission.READ_CALENDAR) == PackageManager.PERMISSION_GRANTED

    fun refresh(ctx: Context, done: () -> Unit) {
        if (!hasPermission(ctx) || System.currentTimeMillis() - lastQuery < 55_000) return
        lastQuery = System.currentTimeMillis()
        val app = ctx.applicationContext
        io.execute {
            var ev: Event? = null
            try {
                val now = System.currentTimeMillis()
                val end = Calendar.getInstance().apply { set(Calendar.HOUR_OF_DAY, 23); set(Calendar.MINUTE, 59) }.timeInMillis
                val uri = CalendarContract.Instances.CONTENT_URI.buildUpon().also {
                    ContentUris.appendId(it, now); ContentUris.appendId(it, end + 24 * 3600_000L)
                }.build()
                app.contentResolver.query(uri, arrayOf(CalendarContract.Instances.TITLE, CalendarContract.Instances.BEGIN, CalendarContract.Instances.ALL_DAY),
                    null, null, CalendarContract.Instances.BEGIN + " ASC")?.use { c ->
                    while (c.moveToNext()) {
                        val begin = c.getLong(1)
                        val allDay = c.getInt(2) == 1
                        if (begin >= now - 30 * 60_000 || allDay) { ev = Event(c.getString(0) ?: "Event", begin, allDay); break }
                    }
                }
            } catch (_: Exception) { }
            main.post { next = ev; done() }
        }
    }
}

object WidgetFactory {
    fun create(ctx: Context, item: WidgetItem, actions: WidgetActions): android.view.View = when (item.type) {
        WidgetType.CLOCK -> ClockWidget(ctx).also { it.actions = actions; it.options = item.options }
        WidgetType.WEATHER -> WeatherWidget(ctx).also { it.actions = actions; it.options = item.options }
        WidgetType.BATTERY -> BatteryWidget(ctx).also { it.actions = actions }
        WidgetType.CALENDAR -> CalendarWidget(ctx).also { it.actions = actions; it.options = item.options }
        WidgetType.DASHBOARD -> DashboardWidget(ctx).also { it.actions = actions }
        WidgetType.STACK -> StackWidget(ctx).also { it.actions = actions; it.options = item.options }
        WidgetType.NOTES -> NotesWidget(ctx, item, false).also { it.actions = actions }
        WidgetType.NOTES_WIDE -> NotesWidget(ctx, item, true).also { it.actions = actions }
        WidgetType.REMINDERS -> RemindersWidget(ctx, item, false).also { it.actions = actions }
        WidgetType.REMINDERS_WIDE -> RemindersWidget(ctx, item, true).also { it.actions = actions }
        WidgetType.PHOTOS, WidgetType.PHOTOS_WIDE, WidgetType.PHOTOS_LARGE -> PhotosWidget(ctx, item).also { it.actions = actions }
        WidgetType.ACTIVITY -> ActivityWidget(ctx, item).also { it.actions = actions }
        WidgetType.STOCKS -> StocksWidget(ctx, item, false).also { it.actions = actions }
        WidgetType.STOCKS_WIDE -> StocksWidget(ctx, item, true).also { it.actions = actions }
        WidgetType.CALENDAR_MONTH -> CalendarMonthWidget(ctx, item).also { it.actions = actions; it.options = item.options }
    }
}

interface WidgetActions {
    fun openClock()
    fun openCalendar()
    fun openWeather()
    fun openBattery()
    fun requestWeatherPermission()
    fun requestCalendarPermission()
    fun requestPhotosPermission()
}

/** Base: a LiquidGlassView with live data subscriptions while attached. */
abstract class BaseWidget(ctx: Context) : LiquidGlassView(ctx), SystemStateMonitor.Listener {
    var actions: WidgetActions? = null
    /** "Edit Widget" choices; widgets read what they support (see [WidgetConfig]). */
    var options: Map<String, String> = emptyMap()
        set(v) { field = v; invalidate() }
    protected val tp = TextPaint(Paint.ANTI_ALIAS_FLAG or Paint.SUBPIXEL_TEXT_FLAG).apply { color = Color.WHITE; fontFeatureSettings = "tnum" }
    protected val p = Paint(Paint.ANTI_ALIAS_FLAG)
    protected val rect = RectF()
    protected val cal: Calendar = Calendar.getInstance()
    private val weatherL: () -> Unit = { invalidate() }
    private val notifL: () -> Unit = { invalidate() }

    init {
        cornerRadius = dp(20f)
        isClickable = true
        setOnClickListener { onTap() }
    }

    open fun onTap() {}

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        SystemStateMonitor.add(this)
        WeatherRepository.add(weatherL)
        LauncherNotificationService.add(notifL)
        WeatherRepository.refresh(context)
        CalendarRepository.refresh(context) { invalidate() }
    }

    override fun onDetachedFromWindow() {
        SystemStateMonitor.remove(this)
        WeatherRepository.remove(weatherL)
        LauncherNotificationService.remove(notifL)
        super.onDetachedFromWindow()
    }

    override fun onSystemStateChanged() {
        CalendarRepository.refresh(context) { invalidate() }
        invalidate()
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        cornerRadius = min(w, h) * 0.135f
        super.onSizeChanged(w, h, oldw, oldh)
    }

    override fun onDraw(c: Canvas) {
        // Home Screen icon style carries over to widgets: Clear = clearer glass, Dark = a darker body
        when (com.liquidos.launcher.core.IconStyle.resolve(com.liquidos.launcher.core.Prefs.iconStyle)) {
            com.liquidos.launcher.core.IconStyle.CLEAR -> { if (tintScale != 0.35f) tintScale = 0.35f }
            com.liquidos.launcher.core.IconStyle.DARK -> { if (tintScale != 1f) tintScale = 1f; if (glassStyle != STYLE_DARK) glassStyle = STYLE_DARK }
            else -> { if (tintScale != 1f) tintScale = 1f; if (glassStyle != STYLE_LIGHT) glassStyle = STYLE_LIGHT }
        }
        super.onDraw(c)
    }

    protected fun text(c: Canvas, s: String, x: Float, y: Float, size: Float, tf: android.graphics.Typeface, color: Int = Color.WHITE,
                       align: Paint.Align = Paint.Align.LEFT, maxW: Float = 0f) {
        tp.textSize = size; tp.typeface = tf; tp.color = color; tp.textAlign = align
        // shrink to fit (down to 62%) before resorting to an ellipsis, so text adapts to any screen shape
        if (maxW > 0) {
            val need = tp.measureText(s)
            if (need > maxW) tp.textSize = maxOf(size * 0.62f, size * maxW / need)
        }
        val t = if (maxW > 0) TextUtils.ellipsize(s, tp, maxW, TextUtils.TruncateAt.END).toString() else s
        c.drawText(t, x, y, tp)
    }

    protected fun timeString(): String {
        cal.timeInMillis = System.currentTimeMillis()
        return DateFormat.format(if (DateFormat.is24HourFormat(context)) "H:mm" else "h:mm", cal).toString()
    }

    /** Draws a weather glyph centred at (cx,cy) with size s. */
    protected fun weatherGlyph(c: Canvas, kind: Int, cx: Float, cy: Float, s: Float) {
        val sun = kind == 0 || kind == 1
        if (sun) {
            p.shader = null; p.color = 0xFFFFD60A.toInt()
            val r = if (kind == 0) s * 0.32f else s * 0.24f
            val sx = if (kind == 0) cx else cx - s * 0.16f
            val sy = if (kind == 0) cy else cy - s * 0.14f
            c.drawCircle(sx, sy, r, p)
        }
        if (kind >= 1) {
            p.color = Color.WHITE
            val y = cy + s * 0.08f
            c.drawCircle(cx - s * 0.18f, y, s * 0.18f, p)
            c.drawCircle(cx + s * 0.05f, y - s * 0.1f, s * 0.24f, p)
            c.drawCircle(cx + s * 0.27f, y + s * 0.02f, s * 0.15f, p)
            rect.set(cx - s * 0.36f, y, cx + s * 0.42f, y + s * 0.17f)
            c.drawRoundRect(rect, s * 0.08f, s * 0.08f, p)
        }
        val gs = s * 0.5f
        when (kind) {
            3 -> Glyphs.draw(c, Glyphs.G.RAIN, cx, cy + s * 0.02f, s * 1.1f, 0xFF64D2FF.toInt())
            4 -> Glyphs.draw(c, Glyphs.G.SNOW, cx, cy + s * 0.46f, gs * 0.6f, Color.WHITE)
            5 -> Glyphs.draw(c, Glyphs.G.BOLT, cx, cy + s * 0.46f, gs * 0.8f, 0xFFFFD60A.toInt())
        }
    }

    protected fun batteryRing(c: Canvas, cx: Float, cy: Float, r: Float, stroke: Float) {
        val s = SystemStateMonitor
        p.style = Paint.Style.STROKE; p.strokeWidth = stroke; p.strokeCap = Paint.Cap.ROUND
        p.color = 0x33FFFFFF
        c.drawCircle(cx, cy, r, p)
        p.color = when { s.charging -> 0xFF30D158.toInt(); s.powerSave -> 0xFFFFD60A.toInt(); s.batteryLevel <= 20 -> 0xFFFF453A.toInt(); else -> 0xFF30D158.toInt() }
        rect.set(cx - r, cy - r, cx + r, cy + r)
        c.drawArc(rect, -90f, 360f * s.batteryLevel / 100f, false, p)
        p.style = Paint.Style.FILL
        // phone glyph
        p.color = Color.WHITE
        val pw = r * 0.5f; val ph = r * 0.9f
        rect.set(cx - pw / 2, cy - ph / 2, cx + pw / 2, cy + ph / 2)
        p.style = Paint.Style.STROKE; p.strokeWidth = stroke * 0.32f
        c.drawRoundRect(rect, pw * 0.22f, pw * 0.22f, p)
        p.style = Paint.Style.FILL
        if (s.charging) {
            val path = Path().apply {
                moveTo(cx + r * 0.08f, cy - r * 0.3f); lineTo(cx - r * 0.14f, cy + r * 0.04f); lineTo(cx - r * 0.01f, cy + r * 0.04f)
                lineTo(cx - r * 0.08f, cy + r * 0.3f); lineTo(cx + r * 0.14f, cy - r * 0.04f); lineTo(cx + r * 0.01f, cy - r * 0.04f); close()
            }
            c.drawPath(path, p)
        }
    }
}

class ClockWidget(ctx: Context) : BaseWidget(ctx) {
    // ticks only while the window is visible (not when another app or the screen-off is in front), and once a minute when there is no second hand to move
    private val tick = object : Runnable { override fun run() { if (windowVisibility != VISIBLE) return; invalidate(); postDelayed(this, nextTickMs()) } }
    private fun showSeconds() = options["seconds"] != "off" && !com.liquidos.launcher.core.UltraSaver.active
    private fun nextTickMs(): Long { val now = System.currentTimeMillis(); return if (showSeconds()) 1000 - now % 1000 else 60_000 - now % 60_000 }
    override fun onWindowVisibilityChanged(visibility: Int) { super.onWindowVisibilityChanged(visibility); removeCallbacks(tick); if (visibility == VISIBLE) post(tick) }
    override fun onAttachedToWindow() { super.onAttachedToWindow(); removeCallbacks(tick); post(tick) }
    override fun onDetachedFromWindow() { removeCallbacks(tick); super.onDetachedFromWindow() }
    override fun onTap() { actions?.openClock() }

    override fun onDraw(c: Canvas) {
        super.onDraw(c)
        val cx = width / 2f; val cy = height / 2f
        val r = min(width, height) * 0.42f
        // face
        p.style = Paint.Style.FILL; p.shader = null
        val dark = options["face"] == "dark"
        val ink = if (dark) 0xFFFFFFFF.toInt() else 0xFF1C1C1E.toInt()
        p.color = if (dark) 0xF21C1C1E.toInt() else 0xF2FFFFFF.toInt(); c.drawCircle(cx, cy, r, p)
        p.color = ink
        for (i in 0 until 60) {
            val a = Math.toRadians(i * 6.0)
            val major = i % 5 == 0
            val r1 = r * (if (major) 0.84f else 0.9f); val r2 = r * 0.95f
            p.strokeWidth = if (major) r * 0.035f else r * 0.012f
            c.drawLine(cx + (r1 * sin(a)).toFloat(), cy - (r1 * cos(a)).toFloat(), cx + (r2 * sin(a)).toFloat(), cy - (r2 * cos(a)).toFloat(), p)
        }
        for (n in listOf(12, 3, 6, 9)) {
            val a = Math.toRadians(n * 30.0)
            val rr = r * 0.66f
            tp.textSize = r * 0.24f; tp.typeface = Fonts.medium; tp.color = ink; tp.textAlign = Paint.Align.CENTER
            val fm = tp.fontMetrics
            c.drawText(n.toString(), cx + (rr * sin(a)).toFloat(), cy - (rr * cos(a)).toFloat() - (fm.ascent + fm.descent) / 2, tp)
        }
        cal.timeInMillis = System.currentTimeMillis()
        val sec = cal.get(Calendar.SECOND); val min = cal.get(Calendar.MINUTE); val hr = cal.get(Calendar.HOUR)
        p.strokeCap = Paint.Cap.ROUND
        hand(c, cx, cy, (hr + min / 60f) * 30f, r * 0.5f, r * 0.07f, ink)
        hand(c, cx, cy, (min + sec / 60f) * 6f, r * 0.78f, r * 0.05f, ink)
        if (showSeconds()) hand(c, cx, cy, sec * 6f, r * 0.86f, r * 0.02f, 0xFFFF9500.toInt(), tail = r * 0.18f)
        p.color = 0xFFFF9500.toInt(); c.drawCircle(cx, cy, r * 0.05f, p)
        p.color = Color.WHITE; c.drawCircle(cx, cy, r * 0.02f, p)
    }

    private fun hand(c: Canvas, cx: Float, cy: Float, deg: Float, len: Float, w: Float, color: Int, tail: Float = 0f) {
        val a = Math.toRadians(deg.toDouble())
        p.color = color; p.strokeWidth = w
        c.drawLine(cx - (tail * sin(a)).toFloat(), cy + (tail * cos(a)).toFloat(), cx + (len * sin(a)).toFloat(), cy - (len * cos(a)).toFloat(), p)
    }
}

class WeatherWidget(ctx: Context) : BaseWidget(ctx) {
    init { accentColor = 0x402A7BF5 }
    override fun onTap() {
        if (!WeatherRepository.hasPermission(context)) actions?.requestWeatherPermission()
        else { WeatherRepository.refresh(context, true); actions?.openWeather() }
    }

    override fun onDraw(c: Canvas) {
        super.onDraw(c)
        val w = width.toFloat(); val h = height.toFloat(); val pad = w * 0.1f
        val wx = WeatherRepository.current
        if (wx == null) {
            text(c, "Weather", pad, pad + h * 0.12f, h * 0.11f, Fonts.medium)
            weatherGlyph(c, 1, w / 2, h * 0.48f, h * 0.36f)
            text(c, if (WeatherRepository.hasPermission(context)) "Updating…" else "Tap to enable", w / 2, h * 0.86f, h * 0.085f, Fonts.medium, 0xCCFFFFFF.toInt(), Paint.Align.CENTER)
            return
        }
        text(c, wx.city, pad, pad + h * 0.1f, h * 0.1f, Fonts.medium, maxW = w - pad * 2 - h * 0.12f)
        Glyphs.draw(c, Glyphs.G.LOCATION, pad + tp.measureText(wx.city) + h * 0.07f, pad + h * 0.065f, h * 0.085f, Color.WHITE)
        val f = options["unit"] == "f"
        fun t(v: Int) = if (f) Math.round(v * 9f / 5f + 32f) else v
        text(c, "${t(wx.temp)}°", pad - w * 0.01f, pad + h * 0.42f, h * 0.3f, Fonts.light)
        weatherGlyph(c, WeatherRepository.glyph(wx.code), pad + h * 0.08f, h * 0.68f, h * 0.17f)
        text(c, wx.condition, pad, h * 0.85f - h * 0.0f, h * 0.085f, Fonts.medium, maxW = w - pad * 2)
        text(c, "H:${t(wx.high)}° L:${t(wx.low)}°", pad, h - pad * 0.7f, h * 0.085f, Fonts.medium, 0xE6FFFFFF.toInt())
    }
}

class BatteryWidget(ctx: Context) : BaseWidget(ctx) {
    override fun onTap() { actions?.openBattery() }
    override fun onDraw(c: Canvas) {
        super.onDraw(c)
        val w = width.toFloat(); val h = height.toFloat()
        val r = min(w, h) * 0.27f
        batteryRing(c, w / 2, h * 0.42f, r, r * 0.22f)
        text(c, "${SystemStateMonitor.batteryLevel}%", w / 2, h * 0.88f, h * 0.15f, Fonts.medium, Color.WHITE, Paint.Align.CENTER)
    }
}

class CalendarWidget(ctx: Context) : BaseWidget(ctx) {
    override fun onTap() {
        if (!CalendarRepository.hasPermission(context)) actions?.requestCalendarPermission() else actions?.openCalendar()
    }
    override fun onDraw(c: Canvas) {
        super.onDraw(c)
        val w = width.toFloat(); val h = height.toFloat(); val pad = w * 0.1f
        cal.timeInMillis = System.currentTimeMillis()
        val day = DateFormat.format("EEEE", cal).toString().uppercase(Locale.getDefault())
        val accent = WidgetConfig.accentColor(options["accent"])
        text(c, day, pad, pad + h * 0.08f, h * 0.085f, Fonts.bold, accent, maxW = w - pad * 2)
        text(c, cal.get(Calendar.DAY_OF_MONTH).toString(), pad - w * 0.01f, pad + h * 0.4f, h * 0.33f, Fonts.light)
        val ev = CalendarRepository.next
        val (t1, t2) = when {
            !CalendarRepository.hasPermission(context) -> "Tap to show" to "your events"
            ev == null -> "No more events" to "today"
            else -> ev.title to (if (ev.allDay) "All-day" else DateFormat.format(if (DateFormat.is24HourFormat(context)) "H:mm" else "h:mm a", ev.begin).toString())
        }
        p.color = accent
        rect.set(pad, h * 0.66f, pad + w * 0.022f, h * 0.88f); c.drawRoundRect(rect, w * 0.011f, w * 0.011f, p)
        text(c, t1, pad + w * 0.06f, h * 0.74f, h * 0.085f, Fonts.medium, maxW = w - pad * 2 - w * 0.06f)
        text(c, t2, pad + w * 0.06f, h * 0.86f, h * 0.075f, Fonts.regular, 0xB3FFFFFF.toInt(), maxW = w - pad * 2 - w * 0.06f)
    }
}

/** Extra-large 4x2 dashboard designed for at-a-glance reading on a 3.0" display. */
class DashboardWidget(ctx: Context) : BaseWidget(ctx) {
    override fun onTap() { actions?.openClock() }
    override fun onDraw(c: Canvas) {
        super.onDraw(c)
        val w = width.toFloat(); val h = minOf(height.toFloat(), w * 0.62f); val pad = h * 0.1f
        c.save(); c.translate(0f, (height - h) / 2f)
        val split = w * 0.54f
        // left: time + date + up next
        cal.timeInMillis = System.currentTimeMillis()
        text(c, DateFormat.format("EEE d MMM", cal).toString().uppercase(Locale.getDefault()), pad, pad + h * 0.08f, h * 0.085f, Fonts.bold, 0xFFFF453A.toInt(), maxW = split - pad * 1.5f)
        text(c, timeString(), pad - h * 0.01f, pad + h * 0.43f, h * 0.36f, Fonts.light, maxW = split - pad)
        val ev = CalendarRepository.next
        val nextLine = when {
            ev != null -> (if (ev.allDay) "" else DateFormat.format(if (DateFormat.is24HourFormat(context)) "H:mm " else "h:mm ", ev.begin).toString()) + ev.title
            LauncherNotificationService.mediaTitle != null -> LauncherNotificationService.mediaTitle.orEmpty()
            else -> "No more events today"
        }
        text(c, nextLine, pad, h - pad * 1.05f, h * 0.085f, Fonts.medium, 0xD9FFFFFF.toInt(), maxW = split - pad * 1.5f)
        // divider
        p.color = 0x33FFFFFF; c.drawRect(split, pad, split + maxOf(1f, dp(0.6f)), h - pad, p)
        // right top: weather
        val rx = split + pad
        val wx = WeatherRepository.current
        weatherGlyph(c, wx?.let { WeatherRepository.glyph(it.code) } ?: 1, rx + h * 0.1f, pad + h * 0.12f, h * 0.2f)
        text(c, wx?.let { "${it.temp}°" } ?: "--°", rx + h * 0.26f, pad + h * 0.2f, h * 0.2f, Fonts.regular, maxW = w - rx - h * 0.26f - pad)
        text(c, wx?.condition ?: "Weather", rx, pad + h * 0.36f, h * 0.08f, Fonts.medium, 0xCCFFFFFF.toInt(), maxW = w - rx - pad)
        // right bottom: battery ring + percent
        val r = h * 0.13f
        batteryRing(c, rx + r + h * 0.01f, h - pad - r - h * 0.02f, r, r * 0.24f)
        val s = SystemStateMonitor
        text(c, "${s.batteryLevel}%", rx + r * 2 + h * 0.08f, h - pad - r * 0.75f, h * 0.15f, Fonts.medium, maxW = w - rx - r * 2 - pad)
        text(c, if (s.charging) "Charging" else if (s.powerSave) "Low Power" else "Battery", rx + r * 2 + h * 0.08f, h - pad - r * 0.75f + h * 0.11f, h * 0.07f, Fonts.regular, 0xB3FFFFFF.toInt(), maxW = w - rx - r * 2 - pad)
        c.restore()
    }
}
