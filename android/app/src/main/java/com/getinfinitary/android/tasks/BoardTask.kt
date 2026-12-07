package com.getinfinitary.android.tasks

import org.json.JSONArray
import org.json.JSONObject

/** A value the computer sent, or null when it is missing or JSON null; an empty string stays empty. */
internal fun JSONObject.text(name: String): String? = if (!has(name) || isNull(name)) null else optString(name)
internal fun JSONObject.num(name: String): Double? = if (!has(name) || isNull(name)) null else (opt(name) as? Number)?.toDouble()
internal fun JSONObject.flag(name: String): Boolean? = if (!has(name) || isNull(name)) null else opt(name) as? Boolean
internal fun JSONObject.obj(name: String): JSONObject? = if (isNull(name)) null else optJSONObject(name)
internal fun JSONObject.array(name: String): JSONArray? = if (isNull(name)) null else optJSONArray(name)
internal fun JSONArray.objectList(): List<JSONObject> = (0 until length()).mapNotNull { optJSONObject(it) }
internal fun JSONArray.textList(): List<String> = (0 until length()).mapNotNull { if (isNull(it)) null else optString(it) }
internal fun <T> JSONObject.objects(name: String, read: (JSONObject) -> T): List<T>? = array(name)?.objectList()?.map(read)

/**
 * A task as the computer's board and record send it (`taskViewSchema`, `taskDetailSchema` in src/shared/tasks.ts), as the
 * iPhone's `PhoneTask` reads it: only the fields the task rules read, each optional so an older computer's row still reads.
 * `json` keeps the whole row for what the screens read beyond these rules.
 */
