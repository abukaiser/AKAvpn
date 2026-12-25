package com.akavpn.app.data

import android.content.Context
import androidx.core.content.edit
import java.time.LocalDate

/** Data sent through the VPN on one day. */
data class DayUsage(val day: LocalDate, val rx: Long, val tx: Long) {
    val total get() = rx + tx
}

/** Daily totals of VPN traffic. Only byte counts, never what was visited; kept on this phone for [KEEP_DAYS] days. */
class UsageStore(context: Context, private val today: () -> LocalDate = LocalDate::now) {
    private val prefs = context.getSharedPreferences("usage", Context.MODE_PRIVATE)
    private val pending = HashMap<LocalDate, LongArray>()

    /** Counts traffic; written to storage by [flush], so not once every second. */
    @Synchronized
    fun add(rx: Long, tx: Long) {
        if (rx <= 0 && tx <= 0) return
        val p = pending.getOrPut(today()) { LongArray(2) }
        p[0] += rx.coerceAtLeast(0)
        p[1] += tx.coerceAtLeast(0)
    }

    @Synchronized
    fun flush() {
        if (pending.isEmpty()) return
        val oldest = today().minusDays(KEEP_DAYS.toLong())
        prefs.edit {
            for ((day, p) in pending) {
                val saved = read(day)
                putString(day.toString(), "${saved.rx + p[0]},${saved.tx + p[1]}")
            }
            prefs.all.keys.filter { key -> runCatching { LocalDate.parse(key) < oldest }.getOrDefault(true) }.forEach { remove(it) }
        }
        pending.clear()
    }

    /** The last [days] days, oldest first, today last. Days without VPN traffic are 0. */
    @Synchronized
    fun last(days: Int): List<DayUsage> {
        flush()
        val now = today()
        return (days - 1 downTo 0).map { read(now.minusDays(it.toLong())) }
    }

    @Synchronized
    fun clear() {
        pending.clear()
        prefs.edit { clear() }
    }

    private fun read(day: LocalDate): DayUsage {
        val p = prefs.getString(day.toString(), null)?.split(',')?.mapNotNull { it.toLongOrNull() }
        return if (p?.size == 2) DayUsage(day, p[0], p[1]) else DayUsage(day, 0, 0)
    }

    companion object {
        const val KEEP_DAYS = 60
    }
}
