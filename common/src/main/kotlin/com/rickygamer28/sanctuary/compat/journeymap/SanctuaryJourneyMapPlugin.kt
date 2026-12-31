package com.rickygamer28.sanctuary.compat.journeymap

import com.rickygamer28.sanctuary.CobblemonSanctuary
import com.rickygamer28.sanctuary.SanctuaryDimension
import com.rickygamer28.sanctuary.client.ClientRegions
import journeymap.api.v2.client.IClientAPI
import journeymap.api.v2.client.IClientPlugin
import journeymap.api.v2.client.display.MarkerOverlay
import journeymap.api.v2.client.display.PolygonOverlay
import journeymap.api.v2.client.model.MapImage
import journeymap.api.v2.client.model.ShapeProperties
import journeymap.api.v2.client.model.TextProperties
import journeymap.api.v2.client.util.PolygonHelper
import journeymap.api.v2.common.JourneyMapPlugin
import net.minecraft.client.Minecraft
import net.minecraft.core.BlockPos
import net.minecraft.resources.ResourceLocation
import java.awt.Rectangle
import java.awt.geom.Area

/**
 * JourneyMap: the sanctuary's habitats on its maps, each with a border and a faint wash of its colour, and its name,
 * and a marker on each of its buildings (its icon, its name when you point at it).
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
            // the buildings
            for ((i, m) in ClientRegions.marks.withIndex()) {
                val icon = MapImage(ResourceLocation.fromNamespaceAndPath(CobblemonSanctuary.MOD_ID, "textures/map/${m.icon}.png"), 16, 16)
                    .setDisplayWidth(16.0).setDisplayHeight(16.0).centerAnchors()
                val marker = MarkerOverlay(CobblemonSanctuary.MOD_ID, BlockPos(m.x, m.y, m.z), icon)
                marker.setDimension(SanctuaryDimension.KEY)
                marker.setOverlayGroupName("Sanctuary buildings")
                marker.setTitle(m.name)
                // (its name under it, where JourneyMap can put a label below the icon)
                val label = TextProperties().setColor(m.color).setOpacity(1f).setBackgroundOpacity(0.45f).setFontShadow(true).setScale(1f)
                val below = runCatching { label.javaClass.getMethod("setOffsetY", Int::class.javaPrimitiveType).invoke(label, 14); true }.getOrDefault(false)
                if (below) { marker.setLabel(m.name); marker.setTextProperties(label) }
                marker.setDisplayOrder(400 + i)
                jm.show(marker)
            }
        }.onFailure { CobblemonSanctuary.LOGGER.warn("Couldn't draw the sanctuary on JourneyMap: {}", it.toString()) }
    }
}
