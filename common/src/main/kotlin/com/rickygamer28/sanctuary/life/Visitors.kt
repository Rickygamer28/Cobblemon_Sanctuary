package com.rickygamer28.sanctuary.life

import com.cobblemon.mod.common.Cobblemon
import com.cobblemon.mod.common.api.pokemon.PokemonSpecies
import com.cobblemon.mod.common.entity.pokemon.PokemonEntity
import com.cobblemon.mod.common.pokemon.Pokemon
import com.rickygamer28.sanctuary.Sanctuaries
import com.rickygamer28.sanctuary.SanctuaryConfig
import com.rickygamer28.sanctuary.data.Sanctuary
import com.rickygamer28.sanctuary.world.ZoneLayout
import net.minecraft.ChatFormatting
import net.minecraft.core.BlockPos
import net.minecraft.core.particles.ParticleTypes
import net.minecraft.nbt.CompoundTag
import net.minecraft.network.chat.Component
import net.minecraft.server.level.ServerLevel
import net.minecraft.server.level.ServerPlayer
import java.util.UUID

/** A wild Pokémon staying in the sanctuary for a day. */
class Visitor(val id: UUID, val pokemon: CompoundTag, val zone: String, val arrived: Long, var trust: Int = 0, var lastPet: Long = 0L, var need: String = "", val shiny: Boolean = false) {
    fun save(): CompoundTag = CompoundTag().also {
        it.putUUID("Id", id); it.put("Mon", pokemon); it.putString("Zone", zone); it.putLong("At", arrived); it.putInt("Trust", trust); it.putString("Need", need)
        it.putBoolean("Shiny", shiny)
    }

    companion object {
        fun load(t: CompoundTag) = Visitor(t.getUUID("Id"), t.getCompound("Mon"), t.getString("Zone"), t.getLong("At"), t.getInt("Trust"), need = t.getString("Need"),
            shiny = if (t.contains("Shiny")) t.getBoolean("Shiny") else t.getCompound("Mon").getBoolean("Shiny"))
    }
}

/**
 * Wild visitors: about once a day a Pokémon nobody owns wanders into the valley and stays a day in a habitat that
 * suits it. Pet it (with the Journal) and feed it a berry, and residents keep it company; once it trusts you,
 * ask it to stay and it moves into your PC. The higher the Valley Heart, the more often they come and the rarer
 * they can be (now and then a shiny, at the Golden Heart). Legendaries, mythicals, Ultra Beasts and paradox
 * Pokémon never visit.
 */
object Visitors {
    const val TAG = "sanctuary_visitor"
    private const val STAY = 24000L
    const val TRUST_TO_STAY = 60
    private val NEVER = setOf("legendary", "mythical", "ultra_beast", "paradox")

    /** The visitors' Pokémon out in the world right now. */
    private val out = HashMap<UUID, PokemonEntity>()
    private val nextAt = HashMap<UUID, Long>()

    fun isVisitor(e: PokemonEntity) = e.tags.contains(TAG)

    /** True while a visitor is being put in the world (an old one loaded back from a saved chunk isn't let in). */
    @Volatile var spawning = false
        private set

    /** Everyone left: the visitors go out of sight too (they come back out when someone's near again). */
    fun hideAll(s: Sanctuary) {
        for (v in s.visitors) out.remove(v.id)?.let { if (!it.isRemoved) it.discard() }
    }

    /** The visit [e] is out for, if it's one of [s]'s visitors. */
    fun find(s: Sanctuary, e: PokemonEntity): Visitor? = s.visitors.firstOrNull { out[it.id] === e }

    /** The visitors of [s] that are out now (for the PokéNav). */
    fun entities(s: Sanctuary): List<PokemonEntity> = s.visitors.mapNotNull { out[it.id] }

    private fun pokemonOf(level: ServerLevel, v: Visitor): Pokemon? = runCatching { Pokemon().loadFromNBT(level.registryAccess(), v.pokemon) }.getOrNull()

