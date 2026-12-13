package com.getinfinitary.kit

import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonPrimitive
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.security.MessageDigest
import java.util.Base64
import kotlin.random.Random

/**
 * Opening a card's file (docs/ios.md, "Files on a card"; the iPhone's `PhoneCardFileFetch`): the pieces of a file are read
 * a megabyte at a time and each is checked against the card's reference, so a computer that answers another file, a
 * wrong size or a damaged piece never leaves a copy the captain would open.
 */
class PhoneCardFilesTest {
    @Before fun words() = EnglishWords.use()

    private val content = Random(7).nextBytes(2 * PhoneCardFileFetch.PIECE_BYTES + 17)
    private val sha = MessageDigest.getInstance("SHA-256").digest(content).joinToString("") { "%02x".format(it) }
    private val file = PhoneCardFile("f1", "chart.pdf", content.size.toLong(), sha)

    private fun piece(offset: Long, data: ByteArray = content.copyOfRange(offset.toInt(), minOf(content.size, offset.toInt() + PhoneCardFileFetch.PIECE_BYTES)),
                      reference: PhoneCardFile = file): JsonElement = PhoneJson.obj(
        "offset" to JsonPrimitive(offset), "bytes" to JsonPrimitive(reference.bytes), "sha256" to JsonPrimitive(reference.sha256),
        "data" to JsonPrimitive(Base64.getEncoder().encodeToString(data)),
    )

    @Test fun aFileComesInPiecesAndLandsWholeOnceItsHashMatches() = runTest {
        val sink = ByteArrayOutputStream()
        val heard = mutableListOf<Long>()
        PhoneCardFileFetch.fetch(file, { sink.write(it) }, { piece(it) }, { heard += it })
        assertArrayEquals(content, sink.toByteArray())
        assertEquals(listOf(1L shl 20, 2L shl 20, file.bytes), heard)
    }

    @Test fun aPieceThatIsNotTheFileTheCardNamesIsRefused() = runTest {
        val other = file.copy(sha256 = "0".repeat(64))
        for (answer in listOf<(Long) -> JsonElement>(
            { piece(it, reference = other) },
            { piece(it + 1) },
            { piece(it, data = ByteArray(0)) },
            { piece(it, data = ByteArray(PhoneCardFileFetch.PIECE_BYTES + 1)) },
        )) {
            try {
                PhoneCardFileFetch.fetch(file, { _: ByteArray -> }, { answer(it) }, {})
                fail("A piece that does not match the card's reference was taken")
            } catch (_: PhoneCardFileRefusal.Mismatch) {}
        }
    }

    @Test fun aFileWhoseBytesAreNotTheCardsHashIsRefusedAtTheEnd() = runTest {
        val damaged = content.copyOf().also { it[5] = (it[5] + 1).toByte() }
        try {
            PhoneCardFileFetch.fetch(file, { _: ByteArray -> }, { offset ->
                piece(offset, data = damaged.copyOfRange(offset.toInt(), minOf(damaged.size, offset.toInt() + PhoneCardFileFetch.PIECE_BYTES)))
            }, {})
            fail("A file that does not match its hash was kept")
        } catch (_: PhoneCardFileRefusal.Mismatch) {}
    }

    @Test fun aFileLargerThanACardMayCarryIsRefusedBeforeAnythingIsRead() = runTest {
        var asked = false
        try {
            PhoneCardFileFetch.fetch(file.copy(bytes = PhoneCardFileFetch.LARGEST + 1), { _: ByteArray -> }, { asked = true; piece(it) }, {})
            fail("A file past 1 GB was read")
        } catch (_: PhoneCardFileRefusal.TooLarge) {}
        assertTrue(!asked)
    }

    @Test fun onlyAReferenceTheComputerWouldKeepDrawsARow() {
        fun reference(vararg changes: Pair<String, JsonElement>) = PhoneJson.obj(
            "id" to JsonPrimitive("f1"), "name" to JsonPrimitive("chart.pdf"), "bytes" to JsonPrimitive(48_000), "sha256" to JsonPrimitive(sha),
            *changes,
        )
        assertEquals(PhoneCardFile("f1", "chart.pdf", 48_000, sha), PhoneCardFile.of(reference()))
        assertNull(PhoneCardFile.of(reference("bytes" to JsonPrimitive(0))))
        assertNull(PhoneCardFile.of(reference("bytes" to JsonPrimitive(1.5))))
        assertNull(PhoneCardFile.of(reference("sha256" to JsonPrimitive(sha.uppercase()))))
        assertNull(PhoneCardFile.of(reference("name" to JsonPrimitive(""))))
    }

    @Test fun aCopyKeepsOnlyTheLastPartOfItsNameWithoutControlsOrLeadingDots() {
        assertEquals("passwd", PhoneCardFile.copyName("../../etc/passwd"))
        assertEquals("notes.txt", PhoneCardFile.copyName("C:\\Users\\me\\notes.txt"))
        assertEquals("hidden", PhoneCardFile.copyName(". ..hidden"))
        assertEquals("ab", PhoneCardFile.copyName("a\u0000b"))
        assertEquals("file", PhoneCardFile.copyName("../.."))
    }
}
