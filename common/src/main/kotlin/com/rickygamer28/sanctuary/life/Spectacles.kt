package com.rickygamer28.sanctuary.life

import com.rickygamer28.sanctuary.CobblemonSanctuary
import com.rickygamer28.sanctuary.SanctuaryDimension
import com.rickygamer28.sanctuary.Sanctuaries
import com.rickygamer28.sanctuary.data.Sanctuary
import com.rickygamer28.sanctuary.registry.ModContent
import com.rickygamer28.sanctuary.world.BiomeDresser
import com.rickygamer28.sanctuary.world.Landmarks
import com.rickygamer28.sanctuary.world.TypeLogic
import com.rickygamer28.sanctuary.world.ZoneLayout
import net.minecraft.ChatFormatting
import net.minecraft.core.BlockPos
import net.minecraft.core.particles.ParticleOptions
import net.minecraft.core.particles.ParticleTypes
import net.minecraft.core.registries.BuiltInRegistries
import net.minecraft.nbt.CompoundTag
import net.minecraft.nbt.FloatTag
import net.minecraft.nbt.ListTag
import net.minecraft.nbt.NbtUtils
import net.minecraft.network.chat.Component
import net.minecraft.resources.ResourceLocation
import net.minecraft.server.MinecraftServer
import net.minecraft.server.level.ServerLevel
import net.minecraft.server.level.ServerPlayer
import net.minecraft.sounds.SoundEvents
import net.minecraft.sounds.SoundSource
import net.minecraft.world.entity.Display
import net.minecraft.world.entity.EntityType
import net.minecraft.world.entity.item.ItemEntity
import net.minecraft.world.item.ItemStack
import net.minecraft.world.item.Items
import net.minecraft.world.level.block.Block
import net.minecraft.world.level.block.Blocks
import net.minecraft.world.level.block.state.BlockState
import net.minecraft.world.level.levelgen.Heightmap
import net.minecraft.world.level.levelgen.structure.BoundingBox
import net.minecraft.world.phys.Vec3
import java.util.UUID
import kotlin.math.IEEErem
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * The valley's big events, made for real:
 *  - the volcano erupts: its crater fills with lava that spills over and runs down its sides in several flows,
 *    glowing lava bombs are thrown far out and land as magma, which cools to basalt; an ash plume with lightning
 *    rises over it;
 *  - a meteor comes down: a burning rock streaks across the sky and leaves a smoking crater with a meteorite in it
 *    to mine;
 *  - the aurora hangs tall folded curtains of light over the whole snowy habitat;
 *  - in a meteor shower, streaks of light cross the sky, and now and then one comes down.
 * The blocks are changed here; the light, fire, smoke and ash are drawn by the client (client.SkyFx), told what's
 * going on by [fx].
 * Every block changed is put back later (see [Sanctuary.tempBlocks]), nothing touches the town, the routes, the
 * landmarks or anything players placed, and the flying things are display entities that never outlive the event.
 */
object Spectacles {
    /** Tag on every entity made here: one loaded again without its event (after a restart) is turned away. */
    const val TAG = "sanctuary_fx"
    private val ours = HashSet<UUID>()
    fun isOurs(id: UUID) = id in ours

    internal const val DAY = 24000L
    /** setBlock flags: tell clients, don't update or reshape the neighbours (nothing starts flowing or falling). */
    internal const val QUIET = Block.UPDATE_CLIENTS or Block.UPDATE_KNOWN_SHAPE

    // ------------------------------------------------------------------ telling clients what to draw

    /** Players who'd see something at [at] (in the sanctuary's dimension, within [range]). */
    internal fun viewers(level: ServerLevel, at: Vec3, range: Double): List<ServerPlayer> =
        level.players().filter { it.distanceToSqr(at.x, it.y, at.z) < range * range }

    internal fun fx(players: List<ServerPlayer>, tag: CompoundTag) {
        if (players.isEmpty()) return
        val payload = com.rickygamer28.sanctuary.net.FxPayload(tag)
        for (p in players) runCatching { com.rickygamer28.sanctuary.Platform.current.sendToPlayer(p, payload) }
    }

    internal fun tag(kind: String, f: CompoundTag.() -> Unit) = CompoundTag().apply { putString("k", kind); f() }

    /** Who has been told about each long event (an aurora, an eruption, a shower), so those who arrive later are too. */
    internal val told = HashMap<String, MutableSet<UUID>>()

    internal fun tellLate(level: ServerLevel, key: String, at: Vec3, range: Double, msg: () -> CompoundTag) {
        val seen = told.getOrPut(key) { HashSet() }
        val fresh = viewers(level, at, range).filter { it.uuid !in seen }
        if (fresh.isEmpty()) return
        fx(fresh, msg())
        fresh.forEach { seen += it.uuid }
    }

    // ------------------------------------------------------------------ the tick

    fun tick(server: MinecraftServer) {
        val level = SanctuaryDimension.level(server) ?: return
        tickAt(level, level.gameTime)
    }

    /** The self-test runs the events ahead of the clock: the time it's at (null: the game's own). */
    var testNow: Long? = null
    internal fun time(level: ServerLevel) = testNow ?: level.gameTime

    /** One tick of everything going on, as at game time [now] (the self-test runs it ahead of the clock). */
    fun tickAt(level: ServerLevel, now: Long) {
        runCatching { flyers(level, now) }.onFailure { CobblemonSanctuary.LOGGER.warn("Sanctuary: flying effects failed", it) }
        runCatching { eruptions(level, now) }.onFailure { CobblemonSanctuary.LOGGER.warn("Sanctuary: eruption failed", it); eruptions.clear() }
        runCatching { auroras(level, now) }.onFailure { CobblemonSanctuary.LOGGER.warn("Sanctuary: aurora failed", it); auroras.clear() }
        runCatching { showers(level, now) }.onFailure { CobblemonSanctuary.LOGGER.warn("Sanctuary: meteor shower failed", it); showers.clear() }
        runCatching { smokers(level, now) }
        runCatching { HabitatShows.tick(level, now) }.onFailure { CobblemonSanctuary.LOGGER.warn("Sanctuary: habitat events failed", it) }
        runCatching { MoreShows.tick(level, now) }.onFailure { CobblemonSanctuary.LOGGER.warn("Sanctuary: habitat events failed", it) }
        runCatching { cooling(level, now) }
        if (now % 5L == 0L) runCatching { restore(level, now) }.onFailure { CobblemonSanctuary.LOGGER.warn("Sanctuary: putting blocks back failed", it) }
    }

