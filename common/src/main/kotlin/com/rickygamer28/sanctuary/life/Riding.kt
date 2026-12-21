package com.rickygamer28.sanctuary.life

import com.cobblemon.mod.common.entity.pokemon.PokemonEntity
import com.rickygamer28.sanctuary.CobblemonSanctuary
import com.rickygamer28.sanctuary.Sanctuaries
import com.rickygamer28.sanctuary.ui.Text
import net.minecraft.server.level.ServerPlayer

/**
 * Riding the residents (Cobblemon's own riding: sneak and right-click a Pokémon that can be ridden). In a sanctuary
 * it waits for the Valley Heart: from [Requests.RIDE_LEVEL] on, the valley's members can ride its residents, by land,
 * water and sky; before that, and for anyone else, the residents won't let you on. While someone rides one, it's
 * left to them: it doesn't wander off, go to rest or get called away.
 */
object Riding {
    private var hooked = false

    fun hook() {
        if (hooked) return
        hooked = true
        runCatching {
            com.cobblemon.mod.common.api.events.CobblemonEvents.RIDE_EVENT_PRE.subscribe(com.cobblemon.mod.common.api.Priority.NORMAL) { e ->
                runCatching { if (!allowed(e.player, e.pokemon)) e.cancel() }
                    .onFailure { CobblemonSanctuary.LOGGER.debug("Couldn't check a ride in a sanctuary", it) }
            }
            // (whichever way they got on, they're told how to get off)
            com.cobblemon.mod.common.api.events.CobblemonEvents.RIDE_EVENT_POST.subscribe(com.cobblemon.mod.common.api.Priority.NORMAL) { e ->
                runCatching { if (e.pokemon.tethering is SanctuaryTethering) e.player.displayClientMessage(Text.info("Hold sneak to get off."), true) }
            }
        }.onFailure { CobblemonSanctuary.LOGGER.warn("Sanctuary: couldn't watch for riding", it) }
    }

    /** May [player] get on [entity]? (Anything that isn't a resident: as Cobblemon says.) */
    fun allowed(player: ServerPlayer, entity: PokemonEntity): Boolean {
        val tethering = entity.tethering as? SanctuaryTethering ?: return true
        val s = Sanctuaries.find(player.server, tethering.sanctuaryId)?.second ?: return true
        val name = entity.pokemon.getDisplayName(false).string
        if (!s.isMember(player.uuid) && "ride" !in s.guestAllow) {
            player.displayClientMessage(Text.info("$name lives in someone else's sanctuary, and won't let you on."), true)
            return false
        }
        if (Requests.level(s) < Requests.RIDE_LEVEL) {
            val lv = Requests.LEVELS[Requests.RIDE_LEVEL - 1]
            player.displayClientMessage(Text.info("Residents let you ride them from Valley Heart level ${Requests.RIDE_LEVEL} (${lv.title})."), true)
            return false
        }
        return true
    }

    private val lastTry = HashMap<java.util.UUID, Long>()

    /**
     * A member sneaking and right-clicking a resident with an empty hand: on it goes, if it can be ridden at all
     * (Cobblemon gives it seats) and the Valley Heart allows it. Done here rather than left to Cobblemon, whose own
     * wheel only offers a ride on a Pokémon in your party. Null: not ours to handle (Cobblemon's wheel comes up).
     */
    fun interact(player: net.minecraft.world.entity.player.Player, entity: PokemonEntity): net.minecraft.world.InteractionResult? {
        val sp = player as? ServerPlayer ?: return null
        if (entity.tethering !is SanctuaryTethering) return null
        if (player.isPassenger) return null
        // once per click (the game asks for each hand)
        val now = sp.serverLevel().gameTime
        if (now - (lastTry[sp.uuid] ?: -100L) < 5) return net.minecraft.world.InteractionResult.SUCCESS
        val rideable = runCatching { entity.ridingController != null && entity.seats.isNotEmpty() }.getOrDefault(false)
        if (!rideable) {
            // (your own: Cobblemon's wheel, as anywhere; someone else's: say why nothing happens)
            if (entity.ownerUUID == sp.uuid) return null
            lastTry[sp.uuid] = now
            sp.displayClientMessage(Text.info("${entity.pokemon.getDisplayName(false).string} can't be ridden."), true)
            return net.minecraft.world.InteractionResult.SUCCESS
        }
        // its own trainer gets Cobblemon's wheel, as with a Pokémon out of the party. Cobblemon only shows it for party
        // Pokémon (a resident lives in the PC), so it's sent from here; and Cobblemon's own riding turns down any
        // tethered Pokémon, residents included, so the wheel's Ride comes back to [fromWheel] (ResidentRideMixin)
        val mine = entity.ownerUUID == sp.uuid || runCatching { entity.pokemon.getOwnerUUID() == sp.uuid }.getOrDefault(false)
        if (mine) {
            lastTry[sp.uuid] = now
            val sent = runCatching {
                com.cobblemon.mod.common.net.messages.client.ui.InteractPokemonUIPacket(entity.uuid, false, false, false, true).sendToPlayer(sp)
            }.onFailure { CobblemonSanctuary.LOGGER.debug("Couldn't open the wheel", it) }.isSuccess
            if (sent) return net.minecraft.world.InteractionResult.SUCCESS
        }
        lastTry[sp.uuid] = now
        mount(sp, entity)
        return net.minecraft.world.InteractionResult.SUCCESS
    }

