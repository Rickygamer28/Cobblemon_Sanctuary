package com.rickygamer28.sanctuary.mixin;

import com.rickygamer28.sanctuary.SanctuaryDimension;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.RandomSource;
import net.minecraft.util.random.WeightedRandomList;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.NaturalSpawner;
import net.minecraft.world.level.ServerLevelAccessor;
import net.minecraft.world.level.StructureManager;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.biome.MobSpawnSettings;
import net.minecraft.world.level.chunk.ChunkGenerator;
import net.minecraft.world.entity.MobCategory;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * No ordinary mobs spawn in the sanctuary: its biomes have none, but other mods add theirs to every biome (Quark's
 * Stonelings and Toretoises, say), and they'd turn up in the valley's caves and meadows. Cobblemon's own spawning is
 * separate and not touched here (the sanctuary brings its Pokémon out itself).
 */
@Mixin(NaturalSpawner.class)
public abstract class NoMobSpawnsMixin {
    @Inject(method = "mobsAt", at = @At("HEAD"), cancellable = true)
    private static void sanctuary$noMobs(ServerLevel level, StructureManager structures, ChunkGenerator generator, MobCategory category,
                                         BlockPos pos, Holder<Biome> biome, CallbackInfoReturnable<WeightedRandomList<MobSpawnSettings.SpawnerData>> cir) {
        if (SanctuaryDimension.INSTANCE.isSanctuary(level)) cir.setReturnValue(WeightedRandomList.create());
    }

    @Inject(method = "spawnMobsForChunkGeneration", at = @At("HEAD"), cancellable = true)
    private static void sanctuary$noChunkMobs(ServerLevelAccessor level, Holder<Biome> biome, ChunkPos chunk, RandomSource random, CallbackInfo ci) {
        if (SanctuaryDimension.INSTANCE.isSanctuary(level.getLevel())) ci.cancel();
    }
}
