package com.rickygamer28.sanctuary.ui

import com.cobblemon.mod.common.Cobblemon
import com.rickygamer28.sanctuary.Sanctuaries
import com.rickygamer28.sanctuary.data.Sanctuary
import com.rickygamer28.sanctuary.life.Behaviour
import com.rickygamer28.sanctuary.life.Effects
import com.rickygamer28.sanctuary.life.LiveResident
import com.rickygamer28.sanctuary.life.Residents
import com.rickygamer28.sanctuary.life.RosterEntry
import com.rickygamer28.sanctuary.registry.ModContent
import com.rickygamer28.sanctuary.world.TypeLogic
import com.rickygamer28.sanctuary.world.ZoneLayout
import net.minecraft.core.registries.Registries
import net.minecraft.resources.ResourceLocation
import net.minecraft.server.level.ServerLevel
import net.minecraft.server.level.ServerPlayer
import net.minecraft.tags.TagKey
import net.minecraft.world.item.Item
import net.minecraft.world.item.ItemStack
import java.util.UUID

/** What players can do with residents (from the Journal or by right-clicking a resident with it). */
object Interactions {
    private val BERRIES: TagKey<Item> = TagKey.create(Registries.ITEM, ResourceLocation.fromNamespaceAndPath("cobblemon", "berries"))
    private const val PET_COOLDOWN = 20L * 60 * 5
    private const val FEED_COOLDOWN = 20L * 60 * 10

    private class Found(val level: ServerLevel, val s: Sanctuary, val entry: RosterEntry?, val live: LiveResident?)

    private fun find(player: ServerPlayer, pokemonId: UUID): Found? {
        for ((level, s) in Sanctuaries.forPlayer(player.server, player.uuid)) {
            val rt = Residents.runtime(s)
            val live = rt.live[pokemonId]
            val entry = Residents.findRoster(rt, pokemonId)
            if (live != null || entry != null) return Found(level, s, entry, live)
        }
        return null
    }

    /** Is [stack] a berry (for feeding)? */
    fun isBerry(stack: ItemStack) = stack.`is`(BERRIES)

    /**
     * A visitor (someone who doesn't live in the sanctuary) petting or feeding a resident, when the owner lets
     * visitors do that. True when it was handled.
     */
    fun guest(player: ServerPlayer, entity: com.cobblemon.mod.common.entity.pokemon.PokemonEntity, action: String): Boolean {
        val tethering = entity.tethering as? com.rickygamer28.sanctuary.life.SanctuaryTethering ?: return false
        val (level, s) = Sanctuaries.find(player.server, tethering.sanctuaryId) ?: return false
        if (s.isMember(player.uuid) || action !in s.guestAllow) return false
        val rt = Residents.runtime(s)
        val id = entity.pokemon.uuid
        val live = rt.live[id] ?: return false
        actIn(player, Found(level, s, Residents.findRoster(rt, id), live), id, action, null)
        return true
    }

    fun act(player: ServerPlayer, pokemonId: UUID, action: String, arg: String?) {
        val f = find(player, pokemonId) ?: return say(player, "That Pokémon doesn't live in your sanctuary.", net.minecraft.ChatFormatting.RED)
        actIn(player, f, pokemonId, action, arg)
    }

