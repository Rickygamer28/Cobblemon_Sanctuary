package com.rickygamer28.sanctuary.registry

import com.rickygamer28.sanctuary.Reg
import com.rickygamer28.sanctuary.block.AmberBlock
import com.rickygamer28.sanctuary.block.BallCushionBlock
import com.rickygamer28.sanctuary.block.FacingDecorBlock
import com.rickygamer28.sanctuary.block.BenchPart
import com.rickygamer28.sanctuary.block.FireRingBlock
import com.rickygamer28.sanctuary.block.GravestoneBlock
import com.rickygamer28.sanctuary.block.PokeFountainBlock
import com.rickygamer28.sanctuary.block.TextDecorBlock
import com.rickygamer28.sanctuary.block.TextStyle
import com.rickygamer28.sanctuary.block.ValleyTextBlockEntity
import com.rickygamer28.sanctuary.block.facingShapes
import com.rickygamer28.sanctuary.block.IncenseBurnerBlock
import com.rickygamer28.sanctuary.block.LampPostBlock
import com.rickygamer28.sanctuary.block.PathStyle
import com.rickygamer28.sanctuary.block.StyledDecorBlock
import com.rickygamer28.sanctuary.block.StyledFacingBlock
import com.rickygamer28.sanctuary.block.RouteBenchBlock
import com.rickygamer28.sanctuary.block.TypeBannerBlock
import com.rickygamer28.sanctuary.block.ValleyDecorBlock
import net.minecraft.world.item.BlockItem
import net.minecraft.world.item.Item
import net.minecraft.world.level.block.AmethystClusterBlock
import net.minecraft.core.Direction
import net.minecraft.world.level.block.Block
import net.minecraft.world.level.block.HorizontalDirectionalBlock
import net.minecraft.world.level.block.SlabBlock
import net.minecraft.world.level.block.SoundType
import net.minecraft.world.level.block.StairBlock
import net.minecraft.world.level.block.state.BlockBehaviour.Properties
import net.minecraft.world.level.block.entity.BlockEntityType
import net.minecraft.world.level.block.state.BlockState
import net.minecraft.world.level.material.MapColor
import net.minecraft.world.level.material.PushReaction
import net.minecraft.world.phys.shapes.Shapes

/**
 * The valley's decoration blocks: the Poké Ball lamp, crates of berries, apricorn baskets, planters, paw-print paving,
 * incense, fossil stone, the Pokémon Center's tiles and counter, evolution stone crystals, a statue and a banner for
 * each habitat's type, cushions and trail markers. The valley builds with them; players can place them too.
 */
object Decor {
    /** The types with a statue and a banner (the habitats'). */
    val TYPES = listOf("water", "grass", "fire", "electric", "ice", "rock", "ground", "dragon", "ghost", "poison", "fairy")
    val BERRIES = listOf("oran", "pecha", "cheri", "sitrus")
    val STONES = listOf("fire", "water", "thunder", "leaf")

    /** Every decoration block (and, for the client, the ones drawn with see-through bits). */
    val ALL = ArrayList<Reg<out Block>>()
    val CUTOUT = ArrayList<Reg<out Block>>()
    val CUTOUT_MIPPED = ArrayList<Reg<out Block>>()
    val TRANSLUCENT = ArrayList<Reg<out Block>>()

    private fun box(x0: Double, y0: Double, z0: Double, x1: Double, y1: Double, z1: Double) = Block.box(x0, y0, z0, x1, y1, z1)
    private fun <T : Block> block(id: String, cutout: Boolean = false, mipped: Boolean = false, translucent: Boolean = false, f: () -> T): Reg<T> {
        val r = Reg(id, f)
        ModContent.BLOCKS += r
        ModContent.ITEMS += Reg(id) { BlockItem(r.get(), Item.Properties()) }
        ALL += r
        if (cutout) CUTOUT += r
        if (mipped) CUTOUT_MIPPED += r
        if (translucent) TRANSLUCENT += r
        return r
    }
    private fun props(color: MapColor, sound: SoundType, strength: Float = 1.2f) = Properties.of().mapColor(color).strength(strength).sound(sound)

