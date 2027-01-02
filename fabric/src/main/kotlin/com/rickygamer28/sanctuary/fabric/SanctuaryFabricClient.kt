package com.rickygamer28.sanctuary.fabric

import com.rickygamer28.sanctuary.client.Atmosphere
import com.rickygamer28.sanctuary.client.BasketScreen
import com.rickygamer28.sanctuary.client.ClientHooks
import com.rickygamer28.sanctuary.client.NoRain
import com.rickygamer28.sanctuary.client.PhotoMode
import com.rickygamer28.sanctuary.net.ViewPayload
import com.rickygamer28.sanctuary.registry.ModContent
import com.rickygamer28.sanctuary.ui.BasketMenu
import net.fabricmc.api.ClientModInitializer
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking
import net.fabricmc.fabric.api.client.rendering.v1.WorldRenderEvents
import net.minecraft.client.gui.screens.MenuScreens
import net.minecraft.network.chat.Component
import net.minecraft.world.entity.player.Inventory

object SanctuaryFabricClient : ClientModInitializer {
    override fun onInitializeClient() {
        // the Sanctuary Charm on the player (Accessories)
        com.rickygamer28.sanctuary.client.CharmRender.register()
        // apps on the Cobblemon Smartphone
        com.rickygamer28.sanctuary.client.PhoneApps.register()
        ClientPlayNetworking.registerGlobalReceiver(ViewPayload.TYPE) { payload, ctx -> ctx.client().execute { ClientHooks.onView(payload.tag) } }
        ClientPlayNetworking.registerGlobalReceiver(com.rickygamer28.sanctuary.net.HomesPayload.TYPE) { payload, ctx ->
            ctx.client().execute { com.rickygamer28.sanctuary.client.ClientHomes.onHomes(payload.tag) }
        }
        ClientPlayNetworking.registerGlobalReceiver(com.rickygamer28.sanctuary.net.FxPayload.TYPE) { payload, ctx ->
            ctx.client().execute { com.rickygamer28.sanctuary.client.SkyFx.onFx(payload.tag) }
        }
        // the decorations with see-through bits (NeoForge reads it from their models)
        for (r in com.rickygamer28.sanctuary.registry.Decor.CUTOUT)
            net.fabricmc.fabric.api.blockrenderlayer.v1.BlockRenderLayerMap.INSTANCE.putBlock(r.get(), net.minecraft.client.renderer.RenderType.cutout())
        for (r in com.rickygamer28.sanctuary.registry.Decor.CUTOUT_MIPPED)
            net.fabricmc.fabric.api.blockrenderlayer.v1.BlockRenderLayerMap.INSTANCE.putBlock(r.get(), net.minecraft.client.renderer.RenderType.cutoutMipped())
        for (r in com.rickygamer28.sanctuary.registry.Decor.TRANSLUCENT)
            net.fabricmc.fabric.api.blockrenderlayer.v1.BlockRenderLayerMap.INSTANCE.putBlock(r.get(), net.minecraft.client.renderer.RenderType.translucent())
        // the writing on the valley's own signs
        net.minecraft.client.renderer.blockentity.BlockEntityRenderers.register(com.rickygamer28.sanctuary.registry.Decor.TEXT_ENTITY.get()) { com.rickygamer28.sanctuary.client.ValleyTextRenderer(it) }
        MenuScreens.register(ModContent.BASKET_MENU.get()) { menu: BasketMenu, inv: Inventory, title: Component -> BasketScreen(menu, inv, title) }
        ClientTickEvents.END_CLIENT_TICK.register { NoRain.tick(); Atmosphere.tick(); com.rickygamer28.sanctuary.client.CharmRender.tick(); com.rickygamer28.sanctuary.client.SkyFx.tick() }
        WorldRenderEvents.LAST.register { PhotoMode.frame() }
        // the events' look (auroras, meteors, eruptions), over the world after it's drawn
        WorldRenderEvents.AFTER_TRANSLUCENT.register { ctx -> com.rickygamer28.sanctuary.client.SkyFx.render(ctx.camera(), ctx.tickCounter().getGameTimeDeltaPartialTick(false)) }
    }
}
