package com.rickygamer28.sanctuary.world

import com.rickygamer28.sanctuary.CobblemonSanctuary
import com.rickygamer28.sanctuary.Sanctuaries
import com.rickygamer28.sanctuary.SanctuaryConfig
import com.rickygamer28.sanctuary.data.Sanctuary
import com.rickygamer28.sanctuary.data.SanctuaryData
import com.rickygamer28.sanctuary.data.SanctuarySize
import com.rickygamer28.sanctuary.data.SanctuaryState
import net.minecraft.core.BlockPos
import net.minecraft.core.registries.BuiltInRegistries
import net.minecraft.tags.BlockTags
import net.minecraft.server.level.ServerLevel
import net.minecraft.world.level.levelgen.Heightmap
import java.util.UUID
import kotlin.math.sqrt

/** Every column offset within the largest sanctuary and its mountain rim, sorted from the centre outwards. */
object ColumnOrder {
    val R = SanctuarySize.MAX_RADIUS + Sanctuaries.RIM
    val dx: IntArray
    val dz: IntArray
    private val distSq: IntArray
    private val reverse: IntArray
    private val side = R * 2 + 1

    /** Index of the column at offset (dx, dz) from the centre, or -1 if outside. */
    fun indexOf(dx: Int, dz: Int): Int {
        if (dx < -R || dx > R || dz < -R || dz > R) return -1
        return reverse[(dx + R) * side + (dz + R)]
    }

    init {
        // (each column packed into one number, sorting by distance, then x, then z, as before: a plain sort of
        // longs instead of ~800 000 little arrays, many times faster)
        val tmp = LongArray(side * side)
        var n = 0
        for (x in -R..R) for (z in -R..R) {
            val d = x * x + z * z
            if (d <= R * R) tmp[n++] = (d.toLong() shl 40) or ((x + R).toLong() shl 20) or (z + R).toLong()
        }
        val keys = tmp.copyOf(n)
        keys.sort()
        dx = IntArray(n) { ((keys[it] shr 20) and 0xFFFFF).toInt() - R }
        dz = IntArray(n) { (keys[it] and 0xFFFFF).toInt() - R }
        distSq = IntArray(n) { (keys[it] shr 40).toInt() }
        reverse = IntArray(side * side) { -1 }
        for (i in dx.indices) reverse[(dx[i] + R) * side + (dz[i] + R)] = i
    }

    /** Number of columns within [radius]. */
    fun countWithin(radius: Int): Int {
        val target = radius * radius
        var lo = 0
        var hi = distSq.size
        while (lo < hi) {
            val mid = (lo + hi) ushr 1
            if (distSq[mid] <= target) lo = mid + 1 else hi = mid
        }
        return lo
    }
}

/**
 * Builds the valley from the centre outwards, a time-limited number of columns per tick and only in loaded chunks:
 * the biomes, then the wall, then the mountain rim. When a new type arrives or the sanctuary grows it's swept again;
 * finished columns are skipped.
 */
object SanctuaryGenerator {
    private val cursors = HashMap<UUID, Int>()
    /** Where the nature wave (trees, plants…) and the extras wave (resident spots) have got to. */
    private val natureCursors = HashMap<UUID, Int>()
    private val extrasCursors = HashMap<UUID, Int>()
    /**
     * The columns already rebuilt for the habitats being rebuilt now (a look change, a habitat waking up…). A pass
     * that starts over (a den was taken down, a landmark moved) mustn't clear and rebuild them all over again: with
     * a few dens about, that went on and on and the rest never got built.
     */
    private val redone = HashMap<UUID, java.util.BitSet>()

    /** Where the first wave (clearing away everything that isn't terrain) has got to. */
    private val clearCursors = HashMap<UUID, Int>()
    /** Columns set aside because their chunks weren't loaded yet (column index, and since when). */
    private val deferred = HashMap<UUID, ArrayDeque<Pair<Int, Long>>>()
    private val retryAt = HashMap<UUID, Long>()
    private val missedUnloaded = HashMap<UUID, Boolean>()
    private val recheckMeadow = HashSet<UUID>()

    fun forget(id: UUID) { redone.remove(id); cuts.remove(id); clearCursors.remove(id); natureCursors.remove(id); extrasCursors.remove(id); BiomeDresser.forgetPending(id); deferred.remove(id); com.rickygamer28.sanctuary.ui.RegionMap.forget(id); Caves.forget(id); grounded.remove(id); recheckMeadow.remove(id); cursors.remove(id); retryAt.remove(id); missedUnloaded.remove(id); requested.remove(id); waiting.remove(id); BiomePainter.forget(id); Rivers.forget(id); riversMarked.remove(id); builtPockets.remove(id); heldLeaves.remove(id); passStart.remove(id); passWork.remove(id); Escapes.forget(id); HeightPlan.forget(id); toCheck.remove(id); checking.remove(id); checkFull.remove(id); checkList.remove(id); lastFullCheck.remove(id) }

    // ------------------------------------------------------------------ loading the chunks it builds in
    // Building only where players happen to have chunks loaded (their render distance) split the valley into
    // separate passes, and things that cross from one part into another (trees, boulders, dens) came out cut or
    // half-built. Now the builder loads the chunks it's about to build in, a little ahead of itself, and keeps
    // them loaded for a short while, so the whole valley is built in one go whatever the render distance.

    private val BUILD_TICKET: net.minecraft.server.level.TicketType<net.minecraft.world.level.ChunkPos> =
        net.minecraft.server.level.TicketType.create("cobblemon_sanctuary_build", Comparator.comparingLong<net.minecraft.world.level.ChunkPos> { it.toLong() }, 20 * 45)
    private val requested = HashMap<UUID, HashMap<Long, Long>>()
    /** The column the builder is waiting on to load, and since when. */
    private val waiting = HashMap<UUID, Pair<Int, Long>>()

    private fun loadChunks() = runCatching { SanctuaryConfig.loadChunksToBuild.get() }.getOrDefault(true)

    /** Keeps the chunk (and the ones around it) loaded for a while. */
    private fun request(level: ServerLevel, s: Sanctuary, cx: Int, cz: Int, now: Long) {
        val m = requested.getOrPut(s.id) { HashMap() }
        val k = net.minecraft.world.level.ChunkPos.asLong(cx, cz)
        val t = m[k]
        if (t != null && now - t < 20L * 30) return
        m[k] = now
        val pos = net.minecraft.world.level.ChunkPos(cx, cz)
        level.chunkSource.addRegionTicket(BUILD_TICKET, pos, 1, pos)
    }

    /** Time the builder used per tick lately (smoothed). */
    private var usedMillis = 0.0

    /**
     * How long the builder may work this tick: at least [SanctuaryConfig.generationMillis], and more while the rest of
     * the server leaves time to spare (keeping the whole tick under ~40 ms of its 50), up to generationMillisMax.
     */
    private fun buildMillis(level: ServerLevel): Long {
        val max = SanctuaryConfig.generationMillisMax.get().toDouble().coerceAtLeast(2.0)
        val start = SanctuaryConfig.generationMillis.get().toDouble().coerceIn(2.0, max)
        if (budgetMs <= 0) budgetMs = start
        // Steer by the whole tick, not just the builder's own part: every block placed also costs lighting, sending
        // the change to players and loading chunks, which happens elsewhere in the tick. Keep the tick well under
        // its 50 ms so Pokémon keep moving smoothly; speed up while there's room, back off fast when it gets close.
        val tick = runCatching { level.server.currentSmoothedTickTime.toDouble() }.getOrDefault(0.0)
        // nobody in the sanctuary: no one to see Pokémon move jumpily, so the builder may also take the server's spare
        // time beyond generationMillisMax (up to 45 ms), but only while the whole tick stays under 50 ms: players
        // elsewhere never lose any speed for it
        val empty = runCatching { SanctuaryConfig.buildFasterWhenEmpty.get() && level.players().isEmpty() }.getOrDefault(false)
        val cap = if (empty) maxOf(max, EMPTY_MAX) else max
        if (SanctuaryConfig.buildFast.get()) {
            // fast: use the full time; only ease off if the server gets badly behind (over ~70 ms a tick)
            budgetMs = when {
                tick > 70 -> budgetMs * 0.85
                budgetMs >= max && tick > 47 -> if (tick > 50) maxOf(max, budgetMs * 0.85) else budgetMs
                else -> budgetMs * 1.1 + 0.5
            }.coerceIn(2.0, cap)
            return budgetMs.toLong().coerceAtLeast(2)
        }
        budgetMs = when {
            tick > 45 -> budgetMs * 0.8
            tick > 38 -> budgetMs * 0.95
            tick in 0.1..30.0 -> budgetMs * 1.04 + 0.1
            else -> budgetMs
        }.coerceIn(2.0, max)
        return budgetMs.toLong().coerceAtLeast(2)
    }

    /** The most the builder takes a tick while nobody is in the sanctuary. */
    private const val EMPTY_MAX = 45.0

    /** The builder's time per tick right now (adjusted as the server gets busier or quieter). */
    private var budgetMs = 0.0

    /** Asks for the chunks of the next columns to be loaded. */
    private fun prefetch(level: ServerLevel, s: Sanctuary, from: Int, total: Int, now: Long, ahead: Int = 12000) {
        if (!loadChunks() || now % 2L != 0L) return
        var last = Long.MIN_VALUE
        for (idx in from until minOf(total, from + ahead)) {
            val x = s.center.x + ColumnOrder.dx[idx]
            val z = s.center.z + ColumnOrder.dz[idx]
            val k = net.minecraft.world.level.ChunkPos.asLong(x shr 4, z shr 4)
            if (k == last) continue
            last = k
            request(level, s, x shr 4, z shr 4, now)
        }
    }

    /**
     * The column's chunk (and its neighbours) are loaded and ready to build in. If not, they're asked for and
     * this returns false; after waiting too long it gives up on the column for this pass.
     */
    private fun ready(level: ServerLevel, s: Sanctuary, idx: Int, x: Int, z: Int, now: Long): Boolean? {
        val cx = x shr 4
        val cz = z shr 4
        var all = true
        for (dx in -1..1) for (dz in -1..1) if (!level.hasChunk(cx + dx, cz + dz)) { all = false; break }
        if (all) { waiting.remove(s.id); return true }
        if (!loadChunks()) return if (level.hasChunk(cx, cz)) true else null
        request(level, s, cx, cz, now)
        val w = waiting[s.id]
        if (w == null || w.first != idx) { waiting[s.id] = idx to now; return false }
        // waited ten seconds: build it anyway if its own chunk is there, otherwise skip it for now
        if (now - w.second > 200) { waiting.remove(s.id); return if (level.hasChunk(cx, cz)) true else null }
        return false
    }

    /**
     * Are the column's chunk and its neighbours loaded? If not, all the missing ones are asked for. Null when they
     * can't be loaded (chunk loading for building is off and its own chunk isn't there).
     */
    private fun chunksReady(level: ServerLevel, s: Sanctuary, x: Int, z: Int, now: Long): Boolean? {
        val cx = x shr 4
        val cz = z shr 4
        var all = true
        for (dx in -1..1) for (dz in -1..1) if (!level.hasChunk(cx + dx, cz + dz)) {
            all = false
            if (loadChunks()) request(level, s, cx + dx, cz + dz, now)
        }
        if (all) return true
        if (!loadChunks()) return if (level.hasChunk(cx, cz)) true else null
        return false
    }

    fun isGrowing(s: Sanctuary) = s.generationDirty || cursors.containsKey(s.id) || (s.planned && s.state == SanctuaryState.ACTIVE && !HeightPlan.isReady(s))

    /** A chunk of this sanctuary just loaded: if parts were skipped earlier, try again soon. */
    fun nudge(s: Sanctuary, now: Long) {
        if (missedUnloaded[s.id] != true || cursors.containsKey(s.id)) return
        val soon = now + 40
        val cur = retryAt[s.id]
        if (cur == null || cur > soon) retryAt[s.id] = soon
    }

    private fun total(s: Sanctuary) = ColumnOrder.countWithin(s.size.radius + Sanctuaries.RIM)

    /** Progress of the current building sweep, 0..100, or null when not building. */
    fun progress(s: Sanctuary): Int? {
        val c = cursors[s.id] ?: return if (s.generationDirty) 0 else null
        val all = c.toLong() + (clearCursors[s.id] ?: total(s)) + (natureCursors[s.id] ?: 0) + (extrasCursors[s.id] ?: 0)
        return (all * 100L / (4L * total(s).coerceAtLeast(1))).toInt().coerceAtMost(99)
    }

