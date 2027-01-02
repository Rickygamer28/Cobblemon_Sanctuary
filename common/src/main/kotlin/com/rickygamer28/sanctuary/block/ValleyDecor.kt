package com.rickygamer28.sanctuary.block

import com.mojang.serialization.MapCodec
import net.minecraft.core.BlockPos
import net.minecraft.core.Direction
import net.minecraft.core.particles.ParticleTypes
import net.minecraft.util.RandomSource
import net.minecraft.world.item.context.BlockPlaceContext
import net.minecraft.util.StringRepresentable
import net.minecraft.world.level.BlockGetter
import net.minecraft.world.level.LevelAccessor
import net.minecraft.world.level.Level
import net.minecraft.world.level.block.Block
import net.minecraft.world.level.block.HorizontalDirectionalBlock
import net.minecraft.world.level.block.state.BlockState
import net.minecraft.world.level.block.state.StateDefinition
import net.minecraft.world.level.block.state.properties.BooleanProperty
import net.minecraft.world.level.block.state.properties.EnumProperty
import net.minecraft.world.phys.shapes.CollisionContext
import net.minecraft.world.phys.shapes.Shapes
import net.minecraft.world.phys.shapes.VoxelShape

/**
 * The valley's decorations (lamps, crates, baskets, statues, banners…): they go up in its buildings and along its
 * routes, and players can place them too. A shape of their own, and nothing else to them.
 */
open class ValleyDecorBlock(properties: Properties, private val shape: VoxelShape) : Block(properties) {
    override fun codec(): MapCodec<out Block> = simpleCodec { ValleyDecorBlock(it, shape) }
    override fun getShape(state: BlockState, level: BlockGetter, pos: BlockPos, context: CollisionContext): VoxelShape = shape
}

/** A decoration that faces the way it was put down (a statue's emblem, a basket's handle, a counter's front). */
open class FacingDecorBlock(properties: Properties, private val shape: VoxelShape) : HorizontalDirectionalBlock(properties) {
    init { registerDefaultState(stateDefinition.any().setValue(FACING, Direction.NORTH)) }
    override fun codec(): MapCodec<out HorizontalDirectionalBlock> = simpleCodec { FacingDecorBlock(it, shape) }
    override fun createBlockStateDefinition(builder: StateDefinition.Builder<Block, BlockState>) { builder.add(FACING) }
    override fun getStateForPlacement(context: BlockPlaceContext): BlockState? = defaultBlockState().setValue(FACING, context.horizontalDirection.opposite)
    override fun getShape(state: BlockState, level: BlockGetter, pos: BlockPos, context: CollisionContext): VoxelShape = shape
}

/**
 * A type's banner: it hangs on a wall (the side of a block), its cloth facing out. [FACING] is the way the cloth
 * faces; it hangs from the block on the other side.
 */
class TypeBannerBlock(properties: Properties) : HorizontalDirectionalBlock(properties) {
    init { registerDefaultState(stateDefinition.any().setValue(FACING, Direction.NORTH)) }
    override fun codec(): MapCodec<out HorizontalDirectionalBlock> = simpleCodec { TypeBannerBlock(it) }
    override fun createBlockStateDefinition(builder: StateDefinition.Builder<Block, BlockState>) { builder.add(FACING) }

    /** Only on a wall: clicked on the side of a block, facing whoever put it there. */
    override fun getStateForPlacement(context: BlockPlaceContext): BlockState? {
        val face = context.clickedFace
        if (!face.axis.isHorizontal) return null
        return defaultBlockState().setValue(FACING, face)
    }

    override fun getShape(state: BlockState, level: BlockGetter, pos: BlockPos, context: CollisionContext): VoxelShape = SHAPES[state.getValue(FACING)] ?: Shapes.block()
    override fun getCollisionShape(state: BlockState, level: BlockGetter, pos: BlockPos, context: CollisionContext): VoxelShape = Shapes.empty()

    companion object {
        private val SHAPES = mapOf(
            Direction.NORTH to box(0.0, 0.0, 14.0, 16.0, 16.0, 16.0), Direction.SOUTH to box(0.0, 0.0, 0.0, 16.0, 16.0, 2.0),
            Direction.EAST to box(0.0, 0.0, 0.0, 2.0, 16.0, 16.0), Direction.WEST to box(14.0, 0.0, 0.0, 16.0, 16.0, 16.0),
        )
    }
}

