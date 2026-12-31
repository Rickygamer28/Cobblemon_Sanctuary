package com.rickygamer28.sanctuary.world

import com.rickygamer28.sanctuary.SanctuaryConfig
import com.rickygamer28.sanctuary.data.Sanctuary
import com.rickygamer28.sanctuary.world.TownBuildings.B
import net.minecraft.core.BlockPos
import net.minecraft.core.Direction
import net.minecraft.core.registries.BuiltInRegistries
import net.minecraft.resources.ResourceLocation
import net.minecraft.world.item.ItemStack
import net.minecraft.world.level.block.AnvilBlock
import net.minecraft.world.level.block.Block
import net.minecraft.world.level.block.Blocks
import net.minecraft.world.level.block.DoorBlock
import net.minecraft.world.level.block.EndRodBlock
import net.minecraft.world.level.block.FaceAttachedHorizontalDirectionalBlock
import net.minecraft.world.level.block.LecternBlock
import net.minecraft.world.level.block.RotatedPillarBlock
import net.minecraft.world.level.block.SlabBlock
import net.minecraft.world.level.block.state.BlockState
import net.minecraft.world.level.block.state.properties.AttachFace
import net.minecraft.world.level.block.state.properties.BlockStateProperties
import net.minecraft.world.level.block.state.properties.DoubleBlockHalf
import net.minecraft.world.level.block.state.properties.SlabType
import java.util.PriorityQueue
import kotlin.math.abs

/**
 * The town's buildings that other mods bring, each up while its mod (and its part of valley life) is:
 *  - the Fusion Lab (Project Fusion): a splicestone hall with a real Fuser, two Mutation Chambers piped into it, and
 *    helix blooms; fusion residents like to come and look;
 *  - the Observatory (Enhanced Celestials): a stone tower under a green copper dome with a telescope through its slit;
 *    on a moon's night the residents gather there;
 *  - the Workers' Yard (Cobbleworkers / Cobblebase): a work shed and yard where resting workers take a break;
 *  - the Battle Arena (Radical Cobblemon Trainers): a marked-out field with stands, where visiting trainers wait;
 *  - the Expedition Outpost (Cobblemon Expeditions): a camp with a tent and a campfire, where explorers come home;
 *  - the Merchant's Stall (CobbleDollars): a striped stall where the Cobble Merchant keeps shop.
 * The owner can turn them all off ("Mod buildings"); one whose mod or part is off is taken down again.
 */
object ModBuildings {
    /** The kinds, in the order they're put up. */
    val KINDS = listOf("lab", "observatory", "yard", "arena", "outpost", "stall")

    private fun cfg(v: net.neoforged.neoforge.common.ModConfigSpec.BooleanValue) = runCatching { v.get() }.getOrDefault(true)

    /** Is there a mod here that brings one of these buildings (for the owner's switch)? */
    val anyMod: Boolean by lazy {
        com.rickygamer28.sanctuary.compat.ProjectFusionBridge.present || com.rickygamer28.sanctuary.compat.MoonEvents.present ||
            com.rickygamer28.sanctuary.compat.Workers.present || com.rickygamer28.sanctuary.compat.TrainerVisits.present ||
            com.rickygamer28.sanctuary.life.Expeditions.present || com.rickygamer28.sanctuary.compat.CobbleDollars.present
    }

    /** The mods' buildings this server can have (for the owner's switch's description). */
    fun names(): List<String> = KINDS.filter { modHere(it) }.map { label(it) }

    fun modHere(kind: String): Boolean = when (kind) {
        "lab" -> com.rickygamer28.sanctuary.compat.ProjectFusionBridge.present
        "observatory" -> com.rickygamer28.sanctuary.compat.MoonEvents.present
        "yard" -> com.rickygamer28.sanctuary.compat.Workers.present
        "arena" -> com.rickygamer28.sanctuary.compat.TrainerVisits.present
        "outpost" -> com.rickygamer28.sanctuary.life.Expeditions.present
        "stall" -> com.rickygamer28.sanctuary.compat.CobbleDollars.present
        else -> false
    }

    /** Should [kind] be up in this valley now? (the town's own buildings always; the Relic Shrine with Shadow hearts on) */
    fun wanted(s: Sanctuary, kind: String): Boolean = when (kind) {
        "relic" -> com.rickygamer28.sanctuary.compat.ShadowedHearts.shrineOn(s)
        "lab" -> s.on("modbuildings") && com.rickygamer28.sanctuary.compat.ProjectFusionBridge.present
        "observatory" -> s.on("modbuildings") && com.rickygamer28.sanctuary.compat.MoonEvents.present && cfg(SanctuaryConfig.moonEvents)
        "yard" -> s.on("modbuildings") && com.rickygamer28.sanctuary.compat.Workers.active(s)
        "arena" -> s.on("modbuildings") && com.rickygamer28.sanctuary.compat.TrainerVisits.present && cfg(SanctuaryConfig.trainerVisits) && s.on("trainers")
        "outpost" -> s.on("modbuildings") && com.rickygamer28.sanctuary.life.Expeditions.present
        "stall" -> s.on("modbuildings") && com.rickygamer28.sanctuary.compat.CobbleDollars.merchantOn(s)
        else -> true
    }

