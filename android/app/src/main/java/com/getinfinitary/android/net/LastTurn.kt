package com.getinfinitary.android.net

import org.json.JSONObject

/**
 * One round of the conversation as `inf:conversation:last-turn` answers it (docs/contract.json): the captain's words,
 * whether they carried pictures, and the first mate's reply, which is null while it has not answered yet.
 */
data class Round(val you: String, val pictures: Boolean, val reply: String?, val problem: Boolean, val takenBack: Boolean)

/** The newest round and the one before it, which the message box shows above its field (docs/android.md, "The message box"). */
data class LastTurn(val newest: Round, val previous: Round?) {
    companion object {
        /** Null for a conversation with no message yet, or an answer that names no words of the captain's. */
        fun of(answer: JSONObject?): LastTurn? {
            val newest = answer?.let(::round) ?: return null
            return LastTurn(newest, answer.optJSONObject("previous")?.let(::round))
        }

        private fun round(json: JSONObject): Round? {
            if (!json.has("you")) return null
            val reply = json.optJSONObject("reply")
            return Round(
                you = json.optString("you"),
                // A message that was only a picture keeps its words empty and names it among its files.
                pictures = (json.optJSONArray("files")?.length() ?: 0) > 0,
                reply = reply?.optString("text")?.takeIf { reply.has("text") },
                problem = reply?.optBoolean("problem") == true,
                takenBack = json.optBoolean("takenBack"),
            )
        }
    }
}