data class BoardTask(
    val json: JSONObject,
    val id: String,
    val key: String,
    val projectId: String,
    val parentId: String?,
    val kind: String,
    val title: String,
    val status: String,
    val createdAt: Double,
    val updatedAt: Double?,
    val startPolicy: String?,
    val queueWait: QueueWait?,
    val startAttempt: StartAttempt?,
    val requiredAction: RequiredAction?,
    val activity: String?,
    val tier: String?,
    val workPosture: WorkPosture?,
    val goal: String?,
    val startedAt: Double?,
    val moves: Map<String, Move>?,
    val outcomeSummary: String?,
    val waitingCardId: String?,
    val answerNoteId: String?,
    val answerSince: Double?,
    val assignee: String?,
    val modelLabel: String?,
    val problem: String?,
    val userWords: String?,
    val plan: Plan?,
    val place: Place?,
    val blockedBy: List<String>,
    val closedReason: String?,
    val flags: Flags?,
    val children: Children?,
    val partsStatus: String?,
    /** Why the last start could not begin; null while no start failed. */
    val startNotice: String?,
    val waitingCardMerges: Boolean?,
    val blockedSince: Map<String, Double>?,
    val model: String?,
    val delivery: Delivery?,
    val activityLog: List<ActivityRow>?,
    val said: ActionLine?,
    val reasoning: Reasoning?,
    /** A card of this task put aside, set only by `Board.presenting`, as the Mac's `presentTask` sets it for presentation alone. */
    val minimizedCardId: String?,
    val priority: Double?,
    val closedAt: Double?,
    val foundOn: String?,
    val filingNew: Boolean?,
    val backlogSince: Double?,
    /** `assigned` for a task assigned to the first mate, `handed` once its start handed it over. */
    val firstmate: String?,
    val pinnedAt: Double?,
    val tags: List<Tag>?,
    val replacedBy: String?,
    val captainWait: Boolean?,
    val waits: List<Wait>?,
    val repo: Repo?,
    val cards: List<CardRow>?,
    val dropEffects: DropEffects?,
    val closing: Closing?,
    val hold: Hold?,
    val filing: Filing?,
    val asks: List<Ask>?,
    val skippedPlanBecause: String?,
    val browser: Browser?,
    val program: Boolean?,
    val parts: List<BoardTask>?,
) {
    data class QueueWait(val line: String, val since: Double?)
    data class StartAttempt(val phase: String, val since: Double?)
    data class RequiredAction(val state: String?, val result: String?)
    data class WorkPosture(
        val state: String, val reason: String, val batch: String?, val atProvider: String?, val holdClass: String?,
        val maintainers: Boolean?, val putOff: String?, val outside: String?, val review: Review?,
    ) {
        data class Review(val state: String, val who: String?)
    }
    data class Move(val ok: Boolean, val text: String?)
    data class Plan(val items: List<Item>, val at: Double?) {
        data class Item(val label: String, val state: String, val short: String?, val since: Double?)
    }
    data class Place(val where: String, val name: String?, val reach: String?, val noNewWork: Boolean?, val updating: Boolean?)
    data class Flags(val blocked: Boolean, val held: Boolean, val needsYou: Boolean?)
    data class Children(val total: Int, val closed: Int)
    data class Delivery(
        val prUrl: String?, val prNumber: Int?, val changeLabel: String?, val headSha: String?, val ci: String?, val ciAt: Double?,
        val checks: CheckSnapshot?, val ciStartedAt: Double?, val ciFinishedAt: Double?, val runChecks: RunChecks?,
        val reviewVerdict: String?, val reviewRisk: String?, val mode: String?, val landedMode: String?,
    ) {
        data class CheckSnapshot(val headSha: String, val items: List<Item>, val complete: Boolean?, val problem: String?, val absenceDeclared: Boolean?) {
            data class Item(val name: String, val state: String, val manual: Boolean?, val failureAllowed: Boolean?)
        }
        data class RunChecks(val state: String, val startedAt: Double?, val finishedAt: Double?, val at: Double)
    }
    /** One row of the record's Activity; `from` is the key of another task that wrote it. */
    data class ActivityRow(val id: Int?, val at: Double, val kind: String, val text: String, val from: String?, val actions: List<ActionLine>?)
    data class ActionLine(val at: Double, val text: String)
    data class Reasoning(val level: String, val lower: String?)
    data class Tag(val id: String, val name: String)
    data class Wait(val id: String, val kind: String, val label: String, val since: Double?, val next: Next?) {
        data class Next(val kind: String, val at: Double)
    }
    data class Repo(val name: String, val branch: String?)
    data class CardRow(val id: String, val kind: String, val title: String, val state: String, val minimized: Boolean?, val ending: String?, val at: Double)
    /** What Drop task would affect; present only while Drop task applies. */
    data class DropEffects(val parts: List<Part>, val waiting: List<Named>, val underway: List<Named>) {
        data class Part(val key: String, val title: String, val started: Boolean?)
        data class Named(val key: String, val title: String)
    }
    data class Closing(val at: Double, val note: String?)
    data class Hold(val title: String, val text: String)
    data class Filing(val why: String, val originKey: String, val verdict: String?)
    data class Ask(val id: String, val at: Double, val text: String)
    data class Browser(val state: String, val control: String?)

    /** The Mac's `nowGroupOf` (src/shared/nowPanel.ts). */
    val group: NowGroup? get() = NowGroup.of(this)

    companion object {
        fun of(json: JSONObject): BoardTask = BoardTask(
            json = json,
            id = json.text("id") ?: "",
            key = json.text("key") ?: "",
            projectId = json.text("projectId") ?: "",
            parentId = json.text("parentId"),
            kind = json.text("kind") ?: "",
            title = json.text("title") ?: "",
            status = json.text("status") ?: "",
            createdAt = json.num("createdAt") ?: 0.0,
            updatedAt = json.num("updatedAt"),
            startPolicy = json.text("startPolicy"),
            // A wait saved with its fact is worded by the computer's line here; the iPhone words that fact itself.
            queueWait = json.obj("queueWait")?.let { QueueWait(it.text("line") ?: "", it.num("since")) },
            startAttempt = json.obj("startAttempt")?.let { StartAttempt(it.text("phase") ?: "", it.num("since")) },
            requiredAction = json.obj("requiredAction")?.let { RequiredAction(it.text("state"), it.text("result")) },
            activity = json.text("activity"),
            tier = json.text("tier"),
            workPosture = json.obj("workPosture")?.let {
                WorkPosture(
                    state = it.text("state") ?: "", reason = it.text("reason") ?: "", batch = it.text("batch"),
                    atProvider = it.text("atProvider"), holdClass = it.obj("hold")?.text("class"), maintainers = it.flag("maintainers"),
                    putOff = it.text("putOff"), outside = it.text("outside"),
                    review = it.obj("review")?.let { review -> WorkPosture.Review(review.text("state") ?: "", review.text("who")) },
                )
            },
            goal = json.text("goal"),
            startedAt = json.num("startedAt"),
            moves = json.obj("moves")?.let { moves ->
                moves.keys().asSequence().mapNotNull { name -> moves.obj(name)?.let { name to Move(it.flag("ok") == true, it.text("text")) } }.toMap()
            },
            outcomeSummary = json.text("outcomeSummary"),
            waitingCardId = json.text("waitingCardId"),
            answerNoteId = json.text("answerNoteId"),
            answerSince = json.num("answerSince"),
            assignee = json.text("assignee"),
            modelLabel = json.text("modelLabel"),
            problem = json.text("problem"),
            userWords = json.obj("intent")?.text("userWords"),
            plan = json.obj("plan")?.let { plan ->
                Plan(plan.objects("items") { Plan.Item(it.text("label") ?: "", it.text("state") ?: "", it.text("short"), it.num("since")) } ?: emptyList(), plan.num("at"))
            },
            place = json.obj("place")?.let { Place(it.text("where") ?: "", it.text("name"), it.text("reach"), it.flag("noNewWork"), it.flag("updating")) },
            blockedBy = json.array("blockedBy")?.textList() ?: emptyList(),
            closedReason = json.text("closedReason"),
            flags = json.obj("flags")?.let { Flags(it.flag("blocked") == true, it.flag("held") == true, it.flag("needsYou")) },
            children = json.obj("children")?.let { Children(it.optInt("total"), it.optInt("closed")) },
            partsStatus = json.text("partsStatus"),
            startNotice = json.obj("startNotice")?.let { it.text("reason") ?: "" },
            waitingCardMerges = json.flag("waitingCardMerges"),
            blockedSince = json.obj("blockedSince")?.let { since -> since.keys().asSequence().mapNotNull { k -> since.num(k)?.let { k to it } }.toMap() },
            model = json.text("model"),
            delivery = json.obj("delivery")?.let(::delivery),
            activityLog = json.objects("activityLog") { row ->
                ActivityRow(
                    id = row.num("id")?.toInt(), at = row.num("at") ?: 0.0, kind = row.text("kind") ?: "", text = row.text("text") ?: "",
                    from = row.obj("from")?.text("key"), actions = row.objects("actions", ::actionLine),
                )
            },
            said = json.obj("said")?.let(::actionLine),
            reasoning = json.obj("reasoning")?.let { Reasoning(it.text("level") ?: "", it.text("lower")) },
            minimizedCardId = json.text("minimizedCardId"),
            priority = json.num("priority"),
            closedAt = json.num("closedAt"),
            foundOn = json.text("foundOn"),
            filingNew = json.flag("filingNew"),
            backlogSince = json.num("backlogSince"),
            firstmate = json.text("firstmate"),
            pinnedAt = json.num("pinnedAt"),
            tags = json.objects("tags") { Tag(it.text("id") ?: "", it.text("name") ?: "") },
            replacedBy = json.text("replacedBy"),
            captainWait = json.flag("captainWait"),
            waits = json.objects("waits") { wait ->
                Wait(
                    id = wait.text("id") ?: "", kind = wait.text("kind") ?: "", label = wait.text("label") ?: "", since = wait.num("since"),
                    next = wait.obj("next")?.let { Wait.Next(it.text("kind") ?: "", it.num("at") ?: 0.0) },
                )
            },
            repo = json.obj("repo")?.let { Repo(it.text("name") ?: "", it.text("branch")) },
            cards = json.objects("cards") {
                CardRow(it.text("id") ?: "", it.text("kind") ?: "", it.text("title") ?: "", it.text("state") ?: "", it.flag("minimized"), it.text("ending"), it.num("at") ?: 0.0)
            },
            dropEffects = json.obj("dropEffects")?.let { effects ->
                fun named(name: String) = effects.objects(name) { DropEffects.Named(it.text("key") ?: "", it.text("title") ?: "") } ?: emptyList()
                DropEffects(
                    parts = effects.objects("parts") { DropEffects.Part(it.text("key") ?: "", it.text("title") ?: "", it.flag("started")) } ?: emptyList(),
                    waiting = named("waiting"), underway = named("underway"),
                )
            },
            closing = json.obj("closing")?.let { Closing(it.num("at") ?: 0.0, it.text("note")) },
            hold = json.obj("hold")?.let { Hold(it.text("title") ?: "", it.text("text") ?: "") },
            filing = json.obj("filing")?.let { Filing(it.text("why") ?: "", it.text("originKey") ?: "", it.text("verdict")) },
            asks = json.objects("asks") { Ask(it.text("id") ?: "", it.num("at") ?: 0.0, it.text("text") ?: "") },
            skippedPlanBecause = json.text("skippedPlanBecause"),
            browser = json.obj("browser")?.let { Browser(it.text("state") ?: "", it.text("control")) },
            program = json.flag("program"),
            parts = json.objects("parts", ::of),
        )

        private fun actionLine(line: JSONObject) = ActionLine(line.num("at") ?: 0.0, line.text("text") ?: "")

        private fun delivery(facts: JSONObject) = Delivery(
            prUrl = facts.text("prUrl"), prNumber = facts.num("prNumber")?.toInt(), changeLabel = facts.text("changeLabel"),
            headSha = facts.text("headSha"), ci = facts.text("ci"), ciAt = facts.num("ciAt"),
            checks = facts.obj("checks")?.let { checks ->
                Delivery.CheckSnapshot(
                    headSha = checks.text("headSha") ?: "",
                    items = checks.objects("items") {
                        Delivery.CheckSnapshot.Item(it.text("name") ?: "", it.text("state") ?: "", it.flag("manual"), it.flag("failureAllowed"))
                    } ?: emptyList(),
                    complete = checks.flag("complete"), problem = checks.text("problem"), absenceDeclared = checks.flag("absenceDeclared"),
                )
            },
            ciStartedAt = facts.num("ciStartedAt"), ciFinishedAt = facts.num("ciFinishedAt"),
            runChecks = facts.obj("runChecks")?.let { Delivery.RunChecks(it.text("state") ?: "", it.num("startedAt"), it.num("finishedAt"), it.num("at") ?: 0.0) },
            reviewVerdict = facts.text("reviewVerdict"), reviewRisk = facts.text("reviewRisk"), mode = facts.text("mode"), landedMode = facts.text("landedMode"),
        )
    }
}

