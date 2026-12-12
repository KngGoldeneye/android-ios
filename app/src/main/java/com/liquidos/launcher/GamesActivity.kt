package com.liquidos.launcher

import android.annotation.SuppressLint
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Shader
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import android.text.TextUtils
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import com.liquidos.launcher.core.DeviceProfile
import com.liquidos.launcher.core.IosIconPackManager
import com.liquidos.launcher.core.Prefs
import com.liquidos.launcher.ui.Fonts
import com.liquidos.launcher.ui.Haptics
import com.liquidos.launcher.ui.HomeIndicatorView
import com.liquidos.launcher.ui.IslandView
import com.liquidos.launcher.ui.StatusBarView
import com.liquidos.launcher.ui.dp
import com.liquidos.launcher.ui.dpi
import org.json.JSONObject

/** One game from games.json. [entry] is relative to the games folder. */
class Game(val id: String, val title: String, val subtitle: String, val icon: String, val color1: Int, val color2: Int, val entry: String)

/**
 * The launcher's own Games app. Lists the games shipped in assets/games (see games.json there, which mirrors the games repo)
 * and plays each one full-screen in a locked-down WebView: scripts and local storage are on (for scores), but the page cannot
 * load anything from the network or from outside the games folder. Nothing is installed and no other app is started.
 */
class GamesActivity : Activity() {

