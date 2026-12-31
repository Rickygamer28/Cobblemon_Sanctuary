package com.rickygamer28.sanctuary.compat

import com.gitlab.srcmc.rctmod.api.RCTMod
import com.gitlab.srcmc.rctmod.api.data.sync.PlayerState
import com.gitlab.srcmc.rctmod.api.utils.LevelUtils
import com.gitlab.srcmc.rctmod.world.entities.TrainerMob
import com.rickygamer28.sanctuary.CobblemonSanctuary
import com.rickygamer28.sanctuary.Platform
import com.rickygamer28.sanctuary.Sanctuaries
import com.rickygamer28.sanctuary.SanctuaryConfig
import com.rickygamer28.sanctuary.data.Sanctuary
import com.rickygamer28.sanctuary.life.Residents
import net.minecraft.ChatFormatting
import net.minecraft.core.BlockPos
import net.minecraft.network.chat.Component
import net.minecraft.server.level.ServerLevel
import net.minecraft.server.level.ServerPlayer
import net.minecraft.world.entity.Entity
import java.util.UUID
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/**
 * Radical Cobblemon Trainers: now and then a trainer comes to visit the town while you're there, one picked the way
 * RCT picks the trainers it sends your way (your series, your level, who you can battle next), and stays a few
 * minutes for a battle. They come even with "No NPC trainers spawning" on: that only keeps out the ones that
 * wander in on their own.
 */
object TrainerVisits {
    val present: Boolean by lazy { runCatching { Platform.current.isModLoaded("rctmod") }.getOrDefault(false) }
    @Volatile private var broken = false

    /** True while a visiting trainer is being placed (so the setting that keeps trainers out lets it in). */
    @Volatile var placing = false
        private set

    /** Trainers turned away at the door, to be told to RCT next tick (so it stops counting them as spawned). */
    private val turnedAway = ArrayList<Entity>()

    class Visit(val mob: Entity, val name: String, var until: Long)
    private val visits = HashMap<UUID, Visit>()
    private val nextAt = HashMap<UUID, Long>()

    /** A visiting trainer's entity loaded again (its chunk was unloaded and loaded): true if its visit is still on. */
    fun rejoin(entity: Entity): Boolean {
        val visit = visits.values.firstOrNull { it.mob.uuid == entity.uuid } ?: return false
        visits.entries.first { it.value === visit }.let { (id, v) -> visits[id] = Visit(entity, v.name, v.until) }
        return true
    }

    /** An RCT trainer was kept out of a sanctuary: RCT still counts it, so it's removed properly next tick. */
    fun turnedAway(entity: Entity) { synchronized(turnedAway) { turnedAway += entity } }

    /** Called every server tick. */
    fun serverTick() {
        if (turnedAway.isEmpty()) return
        val list = synchronized(turnedAway) { turnedAway.toList().also { turnedAway.clear() } }
        // their own remove() takes them off RCT's books (the per-player count, a trainer association's target)
        for (e in list) runCatching { if (!e.isRemoved) e.remove(Entity.RemovalReason.DISCARDED) }
    }

    /** Called every second for every sanctuary. */
    fun tick(level: ServerLevel, s: Sanctuary, now: Long, players: List<ServerPlayer>) {
        if (!present || broken) return
        try {
            tickVisit(level, s, now)
        } catch (e: Throwable) {
            broken = true
            CobblemonSanctuary.LOGGER.warn("Trainer visits (Radical Cobblemon Trainers) are off: {}", e.toString())
        }
    }

    private fun tickVisit(level: ServerLevel, s: Sanctuary, now: Long) {
        val visit = visits[s.id]
        if (visit != null) {
            val gone = visit.mob.isRemoved
            if (!gone && now > visit.until && RctBridge.inBattle(visit.mob)) visit.until = now + 600
            if (gone || now > visit.until || !SanctuaryConfig.trainerVisits.get() || !s.on("trainers")) {
                visits.remove(s.id)
                if (!gone) visit.mob.discard()
                s.logEvent("${visit.name} left the town.")
            }
            return
        }
        if (!SanctuaryConfig.trainerVisits.get() || !s.on("trainers")) return
        val every = (24000.0 / SanctuaryConfig.trainerVisitsPerDay.get().coerceAtLeast(0.1)).toLong()
        val due = nextAt.getOrPut(s.id) { now + every / 2 }
        if (now < due) return
        // someone has to be in the town to meet them
        val hub = s.size.hubRadius + 16.0
        val inTown = level.players().filter { s.isMember(it.uuid) && it.distanceToSqr(s.center.x + 0.5, it.y, s.center.z + 0.5) < hub * hub && !it.isSpectator }
        if (inTown.isEmpty()) return
        nextAt[s.id] = now + every
        val player = inTown[level.random.nextInt(inTown.size)]
        val pos = spot(level, s) ?: return
        val mob = whilePlacing { RctBridge.visit(player, pos) } ?: return
        mob.addTag(TAG)
        val name = mob.displayName?.string ?: "A trainer"
        visits[s.id] = Visit(mob, name, now + SanctuaryConfig.trainerVisitMinutes.get() * 1200L)
        s.logEvent("$name came to visit the town.")
        for (p in level.players()) if (s.isMember(p.uuid) && p.distanceToSqr(s.center.x + 0.5, p.y, s.center.z + 0.5) < (s.size.radius + 64.0) * (s.size.radius + 64.0))
            p.sendSystemMessage(Component.literal("⚔ $name is visiting the town! Talk to them for a battle.").withStyle(ChatFormatting.GOLD))
    }

