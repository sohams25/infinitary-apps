package com.getinfinitary.app

import android.content.Context
import android.net.Uri
import androidx.core.content.FileProvider
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import java.io.File
import java.util.UUID

/**
 * The cache's `card-files` folder, which the app's one FileProvider shares (`card_file_paths.xml`): a reply's photo comes
 * back from the camera into it. Each copy waits in a folder of its own, under a kind such as `reply-photos`; the cache
 * is never backed up, and each start of the app removes what has waited longer than a day.
 */
internal object CardFileStore {
    private const val FOLDER = "card-files"
    private const val KEEP_MS = 24L * 60 * 60 * 1000

    /** A new, empty folder of its own under `card-files/`, under `kind` when given, such as `reply-photos`. */
    fun folder(context: Context, kind: String? = null): File {
        val parent = kind?.let { File(root(context), it) } ?: root(context)
        return File(parent, UUID.randomUUID().toString()).apply { mkdirs() }
    }

    /** The address another app reads a copy by, with the read granted on the intent that carries it. */
    fun uri(context: Context, file: File): Uri = FileProvider.getUriForFile(context, "${context.packageName}.cardfiles", file)

    /**
     * Removes what a closed app left more than a day ago, off the main thread on `scope`. A copy newer than that stays,
     * since Android may start the app again while the camera is open and the photo it takes is read then
     * (`rememberReplyCamera`).
     */
    fun clearLeftovers(context: Context, scope: CoroutineScope) {
        val cutoff = System.currentTimeMillis() - KEEP_MS
        scope.launch(Dispatchers.IO) { sweep(root(context), cutoff) }
    }

    /** Removes files and then folders last changed before `cutoff`; a folder's time is read before its files go, which changes it. */
    private fun sweep(dir: File, cutoff: Long) {
        dir.listFiles()?.forEach { entry ->
            val old = entry.lastModified() < cutoff
            if (entry.isDirectory) {
                sweep(entry, cutoff)
                if (old && entry.list().isNullOrEmpty()) entry.delete()
            } else if (old) {
                entry.delete()
            }
        }
    }

    private fun root(context: Context) = File(context.cacheDir, FOLDER)
}
