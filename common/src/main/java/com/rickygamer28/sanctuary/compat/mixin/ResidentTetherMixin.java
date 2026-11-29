package com.rickygamer28.sanctuary.compat.mixin;

import com.cobblemon.mod.common.block.entity.PokemonPastureBlockEntity;
import com.cobblemon.mod.common.entity.pokemon.PokemonEntity;
import com.rickygamer28.sanctuary.life.SanctuaryTethering;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Pasture mods (TP-Pastures) ask a Pokémon for its link every tick and pull it back when it's far from its pasture.
 * A resident's home is the whole valley, so its link's "pasture" is wherever it stands (Cobblemon's own code reads
 * the field, not this getter, and keeps using the valley-wide roaming box).
 */
@Mixin(value = PokemonEntity.class, remap = false)
public abstract class ResidentTetherMixin {
    @Inject(method = "getTethering", at = @At("RETURN"), cancellable = true, remap = false, require = 0)
    private void sanctuary$followResident(CallbackInfoReturnable<PokemonPastureBlockEntity.Tethering> cir) {
        if (cir.getReturnValue() instanceof SanctuaryTethering t) {
            SanctuaryTethering moved = SanctuaryTethering.follow((PokemonEntity) (Object) this, t);
            if (moved != t) cir.setReturnValue(moved);
        }
    }
}