    const val TAG = "sanctuary_trainer_visit"

    /** For the self-test: RCT's trainers can be read. */
    fun selfCheck(): String = runCatching { "${RctBridge.trainerCount()} trainers known, visits ${if (broken) "off (failed)" else "ready"}" }.getOrElse { "failed: $it" }

    private inline fun <T> whilePlacing(f: () -> T): T {
        placing = true
        try { return f() } finally { placing = false }
    }

    /** In the Battle Arena's red box when it's up; otherwise open ground in the town, a little way from the middle. */
    private fun spot(level: ServerLevel, s: Sanctuary): BlockPos? {
        com.rickygamer28.sanctuary.world.ModBuildings.arenaSpot(level, s)?.let { p ->
            if (level.hasChunk(p.x shr 4, p.z shr 4) && level.getBlockState(p).isAir && level.getBlockState(p.above()).isAir) return p
        }
        val r = level.random
        repeat(16) {
            val a = r.nextDouble() * Math.PI * 2
            val d = 6 + r.nextDouble() * (s.size.hubRadius * 0.5)
            val x = s.center.x + (Math.cos(a) * d).toInt()
            val z = s.center.z + (Math.sin(a) * d).toInt()
            if (!level.hasChunk(x shr 4, z shr 4)) return@repeat
            val p = Residents.surface(level, x, z)
            if (level.getBlockState(p.below()).isAir || !level.getBlockState(p).isAir || !level.getBlockState(p.above()).isAir) return@repeat
            if (!level.getFluidState(p.below()).isEmpty) return@repeat
            return p
        }
        return null
    }

}

/** The part that uses RCT's own classes (only ever loaded when it's installed). */
private object RctBridge {
    fun trainerCount(): Long = RCTMod.getInstance().trainerManager.getAllData().count()

    fun inBattle(e: Entity): Boolean = (e as? TrainerMob)?.isInBattle == true

    /** A trainer for [player], the way RCT weighs them, placed at [pos]. */
    fun visit(player: ServerPlayer, pos: BlockPos): Entity? {
        val rct = RCTMod.getInstance()
        val tm = rct.trainerManager
        if (tm.isLoading || tm.isReloadRequired) return null
        val ps = PlayerState.get(player) ?: return null
        val cfg = rct.serverConfig
        // the server keeps RCT's trainers out of the Sanctuary dimension: no visits either
        if (cfg.dimensionBlacklist().contains(player.level().dimension().location().toString())) return null
        val playerLevel = min(ps.levelCap, tm.getPlayerLevel(player))
        if (playerLevel <= 0) return null
        val maxLevel = max(1, LevelUtils.maxLevel())
        val candidates = ArrayList<Pair<String, Double>>()
        for (e in tm.getAllData(ps.currentSeries).toList()) {
            val id = e.key
            val tmd = e.value
            if (!ps.canBattle(id)) continue
            val key = ps.isKeyTrainer(id)
            val maxDiff = if (key) cfg.maxLevelDiff() else min(cfg.maxLevelDiff(), max(4, cfg.maxLevelDiff() * playerLevel / maxLevel))
            val diff = abs(playerLevel - LevelUtils.trainerLevel(tmd))
            if (diff > maxDiff) continue
            val w = (maxDiff + 1 - diff) * tmd.spawnWeightFactor.toDouble() * (if (key) 4.0 else 1.0)
            if (w > 0) candidates += id to w
        }
        if (candidates.isEmpty()) return null
        var pick = player.random.nextDouble() * candidates.sumOf { it.second }
        var id = candidates.last().first
        for ((c, w) in candidates) { pick -= w; if (pick <= 0) { id = c; break } }
        // guaranteed, with no "origin" player (so it doesn't use up the player's own trainer spawns)
        val mob = rct.trainerSpawner.attemptSpawnFor(player, id, pos, true, true, true, 1.0, 1.0) ?: return null
        return mob
    }
}
