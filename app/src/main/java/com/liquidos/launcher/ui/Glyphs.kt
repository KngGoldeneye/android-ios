package com.liquidos.launcher.ui

import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF

/**
 * SF-Symbols-like glyphs drawn with Canvas paths (no icon fonts, no Material assets).
 * Every function draws centred at (cx, cy) inside a box of size s using paint colour [color].
 */
object Glyphs {
    enum class G { AIRPLANE, CELLULAR, WIFI, BLUETOOTH, FLASHLIGHT, ROTATION_LOCK, BELL, CALCULATOR, CAMERA, TIMER, SUN, SPEAKER,
        PLAY, PAUSE, NEXT, PREV, SEARCH, LOCK, UNLOCK, PLUS, MOON, GEAR, CHEVRON_RIGHT, CHECK, XMARK, BATTERY, HAND, GRID, PHOTO, KEY, MIRROR, POWER, HEADPHONES, QR, HALF, ISLAND, DROP, LOCATION, PERSON, CALENDAR }

    private val p = Paint(Paint.ANTI_ALIAS_FLAG)
    private val path = Path()
    private val r = RectF()

    fun draw(c: Canvas, g: G, cx: Float, cy: Float, s: Float, color: Int) {
        p.reset(); p.isAntiAlias = true; p.color = color
        p.strokeCap = Paint.Cap.ROUND; p.strokeJoin = Paint.Join.ROUND
        val sw = s * 0.09f
        path.reset()
        when (g) {
            G.AIRPLANE -> {
                c.save(); c.rotate(45f, cx, cy)
                p.style = Paint.Style.FILL
                r.set(cx - s * 0.06f, cy - s * 0.46f, cx + s * 0.06f, cy + s * 0.4f); c.drawRoundRect(r, s * 0.06f, s * 0.06f, p)
                path.moveTo(cx - s * 0.05f, cy - s * 0.12f); path.lineTo(cx - s * 0.46f, cy + s * 0.1f); path.lineTo(cx - s * 0.46f, cy + s * 0.18f)
                path.lineTo(cx, cy + s * 0.06f); path.lineTo(cx + s * 0.46f, cy + s * 0.18f); path.lineTo(cx + s * 0.46f, cy + s * 0.1f)
                path.lineTo(cx + s * 0.05f, cy - s * 0.12f); path.close()
                path.moveTo(cx - s * 0.04f, cy + s * 0.26f); path.lineTo(cx - s * 0.2f, cy + s * 0.38f); path.lineTo(cx - s * 0.2f, cy + s * 0.43f)
                path.lineTo(cx + s * 0.2f, cy + s * 0.43f); path.lineTo(cx + s * 0.2f, cy + s * 0.38f); path.lineTo(cx + s * 0.04f, cy + s * 0.26f); path.close()
                c.drawPath(path, p); c.restore()
            }
            G.CELLULAR -> {
                p.style = Paint.Style.STROKE; p.strokeWidth = sw
                c.drawLine(cx, cy - s * 0.1f, cx, cy + s * 0.42f, p)
                p.style = Paint.Style.FILL; c.drawCircle(cx, cy - s * 0.14f, s * 0.08f, p)
                p.style = Paint.Style.STROKE
                for (i in 1..2) {
                    val rr = s * (0.16f + 0.14f * i)
                    r.set(cx - rr, cy - s * 0.14f - rr, cx + rr, cy - s * 0.14f + rr)
                    c.drawArc(r, 140f, 80f, false, p); c.drawArc(r, -40f, 80f, false, p)
                }
            }
            G.WIFI -> {
                val by = cy + s * 0.32f
                p.style = Paint.Style.STROKE; p.strokeWidth = sw * 1.05f; p.strokeCap = Paint.Cap.ROUND
                for (i in 1..2) { val rr = s * (0.22f + 0.2f * i); r.set(cx - rr, by - rr, cx + rr, by + rr); c.drawArc(r, -135f, 90f, false, p) }
                p.style = Paint.Style.FILL
                val rr = s * 0.22f; r.set(cx - rr, by - rr, cx + rr, by + rr); c.drawArc(r, -135f, 90f, true, p)
            }
            G.BLUETOOTH -> {
                p.style = Paint.Style.STROKE; p.strokeWidth = sw
                path.moveTo(cx - s * 0.2f, cy - s * 0.2f); path.lineTo(cx + s * 0.2f, cy + s * 0.18f); path.lineTo(cx, cy + s * 0.38f)
                path.lineTo(cx, cy - s * 0.38f); path.lineTo(cx + s * 0.2f, cy - s * 0.18f); path.lineTo(cx - s * 0.2f, cy + s * 0.2f)
                c.drawPath(path, p)
            }
            G.FLASHLIGHT -> {
                p.style = Paint.Style.FILL
                path.moveTo(cx - s * 0.22f, cy - s * 0.42f); path.lineTo(cx + s * 0.22f, cy - s * 0.42f); path.lineTo(cx + s * 0.22f, cy - s * 0.24f)
                path.lineTo(cx + s * 0.11f, cy - s * 0.06f); path.lineTo(cx + s * 0.11f, cy + s * 0.42f); path.lineTo(cx - s * 0.11f, cy + s * 0.42f)
                path.lineTo(cx - s * 0.11f, cy - s * 0.06f); path.lineTo(cx - s * 0.22f, cy - s * 0.24f); path.close()
                c.drawPath(path, p)
                p.color = 0x40000000
                c.drawCircle(cx, cy + s * 0.08f, s * 0.04f, p)
            }
            G.ROTATION_LOCK -> {
                p.style = Paint.Style.STROKE; p.strokeWidth = sw * 0.85f
                val rr = s * 0.4f; r.set(cx - rr, cy - rr, cx + rr, cy + rr)
                c.drawArc(r, -60f, 300f, false, p)
                p.style = Paint.Style.FILL
                path.moveTo(cx + rr * 0.5f + s * 0.1f, cy - rr * 0.87f); path.lineTo(cx + rr * 0.5f - s * 0.08f, cy - rr * 0.87f - s * 0.12f)
                path.lineTo(cx + rr * 0.5f - s * 0.06f, cy - rr * 0.87f + s * 0.14f); path.close(); c.drawPath(path, p)
                drawLock(c, cx, cy + s * 0.04f, s * 0.42f, false)
            }
            G.BELL -> {
                p.style = Paint.Style.FILL
                path.moveTo(cx - s * 0.3f, cy + s * 0.2f)
                path.cubicTo(cx - s * 0.22f, cy + s * 0.05f, cx - s * 0.28f, cy - s * 0.36f, cx, cy - s * 0.36f)
                path.cubicTo(cx + s * 0.28f, cy - s * 0.36f, cx + s * 0.22f, cy + s * 0.05f, cx + s * 0.3f, cy + s * 0.2f); path.close()
                c.drawPath(path, p)
                c.drawCircle(cx, cy + s * 0.3f, s * 0.07f, p)
            }
            G.CALCULATOR -> {
                p.style = Paint.Style.STROKE; p.strokeWidth = sw * 0.8f
                r.set(cx - s * 0.3f, cy - s * 0.4f, cx + s * 0.3f, cy + s * 0.4f); c.drawRoundRect(r, s * 0.08f, s * 0.08f, p)
                p.style = Paint.Style.FILL
                r.set(cx - s * 0.19f, cy - s * 0.29f, cx + s * 0.19f, cy - s * 0.12f); c.drawRoundRect(r, s * 0.03f, s * 0.03f, p)
                for (i in 0..1) for (j in 0..1) c.drawCircle(cx - s * 0.1f + i * s * 0.2f, cy + s * 0.04f + j * s * 0.18f, s * 0.05f, p)
            }
            G.CAMERA -> {
                p.style = Paint.Style.FILL
                path.moveTo(cx - s * 0.42f, cy - s * 0.18f); path.lineTo(cx - s * 0.18f, cy - s * 0.18f); path.lineTo(cx - s * 0.1f, cy - s * 0.3f)
                path.lineTo(cx + s * 0.1f, cy - s * 0.3f); path.lineTo(cx + s * 0.18f, cy - s * 0.18f); path.lineTo(cx + s * 0.42f, cy - s * 0.18f)
                path.lineTo(cx + s * 0.42f, cy + s * 0.3f); path.lineTo(cx - s * 0.42f, cy + s * 0.3f); path.close()
                c.drawPath(path, p)
                p.color = 0x8C000000.toInt()
                c.drawCircle(cx, cy + s * 0.05f, s * 0.15f, p)
                p.color = color; p.style = Paint.Style.STROKE; p.strokeWidth = sw * 0.6f
                c.drawCircle(cx, cy + s * 0.05f, s * 0.15f, p)
            }
            G.TIMER -> {
                p.style = Paint.Style.STROKE; p.strokeWidth = sw * 0.8f
                c.drawCircle(cx, cy + s * 0.04f, s * 0.36f, p)
                c.drawLine(cx, cy + s * 0.04f, cx, cy - s * 0.18f, p); c.drawLine(cx, cy + s * 0.04f, cx + s * 0.15f, cy + s * 0.12f, p)
                c.drawLine(cx - s * 0.08f, cy - s * 0.45f, cx + s * 0.08f, cy - s * 0.45f, p)
            }
            G.SUN -> {
                p.style = Paint.Style.FILL; c.drawCircle(cx, cy, s * 0.17f, p)
                p.style = Paint.Style.STROKE; p.strokeWidth = sw * 0.8f
                for (i in 0 until 8) {
                    val a = Math.toRadians(i * 45.0)
                    val c1 = s * 0.29f; val c2 = s * 0.4f
                    c.drawLine(cx + (c1 * Math.cos(a)).toFloat(), cy + (c1 * Math.sin(a)).toFloat(), cx + (c2 * Math.cos(a)).toFloat(), cy + (c2 * Math.sin(a)).toFloat(), p)
                }
            }
            G.SPEAKER -> {
                p.style = Paint.Style.FILL
                path.moveTo(cx - s * 0.4f, cy - s * 0.12f); path.lineTo(cx - s * 0.24f, cy - s * 0.12f); path.lineTo(cx - s * 0.02f, cy - s * 0.32f)
                path.lineTo(cx - s * 0.02f, cy + s * 0.32f); path.lineTo(cx - s * 0.24f, cy + s * 0.12f); path.lineTo(cx - s * 0.4f, cy + s * 0.12f); path.close()
                c.drawPath(path, p)
                p.style = Paint.Style.STROKE; p.strokeWidth = sw * 0.75f
                for (i in 1..2) { val rr = s * 0.14f * i; r.set(cx + s * 0.02f - rr, cy - rr, cx + s * 0.02f + rr, cy + rr); c.drawArc(r, -45f, 90f, false, p) }
            }
            G.PLAY -> {
                p.style = Paint.Style.FILL
                path.moveTo(cx - s * 0.26f, cy - s * 0.36f); path.lineTo(cx + s * 0.36f, cy); path.lineTo(cx - s * 0.26f, cy + s * 0.36f); path.close()
                c.drawPath(path, p)
            }
            G.PAUSE -> {
                p.style = Paint.Style.FILL
                r.set(cx - s * 0.26f, cy - s * 0.34f, cx - s * 0.08f, cy + s * 0.34f); c.drawRoundRect(r, s * 0.04f, s * 0.04f, p)
                r.set(cx + s * 0.08f, cy - s * 0.34f, cx + s * 0.26f, cy + s * 0.34f); c.drawRoundRect(r, s * 0.04f, s * 0.04f, p)
            }
            G.NEXT, G.PREV -> {
                c.save(); if (g == G.PREV) c.scale(-1f, 1f, cx, cy)
                p.style = Paint.Style.FILL
                path.moveTo(cx - s * 0.42f, cy - s * 0.24f); path.lineTo(cx, cy); path.lineTo(cx - s * 0.42f, cy + s * 0.24f); path.close()
                path.moveTo(cx, cy - s * 0.24f); path.lineTo(cx + s * 0.42f, cy); path.lineTo(cx, cy + s * 0.24f); path.close()
                c.drawPath(path, p); c.restore()
            }
            G.SEARCH -> {
                p.style = Paint.Style.STROKE; p.strokeWidth = sw
                c.drawCircle(cx - s * 0.07f, cy - s * 0.07f, s * 0.25f, p)
                c.drawLine(cx + s * 0.12f, cy + s * 0.12f, cx + s * 0.34f, cy + s * 0.34f, p)
            }
            G.LOCK -> drawLock(c, cx, cy, s, false)
            G.UNLOCK -> drawLock(c, cx, cy, s, true)
            G.PLUS -> {
                p.style = Paint.Style.STROKE; p.strokeWidth = sw
                c.drawLine(cx - s * 0.3f, cy, cx + s * 0.3f, cy, p); c.drawLine(cx, cy - s * 0.3f, cx, cy + s * 0.3f, p)
            }
            G.MOON -> {
                p.style = Paint.Style.FILL
                path.addCircle(cx, cy, s * 0.36f, Path.Direction.CW)
                val cut = Path().apply { addCircle(cx + s * 0.2f, cy - s * 0.16f, s * 0.3f, Path.Direction.CW) }
                path.op(cut, Path.Op.DIFFERENCE); c.drawPath(path, p)
            }
            G.MIRROR -> {   // two overlapping rounded rectangles (rectangle.on.rectangle)
                p.style = Paint.Style.STROKE; p.strokeWidth = sw
                r.set(cx - s * 0.08f, cy - s * 0.34f, cx + s * 0.4f, cy + s * 0.1f); c.drawRoundRect(r, s * 0.08f, s * 0.08f, p)
                r.set(cx - s * 0.4f, cy - s * 0.1f, cx + s * 0.08f, cy + s * 0.34f)
                p.style = Paint.Style.FILL; p.color = 0x33000000
                c.drawRoundRect(r, s * 0.08f, s * 0.08f, p)
                p.color = color; p.style = Paint.Style.STROKE; c.drawRoundRect(r, s * 0.08f, s * 0.08f, p)
            }
            G.QR -> {       // viewfinder corners with three finder squares
                p.style = Paint.Style.STROKE; p.strokeWidth = sw * 0.9f
                val k = s * 0.14f; val h = s * 0.42f
                for (sx in listOf(-1f, 1f)) for (sy in listOf(-1f, 1f)) {
                    path.reset(); path.moveTo(cx + sx * h, cy + sy * (h - k)); path.lineTo(cx + sx * h, cy + sy * h); path.lineTo(cx + sx * (h - k), cy + sy * h)
                    c.drawPath(path, p)
                }
                p.style = Paint.Style.FILL
                val q = s * 0.1f
                r.set(cx - s * 0.2f, cy - s * 0.2f, cx - s * 0.2f + q, cy - s * 0.2f + q); c.drawRect(r, p)
                r.set(cx + s * 0.1f, cy - s * 0.2f, cx + s * 0.1f + q, cy - s * 0.2f + q); c.drawRect(r, p)
                r.set(cx - s * 0.2f, cy + s * 0.1f, cx - s * 0.2f + q, cy + s * 0.1f + q); c.drawRect(r, p)
                r.set(cx + s * 0.08f, cy + s * 0.08f, cx + s * 0.08f + q, cy + s * 0.08f + q); c.drawRect(r, p)
            }
            G.HALF -> {      // Appearance: circle, right half filled
                p.style = Paint.Style.STROKE; p.strokeWidth = sw
                c.drawCircle(cx, cy, s * 0.36f, p)
                p.style = Paint.Style.FILL
                r.set(cx - s * 0.36f, cy - s * 0.36f, cx + s * 0.36f, cy + s * 0.36f); c.drawArc(r, -90f, 180f, true, p)
            }
            G.ISLAND -> {
                p.style = Paint.Style.FILL
                r.set(cx - s * 0.42f, cy - s * 0.12f, cx + s * 0.42f, cy + s * 0.12f); c.drawRoundRect(r, s * 0.12f, s * 0.12f, p)
                p.style = Paint.Style.STROKE; p.strokeWidth = sw * 0.7f
                r.set(cx - s * 0.2f, cy - s * 0.3f, cx + s * 0.2f, cy + s * 0.3f); c.drawRoundRect(r, s * 0.14f, s * 0.14f, p)
            }
            G.DROP -> {      // Liquid Glass
                p.style = Paint.Style.FILL
                path.moveTo(cx, cy - s * 0.42f); path.cubicTo(cx + s * 0.1f, cy - s * 0.2f, cx + s * 0.34f, cy, cx + s * 0.34f, cy + s * 0.16f)
                path.cubicTo(cx + s * 0.34f, cy + s * 0.36f, cx + s * 0.18f, cy + s * 0.44f, cx, cy + s * 0.44f)
                path.cubicTo(cx - s * 0.18f, cy + s * 0.44f, cx - s * 0.34f, cy + s * 0.36f, cx - s * 0.34f, cy + s * 0.16f)
                path.cubicTo(cx - s * 0.34f, cy, cx - s * 0.1f, cy - s * 0.2f, cx, cy - s * 0.42f); path.close()
                c.drawPath(path, p)
            }
            G.LOCATION -> {
                p.style = Paint.Style.FILL
                path.moveTo(cx + s * 0.4f, cy - s * 0.4f); path.lineTo(cx - s * 0.36f, cy - s * 0.06f); path.lineTo(cx - s * 0.04f, cy + s * 0.06f)
                path.lineTo(cx + s * 0.08f, cy + s * 0.38f); path.close()
                c.drawPath(path, p)
            }
            G.PERSON -> {
                p.style = Paint.Style.FILL
                c.drawCircle(cx, cy - s * 0.16f, s * 0.17f, p)
                r.set(cx - s * 0.32f, cy + s * 0.06f, cx + s * 0.32f, cy + s * 0.46f); c.drawRoundRect(r, s * 0.3f, s * 0.3f, p)
            }
            G.CALENDAR -> {
                p.style = Paint.Style.STROKE; p.strokeWidth = sw
                r.set(cx - s * 0.36f, cy - s * 0.3f, cx + s * 0.36f, cy + s * 0.4f); c.drawRoundRect(r, s * 0.1f, s * 0.1f, p)
                c.drawLine(cx - s * 0.36f, cy - s * 0.1f, cx + s * 0.36f, cy - s * 0.1f, p)
                c.drawLine(cx - s * 0.18f, cy - s * 0.4f, cx - s * 0.18f, cy - s * 0.2f, p); c.drawLine(cx + s * 0.18f, cy - s * 0.4f, cx + s * 0.18f, cy - s * 0.2f, p)
                p.style = Paint.Style.FILL; c.drawCircle(cx, cy + s * 0.14f, s * 0.07f, p)
            }
            G.POWER -> {
                p.style = Paint.Style.STROKE; p.strokeWidth = sw
                r.set(cx - s * 0.3f, cy - s * 0.26f, cx + s * 0.3f, cy + s * 0.34f); c.drawArc(r, -60f, 300f, false, p)
                c.drawLine(cx, cy - s * 0.4f, cx, cy - s * 0.04f, p)
            }
            G.HEADPHONES -> {
                p.style = Paint.Style.STROKE; p.strokeWidth = sw
                r.set(cx - s * 0.36f, cy - s * 0.36f, cx + s * 0.36f, cy + s * 0.36f); c.drawArc(r, 180f, 180f, false, p)
                p.style = Paint.Style.FILL
                r.set(cx - s * 0.42f, cy - s * 0.04f, cx - s * 0.2f, cy + s * 0.34f); c.drawRoundRect(r, s * 0.08f, s * 0.08f, p)
                r.set(cx + s * 0.2f, cy - s * 0.04f, cx + s * 0.42f, cy + s * 0.34f); c.drawRoundRect(r, s * 0.08f, s * 0.08f, p)
            }
            G.GEAR -> {
                p.style = Paint.Style.STROKE; p.strokeWidth = s * 0.14f
                for (i in 0 until 8) { c.save(); c.rotate(i * 45f, cx, cy); c.drawLine(cx, cy - s * 0.3f, cx, cy - s * 0.42f, p); c.restore() }
                p.strokeWidth = s * 0.12f; c.drawCircle(cx, cy, s * 0.24f, p)
            }
            G.CHEVRON_RIGHT -> {
                p.style = Paint.Style.STROKE; p.strokeWidth = sw * 0.9f
                path.moveTo(cx - s * 0.12f, cy - s * 0.26f); path.lineTo(cx + s * 0.14f, cy); path.lineTo(cx - s * 0.12f, cy + s * 0.26f)
                c.drawPath(path, p)
            }
            G.CHECK -> {
                p.style = Paint.Style.STROKE; p.strokeWidth = sw * 1.2f
                path.moveTo(cx - s * 0.32f, cy + s * 0.02f); path.lineTo(cx - s * 0.08f, cy + s * 0.26f); path.lineTo(cx + s * 0.34f, cy - s * 0.24f)
                c.drawPath(path, p)
            }
            G.XMARK -> {
                p.style = Paint.Style.STROKE; p.strokeWidth = sw
                c.drawLine(cx - s * 0.24f, cy - s * 0.24f, cx + s * 0.24f, cy + s * 0.24f, p)
                c.drawLine(cx + s * 0.24f, cy - s * 0.24f, cx - s * 0.24f, cy + s * 0.24f, p)
            }
            G.BATTERY -> {
                p.style = Paint.Style.STROKE; p.strokeWidth = sw * 0.7f
                r.set(cx - s * 0.4f, cy - s * 0.2f, cx + s * 0.32f, cy + s * 0.2f); c.drawRoundRect(r, s * 0.08f, s * 0.08f, p)
                p.style = Paint.Style.FILL
                r.set(cx + s * 0.36f, cy - s * 0.08f, cx + s * 0.44f, cy + s * 0.08f); c.drawRoundRect(r, s * 0.03f, s * 0.03f, p)
                r.set(cx - s * 0.32f, cy - s * 0.12f, cx + s * 0.04f, cy + s * 0.12f); c.drawRoundRect(r, s * 0.03f, s * 0.03f, p)
            }
            G.HAND -> {
                p.style = Paint.Style.FILL
                r.set(cx - s * 0.26f, cy - s * 0.05f, cx + s * 0.26f, cy + s * 0.42f); c.drawRoundRect(r, s * 0.18f, s * 0.18f, p)
                for (i in 0..3) { r.set(cx - s * 0.26f + i * s * 0.135f, cy - s * 0.38f + (if (i == 0 || i == 3) s * 0.08f else 0f), cx - s * 0.155f + i * s * 0.135f, cy + s * 0.05f); c.drawRoundRect(r, s * 0.05f, s * 0.05f, p) }
            }
            G.GRID -> {
                p.style = Paint.Style.FILL
                for (i in 0..1) for (j in 0..1) { r.set(cx - s * 0.36f + i * s * 0.4f, cy - s * 0.36f + j * s * 0.4f, cx - s * 0.04f + i * s * 0.4f, cy - s * 0.04f + j * s * 0.4f); c.drawRoundRect(r, s * 0.08f, s * 0.08f, p) }
            }
            G.PHOTO -> {
                p.style = Paint.Style.STROKE; p.strokeWidth = sw * 0.7f
                r.set(cx - s * 0.4f, cy - s * 0.3f, cx + s * 0.4f, cy + s * 0.3f); c.drawRoundRect(r, s * 0.08f, s * 0.08f, p)
                p.style = Paint.Style.FILL
                path.moveTo(cx - s * 0.34f, cy + s * 0.24f); path.lineTo(cx - s * 0.1f, cy - s * 0.04f); path.lineTo(cx + s * 0.06f, cy + s * 0.12f)
                path.lineTo(cx + s * 0.16f, cy + s * 0.04f); path.lineTo(cx + s * 0.34f, cy + s * 0.24f); path.close(); c.drawPath(path, p)
                c.drawCircle(cx + s * 0.18f, cy - s * 0.14f, s * 0.06f, p)
            }
            G.KEY -> {
                p.style = Paint.Style.STROKE; p.strokeWidth = sw * 0.9f
                c.drawCircle(cx - s * 0.18f, cy, s * 0.17f, p)
                c.drawLine(cx - s * 0.01f, cy, cx + s * 0.4f, cy, p)
                c.drawLine(cx + s * 0.3f, cy, cx + s * 0.3f, cy + s * 0.14f, p); c.drawLine(cx + s * 0.18f, cy, cx + s * 0.18f, cy + s * 0.1f, p)
            }
        }
    }

    private fun drawLock(c: Canvas, cx: Float, cy: Float, s: Float, open: Boolean) {
        p.style = Paint.Style.FILL
        r.set(cx - s * 0.3f, cy - s * 0.06f, cx + s * 0.3f, cy + s * 0.4f); c.drawRoundRect(r, s * 0.08f, s * 0.08f, p)
        p.style = Paint.Style.STROKE; p.strokeWidth = s * 0.1f
        val sx = if (open) s * 0.22f else 0f
        r.set(cx - s * 0.18f + sx, cy - s * 0.4f, cx + s * 0.18f + sx, cy + s * 0.04f)
        c.drawArc(r, 180f, 180f, false, p)
        c.drawLine(cx - s * 0.18f + sx, cy - s * 0.18f, cx - s * 0.18f + sx, cy - s * 0.06f, p)
        if (!open) c.drawLine(cx + s * 0.18f, cy - s * 0.18f, cx + s * 0.18f, cy - s * 0.06f, p)
    }
}