    private fun actIn(player: ServerPlayer, f: Found, pokemonId: UUID, action: String, arg: String?) {
        // (a visitor: only what the owner lets visitors do)
        val member = f.s.isMember(player.uuid)
        if (!member && (action !in setOf("pet", "feed") || action !in f.s.guestAllow)) return
        val pokemon = f.live?.pokemon ?: f.entry?.pokemon ?: return
        val now = f.level.gameTime
        val data = f.s.resident(pokemonId)
        val owner = pokemon.getOwnerUUID() == player.uuid
        val name = pokemon.getDisplayName(false).string
        val live = f.live
        when (action) {
            "menu", "summary" -> return SanctuaryGuis.openResident(player, f.s, pokemonId)
            "pet" -> {
                if (live == null) return say(player, "$name isn't out right now. Go find it in the ${Residents.zoneName(TypeLogic.homeZone(pokemon, data, ZoneLayout.ring(f.s), f.s))}!", net.minecraft.ChatFormatting.GRAY)
                if (!near(player, live)) return say(player, "Get closer to $name first.", net.minecraft.ChatFormatting.GRAY)
                Residents.stop(live.entity)
                live.entity.lookControl.setLookAt(player)
                Effects.play(live.entity, Effects.CRY)
                Effects.hearts(live.entity)
                if (now - data.lastPet >= PET_COOLDOWN) {
                    data.lastPet = now
                    if (owner) pokemon.incrementFriendship(2)
                    com.rickygamer28.sanctuary.compat.ShadowedHearts.cared(f.s, player, pokemon, live.entity, 2)
                    say(player, "$name loves it!", net.minecraft.ChatFormatting.GREEN)
                } else say(player, "$name enjoys the attention.", net.minecraft.ChatFormatting.GRAY)
                if (member) com.rickygamer28.sanctuary.life.Requests.onPet(f.level, f.s, pokemonId, player)
            }
            "play" -> {
                if (live == null || !near(player, live)) return say(player, "Get close to $name first.", net.minecraft.ChatFormatting.GRAY)
                live.busyUntil = now + 60
                Residents.walkTo(live.entity, player.blockPosition(), 0.55f, 2)
                live.entity.after(1.0f) { Effects.play(live.entity, Effects.ATTACK); Effects.sparks(live.entity) }
                live.entity.after(2.5f) { Effects.play(live.entity, Effects.CRY); Effects.happy(live.entity) }
                if (now - data.lastPlay >= PET_COOLDOWN) {
                    data.lastPlay = now
                    if (owner) pokemon.incrementFriendship(1)
                    com.rickygamer28.sanctuary.compat.ShadowedHearts.cared(f.s, player, pokemon, live.entity, 2)
                }
                say(player, "$name plays with you!", net.minecraft.ChatFormatting.GREEN)
                com.rickygamer28.sanctuary.life.Requests.onPlayed(f.level, f.s, pokemonId, player)
            }
            "feed" -> {
                if (live == null || !near(player, live)) return say(player, "Get close to $name first.", net.minecraft.ChatFormatting.GRAY)
                // the berry it asked for, if you have it
                val wanted = com.rickygamer28.sanctuary.life.Requests.wantedFood(f.s, pokemonId)
                val slot = wanted?.let { w -> (0 until player.inventory.containerSize).firstOrNull { player.inventory.getItem(it).`is`(w) } }
                    ?: (0 until player.inventory.containerSize).firstOrNull { player.inventory.getItem(it).`is`(BERRIES) }
                    ?: return say(player, "You need a berry in your inventory.", net.minecraft.ChatFormatting.RED)
                val berry = player.inventory.getItem(slot)
                val berryName = berry.hoverName.string
                val berryItem = berry.item
                if (!player.isCreative) berry.shrink(1)
                Residents.stop(live.entity)
                live.entity.lookControl.setLookAt(player)
                Effects.play(live.entity, Effects.CRY)
                Effects.happy(live.entity)
                if (now - data.lastFeed >= FEED_COOLDOWN) {
                    data.lastFeed = now
                    if (owner) pokemon.incrementFriendship(3)
                    com.rickygamer28.sanctuary.compat.ShadowedHearts.cared(f.s, player, pokemon, live.entity, 3)
                }
                say(player, "$name happily eats the $berryName.", net.minecraft.ChatFormatting.GREEN)
                if (member) com.rickygamer28.sanctuary.life.Requests.onFed(f.level, f.s, pokemonId, berryItem, player)
                // nearby residents notice the food
                Residents.runtime(f.s).live.values.filter { it !== live && it.entity.distanceToSqr(live.entity) < 100 && now >= it.busyUntil }.take(3)
                    .forEach { Residents.walkTo(it.entity, player.blockPosition(), 0.45f, 3) }
            }
            "home" -> {
                if (!owner) return say(player, "Only its trainer can change its home.", net.minecraft.ChatFormatting.RED)
                val zone = arg ?: return
                val ring = ZoneLayout.ring(f.s)
                val options = if (TypeLogic.waterOnly(pokemon)) TypeLogic.zoneTypes(pokemon, f.s).filter { it != ZoneLayout.HUB && it in ring }
                    .let { if (TypeLogic.isWaterType(pokemon)) it else it.filter { z -> z != "water" } }
                    else TypeLogic.zoneTypes(pokemon, f.s).filter { it == ZoneLayout.HUB || it in ring }.ifEmpty { listOf(ZoneLayout.HUB) + ring }
                if (zone !in options) return say(player, "$name can't live there.", net.minecraft.ChatFormatting.RED)
                data.homeChoice = zone
                if (live != null) {
                    // a swimmer can't walk there: it goes back to the PC for a moment and comes out in its new home's water
                    if (TypeLogic.waterOnly(pokemon)) Residents.despawn(Residents.runtime(f.s), live)
                    else {
                        live.home = zone
                        live.second = TypeLogic.secondZone(pokemon, zone, ring, f.s)
                        Behaviour.commute(f.level, f.s, live, zone)
                    }
                }
                f.s.logEvent("$name moved to the ${Residents.zoneName(zone)}.")
                say(player, "$name will now live in the ${Residents.zoneName(zone)}.", net.minecraft.ChatFormatting.GREEN)
            }
            "evoitem", "evotrade" -> {
                if (!owner) return say(player, "Only its trainer can decide that.", net.minecraft.ChatFormatting.RED)
                com.rickygamer28.sanctuary.life.Evolving.byHand(f.level, f.s, pokemon, player, action, arg?.toIntOrNull() ?: -1)?.let { say(player, it, net.minecraft.ChatFormatting.RED) }
            }
            "keep" -> {
                if (!owner) return say(player, "Only its trainer can decide that.", net.minecraft.ChatFormatting.RED)
                if (!data.kept && f.s.guardian == pokemon.uuid) return say(player, "$name is the valley's guardian: it always stays out.", net.minecraft.ChatFormatting.RED)
                data.kept = !data.kept
                if (data.kept) {
                    live?.let { Residents.despawn(Residents.runtime(f.s), it) }
                    f.s.requests.removeIf { it.pokemon == pokemon.uuid }
                    say(player, "$name will stay in the PC and won't come out into the valley.", net.minecraft.ChatFormatting.GREEN)
                } else say(player, "$name can come out into the valley again.", net.minecraft.ChatFormatting.GREEN)
            }
            "family" -> {
                if (!owner) return say(player, "Only its trainer can decide that.", net.minecraft.ChatFormatting.RED)
                data.noFamily = !data.noFamily
                say(player, if (data.noFamily) "$name won't have eggs (it still makes friends)." else "$name can have eggs with its partners again.", net.minecraft.ChatFormatting.GREEN)
            }
            "stay" -> {
                if (!owner) return say(player, "Only its trainer can decide that.", net.minecraft.ChatFormatting.RED)
                data.noEvolve = !data.noEvolve
                say(player, if (data.noEvolve) "$name will stay as it is." else "$name can evolve in the sanctuary again.", net.minecraft.ChatFormatting.GREEN)
            }
            "introduce" -> {
                if (live == null) return say(player, "$name isn't out right now.", net.minecraft.ChatFormatting.GRAY)
                val otherId = runCatching { UUID.fromString(arg ?: "") }.getOrNull() ?: return
                val rt = Residents.runtime(f.s)
                val other = rt.live[otherId] ?: return say(player, "That Pokémon isn't out any more.", net.minecraft.ChatFormatting.GRAY)
                val why = com.rickygamer28.sanctuary.life.Bonds.introduce(f.level, f.s, rt, live, other, now)
                if (why != null) return say(player, why, net.minecraft.ChatFormatting.GRAY)
                say(player, "$name and ${other.name} are going to meet!", net.minecraft.ChatFormatting.LIGHT_PURPLE)
                return
            }
            "take" -> {
                if (!owner) return say(player, "Only its trainer can take it.", net.minecraft.ChatFormatting.RED)
                val party = Cobblemon.storage.getParty(player)
                if (party.occupied() >= 6) return say(player, "Your party is full.", net.minecraft.ChatFormatting.RED)
                val rt = Residents.runtime(f.s)
                if (live != null) Residents.despawn(rt, live)
                pokemon.tetheringId = null
                val pc = Cobblemon.storage.getPC(player)
                if (!pc.remove(pokemon)) return say(player, "Couldn't take $name out of your PC.", net.minecraft.ChatFormatting.RED)
                if (!party.add(pokemon)) {
                    pc.add(pokemon)
                    return say(player, "Couldn't add $name to your party.", net.minecraft.ChatFormatting.RED)
                }
                rt.rosterDirty = true
                say(player, "$name joined your party. Put it back in your PC and it goes home.", net.minecraft.ChatFormatting.GREEN)
            }
            "call" -> {
                if (!player.inventory.contains(ItemStack(ModContent.WHISTLE.get()))) return say(player, "You need a Whistle.", net.minecraft.ChatFormatting.RED)
                val here = Sanctuaries.at(player.serverLevel(), player.blockPosition())
                if (here == null || here.id != f.s.id) return say(player, "You need to be inside the sanctuary.", net.minecraft.ChatFormatting.RED)
                val rt = Residents.runtime(f.s)
                val target = live ?: f.entry?.let { Residents.spawn(f.level, f.s, rt, it, Residents.surface(f.level, player.blockX + 2, player.blockZ + 2)) }
                    ?: return say(player, if (Residents.kept(f.s, pokemon)) "$name is kept in the PC: choose \"Show in valley\" to let it out." else "$name can't come right now.", net.minecraft.ChatFormatting.RED)
                val zone = ZoneLayout.locate(f.s, player.blockX, player.blockZ)?.zone
                target.visitZone = zone
                target.visitUntil = now + 20L * 90
                target.waypoints.clear()
                Residents.walkTo(target.entity, player.blockPosition(), 0.6f, 2)
                player.serverLevel().playSound(null, player.blockPosition(), net.minecraft.sounds.SoundEvents.NOTE_BLOCK_FLUTE.value(), net.minecraft.sounds.SoundSource.PLAYERS, 1f, 1.6f)
                say(player, "You whistle for $name!", net.minecraft.ChatFormatting.GREEN)
            }
            else -> say(player, "Unknown action.", net.minecraft.ChatFormatting.RED)
        }
        Sanctuaries.data(f.level).setDirty()
    }

    private fun near(player: ServerPlayer, r: LiveResident) = r.entity.level() == player.level() && r.entity.distanceToSqr(player) < 12.0 * 12.0
}
