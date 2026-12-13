package com.getinfinitary.app.journeys

import android.graphics.Rect
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.uiautomator.By
import com.getinfinitary.testhome.TestHome
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.util.regex.Pattern

/**
 * A card's diagram part full screen (the iPhone's `testCardDiagramCover`; INF-3881, "the diagram part needs the ability to
 * full screen like picture views. don't let scroll zoom it because that breaks the card scroll flow"). Data: the home's
 * `map-card`, a first mate card holding the architecture map filled with the project's own map, under words that make the
 * card taller than the screen. The `cards-diagram` part of the Android check (scripts/android-test-plan.ts).
 */
@RunWith(AndroidJUnit4::class)
class CardsDiagramJourney : CardJourney() {
    /**
     * Completion: a drag up from the map scrolls the card and opens nothing; a tap on the map opens the cover with the live
     * map, where a pinch enlarges a box and Fit fits it again; Done closes the cover. It fails when a drag opens the cover,
     * a pinch does not enlarge the map, Fit does not return it or the cover stays after Done.
     */
    @Test fun testCardDiagramCover() {
        val fixture = JSONObject(TestHome.post("map-card"))
        val part = fixture.getString("part")
        waitFor("the map card") { exists(hasTestTag("card-title")) }
        waitInView(part, "the map's first box")
        val before = box(part)

        // A drag on the map scrolls the card, which leaves the map's size alone.
        val room = before.centerX()
        device.swipe(room, before.centerY(), room, before.centerY() - SCROLL, SWIPE_STEPS)
        compose.waitForIdle()
        assertTrue("A drag on the map opens nothing", !exists(hasTestTag("card-diagram-cover")))
        val scrolled = box(part)
        assertTrue("A drag on the map scrolls the card: it was at ${before.top} and is at ${scrolled.top}", scrolled.top < before.top - SCROLL / 2)
        assertEquals("A drag leaves the map's size alone", before.width(), scrolled.width())

        // A tap on the map opens the cover, fitted.
        device.click(scrolled.centerX(), scrolled.centerY())
        waitFor("the diagram cover") { exists(hasTestTag("card-diagram-cover")) }
        val fitted = coverBox(part)
        assertTrue("The cover opens fitted: $fitted in a ${device.displayWidth} px screen", fitted.width() > 0 && fitted.left >= 0 && fitted.right <= device.displayWidth)

        // A pinch enlarges the map and Fit draws it as it opened.
        pinchOut()
        waitFor("a pinch to enlarge the map") { coverBox(part).width() > fitted.width() * 1.3 }
        tapBody(FIT)
        waitFor("Fit to draw the map as it opened") { kotlin.math.abs(coverBox(part).width() - fitted.width()) <= 2 }

        compose.onNodeWithTag("viewer-done").performClick()
        waitFor("Done to close the cover") { !exists(hasTestTag("card-diagram-cover")) }
        assertTrue("The card shows its map again", inView(part))
    }

    private fun box(words: String): Rect = shown(Pattern.compile(Pattern.quote(words)))?.visibleBounds ?: throw AssertionError("\"$words\" is not in the card's room")

    private fun coverBox(words: String): Rect = device.findObjects(By.text(words)).firstOrNull()?.visibleBounds ?: Rect()

    private fun pinchOut() {
        // The cover's page fills the screen under its head, which the card's own body does not.
        val page = device.findObjects(By.clazz("android.webkit.WebView")).firstOrNull { it.visibleBounds.height() > device.displayHeight / 2 }
            ?: throw AssertionError("The cover's page is not on the screen")
        page.pinchOpen(0.6f)
    }

    private companion object {
        const val SCROLL = 240
        const val FIT = "Fit"
    }
}
