package com.rickygamer28.sanctuary.life

import com.cobblemon.mod.common.entity.pokemon.PokemonEntity
import com.rickygamer28.sanctuary.CobblemonSanctuary
import com.rickygamer28.sanctuary.Sanctuaries
import com.rickygamer28.sanctuary.data.Sanctuary
import com.rickygamer28.sanctuary.life.Spectacles.fx
import com.rickygamer28.sanctuary.life.Spectacles.tag
import com.rickygamer28.sanctuary.life.Spectacles.time
import com.rickygamer28.sanctuary.world.BiomeDresser
import com.rickygamer28.sanctuary.world.Landmarks
import com.rickygamer28.sanctuary.world.TypeLogic
import com.rickygamer28.sanctuary.world.ZoneLayout
import net.minecraft.ChatFormatting
import net.minecraft.core.BlockPos
import net.minecraft.core.registries.BuiltInRegistries
import net.minecraft.nbt.CompoundTag
import net.minecraft.resources.ResourceLocation
import net.minecraft.server.level.ServerLevel
import net.minecraft.server.level.ServerPlayer
import net.minecraft.sounds.SoundEvents
import net.minecraft.sounds.SoundSource
import net.minecraft.tags.BlockTags
import net.minecraft.world.entity.item.ItemEntity
import net.minecraft.world.item.Item
import net.minecraft.world.item.ItemStack
import net.minecraft.world.item.Items
import net.minecraft.world.level.block.Blocks
import net.minecraft.world.level.block.state.BlockState
import net.minecraft.world.level.levelgen.Heightmap
import net.minecraft.world.phys.Vec3
import java.util.UUID
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * The rest of the habitats' big events, made like the others (blocks changed here and put back later, the look drawn
 * by the clients in client.ShowsFx):
 *  - lake: a rainstorm over the lake alone, then a rainbow; a whirlpool that pulls in what floats and washes up a find;
 *  - mountains and caves: a rockslide of real boulders (mine them); the cave crystals blooming with light;
 *  - dragon's den: the Dragon types flying circles over the crags, breathing fire; a dragon's hoard glowing at night;
 *  - haunted tower: a parade of will-o'-wisps spiralling up the tower; a spectral fog with shapes drifting in it;
 *  - flower garden: a petal storm swirling up over it; the moonlit bloom on full-moon nights (pick a glowing flower);
 *  - town: fireworks over the plaza (when the Valley Heart grows), and paper lanterns floating up into the night;
 *    with Project Fusion, Helix Night (the fusions gather under a great turning helix of light).
 */
object MoreShows {
    private fun types(r: LiveResident) = runCatching { TypeLogic.currentTypes(r.pokemon) }.getOrDefault(emptyList())
    private fun free(r: LiveResident, now: Long) = !r.leaving && !r.cave && !r.napping && r.followParents == null && now >= r.busyUntil
    private fun item(ns: String, id: String): Item? = BuiltInRegistries.ITEM.get(ResourceLocation.fromNamespaceAndPath(ns, id)).takeIf { it != Items.AIR }

    private fun gather(level: ServerLevel, s: Sanctuary, zone: String, type: String?, n: Int, stay: Long) {
        val rt = Residents.runtimeOrNull(s.id) ?: return
        val now = time(level)
        Migrations.gather(level, s, rt.live.values.filter { free(it, now) && (type == null || type in types(it)) }.shuffled().take(n), zone, now, stay)
    }

    private fun inSanctuary(level: ServerLevel, s: Sanctuary) = level.players().filter { Sanctuaries.at(level, it.blockPosition())?.id == s.id }
    private fun announce(level: ServerLevel, at: Vec3, range: Double, text: String, c: ChatFormatting) = Spectacles.tell(Spectacles.viewers(level, at, range), text, c)
    private fun hubAt(s: Sanctuary) = Vec3(s.center.x + 0.5, s.center.y.toDouble(), s.center.z + 0.5)

    /** Where a habitat is, in 4-block cells (for the client to keep an effect inside it). */
    private fun mask(s: Sanctuary, h: ZoneLayout.Habitat, zone: String, ext: Double, t: CompoundTag) {
        val cell = 4
        val n = ((ext * 2.4) / cell).toInt().coerceIn(8, 160)
        val x0 = h.x - n * cell / 2; val z0 = h.z - n * cell / 2
        val m = ByteArray((n * n + 7) / 8)
        for (i in 0 until n) for (j in 0 until n) {
            if (ZoneLayout.locate(s, x0 + i * cell + cell / 2, z0 + j * cell + cell / 2)?.zone == zone) { val b = j * n + i; m[b shr 3] = (m[b shr 3].toInt() or (1 shl (b and 7))).toByte() }
        }
        t.putByteArray("mask", m); t.putInt("mx", x0); t.putInt("mz", z0); t.putInt("mn", n); t.putInt("mc", cell)
    }

    // ------------------------------------------------------------------ long events: told to everyone who comes

    private class Show(val kind: String, val s: UUID, val start: Long, val end: Long, val msg: CompoundTag, val onEnd: ((ServerLevel, Sanctuary) -> Unit)? = null) {
        val key get() = "more:$kind:$s"
    }
    private val shows = HashMap<String, Show>()

    fun on(s: Sanctuary, kind: String) = "more:$kind:${s.id}" in shows

    private fun begin(show: Show) {
        shows[show.key] = show
        Spectacles.told.remove(show.key)
    }

    // ------------------------------------------------------------------ the lake: rainstorm and rainbow

    fun rainstorm(level: ServerLevel, s: Sanctuary): String? {
        if (on(s, "rain")) return "It's already raining over the lake."
        val h = s.habitats["water"] ?: return "This sanctuary has no lake (the Water habitat isn't unlocked)."
        val now = time(level)
        val ext = max(h.radial, h.along) * 1.05
        val surface = if (level.hasChunk(h.x shr 4, h.z shr 4)) level.getHeight(Heightmap.Types.MOTION_BLOCKING, h.x, h.z) else 63
        val rainEnd = now + 20L * 90
        val bowEnd = rainEnd + 20L * 60
        val msg = tag("rain") {
            mask(s, h, "water", ext, this)
            putDouble("x", h.x.toDouble()); putDouble("z", h.z.toDouble()); putDouble("ext", ext)
            putDouble("cloud", surface + 30.0); putDouble("water", surface.toDouble())
            putLong("start", now); putLong("rainEnd", rainEnd); putLong("end", bowEnd)
        }
        begin(Show("rain", s.id, now, bowEnd, msg))
        announce(level, Vec3(h.x.toDouble(), surface.toDouble(), h.z.toDouble()), ext + 160, "🌧 A rain cloud is gathering over the ${Residents.zoneName("water")}! The Water types are out to play in it.", ChatFormatting.AQUA)
        s.logEvent("It rained over the ${Residents.zoneName("water")}, and a rainbow came out after.")
        gather(level, s, "water", "water", 8, 20L * 150)
        return null
    }

    // ------------------------------------------------------------------ the lake: whirlpool

    private class Whirl(val s: UUID, val c: Vec3, val end: Long)
    private val whirls = HashMap<UUID, Whirl>()