    // ------------------------------------------------------------------ blocks changed for a while

    /** Sets a block for a while, remembering what was there first (the first time only). */
    internal fun setTemp(level: ServerLevel, s: Sanctuary, pos: BlockPos, state: BlockState, until: Long) {
        val key = pos.asLong()
        val had = s.tempBlocks[key]
        if (had == null) s.tempBlocks[key] = Sanctuary.TempBlock(level.getBlockState(pos), until)
        else had.until = max(had.until, until)
        level.setBlock(pos, state, QUIET)
        // lava stays where it's put: nothing flows from it
        if (!state.fluidState.isEmpty) level.fluidTicks.clearArea(BoundingBox(pos))
        Sanctuaries.data(level).setDirty()
    }

    /** A later change to a block this already changed (lava cooling to magma, magma to basalt). */
    internal class Cool(val s: UUID, val pos: Long, val at: Long, val to: BlockState, val from: Block?)
    internal val cools = ArrayList<Cool>()

    private fun cooling(level: ServerLevel, now: Long) {
        if (cools.isEmpty()) return
        val due = cools.filter { it.at <= now }
        if (due.isEmpty()) return
        cools.removeAll(due.toSet())
        val data = Sanctuaries.data(level)
        for (c in due) {
            val s = data.sanctuaries[c.s] ?: continue
            if (c.pos !in s.tempBlocks) continue
            val pos = BlockPos.of(c.pos)
            if (!level.isLoaded(pos)) continue
            if (c.from != null && !level.getBlockState(pos).`is`(c.from)) continue
            level.setBlock(pos, c.to, QUIET)
            if (c.to.fluidState.isEmpty && level.random.nextInt(3) == 0) particles(level, pos.center, ParticleTypes.LARGE_SMOKE, 2, 0.3, 0.3, 0.3, 0.02)
        }
    }

    /** Blocks whose time is up go back to what they were, a few at a time, so it heals over a little while. */
    private fun restore(level: ServerLevel, now: Long) {
        val data = Sanctuaries.data(level)
        for (s in data.sanctuaries.values) {
            if (s.tempBlocks.isEmpty()) continue
            var budget = 24
            val it = s.tempBlocks.entries.iterator()
            var changed = false
            while (it.hasNext() && budget > 0) {
                val (key, t) = it.next()
                if (t.until > now) continue
                val pos = BlockPos.of(key)
                if (!level.isLoaded(pos)) continue
                level.setBlock(pos, t.original, QUIET)
                it.remove()
                s.meteorites.remove(key)
                s.finds.remove(key)
                changed = true
                budget--
            }
            if (changed) data.setDirty()
        }
    }

    // ------------------------------------------------------------------ display entities

    private fun floats(vararg f: Float) = ListTag().apply { f.forEach { add(FloatTag.valueOf(it)) } }
    private fun transform(sx: Float, sy: Float, sz: Float, tx: Float, ty: Float, tz: Float) = CompoundTag().apply {
        put("translation", floats(tx, ty, tz))
        put("left_rotation", floats(0f, 0f, 0f, 1f))
        put("scale", floats(sx, sy, sz))
        put("right_rotation", floats(0f, 0f, 0f, 1f))
    }
    private fun bright() = CompoundTag().apply { putInt("sky", 15); putInt("block", 15) }

    /** A glowing block that can fly about (a lava bomb, a meteor), centred on its position. */
    private fun blockDisplay(level: ServerLevel, at: Vec3, state: BlockState, scale: Float, lerp: Int = 2): Display.BlockDisplay? {
        val e = EntityType.BLOCK_DISPLAY.create(level) ?: return null
        val tag = CompoundTag()
        tag.put("block_state", NbtUtils.writeBlockState(state))
        tag.put("transformation", transform(scale, scale, scale, -scale / 2, -scale / 2, -scale / 2))
        tag.put("brightness", bright())
        tag.putInt("teleport_duration", lerp)
        tag.putFloat("view_range", 6f)
        e.load(tag)
        return spawn(level, e, at)
    }

    private fun <T : Display> spawn(level: ServerLevel, e: T, at: Vec3): T? {
        e.moveTo(at.x, at.y, at.z, 0f, 0f)
        e.addTag(TAG)
        ours += e.uuid
        if (!level.addFreshEntity(e)) { ours -= e.uuid; return null }
        return e
    }

    private fun remove(e: Display?) {
        if (e == null) return
        ours -= e.uuid
        e.discard()
    }

    /** Things in flight: they move a step a tick, leave a trail, and do something when they land (or run out of time). */
    private class Flyer(
        val s: UUID,
        /** What's seen of it, when the server shows it (null: the clients draw it, in step with its fire). */
        val e: Display.BlockDisplay?,
        var pos: Vec3,
        var vel: Vec3,
        val gravity: Double,
        val life: Int,
        val collide: Boolean,
        val trail: (ServerLevel, Vec3) -> Unit,
        val land: ((ServerLevel, Vec3) -> Unit)?,
    ) { var age = 0 }
    private val flying = ArrayList<Flyer>()

    private fun flyers(level: ServerLevel, now: Long) {
        if (flying.isEmpty()) return
        val done = ArrayList<Flyer>()
        for (f in flying) {
            f.age++
            // (a meteor that flew through ground nobody has loaded still comes down: only its rock isn't seen there)
            // (one the server shows whose rock was taken away: over. One the clients draw has no rock here: it flies on)
            val gone = f.e != null && f.e.isRemoved
            if (gone && f.collide) { done += f; continue }
            val next = f.pos.add(f.vel)
            var hit: Vec3? = null
            if (f.collide) {
                // a few points along the step, for anything solid (or water/lava) in the way
                for (i in 1..4) {
                    val p = f.pos.lerp(next, i / 4.0)
                    val bp = BlockPos.containing(p)
                    if (!level.isLoaded(bp)) { hit = f.pos; break }
                    val st = level.getBlockState(bp)
                    if (!st.getCollisionShape(level, bp).isEmpty || !st.fluidState.isEmpty) { hit = f.pos.lerp(next, (i - 1) / 4.0); break }
                }
            }
            if (hit != null) { done += f; f.land?.invoke(level, hit); continue }
            f.pos = next
            f.vel = f.vel.add(0.0, -f.gravity, 0.0)
            if (!gone) f.e?.setPos(next.x, next.y, next.z)
            f.trail(level, next)
            if (f.age >= f.life) { done += f; if (!f.collide) f.land?.invoke(level, next) }
        }
        for (f in done) { flying.remove(f); remove(f.e) }
    }

