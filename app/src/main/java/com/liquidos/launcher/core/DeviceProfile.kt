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

    // Reference ratios: measured on a 750x1334 iPhone capture (a 4.7" home-button iPhone), i.e. px / 750.
    // 480x854 is exactly that screen scaled by 0.64, so every value below lands on the same pixel as the reference.
    /** 40px (20pt) classic status bar; with a camera hole (or the virtual island) it grows so the clock/indicators flank the pill. */
    val statusBarH = if (com.liquidos.launcher.ui.Island.active)
        maxOf(w(0.0917f), com.liquidos.launcher.ui.Island.rect(screenW.toFloat()).bottom.toInt() + w(0.016f))
    else w(0.0533f)
    val sidePadding = w(0.04f)                // 30px grid inset
    /** The dock is a full-width frosted band on a home-button iPhone: no side margin, no corner, flush with the bottom edge. */
    val dockSideMargin = 0
    val dockBottomMargin = 0
    val dockCorner = 0f
    val homeIndicatorW = w(0.341f)            // 134pt
    val homeIndicatorH = maxOf(3, w(0.0127f)) // 5pt
    val homeIndicatorBottom = w(0.0204f)      // 8pt
    val homeIndicatorZone = w(0.075f)
    /** Gap between the dock band's bottom edge and the screen edge. */
    val dockBottom = 0
    val pageDotSize = maxOf(4, w(0.02f))      // 15px
    val pageDotsH = w(0.0653f)
    /** Page dots are centred 28px above the dock band. */
    val pageDotsAboveDock = w(0.0373f)
    val widgetCorner = w(0.056f).toFloat()    // 22pt
    /** 23px label, baseline 32px under the icon (measured on the reference home screen). */
    val labelSize = screenW * 0.0307f
    val labelBaseline = w(0.0427f)
    val labelGap = w(0.012f)

    val iconSize: Int = if (cols >= 4) w(0.16f) else w(0.2f)   // 120px of 750 for 4 columns
    val dockIconSize: Int = w(0.16f)
    val dockH: Int = w(0.2453f)               // 184px band, icons centred in it
    val cellW: Int = (screenW - sidePadding * 2) / cols
    val gridTop: Int = maxOf(w(0.0893f), statusBarH + w(0.03f))   // first icon row starts 67px from the top
    val cellH: Int = w(0.2293f)               // 172px row pitch
    val gridBottom: Int = screenH - dockBottom - dockH - pageDotsH - w(0.01f)
    /** 6 rows on a 16:9 screen (like the reference); taller phones get more, shorter ones fewer. */
    val rows: Int = autoRows(screenW, screenH, cols, statusBarH).coerceAtLeast(rowsHint.coerceAtMost(4))
    val iconCorner = iconSize * 0.225f
    /** Room above each icon for the notification badge, which overhangs the icon's top edge by 17px of 750. */
    val iconHeadroom: Int = (iconSize * 0.14f).roundToInt()

    val folderPanelCorner = w(0.1f).toFloat()
    val glassCorner = w(0.06f).toFloat()

    companion object {
        /** Number of icon rows that fit between the first row and the page dots (6 on 480x854 and 750x1334). */
        fun autoRows(screenW: Int, screenH: Int, cols: Int, statusBarH: Int): Int {
            fun w(f: Float) = (screenW * f).roundToInt()
            val top = maxOf(w(0.0893f), statusBarH + w(0.03f))
            val bottom = screenH - w(0.2453f) - w(0.0653f) - w(0.01f)
            return ((bottom - top) / w(0.2293f).toFloat() + 0.05f).toInt().coerceIn(4, 7)
        }
    }
}