    fun label(kind: String): String = MapMarkers.title(kind)

    fun half(kind: String): Int = when (kind) { "lab" -> 7; "arena" -> 7; "stall" -> 3; else -> 5 }

    /** The block at each building's base (the town checks it's still standing). */
    fun floorBlock(kind: String): Block = when (kind) {
        "lab" -> labTiles()
        "observatory" -> Blocks.CHISELED_STONE_BRICKS
        "yard" -> Blocks.SPRUCE_PLANKS
        "arena" -> Blocks.WHITE_CONCRETE
        "outpost" -> Blocks.COBBLESTONE
        else -> Blocks.STRIPPED_SPRUCE_LOG
    }

    /** Every vanilla block these are made of (so the valley's cleanup leaves them be). */
    val BLOCKS: Set<Block> = setOf(
        Blocks.PRISMARINE_BRICKS, Blocks.DARK_PRISMARINE, Blocks.DARK_PRISMARINE_SLAB, Blocks.CYAN_STAINED_GLASS, Blocks.SEA_LANTERN,
        Blocks.BREWING_STAND, Blocks.LECTERN, Blocks.BOOKSHELF, Blocks.MOSS_BLOCK, Blocks.CHISELED_STONE_BRICKS, Blocks.STONE_BRICKS,
        Blocks.SMOOTH_STONE, Blocks.SMOOTH_STONE_SLAB, Blocks.POLISHED_DEEPSLATE, Blocks.POLISHED_DEEPSLATE_WALL, Blocks.WAXED_OXIDIZED_CUT_COPPER,
        Blocks.WAXED_CUT_COPPER, Blocks.END_ROD, Blocks.LIGHT_BLUE_STAINED_GLASS, Blocks.CARTOGRAPHY_TABLE, Blocks.LANTERN, Blocks.SPRUCE_DOOR,
        Blocks.SPRUCE_PLANKS, Blocks.SPRUCE_LOG, Blocks.SPRUCE_SLAB, Blocks.DARK_OAK_SLAB, Blocks.COARSE_DIRT, Blocks.GRAVEL, Blocks.CRAFTING_TABLE,
        Blocks.SMITHING_TABLE, Blocks.GRINDSTONE, Blocks.BARREL, Blocks.HAY_BLOCK, Blocks.STRIPPED_SPRUCE_LOG, Blocks.RAW_IRON_BLOCK,
        Blocks.RAW_COPPER_BLOCK, Blocks.ANVIL, Blocks.COMPOSTER, Blocks.WHITE_CONCRETE, Blocks.RED_CONCRETE, Blocks.BLUE_CONCRETE,
        Blocks.GRASS_BLOCK, Blocks.SMOOTH_STONE, Blocks.STONE_BRICK_STAIRS, Blocks.SPRUCE_FENCE, Blocks.RED_WOOL, Blocks.BLUE_WOOL,
        Blocks.COBBLESTONE, Blocks.CAMPFIRE, Blocks.WHITE_WOOL, Blocks.BROWN_WOOL, Blocks.RED_CARPET, Blocks.GREEN_WOOL, Blocks.CHEST,
        Blocks.DIRT_PATH, Blocks.POTTED_RED_TULIP, Blocks.POTTED_DANDELION, Blocks.YELLOW_WOOL, Blocks.SPRUCE_TRAPDOOR, Blocks.OAK_SIGN,
    )

    /** Project Fusion's blocks the lab is built of (they belong in the valley too). */
    private val FUSION_BUILT = setOf("splicestone_bricks", "polished_splicestone", "splicestone_tiles", "chiseled_splicestone",
        "chimerite_block", "polished_splicestone_slab", "mutagenic_terrain", "helix_bloom")

    /** Is this one of the other mods' blocks a building put up (the lab's splicestone…)? */
    fun isBuiltOf(id: ResourceLocation): Boolean = id.namespace == FUSION && id.path in FUSION_BUILT

    private const val FUSION = "cobblemon_project_fusion"
    private fun fusion(path: String): Block? = BuiltInRegistries.BLOCK.getOptional(ResourceLocation.fromNamespaceAndPath(FUSION, path)).orElse(null)
    private fun labTiles(): Block = fusion("splicestone_tiles") ?: Blocks.PRISMARINE_BRICKS

