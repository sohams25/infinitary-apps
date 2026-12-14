package com.getinfinitary.app

import android.content.Context
import android.content.Intent
import android.os.Build
import android.text.format.DateFormat
import android.text.format.DateUtils
import android.view.WindowManager
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.isImeVisible
import androidx.compose.foundation.layout.offset
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.semantics.stateDescription
import com.getinfinitary.kit.PhoneCardNotes
import com.getinfinitary.kit.PhoneCardThread
import com.getinfinitary.kit.PhoneChoiceCarry
import com.getinfinitary.kit.PhoneLimits
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.getinfinitary.kit.PhoneCard
import com.getinfinitary.kit.PhoneCardDrafts
import com.getinfinitary.kit.PhoneCardPlace
import com.getinfinitary.kit.PhoneCardRequest
import com.getinfinitary.kit.PhoneCatchUp
import com.getinfinitary.kit.PhoneDraftSync
import com.getinfinitary.kit.PhoneError
import com.getinfinitary.kit.PhoneIntent
import com.getinfinitary.kit.PhoneIntentLedger
import com.getinfinitary.kit.PhoneMessages
import com.getinfinitary.kit.PhoneReach
import com.getinfinitary.kit.PhoneSession
import com.getinfinitary.kit.PhoneSwipeCardState
import com.getinfinitary.kit.PhoneSwipeDecision
import com.getinfinitary.kit.PhoneSwipeTapDirection
import com.getinfinitary.kit.flag
import com.getinfinitary.kit.get
import com.getinfinitary.kit.isNull
import com.getinfinitary.kit.list
import com.getinfinitary.kit.numeric
import com.getinfinitary.kit.text
import dev.chrisbanes.haze.HazeState
import dev.chrisbanes.haze.hazeSource
import com.getinfinitary.app.scene.CharacterReactions
import com.getinfinitary.app.scene.CrewSceneHost
import com.getinfinitary.app.scene.CrewStage
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import java.util.concurrent.atomic.AtomicReference

/** Home once a computer is joined: the workspace, in the plain look the screen tests draw. */
@Composable
fun HomeScreen(home: PhoneHome, session: PhoneSession) = PhoneWorkspace(home, session, appearance = null)

/**
 * Home's stage: the row of cards the stage's rule keeps, or the crew when it keeps none. `bodies` holds each kept body's height in pixels, which the
 * workspace reads to keep the frost only while every one fits the GPU's largest texture (`PhoneGpu`).
 */
@Composable
internal fun HomeStage(
    session: PhoneSession, stage: List<PhoneCard>, bodies: MutableMap<String, Int>, paging: CardPaging,
    swipeToDecide: Boolean, shared: SwipeReason, scene: CrewSceneHost, focus: String?, modifier: Modifier,
    openTask: ((String) -> Unit)? = null,
) {
    // A card shown that is not on the stage, such as an answered one a row or the Conversation points at, is a past card:
    // it stands alone, as it was last seen, until it is hidden or its own card comes back to the stage.
    val shown by session.shownCard.collectAsState()
    val pasts by session.pastCards.collectAsState()
    var past by remember { mutableStateOf<String?>(null) }
    val stageIds by rememberUpdatedState(stage.map { it.id })
    LaunchedEffect(shown) { past = shown?.card?.takeIf { it !in stageIds } }
    LaunchedEffect(past, stageIds) { if (past in stageIds) past = null }
    LaunchedEffect(past, pasts) { past?.let { id -> if (pasts.none { it.id == id }) runCatching { session.readPast(id) } } }
    // An empty stage is the crew's: the scene draws under the whole window and this frame lines it up (`CrewStage`).
    // While composed the stage counts the crew as seen (`CharacterReactions.shown`), so a Home kept under another tab drops it.
    val crew: @Composable (Modifier) -> Unit = { frame -> if (LocalHomeShown.current) CrewStage(session, scene, focus, frame.fillMaxWidth()) }
    val standing = pasts.firstOrNull { it.id == past }
    val standingPane = remember(past) { CardPaneState() }
    when {
        standing != null -> Box(modifier.fillMaxWidth().padding(horizontal = 16.dp), contentAlignment = Alignment.TopCenter) {
            Box(Modifier.widthIn(max = 576.dp).fillMaxSize()) { CardPage(session, standing, standingPane, shown = true, keepsBody = true, bodies, paging, openTask) { past = null } }
        }
        stage.isEmpty() -> crew(modifier)
        else -> CardRow(session, stage, bodies, paging, swipeToDecide, shared, crew, modifier, openTask)
    }
}

/** The stage's rule: cards awaiting their author leave it unless sent back, and cards put aside wait on their task's row. */
fun onStage(cards: List<PhoneCard>): List<PhoneCard> =
    cards.filter { (it.awaiting == null || it.sentBackAt != null) && !it.minimized && !it.isPast }

internal val TOP_BAR = 56.dp

/** Frosted surfaces need Android 12 and window blur on; Battery Saver and the developer option turn it off. */
@Composable
internal fun rememberFrost(): Boolean {
    val context = LocalContext.current
    if (Build.VERSION.SDK_INT < 31) return false
    val windows = context.getSystemService(WindowManager::class.java)
    var on by remember { mutableStateOf(windows.isCrossWindowBlurEnabled) }
    DisposableEffect(windows) {
        val listener = java.util.function.Consumer<Boolean> { on = it }
        windows.addCrossWindowBlurEnabledListener(context.mainExecutor, listener)
        onDispose { windows.removeCrossWindowBlurEnabledListener(listener) }
    }
    return on
}

/**
 * The line under the bar: nothing in reach, the catching-up words while what was missed is read, Reaching while the phone
 * reaches, and Out of reach with its dot and since time. A press while out of reach opens Your computer.
 */
@Composable
internal fun ReachLine(session: PhoneSession, reach: PhoneReach, onPress: () -> Unit) {
    val palette = LocalPalette.current
    val context = LocalContext.current
    val catchingUp by session.catchingUp.collectAsState()
    val heardAt by session.heardAt.collectAsState()
    val words = when (reach) {
        PhoneReach.InReach, PhoneReach.Removed -> return
        PhoneReach.CatchingUp ->
            if (catchingUp == PhoneCatchUp.Reload) PhoneMessages.`phoneReachReadingAgain`() else PhoneMessages.`phoneReachCatchingUp`()
        PhoneReach.Reaching -> PhoneMessages.`phoneReachReaching`()
        PhoneReach.Lost -> heardAt?.let {
            PhoneMessages.`phoneReachLineSince`(`reach` = PhoneMessages.`phoneReachOutOfReach`(), `time` = since(context, it))
        } ?: PhoneMessages.`phoneReachOutOfReach`()
    }
    Row(
        Modifier.fillMaxWidth().heightIn(min = 32.dp).clickable(enabled = reach == PhoneReach.Lost, onClick = onPress)
            .padding(horizontal = PhoneTheme.space4).testTag("reach-line"),
        horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(7.dp).background(if (reach == PhoneReach.Lost) palette.warning else palette.idle, CircleShape))
        Spacer(Modifier.size(PhoneTheme.space2))
        Text(words, style = PhoneFonts.micro, color = palette.secondary)
    }
}