    /** The wheel's Ride option on a resident (Cobblemon's own riding turns tethered Pokémon down). */
    @JvmStatic
    fun fromWheel(sp: ServerPlayer, entity: PokemonEntity): Boolean {
        if (entity.tethering !is SanctuaryTethering) return false
        if (sp.isPassenger) return false
        val rideable = runCatching { entity.ridingController != null && entity.seats.isNotEmpty() }.getOrDefault(false)
        if (!rideable) { sp.displayClientMessage(Text.info("${entity.pokemon.getDisplayName(false).string} can't be ridden."), true); return false }
        if (sp.distanceToSqr(entity) > 64.0) return false
        return mount(sp, entity)
    }

    private fun mount(sp: ServerPlayer, entity: PokemonEntity): Boolean {
        if (!allowed(sp, entity)) return false
        if (entity.isVehicle) {
            sp.displayClientMessage(Text.info("Someone's already riding ${entity.pokemon.getDisplayName(false).string}."), true)
            return false
        }
        // (it stops whatever it was doing)
        runCatching {
            entity.navigation.stop()
            entity.brain.eraseMemory(net.minecraft.world.entity.ai.memory.MemoryModuleType.WALK_TARGET)
            entity.brain.eraseMemory(net.minecraft.world.entity.ai.memory.MemoryModuleType.LOOK_TARGET)
        }
        // (the game won't seat anyone who's sneaking, and the click to get on is a sneaking one: as Cobblemon does)
        sp.setShiftKeyDown(false)
        val ok = sp.startRiding(entity)
        if (ok) runCatching {
            val post = com.cobblemon.mod.common.api.events.pokemon.RidePokemonEvent.Post(sp, entity)
            com.cobblemon.mod.common.api.events.CobblemonEvents.RIDE_EVENT_POST.post(post)
        }
        if (!ok) sp.displayClientMessage(Text.info("${entity.pokemon.getDisplayName(false).string} has no room for you right now."), true)
        return ok
    }

    private val sneaking = HashMap<java.util.UUID, Int>()

    /**
     * Every tick: a player riding a resident who holds sneak for a second gets off, once it's on the ground, in the
     * water or close above the ground (a flyer comes down first: sneak is its way down). Cobblemon gets riders off
     * its own way too, but some ride styles only let you off with a key of its own, and that can't be counted on.
     */
    fun tick(server: net.minecraft.server.MinecraftServer) {
        val level = com.rickygamer28.sanctuary.SanctuaryDimension.level(server) ?: return
        if (sneaking.isNotEmpty()) sneaking.keys.retainAll(level.players().map { it.uuid }.toSet())
        for (p in level.players()) {
            val mount = p.vehicle as? PokemonEntity
            if (mount == null || mount.tethering !is SanctuaryTethering) { sneaking.remove(p.uuid); continue }
            if (!p.isShiftKeyDown) { sneaking.remove(p.uuid); continue }
            val held = (sneaking[p.uuid] ?: 0) + 1
            sneaking[p.uuid] = held
            if (held < 20) continue
            val low = mount.onGround() || mount.isInWater || run {
                val below = mount.blockPosition()
                (1..3).any { !level.getBlockState(below.below(it)).isAir }
            }
            if (!low) continue
            sneaking.remove(p.uuid)
            p.stopRiding()
            p.setShiftKeyDown(false)
        }
    }

    /** Someone's riding it. */
    fun ridden(e: PokemonEntity): Boolean = e.isVehicle
}
