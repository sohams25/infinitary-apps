package com.getinfinitary.android.tasks

import com.getinfinitary.android.R
import java.util.TimeZone

/**
 * The Mac's task record, read the way its record reads it, as the iPhone's `PhoneRecord` reads it: the bar
 * (`recordBarOf`, src/shared/recordBar.ts), the pill's tone and status reason (src/renderer/src/cards/recordFooter.ts,
 * RecordCard.tsx, src/shared/taskWaits.ts), the tabs (src/renderer/src/cards/taskTabs.ts), the attention sentence and
 * closed line (src/shared/recordAttention.ts), the captain's words folded under the goal (RecordHead.tsx), Drop task's
 * question (src/shared/recordDrop.ts) and the Crewmate tab's state (crewmateState.ts).
 */
object TaskRecordRules {
    /** The end slot, at the bar's leading edge: Drop task before a start, its stop after, or Dismiss on the first mate's question. */
    enum class End(val op: String) { DropTask("drop-task"), StopTask("stop-task"), DismissQuestion("dismiss-question") }

    /** The next slot, at the bar's trailing edge; `move` is the host's move the button runs, none for Starting and Show the card. */
    enum class Next(val id: String, val label: Int, val move: String?) {
        Start("start", R.string.recordStart, "start-task"),
        TryAgain("try-again", R.string.recordTryAgain, "start-task"),
        Starting("starting", R.string.recordStarting, null),
        StartAgain("start-again", R.string.recordStartAgain, "start-again"),
        Continue("continue", R.string.recordContinue, "continue-task"),
        ShowCard("show-card", R.string.recordShowCard, null),
        AnswerDone("answer-done", R.string.cardAnswerDone, "answer-done"),
    }

    /** `blocked`: the next slot's Start shows disabled, as something it waits on is still open. */
    data class Bar(val end: End?, val next: Next?, val blocked: Boolean)

    /** Open work that never started: the only work Drop task drops before a start. */
    fun unstartedWork(task: BoardTask) = task.kind == "work" && task.status == "open" && task.startedAt == null && task.activity == null

    /** The open record's bar, or Start again on eligible dropped work; null on a record with no buttons. */
    fun bar(words: Words, task: BoardTask): Bar? {
        val parts = task.children?.total ?: 0
        if (task.status == "done") return null
        if (task.status == "dropped") return if (task.kind == "work" && task.replacedBy == null && parts == 0) Bar(null, Next.StartAgain, false) else null
        if (task.answerNoteId != null) return Bar(End.StopTask, Next.AnswerDone, false)
        val work = task.kind == "work"
        val end = when {
            !work -> if (task.kind == "decision" && task.waitingCardId != null) End.DismissQuestion else null
            unstartedWork(task) -> End.DropTask
            task.status == "active" -> End.StopTask
            else -> null
        }
        // The bar acts on this task, never on its parts, so it reads the parent's own status (`recordBarOf`).
        val mark = TaskFacts.status(words, task, followParts = false).mark
        val parent = task.status == "open" && parts > 0
        // Start picks started work up from the backlog whatever it waits on: its crewmate goes on waiting.
        val backlog = task.status == "active" && task.backlogSince != null
        val blocked = !backlog && (task.blockedBy.isNotEmpty() || task.flags?.blocked == true)
        val startable = backlog || (task.status == "open" && !parent && (task.startPolicy == "on-request" || blocked))
        val next = when {
            mark == "waiting" -> if (task.waitingCardId != null || (task.requiredAction != null && task.requiredAction.state != "blocked")) Next.ShowCard else null
            mark == "starting" -> Next.Starting
            !work -> null
            startable -> if (task.startNotice != null) Next.TryAgain else Next.Start
            mark == "interrupted" -> Next.Continue
            else -> null
        }
        return Bar(if (mark == "starting") null else end, next, next == Next.Starting || ((next == Next.Start || next == Next.TryAgain) && blocked))
    }

