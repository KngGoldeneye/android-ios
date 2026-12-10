package com.liquidos.launcher.overlay

import android.Manifest
import android.app.SearchManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.provider.ContactsContract
import android.text.Editable
import android.text.TextWatcher
import android.view.Gravity
import android.view.KeyEvent
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.EditText
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.liquidos.launcher.R
import com.liquidos.launcher.core.AppInfo
import com.liquidos.launcher.core.AppRepository
import com.liquidos.launcher.core.IosIconPackManager
import com.liquidos.launcher.ui.AppTileView
import com.liquidos.launcher.ui.Fonts
import com.liquidos.launcher.ui.Glyphs
import com.liquidos.launcher.ui.LiquidGlassView
import com.liquidos.launcher.ui.WallpaperView
import com.liquidos.launcher.ui.dp
import com.liquidos.launcher.ui.dpi
import java.util.Locale

/** iOS Spotlight: floating Liquid Glass search field, Siri Suggestions row, live app + contact results. */
class SpotlightOverlay(context: Context, host: OverlayHost) : SystemOverlay(context, host) {

    override val dismissDirection = Dismiss.UP
    override val dismissDistance: Float get() = height * 0.3f

    private val backdrop = WallpaperView(context).apply { blurred = true; dim = 0.35f }
    private val column = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
    private val field = LiquidGlassView(context)
    private val input = EditText(context)
    private val suggestTitle = TextView(context)
    private val showMore = TextView(context)
    private val titleRow = LinearLayout(context)
    private val suggestCard = LiquidGlassView(context)
    private val suggestRow = LinearLayout(context)
    private val suggestRow2 = LinearLayout(context)
    private var moreSuggestions = false
    private val results = RecyclerView(context)
    private val adapter = ResultAdapter()
    private val io = com.liquidos.launcher.core.Background.serial()
    private val main = Handler(Looper.getMainLooper())
    private var queryToken = 0
    private val W = host.profile.screenW.toFloat()
    private fun px(f: Float) = (W * f).toInt()
    private var kbInset = 0
    private val basePad = px(0.0227f)

    sealed class Row {
        class Header(val title: String) : Row()
        class App(val app: AppInfo) : Row()
        class Contact(val name: String, val uri: Uri, val photo: Bitmap?) : Row()
        class Action(val title: String, val run: () -> Unit) : Row()
    }

    /** The search field sits at the bottom (iOS 26 style), so it must ride above the keyboard: the window is not resized, we pad by hand. */
    private val kbListener = android.view.ViewTreeObserver.OnGlobalLayoutListener {
        val r = android.graphics.Rect(); getWindowVisibleDisplayFrame(r)
        val screenH = host.profile.screenH
        val kb = (screenH - r.bottom).coerceAtLeast(0)
        val inset = if (kb > screenH * 0.15f) kb else 0
        if (inset != kbInset) { kbInset = inset; column.setPadding(column.paddingLeft, column.paddingTop, column.paddingRight, basePad + inset) }
    }

