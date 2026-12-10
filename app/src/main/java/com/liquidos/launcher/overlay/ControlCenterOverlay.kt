@file:Suppress("DEPRECATION")

package com.liquidos.launcher.overlay

import android.bluetooth.BluetoothAdapter
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.hardware.camera2.CameraManager
import android.media.AudioManager
import android.net.Uri
import android.net.wifi.WifiManager
import android.provider.MediaStore
import android.provider.Settings
import android.animation.ObjectAnimator
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.animation.LinearInterpolator
import android.widget.FrameLayout
import android.widget.TextView
import android.widget.Toast
import androidx.dynamicanimation.animation.FloatPropertyCompat
import androidx.dynamicanimation.animation.SpringAnimation
import androidx.dynamicanimation.animation.SpringForce
import com.liquidos.launcher.core.LiveActivities
import com.liquidos.launcher.core.Prefs
import com.liquidos.launcher.ui.ConnCell
import com.liquidos.launcher.ui.ConnPanelView
import com.liquidos.launcher.ui.ControlGalleryView
import com.liquidos.launcher.ui.HomePagerView
import com.liquidos.launcher.ui.NowPlayingPanelView
import com.liquidos.launcher.ui.SideNavView
import com.liquidos.launcher.ui.RemoveBadgeView
import com.liquidos.launcher.ui.Springs
import com.liquidos.launcher.ui.TimerPanelView
import com.liquidos.launcher.ui.invalidateGlass
import kotlin.math.min
import com.liquidos.launcher.R
import com.liquidos.launcher.core.AppRepository
import com.liquidos.launcher.core.IosIconPackManager
import com.liquidos.launcher.core.LauncherNotificationService
import com.liquidos.launcher.core.SystemStateMonitor
import com.liquidos.launcher.ui.CcButton
import com.liquidos.launcher.ui.ConnectivityModule
import com.liquidos.launcher.ui.Fonts
import com.liquidos.launcher.ui.GlassSlider
import com.liquidos.launcher.ui.Glyphs
import com.liquidos.launcher.ui.Haptics
import com.liquidos.launcher.ui.NowPlayingModule
import com.liquidos.launcher.ui.StatusBarView
import com.liquidos.launcher.ui.WallpaperView

/**
 * iOS 27 Control Center. Every control is wired to the real Android 9 API:
 *  Wi-Fi → WifiManager.setWifiEnabled (allowed for targetSdk 28), Bluetooth → BluetoothAdapter.enable/disable,
 *  Airplane/Cellular → system panels (not toggleable by third-party apps), Brightness → Settings.System +
 *  window brightness, Volume → AudioManager, Flashlight → CameraManager.setTorchMode,
 *  Rotation lock → Settings.System.ACCELEROMETER_ROTATION, Now Playing → MediaSession / media keys.
 *
 * Two pages (swipe sideways): the control grid, and a large Now Playing + Connectivity page. Long-press a
 * module (connectivity, now playing, timer, brightness, volume) and it morphs into a bigger panel. The "+"
 * button edits the grid: remove controls with the "-" badge, bring them back with "Add a Control".
 */
class ControlCenterOverlay(context: Context, host: OverlayHost) : SystemOverlay(context, host), SystemStateMonitor.Listener {

    override val dismissDirection = Dismiss.UP
    override val zLevel = 3

    /** Page 1: blocks its children's touches while editing so tiles can't be pressed. */
    private class Page(ctx: Context) : FrameLayout(ctx) {
        var block = false
        init { clipChildren = false }
        override fun onInterceptTouchEvent(e: MotionEvent) = block
    }

    private class Ctl(val id: String, val title: String, val glyph: Glyphs.G, val sx: Int, val sy: Int, val view: View)

    private val backdrop = WallpaperView(context).apply { blurred = true; dim = 0.28f }
    private val tint = View(context)
    private val pager = HomePagerView(context)
    private val content = Page(context)
    private val page2 = FrameLayout(context).apply { clipChildren = false }
    private val page3 = FrameLayout(context).apply { clipChildren = false }
    private val nav = SideNavView(context)
    private val editLayer = FrameLayout(context).apply { visibility = View.GONE; clipChildren = false }
    private val scrim = View(context).apply { setBackgroundColor(0x80000000.toInt()); alpha = 0f; visibility = View.GONE }
    private val holder = FrameLayout(context).apply { visibility = View.GONE; clipChildren = false }

