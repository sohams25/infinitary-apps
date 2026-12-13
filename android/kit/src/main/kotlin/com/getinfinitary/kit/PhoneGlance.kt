package com.getinfinitary.kit

import kotlinx.serialization.Serializable
import java.net.URI
import java.net.URLDecoder
import java.net.URLEncoder
import kotlin.math.max

/**
 * What the Home Screen widget draws (docs/android.md, "The Home Screen widget"), the iPhone's `PhoneGlance`. It holds only
 * what Home already shows: the computer shown, when its facts were true, the two totals the project filter gives, how
 * many cards Home holds open, up to four of them and up to three working tasks, and the colors the app draws in. The app
 * writes it; the widget holds no connection and changes nothing.
 */
@Serializable
data class PhoneGlance(
    /** The record's shape; a reader skips a record of another shape and draws none. */
    val v: Int,
    /** The computer the app shows, or null once the phone has joined none (or left the last one), when the widget says to open Infinitary. */
    val computer: Computer?,
    /** When these facts were true, in milliseconds since 1970. */
    val at: Long,
    /** `PhoneProjectFocus.pills(board)`'s totals: every project on the computer shown. */
    val waiting: Int,
    val working: Int,
    /**
     * How many cards Home holds open, minimized ones left out: the widget's "+N more" counts from it, since a task can
     * wait with more than one card and the first mate's notes wait with no task.
     */
    val open: Int,
    /** The open stack in Home's order, at most [CARD_LIMIT]. */
    val cards: List<Card>,
    /** Working tasks, at most [TASK_LIMIT]. */
    val tasks: List<Task>,
    /** The app's colors in each base, so the widget wears the phone's theme; null draws the built-in look. */
    val colors: Colors? = null,
) {
    @Serializable data class Computer(val pin: String, val name: String)

    @Serializable
    data class Card(
        val id: String,
        val task: String?,
        /** The card's task key, such as WEB-212. */
        val key: String?,
        val title: String,
        val ask: Ask,
        /** The name of its task's project. */
        val project: String?,
    )

    /** What a card asks, as a code the widget words. */
    enum class Ask { merge, decision, note }

    @Serializable data class Task(val id: String, val key: String, val title: String)

    @Serializable data class Colors(val dark: Palette, val light: Palette)

    /** The handful of the app's colors the widget draws with, each `#rrggbbaa`. */
    @Serializable
    data class Palette(
        val background: String, val surface: String, val line: String, val text: String, val secondary: String,
        val muted: String, val accent: String, val hot: String, val wire: String, val wireDim: String,
    )

    /** The cards a size draws and how many more Home holds open beyond them. */
    data class Shown(val cards: List<Card>, val more: Int)

    /** Cards are listed while any task waits or any card is open, such as a first mate's note that waits with no task. */
    val listsCards: Boolean get() = waiting > 0 || cards.isNotEmpty()

    fun shown(limit: Int): Shown = cards.take(limit).let { Shown(it, max(0, open - it.size)) }

    fun encode(): String = PhoneJson.format.encodeToString(serializer(), this)

    companion object {
        const val VERSION = 1
        const val CARD_LIMIT = 4
        const val TASK_LIMIT = 3

        /** The record read back, or null when it is damaged or of another shape. */
        fun decode(text: String): PhoneGlance? =
            runCatching { PhoneJson.format.decodeFromString(serializer(), text) }.getOrNull()?.takeIf { it.v == VERSION }

        /**
         * The record for `computer` from its board and Home's stage (`stage`, the open stack in Home's order). The counts
         * are `PhoneProjectFocus.pills(board)`'s totals, every project on the computer whatever the phone's project focus,
         * so they match the Filter's All projects; the cards are the stage's, and cards their author ended too are left
         * out: Home keeps such a card until it is put aside, but it waits on nothing of the captain's
         * (`PhoneConversation.waiting`). The working tasks are the ones the working count counts, working now by their
         * row's ember mark (`PhoneProjectFocus.light`), the most recently written first: an idle one, a checks wait
         * included, and one resting at Working's end, waiting on others or put off by you, are left out of both.
         */
        fun of(computer: Computer, board: PhoneBoard, stage: List<PhoneCard>, at: Long, colors: Colors?): PhoneGlance {
            val pills = PhoneProjectFocus.pills(board)
            val tasks = board.tasks.associateBy { it.id }
            val projects = board.projects.associate { it.id to it.name }
            val waiting = stage.filter { it.value["ended"].isNull }
            val cards = waiting.take(CARD_LIMIT).map { card ->
                val task = card.taskId?.let(tasks::get)
                Card(card.id, card.taskId, task?.key, card.title, ask(card), task?.let { projects[it.projectId] })
            }
            // A stable sort: tasks written at the same moment keep the board's order, so the widget's rows hold still between writes.
            val working = board.tasks.filter { PhoneProjectFocus.light(it) == PhoneProjectFocus.Light.now }
                .sortedByDescending { it.updatedAt ?: it.createdAt }
                .take(TASK_LIMIT).map { Task(it.id, it.key, it.title) }
            return PhoneGlance(VERSION, computer, at, pills.waiting, pills.working, waiting.size, cards, working, colors)
        }

        /** A record for a phone that shows no computer: nothing waits, nothing works, nothing is named. */
        fun none(at: Long, colors: Colors?): PhoneGlance = PhoneGlance(VERSION, null, at, 0, 0, 0, emptyList(), emptyList(), colors)

        /** What a card asks: a merge, a choice among its buttons, or nothing but to be read. */
        internal fun ask(card: PhoneCard): Ask = when {
            card.actions.any { it["effect"]["kind"].text == "merge" } -> Ask.merge
            card.actions.isEmpty() -> Ask.note
            else -> Ask.decision
        }
    }
}

