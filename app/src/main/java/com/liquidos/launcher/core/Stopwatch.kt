package com.liquidos.launcher.core

/** The Control Center stopwatch. Runs on wall-clock time, so it keeps counting while the launcher is in the background. */
object Stopwatch {
    private var accumulated = 0L
    private var startedAt = 0L
    val running: Boolean get() = startedAt != 0L
    val hasTime: Boolean get() = running || accumulated > 0L

    fun elapsed(): Long = accumulated + if (running) System.currentTimeMillis() - startedAt else 0L

    fun toggle() {
        if (running) { accumulated += System.currentTimeMillis() - startedAt; startedAt = 0L }
        else startedAt = System.currentTimeMillis()
    }

    fun reset() { accumulated = 0L; startedAt = 0L }

    /** m:ss, or h:mm:ss past an hour. */
    fun format(ms: Long): String {
        val s = ms / 1000; val h = s / 3600; val m = (s % 3600) / 60; val sec = s % 60
        return if (h > 0) "%d:%02d:%02d".format(h, m, sec) else "%d:%02d".format(m, sec)
    }
}
