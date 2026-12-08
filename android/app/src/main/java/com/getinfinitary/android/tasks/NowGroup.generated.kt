// Written by scripts/generate-phone-contract.ts from src/shared/nowPanel.ts; never edit it by hand.
package com.getinfinitary.android.tasks

/** The Now panel's groups, in its order (`NOW_GROUPS`); `id` is the computer's name for each. */
enum class NowGroup(val id: String) {
    Waiting("waiting"), Working("working"), Queued("queued"), Backlog("backlog"), Landed("landed");

    companion object {
        fun byId(id: String?): NowGroup? = entries.firstOrNull { it.id == id }

        /** The computer's `nowGroupOf`, read from a table over the facts a board row gives. */
        fun reading(
            status: String, work: Boolean, required: Boolean, waiting: Boolean, starting: Boolean, onRequest: Boolean,
            minimized: Boolean, backlog: Boolean, handed: Boolean,
        ): NowGroup? {
            val state = STATUSES.indexOf(status)
            if (state < 0) return null
            val bits = (if (handed) 128 else 0) + (if (backlog) 64 else 0) + (if (minimized) 32 else 0) + (if (work) 16 else 0) +
                (if (required) 8 else 0) + (if (waiting) 4 else 0) + (if (starting) 2 else 0) + (if (onRequest) 1 else 0)
            return READINGS[state * 256 + bits].takeIf { it != '-' }?.let { entries[it - '0'] }
        }

        private val STATUSES = listOf("open", "active", "done", "dropped")
        private const val READINGS =
            "2322000000000000232200000000000000000000000000000000000000000000" +
            "2322000000000000232200000000000000000000000000000000000000000000" +
            "1122000000000000112200000000000000000000000000000000000000000000" +
            "1122000000000000112200000000000000000000000000000000000000000000" +
            "1122000000000000112200000000000000000000000000000000000000000000" +
            "3322000000000000332200000000000000000000000000000000000000000000" +
            "1122000000000000112200000000000000000000000000000000000000000000" +
            "3322000000000000332200000000000000000000000000000000000000000000" +
            "--------44444444444444444444444400000000000000000000000000000000" +
            "--------44444444444444444444444400000000000000000000000000000000" +
            "--------44444444444444444444444400000000000000000000000000000000" +
            "--------44444444444444444444444400000000000000000000000000000000" +
            "--------------------------------00000000000000000000000000000000" +
            "--------------------------------00000000000000000000000000000000" +
            "--------------------------------00000000000000000000000000000000" +
            "--------------------------------00000000000000000000000000000000"
    }
}
