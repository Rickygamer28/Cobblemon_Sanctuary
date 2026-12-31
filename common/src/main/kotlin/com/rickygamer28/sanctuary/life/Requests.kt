package com.rickygamer28.sanctuary.life

import com.cobblemon.mod.common.pokemon.Pokemon
import com.rickygamer28.sanctuary.Sanctuaries
import com.rickygamer28.sanctuary.SanctuaryConfig
import com.rickygamer28.sanctuary.data.ResidentData
import com.rickygamer28.sanctuary.data.Sanctuary
import com.rickygamer28.sanctuary.world.TypeLogic
import com.rickygamer28.sanctuary.world.ZoneLayout
import net.minecraft.ChatFormatting
import net.minecraft.core.BlockPos
import net.minecraft.core.particles.ParticleTypes
import net.minecraft.core.registries.BuiltInRegistries
import net.minecraft.nbt.CompoundTag
import net.minecraft.network.chat.Component
import net.minecraft.resources.ResourceLocation
import net.minecraft.server.level.ServerLevel
import net.minecraft.server.level.ServerPlayer
import net.minecraft.world.item.Item
import net.minecraft.world.item.ItemStack
import net.minecraft.world.item.Items
import java.util.UUID

/**
 * Something a resident asked for: a berry ("food"), a visit to a friend ("visit"), some time with you ("cuddle"),
 * or a decoration in its habitat ("decor": a bed, a ball or a trough).
 */
class Request(
    val id: UUID,
    val pokemon: UUID,
    val kind: String,
    /** The berry's item id, the friend's uuid, or the decoration ("bed", "toy", "trough"). */
    val arg: String,
    /** The habitat it's about (where it lives, or where its friend lives). */
    val zone: String,
    val created: Long,
    /** Names when it was asked (shown if the resident can't be found any more). */
    val name: String,
    val argName: String = "",
    /** For a decoration: how many of that kind the habitat had when it was asked. */
    val base: Int = 0,
) {
    fun save(): CompoundTag = CompoundTag().also {
        it.putUUID("Id", id); it.putUUID("Mon", pokemon); it.putString("Kind", kind); it.putString("Arg", arg)
        it.putString("Zone", zone); it.putLong("At", created); it.putString("Name", name); it.putString("ArgName", argName); it.putInt("Base", base)
    }

    companion object {
        fun load(t: CompoundTag) = Request(t.getUUID("Id"), t.getUUID("Mon"), t.getString("Kind"), t.getString("Arg"), t.getString("Zone"),
            t.getLong("At"), t.getString("Name"), t.getString("ArgName"), t.getInt("Base"))
    }
}

/**
 * Residents' requests and the Valley Heart. Now and then a resident asks for something small; doing it makes it
 * fonder of its trainer, earns it a title after a few, and adds to the Valley Heart, whose levels unlock things
 * for the whole valley (a bigger basket, decorated routes, lit landmarks…).
 */
object Requests {
    /** A Valley Heart level: how many points it takes and what it unlocks. */
    class Level(val points: Int, val title: String, val desc: String)

