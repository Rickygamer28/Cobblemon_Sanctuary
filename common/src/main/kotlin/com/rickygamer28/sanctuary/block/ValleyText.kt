package com.rickygamer28.sanctuary.block

import com.mojang.serialization.MapCodec
import net.minecraft.core.BlockPos
import net.minecraft.core.Direction
import net.minecraft.core.HolderLookup
import net.minecraft.core.component.DataComponents
import net.minecraft.core.particles.ParticleTypes
import net.minecraft.nbt.CompoundTag
import net.minecraft.nbt.ListTag
import net.minecraft.nbt.StringTag
import net.minecraft.nbt.Tag
import net.minecraft.network.protocol.Packet
import net.minecraft.network.protocol.game.ClientGamePacketListener
import net.minecraft.network.protocol.game.ClientboundBlockEntityDataPacket
import net.minecraft.util.RandomSource
import net.minecraft.world.entity.LivingEntity
import net.minecraft.world.item.ItemStack
import net.minecraft.world.item.context.BlockPlaceContext
import net.minecraft.world.level.BlockGetter
import net.minecraft.world.level.Level
import net.minecraft.world.level.block.Block
import net.minecraft.world.level.block.EntityBlock
import net.minecraft.world.level.block.HorizontalDirectionalBlock
import net.minecraft.world.level.block.entity.BlockEntity
import net.minecraft.world.level.block.state.BlockState
import net.minecraft.world.level.block.state.StateDefinition
import net.minecraft.world.level.block.state.properties.BooleanProperty
import net.minecraft.world.level.block.state.properties.IntegerProperty
import net.minecraft.world.phys.shapes.CollisionContext
import net.minecraft.world.phys.shapes.Shapes
import net.minecraft.world.phys.shapes.VoxelShape

/** A box given as it is facing north, turned to face [d] (as the blockstates turn the models). */
internal fun turnedBox(d: Direction, x0: Double, y0: Double, z0: Double, x1: Double, y1: Double, z1: Double): VoxelShape = when (d) {
    Direction.EAST -> Block.box(16 - z1, y0, x0, 16 - z0, y1, x1)
    Direction.SOUTH -> Block.box(16 - x1, y0, 16 - z1, 16 - x0, y1, 16 - z0)
    Direction.WEST -> Block.box(z0, y0, 16 - x1, z1, y1, 16 - x0)
    else -> Block.box(x0, y0, z0, x1, y1, z1)
}
/** A shape of boxes (each x0, y0, z0, x1, y1, z1, facing north) for each of the four ways. */
internal fun facingShapes(vararg boxes: DoubleArray): Map<Direction, VoxelShape> = Direction.Plane.HORIZONTAL.associateWith { d ->
    boxes.map { b -> turnedBox(d, b[0], b[1], b[2], b[3], b[4], b[5]) }.reduce { a, b -> Shapes.or(a, b) }
}

/** How a text block's writing is laid out (the client draws it to match its model). */
enum class TextStyle { SIGN, BOARD, STONE }

/** The writing on one of the valley's own signs: a route sign, an arm of a signpost, a route's stone. */
class ValleyTextBlockEntity(pos: BlockPos, state: BlockState) : BlockEntity(com.rickygamer28.sanctuary.registry.Decor.TEXT_ENTITY.get(), pos, state) {
    var lines: List<String> = emptyList()
        private set

    /** Writes [text] (four lines at most) and lets everyone nearby see it. */
    fun write(text: List<String>) {
        lines = text.take(4).map { it.take(40) }
        setChanged()
        level?.let { it.sendBlockUpdated(blockPos, blockState, blockState, Block.UPDATE_CLIENTS) }
    }

    override fun saveAdditional(tag: CompoundTag, registries: HolderLookup.Provider) {
        super.saveAdditional(tag, registries)
        val list = ListTag()
        for (l in lines) list.add(StringTag.valueOf(l))
        tag.put("Lines", list)
    }
    override fun loadAdditional(tag: CompoundTag, registries: HolderLookup.Provider) {
        super.loadAdditional(tag, registries)
        val list = tag.getList("Lines", Tag.TAG_STRING.toInt())
        lines = (0 until list.size).map { list.getString(it) }
    }
    override fun getUpdateTag(registries: HolderLookup.Provider): CompoundTag = saveWithoutMetadata(registries)
    override fun getUpdatePacket(): Packet<ClientGamePacketListener> = ClientboundBlockEntityDataPacket.create(this)
}

/**
 * A decoration with writing on its front: a route sign, a signpost's arm (hung on the side of a post, [wall]) or a
 * route stone. The valley writes them; one a player puts down shows the name given to it in an anvil.
 */