/**
 * The sample says so on the line under the bar, on every tab, with Leave the sample beside it, so leaving is one press;
 * on a narrow window the button goes under the words.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun SampleLine(onLeave: () -> Unit) {
    val palette = LocalPalette.current
    FlowRow(
        Modifier.fillMaxWidth().padding(horizontal = PhoneTheme.space4).testTag("sample-line"),
        horizontalArrangement = Arrangement.spacedBy(PhoneTheme.space3, Alignment.CenterHorizontally),
        verticalArrangement = Arrangement.Center,
        itemVerticalAlignment = Alignment.CenterVertically,
    ) {
        Text(PhoneMessages.`phoneSampleBand`(), style = PhoneFonts.micro, color = palette.secondary, textAlign = TextAlign.Center)
        Text(
            PhoneMessages.`phoneSampleLeave`(), style = PhoneFonts.micro, color = palette.accent,
            modifier = Modifier.heightIn(min = 48.dp).clip(RoundedCornerShape(PhoneTheme.controlRadius))
                .clickable(role = Role.Button, onClick = onLeave).padding(horizontal = PhoneTheme.space2, vertical = PhoneTheme.space3)
                .wrapContentHeight(Alignment.CenterVertically).testTag("leave-sample"),
        )
    }
}

/** The last-heard time, with its day when that was not today. */
internal fun since(context: Context, at: Long): String {
    val time = DateFormat.getTimeFormat(context).format(java.util.Date(at))
    return if (DateUtils.isToday(at)) time else DateUtils.formatDateTime(context, at, DateUtils.FORMAT_SHOW_DATE or DateUtils.FORMAT_ABBREV_MONTH) + " " + time
}

