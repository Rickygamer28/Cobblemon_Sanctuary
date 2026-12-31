package com.rickygamer28.sanctuary.mixin;

import com.rickygamer28.sanctuary.world.QuietBuild;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * While the sanctuary's builder is at work, the blocks it changes aren't sent to players one by one: QuietBuild
 * sends each chunk it touched whole instead (see there). Nothing else is held back.
 */
@Mixin(ServerLevel.class)
public abstract class QuietBuildMixin {
    @Inject(method = "sendBlockUpdated", at = @At("HEAD"), cancellable = true)
    private void sanctuary$quietBuild(BlockPos pos, BlockState oldState, BlockState newState, int flags, CallbackInfo ci) {
        if (QuietBuild.current == null) return;
        if (QuietBuild.swallow((ServerLevel) (Object) this, pos)) ci.cancel();
    }
}
