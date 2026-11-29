package com.rickygamer28.sanctuary.world

import com.rickygamer28.sanctuary.CobblemonSanctuary
import com.rickygamer28.sanctuary.SanctuaryDimension
import net.minecraft.world.level.chunk.ChunkGenerator
import java.util.concurrent.atomic.AtomicInteger

/**
 * Keeps other mods' structures and features out of the Sanctuary dimension. Its world settings already ask for none,
 * but mods can add theirs in ways that get around that; the dimension's chunk generator is told to skip them.
 * (Called from the world-generation threads.)
 */
object StructureGuard {
    @Volatile private var generator: ChunkGenerator? = null
    /** How many chunks were kept free of structures and of features (for the self-test). */
    val structureChunks = AtomicInteger()
    val featureChunks = AtomicInteger()

    private fun isSanctuary(g: ChunkGenerator): Boolean {
        val mine = generator ?: CobblemonSanctuary.server?.getLevel(SanctuaryDimension.KEY)?.chunkSource?.generator?.also { generator = it } ?: return false
        return g === mine
    }

    @JvmStatic
    fun noStructures(g: ChunkGenerator): Boolean = isSanctuary(g).also { if (it) structureChunks.incrementAndGet() }

    @JvmStatic
    fun noFeatures(g: ChunkGenerator): Boolean = isSanctuary(g).also { if (it) featureChunks.incrementAndGet() }

    /** A new world (single player): its own Sanctuary dimension. */
    fun reset() { generator = null }
}