    private val status = StatusBarView(context)
    private val carrier = TextView(context)
    private val connectivity = ConnectivityModule(context)
    private val nowPlaying = NowPlayingModule(context)
    private val rotation = CcButton(context, Glyphs.G.ROTATION_LOCK, 0xFFFFFFFF.toInt(), 0xFFFF3B30.toInt())
    private val mirror = CcButton(context, Glyphs.G.AIRPLAY)
    private val qr = CcButton(context, Glyphs.G.QR)
    private val silent = CcButton(context, Glyphs.G.BELL, 0xFFFFFFFF.toInt(), 0xFF1C1C1E.toInt())
    private val brightness = GlassSlider(context, Glyphs.G.SUN, 0xFFFFB800.toInt())
    private val volume = GlassSlider(context, Glyphs.G.SPEAKER, 0xFF6E736E.toInt())
    private val flashlight = CcButton(context, Glyphs.G.FLASHLIGHT, 0xFFFFFFFF.toInt(), 0xFF1C1C1E.toInt())
    private val timer = CcButton(context, Glyphs.G.TIMER, 0xFFFF9F0A.toInt(), 0xFFFFFFFF.toInt())
    private val calculator = CcButton(context, Glyphs.G.CALCULATOR)
    private val camera = CcButton(context, Glyphs.G.CAMERA)
    private val dnd = com.liquidos.launcher.ui.FocusTile(context)
    private val darkMode = CcButton(context, Glyphs.G.HALF, 0xFFFFFFFF.toInt(), 0xFF1C1C1E.toInt())
    private val haptics = CcButton(context, Glyphs.G.HAPTICS, 0xFFFFFFFF.toInt(), 0xFF1C1C1E.toInt())
    private val lowPower = CcButton(context, Glyphs.G.LOW_POWER, 0xFFFFD60A.toInt(), 0xFF1C1C1E.toInt())
    private val hotspot = CcButton(context, Glyphs.G.HOTSPOT, 0xFFFFFFFF.toInt(), 0xFF1C1C1E.toInt())
    private val alarm = CcButton(context, Glyphs.G.ALARM, 0xFFFF9F0A.toInt(), 0xFF1C1C1E.toInt())
    private val magnifier = CcButton(context, Glyphs.G.MAGNIFIER)
    private val gear = CcButton(context, Glyphs.G.GEAR)
    private val plus = CcButton(context, Glyphs.G.PLUS)
    private val power = CcButton(context, Glyphs.G.POWER)
    private val doneBtn = pill("Done")
    private val addBtn = pill("Add a Control")
    private val audio = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
    private var askedWriteSettings = false
    private val mediaListener: () -> Unit = { updateMedia() }
    private val liveListener: () -> Unit = { timer.active = LiveActivities.timerActive }

    // page 2 (media), page 3 (connectivity) and the expanded panels (each view is created once and reused)
    private val bigNp = NowPlayingPanelView(context)
    private val cAir = ConnCell(context, Glyphs.G.AIRPLANE, "Airplane Mode", true, 0xFFFF9F0A.toInt())
    private val cWifi = ConnCell(context, Glyphs.G.WIFI, "Wi-Fi", false)
    private val cDrop = ConnCell(context, Glyphs.G.AIRDROP, "AirDrop", false)
    private val cCell = ConnCell(context, Glyphs.G.CELLULAR, "Cellular Data", false, 0xFF30D158.toInt())
    private val cBt = ConnCell(context, Glyphs.G.BLUETOOTH, "Bluetooth", false)
    private val cHot = ConnCell(context, Glyphs.G.HOTSPOT, "Personal Hotspot", true, 0xFF30D158.toInt())
    private val cVpn = ConnCell(context, Glyphs.G.VPN, "VPN", true)
    private val npPanel = NowPlayingPanelView(context)
    private val connPanel = ConnPanelView(context)
    private val timerPanel = TimerPanelView(context)

    private val ctls = ArrayList<Ctl>()
    private val enabled = ArrayList<String>()
    private var editing = false
    private val badges = ArrayList<View>()
    private val jiggles = ArrayList<ObjectAnimator>()

    // grid metrics, set in onSizeChanged
    private var cu = 0; private var cgap = 0; private var cmargin = 0; private var ctop = 0

    // morph panel state
    private var panelOpen = false
    private var panelProgress = 0f
    private var panelSrc: View? = null
    private var panelView: View? = null
    private var s0x = 1f; private var s0y = 1f; private var tx0 = 0f; private var ty0 = 0f
    private val panelSpring = SpringAnimation(this, object : FloatPropertyCompat<ControlCenterOverlay>("panel") {
        override fun getValue(o: ControlCenterOverlay) = o.panelProgress
        override fun setValue(o: ControlCenterOverlay, v: Float) { o.panelProgress = v; o.applyPanel(v) }
    }).apply {
        setMinimumVisibleChange(0.002f)
        setSpring(SpringForce().setStiffness(Springs.MORPH_STIFFNESS).setDampingRatio(Springs.MORPH_DAMPING))
        addEndListener { _, _, value, _ -> if (!panelOpen && value <= 0.01f) finishPanel() }
    }

    private fun pill(text: String) = TextView(context).apply {
        this.text = text; setTextColor(0xFFFFFFFF.toInt()); typeface = Fonts.medium; gravity = Gravity.CENTER; textSize = 14f
        background = GradientDrawable().apply { setColor(0x55FFFFFF); cornerRadius = 1000f }
        visibility = View.GONE
    }

