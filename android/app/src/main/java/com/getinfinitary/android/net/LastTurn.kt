package com.getinfinitary.android.net

import org.json.JSONObject

/**
 * One round of the conversation as `inf:conversation:last-turn` answers it (docs/contract.json): the captain's line and
 * the first mate's reply, which is null while it has not answered yet.
 */
data class Round(
    /** What the captain typed (`words`, else `you`, which carries the files' previews), else the first file's name; null for a picture alone. */
    val you: String?,
    val reply: String?,
    val problem: Boolean,
)

/** The newest round and the one before it, which the message box shows above its field (docs/android-app.md, "The message box"). */
data class LastTurn(val newest: Round, val previous: Round?) {
    companion object {
        /** Null for a conversation with no message yet, or an answer that names no words of the captain's. */
        fun of(answer: JSONObject?): LastTurn? {
            val newest = answer?.let(::round) ?: return null
            return LastTurn(newest, answer.optJSONObject("previous")?.let(::round))
        }

        // The iPhone's `PhoneConversationRound.cue`: typed words first, never a file's preview the first mate read.
        private fun round(json: JSONObject): Round? {
            if (!json.has("you")) return null
            val reply = json.optJSONObject("reply")
            val typed = (if (json.has("words")) json.optString("words") else json.optString("you")).takeIf { it.isNotBlank() }
            return Round(
                you = typed ?: json.optJSONArray("files")?.optJSONObject(0)?.optString("name")?.takeIf { it.isNotEmpty() },
                reply = reply?.optString("text")?.takeIf { reply.has("text") },
                problem = reply?.optBoolean("problem") == true,
            )
        }
    }
}
