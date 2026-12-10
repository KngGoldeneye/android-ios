package com.liquidos.launcher.core

import android.os.Handler
import android.os.Looper
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.CopyOnWriteArraySet

/**
 * Delayed quotes for the Stocks widget from stooq.com's public CSV endpoint (no account or key).
 * The change shown is last price versus the day's open. Cached per symbol and refreshed at most every 5 minutes.
 */
object StocksRepository {
    data class Quote(val symbol: String, val price: Double, val changePct: Double)

    const val DEFAULT_SYMBOLS = "aapl.us,msft.us,googl.us,amzn.us"
    private val cache = HashMap<String, Quote>()
    private val stamp = HashMap<String, Long>()
    private val io = Background.serial()
    private val main = Handler(Looper.getMainLooper())
    private val listeners = CopyOnWriteArraySet<() -> Unit>()
    private var loading = false
    @Volatile var failed = false; private set

    fun add(l: () -> Unit) { listeners.add(l) }
    fun remove(l: () -> Unit) { listeners.remove(l) }

    fun parseSymbols(raw: String?): List<String> =
        (raw ?: DEFAULT_SYMBOLS).split(',', ' ', '\n').map { it.trim().lowercase() }.filter { it.isNotEmpty() }
            .map { if ('.' in it) it else "$it.us" }.distinct().take(6)

    fun quote(symbol: String): Quote? = synchronized(cache) { cache[symbol] }

    fun label(symbol: String) = symbol.substringBefore('.').uppercase()

    fun refresh(symbols: List<String>) {
        val now = System.currentTimeMillis()
        val stale = synchronized(cache) { symbols.filter { now - (stamp[it] ?: 0L) > 5 * 60_000L } }
        if (stale.isEmpty() || loading) return
        loading = true
        io.execute {
            try {
                val url = URL("https://stooq.com/q/l/?s=" + stale.joinToString("+") + "&f=sd2t2ohlcv&h&e=csv")
                val conn = url.openConnection() as HttpURLConnection
                conn.connectTimeout = 8000; conn.readTimeout = 8000
                val body = conn.inputStream.bufferedReader().use { it.readText() }
                conn.disconnect()
                val t = System.currentTimeMillis()
                synchronized(cache) {
                    body.lineSequence().drop(1).forEach { line ->
                        val f = line.split(',')
                        if (f.size < 7) return@forEach
                        val open = f[3].toDoubleOrNull(); val close = f[6].toDoubleOrNull()
                        if (open == null || close == null || open == 0.0) return@forEach
                        val sym = f[0].lowercase()
                        cache[sym] = Quote(sym, close, (close - open) / open * 100.0)
                        stamp[sym] = t
                    }
                }
                failed = false
            } catch (_: Exception) { failed = true }
            loading = false
            main.post { listeners.forEach { it() } }
        }
    }
}
