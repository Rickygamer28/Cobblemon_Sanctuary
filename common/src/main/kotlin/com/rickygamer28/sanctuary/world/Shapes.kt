package com.rickygamer28.sanctuary.world

import net.minecraft.core.BlockPos
import net.minecraft.server.level.ServerLevel
import net.minecraft.world.level.block.Block
import net.minecraft.world.level.block.FenceBlock
import net.minecraft.world.level.block.FenceGateBlock
import net.minecraft.world.level.block.IronBarsBlock
import net.minecraft.world.level.block.StairBlock
import net.minecraft.world.level.block.WallBlock

/**
 * Buildings go up block by block without the game's own neighbour updates (so nothing falls, flows or pops off while
 * they're half built). Once one is up, its stairs take their corner shapes, and its fences, walls, panes, bars and
 * gates join up with what's beside them, as if each had been put down by hand.
 */
object Shapes {
    private const val FLAGS = Block.UPDATE_CLIENTS

    /** Does [block] take its shape from its neighbours? */
    private fun shaped(block: Block) = block is StairBlock || block is FenceBlock || block is WallBlock || block is IronBarsBlock || block is FenceGateBlock

    /** Settles the blocks at [positions]. */
    fun settle(level: ServerLevel, positions: Iterable<BlockPos>) {
        for (p in positions) one(level, p)
    }

    /** Settles every such block in the box from [a] to [b] (loaded chunks only). */
    fun settleBox(level: ServerLevel, a: BlockPos, b: BlockPos) {
        for (x in minOf(a.x, b.x)..maxOf(a.x, b.x)) for (z in minOf(a.z, b.z)..maxOf(a.z, b.z)) {
            if (!level.hasChunk(x shr 4, z shr 4)) continue
            for (y in minOf(a.y, b.y)..maxOf(a.y, b.y)) one(level, BlockPos(x, y, z))
        }
    }

    private fun one(level: ServerLevel, p: BlockPos) {
        if (!level.hasChunk(p.x shr 4, p.z shr 4)) return
        val st = level.getBlockState(p)
        if (!shaped(st.block)) return
        val now = runCatching { Block.updateFromNeighbourShapes(st, level, p) }.getOrNull() ?: return
        // (only its shape: never swapped for something else, or taken away)
        if (now != st && now.`is`(st.block)) level.setBlock(p, now, FLAGS)
    }
}