    /** When the current building pass started (wall clock, ms), and the builder's own time in it (ms). */
    private val passStart = HashMap<UUID, Long>()
    private val passWork = HashMap<UUID, Double>()

    /** How fast the builder is getting through the valley: [cursor, time (ms), columns per second]. */
    private val pace = HashMap<UUID, DoubleArray>()

    /** For the self-test: when each wave of the passes finished (seconds into the pass), and how often a wave stopped to wait for chunks. */
    private val timeline = HashMap<UUID, ArrayList<String>>()
    private val waits = HashMap<UUID, IntArray>()
    private val passMarks = HashMap<UUID, LinkedHashMap<String, String>>()
    private val passCount = HashMap<UUID, Int>()
    private val stageStart = HashMap<UUID, Long>()
    private fun mark(s: Sanctuary, what: String) {
        val t0 = passStart[s.id] ?: return
        val m = passMarks.getOrPut(s.id) { LinkedHashMap() }
        if (what !in m) m[what] = "%.1f".format((System.currentTimeMillis() - t0) / 1000.0)
    }
    /** A pass begins: the one before goes into the timeline. */
    private fun passBegins(s: Sanctuary) {
        if (!com.rickygamer28.sanctuary.SelfTest.active) return
        val now = System.currentTimeMillis()
        val st = stageStart.getOrPut(s.id) { now }
        flushPass(s)
        passCount[s.id] = (passCount[s.id] ?: 0) + 1
        passMarks[s.id] = linkedMapOf("start" to "%.0f".format((now - st) / 1000.0))
    }
    private fun flushPass(s: Sanctuary) {
        val m = passMarks.remove(s.id) ?: return
        val l = timeline.getOrPut(s.id) { ArrayList() }
        if (l.size < 40) l += m.entries.joinToString(" ") { "${it.key} ${it.value}" }
    }
    fun timeline(s: Sanctuary): String {
        flushPass(s)
        val w = waits[s.id]
        val out = "${passCount[s.id] ?: 0} passes [" + timeline[s.id].orEmpty().joinToString("; ") + "]" +
            (w?.let { " | chunk waits: clear ${it[0]}, land ${it[1]}, nature ${it[2]}, extras ${it[3]}" } ?: "")
        timeline.remove(s.id); waits.remove(s.id); passCount.remove(s.id); stageStart.remove(s.id)
        return out
    }

    private fun trackPace(s: Sanctuary) {
        val c = (cursors[s.id] ?: return).toDouble()
        val t = System.currentTimeMillis().toDouble()
        val p = pace.getOrPut(s.id) { doubleArrayOf(c, t, 0.0) }
        val dt = (t - p[1]) / 1000.0
        if (dt < 2.0) return
        val rate = ((c - p[0]) / dt).coerceAtLeast(0.0)
        p[2] = if (p[2] == 0.0) rate else p[2] * 0.7 + rate * 0.3
        p[0] = c; p[1] = t
    }

    /** Roughly how many minutes are left in this building pass (null when not building or not known yet). */
    fun minutesLeft(s: Sanctuary): Int? {
        val c = cursors[s.id] ?: return null
        val rate = pace[s.id]?.get(2)?.takeIf { it > 1 } ?: return null
        return Math.ceil((total(s) - c) / rate / 60.0).toInt().coerceAtLeast(1)
    }

    private val repairCursor = HashMap<UUID, Int>()
    private val repaired = HashMap<UUID, Int>()

    /**
     * The columns the builder has worked on since the last finished leftover check. After a building pass only
     * they (and the chunks around them) are checked again, not the whole valley: a pass that redid a pond no longer
     * means walking ~150 000 columns. The whole valley is still checked after every server start, a Reshape or a
     * new layout, and at most every [FULL_CHECK_MS] while building goes on (a safety net for anything else).
     */
    private val toCheck = HashMap<UUID, java.util.BitSet>()
    /** What the check going on now is for (taken from [toCheck] when it began: what changes meanwhile waits for the next). */
    private val checking = HashMap<UUID, java.util.BitSet>()
    /** The current check covers the whole valley. */
    private val checkFull = HashMap<UUID, Boolean>()
    /** The current (partial) check's columns, in building order. */
    private val checkList = HashMap<UUID, IntArray>()
    /** When the whole valley was last checked (wall clock, ms). */
    private val lastFullCheck = HashMap<UUID, Long>()
    private const val FULL_CHECK_MS = 30L * 60 * 1000

    /** The builder worked on column [idx]: it's looked at by the next leftover check. */
    private fun touched(s: Sanctuary, idx: Int) = toCheck.getOrPut(s.id) { java.util.BitSet() }.set(idx)

    /**
     * Something besides the builder changed the ground at (x, z) (a Valley Heart piece taken down, its old blocks
     * put back): the column is looked at by the next leftover check too, and one is done soon.
     */
    fun touchedAt(s: Sanctuary, x: Int, z: Int) {
        val idx = ColumnOrder.indexOf(x - s.center.x, z - s.center.z)
        if (idx < 0) return
        touched(s, idx)
        if (!repairCursor.containsKey(s.id) && !cursors.containsKey(s.id)) scheduleCheck(s.id, full = false)
    }

    /**
     * The columns a partial check goes over: those in every chunk the builder worked in, and the chunks around
     * them (trees, water and the checks' own look at the neighbours reach over, and ground a rebuilt column's
     * neighbours left lower), in building order. Null when that's most of the valley anyway: then it's all checked.
     */
    private fun focusList(s: Sanctuary, total: Int): IntArray? {
        val t = checking[s.id] ?: return IntArray(0)
        return byChunk(s, t, total)
    }

    /** The partial check by chunk: every chunk the builder worked in, and the chunks round them. */
    private fun byChunk(s: Sanctuary, t: java.util.BitSet, total: Int): IntArray? {
        val chunks = HashSet<Long>()
        var c = t.nextSetBit(0)
        while (c >= 0) {
            chunks.add(net.minecraft.world.level.ChunkPos.asLong((s.center.x + ColumnOrder.dx[c]) shr 4, (s.center.z + ColumnOrder.dz[c]) shr 4))
            c = t.nextSetBit(c + 1)
        }
        val grown = HashSet<Long>()
        for (k in chunks) {
            val cx = net.minecraft.world.level.ChunkPos.getX(k)
            val cz = net.minecraft.world.level.ChunkPos.getZ(k)
            for (ox in -1..1) for (oz in -1..1) grown.add(net.minecraft.world.level.ChunkPos.asLong(cx + ox, cz + oz))
        }
        if (grown.size.toLong() * 256 > total / 2) return null
        val out = ArrayList<Int>(grown.size * 256)
        for (k in grown) {
            val bx = net.minecraft.world.level.ChunkPos.getX(k) shl 4
            val bz = net.minecraft.world.level.ChunkPos.getZ(k) shl 4
            for (x in bx until bx + 16) for (z in bz until bz + 16) {
                val idx = ColumnOrder.indexOf(x - s.center.x, z - s.center.z)
                if (idx in 0 until total) out += idx
            }
        }
        return out.toIntArray().also { it.sort() }
    }
    private val repairMissed = HashSet<UUID>()
    private val repairAgainAt = HashMap<UUID, Long>()

    /** Check the valley once after loading (and after each rebuild). */
    /**
     * Rebuilds the land in a circle of [radius] around (x, z): its trees come down whole (so anything left cut in
     * half goes), and every column is dressed again on the next pass. Returns how many columns will be redone.
     */
    fun repairArea(level: ServerLevel, s: Sanctuary, x: Int, z: Int, radius: Int): Int {
        BiomeDresser.removeTreesIn(level, BlockPos(x, 0, z), radius + 4, com.rickygamer28.sanctuary.SanctuaryDimension.GROUND_Y - 6, com.rickygamer28.sanctuary.SanctuaryDimension.GROUND_Y + 140)
        var n = 0
        for (dx in -radius..radius) for (dz in -radius..radius) {
            if (dx * dx + dz * dz > radius * radius) continue
            val idx = ColumnOrder.indexOf(x + dx - s.center.x, z + dz - s.center.z)
            if (idx < 0 || !s.dressed.get(idx)) continue
            // (a landmark or town building stands as it is: its walls would be cut down as if they were ground)
            if (Landmarks.near(s, x + dx, z + dz)) continue
            s.dressed.clear(idx)
            s.meadow.clear(idx)
            s.wipe.set(idx)
            n++
        }
        run { Trace.rebuild("repair here"); s.generationDirty = true }
        return n
    }

    fun isRepairing(s: Sanctuary) = repairCursor.containsKey(s.id)

    /**
     * How often each column was cut down by the cleanup since the server started. A column that keeps coming back
     * (the builder makes it that way on purpose, or something rebuilds it) is left alone after two tries, so the
     * builder and the cleanup can never undo each other's work forever.
     */
    private val cuts = HashMap<UUID, HashMap<Int, Int>>()
    private fun mayCut(s: Sanctuary, idx: Int): Boolean {
        val m = cuts.getOrPut(s.id) { HashMap() }
        val n = (m[idx] ?: 0) + 1
        m[idx] = n
        return n <= 2
    }

    /**
     * A mountain woke up or fell asleep: the caves change shape (its part opens or closes, and the tunnels joining
     * it to its neighbours), so the ground over all of them is built again (old tunnels filled, new ones dug).
     */
    fun redoCaves(s: Sanctuary) {
        val net = Caves.network(s) ?: return
        var n = 0
        val total = ColumnOrder.countWithin(s.size.radius)
        for (x in net.minX..net.maxX) for (z in net.minZ..net.maxZ) {
            val idx = ColumnOrder.indexOf(x - s.center.x, z - s.center.z)
            if (idx < 0 || idx >= total || !s.dressed.get(idx)) continue
            if (!Caves.near(s, x, z)) continue
            s.dressed.clear(idx); s.meadow.clear(idx); n++
        }
        if (n > 0) { Trace.rebuild("caves changed"); s.generationDirty = true }
    }

    fun scheduleCheck(id: UUID, full: Boolean = true) {
        // (a check started over: what it was for is still to check)
        checking.remove(id)?.let { toCheck.getOrPut(id) { java.util.BitSet() }.or(it) }
        repairCursor[id] = 0; repaired[id] = 0; heldLeaves.remove(id)
        // (a whole-valley check still to do stays one; a long while since the last one: this is one)
        val due = System.currentTimeMillis() - (lastFullCheck[id] ?: 0L) > FULL_CHECK_MS
        checkFull[id] = full || due || checkFull[id] == true
        checkList.remove(id)
    }

