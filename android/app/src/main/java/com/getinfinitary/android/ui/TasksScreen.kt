package com.getinfinitary.android.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.getinfinitary.android.R
import com.getinfinitary.android.net.PhoneCardRequest
import com.getinfinitary.android.net.PhoneError
import com.getinfinitary.android.net.PhoneRequest
import com.getinfinitary.android.net.Session
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject

/** The request and arguments each task control sends, as the computer's `inf:task:*` channels read them. */
object TaskCalls {
    /** `inf:task:run`: a move on the task's record; Drop task also sends the effects the captain reviewed. */
    fun run(id: String, op: String, review: JSONObject? = null) =
        PhoneRequest.Run to JSONArray().put(id).put(op).apply { if (review != null) put(review) }
    fun start(id: String) = run(id, "start-task")
    fun stop(id: String) = PhoneRequest.Interrupt to JSONArray().put(id)
    fun steer(id: String, words: String) = PhoneRequest.Steer to JSONArray().put(id).put(words)
    /** `inf:task:pin`: Pin, or Unpin with false, at once (the Mac's board menu). */
    fun pin(id: String, on: Boolean) = PhoneRequest.Pin to JSONArray().put(id).put(on)
    /** A card put aside comes back on Home and every Mac (`inf:cards:minimize` with false). */
    fun bringBack(cardId: String) = PhoneCardRequest.Minimize to JSONArray().put(cardId).put(false)
}