/** The Now panel's groups, in its order (`NOW_GROUPS`, src/shared/nowPanel.ts); `id` is the Mac's name for each. */
enum class NowGroup(val id: String) {
    Waiting("waiting"), Working("working"), Queued("queued"), Backlog("backlog"), Landed("landed");

    companion object {
        fun byId(id: String?): NowGroup? = entries.firstOrNull { it.id == id }

        /**
         * `nowGroupOf` (src/shared/nowPanel.ts), with the card put aside that `Board.presenting` sets and a note's answer,
         * which list under Waiting on you whatever the task's state.
         */
        fun of(task: BoardTask): NowGroup? {
            val status = task.status
            // The Mac's status is one of these four; the iPhone's generated table reads any other as no group.
            if (status !in setOf("open", "active", "done", "dropped")) return null
            if (task.answerNoteId != null || task.minimizedCardId != null) return Waiting
            if (task.requiredAction != null && (status == "open" || status == "active")) return Waiting
            val phase = task.startAttempt?.phase
            val starting = phase == "preparing" || phase == "checking" || (status == "active" && task.activity == "starting")
            if (starting && status != "done" && status != "dropped" && task.waitingCardId == null) return Queued
            return when (status) {
                "done" -> if (task.kind == "work" || task.requiredAction != null) Landed else null
                "active" -> if (task.waitingCardId != null) Waiting else if (task.backlogSince != null) Backlog else Working
                "open" -> when {
                    task.waitingCardId != null -> Waiting
                    task.firstmate == "handed" -> Working
                    task.startPolicy == "on-request" -> Backlog
                    else -> Queued
                }
                else -> null
            }
        }
    }
}