    /** The pill's tone: `accent` while the task waits on the captain, `danger` on an interruption or a failure, `neutral` otherwise. */
    fun pillTone(words: Words, task: BoardTask): String {
        val mark = TaskFacts.status(words, task).mark
        if (mark == "waiting") return "accent"
        if (mark == "interrupted" || (mark == "dropped" && task.closedReason == "failed")) return "danger"
        return "neutral"
    }

    /**
     * The pill's word and the reason beside it: the shared status with the task's waits, then a start in flight said
     * plainly. A failed start leaves the reason empty, since the bar says why (`startNotice`), as the Mac's `recordStartOf`
     * does. The reason's tone is `reasonTone`'s.
     */
    fun status(words: Words, task: BoardTask, now: Double, zone: TimeZone = TimeZone.getDefault()): TaskFacts.Status {
        val read = waitStatus(words, task, TaskFacts.status(words, task, now), now, zone)
        val since = task.startAttempt?.since ?: if (task.activity == "starting") task.startedAt else null
        val preparing = task.startAttempt?.phase == "preparing" || task.activity == "starting"
        val reason = when {
            task.startAttempt?.phase == "checking" -> words(R.string.phoneRecordStartChecking)
            since != null && now - since >= 15_000 && preparing -> words(R.string.phoneRecordStartSlow)
            task.startNotice != null -> ""
            // The attention box says what a parent's parts wait on, so the reason stays empty beside it.
            partsAttention(words, task) != null -> ""
            else -> read.reason
        }
        return read.with(reason)
    }

    /** Why a start could not begin, which the bar says above its buttons, as the Mac's says it between Drop task and Try again. */
    /**
     * The record's Project fact (`PhoneRecord.projectFact` on the iPhone, the Mac's `projectFact`): the project's name, with
     * the repository the task works in when the project has several, and the repository alone when the board names no project.
     */
    fun projectFact(words: Words, task: BoardTask, project: Board.Project?): String? {
        val repository = task.repo?.name ?: return project?.name
        if (project == null) return repository
        return if ((project.repos?.size ?: 0) > 1) words(R.string.cardRecordProjectRepository, "project" to project.name, "repository" to repository) else project.name
    }

    fun startNotice(words: Words, task: BoardTask): String? = task.startNotice?.let { words(R.string.phoneRecordStartFailed, "reason" to it) }

    /** `plain` for a start in flight, `quiet` for every other reason. */
    fun reasonTone(words: Words, reason: String): String =
        if (reason == words(R.string.phoneRecordStartChecking) || reason == words(R.string.phoneRecordStartSlow)) "plain" else "quiet"

    /** `taskWaitStatus`: the waits the attention sentence does not own join the reason, unless a typed warning stands. */
    private fun waitStatus(words: Words, task: BoardTask, reading: TaskFacts.Status, now: Double, zone: TimeZone): TaskFacts.Status {
        val waits = task.waits
        if (waits.isNullOrEmpty() || reading.mark == "done" || reading.mark == "dropped") return reading
        val owned = attentionWaits(task).map { it.id }.toSet()
        val remaining = waits.filter { !checksWait(it) && it.id !in owned }
        val reason = remaining.joinToString("; ") { wait ->
            val named = if (wait.kind == "decision" && reading.mark == "waiting" && reading.reason.isNotEmpty()) wait.copy(label = reading.reason) else wait
            waitText(words, named, now, zone)
        }
        if (reading.mark == "waiting" && remaining.any { it.kind == "decision" }) return reading.with(reason)
        val posture = task.workPosture?.reason
        val represented = reading.reason.isEmpty() || posture == "checks" || posture == "job" || posture == "dependency" ||
            (posture == "captain" && waits.any { it.id in owned && it.kind == "decision" }) ||
            posture == "timed-wait" || (posture == "access" && task.workPosture?.holdClass == "no_headroom") ||
            task.status == "open"
        val warning = reading.outOfReach || reading.mark in setOf("starting", "interrupted", "waiting") || task.startNotice != null
        if (!warning && represented) return reading.with(reason)
        return if (reason.isEmpty()) reading else reading.with(listOf(reading.reason, reason).filter { it.isNotEmpty() }.joinToString(" · "))
    }