    init {
        addView(backdrop, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
        pager.addView(content); pager.addView(page2); pager.addView(page3)
        addView(tint, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
        addView(pager, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
        addView(nav, LayoutParams(0, 0))
        nav.onSelect = { pager.snapToPage(it) }
        addView(editLayer, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
        addView(scrim, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
        addView(holder, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
        scrim.setOnClickListener { hidePanel() }
        editLayer.setOnTouchListener { _, e -> dragTouch(e) }
        pager.listener = object : HomePagerView.Listener {
            override fun onPageScrolled(position: Float) { nav.pos = position }
            override fun onPageSelected(page: Int) {}
            override fun onOverscrollPastEnd() {}
            override fun shouldBlockIntercept(x: Float, y: Float) = editing
            override fun onEmptyTap() { if (!editing) close() }
            override fun onEmptyLongPress() { if (!editing && !panelOpen) enterEdit() }
        }

        carrier.setTextColor(0xFFFFFFFF.toInt()); carrier.typeface = Fonts.medium
        carrier.textSize = 11f
        listOf(status, carrier, connectivity, nowPlaying, rotation, silent, mirror, qr, brightness, volume, flashlight, timer, calculator, camera, dnd,
            darkMode, haptics, lowPower, hotspot, alarm, magnifier, gear, plus, power).forEach { content.addView(it, LayoutParams(0, 0)) }
        page2.addView(bigNp, LayoutParams(0, 0))
        for ((cellView, idx) in listOf(cAir to 0, cCell to 1, cWifi to 2, cBt to 3, cDrop to 4, cHot to 5, cVpn to 6)) {
            page3.addView(cellView, LayoutParams(0, 0))
            cellView.onTap = { toggleConnectivity(idx) }
            cellView.onLong = { openRadioSettings(idx) }
        }
        listOf(doneBtn, addBtn).forEach { editLayer.addView(it, LayoutParams(0, 0)) }
        listOf(plus, power).forEach { it.circle = true }
        // iOS 26/27 look: round glass buttons; Calculator is red, Camera blue, Rotation Lock turns green when on
        listOf(rotation, silent, mirror, qr, flashlight, timer, calculator, camera, darkMode, haptics, lowPower, hotspot, alarm, magnifier, gear).forEach { it.circle = true; it.glyphScale = 0.46f }
        calculator.baseColor = 0xFFFF3B30.toInt(); camera.baseColor = 0xFF0A84FF.toInt()

        ctls += Ctl("connectivity", "Connectivity", Glyphs.G.WIFI, 2, 2, connectivity)
        ctls += Ctl("nowplaying", "Now Playing", Glyphs.G.PLAY, 2, 2, nowPlaying)
        ctls += Ctl("rotation", "Rotation Lock", Glyphs.G.ROTATION_LOCK, 1, 1, rotation)
        ctls += Ctl("silent", "Silent Mode", Glyphs.G.BELL, 1, 1, silent)
        ctls += Ctl("brightness", "Brightness", Glyphs.G.SUN, 1, 2, brightness)
        ctls += Ctl("volume", "Volume", Glyphs.G.SPEAKER, 1, 2, volume)
        ctls += Ctl("focus", "Focus", Glyphs.G.MOON, 2, 1, dnd)
        ctls += Ctl("flashlight", "Flashlight", Glyphs.G.FLASHLIGHT, 1, 1, flashlight)
        ctls += Ctl("timer", "Timer", Glyphs.G.TIMER, 1, 1, timer)
        ctls += Ctl("calculator", "Calculator", Glyphs.G.CALCULATOR, 1, 1, calculator)
        ctls += Ctl("camera", "Camera", Glyphs.G.CAMERA, 1, 1, camera)
        ctls += Ctl("mirror", "Screen Mirroring", Glyphs.G.AIRPLAY, 1, 1, mirror)
        ctls += Ctl("qr", "Code Scanner", Glyphs.G.QR, 1, 1, qr)
        ctls += Ctl("settings", "Launcher Settings", Glyphs.G.GEAR, 1, 1, gear)
        ctls += Ctl("darkmode", "Dark Mode", Glyphs.G.HALF, 1, 1, darkMode)
        ctls += Ctl("haptics", "Haptics", Glyphs.G.HAPTICS, 1, 1, haptics)
        ctls += Ctl("lowpower", "Low Power Mode", Glyphs.G.LOW_POWER, 1, 1, lowPower)
        ctls += Ctl("hotspot", "Personal Hotspot", Glyphs.G.HOTSPOT, 1, 1, hotspot)
        ctls += Ctl("alarm", "Alarm", Glyphs.G.ALARM, 1, 1, alarm)
        ctls += Ctl("magnifier", "Magnifier", Glyphs.G.MAGNIFIER, 1, 1, magnifier)
        loadEnabled()

        connectivity.onTap = { i -> toggleConnectivity(i) }
        connectivity.onLongPress = { _ -> showConnPanel() }
        connPanel.onTap = { i -> toggleConnectivity(i) }; connPanel.onLong = { i -> openRadioSettings(i) }
        for (v in listOf(bigNp, npPanel)) { v.onPlayPause = { LauncherNotificationService.playPause(context); postDelayed({ updateMedia() }, 250) }
            v.onNext = { LauncherNotificationService.next(context) }; v.onPrev = { LauncherNotificationService.previous(context) }
            v.onVolume = { x -> setVolume(x) }; v.onAirPlay = { host.startIntentSafely(Intent(Settings.ACTION_CAST_SETTINGS)) } }
        brightness.onChange = { v, done -> setBrightness(v, done) }
        volume.onChange = { v, _ -> setVolume(v) }
        brightness.onLongPress = { showSliderPanel(brightness) { v, done -> setBrightness(v, done) } }
        volume.onLongPress = { showSliderPanel(volume) { v, _ -> setVolume(v) } }
        flashlight.setOnClickListener { toggleTorch() }
        rotation.setOnClickListener { toggleRotation() }
        silent.setOnClickListener {
            try {
                audio.ringerMode = if (audio.ringerMode == AudioManager.RINGER_MODE_NORMAL) AudioManager.RINGER_MODE_VIBRATE else AudioManager.RINGER_MODE_NORMAL
            } catch (_: SecurityException) { host.startIntentSafely(Intent(Settings.ACTION_SOUND_SETTINGS)) }
            Haptics.tick(it); SystemStateMonitor.notifyChanged()
        }
        qr.setOnClickListener { openApp(R.drawable.ic_ios_camera, Intent(MediaStore.INTENT_ACTION_STILL_IMAGE_CAMERA)) }
        mirror.setOnClickListener { host.startIntentSafely(Intent(Settings.ACTION_CAST_SETTINGS)) }
        power.setOnClickListener { Haptics.tick(it); host.openOverlay("lock") }
        dnd.setOnClickListener { host.startIntentSafely(Intent("android.settings.ZEN_MODE_SETTINGS")) }
        timer.setOnClickListener { openApp(R.drawable.ic_ios_clock, Intent("android.intent.action.SET_TIMER").putExtra("android.intent.extra.alarm.SKIP_UI", false)) }
        timer.setOnLongClickListener { Haptics.heavy(it); showTimerPanel(); true }
        timerPanel.onStarted = { postDelayed({ hidePanel() }, 350) }
        calculator.setOnClickListener { openApp(R.drawable.ic_ios_calculator, Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_APP_CALCULATOR)) }
        camera.setOnClickListener { openApp(R.drawable.ic_ios_camera, Intent(MediaStore.INTENT_ACTION_STILL_IMAGE_CAMERA)) }
        darkMode.setOnClickListener { Prefs.autoAppearance = false; Prefs.darkMode = !Prefs.isDarkNow(); Haptics.tick(it); refresh() }
        haptics.setOnClickListener { Prefs.hapticsEnabled = !Prefs.hapticsEnabled; if (Prefs.hapticsEnabled) Haptics.tick(it); refresh() }
        hotspot.setOnClickListener { host.startIntentSafely(Intent("android.settings.TETHER_SETTINGS")) }
        alarm.setOnClickListener { host.startIntentSafely(Intent(android.provider.AlarmClock.ACTION_SHOW_ALARMS)) }
        magnifier.setOnClickListener { host.startIntentSafely(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)) }
        lowPower.setOnClickListener { host.startIntentSafely(Intent(Settings.ACTION_BATTERY_SAVER_SETTINGS)) }
        gear.setOnClickListener {
            close()
            host.startIntentSafely(Intent().setComponent(ComponentName(context, "com.liquidos.launcher.IosSettingsActivity")))
        }
        plus.setOnClickListener { Haptics.tick(it); enterEdit() }
        doneBtn.setOnClickListener { Haptics.tick(it); exitEdit() }
        addBtn.setOnClickListener { Haptics.tick(it); showGallery() }
        for (v in listOf<NowPlayingModule>(nowPlaying)) {
            v.onPlayPause = { LauncherNotificationService.playPause(context); postDelayed({ updateMedia() }, 250) }
            v.onNext = { LauncherNotificationService.next(context) }
            v.onPrev = { LauncherNotificationService.previous(context) }
            v.onLongPress = { showNpPanel() }
            v.onOpen = {
                if (!LauncherNotificationService.isEnabled(context)) {
                    Toast.makeText(context, "Allow Notification access to show Now Playing", Toast.LENGTH_LONG).show()
                    host.startIntentSafely(Intent("android.settings.ACTION_NOTIFICATION_LISTENER_SETTINGS"))
                }
            }
        }
    }

    // ------------------------------------------------------------------ layout
    private fun loadEnabled() {
        enabled.clear()
        val saved = Prefs.controlsEnabled?.split(",")?.filter { id -> ctls.any { it.id == id } }
        if (saved != null) enabled.addAll(saved)
        else enabled.addAll(listOf("connectivity", "nowplaying", "rotation", "mirror", "brightness", "volume", "focus", "flashlight", "timer",
            "calculator", "camera"))
    }

    private fun saveEnabled() { Prefs.controlsEnabled = enabled.joinToString(",") }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        // every metric is the 750px reference capture scaled by k (480x854 is exactly 0.64 of it)
        val k = w / 750f
        fun px(v: Float) = (v * k).toInt()
        cmargin = px(88f); cgap = px(22f); cu = px(124f); ctop = px(173f)
        status.ccStyle = true
        carrier.visibility = View.GONE
        (status.layoutParams as LayoutParams).apply { width = w; height = px(50f); topMargin = px(111f) }
        // top bar: 58px glass circles, "+" at x=88 and power ending at x=662, centred 43px from the top; edit mode swaps them for "Add a Control" / "Done"
        val tb = px(58f); val tbTop = px(14f)
        (plus.layoutParams as LayoutParams).apply { width = tb; height = tb; leftMargin = cmargin; topMargin = tbTop; gravity = Gravity.TOP or Gravity.START }
        (power.layoutParams as LayoutParams).apply { width = tb; height = tb; leftMargin = px(604f); topMargin = tbTop; gravity = Gravity.TOP or Gravity.START }
        (addBtn.layoutParams as LayoutParams).apply { width = cu * 2 + cgap; height = tb; leftMargin = cmargin; topMargin = tbTop; gravity = Gravity.TOP or Gravity.START }
        (doneBtn.layoutParams as LayoutParams).apply { width = (cu * 1.1f).toInt(); height = tb; leftMargin = px(662f) - width; topMargin = tbTop; gravity = Gravity.TOP or Gravity.START }
        listOf(addBtn, doneBtn).forEach { it.textSize = tb * 0.3f / resources.displayMetrics.scaledDensity }
        val corner = cu * 0.403f      // 50px radius on the 270px groups
        connectivity.cornerRadius = corner; nowPlaying.cornerRadius = corner; dnd.cornerRadius = cu.toFloat()
        // page 2: the media page is one 562 x 1000px glass panel starting 245px from the top
        (bigNp.layoutParams as LayoutParams).apply { width = px(562f); height = px(1000f); leftMargin = cmargin; topMargin = px(245f); gravity = Gravity.TOP or Gravity.START }
        // page 3: Airplane pill, Wi-Fi + AirDrop, Cellular + Bluetooth, Hotspot pill, VPN pill (24px gaps)
        fun cell(v: View, x: Float, y: Float, wd: Float, ht: Float) {
            (v.layoutParams as LayoutParams).apply { width = px(wd); height = px(ht); leftMargin = px(x); topMargin = px(y); gravity = Gravity.TOP or Gravity.START }
        }
        cell(cAir, 88f, 173f, 562f, 122f)
        cell(cWifi, 88f, 319f, 269f, 268f); cell(cDrop, 381f, 319f, 269f, 268f)
        cell(cCell, 88f, 611f, 269f, 268f); cell(cBt, 381f, 611f, 269f, 268f)
        cell(cHot, 88f, 903f, 562f, 122f); cell(cVpn, 88f, 1049f, 562f, 122f)
        // page switcher on the right edge: icons at x=706, y = 556 / 668 / 777
        (nav.layoutParams as LayoutParams).apply { width = px(90f); height = px(330f); leftMargin = px(661f); topMargin = px(500f); gravity = Gravity.TOP or Gravity.START }
        relayout()
    }

    private fun place(v: View, col: Int, row: Int, sx: Int, sy: Int) {
        val lp = v.layoutParams as LayoutParams
        lp.width = cu * sx + cgap * (sx - 1); lp.height = cu * sy + cgap * (sy - 1)
        lp.leftMargin = cmargin + col * (cu + cgap); lp.topMargin = ctop + row * (cu + cgap)
        lp.gravity = Gravity.TOP or Gravity.START
        v.layoutParams = lp
    }

    /** First-fit packing of the enabled controls into the 4-column grid, in order. */
    private fun relayout() {
        if (cu <= 0) return
        val occ = Array(12) { BooleanArray(4) }
        val shown = HashSet<String>()
        for (id in enabled) {
            val c = ctls.firstOrNull { it.id == id } ?: continue
            var done = false
            for (r in 0 until 12 - c.sy + 1) {
                for (col in 0..4 - c.sx) {
                    var free = true
                    for (dy in 0 until c.sy) for (dx in 0 until c.sx) if (occ[r + dy][col + dx]) free = false
                    if (free) {
                        for (dy in 0 until c.sy) for (dx in 0 until c.sx) occ[r + dy][col + dx] = true
                        place(c.view, col, r, c.sx, c.sy); shown.add(id); done = true; break
                    }
                }
                if (done) break
            }
        }
        for (c in ctls) c.view.visibility = if (c.id in shown) View.VISIBLE else View.GONE
        if (editing) buildBadges()
        content.requestLayout()
    }

    // ------------------------------------------------------------------ edit mode
    private fun enterEdit() {
        if (editing || panelOpen) return
        editing = true; content.block = true
        plus.visibility = View.GONE; power.visibility = View.GONE
        editLayer.visibility = View.VISIBLE; doneBtn.visibility = View.VISIBLE; addBtn.visibility = View.VISIBLE
        buildBadges()
        pager.snapToPage(0)
    }

    private fun exitEdit() {
        if (!editing) return
        editing = false; content.block = false
        hidePanelNow()
        stopJiggle(); clearBadges()
        editLayer.visibility = View.GONE; doneBtn.visibility = View.GONE; addBtn.visibility = View.GONE
        plus.visibility = View.VISIBLE; power.visibility = View.VISIBLE
    }

    private fun clearBadges() { badges.forEach { editLayer.removeView(it) }; badges.clear() }

    private fun stopJiggle() { jiggles.forEach { it.cancel() }; jiggles.clear(); ctls.forEach { it.view.rotation = 0f } }

    private fun buildBadges() {
        clearBadges(); stopJiggle()
        val b = (cu * 0.3f).toInt()
        for (id in enabled) {
            val c = ctls.firstOrNull { it.id == id } ?: continue
            if (c.view.visibility != View.VISIBLE) continue
            val lp = c.view.layoutParams as LayoutParams
            val badge = RemoveBadgeView(context)
            badge.setOnClickListener { Haptics.tick(it); removeControl(id) }
            editLayer.addView(badge, LayoutParams(b, b).apply { gravity = Gravity.TOP or Gravity.START; leftMargin = lp.leftMargin - b / 4; topMargin = lp.topMargin - b / 4 })
            badges.add(badge)
            jiggles += ObjectAnimator.ofFloat(c.view, View.ROTATION, -1.1f, 1.1f).apply {
                duration = 110L + (id.hashCode() and 31); repeatMode = android.animation.ValueAnimator.REVERSE; repeatCount = android.animation.ValueAnimator.INFINITE
                interpolator = LinearInterpolator(); start()
            }
        }
    }

    /** Wallpaper-matched wash: the wallpaper's accent fades from the top of the Control Center into the blur. */
    private fun applyTint() {
        val a = com.liquidos.launcher.core.GlassEngine.accent
        val top = (a and 0x00FFFFFF) or (0x66 shl 24)
        val mid = (a and 0x00FFFFFF) or (0x26 shl 24)
        tint.background = GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, intArrayOf(top, mid, 0))
        // tiles pick up a light wash of the same accent so the glass matches the wallpaper
        val wash = (a and 0x00FFFFFF) or (0x30 shl 24)
        val glass = ctls.map { it.view } + listOf(plus, power, connPanel, npPanel, timerPanel, bigNp, cAir, cWifi, cDrop, cCell, cBt, cHot, cVpn)
        glass.forEach { (it as? com.liquidos.launcher.ui.LiquidGlassView)?.accentColor = wash }
    }

    // ---- drag to reorder (edit mode)
    private var dragCtl: Ctl? = null
    private var dragStarted = false
    private var downX = 0f; private var downY = 0f
    private var offX = 0f; private var offY = 0f

    private fun ctlAt(x: Float, y: Float, skip: Ctl? = null): Ctl? = ctls.firstOrNull { c ->
        c !== skip && c.view.visibility == View.VISIBLE &&
            x >= c.view.left && x <= c.view.right && y >= c.view.top && y <= c.view.bottom
    }

    private fun dragTouch(e: MotionEvent): Boolean {
        if (!editing) return false
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                val c = ctlAt(e.x, e.y) ?: return false
                dragCtl = c; dragStarted = false; downX = e.x; downY = e.y
                val lp = c.view.layoutParams as LayoutParams
                offX = e.x - lp.leftMargin; offY = e.y - lp.topMargin
                return true
            }
            MotionEvent.ACTION_MOVE -> {
                val c = dragCtl ?: return false
                val slop = android.view.ViewConfiguration.get(context).scaledTouchSlop
                if (!dragStarted) {
                    if (Math.hypot((e.x - downX).toDouble(), (e.y - downY).toDouble()) < slop) return true
                    dragStarted = true
                    Haptics.tick(this)
                    c.view.animate().scaleX(1.06f).scaleY(1.06f).setDuration(120).start()
                    c.view.translationZ = 20f; c.view.bringToFront()
                    parent?.requestDisallowInterceptTouchEvent(true)
                }
                val lp = c.view.layoutParams as LayoutParams
                c.view.translationX = e.x - offX - lp.leftMargin
                c.view.translationY = e.y - offY - lp.topMargin
                val target = ctlAt(e.x, e.y, c)
                if (target != null) {
                    val ti = enabled.indexOf(target.id); val di = enabled.indexOf(c.id)
                    if (ti >= 0 && di >= 0 && ti != di) {
                        val before = HashMap<View, Pair<Int, Int>>()
                        for (o in ctls) { val l = o.view.layoutParams as LayoutParams; before[o.view] = Pair(l.leftMargin, l.topMargin) }
                        enabled.removeAt(di); enabled.add(ti, c.id)
                        relayout()
                        for (o in ctls) {
                            val l = o.view.layoutParams as LayoutParams
                            val (ox, oy) = before[o.view] ?: continue
                            if (o === c) {
                                c.view.translationX = e.x - offX - l.leftMargin; c.view.translationY = e.y - offY - l.topMargin
                            } else if (o.view.visibility == View.VISIBLE && (ox != l.leftMargin || oy != l.topMargin)) {
                                o.view.translationX = (ox - l.leftMargin).toFloat(); o.view.translationY = (oy - l.topMargin).toFloat()
                                o.view.animate().translationX(0f).translationY(0f).setDuration(220).start()
                            }
                        }
                    }
                }
                return true
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                val c = dragCtl ?: return false
                dragCtl = null
                if (dragStarted) {
                    saveEnabled()
                    c.view.animate().translationX(0f).translationY(0f).scaleX(1f).scaleY(1f).setDuration(200)
                        .withEndAction { c.view.translationZ = 0f }.start()
                }
                return true
            }
        }
        return false
    }

