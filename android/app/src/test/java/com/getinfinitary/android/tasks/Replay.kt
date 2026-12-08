package com.getinfinitary.android.tasks

import org.json.JSONObject
import org.junit.Assert.fail

/** A fixture the iPhone's tests replay, read from ios/.../Tests/InfinitaryKitTests/Fixtures, which the build adds to the test resources. */
internal fun fixture(name: String): JSONObject {
    val stream = Replay::class.java.classLoader!!.getResourceAsStream(name) ?: error("No fixture $name on the test classpath")
    return JSONObject(stream.bufferedReader().use { it.readText() })
}

/**
 * Every comparison of a replay, kept so one run names each case that differs, as the iPhone's `#expect` goes on past a
 * miss; `done` fails with all of them.
 */
internal class Replay {
    private val misses = mutableListOf<String>()

    fun expect(what: String, want: Any?, got: Any?) {
        if (want != got) misses += "$what: wanted <$want>, got <$got>"
    }

    fun expect(what: String, holds: Boolean) {
        if (!holds) misses += what
    }

    fun done() {
        if (misses.isNotEmpty()) fail("${misses.size} differ:\n" + misses.joinToString("\n"))
    }
}