    private fun checksWait(wait: BoardTask.Wait) = wait.kind == "checks" || wait.kind == "run"

    /** The waits the attention sentence says: all but checks, and a decision whose card is up, once the box shows. */
    fun attentionWaits(task: BoardTask): List<BoardTask.Wait> {
        val waits = (task.waits ?: emptyList()).filter { !checksWait(it) && (it.kind != "decision" || task.waitingCardId == null) }
        val box = task.hold != null || task.queueWait != null || task.blockedBy.isNotEmpty() || task.activity == "interrupted" ||
            waits.any { it.kind != "job" }
        return if (box) waits else emptyList()
    }

    /**
     * `taskWaitText`: the wait's name, its next event at the local clock, and when the wait was recorded. A wait with no
     * next event says nothing of time, except background work, which says when it started, and a task wait's bare key
     * reads Waiting on it.
     */
    fun waitText(words: Words, wait: BoardTask.Wait, now: Double, zone: TimeZone = TimeZone.getDefault()): String {
        val label = if (wait.kind == "dependency") words(R.string.taskWaitOn, "on" to wait.label) else wait.label
        val next = wait.next
        if (next == null) {
            val since = wait.since ?: return label
            val time = Formats.clock(words, since, now, zone)
            // A known start, never a future event: background work has no end to name.
            return if (wait.kind == "job") words(R.string.taskWaitBackgroundRunningSince, "time" to time)
            else words(R.string.phoneRecordWaitLabelRecorded, "label" to label, "time" to time)
        }
        val time = Formats.clock(words, next.at, now, zone)
        val event = if (next.at <= now) waitDue(words, next.kind, time) else waitNext(words, next.kind, time)
        return wait.since?.let { words(R.string.phoneRecordWaitLineRecorded, "event" to event, "label" to label, "time" to Formats.clock(words, it, now, zone)) }
            ?: words(R.string.phoneRecordWaitLine, "event" to event, "label" to label)
    }

    private fun waitNext(words: Words, kind: String, time: String): String = when (kind) {
        "next-read" -> words(R.string.phoneRecordWaitNextRead, "time" to time)
        "check-back" -> words(R.string.phoneRecordWaitNextCheckBack, "time" to time)
        "reset" -> words(R.string.phoneRecordWaitNextReset, "time" to time)
        "start" -> words(R.string.phoneRecordWaitNextStart, "time" to time)
        else -> words(R.string.phoneRecordWaitNextOther, "event" to kind, "time" to time)
    }

    private fun waitDue(words: Words, kind: String, time: String): String = when (kind) {
        "next-read" -> words(R.string.phoneRecordWaitDueRead, "time" to time)
        "check-back" -> words(R.string.phoneRecordWaitDueCheckBack, "time" to time)
        "reset" -> words(R.string.phoneRecordWaitDueReset, "time" to time)
        "start" -> words(R.string.phoneRecordWaitDueStart, "time" to time)
        else -> words(R.string.phoneRecordWaitDueOther, "event" to kind, "time" to time)
    }

    /** A tab of the record; `Cards` carries how many cards the task showed. */
    sealed class Tab(val id: String) {
        data object Info : Tab("info")
        data class Cards(val count: Int) : Tab("cards")
        data object Activity : Tab("activity")
        data object Crewmate : Tab("crewmate")

        fun label(words: Words): String = words(when (this) {
            Info -> R.string.taskTabInfo
            is Cards -> R.string.taskTabCards
            Activity -> R.string.taskTabActivity
            Crewmate -> R.string.taskTabCrewmate
        })
    }

