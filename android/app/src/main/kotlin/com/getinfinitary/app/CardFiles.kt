package com.getinfinitary.app

import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.webkit.MimeTypeMap
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import com.getinfinitary.kit.PhoneCardFile
import com.getinfinitary.kit.PhoneCardFileFetch
import com.getinfinitary.kit.PhoneCardFileRefusal
import com.getinfinitary.kit.PhoneCardRequest
import com.getinfinitary.kit.PhoneError
import com.getinfinitary.kit.PhoneLogSize
import com.getinfinitary.kit.PhoneMessages
import com.getinfinitary.kit.PhoneSession
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonPrimitive
import java.io.File

/**
 * A card's files for the captain on the phone (docs/android.md, "Files on a card"): the desktop's rows with Open in place of
 * Save, folding at five files into three rows and a counting row, with no Save all. Open reads the file from the computer
 * with a progress bar and Cancel, then hands it to the system's viewer, whose Share passes it on.
 */
@Composable
internal fun CardFiles(cardId: String, files: List<PhoneCardFile>, session: PhoneSession) {
    // A revision's list is a new list: it folds again from its own count, as on the desktop.
    key(files.map { it.id }) { FileList(cardId, files, session) }
}

/** The desktop's FOLD_AT and SHOWN_FOLDED (`CardFiles.tsx`): never taller than four rows folded. */
private const val FOLD_AT = 4
private const val SHOWN_FOLDED = 3

@Composable
private fun FileList(cardId: String, files: List<PhoneCardFile>, session: PhoneSession) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val opening = remember { FileOpening(context.applicationContext, scope, session) }
    DisposableEffect(opening) { onDispose { opening.clear() } }
    var open by remember { mutableStateOf(false) }
    val folds = files.size > FOLD_AT
    // A file still opening keeps its row, and so its Cancel, when the list folds over it.
    val rows = if (folds && !open) files.filterIndexed { index, file -> index < SHOWN_FOLDED || file.id == opening.reading?.first } else files
    Column(Modifier.fillMaxWidth().padding(horizontal = PhoneTheme.space4, vertical = PhoneTheme.space2).testTag("card-files"), verticalArrangement = Arrangement.spacedBy(PhoneTheme.space2)) {
        for (file in rows) FileRow(file, opening) { opening.start(cardId, file) }
        if (folds) {
            val counted = if (open) files else files.filter { it !in rows }
            val count = if (open) PhoneMessages.`cardFilesAll`(files.size) else PhoneMessages.`cardFilesMore`(counted.size)
            val toggle = if (open) PhoneMessages.`cardFilesShowFewer`() else PhoneMessages.`cardFilesShowAll`()
            FileLine(count, PhoneLogSize.words(counted.sumOf { it.bytes }), toggle, tag = "card-files-toggle", countTag = "card-files-count") { open = !open }
        }
    }
}

@Composable
private fun FileRow(file: PhoneCardFile, opening: FileOpening, start: () -> Unit) {
    val palette = LocalPalette.current
    val received = opening.reading?.takeIf { it.first == file.id }?.second
    val failure = opening.failures[file.id]
    Column(Modifier.testTag("card-file-row"), verticalArrangement = Arrangement.spacedBy(PhoneTheme.space2)) {
        if (received != null) {
            FileLine(
                file.name, PhoneMessages.`phoneCardFileProgress`(PhoneLogSize.words(received), PhoneLogSize.words(file.bytes)),
                PhoneMessages.`phoneCommonCancel`(), tag = "card-file-cancel", countTag = "card-file-line", mono = true, onPress = opening::cancel,
            )
            LinearProgressIndicator(
                progress = { (received.toFloat() / file.bytes).coerceIn(0f, 1f) }, color = palette.accent, trackColor = palette.line,
                modifier = Modifier.fillMaxWidth().testTag("card-file-progress"),
            )
        } else {
            FileLine(
                file.name, PhoneLogSize.words(file.bytes), PhoneMessages.`cardFileOpen`(), tag = "card-file-open", countTag = "card-file-line",
                mono = true, enabled = opening.reading == null, onPress = start,
            )
        }
        // The refusal's own words, whole: a phone has no hover to show a cut line.
        failure?.let { Text(it, style = PhoneFonts.caption, color = palette.text, modifier = Modifier.testTag("card-file-failure")) }
    }
}