    private fun removeControl(id: String) { enabled.remove(id); saveEnabled(); relayout() }

    private fun showGallery() {
        val off = ctls.filter { it.id !in enabled }
        if (off.isEmpty()) { Toast.makeText(context, "All controls are already on", Toast.LENGTH_SHORT).show(); return }
        val g = ControlGalleryView(context, off.map { Triple(it.id, it.title, it.glyph) })
        g.onPick = { id -> enabled.add(id); saveEnabled(); hidePanel(); relayout() }
        val pw = (width * 0.82f).toInt()
        val ph = min((pw * 0.17f * (off.size + 1)).toInt(), (height * 0.7f).toInt())
        showPanel(addBtn, g, pw, ph)
    }

    // ------------------------------------------------------------------ morph panels
    private fun showConnPanel() { updateRadioRows(); showPanel(connectivity, connPanel, (width * 0.8f).toInt(), (width * 0.66f).toInt()) }
    private fun showNpPanel() { updateMedia(); showPanel(nowPlaying, npPanel, (width * 0.7f).toInt(), (width * 0.7f * 1.78f).toInt()) }
    private fun showTimerPanel() { showPanel(timer, timerPanel, (width * 0.78f).toInt(), (width * 0.86f).toInt()) }
    private fun showSliderPanel(src: GlassSlider, set: (Float, Boolean) -> Unit) {
        val big = GlassSlider(context, src.glyph, src.accent)
        big.value = src.value
        big.onChange = { v, d -> set(v, d); src.value = v }
        showPanel(src, big, (width * 0.46f).toInt(), (height * 0.5f).toInt())
    }

