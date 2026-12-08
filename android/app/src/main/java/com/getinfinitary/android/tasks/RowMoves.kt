package com.getinfinitary.android.tasks

import com.getinfinitary.android.R

/**
 * The Mac's moves on one task, as its task board offers them on a tile's menu and its Tasks panel on a row at rest -
 * `boardMenuOf`, `boardMoveOf`, `dropAskOf` (src/panels/now/boardMoves.ts), `rowStartOf` and `rowControlsOf`
 * (src/panels/now/rows.ts) - and the long press that offers both, as the iPhone's `PhoneRowMoves` reads them. Every move
 * is one the record's own rule allows (the row's `moves`), the host checks it again when it runs, and an entry that
 * cannot run keeps the Mac's reason.
 */
object RowMoves {
    /** The board's lane a task's tile sits in: its Tasks group, Dropped for dropped work, or an earlier search match. */
    enum class Lane(val id: String) { Waiting("waiting"), Working("working"), Queued("queued"), Backlog("backlog"), Landed("landed"), Dropped("dropped"), Earlier("earlier") }

    /** Where a move sends the task: a lane, or the Drop task tray. */
    enum class Target(val id: String) {
        Waiting("waiting"), Working("working"), Queued("queued"), Backlog("backlog"), Landed("landed"), Drop("drop");

        companion object {
            fun byId(id: String): Target? = entries.firstOrNull { it.id == id }
        }
    }

    /** What a move does: nothing, a refusal with its reason, a move written at once, a move that asks once, or the completion card brought forward. */
    sealed interface Move {
        data class None(val text: String) : Move
        data class Refused(val text: String) : Move
        /** `op` is the computer's own move, run on `inf:task:run`; `done` is said once it ran. */
        data class Now(val op: String, val text: String, val done: String) : Move
        /** `confirm` names the button that runs `op` after `sentence` asks. */
        data class Ask(val op: String, val sentence: String, val confirm: String) : Move
        data class Card(val cardId: String, val text: String) : Move
    }

    /**
     * One entry of the menu: its name, what it does or why it cannot, and the move it makes. `RowStart` is the Tasks panel
     * row's own Start, which the long press offers in the board's Start now's place.
     */
    data class Entry(val id: Id, val label: String, val detail: String?, val disabled: Boolean, val danger: Boolean, val target: Target?) {
        enum class Id(val id: String) {
            Open("open"), Card("card"), Pin("pin"), Continue("continue"), Queue("queue"), Unqueue("unqueue"), Start("start"), Drop("drop"), RowStart("rowStart"),
        }
    }

    sealed interface Item {
        data class Of(val entry: Entry) : Item
        /** The line before Drop task. */
        data object Separator : Item

        val id: Entry.Id? get() = (this as? Of)?.entry?.id
    }

    /** The lane a task's own state puts it in (`boardLaneOf`); null for a closed task that is not work. */
    fun lane(task: BoardTask): Lane? {
        if (task.status == "dropped") return if (task.kind == "work") Lane.Dropped else null
        return task.group?.let { group -> Lane.entries.first { it.id == group.id } }
    }

    /** Done and Dropped tiles never move. */
    fun movable(lane: Lane): Boolean = lane != Lane.Landed && lane != Lane.Dropped

    fun openLabel(words: Words): String = words(R.string.phoneRowMoveOpenRecord)

    /** A row with no task behind it, only a card put aside (`isCardOnly`): nothing to open, move or pin. */
    private fun cardOnly(task: BoardTask) = task.key.isEmpty() && task.minimizedCardId != null
    private fun openEntry(words: Words) = Entry(Entry.Id.Open, openLabel(words), null, disabled = false, danger = false, target = null)
    private fun cardEntry(words: Words) = Entry(Entry.Id.Card, words(R.string.phoneRowMoveShowCard), null, disabled = false, danger = false, target = null)

    /** Pin keeps the task at the top of Tasks, whatever its state; Unpin lists it under its state again. */
    private fun pinEntry(words: Words, pinned: Boolean) =
        if (pinned) Entry(Entry.Id.Pin, words(R.string.taskPinUnpin), words(R.string.nowPanelBoardUnpinDetail), disabled = false, danger = false, target = null)
        else Entry(Entry.Id.Pin, words(R.string.taskPinPin), words(R.string.nowPanelBoardPinDetail), disabled = false, danger = false, target = null)