    /** Info, then Cards with its count once the task showed one, Activity once it has a line, Crewmate once a crewmate ran it; none while there is only Info. */
    fun tabs(task: BoardTask): List<Tab> {
        val tabs = mutableListOf<Tab>(Tab.Info)
        task.cards?.size?.takeIf { it > 0 }?.let { tabs += Tab.Cards(it) }
        if (!task.activityLog.isNullOrEmpty()) tabs += Tab.Activity
        if (task.startedAt != null) tabs += Tab.Crewmate
        return if (tabs.size > 1) tabs else emptyList()
    }

    /** What needs attention at the head of Info; `urgent` draws it first, above the filing's Why, `danger` marks a failure or an interruption. */
    data class Attention(val title: String, val guidance: String, val urgent: Boolean, val danger: Boolean)

    fun attention(words: Words, task: BoardTask, now: Double, zone: TimeZone = TimeZone.getDefault()): Attention? {
        val live = task.status != "done" && task.status != "dropped"
        var title = ""
        var guidance = ""
        var urgent = false
        var danger = false
        val parent = partsAttention(words, task)
        when {
            task.closedReason == "failed" || (live && task.activity == "interrupted") -> {
                title = words(if (task.closedReason == "failed") R.string.phoneRecordAttentionFailed else R.string.phoneRecordAttentionInterrupted)
                guidance = task.problem ?: words(R.string.phoneRecordAttentionInterruptedGuidance)
                urgent = true
                danger = true
            }
            parent != null -> { title = parent.first; guidance = parent.second }
            task.queueWait != null -> {
                title = task.queueWait.line
                guidance = task.hold?.text ?: ""
                urgent = task.flags?.blocked == true
            }
            live && task.blockedBy.isNotEmpty() -> {
                title = words(R.string.phoneRecordAttentionWaitingOn, "keys" to task.blockedBy.joinToString(", "))
                guidance = words(R.string.phoneRecordAttentionBlockedGuidance)
                urgent = true
            }
            // The status says a decision waits, and the bar has Show the card.
            live && task.waitingCardId != null -> {}
            task.status == "open" && task.flags?.blocked == true -> {
                title = words(R.string.phoneRecordAttentionDependencyDropped)
                guidance = words(R.string.phoneRecordAttentionDependencyDroppedGuidance)
            }
            // Checks, jobs and replies still move without the captain.
            live && task.workPosture?.state == "active" -> {}
            live && task.hold != null -> { title = task.hold.title; guidance = task.hold.text }
            live && (task.flags?.needsYou == true || task.flags?.held == true || task.captainWait == true) -> {
                title = words(R.string.phoneRecordAttentionPaused)
                guidance = task.outcomeSummary?.ifEmpty { null } ?: words(R.string.phoneRecordAttentionPausedGuidance)
            }
            task.status == "open" && (task.children?.total ?: 0) > 0 -> {
                val children = task.children!!
                title = words.count(R.plurals.phoneRecordPartsDo, children.total)
                guidance = words(R.string.phoneRecordPartsProgress, "closed" to children.closed, "open" to (children.total - children.closed))
            }
        }
        val waits = attentionWaits(task)
        if (waits.isNotEmpty()) {
            val said = waits.joinToString("; ") { waitText(words, it, now, zone) }
            if (danger) guidance = "$guidance $said" else {
                title = said
                if (waits.any { it.kind == "start" }) guidance = words(R.string.phoneRecordAttentionStartTime)
            }
        }
        return if (title.isEmpty()) null else Attention(title, guidance, urgent, danger)
    }

