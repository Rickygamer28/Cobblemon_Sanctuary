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
