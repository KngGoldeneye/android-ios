package com.liquidos.launcher.core

import android.app.WallpaperManager
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Matrix
import android.graphics.Paint
import android.net.Uri
import android.os.Handler
import android.os.Looper
import com.bumptech.glide.Glide
import com.bumptech.glide.load.engine.DiskCacheStrategy
import java.io.File
import java.util.concurrent.CopyOnWriteArraySet

/**
 * Owns the wallpaper and its pre-blurred copy. Every [com.liquidos.launcher.ui.LiquidGlassView]
 * samples these two bitmaps through BitmapShaders positioned at the view's screen coordinates,
 * so "real-time" glass costs one textured draw per panel and zero per-frame blurring.
 */
object GlassEngine {
    interface Listener { fun onGlassChanged() }

    private lateinit var app: Context
    private val main = Handler(Looper.getMainLooper())
    private val io = com.liquidos.launcher.core.Background.serial()
    private val listeners = CopyOnWriteArraySet<Listener>()

    @Volatile var wallpaper: Bitmap? = null; private set
    /** 1/4-scale, heavily blurred wallpaper. */
    @Volatile var blurred: Bitmap? = null; private set
    var screenW = 480; private set
    var screenH = 854; private set
    /** 0 = Clear Glass … 1 = Tinted Frosted */
    var level: Float = 0.45f; private set
    /** Average luminance of the wallpaper (0..1), used to pick light/dark glyphs. */
    var luminance: Float = 0.5f; private set
    /** Dominant hue of the wallpaper, as a vivid colour (Control Center / widget tint) and a light pastel (lock clock). */
    @Volatile var accent: Int = 0xFF0A84FF.toInt(); private set
    @Volatile var accentLight: Int = 0xFFBFDFFF.toInt(); private set
    /** Wallpaper pixels of the depth ribbon (top 45% of the screen), drawn over the Lock Screen clock; null if none. */
    @Volatile var depth: Bitmap? = null; private set

    const val BLUR_SCALE = 0.25f

    fun init(ctx: Context) {
        app = ctx.applicationContext
        val dm = app.resources.displayMetrics
        screenW = minOf(dm.widthPixels, dm.heightPixels)
        screenH = maxOf(dm.widthPixels, dm.heightPixels)
        level = Prefs.glassLevel
        Prefs.addListener { key ->
            if (key == Prefs.KEY_GLASS) { level = Prefs.glassLevel; notifyListeners() }
            if (key == Prefs.KEY_WALLPAPER) reload()
        }
        reload()
    }

    fun setScreenSize(w: Int, h: Int) {
        if (w > 0 && h > 0 && (w != screenW || h != screenH)) { screenW = w; screenH = h; reload() }
    }

    fun add(l: Listener) { listeners.add(l) }
    fun remove(l: Listener) { listeners.remove(l) }
    private fun notifyListeners() = listeners.forEach { it.onGlassChanged() }
    /** Redraw every glass panel (accessibility switches changed). */
    fun notifyChanged() = main.post { notifyListeners() }

    fun customWallpaperFile(): File = File(app.filesDir, "wallpaper_custom.jpg")

    fun reload() {
        val id = Prefs.wallpaperId
        val w = screenW; val h = screenH
        io.execute {
            val src = try {
                if (id < 0 && customWallpaperFile().exists()) decodeCustom(w, h) else WallpaperFactory.render(id, w, h)
            } catch (t: Throwable) { WallpaperFactory.render(0, w, h) }
            val blur = BlurUtil.blur(app, BlurUtil.downscale(src, BLUR_SCALE), 14f)
            val lum = computeLuminance(blur)
            val hue = computeHue(blur)
            val dm = if (id >= 0) WallpaperFactory.depthMask(id, w, h) else null
            val dp = dm?.let { m ->
                val out = Bitmap.createBitmap(m.width, m.height, Bitmap.Config.ARGB_8888)
                val c = Canvas(out)
                c.drawBitmap(src, 0f, 0f, null)
                c.drawBitmap(m, 0f, 0f, Paint().apply { xfermode = android.graphics.PorterDuffXfermode(android.graphics.PorterDuff.Mode.DST_IN) })
                m.recycle(); out
            }
            main.post {
                val oldW = wallpaper; val oldB = blurred
                val oldD = depth
                wallpaper = src; blurred = blur; luminance = lum; depth = dp
                hue?.let { accent = android.graphics.Color.HSVToColor(floatArrayOf(it, 0.72f, 0.92f)); accentLight = android.graphics.Color.HSVToColor(floatArrayOf(it, 0.28f, 1f)) }
                notifyListeners()
                // recycle after views re-bound shaders
                main.postDelayed({ if (oldW !== wallpaper) oldW?.recycle(); if (oldB !== blurred) oldB?.recycle(); if (oldD !== depth) oldD?.recycle() }, 500)
            }
        }
    }

