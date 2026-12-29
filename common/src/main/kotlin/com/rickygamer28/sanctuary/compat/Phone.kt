package com.rickygamer28.sanctuary.compat

import com.rickygamer28.sanctuary.CobblemonSanctuary
import com.rickygamer28.sanctuary.data.Sanctuary
import com.rickygamer28.sanctuary.Platform
import net.minecraft.ChatFormatting
import net.minecraft.network.chat.Component
import net.minecraft.server.level.ServerPlayer
import net.minecraft.world.entity.player.Player
import net.minecraft.world.item.ItemStack
import java.util.UUID

/**
 * Cobblemon Smartphone, the server's side: the valley's news (eggs, visitors, evolutions, events) goes to its members'
 * phones (the Notifications app keeps it, with a badge), and a member carrying a Rotom Phone hears Rotom's take on it.
 * The apps themselves are on the client (see client.PhoneApps).
 */
object Phone {
    val present: Boolean by lazy { runCatching { Platform.current.isModLoaded("cobblemon_smartphone") }.getOrDefault(false) }

    /** When Rotom last spoke to each player (it doesn't chatter: once a minute at most). */
    private val lastRotom = HashMap<UUID, Long>()

    /** What kind of news a log line is (null: not news, just valley life). */
    fun kindOf(text: String): String? {
        val t = text.lowercase()
        return when {
            "had an egg" in t || "had a fusion egg" in t || "hatched" in t -> "egg"
            "evolved into" in t -> "evolve"
            "purified" in t -> "purify"
            t.startsWith("a wild ") || "decided to stay" in t || "came to visit" in t -> "visitor"
            listOf("raid crystal", "raid night", "contest", "erupt", "aurora", "meteor", "helix", "sandstorm", "thunderstorm", "rainbow",
                "whirlpool", "rockslide", "crystals bloom", "dragons took", "hoard", "wisps", "fog", "petal", "moon", "lantern", "firework", "geyser", "fireflies")
                .any { it in t } -> "event"
            "went up in the town" in t || "joined the sanctuary" in t -> "town"
            else -> null
        }
    }

    /** Called with every line of a valley's log. */
    fun onLog(s: Sanctuary, text: String) {
        if (!present) return
        val kind = kindOf(text) ?: return
        val server = CobblemonSanctuary.server ?: return
        val tag = com.rickygamer28.sanctuary.life.Spectacles.tag("news") {
            putString("t", text); putString("c", kind); putString("v", s.ownerName); putLong("at", System.currentTimeMillis())
        }
        val members = server.playerList.players.filter { s.isMember(it.uuid) }
        com.rickygamer28.sanctuary.life.Spectacles.fx(members, tag)
        if (kind != "town") for (p in members) rotom(p, kind, text)
    }

    private fun rotomPhone(p: Player): ItemStack? = runCatching {
        val helper = Class.forName("com.nbp.cobblemon_smartphone.util.SmartphoneHelper")
        val inst = helper.getField("INSTANCE").get(null)
        helper.getMethod("getEquippedRotomPhone", Player::class.java).invoke(inst, p) as ItemStack?
    }.getOrNull()

    /** A member with a Rotom Phone: Rotom has something to say about it. */
    private fun rotom(p: ServerPlayer, kind: String, text: String) {
        val now = p.server.tickCount.toLong()
        if (now - (lastRotom[p.uuid] ?: -100000L) < 20L * 60) return
        if (rotomPhone(p) == null) return
        lastRotom[p.uuid] = now
        val r = p.random
        val line = when (kind) {
            "egg" -> listOf("Bzzt! An egg! I'll keep it warm in my circuits, zzt!", "Zzzt! New family news from the valley!", "An egg?! Bzzt, I'm logging that right away!")
            "evolve" -> listOf("Bzzt! Somebody's all grown up, zzt!", "Evolution detected! My sensors are tingling, bzzt!", "Zzt! That's going in the photo album!")
            "purify" -> listOf("Bzzt… a heart opened. That's the best kind of news, zzt.", "Zzt! The shadow's gone! I'm so happy I could short-circuit!")
            "visitor" -> listOf("Bzzt! We've got company in the valley!", "Zzt! A wild visitor! Quick, go say hi!", "Visitor alert! Bzzt bzzt!")
            else -> listOf("Bzzt! Something's happening in the valley, zzt!", "Zzt! Don't miss this one!", "My antenna's buzzing! Bzzt!")
        }.let { it[r.nextInt(it.size)] }
        p.sendSystemMessage(Component.literal("[Rotom] ").withStyle(ChatFormatting.AQUA)
            .append(Component.literal(line).withStyle(ChatFormatting.WHITE)))
        if (lastRotom.size > 500) lastRotom.clear()
    }
}
