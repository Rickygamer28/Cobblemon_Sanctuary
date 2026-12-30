package com.rickygamer28.sanctuary.compat

import com.cobblemon.mod.common.entity.pokemon.PokemonEntity
import com.cobblemon.mod.common.pokemon.Pokemon
import com.rickygamer28.sanctuary.CobblemonSanctuary
import com.rickygamer28.sanctuary.Sanctuaries
import com.rickygamer28.sanctuary.data.Sanctuary
import com.rickygamer28.sanctuary.life.Effects
import com.rickygamer28.sanctuary.life.LiveResident
import com.rickygamer28.sanctuary.life.Residents
import com.rickygamer28.sanctuary.life.SanctuaryRuntime
import com.rickygamer28.sanctuary.life.Scenes
import com.rickygamer28.sanctuary.world.TownBuildings
import com.rickygamer28.sanctuary.Platform
import net.minecraft.ChatFormatting
import net.minecraft.core.BlockPos
import net.minecraft.core.particles.ParticleTypes
import net.minecraft.network.chat.Component
import net.minecraft.server.level.ServerLevel
import net.minecraft.server.level.ServerPlayer
import net.minecraft.sounds.SoundEvents
import net.minecraft.sounds.SoundSource
import java.lang.reflect.Method
import java.util.UUID

/**
 * Cobblemon: Shadowed Hearts. A Shadow Pokémon's heart is closed (its Heart Gauge full); it opens as the Pokémon is
 * cared for, and once it's open the Pokémon can be purified (at a Relic Stone or a Purification Chamber). In the valley
 * (when its owner leaves "Shadow hearts" on):
 *  - a shadow resident's heart slowly opens just living here, faster near the town's Relic Shrine, and petting,
 *    playing with and feeding it count as care;
 *  - shadow residents keep to themselves (no play-fights, no eggs), and now and then a friend comes over to comfort one;
 *  - the Relic Shrine is a town building with a real Relic Stone in it;
 *  - when a resident is purified, the valley celebrates (a light show, the log, a message), and the Dex marks it.
 * Its own amounts decide how much each step opens a heart (as in its Purification Chamber); read by reflection, so
 * nothing is needed without it, and a version that doesn't fit just leaves the valley as it is.
 */
object ShadowedHearts {
    const val SHADOW = "shadowedhearts:shadow"
    const val RELIC_STONE = "shadowedhearts:relic_stone"

    val present: Boolean by lazy { runCatching { Platform.current.isModLoaded("shadowedhearts") }.getOrDefault(false) }

    private class Api {
        val util: Class<*> = Class.forName("com.jayemceekay.shadowedhearts.common.shadow.ShadowAspectUtil")
        val service: Class<*> = Class.forName("com.jayemceekay.shadowedhearts.common.shadow.ShadowService")
        val deltas: Class<*> = Class.forName("com.jayemceekay.shadowedhearts.common.heart.HeartGaugeDeltas")
        val eventType: Class<*> = Class.forName("com.jayemceekay.shadowedhearts.common.heart.HeartGaugeDeltas\$EventType")
        val hasShadow: Method = util.getMethod("hasShadowAspect", Pokemon::class.java)
        val value: Method = util.getMethod("getHeartGaugeValue", Pokemon::class.java)
        val percent: Method = util.getMethod("getHeartGaugePercent", Pokemon::class.java)
        val ready: Method = util.getMethod("isReadyForPurification", Pokemon::class.java)
        val setGauge: Method = service.getMethod("setHeartGauge", Pokemon::class.java, PokemonEntity::class.java, Int::class.javaPrimitiveType)
        val setShadow: Method = service.getMethod("setShadow", Pokemon::class.java, PokemonEntity::class.java, Boolean::class.javaPrimitiveType)
        val purify: Method = service.getMethod("fullyPurify", Pokemon::class.java, PokemonEntity::class.java)
        val delta: Method = deltas.getMethod("getDelta", Pokemon::class.java, eventType)
        val chamber: Any = eventType.getField("CHAMBER").get(null)
    }

    private val api: Api? by lazy {
        if (!present) null else try { Api() } catch (e: Throwable) {
            CobblemonSanctuary.LOGGER.warn("Shadowed Hearts is here, but not a version the sanctuary knows: {}", e.toString()); null
        }
    }

    fun isShadow(pk: Pokemon): Boolean {
        if (!present) return false
        val a = api
        if (a != null) runCatching { return a.hasShadow.invoke(null, pk) as Boolean }
        return SHADOW in pk.aspects || SHADOW in pk.forcedAspects
    }