/**
 * A card as the session holds it, read for what Tasks needs of it: its task, whether it was put aside, its title, and
 * what a row's opening reads (`PhoneCard` on the iPhone).
 */
data class BoardCard(
    val id: String,
    val taskId: String?,
    val minimized: Boolean,
    val awaiting: String?,
    val title: String,
    val sentBackAt: Double? = null,
    val hasActions: Boolean = false,
    val createdAt: Double? = null,
    val status: String? = null,
    val ended: Boolean = false,
    val author: String? = null,
    val meta: String? = null,
) {
    /** The first mate's own answer, whose head says first mate and names no task, as the Mac's `firstmateOwnCard`. */
    val isFirstmateOwn: Boolean get() = author == "firstmate" && meta == "firstmate"

    companion object {
        fun of(json: JSONObject) = BoardCard(
            id = json.text("id") ?: "", taskId = json.text("taskId"), minimized = json.flag("minimized") == true,
            awaiting = json.text("awaiting"), title = json.text("title") ?: "", sentBackAt = json.num("sentBackAt"),
            hasActions = (json.array("actions")?.length() ?: 0) > 0, createdAt = json.num("createdAt"), status = json.text("status"),
            ended = !json.isNull("ended"), author = json.text("author"), meta = json.text("meta"),
        )
    }
}

