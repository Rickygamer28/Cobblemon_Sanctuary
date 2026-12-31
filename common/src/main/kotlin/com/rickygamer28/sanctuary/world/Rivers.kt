package com.rickygamer28.sanctuary.world

import com.rickygamer28.sanctuary.SanctuaryConfig
import com.rickygamer28.sanctuary.data.Sanctuary
import net.minecraft.core.BlockPos
import net.minecraft.core.Direction
import net.minecraft.util.RandomSource
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * The valley's rivers: its water joined up, the way its mountains are. Two rivers run into the lake, one from each
 * side, around the ring of habitats: each rises at a spring a little way short of the volcano and winds down
 * through the habitats on its way (narrow at first, a proper river by the time it's out in the lowlands).
 *
 * They lie at the lake's own level (all the valley's water is one level), so they can never spill: the ground is
 * only ever cut down to them, never raised. Each one's path is the cheapest way along the low ground (cutting
 * through as little hill as it can), clear of the landmarks, the town's buildings, the pockets and the caves. It's
 * worked out from the land as if every habitat were awake, so it doesn't move when one wakes up.
 */
object Rivers {
    private const val W = BiomeDresser.WATER_Y
    /** How far out from their water a river's banks are cut down towards it (less in a small valley). */
    fun bank(s: Sanctuary): Double = (12.0 * s.size.radius / 224.0).coerceIn(7.0, 12.0)

    /** How much the margins shrink in a small valley (1 from a medium one up). */
    private fun scale(s: Sanctuary): Double = (s.size.radius / 224.0).coerceIn(0.5, 1.0)
    /** The path search: a step along the ring and between distances from the middle, in blocks. */
    private const val DS = 4.0
    private const val DR = 2.0
    private const val INF = 1e18
    private const val TURN = 1.5
    /** (a path's back-pointer: it rises here) */
    private const val START: Byte = Byte.MIN_VALUE
    private val MOUNTAINS = listOf("ice", "rock", "dragon", "fire")

    /** A river: points every half block from its spring to where it runs into the lake, and its water's half width. */
    class River(val xs: DoubleArray, val zs: DoubleArray, val along: DoubleArray, val half: DoubleArray, val zones: Array<String>) {
        /** How much farther out than usual its banks reach at each point (through high land: room to slope up). */
        var wide: FloatArray? = null
        /** How sharply it bends at each point (1 / radius; + one way, - the other), for its inner and outer banks. */
        var curv: FloatArray? = null
        val size get() = xs.size
        val length get() = along[along.size - 1]
    }

    /** What a river is at a column: how far from its middle line, how wide its water is there, how far along it. */
    class Hit(val river: Int, val point: Int, val dist: Double, val half: Double, val along: Double, val length: Double, val bank: Double = 0.0) {
        /** In the river's water (not on its banks). */
        val water: Boolean get() = dist < half
    }

    /** Where a route crosses a river (where a bridge goes): its middle column, and the way the route runs there. */
    class Crossing(val route: String, val index: Int, val x: Int, val z: Int, val axis: Direction, val along: Double = 0.0) {
        val key get() = "b:$route:$index"
    }

    private class Net(val key: Long, val rivers: List<River>, val cols: HashMap<Long, Long>, val byZone: Map<String, IntArray>)

    private val nets = HashMap<java.util.UUID, Net>()

    /** Why a river couldn't be traced, last time (for the self-test). */
    val why = HashMap<String, String>()
    private val building = HashSet<java.util.UUID>()

    fun forget(id: java.util.UUID) { nets.remove(id); crossingCache.remove(id) }

    private fun pack(x: Int, z: Int): Long = (x.toLong() shl 32) or (z.toLong() and 0xFFFFFFFFL)

    /** Rivers are on (the config), the land is shaped, and the lake is awake for them to run into. */
    fun enabled(s: Sanctuary): Boolean = !com.rickygamer28.sanctuary.SelfTest.riversOff &&
        runCatching { SanctuaryConfig.rivers.get() && SanctuaryConfig.reshapeTerrain.get() }.getOrDefault(true) &&
            s.planned && "water" in s.unlocked && s.habitats.containsKey("water")

    /** How wide a river gets at most (half its water's width), by the size of the valley. */
    fun maxHalf(s: Sanctuary): Double = when {
        s.size.radius <= 160 -> 2.5
        s.size.radius <= 256 -> 3.5
        s.size.radius <= 360 -> 4.0
        else -> 4.5
    } + (if (s.riverStyle >= 2) 1.0 else 0.0) // (newer valleys: a bit wider)

    /** What the rivers' paths depend on (cheap: asked for every column). */
    private fun key(s: Sanctuary): Long {
        var k = s.layoutSalt * 1_000_003L + s.size.radius * 31L + s.center.hashCode() * 7L + s.variants.hashCode() * 13L + s.caveStyle * 101L
        k = k * 31 + (if (enabled(s)) 1 else 0) + (if (runCatching { SanctuaryConfig.caves.get() }.getOrDefault(true)) 2 else 0)
        for (m in MOUNTAINS) k = k * 3 + (if (m in s.unlocked) 1 else 0)
        var hs = 0L
        for ((z, hb) in s.habitats) hs += (z.hashCode() * 1_000_003L) xor (hb.x * 131L + hb.z * 17L + (hb.radial * 7).toLong() * 7919L + (hb.along * 3).toLong() * 104_729L)
        k = k * 31 + hs
        k = k * 31 + s.customPockets.hashCode() + s.customSubs.hashCode() * 7L + s.pocketStyle + s.routeStyle * 13L + s.riverStyle * 1_009L
        return k
    }

    private fun net(s: Sanctuary): Net? {
        val k = key(s)
        nets[s.id]?.let { if (it.key == k) return it }
        // (working it out asks for the land's shape, which never asks for the rivers: but just in case)
        if (!building.add(s.id)) return null
        try {
            val n = com.rickygamer28.sanctuary.Perf.time("rivers.build") { build(s, k) }
            nets[s.id] = n
            return n
        } finally {
            building.remove(s.id)
        }
    }

    /** The rivers of [s] (none while they're off or there's no lake). */
    fun rivers(s: Sanctuary): List<River> = net(s)?.rivers.orEmpty()

    /** The river at column (x, z), if it's in one or on its banks. */
    fun at(s: Sanctuary, x: Int, z: Int): Hit? {
        if (!s.habitats.containsKey("water")) return null
        val n = net(s) ?: return null
        if (n.rivers.isEmpty()) return null
        val v = n.cols[pack(x, z)] ?: return null
        val d = Float.fromBits((v ushr 32).toInt()).toDouble()
        val id = (v and 0xFFFFFFFFL).toInt()
        val ri = id ushr 24
        val i = id and 0xFFFFFF
        val rv = n.rivers[ri]
        return Hit(ri, i, d, rv.half[i], rv.along[i], rv.length, bank(s) + (rv.wide?.get(i) ?: 0f))
    }

    /** How far (x, z) is from the middle line of the nearest river (very far when there's none). */
    fun distance(s: Sanctuary, x: Int, z: Int): Double {
        var best = Double.MAX_VALUE
        for (rv in rivers(s)) {
            var i = 0
            while (i < rv.size) {
                val dx = rv.xs[i] - (x + 0.5)
                val dz = rv.zs[i] - (z + 0.5)
                val d = dx * dx + dz * dz
                if (d < best) best = d
                i += 2
            }
        }
        return if (best == Double.MAX_VALUE) best else sqrt(best)
    }