/**
 * One card: the Mac's raised surface with its head, its body in a sandboxed WebView, a merge card's fact strip, its
 * choices and the card's one reply field, with the thread's latest line at the face's foot. The thread itself is on the
 * card's back (INF-1919), which the latest line or Card turns over; a reply that lands or a revision never turns the
 * card (INF-2565). A choice, a reply and putting the card aside show at the tap; a refusal takes them back with the
 * computer's words. A past card shows as it was last seen, with no way to change it, and a body that stops answering is
 * dropped for a Retry while the native choices stay.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun CardPage(
    session: PhoneSession, card: PhoneCard, pane: CardPaneState, shown: Boolean, keepsBody: Boolean, bodies: MutableMap<String, Int>, paging: CardPaging,
    openTask: ((String) -> Unit)?,
    deck: DeckBridge? = null,
    hidePast: () -> Unit = {},
) {
    val palette = LocalPalette.current
    val dark = LocalDark.current
    val colorTheme = LocalColorTheme.current
    val context = LocalContext.current
    val activity = remember(context) { context.fragmentActivity() }
    val scope = rememberCoroutineScope()
    val focusManager = LocalFocusManager.current
    val keyboard = LocalSoftwareKeyboardController.current
    val drafts: PhoneCardDrafts = session.drafts
    val words by drafts.words.collectAsState()
    val queued by drafts.notes.collectAsState()
    val threads by session.threads.collectAsState()
    val board by session.taskBoard.collectAsState()
    val firstmateBusy by session.firstmateBusy.collectAsState()
    val homeCarries by session.homeTakesChoiceAttachments.collectAsState()
    var height by remember { mutableIntStateOf(0) }
    var reading by remember { mutableStateOf<JsonElement?>(null) }
    var busy by remember { mutableStateOf(false) }
    // The choice sent, which shows a mark while its answers are read from the body and the computer answers.
    var pending by remember { mutableStateOf<String?>(null) }
    // The words a body that stopped answering leaves in its place; Retry builds it again.
    var failure by remember(card.id) { mutableStateOf<String?>(null) }
    var retries by remember(card.id) { mutableIntStateOf(0) }
    // A merge card's facts, split off its body by the page, which a second read-only view draws above the choices.
    var facts by remember(card.id, card.offerId) { mutableStateOf<String?>(null) }
    // A picture, diagram, recording or proof log the body asked to open.
    var presentation by remember { mutableStateOf<JsonElement?>(null) }
    // A part of the body, such as the map, opened live in its cover where it stood; the body it hands its place back to.
    var expansion by remember { mutableStateOf<PhoneCardPlace?>(null) }
    val drawnBody = remember { AtomicReference<CardBody?>() }
    val bodySpot = remember { BringIntoViewRequester() }
    val density = LocalDensity.current.density
    // The body's height reaches Home's frost in the same change that grows the WebView, so no frame draws a body
    // taller than the GPU's largest texture under the frost.
    val bodyDrawn: (Int) -> Unit = { bodies[card.id] = (it * density).toInt(); height = it }
    val drawsBody = keepsBody && CardBody.supported && failure == null
    DisposableEffect(card.id, drawsBody) {
        if (drawsBody) bodies[card.id] = (height * density).toInt() else bodies.remove(card.id)
        onDispose { bodies.remove(card.id) }
    }
    val bodyRead: (JsonElement) -> Unit = { reading = it }
    // The body is built once for its offer, so its presses read whether the card is at the front now.
    val front by rememberUpdatedState(shown)
    val opens: (JsonElement) -> Unit = { if (front) presentation = it }
    val expands: (PhoneCardPlace) -> Unit = { if (front) expansion = it }
    val reply = words[card.id].orEmpty()
    val notes = queued[card.id].orEmpty()
    val photos = pane.photos
    val refusal by session.changesOff.collectAsState()
    var problem by remember { mutableStateOf<String?>(null) }

    val inReach = session.reach.collectAsState().value == PhoneReach.InReach
    // Its sound clip stops when the card leaves the front, ends or goes.
    LaunchedEffect(shown, card.isPast) { if (!shown || card.isPast) CardSound.stop(card.id) }
    DisposableEffect(card.id) { onDispose { CardSound.stop(card.id) } }
    // As on the iPhone, a card shown while out of reach reads its thread and is marked seen once the computer is back;
    // it is read only once its body has drawn, so a card the row passes before then is not.
    val drawn = height > 0 || !drawsBody
    LaunchedEffect(shown, inReach, drawn) {
        if (!shown || !inReach || !drawn) return@LaunchedEffect
        if (!card.isPast) session.markSeen(card)
        runCatching { session.readThread(card.id) }
    }

    // The thread, on the card's back once it has a message.
    val thread = threads[card.id]
    val messages = remember(card, thread) { PhoneCardThread.messages(card, thread) }
    val hasBack = messages.isNotEmpty()
    val showsBack = pane.turned && hasBack
    val offer = card.offerId ?: card.body
    val updatedBehind = showsBack && pane.faceOffer != null && pane.faceOffer != offer
    val unread = if (showsBack) 0 else PhoneCardThread.unread(messages, pane.readCount)
    val working = card.working(firstmateBusy, board?.tasks?.firstOrNull { it.id == card.taskId }?.activity)
    // A reply that lands while the face shows lights the latest line and never turns the card.
    LaunchedEffect(card.isPast || thread != null) { if ((card.isPast || thread != null) && pane.readCount == null) pane.readCount = messages.size }
    LaunchedEffect(messages.size, showsBack) { if (showsBack) pane.readCount = messages.size }
    LaunchedEffect(showsBack) { if (showsBack) pane.faceOffer = offer }

    // The field: its words, photos and queued notes, which go with a reply or with a choice.
    val takesReply = card.takesReplies && !card.isPast
    val takesNotes = takesReply && session.cardNotes
    val carry = if (card.isPast) PhoneChoiceCarry.Nothing else PhoneChoiceCarry.reading(photos.size, notes.size, homeCarries)
    val fields = rememberCardFields(clearBody = { drawnBody.get()?.clearFocus() })
    val replyFocused = fields.replyFocused
    var pendingFocus by remember { mutableStateOf<Boolean?>(null) }
    val keyboardUp = WindowInsets.isImeVisible
    // The reply types while its field has the keyboard and holds words or a photo: the choices draw quiet in place, and a
    // tap on one only puts the keyboard down, so a tap meant for send never decides the card (INF-5448).
    val replyTyping = replyFocused && keyboardUp && (reply.isNotBlank() || photos.isNotEmpty())
    var pointAt by remember { mutableStateOf(false) }
    var pick by remember { mutableStateOf<CardNotePick?>(null) }
    val failures = remember { mutableStateMapOf<String, String>() }

    LaunchedEffect(replyFocused && shown) { if (!card.isPast) drafts.typing(card.id, replyFocused && shown) }
    DisposableEffect(card.id) { onDispose { if (!card.isPast) drafts.typing(card.id, false) } }
    LaunchedEffect(shown) { if (!shown) { pointAt = false; pick = null } }

    /** Tells the body how the notes stand, which it lights: Point at, every queued note and the one being written. */
    val notesTaken by rememberUpdatedState(takesNotes)
    val syncNotes = rememberUpdatedState {
        val body = drawnBody.get() ?: return@rememberUpdatedState
        body.annotates = takesNotes && shown
        if (takesNotes) body.annotate(pointAt && pick == null && shown, notes, pick?.note) else body.annotate(false, emptyList(), null)
    }
    LaunchedEffect(pointAt, notes, pick?.note, takesNotes, shown) { syncNotes.value() }

    fun submission(): JsonElement = card.submission(reading, fresh = reading != null)

    fun answersOf(read: JsonElement?, words: String = reply): List<JsonElement> {
        val answers = read?.get("answers").list.filter { it["name"].text != PhoneCardWords.anythingElse }
            .map { if (session.homeReadsSkips || it !is JsonObject) it else JsonObject(it - "skipped") }
        return if (words.isEmpty()) answers else answers + CardHeld.written(words)
    }

    /** What a press took from the field leaves it at the tap, and the returned function puts it back where a refusal ends it. */
    fun takeHeld(words: String, held: CardHeld): () -> Unit {
        if (drafts.words.value[card.id]?.trim() == words) drafts.type(card.id, "")
        photos.removeAll(held.photos)
        drafts.note(card.id, drafts.notes.value[card.id].orEmpty().filter { note -> held.notes.none { PhoneCardNotes.same(it, note) } })
        return {
            if (drafts.words.value[card.id].isNullOrEmpty()) drafts.type(card.id, words)
            photos.addAll(0, held.photos.filter { it !in photos })
            drafts.note(card.id, held.notes.fold(drafts.notes.value[card.id].orEmpty()) { queue, note -> if (queue.any { PhoneCardNotes.same(it, note) }) queue else queue + note })
        }
    }

    /** A press that finds the reply typing only puts the keyboard down; the next tap chooses. */
    fun endsTypingInstead(): Boolean {
        if (!replyTyping) return false
        focusManager.clearFocus(); keyboard?.hide()
        return true
    }

    /**
     * The body's answers now, read from the page itself, which a press sends as fresh; a body that stopped answering
     * sends its last reading as a fallback, never as fresh (the iPhone's `submissionReading`).
     */
    suspend fun collected(): Pair<JsonElement?, Boolean> {
        val body = drawnBody.get()
        return if (failure != null || body == null) reading to (reading != null && failure == null) else body.collect() to true
    }

    /** With Swipe to decide on, the shown card flies off the deck before a tapped button's press goes; false when Undo, a chevron, the menu, the switch or a close took the deck meanwhile, and the press must not go. */
    suspend fun flyOffForTap(direction: PhoneSwipeTapDirection?): Boolean {
        val flyOff = deck?.tapFlyOff
        return if (direction != null && flyOff != null) withContext(Dispatchers.Main) { flyOff(card.id, direction) } else true
    }

    /** The tapped press finished, was refused or never went: the deck stops leaving its card out. */
    suspend fun settleTap() { deck?.tapSettled?.let { settled -> withContext(Dispatchers.Main) { settled(card.id) } } }

    fun choose(action: JsonElement) {
        if (endsTypingInstead()) return
        val id = action["id"].text ?: return
        deck?.flushBeforeTap?.invoke()
        // A choice that happens on the computer is never sent from here, a tap or a menu pick.
        if (PhoneSwipeDecision.onMac(action, card) && !card.isPast) { session.say(PhoneMessages.`phoneCardsDoThisOn`(`computer` = session.mac.value.name), card.id); return }
        if (answerApproval(session, card, action, activity) { busy = it }) return
        val default = action["default"].flag
        if (default && card.waitsOnAnswers(reading)) {
            session.say(PhoneMessages.`phoneCardsAnswerRequiredFirst`(), card.id); return
        }
        busy = true
        pending = id
        val words = reply.trim()
        val held = if (carry.holds) CardHeld() else CardHeld(photos.toList(), notes)
        CharacterReactions.pressed(card.id)
        val restore = takeHeld(words, held)
        val fly = if (PhoneCard.isCritique(action)) null else PhoneSwipeDecision.tapDirection(action, card)
        session.launch {
            try {
                // The body's answers are read before the card flies off: its page leaves the screen with the flight.
                val (read, fresh) = collected()
                if (default && card.waitsOnAnswers(read)) { session.say(PhoneMessages.`phoneCardsAnswerRequiredFirst`(), card.id); restore(); return@launch }
                if (!flyOffForTap(fly)) { restore(); return@launch }
                val args = listOf(JsonPrimitive(card.id), JsonPrimitive(id), JsonPrimitive("chrome"), held.value(answersOf(read, words)), card.submission(read, fresh))
                if (PhoneCard.isCritique(action)) session.pressInPlace(PhoneCardRequest.`act`, args, card.id, taps = true)
                else session.change(PhoneIntent.Kind.Choose(card.id, card.lifecycleId, card.offerId), PhoneCardRequest.`act`, args, restore = restore, taps = true)
            } catch (error: PhoneError.Refused) {
                session.say(error.message, card.id)
                if (PhoneCard.isCritique(action)) restore()
            } catch (_: Exception) {
                if (PhoneCard.isCritique(action)) restore()
            } finally { busy = false; pending = null; settleTap() }
        }
    }

    /** A live note's one button, Done or Got it: words, photos and notes in the field go with it, as on the iPhone. */
    fun noteDone() {
        if (endsTypingInstead()) return
        deck?.flushBeforeTap?.invoke()
        busy = true
        pending = NOTE_DONE
        val words = reply.trim()
        val held = if (carry.holds) CardHeld() else CardHeld(photos.toList(), notes)
        CharacterReactions.pressed(card.id)
        val restore = takeHeld(words, held)
        session.launch {
            try {
                val (read, fresh) = collected()
                if (!flyOffForTap(PhoneSwipeTapDirection.TowardMain)) { restore(); return@launch }
                val args = mutableListOf<JsonElement>(JsonPrimitive(card.id), card.submission(read, fresh))
                if (words.isNotEmpty() || !held.isEmpty) args += held.value(if (words.isEmpty()) emptyList() else listOf(CardHeld.written(words)))
                session.change(PhoneIntent.Kind.Close(card.id, card.lifecycleId, card.offerId), PhoneCardRequest.`noteDone`, args, restore = restore, taps = true)
            } catch (error: PhoneError.Refused) {
                session.say(error.message, card.id)
            } catch (_: Exception) {
            } finally { busy = false; pending = null; settleTap() }
        }
    }

    // Photos from the library or the camera join the field, each weighed against the budget as the message box weighs them.
    val sets by session.homeTakesPictureSets.collectAsState()
    val picker = rememberPhotoPicker(photos, sets, PhoneMessages.`phoneCardsPhotoNotAdded`()) { problem = it }
    /** Whether the field's words, photos and notes can go as a reply; `queue` is read at the press, which a note just queued has changed. */
    fun replyFits(queue: List<JsonElement>) = refusal == null && !busy && reply.length <= PhoneLimits.reply && (reply.isNotBlank() || photos.isNotEmpty() || queue.isNotEmpty())

    fun send() {
        // Every queued note goes with the words and photos as one reply.
        val queue = drafts.notes.value[card.id].orEmpty()
        if (!replyFits(queue) || picker.loading) return
        val text = reply.trim()
        val held = CardHeld(photos.toList(), queue)
        val payload = mutableMapOf("text" to JsonPrimitive(text) as JsonElement, "answers" to JsonArray(answersOf(reading, text)))
        held.addTo(payload)
        val before = PhoneIntentLedger.captainMessages(threads[card.id])
        val restore = takeHeld(text, held)
        pointAt = false
        // A send from either side shows its line on the back, the first included; its keyboard goes down.
        pane.turned = true; focusManager.clearFocus()
        session.launch {
            runCatching {
                session.change(
                    PhoneIntent.Kind.Reply(card.id, PhoneCardNotes.sendingText(text, held.notes), before), PhoneCardRequest.`reply`,
                    listOf(JsonPrimitive(card.id), JsonObject(payload), submission(), JsonPrimitive(false)),
                    restore = restore, taps = true,
                )
            }
        }
    }

    fun putAside() {
        deck?.flushBeforeTap?.invoke()
        CharacterReactions.pressed(card.id)
        session.launch {
            runCatching {
                if (flyOffForTap(PhoneSwipeTapDirection.Downward)) session.change(
                    PhoneIntent.Kind.PutAside(card.id, card.lifecycleId, card.offerId), PhoneCardRequest.`minimize`,
                    listOf(JsonPrimitive(card.id), JsonPrimitive(true)),
                )
            }
            settleTap()
        }
    }

    /** The card's one minus: a past card hides; an ended card with words in the field closes with them; any other is put aside. */
    fun leave(): Boolean {
        when {
            card.isPast -> hidePast()
            card.isEnded && reply.isNotEmpty() && !card.value["noteDone"].isNull -> noteDone()
            refusal != null -> return false
            else -> putAside()
        }
        return true
    }

    /** Brings the question a step went to into the room the card's scroller shows. */
    fun reveal(step: CardBody.Step) {
        if (step is CardBody.Step.Moved) scope.launch { bodySpot.showBodyPart(step.top, step.height, density) }
    }

    fun stepQuestion(step: Int, unpicked: Boolean, keyboard: Boolean): Boolean {
        val body = drawnBody.get() ?: return false
        scope.launch { reveal(body.question(step, unpicked, keyboard)) }
        return true
    }

    // The task a card is about, its own or the one a review finding is about, as the board names it; a first mate's own card has none.
    val cardTask = (if (card.isFirstmateOwn) null else card.taskId ?: card.reviewTaskId)?.let { id -> board?.tasks?.firstOrNull { it.id == id } }
    val merges = card.merges

    /** The latest line and Card turn the card over, carrying a typing captain's focus to the other side's field. */
    fun turnOver(back: Boolean) {
        if (replyFocused) pendingFocus = back
        pane.turned = back
    }

    // Ctrl+J and Ctrl+Shift+J step through the questions, Ctrl+Shift+M puts the card aside and Ctrl+\ turns it over, for the card in front only.
    val steps = if (card.isPast) 0 else reading["steps"].numeric?.toInt() ?: 0
    val stepNow by rememberUpdatedState(steps)
    val leaveNow by rememberUpdatedState(::leave)
    val turnNow by rememberUpdatedState { if (hasBack) { turnOver(!pane.turned); true } else false }
    DisposableEffect(shown, card.id, paging) {
        if (!shown) return@DisposableEffect onDispose {}
        val keys = CardKeys(step = { direction -> stepNow > 0 && stepQuestion(direction, false, true) }, putAside = { leaveNow() }, turn = { turnNow() })
        paging.front = keys
        onDispose { if (paging.front === keys) paging.front = null }
    }

    /** The send a throw or a menu pick makes: what a tap on the same button sends, with the field's words, photos and notes; null when the card says why it cannot go yet. */
    fun prepare(target: SwipeTarget): PreparedSend? {
        val words = reply.trim()
        val held = if (carry.holds) CardHeld() else CardHeld(photos.toList(), notes)
        return when (target) {
            is SwipeTarget.Action -> {
                val id = target.action["id"].text
                if (id == null) null
                else if (target.action["default"].flag && card.waitsOnAnswers(reading)) {
                    session.say(PhoneMessages.`phoneCardsAnswerRequiredFirst`(), card.id); null
                } else PreparedSend(
                    card.id, PhoneIntent.Kind.Choose(card.id, card.lifecycleId, card.offerId), PhoneCardRequest.`act`,
                    listOf(JsonPrimitive(card.id), JsonPrimitive(id), JsonPrimitive("chrome"), held.value(answersOf(reading, words)), submission()),
                    words = words, clearsDraft = true,
                )
            }
            is SwipeTarget.NoteDone -> {
                val args = mutableListOf<JsonElement>(JsonPrimitive(card.id), submission())
                if (words.isNotEmpty() || !held.isEmpty) args += held.value(if (words.isEmpty()) emptyList() else listOf(CardHeld.written(words)))
                PreparedSend(card.id, PhoneIntent.Kind.Close(card.id, card.lifecycleId, card.offerId), PhoneCardRequest.`noteDone`, args, words, clearsDraft = true)
            }
            is SwipeTarget.PutAside -> PreparedSend(
                card.id, PhoneIntent.Kind.PutAside(card.id, card.lifecycleId, card.offerId), PhoneCardRequest.`minimize`,
                listOf(JsonPrimitive(card.id), JsonPrimitive(true)), words = "", clearsDraft = false,
            )
        }
    }

    // The deck reads this page's live state, gets the exact send a tap would make, and steps the body to its first unanswered question.
    if (deck != null) SideEffect {
        deck.cardId = card.id
        deck.readState = {
            PhoneSwipeCardState(
                canChange = session.canChange, changing = busy, revealed = drawn, showsBack = showsBack,
                requiredUnanswered = card.waitsOnAnswers(reading), isSecretsApproval = session.secrets?.use(card.id) != null,
            )
        }
        deck.stepToUnanswered = { stepQuestion(1, true, false) }
        deck.prepareSend = ::prepare
        deck.runDirectAction = ::choose
    }

    val camera = rememberReplyCamera({ picker.add(listOf(it)) }, { problem = PhoneMessages.`phoneJoinCameraNotAllowed`() }, scope)

    suspend fun revealNote(note: JsonElement): CardBody.NoteReveal {
        pane.turned = false
        val body = drawnBody.get() ?: return CardBody.NoteReveal.Unavailable
        return body.reveal(note).also { if (it is CardBody.NoteReveal.Revealed) bodySpot.showBodyPart(it.top.toDouble(), it.height.toDouble(), density) }
    }
    fun queueNote(sendToo: Boolean) {
        val picked = pick ?: return
        val queue = PhoneCardNotes.queuing(PhoneCardNotes.commented(picked.note, picked.comment), notes)
        drafts.note(card.id, queue)
        failures.remove(PhoneCardNotes.id(picked.note))
        pick = null
        // Words selected in the body leave no selection behind once their note is queued.
        if (picked.note["span"] != null && picked.note["span"] !is JsonNull) drawnBody.get()?.annotate(pointAt && shown, queue, null, clearsSelection = true)
        if (sendToo) send()
    }
    fun editNote(note: JsonElement) {
        scope.launch {
            when (val found = revealNote(note)) {
                is CardBody.NoteReveal.Revealed -> { failures.remove(PhoneCardNotes.id(note)); pick = CardNotePick(note, found.top, found.top + found.height, note["comment"].text.orEmpty()) }
                CardBody.NoteReveal.Missing -> failures[PhoneCardNotes.id(note)] = PhoneCardWords.staleNote
                CardBody.NoteReveal.Unavailable -> failures[PhoneCardNotes.id(note)] = PhoneCardWords.unavailableNote
            }
        }
    }

    val fieldOf: @Composable (String) -> Unit = { side ->
        Column(verticalArrangement = Arrangement.spacedBy(PhoneTheme.space2)) {
            if (notes.isNotEmpty()) QueuedNotes(notes, enabled = refusal == null, failures, onEdit = ::editNote, onRemove = { gone ->
                drafts.note(card.id, notes.filterNot { PhoneCardNotes.same(it, gone) }); failures.remove(PhoneCardNotes.id(gone))
            })
            CardReplyField(
                words = reply, photos = photos, refusal = refusal, canSend = replyFits(notes) && !picker.loading, takesNotes = takesNotes, pointAt = pointAt,
                typing = replyTyping, focusing = pendingFocus == (side == "back"), modifier = if (side == "face") Modifier.onGloballyPositioned { fields.replyBounds = it } else Modifier,
                onWords = { drafts.type(card.id, it); problem = null },
                onFocus = { fields.replyFocused = it }, onFocused = { pendingFocus = null },
                onRemovePhoto = { photos.remove(it) }, onLibrary = picker::open, onCamera = camera,
                onPointAt = { pointAt = !pointAt }, onSend = ::send,
            )
        }
    }
    val links = if (card.isPast) emptyList() else approvalLinks(session, card)
    val chosenId = card.value["ending"].takeIf { card.isPast && it["how"].text != "closed" }?.get("actionId").text
    // The face's foot is two parts the frame places apart: the field stays whole at the foot and the choices pin or follow the body.
    val footReply: @Composable (String) -> Unit = { side ->
        problem?.let { Text(it, style = PhoneFonts.caption, color = palette.warning, modifier = Modifier.padding(horizontal = PhoneTheme.space4).testTag("card-problem")) }
        if (pick == null) {
            if (takesReply) fieldOf(side)
            CardCarryLine(carry)
        }
    }
    val footChoices: @Composable (String) -> Unit = { side ->
        if (pick == null) {
            if (!card.isPast) ApprovalFoot(session, card, links, enabled = !busy && refusal == null, onChoose = ::choose)
            CardChoices(
                card, reading, enabled = !busy && refusal == null && !card.isPast && !carry.holds, quiet = replyTyping, onChoose = ::choose,
                onNoteDone = ::noteDone, pending = pending, chosen = chosenId, without = links,
                count = if (side != "face") null else reading?.takeIf { !card.isPast && it["of"].numeric.let { of -> of != null && of > 0 } }?.let { read ->
                    { AnswersCount(read, enabled = !busy) { step, unpicked -> stepQuestion(step, unpicked, false) } }
                },
            )
            if (card.isPast) PastSent(card)
        }
    }
    val foot: @Composable (String) -> Unit = { side -> footReply(side); footChoices(side) }

    val shape = RoundedCornerShape(PhoneTheme.cardRadius)
    val shadow = PhoneTheme.cardShadows(dark).firstOrNull()
    val surface = Modifier.fillMaxSize().cardSurface(dark, palette)
    val typing = LocalCardTyping.current
    val bar: @Composable () -> Unit = {
        Column {
            Box(Modifier.fillMaxWidth().height(PhoneTheme.cardEdgeHeight(dark)).background(PhoneTheme.cardEdge(dark)))
            CardBar(card, cardTask, openTask) {
                // The card's one leave control; its label and rest words come from the core's `corner`, which an older core lacks.
                IconButton(onClick = { leave() }, enabled = card.isPast || refusal == null, modifier = Modifier.size(48.dp).testTag("card-aside")
                    .semantics { contentDescription = if (card.isPast) PhoneCardWords.panelLeave else card.cornerLabel ?: PhoneMessages.`phoneRecordCardAside`() }) {
                    Icon(PhoneIcons.minus, contentDescription = null, tint = palette.secondary, modifier = Modifier.size(18.dp))
                }
            }
        }
    }
    val scrolled: @Composable () -> Unit = {
        Box(Modifier.fillMaxWidth().then(fields.closesOnTap(typing.keyboardUp))) { CardHeadRest(card) }
        Column(Modifier.fillMaxWidth().padding(horizontal = PhoneTheme.space4), verticalArrangement = Arrangement.spacedBy(PhoneTheme.space4)) {
            if (card.isPast) Text(card.endingWords, style = PhoneFonts.caption, color = palette.secondary, modifier = Modifier.testTag("past-ending"))
            // A card that merges nothing leads its body with the steps only the captain can do; a merge card's follow its body.
            if (!merges) AfterMerge(card.captainSteps(), card.afterMerge, merges = false)
            val bodyHeight = if (height > 0) height.dp else 48.dp
            var editorHeight by remember { mutableIntStateOf(0) }
            // The note editor sits under the part it notes, over the lines below it; a part near the body's foot grows the body's room for it.
            val noteRoom = pick?.let { with(LocalDensity.current) { ((it.bottom * density).toInt() + editorHeight).toDp() } } ?: 0.dp
            Box(Modifier.fillMaxWidth().heightIn(min = noteRoom)) {
                // A revision keeps the card's id, and the body is built with the card it mounts and the offer its own choices
                // send. The computer gives a card a new offer whenever anything it shows changes, so a new offer, lifecycle,
                // ending or marks build the body again; the drafts' fill carries the answers already given across.
                // A card past the cap holds its body's last height with no page, so the row keeps its place without a WebView.
                if (failure != null) {
                    Text(failure.orEmpty(), style = PhoneFonts.callout, color = palette.secondary, modifier = Modifier.testTag("card-failure"))
                    if (reading["of"].numeric != null) Text(PhoneMessages.`phoneCardsRetryNote`(), style = PhoneFonts.caption, color = palette.secondary)
                    PhoneButton(PhoneMessages.`phoneCommonRetry`(), enabled = !busy, tag = "retry-card") { failure = null; retries += 1 }
                } else if (!keepsBody) Box(Modifier.fillMaxWidth().height(bodyHeight).testTag("card-body-held"))
                else if (CardBody.supported) key(retries, card.offerId, card.lifecycleId, card.body, card.actions, card.isPast, card.value["changes"], dark, colorTheme) { AndroidView(
                    modifier = Modifier.fillMaxWidth().height(bodyHeight).bringIntoViewRequester(bodySpot).then(fields.bodyView)
                        // "N new" counts a card read only once its body has drawn, so a journey tells a drawn body from one still loading.
                        .testTag(if (height > 0) "card-body" else "card-body-drawing"),
                    factory = { viewContext ->
                        CardBody(viewContext, card, dark, colorTheme, drafts.fill(card.id), object : CardBody.Events {
                            override fun drawn(height: Int) { bodyDrawn(height); syncNotes.value() }
                            override fun answers(reading: JsonElement) {
                                bodyRead(reading)
                                if (!card.isPast) reading["answers"]?.let { drafts.read(card.id, it) }
                            }
                            override fun draft(text: String) { drafts.type(card.id, text) }
                            override fun link(uri: android.net.Uri) { runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, uri)) } }
                            override fun notice(words: String) { session.say(words, card.id) }
                            override fun present(presentation: JsonElement) { opens(presentation) }
                            override fun sound(clip: JsonElement) {
                                if (front && !card.isPast) CardSound.play(context, card.id, clip, CardBody.assets(context, session))
                            }
                            override fun expand(place: PhoneCardPlace) { expands(place) }
                            override fun typing(box: Rect?) { fields.bodyBox = box }
                            override suspend fun action(id: String, value: JsonElement): JsonElement {
                                CharacterReactions.pressed(card.id)
                                return session.change(
                                    PhoneIntent.Kind.Choose(card.id, card.lifecycleId, card.offerId), PhoneCardRequest.`act`,
                                    listOf(JsonPrimitive(card.id), JsonPrimitive(id), JsonPrimitive("frame"), value, submission()),
                                )
                            }
                            override fun stalled() { failure = PhoneMessages.`phoneCardWebStopped`() }
                            override fun facts(markup: String?) { facts = markup }
                            override fun questioned(step: CardBody.Step) { reveal(step) }
                            override fun annotate(note: JsonElement, box: CardBody.NoteBox) {
                                // A comment being written keeps its editor, so the body's pick goes back to it.
                                if (!notesTaken || !front || busy || pick?.comment?.isNotEmpty() == true) { syncNotes.value(); return }
                                if (pane.turned) turnOver(false)
                                focusManager.clearFocus()
                                // Point at turns off once it has picked, as on the Mac; pointing at another part takes it again.
                                pointAt = false
                                pick = CardNotePick(note, box.top, box.bottom, note["comment"].text.orEmpty())
                            }
                            override fun annotationIdle() { syncNotes.value() }
                            override fun pointExit() { pointAt = false }
                        }, scope, CardBody.assets(viewContext, session), live = liveReads(session)).also { body ->
                            // Every body of a live card writes its answers to the card's draft and takes another screen's picks.
                            if (!card.isPast) body.detach = drafts.attach(card.id) { body.fill(it) }
                            body.annotates = takesNotes && shown
                            drawnBody.set(body)
                        }
                    },
                    update = { it.front = shown; it.declare(card) },
                    onRelease = { drawnBody.compareAndSet(it, null); it.detach?.invoke(); it.close() },
                ) }
                pick?.let { open ->
                    CardNoteEditor(
                        open, onComment = { pick = open.copy(comment = it) }, onQueue = ::queueNote, onCancel = { pick = null },
                        modifier = Modifier.align(Alignment.TopStart).offset { androidx.compose.ui.unit.IntOffset(0, (open.bottom * density).toInt() + (8 * density).toInt()) }
                            .onSizeChanged { editorHeight = it.height },
                    )
                    LaunchedEffect(open.note) { bodySpot.showBodyPart(open.top.toDouble(), (open.bottom - open.top).toDouble(), density) }
                }
            }
            if (merges) AfterMerge(card.captainSteps(), card.afterMerge, merges = true)
        }
        if (!card.isPast && CardSound.clip?.cardId == card.id) CardSoundStrip()
        card.files.takeIf { it.isNotEmpty() }?.let { CardFiles(card.id, it, session) }
        facts?.let { FactStrip(card, it, session) }
        if (messages.isNotEmpty() && pick == null) LatestLine(messages, working, unread) { turnOver(true) }
    }
    val replyRow: @Composable () -> Unit = {
        Column(verticalArrangement = Arrangement.spacedBy(PhoneTheme.space2)) { footReply("face") }
    }
    val choices: @Composable () -> Unit = {
        Column(verticalArrangement = Arrangement.spacedBy(PhoneTheme.space2)) { footChoices("face") }
    }
    val after: @Composable () -> Unit = { Spacer(Modifier.height(PhoneTheme.space3)) }
    CardTurn(showsBack, Modifier.fillMaxSize(), face = {
        CardKeyboardLayout(
            fields, shown,
            surface = Modifier.shadow(shadow?.blur?.div(2) ?: 8.dp, shape, ambientColor = shadow?.color ?: palette.background, spotColor = shadow?.color ?: palette.background)
                .clip(shape).background(palette.raised).border(1.dp, palette.line, shape).testTag("card-${card.id}"),
            bar, scrolled, replyRow, choices, after,
        )
    }, behind = {
    Column(surface.testTag("card-${card.id}")) {
        Row(Modifier.fillMaxWidth().padding(start = PhoneTheme.space3, end = PhoneTheme.space2, top = PhoneTheme.space2), verticalAlignment = Alignment.CenterVertically) {
            Row(
                Modifier.heightIn(min = 48.dp).clickable { turnOver(false) }.padding(horizontal = PhoneTheme.space2)
                    .semantics { stateDescription = if (updatedBehind) PhoneCardWords.threadCardUpdated else "" }.testTag("thread-return"),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(PhoneTheme.space2),
            ) {
                Box {
                    Icon(PhoneIcons.chevronLeft, contentDescription = null, tint = palette.secondary, modifier = Modifier.size(16.dp))
                    if (updatedBehind) Dot(Modifier.align(Alignment.TopEnd).testTag("thread-updated"))
                }
                Text(PhoneCardWords.threadCard, style = PhoneFonts.callout, color = palette.secondary)
            }
            Spacer(Modifier.weight(1f))
            Text(PhoneCardWords.threadCount(messages.size).uppercase(), style = PhoneFonts.micro, color = palette.muted, modifier = Modifier.testTag("thread-count"))
            IconButton(onClick = ::putAside, enabled = refusal == null, modifier = Modifier.size(48.dp).testTag("card-aside-back")
                .semantics { contentDescription = PhoneMessages.`phoneRecordCardAside`() }) {
                Icon(PhoneIcons.minus, contentDescription = null, tint = palette.secondary, modifier = Modifier.size(18.dp))
            }
        }
        Text(card.title, style = PhoneFonts.caption, color = palette.muted, maxLines = 1, overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(horizontal = PhoneTheme.space4).padding(bottom = PhoneTheme.space2).testTag("thread-title"))
        CardThreadScroller(messages, working, onReveal = if (card.isPast) null else ::revealNote, modifier = Modifier.weight(1f))
        Box(Modifier.fillMaxWidth().height(1.dp).background(palette.line))
        Column(Modifier.fillMaxWidth().padding(top = PhoneTheme.space2, bottom = PhoneTheme.space3), verticalArrangement = Arrangement.spacedBy(PhoneTheme.space2)) { foot("back") }
    }
    })
    presentation?.let { CardPresentation(it, session) { presentation = null } }
    expansion?.let { opened ->
        CardDiagramCover(card, opened, session) { place ->
            expansion = null
            place?.let { drawnBody.get()?.handBack(it) }
        }
    }
}