    private fun showPanel(src: View, panel: View, pw: Int, ph: Int) {
        if (panelOpen) return
        val srcLp = src.layoutParams as LayoutParams
        val srcW = src.width.toFloat().coerceAtLeast(1f); val srcH = src.height.toFloat().coerceAtLeast(1f)
        val cx = srcLp.leftMargin + srcW / 2f; val cy = srcLp.topMargin + srcH / 2f
        val left = ((width - pw) / 2).coerceAtLeast(0)
        val top = (cy - ph / 2f).toInt().coerceIn((host.profile.statusBarH * 1.8f).toInt(), (height - ph - cmargin).coerceAtLeast(0))
        holder.removeAllViews()
        holder.addView(panel, LayoutParams(pw, ph).apply { leftMargin = left; topMargin = top; gravity = Gravity.TOP or Gravity.START })
        panel.pivotX = pw / 2f; panel.pivotY = ph / 2f
        s0x = srcW / pw; s0y = srcH / ph
        tx0 = cx - (left + pw / 2f); ty0 = cy - (top + ph / 2f)
        panelSrc = src; panelView = panel; panelOpen = true
        scrim.visibility = View.VISIBLE; holder.visibility = View.VISIBLE
        src.alpha = 0f
        panelProgress = 0f; applyPanel(0f)
        panelSpring.animateToFinalPosition(1f)
    }