    private lateinit var root: FrameLayout
    private lateinit var list: ScrollView
    private var player: FrameLayout? = null
    private var web: WebView? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_FULLSCREEN)
        root = FrameLayout(this).apply { setBackgroundColor(0xFF000000.toInt()) }
        setContentView(root)
        root.setOnApplyWindowInsetsListener { _, insets ->
            val r = insets.displayCutout?.boundingRects?.firstOrNull { it.top <= 1 }?.let { android.graphics.RectF(it) }
            if (r != com.liquidos.launcher.ui.Island.cutout) com.liquidos.launcher.ui.Island.cutout = r
            insets
        }
        val sb = DeviceProfile(this, Prefs.gridCols).statusBarH
        list = buildList(sb)
        root.addView(list, FrameLayout.LayoutParams(-1, -1))
        root.addView(StatusBarView(this).apply { darkContent = false }, FrameLayout.LayoutParams(-1, sb))
        root.addView(IslandView(this), FrameLayout.LayoutParams(-1, sb))
        // home indicator: swipe up to go home, like every iOS app
        val ind = HomeIndicatorView(this).apply { forceDark = false }
        val zone = DeviceProfile(this, Prefs.gridCols).homeIndicatorZone
        root.addView(ind, FrameLayout.LayoutParams(-1, zone, Gravity.BOTTOM))
        var startY = 0f
        ind.setOnTouchListener { _, e ->
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> startY = e.rawY
                MotionEvent.ACTION_UP -> if (startY - e.rawY > dp(30f)) goHome()
            }
            true
        }
    }

    private fun goHome() {
        startActivity(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        finish()
    }

    override fun onResume() { super.onResume(); immersive(); web?.onResume() }
    override fun onPause() { web?.onPause(); super.onPause() }
    override fun onWindowFocusChanged(hasFocus: Boolean) { super.onWindowFocusChanged(hasFocus); if (hasFocus) immersive() }
    override fun onDestroy() { closeGame(); super.onDestroy() }

    @Suppress("DEPRECATION")
    private fun immersive() {
        window.decorView.systemUiVisibility = (View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY or View.SYSTEM_UI_FLAG_FULLSCREEN
            or View.SYSTEM_UI_FLAG_HIDE_NAVIGATION or View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
            or View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION or View.SYSTEM_UI_FLAG_LAYOUT_STABLE)
    }

    @Deprecated("Back closes the game, then the Games app")
    override fun onBackPressed() { if (player != null) closeGame() else super.onBackPressed() }

    // ---------------------------------------------------------------------------------------- game list
    private fun loadGames(): List<Game> = try {
        val json = JSONObject(assets.open("games/games.json").bufferedReader().use { it.readText() })
        val arr = json.getJSONArray("games")
        (0 until arr.length()).mapNotNull { i ->
            val o = arr.getJSONObject(i)
            val entry = o.optString("entry")
            // only plain relative paths inside the games folder
            if (entry.isEmpty() || entry.startsWith("/") || entry.contains("..") || entry.contains(":")) null
            else Game(o.getString("id"), o.getString("title"), o.optString("subtitle"), o.optString("icon", "🎮"),
                color(o.optString("color1"), 0xFF5E5CE6.toInt()), color(o.optString("color2"), 0xFF3634A3.toInt()), entry)
        }
    } catch (_: Exception) { emptyList() }

    private fun color(s: String, def: Int) = try { Color.parseColor(s) } catch (_: Exception) { def }

    private fun buildList(statusH: Int): ScrollView {
        val games = loadGames()
        val col = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dpi(18f), statusH + dpi(8f), dpi(18f), dpi(80f)) }
        col.addView(TextView(this).apply {
            text = "Games"; textSize = 34f; typeface = Fonts.bold; setTextColor(0xFFFFFFFF.toInt()); setPadding(dpi(2f), dpi(10f), 0, dpi(2f))
        })
        col.addView(TextView(this).apply {
            text = if (games.isEmpty()) "No games found." else "Play right here. Nothing to install."
            textSize = 14f; setTextColor(0x99FFFFFF.toInt()); setPadding(dpi(3f), 0, 0, dpi(16f))
        })
        for (pair in games.chunked(2)) {
            val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
            for (g in pair) row.addView(GameCard(this, g).apply { setOnClickListener { Haptics.tick(this); play(g) } },
                LinearLayout.LayoutParams(0, dpi(196f), 1f).apply { setMargins(dpi(6f), dpi(6f), dpi(6f), dpi(6f)) })
            if (pair.size == 1) row.addView(View(this), LinearLayout.LayoutParams(0, 1, 1f))
            col.addView(row)
        }
        col.addView(TextView(this).apply {
            text = "More games are coming."; textSize = 12f; setTextColor(0x66FFFFFF.toInt()); gravity = Gravity.CENTER; setPadding(0, dpi(24f), 0, 0)
        })
        return ScrollView(this).apply { overScrollMode = View.OVER_SCROLL_NEVER; isVerticalScrollBarEnabled = false; addView(col) }
    }

    // ---------------------------------------------------------------------------------------- playing
    @SuppressLint("SetJavaScriptEnabled")
    private fun play(g: Game) {
        if (player != null) return
        val frame = FrameLayout(this).apply { setBackgroundColor(0xFF000000.toInt()); isClickable = true }
        val wv = WebView(this).apply {
            setBackgroundColor(0xFF000000.toInt())
            overScrollMode = View.OVER_SCROLL_NEVER; isVerticalScrollBarEnabled = false; isHorizontalScrollBarEnabled = false
            settings.apply {
                javaScriptEnabled = true            // the games are scripts
                domStorageEnabled = true            // best scores (localStorage)
                allowFileAccess = true              // file:///android_asset only; see shouldInterceptRequest
                allowContentAccess = false
                @Suppress("DEPRECATION") allowFileAccessFromFileURLs = false
                @Suppress("DEPRECATION") allowUniversalAccessFromFileURLs = false
                blockNetworkLoads = true            // a game can't phone home
                javaScriptCanOpenWindowsAutomatically = false
                setSupportMultipleWindows(false); setSupportZoom(false); builtInZoomControls = false
                mediaPlaybackRequiresUserGesture = false
                cacheMode = WebSettings.LOAD_NO_CACHE
                @Suppress("DEPRECATION") saveFormData = false
            }
            webViewClient = object : WebViewClient() {
                private fun allowed(url: String) = url.startsWith(BASE)
                override fun shouldOverrideUrlLoading(v: WebView, r: WebResourceRequest) = !allowed(r.url.toString())
                override fun shouldInterceptRequest(v: WebView, r: WebResourceRequest): WebResourceResponse? =
                    if (allowed(r.url.toString())) null else WebResourceResponse("text/plain", "utf-8", 403, "Blocked", emptyMap(), java.io.ByteArrayInputStream(ByteArray(0)))
            }
        }
        web = wv
        frame.addView(wv, FrameLayout.LayoutParams(-1, -1))
        // "‹ Games" capsule, top-left under the status bar
        val back = TextView(this).apply {
            text = "‹  Games"; textSize = 14f; typeface = Fonts.medium; setTextColor(0xFFFFFFFF.toInt()); gravity = Gravity.CENTER
            setPadding(dpi(14f), dpi(6f), dpi(14f), dpi(7f))
            background = GradientDrawable().apply { setColor(0x66000000); cornerRadius = dp(20f); setStroke(1, 0x33FFFFFF) }
            setOnClickListener { Haptics.tick(this); closeGame() }
        }
        val sb = DeviceProfile(this, Prefs.gridCols).statusBarH
        frame.addView(back, FrameLayout.LayoutParams(-2, -2, Gravity.TOP or Gravity.START).apply { topMargin = sb + dpi(4f); leftMargin = dpi(12f) })
        player = frame
        // sits under the status bar, island and home indicator, which were added after the list
        root.addView(frame, 1, FrameLayout.LayoutParams(-1, -1))
        frame.alpha = 0f; frame.scaleX = 0.96f; frame.scaleY = 0.96f
        frame.animate().alpha(1f).scaleX(1f).scaleY(1f).setDuration(if (Prefs.reduceMotion) 0 else 220).start()
        wv.loadUrl(BASE + g.entry)
    }

    private fun closeGame() {
        val f = player ?: return
        player = null
        val wv = web; web = null
        f.animate().alpha(0f).setDuration(if (Prefs.reduceMotion) 0 else 160).withEndAction {
            root.removeView(f)
            wv?.apply { stopLoading(); loadUrl("about:blank"); removeAllViews(); destroy() }
        }.start()
    }

    private companion object { const val BASE = "file:///android_asset/games/" }
}