private const val NOTE_DONE = "note-done"

/** A body's live reads, which the session answers on a read's channel alone and whose pushes it hands the body. */
private fun liveReads(session: PhoneSession) = object : CardBody.Live {
    override suspend fun ask(channel: String, args: List<JsonElement>): JsonElement = session.cardRead(channel, args)
    override fun hear(push: (String, JsonElement) -> Unit, resync: () -> Unit): () -> Unit {
        val page = session.hearReads(push, resync)
        return { session.stopHearingReads(page) }
    }
}

/**
 * A merge card's facts (INF-1524), drawn by a second read-only view from the markup the body's page split off, so they
 * stand with the choices: the Mac's status line, with whether the merge closes the task as its last line.
 */
@Composable
private fun FactStrip(card: PhoneCard, markup: String, session: PhoneSession) {
    val dark = LocalDark.current
    val colorTheme = LocalColorTheme.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var drawn by remember(markup) { mutableIntStateOf(0) }
    val facts = remember(card, markup) { card.with("body", JsonPrimitive(markup)).with("actions", JsonArray(emptyList())).with("changes", JsonNull) }
    key(markup, dark, colorTheme) {
        AndroidView(
            modifier = Modifier.fillMaxWidth().height(if (drawn > 0) drawn.dp else 48.dp).padding(horizontal = PhoneTheme.space4).testTag("card-facts"),
            factory = { viewContext ->
                CardBody(viewContext, facts, dark, colorTheme, JsonArray(emptyList()), object : CardBody.Events {
                    override fun drawn(height: Int) { drawn = height }
                    override fun link(uri: android.net.Uri) { runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, uri)) } }
                }, scope, CardBody.assets(viewContext, session), strip = true)
            },
            onRelease = { it.close() },
        )
    }
}