    /**
     * The ground at a column near a river, given what it would be without it ([h]): under the water, the river's
     * bed (shelving from a block deep at its edges to three in the middle); along it, banks cut down towards the
     * water, sometimes flush with it. Never raised. A route keeps its height on the banks (its bridge meets it there),
     * and the ground over a cave is never cut open.
     */
    fun shape(s: Sanctuary, x: Int, z: Int, h: Int, onRoute: Boolean): Int {
        val r = at(s, x, z) ?: return h
        var v: Int
        if (r.dist < r.half) {
            // (newer valleys: deeper, so bigger swimmers get through: five blocks down the middle of a big one)
            val depth = if (s.riverStyle >= 3) (2 + r.half * 0.55).roundToInt().coerceIn(2, 5) else if (r.half >= 2.6) 3 else 2
            var k = BiomeDresser.smoothstep(1 - r.dist / r.half)
            // (newest: across a bend, shelving up to a sandbar on the inside, deep right up to the outer bank)
            val side = bendSide(s, r, x, z)
            val t = r.dist / r.half
            if (side > 0) k *= 1 - 0.8 * side * t
            else if (side < 0) k = max(k, BiomeDresser.smoothstep(1 - t * 0.55) * -side)
            v = W - 1 - ((depth - 1) * k).roundToInt()
        } else {
            if (onRoute) return h
            // (newest: a pond's rim, a landmark's or a town building's ground isn't cut down for a river's bank)
            if (s.riverStyle >= 6 && (ZoneLayout.pocketAt(s, x, z) != null || Landmarks.near(s, x, z))) return h
            val bankW = if (s.riverStyle >= 5) r.bank else bank(s)
            if (r.dist >= r.half + bankW) return h
            if (s.riverStyle >= 4) {
                // newer valleys: a shore level with the water all along (a block or two wide: anything swimming
                // walks straight out), then up to the land, steeper where it's high (a valley's side, never a wall)
                val e = r.dist - r.half
                var shore = 1.0 + 1.3 * Noise.value(s.seed + 7272, x / 7.0, z / 7.0)
                // (newest: wide and flat inside a bend, narrow outside it, but always some to walk out onto)
                val side = bendSide(s, r, x, z)
                shore = if (side > 0) shore + 3.5 * side else max(1.0, shore + 1.2 * side)
                v = if (e < shore) W else {
                    val base = 0.7 + 0.6 * Noise.value(s.seed + 7171, x / 11.0, z / 11.0)
                    val need = (h - W - 1).toDouble() / max(1.0, bankW - shore - 0.5)
                    W + 1 + floor((e - shore) * max(base, need)).toInt()
                }
                if (v >= h) return h
                Caves.at(s, x, z)?.let { c -> v = if (c.mouth) h else max(v, min(h, c.ceil + 4)) }
                return v
            }
            val slope = 0.7 + 0.6 * Noise.value(s.seed + 7171, x / 11.0, z / 11.0)
            // (here and there the edge is flush with the water: a muddy or sandy shore)
            val flush = r.dist < r.half + 1.0 && Noise.value(s.seed + 7272, x / 7.0, z / 7.0) > 0.62
            v = if (flush) W else W + 1 + floor((r.dist - r.half) * slope).toInt()
        }
        if (v >= h) return h
        Caves.at(s, x, z)?.let { c -> v = if (c.mouth) h else max(v, min(h, c.ceil + 4)) }
        return v
    }

    // ------------------------------------------------------------------ where the swimmers go

    /** Every column of river [index]'s water and banks (to build it again all at once). */
    fun columns(s: Sanctuary, index: Int): List<Pair<Int, Int>> {
        val n = net(s) ?: return emptyList()
        val out = ArrayList<Pair<Int, Int>>()
        for ((k, v) in n.cols) if (((v and 0xFFFFFFFFL).toInt() ushr 24) == index) out += (k shr 32).toInt() to k.toInt()
        return out
    }

    /** Every column of every river's water and banks (packed x, z). */
    fun allColumns(s: Sanctuary): Set<Long> = net(s)?.cols?.keys?.toHashSet().orEmpty()

    /** Habitats a river runs through. */
    fun zones(s: Sanctuary): Set<String> = net(s)?.byZone?.keys.orEmpty()

    private fun pointOf(n: Net, id: Int): Pair<River, Int> = n.rivers[id ushr 24] to (id and 0xFFFFFF)

    /** A spot in the open water of a river where it runs through [zone] (somewhere in its width), or null. */
    fun spotIn(s: Sanctuary, zone: String, random: RandomSource): Pair<Int, Int>? {
        val n = net(s) ?: return null
        val ids = n.byZone[zone] ?: return null
        if (ids.isEmpty()) return null
        val (rv, i) = pointOf(n, ids[random.nextInt(ids.size)])
        return across(rv, i, random)
    }

    /**
     * A spot up or down the river from where it runs through [zone], [min]..[max] blocks along: a swim on into the
     * next habitat (or the lake). Null if there's no river there.
     */
    fun spotAlong(s: Sanctuary, zone: String, random: RandomSource, min: Int, max: Int): Pair<Int, Int>? {
        val n = net(s) ?: return null
        val ids = n.byZone[zone] ?: return null
        if (ids.isEmpty()) return null
        val (rv, i) = pointOf(n, ids[random.nextInt(ids.size)])
        val shift = (min + random.nextInt(max - min + 1)) * 2 * (if (random.nextBoolean()) 1 else -1)
        val j = (i + shift).coerceIn(0, rv.size - 1)
        if (rv.half[j] < 2.0) return null
        return across(rv, j, random)
    }

    /** A spot in the lower half of a river, for lake swimmers swimming up it a way. */
    fun spotUpstream(s: Sanctuary, random: RandomSource): Pair<Int, Int>? {
        val list = rivers(s)
        if (list.isEmpty()) return null
        val rv = list[random.nextInt(list.size)]
        val i = rv.size / 2 + random.nextInt(maxOf(1, rv.size / 2))
        if (rv.half[i.coerceAtMost(rv.size - 1)] < 2.0) return null
        return across(rv, i.coerceAtMost(rv.size - 1), random)
    }

    private fun across(rv: River, i: Int, random: RandomSource): Pair<Int, Int> {
        val a = (i - 2).coerceAtLeast(0)
        val b = (i + 2).coerceAtMost(rv.size - 1)
        var tx = rv.xs[b] - rv.xs[a]
        var tz = rv.zs[b] - rv.zs[a]
        val len = sqrt(tx * tx + tz * tz).coerceAtLeast(1e-6)
        tx /= len; tz /= len
        val off = (random.nextDouble() * 2 - 1) * (rv.half[i] - 1.2).coerceAtLeast(0.0)
        return floor(rv.xs[i] - tz * off).toInt() to floor(rv.zs[i] + tx * off).toInt()
    }

    // ------------------------------------------------------------------ bridges

    private val crossingCache = HashMap<java.util.UUID, Pair<Long, List<Crossing>>>()

    /** Where the awake habitats' routes cross a river, in order along each route. */
    fun crossings(s: Sanctuary): List<Crossing> {
        val n = net(s) ?: return emptyList()
        if (n.rivers.isEmpty()) return emptyList()
        val k = n.key * 31 + s.unlocked.hashCode()
        crossingCache[s.id]?.let { if (it.first == k) return it.second }
        val out = ArrayList<Crossing>()
        for (zone in s.habitats.keys.sorted()) {
            if (zone !in s.unlocked) continue
            val pts = BiomeDresser.routePoints(s, zone, 1.0)
            fun wet(k: Int) = at(s, floor(pts[k].x).toInt(), floor(pts[k].z).toInt())?.water == true
            var i = 0
            var idx = 0
            while (i < pts.size) {
                if (!wet(i)) { i++; continue }
                var j = i
                while (j + 1 < pts.size && (wet(j + 1) || (j + 2 < pts.size && wet(j + 2)))) j++
                // (a route going on into the lake at a river's mouth, or along a river, gets no bridge: nor one
                // crossing where the river opens into the lake, at its shore)
                val hit = at(s, floor(pts[(i + j) / 2].x).toInt(), floor(pts[(i + j) / 2].z).toInt())
                if (j - i > 14 || j >= pts.size - 3 || hit != null && hit.along > hit.length - 30) { i = j + 1; continue }
                val mid = pts[(i + j) / 2]
                val axis = if (abs(mid.dx) >= abs(mid.dz)) (if (mid.dx > 0) Direction.EAST else Direction.WEST)
                    else (if (mid.dz > 0) Direction.SOUTH else Direction.NORTH)
                out += Crossing(zone, idx++, floor(mid.x).toInt(), floor(mid.z).toInt(), axis, mid.along)
                i = j + 1
            }
        }
        crossingCache[s.id] = k to out
        return out
    }

