package com.liquidos.launcher.ui

import android.content.Context
import android.graphics.Canvas
import android.graphics.Matrix
import android.graphics.Paint
import android.util.AttributeSet
import android.view.View
import com.liquidos.launcher.core.GlassEngine

/** Draws the launcher wallpaper (never the Android system wallpaper window) at 1:1 screen pixels. */
class WallpaperView @JvmOverloads constructor(context: Context, attrs: AttributeSet? = null) :
    View(context, attrs), GlassEngine.Listener {

    private val p = Paint(Paint.FILTER_BITMAP_FLAG)
    private val m = Matrix()
    private val loc = IntArray(2)
    /** 0..1 overlay darkening (App Library / Spotlight push-back). */
    var dim = 0f
        set(v) { field = v; invalidate() }
    /** When true, draws the frosted copy instead (overlay backdrops). */
    var blurred = false
        set(v) { field = v; invalidate() }

    override fun onAttachedToWindow() { super.onAttachedToWindow(); GlassEngine.add(this) }
    override fun onDetachedFromWindow() { GlassEngine.remove(this); super.onDetachedFromWindow() }
    override fun onGlassChanged() = invalidate()

    override fun onDraw(c: Canvas) {
        val b = (if (blurred) GlassEngine.blurred else GlassEngine.wallpaper)
        if (b == null || b.isRecycled) { c.drawColor(0xFF10131C.toInt()); return }
        getLocationOnScreen(loc)
        m.reset()
        m.setScale(GlassEngine.screenW / b.width.toFloat(), GlassEngine.screenH / b.height.toFloat())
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
