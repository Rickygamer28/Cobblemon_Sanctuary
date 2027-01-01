package com.rickygamer28.sanctuary.ui

import com.rickygamer28.sanctuary.SanctuaryDimension
import com.rickygamer28.sanctuary.data.Sanctuary
import com.rickygamer28.sanctuary.world.BiomeDresser
import com.rickygamer28.sanctuary.world.Caves
import com.rickygamer28.sanctuary.world.Landmarks
import com.rickygamer28.sanctuary.world.ZoneLayout
import net.minecraft.core.BlockPos
import net.minecraft.nbt.CompoundTag
import net.minecraft.nbt.ListTag
import java.util.UUID
import kotlin.math.max

/**
 * The map on the Region page: for each cell of an [N]×[N] grid over the valley, which area it is (a pocket shows
 * as its own habitat), how high the ground is (for hill shading), and what's there (a route, a pocket, water, a
 * cave below, a cave mouth). Plus markers: landmarks, the volcano and the snowy summit, the cave entrances.
 * Worked out once and kept until the region changes.
 */
object RegionMap {
    const val N = 128
    const val ROUTE = 1
    const val POCKET = 2
    const val CAVE = 4
    const val WATER = 8
    const val MOUTH = 16
    const val RIVER = 32

    private class Cached(val key: Long, val tag: CompoundTag)
    private val cache = HashMap<UUID, Cached>()

    private fun key(s: Sanctuary): Long {
        var k = s.layoutSalt * 1_000_003L + s.size.radius * 31L + s.unlocked.hashCode() * 7L + s.landmarks.hashCode() + s.looksKey() * 13L +
            s.routeStyle * 101L + (if (com.rickygamer28.sanctuary.world.Rivers.enabled(s)) 7_919L else 0L) + s.riverStyle * 104_729L +
            s.habitatPieces.keys.count { it.startsWith("m:") || it.startsWith("f:") } * 7_727L + s.habitatPieces.keys.filter { it.startsWith("m:") || it.startsWith("f:") }.sorted().hashCode()
        for ((zone, hb) in s.habitats) k = k * 31 + zone.hashCode() + hb.x * 131L + hb.z
        return k
    }

    /** The custom types' zones, in the order the map numbers them (after the standard habitats). */
    fun customOrder(s: Sanctuary): List<String> = ZoneLayout.customZones(s) + (s.customPockets + s.customSubs.keys).filter { it !in s.habitats }.toSortedSet()

    /** What each number on the map is: 2 on, the standard habitats, then the custom types' zones. */
    fun zoneOrder(s: Sanctuary): List<String> = ZoneLayout.HABITATS + customOrder(s)

    fun build(s: Sanctuary): CompoundTag {
        val key = key(s)
        cache[s.id]?.takeIf { it.key == key }?.let { return it.tag }
        return com.rickygamer28.sanctuary.Perf.time("regionMap.build") { buildMap(s, key) }
    }

    private fun buildMap(s: Sanctuary, key: Long): CompoundTag {
        val zones = ByteArray(N * N)
        val heights = ByteArray(N * N)
        val flags = ByteArray(N * N)
        val r = s.size.radius
        val g = SanctuaryDimension.GROUND_Y
        // (custom types' own habitats, then their pockets: in the Region list's order)
        val customs = customOrder(s)
        for (i in 0 until N) for (j in 0 until N) {
            val x = s.center.x - r + ((i + 0.5) * 2 * r / N).toInt()
            val z = s.center.z - r + ((j + 0.5) * 2 * r / N).toInt()
            val hit = ZoneLayout.locate(s, x, z) ?: continue
            val c = j * N + i
            var f = 0
            var zone = hit.zone
            val pocket = ZoneLayout.pocketAt(s, x, z)?.takeIf { it.first.live(s) && it.second <= it.first.r }
            if (pocket != null) { zone = pocket.first.zone; f = f or POCKET }
            // (the standard habitats are 2..12, the custom types' own habitats 13 on, in the Region list's order)
            val k = ZoneLayout.HABITATS.indexOf(zone).let { if (it >= 0) it else customs.indexOf(zone).let { ci -> if (ci >= 0) 11 + ci else -1 } }
            zones[c] = (if (k >= 0 && zone in s.unlocked) k + 2 else 1).toByte()
            val h = BiomeDresser.targetHeight(s, x, z, ZoneLayout.HABITATS)
            heights[c] = (h - g + 40).coerceIn(0, 255).toByte()
            if (h < BiomeDresser.WATER_Y || BiomeDresser.pondLevel(s, x, z) != null) f = f or WATER
            // (a cell is a few blocks across: a route or a stream through any of it shows, so their lines join up)
            val cellW = 2.0 * r / N
            if (hit.zone in s.unlocked && hit.dist > s.size.hubRadius - 4 && BiomeDresser.routeDistance(s, x, z) < max(3.5, cellW * 0.55)) f = f or ROUTE
            com.rickygamer28.sanctuary.world.Rivers.at(s, x, z)?.let { rv -> if (rv.dist < rv.half + cellW * 0.45) f = f or RIVER or WATER }
            Caves.at(s, x, z)?.let { f = f or (if (it.mouth) MOUTH else CAVE) }
            flags[c] = f.toByte()
        }
        val marks = ListTag()
        fun mark(kind: String, name: String, x: Double, z: Double, zone: String, icon: String = "", color: Int = 0) = marks.add(CompoundTag().also {
            it.putString("k", kind); it.putString("n", name); it.putString("zone", zone)
            it.putFloat("x", ((x - s.center.x) / r).toFloat()); it.putFloat("z", ((z - s.center.z) / r).toFloat())
            if (icon.isNotEmpty()) { it.putString("i", icon); it.putInt("c", color) }
        })
        for ((zone, pos) in s.landmarks) if (pos != Landmarks.NONE && zone in s.unlocked) {
            val p = BlockPos.of(pos)
            mark("landmark", "${ZoneLayout.NAMES[zone] ?: zone}: landmark", p.x + 0.5, p.z + 0.5, zone)
        }
        // the buildings (the town's, the habitats', the other mods'), the Guardian's Rise and the legends' shrines
        for (m in com.rickygamer28.sanctuary.world.MapMarkers.of(s)) {
            val zone = ZoneLayout.locate(s, m.pos.x, m.pos.z)?.zone ?: ZoneLayout.HUB
            mark("building", m.name, m.pos.x + 0.5, m.pos.z + 0.5, zone, m.icon, m.color)
        }
        if ("fire" in s.unlocked) BiomeDresser.peakOf(s, "fire")?.let { mark("peak", "The volcano's crater", it.first, it.second, "fire") }
        if ("ice" in s.unlocked) BiomeDresser.peakOf(s, "ice")?.let { mark("peak", "The snowy summit", it.first, it.second, "ice") }
        for ((zone, ex, ez) in Caves.entrances(s)) mark("cave", "Cave entrance", ex, ez, zone)
        for (h in Caves.halls(s)) mark("hall", "${Caves.HALL_NAMES[h.zone] ?: "A cave hall"} (underground)", h.hallX, h.hallZ, h.zone)
        val tag = CompoundTag()
        tag.putByteArray("map", zones)
        tag.putByteArray("mapH", heights)
        tag.putByteArray("mapF", flags)
        tag.put("mapMarks", marks)
        cache[s.id] = Cached(key, tag)
        return tag
    }

    fun forget(id: UUID) { cache.remove(id) }
}
