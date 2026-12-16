package com.liquidos.launcher

import android.annotation.SuppressLint
import android.app.Activity
import android.content.Intent
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.text.InputType
import android.text.Spannable
import android.text.SpannableStringBuilder
import android.text.TextUtils
import android.text.style.AbsoluteSizeSpan
import android.text.style.ForegroundColorSpan
import android.util.TypedValue
import android.view.Gravity
import android.view.MotionEvent
import android.content.res.Configuration
import android.view.View
import android.view.WindowManager
import android.content.pm.ActivityInfo
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import com.liquidos.launcher.games.EaglerExitFlow
import com.liquidos.launcher.games.PlayWindowPolicy
import android.view.animation.DecelerateInterpolator
import android.webkit.JavascriptInterface
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.webkit.WebViewAssetLoader
import android.widget.EditText
import com.liquidos.launcher.ui.GameAlert
import com.liquidos.launcher.games.LocalIndex
import com.liquidos.launcher.games.LocalGameImporter
import com.liquidos.launcher.games.ImportSource
import android.net.Uri
import com.liquidos.launcher.core.Background
import android.text.Editable
import android.text.TextWatcher
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import com.liquidos.launcher.games.GameSearch
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import com.liquidos.launcher.core.DeviceProfile
import com.liquidos.launcher.core.Prefs
import com.liquidos.launcher.core.SystemStateMonitor
import com.liquidos.launcher.games.Game
import com.liquidos.launcher.games.GameStore
import com.liquidos.launcher.games.PackInstaller
import com.liquidos.launcher.games.RendererGuard
import com.liquidos.launcher.games.WebHandle
import com.liquidos.launcher.ui.EaglerExitDialog
import com.liquidos.launcher.ui.Fonts
import com.liquidos.launcher.ui.Haptics
import com.liquidos.launcher.ui.HomeIndicatorView
import com.liquidos.launcher.ui.IslandView
import com.liquidos.launcher.ui.StatusBarView

/**
 * The launcher's own Games app, laid out like the iOS Games app: Home (a featured game and the rest by category), Together
 * (games for 2 to 4 players, on one phone or online) and Library (what you downloaded, how much space it takes, Remove).
 * Every size is a share of the screen width (480 = the reference width), so it looks the same on the 3" phone and on bigger ones.
 *
 * Games are small web pages. Built-in ones ship in the APK; the others are downloaded on demand (see [GameStore]). They play
 * full-screen in a locked-down WebView: no access outside the games folders, and no network unless the game is an online
 * one (then only because it has to reach the room server you set in Games settings). The page timers are paused whenever the app
 * is in the background, so a game never keeps the processor busy while you're elsewhere.
 */
class GamesActivity : Activity() {

    private lateinit var root: FrameLayout
    private lateinit var content: FrameLayout
    private lateinit var tabs: GamesTabBar
    private lateinit var statusView: View
    private var u = 1f                          // pixels per reference unit (screen width / 480)
    private var statusH = 0
    private var tab = 0
    private var filter = 0                      // Together: 0 all, 1 two players, 2 three or four, 3 online
    private var sheet: FrameLayout? = null
    private var sheetGame: String? = null       // game id, or SETTINGS
    private var player: FrameLayout? = null
    private var web: WebView? = null
    private var webGuard: RendererGuard? = null          // the one owner of the WebView's shutdown (see [RendererGuard])
    private var scroll: ScrollView? = null
    private var query = ""                      // what is typed in the search field (kept when you switch tabs)
    private var searchField: EditText? = null
    private var alertView: View? = null
    private var busyView: View? = null
    private lateinit var islandView: View
    private lateinit var homeIndicator: View
    // Eaglercraft immersive landscape mode: only true while such a game is on screen (see [PlayWindowPolicy])
    private var immersivePlay = false
    private val playOrientation = PlayWindowPolicy.PlayOrientation()
    private val cutout = PlayWindowPolicy.CutoutTracker()
    private var playPageReady = false             // the Eaglercraft page has finished loading, so there may be a world to save
    private val exitFlow = EaglerExitFlow()       // the interim, player-confirmed way out of Eaglercraft (the launcher cannot tell when a world has finished saving)
    private var playPad = PlayWindowPolicy.NO_PAD // the current cutout padding, shared with the leave dialogs so they stay clear of the camera cut-out
    private var playFrame: FrameLayout? = null    // the Eaglercraft frame, kept (and kept padded) until its exit fade has finished
    private var closeFrame: FrameLayout? = null   // the frame of a game that is closing, until the second half of [closeGame] has run
    private var closeFinish: Runnable? = null     // that second half (remove the frame, destroy the WebView). Non-null from the moment a close starts until it has run, and it runs once
    private var closingEagler = false             // a confirmed Eaglercraft exit is fading out: Back is swallowed so it cannot quit the app (see [PlayWindowPolicy.backAction])
    private val barGuard = PlayWindowPolicy.BarGuard()
    private val rehideBars: Runnable = Runnable {
        rehide.fired()
        val i = ViewCompat.getRootWindowInsets(root) ?: return@Runnable
        if (barGuard.shouldRehide(i.isVisible(WindowInsetsCompat.Type.statusBars()), i.isVisible(WindowInsetsCompat.Type.navigationBars()),
                keyboardActive(i.isVisible(WindowInsetsCompat.Type.ime())), hasWindowFocus())) immersive()
    }
    private val rehide: PlayWindowPolicy.RehideController = PlayWindowPolicy.RehideController({ ms -> root.postDelayed(rehideBars, ms) }, { if (::root.isInitialized) root.removeCallbacks(rehideBars) })
    private fun cancelRehide() = rehide.cancel()