    // ------------------------------------------------------------------ working the rivers out

    /** What a river must keep clear of (with room for its banks), and the caves it mustn't cut into. */
    private val COS = DoubleArray(12) { cos(it * Math.PI / 6) }
    private val SIN = DoubleArray(12) { sin(it * Math.PI / 6) }

    private class Forbid(val s: Sanctuary, val maxHalf: Double) {
        private val spots = ArrayList<DoubleArray>()
        private val kinds = ArrayList<String>()

        init {
            // (newest: the banks stop short of what keeps its ground themselves, see [shape]: so only the water and a
            // little room need keeping away, and the river has room to wind between them)
            val reach = if (s.riverStyle >= 6) maxHalf + 3.0 else maxHalf + bank(s)
            val sc = scale(s)
            // the landmarks' spots (in the middle of every habitat), and anything already standing there
            // (the river stops a few blocks into the lake, so the lake's own only needs its own room)
            for (zone in s.habitats.keys) {
                val (ax, az) = ZoneLayout.anchor(s, zone)
                spots += doubleArrayOf(ax + 0.5, az + 0.5, if (zone == "water") Landmarks.RADIUS + 6.0 else reach + Landmarks.RADIUS + 6 * sc)
                kinds += "landmark $zone"
            }
            // the town's buildings that stand out in the meadows (not old spots waiting to be taken down: those go)
            for ((k, v) in s.landmarks) {
                if (v == Landmarks.NONE || !TownBuildings.isBuilding(k) || s.staleLandmarks.containsKey(k)) continue
                val p = BlockPos.of(v)
                spots += doubleArrayOf(p.x + 0.5, p.z + 0.5, reach + TownBuildings.reachOf(k) + 3)
                kinds += k
            }
            // the pockets keep their banks (a pond's water stands above the river's)
            for (p in ZoneLayout.pockets(s)) { spots += doubleArrayOf(p.x + 0.5, p.z + 0.5, p.r + (if (p.sub) 12.0 else 8.0) * sc + reach); kinds += "pocket ${p.zone}" }
        }

        // (the columns looked at overlap a lot from one step to the next: each is asked of the caves once)
        private val caveMemo = HashMap<Long, Boolean>()
        private fun caveIn(x: Int, z: Int): Boolean = caveMemo.getOrPut(pack(x, z)) {
            Caves.at(s, x, z)?.let { c -> c.mouth || c.ceil > W - 8 } ?: false
        }
        private val rings = doubleArrayOf(0.0, maxHalf + 2, maxHalf + 7)

        /** What keeps the river from (x, z) (for the self-test's report). */
        fun reason(x: Double, z: Double): String {
            for ((i, sp) in spots.withIndex()) {
                val dx = x - sp[0]
                val dz = z - sp[1]
                if (dx * dx + dz * dz < sp[2] * sp[2]) return kinds[i]
            }
            for (k in rings) for (i in 0 until (if (k == 0.0) 1 else 12)) if (caveIn(floor(x + COS[i] * k).toInt(), floor(z + SIN[i] * k).toInt())) return "cave"
            return if (Caves.apron(s, floor(x).toInt(), floor(z).toInt(), only = null) > 0.0) "cave apron" else "-"
        }

        fun at(x: Double, z: Double): Boolean {
            for (sp in spots) {
                val dx = x - sp[0]
                val dz = z - sp[1]
                if (dx * dx + dz * dz < sp[2] * sp[2]) return true
            }
            // (a ring all round, close in and further out, so no passage slips between the points looked at)
            for (k in rings) for (i in 0 until (if (k == 0.0) 1 else 12)) {
                if (caveIn(floor(x + COS[i] * k).toInt(), floor(z + SIN[i] * k).toInt())) return true
            }
            return Caves.apron(s, floor(x).toInt(), floor(z).toInt(), only = null) > 0.0
        }
    }

    /** Out in the lake (its open water, not a pool or bog elsewhere). */
    private fun inLake(s: Sanctuary, x: Double, z: Double): Boolean {
        val xi = floor(x).toInt()
        val zi = floor(z).toInt()
        return ZoneLayout.locate(s, xi, zi)?.zone == "water" && BiomeDresser.baseHeight(s, xi, zi, asIfAwake = true) < W - 1
    }

