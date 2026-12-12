package com.liquidos.launcher

import android.Manifest
import android.annotation.SuppressLint
import android.app.Activity
import android.app.KeyguardManager
import android.content.ActivityNotFoundException
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.os.Bundle
import android.provider.Settings
import android.app.admin.DevicePolicyManager
import android.graphics.RectF
import android.media.AudioManager
import android.view.KeyEvent
import android.view.WindowInsets
import android.view.View
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.Toast
import com.liquidos.launcher.core.AppInfo
import com.liquidos.launcher.core.AppRepository
import com.liquidos.launcher.core.DeviceProfile
import com.liquidos.launcher.core.GlassEngine
import com.liquidos.launcher.core.IosIconPackManager
import com.liquidos.launcher.core.LauncherNotificationService
import com.liquidos.launcher.core.Prefs
import com.liquidos.launcher.core.WeatherRepository
import com.liquidos.launcher.overlay.ActionSheetOverlay
import com.liquidos.launcher.overlay.AlertOverlay
import com.liquidos.launcher.overlay.SiriOverlay
import com.liquidos.launcher.overlay.AppLibraryOverlay
import com.liquidos.launcher.overlay.AppSwitcherOverlay
import com.liquidos.launcher.overlay.ControlCenterOverlay
import com.liquidos.launcher.overlay.EmergencyOverlay
import com.liquidos.launcher.overlay.FolderOverlay
import com.liquidos.launcher.overlay.LockScreenOverlay
import com.liquidos.launcher.overlay.OverlayHost
import com.liquidos.launcher.overlay.SpotlightOverlay
import com.liquidos.launcher.overlay.SystemOverlay
import com.liquidos.launcher.ui.GestureRootLayout
import com.liquidos.launcher.ui.Haptics
import com.liquidos.launcher.ui.HomeIndicatorView
import com.liquidos.launcher.ui.HomePagerAdapter
import com.liquidos.launcher.ui.HomePagerView
import com.liquidos.launcher.ui.HomeScreenController
import com.liquidos.launcher.ui.IconGridLayout
import com.liquidos.launcher.ui.LiquidGlassView
import com.liquidos.launcher.ui.PageIndicatorView
import com.liquidos.launcher.ui.StatusBarView
import com.liquidos.launcher.ui.invalidateGlass
import com.liquidos.launcher.ui.spring
import com.liquidos.launcher.ui.widgets.CalendarRepository
import com.liquidos.launcher.ui.widgets.WidgetActions
import java.util.Calendar

/**
 * The iOS home "SpringBoard": immersive host window, system-gesture router, Home/Back interceptor
 * and owner of every system overlay. Plain android.app.Activity (no AppCompat) to keep RAM low.
 */
class MainActivity : Activity(), OverlayHost, GestureRootLayout.Router, WidgetActions {

    override lateinit var profile: DeviceProfile
    private lateinit var root: GestureRootLayout
    private lateinit var homeContent: FrameLayout
    private lateinit var statusBar: StatusBarView
    private lateinit var island: View
    private lateinit var volumeHud: com.liquidos.launcher.ui.VolumeHudView
    private lateinit var pager: HomePagerView
    private lateinit var indicator: PageIndicatorView
    private lateinit var dockGlass: LiquidGlassView
    private lateinit var dockGrid: IconGridLayout
    private lateinit var homeIndicator: HomeIndicatorView
    private lateinit var overlayLayer: FrameLayout
    private lateinit var dragLayer: FrameLayout
    private lateinit var jiggleBar: View
    private lateinit var controller: HomeScreenController
    private lateinit var adapter: HomePagerAdapter

    private lateinit var zoomView: com.liquidos.launcher.ui.AppZoomView
    /** Where the last app was launched from, so returning to Home can shrink back into the same icon. */
    private var zoomBackRect: RectF? = null
    private var zoomBackIcon: android.graphics.Bitmap? = null
    private var zoomBackAt = 0L
    private val standBy by lazy { com.liquidos.launcher.ui.StandByView(this).also { root.addView(it, android.widget.FrameLayout.LayoutParams(-1, -1)) } }
    private val openOverlays = LinkedHashSet<SystemOverlay>()
    private var lastDay = -1

