package com.rickygamer28.sanctuary.block

import com.mojang.serialization.MapCodec
import net.minecraft.core.BlockPos
import net.minecraft.core.Direction
import net.minecraft.core.particles.ParticleTypes
import net.minecraft.util.RandomSource
import net.minecraft.world.item.context.BlockPlaceContext
import net.minecraft.world.level.BlockGetter
import net.minecraft.world.level.Level
import net.minecraft.world.level.block.Block
import net.minecraft.world.level.block.HorizontalDirectionalBlock
import net.minecraft.world.level.block.state.BlockState
import net.minecraft.world.level.block.state.StateDefinition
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
        // (from the tip of one of its two sticks)
        val (tx, ty, tz) = if (random.nextBoolean()) Triple(5.4, 13.1, 6.2) else Triple(10.4, 12.1, 9.4)
        val x = pos.x + tx / 16.0
        val z = pos.z + tz / 16.0
        level.addParticle(ParticleTypes.SMOKE, x, pos.y + ty / 16.0, z, 0.0, 0.02, 0.0)
        if (random.nextInt(8) == 0) level.addParticle(ParticleTypes.ENCHANT, pos.x + 0.5, pos.y + 0.6, pos.z + 0.5, 0.0, 0.25, 0.0)
    }
}

/** A Poké Ball cushion: residents curl up on it. */
class BallCushionBlock(properties: Properties) : DecorationBlock(properties, "ball_cushion", box(1.5, 0.0, 1.5, 14.5, 5.6, 14.5)) {
    override fun codec(): MapCodec<out HorizontalDirectionalBlock> = simpleCodec { BallCushionBlock(it) }
}