    private fun b(block: Block): BlockState = block.defaultBlockState()
    private fun topSlab(block: Block): BlockState = block.defaultBlockState().let { if (it.hasProperty(SlabBlock.TYPE)) it.setValue(SlabBlock.TYPE, SlabType.TOP) else it }
    private fun log(block: Block, axis: Direction.Axis): BlockState = block.defaultBlockState().setValue(RotatedPillarBlock.AXIS, axis)

    /** Builds [kind] (the floor is already levelled). The blocks of other mods it put down are [Sanctuary.fixtures]. */
    internal fun build(c: B, s: Sanctuary, kind: String) {
        val fixed = HashSet<Long>()
        when (kind) {
            "lab" -> lab(c, s, fixed)
            "observatory" -> observatory(c, s)
            "yard" -> yard(c, s)
            "arena" -> arena(c, s)
            "outpost" -> outpost(c, s)
            "stall" -> stall(c)
        }
        if (fixed.isEmpty()) s.fixtures.remove(kind) else s.fixtures[kind] = fixed
    }

    // ================================================================== the Fusion Lab

    private fun lab(c: B, s: Sanctuary, fixed: MutableSet<Long>) {
        val bricks = fusion("splicestone_bricks") ?: Blocks.PRISMARINE_BRICKS
        val polished = fusion("polished_splicestone") ?: Blocks.DARK_PRISMARINE
        val tiles = labTiles()
        val helix = fusion("chiseled_splicestone") ?: Blocks.CHISELED_STONE_BRICKS
        val chimerite = fusion("chimerite_block") ?: Blocks.SEA_LANTERN
        val slab = fusion("polished_splicestone_slab") ?: Blocks.DARK_PRISMARINE_SLAB
        val h = 7
        // the floor: splicestone tiles, a polished ring round the machine, brick at the edge
        for (x in -h..h) for (z in -h..h) {
            val ring = abs(x) <= 5 && z in -2..3 && (abs(x) == 5 || z == -2 || z == 3)
            c.set(x, 0, z, if (abs(x) == h || abs(z) == h) bricks else if (ring) polished else tiles)
        }
        // the walls: polished pillars with a helix in them, brick between, big cyan windows
        fun pillar(x: Int, z: Int) = (abs(x) == h && abs(z) == h) || (abs(z) == h && abs(x) == 3) || (abs(x) == h && abs(z) == 3)
        for (y in 1..6) for (x in -h..h) for (z in -h..h) {
            if (abs(x) != h && abs(z) != h) continue
            val door = z == -h && abs(x) <= 1 && y <= 3
            if (door) continue
            val st = when {
                pillar(x, z) -> if (y == 3) helix else polished
                z == -h && abs(x) == 2 && y <= 4 -> polished
                z == -h && abs(x) <= 1 && y == 4 -> if (x == 0) chimerite else helix
                y == 5 -> polished
                y in 2..4 -> Blocks.CYAN_STAINED_GLASS
                else -> bricks
            }
            c.set(x, y, z, st)
        }
        // the roof: flat, with a skylight over the machine and lights let into it, and a low parapet
        for (x in -h..h) for (z in -h..h) {
            val edge = abs(x) == h || abs(z) == h
            val sky = abs(x) <= 2 && z in -1..4
            val light = abs(x) == 5 && (abs(z) == 5 || z == 0)
            c.set(x, 7, z, when { edge -> polished; sky -> Blocks.CYAN_STAINED_GLASS; light -> Blocks.SEA_LANTERN; else -> bricks })
            if (edge) c.set(x, 8, z, b(slab))
        }
        // benches along the sides of the viewing floor: a brewing counter, and a reading corner
        for (z in -5..-3) c.set(-6, 1, z, topSlab(slab))
        c.set(-6, 2, -4, Blocks.BREWING_STAND)
        c.set(6, 1, -5, Blocks.BOOKSHELF); c.set(6, 2, -5, Blocks.BOOKSHELF); c.set(6, 1, -3, Blocks.BOOKSHELF)
        c.set(6, 1, -4, Blocks.LECTERN.defaultBlockState().setValue(LecternBlock.FACING, Direction.WEST))
        // planters of mutagenic terrain with helix blooms in the corners (the bloom only where it can grow)
        val terrain = fusion("mutagenic_terrain")
        val bloom = fusion("helix_bloom")
        if (terrain != null) for ((x, z) in listOf(-6 to -6, 6 to -6, -6 to 6, 6 to 6)) {
            c.set(x, 0, z, terrain)
            if (bloom != null) {
                val p = c.pos(x, 1, z)
                val st = bloom.defaultBlockState()
                if (st.canSurvive(c.level, p)) c.level.setBlock(p, st, TownBuildings.FLAGS)
            }
        }
        TownBuildings.sign(c, 2, 1, -h - 1, listOf("", "Fusion Lab", "Fuse Pokémon", "inside"))
        // the machines: the Fuser in the middle facing the door, a Mutation Chamber on each side behind it, piped in
        val anchor = c.pos(0, 1, -1)
        if (!placeFuser(c, anchor, fixed)) return
        s.props[anchor.asLong()] = "fusion_lab"
        val target = runCatching { pipePos(anchor, c.rot.rotate(Direction.NORTH)) }.getOrNull()
        val pipe = fusion("fluid_pipe")
        val chamber = fusion("mutation_chamber")
        if (chamber == null) return
        val chambers = listOf(c.pos(-3, 1, 5), c.pos(3, 1, 5))
        // the pipes first (a chamber sees the pipe above it when it's put down)
        val pipes = LinkedHashSet<BlockPos>()
        if (pipe != null && target != null) for (low in chambers) route(c, low.above(2), target, pipes)?.let { pipes += it }
        for (p in pipes) c.level.setBlock(p, pipe!!.defaultBlockState(), TownBuildings.FLAGS)
        for (low in chambers) runCatching {
            val st = chamber.defaultBlockState()
            c.level.setBlock(low, st, Block.UPDATE_ALL)
            chamber.setPlacedBy(c.level, low, st, null, ItemStack.EMPTY)
            fixed += low.asLong(); fixed += low.above().asLong()
        }
        // then each pipe joins up with what's round it (each other, the chambers, the Fuser's port)
        for (p in pipes) {
            val st = Block.updateFromNeighbourShapes(c.level.getBlockState(p), c.level, p)
            c.level.setBlock(p, st, Block.UPDATE_ALL)
            fixed += p.asLong()
        }
    }

