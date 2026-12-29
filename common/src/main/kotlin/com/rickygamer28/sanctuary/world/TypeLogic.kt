package com.rickygamer28.sanctuary.world

import com.cobblemon.mod.common.api.pokemon.PokemonProperties
import com.cobblemon.mod.common.api.pokemon.PokemonSpecies
import com.cobblemon.mod.common.pokemon.FormData
import com.cobblemon.mod.common.pokemon.Pokemon
import com.rickygamer28.sanctuary.data.ResidentData
import net.minecraft.resources.ResourceLocation
import java.util.concurrent.ConcurrentHashMap

/** Decides where a Pokémon lives, based on the typing of its final evolution. */
object TypeLogic {
    const val FLYING = "flying"
    private val finalTypeCache = ConcurrentHashMap<String, List<String>>()

    fun clearCache() { finalTypeCache.clear(); halves.clear() }

    /** The form used for typing: a Mega, a Primal, or a form taken for a while in a play-fight keeps its normal form's typing. */
    private fun baseForm(pokemon: Pokemon): FormData {
        // a fusion: its combined form already is the right one (Project Fusion keeps the fused types through a Mega)
        if (com.rickygamer28.sanctuary.compat.ProjectFusionBridge.present && com.rickygamer28.sanctuary.compat.ProjectFusionBridge.isFusion(pokemon)) return pokemon.form
        val name = pokemon.form.name.lowercase()
        if (name.startsWith("mega") || name == "primal") return pokemon.species.standardForm
        if (runCatching { pokemon.persistentData.contains("sanctuary_form_revert") }.getOrDefault(false)) return pokemon.species.standardForm
        return pokemon.form
    }

    /** Current typing, lowercase, in order (a Mega keeps its original typing). */
    fun currentTypes(pokemon: Pokemon): List<String> = baseForm(pokemon).types.map { it.name.lowercase() }

    /** Typing of the Pokémon's final evolution; branching lines (Eevee, Tyrogue…) keep their own typing. */
    fun finalTypes(pokemon: Pokemon): List<String> {
        val form = baseForm(pokemon)
        // a form made for this one Pokémon (a Project Fusion fusion's combined form, with the fused types): its own
        // types as they are, and never remembered, or every Pokémon of its body's species would share them
        if (!ownForm(pokemon, form)) return typesOf(form)
        val key = "${pokemon.species.resourceIdentifier}/${form.name}"
        return finalTypeCache.getOrPut(key) {
            runCatching { resolve(form, 0) }.getOrElse { typesOf(form) }
        }
    }

    /** A fusion's two halves' own (final) types, remembered until it changes (Project Fusion makes copies to read them). */
    private val halves = java.util.concurrent.ConcurrentHashMap<java.util.UUID, Pair<String, List<String>>>()

    fun halvesTypes(pokemon: Pokemon): List<String> {
        val pf = com.rickygamer28.sanctuary.compat.ProjectFusionBridge
        if (!pf.present || !pf.isFusion(pokemon)) return emptyList()
        val key = pokemon.species.name + "|" + pokemon.aspects.sorted().joinToString(",")
        halves[pokemon.uuid]?.takeIf { it.first == key }?.let { return it.second }
        val t = runCatching { listOfNotNull(pf.head(pokemon), pf.body(pokemon)).flatMap { finalTypes(it) }.distinct() }.getOrDefault(emptyList())
        if (halves.size > 4000) halves.clear()
        halves[pokemon.uuid] = key to t
        return t
    }

    /** Is [form] one of the species' own forms (not one another mod made for a single Pokémon)? */
    private fun ownForm(pokemon: Pokemon, form: FormData): Boolean = runCatching {
        val sp = pokemon.species
        form === sp.standardForm || sp.forms.any { it === form }
    }.getOrDefault(true)

    /** Types that have a biome (everything except Flying). Empty = a pure Flying "traveler". */
    /**
     * The habitats a Pokémon belongs to, from its types (a Bug type lives in the forest, a Steel type in the cave
     * and mountain…). Types without a habitat (ones other mods add) are skipped; a Pokémon with only such types,
     * or a Normal type, lives in the town and meadows.
     */
    fun zoneTypes(pokemon: Pokemon, s: com.rickygamer28.sanctuary.data.Sanctuary? = null): List<String> {
        // a fusion (Project Fusion): its fused types first, then its two halves' own, so its trainer can pick either's habitat
        val types = (finalTypes(pokemon) + halvesTypes(pokemon)).distinct().filter { it != FLYING }
        // a custom type (another mod's): its own habitat if it has one here, or the habitat that suits it
        val homes = types.map { ZoneLayout.habitatOf(it) ?: CustomTypes.zoneFor(s, it) }.distinct()
        return if (homes.isEmpty() && types.isNotEmpty()) listOf(ZoneLayout.HUB) else homes
    }

