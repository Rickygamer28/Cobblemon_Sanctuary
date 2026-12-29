package com.rickygamer28.sanctuary.compat

import com.rickygamer28.sanctuary.CobblemonSanctuary
import com.rickygamer28.sanctuary.Sanctuaries
import com.rickygamer28.sanctuary.SanctuaryConfig
import com.rickygamer28.sanctuary.data.Sanctuary
import com.rickygamer28.sanctuary.life.Residents
import com.rickygamer28.sanctuary.Platform
import net.minecraft.ChatFormatting
import net.minecraft.network.chat.Component
import net.minecraft.server.MinecraftServer
import java.util.Optional
import java.util.UUID

/**
 * FTB Teams and FTB Chunks.
 *  - Teams: an owner can let their FTB team live in their sanctuary. Members join and leave with the team (those
 *    the owner invited themselves stay whatever the team does).
 *  - Chunks: no chunk claims in the sanctuaries' dimension (its land is the owners', kept by the sanctuary itself;
 *    see the DimensionFilter mixin).
 */
object FtbBridge {
    val teams: Boolean by lazy { runCatching { Platform.current.isModLoaded("ftbteams") }.getOrDefault(false) }
    val chunks: Boolean by lazy { runCatching { Platform.current.isModLoaded("ftbchunks") }.getOrDefault(false) }

    /** The members of [player]'s FTB team (a party team; nobody else for a player on their own). Null: unknown. */
    fun teamOf(player: UUID): Set<UUID>? {
        if (!teams) return null
        return runCatching {
            val api = Class.forName("dev.ftb.mods.ftbteams.api.FTBTeamsAPI").getMethod("api").invoke(null)
            if (api.javaClass.getMethod("isManagerLoaded").invoke(api) != true) return null
            val manager = api.javaClass.getMethod("getManager").invoke(api)
            val team = (manager.javaClass.getMethod("getTeamForPlayerID", UUID::class.java).invoke(manager, player) as Optional<*>).orElse(null) ?: return emptySet()
            if (team.javaClass.getMethod("isPartyTeam").invoke(team) != true) return emptySet()
            @Suppress("UNCHECKED_CAST")
            (team.javaClass.getMethod("getMembers").invoke(team) as Set<UUID>).toSet()
        }.onFailure { CobblemonSanctuary.LOGGER.debug("FTB Teams: {}", it.toString()) }.getOrNull()
    }

    private fun on(s: Sanctuary) = teams && s.ftbTeam && runCatching { SanctuaryConfig.ftbTeamMembers.get() }.getOrDefault(true)

    /** The owner switches their team living here on or off. Returns what to tell them. */
    fun toggle(server: MinecraftServer, s: Sanctuary): String {
        if (!teams) return "FTB Teams isn't installed."
        if (!SanctuaryConfig.ftbTeamMembers.get()) return "Teams living in sanctuaries is off on this server."
        s.ftbTeam = !s.ftbTeam
        sync(server, s)
        Sanctuaries.data(server).setDirty()
        return if (s.ftbTeam) "Your FTB team lives in your sanctuary now." else "Your FTB team no longer lives here (those you invited yourself still do)."
    }

    /** Every half minute: the team's members live here, and those who left the team (or when it's off) don't. */
    fun syncAll(server: MinecraftServer) {
        if (!teams) return
        for ((_, s) in Sanctuaries.all(server)) if (s.ftbTeam || s.ftbAdded.isNotEmpty()) sync(server, s)
    }

    private fun sync(server: MinecraftServer, s: Sanctuary) {
        val team = if (on(s)) teamOf(s.owner) ?: return else emptySet()
        var changed = false
        for (id in team) {
            if (id == s.owner || s.isMember(id)) continue
            if (Sanctuaries.forPlayer(server, id).size >= SanctuaryConfig.maxSanctuariesPerPlayer.get()) continue
            val name = server.playerList.getPlayer(id)?.gameProfile?.name ?: server.profileCache?.get(id)?.orElse(null)?.name ?: continue
            s.members += id
            s.memberNames[id] = name
            s.ftbAdded += id
            s.logEvent("$name joined the sanctuary with ${s.ownerName}'s team.")
            server.playerList.getPlayer(id)?.sendSystemMessage(Component.literal("You live in ${s.ownerName}'s sanctuary now, with your FTB team. Your PC Pokémon live there too.").withStyle(ChatFormatting.GREEN))
            changed = true
        }
        for (id in s.ftbAdded.toList()) {
            if (id in team) continue
            s.ftbAdded.remove(id)
            if (id == s.owner) continue
            Sanctuaries.removeMember(s, id)?.let { name ->
                server.playerList.getPlayer(id)?.sendSystemMessage(Component.literal("You no longer live in ${s.ownerName}'s sanctuary (you left the team). Your Pokémon are back in your PC.").withStyle(ChatFormatting.GRAY))
                CobblemonSanctuary.LOGGER.info("Sanctuary: {} left {}'s sanctuary with the team", name, s.ownerName)
            }
            changed = true
        }
        if (changed) { Residents.runtime(s).rosterDirty = true; Sanctuaries.data(server).setDirty() }
    }

    /** For the self test: who joining the team would add, for [s] (its team as FTB Teams has it). */
    fun testTeam(s: Sanctuary): String = teamOf(s.owner)?.joinToString(",") ?: "unknown"
}