    val POKE_LAMP = block("poke_lamp") { ValleyDecorBlock(props(MapColor.COLOR_RED, SoundType.LANTERN, 1.0f).lightLevel { 15 }.noOcclusion(), box(2.5, 0.0, 2.5, 13.5, 13.0, 13.5)) }
    val BERRY_CRATES = BERRIES.associateWith { b -> block("${b}_berry_crate") { Block(props(MapColor.WOOD, SoundType.WOOD, 1.5f)) } }
    val APRICORN_BASKET = block("apricorn_basket") { FacingDecorBlock(props(MapColor.WOOD, SoundType.BAMBOO_WOOD, 0.8f).noOcclusion(), box(2.0, 0.0, 2.0, 14.0, 9.0, 14.0)) }
    val POKE_PLANTER = block("poke_planter", cutout = true) { ValleyDecorBlock(props(MapColor.COLOR_RED, SoundType.DECORATED_POT, 0.6f).noOcclusion(), box(3.0, 0.0, 3.0, 13.0, 8.5, 13.0)) }
    val PAW_PAVING = block("paw_paving") { Block(props(MapColor.STONE, SoundType.STONE, 1.5f)) }
    val PAW_PAVING_SAND = block("paw_paving_sand") { Block(props(MapColor.SAND, SoundType.STONE, 1.0f)) }
    val INCENSE_BURNER = block("incense_burner") { IncenseBurnerBlock(props(MapColor.COLOR_ORANGE, SoundType.COPPER, 1.0f).lightLevel { 6 }.noOcclusion()) }
    /** Fossil stone: one of the game's rocks with one of Cobblemon's fossils set into it. */
    val FOSSIL_KINDS = listOf("helix", "dome", "amber", "root", "claw", "skull", "armor", "cover", "plume", "jaw", "sail", "bird", "fish", "drake", "dino")
    val FOSSILS = FOSSIL_KINDS.associateWith { f -> block("${f}_fossil_block", mipped = true) { Block(props(MapColor.STONE, SoundType.STONE, 1.5f)) } }
    val HELIX_FOSSIL = FOSSILS.getValue("helix")
    val DOME_FOSSIL = FOSSILS.getValue("dome")
    val OLD_AMBER = block("old_amber_block", translucent = true) {
        AmberBlock(props(MapColor.COLOR_ORANGE, SoundType.GLASS, 1.0f).lightLevel { 7 }.noOcclusion().isValidSpawn { _, _, _, _ -> false }
            .isRedstoneConductor { _, _, _ -> false }.isSuffocating { _, _, _ -> false }.isViewBlocking { _, _, _ -> false })
    }
    val POKE_TILES = block("poke_tiles") { Block(props(MapColor.COLOR_RED, SoundType.STONE, 1.5f)) }
    val POKE_TILE_SLAB = block("poke_tile_slab") { SlabBlock(props(MapColor.COLOR_RED, SoundType.STONE, 1.5f)) }
    val POKE_TILE_STAIRS = block("poke_tile_stairs") { StairBlock(POKE_TILES.get().defaultBlockState(), props(MapColor.COLOR_RED, SoundType.STONE, 1.5f)) }
    val HEALING_COUNTER = block("healing_counter") { FacingDecorBlock(props(MapColor.SNOW, SoundType.METAL, 1.5f).lightLevel { 7 }.noOcclusion(), box(0.0, 0.0, 2.0, 16.0, 14.0, 14.0)) }
    val CRYSTALS = STONES.associateWith { s ->
        block("${s}_stone_crystal", cutout = true) {
            AmethystClusterBlock(12.0f, 3.0f, props(MapColor.COLOR_LIGHT_GREEN, SoundType.AMETHYST_CLUSTER, 1.5f).noOcclusion().lightLevel { 6 }.pushReaction(PushReaction.DESTROY))
        }
    }
    val STATUES = TYPES.associateWith { t -> block("${t}_type_statue") { FacingDecorBlock(props(MapColor.STONE, SoundType.STONE, 1.5f).noOcclusion(), box(1.5, 0.0, 1.5, 14.5, 16.0, 14.5)) } }
    val BANNERS = TYPES.associateWith { t -> block("${t}_type_banner", cutout = true) { TypeBannerBlock(props(MapColor.WOOL, SoundType.WOOL, 0.5f).noOcclusion().noCollission()) } }
    val BALL_CUSHION = block("ball_cushion") { BallCushionBlock(props(MapColor.COLOR_RED, SoundType.WOOL, 0.4f).noOcclusion()) }
    val TRAIL_MARKER = block("trail_marker") { StyledDecorBlock(props(MapColor.STONE, SoundType.STONE, 1.0f).noOcclusion(), box(4.0, 0.0, 4.0, 12.0, 16.0, 12.0)) }

