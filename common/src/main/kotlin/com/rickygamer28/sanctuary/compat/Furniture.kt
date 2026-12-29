package com.rickygamer28.sanctuary.compat

import com.rickygamer28.sanctuary.SanctuaryConfig
import com.rickygamer28.sanctuary.Platform
import net.minecraft.core.BlockPos
import net.minecraft.core.Direction
import net.minecraft.core.registries.BuiltInRegistries
import net.minecraft.resources.ResourceLocation
import net.minecraft.server.level.ServerLevel
import net.minecraft.world.level.block.Block
import net.minecraft.world.level.block.Blocks
import net.minecraft.world.level.block.state.BlockState
import net.minecraft.world.level.block.state.properties.BlockStateProperties
import net.minecraft.world.level.block.state.properties.DoubleBlockHalf

/**
 * CobbleFurnies' furniture for the valley's own decorations, where it fits: the café sets along the routes, the tea
 * party in the fairy garden, the town buildings' rooms, the desert ruins' statue. Without it (or with the server's
 * "Furniture in the valley" off) everything is as before, in plain blocks. Residents sit and nap on it (see Props).
 */
object Furniture {
    const val NS = "cobblefurnies"
    val present: Boolean by lazy { runCatching { Platform.current.isModLoaded(NS) }.getOrDefault(false) }

    /** Furniture is used for new decorations. */
    fun on(): Boolean = present && runCatching { SanctuaryConfig.furniture.get() }.getOrDefault(true)

    private val cache = HashMap<String, Block?>()

    /** A CobbleFurnies block by its name ("oak_chair"), or null. */
    fun block(name: String): Block? = cache.getOrPut(name) {
        BuiltInRegistries.BLOCK.get(ResourceLocation.fromNamespaceAndPath(NS, name)).takeIf { it != Blocks.AIR }
    }

    fun isFurniture(st: BlockState) = BuiltInRegistries.BLOCK.getKey(st.block).namespace == NS

    /**
     * The block [name], facing [facing] (where it has a facing), a lamp lit. Null when furniture isn't in use here or
     * the block isn't in this version.
     */
    fun state(name: String, facing: Direction? = null): BlockState? {
        if (!on()) return null
        var st = block(name)?.defaultBlockState() ?: return null
        if (facing != null && facing.axis.isHorizontal && st.hasProperty(BlockStateProperties.HORIZONTAL_FACING)) st = st.setValue(BlockStateProperties.HORIZONTAL_FACING, facing)
        if (st.hasProperty(BlockStateProperties.LIT)) st = st.setValue(BlockStateProperties.LIT, true)
        if (st.hasProperty(BlockStateProperties.WATERLOGGED)) st = st.setValue(BlockStateProperties.WATERLOGGED, false)
        return st
    }

    /** Is it two blocks tall (a statue, a bonsai)? */
    fun tall(st: BlockState) = st.hasProperty(BlockStateProperties.DOUBLE_BLOCK_HALF)

    /**
     * Puts it at [pos] (both halves of a tall one), then lets it join up with what's beside it (tables and sofas join
     * into longer ones). [flags] as for setBlock.
     */
    fun place(level: ServerLevel, pos: BlockPos, st: BlockState, flags: Int) {
        if (tall(st)) {
            level.setBlock(pos, st.setValue(BlockStateProperties.DOUBLE_BLOCK_HALF, DoubleBlockHalf.LOWER), flags)
            level.setBlock(pos.above(), st.setValue(BlockStateProperties.DOUBLE_BLOCK_HALF, DoubleBlockHalf.UPPER), flags)
        } else level.setBlock(pos, st, flags)
        settle(level, pos)
    }

    /** Lets the furniture at [pos] and around it take its joined shape (after they've all been put down). */
    fun settle(level: ServerLevel, pos: BlockPos) {
        for (p in listOf(pos, pos.north(), pos.south(), pos.east(), pos.west())) {
            val st = level.getBlockState(p)
            if (!isFurniture(st)) continue
            val shaped = runCatching { Block.updateFromNeighbourShapes(st, level, p) }.getOrDefault(st)
            if (shaped != st && shaped.`is`(st.block)) level.setBlock(p, shaped, Block.UPDATE_CLIENTS)
        }
    }

    /** CobbleFurnies' wood for one of ours ("oak", "cherry", …), oak when it hasn't that one. */
    fun wood(planks: Block): String {
        val w = BuiltInRegistries.BLOCK.getKey(planks).path.removeSuffix("_planks")
        return if (block("${w}_chair") != null) w else "oak"
    }

    /** Each habitat's wood for the café sets along its route. */
    fun woodFor(zone: String?): String = when (zone) {
        "water", "flying" -> "birch"; "grass", "bug" -> "jungle"; "poison" -> "mangrove"; "fairy", "psychic" -> "cherry"
        "ghost", "dark", "dragon" -> "dark_oak"; "ground" -> "acacia"; "ice", "rock", "fighting" -> "spruce"
        "fire" -> "crimson"; "electric", "steel" -> "warped"; else -> "oak"
    }.let { if (block("${it}_chair") != null) it else "oak" }
}