    /** Called every second for every sanctuary. */
    fun tick(level: ServerLevel, s: Sanctuary, rt: SanctuaryRuntime, now: Long, players: List<ServerPlayer>) {
        if (!SanctuaryConfig.visitorsEnabled.get() || !s.on("visitors")) return
        if ((now / 20L) % 5L != 0L) return
        // a visitor whose day is over goes; one that was caught is gone
        for (v in s.visitors.toList()) {
            val e = out[v.id]
            if (e != null && (e.isRemoved || e.pokemon.isPlayerOwned())) {
                out.remove(v.id)
                if (e.pokemon.isPlayerOwned()) { s.visitors.remove(v); s.logEvent("The visiting ${e.pokemon.getDisplayName(false).string} was caught."); continue }
            }
            if (now - v.arrived > stayOf(v)) {
                s.visitors.remove(v)
                out.remove(v.id)?.discard()
                s.logEvent("The visiting ${name(level, v)} left the valley.")
                Sanctuaries.data(level).setDirty()
            }
        }
        // someone new arrives
        val lv = Requests.level(s)
        val every = (STAY / (SanctuaryConfig.visitorsPerDay.get().coerceAtLeast(0.05) * (1.0 + lv / 4.0))).toLong()
        val due = nextAt.getOrPut(s.id) { now + every / 2 }
        if (now >= due && s.visitors.size < 3 && rt.roster.isNotEmpty()) {
            nextAt[s.id] = now + every
            arrive(level, s, rt, now)?.let { v ->
                s.visitors += v
                val n = name(level, v)
                s.logEvent("A wild $n is visiting the ${Residents.zoneName(v.zone)}!")
                if (v.shiny) announceShiny(level, s, v, n)
                else for (p in level.players()) if (s.isMember(p.uuid)) (p as? ServerPlayer)?.sendSystemMessage(
                    Component.literal("✦ A wild $n is visiting the ${Residents.zoneName(v.zone)}!" + when (v.need) {
                        "hungry" -> " It looks hungry: a berry would win it over."
                        "tired" -> " It looks tired: a bed in its habitat would help."
                        else -> " Befriend it and it might stay."
                    }).withStyle(ChatFormatting.AQUA))
                Sanctuaries.data(level).setDirty()
            }
        }
        // out when someone's near its habitat, kept close to it; residents nearby help it settle in
        for (v in s.visitors) {
            val anchor = ZoneLayout.anchor(s, v.zone) ?: continue
            val near = players.any { it.blockPosition().closerThan(BlockPos(anchor.first, it.blockY, anchor.second), 96.0) }
            val e = out[v.id]
            if (!near) { if (e != null) { e.discard(); out.remove(v.id) }; continue }
            if (e == null || e.isRemoved) { spawn(level, s, v, anchor)?.let { out[v.id] = it }; continue }
            // a shiny one sparkles, so it's easy to find
            if (v.shiny) level.sendParticles(net.minecraft.core.particles.ParticleTypes.END_ROD, e.x, e.y + e.bbHeight * 0.6, e.z, 8, e.bbWidth * 0.6, e.bbHeight * 0.4, e.bbWidth * 0.6, 0.02)
            if (e.distanceToSqr(anchor.first + 0.5, e.y, anchor.second + 0.5) > 28.0 * 28.0)
                Residents.walkTo(e, Residents.surface(level, anchor.first, anchor.second), 0.5f, 3)
            if (level.random.nextInt(3) == 0) level.sendParticles(ParticleTypes.END_ROD, e.x, e.y + e.bbHeight + 0.3, e.z, 2, 0.2, 0.1, 0.2, 0.0)
            // a tired visitor with a bed near it rests and settles in
            if (v.need == "tired") {
                if (level.random.nextInt(4) == 0) level.sendParticles(ParticleTypes.CLOUD, e.x, e.y + e.bbHeight + 0.2, e.z, 1, 0.1, 0.0, 0.1, 0.0)
                val bed = s.props.entries.any { (p, k) -> k.startsWith("player_bed") && BlockPos.of(p).distSqr(e.blockPosition()) < 16.0 * 16.0 }
                if (bed) {
                    v.need = ""; v.trust = (v.trust + 40).coerceAtMost(100)
                    level.sendParticles(ParticleTypes.HEART, e.x, e.y + e.bbHeight, e.z, 5, 0.3, 0.2, 0.3, 0.0)
                    for (p in players) if (p.distanceToSqr(e) < 48.0 * 48.0) p.displayClientMessage(Component.literal("The visiting ${e.pokemon.getDisplayName(false).string} found a bed and had a good rest. Trust: ${v.trust}/$TRUST_TO_STAY").withStyle(ChatFormatting.GREEN), true)
                }
            } else if (v.need == "hungry" && level.random.nextInt(4) == 0) level.sendParticles(ParticleTypes.SMOKE, e.x, e.y + e.bbHeight + 0.2, e.z, 1, 0.1, 0.0, 0.1, 0.0)
            val company = rt.live.values.count { it.entity.distanceToSqr(e) < 100.0 }
            if (company >= 2 && level.random.nextInt(4) == 0 && v.trust < 100) { v.trust++; Sanctuaries.data(level).setDirty() }
        }
    }

