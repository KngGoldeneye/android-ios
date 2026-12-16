package com.liquidos.launcher.games

import android.content.pm.ActivityInfo

/**
 * The window rules for playing a game, kept free of views and lifecycles so they can be unit tested on the JVM
 * (the `ActivityInfo` constants below are compile-time ints).
 *
 * Eaglercraft (a "large" game) is a Minecraft client that is only playable full-screen in landscape: it gets an immersive
 * window (system bars hidden, display cutout padded) and a landscape lock for as long as
 * it is on screen, and leaving it goes through a confirmed flow ([EaglerExitFlow]) instead of closing it on a stray Back. Every other game, and
 * the Games hub itself, keeps the window exactly as it was.
 */
object PlayWindowPolicy {
    fun immersiveLandscape(g: Game): Boolean = g.isLarge

    // ------------------------------------------------------------------------------------------------ Back
    enum class BackAction { IGNORE, CLOSE_ALERT, CLOSE_SHEET, GUIDE_LEAVE, CONFIRM_LEAVE, CLOSE_GAME, FINISH }

    /**
     * Back closes an alert, then a sheet. While Eaglercraft plays it never closes the game and is not sent to it: it opens the guide on leaving
     * safely ([EaglerExitFlow]); a second Back closes that guide again, so the dialogs never pile up. Both leave dialogs are alerts, so this is also
     * what Back does while either is open. If the game's page is not up yet (still loading, failed to load, or there is no WebView) there is
     * no world to save, and Back asks a plain "leave?" instead of being swallowed or quitting a session outright. Other games close; otherwise
     * Back leaves the app.
     *
     * [closing] is true while a confirmed Eaglercraft exit is still fading out. The game is already gone from the activity's state then
     * (`playing` is false), so without this Back would look like Back on the hub and quit the whole app; it is swallowed instead, so the only way
     * out of the Games app stays a Back on the hub once the game has really closed.
     */
    fun backAction(alertOpen: Boolean, sheetOpen: Boolean, playing: Boolean, guidedLeave: Boolean, pageReady: Boolean = true, closing: Boolean = false): BackAction = when {
        closing -> BackAction.IGNORE
        alertOpen -> BackAction.CLOSE_ALERT
        sheetOpen -> BackAction.CLOSE_SHEET
        playing && guidedLeave && pageReady -> BackAction.GUIDE_LEAVE
        playing && guidedLeave -> BackAction.CONFIRM_LEAVE
        playing -> BackAction.CLOSE_GAME
        else -> BackAction.FINISH
    }

    // ------------------------------------------------------------------------------------------------ cutout
    class Pad(val left: Int, val top: Int, val right: Int, val bottom: Int) {
        override fun equals(other: Any?) = other is Pad && left == other.left && top == other.top && right == other.right && bottom == other.bottom
        override fun hashCode() = ((left * 31 + top) * 31 + right) * 31 + bottom
        override fun toString() = "Pad($left,$top,$right,$bottom)"
    }
    val NO_PAD = Pad(0, 0, 0, 0)

    /**
     * Padding for the game frame from the display-cutout insets. The game is landscape, so insets that arrive while the window is
     * still portrait (the rotation has been requested but not finished) are stale and are not applied; the dispatch that follows the
     * rotation carries the real left or right cutout, whichever landscape direction the phone is in.
     */
    fun cutoutPad(landscape: Boolean, left: Int, top: Int, right: Int, bottom: Int): Pad =
        if (landscape) Pad(left, top, right, bottom) else NO_PAD

    /**
     * Remembers the latest cutout insets together with whether they were dispatched while the configuration was already landscape, so the
     * padding can be worked out whichever of the two arrives first after a rotation:
     *  - insets first (configuration still portrait): not applied (they might be the stale portrait ones); when the configuration catches up a
     *    fresh dispatch is requested, which is then stamped landscape and applied;
     *  - configuration first: the portrait insets are not applied, the fresh dispatch is.
     * [freeze] keeps the last padding while the exit fade runs; [reset] clears everything when the frame is gone or a new game starts.
     */
    class CutoutTracker {
        class Result(val pad: Pad, val needFreshInsets: Boolean)

        private var have = false
        private var stampedLandscape = false
        private var l = 0; private var t = 0; private var r = 0; private var b = 0
        private var frozen = false
        var applied: Pad = NO_PAD
            private set

        fun onInsets(landscapeNow: Boolean, left: Int, top: Int, right: Int, bottom: Int): Pad {
            l = left; t = top; r = right; b = bottom; have = true; stampedLandscape = landscapeNow
            if (!frozen) applied = cutoutPad(landscapeNow, l, t, r, b)
            return applied
        }

        fun onConfig(landscapeNow: Boolean): Result {
            if (frozen) return Result(applied, false)
            if (!landscapeNow) { applied = NO_PAD; return Result(NO_PAD, false) }
            if (have && stampedLandscape) { applied = Pad(l, t, r, b); return Result(applied, false) }
            applied = NO_PAD
            return Result(NO_PAD, true)
        }

