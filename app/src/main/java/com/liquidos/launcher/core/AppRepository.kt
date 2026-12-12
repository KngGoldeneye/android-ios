package com.liquidos.launcher.core

import android.app.ActivityOptions
import android.content.ActivityNotFoundException
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.LauncherActivityInfo
import android.content.pm.LauncherApps
import android.graphics.Bitmap
import android.graphics.Rect
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.os.Process
import android.os.UserHandle
import android.view.View
import android.widget.Toast
import com.liquidos.launcher.R
import org.json.JSONArray
import org.json.JSONObject
import java.util.Locale
import java.util.concurrent.CopyOnWriteArraySet

/**
 * Installed apps (with their pre-masked iOS icons), the home layout, hidden apps and usage stats.
 * All icon work runs on one serial queue of the shared [Background] pool; callbacks are delivered on the main thread.
 */
object AppRepository {
    interface Listener {
        fun onAppsLoaded() {}
        fun onLayoutChanged() {}
    }

    private lateinit var app: Context
    private lateinit var launcherApps: LauncherApps
    private val main = Handler(Looper.getMainLooper())
    private val worker = Background.serial()
    private val listeners = CopyOnWriteArraySet<Listener>()

    /** Every launchable activity, keyed by flattened component name (hidden ones included). */
    val apps = LinkedHashMap<String, AppInfo>()
    var model = HomeModel(); private set
    var loaded = false; private set
    var iconSize = 96; private set

    private val usage = HashMap<String, Int>()
    private val recents = ArrayList<String>()

    fun init(ctx: Context) {
        app = ctx.applicationContext
        launcherApps = app.getSystemService(Context.LAUNCHER_APPS_SERVICE) as LauncherApps
        SwitcherSnapshots.init(app)
        Prefs.addListener { k ->
            if (k == "icon_style" || k == "icon_tint") rebuildIcons()
            else if ((k == "dark_mode" || k == "auto_appearance") && Prefs.iconStyle == IconStyle.AUTO) rebuildIcons()
        }
        loadUsage()
        UsageSuggestions.init(app)
        UsageSuggestions.refresh()
        launcherApps.registerCallback(object : LauncherApps.Callback() {
            override fun onPackageAdded(packageName: String, user: UserHandle) = reloadPackage(packageName, user, added = true)
            override fun onPackageChanged(packageName: String, user: UserHandle) = reloadPackage(packageName, user, added = false)
            override fun onPackageRemoved(packageName: String, user: UserHandle) = removePackage(packageName)
            override fun onPackagesAvailable(p: Array<out String>, user: UserHandle, replacing: Boolean) = p.forEach { reloadPackage(it, user, false) }
            override fun onPackagesUnavailable(p: Array<out String>, user: UserHandle, replacing: Boolean) { if (!replacing) p.forEach(::removePackage) }
        }, main)
    }

    fun add(l: Listener) { listeners.add(l); if (loaded) l.onAppsLoaded() }
    fun remove(l: Listener) { listeners.remove(l) }

    private fun cols() = Prefs.gridCols
    private fun rows() = Prefs.gridRows

    // ------------------------------------------------------------------ loading
    fun load(iconPx: Int) {
        iconSize = iconPx
        worker.execute {
            val list = launcherApps.getActivityList(null, Process.myUserHandle())
            val map = LinkedHashMap<String, AppInfo>()
            for (info in list) map[keyOf(info.componentName)] = build(info)
            main.post {
                apps.clear(); apps.putAll(map)
                val saved = Prefs.layoutJson?.let { HomeModel.fromJson(it) }
                model = saved ?: defaultLayout()
                reconcile()
                loaded = true
                listeners.forEach { it.onAppsLoaded() }
                listeners.forEach { it.onLayoutChanged() }
            }
        }
    }

    private fun build(info: LauncherActivityInfo): AppInfo {
        val ai = info.applicationInfo
        val rep = IosIconPackManager.replacementFor(app, info.componentName.packageName, info.componentName.className)
        return AppInfo(
            key = keyOf(info.componentName),
            component = info.componentName,
            user = info.user,
            label = rep?.label ?: info.label.toString(),
            icon = IosIconPackManager.makeIcon(app, info, iconSize),
            category = if (info.componentName.className.endsWith(".GamesActivity")) AppCategory.GAMES else categorize(ai, info.componentName.packageName),
            installTime = info.firstInstallTime,
            isSystem = (ai.flags and ApplicationInfo.FLAG_SYSTEM) != 0
        )
    }

