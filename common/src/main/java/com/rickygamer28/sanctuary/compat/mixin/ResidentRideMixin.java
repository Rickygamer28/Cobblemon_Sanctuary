package com.rickygamer28.sanctuary.compat.mixin;

import com.cobblemon.mod.common.entity.pokemon.PokemonEntity;
import com.rickygamer28.sanctuary.life.Riding;
import com.rickygamer28.sanctuary.life.SanctuaryTethering;
import net.minecraft.server.level.ServerPlayer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * The interaction wheel's Ride option on a sanctuary resident. Cobblemon won't let anyone ride a tethered Pokémon
 * (a pastured one), and residents are tethered to the valley; the sanctuary has its own rules for riding them.
 */
@Mixin(value = PokemonEntity.class, remap = false)
public abstract class ResidentRideMixin {
    @Inject(method = "tryRidingPokemon", at = @At("HEAD"), cancellable = true, remap = false, require = 0)
    private void sanctuary$rideResident(ServerPlayer player, CallbackInfoReturnable<Boolean> cir) {
        PokemonEntity self = (PokemonEntity) (Object) this;
        if (self.getTethering() instanceof SanctuaryTethering) cir.setReturnValue(Riding.fromWheel(player, self));
    }
}
