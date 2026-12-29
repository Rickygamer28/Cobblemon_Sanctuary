package com.rickygamer28.sanctuary.compat.mixin;

import com.rickygamer28.sanctuary.compat.NavBridge;
import java.util.Map;
import kotlin.Pair;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Cobblenav works out what can be found around a player here: in a sanctuary (which has no wild spawns), the residents
 * and visitors of the habitat they're in. (Only applied when Cobblenav is installed.)
 */
@Pseudo
@Mixin(targets = "com.metacontent.cobblenav.spawndata.SpawnDataHelper", remap = false)
public abstract class NavSpawnsMixin {
    @Inject(method = "checkPlayerSpawns", at = @At("RETURN"), cancellable = true, remap = false, require = 0)
    private void sanctuary$residents(ServerPlayer player, String bucket, CallbackInfoReturnable<Pair<?, ?>> cir) {
        Pair<?, ?> now = cir.getReturnValue();
        if (now != null) cir.setReturnValue(NavBridge.INSTANCE.spawns(player, bucket, now));
    }

    @Inject(method = "nearbySpecies", at = @At("RETURN"), cancellable = true, remap = false, require = 0)
    private void sanctuary$nearby(ServerPlayer player, CallbackInfoReturnable<Map<ResourceLocation, java.util.Set<String>>> cir) {
        Map<ResourceLocation, java.util.Set<String>> now = cir.getReturnValue();
        if (now != null) cir.setReturnValue(NavBridge.INSTANCE.nearby(player, now));
    }
}