    /** The visitor board: who's visiting, where, how much they trust you, what they need and how long they stay. */
    fun board(level: ServerLevel, s: Sanctuary): net.minecraft.nbt.ListTag = net.minecraft.nbt.ListTag().also { l ->
        for (v in s.visitors) {
            val pk = pokemonOf(level, v) ?: continue
            l.add(CompoundTag().also { c ->
                c.putString("name", pk.getDisplayName(false).string + if (pk.shiny) " ✦" else "")
                c.putString("sp", pk.species.resourceIdentifier.toString())
                c.put("as", net.minecraft.nbt.ListTag().also { a -> pk.aspects.forEach { x -> a.add(net.minecraft.nbt.StringTag.valueOf(x)) } })
                c.putString("zone", v.zone)
                c.putInt("trust", v.trust)
                c.putString("need", v.need)
                c.putLong("left", ((stayOf(v) - (level.gameTime - v.arrived)) / 1200L).coerceAtLeast(0))
            })
        }
    }

    private fun name(level: ServerLevel, v: Visitor) = pokemonOf(level, v)?.getDisplayName(false)?.string ?: "Pokémon"

    /** Picks who comes: a Pokémon that suits an awake habitat, about as strong as the residents. */
    /** A visitor arrives right now in [zone] (the desert's mirage). */
    fun arriveNow(level: ServerLevel, s: Sanctuary, rt: SanctuaryRuntime, now: Long, zone: String): Boolean {
        if (s.visitors.size >= 4 || rt.roster.isEmpty()) return false
        val v = arrive(level, s, rt, now, zone) ?: return false
        s.visitors += v
        s.logEvent("A wild ${name(level, v)} appeared out of a mirage in the ${Residents.zoneName(zone)}!")
        if (v.shiny) announceShiny(level, s, v, name(level, v))
        Sanctuaries.data(level).setDirty()
        return true
    }

    private fun arrive(level: ServerLevel, s: Sanctuary, rt: SanctuaryRuntime, now: Long, only: String? = null): Visitor? {
        val r = level.random
        val lv = Requests.level(s)
        val awake = s.unlocked.filter { it in s.habitats && it != ZoneLayout.HUB && (only == null || it == only) }.toSet()
        if (awake.isEmpty()) return null
        val pool = runCatching { PokemonSpecies.implemented }.getOrDefault(emptyList()).filter { sp ->
            sp.labels.none { it in NEVER } && sp.types.any { t -> ZoneLayout.habitatOf(t.name.lowercase()) in awake }
        }
        if (pool.isEmpty()) return null
        // common ones come most; the Heart makes rarer ones likelier
        val flat = (lv / 20.0).coerceIn(0.0, 0.75)
        val weights = pool.map { Math.pow(it.catchRate.coerceAtLeast(3).toDouble(), 1.0 - flat) }
        var pick = r.nextDouble() * weights.sum()
        var sp = pool.last()
        for ((i, w) in weights.withIndex()) { pick -= w; if (pick <= 0) { sp = pool[i]; break } }
        val levels = rt.roster.map { it.pokemon.level }.sorted()
        val level0 = (levels[levels.size / 2] + r.nextInt(11) - 5).coerceIn(1, 100)
        val pk = runCatching { sp.create(level0) }.getOrNull() ?: return null
        if (rollShiny(level, s, pk, if (lv >= Requests.GOLDEN_LEVEL) 64f else 512f)) pk.shiny = true
        var zone = sp.types.mapNotNull { ZoneLayout.habitatOf(it.name.lowercase()) }.firstOrNull { it in awake } ?: return null
        // Project Fusion: now and then a wild fusion comes (another of the pool as its soul), to a habitat of its fused types
        val visitor = fusedVisitor(level, pk, pool, awake)?.also { (f, z) -> zone = z; f.shiny = pk.shiny }?.first ?: pk
        val tag = runCatching { visitor.saveToNBT(level.registryAccess(), CompoundTag()) }.getOrNull() ?: return null
        // some arrive hungry (a berry wins them over faster) or tired (a bed in their habitat helps)
        val need = when (r.nextInt(10)) { 0, 1, 2, 3 -> "hungry"; 4, 5 -> "tired"; else -> "" }
        return Visitor(UUID.randomUUID(), tag, zone, now, need = need, shiny = pk.shiny)
    }

