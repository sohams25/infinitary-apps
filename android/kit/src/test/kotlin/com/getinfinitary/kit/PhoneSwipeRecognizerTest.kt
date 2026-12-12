package com.getinfinitary.kit

import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * The iPhone's card swipe deciding (docs/ios.md, "Cards on the phone"): the first 10 dp decide, a swipe travels at least
 * 1.5 times as far sideways as up or down, a finger that rests half a second before it moves selects text, two fingers
 * never swipe, and a touch on a body's own sideways control stays the body's. The slow drag with the main thread held is
 * one the iPhone's card row heard all at once (`PhoneCardRowSwipes.json`).
 */
class PhoneSwipeRecognizerTest {
    private fun sample(x: Double, y: Double, time: Double) = PhoneTouchTrail.Sample(x, y, time)
    private fun recognizer(claimed: Boolean = false) = PhoneSwipeRecognizer(PhoneSwipeRule.row, sample(200.0, 300.0, 10.0), claimed)

    @Test fun aSidewaysDragBeginsOnceItPassesTenDpAndMovesNothingBefore() {
        val swipe = recognizer()
        assertEquals(PhoneSwipeRecognizer.State.Possible, swipe.follow(listOf(sample(194.0, 301.0, 10.02)), 1))
        assertEquals(0.0, swipe.drag, 0.0)
        assertEquals(PhoneSwipeRecognizer.State.Swiping, swipe.follow(listOf(sample(188.0, 302.0, 10.04)), 1))
        // 12 dp across, 2 dp down: 10 dp are the gesture's and the row follows the other 2 dp.
        assertEquals(-2.0, swipe.drag, 0.2)
        swipe.follow(listOf(sample(100.0, 305.0, 10.1)), 1)
        assertEquals(-90.0, swipe.drag, 0.5)
    }

    @Test fun aDragNeedingOneAndAHalfTimesAsMuchSidewaysScrollsInstead() {
        assertEquals(PhoneSwipeRecognizer.State.Failed, recognizer().follow(listOf(sample(190.0, 285.0, 10.03)), 1))
        assertEquals(PhoneSwipeRecognizer.State.Failed, recognizer().follow(listOf(sample(201.0, 280.0, 10.03)), 1))
        // 15 across and 10 down is exactly 1.5 times: it swipes.
        assertEquals(PhoneSwipeRecognizer.State.Swiping, recognizer().follow(listOf(sample(185.0, 310.0, 10.03)), 1))
    }

    @Test fun aFingerThatRestsHalfASecondSelectsTextAndNeverSwipes() {
        assertEquals(PhoneSwipeRecognizer.State.Failed, recognizer().follow(listOf(sample(188.0, 300.0, 10.5)), 1))
        assertEquals(PhoneSwipeRecognizer.State.Swiping, recognizer().follow(listOf(sample(188.0, 300.0, 10.49)), 1))
    }

    /** A swipe the app hears late, all samples in one event after a busy moment, reads its rest from the samples and not from when it heard them. */
    @Test fun aSwipeHeardAllAtOnceStillSwipesAsFarAsTheFingerWent() {
        val heard = iosFixture("PhoneCardRowSwipes.json")["swipes"].list.first { it["name"].text == "slow drag, main thread held" }
        val landing = heard["landing"].list.map { it.numeric!! }
        val all = heard["events"].list.flatMap { it.list }.map { sample(it.list[0].numeric!!, 0.0, it.list[1].numeric!!) }
        val swipe = PhoneSwipeRecognizer(PhoneSwipeRule.row, sample(landing[0], 0.0, landing[1]), false)
        assertEquals(PhoneSwipeRecognizer.State.Swiping, swipe.follow(all, 1))
        assertEquals(-153.6, swipe.drag, 1e-9)
    }

    @Test fun twoFingersAndABodysOwnControlNeverSwipe() {
        assertEquals(PhoneSwipeRecognizer.State.Failed, recognizer().follow(listOf(sample(188.0, 300.0, 10.03)), 2))
        assertEquals(PhoneSwipeRecognizer.State.Failed, recognizer(claimed = true).follow(listOf(sample(100.0, 300.0, 10.03)), 1))
    }

    @Test fun aFailedTouchStaysFailedHoweverItMovesNext() {
        val swipe = recognizer()
        swipe.follow(listOf(sample(201.0, 270.0, 10.03)), 1)
        assertEquals(PhoneSwipeRecognizer.State.Failed, swipe.follow(listOf(sample(0.0, 270.0, 10.2)), 1))
    }
}
