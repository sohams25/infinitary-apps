package com.getinfinitary.android.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import com.getinfinitary.android.R
import com.getinfinitary.android.net.Session
import org.json.JSONArray
import org.json.JSONObject

/** What a card's browser strip says: the page's site, when it names one, and who is driving or how the browser stopped. */
data class BrowserLine(val site: String?, val words: Int?)

/**
 * The iPhone's `PhoneBrowserStrip.read`, from the task's record (`inf:tasks:detail`): null for an attachment that is not a
 * task's browser, which keeps its button and says nothing. A browser that restarted or was replaced is no longer the card's
 * (the Mac's `attachmentStanding`); otherwise who holds it, else the crewmate while its turn runs, else nobody (`browserDriverOf`).
 */
fun browserLineOf(attachment: JSONObject, detail: JSONObject): BrowserLine? {
    if (attachment.optString("kind") != "browser" || attachment.str("taskId") == null) return null
    val fact = detail.optJSONObject("browser")
    if (fact == null || fact.opt("session")?.toString() != attachment.opt("session")?.toString() ||
        fact.opt("generation")?.toString() != attachment.opt("generation")?.toString()
    ) return BrowserLine(null, R.string.taskBrowserStaleAttachment)
    val site = fact.str("site")
    // The Mac's `stopLineWords`: a browser that stopped as Infinitary quit says so, whatever stopped it.
    if (fact.str("state") == "stopped") return BrowserLine(site, if (fact.optBoolean("quit")) R.string.taskBrowserStoppedQuit else STOP_WORDS[fact.str("stopped")])
    val posture = detail.optJSONObject("workPosture")
    val driver = fact.str("control") ?: when {
        posture != null -> if (posture.str("state") == "active" && posture.str("reason") == "turn") "crewmate" else "nobody"
        detail.str("activity") == "running" || detail.str("activity") == "starting" -> "crewmate"
        else -> "nobody"
    }
    return BrowserLine(site, DRIVER_WORDS[driver])
}

/**
 * When the strip reads the task's record again (the iPhone's `PhoneRecord.browserLineRead`): the crewmate's turn moves the
 * board row's `activity`, and the captain's take and return of the page move its `updatedAt`, so a card asking for help
 * follows who holds the page while it stays up.
 */
fun browserLineRead(task: JSONObject?): String = "${task?.str("activity") ?: ""}|${task?.opt("updatedAt")?.takeIf { it != JSONObject.NULL } ?: ""}"

/** The Mac's `DRIVER_WORDS` (src/shared/taskFacts.ts), by the driver the computer names. */
private val DRIVER_WORDS = mapOf(
    "crewmate" to R.string.taskBrowserDriverCrewmate, "nobody" to R.string.taskBrowserDriverNobody,
    "waiting" to R.string.taskBrowserDriverWaiting, "taking" to R.string.taskBrowserDriverTaking,
    "captain" to R.string.taskBrowserDriverCaptain,
)

/** The Mac's stop line words (`stopLineWords`, src/shared/taskBrowser.ts), by why the browser stopped. */
private val STOP_WORDS = mapOf(
    "captain" to R.string.taskBrowserStoppedCaptain, "crewmate" to R.string.taskBrowserStoppedCrewmate,
    "idle" to R.string.taskBrowserStoppedIdle, "gone" to R.string.taskBrowserStoppedGone,
    "task-closed" to R.string.taskBrowserStoppedTaskClosed,
)

/**
 * A card's live attachment, under its body as the iPhone draws it: Browser, the page's site and who is driving, and the
 * author's label as a button. The browser itself stays on the computer, so the press says to open it there. A card that
 * asks the captain to take the page over (`handoff`) has no button: its own choice is the one way in.
 */
@Composable
fun BrowserStrip(session: Session, attachment: JSONObject, onOpen: () -> Unit) {
    val palette = LocalPalette.current
    var line by remember(attachment.toString()) { mutableStateOf<BrowserLine?>(null) }
    val taskId = attachment.str("taskId")
    val read = browserLineRead(session.tasks.firstOrNull { it.optString("id") == taskId })
    LaunchedEffect(attachment.toString(), read) {
        if (attachment.optString("kind") != "browser" || taskId == null) return@LaunchedEffect
        val detail = runCatching { session.invoke("inf:tasks:detail", JSONArray().put(taskId)) as? JSONObject }.getOrNull() ?: return@LaunchedEffect
        line = browserLineOf(attachment, detail)
    }
    Row(Modifier.fillMaxWidth().padding(vertical = DesignTokens.space2).testTag("card-browser-strip"),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(DesignTokens.space3)) {
        Micro(stringResource(R.string.phoneCardBrowser), color = palette.secondary)
        val words = line?.words?.let { stringResource(it) } ?: ""
        val site = line?.site
        Text(buildAnnotatedString {
            if (site != null) {
                withStyle(SpanStyle(fontFamily = Type.data.fontFamily, fontSize = Type.data.fontSize, color = palette.text)) { append(site) }
                append(" · ")
            }
            append(words)
        // Two lines, since a phone's width beside the button cuts the driver's words off at one.
        }, style = Type.caption, color = palette.secondary, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
        if (!attachment.optBoolean("handoff")) {
            ChoiceButton(attachment.str("label") ?: stringResource(R.string.phoneCardOpenBrowser), Choice.Secondary,
                modifier = Modifier.testTag("card-browser"), onClick = onOpen)
        }
    }
}

/** A card's draft press: its words start the message box, before anything already typed there (the iPhone's `messageContext.draft`). */
fun draftInto(typed: String, draft: String): String = if (typed.isEmpty()) draft else "$draft $typed"

/** The task a card's pressed key names on the board, whose record Tasks opens. */
fun taskIdOfKey(tasks: List<JSONObject>, key: String): String? = tasks.firstOrNull { it.optString("key") == key }?.str("id")
