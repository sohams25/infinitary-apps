package com.getinfinitary.android.tasks

import com.getinfinitary.android.R

/**
 * The desktop crew summary's facts for one task, in its words, as the iPhone's `PhoneTaskFacts` reads them: `taskFactsOf`
 * (src/shared/taskFacts.ts) with its status from `taskStatusOf` (src/shared/taskPresentation.ts), its checks from
 * src/shared/checkSnapshot.ts and checksSpan.ts, and its plan from src/shared/taskPlan.ts.
 *
 * `unreadable`: the record's read failed, so the summary reads the board row as a record with no rows, as the desktop does.
 */
class TaskFacts(words: Words, task: BoardTask, modelName: (String) -> String, now: Double = System.currentTimeMillis().toDouble(), unreadable: Boolean = false) {
    data class Status(
        /** backlog, queued, starting, working, idle, interrupted, waiting, done or dropped. */
        val mark: String,
        val word: String,
        val reason: String,
        /** Its computer is out of reach: the mark keeps its shape in warn. */
        val outOfReach: Boolean = false,
        /** Working that is a background wait: `checks`, `job` or `batch`. */
        val wait: String? = null,
        /** When the one task it stands idle on was recorded. */
        val since: Double? = null,
        val waitsOn: List<String>? = null,
    ) {
        val label: String get() = if (reason.isEmpty()) word else "$word · $reason"
        fun with(reason: String): Status = if (reason == this.reason) this else copy(reason = reason)
    }
    data class Now(val text: String, val at: Double)
    data class Change(val noun: String, val label: String?, val url: String?)
    data class Span(val startedAt: Double, val finishedAt: Double?, val joint: String)
    /** `dot` is a fact cell's state dot (src/shared/factDot.ts): ok, warn, failed, running or idle. */
    data class Checks(val problem: String?, val dot: String, val words: String, val state: String, val at: Double?, val span: Span?) {
        /** The words with how long the checks have run or took: `running for 15m`, `passed in 14m`. */
        fun spanWords(words: Words, now: Double): String = withSpan(words, this.words, now)
        /** The one state with how long the checks have run or took, as the summary's footer says it. */
        fun stateWords(words: Words, now: Double): String = withSpan(words, state, now)
        private fun withSpan(words: Words, said: String, now: Double): String {
            val span = span ?: return said
            val duration = checksDuration(words, (span.finishedAt ?: now) - span.startedAt)
            return when (span.joint) {
                "for" -> words(R.string.phoneChecksForDuration, "duration" to duration, "words" to said)
                "in" -> words(R.string.phoneChecksInDuration, "duration" to duration, "words" to said)
                else -> words(R.string.phoneChecksAfterDuration, "duration" to duration, "words" to said)
            }
        }
    }
    data class Review(val dot: String, val words: String)
    data class Delivery(val change: Change?, val checks: Checks?, val review: Review?)
    data class CheckSummary(val overall: String, val words: String, val dot: String, val problem: String?)
    data class PlanCounts(val done: Int, val total: Int, val skipped: Int, val current: String?)
    /** One dot on the summary's plan line: an item, or a counted fold of finished or later items. */
    data class PlanNode(val label: String, val short: String, val state: String, val group: Int?)

    val key: String = task.key
    val status: Status = status(words, task, now)
    val title: String = task.title
    /** The record has answered: before it does, the Now row is held open, blank, and no plan is drawn. */
    val read: Boolean = unreadable || task.activityLog != null
    val now: Now? = if (unreadable) null else task.activityLog?.let { now(it, task.said) }
    val plan: BoardTask.Plan? = if (read) task.plan else null
    val model: String? = task.model?.let(modelName)
    // The readout belongs to a model: none of it stands without one.
    val tier: String? = if (model == null) null else task.tier
    val reasoning: String? = if (model == null) null else task.reasoning?.let { levelWords(words)[it.level] }
    val reason: String? = if (model == null) null else task.reasoning?.let { reasoningNote(words, it) }
    val delivery: Delivery? = delivery(words, task)

