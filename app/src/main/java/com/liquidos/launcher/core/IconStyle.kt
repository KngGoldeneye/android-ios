package com.liquidos.launcher.core

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.Paint

/**
 * iOS 18+ icon looks, approximated for arbitrary artwork (we can't separate glyph from background the way
 * Apple's icon layers do): Default (unchanged), Dark (dimmed), Clear (frosted translucent, desaturated) and
 * Tinted (monochrome in one colour). Applied to the unmasked square before the squircle mask.
 */
object IconStyle {
    const val DEFAULT = 0
    const val DARK = 1
    const val CLEAR = 2
    const val TINTED = 3
    /** Follows the system appearance: Dark icons when Dark Mode is on (or after sunset in Automatic), Default otherwise. */
    const val AUTO = 4
    val names = listOf("Default", "Dark", "Clear", "Tinted", "Automatic")

    fun resolve(style: Int): Int = if (style == AUTO) (if (Prefs.isDarkNow()) DARK else DEFAULT) else style
    val tints = intArrayOf(
        0xFF0A84FF.toInt(), 0xFF64D2FF.toInt(), 0xFF30D158.toInt(), 0xFFFFD60A.toInt(),
        0xFFFF9F0A.toInt(), 0xFFFF375F.toInt(), 0xFFBF5AF2.toInt(), 0xFFE5E5EA.toInt()
    )

    /** Returns [src] itself for Default, otherwise a new bitmap (the caller recycles whichever it no longer needs). */
    fun apply(src: Bitmap, style: Int, tint: Int): Bitmap {
        val style = resolve(style)
        if (style == DEFAULT) return src
        val out = Bitmap.createBitmap(src.width, src.height, Bitmap.Config.ARGB_8888)
        val c = Canvas(out)
        val p = Paint(Paint.FILTER_BITMAP_FLAG)
        when (style) {
            DARK -> {
                val m = ColorMatrix(); m.setScale(0.42f, 0.42f, 0.46f, 1f)
                p.colorFilter = ColorMatrixColorFilter(m)
                c.drawBitmap(src, 0f, 0f, p)
                p.colorFilter = null
            }
            CLEAR -> {
                c.drawColor(0x40FFFFFF)
                val m = ColorMatrix(); m.setSaturation(0f)
                m.postConcat(ColorMatrix(floatArrayOf(1.2f, 0f, 0f, 0f, 24f, 0f, 1.2f, 0f, 0f, 24f, 0f, 0f, 1.2f, 0f, 24f, 0f, 0f, 0f, 1f, 0f)))
                p.colorFilter = ColorMatrixColorFilter(m); p.alpha = 0xB0
                c.drawBitmap(src, 0f, 0f, p)
            }
            else -> {
                val tr = ((tint shr 16) and 0xFF) / 255f; val tg = ((tint shr 8) and 0xFF) / 255f; val tb = (tint and 0xFF) / 255f
                // luminance, then contrast, then colourise: shadows stay dark, highlights become the tint
                val lum = floatArrayOf(0.2126f, 0.7152f, 0.0722f)
                val k = 1.25f; val o = -0.1f * 255f
                val a = FloatArray(20)
                for (i in 0 until 3) {
                    val t = floatArrayOf(tr, tg, tb)[i]
                    for (j in 0 until 3) a[i * 5 + j] = lum[j] * k * t
                    a[i * 5 + 4] = o * t + 14f * t
                }
                a[18] = 1f
                p.colorFilter = ColorMatrixColorFilter(ColorMatrix(a))
                c.drawColor(0xFF000000.toInt()); c.drawBitmap(src, 0f, 0f, p)
            }
        }
        return out
    }
}