class TextDecorBlock(properties: Properties, val style: TextStyle, private val shapes: Map<Direction, VoxelShape>, private val wall: Boolean) :
    HorizontalDirectionalBlock(properties), EntityBlock {
    init { registerDefaultState(stateDefinition.any().setValue(FACING, Direction.NORTH).setValue(PathStyle.STYLE, PathStyle.TOWN)) }
    override fun codec(): MapCodec<out HorizontalDirectionalBlock> = simpleCodec { TextDecorBlock(it, style, shapes, wall) }
    override fun createBlockStateDefinition(builder: StateDefinition.Builder<Block, BlockState>) { builder.add(FACING, PathStyle.STYLE) }
    override fun getStateForPlacement(context: BlockPlaceContext): BlockState? {
        if (wall) {
            val face = context.clickedFace
            if (!face.axis.isHorizontal) return null
            return defaultBlockState().setValue(FACING, face)
        }
        return defaultBlockState().setValue(FACING, context.horizontalDirection.opposite)
    }
    override fun getShape(state: BlockState, level: BlockGetter, pos: BlockPos, context: CollisionContext): VoxelShape = shapes[state.getValue(FACING)] ?: Shapes.block()
    override fun newBlockEntity(pos: BlockPos, state: BlockState): BlockEntity = ValleyTextBlockEntity(pos, state)
    override fun setPlacedBy(level: Level, pos: BlockPos, state: BlockState, placer: LivingEntity?, stack: ItemStack) {
        super.setPlacedBy(level, pos, state, placer, stack)
        if (level.isClientSide) return
        val name = stack.get(DataComponents.CUSTOM_NAME)?.string ?: return
        val be = level.getBlockEntity(pos) as? ValleyTextBlockEntity ?: return
        be.write(if (style == TextStyle.STONE) listOf("", name, "") else listOf("", name, "", ""))
    }
}

/** A gravestone of the haunted habitat: a rounded headstone, a cross or a low tablet ([STYLE]). */
class GravestoneBlock(properties: Properties) : HorizontalDirectionalBlock(properties) {
    init { registerDefaultState(stateDefinition.any().setValue(FACING, Direction.NORTH).setValue(STYLE, 0)) }
    override fun codec(): MapCodec<out HorizontalDirectionalBlock> = simpleCodec { GravestoneBlock(it) }
    override fun createBlockStateDefinition(builder: StateDefinition.Builder<Block, BlockState>) { builder.add(FACING, STYLE) }
    override fun getStateForPlacement(context: BlockPlaceContext): BlockState? =
        defaultBlockState().setValue(FACING, context.horizontalDirection.opposite).setValue(STYLE, Math.floorMod(context.clickedPos.hashCode(), 3))
    override fun getShape(state: BlockState, level: BlockGetter, pos: BlockPos, context: CollisionContext): VoxelShape =
        SHAPES[state.getValue(STYLE)].getValue(state.getValue(FACING))
    companion object {
        val STYLE: IntegerProperty = IntegerProperty.create("style", 0, 2)
        private val SHAPES = listOf(
            facingShapes(doubleArrayOf(3.0, 0.0, 5.5, 13.0, 1.2, 10.5), doubleArrayOf(4.0, 1.2, 6.5, 12.0, 11.0, 9.5)),
            facingShapes(doubleArrayOf(4.0, 0.0, 5.5, 12.0, 1.5, 10.5), doubleArrayOf(6.8, 1.5, 7.0, 9.2, 13.0, 9.0), doubleArrayOf(4.2, 8.5, 7.0, 11.8, 10.5, 9.0)),
            facingShapes(doubleArrayOf(3.0, 0.0, 6.0, 13.0, 8.0, 10.0)),
        )
    }
}

/**
 * A piece of the ring of stones round a rest spot's campfire: along a side of it, or at a corner ([CORNER]).
 * [FACING] is the way to the fire (at a corner, the fire is that way and the way clockwise from it).
 */
class FireRingBlock(properties: Properties) : HorizontalDirectionalBlock(properties) {
    init { registerDefaultState(stateDefinition.any().setValue(FACING, Direction.NORTH).setValue(CORNER, false)) }
    override fun codec(): MapCodec<out HorizontalDirectionalBlock> = simpleCodec { FireRingBlock(it) }
    override fun createBlockStateDefinition(builder: StateDefinition.Builder<Block, BlockState>) { builder.add(FACING, CORNER) }
    override fun getStateForPlacement(context: BlockPlaceContext): BlockState? = defaultBlockState().setValue(FACING, context.horizontalDirection)
    override fun getShape(state: BlockState, level: BlockGetter, pos: BlockPos, context: CollisionContext): VoxelShape = SHAPE
    companion object {
        val CORNER: BooleanProperty = BooleanProperty.create("corner")
        private val SHAPE = Block.box(0.0, 0.0, 0.0, 16.0, 3.5, 16.0)
    }
}

/** The park's Poké Ball fountain: water arcs out of the ball's band into the pool round it. */
class PokeFountainBlock(properties: Properties) : ValleyDecorBlock(properties, Block.box(2.0, 0.0, 2.0, 14.0, 14.5, 14.0)) {
    override fun codec(): MapCodec<out Block> = simpleCodec { PokeFountainBlock(it) }
    override fun animateTick(state: BlockState, level: Level, pos: BlockPos, random: RandomSource) {
        // splashes where each arc comes down, a drop or two off the top
        for ((dx, dz) in ARCS) if (random.nextInt(3) == 0)
            level.addParticle(ParticleTypes.SPLASH, pos.x + 0.5 + dx + (random.nextDouble() - 0.5) * 0.2, pos.y - 0.05, pos.z + 0.5 + dz + (random.nextDouble() - 0.5) * 0.2, 0.0, 0.05, 0.0)
        if (random.nextInt(4) == 0) level.addParticle(ParticleTypes.FALLING_WATER, pos.x + 0.5, pos.y + 1.0, pos.z + 0.5, 0.0, 0.0, 0.0)
    }
    companion object {
        private val ARCS = listOf(0.56 to 0.0, -0.56 to 0.0, 0.0 to 0.56, 0.0 to -0.56)
    }
}
