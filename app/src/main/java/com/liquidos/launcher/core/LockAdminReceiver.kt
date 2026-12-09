package com.liquidos.launcher.core

import android.app.admin.DeviceAdminReceiver

/** Only used to call DevicePolicyManager.lockNow(): turns the screen off and engages the real Android lock. */
class LockAdminReceiver : DeviceAdminReceiver()