/** Where the widget's taps lead (docs/android.md, "The Home Screen widget"). Each link carries ids only, never a title, and the app opens it. */
sealed interface PhoneGlanceLink {
    /** A waiting card on the computer named, opened on Home as a notification's tap opens it. */
    data class Card(val id: String, val computer: String) : PhoneGlanceLink

    /** A working task's record in Tasks, on the computer named. */
    data class Task(val id: String, val computer: String) : PhoneGlanceLink

    /** Home, with the message box ready to type. */
    data object Message : PhoneGlanceLink

    /** Home. */
    data object Home : PhoneGlanceLink

    val url: String
        get() = when (this) {
            is Card -> "$PREFIX/card/${escaped(id)}?computer=${escaped(computer)}"
            is Task -> "$PREFIX/task/${escaped(id)}?computer=${escaped(computer)}"
            Message -> "$PREFIX/message"
            Home -> "$PREFIX/home"
        }

    companion object {
        private const val PREFIX = "infinitary://open" // i18n-exempt: the link's scheme and host, never shown

        /** The link a URL names, or null for any other URL, such as a join link. */
        fun parse(url: String): PhoneGlanceLink? {
            val uri = runCatching { URI(url) }.getOrNull() ?: return null
            if (uri.scheme != "infinitary" || uri.host != "open") return null
            val path = uri.rawPath.orEmpty().split('/').filter { it.isNotEmpty() }
            val computer = uri.rawQuery.orEmpty().split('&').firstOrNull { it.startsWith("computer=") }
                ?.let { unescaped(it.removePrefix("computer=")) }?.takeIf { it.isNotEmpty() }
            return when {
                path.size == 2 && path[0] == "card" -> Card(unescaped(path[1]) ?: return null, computer ?: return null)
                path.size == 2 && path[0] == "task" -> Task(unescaped(path[1]) ?: return null, computer ?: return null)
                path == listOf("message") -> Message
                path == listOf("home") -> Home
                else -> null
            }
        }

        private fun escaped(text: String): String = URLEncoder.encode(text, Charsets.UTF_8).replace("+", "%20")

        private fun unescaped(text: String): String? =
            runCatching { URLDecoder.decode(text.replace("+", "%2B"), Charsets.UTF_8) }.getOrNull()
    }
}