    companion object {
        private fun statusWords(words: Words) = mapOf(
            "backlog" to words(R.string.phoneTaskFactsStatusBacklog), "queued" to words(R.string.phoneTaskFactsStatusQueued),
            "starting" to words(R.string.phoneTaskFactsStatusStarting), "working" to words(R.string.phoneTaskFactsStatusWorking),
            "idle" to words(R.string.phoneTaskFactsStatusIdle), "interrupted" to words(R.string.phoneTaskFactsStatusInterrupted),
            "waiting" to words(R.string.phoneTaskFactsStatusWaiting), "done" to words(R.string.phoneTaskFactsStatusDone),
            "dropped" to words(R.string.phoneTaskFactsStatusDropped),
        )

        /** A mark's word, `Working` for `working`; the mark itself for one the catalog does not name. */
        fun markWord(words: Words, mark: String): String = statusWords(words)[mark] ?: mark

        private fun postureWords(words: Words, reason: String): String? = when (reason) {
            "turn" -> words(R.string.phoneTaskFactsStatusWorking)
            "job" -> words(R.string.phoneTaskFactsPostureJob)
            "checks" -> words(R.string.phoneTaskFactsPostureChecks)
            "guidance" -> words(R.string.phoneTaskFactsPostureGuidance)
            "settlement" -> words(R.string.phoneTaskFactsPostureSettlement)
            "timed-wait" -> words(R.string.phoneTaskFactsPostureTimedWait)
            "captain" -> words(R.string.phoneTaskFactsPostureCaptain)
            "inactive" -> words(R.string.phoneTaskFactsPostureInactive)
            "access" -> words(R.string.phoneTaskFactsPostureAccess)
            "dependency" -> words(R.string.phoneTaskFactsBlockedByAnother)
            "unobserved" -> words(R.string.phoneTaskFactsPostureUnobserved)
            else -> null
        }

        /**
         * The words of a wait only someone outside, or the captain's own put-off, ends; they outrank the reason's words,
         * in the order the Mac's `workPostureLabel` (src/shared/workPosture.ts) reads them.
         */
        private fun restWords(words: Words, posture: BoardTask.WorkPosture): String? {
            if (posture.maintainers == true) return words(R.string.taskPostureMaintainers)
            if (posture.putOff == "event" && posture.outside != null) return words(R.string.taskPosturePutOffEvent, "source" to posture.outside)
            if (posture.putOff == "date") return words(R.string.taskPosturePutOffDate)
            if (posture.putOff == "word") return words(R.string.taskPosturePutOffWord)
            posture.review?.let { review ->
                if (review.state == "changes") {
                    return review.who?.let { words(R.string.taskPostureChangesRequested, "who" to it) } ?: words(R.string.taskPostureChangesRequestedUnnamed)
                }
                return review.who?.let { words(R.string.taskPostureReview, "who" to it) } ?: words(R.string.taskPostureReviewUnnamed)
            }
            return posture.outside?.let { words(R.string.taskPostureWaitingFor, "who" to it) }
        }

        /** The Mac's `AT_PROVIDER_WORDS` (src/shared/workPosture.ts), which outrank the reason's words. */
        private fun atProviderWords(words: Words, at: String): String? = when (at) {
            "retrying" -> words(R.string.phoneTaskFactsProviderRetrying)
            "stuck" -> words(R.string.phoneTaskFactsProviderStuck)
            else -> null
        }

        /** `taskStatusOf`. `followParts` false reads a parent's own status, as its record's bar does (`recordBarOf`). */
        fun status(words: Words, task: BoardTask, now: Double = System.currentTimeMillis().toDouble(), followParts: Boolean = true): Status {
            val statusWords = statusWords(words)
            fun reading(mark: String, reason: String, outOfReach: Boolean = false, wait: String? = null, since: Double? = null, waitsOn: List<String>? = null): Status {
                val word = statusWords[mark] ?: mark
                return Status(mark, word, if (reason == word) "" else reason, outOfReach, wait, since, waitsOn)
            }
            val place = task.place
            // Its computer being updated reads updating whatever its reach, as on the Mac (`computer-updating.md`).
            val updating = place?.reach != null && place.updating == true
            val connecting = place?.reach == "connecting"
            val away = if (place?.reach != null && (place.reach != "in-reach" || updating)) place.name?.ifEmpty { null } else null
            val awayWords = when {
                updating -> words(R.string.phoneTaskFactsAwayUpdating, "computer" to (away ?: ""))
                connecting -> words(R.string.phoneTaskFactsAwayConnecting, "computer" to (away ?: ""))
                place?.noNewWork == true -> words(R.string.phoneTaskFactsAwayNoNewWork, "computer" to (away ?: ""))
                else -> words(R.string.phoneTaskFactsAwayOutOfReach, "computer" to (away ?: ""))
            }
            // Updating and connecting keep the mark as it was: only out of reach draws it in warn.
            fun awayReading(mark: String, reason: String?) = reading(mark, reason ?: awayWords, outOfReach = !connecting && !updating)
            val onRequest = task.startPolicy == "on-request"
            if (task.status == "done") {
                return reading("done", task.requiredAction?.result ?: if (task.closedReason == "answered") words(R.string.phoneTaskFactsClosedAnswered) else "")
            }
            if (task.status == "dropped") {
                return reading("dropped", task.requiredAction?.result ?: if (task.closedReason == "failed") words(R.string.phoneTaskFactsClosedFailed) else "")
            }
            task.requiredAction?.let { required ->
                return reading("waiting", if (required.state == "blocked") words(R.string.phoneTaskFactsWaitingPrerequisites) else "")
            }
            // A note's answer waits on the captain, with how long (`answerWaitWords`, src/shared/cardLeave.ts).
            if (task.answerNoteId != null) {
                val since = task.answerSince ?: return reading("waiting", words(R.string.phoneTaskFactsAnswerReady))
                return reading("waiting", words(R.string.phoneTaskFactsAnswerReadyWaiting, "duration" to Formats.durationShort(words, maxOf(0.0, now - since))), since = since)
            }
            if (task.waitingCardId != null) {
                return reading("waiting", words(if (task.waitingCardMerges == true) R.string.phoneTaskFactsWaitingMerge else R.string.phoneTaskFactsDecisionReady))
            }
            val phase = task.startAttempt?.phase
            if (phase == "preparing" || phase == "checking" || (task.status == "active" && task.activity == "starting")) return reading("starting", "")
            // Started work back in the backlog (INF-2062): Backlog, marked started, since it went.
            if (task.status == "active" && task.backlogSince != null) {
                return reading("backlog", words(R.string.phoneTaskFactsStartedInBacklog), since = task.backlogSince)
            }
            if (task.startNotice != null && (task.status == "open" || task.status == "active")) {
                return reading(if (onRequest) "backlog" else "queued", words(R.string.phoneTaskFactsCouldNotStart))
            }
            // The first mate has it, as on the Mac (`taskStatusOf`): Working, though no crewmate holds it.
            if (task.status == "open" && task.firstmate == "handed") return reading("working", words(R.string.taskStatusWithFirstmate))
            if (task.status == "open") {
                // A backlog parent reads its open parts' most pressing word, its own reason beside it (INF-6805 piece 2).
                val mark = (if (followParts) task.partsStatus else null) ?: if (onRequest) "backlog" else "queued"
                task.queueWait?.let { return reading(mark, it.line) }
                val parts = task.children?.total ?: 0
                val holds = when {
                    task.flags?.blocked == true -> words(R.string.phoneTaskFactsBlockedByAnother)
                    task.flags?.held == true -> words(R.string.phoneTaskFactsHeld)
                    parts > 0 -> words.count(R.plurals.phoneTaskFactsPartsDoWork, parts)
                    else -> null
                }
                if (away != null) return awayReading(mark, holds)
                return reading(mark, holds ?: when {
                    !onRequest -> words(R.string.phoneTaskFactsStartsWhenReady)
                    task.firstmate == "assigned" -> words(R.string.taskStatusFirstmateOnStart)
                    else -> words(R.string.phoneTaskFactsStartsOnStart)
                })
            }
            val waits = task.blockedBy
            val posture = task.workPosture
            val dependency = posture?.reason == "dependency" && waits.isNotEmpty()
            val running = task.activity == "running" || task.activity == "starting"
            val reason = when {
                dependency -> dependencyWaitWords(words, waits)
                posture != null -> restWords(words, posture)
                    ?: if (posture.reason == "checks" && posture.batch != null) words(R.string.phoneTaskFactsWaitingBatchCheck)
                    else posture.atProvider?.let { atProviderWords(words, it) } ?: postureWords(words, posture.reason) ?: ""
                running -> words(R.string.phoneTaskFactsStatusWorking)
                task.activity == "interrupted" -> words(R.string.phoneTaskFactsWorkInterrupted)
                else -> words(R.string.phoneTaskFactsPostureInactive)
            }
            if (posture?.state == "active" || (posture == null && running)) {
                if (away != null) return awayReading("working", null)
                val wait = if (posture?.state == "active") posture.reason else null
                if (wait == "checks" && posture?.batch != null) return reading("working", reason, wait = "batch")
                return if (wait == "checks" || wait == "job") reading("working", reason, wait = wait) else reading("working", reason)
            }
            if (task.activity == "interrupted") return reading("interrupted", reason)
            if (away != null) return awayReading("idle", null)
            if (!dependency) return reading("idle", reason)
            val since = if (waits.size == 1) task.blockedSince?.get(waits[0]) else null
            return reading("idle", reason, since = since, waitsOn = waits)
        }

        fun dependencyWaitWords(words: Words, blockedBy: List<String>): String =
            if (blockedBy.size == 1) words(R.string.phoneTaskFactsWaitingOnKey, "key" to blockedBy[0])
            else words.count(R.plurals.phoneTaskFactsWaitingOnTasks, blockedBy.size)

        /** The rows a crewmate's own work writes, and the rows the app writes to it, which never stand as its Now. */
        private val doingKinds = setOf("progress", "report", "card_raised", "pr_opened", "ci")
        private val sentKinds = setOf("steered", "compacted")

        /** The crewmate's own newest doing: its newest own row of `doingKinds`, its last sentence or its newest action. */
        fun now(log: List<BoardTask.ActivityRow>, said: BoardTask.ActionLine?): Now? {
            val own = log.filter { it.from == null }
            var newest = own.lastOrNull { it.kind in doingKinds }?.let { Now(it.text, it.at) }
            for (doing in own.flatMap { it.actions ?: emptyList() } + listOfNotNull(said)) {
                if (newest == null || doing.at > newest.at) newest = Now(doing.text, doing.at)
            }
            return newest ?: own.lastOrNull { it.kind !in sentKinds }?.let { Now(it.text, it.at) }
        }

        // The delivery's words and dots.

        private val checksDot = mapOf("green" to "ok", "merged" to "ok", "red" to "failed", "pending" to "running", "no-pr" to "idle")
        private fun checkWords(words: Words) = mapOf(
            "green" to words(R.string.phoneChecksPassed), "red" to words(R.string.phoneChecksFailed), "pending" to words(R.string.phoneChecksRunning),
            "no-pr" to words(R.string.phoneTaskFactsChecksNoPull), "merged" to words(R.string.phoneTaskFactsChecksMergedOutside),
        )
        private val runDot = mapOf("running" to "running", "passed" to "ok", "failed" to "failed", "cancelled" to "idle")
        private fun runWords(words: Words) = mapOf(
            "running" to words(R.string.phoneChecksRunning), "passed" to words(R.string.phoneChecksPassed),
            "failed" to words(R.string.phoneChecksFailed), "cancelled" to words(R.string.phoneChecksCancelled),
        )
        private val reviewDot = mapOf("pass" to "ok", "findings" to "warn", "blocked" to "failed")
        private fun reviewWords(words: Words) = mapOf(
            "pass" to words(R.string.phoneChecksPassed), "findings" to words(R.string.phoneReviewFindings), "blocked" to words(R.string.phoneReviewBlocked),
        )

        /** The change and its checks while the work is live, and a review's verdict whether or not it is. */
        fun delivery(words: Words, task: BoardTask): Delivery? {
            val facts = task.delivery ?: return null
            val live = task.status != "done" && task.status != "dropped"
            val change = if (live) change(words, facts) else null
            val ci = facts.ci ?: "no-pr"
            val observed = currentCheckSummary(words, facts)
            var checks: Checks? = null
            if (live && (observed != null || change != null || ci != "no-pr")) {
                val ciWords = if (ci == "no-pr") words(R.string.phoneTaskFactsChecksNotRead) else checkWords(words)[ci] ?: ci
                checks = Checks(
                    problem = observed?.problem, dot = observed?.dot ?: checksDot[ci] ?: "idle", words = observed?.words ?: ciWords,
                    state = currentCheckState(words, facts) ?: ciWords, at = facts.ciAt, span = checksSpan(words, facts),
                )
            } else if (live && facts.runChecks != null) {
                val run = facts.runChecks
                val said = runWords(words)[run.state] ?: run.state
                checks = Checks(null, runDot[run.state] ?: "idle", said, said, run.at, runChecksSpan(run))
            }
            val review = facts.reviewVerdict?.let { verdict ->
                val said = reviewWords(words)[verdict] ?: verdict
                Review(reviewDot[verdict] ?: "idle", facts.reviewRisk?.let { words(R.string.phoneReviewWithRisk, "risk" to it, "words" to said) } ?: said)
            }
            return if (change != null || checks != null || review != null) Delivery(change, checks, review) else null
        }

        /** The task's change where the project lives: its label (`#N`, or the branch), its page and its noun. */
        fun change(words: Words, facts: BoardTask.Delivery): Change? {
            val number = facts.prNumber?.takeIf { it != 0 }
            val label = facts.changeLabel ?: number?.let { "#$it" }
            if (facts.prUrl == null && label == null) return null
            val pull = number != null || label?.startsWith("#") == true
            return Change(words(if (pull) R.string.phoneTaskFactsChangePull else R.string.phoneTaskFactsChangeBranch), label, facts.prUrl)
        }

        private fun checkStateWords(words: Words, state: String): String? = when (state) {
            "success" -> words(R.string.phoneChecksPassed)
            "failure" -> words(R.string.phoneChecksFailed)
            "error" -> words(R.string.phoneChecksError)
            "cancelled" -> words(R.string.phoneChecksCancelled)
            "timed_out" -> words(R.string.phoneTaskFactsCheckTimedOut)
            "action_required" -> words(R.string.phoneTaskFactsCheckNeedsDecision)
            "startup_failure" -> words(R.string.phoneTaskFactsCheckDidNotStart)
            "stale" -> words(R.string.phoneTaskFactsCheckOutOfDate)
            "skipped" -> words(R.string.phoneChecksSkipped)
            "neutral" -> words(R.string.phoneChecksNeutral)
            "pending" -> words(R.string.phoneChecksRunning)
            else -> null
        }
        private val redStates = setOf("failure", "error", "cancelled", "timed_out", "action_required", "startup_failure", "stale")

        /** One reading of a version's checks in the merge card's words: each state's count, in the order first seen. */
        fun checkSummary(words: Words, reading: BoardTask.Delivery.CheckSnapshot): CheckSummary {
            val incomplete = reading.complete == false || reading.problem != null
            val unknownWords = reading.problem?.let { words(R.string.phoneTaskFactsChecksUnreadableWhy, "problem" to it) } ?: words(R.string.phoneTaskFactsChecksIncomplete)
            if (reading.items.isEmpty()) {
                val absent = reading.absenceDeclared == true && !incomplete
                return CheckSummary(
                    overall = if (absent) "none" else "pending",
                    words = when {
                        absent -> words(R.string.phoneTaskFactsChecksNone)
                        incomplete -> unknownWords
                        else -> words(R.string.phoneTaskFactsChecksNoneReported)
                    },
                    dot = if (absent) "idle" else if (reading.problem != null) "warn" else "running", problem = reading.problem,
                )
            }
            // A check a person must start says so, and so does one its project allows to fail; every other check says its state.
            val counts = LinkedHashMap<String, Int>()
            for (check in reading.items) {
                val word = when {
                    check.manual == true -> words(R.string.phoneChecksWaitingToStart)
                    check.failureAllowed == true -> words(R.string.phoneChecksAllowedToFail)
                    else -> checkStateWords(words, check.state) ?: check.state
                }
                counts[word] = (counts[word] ?: 0) + 1
            }
            val said = counts.entries.joinToString(" · ") { (word, count) ->
                if (reading.items.size == 1) word else words.count(R.plurals.phoneChecksCounted, count, "word" to word)
            } + if (incomplete) " · $unknownWords" else ""
            if (reading.items.any { it.state in redStates }) return CheckSummary("red", said, "failed", reading.problem)
            if (incomplete || reading.items.any { it.state == "pending" }) {
                return CheckSummary("pending", said, if (reading.problem != null) "warn" else "running", reading.problem)
            }
            // A check a person must start holds; a finished neutral one does not (`checkSnapshotSummary`).
            if (reading.items.any { it.manual == true }) return CheckSummary("pending", said, "warn", null)
            // Only skipped checks: none has run yet, so it waits as an empty reading does (INF-3915).
            if (noCheckRan(reading) && reading.absenceDeclared != true) return CheckSummary("pending", said, "running", null)
            return CheckSummary("green", said, "ok", null)
        }

        /** The checks as one state, as the summary says them (`checkSnapshotState`): `running`, `passed`, `failed`. */
        fun checkState(words: Words, reading: BoardTask.Delivery.CheckSnapshot): String {
            val summary = checkSummary(words, reading)
            if (summary.overall == "red") return words(R.string.phoneChecksFailed)
            if (reading.problem != null) return words(R.string.phoneTaskFactsChecksUnreadable)
            if (reading.items.isEmpty()) return summary.words
            // Only skipped checks never read passed, even once declared (INF-3915).
            if (noCheckRan(reading) && reading.complete != false) return words(R.string.phoneChecksSkipped)
            if (summary.overall == "green") return words(R.string.phoneChecksPassed)
            if (reading.items.any { it.state == "pending" }) return words(R.string.phoneChecksRunning)
            if (reading.complete == false) return words(R.string.phoneTaskFactsChecksIncomplete)
            return words(R.string.phoneChecksWaitingToStart)
        }

        private fun noCheckRan(reading: BoardTask.Delivery.CheckSnapshot) = reading.items.all { it.state == "skipped" }

        /** The reading for the change's current version; one of an earlier version says so. */
        fun currentCheckSummary(words: Words, delivery: BoardTask.Delivery): CheckSummary? {
            val reading = delivery.checks ?: return null
            if (delivery.headSha != null && delivery.headSha != reading.headSha) {
                return CheckSummary("pending", words(R.string.phoneTaskFactsChecksOtherVersion), "idle", null)
            }
            return checkSummary(words, reading)
        }

        /** The checks as one state for the change's current version (`currentCheckState`): another version's reading says so. */
        fun currentCheckState(words: Words, delivery: BoardTask.Delivery): String? {
            val reading = delivery.checks ?: return null
            if (delivery.headSha != null && delivery.headSha != reading.headSha) return words(R.string.phoneTaskFactsChecksOtherVersion)
            return checkState(words, reading)
        }

        /** How long the checks have run or took, by the host's own times; none for a reading of another version. */
        fun checksSpan(words: Words, delivery: BoardTask.Delivery): Span? {
            val checks = delivery.checks
            if (checks != null && delivery.headSha != null && checks.headSha != delivery.headSha) return null
            if (checks?.problem != null) return null
            val startedAt = delivery.ciStartedAt ?: return null
            val ci = checks?.let { checkSummary(words, it).overall } ?: delivery.ci
            if (ci == "pending") return Span(startedAt, null, "for")
            val finishedAt = delivery.ciFinishedAt ?: return null
            if (ci == "green") return Span(startedAt, finishedAt, "in")
            if (ci == "red") return Span(startedAt, finishedAt, "after")
            return null
        }

        fun runChecksSpan(run: BoardTask.Delivery.RunChecks): Span? {
            val startedAt = run.startedAt ?: return null
            if (run.state == "running") return Span(startedAt, null, "for")
            val finishedAt = run.finishedAt ?: return null
            return Span(startedAt, finishedAt, if (run.state == "passed") "in" else "after")
        }

        /** `under 1m`, `15m`, `1h 05m`. */
        fun checksDuration(words: Words, ms: Double): String = Formats.checksDuration(words, ms)

        /** `just now` or `5m ago`, after the checks' duration. */
        fun checksFinishedAgo(words: Words, finishedAt: Double, now: Double): String {
            val age = relativeAge(words, finishedAt, maxOf(now, finishedAt))
            return if (age == words(R.string.phoneFormatNow)) words(R.string.phoneTaskFactsChecksJustNow) else words(R.string.phoneTaskFactsChecksAgo, "age" to age)
        }

        /** A short age beside a fact, as the feed writes it: `now`, `5m`, `2h`, `3d`. */
        fun relativeAge(words: Words, at: Double, now: Double): String = Formats.relativeAge(words, at, now)

        private fun levelWords(words: Words) = mapOf(
            "off" to words(R.string.phoneTaskFactsLevelNone), "minimal" to words(R.string.phoneTaskFactsLevelMinimal),
            "low" to words(R.string.phoneTaskFactsLevelLow), "medium" to words(R.string.phoneTaskFactsLevelMedium),
            "high" to words(R.string.phoneTaskFactsLevelHigh), "xhigh" to words(R.string.phoneTaskFactsLevelExtraHigh),
            "max" to words(R.string.phoneTaskFactsLevelMax), "default" to words(R.string.phoneTaskFactsLevelModelDefault),
        )

        private fun reasoningNote(words: Words, reasoning: BoardTask.Reasoning): String? = when (reasoning.lower) {
            "quick" -> words(R.string.phoneTaskFactsReasoningQuick)
            "capped" -> words(R.string.phoneTaskFactsReasoningCapped)
            else -> null
        }

        /** Past this many items the finished ones fold into one counted dot; the line holds at most `PLAN_LINE_MAX` dots. */
        private const val PLAN_FOLD_PAST = 8
        private const val PLAN_LINE_MAX = 12

        /** "2 of 4" counts finished items against those not skipped; the current item is the first marked current. */
        fun planCounts(items: List<BoardTask.Plan.Item>): PlanCounts {
            val done = items.count { it.state == "done" }
            val skipped = items.count { it.state == "skipped" }
            return PlanCounts(done, items.size - skipped, skipped, items.firstOrNull { it.state == "current" }?.label)
        }

        /** The finished items before the last finished one, once the plan is long enough to fold them, and the rest. */
        fun <T> foldPlan(items: List<T>, state: (T) -> String): Pair<List<T>, List<T>>? {
            if (items.size <= PLAN_FOLD_PAST) return null
            val lastDone = items.indexOfLast { state(it) == "done" }
            val hides = items.indices.map { state(items[it]) == "done" && it < lastDone }
            val folded = items.indices.filter { hides[it] }.map { items[it] }
            if (folded.size < 2) return null
            return folded to items.indices.filter { !hides[it] }.map { items[it] }
        }

        /** The dots a line shows and the later ones that fold into its last counted dot. */
        fun <T> clipPlanLine(nodes: List<T>, state: (T) -> String): Pair<List<T>, List<T>>? {
            if (nodes.size <= PLAN_LINE_MAX) return null
            val current = nodes.indexOfFirst { state(it) == "current" }
            val keep = maxOf(PLAN_LINE_MAX - 1, current + 1)
            if (nodes.size - keep < 2) return null
            return nodes.subList(0, keep) to nodes.subList(keep, nodes.size)
        }

        /**
         * The summary's plan line (TaskFacts.tsx `PlanDots`): finished items fold past eight, and past twelve dots the
         * items after the current one fold into one last dot. Its `n done` and `n more` are the desktop's own, unworded.
         */
        fun planNodes(items: List<BoardTask.Plan.Item>): List<PlanNode> {
            val nodes = items.map { PlanNode(it.label, it.short ?: it.label, it.state, null) }
            val unclipped = foldPlan(nodes) { it.state }?.let { (folded, rest) ->
                listOf(PlanNode(folded.joinToString(", ") { it.label }, "${folded.size} done", "done", folded.size)) + rest
            } ?: nodes
            val (shown, later) = clipPlanLine(unclipped) { it.state } ?: return unclipped
            return shown + PlanNode(later.joinToString(", ") { it.label }, "${later.size} more", if (later.all { it.state == "done" }) "done" else "next", later.size)
        }
    }
}
