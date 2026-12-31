package com.rickygamer28.sanctuary.life

import com.cobblemon.mod.common.Cobblemon
import com.cobblemon.mod.common.CobblemonMemories
import com.cobblemon.mod.common.entity.pokemon.PokemonEntity
import com.cobblemon.mod.common.pokemon.Pokemon
import com.rickygamer28.sanctuary.CobblemonSanctuary
import com.rickygamer28.sanctuary.SanctuaryConfig
import com.rickygamer28.sanctuary.Sanctuaries
import com.rickygamer28.sanctuary.data.Sanctuary
import com.rickygamer28.sanctuary.data.SanctuaryData
import com.rickygamer28.sanctuary.data.SanctuaryState
import com.rickygamer28.sanctuary.world.SanctuaryGenerator
import com.rickygamer28.sanctuary.world.TypeLogic
import com.rickygamer28.sanctuary.world.ZoneLayout
import net.minecraft.core.BlockPos
import net.minecraft.server.level.ServerLevel
import net.minecraft.server.level.ServerPlayer
import net.minecraft.world.entity.ai.memory.MemoryModuleType
import net.minecraft.world.entity.ai.memory.WalkTarget
import net.minecraft.world.level.levelgen.Heightmap
import java.util.UUID
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

/** A Pokémon in a member's PC that lives in the sanctuary. */
class RosterEntry(val pokemon: Pokemon, val owner: UUID, val ownerName: String, val pcId: UUID)

/** A resident that is currently spawned as an entity. */
class LiveResident(
    val pokemonId: UUID,
    val owner: UUID,
    val entity: PokemonEntity,
    val tethering: SanctuaryTethering,
) {
    var home: String? = null
    var second: String? = null
    /**
     * The mark its trainer gave it, as it was when it came out. Some mods put their own mark back on a Pokémon each time
     * it appears (alphas); residents appear often, so the trainer's choice is kept while it lives here.
     */
    var mark: com.cobblemon.mod.common.api.mark.Mark? = null
    /** A friend it's spending time with (Bonds), whether it leads (the other follows), and until when. */
    var companion: UUID? = null
    var leads = false
    var companionUntil = 0L
    /** When it was first seen boxed in by blocks (0: it isn't). */
    var stuckSince: Long = 0L
    var flyer = false
    var busyUntil = 0L
    var nextMeetAt = 0L
    var visitZone: String? = null
    var visitUntil = 0L
    val waypoints = ArrayDeque<BlockPos>()
    var migrating = false
    var migrateUntil = 0L
    var lastLeash = 0L
    /** A newborn follows its parents around for a while after hatching. */
    var followParents: Pair<UUID, UUID>? = null
    var followUntil = 0L
    /** Asleep for the night, and where it's heading to sleep next to a friend. */
    var napping = false
    var napSpot: BlockPos? = null
    var napGoalUntil = 0L
    /** Heading to a berry tree for a meal. */
    var snackSpot: BlockPos? = null
    var snackUntil = 0L
    /** Can't go on land: stays in the water. */
    var swimmer = false
    /** When a swimmer was first seen out of the water (0 = in the water). */
    var strandedSince = 0L
    /** How it behaves, from its nature. */
    var personality = Personality.NEUTRAL
    /** Heading to a spot (a log, a pool…), and what it's doing there once it arrives. */
    var propSpot: BlockPos? = null
    var propStand: BlockPos? = null
    var propKind: String? = null
    var propUntil = 0L
    var activityKind: String? = null
    var activityAt: BlockPos? = null
    var activityUntil = 0L
    /** A short daytime doze (laid-back Pokémon especially). */
    var dozeUntil = 0L
    /** Last time a visit made it fonder of its trainer. */
    var lastFondAt = -100000L
    /** Came over to greet its trainer, and follows them until then. */
    var greetPlayer: UUID? = null
    var greetUntil = 0L
    var greeted = false
    /** Going back to rest: walking into a den (or out of sight, or diving), then gone. */
    var leaving = false
    /** Lives in a little pocket of its habitat out in another area instead of in the habitat itself. */
    var pocket: ZoneLayout.Pocket? = null
    /** Lives down in the caves of the Cave & mountain habitat. */
    var cave = false
    var leaveTarget: BlockPos? = null
    var leaveSince = 0L
    val pokemon: Pokemon get() = entity.pokemon
    val name get() = entity.pokemon.getDisplayName(false).string
}

/** Runtime state of one sanctuary (not saved; rebuilt from the PCs). */
class SanctuaryRuntime(val id: UUID) {
    /** Whether players were in the sanctuary last second (to greet the next visitor with a summary). */
    var hadPlayers = false
    val live = HashMap<UUID, LiveResident>()
    var roster: List<RosterEntry> = emptyList()
    /** Residents away on an expedition (still theirs, just not in the valley right now). */
    var away: List<RosterEntry> = emptyList()
    var rosterAt = -100000L
    var rosterDirty = true
    var shuffleSeed = 0L
    var shuffleAt = 0L
    /** Whether it was night at the last shift change (null before the first one). */
    var shiftNight: Boolean? = null
    /** When a resident last came out of each den. */
    val denUsed = HashMap<Long, Long>()
    var gatherUntil = 0L
    /** The guardian is out on its Rise right now (dawn or dusk). */
    var guardianOut = false
    val scenes = ArrayList<Scene>()
    var anchors: Map<String, Pair<Int, Int>> = emptyMap()
    var outlineUntil = 0L
    /** The roster being counted by type, a slice a second on big rosters (null when it's done), and how far it got. */
    var counting: List<RosterEntry>? = null
    var countedTo = 0
    val countsSoFar = HashMap<String, Int>()
    val customSoFar = HashMap<String, Int>()
}

object Residents {
    /** The custom types' ground shape now (see Sanctuary.customTerrain). */
    private const val CUSTOM_TERRAIN = 2
    private val runtimes = HashMap<UUID, SanctuaryRuntime>()

    fun runtime(s: Sanctuary): SanctuaryRuntime = runtimes.getOrPut(s.id) { SanctuaryRuntime(s.id) }
    fun runtimeOrNull(id: UUID): SanctuaryRuntime? = runtimes[id]

    // ------------------------------------------------------------------ main tick

