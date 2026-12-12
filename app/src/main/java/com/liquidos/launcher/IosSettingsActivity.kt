package com.liquidos.launcher

import android.Manifest
import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import com.liquidos.launcher.core.AppRepository
import com.liquidos.launcher.core.GlassEngine
import com.liquidos.launcher.core.IconStyle
import com.liquidos.launcher.core.IosIconPackManager
import com.liquidos.launcher.core.LauncherNotificationService
import com.liquidos.launcher.core.Prefs
import com.liquidos.launcher.core.WallpaperFactory
import com.liquidos.launcher.ui.Fonts
import com.liquidos.launcher.ui.GlassClockView
import com.liquidos.launcher.ui.Glyphs
import com.liquidos.launcher.ui.Haptics
import com.liquidos.launcher.ui.IosSlider
import com.liquidos.launcher.ui.IosSwitch
import com.liquidos.launcher.ui.LiquidGlassView
import com.liquidos.launcher.ui.PinPadView
import com.liquidos.launcher.ui.WallpaperView
import com.liquidos.launcher.ui.dp
import com.liquidos.launcher.ui.dpi
import com.liquidos.launcher.ui.tracked
import java.util.Locale

/**
 * The launcher's own iOS "Settings" app: wallpaper, Liquid Glass translucency, grid size,
 * lock screen, PIN-protected Digital-Detox app hider, permissions and quick links into Android.
 */
class IosSettingsActivity : Activity() {

    private object GrpTag
    private object HdrTag
    private object SepTag