    // the routes' own: a lamp post, a bench, a flower stand and a signpost
    val LAMP_POST = block("lamp_post") { LampPostBlock(props(MapColor.COLOR_GREEN, SoundType.LANTERN, 2.0f).noOcclusion()) }
    val ROUTE_BENCH = block("route_bench") { RouteBenchBlock(props(MapColor.WOOD, SoundType.WOOD, 1.5f).noOcclusion()) }
    val FLOWER_STAND = block("flower_stand", cutout = true) { StyledFacingBlock(props(MapColor.WOOD, SoundType.WOOD, 1.0f).noOcclusion(), box(1.0, 0.0, 1.0, 15.0, 12.0, 15.0)) }
    /** (solid enough for a sign to stand on it) */
    val ROUTE_SIGNPOST = block("route_signpost") {
        StyledDecorBlock(props(MapColor.WOOD, SoundType.WOOD, 1.5f).noOcclusion().forceSolidOn(), Shapes.or(box(5.5, 0.0, 5.5, 10.5, 16.0, 10.5), box(3.5, 0.0, 3.5, 12.5, 2.8, 12.5)))
    }

    // writing of the valley's own: a route sign (on the signpost), a signpost's arm at each arch, a route's number stone
    val ROUTE_SIGN = block("route_sign") {
        TextDecorBlock(props(MapColor.WOOD, SoundType.WOOD, 1.0f).noOcclusion(), TextStyle.SIGN,
            facingShapes(doubleArrayOf(6.5, 0.0, 6.5, 9.5, 3.0, 9.5), doubleArrayOf(0.5, 3.0, 6.6, 15.5, 15.8, 9.4)), wall = false)
    }
    val DIRECTION_BOARD = block("direction_board") {
        TextDecorBlock(props(MapColor.WOOD, SoundType.WOOD, 1.0f).noOcclusion().noCollission(), TextStyle.BOARD,
            facingShapes(doubleArrayOf(0.8, 4.5, 14.4, 16.0, 11.5, 16.0)), wall = true)
    }
    val ROUTE_STONE = block("route_stone") {
        TextDecorBlock(props(MapColor.STONE, SoundType.STONE, 1.5f).noOcclusion(), TextStyle.STONE,
            facingShapes(doubleArrayOf(2.0, 0.0, 4.0, 14.0, 1.5, 12.0), doubleArrayOf(3.0, 1.5, 5.0, 13.0, 14.2, 11.0)), wall = false)
    }
    val TEXT_ENTITY: Reg<BlockEntityType<ValleyTextBlockEntity>> = Reg("valley_text") {
        BlockEntityType.Builder.of({ pos, state -> ValleyTextBlockEntity(pos, state) }, ROUTE_SIGN.get(), DIRECTION_BOARD.get(), ROUTE_STONE.get()).build(null)
    }.also { ModContent.BLOCK_ENTITIES += it }
    // the haunted habitat's gravestones, the stones round a rest spot's fire, the park's fountain
    val GRAVESTONE = block("gravestone") { GravestoneBlock(props(MapColor.STONE, SoundType.STONE, 1.5f).noOcclusion()) }
    val FIRE_RING = block("fire_ring") { FireRingBlock(props(MapColor.STONE, SoundType.STONE, 1.2f).noOcclusion()) }
    val POKE_FOUNTAIN = block("poke_ball_fountain", translucent = true) { PokeFountainBlock(props(MapColor.COLOR_RED, SoundType.STONE, 1.5f).noOcclusion().lightLevel { 10 }) }
    /** Each habitat type's own paving, laid where its route comes in under the arch. */
    val PATH_TILES = TYPES.associateWith { t -> block("${t}_path_tiles") { Block(props(MapColor.STONE, SoundType.STONE, 1.5f)) } }

    /** (touched by ModContent, so all of the above is in its lists before the loader registers them) */
    fun init() {}

    fun st(r: Reg<out Block>): BlockState = r.get().defaultBlockState()