    fun tick(level: ServerLevel, data: SanctuaryData, s: Sanctuary) {
        val now = level.gameTime
        val rt = runtime(s)
        val players = playersNear(level, s)

        if (s.state == SanctuaryState.PREVIEW) {
            if (now % 100L == 0L) com.rickygamer28.sanctuary.Perf.time("residents.roster") { refreshRoster(level, s, rt, now) } else if (now % 20L == 0L && rt.counting != null) com.rickygamer28.sanctuary.Perf.time("residents.rosterCount") { countSlice(level, s, rt, COUNT_SLICE) }
            return
        }

        if (players.isNotEmpty()) {
            com.rickygamer28.sanctuary.Perf.time("residents.generator") { SanctuaryGenerator.tick(level, data, s) }
            if (now % 100L == 0L) com.rickygamer28.sanctuary.Sanctuaries.ensureCenterCore(level, s)
        }

        // scenes run every tick so animations line up
        com.rickygamer28.sanctuary.Perf.time("residents.scenes") { Scenes.tick(level, s, rt, now) }

        if ((now + (s.id.hashCode() and 15)) % 20L != 0L) return
        LoadGuard.building = SanctuaryGenerator.isGrowing(s)
        LoadGuard.tick(level.server, now)

        // (a big roster is counted a slice a second rather than all at once)
        if (rt.counting != null && !rt.rosterDirty) com.rickygamer28.sanctuary.Perf.time("residents.rosterCount") { countSlice(level, s, rt, COUNT_SLICE) }
        else if (rt.rosterDirty || now - rt.rosterAt > 200) com.rickygamer28.sanctuary.Perf.time("residents.roster") { refreshRoster(level, s, rt, now) }
        com.rickygamer28.sanctuary.Perf.time("residents.cleanUp") { cleanUp(rt) }
        com.rickygamer28.sanctuary.Perf.time("residents.gathering") { Gathering.tick(level, s, rt, now) }
        com.rickygamer28.sanctuary.Perf.time("residents.legends") { Legends.tick(level, s, rt, now) }
        com.rickygamer28.sanctuary.Perf.time("residents.sparkle") { com.rickygamer28.sanctuary.compat.ShinyDays.tick(level, s, rt, now) }
        com.rickygamer28.sanctuary.Perf.time("residents.growth") { Growth.tick(level, s, rt, now) }
        com.rickygamer28.sanctuary.Perf.time("residents.milestones") { Milestones.tick(level, s, rt, now) }
        com.rickygamer28.sanctuary.Perf.time("residents.requests") { Requests.tick(level, s, rt, now) }
        com.rickygamer28.sanctuary.Perf.time("residents.hatchery") { Families.hatcheryTick(level, s, now) }
        com.rickygamer28.sanctuary.Perf.time("residents.rank") { Rank.tick(level, s, rt, now) }
        if (players.isNotEmpty()) com.rickygamer28.sanctuary.Perf.time("residents.migrations") { Migrations.tick(level, s, rt, now) }
        com.rickygamer28.sanctuary.Perf.time("residents.visitors") { Visitors.tick(level, s, rt, now, players) }
        com.rickygamer28.sanctuary.Perf.time("residents.trainerVisits") { com.rickygamer28.sanctuary.compat.TrainerVisits.tick(level, s, now, players) }
        com.rickygamer28.sanctuary.Perf.time("residents.guardian") { Guardian.tick(level, s, rt, now, players) }
        com.rickygamer28.sanctuary.Perf.time("residents.dex") { Dex.tick(s, rt, now) }
        com.rickygamer28.sanctuary.Perf.time("residents.nightEvents") { NightEvents.tick(level, s, rt, now, players) }
        com.rickygamer28.sanctuary.Perf.time("residents.digs") { Digs.tick(level, s, rt, now, players) }
        com.rickygamer28.sanctuary.Perf.time("residents.contests") { Contests.tick(level, s, rt, now, players) }
        com.rickygamer28.sanctuary.Perf.time("residents.activities") { Activities.tick(level, s, rt, now, players) }
        com.rickygamer28.sanctuary.Perf.time("residents.expeditions") { Expeditions.tick(level, s, rt, now, players) }
        com.rickygamer28.sanctuary.Perf.time("residents.bonds") { Bonds.tick(level, s, rt, now) }
        com.rickygamer28.sanctuary.Perf.time("residents.evolving") { Evolving.tick(level, s, rt, now) }
        com.rickygamer28.sanctuary.Perf.time("residents.shadows") { com.rickygamer28.sanctuary.compat.ShadowedHearts.tick(level, s, rt, now) }
        com.rickygamer28.sanctuary.Perf.time("residents.raids") { com.rickygamer28.sanctuary.compat.RaidDens.tick(level, s, rt, now, players) }
        com.rickygamer28.sanctuary.Perf.time("residents.merchant") { com.rickygamer28.sanctuary.compat.CobbleDollars.merchantTick(level, s, now, players) }
        com.rickygamer28.sanctuary.Perf.time("residents.mapOverlay") { com.rickygamer28.sanctuary.compat.MapOverlay.tick(level, s, now, players) }
        com.rickygamer28.sanctuary.Perf.time("residents.moon") { com.rickygamer28.sanctuary.compat.MoonEvents.tick(level, s, now, players) }
        if (players.isEmpty()) {
            com.rickygamer28.sanctuary.Perf.time("residents.despawnAll") { despawnAll(rt) }
            Visitors.hideAll(s)
            rt.hadPlayers = false
            com.rickygamer28.sanctuary.Perf.time("residents.awayLife") { AwayLife.tick(level, s, rt, now) }
            return
        }
        if (!rt.hadPlayers) {
            rt.hadPlayers = true
            AwayLife.welcome(s, players)
        }
        com.rickygamer28.sanctuary.Perf.time("residents.spawns") { updateSpawns(level, s, rt, players, now) }
        com.rickygamer28.sanctuary.Perf.time("residents.greeting") { Greeting.tick(level, s, rt, players, now) }
        com.rickygamer28.sanctuary.Perf.time("residents.behaviour") { Behaviour.tickSecond(level, s, rt, now) }
        com.rickygamer28.sanctuary.Perf.time("residents.megas") { MegaCompat.sweep(rt.live.values.map { it.entity }, now) }
        com.rickygamer28.sanctuary.Perf.time("residents.families") { Families.tickSecond(level, s, rt, now) }
    }

    private fun playersNear(level: ServerLevel, s: Sanctuary): List<ServerPlayer> {
        val r = (s.size.radius + com.rickygamer28.sanctuary.Sanctuaries.RIM + 32).toDouble()
        return level.players().filter {
            val dx = it.x - s.center.x
            val dz = it.z - s.center.z
            dx * dx + dz * dz < r * r
        }
    }

    // ------------------------------------------------------------------ marks

    private const val ALPHA_MARK = "cobblemon:mark_alpha"
    /** Residents seen since the server started (their marks are as Cobblemon loaded them until then). */
    private val markSeen = HashSet<UUID>()
    private var markServer: Any? = null

    /**
     * The mark a trainer chose for an alpha is kept across restarts: Cobblemon puts the Alpha mark back on an alpha
     * every time it loads one (and with it the red eyes, which come with that mark). The choice is remembered here,
     * and put back the first time the sanctuary sees it after a start. Returns true if anything was remembered.
     */
    fun keepMarks(server: Any, s: Sanctuary, entries: List<RosterEntry>): Boolean {
        if (markServer !== server) { markSeen.clear(); markServer = server }
        var changed = false
        for (e in entries) {
            val pk = e.pokemon
            if (!pk.isAlpha) continue
            val cur = pk.activeMark?.identifier?.toString() ?: "-"
            val data = s.resident(pk.uuid)
            if (markSeen.add(pk.uuid)) {
                // just loaded: back to the Alpha mark, whatever its trainer chose. Their choice goes back on
                val saved = data.mark
                if (saved != null && saved != cur && cur == ALPHA_MARK) {
                    val m = if (saved == "-") null else runCatching { com.cobblemon.mod.common.api.mark.Marks.getByIdentifier(net.minecraft.resources.ResourceLocation.parse(saved)) }.getOrNull()
                    if (saved == "-" || (m != null && m in pk.marks)) {
                        runCatching { pk.activeMark = m }
                        rt(s)?.live?.get(pk.uuid)?.mark = m
                        continue
                    }
                }
            }
            // the trainer's choice, as it is now
            if (data.mark != cur) { data.mark = cur; changed = true }
        }
        return changed
    }

