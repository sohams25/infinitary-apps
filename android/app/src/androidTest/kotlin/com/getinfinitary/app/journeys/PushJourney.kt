package com.getinfinitary.app.journeys

import android.app.NotificationManager
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onNodeWithTag
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.By
import androidx.test.uiautomator.Until
import org.junit.Assert.assertNotNull
import org.junit.Test
import org.junit.runner.RunWith
import kotlin.math.abs

/**
 * The push part (docs/android.md, "Card notifications"; the iPhone's `testCardPushes`). Intent: with the app in the
 * background, a card the computer raises reaches the phone as a notification in the computer's own words, through the
 * app's own connection kept by its foreground service, and a tap opens that card. Data: the test home's real cards and
 * its Notifications switch as it starts, on; no relay and no Google service is involved. Completion: the standing
 * notification names the computer while the app is away; the card's notification arrives with the card's kind as its
 * title and the card's name as its text; its tap brings the app back with that card shown in the middle of the row.
 */
@RunWith(AndroidJUnit4::class)
class PushJourney : JoinedJourney() {
    @Test
    fun testCardPushes() {
        joinByLink(JourneyHome.link())
        device.pressHome()
        device.openNotification()
        assertNotNull("The standing notification names the computer while the app is away",
            device.wait(Until.findObject(By.text(FIRST_HOME)), WAIT_MS))

        JourneyHome.call("review-finding")
        val notice = device.wait(Until.findObject(By.text(REVIEW_CARD)), WAIT_MS)
        assertNotNull("The card's notification arrives with the app in the background", notice)
        assertNotNull("Its title is the card's kind, as the computer's own notification says",
            device.findObject(By.text("Decision")))
        notice.click()

        waitFor("the tapped card on the phone") { exists(hasTestTag("card-title") and hasText(REVIEW_CARD)) }
        waitFor("the tapped card shown in the middle of the row") { centered("card-$REVIEW_CARD_ID") }
        val manager = InstrumentationRegistry.getInstrumentation().targetContext.getSystemService(NotificationManager::class.java)
        waitFor("the tapped notification to go") { manager.activeNotifications.none { it.tag?.endsWith("/$REVIEW_CARD_ID") == true } }
    }

    /** Whether the card with this tag sits in the middle of the row, as the card shown does between its neighbours' edges. */
    private fun centered(tag: String): Boolean {
        val card = runCatching { compose.onNodeWithTag(tag, useUnmergedTree = true).fetchSemanticsNode().boundsInRoot }.getOrNull() ?: return false
        val row = compose.onNodeWithTag("card-row", useUnmergedTree = true).fetchSemanticsNode().boundsInRoot
        return abs(card.center.x - row.center.x) < row.width / 10
    }

    private companion object {
        /** The card the home's `review-finding` control raises (tests/helpers/phoneHome.ts). */
        const val REVIEW_CARD = "Review the phone connection finding"
        const val REVIEW_CARD_ID = "phone-review-finding"
    }
}