/** Closes the copy's stream off the main thread once `block` ends, however it ends. */
private suspend fun java.io.OutputStream.useOnIo(block: suspend () -> Unit) {
    try { block() } finally { withContext(NonCancellable + Dispatchers.IO) { close() } }
}

/** The micro label, the name or count, its size, and the row's one button. */
@Composable
private fun FileLine(
    name: String, size: String, button: String, tag: String, countTag: String, mono: Boolean = false, enabled: Boolean = true, onPress: () -> Unit,
) {
    val palette = LocalPalette.current
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(PhoneTheme.space3)) {
        Text(PhoneMessages.`cardFileLabel`().uppercase(), style = PhoneFonts.micro, color = palette.secondary, maxLines = 1)
        Text(
            name, style = if (mono) PhoneFonts.mono else PhoneFonts.caption, color = palette.text, maxLines = 1, overflow = TextOverflow.MiddleEllipsis,
            modifier = Modifier.weight(1f, fill = false).testTag(countTag),
        )
        Text("· $size", style = PhoneFonts.caption, color = palette.secondary, maxLines = 1)
        Spacer(Modifier.weight(1f))
        PhoneButton(button, enabled = enabled, tag = tag, onClick = onPress)
    }
}

/**
 * Opening one file at a time: the read goes from the computer a piece at a time into a folder of its own in the app's
 * cache, and only a file whose whole sha256 matched is handed on. A mismatch, a refusal or Cancel removes everything it
 * wrote; the copy goes when the rows that own it go, and every copy at the next start (`CardFileStore`).
 */
private class FileOpening(private val context: Context, private val scope: CoroutineScope, private val session: PhoneSession) {
    /** Removals outlive the rows that asked for them, which go as the card goes. */
    private val cleanup = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    /** The id of the file being read and the bytes checked so far. */
    var reading by mutableStateOf<Pair<String, Long>?>(null)
        private set
    var failures by mutableStateOf<Map<String, String>>(emptyMap())
        private set
    private var job: Job? = null
    private var folder: File? = null

    fun start(cardId: String, file: PhoneCardFile) {
        if (reading != null) return
        clear()
        failures = failures - file.id
        reading = file.id to 0L
        // The session lives on the main thread, so the reads go from there; only the disk's work goes to IO.
        job = scope.launch {
            var own: File? = null
            try {
                val (made, copy, sink) = withContext(Dispatchers.IO) {
                    val made = CardFileStore.folder(context)
                    val copy = File(made, PhoneCardFile.copyName(file.name))
                    Triple(made, copy, copy.outputStream())
                }
                own = made
                folder = made
                sink.useOnIo {
                    PhoneCardFileFetch.fetch(
                        file, write = { piece -> withContext(Dispatchers.IO) { sink.write(piece) } },
                        read = { offset -> session.read(PhoneCardRequest.`file`.raw, listOf(JsonPrimitive(cardId), JsonPrimitive(file.id), JsonPrimitive(offset))) },
                        progress = { reading = file.id to it },
                    )
                }
                show(copy)
            } catch (cancelled: CancellationException) {
                remove(own)
                throw cancelled
            } catch (failed: Exception) {
                remove(own)
                failures = failures + (file.id to when (failed) {
                    is PhoneError.Refused -> failed.reason
                    is PhoneCardFileRefusal -> failed.message
                    else -> PhoneMessages.`cardFileOpenFailed`()
                })
            } finally { reading = null }
        }
    }

    fun cancel() { job?.cancel() }

    /** Removes the copy a viewer may still show; the read in flight stops with it. */
    fun clear() {
        job?.cancel()
        remove(folder)
    }

    private fun remove(gone: File?) {
        if (gone == null) return
        if (folder == gone) folder = null
        cleanup.launch { gone.deleteRecursively() }
    }

    private fun show(copy: File) {
        val uri = CardFileStore.uri(context, copy)
        val type = MimeTypeMap.getSingleton().getMimeTypeFromExtension(copy.extension.lowercase()) ?: "*/*"
        val view = Intent(Intent.ACTION_VIEW).setDataAndType(uri, type).apply {
            clipData = ClipData.newRawUri(copy.name, uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        try {
            context.startActivity(Intent.createChooser(view, copy.name).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        } catch (_: ActivityNotFoundException) {
            throw PhoneError.Refused(PhoneMessages.`cardFileOpenFailed`())
        }
    }
}
