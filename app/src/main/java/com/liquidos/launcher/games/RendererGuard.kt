package com.liquidos.launcher.games

/** The WebView operations a game page needs. The real implementation wraps android.webkit.WebView; tests record calls. */
interface WebHandle {
    fun load(url: String)
    fun evaluate(js: String)
    fun onPause()
    fun onResume()
    fun pauseTimers()
    fun resumeTimers()
    fun stopLoading()
    fun loadBlank()
    fun removeAllViews()
    fun destroy()
}

/**
 * The single owner of one game WebView's lifecycle (no Android classes, so it is unit-tested).
 *
 *  - [destroy][WebHandle.destroy] is called at most once, only from [finishClose] or [hostDestroyed].
 *  - Once the renderer process is gone ([rendererGone]) no operation, including the graceful stop/blank/removeAllViews
 *    sequence, reaches the WebView; the only call it ever receives is the final destroy().
 *  - A healthy WebView keeps the graceful shutdown: stopLoading, about:blank, removeAllViews, destroy.
 *
 * Everything runs on the main thread, like the callbacks that drive it.
 */
class RendererGuard(private val handle: WebHandle) {
    enum class Phase { ACTIVE, CLOSING, DESTROYED }

    var phase = Phase.ACTIVE; private set
    var rendererGone = false; private set

    /** True while page operations may be sent to the WebView. */
    val isUsable: Boolean get() = phase == Phase.ACTIVE && !rendererGone

    fun load(url: String): Boolean = ifUsable { handle.load(url) }
    fun evaluate(js: String): Boolean = ifUsable { handle.evaluate(js) }
    fun pause(): Boolean = ifUsable { handle.onPause(); handle.pauseTimers() }
    fun resume(): Boolean = ifUsable { handle.onResume(); handle.resumeTimers() }

    /** Marks the renderer dead. Returns true only for the first report received while the game was still on screen. */
    fun onRendererGone(): Boolean {
        if (phase == Phase.DESTROYED) return false
        val first = !rendererGone
        rendererGone = true
        return first && phase == Phase.ACTIVE
    }

    /** The user (or the app) asked to close. True only for the first request; later ones are ignored. */
    fun beginClose(): Boolean {
        if (phase != Phase.ACTIVE) return false
        phase = Phase.CLOSING
        return true
    }

    /** The exit fade is over (or was skipped): shut the WebView down. Safe to call any number of times. */
    fun finishClose() = destroyOnce()

    /** The activity is going away: nothing may be left fading or alive. Safe to call any number of times. */
    fun hostDestroyed() = destroyOnce()

    private inline fun ifUsable(op: () -> Unit): Boolean {
        if (!isUsable) return false
        op()
        return true
    }

    private fun destroyOnce() {
        if (phase == Phase.DESTROYED) return
        phase = Phase.DESTROYED
        if (!rendererGone) {
            // a failing graceful step must not stop the destroy
            runCatching { handle.stopLoading() }
            runCatching { handle.loadBlank() }
            runCatching { handle.removeAllViews() }
        }
        handle.destroy()
    }
}