    /**
     * A stream for [zone]: from a spring well inside it (clear of its landmark, its pockets and the caves) the
     * cheapest way down to the nearest river's water or the lake, on a grid of three-block steps. Narrow at its
     * spring, a small river where it joins.
     */
    private fun tributary(s: Sanctuary, zone: String, index: Int, into: List<River>, forbid: Forbid): River? {
        val G = 3
        val rnd = net.minecraft.util.RandomSource.create(s.seed * 31 + zone.hashCode())
        // where the water it can join is: each river point (every few) and, by its height, the lake
        val joinPts = ArrayList<DoubleArray>()
        for (rv in into) { var i = 0; while (i < rv.size) { if (rv.half[i] >= 1.8) joinPts += doubleArrayOf(rv.xs[i], rv.zs[i], rv.half[i]); i += 6 } }
        fun joins(x: Double, z: Double): Boolean {
            for (p in joinPts) { val dx = x - p[0]; val dz = z - p[1]; if (dx * dx + dz * dz < (p[2] - 0.5) * (p[2] - 0.5)) return true }
            return inLake(s, x, z)
        }
        fun nearestJoin(x: Double, z: Double): Double {
            var best = Double.MAX_VALUE
            for (p in joinPts) { val dx = x - p[0]; val dz = z - p[1]; best = min(best, dx * dx + dz * dz) }
            val lake = s.habitats["water"]
            if (lake != null) { val dx = x - lake.x; val dz = z - lake.z; best = min(best, max(0.0, sqrt(dx * dx + dz * dz) - 20.0).pow(2)) }
            return sqrt(best)
        }
        val (ax, az) = ZoneLayout.anchor(s, zone)
        // its spring: deep inside the habitat, away from the landmark, not too far from water
        val springs = ArrayList<Triple<Double, Double, Double>>()
        val turned = IntArray(5)
        repeat(80) {
            val pt = ZoneLayout.randomPoint(s, zone, rnd) ?: run { turned[0]++; return@repeat }
            val x = pt.first + 0.5
            val z = pt.second + 0.5
            val hit = ZoneLayout.locate(s, pt.first, pt.second) ?: run { turned[0]++; return@repeat }
            if (hit.zone != zone || hit.edgeDistance < 8) { turned[1]++; return@repeat }
            if (forbid.at(x, z)) { turned[2]++; return@repeat }
            val dl = sqrt((x - ax - 0.5) * (x - ax - 0.5) + (z - az - 0.5) * (z - az - 0.5))
            if (dl < 22) { turned[3]++; return@repeat }
            val dj = nearestJoin(x, z)
            if (dj < 30 || dj > 200) { turned[4]++; return@repeat }
            // (deep in the habitat, a fair way from the water but not too far)
            val score = hit.edgeDistance + min(dj, 110.0) * 0.3 - max(0.0, dj - 110.0) * 0.4
            springs += Triple(x, z, score)
        }
        if (springs.isEmpty()) run { why["stream $zone"] = "no spring (no point ${turned[0]}, near the edge ${turned[1]}, kept clear ${turned[2]}, by the landmark ${turned[3]}, water too near/far ${turned[4]})"; return null }
        // the cheapest way down to the water (from the best spring, or failing that the next best: two more tries)
        var sx = 0.0
        var sz = 0.0
        val best = HashMap<Long, Double>()
        val back = HashMap<Long, Long>()
        fun key(i: Int, j: Int) = (i.toLong() shl 32) or (j.toLong() and 0xFFFFFFFFL)
        fun xOf(i: Int) = sx + i * G
        fun zOf(j: Int) = sz + j * G
        val start = key(0, 0)
        var goal: Long? = null
        var n = 0
        for (sp in springs.sortedByDescending { it.third }.take(3)) {
        sx = sp.first
        sz = sp.second
        best.clear()
        back.clear()
        val open = java.util.PriorityQueue<Pair<Double, Long>>(compareBy { it.first })
        best[start] = 0.0
        open += nearestJoin(sx, sz) to start
        n = 0
        // (each cell's cost asked once; and it heads for the water: A*, by the distance still to go)
        val cellCost = HashMap<Long, Double>()
        while (open.isNotEmpty() && n++ < 60_000) {
            val (f, k) = open.poll()
            val c = best[k] ?: INF
            if (f - nearestJoin(xOf((k shr 32).toInt()), zOf(k.toInt())) > c + 1e-6) continue
            val i = (k shr 32).toInt()
            val j = k.toInt()
            val x = xOf(i)
            val z = zOf(j)
            if (k != start && joins(x, z)) { goal = k; break }
            if (abs(i) > 85 || abs(j) > 85) continue
            for (di in -1..1) for (dj in -1..1) {
                if (di == 0 && dj == 0) continue
                val ni = i + di
                val nj = j + dj
                val nx = xOf(ni)
                val nz = zOf(nj)
                val nk = key(ni, nj)
                val togo = nearestJoin(nx, nz)
                val cc = cellCost.getOrPut(nk) {
                    val near = togo < 8.0
                    val hz = ZoneLayout.locate(s, floor(nx).toInt(), floor(nz).toInt())?.zone
                    when {
                        !near && forbid.at(nx, nz) -> INF
                        // (never through the town)
                        (nx - s.center.x) * (nx - s.center.x) + (nz - s.center.z) * (nz - s.center.z) < (s.size.hubRadius + 4.0).pow(2) -> INF
                        hz == null || hz in MOUNTAINS && !near -> INF
                        else -> nodeCost(s, nx, nz, 77) + (if (hz != zone && hz != "water") 3.0 else 0.0) +
                            (if (BiomeDresser.routeAt(s, floor(nx).toInt(), floor(nz).toInt(), all = true)?.let { it.dist < 6 } == true) 6.0 else 0.0)
                    }
                }
                if (cc >= INF) continue
                val nc = c + sqrt((di * di + dj * dj).toDouble()) * G * cc
                if (nc < (best[nk] ?: INF)) { best[nk] = nc; back[nk] = k; open += (nc + togo) to nk }
            }
        }
        if (goal != null) break
        }
        if (goal == null) { why["stream $zone"] = "no way down to the water (searched $n)"; return null }
        val cells = ArrayList<DoubleArray>()
        var cur: Long? = goal
        while (cur != null) { cells += doubleArrayOf(xOf((cur shr 32).toInt()), zOf(cur.toInt())); cur = back[cur] }
        cells.reverse()
        // a little smoothing (two rounds of cutting the corners), then a point every half block
        var pts: List<DoubleArray> = cells
        repeat(2) {
            if (pts.size < 3) return@repeat
            val o = ArrayList<DoubleArray>()
            o += pts.first()
            for (q in 0 until pts.size - 1) {
                val a = pts[q]; val b2 = pts[q + 1]
                o += doubleArrayOf(a[0] * 0.75 + b2[0] * 0.25, a[1] * 0.75 + b2[1] * 0.25)
                o += doubleArrayOf(a[0] * 0.25 + b2[0] * 0.75, a[1] * 0.25 + b2[1] * 0.75)
            }
            o += pts.last()
            pts = o
        }
        val xs = ArrayList<Double>()
        val zs = ArrayList<Double>()
        for (q in 0 until pts.size - 1) {
            val a = pts[q]; val b2 = pts[q + 1]
            val len = sqrt((b2[0] - a[0]) * (b2[0] - a[0]) + (b2[1] - a[1]) * (b2[1] - a[1]))
            val steps = max(1, (len / 0.5).toInt())
            for (t in 0 until steps) { xs += a[0] + (b2[0] - a[0]) * t / steps; zs += a[1] + (b2[1] - a[1]) * t / steps }
        }
        xs += pts.last()[0]; zs += pts.last()[1]
        if (xs.size < 40) { why["stream $zone"] = "too short"; return null }
        if (s.riverStyle >= 6) {
            val (mx, mz) = meander(s, xs.toDoubleArray(), zs.toDoubleArray(), 50 + index, forbid, 4.5 * scale(s), 42.0 * sqrt(scale(s)), s.size.radius - 14.0)
            xs.clear(); zs.clear(); xs.addAll(mx.toList()); zs.addAll(mz.toList())
        }
        val along = DoubleArray(xs.size)
        for (q in 1 until xs.size) along[q] = along[q - 1] + sqrt((xs[q] - xs[q - 1]).pow(2) + (zs[q] - zs[q - 1]).pow(2))
        val top = min(2.6, maxHalf(s) - 1.0)
        val half = DoubleArray(xs.size) { q -> (1.3 + (top - 1.3) * min(1.0, along[q] / 50.0)) * (1 + 0.08 * sin(along[q] / 9.0)) }
        val zones = Array(xs.size) { q -> ZoneLayout.locate(s, floor(xs[q]).toInt(), floor(zs[q]).toInt())?.zone ?: zone }
        why["stream $zone"] = "${along.last().toInt()} long, to ${zones.last()}"
        return River(xs.toDoubleArray(), zs.toDoubleArray(), along, half, zones)
    }

