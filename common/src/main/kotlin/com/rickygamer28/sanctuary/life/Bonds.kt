package com.rickygamer28.sanctuary.life

import com.rickygamer28.sanctuary.SanctuaryConfig
import com.rickygamer28.sanctuary.data.Sanctuary
import net.minecraft.core.BlockPos
import net.minecraft.server.level.ServerLevel
import net.minecraft.server.level.ServerPlayer
import java.util.UUID

/**
 * How residents grow close: they go and find the Pokémon they already like (so acquaintances meet again instead of
 * never crossing paths), friends roam together as companions for a while, close friends who could start a family
 * go on dates, and trainers can introduce two residents.
 */
object Bonds {
    /** Liked enough to go looking for each other. */
    private const val SEEK_MIN = 8
    /** Friends (become companions). */
    private const val FRIENDS = 40
    /** Close enough to go on dates. */
    private const val DATE_MIN = 45

    /** Two residents walking over to meet: a date, or an introduction a trainer asked for. */
    private class MeetUp(val a: UUID, val b: UUID, val until: Long, val intro: Boolean)
    private val meetUps = HashMap<UUID, MutableList<MeetUp>>()
    /** Pairs whose next nuzzle is a date's (a better chance of an egg), until when. */
    private val dateNuzzles = HashMap<String, Long>()

    private fun free(r: LiveResident, now: Long) = !r.leaving && !r.cave && !r.napping && r.napSpot == null && r.snackSpot == null &&
        r.followParents == null && !r.migrating && !r.swimmer && r.visitZone == null && now >= r.busyUntil && !r.entity.isRemoved && r.greetPlayer == null

    /** A companion that follows (it doesn't pick walks of its own while it's with its friend). */
    fun follows(r: LiveResident) = r.companion != null && !r.leads

    private var warned = false

    fun tick(level: ServerLevel, s: Sanctuary, rt: SanctuaryRuntime, now: Long) {
        try { tickInner(level, s, rt, now) } catch (e: Exception) {
            if (!warned) { warned = true; com.rickygamer28.sanctuary.CobblemonSanctuary.LOGGER.warn("Bonds tick failed (the rest of the sanctuary carries on)", e) }
        }
    }

    private fun tickInner(level: ServerLevel, s: Sanctuary, rt: SanctuaryRuntime, now: Long) {
        if (rt.live.size < 2) return
        val list = meetUps.getOrPut(s.id) { ArrayList() }
        meetUpsTick(level, s, rt, now, list)
        companionsTick(level, s, rt, now)
        val sec = now / 20L
        if (sec % 3L == 0L) seek(level, s, rt, now)
        if (sec % 10L == 0L) pairCompanions(level, s, rt, now)
        if (sec % 20L == 0L) startDate(level, s, rt, now, list)
        if (sec % 60L == 0L) dateNuzzles.values.removeIf { it < now }
    }

    // ---------------------------------------------------------------- 1. going to find a Pokémon it likes

    private fun seek(level: ServerLevel, s: Sanctuary, rt: SanctuaryRuntime, now: Long) {
        val all = rt.live.values.toList()
        val seekers = all.filter { free(it, now) && it.companion == null }.shuffled().take((all.size / 40).coerceIn(1, 12))
        for (a in seekers) {
            if (level.random.nextInt(2) != 0) continue
            val b = all.filter {
                it !== a && free(it, now) && it.entity.distanceToSqr(a.entity) in 36.0..(48.0 * 48.0) && s.relation(a.pokemonId, it.pokemonId) >= SEEK_MIN
            }.maxByOrNull { s.relation(a.pokemonId, it.pokemonId) + level.random.nextInt(20) } ?: continue
            Residents.walkTo(a.entity, near(level, b.entity.blockPosition(), 2), 0.4f, 1)
            a.busyUntil = now + 20L * 12 // on its way: not distracted by anything else for a moment
            // when they get there, they meet soon
            a.nextMeetAt = minOf(a.nextMeetAt, now + 20L * 12)
            b.nextMeetAt = minOf(b.nextMeetAt, now + 20L * 12)
        }
    }

    // ---------------------------------------------------------------- 2. companions