    val LEVELS = listOf(
        Level(3, "A Bigger Basket", "The Gathering Basket doubles to 54 slots, holds half as much again of each thing, and residents bring a little more."),
        Level(8, "Decorated Routes", "Benches, flower posts and signposts appear along the routes, and every habitat gets little details of its own: reeds and stepping stones by the lake, mushroom rings in the forest, snow drifts and icicles on the peak, graves and cobwebs by the haunted tower, bones in the dragons' den, sparking cables at the power plant…"),
        Level(15, "Lit Landmarks", "Lantern posts go up around every landmark."),
        Level(25, "An Even Bigger Basket", "The basket grows to 81 slots, with twice the room for each thing, and residents gather more often."),
        Level(40, "Grateful Gifts", "Residents you've helped bring you gifts twice as often, you can craft the Sanctuary Charm (wild visitors trust you faster), and residents let you ride them: sneak and right-click one that can be ridden, by land, water or sky."),
        Level(60, "The Biggest Basket", "The basket grows to 108 slots, with three times the room for each thing, and more finds every trip."),
        Level(85, "New Looks", "Every habitat and the town get a fourth look to choose on the Region tab."),
        Level(100, "Basket Link", "Craft a Basket Link: place it anywhere, even in the overworld, to open the basket from there, and hoppers under it can pull the items out."),
        Level(115, "Lookout Tower", "A lookout tower goes up by the town, with a view over the whole valley."),
        Level(150, "Berry Market", "A covered berry market opens, and residents bring more berries to the basket."),
        Level(200, "Hatchery", "A hatchery opens: eggs in the Nest hatch on their own after a while."),
        Level(260, "Rest House", "A rest house opens, with a healing machine for your party and beds for residents."),
        Level(330, "Blooming Valley", "Flowers spread along every route, and every habitat gets a feature residents love: a treehouse in the Great Tree, a pier and a waterfall, a mine track and a fossil wall, an oasis, lava pools and steam vents, a frozen pond and an ice slide, a bone arch over nests, a graveyard, a boardwalk among giant mushrooms, a tea party in a hedge garden, and pylons Electric types power up."),
        Level(420, "Warm Hatchery", "Eggs in the hatchery hatch twice as fast."),
        Level(520, "Lanterns Everywhere", "Lantern posts line every route, and every habitat lights up its own way (glowing toadstools, sea lanterns under the pier, crystals in the caves, lava vents, soul lanterns, shroomlights, fairy candles, lamps on the pylons…), so the valley glows at night."),
        Level(650, "Golden Heart", "The Heart Shrine turns golden, residents' gifts can be rare candies (or a raw Mega Stone, with Mega Showdown), and you can name a legendary of yours the valley's guardian: its Rise goes up in its own habitat."),
    )

    /** What a level unlocks, with what other mods add to it (Shadowed Hearts' Relic Shrine). */
    fun descOf(lv: Level): String {
        val i = LEVELS.indexOf(lv) + 1
        return if (i == BUILDINGS["relic"] && com.rickygamer28.sanctuary.compat.ShadowedHearts.present)
            lv.desc + " With Shadowed Hearts, the Relic Shrine goes up in the town: a Relic Stone to purify Shadow Pokémon, and their hearts open faster near it." else lv.desc
    }

    const val DECOR_LEVEL = 2
    const val LIGHTS_LEVEL = 3
    const val GIFTS_LEVEL = 5
    /** The Sanctuary Charm can be crafted (with Grateful Gifts). */
    const val CHARM_LEVEL = 5
    /** Residents let the valley's members ride them (with Grateful Gifts). */
    const val RIDE_LEVEL = 5
    const val LOOKS_LEVEL = 7
    const val LINK_LEVEL = 8
    const val BLOOM_LEVEL = 13
    const val WARM_LEVEL = 14
    const val LANTERNS_LEVEL = 15
    const val GOLDEN_LEVEL = 16
    /** The town's buildings and the level each one comes at (the Gathering Post and the Heart Shrine are there from the start). */
    val BUILDINGS = linkedMapOf("basket" to 0, "shrine" to 0, "garden" to 0, "spring" to 0, "ruins" to 0, "tower" to 9, "market" to 10, "hatchery" to 11, "rest" to 12, "relic" to 6, "rise" to 16) +
        // the other mods' buildings: as soon as their mod is in (ModBuildings)
        com.rickygamer28.sanctuary.world.ModBuildings.KINDS.associateWith { 0 }

    /** How big the Heart Shrine has grown (1 to 5). */
    fun shrineTier(s: Sanctuary): Int { val l = level(s); return 1 + listOf(4, 9, 13, 16).count { l >= it } }

    fun level(s: Sanctuary): Int = LEVELS.count { s.heart >= it.points }

    /** How much more each thing the basket can hold, by Heart level. */
    fun basketRoom(s: Sanctuary): Double = when { level(s) >= 6 -> 3.0; level(s) >= 4 -> 2.0; level(s) >= 1 -> 1.5; else -> 1.0 }
    fun basketExtraFinds(s: Sanctuary): Int = when { level(s) >= 6 -> 2; level(s) >= 1 -> 1; else -> 0 }
    fun basketFaster(s: Sanctuary): Boolean = level(s) >= 4
    /** How many slots the basket has: 27, then 54, 81 and 108 at the basket levels. */
    fun basketSlots(s: Sanctuary): Int = 27 * (1 + listOf(1, 4, 6).count { level(s) >= it })

