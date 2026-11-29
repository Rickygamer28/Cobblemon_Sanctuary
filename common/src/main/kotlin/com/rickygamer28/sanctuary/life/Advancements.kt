package com.rickygamer28.sanctuary.life

import com.rickygamer28.sanctuary.CobblemonSanctuary
import com.rickygamer28.sanctuary.data.Sanctuary
import com.rickygamer28.sanctuary.data.SanctuaryData
import com.rickygamer28.sanctuary.world.ZoneLayout
import net.minecraft.resources.ResourceLocation
import net.minecraft.server.MinecraftServer
import net.minecraft.server.level.ServerPlayer

/**
 * The sanctuary's goals as advancements (the "Cobblemon: Sanctuary" tab): Valley Heart levels, residents, eggs,
 * visitors, requests, habitats. Quest mods (FTB Quests and the like) can use any of them as a quest task. They're
 * shared: every member of a sanctuary gets the ones it has reached.
 */
object Advancements {
    private class Goal(val id: String, val reached: (Sanctuary) -> Boolean)

    private val GOALS = listOf(
        Goal("root") { true },
        Goal("heart_1") { Requests.level(it) >= 1 },
        Goal("heart_5") { Requests.level(it) >= 5 },
        Goal("heart_10") { Requests.level(it) >= 10 },
        Goal("golden_heart") { Requests.level(it) >= Requests.GOLDEN_LEVEL },
        Goal("guardian") { it.guardian != null },
        Goal("residents_50") { it.residentCount >= 50 },
        Goal("residents_200") { it.residentCount >= 200 },
        Goal("residents_600") { it.residentCount >= 600 },
        Goal("first_egg") { (it.stats["eggs"] ?: 0) >= 1 || it.eggs.isNotEmpty() },
        Goal("hatched_25") { (it.stats["hatched"] ?: 0) >= 25 },
        Goal("visitor_stayed") { (it.stats["stayed"] ?: 0) >= 1 },
        Goal("shiny_visitor") { (it.stats["shiny_visitors"] ?: 0) >= 1 },
        Goal("requests_25") { (it.stats["requests"] ?: 0) >= 25 },
        Goal("all_awake") { s ->
            val zones = ZoneLayout.zonesOf(s).filter { it != ZoneLayout.HUB && it in s.habitats }
            zones.isNotEmpty() && zones.all { it in s.unlocked }
        },
    )

    /** Called every server tick: every 10 seconds, each player gets what their sanctuaries have reached. */
    fun tick(server: MinecraftServer) {
        if (server.tickCount % 200 != 37) return
        val players = server.playerList.players
        if (players.isEmpty()) return
        val data = SanctuaryData.get(server)
        for (p in players) {
            val mine = data.forMember(p.uuid).filter { !com.rickygamer28.sanctuary.SelfTest.isTest(it) }
            if (mine.isEmpty()) continue
            for (g in GOALS) if (mine.any { runCatching { g.reached(it) }.getOrDefault(false) }) award(server, p, g.id)
        }
    }

    private fun award(server: MinecraftServer, p: ServerPlayer, id: String) {
        val holder = server.advancements.get(ResourceLocation.fromNamespaceAndPath(CobblemonSanctuary.MOD_ID, "sanctuary/$id")) ?: return
        if (p.advancements.getOrStartProgress(holder).isDone) return
        p.advancements.award(holder, "done")
    }
}
