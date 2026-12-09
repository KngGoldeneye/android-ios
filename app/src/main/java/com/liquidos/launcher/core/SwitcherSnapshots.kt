package com.liquidos.launcher.core

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.os.Handler
import android.os.Looper
import android.util.LruCache
import android.view.View
import java.io.File
import kotlin.math.max
import kotlin.math.min

/**
 * Thumbnails for the App Switcher. Android 9 gives a launcher no access to other apps' task
 * snapshots, so when an app is launched we keep a small picture of the *launcher's own* screen
 * (home page, folder, Spotlight, App Library...) the user was looking at. The switcher card for that
 * app shows it, iOS-style, instead of a bare icon.
 *
 * Size adapts to the device: the picture is [SCALE] of the window, capped to [MAX_EDGE] px on its
 * long side, so a 480x854 phone keeps ~300 KB per thumbnail and a 1440p phone no more than ~0.5 MB.
 * Memory is bounded by an LRU budget derived from the heap, and a JPEG copy in the cache dir lets the
 * cards survive process death. All methods that touch bitmaps run on the main thread.
 */
object SwitcherSnapshots {
    private const val SCALE = 0.6f
    private const val MAX_EDGE = 720f

    private val main = Handler(Looper.getMainLooper())
    private val disk = Background.serial()
    private var dir: File? = null

    private val memory = object : LruCache<String, Bitmap>(
        (Runtime.getRuntime().maxMemory() / 32).toInt().coerceIn(3 shl 20, 12 shl 20)
    ) {
        override fun sizeOf(key: String, value: Bitmap) = value.byteCount
    }
    private val loading = HashSet<String>()

    fun init(ctx: Context) { dir = File(ctx.applicationContext.cacheDir, "switcher").also { it.mkdirs() } }

    private fun file(key: String) = dir?.let { File(it, key.replace(Regex("[^A-Za-z0-9._-]"), "_") + ".jpg") }

    /** Draws [view] (the launcher window) into a small bitmap and remembers it for [key]. */
    fun capture(view: View, key: String) {
        val w = view.width; val h = view.height
        if (w <= 0 || h <= 0) return
        val s = min(SCALE, MAX_EDGE / max(w, h))
        try {
            val bmp = Bitmap.createBitmap(max(1, (w * s).toInt()), max(1, (h * s).toInt()), Bitmap.Config.RGB_565)
            val c = Canvas(bmp)
            c.scale(bmp.width / w.toFloat(), bmp.height / h.toFloat())
            view.draw(c)
            memory.put(key, bmp)
            val f = file(key) ?: return
            disk.execute { try { f.outputStream().use { bmp.compress(Bitmap.CompressFormat.JPEG, 78, it) } } catch (_: Throwable) { } }
        } catch (_: Throwable) { /* out of memory or an unsupported draw: the card falls back to the icon */ }
    }

    /**
     * The thumbnail if it is in memory. Otherwise null, and it is read from disk in the background;
     * [onLoaded] is then called on the main thread so the card can redraw.
     */
    fun get(key: String, onLoaded: () -> Unit): Bitmap? {
        memory.get(key)?.let { return it }
        val f = file(key)
        if (f == null || !loading.add(key)) return null
        disk.execute {
            val b = try { if (f.exists()) BitmapFactory.decodeFile(f.path, BitmapFactory.Options().apply { inPreferredConfig = Bitmap.Config.RGB_565 }) else null } catch (_: Throwable) { null }
            main.post { loading.remove(key); if (b != null) { memory.put(key, b); onLoaded() } }
        }
        return null
    }

    fun remove(key: String) {
        memory.remove(key)
        file(key)?.let { f -> disk.execute { f.delete() } }
    }

    /** Keeps only thumbnails whose app is still in [keep] (the recents list). */
    fun retain(keep: Collection<String>) {
        val d = dir ?: return
        val names = keep.mapNotNull { file(it)?.name }.toSet()
        memory.snapshot().keys.filter { it !in keep }.forEach { memory.remove(it) }
        disk.execute { d.listFiles()?.forEach { if (it.name !in names) it.delete() } }
    }

    fun clear() { memory.evictAll(); retain(emptyList()) }
}
