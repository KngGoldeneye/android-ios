package com.liquidos.launcher.ui

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.view.View
import kotlin.math.abs

/**
 * Home-screen page control as on the reference iPhone: plain dots that are always visible (15px dots on a 36px pitch
 * at 750px width, the current page solid white and the others 47% white), no pill behind them.
 * Tapping them opens Spotlight.
 */
class PageIndicatorView(context: Context) : View(context) {
    var pageCount = 1
        set(v) { field = v; invalidate() }
    var position = 0f
        set(v) { field = v; invalidate() }
    var dotSize = dp(6f)
    private val p = Paint(Paint.ANTI_ALIAS_FLAG)

    override fun onDraw(c: Canvas) {
        if (pageCount < 1) return
        val cx = width / 2f; val cy = height / 2f
        val pitch = dotSize * 2.4f   // 36px / 15px
        var x = cx - pitch * (pageCount - 1) / 2f
        for (i in 0 until pageCount) {
            val d = 1f - abs(position - i).coerceAtMost(1f)
            val a = 0x78 + (0xFF - 0x78) * d
            p.color = (a.toInt() shl 24) or 0xFFFFFF
            c.drawCircle(x, cy, dotSize / 2f, p)
            x += pitch
        }
    }
}