    fun isTraveler(pokemon: Pokemon) = zoneTypes(pokemon).isEmpty()

    /** The custom types (other mods') a Pokémon has. */
    fun customTypes(pokemon: Pokemon): List<String> = finalTypes(pokemon).filter { it != FLYING && ZoneLayout.habitatOf(it) == null }

    fun canFlyInFlocks(pokemon: Pokemon) = FLYING in currentTypes(pokemon)

    /** Pokémon that can't go on land (Sharpedo, Wailord, Magikarp…), from Cobblemon's own movement data. */
    fun waterOnly(pokemon: Pokemon): Boolean = waterOnly(pokemon.form)

    fun waterOnly(form: FormData): Boolean = runCatching {
        val moving = form.behaviour.moving
        val landless = !moving.walk.canWalk || moving.walk.avoidsLand
        // one that can't get around on land and lives in the water: a Water type (fish and whales, but also sea-floor
        // dwellers like Shellos or Corsola), or one of another type that breathes under water. Pokémon that fly or
        // float (Pelipper, Jellicent) can cross land, and floaters like Doublade, which can't breathe under water,
        // aren't water creatures at all.
        landless && !moving.fly.canFly && moving.swim.canSwimInWater &&
            (form.types.any { it.name.equals("water", ignoreCase = true) } || moving.swim.canBreatheUnderwater)
    }.getOrDefault(false)

    fun isWaterType(pokemon: Pokemon): Boolean = pokemon.form.types.any { it.name.equals("water", ignoreCase = true) }

    /**
     * Does a swim-only Pokémon live in the big lake? Water types do; one of another type lives in the water of its
     * own habitat (a pond or pool there), and only goes to the lake while its habitat has none.
     */
    fun livesInLake(pokemon: Pokemon, home: String?): Boolean = home == null || home == "water"

    /** The zone this Pokémon calls home, or null for a traveler that hasn't settled anywhere. */
    /** The habitat a Pokémon lives in; [ring] is the habitats on the map (a habitat that isn't there yet → meadows). */
    fun homeZone(pokemon: Pokemon, data: ResidentData?, ring: List<String>, s: com.rickygamer28.sanctuary.data.Sanctuary? = null): String? {
        if (waterOnly(pokemon)) {
            // a Water type lives in the lake, unless its trainer chose its other type's habitat (the river runs through
            // the habitats, and those without water get a pond); another swimmer lives in its own habitat's water
            // (a Poison one in the swamp)
            val own = zoneTypes(pokemon, s).filter { it != ZoneLayout.HUB && it != "water" && it in ring }
            val choice = data?.homeChoice
            if (isWaterType(pokemon) || own.isEmpty()) {
                if (choice != null && choice in own) return choice
                if ("water" in ring) return "water"
            }
            else return if (choice != null && choice in own) choice else own.first()
        }
        val all = zoneTypes(pokemon, s)
        val options = all.filter { it == ZoneLayout.HUB || it in ring }.ifEmpty { if (all.isEmpty()) all else listOf(ZoneLayout.HUB) }
        val choice = data?.homeChoice
        if (choice != null) {
            if (choice in options) return choice
            if (options.isEmpty() && (choice == ZoneLayout.HUB || choice in ring)) return choice
        }
        return options.firstOrNull()
    }

    /** The other biome a dual-type Pokémon belongs to, if any. */
    fun secondZone(pokemon: Pokemon, home: String?, ring: List<String> = ZoneLayout.HABITATS, s: com.rickygamer28.sanctuary.data.Sanctuary? = null): String? =
        if (waterOnly(pokemon)) null else zoneTypes(pokemon, s).firstOrNull { it != home && (it == ZoneLayout.HUB || it in ring) }

    private fun typesOf(form: FormData): List<String> = form.types.map { it.name.lowercase() }

    private fun resolve(form: FormData, depth: Int): List<String> {
        val evolutions = form.evolutions
        if (evolutions.isEmpty() || depth > 6) return typesOf(form)
        val results = evolutions.mapNotNull { targetForm(it.result, form) }
            .distinctBy { it.species.resourceIdentifier }
        if (results.size != 1) return typesOf(form)
        return resolve(results[0], depth + 1)
    }

    private fun targetForm(props: PokemonProperties, from: FormData): FormData? {
        val name = props.species ?: return null
        val species = if (':' in name) {
            PokemonSpecies.getByIdentifier(ResourceLocation.parse(name))
        } else {
            PokemonSpecies.getByName(name.lowercase())
        } ?: return null
        val formName = props.form
        val forms = species.forms
        return forms.firstOrNull { formName != null && it.name.equals(formName, ignoreCase = true) }
            ?: forms.firstOrNull { !from.name.equals("normal", ignoreCase = true) && it.name.equals(from.name, ignoreCase = true) }
            ?: species.standardForm
    }
}
