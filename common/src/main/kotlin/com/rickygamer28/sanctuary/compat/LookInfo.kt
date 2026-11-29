package com.rickygamer28.sanctuary.compat

import com.cobblemon.mod.common.entity.pokemon.PokemonEntity
import com.rickygamer28.sanctuary.Sanctuaries
import com.rickygamer28.sanctuary.SanctuaryDimension
import com.rickygamer28.sanctuary.block.BasketLinkBlockEntity
import com.rickygamer28.sanctuary.block.IncubatorBlockEntity
import com.rickygamer28.sanctuary.data.Sanctuary
import com.rickygamer28.sanctuary.data.SanctuaryData
import com.rickygamer28.sanctuary.life.Families
import com.rickygamer28.sanctuary.life.Gathering
import com.rickygamer28.sanctuary.life.LiveResident
import com.rickygamer28.sanctuary.life.Requests
import com.rickygamer28.sanctuary.life.Residents
import com.rickygamer28.sanctuary.life.SanctuaryRuntime
import com.rickygamer28.sanctuary.life.SanctuaryTethering
import com.rickygamer28.sanctuary.life.Visitors
import com.rickygamer28.sanctuary.registry.ModContent
import com.rickygamer28.sanctuary.ui.typeColor
import com.rickygamer28.sanctuary.world.TypeLogic
import com.rickygamer28.sanctuary.world.ZoneLayout
import net.minecraft.core.BlockPos
import net.minecraft.nbt.CompoundTag
import net.minecraft.nbt.ListTag
import net.minecraft.nbt.Tag
import net.minecraft.network.chat.Component
import net.minecraft.server.level.ServerLevel
import net.minecraft.server.level.ServerPlayer
import net.minecraft.world.entity.Entity
import net.minecraft.world.level.block.entity.BlockEntity
import net.minecraft.world.level.block.state.BlockState
import java.util.UUID

/**
 * What Jade and WTHIT show when you look at a resident, a visitor or one of the sanctuary's blocks. It's worked out
 * on the server (only it knows a resident's home, friends and what it's up to) and sent as lines of text and colour,
 * so both mods show the same thing.
 */
object LookInfo {
    /** The key the lines travel under in the tooltip mods' data. */
    const val KEY = "cobblemon_sanctuary"

    private const val GRAY = 0xAAAAAA
    private const val AQUA = 0x7FD8E8
    private const val PINK = 0xF29BC1
    private const val GOLD = 0xF5C542
    private const val GREEN = 0x8BD17C

    /** Lines worked out in the last second, per thing looked at (tooltip mods ask several times a second). */
    private val cache = HashMap<Any, Pair<Long, ListTag>>()

    private class Lines {
        val list = ListTag()
        fun add(text: String, color: Int) { list.add(CompoundTag().also { it.putString("t", text); it.putInt("c", color) }) }
    }

    private fun cached(key: Any, now: Long, make: () -> ListTag?): ListTag? {
        cache[key]?.let { (at, lines) -> if (now - at < 20L) return lines }
        val lines = runCatching { make() }.getOrNull() ?: return null
        if (cache.size > 256) cache.clear()
        cache[key] = now to lines
        return lines
    }

    /** Writes the lines for [entity] into [data] (nothing for anything that isn't the sanctuary's). */
    fun writeEntity(data: CompoundTag, player: ServerPlayer?, entity: Entity) {
        val lines = entityLines(player, entity) ?: return
        if (!lines.isEmpty()) data.put(KEY, lines)
    }

    fun writeBlock(data: CompoundTag, player: ServerPlayer?, level: ServerLevel, pos: BlockPos, state: BlockState, be: BlockEntity?) {
        val lines = blockLines(player, level, pos, state, be) ?: return
        if (!lines.isEmpty()) data.put(KEY, lines)
    }

    /** The lines sent by the server, ready to show (client side). */
    fun read(data: CompoundTag?): List<Component> {
        if (data == null || !data.contains(KEY, Tag.TAG_LIST.toInt())) return emptyList()
        return data.getList(KEY, Tag.TAG_COMPOUND.toInt()).map { t ->
            val c = t as CompoundTag
            Component.literal(c.getString("t")).withColor(c.getInt("c"))
        }
    }

    // ------------------------------------------------------------------ residents and visitors

