package com.rickygamer28.sanctuary.world

import com.rickygamer28.sanctuary.Sanctuaries
import com.rickygamer28.sanctuary.data.Sanctuary
import com.rickygamer28.sanctuary.life.Requests
import com.rickygamer28.sanctuary.life.Residents
import net.minecraft.core.BlockPos
import net.minecraft.core.Direction
import net.minecraft.network.chat.Component
import net.minecraft.server.level.ServerLevel
import net.minecraft.world.level.block.Block
import net.minecraft.world.level.block.Blocks
import net.minecraft.world.level.block.StairBlock
import net.minecraft.world.level.block.StandingSignBlock
import net.minecraft.world.level.block.entity.SignBlockEntity
import net.minecraft.world.level.block.entity.SignText
import net.minecraft.world.level.block.state.BlockState
import net.minecraft.world.level.levelgen.Heightmap
import kotlin.math.atan2
import kotlin.math.floor
import kotlin.math.roundToInt

/**
 * What the Valley Heart adds to the valley once it's built: benches, flower posts and signposts along the routes,
 * and lantern posts around the landmarks. They go up a bit at a time where the ground is loaded, and come back if
 * a rebuild takes them away.
 */
object RouteDecor {
    private const val FLAGS = Block.UPDATE_CLIENTS
    private const val STEP = 26.0
    private val POTS = listOf(Blocks.POTTED_POPPY, Blocks.POTTED_DANDELION, Blocks.POTTED_BLUE_ORCHID, Blocks.POTTED_ALLIUM, Blocks.POTTED_CORNFLOWER, Blocks.POTTED_OXEYE_DAISY)

    private fun b(block: Block): BlockState = block.defaultBlockState()

    /** Route spots that didn't work yet, and how many times. */
    private val failed = HashMap<Pair<java.util.UUID, String>, Int>()

    /** For /sanctuary heart: how many route spots there are and how many are done. */
    fun progress(s: Sanctuary): Pair<Int, Int> {
        var total = 0
        for (zone in s.habitats.keys) if (zone in s.unlocked) total += (BiomeDresser.routePoints(s, zone, STEP).size - 1).coerceAtLeast(0)
        return s.decorDone.count { '#' in it && it.count { c -> c == '#' } == 1 } to total
    }

    /** Called every two seconds once the valley is built. */
    fun tick(level: ServerLevel, s: Sanctuary) {
        val lv = Requests.level(s)
        if (lv >= Requests.LIGHTS_LEVEL) lights(level, s)
        if (lv < Requests.DECOR_LEVEL) return
        heal(level, s)
        var placed = 0
        for (zone in s.habitats.keys) {
            if (zone !in s.unlocked) continue
            val points = BiomeDresser.routePoints(s, zone, STEP)
            if (points.size < 3) continue
            for ((i, p) in points.withIndex()) {
                if (i == 0) continue
                val x = floor(p.x).toInt()
                val z = floor(p.z).toInt()
                if (!level.hasChunk(x shr 4, z shr 4) || !level.hasChunk((x + 4) shr 4, (z + 4) shr 4) || !level.hasChunk((x - 4) shr 4, (z - 4) shr 4)) continue
                val last = i == points.size - 1
                val side = if ((i + zone.hashCode()) % 2 == 0) 1 else -1
                // what this spot gets: its bench, flowers or sign; flowers around it; a lantern post across the path
                val tasks = buildList {
                    add("$zone#$i" to (if (i == 1 || last) "sign" else if (Math.floorMod(i + zone.hashCode(), 2) == 0) "bench" else "flowers"))
                    if (lv >= Requests.BLOOM_LEVEL) add("$zone#$i#B" to "bloom")
                    if (lv >= Requests.LANTERNS_LEVEL && !last && i != 1) add("$zone#$i#L" to "lamp")
                    // trail markers at every other spot, from the Heart's first decorations
                    if (!last && i % 2 == 0) add("$zone#$i#M" to "marker")
                }
                for ((key, kind) in tasks) {
                    if (key in s.decorDone) continue
                    val ok = runCatching {
                        when (kind) {
                            "bloom" -> bloom(level, s, p)
                            "lamp" -> lamp(level, s, p, -side)
                            "marker" -> marker(level, s, p, side)
                            else -> put(level, s, zone, p, kind, side, last)
                        }
                    }.getOrDefault(false)
                    // a spot that didn't work is tried again a few times (the ground may still have been settling)
                    val tries = (failed[s.id to key] ?: 0) + 1
                    if (ok || tries >= 4) { s.decorDone += key; failed.remove(s.id to key) } else failed[s.id to key] = tries
                    if (ok) placed++
                }
                if (placed >= 3) break
            }
            if (placed >= 3) break
        }
        if (placed > 0) Sanctuaries.data(level).setDirty()
    }

