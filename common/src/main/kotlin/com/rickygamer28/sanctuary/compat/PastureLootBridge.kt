package com.rickygamer28.sanctuary.compat

import com.cobblemon.mod.common.pokemon.Pokemon
import com.dremixam.pastureloot.PastureLoot
import com.dremixam.pastureloot.minecraft.cobblemon.CobblemonBridge
import com.dremixam.pastureloot.override.OverridePlan
import com.dremixam.pastureloot.override.Place
import com.rickygamer28.sanctuary.CobblemonSanctuary
import com.rickygamer28.sanctuary.Platform
import com.rickygamer28.sanctuary.SanctuaryConfig
import com.rickygamer28.sanctuary.SanctuaryDimension
import net.minecraft.core.Holder
import net.minecraft.core.registries.BuiltInRegistries
import net.minecraft.resources.ResourceLocation
import net.minecraft.server.level.ServerLevel
import net.minecraft.world.item.Item
import net.minecraft.world.item.ItemStack
import net.minecraft.world.item.Items
import net.minecraft.world.level.biome.Biome

/**
 * Cobblemon Pasture Loot: its rules are the server's say on what Pokémon "drop" while living with you, so the
 * Gathering Basket follows them too. Its item filter (no raw meat, bones… by default) applies to residents' own
 * drops, its override rules can add drops, replace or remove them for a species, and a drop rate of 0 means that
 * Pokémon brings nothing of its own. Residents don't live in pastures, so Pasture Loot itself never sees them.
 */
object PastureLootBridge {
    val present: Boolean by lazy { runCatching { Platform.current.isModLoaded("pastureloot") }.getOrDefault(false) }
    @Volatile private var broken = false

    fun active(): Boolean = present && !broken && SanctuaryConfig.basketPastureLoot.get()

    /**
     * What [pokemon] brings of its own when Pasture Loot is installed: [base] (the drop picked from its Cobblemon drop
     * table, or null) if Pasture Loot's rules keep it, plus any extra drops its override rules give. Null when the
     * rules can't be read (then the basket works as it does without Pasture Loot).
     */
    fun finds(level: ServerLevel, pokemon: Pokemon, biome: Holder<Biome>, base: ItemStack?): List<ItemStack>? {
        if (!active()) return null
        return try {
            PastureLootRules.finds(level, pokemon, biome, base)
        } catch (e: Throwable) {
            // a version of Pasture Loot this wasn't made for: the basket goes on without its rules
            broken = true
            CobblemonSanctuary.LOGGER.warn("Couldn't use Cobblemon Pasture Loot's rules for the Gathering Basket: {}", e.toString())
            null
        }
    }
}

/** The part that uses Pasture Loot's own classes (only ever loaded when it's installed). */
private object PastureLootRules {
    fun finds(level: ServerLevel, pokemon: Pokemon, biome: Holder<Biome>, base: ItemStack?): List<ItemStack> {
        run {
            val place = Place(
                biome.unwrapKey().map { it.location().toString() }.orElse(""),
                biome.tags().map { it.location().toString() }.toList().toSet(),
                SanctuaryDimension.KEY.location().toString(),
            )
            val ref = CobblemonBridge.PokemonRef(pokemon)
            val rules = PastureLoot.overrides().filter { CobblemonBridge.matches(ref, it.pokemon()) && (!it.hasPlace() || it.placeMatches(place)) }
            // a rate of 0 (or less): this Pokémon never drops anything; under 1: it brings things less often
            val rate = OverridePlan.rateMultiplier(rules)
            if (rate <= 0.0 || (rate < 1.0 && level.random.nextDouble() >= rate)) return emptyList()
            val plan = OverridePlan.of(rules)
            val out = ArrayList<ItemStack>()
            if (base != null && !base.isEmpty && plan.usesBaseTable()) {
                val id = BuiltInRegistries.ITEM.getKey(base.item).toString()
                val tags = tagsOf(base.item)
                if (PastureLoot.itemFilter().allows(id, tags) && plan.keepsBaseItem(id, tags)) out += base
            }
            for (drop in plan.extraDrops()) {
                val spec = drop.spec()
                if (level.random.nextDouble() * 100.0 >= spec.chance()) continue
                val item = ResourceLocation.tryParse(spec.item())?.let { BuiltInRegistries.ITEM.getOptional(it).orElse(null) } ?: continue
                if (item == Items.AIR || !plan.keeps(drop, tagsOf(item))) continue
                val span = (spec.maxQuantity() - spec.minQuantity()).coerceAtLeast(0)
                val count = spec.minQuantity() + level.random.nextInt(span + 1)
                // small finds, like the rest of the basket
                if (count > 0) out += ItemStack(item, count.coerceAtMost(3))
            }
            return out
        }
    }

    private fun tagsOf(item: Item): Set<String> =
        BuiltInRegistries.ITEM.wrapAsHolder(item).tags().map { it.location().toString() }.toList().toSet()
}
