@file:Suppress("DEPRECATION")

package com.liquidos.launcher.overlay

import android.bluetooth.BluetoothAdapter
import android.content.ComponentName
import android.content.Context
import java.util.Date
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
import com.liquidos.launcher.core.UltraSaver
import com.liquidos.launcher.ui.ConnPanelView
import com.liquidos.launcher.ui.ControlGalleryView
import com.liquidos.launcher.ui.HomePagerView
import com.liquidos.launcher.ui.NowPlayingPanelView
import com.liquidos.launcher.ui.PageDotsView
import com.liquidos.launcher.ui.DetailPanelView
import com.liquidos.launcher.core.ScreenRecordRequestActivity
import com.liquidos.launcher.core.ScreenRecordService
import com.liquidos.launcher.core.Stopwatch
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
    private val dots = PageDotsView(context)
    private val tabs = com.liquidos.launcher.ui.SideTabsView(context)
    private val privacy = com.liquidos.launcher.ui.PrivacyPillView(context)
    private val page3 = FrameLayout(context).apply { clipChildren = false }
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
    private val volume = GlassSlider(context, Glyphs.G.SPEAKER, 0xFF0A84FF.toInt()).apply { zeroGlyph = Glyphs.G.MUTE }
    private val flashlight = CcButton(context, Glyphs.G.FLASHLIGHT, 0xFFFFFFFF.toInt(), 0xFF1C1C1E.toInt())
    private val timer = CcButton(context, Glyphs.G.TIMER, 0xFFFF9F0A.toInt(), 0xFFFFFFFF.toInt())
    private val calculator = CcButton(context, Glyphs.G.CALCULATOR)
    private val camera = CcButton(context, Glyphs.G.CAMERA)
    private val dnd = com.liquidos.launcher.ui.FocusTile(context)
    private val darkMode = CcButton(context, Glyphs.G.HALF, 0xFFFFFFFF.toInt(), 0xFF1C1C1E.toInt())
    private val haptics = CcButton(context, Glyphs.G.HAPTICS, 0xFFFFFFFF.toInt(), 0xFF1C1C1E.toInt())
    private val lowPower = CcButton(context, Glyphs.G.LOW_POWER, 0xFFFFD60A.toInt(), 0xFF1C1C1E.toInt())
    private val saver = CcButton(context, Glyphs.G.BATTERY, 0xFF30D158.toInt(), 0xFF1C1C1E.toInt())
    private val hotspot = CcButton(context, Glyphs.G.HOTSPOT, 0xFFFFFFFF.toInt(), 0xFF1C1C1E.toInt())
    private val screenRecord = CcButton(context, Glyphs.G.RECORD, 0xFFFFFFFF.toInt(), 0xFFFF3B30.toInt())
    private val stopwatch = CcButton(context, Glyphs.G.STOPWATCH, 0xFFFF9F0A.toInt(), 0xFF1C1C1E.toInt())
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
    private val stopwatchTick = object : Runnable { override fun run() { updateStopwatch(); if (Stopwatch.running) postDelayed(this, 250) } }
    private fun updateStopwatch() {
        stopwatch.active = Stopwatch.running
        stopwatch.caption = if (Stopwatch.hasTime) Stopwatch.format(Stopwatch.elapsed()) else null
        removeCallbacks(stopwatchTick); if (Stopwatch.running) postDelayed(stopwatchTick, 250)
    }
    /** The alarm tile lights up and shows the next alarm's time ("7:30", or "Mon 7:30" if it's not today). */
    private fun updateAlarm() {
        val next = try { (context.getSystemService(Context.ALARM_SERVICE) as android.app.AlarmManager).nextAlarmClock } catch (_: Exception) { null }
        alarm.active = next != null
        alarm.caption = next?.let {
            val d = Date(it.triggerTime)
            val time = android.text.format.DateFormat.format(if (android.text.format.DateFormat.is24HourFormat(context)) "H:mm" else "h:mm", d).toString()
            if (android.text.format.DateUtils.isToday(it.triggerTime)) time else android.text.format.DateFormat.format("EEE", d).toString() + " " + time
        }
    }
    private val recordListener: () -> Unit = { screenRecord.active = ScreenRecordService.recording }

    // page 2 and the expanded panels (each view is created once and reused)
    private val bigNp = NowPlayingPanelView(context)
    private val bigConn = ConnPanelView(context)
    private val npPanel = NowPlayingPanelView(context)
    private val connPanel = ConnPanelView(context)
    private val timerPanel = TimerPanelView(context)
    private val focusPanel = com.liquidos.launcher.ui.FocusPanelView(context)
    private val focusListener: () -> Unit = { dnd.invalidate(); focusPanel.invalidate() }

    private val ctls = ArrayList<Ctl>()
    private val enabled = ArrayList<String>()
    /** Grid pages after the first: controls that don't fit flow onto them, like iOS 18's multi-page Control Center. */
    private val extra = ArrayList<Page>()
    private val screenTime = CcButton(context, Glyphs.G.HOURGLASS, 0xFFFFFFFF.toInt(), 0xFF5E5CE6.toInt())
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
        setSpring(Springs.force(Springs.MORPH))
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
        addView(dots, LayoutParams(0, 0)); dots.visibility = View.GONE
        addView(tabs, LayoutParams(0, 0)); addView(privacy, LayoutParams(0, 0))
        tabs.onSelect = { pager.snapToPage(it) }
        addView(editLayer, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
        addView(scrim, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
        addView(holder, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
        scrim.setOnClickListener { hidePanel() }
        editLayer.setOnTouchListener { _, e -> dragTouch(e) }
        pager.listener = object : HomePagerView.Listener {
            override fun onPageScrolled(position: Float) {
                dots.pos = position; tabs.pos = position
                // edit badges belong to one page: fade them out while the pages slide
                if (editing) editLayer.alpha = (1f - 2f * kotlin.math.abs(position - Math.round(position))).coerceIn(0f, 1f)
            }
            override fun onPageSelected(page: Int) { if (editing) { editLayer.alpha = 1f; buildBadges() } }
            override fun onOverscrollPastEnd() {}
            override fun shouldBlockIntercept(x: Float, y: Float) = editing && ctlAt(x, y) != null
            override fun onEmptyTap() { if (!editing) close() }
            override fun onEmptyLongPress() { if (!editing && !panelOpen) enterEdit() }
        }

        carrier.setTextColor(0xFFFFFFFF.toInt()); carrier.typeface = Fonts.medium
        carrier.textSize = 11f
        listOf(status, carrier, connectivity, nowPlaying, rotation, silent, mirror, qr, brightness, volume, flashlight, timer, calculator, camera, dnd,
            darkMode, haptics, lowPower, saver, hotspot, alarm, stopwatch, magnifier, screenRecord, screenTime, gear, plus, power).forEach { content.addView(it, LayoutParams(0, 0)) }
        page2.addView(bigNp, LayoutParams(0, 0)); page3.addView(bigConn, LayoutParams(0, 0))
        listOf(doneBtn, addBtn).forEach { editLayer.addView(it, LayoutParams(0, 0)) }
        listOf(plus, power).forEach { it.circle = true }
        // iOS 26/27 look: round glass buttons; Calculator is red, Camera blue, Rotation Lock turns green when on
        listOf(rotation, silent, mirror, qr, flashlight, timer, calculator, camera, darkMode, haptics, lowPower, saver, hotspot, alarm, stopwatch, magnifier, screenRecord, screenTime, gear).forEach { it.circle = true; it.glyphScale = 0.46f }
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
        ctls += Ctl("saver", "Ultra Saver", Glyphs.G.BATTERY, 1, 1, saver)
        ctls += Ctl("hotspot", "Personal Hotspot", Glyphs.G.HOTSPOT, 1, 1, hotspot)
        ctls += Ctl("screenrecord", "Screen Recording", Glyphs.G.RECORD, 1, 1, screenRecord)
        ctls += Ctl("stopwatch", "Stopwatch", Glyphs.G.STOPWATCH, 1, 1, stopwatch)
        ctls += Ctl("alarm", "Alarm", Glyphs.G.ALARM, 1, 1, alarm)
        ctls += Ctl("magnifier", "Magnifier", Glyphs.G.MAGNIFIER, 1, 1, magnifier)
        ctls += Ctl("screentime", "Screen Time", Glyphs.G.HOURGLASS, 1, 1, screenTime)
        loadEnabled()

        connectivity.onTap = { i -> toggleConnectivity(i) }
        connectivity.onLongPress = { _ -> showConnPanel() }
        for (v in listOf(bigConn, connPanel)) { v.onTap = { i -> toggleConnectivity(i) }; v.onLong = { i -> radioDetail(i) } }
        for (v in listOf(bigNp, npPanel)) { v.onPlayPause = { LauncherNotificationService.playPause(context); postDelayed({ updateMedia() }, 250) }
            v.onNext = { LauncherNotificationService.next(context) }; v.onPrev = { LauncherNotificationService.previous(context) } }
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
        dnd.setOnClickListener { Haptics.tick(it); com.liquidos.launcher.core.FocusManager.toggle(); dnd.invalidate() }
        dnd.setOnLongClickListener { Haptics.heavy(it); showFocusPanel(); true }
        focusPanel.onChanged = { dnd.invalidate() }
        timer.setOnClickListener { Haptics.tick(it); showTimerPanel() }   // tap opens the timer panel, like the preview
        timer.setOnLongClickListener { Haptics.heavy(it); showTimerPanel(); true }
        darkMode.setOnLongClickListener { Haptics.heavy(it); showDetail(darkMode, "Appearance",
            DetailPanelView.Row("Light", checked = { !Prefs.autoAppearance && !Prefs.darkMode }) { Prefs.autoAppearance = false; Prefs.darkMode = false },
            DetailPanelView.Row("Dark", checked = { !Prefs.autoAppearance && Prefs.darkMode }) { Prefs.autoAppearance = false; Prefs.darkMode = true },
            DetailPanelView.Row("Automatic", checked = { Prefs.autoAppearance }) { Prefs.autoAppearance = true }); true }
        haptics.setOnLongClickListener { Haptics.heavy(it); showDetail(haptics, "Haptics",
            DetailPanelView.Row("Haptic Feedback", checked = { Prefs.hapticsEnabled }) { Prefs.hapticsEnabled = !Prefs.hapticsEnabled },
            DetailPanelView.Row("Keyboard Clicks", checked = { Prefs.keyClicks }) { Prefs.keyClicks = !Prefs.keyClicks },
            DetailPanelView.Row("Lock Sound", checked = { Prefs.lockSound }) { Prefs.lockSound = !Prefs.lockSound }); true }
        lowPower.setOnLongClickListener { Haptics.heavy(it); showDetail(lowPower, "Battery",
            DetailPanelView.Row("Charge", value = { SystemStateMonitor.batteryLevel.toString() + "%" + if (SystemStateMonitor.charging) " ⚡" else "" }) {},
            DetailPanelView.Row("Low Power Mode", value = { if (SystemStateMonitor.powerSave) "On" else "Off" }) { host.startIntentSafely(Intent(Settings.ACTION_BATTERY_SAVER_SETTINGS)) }); true }
        alarm.setOnLongClickListener { Haptics.heavy(it); showDetail(alarm, "Alarm",
            DetailPanelView.Row("Next Alarm", value = { nextAlarmText() }) {},
            DetailPanelView.Row("Open Clock", value = { "›" }) { host.startIntentSafely(Intent(android.provider.AlarmClock.ACTION_SHOW_ALARMS)) },
            DetailPanelView.Row("New Alarm", value = { "›" }) { host.startIntentSafely(Intent(android.provider.AlarmClock.ACTION_SET_ALARM)) }); true }
        hotspot.setOnLongClickListener { Haptics.heavy(it); showDetail(hotspot, "Personal Hotspot",
            DetailPanelView.Row("Tethering Settings", value = { "›" }) { host.startIntentSafely(Intent("android.settings.TETHER_SETTINGS")) }); true }
        screenRecord.setOnLongClickListener { Haptics.heavy(it); showDetail(screenRecord, "Screen Recording",
            DetailPanelView.Row(if (ScreenRecordService.recording) "Stop Recording" else "Start Recording") { screenRecord.performClick() },
            DetailPanelView.Row("Open Photos", value = { "›" }) { close(); host.startIntentSafely(Intent(Intent.ACTION_VIEW).setType("video/*")) }); true }
        magnifier.setOnLongClickListener { Haptics.heavy(it); showDetail(magnifier, "Accessibility",
            DetailPanelView.Row("Reduce Transparency", checked = { Prefs.reduceTransparency }) { Prefs.reduceTransparency = !Prefs.reduceTransparency },
            DetailPanelView.Row("Reduce Motion", checked = { Prefs.reduceMotion }) { Prefs.reduceMotion = !Prefs.reduceMotion },
            DetailPanelView.Row("Increase Contrast", checked = { Prefs.increaseContrast }) { Prefs.increaseContrast = !Prefs.increaseContrast },
            DetailPanelView.Row("Android Accessibility", value = { "›" }) { host.startIntentSafely(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)) }); true }
        rotation.setOnLongClickListener { Haptics.heavy(it); showDetail(rotation, "Orientation Lock",
            DetailPanelView.Row("Portrait Orientation Lock", checked = { SystemStateMonitor.rotationLocked }) { toggleRotation() },
            DetailPanelView.Row("Display Settings", value = { "›" }) { host.startIntentSafely(Intent(Settings.ACTION_DISPLAY_SETTINGS)) }); true }
        silent.setOnLongClickListener { Haptics.heavy(it); showDetail(silent, "Silent Mode",
            DetailPanelView.Row("Ring", checked = { audio.ringerMode == AudioManager.RINGER_MODE_NORMAL }) { setRinger(AudioManager.RINGER_MODE_NORMAL) },
            DetailPanelView.Row("Vibrate", checked = { audio.ringerMode == AudioManager.RINGER_MODE_VIBRATE }) { setRinger(AudioManager.RINGER_MODE_VIBRATE) },
            DetailPanelView.Row("Silent", checked = { audio.ringerMode == AudioManager.RINGER_MODE_SILENT }) { setRinger(AudioManager.RINGER_MODE_SILENT) }); true }
        flashlight.setOnLongClickListener { Haptics.heavy(it); showDetail(flashlight, "Flashlight",
            DetailPanelView.Row("Flashlight", checked = { SystemStateMonitor.torchOn }) { toggleTorch() },
            DetailPanelView.Row("Auto-Off After 5 Minutes", checked = { Prefs.getBool("torch_auto_off", false) }) { Prefs.putBool("torch_auto_off", !Prefs.getBool("torch_auto_off", false)) }); true }
        camera.setOnLongClickListener { Haptics.heavy(it); showDetail(camera, "Camera",
            DetailPanelView.Row("Take Photo", value = { "›" }) { openApp(R.drawable.ic_ios_camera, Intent(MediaStore.INTENT_ACTION_STILL_IMAGE_CAMERA)) },
            DetailPanelView.Row("Take Selfie", value = { "›" }) { close(); host.startIntentSafely(Intent(MediaStore.INTENT_ACTION_STILL_IMAGE_CAMERA).putExtra("android.intent.extras.CAMERA_FACING", 1).putExtra("android.intent.extra.USE_FRONT_CAMERA", true)) },
            DetailPanelView.Row("Record Video", value = { "›" }) { close(); host.startIntentSafely(Intent(MediaStore.INTENT_ACTION_VIDEO_CAMERA)) }); true }
        mirror.setOnLongClickListener { Haptics.heavy(it); showDetail(mirror, "Screen Mirroring",
            DetailPanelView.Row("Cast Screen", value = { "›" }) { host.startIntentSafely(Intent(Settings.ACTION_CAST_SETTINGS)) },
            DetailPanelView.Row("Bluetooth Devices", value = { "›" }) { host.startIntentSafely(Intent(Settings.ACTION_BLUETOOTH_SETTINGS)) }); true }
        screenTime.setOnClickListener { Haptics.tick(it); openScreenTime() }
        screenTime.setOnLongClickListener { Haptics.heavy(it); showScreenTimePanel(); true }
        timerPanel.onStarted = { postDelayed({ hidePanel() }, 350) }
        calculator.setOnClickListener { openApp(R.drawable.ic_ios_calculator, Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_APP_CALCULATOR)) }
        camera.setOnClickListener { openApp(R.drawable.ic_ios_camera, Intent(MediaStore.INTENT_ACTION_STILL_IMAGE_CAMERA)) }
        darkMode.setOnClickListener { Prefs.autoAppearance = false; Prefs.darkMode = !Prefs.isDarkNow(); Haptics.tick(it); refresh() }
        haptics.setOnClickListener { Prefs.hapticsEnabled = !Prefs.hapticsEnabled; if (Prefs.hapticsEnabled) Haptics.tick(it); refresh() }
        hotspot.setOnClickListener { host.startIntentSafely(Intent("android.settings.TETHER_SETTINGS")) }
        screenRecord.setOnClickListener {
            if (ScreenRecordService.recording) context.startService(Intent(context, ScreenRecordService::class.java).setAction(ScreenRecordService.ACTION_STOP))
            else { close(); host.startIntentSafely(Intent(context, ScreenRecordRequestActivity::class.java)) }
        }
        stopwatch.setOnClickListener { Stopwatch.toggle(); Haptics.tick(it); updateStopwatch() }
        stopwatch.setOnLongClickListener { Stopwatch.reset(); Haptics.heavy(it); updateStopwatch(); true }
        alarm.setOnClickListener { host.startIntentSafely(Intent(android.provider.AlarmClock.ACTION_SHOW_ALARMS)) }
        magnifier.setOnClickListener { host.startIntentSafely(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)) }
        saver.setOnClickListener { Haptics.tick(it); UltraSaver.set(!UltraSaver.active); refresh() }
        saver.setOnLongClickListener { Haptics.heavy(it); showDetail(saver, "Ultra Saver",
            DetailPanelView.Row("Ultra Saver", checked = { UltraSaver.active }) { UltraSaver.set(!UltraSaver.active) },
            DetailPanelView.Row("Turn on automatically", checked = { Prefs.saverAuto }) { Prefs.saverAuto = !Prefs.saverAuto; UltraSaver.recheck() },
            DetailPanelView.Row("Turn on at", value = { Prefs.saverOnAt.toString() + "%" }) { UltraSaver.cycleOnAt() },
            DetailPanelView.Row("Turn off at", value = { Prefs.saverOffAt.toString() + "%" }) { UltraSaver.cycleOffAt() },
            DetailPanelView.Row("Turn off when charging", checked = { Prefs.saverOffOnCharge }) { Prefs.saverOffOnCharge = !Prefs.saverOffOnCharge; UltraSaver.recheck() },
            DetailPanelView.Row("Lower brightness to 35%", checked = { Prefs.saverDimScreen }) { Prefs.saverDimScreen = !Prefs.saverDimScreen },
            DetailPanelView.Row("Screen timeout 15 seconds", checked = { Prefs.saverShortTimeout }) { Prefs.saverShortTimeout = !Prefs.saverShortTimeout }); true }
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
    /** An app added from the gallery's Apps section: a round tile with its icon that launches it. */
    private fun ensureAppCtl(pkg: String): Ctl? {
        val id = "app:$pkg"
        ctls.firstOrNull { it.id == id }?.let { return it }
        val app = AppRepository.apps.values.firstOrNull { it.packageName == pkg } ?: return null
        val b = CcButton(context, Glyphs.G.GRID).apply { circle = true; iconBitmap = app.icon }
        b.setOnClickListener { Haptics.tick(it); close(); host.launch(app, null) }
        content.addView(b, LayoutParams(0, 0))
        val c = Ctl(id, app.label, Glyphs.G.GRID, 1, 1, b)
        ctls += c
        return c
    }

    private fun loadEnabled() {
        enabled.clear()
        Prefs.controlsEnabled?.split(",")?.filter { it.startsWith("app:") }?.forEach { ensureAppCtl(it.removePrefix("app:")) }
        val saved = Prefs.controlsEnabled?.split(",")?.filter { id -> ctls.any { it.id == id } }
        if (saved != null) enabled.addAll(saved)
        else enabled.addAll(listOf("connectivity", "nowplaying", "rotation", "silent", "brightness", "volume", "focus", "flashlight", "timer",
            "calculator", "camera", "mirror", "qr", "settings"))
    }

    private fun saveEnabled() { Prefs.controlsEnabled = enabled.joinToString(",") }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        val pr = host.profile
        cmargin = (w * 0.075f).toInt()
        cgap = (w * 0.04f).toInt()
        cu = (w - cmargin * 2 - cgap * 3) / 4
        ctop = (pr.statusBarH * 2.6f).toInt()
        (status.layoutParams as LayoutParams).apply { width = w; height = pr.statusBarH; topMargin = (pr.statusBarH * 0.9f).toInt() }
        (carrier.layoutParams as LayoutParams).apply { width = w / 2; height = pr.statusBarH; leftMargin = cmargin; topMargin = (pr.statusBarH * 0.9f).toInt() }
        carrier.gravity = Gravity.CENTER_VERTICAL
        status.showClock = false
        // top bar: "+" (edit) on the left, power (lock) on the right; edit mode swaps them for "Add a Control" / "Done"
        val tb = (cu * 0.42f).toInt()
        (plus.layoutParams as LayoutParams).apply { width = tb; height = tb; leftMargin = cmargin; topMargin = ctop - tb - cgap; gravity = Gravity.TOP or Gravity.START }
        (power.layoutParams as LayoutParams).apply { width = tb; height = tb; leftMargin = w - cmargin - tb; topMargin = ctop - tb - cgap; gravity = Gravity.TOP or Gravity.START }
        (addBtn.layoutParams as LayoutParams).apply { width = cu * 2 + cgap; height = tb; leftMargin = cmargin; topMargin = ctop - tb - cgap; gravity = Gravity.TOP or Gravity.START }
        (doneBtn.layoutParams as LayoutParams).apply { width = (cu * 1.1f).toInt(); height = tb; leftMargin = w - cmargin - width; topMargin = ctop - tb - cgap; gravity = Gravity.TOP or Gravity.START }
        listOf(addBtn, doneBtn).forEach { it.textSize = tb * 0.3f / resources.displayMetrics.scaledDensity }
        val corner = cu * 0.42f
        connectivity.cornerRadius = corner; nowPlaying.cornerRadius = corner; dnd.cornerRadius = corner
        // page 2: big Now Playing over the Connectivity list
        val pw = w - cmargin * 2
        (bigNp.layoutParams as LayoutParams).apply { width = pw; height = (pw * 1.2f).toInt(); leftMargin = cmargin; topMargin = ctop; gravity = Gravity.TOP or Gravity.START }
        (bigConn.layoutParams as LayoutParams).apply { width = pw; height = (pw * 0.62f).toInt(); leftMargin = cmargin; topMargin = ctop; gravity = Gravity.TOP or Gravity.START }
        (dots.layoutParams as LayoutParams).apply { width = (w * 0.2f).toInt(); height = (w * 0.016f).toInt().coerceAtLeast(4); leftMargin = (w - width) / 2; topMargin = h - pr.homeIndicatorZone - height * 5; gravity = Gravity.TOP or Gravity.START }
        // right-edge page tabs and the privacy pill between "+" and power
        (tabs.layoutParams as LayoutParams).apply { width = (cmargin * 0.9f).toInt(); height = (cu * 3.2f).toInt(); leftMargin = w - width - (cmargin * 0.05f).toInt(); topMargin = ctop + cu / 2; gravity = Gravity.TOP or Gravity.START }
        val pw2 = privacy.desiredWidth(tb)
        (privacy.layoutParams as LayoutParams).apply { width = pw2; height = tb; leftMargin = (w - pw2) / 2; topMargin = ctop - tb - cgap; gravity = Gravity.TOP or Gravity.START }
        relayout()
    }

    private fun place(v: View, col: Int, row: Int, sx: Int, sy: Int) {
        val lp = v.layoutParams as LayoutParams
        lp.width = cu * sx + cgap * (sx - 1); lp.height = cu * sy + cgap * (sy - 1)
        lp.leftMargin = cmargin + col * (cu + cgap); lp.topMargin = ctop + row * (cu + cgap)
        lp.gravity = Gravity.TOP or Gravity.START
        v.layoutParams = lp
    }

    /** Rows of controls that fit on one page above the page dots. */
    private fun rowsPerPage(): Int {
        val limit = height - host.profile.homeIndicatorZone - (width * 0.07f).toInt()
        return ((limit - ctop + cgap) / (cu + cgap)).coerceIn(3, 12)
    }

    private fun gridPage(i: Int): Page? = if (i == 0) content else extra.getOrNull(i - 1)

    private fun ensurePages(n: Int) {
        while (extra.size < n - 1) { val pg = Page(context).also { it.block = editing }; extra.add(pg); pager.addView(pg, extra.size) }
        while (extra.size > n - 1) { pager.removeView(extra.removeAt(extra.size - 1)) }
        dots.count = n + 2
        tabs.glyphs = listOf(Glyphs.G.HEART) + extra.map { Glyphs.G.GRID } + listOf(Glyphs.G.PLAY, Glyphs.G.CELLULAR)
    }

    /** First-fit packing of the enabled controls into 4-column pages, in order; a full page spills onto the next one. */
    private fun relayout() {
        if (cu <= 0) return
        val rows = rowsPerPage()
        val occ = ArrayList<Array<BooleanArray>>()
        class Slot(val c: Ctl, val page: Int, val col: Int, val row: Int)
        val slots = ArrayList<Slot>()
        for (id in enabled) {
            val c = ctls.firstOrNull { it.id == id } ?: continue
            var placed = false
            var pg = 0
            while (!placed && pg < 8) {
                if (pg >= occ.size) occ.add(Array(rows) { BooleanArray(4) })
                val o = occ[pg]
                search@ for (r in 0..rows - c.sy) for (col in 0..4 - c.sx) {
                    var free = true
                    for (dy in 0 until c.sy) for (dx in 0 until c.sx) if (o[r + dy][col + dx]) free = false
                    if (free) {
                        for (dy in 0 until c.sy) for (dx in 0 until c.sx) o[r + dy][col + dx] = true
                        slots += Slot(c, pg, col, r); placed = true; break@search
                    }
                }
                pg++
            }
        }
        ensurePages(occ.size.coerceAtLeast(1))
        val shown = HashSet<String>()
        for (sl in slots) {
            val target = gridPage(sl.page) ?: continue
            if (sl.c.view.parent !== target) { (sl.c.view.parent as? android.view.ViewGroup)?.removeView(sl.c.view); target.addView(sl.c.view, LayoutParams(0, 0)) }
            place(sl.c.view, sl.col, sl.row, sl.c.sx, sl.c.sy); shown.add(sl.c.id)
        }
        for (c in ctls) c.view.visibility = if (c.id in shown) View.VISIBLE else View.GONE
        if (editing) buildBadges()
        content.requestLayout()
    }

    // ------------------------------------------------------------------ edit mode
    private fun enterEdit() {
        if (editing || panelOpen) return
        editing = true; content.block = true; extra.forEach { it.block = true }
        plus.visibility = View.GONE; power.visibility = View.GONE; privacy.visibility = View.GONE
        editLayer.visibility = View.VISIBLE; doneBtn.visibility = View.VISIBLE; addBtn.visibility = View.VISIBLE
        buildBadges()
        pager.snapToPage(0)
    }

    private fun exitEdit() {
        if (!editing) return
        editing = false; content.block = false; extra.forEach { it.block = false }; editLayer.alpha = 1f
        hidePanelNow()
        stopJiggle(); clearBadges()
        editLayer.visibility = View.GONE; doneBtn.visibility = View.GONE; addBtn.visibility = View.GONE
        plus.visibility = View.VISIBLE; power.visibility = View.VISIBLE
        privacy.visibility = if (com.liquidos.launcher.ui.Privacy.label != null) View.VISIBLE else View.GONE
    }

    private fun clearBadges() { badges.forEach { editLayer.removeView(it) }; badges.clear() }

    private fun stopJiggle() { jiggles.forEach { it.cancel() }; jiggles.clear(); ctls.forEach { it.view.rotation = 0f } }

    private fun buildBadges() {
        clearBadges(); stopJiggle()
        val b = (cu * 0.3f).toInt()
        for (id in enabled) {
            val c = ctls.firstOrNull { it.id == id } ?: continue
            if (c.view.visibility != View.VISIBLE || c.view.parent !== gridPage(pager.currentPage)) continue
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
        val glass = ctls.map { it.view } + listOf(plus, power, connPanel, npPanel, timerPanel, bigNp, bigConn)
        glass.forEach { (it as? com.liquidos.launcher.ui.LiquidGlassView)?.accentColor = wash }
    }

    // ---- drag to reorder (edit mode)
    private var dragCtl: Ctl? = null
    private var dragStarted = false
    private var downX = 0f; private var downY = 0f
    private var offX = 0f; private var offY = 0f

    private fun ctlAt(x: Float, y: Float, skip: Ctl? = null): Ctl? = ctls.firstOrNull { c ->
        c !== skip && c.view.visibility == View.VISIBLE && c.view.parent === gridPage(pager.currentPage) &&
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
        val items = ArrayList<ControlGalleryView.Item>()
        val off = ctls.filter { it.id !in enabled && !it.id.startsWith("app:") }
        if (off.isNotEmpty()) {
            items += ControlGalleryView.Item("", "Controls", header = true)
            off.forEach { items += ControlGalleryView.Item(it.id, it.title, glyph = it.glyph) }
        }
        val apps = AppRepository.apps.values.filter { a -> "app:" + a.packageName !in enabled && a.packageName != context.packageName }
            .distinctBy { it.packageName }.sortedBy { it.label.lowercase() }
        if (apps.isNotEmpty()) {
            items += ControlGalleryView.Item("", "Apps", header = true)
            apps.forEach { items += ControlGalleryView.Item("app:" + it.packageName, it.label, icon = it.icon) }
        }
        if (items.isEmpty()) { Toast.makeText(context, "All controls are already on", Toast.LENGTH_SHORT).show(); return }
        val g = ControlGalleryView(context, items)
        g.onPick = { id ->
            if (id.startsWith("app:")) ensureAppCtl(id.removePrefix("app:"))
            enabled.add(id); saveEnabled(); hidePanel(); relayout()
        }
        val pw = (width * 0.82f).toInt()
        showPanel(addBtn, g, pw, (pw * 0.15f * (items.size + 1.2f)).toInt().coerceAtMost((height * 0.7f).toInt()))
    }

    private fun setRinger(mode: Int) {
        try { audio.ringerMode = mode } catch (_: SecurityException) { host.startIntentSafely(Intent(Settings.ACTION_NOTIFICATION_POLICY_ACCESS_SETTINGS)) }
        SystemStateMonitor.notifyChanged()
    }

    /** Long-press on Wi-Fi / Bluetooth in the connectivity panel: the networks around you / paired devices. */
    private fun radioDetail(i: Int) {
        hidePanelNow()
        when (i) {
            2 -> {
                val wm = context.applicationContext.getSystemService(Context.WIFI_SERVICE) as WifiManager
                val cur = try { wm.connectionInfo?.ssid?.trim('"') } catch (_: Exception) { null }
                val nets = try { wm.scanResults.filter { !it.SSID.isNullOrEmpty() }.groupBy { it.SSID }.map { (k, v) -> k to v.maxOf { it.level } }.sortedByDescending { it.second }.take(5) } catch (_: Exception) { emptyList() }
                val rows = ArrayList<DetailPanelView.Row>()
                if (!SystemStateMonitor.wifiEnabled) rows += DetailPanelView.Row("Wi-Fi is off", value = { "" }) { toggleConnectivity(2) }
                for ((name, lvl) in nets) rows += DetailPanelView.Row(name, value = { bars(lvl) }, checked = if (name == cur) ({ true }) else null) { host.startIntentSafely(Intent(Settings.ACTION_WIFI_SETTINGS)) }
                rows += DetailPanelView.Row("Wi-Fi Settings", value = { "›" }) { host.startIntentSafely(Intent(Settings.ACTION_WIFI_SETTINGS)) }
                showDetail(connectivity, "Wi-Fi", *rows.toTypedArray())
            }
            3 -> {
                val dev = try { BluetoothAdapter.getDefaultAdapter()?.bondedDevices?.take(5) ?: emptyList() } catch (_: Exception) { emptyList() }
                val rows = ArrayList<DetailPanelView.Row>()
                for (d in dev) rows += DetailPanelView.Row(d.name ?: d.address, value = { "Paired" }) { host.startIntentSafely(Intent(Settings.ACTION_BLUETOOTH_SETTINGS)) }
                rows += DetailPanelView.Row("Bluetooth Settings", value = { "›" }) { host.startIntentSafely(Intent(Settings.ACTION_BLUETOOTH_SETTINGS)) }
                showDetail(connectivity, "Bluetooth", *rows.toTypedArray())
            }
            else -> openRadioSettings(i)
        }
    }

    private fun bars(level: Int): String { val n = WifiManager.calculateSignalLevel(level, 4); return "▂▄▆█".take(n + 1).ifEmpty { "▂" } }

    // ---- Screen Time
    private fun openScreenTime() {
        close()
        host.startIntentSafely(Intent().setComponent(ComponentName(context, "com.liquidos.launcher.IosSettingsActivity")).putExtra("page", "screentime"))
    }

    private fun refreshScreenTime() {
        if (!com.liquidos.launcher.core.ScreenTime.hasAccess(context)) { screenTime.caption = null; return }
        com.liquidos.launcher.core.Background.io.execute {
            val t = com.liquidos.launcher.core.ScreenTime.total(com.liquidos.launcher.core.ScreenTime.day(context, 0))
            post { screenTime.caption = com.liquidos.launcher.core.ScreenTime.format(t) }
        }
    }

    private fun showScreenTimePanel() {
        val st = com.liquidos.launcher.core.ScreenTime
        if (!st.hasAccess(context)) {
            showDetail(screenTime, "Screen Time", DetailPanelView.Row("Allow Usage Access", value = { "›" }) { host.startIntentSafely(Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS)) }); return
        }
        com.liquidos.launcher.core.Background.io.execute {
            val day = st.day(context, 0)
            post {
                if (panelOpen) return@post
                val rows = ArrayList<DetailPanelView.Row>()
                rows += DetailPanelView.Row("Today", value = { st.format(st.total(day)) }) {}
                day.take(3).forEach { e -> rows += DetailPanelView.Row(st.label(context, e.pkg), value = { st.format(e.ms) }) {} }
                rows += DetailPanelView.Row("Open Screen Time", value = { "›" }) { openScreenTime() }
                showDetail(screenTime, "Screen Time", *rows.toTypedArray())
            }
        }
    }

    // ------------------------------------------------------------------ morph panels
    private fun showConnPanel() { updateRadioRows(); showPanel(connectivity, connPanel, (width * 0.8f).toInt(), (width * 0.66f).toInt()) }
    private fun showNpPanel() { updateMedia(); showPanel(nowPlaying, npPanel, (width * 0.84f).toInt(), (width * 1.05f).toInt()) }
    private fun showFocusPanel() { showPanel(dnd, focusPanel, (width * 0.82f).toInt(), (width * 0.2f * (com.liquidos.launcher.core.FocusManager.list.size + 1)).toInt()) }
    /** Generic long-press panel for tiles without a dedicated one. */
    private fun showDetail(src: View, title: String, vararg rows: DetailPanelView.Row) {
        val d = DetailPanelView(context)
        d.title = title; d.rows = rows.toList()
        d.onAction = { d.invalidate(); refresh() }
        showPanel(src, d, (width * 0.78f).toInt(), (width * 0.2f * (rows.size + 1.2f)).toInt())
    }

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
        panelSpring.spring = Springs.force(Springs.MORPH)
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
        pager.alpha = c; dots.alpha = c; tabs.alpha = c; privacy.alpha = c
        pager.translationY = -(1f - p) * height * 0.1f
        val s = 0.92f + 0.08f * c
        pager.scaleX = s; pager.scaleY = s
        pager.pivotX = width.toFloat(); pager.pivotY = 0f
    }

    override fun onWillOpen() {
        SystemStateMonitor.add(this)
        com.liquidos.launcher.core.FocusManager.add(focusListener)
        LauncherNotificationService.add(mediaListener)
        LiveActivities.add(liveListener)
        ScreenRecordService.add(recordListener)
        updateStopwatch()
        refreshScreenTime()
        SystemStateMonitor.refreshRadios()
        loadEnabled(); relayout(); applyTint()
        pager.snapToPage(0, animate = false)
        refresh()
        updateMedia()
        timer.active = LiveActivities.timerActive
        val cur = try { Settings.System.getInt(context.contentResolver, Settings.System.SCREEN_BRIGHTNESS) } catch (_: Exception) { 128 }
        brightness.value = cur / 255f
        volume.value = com.liquidos.launcher.ui.VolumeControl.level(audio)
    }

    override fun onClosed() {
        exitEdit(); hidePanelNow()
        SystemStateMonitor.remove(this)
        com.liquidos.launcher.core.FocusManager.remove(focusListener)
        LauncherNotificationService.remove(mediaListener)
        LiveActivities.remove(liveListener)
        ScreenRecordService.remove(recordListener)
        removeCallbacks(stopwatchTick)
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

    private fun nextAlarmText(): String {
        val a = (context.getSystemService(Context.ALARM_SERVICE) as android.app.AlarmManager).nextAlarmClock ?: return "None"
        return android.text.format.DateFormat.format(if (android.text.format.DateFormat.is24HourFormat(context)) "EEE H:mm" else "EEE h:mm a", a.triggerTime).toString()
    }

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
        dnd.active = com.liquidos.launcher.core.FocusManager.activeId != null
        silent.active = s.ringerSilent
        darkMode.active = Prefs.isDarkNow()
        haptics.active = Prefs.hapticsEnabled
        lowPower.active = s.powerSave
        saver.active = Prefs.saverActive
        screenRecord.active = ScreenRecordService.recording
        updateAlarm()
        carrier.text = if (s.airplaneOn) "Airplane Mode" else s.carrier.ifEmpty { if (s.hasSim) "" else "No SIM" }
        status.invalidate()
    }

    private fun updateRadioRows() {
        val s = SystemStateMonitor
        for (v in listOf(bigConn, connPanel)) {
            v.rows[0].on = s.airplaneOn; v.rows[1].on = s.mobileDataOn && !s.airplaneOn; v.rows[2].on = s.wifiEnabled; v.rows[3].on = s.bluetoothOn
            v.invalidate()
        }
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
            else -> Settings.ACTION_BLUETOOTH_SETTINGS
        }))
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
        }
        postDelayed({ SystemStateMonitor.notifyChanged() }, 700)
    }

    private val torchOff = Runnable {
        val id = SystemStateMonitor.torchCameraId
        if (id != null && SystemStateMonitor.torchOn) try { (context.getSystemService(Context.CAMERA_SERVICE) as CameraManager).setTorchMode(id, false) } catch (_: Exception) { }
    }

    private fun toggleTorch() {
        val id = SystemStateMonitor.torchCameraId
        if (id == null) { Toast.makeText(context, "No flashlight", Toast.LENGTH_SHORT).show(); return }
        try {
            val turningOn = !SystemStateMonitor.torchOn
            (context.getSystemService(Context.CAMERA_SERVICE) as CameraManager).setTorchMode(id, turningOn)
            Haptics.tick(flashlight)
            removeCallbacks(torchOff)
            if (turningOn && Prefs.getBool("torch_auto_off", false)) postDelayed(torchOff, 5 * 60_000L)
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
