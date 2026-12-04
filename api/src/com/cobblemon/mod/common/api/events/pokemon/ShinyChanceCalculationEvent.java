package com.cobblemon.mod.common.api.events.pokemon

import com.cobblemon.mod.common.pokemon.Pokemon
import java.util.ArrayList
import kotlin.jvm.functions.Function3
import net.minecraft.server.level.ServerPlayer

class ShinyChanceCalculationEvent(baseChance: Float, pokemon: Pokemon) {
   public final val baseChance: Float
   public final val pokemon: Pokemon
   public final val chance: Float
   public final var isShiny: Boolean
   private final val modifiers: MutableList<Float>
   private final val modificationFunctions: MutableList<(Float, ServerPlayer?, Pokemon) -> Float>

   init {
      this.baseChance = baseChance;
      this.pokemon = pokemon;
      this.chance = this.baseChance;
      this.modifiers = new ArrayList<>();
      this.modificationFunctions = new ArrayList<>();
   }

   public fun addModifier(modifier: Float) {
      this.modifiers.add(modifier);
   }

   public fun addModificationFunction(function: (Float, ServerPlayer?, Pokemon) -> Float) {
      this.modificationFunctions.add(function);
   }

   public fun calculate(player: ServerPlayer?): Float {
      var result: Float = this.baseChance;
      var var3: java.util.Iterator = this.modifiers.iterator();

      while (var3.hasNext()) {
         result += (var3.next() as java.lang.Number).floatValue();
      }

      for (Function3 function : this.modificationFunctions) {
         result = (var6.invoke(result, player, this.pokemon) as java.lang.Number).floatValue();
      }

      return result;
   }

   public fun isShiny(player: ServerPlayer?): Boolean {
      return this.calculate(player) >= this.chance || this.isShiny;
   }
}