    fun entityLines(player: ServerPlayer?, entity: Entity): ListTag? {
        if (entity !is PokemonEntity) return null
        val level = entity.level() as? ServerLevel ?: return null
        if (!SanctuaryDimension.isSanctuary(level)) return null
        val now = level.gameTime
        return cached(entity.uuid, now) {
            if (Visitors.isVisitor(entity)) visitorLines(level, entity)
            else (entity.tethering as? SanctuaryTethering)?.let { residentLines(level, entity, it, now) }
        }
    }

    private fun visitorLines(level: ServerLevel, e: PokemonEntity): ListTag? {
        val s = Sanctuaries.at(level, e.blockPosition()) ?: return null
        val v = Visitors.find(s, e) ?: return null
        val l = Lines()
        l.add(if (v.shiny) "✨ A shiny wild visitor in the ${Residents.zoneName(v.zone)}" else "✦ A wild visitor in the ${Residents.zoneName(v.zone)}", if (v.shiny) GOLD else AQUA)
        l.add("Trust: ${v.trust}/${Visitors.TRUST_TO_STAY}" + if (v.trust >= Visitors.TRUST_TO_STAY) " · ask it to stay with the Journal" else "", if (v.trust >= Visitors.TRUST_TO_STAY) GREEN else GRAY)
        when (v.need) {
            "hungry" -> l.add("Hungry: a berry would win it over", GOLD)
            "tired" -> l.add("Tired: a bed in its habitat would help", GOLD)
        }
        return l.list
    }

    private fun residentLines(level: ServerLevel, e: PokemonEntity, tether: SanctuaryTethering, now: Long): ListTag? {
        val s = Sanctuaries.find(level.server, tether.sanctuaryId)?.second ?: return null
        val rt = Residents.runtimeOrNull(s.id) ?: return null
        val id = e.pokemon.uuid
        val r = rt.live[id]
        val l = Lines()
        val data = s.residents[id]
        val home = r?.home ?: runCatching { TypeLogic.homeZone(e.pokemon, data, ZoneLayout.ring(s), s) }.getOrNull()
        val title = Requests.title(data, home)
        l.add("⌂ " + Residents.zoneName(home).replaceFirstChar { it.uppercase() } + (if (r?.cave == true) " (in the caves)" else "") + (title?.let { " · $it" } ?: ""), typeColor(home))
        if (s.guardian == id) l.add("✦ Guardian of the valley", GOLD)
        val pers = runCatching { com.rickygamer28.sanctuary.life.Personality.of(e.pokemon).label }.getOrNull()
        val owner = Residents.findRoster(rt, id)?.ownerName ?: s.ownerName
        l.add(listOfNotNull(pers, "trainer $owner").joinToString(" · "), GRAY)
        if (r != null) l.add(doing(level, s, rt, r, now), AQUA)
        bestFriend(s, rt, id)?.let { (n, v) -> l.add("♥ Best friend: $n ($v)", PINK) }
        if (s.requests.any { it.pokemon == id }) l.add("✉ It has a request for you (Journal)", GOLD)
        return l.list
    }

    private fun nameOf(rt: SanctuaryRuntime, u: UUID): String? =
        rt.live[u]?.name ?: Residents.findRoster(rt, u)?.pokemon?.getDisplayName(false)?.string

    /** What it's up to right now. */
    private fun doing(level: ServerLevel, s: Sanctuary, rt: SanctuaryRuntime, r: LiveResident, now: Long): String {
        fun spot(kind: String?) = com.rickygamer28.sanctuary.life.PropVisits.kindOf(kind)?.label
        return when {
            r.leaving -> "Heading off to rest"
            r.napping -> "Asleep"
            now < r.dozeUntil -> "Having a doze"
            r.greetPlayer != null && now < r.greetUntil ->
                "Saying hello to " + (level.server.playerList.getPlayer(r.greetPlayer!!)?.gameProfile?.name ?: "its trainer")
            r.activityKind != null && now < r.activityUntil -> spot(r.activityKind)?.let { "Enjoying $it" } ?: "Busy at a favourite spot"
            r.snackSpot != null && now < r.snackUntil -> "Off for a berry"
            r.companion != null && now < r.companionUntil -> "Out with " + (r.companion?.let { nameOf(rt, it) } ?: "a friend")
            r.followParents != null && now < r.followUntil -> "Following its parents around"
            r.migrating -> "Moving to its new home"
            r.visitZone != null && now < r.visitUntil -> "Visiting the ${Residents.zoneName(r.visitZone)}"
            r.propKind != null && now < r.propUntil -> spot(r.propKind)?.let { "On its way to $it" } ?: "Wandering"
            else -> "Wandering"
        }
    }

