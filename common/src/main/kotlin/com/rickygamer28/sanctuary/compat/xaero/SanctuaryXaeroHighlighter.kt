package com.rickygamer28.sanctuary.compat.xaero

import com.rickygamer28.sanctuary.SanctuaryDimension
import com.rickygamer28.sanctuary.client.ClientRegions
import net.minecraft.network.chat.Component
import net.minecraft.resources.ResourceKey
import net.minecraft.world.level.Level
import xaero.map.highlight.ChunkHighlighter

/**
 * Xaero's World Map (and its Minimap, through it): the sanctuary's habitats on the map, each chunk washed in its
 * habitat's colour with a stronger edge where one habitat meets another, and the habitat's name when you point at it.
 * Registered by the mixin on its highlighter registry, so only ever loaded with Xaero's World Map; it reads the region
 * map the server sends (client.ClientRegions), worked out again whenever that changes. Xaero asks from its own
 * threads, so what it reads is built whole and swapped in at once.
 */
class SanctuaryXaeroHighlighter : ChunkHighlighter(true) {
    private class Cells(val zones: List<ClientRegions.Zone>, val chunks: HashMap<Long, Int>, val regions: HashMap<Long, Int>)

    @Volatile private var map = Cells(emptyList(), HashMap(), HashMap())

    private fun key(x: Int, z: Int): Long = (x.toLong() shl 32) or (z.toLong() and 0xFFFFFFFFL)

    /** The map for the habitats the server last sent (built again when they change). */
    private fun current(): Cells {
        val zones = ClientRegions.zones
        val m = map
        if (m.zones === zones) return m
        val chunks = HashMap<Long, Int>()
        for ((i, zone) in zones.withIndex()) for (r in zone.rects) {
            // the chunks whose middle is in this run of the habitat
            for (cx in Math.floorDiv(r[0] - 8, 16)..Math.floorDiv(r[2] - 9, 16) + 1) {
                val mx = cx * 16 + 8
                if (mx < r[0] || mx >= r[2]) continue
                for (cz in Math.floorDiv(r[1] - 8, 16)..Math.floorDiv(r[3] - 9, 16) + 1) {
                    val mz = cz * 16 + 8
                    if (mz < r[1] || mz >= r[3]) continue
                    chunks[key(cx, cz)] = i
                }
            }
        }
        val regions = HashMap<Long, Int>()
        for ((k, i) in chunks) {
            val rk = key((k shr 32).toInt() shr 5, k.toInt() shr 5)
            regions[rk] = (regions[rk] ?: 17) * 31 + (k.hashCode() xor (i * 7919) xor zones[i].color)
        }
        return Cells(zones, chunks, regions).also { map = it }
    }

    private fun here(dim: ResourceKey<Level>?) = dim == SanctuaryDimension.KEY

    private fun zoneAt(dim: ResourceKey<Level>?, cx: Int, cz: Int): ClientRegions.Zone? {
        if (!here(dim)) return null
        val m = current()
        return m.chunks[key(cx, cz)]?.let { m.zones.getOrNull(it) }
    }

    override fun calculateRegionHash(dim: ResourceKey<Level>?, regionX: Int, regionZ: Int): Int =
        if (!here(dim)) 0 else current().regions[key(regionX, regionZ)] ?: 0

    override fun regionHasHighlights(dim: ResourceKey<Level>?, regionX: Int, regionZ: Int): Boolean =
        here(dim) && current().regions.containsKey(key(regionX, regionZ))

    override fun chunkIsHighlit(dim: ResourceKey<Level>?, chunkX: Int, chunkZ: Int): Boolean = zoneAt(dim, chunkX, chunkZ) != null

    /** Its colours: the middle, then the north, east, south and west edges (RGBA). */
    override fun getColors(dim: ResourceKey<Level>?, chunkX: Int, chunkZ: Int): IntArray? {
        if (!here(dim)) return null
        val m = current()
        val i = m.chunks[key(chunkX, chunkZ)] ?: return null
        val rgb = m.zones.getOrNull(i)?.color ?: return null
        val wash = (rgb shl 8) or 0x3A
        val edge = (rgb shl 8) or 0xB0
        fun side(dx: Int, dz: Int) = if (m.chunks[key(chunkX + dx, chunkZ + dz)] == i) wash else edge
        return intArrayOf(wash, side(0, -1), side(1, 0), side(0, 1), side(-1, 0))
    }

    override fun getChunkHighlightSubtleTooltip(dim: ResourceKey<Level>?, chunkX: Int, chunkZ: Int): Component? =
        zoneAt(dim, chunkX, chunkZ)?.let { Component.literal(it.name).withColor(it.color) }

    override fun getChunkHighlightBluntTooltip(dim: ResourceKey<Level>?, chunkX: Int, chunkZ: Int): Component? =
        zoneAt(dim, chunkX, chunkZ)?.let { Component.literal("${it.name} (${ClientRegions.owner}'s sanctuary)").withColor(it.color) }

    override fun addMinimapBlockHighlightTooltips(list: MutableList<Component>, dim: ResourceKey<Level>?, blockX: Int, blockZ: Int, width: Int) {
        zoneAt(dim, blockX shr 4, blockZ shr 4)?.let { list += Component.literal(it.name).withColor(it.color) }
    }
}
