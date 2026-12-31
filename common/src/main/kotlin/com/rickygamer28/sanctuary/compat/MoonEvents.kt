package com.rickygamer28.sanctuary.compat

import com.rickygamer28.sanctuary.CobblemonSanctuary
import com.rickygamer28.sanctuary.Platform
import com.rickygamer28.sanctuary.Sanctuaries
import com.rickygamer28.sanctuary.SanctuaryConfig
import com.rickygamer28.sanctuary.data.Sanctuary
import com.rickygamer28.sanctuary.life.Spectacles
import net.minecraft.ChatFormatting
import net.minecraft.core.BlockPos
import net.minecraft.core.Holder
import net.minecraft.core.particles.ParticleTypes
import net.minecraft.server.MinecraftServer
import net.minecraft.server.level.ServerLevel
import net.minecraft.server.level.ServerPlayer
import net.minecraft.world.level.block.Block
import net.minecraft.world.level.block.state.properties.IntegerProperty
import java.util.UUID

/**
 * Enhanced Celestials: its moons (a Blood Moon, a Blue Moon, a Harvest Moon, and their Super ones) rise over the
 * sanctuaries too. Players in a valley see the moon's colour in its sky, and the moon stirs the valley's world
 * events: under a Blood Moon the volcano wakes, under a Blue Moon the fireflies come out (and eggs laid then are more
 * often shiny), and a Harvest Moon ripens the berries. The moon is read from the Overworld, where the mod keeps it.
 */
object MoonEvents {
    val present: Boolean by lazy { runCatching { Platform.current.isModLoaded("enhancedcelestials") }.getOrDefault(false) }
    @Volatile private var broken = false

    private fun on() = present && !broken && runCatching { SanctuaryConfig.moonEvents.get() }.getOrDefault(true)

    private var cached: String? = null
    private var cachedAt = Long.MIN_VALUE

    /**
     * The moon in the sky now: "blood", "blue", "harvest", "super" (a Super Moon), with "super_" in front for the
     * Super kinds of the others ("super_blood"…); null for an ordinary night (or by day).
     */
    fun current(server: MinecraftServer): String? {
        if (!on()) return null
        val now = server.overworld().gameTime
        if (now - cachedAt in 0..99) return cached
        cachedAt = now
        cached = try {
            read(server.overworld())
        } catch (e: Throwable) {
            broken = true
            CobblemonSanctuary.LOGGER.warn("Couldn't read Enhanced Celestials' moon for the sanctuaries: {}", e.toString())
            null
        }
        return cached
    }

    private fun read(level: ServerLevel): String? {
        val ec = Class.forName("dev.corgitaco.enhancedcelestials.EnhancedCelestials")
        val data = (ec.getMethod("lunarForecastWorldData", net.minecraft.world.level.Level::class.java).invoke(null, level) as java.util.Optional<*>).orElse(null) ?: return null
        val holder = data.javaClass.getMethod("currentLunarEventHolder").invoke(data) as? Holder<*> ?: return null
        val path = holder.unwrapKey().map { it.location().path }.orElse("")
        val tags = holder.tags().map { it.location().path }.toList()
        val kind = when {
            "blood_moon" in tags || "blood" in path -> "blood"
            "blue_moon" in tags || "blue" in path -> "blue"
            "harvest_moon" in tags || "harvest" in path -> "harvest"
            "super_moon" in tags || path == "super_moon" -> "super"
            else -> return null
        }
        return if (kind != "super" && path.startsWith("super")) "super_$kind" else kind
    }

    /** How much more often eggs laid now are shiny (1: no more). */
    fun shinyBoost(server: MinecraftServer): Float {
        if (!runCatching { SanctuaryConfig.moonShinyEggs.get() }.getOrDefault(true)) return 1f
        return when (current(server)) { "blue" -> 2f; "super_blue" -> 3f; else -> 1f }
    }

    /** What each player in a valley was last told the moon is. */
    private val told = HashMap<UUID, String>()
    /** The night each valley's moon last stirred it (so it does once a night). */
    private val stirred = HashMap<String, Long>()

