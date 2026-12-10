package com.liquidos.launcher.ui

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Shader
import android.graphics.BitmapShader
import android.graphics.Bitmap
import android.view.View
import com.liquidos.launcher.core.GlassEngine

/** Lightweight Liquid Glass fill for custom-drawn views (folder icons, widgets, sliders). */
class GlassPainter(private val view: View) {
    private val blurPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val rim = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private var bound: Bitmap? = null
    private var shader: BitmapShader? = null
    private val m = Matrix()
    private val loc = IntArray(2)
    private var rimH = -1f

    fun draw(c: Canvas, path: Path, height: Float, dark: Boolean = false, extraTint: Float = 0f, offsetX: Float = 0f, offsetY: Float = 0f) {
        val b = GlassEngine.blurred
        if (b !== bound) {
            bound = b
            shader = if (b != null && !b.isRecycled) BitmapShader(b, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP) else null
            blurPaint.shader = shader
        }
        view.getLocationOnScreen(loc)
        val level = GlassEngine.level
        if (A11y.reduceTransparency) {
            fill.color = A11y.solid(if (dark) 1 else 0); c.drawPath(path, fill)
            rim.shader = null; rim.strokeWidth = maxOf(1f, view.dp(0.75f)); rimH = -1f
            rim.color = if (A11y.increaseContrast) (if (Appearance.dark()) 0xA6FFFFFF.toInt() else 0x8C000000.toInt()) else 0x24000000
            c.drawPath(path, rim)
            return
        }
        shader?.let { sh ->
            m.setScale(GlassEngine.screenW / b!!.width.toFloat(), GlassEngine.screenH / b.height.toFloat())
            m.postTranslate(-loc[0] - offsetX, -loc[1] - offsetY)
            sh.setLocalMatrix(m)
            c.drawPath(path, blurPaint)
        } ?: run { fill.color = 0xFF3A4660.toInt(); c.drawPath(path, fill) }
        fill.color = if (dark) Color.argb((255 * (0.18f + 0.32f * level + extraTint)).toInt().coerceIn(0, 255), 20, 20, 24)
        else if (Appearance.dark()) Color.argb((255 * (0.14f + 0.30f * level + extraTint)).toInt().coerceIn(0, 255), 52, 52, 60)
        else Color.argb((255 * (0.10f + 0.30f * level + extraTint)).toInt().coerceIn(0, 255), 255, 255, 255)
        c.drawPath(path, fill)
        if (rimH != height) {
            rimH = height
            rim.shader = LinearGradient(0f, 0f, 0f, height, 0xA6FFFFFF.toInt(), 0x4DFFFFFF, Shader.TileMode.CLAMP)
            rim.strokeWidth = maxOf(1f, view.dp(1f))
        }
        c.drawPath(path, rim)
    }
}