    /**
     * A line swung from side to side in loops: each a wave of about [wave] blocks (some longer, some shorter) and up
     * to [amp] blocks out, growing from nothing at its ends; straight where it crosses a route (its bridge goes
     * square across), and pulled back towards the line wherever a loop would run into something kept clear or past
     * [rLimit] from the middle. Points every half block.
     */
    private fun meander(s: Sanctuary, xs: DoubleArray, zs: DoubleArray, salt: Int, forbid: Forbid, amp: Double, wave: Double, rLimit: Double): Pair<DoubleArray, DoubleArray> {
        val n = xs.size
        if (n < 40) return xs to zs
        val cx = s.center.x + 0.5
        val cz = s.center.z + 0.5
        val along = DoubleArray(n)
        for (i in 1 until n) along[i] = along[i - 1] + sqrt((xs[i] - xs[i - 1]).pow(2) + (zs[i] - zs[i - 1]).pow(2))
        val len = along[n - 1]
        val nx = DoubleArray(n)
        val nz = DoubleArray(n)
        for (i in 0 until n) {
            val a = max(0, i - 8)
            val b = min(n - 1, i + 8)
            val dx = xs[b] - xs[a]
            val dz = zs[b] - zs[a]
            val l = sqrt(dx * dx + dz * dz).coerceAtLeast(1e-6)
            nx[i] = -dz / l
            nz[i] = dx / l
        }
        val off = DoubleArray(n)
        var phase = Noise.hash(s.seed + 911 + salt * 7L, 3, 5) * 2 * PI
        for (i in 0 until n) {
            if (i > 0) {
                val lam = wave * (0.7 + 0.6 * Noise.value(s.seed + 6363 + salt, along[i] / 150.0, 0.5))
                phase += 2 * PI * (along[i] - along[i - 1]) / lam
            }
            val a = amp * (0.45 + 0.55 * Noise.value(s.seed + 6464 + salt, along[i] / 110.0, 0.5))
            val env = BiomeDresser.smoothstep(along[i] / 30.0) * BiomeDresser.smoothstep((len - along[i]) / 35.0)
            val rd = BiomeDresser.routeAt(s, floor(xs[i]).toInt(), floor(zs[i]).toInt(), all = true)?.dist ?: 99.0
            val calm = BiomeDresser.smoothstep((rd - 6.0) / 22.0)
            off[i] = a * env * calm * sin(phase)
        }
        // (pulled back where a loop would run into what's kept clear)
        val scale = DoubleArray(n) { 1.0 }
        fun px(i: Int) = xs[i] + nx[i] * off[i] * scale[i]
        fun pz(i: Int) = zs[i] + nz[i] * off[i] * scale[i]
        fun bad(i: Int): Boolean {
            if (abs(off[i] * scale[i]) < 0.5) return false
            val x = px(i)
            val z = pz(i)
            return forbid.at(x, z) || sqrt((x - cx) * (x - cx) + (z - cz) * (z - cz)) > rLimit
        }
        repeat(5) {
            val hits = (0 until n step 2).filter { bad(it) }
            if (hits.isEmpty()) return@repeat
            for (i in hits) for (j in max(0, i - 70)..min(n - 1, i + 70)) {
                val d = abs(j - i)
                scale[j] = min(scale[j], BiomeDresser.smoothstep((d - 16) / 54.0))
            }
        }
        for (i in 0 until n) if (bad(i)) scale[i] = 0.0
        // a point every half block along the swung line
        val ox = ArrayList<Double>(n * 2)
        val oz = ArrayList<Double>(n * 2)
        ox += px(0); oz += pz(0)
        var carry = 0.0
        for (i in 1 until n) {
            val x0 = px(i - 1); val z0 = pz(i - 1)
            val x1 = px(i); val z1 = pz(i)
            val l = sqrt((x1 - x0) * (x1 - x0) + (z1 - z0) * (z1 - z0))
            var t = 0.5 - carry
            while (t <= l) { ox += x0 + (x1 - x0) * t / l; oz += z0 + (z1 - z0) * t / l; t += 0.5 }
            carry = l - (t - 0.5)
        }
        if (ox.size < 2 || abs(ox.last() - px(n - 1)) + abs(oz.last() - pz(n - 1)) > 0.01) { ox += px(n - 1); oz += pz(n - 1) }
        return ox.toDoubleArray() to oz.toDoubleArray()
    }

    /** How sharply a river bends along it (eased over a few blocks), for [River.curv]. */
    private fun bends(rv: River) {
        val n = rv.size
        val raw = FloatArray(n)
        for (i in 6 until n - 6) {
            val t1 = atan2(rv.zs[i] - rv.zs[i - 6], rv.xs[i] - rv.xs[i - 6])
            val t2 = atan2(rv.zs[i + 6] - rv.zs[i], rv.xs[i + 6] - rv.xs[i])
            var d = t2 - t1
            while (d > PI) d -= 2 * PI
            while (d < -PI) d += 2 * PI
            raw[i] = (d / ((rv.along[i + 6] - rv.along[i - 6]) * 0.5).coerceAtLeast(0.5)).toFloat()
        }
        rv.curv = FloatArray(n) { i -> var sum = 0f; var c = 0; for (q in max(0, i - 10)..min(n - 1, i + 10)) { sum += raw[q]; c++ }; sum / c }
    }

    /**
     * Which bank of its bend (x, z) is on: up to 1 on the inside (where the river drops its sand: a shallow bar and a
     * wide flat shore), down to -1 on the outside (where it cuts in: deep water close to the bank); 0 on a straight.
     */
    fun bendSide(s: Sanctuary, r: Hit, x: Int, z: Int): Double {
        if (s.riverStyle < 6) return 0.0
        val rv = rivers(s).getOrNull(r.river) ?: return 0.0
        val k = rv.curv?.getOrNull(r.point) ?: return 0.0
        val i = r.point
        val a = max(0, i - 2)
        val b = min(rv.size - 1, i + 2)
        val tx = rv.xs[b] - rv.xs[a]
        val tz = rv.zs[b] - rv.zs[a]
        val cross = tx * (z + 0.5 - rv.zs[i]) - tz * (x + 0.5 - rv.xs[i])
        val strength = min(1.0, abs(k) * 26.0)
        return if (cross * k > 0) strength else -strength
    }

    /** What it costs a river to run through (x, z): hills it must cut through cost the most. */
    private fun nodeCost(s: Sanctuary, x: Double, z: Double, salt: Int): Double {
        val h = BiomeDresser.baseHeight(s, floor(x).toInt(), floor(z).toInt(), asIfAwake = true)
        // (newer valleys: it cuts through hills and dunes rather than going without them, a little gorge)
        val raw = (h - (W + 1)).coerceAtLeast(0).toDouble()
        val above = raw.let { if (s.riverStyle >= 2) min(it, 9.0) else it }
        // (newest: but a mountain it goes round, along the low ground between the peaks, rather than through)
        val mountain = when {
            // (newest: in a mountain's habitat it keeps to the foothills, the low ground where its slopes start,
            // never up through the mountain itself)
            s.riverStyle >= 7 && raw > 4.0 && ZoneLayout.locate(s, floor(x).toInt(), floor(z).toInt())?.zone in MOUNTAINS -> (raw - 4.0).pow(1.5) * 8.0
            s.riverStyle >= 4 && raw > 12.0 -> (raw - 12.0) * 10.0
            else -> 0.0
        }
        // (a slow wobble in the costs, so it meanders across open plains instead of keeping a perfect arc)
        return 1.0 + above.pow(1.5) * 2.0 + mountain + Noise.value(s.seed + 4040 + salt, x / 36.0, z / 36.0) * 6.0
    }