    private fun pairCompanions(level: ServerLevel, s: Sanctuary, rt: SanctuaryRuntime, now: Long) {
        val all = rt.live.values.toList()
        for (a in all.filter { free(it, now) && it.companion == null }.shuffled().take(4)) {
            val b = all.filter {
                it !== a && it.companion == null && free(it, now) && it.entity.distanceToSqr(a.entity) < 40.0 * 40.0 &&
                    s.relation(a.pokemonId, it.pokemonId) >= FRIENDS
            }.maxByOrNull { s.relation(a.pokemonId, it.pokemonId) } ?: continue
            val until = now + 20L * (120 + level.random.nextInt(240))
            a.companion = b.pokemonId; a.leads = true; a.companionUntil = until
            b.companion = a.pokemonId; b.leads = false; b.companionUntil = until
            Residents.walkTo(b.entity, near(level, a.entity.blockPosition(), 2), 0.45f, 1)
            if (level.random.nextInt(3) == 0) s.logEvent("${a.name} and ${b.name} are spending time together.")
        }
    }

    private fun companionsTick(level: ServerLevel, s: Sanctuary, rt: SanctuaryRuntime, now: Long) {
        for (r in rt.live.values) {
            val id = r.companion ?: continue
            val other = rt.live[id]
            if (other == null || other.companion != r.pokemonId || now > r.companionUntil || r.leaving || other.leaving || r.cave != other.cave) {
                r.companion = null; r.leads = false
                if (other?.companion == r.pokemonId) { other.companion = null; other.leads = false }
                continue
            }
            if (r.leads || now < r.busyUntil || r.napping || r.napSpot != null) continue
            // the follower keeps near its friend
            if (r.entity.distanceToSqr(other.entity) > 5.0 * 5.0 && (now / 20L) % 2L == 0L)
                Residents.walkTo(r.entity, near(level, other.entity.blockPosition(), 2), if (r.entity.distanceToSqr(other.entity) > 20.0 * 20.0) 0.55f else 0.4f, 1)
            // being together, they get closer now and then
            if ((now / 20L) % 45L == 0L) s.addRelation(r.pokemonId, id, 1)
        }
    }

    // ---------------------------------------------------------------- 3. dates

    private fun startDate(level: ServerLevel, s: Sanctuary, rt: SanctuaryRuntime, now: Long, list: MutableList<MeetUp>) {
        if (!SanctuaryConfig.eggsEnabled.get() || !s.on("eggs") || s.eggs.size >= SanctuaryConfig.maxEggs.get() || list.count { !it.intro } >= 3) return
        val all = rt.live.values.toList()
        val cooldown = SanctuaryConfig.eggCooldownMinutes.get() * 1200L
        // (not with a Pokémon its trainer keeps from having eggs)
        fun mayDate(r: LiveResident) = free(r, now) && s.residents[r.pokemonId]?.noFamily != true
        for (a in all.filter { mayDate(it) }.shuffled().take(30)) {
            val b = all.filter {
                it !== a && mayDate(it) && it.entity.distanceToSqr(a.entity) < 96.0 * 96.0 && s.relation(a.pokemonId, it.pokemonId) >= DATE_MIN &&
                    (s.mates[Sanctuary.key(a.pokemonId, it.pokemonId)]?.let { last -> now - last >= cooldown } ?: true) &&
                    runCatching { Families.canBreed(a.pokemon, it.pokemon) }.getOrDefault(false)
            }.maxByOrNull { s.relation(a.pokemonId, it.pokemonId) } ?: continue
            begin(level, rt, a, b, now, list, intro = false)
            if (level.random.nextInt(3) == 0) s.logEvent("${a.name} and ${b.name} went on a date.")
            return
        }
    }

    /** A date's nuzzle: a better chance of an egg (asked by [Families.afterNuzzle]). */
    fun dateBonus(s: Sanctuary, a: UUID, b: UUID, now: Long): Boolean {
        val until = dateNuzzles.remove("${s.id}|${Sanctuary.key(a, b)}") ?: return false
        return until >= now
    }

    // ---------------------------------------------------------------- 6. introductions