    /** How open its heart is, 0 (closed) to 100 (ready to purify); null if it isn't a Shadow Pokémon. */
    fun opened(pk: Pokemon): Int? {
        if (!isShadow(pk)) return null
        val a = api ?: return null
        return runCatching {
            if (a.ready.invoke(null, pk) as Boolean) 100 else (100 - (a.percent.invoke(null, pk) as Int)).coerceIn(0, 99)
        }.getOrNull()
    }

    /** Its Heart Gauge's raw value (what's still closed; for the self test). */
    fun gaugeValue(pk: Pokemon): Int? = api?.let { a -> runCatching { a.value.invoke(null, pk) as Int }.getOrNull() }

    /**
     * Opens its heart a little: [steps] times what one step in Shadowed Hearts' Purification Chamber does for it (its
     * own amounts, by nature). It stops at open: purifying is still for its trainer to do, at a Relic Stone.
     */
    private fun soothe(pk: Pokemon, e: PokemonEntity?, steps: Int): Boolean {
        val a = api ?: return false
        return runCatching {
            if (a.ready.invoke(null, pk) as Boolean) return false
            val v = a.value.invoke(null, pk) as Int
            if (v <= 0) return false
            val d = kotlin.math.abs(a.delta.invoke(null, pk, a.chamber) as Int).coerceAtLeast(1)
            a.setGauge.invoke(null, pk, e, (v - d * steps).coerceAtLeast(0))
            true
        }.onFailure { CobblemonSanctuary.LOGGER.debug("Shadowed Hearts gauge: {}", it.toString()) }.getOrDefault(false)
    }

    /** For the self test: makes [pk] a Shadow Pokémon, or purifies it. */
    fun testSetShadow(pk: Pokemon, shadow: Boolean): Boolean {
        val a = api ?: return false
        return runCatching { if (shadow) a.setShadow.invoke(null, pk, pk.entity, true) else a.purify.invoke(null, pk, pk.entity); true }
            .onFailure { CobblemonSanctuary.LOGGER.warn("Shadowed Hearts test: {}", it.toString()) }.getOrDefault(false)
    }

    /** For the self test: opens its heart [steps] chamber steps. */
    fun testSoothe(pk: Pokemon, steps: Int) = soothe(pk, pk.entity, steps)

    private fun on(s: Sanctuary) = present && runCatching { com.rickygamer28.sanctuary.SanctuaryConfig.shadowHearts.get() }.getOrDefault(true) && s.on("shadows")

    /** When each Shadow Pokémon was last cared for (care opens a heart once every few minutes, not with every click). */
    private val caredAt = java.util.concurrent.ConcurrentHashMap<UUID, Long>()
    private const val CARE_WAIT = 20L * 60 * 3

    /**
     * Petting, playing with or feeding a shadow resident: its heart opens a little (one step of Shadowed Hearts'
     * Purification Chamber, by its own amounts), once every three minutes at most.
     */
    fun cared(s: Sanctuary, player: ServerPlayer, pk: Pokemon, e: PokemonEntity?, amount: Int) {
        if (!on(s) || !isShadow(pk)) return
        val now = player.server.tickCount.toLong()
        if (now - (caredAt[pk.uuid] ?: Long.MIN_VALUE / 2) < CARE_WAIT) return
        if (!soothe(pk, e, 1)) return
        caredAt[pk.uuid] = now
        if (caredAt.size > 2000) caredAt.entries.removeIf { now - it.value > CARE_WAIT }
        if (e != null && !e.isRemoved) (e.level() as? ServerLevel)?.sendParticles(ParticleTypes.END_ROD, e.x, e.y + e.bbHeight * 0.7, e.z, 4, 0.3, 0.3, 0.3, 0.02)
    }

    /** May this resident play-fight, start a family, or join the others' games (shadows keep to themselves)? */
    fun keepsApart(s: Sanctuary, pk: Pokemon) = on(s) && isShadow(pk)

    /** Is the Relic Shrine for this valley (Shadowed Hearts is here and its owner and the server have Shadow hearts on)? */
    fun shrineOn(s: Sanctuary) = on(s)

    /** Where the Relic Shrine stands, if it's built. */
    fun shrine(s: Sanctuary): BlockPos? = s.landmarks[TownBuildings.PREFIX + "relic"]?.takeIf { it != com.rickygamer28.sanctuary.world.Landmarks.NONE }?.let { BlockPos.of(it) }