/** What a task's row shows (`PhoneBoard.opening`). */
sealed interface RowOpening {
    /** This card, on Home. */
    data class Card(val id: String) : RowOpening
    /** The card of a required step put off, which the computer's `show-card` move puts up again. */
    data object ShowCard : RowOpening
    data object Record : RowOpening
}

/** The board the computer sends (`inf:tasks:board`), as the iPhone's `PhoneBoard` reads it for Tasks. */
data class Board(val tasks: List<BoardTask>, val projects: List<Project>, val closedLeftOut: Map<String, List<String>>? = null) {
    data class Project(val id: String, val key: String?, val name: String, val hasRepo: Boolean, val repos: List<String>?, val archived: Boolean?, val tags: List<BoardTask.Tag>?)

    /** The Done rows a board read without its closed rows left out (`board-without-closed`), counted before they are read. */
    val leftOutDone: Int get() = closedLeftOut?.values?.sumOf { it.size } ?: 0

    /**
     * The Mac's `presentTask` rule (src/shared/taskWaiting.ts) for a card put aside: its task lists under Waiting on you,
     * unless the task is active and its author still works or owes the card an answer. Presentation only.
     */
    fun presenting(cards: List<BoardCard>): Board = copy(tasks = tasks.map { task ->
        fun associated(card: BoardCard) = card.taskId == task.id || card.id == task.waitingCardId
        val authorWorking = task.status == "active" && (task.workPosture?.state == "active" ||
            (task.workPosture == null && task.activity == "running") || cards.any { associated(it) && it.awaiting == "answer" })
        task.copy(minimizedCardId = if (authorWorking) null else cards.firstOrNull { it.minimized && associated(it) }?.id)
    })

    /** The cards put aside that belong to no task here, each its own row under Waiting on you, as the Mac's `presentBoard` lists them. */
    fun tasklessMinimized(cards: List<BoardCard>): List<BoardCard> =
        cards.filter { card -> card.minimized && card.taskId == null && tasks.none { it.minimizedCardId == card.id } }

