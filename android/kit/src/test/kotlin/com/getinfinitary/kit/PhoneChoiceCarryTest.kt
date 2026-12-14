package com.getinfinitary.kit

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/**
 * INF-5608's approved plan, piece 2: against a computer without the change, the choices and the note's button wait while
 * a photo or note waits, with the Mac's words, so nothing is lost; with it they carry them and name what goes. The
 * iPhone's `PhoneChoiceCarryTests`, on the same readings.
 */
class PhoneChoiceCarryTest {
    @Before fun words() = EnglishWords.use()

    @Test fun aComputerWithoutTheChangeHoldsTheButtonsWhilePhotosOrNotesWait() {
        assertEquals(PhoneChoiceCarry.Holds(notesFirst = false), PhoneChoiceCarry.reading(photos = 1, notes = 0, homeTakes = false))
        // A note waiting says to send the notes first, as the Mac's footer does, photos or not.
        assertEquals(PhoneChoiceCarry.Holds(notesFirst = true), PhoneChoiceCarry.reading(photos = 0, notes = 2, homeTakes = false))
        assertEquals(PhoneChoiceCarry.Holds(notesFirst = true), PhoneChoiceCarry.reading(photos = 2, notes = 1, homeTakes = false))
    }

    @Test fun aComputerWithTheChangeCarriesThemAndNamesWhatGoes() {
        val carry = PhoneChoiceCarry.reading(photos = 1, notes = 1, homeTakes = true)
        assertFalse(carry.holds)
        val line = (carry as PhoneChoiceCarry.Carries).line
        assertTrue(line, line.contains(PhoneMessages.`cardCarriedPictures`(1)))
        assertTrue(line, line.contains(PhoneMessages.`cardCarriedNotes`(1)))
    }

    @Test fun wordsAloneOrAnEmptyFieldChangeNothing() {
        assertEquals(PhoneChoiceCarry.Nothing, PhoneChoiceCarry.reading(photos = 0, notes = 0, homeTakes = false))
        assertEquals(PhoneChoiceCarry.Nothing, PhoneChoiceCarry.reading(photos = 0, notes = 0, homeTakes = true))
    }
}
