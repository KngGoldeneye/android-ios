package com.liquidos.launcher.core

import android.content.Context
import android.content.SharedPreferences
import java.security.MessageDigest
import java.util.concurrent.CopyOnWriteArraySet

/** All launcher settings. Listeners fire on the main thread when a key changes. */
object Prefs {
    const val KEY_GRID = "grid_cols"
    const val KEY_GLASS = "glass_level"
    const val KEY_WALLPAPER = "wallpaper_id"
    const val KEY_HIDDEN = "hidden_apps"
    const val KEY_LOCK = "lock_enabled"

    private lateinit var sp: SharedPreferences
    private lateinit var appCtx: Context
    private val listeners = CopyOnWriteArraySet<(String) -> Unit>()
    private val spListener = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
        if (key != null) listeners.forEach { it(key) }
    }

    fun init(ctx: Context) {
        appCtx = ctx.applicationContext
        sp = ctx.getSharedPreferences("liquid_launcher", Context.MODE_PRIVATE)
        sp.registerOnSharedPreferenceChangeListener(spListener)
    }

    fun addListener(l: (String) -> Unit) { listeners.add(l) }
    fun removeListener(l: (String) -> Unit) { listeners.remove(l) }

    /** 4 = 4x4 grid (default), 3 = 3x4 grid. Rows are always 4. */
    var gridCols: Int
        get() = sp.getInt(KEY_GRID, 4)
        set(v) = sp.edit().putInt(KEY_GRID, v.coerceIn(3, 4)).apply()
    /** Icon rows per page: 4 on 16:9 screens, more on taller phones (see DeviceProfile.autoRows). */
    val gridRows: Int get() = DeviceProfile(appCtx, gridCols).rows

    /** 0 = Clear Glass … 1 = Tinted Frosted. */
    var glassLevel: Float
        get() = sp.getFloat(KEY_GLASS, 0.45f)
        set(v) = sp.edit().putFloat(KEY_GLASS, v.coerceIn(0f, 1f)).apply()

    /** 0..3 bundled wallpapers, -1 = custom picture from the gallery. */
    var wallpaperId: Int
        get() = sp.getInt(KEY_WALLPAPER, 0)
        set(v) = sp.edit().putInt(KEY_WALLPAPER, v).apply()

    var alsoSetSystemWallpaper: Boolean
        get() = sp.getBoolean("sys_wallpaper", true)
        set(v) = sp.edit().putBoolean("sys_wallpaper", v).apply()

    var lockScreenEnabled: Boolean
        get() = sp.getBoolean(KEY_LOCK, true)
        set(v) = sp.edit().putBoolean(KEY_LOCK, v).apply()

    var blockSystemShade: Boolean
        get() = sp.getBoolean("block_shade", true)
        set(v) = sp.edit().putBoolean("block_shade", v).apply()

    var hapticsEnabled: Boolean
        get() = sp.getBoolean("haptics", true)
        set(v) = sp.edit().putBoolean("haptics", v).apply()

    /** Appearance: Dark dims the wallpaper; Automatic switches to dark between 19:00 and 07:00. */
    var darkMode: Boolean
        get() = sp.getBoolean("dark_mode", false)
        set(v) = sp.edit().putBoolean("dark_mode", v).apply()
    var autoAppearance: Boolean
        get() = sp.getBoolean("auto_appearance", false)
        set(v) = sp.edit().putBoolean("auto_appearance", v).apply()
    fun isDarkNow(): Boolean {
        if (!autoAppearance) return darkMode
        val h = java.util.Calendar.getInstance().get(java.util.Calendar.HOUR_OF_DAY)
        return h >= 19 || h < 7
    }

    /** Dynamic Island fine-tuning (Settings → Dynamic Island): offsets are fractions of the screen width. */
    var islandDx: Float
        get() = sp.getFloat("island_dx", 0f)
        set(v) = sp.edit().putFloat("island_dx", v.coerceIn(-0.1f, 0.1f)).apply()
    var islandDy: Float
        get() = sp.getFloat("island_dy", 0f)
        set(v) = sp.edit().putFloat("island_dy", v.coerceIn(-0.06f, 0.06f)).apply()
    var islandScale: Float
        get() = sp.getFloat("island_scale", 1f)
        set(v) = sp.edit().putFloat("island_scale", v.coerceIn(0.6f, 1.6f)).apply()

    /** Draw the virtual Dynamic Island even on a phone without a camera hole (default off: classic iPhone status bar). */
    var virtualIsland: Boolean
        get() = sp.getBoolean("virtual_island", false)
        set(v) = sp.edit().putBoolean("virtual_island", v).apply()
    /** Home-button iPhones have no home indicator pill; the swipe-up zone still works when it is hidden. */
    var showHomeIndicator: Boolean
        get() = sp.getBoolean("home_indicator", false)
        set(v) = sp.edit().putBoolean("home_indicator", v).apply()

    /** Home-screen icon look (Settings → Appearance → Icon Style): 0 Default, 1 Dark, 2 Clear, 3 Tinted. */
    var iconStyle: Int
        get() = sp.getInt("icon_style", 0)
        set(v) = sp.edit().putInt("icon_style", v.coerceIn(0, 3)).apply()
    var iconTint: Int
        get() = sp.getInt("icon_tint", 0xFF0A84FF.toInt())
        set(v) = sp.edit().putInt("icon_tint", v).apply()

    /** Lock-screen clock (Settings → Lock Screen): weight 0 Thin … 4 Bold, tall or regular proportions, colour. */
    var clockWeight: Int
        get() = sp.getInt("clock_weight", 2)
        set(v) = sp.edit().putInt("clock_weight", v.coerceIn(0, 4)).apply()
    var clockTall: Boolean
        get() = sp.getBoolean("clock_tall", true)
        set(v) = sp.edit().putBoolean("clock_tall", v).apply()
    /** [CLOCK_GLASS] translucent glass, [CLOCK_WALLPAPER] tinted from the wallpaper, otherwise a solid ARGB colour. */
    var clockColor: Int
        get() = sp.getInt("clock_color", CLOCK_GLASS)
        set(v) = sp.edit().putInt("clock_color", v).apply()
    const val CLOCK_GLASS = 0
    const val CLOCK_WALLPAPER = 1

    /** Show music and timers in the Dynamic Island (Settings → Dynamic Island). */
    var liveActivities: Boolean
        get() = sp.getBoolean("live_activities", true)
        set(v) = sp.edit().putBoolean("live_activities", v).apply()

    /** Controls shown in Control Center, in order, comma separated ids; null = the default set. */
    var controlsEnabled: String?
        get() = sp.getString("cc_controls", null)
        set(v) = sp.edit().putString("cc_controls", v).apply()

    /** Lock-screen clock slides behind the foreground ribbon of the built-in wallpapers. */
    var depthEffect: Boolean
        get() = sp.getBoolean("depth_effect", true)
        set(v) = sp.edit().putBoolean("depth_effect", v).apply()

    var showLabels: Boolean
        get() = sp.getBoolean("labels", true)
        set(v) = sp.edit().putBoolean("labels", v).apply()

    var hiddenApps: Set<String>
        get() = sp.getStringSet(KEY_HIDDEN, emptySet())?.toSet() ?: emptySet()
        set(v) = sp.edit().putStringSet(KEY_HIDDEN, v.toSet()).apply()

    var layoutJson: String?
        get() = sp.getString("layout", null)
        set(v) = sp.edit().putString("layout", v).apply()

    var usageJson: String?
        get() = sp.getString("usage", null)
        set(v) = sp.edit().putString("usage", v).apply()

    var weatherCache: String?
        get() = sp.getString("weather", null)
        set(v) = sp.edit().putString("weather", v).apply()

    // ---------- Digital-detox PIN ----------
    val hasPin: Boolean get() = sp.getString("pin", null) != null
    fun setPin(pin: String?) = sp.edit().putString("pin", pin?.let { hash(it) }).apply()
    fun checkPin(pin: String): Boolean = sp.getString("pin", null) == hash(pin)

    private fun hash(s: String): String {
        val d = MessageDigest.getInstance("SHA-256").digest(("liquid$" + s).toByteArray())
        return d.joinToString("") { "%02x".format(it) }
    }
}
