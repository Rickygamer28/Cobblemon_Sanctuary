package com.rickygamer28.sanctuary

/**
 * Time spent in each of the valley's systems: totals for the self-test's report, and, in any game, a warning in the
 * log when one of them takes long enough in one go to hold the server up (with its name, so it can be found and
 * made lighter).
 */
object Perf {
    private val total = HashMap<String, Long>()
    private val calls = HashMap<String, Int>()
    private val worst = HashMap<String, Long>()
    /** One call this long (in ns) holds the server up noticeably: it's written in the log. */
    const val SLOW = 120_000_000L
    private val lastWarn = HashMap<String, Long>()
    private val slowCount = HashMap<String, Int>()

    inline fun <T> time(name: String, f: () -> T): T {
        val t0 = System.nanoTime()
        try {
            return f()
        } finally {
            done(name, System.nanoTime() - t0)
        }
    }

    fun done(name: String, nanos: Long) {
        if (SelfTest.active) add(name, nanos)
        if (nanos >= SLOW) slow(name, nanos)
    }

    /** A slow call: in the log, at most once a minute for each part (with how many there were since). */
    private fun slow(name: String, nanos: Long) {
        val now = System.currentTimeMillis()
        val n = (slowCount[name] ?: 0) + 1
        if (now - (lastWarn[name] ?: 0L) < 60_000L) { slowCount[name] = n; return }
        lastWarn[name] = now
        slowCount[name] = 0
        CobblemonSanctuary.LOGGER.warn("Sanctuary: '{}' took {} ms in one go{} (this holds the server up; please send this log to the mod's author)",
            name, nanos / 1_000_000, if (n > 1) " ($n slow times in the last minute)" else "")
    }

    fun add(name: String, nanos: Long) {
        total[name] = (total[name] ?: 0L) + nanos
        calls[name] = (calls[name] ?: 0) + 1
        if (nanos > (worst[name] ?: 0L)) worst[name] = nanos
    }

    /** Totals since the last reset, the costliest first: total ms, calls, average and worst ms per call. */
    fun report(): String = total.entries.sortedByDescending { it.value }.joinToString(", ") { (k, v) ->
        val n = calls[k] ?: 1
        "$k ${"%.0f".format(v / 1e6)}ms/${n}x (avg ${"%.2f".format(v / 1e6 / n)}, worst ${"%.1f".format((worst[k] ?: 0L) / 1e6)})"
    }

    fun reset() { total.clear(); calls.clear(); worst.clear() }
}
