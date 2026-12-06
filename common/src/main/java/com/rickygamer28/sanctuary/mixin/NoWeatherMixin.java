package com.rickygamer28.sanctuary.mixin;

import com.rickygamer28.sanctuary.SanctuaryDimension;
import net.minecraft.server.level.ServerLevel;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * It never rains in the sanctuary. Its weather is the overworld's, so when the overworld's rain started the sanctuary
 * eased its own rain in too, telling its players every tick for several seconds, and their skies flickered as the
 * client kept it off. The sanctuary's own weather simply stays clear instead: nothing to tell them.
 */
@Mixin(ServerLevel.class)
public abstract class NoWeatherMixin {
    @Inject(method = "advanceWeatherCycle", at = @At("HEAD"), cancellable = true)
    private void sanctuary$noWeather(CallbackInfo ci) {
        ServerLevel self = (ServerLevel) (Object) this;
        if (!SanctuaryDimension.INSTANCE.isSanctuary(self)) return;
        if (self.getRainLevel(1.0F) != 0.0F) self.setRainLevel(0.0F);
        if (self.getThunderLevel(1.0F) != 0.0F) self.setThunderLevel(0.0F);
        ci.cancel();
    }
}
