package com.liquidos.launcher

import android.content.pm.ActivityInfo
import android.os.Looper
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.webkit.WebView
import java.time.Duration
import org.robolectric.android.controller.ActivityController
import android.widget.FrameLayout
import android.widget.TextView
import com.liquidos.launcher.core.Prefs
import com.liquidos.launcher.games.EaglerExitFlow.Text
import com.liquidos.launcher.games.Game
import com.liquidos.launcher.games.PlayWindowPolicy
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.Implementation
import org.robolectric.annotation.Implements
import org.robolectric.shadows.ShadowWebView

/**
 * The interim "leave Eaglercraft" flow on a real [GamesActivity] (Robolectric, API 28 = Android 9). The game is started through the activity's own
 * play() path, so Back, the "‹ Games" control, the dialogs and the cleanup are the real ones. This is JVM coverage of the wiring: it says nothing about
 * a real Chromium WebView, a real display cut-out or gesture navigation, which need a device.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28], shadows = [GamesActivityLeaveFlowTest.KeySpyShadowWebView::class])
class GamesActivityLeaveFlowTest {
    /** Records every key event dispatched to a game's WebView, whoever sends it (the stock shadow swallows them silently). */
    @Implements(WebView::class)
    class KeySpyShadowWebView : ShadowWebView() {
        @Implementation fun dispatchKeyEvent(e: KeyEvent): Boolean { keys.add(e.keyCode); return false }
        @Implementation override fun destroy() { destroys++; super.destroy() }          // counted, so "destroyed exactly once" can be asserted (the stock shadow only keeps a flag)
        companion object { val keys = mutableListOf<Int>(); var destroys = 0 }
    }

    private lateinit var a: GamesActivity
    private lateinit var controller: ActivityController<GamesActivity>

    private fun game(id: String, large: Boolean) = Game(id, id, "", "", "", 0, 0, "index.html", "x", 1, 1, listOf("solo"), false, true, "", 0, "", false, "", large)
    private fun eagler() = game("eaglercraft-zeus", true)

    @Before fun launch() {
        controller = Robolectric.buildActivity(GamesActivity::class.java)
        a = controller.setup().get()
        KeySpyShadowWebView.keys.clear(); KeySpyShadowWebView.destroys = 0
        // real animation time, so the fade can be observed: it then only ends when the looper clock advances (setDurationScale is a hidden API)
        android.animation.ValueAnimator::class.java.getDeclaredMethod("setDurationScale", Float::class.javaPrimitiveType).invoke(null, 1f)
        Prefs.reduceMotion = true            // exit fades take no time, so closing can be checked right after the main looper idles
    }

    // ------------------------------------------------------------------ helpers
    @Suppress("UNCHECKED_CAST") private fun <T> field(name: String): T = GamesActivity::class.java.getDeclaredField(name).apply { isAccessible = true }.get(a) as T
    private fun setField(name: String, v: Any?) = GamesActivity::class.java.getDeclaredField(name).apply { isAccessible = true }.set(a, v)
    private fun idle() = shadowOf(Looper.getMainLooper()).idle()
    private fun advance(ms: Long) = shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(ms))      // lets a running fade finish
    private fun destroys() = KeySpyShadowWebView.destroys
    private fun root() = field<FrameLayout>("root")
    private fun web(): WebView? = field("web")
    private fun player(): FrameLayout? = field("player")
    private fun alertView(): View? = field("alertView")

    private fun play(g: Game, pageLoaded: Boolean = true) {
        GamesActivity::class.java.getDeclaredMethod("play", Game::class.java).apply { isAccessible = true }.invoke(a, g)
        idle(); advance(400)      // the game's own 220 ms fade-in finishes first, as it long has by the time a player leaves (cancelling it would fire the exit's end action at once)
        if (pageLoaded) web()!!.let { shadowOf(it).webViewClient.onPageFinished(it, shadowOf(it).lastLoadedUrl) }      // the page's real onPageFinished callback
    }

    private fun texts(v: View, out: MutableList<TextView> = mutableListOf()): List<TextView> {
        if (v is TextView) out.add(v)
        if (v is ViewGroup) for (i in 0 until v.childCount) texts(v.getChildAt(i), out)
        return out
    }
    private fun find(text: String): TextView? = texts(root()).firstOrNull { it.text.toString() == text && it.isAttachedToWindow }
    private fun click(text: String) { val b = find(text); assertNotNull("no '$text' on screen", b); b!!.performClick(); idle() }
    private fun dialogCount() = listOf(Text.GUIDE_TITLE, Text.CONFIRM_TITLE).count { find(it) != null }
    private fun back() { backNow(); idle() }
    /** Back without letting the main looper run afterwards: a running fade stays pending, which is the window the exit-fade bug lived in. */
    @Suppress("DEPRECATION") private fun backNow() = a.onBackPressed()
    private fun pill() = checkNotNull(find("\u2039  Games")) { "no pill" }

    private fun assertGameUntouched(wv: WebView) {
        assertSame("the same WebView", wv, web())
        assertNotNull(player())
        assertFalse("destroyed", shadowOf(wv).wasDestroyCalled())
        assertEquals("reloaded", 0, shadowOf(wv).reloadInvocations)
        assertFalse("navigated away", shadowOf(wv).lastLoadedUrl == "about:blank")
    }

    // ------------------------------------------------------------------ 1. Back opens the dialog, and never closes the game
    @Test fun backWhileEaglercraftPlaysOpensTheGuideAndLeavesTheGameRunning() {
        play(eagler()); val wv = web()!!
        back()
        assertNotNull("the guide", find(Text.GUIDE_TITLE))
        assertNotNull(find(Text.GUIDE_RETURN)); assertNotNull(find(Text.GUIDE_AT_TITLE))
        assertGameUntouched(wv)
    }

    // ------------------------------------------------------------------ 2. Return to Game
    @Test fun returnToGameDismissesWithoutDestroyingOrReloadingTheWebView() {
        play(eagler()); val wv = web()!!; val url = shadowOf(wv).lastLoadedUrl
        back(); click(Text.GUIDE_RETURN)
        assertEquals(0, dialogCount()); assertNull(alertView())
        assertGameUntouched(wv); assertEquals(url, shadowOf(wv).lastLoadedUrl)
    }

    // ------------------------------------------------------------------ 3. I've Returned to Title -> second confirmation
    @Test fun iveReturnedToTitleOpensTheSecondConfirmationWithTheRequiredWords() {
        play(eagler()); val wv = web()!!
        back(); click(Text.GUIDE_AT_TITLE)
        assertNull("the guide is replaced, not stacked", find(Text.GUIDE_TITLE))
        assertNotNull(find(Text.CONFIRM_TITLE))
        assertEquals("The launcher cannot verify that saving has completed. Leaving now may result in lost progress.", find(Text.CONFIRM_MESSAGE)!!.text.toString())
        assertNotNull(find(Text.CONFIRM_KEEP)); assertNotNull(find(Text.CONFIRM_EXIT))
        assertGameUntouched(wv)
    }

    // ------------------------------------------------------------------ 4. Keep Playing
    @Test fun keepPlayingPreservesTheSession() {
        play(eagler()); val wv = web()!!
        back(); click(Text.GUIDE_AT_TITLE); click(Text.CONFIRM_KEEP)
        assertEquals(0, dialogCount()); assertGameUntouched(wv)
        back(); assertNotNull("the flow can be started again from scratch", find(Text.GUIDE_TITLE))   // and it begins at the guide, not the confirmation
        assertNull(find(Text.CONFIRM_TITLE))
    }

    // ------------------------------------------------------------------ 5. Exit Game: the existing cleanup, once
    @Test fun exitGameRunsTheExistingCleanupAndATapRepeatedOnTheOldButtonDoesNothing() {
        play(eagler()); val wv = web()!!
        back(); click(Text.GUIDE_AT_TITLE)
        val exit = find(Text.CONFIRM_EXIT)!!
        exit.performClick(); exit.performClick(); exit.performClick(); idle()      // a double / triple tap
        assertNull(web()); assertNull(player()); assertNull(alertView())
        assertTrue("destroyed", shadowOf(wv).wasDestroyCalled())
        assertEquals("about:blank", shadowOf(wv).lastLoadedUrl)
        assertEquals("no stale game frame is left in the window", 0, texts(root()).count { it.text.toString() == "\u2039  Games" })
        assertEquals(0, dialogCount())
    }

    @Test fun theGuideAloneNeverExitsEvenWithManyTapsAndBackPresses() {
        play(eagler()); val wv = web()!!
        repeat(4) { back() }                  // opens, closes, opens, closes
        assertGameUntouched(wv)
        pill().performClick(); idle(); find(Text.GUIDE_RETURN)!!.performClick(); idle()
        assertGameUntouched(wv)
    }

    // ------------------------------------------------------------------ 6. repeated Back / pill: no duplicate dialogs
    @Test fun repeatedBackPressesNeverShowTwoDialogs() {
        play(eagler())
        repeat(7) { back(); assertTrue("at most one dialog", dialogCount() <= 1) }
        assertEquals("seven Backs: open, close, ... open", 1, dialogCount())
    }

    @Test fun theCloseControlWhileADialogIsOpenDoesNotStackAnother() {
        play(eagler()); val wv = web()!!
        back(); val p = pill()
        repeat(3) { p.performClick(); idle() }
        assertEquals(1, dialogCount()); assertGameUntouched(wv)
    }

    // ------------------------------------------------------------------ 7. Back on the second confirmation
    @Test fun backOnTheConfirmationIsKeepPlaying() {
        play(eagler()); val wv = web()!!
        back(); click(Text.GUIDE_AT_TITLE)
        back()
        assertEquals(0, dialogCount()); assertGameUntouched(wv)
    }

    // ------------------------------------------------------------------ the "‹ Games" control takes the same route
    @Test fun theGamesControlAsksFirstAndOnlyExitsAfterBothConfirmations() {
        play(eagler()); val wv = web()!!
        pill().performClick(); idle()
        assertNotNull(find(Text.GUIDE_TITLE)); assertGameUntouched(wv)         // not closed by the tap itself
        click(Text.GUIDE_AT_TITLE); assertGameUntouched(wv)
        click(Text.CONFIRM_EXIT)
        assertNull(player()); assertTrue(shadowOf(wv).wasDestroyCalled())
    }

    // ------------------------------------------------------------------ the game is still loading: nothing to save
    @Test fun backBeforeThePageHasLoadedAsksAPlainQuestionAndDoesNotCloseOnItsOwn() {
        play(eagler(), pageLoaded = false); val wv = web()!!
        back()
        assertNotNull(find("Eaglercraft isn't ready")); assertNull(find(Text.GUIDE_TITLE))
        assertGameUntouched(wv)
        click("Stay"); assertGameUntouched(wv)
        back(); click("Leave")
        assertNull(player()); assertTrue(shadowOf(wv).wasDestroyCalled())
    }

    // ------------------------------------------------------------------ 8. Escape from a keyboard is not intercepted
    @Test fun aKeyboardEscapeIsNotConsumedOrActedOnByTheLauncher() {
        play(eagler()); val wv = web()!!
        val down = a.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_ESCAPE))
        val up = a.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_ESCAPE)); idle()
        assertFalse("the launcher does not consume Escape, so it reaches the game when the game has focus", down || up)
        assertEquals("and opens no dialog for it", 0, dialogCount()); assertGameUntouched(wv)
        val overrides = GamesActivity::class.java.declaredMethods.map { it.name }.filter { it in setOf("onKeyDown", "onKeyUp", "dispatchKeyEvent", "onKeyShortcut") }
        assertTrue("the launcher intercepts no keys itself: $overrides", overrides.isEmpty())
    }

    @Test fun backDoesNotInjectAnyKeyEventIntoTheGame() {
        play(eagler())
        repeat(3) { back() }; find(Text.GUIDE_RETURN)?.performClick(); idle(); pill().performClick(); idle()
        assertTrue("no key event reached the game: ${KeySpyShadowWebView.keys}", KeySpyShadowWebView.keys.isEmpty())
    }

    // ------------------------------------------------------------------ 9. other games keep their Back
    @Test fun backInAnotherGameStillClosesIt() {
        play(game("snake", false)); val wv = web()!!
        back()
        assertNull(player()); assertNull(web()); assertEquals(0, dialogCount()); assertTrue(shadowOf(wv).wasDestroyCalled())
    }

    @Test fun theCloseControlInAnotherGameStillClosesItImmediately() {
        play(game("snake", false)); val wv = web()!!
        pill().performClick(); idle()
        assertNull(player()); assertEquals(0, dialogCount()); assertTrue(shadowOf(wv).wasDestroyCalled())
    }

    @Test fun backOnTheHubStillLeavesTheApp() {
        back(); assertTrue(a.isFinishing)
    }

    // ------------------------------------------------------------------ 10. window state: landscape, bars, cutout
    @Test fun landscapeAndTheHiddenChromeStayWhileDialogsAreOpenAndAreRestoredOnExit() {
        val status = field<View>("statusView"); val island = field<View>("islandView"); val indicator = field<View>("homeIndicator")
        val hubOrientation = a.requestedOrientation
        play(eagler())
        assertEquals(ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE, a.requestedOrientation)
        assertEquals(View.GONE, status.visibility); assertEquals(View.GONE, island.visibility); assertEquals(View.GONE, indicator.visibility)
        back()
        assertEquals("a dialog does not leave landscape", ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE, a.requestedOrientation)
        assertEquals(View.GONE, status.visibility); assertTrue(field<Boolean>("immersivePlay"))
        click(Text.GUIDE_AT_TITLE); click(Text.CONFIRM_EXIT)
        assertEquals("the hub is portrait again", ActivityInfo.SCREEN_ORIENTATION_PORTRAIT, a.requestedOrientation)
        assertEquals(View.VISIBLE, status.visibility); assertEquals(View.VISIBLE, island.visibility); assertEquals(View.VISIBLE, indicator.visibility)
        assertFalse(field<Boolean>("immersivePlay"))
        assertTrue("the hub orientation was only changed by Eaglercraft", hubOrientation != ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE)
    }

    @Test fun landscapeIsNotTouchedWhenADialogIsDismissed() {
        play(eagler()); back(); click(Text.GUIDE_RETURN)
        assertEquals(ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE, a.requestedOrientation); assertTrue(field<Boolean>("immersivePlay"))
    }

    @Test fun theDialogStaysClearOfTheCutoutAndFollowsARotation() {
        val apply = GamesActivity::class.java.getDeclaredMethod("applyPlayPad", PlayWindowPolicy.Pad::class.java).apply { isAccessible = true }
        play(eagler())
        apply.invoke(a, PlayWindowPolicy.Pad(110, 0, 0, 0))            // camera on the left
        back()
        val layer = alertView()!!
        assertEquals(110, layer.paddingLeft); assertEquals(0, layer.paddingRight)
        apply.invoke(a, PlayWindowPolicy.Pad(0, 0, 96, 0))             // the phone is turned: camera on the right
        assertEquals(0, layer.paddingLeft); assertEquals(96, layer.paddingRight)
        click(Text.GUIDE_AT_TITLE)                                      // the next dialog starts with the current padding
        assertEquals(96, alertView()!!.paddingRight)
    }

    @Test fun theDialogIsAccessibleAndItsButtonsAreTouchSized() {
        play(eagler()); back()
        assertEquals(Text.GUIDE_TITLE, alertView()!!.accessibilityPaneTitle)
        val min = (52f * a.resources.displayMetrics.density + 0.5f).toInt()
        for (label in listOf(Text.GUIDE_RETURN, Text.GUIDE_AT_TITLE)) {
            val b = find(label)!!
            assertTrue("'$label' is clickable and focusable", b.isClickable && b.isFocusable)
            assertEquals("'$label' is at least 52 dp tall", min, b.minHeight)
        }
    }

    // ================================================================== the exit fade (the 160 ms between "Exit Game" and the hub)
    /** Confirms an exit and leaves the fade running: the frame is still fading, nothing has been cleaned up yet. */
    private fun startExitFade(wv: WebView) {
        Prefs.reduceMotion = false
        back(); click(Text.GUIDE_AT_TITLE)
        find(Text.CONFIRM_EXIT)!!.performClick()          // no idle(): the looper has not run, so the fade is pending
        assertNull("the game is closing", player()); assertEquals("cleanup waits for the fade to end", 0, destroys())
        assertFalse(a.isFinishing)
    }

    @Test fun backDuringTheExitFadeDoesNotFinishTheApp() {
        play(eagler()); val wv = web()!!
        startExitFade(wv)
        repeat(6) { backNow() }
        assertFalse("Back during the fade must not quit the Games app", a.isFinishing)
        assertEquals("and must not open another dialog", 0, dialogCount())
        assertEquals("nor start cleanup a second time", 0, destroys())
        advance(400)
        assertEquals(1, destroys()); assertFalse(a.isFinishing)
    }

    @Test fun backDuringTheFadeCannotBypassTheConfirmationAndIsNotRememberedAfterIt() {
        play(eagler())
        // before the confirmation Back only ever closes the dialogs: the game is never closed by Back alone
        repeat(9) { back(); assertTrue(player() != null && destroys() == 0) }
        Prefs.reduceMotion = false
        if (dialogCount() == 0) back()
        click(Text.GUIDE_AT_TITLE); find(Text.CONFIRM_EXIT)!!.performClick()
        repeat(4) { backNow() }; advance(400)
        assertFalse("a Back pressed during the fade is swallowed, not replayed on the hub", a.isFinishing)
        assertEquals(1, destroys()); assertNull(web())
    }

    @Test fun repeatedBackAndExitTapsDuringTheFadeRunTheCleanupExactlyOnce() {
        play(eagler()); val wv = web()!!
        Prefs.reduceMotion = false
        back(); click(Text.GUIDE_AT_TITLE)
        val exit = find(Text.CONFIRM_EXIT)!!
        repeat(4) { exit.performClick() }
        repeat(4) { backNow() }
        advance(400); repeat(3) { back() }
        assertEquals("the WebView is destroyed exactly once", 1, destroys())
        assertTrue(shadowOf(wv).wasDestroyCalled()); assertEquals("about:blank", shadowOf(wv).lastLoadedUrl)
        assertEquals("no game frame is left behind", 0, texts(root()).count { it.text.toString() == "\u2039  Games" })
    }

    @Test fun afterTheFadeBackOnTheHubLeavesTheAppAsBefore() {
        play(eagler()); startExitFade(web()!!)
        backNow(); advance(400)
        assertFalse(a.isFinishing)
        back()
        assertTrue("only a Back on the hub, once the game is really gone, finishes the activity", a.isFinishing)
    }

    @Test fun theConfirmedExitReturnsToTheHubWithoutFinishingTheActivity() {
        play(eagler()); startExitFade(web()!!); advance(400)
        assertFalse(a.isFinishing); assertEquals(1, destroys())
        assertEquals("the hub is portrait again", ActivityInfo.SCREEN_ORIENTATION_PORTRAIT, a.requestedOrientation)
        assertFalse(field<Boolean>("immersivePlay"))
    }

    // ---- the OS destroys the activity: normal lifecycle, and still exactly one cleanup
    @Test fun theSystemDestroyingTheActivityMidFadeStillDestroysTheWebViewOnce() {
        play(eagler()); val wv = web()!!
        startExitFade(wv)
        controller.pause().stop().destroy()
        assertEquals("destroyed with the activity, not leaked", 1, destroys()); assertTrue(shadowOf(wv).wasDestroyCalled())
        advance(400)
        assertEquals("the fade's own end does not destroy it again", 1, destroys())
    }

    @Test fun theSystemDestroyingTheActivityAfterTheFadeDoesNotDestroyTwice() {
        play(eagler()); startExitFade(web()!!); advance(400)
        controller.pause().stop().destroy()
        assertEquals(1, destroys())
    }

    @Test fun theSystemDestroyingTheActivityWhileTheGameRunsDestroysItOnce() {
        play(eagler()); val wv = web()!!
        back()                                                 // with a leave dialog open
        controller.pause().stop().destroy()
        assertEquals(1, destroys()); assertTrue(shadowOf(wv).wasDestroyCalled())
    }

    @Test fun theSystemDestroyingTheActivityWithNoGameDestroysNothing() {
        controller.pause().stop().destroy()
        assertEquals(0, destroys())
    }

    // ---- window state is restored once, at the start of the fade, and left alone by Back
    @Test fun backDuringTheFadeLeavesTheRestoredHubWindowAlone() {
        val status = field<View>("statusView")
        play(eagler()); startExitFade(web()!!)
        assertEquals("the hub is restored as the fade starts", ActivityInfo.SCREEN_ORIENTATION_PORTRAIT, a.requestedOrientation)
        repeat(3) { backNow() }
        assertEquals(ActivityInfo.SCREEN_ORIENTATION_PORTRAIT, a.requestedOrientation); assertEquals(View.VISIBLE, status.visibility)
        advance(400)
        assertEquals(ActivityInfo.SCREEN_ORIENTATION_PORTRAIT, a.requestedOrientation)
    }

    // ---- other games and the keyboard
    @Test fun otherGamesStillCloseOnBackAndAreNotAskedAnything() {
        Prefs.reduceMotion = true
        play(game("snake", false)); val wv = web()!!
        back()
        assertNull(player()); assertEquals(0, dialogCount()); assertEquals(1, destroys()); assertTrue(shadowOf(wv).wasDestroyCalled())
    }

    @Test fun aKeyboardEscapeDuringTheFadeIsStillNotInterceptedAndChangesNothing() {
        play(eagler()); startExitFade(web()!!)
        val consumed = a.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_ESCAPE)) || a.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_ESCAPE))
        assertFalse(consumed); assertFalse(a.isFinishing); advance(400); assertEquals(1, destroys())
    }

    // ---- accessibility: while a leave dialog is up, the game behind it is not reachable by TalkBack, and is again afterwards
    @Test fun theGameBehindALeaveDialogIsHiddenFromAccessibilityUntilItIsDismissed() {
        play(eagler()); val frame = player()!!
        val before = frame.importantForAccessibility
        back()
        assertEquals(View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS, frame.importantForAccessibility)
        click(Text.GUIDE_AT_TITLE)
        assertEquals("still hidden on the second dialog", View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS, frame.importantForAccessibility)
        click(Text.CONFIRM_KEEP)
        assertEquals("the game is reachable again", before, frame.importantForAccessibility)
    }
}
