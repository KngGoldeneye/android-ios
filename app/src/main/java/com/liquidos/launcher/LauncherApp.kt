package com.liquidos.launcher

import android.app.Application
import android.content.ComponentCallbacks2
import com.bumptech.glide.Glide
import com.bumptech.glide.MemoryCategory
import com.liquidos.launcher.core.AppRepository
import com.liquidos.launcher.core.GlassEngine
import com.liquidos.launcher.core.Prefs
import com.liquidos.launcher.core.SystemStateMonitor

class LauncherApp : Application() {
    override fun onCreate() {
        super.onCreate()
        Prefs.init(this)
        com.liquidos.launcher.ui.Fonts.init(this)
        GlassEngine.init(this)
        SystemStateMonitor.init(this)
        com.liquidos.launcher.core.Sounds.init(this)
        com.liquidos.launcher.core.FocusManager.init(this)
        com.liquidos.launcher.core.LockScreens.init()
        AppRepository.init(this)
        Glide.get(this).setMemoryCategory(MemoryCategory.LOW)
    }

    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        Glide.get(this).trimMemory(level)
        if (level >= ComponentCallbacks2.TRIM_MEMORY_MODERATE) Glide.get(this).clearMemory()
    }
}