    /**
     * Safety net: walks over the finished valley and cuts down any column that stands far above where the terrain
     * should be (a leftover pillar of an old volcano, peak or mountain, whatever left it behind), then lets the
     * builder dress it again. Returns true while it's still busy.
     */
    private fun repair(level: ServerLevel, s: Sanctuary): Boolean {
        var i = repairCursor[s.id] ?: return false
        val ring = ZoneLayout.ring()
        val total = ColumnOrder.countWithin(s.size.radius - 2)
        // (what this check is for, taken as it begins: a column changed while it goes on is kept for the next one)
        if (!checking.containsKey(s.id)) checking[s.id] = toCheck.remove(s.id) ?: java.util.BitSet()
        // the whole valley, or only where the builder worked since the last check (and the chunks around)
        val list: IntArray? = if (checkFull[s.id] != false) null else checkList[s.id] ?: focusList(s, total).also {
            if (it == null) checkFull[s.id] = true else checkList[s.id] = it
        }
        val end = list?.size ?: total
        val started = System.nanoTime()
        val deadline = started + buildMillis(level) * 1_000_000L
        var scanned = 0
        var found = repaired[s.id] ?: 0
        val now = level.gameTime
        if (list == null) prefetch(level, s, i, total, now)
        BiomeDresser.beginHeights(s)
        try {
        while (i < end) {
            if ((++scanned and 31) == 0 && System.nanoTime() > deadline) break
            val at = i++
            val idx = list?.get(at) ?: at
            if (!s.dressed.get(idx)) continue
            val x = s.center.x + ColumnOrder.dx[idx]
            val z = s.center.z + ColumnOrder.dz[idx]
            when (ready(level, s, idx, x, z, now)) {
                false -> { i = at; break }
                null -> { repairMissed += s.id; continue }
                true -> {}
            }
            val atLandmark = Landmarks.near(s, x, z)
            val inDen = Dens.covers(s, x, z)
            // the Valley Heart's pieces in the habitats (a pier, a pond, a waterfall…): left be like landmarks
            val upgraded = HabitatUpgrades.covers(s, x, z)
            if (!atLandmark && !inDen && !upgraded && spillingPool(level, s, x, z) && mayCut(s, idx)) { s.dressed.clear(idx); s.wipe.set(idx); Trace.rebuild("pool that would spill", x, z); s.generationDirty = true }
            if (!atLandmark && !inDen && tooLow(level, s, x, z) && mayCut(s, idx)) { s.dressed.clear(idx); Trace.rebuild("ground too low", x, z); s.generationDirty = true }
            if (!atLandmark && !inDen && dryCoral(level, s, x, z) && mayCut(s, idx)) { s.dressed.clear(idx); Trace.rebuild("dry coral removed", x, z); s.generationDirty = true }
            // anything a player built (they can't build here): taken away, top down; if that leaves a hole in the
            // ground, the column is built again
            if (playerBlocks(level, s, x, z) && !atLandmark && !inDen && mayCut(s, idx)) { s.dressed.clear(idx); Trace.rebuild("player blocks removed", x, z); s.generationDirty = true }
            // a river runs here now (it came with an update, or the lake woke up): its bed is dug and its banks cut
            // (the Valley Heart's pieces and dens in its way come down with the old ground, and go up elsewhere)
            if (!atLandmark && riverToDig(level, s, x, z) && mayCut(s, idx)) { digRiver(s, x, z); Trace.rebuild("river dug", x, z); s.generationDirty = true; continue }
            // and the water an older river (or an older layout) left where the land is dry now
            if (!atLandmark && !inDen && !upgraded && strandedWater(level, s, x, z) && mayCut(s, idx)) { s.dressed.clear(idx); s.wipe.set(idx); Trace.rebuild("water where land should be", x, z); s.generationDirty = true; continue }
            // (a crown left without its trunk by a piece's footprint is still taken away: the pieces' own leaves stay)
            if (upgraded && !atLandmark) { orphanLeaves(level, s, x, z); caveWater(level, s, x, z) }
            // (by a landmark: only a bit of a mushroom's cap left in the air, as when the landmark moved and took the
            // middle of a toadstool with it)
            if (atLandmark || upgraded) floatingBits(level, s, x, z, onlyMushrooms = true)
            // an apricorn left hanging from nothing (its tree came down beside a column that wasn't built again)
            looseApricorns(level, x, z)
            if (atLandmark || upgraded) continue
            looseBlocks(level, x, z)
            floatingBits(level, s, x, z)
            orphanLeaves(level, s, x, z)
            waterHole(level, s, x, z)
            strayWater(level, s, x, z)
            if (!inDen) smallHole(level, s, x, z, ring)
            if (s.meadow.get(idx)) continue
            Dens.maybeBuild(level, s, x, z, ring)
            val top = level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, x, z) - 1
            val target = BiomeDresser.targetHeight(s, x, z, ring)
            // old ground left standing a few blocks over the land all around (what raised it moved away: a look
            // changed, a pocket went elsewhere): the column is built again at its height
            if (!inDen && staleHigh(level, s, x, z, ring, top, target) && Caves.at(s, x, z) == null &&
                EIGHT.count { (ox, oz) ->
                    val nx = x + ox
                    val nz = z + oz
                    level.hasChunk(nx shr 4, nz shr 4) && !Landmarks.near(s, nx, nz) &&
                        staleHigh(level, s, nx, nz, ring, level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, nx, nz) - 1, BiomeDresser.targetHeight(s, nx, nz, ring))
                } >= 4 && mayCut(s, idx)) {
                Trace.note(x, z, "ground too high $top->$target")
                s.dressed.clear(idx)
                run { Trace.rebuild("ground too high", x, z); s.generationDirty = true }
                continue
            }
            // a lone pillar of old ground (3 or more over its height, its sides lower): what stood by it went (a town
            // building taken down, a river's banks moved), and it was left standing
            if (!inDen && Caves.at(s, x, z) == null && lonePillar(level, s, x, z, top, target) && mayCut(s, idx)) {
                Trace.note(x, z, "lone pillar $top->$target")
                s.dressed.clear(idx)
                run { Trace.rebuild("lone pillar", x, z); s.generationDirty = true }
                continue
            }
            // leftovers standing in a lake (an old post, lantern or log from before it was a lake): the floating check
            // leaves alone whatever touches water, so they're looked for here
            if (target < BiomeDresser.WATER_Y && !inDen) {
                for (y in BiomeDresser.WATER_Y + 4 downTo target + 1) {
                    val p = BlockPos(x, y, z)
                    val st = level.getBlockState(p)
                    if (BiomeDresser.isLooseDecor(level, p, st)) {
                        Trace.note(x, z, "removed ${st.block} standing in the lake at $y")
                        level.setBlock(p, if (y <= BiomeDresser.WATER_Y) net.minecraft.world.level.block.Blocks.WATER.defaultBlockState() else net.minecraft.world.level.block.Blocks.AIR.defaultBlockState(), net.minecraft.world.level.block.Block.UPDATE_CLIENTS)
                    }
                }
            }
            // lava out in the open (left from an older layout's cave): only the caves' own pools may have it
            run {
                val pool = Caves.at(s, x, z)?.floor?.minus(1)
                for (y in target..top + 1) {
                    val p = BlockPos(x, y, z)
                    if (y != pool && level.getFluidState(p).`is`(net.minecraft.tags.FluidTags.LAVA))
                        level.setBlock(p, net.minecraft.world.level.block.Blocks.AIR.defaultBlockState(), net.minecraft.world.level.block.Block.UPDATE_ALL)
                }
            }
            // the coarse dirt older versions sprinkled on dirt paths: path again
            if (top == target && BiomeDresser.routeDistance(s, x, z) < 1.3) {
                val here = BlockPos(x, top, z)
                if (level.getBlockState(here).`is`(net.minecraft.world.level.block.Blocks.COARSE_DIRT) &&
                    net.minecraft.core.Direction.Plane.HORIZONTAL.count { d -> level.getBlockState(here.relative(d)).`is`(net.minecraft.world.level.block.Blocks.DIRT_PATH) } >= 1)
                    level.setBlock(here, net.minecraft.world.level.block.Blocks.DIRT_PATH.defaultBlockState(), net.minecraft.world.level.block.Block.UPDATE_CLIENTS)
            }
            // old ground left lying on a route (it should be level path): lower it and lay the path again
            if (!inDen && top > target && top <= target + 4 && BiomeDresser.routeDistance(s, x, z) < 1.3 && mayCut(s, idx) &&
                (target + 1..top).all { y -> BiomeDresser.isNatural(level.getBlockState(BlockPos(x, y, z))) && level.getBlockState(BlockPos(x, y, z)).fluidState.isEmpty }) {
                Trace.note(x, z, "route lowered $top->$target")
                for (y in target + 1..top) level.setBlock(BlockPos(x, y, z), net.minecraft.world.level.block.Blocks.AIR.defaultBlockState(), net.minecraft.world.level.block.Block.UPDATE_CLIENTS)
                s.dressed.clear(idx)
                run { Trace.rebuild("route lowered", x, z); s.generationDirty = true }
                continue
            }
            // a thin leftover: a lone column of old ground (soil in it, so not a rock spire or ice spike on purpose)
            // standing over the ground around it
            if (!inDen && top >= target + 2 && thinLeftover(level, x, z, top, target) && mayCut(s, idx)) {
                Trace.note(x, z, "thin leftover cut $top->$target")
                for (y in target + 1..top) {
                    val p = BlockPos(x, y, z)
                    if (BiomeDresser.isNatural(level.getBlockState(p))) level.setBlock(p, net.minecraft.world.level.block.Blocks.AIR.defaultBlockState(), net.minecraft.world.level.block.Block.UPDATE_CLIENTS)
                }
                s.dressed.clear(idx)
                run { Trace.rebuild("thin leftover", x, z); s.generationDirty = true }
                continue
            }
            if (!tooTall(level, s, x, z, ring, top, target)) continue
            // a real leftover is wide (decorations like ice spikes and rock spires are thin)
            val wide = listOf(4 to 0, -4 to 0, 0 to 4, 0 to -4).count { (ox, oz) ->
                val nx = x + ox
                val nz = z + oz
                level.hasChunk(nx shr 4, nz shr 4) &&
                    tooTall(level, s, nx, nz, ring, level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, nx, nz) - 1, BiomeDresser.targetHeight(s, nx, nz, ring))
            }
            if (wide < 3 || inDen || !mayCut(s, idx)) continue
            Trace.note(x, z, "too tall cut $top->$target")
            // cut the natural blocks above the target height, then dress the column again
            for (y in target + 1..top) {
                val p = BlockPos(x, y, z)
                if (BiomeDresser.isNatural(level.getBlockState(p))) level.setBlock(p, net.minecraft.world.level.block.Blocks.AIR.defaultBlockState(), net.minecraft.world.level.block.Block.UPDATE_CLIENTS)
            }
            s.dressed.clear(idx)
            if (found++ < 3) CobblemonSanctuary.LOGGER.info("Sanctuary: cut a leftover pillar at {} {} (was {}, should be {})", x, z, top, target)
            run { Trace.rebuild("too tall", x, z); s.generationDirty = true }
        }
        } finally {
            BiomeDresser.endHeights()
            usedMillis = usedMillis * 0.8 + (System.nanoTime() - started) / 1_000_000.0 * 0.2
        }
        repaired[s.id] = found
        if (i >= end) {
            repairCursor.remove(s.id)
            checkList.remove(s.id)
            grounded.remove(s.id)
            // parts of the valley weren't loaded: look again later, while someone is there to load them (the same
            // columns: what's to check is kept)
            val was = checking.remove(s.id)
            if (repairMissed.remove(s.id)) {
                repairAgainAt[s.id] = level.gameTime + 2400L
                was?.let { toCheck.getOrPut(s.id) { java.util.BitSet() }.or(it) }
            } else {
                repairAgainAt.remove(s.id)
                if (checkFull.remove(s.id) != false) lastFullCheck[s.id] = System.currentTimeMillis()
                // (what changed while it went on gets its own look soon)
                if (toCheck[s.id]?.isEmpty == false && !cursors.containsKey(s.id)) scheduleCheck(s.id, full = false)
            }
            if (found > 0) CobblemonSanctuary.LOGGER.info("Sanctuary: repaired {} columns", found)
            return false
        }
        repairCursor[s.id] = i
        return true
    }

    /**
     * A pool's water standing in this column (above the lake's level) beside lower ground: it pours over, and the
     * cleanup would be taking the spilt water away forever. The column is built again (as dry ground).
     */
    private fun spillingPool(level: ServerLevel, s: Sanctuary, x: Int, z: Int): Boolean {
        val target = BiomeDresser.targetHeight(s, x, z, ZoneLayout.ring())
        if (target <= BiomeDresser.WATER_Y) return false
        val st = level.getBlockState(BlockPos(x, target, z))
        if (!st.`is`(net.minecraft.world.level.block.Blocks.WATER)) return false
        if (BiomeDresser.pondLevel(s, x, z) != null) return false // a pond with its own level: it has banks
        return !BiomeDresser.poolSafe(s, x, z, target)
    }

    /**
     * A river's column with natural ground still standing over where its bed or bank should be (the river came with
     * an update, or the lake woke up). A bridge's own blocks over it don't count.
     */
    private fun riverToDig(level: ServerLevel, s: Sanctuary, x: Int, z: Int): Boolean {
        val rv = Rivers.at(s, x, z) ?: return false
        if (!rv.water) return false
        val target = BiomeDresser.targetHeight(s, x, z, ZoneLayout.ring())
        if (target >= BiomeDresser.WATER_Y) return false
        // (solid ground where its water should be: not ice, which the river has in the snow)
        val p = BlockPos(x, BiomeDresser.WATER_Y, z)
        val st = level.getBlockState(p)
        return BiomeDresser.isNatural(st) && st.fluidState.isEmpty && !st.`is`(net.minecraft.world.level.block.Blocks.ICE) && !HabitatUpgrades.isPiece(s, p)
    }

    /** Rivers already marked to be built again (per valley, by the rivers' layout), so it's done once. */
    private val riversMarked = HashMap<UUID, HashSet<Long>>()

    /**
     * A river isn't dug here: its whole course, water and banks, is built again (once: then it's dug). Banks far
     * from any undug water would otherwise be left standing.
     */
    private fun digRiver(s: Sanctuary, x: Int, z: Int) {
        val rv = Rivers.at(s, x, z) ?: return
        val mark = Rivers.rivers(s).getOrNull(rv.river)?.let { (it.xs.size.toLong() shl 32) + rv.river + (it.xs[0] * 1000).toLong() * 31 } ?: return
        if (!riversMarked.getOrPut(s.id) { HashSet() }.add(mark)) return
        for ((cx, cz) in Rivers.columns(s, rv.river)) {
            val idx = ColumnOrder.indexOf(cx - s.center.x, cz - s.center.z)
            if (idx < 0 || !s.dressed.get(idx)) continue
            if (Landmarks.near(s, cx, cz)) continue
            s.dressed.clear(idx)
            s.wipe.set(idx)
        }
    }

    /**
     * Open water standing at the lake's level in a column whose land is meant to be dry (an older river's course,
     * or an older layout's): the column is built again.
     */
    private fun strandedWater(level: ServerLevel, s: Sanctuary, x: Int, z: Int): Boolean {
        val target = BiomeDresser.targetHeight(s, x, z, ZoneLayout.ring())
        if (target < BiomeDresser.WATER_Y + 1) return false
        if (BiomeDresser.pondLevel(s, x, z) != null || Caves.at(s, x, z) != null) return false
        val p = BlockPos(x, BiomeDresser.WATER_Y, z)
        val st = level.getBlockState(p)
        if (!st.`is`(net.minecraft.world.level.block.Blocks.WATER) || !st.fluidState.isSource) return false
        return level.getBlockState(p.above()).isAir
    }

    /**
     * Is the ground here more than 3 blocks under where it should be (something changed the land's shape around it
     * after it was built)? Then the column is built again.
     */
    private fun tooLow(level: ServerLevel, s: Sanctuary, x: Int, z: Int): Boolean {
        val target = BiomeDresser.targetHeight(s, x, z, ZoneLayout.ring())
        val cave = Caves.at(s, x, z)
        // an open cave mouth is dug down to its floor on purpose
        val expected = if (cave != null && cave.mouth && target - cave.ceil < 4) cave.floor - 1 else target
        var y = level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, x, z) - 1
        val bottom = expected - 12
        while (y > bottom) {
            val st = level.getBlockState(BlockPos(x, y, z))
            if (!st.isAir && st.fluidState.isEmpty && BiomeDresser.isNatural(st)) break
            y--
        }
        return y < expected - 3
    }

    /**
     * Coral left out of the water (the lake moved, or shrank): it dies and stays as dark blocks in the beach or the
     * grass. It's taken away; returns true if it was in the ground itself (the column is then built again).
     */
    private fun dryCoral(level: ServerLevel, s: Sanctuary, x: Int, z: Int): Boolean {
        val top = level.getHeight(Heightmap.Types.WORLD_SURFACE, x, z) - 1
        val target = BiomeDresser.targetHeight(s, x, z, ZoneLayout.ring())
        var inGround = false
        for (y in top downTo maxOf(level.minBuildHeight + 1, minOf(top, target) - 3)) {
            val p = BlockPos(x, y, z)
            val st = level.getBlockState(p)
            if (!BiomeDresser.isCoral(st)) continue
            // under water, with water over it: a living reef, left be
            val wet = net.minecraft.core.Direction.entries.any { d -> level.getFluidState(p.relative(d)).`is`(net.minecraft.tags.FluidTags.WATER) }
            if (wet && !st.block.descriptionId.contains("dead_")) continue
            Trace.note(x, z, "dry coral removed at $y")
            level.setBlock(p, net.minecraft.world.level.block.Blocks.AIR.defaultBlockState(), net.minecraft.world.level.block.Block.UPDATE_CLIENTS)
            if (y <= target) inGround = true
        }
        return inGround
    }

    /** Removes what players built in this column. Returns true if the ground itself had some (a hole to fill). */
    private fun playerBlocks(level: ServerLevel, s: Sanctuary, x: Int, z: Int): Boolean {
        val top = level.getHeight(Heightmap.Types.WORLD_SURFACE, x, z) - 1
        val target = BiomeDresser.targetHeight(s, x, z, ZoneLayout.ring())
        val bottom = maxOf(level.minBuildHeight + 1, minOf(target, com.rickygamer28.sanctuary.SanctuaryDimension.GROUND_Y) - 30)
        var hole = false
        for (y in top downTo bottom) {
            val p = BlockPos(x, y, z)
            val st = level.getBlockState(p)
            if (ValleyBlocks.belongs(st)) continue
            Trace.removed(st)
            Trace.note(x, z, "removed player block ${st.block} at $y")
            ValleyBlocks.remove(level, p)
            if (y <= target) hole = true
        }
        return hole
    }

    /**
     * Plants and crystals left hanging in the air after the ground under them was lowered (they have no collision,
     * so older versions didn't see them) are removed, and Cobblemon crystal clusters on the ground stand upright.
     */
    /** "circle:x,z,r" in the zones to rebuild: the land a habitat gave back when it shrank. */
    private fun inRebuildCircle(s: Sanctuary, x: Int, z: Int): Boolean {
        for (k in s.rebuildZones) {
            if (!k.startsWith("circle:")) continue
            val v = k.removePrefix("circle:").split(',').mapNotNull { it.toDoubleOrNull() }
            if (v.size < 3) continue
            val dx = x - v[0]
            val dz = z - v[1]
            if (dx * dx + dz * dz <= (v[2] + 28) * (v[2] + 28)) return true
        }
        return false
    }

    /**
     * A small hole in the ground with sides two blocks high or more all round (where a habitat changed beside ground
     * that kept its old height, or two habitats' land meets at a step): players can't break blocks here, so whoever
     * fell in could never climb out. It's filled up to a block under its lowest side. (Bigger pits are seen to when
     * the land's shape is worked out: [Escapes].)
     */
    /** For the self-test: what the small-hole fill makes of column (x, z), without changing anything. */
    fun holeWhy(level: ServerLevel, s: Sanctuary, x: Int, z: Int): String = smallHole(level, s, x, z, ZoneLayout.ring(), dry = true)

    /** For the self test: what the quick look at a column before the hole check says ("go on": the check is done). */
    fun holeQuick(level: ServerLevel, s: Sanctuary, x: Int, z: Int): String = quickNoHole(level, s, x, z) ?: "go on"

    /** For the self test: whether the column is waiting for a check, or in the one going on. */
    fun checkState(s: Sanctuary, x: Int, z: Int): String {
        val idx = ColumnOrder.indexOf(x - s.center.x, z - s.center.z)
        return "to check ${idx >= 0 && toCheck[s.id]?.get(idx) == true}, checking ${idx >= 0 && checking[s.id]?.get(idx) == true}, a check going on ${repairCursor.containsKey(s.id)}"
    }

    /** The quick look: why the column can't be the edge of a hole (null: it might be). */
    private fun quickNoHole(level: ServerLevel, s: Sanctuary, x: Int, z: Int): String? {
        fun ground(px: Int, pz: Int) = level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, px, pz) - 1
        val top = ground(x, z)
        var wall = false
        for (d in net.minecraft.core.Direction.Plane.HORIZONTAL) {
            val nx = x + d.stepX
            val nz = z + d.stepZ
            if (!level.hasChunk(nx shr 4, nz shr 4)) return "unloaded"
            val g = ground(nx, nz)
            if (g < top - 1) return "way out at ${nx - s.center.x},${nz - s.center.z} ground $g (hole $top)"
            if (g >= top + 2) wall = true
        }
        return if (wall) null else "no wall beside"
    }

    private fun smallHole(level: ServerLevel, s: Sanctuary, x: Int, z: Int, ring: List<String>, dry: Boolean = false): String {
        fun ground(px: Int, pz: Int) = level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, px, pz) - 1
        fun pack(px: Int, pz: Int) = (px.toLong() shl 32) or (pz.toLong() and 0xFFFFFFFFL)
        val top = ground(x, z)
        // (quickly first: a hole's edge always has a side two or more higher, and no side lower than a block down;
        // most columns have neither, and a hole is filled from its edge, so the rest needn't be looked round)
        if (!dry) quickNoHole(level, s, x, z)?.let { return it }
        // (dry ground only: a pool or a stream is meant to lie low; and never a cave's mouth)
        if (!level.getFluidState(BlockPos(x, top + 1, z)).isEmpty || !level.getFluidState(BlockPos(x, top, z)).isEmpty) return "wet"
        if (Caves.at(s, x, z) != null) return "cave"
        val cells = ArrayList<Long>()
        val heights = HashMap<Long, Int>()
        cells += pack(x, z); heights[pack(x, z)] = top
        val seen = HashSet<Long>(); seen += pack(x, z)
        var lowestSide = Int.MAX_VALUE
        var i = 0
        while (i < cells.size) {
            val k = cells[i++]
            val cx = (k shr 32).toInt()
            val cz = k.toInt()
            val hc = heights[k]!!
            for (d in net.minecraft.core.Direction.Plane.HORIZONTAL) {
                val nx = cx + d.stepX
                val nz = cz + d.stepZ
                val nk = pack(nx, nz)
                if (!level.hasChunk(nx shr 4, nz shr 4)) return "unloaded"
                val g = ground(nx, nz)
                if (nk in seen) continue
                // (a habitat piece's blocks beside it aren't ground to fill up to: it may be taken down again)
                if (g > top + 1 && (HabitatUpgrades.covers(s, nx, nz) || Landmarks.near(s, nx, nz) || Dens.covers(s, nx, nz))) return "a piece beside"
                // (nor ground beside it that's still to be built again, standing higher than its land will: filled up
                // to it, this would be left a pillar once it's lowered)
                if (g > top + 1 && g > BiomeDresser.targetHeight(s, nx, nz, ring) + 1 &&
                    ColumnOrder.indexOf(nx - s.center.x, nz - s.center.z).let { it >= 0 && !s.dressed.get(it) }) return "high side still to be built"
                // (nor something built standing tall beside it, not the land: what's left of a building that moved, say)
                if (g > BiomeDresser.targetHeight(s, nx, nz, ring) + 3) {
                    val side = level.getBlockState(BlockPos(nx, g, nz))
                    // (or a giant mushroom's stem or cap: a look's old mushrooms come down after the land's rebuilt)
                    if (side.block is net.minecraft.world.level.block.HugeMushroomBlock) return "a giant mushroom beside"
                    // (and a tree's trunk or roots: the hole's floor is then worked out again once the tree's gone or
                    // grown over; filled up to a trunk, it'd be left a pillar when an old look's trees come down)
                    if (side.`is`(net.minecraft.tags.BlockTags.LOGS) || side.`is`(net.minecraft.world.level.block.Blocks.MANGROVE_ROOTS)) return "a tree beside"
                    if (!BiomeDresser.isNatural(side) && !side.`is`(net.minecraft.tags.BlockTags.LEAVES)) return "something built beside"
                }
                // a way out: lower ground beside it, or a step of one up
                if (g < top - 1 || g <= hc + 1 && (g > top + 1)) return "way out at ${nx - s.center.x},${nz - s.center.z} ground $g (hole $top)"
                if (g <= top + 1) {
                    // more of the hole (its floor isn't quite level)
                    if (!level.getFluidState(BlockPos(nx, g + 1, nz)).isEmpty || Caves.at(s, nx, nz) != null) return "wet or cave beside"
                    seen += nk; cells += nk; heights[nk] = g
                    // (a wider dip is filled too while it's shallow: up to 20 columns, see below)
                    if (cells.size > 20) return "bigger than 20"
                } else lowestSide = minOf(lowestSide, g)
            }
        }
        if (lowestSide == Int.MAX_VALUE) return "no sides"
        val fillTo = lowestSide - 1
        // (more than 6 columns: only a shallow dip, at most 3 blocks deep, as where lowered land meets ground kept
        // at its old height; a deeper, wider pit is the land's own shape)
        if (cells.size > 6 && lowestSide - heights.values.min() > 3) return "bigger than 6 and deep"
        for (k in cells) {
            val cx = (k shr 32).toInt()
            val cz = k.toInt()
            val g = heights[k]!!
            // (only the valley's own ground: never a landmark, a den, a Valley Heart piece, or a block someone
            // or something put there, which would be copied up to fill it)
            if (Landmarks.near(s, cx, cz) || Dens.covers(s, cx, cz) || HabitatUpgrades.covers(s, cx, cz)) return "built ground"
            val st = level.getBlockState(BlockPos(cx, g, cz))
            if (!BiomeDresser.isNatural(st) || st.`is`(net.minecraft.world.level.block.Blocks.WATER)) return "not natural ground"
            if (fillTo <= g) continue
            // (no higher than a few blocks over where the land should be: anything more is the land's shape itself)
            if (fillTo > BiomeDresser.targetHeight(s, cx, cz, ring) + 3) return "too high over the land's height (${BiomeDresser.targetHeight(s, cx, cz, ring)} -> $fillTo)"
            for (y in g + 1..fillTo) if (!level.getBlockState(BlockPos(cx, y, cz)).canBeReplaced()) return "blocked at $y"
        }
        if (dry) return "would fill ${cells.size} to $fillTo"
        for (k in cells) {
            val cx = (k shr 32).toInt()
            val cz = k.toInt()
            val g = heights[k]!!
            if (fillTo <= g) continue
            val surface = level.getBlockState(BlockPos(cx, g, cz))
            val under = if (surface.`is`(net.minecraft.tags.BlockTags.DIRT) && !surface.`is`(net.minecraft.world.level.block.Blocks.DIRT)) net.minecraft.world.level.block.Blocks.DIRT.defaultBlockState() else surface
            if (under !== surface) level.setBlock(BlockPos(cx, g, cz), under, net.minecraft.world.level.block.Block.UPDATE_CLIENTS)
            for (y in g + 1..fillTo) level.setBlock(BlockPos(cx, y, cz), if (y == fillTo) surface else under, net.minecraft.world.level.block.Block.UPDATE_CLIENTS)
            Trace.note(cx, cz, "small hole filled $g->$fillTo (sides " + net.minecraft.core.Direction.Plane.HORIZONTAL.joinToString(",") { d ->
                val nx = cx + d.stepX; val nz = cz + d.stepZ
                "${ground(nx, nz)}/${BiomeDresser.targetHeight(s, nx, nz, ring)}${if (HabitatUpgrades.covers(s, nx, nz)) "p" else ""}${if (Landmarks.near(s, nx, nz)) "L" else ""}${ColumnOrder.indexOf(nx - s.center.x, nz - s.center.z).let { if (it >= 0 && !s.dressed.get(it)) "u" else "" }}"
            } + ")")
        }
        return "filled"
    }

    private fun looseApricorns(level: ServerLevel, x: Int, z: Int) {
        val ground = level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, x, z) - 1
        val top = level.getHeight(Heightmap.Types.WORLD_SURFACE, x, z) - 1
        for (y in maxOf(ground - 8, level.minBuildHeight)..minOf(top, ground + 24)) {
            val p = BlockPos(x, y, z)
            if (BiomeDresser.isLooseApricorn(level, p)) { Trace.note(x, z, "loose apricorn at $y cleared"); level.setBlock(p, net.minecraft.world.level.block.Blocks.AIR.defaultBlockState(), net.minecraft.world.level.block.Block.UPDATE_CLIENTS) }
        }
    }

    private fun looseBlocks(level: ServerLevel, x: Int, z: Int) {
        val ground = level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, x, z) - 1
        val top = level.getHeight(Heightmap.Types.WORLD_SURFACE, x, z) - 1
        val air = net.minecraft.world.level.block.Blocks.AIR.defaultBlockState()
        var y = top
        // (down to the top block itself: a carpet counts as ground for the height map, but can be left hanging)
        while (y >= ground && y > top - 64) {
            val p = BlockPos(x, y, z)
            val st = level.getBlockState(p)
            y--
            if (st.isAir || st.`is`(BlockTags.LEAVES) || st.`is`(BlockTags.LOGS)) continue
            // (hanging plants are checked one by one from the top: a vine hangs from the one above it, so only the
            // lowest of a column left hanging would look held up)
            val hanging = st.`is`(net.minecraft.world.level.block.Blocks.VINE) || st.`is`(net.minecraft.world.level.block.Blocks.CAVE_VINES) ||
                st.`is`(net.minecraft.world.level.block.Blocks.CAVE_VINES_PLANT) || st.`is`(net.minecraft.world.level.block.Blocks.HANGING_ROOTS)
            if (hanging) { if (!st.canSurvive(level, p)) level.setBlock(p, air, net.minecraft.world.level.block.Block.UPDATE_CLIENTS); continue }
            if (!level.getBlockState(p.below()).isAir) continue
            val cob = BiomeDresser.isCobblemonDecor(st)
            val floating = if (cob) level.getBlockState(p.above()).isAir else (BiomeDresser.isClutter(st) && !st.canSurvive(level, p))
            if (floating) level.setBlock(p, air, net.minecraft.world.level.block.Block.UPDATE_CLIENTS)
        }
        // Cobblemon crystal clusters placed by 1.0.0 were upside down: stand the ones on the ground up
        for (yy in ground..ground + 2) {
            val p = BlockPos(x, yy, z)
            val st = level.getBlockState(p)
            if (!BuiltInRegistries.BLOCK.getKey(st.block).let { it.namespace == "cobblemon" && it.path.endsWith("_cluster") }) continue
            val upright = BiomeDresser.pointUp(st)
            if (upright != st) level.setBlock(p, upright, net.minecraft.world.level.block.Block.UPDATE_CLIENTS)
        }
    }

    /**
     * Pieces left hanging in the air after the ground under them was lowered or a landmark was taken down: the top
     * of an old spire, a lamp post, a boulder, a bit of an old tree. Anything solid with nothing under it is followed
     * through everything it touches; if that's a small lump touching nothing else, it's floating and goes.
     * Big things (anything joined to the ground, or a player's sky base) are left alone, and so is anything holding
     * items (chests, the basket…).
     */
    /** Blocks this repair pass already found joined to the ground (a tree's canopy is traced once, not per column). */
    private val grounded = HashMap<UUID, HashSet<Long>>()

    private fun floatingBits(level: ServerLevel, s: Sanctuary, x: Int, z: Int, onlyMushrooms: Boolean = false) {
        val top = level.getHeight(Heightmap.Types.WORLD_SURFACE, x, z) - 1
        var y = top
        val bottom = maxOf(level.minBuildHeight + 1, top - 100)
        var checked = 0
        val known = grounded.getOrPut(s.id) { HashSet() }
        while (y > bottom && checked < 6) {
            val p = BlockPos(x, y, z)
            y--
            val st = level.getBlockState(p)
            if (st.isAir || !st.fluidState.isEmpty) continue
            // (leaves aren't a lump of their own: their tree may join them at a corner; orphaned leaves go separately)
            if (st.`is`(BlockTags.LEAVES)) continue
            val below = level.getBlockState(p.below())
            if (!below.isAir) {
                // (a toadstool's cap on its glowing middle and stem isn't ground yet: the stem may hang in the air)
                if (!below.`is`(BlockTags.LEAVES) && !below.`is`(BlockTags.LOGS) && !isHugeMushroom(below) && !below.`is`(net.minecraft.world.level.block.Blocks.SHROOMLIGHT) && below.fluidState.isEmpty) return // reached solid ground under it
                continue
            }
            if (p.asLong() in known) continue
            checked++
            if (isHugeMushroom(st)) {
                val shroom = unheldMushroom(level, p) ?: continue
                if (shroom.any { HabitatUpgrades.isPiece(s, it) }) continue
                Trace.note(x, z, "floating mushroom of ${shroom.size} blocks removed")
                for (q in shroom.sortedByDescending { it.y }) level.setBlock(q, net.minecraft.world.level.block.Blocks.AIR.defaultBlockState(), net.minecraft.world.level.block.Block.UPDATE_CLIENTS)
                return
            }
            if (onlyMushrooms) continue
            val lump = lumpAround(level, p, 3000, known) ?: continue
            val air = net.minecraft.world.level.block.Blocks.AIR.defaultBlockState()
            // top down, so nothing drops or pops off as items
            Trace.note(x, z, "floating lump of ${lump.size} removed at ${p.y}")
            for (q in lump.sortedByDescending { it.y }) { (level.getBlockEntity(q) as? net.minecraft.world.Container)?.let { net.minecraft.world.Containers.dropContents(level, q, it) }; level.setBlock(q, air, net.minecraft.world.level.block.Block.UPDATE_CLIENTS) }
            CobblemonSanctuary.LOGGER.debug("Sanctuary: removed a floating lump of {} blocks at {}", lump.size, p)
            return
        }
    }

    /**
     * Water standing above the lake level with open air beside it (a wall of water left by an older layout or a
     * leaky pond): it would spill, so it's taken away, from the top down.
     */
    /**
     * A dry hole in the lake: a column meant to be under water stands empty (open to the sky) down to its floor, with
     * the lake's water beside it. The builder places water without letting it flow, so nothing fills the gap by itself:
     * it's filled here, to the level of the water beside it.
     */
    private fun waterHole(level: ServerLevel, s: Sanctuary, x: Int, z: Int) {
        if (Caves.at(s, x, z) != null) return
        val target = BiomeDresser.targetHeight(s, x, z, ZoneLayout.ring())
        if (target >= BiomeDresser.WATER_Y) return
        val water = net.minecraft.world.level.block.Blocks.WATER
        // the surface of the lake beside it (at most the lake's own level)
        var surface = Int.MIN_VALUE
        for (d in net.minecraft.core.Direction.Plane.HORIZONTAL) {
            val nx = x + d.stepX
            val nz = z + d.stepZ
            if (!level.hasChunk(nx shr 4, nz shr 4)) continue
            for (y in BiomeDresser.WATER_Y downTo BiomeDresser.WATER_Y - 3) {
                val st = level.getBlockState(BlockPos(nx, y, nz))
                if (st.`is`(water) && st.fluidState.isSource) { if (y > surface) surface = y; break }
            }
        }
        if (surface == Int.MIN_VALUE || target >= surface) return
        val top = BlockPos(x, surface, z)
        if (!level.getBlockState(top).isAir || !level.canSeeSky(top)) return
        var y = surface
        var n = 0
        while (y > target - 2 && n < 40) {
            val p = BlockPos(x, y, z)
            val st = level.getBlockState(p)
            if (!st.isAir && !(st.`is`(water) && !st.fluidState.isSource)) break
            level.setBlock(p, water.defaultBlockState(), net.minecraft.world.level.block.Block.UPDATE_CLIENTS)
            y--; n++
        }
        if (n > 0) Trace.note(x, z, "filled a dry hole in the lake ($n blocks, from $surface)")
    }

    /**
     * In the caves: water left over inside the mountain (an older river's or lake's, or run in from outside), with
     * the cave beside or under it, goes. Also where a Valley Heart piece stands (its own water stays).
     */
    private fun caveWater(level: ServerLevel, s: Sanctuary, x: Int, z: Int) {
        val spot = Caves.at(s, x, z) ?: return
        val air = net.minecraft.world.level.block.Blocks.AIR.defaultBlockState()
        var n = 0
        for (y in spot.ceil + 3 downTo spot.floor - 2) {
            val p = BlockPos(x, y, z)
            val st = level.getBlockState(p)
            if (!st.`is`(net.minecraft.world.level.block.Blocks.WATER) || HabitatUpgrades.isPiece(s, p)) continue
            // (open to the cave, or a pool lying on its floor: none is meant to be in there)
            val open = !st.fluidState.isSource || level.getBlockState(p.below()).isAir || y <= spot.floor || net.minecraft.core.Direction.Plane.HORIZONTAL.any { d ->
                val q = p.relative(d)
                level.hasChunk(q.x shr 4, q.z shr 4) && level.getBlockState(q).let { it.isAir || it.`is`(net.minecraft.world.level.block.Blocks.WATER) && !it.fluidState.isSource }
            }
            if (open) { level.setBlock(p, air, net.minecraft.world.level.block.Block.UPDATE_CLIENTS); n++ }
        }
        if (n > 0) Trace.note(x, z, "water in the cave removed ($n)")
    }

    private fun strayWater(level: ServerLevel, s: Sanctuary, x: Int, z: Int) {
        caveWater(level, s, x, z)
        val top = level.getHeight(Heightmap.Types.WORLD_SURFACE, x, z) - 1
        val air = net.minecraft.world.level.block.Blocks.AIR.defaultBlockState()
        // over the lake (the ground under the water line, and no pond of its own here), no water stands above the
        // lake's surface: left from an older lake or a den, it's taken away even with water all round it
        if (BiomeDresser.targetHeight(s, x, z, ZoneLayout.ring()) < BiomeDresser.WATER_Y && BiomeDresser.pondLevel(s, x, z) == null && Caves.at(s, x, z) == null) {
            for (yy in top downTo BiomeDresser.WATER_Y + 1) {
                val p = BlockPos(x, yy, z)
                if (level.getBlockState(p).`is`(net.minecraft.world.level.block.Blocks.WATER)) { Trace.note(x, z, "water above the lake removed at $yy"); level.setBlock(p, air, net.minecraft.world.level.block.Block.UPDATE_CLIENTS) }
            }
        }
        var y = top
        while (y > BiomeDresser.WATER_Y) {
            val p = BlockPos(x, y, z)
            val st = level.getBlockState(p)
            if (!st.`is`(net.minecraft.world.level.block.Blocks.WATER)) {
                if (st.isAir || st.`is`(net.minecraft.world.level.block.Blocks.LILY_PAD)) { y--; continue }
                return
            }
            val open = net.minecraft.core.Direction.Plane.HORIZONTAL.any { d ->
                val n = p.relative(d)
                level.hasChunk(n.x shr 4, n.z shr 4) && level.getBlockState(n).isAir
            }
            if (!open) return
            level.setBlock(p, air, net.minecraft.world.level.block.Block.UPDATE_CLIENTS)
            if (level.getBlockState(p.above()).`is`(net.minecraft.world.level.block.Blocks.LILY_PAD)) level.setBlock(p.above(), air, net.minecraft.world.level.block.Block.UPDATE_CLIENTS)
            y--
        }
    }

    /**
     * Leaves with no trunk left (their tree was taken away, or cut by a rebuild): a tree's own leaves would rot away
     * once their trunk is gone, but only when the game notices the change, which it doesn't for the builder's work.
     * So from the lowest leaves of the column, the leaves joined to them are followed; if no log is found among or
     * next to them, they all go. Leaves placed on purpose (persistent ones) are left alone.
     */
    /** Leaves found joined to a tree in this sweep (so a crown spread over many columns is followed only once). */
    private val heldLeaves = HashMap<UUID, HashSet<Long>>()

    private fun orphanLeaves(level: ServerLevel, s: Sanctuary, x: Int, z: Int) {
        val ground = level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, x, z) - 1
        val top = level.getHeight(Heightmap.Types.MOTION_BLOCKING, x, z) - 1
        if (top <= ground) return
        val held = heldLeaves.getOrPut(s.id) { HashSet() }
        val air = net.minecraft.world.level.block.Blocks.AIR.defaultBlockState()
        var clusters = 0
        // every crown in the column (a lone bit of an old tree can hang over another tree's)
        for (y in ground + 1..top) {
            val first = BlockPos(x, y, z)
            if (first.asLong() in held || !level.getBlockState(first).`is`(BlockTags.LEAVES)) continue
            // (persistent leaves too, unless they're part of one of the sanctuary's own pieces: a palm, a treehouse)
            if (HabitatUpgrades.isPiece(s, first)) continue
            if (++clusters > 4) return
            val seen = HashSet<Long>()
            val queue = ArrayDeque<BlockPos>()
            val leaves = ArrayList<BlockPos>()
            seen += first.asLong(); queue += first
            var joined = false
            search@ while (queue.isNotEmpty()) {
                val p = queue.removeFirst()
                leaves += p
                if (leaves.size > 4000) { joined = true; break } // huge: leave it be
                for (d in net.minecraft.core.Direction.entries) {
                    val n = p.relative(d)
                    if (!seen.add(n.asLong())) continue
                    if (!level.hasChunk(n.x shr 4, n.z shr 4)) { joined = true; break@search }
                    val st = level.getBlockState(n)
                    if (st.`is`(BlockTags.LOGS)) { joined = true; break@search } // still has its tree
                    if (st.`is`(BlockTags.LEAVES)) {
                        if (n.asLong() in held || HabitatUpgrades.isPiece(s, n)) { joined = true; break@search }
                        queue += n
                    }
                }
            }
            if (joined) { if (held.size < 2_000_000) for (p in leaves) held += p.asLong(); continue }
            for (p in leaves.sortedByDescending { it.y }) level.setBlock(p, air, net.minecraft.world.level.block.Block.UPDATE_CLIENTS)
            // and the vines that hung from them (from the top down: each one hangs from the one above)
            for (p in leaves.sortedByDescending { it.y }) for (d in net.minecraft.core.Direction.entries) {
                if (d == net.minecraft.core.Direction.UP) continue
                var q = p.relative(d)
                var n = 0
                while (n++ < 32 && level.getBlockState(q).`is`(net.minecraft.world.level.block.Blocks.VINE)) {
                    if (level.getBlockState(q).canSurvive(level, q)) break
                    level.setBlock(q, air, net.minecraft.world.level.block.Block.UPDATE_CLIENTS)
                    q = q.below()
                }
            }
        }
    }

    private fun isHugeMushroom(st: net.minecraft.world.level.block.state.BlockState) =
        st.`is`(net.minecraft.world.level.block.Blocks.MUSHROOM_STEM) || st.`is`(net.minecraft.world.level.block.Blocks.RED_MUSHROOM_BLOCK) ||
            st.`is`(net.minecraft.world.level.block.Blocks.BROWN_MUSHROOM_BLOCK)

    /** A giant mushroom (stem and cap) that nothing holds up from below (leaves don't count), or null. */
    private fun unheldMushroom(level: ServerLevel, start: BlockPos): List<BlockPos>? {
        val seen = HashSet<Long>()
        val queue = ArrayDeque<BlockPos>()
        val out = ArrayList<BlockPos>()
        seen += start.asLong(); queue += start
        while (queue.isNotEmpty()) {
            val p = queue.removeFirst()
            if (!level.hasChunk(p.x shr 4, p.z shr 4)) return null
            out += p
            if (out.size > 800) return null
            val below = level.getBlockState(p.below())
            if (!below.isAir && !isHugeMushroom(below) && !below.`is`(net.minecraft.world.level.block.Blocks.SHROOMLIGHT) && !below.`is`(BlockTags.LEAVES) && below.fluidState.isEmpty && !BiomeDresser.isClutter(below)) return null
            // (a red mushroom's cap hangs from its top at the edges: corners join too)
            for (ox in -1..1) for (oy in -1..1) for (oz in -1..1) {
                if (ox == 0 && oy == 0 && oz == 0) continue
                val n = p.offset(ox, oy, oz)
                if (seen.add(n.asLong()) && level.getBlockState(n).let { isHugeMushroom(it) || it.`is`(net.minecraft.world.level.block.Blocks.SHROOMLIGHT) }) queue += n
            }
        }
        return out
    }

    /** The lump of blocks joined to [start], or null if it's bigger than [max], holds items, or rests on anything. */
    private fun lumpAround(level: ServerLevel, start: BlockPos, max: Int, known: HashSet<Long>): List<BlockPos>? {
        val seen = HashSet<Long>()
        val queue = ArrayDeque<BlockPos>()
        val out = ArrayList<BlockPos>()
        fun joined(): List<BlockPos>? {
            // it's held up by something: remember all of it so the next columns don't trace it again
            if (known.size < 2_000_000) for (q in out) known += q.asLong()
            return null
        }
        seen += start.asLong(); queue += start
        while (queue.isNotEmpty()) {
            val p = queue.removeFirst()
            if (!level.hasChunk(p.x shr 4, p.z shr 4)) return null
            if (p.asLong() in known) return joined()
            if (ValleyBlocks.isMods(level.getBlockState(p))) return joined()
            out += p
            if (out.size > max) return joined()
            for (d in net.minecraft.core.Direction.entries) {
                val n = p.relative(d)
                if (n.asLong() in seen) continue
                val ns = level.getBlockState(n)
                if (ns.isAir) continue
                // resting in water (a lily pad, a boat dock) isn't floating
                if (!ns.fluidState.isEmpty) return joined()
                seen += n.asLong(); queue += n
            }
            // a tree's trunk can bend (an azalea's, an acacia's): its logs may only touch at a corner, and the top of
            // it isn't a floating lump on its own
            if (level.getBlockState(p).let { it.`is`(BlockTags.LOGS) || isHugeMushroom(it) }) for (ox in -1..1) for (oy in -1..1) for (oz in -1..1) {
                if (kotlin.math.abs(ox) + kotlin.math.abs(oy) + kotlin.math.abs(oz) < 2) continue
                val n = p.offset(ox, oy, oz)
                if (n.asLong() in seen) continue
                if (!level.getBlockState(n).let { it.`is`(BlockTags.LOGS) || isHugeMushroom(it) }) continue
                seen += n.asLong(); queue += n
            }
        }
        return out
    }

    /** A lone column with soil in it, standing at least 2 above (nearly) all its neighbours. */
    private fun thinLeftover(level: ServerLevel, x: Int, z: Int, top: Int, target: Int): Boolean {
        var soil = false
        for (y in target + 1..top) {
            val st = level.getBlockState(BlockPos(x, y, z))
            if (!st.fluidState.isEmpty) return false
            if (st.`is`(BlockTags.DIRT) || st.`is`(BlockTags.SAND) || st.`is`(net.minecraft.world.level.block.Blocks.SNOW_BLOCK) ||
                st.`is`(net.minecraft.world.level.block.Blocks.GRAVEL) || st.`is`(net.minecraft.world.level.block.Blocks.CLAY)) soil = true
            else if (!BiomeDresser.isNatural(st)) return false // something built on it: leave it
        }
        if (!soil) return false
        var lower = 0
        for ((ox, oz) in listOf(1 to 0, -1 to 0, 0 to 1, 0 to -1)) {
            if (!level.hasChunk((x + ox) shr 4, (z + oz) shr 4)) return false
            // solid ground (a lake's water isn't ground: a pillar standing in a lake counts)
            if (level.getHeight(Heightmap.Types.OCEAN_FLOOR, x + ox, z + oz) - 1 <= top - 2) lower++
        }
        return lower >= 3
    }

    /** Solid natural ground standing more than 10 blocks above where the terrain should be (not a floating island). */
    private val EIGHT = listOf(3 to 0, -3 to 0, 0 to 3, 0 to -3, 2 to 2, -2 to 2, 2 to -2, -2 to -2)

    /** Natural ground (solid, no water, nothing built in it) reaching 4 or more blocks over the column's height. */
    private fun staleHigh(level: ServerLevel, s: Sanctuary, x: Int, z: Int, ring: List<String>, top: Int, target: Int): Boolean {
        if (top < target + 4) return false
        // (the highest natural block: plants and snow on it don't count)
        var g = top
        while (g >= target + 4) {
            val st = level.getBlockState(BlockPos(x, g, z))
            if (BiomeDresser.isNatural(st) && st.fluidState.isEmpty) break
            if (!st.canBeReplaced() && !st.`is`(net.minecraft.world.level.block.Blocks.SNOW)) return false
            g--
        }
        if (g < target + 4) return false
        for (y in target + 1..g) {
            val st = level.getBlockState(BlockPos(x, y, z))
            if (!BiomeDresser.isNatural(st) || !st.fluidState.isEmpty) return false
        }
        @Suppress("UNUSED_VARIABLE") val r = ring
        @Suppress("UNUSED_VARIABLE") val q = s
        return true
    }

    /**
     * A lone pillar: natural ground 3 or more over its height, with at least three of its four sides 2 lower than it
     * (as the leftover check sees it). Plants on it don't count; anything built doesn't count as ground.
     */
    private fun lonePillar(level: ServerLevel, s: Sanctuary, x: Int, z: Int, top: Int, target: Int): Boolean {
        if (top < target + 3) return false
        var g = top
        while (g >= target + 3) {
            val st = level.getBlockState(BlockPos(x, g, z))
            if (BiomeDresser.isNatural(st) && st.fluidState.isEmpty) break
            if (!st.canBeReplaced() && !st.`is`(net.minecraft.world.level.block.Blocks.SNOW)) return false
            g--
        }
        if (g < target + 3) return false
        val blocks = ArrayList<net.minecraft.world.level.block.Block>()
        for (y in target + 1..g) {
            val st = level.getBlockState(BlockPos(x, y, z))
            if (!BiomeDresser.isNatural(st) || !st.fluidState.isEmpty) return false
            blocks += st.block
        }
        // (a habitat's own rock standing on the ground, a boulder or a spire, is meant to be there: as the leftover
        // check sees it, so nothing it lets be is taken down)
        if (blocks.all { it in com.rickygamer28.sanctuary.SelfTest.DECOR_ROCK } && (blocks.any { it !in com.rickygamer28.sanctuary.SelfTest.PLAIN_ROCK } || blocks.size <= 3)) return false
        var lower = 0
        for (d in net.minecraft.core.Direction.Plane.HORIZONTAL) {
            val nx = x + d.stepX; val nz = z + d.stepZ
            if (!level.hasChunk(nx shr 4, nz shr 4)) return false
            if (level.getHeight(Heightmap.Types.OCEAN_FLOOR, nx, nz) - 1 <= g - 2) lower++
        }
        @Suppress("UNUSED_VARIABLE") val q = s
        return lower >= 3
    }

    private fun tooTall(level: ServerLevel, s: Sanctuary, x: Int, z: Int, ring: List<String>, top: Int, target: Int): Boolean {
        if (top <= target + 10) return false
        if (Landmarks.near(s, x, z)) return false
        for (y in target + 1..top) {
            val st = level.getBlockState(BlockPos(x, y, z))
            // water over a deep lake bed is the lake, not a leftover (cutting it made the water blink: cut, refilled, cut…)
            if (!st.fluidState.isEmpty) return false
            if (!BiomeDresser.isNatural(st)) return false
        }
        @Suppress("UNUSED_VARIABLE") val r = ring
        return true
    }

    /** The pockets the valley was last seen with (to notice when they move). */
    private val builtPockets = HashMap<UUID, List<ZoneLayout.Pocket>>()

    /**
     * The pockets moved (a habitat's new look changed the lie of the land they're placed by): the ground where they
     * were and where they are now is built again (it was left as it was, a pocket's mound or pond with none there).
     */
    private fun pocketsMoved(s: Sanctuary) {
        val list = ZoneLayout.pockets(s)
        val old = builtPockets[s.id]
        if (old === list) return
        builtPockets[s.id] = list
        if (old == null) return
        fun sig(p: ZoneLayout.Pocket) = "${p.x},${p.z},${p.r},${p.zone},${p.host},${p.sub}"
        val was = old.associateBy { sig(it) }
        val now = list.associateBy { sig(it) }
        var n = 0
        for ((k, p) in was) if (k !in now) { s.rebuildZones += "circle:${p.x},${p.z},${p.r + 6}"; n++ }
        for ((k, p) in now) if (k !in was) { s.rebuildZones += "circle:${p.x},${p.z},${p.r + 6}"; n++ }
        if (n > 0) { Trace.rebuild("pockets moved"); s.generationDirty = true }
    }

    fun tick(level: ServerLevel, data: SanctuaryData, s: Sanctuary) {
        // (while the valley is being built, its blocks go to the players a whole chunk at a time: see QuietBuild)
        val quiet = s.state == SanctuaryState.ACTIVE && isGrowing(s) && QuietBuild.enabled()
        if (quiet) QuietBuild.begin(level, s.id)
        try { work(level, data, s) } finally { if (quiet) QuietBuild.end() }
        QuietBuild.tick(level, s.id, isGrowing(s))
    }

    private fun work(level: ServerLevel, data: SanctuaryData, s: Sanctuary) {
        if (s.state != SanctuaryState.ACTIVE) return
        // the region map is laid out once the residents are counted: wait for it
        if (!s.planned) return
        // the valley's plan (every column's height) for the land as it is now: worked out first, a slice a tick
        if (!HeightPlan.ensure(s, buildMillis(level))) return
        val now = level.gameTime
        pocketsMoved(s)
        // while it's being built: bridges go up where the land around a crossing is finished
        if ((s.generationDirty || cursors.containsKey(s.id)) && now % 40L == 25L) com.rickygamer28.sanctuary.Perf.time("bridges.early") { HabitatUpgrades.earlyBridges(level, s) }
        if (now % 10L == 0L) com.rickygamer28.sanctuary.Perf.time("painter") { BiomePainter.tick(level, s) }
        if (now % 40L == 0L) com.rickygamer28.sanctuary.Perf.time("landmarks.maintain") { Landmarks.maintain(level, s) }
        if (!s.generationDirty && !cursors.containsKey(s.id)) {
            // once per server start: sweep the finished valley for leftovers (floating bits, stray water…) and for
            // anything an update changed (a river to dig)
            // (this used to sit below, where a finished valley never got to it)
            if (s.needsCheck) { s.needsCheck = false; scheduleCheck(s.id) }
            // made before the routes went round the cave mouths: the ground around each mouth is built again, once
            if (s.routeStyle < 2 && !com.rickygamer28.sanctuary.SelfTest.riversOff) {
                s.routeStyle = 2
                for (m in BiomeDresser.mouths(s)) {
                    val r = (m[2] + 32).toInt()
                    for (dx in -r..r) for (dz in -r..r) {
                        if (dx * dx + dz * dz > r * r) continue
                        val idx = ColumnOrder.indexOf(m[0].toInt() + dx - s.center.x, m[1].toInt() + dz - s.center.z)
                        if (idx < 0 || !s.dressed.get(idx)) continue
                        if (Landmarks.near(s, m[0].toInt() + dx, m[1].toInt() + dz)) continue
                        s.dressed.clear(idx)
                        s.wipe.set(idx)
                    }
                }
                run { Trace.rebuild("routes round the cave mouths"); s.generationDirty = true }
                return
            }
            // made before every spot had a way out (players can't break blocks here): the volcano's crater (a pit),
            // closed pits in the mountains and the magma chamber's floor (lava pools cutting parts of it off) are
            // built again, once
            if (s.escapeStyle < 2) {
                s.escapeStyle = 2
                val cols = HashSet<Long>()
                fun add(x: Int, z: Int) { cols += (x.toLong() shl 32) or (z.toLong() and 0xFFFFFFFFL) }
                if ("fire" in s.unlocked) {
                    BiomeDresser.peakOf(s, "fire")?.let { peak ->
                        val r = 13
                        for (dx in -r..r) for (dz in -r..r) if (dx * dx + dz * dz <= r * r) add(peak.first.toInt() + dx, peak.second.toInt() + dz)
                    }
                    s.habitats["fire"]?.let { hb ->
                        val reach = (maxOf(hb.radial, hb.along) + 14).toInt()
                        for (x in hb.x - reach..hb.x + reach) for (z in hb.z - reach..hb.z + reach) {
                            val c = Caves.at(s, x, z) ?: continue
                            if (c.zone == "fire" && !c.link && !c.mouth && c.centre > 0.55) add(x, z)
                        }
                    }
                }
                for (k in Escapes.raised(s, ZoneLayout.ring())) cols += k
                var n = 0
                for (k in cols) {
                    val x = (k shr 32).toInt()
                    val z = k.toInt()
                    val idx = ColumnOrder.indexOf(x - s.center.x, z - s.center.z)
                    if (idx < 0 || !s.dressed.get(idx)) continue
                    if (Landmarks.near(s, x, z)) continue
                    s.dressed.clear(idx)
                    s.wipe.set(idx)
                    n++
                }
                if (n > 0) { run { Trace.rebuild("a way out of everywhere"); s.generationDirty = true }; return }
            }
            // made before the rivers ran through more habitats: the old courses and the new are built again, once
            if (s.riverStyle < 7 && !com.rickygamer28.sanctuary.SelfTest.riversOff && !com.rickygamer28.sanctuary.SelfTest.holdRivers) {
                val old = if (Rivers.enabled(s)) Rivers.allColumns(s) else emptySet()
                s.riverStyle = 7
                val now2 = if (Rivers.enabled(s)) Rivers.allColumns(s) else emptySet()
                var n = 0
                for (k in old + now2) {
                    val idx = ColumnOrder.indexOf((k shr 32).toInt() - s.center.x, k.toInt() - s.center.z)
                    if (idx < 0 || !s.dressed.get(idx)) continue
                    // (a landmark or town building there stays as it is: built again, its walls would be cut down
                    // as if they were ground)
                    if (Landmarks.near(s, (k shr 32).toInt(), k.toInt())) continue
                    s.dressed.clear(idx)
                    s.wipe.set(idx)
                    n++
                }
                if (n > 0) run { Trace.rebuild("rivers planned again"); s.generationDirty = true }
                return
            }
            // the Valley Heart's additions don't wait for the leftover check (it can take a while on a big valley)
            if (now % 40L == 30L) com.rickygamer28.sanctuary.Perf.time("routeDecor") { RouteDecor.tick(level, s) }
            if (now % 40L == 10L) com.rickygamer28.sanctuary.Perf.time("townBuildings") { TownBuildings.tick(level, s) }
            // the valley is built: check for leftovers, then put up the landmarks of awake biomes
            if (com.rickygamer28.sanctuary.Perf.time("repair") { repair(level, s) }) return
            mark(s, "checked")
            // what the Valley Heart adds to the habitats: once the valley is built and checked
            // (four times as often while some are still to go up)
            if (now % 40L == 35L || now % 10L == 5L && HabitatUpgrades.busy(s)) com.rickygamer28.sanctuary.Perf.time("habitatUpgrades") { HabitatUpgrades.tick(level, s) }
            repairAgainAt[s.id]?.let { at ->
                if (now >= at && level.players().isNotEmpty()) { repairAgainAt.remove(s.id); scheduleCheck(s.id, full = checkFull[s.id] != false) }
            }
            if (now % 40L == 0L) com.rickygamer28.sanctuary.Perf.time("landmarks") { Landmarks.tick(level, s) }
            if (now % 40L == 20L) com.rickygamer28.sanctuary.Perf.time("dens.upgrade") { Dens.upgrade(level, s) }
            val retry = retryAt[s.id] ?: return
            if (now < retry) return
            retryAt.remove(s.id)
            run { Trace.rebuild("retry after missed columns"); s.generationDirty = true }
        }
        if (s.generationDirty) {
            s.generationDirty = false
            // habitats to be built again: the Valley Heart's pieces in them come down first, while their ground is there
            if (s.rebuildZones.isNotEmpty()) HabitatUpgrades.takeDownIn(level, s, s.rebuildZones.filter { !it.startsWith("circle:") && !it.startsWith("pocket:") }.toSet())
            // after every building pass: check for leftovers, loose plants, and add dens to new ground (where it
            // worked; the whole valley after a server start, a Reshape or a new layout)
            val full = s.needsCheck
            s.needsCheck = false
            scheduleCheck(s.id, full)
            cursors[s.id] = 0
            clearCursors[s.id] = 0
            natureCursors[s.id] = 0
            extrasCursors[s.id] = 0
            deferred.remove(s.id)
            passStart[s.id] = System.currentTimeMillis()
            passBegins(s)
            passWork[s.id] = 0.0
            missedUnloaded[s.id] = false
            if (s.unlockedChanged) { s.unlockedChanged = false; recheckMeadow += s.id }
        }
        val recheck = s.id in recheckMeadow
        val ring = ZoneLayout.ring()
        val total = total(s)
        val radius = s.size.radius
        var i = cursors[s.id] ?: 0
        var budget = SanctuaryConfig.generationSpeed.get()
        val started = System.nanoTime()
        val deadline = started + buildMillis(level) * 1_000_000L
        var scanned = 0
        prefetch(level, s, i, total, now)
        // (and ahead of the waves after the land, and of the clearing: they used to load each chunk only when they
        // got to it, and stopped for the tick each time, so the server sat idle most of the time while they waited)
        clearCursors[s.id]?.takeIf { it < total }?.let { prefetch(level, s, it, total, now, 4000) }
        natureCursors[s.id]?.takeIf { it < total && i >= total }?.let { prefetch(level, s, it, total, now) }
        extrasCursors[s.id]?.takeIf { it < total && (natureCursors[s.id] ?: 0) >= total }?.let { prefetch(level, s, it, total, now) }
        val queue = deferred.getOrPut(s.id) { ArrayDeque() }
        /** Builds one column (its chunks are loaded). */
        fun build(idx: Int) {
            val ox = ColumnOrder.dx[idx]
            val oz = ColumnOrder.dz[idx]
            val x = s.center.x + ox
            val z = s.center.z + oz
            val dist = sqrt((ox * ox + oz * oz).toDouble())
            val inside = dist <= radius
            val hit = if (inside) ZoneLayout.locate(s, x, z, ring) else null
            if (inside && hit == null) return
            val asleep = inside && hit!!.zone !in s.unlocked && dist <= radius - 1.6
            // a den on this ground or next to it comes down first (it would be left broken by the new land)
            Dens.clearAround(s, x, z)
            // after a Reshape (or Repair here): the column is wiped clean first
            if (s.wipe.get(idx)) { BiomeDresser.wipeColumn(level, s, x, z); s.wipe.clear(idx) }
            val ok = try {
                when {
                    !inside -> BiomeDresser.withPhase(BiomeDresser.Phase.ALL) { BiomeDresser.dressRim(level, s, x, z, dist, ring) }
                    asleep -> BiomeDresser.withPhase(BiomeDresser.Phase.ALL) { BiomeDresser.dressMeadow(level, s, x, z, hit!!, ring) }
                    else -> BiomeDresser.withPhase(BiomeDresser.Phase.LAND) { BiomeDresser.dress(level, s, x, z, hit!!, ring) }
                }
            } catch (e: Exception) {
                CobblemonSanctuary.LOGGER.warn("Couldn't build column $x,$z", e)
                true
            }
            touched(s, idx)
            if (ok) {
                s.dressed.set(idx)
                if (asleep) s.meadow.set(idx) else s.meadow.clear(idx)
                // the land is new here: its trees and plants (and resident spots) come in the next waves
                // (the rim and sleeping meadows were done in one go)
                if (!inside || asleep) { s.decorated.set(idx); s.furnished.set(idx) } else { s.decorated.clear(idx); s.furnished.clear(idx) }
                BiomePainter.mark(s, x, z)
            } else run { Trace.rebuild("column failed", x, z); missedUnloaded[s.id] = true }
            budget--
        }
        var clearDone = true
        BiomeDresser.beginHeights(s)
        try {
        // trees waiting for the ground around them to be finished
        if (now % 5L == 0L) BiomeDresser.plantPending(level, s, all = false)
        // first the columns set aside earlier whose chunks have loaded since
        var left = queue.size
        while (left-- > 0 && budget > 0 && System.nanoTime() < deadline) {
            val (idx, since) = queue.removeFirst()
            val x = s.center.x + ColumnOrder.dx[idx]
            val z = s.center.z + ColumnOrder.dz[idx]
            when (chunksReady(level, s, x, z, now)) {
                true -> build(idx)
                null -> run { Trace.rebuild("deferred chunk missing"); missedUnloaded[s.id] = true }
                false -> when {
                    now - since < 200 -> queue.addLast(idx to since)          // still loading
                    level.hasChunk(x shr 4, z shr 4) -> build(idx)              // waited 10 s: build with what's there
                    else -> run { Trace.rebuild("deferred gave up"); missedUnloaded[s.id] = true }                         // couldn't load it: next time
                }
            }
        }
        // ---- wave 1: clearing. Every column marked to be built again (after a Reshape, Repair here, a den taken
        // down…) is wiped of everything that isn't terrain (trees, mushrooms, plants, water, lava, dens, lamps,
        // rocks, leftovers): the land wave only builds where the clearing all around it is done
        var w = clearCursors[s.id] ?: total
        run {
            var n = 0
            while (w < total) {
                if ((++n and 15) == 0 && System.nanoTime() > deadline) break
                if (!s.wipe.get(w)) { val nx = s.wipe.nextSetBit(w); w = if (nx < 0 || nx > total) total else nx; continue }
                val x = s.center.x + ColumnOrder.dx[w]
                val z = s.center.z + ColumnOrder.dz[w]
                when (chunksReady(level, s, x, z, now)) {
                    false -> { waits.getOrPut(s.id) { IntArray(4) }[0]++; break }
                    null -> { w++; continue }
                    true -> {}
                }
                BiomeDresser.wipeColumn(level, s, x, z)
                s.wipe.clear(w)
                touched(s, w)
                w++
            }
        }
        clearCursors[s.id] = w
        clearDone = w >= total
        // ---- wave 2: the land, once the clearing has gone over the whole valley (each wave covers the whole
        // valley before the next one starts: clear, then land, then nature, then the residents' spots)
        while (clearDone && budget > 0 && i < total) {
            scanned++
            if ((scanned and 31) == 0 && System.nanoTime() > deadline) break
            val idx = i++
            val meadowDone = s.meadow.get(idx)
            val redo = s.rebuildZones.isNotEmpty()
            if (s.dressed.get(idx) && !(meadowDone && recheck) && !redo) continue
            val ox = ColumnOrder.dx[idx]
            val oz = ColumnOrder.dz[idx]
            val x = s.center.x + ox
            val z = s.center.z + oz
            val dist = sqrt((ox * ox + oz * oz).toDouble())
            val inside = dist <= radius
            val hit = if (inside) ZoneLayout.locate(s, x, z, ring) else null
            if (redo && s.dressed.get(idx) && !(meadowDone && recheck)) {
                // only the biomes being rebuilt (and the strip next to them, whose shape blends with them)
                val pocket = if (hit != null) ZoneLayout.pocketAt(s, x, z)?.first else null
                val touched = hit != null && (hit.zone in s.rebuildZones || (hit.neighbour in s.rebuildZones && hit.edgeDistance < 26) ||
                    (pocket != null && (pocket.zone in s.rebuildZones || pocket.host in s.rebuildZones || "pocket:${pocket.x},${pocket.z}" in s.rebuildZones)) ||
                    inRebuildCircle(s, x, z))
                if (!touched || meadowDone) continue
                // (a landmark or town building standing there stays: one that must go is taken down on its own, and
                // its ground built again then; wiped here, it would be left half there)
                if (Landmarks.near(s, x, z)) continue
                val done = redone.getOrPut(s.id) { java.util.BitSet() }
                if (done.get(idx)) continue // rebuilt already in this rebuild
                done.set(idx)
                s.dressed.clear(idx)
                s.wipe.set(idx)
            }
            if (inside && hit == null) continue
            // a biome that hasn't woken up is a plain meadow until a Pokémon of its type moves in (the wall is always built)
            val asleep = inside && hit!!.zone !in s.unlocked && dist <= radius - 1.6
            if (meadowDone && s.dressed.get(idx)) {
                if (asleep) continue // still asleep: stays a meadow
                s.dressed.clear(idx); s.meadow.clear(idx) // it woke up: build the real biome here
            }
            when (chunksReady(level, s, x, z, now)) {
                // not loaded yet: set it aside and carry on with the next ones (only stop when too many are waiting)
                false -> { waits.getOrPut(s.id) { IntArray(4) }[1]++; if (queue.size < 4096) { queue.addLast(idx to now); continue } else { i = idx; break } }
                null -> { run { Trace.rebuild("chunk not loadable"); missedUnloaded[s.id] = true }; continue }        // couldn't load it: later
                true -> build(idx)
            }
        }
        // ---- the waves that follow the land: nature, then the residents' spots
        val landDone = i >= total && queue.isEmpty()
        if (clearDone) mark(s, "cleared")
        if (landDone) mark(s, "land")
        // the habitats being rebuilt are done (every column touched once): a pass that starts over won't redo them
        if (landDone && s.rebuildZones.isNotEmpty()) { s.rebuildZones.clear(); redone.remove(s.id) }
        val waiting = queue.mapTo(HashSet()) { it.first }
        /** The land of column [idx] is final (built, or passed and nothing left to do there). */
        fun landFinal(idx: Int) = landDone || s.dressed.get(idx) || (idx < i && idx !in waiting)
        /** All columns within [r] of [idx] pass [ok]. */
        fun around(idx: Int, r: Int, ok: (Int) -> Boolean): Boolean {
            val ox = ColumnOrder.dx[idx]
            val oz = ColumnOrder.dz[idx]
            for (dx in -r..r) for (dz in -r..r) {
                val n = ColumnOrder.indexOf(ox + dx, oz + dz)
                if (n < 0 || n >= total) continue
                if (!ok(n)) return false
            }
            return true
        }
        /** Runs one wave over the next columns it may work on. Returns its new cursor. */
        fun wave(start: Int, wavePhase: BiomeDresser.Phase, done: java.util.BitSet, before: (Int) -> Boolean, beforeAll: Boolean, gap: Int): Int {
            var c = start
            var n = 0
            while (c < total) {
                if ((++n and 15) == 0 && System.nanoTime() > deadline) break
                if (done.get(c)) { c++; continue }
                // wait until everything around has had the wave before
                if (!beforeAll && !around(c, gap, before)) break
                val ox = ColumnOrder.dx[c]
                val oz = ColumnOrder.dz[c]
                val x = s.center.x + ox
                val z = s.center.z + oz
                val dist = sqrt((ox * ox + oz * oz).toDouble())
                val hit = if (dist <= radius) ZoneLayout.locate(s, x, z, ring) else null
                // nothing to add on the rim, in sleeping meadows, outside the map, or where the land isn't built
                if (hit == null || s.meadow.get(c) || !s.dressed.get(c)) { done.set(c); c++; continue }
                when (chunksReady(level, s, x, z, now)) {
                    false -> { waits.getOrPut(s.id) { IntArray(4) }[if (wavePhase == BiomeDresser.Phase.NATURE) 2 else 3]++; break }
                    null -> { done.set(c); c++; continue }
                    true -> {}
                }
                try {
                    BiomeDresser.withPhase(wavePhase) { BiomeDresser.dress(level, s, x, z, hit, ring) }
                } catch (e: Exception) {
                    CobblemonSanctuary.LOGGER.warn("Couldn't decorate column $x,$z", e)
                }
                touched(s, c)
                done.set(c)
                c++
            }
            return c
        }
        // ---- wave 3: nature, once the land is done everywhere; wave 4: the residents' spots, once nature is
        val j = if (landDone) wave(natureCursors[s.id] ?: 0, BiomeDresser.Phase.NATURE, s.decorated, ::landFinal, true, 9) else (natureCursors[s.id] ?: 0)
        natureCursors[s.id] = j
        val natureDone = landDone && j >= total
        val k = if (natureDone) wave(extrasCursors[s.id] ?: 0, BiomeDresser.Phase.EXTRAS, s.furnished, { idx -> s.decorated.get(idx) || idx < j }, true, 7) else (extrasCursors[s.id] ?: 0)
        extrasCursors[s.id] = k
        if (natureDone) mark(s, "nature")
        if (natureDone && k >= total) mark(s, "extras")
        } finally {
            BiomeDresser.endHeights()
            usedMillis = usedMillis * 0.8 + (System.nanoTime() - started) / 1_000_000.0 * 0.2
            passWork[s.id]?.let { passWork[s.id] = it + (System.nanoTime() - started) / 1_000_000.0 }
        }
        if (now % 20L == 0L) trackPace(s)
        if (i >= total && queue.isEmpty() && clearDone && (natureCursors[s.id] ?: 0) >= total && (extrasCursors[s.id] ?: 0) >= total) {
            clearCursors.remove(s.id)
            natureCursors.remove(s.id)
            extrasCursors.remove(s.id)
            BiomeDresser.beginHeights(s)
            try { BiomeDresser.plantPending(level, s, all = true) } finally { BiomeDresser.endHeights() }
            pace.remove(s.id)
            passStart.remove(s.id)?.let { t0 ->
                val secs = (System.currentTimeMillis() - t0) / 1000.0
                val work = (passWork.remove(s.id) ?: 0.0) / 1000.0
                // (only passes that built something: a quick check over a finished valley says nothing)
                if (work >= 1.0) CobblemonSanctuary.LOGGER.info("Sanctuary: building pass finished in {} s ({} columns, {} s of building time)",
                    String.format("%.1f", secs), total, String.format("%.1f", work))
            }
            cursors.remove(s.id)
            deferred.remove(s.id)
            requested.remove(s.id)
            BiomeDresser.endPass(s)
            s.rebuildZones.clear()
            recheckMeadow -= s.id
            if (missedUnloaded[s.id] == true) retryAt[s.id] = now + 600
            else if (s.oldWallRadius > 0) s.oldWallRadius = 0
        } else {
            cursors[s.id] = i
        }
        data.setDirty()
    }
}