    /** Keyboard open? Exact on API 30+; a best effort on API 28-29 (see [PlayWindowPolicy.imeActive]). */
    private fun keyboardActive(insetsIme: Boolean): Boolean =
        PlayWindowPolicy.imeActive(android.os.Build.VERSION.SDK_INT, insetsIme,
            android.os.Build.VERSION.SDK_INT < 30 && (getSystemService(INPUT_METHOD_SERVICE) as InputMethodManager).isAcceptingText)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_FULLSCREEN)
        GameStore.init(this)
        WindowCompat.setDecorFitsSystemWindows(window, false)      // edge to edge; the layout below handles cutout and bars itself
        u = minOf(resources.displayMetrics.widthPixels, resources.displayMetrics.heightPixels) / 480f      // the short side, so it is the same whichever way the phone is held
        val profile = DeviceProfile(this, Prefs.gridCols)
        statusH = profile.statusBarH
        root = FrameLayout(this).apply { setBackgroundColor(0xFF000000.toInt()) }
        setContentView(root)
        ViewCompat.setOnApplyWindowInsetsListener(root) { _, insets ->
            val r = insets.toWindowInsets()?.displayCutout?.boundingRects?.firstOrNull { it.top <= 1 }?.let { android.graphics.RectF(it) }
            if (r != com.liquidos.launcher.ui.Island.cutout) com.liquidos.launcher.ui.Island.cutout = r
            if (::islandView.isInitialized) islandView.invalidate()
            val ci = insets.getInsets(WindowInsetsCompat.Type.displayCutout())
            applyPlayPad(cutout.onInsets(isLandscape(), ci.left, ci.top, ci.right, ci.bottom))
            // Status and navigation bars are checked on their own (systemBars() includes the caption bar, which is never "visible" on a phone),
            // and the keyboard is tracked separately so the bars are not hidden again while it is up.
            when (barGuard.onInsets(insets.isVisible(WindowInsetsCompat.Type.statusBars()), insets.isVisible(WindowInsetsCompat.Type.navigationBars()),
                    keyboardActive(insets.isVisible(WindowInsetsCompat.Type.ime())), hasWindowFocus())) {
                PlayWindowPolicy.BarGuard.Step.REASSERT_NOW -> { cancelRehide(); immersive() }
                PlayWindowPolicy.BarGuard.Step.SCHEDULE_REHIDE -> rehide.request()
                PlayWindowPolicy.BarGuard.Step.CANCEL_REHIDE -> cancelRehide()
                PlayWindowPolicy.BarGuard.Step.NONE -> {}
            }
            insets      // not consumed: the keyboard (adjustPan) and everything else still get them
        }
        content = FrameLayout(this)
        root.addView(content, FrameLayout.LayoutParams(-1, -1))
        tabs = GamesTabBar(this, u) { tab = it; filter = 0; render() }
        root.addView(tabs, FrameLayout.LayoutParams(px(342f), px(62f), Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL).apply { bottomMargin = px(26f) })
        statusView = StatusBarView(this).apply { darkContent = false }
        root.addView(statusView, FrameLayout.LayoutParams(-1, statusH))
        islandView = IslandView(this)
        root.addView(islandView, FrameLayout.LayoutParams(-1, statusH))
        val ind = HomeIndicatorView(this).apply { forceDark = false }
        homeIndicator = ind
        root.addView(ind, FrameLayout.LayoutParams(-1, profile.homeIndicatorZone, Gravity.BOTTOM))
        var startY = 0f
        ind.setOnTouchListener { _, e ->
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> startY = e.rawY
                MotionEvent.ACTION_UP -> if (startY - e.rawY > 30 * resources.displayMetrics.density) goHome()
            }
            true
        }
        render()
        GameStore.refreshCatalog { if (!isFinishing) render() }      // new and updated games from the games site (at most every 6 hours)
    }

    private fun px(v: Float) = (v * u + 0.5f).toInt()
    private fun goHome() { startActivity(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)); finish() }

    override fun onResume() { super.onResume(); reassertImmersive(); webGuard?.resume(); render() }
    // a game must never keep running while the app is in the background: stop its page timers and rendering
    override fun onPause() { webGuard?.pause(); super.onPause() }
    override fun onWindowFocusChanged(hasFocus: Boolean) { super.onWindowFocusChanged(hasFocus); if (hasFocus) reassertImmersive() }
    override fun onDestroy() { cancelRehide(); exitFlow.dismiss(); closeGame(false); finishPendingClose(); super.onDestroy() }

    /** Hide the system bars, sticky: a swipe from the edge only shows them briefly. The Games hub has always drawn its own iOS-style bars. */
    private fun immersive() {
        val c = WindowCompat.getInsetsController(window, window.decorView)
        c.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        c.hide(WindowInsetsCompat.Type.systemBars())
    }

    /** Hide the bars again, but not while the keyboard is up (it would only fight the keyboard); closing the keyboard reasserts it. */
    private fun reassertImmersive() {
        val i = if (::root.isInitialized) ViewCompat.getRootWindowInsets(root) else null
        if (!keyboardActive(i?.isVisible(WindowInsetsCompat.Type.ime()) ?: barGuard.imeVisible)) immersive()
    }

    private fun isLandscape() = resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE

    /** The window rotated (this activity handles the change itself): re-evaluate the cutout padding now that the configuration is up to date. */
    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        val r = cutout.onConfig(newConfig.orientation == Configuration.ORIENTATION_LANDSCAPE)
        applyPlayPad(r.pad)
        if (r.needFreshInsets && playFrame != null) root.requestApplyInsets()      // the insets that arrived before this were not known to be landscape
    }

    /** While Eaglercraft plays, keep the game out of the camera cut-out; the strip behind it is the frame's black background. */
    private fun applyPlayPad(p: PlayWindowPolicy.Pad) {
        playPad = p
        playFrame?.setPadding(p.left, p.top, p.right, p.bottom)
        if (exitFlow.isOpen) alertView?.setPadding(p.left, p.top, p.right, p.bottom)      // a leave dialog follows a rotation too
    }

    /** Eaglercraft: landscape, no launcher chrome over the game, bars hidden. Undone by [leaveImmersivePlay]. */
    private fun enterImmersivePlay() {
        immersivePlay = true
        cutout.reset()
        requestedOrientation = playOrientation.enter(requestedOrientation)
        statusView.visibility = View.GONE; islandView.visibility = View.GONE; homeIndicator.visibility = View.GONE
        reassertImmersive()
        root.requestApplyInsets()
    }

    private fun leaveImmersivePlay() {
        if (!immersivePlay) return
        immersivePlay = false
        cancelRehide()
        cutout.freeze()          // the exiting frame keeps its cutout padding until its fade is over
        statusView.visibility = View.VISIBLE; islandView.visibility = View.VISIBLE; homeIndicator.visibility = View.VISIBLE
        val hub = playOrientation.exit()            // portrait, also if this is reached while the phone is still rotating
        if (!isDestroyed) requestedOrientation = hub
        reassertImmersive()      // back to the hub's own window state
    }

    @Deprecated("Back closes the alert, then the sheet; in Eaglercraft it asks how to leave safely; in other games it closes the game; then it leaves the Games app")
    override fun onBackPressed() {
        when (PlayWindowPolicy.backAction(alertView != null, sheet != null, player != null, immersivePlay, webGuard?.isUsable == true && playPageReady, closingEagler)) {
            PlayWindowPolicy.BackAction.IGNORE -> {}      // a confirmed exit is mid-fade: not a second exit, and not a Back on the hub
            PlayWindowPolicy.BackAction.CLOSE_ALERT -> hideAlert()      // also "Return to Game" / "Keep Playing" when a leave dialog is open
            PlayWindowPolicy.BackAction.CLOSE_SHEET -> closeSheet()
            PlayWindowPolicy.BackAction.GUIDE_LEAVE -> requestLeaveEaglercraft()
            PlayWindowPolicy.BackAction.CONFIRM_LEAVE -> requestLeaveEaglercraft()
            PlayWindowPolicy.BackAction.CLOSE_GAME -> closeGame(true)
            PlayWindowPolicy.BackAction.FINISH -> super.onBackPressed()
        }
    }

    /**
     * The way out of the game, for Back and for the "‹ Games" control. Another game just closes. Eaglercraft is never closed here: a page that is not
     * up yet has no world, so it only asks "leave?"; otherwise the player is walked through the game's own Save and Quit to Title and must confirm
     * twice. The WebView is left running until, and unless, [closeGame] is reached from the confirmation.
     */
    private fun requestLeaveEaglercraft() {
        if (player == null) return
        if (!immersivePlay) { closeGame(true); return }
        if (exitFlow.isOpen || alertView != null) return        // never a second dialog on top of the first
        if (webGuard?.isUsable != true || !playPageReady) {
            showAlert("Eaglercraft isn't ready", "The game hasn't finished loading, so there is no world to save. Leave and return to Games?", null, null, "Leave", true, "Stay") { _, _ -> closeGame(true) }
            return
        }
        if (exitFlow.begin()) showLeaveGuide()
    }

    private fun showLeaveGuide() = showLeaveDialog(EaglerExitDialog.guide(this, u,
        onReturn = { if (exitFlow.returnToGame()) removeAlertView() },
        onAtTitle = { if (exitFlow.returnedToTitle()) showLeaveConfirm() }))

    private fun showLeaveConfirm() = showLeaveDialog(EaglerExitDialog.confirm(this, u,
        onKeep = { if (exitFlow.keepPlaying()) removeAlertView() },
        onExit = { if (exitFlow.confirmExit()) { removeAlertView(); closeGame(true) } }))        // the only route that closes Eaglercraft, and it can run once

    /** Puts a leave dialog on screen in place of any dialog already there; the game underneath is not touched. */
    private fun showLeaveDialog(layer: FrameLayout) {
        alertView?.let { root.removeView(it) }
        layer.setPadding(playPad.left, playPad.top, playPad.right, playPad.bottom)
        alertView = layer
        player?.importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS      // TalkBack and keyboard users get the dialog, not the game under it
        root.addView(layer, root.indexOfChild(statusView), FrameLayout.LayoutParams(-1, -1))
    }

    // ====================================================================================================== pages
    private fun render() {
        if (player != null) return
        val y = scroll?.scrollY ?: 0
        val col = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(px(18f), statusH + px(6f), px(18f), px(130f)) }
        when (tab) { 0 -> homePage(col); 1 -> togetherPage(col); else -> libraryPage(col) }
        val sv = ScrollView(this).apply { overScrollMode = View.OVER_SCROLL_NEVER; isVerticalScrollBarEnabled = false; addView(col) }
        content.removeAllViews(); content.addView(sv, FrameLayout.LayoutParams(-1, -1)); scroll = sv
        sv.post { sv.scrollTo(0, y) }
        sheetGame?.let { if (it != SETTINGS) showSheet(it, animate = false) }    // progress changes the open game's sheet; the settings sheet is left alone while you type
    }

    private fun header(col: LinearLayout, title: String, subtitle: String?) {
        val row = FrameLayout(this)
        row.addView(text(title, 34f, 0xFFFFFFFF.toInt(), Fonts.bold), FrameLayout.LayoutParams(-2, -2, Gravity.START or Gravity.CENTER_VERTICAL))
        val gear = GamesIcons.Circle(this, u) { showSheet(SETTINGS) }
        row.addView(gear, FrameLayout.LayoutParams(px(36f), px(36f), Gravity.END or Gravity.CENTER_VERTICAL))
        col.addView(row, LinearLayout.LayoutParams(-1, -2).apply { topMargin = px(10f); bottomMargin = px(4f) })
        if (subtitle != null) col.addView(text(subtitle, 14f, 0x8CFFFFFF.toInt(), Fonts.regular), LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = px(14f) })
    }

    private fun homePage(col: LinearLayout) {
        header(col, "Games", "Play right here.")
        val body = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        col.addView(searchBar { fillHome(body) }, LinearLayout.LayoutParams(-1, px(44f)).apply { bottomMargin = px(6f) })
        col.addView(body)
        fillHome(body)
    }

    /** Home's list: the featured game and the categories, or the search results while something is typed. */
    private fun fillHome(body: LinearLayout) {
        body.removeAllViews()
        val all = GameStore.games
        if (query.isNotBlank()) {
            val found = GameSearch.filter(all + GameStore.importedGames, query)
            body.addView(if (found.isEmpty()) empty("No games match \u201C${query.trim()}\u201D.") else group(found), LinearLayout.LayoutParams(-1, -2).apply { topMargin = px(10f) })
            return
        }
        all.firstOrNull { it.featured }?.let { body.addView(hero(it)) } ?: all.firstOrNull()?.let { body.addView(hero(it)) }
        for (c in listOf("Arcade", "Puzzle", "Together")) {
            val l = all.filter { it.category == c }; if (l.isEmpty()) continue
            body.addView(text(c, 21f, 0xFFFFFFFF.toInt(), Fonts.bold), LinearLayout.LayoutParams(-1, -2).apply { topMargin = px(20f); bottomMargin = px(8f) })
            body.addView(group(l))
        }
        if (all.isEmpty()) body.addView(empty("No games found."))
    }

    /** The search field. Typing only rebuilds the list under it, so the keyboard stays up. */
    private fun searchBar(onChange: () -> Unit): View {
        val hadFocus = searchField?.hasFocus() == true
        val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; background = round(0x1FFFFFFF, 14f); setPadding(px(12f), 0, px(6f), 0) }
        row.addView(GamesIcons.Magnifier(this, u), LinearLayout.LayoutParams(px(18f), px(18f)))
        val clear = text("\u2715", 14f, 0x99FFFFFF.toInt(), Fonts.medium).apply { gravity = Gravity.CENTER; setPadding(px(10f), px(8f), px(10f), px(8f)); visibility = if (query.isEmpty()) View.GONE else View.VISIBLE }
        val f = EditText(this).apply {
            setText(query); setSelection(text.length)
            hint = "Search games"; setHintTextColor(0x80FFFFFF.toInt()); setTextColor(0xFFFFFFFF.toInt()); typeface = Fonts.regular
            setTextSize(TypedValue.COMPLEX_UNIT_PX, 16f * u); isSingleLine = true; background = null; setPadding(px(10f), px(8f), px(4f), px(8f))
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS; imeOptions = EditorInfo.IME_ACTION_SEARCH
            setOnEditorActionListener { v, _, _ -> (getSystemService(INPUT_METHOD_SERVICE) as InputMethodManager).hideSoftInputFromWindow(v.windowToken, 0); v.clearFocus(); true }
        }
        f.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
            override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
            override fun afterTextChanged(s: Editable?) { query = s?.toString() ?: ""; clear.visibility = if (query.isEmpty()) View.GONE else View.VISIBLE; onChange() }
        })
        clear.setOnClickListener { Haptics.tick(clear); f.setText("") }
        row.addView(f, LinearLayout.LayoutParams(0, -2, 1f)); row.addView(clear)
        searchField = f
        if (hadFocus) f.post { f.requestFocus(); (getSystemService(INPUT_METHOD_SERVICE) as InputMethodManager).showSoftInput(f, 0) }
        return row
    }

    private fun togetherPage(col: LinearLayout) {
        header(col, "Together", "Pass the phone around, or play online.")
        val chips = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        listOf("All", "2 players", "3–4 players", "Online").forEachIndexed { i, t ->
            chips.addView(text(t, 14f, if (i == filter) 0xFF000000.toInt() else 0xFFFFFFFF.toInt(), Fonts.medium).apply {
                setPadding(px(14f), px(7f), px(14f), px(7f)); gravity = Gravity.CENTER
                background = GradientDrawable().apply { cornerRadius = px(40f).toFloat(); setColor(if (i == filter) 0xFFFFFFFF.toInt() else 0x1FFFFFFF) }
                setOnClickListener { Haptics.tick(this); filter = i; render() }
            }, LinearLayout.LayoutParams(-2, -2).apply { rightMargin = px(8f) })
        }
        col.addView(HorizontalScrollView(this).apply { isHorizontalScrollBarEnabled = false; overScrollMode = View.OVER_SCROLL_NEVER; addView(chips) },
            LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = px(12f) })
        val box = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        fun fill() {
            box.removeAllViews()
            val list = GameSearch.filter(GameStore.games.filter { it.maxPlayers > 1 }, query).filter {
                when (filter) { 1 -> it.minPlayers <= 2 && it.maxPlayers >= 2; 2 -> it.maxPlayers >= 3; 3 -> "online" in it.modes; else -> true }
            }
            box.addView(if (list.isEmpty()) empty("No games match.") else group(list))
        }
        col.addView(searchBar { fill() }, 2, LinearLayout.LayoutParams(-1, px(44f)).apply { bottomMargin = px(12f) })
        col.addView(box); fill()
    }

    private fun libraryPage(col: LinearLayout) {
        header(col, "Library", null)
        val down = GameStore.downloaded()
        val card = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(px(16f), px(16f), px(16f), px(16f)); background = round(0x12FFFFFF, 22f) }
        card.addView(text(PackInstaller.format(GameStore.usedBytes()), 28f, 0xFFFFFFFF.toInt(), Fonts.bold))
        card.addView(text("${down.size} downloaded game${if (down.size == 1) "" else "s"}. Removing a download frees its space; you can get it again any time.", 13.5f, 0x94FFFFFF.toInt(), Fonts.regular))
        col.addView(card)
        col.addView(text("Import HTML / ZIP", 17f, 0xFF0A84FF.toInt(), Fonts.bold).apply {
            gravity = Gravity.CENTER; setPadding(0, px(14f), 0, px(14f)); background = round(0x1FFFFFFF, 16f); setOnClickListener { Haptics.tick(this); pickGame() }
        }, LinearLayout.LayoutParams(-1, -2).apply { topMargin = px(12f) })
        col.addView(text("Play your own offline web games: a single .html page or a .zip with an index.html, from this phone or the SD card.", 12.5f, 0x80FFFFFF.toInt(), Fonts.regular), LinearLayout.LayoutParams(-1, -2).apply { topMargin = px(6f) })
        col.addView(text("Downloaded", 21f, 0xFFFFFFFF.toInt(), Fonts.bold), LinearLayout.LayoutParams(-1, -2).apply { topMargin = px(20f); bottomMargin = px(8f) })
        if (down.isEmpty()) col.addView(empty("Nothing downloaded yet.\nGet games from Home or Together."))
        else col.addView(group(down) { g -> pill("Remove", PackInstaller.format(g.size), red = true) { removeGame(g) } })
        val imp = GameStore.importedGames
        if (imp.isNotEmpty()) {
            col.addView(text("Imported", 21f, 0xFFFFFFFF.toInt(), Fonts.bold), LinearLayout.LayoutParams(-1, -2).apply { topMargin = px(20f); bottomMargin = px(8f) })
            col.addView(group(imp) { g -> importedButtons(g) })
        }
        col.addView(text("Built in", 21f, 0xFFFFFFFF.toInt(), Fonts.bold), LinearLayout.LayoutParams(-1, -2).apply { topMargin = px(20f); bottomMargin = px(8f) })
        col.addView(group(GameStore.games.filter { it.builtin }) { _ -> text("Built in", 15f, 0x8CFFFFFF.toInt(), Fonts.medium).apply { setPadding(px(12f), px(7f), px(12f), px(7f)) } })
    }

    // ====================================================================================================== pieces
    private fun text(t: CharSequence, sizeU: Float, color: Int, face: Typeface) = TextView(this).apply {
        text = t; setTextSize(TypedValue.COMPLEX_UNIT_PX, sizeU * u); setTextColor(color); typeface = face; includeFontPadding = false
    }

    private fun round(color: Int, r: Float) = GradientDrawable().apply { setColor(color); cornerRadius = r * u }

    private fun empty(t: String) = text(t, 15f, 0x80FFFFFF.toInt(), Fonts.regular).apply { gravity = Gravity.CENTER; setPadding(0, px(40f), 0, px(40f)) }

    /** The Play / Get / progress pill for [g]. */
    private fun actionPill(g: Game, white: Boolean = false): View {
        val p = GameStore.progress(g)
        return when {
            p != null -> pill("$p%", null, busy = true)
            GameStore.installed(g) -> pill("Play", null, white = white) { play(g) }
            else -> pill("Get", PackInstaller.format(g.size), white = white) { getGame(g) }
        }
    }

    private fun pill(label: String, sub: String?, red: Boolean = false, busy: Boolean = false, white: Boolean = false, click: (() -> Unit)? = null): View {
        val sb = SpannableStringBuilder(label)
        val fg = when { white -> 0xFF000000.toInt(); red -> 0xFFFF453A.toInt(); busy -> 0xB3FFFFFF.toInt(); else -> 0xFF0A84FF.toInt() }
        if (sub != null) { sb.append('\n').append(sub); sb.setSpan(AbsoluteSizeSpan(px(10f)), label.length + 1, sb.length, Spannable.SPAN_EXCLUSIVE_EXCLUSIVE); sb.setSpan(ForegroundColorSpan((fg and 0x00FFFFFF) or 0xBF000000.toInt()), label.length + 1, sb.length, 0) }
        return TextView(this).apply {
            text = sb; setTextSize(TypedValue.COMPLEX_UNIT_PX, 15f * u); setTextColor(fg); typeface = Fonts.bold; gravity = Gravity.CENTER; includeFontPadding = false
            minWidth = px(66f); setPadding(px(16f), px(7f), px(16f), px(7f)); setLineSpacing(0f, 1.05f)
            background = GradientDrawable().apply { cornerRadius = px(40f).toFloat(); setColor(if (white) 0xFFFFFFFF.toInt() else 0x29FFFFFF) }
            if (click != null) setOnClickListener { Haptics.tick(this); click() }
        }
    }

    private fun group(games: List<Game>, button: ((Game) -> View)? = null): View {
        val g = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(px(14f), px(4f), px(14f), px(4f)); background = round(0x12FFFFFF, 22f) }
        games.forEachIndexed { i, game ->
            if (i > 0) g.addView(View(this).apply { setBackgroundColor(0x1FFFFFFF) }, LinearLayout.LayoutParams(-1, 1).apply { leftMargin = px(70f) })
            g.addView(row(game, button?.invoke(game) ?: actionPill(game)))
        }
        return g
    }

    private fun row(g: Game, button: View): View {
        val r = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; setPadding(0, px(11f), 0, px(11f)); setOnClickListener { Haptics.tick(this); showSheet(g.id) } }
        r.addView(GamesIcons.GameIcon(this, g), LinearLayout.LayoutParams(px(58f), px(58f)).apply { rightMargin = px(12f) })
        val tx = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val titleRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        titleRow.addView(text(g.title, 16.5f, 0xFFFFFFFF.toInt(), Fonts.medium).apply { maxLines = 1; ellipsize = TextUtils.TruncateAt.END }, LinearLayout.LayoutParams(-2, -2, 0f))
        if (GameStore.importedItem(g.id)?.heavy == true) titleRow.addView(text("HEAVY", 9.5f, 0xFFFF9F0A.toInt(), Fonts.bold).apply { setPadding(px(6f), px(2f), px(6f), px(2f)); background = round(0x33FF9F0A, 6f) }, LinearLayout.LayoutParams(-2, -2).apply { leftMargin = px(7f) })
        tx.addView(titleRow)
        tx.addView(text(g.subtitle, 13f, 0x94FFFFFF.toInt(), Fonts.regular).apply { maxLines = 1; ellipsize = TextUtils.TruncateAt.END })
        tx.addView(text(g.meta, 11.5f, 0x66FFFFFF.toInt(), Fonts.regular).apply { maxLines = 1; ellipsize = TextUtils.TruncateAt.END })
        r.addView(tx, LinearLayout.LayoutParams(0, -2, 1f).apply { rightMargin = px(8f) })
        r.addView(button, LinearLayout.LayoutParams(-2, -2))
        return r
    }

    private fun hero(g: Game): View {
        val h = FrameLayout(this).apply {
            minimumHeight = px(196f); setPadding(px(18f), px(18f), px(18f), px(18f)); setOnClickListener { Haptics.tick(this); showSheet(g.id) }
            background = GradientDrawable(GradientDrawable.Orientation.TL_BR, intArrayOf(g.color1, g.color2)).apply { cornerRadius = 26f * u }
        }
        h.addView(text("FEATURED", 11f, 0xD9FFFFFF.toInt(), Fonts.bold).apply { letterSpacing = 0.08f }, FrameLayout.LayoutParams(-2, -2, Gravity.TOP or Gravity.START))
        h.addView(text(g.icon, 110f, 0xFFFFFFFF.toInt(), Fonts.regular), FrameLayout.LayoutParams(-2, -2, Gravity.TOP or Gravity.END).apply { topMargin = px(-8f) })
        val col = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; gravity = Gravity.BOTTOM }
        col.addView(text(g.title, 26f, 0xFFFFFFFF.toInt(), Fonts.bold))
        col.addView(text(g.subtitle, 14f, 0xD9FFFFFF.toInt(), Fonts.regular).apply { maxWidth = px(300f) }, LinearLayout.LayoutParams(-2, -2).apply { topMargin = px(2f); bottomMargin = px(12f) })
        col.addView(actionPill(g, white = true), LinearLayout.LayoutParams(-2, -2))
        h.addView(col, FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM).apply { topMargin = px(80f) })
        return h.also { it.layoutParams = LinearLayout.LayoutParams(-1, -2) }
    }

    // ====================================================================================================== actions
    private fun getGame(g: Game) {
        GameStore.download(g, onChange = { if (!isFinishing) render() }) { r -> if (!r.ok) Toast.makeText(this, r.error ?: "Couldn't download", Toast.LENGTH_LONG).show() }
        render()
    }

    private fun removeGame(g: Game) { GameStore.remove(g); render() }

    // ====================================================================================================== sheets
    private fun showSheet(which: String, animate: Boolean = true) {
        closeSheetNow()
        val body: View = if (which == SETTINGS) settingsBody() else (GameStore.find(which) ?: return).let { detailBody(it) }
        val scrollBody = MaxHeightScroll(this, (resources.displayMetrics.heightPixels * 0.84f).toInt()).apply {
            overScrollMode = View.OVER_SCROLL_NEVER; isVerticalScrollBarEnabled = false; addView(body)
            background = round(0xFF1C1C1E.toInt(), 30f)
        }
        val layer = FrameLayout(this)
        val dim = View(this).apply { setBackgroundColor(0x73000000); setOnClickListener { closeSheet() } }
        layer.addView(dim, FrameLayout.LayoutParams(-1, -1))
        layer.addView(scrollBody, FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM).apply { setMargins(px(8f), 0, px(8f), px(8f)) })
        root.addView(layer, root.indexOfChild(statusView), FrameLayout.LayoutParams(-1, -1))      // below the status bar, island and home indicator
        sheet = layer; sheetGame = which
        if (animate) {
            dim.alpha = 0f; dim.animate().alpha(1f).setDuration(if (Prefs.reduceMotion) 0 else 220).start()
            scrollBody.translationY = resources.displayMetrics.heightPixels.toFloat()
            scrollBody.animate().translationY(0f).setDuration(if (Prefs.reduceMotion) 0 else 320).setInterpolator(DecelerateInterpolator(2f)).start()
        }
    }

    private fun closeSheetNow() { sheet?.let { root.removeView(it) }; sheet = null }
    private fun closeSheet() {
        val s = sheet ?: return; sheet = null; sheetGame = null
        s.animate().alpha(0f).setDuration(if (Prefs.reduceMotion) 0 else 180).withEndAction { root.removeView(s) }.start()
    }

    private fun detailBody(g: Game): View {
        val b = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(px(20f), px(22f), px(20f), px(22f)) }
        val top = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        top.addView(GamesIcons.GameIcon(this, g), LinearLayout.LayoutParams(px(92f), px(92f)).apply { rightMargin = px(16f) })
        val tt = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        tt.addView(text(g.title, 24f, 0xFFFFFFFF.toInt(), Fonts.bold)); tt.addView(text(g.category, 14f, 0x94FFFFFF.toInt(), Fonts.regular))
        top.addView(tt); b.addView(top)
        b.addView(text(g.description, 15f, 0xC7FFFFFF.toInt(), Fonts.regular).apply { setLineSpacing(0f, 1.15f) }, LinearLayout.LayoutParams(-1, -2).apply { topMargin = px(16f); bottomMargin = px(16f) })
        val facts = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        fun fact(label: String, value: String) = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER; setPadding(px(6f), px(9f), px(6f), px(9f)); background = round(0x14FFFFFF, 14f)
            addView(text(label.uppercase(), 10.5f, 0x80FFFFFF.toInt(), Fonts.medium)); addView(text(value, 14f, 0xFFFFFFFF.toInt(), Fonts.bold).apply { gravity = Gravity.CENTER; maxLines = 2 })
        }
        val mode = if ("online" in g.modes) "Phone · Online" else if ("local" in g.modes) "One phone" else "Offline"
        facts.addView(fact("Players", g.playersText.replace(" players", "")), LinearLayout.LayoutParams(0, -2, 1f).apply { rightMargin = px(8f) })
        facts.addView(fact("Mode", mode), LinearLayout.LayoutParams(0, -2, 1f).apply { rightMargin = px(8f) })
        facts.addView(fact(if (g.builtin || GameStore.isImported(g)) "Size" else "Download", if (g.builtin) "Built in" else PackInstaller.format(g.size)), LinearLayout.LayoutParams(0, -2, 1f))
        b.addView(facts, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = px(12f) })
        val p = GameStore.progress(g)
        fun big(t: String, fill: Int, fg: Int, click: (() -> Unit)?) = text(t, 17f, fg, Fonts.bold).apply {
            gravity = Gravity.CENTER; setPadding(0, px(14f), 0, px(14f)); background = round(fill, 16f)
            if (click != null) setOnClickListener { Haptics.tick(this); click() }
        }
        val lp = LinearLayout.LayoutParams(-1, -2).apply { topMargin = px(8f) }
        when {
            p != null -> {
                b.addView(big("Downloading… $p%", 0x1FFFFFFF, 0xB3FFFFFF.toInt(), null), lp)
                val bar = FrameLayout(this).apply { background = round(0x24FFFFFF, 3f) }
                bar.addView(View(this).apply { setBackgroundColor(0xFF0A84FF.toInt()) }, FrameLayout.LayoutParams((px(320f) * p / 100f).toInt().coerceAtLeast(1), -1))
                b.addView(bar, LinearLayout.LayoutParams(-1, px(5f)).apply { topMargin = px(8f) })
            }
            GameStore.isImported(g) && !GameStore.installed(g) -> b.addView(big("Not available (is the SD card in?)", 0x1FFFFFFF, 0xB3FFFFFF.toInt(), null), lp)
            GameStore.installed(g) -> b.addView(big("Play", 0xFF0A84FF.toInt(), 0xFFFFFFFF.toInt()) { play(g) }, lp)
            else -> b.addView(big("Get · " + PackInstaller.format(g.size), 0xFF0A84FF.toInt(), 0xFFFFFFFF.toInt()) { getGame(g) }, lp)
        }
        if (!g.builtin && GameStore.installed(g) && p == null) b.addView(big("Remove download", 0x1FFFFFFF, 0xFFFF453A.toInt()) { removeGame(g) }, lp)
        if (g.net && GameStore.relay.isEmpty()) b.addView(text("Online play needs a server. Set one in Games settings (the gear icon).", 12.5f, 0x80FFFFFF.toInt(), Fonts.regular),
            LinearLayout.LayoutParams(-1, -2).apply { topMargin = px(10f) })
        return b
    }

    private fun settingsBody(): View {
        val b = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(px(20f), px(22f), px(20f), px(22f)) }
        b.addView(text("Games settings", 24f, 0xFFFFFFFF.toInt(), Fonts.bold))
        b.addView(text("Online server", 15f, 0xC7FFFFFF.toInt(), Fonts.regular), LinearLayout.LayoutParams(-1, -2).apply { topMargin = px(14f) })
        val input = EditText(this).apply {
            setText(GameStore.customRelay); hint = GameStore.defaultRelay.ifEmpty { "wss://your-server.example" }; setHintTextColor(0x66FFFFFF.toInt()); setTextColor(0xFFFFFFFF.toInt())
            setTextSize(TypedValue.COMPLEX_UNIT_PX, 15f * u); isSingleLine = true; inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_URI
            background = round(0x1AFFFFFF, 12f); setPadding(px(12f), px(12f), px(12f), px(12f))
        }
        b.addView(input, LinearLayout.LayoutParams(-1, -2).apply { topMargin = px(8f); bottomMargin = px(8f) })
        b.addView(text("Online rooms use a small relay server" + (if (GameStore.defaultRelay.isNotEmpty()) ". The grey address is the one that comes with the app; leave this empty to use it, or paste your own wss:// address." else " (see the relay folder in the liquid-games repo). Paste its wss:// address here.") + " Without one, games still work on one phone.", 12.5f, 0x80FFFFFF.toInt(), Fonts.regular))
        fun big(t: String, fill: Int, fg: Int, click: () -> Unit) = text(t, 17f, fg, Fonts.bold).apply {
            gravity = Gravity.CENTER; setPadding(0, px(14f), 0, px(14f)); background = round(fill, 16f); setOnClickListener { Haptics.tick(this); click() }
        }
        val lp = { LinearLayout.LayoutParams(-1, -2).apply { topMargin = px(10f) } }
        b.addView(big("Save", 0xFF0A84FF.toInt(), 0xFFFFFFFF.toInt()) {
            val v = input.text.toString().trim()
            if (v.isNotEmpty() && !GameStore.validRelay(v)) Toast.makeText(this, "That should start with wss:// (or ws:// on your own network)", Toast.LENGTH_LONG).show()
            else { GameStore.relay = v; closeSheet() }
        }, lp().apply { topMargin = px(14f) })
        b.addView(big("Check for new games", 0x1FFFFFFF, 0xFF0A84FF.toInt()) {
            GameStore.refreshCatalog(force = true) { m -> if (m != null) Toast.makeText(this, m, Toast.LENGTH_SHORT).show(); if (!isFinishing) render() }
        }, lp())
        val sd = GameStore.sdCardDir()
        if (sd == null) {
            b.addView(text(if (Prefs.gamesOnSd) "SD card not found. Downloads are on the phone until it is back." else "No SD card found for downloads.", 12.5f, 0x80FFFFFF.toInt(), Fonts.regular), lp())
        } else {
            val on = Prefs.gamesOnSd
            b.addView(big("Downloads on SD card: " + if (on) "On" else "Off", 0x1FFFFFFF, if (on) 0xFF30D158.toInt() else 0xFF0A84FF.toInt()) {
                val toSd = !Prefs.gamesOnSd
                Background.io.execute {
                    val moved = GameStore.moveDownloads(toSd)
                    runOnUiThread {
                        Toast.makeText(this, (if (toSd) "Downloads now go to the SD card" else "Downloads now go to the phone") + if (moved > 0) ". Moved $moved game${if (moved == 1) "" else "s"}." else ".", Toast.LENGTH_SHORT).show()
                        if (!isFinishing) { closeSheet(); render() }
                    }
                }
            }, lp())
            b.addView(text("Games stay on the card. Without the card they show as not downloaded and come back when it is in again.", 12.5f, 0x80FFFFFF.toInt(), Fonts.regular), lp())
        }
        val n = GameStore.downloaded().size
        b.addView(big("Remove all downloads" + if (n > 0) " ($n)" else "", 0x1FFFFFFF, if (n > 0) 0xFFFF453A.toInt() else 0x66FF453A) { if (n > 0) { GameStore.removeAll(); closeSheet(); render() } }, lp())
        b.addView(big("Done", 0x1FFFFFFF, 0xFFFFFFFF.toInt()) { closeSheet() }, lp())
        return b
    }

    // ====================================================================================================== importing a game from this phone or the SD card
    private fun pickGame() {
        val i = Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("*/*")
            .putExtra(Intent.EXTRA_MIME_TYPES, arrayOf("text/html", "application/zip", "application/x-zip-compressed", "application/octet-stream"))
        try { startActivityForResult(i, REQ_IMPORT) } catch (_: Exception) { Toast.makeText(this, "No file picker found on this phone", Toast.LENGTH_LONG).show() }
    }

    @Deprecated("Result of the file picker")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == REQ_IMPORT && resultCode == RESULT_OK) data?.data?.let { scanImport(it) }
    }

    private fun notice(title: String, msg: String) = showAlert(title, msg, null, null, "OK", false, null) { _, _ -> }

    /** Looks at the picked file (size, first 64 KB, or a zip's list of entries; never the whole file) and decides what to tell you. */
    private fun scanImport(uri: Uri) {
        showBusy("Checking the file\u2026")
        Background.io.execute {
            var name: String? = null
            var plan: LocalGameImporter.Plan? = null
            try {
                ImportSource(this, uri).use { src ->
                    name = src.name
                    val header = src.header()
                    when (LocalGameImporter.detectKind(src.name, header)) {
                        LocalGameImporter.Kind.HTML -> plan = LocalGameImporter.planHtml(if (src.size > 0) src.size else header.size.toLong(), header)
                        LocalGameImporter.Kind.ZIP -> {
                            val ra = src.randomAccess()
                            val size = if (src.size > 0) src.size else (ra?.length ?: 0L)
                            plan = if (ra == null) LocalGameImporter.planZipUnknown(size)
                            else try { LocalGameImporter.planZip(LocalGameImporter.readEntries(ra), ra.length) } catch (e: LocalGameImporter.ImportException) { LocalGameImporter.errorPlan(e.message ?: "That zip can't be used.", size) }
                        }
                        null -> {}
                    }
                }
            } catch (_: Exception) { plan = null }
            runOnUiThread { hideBusy(); if (!isFinishing) afterScan(uri, name, plan) }
        }
    }

    private fun afterScan(uri: Uri, name: String?, plan: LocalGameImporter.Plan?) {
        if (plan == null) { notice("Can't import this", "That doesn't look like a web game. Pick an .html page, or a .zip with an index.html in it."); return }
        if (plan.error != null) { notice("Can't import this", plan.error); return }
        val free = GameStore.freeBytes()
        val space = LocalGameImporter.spaceVerdict(free, plan.archiveBytes, plan.unpackedBytes, GameStore.onSd)
        if (space == LocalGameImporter.Space.BLOCKED) {
            val need = maxOf((plan.archiveBytes * 2.5).toLong(), plan.unpackedBytes ?: 0L)
            notice("Not enough space", "This needs about ${PackInstaller.format(need)} free where games are kept, and only ${PackInstaller.format(free)} is free." + if (GameStore.sdCardDir() != null && !GameStore.onSd) " Turn on Downloads on SD card in Games settings to use the card." else "")
            return
        }
        val msgs = plan.warnings.map { LocalGameImporter.warningText(it, plan.archiveBytes, plan.unpackedBytes) }.distinct().toMutableList()
        if (space == LocalGameImporter.Space.TIGHT_INTERNAL) msgs.add("It would use more than 15% of the free space left on this phone." + if (GameStore.sdCardDir() != null) " Turn on Downloads on SD card in Games settings to keep it on the card." else "")
        val ask = { showAlert("Name this game", null, LocalGameImporter.cleanTitle(LocalGameImporter.titleFromFileName(name), "Imported game"), null, "Import", false, "Cancel") { t, _ -> doImport(uri, name, plan, t) } }
        if (msgs.isEmpty()) ask() else showAlert("Heavy game", msgs.joinToString("\n\n"), null, null, "Import Anyway", false, "Cancel") { _, _ -> ask() }
    }

    private fun doImport(uri: Uri, name: String?, plan: LocalGameImporter.Plan, rawTitle: String) {
        val title = LocalGameImporter.cleanTitle(rawTitle, LocalGameImporter.titleFromFileName(name))
        showBusy("Importing \u201C$title\u201D\u2026")
        Background.io.execute {
            val id = LocalGameImporter.newId(); val dir = GameStore.dir
            val res = try {
                ImportSource(this, uri).use { src -> src.open().use { s -> if (plan.kind == LocalGameImporter.Kind.HTML) LocalGameImporter.importHtml(s, dir, id) else LocalGameImporter.importZip(s, plan, dir, id) } }
            } catch (e: Exception) { LocalGameImporter.ImportResult(false, "Couldn't read the file.") }
            if (res.ok) GameStore.addImported(LocalIndex.Item(id, title, PackInstaller.sizeOnDisk(java.io.File(dir, id)), plan.heavy, System.currentTimeMillis()))
            runOnUiThread {
                hideBusy()
                if (isFinishing) return@runOnUiThread
                if (res.ok) { Toast.makeText(this, "Imported \u201C$title\u201D", Toast.LENGTH_SHORT).show(); render() } else notice("Import failed", res.error ?: "Something went wrong.")
            }
        }
    }

    private fun importedButtons(g: Game): View {
        val b = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; gravity = Gravity.END }
        if (GameStore.installed(g)) b.addView(pill("Play", PackInstaller.format(g.size)) { play(g) })
        else b.addView(text("Not available", 12.5f, 0x80FFFFFF.toInt(), Fonts.regular))
        b.addView(pill("Remove", null, red = true) { removeGame(g) })
        return b
    }

    private fun showAlert(title: String, message: String?, initial: String?, check: String?, primary: String, destructive: Boolean, cancel: String?, done: (String, Boolean) -> Unit) {
        hideAlert()
        val v = GameAlert.build(this, u, title, message, initial, check, primary, destructive, cancel, { t, c -> hideAlert(); done(t, c) }, { hideAlert() })
        alertView = v
        root.addView(v, root.indexOfChild(statusView), FrameLayout.LayoutParams(-1, -1))
    }
    private fun hideAlert() { exitFlow.dismiss(); removeAlertView() }
    /** Takes the alert off the screen without touching the leave flow (its callbacks have already moved it on). */
    private fun removeAlertView() { alertView?.let { root.removeView(it) }; alertView = null; player?.importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_AUTO; reassertImmersive() }

    private fun showBusy(msg: String) {
        hideBusy()
        val layer = FrameLayout(this).apply { setBackgroundColor(0x99000000.toInt()); isClickable = true }
        val card = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER; setPadding(px(26f), px(22f), px(26f), px(22f)); background = round(0xF52C2C2E.toInt(), 22f) }
        card.addView(android.widget.ProgressBar(this).apply { isIndeterminate = true }, LinearLayout.LayoutParams(px(36f), px(36f)))
        card.addView(text(msg, 15f, 0xFFFFFFFF.toInt(), Fonts.medium).apply { gravity = Gravity.CENTER }, LinearLayout.LayoutParams(-2, -2).apply { topMargin = px(12f) })
        layer.addView(card, FrameLayout.LayoutParams(-2, -2, Gravity.CENTER))
        busyView = layer; root.addView(layer, root.indexOfChild(statusView), FrameLayout.LayoutParams(-1, -1))
    }
    private fun hideBusy() { busyView?.let { root.removeView(it) }; busyView = null }

    // ====================================================================================================== playing
    private inner class Host {
        /** The room server address for online games (empty if none is set). */
        @JavascriptInterface fun relay(): String = GameStore.relay
        /** True while Android's battery saver is on: games lower their frame rate. */
        @JavascriptInterface fun lowPower(): Boolean = SystemStateMonitor.powerSave || com.liquidos.launcher.core.UltraSaver.active
    }

    @SuppressLint("SetJavaScriptEnabled", "AddJavascriptInterface")
    /** Plays [g]; a heavy imported game on a low-memory phone or in battery saver gets a heads-up first (with "don't warn again for this game"). */
    private fun play(g: Game) {
        if (player != null || !GameStore.installed(g)) return
        val item = GameStore.importedItem(g.id)
        if (item != null) {
            val mi = android.app.ActivityManager.MemoryInfo(); (getSystemService(ACTIVITY_SERVICE) as android.app.ActivityManager).getMemoryInfo(mi)
            val reasons = LocalGameImporter.launchReasons(item.heavy, item.size, item.warnOff, mi.totalMem, mi.lowMemory, com.liquidos.launcher.core.UltraSaver.active || SystemStateMonitor.powerSave)
            if (reasons.isNotEmpty()) {
                closeSheet()
                val msg = "This is a heavy game. " + reasons.joinToString(" ") { if (it == LocalGameImporter.LaunchReason.LOW_RAM) "This phone has little memory, so close other apps first or it may lag or close." else "Battery saver is on: expect a lower frame rate and faster battery drain." }
                showAlert("Heavy game", msg, null, "Don't warn again for this game", "Play Anyway", false, "Cancel") { _, checked -> if (checked) GameStore.setWarnOff(g.id); startPlay(g) }
                return
            }
        }
        startPlay(g)
    }

    private fun startPlay(g: Game) {
        if (player != null || !GameStore.installed(g)) return
        closeSheet()
        val frame = FrameLayout(this).apply { setBackgroundColor(0xFF000000.toInt()); isClickable = true }
        val allowed = GameStore.allowedPrefixes()
        val largeAssetLoader = if (g.isLarge) {
            WebViewAssetLoader.Builder()
                .addPathHandler("/eagler/", object : WebViewAssetLoader.PathHandler {
                    override fun handle(path: String): WebResourceResponse? {
                        if (path != "${g.id}/index.html") return null
                        val file = GameStore.largeGameFile(g) ?: return null
                        return WebResourceResponse("text/html", "UTF-8", file.inputStream())
                    }
                })
                .build()
        } else null

        var guardRef: RendererGuard? = null
        val wv = WebView(this).apply {
            setBackgroundColor(0xFF000000.toInt()); overScrollMode = View.OVER_SCROLL_NEVER
            isVerticalScrollBarEnabled = false; isHorizontalScrollBarEnabled = false
            settings.apply {
                javaScriptEnabled = true
                domStorageEnabled = true
                allowFileAccess = !g.isLarge
                allowContentAccess = false
                @Suppress("DEPRECATION") allowFileAccessFromFileURLs =
                    !g.isLarge && GameStore.isImported(g)
                databaseEnabled = g.isLarge || GameStore.isImported(g)
                @Suppress("DEPRECATION") allowUniversalAccessFromFileURLs = false
                blockNetworkLoads = !g.net
                javaScriptCanOpenWindowsAutomatically = false
                setSupportMultipleWindows(false); setSupportZoom(false); builtInZoomControls = false
                mediaPlaybackRequiresUserGesture = false
                cacheMode = WebSettings.LOAD_NO_CACHE
                @Suppress("DEPRECATION") saveFormData = false
            }
            setLayerType(View.LAYER_TYPE_HARDWARE, null)
            addJavascriptInterface(Host(), "LiquidHost")
            webViewClient = object : WebViewClient() {
                private fun ok(url: String) = allowed.any { url.startsWith(it) }
                private fun isEaglerOrigin(uri: Uri) =
                    uri.scheme == "https" &&
                    uri.host == "appassets.androidplatform.net" &&
                    uri.path?.startsWith("/eagler/${g.id}/") == true
                private fun blocked() = WebResourceResponse(
                    "text/plain", "utf-8", 403, "Blocked", emptyMap(),
                    java.io.ByteArrayInputStream(ByteArray(0))
                )

                override fun shouldOverrideUrlLoading(v: WebView, r: WebResourceRequest) =
                    if (g.isLarge) !isEaglerOrigin(r.url) else !ok(r.url.toString())

                // In battery saver / Ultra Saver, cap requestAnimationFrame to about 20 FPS.
                override fun onPageStarted(v: WebView, url: String?, favicon: android.graphics.Bitmap?) {
                    playPageReady = false
                    guardRef?.evaluate(RAF_CAP)
                }

                override fun onPageFinished(v: WebView, url: String?) { if (web === v) playPageReady = true }

                // The renderer process died (crash or killed for memory). Returning true keeps the app alive; the dead WebView must
                // never be used again, so it is only destroyed (by its guard) once its frame is gone.
                override fun onRenderProcessGone(v: WebView, detail: android.webkit.RenderProcessGoneDetail): Boolean {
                    val g = guardRef
                    if (g != null && web === v && g.onRendererGone()) {
                        closeGame(false)
                        notice("The game stopped", "The game's display process ended unexpectedly, so it was closed.")
                    } else g?.onRendererGone()
                    return true
                }

                override fun shouldInterceptRequest(v: WebView, r: WebResourceRequest): WebResourceResponse? {
                    if (g.isLarge) {
                        largeAssetLoader?.shouldInterceptRequest(r.url)?.let { return it }
                        if (r.url.host == "appassets.androidplatform.net") return blocked()
                        return if (g.net) null else blocked()
                    }
                    return if (ok(r.url.toString())) null else blocked()
                }
            }
        }
        web = wv
        val guard = RendererGuard(WebViewHandle(wv)); guardRef = guard; webGuard = guard
        frame.addView(wv, FrameLayout.LayoutParams(-1, -1))
        val immersiveGame = PlayWindowPolicy.immersiveLandscape(g)
        playPageReady = false
        // another kind of game: hand back the manifest orientation (sensor) that leaving Eaglercraft replaced with portrait, so it can rotate again
        if (!immersiveGame) playOrientation.restoreForOtherGame()?.let { requestedOrientation = it }
        val back = text("‹  Games", 14f, 0xFFFFFFFF.toInt(), Fonts.medium).apply {
            gravity = Gravity.CENTER; setPadding(px(14f), px(6f), px(14f), px(7f))
            background = GradientDrawable().apply { setColor(0x73000000); cornerRadius = px(40f).toFloat(); setStroke(1, 0x33FFFFFF) }
            setOnClickListener { Haptics.tick(this); requestLeaveEaglercraft() }
        }
        frame.addView(back, FrameLayout.LayoutParams(-2, -2, Gravity.TOP or Gravity.START).apply { topMargin = (if (immersiveGame) 0 else statusH) + px(4f); leftMargin = px(12f) })
        player = frame
        if (immersiveGame) { playFrame = frame; enterImmersivePlay(); applyPlayPad(PlayWindowPolicy.NO_PAD) }
        // under the status bar, island and home indicator, which were added after the pages
        root.addView(frame, root.indexOfChild(tabs) + 1, FrameLayout.LayoutParams(-1, -1))
        tabs.visibility = View.GONE
        frame.alpha = 0f; frame.scaleX = 0.96f; frame.scaleY = 0.96f
        frame.animate().alpha(1f).scaleX(1f).scaleY(1f).setDuration(if (Prefs.reduceMotion) 0 else 220).start()
        guard.load(GameStore.url(g))
    }

    /**
     * Closes the game in two halves. The first is immediate: the game is no longer "playing", the window goes back to the hub. The second (remove the
     * frame, stop and destroy the WebView, redraw the hub) runs when the fade ends, or at once if there is no fade. It lives in [closeFinish], is run
     * through [finishPendingClose] only, and clears itself first, so it runs exactly once however the fade, a repeated call or [onDestroy] race.
     */
    private fun closeGame(animate: Boolean) {
        val f = player ?: return          // a repeated request finds nothing left to close
        player = null
        val guard = webGuard; web = null; webGuard = null
        val eagler = immersivePlay                  // read before leaveImmersivePlay() resets it
        playPageReady = false
        guard?.beginClose()
        leaveImmersivePlay()
        tabs.visibility = View.VISIBLE
        // the frame keeps its cutout padding (and keeps following the insets) until the fade has finished and it is removed
        val finish = Runnable {
            if (playFrame === f) { playFrame = null; cutout.reset() }
            f.setPadding(0, 0, 0, 0); root.removeView(f)
            guard?.finishClose()                    // the guard destroys the WebView exactly once (and only destroy() if its renderer died)
            if (!isDestroyed) render()
        }
        finishPendingClose()                        // a close that was still fading (only reachable from outside the dialogs) is completed first, never overwritten
        closeFrame = f; closeFinish = finish
        closingEagler = eagler && animate
        if (animate) f.animate().alpha(0f).setDuration(if (Prefs.reduceMotion) 0 else 160).withEndAction { finishPendingClose() }.start() else finishPendingClose()
    }

    /** Runs the second half of a close now if it has not run yet; does nothing otherwise. Safe to call from the fade, from [onDestroy], or twice. */
    private fun finishPendingClose() {
        val finish = closeFinish ?: return
        val f = closeFrame
        closeFinish = null; closeFrame = null; closingEagler = false      // cleared first: nothing below can start it a second time
        f?.animate()?.cancel()                                           // a fade still running must not fire its end action on a destroyed frame
        finish.run()
    }

    /** The real WebView behind a [RendererGuard]. */
    private class WebViewHandle(private val wv: WebView) : WebHandle {
        override fun load(url: String) = wv.loadUrl(url)
        override fun evaluate(js: String) = wv.evaluateJavascript(js, null)
        override fun onPause() = wv.onPause()
        override fun onResume() = wv.onResume()
        override fun pauseTimers() = wv.pauseTimers()
        override fun resumeTimers() = wv.resumeTimers()
        override fun stopLoading() = wv.stopLoading()
        override fun loadBlank() = wv.loadUrl("about:blank")
        override fun removeAllViews() = wv.removeAllViews()
        override fun destroy() = wv.destroy()
    }

    /** A ScrollView that never grows past [max] pixels, so a sheet always leaves room above it. */
    private class MaxHeightScroll(ctx: android.content.Context, private val max: Int) : ScrollView(ctx) {
        override fun onMeasure(w: Int, h: Int) { super.onMeasure(w, MeasureSpec.makeMeasureSpec(max, MeasureSpec.AT_MOST)) }
    }

    private companion object {
        const val SETTINGS = "__settings"
        const val REQ_IMPORT = 4711
        const val RAF_CAP = "(function(){if(window.__rafCap)return;window.__rafCap=1;var raf=window.requestAnimationFrame.bind(window),caf=window.cancelAnimationFrame.bind(window),m={},n=0,t=0,v=false;" +
            "function low(){var x=Date.now();if(x-t>1000){t=x;try{v=!!(window.LiquidHost&&LiquidHost.lowPower&&LiquidHost.lowPower());}catch(e){v=false;}}return v;}" +
            "window.requestAnimationFrame=function(cb){if(!low())return raf(cb);var id=--n;m[id]=setTimeout(function(){delete m[id];cb(performance.now());},50);return id;};" +
            "window.cancelAnimationFrame=function(id){if(id<0){clearTimeout(m[id]);delete m[id];}else caf(id);};})();"
    }

}
