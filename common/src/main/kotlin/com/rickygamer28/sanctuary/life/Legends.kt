package com.rickygamer28.sanctuary.life

import com.cobblemon.mod.common.pokemon.Pokemon
import com.rickygamer28.sanctuary.SanctuaryConfig
import com.rickygamer28.sanctuary.data.Sanctuary
import com.rickygamer28.sanctuary.world.TypeLogic
import com.rickygamer28.sanctuary.world.ZoneLayout
import net.minecraft.core.particles.ParticleTypes
import net.minecraft.core.registries.BuiltInRegistries
import net.minecraft.resources.ResourceLocation
import net.minecraft.server.level.ServerLevel
import net.minecraft.world.item.Item
import net.minecraft.world.item.ItemStack
import net.minecraft.world.item.Items
import java.util.UUID

/**
 * Legendary and mythical residents: now and then one brings a rare find of its habitat's kind to the Gathering Basket
 * (an evolution stone, a type's held item), each gets a small shrine in its home habitat (HabitatUpgrades), and one
 * of them may pass over its habitat as a Legend Visit (MoreShows).
 */
object Legends {
    fun isLegend(pk: Pokemon): Boolean = runCatching {
        val labels = pk.species.labels.map { it.lowercase() }
        "legendary" in labels || "mythical" in labels
    }.getOrDefault(false)

    /** The legendary and mythical residents, with the habitat each calls home (null: the town). */
    fun legends(s: Sanctuary): List<Pair<Pokemon, String?>> {
        val rt = Residents.runtime(s)
        val ring = ZoneLayout.ring(s)
        return rt.roster.map { it.pokemon }.filter { isLegend(it) }
            .map { it to runCatching { TypeLogic.homeZone(it, s.residents[it.uuid], ring, s) }.getOrNull() }
    }

    private class Shrines(val at: Long, val keys: Map<String, List<String>>)
    private val shrines = HashMap<UUID, Shrines>()

    /** Which legends get a shrine in each habitat (the first two by species; worked out again every ten seconds). */
    fun shrineSpecies(s: Sanctuary, now: Long): Map<String, List<String>> {
        shrines[s.id]?.let { if (now - it.at in 0..200) return it.keys }
        // (the self-test has no residents: it has a few legends' shrines built, to see them go up)
        if (com.rickygamer28.sanctuary.SelfTest.active)
            return mapOf("fire" to listOf("moltres"), "water" to listOf("suicune"), "ice" to listOf("articuno"), "electric" to listOf("zapdos")).filterKeys { it in s.unlocked }
        val out = LinkedHashMap<String, MutableList<String>>()
        for ((pk, zone) in legends(s)) {
            zone ?: continue
            val id = pk.species.resourceIdentifier.path.replace(Regex("[^a-z0-9_]"), "")
            val list = out.getOrPut(zone) { ArrayList() }
            if (id !in list) list += id
        }
        val keys = out.mapValues { (_, l) -> l.sorted().take(2) }
        shrines[s.id] = Shrines(now, keys)
        return keys
    }

    /** Rare finds by habitat: Cobblemon's evolution stones and the types' held items (any a pack lacks are skipped). */
    private val FINDS: Map<String, List<String>> = mapOf(
        "fire" to listOf("cobblemon:fire_stone", "cobblemon:charcoal_stick", "cobblemon:flame_orb"),
        "water" to listOf("cobblemon:water_stone", "cobblemon:mystic_water", "cobblemon:deep_sea_scale"),
        "grass" to listOf("cobblemon:leaf_stone", "cobblemon:miracle_seed", "cobblemon:big_root"),
        "electric" to listOf("cobblemon:thunder_stone", "cobblemon:magnet", "cobblemon:electirizer"),
        "ice" to listOf("cobblemon:ice_stone", "cobblemon:never_melt_ice"),
        "rock" to listOf("cobblemon:hard_stone", "cobblemon:everstone", "cobblemon:rocky_helmet"),
        "ground" to listOf("cobblemon:soft_sand", "cobblemon:light_clay"),
        "dragon" to listOf("cobblemon:dragon_fang", "cobblemon:dragon_scale"),
        "ghost" to listOf("cobblemon:spell_tag", "cobblemon:reaper_cloth", "cobblemon:dusk_stone"),
        "poison" to listOf("cobblemon:poison_barb", "cobblemon:black_sludge", "cobblemon:toxic_orb"),
        "fairy" to listOf("cobblemon:moon_stone", "cobblemon:shiny_stone", "cobblemon:fairy_feather"),
        "psychic" to listOf("cobblemon:twisted_spoon", "cobblemon:dawn_stone"),
        "steel" to listOf("cobblemon:metal_coat", "cobblemon:iron_ball"),
        "dark" to listOf("cobblemon:black_glasses", "cobblemon:dusk_stone"),
        "fighting" to listOf("cobblemon:black_belt", "cobblemon:muscle_band"),
        "flying" to listOf("cobblemon:sharp_beak", "cobblemon:air_balloon"),
        "bug" to listOf("cobblemon:silver_powder"),
        "normal" to listOf("cobblemon:silk_scarf", "cobblemon:sun_stone"),
    )
    private val ANY = listOf("cobblemon:rare_candy", "cobblemon:ability_capsule", "cobblemon:exp_candy_l")

    private fun item(id: String): Item? = ResourceLocation.tryParse(id)?.let { BuiltInRegistries.ITEM.getOptional(it).orElse(null) }?.takeIf { it != Items.AIR }

    /** A rare find for [zone] (by its type, else one of the any-habitat ones). */
    fun findFor(zone: String?, random: net.minecraft.util.RandomSource): ItemStack? {
        val own = FINDS[zone].orEmpty().mapNotNull { item(it) }
        val pool = if (own.isEmpty() || random.nextInt(6) == 0) ANY.mapNotNull { item(it) }.ifEmpty { own } else own
        return pool.randomOrNull()?.let { ItemStack(it) }
    }

    /** When each legend last brought something. */
    private val lastFind = HashMap<UUID, Long>()

    /** Once a second: a legendary resident that's out now and then brings a rare find (about once an in-game day each). */
    fun tick(level: ServerLevel, s: Sanctuary, rt: SanctuaryRuntime, now: Long) {
        if ((now / 20L + (s.id.hashCode() and 63)) % 60L != 0L) return
        if (!runCatching { SanctuaryConfig.legendFinds.get() }.getOrDefault(true) || "drops" in s.basketOff) return
        for (r in rt.live.values) {
            if (r.leaving || !isLegend(r.pokemon)) continue
            val last = lastFind[r.pokemonId]
            if (last != null && now - last < 20L * 60 * 15) continue
            if (level.random.nextInt(20) != 0) continue
            val zone = runCatching { TypeLogic.homeZone(r.pokemon, s.residents[r.pokemonId], ZoneLayout.ring(s), s) }.getOrNull()
                ?: runCatching { TypeLogic.currentTypes(r.pokemon).firstOrNull() }.getOrNull()
            val find = findFor(zone, level.random) ?: continue
            if (lastFind.size > 2000) lastFind.clear()
            lastFind[r.pokemonId] = now
            if (!Gathering.add(s, find)) continue
            val e = r.entity
            level.sendParticles(ParticleTypes.END_ROD, e.x, e.y + e.bbHeight + 0.4, e.z, 14, 0.4, 0.4, 0.4, 0.04)
            s.logEvent("${r.name} brought something rare to the basket: ${find.hoverName.string}.")
        }
    }
}