    /** A trainer introduces two residents: they walk over to each other and meet, and get off to a good start. */
    fun introduce(level: ServerLevel, s: Sanctuary, rt: SanctuaryRuntime, a: LiveResident, b: LiveResident, now: Long): String? {
        if (a.leaving || b.leaving) return "One of them is heading off to rest."
        if (a.entity.distanceToSqr(b.entity) > 96.0 * 96.0) return "They're too far apart to meet up."
        val list = meetUps.getOrPut(s.id) { ArrayList() }
        if (list.any { it.a == a.pokemonId || it.b == a.pokemonId || it.a == b.pokemonId || it.b == b.pokemonId }) return "One of them is already on its way to meet someone."
        begin(level, rt, a, b, now, list, intro = true)
        return null
    }

    /** Candidates to introduce a resident to: residents out near it (those who could start a family with it first). */
    fun candidates(s: Sanctuary, rt: SanctuaryRuntime, id: UUID): List<Pair<LiveResident, Boolean>> {
        val me = rt.live[id] ?: return emptyList()
        return rt.live.values.filter { it !== me && !it.leaving && !it.entity.isRemoved && it.entity.distanceToSqr(me.entity) < 64.0 * 64.0 }
            .map { it to runCatching { Families.canBreed(me.pokemon, it.pokemon) }.getOrDefault(false) }
            .sortedWith(compareByDescending<Pair<LiveResident, Boolean>> { it.second }.thenByDescending { s.relation(id, it.first.pokemonId) }
                .thenBy { it.first.entity.distanceToSqr(me.entity) })
            .take(16)
    }

    // ---------------------------------------------------------------- meeting up

    private fun begin(level: ServerLevel, rt: SanctuaryRuntime, a: LiveResident, b: LiveResident, now: Long, list: MutableList<MeetUp>, intro: Boolean) {
        val until = now + 20L * 60
        list += MeetUp(a.pokemonId, b.pokemonId, until, intro)
        val mid = BlockPos(((a.entity.x + b.entity.x) / 2).toInt(), a.entity.blockY, ((a.entity.z + b.entity.z) / 2).toInt())
        for (r in listOf(a, b)) {
            r.busyUntil = until
            r.waypoints.clear()
            r.napSpot = null; r.snackSpot = null; r.propSpot = null
            Residents.walkTo(r.entity, near(level, mid, 1), 0.45f, 1)
        }
        Effects.happy(a.entity)
    }

    private fun meetUpsTick(level: ServerLevel, s: Sanctuary, rt: SanctuaryRuntime, now: Long, list: MutableList<MeetUp>) {
        val it = list.iterator()
        while (it.hasNext()) {
            val m = it.next()
            val a = rt.live[m.a]
            val b = rt.live[m.b]
            if (a == null || b == null || a.leaving || b.leaving || now > m.until) {
                a?.let { r -> if (r.busyUntil == m.until) r.busyUntil = now }
                b?.let { r -> if (r.busyUntil == m.until) r.busyUntil = now }
                it.remove(); continue
            }
            if (a.entity.distanceToSqr(b.entity) > 3.2 * 3.2) {
                if ((now / 20L) % 3L == 0L) {
                    Residents.walkTo(a.entity, near(level, b.entity.blockPosition(), 1), 0.45f, 1)
                    Residents.walkTo(b.entity, near(level, a.entity.blockPosition(), 1), 0.45f, 1)
                }
                continue
            }
            it.remove()
            a.busyUntil = now; b.busyUntil = now
            // a good start: an introduction's bonus, or a date's
            s.addRelation(m.a, m.b, if (m.intro) 6 else 3)
            Effects.hearts(a.entity); Effects.hearts(b.entity)
            val rel = s.relation(m.a, m.b)
            if (!m.intro) dateNuzzles["${s.id}|${Sanctuary.key(m.a, m.b)}"] = now + 20L * 10
            Scenes.start(level, s, rt, a, b, if (rel >= FRIENDS) Scenes.Kind.NUZZLE else Scenes.Kind.GREET, now)
        }
    }

    private fun near(level: ServerLevel, p: BlockPos, r: Int): BlockPos {
        val x = p.x + level.random.nextInt(r * 2 + 1) - r
        val z = p.z + level.random.nextInt(r * 2 + 1) - r
        return if (level.hasChunk(x shr 4, z shr 4)) Residents.surface(level, x, z) else p
    }
}
