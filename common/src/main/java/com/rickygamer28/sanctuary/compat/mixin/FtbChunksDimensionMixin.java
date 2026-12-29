package com.rickygamer28.sanctuary.compat.mixin;

import com.rickygamer28.sanctuary.SanctuaryDimension;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.level.Level;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * FTB Chunks asks here whether chunks of a dimension can be claimed: never in the sanctuaries' dimension (each valley
 * is its owner's already, and kept by the sanctuary). (Only applied when FTB Chunks is installed.)
 */
@Pseudo
@Mixin(targets = "dev.ftb.mods.ftbchunks.util.DimensionFilter", remap = false)
public abstract class FtbChunksDimensionMixin {
    @Inject(method = "isDimensionOK", at = @At("HEAD"), cancellable = true, remap = false, require = 0)
    private static void sanctuary$noClaims(ResourceKey<Level> key, CallbackInfoReturnable<Boolean> cir) {
        if (SanctuaryDimension.INSTANCE.getKEY().equals(key)) cir.setReturnValue(false);
    }
}
