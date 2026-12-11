package com.liquidos.launcher.ui

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Typeface
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.view.MotionEvent
import android.view.View
import com.liquidos.launcher.core.Prefs
import com.liquidos.launcher.core.SystemStateMonitor
import java.util.Calendar
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin

/**
 * StandBy: while charging and lying on its side the phone shows a big always-on clock (digital / analog / large numerals).
 * The screen is portrait, so the content is rotated 90°. In a dark room Night Mode turns everything red.
 * Only active while the launcher is in the foreground; there is no way to keep a screen on from an Android 9 launcher otherwise.
 */
class StandByView(context: Context) : View(context), SensorEventListener {
    private val sm = context.getSystemService(Context.SENSOR_SERVICE) as SensorManager
    private val p = Paint(Paint.ANTI_ALIAS_FLAG)
    private var rotation = 0          // -90 or 90 (which side the phone lies on)
    private var dark = false
    private var running = false
    private val tick = object : Runnable { override fun run() { invalidate(); if (running) postDelayed(this, 1000) } }
    private val stateListener = object : SystemStateMonitor.Listener { override fun onSystemStateChanged() = evaluate() }
    private var gx = 0f
    /** The user tapped StandBy away: it stays away until the phone is lifted off its side or unplugged. */
    private var dismissed = false
    private var sideSince = 0L
    private val recheck = Runnable { evaluate() }

    init { visibility = GONE; setBackgroundColor(0xFF000000.toInt()); elevation = 80f * resources.displayMetrics.density; isClickable = true }