    /** A fossil stone, picked with [r]. */
    fun fossil(r: kotlin.random.Random): Reg<out Block> = FOSSILS.getValue(FOSSIL_KINDS[r.nextInt(FOSSIL_KINDS.size)])
    fun statue(type: String): Reg<out Block>? = STATUES[type]
    /** A lamp post's piece: the one at the foot ([base]), or one stacked on it. */
    fun lampPost(base: Boolean, style: PathStyle = PathStyle.TOWN): BlockState = st(LAMP_POST).setValue(LampPostBlock.BASE, base).setValue(PathStyle.STYLE, style)
    /** The light for a lamp post of [style]: the town's Poké Ball lamp in the town, a soul lantern or a lantern in the habitats. */
    fun lampFor(style: PathStyle): BlockState = when {
        style == PathStyle.TOWN -> st(POKE_LAMP)
        style.soul -> net.minecraft.world.level.block.Blocks.SOUL_LANTERN.defaultBlockState()
        else -> net.minecraft.world.level.block.Blocks.LANTERN.defaultBlockState()
    }
    /** [state] in the look of [style], if it's one of the route's decorations with a look of its habitat's. */
    fun styled(state: BlockState, style: PathStyle): BlockState = if (state.hasProperty(PathStyle.STYLE)) state.setValue(PathStyle.STYLE, style) else state
    fun signpost(style: PathStyle = PathStyle.TOWN): BlockState = st(ROUTE_SIGNPOST).setValue(PathStyle.STYLE, style)
    fun marker(style: PathStyle = PathStyle.TOWN): BlockState = st(TRAIL_MARKER).setValue(PathStyle.STYLE, style)
    /** A bench facing [facing] (the way the one sitting looks), as [part] of its row. */
    fun bench(facing: Direction, part: BenchPart = BenchPart.SINGLE, style: PathStyle = PathStyle.TOWN): BlockState =
        st(ROUTE_BENCH).setValue(HorizontalDirectionalBlock.FACING, facing).setValue(RouteBenchBlock.PART, part).setValue(PathStyle.STYLE, style)
    fun flowerStand(facing: Direction, style: PathStyle = PathStyle.TOWN): BlockState =
        st(FLOWER_STAND).setValue(HorizontalDirectionalBlock.FACING, facing).setValue(PathStyle.STYLE, style)
    /** Writes [lines] on the valley's text block at [pos] (a route sign, a signpost's arm, a route stone). */
    fun write(level: net.minecraft.world.level.Level, pos: net.minecraft.core.BlockPos, lines: List<String>) {
        (level.getBlockEntity(pos) as? ValleyTextBlockEntity)?.write(lines)
    }
    /** What a text block at [pos] says (empty if there's none there). */
    fun lines(level: net.minecraft.world.level.Level, pos: net.minecraft.core.BlockPos): List<String> = (level.getBlockEntity(pos) as? ValleyTextBlockEntity)?.lines.orEmpty()
    fun isText(state: BlockState): Boolean = state.block is TextDecorBlock
    fun textBlock(r: Reg<out Block>, facing: Direction, style: PathStyle = PathStyle.TOWN): BlockState =
        st(r).setValue(HorizontalDirectionalBlock.FACING, facing).setValue(PathStyle.STYLE, style)
    /**
     * The piece of a fire's ring of stones at ([dx], [dz]) from the fire (one of the eight round it): along a side, or at
     * a corner, turned towards the fire.
     */
    fun fireRing(dx: Int, dz: Int): BlockState? {
        if (dx == 0 && dz == 0 || kotlin.math.abs(dx) > 1 || kotlin.math.abs(dz) > 1) return null
        if (dx == 0 || dz == 0) return st(FIRE_RING).setValue(HorizontalDirectionalBlock.FACING, Direction.getNearest(-dx.toDouble(), 0.0, -dz.toDouble()))
            .setValue(FireRingBlock.CORNER, false)
        val a = Direction.getNearest(-dx.toDouble(), 0.0, 0.0)
        val b = Direction.getNearest(0.0, 0.0, -dz.toDouble())
        return st(FIRE_RING).setValue(HorizontalDirectionalBlock.FACING, if (a.clockWise == b) a else b).setValue(FireRingBlock.CORNER, true)
    }
    fun gravestone(facing: Direction, style: Int): BlockState = st(GRAVESTONE).setValue(HorizontalDirectionalBlock.FACING, facing).setValue(GravestoneBlock.STYLE, Math.floorMod(style, 3))

    /**
     * The valley's small decorations set about the land (the routes' lamp posts, benches, signs and stones, the
     * gravestones, the park's fountain, the stones round a fire): like plants, a bridge or a change of the land clears them.
     */
    fun isPath(state: BlockState): Boolean = state.block in path
    private val path: Set<Block> by lazy {
        runCatching { setOf(LAMP_POST.get(), ROUTE_BENCH.get(), FLOWER_STAND.get(), ROUTE_SIGNPOST.get(), TRAIL_MARKER.get(), POKE_LAMP.get(), ROUTE_SIGN.get(), ROUTE_STONE.get(),
            GRAVESTONE.get(), POKE_FOUNTAIN.get(), FIRE_RING.get()) }.getOrDefault(emptySet())
    }
    fun banner(type: String): Reg<out Block>? = BANNERS[type]
}
