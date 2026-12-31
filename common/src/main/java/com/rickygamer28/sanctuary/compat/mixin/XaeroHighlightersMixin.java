package com.rickygamer28.sanctuary.compat.mixin;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Xaero's World Map: the sanctuary's habitats join its map highlights (as claimed chunks do), just before its list of
 * highlighters is closed. (Only applied when Xaero's World Map is installed.)
 */
@Pseudo
@Mixin(targets = "xaero.map.highlight.HighlighterRegistry", remap = false)
public abstract class XaeroHighlightersMixin {
    @Inject(method = "end", at = @At("HEAD"), remap = false, require = 0)
    private void sanctuary$habitats(CallbackInfo ci) {
        try {
            ((xaero.map.highlight.HighlighterRegistry) (Object) this).register(new com.rickygamer28.sanctuary.compat.xaero.SanctuaryXaeroHighlighter());
        } catch (Throwable t) {
            com.rickygamer28.sanctuary.CobblemonSanctuary.INSTANCE.getLOGGER().warn("Couldn't show the sanctuary on Xaero's World Map: {}", t.toString());
        }
    }
}
