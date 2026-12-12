package com.liquidos.launcher.core

import android.content.Context
import android.content.pm.LauncherActivityInfo
import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Shader
import android.graphics.drawable.AdaptiveIconDrawable
import android.graphics.drawable.Drawable
import com.liquidos.launcher.R
import java.util.Calendar
import java.util.Locale
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.pow
import kotlin.math.sign
import kotlin.math.sin

/**
 * Turns every Android launcher icon into an iOS-style squircle icon.
 *  1. Known system apps (Phone, Messages, Camera, Settings, Gallery, Browser, Clock, Calculator,
 *     Play Store, Mail, Calendar, Music, Contacts, Files, Maps, Notes, Weather…) are replaced by the
 *     bundled `res/drawable-nodpi/ic_ios_*.png` artwork and relabelled.
 *  2. Adaptive icons are rendered full-bleed (both layers) and masked.
 *  3. Legacy icons get a full-bleed tile (white, or the icon itself if it is already square) and are masked.
 * The mask is a continuous-curvature superellipse (n≈5) whose corner reads as Apple's ~22.5% radius.
 */
object IosIconPackManager {

    data class Replacement(val res: Int, val label: String)

    private val exact: Map<String, Replacement> by lazy {
        val phone = Replacement(R.drawable.ic_ios_phone, "Phone")
        val msg = Replacement(R.drawable.ic_ios_messages, "Messages")
        val cam = Replacement(R.drawable.ic_ios_camera, "Camera")
        val photos = Replacement(R.drawable.ic_ios_photos, "Photos")
        val browser = Replacement(R.drawable.ic_ios_browser, "Safari")
        val clock = Replacement(R.drawable.ic_ios_clock, "Clock")
        val calc = Replacement(R.drawable.ic_ios_calculator, "Calculator")
        val store = Replacement(R.drawable.ic_ios_store, "Store")
        val mail = Replacement(R.drawable.ic_ios_mail, "Mail")
        val cal = Replacement(R.drawable.ic_ios_calendar, "Calendar")
        val music = Replacement(R.drawable.ic_ios_music, "Music")
        val contacts = Replacement(R.drawable.ic_ios_contacts, "Contacts")
        val files = Replacement(R.drawable.ic_ios_files, "Files")
        val maps = Replacement(R.drawable.ic_ios_maps, "Maps")
        val notes = Replacement(R.drawable.ic_ios_notes, "Notes")
        val reminders = Replacement(R.drawable.ic_ios_reminders, "Reminders")
        mapOf(
            "com.android.dialer" to phone, "com.google.android.dialer" to phone, "com.android.phone" to phone,
            "com.samsung.android.dialer" to phone, "com.android.incallui" to phone,
            "com.android.mms" to msg, "com.android.messaging" to msg, "com.google.android.apps.messaging" to msg,
            "com.samsung.android.messaging" to msg,
            "com.android.camera" to cam, "com.android.camera2" to cam, "com.google.android.GoogleCamera" to cam,
            "org.codeaurora.snapcam" to cam, "com.mediatek.camera" to cam, "com.sec.android.app.camera" to cam,
            "com.android.gallery3d" to photos, "com.google.android.apps.photos" to photos, "com.android.gallery" to photos,
            "com.sec.android.gallery3d" to photos, "com.mediatek.gallery3d" to photos, "com.google.android.apps.photosgo" to photos,
            "com.android.browser" to browser, "com.android.chrome" to browser, "org.mozilla.firefox" to browser,
            "com.opera.mini.native" to browser, "com.sec.android.app.sbrowser" to browser, "com.google.android.apps.searchlite" to browser,
            "com.android.deskclock" to clock, "com.google.android.deskclock" to clock, "com.sec.android.app.clockpackage" to clock,
            "com.android.calculator2" to calc, "com.google.android.calculator" to calc, "com.sec.android.app.popupcalculator" to calc,
            "com.android.vending" to store,
            "com.android.email" to mail, "com.google.android.gm" to mail, "com.google.android.gm.lite" to mail,
            "com.android.calendar" to cal, "com.google.android.calendar" to cal, "com.samsung.android.calendar" to cal,
            "com.android.music" to music, "com.google.android.music" to music, "com.google.android.apps.youtube.music" to music,
            "com.android.contacts" to contacts, "com.google.android.contacts" to contacts,
            "com.android.documentsui" to files, "com.google.android.apps.nbu.files" to files, "com.mediatek.filemanager" to files,
            "com.android.filemanager" to files,
            "com.google.android.apps.maps" to maps, "com.google.android.apps.mapslite" to maps,
            "com.google.android.keep" to notes, "com.android.notes" to notes,
            "com.google.android.apps.tasks" to reminders,
            "com.google.android.apps.tachyon" to Replacement(R.drawable.ic_ios_facetime, "FaceTime"),
            "com.google.android.videos" to Replacement(R.drawable.ic_ios_tv, "TV"),
            "com.google.android.apps.podcasts" to Replacement(R.drawable.ic_ios_podcasts, "Podcasts"),
            "com.android.soundrecorder" to Replacement(R.drawable.ic_ios_voice_memos, "Voice Memos"),
            "com.google.android.apps.recorder" to Replacement(R.drawable.ic_ios_voice_memos, "Voice Memos"),
            "com.google.android.apps.magazines" to Replacement(R.drawable.ic_ios_news, "News"),
            "com.google.android.apps.books" to Replacement(R.drawable.ic_ios_books, "Books"),
            "com.google.android.apps.walletnfcrel" to Replacement(R.drawable.ic_ios_wallet, "Wallet"),
            "com.google.android.apps.fitness" to Replacement(R.drawable.ic_ios_health, "Health"),
            "com.google.android.apps.healthdata" to Replacement(R.drawable.ic_ios_health, "Health"),
            "com.samsung.android.shealth" to Replacement(R.drawable.ic_ios_fitness, "Fitness"),
            "com.google.android.apps.translate" to Replacement(R.drawable.ic_ios_translate, "Translate"),
            "com.google.android.apps.measure" to Replacement(R.drawable.ic_ios_measure, "Measure"),
            "com.google.android.apps.magnifier" to Replacement(R.drawable.ic_ios_magnifier, "Magnifier"),
            "com.android.magnifier" to Replacement(R.drawable.ic_ios_magnifier, "Magnifier"),
            "com.google.android.apps.tips" to Replacement(R.drawable.ic_ios_tips, "Tips"),
            "com.google.android.wearable.app" to Replacement(R.drawable.ic_ios_watch, "Watch"),
            "com.samsung.android.app.watchmanager" to Replacement(R.drawable.ic_ios_watch, "Watch"),
            "com.google.android.apps.wellbeing" to Replacement(R.drawable.ic_ios_screen_time, "Screen Time"),
            "com.samsung.android.forest" to Replacement(R.drawable.ic_ios_screen_time, "Screen Time"),
            "com.google.android.apps.accessibility.maui.actionblocks" to Replacement(R.drawable.ic_ios_shortcuts, "Shortcuts"),
            "com.samsung.android.app.routines" to Replacement(R.drawable.ic_ios_shortcuts, "Shortcuts"),
            "com.sec.android.app.compass" to Replacement(R.drawable.ic_ios_compass, "Compass"),
            "com.google.android.apps.chromecast.app" to Replacement(R.drawable.ic_ios_home, "Home")
        )
    }

