package com.rickygamer28.sanctuary.world

import com.rickygamer28.sanctuary.Sanctuaries
import com.rickygamer28.sanctuary.data.Sanctuary
import java.util.UUID

/**
 * The valley's plan: the height of every column, worked out whole before any of it is built, from everything that
 * shapes the land (the habitats and their looks, the rivers, the routes, the caves, the pits' ways out, where the
 * landmarks and the town's buildings stand). The builder builds from it, so columns built at different times always
 * agree with each other.
 *
 * Before it's used, the plan is checked and put right where the land would trap or look wrong: a small dip nobody
 * could climb out of is filled, a lone pillar of ground is taken down to its neighbours. Once a new plan is ready
 * (when something that shapes the land changes), it's compared with the one before, and exactly the columns whose
 * height changed are built again; nothing else is touched (a finished valley that agrees with its plan stays as it
 * is). While a plan is being worked out (a slice each tick), the builder waits for it.
 */
object HeightPlan {
    private class Plan(val key: Long, val n: Int, val h: ShortArray)
    private class Work(val key: Long, val n: Int, val h: ShortArray, var next: Int, val started: Long)

    private val ready = HashMap<UUID, Plan>()
    private val work = HashMap<UUID, Work>()

    /** Set while the plan itself is worked out (its heights are the raw ones then, never the plan's). */
    @Volatile var computing = false
        private set

    /** What a plan is for: everything that shapes the land. */
    fun key(s: Sanctuary): Long = BiomeDresser.layoutKey(s)

    private fun columns(s: Sanctuary) = ColumnOrder.countWithin(s.size.radius + Sanctuaries.RIM)

    /** The planned height of column (x, z), or null (no plan for the valley as it is now, or outside it). */
    fun height(s: Sanctuary, x: Int, z: Int, key: Long): Int? {
        if (computing) return null
        val p = ready[s.id] ?: return null
        if (p.key != key) return null
        val idx = ColumnOrder.indexOf(x - s.center.x, z - s.center.z)
        if (idx < 0 || idx >= p.n) return null
        return p.h[idx].toInt()
    }

    /** Whether the plan for the valley as it is now is ready. */
    fun isReady(s: Sanctuary): Boolean = ready[s.id]?.key == key(s)

    /** How much of the plan being worked out is done (0 to 1), or null if none is. */
    fun progress(s: Sanctuary): Double? = work[s.id]?.let { it.next.toDouble() / it.n }

    fun forget(id: UUID) { ready.remove(id); work.remove(id) }

    /**
     * Makes sure the plan is the valley's current one: works on it for up to [millis] if it isn't. True when it's
     * ready (the builder may go on).
     */
    fun ensure(s: Sanctuary, millis: Long): Boolean {
        val key = key(s)
        if (ready[s.id]?.key == key) return true
        val n = columns(s)
        var w = work[s.id]
        if (w == null || w.key != key || w.n != n) { w = Work(key, n, ShortArray(n), 0, System.currentTimeMillis()); work[s.id] = w }
        val deadline = System.nanoTime() + millis * 1_000_000L
        // (the builder's own ring of habitats, as it asks for heights with)
        val ring = ZoneLayout.ring()
        computing = true
        try {
            com.rickygamer28.sanctuary.Perf.time("plan.compute") {
                while (w.next < n) {
                    val idx = w.next++
                    w.h[idx] = BiomeDresser.rawHeight(s, s.center.x + ColumnOrder.dx[idx], s.center.z + ColumnOrder.dz[idx], ring).toShort()
                    if ((idx and 255) == 0 && System.nanoTime() > deadline) break
                }
            }
        } finally {
            computing = false
        }
        if (w.next < n) return false
        work.remove(s.id)
        com.rickygamer28.sanctuary.Perf.time("plan.check") { check(s, w.h, n, ring) }
        val before = ready[s.id]
        val plan = Plan(key, n, w.h)
        ready[s.id] = plan
        if (before != null) com.rickygamer28.sanctuary.Perf.time("plan.diff") { rebuildChanged(s, before, plan) }
        Trace.note(s.center.x, s.center.z, "plan ready (${n} columns, ${System.currentTimeMillis() - w.started} ms)")
        return true
    }

    /** The columns whose planned height changed are built again (the landmarks' and dens' own ground excepted). */
    private fun rebuildChanged(s: Sanctuary, a: Plan, b: Plan) {
        var changed = 0
        for (idx in 0 until minOf(a.n, b.n)) {
            if (a.h[idx] == b.h[idx] || !s.dressed.get(idx)) continue
            val x = s.center.x + ColumnOrder.dx[idx]
            val z = s.center.z + ColumnOrder.dz[idx]
            if (Landmarks.near(s, x, z)) continue
            s.dressed.clear(idx)
            changed++
        }
        if (changed > 0) { Trace.rebuild("plan changed ($changed columns)"); s.generationDirty = true }
    }