    /**
     * Each task's group, keeping a working parent and its live parts together, as the Mac's `nowGroupsOf` does: the tree
     * is live work only, so a closed part keeps its own group and Working never lists finished work.
     */
    val groups: Map<String, NowGroup> by lazy {
        val byId = HashMap<String, BoardTask>()
        for (task in tasks) byId.putIfAbsent(task.id, task)
        fun live(task: BoardTask?) = task?.takeIf { it.status != "done" && it.status != "dropped" }
        fun liveParent(task: BoardTask) = live(task.parentId?.let { byId[it] })
        val working = HashSet<String>()
        for (task in tasks) {
            if (task.group != NowGroup.Working) continue
            var member = live(task)
            while (member != null && working.add(member.id)) member = liveParent(member)
        }
        for (task in tasks) {
            if (live(task) == null) continue
            var member = liveParent(task)
            val visited = HashSet<String>()
            while (member != null && visited.add(member.id)) {
                if (member.id in working) { working.add(task.id); break }
                member = liveParent(member)
            }
        }
        val groups = LinkedHashMap<String, NowGroup>()
        for (task in tasks) {
            val group = task.group ?: continue
            groups[task.id] = if (task.id in working && group != NowGroup.Waiting) NowGroup.Working else group
        }
        groups
    }

    companion object {
        /** The minimized cards a task's row brings back: every card of the task put aside, as the Mac's row does. */
        fun minimized(task: BoardTask, cards: List<BoardCard>): List<BoardCard> =
            cards.filter { it.minimized && (it.taskId == task.id || it.id == task.waitingCardId || it.id == task.minimizedCardId) }

        /**
         * What a task's row shows once it has brought back the cards put aside named in `back`, in the Mac's `openTask`
         * order (src/renderer/src/plugins/point/openTask.ts): the decision the task waits on; a required step the captain
         * put off, shown again only by a phone that can make changes; the newest card the task owns or waits on that is on
         * the stack, finished being written and not ended; then the task's record. A first mate question shows its record
         * instead, since its card names no task and offers no way to it on the phone yet.
         */
        fun opening(task: BoardTask, cards: List<BoardCard>, back: Set<String> = emptySet(), canChange: Boolean): RowOpening {
            val stack = cards.filter { card ->
                (card.taskId == task.id || card.id == task.waitingCardId) && (card.awaiting == null || card.sentBackAt != null) &&
                    (!card.minimized || card.id in back)
            }
            val waiting = if (task.waitingCardId != null && (task.status == "open" || task.status == "active")) {
                stack.firstOrNull { it.awaiting == null && it.hasActions }
            } else null
            val step = task.requiredAction?.state
            if (waiting == null && task.status == "open" && canChange && (step == "ready" || step == "deferred")) return RowOpening.ShowCard
            var newest: BoardCard? = null
            for (card in stack) {
                val later = newest?.let { (card.createdAt ?: 0.0) > (it.createdAt ?: 0.0) } ?: true
                if (later && card.status != "streaming" && !card.ended) newest = card
            }
            val shown = waiting ?: newest ?: return RowOpening.Record
            return if (task.kind == "decision" && shown.isFirstmateOwn) RowOpening.Record else RowOpening.Card(shown.id)
        }

        fun of(json: JSONObject) = Board(
            tasks = json.objects("tasks", BoardTask::of) ?: emptyList(),
            projects = json.objects("projects") { project ->
                Project(
                    id = project.text("id") ?: "", key = project.text("key"), name = project.text("name") ?: "",
                    hasRepo = project.obj("repo") != null, repos = project.objects("repos") { it.text("name") ?: "" },
                    archived = project.flag("archived"), tags = project.objects("tags") { BoardTask.Tag(it.text("id") ?: "", it.text("name") ?: "") },
                )
            } ?: emptyList(),
            closedLeftOut = json.obj("closedLeftOut")?.obj("done")?.let { done ->
                done.keys().asSequence().associateWith { done.array(it)?.textList() ?: emptyList() }
            },
        )

        /** A board from the session's rows, which hold its tasks and projects apart. */
        fun of(tasks: List<JSONObject>, projects: List<JSONObject> = emptyList(), closedLeftOut: JSONObject? = null) =
            of(JSONObject().put("tasks", JSONArray(tasks)).put("projects", JSONArray(projects)).apply { if (closedLeftOut != null) put("closedLeftOut", closedLeftOut) })
    }
}