    /** Puts Project Fusion's Fuser up at [anchor] facing the door, the way it puts itself up when placed. */
    private fun placeFuser(c: B, anchor: BlockPos, fixed: MutableSet<Long>): Boolean {
        val fuser = fusion("fuser") ?: return false
        return runCatching {
            var st = fuser.defaultBlockState()
            if (st.hasProperty(BlockStateProperties.HORIZONTAL_FACING)) st = st.setValue(BlockStateProperties.HORIZONTAL_FACING, c.rot.rotate(Direction.NORTH))
            c.level.setBlock(anchor, st, TownBuildings.FLAGS)
            fuser.setPlacedBy(c.level, anchor, st, null, ItemStack.EMPTY)
            // (every part of it, so none can be taken away)
            for (x in -5..5) for (y in 0..7) for (z in -2..4) {
                val p = c.pos(x, y, z)
                if (c.level.getBlockState(p).`is`(fuser)) fixed += p.asLong()
            }
            fixed.isNotEmpty()
        }.onFailure { com.rickygamer28.sanctuary.CobblemonSanctuary.LOGGER.warn("Couldn't put the Fusion Lab's Fuser up: {}", it.toString()) }.getOrDefault(false)
    }

    /** Where a pipe joins the Fuser standing at [anchor] (Project Fusion's own answer). */
    fun pipePos(anchor: BlockPos, facing: Direction): BlockPos =
        Class.forName("com.bigdadguys.projectfusion.FuserBlock").getMethod("pipePos", BlockPos::class.java, Direction::class.java)
            .invoke(null, anchor, facing) as BlockPos

