package com.cobblemon.mod.common.net.serverhandling.pokemon.interact

import com.cobblemon.mod.common.api.net.ServerNetworkPacketHandler
import com.cobblemon.mod.common.entity.pokemon.PokemonEntity
import com.cobblemon.mod.common.net.messages.server.pokemon.interact.InteractPokemonPacket
import com.cobblemon.mod.common.pokemon.Pokemon
import com.cobblemon.mod.common.util.PlayerExtensionsKt
import kotlin.jvm.internal.SourceDebugExtension
import net.minecraft.server.MinecraftServer
import net.minecraft.server.level.ServerPlayer
import net.minecraft.world.entity.Entity
import net.minecraft.world.entity.player.Player
import net.minecraft.world.item.ItemStack

@SourceDebugExtension(["SMAP\nInteractPokemonHandler.kt\nKotlin\n*S Kotlin\n*F\n+ 1 InteractPokemonHandler.kt\ncom/cobblemon/mod/common/net/serverhandling/pokemon/interact/InteractPokemonHandler\n+ 2 _Collections.kt\nkotlin/collections/CollectionsKt___CollectionsKt\n*L\n1#1,40:1\n2746#2,3:41\n*S KotlinDebug\n*F\n+ 1 InteractPokemonHandler.kt\ncom/cobblemon/mod/common/net/serverhandling/pokemon/interact/InteractPokemonHandler\n*L\n25#1:41,3\n*E\n"])
object InteractPokemonHandler private constructor() : ServerNetworkPacketHandler<InteractPokemonPacket> {
   @JvmStatic
   public InteractPokemonHandler INSTANCE = new InteractPokemonHandler();


   public open fun handle(packet: InteractPokemonPacket, server: MinecraftServer, player: ServerPlayer) {
      var pokemonEntity: Entity = player.serverLevel().getEntity(packet.getPokemonID());
      if (pokemonEntity is PokemonEntity && !(pokemonEntity as PokemonEntity).isBattleClone()) {
         switch (InteractPokemonHandler.WhenMappings.$EnumSwitchMapping$0[packet.getInteractType().ordinal()]) {
            case 1:
               if (!(pokemonEntity as PokemonEntity).canSitOnShoulder()) {
                  return;
               }

               var `$this$none$iv`: java.lang.Iterable = PlayerExtensionsKt.party(player) as java.lang.Iterable;
               var var12: Boolean;
               if (`$this$none$iv` is java.util.Collection && (`$this$none$iv` as java.util.Collection).isEmpty()) {
                  var12 = true;
               } else {
                  var var7: java.util.Iterator = `$this$none$iv`.iterator();

                  while (true) {
                     if (var7.hasNext()) {
                        if (!(var7.next() as Pokemon == (pokemonEntity as PokemonEntity).getPokemon())) {
                           continue;
                        }

                        var12 = false;
                        break;
                     }

                     var12 = true;
                     break;
                  }
               }

               if (var12) {
                  return;
               }

               (pokemonEntity as PokemonEntity).tryMountingShoulder(player);
               break;
            case 2:
               player.setShiftKeyDown(false);
               (pokemonEntity as PokemonEntity).tryRidingPokemon(player);
               break;
            case 3:
               var var11: PokemonEntity = pokemonEntity as PokemonEntity;
               var var13: Player = player as Player;
               var var14: ItemStack = player.getMainHandItem();
               var11.offerHeldItem(var13, var14);
               break;
            case 4:
               var var10000: PokemonEntity = pokemonEntity as PokemonEntity;
               var var10001: Player = player as Player;
               var var10002: ItemStack = player.getMainHandItem();
               var10000.offerCosmeticItem(var10001, var10002);
               break;
            default:
               throw new NoWhenBranchMatchedException();
         }
      }
   }
}