/** An incense burner: a thread of fragrant smoke curls up from it. */
class IncenseBurnerBlock(properties: Properties) : ValleyDecorBlock(properties, box(2.5, 0.0, 2.5, 13.5, 9.0, 13.5)) {
    override fun codec(): MapCodec<out Block> = simpleCodec { IncenseBurnerBlock(it) }
    override fun animateTick(state: BlockState, level: Level, pos: BlockPos, random: RandomSource) {
        if (random.nextInt(2) != 0) return
        // (from the glowing tip of one of its three sticks: one straight up, one leaning west, one south; as its model)
        val (tx, ty, tz) = TIPS[random.nextInt(TIPS.size)]
        val x = pos.x + tx / 16.0
        val z = pos.z + tz / 16.0
        level.addParticle(ParticleTypes.SMOKE, x, pos.y + ty / 16.0, z, 0.0, 0.02, 0.0)
        if (random.nextInt(8) == 0) level.addParticle(ParticleTypes.ENCHANT, pos.x + 0.5, pos.y + 0.6, pos.z + 0.5, 0.0, 0.25, 0.0)
    }
    companion object {
        private val TIPS = listOf(Triple(8.0, 14.2, 7.6), Triple(5.26, 13.17, 8.3), Triple(8.5, 12.8, 10.59))
    }
}

/** Old Amber: see-through, as glass is (its faces against more of it not drawn), an insect caught deep inside. */
class AmberBlock(properties: Properties) : net.minecraft.world.level.block.TransparentBlock(properties) {
    override fun codec(): MapCodec<out net.minecraft.world.level.block.TransparentBlock> = simpleCodec { AmberBlock(it) }
}

/** A Poké Ball cushion: residents curl up on it. */
class BallCushionBlock(properties: Properties) : DecorationBlock(properties, "ball_cushion", box(1.0, 0.0, 1.0, 15.0, 5.6, 15.0)) {
    override fun codec(): MapCodec<out HorizontalDirectionalBlock> = simpleCodec { BallCushionBlock(it) }
}

/** A lamp post: a painted iron post, flared at its foot where it meets the ground ([BASE]); a lamp goes on top. */
class LampPostBlock(properties: Properties) : Block(properties) {
    init { registerDefaultState(stateDefinition.any().setValue(BASE, true).setValue(PathStyle.STYLE, PathStyle.TOWN)) }
    override fun codec(): MapCodec<out Block> = simpleCodec { LampPostBlock(it) }
    override fun createBlockStateDefinition(builder: StateDefinition.Builder<Block, BlockState>) { builder.add(BASE, PathStyle.STYLE) }
    override fun getStateForPlacement(context: BlockPlaceContext): BlockState? {
        val below = context.level.getBlockState(context.clickedPos.below())
        // (a length put on a post takes its look)
        return defaultBlockState().setValue(BASE, !below.`is`(this)).setValue(PathStyle.STYLE, if (below.`is`(this)) below.getValue(PathStyle.STYLE) else PathStyle.TOWN)
    }
    override fun updateShape(state: BlockState, direction: Direction, neighborState: BlockState, level: LevelAccessor, pos: BlockPos, neighborPos: BlockPos): BlockState =
        if (direction == Direction.DOWN) state.setValue(BASE, !neighborState.`is`(this)) else state
    override fun getShape(state: BlockState, level: BlockGetter, pos: BlockPos, context: CollisionContext): VoxelShape = if (state.getValue(BASE)) FOOT else POST
    companion object {
        val BASE: BooleanProperty = BooleanProperty.create("base")
        private val POST = box(6.0, 0.0, 6.0, 10.0, 16.0, 10.0)
        private val FOOT = Shapes.or(POST, box(4.5, 0.0, 4.5, 11.5, 3.0, 11.5))
    }
}

/** Which piece of a row of benches one is, as the one sitting on it sees it: its armrests are at the row's ends. */
enum class BenchPart(private val n: String) : StringRepresentable {
    SINGLE("single"), LEFT("left"), MIDDLE("middle"), RIGHT("right");
    override fun getSerializedName(): String = n
}

/**
 * A route's bench: slats of wood on cast-iron ends, a Poké Ball on its backrest. [FACING] is the way the one sitting on
 * it looks; benches side by side facing the same way join into one long bench.
 */