    /**
     * The pipe run from [from] to [to] through the lab's air behind the Fuser, in as few bends as it can (straight
     * runs look like plumbing; a staircase of pipes doesn't), joining [shared] (an earlier run) where it can so the two
     * chambers share one trunk. Null if there's no way.
     */
    private fun route(c: B, from: BlockPos, to: BlockPos, shared: Set<BlockPos>): List<BlockPos>? {
        val (tx, ty, tz) = c.frame(to)
        val (fx, fy, fz) = c.frame(from)
        fun inside(x: Int, y: Int, z: Int) = x in -6..6 && y in 3..6 && z in 2..6
        if (!inside(fx, fy, fz) || !inside(tx, ty, tz)) return null
        val pipe = fusion("fluid_pipe")
        fun free(x: Int, y: Int, z: Int): Boolean {
            val st = c.level.getBlockState(c.pos(x, y, z))
            return st.isAir || (pipe != null && st.`is`(pipe))
        }
        val dirs = listOf(intArrayOf(1, 0, 0), intArrayOf(-1, 0, 0), intArrayOf(0, 1, 0), intArrayOf(0, -1, 0), intArrayOf(0, 0, 1), intArrayOf(0, 0, -1))
        fun key(x: Int, y: Int, z: Int, d: Int) = (((x + 8) * 16 + y) * 16 + (z + 8)) * 8 + d
        val best = HashMap<Int, Int>()
        val back = HashMap<Int, Int>()
        val queue = PriorityQueue<IntArray>(compareBy { it[0] })
        for (d in dirs.indices) { best[key(fx, fy, fz, d)] = 0; queue += intArrayOf(0, fx, fy, fz, d) }
        var end = -1
        while (queue.isNotEmpty()) {
            val e = queue.poll()
            val cost = e[0]; val x = e[1]; val y = e[2]; val z = e[3]; val d = e[4]
            val k = key(x, y, z, d)
            if (cost > (best[k] ?: Int.MAX_VALUE)) continue
            if (x == tx && y == ty && z == tz) { end = k; break }
            for ((nd, v) in dirs.withIndex()) {
                val nx = x + v[0]; val ny = y + v[1]; val nz = z + v[2]
                if (!inside(nx, ny, nz) || !free(nx, ny, nz)) continue
                // (a step along the other run is cheap, a bend dear)
                val nc = cost + (if (c.pos(nx, ny, nz) in shared) 1 else 3) + if (nd != d) 10 else 0
                val nk = key(nx, ny, nz, nd)
                if (nc < (best[nk] ?: Int.MAX_VALUE)) { best[nk] = nc; back[nk] = k; queue += intArrayOf(nc, nx, ny, nz, nd) }
            }
        }
        if (end < 0) return null
        val out = ArrayList<BlockPos>()
        var k = end
        while (true) {
            val rest = k / 8
            val z = rest % 16 - 8; val y = (rest / 16) % 16; val x = rest / 256 - 8
            out += c.pos(x, y, z)
            k = back[k] ?: break
        }
        return out
    }

    // ================================================================== the Observatory

    private fun observatory(c: B, s: Sanctuary) {
        val r = 4
        fun d2(x: Int, z: Int) = x * x + z * z
        for (x in -r..r) for (z in -r..r) if (d2(x, z) <= r * r + 1) {
            val wall = d2(x, z) > (r - 1) * (r - 1) + 1
            c.set(x, 0, z, if (wall) Blocks.STONE_BRICKS else if (x == 0 && z == 0) Blocks.CHISELED_STONE_BRICKS else if ((x + z) % 2 == 0) Blocks.POLISHED_DEEPSLATE else Blocks.SMOOTH_STONE)
            if (!wall) continue
            for (y in 1..5) {
                val window = y == 3 && (x == 0 || z == 0) && !(z < 0 && x == 0)
                c.set(x, y, z, if (window) Blocks.LIGHT_BLUE_STAINED_GLASS else if (y == 5) Blocks.SMOOTH_STONE else Blocks.STONE_BRICKS)
            }
        }
        c.set(0, 0, 0, Blocks.CHISELED_STONE_BRICKS)
        val door = Blocks.SPRUCE_DOOR.defaultBlockState().setValue(DoorBlock.FACING, Direction.NORTH)
        c.set(0, 1, -r, door.setValue(DoorBlock.HALF, DoubleBlockHalf.LOWER)); c.set(0, 2, -r, door.setValue(DoorBlock.HALF, DoubleBlockHalf.UPPER))
        // the dome, green copper, with an open slit to the north for the telescope
        val radius = 4.6
        for (x in -r..r) for (y in 0..5) for (z in -r..r) {
            val d = kotlin.math.sqrt((x * x + y * y * 1.1 + z * z).toDouble())
            if (d > radius || d < radius - 1.15) continue
            if (x == 0 && z <= 0 && y in 1..4) continue
            c.set(x, 5 + y, z, Blocks.WAXED_OXIDIZED_CUT_COPPER)
        }
        // the telescope: a pedestal, a copper tube up through the slit, an eyepiece of light at its tip
        c.set(0, 1, 1, Blocks.POLISHED_DEEPSLATE_WALL); c.set(0, 2, 1, Blocks.POLISHED_DEEPSLATE_WALL)
        c.set(0, 3, 1, Blocks.WAXED_CUT_COPPER); c.set(0, 4, 0, Blocks.WAXED_CUT_COPPER); c.set(0, 5, -1, Blocks.WAXED_CUT_COPPER)
        c.set(0, 6, -2, Blocks.END_ROD.defaultBlockState().setValue(EndRodBlock.FACING, Direction.NORTH))
        // star charts and a reading desk, lanterns
        c.set(2, 1, -1, Blocks.CARTOGRAPHY_TABLE)
        c.set(-2, 1, -1, Blocks.LECTERN.defaultBlockState().setValue(LecternBlock.FACING, Direction.EAST))
        c.set(-2, 1, 2, Blocks.BOOKSHELF); c.set(2, 1, 2, Blocks.BOOKSHELF)
        c.set(-2, 2, 2, Blocks.LANTERN); c.set(2, 2, 2, Blocks.LANTERN)
        s.props[c.pos(0, 1, 1).asLong()] = "observatory"
        TownBuildings.sign(c, 1, 1, -r - 1, listOf("", "Observatory", "Residents gather", "on a moon's night"))
    }