    init {
        addView(backdrop, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
        addView(column, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
        // reference (750px wide): "Siri Suggestions" centred at y=82, the panel spans x 33-717 / y 112-331, the field x 16-734 / y 757-851
        column.setPadding(px(0.044f), host.profile.statusBarH, px(0.044f), basePad)

        // header: "Siri Suggestions" … "Show More"
        for (t in listOf(suggestTitle, showMore)) {
            t.setTextColor(0xCCFFFFFF.toInt()); t.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX, W * 0.0373f); t.typeface = Fonts.medium
            t.gravity = Gravity.CENTER_VERTICAL
        }
        suggestTitle.text = "Siri Suggestions"; showMore.text = "Show More"
        showMore.setOnClickListener { moreSuggestions = !moreSuggestions; showMore.text = if (moreSuggestions) "Show Less" else "Show More"; buildSuggestions() }
        titleRow.orientation = LinearLayout.HORIZONTAL
        titleRow.addView(suggestTitle, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 1f))
        titleRow.addView(showMore, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.MATCH_PARENT))
        titleRow.setPadding(0, 0, 0, 0)
        column.addView(titleRow, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, px(0.056f)).apply { topMargin = px(0.028f) })

        // suggestions panel (corner ~55px, 4 x 120px icons on a 168px pitch, labels 22.5px)
        suggestCard.cornerRadius = W * 0.073f
        val rows = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL; setPadding(px(0.008f), px(0.036f), px(0.008f), px(0.012f)) }
        for (r in listOf(suggestRow, suggestRow2)) r.orientation = LinearLayout.HORIZONTAL
        rows.addView(suggestRow, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT))
        rows.addView(suggestRow2, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT))
        suggestCard.addView(rows, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
        column.addView(suggestCard, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { topMargin = px(0.012f) })

        results.layoutManager = LinearLayoutManager(context)
        results.adapter = adapter
        results.overScrollMode = View.OVER_SCROLL_NEVER
        column.addView(results, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f).apply { topMargin = px(0.04f) })

        // search field, bottom: pill 94px tall, magnifier at x 44, placeholder at x 100
        val glass = object : View(context) {
            override fun onDraw(c: android.graphics.Canvas) = Glyphs.draw(c, Glyphs.G.SEARCH, width / 2f, height / 2f, height * 0.95f, 0xE6FFFFFF.toInt())
        }
        field.cornerRadius = W * 0.2f
        field.glassStyle = LiquidGlassView.STYLE_LIGHT
        val inner = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; setPadding(px(0.0373f), 0, px(0.03f), 0) }
        inner.addView(glass, LinearLayout.LayoutParams(px(0.0427f), px(0.0427f)))
        input.background = null
        input.hint = "Search"
        input.setHintTextColor(0x99FFFFFF.toInt()); input.setTextColor(0xFFFFFFFF.toInt())
        input.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX, W * 0.0467f); input.typeface = Fonts.regular; input.isSingleLine = true
        input.imeOptions = EditorInfo.IME_ACTION_SEARCH or EditorInfo.IME_FLAG_NO_EXTRACT_UI or EditorInfo.IME_FLAG_NO_FULLSCREEN
        input.setPadding(px(0.0213f), 0, 0, 0)
        inner.addView(input, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 1f))
        field.addView(inner, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
        inner.addView(com.liquidos.launcher.ui.ClearButtonView(context, input, 0x99FFFFFF.toInt()), LinearLayout.LayoutParams(px(0.0427f), px(0.0427f)))
        column.addView(field, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, px(0.1253f)).apply { leftMargin = -px(0.0227f); rightMargin = -px(0.0227f) })

        input.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
            override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
            override fun afterTextChanged(s: Editable?) = search(s?.toString().orEmpty())
        })
        input.setOnEditorActionListener { _, action, ev ->
            if (action == EditorInfo.IME_ACTION_SEARCH || ev?.keyCode == KeyEvent.KEYCODE_ENTER) {
                adapter.rows.firstOrNull { it is Row.App }?.let { host.launch((it as Row.App).app, null); close() } ?: webSearch(input.text.toString())
                true
            } else false
        }
    }

    override fun onAttachedToWindow() { super.onAttachedToWindow(); viewTreeObserver.addOnGlobalLayoutListener(kbListener) }
    override fun onDetachedFromWindow() { viewTreeObserver.removeOnGlobalLayoutListener(kbListener); super.onDetachedFromWindow() }

    /** While Spotlight is up the window reports the keyboard through its visible frame (it never resizes in fullscreen). */
    private fun imeResize(on: Boolean) {
        (context as? android.app.Activity)?.window?.setSoftInputMode(
            if (on) android.view.WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE else android.view.WindowManager.LayoutParams.SOFT_INPUT_ADJUST_NOTHING)
    }

    override fun applyProgress(p: Float) {
        val c = p.coerceIn(0f, 1f)
        backdrop.alpha = c
        column.alpha = c
        column.translationY = -(1f - c) * dp(28f)
    }

    override fun onWillOpen() {
        moreSuggestions = false; showMore.text = "Show More"
        imeResize(true)
        input.setText("")
        buildSuggestions()
        search("")
    }

    override fun onOpened() {
        input.requestFocus()
        (context.getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager).showSoftInput(input, InputMethodManager.SHOW_IMPLICIT)
    }

    override fun onWillClose() {
        imeResize(false)
        (context.getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager).hideSoftInputFromWindow(windowToken, 0)
        input.clearFocus()
    }

    override fun canStartDismiss(x: Float, y: Float): Boolean = !(y > results.top && results.canScrollVertically(-1))

    override fun onBackgroundTap(x: Float, y: Float) { if (input.text.isEmpty()) close() }

    private fun buildSuggestions() {
        suggestRow.removeAllViews(); suggestRow2.removeAllViews()
        // tile 168 x 163px: the 120px icon's top lands 6px into the tile, the 22.5px label ends 31px under the icon
        val tileH = (W * 0.2173f).toInt()
        val apps = AppRepository.suggestedApps(if (moreSuggestions) 8 else 4)
        for ((i, a) in apps.withIndex()) {
            val t = AppTileView(context)
            t.app = a
            t.iconFraction = 0.737f; t.labelPx = W * 0.03f
            t.setOnClickListener { host.launch(a, t); close() }
            (if (i < 4) suggestRow else suggestRow2).addView(t, LinearLayout.LayoutParams(0, tileH, 1f))
        }
        suggestRow2.visibility = if (apps.size > 4) View.VISIBLE else View.GONE
    }

    private fun search(q: String) {
        val query = q.trim().lowercase(Locale.getDefault())
        val token = ++queryToken
        val rows = ArrayList<Row>()
        titleRow.visibility = if (query.isEmpty()) View.VISIBLE else View.GONE
        suggestCard.visibility = titleRow.visibility
        if (query.isEmpty()) {
            AppRepository.recentApps().take(5).forEach { rows.add(Row.App(it)) }
            adapter.set(rows); return
        }
        val apps = AppRepository.visibleApps().filter {
            val l = it.label.lowercase(Locale.getDefault())
            l.startsWith(query) || l.split(' ').any { w -> w.startsWith(query) } || (query.length > 2 && l.contains(query))
        }.sortedBy { if (it.label.lowercase(Locale.getDefault()).startsWith(query)) 0 else 1 }.take(8)
        if (apps.isNotEmpty()) { rows.add(Row.Header("Applications")); apps.forEach { rows.add(Row.App(it)) } }
        rows.add(Row.Header("Search the Web"))
        rows.add(Row.Action("Search “$q”") { webSearch(q) })
        adapter.set(rows)

        if (context.checkSelfPermission(Manifest.permission.READ_CONTACTS) != PackageManager.PERMISSION_GRANTED) {
            rows.add(Row.Header("Contacts"))
            rows.add(Row.Action("Allow Contacts in Search") { host.requestPermission(Manifest.permission.READ_CONTACTS) })
            adapter.set(rows)
            return
        }
        val cr = context.contentResolver
        io.execute {
            val found = ArrayList<Row>()
            try {
                val uri = Uri.withAppendedPath(ContactsContract.Contacts.CONTENT_FILTER_URI, Uri.encode(q.trim()))
                cr.query(uri, arrayOf(ContactsContract.Contacts._ID, ContactsContract.Contacts.LOOKUP_KEY, ContactsContract.Contacts.DISPLAY_NAME_PRIMARY),
                    null, null, ContactsContract.Contacts.DISPLAY_NAME_PRIMARY + " ASC")?.use { c ->
                    while (c.moveToNext() && found.size < 6) {
                        val lookup = ContactsContract.Contacts.getLookupUri(c.getLong(0), c.getString(1))
                        found.add(Row.Contact(c.getString(2) ?: "", lookup, null))
                    }
                }
            } catch (_: Exception) { }
            main.post {
                if (token != queryToken || found.isEmpty()) return@post
                val idx = rows.indexOfFirst { it is Row.Header && it.title == "Search the Web" }.coerceAtLeast(0)
                val merged = ArrayList(rows)
                merged.addAll(idx, listOf(Row.Header("Contacts")) + found)
                adapter.set(merged)
            }
        }
    }

    private fun webSearch(q: String) {
        val i = Intent(Intent.ACTION_WEB_SEARCH).putExtra(SearchManager.QUERY, q)
        if (i.resolveActivity(context.packageManager) != null) host.startIntentSafely(i)
        else host.startIntentSafely(Intent(Intent.ACTION_VIEW, Uri.parse("https://duckduckgo.com/?q=" + Uri.encode(q))))
        close()
    }

    private inner class ResultAdapter : RecyclerView.Adapter<RecyclerView.ViewHolder>() {
        var rows: List<Row> = emptyList()
        fun set(r: List<Row>) { rows = ArrayList(r); notifyDataSetChanged() }
        override fun getItemCount() = rows.size
        override fun getItemViewType(position: Int) = if (rows[position] is Row.Header) 0 else 1
        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): RecyclerView.ViewHolder {
            val inf = LayoutInflater.from(parent.context)
            val v = if (viewType == 0) inf.inflate(R.layout.item_section_header, parent, false) else inf.inflate(R.layout.item_app_row, parent, false)
            return object : RecyclerView.ViewHolder(v) {}
        }
        override fun onBindViewHolder(h: RecyclerView.ViewHolder, pos: Int) {
            when (val r = rows[pos]) {
                is Row.Header -> (h.itemView as TextView).text = r.title
                is Row.App -> bindRow(h.itemView, r.app.icon, r.app.label, r.app.category.title) { host.launch(r.app, h.itemView); close() }
                is Row.Contact -> bindRow(h.itemView, contactIcon(), r.name, "Contact") {
                    host.startIntentSafely(Intent(Intent.ACTION_VIEW, r.uri)); close()
                }
                is Row.Action -> bindRow(h.itemView, null, r.title, "") { r.run() }
            }
        }
        private fun bindRow(v: View, icon: Bitmap?, title: String, sub: String, click: () -> Unit) {
            // reference row: 52px icon at x=32, bold 31px title at x=114, ~92px tall
            v.layoutParams = (v.layoutParams as RecyclerView.LayoutParams).apply { height = px(0.123f) }
            v.setPadding(px(0.0107f), 0, px(0.0107f), 0)
            val iv = v.findViewById<ImageView>(R.id.row_icon)
            iv.layoutParams = (iv.layoutParams as LinearLayout.LayoutParams).apply { width = px(0.0693f); height = px(0.0693f) }
            v.findViewById<TextView>(R.id.row_title).apply {
                setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX, W * 0.0413f); typeface = Fonts.bold
                (layoutParams as LinearLayout.LayoutParams).marginStart = px(0.0293f)
            }
            v.findViewById<TextView>(R.id.row_subtitle).setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX, W * 0.0293f)
            if (icon != null) { iv.visibility = View.VISIBLE; iv.setImageBitmap(icon) } else { iv.visibility = View.VISIBLE; iv.setImageBitmap(searchIcon()) }
            v.findViewById<TextView>(R.id.row_title).text = title
            v.findViewById<TextView>(R.id.row_subtitle).text = sub
            v.setOnClickListener { click() }
        }
    }

    private var contactBmp: Bitmap? = null
    private fun contactIcon(): Bitmap = contactBmp ?: IosIconPackManager.makeResIcon(context, R.drawable.ic_ios_contacts, dpi(30f)).also { contactBmp = it }
    private var searchBmp: Bitmap? = null
    private fun searchIcon(): Bitmap = searchBmp ?: IosIconPackManager.makeResIcon(context, R.drawable.ic_ios_browser, dpi(30f)).also { searchBmp = it }
}
