package com.liquidos.launcher.games

import android.content.pm.ActivityInfo
import com.liquidos.launcher.games.PlayWindowPolicy.BackAction
import com.liquidos.launcher.games.PlayWindowPolicy.BarGuard
import com.liquidos.launcher.games.PlayWindowPolicy.BarGuard.Step
import com.liquidos.launcher.games.PlayWindowPolicy.Pad
import com.liquidos.launcher.games.PlayWindowPolicy.PlayOrientation
import com.liquidos.launcher.games.PlayWindowPolicy.CutoutTracker
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PlayWindowPolicyTest {
    private fun game(id: String, large: Boolean) = Game(
        id, "T", "s", "d", "x", 0, 0, "$id/index.html", "Arcade", 1, 1, listOf("solo"), false,
        builtin = !large, pack = "", size = 0, sha256 = "", featured = false,
        largeFile = if (large) "large/$id.html" else "", isLarge = large
    )

    // ------------------------------------------------------------------ which games
    @Test fun eaglercraftGetsImmersiveLandscape() = assertTrue(PlayWindowPolicy.immersiveLandscape(game("eaglercraft-zeus", true)))
    @Test fun ordinaryGamesKeepTheHubWindow() = assertFalse(PlayWindowPolicy.immersiveLandscape(game("snake", false)))

    // ------------------------------------------------------------------ bar visibility (status OR navigation, never the caption bar)
    @Test fun barsVisibleIfEitherBarIs() {
        assertTrue(PlayWindowPolicy.barsVisible(true, false)); assertTrue(PlayWindowPolicy.barsVisible(false, true))
        assertTrue(PlayWindowPolicy.barsVisible(true, true)); assertFalse(PlayWindowPolicy.barsVisible(false, false))
    }

    @Test fun transientBarsAreScheduledForRehideThenCancelledOnceHidden() {
        val g = BarGuard()
        assertEquals(Step.CANCEL_REHIDE, g.onInsets(false, false, false, true))        // bars hidden: nothing pending
        assertEquals(Step.SCHEDULE_REHIDE, g.onInsets(false, true, false, true))      // a swipe revealed the navigation bar
        assertEquals(Step.SCHEDULE_REHIDE, g.onInsets(true, true, false, true))       // the status bar too
        assertEquals(Step.CANCEL_REHIDE, g.onInsets(false, false, false, true))       // hidden again (by the system or by us)
    }

    @Test fun nothingIsScheduledWithoutWindowFocus() = assertEquals(Step.NONE, BarGuard().onInsets(true, true, false, false))

    @Test fun rehideFiresOnlyWhenBarsAreStillThereAndNoKeyboard() {
        val g = BarGuard()
        assertTrue(g.shouldRehide(true, false, ime = false, hasFocus = true))
        assertFalse(g.shouldRehide(false, false, ime = false, hasFocus = true))       // the system already hid them
        assertFalse(g.shouldRehide(true, true, ime = true, hasFocus = true))          // keyboard up
        assertFalse(g.shouldRehide(true, true, ime = false, hasFocus = false))
    }

    // ------------------------------------------------------------------ keyboard open and close
    @Test fun keyboardOpenNeverRehidesAndCloseReassertsOnce() {
        val g = BarGuard()
        assertEquals(Step.CANCEL_REHIDE, g.onInsets(false, true, true, true))         // keyboard opens, nav bar came back on API 28-29
        assertTrue(g.imeVisible)
        assertEquals(Step.CANCEL_REHIDE, g.onInsets(false, true, true, true))         // still open: no hiding while it is displayed
        assertEquals(Step.REASSERT_NOW, g.onInsets(false, true, false, true))         // closed: bars reasserted immediately, no timer
        assertFalse(g.imeVisible)
        assertEquals(Step.SCHEDULE_REHIDE, g.onInsets(false, true, false, true))      // bars still visible afterwards: normal rehide path
    }

    @Test fun keyboardCloseWithBarsAlreadyHiddenStillReasserts() {
        val g = BarGuard()
        g.onInsets(false, false, true, true)
        assertEquals(Step.REASSERT_NOW, g.onInsets(false, false, false, true))
    }

    @Test fun api28And29StyleInsetsBehaveTheSame() {
        // On API 28-29 AndroidX reports status/navigation/ime visibility individually (caption bar is always "not visible"),
        // which is exactly what the guard consumes; the sequence below is what a legacy IME open/close looks like.
        val g = BarGuard()
        val steps = listOf(
            g.onInsets(false, false, false, true), g.onInsets(false, true, true, true),
            g.onInsets(false, true, true, true), g.onInsets(false, true, false, true), g.onInsets(false, false, false, true))
        assertEquals(listOf(Step.CANCEL_REHIDE, Step.CANCEL_REHIDE, Step.CANCEL_REHIDE, Step.REASSERT_NOW, Step.CANCEL_REHIDE), steps)
    }

    @Test fun graceIsShortAndFixed() = assertTrue(PlayWindowPolicy.TRANSIENT_GRACE_MS in 1000..5000)

    // ------------------------------------------------------------------ orientation
    private val SENSOR = ActivityInfo.SCREEN_ORIENTATION_SENSOR
    private val PORTRAIT = ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
    private val LANDSCAPE = ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE

    @Test fun leavingGameReturnsHubToPortraitEvenFromFreeSensor() {
        val o = PlayOrientation()
        assertEquals(LANDSCAPE, o.enter(SENSOR))
        assertTrue(o.active)
        assertEquals(PORTRAIT, o.exit())
        assertFalse(o.active)
    }

    @Test fun savedOrientationIsNotOverwrittenByRepeatedEnter() {
        val o = PlayOrientation()
        o.enter(SENSOR)
        assertEquals(LANDSCAPE, o.enter(LANDSCAPE))             // a second callback sees our own lock
        assertEquals(SENSOR, o.saved)
    }

    @Test fun anOriginalPortraitLockIsKept() {
        val o = PlayOrientation()
        o.enter(ActivityInfo.SCREEN_ORIENTATION_REVERSE_PORTRAIT)
        assertEquals(ActivityInfo.SCREEN_ORIENTATION_REVERSE_PORTRAIT, o.exit())
    }

    @Test fun exitIsIdempotentAndWorksWithoutEnterOrMidRotation() {
        val o = PlayOrientation()
        assertEquals(PORTRAIT, o.exit()); assertNull(o.restoreForOtherGame())    // exit with nothing saved (destroy path) changes nothing
        o.enter(ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED)
        assertEquals(PORTRAIT, o.exit())                         // while the enter rotation has not finished
        assertEquals(PORTRAIT, o.exit())                         // and again
        assertEquals(ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED, o.saved)
    }

    @Test fun anotherGameAfterEaglercraftGetsTheOriginalSensorBackOnce() {
        val o = PlayOrientation()
        o.enter(SENSOR); assertEquals(PORTRAIT, o.exit())
        assertEquals(SENSOR, o.restoreForOtherGame())            // another landscape-capable game starts: rotates freely again
        assertNull(o.restoreForOtherGame())                      // nothing more to hand back
        assertNull(o.saved)
    }

    @Test fun hubStaysPortraitUntilAnotherGameStarts() {
        val o = PlayOrientation()
        o.enter(SENSOR); o.exit()
        assertEquals(PORTRAIT, o.exit())                         // still portrait: nothing restored just by leaving or repeating
        assertEquals(SENSOR, o.saved)
    }

    @Test fun nothingIsHandedBackWhileEaglercraftIsStillOpen() {
        val o = PlayOrientation()
        o.enter(SENSOR)
        assertNull(o.restoreForOtherGame())
        assertEquals(LANDSCAPE, o.enter(PORTRAIT))
    }

    @Test fun repeatedEnterExitKeepsTheFirstOriginal() {
        val o = PlayOrientation()
        repeat(4) {
            assertEquals(LANDSCAPE, o.enter(if (it == 0) SENSOR else PORTRAIT))   // after the first exit the activity reports portrait
            assertEquals(PORTRAIT, o.exit())
        }
        assertEquals(SENSOR, o.saved)
        assertEquals(SENSOR, o.restoreForOtherGame())
    }

    @Test fun reEnterAfterOtherGameSavesTheHubOrientationAgain() {
        val o = PlayOrientation()
        o.enter(SENSOR); o.exit(); o.restoreForOtherGame()
        o.enter(SENSOR)
        assertEquals(SENSOR, o.saved)
    }

    // ------------------------------------------------------------------ Back
    @Test fun backInEaglercraftOpensTheLeaveGuideAndNeverClosesOrEscapes() {
        // every Back is the guide: it is neither CLOSE_GAME (a stray Back must not quit) nor sent to the game
        repeat(5) { assertEquals(BackAction.GUIDE_LEAVE, PlayWindowPolicy.backAction(false, false, playing = true, guidedLeave = true, pageReady = true)) }
        assertTrue(BackAction.values().none { it.name.contains("ESCAPE") })
    }

    @Test fun backWhileALeaveDialogIsOpenClosesItSoDialogsNeverPileUp() {
        // both leave dialogs are alerts: Back on the first is "Return to Game", Back on the second is "Keep Playing"; neither closes the game
        assertEquals(BackAction.CLOSE_ALERT, PlayWindowPolicy.backAction(true, false, playing = true, guidedLeave = true, pageReady = true))
        assertEquals(BackAction.CLOSE_ALERT, PlayWindowPolicy.backAction(true, false, playing = true, guidedLeave = true, pageReady = false))
    }

    @Test fun backWhileThePageIsNotUpYetAsksInsteadOfSwallowingOrQuitting() {
        assertEquals(BackAction.CONFIRM_LEAVE, PlayWindowPolicy.backAction(false, false, playing = true, guidedLeave = true, pageReady = false))
    }

    @Test fun backOutsideEaglercraftIsUnchanged() {
        assertEquals(BackAction.CLOSE_ALERT, PlayWindowPolicy.backAction(true, true, true, true))
        assertEquals(BackAction.CLOSE_SHEET, PlayWindowPolicy.backAction(false, true, false, false))
        assertEquals(BackAction.CLOSE_GAME, PlayWindowPolicy.backAction(false, false, playing = true, guidedLeave = false, pageReady = false))   // readiness only matters for Eaglercraft
        assertEquals(BackAction.CLOSE_GAME, PlayWindowPolicy.backAction(false, false, playing = true, guidedLeave = false, pageReady = true))      // other games still close on Back
        assertEquals(BackAction.FINISH, PlayWindowPolicy.backAction(false, false, false, false))
    }

    @Test fun backWhileAConfirmedEaglercraftExitIsFadingIsSwallowedInsteadOfQuittingTheApp() {
        // the state the bug lived in: the game is already gone (not playing, not immersive) but its exit is still fading
        assertEquals(BackAction.IGNORE, PlayWindowPolicy.backAction(false, false, playing = false, guidedLeave = false, closing = true))
        assertEquals(BackAction.FINISH, PlayWindowPolicy.backAction(false, false, playing = false, guidedLeave = false, closing = false))   // once it is really closed, Back on the hub leaves the app
        // nothing else can win over it: no dialog, sheet or leave action runs during the fade
        for (alert in listOf(true, false)) for (sheet in listOf(true, false)) for (playing in listOf(true, false)) for (guided in listOf(true, false)) for (ready in listOf(true, false))
            assertEquals(BackAction.IGNORE, PlayWindowPolicy.backAction(alert, sheet, playing, guided, ready, closing = true))
    }

    @Test fun closingDefaultsToOffSoEveryOtherBackIsUnchanged() {
        assertEquals(BackAction.GUIDE_LEAVE, PlayWindowPolicy.backAction(false, false, true, true, true))
        assertEquals(BackAction.CLOSE_GAME, PlayWindowPolicy.backAction(false, false, true, false, true))
        assertEquals(BackAction.FINISH, PlayWindowPolicy.backAction(false, false, false, false, true))
    }

    @Test fun afterLeavingEaglercraftBackLeavesTheApp() =
        assertEquals(BackAction.FINISH, PlayWindowPolicy.backAction(false, false, playing = false, guidedLeave = false))

    // ------------------------------------------------------------------ cutout, both landscape directions
    @Test fun cutoutOnTheLeftOfALandscapePhone() = assertEquals(Pad(110, 0, 0, 0), PlayWindowPolicy.cutoutPad(true, 110, 0, 0, 0))
    @Test fun cutoutOnTheRightOfALandscapePhone() = assertEquals(Pad(0, 0, 110, 0), PlayWindowPolicy.cutoutPad(true, 0, 0, 110, 0))
    @Test fun stalePortraitInsetsAreNotAppliedBeforeTheRotationFinishes() = assertEquals(PlayWindowPolicy.NO_PAD, PlayWindowPolicy.cutoutPad(false, 0, 110, 0, 0))
    @Test fun noCutoutMeansNoBlankSpace() = assertEquals(PlayWindowPolicy.NO_PAD, PlayWindowPolicy.cutoutPad(true, 0, 0, 0, 0))

    // ------------------------------------------------------------------ cutout timing (insets vs configuration)
    @Test fun insetsBeforeConfigurationAreNotAppliedUntilAFreshDispatch() {
        val c = CutoutTracker()
        assertEquals(PlayWindowPolicy.NO_PAD, c.onInsets(false, 110, 0, 0, 0))     // landscape insets, configuration still portrait
        val r = c.onConfig(true)                                                   // configuration catches up
        assertEquals(PlayWindowPolicy.NO_PAD, r.pad); assertTrue(r.needFreshInsets)
        assertEquals(Pad(110, 0, 0, 0), c.onInsets(true, 110, 0, 0, 0))            // the requested dispatch: applied, never permanently skipped
    }

    @Test fun configurationBeforeInsetsWaitsForTheLandscapeDispatch() {
        val c = CutoutTracker()
        c.onInsets(false, 0, 110, 0, 0)                                            // the portrait cutout from the hub
        val r = c.onConfig(true)
        assertEquals(PlayWindowPolicy.NO_PAD, r.pad)                               // stale portrait top padding is not applied
        assertTrue(r.needFreshInsets)
        assertEquals(Pad(0, 0, 110, 0), c.onInsets(true, 0, 0, 110, 0))
    }

    @Test fun insetsAlreadyLandscapeAreReappliedByTheConfigurationWithoutAnotherDispatch() {
        val c = CutoutTracker()
        c.onInsets(true, 110, 0, 0, 0)
        val r = c.onConfig(true)
        assertEquals(Pad(110, 0, 0, 0), r.pad); assertFalse(r.needFreshInsets)
    }

    @Test fun flippingBetweenTheTwoLandscapesMovesThePadding() {
        val c = CutoutTracker()
        assertEquals(Pad(110, 0, 0, 0), c.onInsets(true, 110, 0, 0, 0))
        assertEquals(Pad(0, 0, 110, 0), c.onInsets(true, 0, 0, 110, 0))            // same configuration, new rotation, new insets
    }

    @Test fun rotatingBackToPortraitClearsThePaddingWhilePlaying() {
        val c = CutoutTracker()
        c.onInsets(true, 110, 0, 0, 0)
        assertEquals(PlayWindowPolicy.NO_PAD, c.onConfig(false).pad)
    }

    @Test fun exitFadeKeepsItsPaddingThroughRotationUntilReset() {
        val c = CutoutTracker()
        c.onInsets(true, 110, 0, 0, 0)
        c.freeze()                                                                 // exit started; the phone rotates back to portrait
        assertEquals(Pad(110, 0, 0, 0), c.onConfig(false).pad)
        assertEquals(Pad(110, 0, 0, 0), c.onInsets(false, 0, 90, 0, 0))
        c.reset()                                                                  // fade finished, frame removed
        assertEquals(PlayWindowPolicy.NO_PAD, c.applied)
    }

    @Test fun anotherSessionStartsCleanAfterAFrozenOne() {
        val c = CutoutTracker()
        c.onInsets(true, 110, 0, 0, 0); c.freeze(); c.reset()
        assertEquals(Pad(0, 0, 110, 0), c.onInsets(true, 0, 0, 110, 0))
        assertEquals(PlayWindowPolicy.NO_PAD, CutoutTracker().onConfig(true).pad)
    }

    // ------------------------------------------------------------------ keyboard signal per API level
    @Test fun api30UsesTheInsetsOnly() {
        assertTrue(PlayWindowPolicy.imeActive(30, insetsIme = true, editorActive = false))
        assertFalse(PlayWindowPolicy.imeActive(34, insetsIme = false, editorActive = true))     // an editor alone is not the keyboard on API 30+
    }

    @Test fun api28And29TreatAnActiveEditorAsAKeyboardSoBarsAreNotFoughtOver() {
        assertTrue(PlayWindowPolicy.imeActive(28, insetsIme = false, editorActive = true))
        assertTrue(PlayWindowPolicy.imeActive(29, insetsIme = true, editorActive = false))
        assertFalse(PlayWindowPolicy.imeActive(29, insetsIme = false, editorActive = false))
    }

    @Test fun keyboardOpenOnApi28SuppressesTheRehideThatWouldFightIt() {
        val g = BarGuard()
        val ime = PlayWindowPolicy.imeActive(28, insetsIme = false, editorActive = true)
        assertEquals(Step.CANCEL_REHIDE, g.onInsets(false, true, ime, true))
        assertFalse(g.shouldRehide(false, true, ime, true))
    }

    // ------------------------------------------------------------------ callback bookkeeping
    private class Fake { var posts = 0; var cancels = 0; val c = PlayWindowPolicy.RehideController({ posts++ }, { cancels++ }) }

    @Test fun onlyOneRehideIsEverPending() {
        val f = Fake()
        repeat(5) { f.c.request() }
        assertEquals(1, f.posts); assertTrue(f.c.pending)
        f.c.fired(); f.c.request()
        assertEquals(2, f.posts)
    }

    @Test fun destroyLeavingTheGameOrOpeningTheKeyboardCancelsThePendingRehide() {
        val f = Fake()
        f.c.request(); f.c.cancel()
        assertFalse(f.c.pending); assertEquals(1, f.cancels)
        f.c.cancel()                                                               // cancelling twice (leave, then destroy) is harmless
        assertFalse(f.c.pending)
        f.c.request()
        assertEquals(2, f.posts)                                                   // and a new request is possible afterwards
    }
}