    // ================================================================== the Workers' Yard

    private fun yard(c: B, s: Sanctuary) {
        // the ground: planks under the shed, a yard of coarse dirt and gravel
        for (x in -5..5) for (z in -4..4) c.set(x, 0, z, if (x <= 0) Blocks.SPRUCE_PLANKS else if ((x * 3 + z * 5) % 4 == 0) Blocks.GRAVEL else Blocks.COARSE_DIRT)
        c.set(0, 0, 0, Blocks.SPRUCE_PLANKS)
        // the shed: posts, a back wall, a lean-to roof
        for ((x, z) in listOf(-5 to -4, -5 to 4, 0 to -4, 0 to 4, -5 to 0)) for (y in 1..3) c.set(x, y, z, Blocks.SPRUCE_LOG)
        for (z in -3..3) if (z != 0) for (y in 1..3) c.set(-5, y, z, Blocks.SPRUCE_PLANKS)
        for (x in -6..1) for (z in -5..5) c.set(x, 4, z, if (x == -6 || x == 1 || abs(z) == 5) Blocks.DARK_OAK_SLAB else Blocks.SPRUCE_SLAB)
        c.set(-2, 3, -2, TownBuildings.hanging()); c.set(-2, 3, 2, TownBuildings.hanging())
        // the workbench corner
        c.set(-4, 1, -3, Blocks.CRAFTING_TABLE); c.set(-4, 1, -2, Blocks.SMITHING_TABLE)
        c.set(-4, 1, -1, Blocks.GRINDSTONE.defaultBlockState().setValue(FaceAttachedHorizontalDirectionalBlock.FACE, AttachFace.FLOOR))
        // stores, and the hay workers rest on
        c.set(-4, 1, 2, Blocks.BARREL); c.set(-4, 1, 3, Blocks.BARREL); c.set(-4, 2, 3, Blocks.BARREL)
        c.set(-2, 1, 3, Blocks.HAY_BLOCK); c.set(-1, 1, 3, Blocks.HAY_BLOCK)
        s.props[c.pos(-2, 1, 3).asLong()] = "work_yard"
        s.props[c.pos(-1, 1, 3).asLong()] = "work_yard"
        // the yard: a log pile, finds waiting to be sorted, an anvil and a composter
        for (x in 3..4) c.set(x, 1, 3, log(Blocks.STRIPPED_SPRUCE_LOG, Direction.Axis.X))
        c.set(3, 2, 3, log(Blocks.STRIPPED_SPRUCE_LOG, Direction.Axis.X))
        c.set(3, 1, -3, Blocks.RAW_IRON_BLOCK); c.set(4, 1, -3, Blocks.RAW_COPPER_BLOCK); c.set(4, 1, -2, Blocks.BARREL)
        c.set(2, 1, 0, Blocks.ANVIL.defaultBlockState().setValue(AnvilBlock.FACING, Direction.EAST))
        c.set(4, 1, 0, Blocks.COMPOSTER)
        TownBuildings.sign(c, 1, 1, -6, listOf("", "Workers' Yard", "Workers rest", "here"))
    }

    // ================================================================== the Battle Arena

