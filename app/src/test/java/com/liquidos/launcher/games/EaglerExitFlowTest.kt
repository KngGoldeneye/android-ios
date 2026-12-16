package com.liquidos.launcher.games

import com.liquidos.launcher.games.EaglerExitFlow.Stage
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The interim leave flow, on the JVM. The launcher cannot know that a world has finished saving, so what is tested is that the game can only
 * be closed after both dialogs were answered, that it closes at most once, and that nothing ever closes it on its own.
 */
class EaglerExitFlowTest {
    private fun atConfirm() = EaglerExitFlow().apply { begin(); returnedToTitle() }

    // ------------------------------------------------------------------ opening
    @Test fun startsClosed() = assertEquals(Stage.NONE, EaglerExitFlow().stage)

    @Test fun backOrThePillOpensTheGuide() {
        val f = EaglerExitFlow()
        assertTrue(f.begin())
        assertEquals(Stage.GUIDE, f.stage)
        assertTrue(f.isOpen)
    }

    @Test fun repeatedRequestsDoNotCreateASecondDialog() {
        val f = EaglerExitFlow()
        assertTrue(f.begin())
        repeat(5) { assertFalse(f.begin()) }          // the caller shows a dialog only when begin() is true
        assertEquals(Stage.GUIDE, f.stage)
        f.returnedToTitle()
        repeat(5) { assertFalse(f.begin()) }          // also not on top of the confirmation
        assertEquals(Stage.CONFIRM, f.stage)
    }

    // ------------------------------------------------------------------ first dialog
    @Test fun returnToGameDismissesWithoutExiting() {
        val f = EaglerExitFlow(); f.begin()
        assertTrue(f.returnToGame())
        assertEquals(Stage.NONE, f.stage)
        assertFalse(f.confirmExit())                   // nothing left that could close the game
    }

    @Test fun iveReturnedToTitleOpensTheSecondConfirmationOnly() {
        val f = EaglerExitFlow(); f.begin()
        assertTrue(f.returnedToTitle())
        assertEquals(Stage.CONFIRM, f.stage)
    }

    @Test fun theGuideCannotExitTheGame() {
        val f = EaglerExitFlow(); f.begin()
        assertFalse(f.confirmExit())                   // skipping the confirmation is impossible
        assertEquals(Stage.GUIDE, f.stage)
        assertFalse(f.keepPlaying())
    }

    // ------------------------------------------------------------------ second dialog
    @Test fun keepPlayingDismissesWithoutExiting() {
        val f = atConfirm()
        assertTrue(f.keepPlaying())
        assertEquals(Stage.NONE, f.stage)
        assertFalse(f.confirmExit())
    }

    @Test fun exitGameIsConfirmedExactlyOnce() {
        val f = atConfirm()
        assertTrue(f.confirmExit())
        repeat(10) { assertFalse(f.confirmExit()) }    // a double tap, or a tap racing Back, cannot close the game twice
        assertEquals(Stage.NONE, f.stage)
    }

    @Test fun exitGameFromOtherStagesDoesNothing() {
        assertFalse(EaglerExitFlow().confirmExit())    // no dialog at all
        val f = EaglerExitFlow(); f.begin()
        assertFalse(f.confirmExit())                   // only the first dialog
    }

    @Test fun theFirstDialogsButtonsDoNothingOnTheSecond() {
        val f = atConfirm()
        assertFalse(f.returnToGame()); assertFalse(f.returnedToTitle())
        assertEquals(Stage.CONFIRM, f.stage)
    }

    // ------------------------------------------------------------------ Back and teardown
    @Test fun backOnEitherDialogDismissesWithoutExiting() {
        val first = EaglerExitFlow(); first.begin(); first.dismiss()
        assertEquals(Stage.NONE, first.stage); assertFalse(first.confirmExit())
        val second = atConfirm(); second.dismiss()
        assertEquals(Stage.NONE, second.stage); assertFalse(second.confirmExit())
    }

    @Test fun afterADismissTheFlowCanStartAgain() {
        val f = atConfirm(); f.dismiss()
        assertTrue(f.begin())
        assertEquals(Stage.GUIDE, f.stage)             // a fresh guide: confirming once never carries over
        assertFalse(f.confirmExit())
    }

    @Test fun afterExitTheFlowCanStartAgainForTheNextGame() {
        val f = atConfirm(); assertTrue(f.confirmExit())
        assertTrue(f.begin()); assertEquals(Stage.GUIDE, f.stage)
    }

    // ------------------------------------------------------------------ wording: the launcher never claims a world is saved
    @Test fun theConfirmationSaysWhatTheSpecRequires() =
        assertEquals("The launcher cannot verify that saving has completed. Leaving now may result in lost progress.", EaglerExitFlow.Text.CONFIRM_MESSAGE)

    @Test fun theGuideListsTheFiveStepsInOrder() {
        val steps = EaglerExitFlow.Text.GUIDE_STEPS
        assertEquals(5, steps.size)
        assertTrue(steps[1].contains("Game Menu"))
        assertTrue(steps[2].contains("Save and Quit to Title"))
        assertTrue(steps[3].contains("title screen"))
    }

    @Test fun theGuideAdmitsTheLauncherCannotVerifySaving() {
        assertTrue(EaglerExitFlow.Text.GUIDE_LIMIT.contains("cannot verify"))
        assertTrue(EaglerExitFlow.Text.GUIDE_LIMIT.contains("cannot promise"))
    }

    @Test fun noTextClaimsAWorldIsSavedOrThatTheTitleScreenProvesIt() {
        val T = EaglerExitFlow.Text
        val all = (listOf(T.GUIDE_TITLE, T.GUIDE_INTRO, T.GUIDE_LIMIT, T.GUIDE_RETURN, T.GUIDE_AT_TITLE, T.CONFIRM_TITLE, T.CONFIRM_MESSAGE, T.CONFIRM_KEEP, T.CONFIRM_EXIT) + T.GUIDE_STEPS)
        // a disclaimer ("cannot promise that your world is saved") may name the idea; only a sentence that says it WITHOUT a negation is a claim
        val sentences = all.flatMap { it.lowercase().split('.', '\n', '?', '!') }.map { it.trim() }.filter { it.isNotEmpty() }
        val claims = sentences.filter { s -> listOf("cannot", "can't", "not ", "no world").none { s.contains(it) } }
        for (claim in listOf("has been saved", "was saved", "is saved", "are saved", "saved successfully", "safely saved", "save complete", "saving is complete", "progress is safe", "nothing will be lost", "guaranteed")) {
            for (s in claims) assertFalse("must not say '$claim': $s", s.contains(claim))
        }
        // and the check really does catch a claim
        assertTrue(listOf("your world is saved").filter { s -> listOf("cannot", "can't", "not ", "no world").none { s.contains(it) } }.any { it.contains("is saved") })
        assertTrue("the guide may only say 'best chance'", T.GUIDE_INTRO.contains("best chance"))
        assertTrue("the limit is stated, not implied", T.GUIDE_LIMIT.lowercase().contains("cannot verify"))
    }

    @Test fun theButtonsAreNamedAsRequired() {
        val T = EaglerExitFlow.Text
        assertEquals("Return to Game", T.GUIDE_RETURN); assertEquals("I've Returned to Title", T.GUIDE_AT_TITLE)
        assertEquals("Keep Playing", T.CONFIRM_KEEP); assertEquals("Exit Game", T.CONFIRM_EXIT)
    }
}
