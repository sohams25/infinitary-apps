package com.getinfinitary.app.journeys

import android.graphics.Rect
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.uiautomator.By
import com.getinfinitary.testhome.TestHome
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
        TestHome.post("map-card")
        // The map is a drawing: the page names it as a whole by its description, and the words inside it are not in the tree.
        val part = MAP
        waitFor("the map card") { exists(hasTestTag("card-title")) }
        waitInView(part, "the map's first box")
        val before = box(part)

        // A drag on the map scrolls the card, which leaves the map's size alone.
        val room = before.centerX()
        device.swipe(room, before.centerY(), room, before.centerY() - SCROLL, SWIPE_STEPS)
        compose.waitForIdle()
        assertTrue("A drag on the map opens nothing", !exists(hasTestTag("card-diagram-cover")))
        // The drag's fling carries on after the finger lifts, and a tap on a moving card only stops it.
        var resting: Rect? = null
        waitFor("the map to rest") { val now = box(part); (now == resting).also { resting = now } }
        val scrolled = box(part)
        assertTrue("A drag on the map scrolls the card: it was at ${before.top} and is at ${scrolled.top}", scrolled.top < before.top - SCROLL / 2)
        assertEquals("A drag leaves the map's size alone", before.width(), scrolled.width())

        // A tap on the map opens the cover, fitted.
        // The map's page may take the first touch to wake its drawing, so a tap that opened nothing is made again.
        repeat(3) {
            if (exists(hasTestTag("card-diagram-cover"))) return@repeat
            device.click(scrolled.centerX(), scrolled.centerY())
            try { compose.waitUntil(4_000) { exists(hasTestTag("card-diagram-cover")) } } catch (_: androidx.compose.ui.test.ComposeTimeoutException) {}
        }
        waitFor("the diagram cover") { exists(hasTestTag("card-diagram-cover")) }
        // The cover fades its map in, so the fitted size is the one two reads in a row agree on.
        var fitted = 0
        waitFor("the cover to draw the map at rest") { val now = drawnHeight(); (now > 0 && now == fitted).also { fitted = now } }

        // A pinch enlarges the map and Fit draws it as it opened.
        pinchOut()
        waitFor("a pinch to enlarge the map") { drawnHeight() > fitted * 13 / 10 }
        device.findObject(By.text(FIT)).click()
        waitFor("Fit to draw the map as it opened") { kotlin.math.abs(drawnHeight() - fitted) <= 3 }

        compose.onNodeWithTag("viewer-done").performClick()
        waitFor("Done to close the cover") { !exists(hasTestTag("card-diagram-cover")) }
        assertTrue("The card shows its map again", inView(part))
    }

    private fun box(words: String): Rect = shown(Pattern.compile(Pattern.quote(words)))?.visibleBounds ?: throw AssertionError("\"$words\" is not in the card's room")

    /**
     * How tall the map draws in the cover, read from the screen: the map is a drawing, so no node says its size, and its
     * frame stays the whole page. The page's pale background is the page's top-left pixel; the rows between the head and
     * the cover's controls that differ from it are the map.
     */
    private fun drawnHeight(): Int {
        val screen = instrumentation.uiAutomation.takeScreenshot() ?: return 0
        val from = device.displayHeight / 8
        val to = device.displayHeight * 9 / 10
        val row = IntArray(screen.width)
        val background = screen.getPixel(4, from)
        var first = -1
        var last = -1
        for (y in from until to) {
            screen.getPixels(row, 0, screen.width, 0, y, screen.width, 1)
            if (row.any { differs(it, background) }) { if (first < 0) first = y; last = y }
        }
        return if (first < 0) 0 else last - first
    }

    private fun differs(pixel: Int, background: Int): Boolean =
        listOf(16, 8, 0).any { shift -> kotlin.math.abs((pixel shr shift and 0xFF) - (background shr shift and 0xFF)) > 24 }

    private fun pinchOut() {
        // The cover's page fills the screen under its head, which the card's own body does not.
        val page = device.findObjects(By.clazz("android.webkit.WebView")).firstOrNull { it.visibleBounds.height() > device.displayHeight / 2 }
            ?: throw AssertionError("The cover's page is not on the screen")
        page.pinchOpen(0.6f)
    }

    private companion object {
        const val SCROLL = 240
        const val FIT = "Fit"
        const val MAP = "The project's map: parts, their links and state machines"
    }
}