    private fun arena(c: B, s: Sanctuary) {
        // the field: grass, white lines, a centre circle, a red box at the far end (the trainer's) and a blue one (yours)
        for (x in -6..6) for (z in -7..7) {
            val line = (abs(x) == 5 && abs(z) <= 6) || (abs(z) == 6 && abs(x) <= 5) || (z == 0 && abs(x) <= 5) ||
                (abs(x) <= 5 && abs(z) <= 6 && (x * x + z * z) in 4..6)
            val box = abs(x) <= 1 && abs(z) == 5
            c.set(x, 0, z, when {
                box -> if (z > 0) Blocks.RED_CONCRETE else Blocks.BLUE_CONCRETE
                line -> Blocks.WHITE_CONCRETE
                abs(x) > 5 || abs(z) > 6 -> Blocks.SMOOTH_STONE
                else -> Blocks.GRASS_BLOCK
            })
        }
        c.set(0, 0, 0, Blocks.WHITE_CONCRETE)
        // the stands on both long sides: two rows of seats facing the field
        for (side in listOf(-1, 1)) for (z in -5..5) {
            val facing = if (side > 0) Direction.EAST else Direction.WEST
            c.set(6 * side, 1, z, TownBuildings.stairs(Blocks.STONE_BRICK_STAIRS, facing))
            c.set(7 * side, 0, z, Blocks.STONE_BRICKS)
            c.set(7 * side, 1, z, Blocks.STONE_BRICKS)
            c.set(7 * side, 2, z, TownBuildings.stairs(Blocks.STONE_BRICK_STAIRS, facing))
        }
        // floodlights at the corners, and a team flag at each end
        for (x in listOf(-6, 6)) for (z in listOf(-7, 7)) { for (y in 1..4) c.set(x, y, z, Blocks.SPRUCE_FENCE); c.set(x, 5, z, Blocks.LANTERN) }
        for ((z, wool) in listOf(7 to Blocks.RED_WOOL, -7 to Blocks.BLUE_WOOL)) {
            for (y in 1..4) c.set(2, y, z, Blocks.SPRUCE_FENCE)
            c.set(1, 4, z, wool); c.set(1, 3, z, wool); c.set(0, 4, z, wool)
        }
        // residents train out on the field
        for ((x, z) in listOf(-3 to -3, 3 to 3)) s.props[c.pos(x, 0, z).asLong()] = "arena"
        TownBuildings.sign(c, -2, 1, -8, listOf("", "Battle Arena", "Trainers wait", "here"))
    }

    // ================================================================== the Expedition Outpost

    private fun outpost(c: B, s: Sanctuary) {
        for (x in -5..5) for (z in -5..5) if (x * x + z * z <= 27) c.set(x, 0, z, if (abs(x) <= 1 && z < -1 || abs(z) <= 0 && abs(x) >= 3) Blocks.DIRT_PATH else Blocks.COARSE_DIRT)
        // the fire pit, with log seats round it
        c.set(0, 0, 0, Blocks.COBBLESTONE)
        c.set(0, 1, 0, Blocks.CAMPFIRE)
        c.set(-2, 1, 0, log(Blocks.STRIPPED_SPRUCE_LOG, Direction.Axis.Z)); c.set(2, 1, 0, log(Blocks.STRIPPED_SPRUCE_LOG, Direction.Axis.Z))
        // the tent: an A-frame of canvas, a bedroll inside
        for (z in 2..4) {
            c.set(-2, 1, z, Blocks.BROWN_WOOL); c.set(2, 1, z, Blocks.BROWN_WOOL)
            c.set(-1, 2, z, Blocks.WHITE_WOOL); c.set(1, 2, z, Blocks.WHITE_WOOL)
            c.set(0, 3, z, Blocks.BROWN_WOOL)
        }
        for (x in -1..1) c.set(x, 1, 4, Blocks.WHITE_WOOL)
        c.set(0, 2, 4, Blocks.WHITE_WOOL)
        for (z in 2..3) c.set(0, 1, z, Blocks.RED_CARPET)
        // the map board and the packs
        c.set(-4, 1, -2, Blocks.CARTOGRAPHY_TABLE)
        c.set(-4, 1, -1, Blocks.LECTERN.defaultBlockState().setValue(LecternBlock.FACING, Direction.EAST))
        c.set(-3, 1, 3, Blocks.BARREL); c.set(3, 1, 3, Blocks.CHEST.defaultBlockState().setValue(net.minecraft.world.level.block.ChestBlock.FACING, Direction.NORTH))
        // a lantern post and the outpost's flag
        c.set(2, 1, -2, Blocks.SPRUCE_FENCE); c.set(2, 2, -2, Blocks.LANTERN)
        for (y in 1..5) c.set(4, y, 2, Blocks.SPRUCE_FENCE)
        c.set(4, 5, 3, Blocks.GREEN_WOOL); c.set(4, 4, 3, Blocks.GREEN_WOOL); c.set(4, 5, 4, Blocks.YELLOW_WOOL)
        s.props[c.pos(0, 1, 0).asLong()] = "outpost"
        TownBuildings.sign(c, 1, 1, -6, listOf("", "Expedition Outpost", "Explorers come", "home here"))
    }

    // ================================================================== the Merchant's Stall