class RouteBenchBlock(properties: Properties) : HorizontalDirectionalBlock(properties) {
    init { registerDefaultState(stateDefinition.any().setValue(FACING, Direction.NORTH).setValue(PART, BenchPart.SINGLE).setValue(PathStyle.STYLE, PathStyle.TOWN)) }
    override fun codec(): MapCodec<out HorizontalDirectionalBlock> = simpleCodec { RouteBenchBlock(it) }
    override fun createBlockStateDefinition(builder: StateDefinition.Builder<Block, BlockState>) { builder.add(FACING, PART, PathStyle.STYLE) }
    override fun getStateForPlacement(context: BlockPlaceContext): BlockState? {
        val st = defaultBlockState().setValue(FACING, context.horizontalDirection.opposite)
        return st.setValue(PART, partAt(context.level, context.clickedPos, st))
    }
    override fun updateShape(state: BlockState, direction: Direction, neighborState: BlockState, level: LevelAccessor, pos: BlockPos, neighborPos: BlockPos): BlockState =
        if (direction.axis.isHorizontal) state.setValue(PART, partAt(level, pos, state)) else state
    override fun getShape(state: BlockState, level: BlockGetter, pos: BlockPos, context: CollisionContext): VoxelShape = SHAPES.getValue(state.getValue(FACING))
    companion object {
        val PART: EnumProperty<BenchPart> = EnumProperty.create("part", BenchPart::class.java)
        /** The piece a bench facing as [state] does at [pos] is, from the benches beside it. */
        fun partAt(level: BlockGetter, pos: BlockPos, state: BlockState): BenchPart {
            val f = state.getValue(FACING)
            fun joins(d: Direction) = level.getBlockState(pos.relative(d)).let { it.block is RouteBenchBlock && it.getValue(FACING) == f }
            val l = joins(f.counterClockWise)
            val r = joins(f.clockWise)
            return when { l && r -> BenchPart.MIDDLE; l -> BenchPart.RIGHT; r -> BenchPart.LEFT; else -> BenchPart.SINGLE }
        }
        // (the seat, and the backrest behind it: facing north, the back is to the south)
        private fun turned(d: Direction, x0: Double, y0: Double, z0: Double, x1: Double, y1: Double, z1: Double): VoxelShape = when (d) {
            Direction.EAST -> box(16 - z1, y0, x0, 16 - z0, y1, x1)
            Direction.SOUTH -> box(16 - x1, y0, 16 - z1, 16 - x0, y1, 16 - z0)
            Direction.WEST -> box(z0, y0, 16 - x1, z1, y1, 16 - x0)
            else -> box(x0, y0, z0, x1, y1, z1)
        }
        private val SHAPES = Direction.Plane.HORIZONTAL.associateWith { d ->
            Shapes.or(turned(d, 0.0, 0.0, 1.5, 16.0, 8.5, 12.0), turned(d, 0.0, 8.5, 11.0, 16.0, 15.5, 13.0))
        }
    }
}

/**
 * The look of a route's decorations, from the habitat they're in: timber in the grassland, driftwood by the water,
 * sandstone among the rocks, ice, basalt, steel, dark wood and soul light, cherry; the town's own in the town.
 */
enum class PathStyle(private val n: String) : StringRepresentable {
    TOWN("town"), TIMBER("timber"), DRIFTWOOD("driftwood"), STONE("stone"), ICE("ice"), BASALT("basalt"), IRON("iron"), GHOST("ghost"), CHERRY("cherry");
    override fun getSerializedName(): String = n
    /** The light that goes on its lamp posts: a soul lantern in the ghostly habitats, a lantern elsewhere (the town's own lamp in the town). */
    val soul: Boolean get() = this == GHOST
    companion object {
        val STYLE: EnumProperty<PathStyle> = EnumProperty.create("style", PathStyle::class.java)
        fun of(zone: String?): PathStyle = when (zone) {
            null, "hub", "town" -> TOWN
            "grass", "bug", "normal" -> TIMBER
            "water" -> DRIFTWOOD
            "rock", "ground", "fighting" -> STONE
            "ice" -> ICE
            "fire", "dragon" -> BASALT
            "electric", "steel" -> IRON
            "ghost", "dark", "poison" -> GHOST
            "fairy", "psychic" -> CHERRY
            else -> TIMBER
        }
    }
}

/** A decoration with a shape of its own and a look from its habitat ([PathStyle.STYLE]): a route's signpost, a trail marker. */
class StyledDecorBlock(properties: Properties, private val shape: VoxelShape) : Block(properties) {
    init { registerDefaultState(stateDefinition.any().setValue(PathStyle.STYLE, PathStyle.TOWN)) }
    override fun codec(): MapCodec<out Block> = simpleCodec { StyledDecorBlock(it, shape) }
    override fun createBlockStateDefinition(builder: StateDefinition.Builder<Block, BlockState>) { builder.add(PathStyle.STYLE) }
    override fun getShape(state: BlockState, level: BlockGetter, pos: BlockPos, context: CollisionContext): VoxelShape = shape
}

/** A facing decoration with a look from its habitat: a flower stand. */
class StyledFacingBlock(properties: Properties, private val shape: VoxelShape) : HorizontalDirectionalBlock(properties) {
    init { registerDefaultState(stateDefinition.any().setValue(FACING, Direction.NORTH).setValue(PathStyle.STYLE, PathStyle.TOWN)) }
    override fun codec(): MapCodec<out HorizontalDirectionalBlock> = simpleCodec { StyledFacingBlock(it, shape) }
    override fun createBlockStateDefinition(builder: StateDefinition.Builder<Block, BlockState>) { builder.add(FACING, PathStyle.STYLE) }
    override fun getStateForPlacement(context: BlockPlaceContext): BlockState? = defaultBlockState().setValue(FACING, context.horizontalDirection.opposite)
    override fun getShape(state: BlockState, level: BlockGetter, pos: BlockPos, context: CollisionContext): VoxelShape = shape
}
