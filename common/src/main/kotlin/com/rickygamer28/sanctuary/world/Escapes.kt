package com.rickygamer28.sanctuary.world

import com.rickygamer28.sanctuary.SanctuaryConfig
import com.rickygamer28.sanctuary.data.Sanctuary
import java.util.UUID

/**
 * No closed pits in the mountains. Players can't break blocks in a sanctuary, so a hollow whose sides are cliffs all
 * round (a canyon in the dragons' crags that ends blind at both ends, a deep hole in a plateau's top) is a trap for
 * whoever falls in. In the mountain habitats every spot gets a way out: from each one there's a walk to open
 * ground, nowhere climbing more than a block at a time. Where there's none, the pit is filled just enough for one:
 * its floor rises a block at a time from its rim inwards, so it becomes a shallow bowl. Everything that already has
 * a way out (open canyons, valleys, slopes) is left exactly as it is, and so are lakes, rivers and the level aprons
 * in front of the cave mouths (whose way out is through the caves).
 *
 * Worked out once per habitat from the land's own shape (the same every time), and kept until the layout changes.
 */
object Escapes {
    private class Lift(val key: Long, val minX: Int, val minZ: Int, val w: Int, val d: Int, val up: ByteArray, val why: Array<String>, val h: IntArray, val e: IntArray, val from: IntArray)

    private val cache = HashMap<UUID, HashMap<String, Lift>>()

    /** Working one out (the land's heights are asked for then without the lift, and not remembered). */
    @Volatile var busy = false
        private set

    fun forget(id: UUID) { cache.remove(id) }

    /** The habitats it looks after: the mountains (the others are rolling land, open all round). */
    private val ZONES = Caves.MOUNTAINS

    /** What the land's shape depends on (if any of it changes, the pits are worked out again). */
    private fun key(s: Sanctuary): Long {
        var k = s.layoutSalt * 1_000_003L + s.size.radius * 31L + s.unlocked.hashCode() * 7L + s.center.hashCode() +
            s.looksKey() * 13L + s.customSubs.hashCode() * 5L + s.customPockets.hashCode() * 11L + s.routeStyle * 17L +
            s.riverStyle * 19L + s.caveStyle * 23L + s.pocketStyle * 37L +
            (if (runCatching { SanctuaryConfig.reshapeTerrain.get() }.getOrDefault(true)) 1 else 0) +
            (if (runCatching { SanctuaryConfig.caves.get() }.getOrDefault(true)) 2 else 0) +
            (if (Rivers.enabled(s)) 4 else 0) + runCatching { SanctuaryConfig.townPercent.get() }.getOrDefault(0) * 41L
        for ((z, hb) in s.habitats) k = k * 31 + z.hashCode() + hb.x * 131L + hb.z * 17L + (hb.radial * 7).toLong() + (hb.along * 3).toLong()
        return k
    }

    /** The height [h] of column (x, z), raised where it's at the bottom of a pit with no way out. */
    fun lift(s: Sanctuary, x: Int, z: Int, h: Int, ring: List<String>): Int {
        if (busy) return h
        var key = Long.MIN_VALUE
        var best = 0
        for (zone in ZONES) {
            val hb = s.habitats[zone] ?: continue
            if (zone !in s.unlocked) continue
            val reach = reach(hb)
            if (x < hb.x - reach || x > hb.x + reach || z < hb.z - reach || z > hb.z + reach) continue
            if (key == Long.MIN_VALUE) key = key(s)
            val map = cache.getOrPut(s.id) { HashMap() }
            var l = map[zone]
            if (l == null || l.key != key) {
                l = com.rickygamer28.sanctuary.Perf.time("escapes.build") { build(s, zone, ring, key) }
                map[zone] = l
            }
            if (x < l.minX || z < l.minZ || x >= l.minX + l.w || z >= l.minZ + l.d) continue
            best = maxOf(best, l.up[(x - l.minX) * l.d + (z - l.minZ)].toInt())
        }
        return h + best
    }

    /** Every column raised (packed x, z), in the awake mountain habitats. */
    fun raised(s: Sanctuary, ring: List<String>): List<Long> {
        val out = ArrayList<Long>()
        for (zone in ZONES) {
            val hb = s.habitats[zone] ?: continue
            if (zone !in s.unlocked) continue
            // (worked out now if it isn't yet)
            lift(s, hb.x, hb.z, 0, ring)
            val l = cache[s.id]?.get(zone) ?: continue
            for (i in 0 until l.w) for (j in 0 until l.d) if (l.up[i * l.d + j] > 0)
                out += ((l.minX + i).toLong() shl 32) or ((l.minZ + j).toLong() and 0xFFFFFFFFL)
        }
        return out
    }

    /** For the self-test: what the pit filling makes of column (x, z). */
    fun explain(s: Sanctuary, x: Int, z: Int, ring: List<String>): String {
        val out = ArrayList<String>()
        for (zone in ZONES) {
            val hb = s.habitats[zone] ?: continue
            if (zone !in s.unlocked) continue
            val reach = reach(hb)
            if (x < hb.x - reach || x > hb.x + reach || z < hb.z - reach || z > hb.z + reach) continue
            lift(s, hb.x, hb.z, 0, ring)
            val l = cache[s.id]?.get(zone) ?: continue
            val k = (x - l.minX) * l.d + (z - l.minZ)
            out += "$zone up=${l.up[k]} ground ${l.h[k]}" + (if (l.why[k].isNotEmpty()) " (${l.why[k]})" else if (l.e[k] == Int.MAX_VALUE) " (never reached)" else " (way out from ${l.e[k]})")
        }
        busy = true
        val raw = try { BiomeDresser.targetHeight(s, x, z, ring) } finally { busy = false }
        return "pits: raw $raw, " + (if (out.isEmpty()) "in no mountain's area" else out.joinToString("; "))
    }