    private fun reloadPackage(pkg: String, user: UserHandle, added: Boolean) {
        worker.execute {
            val infos = launcherApps.getActivityList(pkg, user)
            val built = infos.map { build(it) }
            main.post {
                val before = apps.keys.filter { apps[it]?.packageName == pkg }
                before.forEach { apps.remove(it) }
                built.forEach { apps[it.key] = it }
                val gone = before.toSet() - built.map { it.key }.toSet()
                gone.forEach { removeKeyFromLayout(it) }
                if (added) {
                    // iOS: new apps land on the last page
                    val existing = model.allAppKeys()
                    built.filter { it.key !in existing && it.key !in Prefs.hiddenApps }.forEach { model.pages.last().add(AppItem(it.key)) }
                }
                commit()
                listeners.forEach { it.onAppsLoaded() }
            }
        }
    }

    private fun removePackage(pkg: String) {
        val keys = apps.keys.filter { apps[it]?.packageName == pkg }
        keys.forEach { apps.remove(it); removeKeyFromLayout(it) }
        commit()
        listeners.forEach { it.onAppsLoaded() }
    }

    /** Re-masks every icon after the icon style / tint changed (Settings → Appearance → Icon Style). */
    private var builtStyle = -1

    /** Call on resume: with Automatic icons the clock can flip the appearance (sunset) without any Prefs change. */
    fun refreshIconStyleIfNeeded() {
        val now = IconStyle.resolve(Prefs.iconStyle)
        if (builtStyle != -1 && builtStyle != now && loaded) rebuildIcons()
        builtStyle = now
    }

    fun rebuildIcons() {
        builtStyle = IconStyle.resolve(Prefs.iconStyle)
        worker.execute {
            val icons = HashMap<String, Bitmap>()
            for (info in launcherApps.getActivityList(null, Process.myUserHandle())) icons[keyOf(info.componentName)] = IosIconPackManager.makeIcon(app, info, iconSize)
            main.post { icons.forEach { (k, b) -> apps[k]?.icon = b }; listeners.forEach { it.onAppsLoaded() } }
        }
    }

    /** Re-draws the date-dependent Calendar icon (call when the day changes). */
    fun refreshDynamicIcons() {
        val cal = apps.values.filter { IosIconPackManager.replacementFor(app, it.packageName, it.component.className)?.res == R.drawable.ic_ios_calendar }
        if (cal.isEmpty()) return
        worker.execute {
            val icons = cal.associate { it.key to IosIconPackManager.makeResIcon(app, R.drawable.ic_ios_calendar, iconSize) }
            main.post { icons.forEach { (k, b) -> apps[k]?.icon = b }; listeners.forEach { it.onAppsLoaded() } }
        }
    }

    // ------------------------------------------------------------------ layout
    private fun defaultLayout(): HomeModel {
        val visible = visibleApps()
        fun find(vararg res: Int): String? = visible.firstOrNull { a ->
            val r = IosIconPackManager.replacementFor(app, a.packageName, a.component.className)?.res
            r != null && r in res
        }?.key
        val used = LinkedHashSet<String>()
        val dock = mutableListOf<HomeItem>()
        listOf(R.drawable.ic_ios_phone, R.drawable.ic_ios_browser, R.drawable.ic_ios_messages, R.drawable.ic_ios_music, R.drawable.ic_ios_camera)
            .forEach { r -> if (dock.size < 4) find(r)?.takeIf { it !in used }?.let { used.add(it); dock.add(AppItem(it)) } }
        val first = mutableListOf<HomeItem>(WidgetItem(WidgetType.DASHBOARD))
        listOf(R.drawable.ic_ios_calendar, R.drawable.ic_ios_photos, R.drawable.ic_ios_camera, R.drawable.ic_ios_mail,
            R.drawable.ic_ios_clock, R.drawable.ic_ios_weather, R.drawable.ic_ios_store, R.drawable.ic_ios_settings)
            .forEach { r -> find(r)?.takeIf { it !in used }?.let { used.add(it); first.add(AppItem(it)) } }
        // Our own Settings app is always on page one
        visible.firstOrNull { it.packageName == app.packageName }?.key?.takeIf { it !in used }?.let { used.add(it); first.add(AppItem(it)) }
        val m = HomeModel(mutableListOf(first), dock)
        val second = mutableListOf<HomeItem>(WidgetItem(WidgetType.CLOCK), WidgetItem(WidgetType.WEATHER))
        m.pages.add(second)
        visible.filter { it.key !in used }.forEach { m.pages.last().add(AppItem(it.key)) }
        m.normalize(cols(), rows())
        return m
    }