    private val keywords = listOf(
        "dialer" to Replacement(R.drawable.ic_ios_phone, "Phone"),
        "messag" to Replacement(R.drawable.ic_ios_messages, "Messages"),
        "camera" to Replacement(R.drawable.ic_ios_camera, "Camera"),
        "gallery" to Replacement(R.drawable.ic_ios_photos, "Photos"),
        "deskclock" to Replacement(R.drawable.ic_ios_clock, "Clock"),
        "calculator" to Replacement(R.drawable.ic_ios_calculator, "Calculator"),
        "weather" to Replacement(R.drawable.ic_ios_weather, "Weather"),
        "filemanager" to Replacement(R.drawable.ic_ios_files, "Files"),
        "calendar" to Replacement(R.drawable.ic_ios_calendar, "Calendar"),
        "music" to Replacement(R.drawable.ic_ios_music, "Music"),
        "compass" to Replacement(R.drawable.ic_ios_compass, "Compass"),
        "translate" to Replacement(R.drawable.ic_ios_translate, "Translate"),
        "wallet" to Replacement(R.drawable.ic_ios_wallet, "Wallet"),
        "magnifier" to Replacement(R.drawable.ic_ios_magnifier, "Magnifier"),
        "wellbeing" to Replacement(R.drawable.ic_ios_screen_time, "Screen Time"),
        "shealth" to Replacement(R.drawable.ic_ios_health, "Health")
    )

