package com.liquidos.launcher.core

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.Shader

/**
 * Bundled abstract "Liquid Glass" wallpapers, rendered procedurally so the APK stays tiny
 * (no multi-MB JPEGs) and every wallpaper is pixel-sharp at the device's exact resolution.
 * Palettes are sampled from the reference screenshot.
 */
object WallpaperFactory {

    data class Spec(
        val name: String,
        val top: Int, val bottom: Int,
        val blobs: List<Blob>,
        val ribbons: List<Ribbon>,
        /** Foreground ribbon the Lock Screen clock slides behind (depth effect). */
        val depth: Ribbon? = null
    )
    /** Positions are fractions of width/height; radius is fraction of width. */
    data class Blob(val x: Float, val y: Float, val r: Float, val color: Int)
    data class Ribbon(val pts: FloatArray, val width: Float, val c1: Int, val c2: Int)

    val specs: List<Spec> = listOf(
        Spec(
            "Liquid Blue", 0xFF0A3D8F.toInt(), 0xFF46C6E8.toInt(),
            listOf(
                Blob(0.15f, 0.18f, 0.95f, 0xCC1E64F0.toInt()),
                Blob(0.95f, 0.35f, 0.85f, 0xAA34C3F5.toInt()),
                Blob(0.25f, 0.78f, 1.0f, 0xAA2BD9C9.toInt()),
                Blob(0.9f, 0.95f, 0.7f, 0x99E8F8FF.toInt())
            ),
            listOf(
                Ribbon(floatArrayOf(-0.2f, 0.55f, 0.3f, 0.25f, 0.7f, 0.75f, 1.2f, 0.4f), 0.32f, 0x88FFFFFF.toInt(), 0x0026D0FF),
                Ribbon(floatArrayOf(-0.1f, 0.95f, 0.4f, 0.6f, 0.8f, 1.05f, 1.2f, 0.75f), 0.22f, 0x6600E1FF, 0x00FFFFFF)
            ),
            Ribbon(floatArrayOf(0.38f, 0.98f, 0.62f, 0.64f, 0.82f, 0.38f, 1.2f, 0.2f), 0.16f, 0xFFEAF8FF.toInt(), 0xFF6CCBF0.toInt())
        ),
        Spec(
            "Sunset Glass", 0xFF2C5A8C.toInt(), 0xFFE58A4E.toInt(),
            listOf(
                Blob(0.5f, 0.05f, 0.9f, 0xCC3F86C9.toInt()),
                Blob(0.1f, 0.6f, 0.8f, 0xAA6A9F8A.toInt()),
                Blob(0.85f, 0.7f, 0.9f, 0xCCF2A65A.toInt()),
                Blob(0.4f, 1.0f, 0.9f, 0xCC3B3A46.toInt())
            ),
            listOf(
                Ribbon(floatArrayOf(-0.2f, 0.7f, 0.35f, 0.55f, 0.65f, 0.85f, 1.2f, 0.62f), 0.26f, 0x66FFE0B0, 0x00FFFFFF)
            ),
            Ribbon(floatArrayOf(0.62f, 0.98f, 0.38f, 0.64f, 0.18f, 0.38f, -0.2f, 0.2f), 0.16f, 0xFFFFE3B8.toInt(), 0xFFE9893F.toInt())
        ),
        Spec(
            "Bloom", 0xFFFF8FB1.toInt(), 0xFFFFC36B.toInt(),
            listOf(
                Blob(0.1f, 0.1f, 0.9f, 0xCCB57CFF.toInt()),
                Blob(0.95f, 0.3f, 0.8f, 0xCCFF6FA8.toInt()),
                Blob(0.3f, 0.65f, 0.9f, 0xAAFFB36B.toInt()),
                Blob(0.9f, 0.95f, 0.8f, 0xCCFFE27A.toInt())
            ),
            listOf(
                Ribbon(floatArrayOf(-0.2f, 0.4f, 0.3f, 0.1f, 0.6f, 0.6f, 1.2f, 0.3f), 0.3f, 0x77FFFFFF, 0x00FFD1E8),
                Ribbon(floatArrayOf(-0.2f, 0.85f, 0.4f, 0.65f, 0.75f, 0.95f, 1.2f, 0.7f), 0.2f, 0x55FFFFFF, 0x00FFFFFF)
            ),
            Ribbon(floatArrayOf(0.38f, 0.98f, 0.62f, 0.64f, 0.82f, 0.38f, 1.2f, 0.2f), 0.16f, 0xFFFFE6F1.toInt(), 0xFFFF8FB1.toInt())
        ),
        Spec(
            "Midnight", 0xFF05060F.toInt(), 0xFF1B1F3B.toInt(),
            listOf(
                Blob(0.2f, 0.25f, 0.8f, 0x993A2BBF.toInt()),
                Blob(0.9f, 0.55f, 0.7f, 0x770A84FF.toInt()),
                Blob(0.3f, 0.95f, 0.8f, 0x66BF2B8F.toInt())
            ),
            listOf(
                Ribbon(floatArrayOf(-0.2f, 0.6f, 0.3f, 0.35f, 0.7f, 0.8f, 1.2f, 0.5f), 0.24f, 0x445E5CE6, 0x000A84FF)
            ),
            Ribbon(floatArrayOf(0.62f, 0.98f, 0.38f, 0.64f, 0.18f, 0.38f, -0.2f, 0.2f), 0.16f, 0xFF5E5CE6.toInt(), 0xFF2A2766.toInt())
        ),
        // iOS 27 default: warm natural-titanium silk with a pale cream swirl and a violet-grey base (no depth ribbon)
        Spec(
            "Titanium", 0xFF9A8E7A.toInt(), 0xFF5E5B78.toInt(),
            listOf(
                Blob(0.12f, 0.10f, 0.95f, 0xCCB4A388.toInt()),
                Blob(0.95f, 0.22f, 0.75f, 0xAADCCFB6.toInt()),
                Blob(0.10f, 0.52f, 1.00f, 0xDDF2E8D6.toInt()),
                Blob(0.85f, 0.62f, 0.70f, 0xAAE6DAC4.toInt()),
                Blob(0.30f, 0.93f, 0.95f, 0xDD6B6788.toInt()),
                Blob(0.98f, 0.98f, 0.60f, 0xAA6F8C98.toInt())
            ),
            listOf(
                Ribbon(floatArrayOf(-0.25f, 0.66f, 0.30f, 0.50f, 0.65f, 0.72f, 1.25f, 0.40f), 0.34f, 0x88FFFFFF.toInt(), 0x00F6EEDD),
                Ribbon(floatArrayOf(-0.20f, 0.38f, 0.25f, 0.12f, 0.55f, 0.46f, 1.25f, 0.22f), 0.20f, 0x558A7760, 0x00A89880),
                Ribbon(floatArrayOf(-0.15f, 0.92f, 0.40f, 0.70f, 0.80f, 0.98f, 1.25f, 0.78f), 0.22f, 0x44C9C2DD, 0x00FFFFFF)
            )
        )
    )

