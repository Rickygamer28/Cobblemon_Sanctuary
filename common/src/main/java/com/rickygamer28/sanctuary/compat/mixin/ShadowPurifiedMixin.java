package com.rickygamer28.sanctuary.compat.mixin;

import com.cobblemon.mod.common.pokemon.Pokemon;
import com.rickygamer28.sanctuary.compat.ShadowedHearts;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Cobblemon: Shadowed Hearts tells its clients here when a Pokémon stops (or starts) being a Shadow Pokémon: one of a
 * sanctuary's that's purified gets its celebration. (Only applied when Shadowed Hearts is installed.)
 */
@Pseudo
@Mixin(targets = "com.jayemceekay.shadowedhearts.network.aura.AuraServerSync", remap = false)
public abstract class ShadowPurifiedMixin {
    @Inject(method = "onShadowStateChanged", at = @At("TAIL"), remap = false, require = 0)
    private static void sanctuary$purified(Pokemon pokemon, boolean shadow, CallbackInfo ci) {
        if (!shadow) ShadowedHearts.INSTANCE.stateChanged(pokemon);
    }
}
