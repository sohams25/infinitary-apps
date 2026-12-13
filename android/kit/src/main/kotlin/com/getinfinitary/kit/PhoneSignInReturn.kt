package com.getinfinitary.kit

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.serialization.json.JsonElement
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket

/** A sign-in page the computer opens for its views (`inf:app:sign-in-page`): the page, the return's id and the port the page sends the browser back to. */
data class PhoneSignInPage(val url: String, val id: String, val port: Int) {
    companion object {
        fun of(payload: JsonElement?): PhoneSignInPage? {
            val url = payload["url"].text?.takeIf { it.startsWith("https://") || it.startsWith("http://") } ?: return null
            val id = payload["id"].text?.takeIf { it.isNotEmpty() } ?: return null
            val port = payload["port"].whole?.takeIf { it in 1..65535 } ?: return null
            return PhoneSignInPage(url, id, port)
        }
    }
}

/** What the waiting sign-in answered the browser: its status and its page. */
data class PhoneSignInAnswer(val status: Int, val page: String)

/**
 * Listens on this device's own loopback address, at the port the sign-in's page sends the browser back to, and passes
 * what the browser asked to the computer, answering the browser with the page the computer said. Only GET is passed on,
 * and only while the sign-in waits; the computer hands it once to its own waiting sign-in (the iPhone's
 * `PhoneSignInReturnListener`).
 */
class PhoneSignInReturnListener private constructor(
    private val server: ServerSocket,
    private val handBack: suspend (String) -> PhoneSignInAnswer,
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val accepting: Job = scope.launch {
        while (!server.isClosed) {
            val client = try { server.accept() } catch (_: IOException) { break }
            launch { client.use { serve(it) } }
        }
    }

    private suspend fun serve(socket: Socket) {
        socket.soTimeout = READ_TIMEOUT_MS
        val line = readHead(socket)?.lineSequence()?.firstOrNull() ?: return
        val parts = line.split(" ")
        val answer = if (parts.size == 3 && parts[0] == "GET" && parts[1].startsWith("/")) handBack(parts[1]) else PhoneSignInAnswer(405, "")
        val body = answer.page.toByteArray()
        val reason = when (answer.status) { 200 -> "OK"; 405 -> "Method Not Allowed"; else -> "Not OK" }
        socket.getOutputStream().apply {
            write("HTTP/1.1 ${answer.status} $reason\r\ncontent-type: text/html; charset=utf-8\r\ncontent-length: ${body.size}\r\nconnection: close\r\n\r\n".toByteArray())
            write(body); flush()
        }
    }

    /** Reads the request's head, at most 16 KB; its body, if any, is never read. */
    private fun readHead(socket: Socket): String? {
        val bytes = ByteArrayOutputStream()
        val buffer = ByteArray(1024)
        while (bytes.size() < HEAD_LIMIT) {
            val read = try { socket.getInputStream().read(buffer) } catch (_: IOException) { return null }
            if (read < 0) return null
            bytes.write(buffer, 0, read)
            val text = bytes.toString(Charsets.ISO_8859_1)
            text.indexOf("\r\n\r\n").takeIf { it >= 0 }?.let { return text.substring(0, it) }
        }
        return null
    }

    fun stop() {
        runCatching { server.close() }
        accepting.cancel()
        scope.cancel()
    }

    companion object {
        private const val HEAD_LIMIT = 16 * 1024
        private const val READ_TIMEOUT_MS = 10_000

        /** Listens on `port`, or answers null when this device cannot: the port is taken, or the system refused. */
        fun start(port: Int, host: String = "127.0.0.1", handBack: suspend (String) -> PhoneSignInAnswer): PhoneSignInReturnListener? =
            runCatching { PhoneSignInReturnListener(ServerSocket(port, 8, InetAddress.getByName(host)), handBack) }.getOrNull()
    }
}