    private val BERRIES = listOf("oran", "pecha", "cheri", "chesto", "rawst", "aspear", "persim", "leppa", "sitrus", "lum")
    private const val LIFETIME = 24000L * 3
    private val POINTS = mapOf("food" to 1, "cuddle" to 1, "visit" to 2, "decor" to 2)
    private val DECOR_NAMES = mapOf("bed" to "a Pokémon bed", "toy" to "a bouncy ball", "trough" to "a feeding trough")

    // ------------------------------------------------------------------ titles

    private fun place(zone: String): String = when (zone) {
        "water" -> "Lake"; "ice" -> "Peak"; "rock" -> "Mountain"; "ground" -> "Desert"; "fire" -> "Volcano"; "dragon" -> "Den"
        "ghost" -> "Tower"; "poison" -> "Swamp"; "grass", "bug" -> "Forest"; "fairy" -> "Garden"; "electric" -> "Power Plant"
        ZoneLayout.HUB, "" -> "Town"
        else -> Residents.zoneName(zone).split(' ', '&').firstOrNull { it.isNotBlank() }?.replaceFirstChar { it.uppercase() } ?: "Valley"
    }

    /** A resident's title from the requests it had done ("Lake Helper", "Volcano Guardian"), or null. */
    fun title(data: ResidentData?, home: String?): String? {
        val n = data?.helped ?: 0
        return when {
            n >= 6 -> "${place(home ?: "")} Guardian"
            n >= 3 -> "${place(home ?: "")} Helper"
            else -> null
        }
    }

    // ------------------------------------------------------------------ asking

    /** Called every second for every sanctuary. */
    fun tick(level: ServerLevel, s: Sanctuary, rt: SanctuaryRuntime, now: Long) {
        // a note over a resident that's waiting for you
        if ((now / 20L) % 3L == 0L) for (r in s.requests) rt.live[r.pokemon]?.entity?.let { e ->
            level.sendParticles(ParticleTypes.NOTE, e.x, e.y + e.bbHeight + 0.6, e.z, 1, 0.1, 0.0, 0.1, 0.0)
        }
        if ((now / 20L + (s.id.hashCode() and 63)) % 30L != 0L) return
        // old requests are given up on; requests from residents who left go
        // (one away on an expedition still waits: it's coming back)
        val gone = s.requests.filter { now - it.created > LIFETIME || rosterOf(rt, it.pokemon) == null && rt.away.none { a -> a.pokemon.uuid == it.pokemon } }
        for (r in gone) {
            s.requests.remove(r)
            if (now - r.created > LIFETIME) s.logEvent("${nameOf(rt, r.pokemon, r.name)} stopped waiting for ${what(s, rt, r)}.")
        }
        if (gone.isNotEmpty()) Sanctuaries.data(level).setDirty()
        if (!SanctuaryConfig.requestsEnabled.get() || !s.on("requests") || s.requests.size >= SanctuaryConfig.requestMax.get() || rt.roster.isEmpty()) return
        val every = SanctuaryConfig.requestMinutes.get().coerceAtLeast(1) * 60L * 20L
        val last = lastAsked.getOrPut(s.id) { now - every / 2 }
        if (now - last < every) return
        lastAsked[s.id] = now
        ask(level, s, rt, now)?.let {
            s.requests += it
            s.logEvent("${it.name} has a request: ${what(s, rt, it)}.")
            Sanctuaries.data(level).setDirty()
        }
    }

    /** When each sanctuary last had a new request (not saved: after a restart the first one comes a bit sooner). */
    private val lastAsked = HashMap<UUID, Long>()

    private fun rosterOf(rt: SanctuaryRuntime, id: UUID) = rt.live[id]?.pokemon ?: Residents.findRoster(rt, id)?.pokemon

    private fun nameOf(rt: SanctuaryRuntime, id: UUID, fallback: String) = rosterOf(rt, id)?.getDisplayName(false)?.string ?: fallback

