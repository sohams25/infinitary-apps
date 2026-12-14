package com.getinfinitary.kit

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * INF-7045's plan, part 2: the phone links a thread reply's addresses exactly where the computer does. Each reading is a
 * reply and the computer's own split of it (`splitCardBodyUrls`, recorded by scripts/generate-phone-scene.ts); the
 * iPhone's `PhoneLinkedWordsTests` replays the same file.
 */
class PhoneLinkedWordsTest {
    @Test fun splitsEachReplyAsTheComputerDoes() {
        val readings = iosFixture("PhoneLinkedWords.generated.json").list
        assertTrue(readings.isNotEmpty())
        for (reading in readings) {
            val expected = reading["parts"].list.map {
                if (it["type"].text == "url") PhoneLinkedWords.Part.Address(it["value"].text!!) else PhoneLinkedWords.Part.Text(it["value"].text!!)
            }
            assertEquals(reading["text"].text, expected, PhoneLinkedWords.parts(reading["text"].text!!))
        }
    }

    @Test fun anAddressTheOpenerRefusesStaysWords() {
        val over = "https://example.com/" + "a".repeat(PhoneAddressRule.openMax)
        assertFalse(PhoneLinkedWords.opens(over))
        assertEquals(listOf(PhoneLinkedWords.Part.Text("see $over")), PhoneLinkedWords.parts("see $over"))
        assertFalse(PhoneLinkedWords.opens("http://example.com/"))
    }
}
