package com.getinfinitary.android.net

import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/**
 * The goal's "reconnects across Wi-Fi and Tailscale": after a welcome the phone dials first the address that answered,
 * then the computer's own as the welcome offers them, keeping its earlier ones as fallbacks (docs/ios.md, "Reading and
 * returning"; `grantRoutes` in src/shared/devices.ts). The addresses are this kind of computer's: a home Wi-Fi
 * address, a Tailscale one and a local name.
 */
@RunWith(RobolectricTestRunner::class)
class RoutesTest {
    @Test
    fun theAddressThatAnsweredComesFirstThenTheOfferedThenTheKept() {
        val routes = refreshedRoutes("192.168.1.7:47623", listOf("100.78.153.3:47623", "192.168.1.7:47623"), listOf("studio.local:47623"))
        assertEquals(listOf("192.168.1.7:47623", "100.78.153.3:47623", "studio.local:47623"), routes)
    }

    @Test
    fun anAddressThePhoneCannotDialIsLeftOut() {
        assertEquals(listOf("100.78.153.3:47623"), refreshedRoutes("100.78.153.3:47623", listOf("not an address", "10.0.0.1:99999"), emptyList()))
    }

    @Test
    fun itKeepsNineAddressesAsALinkDoes() {
        val offered = (1..12).map { "192.168.1.$it:47623" }
        assertEquals(9, refreshedRoutes("100.78.153.3:47623", offered, emptyList()).size)
    }
}
