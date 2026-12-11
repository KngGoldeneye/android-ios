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
import com.liquidos.launcher.core.LauncherNotificationService
import com.liquidos.launcher.core.Prefs
import com.liquidos.launcher.core.SearchSuggest
import com.liquidos.launcher.core.UsageSuggestions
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
    private val cancel = TextView(context)
    private val suggestTitle = TextView(context)
    private val suggestRow = LinearLayout(context)
    private val showMore = TextView(context)
    private var moreOpen = false
    private val results = RecyclerView(context)
    private val keyboard = com.liquidos.launcher.ui.IosKeyboardView(context)
    private val adapter = ResultAdapter()
    private val io = com.liquidos.launcher.core.Background.serial()
    private val main = Handler(Looper.getMainLooper())
    private var queryToken = 0
    private lateinit var suggestCard: LiquidGlassView
    // state for the current query (composed into rows by compose())
    private var currentQuery = ""
    private var shownApps: List<AppInfo> = emptyList()
    private var shownContacts: List<Row.Contact> = emptyList()
    private var shownWeb: List<String> = emptyList()
    private var contactsNeedPermission = false
    private val usageListener: () -> Unit = { if (isOpen) { buildSuggestions(); if (currentQuery.isEmpty()) search("") } }

    sealed class Row {
        class Header(val title: String) : Row()
        class App(val app: AppInfo) : Row()
        class Contact(val name: String, val uri: Uri, val photo: Bitmap?) : Row()
        class Action(val title: String, val run: () -> Unit) : Row()
    }

    init {
        addView(backdrop, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
        addView(column, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
        val pad = dpi(10f)
        column.setPadding(pad, host.profile.statusBarH + dpi(8f), pad, 0)

        // search field
        val fieldRow = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        val glass = object : View(context) {
            override fun onDraw(c: android.graphics.Canvas) = Glyphs.draw(c, Glyphs.G.SEARCH, width / 2f, height / 2f, height * 0.8f, 0xCCFFFFFF.toInt())
        }
        field.cornerRadius = dp(18f)
        field.glassStyle = LiquidGlassView.STYLE_LIGHT
        val inner = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; setPadding(dpi(10f), 0, dpi(10f), 0) }
        inner.addView(glass, LinearLayout.LayoutParams(dpi(16f), dpi(16f)))
        input.background = null
        input.hint = "Search"
        input.setHintTextColor(0x99FFFFFF.toInt()); input.setTextColor(0xFFFFFFFF.toInt())
        input.textSize = 13f; input.isSingleLine = true
        input.imeOptions = EditorInfo.IME_ACTION_SEARCH or EditorInfo.IME_FLAG_NO_EXTRACT_UI or EditorInfo.IME_FLAG_NO_FULLSCREEN
        input.setPadding(dpi(6f), 0, 0, 0)
        inner.addView(input, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 1f))
        field.addView(inner, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
        inner.addView(com.liquidos.launcher.ui.ClearButtonView(context, input, 0x99FFFFFF.toInt()), LinearLayout.LayoutParams(dpi(16f), dpi(16f)))
        val mic = object : View(context) {
            override fun onDraw(c: android.graphics.Canvas) {
                val cx = width / 2f; val cy = height / 2f; val s = height * 0.5f
                val pt = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply { color = 0xCCFFFFFF.toInt(); strokeWidth = s * 0.12f; strokeCap = android.graphics.Paint.Cap.ROUND }
                pt.style = android.graphics.Paint.Style.FILL
                c.drawRoundRect(cx - s * 0.2f, cy - s * 0.55f, cx + s * 0.2f, cy + s * 0.1f, s * 0.2f, s * 0.2f, pt)
                pt.style = android.graphics.Paint.Style.STROKE
                c.drawArc(cx - s * 0.38f, cy - s * 0.3f, cx + s * 0.38f, cy + s * 0.34f, 0f, 180f, false, pt)
                c.drawLine(cx, cy + s * 0.34f, cx, cy + s * 0.58f, pt)
            }
        }
        mic.setOnClickListener { close(); host.openOverlay("siri") }
        inner.addView(mic, LinearLayout.LayoutParams(dpi(18f), dpi(18f)).apply { leftMargin = dpi(6f) })
        fieldRow.addView(field, LinearLayout.LayoutParams(0, dpi(34f), 1f))
        cancel.text = context.getString(R.string.cancel); cancel.setTextColor(0xFFFFFFFF.toInt()); cancel.textSize = 13f
        cancel.setPadding(dpi(10f), dpi(6f), dpi(2f), dpi(6f))
        cancel.setOnClickListener { close() }
        fieldRow.addView(cancel)
        val titleRow = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.BOTTOM }
        suggestTitle.text = "Siri Suggestions"; suggestTitle.setTextColor(0xB3FFFFFF.toInt()); suggestTitle.textSize = 11f
        suggestTitle.typeface = Fonts.medium; suggestTitle.setPadding(dpi(4f), dpi(14f), 0, dpi(6f))
        titleRow.addView(suggestTitle, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        showMore.text = "Show More"; showMore.setTextColor(0xB3FFFFFF.toInt()); showMore.textSize = 11f; showMore.typeface = Fonts.medium
        showMore.setPadding(dpi(8f), dpi(14f), dpi(6f), dpi(6f))
        showMore.setOnClickListener { moreOpen = !moreOpen; showMore.text = if (moreOpen) "Show Less" else "Show More"; buildSuggestions() }
        titleRow.addView(showMore)
        column.addView(titleRow)
        suggestCard = LiquidGlassView(context).apply { cornerRadius = dp(18f) }
        suggestRow.orientation = LinearLayout.VERTICAL
        suggestRow.setPadding(dpi(4f), dpi(6f), dpi(4f), dpi(2f))
        suggestCard.addView(suggestRow, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
        column.addView(suggestCard, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT))

        results.layoutManager = LinearLayoutManager(context)
        results.adapter = adapter
        results.overScrollMode = View.OVER_SCROLL_NEVER
        column.addView(results, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f).apply { topMargin = dpi(8f) })
        column.addView(fieldRow, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { topMargin = dpi(8f); bottomMargin = dpi(8f) })
        // in-launcher keyboard: edge to edge under the results (the column has side padding, so pull it out with negative margins)
        keyboard.onText = { t -> val s = input.selectionStart.coerceAtLeast(0); input.text.insert(s, t) }
        keyboard.onBackspace = {
            val s = input.selectionStart; val e = input.selectionEnd
            if (e > s) input.text.delete(s, e) else if (s > 0) input.text.delete(s - 1, s)
        }
        keyboard.onReturn = { input.onEditorAction(EditorInfo.IME_ACTION_SEARCH) }
        keyboard.bindDictation(host) { t -> input.text.insert(input.selectionStart.coerceAtLeast(0), t) }
        keyboard.onGlobe = {
            com.liquidos.launcher.core.Prefs.iosKeyboard = false
            keyboard.visibility = View.GONE; input.showSoftInputOnFocus = true; input.requestFocus()
            (context.getSystemService(Context.INPUT_METHOD_SERVICE) as android.view.inputmethod.InputMethodManager).showSoftInput(input, android.view.inputmethod.InputMethodManager.SHOW_IMPLICIT)
            android.widget.Toast.makeText(context, "Using the Android keyboard (Settings → Sounds → iOS Keyboard turns this back on)", android.widget.Toast.LENGTH_LONG).show()
        }
        column.addView(keyboard, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, keyboard.desiredHeight(host.profile.screenW)).apply { leftMargin = -pad; rightMargin = -pad })
        input.showSoftInputOnFocus = false

        input.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
            override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
            override fun afterTextChanged(s: Editable?) = search(s?.toString().orEmpty())
        })
        input.setOnEditorActionListener { _, action, ev ->
            if (action == EditorInfo.IME_ACTION_SEARCH || ev?.keyCode == KeyEvent.KEYCODE_ENTER) {
                adapter.rows.firstOrNull { it is Row.App }?.let { host.launch((it as Row.App).app, null); close() } ?: run { SearchSuggest.remember(input.text.toString()); webSearch(input.text.toString()) }
                true
            } else false
        }
    }

    override fun applyProgress(p: Float) {
        val c = p.coerceIn(0f, 1f)
        backdrop.alpha = c
        column.alpha = c
        column.translationY = -(1f - c) * dp(28f)
    }

    override fun onWillOpen() {
        UsageSuggestions.refresh()
        UsageSuggestions.addListener(usageListener)
        keyboard.visibility = if (com.liquidos.launcher.core.Prefs.iosKeyboard) View.VISIBLE else View.GONE
        input.showSoftInputOnFocus = !com.liquidos.launcher.core.Prefs.iosKeyboard
        input.setText("")
        keyboard.reset()
        buildSuggestions()
        search("")
    }

    override fun onOpened() {
        input.requestFocus()
        if (!com.liquidos.launcher.core.Prefs.iosKeyboard)
            (context.getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager).showSoftInput(input, InputMethodManager.SHOW_IMPLICIT)
    }

    override fun onClosed() { UsageSuggestions.removeListener(usageListener) }

    override fun onWillClose() {
        (context.getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager).hideSoftInputFromWindow(windowToken, 0)
        input.clearFocus()
    }

    override fun canStartDismiss(x: Float, y: Float): Boolean = !(y > results.top && results.canScrollVertically(-1))

    override fun onBackgroundTap(x: Float, y: Float) { if (input.text.isEmpty()) close() }

    private fun buildSuggestions() {
        suggestRow.removeAllViews()
        val tileH = (host.profile.screenW * 0.2f).toInt()
        val apps = if (Prefs.suggestInSearch) AppRepository.suggestedApps(if (moreOpen) 8 else 4) else emptyList()
        val badges = LauncherNotificationService.badgeCounts()
        apps.chunked(4).forEach { chunk ->
            val row = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL }
            for (a in chunk) {
                val t = AppTileView(context)
                t.app = a
                t.badgeCount = badges[a.packageName] ?: 0
                t.setOnClickListener { host.launch(a, t); close() }
                row.addView(t, LinearLayout.LayoutParams(0, tileH, 1f))
            }
            repeat(4 - chunk.size) { row.addView(View(context), LinearLayout.LayoutParams(0, tileH, 1f)) }
            suggestRow.addView(row)
        }
    }

    private fun search(q: String) {
        val query = q.trim().lowercase(Locale.getDefault())
        val token = ++queryToken
        currentQuery = q.trim()
        val showSuggest = query.isEmpty() && Prefs.suggestInSearch
        suggestTitle.visibility = if (showSuggest) View.VISIBLE else View.GONE
        showMore.visibility = suggestTitle.visibility
        suggestCard.visibility = suggestTitle.visibility
        shownApps = emptyList(); shownContacts = emptyList(); shownWeb = emptyList(); contactsNeedPermission = false
        if (query.isEmpty()) {
            val rows = ArrayList<Row>()
            if (Prefs.suggestInSearch && Prefs.usageSuggestions && !UsageSuggestions.hasAccess()) {
                rows.add(Row.Header("Siri Suggestions"))
                rows.add(Row.Action("Turn On App Usage Suggestions…") { openUsageAccess() })
            }
            val searches = Prefs.recentSearches.take(4)
            if (searches.isNotEmpty()) {
                rows.add(Row.Header("Recent Searches"))
                searches.forEach { s -> rows.add(Row.Action(s) { input.setText(s); input.setSelection(s.length) }) }
            }
            val recent = AppRepository.recentApps().take(5)
            if (recent.isNotEmpty()) { rows.add(Row.Header("Recent")); recent.forEach { rows.add(Row.App(it)) } }
            adapter.set(rows); return
        }
        shownApps = AppRepository.visibleApps().filter {
            val l = it.label.lowercase(Locale.getDefault())
            l.startsWith(query) || l.split(' ').any { w -> w.startsWith(query) } || (query.length > 2 && l.contains(query))
        }.sortedBy { if (it.label.lowercase(Locale.getDefault()).startsWith(query)) 0 else 1 }.take(8)
        compose()

        // web suggestions (debounced a little: the token check drops answers for older text)
        if (Prefs.webSuggestions && query.length >= 2) main.postDelayed({
            if (token != queryToken) return@postDelayed
            SearchSuggest.fetch(q) { list -> if (token == queryToken) { shownWeb = list; compose() } }
        }, 220)

        if (context.checkSelfPermission(Manifest.permission.READ_CONTACTS) != PackageManager.PERMISSION_GRANTED) {
            contactsNeedPermission = true; compose(); return
        }
        val cr = context.contentResolver
        io.execute {
            val found = ArrayList<Row.Contact>()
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
                shownContacts = found; compose()
            }
        }
    }

    /** Builds the result list from whatever has arrived so far: apps, contacts, web suggestions, then "Search the Web". */
    private fun compose() {
        val rows = ArrayList<Row>()
        if (shownApps.isNotEmpty()) { rows.add(Row.Header("Applications")); shownApps.forEach { rows.add(Row.App(it)) } }
        if (contactsNeedPermission) {
            rows.add(Row.Header("Contacts"))
            rows.add(Row.Action("Allow Contacts in Search") { host.requestPermission(Manifest.permission.READ_CONTACTS) })
        } else if (shownContacts.isNotEmpty()) { rows.add(Row.Header("Contacts")); rows.addAll(shownContacts) }
        if (shownWeb.isNotEmpty()) {
            rows.add(Row.Header("Suggestions"))
            shownWeb.forEach { w -> rows.add(Row.Action(w) { SearchSuggest.remember(w); webSearch(w) }) }
        }
        rows.add(Row.Header("Search the Web"))
        rows.add(Row.Action("Search “$currentQuery”") { SearchSuggest.remember(currentQuery); webSearch(currentQuery) })
        adapter.set(rows)
    }

    private fun openUsageAccess() {
        host.startIntentSafely(Intent(android.provider.Settings.ACTION_USAGE_ACCESS_SETTINGS))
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
            val iv = v.findViewById<ImageView>(R.id.row_icon)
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
