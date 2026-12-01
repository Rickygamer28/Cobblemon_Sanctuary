package com.rickygamer28.sanctuary

/**
 * Time spent in each of the valley's systems, for the self-test's report (does nothing outside the self-test).
 */
object Perf {
    private val total = HashMap<String, Long>()
    private val calls = HashMap<String, Int>()
    private val worst = HashMap<String, Long>()

    inline fun <T> time(name: String, f: () -> T): T {
        if (!SelfTest.active) return f()
        val t0 = System.nanoTime()
        try {
            return f()
        } finally {
            add(name, System.nanoTime() - t0)
        }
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
