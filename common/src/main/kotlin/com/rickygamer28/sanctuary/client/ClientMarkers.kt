package com.rickygamer28.sanctuary.client

import com.rickygamer28.sanctuary.CobblemonSanctuary
import com.rickygamer28.sanctuary.Platform
import com.rickygamer28.sanctuary.SanctuaryDimension
import net.minecraft.client.Minecraft
import net.minecraft.nbt.CompoundTag
import net.minecraft.nbt.Tag

/** The town and habitats of the valley the player is in (from the server), shown as waypoints by map mods. */
object ClientMarkers {
    class Place(val name: String, val zone: String, val x: Int, val y: Int, val z: Int, val color: Int)

    @Volatile var places: List<Place> = emptyList()
        private set
    /** Goes up each time the places change. */
    @Volatile var version = 0
        private set

    fun onMarkers(tag: CompoundTag) {
        places = tag.getList("p", Tag.TAG_COMPOUND.toInt()).map { t ->
            val c = t as CompoundTag
            Place(c.getString("n"), c.getString("z"), c.getInt("x"), c.getInt("y"), c.getInt("zz"), c.getInt("c"))
        }
        version++
    }

    /** What the map mods should show right now: the places while in the Sanctuary dimension, nothing anywhere else. */
    fun shown(mc: Minecraft): List<Place> =
        if (mc.level?.dimension() == SanctuaryDimension.KEY) places else emptyList()

    private val xaero by lazy { Platform.current.isModLoaded("xaerominimap") || Platform.current.isModLoaded("xaerominimapfair") }
    private val journeyMap by lazy { Platform.current.isModLoaded("journeymap") }
    private var failedXaero = false

    /** Called every client tick. */
    fun tick() {
        val mc = Minecraft.getInstance()
        if (mc.level == null) { if (places.isNotEmpty()) { places = emptyList(); version++ } }
        if (xaero && !failedXaero) try {
            com.rickygamer28.sanctuary.compat.maps.XaeroBridge.tick(mc)
        } catch (t: Throwable) {
            // another version of Xaero's Minimap than the one this was made for: no waypoints, but nothing breaks
            failedXaero = true
            CobblemonSanctuary.LOGGER.warn("Sanctuary waypoints for Xaero's Minimap are off: {}", t.toString())
        }
        if (journeyMap) runCatching { com.rickygamer28.sanctuary.compat.maps.JourneyMapBridge.tick(mc) }
    }
}
