package com.rickygamer28.sanctuary.data

import net.minecraft.core.BlockPos
import net.minecraft.nbt.CompoundTag
import net.minecraft.nbt.ListTag
import net.minecraft.nbt.LongArrayTag
import net.minecraft.nbt.StringTag
import net.minecraft.nbt.Tag
import java.util.BitSet
import java.util.UUID

enum class SanctuaryState { PREVIEW, ACTIVE }

enum class SanctuarySize(val radius: Int, val label: String) {
    SMALL(128, "Small"),
    MEDIUM(224, "Medium"),
    LARGE(320, "Large"),
    HUGE(448, "Huge");

    /** The town in the middle (see townPercent in the config); never so small that its plaza and paths don't fit. */
    val hubRadius: Int get() = maxOf(24, radius * runCatching { com.rickygamer28.sanctuary.SanctuaryConfig.townPercent.get() }.getOrDefault(14) / 100)

    companion object {
        val MAX_RADIUS = HUGE.radius

        /** Radius of each size before 0.7.0 (saves without a stored radius). */
        val OLD_RADIUS = intArrayOf(96, 160, 224)
        fun byOrdinal(i: Int) = entries.getOrElse(i) { SMALL }
    }
}

/** A resident's expedition: which one (its instance, to find the result), its name, whose it is, and when it left. */
class AwayTrip(val instance: UUID, val expedition: String, val name: String, val owner: UUID, val since: Long) {
    fun save(): CompoundTag = CompoundTag().also { t ->
        t.putUUID("I", instance); t.putString("E", expedition); t.putString("N", name); t.putUUID("O", owner); t.putLong("S", since)
    }
    companion object {
        fun load(t: CompoundTag) = AwayTrip(t.getUUID("I"), t.getString("E"), t.getString("N"), t.getUUID("O"), t.getLong("S"))
    }
}

/** Per-Pokémon sanctuary data that survives the Pokémon being despawned. */
class ResidentData(
    var homeChoice: String? = null,
    var noPartners: Boolean = false,
    var lastPet: Long = 0L,
    var lastPlay: Long = 0L,
    var lastFeed: Long = 0L,
    /** The tethering the sanctuary last gave this Pokémon, to recognise it if it's left behind after a crash. */
    var tether: UUID? = null,
    /** Its favourite spot in the valley (a log, rock, pool… or a berry tree) and what it is. */
    var favourite: Long? = null,
    var favouriteKind: String? = null,
    /** How many of its requests players have done (it earns a title). */
    var helped: Int = 0,
    /** Contests it has won. */
    var ribbons: Int = 0,
    /** Its trainer asked it not to evolve in the sanctuary. */
    var noEvolve: Boolean = false,
    /** Its trainer chose to keep it in the PC: it lives here, but doesn't come out into the valley. */
    var kept: Boolean = false,
    /** Its trainer chose: no eggs for it (it still makes friends and partners). */
    var noFamily: Boolean = false,
    /** Expeditions it has come back from (Cobblemon Expeditions). */
    var expeditions: Int = 0,
    /** The mark its trainer chose for it ("-": none), kept for alphas: Cobblemon puts their own mark back on load. */
    var mark: String? = null,
) {
    fun save(): CompoundTag = CompoundTag().also { t ->
        tether?.let { t.putUUID("Tether", it) }
        homeChoice?.let { t.putString("Home", it) }
        if (noPartners) t.putBoolean("NoPartners", true)
        t.putLong("Pet", lastPet)
        t.putLong("Play", lastPlay)
        t.putLong("Feed", lastFeed)
        favourite?.let { t.putLong("Fav", it) }
        favouriteKind?.let { t.putString("FavKind", it) }
        if (helped > 0) t.putInt("Helped", helped)
        if (ribbons > 0) t.putInt("Ribbons", ribbons)
        if (noEvolve) t.putBoolean("NoEvolve", true)
        if (kept) t.putBoolean("Kept", true)
        if (noFamily) t.putBoolean("NoFamily", true)
        if (expeditions > 0) t.putInt("Expeditions", expeditions)
        mark?.let { t.putString("Mark", it) }
    }

    companion object {
        fun load(t: CompoundTag) = ResidentData(
            homeChoice = if (t.contains("Home")) t.getString("Home") else null,
            noPartners = t.getBoolean("NoPartners"),
            lastPet = t.getLong("Pet"),
            lastPlay = t.getLong("Play"),
            lastFeed = t.getLong("Feed"),
            tether = if (t.hasUUID("Tether")) t.getUUID("Tether") else null,
            favourite = if (t.contains("Fav")) t.getLong("Fav") else null,
            favouriteKind = if (t.contains("FavKind")) t.getString("FavKind") else null,
            helped = t.getInt("Helped"),
            ribbons = t.getInt("Ribbons"),
            noEvolve = t.getBoolean("NoEvolve"),
            kept = t.getBoolean("Kept"),
            noFamily = t.getBoolean("NoFamily"),
            expeditions = t.getInt("Expeditions"),
            mark = if (t.contains("Mark")) t.getString("Mark") else null,
        )
    }
}

