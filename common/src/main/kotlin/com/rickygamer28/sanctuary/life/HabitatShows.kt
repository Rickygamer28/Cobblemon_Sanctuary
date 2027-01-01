package com.rickygamer28.sanctuary.life

import com.rickygamer28.sanctuary.CobblemonSanctuary
import com.rickygamer28.sanctuary.Sanctuaries
import com.rickygamer28.sanctuary.SanctuaryDimension
import com.rickygamer28.sanctuary.data.Sanctuary
import com.rickygamer28.sanctuary.life.Spectacles.fx
import com.rickygamer28.sanctuary.life.Spectacles.tag
import com.rickygamer28.sanctuary.life.Spectacles.time
import com.rickygamer28.sanctuary.world.BiomeDresser
import com.rickygamer28.sanctuary.world.HabitatUpgrades
import com.rickygamer28.sanctuary.world.TownBuildings
import com.rickygamer28.sanctuary.world.TypeLogic
import com.rickygamer28.sanctuary.world.ZoneLayout
import net.minecraft.ChatFormatting
import net.minecraft.core.BlockPos
import net.minecraft.core.registries.Registries
import net.minecraft.resources.ResourceKey
import net.minecraft.resources.ResourceLocation
import net.minecraft.server.level.ServerLevel
import net.minecraft.server.level.ServerPlayer
import net.minecraft.sounds.SoundEvents
import net.minecraft.sounds.SoundSource
import net.minecraft.world.effect.MobEffectInstance
import net.minecraft.world.effect.MobEffects
import net.minecraft.world.level.block.Blocks
import net.minecraft.world.level.block.entity.BrushableBlockEntity
import net.minecraft.world.level.levelgen.Heightmap
import net.minecraft.world.phys.Vec3
import java.util.UUID
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Four more of the valley's big events, made like the others (blocks changed here and put back later, the look drawn
 * by the clients in client.SkyFx):
 *  - a sandstorm rolls over the desert as a wall of sand, fills the air while it passes, and uncovers buried finds;
 *  - geysers burst near the volcano: the ground bubbles and steams, then a column of water shoots up and throws
 *    anyone standing on the vent high into the air;
 *  - a thunderstorm gathers over the power plant, and its lightning strikes only the pylons, lighting their bulbs
 *    and arcing along the cables;
 *  - fireflies gather in swarms in the forest and the swamp at night, drifting between the trees.
 */
object HabitatShows {
    private fun hb(s: Sanctuary, zone: String) = s.habitats[zone]
    private fun types(r: LiveResident) = runCatching { TypeLogic.currentTypes(r.pokemon) }.getOrDefault(emptyList())
    private fun free(r: LiveResident, now: Long) = !r.leaving && !r.cave && !r.napping && r.followParents == null && now >= r.busyUntil

    private fun gather(level: ServerLevel, s: Sanctuary, zone: String, type: String, n: Int, stay: Long) {
        val rt = Residents.runtimeOrNull(s.id) ?: return
        val now = time(level)
        Migrations.gather(level, s, rt.live.values.filter { free(it, now) && type in types(it) }.shuffled().take(n), zone, now, stay)
    }

    private fun inSanctuary(level: ServerLevel, s: Sanctuary) = level.players().filter { Sanctuaries.at(level, it.blockPosition())?.id == s.id }

    // ------------------------------------------------------------------ what's going on

    private class Show(val kind: String, val s: UUID, val start: Long, val end: Long, val msg: CompoundTagMaker) {
        val key get() = "$kind:$s"
    }
    private fun interface CompoundTagMaker { fun make(): net.minecraft.nbt.CompoundTag }
    private val shows = HashMap<String, Show>()

    fun on(s: Sanctuary, kind: String) = "$kind:${s.id}" in shows

    // ------------------------------------------------------------------ the sandstorm