    private fun stall(c: B) {
        for (x in -3..3) for (z in -3..3) c.set(x, 0, z, if (abs(x) == 3 || abs(z) == 3) Blocks.COBBLESTONE else Blocks.SPRUCE_PLANKS)
        c.set(0, 0, 0, Blocks.STRIPPED_SPRUCE_LOG.defaultBlockState().setValue(RotatedPillarBlock.AXIS, Direction.Axis.X))
        for ((x, z) in listOf(-3 to 0, 3 to 0, -3 to 3, 3 to 3)) for (y in 1..3) c.set(x, y, z, Blocks.SPRUCE_LOG)
        // the counter, with the merchant's wares on it
        c.set(-2, 1, 1, Blocks.BARREL); c.set(2, 1, 1, Blocks.BARREL)
        for (x in -1..1) c.set(x, 1, 1, topSlab(Blocks.SPRUCE_SLAB))
        c.set(-2, 2, 1, Blocks.POTTED_RED_TULIP); c.set(2, 2, 1, Blocks.LANTERN)
        // the stock behind
        c.set(-2, 1, 3, Blocks.CHEST.defaultBlockState().setValue(net.minecraft.world.level.block.ChestBlock.FACING, Direction.NORTH))
        c.set(2, 1, 3, Blocks.BARREL); c.set(2, 2, 3, Blocks.BARREL)
        // the striped awning
        for (x in -3..3) for (z in -1..3) c.set(x, 4, z, if (Math.floorMod(x, 2) == 0) Blocks.YELLOW_WOOL else Blocks.WHITE_WOOL)
        for (x in -3..3) c.set(x, 3, -1, Blocks.SPRUCE_TRAPDOOR.defaultBlockState()
            .setValue(net.minecraft.world.level.block.TrapDoorBlock.FACING, Direction.NORTH)
            .setValue(net.minecraft.world.level.block.TrapDoorBlock.OPEN, true))
        TownBuildings.sign(c, 2, 1, -4, listOf("", "Merchant's Stall", "CobbleDollars", "welcome"))
    }

    /**
     * Takes a building's machines away before the building comes down, the way that leaves nothing behind: the
     * Fuser by its anchor first (it takes the rest of itself away, and hands any fusion in progress back to its
     * trainer, but drops no Fuser), then the rest (a Mutation Chamber drops what a player left in it, as it always does).
     * [at]: the machines remembered; round [center] (out to [radius]) any Fuser is found too.
     */
    fun removeMachines(level: net.minecraft.server.level.ServerLevel, at: Collection<Long>, center: BlockPos, radius: Int) {
        val quiet = Block.UPDATE_CLIENTS or Block.UPDATE_KNOWN_SHAPE
        val fuser = fusion("fuser")
        if (fuser != null) {
            val anchors = ArrayList<BlockPos>()
            for (packed in at) BlockPos.of(packed).let { if (isAnchor(level, it, fuser)) anchors += it }
            for (dx in -radius..radius) for (dz in -radius..radius) for (dy in 0..10) {
                val p = center.offset(dx, dy, dz)
                if (level.isLoaded(p) && isAnchor(level, p, fuser) && p !in anchors) anchors += p
            }
            for (p in anchors) runCatching { level.setBlock(p, Blocks.AIR.defaultBlockState(), quiet) }
        }
        for (packed in at) {
            val p = BlockPos.of(packed)
            if (!level.isLoaded(p) || !ValleyBlocks.isMods(level.getBlockState(p))) continue
            runCatching { level.setBlock(p, Blocks.AIR.defaultBlockState(), quiet) }
        }
    }

    /** The Fuser's anchor part (the one it's put up from, and taken away by). */
    private fun isAnchor(level: net.minecraft.server.level.ServerLevel, p: BlockPos, fuser: Block): Boolean {
        val st = level.getBlockState(p)
        if (!st.`is`(fuser)) return false
        val part = st.block.stateDefinition.getProperty("part") ?: return false
        return st.values[part]?.toString().equals("p400", ignoreCase = true)
    }

    // ================================================================== where things happen

    /** The building's frame, worked out the way it was built (facing the town's middle). */
    internal fun frame(level: net.minecraft.server.level.ServerLevel, s: Sanctuary, kind: String): B? {
        val packed = s.landmarks[TownBuildings.PREFIX + kind]?.takeIf { it != Landmarks.NONE } ?: return null
        val base = BlockPos.of(packed)
        val facing = Direction.getNearest((s.center.x - base.x).toDouble(), 0.0, (s.center.z - base.z).toDouble())
        return B(level, base, facing)
    }

    /** Where a visiting trainer waits: in the arena's red box. */
    fun arenaSpot(level: net.minecraft.server.level.ServerLevel, s: Sanctuary): BlockPos? = frame(level, s, "arena")?.pos(0, 1, 5)

    /** Where explorers come home: by the outpost's campfire. */
    fun outpostSpot(level: net.minecraft.server.level.ServerLevel, s: Sanctuary): BlockPos? = frame(level, s, "outpost")?.pos(0, 1, -2)

    /** Where the merchant stands: behind the stall's counter. */
    fun stallSpot(level: net.minecraft.server.level.ServerLevel, s: Sanctuary): BlockPos? = frame(level, s, "stall")?.pos(0, 1, 2)
}
