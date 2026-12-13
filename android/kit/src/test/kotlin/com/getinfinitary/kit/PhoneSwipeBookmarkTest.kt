package com.getinfinitary.kit

import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

/**
 * INF-10660's approved bookmark: it slides out from behind the card's trailing edge with 14 dp kept under the card, and its
 * outer end stays 10 dp inside the stage measured through the lean, so the label never leaves the screen during a throw
 * (the captain: the stamp "get[s] hidden off screen very quickly"). The iPhone's `PhoneSwipeBookmarkTests`.
 */
class PhoneSwipeBookmarkTest {
    /** Where a point of the card lands on screen once the card leans `degrees` about a foot's centre: y grows downward, so a positive angle turns the card clockwise. */
    private fun turned(x: Double, y: Double, aboutX: Double, aboutY: Double, degrees: Double): Pair<Double, Double> {
        val angle = degrees * PI / 180
        val dx = x - aboutX
        val dy = y - aboutY
        return (aboutX + dx * cos(angle) - dy * sin(angle)) to (aboutY + dx * sin(angle) + dy * cos(angle))
    }

    /**
     * A bounded check of two rules over every pose the deck gives a card: dragged to 1.6 times the decide line each way in
     * 2 dp steps, and flown off at the throw's lean, on stage widths of a small phone, a large phone, a foldable and the 11-
     * and 13-inch tablets, for cards 180 to 700 dp tall and labels from "Undo" to a long button name.
     * Rule 1: at least 14 dp of the bookmark stay under the card.
     * Rule 2: whenever any of it shows, both outer corners of its tail stay at least 10 dp inside the stage, and it shows as
     * far as that allows.
     */
    @Test fun bookmarkStaysTuckedAndOnScreenThroughEveryPose() {
        val margin = PhoneSwipeBookmark.MARGIN
        val tuck = PhoneSwipeBookmark.TUCK
        var checked = 0
        for (stage in listOf(375.0, 402.0, 440.0, 834.0, 1032.0)) {
            val cardMinX = 16.0
            val cardWidth = stage - 32
            val line = PhoneSwipeDecideMotion.decideDistance(cardWidth)
            val fly = 1.5 * max(cardWidth, 320.0)
            for (cardHeight in listOf(180.0, 292.0, 346.0, 438.0, 700.0)) for (width in listOf(80.0, 140.0, 236.0, 360.0)) for (direction in listOf(1.0, -1.0)) {
                val drags = generateSequence(0.0) { it + 2 }.takeWhile { it <= 1.6 * line }.map { travel ->
                    val offset = direction * travel
                    offset to PhoneSwipeDecideMotion.LEAN_DEG * (offset / line).coerceIn(-1.4, 1.4)
                }
                val flights = (0..20).map { step ->
                    val share = step * 0.05
                    direction * (line + (fly - line) * share) to direction * PhoneSwipeDecideMotion.LEAN_DEG * 1.8 * share
                }
                for ((offset, lean) in drags.toList() + flights) {
                    val slide = PhoneSwipeBookmark.slide(width, direction, offset, lean, cardMinX, cardWidth, cardHeight, stage)
                    val at = "stage $stage card $cardHeight label $width offset $offset lean $lean"
                    assertTrue(at, slide >= 0)
                    assertTrue("Rule 1, $at: ${width - slide} under the card", width - slide >= tuck - 1e-9)

                    // The card's own corners before it leans: its foot at y = 0, its top at -cardHeight.
                    val left = cardMinX + offset
                    val right = left + cardWidth
                    // The card moves before it leans, and the lean turns about the unmoved frame's foot.
                    val footX = cardMinX + cardWidth / 2
                    val outerX = if (direction > 0) left - slide else right + slide
                    val corners = listOf(-cardHeight + PhoneSwipeBookmark.TOP, -cardHeight + PhoneSwipeBookmark.TOP + PhoneSwipeBookmark.HEIGHT)
                        .map { turned(outerX, it, footX, 0.0, lean).first }
                    val inside = corners.minOf { if (direction > 0) it else stage - it }
                    if (slide > 0) assertTrue("Rule 2, $at: outer corner $inside from the stage's edge", inside >= margin - 1e-6)
                    val full = abs(slide - (width - tuck)) < 1e-6
                    val atMargin = abs(inside - margin) < 1e-6
                    val hidden = slide == 0.0 && inside <= margin + 1e-6
                    assertTrue("Rule 2, $at: slid $slide, $inside from the edge", full || atMargin || hidden)
                    checked += 1
                }
            }
        }
        assertTrue("Checked only $checked poses", checked > 20_000)
    }
}