    private fun rt(s: Sanctuary): SanctuaryRuntime? = runCatching { runtime(s) }.getOrNull()

    // ------------------------------------------------------------------ roster

    fun refreshRoster(level: ServerLevel, s: Sanctuary, rt: SanctuaryRuntime, now: Long) {
        val server = level.server
        val list = ArrayList<RosterEntry>()
        val awayList = ArrayList<RosterEntry>()
        var freed = 0
        var pcsOk = true
        for (member in s.allMembers()) {
            val pc = runCatching { Cobblemon.storage.getPC(member, server.registryAccess()) }.getOrNull() ?: run { pcsOk = false; null } ?: continue
            val name = if (member == s.owner) s.ownerName else s.memberNames[member] ?: "?"
            for (pokemon in pc) {
                val ours = rt.live[pokemon.uuid]
                val tether = pokemon.tetheringId
                if (tether != null && (ours == null || ours.tethering.tetheringId != tether)) {
                    // still linked to the sanctuary from before the game closed (or crashed): bring it back.
                    // Only the sanctuary's own last link: any other is a pasture's (Cobblemon's or another mod's), left alone.
                    val left = pokemon.entity == null && tether == s.residents[pokemon.uuid]?.tether
                    if (!left) continue // out in a pasture
                    pokemon.tetheringId = null
                    freed++
                }
                // away on an expedition: still a resident, but not in the valley until it's back
                if (Expeditions.isAway(s, pokemon.uuid)) { awayList += RosterEntry(pokemon, member, name, pc.uuid); continue }
                list += RosterEntry(pokemon, member, name, pc.uuid)
            }
        }
        rt.roster = list
        rt.away = awayList
        if (keepMarks(server, s, list + awayList)) com.rickygamer28.sanctuary.Sanctuaries.data(level).setDirty()
        rt.rosterAt = now
        rt.rosterDirty = false
        if (pcsOk && !s.legacyTethersFixed) s.legacyTethersFixed = true
        if (freed > 0) {
            CobblemonSanctuary.LOGGER.info("Sanctuary: {} Pokémon were still linked from last time and came back", freed)
            Sanctuaries.data(level).setDirty()
        }

        // counting them by type: all at once for a usual roster, a slice a second for a big one
        rt.counting = list
        rt.countedTo = 0
        rt.countsSoFar.clear()
        rt.customSoFar.clear()
        countSlice(level, s, rt, if (list.size <= COUNT_SLICE * 2) Int.MAX_VALUE else COUNT_SLICE)
    }

    /** Residents counted by type per second, on a big roster. */
    private const val COUNT_SLICE = 300

    /** Counts the next [budget] residents by type; when all are counted, the habitats are updated. */
    private fun countSlice(level: ServerLevel, s: Sanctuary, rt: SanctuaryRuntime, budget: Int) {
        val list = rt.counting ?: return
        val end = if (budget == Int.MAX_VALUE) list.size else minOf(list.size, rt.countedTo + budget)
        for (i in rt.countedTo until end) {
            val e = list[i]
            val types = runCatching { TypeLogic.zoneTypes(e.pokemon, s) }.getOrDefault(emptyList())
            for (t in types.toSet()) rt.countsSoFar[t] = (rt.countsSoFar[t] ?: 0) + 1
            // custom types (other mods'): how many Pokémon each has, for giving it a place of its own
            for (t in runCatching { TypeLogic.customTypes(e.pokemon) }.getOrDefault(emptyList()).toSet()) rt.customSoFar[t] = (rt.customSoFar[t] ?: 0) + 1
        }
        rt.countedTo = end
        if (end < list.size) return
        rt.counting = null
        countsDone(level, s, rt, list, HashMap(rt.countsSoFar), HashMap(rt.customSoFar))
    }

    /** Whether [zone]'s ground is built as a sleeping meadow (or not built yet). */
    private fun builtAsleep(s: Sanctuary, zone: String): Boolean {
        val spot = s.habitats[zone]?.let { it.x to it.z }
            ?: ZoneLayout.pockets(s).firstOrNull { it.zone == zone }?.let { it.x to it.z }
            ?: return true
        val idx = com.rickygamer28.sanctuary.world.ColumnOrder.indexOf(spot.first - s.center.x, spot.second - s.center.z)
        return idx < 0 || !s.dressed.get(idx) || s.meadow.get(idx)
    }

    private fun countsDone(level: ServerLevel, s: Sanctuary, rt: SanctuaryRuntime, list: List<RosterEntry>, counts: HashMap<String, Int>, customCounts: HashMap<String, Int>) {
        val ring = ZoneLayout.zonesOf(s)
        s.customCounts = customCounts
        val unlocked = linkedSetOf(ZoneLayout.HUB) + counts.keys.filter { it in ring } + s.customPockets + s.customSubs.keys
        // a save from before the awake habitats were kept: the first count after loading only treats as new the
        // habitats still built as sleeping meadow (the others were awake already, and stay as they are)
        val firstOfOldSave = !s.unlockedSaved && s.planned && s.dressed.cardinality() > 0
        if (firstOfOldSave) s.unlocked = linkedSetOf(ZoneLayout.HUB) + (unlocked - ZoneLayout.HUB).filter { !builtAsleep(s, it) }
        s.unlockedSaved = true
        val newTypes = unlocked - s.unlocked
        val cavesChange = s.state == SanctuaryState.ACTIVE && s.planned && s.caveStyle >= 2 &&
            com.rickygamer28.sanctuary.world.Caves.MOUNTAINS.any { (it in unlocked) != (it in s.unlocked) }
        val grew = counts.any { (t, c) -> c > (s.typeCounts[t] ?: 0) }
        if (s.state == SanctuaryState.ACTIVE) {
            newTypes.filter { it != ZoneLayout.HUB && s.unlocked.size > 1 && it in s.habitats }.forEach { s.logEvent("The ${zoneName(it)} woke up!") }
        }
        s.typeCounts = counts
        s.residentCount = list.size + rt.away.size
        s.unlocked = unlocked
        if (newTypes.isNotEmpty()) s.unlockedChanged = true
        // the pockets of a habitat that just woke up get built too
        if (s.planned && s.state == SanctuaryState.ACTIVE) s.rebuildZones += newTypes.filter { it != ZoneLayout.HUB && ZoneLayout.pockets(s).any { p -> p.zone == it } }
        // a habitat waking up in its place: it and the strip along its borders (which blends into it) are built again
        if (s.planned && s.state == SanctuaryState.ACTIVE) s.rebuildZones += newTypes.filter { it != ZoneLayout.HUB && it in s.habitats }
        if (newTypes.isNotEmpty() || grew) s.generationDirty = true
        if (cavesChange) com.rickygamer28.sanctuary.world.SanctuaryGenerator.redoCaves(s)
        planRegion(s, counts, customCounts)
        rt.anchors = unlocked.associateWith { ZoneLayout.anchor(s, it) }
    }

