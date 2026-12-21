package com.rickygamer28.sanctuary.life

import com.rickygamer28.sanctuary.data.Sanctuary
import com.rickygamer28.sanctuary.world.BiomeDresser
import com.rickygamer28.sanctuary.world.ZoneLayout
import net.minecraft.ChatFormatting
import net.minecraft.core.particles.DustParticleOptions
import net.minecraft.core.particles.ParticleTypes
import net.minecraft.network.chat.Component
import net.minecraft.server.level.ServerLevel
import net.minecraft.server.level.ServerPlayer
import org.joml.Vector3f
import kotlin.math.cos
import kotlin.math.sin

/**
 * Night events: now and then on a night someone's in the sanctuary, a meteor shower crosses the sky (residents
 * gather in the town to watch) or an aurora shimmers over the snowy peak (residents gather there).
 */
object NightEvents {
    private class Event(val kind: String, val until: Long, val forced: Boolean = false)
    private val running = HashMap<java.util.UUID, Event>()
    private val lastNight = HashMap<java.util.UUID, Long>()

    fun tick(level: ServerLevel, s: Sanctuary, rt: SanctuaryRuntime, now: Long, players: List<ServerPlayer>) {
        val t = level.dayTime % 24000L
        val night = t in 13500L..22500L
        val e = running[s.id]
        if (e != null) {
            if (now > e.until || !night && !e.forced) {
                running.remove(s.id)
                if (e.kind == "aurora") Spectacles.endAurora(s) else Spectacles.endShower(s)
                return
            }
            // (what's seen is drawn by the clients: see Spectacles and client.SkyFx)
            return
        }
        if (!night || players.isEmpty()) return
        val day = level.dayTime / 24000L
        if (lastNight[s.id] == day) return
        if ((now / 20L + (s.id.hashCode() and 63)) % 60L != 0L) return
        lastNight[s.id] = day
        if (level.random.nextInt(3) != 0) return
        // (what the valley's owner lets happen)
        val canAurora = "ice" in s.unlocked && com.rickygamer28.sanctuary.ui.ValleyOptions.showOn(s, "aurora")
        val canMeteors = com.rickygamer28.sanctuary.ui.ValleyOptions.showOn(s, "meteors")
        if (!canAurora && !canMeteors) return
        val aurora = canAurora && (!canMeteors || level.random.nextBoolean())
        start(level, s, rt, if (aurora) "aurora" else "meteors", players, false)
    }

    /** Ends the night event going on, if any. */
    fun stop(s: Sanctuary) {
        val e = running.remove(s.id) ?: return
        if (e.kind == "aurora") Spectacles.endAurora(s) else Spectacles.endShower(s)
    }

    /** Starts a night event now ("aurora" or "meteors"); [forced] keeps it going even by day (the test command). */
    fun start(level: ServerLevel, s: Sanctuary, rt: SanctuaryRuntime, kind: String, players: List<ServerPlayer>, forced: Boolean): String? {
        if (s.id in running) return "A night event is already going on."
        val now = level.gameTime
        val aurora = kind == "aurora"
        val ticks = 20L * 150
        if (aurora) Spectacles.aurora(level, s, ticks)?.let { return it }
        else Spectacles.shower(level, s, ticks, landing = forced || level.random.nextInt(2) == 0)
        running[s.id] = Event(kind, now + ticks, forced)
        val where = if (aurora) "ice" else ZoneLayout.HUB
        val crowd = rt.live.values.filter { !it.leaving && !it.cave && !it.napping && it.followParents == null && now >= it.busyUntil }.shuffled().take(12)
        Migrations.gather(level, s, crowd, where, now, 20L * 150)
        val text = if (aurora) "An aurora is shimmering over the ${Residents.zoneName("ice")}! Residents are gathering to watch." else "A meteor shower is crossing the sky! Residents are gathering in the town to watch."
        s.logEvent(text)
        for (p in players) p.sendSystemMessage(Component.literal("✦ $text").withStyle(ChatFormatting.LIGHT_PURPLE))
        return null
    }
}
