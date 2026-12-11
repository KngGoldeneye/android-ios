package com.liquidos.launcher.core

import android.graphics.Bitmap
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.CopyOnWriteArraySet

/**
 * Several Lock Screens, like iOS: each has its own wallpaper and can be linked to a Focus. When a linked Focus
 * turns on, its Lock Screen is shown; when it turns off, the launcher falls back to the first unlinked one.
 * Edited from the Lock Screen's long-press sheet (Screens tab).
 */
object LockScreens {
    /** [wallpaper] = [SAME_AS_HOME] or an index into [WallpaperFactory.specs]. */
    class Screen(val id: String, var name: String, var wallpaper: Int = SAME_AS_HOME, var focusId: String? = null)

    const val SAME_AS_HOME = -1
    val list = ArrayList<Screen>()
    var activeId: String = "main"; private set
    private val listeners = CopyOnWriteArraySet<() -> Unit>()
    private val cache = LinkedHashMap<Int, Bitmap>()

    val active: Screen get() = list.firstOrNull { it.id == activeId } ?: list.first()

    fun init() {
        load()
        activeId = Prefs.getString("lock_active", null)?.takeIf { id -> list.any { it.id == id } } ?: list.first().id
        FocusManager.add { followFocus() }
    }

    fun add(l: () -> Unit) { listeners.add(l) }
    fun remove(l: () -> Unit) { listeners.remove(l) }
    private fun fire() = listeners.forEach { it() }

    fun select(id: String) {
        if (list.none { it.id == id }) return
        activeId = id; Prefs.putString("lock_active", id); fire()
    }

    fun create(): Screen {
        val n = list.size + 1
        val s = Screen("ls" + System.currentTimeMillis().toString(36), "Lock Screen $n", Prefs.wallpaperId.coerceAtLeast(0))
        list += s; save(); select(s.id); return s
    }

    fun delete(id: String) {
        if (list.size <= 1) return
        list.removeAll { it.id == id }
        if (activeId == id) activeId = list.first().id
        Prefs.putString("lock_active", activeId); save(); fire()
    }

    /** Cycles the wallpaper of [s]: Same as Home, then every built-in wallpaper. */
    fun cycleWallpaper(s: Screen) {
        val n = WallpaperFactory.specs.size
        s.wallpaper = if (s.wallpaper >= n - 1) SAME_AS_HOME else s.wallpaper + 1
        cache.remove(s.wallpaper); save(); fire()
    }

    /** Steps [s]'s wallpaper forwards (+1) or backwards (-1) through Same as Home and every built-in one (the edit-mode swipe). */
    fun stepWallpaper(s: Screen, dir: Int) {
        val n = WallpaperFactory.specs.size
        val slots = n + 1                              // -1 (Same as Home) … n-1
        s.wallpaper = ((s.wallpaper + 1 + dir + slots) % slots) - 1
        save(); fire()
    }

    /** Cycles the linked Focus of [s]: none, then each Focus in turn. */
    fun cycleFocus(s: Screen) {
        val ids = listOf<String?>(null) + FocusManager.list.map { it.id }
        val next = ids[(ids.indexOf(s.focusId).coerceAtLeast(0) + 1) % ids.size]
        // a Focus belongs to one Lock Screen only
        if (next != null) list.filter { it !== s && it.focusId == next }.forEach { it.focusId = null }
        s.focusId = next; save(); followFocus(); fire()
    }

    fun get(id: String): Screen? = list.firstOrNull { it.id == id }

    fun wallpaperName(s: Screen): String =
        if (s.wallpaper < 0) "Same as Home" else WallpaperFactory.specs.getOrNull(s.wallpaper)?.name ?: "Wallpaper"

    fun focusName(s: Screen): String = FocusManager.list.firstOrNull { it.id == s.focusId }?.name ?: "None"

    /** Switches to the Lock Screen linked to the Focus that just turned on, or back to an unlinked one when it ends. */
    private fun followFocus() {
        val f = FocusManager.activeId
        val linked = f?.let { id -> list.firstOrNull { it.focusId == id } }
        val target = linked ?: list.firstOrNull { it.focusId == null } ?: list.first()
        if (target.id != activeId && (linked != null || active.focusId != null)) select(target.id)
    }

    /** Pre-rendered wallpaper of [s] at screen size, or null for Same as Home. Renders on the shared worker pool. */
    fun wallpaperFor(s: Screen, w: Int, h: Int, ready: (Bitmap?) -> Unit) {
        if (s.wallpaper < 0 || w <= 0 || h <= 0) { ready(null); return }
        synchronized(cache) { cache[s.wallpaper]?.takeIf { !it.isRecycled && it.width == w } }?.let { ready(it); return }
        Background.io.execute {
            val b = try { WallpaperFactory.render(s.wallpaper, w, h) } catch (_: Throwable) { null }
            android.os.Handler(android.os.Looper.getMainLooper()).post {
                if (b != null) synchronized(cache) {
                    cache[s.wallpaper] = b
                    while (cache.size > 3) { val k = cache.keys.first(); cache.remove(k) }
                }
                ready(b)
            }
        }
    }

    fun save() {
        val arr = JSONArray()
        for (s in list) arr.put(JSONObject().apply { put("id", s.id); put("name", s.name); put("wp", s.wallpaper); put("focus", s.focusId ?: JSONObject.NULL) })
        Prefs.putString("lock_screens", arr.toString())
    }

    private fun load() {
        list.clear()
        val raw = Prefs.getString("lock_screens", null)
        if (raw != null) try {
            val arr = JSONArray(raw)
            for (i in 0 until arr.length()) {
                val o = arr.getJSONObject(i)
                list += Screen(o.getString("id"), o.optString("name", "Lock Screen"), o.optInt("wp", SAME_AS_HOME), if (o.isNull("focus")) null else o.optString("focus"))
            }
        } catch (_: Exception) { list.clear() }
        if (list.isEmpty()) list += Screen("main", "Lock Screen 1")
    }
}
