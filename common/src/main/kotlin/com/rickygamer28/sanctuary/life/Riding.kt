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
        }.onFailure { CobblemonSanctuary.LOGGER.warn("Sanctuary: couldn't watch for riding", it) }
    }

    /** May [player] get on [entity]? (Anything that isn't a resident: as Cobblemon says.) */
    fun allowed(player: ServerPlayer, entity: PokemonEntity): Boolean {
        val tethering = entity.tethering as? SanctuaryTethering ?: return true
        val s = Sanctuaries.find(player.server, tethering.sanctuaryId)?.second ?: return true
        val name = entity.pokemon.getDisplayName(false).string
        if (!s.isMember(player.uuid)) {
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

    /** Someone's riding it. */
    fun ridden(e: PokemonEntity): Boolean = e.isVehicle
}