class Sanctuary(
    val id: UUID,
    var owner: UUID,
    var ownerName: String,
    /** Centre of the valley inside the Sanctuary dimension (where the return Core stands). */
    val center: BlockPos,
    var size: SanctuarySize,
    var state: SanctuaryState,
    val seed: Long,
    val slot: Int = 0,
) {
    /** The portal Core in the player's own world (dimension id + position), if one is placed. */
    var portalDim: String? = null
    var portalPos: BlockPos? = null

    val members: MutableSet<UUID> = linkedSetOf()
    val memberNames: MutableMap<UUID, String> = mutableMapOf()
    val residents: MutableMap<UUID, ResidentData> = mutableMapOf()

    /** Relationship score between two Pokémon, -100 (rivals) .. 100 (best friends). Key = sorted "a|b". */
    val relationships: MutableMap<String, Int> = mutableMapOf()

    /** Columns already dressed by the generator (indexes into [com.rickygamer28.sanctuary.world.ColumnOrder]). */
    var dressed: BitSet = BitSet()
    /** Columns whose plants and trees are done (the builder's second wave, after the land around is finished). */
    var decorated: BitSet = BitSet()
    /** Columns whose resident spots (props, berry trees, route lamps) are done (the third wave). */
    var furnished: BitSet = BitSet()

    /** Dressed columns that are only a meadow, because their biome was still asleep. */
    var meadow: BitSet = BitSet()
    /** Columns to wipe clean before they're built again (after a Reshape, a full rebuild or Repair here). */
    var wipe: BitSet = BitSet()

    /** Pokémon left linked to the sanctuary by older versions were brought back once. */
    var legacyTethersFixed: Boolean = false

    /** Biomes to build again on the next pass even where they're already built. Not saved. */
    val rebuildZones: MutableSet<String> = mutableSetOf()

    /** Look for leftover pillars once the valley is built (after loading and after each rebuild). Not saved. */
    var needsCheck: Boolean = true

    /** Set when a new biome woke up, so the meadow columns get checked again. Not saved. */
    var unlockedChanged: Boolean = true

    /** Original ground height of each column before the sanctuary reshaped it (Short.MIN_VALUE = not recorded). */
    var originY: ShortArray = ShortArray(0)

    /** Radius of a wall that must be taken down after expanding (0 = none). */
    var oldWallRadius: Int = 0

    fun origin(idx: Int): Int? {
        if (idx >= originY.size) return null
        val v = originY[idx]
        return if (v == Short.MIN_VALUE) null else v.toInt()
    }

    fun setOrigin(idx: Int, y: Int, total: Int) {
        if (originY.size < total) {
            val grown = ShortArray(total) { Short.MIN_VALUE }
            originY.copyInto(grown)
            originY = grown
        }
        originY[idx] = y.toShort()
    }

    /** Recent events shown in the Journal, newest last. */
    val events: ArrayDeque<String> = ArrayDeque()

    /** Eggs waiting in the nests, by egg id. */
    val eggs: LinkedHashMap<UUID, EggData> = LinkedHashMap()

    /** Families: child Pokémon → its two parents. */
    val families: MutableMap<UUID, Pair<UUID, UUID>> = mutableMapOf()

    /** When each pair (sorted "a|b") last had an egg, in game time. */
    val mates: MutableMap<String, Long> = mutableMapOf()

    /** Where each biome's landmark stands (packed BlockPos), once built. */
    val landmarks: MutableMap<String, Long> = mutableMapOf()

    /** Landmarks built on terrain that has been rebuilt since: they get taken down and built again. */
    val staleLandmarks: MutableMap<String, Long> = mutableMapOf()

    /** What happened while nobody was in the sanctuary, for the next visitor's summary. */
    var awayMeetings = 0
    var awayFriends = 0
    var awayRivals = 0
    var awayEggs = 0

    /** Things players had placed in the valley, picked up before it was rebuilt, waiting to go back to the owner. */
    val returns: MutableList<net.minecraft.world.item.ItemStack> = ArrayList()

    /** The Gathering Basket's contents (shared by every basket placed in the valley). */
    val basket: net.minecraft.world.SimpleContainer = net.minecraft.world.SimpleContainer(108)

    /** Where a Gathering Basket stands in the valley (residents only gather while one is placed). */
    var basketPos: BlockPos? = null

    /** Berry trees in the valley, where residents meet for a meal. */
    val berrySpots: MutableSet<Long> = linkedSetOf()

    /** Logs, rocks, pools, campfires… placed around the biomes for residents to visit (position → kind). */
    val props: MutableMap<Long, String> = linkedMapOf()

    /** Dens residents go into to rest and come out of (centre → "zone:direction"). */
    val dens: MutableMap<Long, String> = linkedMapOf()

    /** The region map: where each habitat sits and how big it is (made from the residents, changed on Reshape). */
    val habitats: MutableMap<String, com.rickygamer28.sanctuary.world.ZoneLayout.Habitat> = linkedMapOf()

    /** False until the region map has been laid out (it's made once the residents are counted). */
    var planned: Boolean = false

    /** Bumped on every Reshape, so the habitats are arranged differently. */
    var layoutSalt: Int = 0
    /** How pockets are laid out (2: closer to the routes, so there are more of them). Older valleys keep theirs until a Reshape. */
    var pocketStyle: Int = 2
    /** The caves: 2 = a part under every mountain habitat, all joined; 1 = only under Cave & mountain (older valleys, until a Reshape). */
    var caveStyle: Int = 2
    /** 2: the routes bend round the cave mouths (1: made before, they ran into them; the ground there is redone once). */
    var routeStyle: Int = 2
    /**
     * 2: nowhere a player can't get out of: the volcano's crater a bowl, no closed pits in the mountains, the magma
     * chamber's lava only right against its walls (1: made before; those parts are built again once).
     */
    var escapeStyle: Int = 2
    /** 2: rivers run through more habitats and may meet the lake anywhere along its shore (1: older valleys, redone once). */
    var riverStyle: Int = 7
    /** 2: the landmarks' newer, more detailed builds, fitted to their slopes (1: older valleys: rebuilt once). */
    var landmarkStyle: Int = 2
    /** The valley radius the region map was planned for (it's planned again when the valley grows). */
    var planRadius: Int = 0

    /** How many residents are out at once: 0 normal, 1 more, 2 everyone. */
    var crowd: Int = 0

    /** Running counts for the Journal's goals (visits, jobs, greetings, megas, play-fights…). */
    val stats: MutableMap<String, Int> = mutableMapOf()

    /** Kinds of finds the Gathering Basket doesn't take ("drops", "berries", "apricorns", "jobs"). */
    val basketOff: MutableSet<String> = linkedSetOf()

    /**
     * What the owner turned off in this valley (see [com.rickygamer28.sanctuary.ui.ValleyOptions]): only ever
     * off. The server's own settings still come first: what's off there is off in every valley.
     */
    val ownerOff: MutableSet<String> = linkedSetOf()

    /** Is [key] on in this valley (as far as its owner is concerned)? */
    fun on(key: String) = if (key in DEFAULT_OFF) "+$key" in ownerOff else key !in ownerOff

    /**
     * Members the owner trusts with the valley's everyday care: its looks, repairs, the crowd, the basket and the
     * switches on the Home page. Size, Reshape, who lives here and who may visit stay the owner's.
     */
    val caretakers: MutableSet<UUID> = linkedSetOf()

    /** May [uuid] see to the valley's everyday care (its owner, or a caretaker)? */
    fun canCare(uuid: UUID) = uuid == owner || (uuid in caretakers && uuid in members)

    /** What visitors (players who don't live here) may do with the residents: "pet", "feed", "ride". None at first. */
    val guestAllow: MutableSet<String> = linkedSetOf()

    /** Goals whose reward was already collected. */
    val claimed: MutableSet<String> = linkedSetOf()

    /** Goals reached (and announced). */
    val reached: MutableSet<String> = linkedSetOf()

    /** The Valley Heart: points from residents' requests done; its level unlocks things (see Requests.LEVELS). */
    var heart: Int = 0
    /** Requests residents have open right now. */
    val requests: MutableList<com.rickygamer28.sanctuary.life.Request> = mutableListOf()
    /** Benches, flower posts and signposts along the routes (position → what), put up once the Heart is high enough. */
    val decor: MutableMap<Long, String> = linkedMapOf()
    /** Habitats whose route already got its decorations. */
    val decorDone: MutableSet<String> = linkedSetOf()
    /** What the Valley Heart added to the habitats themselves (details, features, lights), by key. */
    val habitatPieces: MutableMap<String, com.rickygamer28.sanctuary.world.HabitatUpgrades.Piece> = linkedMapOf()
    /** (Worked out from [habitatPieces] when needed; not saved.) */
    var habitatCache: Any? = null
    /** The valley's guardian (a legendary of the owner's), and when it was named. */
    var guardian: java.util.UUID? = null
    var guardianSetAt: Long = 0L
    /** The Sanctuary Dex: every species that has lived here, and those born or evolved here. */
    val dex: MutableSet<String> = linkedSetOf()
    val dexHatched: MutableSet<String> = linkedSetOf()
    val dexEvolved: MutableSet<String> = linkedSetOf()
    /** Project Fusion: each fusion that has lived here, "body species|soul species" -> its name and look ("name|aspects"). */
    val dexFusions: MutableMap<String, String> = linkedMapOf()
    /** Shadowed Hearts: species whose shadow was purified here. */
    val dexPurified: MutableSet<String> = linkedSetOf()
    /** Size records (Size Variations): species -> "smallest size|its name|biggest size|its name". */
    val sizeRecords: MutableMap<String, String> = linkedMapOf()
    /** CobbleDollars: what a visitor pays to come in (0: free), and money still owed to players who were offline (entry fees, prizes). */
    var entryFee: Int = 0
    val owed: MutableMap<UUID, Long> = linkedMapOf()
    /** Players who have visited (the owners of the sanctuaries a player visited are their PokéNav contacts). */
    val guests: MutableSet<UUID> = linkedSetOf()
    /** Cobbleworkers / Cobblebase: residents told to rest (they don't work at the job spots). */
    val resting: MutableSet<UUID> = linkedSetOf()
    /** Other mods' blocks a town building put down (the Fusion Lab's Fuser, the Relic Stone…), by building: they belong to the town. */
    val fixtures: MutableMap<String, MutableSet<Long>> = linkedMapOf()
    /** Raid Dens: the raid crystal that came up in a habitat (its position, the habitat, and when it goes), if one is up. */
    var raidDen: Long = 0L
    var raidDenZone: String = ""
    var raidDenUntil: Long = 0L
    /** FTB Teams: the owner's team lives here too (and those who came with it, so leaving the team takes them out again). */
    var ftbTeam: Boolean = false
    val ftbAdded: MutableSet<UUID> = linkedSetOf()
    /** Other players may visit (without living here). */
    var openToVisitors: Boolean = false
    /** Residents away on an expedition (Cobblemon Expeditions): Pokémon → the trip. */
    val away: MutableMap<UUID, AwayTrip> = linkedMapOf()
    /** Crystal nodes in the caves, ready to mine (position → when they grew). */
    val crystals: MutableMap<Long, Long> = linkedMapOf()
    /** Blocks an event changed for a while (an eruption's lava, a meteor's crater): what was there, and when it goes back. */
    class TempBlock(val original: net.minecraft.world.level.block.state.BlockState, var until: Long)
    val tempBlocks: MutableMap<Long, TempBlock> = linkedMapOf()
    /** Meteorites that came down and haven't been mined yet. */
    val meteorites: MutableSet<Long> = linkedSetOf()
    /** Other things events left to mine (a boulder, a hoard, a moonlit flower), by position: what each is. */
    val finds: MutableMap<Long, String> = linkedMapOf()
    /** Dig spots residents left (position → when). */
    val digs: MutableMap<Long, Long> = linkedMapOf()
    /** Wild Pokémon visiting for a day. */
    val visitors: MutableList<com.rickygamer28.sanctuary.life.Visitor> = mutableListOf()
    /** Landmarks that got their lantern posts. */
    val litLandmarks: MutableSet<String> = linkedSetOf()

    fun stat(key: String, by: Int = 1) { stats[key] = (stats[key] ?: 0) + by }

    /** Biome variant chosen per type for this sanctuary. */
    val variants: MutableMap<String, Int> = mutableMapOf()
    /** The owner's choice of where each custom type's Pokémon live: a habitat, the town, or "own" (its own habitat). */
    val customHomes: MutableMap<String, String> = mutableMapOf()
    /** Custom types with a pocket of their own (enough Pokémon for one, not yet for a habitat). */
    val customPockets: MutableSet<String> = sortedSetOf()
    /** Custom types with a sub-biome inside a habitat, and how far it has grown (0..1, towards a habitat of its own). */
    val customSubs: MutableMap<String, Double> = sortedMapOf()
    /** Which shape the custom types' ground was last built with (an update that changes it builds them again once). */
    var customTerrain = 0
    /** How many residents each custom type has (worked out with the roster; not saved). */
    var customCounts: Map<String, Int> = emptyMap()
    /** Custom types that are ready for a habitat of their own but found no room (until the next Reshape; not saved). */
    var noRoomFor: MutableSet<String> = mutableSetOf()

    /**
     * A fingerprint of the habitats' looks, for caches of anything they shape (heights, pockets, the map). Built so
     * that different looks can't add up to the same number (a plain hash of the map could: +1 here, -1 there).
     */
    fun looksKey(): Long = variants.entries.sortedBy { it.key }.fold(17L) { acc, e -> (acc * 1_000_003L + e.key.hashCode()) * 31L + e.value + 1 }

    // ---- runtime values (recomputed from the members' PCs, not saved) ----
    /** How many residents belong to each type (home or second type). */
    var typeCounts: Map<String, Int> = emptyMap()
    /** Number of residents (Pokémon in the members' PCs). */
    var residentCount: Int = 0
    /** Biomes that have woken up. The Normal hub is always awake. */
    var unlocked: Set<String> = setOf("normal")
    /** The awake habitats were saved (older saves didn't keep them). Not saved. */
    var unlockedSaved: Boolean = false
    /** Set when the biome layout should be swept again (new type, growth, expansion). */
    var generationDirty: Boolean = true

    /** Go over the whole area again (e.g. after trees were left in the way). */
    /** Reshape: a new region map from today's residents, and the whole valley rebuilt to match it. */
    /** The valley grew: the region is planned again to fill it. */
    fun replanForSize() {
        planned = false
        habitats.clear()
        rebuild()
    }

    fun reshape() {
        layoutSalt++
        noRoomFor.clear()
        pocketStyle = 2
        caveStyle = 2
        routeStyle = 2
        riverStyle = 7
        escapeStyle = 2
        landmarkStyle = 2
        planned = false
        habitats.clear()
        rebuild()
    }

    fun rebuild() {
        dressed = BitSet()
        meadow = BitSet()
        // everything goes: every column is wiped clean (but for the mod's own blocks) before it's built again
        wipe = BitSet().apply { set(0, com.rickygamer28.sanctuary.world.ColumnOrder.countWithin(size.radius + com.rickygamer28.sanctuary.Sanctuaries.RIM)) }
        com.rickygamer28.sanctuary.world.BiomeDresser.forgetPending(id)
        berrySpots.clear()
        // the valley's own spots go; decorations players placed stay
        props.values.removeIf { !it.startsWith("player_") }
        dens.clear()
        decor.clear()
        decorDone.clear()
        litLandmarks.clear()
        // (the habitats' pieces stay listed: once the valley stands again each is checked, and what the rebuild
        // took away is cleared up and built again)
        com.rickygamer28.sanctuary.world.HabitatUpgrades.forget(id)
        habitatCache = null
        com.rickygamer28.sanctuary.world.TownBuildings.rebuildAll(this)
        needsCheck = true
        generationDirty = true
    }

    fun allMembers(): Set<UUID> = linkedSetOf(owner) + members

    fun isMember(uuid: UUID) = uuid == owner || uuid in members

    fun resident(pokemon: UUID): ResidentData = residents.getOrPut(pokemon) { ResidentData() }

    fun relation(a: UUID, b: UUID): Int = relationships[key(a, b)] ?: 0

    fun hasRelation(a: UUID, b: UUID) = relationships.containsKey(key(a, b))

    fun addRelation(a: UUID, b: UUID, delta: Int): Int {
        val k = key(a, b)
        val v = ((relationships[k] ?: 0) + delta).coerceIn(-100, 100)
        relationships[k] = v
        if (relationships.size > 20000) {
            // keep the file small: forget the weakest relationships
            relationships.entries.sortedBy { kotlin.math.abs(it.value) }.take(2000).forEach { relationships.remove(it.key) }
        }
        return v
    }

    fun setRelation(a: UUID, b: UUID, value: Int) {
        relationships[key(a, b)] = value.coerceIn(-100, 100)
    }

    fun logEvent(text: String) {
        events.addLast(text)
        while (events.size > 40) events.removeFirst()
        // (the news goes to members' phones, with Cobblemon Smartphone)
        runCatching { com.rickygamer28.sanctuary.compat.Phone.onLog(this, text) }
    }

    fun save(registries: net.minecraft.core.HolderLookup.Provider? = null): CompoundTag {
        val t = CompoundTag()
        if (registries != null) {
            val items = ListTag()
            for (i in 0 until basket.containerSize) {
                val st = basket.getItem(i)
                if (!st.isEmpty) items.add(CompoundTag().also { it.putInt("Slot", i); it.put("Item", st.save(registries)) })
            }
            t.put("Basket", items)
            t.put("Returns", ListTag().also { l -> returns.filter { !it.isEmpty }.forEach { l.add(it.save(registries)) } })
        }
        basketPos?.let { t.putLong("BasketPos", it.asLong()) }
        t.putLongArray("BerrySpots", berrySpots.toLongArray())
        t.putLongArray("PropPos", props.keys.toLongArray())
        t.put("PropKind", ListTag().also { l -> props.values.forEach { l.add(net.minecraft.nbt.StringTag.valueOf(it)) } })
        t.putLongArray("DenPos", dens.keys.toLongArray())
        t.put("DenInfo", ListTag().also { l -> dens.values.forEach { l.add(net.minecraft.nbt.StringTag.valueOf(it)) } })
        t.putInt("Crowd", crowd)
        t.putInt("Heart", heart)
        t.put("Dex", ListTag().also { l -> dex.forEach { l.add(StringTag.valueOf(it)) } })
        t.put("DexHatched", ListTag().also { l -> dexHatched.forEach { l.add(StringTag.valueOf(it)) } })
        t.put("DexEvolved", ListTag().also { l -> dexEvolved.forEach { l.add(StringTag.valueOf(it)) } })
        if (dexFusions.isNotEmpty()) t.put("DexFusions", CompoundTag().also { c -> dexFusions.forEach { (k, v) -> c.putString(k, v) } })
        if (dexPurified.isNotEmpty()) t.put("DexPurified", ListTag().also { l -> dexPurified.forEach { l.add(StringTag.valueOf(it)) } })
        if (sizeRecords.isNotEmpty()) t.put("SizeRecords", CompoundTag().also { c -> sizeRecords.forEach { (k, v) -> c.putString(k, v) } })
        if (entryFee > 0) t.putInt("EntryFee", entryFee)
        if (owed.isNotEmpty()) t.put("Owed", CompoundTag().also { c -> owed.forEach { (k, v) -> c.putLong(k.toString(), v) } })
        if (guests.isNotEmpty()) t.put("Guests", ListTag().also { l -> guests.forEach { l.add(StringTag.valueOf(it.toString())) } })
        if (resting.isNotEmpty()) t.put("Resting", ListTag().also { l -> resting.forEach { l.add(StringTag.valueOf(it.toString())) } })
        if (fixtures.isNotEmpty()) t.put("Fixtures", CompoundTag().also { c -> fixtures.forEach { (k, v) -> c.putLongArray(k, v.toLongArray()) } })
        if (raidDenZone.isNotEmpty()) { t.putLong("RaidDen", raidDen); t.putString("RaidDenZone", raidDenZone); t.putLong("RaidDenUntil", raidDenUntil) }
        if (ftbTeam) t.putBoolean("FtbTeam", true)
        if (ftbAdded.isNotEmpty()) t.put("FtbAdded", ListTag().also { l -> ftbAdded.forEach { l.add(StringTag.valueOf(it.toString())) } })
        t.putBoolean("OpenToVisitors", openToVisitors)
        t.putLongArray("DigPos", digs.keys.toLongArray())
        t.putLongArray("CrystalPos", crystals.keys.toLongArray())
        t.put("TempBlocks", ListTag().also { l -> tempBlocks.forEach { (k, v) -> l.add(CompoundTag().apply {
            putLong("P", k); put("S", net.minecraft.nbt.NbtUtils.writeBlockState(v.original)); putLong("U", v.until) }) } })
        t.putLongArray("Meteorites", meteorites.toLongArray())
        t.put("Finds", CompoundTag().also { c -> finds.forEach { (k, v) -> c.putString(k.toString(), v) } })
        t.put("Away", ListTag().also { l -> away.forEach { (k, v) -> l.add(v.save().also { c -> c.putUUID("P", k) }) } })
        t.putLongArray("DigAt", digs.values.toLongArray())
        guardian?.let { t.putUUID("Guardian", it) }
        t.putLong("GuardianAt", guardianSetAt)
        t.put("Visitors", ListTag().also { l -> visitors.forEach { l.add(it.save()) } })
        t.put("Requests", ListTag().also { l -> requests.forEach { l.add(it.save()) } })
        t.putLongArray("DecorPos", decor.keys.toLongArray())
        t.put("DecorKind", ListTag().also { l -> decor.values.forEach { l.add(StringTag.valueOf(it)) } })
        t.put("DecorDone", ListTag().also { l -> decorDone.forEach { l.add(StringTag.valueOf(it)) } })
        t.put("HabitatPieces", CompoundTag().also { c -> habitatPieces.forEach { (k, v) -> c.put(k, v.save()) } })
        t.put("LitLandmarks", ListTag().also { l -> litLandmarks.forEach { l.add(StringTag.valueOf(it)) } })
        t.put("Stats", CompoundTag().also { c -> stats.forEach { (k, v) -> c.putInt(k, v) } })
        t.put("BasketOff", ListTag().also { l -> basketOff.forEach { l.add(net.minecraft.nbt.StringTag.valueOf(it)) } })
        t.put("OwnerOff", ListTag().also { l -> ownerOff.forEach { l.add(net.minecraft.nbt.StringTag.valueOf(it)) } })
        t.put("GuestAllow", ListTag().also { l -> guestAllow.forEach { l.add(net.minecraft.nbt.StringTag.valueOf(it)) } })
        t.put("Caretakers", ListTag().also { l -> caretakers.forEach { l.add(net.minecraft.nbt.StringTag.valueOf(it.toString())) } })
        t.put("Claimed", ListTag().also { l -> claimed.forEach { l.add(net.minecraft.nbt.StringTag.valueOf(it)) } })
        t.put("Reached", ListTag().also { l -> reached.forEach { l.add(net.minecraft.nbt.StringTag.valueOf(it)) } })
        t.putUUID("Id", id)
        t.putUUID("Owner", owner)
        t.putString("OwnerName", ownerName)
        t.putLong("Center", center.asLong())
        t.putInt("Size", size.ordinal)
        t.putInt("Radius", size.radius)
        t.putString("State", state.name)
        t.putLong("Seed", seed)
        t.putInt("Slot", slot)
        portalDim?.let { t.putString("PortalDim", it) }
        portalPos?.let { t.putLong("PortalPos", it.asLong()) }
        val mem = ListTag()
        members.forEach { m ->
            mem.add(CompoundTag().also { it.putUUID("Id", m); it.putString("Name", memberNames[m] ?: "") })
        }
        t.put("Members", mem)
        val res = CompoundTag()
        residents.forEach { (k, v) -> res.put(k.toString(), v.save()) }
        t.put("Residents", res)
        val rel = CompoundTag()
        relationships.forEach { (k, v) -> rel.putInt(k, v) }
        t.put("Relationships", rel)
        t.put("Dressed", LongArrayTag(dressed.toLongArray()))
        t.put("Decorated", LongArrayTag(decorated.toLongArray()))
        t.put("Wipe", LongArrayTag(wipe.toLongArray()))
        t.put("Furnished", LongArrayTag(furnished.toLongArray()))
        t.put("Meadow", LongArrayTag(meadow.toLongArray()))
        val ev = ListTag()
        events.forEach { ev.add(StringTag.valueOf(it)) }
        t.put("Events", ev)
        val vars = CompoundTag()
        variants.forEach { (k, v) -> vars.putInt(k, v) }
        t.put("Variants", vars)
        val homes = CompoundTag()
        customHomes.forEach { (k, v) -> homes.putString(k, v) }
        t.put("CustomHomes", homes)
        t.put("CustomPockets", ListTag().also { l -> customPockets.forEach { l.add(StringTag.valueOf(it)) } })
        t.put("CustomSubs", CompoundTag().also { c -> customSubs.forEach { (k, v) -> c.putDouble(k, v) } })
        t.putInt("CustomTerrain", customTerrain)
        val eggList = ListTag()
        eggs.values.forEach { eggList.add(it.save()) }
        t.put("Eggs", eggList)
        val fam = ListTag()
        families.forEach { (child, parents) ->
            fam.add(CompoundTag().also { it.putUUID("Child", child); it.putUUID("A", parents.first); it.putUUID("B", parents.second) })
        }
        t.put("Families", fam)
        val mt = CompoundTag()
        mates.forEach { (k, v) -> mt.putLong(k, v) }
        t.put("Mates", mt)
        val lm = CompoundTag()
        landmarks.forEach { (k, v) -> lm.putLong(k, v) }
        t.put("Landmarks", lm)
        val st = CompoundTag()
        staleLandmarks.forEach { (k, v) -> st.putLong(k, v) }
        t.put("StaleLandmarks", st)
        t.putIntArray("Away", intArrayOf(awayMeetings, awayFriends, awayRivals, awayEggs))
        t.putBoolean("LegacyTethers", legacyTethersFixed)
        t.putInt("Version", DATA_VERSION)
        t.put("Unlocked", ListTag().also { l -> unlocked.forEach { l.add(StringTag.valueOf(it)) } })
        t.put("TypeCounts", CompoundTag().also { c -> typeCounts.forEach { (k, v) -> c.putInt(k, v) } })
        t.putInt("Layout", LAYOUT_VERSION)
        t.putBoolean("Planned", planned)
        t.putInt("LayoutSalt", layoutSalt)
        t.putInt("PocketStyle", pocketStyle)
        t.putInt("CaveStyle", caveStyle)
        t.putInt("RouteStyle", routeStyle)
        t.putInt("EscapeStyle", escapeStyle)
        t.putInt("RiverStyle", riverStyle)
        t.putInt("LandmarkStyle", landmarkStyle)
        t.putInt("PlanRadius", planRadius)
        t.put("Habitats", CompoundTag().also { c ->
            habitats.forEach { (k, h) -> c.put(k, CompoundTag().also { e ->
                e.putInt("X", h.x); e.putInt("Z", h.z); e.putDouble("R", h.radial); e.putDouble("A", h.along); e.putDouble("T", h.angle)
            }) }
        })
        t.putInt("OldWall", oldWallRadius)
        val packed = IntArray((originY.size + 1) / 2) { i ->
            val a = originY[i * 2].toInt() and 0xFFFF
            val b = (if (i * 2 + 1 < originY.size) originY[i * 2 + 1].toInt() else Short.MIN_VALUE.toInt()) and 0xFFFF
            (a shl 16) or b
        }
        t.putIntArray("Origin", packed)
        return t
    }

    companion object {
        /** Valley options that start off: the owner turns them on (kept in ownerOff as "+key"). */
        val DEFAULT_OFF = setOf("fusioneggs")

        /** Bump to make existing sanctuaries rebuild their biomes after a generator change. */
        const val DATA_VERSION = 21

        /** 2: the region map (town, habitats, meadows and routes) instead of a ring of type biomes. */
        const val LAYOUT_VERSION = 2

        fun key(a: UUID, b: UUID): String = if (a < b) "$a|$b" else "$b|$a"

        fun load(t: CompoundTag, registries: net.minecraft.core.HolderLookup.Provider? = null): Sanctuary {
            val s = Sanctuary(
                id = t.getUUID("Id"),
                owner = t.getUUID("Owner"),
                ownerName = t.getString("OwnerName"),
                center = BlockPos.of(t.getLong("Center")),
                size = SanctuarySize.byOrdinal(t.getInt("Size")),
                state = runCatching { SanctuaryState.valueOf(t.getString("State")) }.getOrDefault(SanctuaryState.ACTIVE),
                seed = t.getLong("Seed"),
                slot = t.getInt("Slot"),
            )
            if (t.contains("PortalDim")) s.portalDim = t.getString("PortalDim")
            if (registries != null) t.getList("Basket", Tag.TAG_COMPOUND.toInt()).forEach { e ->
                val c = e as CompoundTag
                val slot = c.getInt("Slot")
                if (slot in 0 until s.basket.containerSize) s.basket.setItem(slot, net.minecraft.world.item.ItemStack.parse(registries, c.getCompound("Item")).orElse(net.minecraft.world.item.ItemStack.EMPTY))
            }
            if (registries != null) t.getList("Returns", Tag.TAG_COMPOUND.toInt()).forEach { e ->
                net.minecraft.world.item.ItemStack.parse(registries, e as CompoundTag).ifPresent { s.returns += it }
            }
            if (t.contains("BasketPos")) s.basketPos = BlockPos.of(t.getLong("BasketPos"))
            t.getLongArray("BerrySpots").forEach { s.berrySpots += it }
            run {
                val pos = t.getLongArray("PropPos")
                val kinds = t.getList("PropKind", Tag.TAG_STRING.toInt())
                for (i in pos.indices) if (i < kinds.size) s.props[pos[i]] = kinds.getString(i)
                val dp = t.getLongArray("DenPos")
                val di = t.getList("DenInfo", Tag.TAG_STRING.toInt())
                for (i in dp.indices) if (i < di.size) s.dens[dp[i]] = di.getString(i)
            }
            s.crowd = t.getInt("Crowd")
            s.heart = t.getInt("Heart")
            t.getList("Dex", Tag.TAG_STRING.toInt()).forEach { s.dex += it.asString }
            t.getList("DexHatched", Tag.TAG_STRING.toInt()).forEach { s.dexHatched += it.asString }
            t.getList("DexEvolved", Tag.TAG_STRING.toInt()).forEach { s.dexEvolved += it.asString }
            t.getCompound("DexFusions").let { c -> c.allKeys.forEach { k -> s.dexFusions[k] = c.getString(k) } }
            t.getList("DexPurified", Tag.TAG_STRING.toInt()).forEach { s.dexPurified += it.asString }
            t.getCompound("SizeRecords").let { c -> c.allKeys.forEach { k -> s.sizeRecords[k] = c.getString(k) } }
            s.entryFee = t.getInt("EntryFee")
            t.getCompound("Owed").let { c -> c.allKeys.forEach { k -> runCatching { s.owed[UUID.fromString(k)] = c.getLong(k) } } }
            t.getList("Guests", Tag.TAG_STRING.toInt()).forEach { e -> runCatching { s.guests += UUID.fromString(e.asString) } }
            t.getList("Resting", Tag.TAG_STRING.toInt()).forEach { e -> runCatching { s.resting += UUID.fromString(e.asString) } }
            t.getCompound("Fixtures").let { c -> c.allKeys.forEach { k -> s.fixtures[k] = c.getLongArray(k).toHashSet() } }
            if (t.contains("RaidDenZone")) { s.raidDen = t.getLong("RaidDen"); s.raidDenZone = t.getString("RaidDenZone"); s.raidDenUntil = t.getLong("RaidDenUntil") }
            s.ftbTeam = t.getBoolean("FtbTeam")
            t.getList("FtbAdded", Tag.TAG_STRING.toInt()).forEach { e -> runCatching { s.ftbAdded += UUID.fromString(e.asString) } }
            s.openToVisitors = t.getBoolean("OpenToVisitors")
            t.getLongArray("CrystalPos").forEach { s.crystals[it] = 0L }
            t.getList("TempBlocks", Tag.TAG_COMPOUND.toInt()).forEach { e -> val c = e as CompoundTag; runCatching {
                s.tempBlocks[c.getLong("P")] = TempBlock(net.minecraft.nbt.NbtUtils.readBlockState(net.minecraft.core.registries.BuiltInRegistries.BLOCK.asLookup(), c.getCompound("S")), c.getLong("U")) } }
            t.getLongArray("Meteorites").forEach { s.meteorites += it }
            t.getCompound("Finds").let { c -> c.allKeys.forEach { k -> k.toLongOrNull()?.let { s.finds[it] = c.getString(k) } } }
            t.getList("Away", Tag.TAG_COMPOUND.toInt()).forEach { e -> val c = e as CompoundTag; if (c.hasUUID("P")) runCatching { s.away[c.getUUID("P")] = AwayTrip.load(c) } }
            run { val dp = t.getLongArray("DigPos"); val da = t.getLongArray("DigAt"); for (i in dp.indices) if (i < da.size) s.digs[dp[i]] = da[i] }
            if (t.hasUUID("Guardian")) s.guardian = t.getUUID("Guardian")
            s.guardianSetAt = t.getLong("GuardianAt")
            t.getList("Visitors", Tag.TAG_COMPOUND.toInt()).forEach { e -> runCatching { com.rickygamer28.sanctuary.life.Visitor.load(e as CompoundTag) }.getOrNull()?.let { s.visitors += it } }
            t.getList("Requests", Tag.TAG_COMPOUND.toInt()).forEach { e -> runCatching { com.rickygamer28.sanctuary.life.Request.load(e as CompoundTag) }.getOrNull()?.let { s.requests += it } }
            run {
                val dp = t.getLongArray("DecorPos")
                val dk = t.getList("DecorKind", Tag.TAG_STRING.toInt())
                for (i in dp.indices) if (i < dk.size) s.decor[dp[i]] = dk.getString(i)
            }
            t.getList("DecorDone", Tag.TAG_STRING.toInt()).forEach { s.decorDone += it.asString }
            t.getCompound("HabitatPieces").let { c -> c.allKeys.forEach { k -> com.rickygamer28.sanctuary.world.HabitatUpgrades.Piece.load(c.getCompound(k))?.let { s.habitatPieces[k] = it } } }
            t.getList("LitLandmarks", Tag.TAG_STRING.toInt()).forEach { s.litLandmarks += it.asString }
            t.getCompound("Stats").let { c -> c.allKeys.forEach { k -> s.stats[k] = c.getInt(k) } }
            t.getList("Claimed", Tag.TAG_STRING.toInt()).forEach { s.claimed += it.asString }
            t.getList("BasketOff", Tag.TAG_STRING.toInt()).forEach { s.basketOff += it.asString }
            t.getList("OwnerOff", Tag.TAG_STRING.toInt()).forEach { s.ownerOff += it.asString }
            t.getList("GuestAllow", Tag.TAG_STRING.toInt()).forEach { s.guestAllow += it.asString }
            t.getList("Caretakers", Tag.TAG_STRING.toInt()).forEach { e -> runCatching { UUID.fromString(e.asString) }.getOrNull()?.let { s.caretakers += it } }
            t.getList("Reached", Tag.TAG_STRING.toInt()).forEach { s.reached += it.asString }
            if (t.contains("PortalPos")) s.portalPos = BlockPos.of(t.getLong("PortalPos"))
            t.getList("Members", Tag.TAG_COMPOUND.toInt()).forEach { e ->
                val c = e as CompoundTag
                val m = c.getUUID("Id")
                s.members += m
                s.memberNames[m] = c.getString("Name")
            }
            val res = t.getCompound("Residents")
            res.allKeys.forEach { k -> runCatching { s.residents[UUID.fromString(k)] = ResidentData.load(res.getCompound(k)) } }
            val rel = t.getCompound("Relationships")
            rel.allKeys.forEach { k -> s.relationships[k] = rel.getInt(k) }
            val version = t.getInt("Version")
            // version 9 → 10 only changed the Water biome: rebuild just that part (and the shores next to it)
            // (15: the lakes got deeper, only the lake is rebuilt; 16: caves in the Cave & mountain habitat, only it is rebuilt)
            // (17: the mountain always covers the caves; the Cave & mountain habitat and its borders are rebuilt)
            // (18: lakes, ponds and pools were filled in by mistake in 1.7.4–1.8.0; the watery habitats are rebuilt)
            // (19: the lake's swampy mangrove-delta look became a rocky coast; the lake is rebuilt)
            // (20: dens were left standing while the ground around them was rebuilt, and came out broken; they're
            // taken down and their spots rebuilt, below)
            // (21: the town got two more looks; valleys made before keep the classic town square)
            val onlyWater = version == 9 || version == 15 || version == 16 || version == 17 || version == 18 || version == 19 || version == 20
            if (onlyWater) when (version) {
                20 -> {}
                16, 17 -> s.rebuildZones += "rock"
                18 -> s.rebuildZones += listOf("water", "poison", "fairy", "ground", "ice")
                else -> s.rebuildZones += "water"
            }
            s.dressed = if (version >= DATA_VERSION || onlyWater) BitSet.valueOf(t.getLongArray("Dressed")) else BitSet()
            // (before the builder worked in waves, a dressed column was finished in one go)
            if (t.contains("Wipe")) s.wipe = BitSet.valueOf(t.getLongArray("Wipe"))
            s.decorated = if (t.contains("Decorated")) BitSet.valueOf(t.getLongArray("Decorated")) else s.dressed.clone() as BitSet
            s.furnished = if (t.contains("Furnished")) BitSet.valueOf(t.getLongArray("Furnished")) else s.dressed.clone() as BitSet
            s.meadow = if (version >= DATA_VERSION || onlyWater) BitSet.valueOf(t.getLongArray("Meadow")) else BitSet()
            s.oldWallRadius = t.getInt("OldWall")
            // the sizes got bigger: grow the valley like an expansion (old wall down, new wall and mountains further out)
            val savedRadius = if (t.contains("Radius")) t.getInt("Radius") else SanctuarySize.OLD_RADIUS.getOrElse(s.size.ordinal) { s.size.radius }
            if (savedRadius != s.size.radius && s.state == SanctuaryState.ACTIVE) {
                if (savedRadius < s.size.radius) s.oldWallRadius = savedRadius
                s.dressed = BitSet()
                s.meadow = BitSet()
                s.generationDirty = true
            }
            val packed = t.getIntArray("Origin")
            if (packed.isNotEmpty()) {
                s.originY = ShortArray(packed.size * 2) { i -> ((packed[i / 2] shr (if (i % 2 == 0) 16 else 0)) and 0xFFFF).toShort() }
            }
            t.getList("Events", Tag.TAG_STRING.toInt()).forEach { s.events.addLast(it.asString) }
            t.getList("Eggs", Tag.TAG_COMPOUND.toInt()).forEach { e -> runCatching { EggData.load(e as CompoundTag) }.getOrNull()?.let { s.eggs[it.id] = it } }
            t.getList("Families", Tag.TAG_COMPOUND.toInt()).forEach { e ->
                val c = e as CompoundTag
                runCatching { s.families[c.getUUID("Child")] = c.getUUID("A") to c.getUUID("B") }
            }
            val mt = t.getCompound("Mates")
            mt.allKeys.forEach { k -> s.mates[k] = mt.getLong(k) }
            val lm = t.getCompound("Landmarks")
            lm.allKeys.forEach { k -> s.landmarks[k] = lm.getLong(k) }
            s.legacyTethersFixed = t.getBoolean("LegacyTethers")
            t.getIntArray("Away").let { a -> if (a.size == 4) { s.awayMeetings = a[0]; s.awayFriends = a[1]; s.awayRivals = a[2]; s.awayEggs = a[3] } }
            val st = t.getCompound("StaleLandmarks")
            st.allKeys.forEach { k -> s.staleLandmarks[k] = st.getLong(k) }
            if (version < DATA_VERSION && version > 0 && !onlyWater) {
                s.berrySpots.clear()
                s.props.values.removeIf { !it.startsWith("player_") }
                s.dens.clear()
                // the terrain is being rebuilt: landmarks get rebuilt on the new ground too
                s.landmarks.forEach { (k, v) -> if (v != Long.MIN_VALUE) s.staleLandmarks[k] = v }
                s.landmarks.clear()
            }
            s.layoutSalt = t.getInt("LayoutSalt")
            s.pocketStyle = if (t.contains("PocketStyle")) t.getInt("PocketStyle") else 1
            s.caveStyle = if (t.contains("CaveStyle")) t.getInt("CaveStyle") else 1
            s.routeStyle = if (t.contains("RouteStyle")) t.getInt("RouteStyle") else 1
            s.escapeStyle = if (t.contains("EscapeStyle")) t.getInt("EscapeStyle") else 1
            s.riverStyle = if (t.contains("RiverStyle")) t.getInt("RiverStyle") else 1
            s.landmarkStyle = if (t.contains("LandmarkStyle")) t.getInt("LandmarkStyle") else 1
            s.planRadius = t.getInt("PlanRadius")
            if (t.getInt("Layout") >= LAYOUT_VERSION) {
                s.planned = t.getBoolean("Planned")
                val hc = t.getCompound("Habitats")
                hc.allKeys.forEach { k ->
                    val e = hc.getCompound(k)
                    s.habitats[k] = com.rickygamer28.sanctuary.world.ZoneLayout.Habitat(e.getInt("X"), e.getInt("Z"), e.getDouble("R"), e.getDouble("A"), e.getDouble("T"))
                }
            }
            // planned for a smaller valley (or before habitats filled the whole valley): plan it again and rebuild
            if (s.planned && s.state == SanctuaryState.ACTIVE && s.planRadius != s.size.radius) {
                s.planned = false
                s.habitats.clear()
                s.rebuild()
                s.landmarks.forEach { (k, v) -> if (v != Long.MIN_VALUE) s.staleLandmarks[k] = v }
                s.landmarks.clear()
            }
            // made before the region map existed (a ring of type biomes): lay it out as a region and rebuild
            if (t.getInt("Layout") < LAYOUT_VERSION && s.state == SanctuaryState.ACTIVE && version > 0) {
                s.planned = false
                s.habitats.clear()
                s.dressed = BitSet()
                s.meadow = BitSet()
                s.generationDirty = true
                s.needsCheck = true
                s.berrySpots.clear()
                s.props.values.removeIf { !it.startsWith("player_") }
                s.dens.clear()
                s.landmarks.forEach { (k, v) -> if (v != Long.MIN_VALUE) s.staleLandmarks[k] = v }
                s.landmarks.clear()
            }
            // which habitats were awake (so a server start doesn't take them all for ones that just woke up)
            if (t.contains("Unlocked")) {
                s.unlocked = linkedSetOf("normal") + t.getList("Unlocked", Tag.TAG_STRING.toInt()).map { it.asString }
                s.unlockedSaved = true
                s.unlockedChanged = false
            }
            t.getCompound("TypeCounts").let { c -> if (c.allKeys.isNotEmpty()) s.typeCounts = c.allKeys.associateWith { c.getInt(it) } }
            val vars = t.getCompound("Variants")
            vars.allKeys.forEach { k -> s.variants[k] = vars.getInt(k) }
            val homes = t.getCompound("CustomHomes")
            homes.allKeys.forEach { k -> s.customHomes[k] = homes.getString(k) }
            t.getList("CustomPockets", 8).forEach { s.customPockets += it.asString }
            t.getCompound("CustomSubs").let { c -> c.allKeys.forEach { k -> s.customSubs[k] = c.getDouble(k) } }
            s.customTerrain = t.getInt("CustomTerrain")
            if (version in 1..20 && s.dens.isNotEmpty()) com.rickygamer28.sanctuary.world.Dens.demolishAll(s)
            if (version in 1..20) s.variants[com.rickygamer28.sanctuary.world.ZoneLayout.HUB] = 0
            return s
        }
    }
}