    fun whirlpool(level: ServerLevel, s: Sanctuary): String? {
        if (s.id in whirls) return "There's already a whirlpool."
        val h = s.habitats["water"] ?: return "This sanctuary has no lake (the Water habitat isn't unlocked)."
        val r = level.random
        var best: BlockPos? = null
        for (i in 0 until 60) {
            val (x, z) = ZoneLayout.randomPoint(s, "water", r) ?: continue
            if (!level.hasChunk(x shr 4, z shr 4)) continue
            val top = BlockPos(x, level.getHeight(Heightmap.Types.MOTION_BLOCKING, x, z) - 1, z)
            // open water at least three deep, with water all round
            if (!level.getFluidState(top).isSource || !level.getBlockState(top.above()).isAir) continue
            if ((1..3).any { level.getFluidState(top.below(it)).isEmpty }) continue
            if (listOf(4 to 0, -4 to 0, 0 to 4, 0 to -4).any { (dx, dz) -> level.getFluidState(top.offset(dx, 0, dz)).isEmpty }) continue
            best = top; break
        }
        val c = best ?: return "Couldn't find deep enough open water for a whirlpool."
        val now = time(level)
        val at = Vec3(c.x + 0.5, c.y + 0.9, c.z + 0.5)
        val w = Whirl(s.id, at, now + 20L * 60)
        whirls[s.id] = w
        fx(Spectacles.viewers(level, at, 300.0), tag("whirl") { putDouble("x", at.x); putDouble("y", at.y); putDouble("z", at.z); putDouble("r", 11.0); putLong("start", now); putLong("end", w.end) })
        announce(level, at, 220.0, "🌀 A whirlpool is opening in the ${Residents.zoneName("water")}! Anything floating nearby gets pulled in...", ChatFormatting.AQUA)
        s.logEvent("A whirlpool opened in the ${Residents.zoneName("water")}.")
        gather(level, s, "water", "water", 5, 20L * 70)
        return null
    }

    private fun whirlsTick(level: ServerLevel, now: Long) {
        if (whirls.isEmpty()) return
        val data = Sanctuaries.data(level)
        val done = ArrayList<UUID>()
        for (w in whirls.values) {
            val s = data.sanctuaries[w.s]
            if (s == null) { done += w.s; continue }
            if (now % 30L == 0L) level.playSound(null, BlockPos.containing(w.c), SoundEvents.BUBBLE_COLUMN_WHIRLPOOL_AMBIENT, SoundSource.AMBIENT, 3f, 0.6f)
            // what floats nearby is swept round and drawn in
            for (e in level.getEntitiesOfClass(ItemEntity::class.java, net.minecraft.world.phys.AABB(w.c, w.c).inflate(16.0, 4.0, 16.0))) {
                val dx = w.c.x - e.x; val dz = w.c.z - e.z
                val d = sqrt(dx * dx + dz * dz).coerceAtLeast(0.5)
                e.setDeltaMovement(dx / d * 0.06 - dz / d * 0.12, e.deltaMovement.y, dz / d * 0.06 + dx / d * 0.12)
                if (d < 1.2) e.discard()
            }
            if (now >= w.end) {
                done += w.s
                washUp(level, s, w.c)
            }
        }
        done.forEach { whirls.remove(it) }
    }

    /** When the whirlpool calms, it washes something up on the nearest shore (the side someone's watching from). */
    private fun washUp(level: ServerLevel, s: Sanctuary, c: Vec3) {
        val r = level.random
        val watcher = Spectacles.viewers(level, c, 120.0).minByOrNull { it.distanceToSqr(c) }
        val a0 = watcher?.let { kotlin.math.atan2(it.z - c.z, it.x - c.x) } ?: r.nextDouble() * Math.PI * 2
        var shore: BlockPos? = null
        loop@ for (k in 0 until 9) {
            val a = a0 + (if (k % 2 == 0) 1 else -1) * (k / 2) * 0.35
            for (d in 3..48) {
                val x = (c.x + cos(a) * d).toInt(); val z = (c.z + sin(a) * d).toInt()
                if (!level.hasChunk(x shr 4, z shr 4)) break
                val top = BlockPos(x, level.getHeight(Heightmap.Types.MOTION_BLOCKING, x, z) - 1, z)
                if (level.getFluidState(top).isEmpty) { shore = top.above(); break@loop }
            }
        }
        val at = shore ?: return
        val stack = listOfNotNull(
            item("cobblemon", "water_stone")?.let { ItemStack(it) },
            item("cobblemon", "big_pearl")?.let { ItemStack(it) },
            item("cobblemon", "pearl")?.let { ItemStack(it, 1 + r.nextInt(2)) },
            item("cobblemon", "mystic_water")?.let { ItemStack(it) },
        ).let { if (it.isEmpty()) listOf(ItemStack(Items.PRISMARINE_CRYSTALS, 3), ItemStack(Items.NAUTILUS_SHELL)) else it }.random()
        val e = ItemEntity(level, at.x + 0.5, at.y + 0.3, at.z + 0.5, stack)
        e.setGlowingTag(true)
        e.setUnlimitedLifetime()
        level.addFreshEntity(e)
        level.playSound(null, at, SoundEvents.GENERIC_SPLASH, SoundSource.AMBIENT, 2f, 1.2f)
        announce(level, c, 220.0, "The whirlpool calms... and something has washed up on the shore! (It's glowing.)", ChatFormatting.AQUA)
    }

    // ------------------------------------------------------------------ mountains: rockslide

    private class Slide(val s: UUID, val path: List<BlockPos>, val boulders: List<DoubleArray>, val start: Long) { val landed = BooleanArray(boulders.size) }
    private val slides = HashMap<UUID, Slide>()
    private const val SLIDE_SPEED = 0.32
    private const val SLIDE_LEAD = 50L

    fun rockslide(level: ServerLevel, s: Sanctuary): String? {
        if (s.id in slides) return "There's already a rockslide."
        if ("rock" !in s.habitats) return "This sanctuary has no mountains (the Rock habitat isn't unlocked)."
        val r = level.random
        var path: List<BlockPos>? = null
        for (i in 0 until 120) {
            val (x, z) = ZoneLayout.randomPoint(s, "rock", r) ?: continue
            val top = Spectacles.ground(level, s, x, z) ?: continue
            val p = downhill(level, s, top)
            if (p.size >= 12 && p.first().y - p.last().y >= 8) { path = p; break }
        }
        val p = path ?: return "Couldn't find a steep enough slope in the mountains for a rockslide."
        val now = time(level)
        val boulders = (0 until 5 + r.nextInt(4)).map { doubleArrayOf((r.nextDouble() - 0.5) * 4.0, (it * 9 + r.nextInt(8)).toDouble(), 0.7 + r.nextDouble() * 0.7) }
        slides[s.id] = Slide(s.id, p, boulders, now)
        val at = Vec3(p[0].x + 0.5, p[0].y + 1.0, p[0].z + 0.5)
        fx(Spectacles.viewers(level, at, 300.0), tag("slide") {
            putLongArray("path", p.map { it.asLong() }.toLongArray())
            putLongArray("rocks", boulders.map { java.lang.Double.doubleToLongBits(it[0]) }.toLongArray())
            putIntArray("delay", boulders.map { it[1].toInt() }.toIntArray())
            putIntArray("size", boulders.map { (it[2] * 100).toInt() }.toIntArray())
            putLong("start", now); putLong("lead", SLIDE_LEAD); putDouble("speed", SLIDE_SPEED)
        })
        level.playSound(null, p[0], SoundEvents.GENERIC_EXPLODE.value(), SoundSource.AMBIENT, 5f, 0.4f)
        announce(level, at, 240.0, "⛰ Rumbling in the ${Residents.zoneName("rock")}: a rockslide! Keep clear of the slope. The boulders might hold something.", ChatFormatting.GOLD)
        s.logEvent("A rockslide came down in the ${Residents.zoneName("rock")}.")
        gather(level, s, "rock", "rock", 5, 20L * 60)
        return null
    }