    /** Picks a resident (one that's out, most of the time) and what it asks for. */
    private fun ask(level: ServerLevel, s: Sanctuary, rt: SanctuaryRuntime, now: Long): Request? {
        val random = level.random
        val asking = s.requests.map { it.pokemon }.toSet()
        val live = rt.live.values.filter { !it.leaving && it.pokemonId !in asking }
        val pk: Pokemon = (if (live.isNotEmpty() && random.nextDouble() < 0.75) live[random.nextInt(live.size)].pokemon
            else rt.roster.filter { it.pokemon.uuid !in asking }.randomOrNull()?.pokemon) ?: return null
        if (Residents.hidden(pk) || Residents.kept(s, pk)) return null
        val ring = ZoneLayout.ring(s)
        val home = runCatching { TypeLogic.homeZone(pk, s.residents[pk.uuid], ring, s) }.getOrNull() ?: ZoneLayout.HUB
        val name = pk.getDisplayName(false).string
        val roll = random.nextInt(100)
        if (roll < 20) friendOf(s, rt, pk)?.let { f ->
            val fHome = runCatching { TypeLogic.homeZone(f, s.residents[f.uuid], ring, s) }.getOrNull() ?: ZoneLayout.HUB
            return Request(UUID.randomUUID(), pk.uuid, "visit", f.uuid.toString(), fHome, now, name, f.getDisplayName(false).string)
        }
        if (roll < 40 && (home in ring || home == ZoneLayout.HUB)) {
            val what = listOf("bed", "toy", "trough")[random.nextInt(3)]
            return Request(UUID.randomUUID(), pk.uuid, "decor", what, home, now, name, base = decorCount(s, what, home))
        }
        if (roll < 65) return Request(UUID.randomUUID(), pk.uuid, "cuddle", "", home, now, name)
        val berry = BERRIES.shuffled(java.util.Random(random.nextLong())).map { ResourceLocation.fromNamespaceAndPath("cobblemon", "${it}_berry") }
            .firstOrNull { BuiltInRegistries.ITEM.get(it) != Items.AIR } ?: return Request(UUID.randomUUID(), pk.uuid, "cuddle", "", home, now, name)
        return Request(UUID.randomUUID(), pk.uuid, "food", berry.toString(), home, now, name, ItemStack(BuiltInRegistries.ITEM.get(berry)).hoverName.string)
    }

    /** A good friend of [pk] that lives in the sanctuary, if it has one. */
    private fun friendOf(s: Sanctuary, rt: SanctuaryRuntime, pk: Pokemon): Pokemon? {
        val me = pk.uuid.toString()
        val friends = s.relationships.entries.filter { it.value >= 40 && it.key.contains(me) }.mapNotNull { e ->
            e.key.split('|').firstOrNull { it != me }?.let { runCatching { UUID.fromString(it) }.getOrNull() }
        }
        return friends.shuffled().firstNotNullOfOrNull { rosterOf(rt, it) }
    }

    /** How many decorations of a kind stand in a habitat. */
    private fun decorCount(s: Sanctuary, what: String, zone: String): Int = s.props.entries.count { (pos, kind) ->
        kind.startsWith("player_$what") && BlockPos.of(pos).let { p -> ZoneLayout.locate(s, p.x, p.z)?.zone ?: ZoneLayout.HUB } == zone
    }

    // ------------------------------------------------------------------ describing

    /** What the request is, in a few words ("a Sitrus Berry", "a visit to its friend Bulbasaur"). */
    fun what(s: Sanctuary, rt: SanctuaryRuntime, r: Request): String = when (r.kind) {
        "food" -> "a ${r.argName}"
        "visit" -> "a visit to its friend ${runCatching { nameOf(rt, UUID.fromString(r.arg), r.argName) }.getOrDefault(r.argName)}"
        "decor" -> "${DECOR_NAMES[r.arg] ?: "a decoration"} in the ${Residents.zoneName(r.zone)}"
        else -> "some time with you"
    }

    /** The full sentence and a hint of how to do it, for the screen. */
    fun describe(s: Sanctuary, rt: SanctuaryRuntime, r: Request): Pair<String, String> {
        val name = nameOf(rt, r.pokemon, r.name)
        val where = Residents.zoneName(r.zone)
        return when (r.kind) {
            "food" -> "$name would love a ${r.argName}." to "Feed it with the Journal (it lives in the $where)."
            "visit" -> {
                val friend = runCatching { nameOf(rt, UUID.fromString(r.arg), r.argName) }.getOrDefault(r.argName)
                "$name wants you to say hi to its friend $friend." to "Pet $friend with the Journal (in the $where)."
            }
            "decor" -> "$name wishes there was ${DECOR_NAMES[r.arg] ?: "a decoration"} in the $where." to "Place one anywhere in the $where."
            else -> "$name wants to spend some time with you." to "Pet it or play with it (it lives in the $where)."
        }
    }

    fun points(r: Request) = POINTS[r.kind] ?: 1

