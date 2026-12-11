package com.liquidos.launcher.ui

import android.content.Context
import android.graphics.Canvas
import android.graphics.Matrix
import android.graphics.Paint
import android.util.AttributeSet
import android.view.View
import com.liquidos.launcher.core.GlassEngine
import com.liquidos.launcher.core.Prefs

/**
 * Tilt source for wallpaper parallax. One accelerometer listener shared by every [WallpaperView] that asks for
 * parallax, registered only while at least one of them is on screen. The resting pose slowly becomes the new
 * centre (high-pass), so holding the phone at an angle doesn't leave the wallpaper pinned to one side.
 */
object Parallax : android.hardware.SensorEventListener {
    /** Current shift in -1..1 on each axis. */
    @Volatile var dx = 0f; private set
    @Volatile var dy = 0f; private set
    private val views = java.util.concurrent.CopyOnWriteArraySet<View>()
    private var sm: android.hardware.SensorManager? = null
    private var registered = false
    private var nx = 0f; private var ny = 0f; private var primed = false
    private var lastDx = 0f; private var lastDy = 0f

    fun attach(v: View) {
        views.add(v)
        if (!registered) {
            val m = v.context.applicationContext.getSystemService(Context.SENSOR_SERVICE) as? android.hardware.SensorManager ?: return
            val s = m.getDefaultSensor(android.hardware.Sensor.TYPE_ACCELEROMETER) ?: return
            sm = m; primed = false
            registered = m.registerListener(this, s, android.hardware.SensorManager.SENSOR_DELAY_UI)
        }
    }

    fun detach(v: View) {
        views.remove(v)
        if (views.isEmpty() && registered) { sm?.unregisterListener(this); registered = false }
    }

    override fun onAccuracyChanged(sensor: android.hardware.Sensor?, accuracy: Int) {}

    override fun onSensorChanged(e: android.hardware.SensorEvent) {
        val x = e.values[0]; val y = e.values[1]
        if (!primed) { nx = x; ny = y; primed = true }
        nx += (x - nx) * 0.01f; ny += (y - ny) * 0.01f
        val tx = ((nx - x) / 3.5f).coerceIn(-1f, 1f)
        val ty = ((y - ny) / 3.5f).coerceIn(-1f, 1f)
        dx += (tx - dx) * 0.18f; dy += (ty - dy) * 0.18f
        if (Math.abs(dx - lastDx) > 0.015f || Math.abs(dy - lastDy) > 0.015f) {
            lastDx = dx; lastDy = dy
            for (v in views) v.postInvalidateOnAnimation()
        }
    }
}

/** Draws the launcher wallpaper (never the Android system wallpaper window) at 1:1 screen pixels. */
class WallpaperView @JvmOverloads constructor(context: Context, attrs: AttributeSet? = null) :
    View(context, attrs), GlassEngine.Listener {

    private val p = Paint(Paint.FILTER_BITMAP_FLAG)
    private val m = Matrix()
    private val loc = IntArray(2)
    /** 0..1 overlay darkening (App Library / Spotlight push-back). */
    var dim = 0f
        set(v) { field = v; invalidate() }
    /** Draw this picture instead of the shared wallpaper (a Lock Screen with its own wallpaper). */
    var source: android.graphics.Bitmap? = null
        set(v) { field = v; invalidate() }
    /** When true, draws the frosted copy instead (overlay backdrops). */
    var blurred = false
        set(v) { field = v; invalidate() }
    /** Shift slightly with device tilt (Home / Lock Screen only; off with Reduce Motion or Settings → Wallpaper → Parallax). */
    var parallax = false
        set(v) {
            field = v
            if (isAttachedToWindow) { if (v) Parallax.attach(this) else Parallax.detach(this) }
            invalidate()
        }

    override fun onAttachedToWindow() { super.onAttachedToWindow(); GlassEngine.add(this); if (parallax) Parallax.attach(this) }
    override fun onDetachedFromWindow() { GlassEngine.remove(this); Parallax.detach(this); super.onDetachedFromWindow() }
    override fun onGlassChanged() = invalidate()

    override fun onDraw(c: Canvas) {
        val b = source?.takeIf { !it.isRecycled } ?: (if (blurred) GlassEngine.blurred else GlassEngine.wallpaper)
        if (b == null || b.isRecycled) { c.drawColor(0xFF10131C.toInt()); return }
        getLocationOnScreen(loc)
        m.reset()
        m.setScale(GlassEngine.screenW / b.width.toFloat(), GlassEngine.screenH / b.height.toFloat())
        if (parallax && Prefs.parallax && !Prefs.reduceMotion) {
            // zoom a hair past the edges so the shift never reveals the border, then slide by the tilt
            val reach = GlassEngine.screenW * 0.02f
            val s = 1f + 2f * reach / GlassEngine.screenW
            m.postScale(s, s, GlassEngine.screenW / 2f, GlassEngine.screenH / 2f)
            m.postTranslate(Parallax.dx * reach, Parallax.dy * reach)
        }
        m.postTranslate(-loc[0].toFloat(), -loc[1].toFloat())
        c.drawBitmap(b, m, p)
        if (dim > 0f) c.drawColor(((dim * 255).toInt().coerceIn(0, 255) shl 24))
    }
}

/** Draws the wallpaper's depth ribbon (see [com.liquidos.launcher.core.WallpaperFactory.depthMask]) above the clock. */
class DepthOverlayView(context: Context) : View(context), GlassEngine.Listener {
    private val p = Paint(Paint.FILTER_BITMAP_FLAG)
    private val m = Matrix()
    private val loc = IntArray(2)
    private val prefL: (String) -> Unit = { if (it == "depth_effect") invalidate() }

    override fun onAttachedToWindow() { super.onAttachedToWindow(); GlassEngine.add(this); com.liquidos.launcher.core.Prefs.addListener(prefL) }
    override fun onDetachedFromWindow() { GlassEngine.remove(this); com.liquidos.launcher.core.Prefs.removeListener(prefL); super.onDetachedFromWindow() }
    override fun onGlassChanged() = invalidate()

    override fun onDraw(c: Canvas) {
        if (!com.liquidos.launcher.core.Prefs.depthEffect) return
        val d = GlassEngine.depth ?: return
        val w = GlassEngine.wallpaper ?: return
        if (d.isRecycled) return
        getLocationOnScreen(loc)
        m.reset()
        m.setScale(GlassEngine.screenW / w.width.toFloat(), GlassEngine.screenH / w.height.toFloat())
        m.postTranslate(-loc[0].toFloat(), -loc[1].toFloat())
        c.drawBitmap(d, m, p)
    }
}