    /**
     * The region map: laid out the first time (and after a Reshape) from how many residents live in each habitat;
     * a habitat that wakes up later is fitted into a free meadow without moving the others.
     */
    private fun planRegion(s: Sanctuary, counts: Map<String, Int>, customCounts: Map<String, Int> = emptyMap()) {
        if (s.state != SanctuaryState.ACTIVE) return
        // custom types with enough Pokémon (and the owner hasn't sent them to live elsewhere) want a habitat of their own
        val need = com.rickygamer28.sanctuary.world.CustomTypes.habitatNeed(counts)
        val ownWanted = customCounts.filter { (t, n) -> n >= need && com.rickygamer28.sanctuary.world.CustomTypes.wantsOwn(s, t) }
        if (!s.planned) {
            s.pocketStyle = 2
            s.caveStyle = 2
            s.habitats.clear()
            s.habitats.putAll(ZoneLayout.plan(s, counts + ownWanted))
            s.planned = true
            s.planRadius = s.size.radius
            s.generationDirty = true
            updatePockets(s, customCounts)
            return
        }
        // a custom type's habitat that's small next to the others goes back to being a sub-biome (a little under the
        // mark, so it doesn't come and go)
        for (zone in s.habitats.keys.filter { com.rickygamer28.sanctuary.world.CustomTypes.isCustom(it) }) {
            val n = customCounts[zone] ?: 0
            if (n >= need * 0.75 && com.rickygamer28.sanctuary.world.CustomTypes.wantsOwn(s, zone)) continue
            val hb = s.habitats.remove(zone) ?: continue
            s.rebuildZones += zone
            s.rebuildZones += "circle:${hb.x},${hb.z},${"%.0f".format(java.util.Locale.ROOT, maxOf(hb.radial, hb.along))}"
            s.generationDirty = true
            com.rickygamer28.sanctuary.world.Dens.demolishZone(zone, s)
        }
        for ((zone, n) in ZoneLayout.HABITATS.associateWith { counts[it] ?: 0 } + ownWanted) {
            if (n <= 0 || zone in s.habitats) continue
            if (zone in s.noRoomFor) continue
            val hb = ZoneLayout.fitIn(s, zone, n) ?: run {
                // no room for it until the next Reshape (its Pokémon live in the habitat that suits them meanwhile)
                if (com.rickygamer28.sanctuary.world.CustomTypes.isCustom(zone)) {
                    s.noRoomFor += zone
                    s.logEvent("The ${zoneName(zone)} is ready to appear, but there's no room left: it will on the next Reshape.")
                }
                null
            } ?: continue
            s.habitats[zone] = hb
            s.rebuildZones += zone
            s.generationDirty = true
            s.logEvent("A new habitat appeared in the valley: the ${zoneName(zone)}!")
        }
        shrinkCustom(s, customCounts)
        updatePockets(s, customCounts)
        // the custom types' ground got a new shape (gentle passes where the routes run): built again, once
        // the desert's dunes (and the Dry savanna's own land) were reshaped: rebuild them once
        if ((s.stats["desertShape"] ?: 0) < 2) {
            s.stats["desertShape"] = 2
            if ("ground" in s.habitats && s.planned) {
                s.rebuildZones += "ground"
                for (p in ZoneLayout.pockets(s)) if (p.zone == "ground") s.rebuildZones += if (p.sub) "circle:${p.x},${p.z},${p.r + 6}" else "pocket:${p.x},${p.z}"
                s.generationDirty = true
            }
        }
        if (s.customTerrain < CUSTOM_TERRAIN) {
            s.customTerrain = CUSTOM_TERRAIN
            for (zone in s.habitats.keys) if (com.rickygamer28.sanctuary.world.CustomTypes.isCustom(zone)) s.rebuildZones += zone
            for (p in ZoneLayout.pockets(s)) if (com.rickygamer28.sanctuary.world.CustomTypes.isCustom(p.zone))
                s.rebuildZones += if (p.sub) "circle:${p.x},${p.z},${p.r + 6}" else "pocket:${p.x},${p.z}"
            s.generationDirty = true
        }
    }

    /**
     * A custom type's habitat laid out bigger than its Pokémon need (by an older version) shrinks where it is; the
     * land it gives back becomes meadow again.
     */
    private fun shrinkCustom(s: Sanctuary, customCounts: Map<String, Int>) {
        for ((zone, hb) in s.habitats.entries.toList()) {
            if (!com.rickygamer28.sanctuary.world.CustomTypes.isCustom(zone)) continue
            val n = customCounts[zone] ?: continue
            val want = ZoneLayout.customSize(s, s.typeCounts, n).coerceAtLeast(22.0)
            if (hb.size() <= want * 1.15) continue
            // keeping its shape (longer one way than the other) and where it is
            val k = want / hb.size()
            s.habitats[zone] = ZoneLayout.Habitat(hb.x, hb.z, hb.radial * k, hb.along * k, hb.angle)
            s.rebuildZones += zone
            s.rebuildZones += "circle:${hb.x},${hb.z},${"%.0f".format(java.util.Locale.ROOT, maxOf(hb.radial, hb.along))}"
            s.generationDirty = true
            com.rickygamer28.sanctuary.world.Dens.demolishZone(zone, s)
        }
        // and ones that run into a neighbour (laid out by an older version) pull back from it
        val before = s.habitats.toMap()
        for (zone in ZoneLayout.separateCustom(s.habitats)) {
            val hb = before[zone] ?: continue
            s.rebuildZones += zone
            s.rebuildZones += "circle:${hb.x},${hb.z},${"%.0f".format(java.util.Locale.ROOT, maxOf(hb.radial, hb.along))}"
            s.generationDirty = true
            com.rickygamer28.sanctuary.world.Dens.demolishZone(zone, s)
        }
    }

    /**
     * Builds again only what changed since [before]: pockets that changed hands, and sub-biomes that came, went,
     * grew or moved. Returns the pockets now.
     */
    fun rebuildChanged(s: Sanctuary, before: List<ZoneLayout.Pocket>): List<ZoneLayout.Pocket> {
        val after = ZoneLayout.pockets(s)
        fun sig(p: ZoneLayout.Pocket) = "${p.x},${p.z},${p.r},${p.zone}"
        val oldSigs = before.map { sig(it) }.toSet()
        val newSigs = after.map { sig(it) }.toSet()
        for (p in before + after) {
            if (sig(p) in oldSigs && sig(p) in newSigs) continue
            if (p.sub) s.rebuildZones += "circle:${p.x},${p.z},${p.r + 6}" else s.rebuildZones += "pocket:${p.x},${p.z}"
            // (a sub-biome that moved or grew: its dens go up again on the new ground)
            if (p.sub) com.rickygamer28.sanctuary.world.Dens.demolishZone(p.zone, s)
            s.generationDirty = true
        }
        return after
    }