    fun replacementFor(ctx: Context, pkg: String, cls: String): Replacement? {
        if (pkg == ctx.packageName && cls.endsWith(".GamesActivity")) return Replacement(R.drawable.ic_ios_games, "Games")
        if (pkg == ctx.packageName) return Replacement(R.drawable.ic_ios_settings, "Settings")
        if (pkg == "com.android.settings") return Replacement(R.drawable.ic_ios_settings, "System")
        exact[pkg]?.let { return it }
        val p = pkg.lowercase(Locale.ROOT)
        return keywords.firstOrNull { p.contains(it.first) }?.second
    }

    // ------------------------------------------------------------------ squircle
    private val pathCache = HashMap<Int, Path>()

    @Synchronized
    fun squircle(size: Float, n: Double = 5.0): Path {
        val key = (size * 10).toInt()
        pathCache[key]?.let { return it }
        val path = Path()
        val a = size / 2.0
        val steps = 96
        for (i in 0..steps) {
            val t = 2.0 * Math.PI * i / steps
            val c = cos(t); val s = sin(t)
            val x = a + a * sign(c) * abs(c).pow(2.0 / n)
            val y = a + a * sign(s) * abs(s).pow(2.0 / n)
            if (i == 0) path.moveTo(x.toFloat(), y.toFloat()) else path.lineTo(x.toFloat(), y.toFloat())
        }
        path.close()
        if (pathCache.size > 16) pathCache.clear()
        pathCache[key] = path
        return path
    }

    /** Builds the final icon bitmap. Runs on a worker thread. */
    fun makeIcon(ctx: Context, info: LauncherActivityInfo, size: Int): Bitmap {
        val rep = replacementFor(ctx, info.componentName.packageName, info.componentName.className)
        val square = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val c = Canvas(square)
        if (rep != null) {
            drawRes(ctx, c, rep.res, size)
        } else {
            val d = try { info.getIcon(0) } catch (t: Throwable) { null }
            drawForeign(ctx, c, d, size)
        }
        return finish(styled(square, Prefs.iconStyle, Prefs.iconTint))
    }

    private fun styled(square: Bitmap, style: Int, tint: Int): Bitmap {
        val s = IconStyle.apply(square, style, tint)
        if (s !== square) square.recycle()
        return s
    }

    /** [style]/[tint] default to the user's choice; Settings passes others to preview every style. */
    fun makeResIcon(ctx: Context, res: Int, size: Int, style: Int = Prefs.iconStyle, tint: Int = Prefs.iconTint): Bitmap {
        val square = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val c = Canvas(square)
        drawRes(ctx, c, res, size)
        return finish(styled(square, style, tint))
    }

    /** Real pack art already has a squircle alpha. Don't recolor or re-mask it. */
    private fun finish(square: Bitmap): Bitmap = if (shaped(square)) square else mask(square, square.width)

    private fun shaped(bmp: Bitmap): Boolean {
        val s = bmp.width
        val inset = (s * 0.04f).toInt().coerceAtLeast(1)
        fun a(x: Int, y: Int) = Color.alpha(bmp.getPixel(x, y))
        return a(inset, inset) < 24 &&
            a(s - 1 - inset, inset) < 24 &&
            a(inset, s - 1 - inset) < 24 &&
            a(s - 1 - inset, s - 1 - inset) < 24
    }

    private fun drawRes(ctx: Context, c: Canvas, res: Int, size: Int) {
        val d = ctx.getDrawable(res) ?: return
        d.setBounds(0, 0, size, size)
        d.draw(c)
    }

