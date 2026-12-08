package com.getinfinitary.android.tasks

import com.getinfinitary.android.R

/**
 * The phone's Tasks list is the Mac's Tasks panel (src/panels/now/rows.ts), read from one board in one pass, as the
 * iPhone's `PhoneTaskList` reads it. Pinned tasks list first, each with its parts under it. Only groups with rows show,
 * each in the Mac's order: priority, then oldest first, Backlog's tasks that could not start first, and Done newest
 * closed first, with a part under its parent in the same group. A search keeps the groups, narrows them by title or key
 * as the Mac's does, and adds the computer's older matches as Earlier. A pressed tag chip narrows every group the same
 * way (the Mac's `tagChipsOf` and `carriesTag`), and the project focus narrows every group, Pinned and Earlier to its
 * project, as the Mac's `NowFilter.projectId` does.
 */
class TaskList(
    words: Words,
    board: Board?,
    cards: List<BoardCard>,
    query: String = "",
    tag: String? = null,
    earlier: List<BoardTask> = emptyList(),
    project: String? = null,
) {
    /** Where a section comes from: one of the board's groups, or the search's older closed work. */
    sealed class Section(val id: String) {
        data object Pinned : Section("pinned")
        data class Group(val group: NowGroup) : Section(group.id)
        data object Earlier : Section("earlier")

        fun title(words: Words): String = when (this) {
            Pinned -> Words.sentence(words(R.string.nowPanelGroupPinned))
            is Group -> groupTitle(words, group)
            Earlier -> Words.sentence(words(R.string.nowPanelGroupEarlier))
        }

        /** The Mac's `OPEN_BY_DEFAULT`: Pinned, Waiting on you, Working, Queued and Earlier always show their rows, with no count. */
        val folds: Boolean get() = this == Group(NowGroup.Backlog) || this == Group(NowGroup.Landed)
    }

    /**
     * Where a started task rests at the end of Working (the Mac's `WorkingRest`, src/shared/nowPanel.ts): `Others` while
     * only someone outside the captain and crew can move it, `You` while a card of it waits for the captain's own word.
     * Each lists under its own sub-line, in this order, and leaves the Working count.
     */
    enum class Rest(val id: String) {
        Others("others"), You("you");

        fun title(words: Words): String = words(if (this == Others) R.string.taskGroupWaitingOnOthers else R.string.taskGroupPutOffByYou)
    }

    /** A task's row: how deep it sits under its parent, at most the Mac's `MAX_DEPTH`, and in Working whether its tree rests at the group's end. */
    data class Row(val task: BoardTask, val depth: Int, val rest: Rest? = null) {
        val id: String get() = task.id
    }

    /** A section that has rows, with the cards put aside that belong to no task, which list under Waiting on you. */
    data class Part(
        val section: Section,
        val rows: List<Row>,
        val aside: List<BoardCard>,
        /** Where each row in Pinned would list otherwise (the Mac's `home`): its wait line follows it. */
        private val homes: Map<String, NowGroup> = emptyMap(),
        /** The Done rows a board read without its closed rows left out, counted until they are read. */
        private val leftOut: Int = 0,
    ) {
        val id: String get() = section.id
        val count: Int get() = rows.size + aside.size + leftOut
        /** Crew filings here not opened yet (`newFilingCount`). */
        val new: Int get() = rows.count { it.task.filingNew == true }
        /** Starts that failed (`failedStartCount`). */
        val failed: Int get() = rows.count { it.task.startNotice != null }

        /** The header's ` · 1 new`, or null while nothing here is new. */
        fun newWords(words: Words): String? = if (new > 0) " · ${words.count(R.plurals.nowPanelRowNewCount, new)}" else null
        /** Backlog's header ` · 1 could not start`, or null. */
        fun failedWords(words: Words): String? =
            if (section == Section.Group(NowGroup.Backlog) && failed > 0) " · ${words.count(R.plurals.nowPanelRowFailedCount, failed)}" else null

        /** The group a row lists under by its state: this section's own, or, in Pinned, where it would list otherwise. */
        fun home(task: BoardTask): NowGroup? = when (section) {
            is Section.Group -> section.group
            Section.Pinned -> homes[task.id]
            Section.Earlier -> null
        }

        /** The rest whose sub-line goes above this row: set on each rest's first row only (the Mac's `restStartsOf`). */
        fun restStart(row: Row): Rest? {
            val rest = row.rest ?: return null
            val at = rows.indexOfFirst { it.id == row.id }
            if (at < 0) return null
            return if (at == 0 || rows[at - 1].rest != rest) rest else null
        }

        /** The home's dated wait line, under a Queued row only, and under a pinned one that would list there, as on the Mac. */
        fun waitLine(task: BoardTask): String? = if (home(task) == NowGroup.Queued && task.status == "open") task.queueWait?.line else null
    }

    /** The words a row ends with (the Mac's `rowTrailing`): why its computer cannot take work now. The row names neither its project nor its computer. */
    data class Trailing(val outOfReach: Boolean, val connecting: Boolean, val reach: String)

    /** A chip of the search's tag row (the Mac's `TagChip`): All tags (`id` null, no count), a tag, or No tag. */
    data class TagChip(val id: String?, val name: String, val count: Int?) {
        /** A stable name for the chip's control: the tag's id, `all` for All tags, `none` for No tag. */
        val handle: String get() = id ?: "all"
    }

    /** The board as the Mac's Tasks presents it, with each card put aside under Waiting on you. */
    val board: Board? = board?.presenting(cards)
    val parts: List<Part>
    /** The tag row: empty while no project's tags apply, as the Mac's row does not show then. */
    val tagChips: List<TagChip>
    /** The pressed tag the list narrows by: the one asked for while the row offers it, otherwise none. */
    val tag: String?
    private val projectNames: Map<String, String>

    val isEmpty: Boolean get() = parts.isEmpty()

    init {
        val board = this.board
        val tasks = board?.tasks ?: emptyList()
        val groups = board?.groups ?: emptyMap()
        val typed = fold(query.trim())
        fun wordsMatch(title: String, key: String = "") = typed.isEmpty() || fold(title).contains(typed) || fold(key).contains(typed)
        fun inFocus(task: BoardTask) = project == null || task.projectId == project
        // The Mac's `tagChipsOf`: All tags, each of the project's tags even at 0, then No tag, each counting the open tasks
        // the list would show under it after the typed words. A card put aside with no task carries no tag.
        val chips = mutableListOf<TagChip>()
        tagProject(board, project)?.let { tagged ->
            val open = tasks.filter { task ->
                (task.status == "open" || task.status == "active") && (groups[task.id] != null || task.pinnedAt != null) &&
                    inFocus(task) && wordsMatch(task.title, task.key)
            }
            val aside = (board?.tasklessMinimized(cards) ?: emptyList()).count { wordsMatch(it.title) }
            chips += TagChip(null, words(R.string.nowPanelAllTags), null)
            chips += (tagged.tags ?: emptyList()).map { t -> TagChip(t.id, t.name, open.count { carries(it, t.id) }) }
            chips += TagChip(NO_TAG, words(R.string.nowPanelNoTag), open.count { carries(it, NO_TAG) } + aside)
        }
        tagChips = chips
        val pressed = tag?.takeIf { asked -> chips.any { it.id == asked } }
        this.tag = pressed
        fun asideMatches(title: String) = wordsMatch(title) && (pressed == null || pressed == NO_TAG)
        fun matches(task: BoardTask) = inFocus(task) && wordsMatch(task.title, task.key) && carries(task, pressed)

        // A pinned task lists in Pinned at the top, whatever its state or age, in the order it was pinned, newest last. Its
        // parts, and theirs, move there with it, under it, by priority then age, each still unpinned; only parts some group
        // would list come along, and each task lists once (the Mac's `pinnedRowsOf`). A finished part stays in Done unless
        // pinned itself, and its own parts move up in its place.
        val pinned = mutableListOf<Row>()
        val held = HashSet<String>()
        val pins = tasks.indices.filter { tasks[it].pinnedAt != null }
            .sortedWith(compareBy<Int> { tasks[it].pinnedAt ?: 0.0 }.thenBy { it })
        if (pins.isNotEmpty()) {
            val placed = HashSet<String>()
            val indexOf = HashMap<String, Int>()
            val partsOf = HashMap<String, MutableList<Int>>()
            tasks.forEachIndexed { index, task ->
                indexOf.putIfAbsent(task.id, index)
                task.parentId?.let { partsOf.getOrPut(it) { mutableListOf() }.add(index) }
            }
            for (list in partsOf.values) list.sortWith(compareBy<Int> { tasks[it].priority ?: 0.0 }.thenBy { tasks[it].createdAt }.thenBy { it })
            // Whether a parent, or one of its own parents, is pinned: then the task lists under it.
            fun pinnedAbove(index: Int): Boolean {
                val seen = hashSetOf(tasks[index].id)
                var up = tasks[index].parentId
                while (up != null && seen.add(up)) {
                    val parent = indexOf[up] ?: return false
                    if (tasks[parent].pinnedAt != null) return true
                    up = tasks[parent].parentId
                }
                return false
            }
            fun place(index: Int, depth: Int) {
                val task = tasks[index]
                if (!placed.add(task.id)) return
                val finished = groups[task.id] == NowGroup.Landed && task.pinnedAt == null
                if (!finished) held.add(task.id)
                // A search narrows Pinned like any group: a part whose parent it hides moves up in its place.
                val shown = !finished && (task.pinnedAt != null || groups[task.id] != null) && matches(task)
                if (shown) pinned += Row(task, minOf(depth, MAX_DEPTH))
                for (part in partsOf[task.id] ?: emptyList<Int>()) place(part, if (shown) depth + 1 else depth)
            }
            for (index in pins) if (!pinnedAbove(index)) place(index, 0)
            // Pinned tasks whose parents only name each other have no top; they still list.
            for (index in pins) place(index, 0)
        }

        val positions = HashMap<NowGroup, MutableList<Int>>()
        val groupOf = HashMap<String, NowGroup>()
        tasks.forEachIndexed { at, task ->
            val group = groups[task.id]
            if (task.id in held || group == null || !matches(task)) return@forEachIndexed
            positions.getOrPut(group) { mutableListOf() }.add(at)
            groupOf[task.id] = group
        }
        val parts = mutableListOf<Part>()
        if (pinned.isNotEmpty()) {
            val homes = LinkedHashMap<String, NowGroup>()
            for (row in pinned) groups[row.task.id]?.let { homes.putIfAbsent(row.task.id, it) }
            parts += Part(Section.Pinned, pinned, emptyList(), homes)
        }
        for (group in NowGroup.entries) {
            val rows = mutableListOf<Row>()
            positions[group]?.let { found ->
                // The board's position breaks a tie, as the Mac's stable sort keeps the board's order.
                val members = found.sortedWith { a, b ->
                    val x = tasks[a]
                    val y = tasks[b]
                    if (group == NowGroup.Landed) {
                        val p = x.closedAt ?: 0.0
                        val q = y.closedAt ?: 0.0
                        return@sortedWith if (p != q) q.compareTo(p) else a.compareTo(b)
                    }
                    // INF-8181: Backlog leads with the tasks that could not start, as the Mac's `backlogOrder` does.
                    if (group == NowGroup.Backlog && (x.startNotice != null) != (y.startNotice != null)) {
                        return@sortedWith if (x.startNotice != null) -1 else 1
                    }
                    val p = x.priority ?: 0.0
                    val q = y.priority ?: 0.0
                    when {
                        p != q -> p.compareTo(q)
                        x.createdAt != y.createdAt -> x.createdAt.compareTo(y.createdAt)
                        else -> a.compareTo(b)
                    }
                }
                val children = HashMap<String, MutableList<Int>>()
                val roots = mutableListOf<Int>()
                for (at in members) {
                    val parent = tasks[at].parentId
                    if (parent != null && groupOf[parent] == group) children.getOrPut(parent) { mutableListOf() }.add(at) else roots += at
                }
                val placed = HashSet<String>()
                fun place(at: Int, depth: Int, rest: Rest? = null) {
                    val task = tasks[at]
                    if (!placed.add(task.id)) return
                    rows += Row(task, minOf(depth, MAX_DEPTH), rest)
                    for (child in children[task.id] ?: emptyList<Int>()) place(child, depth + 1, rest)
                }
                // The Mac's `restingLast`: Working lists the trees that rest last, each rest in `Rest` order, and a tree
                // rests only when every live row in it rests the same way.
                fun restOfTree(at: Int): Rest? {
                    val own = rest(tasks[at]) ?: return null
                    return if ((children[tasks[at].id] ?: emptyList<Int>()).all { restOfTree(it) == own }) own else null
                }
                val rests = roots.map { if (group == NowGroup.Working) restOfTree(it) else null }
                roots.zip(rests).forEach { (at, rest) -> if (rest == null) place(at, 0) }
                for (rest in Rest.entries) roots.zip(rests).forEach { (at, its) -> if (its == rest) place(at, 0, rest) }
                // A part whose parents only name each other has no root; it still lists, at the top level.
                for (at in members) if (tasks[at].id !in placed) place(at, 0)
            }
            val aside = if (group == NowGroup.Waiting) (board?.tasklessMinimized(cards) ?: emptyList()).filter { asideMatches(it.title) } else emptyList()
            // A search or a pressed tag reads the closed rows whole, so only the unnarrowed list counts the ones left out.
            val leftOut = if (group == NowGroup.Landed && typed.isEmpty() && pressed == null) {
                if (project != null) board?.closedLeftOut?.get(project)?.size ?: 0 else board?.leftOutDone ?: 0
            } else 0
            if (rows.isNotEmpty() || aside.isNotEmpty() || leftOut > 0) parts += Part(Section.Group(group), rows, aside, leftOut = leftOut)
        }
        // A search's older closed work from the computer, minus what the groups list, newest closed first.
        if (typed.isNotEmpty()) {
            val shown = parts.flatMap { part -> part.rows.map { it.id } }.toSet()
            val older = earlier.withIndex().filter { (_, task) -> task.id !in shown && inFocus(task) && carries(task, pressed) }
                .sortedWith { a, b ->
                    val p = a.value.closedAt ?: 0.0
                    val q = b.value.closedAt ?: 0.0
                    if (p != q) q.compareTo(p) else a.index.compareTo(b.index)
                }
                .map { Row(it.value, 0) }
            if (older.isNotEmpty()) parts += Part(Section.Earlier, older, emptyList())
        }
        this.parts = parts
        val projects = board?.projects ?: emptyList()
        // The Mac's `hasSingleRegisteredRepoProject`: with one project a repository backs, its name says nothing.
        val single = projects.count { it.hasRepo && it.archived != true } == 1
        projectNames = if (single) emptyMap() else projects.reversed().associate { it.id to it.name }
    }

    /** The project's name for a row's spoken label, where more than one project could be meant; the row never shows it. */
    fun projectName(task: BoardTask): String = projectNames[task.projectId] ?: ""

    fun trailing(words: Words, task: BoardTask): Trailing {
        val place = task.place
        // Its computer being updated reads updating, muted as connecting is (the Mac's `rowTrailing`).
        val updating = place?.reach != null && place.updating == true
        val connecting = updating || place?.reach == "connecting"
        return Trailing(
            outOfReach = updating || (place?.reach != null && place.reach != "in-reach"),
            connecting = connecting,
            reach = words(when {
                updating -> R.string.nowPanelRowUpdating
                connecting -> R.string.nowPanelRowConnecting
                place?.noNewWork == true -> R.string.nowPanelRowNoNewWork
                else -> R.string.nowPanelRowAway
            }),
        )
    }

    companion object {
        const val MAX_DEPTH = 3
        /** The No tag chip's value, the Mac's `NO_TAG`; a tag's id is never this. */
        const val NO_TAG = "none"

        /** A group's heading, sentence-cased from the Mac's lowercase name (`NOW_GROUP_TITLES`). */
        fun groupTitle(words: Words, group: NowGroup): String = Words.sentence(words(when (group) {
            NowGroup.Waiting -> R.string.taskGroupWaiting
            NowGroup.Working -> R.string.taskGroupWorking
            NowGroup.Queued -> R.string.taskGroupQueued
            NowGroup.Backlog -> R.string.taskGroupBacklog
            NowGroup.Landed -> R.string.taskGroupLanded
        }))

        /** The Mac's `workingRestOf`: only an active task the host reads idle rests, never a timed wait. */
        fun rest(task: BoardTask): Rest? {
            val posture = task.workPosture
            if (task.status != "active" || posture == null || posture.state != "idle") return null
            if (posture.maintainers == true || posture.outside != null) return Rest.Others
            return if (posture.putOff == "word") Rest.You else null
        }

        /**
         * The project whose tags apply (the Mac's `tagProjectOf`): the focused project while it has tags, or with no focus
         * the only project that is not archived and has tags; otherwise none, and no tag row shows.
         */
        fun tagProject(board: Board?, focus: String? = null): Board.Project? {
            if (focus != null) {
                val focused = board?.projects?.firstOrNull { it.id == focus }
                return if (focused?.tags.isNullOrEmpty()) null else focused
            }
            val tagged = (board?.projects ?: emptyList()).filter { it.archived != true && !it.tags.isNullOrEmpty() }
            return tagged.singleOrNull()
        }

        /** Whether a task carries the pressed tag (the Mac's `carriesTag`); every task does while none is pressed. */
        fun carries(task: BoardTask, tag: String?): Boolean {
            if (tag == null) return true
            if (tag == NO_TAG) return task.tags.isNullOrEmpty()
            return task.tags?.any { it.id == tag } == true
        }

        /** The one dim word a row may carry after its title (the Mac's `wordOf`). */
        fun word(words: Words, task: BoardTask): String {
            val phase = task.startAttempt?.phase
            if (phase == "preparing" || phase == "checking" || task.activity == "starting") return words(R.string.nowPanelRowStarting)
            if (task.startNotice != null) return words(R.string.nowPanelRowCouldNotStart)
            // A resting row names who holds its next move, as the Mac's `restWordOf` does.
            when (rest(task)) {
                Rest.You -> return words(R.string.nowPanelRowPutOff)
                Rest.Others -> return if (task.workPosture?.maintainers == true) words(R.string.nowPanelRowMaintainers) else task.workPosture?.outside ?: ""
                null -> {}
            }
            if (task.status == "active") {
                val reading = TaskFacts.status(words, task)
                if (reading.wait == "batch") return words(R.string.nowPanelRowBatch)
                if (reading.wait == "checks") return words(R.string.nowPanelRowChecks)
                if (reading.waitsOn != null) return words(R.string.nowPanelRowWaiting)
            }
            if (task.status != "open") return ""
            if (task.flags?.blocked == true) return words(R.string.nowPanelRowBlocked)
            if (task.flags?.held == true) return words(R.string.nowPanelRowHeld)
            // The Mac's `wordOf`: a task assigned to the first mate, handed or not, says whose it is; a wait says itself first.
            if (task.firstmate != null) return words(R.string.nowPanelRowFirstmate)
            task.foundOn?.let { return words(R.string.nowPanelRowFoundOn, "key" to it) }
            return ""
        }

        /** A row's short state, as the iPhone's row says it (`PhoneTask.state`). */
        fun state(words: Words, task: BoardTask): String {
            val phase = task.startAttempt?.phase
            return when {
                task.status == "done" -> words(R.string.phoneWorkStateDone)
                task.status == "dropped" -> words(R.string.phoneWorkStateDropped)
                task.waitingCardId != null || task.answerNoteId != null -> words(R.string.phoneWorkStateWaitingOnYou)
                phase == "preparing" || phase == "checking" -> words(R.string.phoneWorkStateStarting)
                task.blockedBy.isNotEmpty() -> words(R.string.phoneWorkStateWaitingOnTask)
                // Working though no crewmate holds it, as the Mac's row and summary read a task handed to the first mate.
                task.status == "open" && task.firstmate == "handed" -> "${words(R.string.phoneWorkStateWorking)} · ${words(R.string.taskStatusWithFirstmate)}"
                task.status == "open" -> words(if (task.startPolicy == "on-request") R.string.phoneWorkStateBacklog else R.string.phoneWorkStateQueued)
                else -> words(when (task.activity) {
                    "running" -> R.string.phoneWorkStateWorking
                    "starting" -> R.string.phoneWorkStateStarting
                    "interrupted" -> R.string.phoneWorkStateInterrupted
                    // An interrupt the phone sent and its computer has not shown yet.
                    "stopping" -> R.string.phoneWorkStateStopping
                    "idle" -> R.string.phoneWorkStateIdle
                    else -> R.string.phoneWorkStateNotStarted
                })
            }
        }

        /**
         * Text as the Mac's task search compares it (`foldForSearch`): lowercase, with each typographic apostrophe and
         * quote read as the plain one a keyboard types.
         */
        fun fold(text: String): String {
            var folded = text.lowercase()
            for (quote in listOf("‘", "’", "‚", "‛", "ʼ")) folded = folded.replace(quote, "'")
            for (quote in listOf("“", "”", "„", "‟")) folded = folded.replace(quote, "\"")
            return folded
        }
    }
}