    private fun build(s: Sanctuary, k: Long): Net {
        if (!enabled(s)) return Net(k, emptyList(), HashMap(), emptyMap())
        val lake = s.habitats["water"]!!
        val cx = s.center.x + 0.5
        val cz = s.center.z + 0.5
        fun ang(x: Double, z: Double) = atan2(z - cz, x - cx)
        val thL = ang(lake.x + 0.5, lake.z + 0.5)
        val fire = s.habitats["fire"]
        val maxHalf = maxHalf(s)
        val forbid = Forbid(s, maxHalf)
        // the distance out it likes best: over half way from the town to the landmarks (so it runs through the
        // habitats, and their routes cross it between the town and their landmark)
        val anchors = s.habitats.keys.map { ZoneLayout.anchor(s, it) }.map { (ax, az) -> sqrt((ax + 0.5 - cx) * (ax + 0.5 - cx) + (az + 0.5 - cz) * (az + 0.5 - cz)) }
        val rMin = s.size.hubRadius + 10.0 + 8.0 * scale(s)
        val prefer = if (anchors.isEmpty()) rMin + 30 else rMin + (anchors.average() - rMin) * (if (s.riverStyle >= 6) 0.5 else 0.62)
        val rivers = ArrayList<River>()
        for ((n, dir) in listOf(1, -1).withIndex()) {
            // from the lake round to a little short of the volcano (or at most most of the way round)
            // (with no volcano, each takes a bit under half the ring)
            var span = Math.toRadians(160.0)
            if (fire != null) {
                span = Math.toRadians(250.0)
                val fd = sqrt((fire.x + 0.5 - cx) * (fire.x + 0.5 - cx) + (fire.z + 0.5 - cz) * (fire.z + 0.5 - cz)).coerceAtLeast(1.0)
                var df = (ang(fire.x + 0.5, fire.z + 0.5) - thL) * dir
                while (df < 0) df += 2 * Math.PI
                while (df >= 2 * Math.PI) df -= 2 * Math.PI
                span = min(span, df - atan2(fire.along, fd) - Math.toRadians(6.0))
            }
            if (span < Math.toRadians(45.0)) continue
            // (newest: kept to the inner part of the valley, nearer the town than the wall; wider only if it must)
            val tries = if (s.riverStyle >= 6) listOf(0.6, 0.78, 1.0) else listOf(1.0)
            var made = false
            for (outer in tries) {
                val rv = trace(s, thL + dir * span, span, -dir, n, forbid, maxHalf, prefer, outer)
                if (rv != null) { rivers += rv; made = true; break }
            }
            // (newest: and when no way round the ring works, it finds its own way down to the lake from there,
            // winding as it must: every valley has its two rivers)
            if (!made && s.riverStyle >= 6) {
                val why0 = why["river $n"]
                val rv = wayDown(s, thL + dir * span, span, -dir, n, forbid, maxHalf, prefer)
                if (rv != null) { rivers += rv; why["river $n"] = "found its own way down (the ring: $why0)" }
            }
        }
        // newer valleys: a stream into every habitat neither river reaches (but the mountains and the volcano), from
        // a spring in it down to the nearest river or the lake
        if (s.riverStyle >= 3) {
            // (a few rounds: a habitat far from any water gets its stream once its neighbour has one to run into)
            repeat(3) {
                for (zone in s.habitats.keys.sorted()) {
                    if (zone in MOUNTAINS || zone == "water") continue
                    if (rivers.any { rv -> rv.zones.count { it == zone } >= 30 }) continue
                    tributary(s, zone, rivers.size, rivers, forbid)?.let { rivers += it; why.remove("stream $zone") }
                }
            }
        }
        // newest: through high land the banks reach farther out, so they slope up to it rather than stand as a wall
        if (s.riverStyle >= 5) for (rv in rivers) widen(s, rv)
        // newest: how each bends, for a deep outer bank and a shallow sandy inner one
        if (s.riverStyle >= 6) for (rv in rivers) bends(rv)
        // each column near a river: how far from it, and which river point is nearest
        val cols = HashMap<Long, Long>()
        val bank = bank(s)
        for ((ri, rv) in rivers.withIndex()) for (i in 0 until rv.size) {
            val reach = rv.half[i] + bank + (rv.wide?.get(i) ?: 0f)
            val px = rv.xs[i]
            val pz = rv.zs[i]
            for (x in floor(px - reach).toInt()..ceil(px + reach).toInt()) for (z in floor(pz - reach).toInt()..ceil(pz + reach).toInt()) {
                val dx = x + 0.5 - px
                val dz = z + 0.5 - pz
                val d = sqrt(dx * dx + dz * dz)
                if (d > reach) continue
                val key = pack(x, z)
                val old = cols[key]
                if (old == null || Float.fromBits((old ushr 32).toInt()) > d) cols[key] = (d.toFloat().toRawBits().toLong() shl 32) or ((ri.toLong() shl 24) or i.toLong())
            }
        }
        // the open water each habitat has of a river, for its swimmers
        val byZone = HashMap<String, ArrayList<Int>>()
        for ((ri, rv) in rivers.withIndex()) for (i in 0 until rv.size step 2) if (rv.half[i] >= 2.0) byZone.getOrPut(rv.zones[i]) { ArrayList() } += (ri shl 24) or i
        return Net(k, rivers, cols, byZone.mapValues { it.value.toIntArray() })
    }

    /**
     * How far past the usual banks each point of [rv] needs them to reach so the land beside it slopes down to the
     * water no steeper than about three blocks in two (high land only: the lake's shore aside), never closer than a few blocks
     * to a landmark, a town building or a pond (their ground stays as it is), changing gently along the river.
     */
    private fun widen(s: Sanctuary, rv: River) {
        val bank = bank(s)
        val n = rv.size
        val raw = FloatArray(n)
        val cap = FloatArray(n) { 99f }
        // what must keep its ground: (x, z, radius)
        val keep = ArrayList<DoubleArray>()
        for (zone in s.habitats.keys) { val (ax, az) = ZoneLayout.anchor(s, zone); keep += doubleArrayOf(ax + 0.5, az + 0.5, Landmarks.RADIUS + 4.0) }
        for ((k, v) in s.landmarks) {
            if (v == Landmarks.NONE || !TownBuildings.isBuilding(k) || s.staleLandmarks.containsKey(k)) continue
            val p = BlockPos.of(v)
            keep += doubleArrayOf(p.x + 0.5, p.z + 0.5, TownBuildings.reachOf(k) + 3.0)
        }
        for (p in ZoneLayout.pockets(s)) keep += doubleArrayOf(p.x + 0.5, p.z + 0.5, p.r + 5.0)
        var i = 0
        while (i < n) {
            var room = 99.0
            for (kp in keep) {
                val ddx = rv.xs[i] - kp[0]
                val ddz = rv.zs[i] - kp[1]
                room = min(room, max(0.0, sqrt(ddx * ddx + ddz * ddz) - kp[2] - rv.half[i] - bank))
            }
            for (j in i until min(n, i + 4)) cap[j] = room.toFloat()
            if (rv.zones[i] != "water") {
                val j0 = max(0, i - 4)
                val j1 = min(n - 1, i + 4)
                val dx = rv.xs[j1] - rv.xs[j0]
                val dz = rv.zs[j1] - rv.zs[j0]
                val len = sqrt(dx * dx + dz * dz).coerceAtLeast(1e-6)
                val nx = -dz / len
                val nz = dx / len
                var hMax = W
                for (side in intArrayOf(-1, 1)) {
                    var k = bank
                    while (k <= bank + 24) {
                        val x = rv.xs[i] + nx * side * (rv.half[i] + k)
                        val z = rv.zs[i] + nz * side * (rv.half[i] + k)
                        hMax = max(hMax, BiomeDresser.baseHeight(s, floor(x).toInt(), floor(z).toInt(), asIfAwake = true))
                        k += 3.0
                    }
                }
                val extra = ((hMax - W - 1) / 1.5 + 2.5 - bank).coerceIn(0.0, 18.0)
                for (j in i until min(n, i + 4)) raw[j] = extra.toFloat()
            }
            i += 4
        }
        if (raw.all { it == 0f }) return
        // (eased along the river: the most over ±12 blocks, then averaged over ±6, never past what kept ground allows)
        val most = FloatArray(n) { j -> var m = 0f; for (q in max(0, j - 24)..min(n - 1, j + 24)) m = maxOf(m, raw[q]); m }
        val out = FloatArray(n) { j -> var sum = 0f; var c = 0; for (q in max(0, j - 12)..min(n - 1, j + 12)) { sum += most[q]; c++ }; minOf(sum / c, cap[j]) }
        rv.wide = out
    }

