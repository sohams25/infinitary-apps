package com.getinfinitary.kit

import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.serialization.json.JsonElement
import java.security.MessageDigest
import java.util.Base64

/** A file a card offers the captain (`files` on the card), as the computer's `cardFileSchema` keeps it; anything else draws no row. */
data class PhoneCardFile(val id: String, val name: String, val bytes: Long, val sha256: String) {
    companion object {
        private val DIGEST = Regex("^[0-9a-f]{64}$")

        fun of(value: JsonElement?): PhoneCardFile? {
            val id = value["id"].text?.takeIf { it.isNotEmpty() } ?: return null
            val name = value["name"].text?.takeIf { it.isNotEmpty() } ?: return null
            val size = value["bytes"].numeric?.takeIf { it >= 1 && it == Math.rint(it) } ?: return null
            val sha256 = value["sha256"].text?.takeIf { DIGEST.matches(it) } ?: return null
            return PhoneCardFile(id, name, size.toLong(), sha256)
        }

        fun list(value: JsonElement?): List<PhoneCardFile> = value.list.mapNotNull(::of)

        /**
         * The name a copy takes: its own last part, without control characters or a leading dot (`downloadsName`,
         * src/core/files/downloadsSave.ts), so a name never reaches outside its folder.
         */
        fun copyName(name: String): String {
            val last = name.replace('\\', '/').split('/').lastOrNull { it.isNotEmpty() } ?: ""
            val plain = last.filter { it.code >= 0x20 && it.code != 0x7f }
            // Leading spaces and dots go together, so ". .." can never become "..".
            return plain.dropWhile { it == '.' || it.isWhitespace() }.trim().ifEmpty { "file" }
        }
    }
}

/** Why an open stopped before the file arrived whole. */
sealed class PhoneCardFileRefusal(override val message: String) : Exception(message) {
    /** A piece or the whole file did not match the card's reference. */
    class Mismatch : PhoneCardFileRefusal(PhoneMessages.`phoneCardFileMismatch`())

    /** Larger than the most a card may carry (`CARD_FILES_PARAM`'s 1 GB, src/core/pi/cardTool.ts). */
    class TooLarge : PhoneCardFileRefusal(PhoneMessages.`phoneCardFileTooLarge`())
}

/**
 * Opening a card's file: it is read from the computer a piece of 1 MB at a time (`inf:cards:file`, the read the desktop's
 * Save makes), each piece checked against the card's reference and written to `sink`; only once the whole file's sha256
 * matches does the caller keep what was written (docs/ios.md, "Files on a card").
 */
object PhoneCardFileFetch {
    /** `CARD_FILE_PIECE_BYTES` (src/shared/cardFiles.ts): the most one answer carries. */
    const val PIECE_BYTES = 1024 * 1024
    const val LARGEST = 1024L * 1024 * 1024

    /**
     * `read` asks the computer for the piece at an offset, `write` keeps a checked piece, and `progress` hears the bytes
     * checked so far; each runs on the caller's dispatcher, so a caller writes to disk on its own.
     */
    suspend fun fetch(file: PhoneCardFile, write: suspend (ByteArray) -> Unit, read: suspend (Long) -> JsonElement, progress: (Long) -> Unit) {
        if (file.bytes > LARGEST) throw PhoneCardFileRefusal.TooLarge()
        val hash = MessageDigest.getInstance("SHA-256")
        var written = 0L
        while (written < file.bytes) {
            currentCoroutineContext().ensureActive()
            val answer = read(written)
            currentCoroutineContext().ensureActive()
            val data = answer["data"].text?.let { runCatching { Base64.getDecoder().decode(it) }.getOrNull() }
            if (answer["offset"].numeric != written.toDouble() || answer["bytes"].numeric != file.bytes.toDouble() ||
                answer["sha256"].text != file.sha256 || data == null || data.isEmpty() ||
                data.size > PIECE_BYTES || written + data.size > file.bytes
            ) throw PhoneCardFileRefusal.Mismatch()
            write(data)
            hash.update(data)
            written += data.size
            progress(written)
        }
        if (hash.digest().joinToString("") { "%02x".format(it) } != file.sha256) throw PhoneCardFileRefusal.Mismatch()
    }
}