    /** A wild fusion made of [body] and another of [pool], and the awake habitat it goes to (null: not this time). */
    private fun fusedVisitor(level: ServerLevel, body: Pokemon, pool: List<com.cobblemon.mod.common.pokemon.Species>, awake: Set<String>): Pair<Pokemon, String>? {
        val pf = com.rickygamer28.sanctuary.compat.ProjectFusionBridge
        if (!pf.present || !pf.wildFusionsOn(level.server)) return null
        val chance = runCatching { com.rickygamer28.sanctuary.SanctuaryConfig.fusionVisitorChance.get() }.getOrDefault(0.0)
        if (chance <= 0.0 || level.random.nextDouble() >= chance) return null
        return runCatching {
            val others = pool.filter { it != body.species }
            if (others.isEmpty()) return@runCatching null
            val head = others[level.random.nextInt(others.size)].create(body.level)
            val fused = pf.fuse(body, head) ?: return@runCatching null
            val zone = com.rickygamer28.sanctuary.world.TypeLogic.zoneTypes(fused).firstOrNull { it in awake }
                ?: fused.form.types.mapNotNull { ZoneLayout.habitatOf(it.name.lowercase()) }.firstOrNull { it in awake } ?: return@runCatching null
            fused to zone
        }.getOrNull()
    }

    /** Trust [player] earns: half as much again with the Sanctuary Charm. */
    private fun charmed(player: net.minecraft.world.entity.player.Player, gain: Int): Int =
        if (com.rickygamer28.sanctuary.compat.Charm.has(player)) (gain * 3 + 1) / 2 else gain

    /** How long [v] stays: a shiny one three times as long, so nobody misses it. */
    fun stayOf(v: Visitor): Long = if (v.shiny) STAY * 3 else STAY

    /**
     * Whether a visitor is shiny: 1 in [odds], with whatever shiny-boosting mods (shiny charms and the like) add
     * through Cobblemon's shiny chance event, for the owner (or a member who's online).
     */
    private fun rollShiny(level: ServerLevel, s: Sanctuary, pk: Pokemon, odds: Float): Boolean {
        val player = level.server.playerList.getPlayer(s.owner) ?: level.server.playerList.players.firstOrNull { s.isMember(it.uuid) }
        if (player != null) runCatching {
            val event = com.cobblemon.mod.common.api.events.pokemon.ShinyChanceCalculationEvent(odds, pk)
            com.cobblemon.mod.common.api.events.CobblemonEvents.SHINY_CHANCE_CALCULATION.post(event)
            // the event's result is the new "1 in N"; a mod can also just make it shiny
            return event.isShiny || level.random.nextFloat() < 1f / event.calculate(player).coerceAtLeast(1f)
        }
        return level.random.nextFloat() < 1f / odds
    }

    /** A shiny visitor: every member who's online hears about it, wherever they are. */
    private fun announceShiny(level: ServerLevel, s: Sanctuary, v: Visitor, name: String) {
        s.stat("shiny_visitors")
        val days = stayOf(v) / 24000L
        for (p in level.server.playerList.players) {
            if (!s.isMember(p.uuid)) continue
            p.sendSystemMessage(Component.literal("✨ A SHINY $name is visiting the ${Residents.zoneName(v.zone)} of ${s.ownerName}'s sanctuary! It stays $days days, so go and say hello.").withStyle(ChatFormatting.GOLD, ChatFormatting.BOLD))
            p.playNotifySound(net.minecraft.sounds.SoundEvents.PLAYER_LEVELUP, net.minecraft.sounds.SoundSource.PLAYERS, 0.8f, 1.6f)
        }
    }

