package com.liquidos.launcher.core

import android.os.Handler
import android.os.Looper
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

/**
 * Web suggestions for Spotlight while typing ("Siri Suggestions" under the search field), from DuckDuckGo's
 * autocomplete. It only runs when Settings → Siri & Search → Web Suggestions is on, for queries of two characters or more,
 * and it caches answers so retyping does not hit the network again. Failures (offline, timeouts) are silent.
 */
object SearchSuggest {
    private val main = Handler(Looper.getMainLooper())
    private val cache = object : LinkedHashMap<String, List<String>>(32, 0.75f, true) {
        override fun removeEldestEntry(e: MutableMap.MutableEntry<String, List<String>>?) = size > 40
    }

    /** Calls [done] on the main thread with up to 5 suggestions (possibly empty). */
    fun fetch(query: String, done: (List<String>) -> Unit) {
        val q = query.trim()
        if (q.length < 2 || !Prefs.webSuggestions) { done(emptyList()); return }
        synchronized(cache) { cache[q.lowercase()] }?.let { done(it); return }
        Background.io.execute {
            val out = try { request(q) } catch (_: Throwable) { emptyList() }
            if (out.isNotEmpty()) synchronized(cache) { cache[q.lowercase()] = out }
            main.post { done(out) }
        }
    }

    private fun request(q: String): List<String> {
        val c = URL("https://duckduckgo.com/ac/?type=list&q=" + URLEncoder.encode(q, "UTF-8")).openConnection() as HttpURLConnection
        try {
            c.connectTimeout = 2500; c.readTimeout = 2500
            c.setRequestProperty("User-Agent", "Mozilla/5.0 (Linux; Android 9) LiquidHome")
            if (c.responseCode != 200) return emptyList()
            val body = c.inputStream.bufferedReader().use { it.readText().take(20_000) }
            val phrases = ArrayList<String>()
            val root = JSONArray(body)
            if (root.length() == 2 && root.opt(1) is JSONArray) {            // OpenSearch: ["q", ["a", "b", …]]
                val l = root.getJSONArray(1)
                for (i in 0 until l.length()) phrases.add(l.optString(i))
            } else for (i in 0 until root.length()) {                          // [{"phrase": "a"}, …]
                (root.opt(i) as? JSONObject)?.optString("phrase")?.let { phrases.add(it) }
            }
            return phrases.map { it.trim() }.filter { it.isNotEmpty() && !it.equals(q, ignoreCase = true) }.distinct().take(5)
        } finally { c.disconnect() }
    }

    fun remember(q: String) {
        val t = q.trim(); if (t.isEmpty()) return
        Prefs.recentSearches = listOf(t) + Prefs.recentSearches.filter { !it.equals(t, ignoreCase = true) }
    }
}
