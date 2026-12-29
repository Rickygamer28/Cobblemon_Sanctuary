package com.rickygamer28.sanctuary.compat.mixin;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** The PokéNav's Contacts button works (it lists the sanctuary owners you've visited). (Only with Cobblenav.) */
@Pseudo
@Mixin(targets = "com.metacontent.cobblenav.os.PokenavOS", remap = false)
public abstract class NavOsMixin {
    @Inject(method = "getCanUseContacts", at = @At("HEAD"), cancellable = true, remap = false, require = 0)
    private void sanctuary$contacts(CallbackInfoReturnable<Boolean> cir) {
        cir.setReturnValue(true);
    }
}
