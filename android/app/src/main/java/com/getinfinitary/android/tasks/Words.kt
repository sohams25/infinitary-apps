package com.getinfinitary.android.tasks

import android.content.Context
import com.getinfinitary.android.R
import com.getinfinitary.android.ui.fill
import java.text.NumberFormat
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import java.util.TimeZone

/**
 * The catalog's words for the task rules, in the phone's language: a message by its id with its `{name}` values filled,
 * and a plural chosen by the value it counts. Every word the rules say comes through here, so a test reads English.
 */
class Words(val context: Context) {
    operator fun invoke(id: Int, vararg fills: Pair<String, Any>): String =
        context.getString(id).fill(*fills.map { (name, value) -> name to value.toString() }.toTypedArray())

    /** A plural message counted by `count`; `{count}` is filled with it unless `fills` names it. */
    fun count(id: Int, count: Int, vararg fills: Pair<String, Any>): String =
        context.resources.getQuantityString(id, count)
            .fill(*fills.map { (name, value) -> name to value.toString() }.toTypedArray(), "count" to count.toString())

    val locale: Locale get() = context.resources.configuration.locales[0]

    /**
     * The language the catalog words the phone in: the phone's own when the build wrote its strings, English otherwise,
     * as the iPhone's `PhoneWords.language` reads the localization iOS chose.
     */
    val language: String get() = locale.language.takeIf { it in CATALOG_LANGUAGES } ?: "en"

    companion object {
        /** The languages android/app/build.gradle.kts writes besides English (`catalogLanguages`). */
        private val CATALOG_LANGUAGES = setOf("ar", "de", "es", "fr", "ja", "ko", "pt", "zh")

        /** Words led by a capital, as a heading reads the Mac's lowercase group name (`PhoneWords.sentence`). */
        fun sentence(words: String): String {
            if (words.isEmpty()) return words
            val first = words.codePointAt(0)
            val width = Character.charCount(first)
            return String(Character.toChars(first)).uppercase() + words.substring(width)
        }
    }
}

val Context.words: Words get() = Words(this)

/**
 * Every age, duration, time and list the task rules write, as the iPhone's `PhoneFormats` writes them
 * (src/shared/i18n/format.ts on the Mac). The short unit forms are the catalog's `phoneFormat…` messages.
 */
object Formats {
    private fun whole(words: Words, number: Int): String =
        NumberFormat.getIntegerInstance(words.locale).apply { isGroupingUsed = false }.format(number)

    /** `now`, `5m`, `2h`, `3d` (`feedRelativeAge`, src/shared/relativeAge.ts). */
    fun relativeAge(words: Words, at: Double, now: Double): String {
        val seconds = Math.floor(maxOf(0.0, now - at) / 1000).toLong()
        if (seconds < 60) return words(R.string.phoneFormatNow)
        val minutes = (seconds / 60).toInt()
        if (minutes < 60) return words(R.string.phoneFormatMinutes, "minutes" to whole(words, minutes))
        val hours = minutes / 60
        return if (hours < 24) words(R.string.phoneFormatHours, "hours" to whole(words, hours))
        else words(R.string.phoneFormatDays, "days" to whole(words, hours / 24))
    }

    /** Whole minutes as 2d 3h, 1h 35m or 4m (`formatDurationShort`, src/shared/quotaSignals.ts). */
    fun durationShort(words: Words, ms: Double): String {
        // Math.round rounds a half up, which for the non-negative totals kept here is the Mac's away from zero.
        val total = maxOf(0L, Math.round(ms / 60_000)).toInt()
        val days = total / (60 * 24)
        val hours = (total % (60 * 24)) / 60
        val minutes = total % 60
        val d = whole(words, days)
        val h = whole(words, hours)
        val m = whole(words, minutes)
        if (days > 0) return if (hours > 0) words(R.string.phoneFormatDaysHours, "days" to d, "hours" to h) else words(R.string.phoneFormatDays, "days" to d)
        if (hours > 0) return if (minutes > 0) words(R.string.phoneFormatHoursMinutes, "hours" to h, "minutes" to m) else words(R.string.phoneFormatHours, "hours" to h)
        return words(R.string.phoneFormatMinutes, "minutes" to m)
    }

    /** A checks run's length: `under 1m`, `15m`, `1h 05m`. */
    fun checksDuration(words: Words, ms: Double): String {
        val minutes = Math.floor(maxOf(0.0, ms) / 60_000).toInt()
        if (minutes < 1) return words(R.string.phoneFormatUnderMinute)
        if (minutes < 60) return words(R.string.phoneFormatMinutes, "minutes" to whole(words, minutes))
        val rest = NumberFormat.getIntegerInstance(words.locale).apply { isGroupingUsed = false; minimumIntegerDigits = 2 }.format(minutes % 60)
        return words(R.string.phoneFormatHoursMinutes, "hours" to whole(words, minutes / 60), "minutes" to rest)
    }

    /** Items as one list: `a, b and c` in English, as the Mac has always written them, the language's own form otherwise. */
    fun list(words: Words, items: List<String>): String {
        if (words.language == "en") {
            if (items.size < 2) return items.joinToString("")
            return "${items.dropLast(1).joinToString(", ")} and ${items.last()}"
        }
        return android.icu.text.ListFormatter.getInstance(words.locale).format(items)
    }

    /** The time of day with its zone, and the date in front when it is not today, as the Mac's clock writes it. */
    fun clock(words: Words, at: Double, now: Double, zone: TimeZone = TimeZone.getDefault()): String {
        fun day(ms: Double) = Calendar.getInstance(zone).apply { timeInMillis = ms.toLong() }.let { it.get(Calendar.YEAR) * 1000 + it.get(Calendar.DAY_OF_YEAR) }
        val skeleton = if (day(at) == day(now)) "jmmz" else "MMMdjmmz"
        val pattern = android.text.format.DateFormat.getBestDateTimePattern(words.locale, skeleton)
        return SimpleDateFormat(pattern, words.locale).apply { timeZone = zone }.format(Date(at.toLong()))
    }
}
