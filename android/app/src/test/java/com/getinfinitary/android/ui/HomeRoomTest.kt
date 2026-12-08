package com.getinfinitary.android.ui

import androidx.compose.ui.unit.dp
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * How much of Home the last turn takes is read from Home's own height, so a keyboard that comes up counts as a shorter
 * phone, for a bug where the screen's full height was read and the keyboard was missed. The heights are Home's as a
 * 1080 x 2400 Pixel emulator at 420 dpi measured them on the sample computer.
 */
class HomeRoomTest {
    @Test
    fun anUprightPhoneShowsBothRounds() {
        assertEquals(HomeRoom.Roomy, HomeRoom.of(666.dp))
    }

    @Test
    fun theSamePhoneWithItsKeyboardUpKeepsOnlyTheNewestRound() {
        assertEquals(HomeRoom.Short, HomeRoom.of(432.dp))
    }

    @Test
    fun aPhoneOnItsSideShowsNoRound() {
        assertEquals(HomeRoom.Cramped, HomeRoom.of(184.dp))
    }
}
