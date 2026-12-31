package com.rickygamer28.sanctuary

/**
 * For the self-test: where the server thread spends its time, by sampling its stack every few milliseconds from a
 * thread of its own (what's on top, and every method on the way there, counted once per sample). Shows what the
 * valley's building really costs: the builder itself, lighting, chunk loading, block updates…
 */
object Sampler {
    @Volatile private var thread: Thread? = null
    @Volatile private var running = false
    private val leaf = HashMap<String, Int>()
    private val inclusive = HashMap<String, Int>()
    private var samples = 0

    fun start(target: Thread) {
        if (running) return
        running = true
        thread = Thread({
            while (running) {
                try {
                    Thread.sleep(4)
                    val st = target.stackTrace
                    if (st.isEmpty()) continue
                    synchronized(this) {
                        samples++
                        val top = st.firstOrNull { !it.className.startsWith("java.lang.Thread") && !it.className.startsWith("jdk.internal") } ?: st[0]
                        leaf.merge("${top.className.substringAfterLast('.')}.${top.methodName}", 1, Int::plus)
                        val seen = HashSet<String>()
                        for (f in st.take(80)) {
                            val k = "${f.className.substringAfterLast('.')}.${f.methodName}"
                            if (seen.add(k)) inclusive.merge(k, 1, Int::plus)
                        }
                    }
                } catch (_: InterruptedException) { break } catch (_: Throwable) {}
            }
        }, "sanctuary-selftest-sampler").also { it.isDaemon = true; it.start() }
    }

    fun stop() { running = false; thread?.interrupt(); thread = null }

    /** The busiest methods since the last report (share of samples), and starts counting again. */
    fun report(): String = synchronized(this) {
        if (samples == 0) return "no samples"
        fun top(m: Map<String, Int>, n: Int) = m.entries.sortedByDescending { it.value }.take(n).joinToString(", ") { "${it.key} ${"%.1f".format(it.value * 100.0 / samples)}%" }
        val out = "$samples samples; on top: ${top(leaf, 25)}\n  on the way (inclusive): ${top(inclusive, 60)}"
        leaf.clear(); inclusive.clear(); samples = 0
        out
    }
}
