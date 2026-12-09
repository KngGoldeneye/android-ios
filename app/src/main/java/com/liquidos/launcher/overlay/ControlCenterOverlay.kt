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
import android.view.Gravity
import android.view.View
import android.widget.TextView
import android.widget.Toast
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
 */
class ControlCenterOverlay(context: Context, host: OverlayHost) : SystemOverlay(context, host), SystemStateMonitor.Listener {

    override val dismissDirection = Dismiss.UP
    override val zLevel = 3

    private val backdrop = WallpaperView(context).apply { blurred = true; dim = 0.28f }
    private val content = android.widget.FrameLayout(context).apply { clipChildren = false }
    private val status = StatusBarView(context)
    private val carrier = TextView(context)
    private val connectivity = ConnectivityModule(context)
    private val nowPlaying = NowPlayingModule(context)
    private val rotation = CcButton(context, Glyphs.G.ROTATION_LOCK, 0xFFFFFFFF.toInt(), 0xFFFF3B30.toInt())
    private val mirror = CcButton(context, Glyphs.G.MIRROR)
    private val qr = CcButton(context, Glyphs.G.QR)
    private val silent = CcButton(context, Glyphs.G.BELL, 0xFFFFFFFF.toInt(), 0xFF1C1C1E.toInt())
    private val brightness = GlassSlider(context, Glyphs.G.SUN, 0xFFFFB800.toInt())
    private val volume = GlassSlider(context, Glyphs.G.SPEAKER, 0xFF0A84FF.toInt())
    private val flashlight = CcButton(context, Glyphs.G.FLASHLIGHT, 0xFFFFFFFF.toInt(), 0xFF1C1C1E.toInt())
    private val timer = CcButton(context, Glyphs.G.TIMER)
    private val calculator = CcButton(context, Glyphs.G.CALCULATOR)
    private val camera = CcButton(context, Glyphs.G.CAMERA)
    private val dnd = com.liquidos.launcher.ui.FocusTile(context)
    private val settings = CcButton(context, Glyphs.G.PLUS)
    private val power = CcButton(context, Glyphs.G.POWER)
    private val audio = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
    private var askedWriteSettings = false
    private val mediaListener: () -> Unit = { updateMedia() }