    /** "INF-3", "INF-3 and INF-4", "INF-3, INF-4 and INF-5". */
    fun keyList(words: Words, keys: List<String>): String {
        if (keys.size < 2) return keys.firstOrNull() ?: words(R.string.phoneRowMoveAnotherTask)
        return words(R.string.phoneRowMoveKeyList, "last" to keys.last(), "rest" to keys.dropLast(1).joinToString(", "))
    }

    private fun blocked(task: BoardTask) = task.flags?.blocked == true || task.blockedBy.isNotEmpty()
    private fun hasParts(task: BoardTask) = (task.children?.total ?: 0) > 0
    /** The task's completion card while it is up: its waiting card settles with a merge (`moveContextOf`). */
    private fun completionCard(task: BoardTask) = if (task.waitingCardMerges == true) task.waitingCardId else null

    /** What moving `task`, in `from`, to `target` does (`boardMoveOf`). */
    fun move(words: Words, task: BoardTask, from: Lane, target: Target): Move {
        val key = task.key
        if (!movable(from)) return Move.Refused(words(R.string.phoneRowMoveClosedStays))
        if (target.id == from.id) return Move.None(words(R.string.phoneRowMoveAlreadyHere))
        if (target == Target.Waiting) return Move.Refused(words(R.string.phoneRowMoveWaitingNeedsDecision))
        if (target == Target.Drop) return dropMove(words, task)
        if (target == Target.Landed) {
            return completionCard(task)?.let { Move.Card(it, words(R.string.phoneRowMoveBringsMergeCard)) }
                ?: Move.Refused(words(R.string.phoneRowMoveNoMergeCard))
        }
        if (from == Lane.Waiting) {
            return Move.Refused(words(if (task.waitingCardId != null) R.string.phoneRowMoveAnswerCardFirst else R.string.phoneRowMoveWaitsForYou))
        }
        if (from == Lane.Queued && TaskFacts.status(words, task).mark == "starting") return Move.Refused(words(R.string.phoneRowMoveIsStarting))
        if (task.status == "active") return startedMove(words, task, from, target)
        if (from == Lane.Working || !TaskRecordRules.unstartedWork(task)) return Move.Refused(words(R.string.phoneRowMoveAlreadyStarted))
        val waitsOn = keyList(words, task.blockedBy)
        if (target == Target.Backlog) {
            return if (hasParts(task)) Move.Refused(words(R.string.phoneRowMovePartsMove))
            else Move.Now("unqueue-task", words(R.string.phoneRowMoveBacklogText), words(R.string.phoneRowMoveBacklogDone, "key" to key))
        }
        if (target == Target.Queued) {
            if (hasParts(task)) return Move.Refused(words(R.string.phoneRowMovePartsQueue))
            if (blocked(task)) {
                return Move.Now("queue-task", words(R.string.phoneRowMoveQueuedBlockedText, "waitsOn" to waitsOn),
                    words(R.string.phoneRowMoveQueuedBlockedDone, "key" to key, "waitsOn" to waitsOn))
            }
            if (task.flags?.held == true) {
                return Move.Now("queue-task", words(R.string.phoneRowMoveQueuedHeldText), words(R.string.phoneRowMoveQueuedHeldDone, "key" to key))
            }
            return Move.Ask("queue-task", words(R.string.phoneRowMoveQueueAsk, "key" to key), words(R.string.nowPanelBoardQueueLabel))
        }
        // Working: the record's Start.
        if (blocked(task)) return Move.Refused(words.count(R.plurals.phoneRowMoveMustFinishFirst, maxOf(1, task.blockedBy.size), "waitsOn" to waitsOn))
        if (task.flags?.held == true) return Move.Refused(words(R.string.phoneRowMoveHeldNoDrag))
        if (hasParts(task)) return Move.Refused(words(R.string.phoneRowMovePartsStart))
        if (task.startPolicy == "when-ready") return Move.Refused(words(R.string.phoneRowMoveAlreadyQueued))
        return Move.Ask("start-task", words(R.string.phoneRowMoveStartAsk, "key" to key), words(R.string.nowPanelBoardStartLabel))
    }

