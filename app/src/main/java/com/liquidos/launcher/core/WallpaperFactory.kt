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

    /** Silk-fold wallpaper art: SVG path data in a 600x1232 box, scaled to the screen. Colours come from a [Palette]; [front] folds are also drawn over the Lock Screen clock. Same data as the browser preview. */
    class Palette(val d: Int, val m: Int, val l: Int, val x: Int) { fun of(key: Char) = when (key) { 'D' -> d; 'M' -> m; 'L' -> l; else -> x } }
    class Fold(val d: String, val g: FloatArray, val pos: FloatArray, val keys: String, val alphas: FloatArray, val front: Boolean)
    class Edge(val d: String, val alpha: Int, val width: Float, val front: Boolean)
    val silkPalettes: Map<String, Palette> = mapOf(
        "Titanium" to Palette(0xFF3A2B24.toInt(), 0xFFA8957A.toInt(), 0xFFF2EADB.toInt(), 0xFF5A5575.toInt()),
        "Slate" to Palette(0xFF12122A.toInt(), 0xFF34345E.toInt(), 0xFF8A8AC8.toInt(), 0xFF1C1C38.toInt()),
        "Blue" to Palette(0xFF0C4F9C.toInt(), 0xFF2F86C8.toInt(), 0xFFB4DCF2.toInt(), 0xFF0A3F86.toInt()),
        "Crimson" to Palette(0xFF3A0008.toInt(), 0xFFB00020.toInt(), 0xFFF58AA8.toInt(), 0xFF50000F.toInt()),
        "Emerald" to Palette(0xFF04483C.toInt(), 0xFF1C9A78.toInt(), 0xFFA6ECD8.toInt(), 0xFF0A4A60.toInt()),
        "Gold" to Palette(0xFF6E4510.toInt(), 0xFFD9A63C.toInt(), 0xFFF8E3A0.toInt(), 0xFF8A5A1A.toInt()),
        "Copper" to Palette(0xFF2A1710.toInt(), 0xFF8A5038.toInt(), 0xFFE8B094.toInt(), 0xFF5A3426.toInt())
    )
    val silkFolds: List<Fold> = listOf(
        Fold("M 0,0 L 600,0 L 600,1232 L 0,1232 Z", floatArrayOf(0.0f, 0.0f, 0.0f, 1232.0f), floatArrayOf(0.0f, 0.42f, 1.0f), "MDD", floatArrayOf(1.0f, 1.0f, 1.0f), false),
        Fold("M 0,0 L 303,0 C 304.3,11 316.3,35.8 311,66 C 305.7,96.2 296.2,140 271,181 C 245.8,222 197.2,268.2 160,312 C 122.8,355.8 73.3,405.7 48,444 C 22.7,482.3 14.7,525.7 8,542 L 0,542 Z", floatArrayOf(0.0f, 0.0f, 300.0f, 0.0f), floatArrayOf(0.0f, 1.0f), "ML", floatArrayOf(1.0f, 0.85f), false),
        Fold("M 303,0 L 600,0 L 600,99 C 598.3,109.8 610.2,128.5 590,164 C 569.8,199.5 524.2,273.7 479,312 C 433.8,350.3 372.2,372 319,394 C 265.8,416 210.5,422 160,444 C 109.5,466 40,512.3 16,526 L 8,542 C 14.7,525.7 22.7,482.3 48,444 C 73.3,405.7 122.8,355.8 160,312 C 197.2,268.2 245.8,222 271,181 C 296.2,140 305.7,96.2 311,66 C 316.3,35.8 304.3,11 303,0 Z", floatArrayOf(120.0f, 470.0f, 560.0f, 60.0f), floatArrayOf(0.0f, 0.55f, 1.0f), "MLL", floatArrayOf(1.0f, 0.9f, 1.0f), false),
        Fold("M 600,99 C 598.3,109.8 610.2,128.5 590,164 C 569.8,199.5 524.2,273.7 479,312 C 433.8,350.3 372.2,372 319,394 C 265.8,416 210.5,422 160,444 C 109.5,466 40,512.3 16,526 L 0,559 C 16,554.8 69.3,537.7 96,534 C 122.7,530.3 122.8,528.8 160,537 C 197.2,545.2 265.8,570.7 319,583 C 372.2,595.3 439,609.7 479,611 C 519,612.3 538.8,605.2 559,591 C 579.2,576.8 593.2,536.8 600,526 Z", floatArrayOf(0.0f, 420.0f, 600.0f, 420.0f), floatArrayOf(0.0f, 0.62f, 1.0f), "DDL", floatArrayOf(1.0f, 1.0f, 0.95f), false),
        Fold("M 0,551 C 16,546.8 69.3,529.7 96,526 C 122.7,522.3 122.8,520.8 160,529 C 197.2,537.2 265.8,562.7 319,575 C 372.2,587.3 439,601.7 479,603 C 519,604.3 538.8,597.2 559,583 C 579.2,568.8 593.2,528.8 600,518 L 600,551 C 590.5,567.3 576.5,619 543,649 C 509.5,679 455,703.7 399,731 C 343,758.3 260.2,782.8 207,813 C 153.8,843.2 114.5,870.8 80,912 C 45.5,953.2 13.3,1035.3 0,1060 Z", floatArrayOf(0.0f, 532.0f, 0.0f, 992.0f), floatArrayOf(0.0f, 0.4f, 1.0f), "LMX", floatArrayOf(1.0f, 1.0f, 1.0f), true),
        Fold("M 600,551 C 590.5,567.3 576.5,619 543,649 C 509.5,679 455,703.7 399,731 C 343,758.3 260.2,782.8 207,813 C 153.8,843.2 114.5,870.8 80,912 C 45.5,953.2 13.3,1035.3 0,1060 L 0,1292 L 303,1292 L 303,1224 C 301.7,1204.8 289.7,1144.5 295,1109 C 300.3,1073.5 309.7,1049.3 335,1011 C 360.3,972.7 412.3,925.7 447,879 C 481.7,832.3 517.5,777.5 543,731 C 568.5,684.5 590.5,621.8 600,600 Z", floatArrayOf(0.0f, 892.0f, 300.0f, 1224.0f), floatArrayOf(0.0f, 0.5f, 1.0f), "MXD", floatArrayOf(1.0f, 1.0f, 1.0f), true),
        Fold("M 600,600 C 590.5,621.8 568.5,684.5 543,731 C 517.5,777.5 481.7,832.3 447,879 C 412.3,925.7 360.3,972.7 335,1011 C 309.7,1049.3 300.3,1073.5 295,1109 C 289.7,1144.5 301.7,1204.8 303,1224 L 303,1292 L 600,1292 Z", floatArrayOf(300.0f, 792.0f, 600.0f, 1224.0f), floatArrayOf(0.0f, 1.0f), "ML", floatArrayOf(1.0f, 1.0f), true),
    )
    val silkEdges: List<Edge> = listOf(
        Edge("M 303,0 C 304.3,11 316.3,35.8 311,66 C 305.7,96.2 296.2,140 271,181 C 245.8,222 197.2,268.2 160,312 C 122.8,355.8 73.3,405.7 48,444 C 22.7,482.3 14.7,525.7 8,542", 217, 2.0f, false),
        Edge("M 600,99 C 598.3,109.8 610.2,128.5 590,164 C 569.8,199.5 524.2,273.7 479,312 C 433.8,350.3 372.2,372 319,394 C 265.8,416 210.5,422 160,444 C 109.5,466 40,512.3 16,526", 230, 1.8f, false),
        Edge("M 0,551 C 16,546.8 69.3,529.7 96,526 C 122.7,522.3 122.8,520.8 160,529 C 197.2,537.2 265.8,562.7 319,575 C 372.2,587.3 439,601.7 479,603 C 519,604.3 538.8,597.2 559,583 C 579.2,568.8 593.2,528.8 600,518", 242, 2.2f, true),
        Edge("M 600,551 C 590.5,567.3 576.5,619 543,649 C 509.5,679 455,703.7 399,731 C 343,758.3 260.2,782.8 207,813 C 153.8,843.2 114.5,870.8 80,912 C 45.5,953.2 13.3,1035.3 0,1060", 217, 2.0f, true),
        Edge("M 600,600 C 590.5,621.8 568.5,684.5 543,731 C 517.5,777.5 481.7,832.3 447,879 C 412.3,925.7 360.3,972.7 335,1011 C 309.7,1049.3 300.3,1073.5 295,1109 C 289.7,1144.5 301.7,1204.8 303,1224", 204, 1.8f, true),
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
        // iOS 27 silk folds (see [silkFolds]); one spec per colourway, Titanium first. Blobs/ribbons are unused.
        Spec("Titanium", 0xFF3A2B24.toInt(), 0xFF5A5575.toInt(), emptyList(), emptyList()),
        Spec("Slate", 0xFF12122A.toInt(), 0xFF1C1C38.toInt(), emptyList(), emptyList()),
        Spec("Blue", 0xFF0C4F9C.toInt(), 0xFF0A3F86.toInt(), emptyList(), emptyList()),
        Spec("Crimson", 0xFF3A0008.toInt(), 0xFF50000F.toInt(), emptyList(), emptyList()),
        Spec("Emerald", 0xFF04483C.toInt(), 0xFF0A4A60.toInt(), emptyList(), emptyList()),
        Spec("Gold", 0xFF6E4510.toInt(), 0xFF8A5A1A.toInt(), emptyList(), emptyList()),
        Spec("Copper", 0xFF2A1710.toInt(), 0xFF5A3426.toInt(), emptyList(), emptyList())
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
        if (silkPalettes.containsKey(specs[id.coerceIn(0, specs.lastIndex)].name)) return foldMask(w, h)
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
        for (f in silkFolds) if (f.front) c.drawPath(androidx.core.graphics.PathParser.createPathFromPathData(f.d).apply { transform(m) }, p)
        return bmp
    }

    private fun renderFolds(w: Int, h: Int, pal: Palette): Bitmap {
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        val m = android.graphics.Matrix().apply { setScale(w / 600f, h / 1232f) }
        val p = Paint(Paint.ANTI_ALIAS_FLAG or Paint.DITHER_FLAG)
        for (f in silkFolds) {
            val path = androidx.core.graphics.PathParser.createPathFromPathData(f.d).apply { transform(m) }
            val pts = floatArrayOf(f.g[0], f.g[1], f.g[2], f.g[3]); m.mapPoints(pts)
            p.style = Paint.Style.FILL
            val cols = IntArray(f.pos.size) { i -> Color.argb((f.alphas[i] * 255).toInt(), Color.red(pal.of(f.keys[i])), Color.green(pal.of(f.keys[i])), Color.blue(pal.of(f.keys[i]))) }
            p.shader = LinearGradient(pts[0], pts[1], pts[2], pts[3], cols, f.pos, Shader.TileMode.CLAMP)
            c.drawPath(path, p)
        }
        p.shader = null; p.style = Paint.Style.STROKE; p.strokeCap = Paint.Cap.ROUND
        for (e in silkEdges) {
            val path = androidx.core.graphics.PathParser.createPathFromPathData(e.d).apply { transform(m) }
            p.strokeWidth = e.width * w / 600f; p.color = Color.argb(e.alpha, Color.red(pal.l), Color.green(pal.l), Color.blue(pal.l))
            c.drawPath(path, p)
        }
        return bmp
    }

    fun render(id: Int, w: Int, h: Int): Bitmap {
        val spec = specs[id.coerceIn(0, specs.lastIndex)]
        silkPalettes[spec.name]?.let { return renderFolds(w, h, it) }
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