    /** Every few seconds for each sanctuary with players in it. */
    fun tick(level: ServerLevel, s: Sanctuary, now: Long, players: List<ServerPlayer>) {
        if (!present || players.isEmpty() || (now / 20L + (s.id.hashCode() and 3)) % 4L != 0L) return
        val moon = current(level.server)
        // the sky: everyone in the valley sees this moon
        val here = players.filter { Sanctuaries.at(level, it.blockPosition())?.id == s.id }
        val fresh = here.filter { told[it.uuid] != (moon ?: "") }
        if (fresh.isNotEmpty()) {
            Spectacles.fx(fresh, Spectacles.tag("moon") { putString("m", moon ?: "") })
            for (p in fresh) told[p.uuid] = moon ?: ""
            if (told.size > 500) told.clear()
        }
        if (moon == null || here.isEmpty()) return
        // and once a night, the valley stirs under it
        val night = level.dayTime / 24000L
        val key = "${s.id}:$moon"
        if (stirred[key] == night) return
        val t = level.dayTime % 24000L
        if (t !in 13500..21000) return
        stirred[key] = night
        if (stirred.size > 2000) stirred.clear()
        val kind = moon.removePrefix("super_")
        val why: String? = when (kind) {
            "blood" -> if ("fire" in s.unlocked && com.rickygamer28.sanctuary.ui.ValleyOptions.showOn(s, "eruption")) Spectacles.erupt(level, s) else "no volcano"
            "blue" -> if (com.rickygamer28.sanctuary.ui.ValleyOptions.showOn(s, "fireflies")) com.rickygamer28.sanctuary.life.HabitatShows.fireflies(level, s) else "off"
            "harvest" -> { ripen(level, s); null }
            else -> "nothing"
        }
        // (with the Observatory up, the residents gather there to watch: see PropVisits)
        if (com.rickygamer28.sanctuary.world.TownBuildings.built(s, "observatory"))
            Spectacles.tell(here, "🔭 The residents are gathering at the Observatory to watch the moon.", ChatFormatting.BLUE)
        if (why == null) {
            val text = when (kind) {
                "blood" -> "🌕 The Blood Moon has woken the volcano!"
                "blue" -> "🌕 Under the Blue Moon, the fireflies are coming out (and eggs laid tonight shine brighter)."
                "harvest" -> "🌕 The Harvest Moon has ripened the valley's berries."
                else -> null
            }
            if (text != null) Spectacles.tell(here, text, when (kind) { "blood" -> ChatFormatting.RED; "blue" -> ChatFormatting.AQUA; else -> ChatFormatting.GOLD })
            s.logEvent(when (kind) {
                "blood" -> "A Blood Moon rose, and the volcano woke under it."
                "blue" -> "A Blue Moon rose, and the fireflies came out."
                else -> "A Harvest Moon rose and ripened the berries."
            })
        }
    }

    /** A Harvest Moon: the valley's berry trees grow on a stage or two. */
    private fun ripen(level: ServerLevel, s: Sanctuary) {
        var n = 0
        for (p in s.berrySpots.toList().shuffled().take(400)) {
            val pos = BlockPos.of(p)
            if (!level.isLoaded(pos)) continue
            for (q in listOf(pos, pos.above(), pos.below())) {
                val st = level.getBlockState(q)
                val age = st.block.stateDefinition.getProperty("age") as? IntegerProperty ?: continue
                val max = age.possibleValues.max()
                val cur = st.getValue(age)
                if (cur < max) {
                    level.setBlock(q, st.setValue(age, minOf(max, cur + 1 + level.random.nextInt(2))), Block.UPDATE_ALL)
                    level.sendParticles(ParticleTypes.HAPPY_VILLAGER, q.x + 0.5, q.y + 0.8, q.z + 0.5, 6, 0.4, 0.4, 0.4, 0.0)
                    n++
                }
                break
            }
        }
    }

    fun forget(player: UUID) { told.remove(player) }
}
