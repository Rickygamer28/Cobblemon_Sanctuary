package com.rickygamer28.sanctuary.compat

import com.rickygamer28.sanctuary.Platform
import com.rickygamer28.sanctuary.Sanctuaries
import com.rickygamer28.sanctuary.data.Sanctuary
import com.rickygamer28.sanctuary.life.Residents
import com.rickygamer28.sanctuary.ui.RegionMap
import net.minecraft.nbt.CompoundTag
import net.minecraft.nbt.ListTag
import net.minecraft.server.level.ServerLevel
import net.minecraft.server.level.ServerPlayer
import java.util.UUID

/**
 * JourneyMap and Xaero's maps: the valley's region map for their maps. Players in a sanctuary are sent where each
 * awake habitat is (the region map's grid, the habitats' names and colours) and where its buildings are; the client's
 * JourneyMap plugin draws the habitats' borders and names and a marker on each building, Xaero's World Map (and Minimap,
 * with it) colours the habitats' chunks, and Xaero's Minimap gets a waypoint on each building (shown on its maps). Sent whatever the
 * server has installed, as these map mods are often only on the players' side (it's small, and only sent on changes).
 */
object MapOverlay {
    val present: Boolean by lazy { runCatching { listOf("journeymap", "xaeroworldmap", "xaerominimap").any { Platform.current.isModLoaded(it) } }.getOrDefault(false) }

    /** What each player was last sent (the sanctuary, and the map's version). */
    private val sent = HashMap<UUID, Pair<UUID, Int>>()

    /** Every few seconds for each sanctuary: anyone in it who hasn't its current map gets it. */
    fun tick(level: ServerLevel, s: Sanctuary, now: Long, players: List<ServerPlayer>) {
        if (players.isEmpty() || (now / 20L + (s.id.hashCode() and 7)) % 5L != 0L) return
        val here = players.filter { Sanctuaries.at(level, it.blockPosition())?.id == s.id }
        if (here.isEmpty()) return
        val map = RegionMap.build(s)
        val bytes = map.getByteArray("map")
        val order = RegionMap.zoneOrder(s)
        val marks = com.rickygamer28.sanctuary.world.MapMarkers.of(s)
        val version = bytes.contentHashCode() * 31 + order.hashCode() + s.unlocked.hashCode() +
            marks.fold(17) { h, m -> h * 31 + m.icon.hashCode() + m.name.hashCode() * 7 + m.pos.hashCode() * 13 }
        val fresh = here.filter { sent[it.uuid] != s.id to version }
        if (fresh.isEmpty()) return
        val tag = com.rickygamer28.sanctuary.life.Spectacles.tag("regions") {
            putByteArray("map", bytes)
            putInt("n", RegionMap.N)
            putInt("cx", s.center.x); putInt("cz", s.center.z); putInt("r", s.size.radius); putInt("y", s.center.y)
            putString("owner", s.ownerName)
            put("zones", ListTag().also { l ->
                for ((i, zone) in order.withIndex()) {
                    if (zone !in s.unlocked) continue
                    l.add(CompoundTag().also { it.putInt("i", i + 2); it.putString("n", Residents.zoneName(zone)); it.putInt("c", com.rickygamer28.sanctuary.ui.typeColor(zone)) })
                }
            })
            // the buildings, for markers
            put("marks", ListTag().also { l ->
                for (m in marks) l.add(CompoundTag().also {
                    it.putString("i", m.icon); it.putString("n", m.name); it.putString("t", m.tag); it.putInt("c", m.color)
                    it.putInt("x", m.pos.x); it.putInt("y", m.pos.y); it.putInt("z", m.pos.z)
                })
            })
        }
        com.rickygamer28.sanctuary.life.Spectacles.fx(fresh, tag)
        for (p in fresh) sent[p.uuid] = s.id to version
        if (sent.size > 500) sent.clear()
    }

    fun forget(player: UUID) { sent.remove(player) }
}