    // Overlays are created lazily so cold start and idle RAM stay minimal.
    private val controlCenter by lazy { addOverlay(ControlCenterOverlay(this, this)) }
    private val lockScreen by lazy { addOverlay(LockScreenOverlay(this, this)) }
    private val spotlight by lazy { addOverlay(SpotlightOverlay(this, this)) }
    private val folder by lazy { addOverlay(FolderOverlay(this, this)) }
    private val appLibrary by lazy { addOverlay(AppLibraryOverlay(this, this) { folder }) }
    private val switcher by lazy { addOverlay(AppSwitcherOverlay(this, this)) }
    private val siri by lazy { addOverlay(SiriOverlay(this, this)) }
    private val emergency by lazy { addOverlay(EmergencyOverlay(this, this)) }
    private val alert by lazy { addOverlay(AlertOverlay(this, this)) }
    private val sheet by lazy { addOverlay(ActionSheetOverlay(this, this)) }

    private val prefListener: (String) -> Unit = { key ->
        when (key) {
            Prefs.KEY_GRID, "labels" -> { applyProfile(); AppRepository.onGridChanged() }
            Prefs.KEY_LOCK -> setShowWhenLocked(Prefs.lockScreenEnabled)
            Prefs.KEY_HIDDEN, "badge_style", "badge_off" -> adapter.refreshAll()
            "dark_mode", "auto_appearance", "home_dim", "home_blur", "parallax", "a11y_motion" -> applyAppearance()
        }
    }
    private val notifListener: () -> Unit = { adapter.refreshAll() }

    private val screenReceiver = object : BroadcastReceiver() {
        override fun onReceive(c: Context, i: Intent) {
            when (i.action) {
                Intent.ACTION_SCREEN_OFF -> onScreenOff()
                Intent.ACTION_USER_PRESENT -> if (lockScreen.isOpen && lockScreen.locked) lockScreen.playFaceId(true)
                Intent.ACTION_SCREEN_ON -> if (lockScreen.isOpen && lockScreen.locked) {
                    lockScreen.onScreenOn()
                    if (!isKeyguardSecure()) lockScreen.playFaceId(true)
                }
            }
        }
    }

