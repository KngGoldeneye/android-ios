package com.liquidos.launcher.ui

import android.graphics.RectF

/**
 * Where the Dynamic Island pill goes. On a phone with a camera hole (display cutout) the pill is centred on
 * the hole and always large enough to cover it; otherwise it uses the iOS proportions.
 */
object Island {
    /** Bounding box of the top display cutout in window pixels, or null when the phone has none. */
    var cutout: RectF? = null

    val cutoutBottom: Int get() = cutout?.bottom?.toInt() ?: 0

    fun rect(w: Float, out: RectF = RectF()): RectF {
        var pw = w * 0.246f; var ph = w * 0.0708f
        var cx = w / 2f; var cy = w * 0.0208f + ph / 2f
        cutout?.let { c ->
            if (c.width() > 0f && c.height() > 0f && c.top < w * 0.2f) {
                cx = c.centerX(); cy = c.centerY()
                ph = maxOf(c.height() + w * 0.014f, w * 0.052f)
                pw = maxOf(c.width() + w * 0.1f, ph * 2.2f)
            }
        }
        out.set(cx - pw / 2, cy - ph / 2, cx + pw / 2, cy + ph / 2)
        return out
    }
}