    // ------------------------------------------------------------------ checking the plan

    private fun idx(s: Sanctuary, x: Int, z: Int, n: Int): Int = ColumnOrder.indexOf(x - s.center.x, z - s.center.z).takeIf { it in 0 until n } ?: -1

    /** Columns the plan's checks leave as they are: water, the rivers, the caves, the landmarks', outside the valley. */
    private fun fixed(s: Sanctuary, x: Int, z: Int, h: Int, r2: Int): Boolean {
        val dx = x - s.center.x; val dz = z - s.center.z
        if (dx * dx + dz * dz > r2) return true
        if (h <= BiomeDresser.WATER_Y + 1) return true
        if (Rivers.at(s, x, z) != null || Caves.at(s, x, z) != null) return true
        return Landmarks.near(s, x, z)
    }

    /**
     * Puts the plan right: lone pillars (three blocks or more over three of their four sides) come down to their
     * neighbours, then small dips (up to 20 columns, at most three deep) that only a climb of two blocks or more
     * leads out of are filled to a block under their lowest side.
     */
    private fun check(s: Sanctuary, h: ShortArray, n: Int, ring: List<String>) {
        val r = s.size.radius - 2
        val r2 = r * r
        var pillars = 0
        var dips = 0
        fun at(x: Int, z: Int): Int { val i = idx(s, x, z, n); return if (i < 0) Int.MIN_VALUE else h[i].toInt() }
        val sides = arrayOf(intArrayOf(1, 0), intArrayOf(-1, 0), intArrayOf(0, 1), intArrayOf(0, -1))
        // lone pillars
        for (i in 0 until n) {
            val x = s.center.x + ColumnOrder.dx[i]; val z = s.center.z + ColumnOrder.dz[i]
            val g = h[i].toInt()
            if (fixed(s, x, z, g, r2)) continue
            val ns = sides.map { at(x + it[0], z + it[1]) }
            if (ns.any { it == Int.MIN_VALUE }) continue
            val lower = ns.filter { it <= g - 3 }
            if (lower.size < 3) continue
            h[i] = (lower.max() + 1).coerceAtMost(g).toShort()
            pillars++
        }
        // small dips with no easy way out
        val seen = java.util.BitSet(n)
        for (i in 0 until n) {
            if (seen.get(i)) continue
            val x0 = s.center.x + ColumnOrder.dx[i]; val z0 = s.center.z + ColumnOrder.dz[i]
            val g0 = h[i].toInt()
            if (fixed(s, x0, z0, g0, r2)) continue
            // a dip starts where every side is at least as high, and one is two higher
            val ns0 = sides.map { at(x0 + it[0], z0 + it[1]) }
            if (ns0.any { it == Int.MIN_VALUE || it < g0 } || ns0.none { it >= g0 + 2 }) continue
            // grow it over the columns at its floor's height
            val cells = ArrayList<Int>()
            val queue = ArrayDeque<Int>()
            queue += i; seen.set(i)
            var ok = true
            var lowestSide = Int.MAX_VALUE
            while (queue.isNotEmpty() && ok) {
                val c = queue.removeFirst()
                cells += c
                if (cells.size > 20) { ok = false; break }
                val cx = s.center.x + ColumnOrder.dx[c]; val cz = s.center.z + ColumnOrder.dz[c]
                val cg = h[c].toInt()
                if (fixed(s, cx, cz, cg, r2)) { ok = false; break }
                for (sd in sides) {
                    val nx = cx + sd[0]; val nz = cz + sd[1]
                    val ni = idx(s, nx, nz, n)
                    if (ni < 0) { ok = false; break }
                    val ng = h[ni].toInt()
                    when {
                        ng < g0 || ng == g0 + 1 -> ok = false    // a way out (downhill, or a step up): not a dip
                        ng == g0 -> if (!seen.get(ni)) { seen.set(ni); queue += ni }
                        else -> lowestSide = minOf(lowestSide, ng)
                    }
                    if (!ok) break
                }
            }
            if (!ok || lowestSide == Int.MAX_VALUE || lowestSide - g0 > 3) continue
            val fill = lowestSide - 1
            for (c in cells) if (h[c] < fill) h[c] = fill.toShort()
            dips++
        }
        if (pillars + dips > 0) Trace.note(s.center.x, s.center.z, "plan checked: $pillars pillars taken down, $dips dips filled")
        lastCheck[s.id] = pillars to dips
    }

    /** For the self-test: what the last check put right (pillars, dips). */
    val lastCheck = HashMap<UUID, Pair<Int, Int>>()
}