    /** Shadow Pokémon seen lately in a sanctuary (residents, and in members' parties there) -> that sanctuary. */
    private val seenShadow = java.util.concurrent.ConcurrentHashMap<UUID, UUID>()
    /** Purifications already celebrated (so the same one isn't twice). */
    private val celebrated = java.util.concurrent.ConcurrentHashMap<UUID, Long>()

    /** Called every second for each sanctuary. */
    fun tick(level: ServerLevel, s: Sanctuary, rt: SanctuaryRuntime, now: Long) {
        if (!present) return
        if ((now / 20L + (s.id.hashCode() and 15)) % 15L != 0L) return
        // each shadow here is noted; a resident noted before that isn't one any more was purified (its PC, a chamber…)
        for (e in rt.roster) {
            val pk = e.pokemon
            if (isShadow(pk)) { seenShadow[pk.uuid] = s.id; continue }
            if (seenShadow[pk.uuid] == s.id) stateChanged(pk)
        }
        for (p in level.players()) {
            if (!s.isMember(p.uuid) || Sanctuaries.at(level, p.blockPosition())?.id != s.id) continue
            runCatching { com.cobblemon.mod.common.Cobblemon.storage.getParty(p as ServerPlayer).forEach { if (isShadow(it)) seenShadow[it.uuid] = s.id } }
        }
        if (seenShadow.size > 4000) seenShadow.clear()
        if (!on(s)) return
        val shrine = shrine(s)
        // (the shrine's Relic Stone: back on its plinth if someone took it)
        if (shrine != null && level.hasChunk(shrine.x shr 4, shrine.z shr 4)) {
            val top = shrine.above()
            val stone = net.minecraft.core.registries.BuiltInRegistries.BLOCK.get(net.minecraft.resources.ResourceLocation.parse(RELIC_STONE))
            if (stone != net.minecraft.world.level.block.Blocks.AIR && level.getBlockState(shrine).`is`(net.minecraft.world.level.block.Blocks.CHISELED_DEEPSLATE) && level.getBlockState(top).isAir)
                level.setBlock(top, stone.defaultBlockState(), net.minecraft.world.level.block.Block.UPDATE_ALL)
        }
        // hearts open slowly living here (a chamber step every six minutes or so: a heart opens in about two hours),
        // twice as fast near the Relic Shrine
        for (r in rt.live.values) {
            val pk = r.pokemon
            if (!isShadow(pk) || r.entity.isRemoved) continue
            val near = shrine != null && r.entity.blockPosition().distSqr(shrine) < 24.0 * 24.0
            if (level.random.nextInt(if (near) 12 else 24) == 0) soothe(pk, r.entity, 1)
            if (near && level.random.nextInt(3) == 0)
                level.sendParticles(ParticleTypes.END_ROD, r.entity.x, r.entity.y + r.entity.bbHeight * 0.6, r.entity.z, 2, 0.3, 0.3, 0.3, 0.01)
        }
        // now and then a friend comes over to comfort one
        if (level.random.nextInt(8) == 0) comfort(level, s, rt, now)
    }

    private fun comfort(level: ServerLevel, s: Sanctuary, rt: SanctuaryRuntime, now: Long) {
        val lonely = rt.live.values.filter { isShadow(it.pokemon) && !it.entity.isRemoved && now >= it.busyUntil && !it.napping }.randomOrNull() ?: return
        val friend = rt.live.values.filter {
            it !== lonely && !isShadow(it.pokemon) && !it.entity.isRemoved && now >= it.busyUntil && !it.napping &&
                it.entity.distanceToSqr(lonely.entity) < 20.0 * 20.0 && s.relation(it.pokemonId, lonely.pokemonId) >= 20
        }.maxByOrNull { s.relation(it.pokemonId, lonely.pokemonId) } ?: return
        Scenes.start(level, s, rt, friend, lonely, Scenes.Kind.NUZZLE, now)
        soothe(lonely.pokemon, lonely.entity, 1)
        if (level.random.nextInt(4) == 0)
            s.logEvent("${friend.pokemon.getDisplayName(false).string} comforted ${lonely.pokemon.getDisplayName(false).string}, whose heart is still closed.")
    }

