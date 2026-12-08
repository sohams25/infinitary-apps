package com.getinfinitary.android.net

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.io.File

/**
 * The approved plan's "contract parsing against the repository's own docs/contract.json": the version this phone's
 * hello speaks, the oldest home it may change things on, and the welcome and push fields its catch-up reads are the
 * published contract's, so a contract change the phone has not followed fails here rather than on a person's phone.
 */
@RunWith(RobolectricTestRunner::class)
class ContractTest {
    // Gradle runs the app's tests from android/app; the contract sits at the repository's root.
    private val contract = JSONObject(File("../../docs/contract.json").readText())

    /** The object schema in the home's frames whose `t` is [kind]. */
    private fun homeFrame(kind: String): JSONObject {
        fun find(node: Any?): JSONObject? = when (node) {
            is JSONObject -> if (node.optJSONObject("properties")?.optJSONObject("t")?.optString("const") == kind) node
                else node.keys().asSequence().firstNotNullOfOrNull { find(node.get(it)) }
            is JSONArray -> (0 until node.length()).firstNotNullOfOrNull { find(node.get(it)) }
            else -> null
        }
        return find(contract.getJSONObject("connection").getJSONObject("homeFrame")) ?: error("no $kind frame in the contract")
    }

    private fun JSONArray.strings() = (0 until length()).map { getString(it) }.toSet()

    @Test
    fun theHelloSpeaksThePublishedVersionAndViewFloor() {
        assertEquals(contract.getString("protocolVersion"), Session.PROTOCOL_VERSION)
        assertEquals(contract.getJSONObject("versionRule").getInt("viewFloor"), Session.VIEW_FLOOR)
    }

    @Test
    fun everyWelcomeCarriesTheNumberingThePhoneCatchesUpBy() {
        val welcome = homeFrame("welcome")
        assertTrue(welcome.getJSONArray("required").strings().containsAll(setOf("epoch", "seq", "catchUp", "access")))
        assertEquals(setOf("replay", "reload"), welcome.getJSONObject("properties").getJSONObject("catchUp").getJSONArray("enum").strings())
    }

    @Test
    fun everyNumberedPushCarriesItsNumber() {
        assertTrue(homeFrame("push").getJSONArray("required").strings().containsAll(setOf("channel", "seq")))
    }

    @Test
    fun thePhonesConnectionIsThePublishedOne() {
        val connection = contract.getJSONObject("connection")
        assertEquals(PinnedTransport.CONNECTION_PATH, connection.getString("path"))
        assertEquals(FrameParts.MAX_FRAME_BYTES, connection.getInt("maxFrameBytes"))
        assertEquals(connection.getJSONObject("close").getInt("unpaired"), Session.UNPAIRED_CLOSE)
    }
}