    /**
     * Custom types grow in stages: with a few Pokémon a pocket of their own inside the habitat they live in, with more
     * a sub-biome (a district of that habitat, growing with them), and with lots a habitat of their own in the ring.
     */
    private fun updatePockets(s: Sanctuary, customCounts: Map<String, Int>) {
        val pockets = HashSet<String>()
        val subs = HashMap<String, Double>()
        val pocketMin = com.rickygamer28.sanctuary.world.CustomTypes.pocketMin()
        val subMin = com.rickygamer28.sanctuary.world.CustomTypes.subMin()
        val need = com.rickygamer28.sanctuary.world.CustomTypes.habitatNeed(s.typeCounts)
        for ((t, n) in customCounts) {
            if (t in s.habitats || !com.rickygamer28.sanctuary.world.CustomTypes.wantsOwn(s, t)) continue
            when {
                n >= subMin -> {
                    // how far it's grown towards a habitat of its own (in tenths, so it doesn't rebuild for every Pokémon)
                    val grow = ((n - subMin).toDouble() / (need - subMin).coerceAtLeast(1)).coerceIn(0.0, 1.0)
                    subs[t] = kotlin.math.round(grow * 5) / 5.0
                }
                n >= pocketMin -> pockets += t
            }
        }
        if (pockets == s.customPockets.toSet() && subs == s.customSubs.toMap()) return
        val before = ZoneLayout.pockets(s)
        val addedPockets = pockets - s.customPockets
        val addedSubs = subs.keys - s.customSubs.keys
        val gone = (s.customPockets + s.customSubs.keys) - (pockets + subs.keys)
        s.customPockets.clear(); s.customPockets += pockets
        s.customSubs.clear(); s.customSubs.putAll(subs)
        s.unlocked = s.unlocked - gone + pockets + subs.keys
        val after = rebuildChanged(s, before)
        for (t in addedPockets) {
            val p = after.firstOrNull { it.zone == t } ?: continue
            s.logEvent("A little ${com.rickygamer28.sanctuary.world.CustomTypes.pocketName(t)} appeared in the ${zoneName(p.host)}!")
        }
        for (t in addedSubs) {
            val p = after.firstOrNull { it.zone == t } ?: continue
            s.logEvent("The ${com.rickygamer28.sanctuary.world.CustomTypes.subName(t)} grew into a part of the ${zoneName(p.host)} of its own!")
        }
    }

    // ------------------------------------------------------------------ spawning

    private fun cleanUp(rt: SanctuaryRuntime) {
        val it = rt.live.values.iterator()
        while (it.hasNext()) {
            val r = it.next()
            val gone = r.entity.isRemoved || r.entity.pokemon.tetheringId != r.tethering.tetheringId
            if (gone) it.remove()
        }
    }

    /** How many residents can be out at once in a sanctuary of [size]. */
    fun spawnCap(size: com.rickygamer28.sanctuary.data.SanctuarySize): Int = when (size) {
        com.rickygamer28.sanctuary.data.SanctuarySize.SMALL -> SanctuaryConfig.spawnCapSmall.get()
        com.rickygamer28.sanctuary.data.SanctuarySize.MEDIUM -> SanctuaryConfig.spawnCapMedium.get()
        com.rickygamer28.sanctuary.data.SanctuarySize.LARGE -> SanctuaryConfig.spawnCapLarge.get()
        com.rickygamer28.sanctuary.data.SanctuarySize.HUGE -> SanctuaryConfig.spawnCapHuge.get()
    }

    /** How many of this sanctuary's residents are out at once, with its crowd setting. */
    fun spawnCap(s: Sanctuary): Int {
        val base = spawnCap(s.size)
        if (!SanctuaryConfig.allowBigCrowds.get()) return base
        return when (s.crowd) {
            1 -> (base * SanctuaryConfig.crowdMoreMultiplier.get()).toInt()
            2 -> maxOf(base, SanctuaryConfig.crowdEveryoneMax.get())
            else -> base
        }
    }

    private fun updateSpawns(level: ServerLevel, s: Sanctuary, rt: SanctuaryRuntime, players: List<ServerPlayer>, now: Long) {
        val cap = spawnCap(s)
        val everyone = s.crowd == 2 && SanctuaryConfig.allowBigCrowds.get()
        val range = SanctuaryConfig.spawnRange.get().toDouble()
        // shift change at dusk and dawn (and now and then in between): a different set of residents comes out
        val night = Routines.isNight(level)
        val rotate = SanctuaryConfig.rotationMinutes.get()
        if (rt.shiftNight != night || (rotate > 0 && now - rt.shuffleAt > 20L * 60 * rotate)) {
            if (rt.shiftNight == true && !night) Jobs.dawn(level, s)
            if (rt.shiftNight != null && rt.shiftNight != night) {
                s.logEvent(if (night) "Night fell: the night owls came out and the others went home to their dens." else "Morning came: the day crowd came out of their dens.")
            }
            rt.shiftNight = night
            rt.shuffleSeed = level.random.nextLong()
            rt.shuffleAt = now
        }
        val ring = ZoneLayout.ring(s)

        fun distToPlayers(zone: String?): Double {
            val (ax, az) = rt.anchors[zone ?: ZoneLayout.HUB] ?: (s.center.x to s.center.z)
            return players.minOf { val dx = it.x - ax; val dz = it.z - az; Math.sqrt(dx * dx + dz * dz) }
        }

        // group by biome, then take one from each nearby biome in turn so every biome gets residents out
        class Cand(val e: RosterEntry, val rank: Int, val shift: Int)
        val byZone = HashMap<String, MutableList<Cand>>()
        val zoneDist = HashMap<String, Double>()
        for (e in rt.roster) {
            // (kept in the PC by its trainer: it doesn't take a place out)
            if (kept(s, e.pokemon)) continue
            // fainted ones come out too: the sanctuary heals them when they appear
            val home = TypeLogic.homeZone(e.pokemon, s.residents[e.pokemon.uuid], ring, s)
            if (home != null && home !in s.unlocked) continue
            val key = home ?: "~travelers"
            val d = zoneDist.getOrPut(key) { distToPlayers(home) }
            if (!everyone && d > range + s.size.radius / 3.0) continue
            val rank = (e.pokemon.uuid.hashCode().toLong() xor rt.shuffleSeed).hashCode()
            // night owls come first at night and last by day
            val owl = runCatching { TypeLogic.currentTypes(e.pokemon).any { it == "ghost" || it == "dark" } }.getOrDefault(false)
            val shift = if (owl == night) 0 else 1
            byZone.getOrPut(key) { ArrayList() } += Cand(e, rank, shift)
        }
        val queues = byZone.entries.sortedBy { zoneDist[it.key] ?: 0.0 }.map { ArrayDeque(it.value.sortedWith(compareBy({ c -> c.shift }, { c -> c.rank }))) }
        val wanted = ArrayList<RosterEntry>()
        while (wanted.size < cap && queues.any { it.isNotEmpty() }) {
            for (q in queues) {
                if (wanted.size >= cap) break
                q.removeFirstOrNull()?.let { wanted += it.e }
            }
        }
        val wantedIds = wanted.map { it.pokemon.uuid }.toHashSet()
        // the valley's guardian is always out (on its Rise)
        s.guardian?.let { if (Guardian.unlocked(s) && !Expeditions.isAway(s, it)) wantedIds += it }

        // the ones no longer wanted go back to rest: out of sight they just go; near a player they walk into a den
        // (or out of sight, or dive), so nobody sees them vanish
        val hidden = SanctuaryConfig.despawnHiddenDistance.get().toDouble()
        fun nearestPlayer(r: LiveResident) = players.minOfOrNull { it.distanceToSqr(r.entity) } ?: Double.MAX_VALUE
        var removed = 0
        var sent = 0
        for (r in rt.live.values.toList()) {
            if (r.leaving && r.pokemonId in wantedIds) { r.leaving = false; r.leaveTarget = null; r.busyUntil = 0 } // wanted again
            // its mark changed: the Alpha mark put back on an alpha by Cobblemon is undone (the trainer's choice
            // stays); any other change is the trainer's own choice, kept from now on
            val pk = r.entity.pokemon
            if (pk.activeMark != r.mark && pk.uuid == r.pokemonId) {
                val now2 = pk.activeMark?.identifier?.toString() ?: "-"
                val chosen = s.resident(pk.uuid).mark
                if (now2 == ALPHA_MARK && pk.isAlpha && chosen != null && chosen != ALPHA_MARK) runCatching { pk.activeMark = r.mark }
                else { r.mark = pk.activeMark; s.resident(pk.uuid).mark = now2 }
            }
            // boxed in by blocks for a few seconds (a giant in a den, a cave, a hedge): out to open ground nearby
            if (!r.entity.isVehicle) unstick(level, r, now)
            // its link's "pasture" follows it (pasture mods pull Pokémon back to their pasture otherwise)
            (r.entity.tethering as? SanctuaryTethering)?.let { t ->
                if (!r.entity.isRemoved && t.tetheringId == r.tethering.tetheringId && r.entity.blockPosition().distSqr(t.pasturePos) > 64.0)
                    r.entity.tethering = t.movedTo(r.entity.blockPosition())
            }
        }
        // (not one someone's riding: it rests once they get off)
        for (r in rt.live.values.filter { it.pokemonId !in wantedIds && !it.leaving && it.busyUntil < now && !it.entity.isVehicle }.sortedByDescending { nearestPlayer(it) }) {
            if (nearestPlayer(r) >= hidden * hidden) {
                if (removed >= 6) continue
                despawn(rt, r, quiet = true)
                removed++
            } else {
                if (sent >= 4) break
                Leaving.start(level, s, rt, r, now)
                sent++
            }
        }
        // spawn a few new ones each second to avoid lag spikes
        var spawned = 0
        val out = rt.live.values.count { !it.leaving }
        for (e in wanted) {
            if (spawned >= 8 || out + spawned >= cap) break
            if (rt.live.containsKey(e.pokemon.uuid)) continue
            if (spawn(level, s, rt, e, null, players) != null) spawned++
        }
    }