    private fun spawn(level: ServerLevel, s: Sanctuary, v: Visitor, anchor: Pair<Int, Int>): PokemonEntity? {
        if (!level.hasChunk(anchor.first shr 4, anchor.second shr 4)) return null
        val pk = pokemonOf(level, v) ?: return null
        val pos = Residents.surface(level, anchor.first + level.random.nextInt(9) - 4, anchor.second + level.random.nextInt(9) - 4)
        val e = PokemonEntity(level, pk)
        e.addTag(TAG)
        e.setPersistenceRequired()
        e.moveTo(pos.x + 0.5, pos.y.toDouble(), pos.z + 0.5, level.random.nextFloat() * 360f, 0f)
        spawning = true
        try { return if (level.addFreshEntity(e)) e else null } finally { spawning = false }
    }

    /** Someone right-clicked a visitor: a berry feeds it, the Journal pets it (or asks it to stay, once it trusts you). */
    fun interact(player: ServerPlayer, e: PokemonEntity, hand: net.minecraft.world.item.ItemStack): Boolean {
        val journal = hand.`is`(com.rickygamer28.sanctuary.registry.ModContent.JOURNAL.get())
        val level = player.serverLevel()
        val s = Sanctuaries.at(level, e.blockPosition()) ?: return false
        val v = s.visitors.firstOrNull { out[it.id] === e } ?: return false
        if (!s.isMember(player.uuid)) return true
        val n = e.pokemon.getDisplayName(false).string
        val now = level.gameTime
        when {
            !journal && hand.`is`(net.minecraft.tags.TagKey.create(net.minecraft.core.registries.Registries.ITEM, net.minecraft.resources.ResourceLocation.fromNamespaceAndPath("cobblemon", "berries"))) -> {
                if (!player.isCreative) hand.shrink(1)
                v.trust = (v.trust + charmed(player, if (v.need == "hungry") 50 else 25)).coerceAtMost(100)
                if (v.need == "hungry") v.need = ""
                level.sendParticles(ParticleTypes.HAPPY_VILLAGER, e.x, e.y + e.bbHeight, e.z, 6, 0.3, 0.3, 0.3, 0.0)
                player.displayClientMessage(Component.literal("$n eats the berry happily. Trust: ${v.trust}/$TRUST_TO_STAY").withStyle(ChatFormatting.GREEN), true)
            }
            journal && v.trust >= TRUST_TO_STAY -> {
                val pc = runCatching { Cobblemon.storage.getPC(player) }.getOrNull()
                val pk = e.pokemon
                runCatching { pk.setOriginalTrainer(player.uuid) }
                if (pc == null || !pc.add(pk)) { player.displayClientMessage(Component.literal("Your PC has no room for $n.").withStyle(ChatFormatting.RED), true); return true }
                s.visitors.remove(v)
                out.remove(v.id)
                e.discard()
                s.logEvent("The visiting $n decided to stay! It now lives in ${player.gameProfile.name}'s PC.")
                s.stat("stayed")
                player.sendSystemMessage(Component.literal("✦ $n decided to stay with you! It's in your PC and lives in the sanctuary now.").withStyle(ChatFormatting.AQUA))
                Residents.runtime(s).rosterDirty = true
            }
            journal -> {
                if (now - v.lastPet > 600) { v.trust = (v.trust + charmed(player, 15)).coerceAtMost(100); v.lastPet = now }
                level.sendParticles(ParticleTypes.HEART, e.x, e.y + e.bbHeight, e.z, 3, 0.3, 0.2, 0.3, 0.0)
                val hint = if (v.trust >= TRUST_TO_STAY) " It trusts you: use the Journal again to ask it to stay!" else " (feed it a berry too)"
                player.displayClientMessage(Component.literal("$n lets you pet it. Trust: ${v.trust}/$TRUST_TO_STAY.$hint").withStyle(ChatFormatting.GREEN), true)
            }
            else -> return false
        }
        Sanctuaries.data(level).setDirty()
        return true
    }
}