    /** Started work: Backlog stops its turn and keeps its work, at once; from the backlog, Working is Start, which asks once. Queued never takes started work. */
    private fun startedMove(words: Words, task: BoardTask, from: Lane, target: Target): Move {
        val key = task.key
        if (target == Target.Backlog) {
            task.moves?.get("unqueue-task")?.let { if (!it.ok) return Move.Refused(it.text ?: "") }
            return Move.Now("unqueue-task", words(R.string.nowPanelBoardStartedBacklogText), words(R.string.phoneRowMoveStartedBacklogDone, "key" to key))
        }
        if (target == Target.Working && from == Lane.Backlog) {
            return Move.Ask("start-task", words(R.string.phoneRowMoveStartAgainAsk, "key" to key), words(R.string.nowPanelBoardStartLabel))
        }
        return Move.Refused(words(if (from == Lane.Backlog) R.string.phoneRowMoveAlreadyStartedBacklog else R.string.phoneRowMoveAlreadyStarted))
    }

    /** The Drop task tray: the record's own end, as the row says it - Drop task before the work starts, its stop once it has. */
    private fun dropMove(words: Words, task: BoardTask): Move {
        if (task.moves?.get("drop-task")?.ok == true) {
            return Move.Ask("drop-task", TaskRecordRules.dropLead(words, task.key, started = false), words(R.string.recordDropTask))
        }
        if (task.moves?.get("stop-task")?.ok == true) {
            return Move.Ask("stop-task", TaskRecordRules.dropLead(words, task.key, started = true), words(R.string.recordDropTask))
        }
        return Move.Refused(words(R.string.phoneRowMoveCannotDrop))
    }

    /** The record's own question for never-started work, from the effects its record lists (`dropAskOf`). */
    sealed interface DropAsk {
        /** The sentence, saying its open parts stay planned, and the review the host checks again. */
        data class Ask(val sentence: String, val review: Map<String, List<String>>) : DropAsk
        /** The record changed since it was read. */
        data class Refused(val text: String) : DropAsk
    }

    fun dropAsk(words: Words, key: String, effects: BoardTask.DropEffects?): DropAsk {
        if (effects == null) return DropAsk.Refused(words(R.string.phoneRowMoveDropChanged, "key" to key))
        val sentence = listOfNotNull(
            TaskRecordRules.dropLead(words, key, started = false), TaskRecordRules.dropParts(words, effects.parts),
            TaskRecordRules.dropWaiting(words, effects.waiting.map { it.key }), TaskRecordRules.dropUnderway(words, effects.underway.map { it.key }),
        ).joinToString(" ")
        return DropAsk.Ask(sentence, mapOf(
            "parts" to effects.parts.map { it.key }.sorted(),
            "waiting" to effects.waiting.map { it.key }.sorted(),
            "underway" to effects.underway.map { it.key }.sorted(),
        ))
    }

    /**
     * The menu (`boardMenuOf`): Open record; Show the card while a decision waits; Continue on interrupted work; Queue it
     * or Back to backlog and Start now on open work; Back to backlog on started work, and Start now on started work in the
     * backlog; Pin or Unpin; then Drop task, last, in danger. An entry that cannot run stays, dim, with its reason. Done
     * and Dropped rows have none.
     */
    fun menu(words: Words, task: BoardTask, lane: Lane): List<Item> {
        if (cardOnly(task)) return listOf(Item.Of(cardEntry(words)))
        if (!movable(lane)) return emptyList()
        val items = mutableListOf<Item>(Item.Of(openEntry(words)))
        if (lane == Lane.Waiting && (task.waitingCardId != null || task.minimizedCardId != null)) items += Item.Of(cardEntry(words))
        if (lane == Lane.Working && TaskFacts.status(words, task).mark == "interrupted") {
            items += Item.Of(Entry(Entry.Id.Continue, words(R.string.phoneCommonContinue), words(R.string.phoneRowMoveContinueDetail), disabled = false, danger = false, target = null))
        }
        if (lane == Lane.Working && task.status == "active") {
            val why = refusal(move(words, task, lane, Target.Backlog))
            items += Item.Of(Entry(Entry.Id.Unqueue, words(R.string.nowPanelBoardUnqueueLabel), why ?: words(R.string.phoneRowMoveStopDetail),
                disabled = why != null, danger = false, target = Target.Backlog))
        }
        if (lane == Lane.Backlog || lane == Lane.Queued) {
            val target = if (lane == Lane.Backlog) Target.Queued else Target.Backlog
            val shift = move(words, task, lane, target)
            val why = refusal(shift)
            val detail = when {
                why != null -> why
                lane == Lane.Queued -> words(R.string.phoneRowMoveUnqueueDetail)
                shift is Move.Ask -> words(R.string.phoneRowMoveQueueAskDetail)
                blocked(task) -> words(R.string.phoneRowMoveQueueBlockedDetail, "waitsOn" to keyList(words, task.blockedBy))
                else -> words(R.string.phoneRowMoveQueueHeldDetail)
            }
            items += Item.Of(Entry(
                if (lane == Lane.Backlog) Entry.Id.Queue else Entry.Id.Unqueue,
                words(if (lane == Lane.Backlog) R.string.nowPanelBoardQueueLabel else R.string.nowPanelBoardUnqueueLabel),
                detail, disabled = why != null, danger = false, target = target,
            ))
            val cannotStart = refusal(move(words, task, lane, Target.Working))
            items += Item.Of(Entry(Entry.Id.Start, words(R.string.nowPanelBoardStartNowLabel), cannotStart ?: words(R.string.phoneRowMoveStartDetail),
                disabled = cannotStart != null, danger = false, target = Target.Working))
        }
        // After the moves, as on the Mac, so a move stays where it was in the menu.
        items += Item.Of(pinEntry(words, task.pinnedAt != null))
        val cannotDrop = refusal(move(words, task, lane, Target.Drop))
        items += Item.Separator
        items += Item.Of(Entry(Entry.Id.Drop, words(R.string.recordDropTask), cannotDrop ?: words(R.string.phoneRowMoveDropDetail),
            disabled = cannotDrop != null, danger = true, target = Target.Drop))
        return items
    }

