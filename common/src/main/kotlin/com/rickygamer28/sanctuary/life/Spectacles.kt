package com.rickygamer28.sanctuary.life

import com.rickygamer28.sanctuary.CobblemonSanctuary
import com.rickygamer28.sanctuary.SanctuaryDimension
import com.rickygamer28.sanctuary.Sanctuaries
import com.rickygamer28.sanctuary.data.Sanctuary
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
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * The valley's big events, made for real rather than drawn with particles:
 *  - the volcano erupts: its crater fills with lava, a lava flow runs down its side, and glowing lava bombs are
 *    thrown out and land as magma, which cools to basalt;
 *  - a meteor comes down: a burning rock streaks across the sky and leaves a smoking crater with a meteorite in it
 *    to mine;
 *  - the aurora hangs real curtains of light in the sky over the snowy peak, rippling slowly;
 *  - in a meteor shower, glowing rocks streak across the sky.
 * Every block changed is put back later (see [Sanctuary.tempBlocks]), nothing touches the town, the routes, the
 * landmarks or anything players placed, and the flying things are display entities that never outlive the event.
 */
object Spectacles {
    /** Tag on every entity made here: one loaded again without its event (after a restart) is turned away. */
    const val TAG = "sanctuary_fx"
    private val ours = HashSet<UUID>()
    fun isOurs(id: UUID) = id in ours

    private const val DAY = 24000L
    /** setBlock flags: tell clients, don't update or reshape the neighbours (nothing starts flowing or falling). */
    private const val QUIET = Block.UPDATE_CLIENTS or Block.UPDATE_KNOWN_SHAPE

    // ------------------------------------------------------------------ the tick

    fun tick(server: MinecraftServer) {
        val level = SanctuaryDimension.level(server) ?: return
        tickAt(level, level.gameTime)
    }

    /** The self-test runs the events ahead of the clock: the time it's at (null: the game's own). */
    var testNow: Long? = null
    private fun time(level: ServerLevel) = testNow ?: level.gameTime

    /** One tick of everything going on, as at game time [now] (the self-test runs it ahead of the clock). */
    fun tickAt(level: ServerLevel, now: Long) {
        runCatching { flyers(level, now) }.onFailure { CobblemonSanctuary.LOGGER.warn("Sanctuary: flying effects failed", it) }
        runCatching { eruptions(level, now) }.onFailure { CobblemonSanctuary.LOGGER.warn("Sanctuary: eruption failed", it); eruptions.clear() }
        runCatching { auroras(level, now) }.onFailure { CobblemonSanctuary.LOGGER.warn("Sanctuary: aurora failed", it); auroras.values.forEach { a -> a.panels.forEach { it.e?.discard() } }; auroras.clear() }
        runCatching { showers(level, now) }.onFailure { CobblemonSanctuary.LOGGER.warn("Sanctuary: meteor shower failed", it); showers.clear() }
        runCatching { smokers(level, now) }
        runCatching { cooling(level, now) }
        if (now % 5L == 0L) runCatching { restore(level, now) }.onFailure { CobblemonSanctuary.LOGGER.warn("Sanctuary: putting blocks back failed", it) }
    }

    // ------------------------------------------------------------------ blocks changed for a while

    /** Sets a block for a while, remembering what was there first (the first time only). */
    private fun setTemp(level: ServerLevel, s: Sanctuary, pos: BlockPos, state: BlockState, until: Long) {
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
    private class Cool(val s: UUID, val pos: Long, val at: Long, val to: BlockState, val from: Block?)
    private val cools = ArrayList<Cool>()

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

    /** A flat panel of coloured light that always faces you (one piece of an aurora's curtain). */
    private fun lightPanel(level: ServerLevel, at: Vec3, argb: Int, width: Float, height: Float, lerp: Int): Display.TextDisplay? {
        val e = EntityType.TEXT_DISPLAY.create(level) ?: return null
        val tag = CompoundTag()
        tag.putString("text", "\" \"")
        tag.putInt("background", argb)
        tag.putInt("line_width", 200)
        tag.putByte("text_opacity", 0)
        tag.putString("billboard", "vertical")
        // (a blank's background is 6 by 10 pixels, at 40 pixels a block)
        tag.put("transformation", transform(width / 0.15f, height / 0.25f, 1f, 0f, 0f, 0f))
        tag.put("brightness", bright())
        tag.putInt("teleport_duration", lerp)
        tag.putFloat("view_range", 8f)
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
        val e: Display.BlockDisplay,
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
            val gone = f.e.isRemoved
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
            if (!gone) f.e.setPos(next.x, next.y, next.z)
            f.trail(level, next)
            if (f.age >= f.life) { done += f; if (!f.collide) f.land?.invoke(level, next) }
        }
        for (f in done) { flying.remove(f); remove(f.e) }
    }