    private fun bestFriend(s: Sanctuary, rt: SanctuaryRuntime, id: UUID): Pair<String, Int>? {
        val me = id.toString()
        var best: String? = null
        var bestV = 39
        for ((k, v) in s.relationships) {
            if (v <= bestV || !k.contains(me)) continue
            val other = k.split('|').firstOrNull { it != me } ?: continue
            best = other; bestV = v
        }
        val u = best?.let { runCatching { UUID.fromString(it) }.getOrNull() } ?: return null
        return (nameOf(rt, u) ?: return null) to bestV
    }

    // ------------------------------------------------------------------ blocks

    fun blockLines(player: ServerPlayer?, level: ServerLevel, pos: BlockPos, state: BlockState, be: BlockEntity?): ListTag? =
        cached(pos.immutable() to level.dimension(), level.gameTime) { makeBlockLines(player, level, pos, state, be) }

    private fun makeBlockLines(player: ServerPlayer?, level: ServerLevel, pos: BlockPos, state: BlockState, be: BlockEntity?): ListTag? {
        val l = Lines()
        when {
            state.`is`(ModContent.GATHERING_BASKET.get()) -> {
                val s = Sanctuaries.at(level, pos) ?: return null
                basket(l, s)
            }
            state.`is`(ModContent.BASKET_LINK.get()) -> {
                val s = (be as? BasketLinkBlockEntity)?.linked(level.server)
                if (s == null) { l.add("Not linked to a sanctuary", GRAY); return l.list }
                l.add("Linked to ${s.ownerName}'s Gathering Basket", AQUA)
                if (Requests.level(s) < Requests.LINK_LEVEL) l.add("Opens from Valley Heart level ${Requests.LINK_LEVEL}", GOLD)
                else basket(l, s)
            }
            state.`is`(ModContent.INCUBATOR.get()) -> {
                val inc = be as? IncubatorBlockEntity ?: return null
                if (inc.egg.isEmpty) l.add("Empty: put a Pokémon Egg in to warm it", GRAY)
                else if (inc.isCobbreeding()) {
                    if (inc.minutesLeft() == 0) l.add("Ready to hatch: take it out!", GREEN)
                    else l.add("Warming an egg: ready in about ${inc.minutesLeft()} min", GOLD)
                } else {
                    val pct = (Families.progress(inc.egg) * 100).toInt().coerceIn(0, 100)
                    l.add("Warming an egg: $pct%", GOLD)
                    l.add("Hatches in about ${inc.minutesLeft()} min", GRAY)
                }
            }
            state.`is`(ModContent.EGG_NEST.get()) -> {
                val s = Sanctuaries.at(level, pos) ?: return null
                val n = s.eggs.size
                l.add(if (n == 0) "No eggs waiting" else "$n egg${if (n == 1) "" else "s"} waiting", if (n == 0) GRAY else GOLD)
            }
            state.`is`(ModContent.SANCTUARY_CORE.get()) -> {
                if (SanctuaryDimension.isSanctuary(level)) {
                    val s = SanctuaryData.get(level.server).at(pos)
                    if (s != null) l.add("Leads back to your world", AQUA) else return null
                } else {
                    val s = SanctuaryData.get(level.server).atPortal(level.dimension().location().toString(), pos) ?: return null
                    l.add("${s.ownerName}'s sanctuary", AQUA)
                    l.add("${s.residentCount} residents · Valley Heart level ${Requests.level(s)}", GRAY)
                }
            }
            else -> return null
        }
        return l.list
    }

    private fun basket(l: Lines, s: Sanctuary) {
        val slots = Gathering.slots(s)
        val used = (0 until slots).count { !s.basket.getItem(it).isEmpty }
        l.add("${Gathering.itemCount(s)} items · $used/$slots slots", if (used >= slots) GOLD else AQUA)
        if (used >= slots) l.add("Full: empty it so residents can bring more", GOLD)
    }
}
