package com.rickygamer28.sanctuary.life

import com.cobblemon.mod.common.api.moves.BenchedMoves
import com.cobblemon.mod.common.net.messages.client.pokemon.update.BenchedMovesUpdatePacket
import com.cobblemon.mod.common.pokemon.Pokemon

/**
 * Cobblemon sends a Pokémon's moves to its trainer by reference: the packet is written out a moment later, on the
 * network thread. A form change or an evolution changes the list of moves it knows several times in a row, so the
 * list can change while it's being written, and the trainer is disconnected ("Failed to encode packet
 * 'clientbound/minecraft:custom_payload'"). With hundreds of residents changing forms that happens sooner or later.
 * So: the changes are made without sending anything, then the moves are sent once, as a copy nothing else touches.
 */
object QuietMoves {
    fun <T> run(pokemon: Pokemon, action: () -> T): T {
        var ran = false
        var out: Result<T>? = null
        runCatching {
            pokemon.moveSet.doWithoutEmitting {
                pokemon.benchedMoves.doWithoutEmitting {
                    ran = true
                    out = runCatching(action)
                }
            }
        }
        if (!ran) return action()
        runCatching { pokemon.moveSet.update() }
        runCatching {
            val copy = BenchedMoves().also { it.copyFrom(pokemon.benchedMoves) }
            pokemon.onChange(BenchedMovesUpdatePacket({ pokemon }, copy))
        }
        return out!!.getOrThrow()
    }
}