    /**
     * The cheapest way from [from] (the spring's side of the ring) round [span] radians in direction [dir] to the lake,
     * on a grid of steps along the ring and distances from the middle (it may move in or out a little each step).
     */
    private fun trace(s: Sanctuary, from: Double, span: Double, dir: Int, salt: Int, forbid: Forbid, maxHalf: Double, prefer: Double, outer: Double = 1.0): River? {
        val cx = s.center.x + 0.5
        val cz = s.center.z + 0.5
        val rMin = s.size.hubRadius + 10.0 + 8.0 * scale(s)
        val rFull = s.size.radius - 18.0 - 10.0 * scale(s)
        val rMax = rMin + (rFull - rMin) * outer
        // (newest: not hugging the town either: a good way out from it, between the town and the landmarks)
        val rInner = if (s.riverStyle >= 6) rMin + (prefer - rMin) * 0.45 else 0.0
        if (rMax - rMin < 24) { why["river $salt"] = "valley too small"; return null }
        val rMid = (rMin + rMax) / 2
        val m = ((rMax - rMin) / DR).toInt() + 1
        val n = max(12, (span * rMid / DS).roundToInt() + 1)
        fun theta(i: Int) = from + dir * span * i / (n - 1)
        val cost = Array(n) { DoubleArray(m) }
        val startCost = if (s.riverStyle >= 2) 30.0 else 8.0
        val lakeAnywhere = s.riverStyle >= 2
        var bestEnd = INF
        var endAt = -1
        var endJ = 0
        for (i in 0 until n) {
            val th = theta(i)
            for (j in 0 until m) {
                val r = rMin + j * DR
                val x = cx + cos(th) * r
                val z = cz + sin(th) * r
                cost[i][j] = when {
                    forbid.at(x, z) -> INF
                    i == n - 1 && !inLake(s, x, z) -> INF // it ends in the lake
                    else -> nodeCost(s, x, z, salt) + (if (s.riverStyle >= 2) 0.03 else 0.01) * (r - min(prefer, rMax - 8)) * (r - min(prefer, rMax - 8)) +
                        // (across a route, not along it: every route, the sleeping habitats' too, so it never moves)
                        (if ((BiomeDresser.routeAt(s, floor(x).toInt(), floor(z).toInt(), all = true)?.dist ?: 99.0) < 7.0) 8.0 else 0.0) +
                        (if (r < rInner && !inLake(s, x, z)) 0.3 * (rInner - r) * (rInner - r) else 0.0)
                }
            }
        }
        // (newest: it may swing out or in more sharply, to find its way between what's kept clear)
        val swing = if (s.riverStyle >= 6) 4 else 2
        var acc = cost[0].copyOf()
        val back = Array(n) { ByteArray(m) }
        for (i in 1 until n) {
            val next = DoubleArray(m) { INF }
            for (j in 0 until m) {
                val c = cost[i][j]
                if (c >= INF) continue
                var best = INF
                var bk = 0
                for (dk in -swing..swing) {
                    val pj = j - dk
                    if (pj < 0 || pj >= m) continue
                    val v = acc[pj]
                    if (v >= INF) continue
                    val t = v + dk * dk * TURN
                    if (t < best) { best = t; bk = dk }
                }
                if (best < INF) { next[j] = best + c; back[i][j] = bk.toByte() }
                // (in its first stretch it may rise here instead, if the way from further back is blocked or costly:
                // each step it starts later costs more than one along the way, so it starts back there when it can)
                if (i < n * 0.4) { val st = c + i * startCost; if (st < next[j]) { next[j] = st; back[i][j] = START } }
            }
            acc = next
            // (newer valleys: it may reach the lake anywhere along its shore, from half way on)
            if (lakeAnywhere && i >= n / 2 && i < n - 1) for (j2 in 0 until m) {
                if (acc[j2] >= bestEnd) continue
                val r = rMin + j2 * DR
                if (inLake(s, cx + cos(theta(i)) * r, cz + sin(theta(i)) * r)) { bestEnd = acc[j2]; endAt = i; endJ = j2 }
            }
        }
        var j = (0 until m).minByOrNull { acc[it] } ?: return null
        var last = n - 1
        // (the rows up to there keep their way back: each row's is set only when it's reached)
        if (endAt >= 0 && (acc[j] >= INF || bestEnd <= acc[j])) { j = endJ; last = endAt }
        if (acc[j] >= INF && last == n - 1) {
            // (where the way was blocked: the first step along the ring with nowhere to go)
            val blocked = (0 until n).filter { i -> cost[i].all { it >= INF } }
            // (what blocks the first of them, along its whole width)
            val what = blocked.firstOrNull()?.let { i ->
                (0 until m).map { j2 -> val r = rMin + j2 * DR; forbid.reason(cx + cos(theta(i)) * r, cz + sin(theta(i)) * r) }.groupingBy { it }.eachCount()
            }
            // (at the lake end: how many spots were kept clear of, and how many weren't out in the lake)
            var clear = 0
            var dry = 0
            for (j2 in 0 until m) {
                val r = rMin + j2 * DR
                val x = cx + cos(theta(n - 1)) * r
                val z = cz + sin(theta(n - 1)) * r
                if (forbid.at(x, z)) clear++ else if (!inLake(s, x, z)) dry++
            }
            why["river $salt"] = "no way through; fully blocked steps ${blocked.take(12)} of $n (by $what); at the lake end $clear kept clear, $dry not in the lake, of $m (r ${rMin.toInt()}..${rMax.toInt()})"
            return null
        }
        val js = IntArray(n)
        js[last] = j
        var first = 0
        for (i in last downTo 1) {
            val b = back[i][j]
            if (b == START) { first = i; break }
            j -= b
            js[i - 1] = j
        }
        // softened a little (the grid's steps), the ends kept
        var rs = DoubleArray(n) { rMin + js[it] * DR }
        repeat(if (s.riverStyle >= 6) 6 else 2) {
            val o = rs
            rs = DoubleArray(n) { i -> if (i <= first || i >= last) o[i] else (o[i - 1] + 2 * o[i] + o[i + 1]) / 4 }
        }
        // points every half block
        val xs = ArrayList<Double>()
        val zs = ArrayList<Double>()
        for (i in first until last) {
            val x0 = cx + cos(theta(i)) * rs[i]
            val z0 = cz + sin(theta(i)) * rs[i]
            val x1 = cx + cos(theta(i + 1)) * rs[i + 1]
            val z1 = cz + sin(theta(i + 1)) * rs[i + 1]
            val steps = max(1, (sqrt((x1 - x0) * (x1 - x0) + (z1 - z0) * (z1 - z0)) / 0.5).roundToInt())
            for (t in 0 until steps) {
                val f = t.toDouble() / steps
                // (along the arc between the two, not straight across it)
                val th = theta(i) + (theta(i + 1) - theta(i)) * f
                val r = rs[i] + (rs[i + 1] - rs[i]) * f
                xs += cx + cos(th) * r
                zs += cz + sin(th) * r
            }
        }
        xs += cx + cos(theta(last)) * rs[last]
        zs += cz + sin(theta(last)) * rs[last]
        return finish(s, xs, zs, salt, forbid, maxHalf, rMax)
    }