    // ------------------------------------------------------------------ particles and sounds, sent to whoever's near

    internal fun watchers(level: ServerLevel, at: Vec3, range: Double): List<ServerPlayer> =
        level.players().filter { it.distanceToSqr(at) < range * range }

    internal fun particles(level: ServerLevel, at: Vec3, type: ParticleOptions, n: Int, dx: Double, dy: Double, dz: Double, speed: Double, range: Double = 160.0) {
        for (p in watchers(level, at, range)) level.sendParticles(p, type, true, at.x, at.y, at.z, n, dx, dy, dz, speed)
    }

    internal fun tell(players: List<ServerPlayer>, text: String, c: ChatFormatting) =
        players.forEach { it.sendSystemMessage(Component.literal(text).withStyle(c)) }

    // ------------------------------------------------------------------ where things may happen

    /** The top block of a column, and whether an event may change it (natural ground, nothing built, no water). */
    internal fun ground(level: ServerLevel, s: Sanctuary, x: Int, z: Int): BlockPos? {
        if (!level.hasChunk(x shr 4, z shr 4)) return null
        val top = BlockPos(x, level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, x, z) - 1, z)
        val st = level.getBlockState(top)
        if (!st.fluidState.isEmpty || !BiomeDresser.isNatural(st) && st.block !in VOLCANIC) return null
        if (Landmarks.near(s, x, z)) return null
        if (s.tempBlocks.containsKey(top.asLong())) return null
        return top
    }

    /** The volcano's own rock (not all of it counts as natural ground elsewhere). */
    private val VOLCANIC: Set<Block> = setOf(
        Blocks.MAGMA_BLOCK, Blocks.OBSIDIAN, Blocks.BLACKSTONE, Blocks.BASALT, Blocks.SMOOTH_BASALT, Blocks.POLISHED_BASALT,
        Blocks.TUFF, Blocks.CALCITE, Blocks.COARSE_DIRT, Blocks.GRAVEL, Blocks.RED_SAND, Blocks.TERRACOTTA, Blocks.RED_TERRACOTTA,
        Blocks.NETHERRACK, Blocks.SOUL_SOIL, Blocks.DEAD_BUSH,
    )

    /** No prop a player placed (bed, feeder…) or the sanctuary built within [r] blocks. */
    internal fun clearOfProps(s: Sanctuary, x: Int, z: Int, r: Int): Boolean = s.props.keys.none {
        val p = BlockPos.of(it); abs(p.x - x) <= r && abs(p.z - z) <= r
    }

    /** What sits on a top block that can go for a while (grass, a dead bush, snow): it's cleared with the ground. */
    internal fun clearAbove(level: ServerLevel, s: Sanctuary, top: BlockPos, until: Long) {
        val up = top.above()
        val st = level.getBlockState(up)
        if (!st.isAir && st.canBeReplaced() && st.fluidState.isEmpty) setTemp(level, s, up, Blocks.AIR.defaultBlockState(), until)
    }

    internal fun flammableNear(level: ServerLevel, p: BlockPos, r: Int): Boolean {
        for (dx in -r..r) for (dy in -1..2) for (dz in -r..r) if (level.getBlockState(p.offset(dx, dy, dz)).ignitedByLava()) return true
        return false
    }

    // ------------------------------------------------------------------ the volcano

    private class Eruption(
        val s: UUID,
        val px: Double, val pz: Double,
        val crater: List<Pair<Int, Int>>,
        val floor: Int, val lavaTop: Int, val r: Double,
        val flows: List<List<List<BlockPos>>>,
        val start: Long,
    ) {
        var lava = floor
        val flowDone = IntArray(flows.size)
        val key get() = "eruption:$s"
    }
    private val eruptions = HashMap<UUID, Eruption>()
    private const val ERUPTION = 20L * 80

    fun erupting(s: Sanctuary) = s.id in eruptions

    /** The volcano erupts. Returns why not, or null when it does. */
    fun erupt(level: ServerLevel, s: Sanctuary): String? {
        if (s.id in eruptions) return "The volcano is already erupting."
        val hb = s.habitats["fire"] ?: return "This sanctuary has no volcano (the Fire habitat isn't unlocked)."
        val peak = BiomeDresser.peakOf(s, "fire") ?: return "Couldn't find the volcano."
        val (px, pz) = peak
        if (!level.hasChunk(px.toInt() shr 4, pz.toInt() shr 4)) return "The volcano isn't loaded (go closer)."
        val big = min(min(hb.radial, hb.along), 80.0)
        val r = (big * 0.14).coerceIn(5.0, 10.0)
        // the crater's floor, and its rim (the lava rises to just under its lowest point)
        val crater = ArrayList<Pair<Int, Int>>()
        var floor = Int.MAX_VALUE
        val ri = r.toInt() + 1
        for (dx in -ri..ri) for (dz in -ri..ri) {
            if (hypot(dx.toDouble(), dz.toDouble()) > r - 0.3) continue
            val x = px.toInt() + dx; val z = pz.toInt() + dz
            if (!level.hasChunk(x shr 4, z shr 4) || Landmarks.near(s, x, z)) continue
            crater += x to z
            floor = min(floor, level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, x, z))
        }
        if (crater.size < 8 || floor == Int.MAX_VALUE) return "The volcano's crater isn't there (it may still be building)."
        // the rim's height all round: the lava spills over at its three lowest gaps, well apart
        val rim = (0 until 48).mapNotNull { i ->
            val a = i * Math.PI * 2 / 48
            val x = (px + cos(a) * (r + 1.5)).toInt(); val z = (pz + sin(a) * (r + 1.5)).toInt()
            if (!level.hasChunk(x shr 4, z shr 4)) null else a to level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, x, z)
        }
        if (rim.isEmpty()) return "The volcano isn't loaded (go closer)."
        val rimLow = rim.minOf { it.second }
        val lavaTop = min(rimLow, floor + 9)
        val gaps = ArrayList<Double>()
        for ((a, _) in rim.sortedBy { it.second }) {
            if (gaps.size >= 3) break
            if (gaps.none { g -> abs((a - g).IEEErem(Math.PI * 2)) < 1.2 }) gaps += a
        }
        val flows = gaps.map { a -> flowPath(level, s, px, pz, r, a, big) }.filter { it.size >= 3 }
        val e = Eruption(s.id, px, pz, crater, floor, lavaTop, r, flows, time(level))
        eruptions[s.id] = e
        told.remove(e.key)
        val near = watchers(level, Vec3(px, floor.toDouble(), pz), 300.0)
        tell(near, "🌋 The volcano is erupting! Lava is pouring down its sides. Keep clear of the lava bombs!", ChatFormatting.GOLD)
        s.logEvent("The volcano erupted, and the Fire types gathered to watch.")
        val rt = Residents.runtimeOrNull(s.id)
        if (rt != null) Migrations.gather(level, s, rt.live.values.filter {
            !it.leaving && !it.cave && !it.napping && it.followParents == null && time(level) >= it.busyUntil &&
                "fire" in runCatching { TypeLogic.currentTypes(it.pokemon) }.getOrDefault(emptyList())
        }.take(8), "fire", time(level), 20L * 90)
        return null
    }

    private fun eruptionMsg(e: Eruption) = tag("eruption") {
        putDouble("x", e.px); putDouble("y", e.lava.toDouble()); putDouble("z", e.pz); putDouble("r", e.r)
        putLong("start", e.start); putLong("end", e.start + ERUPTION)
    }

    /**
     * Where a lava flow runs: from inside the crater over the rim at [a], then downhill, staying on the volcano's open
     * ground, to its foot. Each step is a row of one to three blocks across (wide near the top, narrowing).
     */
    private fun flowPath(level: ServerLevel, s: Sanctuary, px: Double, pz: Double, r: Double, a: Double, big: Double): List<List<BlockPos>> {
        val out = ArrayList<List<BlockPos>>()
        var fx = px + cos(a) * (r - 1.5)
        var fz = pz + sin(a) * (r - 1.5)
        var x = fx.toInt(); var z = fz.toInt()
        val seen = HashSet<Long>()
        val foot = big * 1.25 * 0.9
        for (step in 0 until 80) {
            if (hypot(x - px, z - pz) > foot) break
            if (ZoneLayout.locate(s, x, z)?.zone != "fire" || !clearOfProps(s, x, z, 4)) break
            val top = ground(level, s, x, z) ?: break
            if (flammableNear(level, top, 2)) break
            seen += BlockPos.asLong(x, 0, z)
            // the next step: the lowest neighbour that still leads away from the crater
            val ox = x - px; val oz = z - pz
            val ol = hypot(ox, oz).coerceAtLeast(0.1)
            var best: Pair<Int, Int>? = null
            var bestH = Int.MAX_VALUE
            for (dx in -1..1) for (dz in -1..1) {
                if (dx == 0 && dz == 0) continue
                val nx = x + dx; val nz = z + dz
                if (BlockPos.asLong(nx, 0, nz) in seen) continue
                if ((dx * ox + dz * oz) / (ol * hypot(dx.toDouble(), dz.toDouble())) < 0.3) continue
                if (!level.hasChunk(nx shr 4, nz shr 4)) continue
                val h = level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, nx, nz)
                // (inside the crater the way out climbs over the rim)
                if (h > top.y + (if (hypot(nx - px, nz - pz) < r + 2) 3 else 2)) continue
                if (h < bestH) { bestH = h; best = nx to nz }
            }
            // the row across: the flow is wide high up and narrows as it runs down
            val row = arrayListOf(top)
            val sx = (-oz / ol).let { if (abs(it) > 0.38) kotlin.math.sign(it).toInt() else 0 }
            val sz = (ox / ol).let { if (abs(it) > 0.38) kotlin.math.sign(it).toInt() else 0 }
            val width = if (step < 22) 3 else if (step < 45) 2 else 1
            val sides = if (width >= 3) listOf(1, -1) else if (width == 2) listOf(if (step % 2 == 0) 1 else -1) else emptyList()
            for (k in sides) {
                val wx = x + sx * k; val wz = z + sz * k
                if (wx == x && wz == z) continue
                val g = ground(level, s, wx, wz) ?: continue
                if (abs(g.y - top.y) <= 1 && clearOfProps(s, wx, wz, 3) && !flammableNear(level, g, 1)) row += g
            }
            out += row
            val b = best ?: break
            x = b.first; z = b.second
        }
        return out
    }

    private fun eruptions(level: ServerLevel, now: Long) {
        if (eruptions.isEmpty()) return
        val data = Sanctuaries.data(level)
        val ended = ArrayList<UUID>()
        for (e in eruptions.values) {
            val s = data.sanctuaries[e.s] ?: run { ended += e.s; null } ?: continue
            val age = now - e.start
            val centre = Vec3(e.px, e.lava + 1.0, e.pz)
            val lava = Blocks.LAVA.defaultBlockState()
            // those near (and who come near) see the plume, the fountain and the glow
            if (now % 20L == 0L) tellLate(level, e.key, centre, 320.0) { eruptionMsg(e) }
            // the rumble
            if (age % 60L == 0L && age < ERUPTION) level.playSound(null, BlockPos.containing(centre), SoundEvents.GENERIC_EXPLODE.value(), SoundSource.AMBIENT, 7f, 0.3f + level.random.nextFloat() * 0.15f)
            if (age % 25L == 0L && age < ERUPTION) level.playSound(null, BlockPos.containing(centre), SoundEvents.LAVA_AMBIENT, SoundSource.AMBIENT, 5f, 0.6f)
            // the crater fills up, a level every second
            if (age % 20L == 0L && e.lava < e.lavaTop && age < 500) {
                e.lava++
                for ((x, z) in e.crater) {
                    val pos = BlockPos(x, e.lava - 1, z)
                    val st = level.getBlockState(pos)
                    if (st.isAir || st.canBeReplaced() && st.fluidState.isEmpty) {
                        setTemp(level, s, pos, lava, now + 20L * 60 * 5 + level.random.nextInt(600))
                    }
                }
                // (the client's plume rises from the lava's surface)
                told.remove(e.key)
            }
            // the flows spill over the rim and run down, a row every few ticks
            if (age >= 80) for ((fi, flow) in e.flows.withIndex()) {
                if (e.flowDone[fi] >= flow.size || (age + fi * 2) % 4L != 0L) continue
                val step = e.flowDone[fi]++
                val until = now + DAY + level.random.nextInt(1200)
                for (top in flow[step]) {
                    clearAbove(level, s, top, until)
                    setTemp(level, s, top, lava, until)
                    // it cools from the top down: a crust after a few minutes, then basalt
                    cools += Cool(s.id, top.asLong(), now + 20L * 180 + step * 8L + level.random.nextInt(200), Blocks.MAGMA_BLOCK.defaultBlockState(), Blocks.LAVA)
                    cools += Cool(s.id, top.asLong(), now + 20L * 420 + step * 8L + level.random.nextInt(400), Blocks.BASALT.defaultBlockState(), Blocks.MAGMA_BLOCK)
                }
                val head = flow[step][0]
                if (step % 3 == 0) level.playSound(null, head, SoundEvents.LAVA_POP, SoundSource.AMBIENT, 2f, 0.7f)
                if (step % 2 == 0) particles(level, head.above().center, ParticleTypes.LAVA, 2, 0.5, 0.2, 0.5, 0.0)
            }
            // lava bombs, lots at first
            if (age in 60..(ERUPTION - 200) && level.random.nextInt(if (age < 500) 2 else 4) == 0) bomb(level, s, e)
            if (age > ERUPTION) {
                ended += e.s
                fx(viewers(level, centre, 400.0), tag("eruption_end") {})
                told.remove(e.key)
            }
        }
        ended.forEach { eruptions.remove(it) }
    }

    private fun bomb(level: ServerLevel, s: Sanctuary, e: Eruption) {
        val r = level.random
        // a spot on the volcano to come down on
        var tx = 0; var tz = 0; var th = 0
        var found = false
        for (i in 0 until 8) {
            val a = r.nextDouble() * Math.PI * 2
            val d = 10 + r.nextDouble() * 38
            val x = (e.px + cos(a) * d).toInt(); val z = (e.pz + sin(a) * d).toInt()
            if (ZoneLayout.locate(s, x, z)?.zone != "fire" || !level.hasChunk(x shr 4, z shr 4)) continue
            tx = x; tz = z; th = level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, x, z)
            found = true
            break
        }
        if (!found) return
        val from = Vec3(e.px + (r.nextDouble() - 0.5) * e.r, e.lava + 1.5, e.pz + (r.nextDouble() - 0.5) * e.r)
        val g = 0.06
        val vy = 1.1 + r.nextDouble() * 0.7
        val drop = from.y - th
        val t = (vy + sqrt(max(0.0, vy * vy + 2 * g * drop))) / g
        val vel = Vec3((tx + 0.5 - from.x) / t, vy, (tz + 0.5 - from.z) / t)
        val scale = 0.5f + r.nextFloat() * 0.9f
        // (the rock and its fire are drawn by the clients, from the same path, so they stay together)
        flying += Flyer(s.id, null, from, vel, g, 260, true, trail = { _, _ -> }, land = { lvl, p -> bombLands(lvl, s, p, scale) })
        fx(viewers(level, from, 300.0), tag("bomb") {
            putDouble("x", from.x); putDouble("y", from.y); putDouble("z", from.z)
            putDouble("vx", vel.x); putDouble("vy", vel.y); putDouble("vz", vel.z); putDouble("g", g); putDouble("s", scale.toDouble())
        })
        if (r.nextInt(3) == 0) level.playSound(null, BlockPos.containing(from), SoundEvents.FIRECHARGE_USE, SoundSource.AMBIENT, 3f, 0.5f)
    }

    private fun bombLands(level: ServerLevel, s: Sanctuary, p: Vec3, scale: Float) {
        val bp = BlockPos.containing(p)
        level.playSound(null, bp, SoundEvents.GENERIC_EXPLODE.value(), SoundSource.AMBIENT, 1.5f, 1.4f)
        // a big one leaves a glowing lump where it fell (on the volcano's open ground only), cooling to basalt
        if (scale < 0.75f) return
        val x = bp.x; val z = bp.z
        if (ZoneLayout.locate(s, x, z)?.zone != "fire" || !clearOfProps(s, x, z, 3)) return
        val top = ground(level, s, x, z) ?: return
        if (abs(top.y + 1 - bp.y) > 2) return
        val now = time(level)
        val at = top.above()
        val st = level.getBlockState(at)
        if (!(st.isAir || st.canBeReplaced() && st.fluidState.isEmpty)) return
        setTemp(level, s, at, Blocks.MAGMA_BLOCK.defaultBlockState(), now + DAY + level.random.nextInt(1200))
        cools += Cool(s.id, at.asLong(), now + 20L * 240 + level.random.nextInt(400), Blocks.BASALT.defaultBlockState(), Blocks.MAGMA_BLOCK)
        // a big one splashes its glow into the ground round it too
        if (scale > 1.1f) for ((dx, dz) in listOf(1 to 0, -1 to 0, 0 to 1, 0 to -1)) {
            if (level.random.nextBoolean()) continue
            val g = ground(level, s, x + dx, z + dz) ?: continue
            if (abs(g.y - top.y) > 1) continue
            setTemp(level, s, g, Blocks.MAGMA_BLOCK.defaultBlockState(), now + DAY + level.random.nextInt(1200))
            cools += Cool(s.id, g.asLong(), now + 20L * 200 + level.random.nextInt(400), Blocks.BASALT.defaultBlockState(), Blocks.MAGMA_BLOCK)
        }
    }

    // ------------------------------------------------------------------ meteors

    /** A meteor comes down somewhere open, near [near] when given. Returns why not, or null when one's on its way. */
    fun meteor(level: ServerLevel, s: Sanctuary, near: ServerPlayer?): String? {
        val r = level.random
        var target: BlockPos? = null
        val zones = s.habitats.keys.filter { it in s.unlocked }
        for (i in 0 until 40) {
            val (x, z) = if (near != null && i < 30) {
                val a = r.nextDouble() * Math.PI * 2
                val d = 14 + r.nextDouble() * 34
                (near.x + cos(a) * d).toInt() to (near.z + sin(a) * d).toInt()
            } else ZoneLayout.randomPoint(s, zones.randomOrNull() ?: return "No habitat is unlocked yet.", r) ?: continue
            val hit = ZoneLayout.locate(s, x, z) ?: continue
            if (hit.zone == ZoneLayout.HUB || hit.zone !in s.unlocked || !clearOfProps(s, x, z, 6)) continue
            // open, fairly flat natural ground all round (a crater's width)
            val c = ground(level, s, x, z) ?: continue
            var ok = true
            for (dx in -4..4) for (dz in -4..4) {
                if (!ok || dx * dx + dz * dz > 18) continue
                val g = ground(level, s, x + dx, z + dz)
                if (g == null || abs(g.y - c.y) > 2 || ZoneLayout.locate(s, x + dx, z + dz)?.zone != hit.zone) ok = false
            }
            if (!ok || !level.canSeeSky(c.above())) continue
            target = c
            break
        }
        val t = target ?: return "Couldn't find open ground for it to land on nearby."
        // it comes in from far off and high up, at a slant
        val a = r.nextDouble() * Math.PI * 2
        val ticks = 70
        val end = Vec3(t.x + 0.5, t.y + 1.0, t.z + 0.5)
        val start = end.add(cos(a) * 110, 130.0, sin(a) * 110)
        val vel = end.subtract(start).scale(1.0 / ticks)
        // (the rock and its fire are drawn by the clients, from the same path, so they stay together)
        flying += Flyer(s.id, null, start, vel, 0.0, ticks, false, trail = { _, _ -> }, land = { lvl, _ -> impact(lvl, s, t) })
        val now = time(level)
        fx(viewers(level, end, 400.0), tag("meteor") {
            putDouble("sx", start.x); putDouble("sy", start.y); putDouble("sz", start.z)
            putDouble("ex", end.x); putDouble("ey", end.y); putDouble("ez", end.z)
            putLong("start", now); putInt("ticks", ticks)
        })
        level.playSound(null, t, SoundEvents.FIREWORK_ROCKET_LARGE_BLAST_FAR, SoundSource.AMBIENT, 8f, 0.4f)
        for (p in watchers(level, end, 260.0)) p.sendSystemMessage(Component.literal("☄ A meteor is coming down nearby!").withStyle(ChatFormatting.GOLD))
        return null
    }

    private val METEORITE: BlockState get() = ModContent.METEORITE.get().defaultBlockState()

    private fun impact(level: ServerLevel, s: Sanctuary, c: BlockPos) {
        val now = time(level)
        val at = Vec3(c.x + 0.5, c.y + 1.0, c.z + 0.5)
        fx(viewers(level, at, 400.0), tag("impact") { putDouble("x", at.x); putDouble("y", at.y - 0.5); putDouble("z", at.z) })
        level.playSound(null, c, SoundEvents.GENERIC_EXPLODE.value(), SoundSource.AMBIENT, 8f, 0.5f)
        level.playSound(null, c, SoundEvents.LIGHTNING_BOLT_IMPACT, SoundSource.AMBIENT, 4f, 0.6f)
        // a jolt for anyone close
        for (p in watchers(level, at, 14.0)) p.push((p.x - at.x) * 0.1, 0.45, (p.z - at.z) * 0.1).also { p.hurtMarked = true }
        val until = now + DAY * 2 + level.random.nextInt(2400)
        val r = level.random
        // the crater: a bowl three deep in the middle, a ring of thrown-up ground round it
        var deepest = c
        for (dx in -5..5) for (dz in -5..5) {
            val d = sqrt((dx * dx + dz * dz).toDouble())
            if (d > 5.3) continue
            val x = c.x + dx; val z = c.z + dz
            val top = ground(level, s, x, z) ?: continue
            if (d <= 3.9) {
                clearAbove(level, s, top, until)
                val depth = when { d < 1.3 -> 3; d < 2.5 -> 2; d < 3.3 -> 1; else -> if (r.nextBoolean()) 1 else 0 }
                for (k in 0 until depth) setTemp(level, s, top.below(k), Blocks.AIR.defaultBlockState(), until)
                val floor = top.below(depth)
                // a scorched floor, still glowing in places
                val lining = when { d < 2.2 && r.nextInt(3) != 0 -> Blocks.MAGMA_BLOCK; r.nextInt(3) == 0 -> Blocks.BLACKSTONE; r.nextBoolean() -> Blocks.COARSE_DIRT; else -> null }
                if (lining != null && level.getBlockState(floor).isSolid) {
                    setTemp(level, s, floor, lining.defaultBlockState(), until)
                    if (lining == Blocks.MAGMA_BLOCK) cools += Cool(s.id, floor.asLong(), now + 20L * 150 + r.nextInt(1200), Blocks.BLACKSTONE.defaultBlockState(), Blocks.MAGMA_BLOCK)
                }
                if (dx == 0 && dz == 0) deepest = floor
            } else if (r.nextInt(3) != 0) {
                // the rim: ground thrown up and out
                val up = top.above()
                val st = level.getBlockState(up)
                if (st.isAir || st.canBeReplaced() && st.fluidState.isEmpty) {
                    setTemp(level, s, up, (if (r.nextInt(4) == 0) Blocks.COARSE_DIRT else level.getBlockState(top).block).defaultBlockState(), until)
                }
            }
        }
        // the meteorite itself in the middle, with a smaller piece or two beside it
        val rock = deepest.above()
        setTemp(level, s, rock, METEORITE, until)
        s.meteorites += rock.asLong()
        val side = listOf(rock.east(), rock.west(), rock.north(), rock.south()).filter { level.getBlockState(it).isAir && level.getBlockState(it.below()).isSolid }.shuffled().take(1)
        for (p in side) setTemp(level, s, p, Blocks.MAGMA_BLOCK.defaultBlockState(), until)
        smoking += Smoker(Vec3(c.x + 0.5, rock.y + 1.0, c.z + 0.5), now + 20L * 60)
        val near = watchers(level, at, 260.0)
        tell(near, "☄ A meteor crashed into the valley! There's a meteorite in the crater: mine it before the ground heals over.", ChatFormatting.GOLD)
        s.logEvent("A meteor crashed into the valley.")
        Sanctuaries.data(level).setDirty()
        // residents nearby come over to look
        val rt = Residents.runtimeOrNull(s.id) ?: return
        for (lr in rt.live.values) {
            if (lr.leaving || lr.cave || lr.napping || lr.followParents != null || now < lr.busyUntil) continue
            if (lr.entity.distanceToSqr(at) > 45.0 * 45.0 || r.nextInt(2) == 0) continue
            lr.busyUntil = now + 20L * 40
            lr.waypoints.clear()
            Residents.walkTo(lr.entity, c.offset(r.nextInt(13) - 6, 1, r.nextInt(13) - 6), 0.7f, 3)
        }
    }

    private class Smoker(val at: Vec3, val until: Long)
    private val smoking = ArrayList<Smoker>()

    private fun smokers(level: ServerLevel, now: Long) {
        if (smoking.isEmpty()) return
        smoking.removeAll { it.until <= now }
        if (now % 5L != 0L) return
        for (sm in smoking) particles(level, sm.at, ParticleTypes.CAMPFIRE_COSY_SMOKE, 1, 0.5, 0.1, 0.5, 0.01, 120.0)
    }

    /** Mining a meteorite. True when this was one (it's handled here, the normal break is stopped). */
    fun onBreak(level: ServerLevel, player: ServerPlayer, pos: BlockPos): Boolean {
        val s = Sanctuaries.at(level, pos) ?: return false
        if (pos.asLong() in s.finds) return MoreShows.onBreak(level, s, player, pos)
        if (!s.meteorites.remove(pos.asLong())) return false
        // (the hole stays until the crater heals: it goes back with the rest)
        level.setBlock(pos, Blocks.AIR.defaultBlockState(), QUIET)
        level.playSound(null, pos, SoundEvents.ANCIENT_DEBRIS_BREAK, SoundSource.BLOCKS, 1f, 0.8f)
        level.playSound(null, pos, SoundEvents.AMETHYST_BLOCK_CHIME, SoundSource.BLOCKS, 1.5f, 0.6f)
        particles(level, pos.center, ParticleTypes.END_ROD, 20, 0.4, 0.4, 0.4, 0.08)
        val r = level.random
        fun give(stack: ItemStack) { if (!player.inventory.add(stack)) level.addFreshEntity(ItemEntity(level, player.x, player.y + 0.5, player.z, stack)) }
        fun item(ns: String, id: String) = BuiltInRegistries.ITEM.get(ResourceLocation.fromNamespaceAndPath(ns, id)).takeIf { it != Items.AIR }
        // the Moon Stone fell from the sky, in the games: a meteorite always has one
        item("cobblemon", "moon_stone")?.let { give(ItemStack(it)) }
        val rare = listOf("comet_shard", "star_piece", "stardust").mapNotNull { item("cobblemon", it) }
        if (rare.isNotEmpty() && r.nextInt(2) == 0) give(ItemStack(rare[r.nextInt(rare.size)]))
        if (r.nextInt(4) == 0) item("cobblemon", listOf("shiny_stone", "dawn_stone", "dusk_stone", "sun_stone")[r.nextInt(4)])?.let { give(ItemStack(it)) }
        give(ItemStack(Items.IRON_NUGGET, 4 + r.nextInt(6)))
        give(ItemStack(Items.GOLD_NUGGET, 2 + r.nextInt(4)))
        if (r.nextInt(100) < 8) give(ItemStack(Items.DIAMOND))
        if (r.nextInt(100) < 3) give(ItemStack(Items.NETHERITE_SCRAP))
        s.logEvent("${player.gameProfile.name} mined a meteorite.")
        Sanctuaries.data(level).setDirty()
        return true
    }

    // ------------------------------------------------------------------ the aurora

    private class Aurora(val s: UUID, val x: Double, val z: Double, val ext: Double, val angle: Double, val y: Double, val seed: Long, val start: Long, var end: Long) {
        val key get() = "aurora:$s"
    }
    private val auroras = HashMap<UUID, Aurora>()

    fun auroraOn(s: Sanctuary) = s.id in auroras

    /** Hangs an aurora over the snowy habitat for [ticks]. Returns why not, or null. */
    fun aurora(level: ServerLevel, s: Sanctuary, ticks: Long): String? {
        if (s.id in auroras) return "There's already an aurora."
        if (s.habitats["ice"] == null) return "This sanctuary has no snowy peak (the Ice habitat isn't unlocked)."
        val now = time(level)
        val a = placeAurora(level, s, level.random.nextLong(), now, now + ticks) ?: return "This sanctuary has no snowy peak (the Ice habitat isn't unlocked)."
        auroras[s.id] = a
        told.remove(a.key)
        return null
    }

    /** An aurora over the whole of the Ice habitat as it is now, well above its peak, lying along it. */
    private fun placeAurora(level: ServerLevel, s: Sanctuary, seed: Long, start: Long, end: Long): Aurora? {
        val hb = s.habitats["ice"] ?: return null
        val peak = BiomeDresser.peakOf(s, "ice")
        val px = peak?.first ?: hb.x.toDouble(); val pz = peak?.second ?: hb.z.toDouble()
        val top = if (level.hasChunk(px.toInt() shr 4, pz.toInt() shr 4)) level.getHeight(Heightmap.Types.MOTION_BLOCKING, px.toInt(), pz.toInt()) else 140
        return Aurora(s.id, hb.x.toDouble(), hb.z.toDouble(), max(hb.radial, hb.along) * 0.95, hb.angle + Math.PI / 2, max(top + 26.0, 140.0), seed, start, end)
    }

    private fun auroraMsg(a: Aurora) = tag("aurora") {
        putDouble("x", a.x); putDouble("z", a.z); putDouble("ext", a.ext); putDouble("a", a.angle); putDouble("y", a.y)
        putLong("seed", a.seed); putLong("start", a.start); putLong("end", a.end)
    }

    fun endAurora(s: Sanctuary) {
        val a = auroras.remove(s.id) ?: return
        told.remove(a.key)
        val level = CobblemonSanctuary.server?.let { SanctuaryDimension.level(it) } ?: return
        fx(viewers(level, Vec3(a.x, a.y, a.z), 500.0), tag("aurora_end") {})
    }

    private fun auroras(level: ServerLevel, now: Long) {
        if (auroras.isEmpty()) return
        val ended = ArrayList<UUID>()
        val moved = ArrayList<Aurora>()
        for (a in auroras.values) {
            if (now >= a.end) { ended += a.s; continue }
            if (now % 20L != 0L) continue
            // it keeps to the Ice habitat: when the valley's rebuilt and the habitat moves, so does the aurora (and
            // it fades if the habitat's gone)
            val s = Sanctuaries.data(level).sanctuaries[a.s]
            val hb = s?.habitats?.get("ice")
            if (s == null || hb == null || "ice" !in s.unlocked) {
                fx(viewers(level, Vec3(a.x, a.y, a.z), 500.0), tag("aurora_end") {})
                ended += a.s; continue
            }
            if (abs(hb.x - a.x) > 2.0 || abs(hb.z - a.z) > 2.0 || abs(max(hb.radial, hb.along) * 0.95 - a.ext) > 2.0) {
                placeAurora(level, s, a.seed, a.start, a.end)?.let { n ->
                    fx(viewers(level, Vec3(a.x, a.y, a.z), 500.0), tag("aurora_end") {})
                    told.remove(a.key)
                    moved += n
                    tellLate(level, n.key, Vec3(n.x, n.y, n.z), 500.0) { auroraMsg(n) }
                }
                continue
            }
            tellLate(level, a.key, Vec3(a.x, a.y, a.z), 500.0) { auroraMsg(a) }
        }
        for (n in moved) auroras[n.s] = n
        ended.forEach { id -> auroras[id]?.let { told.remove(it.key) }; auroras.remove(id) }
    }

    // ------------------------------------------------------------------ meteor showers

    private class Shower(val s: UUID, val start: Long, val end: Long, val dirX: Double, val dirZ: Double, var landings: Int, val landAt: Long, val seed: Long) {
        val key get() = "shower:$s"
    }
    private val showers = HashMap<UUID, Shower>()

    fun showerOn(s: Sanctuary) = s.id in showers

    /** Streaks of light cross the sky for [ticks]; one may come down. */
    fun shower(level: ServerLevel, s: Sanctuary, ticks: Long, landing: Boolean) {
        val a = level.random.nextDouble() * Math.PI * 2
        val now = time(level)
        val sh = Shower(s.id, now, now + ticks, cos(a), sin(a), if (landing) 1 else 0, now + (ticks * (0.25 + level.random.nextDouble() * 0.4)).toLong(), level.random.nextLong())
        showers[s.id] = sh
        told.remove(sh.key)
    }

    fun endShower(s: Sanctuary) {
        val sh = showers.remove(s.id) ?: return
        told.remove(sh.key)
        val level = CobblemonSanctuary.server?.let { SanctuaryDimension.level(it) } ?: return
        fx(level.players().filter { Sanctuaries.at(level, it.blockPosition())?.id == s.id }, tag("shower_end") {})
    }

    private fun showers(level: ServerLevel, now: Long) {
        if (showers.isEmpty()) return
        val data = Sanctuaries.data(level)
        val ended = ArrayList<UUID>()
        for (sh in showers.values) {
            val s = data.sanctuaries[sh.s] ?: run { ended += sh.s; null } ?: continue
            if (now >= sh.end) { ended += sh.s; continue }
            val here = level.players().filter { Sanctuaries.at(level, it.blockPosition())?.id == s.id }
            if (here.isEmpty()) continue
            if (now % 20L == 0L) {
                val seen = told.getOrPut(sh.key) { HashSet() }
                val fresh = here.filter { it.uuid !in seen }
                fx(fresh, tag("shower") { putLong("seed", sh.seed); putLong("start", sh.start); putLong("end", sh.end); putDouble("dx", sh.dirX); putDouble("dz", sh.dirZ) })
                fresh.forEach { seen += it.uuid }
            }
            if (sh.landings > 0 && now >= sh.landAt) { sh.landings--; meteor(level, s, here.random()) }
        }
        ended.forEach { id -> showers[id]?.let { told.remove(it.key) }; showers.remove(id) }
    }

    // ------------------------------------------------------------------ cleaning up

    /** Stops what's going on in a sanctuary (what it changed still heals on time). */
    fun stop(s: Sanctuary) {
        eruptions.remove(s.id)?.let { told.remove(it.key) }
        endAurora(s)
        endShower(s)
        HabitatShows.stop(s)
        MoreShows.stop(s)
        flying.filter { it.s == s.id }.forEach { remove(it.e); flying.remove(it) }
        val level = CobblemonSanctuary.server?.let { SanctuaryDimension.level(it) } ?: return
        fx(level.players().filter { Sanctuaries.at(level, it.blockPosition())?.id == s.id }, tag("stop") {})
    }

    /** Everything the events changed goes back now (a few blocks a tick, as usual). */
    fun healNow(s: Sanctuary) {
        stop(s)
        cools.removeAll { it.s == s.id }
        for (t in s.tempBlocks.values) t.until = 0L
    }

    /**
     * The server is stopping: everything in flight or in the sky goes, and lava still flowing is put back at once
     * (what cools it lives only while the server runs). Craters and cooled rock stay until their time is up.
     */
    fun shutdown(server: MinecraftServer) {
        val level = SanctuaryDimension.level(server)
        if (level != null) for (s in Sanctuaries.data(level).sanctuaries.values) {
            val it = s.tempBlocks.entries.iterator()
            while (it.hasNext()) {
                val (key, t) = it.next()
                val pos = BlockPos.of(key)
                if (!level.isLoaded(pos) || level.getBlockState(pos).fluidState.isEmpty) continue
                level.setBlock(pos, t.original, QUIET)
                it.remove()
            }
        }
        clearAll()
    }

    /** Everything in flight or hanging in the sky goes. Blocks are kept: they go back on time. */
    fun clearAll() {
        flying.forEach { remove(it.e) }; flying.clear()
        auroras.clear(); eruptions.clear(); showers.clear(); smoking.clear(); cools.clear(); told.clear()
        HabitatShows.clearAll()
        MoreShows.clearAll()
        ours.clear()
    }
}
