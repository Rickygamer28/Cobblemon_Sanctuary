package com.rickygamer28.sanctuary.life

import com.rickygamer28.sanctuary.Sanctuaries
import com.rickygamer28.sanctuary.data.Sanctuary
import net.minecraft.ChatFormatting
import net.minecraft.core.particles.ParticleTypes
import net.minecraft.network.chat.Component
import net.minecraft.server.level.ServerLevel
import net.minecraft.server.level.ServerPlayer
import java.util.UUID
import kotlin.math.cos
import kotlin.math.sin

/**
 * Move contests at the town's plaza: now and then four residents gather, take turns showing off a move while the
 * others watch, and the crowd picks a winner, who gets a ribbon (shown on its page). With a size mod, some are size
 * contests instead: up to six line up from the smallest to the biggest, and the biggest and the smallest each win one.
 * With CobbleDollars, a winner's trainer wins a prize too.
 */
object Contests {
    private class Contest(val ids: List<UUID>, val start: Long, val size: Boolean = false)
    private val running = HashMap<UUID, Contest>()

    fun tick(level: ServerLevel, s: Sanctuary, rt: SanctuaryRuntime, now: Long, players: List<ServerPlayer>) {
        val c = running[s.id]
        if (c != null) { run(level, s, rt, now, c, players); return }
        if (players.isEmpty() || (now / 20L + (s.id.hashCode() and 127)) % 120L != 0L || level.random.nextInt(12) != 0) return
        val near = players.any { it.distanceToSqr(s.center.x + 0.5, it.y, s.center.z + 0.5) < (s.size.hubRadius + 40.0).let { r -> r * r } }
        if (!near) return
        val free = rt.live.values.filter { !it.leaving && !it.cave && !it.napping && !it.flyer && it.followParents == null && now >= it.busyUntil }
        if (sizeContest(level, s, free, now, players)) return
        val group = free.shuffled().take(4)
        if (group.size < 3) return
        running[s.id] = Contest(group.map { it.pokemonId }, now)
        for ((i, r) in group.withIndex()) {
            val a = i * Math.PI * 2 / group.size
            val x = s.center.x + (cos(a) * 4).toInt()
            val z = s.center.z + (sin(a) * 4).toInt()
            r.busyUntil = now + 20L * 90
            r.waypoints.clear()
            Residents.walkTo(r.entity, Residents.surface(level, x, z), 0.6f, 1)
        }
        val text = "A move contest is starting at the town's plaza!"
        s.logEvent(text)
        for (p in players) p.displayClientMessage(Component.literal("★ $text").withStyle(ChatFormatting.GOLD), false)
    }

    /**
     * With a size mod, now and then a size contest: up to six residents of different sizes line up across the plaza,
     * smallest to biggest. True when one started.
     */
    private fun sizeContest(level: ServerLevel, s: Sanctuary, free: List<LiveResident>, now: Long, players: List<ServerPlayer>): Boolean {
        val sizes = com.rickygamer28.sanctuary.compat.SizeMods
        if (!sizes.present || !runCatching { com.rickygamer28.sanctuary.SanctuaryConfig.sizeContests.get() }.getOrDefault(true) || level.random.nextInt(3) != 0) return false
        val pool = free.shuffled().take(24).sortedBy { sizes.scaleOf(it.pokemon) }
        if (pool.size < 3) return false
        // the smallest and biggest of them, and some between
        val group = (pool.take(2) + pool.takeLast(2) + pool.drop(2).dropLast(2).shuffled().take(2)).distinct().sortedBy { sizes.scaleOf(it.pokemon) }
        if (sizes.scaleOf(group.last().pokemon) - sizes.scaleOf(group.first().pokemon) < 0.15f) return false
        start(level, s, Contest(group.map { it.pokemonId }, now, size = true), group, now, true)
        val text = "A size contest is starting at the town's plaza: who's the biggest, and who's the smallest?"
        s.logEvent(text)
        for (p in players) p.displayClientMessage(Component.literal("★ $text").withStyle(ChatFormatting.GOLD), false)
        return true
    }

    /** They walk to their places: round the plaza's middle, or (a size contest) in a row across it. */
    private fun start(level: ServerLevel, s: Sanctuary, c: Contest, group: List<LiveResident>, now: Long, row: Boolean) {
        running[s.id] = c
        for ((i, r) in group.withIndex()) {
            val (x, z) = if (row) (s.center.x - (group.size - 1) * 2 + i * 4) to (s.center.z + 3)
                else { val a = i * Math.PI * 2 / group.size; (s.center.x + (cos(a) * 4).toInt()) to (s.center.z + (sin(a) * 4).toInt()) }
            r.busyUntil = now + 20L * 90
            r.waypoints.clear()
            Residents.walkTo(r.entity, Residents.surface(level, x, z), 0.6f, 1)
        }
    }

    /** CobbleDollars: the prize for a winner's trainer. */
    private fun prize(level: ServerLevel, s: Sanctuary, winner: LiveResident, what: String) {
        val cd = com.rickygamer28.sanctuary.compat.CobbleDollars
        if (!cd.present) return
        val amount = runCatching { com.rickygamer28.sanctuary.SanctuaryConfig.contestPrize.get() }.getOrDefault(0).toLong()
        if (amount > 0) cd.pay(level.server, s, winner.owner, amount, "${winner.pokemon.getDisplayName(false).string} won $what")
    }