    fun spawn(level: ServerLevel, s: Sanctuary, rt: SanctuaryRuntime, e: RosterEntry, at: BlockPos?, players: List<ServerPlayer> = emptyList()): LiveResident? {
        val pokemon = e.pokemon
        if (pokemon.tetheringId != null || pokemon.entity != null) return null
        // (species whose models crash the game stay in the PC)
        if (hidden(pokemon)) return null
        // (its trainer keeps it in the PC)
        if (kept(s, pokemon)) return null
        val ring = ZoneLayout.ring(s)
        val home = TypeLogic.homeZone(pokemon, s.residents[pokemon.uuid], ring, s)
        val swimmer = TypeLogic.waterOnly(pokemon)
        var spawnZone = if (swimmer && TypeLogic.livesInLake(pokemon, home)) "water" else home ?: s.unlocked.random()
        if (swimmer && spawnZone == "water" && "water" !in s.unlocked) return null
        var fromDen: com.rickygamer28.sanctuary.world.Dens.Den? = null
        var inPocket: ZoneLayout.Pocket? = null
        // (the habitats' little pockets, ponds and patches are only for the smaller ones: a giant would fill one)
        // (as big as any form it could take: a small one with a giant Mega or form goes elsewhere too)
        val fitsPocket = com.rickygamer28.sanctuary.world.Dens.maxSizeOf(pokemon).let { (w, h) -> w <= 1.8f && h <= 2.2f }
        // (and only a few to each: a small pond or patch holds one or two, a big one a handful)
        fun roomIn(p: ZoneLayout.Pocket): Boolean = rt.live.values.count { it.pocket == p } < maxOf(1, (p.r * p.r / 28.0).toInt()).coerceAtMost(6)
        var inCave = false
        val pos = at ?: run {
            val range = SanctuaryConfig.spawnRange.get().toDouble()
            fun nearPlayer(x: Int, z: Int) = players.isEmpty() || players.any { val dx = it.x - x; val dz = it.z - z; dx * dx + dz * dz < range * range }
            // a swimmer of another type than Water: in its own habitat's water (its pond, a pool there); while that
            // has none, in the lake
            if (swimmer && spawnZone != "water") {
                repeat(8) {
                    val (pt, pool) = Behaviour.waterSpotIn(level, s, spawnZone, level.random, Behaviour.waterNeed(pokemon)) ?: return@repeat
                    if (!level.hasChunk(pt.first shr 4, pt.second shr 4) || !unseen(players, pt.first, pt.second)) return@repeat
                    if (pool != null && !roomIn(pool)) return@repeat
                    inPocket = pool
                    return@run BlockPos(pt.first, level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, pt.first, pt.second), pt.second)
                }
                if ("water" !in s.unlocked) return null
                spawnZone = "water"
            }
            // some of the mountain habitats' residents live down in their part of the caves
            // (not giants: a very big one keeps to the open)
            if (home != null && com.rickygamer28.sanctuary.world.Caves.hasSection(s, home) && !swimmer && !pokemon.form.behaviour.moving.fly.canFly &&
                !com.rickygamer28.sanctuary.compat.SizeMods.giant(pokemon) &&
                level.random.nextDouble() < SanctuaryConfig.caveShare.get()) {
                repeat(4) {
                    val p = com.rickygamer28.sanctuary.world.Caves.randomFloor(s, level.random, home) ?: return@repeat
                    if (!level.hasChunk(p.x shr 4, p.z shr 4) || !level.getBlockState(p).isAir || !level.getBlockState(p.above()).isAir) return@repeat
                    if (!unseen(players, p.x, p.z)) return@repeat
                    inCave = true
                    return@run p
                }
            }
            // a custom type's Pokémon mostly live in its pocket, while it has one
            val ownPocket = if (swimmer) null else runCatching { TypeLogic.customTypes(pokemon) }.getOrDefault(emptyList())
                .firstOrNull { t -> ZoneLayout.customPocket(s, t)?.live(s) == true }
            if (ownPocket != null && fitsPocket && level.random.nextDouble() < 0.8) {
                repeat(4) {
                    val (p, pt) = ZoneLayout.pocketPoint(s, ownPocket, level.random) ?: return@repeat
                    if (!roomIn(p)) return@repeat
                    if (!level.hasChunk(pt.first shr 4, pt.second shr 4)) return@repeat
                    if (!unseen(players, pt.first, pt.second)) return@repeat
                    inPocket = p
                    return@run BlockPos(pt.first, level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, pt.first, pt.second), pt.second)
                }
            }
            // some live out in a pocket of their habitat (a pond in the forest, an outcrop in the meadow…)
            if (home != null && home != ZoneLayout.HUB && fitsPocket && level.random.nextDouble() < SanctuaryConfig.pocketShare.get()) {
                val near = players.randomOrNull()?.let { it.blockX to it.blockZ }
                repeat(4) {
                    val (p, pt) = ZoneLayout.pocketPoint(s, spawnZone, level.random, near) ?: return@repeat
                    if (!roomIn(p)) return@repeat
                    if (!level.hasChunk(pt.first shr 4, pt.second shr 4)) return@repeat
                    if (swimmer && !Behaviour.isWater(level, pt.first, pt.second)) return@repeat
                    if (!unseen(players, pt.first, pt.second)) return@repeat
                    inPocket = p
                    return@run BlockPos(pt.first, level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, pt.first, pt.second), pt.second)
                }
            }
            // out of a den of its biome (it walks out), preferably one near a player
            if (!swimmer) {
                // a den nobody came out of in the last few seconds, so they don't pile up at one entrance
                // (only dens it fits through: giants come out in the open)
                val (bw, bh) = com.rickygamer28.sanctuary.world.Dens.sizeOf(pokemon)
                val dens = com.rickygamer28.sanctuary.world.Dens.near(level, s, spawnZone)
                    .filter { com.rickygamer28.sanctuary.world.Dens.fits(it, bw, bh) }
                    .filter { level.gameTime - (rt.denUsed[it.center.asLong()] ?: -1000L) > 60 && com.rickygamer28.sanctuary.world.Dens.intact(level, it) }
                val den = dens.filter { nearPlayer(it.center.x, it.center.z) }.randomOrNull() ?: dens.randomOrNull()
                if (den != null && level.random.nextInt(4) != 0) {
                    fromDen = den
                    rt.denUsed[den.center.asLong()] = level.gameTime
                    return@run if (den.big) den.inside.offset(level.random.nextInt(3) - 1, 0, level.random.nextInt(3) - 1) else den.inside
                }
            }
            // otherwise a random spot of its biome where nobody is looking
            val candidates = (0 until if (swimmer) 24 else 12).mapNotNull { ZoneLayout.randomPoint(s, spawnZone, level.random, ring) }
                .filter { level.hasChunk(it.first shr 4, it.second shr 4) }
                .filter { !swimmer || Behaviour.isWater(level, it.first, it.second) }
                .filter { unseen(players, it.first, it.second) }
            val pt = (candidates.filter { nearPlayer(it.first, it.second) }.ifEmpty { candidates }).randomOrNull() ?: return null
            BlockPos(pt.first, level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, pt.first, pt.second), pt.second)
        }
        MegaCompat.cleanStale(pokemon)
        // the sanctuary is a place to rest: residents come out healthy
        if (pokemon.currentHealth < pokemon.maxHealth) runCatching { pokemon.heal() }
        val markBefore = pokemon.activeMark
        val entity = PokemonEntity(level, pokemon)
        entity.setPos(pos.x + 0.5, pos.y.toDouble(), pos.z + 0.5)
        val r = s.size.radius + 32
        val tethering = SanctuaryTethering(
            BlockPos(s.center.x - r, level.minBuildHeight, s.center.z - r),
            BlockPos(s.center.x + r, level.maxBuildHeight, s.center.z + r),
            e.owner, e.ownerName, UUID.randomUUID(), pokemon.uuid, e.pcId, entity.id, pos, s.id,
        )
        pokemon.tetheringId = tethering.tetheringId
        s.resident(pokemon.uuid).tether = tethering.tetheringId
        entity.tethering = tethering
        if (!level.addFreshEntity(entity)) {
            pokemon.tetheringId = null
            return null
        }
        val live = LiveResident(pokemon.uuid, e.owner, entity, tethering)
        live.mark = markBefore
        if (pokemon.activeMark != markBefore) runCatching { pokemon.activeMark = markBefore }
        live.home = home
        live.second = TypeLogic.secondZone(pokemon, home, ring, s)
        live.flyer = TypeLogic.canFlyInFlocks(pokemon)
        live.swimmer = swimmer
        live.pocket = inPocket
        live.cave = inCave
        live.personality = Personality.of(pokemon)
        live.nextMeetAt = level.gameTime + 200 + level.random.nextInt(400)
        tethering.roamCheck = { p -> Behaviour.canRoam(s, rt, live, p) }
        rt.live[pokemon.uuid] = live
        val den = fromDen
        if (den != null) {
            // out of the den and off into the open, each in its own direction
            val out = den.center.relative(den.dir, 7 + level.random.nextInt(6)).relative(den.dir.clockWise, level.random.nextInt(11) - 5)
            walkTo(entity, Residents.surface(level, out.x, out.z), 0.45f, 2)
            live.busyUntil = level.gameTime + 60
        } else if (at != null) runCatching {
            // called out on purpose (a whistle, a hatching): the usual send-out beam
            entity.beamMode = 2
            entity.after(1.5f) { entity.beamMode = 0 }
        }
        return live
    }

    /**
     * True if (x, z) is out of every player's sight: far enough away, or behind them.
     */
    fun unseen(players: List<ServerPlayer>, x: Int, z: Int): Boolean {
        val hidden = SanctuaryConfig.despawnHiddenDistance.get().toDouble()
        return players.all { p ->
            val dx = x + 0.5 - p.x
            val dz = z + 0.5 - p.z
            val d2 = dx * dx + dz * dz
            if (d2 >= hidden * hidden) return@all true
            if (d2 < 12.0 * 12.0) return@all false
            val look = p.lookAngle
            val len = Math.sqrt(d2)
            (look.x * dx + look.z * dz) / (len * Math.max(1e-6, Math.sqrt(look.x * look.x + look.z * look.z))) < -0.35
        }
    }

    fun despawn(rt: SanctuaryRuntime, r: LiveResident, quiet: Boolean = false) {
        longWalks.remove(r.entity.uuid)
        rt.live.remove(r.pokemonId)
        Routines.clearSleep(r)
        MegaCompat.onDespawn(r.entity)
        if (!r.entity.isRemoved) {
            if (!quiet) Effects.poof(r.entity)
            r.entity.discard()
        }
        if (r.entity.pokemon.tetheringId == r.tethering.tetheringId) r.entity.pokemon.tetheringId = null
    }

    fun despawnAll(rt: SanctuaryRuntime) {
        rt.scenes.clear()
        rt.live.values.toList().forEach { despawn(rt, it, quiet = true) }
    }

    /** Called when a sanctuary is removed or the server stops. */
    fun shutdown(id: UUID) {
        runtimes.remove(id)?.let { despawnAll(it) }
        SanctuaryGenerator.forget(id)
    }

    fun shutdownAll() {
        MegaCompat.revertAll()
        runtimes.keys.toList().forEach { shutdown(it) }
    }

    // ------------------------------------------------------------------ helpers

    /** Where residents on a long walk are ultimately headed (they get there in legs), and how it's going. */
    private class LongWalk(val pos: BlockPos, val speed: Float, val closeEnough: Int, var best: Double) {
        /** Legs in a row that got it no closer (blocked: a cliff, a lake, trees). */
        var stalls = 0
        var legs = 0
    }
    private val longWalks = HashMap<UUID, LongWalk>()

    /** Longer than this, a walk is split into legs. */
    private const val LEG = 30

    /**
     * Sends a resident walking to [pos]. Pathfinding can't plan very far ahead: a far target makes it plan, give up,
     * stand still and try again, which looks like stuttering (and costs the server time). So far walks over open
     * ground go in legs of about [LEG] blocks; [continueLongWalk] starts the next leg when one is done.
     */
    fun walkTo(entity: PokemonEntity, pos: BlockPos, speed: Float = 0.4f, closeEnough: Int = 1) = startWalk(entity, pos, speed, closeEnough, null)

    private fun startWalk(entity: PokemonEntity, pos: BlockPos, speed: Float, closeEnough: Int, going: LongWalk?) {
        val level = entity.level() as? ServerLevel
        val dx = pos.x - entity.x
        val dz = pos.z - entity.z
        val dist = sqrt(dx * dx + dz * dz)
        val surfaceTarget = level != null &&
            pos.y >= level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, pos.x, pos.z) - 2 && !entity.isInWater
        if (level != null && surfaceTarget && dist > LEG + 10) {
            val walk = going ?: LongWalk(pos, speed, closeEnough, dist)
            // after a leg that got nowhere, the next one swings off to one side, then the other, wider each time:
            // a way round whatever is in the way
            val turn = if (walk.stalls == 0) 0.0 else (if (walk.stalls % 2 == 1) 1.0 else -1.0) * (0.45 + 0.35 * walk.stalls)
            val ux = dx / dist
            val uz = dz / dist
            val lx = (entity.x + (ux * Math.cos(turn) - uz * Math.sin(turn)) * LEG).toInt()
            val lz = (entity.z + (ux * Math.sin(turn) + uz * Math.cos(turn)) * LEG).toInt()
            if (level.hasChunk(lx shr 4, lz shr 4)) {
                walk.legs++
                longWalks[entity.uuid] = walk
                entity.brain.setMemory(MemoryModuleType.WALK_TARGET, WalkTarget(surface(level, lx, lz), speed, 3))
                return
            }
        }
        longWalks.remove(entity.uuid)
        entity.brain.setMemory(MemoryModuleType.WALK_TARGET, WalkTarget(pos, speed, closeEnough))
    }

    /**
     * A leg of a long walk is done (or couldn't be walked): on to the next one. True while the resident is on a long
     * walk. One that keeps getting nowhere gives up, so it goes back to its usual life instead of standing there
     * trying the same blocked way every second (which also cost the server a path search each time).
     */
    fun continueLongWalk(entity: PokemonEntity): Boolean {
        val walk = longWalks[entity.uuid] ?: return false
        if (entity.brain.hasMemoryValue(MemoryModuleType.WALK_TARGET)) return true
        val d = sqrt((walk.pos.x - entity.x).let { it * it } + (walk.pos.z - entity.z).let { it * it })
        if (d < walk.best - 4) { walk.best = d; walk.stalls = 0 } else walk.stalls++
        if (walk.stalls > 4 || walk.legs > 24) {
            longWalks.remove(entity.uuid)
            return false
        }
        startWalk(entity, walk.pos, walk.speed, walk.closeEnough, walk)
        return true
    }

    fun forgetWalk(entity: PokemonEntity) { longWalks.remove(entity.uuid) }

    fun stop(entity: PokemonEntity) {
        longWalks.remove(entity.uuid)
        entity.brain.eraseMemory(MemoryModuleType.WALK_TARGET)
        entity.navigation.stop()
    }

    fun isSleeping(entity: PokemonEntity): Boolean =
        runCatching { entity.brain.hasMemoryValue(CobblemonMemories.POKEMON_SLEEPING) && entity.brain.getMemory(CobblemonMemories.POKEMON_SLEEPING).orElse(false) }
            .getOrDefault(false)

    fun surface(level: ServerLevel, x: Int, z: Int): BlockPos {
        val p = BlockPos(x, level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, x, z), z)
        if (!stalk(level.getBlockState(p.below()))) return p
        // the top of a bamboo or cactus stalk is no place to stand: the open ground nearest instead
        for (r in 1..3) for (dx in -r..r) for (dz in -r..r) {
            if (maxOf(kotlin.math.abs(dx), kotlin.math.abs(dz)) != r) continue
            val q = BlockPos(x + dx, level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, x + dx, z + dz), z + dz)
            if (!stalk(level.getBlockState(q.below()))) return q
        }
        // (a thick grove: the ground at the stalk's foot)
        var y = p.y
        while (y > level.minBuildHeight && stalk(level.getBlockState(BlockPos(x, y - 1, z)))) y--
        return BlockPos(x, y, z)
    }

    /** Bamboo or cactus: a stalk a Pokémon can end up standing on top of, but shouldn't. */
    private fun stalk(st: net.minecraft.world.level.block.state.BlockState) =
        st.`is`(net.minecraft.world.level.block.Blocks.BAMBOO) || st.`is`(net.minecraft.world.level.block.Blocks.CACTUS)

    /** Its trainer chose to keep it in the PC: it doesn't come out into the valley. */
    fun kept(s: Sanctuary, pokemon: com.cobblemon.mod.common.pokemon.Pokemon): Boolean =
        s.residents[pokemon.uuid]?.kept == true && s.guardian != pokemon.uuid   // (the guardian always stays out)

    /** Is the Pokémon one of the config's hidden species (a model that crashes the game)? */
    fun hidden(pokemon: com.cobblemon.mod.common.pokemon.Pokemon): Boolean = runCatching {
        val name = pokemon.species.resourceIdentifier.path.lowercase()
        SanctuaryConfig.hiddenSpecies.get().any { it.trim().lowercase().substringAfter(':') == name }
    }.getOrDefault(false)

    fun zoneName(zone: String?): String = when (zone) {
        null -> "skies"
        else -> ZoneLayout.NAMES[zone] ?: com.rickygamer28.sanctuary.world.CustomTypes.habitatName(zone)
    }

    /** A resident stuck inside blocks for 5 seconds is moved to the nearest open ground its body fits on. */
    private fun unstick(level: ServerLevel, r: LiveResident, now: Long) {
        val e = r.entity
        if (e.isRemoved || r.swimmer) { r.stuckSince = 0L; return }
        // inside blocks, or perched on top of a bamboo or cactus stalk (a walker that isn't flying)
        val perched = e.onGround() && !runCatching { e.pokemon.form.behaviour.moving.fly.canFly }.getOrDefault(false) &&
            stalk(level.getBlockState(e.blockPosition().below()))
        val boxed = perched || !level.noCollision(e, e.boundingBox.deflate(0.2))
        if (!boxed) { r.stuckSince = 0L; return }
        if (r.stuckSince == 0L) { r.stuckSince = now; return }
        if (now - r.stuckSince < 100L) return
        r.stuckSince = 0L
        val x = e.blockX
        val z = e.blockZ
        for (dist in 0..12 step 2) {
            val steps = if (dist == 0) 1 else 12
            for (i in 0 until steps) {
                val a = i * Math.PI * 2 / steps
                val px = x + (Math.cos(a) * dist).toInt()
                val pz = z + (Math.sin(a) * dist).toInt()
                if (!level.hasChunk(px shr 4, pz shr 4)) continue
                val ground = surface(level, px, pz)
                val box = e.getDimensions(e.pose).makeBoundingBox(ground.x + 0.5, ground.y.toDouble(), ground.z + 0.5)
                if (!level.noCollision(e, box)) continue
                e.teleportTo(ground.x + 0.5, ground.y.toDouble(), ground.z + 0.5)
                e.navigation.stop()
                r.waypoints.clear()
                if (r.leaving) r.leaveTarget = null
                return
            }
        }
    }

    fun findRoster(rt: SanctuaryRuntime, pokemonId: UUID): RosterEntry? = rt.roster.firstOrNull { it.pokemon.uuid == pokemonId }
}