/** The words a past card's choice carried from its field, under its choices. */
@Composable
private fun PastSent(card: PhoneCard) {
    val palette = LocalPalette.current
    val sent = card.value["answers"].list.firstOrNull { it["name"].text == PhoneCardWords.anythingElse }?.get("written").text?.takeIf { it.isNotEmpty() } ?: return
    Column(Modifier.fillMaxWidth().padding(horizontal = PhoneTheme.space4, vertical = PhoneTheme.space2).testTag("past-sent")) {
        Text(PhoneCardWords.sentWithChoice, style = PhoneFonts.micro, color = palette.secondary)
        Text(sent, style = PhoneFonts.callout, color = palette.text)
    }
}

/** The Mac's raised surface a card, or the edge of one beneath the shown card, is drawn on. */
internal fun Modifier.cardSurface(dark: Boolean, palette: PhonePalette): Modifier {
    val shape = RoundedCornerShape(PhoneTheme.cardRadius)
    val shadow = PhoneTheme.cardShadows(dark).firstOrNull()
    return padding(vertical = PhoneTheme.space2)
        .shadow(shadow?.blur?.div(2) ?: 8.dp, shape, ambientColor = shadow?.color ?: palette.background, spotColor = shadow?.color ?: palette.background)
        .clip(shape).background(palette.raised).border(1.dp, palette.line, shape)
}

