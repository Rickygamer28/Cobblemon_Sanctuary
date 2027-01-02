package com.rickygamer28.sanctuary.neoforge

import com.rickygamer28.sanctuary.client.Atmosphere
import com.rickygamer28.sanctuary.client.BasketScreen
import com.rickygamer28.sanctuary.client.NoRain
import com.rickygamer28.sanctuary.client.PhotoMode
import com.rickygamer28.sanctuary.registry.ModContent
import com.rickygamer28.sanctuary.ui.BasketMenu
import net.minecraft.network.chat.Component
import net.minecraft.world.entity.player.Inventory
import net.neoforged.bus.api.IEventBus
import net.neoforged.neoforge.client.event.ClientTickEvent
import net.neoforged.neoforge.client.event.RegisterMenuScreensEvent
import net.neoforged.neoforge.client.event.RenderFrameEvent
import net.neoforged.neoforge.common.NeoForge

/** The client side on NeoForge (only loaded on a client). */
object NeoForgeClient {
    fun init(modBus: IEventBus) {
        modBus.addListener(RegisterMenuScreensEvent::class.java) { e ->
            e.register(ModContent.BASKET_MENU.get()) { menu: BasketMenu, inv: Inventory, title: Component -> BasketScreen(menu, inv, title) }
        }
        // the Sanctuary Charm on the player (Accessories / Curios), once the items exist
        // the writing on the valley's own signs
        modBus.addListener(net.neoforged.neoforge.client.event.EntityRenderersEvent.RegisterRenderers::class.java) { e ->
            e.registerBlockEntityRenderer(com.rickygamer28.sanctuary.registry.Decor.TEXT_ENTITY.get()) { com.rickygamer28.sanctuary.client.ValleyTextRenderer(it) }
        }
        modBus.addListener(net.neoforged.fml.event.lifecycle.FMLClientSetupEvent::class.java) { e ->
            e.enqueueWork { com.rickygamer28.sanctuary.client.CharmRender.register(); com.rickygamer28.sanctuary.client.PhoneApps.register() }
        }
        NeoForge.EVENT_BUS.addListener(ClientTickEvent.Post::class.java) { NoRain.tick(); Atmosphere.tick(); com.rickygamer28.sanctuary.client.CharmRender.tick(); com.rickygamer28.sanctuary.client.SkyFx.tick() }
        // the events' look (auroras, meteors, eruptions), over the world after it's drawn
        NeoForge.EVENT_BUS.addListener(net.neoforged.neoforge.client.event.RenderLevelStageEvent::class.java) { e ->
            if (e.stage == net.neoforged.neoforge.client.event.RenderLevelStageEvent.Stage.AFTER_WEATHER)
                com.rickygamer28.sanctuary.client.SkyFx.render(e.camera, e.partialTick.getGameTimeDeltaPartialTick(false))
        }
        NeoForge.EVENT_BUS.addListener(RenderFrameEvent.Post::class.java) { PhotoMode.frame() }
    }
}
