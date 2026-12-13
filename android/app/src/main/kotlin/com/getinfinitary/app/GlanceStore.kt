package com.getinfinitary.app

import android.content.Context
import com.getinfinitary.kit.PhoneGlance
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import java.io.File
import java.io.IOException

/**
 * The Home Screen widget's record: what the app writes and the widget draws (docs/android.md, "The Home Screen widget").
 * It holds card titles, so it lives in the app's no-backup folder, which neither Android's backup nor a move to a new
 * phone carries along.
 */
class GlanceStore(context: Context) {
    private val file = File(context.noBackupFilesDir, "glance.json")

    /** The record, or null when none was written or the one kept is damaged or of another shape. */
    fun read(): PhoneGlance? = runCatching { PhoneGlance.decode(file.readText()) }.getOrNull()

    /** The record now and again after each write, which the widget's composition collects so it draws every change. */
    fun records(): Flow<PhoneGlance?> = writes.map { read() }.flowOn(Dispatchers.IO)

    fun write(glance: PhoneGlance) {
        val next = File(file.parentFile, "glance.json.new")
        next.writeText(glance.encode())
        // A rename replaces the record whole, so the widget never reads half of one.
        if (!next.renameTo(file)) throw IOException("The widget's record could not be saved")
        writes.update { it + 1 }
    }

    private companion object {
        /** Counts the writes of this process, the only one that writes the record. */
        val writes = MutableStateFlow(0)
    }
}
