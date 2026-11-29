package com.rickygamer28.sanctuary.compat

import com.cobblemon.mod.common.api.pokemon.PokemonProperties
import com.cobblemon.mod.common.pokemon.FormData
import com.cobblemon.mod.common.pokemon.Pokemon
import com.cobblemon.mod.common.api.pokemon.egg.EggGroup
import com.rickygamer28.sanctuary.CobblemonSanctuary
import com.rickygamer28.sanctuary.Platform
import com.rickygamer28.sanctuary.SanctuaryConfig
import ludichat.cobbreeding.BreedingUtilities
import net.minecraft.core.component.DataComponentType
import net.minecraft.core.registries.BuiltInRegistries
import net.minecraft.resources.ResourceLocation
import net.minecraft.world.item.ItemStack

/**
 * Cobbreeding: sanctuary babies inherit the way its pasture babies do (IVs with Power items and the Destiny Knot,
 * nature with the Everstone, ability, egg moves, Poké Ball, its shiny methods). Only how a baby inherits is
 * borrowed: who can have a family is still the sanctuary's say, so legendaries keep breeding here. And the
 * Incubator warms Cobbreeding's own eggs.
 */
object CobbreedingBridge {
    val present: Boolean by lazy { runCatching { Platform.current.isModLoaded("cobbreeding") }.getOrDefault(false) }
    @Volatile private var broken = false

    fun active(): Boolean = present && !broken && SanctuaryConfig.familiesCobbreeding.get()

    /** A baby of [form] from these parents with Cobbreeding's inheritance, or null to make it the sanctuary's way. */
    fun baby(mother: Pokemon, father: Pokemon, form: FormData): Pokemon? {
        if (!active()) return null
        return try {
            CobbreedingRules.baby(mother, father, form)
        } catch (e: Throwable) {
            // a version of Cobbreeding this wasn't made for: babies are made the sanctuary's way
            broken = true
            CobblemonSanctuary.LOGGER.warn("Couldn't use Cobbreeding's inheritance for sanctuary babies: {}", e.toString())
            null
        }
    }

    // ---------------------------------------------------------------- its eggs in the Incubator (no code of its own needed)

    private val TIMER_ID: ResourceLocation = ResourceLocation.fromNamespaceAndPath("cobbreeding", "timer")

    /** Cobbreeding's eggs: "cobbreeding:pokemon_egg" and its coloured ones ("cobbreeding:fire_pokemon_egg"…). */
    fun isEgg(stack: ItemStack): Boolean {
        if (!present || stack.isEmpty) return false
        val id = BuiltInRegistries.ITEM.getKey(stack.item)
        return id.namespace == "cobbreeding" && id.path.endsWith("pokemon_egg")
    }

    @Suppress("UNCHECKED_CAST")
    private fun timerType(): DataComponentType<Int>? = BuiltInRegistries.DATA_COMPONENT_TYPE.get(TIMER_ID) as? DataComponentType<Int>

    /** Ticks left before it hatches (Cobbreeding counts them down while you carry it). */
    fun ticksLeft(stack: ItemStack): Int = timerType()?.let { stack.getOrDefault(it, 600) } ?: 0

    /** Warms it by [ticks]; true once it's ready (it then hatches a moment after you take it out). */
    fun warm(stack: ItemStack, ticks: Int): Boolean {
        val type = timerType() ?: return false
        val left = (stack.getOrDefault(type, 600) - ticks).coerceAtLeast(0)
        stack.set(type, left)
        return left <= 0
    }
}

/** The part that uses Cobbreeding's own classes (only ever loaded when it's installed). */
private object CobbreedingRules {
    fun baby(mother: Pokemon, father: Pokemon, form: FormData): Pokemon? {
        // Cobbreeding's pairs: (father, mother), or (the other one, Ditto) when a Ditto is a parent
        val parents = if (father.form.eggGroups.contains(EggGroup.DITTO) && !mother.form.eggGroups.contains(EggGroup.DITTO)) Pair(mother, father) else Pair(father, mother)
        val eggs: Collection<Map.Entry<FormData, List<Pair<Pokemon, Pokemon>>>> = listOf(java.util.AbstractMap.SimpleEntry(form, listOf(parents)))
        val props: PokemonProperties = BreedingUtilities.chooseEgg(eggs) ?: return null
        // the sanctuary picked the baby: Cobbreeding only says what it inherits
        props.species = form.species.showdownId()
        props.form = form.formOnlyShowdownId()
        props.level = 1
        // as Cobbreeding hatches its own: made first, then made alpha
        val alpha = props.isAlpha
        props.isAlpha = null
        val baby = props.create()
        props.isAlpha = alpha
        props.apply(baby)
        if (baby.species != form.species) return null
        return baby
    }
}