    /** A spot just off the path, if the ground there is finished and free. */
    private fun spot(level: ServerLevel, s: Sanctuary, x: Int, z: Int): BlockPos? {
        if (!level.hasChunk(x shr 4, z shr 4)) return null
        if (BiomeDresser.routeDistance(s, x, z) < 2.2 || Landmarks.near(s, x, z)) return null
        // (nor in a habitat piece: an arch's pillar, a rest spot)
        if (HabitatUpgrades.covers(s, x, z)) return null
        // not by a river's water, nor where a bridge meets the bank
        if (Rivers.at(s, x, z)?.let { it.dist < it.half + 7 } == true) return null
        val idx = ColumnOrder.indexOf(x - s.center.x, z - s.center.z)
        if (idx < 0 || !s.dressed.get(idx)) return null
        val pos = BlockPos(x, level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, x, z), z)
        val below = level.getBlockState(pos.below())
        if (!BiomeDresser.isNatural(below) || !below.fluidState.isEmpty) return null
        val here = level.getBlockState(pos)
        if (!here.isAir && !here.canBeReplaced()) return null
        if (!level.getBlockState(pos.above()).isAir) return null
        // (not down in a dip of the ground, walled in on two sides or more: it would look sunk into the path)
        if (sunk(level, pos)) return null
        // (nothing of wood by lava: a lava field's pool, a vent)
        for (dx in -4..4) for (dz in -4..4) for (dy in -2..1) if (level.getFluidState(pos.offset(dx, dy, dz)).`is`(net.minecraft.tags.FluidTags.LAVA)) return null
        return pos
    }

    /** A decoration at [pos] has solid ground beside it, at its own height, on two sides or more. */
    private fun sunk(level: ServerLevel, pos: BlockPos): Boolean {
        var n = 0
        for (d in Direction.Plane.HORIZONTAL) {
            val q = pos.relative(d)
            if (!level.hasChunk(q.x shr 4, q.z shr 4)) continue
            val st = level.getBlockState(q)
            if (!st.isAir && !st.canBeReplaced() && st.isCollisionShapeFullBlock(level, q) && s0(st)) n++
        }
        return n >= 2
    }
    /** (the valley's own ground, not another decoration or a piece) */
    private fun s0(st: BlockState) = BiomeDresser.isNatural(st)

    private fun put(level: ServerLevel, s: Sanctuary, zone: String, p: BiomeDresser.RoutePoint, kind: String, side: Int, last: Boolean): Boolean {
        put0(level, s, zone, p, kind, side, last)
        return placedNow
    }

    private var placedNow = false

    private fun put0(level: ServerLevel, s: Sanctuary, zone: String, p: BiomeDresser.RoutePoint, kind: String, side: Int, last: Boolean) {
        placedNow = false
        // across the path, pointing away from it on this side
        val nx = p.dz * side
        val nz = -p.dx * side
        val bx = floor(p.x + nx * 3.2).toInt()
        val bz = floor(p.z + nz * 3.2).toInt()
        val away = Direction.getNearest(nx, 0.0, nz)
        when (kind) {
            "bench" -> {
                val along = Direction.getNearest(p.dx, 0.0, p.dz)
                val a = spot(level, s, bx, bz) ?: return
                val c = spot(level, s, bx + along.stepX, bz + along.stepZ)?.takeIf { it.y == a.y } ?: return
                // with CobbleFurnies: a little café set (a chair either side of a table, facing the path) in the habitat's wood
                val f = com.rickygamer28.sanctuary.compat.Furniture
                val wood = f.woodFor(zone)
                val chair = f.state("${wood}_chair", away.opposite)
                val table = f.state("${wood}_table")
                val d = spot(level, s, bx + along.stepX * 2, bz + along.stepZ * 2)?.takeIf { it.y == a.y }
                if (chair != null && table != null && d != null) {
                    f.place(level, a, chair, FLAGS); f.place(level, c, table, FLAGS); f.place(level, d, chair, FLAGS)
                    for (q in listOf(a, c, d)) s.decor[q.asLong()] = "bench"
                    s.props[a.asLong()] = "furni_chair"; s.props[d.asLong()] = "furni_chair"; s.props[c.asLong()] = "furni_table"
                } else {
                    val stair = b(Blocks.SPRUCE_STAIRS).setValue(StairBlock.FACING, away)
                    for (q in listOf(a, c)) { level.setBlock(q, stair, FLAGS); s.decor[q.asLong()] = "bench" }
                    // (residents sit on it now and then)
                    s.props[a.asLong()] = "bench"
                }
                placedNow = true
            }
            "flowers" -> {
                val a = spot(level, s, bx, bz) ?: return
                if (!level.getBlockState(a.above(2)).isAir) return
                level.setBlock(a, b(Blocks.SPRUCE_FENCE), FLAGS)
                level.setBlock(a.above(), planter(), FLAGS)
                s.decor[a.asLong()] = "flowers"
                placedNow = true
            }
            "sign" -> {
                val a = spot(level, s, bx, bz) ?: return
                // the sign's writing faces the path
                val angle = atan2(nx, -nz)
                val rot = Math.floorMod((angle / (Math.PI / 8)).roundToInt(), 16)
                level.setBlock(a, b(Blocks.OAK_SIGN).setValue(StandingSignBlock.ROTATION, rot), FLAGS)
                val name = Residents.zoneName(zone)
                // (the arrow points along the route, the way to the habitat, as seen by someone reading it from the path:
                // their right hand is along the route on one side of it, back along it on the other)
                val lines = if (last) listOf("Welcome to", "the", name, "") else listOf("This way to", "the", name, if (side > 0) "→" else "←")
                (level.getBlockEntity(a) as? SignBlockEntity)?.let { be ->
                    var text = SignText()
                    lines.forEachIndexed { i, l -> text = text.setMessage(i, Component.literal(l)) }
                    be.setText(text, true)
                    be.setWaxed(true)
                    be.setChanged()
                    level.sendBlockUpdated(a, level.getBlockState(a), level.getBlockState(a), Block.UPDATE_ALL)
                }
                s.decor[a.asLong()] = "sign"
                placedNow = true
            }
        }
    }

    private val BENCH_SPOTS = setOf("bench", "furni_chair", "furni_table")

    private val FLOWERS = listOf(Blocks.POPPY, Blocks.DANDELION, Blocks.CORNFLOWER, Blocks.OXEYE_DAISY, Blocks.ALLIUM, Blocks.AZURE_BLUET, Blocks.PINK_TULIP, Blocks.WHITE_TULIP)

    /** Blooming Valley: a handful of flowers on the grass around a spot of the route. */
    private fun bloom(level: ServerLevel, s: Sanctuary, p: BiomeDresser.RoutePoint): Boolean {
        val r = level.random
        var n = 0
        repeat(14) {
            val x = floor(p.x).toInt() + r.nextInt(11) - 5
            val z = floor(p.z).toInt() + r.nextInt(11) - 5
            if (!level.hasChunk(x shr 4, z shr 4) || BiomeDresser.routeDistance(s, x, z) < 1.8 || Landmarks.near(s, x, z)) return@repeat
            val pos = BlockPos(x, level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, x, z), z)
            if (!level.getBlockState(pos).isAir || !level.getBlockState(pos.below()).`is`(Blocks.GRASS_BLOCK)) return@repeat
            level.setBlock(pos, b(FLOWERS[r.nextInt(FLOWERS.size)]), FLAGS)
            n++
        }
        return true
    }

    /** Lanterns Everywhere: a lantern post across the path. */
    private fun lamp(level: ServerLevel, s: Sanctuary, p: BiomeDresser.RoutePoint, side: Int): Boolean {
        val x = floor(p.x + p.dz * side * 3.2).toInt()
        val z = floor(p.z - p.dx * side * 3.2).toInt()
        val a = spot(level, s, x, z) ?: return false
        if (!level.getBlockState(a.above(2)).isAir) return false
        level.setBlock(a, b(Blocks.SPRUCE_FENCE), FLAGS)
        level.setBlock(a.above(), b(Blocks.SPRUCE_FENCE), FLAGS)
        level.setBlock(a.above(2), lampHead(), FLAGS)
        runCatching { Shapes.settle(level, listOf(a, a.above())) }
        s.decor[a.asLong()] = "lamp"
        return true
    }

    /** The valley's own lamp (a Poké Ball lamp), and its planter, or the plain ones if they aren't there. */
    private fun lampHead(): BlockState = runCatching { com.rickygamer28.sanctuary.registry.Decor.st(com.rickygamer28.sanctuary.registry.Decor.POKE_LAMP) }.getOrElse { b(Blocks.LANTERN) }
    private fun planter(): BlockState = runCatching { com.rickygamer28.sanctuary.registry.Decor.st(com.rickygamer28.sanctuary.registry.Decor.POKE_PLANTER) }.getOrElse { b(Blocks.POTTED_POPPY) }

    /** Trail markers: a little stone post with a green cap, a couple of blocks on from a spot, on its side of the path. */
    private fun marker(level: ServerLevel, s: Sanctuary, p: BiomeDresser.RoutePoint, side: Int): Boolean {
        val x = floor(p.x + p.dx * 2.5 + p.dz * side * 2.8).toInt()
        val z = floor(p.z + p.dz * 2.5 - p.dx * side * 2.8).toInt()
        val a = spot(level, s, x, z) ?: return false
        level.setBlock(a, runCatching { com.rickygamer28.sanctuary.registry.Decor.st(com.rickygamer28.sanctuary.registry.Decor.TRAIL_MARKER) }.getOrElse { return false }, FLAGS)
        s.decor[a.asLong()] = "marker"
        return true
    }

    /** Signs whose arrow was looked at since the server started (older signs all pointed right). */
    private val arrowsLooked = HashSet<Long>()

    /** An older signpost's arrow turned to point along its route, the way to its habitat. */
    private fun fixArrow(level: ServerLevel, s: Sanctuary, pos: BlockPos) {
        val be = level.getBlockEntity(pos) as? SignBlockEntity ?: return
        val text = be.frontText
        val arrow = text.getMessage(3, false).string
        if (arrow != "→" && arrow != "←") return
        val name = text.getMessage(2, false).string
        val zone = s.habitats.keys.firstOrNull { Residents.zoneName(it) == name } ?: return
        val p = BiomeDresser.routePoints(s, zone, STEP).getOrNull(1) ?: return
        // which side of the path it stands on
        val side = if ((pos.x + 0.5 - p.x) * p.dz - (pos.z + 0.5 - p.z) * p.dx >= 0) 1 else -1
        val want = if (side > 0) "→" else "←"
        if (want == arrow) return
        be.setText(text.setMessage(3, Component.literal(want)), true)
        be.setChanged()
        level.sendBlockUpdated(pos, level.getBlockState(pos), level.getBlockState(pos), Block.UPDATE_ALL)
    }

    /** Decorations a rebuild took away: let their route put them up again. */
    private fun heal(level: ServerLevel, s: Sanctuary) {
        if (s.decor.isEmpty()) return
        val missing = ArrayList<Long>()
        for ((packed, kind) in s.decor.entries.take(400)) {
            val p = BlockPos.of(packed)
            if (!level.hasChunk(p.x shr 4, p.z shr 4)) continue
            val st = level.getBlockState(p)
            val ok = when (kind) {
                "bench" -> st.`is`(Blocks.SPRUCE_STAIRS) || com.rickygamer28.sanctuary.compat.Furniture.isFurniture(st)
                "flowers", "lamp" -> st.`is`(Blocks.SPRUCE_FENCE)
                "marker" -> com.rickygamer28.sanctuary.world.ValleyBlocks.isDecor(st)
                else -> st.`is`(Blocks.OAK_SIGN)
            }
            // (older lamps and flower posts: a Poké Ball lamp and planter on them now)
            if (ok && kind == "lamp" && level.getBlockState(p.above(2)).`is`(Blocks.LANTERN)) level.setBlock(p.above(2), lampHead(), FLAGS)
            if (ok && kind == "flowers" && level.getBlockState(p.above()).block is net.minecraft.world.level.block.FlowerPotBlock) level.setBlock(p.above(), planter(), FLAGS)
            // (still there, but the ground rose round it since: a sign down in the path, a bench half buried)
            val buried = ok && sunk(level, p)
            if (buried) {
                val air = Blocks.AIR.defaultBlockState()
                val n = when (kind) { "lamp" -> 3; "flowers" -> 2; else -> 1 }
                for (k in n - 1 downTo 0) level.setBlock(p.above(k), air, FLAGS)
                if (s.props[packed] in BENCH_SPOTS) s.props.remove(packed)
            }
            if (!ok || buried) missing += packed
            else if (kind == "sign" && arrowsLooked.add(packed)) fixArrow(level, s, p)
            // (benches put up before residents sat on them: spots of their own now)
            else if (kind == "bench" && !s.props.containsKey(packed))
                s.props[packed] = if (st.`is`(Blocks.SPRUCE_STAIRS)) "bench" else if (net.minecraft.core.registries.BuiltInRegistries.BLOCK.getKey(st.block).path.endsWith("_table")) "furni_table" else "furni_chair"
        }
        if (missing.isEmpty()) return
        for (m in missing) { s.decor.remove(m); if (s.props[m] in BENCH_SPOTS) s.props.remove(m) }
        // redo the routes those were on (the ones still standing are skipped: their spots aren't free)
        s.decorDone.clear()
    }

    /** Lantern posts around every landmark. */
    private fun lights(level: ServerLevel, s: Sanctuary) {
        for ((zone, packed) in s.landmarks) {
            if (packed == Landmarks.NONE || zone in s.litLandmarks || TownBuildings.isBuilding(zone)) continue
            val c = BlockPos.of(packed)
            if (!level.hasChunk((c.x - 8) shr 4, (c.z - 8) shr 4) || !level.hasChunk((c.x + 8) shr 4, (c.z + 8) shr 4)) continue
            val soul = zone == "ghost" || zone == "dark" || zone == "shadow" || zone == "eldritch"
            for ((dx, dz) in listOf(6 to 0, -6 to 0, 0 to 6, 0 to -6)) {
                val x = c.x + dx
                val z = c.z + dz
                val pos = BlockPos(x, level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, x, z), z)
                val below = level.getBlockState(pos.below())
                if (!BiomeDresser.isNatural(below) || !below.fluidState.isEmpty) continue
                if (!(1..3).all { level.getBlockState(pos.above(it - 1)).isAir }) continue
                level.setBlock(pos, b(Blocks.SPRUCE_FENCE), FLAGS)
                level.setBlock(pos.above(), b(Blocks.SPRUCE_FENCE), FLAGS)
                level.setBlock(pos.above(2), if (soul) b(Blocks.SOUL_LANTERN) else lampHead(), FLAGS)
            }
            s.litLandmarks += zone
            Sanctuaries.data(level).setDirty()
            return
        }
    }
}
