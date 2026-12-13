package com.getinfinitary.app

import android.content.Context
import android.content.Intent
import android.os.Build
import android.text.format.DateFormat
import android.text.format.DateUtils
import android.view.WindowManager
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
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
import androidx.compose.runtime.mutableStateMapOf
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
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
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
import com.getinfinitary.kit.PhoneJson
import com.getinfinitary.kit.PhoneMessages
import com.getinfinitary.kit.PhoneReach
import com.getinfinitary.kit.PhoneSession
import com.getinfinitary.kit.PhoneSwipeCardState
import com.getinfinitary.kit.PhoneSwipeDecision
import com.getinfinitary.kit.PhoneSwipeTapDirection
import com.getinfinitary.kit.flag
import com.getinfinitary.kit.get
import com.getinfinitary.kit.list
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
) {
    // An empty stage is the crew's: the scene draws under the whole window and this frame lines it up (`CrewStage`).
    // While composed the stage counts the crew as seen (`CharacterReactions.shown`), so a Home kept under another tab drops it.
    val crew: @Composable (Modifier) -> Unit = { frame -> if (LocalHomeShown.current) CrewStage(session, scene, focus, frame.fillMaxWidth()) }
    if (stage.isEmpty()) crew(modifier)
    else CardRow(session, stage, bodies, paging, swipeToDecide, shared, crew, modifier)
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
 * One card: the Mac's raised surface with its head, its body in a sandboxed WebView, its choices, the reply row and the
 * thread. A choice, a reply and putting the card aside show at the tap; a refusal takes them back with the computer's words.
 */
@Composable
internal fun CardPage(session: PhoneSession, card: PhoneCard, shown: Boolean, keepsBody: Boolean, bodies: MutableMap<String, Int>, deck: DeckBridge? = null) {
    val palette = LocalPalette.current
    val dark = LocalDark.current
    val colorTheme = LocalColorTheme.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val drafts: PhoneCardDrafts = session.drafts
    val words by drafts.words.collectAsState()
    val threads by session.threads.collectAsState()
    var height by remember { mutableIntStateOf(0) }
    var reading by remember { mutableStateOf<JsonElement?>(null) }
    var busy by remember { mutableStateOf(false) }
    // A picture, diagram, recording or proof log the body asked to open.
    var presentation by remember { mutableStateOf<JsonElement?>(null) }
    // A part of the body, such as the map, opened live in its cover where it stood; the body it hands its place back to.
    var expansion by remember { mutableStateOf<PhoneCardPlace?>(null) }
    val drawnBody = remember { AtomicReference<CardBody?>() }
    val density = LocalDensity.current.density
    // The body's height reaches Home's frost in the same change that grows the WebView, so no frame draws a body
    // taller than the GPU's largest texture under the frost.
    val bodyDrawn: (Int) -> Unit = { bodies[card.id] = (it * density).toInt(); height = it }
    val drawsBody = keepsBody && CardBody.supported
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
    val refusal by session.changesOff.collectAsState()

    val inReach = session.reach.collectAsState().value == PhoneReach.InReach
    // Its sound clip stops when the card leaves the front, ends or goes.
    LaunchedEffect(shown, card.isPast) { if (!shown || card.isPast) CardSound.stop(card.id) }
    DisposableEffect(card.id) { onDispose { CardSound.stop(card.id) } }
    // As on the iPhone, a card shown while out of reach reads its thread and is marked seen once the computer is back;
    // it is read only once its body has drawn, so a card the row passes before then is not.
    val drawn = height > 0 || !drawsBody
    LaunchedEffect(shown, inReach, drawn) {
        if (!shown || !inReach || !drawn) return@LaunchedEffect
        session.markSeen(card)
        runCatching { session.readThread(card.id) }
    }

    fun submission(): JsonElement = card.submission(reading, fresh = reading != null)

    fun answers(): List<JsonElement> {
        val read = reading?.get("answers").list.filter { it["name"].text != PhoneCardWords.anythingElse }
            .map { if (session.homeReadsSkips || it !is JsonObject) it else JsonObject(it - "skipped") }
        return if (reply.isEmpty()) read else read + PhoneJson.obj(
            "name" to JsonPrimitive(PhoneCardWords.anythingElse), "values" to JsonArray(emptyList()),
            "changed" to JsonPrimitive(true), "written" to JsonPrimitive(reply),
        )
    }

    /** The send a throw, a menu pick or a tap on this footer button makes; null when the card says why it cannot go yet. */
    fun prepare(target: SwipeTarget): PreparedSend? = when (target) {
        is SwipeTarget.Action -> {
            val id = target.action["id"].text
            if (id == null) null
            else if (target.action["default"].flag && card.waitsOnAnswers(reading)) {
                session.say(PhoneMessages.`phoneCardsAnswerRequiredFirst`(), card.id); null
            } else PreparedSend(
                card.id, target.label, PhoneIntent.Kind.Choose(card.id, card.lifecycleId, card.offerId), PhoneCardRequest.`act`,
                listOf(JsonPrimitive(card.id), JsonPrimitive(id), JsonPrimitive("chrome"), PhoneJson.obj("answers" to JsonArray(answers())), submission()),
                words = reply, clearsDraft = true,
            )
        }
        is SwipeTarget.NoteDone -> {
            val args = mutableListOf<JsonElement>(JsonPrimitive(card.id), submission())
            if (reply.isNotEmpty()) args += PhoneJson.obj("answers" to JsonArray(listOf(PhoneJson.obj(
                "name" to JsonPrimitive(PhoneCardWords.anythingElse), "values" to JsonArray(emptyList()),
                "changed" to JsonPrimitive(true), "written" to JsonPrimitive(reply),
            ))))
            PreparedSend(card.id, target.label, PhoneIntent.Kind.Close(card.id, card.lifecycleId, card.offerId), PhoneCardRequest.`noteDone`, args, reply, clearsDraft = true)
        }
        is SwipeTarget.PutAside -> PreparedSend(
            card.id, target.label, PhoneIntent.Kind.PutAside(card.id, card.lifecycleId, card.offerId), PhoneCardRequest.`minimize`,
            listOf(JsonPrimitive(card.id), JsonPrimitive(true)), words = "", clearsDraft = false,
        )
    }

    /**
     * Sends a tap's press the way the session shows it at once. With Swipe to decide on, the shown card flies off the deck
     * first, and a flight that Undo, a chevron, the menu or a close took over sends nothing; the tap's press goes on the
     * session's own scope, since the card leaves this page at the tap.
     */
    fun dispatch(prepared: PreparedSend, fly: PhoneSwipeTapDirection?) {
        busy = true
        session.launch {
            try {
                val flyOff = deck?.tapFlyOff
                val flew = if (fly != null && flyOff != null) withContext(Dispatchers.Main) { flyOff(card.id, fly) } else true
                if (flew) {
                    CharacterReactions.pressed(card.id)
                    try {
                        change(prepared.intent, prepared.channel, prepared.args,
                            restore = if (prepared.clearsDraft) { { drafts.type(card.id, prepared.words) } } else null, taps = true)
                        if (prepared.clearsDraft) drafts.type(card.id, "")
                    } catch (_: Exception) {
                        // The session took the card back and said why.
                    }
                }
            } finally {
                withContext(Dispatchers.Main) { busy = false; deck?.tapSettled?.invoke(card.id) }
            }
        }
    }

    fun choose(action: JsonElement) {
        deck?.flushBeforeTap?.invoke()
        // A choice that happens on the computer is never sent from here, a tap or a menu pick.
        if (PhoneSwipeDecision.onMac(action, card)) { session.say(PhoneMessages.`phoneCardsDoThisOn`(`computer` = session.mac.value.name), card.id); return }
        val id = action["id"].text ?: return
        if (PhoneCard.isCritique(action)) {
            // A plan's Critique answers nothing: it goes with no choice intent, so the card stays up and the computer redraws it in place.
            if (action["default"].flag && card.waitsOnAnswers(reading)) { session.say(PhoneMessages.`phoneCardsAnswerRequiredFirst`(), card.id); return }
            busy = true
            val args = listOf(JsonPrimitive(card.id), JsonPrimitive(id), JsonPrimitive("chrome"), PhoneJson.obj("answers" to JsonArray(answers())), submission())
            CharacterReactions.pressed(card.id)
            session.launch {
                try { pressInPlace(PhoneCardRequest.`act`, args, card.id, taps = true); drafts.type(card.id, "") }
                catch (_: Exception) {} finally { busy = false }
            }
            return
        }
        val prepared = prepare(SwipeTarget.Action(action, card.label(action) ?: PhoneMessages.`phoneCardsChooseFallback`())) ?: return
        dispatch(prepared, PhoneSwipeDecision.tapDirection(action, card))
    }

    /** A live note's one button, Done or Got it: words in the reply go with it, as on the iPhone. */
    fun noteDone() {
        deck?.flushBeforeTap?.invoke()
        val label = card.value["noteDone"]["label"].text ?: PhoneMessages.`phoneCardsChooseFallback`()
        prepare(SwipeTarget.NoteDone(label))?.let { dispatch(it, PhoneSwipeTapDirection.TowardMain) }
    }

    fun send() {
        val text = reply.trim()
        if (!PhoneCard.canSendReply(text)) return
        val before = PhoneIntentLedger.captainMessages(threads[card.id])
        drafts.type(card.id, "")
        session.launch {
            runCatching {
                session.change(
                    PhoneIntent.Kind.Reply(card.id, text, before), PhoneCardRequest.`reply`,
                    listOf(JsonPrimitive(card.id), PhoneJson.obj("text" to JsonPrimitive(text), "answers" to JsonArray(answers())),
                        submission(), JsonPrimitive(false)),
                    restore = { drafts.type(card.id, text) }, taps = true,
                )
            }
        }
    }

    fun putAside() {
        deck?.flushBeforeTap?.invoke()
        prepare(SwipeTarget.PutAside(card.value["corner"]["label"].text ?: PhoneMessages.`cardLeaveAside`()))?.let { dispatch(it, PhoneSwipeTapDirection.Downward) }
    }

    // The deck reads this page's live state, gets the exact send a tap would make, and steps to the unanswered question.
    val scroll = rememberScrollState()
    if (deck != null) SideEffect {
        deck.cardId = card.id
        deck.readState = {
            PhoneSwipeCardState(
                canChange = session.canChange, changing = busy, revealed = drawn,
                requiredUnanswered = card.waitsOnAnswers(reading),
            )
        }
        deck.stepToUnanswered = { scope.launch { scroll.animateScrollTo(0) } }
        deck.prepareSend = ::prepare
        deck.runDirectAction = ::choose
    }

    Column(Modifier.fillMaxSize().cardSurface(dark, palette).verticalScroll(scroll).testTag("card-${card.id}")) {
        Box(Modifier.fillMaxWidth().height(PhoneTheme.cardEdgeHeight(dark)).background(PhoneTheme.cardEdge(dark)))
        Row(Modifier.fillMaxWidth().padding(start = PhoneTheme.space4, end = PhoneTheme.space2, top = PhoneTheme.space3), verticalAlignment = Alignment.Top) {
            Column(Modifier.weight(1f).padding(top = 6.dp)) {
                card.value["taskKey"].text?.let { Text(it, style = PhoneFonts.micro, color = palette.secondary) }
                Text(card.title, style = PhoneFonts.headline, color = palette.text, modifier = Modifier.testTag("card-title"))
            }
            // The card's one leave control: it puts the card aside, waiting on its task's row.
            IconButton(onClick = ::putAside, enabled = refusal == null, modifier = Modifier.size(48.dp).testTag("card-aside")
                .semantics { contentDescription = PhoneMessages.`phoneRecordCardAside`() }) {
                Icon(PhoneIcons.minus, contentDescription = null, tint = palette.secondary, modifier = Modifier.size(18.dp))
            }
        }
        val bodyHeight = if (height > 0) height.dp else 48.dp
        // A revision keeps the card's id, and the body is built with the card it mounts and the offer its own choices
        // send. The computer gives a card a new offer whenever anything it shows changes, so a new offer, lifecycle,
        // ending or marks build the body again; the drafts' fill carries the answers already given across.
        // A card past the cap holds its body's last height with no page, so the row keeps its place without a WebView.
        if (!keepsBody) Box(Modifier.fillMaxWidth().height(bodyHeight).testTag("card-body-held"))
        else if (CardBody.supported) key(card.offerId, card.lifecycleId, card.body, card.actions, card.isPast, card.value["changes"], dark, colorTheme) { AndroidView(
            modifier = Modifier.fillMaxWidth().height(bodyHeight).padding(horizontal = PhoneTheme.space4)
                // "N new" counts a card read only once its body has drawn, so a journey tells a drawn body from one still loading.
                .testTag(if (height > 0) "card-body" else "card-body-drawing"),
            factory = { viewContext ->
                CardBody(viewContext, card, dark, colorTheme, drafts.fill(card.id), object : CardBody.Events {
                    override fun drawn(height: Int) { bodyDrawn(height) }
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
                    override suspend fun action(id: String, value: JsonElement): JsonElement {
                        CharacterReactions.pressed(card.id)
                        return session.change(
                            PhoneIntent.Kind.Choose(card.id, card.lifecycleId, card.offerId), PhoneCardRequest.`act`,
                            listOf(JsonPrimitive(card.id), JsonPrimitive(id), JsonPrimitive("frame"), value, submission()),
                        )
                    }
                }, scope, CardBody.assets(viewContext, session)).also { body ->
                    // Every body of a live card writes its answers to the card's draft and takes another screen's picks.
                    if (!card.isPast) body.detach = drafts.attach(card.id) { body.fill(it) }
                    drawnBody.set(body)
                }
            },
            onRelease = { drawnBody.compareAndSet(it, null); it.detach?.invoke(); it.close() },
        ) }
        if (!card.isPast && CardSound.clip?.cardId == card.id) CardSoundStrip()
        CardChoices(card, reading, enabled = !busy && refusal == null, onChoose = ::choose, onNoteDone = ::noteDone)
        ReplyRow(reply, refusal, onType = { drafts.type(card.id, it) }, onSend = ::send)
        threads[card.id]?.let { Thread(it) }
        Spacer(Modifier.height(PhoneTheme.space3))
    }
    presentation?.let { CardPresentation(it, session) { presentation = null } }
    expansion?.let { opened ->
        CardDiagramCover(card, opened, session) { place ->
            expansion = null
            place?.let { drawnBody.get()?.handBack(it) }
        }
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
 * The card's foot: its choices, or a live note's one button. The default is drawn muted while the body's reading counts
 * a required question with no answer, the same rule its press checks, as on the iPhone.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun CardChoices(card: PhoneCard, reading: JsonElement?, enabled: Boolean, onChoose: (JsonElement) -> Unit, onNoteDone: () -> Unit) {
    val actions = card.actions
    val noteLabel = card.value["noteDone"]["label"].text.takeIf { actions.isEmpty() && !card.isPast }
    if (actions.isEmpty() && noteLabel == null) return
    val waits = card.waitsOnAnswers(reading)
    // Choices that do not fit one line wrap onto the next, each line at the trailing edge, as the iPhone's row does.
    FlowRow(
        Modifier.fillMaxWidth().padding(horizontal = PhoneTheme.space3, vertical = PhoneTheme.space2),
        horizontalArrangement = Arrangement.spacedBy(PhoneTheme.space2, Alignment.End),
    ) {
        noteLabel?.let { label -> PhoneButton(label, primary = true, enabled = enabled, tag = "note-done", onClick = onNoteDone) }
        // The default goes last, at the trailing edge.
        for (action in actions.sortedBy { it["default"].flag }) {
            val default = action["default"].flag
            PhoneButton(
                action["label"].text ?: PhoneMessages.`phoneCardsChooseFallback`(),
                primary = default, danger = action["danger"].flag, muted = default && waits,
                enabled = enabled, tag = "card-action-${action["id"].text}",
            ) { onChoose(action) }
        }
    }
}

/** The reply row: one capsule with the send circle inside at its trailing edge, muted until it holds words. */
@Composable
private fun ReplyRow(words: String, refusal: String?, onType: (String) -> Unit, onSend: () -> Unit) {
    val palette = LocalPalette.current
    Column(Modifier.fillMaxWidth().padding(horizontal = PhoneTheme.space3)) {
        Box(Modifier.alpha(if (refusal == null) 1f else 0.5f)) {
            PhoneField(
                words, onType, PhoneMessages.`cardReplyHint`(), tag = "card-reply", enabled = refusal == null, shape = RoundedCornerShape(22.dp),
                modifier = Modifier.padding(end = 0.dp),
            )
            IconButton(
                onClick = onSend, enabled = refusal == null && words.isNotBlank(),
                modifier = Modifier.align(Alignment.CenterEnd).size(48.dp).testTag("card-send")
                    .semantics { contentDescription = PhoneMessages.`phoneCardsSendReply`() },
            ) {
                Box(
                    Modifier.size(32.dp).background(if (words.isNotBlank()) palette.accent else palette.line, CircleShape),
                    contentAlignment = Alignment.Center,
                ) { Icon(PhoneIcons.send, contentDescription = null, tint = if (words.isNotBlank()) palette.onAccent else palette.muted, modifier = Modifier.size(16.dp)) }
            }
        }
        refusal?.let { Text(it, style = PhoneFonts.caption, color = palette.secondary, modifier = Modifier.padding(top = 4.dp).testTag("changes-off")) }
    }
}

/** The card's thread: the person's words at the trailing side, marked Sending until the computer's thread carries them. */
@Composable
private fun Thread(thread: JsonElement) {
    val palette = LocalPalette.current
    val messages = thread["messages"].list
    if (messages.isEmpty()) return
    Column(Modifier.fillMaxWidth().padding(horizontal = PhoneTheme.space4, vertical = PhoneTheme.space2).testTag("card-thread")) {
        Text(PhoneMessages.`cardThreadLabel`(), style = PhoneFonts.micro, color = palette.secondary)
        for (message in messages) {
            val mine = message["who"].text == "captain"
            val text = message["text"].text ?: continue
            Column(Modifier.fillMaxWidth().padding(top = PhoneTheme.space2), horizontalAlignment = if (mine) Alignment.End else Alignment.Start) {
                Text(
                    text, style = PhoneFonts.callout, color = palette.text,
                    modifier = Modifier.widthIn(max = 420.dp)
                        .background(if (mine) palette.accentDim else palette.panel, RoundedCornerShape(PhoneTheme.controlRadius))
                        .padding(horizontal = PhoneTheme.space3, vertical = PhoneTheme.space2),
                )
                if (message["sending"].flag) Text(PhoneMessages.`phoneCommonSending`(), style = PhoneFonts.micro, color = palette.muted)
            }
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