    /** A boulder's way down: the steepest way from [top] until the ground levels out. */
    private fun downhill(level: ServerLevel, s: Sanctuary, top: BlockPos): List<BlockPos> {
        val out = arrayListOf(top)
        var cur = top
        var flat = 0
        val seen = hashSetOf(BlockPos.asLong(top.x, 0, top.z))
        for (step in 0 until 70) {
            var best: BlockPos? = null
            for (dx in -1..1) for (dz in -1..1) {
                if (dx == 0 && dz == 0) continue
                val x = cur.x + dx; val z = cur.z + dz
                if (BlockPos.asLong(x, 0, z) in seen || !level.hasChunk(x shr 4, z shr 4)) continue
                val g = level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, x, z) - 1
                if (g > cur.y) continue
                if (best == null || g < best.y) best = BlockPos(x, g, z)
            }
            val b = best ?: break
            if (ZoneLayout.locate(s, b.x, b.z)?.zone != "rock" || Landmarks.near(s, b.x, b.z)) break
            flat = if (b.y >= cur.y) flat + 1 else 0
            if (flat >= 3) break
            if (!level.getFluidState(b).isEmpty) break
            out += b; seen += BlockPos.asLong(b.x, 0, b.z); cur = b
        }
        return out
    }

    private fun slidesTick(level: ServerLevel, now: Long) {
        if (slides.isEmpty()) return
        val data = Sanctuaries.data(level)
        val done = ArrayList<UUID>()
        for (sl in slides.values) {
            val s = data.sanctuaries[sl.s] ?: run { done += sl.s; null } ?: continue
            val age = now - sl.start - SLIDE_LEAD
            if (age in 0..400 && age % 15L == 0L) level.playSound(null, sl.path[min(sl.path.size - 1, (age * SLIDE_SPEED).toInt())], SoundEvents.STONE_BREAK, SoundSource.AMBIENT, 4f, 0.4f)
            for ((i, b) in sl.boulders.withIndex()) {
                if (sl.landed[i]) continue
                val dist = (age - b[1]) * SLIDE_SPEED
                if (dist < 0) continue
                val at = pathAt(sl.path, dist, b[0])
                // in the way: knocked aside
                for (p in level.players()) if (p.distanceToSqr(at) < (1.5 + b[2]) * (1.5 + b[2])) {
                    p.push((p.x - at.x) * 0.4, 0.4, (p.z - at.z) * 0.4); p.hurtMarked = true
                }
                if (dist >= sl.path.size - 1) { sl.landed[i] = true; landBoulder(level, s, BlockPos.containing(at), b[2]) }
            }
            if (sl.landed.all { it }) done += sl.s
        }
        done.forEach { slides.remove(it) }
    }

    /** A point [dist] blocks along a path, [side] blocks to its side (the same sums the client does). */
    private fun pathAt(path: List<BlockPos>, dist: Double, side: Double): Vec3 {
        val i = dist.toInt().coerceIn(0, path.size - 2)
        val f = (dist - i).coerceIn(0.0, 1.0)
        val a = path[i]; val b = path[i + 1]
        val dx = (b.x - a.x).toDouble(); val dz = (b.z - a.z).toDouble()
        val l = hypot(dx, dz).coerceAtLeast(0.01)
        return Vec3(a.x + 0.5 + dx * f - dz / l * side, a.y + 1.0 + (b.y - a.y) * f, a.z + 0.5 + dz * f + dx / l * side)
    }

    private val BOULDER = listOf(Blocks.COBBLESTONE, Blocks.ANDESITE, Blocks.STONE, Blocks.TUFF, Blocks.MOSSY_COBBLESTONE)

    /** A boulder comes to rest: a lump of rock (a find in each block, mined like a meteorite) that weathers away in two days. */
    private fun landBoulder(level: ServerLevel, s: Sanctuary, at: BlockPos, size: Double) {
        val now = time(level)
        val until = now + Spectacles.DAY * 2 + level.random.nextInt(2400)
        val g = Spectacles.ground(level, s, at.x, at.z) ?: return
        if (!Spectacles.clearOfProps(s, at.x, at.z, 3)) return
        val cells = mutableListOf(g.above())
        if (size > 1.0) cells += listOf(g.above().east(), g.above().south(), g.above(2))
        if (size > 1.25) cells += listOf(g.above().west(), g.above().north())
        val r = level.random
        for (c in cells) {
            val st = level.getBlockState(c)
            if (!(st.isAir || st.canBeReplaced() && st.fluidState.isEmpty)) continue
            if (!level.getBlockState(c.below()).isSolid && c != g.above()) continue
            Spectacles.setTemp(level, s, c, BOULDER[r.nextInt(BOULDER.size)].defaultBlockState(), until)
            s.finds[c.asLong()] = "boulder"
        }
        level.playSound(null, g, SoundEvents.GENERIC_EXPLODE.value(), SoundSource.AMBIENT, 2f, 0.7f)
        Sanctuaries.data(level).setDirty()
    }

    // ------------------------------------------------------------------ caves: crystal bloom

    private class Bloom(val s: UUID, val bright: Long, val end: Long)
    private val blooms = HashMap<UUID, Bloom>()

    fun crystalBloom(level: ServerLevel, s: Sanctuary): String? {
        if (s.id in blooms) return "The crystals are already blooming."
        if (s.crystals.isEmpty()) return "No crystal nodes have grown in the caves yet."
        val now = time(level)
        val list = s.crystals.keys.toList()
        val bright = list[level.random.nextInt(list.size)]
        val b = Bloom(s.id, bright, now + 20L * 100)
        blooms[s.id] = b
        val c = BlockPos.of(list[0])
        val msg = tag("bloom") { putLongArray("at", list.toLongArray()); putLong("bright", bright); putLong("start", now); putLong("end", b.end) }
        begin(Show("bloom", s.id, now, b.end, msg))
        announce(level, Vec3(c.x.toDouble(), c.y.toDouble(), c.z.toDouble()), 260.0, "💎 The crystals in the caves are blooming with light! The brightest one holds something rare.", ChatFormatting.LIGHT_PURPLE)
        s.logEvent("The crystals in the caves bloomed with light.")
        gather(level, s, "rock", "rock", 4, 20L * 90)
        return null
    }

    /** A crystal mined: the brightest one, during a bloom, has something rare in it too. */
    fun bloomBonus(level: ServerLevel, s: Sanctuary, player: ServerPlayer, pos: BlockPos) {
        val b = blooms[s.id] ?: return
        if (b.bright != pos.asLong() || time(level) > b.end) return
        val r = level.random
        val rare = listOfNotNull(item("cobblemon", "shiny_stone"), item("cobblemon", "comet_shard"), item("cobblemon", "star_piece"), item("cobblemon", "moon_stone")).ifEmpty { listOf(Items.DIAMOND) }
        give(level, player, ItemStack(rare[r.nextInt(rare.size)]))
        give(level, player, ItemStack(Items.AMETHYST_SHARD, 4 + r.nextInt(4)))
        player.displayClientMessage(net.minecraft.network.chat.Component.literal("The brightest crystal held something rare!").withStyle(ChatFormatting.LIGHT_PURPLE), true)
        blooms.remove(s.id)
    }

    // ------------------------------------------------------------------ dragon's den: dragon flight

    private class Flight(val s: UUID, val cx: Double, val cz: Double, val y: Double, val dragons: List<PokemonEntity>, val start: Long, val end: Long) {
        val landing = HashMap<UUID, Vec3>()
    }
    private val flights = HashMap<UUID, Flight>()

    private fun canFly(e: PokemonEntity) = runCatching { e.pokemon.form.behaviour.moving.fly.canFly }.getOrDefault(false)

    fun dragonFlight(level: ServerLevel, s: Sanctuary): String? {
        if (s.id in flights) return "The dragons are already flying."
        val h = s.habitats["dragon"] ?: return "This sanctuary has no dragon's den (the Dragon habitat isn't unlocked)."
        val c = s.landmarks["dragon"]?.takeIf { it != Landmarks.NONE }?.let { BlockPos.of(it) }
        val cx = c?.x?.plus(0.5) ?: h.x.toDouble(); val cz = c?.z?.plus(0.5) ?: h.z.toDouble()
        val top = if (level.hasChunk(cx.toInt() shr 4, cz.toInt() shr 4)) level.getHeight(Heightmap.Types.MOTION_BLOCKING, cx.toInt(), cz.toInt()) else 120
        val now = time(level)
        val rt = Residents.runtimeOrNull(s.id)
        val dragons = rt?.live?.values?.filter { free(it, now) && "dragon" in types(it) && canFly(it.entity) && !it.entity.isVehicle }
            ?.sortedByDescending { it.pokemon.level }?.take(4)?.map { it.entity }.orEmpty()
        val f = Flight(s.id, cx, cz, top + 16.0, dragons, now, now + 20L * 70)
        for (lr in rt?.live?.values.orEmpty()) if (lr.entity in dragons) { lr.busyUntil = f.end + 20L * 40; lr.waypoints.clear() }
        for (e in dragons) runCatching {
            e.navigation.stop()
            e.isNoGravity = true
            e.setBehaviourFlag(com.cobblemon.mod.common.entity.pokemon.PokemonBehaviourFlag.FLYING, true)
        }
        flights[s.id] = f
        val msg = tag("flight") {
            putIntArray("ids", dragons.map { it.id }.toIntArray())
            putDouble("x", cx); putDouble("y", f.y); putDouble("z", cz); putLong("start", now); putLong("end", f.end)
        }
        begin(Show("flight", s.id, now, f.end, msg))
        announce(level, Vec3(cx, f.y, cz), 280.0, "🐉 The dragons are taking to the sky over the ${Residents.zoneName("dragon")}!", ChatFormatting.LIGHT_PURPLE)
        s.logEvent("The Dragon types flew circles over the ${Residents.zoneName("dragon")}.")
        gather(level, s, "dragon", "dragon", 6, 20L * 90)
        return null
    }

    private fun flightsTick(level: ServerLevel, now: Long) {
        if (flights.isEmpty()) return
        val done = ArrayList<UUID>()
        for (f in flights.values) {
            val t = (now - f.start).toDouble()
            val n = f.dragons.size.coerceAtLeast(1)
            for ((i, e) in f.dragons.withIndex()) {
                if (e.isRemoved) continue
                runCatching {
                    if (now < f.end) {
                        // round and round, rising and dipping, each its own way round the spire
                        val a = i * Math.PI * 2 / n + t * 0.035 * (if (i % 2 == 0) 1 else -1)
                        val rad = 24.0 + 7 * sin(t * 0.02 + i)
                        val x = f.cx + cos(a) * rad; val z = f.cz + sin(a) * rad
                        val y = f.y + 5 * sin(t * 0.045 + i * 1.7) + i * 2
                        val dx = x - e.x; val dz = z - e.z
                        e.navigation.stop()
                        e.moveTo(x, y, z, (Math.toDegrees(kotlin.math.atan2(dz, dx)) - 90).toFloat(), 0f)
                        e.yHeadRot = e.yRot; e.yBodyRot = e.yRot
                        if (now % 90L == (i * 23L) % 90L) level.playSound(null, e.blockPosition(), SoundEvents.ENDER_DRAGON_GROWL, SoundSource.AMBIENT, 1.2f, 1.5f + i * 0.1f)
                    } else {
                        // then down to land on the crags
                        val land = f.landing.getOrPut(e.uuid) {
                            val a = level.random.nextDouble() * Math.PI * 2
                            val x = f.cx + cos(a) * (6 + level.random.nextDouble() * 14); val z = f.cz + sin(a) * (6 + level.random.nextDouble() * 14)
                            Vec3(x, level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, x.toInt(), z.toInt()).toDouble(), z)
                        }
                        val k = ((now - f.end) / 60.0).coerceIn(0.0, 1.0)
                        val p = e.position()
                        e.moveTo(p.x + (land.x - p.x) * 0.08, p.y + (land.y - p.y) * 0.08, p.z + (land.z - p.z) * 0.08, e.yRot, 0f)
                        if (k >= 1.0) settle(e)
                    }
                }.onFailure { settle(e) }
            }
            if (now >= f.end + 60) { f.dragons.forEach { settle(it) }; done += f.s }
        }
        done.forEach { flights.remove(it) }
    }

    private fun settle(e: PokemonEntity) {
        runCatching {
            e.isNoGravity = false
            e.setBehaviourFlag(com.cobblemon.mod.common.entity.pokemon.PokemonBehaviourFlag.FLYING, false)
        }
    }

    // ------------------------------------------------------------------ dragon's den: hoard

    fun hoard(level: ServerLevel, s: Sanctuary): String? {
        if (s.finds.values.any { it == "hoard" }) return "There's already a hoard out."
        val h = s.habitats["dragon"] ?: return "This sanctuary has no dragon's den (the Dragon habitat isn't unlocked)."
        val r = level.random
        var spot: BlockPos? = null
        for (i in 0 until 80) {
            val (x, z) = ZoneLayout.randomPoint(s, "dragon", r) ?: continue
            if (!Spectacles.clearOfProps(s, x, z, 5)) continue
            val g = Spectacles.ground(level, s, x, z) ?: continue
            if (listOf(1 to 0, -1 to 0, 0 to 1, 0 to -1).any { (dx, dz) -> Spectacles.ground(level, s, x + dx, z + dz)?.y != g.y }) continue
            spot = g; break
        }
        val g = spot ?: return "Couldn't find a spot in the den for a hoard."
        val now = time(level)
        val t = level.dayTime % 24000L
        // (until the next morning)
        val until = now + ((25000L - t) % 24000L).let { if (it < 2400) it + 24000L else it }
        val pile = listOf(g.above() to Blocks.RAW_GOLD_BLOCK, g.above().east() to Blocks.GILDED_BLACKSTONE, g.above().west() to Blocks.GILDED_BLACKSTONE,
            g.above().north() to Blocks.AMETHYST_BLOCK, g.above().south() to Blocks.RAW_GOLD_BLOCK, g.above(2) to Blocks.GILDED_BLACKSTONE)
        for ((p, b) in pile) {
            val st = level.getBlockState(p)
            if (!(st.isAir || st.canBeReplaced() && st.fluidState.isEmpty)) continue
            if (p != g.above(2) && !level.getBlockState(p.below()).isSolid) continue
            Spectacles.setTemp(level, s, p, b.defaultBlockState(), until)
            s.finds[p.asLong()] = "hoard"
        }
        val at = Vec3(g.x + 0.5, g.y + 1.5, g.z + 0.5)
        val msg = tag("hoard") { putDouble("x", at.x); putDouble("y", at.y); putDouble("z", at.z); putLong("start", now); putLong("end", until) }
        begin(Show("hoard", s.id, now, until, msg))
        announce(level, at, 260.0, "✦ A golden glow is coming from somewhere in the ${Residents.zoneName("dragon")}... a dragon's hoard! Take a piece before dawn.", ChatFormatting.GOLD)
        s.logEvent("A dragon's hoard glowed in the ${Residents.zoneName("dragon")}.")
        Sanctuaries.data(level).setDirty()
        return null
    }

    // ------------------------------------------------------------------ haunted tower: wisps and fog

    private fun towerOf(level: ServerLevel, s: Sanctuary): Triple<Double, Double, Double>? {
        val h = s.habitats["ghost"] ?: return null
        val c = s.landmarks["ghost"]?.takeIf { it != Landmarks.NONE }?.let { BlockPos.of(it) }
        val x = c?.x?.plus(0.5) ?: h.x.toDouble(); val z = c?.z?.plus(0.5) ?: h.z.toDouble()
        val y = c?.y?.toDouble() ?: (if (level.hasChunk(x.toInt() shr 4, z.toInt() shr 4)) level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, x.toInt(), z.toInt()).toDouble() else 64.0)
        return Triple(x, y, z)
    }

    fun wisps(level: ServerLevel, s: Sanctuary): String? {
        if (on(s, "wisps")) return "The wisps are already out."
        val (x, y, z) = towerOf(level, s) ?: return "This sanctuary has no haunted tower (the Ghost habitat isn't unlocked)."
        val now = time(level)
        val end = now + 20L * 150
        val msg = tag("wisps") { putDouble("x", x); putDouble("y", y); putDouble("z", z); putLong("start", now); putLong("end", end); putLong("seed", level.random.nextLong()) }
        begin(Show("wisps", s.id, now, end, msg))
        announce(level, Vec3(x, y, z), 240.0, "👻 Will-o'-wisps are gathering round the haunted tower...", ChatFormatting.DARK_AQUA)
        s.logEvent("Will-o'-wisps paraded round the haunted tower.")
        gather(level, s, "ghost", "ghost", 8, 20L * 150)
        return null
    }

    fun fog(level: ServerLevel, s: Sanctuary): String? {
        if (on(s, "fog")) return "The fog is already in."
        val h = s.habitats["ghost"] ?: return "This sanctuary has no haunted tower (the Ghost habitat isn't unlocked)."
        val (tx, ty, tz) = towerOf(level, s) ?: return "Couldn't find the haunted tower."
        val now = time(level)
        val end = now + 20L * 150
        val ext = max(h.radial, h.along) * 1.05
        val msg = tag("fog") { mask(s, h, "ghost", ext, this); putDouble("x", h.x.toDouble()); putDouble("z", h.z.toDouble()); putDouble("ext", ext); putLong("start", now); putLong("end", end); putLong("seed", level.random.nextLong()) }
        begin(Show("fog", s.id, now, end, msg) { lvl, sa ->
            // when it lifts, something's left at the tower's foot
            val r = lvl.random
            val a = r.nextDouble() * Math.PI * 2
            val x = tx + cos(a) * 5; val z = tz + sin(a) * 5
            val y = lvl.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, x.toInt(), z.toInt()).toDouble()
            val stack = item("cobblemon", "spell_tag")?.let { ItemStack(it) } ?: item("cobblemon", "reaper_cloth")?.let { ItemStack(it) } ?: ItemStack(Items.PHANTOM_MEMBRANE, 2)
            val e = ItemEntity(lvl, x, y + 0.3, z, stack)
            e.setGlowingTag(true); e.setUnlimitedLifetime()
            lvl.addFreshEntity(e)
            announce(lvl, Vec3(tx, ty, tz), 240.0, "The fog lifts... something has been left at the foot of the haunted tower.", ChatFormatting.DARK_AQUA)
        })
        announce(level, Vec3(tx, ty, tz), 260.0, "🌫 A cold, ghostly fog is rolling in round the haunted tower...", ChatFormatting.DARK_AQUA)
        s.logEvent("A spectral fog rolled in round the haunted tower.")
        gather(level, s, "ghost", "ghost", 6, 20L * 150)
        return null
    }

    // ------------------------------------------------------------------ flower garden: petals and the moonlit bloom

    fun petals(level: ServerLevel, s: Sanctuary): String? {
        if (on(s, "petals")) return "The petals are already flying."
        val h = s.habitats["fairy"] ?: return "This sanctuary has no flower garden (the Fairy habitat isn't unlocked)."
        val now = time(level)
        val end = now + 20L * 80
        val ext = max(h.radial, h.along) * 1.05
        val y = if (level.hasChunk(h.x shr 4, h.z shr 4)) level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, h.x, h.z).toDouble() else 64.0
        val msg = tag("petals") { mask(s, h, "fairy", ext, this); putDouble("x", h.x.toDouble()); putDouble("y", y); putDouble("z", h.z.toDouble()); putDouble("ext", ext); putLong("start", now); putLong("end", end); putLong("seed", level.random.nextLong()) }
        begin(Show("petals", s.id, now, end, msg))
        announce(level, Vec3(h.x.toDouble(), y, h.z.toDouble()), ext + 160, "🌸 A warm wind is lifting the petals in the ${Residents.zoneName("fairy")}!", ChatFormatting.LIGHT_PURPLE)
        s.logEvent("A petal storm swirled over the ${Residents.zoneName("fairy")}.")
        gather(level, s, "fairy", "fairy", 8, 20L * 80)
        return null
    }

    fun moonBloom(level: ServerLevel, s: Sanctuary): String? {
        if (on(s, "moonbloom")) return "The garden is already blooming."
        val h = s.habitats["fairy"] ?: return "This sanctuary has no flower garden (the Fairy habitat isn't unlocked)."
        val r = level.random
        val flowers = LinkedHashSet<Long>()
        repeat(4000) {
            if (flowers.size >= 450) return@repeat
            val (x, z) = ZoneLayout.randomPoint(s, "fairy", r) ?: return@repeat
            if (!level.hasChunk(x shr 4, z shr 4)) return@repeat
            val top = level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, x, z)
            for (y in top downTo top - 1) {
                val p = BlockPos(x, y, z)
                if (level.getBlockState(p).`is`(BlockTags.FLOWERS)) { flowers += p.asLong(); break }
            }
        }
        if (flowers.isEmpty()) return "The flower garden has no flowers to bloom."
        val now = time(level)
        val end = now + 20L * 180
        // a dozen of them glow brightest: those can be picked
        val picks = flowers.shuffled().take(12)
        for (p in picks) {
            val pos = BlockPos.of(p)
            Spectacles.setTemp(level, s, pos, level.getBlockState(pos), end + Spectacles.DAY)
            s.finds[p] = "moonflower"
        }
        val msg = tag("moonbloom") { putLongArray("at", flowers.toLongArray()); putLongArray("picks", picks.toLongArray()); putDouble("x", h.x.toDouble()); putDouble("z", h.z.toDouble()); putLong("start", now); putLong("end", end) }
        begin(Show("moonbloom", s.id, now, end, msg) { _, sa -> sa.finds.entries.removeIf { it.value == "moonflower" } })
        announce(level, Vec3(h.x.toDouble(), 80.0, h.z.toDouble()), 260.0, "🌕 Under the full moon, the flowers of the ${Residents.zoneName("fairy")} are glowing! Pick one of the brightest.", ChatFormatting.LIGHT_PURPLE)
        s.logEvent("The flowers of the ${Residents.zoneName("fairy")} bloomed under the full moon.")
        gather(level, s, "fairy", "fairy", 8, 20L * 180)
        Sanctuaries.data(level).setDirty()
        return null
    }

    // ------------------------------------------------------------------ town: fireworks and lanterns

    fun fireworks(level: ServerLevel, s: Sanctuary): String? {
        if (on(s, "fireworks")) return "The fireworks are already going."
        val c = hubAt(s)
        val y = if (level.hasChunk(c.x.toInt() shr 4, c.z.toInt() shr 4)) level.getHeight(Heightmap.Types.MOTION_BLOCKING, c.x.toInt(), c.z.toInt()).toDouble() else c.y
        val now = time(level)
        val end = now + 20L * 50
        val msg = tag("fireworks") { putDouble("x", c.x); putDouble("y", y); putDouble("z", c.z); putLong("start", now); putLong("end", end); putLong("seed", level.random.nextLong()) }
        begin(Show("fireworks", s.id, now, end, msg))
        gather(level, s, ZoneLayout.HUB, null, 14, 20L * 60)
        return null
    }

    fun lanterns(level: ServerLevel, s: Sanctuary): String? {
        if (on(s, "lanterns")) return "The lanterns are already up."
        val c = hubAt(s)
        val y = if (level.hasChunk(c.x.toInt() shr 4, c.z.toInt() shr 4)) level.getHeight(Heightmap.Types.MOTION_BLOCKING, c.x.toInt(), c.z.toInt()).toDouble() else c.y
        val now = time(level)
        val end = now + 20L * 140
        val msg = tag("lanterns") { putDouble("x", c.x); putDouble("y", y); putDouble("z", c.z); putDouble("r", s.size.hubRadius * 0.7); putLong("start", now); putLong("end", end); putLong("seed", level.random.nextLong()) }
        begin(Show("lanterns", s.id, now, end, msg))
        announce(level, c, 260.0, "🏮 Paper lanterns are rising from the town into the night sky!", ChatFormatting.GOLD)
        s.logEvent("Paper lanterns floated up from the town.")
        gather(level, s, ZoneLayout.HUB, null, 12, 20L * 140)
        return null
    }

    /**
     * Project Fusion: Helix Night. The valley's fusions gather in the town, each in a little helix of light, under a
     * great double helix turning slowly over the plaza. On its own it needs two fusions out; [forced] (the command) doesn't.
     */
    fun helixNight(level: ServerLevel, s: Sanctuary, forced: Boolean = false): String? {
        val pf = com.rickygamer28.sanctuary.compat.ProjectFusionBridge
        if (!pf.present) return "Project Fusion isn't installed."
        if (on(s, "helix")) return "Helix Night is already on."
        val now = time(level)
        val rt = Residents.runtimeOrNull(s.id)
        val fusions = rt?.live?.values?.filter { free(it, now) && !it.entity.isRemoved && pf.isFusion(it.pokemon) }?.shuffled()?.take(16) ?: emptyList()
        if (fusions.size < 2 && !forced) return "Helix Night needs two fusions out in the valley."
        val c = hubAt(s)
        val y = if (level.hasChunk(c.x.toInt() shr 4, c.z.toInt() shr 4)) level.getHeight(Heightmap.Types.MOTION_BLOCKING, c.x.toInt(), c.z.toInt()).toDouble() else c.y
        val end = now + 20L * 150
        val msg = tag("helix") {
            putDouble("x", c.x); putDouble("y", y); putDouble("z", c.z); putLong("start", now); putLong("end", end); putLong("seed", level.random.nextLong())
            putIntArray("ids", fusions.map { it.entity.id }.toIntArray())
        }
        begin(Show("helix", s.id, now, end, msg))
        announce(level, c, 260.0, "🧬 Helix Night: the valley's fusions are gathering under a glowing helix in the town!", ChatFormatting.LIGHT_PURPLE)
        s.logEvent(if (fusions.isEmpty()) "A glowing helix turned over the town." else "${fusions.size} fusions gathered under the glowing helix in the town.")
        if (fusions.isNotEmpty()) Migrations.gather(level, s, fusions, ZoneLayout.HUB, now, 20L * 150)
        return null
    }

    /**
     * Raid Dens: Raid Night. Under the raid crystal's beam, the residents of its type come and stand round it in a ring,
     * looking up at it, and rings of light in the type's colour turn round its foot. Needs a raid crystal up.
     */
    fun raidNight(level: ServerLevel, s: Sanctuary, forced: Boolean = false): String? {
        val rd = com.rickygamer28.sanctuary.compat.RaidDens
        if (!rd.present) return "Raid Dens isn't installed."
        if (on(s, "raidnight")) return "Raid Night is already on."
        val (pos, zone, boss) = rd.crystal(level, s) ?: return "There's no raid crystal up in this valley (/sanctuary event raidcrystal)."
        val now = time(level)
        val rt = Residents.runtimeOrNull(s.id)
        val crowd = rt?.live?.values?.filter { free(it, now) && !it.entity.isRemoved && zone in types(it) }?.shuffled()?.take(12) ?: emptyList()
        if (crowd.size < 2 && !forced) return "Raid Night needs two ${zone.replaceFirstChar { it.uppercase() }} types out in the valley."
        val color = runCatching { com.cobblemon.mod.common.api.types.ElementalTypes.get(zone)?.hue }.getOrNull() ?: 0xB070FF
        val end = now + 20L * 150
        val msg = tag("raidnight") {
            putDouble("x", pos.x + 0.5); putDouble("y", pos.y.toDouble()); putDouble("z", pos.z + 0.5); putLong("start", now); putLong("end", end)
            putInt("c", color); putIntArray("ids", crowd.map { it.entity.id }.toIntArray())
        }
        begin(Show("raidnight", s.id, now, end, msg))
        val c = Vec3(pos.x + 0.5, pos.y.toDouble(), pos.z + 0.5)
        val tname = zone.replaceFirstChar { it.uppercase() }
        announce(level, c, 260.0, "✦ Raid Night: the $tname types are gathering round the raid crystal${boss?.let { " ($it)" } ?: ""} in the ${Residents.zoneName(zone)}!", ChatFormatting.LIGHT_PURPLE)
        s.logEvent(if (crowd.isEmpty()) "The raid crystal glowed brightly in the night." else "${crowd.size} $tname types gathered round the raid crystal in the night.")
        // in a ring round it, each looking at it
        for ((i, r) in crowd.withIndex()) {
            val a = i * Math.PI * 2 / crowd.size
            val rr = 5.0 + (i % 2) * 2.0
            val x = (pos.x + Math.cos(a) * rr).toInt(); val z = (pos.z + Math.sin(a) * rr).toInt()
            r.visitZone = zone; r.visitUntil = end
            r.busyUntil = now + 20L * 40
            r.waypoints.clear()
            if (level.hasChunk(x shr 4, z shr 4)) Residents.walkTo(r.entity, Residents.surface(level, x, z), 0.6f, 1)
        }
        return null
    }

    /** The Valley Heart grew: fireworks over the plaza. */
    fun heartGrew(level: ServerLevel, s: Sanctuary) { if (com.rickygamer28.sanctuary.ui.ValleyOptions.showOn(s, "fireworks")) runCatching { fireworks(level, s) } }

    // ------------------------------------------------------------------ finds: what mining them gives

    private fun give(level: ServerLevel, p: ServerPlayer, stack: ItemStack) { if (!p.inventory.add(stack)) level.addFreshEntity(ItemEntity(level, p.x, p.y + 0.5, p.z, stack)) }

    /** Mining something an event left (a boulder, a hoard, a moonlit flower). True when it was one. */
    fun onBreak(level: ServerLevel, s: Sanctuary, player: ServerPlayer, pos: BlockPos): Boolean {
        val kind = s.finds.remove(pos.asLong()) ?: return false
        val r = level.random
        when (kind) {
            "boulder" -> {
                level.playSound(null, pos, SoundEvents.STONE_BREAK, SoundSource.BLOCKS, 1f, 0.8f)
                val roll = r.nextInt(100)
                when {
                    roll < 8 -> listOf("helix_fossil", "dome_fossil", "old_amber_fossil", "root_fossil", "claw_fossil", "skull_fossil", "armor_fossil", "cover_fossil", "plume_fossil", "jaw_fossil", "sail_fossil")
                        .mapNotNull { item("cobblemon", it) }.randomOrNull()?.let { give(level, player, ItemStack(it)) } ?: give(level, player, ItemStack(Items.BONE, 2))
                    roll < 18 -> (item("cobblemon", "hard_stone") ?: Items.FLINT).let { give(level, player, ItemStack(it)) }
                    roll < 23 -> (item("cobblemon", "everstone") ?: Items.COBBLESTONE).let { give(level, player, ItemStack(it)) }
                    roll < 45 -> give(level, player, ItemStack(Items.RAW_IRON, 1 + r.nextInt(3)))
                    roll < 65 -> give(level, player, ItemStack(Items.RAW_COPPER, 2 + r.nextInt(4)))
                    roll < 80 -> give(level, player, ItemStack(Items.COAL, 2 + r.nextInt(4)))
                    roll < 90 -> give(level, player, ItemStack(Items.RAW_GOLD, 1 + r.nextInt(2)))
                    else -> give(level, player, ItemStack(Items.COBBLESTONE, 2))
                }
            }
            "hoard" -> {
                level.playSound(null, pos, SoundEvents.AMETHYST_BLOCK_CHIME, SoundSource.BLOCKS, 1.5f, 0.8f)
                give(level, player, ItemStack(Items.GOLD_NUGGET, 3 + r.nextInt(6)))
                if (r.nextInt(100) < 30) give(level, player, ItemStack(Items.GOLD_INGOT))
                if (r.nextInt(100) < 25) give(level, player, ItemStack(Items.EMERALD, 1 + r.nextInt(2)))
                if (r.nextInt(100) < 40) give(level, player, ItemStack(Items.AMETHYST_SHARD, 2 + r.nextInt(3)))
                if (r.nextInt(100) < 15) item("cobblemon", "dragon_fang")?.let { give(level, player, ItemStack(it)) }
                if (r.nextInt(100) < 10) item("cobblemon", "dragon_scale")?.let { give(level, player, ItemStack(it)) }
                if (r.nextInt(100) < 4) give(level, player, ItemStack(Items.DIAMOND))
            }
            "moonflower" -> {
                level.playSound(null, pos, SoundEvents.AMETHYST_BLOCK_RESONATE, SoundSource.BLOCKS, 1.5f, 1.4f)
                val roll = r.nextInt(100)
                when {
                    roll < 25 -> item("cobblemon", "moon_stone")?.let { give(level, player, ItemStack(it)) }
                    roll < 60 -> (item("cobblemon", "moon_ball") ?: Items.GLOW_BERRIES).let { give(level, player, ItemStack(it, if (it == Items.GLOW_BERRIES) 4 else 1)) }
                    else -> give(level, player, ItemStack(Items.GLOW_BERRIES, 3 + r.nextInt(3)))
                }
                give(level, player, ItemStack(level.getBlockState(pos).block.asItem()))
            }
            else -> {}
        }
        // (the block itself: gone until its time is up, when it comes back)
        level.setBlock(pos, Blocks.AIR.defaultBlockState(), Spectacles.QUIET)
        s.logEvent("${player.gameProfile.name} found something in a ${if (kind == "moonflower") "moonlit flower" else kind}.")
        Sanctuaries.data(level).setDirty()
        return true
    }

    // ------------------------------------------------------------------ a legend's visit

    /** The colour of a habitat's legend's aura. */
    private fun auraColor(zone: String): Int = when (zone) {
        "fire" -> 0xFF8A3C; "water" -> 0x4FB4FF; "grass" -> 0x7CF08A; "electric" -> 0xFFE45C; "ice" -> 0xA8EEFF
        "rock" -> 0xD8B47A; "ground" -> 0xE2B866; "dragon" -> 0x9A7CFF; "ghost" -> 0xB27CFF; "poison" -> 0xD06CFF
        "fairy" -> 0xFF9AD8; "psychic" -> 0xFF7CC0; "steel" -> 0xC8D8E8; "dark" -> 0x8A70C0; else -> 0xFFF0B0
    }

    /**
     * A Legend Visit: a legendary resident's aura passes over its habitat, a great glow drifting slowly across the sky
     * with a long trail, a shaft of light under it and sparkles falling round it; the habitat's residents gather to
     * watch. ([forced]: from the command; with no legend living here, a legend of a habitat's type passes by.)
     */
    fun legendVisit(level: ServerLevel, s: Sanctuary, forced: Boolean = false): String? {
        if (on(s, "legend")) return "A legend is already passing over the valley."
        val legends = Legends.legends(s).filter { it.second != null && s.habitats.containsKey(it.second) && it.second in s.unlocked }
        val pick = legends.randomOrNull()
        val zone = pick?.second ?: if (forced) ZoneLayout.HABITATS.filter { it in s.unlocked && s.habitats.containsKey(it) }.randomOrNull() else null
        zone ?: return if (forced) "No habitat is awake yet." else "No legendary or mythical Pokémon lives in this valley."
        val h = s.habitats[zone] ?: return "That habitat isn't here."
        val now = time(level)
        val end = now + 20L * 120
        val ext = max(h.radial, h.along) * 1.1
        // across the habitat, through its middle, from one side to the other
        val a = level.random.nextDouble() * 6.283
        val x0 = h.x - cos(a) * ext; val z0 = h.z - sin(a) * ext
        val x1 = h.x + cos(a) * ext; val z1 = h.z + sin(a) * ext
        val ground = if (level.hasChunk(h.x shr 4, h.z shr 4)) level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, h.x, h.z).toDouble() else s.center.y.toDouble()
        // the legend itself, if it's out (it gets an aura of its own)
        val ids = pick?.let { (pk, _) -> Residents.runtime(s).live[pk.uuid]?.entity?.id }?.let { intArrayOf(it) } ?: IntArray(0)
        val name = pick?.first?.getDisplayName(false)?.string
        val msg = tag("legend") {
            mask(s, h, zone, ext, this)
            putDouble("x0", x0); putDouble("z0", z0); putDouble("x1", x1); putDouble("z1", z1)
            putDouble("y", ground + 38); putDouble("ground", ground); putInt("c", auraColor(zone))
            putLong("start", now); putLong("end", end); putIntArray("ids", ids)
        }
        begin(Show("legend", s.id, now, end, msg))
        val where = Residents.zoneName(zone)
        announce(level, Vec3(h.x.toDouble(), ground, h.z.toDouble()), ext + 200,
            if (name != null) "✦ $name's aura is passing over the $where! Look up." else "✦ A legend's aura is passing over the $where! Look up.", ChatFormatting.LIGHT_PURPLE)
        s.logEvent(if (name != null) "$name's aura passed over the $where." else "A legend's aura passed over the $where.")
        gather(level, s, zone, null, 10, 20L * 120)
        return null
    }

    // ------------------------------------------------------------------ running them

    fun tick(level: ServerLevel, now: Long) {
        runCatching { whirlsTick(level, now) }.onFailure { CobblemonSanctuary.LOGGER.warn("Sanctuary: whirlpool failed", it); whirls.clear() }
        runCatching { slidesTick(level, now) }.onFailure { CobblemonSanctuary.LOGGER.warn("Sanctuary: rockslide failed", it); slides.clear() }
        runCatching { flightsTick(level, now) }.onFailure { CobblemonSanctuary.LOGGER.warn("Sanctuary: dragon flight failed", it); flights.values.forEach { f -> f.dragons.forEach { settle(it) } }; flights.clear() }
        blooms.entries.removeIf { now > it.value.end }
        if (shows.isEmpty()) return
        val data = Sanctuaries.data(level)
        val ended = ArrayList<Show>()
        for (sh in shows.values) {
            val s = data.sanctuaries[sh.s]
            if (s == null || now >= sh.end) { ended += sh; continue }
            if (now % 20L == 0L) {
                val seen = Spectacles.told.getOrPut(sh.key) { HashSet() }
                val fresh = inSanctuary(level, s).filter { it.uuid !in seen }
                if (fresh.isNotEmpty()) { fx(fresh, sh.msg); fresh.forEach { seen += it.uuid } }
            }
        }
        for (sh in ended) {
            shows.remove(sh.key)
            Spectacles.told.remove(sh.key)
            val s = data.sanctuaries[sh.s] ?: continue
            sh.onEnd?.let { runCatching { it(level, s) } }
        }
    }

    fun stop(s: Sanctuary) {
        shows.keys.filter { it.endsWith(":${s.id}") }.forEach { shows.remove(it); Spectacles.told.remove(it) }
        whirls.remove(s.id); slides.remove(s.id); blooms.remove(s.id)
        flights.remove(s.id)?.dragons?.forEach { settle(it) }
    }

    fun clearAll() {
        shows.clear(); whirls.clear(); slides.clear(); blooms.clear()
        flights.values.forEach { f -> f.dragons.forEach { settle(it) } }; flights.clear()
    }

    // ------------------------------------------------------------------ when they happen on their own

    private val rolled = HashMap<String, Int>()

    fun schedule(level: ServerLevel, s: Sanctuary, players: List<ServerPlayer>) {
        if (players.isEmpty()) return
        val t = level.dayTime % 24000L
        val day = (level.dayTime / 24000L).toInt()
        fun once(kind: String, from: Long, to: Long, chance: Int, zone: String, go: () -> Unit) {
            if (t !in from..to || zone != ZoneLayout.HUB && zone !in s.unlocked) return
            // (unless the valley's owner turned it off)
            if (!com.rickygamer28.sanctuary.ui.ValleyOptions.showOn(s, kind)) return
            val key = "$kind:${s.id}"
            if (rolled[key] == day) return
            val near = if (zone == ZoneLayout.HUB) players.any { hypot(it.x - s.center.x, it.z - s.center.z) < s.size.hubRadius + 140 }
                else s.habitats[zone]?.let { h -> players.any { hypot(it.x - h.x, it.z - h.z) < max(h.radial, h.along) + 120 } } ?: false
            if (!near) return
            rolled[key] = day
            if (level.random.nextInt(chance) == 0) go()
        }
        once("rain", 2000, 10000, 6, "water") { rainstorm(level, s) }
        once("whirl", 4000, 9000, 6, "water") { if (!on(s, "rain")) whirlpool(level, s) }
        once("slide", 1000, 11000, 6, "rock") { rockslide(level, s) }
        once("bloom", 13000, 20000, 4, "rock") { if (s.crystals.isNotEmpty()) crystalBloom(level, s) }
        once("flight", 9000, 12500, 4, "dragon") { dragonFlight(level, s) }
        once("hoard", 14000, 20000, 5, "dragon") { hoard(level, s) }
        once("wisps", 14000, 21000, 3, "ghost") { wisps(level, s) }
        once("fog", 12500, 14000, 5, "ghost") { if (!on(s, "wisps")) fog(level, s) }
        once("petals", 5000, 10000, 5, "fairy") { petals(level, s) }
        if (level.moonPhase == 0) once("moonbloom", 14000, 20000, 2, "fairy") { moonBloom(level, s) }
        once("lanterns", 13500, 17000, 7, ZoneLayout.HUB) { lanterns(level, s) }
        // a legend's visit: over the habitat of one of the valley's legendary residents
        Legends.legends(s).mapNotNull { it.second }.filter { it in s.unlocked }.distinct().let { zones ->
            if (zones.isNotEmpty()) once("legend", 12000, 21000, 6, zones[(level.dayTime / 24000L).toInt().mod(zones.size)]) { legendVisit(level, s) }
        }
        if (com.rickygamer28.sanctuary.compat.ProjectFusionBridge.present)
            once("helix", 14500, 20500, 5, ZoneLayout.HUB) { if (!on(s, "lanterns")) helixNight(level, s) }
        if (com.rickygamer28.sanctuary.compat.RaidDens.present && s.raidDenZone.isNotEmpty())
            once("raidnight", 13500, 20000, 2, ZoneLayout.HUB) { if (!on(s, "lanterns") && !on(s, "helix")) raidNight(level, s) }
    }
}
