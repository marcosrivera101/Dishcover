package app.godishcover.data

import java.time.Instant
import java.time.ZoneId

/** Open or closed right now, from the weekly hours the server job stores on each place. */
object Hours {
    private const val WEEK = 7 * 24 * 60
    private val DAYS = listOf("Sunday", "Monday", "Tuesday", "Wednesday", "Thursday", "Friday", "Saturday")

    fun known(p: Place?) = p != null && p.hours.size >= 2

    /** Minutes since Sunday 00:00 in the place's own time zone. */
    private fun weekMinute(p: Place, at: Long): Int {
        val zone = runCatching { ZoneId.of(p.tz) }.getOrDefault(ZoneId.systemDefault())
        val t = Instant.ofEpochMilli(at).atZone(zone)
        return (t.dayOfWeek.value % 7) * 1440 + t.hour * 60 + t.minute
    }

    private fun periods(p: Place) = p.hours.chunked(2).filter { it.size == 2 }.map { it[0].toInt() to it[1].toInt() }

    /** True open, false closed, null when the hours aren't known. */
    fun isOpen(p: Place?, at: Long = System.currentTimeMillis()): Boolean? {
        if (p == null || !known(p)) return null
        val m = weekMinute(p, at)
        return periods(p).any { (s, e) -> m in s until e || (m + WEEK) in s until e }
    }

    /** "Open until 9 PM", "Open 24 hours", "Opens at 11 AM", "Opens Tuesday 11 AM", or null when unknown. */
    fun label(p: Place?, at: Long = System.currentTimeMillis()): String? {
        if (p == null || !known(p)) return null
        val m = weekMinute(p, at)
        val ps = periods(p)
        val current = ps.firstOrNull { (s, e) -> m in s until e } ?: ps.firstOrNull { (s, e) -> (m + WEEK) in s until e }
            ?.let { (s, e) -> s - WEEK to e - WEEK }
        if (current != null) {
            // Follow back-to-back periods (e.g. 11 PM to midnight, then midnight to 2 AM) to the real closing time.
            var end = current.second
            var guard = 0
            while (guard++ < 14) {
                val next = ps.firstOrNull { (s, _) -> s == end || s == end - WEEK || s == end + WEEK } ?: break
                end += next.second - next.first
                if (end - m >= WEEK) return "Open 24 hours"
            }
            if (end - m >= WEEK) return "Open 24 hours"
            return "Open until ${clock(end)}"
        }
        val next = ps.map { (s, _) -> if (s > m) s else s + WEEK }.minOrNull() ?: return "Closed"
        val days = next / 1440 - m / 1440
        val time = clock(next)
        return when (days) {
            0 -> "Closed · opens at $time"
            1 -> "Closed · opens tomorrow $time"
            else -> "Closed · opens ${DAYS[(next / 1440) % 7]} $time"
        }
    }

    private fun clock(min: Int): String {
        val m = Math.floorMod(min, 1440)
        val h = m / 60
        val mm = m % 60
        if (m == 0) return "midnight"
        if (m == 720) return "noon"
        val h12 = if (h % 12 == 0) 12 else h % 12
        return h12.toString() + (if (mm == 0) "" else ":%02d".format(mm)) + if (h < 12) " AM" else " PM"
    }
}
