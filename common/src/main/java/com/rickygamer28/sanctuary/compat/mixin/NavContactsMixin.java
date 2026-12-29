package com.rickygamer28.sanctuary.compat.mixin;

import com.rickygamer28.sanctuary.client.NavContacts;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Cobblenav's Contacts screen is empty: the owners of the sanctuaries you've visited are listed there, to visit again.
 * (Only applied when Cobblenav is installed.)
 */
@Pseudo
@Mixin(targets = "com.metacontent.cobblenav.client.gui.pokenav.ContactsScreen", remap = false)
public abstract class NavContactsMixin {
    @Inject(method = "initScreen", at = @At("TAIL"), remap = false, require = 0)
    private void sanctuary$contacts(CallbackInfo ci) {
        NavContacts.INSTANCE.attach(this);
    }
}