    private fun applyPanel(p: Float) {
        val v = panelView ?: return
        v.scaleX = s0x + (1f - s0x) * p; v.scaleY = s0y + (1f - s0y) * p
        v.translationX = tx0 * (1f - p); v.translationY = ty0 * (1f - p)
        v.alpha = (0.35f + p).coerceIn(0f, 1f)
        scrim.alpha = p.coerceIn(0f, 1f)
        v.invalidateGlass()
    }

    private fun hidePanel() {
        if (!panelOpen) return
        panelOpen = false
        panelSpring.animateToFinalPosition(0f)
    }

    private fun hidePanelNow() {
        if (panelView == null) return
        panelOpen = false; panelSpring.cancel(); panelProgress = 0f; finishPanel()
    }

    private fun finishPanel() {
        panelSrc?.alpha = 1f
        holder.removeAllViews(); holder.visibility = View.GONE; scrim.visibility = View.GONE; scrim.alpha = 0f
        panelView?.let { it.scaleX = 1f; it.scaleY = 1f; it.translationX = 0f; it.translationY = 0f; it.alpha = 1f }
        panelView = null; panelSrc = null
    }

    override fun applyProgress(p: Float) {
        val c = p.coerceIn(0f, 1f)
        backdrop.alpha = c; tint.alpha = c
        pager.alpha = c; nav.alpha = c
        pager.translationY = -(1f - p) * height * 0.1f
        val s = 0.92f + 0.08f * c
        pager.scaleX = s; pager.scaleY = s
        pager.pivotX = width.toFloat(); pager.pivotY = 0f
    }

