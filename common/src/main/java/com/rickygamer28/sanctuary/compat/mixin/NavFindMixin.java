package com.rickygamer28.sanctuary.compat.mixin;

import com.rickygamer28.sanctuary.compat.NavBridge;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Coerce;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Cobblenav's arrow looks for the Pokémon to track here, wild ones only: in a sanctuary, residents and visitors too.
 * (Only applied when Cobblenav is installed.)
 */
@Pseudo
@Mixin(targets = "com.metacontent.cobblenav.networking.handler.server.FindPokemonHandler", remap = false)
public abstract class NavFindMixin {
    @Inject(method = "handle", at = @At("HEAD"), cancellable = true, remap = false, require = 0)
    private void sanctuary$find(@Coerce Object packet, MinecraftServer server, ServerPlayer player, CallbackInfo ci) {
        // (this runs off the server thread: the looking is done on it)
        if (!NavBridge.INSTANCE.inSanctuary(player)) return;
        ci.cancel();
        server.execute(() -> NavBridge.INSTANCE.find(player, packet));
    }
}