    /**
     * `partsAttentionOf`: what an unstarted parent waits on, from what its open parts are doing, most pressing first; null
     * on any other task, on a parent a blocker holds, and from an older computer that sends no parts.
     */
    private fun partsAttention(words: Words, task: BoardTask): Pair<String, String>? {
        // Only a parent that never runs itself: a program runs while open, and a when-ready parent starts later.
        if (task.status != "open" || task.startPolicy != "on-request" || task.program == true || task.blockedBy.isNotEmpty() || task.flags?.blocked == true) return null
        val parts = task.parts ?: emptyList()
        val open = parts.filter { it.status == "open" || it.status == "active" }
        if (open.isEmpty()) return null
        val marks = open.map { TaskFacts.status(words, it).mark }
        if (open.size == 1) {
            val part = open[0]
            val key = part.key.ifEmpty { part.id }
            return when (marks[0]) {
                "backlog" -> words(R.string.recordPartsLastBacklog) to words(R.string.recordPartsLastBacklogGuidance, "key" to key)
                "waiting" -> words(R.string.recordPartsLastWaiting) to words(R.string.recordPartsLastWaitingGuidance, "key" to key)
                "interrupted" -> words(R.string.recordPartsLast) to words(R.string.recordPartsLastInterrupted, "key" to key)
                "working" -> words(R.string.recordPartsLast) to words(R.string.recordPartsLastWorking, "key" to key)
                "starting" -> words(R.string.recordPartsLast) to words(R.string.recordPartsLastStarting, "key" to key)
                "idle" -> words(R.string.recordPartsLast) to words(R.string.recordPartsLastIdle, "key" to key)
                "queued" -> words(R.string.recordPartsLast) to words(R.string.recordPartsLastQueued, "key" to key)
                else -> null
            }
        }
        val said = listOf(
            "waiting" to R.plurals.recordPartsCountWaiting, "interrupted" to R.plurals.recordPartsCountInterrupted,
            "working" to R.plurals.recordPartsCountWorking, "starting" to R.plurals.recordPartsCountStarting,
            "idle" to R.plurals.recordPartsCountIdle, "queued" to R.plurals.recordPartsCountQueued, "backlog" to R.plurals.recordPartsCountBacklog,
        )
        val counts = said.mapNotNull { (mark, id) -> marks.count { it == mark }.takeIf { it > 0 }?.let { words.count(id, it) } }
        val openCount = java.text.NumberFormat.getIntegerInstance(words.locale).format(open.size)
        return words.count(R.plurals.recordPartsOpen, parts.size, "open" to openCount, "total" to parts.size) to
            words(R.string.recordPartsOpenGuidance, "counts" to Formats.list(words, counts))
    }

    private fun closeWord(words: Words, reason: String): String = when (reason) {
        "landed", "merged" -> words(R.string.phoneRecordClosedMerged)
        "released" -> words(R.string.phoneRecordClosedReleased)
        "answered" -> words(R.string.phoneRecordClosedAnswered)
        "settled" -> words(R.string.phoneRecordClosedClosed)
        "finished" -> words(R.string.phoneRecordClosedFinished)
        "cancelled" -> words(R.string.phoneRecordClosedDropped)
        "discarded" -> words(R.string.phoneRecordClosedDiscarded)
        "failed" -> words(R.string.phoneRecordClosedFailed)
        "superseded" -> words(R.string.phoneRecordClosedSuperseded)
        else -> reason
    }

    /**
     * How a closed task closed: a merge with its change and checks, work another task carries on, or the word it closed
     * with and its note, each with the age of `at` said as a time past.
     */
    data class ClosedLine(val lead: Lead, val at: Double?, val change: TaskFacts.Change?) {
        sealed interface Lead {
            data class Merged(val pullRequest: Boolean, val checksPassed: Boolean) : Lead
            data class Carried(val note: String) : Lead
            data class Closed(val word: String, val note: String?) : Lead
        }

