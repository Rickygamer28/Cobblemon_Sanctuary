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
            show(level, s, e.kind, players)
            return
        }
        if (!night || players.isEmpty()) return
        val day = level.dayTime / 24000L
        if (lastNight[s.id] == day) return
        if ((now / 20L + (s.id.hashCode() and 63)) % 60L != 0L) return
        lastNight[s.id] = day
        if (level.random.nextInt(3) != 0) return
        val aurora = "ice" in s.unlocked && level.random.nextBoolean()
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

    private fun show(level: ServerLevel, s: Sanctuary, kind: String, players: List<ServerPlayer>) {
        val r = level.random
        if (kind == "meteors") for (p in players) repeat(2) {
            // a streak high up, falling across the sky
            val x = p.x + (r.nextDouble() - 0.5) * 120
            val z = p.z + (r.nextDouble() - 0.5) * 120
            val y = p.y + 50 + r.nextDouble() * 20
            for (i in 0 until 6) level.sendParticles(p, ParticleTypes.END_ROD, true, x - i * 1.2, y + i * 0.8, z + i * 0.4, 0, -1.2, -0.8, -0.4, 0.6)
            if (r.nextInt(3) == 0) level.sendParticles(p, ParticleTypes.FIREWORK, true, x, y, z, 0, -1.0, -0.7, -0.3, 0.7)
        }
        else {
            val peak = BiomeDresser.peakOf(s, "ice") ?: return
            val colours = listOf(Vector3f(0.3f, 1f, 0.6f), Vector3f(0.3f, 0.8f, 1f), Vector3f(0.7f, 0.4f, 1f))
            val sky = 140.0
            // (the curtains themselves are real panels of light, see Spectacles: these are sparkles drifting among them)
            for (p in players) repeat(6) {
                // curtains of light that slowly ripple
                val a = r.nextDouble() * Math.PI * 2
                val d = 30 + r.nextDouble() * 50
                val x = peak.first + cos(a) * d
                val z = peak.second + sin(a) * d * 0.4
                val y = sky + sin(a * 3 + level.gameTime / 40.0) * 8 + r.nextDouble() * 18
                level.sendParticles(p, DustParticleOptions(colours[r.nextInt(colours.size)], 3.5f), true, x, y, z, 1, 0.0, 2.0, 0.0, 0.0)
            }
        }
    }
}