    private lateinit var pages: FrameLayout
    private lateinit var titleView: TextView
    private lateinit var backView: TextView
    private val stack = ArrayList<Pair<String, View>>()
    internal val main = Handler(Looper.getMainLooper())
    internal val io = com.liquidos.launcher.core.Background.serial()
    private var pinUnlocked = false
    private var islandView: View? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_FULLSCREEN)
        setContentView(R.layout.activity_settings)
        immersive()
        val settingsRoot = findViewById<FrameLayout>(R.id.settings_root)
        settingsRoot.setOnApplyWindowInsetsListener { _, insets ->
            val r = insets.displayCutout?.boundingRects?.firstOrNull { it.top <= 1 }?.let { android.graphics.RectF(it) }
            if (r != com.liquidos.launcher.ui.Island.cutout) { com.liquidos.launcher.ui.Island.cutout = r; layoutTop() }
            insets
        }
        pages = findViewById(R.id.settings_pages)
        titleView = findViewById(R.id.settings_title)
        backView = findViewById(R.id.settings_back)
        backView.setOnClickListener { pop() }
        setupHomeSwipe()
        islandView = com.liquidos.launcher.ui.IslandView(this)
        settingsRoot.addView(islandView, FrameLayout.LayoutParams(-1, dpi(60f)))
        layoutTop()
        push("Settings", buildMain(), animate = false)
        if (intent.getStringExtra("page") == "screentime") push("Screen Time", buildScreenTime(), animate = false)
    }

    /** Status bar + nav bar sized from the device profile so the clock/indicators flank the island on any phone. */
    private fun layoutTop() {
        val sb = com.liquidos.launcher.core.DeviceProfile(this, Prefs.gridCols).statusBarH
        val navH = dpi(44f)
        findViewById<View>(R.id.settings_status).layoutParams.height = sb
        findViewById<View>(R.id.settings_top).layoutParams.height = sb + navH
        (pages.layoutParams as FrameLayout.LayoutParams).topMargin = sb + navH
        islandView?.let { (it.layoutParams as? FrameLayout.LayoutParams)?.height = sb; it.requestLayout() }
        findViewById<View>(R.id.settings_top).requestLayout(); pages.requestLayout()
    }

    override fun onResume() {
        super.onResume(); immersive(); refreshTop()
        if (stack.size == 1) { pages.removeAllViews(); stack.clear(); push("Settings", buildMain(), animate = false) }   // refresh On/Off states after a system screen
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) { super.onWindowFocusChanged(hasFocus); if (hasFocus) immersive() }

    @Suppress("DEPRECATION")
    internal fun immersive() {
        window.decorView.systemUiVisibility = (View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY or View.SYSTEM_UI_FLAG_FULLSCREEN
            or View.SYSTEM_UI_FLAG_HIDE_NAVIGATION or View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
            or View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION or View.SYSTEM_UI_FLAG_LAYOUT_STABLE)
    }

    /** Swipe up from the home indicator returns to the home screen, like iOS. */
    @Suppress("ClickableViewAccessibility")
    private fun setupHomeSwipe() {
        var startY = 0f
        findViewById<View>(R.id.settings_indicator).setOnTouchListener { _, e ->
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> startY = e.rawY
                MotionEvent.ACTION_UP -> if (startY - e.rawY > dp(30f)) goHome()
            }
            true
        }
    }

    private fun goHome() {
        startActivity(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        overridePendingTransition(android.R.anim.fade_in, android.R.anim.fade_out)
        finish()
    }

    @Deprecated("iOS navigation semantics")
    override fun onBackPressed() {
        val pin = (window.decorView.findViewById<FrameLayout>(R.id.settings_root)).findViewWithTag<View>("pin")
        if (pin != null) { (pin.parent as ViewGroup).removeView(pin); return }
        if (stack.size > 1) pop() else goHome()
    }

    // ------------------------------------------------------------------ navigation
    internal fun push(title: String, page: View, animate: Boolean = true) {
        val prev = stack.lastOrNull()?.second
        stack.add(title to page)
        pages.addView(page, FrameLayout.LayoutParams(-1, -1))
        if (animate && prev != null) {
            page.translationX = pages.width.toFloat()
            page.animate().translationX(0f).setDuration(280).start()
            prev.animate().translationX(-pages.width * 0.3f).setDuration(280).withEndAction { prev.visibility = View.GONE }.start()
        }
        refreshTop()
    }

    internal fun pop() {
        if (stack.size <= 1) { goHome(); return }
        val (_, page) = stack.removeAt(stack.lastIndex)
        val prev = stack.last().second
        prev.visibility = View.VISIBLE
        prev.animate().translationX(0f).setDuration(260).start()
        page.animate().translationX(pages.width.toFloat()).setDuration(260).withEndAction { pages.removeView(page) }.start()
        refreshTop()
        if (stack.size == 1) { pages.removeView(prev); val m = buildMain(); stack[0] = "Settings" to m; pages.addView(m, 0) }
    }

    /** Rebuilds the visible page in place after an edit, keeping its scroll position. */
    internal fun rebuildTop(build: () -> View) {
        val (title, old) = stack.lastOrNull() ?: return
        val y = (old as? ScrollView)?.scrollY ?: 0
        val nv = build()
        pages.addView(nv, pages.indexOfChild(old).coerceAtLeast(0), FrameLayout.LayoutParams(-1, -1))
        pages.removeView(old)
        stack[stack.lastIndex] = title to nv
        nv.post { (nv as? ScrollView)?.scrollTo(0, y) }
    }

    override fun onPause() { com.liquidos.launcher.core.Tones.stopPreview(); super.onPause() }

    private fun refreshTop() {
        titleView.text = stack.lastOrNull()?.first ?: ""
        backView.text = if (stack.size > 1) stack[stack.size - 2].first else ""
        val chev = Glyphs.G.CHEVRON_LEFT
        backView.setCompoundDrawablesWithIntrinsicBounds(if (stack.size > 1) com.liquidos.launcher.ui.GlyphDrawable(chev, backView.currentTextColor, dp(22f).toInt()) else null, null, null, null)
        backView.compoundDrawablePadding = dp(2f).toInt()
        updateNav((stack.lastOrNull()?.second as? ScrollView)?.scrollY ?: 0)
    }

    /**
     * Large-title behaviour: on pages that show a big title, the nav title fades in once it scrolls away;
     * the hairline under the bar appears as soon as content slides beneath it.
     */
    private fun updateNav(y: Int) {
        val big = stack.lastOrNull()?.second?.tag == true
        titleView.alpha = if (big) ((y - dpi(24f)) / dpi(24f).toFloat()).coerceIn(0f, 1f) else 1f
        findViewById<View>(R.id.settings_sep).alpha = (y / dpi(12f).toFloat()).coerceIn(0f, 1f)
    }

    /** Settings search: hides rows whose title doesn't match (and the section chrome while searching). */
    private fun filterRows(col: LinearLayout, q: String) {
        val s = q.trim().lowercase(Locale.getDefault())
        for (i in 0 until col.childCount) {
            val ch = col.getChildAt(i)
            when (ch.tag) {
                HdrTag -> ch.visibility = if (s.isEmpty()) View.VISIBLE else View.GONE
                GrpTag -> {
                    val g = ch as LinearLayout
                    var any = false
                    for (j in 0 until g.childCount) {
                        val r = g.getChildAt(j); val t = r.tag
                        if (t === SepTag) r.visibility = if (s.isEmpty()) View.VISIBLE else View.GONE
                        else if (t is String) {
                            val on = s.isEmpty() || t.lowercase(Locale.getDefault()).contains(s)
                            r.visibility = if (on) View.VISIBLE else View.GONE
                            if (on) any = true
                        }
                    }
                    ch.visibility = if (any || s.isEmpty()) View.VISIBLE else View.GONE
                }
            }
        }
    }

    private fun addSearchField(col: LinearLayout) {
        val bar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
            background = GradientDrawable().apply { setColor(0x1F767680); cornerRadius = dp(12f) }
            setPadding(dpi(10f), 0, dpi(10f), 0)
        }
        bar.addView(object : View(this) {
            override fun onDraw(c: Canvas) = Glyphs.draw(c, Glyphs.G.SEARCH, width / 2f, height / 2f, height * 0.9f, 0xFF8A8A8E.toInt())
        }, LinearLayout.LayoutParams(dpi(15f), dpi(15f)))
        val input = android.widget.EditText(this).apply {
            background = null; hint = "Search"; setHintTextColor(0xFF8A8A8E.toInt()); setTextColor(0xFF000000.toInt()); textSize = 17f
            isSingleLine = true; setPadding(dpi(8f), 0, 0, 0); typeface = Fonts.regular; tracked()
            imeOptions = android.view.inputmethod.EditorInfo.IME_FLAG_NO_EXTRACT_UI or android.view.inputmethod.EditorInfo.IME_ACTION_DONE
            addTextChangedListener(object : android.text.TextWatcher {
                override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
                override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
                override fun afterTextChanged(s: android.text.Editable?) = filterRows(col, s?.toString().orEmpty())
            })
        }
        bar.addView(input, LinearLayout.LayoutParams(0, -1, 1f))
        bar.addView(com.liquidos.launcher.ui.ClearButtonView(this, input, 0xFF8A8A8E.toInt()), LinearLayout.LayoutParams(dpi(15f), dpi(15f)))
        col.addView(bar, LinearLayout.LayoutParams(-1, dpi(38f)).apply { bottomMargin = dpi(2f) })
    }

    /** iOS account card at the top of Settings (avatar, name, summary); opens Android's accounts screen. */
    private fun LinearLayout.accountCard() {
        section {
            val r = LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; setPadding(dpi(16f), dpi(12f), dpi(16f), dpi(12f))
                setBackgroundResource(android.R.drawable.list_selector_background); setOnClickListener { open(Intent(Settings.ACTION_SYNC_SETTINGS)) }
                tag = Build.MODEL
            }
            r.addView(object : View(context) {
                val p = Paint(Paint.ANTI_ALIAS_FLAG)
                override fun onDraw(c: Canvas) {
                    p.shader = android.graphics.LinearGradient(0f, 0f, 0f, height.toFloat(), 0xFFB6BAC4.toInt(), 0xFF8A8F9C.toInt(), android.graphics.Shader.TileMode.CLAMP)
                    c.drawCircle(width / 2f, height / 2f, width / 2f, p)
                    Glyphs.draw(c, Glyphs.G.PERSON, width / 2f, height / 2f, width * 0.56f, 0xFFFFFFFF.toInt())
                }
            }, LinearLayout.LayoutParams(dpi(56f), dpi(56f)).apply { rightMargin = dpi(14f) })
            val col = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
            col.addView(TextView(context).apply { text = Build.MODEL; textSize = 20f; setTextColor(0xFF000000.toInt()); typeface = Fonts.medium; tracked() })
            col.addView(TextView(context).apply { text = "Account, Backup & Purchases"; textSize = 13f; setTextColor(0xFF6D6D72.toInt()); tracked() })
            r.addView(col, LinearLayout.LayoutParams(0, -2, 1f))
            r.addView(object : View(context) {
                override fun onDraw(c: Canvas) = Glyphs.draw(c, Glyphs.G.CHEVRON_RIGHT, width / 2f, height / 2f, height.toFloat(), 0xFFC4C4C7.toInt())
            }, LinearLayout.LayoutParams(dpi(16f), dpi(16f)))
            addView(r, LinearLayout.LayoutParams(-1, -2))
        }
    }

    // ------------------------------------------------------------------ building blocks
    internal fun scrollPage(largeTitle: String? = null, build: LinearLayout.() -> Unit): View {
        val sv = ScrollView(this)
        sv.isFillViewport = true
        val col = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dpi(16f), dpi(4f), dpi(16f), dpi(60f)) }
        sv.tag = largeTitle != null
        sv.setOnScrollChangeListener { _, _, y, _, _ -> if (stack.lastOrNull()?.second === sv) updateNav(y) }
        if (largeTitle != null) col.addView(TextView(this).apply {
            text = largeTitle; textSize = 34f; typeface = Fonts.bold; setTextColor(0xFF000000.toInt()); setPadding(dpi(4f), dpi(2f), 0, dpi(10f)); tracked()
        })
        col.build()
        sv.addView(col)
        sv.setBackgroundColor(0xFFF2F2F7.toInt())
        return sv
    }

    internal fun LinearLayout.section(header: String? = null, footer: String? = null, rows: LinearLayout.() -> Unit) {
        if (header != null) addView(TextView(context).apply {
            text = header.uppercase(Locale.getDefault()); textSize = 12f; setTextColor(0xFF6D6D72.toInt()); setPadding(dpi(18f), dpi(18f), 0, dpi(6f)); tag = HdrTag; tracked()
        })
        val group = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            background = GradientDrawable().apply { setColor(0xFFFFFFFF.toInt()); cornerRadius = dp(22f) }
            clipToOutline = true
            tag = GrpTag
        }
        group.rows()
        // separators between rows
        val n = group.childCount
        for (i in n - 1 downTo 1) group.addView(View(context).apply {
            setBackgroundColor(0xFFC6C6C8.toInt()); tag = SepTag
            layoutParams = LinearLayout.LayoutParams(-1, maxOf(1, dpi(0.4f))).apply { leftMargin = dpi(62f) }
        }, i)
        addView(group, LinearLayout.LayoutParams(-1, -2).apply { topMargin = if (header == null) dpi(20f) else 0 })
        if (footer != null) addView(TextView(context).apply {
            text = footer; textSize = 12f; setTextColor(0xFF6D6D72.toInt()); setPadding(dpi(18f), dpi(6f), dpi(18f), 0); tag = HdrTag; tracked()
        })
    }

    private fun lighten(c: Int): Int {
        fun f(v: Int) = (v + (255 - v) * 0.22f).toInt()
        return android.graphics.Color.rgb(f(android.graphics.Color.red(c)), f(android.graphics.Color.green(c)), f(android.graphics.Color.blue(c)))
    }

    private fun iconView(glyph: Glyphs.G?, color: Int, bitmap: Bitmap? = null): View = object : View(this) {
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        override fun onDraw(c: Canvas) {
            if (bitmap != null) { c.drawBitmap(bitmap, null, android.graphics.RectF(0f, 0f, width.toFloat(), height.toFloat()), p); return }
            p.color = color
            p.shader = android.graphics.LinearGradient(0f, 0f, 0f, height.toFloat(), lighten(color), color, android.graphics.Shader.TileMode.CLAMP)
            val path = IosIconPackManager.squircle(width.toFloat())
            c.drawPath(path, p)
            p.shader = null
            glyph?.let { Glyphs.draw(c, it, width / 2f, height / 2f, width * 0.66f, 0xFFFFFFFF.toInt()) }
        }
    }

    internal fun LinearLayout.row(title: String, glyph: Glyphs.G? = null, color: Int = 0xFF8E8E93.toInt(), value: String? = null,
                                 chevron: Boolean = true, titleColor: Int = 0xFF000000.toInt(), bitmap: Bitmap? = null,
                                 accessory: View? = null, onClick: (() -> Unit)? = null): TextView {
        val r = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
            minimumHeight = dpi(54f); setPadding(dpi(16f), dpi(6f), dpi(16f), dpi(6f))
            if (onClick != null) { setBackgroundResource(android.R.drawable.list_selector_background); setOnClickListener { onClick() } }
            tag = title
        }
        if (glyph != null || bitmap != null) r.addView(iconView(glyph, color, bitmap), LinearLayout.LayoutParams(dpi(32f), dpi(32f)).apply { rightMargin = dpi(14f) })
        val t = TextView(context).apply { text = title; textSize = 17f; setTextColor(titleColor); maxLines = 2; tracked() }
        r.addView(t, LinearLayout.LayoutParams(0, -2, 1f))
        val v = TextView(context).apply { text = value ?: ""; textSize = 17f; setTextColor(0xFF8A8A8E.toInt()); maxLines = 1; tracked() }
        r.addView(v)
        if (accessory != null) r.addView(accessory)
        else if (chevron && onClick != null) r.addView(object : View(context) {
            override fun onDraw(c: Canvas) = Glyphs.draw(c, Glyphs.G.CHEVRON_RIGHT, width / 2f, height / 2f, height.toFloat(), 0xFFC4C4C7.toInt())
        }, LinearLayout.LayoutParams(dpi(16f), dpi(16f)).apply { leftMargin = dpi(8f) })
        addView(r, LinearLayout.LayoutParams(-1, -2))
        return v
    }

    internal fun LinearLayout.switchRow(title: String, glyph: Glyphs.G?, color: Int, checked: Boolean, onChange: (Boolean) -> Unit) {
        val sw = IosSwitch(context).apply { setCheckedImmediate(checked); this.onChange = onChange }
        row(title, glyph, color, chevron = false, accessory = sw)
    }

    internal fun open(intent: Intent) {
        try { startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
        catch (e: ActivityNotFoundException) { Toast.makeText(this, "Not available on this device", Toast.LENGTH_SHORT).show() }
    }

    private fun granted(p: String) = checkSelfPermission(p) == PackageManager.PERMISSION_GRANTED

    // ------------------------------------------------------------------ pages
    private fun buildMain(): View = scrollPage("Settings") {
        addSearchField(this)
        accountCard()
        section {
            row("Appearance", Glyphs.G.HALF, 0xFF1C1C1E.toInt(), value = if (Prefs.autoAppearance) "Automatic" else if (Prefs.darkMode) "Dark" else "Light",
                onClick = { push("Appearance", buildAppearance()) })
            row("Wallpaper", Glyphs.G.PHOTO, 0xFF30B0C7.toInt(), onClick = { push("Wallpaper", buildWallpaper()) })
            row("Dynamic Island", Glyphs.G.ISLAND, 0xFF1C1C1E.toInt(), onClick = { push("Dynamic Island", buildIsland()) })
            row("Lock Screen Clock", Glyphs.G.LOCK, 0xFF8E8E93.toInt(), onClick = { push("Lock Screen Clock", buildLockClock()) })
            row("Focus", Glyphs.G.MOON, 0xFF5E5CE6.toInt(), value = com.liquidos.launcher.core.FocusManager.active?.name ?: "Off", onClick = { push("Focus", buildFocusList()) })
            row("StandBy", Glyphs.G.ISLAND, 0xFFFF9F0A.toInt(), value = if (Prefs.standBy) "On" else "Off", onClick = { push("StandBy", buildStandBy()) })
            row("Screen Time", Glyphs.G.TIMER, 0xFF5E5CE6.toInt(), onClick = { push("Screen Time", buildScreenTime()) })
            row("Liquid Glass", Glyphs.G.DROP, 0xFF5AC8FA.toInt(), value = glassName(Prefs.glassLevel), onClick = { push("Liquid Glass", buildGlass()) })
            row("Home Screen & App Library", Glyphs.G.GRID, 0xFF5E5CE6.toInt(), value = if (Prefs.gridCols == 4) "4×4" else "3×4",
                onClick = { push("Home Screen", buildHome()) })
        }
        section {
            row("Notifications", Glyphs.G.BELL, 0xFFFF3B30.toInt(), onClick = { push("Notifications", buildNotifications()) })
            row("Siri & Search", Glyphs.G.SEARCH, 0xFF8E8E93.toInt(), onClick = { push("Siri & Search", buildSiriSearch()) })
            row("Passcode", Glyphs.G.KEY, 0xFFFF3B30.toInt(), value = if (com.liquidos.launcher.core.Passcodes.lock.has) "On" else "Off", onClick = { push("Passcode", buildLockPasscode()) })
            row("Emergency SOS", Glyphs.G.INFO, 0xFFFF3B30.toInt(), onClick = { push("Emergency SOS", buildEmergencySos()) })
            row("Medical ID", Glyphs.G.HEART, 0xFFFF3B30.toInt(), onClick = { push("Medical ID", buildMedicalId()) })
        }
        section {
            switchRow("iOS Lock Screen", Glyphs.G.LOCK, 0xFF8E8E93.toInt(), Prefs.lockScreenEnabled) { Prefs.lockScreenEnabled = it }
            switchRow("Always-On Lock Screen Dimming", Glyphs.G.MOON, 0xFF1C1C1E.toInt(), Prefs.lockAod) { Prefs.lockAod = it }
            switchRow("Block Android Pull-Down Shade", Glyphs.G.HAND, 0xFFFF3B30.toInt(), Prefs.blockSystemShade) { Prefs.blockSystemShade = it }
            switchRow("Haptics", Glyphs.G.HAND, 0xFFFF2D55.toInt(), Prefs.hapticsEnabled) { Prefs.hapticsEnabled = it }
        }
        section {
            row("Digital Detox · Hidden Apps", Glyphs.G.KEY, 0xFF34C759.toInt(), value = Prefs.hiddenApps.size.takeIf { it > 0 }?.toString(),
                onClick = { requirePin { push("Hidden Apps", buildHidden()) } })
        }
        section("Permissions") {
            switchRow("Notification Access", Glyphs.G.BELL, 0xFFFF3B30.toInt(), LauncherNotificationService.isEnabled(context)) {
                open(Intent("android.settings.ACTION_NOTIFICATION_LISTENER_SETTINGS"))
            }
            row("Modify System Settings", Glyphs.G.SUN, 0xFF007AFF.toInt(), value = if (Settings.System.canWrite(context)) "On" else "Off",
                onClick = { open(Intent(Settings.ACTION_MANAGE_WRITE_SETTINGS, Uri.parse("package:$packageName"))) })
            switchRow("Location (Weather)", Glyphs.G.LOCATION, 0xFF007AFF.toInt(), granted(Manifest.permission.ACCESS_COARSE_LOCATION)) {
                if (granted(Manifest.permission.ACCESS_COARSE_LOCATION)) open(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$packageName")))
                else requestPermissions(arrayOf(Manifest.permission.ACCESS_COARSE_LOCATION), 1)
            }
            row("Contacts (Search)", Glyphs.G.PERSON, 0xFF8E8E93.toInt(), value = if (granted(Manifest.permission.READ_CONTACTS)) "On" else "Off",
                onClick = { requestPermissions(arrayOf(Manifest.permission.READ_CONTACTS), 2) })
            row("Calendars (Widgets)", Glyphs.G.CALENDAR, 0xFFFF3B30.toInt(), value = if (granted(Manifest.permission.READ_CALENDAR)) "On" else "Off",
                onClick = { requestPermissions(arrayOf(Manifest.permission.READ_CALENDAR), 3) })
        }
        section("Device") {
            val sm = com.liquidos.launcher.core.SystemStateMonitor
            row("Wi-Fi", Glyphs.G.WIFI, 0xFF007AFF.toInt(), value = if (sm.wifiEnabled && !sm.airplaneOn) "On" else "Off", onClick = { push("Wi-Fi", buildWifi()) })
            row("Bluetooth", Glyphs.G.BLUETOOTH, 0xFF007AFF.toInt(), value = if (sm.bluetoothOn) "On" else "Off", onClick = { push("Bluetooth", buildBluetooth()) })
            row("Mobile Data", Glyphs.G.CELLULAR, 0xFF34C759.toInt(), value = if (sm.mobileDataOn && !sm.airplaneOn) "On" else "Off", onClick = { push("Mobile Data", buildMobile()) })
            row("Personal Hotspot", Glyphs.G.HOTSPOT, 0xFF34C759.toInt(), onClick = { open(Intent("android.settings.TETHER_SETTINGS")) })
            row("VPN", Glyphs.G.VPN, 0xFF007AFF.toInt(), onClick = { open(Intent(Settings.ACTION_VPN_SETTINGS)) })
            row("NFC", Glyphs.G.NFC, 0xFF8E8E93.toInt(), onClick = { open(Intent(Settings.ACTION_NFC_SETTINGS)) })
            row("Display & Brightness", Glyphs.G.DISPLAY, 0xFF007AFF.toInt(), onClick = { push("Display & Brightness", buildDisplay()) })
            row("Sounds & Haptics", Glyphs.G.HAPTICS, 0xFFFF2D55.toInt(), onClick = { push("Sounds & Haptics", buildSounds()) })
            row("Battery", Glyphs.G.BATTERY, 0xFF34C759.toInt(), value = "${sm.batteryLevel}%", onClick = { push("Battery", buildBattery()) })
            row("Accessibility", Glyphs.G.ACCESSIBILITY, 0xFF007AFF.toInt(), onClick = { push("Accessibility", buildAccessibility()) })
            row("Privacy & Security", Glyphs.G.PRIVACY, 0xFF007AFF.toInt(), onClick = { open(Intent(Settings.ACTION_PRIVACY_SETTINGS)) })
            row("Storage", Glyphs.G.STORAGE, 0xFF8E8E93.toInt(), onClick = { open(Intent(Settings.ACTION_INTERNAL_STORAGE_SETTINGS)) })
            row("Apps", Glyphs.G.GRID, 0xFF5E5CE6.toInt(), onClick = { open(Intent(Settings.ACTION_MANAGE_APPLICATIONS_SETTINGS)) })
            row("Default Home App", Glyphs.G.CHECK, 0xFF8E8E93.toInt(), onClick = { open(Intent(Settings.ACTION_HOME_SETTINGS)) })
            row("All Android Settings", Glyphs.G.GEAR, 0xFF8E8E93.toInt(), onClick = { open(Intent(Settings.ACTION_SETTINGS)) })
        }
        section("About", "Liquid Home ${versionName()} · Android ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})") {
            row("Model", Glyphs.G.INFO, 0xFF8E8E93.toInt(), value = Build.MODEL, chevron = false)
            row("Screen", value = "${GlassEngine.screenW}×${GlassEngine.screenH}", chevron = false)
        }
    }

    private fun versionName() = try { packageManager.getPackageInfo(packageName, 0).versionName } catch (_: Exception) { "" }

    /** Light / Dark phone previews, Automatic switch and the Liquid Glass row, like iOS Settings → Appearance. */
    internal fun checkAccessory(selected: () -> Boolean): View = object : View(this) {
        init { minimumWidth = dpi(22f); minimumHeight = dpi(22f) }
        override fun onDraw(c: Canvas) { if (selected()) Glyphs.draw(c, Glyphs.G.CHECK, width / 2f, height / 2f, height * 0.8f, 0xFF007AFF.toInt()) }
    }

    /** A row of round colour swatches; the one equal to [current] gets a ring. [onPick] gets the colour. */
    internal fun swatchRow(colors: IntArray, current: () -> Int, onPick: (Int) -> Unit): View {
        val wrap = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER; setPadding(dpi(10f), dpi(14f), dpi(10f), dpi(14f)) }
        val views = ArrayList<View>()
        for (col in colors) {
            val v = object : View(this) {
                val p = Paint(Paint.ANTI_ALIAS_FLAG)
                override fun onDraw(c: Canvas) {
                    val r = width / 2f
                    p.style = Paint.Style.FILL; p.color = col; c.drawCircle(r, r, r * 0.68f, p)
                    if (current() == col) { p.style = Paint.Style.STROKE; p.strokeWidth = dp(2f); p.color = 0xFF8E8E93.toInt(); c.drawCircle(r, r, r - dp(1.5f), p) }
                }
            }
            v.setOnClickListener { Haptics.tick(it); onPick(col); views.forEach { x -> x.invalidate() } }
            views.add(v)
            wrap.addView(v, LinearLayout.LayoutParams(0, dpi(34f), 1f))
        }
        return wrap
    }

    private fun buildIconStyle(): View = scrollPage {
        val previews = ArrayList<ImageView>()
        val ticks = ArrayList<View>()
        fun render(i: Int) {
            io.execute {
                val b = IosIconPackManager.makeResIcon(this@IosSettingsActivity, R.drawable.ic_ios_photos, 160, i, Prefs.iconTint)
                main.post { previews[i].setImageBitmap(b) }
            }
        }
        section(footer = "Dark dims the artwork, Clear makes it frosted and translucent, Tinted turns every icon into one colour. Colours of third-party icons are approximated.") {
            val wrap = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER; setPadding(dpi(8f), dpi(18f), dpi(8f), dpi(12f)) }
            IconStyle.names.forEachIndexed { i, name ->
                val col = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER_HORIZONTAL }
                val iv = ImageView(context).apply { scaleType = ImageView.ScaleType.FIT_CENTER; setBackgroundColor(0) }
                previews.add(iv); render(i)
                col.addView(iv, LinearLayout.LayoutParams(dpi(58f), dpi(58f)))
                col.addView(TextView(context).apply { text = name; textSize = 13f; setTextColor(0xFF000000.toInt()); setPadding(0, dpi(8f), 0, dpi(8f)) })
                val tick = object : View(context) {
                    val p = Paint(Paint.ANTI_ALIAS_FLAG)
                    override fun onDraw(c: Canvas) {
                        val r = width / 2f - 1f
                        if (Prefs.iconStyle == i) { p.style = Paint.Style.FILL; p.color = 0xFF007AFF.toInt(); c.drawCircle(width / 2f, height / 2f, r, p)
                            Glyphs.draw(c, Glyphs.G.CHECK, width / 2f, height / 2f, width * 0.6f, 0xFFFFFFFF.toInt()) }
                        else { p.style = Paint.Style.STROKE; p.strokeWidth = dp(1.5f); p.color = 0xFFC7C7CC.toInt(); c.drawCircle(width / 2f, height / 2f, r - 1f, p) }
                    }
                }
                ticks.add(tick)
                col.addView(tick, LinearLayout.LayoutParams(dpi(22f), dpi(22f)))
                col.setOnClickListener { Haptics.tick(it); Prefs.iconStyle = i; ticks.forEach { v -> v.invalidate() } }
                wrap.addView(col, LinearLayout.LayoutParams(0, -2, 1f))
            }
            addView(wrap)
        }
        section("Tint Colour", "Used by the Tinted style. Picking a colour switches to it.") {
            addView(swatchRow(IconStyle.tints, { Prefs.iconTint }) { Prefs.iconTint = it; Prefs.iconStyle = IconStyle.TINTED; ticks.forEach { v -> v.invalidate() }; render(IconStyle.TINTED) })
        }
    }

    private fun buildLockClock(): View = scrollPage {
        val preview = FrameLayout(context).apply {
            background = GradientDrawable().apply { cornerRadius = dp(22f); setColor(0xFF222222.toInt()) }
            clipToOutline = true
        }
        val bg = ImageView(context).apply { scaleType = ImageView.ScaleType.CENTER_CROP }
        io.execute { val b = WallpaperFactory.render(Prefs.wallpaperId.coerceAtLeast(0), 240, 240); main.post { bg.setImageBitmap(b) } }
        preview.addView(bg, FrameLayout.LayoutParams(-1, -1))
        val clock = GlassClockView(context)
        val pw = resources.displayMetrics.widthPixels - dpi(32f)
        preview.addView(clock, FrameLayout.LayoutParams(-1, clock.desiredHeight(pw)).apply { topMargin = dpi(10f) })
        addView(preview, LinearLayout.LayoutParams(-1, clock.desiredHeight(pw) + dpi(28f)).apply { topMargin = dpi(8f) })

        val weights = listOf("Thin", "Light", "Regular", "Medium", "Bold")
        val all = ArrayList<View>()
        section("Weight") {
            weights.forEachIndexed { i, n -> row(n, accessory = checkAccessory { Prefs.clockWeight == i }.also { all.add(it) }, chevron = false, onClick = { Prefs.clockWeight = i; all.forEach { v -> v.invalidate() } }) }
        }
        section("Shape", "Depth effect: on the built-in wallpapers the clock passes behind the glass ribbon.") {
            switchRow("Tall Numerals", null, 0, Prefs.clockTall) { Prefs.clockTall = it }
            switchRow("Depth Effect", null, 0, Prefs.depthEffect) { Prefs.depthEffect = it }
        }
        section("Highlights", "Adds thin bright edges, a sheen and a soft highlight to the glass numerals. Off by default.") {
            switchRow("Glass Highlights", null, 0, Prefs.clockHighlights) { Prefs.clockHighlights = it }
        }
        section("Colour", "Glass is translucent white. Wallpaper tints the clock from the dominant colour of your wallpaper.") {
            row("Glass", accessory = checkAccessory { Prefs.clockColor == Prefs.CLOCK_GLASS }.also { all.add(it) }, chevron = false, onClick = { Prefs.clockColor = Prefs.CLOCK_GLASS; all.forEach { v -> v.invalidate() } })
            row("Wallpaper", accessory = checkAccessory { Prefs.clockColor == Prefs.CLOCK_WALLPAPER }.also { all.add(it) }, chevron = false, onClick = { Prefs.clockColor = Prefs.CLOCK_WALLPAPER; all.forEach { v -> v.invalidate() } })
            addView(swatchRow(intArrayOf(0xFFFFFFFF.toInt(), 0xFFFFD60A.toInt(), 0xFFFF9F0A.toInt(), 0xFFFF375F.toInt(), 0xFFBF5AF2.toInt(), 0xFF64D2FF.toInt(), 0xFF30D158.toInt()),
                { Prefs.clockColor }) { Prefs.clockColor = it; all.forEach { v -> v.invalidate() } })
        }
    }

    private fun buildAppearance(): View = scrollPage {
        section {
            val wrap = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER; setPadding(dpi(12f), dpi(18f), dpi(12f), dpi(14f)) }
            val checks = ArrayList<View>()
            fun option(label: String, dark: Boolean) {
                val col = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER_HORIZONTAL }
                val w = dpi(84f); val h = (w * 2.05f).toInt()
                val thumb = ImageView(context).apply {
                    scaleType = ImageView.ScaleType.CENTER_CROP
                    background = GradientDrawable().apply { cornerRadius = dp(16f); setColor(0xFF222222.toInt()) }
                    clipToOutline = true
                    setColorFilter(if (dark) 0x66000000 else 0x00000000, android.graphics.PorterDuff.Mode.SRC_ATOP)
                }
                io.execute { val b = WallpaperFactory.render(Prefs.wallpaperId.coerceAtLeast(0), 120, 250); main.post { thumb.setImageBitmap(b) } }
                col.addView(thumb, LinearLayout.LayoutParams(w, h))
                col.addView(TextView(context).apply { text = label; textSize = 14f; setTextColor(0xFF000000.toInt()); setPadding(0, dpi(10f), 0, dpi(8f)) })
                val tick = object : View(context) {
                    val p = Paint(Paint.ANTI_ALIAS_FLAG)
                    override fun onDraw(c: Canvas) {
                        val sel = !Prefs.autoAppearance && Prefs.darkMode == dark
                        val r = width / 2f - 1f
                        if (sel) { p.style = Paint.Style.FILL; p.color = 0xFF007AFF.toInt(); c.drawCircle(width / 2f, height / 2f, r, p)
                            Glyphs.draw(c, Glyphs.G.CHECK, width / 2f, height / 2f, width * 0.6f, 0xFFFFFFFF.toInt()) }
                        else { p.style = Paint.Style.STROKE; p.strokeWidth = dp(1.5f); p.color = 0xFFC7C7CC.toInt(); c.drawCircle(width / 2f, height / 2f, r - 1f, p) }
                    }
                }
                checks.add(tick)
                col.addView(tick, LinearLayout.LayoutParams(dpi(22f), dpi(22f)))
                col.setOnClickListener { Prefs.autoAppearance = false; Prefs.darkMode = dark; Haptics.tick(it); checks.forEach { v -> v.invalidate() } }
                wrap.addView(col, LinearLayout.LayoutParams(0, -2, 1f))
            }
            option("Light", false); option("Dark", true)
            addView(wrap)
            switchRow("Automatic", null, 0, Prefs.autoAppearance) { Prefs.autoAppearance = it; checks.forEach { v -> v.invalidate() } }
        }
        section(footer = "Default, Dark, Clear or a single tint colour for every app icon.") {
            row("Icon Style", value = IconStyle.names[Prefs.iconStyle], onClick = { push("Icon Style", buildIconStyle()) })
        }
        section(footer = "Apple's SF Pro can't be bundled, so Inter is used. Pick your own SF Pro .ttf (variable or regular) to use it everywhere; restart the launcher afterwards.") {
            row("Font", Glyphs.G.PENCIL, 0xFF8E8E93.toInt(), value = if (com.liquidos.launcher.ui.Fonts.customFile(context).exists()) "Custom" else "Inter",
                onClick = { push("Font", buildFont()) })
        }
        section(footer = "Dark dims the wallpaper and Home Screen. Automatic switches to Dark between 7 PM and 7 AM.") {
            row("Liquid Glass", value = glassName(Prefs.glassLevel), onClick = { push("Liquid Glass", buildGlass()) })
        }
    }

    private fun buildFont(): View = scrollPage {
        section(footer = "Choose a font file from your phone (e.g. SF-Pro.ttf). It is copied into the launcher and used for all text after a restart.") {
            row("Choose Font File…", titleColor = 0xFF007AFF.toInt(), chevron = false, onClick = {
                try { startActivityForResult(Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("*/*"), 43) }
                catch (e: ActivityNotFoundException) { Toast.makeText(context, "No file picker available", Toast.LENGTH_SHORT).show() }
            })
            row("Use Inter (default)", titleColor = 0xFFFF3B30.toInt(), chevron = false, onClick = {
                com.liquidos.launcher.ui.Fonts.customFile(context).delete()
                Toast.makeText(context, "Restart the launcher to apply", Toast.LENGTH_LONG).show(); pop()
            })
        }
    }

    private fun buildIsland(): View = scrollPage {
        section(footer = "Music that is playing and countdown timers appear inside the Dynamic Island. Tap it to expand. Content always stays clear of the camera hole.") {
            switchRow("Live Activities", Glyphs.G.ISLAND, 0xFF1C1C1E.toInt(), Prefs.liveActivities) { Prefs.liveActivities = it }
        }
        section(footer = "Nudge or resize the black pill until it sits exactly over your camera hole. Changes show on the Home Screen the next time it opens.") {
            fun slider(title: String, get: () -> Float, set: (Float) -> Unit, lo: Float, hi: Float) {
                val box = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL; setPadding(dpi(16f), dpi(10f), dpi(16f), dpi(10f)) }
                box.addView(TextView(context).apply { text = title; textSize = 15f; setTextColor(0xFF000000.toInt()) })
                box.addView(IosSlider(context).apply { value = ((get() - lo) / (hi - lo)).coerceIn(0f, 1f); onChange = { v -> set(lo + v * (hi - lo)) } })
                addView(box)
            }
            slider("Horizontal", { Prefs.islandDx }, { Prefs.islandDx = it }, -0.1f, 0.1f)
            slider("Vertical", { Prefs.islandDy }, { Prefs.islandDy = it }, -0.06f, 0.06f)
            slider("Size", { Prefs.islandScale }, { Prefs.islandScale = it }, 0.6f, 1.6f)
            row("Reset", Glyphs.G.TRASH, 0xFFFF3B30.toInt(), titleColor = 0xFFFF3B30.toInt(), chevron = false, onClick = {
                Prefs.islandDx = 0f; Prefs.islandDy = 0f; Prefs.islandScale = 1f; pop()
            })
        }
    }

    /** Brightness slider (needs "Modify system settings"), like the preview's Display & Brightness page. */
    /** Wi-Fi / Bluetooth switches use the same calls as Control Center; where Android refuses they open its own screen. */
    private fun buildWifi(): View = scrollPage("Wi-Fi") {
        val sm = com.liquidos.launcher.core.SystemStateMonitor
        section {
            switchRow("Wi-Fi", null, 0, sm.wifiEnabled) { on ->
                try {
                    @Suppress("DEPRECATION") val wm = applicationContext.getSystemService(WIFI_SERVICE) as android.net.wifi.WifiManager
                    @Suppress("DEPRECATION") if (!wm.setWifiEnabled(on)) open(Intent(Settings.ACTION_WIFI_SETTINGS))
                } catch (_: Exception) { open(Intent(Settings.ACTION_WIFI_SETTINGS)) }
                main.postDelayed({ com.liquidos.launcher.core.SystemStateMonitor.notifyChanged() }, 700)
            }
            row("Networks", titleColor = 0xFF007AFF.toInt(), chevron = false, onClick = { open(Intent(Settings.ACTION_WIFI_SETTINGS)) })
        }
    }

    private fun buildBluetooth(): View = scrollPage("Bluetooth") {
        val sm = com.liquidos.launcher.core.SystemStateMonitor
        section {
            switchRow("Bluetooth", null, 0, sm.bluetoothOn) { on ->
                try {
                    @Suppress("DEPRECATION") val bt = android.bluetooth.BluetoothAdapter.getDefaultAdapter()
                    @Suppress("DEPRECATION") if (bt == null) Toast.makeText(context, "Bluetooth not available", Toast.LENGTH_SHORT).show() else if (on) bt.enable() else bt.disable()
                } catch (_: Exception) { open(Intent(Settings.ACTION_BLUETOOTH_SETTINGS)) }
            }
            row("Devices", titleColor = 0xFF007AFF.toInt(), chevron = false, onClick = { open(Intent(Settings.ACTION_BLUETOOTH_SETTINGS)) })
        }
    }

    private fun buildMobile(): View = scrollPage("Mobile Data") {
        val sm = com.liquidos.launcher.core.SystemStateMonitor
        section(footer = "Android doesn't let apps switch these; the buttons open the system screens.") {
            row("Mobile Data", value = if (sm.mobileDataOn && !sm.airplaneOn) "On" else "Off", onClick = { open(Intent(Settings.ACTION_DATA_ROAMING_SETTINGS)) })
            row("Airplane Mode", value = if (sm.airplaneOn) "On" else "Off", onClick = { open(Intent(Settings.ACTION_AIRPLANE_MODE_SETTINGS)) })
        }
    }

    private fun buildDisplay(): View = scrollPage {
        section(footer = if (Settings.System.canWrite(context)) "Adjusts the system brightness." else "Allow \"Modify System Settings\" on the main Settings page to change brightness here.") {
            val cur = try { Settings.System.getInt(contentResolver, Settings.System.SCREEN_BRIGHTNESS) } catch (_: Exception) { 128 }
            val box = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL; setPadding(dpi(16f), dpi(10f), dpi(16f), dpi(10f)) }
            box.addView(TextView(context).apply { text = "Brightness"; textSize = 15f; setTextColor(0xFF000000.toInt()) })
            box.addView(IosSlider(context).apply {
                value = cur / 255f
                onChange = { v ->
                    if (Settings.System.canWrite(context)) {
                        Settings.System.putInt(contentResolver, Settings.System.SCREEN_BRIGHTNESS_MODE, Settings.System.SCREEN_BRIGHTNESS_MODE_MANUAL)
                        Settings.System.putInt(contentResolver, Settings.System.SCREEN_BRIGHTNESS, (v * 255).toInt().coerceIn(3, 255))
                    }
                }
            })
            addView(box)
            row("More Display Settings", titleColor = 0xFF007AFF.toInt(), chevron = false, onClick = { open(Intent(Settings.ACTION_DISPLAY_SETTINGS)) })
        }
    }

    /** Volume slider, Silent Mode and Haptics, like the preview's Sounds & Haptics page. */
    private fun buildSounds(): View = scrollPage {
        val am = getSystemService(AUDIO_SERVICE) as android.media.AudioManager
        section {
            val stream = com.liquidos.launcher.ui.VolumeControl.stream(am)
            val box = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL; setPadding(dpi(16f), dpi(10f), dpi(16f), dpi(10f)) }
            box.addView(TextView(context).apply { text = if (stream == android.media.AudioManager.STREAM_MUSIC) "Media Volume" else "Ringer Volume"; textSize = 15f; setTextColor(0xFF000000.toInt()) })
            box.addView(IosSlider(context).apply {
                value = com.liquidos.launcher.ui.VolumeControl.level(am, stream)
                onChange = { v -> com.liquidos.launcher.ui.VolumeControl.set(am, stream, v) }
            })
            addView(box)
            switchRow("Silent Mode", Glyphs.G.BELL, 0xFFFF2D55.toInt(), am.ringerMode != android.media.AudioManager.RINGER_MODE_NORMAL) { on ->
                try { am.ringerMode = if (on) android.media.AudioManager.RINGER_MODE_VIBRATE else android.media.AudioManager.RINGER_MODE_NORMAL }
                catch (_: SecurityException) { open(Intent(Settings.ACTION_SOUND_SETTINGS)) }
            }
            switchRow("Haptics", Glyphs.G.HAND, 0xFFFF2D55.toInt(), Prefs.hapticsEnabled) { Prefs.hapticsEnabled = it }
            row("Ringtone", Glyphs.G.BELL, 0xFFFF2D55.toInt(), value = com.liquidos.launcher.core.Tones.systemTitle(context, android.media.RingtoneManager.TYPE_RINGTONE),
                onClick = { push("Ringtone", buildTonePicker(TonePage.RINGTONE)) })
            row("Text Tone", Glyphs.G.BELL, 0xFFFF2D55.toInt(), value = com.liquidos.launcher.core.Tones.systemTitle(context, android.media.RingtoneManager.TYPE_NOTIFICATION),
                onClick = { push("Text Tone", buildTonePicker(TonePage.TEXT)) })
            row("Timer", Glyphs.G.TIMER, 0xFFFF9F0A.toInt(), value = com.liquidos.launcher.core.Tones.nameOf(context, com.liquidos.launcher.core.Tones.timerRef),
                onClick = { push("Timer", buildTonePicker(TonePage.TIMER)) })
            switchRow("Lock Sound", Glyphs.G.LOCK, 0xFF8E8E93.toInt(), Prefs.lockSound) { Prefs.lockSound = it; if (it) com.liquidos.launcher.core.Sounds.lock() }
            switchRow("iOS Keyboard", Glyphs.G.HAND, 0xFF8E8E93.toInt(), Prefs.iosKeyboard) { Prefs.iosKeyboard = it }
            switchRow("Keyboard Clicks", Glyphs.G.HAND, 0xFF8E8E93.toInt(), Prefs.keyClicks) { Prefs.keyClicks = it; if (it) com.liquidos.launcher.core.Sounds.keyClick() }
            switchRow("Keyboard Haptics", Glyphs.G.HAPTICS, 0xFFFF2D55.toInt(), Prefs.keyHaptics) { Prefs.keyHaptics = it }
            switchRow("Predictive Text & Auto-Capitalisation", Glyphs.G.PENCIL, 0xFF8E8E93.toInt(), Prefs.predictiveText) { Prefs.predictiveText = it }
            switchRow("Paste Suggestion (iOS 27)", Glyphs.G.SHARE, 0xFF007AFF.toInt(), Prefs.pasteChip) { Prefs.pasteChip = it }
            row("More Sound Settings", titleColor = 0xFF007AFF.toInt(), chevron = false, onClick = { open(Intent(Settings.ACTION_SOUND_SETTINGS)) })
        }
    }

    /** Live battery level, charging and Low Power state (read-only: Android doesn't let apps change it). */
    private fun buildBattery(): View = scrollPage {
        val sm = com.liquidos.launcher.core.SystemStateMonitor
        section(footer = "Shows the real battery. Low Power Mode is controlled by Android.") {
            row("Battery Level", value = "${sm.batteryLevel}%", chevron = false)
            row("Charging", value = if (sm.charging) "Yes" else "No", chevron = false)
            row("Low Power Mode", Glyphs.G.LOW_POWER, 0xFFFFCC00.toInt(), value = if (sm.powerSave) "On" else "Off", chevron = false)
            row("Battery Usage", titleColor = 0xFF007AFF.toInt(), chevron = false, onClick = { open(Intent(Intent.ACTION_POWER_USAGE_SUMMARY)) })
        }
    }

    private fun glassName(v: Float) = when {
        v < 0.2f -> "Clear"
        v < 0.6f -> "Balanced"
        else -> "Tinted"
    }

    private fun buildWallpaper(): View = scrollPage {
        section {
            row("Add Your Own Photo…", Glyphs.G.PHOTO, 0xFFFF9500.toInt(), onClick = {
                try { startActivityForResult(Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("image/*"), 42) }
                catch (e: ActivityNotFoundException) { startActivityForResult(Intent(Intent.ACTION_GET_CONTENT).setType("image/*"), 42) }
            })
            switchRow("Also Set as Android Wallpaper", null, 0, Prefs.alsoSetSystemWallpaper) { Prefs.alsoSetSystemWallpaper = it }
        }
        wallpaperBehaviour(this)
        val grid = LinearLayout(this@IosSettingsActivity).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER }
        val thumbW = (resources.displayMetrics.widthPixels - dpi(28f)) / 4 - dpi(8f)
        val thumbH = (thumbW * GlassEngine.screenH / GlassEngine.screenW.toFloat()).toInt()
        val views = ArrayList<ImageView>()
        WallpaperFactory.specs.forEachIndexed { i, spec ->
            val col = LinearLayout(this@IosSettingsActivity).apply { orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER_HORIZONTAL }
            val iv = ImageView(this@IosSettingsActivity).apply {
                scaleType = ImageView.ScaleType.CENTER_CROP
                background = GradientDrawable().apply {
                    cornerRadius = dp(10f); setColor(0xFFDDDDDD.toInt())
                    if (Prefs.wallpaperId == i) setStroke(dpi(2.5f), 0xFF007AFF.toInt())
                }
                clipToOutline = true
                setPadding(dpi(2f), dpi(2f), dpi(2f), dpi(2f))
                setOnClickListener {
                    Haptics.tick(this); Prefs.wallpaperId = i
                    if (Prefs.alsoSetSystemWallpaper) GlassEngine.applySystemWallpaperAsync()
                    Toast.makeText(context, "${spec.name} applied", Toast.LENGTH_SHORT).show()
                    pop()
                }
            }
            views.add(iv)
            col.addView(iv, LinearLayout.LayoutParams(thumbW, thumbH))
            col.addView(TextView(this@IosSettingsActivity).apply { text = spec.name; textSize = 9f; setTextColor(0xFF3C3C43.toInt()); gravity = Gravity.CENTER })
            grid.addView(col, LinearLayout.LayoutParams(0, -2, 1f))
        }
        addView(grid, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dpi(16f) })
        io.execute {
            val thumbs = WallpaperFactory.specs.indices.map { WallpaperFactory.render(it, thumbW.coerceAtLeast(40), thumbH.coerceAtLeast(70)) }
            main.post { thumbs.forEachIndexed { i, b -> views[i].setImageBitmap(b) } }
        }
    }

    @Deprecated("Activity result API not used (no AndroidX activity dependency)")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == 43 && resultCode == RESULT_OK) data?.data?.let { uri ->
            io.execute {
                val ok = try {
                    contentResolver.openInputStream(uri)?.use { input -> com.liquidos.launcher.ui.Fonts.customFile(this).outputStream().use { input.copyTo(it) } }
                    android.graphics.Typeface.Builder(com.liquidos.launcher.ui.Fonts.customFile(this)).build() != null
                } catch (t: Throwable) { false }
                if (!ok) com.liquidos.launcher.ui.Fonts.customFile(this).delete()
                main.post { Toast.makeText(this, if (ok) "Font added. Restart the launcher to apply." else "That file isn't a usable font", Toast.LENGTH_LONG).show() }
            }
        }
        if (requestCode == 44 && resultCode == RESULT_OK) data?.data?.let { handleContactPicked(it) }
        if (requestCode == 42 && resultCode == RESULT_OK) data?.data?.let { uri ->
            Toast.makeText(this, "Applying wallpaper…", Toast.LENGTH_SHORT).show()
            GlassEngine.importCustom(uri) { ok -> Toast.makeText(this, if (ok) "Wallpaper set" else "Couldn't open that picture", Toast.LENGTH_SHORT).show() }
        }
    }

    private fun buildGlass(): View = scrollPage {
        // live preview: wallpaper + a glass dock sample
        val preview = FrameLayout(this@IosSettingsActivity).apply {
            background = GradientDrawable().apply { cornerRadius = dp(14f); setColor(0xFF000000.toInt()) }
            clipToOutline = true
        }
        preview.addView(WallpaperView(this@IosSettingsActivity), FrameLayout.LayoutParams(-1, -1))
        val sample = LiquidGlassView(this@IosSettingsActivity).apply { cornerRadius = dp(22f) }
        sample.addView(TextView(this@IosSettingsActivity).apply {
            text = "Liquid Glass"; setTextColor(0xFFFFFFFF.toInt()); textSize = 15f; typeface = Fonts.medium; gravity = Gravity.CENTER
        }, FrameLayout.LayoutParams(-1, -1))
        preview.addView(sample, FrameLayout.LayoutParams(-1, dpi(64f), Gravity.CENTER).apply { setMargins(dpi(24f), 0, dpi(24f), 0) })
        addView(preview, LinearLayout.LayoutParams(-1, dpi(170f)).apply { topMargin = dpi(16f) })

        section("Translucency", "Updates the dock, folders, widgets, Control Center and every glass panel instantly.") {
            val box = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL; setPadding(dpi(14f), dpi(10f), dpi(14f), dpi(10f)) }
            val labels = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL }
            labels.addView(TextView(context).apply { text = "Clear Glass"; textSize = 11f; setTextColor(0xFF8A8A8E.toInt()) }, LinearLayout.LayoutParams(0, -2, 1f))
            labels.addView(TextView(context).apply { text = "Tinted Frosted"; textSize = 11f; setTextColor(0xFF8A8A8E.toInt()) })
            box.addView(labels)
            box.addView(IosSlider(context).apply { value = Prefs.glassLevel; onChange = { v -> Prefs.glassLevel = v } })
            addView(box)
        }
    }

    private fun buildHome(): View = scrollPage {
        section("Grid", "4×4 fits more apps; 3×4 uses larger icons that are easier to tap on a 3\" screen.") {
            val seg = LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL; setPadding(dpi(12f), dpi(10f), dpi(12f), dpi(10f))
            }
            val bg = LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                background = GradientDrawable().apply { cornerRadius = dp(8f); setColor(0xFFEEEEEF.toInt()) }
                setPadding(dpi(2f), dpi(2f), dpi(2f), dpi(2f))
            }
            val opts = listOf(4 to "4 × 4", 3 to "3 × 4")
            val tvs = ArrayList<TextView>()
            fun paint() = tvs.forEachIndexed { i, tv ->
                val sel = opts[i].first == Prefs.gridCols
                tv.background = if (sel) GradientDrawable().apply { cornerRadius = dp(7f); setColor(0xFFFFFFFF.toInt()) } else null
                tv.typeface = if (sel) Fonts.medium else Fonts.regular
            }
            opts.forEach { (cols, label) ->
                val tv = TextView(context).apply {
                    text = label; textSize = 13f; gravity = Gravity.CENTER; setTextColor(0xFF000000.toInt()); minHeight = dpi(28f)
                    setOnClickListener { Prefs.gridCols = cols; Haptics.tick(this); paint() }
                }
                tvs.add(tv); bg.addView(tv, LinearLayout.LayoutParams(0, -2, 1f))
            }
            paint()
            seg.addView(bg, LinearLayout.LayoutParams(-1, -2))
            addView(seg)
        }
        section {
            switchRow("Show App Labels", null, 0, Prefs.showLabels) { Prefs.showLabels = it }
        }
    }

    private fun requirePin(then: () -> Unit) {
        if (pinUnlocked) { then(); return }
        val root = findViewById<FrameLayout>(R.id.settings_root)
        val mode = if (Prefs.hasPin) PinPadView.Mode.VERIFY else PinPadView.Mode.SET
        lateinit var pad: PinPadView
        pad = PinPadView(this, mode) { ok -> root.removeView(pad); immersive(); if (ok) { pinUnlocked = true; then() } }
        pad.tag = "pin"
        root.addView(pad, FrameLayout.LayoutParams(-1, -1))
    }

    private fun buildHidden(): View = scrollPage {
        addView(TextView(this@IosSettingsActivity).apply {
            text = "Hidden apps disappear from the Home Screen, App Library and Spotlight. They stay installed. Protected by your passcode."
            textSize = 11f; setTextColor(0xFF6D6D72.toInt()); setPadding(dpi(14f), dpi(14f), dpi(14f), 0)
        })
        val hidden = Prefs.hiddenApps
        section("Apps") {
            AppRepository.apps.values.filter { it.packageName != packageName }.sortedBy { it.label.lowercase(Locale.getDefault()) }.forEach { a ->
                val sw = IosSwitch(context).apply {
                    setCheckedImmediate(a.key in hidden)
                    onChange = { on -> AppRepository.setHidden(a.key, on) }
                }
                row(a.label, bitmap = a.icon, chevron = false, accessory = sw)
            }
        }
        section {
            row("Change Passcode", titleColor = 0xFF007AFF.toInt(), chevron = false, onClick = {
                lateinit var pad: PinPadView
                val root = findViewById<FrameLayout>(R.id.settings_root)
                pad = PinPadView(this@IosSettingsActivity, PinPadView.Mode.SET) { root.removeView(pad); immersive() }
                pad.tag = "pin"; root.addView(pad, FrameLayout.LayoutParams(-1, -1))
            })
            row("Turn Passcode Off", titleColor = 0xFFFF3B30.toInt(), chevron = false, onClick = {
                Prefs.setPin(null); pinUnlocked = false; Toast.makeText(context, "Passcode removed", Toast.LENGTH_SHORT).show(); pop()
            })
        }
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (stack.size == 1) { pages.removeAllViews(); stack.clear(); push("Settings", buildMain(), animate = false) }
    }
}