        fun words(words: Words, now: Double): String {
            val age = at?.let { TaskFacts.checksFinishedAgo(words, it, now) } ?: ""
            return when (lead) {
                is Lead.Merged -> {
                    val merged = change?.let { change ->
                        words(if (lead.pullRequest) R.string.phoneRecordClosedMergedPullRequest else R.string.phoneRecordClosedMergedBranch,
                            "age" to age, "label" to (change.label ?: ""))
                    } ?: words(R.string.phoneRecordClosedMergedAt, "age" to age)
                    if (lead.checksPassed) "$merged ${words(R.string.phoneRecordClosedChecksPassed)}" else merged
                }
                is Lead.Carried -> words(R.string.phoneRecordClosedCarried, "age" to age, "note" to lead.note)
                is Lead.Closed -> lead.note?.let { words(R.string.phoneRecordClosedWithNote, "age" to age, "note" to it, "status" to lead.word) }
                    ?: words(R.string.phoneRecordClosedAt, "age" to age, "status" to lead.word)
            }
        }
    }

    fun closedLine(words: Words, task: BoardTask): ClosedLine? {
        if (task.status != "done" && task.status != "dropped") return null
        val at = task.closing?.at ?: task.closedAt
        if (task.closedReason == "landed" || task.closedReason == "merged") {
            val facts = task.delivery
            val number = facts?.prNumber?.takeIf { it != 0 }
            val label = facts?.changeLabel ?: number?.let { "#$it" }
            val pullRequest = number != null || label?.startsWith("#") == true
            // The change's kind, never shown: the closed line words it.
            val noun = if (pullRequest) "pull request" else "branch"
            return ClosedLine(ClosedLine.Lead.Merged(pullRequest, facts?.ci == "green"), at, label?.let { TaskFacts.Change(noun, it, facts?.prUrl) })
        }
        // Work another task carries on closed done: its words say where that work stands.
        val note = task.closing?.note?.ifEmpty { null }
        if (task.status == "done" && task.closedReason == "superseded" && note != null) return ClosedLine(ClosedLine.Lead.Carried(note), at, null)
        val word = task.closedReason?.let { closeWord(words, it) }
            ?: words(if (task.status == "done") R.string.phoneRecordClosedDone else R.string.phoneRecordClosedDropped)
        return ClosedLine(ClosedLine.Lead.Closed(word, note), at, null)
    }

    /** The captain's messages on the task besides the words that started it. */
    fun asks(task: BoardTask): List<BoardTask.Ask> {
        val started = task.userWords ?: ""
        return (task.asks ?: emptyList()).filter { it.text != started }
    }

    /** The fold under the goal, named by what it holds with how many of the captain's messages are in it. */
    fun wordsFoldName(words: Words, task: BoardTask): String? {
        val started = task.userWords ?: ""
        val count = asks(task).size + if (started.isEmpty()) 0 else 1
        val filed = task.filing != null && task.status != "open"
        val unplanned = !task.skippedPlanBecause.isNullOrEmpty()
        return when {
            filed && unplanned && count > 0 -> words.count(R.plurals.phoneRecordFoldFiledPlanMessages, count)
            filed && unplanned -> words(R.string.phoneRecordFoldFiledPlan)
            filed && count > 0 -> words.count(R.plurals.phoneRecordFoldFiledMessages, count)
            filed -> words(R.string.phoneRecordFoldFiled)
            unplanned && count > 0 -> words.count(R.plurals.phoneRecordFoldPlanMessages, count)
            unplanned -> words(R.string.phoneRecordFoldPlan)
            count > 0 -> words.count(R.plurals.phoneRecordFoldMessages, count)
            else -> null
        }
    }

    /** What pressing Drop task says first instead of asking: the record changed since it was read. */
    fun dropRefusal(words: Words, task: BoardTask, end: End): String? =
        if (end == End.DropTask && task.dropEffects == null) words(R.string.recordDropReviewStale) else null

    /** Drop task's one question: whether unfinished work is kept, then its parts, who still waits on it and what keeps working. */
    fun dropQuestion(words: Words, task: BoardTask, end: End): String {
        val effects = if (end == End.DropTask) task.dropEffects else null
        return listOfNotNull(
            dropLead(words, task.key, started = end == End.StopTask),
            effects?.let { dropParts(words, it.parts) },
            effects?.let { dropWaiting(words, it.waiting.map { named -> named.key }) },
            effects?.let { dropUnderway(words, it.underway.map { named -> named.key }) },
        ).joinToString(" ")
    }

