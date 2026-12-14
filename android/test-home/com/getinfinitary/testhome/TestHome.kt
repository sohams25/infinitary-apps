package com.getinfinitary.testhome

import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assume.assumeTrue
import java.net.Socket
import java.net.URL

/**
 * The disposable test home a journey joins (`scripts/phone-test-home.ts`), named by two instrumentation arguments:
 * `joinLink`, an `infinitary://join` link, and `control`, its control address. Both reach the phone through
 * `adb reverse`, so they name 127.0.0.1. Without them a journey is skipped, since it checks what a computer raised.
 * The app's card journeys and the Macrobenchmark journeys share this one copy (docs/android-build.md, "Test homes").
 */
object TestHome {
    private val arguments get() = InstrumentationRegistry.getArguments()
    val joinLink: String get() = arguments.getString("joinLink")!!
    private val control: String get() = arguments.getString("control")!!

    fun require() = assumeTrue("joinLink and control name the test home", arguments.getString("joinLink") != null && arguments.getString("control") != null)

    /** Sends one of the test home's controls, such as `question-card`, with its JSON body, and returns its answer. */
    fun post(name: String, body: String = "{}"): String = send("POST", name, body)

    /** Reads one of the test home's states, such as `card-state`. */
    fun get(name: String): String = send("GET", name, null)

    private val posted = mutableSetOf<String>()

    /**
     * Sends a control once per run: a control that raises fixed cards, such as `revised-scroll-card`, refuses a second
     * call because its tasks already exist, and the cards it raised stay for the next iteration.
     */
    fun postOnce(name: String) { if (posted.add(name)) post(name) }

    /**
     * One control command, spoken as HTTP over a plain socket: a journey runs in the app's process, whose network rules
     * refuse cleartext HTTP, which the app itself never sends.
     */
    private fun send(method: String, name: String, body: String?): String {
        val url = URL("${control.trimEnd('/')}/$name")
        val sent = body.orEmpty().toByteArray()
        val reply = Socket(url.host, url.port).use { socket ->
            socket.soTimeout = 180_000
            socket.getOutputStream().apply {
                write("$method ${url.path} HTTP/1.1\r\nHost: ${url.host}:${url.port}\r\nContent-Length: ${sent.size}\r\nConnection: close\r\n\r\n".toByteArray())
                write(sent)
                flush()
            }
            socket.getInputStream().readBytes()
        }
        val split = reply.indexOf(BREAK).takeIf { it >= 0 } ?: error("The test home's answer to $name had no head")
        val head = reply.copyOfRange(0, split).decodeToString()
        val raw = reply.copyOfRange(split + BREAK.size, reply.size)
        val code = head.substringBefore("\r\n").split(" ").getOrNull(1)?.toIntOrNull() ?: 0
        // A chunk's size counts bytes, so the body is taken apart before it is read as text.
        val text = (if (head.contains("transfer-encoding: chunked", ignoreCase = true)) unchunked(raw) else raw).decodeToString()
        check(code in 200..299) { "The test home answered $name with $code: $text" }
        return text
    }

    private val BREAK = "\r\n\r\n".toByteArray()

    private fun ByteArray.indexOf(part: ByteArray, from: Int = 0): Int =
        (from..size - part.size).firstOrNull { at -> part.indices.all { this[at + it] == part[it] } } ?: -1

    private fun unchunked(raw: ByteArray): ByteArray {
        val line = "\r\n".toByteArray()
        val body = java.io.ByteArrayOutputStream()
        var at = 0
        while (true) {
            val end = raw.indexOf(line, at).takeIf { it >= 0 } ?: break
            val size = raw.copyOfRange(at, end).decodeToString().substringBefore(';').trim().toIntOrNull(16) ?: break
            if (size == 0) break
            body.write(raw, end + line.size, size)
            at = end + line.size + size + line.size
        }
        return body.toByteArray()
    }
}
