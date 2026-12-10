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

    /** Titanium silk folds: SVG path data in a 600x1232 box, scaled to the screen. [front] folds are also drawn over the Lock Screen clock. */
    class Fold(val d: String, val g: FloatArray, val colors: IntArray, val pos: FloatArray, val front: Boolean)
    class Edge(val d: String, val alpha: Int, val width: Float, val front: Boolean)
    val titaniumFolds: List<Fold> = listOf(
        Fold("M0,0 L600,0 L600,1232 L0,1232 Z", floatArrayOf(0.0f, 0.0f, 0.0f, 1232.0f), intArrayOf(0xFFA98544.toInt(), 0xFF6B5030.toInt(), 0xFF3A2B23.toInt(), 0xFF54464C.toInt(), 0xFF2D2845.toInt(), 0xFF1F2238.toInt()), floatArrayOf(0.0f, 0.3f, 0.38f, 0.6f, 0.85f, 1.0f), false),
        Fold("M300,0 L600,0 L600,210 C560,330 450,400 330,420 C270,430 220,440 150,475 C260,380 330,250 300,0 Z", floatArrayOf(300.0f, 0.0f, 520.0f, 430.0f), intArrayOf(0xFFEFE5CF.toInt(), 0xFFA98D62.toInt()), floatArrayOf(0.0f, 1.0f), false),
        Fold("M0,0 L335,0 C335,120 285,250 190,330 C130,385 60,440 0,545 Z", floatArrayOf(0.0f, 150.0f, 330.0f, 330.0f), intArrayOf(0xFFBD9650.toInt(), 0xFFDCC79A.toInt(), 0xFFF3E8D0.toInt()), floatArrayOf(0.0f, 0.55f, 1.0f), false),
        Fold("M0,545 C60,445 150,405 240,415 C330,425 420,440 600,330 L600,520 C500,600 400,610 300,585 C200,560 100,520 0,600 Z", floatArrayOf(0.0f, 420.0f, 0.0f, 600.0f), intArrayOf(0xFF4A382A.toInt(), 0xFF2A1F1B.toInt()), floatArrayOf(0.0f, 1.0f), false),
        Fold("M 0,560 C 60,520 140,480 220,510 C 320,550 420,592 520,545 C 560,525 590,495 600,460 L 600,1260 L 0,1260 Z", floatArrayOf(0.0f, 480.0f, 0.0f, 1192.0f), intArrayOf(0xFFF0E6D2.toInt(), 0xFFC8B8A2.toInt(), 0xFF76677A.toInt(), 0xFF3A3358.toInt(), 0xFF232640.toInt()), floatArrayOf(0.0f, 0.22f, 0.5f, 0.78f, 1.0f), true),
        Fold("M 600,505 C 565,610 445,705 385,825 C 325,945 292,1030 300,1260 L 600,1260 Z", floatArrayOf(300.0f, 660.0f, 600.0f, 960.0f), intArrayOf(0xE6BFB0A2.toInt(), 0xFFFDF9F1.toInt()), floatArrayOf(0.0f, 1.0f), true),
        Fold("M 300,1260 C 288,1110 330,1035 430,1012 C 500,998 560,1010 600,1000 L 600,1260 Z", floatArrayOf(0.0f, 1000.0f, 0.0f, 1192.0f), intArrayOf(0xFF566D82.toInt(), 0xFF1D2840.toInt()), floatArrayOf(0.0f, 1.0f), true),
    )
    val titaniumEdges: List<Edge> = listOf(
        Edge("M335,0 C335,120 285,250 190,330 C130,385 60,440 0,545", 230, 2.2f, false),
        Edge("M 0,560 C 60,520 140,480 220,510 C 320,550 420,592 520,545 C 560,525 590,495 600,460", 242, 2.4f, true),
        Edge("M 600,505 C 565,610 445,705 385,825 C 325,945 292,1030 300,1192", 217, 2.2f, true),
        Edge("M 0,970 C 100,850 250,750 380,680 C 480,625 560,570 600,525", 178, 1.4f, true),
        Edge("M 0,840 C 150,760 330,660 600,535", 115, 1.1f, true),
        Edge("M 300,1192 C 288,1110 330,1035 430,1012 C 500,998 560,1010 600,1000", 128, 1.3f, true),
    )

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
        // iOS 27 default: layered silk folds (see [titaniumFolds]); blobs/ribbons unused
        Spec("Titanium", 0xFF3A2B23.toInt(), 0xFF232640.toInt(), emptyList(), emptyList())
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
        if (specs[id.coerceIn(0, specs.lastIndex)].name == "Titanium") return foldMask(w, h)
        val rb = specs[id.coerceIn(0, specs.lastIndex)].depth ?: return null
        val mh = (h * 0.45f).toInt()
        val bmp = Bitmap.createBitmap(w, mh, Bitmap.Config.ALPHA_8)
        val p = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND; strokeWidth = rb.width * w; color = Color.WHITE }
        Canvas(bmp).drawPath(depthPath(rb, w, h), p)
        return bmp
    }

    /** Alpha mask (top 55% of the screen) of the Titanium front folds: the clock tucks behind them. */
    private fun foldMask(w: Int, h: Int): Bitmap {
        val mh = (h * 0.55f).toInt()
        val bmp = Bitmap.createBitmap(w, mh, Bitmap.Config.ALPHA_8)
        val c = Canvas(bmp)
        val m = android.graphics.Matrix().apply { setScale(w / 600f, h / 1232f) }
        val p = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL; color = Color.WHITE }
        for (f in titaniumFolds) if (f.front) c.drawPath(androidx.core.graphics.PathParser.createPathFromPathData(f.d).apply { transform(m) }, p)
        return bmp
    }

    private fun renderFolds(w: Int, h: Int): Bitmap {
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        val m = android.graphics.Matrix().apply { setScale(w / 600f, h / 1232f) }
        val p = Paint(Paint.ANTI_ALIAS_FLAG or Paint.DITHER_FLAG)
        for (f in titaniumFolds) {
            val path = androidx.core.graphics.PathParser.createPathFromPathData(f.d).apply { transform(m) }
            val pts = floatArrayOf(f.g[0], f.g[1], f.g[2], f.g[3]); m.mapPoints(pts)
            p.style = Paint.Style.FILL
            p.shader = LinearGradient(pts[0], pts[1], pts[2], pts[3], f.colors, f.pos, Shader.TileMode.CLAMP)
            c.drawPath(path, p)
        }
        p.shader = null; p.style = Paint.Style.STROKE; p.strokeCap = Paint.Cap.ROUND
        for (e in titaniumEdges) {
            val path = androidx.core.graphics.PathParser.createPathFromPathData(e.d).apply { transform(m) }
            p.strokeWidth = e.width * w / 600f; p.color = Color.argb(e.alpha, 255, 255, 255)
            c.drawPath(path, p)
        }
        return bmp
    }

    fun render(id: Int, w: Int, h: Int): Bitmap {
        val spec = specs[id.coerceIn(0, specs.lastIndex)]
        if (spec.name == "Titanium") return renderFolds(w, h)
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