    internal fun dropLead(words: Words, key: String, started: Boolean): String =
        words(if (started) R.string.phoneRecordDropStarted else R.string.phoneRecordDropUnstarted, "key" to key)

    internal fun dropWaiting(words: Words, keys: List<String>): String? =
        if (keys.isEmpty()) null else words.count(R.plurals.phoneRecordDropWaiting, keys.size, "keys" to keys.joinToString(", "))

    internal fun dropUnderway(words: Words, keys: List<String>): String? =
        if (keys.isEmpty()) null else words.count(R.plurals.phoneRecordDropUnderway, keys.size, "keys" to keys.joinToString(", "))

    /** What the one drop does to open parts: they stay planned, and one that started keeps working (`dropPartsLine`). */
    internal fun dropParts(words: Words, parts: List<BoardTask.DropEffects.Part>): String? {
        if (parts.isEmpty()) return null
        val started = parts.filter { it.started == true }.map { it.key }
        val planned = parts.filter { it.started != true }.map { it.key }
        return listOfNotNull(
            planned.takeIf { it.isNotEmpty() }?.let { words.count(R.plurals.phoneRecordDropPartsPlanned, it.size, "keys" to it.joinToString(", ")) },
            started.takeIf { it.isNotEmpty() }?.let { words.count(R.plurals.phoneRecordDropPartsStarted, it.size, "keys" to it.joinToString(", ")) },
        ).joinToString(" ")
    }

    /** `inf:task:run`'s review for Drop task: the effects the captain read, so the computer drops only what still matches. */
    fun dropReview(task: BoardTask, end: End): Map<String, List<String>>? {
        val effects = (if (end == End.DropTask) task.dropEffects else null) ?: return null
        return mapOf("parts" to effects.parts.map { it.key }, "waiting" to effects.waiting.map { it.key }, "underway" to effects.underway.map { it.key })
    }

    /**
     * When a card's browser strip reads its task's record again for who is driving: the take and the return of its browser
     * move the board row's `updatedAt`, and the crewmate's turn moves its `activity`; a row with neither moved reads nothing again.
     */
    fun browserLineRead(task: BoardTask?): String = "${task?.activity ?: ""}|${task?.updatedAt?.toLong() ?: ""}"

    enum class CrewState(val id: String) { Working("working"), Paused("paused"), Waiting("waiting"), Idle("idle"), Closed("closed") }

    /**
     * Where the crewmate stands: its turn running, the captain holding its browser, a card of its waiting on the captain,
     * idle, or the task closed. `liveSince` is when the running turn's live words began (`inf:tasks:crewmate:live`'s `since`).
     */
    fun crewState(task: BoardTask, liveSince: Double?): CrewState {
        if (task.status == "done" || task.status == "dropped") return CrewState.Closed
        if (task.browser?.state == "open" && task.browser.control == "captain") return CrewState.Paused
        // A Stop the computer still holds keeps the line on Working, its button saying Stopping, as the Mac's does.
        if (task.activity == "running" || task.activity == "starting" || task.activity == "stopping" || liveSince != null) return CrewState.Working
        if (task.waitingCardId != null || task.flags?.needsYou == true || task.captainWait == true) return CrewState.Waiting
        return CrewState.Idle
    }

    /** The status line's words for each state; none while the task is closed. */
    fun crewWords(words: Words, state: CrewState): String? = when (state) {
        CrewState.Working -> words(R.string.crewmateWorking)
        CrewState.Paused -> words(R.string.crewmatePaused)
        CrewState.Waiting -> words(R.string.crewmateWaiting)
        CrewState.Idle -> words(R.string.crewmateIdle)
        CrewState.Closed -> null
    }
}