    private fun runSize(level: ServerLevel, s: Sanctuary, rt: SanctuaryRuntime, now: Long, c: Contest, players: List<ServerPlayer>) {
        val t = (now - c.start) / 20L
        val group = c.ids.mapNotNull { rt.live[it] }
        if (group.size < 2) { running.remove(s.id); return }
        val sizes = com.rickygamer28.sanctuary.compat.SizeMods
        // each in turn steps up and shows itself off, smallest first
        if (t in 20..56 && t % 6L == 2L) {
            val r = group[((t - 20) / 6 % group.size).toInt()]
            Effects.play(r.entity, Effects.SHOW_OFF)
            level.sendParticles(ParticleTypes.HAPPY_VILLAGER, r.entity.x, r.entity.y + r.entity.bbHeight + 0.3, r.entity.z, 8, r.entity.bbWidth * 0.4, 0.2, r.entity.bbWidth * 0.4, 0.0)
            for (o in group) if (o !== r) o.entity.lookControl.setLookAt(r.entity)
        }
        if (t >= 62) {
            running.remove(s.id)
            val big = group.maxByOrNull { sizes.scaleOf(it.pokemon) } ?: return
            val small = group.minByOrNull { sizes.scaleOf(it.pokemon) } ?: return
            for (w in listOf(big, small).distinct()) {
                s.resident(w.pokemonId).ribbons++
                Effects.hearts(w.entity); Effects.happy(w.entity); Effects.play(w.entity, Effects.CRY)
                level.sendParticles(ParticleTypes.FIREWORK, w.entity.x, w.entity.y + w.entity.bbHeight + 0.4, w.entity.z, 16, 0.3, 0.3, 0.3, 0.06)
                prize(level, s, w, "the size contest")
            }
            fun n(r: LiveResident) = "${r.pokemon.getDisplayName(false).string} (×${"%.2f".format(sizes.scaleOf(r.pokemon))})"
            val text = "Size contest: ${n(big)} was the biggest and ${n(small)} the smallest!"
            s.logEvent(text)
            for (p in players) p.displayClientMessage(Component.literal("★ $text").withStyle(ChatFormatting.GOLD), false)
            for (r in group) r.busyUntil = now + 40
            Sanctuaries.data(level).setDirty()
        }
    }

    private fun run(level: ServerLevel, s: Sanctuary, rt: SanctuaryRuntime, now: Long, c: Contest, players: List<ServerPlayer>) {
        if (c.size) { runSize(level, s, rt, now, c, players); return }
        val t = (now - c.start) / 20L
        val group = c.ids.mapNotNull { rt.live[it] }
        if (group.size < 2) { running.remove(s.id); return }
        if (t in 25..70 && t % 6L == 1L) {
            // one performs, the rest watch
            val r = group[((t - 25) / 6 % group.size).toInt()]
            Effects.play(r.entity, Effects.SHOW_OFF)
            level.sendParticles(ParticleTypes.FIREWORK, r.entity.x, r.entity.y + r.entity.bbHeight + 0.4, r.entity.z, 12, 0.3, 0.3, 0.3, 0.05)
            for (o in group) if (o !== r) o.entity.lookControl.setLookAt(r.entity)
        }
        if (t >= 75) {
            running.remove(s.id)
            val winner = group.maxByOrNull { it.pokemon.level + it.pokemon.friendship / 10 + level.random.nextInt(30) } ?: return
            val data = s.resident(winner.pokemonId)
            data.ribbons++
            Effects.hearts(winner.entity); Effects.happy(winner.entity); Effects.play(winner.entity, Effects.CRY)
            for (o in group) if (o !== winner) Effects.happy(o.entity)
            val name = winner.pokemon.getDisplayName(false).string
            val text = "$name won the move contest! (${data.ribbons} ribbon${if (data.ribbons == 1) "" else "s"})"
            s.logEvent(text)
            for (p in players) p.displayClientMessage(Component.literal("★ $text").withStyle(ChatFormatting.GOLD), false)
            for (r in group) r.busyUntil = now + 40
            prize(level, s, winner, "the move contest")
            Sanctuaries.data(level).setDirty()
        }
    }

    /** For the self test and the command: starts a size contest now (null when it can't: what's missing). */
    fun startSize(level: ServerLevel, s: Sanctuary, players: List<ServerPlayer>): String? {
        if (running.containsKey(s.id)) return "A contest is already on."
        val rt = Residents.runtimeOrNull(s.id) ?: return "Nobody is out."
        val now = level.gameTime
        val free = rt.live.values.filter { !it.leaving && !it.cave && !it.napping && !it.flyer && it.followParents == null && now >= it.busyUntil }
        val sizes = com.rickygamer28.sanctuary.compat.SizeMods
        val group = free.sortedBy { sizes.scaleOf(it.pokemon) }.let { (it.take(3) + it.takeLast(3)).distinct() }
        if (group.size < 2) return "Not enough residents are free."
        start(level, s, Contest(group.map { it.pokemonId }, now, size = true), group, now, true)
        return null
    }

    fun running(s: Sanctuary) = running.containsKey(s.id)
}