/**
 * The card's foot: its choices, or a live note's one button; the choices [without] are drawn elsewhere. The default is drawn
 * muted while the body's reading counts a required question with no answer, the same rule its press checks, as on the
 * iPhone. `count` is the answers line, which sits at the start of the first line; a past card's choices are inert, the
 * chosen one at full contrast.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun CardChoices(
    card: PhoneCard, reading: JsonElement?, enabled: Boolean, onChoose: (JsonElement) -> Unit, onNoteDone: () -> Unit, quiet: Boolean = false,
    pending: String? = null, chosen: String? = null, without: List<JsonElement> = emptyList(), count: (@Composable () -> Unit)? = null,
) {
    val actions = card.actions
    val noteLabel = card.value["noteDone"]["label"].text.takeIf { actions.isEmpty() && !card.isPast }
    if (actions.isEmpty() && noteLabel == null) return
    val waits = card.waitsOnAnswers(reading)
    // Choices that do not fit one line wrap onto the next, each line at the trailing edge, as the iPhone's row does.
    FlowRow(
        Modifier.fillMaxWidth().padding(horizontal = PhoneTheme.space3, vertical = PhoneTheme.space2),
        horizontalArrangement = Arrangement.spacedBy(PhoneTheme.space2, Alignment.End),
        itemVerticalAlignment = Alignment.CenterVertically,
    ) {
        count?.let { Box(Modifier.weight(1f)) { it() } }
        noteLabel?.let { label -> PhoneButton(label, primary = !quiet, muted = quiet, enabled = enabled, tag = "note-done", pending = pending == NOTE_DONE, onClick = onNoteDone) }
        // The default goes last, at the trailing edge.
        for (action in (actions - without.toSet()).sortedBy { it["default"].flag }) {
            val default = action["default"].flag
            PhoneButton(
                action["label"].text ?: PhoneMessages.`phoneCardsChooseFallback`(),
                primary = default && !card.isPast && !quiet, danger = action["danger"].flag && !quiet, muted = quiet || (default && waits),
                chosen = chosen != null && action["id"].text == chosen,
                enabled = enabled, tag = "card-action-${action["id"].text}", pending = pending != null && pending == action["id"].text,
            ) { onChoose(action) }
        }
    }
}

/** Your computer: the computer shown, its reach and the address reached, and Leave, or Forget while it is out of reach. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ComputerSheet(home: PhoneHome, session: PhoneSession, frosted: Boolean, onClose: () -> Unit) {
    PhoneSheet(frosted, onClose, onEnter = if (session.isSample) home::leaveSample else null) {
        Column(Modifier.fillMaxWidth().padding(horizontal = PhoneTheme.space4).padding(bottom = PhoneTheme.space5)) {
            Text(PhoneMessages.`phoneComputerTitle`(), style = PhoneFonts.headline, color = LocalPalette.current.text)
            Spacer(Modifier.height(PhoneTheme.space3))
            ComputerPanel(home, session)
        }
    }
}

/**
 * The sample is not kept, so its page lists only itself, with Leave the sample as its one control. The control takes
 * focus as the page opens, so from a keyboard Enter or Space leaves at once.
 */