    /**
     * A river from near the start of its stretch of the ring (the volcano's end) to the lake by the cheapest way
     * over a grid, any way it must wind (not just round the ring): never through the town, past the valley's wall or
     * through anything kept clear.
     */
    private fun wayDown(s: Sanctuary, from: Double, span: Double, dir: Int, salt: Int, forbid: Forbid, maxHalf: Double, prefer: Double): River? {
        val cx = s.center.x + 0.5
        val cz = s.center.z + 0.5
        val rMin = s.size.hubRadius + 10.0 + 8.0 * scale(s)
        val rMax = s.size.radius - 18.0 - 10.0 * scale(s)
        val rInner = rMin + (prefer - rMin) * 0.45
        val G = 4.0
        // the spring: the first spot along its stretch, nearest the distance it likes, that's free (and failing
        // that, the next ones on along it)
        val springs = ArrayList<DoubleArray>()
        run {
            val steps = 40
            var i = 0
            while (i <= steps && springs.size < 6) {
                val th = from + dir * span * 0.5 * i / steps
                val rs = (0..((rMax - rMin) / 4).toInt()).map { rMin + it * 4.0 }.sortedBy { abs(it - prefer) }
                var found = false
                for (r in rs) {
                    val x = cx + cos(th) * r
                    val z = cz + sin(th) * r
                    if (!forbid.at(x, z) && !inLake(s, x, z)) { springs += doubleArrayOf(x, z); found = true; break }
                }
                i += if (found) 6 else 1
            }
        }
        if (springs.isEmpty()) { why["river $salt"] = "no spring"; return null }
        var sx = springs[0][0]
        var sz = springs[0][1]
        fun key(i: Int, j: Int) = (i.toLong() shl 32) or (j.toLong() and 0xFFFFFFFFL)
        fun xOf(i: Int) = sx + i * G
        fun zOf(j: Int) = sz + j * G
        val cost = HashMap<Long, Double>()
        fun cellCost(i: Int, j: Int): Double = cost.getOrPut(key(i, j)) {
            val x = xOf(i)
            val z = zOf(j)
            val r = sqrt((x - cx) * (x - cx) + (z - cz) * (z - cz))
            // (within its own stretch of the ring, from its end by the volcano round to the lake)
            var t = (atan2(z - cz, x - cx) - from) * dir
            while (t < 0) t += 2 * PI
            while (t >= 2 * PI) t -= 2 * PI
            val inStretch = t <= span + 0.3 || t >= 2 * PI - 0.3
            when {
                // (it may pass closer to the town, or nearer the wall, than a river round the ring: dearly)
                r < s.size.hubRadius + 6.0 || r > s.size.radius - 14.0 || !inStretch -> INF
                forbid.at(x, z) && !inLake(s, x, z) -> INF
                r < rMin || r > rMax -> 60.0 + nodeCost(s, x, z, salt)
                else -> nodeCost(s, x, z, salt) + 0.04 * (r - prefer) * (r - prefer) +
                    (if ((BiomeDresser.routeAt(s, floor(x).toInt(), floor(z).toInt(), all = true)?.dist ?: 99.0) < 7.0) 8.0 else 0.0) +
                    (if (r < rInner && !inLake(s, x, z)) 0.3 * (rInner - r) * (rInner - r) else 0.0)
            }
        }
        val best = HashMap<Long, Double>()
        val back = HashMap<Long, Long>()
        val start = key(0, 0)
        var goal: Long? = null
        var n = 0
        val reach = (2 * s.size.radius / G).toInt() + 2
        for (sp in springs) {
        sx = sp[0]
        sz = sp[1]
        cost.clear(); best.clear(); back.clear()
        val open = java.util.PriorityQueue<Pair<Double, Long>>(compareBy { it.first })
        best[start] = 0.0
        open += 0.0 to start
        n = 0
        while (open.isNotEmpty() && n++ < 150_000) {
            val (c, k) = open.poll()
            if (c > (best[k] ?: INF) + 1e-9) continue
            val i = (k shr 32).toInt()
            val j = k.toInt()
            // (there: well out into the lake, clear of what's kept clear there)
            if (inLake(s, xOf(i), zOf(j)) && !forbid.at(xOf(i), zOf(j)) && (k != start)) {
                val dx = xOf(i) - (s.habitats["water"]!!.x + 0.5)
                val dz = zOf(j) - (s.habitats["water"]!!.z + 0.5)
                if ((-1..1).all { a -> (-1..1).all { b -> inLake(s, xOf(i + a), zOf(j + b)) } } || dx * dx + dz * dz < 400) { goal = k; break }
            }
            for (di in -1..1) for (dj in -1..1) {
                if (di == 0 && dj == 0) continue
                val ni = i + di
                val nj = j + dj
                if (abs(ni) > reach || abs(nj) > reach) continue
                val cc = cellCost(ni, nj)
                if (cc >= INF) continue
                val nk = key(ni, nj)
                val nc = c + sqrt((di * di + dj * dj).toDouble()) * G * cc
                if (nc < (best[nk] ?: INF)) { best[nk] = nc; back[nk] = k; open += nc to nk }
            }
        }
        if (goal != null) break
        }
        if (goal == null) { why["river $salt"] = "no way down at all (from ${springs.size} springs, searched $n)"; return null }
        val cells = ArrayList<DoubleArray>()
        var cur: Long? = goal
        while (cur != null) { cells += doubleArrayOf(xOf((cur shr 32).toInt()), zOf(cur.toInt())); cur = back[cur] }
        cells.reverse()
        // its corners cut (three rounds), then a point every half block
        var pts: List<DoubleArray> = cells
        repeat(3) {
            if (pts.size < 3) return@repeat
            val o = ArrayList<DoubleArray>()
            o += pts.first()
            for (q in 0 until pts.size - 1) {
                val a = pts[q]; val b2 = pts[q + 1]
                o += doubleArrayOf(a[0] * 0.75 + b2[0] * 0.25, a[1] * 0.75 + b2[1] * 0.25)
                o += doubleArrayOf(a[0] * 0.25 + b2[0] * 0.75, a[1] * 0.25 + b2[1] * 0.75)
            }
            o += pts.last()
            pts = o
        }
        val xs = ArrayList<Double>()
        val zs = ArrayList<Double>()
        for (q in 0 until pts.size - 1) {
            val a = pts[q]; val b2 = pts[q + 1]
            val len = sqrt((b2[0] - a[0]) * (b2[0] - a[0]) + (b2[1] - a[1]) * (b2[1] - a[1]))
            val steps = max(1, (len / 0.5).toInt())
            for (t in 0 until steps) { xs += a[0] + (b2[0] - a[0]) * t / steps; zs += a[1] + (b2[1] - a[1]) * t / steps }
        }
        xs += pts.last()[0]; zs += pts.last()[1]
        return finish(s, xs, zs, salt, forbid, maxHalf, rMax)
    }

    /** A river's line made a river: its loops, its end in the lake, its width from spring to mouth. */
    private fun finish(s: Sanctuary, xs: ArrayList<Double>, zs: ArrayList<Double>, salt: Int, forbid: Forbid, maxHalf: Double, rMax: Double): River? {
        // newest: swung from side to side in long, uneven loops, the way a river wanders over its plain
        if (s.riverStyle >= 6) {
            val (mx, mz) = meander(s, xs.toDoubleArray(), zs.toDoubleArray(), salt, forbid, 17.0 * scale(s), 125.0 * sqrt(scale(s)), rMax + 6)
            xs.clear(); zs.clear(); xs.addAll(mx.toList()); zs.addAll(mz.toList())
        }
        // it ends a few blocks out into the lake, where it first reaches it
        var end = xs.size
        for (i in xs.indices) {
            if (i + 6 < xs.size && (0..6).all { inLake(s, xs[i + it], zs[i + it]) }) { end = minOf(xs.size, i + 8); break }
        }
        if (end < 2) return null
        val ax = DoubleArray(end) { xs[it] }
        val az = DoubleArray(end) { zs[it] }
        val along = DoubleArray(end)
        for (i in 1 until end) along[i] = along[i - 1] + sqrt((ax[i] - ax[i - 1]) * (ax[i] - ax[i - 1]) + (az[i] - az[i - 1]) * (az[i] - az[i - 1]))
        val len = along[end - 1]
        if (len < 48) { why["river $salt"] = "too short ($len)"; return null }
        why.remove("river $salt")
        // narrow at the spring, a proper river by a third of the way, a little wider again where it meets the lake
        val half = DoubleArray(end) { i ->
            val grow = BiomeDresser.smoothstep(along[i] / min(len * 0.3, 90.0))
            // (newest: its width keeps changing, wider pools and narrower runs)
            val wobble = if (s.riverStyle >= 6) ((Noise.value(s.seed + 5151 + salt, along[i] / 26.0, 0.5) - 0.5) * 1.6 + (Noise.value(s.seed + 5252 + salt, along[i] / 9.0, 0.5) - 0.5) * 0.5) * grow
                else (Noise.value(s.seed + 5151 + salt, along[i] / 30.0, 0.5) - 0.5) * 0.8 * grow
            val mouth = BiomeDresser.smoothstep((14 - (len - along[i])) / 14.0) * 0.8
            (1.5 + (maxHalf - 1.5) * grow + wobble + mouth).coerceIn(1.5, maxHalf + 0.8)
        }
        val zones = Array(end) { ZoneLayout.locate(s, floor(ax[it]).toInt(), floor(az[it]).toInt())?.zone ?: ZoneLayout.HUB }
        return River(ax, az, along, half, zones)
    }
}