    /**
     * The depth ribbon's y coordinates are fractions of the screen WIDTH, not height: the Lock Screen clock is sized
     * from the width, so the ribbon then crosses the lower corner of the digits on every aspect ratio (3" to tall).
     */
    private fun depthPath(rb: Ribbon, w: Int, @Suppress("UNUSED_PARAMETER") h: Int) = Path().apply {
        moveTo(rb.pts[0] * w, rb.pts[1] * w)
        cubicTo(rb.pts[2] * w, rb.pts[3] * w, rb.pts[4] * w, rb.pts[5] * w, rb.pts[6] * w, rb.pts[7] * w)
    }

    /**
     * Alpha mask of the depth ribbon over the top 45% of the screen (null when the wallpaper has none). The Lock
     * Screen cuts the wallpaper out with it and draws that cut-out over the clock, so the clock passes behind.
     */
    fun depthMask(id: Int, w: Int, h: Int): Bitmap? {
        val rb = specs[id.coerceIn(0, specs.lastIndex)].depth ?: return null
        val mh = (h * 0.45f).toInt()
        val bmp = Bitmap.createBitmap(w, mh, Bitmap.Config.ALPHA_8)
        val p = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND; strokeWidth = rb.width * w; color = Color.WHITE }
        Canvas(bmp).drawPath(depthPath(rb, w, h), p)
        return bmp
    }

    fun render(id: Int, w: Int, h: Int): Bitmap {
        val spec = specs[id.coerceIn(0, specs.lastIndex)]
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        val p = Paint(Paint.ANTI_ALIAS_FLAG or Paint.DITHER_FLAG)
        p.shader = LinearGradient(0f, 0f, 0f, h.toFloat(), spec.top, spec.bottom, Shader.TileMode.CLAMP)
        c.drawRect(0f, 0f, w.toFloat(), h.toFloat(), p)
        for (b in spec.blobs) {
            val r = b.r * w
            p.shader = RadialGradient(b.x * w, b.y * h, r, b.color, b.color and 0x00FFFFFF, Shader.TileMode.CLAMP)
            c.drawCircle(b.x * w, b.y * h, r, p)
        }
        // Liquid ribbons: thick bezier strokes with a soft gradient, then blurred for a silky look.
        p.style = Paint.Style.STROKE
        p.strokeCap = Paint.Cap.ROUND
        for (rb in spec.ribbons) {
            val path = Path()
            path.moveTo(rb.pts[0] * w, rb.pts[1] * h)
            path.cubicTo(rb.pts[2] * w, rb.pts[3] * h, rb.pts[4] * w, rb.pts[5] * h, rb.pts[6] * w, rb.pts[7] * h)
            p.strokeWidth = rb.width * w
            p.shader = LinearGradient(0f, rb.pts[1] * h, w.toFloat(), rb.pts[7] * h, rb.c1, rb.c2, Shader.TileMode.CLAMP)
            c.drawPath(path, p)
            // specular edge line
            p.strokeWidth = w * 0.006f
            p.shader = null
            p.color = Color.argb(70, 255, 255, 255)
            c.drawPath(path, p)
        }
        // soften everything a touch (cheap: blur a 1/3 copy and draw it back over at 70%)
        val small = BlurUtil.downscale(bmp, 1f / 3f)
        BlurUtil.stackBlur(small, 6)
        val fp = Paint(Paint.FILTER_BITMAP_FLAG)
        fp.alpha = 180
        c.save()
        c.scale(w / small.width.toFloat(), h / small.height.toFloat())
        c.drawBitmap(small, 0f, 0f, fp)
        c.restore()
        small.recycle()
        spec.depth?.let { rb ->
            p.style = Paint.Style.STROKE; p.strokeCap = Paint.Cap.ROUND; p.strokeWidth = rb.width * w
            p.shader = LinearGradient(0f, 0f, w.toFloat(), 0f, rb.c1, rb.c2, Shader.TileMode.CLAMP)
            c.drawPath(depthPath(rb, w, h), p)
            p.shader = null; p.strokeWidth = w * 0.006f; p.color = Color.argb(150, 255, 255, 255)
            c.drawPath(depthPath(rb, w, h), p)
        }
        return bmp
    }
}