    // ------------------------------------------------------------------ particles and sounds, sent to whoever's near

    private fun watchers(level: ServerLevel, at: Vec3, range: Double): List<ServerPlayer> =
        level.players().filter { it.distanceToSqr(at) < range * range }

    private fun particles(level: ServerLevel, at: Vec3, type: ParticleOptions, n: Int, dx: Double, dy: Double, dz: Double, speed: Double, range: Double = 160.0) {
        for (p in watchers(level, at, range)) level.sendParticles(p, type, true, at.x, at.y, at.z, n, dx, dy, dz, speed)
    }

    private fun tell(players: List<ServerPlayer>, text: String, c: ChatFormatting) =
        players.forEach { it.sendSystemMessage(Component.literal(text).withStyle(c)) }

    // ------------------------------------------------------------------ where things may happen

    /** The top block of a column, and whether an event may change it (natural ground, nothing built, no water). */
    private fun ground(level: ServerLevel, s: Sanctuary, x: Int, z: Int): BlockPos? {
        if (!level.hasChunk(x shr 4, z shr 4)) return null
        val top = BlockPos(x, level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, x, z) - 1, z)
        val st = level.getBlockState(top)
        if (!st.fluidState.isEmpty || !BiomeDresser.isNatural(st) && !st.`is`(Blocks.MAGMA_BLOCK) && !st.`is`(Blocks.OBSIDIAN)) return null
        if (Landmarks.near(s, x, z)) return null
        if (s.tempBlocks.containsKey(top.asLong())) return null
        return top
    }

    /** No prop a player placed (bed, feeder…) or the sanctuary built within [r] blocks. */
    private fun clearOfProps(s: Sanctuary, x: Int, z: Int, r: Int): Boolean = s.props.keys.none {
        val p = BlockPos.of(it); abs(p.x - x) <= r && abs(p.z - z) <= r
    }

    /** What sits on a top block that can go for a while (grass, a dead bush, snow): it's cleared with the ground. */
    private fun clearAbove(level: ServerLevel, s: Sanctuary, top: BlockPos, until: Long) {
        val up = top.above()
        val st = level.getBlockState(up)
        if (!st.isAir && st.canBeReplaced() && st.fluidState.isEmpty) setTemp(level, s, up, Blocks.AIR.defaultBlockState(), until)
    }

    private fun flammableNear(level: ServerLevel, p: BlockPos, r: Int): Boolean {
        for (dx in -r..r) for (dy in -1..2) for (dz in -r..r) if (level.getBlockState(p.offset(dx, dy, dz)).ignitedByLava()) return true
        return false
    }

    // ------------------------------------------------------------------ the volcano

    private class Eruption(
        val s: UUID,
        val px: Double, val pz: Double,
        val crater: List<Pair<Int, Int>>,
        val floor: Int, val lavaTop: Int,
        val flow: List<BlockPos>,
        val start: Long,
    ) { var lava = floor; var flowDone = 0 }
    private val eruptions = HashMap<UUID, Eruption>()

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
        // the crater's floor, and its rim (the lava stays a block under its lowest point)
        val crater = ArrayList<Pair<Int, Int>>()
        var floor = Int.MAX_VALUE
        val ri = r.toInt() + 1
        for (dx in -ri..ri) for (dz in -ri..ri) {
            if (hypot(dx.toDouble(), dz.toDouble()) > r - 0.8) continue
            val x = px.toInt() + dx; val z = pz.toInt() + dz
            if (!level.hasChunk(x shr 4, z shr 4) || Landmarks.near(s, x, z)) continue
            crater += x to z
            floor = min(floor, level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, x, z))
        }
        if (crater.size < 8 || floor == Int.MAX_VALUE) return "The volcano's crater isn't there (it may still be building)."
        var rimLow = Int.MAX_VALUE
        var lowAngle = 0.0
        for (i in 0 until 32) {
            val a = i * Math.PI * 2 / 32
            val x = (px + cos(a) * (r + 1.5)).toInt(); val z = (pz + sin(a) * (r + 1.5)).toInt()
            if (!level.hasChunk(x shr 4, z shr 4)) continue
            val h = level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, x, z)
            if (h < rimLow) { rimLow = h; lowAngle = a }
        }
        val lavaTop = min(rimLow - 1, floor + 6)
        val flow = flowPath(level, s, px, pz, r, lowAngle)
        eruptions[s.id] = Eruption(s.id, px, pz, crater, floor, lavaTop, flow, time(level))
        val near = watchers(level, Vec3(px, floor.toDouble(), pz), 260.0)
        tell(near, "🌋 The volcano is erupting! Lava is pouring from the crater. Keep clear of the lava bombs!", ChatFormatting.GOLD)
        s.logEvent("The volcano erupted, and the Fire types gathered to watch.")
        val rt = Residents.runtimeOrNull(s.id)
        if (rt != null) Migrations.gather(level, s, rt.live.values.filter {
            !it.leaving && !it.cave && !it.napping && it.followParents == null && time(level) >= it.busyUntil &&
                "fire" in runCatching { TypeLogic.currentTypes(it.pokemon) }.getOrDefault(emptyList())
        }.take(8), "fire", time(level), 20L * 90)
        return null
    }

    /** Where the lava flow runs: from the rim's lowest point downhill, staying on the volcano's open ground. */
    private fun flowPath(level: ServerLevel, s: Sanctuary, px: Double, pz: Double, r: Double, a: Double): List<BlockPos> {
        val out = ArrayList<BlockPos>()
        var x = (px + cos(a) * (r + 1.0)).toInt()
        var z = (pz + sin(a) * (r + 1.0)).toInt()
        val seen = HashSet<Long>()
        for (step in 0 until 34) {
            if (ZoneLayout.locate(s, x, z)?.zone != "fire" || !clearOfProps(s, x, z, 4)) break
            val top = ground(level, s, x, z) ?: break
            if (flammableNear(level, top, 2)) break
            out += top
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
                if ((dx * ox + dz * oz) / (ol * hypot(dx.toDouble(), dz.toDouble())) < 0.35) continue
                if (!level.hasChunk(nx shr 4, nz shr 4)) continue
                val h = level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, nx, nz)
                if (h > top.y + 2) continue
                if (h < bestH) { bestH = h; best = nx to nz }
            }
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
            // the rumble, and a column of smoke the whole time
            if (age % 50L == 0L && age < 900) level.playSound(null, BlockPos.containing(centre), SoundEvents.GENERIC_EXPLODE.value(), SoundSource.AMBIENT, 5f, 0.35f + level.random.nextFloat() * 0.15f)
            if (age % 2L == 0L) {
                particles(level, centre.add(0.0, 2.0, 0.0), ParticleTypes.CAMPFIRE_SIGNAL_SMOKE, 3, 2.0, 1.0, 2.0, 0.04, 260.0)
                particles(level, centre.add(0.0, 1.0, 0.0), ParticleTypes.LARGE_SMOKE, 4, 2.5, 1.5, 2.5, 0.12, 200.0)
            }
            if (age < 700 && age % 3L == 0L) particles(level, centre, ParticleTypes.LAVA, 4, 2.5, 0.4, 2.5, 0.0, 160.0)
            // the crater fills up, a level every second
            if (age % 20L == 0L && e.lava < e.lavaTop && age < 400) {
                e.lava++
                for ((x, z) in e.crater) {
                    val pos = BlockPos(x, e.lava - 1, z)
                    val st = level.getBlockState(pos)
                    if (st.isAir || st.canBeReplaced() && st.fluidState.isEmpty) {
                        setTemp(level, s, pos, lava, now + 20L * 60 * 4 + level.random.nextInt(600))
                    }
                }
                level.playSound(null, BlockPos.containing(centre), SoundEvents.LAVA_AMBIENT, SoundSource.AMBIENT, 3f, 0.7f)
            }
            // the flow runs down the side, a block at a time
            if (age >= 100 && age % 6L == 0L && e.flowDone < e.flow.size) {
                val top = e.flow[e.flowDone++]
                val until = now + DAY + level.random.nextInt(1200)
                clearAbove(level, s, top, until)
                setTemp(level, s, top, lava, until)
                particles(level, top.above().center, ParticleTypes.LAVA, 3, 0.3, 0.2, 0.3, 0.0)
                if (e.flowDone % 3 == 0) level.playSound(null, top, SoundEvents.LAVA_POP, SoundSource.AMBIENT, 1.5f, 0.8f)
                // it cools from the top down: crust after a few minutes, then basalt
                cools += Cool(s.id, top.asLong(), now + 20L * 150 + e.flowDone * 10L, Blocks.MAGMA_BLOCK.defaultBlockState(), Blocks.LAVA)
                cools += Cool(s.id, top.asLong(), now + 20L * 330 + e.flowDone * 10L, Blocks.BASALT.defaultBlockState(), Blocks.MAGMA_BLOCK)
            }
            // lava bombs
            if (age in 60..640 && level.random.nextInt(if (age < 300) 5 else 9) == 0) bomb(level, s, e)
            if (age > 1000) ended += e.s
        }
        ended.forEach { eruptions.remove(it) }
    }

    private fun bomb(level: ServerLevel, s: Sanctuary, e: Eruption) {
        val r = level.random
        // a spot on the volcano to come down on
        var tx = 0; var tz = 0; var th = 0
        var found = false
        repeat(8) {
            val a = r.nextDouble() * Math.PI * 2
            val d = 9 + r.nextDouble() * 22
            val x = (e.px + cos(a) * d).toInt(); val z = (e.pz + sin(a) * d).toInt()
            if (ZoneLayout.locate(s, x, z)?.zone != "fire" || !level.hasChunk(x shr 4, z shr 4)) return@repeat
            tx = x; tz = z; th = level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, x, z)
            found = true
            return@repeat
        }
        if (!found) return
        val from = Vec3(e.px + (r.nextDouble() - 0.5) * 3, e.lava + 1.5, e.pz + (r.nextDouble() - 0.5) * 3)
        val g = 0.06
        val vy = 0.9 + r.nextDouble() * 0.45
        val drop = from.y - th
        val t = (vy + sqrt(max(0.0, vy * vy + 2 * g * drop))) / g
        val vel = Vec3((tx + 0.5 - from.x) / t, vy, (tz + 0.5 - from.z) / t)
        val scale = 0.45f + r.nextFloat() * 0.45f
        val disp = blockDisplay(level, from, Blocks.MAGMA_BLOCK.defaultBlockState(), scale) ?: return
        flying += Flyer(s.id, disp, from, vel, g, 200, true,
            trail = { lvl, p ->
                particles(lvl, p, ParticleTypes.FLAME, 2, 0.1, 0.1, 0.1, 0.01, 120.0)
                if (lvl.random.nextBoolean()) particles(lvl, p, ParticleTypes.LARGE_SMOKE, 1, 0.1, 0.1, 0.1, 0.01, 120.0)
            },
            land = { lvl, p -> bombLands(lvl, s, p, scale) })
        if (r.nextInt(3) == 0) level.playSound(null, BlockPos.containing(from), SoundEvents.FIRECHARGE_USE, SoundSource.AMBIENT, 2f, 0.6f)
    }

    private fun bombLands(level: ServerLevel, s: Sanctuary, p: Vec3, scale: Float) {
        val bp = BlockPos.containing(p)
        particles(level, p, ParticleTypes.LAVA, 8, 0.4, 0.2, 0.4, 0.0)
        particles(level, p, ParticleTypes.LARGE_SMOKE, 5, 0.4, 0.3, 0.4, 0.04)
        level.playSound(null, bp, SoundEvents.GENERIC_EXPLODE.value(), SoundSource.AMBIENT, 1.2f, 1.6f)
        // a big one leaves a glowing lump where it fell (on the volcano's open ground only), cooling to basalt
        if (scale < 0.6f) return
        val x = bp.x; val z = bp.z
        if (ZoneLayout.locate(s, x, z)?.zone != "fire" || !clearOfProps(s, x, z, 3)) return
        val top = ground(level, s, x, z) ?: return
        if (abs(top.y + 1 - bp.y) > 2) return
        val at = top.above()
        val st = level.getBlockState(at)
        if (!(st.isAir || st.canBeReplaced() && st.fluidState.isEmpty)) return
        val now = time(level)
        setTemp(level, s, at, Blocks.MAGMA_BLOCK.defaultBlockState(), now + DAY + level.random.nextInt(1200))
        cools += Cool(s.id, at.asLong(), now + 20L * 200 + level.random.nextInt(400), Blocks.BASALT.defaultBlockState(), Blocks.MAGMA_BLOCK)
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
        val ticks = 60
        val end = Vec3(t.x + 0.5, t.y + 1.0, t.z + 0.5)
        val start = end.add(cos(a) * 90, 110.0, sin(a) * 90)
        val vel = end.subtract(start).scale(1.0 / ticks)
        val disp = blockDisplay(level, start, Blocks.MAGMA_BLOCK.defaultBlockState(), 1.8f) ?: return "Couldn't make the meteor."
        flying += Flyer(s.id, disp, start, vel, 0.0, ticks, false,
            trail = { lvl, p ->
                particles(lvl, p, ParticleTypes.FLAME, 8, 0.4, 0.4, 0.4, 0.03, 260.0)
                particles(lvl, p, ParticleTypes.LARGE_SMOKE, 4, 0.5, 0.5, 0.5, 0.02, 260.0)
                particles(lvl, p, ParticleTypes.END_ROD, 2, 0.3, 0.3, 0.3, 0.02, 260.0)
                particles(lvl, p, ParticleTypes.LAVA, 1, 0.3, 0.3, 0.3, 0.0, 260.0)
            },
            land = { lvl, _ -> impact(lvl, s, t) })
        level.playSound(null, t, SoundEvents.FIREWORK_ROCKET_LARGE_BLAST_FAR, SoundSource.AMBIENT, 6f, 0.5f)
        for (p in watchers(level, end, 220.0)) p.sendSystemMessage(Component.literal("☄ A meteor is coming down nearby!").withStyle(ChatFormatting.GOLD))
        return null
    }

    private class Smoker(val at: Vec3, val until: Long)
    private val smoking = ArrayList<Smoker>()

    private fun smokers(level: ServerLevel, now: Long) {
        if (smoking.isEmpty()) return
        smoking.removeAll { it.until <= now }
        if (now % 4L != 0L) return
        for (sm in smoking) {
            particles(level, sm.at, ParticleTypes.CAMPFIRE_COSY_SMOKE, 1, 0.6, 0.1, 0.6, 0.01, 120.0)
            if (level.random.nextInt(3) == 0) particles(level, sm.at, ParticleTypes.SMOKE, 3, 1.5, 0.2, 1.5, 0.02, 120.0)
        }
    }

    private val METEORITE: BlockState get() = Blocks.GILDED_BLACKSTONE.defaultBlockState()

    private fun impact(level: ServerLevel, s: Sanctuary, c: BlockPos) {
        val now = time(level)
        val at = Vec3(c.x + 0.5, c.y + 1.0, c.z + 0.5)
        particles(level, at, ParticleTypes.EXPLOSION_EMITTER, 2, 1.0, 0.5, 1.0, 0.0, 260.0)
        particles(level, at, ParticleTypes.FLASH, 1, 0.0, 0.0, 0.0, 0.0, 260.0)
        particles(level, at, ParticleTypes.LAVA, 30, 1.5, 0.5, 1.5, 0.0)
        particles(level, at, ParticleTypes.LARGE_SMOKE, 30, 2.0, 1.0, 2.0, 0.08)
        level.playSound(null, c, SoundEvents.GENERIC_EXPLODE.value(), SoundSource.AMBIENT, 6f, 0.6f)
        // a little shake for anyone close
        for (p in watchers(level, at, 12.0)) p.push((p.x - at.x) * 0.08, 0.35, (p.z - at.z) * 0.08).also { p.hurtMarked = true }
        val until = now + DAY * 2 + level.random.nextInt(2400)
        val r = level.random
        // the crater: a bowl two deep in the middle, a ring of thrown-up ground round it
        var deepest = c
        for (dx in -4..4) for (dz in -4..4) {
            val d = sqrt((dx * dx + dz * dz).toDouble())
            if (d > 4.3) continue
            val x = c.x + dx; val z = c.z + dz
            val top = ground(level, s, x, z) ?: continue
            if (d <= 3.2) {
                clearAbove(level, s, top, until)
                val depth = when { d < 1.2 -> 2; d < 2.4 -> 1; else -> if (r.nextBoolean()) 1 else 0 }
                for (k in 0 until depth) setTemp(level, s, top.below(k), Blocks.AIR.defaultBlockState(), until)
                val floor = top.below(depth)
                // a scorched floor, still glowing in places
                val lining = when { d < 2.0 && r.nextInt(3) != 0 -> Blocks.MAGMA_BLOCK; r.nextInt(3) == 0 -> Blocks.BLACKSTONE; r.nextBoolean() -> Blocks.COARSE_DIRT; else -> null }
                if (lining != null && level.getBlockState(floor).isSolid) {
                    setTemp(level, s, floor, lining.defaultBlockState(), until)
                    if (lining == Blocks.MAGMA_BLOCK) cools += Cool(s.id, floor.asLong(), now + 20L * 120 + r.nextInt(1200), Blocks.BLACKSTONE.defaultBlockState(), Blocks.MAGMA_BLOCK)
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
        // the meteorite itself, in the middle of the floor
        val rock = deepest.above()
        setTemp(level, s, rock, METEORITE, until)
        s.meteorites += rock.asLong()
        smoking += Smoker(Vec3(c.x + 0.5, rock.y + 1.0, c.z + 0.5), now + 20L * 90)
        val near = watchers(level, at, 220.0)
        tell(near, "☄ A meteor crashed into the valley! There's a meteorite in the crater: mine it before the ground heals over.", ChatFormatting.GOLD)
        s.logEvent("A meteor crashed into the valley.")
        Sanctuaries.data(level).setDirty()
        // residents nearby come over to look
        val rt = Residents.runtimeOrNull(s.id) ?: return
        for (lr in rt.live.values) {
            if (lr.leaving || lr.cave || lr.napping || lr.followParents != null || now < lr.busyUntil) continue
            if (lr.entity.distanceToSqr(at) > 40.0 * 40.0 || r.nextInt(2) == 0) continue
            lr.busyUntil = now + 20L * 40
            lr.waypoints.clear()
            Residents.walkTo(lr.entity, c.offset(r.nextInt(11) - 5, 1, r.nextInt(11) - 5), 0.7f, 3)
        }
    }

    /** Mining a meteorite. True when this was one (it's handled here, the normal break is stopped). */
    fun onBreak(level: ServerLevel, player: ServerPlayer, pos: BlockPos): Boolean {
        val s = Sanctuaries.at(level, pos) ?: return false
        if (!s.meteorites.remove(pos.asLong())) return false
        // (the hole stays until the crater heals: it goes back with the rest)
        level.setBlock(pos, Blocks.AIR.defaultBlockState(), QUIET)
        level.playSound(null, pos, SoundEvents.ANCIENT_DEBRIS_BREAK, SoundSource.BLOCKS, 1f, 0.8f)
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

    /** A piece of the aurora's curtain: a panel of light hung at a spot, swaying about it. */
    private class Panel(val x: Double, val y: Double, val z: Double, val phase: Double, val argb: Int, val w: Float, val h: Float, val appearAt: Long) { var e: Display.TextDisplay? = null }
    private class Aurora(val s: UUID, val panels: List<Panel>, val start: Long, val end: Long)
    private val auroras = HashMap<UUID, Aurora>()

    fun auroraOn(s: Sanctuary) = s.id in auroras

    /** Hangs an aurora over the snowy peak for [ticks]. Returns why not, or null. */
    fun aurora(level: ServerLevel, s: Sanctuary, ticks: Long): String? {
        if (s.id in auroras) return "There's already an aurora."
        val peak = BiomeDresser.peakOf(s, "ice") ?: return "This sanctuary has no snowy peak (the Ice habitat isn't unlocked)."
        val (px, pz) = peak
        val top = if (level.hasChunk(px.toInt() shr 4, pz.toInt() shr 4)) level.getHeight(Heightmap.Types.MOTION_BLOCKING, px.toInt(), pz.toInt()) else 120
        val sky = max(top + 34.0, 150.0)
        val now = time(level)
        val r = level.random
        val panels = ArrayList<Panel>()
        // two or three bands, each a long wavy curtain: green at the foot, then teal, violet fading out at the top
        val bands = 2 + r.nextInt(2)
        for (b in 0 until bands) {
            val a0 = r.nextDouble() * Math.PI * 2
            val span = 1.3 + r.nextDouble() * 0.8
            val d0 = 40.0 + b * 16 + r.nextDouble() * 10
            val y0 = sky + b * 6 + r.nextDouble() * 6
            val steps = 22
            for (i in 0 until steps) {
                val u = i / (steps - 1.0)
                val a = a0 + span * u
                val d = d0 + sin(u * Math.PI * 2.2 + b) * 12
                val x = px + cos(a) * d
                val z = pz + sin(a) * d
                val y = y0 + sin(u * Math.PI * 3 + b * 1.7) * 5
                // fainter at the band's two ends
                val fade = sin(u * Math.PI).coerceIn(0.25, 1.0)
                val ph = u * 9 + b * 2.1
                val appear = now + i * 5L + b * 30L
                panels += Panel(x, y, z, ph, argb((0x70 * fade).toInt(), 0x40, 0xFF, 0x9A), 6f, 9f, appear)
                panels += Panel(x, y + 9, z, ph + 0.4, argb((0x50 * fade).toInt(), 0x30, 0xE0, 0xE8), 6f, 9f, appear + 2)
                panels += Panel(x, y + 18, z, ph + 0.8, argb((0x34 * fade).toInt(), 0xA0, 0x60, 0xFF), 6f, 11f, appear + 4)
            }
        }
        auroras[s.id] = Aurora(s.id, panels, now, now + ticks)
        return null
    }

    private fun argb(a: Int, r: Int, g: Int, b: Int) = (a.coerceIn(0, 255) shl 24) or (r shl 16) or (g shl 8) or b

    fun endAurora(s: Sanctuary) { auroras[s.id]?.let { a -> a.panels.forEach { remove(it.e); it.e = null } }; auroras.remove(s.id) }

    private fun auroras(level: ServerLevel, now: Long) {
        if (auroras.isEmpty()) return
        val ended = ArrayList<UUID>()
        for (a in auroras.values) {
            val leaving = now >= a.end
            var alive = 0
            for ((i, p) in a.panels.withIndex()) {
                // at the end the curtain goes the way it came, piece by piece
                if (leaving) {
                    if (p.e != null && now >= a.end + i / 3) { remove(p.e); p.e = null }
                    if (p.e != null) alive++
                    continue
                }
                if (p.e == null && now >= p.appearAt) {
                    p.e = lightPanel(level, Vec3(p.x, p.y, p.z), p.argb, p.w, p.h, 20)
                }
                val e = p.e ?: continue
                alive++
                // the curtain ripples: each piece sways up and down and drifts a little, out of step with the next
                if ((now + i) % 20L == 0L) {
                    val t = now / 20.0
                    e.setPos(p.x + sin(t * 0.21 + p.phase) * 1.8, p.y + sin(t * 0.33 + p.phase) * 2.5, p.z + cos(t * 0.17 + p.phase * 1.3) * 1.8)
                }
            }
            if (!leaving && now % 10L == 0L) {
                // a few sparkles drifting under it
                val p = a.panels[level.random.nextInt(a.panels.size)]
                particles(level, Vec3(p.x, p.y - 2, p.z), ParticleTypes.END_ROD, 2, 3.0, 2.0, 3.0, 0.01, 260.0)
            }
            if (leaving && alive == 0) ended += a.s
        }
        ended.forEach { auroras.remove(it) }
    }

    // ------------------------------------------------------------------ meteor showers

    private class Shower(val s: UUID, val end: Long, val dirX: Double, val dirZ: Double, var landings: Int, val landAt: Long)
    private val showers = HashMap<UUID, Shower>()

    fun showerOn(s: Sanctuary) = s.id in showers

    /** Glowing rocks streak across the sky for [ticks]; one may come down. */
    fun shower(level: ServerLevel, s: Sanctuary, ticks: Long, landing: Boolean) {
        val a = level.random.nextDouble() * Math.PI * 2
        val now = time(level)
        showers[s.id] = Shower(s.id, now + ticks, cos(a), sin(a), if (landing) 1 else 0, now + (ticks * (0.25 + level.random.nextDouble() * 0.4)).toLong())
    }

    fun endShower(s: Sanctuary) { showers.remove(s.id) }

    private fun showers(level: ServerLevel, now: Long) {
        if (showers.isEmpty()) return
        val data = Sanctuaries.data(level)
        val ended = ArrayList<UUID>()
        for (sh in showers.values) {
            val s = data.sanctuaries[sh.s] ?: run { ended += sh.s; null } ?: continue
            if (now >= sh.end) { ended += sh.s; continue }
            val here = level.players().filter { Sanctuaries.at(level, it.blockPosition())?.id == s.id }
            if (here.isEmpty()) continue
            if (sh.landings > 0 && now >= sh.landAt) { sh.landings--; meteor(level, s, here.random()) }
            if (level.random.nextInt(4) != 0) continue
            // a streak, all of them from the same part of the sky
            val p = here.random()
            val r = level.random
            val start = Vec3(p.x + (r.nextDouble() - 0.5) * 140 - sh.dirX * 50, p.y + 70 + r.nextDouble() * 30, p.z + (r.nextDouble() - 0.5) * 140 - sh.dirZ * 50)
            val speed = 2.5 + r.nextDouble() * 1.5
            val vel = Vec3(sh.dirX * speed + (r.nextDouble() - 0.5) * 0.6, -0.9 - r.nextDouble() * 0.6, sh.dirZ * speed + (r.nextDouble() - 0.5) * 0.6)
            val state = if (r.nextInt(4) == 0) Blocks.SHROOMLIGHT.defaultBlockState() else Blocks.SEA_LANTERN.defaultBlockState()
            val disp = blockDisplay(level, start, state, 0.35f + r.nextFloat() * 0.3f, 1) ?: continue
            flying += Flyer(s.id, disp, start, vel, 0.0, 18 + r.nextInt(14), false,
                trail = { lvl, q ->
                    particles(lvl, q, ParticleTypes.END_ROD, 3, 0.15, 0.15, 0.15, 0.0, 260.0)
                    if (lvl.random.nextInt(3) == 0) particles(lvl, q, ParticleTypes.FIREWORK, 1, 0.1, 0.1, 0.1, 0.02, 260.0)
                },
                land = null)
        }
        ended.forEach { showers.remove(it) }
    }

    // ------------------------------------------------------------------ cleaning up

    /** Stops what's going on in a sanctuary (what it changed still heals on time). */
    fun stop(s: Sanctuary) {
        eruptions.remove(s.id)
        endAurora(s)
        showers.remove(s.id)
        flying.filter { it.s == s.id }.forEach { remove(it.e); flying.remove(it) }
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
        auroras.values.forEach { a -> a.panels.forEach { remove(it.e); it.e = null } }; auroras.clear()
        eruptions.clear(); showers.clear(); smoking.clear(); cools.clear()
        ours.clear()
    }
}
