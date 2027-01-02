package com.rickygamer28.sanctuary.world

import com.rickygamer28.sanctuary.Sanctuaries
import com.rickygamer28.sanctuary.data.Sanctuary
import com.rickygamer28.sanctuary.life.Requests
import com.rickygamer28.sanctuary.life.Residents
import net.minecraft.core.BlockPos
import net.minecraft.core.Direction
import net.minecraft.network.chat.Component
import net.minecraft.server.level.ServerLevel
import com.rickygamer28.sanctuary.block.BenchPart
import com.rickygamer28.sanctuary.block.PathStyle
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
 * What the Valley Heart adds to the valley once it's built: benches, flower stands, signposts, lamp posts, trail
 * markers, berry crates and a statue of the habitat's type along the routes, and lamp posts around the landmarks. They go up a bit at a time where the ground is loaded, and come back if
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
                    // the route's number on a stone where it starts
                    if (i == 1 && !last) add("$zone#$i#N" to "number")
                    // halfway along, a statue of the habitat's type; now and then a crate of berries with a basket on it
                    if (!last && i != 1 && i == points.size / 2) add("$zone#$i#S" to "statue")
                    if (!last && i != 1 && i % 4 == 3) add("$zone#$i#C" to "crates")
                }
                for ((key, kind) in tasks) {
                    if (key in s.decorDone) continue
                    val ok = runCatching {
                        when (kind) {
                            "bloom" -> bloom(level, s, p)
                            "lamp" -> lamp(level, s, p, -side)
                            "marker" -> marker(level, s, p, side)
                            "statue" -> statue(level, s, zone, p, -side)
                            "crates" -> crates(level, s, zone, p, side)
                            "number" -> number(level, s, zone, p, -side)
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
                // (along the path: never straight out from it, where the way is more across than along)
                val along = Direction.getNearest(p.dx, 0.0, p.dz).let { if (it.axis == away.axis) away.clockWise else it }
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
                    // the route's own bench, two long, looking out at the path
                    val facing = away.opposite
                    val cLeft = along == facing.counterClockWise
                    val D = com.rickygamer28.sanctuary.registry.Decor
                    val style = styleAt(s, a.x, a.z)
                    val pa = runCatching { D.bench(facing, if (cLeft) BenchPart.RIGHT else BenchPart.LEFT, style) }.getOrNull()
                    val pc = runCatching { D.bench(facing, if (cLeft) BenchPart.LEFT else BenchPart.RIGHT, style) }.getOrNull()
                    if (pa != null && pc != null) { level.setBlock(a, pa, FLAGS); level.setBlock(c, pc, FLAGS) }
                    else { val stair = b(Blocks.SPRUCE_STAIRS).setValue(StairBlock.FACING, away); level.setBlock(a, stair, FLAGS); level.setBlock(c, stair, FLAGS) }
                    for (q in listOf(a, c)) s.decor[q.asLong()] = "bench"
                    // (residents sit on it now and then)
                    s.props[a.asLong()] = "bench"
                }
                placedNow = true
            }
            "flowers" -> {
                // a flower stand, its front to the path
                val a = spot(level, s, bx, bz) ?: return
                val stand = runCatching { com.rickygamer28.sanctuary.registry.Decor.flowerStand(away.opposite, styleAt(s, a.x, a.z)) }.getOrNull()
                if (stand != null) level.setBlock(a, stand, FLAGS)
                else { if (!level.getBlockState(a.above(2)).isAir) return; level.setBlock(a, b(Blocks.SPRUCE_FENCE), FLAGS); level.setBlock(a.above(), planter(), FLAGS) }
                s.decor[a.asLong()] = "flowers"
                placedNow = true
            }
            "sign" -> {
                val a = spot(level, s, bx, bz) ?: return
                // the sign's writing faces the path; it stands on the route's signpost, at eye height
                val angle = atan2(nx, -nz)
                val rot = Math.floorMod((angle / (Math.PI / 8)).roundToInt(), 16)
                val D = com.rickygamer28.sanctuary.registry.Decor
                val style = styleAt(s, a.x, a.z)
                val post = runCatching { D.signpost(style) }.getOrNull()
                val board = runCatching { D.textBlock(D.ROUTE_SIGN, away.opposite, style) }.getOrNull()
                val name = Residents.zoneName(zone)
                // (the arrow points along the route, the way to the habitat, as seen by someone reading it from the path:
                // their right hand is along the route on one side of it, back along it on the other)
                val lines = if (last) listOf("Welcome to", "the", name, "") else listOf("This way to", "the", name, if (side > 0) "→" else "←")
                // the route's own sign, on its signpost
                if (post != null && board != null && level.getBlockState(a.above(2)).isAir) {
                    level.setBlock(a, post, FLAGS); level.setBlock(a.above(), board, FLAGS)
                    D.write(level, a.above(), lines)
                    s.decor[a.asLong()] = "sign"
                    placedNow = true
                    return
                }
                val at = if (post != null && level.getBlockState(a.above(2)).isAir) { level.setBlock(a, post, FLAGS); a.above() } else a
                level.setBlock(at, b(Blocks.OAK_SIGN).setValue(StandingSignBlock.ROTATION, rot), FLAGS)
                (level.getBlockEntity(at) as? SignBlockEntity)?.let { be ->
                    var text = SignText()
                    lines.forEachIndexed { i, l -> text = text.setMessage(i, Component.literal(l)) }
                    be.setText(text, true)
                    be.setWaxed(true)
                    be.setChanged()
                    level.sendBlockUpdated(at, level.getBlockState(at), level.getBlockState(at), Block.UPDATE_ALL)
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
        val style = styleAt(s, a.x, a.z)
        post(level, a, style, lampHead(style))
        s.decor[a.asLong()] = "lamp"
        return true
    }

    /**
     * The look of the route's decorations at (x, z): the habitat's own there, the town's in the town, timber in the
     * meadows between.
     */
    fun styleAt(s: Sanctuary, x: Int, z: Int): PathStyle {
        val hit = ZoneLayout.locate(s, x, z) ?: return PathStyle.TIMBER
        if (hit.zone == ZoneLayout.HUB) return if (hit.dist <= s.size.hubRadius) PathStyle.TOWN else PathStyle.TIMBER
        return PathStyle.of(hit.zone)
    }

    /** A lamp post two high at [a] with [lamp] on it (or, without the valley's posts, spruce fences). */
    private fun post(level: ServerLevel, a: BlockPos, style: PathStyle, lamp: BlockState) {
        val D = com.rickygamer28.sanctuary.registry.Decor
        val foot = runCatching { D.lampPost(true, style) }.getOrNull()
        val length = runCatching { D.lampPost(false, style) }.getOrNull()
        if (foot != null && length != null) { level.setBlock(a, foot, FLAGS); level.setBlock(a.above(), length, FLAGS) }
        else { level.setBlock(a, b(Blocks.SPRUCE_FENCE), FLAGS); level.setBlock(a.above(), b(Blocks.SPRUCE_FENCE), FLAGS); runCatching { Shapes.settle(level, listOf(a, a.above())) } }
        level.setBlock(a.above(2), lamp, FLAGS)
    }
    private fun isPost(st: BlockState) = st.`is`(Blocks.SPRUCE_FENCE) || runCatching { st.`is`(com.rickygamer28.sanctuary.registry.Decor.LAMP_POST.get()) }.getOrDefault(false)
    private fun isBlock(st: BlockState, r: com.rickygamer28.sanctuary.Reg<out Block>) = runCatching { st.`is`(r.get()) }.getOrDefault(false)

    /** Halfway along a route: a statue of its habitat's type, looking at the path (only the habitats with a type). */
    private fun statue(level: ServerLevel, s: Sanctuary, zone: String, p: BiomeDresser.RoutePoint, side: Int): Boolean {
        val D = com.rickygamer28.sanctuary.registry.Decor
        val r = D.statue(zone) ?: return true
        val x = floor(p.x - p.dx * 2.8 + p.dz * side * 3.4).toInt()
        val z = floor(p.z - p.dz * 2.8 - p.dx * side * 3.4).toInt()
        val a = spot(level, s, x, z) ?: return false
        val toPath = Direction.getNearest(-p.dz * side, 0.0, p.dx * side)
        level.setBlock(a, runCatching { r.get().defaultBlockState().setValue(net.minecraft.world.level.block.HorizontalDirectionalBlock.FACING, toPath) }.getOrElse { return false }, FLAGS)
        s.decor[a.asLong()] = "statue"
        return true
    }

    /** Where a route starts: a stone with its number (the habitats' order round the town) and where it goes. */
    private fun number(level: ServerLevel, s: Sanctuary, zone: String, p: BiomeDresser.RoutePoint, side: Int): Boolean {
        val D = com.rickygamer28.sanctuary.registry.Decor
        val order = ZoneLayout.ring(s).filter { it in s.habitats }
        val n = order.indexOf(zone) + 1
        if (n <= 0) return true
        val x = floor(p.x - p.dx * 1.5 + p.dz * side * 3.2).toInt()
        val z = floor(p.z - p.dz * 1.5 - p.dx * side * 3.2).toInt()
        val a = spot(level, s, x, z) ?: return false
        val toPath = Direction.getNearest(-p.dz * side, 0.0, p.dx * side)
        level.setBlock(a, runCatching { D.textBlock(D.ROUTE_STONE, toPath, styleAt(s, a.x, a.z)) }.getOrElse { return false }, FLAGS)
        D.write(level, a, listOf("ROUTE", "$n", Residents.zoneName(zone)))
        s.decor[a.asLong()] = "number"
        return true
    }

    /** A crate of berries by the path, an apricorn basket on it (the berry the habitat's name picks). */
    private fun crates(level: ServerLevel, s: Sanctuary, zone: String, p: BiomeDresser.RoutePoint, side: Int): Boolean {
        val D = com.rickygamer28.sanctuary.registry.Decor
        val x = floor(p.x - p.dx * 2.8 + p.dz * side * 3.4).toInt()
        val z = floor(p.z - p.dz * 2.8 - p.dx * side * 3.4).toInt()
        val a = spot(level, s, x, z) ?: return false
        val crate = runCatching { D.st(D.BERRY_CRATES.getValue(D.BERRIES[Math.floorMod(zone.hashCode(), D.BERRIES.size)])) }.getOrElse { return false }
        val toPath = Direction.getNearest(-p.dz * side, 0.0, p.dx * side)
        level.setBlock(a, crate, FLAGS)
        runCatching { level.setBlock(a.above(), D.st(D.APRICORN_BASKET).setValue(net.minecraft.world.level.block.HorizontalDirectionalBlock.FACING, toPath.clockWise), FLAGS) }
        s.decor[a.asLong()] = "crates"
        return true
    }

    /** The valley's own lamp (a Poké Ball lamp), and its planter, or the plain ones if they aren't there. */
    private fun lampHead(style: PathStyle = PathStyle.TOWN): BlockState = runCatching { com.rickygamer28.sanctuary.registry.Decor.lampFor(style) }.getOrElse { b(Blocks.LANTERN) }
    private fun planter(): BlockState = runCatching { com.rickygamer28.sanctuary.registry.Decor.st(com.rickygamer28.sanctuary.registry.Decor.POKE_PLANTER) }.getOrElse { b(Blocks.POTTED_POPPY) }

    /** Trail markers: a little stone post with a green cap, a couple of blocks on from a spot, on its side of the path. */
    private fun marker(level: ServerLevel, s: Sanctuary, p: BiomeDresser.RoutePoint, side: Int): Boolean {
        val x = floor(p.x + p.dx * 2.5 + p.dz * side * 2.8).toInt()
        val z = floor(p.z + p.dz * 2.5 - p.dx * side * 2.8).toInt()
        val a = spot(level, s, x, z) ?: return false
        level.setBlock(a, runCatching { com.rickygamer28.sanctuary.registry.Decor.marker(styleAt(s, a.x, a.z)) }.getOrElse { return false }, FLAGS)
        s.decor[a.asLong()] = "marker"
        return true
    }

    /** Signs whose arrow was looked at since the server started (older signs all pointed right). */
    private val arrowsLooked = HashSet<Long>()

    /** An older signpost's arrow turned to point along its route, the way to its habitat. */
    private fun fixArrow(level: ServerLevel, s: Sanctuary, pos: BlockPos) {
        val D = com.rickygamer28.sanctuary.registry.Decor
        if (D.isText(level.getBlockState(pos))) {
            // (the route's own sign)
            val lines = D.lines(level, pos)
            val arrow = lines.getOrNull(3) ?: return
            if (arrow != "→" && arrow != "←") return
            val zone = s.habitats.keys.firstOrNull { Residents.zoneName(it) == lines.getOrNull(2) } ?: return
            val p = BiomeDresser.routePoints(s, zone, STEP).getOrNull(1) ?: return
            val side = if ((pos.x + 0.5 - p.x) * p.dz - (pos.z + 0.5 - p.z) * p.dx >= 0) 1 else -1
            val want = if (side > 0) "→" else "←"
            if (want != arrow) D.write(level, pos, lines.take(3) + want)
            return
        }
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

    /** An older route decoration (spruce fences, stairs, a sign on the ground) made the route's own one, where it stands. */
    private fun upgrade(level: ServerLevel, s: Sanctuary, p: BlockPos, kind: String, st: BlockState) {
        val D = com.rickygamer28.sanctuary.registry.Decor
        when (kind) {
            "lamp" -> if (st.`is`(Blocks.SPRUCE_FENCE) && level.getBlockState(p.above()).`is`(Blocks.SPRUCE_FENCE)) {
                level.setBlock(p, D.lampPost(true), FLAGS); level.setBlock(p.above(), D.lampPost(false), FLAGS)
            }
            "flowers" -> if (st.`is`(Blocks.SPRUCE_FENCE)) {
                level.setBlock(p.above(), Blocks.AIR.defaultBlockState(), FLAGS)
                level.setBlock(p, D.flowerStand(towardPath(s, p)), FLAGS)
            }
            // (the bench's facing is the way its seat looks: the stair's back was the other way; the two join up)
            "bench" -> if (st.`is`(Blocks.SPRUCE_STAIRS)) level.setBlock(p, D.bench(st.getValue(StairBlock.FACING).opposite), FLAGS)
            // (an oak sign on the ground, or on a signpost: the route's own sign on its signpost now, the same writing on it)
            "sign" -> {
                val onPost = isBlock(st, D.ROUTE_SIGNPOST) && level.getBlockState(p.above()).`is`(Blocks.OAK_SIGN)
                val onGround = st.`is`(Blocks.OAK_SIGN) && level.getBlockState(p.above()).isAir && level.getBlockState(p.above(2)).isAir
                if (!onPost && !onGround) return
                val at = if (onPost) p.above() else p
                val old = level.getBlockState(at)
                val be = level.getBlockEntity(at) as? SignBlockEntity ?: return
                val lines = (0 until 4).map { be.frontText.getMessage(it, false).string }
                val facing = Direction.fromYRot(net.minecraft.world.level.block.state.properties.RotationSegment.convertToDegrees(old.getValue(StandingSignBlock.ROTATION)).toDouble())
                level.setBlock(p.above(), D.textBlock(D.ROUTE_SIGN, facing), FLAGS)
                level.setBlock(p, D.st(D.ROUTE_SIGNPOST), FLAGS)
                D.write(level, p.above(), lines)
            }
        }
    }

    /**
     * A route decoration at [p] (and what's stacked on it) given the look of the habitat it stands in; a lamp post out in
     * the habitats has a lantern on it instead of the town's Poké Ball lamp.
     */
    private fun restyle(level: ServerLevel, s: Sanctuary, p: BlockPos, kind: String) {
        val D = com.rickygamer28.sanctuary.registry.Decor
        val style = styleAt(s, p.x, p.z)
        val n = when (kind) { "lamp" -> 2; "sign" -> 2; else -> 1 }
        for (k in 0 until n) {
            val q = p.above(k)
            val st = level.getBlockState(q)
            if (st.hasProperty(PathStyle.STYLE) && st.getValue(PathStyle.STYLE) != style) level.setBlock(q, st.setValue(PathStyle.STYLE, style), FLAGS)
        }
        if (kind == "lamp") {
            val top = p.above(2)
            val head = level.getBlockState(top)
            if (style != PathStyle.TOWN && isBlock(head, D.POKE_LAMP)) level.setBlock(top, lampHead(style), FLAGS)
        }
    }

    /** The way from [p] to its route's path, the nearest of the four. */
    private fun towardPath(s: Sanctuary, p: BlockPos): Direction =
        Direction.Plane.HORIZONTAL.minBy { d -> BiomeDresser.routeDistance(s, p.x + d.stepX * 2, p.z + d.stepZ * 2) }

    /** Decorations a rebuild took away: let their route put them up again. */
    private fun heal(level: ServerLevel, s: Sanctuary) {
        if (s.decor.isEmpty()) return
        val missing = ArrayList<Long>()
        for ((packed, kind) in s.decor.entries.take(400)) {
            val p = BlockPos.of(packed)
            if (!level.hasChunk(p.x shr 4, p.z shr 4)) continue
            val D = com.rickygamer28.sanctuary.registry.Decor
            var st = level.getBlockState(p)
            val ok = when (kind) {
                "bench" -> st.`is`(Blocks.SPRUCE_STAIRS) || isBlock(st, D.ROUTE_BENCH) || com.rickygamer28.sanctuary.compat.Furniture.isFurniture(st)
                "flowers" -> st.`is`(Blocks.SPRUCE_FENCE) || isBlock(st, D.FLOWER_STAND)
                "lamp" -> isPost(st)
                "marker", "statue", "crates", "number" -> com.rickygamer28.sanctuary.world.ValleyBlocks.isDecor(st)
                else -> st.`is`(Blocks.OAK_SIGN) || isBlock(st, D.ROUTE_SIGNPOST) && level.getBlockState(p.above()).let { it.`is`(Blocks.OAK_SIGN) || D.isText(it) }
            }
            // (older lamps and flower posts: a Poké Ball lamp and planter on them now)
            if (ok && kind == "lamp" && styleAt(s, p.x, p.z) == PathStyle.TOWN && level.getBlockState(p.above(2)).`is`(Blocks.LANTERN)) level.setBlock(p.above(2), lampHead(), FLAGS)
            if (ok && kind == "flowers" && level.getBlockState(p.above()).block is net.minecraft.world.level.block.FlowerPotBlock) level.setBlock(p.above(), planter(), FLAGS)
            // (older ones of wood and fences: the route's own lamp posts, benches, flower stands and signposts now)
            if (ok) { runCatching { upgrade(level, s, p, kind, st) }; runCatching { restyle(level, s, p, kind) }; st = level.getBlockState(p) }
            // (still there, but the ground rose round it since: a sign down in the path, a bench half buried)
            val buried = ok && sunk(level, p)
            if (buried) {
                val air = Blocks.AIR.defaultBlockState()
                val n = when (kind) {
                    "lamp" -> 3
                    "flowers" -> if (st.`is`(Blocks.SPRUCE_FENCE)) 2 else 1
                    "sign" -> if (st.`is`(Blocks.OAK_SIGN)) 1 else 2
                    "crates" -> 2
                    else -> 1
                }
                for (k in n - 1 downTo 0) level.setBlock(p.above(k), air, FLAGS)
                if (s.props[packed] in BENCH_SPOTS) s.props.remove(packed)
            }
            if (!ok || buried) missing += packed
            else if (kind == "sign" && arrowsLooked.add(packed)) fixArrow(level, s, if (st.`is`(Blocks.OAK_SIGN)) p else p.above())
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
                val style = styleAt(s, pos.x, pos.z)
                post(level, pos, style, if (soul) b(Blocks.SOUL_LANTERN) else lampHead(style))
            }
            s.litLandmarks += zone
            Sanctuaries.data(level).setDirty()
            return
        }
    }
}