    /** A sandstorm rolls over the desert. Returns why not, or null. */
    fun sandstorm(level: ServerLevel, s: Sanctuary): String? {
        if (on(s, "sandstorm")) return "There's already a sandstorm."
        val h = hb(s, "ground") ?: return "This sanctuary has no desert (the Ground habitat isn't unlocked)."
        val now = time(level)
        val a = level.random.nextDouble() * Math.PI * 2
        val ext = max(h.radial, h.along) * 1.05
        // where the desert is (the storm stays inside it)
        val mask = zoneMask(s, h, "ground", ext)
        val show = Show("sandstorm", s.id, now, now + DURATION_SAND, CompoundTagMaker {
            tag("sandstorm") {
                mask(this)
                putDouble("x", h.x.toDouble()); putDouble("z", h.z.toDouble()); putDouble("ext", ext)
                putDouble("dx", cos(a)); putDouble("dz", sin(a)); putLong("start", now); putLong("end", now + DURATION_SAND)
            }
        })
        start(show)
        val near = Spectacles.viewers(level, Vec3(h.x.toDouble(), 80.0, h.z.toDouble()), ext + 160)
        Spectacles.tell(near, "🌪 A sandstorm is rolling in over the ${Residents.zoneName("ground")}! Take cover, or brave it: it may uncover buried finds.", ChatFormatting.GOLD)
        s.logEvent("A sandstorm swept over the ${Residents.zoneName("ground")}.")
        gather(level, s, "ground", "ground", 6, DURATION_SAND)
        return null
    }

    private const val DURATION_SAND = 20L * 150

    /**
     * Where a habitat is, in 4-block cells over a square round it, for the client to keep an effect inside (written
     * into the message as "mask", "mx", "mz", "mn", "mc").
     */
    private fun zoneMask(s: Sanctuary, h: ZoneLayout.Habitat, zone: String, ext: Double): (net.minecraft.nbt.CompoundTag) -> Unit {
        val cell = 4
        val n = ((ext * 2.4) / cell).toInt().coerceIn(8, 160)
        val x0 = h.x - n * cell / 2; val z0 = h.z - n * cell / 2
        val mask = ByteArray((n * n + 7) / 8)
        for (i in 0 until n) for (j in 0 until n) {
            if (ZoneLayout.locate(s, x0 + i * cell + cell / 2, z0 + j * cell + cell / 2)?.zone == zone) { val b = j * n + i; mask[b shr 3] = (mask[b shr 3].toInt() or (1 shl (b and 7))).toByte() }
        }
        return { t -> t.putByteArray("mask", mask); t.putInt("mx", x0); t.putInt("mz", z0); t.putInt("mn", n); t.putInt("mc", cell) }
    }

