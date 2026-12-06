package com.cobblemon.mod.common.pokemon.aspects

import com.cobblemon.mod.common.CobblemonCosmeticItems
import com.cobblemon.mod.common.api.mark.Mark
import com.cobblemon.mod.common.api.pokemon.PokemonProperties
import com.cobblemon.mod.common.api.pokemon.aspect.AspectProvider
import com.cobblemon.mod.common.api.pokemon.aspect.SingleConditionalAspectProvider
import com.cobblemon.mod.common.api.pokemon.stats.Stats
import com.cobblemon.mod.common.pokemon.Characteristic
import com.cobblemon.mod.common.pokemon.Gender
import com.cobblemon.mod.common.pokemon.Nature
import com.cobblemon.mod.common.pokemon.Pokemon
import com.cobblemon.mod.common.pokemon.cosmetic.CosmeticItemDefinition
import com.cobblemon.mod.common.util.DistributionUtilsKt
import net.minecraft.core.RegistryAccess
import net.minecraft.core.RegistryAccess.Frozen
import net.minecraft.server.MinecraftServer
import net.minecraft.world.item.ItemStack

public final val SHINY_ASPECT: SingleConditionalAspectProvider = (new SingleConditionalAspectProvider() {
   private final java.lang.String aspect;

   {
      this.aspect = "shiny";
   }

   public java.lang.String getAspect() {
      return this.aspect;
   }

   public boolean meetsCondition(Pokemon pokemon) {
      return pokemon.getShiny();
   }

   public boolean meetsCondition(PokemonProperties pokemonProperties) {
      return pokemonProperties.getShiny() == true;
   }
}) as SingleConditionalAspectProvider
public final val GENDER_ASPECT: AspectProvider = (new AspectProvider() {
   public final java.util.Set<java.lang.String> getAspectsForGender(Gender gender) {
      var var10000: java.lang.String;
      switch (gender) {
         case MALE:
            var10000 = "male";
            break;
         case FEMALE:
            var10000 = "female";
            break;
         case GENDERLESS:
            var10000 = "genderless";
            break;
         default:
            throw new NoWhenBranchMatchedException();
      }

      return SetsKt.setOf(var10000);
   }

   public java.util.Set<java.lang.String> provide(Pokemon pokemon) {
      return this.getAspectsForGender(pokemon.getGender());
   }

   public java.util.Set<java.lang.String> provide(PokemonProperties properties) {
      var var10000: Gender = properties.getGender();
      if (var10000 != null) {
         var var4: java.util.Set = this.getAspectsForGender(var10000);
         if (var4 != null) {
            return var4;
         }
      }

      return SetsKt.emptySet();
   }
}) as AspectProvider
public final val COSMETIC_SLOT_ASPECT: AspectProvider = (new AspectProvider() {
   public java.util.Set<java.lang.String> provide(Pokemon pokemon) {
      var var10000: MinecraftServer = DistributionUtilsKt.server();
      if (var10000 == null) {
         return SetsKt.emptySet();
      } else if (pokemon.getCosmeticItem().isEmpty()) {
         return SetsKt.emptySet();
      } else {
         var var4: Frozen = var10000.registryAccess();
         var var5: RegistryAccess = var4 as RegistryAccess;
         var var10002: ItemStack = pokemon.getCosmeticItem();
         var cosmeticItem: CosmeticItemDefinition = CobblemonCosmeticItems.findValidCosmeticForPokemonAndItem(var5, pokemon, var10002);
         if (cosmeticItem != null) {
            var var6: java.util.List = cosmeticItem.getAspects();
            if (var6 != null) {
               var var7: java.util.Set = CollectionsKt.toSet(var6);
               if (var7 != null) {
                  return var7;
               }
            }
         }

         return SetsKt.emptySet();
      }
   }

   public java.util.Set<java.lang.String> provide(PokemonProperties properties) {
      return SetsKt.emptySet();
   }
}) as AspectProvider
public final val MARK_ASPECT: AspectProvider = (new AspectProvider() {
   public java.util.Set<java.lang.String> provide(Pokemon pokemon) {
      var var10000: Mark = pokemon.getActiveMark();
      if (var10000 != null) {
         var var2: java.util.List = var10000.getAspects();
         if (var2 != null) {
            var var3: java.util.Set = CollectionsKt.toSet(var2);
            if (var3 != null) {
               return var3;
            }
         }
      }

      return SetsKt.emptySet();
   }

   public java.util.Set<java.lang.String> provide(PokemonProperties properties) {
      return SetsKt.emptySet();
   }
}) as AspectProvider
public final val ALPHA_ASPECT: AspectProvider = (new AspectProvider() {
   private final java.lang.String ASPECT;

   {
      this.ASPECT = "alpha";
   }

   public final java.lang.String getASPECT() {
      return this.ASPECT;
   }

   public java.util.Set<java.lang.String> provide(Pokemon pokemon) {
      return if (pokemon.isAlpha()) SetsKt.setOf(this.ASPECT) else SetsKt.emptySet();
   }

   public java.util.Set<java.lang.String> provide(PokemonProperties properties) {
      return if (properties.isAlpha() == true) SetsKt.setOf(this.ASPECT) else SetsKt.emptySet();
   }
}) as AspectProvider
public final val CHARACTERISTIC_RAINBOW_ASPECT: AspectProvider =
   (
      new AspectProvider() {
         public final java.lang.String calculateColourAspect(Nature nature, Characteristic characteristic) {
            var var3: Pair = TuplesKt.to(nature.getIncreasedStat(), characteristic.getRelevantStat());
            return if (var3 == TuplesKt.to(Stats.ATTACK, Stats.ATTACK)
                  || var3 == TuplesKt.to(Stats.ATTACK, Stats.HP)
                  || var3 == TuplesKt.to(null, Stats.ATTACK)
                  || var3 == TuplesKt.to(Stats.SPEED, Stats.DEFENCE)
                  || var3 == TuplesKt.to(Stats.DEFENCE, Stats.SPEED))
               "rainbow-red"
               else
               (
                  if (var3 == TuplesKt.to(Stats.ATTACK, Stats.DEFENCE) || var3 == TuplesKt.to(Stats.DEFENCE, Stats.ATTACK))
                     "rainbow-orange"
                     else
                     (
                        if (var3 == TuplesKt.to(Stats.DEFENCE, Stats.DEFENCE)
                              || var3 == TuplesKt.to(Stats.DEFENCE, Stats.HP)
                              || var3 == TuplesKt.to(null, Stats.DEFENCE)
                              || var3 == TuplesKt.to(Stats.ATTACK, Stats.SPECIAL_DEFENCE)
                              || var3 == TuplesKt.to(Stats.SPECIAL_DEFENCE, Stats.ATTACK))
                           "rainbow-yellow"
                           else
                           (
                              if (var3 == TuplesKt.to(Stats.DEFENCE, Stats.SPECIAL_DEFENCE) || var3 == TuplesKt.to(Stats.SPECIAL_DEFENCE, Stats.DEFENCE))
                                 "rainbow-lime"
                                 else
                                 (
                                    if (var3 == TuplesKt.to(Stats.SPECIAL_DEFENCE, Stats.SPECIAL_DEFENCE)
                                          || var3 == TuplesKt.to(Stats.SPECIAL_DEFENCE, Stats.HP)
                                          || var3 == TuplesKt.to(null, Stats.SPECIAL_DEFENCE)
                                          || var3 == TuplesKt.to(Stats.DEFENCE, Stats.SPECIAL_ATTACK)
                                          || var3 == TuplesKt.to(Stats.SPECIAL_ATTACK, Stats.DEFENCE))
                                       "rainbow-green"
                                       else
                                       (
                                          if (var3 == TuplesKt.to(Stats.SPECIAL_DEFENCE, Stats.SPECIAL_ATTACK)
                                                || var3 == TuplesKt.to(Stats.SPECIAL_ATTACK, Stats.SPECIAL_DEFENCE))
                                             "rainbow-cyan"
                                             else
                                             (
                                                if (var3 == TuplesKt.to(Stats.SPECIAL_ATTACK, Stats.SPECIAL_ATTACK)
                                                      || var3 == TuplesKt.to(Stats.SPECIAL_ATTACK, Stats.HP)
                                                      || var3 == TuplesKt.to(null, Stats.SPECIAL_ATTACK)
                                                      || var3 == TuplesKt.to(Stats.SPECIAL_DEFENCE, Stats.SPEED)
                                                      || var3 == TuplesKt.to(Stats.SPEED, Stats.SPECIAL_DEFENCE))
                                                   "rainbow-blue"
                                                   else
                                                   (
                                                      if (var3 == TuplesKt.to(Stats.SPECIAL_ATTACK, Stats.SPEED)
                                                            || var3 == TuplesKt.to(Stats.SPEED, Stats.SPECIAL_ATTACK))
                                                         "rainbow-purple"
                                                         else
                                                         (
                                                            if (!(var3 == TuplesKt.to(Stats.SPEED, Stats.SPEED))
                                                                  && !(var3 == TuplesKt.to(Stats.SPEED, Stats.HP))
                                                                  && !(var3 == TuplesKt.to(null, Stats.SPEED))
                                                                  && !(var3 == TuplesKt.to(Stats.SPECIAL_ATTACK, Stats.ATTACK))
                                                                  && !(var3 == TuplesKt.to(Stats.ATTACK, Stats.SPECIAL_ATTACK)))
                                                               (
                                                                  if (!(var3 == TuplesKt.to(Stats.SPEED, Stats.ATTACK))
                                                                        && !(var3 == TuplesKt.to(Stats.ATTACK, Stats.SPEED)))
                                                                     (if (var3 == TuplesKt.to(null, Stats.HP)) "rainbow-light-blue" else null)
                                                                     else
                                                                     "rainbow-pink"
                                                               )
                                                               else
                                                               "rainbow-magenta"
                                                         )
                                                   )
                                             )
                                       )
                                 )
                           )
                     )
               );
         }

         public java.util.Set<java.lang.String> provide(Pokemon pokemon) {
            if (!pokemon.getForm().getBehaviour().getCharacteristicRainbow()) {
               return SetsKt.emptySet();
            } else {
               var var10000: java.lang.String = this.calculateColourAspect(pokemon.getNature(), pokemon.getCharacteristic());
               return if (var10000 == null) SetsKt.emptySet() else SetsKt.setOf(var10000);
            }
         }

         public java.util.Set<java.lang.String> provide(PokemonProperties properties) {
            return SetsKt.emptySet();
         }
      }
   ) as AspectProvider
   
