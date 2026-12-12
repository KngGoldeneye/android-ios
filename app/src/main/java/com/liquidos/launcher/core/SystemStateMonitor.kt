@file:Suppress("DEPRECATION")

package com.liquidos.launcher.core

import android.bluetooth.BluetoothAdapter
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.media.AudioManager
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.wifi.WifiManager
import android.os.BatteryManager
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.provider.Settings
import android.telephony.PhoneStateListener
import android.telephony.SignalStrength
import android.telephony.TelephonyManager
import java.util.concurrent.CopyOnWriteArraySet

/**
 * One shared set of receivers for everything the status bar, Control Center and widgets show.
 * Registered once for the whole process (keeps wakeups and RAM low).
 */
object SystemStateMonitor {
    interface Listener { fun onSystemStateChanged() }

    private lateinit var app: Context
    private val listeners = CopyOnWriteArraySet<Listener>()
    private val main = Handler(Looper.getMainLooper())

    var batteryLevel = 100; private set
    var charging = false; private set
    var powerSave = false; private set
    var wifiEnabled = false; private set
    /** -1 = not connected, 0..3 */
    var wifiLevel = -1; private set
    var cellularLevel = 0; private set
    var hasSim = false; private set
    var carrier = ""; private set
    var mobileDataOn = false; private set
    var bluetoothOn = false; private set
    var airplaneOn = false; private set
    var torchOn = false; private set
    var torchAvailable = false; private set
    var torchCameraId: String? = null; private set
    var rotationLocked = true; private set
    var ringerSilent = false; private set

    private var registered = false

    fun init(ctx: Context) {
        app = ctx.applicationContext
    }

    fun add(l: Listener) {
        listeners.add(l)
        if (!registered) register()
    }

    fun remove(l: Listener) { listeners.remove(l) }

    private fun dispatch() = main.post { listeners.forEach { it.onSystemStateChanged() } }

    private val receiver = object : BroadcastReceiver() {
        override fun onReceive(c: Context, i: Intent) {
            when (i.action) {
                Intent.ACTION_BATTERY_CHANGED -> readBattery(i)
                PowerManager.ACTION_POWER_SAVE_MODE_CHANGED -> powerSave = (app.getSystemService(Context.POWER_SERVICE) as PowerManager).isPowerSaveMode
                else -> refreshRadios()
            }
            dispatch()
        }
    }

    private fun register() {
        registered = true
        val f = IntentFilter().apply {
            addAction(Intent.ACTION_TIME_TICK)
            addAction(Intent.ACTION_TIME_CHANGED)
            addAction(Intent.ACTION_TIMEZONE_CHANGED)
            addAction(Intent.ACTION_DATE_CHANGED)
            addAction(Intent.ACTION_BATTERY_CHANGED)
            addAction(PowerManager.ACTION_POWER_SAVE_MODE_CHANGED)
            addAction(WifiManager.RSSI_CHANGED_ACTION)
            addAction(WifiManager.NETWORK_STATE_CHANGED_ACTION)
            addAction(WifiManager.WIFI_STATE_CHANGED_ACTION)
            addAction(ConnectivityManager.CONNECTIVITY_ACTION)
            addAction(BluetoothAdapter.ACTION_STATE_CHANGED)
            addAction(Intent.ACTION_AIRPLANE_MODE_CHANGED)
            addAction(AudioManager.RINGER_MODE_CHANGED_ACTION)
        }
        app.registerReceiver(receiver, f)?.let { readBattery(it) }
        powerSave = (app.getSystemService(Context.POWER_SERVICE) as PowerManager).isPowerSaveMode

        try {
            val tm = app.getSystemService(Context.TELEPHONY_SERVICE) as TelephonyManager
            hasSim = tm.simState == TelephonyManager.SIM_STATE_READY
            carrier = tm.networkOperatorName ?: ""
            tm.listen(object : PhoneStateListener() {
                override fun onSignalStrengthsChanged(s: SignalStrength) {
                    cellularLevel = s.level.coerceIn(0, 4)
                    hasSim = tm.simState == TelephonyManager.SIM_STATE_READY
                    carrier = tm.networkOperatorName ?: ""
                    dispatch()
                }
            }, PhoneStateListener.LISTEN_SIGNAL_STRENGTHS)
        } catch (_: Throwable) { }

        try {
            val cm = app.getSystemService(Context.CAMERA_SERVICE) as CameraManager
            torchCameraId = cm.cameraIdList.firstOrNull {
                cm.getCameraCharacteristics(it).get(CameraCharacteristics.FLASH_INFO_AVAILABLE) == true
            }
            torchAvailable = torchCameraId != null
            cm.registerTorchCallback(object : CameraManager.TorchCallback() {
                override fun onTorchModeChanged(cameraId: String, enabled: Boolean) {
                    if (cameraId == torchCameraId) { torchOn = enabled; dispatch() }
                }
            }, main)
        } catch (_: Throwable) { }
        refreshRadios()
    }

    private fun readBattery(i: Intent) {
        val level = i.getIntExtra(BatteryManager.EXTRA_LEVEL, -1)
        val scale = i.getIntExtra(BatteryManager.EXTRA_SCALE, 100)
        if (level >= 0 && scale > 0) batteryLevel = level * 100 / scale
        val status = i.getIntExtra(BatteryManager.EXTRA_STATUS, -1)
        charging = status == BatteryManager.BATTERY_STATUS_CHARGING || status == BatteryManager.BATTERY_STATUS_FULL
        UltraSaver.onBattery(batteryLevel, charging)
    }

    fun refreshRadios() {
        try {
            val wm = app.applicationContext.getSystemService(Context.WIFI_SERVICE) as WifiManager
            wifiEnabled = wm.isWifiEnabled
            val cm = app.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
            val caps = cm.getNetworkCapabilities(cm.activeNetwork)
            val onWifi = caps?.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) == true
            wifiLevel = if (wifiEnabled && onWifi) WifiManager.calculateSignalLevel(wm.connectionInfo.rssi, 4) else -1
        } catch (_: Throwable) { }
        bluetoothOn = try { BluetoothAdapter.getDefaultAdapter()?.isEnabled == true } catch (_: Throwable) { false }
        val cr = app.contentResolver
        airplaneOn = Settings.Global.getInt(cr, Settings.Global.AIRPLANE_MODE_ON, 0) == 1
        mobileDataOn = Settings.Global.getInt(cr, "mobile_data", 1) == 1 && hasSim
        rotationLocked = Settings.System.getInt(cr, Settings.System.ACCELEROMETER_ROTATION, 0) == 0
        ringerSilent = (app.getSystemService(Context.AUDIO_SERVICE) as AudioManager).ringerMode != AudioManager.RINGER_MODE_NORMAL
    }

    fun notifyChanged() { refreshRadios(); dispatch() }
}
