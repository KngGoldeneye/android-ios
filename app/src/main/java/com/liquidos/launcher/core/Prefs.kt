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
    fun context(): Context? = if (::appCtx.isInitialized) appCtx else null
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

    /** 0..10 bundled wallpapers (4 = Titanium, the iOS 27 default; 5..10 = Slate, Blue, Crimson, Emerald, Gold, Copper), -1 = custom picture from the gallery. */
    var wallpaperId: Int
        get() = sp.getInt(KEY_WALLPAPER, 4)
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

    /** Home-screen icon look (Settings → Appearance → Icon Style): 0 Default, 1 Dark, 2 Clear, 3 Tinted. */
    var iconStyle: Int
        get() = sp.getInt("icon_style", 0)
        set(v) = sp.edit().putInt("icon_style", v.coerceIn(0, 4)).apply()
    var iconTint: Int
        get() = sp.getInt("icon_tint", 0xFF0A84FF.toInt())
        set(v) = sp.edit().putInt("icon_tint", v).apply()

    /** Lock-screen clock (Settings → Lock Screen): weight 0 Thin … 4 Bold, tall or regular proportions, colour. */
    var clockWeight: Int
        get() = sp.getInt("clock_weight", 2)
        set(v) = sp.edit().putInt("clock_weight", v.coerceIn(0, 4)).apply()
    /** A thin bright edge around the glass clock numerals (on by default; off gives clear glass with no bright border). */
    var clockHighlights: Boolean
        get() = sp.getBoolean("clock_highlights", true)
        set(v) = sp.edit().putBoolean("clock_highlights", v).apply()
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

    /** Clock strength from the Font & Color slider: 0.35 (faint) … 1 (full). */
    var clockOpacity: Float
        get() = sp.getFloat("clock_opacity", 1f)
        set(v) = sp.edit().putFloat("clock_opacity", v.coerceIn(0.35f, 1f)).apply()

    /** Lock Screen dims after a few idle seconds (an Always-On look) and wakes with a transition on touch / screen-on. */
    var lockAod: Boolean
        get() = sp.getBoolean("lock_aod", true)
        set(v) = sp.edit().putBoolean("lock_aod", v).apply()
    /** Emergency + Medical ID button on the locked Lock Screen and the passcode pad. */
    var emergencyButton: Boolean
        get() = sp.getBoolean("emergency_btn", true)
        set(v) = sp.edit().putBoolean("emergency_btn", v).apply()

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

    // ---------- Accessibility (Settings → Accessibility → Display & Motion) ----------
    /** Solid system materials instead of the blurred wallpaper behind glass panels. */
    var reduceTransparency: Boolean
        get() = sp.getBoolean("a11y_transparency", false)
        set(v) = sp.edit().putBoolean("a11y_transparency", v).apply()
    /** Springs settle without bounce, parallax is off and transitions are shorter cross-fades. */
    var reduceMotion: Boolean
        get() = sp.getBoolean("a11y_motion", false)
        set(v) = sp.edit().putBoolean("a11y_motion", v).apply()
    /** Game downloads live in the app's folder on the SD card (when one is mounted) instead of phone storage. */
    var gamesOnSd: Boolean
        get() = sp.getBoolean("games_on_sd", false)
        set(v) = sp.edit().putBoolean("games_on_sd", v).apply()

    // Ultra Saver (Control Center tile): Reduce Transparency + Reduce Motion together, see UltraSaver
    var saverActive: Boolean
        get() = sp.getBoolean("saver_active", false)
        set(v) = sp.edit().putBoolean("saver_active", v).apply()
    /** Turn Ultra Saver on by itself at 20% (and off again when charging or above 25%). */
    var saverAuto: Boolean
        get() = sp.getBoolean("saver_auto", true)
        set(v) = sp.edit().putBoolean("saver_auto", v).apply()
    /** Charge (percent) at or below which Ultra Saver turns itself on, and the charge at which it turns itself off again. */
    var saverOnAt: Int
        get() = sp.getInt("saver_on_at", 20)
        set(v) = sp.edit().putInt("saver_on_at", v).apply()
    var saverOffAt: Int
        get() = sp.getInt("saver_off_at", 25)
        set(v) = sp.edit().putInt("saver_off_at", v).apply()
    /** Also turn an automatic Ultra Saver off as soon as the phone is charging. */
    var saverOffOnCharge: Boolean
        get() = sp.getBoolean("saver_off_charge", true)
        set(v) = sp.edit().putBoolean("saver_off_charge", v).apply()
    /** While Ultra Saver is on, also lower the system brightness to 35% and shorten the screen timeout to 15 s (needs Modify System Settings). Your values come back afterwards. */
    var saverDimScreen: Boolean
        get() = sp.getBoolean("saver_dim", true)
        set(v) = sp.edit().putBoolean("saver_dim", v).apply()
    var saverShortTimeout: Boolean
        get() = sp.getBoolean("saver_timeout", true)
        set(v) = sp.edit().putBoolean("saver_timeout", v).apply()
    // what Ultra Saver changed in the system settings (-1 = nothing), so it only puts back what is still its own
    var saverSetBrightness: Int
        get() = sp.getInt("saver_set_b", -1)
        set(v) = sp.edit().putInt("saver_set_b", v).apply()
    var saverPrevBrightness: Int
        get() = sp.getInt("saver_prev_b", 128)
        set(v) = sp.edit().putInt("saver_prev_b", v).apply()
    var saverPrevBrightMode: Int
        get() = sp.getInt("saver_prev_bm", 0)
        set(v) = sp.edit().putInt("saver_prev_bm", v).apply()
    var saverSetTimeout: Int
        get() = sp.getInt("saver_set_t", -1)
        set(v) = sp.edit().putInt("saver_set_t", v).apply()
    var saverPrevTimeout: Int
        get() = sp.getInt("saver_prev_t_ms", 30000)
        set(v) = sp.edit().putInt("saver_prev_t_ms", v).apply()
    /** On the Lock Screen, dim after 4 s instead of 9 s while on battery. */
    var lockDimSooner: Boolean
        get() = sp.getBoolean("lock_dim_sooner", true)
        set(v) = sp.edit().putBoolean("lock_dim_sooner", v).apply()
    var saverByAuto: Boolean
        get() = sp.getBoolean("saver_by_auto", false)
        set(v) = sp.edit().putBoolean("saver_by_auto", v).apply()
    var saverPrevTransparency: Boolean
        get() = sp.getBoolean("saver_prev_t", false)
        set(v) = sp.edit().putBoolean("saver_prev_t", v).apply()
    var saverPrevMotion: Boolean
        get() = sp.getBoolean("saver_prev_m", false)
        set(v) = sp.edit().putBoolean("saver_prev_m", v).apply()
    /** Stronger glass edges, opaque-ish tint and darker secondary text. */
    var increaseContrast: Boolean
        get() = sp.getBoolean("a11y_contrast", false)
        set(v) = sp.edit().putBoolean("a11y_contrast", v).apply()

    // ---------- Sounds ----------
    var lockSound: Boolean
        get() = sp.getBoolean("snd_lock", true)
        set(v) = sp.edit().putBoolean("snd_lock", v).apply()
    /** Use the launcher's own iOS-style keyboard in Spotlight and text prompts instead of Android's. */
    var iosKeyboard: Boolean
        get() = sp.getBoolean("ios_keyboard", true)
        set(v) = sp.edit().putBoolean("ios_keyboard", v).apply()
    /** Taptic tick on every key (iOS: Settings → Sounds & Haptics → Keyboard Feedback → Haptic). */
    var keyHaptics: Boolean
        get() = sp.getBoolean("key_haptics", false)
        set(v) = sp.edit().putBoolean("key_haptics", v).apply()
    /** Word suggestions above the keys, auto-capitalisation and ". " after a double space. */
    var predictiveText: Boolean
        get() = sp.getBoolean("predictive", true)
        set(v) = sp.edit().putBoolean("predictive", v).apply()
    /** iOS 27: a one-tap Paste chip above the keys while the clipboard holds text. */
    var pasteChip: Boolean
        get() = sp.getBoolean("paste_chip", true)
        set(v) = sp.edit().putBoolean("paste_chip", v).apply()
    /** Time Sensitive notifications break through a Focus (iOS default). */
    var focusTimeSensitive: Boolean
        get() = sp.getBoolean("focus_ts", true)
        set(v) = sp.edit().putBoolean("focus_ts", v).apply()
    var keyClicks: Boolean
        get() = sp.getBoolean("snd_keys", true)
        set(v) = sp.edit().putBoolean("snd_keys", v).apply()

    // ---------- Wallpaper behaviour ----------
    /** Wallpaper shifts a few pixels as the phone tilts (off with Reduce Motion). */
    var parallax: Boolean
        get() = sp.getBoolean("parallax", true)
        set(v) = sp.edit().putBoolean("parallax", v).apply()
    /** Extra darkening of the Home Screen / Lock Screen wallpaper, 0..0.6. */
    var homeDim: Float
        get() = sp.getFloat("home_dim", 0f)
        set(v) = sp.edit().putFloat("home_dim", v.coerceIn(0f, 0.6f)).apply()
    var lockDim: Float
        get() = sp.getFloat("lock_dim", 0f)
        set(v) = sp.edit().putFloat("lock_dim", v.coerceIn(0f, 0.6f)).apply()
    /** Blur the Home Screen wallpaper (Settings → Wallpaper → Blur). */
    var homeBlur: Boolean
        get() = sp.getBoolean("home_blur", false)
        set(v) = sp.edit().putBoolean("home_blur", v).apply()

    // ---------- StandBy ----------
    var standBy: Boolean
        get() = sp.getBoolean("standby", true)
        set(v) = sp.edit().putBoolean("standby", v).apply()
    /** StandBy turns red and dim in a dark room (Dark Mode / after 19:00 as the proxy for "dark"). */
    var standByNight: Boolean
        get() = sp.getBoolean("standby_night", true)
        set(v) = sp.edit().putBoolean("standby_night", v).apply()
    /** 0 Digital, 1 Analog, 2 Large numerals with date. */
    var standByStyle: Int
        get() = sp.getInt("standby_style", 0)
        set(v) = sp.edit().putInt("standby_style", v.coerceIn(0, 2)).apply()

    /** Free-form JSON blobs for features with several records (Focus modes, Notes / Reminders widgets, stock symbols). */
    fun getString(key: String, def: String?): String? = sp.getString(key, def)
    fun putString(key: String, v: String?) = sp.edit().putString(key, v).apply()
    fun getInt(key: String, def: Int): Int = sp.getInt(key, def)
    fun putInt(key: String, v: Int) = sp.edit().putInt(key, v).apply()
    fun getBool(key: String, def: Boolean): Boolean = sp.getBoolean(key, def)
    fun putBool(key: String, v: Boolean) = sp.edit().putBoolean(key, v).apply()

    // ---------- Notifications ----------
    /** Home Screen badges: 0 numbers, 1 dots only, 2 off. */
    var badgeStyle: Int
        get() = sp.getInt("badge_style", 0)
        set(v) = sp.edit().putInt("badge_style", v.coerceIn(0, 2)).apply()
    /** Packages whose badges the user switched off (Settings → Notifications → app). */
    var badgeOffApps: Set<String>
        get() = sp.getStringSet("badge_off", emptySet())?.toSet() ?: emptySet()
        set(v) = sp.edit().putStringSet("badge_off", v.toSet()).apply()
    /** Lock Screen grouping: 0 stack per app (default), 1 always show every notification. */
    var notifGrouping: Int
        get() = sp.getInt("notif_group", 0)
        set(v) = sp.edit().putInt("notif_group", v.coerceIn(0, 1)).apply()

    // ---------- Siri Suggestions & Search ----------
    /** Rank suggestions from Android's real app-usage history (needs Usage Access). */
    var usageSuggestions: Boolean
        get() = sp.getBoolean("usage_suggest", true)
        set(v) = sp.edit().putBoolean("usage_suggest", v).apply()
    var suggestInSearch: Boolean
        get() = sp.getBoolean("suggest_search", true)
        set(v) = sp.edit().putBoolean("suggest_search", v).apply()
    var suggestInLibrary: Boolean
        get() = sp.getBoolean("suggest_library", true)
        set(v) = sp.edit().putBoolean("suggest_library", v).apply()
    /** Web suggestions while typing in Spotlight. Sends the typed text to DuckDuckGo, so it can be switched off. */
    var webSuggestions: Boolean
        get() = sp.getBoolean("web_suggest", true)
        set(v) = sp.edit().putBoolean("web_suggest", v).apply()
    var recentSearches: List<String>
        get() = (sp.getString("recent_searches", null) ?: "").split('\n').filter { it.isNotBlank() }
        set(v) = sp.edit().putString("recent_searches", v.take(8).joinToString("\n")).apply()

    // ---------- Emergency ----------
    /** Show Medical ID on the passcode screen's Emergency page. */
    var medicalIdWhenLocked: Boolean
        get() = sp.getBoolean("medical_locked", true)
        set(v) = sp.edit().putBoolean("medical_locked", v).apply()
    var sosCountdownSound: Boolean
        get() = sp.getBoolean("sos_sound", true)
        set(v) = sp.edit().putBoolean("sos_sound", v).apply()
    /** Hold Volume Up + Volume Down for 2 seconds on the Home Screen to open Emergency SOS. */
    var sosHoldVolume: Boolean
        get() = sp.getBoolean("sos_hold", true)
        set(v) = sp.edit().putBoolean("sos_hold", v).apply()
    /** Overrides the number the Emergency screens suggest; empty = derived from the region. */
    var emergencyNumber: String
        get() = sp.getString("sos_number", "") ?: ""
        set(v) = sp.edit().putString("sos_number", v.filter { it.isDigit() || it == '+' }.take(8)).apply()

    // ---------- Digital-detox PIN ----------
    val hasPin: Boolean get() = sp.getString("pin", null) != null
    fun setPin(pin: String?) = sp.edit().putString("pin", pin?.let { hash(it) }).apply()
    fun checkPin(pin: String): Boolean = sp.getString("pin", null) == hash(pin)

    private fun hash(s: String): String {
        val d = MessageDigest.getInstance("SHA-256").digest(("liquid$" + s).toByteArray())
        return d.joinToString("") { "%02x".format(it) }
    }
}