    // =================================================================== lifecycle
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_FULLSCREEN or WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS)
        window.attributes = window.attributes.apply {
            layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
        }
        setShowWhenLocked(Prefs.lockScreenEnabled)
        setContentView(R.layout.activity_main)
        com.liquidos.launcher.core.Prompter.impl = { title, message, initial, done -> alert.showText(title, message, initial, done) }
        hideSystemUi()

        root = findViewById(R.id.root)
        run {   // Silent Mode HUD + privacy dot, above everything
            val pr = DeviceProfile(this, Prefs.gridCols)
            val hh = (pr.screenW * 0.085f).toInt()
            val hud = com.liquidos.launcher.ui.SilentHudView(this)
            root.addView(hud, android.widget.FrameLayout.LayoutParams(hud.desiredWidth(hh), hh, android.view.Gravity.TOP or android.view.Gravity.CENTER_HORIZONTAL).apply { topMargin = pr.statusBarH + (pr.screenW * 0.02f).toInt() })
            hud.elevation = 90f * resources.displayMetrics.density
            val dot = com.liquidos.launcher.ui.PrivacyDotView(this)
            val ds = (pr.screenW * 0.02f).toInt().coerceAtLeast(6)
            root.addView(dot, android.widget.FrameLayout.LayoutParams(ds, ds, android.view.Gravity.TOP or android.view.Gravity.END).apply { topMargin = (pr.statusBarH * 0.2f).toInt(); rightMargin = (pr.screenW * 0.015f).toInt() })
            dot.elevation = 91f * resources.displayMetrics.density
        }
        homeContent = findViewById(R.id.home_content)
        statusBar = findViewById(R.id.status_bar)
        dockGlass = findViewById(R.id.dock)
        homeIndicator = findViewById(R.id.home_indicator)
        overlayLayer = findViewById(R.id.overlay_layer)
        island = com.liquidos.launcher.ui.IslandView(this).also { iv -> iv.suppressWhen = { openOverlays.any { it is LockScreenOverlay && it.locked } } }
        (overlayLayer.parent as FrameLayout).addView(island, FrameLayout.LayoutParams(-1, 10))
        zoomView = com.liquidos.launcher.ui.AppZoomView(this)
        (overlayLayer.parent as FrameLayout).addView(zoomView, FrameLayout.LayoutParams(-1, -1))
        volumeHud = com.liquidos.launcher.ui.VolumeHudView(this)
        (overlayLayer.parent as FrameLayout).addView(volumeHud, FrameLayout.LayoutParams(10, 10))
        dragLayer = findViewById(R.id.drag_layer)
        jiggleBar = findViewById(R.id.jiggle_bar)
        // Line the Dynamic Island up with the real camera hole
        root.setOnApplyWindowInsetsListener { _, insets ->
            val rect = insets.displayCutout?.boundingRects?.firstOrNull { it.top <= 1 }
            val next = rect?.let { RectF(it) }
            if (next != com.liquidos.launcher.ui.Island.cutout) {
                com.liquidos.launcher.ui.Island.cutout = next
                root.post { if (::controller.isInitialized && ::adapter.isInitialized) applyProfile(); island.invalidate() }
            }
            insets
        }

        pager = HomePagerView(this)
        findViewById<FrameLayout>(R.id.pager_container).addView(pager, FrameLayout.LayoutParams(-1, -1))
        indicator = PageIndicatorView(this)
        findViewById<FrameLayout>(R.id.indicator_container).addView(indicator, FrameLayout.LayoutParams(-1, -1))
        indicator.setOnClickListener { if (!controller.jiggling) spotlight.open() }
        dockGrid = IconGridLayout(this, isDock = true)
        dockGlass.addView(dockGrid, FrameLayout.LayoutParams(-1, -1))

        profile = DeviceProfile(this, Prefs.gridCols)
        GlassEngine.setScreenSize(profile.screenW, profile.screenH)

        controller = HomeScreenController(this, pager, dockGlass, dockGrid, dragLayer, indicator, jiggleBar,
            { folder }, { sheet }, { appLibrary.open() })
        adapter = HomePagerAdapter(this, pager, dockGrid, controller, controller, this)
        controller.adapter = adapter
        pager.listener = controller
        controller.onJiggleChanged = { on -> statusBar.animate().alpha(if (on) 0f else 1f).setDuration(150).start() }
        root.router = this
        findViewById<View>(R.id.jiggle_done).setOnClickListener { controller.exitJiggle() }
        findViewById<View>(R.id.jiggle_add).setOnClickListener { controller.showWidgetGallery() }

        applyProfile()
        root.requestApplyInsets()
        AppRepository.add(controller)
        AppRepository.load(profile.iconSize.coerceAtLeast(profile.dockIconSize))
        Prefs.addListener(prefListener)
        LauncherNotificationService.add(notifListener)
        com.liquidos.launcher.core.FocusManager.add(notifListener)

        registerReceiver(screenReceiver, IntentFilter().apply {
            addAction(Intent.ACTION_SCREEN_OFF); addAction(Intent.ACTION_SCREEN_ON); addAction(Intent.ACTION_USER_PRESENT)
        })
        lastDay = Calendar.getInstance().get(Calendar.DAY_OF_YEAR)
    }

    override fun onDestroy() {
        try { unregisterReceiver(screenReceiver) } catch (_: Exception) { }
        AppRepository.remove(controller)
        Prefs.removeListener(prefListener)
        LauncherNotificationService.remove(notifListener)
        com.liquidos.launcher.core.FocusManager.remove(notifListener)
        super.onDestroy()
    }

    override fun onPause() {
        super.onPause()
        if (Prefs.standBy) standBy.setActive(false)
        controller.setBackground(true)
        zoomView.hideNow()      // the app's window now covers us; nothing of the launch zoom should linger
    }

    /** Returning from an app we zoomed open: shrink the full-screen colour back into its icon while Home eases in. */
    private fun playZoomBack() {
        val r = zoomBackRect ?: return
        val fresh = android.os.SystemClock.uptimeMillis() - zoomBackAt < 15 * 60_000L
        zoomBackRect = null
        if (!fresh || Prefs.reduceMotion || openOverlays.any { it is LockScreenOverlay && it.locked }) return
        zoomView.close(r, zoomBackIcon)
        homeContent.scaleX = 0.95f; homeContent.scaleY = 0.95f
        homeContent.spring(androidx.dynamicanimation.animation.DynamicAnimation.SCALE_X, 1f, com.liquidos.launcher.ui.Springs.APP_CLOSE)
        homeContent.spring(androidx.dynamicanimation.animation.DynamicAnimation.SCALE_Y, 1f, com.liquidos.launcher.ui.Springs.APP_CLOSE)
    }

    override fun onResume() {
        super.onResume()
        hideSystemUi()
        controller.setBackground(false)
        if (Prefs.standBy) standBy.setActive(true)
        playZoomBack()
        applyAppearance()
        WeatherRepository.refresh(this)
        val day = Calendar.getInstance().get(Calendar.DAY_OF_YEAR)
        if (day != lastDay) { lastDay = day; AppRepository.refreshDynamicIcons() }
        AppRepository.refreshIconStyleIfNeeded()
        com.liquidos.launcher.core.FocusManager.evaluate()
        if (Prefs.lockScreenEnabled && isKeyguardLocked() && !lockScreen.isOpen) lockScreen.lock()
        root.invalidateGlass()
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) hideSystemUi()
        else if (Prefs.blockSystemShade && !isFinishing) collapseSystemShade()
    }

    /** Home button while already home (singleTask → onNewIntent). */
    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        if (Intent.ACTION_MAIN == intent.action && intent.hasCategory(Intent.CATEGORY_HOME)) goHome(animated = hasWindowFocus())
        when (intent.getStringExtra("open_overlay")) {
            "sos" -> { intent.removeExtra("open_overlay"); root.post { openOverlay("sos") } }
            "emergency" -> { intent.removeExtra("open_overlay"); root.post { openOverlay("emergency") } }
        }
    }

    @Deprecated("Back is mapped to iOS dismissal semantics")
    override fun onBackPressed() {
        // Never finish(): the home screen has nowhere to go "back" to.
        val top = topOverlay()
        when {
            top != null -> top.onBackPressed()
            controller.jiggling -> controller.exitJiggle()
            pager.currentPage != 0 -> pager.snapToPage(0)
        }
    }

    override fun onKeyDown(keyCode: Int, event: KeyEvent): Boolean {
        if (keyCode == KeyEvent.KEYCODE_MENU) { if (!controller.jiggling) controller.enterJiggle() else controller.exitJiggle(); return true }
        if (keyCode == KeyEvent.KEYCODE_SEARCH) { spotlight.open(); return true }
        if (event.repeatCount == 0 && (keyCode == KeyEvent.KEYCODE_VOLUME_UP || keyCode == KeyEvent.KEYCODE_VOLUME_DOWN)) trackSosHold(keyCode, true)
        if (keyCode == KeyEvent.KEYCODE_VOLUME_UP || keyCode == KeyEvent.KEYCODE_VOLUME_DOWN) { adjustVolume(if (keyCode == KeyEvent.KEYCODE_VOLUME_UP) AudioManager.ADJUST_RAISE else AudioManager.ADJUST_LOWER); return true }
        if (keyCode == KeyEvent.KEYCODE_VOLUME_MUTE) { adjustVolume(AudioManager.ADJUST_TOGGLE_MUTE); return true }
        return super.onKeyDown(keyCode, event)
    }

    // Emergency SOS: hold Volume Up and Volume Down together for two seconds (while the Home Screen is in front)
    private var volUpHeld = false
    private var volDownHeld = false
    private val sosHold = Runnable { if (volUpHeld && volDownHeld && Prefs.sosHoldVolume) { Haptics.heavy(root); openOverlay("sos") } }
    private fun trackSosHold(keyCode: Int, down: Boolean) {
        if (keyCode == KeyEvent.KEYCODE_VOLUME_UP) volUpHeld = down else volDownHeld = down
        root.removeCallbacks(sosHold)
        if (down && volUpHeld && volDownHeld) root.postDelayed(sosHold, 2000)
    }

    override fun onKeyUp(keyCode: Int, event: KeyEvent): Boolean {
        if (keyCode == KeyEvent.KEYCODE_VOLUME_UP || keyCode == KeyEvent.KEYCODE_VOLUME_DOWN) trackSosHold(keyCode, false)
        if (keyCode == KeyEvent.KEYCODE_VOLUME_UP || keyCode == KeyEvent.KEYCODE_VOLUME_DOWN || keyCode == KeyEvent.KEYCODE_VOLUME_MUTE) return true
        return super.onKeyUp(keyCode, event)
    }

    private var hudStream = AudioManager.STREAM_MUSIC

    /** Volume keys drive the iOS-style HUD instead of Android's volume panel; the HUD itself is draggable. */
    private fun adjustVolume(direction: Int) {
        val am = getSystemService(Context.AUDIO_SERVICE) as AudioManager
        hudStream = com.liquidos.launcher.ui.VolumeControl.stream(am)
        try { am.adjustStreamVolume(hudStream, direction, 0) } catch (_: SecurityException) {
            hudStream = AudioManager.STREAM_MUSIC
            am.adjustStreamVolume(hudStream, direction, 0)
        }
        volumeHud.onLevel = { v -> com.liquidos.launcher.ui.VolumeControl.set(am, hudStream, v) }
        volumeHud.show(com.liquidos.launcher.ui.VolumeControl.level(am, hudStream))
    }

    // =================================================================== layout
    private fun applyProfile() {
        profile = DeviceProfile(this, Prefs.gridCols)
        val p = profile
        fun lp(v: View, block: FrameLayout.LayoutParams.() -> Unit) {
            val l = v.layoutParams as FrameLayout.LayoutParams; l.block(); v.layoutParams = l
        }
        lp(statusBar) { height = p.statusBarH; gravity = android.view.Gravity.TOP }
        lp(island) { height = p.statusBarH; gravity = android.view.Gravity.TOP }
        lp(jiggleBar) { height = p.statusBarH; topMargin = 0 }
        // "+" and "Done" take the place of the clock / indicators, centred in the two ears beside the island
        val ear = (p.screenW * 0.1875f).toInt()
        val btn = (p.statusBarH * 0.62f).toInt()
        findViewById<View>(R.id.jiggle_add).let { v ->
            val l = v.layoutParams as FrameLayout.LayoutParams
            l.width = btn; l.height = btn; l.marginStart = ear - btn / 2; v.layoutParams = l
        }
        findViewById<View>(R.id.jiggle_done).let { v ->
            val l = v.layoutParams as FrameLayout.LayoutParams
            l.width = (btn * 2.3f).toInt(); l.height = btn; l.marginEnd = ear - l.width / 2; v.layoutParams = l
            (v as? android.view.ViewGroup)?.getChildAt(0)?.let { (it as? android.widget.TextView)?.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX, btn * 0.46f) }
        }
        lp(volumeHud) {
            width = (p.screenW * 0.115f).toInt(); height = (p.screenW * 0.46f).toInt()
            leftMargin = (p.screenW * 0.035f).toInt(); topMargin = (p.statusBarH * 2.2f).toInt(); gravity = android.view.Gravity.TOP or android.view.Gravity.START
        }
        lp(findViewById(R.id.pager_container)) { height = p.cellH * p.rows; topMargin = p.gridTop }
        val dockBottom = p.dockBottom
        lp(dockGlass) {
            height = p.dockH; width = p.screenW - p.dockSideMargin * 2
            bottomMargin = dockBottom; gravity = android.view.Gravity.BOTTOM or android.view.Gravity.CENTER_HORIZONTAL
        }
        dockGlass.cornerRadius = p.dockCorner
        dockGlass.tintScale = 0.6f   // clearer, lighter dock like iOS 26
        dockGlass.setPadding(p.sidePadding / 2, 0, p.sidePadding / 2, 0)
        // the Search pill / page dots sit fully above the dock, never under it
        val dockTop = p.screenH - dockBottom - p.dockH
        val indH = maxOf(p.pageDotsH, (p.screenW * 0.075f).toInt())
        lp(findViewById(R.id.indicator_container)) {
            height = indH; topMargin = dockTop - indH - (p.screenW * 0.012f).toInt()
        }
        indicator.dotSize = p.pageDotSize.toFloat()
        lp(homeIndicator) { height = p.homeIndicatorZone; gravity = android.view.Gravity.BOTTOM }
        homeIndicator.pillWidth = p.homeIndicatorW.toFloat(); homeIndicator.pillHeight = p.homeIndicatorH.toFloat()
        homeIndicator.bottomGap = p.homeIndicatorBottom.toFloat()
        adapter.applyProfile(p)
        if (AppRepository.loaded) { adapter.bind(AppRepository.model, false); adapter.refreshAll() }
    }

    @Suppress("DEPRECATION")
    private fun applyAppearance() {
        findViewById<com.liquidos.launcher.ui.WallpaperView>(R.id.wallpaper)?.let { w ->
            w.parallax = true
            w.blurred = Prefs.homeBlur
            w.dim = maxOf(if (Prefs.isDarkNow()) 0.32f else 0f, Prefs.homeDim)
        }
    }

    private fun hideSystemUi() {
        if (android.os.Build.VERSION.SDK_INT >= 30) {
            window.insetsController?.let {
                it.hide(WindowInsets.Type.systemBars())
                it.systemBarsBehavior = android.view.WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            }
        }
        window.decorView.systemUiVisibility = (View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
            or View.SYSTEM_UI_FLAG_FULLSCREEN
            or View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
            or View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
            or View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
            or View.SYSTEM_UI_FLAG_LAYOUT_STABLE)
    }

    /** Pulls the Android notification shade straight back up (EXPAND_STATUS_BAR permission). */
    @SuppressLint("WrongConstant", "PrivateApi")
    private fun collapseSystemShade() {
        try {
            val sbs = getSystemService("statusbar") ?: return
            Class.forName("android.app.StatusBarManager").getMethod("collapsePanels").invoke(sbs)
        } catch (_: Throwable) { }
    }

    // =================================================================== overlays
    private fun <T : SystemOverlay> addOverlay(o: T): T {
        // keep overlays ordered by zLevel inside the overlay layer
        var index = overlayLayer.childCount
        for (i in 0 until overlayLayer.childCount) {
            val c = overlayLayer.getChildAt(i) as? SystemOverlay ?: continue
            if (c.zLevel > o.zLevel) { index = i; break }
        }
        overlayLayer.addView(o, index, FrameLayout.LayoutParams(-1, -1))
        return o
    }

    private fun topOverlay(): SystemOverlay? = openOverlays.maxByOrNull { it.zLevel * 100 + openOverlays.indexOf(it) }

    override fun onOverlayOpened(o: SystemOverlay) {
        openOverlays.add(o)
        (island as? com.liquidos.launcher.ui.IslandView)?.refresh()
        if (o !is ActionSheetOverlay && o !is FolderOverlay) controller.exitJiggle()
    }

    override fun onOverlayClosed(o: SystemOverlay) { openOverlays.remove(o); hideSystemUi(); (island as? com.liquidos.launcher.ui.IslandView)?.refresh() }

    override fun showActionSheet(title: String?, actions: List<ActionSheetOverlay.Action>) { sheet.show(title, actions) }

    override fun openOverlay(kind: String) {
        when (kind) {
            "control" -> controlCenter.open()
            "spotlight" -> spotlight.open()
            "library" -> appLibrary.open()
            "switcher" -> switcher.open()
            "siri" -> siri.listen()
            "lock" -> lockDevice()
            "emergency" -> emergency.showDialer(fromLock = lockScreen.isOpen && lockScreen.locked)
            "sos" -> emergency.showSos()
        }
    }

    /** Really locks the phone (screen off + Android's own lock) via device-admin lockNow; asks for it once. */
    private fun lockDevice() {
        val dpm = getSystemService(Context.DEVICE_POLICY_SERVICE) as DevicePolicyManager
        val admin = android.content.ComponentName(this, com.liquidos.launcher.core.LockAdminReceiver::class.java)
        if (dpm.isAdminActive(admin)) { dpm.lockNow(); return }
        Toast.makeText(this, "Allow Liquid Home as a device admin so it can lock your phone", Toast.LENGTH_LONG).show()
        try {
            startActivity(Intent(DevicePolicyManager.ACTION_ADD_DEVICE_ADMIN)
                .putExtra(DevicePolicyManager.EXTRA_DEVICE_ADMIN, admin)
                .putExtra(DevicePolicyManager.EXTRA_ADD_EXPLANATION, "Only used to lock the screen when you tap the lock button."))
        } catch (_: Exception) { lockScreen.open() }
    }

    private fun goHome(animated: Boolean) {
        val wasSomething = openOverlays.isNotEmpty() || controller.jiggling
        openOverlays.toList().forEach { if (it is LockScreenOverlay && it.locked) return@forEach; if (animated) it.close() else it.closeImmediately() }
        controller.exitJiggle()
        if (!wasSomething && pager.currentPage != 0) pager.snapToPage(0, animate = animated)
    }

    private fun onScreenOff() {
        com.liquidos.launcher.core.Sounds.lock()
        zoomBackRect = null
        openOverlays.toList().forEach { if (it !is LockScreenOverlay) it.closeImmediately() }
        controller.exitJiggle()
        pager.snapToPage(0, animate = false)
        if (Prefs.lockScreenEnabled) lockScreen.lock()
    }

    // =================================================================== OverlayHost
    override fun launch(app: AppInfo, from: View?) {
        // Remember what the launcher looked like when this app was opened, for its App Switcher card.
        // Skipped when launching from the switcher itself (it would only capture the switcher).
        if (openOverlays.none { it is AppSwitcherOverlay }) com.liquidos.launcher.core.SwitcherSnapshots.capture(root, app.key)
        if (from != null && from.width > 0 && !Prefs.reduceMotion) {
            // our own zoom: the icon grows to full screen, the app starts underneath, and on return it shrinks back
            val l = IntArray(2); from.getLocationOnScreen(l)
            val r = RectF(l[0].toFloat(), l[1].toFloat(), (l[0] + from.width).toFloat(), (l[1] + from.height).toFloat())
            zoomBackRect = r; zoomBackIcon = app.icon; zoomBackAt = android.os.SystemClock.uptimeMillis()
            zoomView.open(r, app.icon)
            root.postDelayed({ AppRepository.launch(this, app, from, systemAnimation = false) }, 90)
        } else AppRepository.launch(this, app, from)
    }

    override fun startIntentSafely(intent: Intent) {
        try { startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
        catch (e: ActivityNotFoundException) { Toast.makeText(this, "Not available on this device", Toast.LENGTH_SHORT).show() }
        catch (e: SecurityException) { Toast.makeText(this, "Not allowed", Toast.LENGTH_SHORT).show() }
    }

    override fun requestPermission(permission: String) { requestPermissions(arrayOf(permission), 7) }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (grantResults.any { it == PackageManager.PERMISSION_GRANTED }) {
            WeatherRepository.refresh(this, true)
            CalendarRepository.refresh(this) { root.invalidateGlass(); root.postInvalidate() }
            if (spotlight.isOpen) { spotlight.close(); spotlight.open() }
        }
    }

    override fun setWindowBrightness(value: Float) {
        window.attributes = window.attributes.apply { screenBrightness = value }
    }

    private fun isKeyguardLocked() = (getSystemService(Context.KEYGUARD_SERVICE) as KeyguardManager).isKeyguardLocked
    private fun isKeyguardSecure() = (getSystemService(Context.KEYGUARD_SERVICE) as KeyguardManager).isKeyguardSecure

    override fun requestUnlock(onResult: (Boolean) -> Unit) {
        val km = getSystemService(Context.KEYGUARD_SERVICE) as KeyguardManager
        if (!km.isKeyguardLocked) { lockScreen.playFaceId(true); onResult(true); return }
        km.requestDismissKeyguard(this, object : KeyguardManager.KeyguardDismissCallback() {
            override fun onDismissSucceeded() { lockScreen.playFaceId(true); onResult(true) }
            override fun onDismissCancelled() { onResult(false) }
            override fun onDismissError() { onResult(false) }
        })
    }

    // =================================================================== gesture router
    override fun topZoneHeight() = (profile.statusBarH * 1.4f).toInt()
    override fun bottomZoneHeight() = profile.homeIndicatorZone

    override fun beginTopGesture(rightSide: Boolean): SystemOverlay? {
        if (controller.isDragging) return null
        if (rightSide) return if (controlCenter.isOpen) null else controlCenter
        if (openOverlays.any { it !is LockScreenOverlay } || lockScreen.isOpen) return null
        return lockScreen
    }

    override fun beginSpotlightGesture(): SystemOverlay? {
        if (openOverlays.isNotEmpty() || controller.jiggling || controller.isDragging) return null
        return spotlight
    }

    override fun homeGestureAllowed() = !controller.isDragging

    override fun onHomeGestureProgress(dy: Float, armed: Boolean) {
        homeIndicator.translationY = -minOf(dy * 0.15f, profile.homeIndicatorZone.toFloat())
        val s = 1f - (dy / profile.screenH * 0.25f).coerceIn(0f, 0.12f)
        homeContent.scaleX = s; homeContent.scaleY = s
    }

    override fun onHomeGestureEnd(result: GestureRootLayout.HomeResult) {
        homeIndicator.animate().translationY(0f).setDuration(200).start()
        homeContent.animate().scaleX(1f).scaleY(1f).setDuration(220).start()
        when (result) {
            GestureRootLayout.HomeResult.HOME -> goHome(true)
            GestureRootLayout.HomeResult.SWITCHER -> { openOverlays.toList().forEach { if (!(it is LockScreenOverlay && it.locked)) it.close() }; if (!lockScreen.locked) switcher.open() }
            GestureRootLayout.HomeResult.CANCEL -> {}
        }
    }

    override fun edgeBackAvailable() = openOverlays.isNotEmpty()
    override fun onEdgeBack(): Boolean { topOverlay()?.onBackPressed(); return true }

    // =================================================================== widget actions
    private fun openByIcon(res: Int, fallback: Intent) {
        val app = AppRepository.apps.values.firstOrNull { IosIconPackManager.replacementFor(this, it.packageName, it.component.className)?.res == res }
        if (app != null) launch(app, null) else startIntentSafely(fallback)
    }

    override fun openClock() = openByIcon(R.drawable.ic_ios_clock, Intent(android.provider.AlarmClock.ACTION_SHOW_ALARMS))
    override fun openCalendar() = openByIcon(R.drawable.ic_ios_calendar,
        Intent(Intent.ACTION_VIEW).setData(android.provider.CalendarContract.CONTENT_URI.buildUpon().appendPath("time").build()))
    override fun openWeather() = openByIcon(R.drawable.ic_ios_weather, Intent(Intent.ACTION_VIEW, android.net.Uri.parse("https://open-meteo.com")))
    override fun openBattery() = startIntentSafely(Intent(Intent.ACTION_POWER_USAGE_SUMMARY))
    override fun requestWeatherPermission() = requestPermission(Manifest.permission.ACCESS_COARSE_LOCATION)
    override fun requestCalendarPermission() = requestPermission(Manifest.permission.READ_CALENDAR)
    override fun requestPhotosPermission() = requestPermission(Manifest.permission.READ_EXTERNAL_STORAGE)

    @Suppress("unused")
    private fun openAndroidSettings() = startIntentSafely(Intent(Settings.ACTION_SETTINGS))
}
