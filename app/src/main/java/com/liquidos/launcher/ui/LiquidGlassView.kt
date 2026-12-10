package com.liquidos.launcher.ui

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.Outline
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Shader
import android.util.AttributeSet
import android.view.View
import android.view.ViewOutlineProvider
import android.widget.FrameLayout
import com.liquidos.launcher.R
import com.liquidos.launcher.core.GlassEngine
import com.liquidos.launcher.core.IosIconPackManager

/**
 * iOS 27 "Liquid Glass" panel for API 28.
 *
 * Draw order (all hardware-accelerated, no per-frame blur):
 *  1. the sharp wallpaper behind the view (BitmapShader, offset by the view's screen position) — the "clear" layer
 *  2. the pre-blurred wallpaper (1/4 scale, bilinear-upscaled) with alpha driven by the Translucency slider
 *  3. a light/dark tint
 *  4. inner refraction: a top-down specular lens gradient + an inner bottom shadow + an inset light edge
 *  5. the 1px specular rim, #4DFFFFFF (top-left) → #0DFFFFFF (bottom-right)
 */
open class LiquidGlassView @JvmOverloads constructor(
    context: Context, attrs: AttributeSet? = null, defStyle: Int = 0
) : FrameLayout(context, attrs, defStyle), GlassEngine.Listener {

    companion object {
        const val STYLE_LIGHT = 0
        const val STYLE_DARK = 1
        const val STYLE_CHROME = 2
    }

    var cornerRadius: Float = dp(22f)
        set(v) { field = v; rebuild(); invalidate() }
    /** Scales the white/dark body tint (1 = normal, lower = clearer glass, e.g. the dock). */
    var tintScale = 1f
        set(v) { field = v; invalidate() }
    var glassStyle: Int = STYLE_LIGHT
        set(v) { field = v; invalidate() }
    var squircle = false
        set(v) { field = v; rebuild(); invalidate() }
    var circle = false
        set(v) { field = v; rebuild(); invalidate() }
    /** Extra darkening (0..1), e.g. Control Center backdrop. */
    var dim = 0f
        set(v) { field = v; invalidate() }
    /** Highlight boost (0..1) used for pressed/selected glass. */
    var highlight = 0f
        set(v) { field = v; invalidate() }
    var drawRim = true
    /** Optional solid tint mixed on top (e.g. active toggle colour). 0 = none. */
    var accentColor = 0
        set(v) { field = v; invalidate() }

    private val sharpPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val blurPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val lensPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val shadePaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val edgePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val rimPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val outerPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val contrastPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private var sharpShader: BitmapShader? = null
    private var blurShader: BitmapShader? = null
    private var boundSharp: Bitmap? = null
    private var boundBlur: Bitmap? = null
    private val m = Matrix()
    private val loc = IntArray(2)
    private val path = Path()
    private val rimPath = Path()
    private val edgePath = Path()
    private val rect = RectF()

    init {
        setWillNotDraw(false)
        clipToOutline = false
        if (attrs != null) {
            val a = context.obtainStyledAttributes(attrs, R.styleable.LiquidGlassView)
            cornerRadius = a.getDimension(R.styleable.LiquidGlassView_lgCornerRadius, cornerRadius)
            glassStyle = a.getInt(R.styleable.LiquidGlassView_lgStyle, STYLE_LIGHT)
            squircle = a.getBoolean(R.styleable.LiquidGlassView_lgSquircle, false)
            circle = a.getBoolean(R.styleable.LiquidGlassView_lgCircle, false)
            a.recycle()
        }
        rimPaint.strokeWidth = maxOf(1f, dp(1f))
        edgePaint.strokeWidth = dp(4f)
        outerPaint.strokeWidth = maxOf(1f, dp(0.8f)); outerPaint.color = 0x2E000000
        // real Liquid Glass keeps the wallpaper's colours vivid behind the material
        val sat = android.graphics.ColorMatrix().apply { setSaturation(1.35f) }
        val satFilter = android.graphics.ColorMatrixColorFilter(sat)
        sharpPaint.colorFilter = satFilter; blurPaint.colorFilter = satFilter
        contrastPaint.strokeWidth = maxOf(1f, dp(1f))
        outlineProvider = object : ViewOutlineProvider() {
            override fun getOutline(view: View, outline: Outline) {
                if (circle) outline.setOval(0, 0, view.width, view.height)
                else outline.setRoundRect(0, 0, view.width, view.height, cornerRadius)
                outline.alpha = 0.35f
            }
        }
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        GlassEngine.add(this)
        bind()
    }

    override fun onDetachedFromWindow() {
        GlassEngine.remove(this)
        super.onDetachedFromWindow()
    }

    override fun onGlassChanged() { bind(); invalidate() }

    private fun bind() {
        val w = GlassEngine.wallpaper
        if (w !== boundSharp) {
            boundSharp = w
            sharpShader = if (w != null && !w.isRecycled) BitmapShader(w, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP) else null
            sharpPaint.shader = sharpShader
        }
        val b = GlassEngine.blurred
        if (b !== boundBlur) {
            boundBlur = b
            blurShader = if (b != null && !b.isRecycled) BitmapShader(b, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP) else null
            blurPaint.shader = blurShader
        }
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        rebuild()
    }

    private fun rebuild() {
        val w = width.toFloat(); val h = height.toFloat()
        if (w <= 0 || h <= 0) return
        path.reset(); rimPath.reset(); edgePath.reset()
        val inset = rimPaint.strokeWidth / 2f
        val e = edgePaint.strokeWidth / 2f + inset
        when {
            circle -> {
                path.addOval(0f, 0f, w, h, Path.Direction.CW)
                rimPath.addOval(inset, inset, w - inset, h - inset, Path.Direction.CW)
                edgePath.addOval(e, e, w - e, h - e, Path.Direction.CW)
            }
            squircle && w == h -> {
                path.set(IosIconPackManager.squircle(w))
                val s = (w - inset * 2) / w
                rimPath.set(path); rimPath.transform(Matrix().apply { setScale(s, s, w / 2, h / 2) })
                val s2 = (w - e * 2) / w
                edgePath.set(path); edgePath.transform(Matrix().apply { setScale(s2, s2, w / 2, h / 2) })
            }
            else -> {
                val r = minOf(cornerRadius, h / 2f, w / 2f)
                rect.set(0f, 0f, w, h); path.addRoundRect(rect, r, r, Path.Direction.CW)
                rect.set(inset, inset, w - inset, h - inset); rimPath.addRoundRect(rect, r - inset, r - inset, Path.Direction.CW)
                rect.set(e, e, w - e, h - e); edgePath.addRoundRect(rect, maxOf(0f, r - e), maxOf(0f, r - e), Path.Direction.CW)
            }
        }
        // two-tone specular rim: bright top-left, faint through the middle, a second catch-light bottom-right
        // rim stays visible all the way round (as on the device), brightest top-left and bottom-right
        rimPaint.shader = LinearGradient(0f, 0f, w, h, intArrayOf(0xB3FFFFFF.toInt(), 0x59FFFFFF, 0x4DFFFFFF, 0x99FFFFFF.toInt()),
            floatArrayOf(0f, 0.3f, 0.65f, 1f), Shader.TileMode.CLAMP)
        // soft bright band just inside the edge: the lens-like thickness of the glass
        edgePaint.shader = LinearGradient(0f, 0f, w, h, intArrayOf(0x47FFFFFF, 0x1FFFFFFF, 0x14FFFFFF, 0x33FFFFFF),
            floatArrayOf(0f, 0.35f, 0.65f, 1f), Shader.TileMode.CLAMP)
        lensPaint.shader = RadialGradient(w * 0.2f, -h * 0.05f, maxOf(w, h) * 0.8f, 0x66FFFFFF, 0x00FFFFFF, Shader.TileMode.CLAMP)
        shadePaint.shader = LinearGradient(0f, h * 0.55f, 0f, h, 0x00000000, 0x14000000, Shader.TileMode.CLAMP)
        invalidateOutline()
    }

    override fun onDraw(canvas: Canvas) {
        if (width == 0 || height == 0) return
        if (A11y.reduceTransparency) { drawSolid(canvas); return }
        getLocationOnScreen(loc)
        val level = GlassEngine.level
        val ox = -loc[0].toFloat(); val oy = -loc[1].toFloat()
        // scale compensation if an ancestor (or we) is scaled during an animation
        val sx = if (width > 0) (getGlobalScaleX()) else 1f

        // 1. sharp (clear) layer
        sharpShader?.let {
            m.reset(); m.setTranslate(ox, oy); if (sx != 1f) m.postScale(1f / sx, 1f / sx)
            it.setLocalMatrix(m)
            sharpPaint.alpha = 255
            canvas.drawPath(path, sharpPaint)
        }
        // 2. frosted layer
        blurShader?.let { sh ->
            val b = boundBlur ?: return@let
            m.reset()
            m.setScale(GlassEngine.screenW / b.width.toFloat(), GlassEngine.screenH / b.height.toFloat())
            m.postTranslate(ox, oy); if (sx != 1f) m.postScale(1f / sx, 1f / sx)
            sh.setLocalMatrix(m)
            blurPaint.alpha = (255 * (0.50f + 0.40f * level)).toInt().coerceIn(0, 255)
            canvas.drawPath(path, blurPaint)
        }
        if (sharpShader == null && blurShader == null) {
            fillPaint.color = 0xFF3A4660.toInt(); canvas.drawPath(path, fillPaint)
        }
        // 3. tint
        val tint = when (glassStyle) {
            STYLE_DARK -> Color.argb((255 * (0.16f + 0.34f * level)).toInt(), 18, 18, 22)
            STYLE_CHROME -> Color.argb((255 * (0.30f + 0.40f * level)).toInt(), 250, 250, 252)
            else -> if (Appearance.dark()) Color.argb((255 * (0.10f + 0.30f * level + 0.25f * highlight)).toInt(), 52, 52, 60)
                    else Color.argb((255 * (0.06f + 0.30f * level + 0.25f * highlight)).toInt(), 255, 255, 255)
        }
        val boost = if (A11y.increaseContrast) 1.6f else 1f
        fillPaint.color = (tint and 0xFFFFFF) or ((Color.alpha(tint) * tintScale * boost).toInt().coerceIn(0, 255) shl 24)
        canvas.drawPath(path, fillPaint)
        if (accentColor != 0) { fillPaint.color = accentColor; canvas.drawPath(path, fillPaint) }
        if (dim > 0f) { fillPaint.color = Color.argb((255 * dim).toInt().coerceIn(0, 255), 0, 0, 0); canvas.drawPath(path, fillPaint) }
        // 4. refraction depth
        canvas.drawPath(path, lensPaint)
        canvas.drawPath(path, shadePaint)
        canvas.drawPath(edgePath, edgePaint)
        // 5. thin dark outer hairline, then the specular rim
        if (drawRim && !circleless()) canvas.drawPath(path, outerPaint)
        if (drawRim) canvas.drawPath(rimPath, rimPaint)
        if (A11y.increaseContrast) drawContrastEdge(canvas)
    }

    private fun circleless() = false

    /** Reduce Transparency: an opaque system material instead of the wallpaper showing through. */
    private fun drawSolid(canvas: Canvas) {
        fillPaint.color = A11y.solid(glassStyle)
        canvas.drawPath(path, fillPaint)
        if (accentColor != 0) { fillPaint.color = (accentColor and 0xFFFFFF) or (minOf(Color.alpha(accentColor) * 2, 255) shl 24); canvas.drawPath(path, fillPaint) }
        if (dim > 0f) { fillPaint.color = Color.argb((255 * dim).toInt().coerceIn(0, 255), 0, 0, 0); canvas.drawPath(path, fillPaint) }
        if (drawRim) { contrastPaint.color = if (Appearance.dark()) 0x33FFFFFF else 0x1F000000; canvas.drawPath(rimPath, contrastPaint) }
        if (A11y.increaseContrast) drawContrastEdge(canvas)
    }

    /** Increase Contrast: a definite 1dp edge that separates panels from whatever is behind them. */
    private fun drawContrastEdge(canvas: Canvas) {
        contrastPaint.color = if (Appearance.dark()) 0xA6FFFFFF.toInt() else 0x8C000000.toInt()
        canvas.drawPath(rimPath, contrastPaint)
    }

    private fun getGlobalScaleX(): Float {
        var s = scaleX
        var p = parent
        while (p is View) { s *= p.scaleX; p = p.parent }
        return if (s <= 0.01f) 1f else s
    }
}
