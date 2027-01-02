package com.rickygamer28.sanctuary.registry

import com.rickygamer28.sanctuary.Reg
import com.rickygamer28.sanctuary.block.AmberBlock
import com.rickygamer28.sanctuary.block.BallCushionBlock
import com.rickygamer28.sanctuary.block.FacingDecorBlock
import com.rickygamer28.sanctuary.block.BenchPart
import com.rickygamer28.sanctuary.block.IncenseBurnerBlock
import com.rickygamer28.sanctuary.block.LampPostBlock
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
    val TRAIL_MARKER = block("trail_marker") { ValleyDecorBlock(props(MapColor.STONE, SoundType.STONE, 1.0f).noOcclusion(), box(4.0, 0.0, 4.0, 12.0, 16.0, 12.0)) }

    // the routes' own: a lamp post, a bench, a flower stand and a signpost
    val LAMP_POST = block("lamp_post") { LampPostBlock(props(MapColor.COLOR_GREEN, SoundType.LANTERN, 2.0f).noOcclusion()) }
    val ROUTE_BENCH = block("route_bench") { RouteBenchBlock(props(MapColor.WOOD, SoundType.WOOD, 1.5f).noOcclusion()) }
    val FLOWER_STAND = block("flower_stand", cutout = true) { FacingDecorBlock(props(MapColor.WOOD, SoundType.WOOD, 1.0f).noOcclusion(), box(1.0, 0.0, 1.0, 15.0, 12.0, 15.0)) }
    /** (solid enough for a sign to stand on it) */
    val ROUTE_SIGNPOST = block("route_signpost") {
        ValleyDecorBlock(props(MapColor.WOOD, SoundType.WOOD, 1.5f).noOcclusion().forceSolidOn(), Shapes.or(box(5.5, 0.0, 5.5, 10.5, 16.0, 10.5), box(3.5, 0.0, 3.5, 12.5, 2.8, 12.5)))
    }

    /** (touched by ModContent, so all of the above is in its lists before the loader registers them) */
    fun init() {}

    fun st(r: Reg<out Block>): BlockState = r.get().defaultBlockState()

    /** A fossil stone, picked with [r]. */
    fun fossil(r: kotlin.random.Random): Reg<out Block> = FOSSILS.getValue(FOSSIL_KINDS[r.nextInt(FOSSIL_KINDS.size)])
    fun statue(type: String): Reg<out Block>? = STATUES[type]
    /** A lamp post's piece: the one at the foot ([base]), or one stacked on it. */
    fun lampPost(base: Boolean): BlockState = st(LAMP_POST).setValue(LampPostBlock.BASE, base)
    /** A bench facing [facing] (the way the one sitting looks), as [part] of its row. */
    fun bench(facing: Direction, part: BenchPart = BenchPart.SINGLE): BlockState =
        st(ROUTE_BENCH).setValue(HorizontalDirectionalBlock.FACING, facing).setValue(RouteBenchBlock.PART, part)
    fun flowerStand(facing: Direction): BlockState = st(FLOWER_STAND).setValue(HorizontalDirectionalBlock.FACING, facing)
    /** The routes' own decorations (lamp posts, benches, flower stands, signposts, trail markers and the lamps on them). */
    fun isPath(state: BlockState): Boolean = state.block in path
    private val path: Set<Block> by lazy {
        runCatching { setOf(LAMP_POST.get(), ROUTE_BENCH.get(), FLOWER_STAND.get(), ROUTE_SIGNPOST.get(), TRAIL_MARKER.get(), POKE_LAMP.get()) }.getOrDefault(emptySet())
    }
    fun banner(type: String): Reg<out Block>? = BANNERS[type]
}
