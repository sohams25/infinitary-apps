package com.getinfinitary.kit

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI

/**
 * INF-3110, INF-3460 and INF-4541 on the iPhone, the captain's plan for the card row: the row rests where a release past
 * 35% of the card's width or faster than 500 dp a second says, glides there on a spring with no bounce that starts at the
 * finger's speed, and goes round past either end. The iPhone's `PhoneCardRowGlideTests`, with a 361 dp card: one step of
 * 369 dp with its 8 dp gap.
 */
class PhoneCardRowTest {
    private val width = 361.0
    private val step = 369.0
    private val settle = 0.3

    /** Every lift speed from 0 to 5,000 dp a second, toward the next card or back, from a release at the slide-on point, from one just past the decide distance and from a long drag, never moves the row past where it stops. */
    @Test fun theGlideNeverPassesItsTarget() {
        for (moved in listOf(-12.0, -127.0, -250.0)) for (aim in listOf(-step, 0.0)) for (speed in 0..5000 step 50) for (sign in listOf(-1.0, 1.0)) {
            val glide = PhoneCardRowGlide(moved, aim, sign * speed, -3.0, settle)
            var time = 0.0
            while (!glide.done(time) && time < 2) {
                time += 1.0 / 120
                val place = glide.place(time)
                assertTrue("From $moved to $aim at ${sign * speed} dp a second, the row stood at $place after $time s",
                    if (aim < moved) place >= aim - 0.001 else place <= aim + 0.001)
                assertTrue("The lean passed upright", glide.leaning(time) <= 0.000_001)
            }
            assertTrue("From $moved to $aim at ${sign * speed} the glide never rested", glide.done(time))
        }
    }

    /** A release the iPhone's frame log measured: let go 127 dp across at 384 dp a second toward the next card carries on at the finger's speed and comes most of the way within the settle time. */
    @Test fun theGlideStartsAtTheFingersSpeed() {
        val glide = PhoneCardRowGlide(-127.0, -step, -384.0, -2.9, settle)
        val instant = 0.0001
        assertEquals(-384.0, (glide.place(instant) - glide.place(0.0)) / instant, 30.0)
        assertEquals(-127.0, glide.place(0.0), 0.0)
        assertTrue(glide.share(settle) > 0.9)
    }

    /** A drag let go 12 dp across that turned back at 950 dp a second starts no faster than the spring allows, so it glides back with no bounce. */
    @Test fun aFastReleaseNearItsTargetStartsNoFasterThanTheSpringAllows() {
        val glide = PhoneCardRowGlide(-12.0, 0.0, 950.0, -0.3, settle)
        // The spring's rate is a turn per settle time.
        assertEquals(2 * PI / settle, glide.start, 1e-9)
    }

    @Test fun aReleaseSlidesOnPastAThirdOfTheWidthOrAtAFlick() {
        val turn = PhoneCardRowMotion::release
        // 35% of 361 dp is 126.35 dp.
        assertEquals(PhoneCardRowMotion.Release.Turn(1), turn(-127.0, -10.0, width, true, true))
        assertEquals(PhoneCardRowMotion.Release.Turn(-1), turn(127.0, 10.0, width, true, true))
        assertEquals(PhoneCardRowMotion.Release.GlideBack, turn(-126.0, -400.0, width, true, true))
        assertEquals(PhoneCardRowMotion.Release.Turn(1), turn(-40.0, -500.0, width, true, true))
        // A flick against the way the finger went glides back, and so does a lift the system cancelled.
        assertEquals(PhoneCardRowMotion.Release.GlideBack, turn(-40.0, 800.0, width, true, true))
        assertEquals(PhoneCardRowMotion.Release.GlideBack, turn(-200.0, null, width, true, true))
        // A lone card, or a card that left the stack mid-swipe, only glides back.
        assertEquals(PhoneCardRowMotion.Release.GlideBack, turn(-200.0, -900.0, width, false, true))
        assertEquals(PhoneCardRowMotion.Release.GlideBack, turn(-200.0, -900.0, width, true, false))
    }

    @Test fun theRowFollowsAFingerAndALoneCardGivesAThirdOfIt() {
        assertEquals(-100.0, PhoneCardRowMotion.travel(-100.0, true), 0.0)
        assertEquals(-30.0, PhoneCardRowMotion.travel(-100.0, false), 1e-9)
        // The lean is 3 degrees at the slide-on point and grows a little past it, never beyond 1.4 times.
        assertEquals(-3.0, PhoneCardRowMotion.lean(-126.35, width), 1e-9)
        assertEquals(4.2, PhoneCardRowMotion.lean(900.0, width), 1e-9)
        // The card the finger took leans by the whole angle, every other card by two thirds of it.
        assertEquals(3.0, PhoneCardRowMotion.leaning(3.0, "a", "a"), 1e-9)
        assertEquals(2.0, PhoneCardRowMotion.leaning(3.0, "b", "a"), 1e-9)
        assertEquals(3.0, PhoneCardRowMotion.leaning(3.0, "b", null), 1e-9)
    }

    @Test fun theRowIsARing() {
        assertEquals(listOf(2, 0, 1), listOf(-1, 3, 4).map { PhoneCardRing.index(it, 3) })
        // Three cards or more: the neighbours going round, so the first card shows the last's edge at its left.
        assertEquals(listOf(PhoneCardRing.Slot(-1, 3), PhoneCardRing.Slot(0, 0), PhoneCardRing.Slot(1, 1)), PhoneCardRing.slots(0, 4, null))
        assertEquals(listOf(PhoneCardRing.Slot(-1, 2), PhoneCardRing.Slot(0, 3), PhoneCardRing.Slot(1, 0)), PhoneCardRing.slots(3, 4, null))
        // Two cards: the other sits on the side the last move came from or a swipe heads to, else on its own side in the stack.
        assertEquals(listOf(PhoneCardRing.Slot(0, 0), PhoneCardRing.Slot(1, 1)), PhoneCardRing.slots(0, 2, null))
        assertEquals(listOf(PhoneCardRing.Slot(-1, 0), PhoneCardRing.Slot(0, 1)), PhoneCardRing.slots(1, 2, null))
        assertEquals(listOf(PhoneCardRing.Slot(-1, 1), PhoneCardRing.Slot(0, 0)), PhoneCardRing.slots(0, 2, -1))
        assertEquals(listOf(PhoneCardRing.Slot(0, 0)), PhoneCardRing.slots(0, 1, 1))
        assertEquals(emptyList<PhoneCardRing.Slot>(), PhoneCardRing.slots(3, 3, null))
    }

    /** A glide heading forward from the last card to the first went one card, not the whole row back. */
    @Test fun aMoveRoundTheRingCountsTheCardsItWent() {
        assertEquals(1, PhoneCardRing.steps(3, 0, 4, 1))
        assertEquals(-1, PhoneCardRing.steps(0, 3, 4, -1))
        assertEquals(0, PhoneCardRing.steps(2, 2, 4, 1))
        assertEquals(2, PhoneCardRing.steps(0, 2, 4, 1))
        assertEquals(-2, PhoneCardRing.steps(0, 2, 4, -1))
    }
}
