package com.cobblemon.mod.common.net.serverhandling.riding

import com.cobblemon.mod.common.api.net.ServerNetworkPacketHandler
import com.cobblemon.mod.common.api.riding.RidingStyle
import com.cobblemon.mod.common.api.riding.behaviour.ActiveRidingContext
import com.cobblemon.mod.common.api.riding.behaviour.RidingBehaviour
import com.cobblemon.mod.common.api.riding.behaviour.RidingBehaviourSettings
import com.cobblemon.mod.common.api.riding.behaviour.RidingBehaviourState
import com.cobblemon.mod.common.api.riding.behaviour.RidingController
import com.cobblemon.mod.common.entity.pokemon.PokemonEntity
import com.cobblemon.mod.common.net.messages.server.riding.DismountPokemonPacket
import kotlin.jvm.internal.SourceDebugExtension
import net.minecraft.server.MinecraftServer
import net.minecraft.server.level.ServerPlayer
import net.minecraft.world.entity.Entity
import net.minecraft.world.entity.player.Player

@SourceDebugExtension(["SMAP\nDismountPokemonPacketHandler.kt\nKotlin\n*S Kotlin\n*F\n+ 1 DismountPokemonPacketHandler.kt\ncom/cobblemon/mod/common/net/serverhandling/riding/DismountPokemonPacketHandler\n+ 2 _Collections.kt\nkotlin/collections/CollectionsKt___CollectionsKt\n*L\n1#1,47:1\n1869#2,2:48\n*S KotlinDebug\n*F\n+ 1 DismountPokemonPacketHandler.kt\ncom/cobblemon/mod/common/net/serverhandling/riding/DismountPokemonPacketHandler\n*L\n33#1:48,2\n*E\n"])
object DismountPokemonPacketHandler private constructor() : ServerNetworkPacketHandler<DismountPokemonPacket> {
   @JvmStatic
   public DismountPokemonPacketHandler INSTANCE = new DismountPokemonPacketHandler();


   public open fun handle(packet: DismountPokemonPacket, server: MinecraftServer, player: ServerPlayer) {
      if (player.isPassenger() && player.getVehicle() is PokemonEntity) {
         var var10000: Entity = player.getVehicle();
         var pokemon: PokemonEntity = var10000 as PokemonEntity;
         if (this.canPlayerStopRidingPokemon(var10000 as PokemonEntity, player)) {
            label41: {
               var var12: RidingController = pokemon.getRidingController();
               if (var12 != null) {
                  var var13: ActiveRidingContext = var12.getContext();
                  if (var13 != null) {
                     var14 = var13.getStyle();
                     break label41;
                  }
               }

               var14 = null;
            }

            var isRidingInAir: Boolean = var14 === RidingStyle.AIR;
            if (pokemon.getControllingPassenger() == player) {
               var `$this$forEach$iv`: java.lang.Iterable;
               for (Object element$iv : $this$forEach$iv) {
                  (`element$iv` as Entity).stopRiding();
               }
            } else {
               player.stopRiding();
            }

            if (isRidingInAir) {
               pokemon.setFlying(true);
            }
         }
      }
   }

   private fun canPlayerStopRidingPokemon(pokemon: PokemonEntity, player: ServerPlayer): Boolean {
      return pokemon.ifRidingAvailableSupply(false, DismountPokemonPacketHandler::canPlayerStopRidingPokemon$lambda$0);
   }

   @JvmStatic
   fun `canPlayerStopRidingPokemon$lambda$0`(
      `$pokemon`: PokemonEntity, `$player`: ServerPlayer, behaviour: RidingBehaviour, settings: RidingBehaviourSettings, state: RidingBehaviourState
   ): Boolean {
      return behaviour.canStopRiding(settings, state, `$pokemon`, `$player` as Player);
   }
}
