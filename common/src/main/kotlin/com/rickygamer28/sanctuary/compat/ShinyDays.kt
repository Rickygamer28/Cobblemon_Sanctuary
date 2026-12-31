package com.rickygamer28.sanctuary.compat

import com.cobblemon.mod.common.pokemon.Pokemon
import com.rickygamer28.sanctuary.CobblemonSanctuary
import com.rickygamer28.sanctuary.Platform
import com.rickygamer28.sanctuary.SanctuaryConfig
import com.rickygamer28.sanctuary.data.Sanctuary
import com.rickygamer28.sanctuary.life.SanctuaryRuntime
import net.minecraft.core.particles.ParticleTypes
import net.minecraft.server.level.ServerLevel
import java.time.LocalDateTime

/**
 * Cobblemon Shiny Days: on a day of its week with better shiny odds for some Pokémon (or all of them), those residents
 * sparkle now and then, and eggs they have in the valley are a little more often shiny. Its own config is read (as
 * it reads it), so the days and Pokémon are the server's.
 */
object ShinyDays {
    val present: Boolean by lazy { runCatching { Platform.current.isModLoaded("cobblemonshinydays") }.getOrDefault(false) }
    @Volatile private var broken = false

    private class Entry(val species: Set<String>, val labels: List<String>, val types: Set<String>, val days: Set<String>, val multiplier: Float)
    private var entries: List<Entry> = emptyList()
    private var readAt = Long.MIN_VALUE

    private fun on() = present && !broken && runCatching { SanctuaryConfig.shinyDays.get() }.getOrDefault(true)

    private fun load(): List<Entry> {
        val now = System.currentTimeMillis()
        if (now - readAt < 5 * 60_000L) return entries
        readAt = now
        entries = try {
            val cls = Class.forName("me.shadymitsu.cobblemonshinydays.config.ConfigLoader")
            val list = cls.getMethod("loadConfig").invoke(cls.getField("INSTANCE").get(null)) as? List<*> ?: emptyList<Any>()
            list.filterNotNull().map { e ->
                fun strings(name: String) = (e.javaClass.getMethod(name).invoke(e) as? List<*>).orEmpty().map { it.toString().lowercase() }
                Entry(strings("getSpecies").toSet(), strings("getLabels"), strings("getTypes").toSet(), strings("getDays").toSet(),
                    (e.javaClass.getMethod("getMultiplier").invoke(e) as? Float) ?: 1f)
            }
        } catch (e: Throwable) {
            broken = true
            CobblemonSanctuary.LOGGER.warn("Couldn't read Cobblemon Shiny Days' config for the sanctuaries: {}", e.toString())
            emptyList()
        }
        return entries
    }

    /** The best shiny multiplier Shiny Days gives [pk] today (1: none). */
    fun multiplier(pk: Pokemon): Float {
        if (!on()) return 1f
        val today = LocalDateTime.now().dayOfWeek.name.lowercase()
        var best = 1f
        for (e in load()) {
            if (today !in e.days && "all" !in e.days) continue
            val any = e.species.isEmpty() && e.labels.isEmpty() && e.types.isEmpty()
            val fits = any || pk.species.name.lowercase() in e.species || pk.species.resourceIdentifier.path in e.species ||
                e.labels.isNotEmpty() && runCatching { pk.hasLabels(*e.labels.toTypedArray()) }.getOrDefault(false) ||
                pk.types.any { it.name.lowercase() in e.types }
            if (fits && e.multiplier > best) best = e.multiplier
        }
        return best
    }

    /** For eggs in the valley: a little more often shiny on a Shiny Day (half its boost, at most three times). */
    fun eggBoost(pk: Pokemon): Float = (1f + (multiplier(pk) - 1f) * 0.5f).coerceIn(1f, 3f)

    /** Every two seconds: the residents it's their Shiny Day sparkle now and then. */
    fun tick(level: ServerLevel, s: Sanctuary, rt: SanctuaryRuntime, now: Long) {
        if (!on() || (now / 20L) % 2L != 0L) return
        for (r in rt.live.values) {
            if (r.leaving || level.random.nextInt(4) != 0 || multiplier(r.pokemon) <= 1f) continue
            val e = r.entity
            level.sendParticles(ParticleTypes.END_ROD, e.x, e.y + e.bbHeight * 0.7, e.z, 3, e.bbWidth * 0.5, e.bbHeight * 0.3, e.bbWidth * 0.5, 0.01)
            level.sendParticles(ParticleTypes.WAX_ON, e.x, e.y + e.bbHeight * 0.5, e.z, 4, e.bbWidth * 0.6, e.bbHeight * 0.4, e.bbWidth * 0.6, 0.5)
        }
    }
}
