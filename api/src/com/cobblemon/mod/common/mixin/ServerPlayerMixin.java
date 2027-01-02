package com.cobblemon.mod.common.mixin;

import com.cobblemon.mod.common.Cobblemon;
import com.cobblemon.mod.common.OrientationControllable;
import com.cobblemon.mod.common.PlayerSpawnerAccessor;
import com.cobblemon.mod.common.api.riding.RidingStyle;
import com.cobblemon.mod.common.api.riding.behaviour.ActiveRidingContext;
import com.cobblemon.mod.common.api.riding.behaviour.RidingController;
import com.cobblemon.mod.common.api.spawning.spawner.PlayerSpawner;
import com.cobblemon.mod.common.api.spawning.spawner.PlayerSpawnerFactory;
import com.cobblemon.mod.common.api.stats.CobblemonStats;
import com.cobblemon.mod.common.api.stats.CobblemonStats.CobblemonStat;
import com.cobblemon.mod.common.duck.ServerLevelDuck;
import com.cobblemon.mod.common.entity.pokemon.PokemonEntity;
import com.cobblemon.mod.common.world.gamerules.CobblemonGameRules;
import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin({ServerPlayer.class})
public abstract class ServerPlayerMixin implements PlayerSpawnerAccessor {
   @Shadow
   @Final
   public MinecraftServer server;
   @Unique
   public PlayerSpawner cobblemon$spawner;

   @Shadow
   public abstract ServerLevel serverLevel();

   public PlayerSpawner getPlayerSpawner() {
      ServerPlayer player = (ServerPlayer)this;
      if (this.cobblemon$spawner == null) {
         this.cobblemon$spawner = PlayerSpawnerFactory.INSTANCE.create(player);
      }

      return this.cobblemon$spawner;
   }

   public void setPlayerSpawner(PlayerSpawner spawner) {
      this.cobblemon$spawner = spawner;
   }

   @Inject(
      method = {"tick()V"},
      at = {@At("TAIL")}
   )
   private void cobblemon$tickSpawner(CallbackInfo ci) {
      if (this.cobblemon$canSpawn()) {
         this.getPlayerSpawner().tick();
      }
   }

   @Inject(
      method = {"rideTick()V"},
      at = {@At("HEAD")}
   )
   private void cobblemon$updateOrientationControllerRideTick(CallbackInfo ci) {
      ServerPlayer player = (ServerPlayer)this;
      Entity vehicle = player.getVehicle();
      if (vehicle instanceof OrientationControllable controllableVehicle) {
         boolean shouldUseCustomOrientation = this.cobblemon$shouldUseCustomOrientation(vehicle);
         controllableVehicle.getOrientationController().setActive(shouldUseCustomOrientation);
      }
   }

   @Unique
   private boolean cobblemon$shouldUseCustomOrientation(Entity entity) {
      if (entity == null) {
         return false;
      } else {
         return entity instanceof PokemonEntity pokemonEntity
            ? pokemonEntity.ifRidingAvailableSupply(false, (behaviour, settings, state) -> behaviour.shouldRoll(settings, state, pokemonEntity))
            : false;
      }
   }

   @Inject(
      method = {"stopRiding()V"},
      at = {@At("HEAD")}
   )
   public void cobblemon$resetOrientationOnDismount(CallbackInfo ci) {
      ServerPlayer player = (ServerPlayer)this;
      if (player.getVehicle() instanceof OrientationControllable controllableVehicle) {
         controllableVehicle.getOrientationController().setActive(false);
      }
   }

   @ModifyExpressionValue(
      method = {"addAdditionalSaveData(Lnet/minecraft/nbt/CompoundTag;)V"},
      at = {@At(
         value = "INVOKE",
         target = "Lnet/minecraft/world/entity/Entity;hasExactlyOnePlayerPassenger()Z"
      )}
   )
   private boolean cobblemon$cancelSavingPokemonMounts(boolean original, @Local(ordinal = 0) Entity entity) {
      return original && !(entity instanceof PokemonEntity);
   }

   @WrapOperation(
      method = {"checkRidingStatistics(DDD)V"},
      at = {@At(
         value = "INVOKE",
         target = "Lnet/minecraft/server/level/ServerPlayer;getVehicle()Lnet/minecraft/world/entity/Entity;"
      )}
   )
   public Entity cobblemon$checkRidingStatistics(ServerPlayer player, Operation<Entity> original, @Local int distance) {
      Entity entity = (Entity)original.call(new Object[]{player});
      if (entity instanceof PokemonEntity pokemonEntity) {
         RidingController ridingController = pokemonEntity.getRidingController();
         if (ridingController == null) {
            return entity;
         } else {
            ActiveRidingContext activeContext = ridingController.getContext();
            if (activeContext == null) {
               return entity;
            } else {
               RidingStyle ridingStyle = activeContext.getStyle();

               CobblemonStat stat = switch (ridingStyle) {
                  case LAND -> CobblemonStats.RIDING_LAND;
                  case AIR -> CobblemonStats.RIDING_AIR;
                  case LIQUID -> CobblemonStats.RIDING_LIQUID;
                  default -> null;
               };
               if (stat != null) {
                  player.awardStat(CobblemonStats.getStat(stat), distance);
               }

               return entity;
            }
         }
      } else {
         return entity;
      }
   }

   @Unique
   private boolean cobblemon$canSpawn() {
      return Cobblemon.config.getEnableSpawning()
         && this.serverLevel().getGameRules().getBoolean(CobblemonGameRules.DO_POKEMON_SPAWNING)
         && !Cobblemon.config.getWorldSpawningBlocklist().contains(((ServerLevelDuck)this.serverLevel()).cobblemon$getLevelResourceLocation());
   }
}