    /** Copies a gallery picture into app storage (centre-cropped to the screen) and applies it. */
    fun importCustom(uri: Uri, done: (Boolean) -> Unit) {
        val w = screenW; val h = screenH
        io.execute {
            val ok = try {
                val bmp = Glide.with(app).asBitmap().load(uri)
                    .diskCacheStrategy(DiskCacheStrategy.NONE).skipMemoryCache(true)
                    .centerCrop().submit(w, h).get()
                val out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
                val c = Canvas(out)
                val m = Matrix()
                val s = maxOf(w / bmp.width.toFloat(), h / bmp.height.toFloat())
                m.setScale(s, s)
                m.postTranslate((w - bmp.width * s) / 2f, (h - bmp.height * s) / 2f)
                c.drawBitmap(bmp, m, Paint(Paint.FILTER_BITMAP_FLAG))
                customWallpaperFile().outputStream().use { out.compress(Bitmap.CompressFormat.JPEG, 92, it) }
                out.recycle()
                true
            } catch (t: Throwable) { false }
            main.post {
                if (ok) {
                    if (Prefs.wallpaperId == -1) reload() else Prefs.wallpaperId = -1
                    if (Prefs.alsoSetSystemWallpaper) applySystemWallpaperAsync()
                }
                done(ok)
            }
        }
    }

    /** Mirrors the launcher wallpaper to the Android system/lock wallpaper (SET_WALLPAPER). */
    fun applySystemWallpaperAsync() {
        val w = screenW; val h = screenH; val id = Prefs.wallpaperId
        io.execute {
            try {
                val bmp = if (id < 0) decodeCustom(w, h) else WallpaperFactory.render(id, w, h)
                WallpaperManager.getInstance(app).setBitmap(bmp)
                bmp.recycle()
            } catch (_: Throwable) { }
        }
    }

    private fun decodeCustom(w: Int, h: Int): Bitmap {
        val f = customWallpaperFile()
        val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(f.path, o)
        var sample = 1
        while (o.outWidth / (sample * 2) >= w && o.outHeight / (sample * 2) >= h) sample *= 2
        val bmp = BitmapFactory.decodeFile(f.path, BitmapFactory.Options().apply { inSampleSize = sample })
        if (bmp.width == w && bmp.height == h) return bmp
        val out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val s = maxOf(w / bmp.width.toFloat(), h / bmp.height.toFloat())
        val m = Matrix().apply { setScale(s, s); postTranslate((w - bmp.width * s) / 2f, (h - bmp.height * s) / 2f) }
        Canvas(out).drawBitmap(bmp, m, Paint(Paint.FILTER_BITMAP_FLAG))
        bmp.recycle()
        return out
    }

    /** Hue (0..360) of the wallpaper's most colourful mid-tone areas, or null for a grey wallpaper. */
    private fun computeHue(b: Bitmap): Float? {
        var sx = 0.0; var sy = 0.0; var wsum = 0.0
        val hsv = FloatArray(3)
        val stepX = maxOf(1, b.width / 24); val stepY = maxOf(1, b.height / 24)
        var y = 0
        while (y < b.height) {
            var x = 0
            while (x < b.width) {
                android.graphics.Color.colorToHSV(b.getPixel(x, y), hsv)
                val w = (hsv[1] * hsv[1] * (1.0 - Math.abs(hsv[2] - 0.6) * 1.4).coerceAtLeast(0.02))
                val a = Math.toRadians(hsv[0].toDouble())
                sx += Math.cos(a) * w; sy += Math.sin(a) * w; wsum += w
                x += stepX
            }
            y += stepY
        }
        if (wsum < 0.05 || (sx * sx + sy * sy) < 1e-6) return null
        val deg = Math.toDegrees(Math.atan2(sy, sx)).toFloat()
        return if (deg < 0) deg + 360f else deg
    }

    private fun computeLuminance(b: Bitmap): Float {
        var sum = 0.0; var n = 0
        val stepX = maxOf(1, b.width / 16); val stepY = maxOf(1, b.height / 16)
        var y = 0
        while (y < b.height) {
            var x = 0
            while (x < b.width) {
                val c = b.getPixel(x, y)
                sum += (0.2126 * ((c shr 16) and 0xFF) + 0.7152 * ((c shr 8) and 0xFF) + 0.0722 * (c and 0xFF)) / 255.0
                n++; x += stepX
            }
            y += stepY
        }
        return if (n == 0) 0.5f else (sum / n).toFloat()
    }
}