    /** For the self-test: the way out of column (x, z) the land's shape has, step by step (x, z, height). */
    fun way(s: Sanctuary, x: Int, z: Int, ring: List<String>): List<Triple<Int, Int, Int>> {
        for (zone in ZONES) {
            val hb = s.habitats[zone] ?: continue
            if (zone !in s.unlocked) continue
            val reach = reach(hb)
            if (x < hb.x - reach || x > hb.x + reach || z < hb.z - reach || z > hb.z + reach) continue
            lift(s, hb.x, hb.z, 0, ring)
            val l = cache[s.id]?.get(zone) ?: continue
            var k = (x - l.minX) * l.d + (z - l.minZ)
            val out = ArrayList<Triple<Int, Int, Int>>()
            while (k >= 0 && out.size < 2000) {
                out += Triple(l.minX + k / l.d, l.minZ + k % l.d, l.h[k])
                k = l.from[k]
            }
            return out
        }
        return emptyList()
    }

    private fun reach(hb: ZoneLayout.Habitat) = (maxOf(hb.radial, hb.along) + 14).toInt()

    private fun build(s: Sanctuary, zone: String, ring: List<String>, key: Long): Lift {
        val hb = s.habitats[zone]!!
        val reach = reach(hb)
        val minX = hb.x - reach
        val minZ = hb.z - reach
        val w = reach * 2 + 1
        val d = reach * 2 + 1
        val n = w * d
        val h = IntArray(n)
        // seeds: what has a way out already (water, the cave mouths and their aprons, sleeping habitats' flat meadows,
        // and the edges of the part looked at). The land of the habitats around takes part as it is: the border
        // between two mountains can be a cliff too.
        val seed = BooleanArray(n)
        val why = Array(n) { "" }
        busy = true
        try {
            val rim = s.size.radius - 8
            for (i in 0 until w) for (j in 0 until d) {
                val x = minX + i
                val z = minZ + j
                val k = i * d + j
                val dx = x - s.center.x
                val dz = z - s.center.z
                if (dx * dx + dz * dz > rim * rim) { seed[k] = true; why[k] = "by the wall"; continue }
                val hit = ZoneLayout.locate(s, x, z, ring)
                if (hit == null || hit.zone !in s.unlocked) { seed[k] = true; why[k] = "asleep or off the map"; continue }
                h[k] = BiomeDresser.targetHeight(s, x, z, ring)
                why[k] = when {
                    i == 0 || j == 0 || i == w - 1 || j == d - 1 -> "edge"
                    h[k] <= BiomeDresser.WATER_Y + 1 -> "water"
                    Caves.apron(s, x, z, only = null) > 0.0 -> "cave apron"
                    Caves.at(s, x, z)?.mouth == true -> "cave mouth"
                    else -> ""
                }
                if (why[k].isNotEmpty()) seed[k] = true
            }
        } finally {
            busy = false
        }
        // from the ways out inwards: the lowest each spot can be and still step up to a neighbour that has a way out
        // (a block at a time; dropping is always fine)
        val e = IntArray(n) { Int.MAX_VALUE }
        // (where each one's way out goes next: for the self-test)
        val from = IntArray(n) { -1 }
        val queue = java.util.PriorityQueue<Long>()
        fun push(k: Int, v: Int) { e[k] = v; queue.add((v.toLong() + (1L shl 30) shl 32) or k.toLong()) }
        for (k in 0 until n) if (seed[k] && h[k] != 0) push(k, h[k])
        // (seeds outside the habitat have no height worked out: from them, any neighbour gets out)
        for (k in 0 until n) if (seed[k] && h[k] == 0) e[k] = Int.MIN_VALUE
        for (k in 0 until n) if (seed[k] && h[k] == 0) {
            val i = k / d
            val j = k % d
            for ((oi, oj) in STEPS) {
                val ni = i + oi
                val nj = j + oj
                if (ni < 0 || nj < 0 || ni >= w || nj >= d) continue
                val m = ni * d + nj
                if (!seed[m] && h[m] < e[m]) push(m, h[m])
            }
        }
        // (each spot's level is settled once, when it's taken from the queue, from a neighbour whose own level was
        // settled before it: a way out always leads to a seed. Two spots at the bottom of a pit can't each count
        // on the other as their way out.)
        val done = java.util.BitSet(n)
        while (queue.isNotEmpty()) {
            val top = queue.poll()
            val k = (top and 0xFFFFFFFFL).toInt()
            val v = ((top ushr 32) - (1L shl 30)).toInt()
            if (v > e[k] || done.get(k)) continue
            done.set(k)
            val i = k / d
            val j = k % d
            for ((oi, oj) in STEPS) {
                val ni = i + oi
                val nj = j + oj
                if (ni < 0 || nj < 0 || ni >= w || nj >= d) continue
                val m = ni * d + nj
                if (seed[m] || done.get(m)) continue
                val c = maxOf(h[m], v - 1)
                if (c < e[m]) { from[m] = k; push(m, c) }
            }
        }
        val up = ByteArray(n)
        var filled = 0
        for (k in 0 until n) {
            if (seed[k] || e[k] == Int.MAX_VALUE) continue
            val lift = e[k] - h[k]
            if (lift > 0) { up[k] = lift.coerceAtMost(120).toByte(); filled++ }
        }
        if (filled > 0) com.rickygamer28.sanctuary.CobblemonSanctuary.LOGGER.debug("Sanctuary: {} columns of closed pits in the {} habitat raised to have a way out", filled, zone)
        return Lift(key, minX, minZ, w, d, up, why, h, e, from)
    }

    private val STEPS = arrayOf(1 to 0, -1 to 0, 0 to 1, 0 to -1)
}