@Composable
private fun SamplePanel(home: PhoneHome) {
    val palette = LocalPalette.current
    val leave = remember { FocusRequester() }
    // Asked once the sheet's window is focused, since a focus asked before then is lost.
    val window = LocalWindowInfo.current
    LaunchedEffect(window.isWindowFocused) { if (window.isWindowFocused) runCatching { leave.requestFocus() } }
    Row(
        Modifier.fillMaxWidth().background(palette.raised, RoundedCornerShape(PhoneTheme.cardRadius)).border(1.dp, palette.line, RoundedCornerShape(PhoneTheme.cardRadius))
            .padding(PhoneTheme.space3).testTag("computer-row"),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(PhoneIcons.computer, contentDescription = null, tint = palette.text, modifier = Modifier.size(22.dp))
        Spacer(Modifier.size(PhoneTheme.space3))
        Column(Modifier.weight(1f)) {
            Text(PhoneMessages.`phoneSampleComputer`(), style = PhoneFonts.headline, color = palette.text, maxLines = 1, overflow = TextOverflow.Ellipsis,
                modifier = Modifier.testTag("home-name"))
            Text(PhoneMessages.`phoneSampleReach`(), style = PhoneFonts.micro, color = palette.secondary)
        }
        Box(Modifier.focusRequester(leave)) {
            PhoneButton(PhoneMessages.`phoneSampleLeave`(), tag = "computer-leave-sample", onClick = home::leaveSample)
        }
    }
}

