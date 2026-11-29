package com.rickygamer28.sanctuary.mixin;

import com.rickygamer28.sanctuary.world.StructureGuard;
import net.minecraft.core.RegistryAccess;
import net.minecraft.world.level.StructureManager;
import net.minecraft.world.level.WorldGenLevel;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.chunk.ChunkGenerator;
import net.minecraft.world.level.chunk.ChunkGeneratorStructureState;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplateManager;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Nothing from other mods is generated in the Sanctuary dimension: no structures (villages, towers, ruins from
 * structure mods, whatever way they're added) and no features. The valleys are built by the sanctuary itself.
 */
@Mixin(ChunkGenerator.class)
public abstract class NoStructuresMixin {
    @Inject(method = "createStructures", at = @At("HEAD"), cancellable = true)
    private void sanctuary$noStructures(RegistryAccess registryAccess, ChunkGeneratorStructureState state, StructureManager structureManager,
                                        ChunkAccess chunk, StructureTemplateManager templates, CallbackInfo ci) {
        if (StructureGuard.noStructures((ChunkGenerator) (Object) this)) ci.cancel();
    }

    @Inject(method = "applyBiomeDecoration", at = @At("HEAD"), cancellable = true)
    private void sanctuary$noFeatures(WorldGenLevel level, ChunkAccess chunk, StructureManager structureManager, CallbackInfo ci) {
        if (StructureGuard.noFeatures((ChunkGenerator) (Object) this)) ci.cancel();
    }
}