    /** When the storm has passed: a few finds lie half-uncovered in the sand (brush them, like a dig spot). */
    private fun uncover(level: ServerLevel, s: Sanctuary) {
        val h = hb(s, "ground") ?: return
        val loot = ResourceKey.create(Registries.LOOT_TABLE, ResourceLocation.fromNamespaceAndPath("cobblemon_sanctuary", "archaeology/dig_spot"))
        var made = 0
        val want = 3 + level.random.nextInt(3)
        repeat(60) {
            if (made >= want || s.digs.size >= 8) return@repeat
            val (x, z) = ZoneLayout.randomPoint(s, "ground", level.random) ?: return@repeat
            if (!level.hasChunk(x shr 4, z shr 4) || !Spectacles.clearOfProps(s, x, z, 4)) return@repeat
            if (com.rickygamer28.sanctuary.world.Landmarks.near(s, x, z)) return@repeat
            val p = BlockPos(x, level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, x, z) - 1, z)
            val st = level.getBlockState(p)
            if (!(st.`is`(Blocks.SAND) || st.`is`(Blocks.RED_SAND)) || !level.getBlockState(p.above()).isAir) return@repeat
            level.setBlock(p, Blocks.SUSPICIOUS_SAND.defaultBlockState(), 3)
            (level.getBlockEntity(p) as? BrushableBlockEntity)?.setLootTable(loot, level.random.nextLong())
            s.digs[p.asLong()] = time(level)
            made++
        }
        if (made > 0) {
            Spectacles.tell(Spectacles.viewers(level, Vec3(h.x.toDouble(), 80.0, h.z.toDouble()), max(h.radial, h.along) + 160),
                "The sandstorm has passed, and uncovered $made buried finds in the ${Residents.zoneName("ground")}! Look for the sparkling sand and brush it.", ChatFormatting.YELLOW)
            Sanctuaries.data(level).setDirty()
        }
    }

    // ------------------------------------------------------------------ geysers

    private class Vent(val top: BlockPos, val burst: Long, val height: Double) { var launched = false }
    private val vents = HashMap<UUID, MutableList<Vent>>()

    /** The geysers near the volcano burst, one after another. Returns why not, or null. */
    fun geysers(level: ServerLevel, s: Sanctuary): String? {
        if (vents[s.id]?.isNotEmpty() == true) return "The geysers are already going."
        val h = hb(s, "fire") ?: return "This sanctuary has no volcano (the Fire habitat isn't unlocked)."
        val peak = BiomeDresser.peakOf(s, "fire") ?: (h.x.toDouble() to h.z.toDouble())
        val big = kotlin.math.min(kotlin.math.min(h.radial, h.along), 80.0)
        val now = time(level)
        val r = level.random
        val tops = ArrayList<BlockPos>()
        // the hot spring is one (if it's there), the rest open flat ground on the volcano's lower slopes
        s.landmarks[TownBuildings.PREFIX + "spring"]?.takeIf { it != com.rickygamer28.sanctuary.world.Landmarks.NONE }?.let { BlockPos.of(it) }?.let { c ->
            if (level.hasChunk(c.x shr 4, c.z shr 4)) tops += BlockPos(c.x, level.getHeight(Heightmap.Types.MOTION_BLOCKING, c.x, c.z) - 1, c.z)
        }
        for (i in 0 until 80) {
            if (tops.size >= 4) break
            val a = r.nextDouble() * Math.PI * 2
            val d = big * (0.6 + r.nextDouble() * 0.5)
            val x = (peak.first + cos(a) * d).toInt(); val z = (peak.second + sin(a) * d).toInt()
            if (ZoneLayout.locate(s, x, z)?.zone != "fire" || !Spectacles.clearOfProps(s, x, z, 5)) continue
            if (tops.any { hypot((it.x - x).toDouble(), (it.z - z).toDouble()) < 10 }) continue
            val g = Spectacles.ground(level, s, x, z) ?: continue
            var flat = true
            for ((dx, dz) in listOf(1 to 0, -1 to 0, 0 to 1, 0 to -1)) {
                val n = Spectacles.ground(level, s, x + dx, z + dz)
                if (n == null || abs(n.y - g.y) > 0) flat = false
            }
            if (!flat || !level.canSeeSky(g.above())) continue
            tops += g
        }
        if (tops.isEmpty()) return "Couldn't find room for the geysers on the volcano."
        val until = now + 20L * 60 * 10
        val list = ArrayList<Vent>()
        for ((i, t) in tops.withIndex()) {
            val spring = i == 0 && s.landmarks.containsKey(TownBuildings.PREFIX + "spring") && level.getBlockState(t).fluidState.isEmpty.not()
            if (!spring) {
                // the vent: a pool of hot water in a crust of mineral deposits
                Spectacles.clearAbove(level, s, t, until)
                Spectacles.setTemp(level, s, t, Blocks.WATER.defaultBlockState(), until)
                for ((dx, dz) in listOf(1 to 0, -1 to 0, 0 to 1, 0 to -1, 1 to 1, -1 to -1, 1 to -1, -1 to 1)) {
                    val q = t.offset(dx, 0, dz)
                    if (Spectacles.ground(level, s, q.x, q.z)?.y != t.y) continue
                    Spectacles.clearAbove(level, s, q, until)
                    Spectacles.setTemp(level, s, q, (if (abs(dx) + abs(dz) == 2 && r.nextBoolean()) Blocks.SMOOTH_BASALT else Blocks.CALCITE).defaultBlockState(), until)
                }
            }
            list += Vent(t, now + 60 + i * (20L * 14) + r.nextInt(100), 18.0 + r.nextDouble() * 12)
        }
        vents[s.id] = list
        val near = Spectacles.viewers(level, Vec3(peak.first, 80.0, peak.second), 260.0)
        Spectacles.tell(near, "💨 The ground near the volcano is hissing and bubbling: the geysers are about to blow! Stand on a vent for a ride.", ChatFormatting.GOLD)
        s.logEvent("The geysers by the volcano burst.")
        gather(level, s, "fire", "water", 6, 20L * 90)
        return null
    }

    private const val GEYSER_PRE = 60L
    private const val GEYSER_BURST = 170L

    private fun geysersTick(level: ServerLevel, now: Long) {
        if (vents.isEmpty()) return
        val done = ArrayList<UUID>()
        for ((id, list) in vents) {
            for (v in list) {
                val age = now - (v.burst - GEYSER_PRE)
                val c = Vec3(v.top.x + 0.5, v.top.y + 1.0, v.top.z + 0.5)
                if (age == 0L) {
                    fx(Spectacles.viewers(level, c, 260.0), tag("geyser") {
                        putDouble("x", c.x); putDouble("y", c.y - 0.1); putDouble("z", c.z)
                        putLong("start", now); putLong("pre", GEYSER_PRE); putLong("dur", GEYSER_BURST); putDouble("h", v.height)
                    })
                }
                if (age in 0 until GEYSER_PRE && age % 10L == 0L) level.playSound(null, v.top, SoundEvents.BUBBLE_COLUMN_UPWARDS_AMBIENT, SoundSource.AMBIENT, 2.5f, 0.6f)
                if (age == GEYSER_PRE) {
                    level.playSound(null, v.top, SoundEvents.GENERIC_EXPLODE.value(), SoundSource.AMBIENT, 2.5f, 1.7f)
                    level.playSound(null, v.top, SoundEvents.GENERIC_SPLASH, SoundSource.AMBIENT, 4f, 0.6f)
                }
                if (age in GEYSER_PRE until GEYSER_PRE + GEYSER_BURST) {
                    if (age % 12L == 0L) level.playSound(null, v.top, SoundEvents.FIRE_EXTINGUISH, SoundSource.AMBIENT, 2.5f, 0.5f)
                    if (age % 8L == 0L) level.playSound(null, v.top, SoundEvents.WATER_AMBIENT, SoundSource.AMBIENT, 3f, 1.4f)
                    // anyone standing on the vent goes up with it (and floats down gently)
                    for (p in level.players()) {
                        if (abs(p.x - c.x) > 1.4 || abs(p.z - c.z) > 1.4 || p.y < c.y - 1 || p.y > c.y + 3) continue
                        p.addEffect(MobEffectInstance(MobEffects.SLOW_FALLING, 20 * 8, 0, true, false))
                        p.setDeltaMovement(p.deltaMovement.x * 0.3, 1.9, p.deltaMovement.z * 0.3)
                        p.hurtMarked = true
                        if (!v.launched) { v.launched = true; p.displayClientMessage(net.minecraft.network.chat.Component.literal("Whoosh!").withStyle(ChatFormatting.AQUA), true) }
                    }
                }
            }
            if (list.all { now > it.burst + GEYSER_BURST + 20 }) done += id
        }
        done.forEach { vents.remove(it) }
    }

    // ------------------------------------------------------------------ the thunderstorm

    private class Storm(val s: UUID, val rods: List<BlockPos>, val cloud: Double, val start: Long, val end: Long) { var next = 0L }
    private val storms = HashMap<UUID, Storm>()

    /** The lightning rods at the power plant (on its pylons, towers and huts). */
    private fun rods(level: ServerLevel, s: Sanctuary): List<BlockPos> {
        val out = LinkedHashSet<BlockPos>()
        for ((key, p) in s.habitatPieces) {
            if (!key.contains("electric")) continue
            for (i in p.blocks.indices) if (p.placed[i] == "minecraft:lightning_rod") out += BlockPos.of(p.blocks[i])
        }
        // the power plant's own landmarks: looked for round each one
        for ((_, packed) in s.landmarks) {
            if (packed == com.rickygamer28.sanctuary.world.Landmarks.NONE) continue
            val c = BlockPos.of(packed)
            if (ZoneLayout.locate(s, c.x, c.z)?.zone != "electric" || !level.hasChunk(c.x shr 4, c.z shr 4)) continue
            for (dx in -10..10) for (dz in -10..10) {
                val x = c.x + dx; val z = c.z + dz
                if (!level.hasChunk(x shr 4, z shr 4)) continue
                val top = level.getHeight(Heightmap.Types.MOTION_BLOCKING, x, z)
                for (y in top - 6..top) {
                    val q = BlockPos(x, y, z)
                    val st = level.getBlockState(q)
                    if (st.`is`(Blocks.LIGHTNING_ROD) && st.getValue(net.minecraft.world.level.block.LightningRodBlock.FACING) == net.minecraft.core.Direction.UP) out += q
                }
            }
        }
        return out.filter { level.getBlockState(it).`is`(Blocks.LIGHTNING_ROD) }
    }

    /** A thunderstorm over the power plant, striking only its pylons. Returns why not, or null. */
    fun thunderstorm(level: ServerLevel, s: Sanctuary): String? {
        if (s.id in storms) return "There's already a thunderstorm."
        val h = hb(s, "electric") ?: return "This sanctuary has no power plant (the Electric habitat isn't unlocked)."
        val rods = rods(level, s)
        if (rods.isEmpty()) return "The power plant has no pylons or lightning rods for it to strike yet."
        val now = time(level)
        val cloud = max(rods.maxOf { it.y } + 26.0, 120.0)
        val ext = max(h.radial, h.along) * 0.9
        val st = Storm(s.id, rods, cloud, now, now + DURATION_STORM)
        st.next = now + 100
        storms[s.id] = st
        start(Show("storm", s.id, now, now + DURATION_STORM, CompoundTagMaker {
            tag("storm") {
                putDouble("x", h.x.toDouble()); putDouble("z", h.z.toDouble()); putDouble("ext", ext); putDouble("y", cloud)
                putLong("start", now); putLong("end", now + DURATION_STORM)
            }
        }))
        val near = Spectacles.viewers(level, Vec3(h.x.toDouble(), cloud, h.z.toDouble()), ext + 200)
        Spectacles.tell(near, "⚡ A thunderstorm is gathering over the ${Residents.zoneName("electric")}! Its lightning goes for the pylons.", ChatFormatting.YELLOW)
        s.logEvent("A thunderstorm struck the pylons of the ${Residents.zoneName("electric")}.")
        gather(level, s, "electric", "electric", 8, DURATION_STORM)
        return null
    }

    private const val DURATION_STORM = 20L * 120

    private fun stormsTick(level: ServerLevel, now: Long) {
        if (storms.isEmpty()) return
        val data = Sanctuaries.data(level)
        val ended = ArrayList<UUID>()
        for (st in storms.values) {
            val s = data.sanctuaries[st.s]
            if (s == null || now > st.end) { ended += st.s; continue }
            if (now % 70L == 0L) for (p in Spectacles.viewers(level, Vec3(st.rods[0].x + 0.0, st.cloud, st.rods[0].z + 0.0), 220.0))
                level.playSound(null, p.blockPosition().above(20), SoundEvents.LIGHTNING_BOLT_THUNDER, SoundSource.WEATHER, 0.6f, 0.6f + level.random.nextFloat() * 0.2f)
            if (now < st.next || now > st.end - 100) continue
            st.next = now + 30 + level.random.nextInt(70)
            val rod = st.rods[level.random.nextInt(st.rods.size)]
            if (!level.getBlockState(rod).`is`(Blocks.LIGHTNING_ROD)) continue
            val tip = Vec3(rod.x + 0.5, rod.y + 1.0, rod.z + 0.5)
            val viewers = Spectacles.viewers(level, tip, 300.0)
            fx(viewers, tag("strike") { putDouble("x", tip.x); putDouble("y", tip.y); putDouble("z", tip.z); putDouble("cloud", st.cloud) })
            level.playSound(null, rod, SoundEvents.LIGHTNING_BOLT_THUNDER, SoundSource.WEATHER, 10f, 0.8f + level.random.nextFloat() * 0.2f)
            level.playSound(null, rod, SoundEvents.LIGHTNING_BOLT_IMPACT, SoundSource.WEATHER, 3f, 0.9f)
            // the rod lights up for a moment (vanilla does that for real lightning), the pylons' bulbs come on
            runCatching { (level.getBlockState(rod).block as? net.minecraft.world.level.block.LightningRodBlock)?.onLightningStrike(level.getBlockState(rod), level, rod) }
            runCatching {
                for (k in listOf("f:electric:pylons", "f:electric:lightning_tower"))
                    s.habitatPieces[k]?.spots?.forEach { sp -> if (BlockPos.of(sp).distSqr(rod) < 20.0 * 20.0) HabitatUpgrades.powerUp(level, s, BlockPos.of(sp)) }
            }
            // and it runs along the cables to the next pylon
            val other = st.rods.filter { it != rod && it.distSqr(rod) < 18.0 * 18.0 }.minByOrNull { it.distSqr(rod) }
            if (other != null && level.random.nextInt(3) != 0) {
                fx(viewers, tag("arc") {
                    putDouble("ax", tip.x); putDouble("ay", tip.y - 0.5); putDouble("az", tip.z)
                    putDouble("bx", other.x + 0.5); putDouble("by", other.y + 0.5); putDouble("bz", other.z + 0.5)
                })
                level.playSound(null, other, SoundEvents.LIGHTNING_BOLT_IMPACT, SoundSource.WEATHER, 1.5f, 1.6f)
            }
            // Electric types near it are thrilled
            val rt = Residents.runtimeOrNull(s.id) ?: continue
            for (lr in rt.live.values) {
                if (lr.entity.distanceToSqr(tip) > 24.0 * 24.0 || "electric" !in types(lr)) continue
                level.sendParticles(net.minecraft.core.particles.ParticleTypes.ELECTRIC_SPARK, lr.entity.x, lr.entity.y + lr.entity.bbHeight, lr.entity.z, 8, 0.3, 0.3, 0.3, 0.1)
            }
        }
        ended.forEach { storms.remove(it) }
    }

    // ------------------------------------------------------------------ fireflies

    /** Fireflies swarm in the forest or the swamp for a few minutes. Returns why not, or null. */
    fun fireflies(level: ServerLevel, s: Sanctuary, zone: String? = null): String? {
        val z = zone ?: listOf("grass", "poison").filter { it in s.unlocked && it in s.habitats }.randomOrNull()
            ?: return "This sanctuary has no forest or swamp yet."
        if (on(s, "fireflies")) return "The fireflies are already out."
        val h = hb(s, z) ?: return "That habitat isn't there."
        val now = time(level)
        val ext = max(h.radial, h.along) * 1.05
        val swamp = z == "poison"
        val mask = zoneMask(s, h, z, ext)
        val seed = level.random.nextLong()
        start(Show("fireflies", s.id, now, now + DURATION_FLIES, CompoundTagMaker {
            tag("fireflies") {
                mask(this); putLong("seed", seed)
                putDouble("x", h.x.toDouble()); putDouble("z", h.z.toDouble()); putDouble("ext", ext)
                putLong("start", now); putLong("end", now + DURATION_FLIES); putBoolean("swamp", swamp)
            }
        }))
        val near = Spectacles.viewers(level, Vec3(h.x.toDouble(), 80.0, h.z.toDouble()), ext + 120)
        Spectacles.tell(near, "✨ Fireflies are swarming in the ${Residents.zoneName(z)}!", ChatFormatting.GREEN)
        s.logEvent("Fireflies swarmed in the ${Residents.zoneName(z)}.")
        gather(level, s, z, "bug", 6, DURATION_FLIES)
        return null
    }

    private const val DURATION_FLIES = 20L * 180

    // ------------------------------------------------------------------ running them

    private fun start(show: Show) {
        shows[show.key] = show
        Spectacles.told.remove(show.key)
    }

    fun tick(level: ServerLevel, now: Long) {
        runCatching { geysersTick(level, now) }.onFailure { CobblemonSanctuary.LOGGER.warn("Sanctuary: geysers failed", it); vents.clear() }
        runCatching { stormsTick(level, now) }.onFailure { CobblemonSanctuary.LOGGER.warn("Sanctuary: thunderstorm failed", it); storms.clear() }
        if (shows.isEmpty()) return
        val data = Sanctuaries.data(level)
        val ended = ArrayList<Show>()
        for (sh in shows.values) {
            val s = data.sanctuaries[sh.s]
            if (s == null || now >= sh.end) { ended += sh; continue }
            // those who come into the sanctuary while it's on see it too
            if (now % 20L == 0L) {
                val seen = Spectacles.told.getOrPut(sh.key) { HashSet() }
                val fresh = inSanctuary(level, s).filter { it.uuid !in seen }
                if (fresh.isNotEmpty()) { fx(fresh, sh.msg.make()); fresh.forEach { seen += it.uuid } }
            }
        }
        for (sh in ended) {
            shows.remove(sh.key)
            Spectacles.told.remove(sh.key)
            val s = data.sanctuaries[sh.s] ?: continue
            if (sh.kind == "sandstorm") runCatching { uncover(level, s) }
        }
    }

    /** Stops them all in a sanctuary (what they changed still heals on time). */
    fun stop(s: Sanctuary) {
        shows.keys.filter { it.endsWith(":${s.id}") }.forEach { shows.remove(it); Spectacles.told.remove(it) }
        vents.remove(s.id); storms.remove(s.id)
    }

    fun clearAll() { shows.clear(); vents.clear(); storms.clear() }

    // ------------------------------------------------------------------ when they happen on their own

    private val rolled = HashMap<String, Int>()

    /** Once a second, per sanctuary with players in it: now and then, at the right time of day, one of these starts. */
    fun schedule(level: ServerLevel, s: Sanctuary, players: List<ServerPlayer>) {
        if (players.isEmpty()) return
        val t = level.dayTime % 24000L
        val day = (level.dayTime / 24000L).toInt()
        fun once(kind: String, from: Long, to: Long, chance: Int, zone: String, go: () -> Unit) {
            if (t !in from..to || zone !in s.unlocked) return
            // (unless the valley's owner turned it off)
            if (!com.rickygamer28.sanctuary.ui.ValleyOptions.showOn(s, kind.substringBefore('-'))) return
            val key = "$kind:${s.id}"
            if (rolled[key] == day) return
            val h = s.habitats[zone] ?: return
            // someone has to be near enough to see it
            if (players.none { hypot(it.x - h.x, it.z - h.z) < max(h.radial, h.along) + 120 }) return
            rolled[key] = day
            if (level.random.nextInt(chance) == 0) go()
        }
        once("sandstorm", 6000, 10000, 5, "ground") { sandstorm(level, s) }
        once("geysers", 1000, 4500, 4, "fire") { geysers(level, s) }
        once("storm", 11000, 13200, 4, "electric") { thunderstorm(level, s) }
        once("fireflies-grass", 13800, 21000, 2, "grass") { fireflies(level, s, "grass") }
        once("fireflies-poison", 13800, 21000, 3, "poison") { if (!on(s, "fireflies")) fireflies(level, s, "poison") }
    }
}
