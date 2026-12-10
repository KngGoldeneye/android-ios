package com.liquidos.launcher.ui

import android.graphics.RectF
import com.liquidos.launcher.core.Prefs

/**
 * Where the Dynamic Island pill goes. On a phone with a camera hole the pill is centred on the hole
 * (cutout size is clamped because some phones report a much taller box than the hole itself) and can be
 * nudged in Settings → Dynamic Island; otherwise it uses the iOS proportions.
 */
object Island {
    /** Bounding box of the top display cutout in window pixels, or null when the phone has none. */
    var cutout: RectF? = null

    /** True when the pill is drawn (camera hole present, or the virtual island is switched on); otherwise the classic status bar is used. */
    val active: Boolean get() = cutout != null || Prefs.virtualIsland

    fun rect(w: Float, out: RectF = RectF()): RectF {
        val k = Prefs.islandScale
        var ph = w * 0.0708f * k; var pw = w * 0.246f * k
        var cx = w / 2f; var cy = w * 0.0208f + w * 0.0708f / 2f
        cutout?.let { c ->
            if (c.width() > 0f && c.height() > 0f && c.top < w * 0.2f) {
                cx = c.centerX()
                cy = if (c.height() <= w * 0.1f) c.centerY() else minOf(c.centerY(), w * 0.075f)
                ph = w * 0.075f * k; pw = w * 0.26f * k
            }
        }
        cy += Prefs.islandDy * w
        cx += Prefs.islandDx * w
        out.set(cx - pw / 2, cy - ph / 2, cx + pw / 2, cy + ph / 2)
        return out
    }
}