    /** The food a resident asked for, if it's waiting for one. */
    fun wantedFood(s: Sanctuary, pokemon: UUID): Item? = s.requests.firstOrNull { it.pokemon == pokemon && it.kind == "food" }
        ?.let { BuiltInRegistries.ITEM.get(ResourceLocation.parse(it.arg)) }?.takeIf { it != Items.AIR }

    // ------------------------------------------------------------------ doing

    fun onFed(level: ServerLevel, s: Sanctuary, pokemon: UUID, item: Item, player: ServerPlayer) {
        val id = BuiltInRegistries.ITEM.getKey(item).toString()
        s.requests.firstOrNull { it.pokemon == pokemon && it.kind == "food" && it.arg == id }?.let { done(level, s, it, player) }
    }

    fun onPet(level: ServerLevel, s: Sanctuary, pokemon: UUID, player: ServerPlayer) {
        s.requests.firstOrNull { it.kind == "visit" && it.arg == pokemon.toString() }?.let { done(level, s, it, player) }
        onPlayed(level, s, pokemon, player)
    }

    fun onPlayed(level: ServerLevel, s: Sanctuary, pokemon: UUID, player: ServerPlayer) {
        s.requests.firstOrNull { it.pokemon == pokemon && it.kind == "cuddle" }?.let { done(level, s, it, player) }
    }

    /** A decoration was placed in the valley. */
    fun onPlaced(level: ServerLevel, s: Sanctuary, pos: BlockPos, kind: String, player: ServerPlayer?) {
        val zone = ZoneLayout.locate(s, pos.x, pos.z)?.zone ?: ZoneLayout.HUB
        s.requests.firstOrNull { it.kind == "decor" && kind.startsWith("player_${it.arg}") && it.zone == zone }?.let { done(level, s, it, player) }
    }

    private fun done(level: ServerLevel, s: Sanctuary, r: Request, player: ServerPlayer?) {
        s.requests.remove(r)
        val rt = Residents.runtime(s)
        val pk = rosterOf(rt, r.pokemon)
        val name = pk?.getDisplayName(false)?.string ?: r.name
        val data = s.resident(r.pokemon)
        val ring = ZoneLayout.ring(s)
        val home = pk?.let { runCatching { TypeLogic.homeZone(it, data, ring, s) }.getOrNull() }
        val oldTitle = title(data, home)
        data.helped++
        pk?.let { Growth.fonder(s, it, 10) }
        rt.live[r.pokemon]?.entity?.let { Effects.hearts(it); Effects.happy(it); Effects.play(it, Effects.CRY) }
        val before = level(s)
        s.heart += points(r)
        announce(level, s, before)
        s.stat("requests")
        val who = player?.gameProfile?.name ?: "Someone"
        s.logEvent("$who did $name's request ($name is so happy!).")
        player?.displayClientMessage(Component.literal("$name is so happy! +${points(r)} Valley Heart").withStyle(ChatFormatting.LIGHT_PURPLE), true)
        val newTitle = title(data, home)
        if (newTitle != null && newTitle != oldTitle) s.logEvent("$name is now known as the $newTitle.")
        Sanctuaries.data(level).setDirty()
    }

    /** Sets the Valley Heart's points (from the command), announcing any level it reaches. */
    fun setHeart(level: ServerLevel, s: Sanctuary, points: Int) {
        val before = level(s)
        s.heart = points.coerceAtLeast(0)
        announce(level, s, before)
        Sanctuaries.data(level).setDirty()
    }

    /** Tells the members about every level the Heart reached since [before]. */
    private fun announce(level: ServerLevel, s: Sanctuary, before: Int) {
        val after = level(s)
        // a level reached: fireworks over the town
        if (after > before) MoreShows.heartGrew(level, s)
        for (n in before + 1..after) {
            val lv = LEVELS[n - 1]
            s.logEvent("The Valley Heart grew to level $n: ${lv.title}!")
            for (p in level.players()) if (s.isMember(p.uuid)) (p as? ServerPlayer)?.sendSystemMessage(
                Component.literal("♥ The Valley Heart grew to level $n: ").withStyle(ChatFormatting.LIGHT_PURPLE)
                    .append(Component.literal(lv.title).withStyle(ChatFormatting.GOLD)).append(Component.literal(" — ${descOf(lv)}").withStyle(ChatFormatting.GRAY)))
        }
    }
}