    private fun refusal(move: Move): String? = (move as? Move.Refused)?.text

    /** A backlog row's Start (`rowStartOf`): the record's own Start, Try again after a start that failed, and why it cannot start now. */
    data class Start(val label: String, val reason: String?)

    /** Null on a row with no moves. */
    fun rowStart(words: Words, task: BoardTask): Start? {
        val allowance = task.moves?.get("start-task") ?: return null
        return Start(words(if (task.startNotice != null) R.string.nowPanelRowTryAgain else R.string.nowPanelRowStart), if (allowance.ok) null else allowance.text)
    }

    /**
     * What the Mac's Tasks panel shows on a row while the pointer rests on it (`rowControlsOf`): a backlog row's Start, a
     * pinned task's too when it would list in the backlog, then Pin, or Unpin on a pinned task, on every row with a task
     * behind it, whatever its state.
     */
    data class Controls(val start: Start?, val pin: Pin?) {
        enum class Pin(val id: String) { Pin("pin"), Unpin("unpin") }
    }

    /** `home` is the group the row lists under, or would list under when it is pinned (`TaskList.Part.home`). */
    fun rowControls(words: Words, task: BoardTask, home: NowGroup?): Controls = Controls(
        start = if (home == NowGroup.Backlog) rowStart(words, task) else null,
        pin = if (cardOnly(task)) null else if (task.pinnedAt == null) Controls.Pin.Pin else Controls.Pin.Unpin,
    )

    /**
     * The long press, which stands in for resting the pointer on the Mac's row: the task board's menu for the row
     * (`menu`), or Open record where the board has none, Done and Dropped among them, with every control the Tasks panel
     * shows on that row (`rowControls`). The row's Start takes the board's Start now's place and runs as the row's does,
     * at once and with no ask, and says so as the board's moves do; Pin or Unpin joins a menu that lacks it, before Drop task.
     */
    fun longPress(words: Words, task: BoardTask, lane: Lane?, controls: Controls): List<Item> {
        val items = (lane?.let { menu(words, task, it) } ?: emptyList()).toMutableList()
        if (items.isEmpty()) items += Item.Of(openEntry(words))
        // The board keeps its moves before the line above Drop task.
        fun moves() = items.indexOf(Item.Separator).takeIf { it >= 0 } ?: items.size
        controls.start?.let { start ->
            val entry = Item.Of(Entry(Entry.Id.RowStart, start.label, start.reason ?: words(R.string.phoneRowMoveRowStartDetail),
                disabled = start.reason != null, danger = false, target = null))
            val at = items.indexOfFirst { it.id == Entry.Id.Start }
            if (at >= 0) items[at] = entry
            else items.add(items.indexOfFirst { it.id == Entry.Id.Pin }.takeIf { it >= 0 } ?: moves(), entry)
        }
        if (controls.pin != null && items.none { it.id == Entry.Id.Pin }) {
            items.add(moves(), Item.Of(pinEntry(words, controls.pin == Controls.Pin.Unpin)))
        }
        return items
    }
}
