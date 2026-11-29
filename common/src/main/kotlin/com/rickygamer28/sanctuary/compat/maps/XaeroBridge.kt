package com.rickygamer28.sanctuary.compat.maps

import com.rickygamer28.sanctuary.CobblemonSanctuary
import com.rickygamer28.sanctuary.client.ClientMarkers
import net.minecraft.client.Minecraft
import net.minecraft.resources.ResourceLocation
import xaero.common.minimap.waypoints.Waypoint
import xaero.hud.minimap.BuiltInHudModules
import xaero.hud.minimap.module.MinimapSession
import xaero.hud.minimap.waypoint.WaypointColor
import xaero.hud.minimap.waypoint.WaypointPurpose

/**
 * Xaero's Minimap: the town and the habitats as waypoints while you're in the valley. They're the minimap's
 * "custom waypoints" for mods: never saved, shown wherever you are, so they're only there in the Sanctuary dimension.
 */
object XaeroBridge {
    private val ID: ResourceLocation = ResourceLocation.fromNamespaceAndPath(CobblemonSanctuary.MOD_ID, "habitats")
    private var shownKey = Int.MIN_VALUE
    private var shownIn: MinimapSession? = null

    fun tick(mc: Minecraft) {
        val session = BuiltInHudModules.MINIMAP.currentSession ?: run { shownIn = null; return }
        val places = ClientMarkers.shown(mc)
        val key = if (places.isEmpty()) 0 else ClientMarkers.version
        if (key == shownKey && session === shownIn) return
        val map = session.worldManager.getCustomWaypoints(ID)
        map.clear()
        for ((i, p) in places.withIndex()) {
            map.put(i, Waypoint(p.x, p.y, p.z, p.name, initials(p.name), nearest(p.color), WaypointPurpose.NORMAL, false, true))
        }
        shownKey = key
        shownIn = session
    }

    /** One or two letters for the waypoint's icon ("Fo" for the Forest). */
    private fun initials(name: String): String {
        val word = name.removeSuffix("'s Town").let { if (name.endsWith("'s Town")) "Town" else it }
        return word.filter { it.isLetter() }.take(2).ifEmpty { "S" }
    }

    /** Xaero's waypoints come in a set of colours: the one closest to the habitat's. */
    private fun nearest(rgb: Int): WaypointColor = WaypointColor.entries.minBy { c ->
        val h = c.hex
        val dr = ((h shr 16) and 255) - ((rgb shr 16) and 255)
        val dg = ((h shr 8) and 255) - ((rgb shr 8) and 255)
        val db = (h and 255) - (rgb and 255)
        dr * dr + dg * dg + db * db
    }
}
