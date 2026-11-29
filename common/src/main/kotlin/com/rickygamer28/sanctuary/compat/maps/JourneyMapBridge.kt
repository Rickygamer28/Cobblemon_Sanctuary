package com.rickygamer28.sanctuary.compat.maps

import com.rickygamer28.sanctuary.CobblemonSanctuary
import com.rickygamer28.sanctuary.SanctuaryDimension
import com.rickygamer28.sanctuary.client.ClientMarkers
import journeymap.api.v2.client.IClientAPI
import journeymap.api.v2.client.IClientPlugin
import journeymap.api.v2.common.JourneyMapPlugin
import journeymap.api.v2.common.waypoint.WaypointFactory
import net.minecraft.client.Minecraft
import net.minecraft.core.BlockPos

/** JourneyMap finds this plugin (by its annotation on NeoForge, the "journeymap" entrypoint on Fabric). */
@JourneyMapPlugin(apiVersion = "2.0.0")
class SanctuaryJourneyMapPlugin : IClientPlugin {
    override fun getModId(): String = CobblemonSanctuary.MOD_ID
    override fun initialize(api: IClientAPI) { JourneyMapBridge.api = api }
}

/** JourneyMap: the town and the habitats as waypoints in the Sanctuary dimension (not saved: they follow the valley). */
object JourneyMapBridge {
    @Volatile var api: IClientAPI? = null
    private var shown = -1

    fun tick(mc: Minecraft) {
        val api = api ?: return
        if (mc.level == null) { shown = -1; return }
        if (ClientMarkers.version == shown) return
        shown = ClientMarkers.version
        api.removeAllWaypoints(CobblemonSanctuary.MOD_ID)
        for (p in ClientMarkers.places) {
            val wp = WaypointFactory.createClientWaypoint(CobblemonSanctuary.MOD_ID, BlockPos(p.x, p.y, p.z), p.name, SanctuaryDimension.KEY, false)
            wp.setColor(p.color and 0xFFFFFF)
            api.addWaypoint(CobblemonSanctuary.MOD_ID, wp)
        }
    }
}
