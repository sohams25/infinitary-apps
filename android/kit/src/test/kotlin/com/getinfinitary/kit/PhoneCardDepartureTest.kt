package com.getinfinitary.kit

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * INF-3155, the captain: "when all the cards are already read, dismissing the current card should reveal the next one, not
 * going back to the first. this should behave consistently on both desktop and ios". These replay the Mac's own choice for
 * each stack (`departureIndex` with `neighboursOf`), which scripts/generate-phone-scene.ts records, so the phone brings up
 * the card the Mac does. The iPhone's `PhoneCardDepartureTests`, on the same recording.
 */
class PhoneCardDepartureTest {
    @Test fun picksTheCardTheMacPicks() {
        val readings = iosFixture("PhoneCardDeparture.generated.json").list
        assertTrue(readings.isNotEmpty())
        for (reading in readings) {
            val unread = reading["unread"].list.mapNotNull { it.text }.toSet()
            val picked = PhoneCardDeparture.comesUp(
                reading["left"].text, reading["previous"].list.mapNotNull { it.text }, reading["ids"].list.mapNotNull { it.text }, unread::contains,
            )
            assertEquals(reading["name"].text, reading["comesUp"].text, picked)
        }
    }
}
