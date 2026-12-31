package com.nexofiles.app.core

import android.os.Build
import android.os.SystemClock

/** Timings of this run, kept in memory only, to compare versions on a real device. */
object Metrics {
    private class Series { val values = ArrayDeque<Pair<Long, Int>>() }
    private val series = LinkedHashMap<String, Series>()

    @Synchronized fun record(name: String, millis: Long, items: Int = 0) {
        val s = series.getOrPut(name) { Series() }
        s.values.addLast(millis to items)
        if (s.values.size > 100) s.values.removeFirst()
    }
    inline fun <T> measure(name: String, count: (T) -> Int = { 0 }, block: () -> T): T {
        val start = SystemClock.elapsedRealtime()
        return block().also { record(name, SystemClock.elapsedRealtime() - start, count(it)) }
    }
    @Synchronized fun report(version: String): String = buildString {
        append("Nexo Files $version · ${Build.MANUFACTURER} ${Build.MODEL} · Android ${Build.VERSION.RELEASE}\n")
        if (series.isEmpty()) append("Aún no hay mediciones.")
        series.forEach { (name, s) ->
            val times = s.values.map { it.first }.sorted()
            append("$name: mediana ${times[times.size / 2]} ms, máximo ${times.last()} ms, ${times.size} medidas, hasta ${s.values.maxOf { it.second }} elementos\n")
        }
    }.trim()
}