    /** Drops vanished/hidden apps and appends apps the layout does not know yet. */
    private fun reconcile() {
        val hidden = Prefs.hiddenApps
        val valid = apps.keys - hidden
        fun clean(list: MutableList<HomeItem>) {
            val it = list.listIterator()
            while (it.hasNext()) {
                when (val i = it.next()) {
                    is AppItem -> if (i.key !in valid) it.remove()
                    is FolderItem -> {
                        i.apps.retainAll(valid)
                        when (i.apps.size) {
                            0 -> it.remove()
                            1 -> it.set(AppItem(i.apps[0]))
                        }
                    }
                    else -> {}
                }
            }
        }
        model.pages.forEach(::clean); clean(model.dock)
        val known = model.allAppKeys()
        visibleApps().filter { it.key !in known }.forEach { model.pages.last().add(AppItem(it.key)) }
        model.normalize(cols(), rows())
        Prefs.layoutJson = model.toJson()
    }

    fun removeKeyFromLayout(key: String) {
        fun clean(list: MutableList<HomeItem>) {
            val it = list.listIterator()
            while (it.hasNext()) {
                when (val i = it.next()) {
                    is AppItem -> if (i.key == key) it.remove()
                    is FolderItem -> { i.apps.remove(key); if (i.apps.isEmpty()) it.remove() else if (i.apps.size == 1) it.set(AppItem(i.apps[0])) }
                    else -> {}
                }
            }
        }
        model.pages.forEach(::clean); clean(model.dock)
    }

    /** Persist + reflow + notify. Call after any model mutation. */
    fun commit(notify: Boolean = true, keepEmptyPages: Boolean = false) {
        model.normalize(cols(), rows(), keepEmptyPages)
        Prefs.layoutJson = model.toJson()
        if (notify) listeners.forEach { it.onLayoutChanged() }
    }

    fun onGridChanged() { model.normalize(cols(), rows()); commit() }

    fun addToHome(key: String) {
        if (key in model.allAppKeys()) return
        model.pages.last().add(AppItem(key)); commit()
    }

    fun addWidget(type: WidgetType, page: Int) {
        val p = model.pages.getOrNull(page) ?: model.pages.first()
        p.add(0, WidgetItem(type)); commit()
    }

    // ------------------------------------------------------------------ hidden apps
    fun setHidden(key: String, hidden: Boolean) {
        val set = Prefs.hiddenApps.toMutableSet()
        if (hidden) { set.add(key); removeKeyFromLayout(key) } else { set.remove(key); model.pages.last().add(AppItem(key)) }
        Prefs.hiddenApps = set
        commit()
        listeners.forEach { it.onAppsLoaded() }
    }

    fun visibleApps(): List<AppInfo> {
        val hidden = Prefs.hiddenApps
        return apps.values.filter { it.key !in hidden }.sortedBy { it.label.lowercase(Locale.getDefault()) }
    }

    fun get(key: String): AppInfo? = apps[key]?.takeIf { key !in Prefs.hiddenApps }