    /**
     * A Pokémon stopped being a Shadow Pokémon (Shadowed Hearts says so, or a resident is found changed). If it was one
     * of a sanctuary's, the valley celebrates (when its owner has Shadow hearts on), the log tells of it and the Dex marks it.
     */
    @JvmOverloads
    fun stateChanged(pk: Pokemon, test: Boolean = false) {
        if (isShadow(pk)) return
        val sid = seenShadow.remove(pk.uuid) ?: return
        val server = com.rickygamer28.sanctuary.CobblemonSanctuary.server ?: return
        val level = runCatching { com.rickygamer28.sanctuary.SanctuaryDimension.level(server) }.getOrNull() ?: return
        val s = Sanctuaries.data(level).sanctuaries[sid] ?: return
        // (only one purified here: a resident, or one in its trainer's party while they're in this sanctuary)
        val trainer = pk.getOwnerUUID()?.let { server.playerList.getPlayer(it) }
        val resident = Residents.runtimeOrNull(s.id)?.roster?.any { it.pokemon.uuid == pk.uuid } == true
        val withTrainer = trainer != null && trainer.level() === level && Sanctuaries.at(level, trainer.blockPosition())?.id == s.id
        if (!resident && !withTrainer && !test) return
        val now = level.gameTime
        if ((celebrated[pk.uuid] ?: Long.MIN_VALUE) > now - 20L * 60) return
        celebrated[pk.uuid] = now
        if (celebrated.size > 500) celebrated.entries.removeIf { it.value < now - 20L * 600 }
        s.dexPurified += pk.species.resourceIdentifier.toString()
        val name = pk.getDisplayName(false).string
        s.logEvent("$name's heart opened and it was purified!")
        Sanctuaries.data(level).setDirty()
        if (!on(s)) return
        // the light show where it is: out in the valley, or beside its trainer (at the Relic Shrine, say)
        val owner = trainer
        val entity = Residents.runtimeOrNull(s.id)?.live?.get(pk.uuid)?.entity?.takeIf { !it.isRemoved }
            ?: pk.entity?.takeIf { !it.isRemoved && it.level() === level }
        if (entity != null) lightShow(level, entity)
        else if (owner != null && owner.level() === level && Sanctuaries.at(level, owner.blockPosition())?.id == s.id) lightShowAt(level, owner.x, owner.y, owner.z, -1, 1.0)
        val msg = Component.literal("✦ $name's heart opened: it was purified in your sanctuary!").withStyle(ChatFormatting.LIGHT_PURPLE)
        for (p in server.playerList.players) if (p.uuid == pk.getOwnerUUID() || s.isMember(p.uuid) && Sanctuaries.at(level, p.blockPosition())?.id == s.id) p.sendSystemMessage(msg)
    }

    /** Light spiralling up round it, a ring opening on the ground, a flash and a column of light (drawn by the client), and a chime. */
    fun lightShow(level: ServerLevel, e: PokemonEntity) {
        lightShowAt(level, e.x, e.y, e.z, e.id, e.bbHeight.toDouble())
        Effects.happy(e); Effects.hearts(e)
    }

    private fun lightShowAt(level: ServerLevel, x: Double, y: Double, z: Double, id: Int, h: Double) {
        val pos = BlockPos.containing(x, y, z)
        level.playSound(null, pos, SoundEvents.AMETHYST_BLOCK_RESONATE, SoundSource.NEUTRAL, 1.5f, 1.3f)
        level.playSound(null, pos, SoundEvents.PLAYER_LEVELUP, SoundSource.NEUTRAL, 0.8f, 1.6f)
        com.rickygamer28.sanctuary.life.Spectacles.fx(com.rickygamer28.sanctuary.life.Spectacles.viewers(level, net.minecraft.world.phys.Vec3(x, y, z), 128.0),
            com.rickygamer28.sanctuary.life.Spectacles.tag("purify") {
                putInt("id", id); putDouble("x", x); putDouble("y", y); putDouble("z", z); putDouble("h", h); putLong("start", level.gameTime)
            })
        level.sendParticles(ParticleTypes.TOTEM_OF_UNDYING, x, y + h / 2, z, 30, 0.5, 0.8, 0.5, 0.3)
    }

    /** For the resident page: its heart, if it's a shadow ("" otherwise). */
    fun status(pk: Pokemon): String {
        val o = opened(pk) ?: return ""
        return if (o >= 100) "Shadow Pokémon: its heart is open (it can be purified at a Relic Stone)" else "Shadow Pokémon: its heart is $o% open"
    }

    /** For the self test. */
    fun ready(): Boolean = api != null

    /** For the self test: [pk] was a shadow of [s]'s (as if seen there), and now it isn't: what follows. */
    fun testPurified(s: Sanctuary, pk: Pokemon) { seenShadow[pk.uuid] = s.id; celebrated.remove(pk.uuid); stateChanged(pk, test = true) }
}