        fun freeze() { frozen = true }
        fun reset() { have = false; stampedLandscape = false; l = 0; t = 0; r = 0; b = 0; frozen = false; applied = NO_PAD }
    }

    // ------------------------------------------------------------------------------------------------ system bars
    fun barsVisible(statusVisible: Boolean, navVisible: Boolean) = statusVisible || navVisible

    /**
     * Decides what to do about the system bars each time the window insets change. Bars are checked as status OR navigation:
     * `Type.systemBars()` also contains the caption bar, which `isVisible` never reports on a phone (always false on API 28-29).
     */
    class BarGuard {
        enum class Step { NONE, REASSERT_NOW, SCHEDULE_REHIDE, CANCEL_REHIDE }

        var imeVisible = false
            private set

        fun onInsets(statusVisible: Boolean, navVisible: Boolean, ime: Boolean, hasFocus: Boolean): Step {
            val wasIme = imeVisible
            imeVisible = ime
            return when {
                ime -> Step.CANCEL_REHIDE                                           // never fight the keyboard
                wasIme -> Step.REASSERT_NOW                                         // keyboard just closed: bars may have come back (API 28-29)
                barsVisible(statusVisible, navVisible) && hasFocus -> Step.SCHEDULE_REHIDE
                !barsVisible(statusVisible, navVisible) -> Step.CANCEL_REHIDE
                else -> Step.NONE
            }
        }

        /** Checked when the grace period ends: hide only if the bars are still there and nothing else is in the way. */
        fun shouldRehide(statusVisible: Boolean, navVisible: Boolean, ime: Boolean, hasFocus: Boolean) =
            !ime && hasFocus && barsVisible(statusVisible, navVisible)
    }

    /** How long a swipe-revealed bar stays, so a deliberate swipe to Home or Back is not cancelled; the platform's sticky mode hides it too. */
    const val TRANSIENT_GRACE_MS = 3000L

    /**
     * Whether the keyboard should be treated as open. API 30+ reports it exactly through WindowInsets. On API 28-29 AndroidX can only infer it
     * (system-window insets, then the root view's visible insets read by reflection), which may not work under `adjustPan` or on every OEM, so
     * an active text editor (InputMethodManager.isAcceptingText) also counts, purely to avoid re-hiding the bars while someone is typing.
     * Nothing on API 28-29 reports the keyboard *closing*; see GamesActivity.
     */
    fun imeActive(sdkInt: Int, insetsIme: Boolean, editorActive: Boolean): Boolean = if (sdkInt >= 30) insetsIme else insetsIme || editorActive

    /** A single pending re-hide: never two at once, and always cancellable (activity destroy, leaving the game, keyboard open). */
    class RehideController(private val post: (Long) -> Unit, private val cancelPost: () -> Unit) {
        var pending = false
            private set

        fun request() { if (!pending) { pending = true; post(TRANSIENT_GRACE_MS) } }
        fun cancel() { pending = false; cancelPost() }
        fun fired() { pending = false }
    }

    // ------------------------------------------------------------------------------------------------ orientation
    /**
     * The hub is a portrait app; Eaglercraft locks sensor-landscape and leaving it puts the hub back in portrait so a phone held sideways does
     * not leave the hub in landscape. The original (manifest) orientation is kept, though, and handed back when another game starts so those
     * games can rotate as they did before.
     */
    class PlayOrientation {
        private var original: Int? = null
        private var hubLocked = false

        /** The orientation from before the first Eaglercraft session that has not been handed back yet. */
        val saved: Int? get() = original
        val active get() = original != null && !hubLocked

        /** Remembers the orientation from before the game once only; repeated calls (re-entry, lifecycle callbacks) keep the first. */
        fun enter(current: Int): Int {
            if (original == null) original = current
            hubLocked = false
            return ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
        }

        /**
         * Safe to call any number of times, also while the phone is still rotating. Always portrait (or an already portrait-locked original):
         * a free `sensor` value would let a sideways phone keep the hub in landscape. The original stays saved.
         */
        fun exit(): Int {
            val o = original
            if (o != null) hubLocked = true
            return if (o != null && isPortraitLock(o)) o else ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
        }

        /** When a different (non-Eaglercraft) game starts: the original orientation to restore, once, or null if nothing was changed. */
        fun restoreForOtherGame(): Int? {
            val o = original
            if (o == null || !hubLocked) return null
            original = null; hubLocked = false
            return o
        }

        private fun isPortraitLock(o: Int) = o == ActivityInfo.SCREEN_ORIENTATION_PORTRAIT || o == ActivityInfo.SCREEN_ORIENTATION_SENSOR_PORTRAIT ||
            o == ActivityInfo.SCREEN_ORIENTATION_USER_PORTRAIT || o == ActivityInfo.SCREEN_ORIENTATION_REVERSE_PORTRAIT
    }
}
