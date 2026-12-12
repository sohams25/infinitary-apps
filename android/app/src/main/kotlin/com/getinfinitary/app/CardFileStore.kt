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
 * The cache's `card-files` folder, which the app's one FileProvider shares (`card_file_paths.xml`): a card's file the
 * captain opens is handed to the system's viewer from it, and a reply's photo comes back from the camera into it. Each
 * copy waits in a folder of its own; the cache is never backed up, and each start of the app removes the whole folder.
 */
internal object CardFileStore {
    private const val FOLDER = "card-files"
    /** A left folder on its way out; one a removal never finished goes at the next start. */
    private const val GONE = "card-files-gone-"

    /** A new, empty folder of its own under `card-files/`, under `kind` when given, such as `reply-photos`. */
    fun folder(context: Context, kind: String? = null): File {
        val parent = kind?.let { File(root(context), it) } ?: root(context)
        return File(parent, UUID.randomUUID().toString()).apply { mkdirs() }
    }

    /** The address another app reads a copy by, with the read granted on the intent that carries it. */
    fun uri(context: Context, file: File): Uri = FileProvider.getUriForFile(context, "${context.packageName}.cardfiles", file)

    /**
     * Removes every copy a closed app left. The folder moves aside at once, so a copy made from here on is never caught
     * by the removal, which runs on `scope` off the main thread, since the folder may hold a gigabyte.
     */
    fun clearLeftovers(context: Context, scope: CoroutineScope) {
        val cache = context.cacheDir
        root(context).renameTo(File(cache, "$GONE${UUID.randomUUID()}"))
        scope.launch(Dispatchers.IO) { cache.listFiles { file -> file.name.startsWith(GONE) }?.forEach { it.deleteRecursively() } }
    }

    private fun root(context: Context) = File(context.cacheDir, FOLDER)
}
