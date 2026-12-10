package com.liquidos.launcher.core

import android.content.Context
import android.util.DisplayMetrics
import android.view.WindowManager
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Every home-screen metric, derived as a *proportion of screen width* measured from the
 * iOS reference (393 pt wide). This keeps the 480x854 FWVGA layout identical in proportion
 * whatever density the OEM picked (hdpi 1.5 or xhdpi 2.0 are both common on 3.0" phones).
 */
class DeviceProfile(ctx: Context, val cols: Int, rowsHint: Int = 4) {
    val screenW: Int
    val screenH: Int
    val density: Float

    init {
        val dm = DisplayMetrics()
        @Suppress("DEPRECATION")
        (ctx.getSystemService(Context.WINDOW_SERVICE) as WindowManager).defaultDisplay.getRealMetrics(dm)
        screenW = min(dm.widthPixels, dm.heightPixels)
        screenH = maxOf(dm.widthPixels, dm.heightPixels)
        density = dm.density
    }

    private fun w(f: Float) = (screenW * f).roundToInt()

    // Reference ratios (pt / 393)
    /** 36pt, or taller when the camera hole needs it, so the clock/indicators flank the island on any phone. */
    val statusBarH = maxOf(w(0.0917f), if (com.liquidos.launcher.ui.Island.cutout != null) com.liquidos.launcher.ui.Island.rect(screenW.toFloat()).bottom.toInt() + w(0.016f) else 0)
    val sidePadding = w(0.068f)               // 27pt grid inset
    val dockSideMargin = w(0.033f)            // 13pt
    val dockBottomMargin = w(0.034f)          // dock floats above the home indicator
    val dockCorner = w(0.098f).toFloat()      // 38pt, iOS 26/27 rounder dock
    val homeIndicatorW = w(0.341f)            // 134pt
    val homeIndicatorH = maxOf(3, w(0.0127f)) // 5pt
    val homeIndicatorBottom = w(0.0204f)      // 8pt
    val homeIndicatorZone = w(0.075f)
    /** Gap between the dock's bottom edge and the screen edge (shared by the grid maths and the dock itself). */
    val dockBottom = (homeIndicatorZone * 0.55f).roundToInt()
    val pageDotSize = maxOf(4, w(0.0178f))    // 7pt
    val pageDotsH = w(0.052f)
    val widgetCorner = w(0.056f).toFloat()    // 22pt
    val labelSize = maxOf(11f, screenW * 0.029f).coerceAtMost(8f * density * 1.15f) // ≈ 8sp
    val labelGap = w(0.012f)

    val iconSize: Int = if (cols >= 4) w(0.155f) else w(0.19f)   // 61pt of 393 for 4 columns
    val dockIconSize: Int = w(0.155f)
    val dockH: Int = (dockIconSize + w(0.09f))
    val cellW: Int = (screenW - sidePadding * 2) / cols
    val gridTop: Int = statusBarH + w(0.03f)
    val gridBottom: Int = screenH - dockBottom - dockH - pageDotsH - w(0.02f)
    /** Taller phones get more rows instead of a big empty gap above the dock. */
    val rows: Int = autoRows(screenW, screenH, cols, statusBarH).coerceAtLeast(rowsHint.coerceAtMost(4))
    val cellH: Int = min((gridBottom - gridTop) / rows, (iconSize * 2.2f).roundToInt())
    val iconCorner = iconSize * 0.225f

    val folderPanelCorner = w(0.1f).toFloat()
    val glassCorner = w(0.06f).toFloat()

    companion object {
        /** Number of icon rows that fit the screen (4 on a 480x854, 5-6 on tall 20:9 phones). */
        fun autoRows(screenW: Int, screenH: Int, cols: Int, statusBarH: Int): Int {
            fun w(f: Float) = (screenW * f).roundToInt()
            val icon = if (cols >= 4) w(0.155f) else w(0.19f)
            val dockH = w(0.155f) + w(0.09f)
            val avail = screenH - (statusBarH + w(0.03f)) - (w(0.075f) * 0.55f).roundToInt() - dockH - w(0.052f) - w(0.02f)
            return (avail / (icon * 2.05f)).roundToInt().coerceIn(4, 6)
        }
    }
}