    // ------------------------------------------------------------------ launching + usage
    fun launch(ctx: Context, a: AppInfo, from: View? = null, systemAnimation: Boolean = true) {
        try {
            val bounds = from?.let { v -> val l = IntArray(2); v.getLocationOnScreen(l); Rect(l[0], l[1], l[0] + v.width, l[1] + v.height) }
            // systemAnimation = false: the launcher plays its own icon-zoom (AppZoomView), so Android must not add one on top
            val opts = if (!systemAnimation) ActivityOptions.makeCustomAnimation(ctx, 0, 0).toBundle()
                else from?.let { ActivityOptions.makeScaleUpAnimation(it, 0, 0, it.width, it.height).toBundle() }
            launcherApps.startMainActivity(a.component, a.user, bounds, opts)
            recordLaunch(a.key)
        } catch (e: Exception) {
            try {
                ctx.startActivity(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER).setComponent(a.component)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED))
                recordLaunch(a.key)
            } catch (_: ActivityNotFoundException) {
                Toast.makeText(ctx, "Can't open ${a.label}", Toast.LENGTH_SHORT).show()
            }
        }
    }

    fun uninstall(ctx: Context, a: AppInfo) {
        try {
            ctx.startActivity(Intent(Intent.ACTION_DELETE, Uri.parse("package:" + a.packageName)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        } catch (_: Exception) { }
    }

    fun openAppInfo(ctx: Context, a: AppInfo) {
        try { launcherApps.startAppDetailsActivity(a.component, a.user, null, null) } catch (_: Exception) { }
    }

    private fun recordLaunch(key: String) {
        usage[key] = (usage[key] ?: 0) + 1
        recents.remove(key); recents.add(0, key)
        while (recents.size > 12) recents.removeAt(recents.lastIndex)
        SwitcherSnapshots.retain(recents)
        saveUsage()
    }

    fun removeRecent(key: String) { recents.remove(key); SwitcherSnapshots.remove(key); saveUsage() }
    fun clearRecents() { recents.clear(); SwitcherSnapshots.clear(); saveUsage() }

    fun recentApps(): List<AppInfo> = recents.mapNotNull { get(it) }

    /**
     * Siri Suggestions: apps ranked from Android's usage history (what you open around this time of day) when Usage
     * Access is on, then by how often you open apps from this launcher, then everything else alphabetically.
     */
    fun suggestedApps(n: Int): List<AppInfo> {
        val visible = visibleApps()
        val out = ArrayList<AppInfo>()
        val seenPkg = HashSet<String>()
        fun add(a: AppInfo?) { if (a != null && out.size < n && seenPkg.add(a.packageName)) out.add(a) }
        if (UsageSuggestions.active) {
            val byPkg = HashMap<String, AppInfo>()
            for (a in visible) byPkg.getOrPut(a.packageName) { a }
            for (pkg in UsageSuggestions.rankedPackages()) { if (out.size >= n) break; add(byPkg[pkg]) }
        }
        usage.entries.sortedByDescending { it.value }.forEach { add(get(it.key)) }
        visible.forEach { add(it) }
        return out
    }

    private fun loadUsage() {
        try {
            val o = JSONObject(Prefs.usageJson ?: return)
            o.optJSONObject("u")?.let { u -> u.keys().forEach { usage[it] = u.getInt(it) } }
            o.optJSONArray("r")?.let { r -> for (i in 0 until r.length()) recents.add(r.getString(i)) }
        } catch (_: Exception) { }
    }

    private fun saveUsage() {
        val o = JSONObject()
        o.put("u", JSONObject().apply { usage.forEach { (k, v) -> put(k, v) } })
        o.put("r", JSONArray(recents))
        Prefs.usageJson = o.toString()
    }

    // ------------------------------------------------------------------ categories (App Library)
    private fun categorize(ai: ApplicationInfo, pkg: String): AppCategory {
        val p = pkg.lowercase(Locale.ROOT)
        when (ai.category) {
            ApplicationInfo.CATEGORY_GAME -> return AppCategory.GAMES
            ApplicationInfo.CATEGORY_AUDIO, ApplicationInfo.CATEGORY_VIDEO, ApplicationInfo.CATEGORY_IMAGE -> return AppCategory.ENTERTAINMENT
            ApplicationInfo.CATEGORY_SOCIAL -> return AppCategory.SOCIAL
            ApplicationInfo.CATEGORY_NEWS, ApplicationInfo.CATEGORY_MAPS, ApplicationInfo.CATEGORY_PRODUCTIVITY -> return AppCategory.TOOLS
        }
        val social = listOf("dialer", "messag", "mms", "contacts", "mail", "gm", "whatsapp", "telegram", "facebook", "instagram",
            "twitter", "snapchat", "signal", "viber", "skype", "discord", "tiktok", "musically", "reddit", "linkedin", "phone")
        val ent = listOf("music", "video", "youtube", "netflix", "spotify", "radio", "player", "tv", "gallery", "photos", "camera", "podcast")
        val util = listOf("settings", "calc", "clock", "files", "documentsui", "filemanager", "calendar", "notes", "keep", "vending",
            "browser", "chrome", "launcher", "flashlight", "compass", "recorder", "weather", "liquidos")
        if ((ai.flags and ApplicationInfo.FLAG_IS_GAME) != 0) return AppCategory.GAMES
        if (p.contains("game")) return AppCategory.GAMES
        if (social.any { p.contains(it) }) return AppCategory.SOCIAL
        if (ent.any { p.contains(it) }) return AppCategory.ENTERTAINMENT
        if (util.any { p.contains(it) }) return AppCategory.UTILITIES
        return if ((ai.flags and ApplicationInfo.FLAG_SYSTEM) != 0) AppCategory.UTILITIES else AppCategory.TOOLS
    }

    fun keyOf(cn: ComponentName): String = cn.flattenToShortString()
}