    private fun drawForeign(ctx: Context, c: Canvas, d: Drawable?, size: Int) {
        if (d == null) { drawRes(ctx, c, R.drawable.ic_ios_generic, size); return }
        if (d is AdaptiveIconDrawable) {
            // Show ~77% of the 108dp canvas: full bleed, like an iOS icon.
            val inset = (size * 0.2f).toInt()
            d.background?.let { it.setBounds(-inset, -inset, size + inset, size + inset); it.draw(c) }
            d.foreground?.let { it.setBounds(-inset, -inset, size + inset, size + inset); it.draw(c) }
            return
        }
        // Legacy icon: rasterise and inspect the corners.
        val tmp = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val tc = Canvas(tmp)
        d.setBounds(0, 0, size, size)
        d.draw(tc)
        val m = (size * 0.12f).toInt()
        val cornersOpaque = listOf(tmp.getPixel(m, m), tmp.getPixel(size - 1 - m, m), tmp.getPixel(m, size - 1 - m), tmp.getPixel(size - 1 - m, size - 1 - m))
            .all { Color.alpha(it) > 230 }
        if (cornersOpaque) {
            // Already a square tile: scale up slightly to drop its own rounded edge.
            val p = Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG)
            c.save(); c.scale(1.12f, 1.12f, size / 2f, size / 2f); c.drawBitmap(tmp, 0f, 0f, p); c.restore()
        } else {
            val bg = Paint(Paint.ANTI_ALIAS_FLAG)
            bg.shader = LinearGradient(0f, 0f, 0f, size.toFloat(), Color.WHITE, 0xFFEDEDF2.toInt(), Shader.TileMode.CLAMP)
            c.drawRect(0f, 0f, size.toFloat(), size.toFloat(), bg)
            val p = Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG)
            c.save(); c.scale(0.8f, 0.8f, size / 2f, size / 2f); c.drawBitmap(tmp, 0f, 0f, p); c.restore()
        }
        tmp.recycle()
    }

    /** Pack artwork already includes the clock face, so live hands would double up. */
    @Suppress("UNUSED_PARAMETER")
    fun isClock(ctx: Context, cn: android.content.ComponentName): Boolean = false

    fun drawClockHands(c: Canvas, size: Int) {
        val now = Calendar.getInstance()
        val cx = size / 2f
        val m = now.get(Calendar.MINUTE) + now.get(Calendar.SECOND) / 60f
        val h = (now.get(Calendar.HOUR) + m / 60f) * 30f
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        p.strokeCap = Paint.Cap.ROUND
        p.setShadowLayer(size * 0.012f, 0f, size * 0.008f, 0x55000000)
        fun hand(deg: Float, len: Float, w: Float, color: Int, tail: Float = 0f) {
            p.color = color; p.strokeWidth = size * w
            val a = Math.toRadians(deg.toDouble())
            val sx = Math.sin(a).toFloat(); val cy = -Math.cos(a).toFloat()
            c.drawLine(cx - sx * size * tail, cx - cy * size * tail, cx + sx * size * len, cx + cy * size * len, p)
        }
        hand(h, 0.25f, 0.04f, 0xFF1C1C1E.toInt())
        hand(m * 6f, 0.37f, 0.03f, 0xFF1C1C1E.toInt())
        hand(now.get(Calendar.SECOND) * 6f, 0.40f, 0.013f, 0xFFFF6A00.toInt(), 0.09f)
        p.clearShadowLayer(); p.color = 0xFFFF6A00.toInt(); c.drawCircle(cx, cx, size * 0.028f, p)
        p.color = 0xFFFFFFFF.toInt(); c.drawCircle(cx, cx, size * 0.011f, p)
    }

    /** Applies the squircle mask plus the subtle Liquid Glass specular rim. */
    fun mask(square: Bitmap, size: Int): Bitmap {
        val out = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val c = Canvas(out)
        val path = squircle(size.toFloat())
        val p = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
        p.shader = BitmapShader(square, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP)
        c.drawPath(path, p)
        // top gloss + faint bottom shade (same as the preview's icon sheen)
        val gloss = Paint(Paint.ANTI_ALIAS_FLAG)
        gloss.shader = LinearGradient(0f, 0f, 0f, size.toFloat(), intArrayOf(0x42FFFFFF, 0x00FFFFFF, 0x00000000, 0x0F000000),
            floatArrayOf(0f, 0.5f, 0.5f, 1f), Shader.TileMode.CLAMP)
        c.drawPath(path, gloss)
        // specular rim: brighter top-left, fading bottom-right
        val rim = Paint(Paint.ANTI_ALIAS_FLAG)
        rim.style = Paint.Style.STROKE
        rim.strokeWidth = maxOf(1f, size / 64f)
        rim.shader = LinearGradient(0f, 0f, size.toFloat(), size.toFloat(), 0x66FFFFFF, 0x0DFFFFFF, Shader.TileMode.CLAMP)
        c.save()
        val s = (size - rim.strokeWidth) / size
        c.scale(s, s, size / 2f, size / 2f)
        c.drawPath(path, rim)
        c.restore()
        square.recycle()
        return out
    }
}
