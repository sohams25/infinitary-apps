package com.getinfinitary.app

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import java.io.File
import java.util.UUID
import kotlinx.coroutines.launch

/**
 * A photo from the camera for a card's reply, as the iPhone's reply field takes one: the camera app writes it to a file in
 * the app's cache, which `onPhoto` reads once and the file is deleted after, and `onDenied` hears the camera was refused.
 * The returned function starts it, asking for the camera first where the person has not allowed it.
 */
@Composable
fun rememberReplyCamera(onPhoto: suspend (Uri) -> Unit, onDenied: () -> Unit, scope: kotlinx.coroutines.CoroutineScope): () -> Unit {
    val context = LocalContext.current
    // The photo's file outlives the window, which Android may make again while the camera app is in front.
    var pending by rememberSaveable { mutableStateOf<String?>(null) }
    val taken = rememberUpdatedState(onPhoto)
    val denied = rememberUpdatedState(onDenied)
    val take = rememberLauncherForActivityResult(ActivityResultContracts.TakePicture()) { done ->
        val file = pending?.let(::File) ?: return@rememberLauncherForActivityResult
        pending = null
        if (!done) { file.delete(); return@rememberLauncherForActivityResult }
        scope.launch { try { taken.value(photoUri(context, file)) } finally { file.delete() } }
    }
    fun start() {
        // The card files' folder, which the one provider shares and the app empties at each start.
        val file = File(File(context.cacheDir, "card-files/reply-photos").apply { mkdirs() }, "${UUID.randomUUID()}.jpg")
        pending = file.path
        take.launch(photoUri(context, file))
    }
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted -> if (granted) start() else denied.value() }
    return {
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) start()
        else ask.launch(Manifest.permission.CAMERA)
    }
}

private fun photoUri(context: Context, file: File): Uri = FileProvider.getUriForFile(context, "${context.packageName}.cardfiles", file)