    override fun onWillOpen() {
        SystemStateMonitor.add(this)
        LauncherNotificationService.add(mediaListener)
        LiveActivities.add(liveListener)
        SystemStateMonitor.refreshRadios()
        loadEnabled(); relayout(); applyTint()
        pager.snapToPage(0, animate = false)
        refresh()
        updateMedia()
        timer.active = LiveActivities.timerActive
        val cur = try { Settings.System.getInt(context.contentResolver, Settings.System.SCREEN_BRIGHTNESS) } catch (_: Exception) { 128 }
        brightness.value = cur / 255f
        volume.value = com.liquidos.launcher.ui.VolumeControl.level(audio)
        for (v in listOf(bigNp, npPanel)) v.volume = volume.value
    }

    override fun onClosed() {
        exitEdit(); hidePanelNow()
        SystemStateMonitor.remove(this)
        LauncherNotificationService.remove(mediaListener)
        LiveActivities.remove(liveListener)
    }

    /** While a panel is open or the grid is being edited, "close" first goes back one step. */
    override fun onCloseRequested(): Boolean {
        if (panelOpen) { hidePanel(); open(); return true }
        if (editing) { exitEdit(); open(); return true }
        return false
    }

    override fun onSystemStateChanged() = refresh()

    override fun canStartDismiss(x: Float, y: Float): Boolean {
        if (editing || panelOpen) return false
        // never steal a drag that starts on a slider
        for (v in listOf(brightness, volume)) {
            if (v.visibility == View.VISIBLE && x >= v.left && x <= v.right && y >= v.top + pager.translationY && y <= v.bottom + pager.translationY) return false
        }
        return true
    }

    override fun onBackgroundTap(x: Float, y: Float) { close() }

    private fun refresh() {
        val s = SystemStateMonitor
        connectivity.toggles[0].on = s.airplaneOn
        connectivity.toggles[1].on = s.mobileDataOn && !s.airplaneOn
        connectivity.toggles[2].on = s.wifiEnabled
        connectivity.toggles[3].on = s.bluetoothOn
        connectivity.invalidate()
        updateRadioRows()
        flashlight.active = s.torchOn
        rotation.active = s.rotationLocked
        dnd.active = false
        silent.active = s.ringerSilent
        darkMode.active = Prefs.isDarkNow()
        haptics.active = Prefs.hapticsEnabled
        lowPower.active = s.powerSave
        carrier.text = if (s.airplaneOn) "Airplane Mode" else s.carrier.ifEmpty { if (s.hasSim) "" else "No SIM" }
        status.invalidate()
    }

    private fun updateRadioRows() {
        val s = SystemStateMonitor
        for (v in listOf(connPanel)) {
            v.rows[0].on = s.airplaneOn; v.rows[1].on = s.mobileDataOn && !s.airplaneOn; v.rows[2].on = s.wifiEnabled; v.rows[3].on = s.bluetoothOn
            v.invalidate()
        }
        // connectivity page
        cAir.on = s.airplaneOn; cAir.sub = if (s.airplaneOn) "On" else "Off"
        cWifi.on = s.wifiEnabled; cWifi.sub = wifiLabel(); cWifi.chevrons = s.wifiEnabled
        cDrop.on = true; cDrop.sub = "Contacts Only"; cDrop.chevrons = true
        cCell.on = s.mobileDataOn && !s.airplaneOn; cCell.sub = if (cCell.on) "On" else "Off"; cCell.dimmed = !s.hasSim || s.airplaneOn
        cBt.on = s.bluetoothOn; cBt.sub = if (s.bluetoothOn) "On" else "Off"; cBt.chevrons = s.bluetoothOn
        cHot.sub = "Off"; cHot.dimmed = true
        cVpn.sub = "Off"; cVpn.dimmed = true
    }