    init {
        addView(backdrop, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
        addView(content, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
        carrier.setTextColor(0xFFFFFFFF.toInt()); carrier.typeface = Fonts.medium
        carrier.textSize = 11f
        listOf(status, carrier, connectivity, nowPlaying, rotation, silent, mirror, qr, brightness, volume, flashlight, timer, calculator, camera, dnd, settings, power)
            .forEach { content.addView(it, LayoutParams(0, 0)) }
        listOf(settings, power).forEach { it.circle = true }
        // iOS 26/27 look: round glass buttons; Calculator is red, Camera blue, Rotation Lock turns green when on
        listOf(rotation, silent, mirror, qr, flashlight, timer, calculator, camera).forEach { it.circle = true; it.glyphScale = 0.46f }
        calculator.baseColor = 0xFFFF3B30.toInt(); camera.baseColor = 0xFF0A84FF.toInt()
        rotation.let { }

        connectivity.onTap = { i -> toggleConnectivity(i) }
        connectivity.onLongPress = { i ->
            host.startIntentSafely(Intent(when (i) {
                0 -> Settings.ACTION_AIRPLANE_MODE_SETTINGS
                1 -> Settings.ACTION_DATA_ROAMING_SETTINGS
                2 -> Settings.ACTION_WIFI_SETTINGS
                else -> Settings.ACTION_BLUETOOTH_SETTINGS
            }))
        }
        brightness.onChange = { v, done -> setBrightness(v, done) }
        volume.onChange = { v, _ -> com.liquidos.launcher.ui.VolumeControl.set(audio, com.liquidos.launcher.ui.VolumeControl.stream(audio), v) }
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
        calculator.setOnClickListener { openApp(R.drawable.ic_ios_calculator, Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_APP_CALCULATOR)) }
        camera.setOnClickListener { openApp(R.drawable.ic_ios_camera, Intent(MediaStore.INTENT_ACTION_STILL_IMAGE_CAMERA)) }
        settings.setOnClickListener {
            close()
            host.startIntentSafely(Intent().setComponent(ComponentName(context, "com.liquidos.launcher.IosSettingsActivity")))
        }
        nowPlaying.onPlayPause = { LauncherNotificationService.playPause(context); postDelayed({ updateMedia() }, 250) }
        nowPlaying.onNext = { LauncherNotificationService.next(context) }
        nowPlaying.onPrev = { LauncherNotificationService.previous(context) }
        nowPlaying.onOpen = {
            if (!LauncherNotificationService.isEnabled(context)) {
                Toast.makeText(context, "Allow Notification access to show Now Playing", Toast.LENGTH_LONG).show()
                host.startIntentSafely(Intent("android.settings.ACTION_NOTIFICATION_LISTENER_SETTINGS"))
            }
        }
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        val pr = host.profile
        val margin = (w * 0.075f).toInt()
        val gap = (w * 0.04f).toInt()
        val u = (w - margin * 2 - gap * 3) / 4
        val top = (pr.statusBarH * 2.6f).toInt()
        fun place(v: View, col: Int, row: Int, sx: Int, sy: Int, yOff: Int = 0) {
            val lp = v.layoutParams as LayoutParams
            lp.width = u * sx + gap * (sx - 1); lp.height = u * sy + gap * (sy - 1)
            lp.leftMargin = margin + col * (u + gap); lp.topMargin = top + row * (u + gap) + yOff
            lp.gravity = Gravity.TOP or Gravity.START
            v.layoutParams = lp
        }
        (status.layoutParams as LayoutParams).apply { width = w; height = pr.statusBarH; topMargin = (pr.statusBarH * 0.9f).toInt() }
        (carrier.layoutParams as LayoutParams).apply { width = w / 2; height = pr.statusBarH; leftMargin = margin; topMargin = (pr.statusBarH * 0.9f).toInt() }
        carrier.gravity = Gravity.CENTER_VERTICAL
        status.showClock = false
        place(connectivity, 0, 0, 2, 2)
        place(nowPlaying, 2, 0, 2, 2)
        place(rotation, 0, 2, 1, 1)
        place(silent, 1, 2, 1, 1)
        place(dnd, 0, 3, 2, 1)
        place(brightness, 2, 2, 1, 2)
        place(volume, 3, 2, 1, 2)
        place(flashlight, 0, 4, 1, 1)
        place(timer, 1, 4, 1, 1)
        place(calculator, 2, 4, 1, 1)
        place(camera, 3, 4, 1, 1)
        place(mirror, 0, 5, 1, 1)
        place(qr, 1, 5, 1, 1)
        // top bar: "+" (launcher settings) on the left, power (lock) on the right
        val tb = (u * 0.42f).toInt()
        (settings.layoutParams as LayoutParams).apply { width = tb; height = tb; leftMargin = margin; topMargin = top - tb - gap; gravity = Gravity.TOP or Gravity.START }
        (power.layoutParams as LayoutParams).apply { width = tb; height = tb; leftMargin = w - margin - tb; topMargin = top - tb - gap; gravity = Gravity.TOP or Gravity.START }
        val corner = u * 0.42f
        connectivity.cornerRadius = corner; nowPlaying.cornerRadius = corner
        dnd.cornerRadius = corner
    }

    override fun applyProgress(p: Float) {
        val c = p.coerceIn(0f, 1f)
        backdrop.alpha = c
        content.alpha = c
        content.translationY = -(1f - p) * height * 0.1f
        val s = 0.92f + 0.08f * c
        content.scaleX = s; content.scaleY = s
        content.pivotX = width.toFloat(); content.pivotY = 0f
    }

    override fun onWillOpen() {
        SystemStateMonitor.add(this)
        LauncherNotificationService.add(mediaListener)
        SystemStateMonitor.refreshRadios()
        refresh()
        updateMedia()
        val cur = try { Settings.System.getInt(context.contentResolver, Settings.System.SCREEN_BRIGHTNESS) } catch (_: Exception) { 128 }
        brightness.value = cur / 255f
        volume.value = com.liquidos.launcher.ui.VolumeControl.level(audio)
    }

    override fun onClosed() {
        SystemStateMonitor.remove(this)
        LauncherNotificationService.remove(mediaListener)
    }

    override fun onSystemStateChanged() = refresh()

    override fun canStartDismiss(x: Float, y: Float): Boolean {
        // never steal a drag that starts on a slider
        for (v in listOf(brightness, volume)) {
            if (x >= v.left && x <= v.right && y >= v.top + content.translationY && y <= v.bottom + content.translationY) return false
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
        flashlight.active = s.torchOn
        rotation.active = s.rotationLocked
        dnd.active = false
        silent.active = s.ringerSilent
        carrier.text = if (s.airplaneOn) "Airplane Mode" else s.carrier.ifEmpty { if (s.hasSim) "" else "No SIM" }
        status.invalidate()
    }

    private fun updateMedia() {
        val L = LauncherNotificationService
        nowPlaying.update(L.mediaTitle, L.mediaArtist, L.mediaArt, L.isPlaying)
    }

    private fun toggleConnectivity(i: Int) {
        val s = SystemStateMonitor
        when (i) {
            0 -> host.startIntentSafely(Intent(Settings.ACTION_AIRPLANE_MODE_SETTINGS))
            1 -> host.startIntentSafely(Intent(Settings.ACTION_DATA_ROAMING_SETTINGS))
            2 -> try {
                val wm = context.applicationContext.getSystemService(Context.WIFI_SERVICE) as WifiManager
                if (!wm.setWifiEnabled(!s.wifiEnabled)) host.startIntentSafely(Intent(Settings.ACTION_WIFI_SETTINGS))
                connectivity.toggles[2].on = !s.wifiEnabled; connectivity.invalidate()
            } catch (_: Exception) { host.startIntentSafely(Intent(Settings.ACTION_WIFI_SETTINGS)) }
            3 -> try {
                val bt = BluetoothAdapter.getDefaultAdapter()
                if (bt == null) Toast.makeText(context, "Bluetooth not available", Toast.LENGTH_SHORT).show()
                else { if (bt.isEnabled) bt.disable() else bt.enable(); connectivity.toggles[3].on = !bt.isEnabled; connectivity.invalidate() }
            } catch (_: Exception) { host.startIntentSafely(Intent(Settings.ACTION_BLUETOOTH_SETTINGS)) }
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