/**
 * The other kept computers, each marked Answers now or Not answering from here, and Add another computer last. The phone
 * looks at the others each time this shows and on each change of network, and a tap on one shows it: it never switches by
 * itself, whatever a computer's reach (`docs/android.md`, "Several computers").
 */
@Composable
private fun OtherComputers(home: PhoneHome) {
    val palette = LocalPalette.current
    val kept by home.kept.collectAsState()
    val network by home.network.collectAsState()
    val answers = remember { mutableStateMapOf<String, Boolean>() }
    val pins = kept.others.map { it.pin }
    LaunchedEffect(pins, network) {
        answers.clear()
        home.look { pin, answered -> answers[pin] = answered }
    }
    Column(Modifier.fillMaxWidth().padding(top = PhoneTheme.space2), verticalArrangement = Arrangement.spacedBy(PhoneTheme.space2)) {
        for (mac in kept.others) {
            Row(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(PhoneTheme.cardRadius)).background(palette.raised).border(1.dp, palette.line, RoundedCornerShape(PhoneTheme.cardRadius))
                    .clickable(role = Role.Button) { home.show(mac.pin) }.padding(PhoneTheme.space3).testTag("kept-computer"),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(Modifier.size(8.dp).background(if (answers[mac.pin] == true) palette.accent else palette.muted, CircleShape))
                Spacer(Modifier.size(PhoneTheme.space3))
                Column(Modifier.weight(1f)) {
                    Text(mac.name, style = PhoneFonts.headline, color = palette.text, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(
                        when (answers[mac.pin]) {
                            true -> PhoneMessages.`phoneComputerAnswers`()
                            false -> PhoneMessages.`phoneComputerNotAnswering`()
                            null -> PhoneMessages.`phoneComputerLooking`()
                        },
                        style = PhoneFonts.micro, color = palette.secondary,
                    )
                }
                Icon(PhoneIcons.chevronRight, contentDescription = null, tint = palette.muted, modifier = Modifier.size(16.dp))
            }
        }
        Row(
            Modifier.fillMaxWidth().clip(RoundedCornerShape(PhoneTheme.cardRadius)).background(palette.raised).border(1.dp, palette.line, RoundedCornerShape(PhoneTheme.cardRadius))
                .clickable(role = Role.Button, onClick = home::addAnother).padding(PhoneTheme.space3).testTag("add-computer"),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(PhoneIcons.computer, contentDescription = null, tint = palette.accent, modifier = Modifier.size(22.dp))
            Spacer(Modifier.size(PhoneTheme.space3))
            Column(Modifier.weight(1f)) {
                Text(PhoneMessages.`phoneComputerAddTitle`(), style = PhoneFonts.headline, color = palette.text)
                Text(PhoneMessages.`phoneComputerAddLine`(), style = PhoneFonts.micro, color = palette.secondary)
            }
        }
    }
}

/** The computer shown, its reach and address, and Leave or Forget behind one question; Settings shows it too. */
@Composable
internal fun ComputerPanel(home: PhoneHome, session: PhoneSession) {
    if (session.isSample) { SamplePanel(home); return }
    val palette = LocalPalette.current
    val mac by session.mac.collectAsState()
    val reach by session.reach.collectAsState()
    var asking by remember { mutableStateOf(false) }
    var refused by remember { mutableStateOf<String?>(null) }
    val inReach = reach == PhoneReach.InReach
    Column(Modifier.fillMaxWidth()) {
            Row(
                Modifier.fillMaxWidth().background(palette.raised, RoundedCornerShape(PhoneTheme.cardRadius)).border(1.dp, palette.line, RoundedCornerShape(PhoneTheme.cardRadius))
                    .padding(PhoneTheme.space3).testTag("computer-row"),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(PhoneIcons.computer, contentDescription = null, tint = palette.text, modifier = Modifier.size(22.dp))
                Spacer(Modifier.size(PhoneTheme.space3))
                Column(Modifier.weight(1f)) {
                    Text(mac.name, style = PhoneFonts.headline, color = palette.text, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(PhoneMessages.`phoneComputerCurrentConnection`(), style = PhoneFonts.caption, color = palette.secondary)
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(Modifier.size(7.dp).background(if (inReach) palette.ok else palette.warning, CircleShape))
                        Spacer(Modifier.size(6.dp))
                        Text(
                            if (inReach) PhoneMessages.`phoneReachLive`() else PhoneMessages.`phoneReachOutOfReach`(),
                            style = PhoneFonts.micro, color = palette.text,
                        )
                        Spacer(Modifier.size(PhoneTheme.space2))
                        Text(mac.addresses.firstOrNull().orEmpty(), style = PhoneFonts.micro, color = palette.muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
                PhoneButton(
                    if (inReach) PhoneMessages.`phoneComputerLeaveShort`() else PhoneMessages.`phoneComputerForgetShort`(),
                    tag = "computer-leave",
                ) { asking = true }
            }
            refused?.let { Text(it, style = PhoneFonts.callout, color = palette.warning, modifier = Modifier.padding(top = PhoneTheme.space2)) }
        OtherComputers(home)
    }
    if (asking) {
        AlertDialog(
            onDismissRequest = { asking = false },
            containerColor = palette.panel,
            title = {
                Text(
                    if (inReach) PhoneMessages.`phoneComputerLeaveAsk`(`computer` = mac.name) else PhoneMessages.`phoneComputerForgetAsk`(),
                    style = PhoneFonts.headline, color = palette.text,
                )
            },
            text = {
                Text(
                    if (inReach) PhoneMessages.`phoneComputerLeaveWarning`() else PhoneMessages.`phoneComputerForgetWarning`(),
                    style = PhoneFonts.callout, color = palette.secondary,
                )
            },
            dismissButton = { PhoneButton(PhoneMessages.`phoneComputerKeep`()) { asking = false } },
            confirmButton = {
                PhoneButton(
                    if (inReach) PhoneMessages.`phoneComputerLeaveConfirm`() else PhoneMessages.`phoneComputerForgetConfirm`(),
                    danger = true, tag = "computer-leave-confirm",
                ) {
                    asking = false
                    if (inReach) home.leave { refused = it } else home.forget { refused = it }
                }
            },
        )
    }
}