/** A game tile: gradient squircle with its emoji, the title and a two-line subtitle. */
private class GameCard(ctx: Context, private val g: Game) : View(ctx) {
    private val p = Paint(Paint.ANTI_ALIAS_FLAG)
    private val title = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFFFFFFFF.toInt(); typeface = Fonts.medium }
    private val sub = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { color = 0x99FFFFFF.toInt(); typeface = Fonts.regular }
    private var press = 0f
    init { isClickable = true }

    override fun onDraw(c: Canvas) {
        val s = width * 0.74f
        val l = (width - s) / 2f
        val sc = 1f - 0.06f * press
        c.save(); c.scale(sc, sc, width / 2f, s / 2f); c.translate(l, 0f)
        p.shader = LinearGradient(0f, 0f, s * 0.3f, s, g.color1, g.color2, Shader.TileMode.CLAMP)
        c.drawPath(IosIconPackManager.squircle(s), p)
        p.shader = null
        p.textAlign = Paint.Align.CENTER; p.textSize = s * 0.5f; p.color = 0xFFFFFFFF.toInt()
        val fm = p.fontMetrics
        c.drawText(g.icon, s / 2f, s / 2f - (fm.ascent + fm.descent) / 2f, p)
        c.restore()
        title.textSize = dp(15f); sub.textSize = dp(12f)
        val ty = s + dp(10f)
        c.drawText(TextUtils.ellipsize(g.title, title, width - dp(4f), TextUtils.TruncateAt.END).toString(), l + dp(2f), ty + title.textSize, title)
        val lay = StaticLayout.Builder.obtain(g.subtitle, 0, g.subtitle.length, sub, (width - l * 2).toInt())
            .setMaxLines(2).setEllipsize(TextUtils.TruncateAt.END).setAlignment(Layout.Alignment.ALIGN_NORMAL).build()
        c.save(); c.translate(l + dp(2f), ty + title.textSize + dp(3f)); lay.draw(c); c.restore()
    }

    override fun onTouchEvent(e: MotionEvent): Boolean {
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> { press = 1f; invalidate() }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> { press = 0f; invalidate() }
        }
        return super.onTouchEvent(e)
    }
}
