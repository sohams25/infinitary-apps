package com.getinfinitary.kit

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Join by its address's list (`docs/ios.md`, "Joining by its address"): the sweep looks only on the phone's own private network, a gentle 254 at most, and says where to try, never who to trust. */
class PhoneSshNearbyTest {
    private fun address(a: Int, b: Int, c: Int, d: Int) = a shl 24 or (b shl 16) or (c shl 8) or d

    @Test
    fun aPrivateNetworkOfTwentyFourBitsSweepsTheOtherTwoHundredFiftyThree() {
        val targets = PhoneSshNearby.sweepTargets(address(192, 168, 1, 20), 24)
        assertEquals(253, targets.size)
        assertEquals("192.168.1.1", targets.first())
        assertEquals("192.168.1.254", targets.last())
        assertFalse("192.168.1.20" in targets)
    }

    @Test
    fun aWiderNetworkSweepsOnlyTheTwentyFourBitsAroundThePhone() {
        val targets = PhoneSshNearby.sweepTargets(address(10, 4, 7, 9), 16)
        assertEquals(253, targets.size)
        assertTrue(targets.all { it.startsWith("10.4.7.") })
    }

    @Test
    fun aNetworkThatIsNotPrivateIsNeverSwept() {
        assertTrue(PhoneSshNearby.sweepTargets(address(8, 8, 4, 4), 24).isEmpty())
        assertTrue(PhoneSshNearby.sweepTargets(address(172, 32, 0, 5), 24).isEmpty())
        assertEquals(253, PhoneSshNearby.sweepTargets(address(172, 31, 0, 5), 24).size)
    }

    @Test
    fun aNetworkWithNoRoomForAnotherComputerIsNeverSwept_norTheAddressesBesideIt() {
        assertTrue(PhoneSshNearby.sweepTargets(address(192, 168, 1, 20), 32).isEmpty())
        assertTrue(PhoneSshNearby.sweepTargets(address(192, 168, 1, 20), 31).isEmpty())
        assertEquals(listOf("192.168.1.17", "192.168.1.18", "192.168.1.19", "192.168.1.21", "192.168.1.22"), PhoneSshNearby.sweepTargets(address(192, 168, 1, 20), 29))
    }

    @Test
    fun aSweptAddressTheAnnouncementAlreadyNamedIsListedOnce() {
        val announced = listOf(PhoneSshComputer("Studio", "192.168.1.9", 22))
        val answered = listOf(PhoneSshComputer("192.168.1.9", "192.168.1.9", 22, swept = true), PhoneSshComputer("192.168.1.30", "192.168.1.30", 22, swept = true))
        assertEquals(listOf("192.168.1.9:22", "192.168.1.30:22"), PhoneSshNearby.merged(announced, answered).map { it.id })
        assertEquals("Studio", PhoneSshNearby.merged(announced, answered).first().name)
    }

    @Test
    fun onlyASignInBannerCountsAsAnAnswer() {
        assertTrue(PhoneSshNearby.isBanner("SSH-2.0-OpenSSH_9.6\r\n".toByteArray(), 21))
        assertFalse(PhoneSshNearby.isBanner("HTTP/1.1 400".toByteArray(), 12))
        assertFalse(PhoneSshNearby.isBanner(ByteArray(0), -1))
    }
}