    /** Start/stop listening; called from the Activity's onResume/onPause. */
    fun setActive(active: Boolean) {
        if (active == running) return
        running = active
        if (active) {
            sm.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)?.let { sm.registerListener(this, it, SensorManager.SENSOR_DELAY_NORMAL) }
            sm.getDefaultSensor(Sensor.TYPE_LIGHT)?.let { sm.registerListener(this, it, SensorManager.SENSOR_DELAY_NORMAL) }
            SystemStateMonitor.add(stateListener)
            evaluate()
        } else {
            sm.unregisterListener(this); SystemStateMonitor.remove(stateListener)
            removeCallbacks(tick); removeCallbacks(recheck); visibility = GONE; sideSince = 0L
        }
    }

    private fun evaluate() {
        val sideways = abs(gx) > 6.5f
        val ready = Prefs.standBy && SystemStateMonitor.charging && sideways
        if (!sideways || !SystemStateMonitor.charging) dismissed = false     // re-arm once the phone is moved or unplugged
        val now = android.os.SystemClock.uptimeMillis()
        if (!ready) sideSince = 0L else if (sideSince == 0L) sideSince = now
        // it has to stay on its side for a moment, so brushing past the position (or opening the launcher on a
        // phone that is propped up) doesn't throw a black clock over the Home Screen
        val settled = ready && now - sideSince >= 2000L
        if (ready && !settled && !dismissed) { removeCallbacks(recheck); postDelayed(recheck, 2050L - (now - sideSince)) }
        val show = settled && !dismissed
        if (show && visibility != VISIBLE) { visibility = VISIBLE; removeCallbacks(tick); post(tick); keepScreenOn = true }
        if (!show && visibility == VISIBLE) { visibility = GONE; removeCallbacks(tick); keepScreenOn = false }
    }

    override fun onSensorChanged(e: SensorEvent) {
        when (e.sensor.type) {
            Sensor.TYPE_ACCELEROMETER -> {
                gx = e.values[0]
                rotation = if (gx > 0) 90 else -90
                evaluate(); if (visibility == VISIBLE) invalidate()
            }
            Sensor.TYPE_LIGHT -> { val d = e.values[0] < 8f; if (d != dark) { dark = d; invalidate() } }
        }
    }
    override fun onAccuracyChanged(s: Sensor?, a: Int) {}
    /** A tap puts the Home Screen back (StandBy returns after the phone is moved and laid down again). */
    override fun onTouchEvent(e: MotionEvent): Boolean {
        if (e.actionMasked == MotionEvent.ACTION_UP && visibility == VISIBLE) { dismissed = true; evaluate() }
        return true
    }

    override fun onDraw(c: Canvas) {
        val night = Prefs.standByNight && dark
        val col = if (night) 0xFFFF3B30.toInt() else 0xFFFFFFFF.toInt()
        val dim = if (night) 0xFF8A1F18.toInt() else 0xB3FFFFFF.toInt()
        val cal = Calendar.getInstance()
        val h = cal.get(Calendar.HOUR_OF_DAY); val m = cal.get(Calendar.MINUTE); val s = cal.get(Calendar.SECOND)
        val is24 = android.text.format.DateFormat.is24HourFormat(context)
        val hh = if (is24) h else (if (h % 12 == 0) 12 else h % 12)
        val time = "%d:%02d".format(hh, m)
        val date = android.text.format.DateFormat.format("EEEE d MMMM", cal).toString()
        val w = width.toFloat(); val hgt = height.toFloat()
        c.save()
        c.translate(w / 2, hgt / 2); c.rotate(rotation.toFloat())
        val lw = hgt; val lh = w                      // landscape drawing area
        when (Prefs.standByStyle) {
            1 -> analog(c, lw, lh, h, m, s, col, dim, date)
            2 -> {                                    // large numerals: hours and minutes stacked-width, fill the space
                p.typeface = Fonts.bold; p.color = col; p.textAlign = Paint.Align.CENTER
                p.textSize = lh * 0.95f
                val tw = p.measureText(time)
                if (tw > lw * 0.95f) p.textSize *= lw * 0.95f / tw
                c.drawText(time, 0f, p.textSize * 0.36f, p)
            }
            else -> {
                p.typeface = Fonts.thin; p.color = col; p.textAlign = Paint.Align.CENTER
                p.textSize = lh * 0.62f
                val tw = p.measureText(time)
                if (tw > lw * 0.9f) p.textSize *= lw * 0.9f / tw
                c.drawText(time, 0f, p.textSize * 0.1f, p)
                p.typeface = Fonts.medium; p.color = dim; p.textSize = lh * 0.09f
                c.drawText(date, 0f, lh * 0.38f, p)
            }
        }
        c.restore()
    }

    private fun analog(c: Canvas, lw: Float, lh: Float, h: Int, m: Int, s: Int, col: Int, dim: Int, date: String) {
        val r = min(lw, lh) * 0.44f
        p.style = Paint.Style.STROKE; p.strokeCap = Paint.Cap.ROUND
        p.color = dim; p.strokeWidth = r * 0.02f; c.drawCircle(0f, 0f, r, p)
        p.style = Paint.Style.FILL
        for (i in 0 until 12) {
            val a = Math.toRadians(i * 30.0)
            p.color = if (i % 3 == 0) col else dim
            c.drawCircle((sin(a) * r * 0.88f).toFloat(), (-cos(a) * r * 0.88f).toFloat(), r * (if (i % 3 == 0) 0.04f else 0.025f), p)
        }
        fun hand(angle: Double, len: Float, wd: Float, color: Int) {
            p.style = Paint.Style.STROKE; p.color = color; p.strokeWidth = wd
            c.drawLine(0f, 0f, (sin(angle) * len).toFloat(), (-cos(angle) * len).toFloat(), p)
        }
        hand(Math.toRadians(((h % 12) + m / 60.0) * 30), r * 0.5f, r * 0.06f, col)
        hand(Math.toRadians((m + s / 60.0) * 6), r * 0.78f, r * 0.04f, col)
        hand(Math.toRadians(s * 6.0), r * 0.85f, r * 0.015f, if (col == 0xFFFFFFFF.toInt()) 0xFFFF9F0A.toInt() else col)
        p.style = Paint.Style.FILL; p.color = col; c.drawCircle(0f, 0f, r * 0.04f, p)
    }
}