    private fun updateMedia() {
        val L = LauncherNotificationService
        nowPlaying.update(L.mediaTitle, L.mediaArtist, L.mediaArt, L.isPlaying)
        for (v in listOf(bigNp, npPanel)) v.update(L.mediaTitle, L.mediaArtist, L.mediaArt, L.isPlaying)
    }

    private fun openRadioSettings(i: Int) {
        host.startIntentSafely(Intent(when (i) {
            0 -> Settings.ACTION_AIRPLANE_MODE_SETTINGS
            1 -> Settings.ACTION_DATA_ROAMING_SETTINGS
            2 -> Settings.ACTION_WIFI_SETTINGS
            4 -> "android.settings.NFC_SHARING_SETTINGS"
            5 -> "android.settings.TETHER_SETTINGS"
            6 -> "android.settings.VPN_SETTINGS"
            else -> Settings.ACTION_BLUETOOTH_SETTINGS
        }))
    }

    /** Wi-Fi tile subtitle: the network name when Android lets us read it, otherwise just the state. */
    private fun wifiLabel(): String {
        val s = SystemStateMonitor
        if (!s.wifiEnabled) return "Off"
        if (s.wifiLevel < 0) return "Not Connected"
        return try {
            val wm = context.applicationContext.getSystemService(Context.WIFI_SERVICE) as WifiManager
            val ssid = wm.connectionInfo?.ssid?.removeSurrounding("\"") ?: ""
            if (ssid.isEmpty() || ssid == "<unknown ssid>") "Connected" else ssid
        } catch (_: Exception) { "Connected" }
    }

    private fun setVolume(v: Float) = com.liquidos.launcher.ui.VolumeControl.set(audio, com.liquidos.launcher.ui.VolumeControl.stream(audio), v)

    private fun toggleConnectivity(i: Int) {
        val s = SystemStateMonitor
        when (i) {
            0 -> host.startIntentSafely(Intent(Settings.ACTION_AIRPLANE_MODE_SETTINGS))
            1 -> host.startIntentSafely(Intent(Settings.ACTION_DATA_ROAMING_SETTINGS))
            2 -> try {
                val wm = context.applicationContext.getSystemService(Context.WIFI_SERVICE) as WifiManager
                if (!wm.setWifiEnabled(!s.wifiEnabled)) host.startIntentSafely(Intent(Settings.ACTION_WIFI_SETTINGS))
                connectivity.toggles[2].on = !s.wifiEnabled; connectivity.invalidate(); updateRadioRows()
            } catch (_: Exception) { host.startIntentSafely(Intent(Settings.ACTION_WIFI_SETTINGS)) }
            3 -> try {
                val bt = BluetoothAdapter.getDefaultAdapter()
                if (bt == null) Toast.makeText(context, "Bluetooth not available", Toast.LENGTH_SHORT).show()
                else { if (bt.isEnabled) bt.disable() else bt.enable(); connectivity.toggles[3].on = !bt.isEnabled; connectivity.invalidate(); updateRadioRows() }
            } catch (_: Exception) { host.startIntentSafely(Intent(Settings.ACTION_BLUETOOTH_SETTINGS)) }
            4, 5, 6 -> openRadioSettings(i)
        }
        postDelayed({ SystemStateMonitor.notifyChanged() }, 700)
    }

    private fun toggleTorch() {
        val id = SystemStateMonitor.torchCameraId
        if (id == null) { Toast.makeText(context, "No flashlight", Toast.LENGTH_SHORT).show(); return }
        try {
            (context.getSystemService(Context.CAMERA_SERVICE) as CameraManager).setTorchMode(id, !SystemStateMonitor.torchOn)
            Haptics.tick(flashlight)
        } catch (e: Exception) { Toast.makeText(context, "Flashlight is in use", Toast.LENGTH_SHORT).show() }
    }

    private fun toggleRotation() {
        if (!Settings.System.canWrite(context)) { askWriteSettings(); return }
        val locked = SystemStateMonitor.rotationLocked
        Settings.System.putInt(context.contentResolver, Settings.System.ACCELEROMETER_ROTATION, if (locked) 1 else 0)
        Haptics.tick(rotation)
        SystemStateMonitor.notifyChanged()
    }

    private fun setBrightness(v: Float, done: Boolean) {
        host.setWindowBrightness(v.coerceAtLeast(0.02f))
        if (Settings.System.canWrite(context)) {
            val cr = context.contentResolver
            Settings.System.putInt(cr, Settings.System.SCREEN_BRIGHTNESS_MODE, Settings.System.SCREEN_BRIGHTNESS_MODE_MANUAL)
            Settings.System.putInt(cr, Settings.System.SCREEN_BRIGHTNESS, (v * 255).toInt().coerceIn(3, 255))
            if (done) host.setWindowBrightness(-1f) // hand back to the (now updated) system value
        } else if (done && !askedWriteSettings) askWriteSettings()
    }

    private fun askWriteSettings() {
        askedWriteSettings = true
        Toast.makeText(context, "Allow \"Modify system settings\" for brightness & rotation lock", Toast.LENGTH_LONG).show()
        host.startIntentSafely(Intent(Settings.ACTION_MANAGE_WRITE_SETTINGS, Uri.parse("package:" + context.packageName)))
    }

    private fun openApp(iconRes: Int, fallback: Intent) {
        close()
        val app = AppRepository.apps.values.firstOrNull {
            IosIconPackManager.replacementFor(context, it.packageName, it.component.className)?.res == iconRes
        }
        if (app != null) host.launch(app, null) else host.startIntentSafely(fallback)
    }
}
