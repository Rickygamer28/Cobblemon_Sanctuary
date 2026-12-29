package com.rickygamer28.sanctuary.compat.journeymap

import com.rickygamer28.sanctuary.CobblemonSanctuary
import com.rickygamer28.sanctuary.SanctuaryDimension
import com.rickygamer28.sanctuary.client.ClientRegions
import journeymap.api.v2.client.IClientAPI
import journeymap.api.v2.client.IClientPlugin
import journeymap.api.v2.client.display.PolygonOverlay
import journeymap.api.v2.client.model.ShapeProperties
import journeymap.api.v2.client.model.TextProperties
import journeymap.api.v2.client.util.PolygonHelper
import journeymap.api.v2.common.JourneyMapPlugin
import net.minecraft.client.Minecraft
import java.awt.Rectangle
import java.awt.geom.Area

/**
 * JourneyMap: the sanctuary's habitats on its maps, each with a border and a faint wash of its colour, and its name.
 * JourneyMap finds this by itself (on Fabric, through the "journeymap" entrypoint); nothing else refers to it, so it's
 * only loaded with JourneyMap.
 */
@JourneyMapPlugin(apiVersion = "2.0.0")
class SanctuaryJourneyMapPlugin : IClientPlugin {
    private var api: IClientAPI? = null

    override fun getModId(): String = CobblemonSanctuary.MOD_ID

    override fun initialize(jmClientApi: IClientAPI) {
        api = jmClientApi
        ClientRegions.onChange = { Minecraft.getInstance().execute { redraw() } }
        redraw()
    }

    private fun redraw() {
        val jm = api ?: return
        runCatching {
            jm.removeAll(CobblemonSanctuary.MOD_ID)
            for ((zi, zone) in ClientRegions.zones.withIndex()) {
                val area = Area()
                for (r in zone.rects) area.add(Area(Rectangle(r[0], r[1], r[2] - r[0], r[3] - r[1])))
                val shape = ShapeProperties().setStrokeColor(zone.color).setStrokeOpacity(0.9f).setStrokeWidth(2f)
                    .setFillColor(zone.color).setFillOpacity(0.12f)
                val text = TextProperties().setColor(zone.color).setOpacity(1f).setBackgroundOpacity(0.4f).setFontShadow(true).setScale(1.5f)
                for ((pi, poly) in PolygonHelper.createPolygonFromArea(area, ClientRegions.y).withIndex()) {
                    val overlay = PolygonOverlay(CobblemonSanctuary.MOD_ID, SanctuaryDimension.KEY, shape, poly)
                    overlay.setOverlayGroupName("Sanctuary habitats")
                    overlay.setTitle("${zone.name} (${ClientRegions.owner}'s sanctuary)")
                    if (pi == 0) overlay.setLabel(zone.name)
                    overlay.setTextProperties(text)
                    overlay.setDisplayOrder(100 + zi)
                    jm.show(overlay)
                }
            }
        }.onFailure { CobblemonSanctuary.LOGGER.warn("Couldn't draw the sanctuary on JourneyMap: {}", it.toString()) }
    }
}
