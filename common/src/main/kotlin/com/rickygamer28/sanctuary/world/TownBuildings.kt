package com.rickygamer28.sanctuary.world

import com.rickygamer28.sanctuary.Sanctuaries
import com.rickygamer28.sanctuary.data.Sanctuary
import com.rickygamer28.sanctuary.life.Requests
import net.minecraft.core.BlockPos
import net.minecraft.core.Direction
import net.minecraft.core.registries.BuiltInRegistries
import net.minecraft.network.chat.Component
import net.minecraft.resources.ResourceLocation
import net.minecraft.server.level.ServerLevel
import net.minecraft.world.level.block.Block
import net.minecraft.world.level.block.Blocks
import net.minecraft.world.level.block.DoorBlock
import net.minecraft.world.level.block.LadderBlock
import net.minecraft.world.level.block.LanternBlock
import net.minecraft.world.level.block.Rotation
import net.minecraft.world.level.block.StairBlock
import net.minecraft.world.level.block.StandingSignBlock
import net.minecraft.world.level.block.entity.SignBlockEntity
import net.minecraft.world.level.block.entity.SignText
import net.minecraft.world.level.block.state.BlockState
import net.minecraft.world.level.block.state.properties.DoubleBlockHalf
import net.minecraft.world.level.levelgen.Heightmap
import kotlin.math.cos
import kotlin.math.sin

/**
 * The town's buildings, unlocked by the Valley Heart: a lookout tower, a berry market and a rest house with a
 * healing machine. They're kept like landmarks (the builder works around them, and they're taken down and put up
 * again when the town is rebuilt), stored as "building:<kind>".
 */
object TownBuildings {
    const val PREFIX = "building:"

    /** Each type's colour, for the Guardian's Rise. */
    private val TYPE_WOOL: Map<String, Block> = mapOf(
        "fire" to Blocks.RED_WOOL, "water" to Blocks.BLUE_WOOL, "grass" to Blocks.GREEN_WOOL, "electric" to Blocks.YELLOW_WOOL,
        "ice" to Blocks.LIGHT_BLUE_WOOL, "fighting" to Blocks.ORANGE_WOOL, "poison" to Blocks.PURPLE_WOOL, "ground" to Blocks.BROWN_WOOL,
        "flying" to Blocks.WHITE_WOOL, "psychic" to Blocks.PINK_WOOL, "bug" to Blocks.LIME_WOOL, "rock" to Blocks.GRAY_WOOL,
        "ghost" to Blocks.PURPLE_WOOL, "dragon" to Blocks.CYAN_WOOL, "dark" to Blocks.BLACK_WOOL, "steel" to Blocks.LIGHT_GRAY_WOOL,
        "fairy" to Blocks.PINK_WOOL, "normal" to Blocks.WHITE_WOOL,
    )
    internal const val FLAGS = Block.UPDATE_CLIENTS

    private val NAMES = mapOf("basket" to "the Gathering Post", "shrine" to "the Heart Shrine", "tower" to "a lookout tower",
        "market" to "a berry market", "hatchery" to "a hatchery", "rest" to "a rest house", "rise" to "the Guardian's Rise", "garden" to "the Berry Garden",
        "spring" to "a hot spring", "ruins" to "the desert ruins", "relic" to "the Relic Shrine",
        // the other mods' buildings (ModBuildings)
        "lab" to "the Fusion Lab", "observatory" to "the Observatory", "yard" to "the Workers' Yard", "arena" to "the Battle Arena",
        "outpost" to "the Expedition Outpost", "stall" to "the Merchant's Stall")
    /** Buildings that belong in a habitat rather than the town. */
    private val SITES = mapOf("spring" to "fire", "ruins" to "ground")
    private val HALF = mapOf("basket" to 3, "shrine" to 4, "tower" to 4, "market" to 5, "hatchery" to 5, "rest" to 5, "rise" to 4, "garden" to 4, "spring" to 4, "ruins" to 5, "relic" to 4) +
        ModBuildings.KINDS.associateWith { ModBuildings.half(it) }

    /** Every block the buildings are made of (so the valley's cleanup leaves them alone). */
    val BLOCKS: Set<Block> = setOf(
        Blocks.STONE_BRICKS, Blocks.SPRUCE_LOG, Blocks.SPRUCE_PLANKS, Blocks.SPRUCE_FENCE, Blocks.SPRUCE_SLAB, Blocks.DARK_OAK_SLAB,
        Blocks.LADDER, Blocks.GLASS_PANE, Blocks.LANTERN, Blocks.POLISHED_ANDESITE, Blocks.OAK_FENCE, Blocks.RED_WOOL, Blocks.WHITE_WOOL,
        Blocks.BARREL, Blocks.MELON, Blocks.PUMPKIN, Blocks.HAY_BLOCK, Blocks.OAK_SIGN, Blocks.OAK_PLANKS, Blocks.STRIPPED_OAK_LOG,
        Blocks.OAK_DOOR, Blocks.BRICK_STAIRS, Blocks.BRICK_SLAB, Blocks.RED_CARPET, Blocks.FLOWER_POT, Blocks.POTTED_RED_TULIP,
        Blocks.COBBLESTONE, Blocks.SPRUCE_TRAPDOOR, Blocks.SPRUCE_STAIRS, Blocks.SPRUCE_DOOR, Blocks.CHISELED_STONE_BRICKS, Blocks.MOSSY_STONE_BRICKS,
        Blocks.CARTOGRAPHY_TABLE, Blocks.COMPOSTER, Blocks.SWEET_BERRY_BUSH, Blocks.DIRT, Blocks.DARK_OAK_LOG, Blocks.DARK_OAK_PLANKS, Blocks.DARK_OAK_STAIRS,
        Blocks.RED_TERRACOTTA, Blocks.WHITE_TERRACOTTA, Blocks.YELLOW_CARPET, Blocks.BRICKS, Blocks.CAMPFIRE, Blocks.FURNACE, Blocks.BOOKSHELF,
        Blocks.POTTED_DANDELION, Blocks.POTTED_PINK_TULIP, Blocks.QUARTZ_BRICKS, Blocks.SMOOTH_QUARTZ, Blocks.CHISELED_QUARTZ_BLOCK, Blocks.QUARTZ_PILLAR,
        Blocks.PINK_STAINED_GLASS, Blocks.PEARLESCENT_FROGLIGHT, Blocks.GOLD_BLOCK, Blocks.PINK_CANDLE, Blocks.SPRUCE_FENCE,
        Blocks.CALCITE, Blocks.POLISHED_DEEPSLATE, Blocks.DEEPSLATE_TILES, Blocks.POLISHED_DEEPSLATE_WALL, Blocks.CHISELED_DEEPSLATE, Blocks.AMETHYST_BLOCK,
        Blocks.AMETHYST_CLUSTER, Blocks.PURPLE_CANDLE, Blocks.SOUL_LANTERN, Blocks.LODESTONE, Blocks.POLISHED_DEEPSLATE_SLAB,
        Blocks.STONE_BRICK_STAIRS, Blocks.SMOOTH_STONE, Blocks.SEA_LANTERN, Blocks.OAK_FENCE_GATE, Blocks.FARMLAND, Blocks.WHEAT,
        Blocks.CARROTS, Blocks.POTATOES, Blocks.CARVED_PUMPKIN, Blocks.DIRT_PATH, Blocks.POLISHED_BASALT, Blocks.SMOOTH_BASALT,
        Blocks.CUT_SANDSTONE, Blocks.CHISELED_SANDSTONE, Blocks.SANDSTONE, Blocks.SMOOTH_SANDSTONE, Blocks.CHEST,
    ) + TYPE_WOOL.values.toSet() + GuardianRise.BLOCKS + ModBuildings.BLOCKS

    fun isBuilding(key: String) = key.startsWith(PREFIX)

    /** The valley's decoration blocks. */
    private val D = com.rickygamer28.sanctuary.registry.Decor

    /** The big buildings (the Fusion Lab, the Battle Arena: 15 blocks across), kept clear further out than the rest. */
    private val BIG = HALF.filterValues { it >= 7 }.keys.map { PREFIX + it }.toSet()

    /** How far round the landmark or building stored as [key] the land is its own (the builder leaves it be). */
    fun reachOf(key: String): Int = if (key in BIG) 12 else Landmarks.RADIUS

    /** The building whose machine stands at [pos] (it belongs to the town), if any. */
    fun fixtureOf(s: Sanctuary, pos: BlockPos): String? = pos.asLong().let { p -> s.fixtures.entries.firstOrNull { p in it.value }?.key }

    /** A building's own name ("Fusion Lab", "Rest House"). */
    fun name(kind: String): String = MapMarkers.title(kind)

    /** Takes a building down so it goes up again (the Rise, when the guardian changes). */
    fun restyle(s: Sanctuary, kind: String) {
        s.landmarks.remove(PREFIX + kind)?.let { if (it != Landmarks.NONE) s.staleLandmarks[PREFIX + kind] = it }
    }

    /** When each missing building may look for room again. */
    private val nextTry = HashMap<Pair<java.util.UUID, String>, Long>()

    /**
     * A search for room spread over several calls (a few milliseconds each, so it never stalls the server): the
     * spots already looked at are skipped next time, and the result is the same as looking at them all at once.
     */
    private class Budget(val skip: Int, val deadline: Long) {
        var seen = 0; var outOfTime = false
        /** (the self test: why each spot wasn't it) */
        var why: HashMap<String, Int>? = null
        fun no(reason: String) { why?.merge(reason, 1, Int::plus) }
    }
    private val searchedUpTo = HashMap<Pair<java.util.UUID, String>, Int>()

    /** The town is being rebuilt: its buildings come down and go up again on the new ground. */
    fun rebuildAll(s: Sanctuary) {
        for (k in s.landmarks.keys.filter { isBuilding(it) }) {
            val v = s.landmarks.remove(k) ?: continue
            if (v != Landmarks.NONE) s.staleLandmarks[k] = v
        }
    }

    fun built(s: Sanctuary, kind: String) = s.landmarks.containsKey(PREFIX + kind)

    /** Called every two seconds once the valley is built: puts up at most one building that's due. */
    fun tick(level: ServerLevel, s: Sanctuary) {
        if (s.staleLandmarks.isNotEmpty()) return
        // one taken away (a repair, a cleanup): let it be built again
        for ((k, v) in s.landmarks.entries.toList()) {
            if (!isBuilding(k) || v == Landmarks.NONE) continue
            val p = BlockPos.of(v)
            val kind = k.removePrefix(PREFIX)
            val there = level.getBlockState(p)
            // (the Rest House's floor is tiled now; older ones have planks)
            val standing = if (kind == "rise") there.block in GuardianRise.BLOCKS else if (kind == "ruins") true
                else there.`is`(floorBlock(kind)) || kind == "rest" && runCatching { there.`is`(D.POKE_TILES.get()) }.getOrDefault(false)
            if (level.hasChunk(p.x shr 4, p.z shr 4) && !standing) {
                s.landmarks.remove(k); s.staleLandmarks[k] = v
                        return
            }
        }
        // a building whose mod (or its part of valley life) is off comes down again
        for (kind in listOf("relic") + ModBuildings.KINDS) {
            val v = s.landmarks[PREFIX + kind] ?: continue
            if (ModBuildings.wanted(s, kind)) continue
            s.landmarks.remove(PREFIX + kind)
            if (v != Landmarks.NONE) s.staleLandmarks[PREFIX + kind] = v
                s.logEvent("${NAMES[kind]?.replaceFirstChar { it.uppercase() }} was taken down.")
            Sanctuaries.data(level).setDirty()
            return
        }
        // the Guardian's Rise follows its guardian's home habitat
        s.landmarks[PREFIX + "rise"]?.takeIf { it != Landmarks.NONE }?.let { packed ->
            val p = BlockPos.of(packed)
            val g = com.rickygamer28.sanctuary.life.Guardian.of(s, com.rickygamer28.sanctuary.life.Residents.runtime(s))
            val home = g?.let { runCatching { TypeLogic.homeZone(it, s.residents[it.uuid], ZoneLayout.ring(s), s) }.getOrNull() }
            val here = ZoneLayout.locate(s, p.x, p.z)?.zone
            if (home != null && home != ZoneLayout.HUB && home in s.habitats && here != home) { restyle(s, "rise"); return }
        }
        // the Heart Shrine grows: put it up again at its new size
        if (built(s, "shrine") && (s.stats["shrineTier"] ?: 0) != Requests.shrineTier(s)) {
            s.landmarks.remove(PREFIX + "shrine")?.let { s.staleLandmarks[PREFIX + "shrine"] = it }
            return
        }
        val lv = Requests.level(s)
        // (one search's worth of time a call, shared; a building part way through looking keeps its place in line, so
        // the big ones get first pick, but one that's looked everywhere without luck lets the next one look)
        val deadline = System.nanoTime() + 8_000_000L
        for ((kind, need) in order()) {
            if (!due(s, kind, lv, need)) continue
            // looking for room takes a little work: at most every half minute per building
            val key = s.id to kind
            if (level.gameTime < (nextTry[key] ?: 0L)) continue
            nextTry[key] = level.gameTime + 600L
            val budget = Budget(searchedUpTo[key] ?: 0, deadline)
            val spot = find(level, s, kind, budget)
            if (spot == null) {
                // out of time: on from there next time (still first in line); looked everywhere: again in half a
                // minute, and the next one due may look now
                if (budget.outOfTime) { searchedUpTo[key] = budget.seen - 1; nextTry[key] = level.gameTime; return }
                searchedUpTo.remove(key)
                continue
            }
            searchedUpTo.remove(key)
            nextTry.remove(key)
            put(level, s, kind, need, spot)
            return
        }
    }

    /**
     * The order the buildings look for room in: the town's heart first (the Gathering Post, the Heart Shrine, the
     * garden, the habitats' own), then the biggest (a 15-block lab or arena finds no gap once the small ones are
     * spread about), then the rest as they come.
     */
    private fun order(): List<Pair<String, Int>> {
        val first = setOf("basket", "shrine", "garden", "spring", "ruins")
        val all = Requests.BUILDINGS.entries.map { it.key to it.value }
        return all.filter { it.first in first } + all.filter { it.first !in first }.sortedByDescending { HALF[it.first] ?: 4 }
    }

    /** Is [kind] due to go up (its level reached, not up or coming down, its habitat awake, its mod in)? */
    private fun due(s: Sanctuary, kind: String, lv: Int, need: Int): Boolean {
        if (lv < need || built(s, kind) || s.staleLandmarks.containsKey(PREFIX + kind)) return false
        SITES[kind]?.let { z -> if (z !in s.unlocked || z !in s.habitats) return false }
        // (the Relic Shrine is for Shadowed Hearts, when the valley's owner leaves Shadow hearts on; the other mods'
        // buildings for their mods)
        return ModBuildings.wanted(s, kind)
    }

    /** Puts [kind] up at [spot] and tells the valley. */
    private fun put(level: ServerLevel, s: Sanctuary, kind: String, need: Int, spot: Pair<BlockPos, Direction>) {
        runCatching { build(level, s, kind, spot.first, spot.second) }.onFailure {
            com.rickygamer28.sanctuary.CobblemonSanctuary.LOGGER.warn("Couldn't build the town's $kind", it)
        }
        s.landmarks[PREFIX + kind] = spot.first.asLong()
        if (need > 0 || kind in ModBuildings.KINDS) {
            s.logEvent("${NAMES[kind]?.replaceFirstChar { it.uppercase() }} went up in the town!")
            for (p in level.players()) if (s.isMember(p.uuid)) (p as? net.minecraft.server.level.ServerPlayer)?.displayClientMessage(
                Component.literal("♥ ${NAMES[kind]?.replaceFirstChar { it.uppercase() }} went up in the town!").withStyle(net.minecraft.ChatFormatting.LIGHT_PURPLE), false)
        }
        Sanctuaries.data(level).setDirty()
    }

    /**
     * For the self test: every building that's due goes up now, however long the looking takes (as they would over
     * the next few minutes). Returns what happened to each, and for one with no room, why each spot wasn't it.
     */
    fun settle(level: ServerLevel, s: Sanctuary): List<String> {
        if (s.staleLandmarks.isNotEmpty()) return listOf("waiting for old buildings to come down: ${s.staleLandmarks.keys}")
        val out = ArrayList<String>()
        val lv = Requests.level(s)
        for ((kind, need) in order()) {
            if (!due(s, kind, lv, need)) continue
            val budget = Budget(0, Long.MAX_VALUE).also { it.why = HashMap() }
            val spot = find(level, s, kind, budget)
            searchedUpTo.remove(s.id to kind); nextTry.remove(s.id to kind)
            if (spot == null) { out += "$kind: no room (${budget.why})"; continue }
            put(level, s, kind, need, spot)
            out += "$kind: built at ${spot.first.x}, ${spot.first.z}"
        }
        return out
    }

    /** The kinds of building (for the showcase pictures). */
    fun showcaseKinds(): List<String> = HALF.keys.filter { it != "rise" }

    /** Builds a [kind] at [base], its door to the north (for the showcase pictures, outside any valley). */
    fun showcase(level: ServerLevel, s: Sanctuary, kind: String, base: BlockPos) = build(level, s, kind, base, Direction.NORTH)

    private fun floorBlock(kind: String): Block = when (kind) {
        "tower" -> Blocks.STONE_BRICKS; "market" -> Blocks.POLISHED_ANDESITE; "basket" -> Blocks.SPRUCE_PLANKS; "shrine" -> Blocks.CHISELED_QUARTZ_BLOCK
        "rise" -> Blocks.SMOOTH_STONE; "garden" -> Blocks.DIRT_PATH; "spring" -> Blocks.WATER; "relic" -> Blocks.CHISELED_DEEPSLATE
        in ModBuildings.KINDS -> ModBuildings.floorBlock(kind)
        else -> Blocks.OAK_PLANKS
    }

    /** The ground under (x, z): its top natural block, under any plants, logs and leaves. */
    private fun groundY(level: ServerLevel, x: Int, z: Int): Int? {
        var y = level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, x, z) - 1
        repeat(16) {
            val st = level.getBlockState(BlockPos(x, y, z))
            if (BiomeDresser.isNatural(st)) return if (st.fluidState.isEmpty) y else null
            y--
        }
        return null
    }

    /** A flat, dry spot in the town, off its paths and away from everything else, with the door facing the middle. */
    private fun find(level: ServerLevel, s: Sanctuary, kind: String, budget: Budget): Pair<BlockPos, Direction>? {
        // the Guardian's Rise goes in its guardian's own habitat (by the town while there's none, or no room)
        if (kind == "rise") {
            val g = com.rickygamer28.sanctuary.life.Guardian.of(s, com.rickygamer28.sanctuary.life.Residents.runtime(s))
            val home = g?.let { runCatching { TypeLogic.homeZone(it, s.residents[it.uuid], ZoneLayout.ring(s), s) }.getOrNull() }
            if (home != null && home != ZoneLayout.HUB && home in s.habitats) {
                val (ax, az) = ZoneLayout.anchor(s, home)
                val spots = ArrayList<Pair<Int, Int>>()
                for (r in listOf(18, 22, 26, 14, 30, 34, 38)) for (step in 0 until 24) {
                    val a = step * Math.PI * 2 / 24
                    spots += (ax + (cos(a) * r).toInt()) to (az + (sin(a) * r).toInt())
                }
                search(level, s, kind, home, spots, maxSlope = 6, budget)?.let { return it }
                if (budget.outOfTime) return null
            }
        }
        SITES[kind]?.let { zone ->
            val (ax, az) = ZoneLayout.anchor(s, zone)
            val spots = ArrayList<Pair<Int, Int>>()
            for (r in listOf(24, 30, 20, 36, 42, 16)) for (step in 0 until 24) {
                val a = (step + (kind.hashCode() and 7) * 0.4) * Math.PI * 2 / 24
                spots += (ax + (cos(a) * r).toInt()) to (az + (sin(a) * r).toInt())
            }
            return search(level, s, kind, zone, spots, maxSlope = if (kind == "spring") 3 else 4, budget)
        }
        val spots = townSpots(s, kind)
        val town = search(level, s, kind, ZoneLayout.HUB, spots, maxSlope = 4, budget)
        if (town != null || budget.outOfTime || kind !in OUT_OF_TOWN) return town
        // the town and its meadows are full: out in a habitat, the nearest spot that's all one habitat's
        return search(level, s, kind, null, spots, maxSlope = 4, budget)
    }

    /** The spots a town building looks at, worked out once per valley and kind (there are thousands on a big one). */
    private val spotLists = HashMap<Pair<java.util.UUID, String>, Pair<Long, List<Pair<Int, Int>>>>()

    private fun townSpots(s: Sanctuary, kind: String): List<Pair<Int, Int>> {
        val hub = s.size.hubRadius
        val half = HALF[kind] ?: 4
        val key = s.center.asLong() * 31 + hub * 7L + s.size.radius * 131L + half
        spotLists[s.id to kind]?.let { if (it.first == key) return it.second }
        val salt = kind.hashCode()
        // in the town if there's room, else in the meadows round it: the old rings first (where the buildings of a
        // valley built before stand), then every spot on a 3-block grid, nearest the middle first
        val spots = ArrayList<Pair<Int, Int>>()
        for (frac in listOf(0.55, 0.65, 0.45, 0.75, 0.35, 0.85, 1.3, 1.5, 1.7, 1.9, 2.2, 2.5, 2.8, 3.2)) for (step in 0 until 28) {
            val a = (step + (salt and 7) * 0.37) * Math.PI * 2 / 28
            val r = if (frac > 1) hub + (frac - 1) * 40 else hub * frac
            if (r < half + 6 || (frac < 1 && r > hub - half - 1) || r > s.size.radius - half - 8) continue
            spots += (s.center.x + (cos(a) * r).toInt()) to (s.center.z + (sin(a) * r).toInt())
        }
        val reach = minOf(hub + 120, s.size.radius - half - 8)
        val grid = ArrayList<Pair<Int, Int>>()
        val off = Math.floorMod(salt, 3)
        for (gx in -reach..reach step 3) for (gz in -reach..reach step 3) {
            val x = gx + off; val z = gz + off
            val d2 = x * x + z * z
            if (d2 < (half + 6) * (half + 6) || d2 > reach * reach) continue
            grid += (s.center.x + x) to (s.center.z + z)
        }
        grid.sortBy { (x, z) -> (x - s.center.x) * (x - s.center.x) + (z - s.center.z) * (z - s.center.z) }
        spots += grid
        spotLists[s.id to kind] = key to spots
        return spots
    }

    /** The buildings that may go out into a habitat when there's no room left in the town and its meadows. */
    private val OUT_OF_TOWN = setOf("tower", "market", "hatchery", "rest") + ModBuildings.KINDS

    /**
     * The first of [spots] that's flat and dry enough, all in [zone] (null: all in one awake habitat, the one its
     * middle is in), off its paths and away from everything else.
     */
    private fun search(level: ServerLevel, s: Sanctuary, kind: String, zone: String?, spots: List<Pair<Int, Int>>, maxSlope: Int, budget: Budget): Pair<BlockPos, Direction>? {
        val half = HALF[kind] ?: 4
        val ring = ZoneLayout.ring(s)
        for ((cx, cz) in spots) {
            if (budget.seen++ < budget.skip) continue
            if (System.nanoTime() > budget.deadline) { budget.outOfTime = true; return null }
            // apart from the landmarks and the other buildings
            // (15 blocks between middles; more for a big one, so neither's ground runs into the other's)
            if (s.landmarks.any { (k, v) -> v != Landmarks.NONE && BlockPos.of(v).let { p ->
                    val apart = maxOf(15, half + (if (isBuilding(k)) HALF[k.removePrefix(PREFIX)] ?: 4 else 6) + 5)
                    (p.x - cx) * (p.x - cx) + (p.z - cz) * (p.z - cz) < apart * apart } }) { budget.no("near another"); continue }
            // clear of the rivers and their banks (and far enough that the rivers never need to move for it)
            // (the rivers keep clear of the buildings when they're laid out again: see Rivers)
            if (Rivers.distance(s, cx, cz) < Rivers.maxHalf(s) + Rivers.bank(s) + half + 6) { budget.no("by a river"); continue }
            val want = zone ?: ZoneLayout.locate(s, cx, cz, ring)?.zone?.takeIf { it != ZoneLayout.HUB && it in s.unlocked && it in s.habitats }
            if (want == null) { budget.no("out of the area"); continue }
            // (its corners first: most spots that aren't it leave the area there, and that's quick to see)
            val e = half + 1
            if (listOf(-e to -e, e to -e, -e to e, e to e).any { (dx, dz) -> ZoneLayout.locate(s, cx + dx, cz + dz, ring)?.zone != want }) { budget.no("out of the area"); continue }
            var why: String? = null
            val heights = ArrayList<Int>()
            var looked = 0
            loop@ for (dx in -half - 1..half + 1) for (dz in -half - 1..half + 1) {
                // (out of time part way: this spot is looked at again next time)
                if ((++looked and 15) == 0 && System.nanoTime() > budget.deadline) { budget.outOfTime = true; return null }
                val x = cx + dx
                val z = cz + dz
                if (!level.hasChunk(x shr 4, z shr 4)) { why = "not loaded"; break@loop }
                val idx = ColumnOrder.indexOf(x - s.center.x, z - s.center.z)
                val inside = kotlin.math.abs(dx) <= half && kotlin.math.abs(dz) <= half
                why = when {
                    idx < 0 || !s.dressed.get(idx) -> "not built yet"
                    ZoneLayout.locate(s, x, z, ring)?.zone != want -> "out of the area"
                    inside && BiomeDresser.pathAt(s, x, z, ring) -> "on a path"
                    Caves.at(s, x, z)?.mouth == true -> "a cave mouth"
                    // (out in a habitat: its own pieces and dens are left be)
                    HabitatUpgrades.covers(s, x, z) -> "a habitat piece"
                    Dens.covers(s, x, z) -> "a den"
                    else -> null
                }
                if (why != null) break@loop
                val y = groundY(level, x, z) ?: run { why = "no ground"; null } ?: break@loop
                if (!level.getBlockState(BlockPos(x, y + 1, z)).fluidState.isEmpty) { why = "water"; break@loop }
                heights += y
            }
            // (some slope is fine: the floor is levelled, cut into the high side and filled under the low side)
            if (why == null && heights.isNotEmpty() && heights.max() - heights.min() > maxSlope) why = "too steep"
            if (why != null || heights.isEmpty()) { budget.no(why ?: "nothing"); continue }
            val floor = heights.sorted()[heights.size / 2]
            val toMiddle = Direction.getNearest((s.center.x - cx).toDouble(), 0.0, (s.center.z - cz).toDouble())
            return BlockPos(cx, floor, cz) to toMiddle
        }
        return null
    }

    /** Places blocks in the building's own frame (its door on the north side), turned to face the town's middle. */
    internal class B(val level: ServerLevel, val base: BlockPos, facing: Direction) {
        val rot: Rotation = when (facing) { Direction.EAST -> Rotation.CLOCKWISE_90; Direction.SOUTH -> Rotation.CLOCKWISE_180; Direction.WEST -> Rotation.COUNTERCLOCKWISE_90; else -> Rotation.NONE }
        fun pos(dx: Int, dy: Int, dz: Int): BlockPos {
            val (x, z) = when (rot) { Rotation.CLOCKWISE_90 -> -dz to dx; Rotation.CLOCKWISE_180 -> -dx to -dz; Rotation.COUNTERCLOCKWISE_90 -> dz to -dx; else -> dx to dz }
            return base.offset(x, dy, z)
        }
        /** The other way: where a block in the world is in the building's own frame (dx, dy, dz). */
        fun frame(p: BlockPos): Triple<Int, Int, Int> {
            val x = p.x - base.x
            val z = p.z - base.z
            val (dx, dz) = when (rot) { Rotation.CLOCKWISE_90 -> z to -x; Rotation.CLOCKWISE_180 -> -x to -z; Rotation.COUNTERCLOCKWISE_90 -> -z to x; else -> x to z }
            return Triple(dx, p.y - base.y, dz)
        }
        fun set(dx: Int, dy: Int, dz: Int, st: BlockState) { level.setBlock(pos(dx, dy, dz), st.rotate(rot), FLAGS) }
        fun set(dx: Int, dy: Int, dz: Int, b: Block) = set(dx, dy, dz, b.defaultBlockState())
        fun fill(x0: Int, x1: Int, y0: Int, y1: Int, z0: Int, z1: Int, b: Block) { for (x in x0..x1) for (y in y0..y1) for (z in z0..z1) set(x, y, z, b) }
    }

    /**
     * CobbleFurnies: puts the piece [name] at (dx, dy, dz), its front to [facing] (turned with the building), and
     * makes it a spot residents use ([spot]: a Props kind). False when furniture isn't in use (the plain blocks stay).
     */
    internal fun furn(c: B, s: Sanctuary?, dx: Int, dy: Int, dz: Int, name: String, facing: Direction? = null, spot: String? = null): Boolean {
        val f = com.rickygamer28.sanctuary.compat.Furniture
        val st = f.state(name, facing?.let { c.rot.rotate(it) }) ?: return false
        val p = c.pos(dx, dy, dz)
        f.place(c.level, p, st, FLAGS)
        if (spot != null && s != null) s.props[p.asLong()] = spot
        return true
    }

    private fun build(level: ServerLevel, s: Sanctuary, kind: String, base: BlockPos, facing: Direction) {
        build0(level, s, kind, base, facing)
        // stairs take their corner shapes, fences, walls, panes and bars join up with what's beside them
        val half = (HALF[kind] ?: 4) + 2
        runCatching { Shapes.settleBox(level, base.offset(-half, -1, -half), base.offset(half, 26, half)) }
        // the decorations it put up are the town's (they stay, and go with it when it moves)
        runCatching {
            val found = HashSet<Long>()
            for (x in -half..half) for (z in -half..half) for (y in -1..26) {
                val p = base.offset(x, y, z)
                if (ValleyBlocks.isDecor(level.getBlockState(p))) found += p.asLong()
            }
            if (found.isEmpty()) s.fixtures.remove("decor:$kind") else s.fixtures["decor:$kind"] = found
        }
    }

    private fun build0(level: ServerLevel, s: Sanctuary, kind: String, base: BlockPos, facing: Direction) {
        if (kind == "rise") { GuardianRise.build(level, s, base, facing); return }
        val half = HALF[kind] ?: 4
        // clear the spot (trees as a whole) and lay a level floor, filled down so it never floats
        // (whole trees in a wider circle, so a big tree next to the spot isn't left with a branch hanging in the air)
        BiomeDresser.removeTreesIn(level, base, half + 10, base.y - 2, base.y + 30)
        for (dx in -half - 1..half + 1) for (dz in -half - 1..half + 1) {
            for (y in base.y + 1..base.y + 24) {
                val p = BlockPos(base.x + dx, y, base.z + dz)
                val st = level.getBlockState(p)
                if (!st.isAir && !ValleyBlocks.isMods(st)) level.setBlock(p, Blocks.AIR.defaultBlockState(), FLAGS)
            }
            val edge = kotlin.math.abs(dx) > half || kotlin.math.abs(dz) > half
            val top = BlockPos(base.x + dx, base.y, base.z + dz)
            if (edge) { if (!BiomeDresser.isNatural(level.getBlockState(top))) level.setBlock(top, Blocks.GRASS_BLOCK.defaultBlockState(), FLAGS) }
            for (dy in 1..4) {
                val p = top.below(dy)
                val st = level.getBlockState(p)
                if (st.isAir || !st.fluidState.isEmpty || !st.isSolid) level.setBlock(p, Blocks.DIRT.defaultBlockState(), FLAGS) else break
            }
        }
        blend(level, base, half)
        val c = B(level, base, facing)
        when (kind) {
            "basket" -> basketPost(c, s)
            "shrine" -> shrine(c, s)
            "tower" -> tower(c)
            "market" -> market(c)
            "hatchery" -> hatchery(c)
            "garden" -> garden(c)
            "spring" -> hotSpring(c)
            "relic" -> {
                relicShrine(c)
                // (its Relic Stone belongs to the town: it can't be taken away)
                val stone = c.pos(0, 1, 0)
                if (BuiltInRegistries.BLOCK.getKey(level.getBlockState(stone).block).namespace == "shadowedhearts") s.fixtures["relic"] = hashSetOf(stone.asLong())
            }
            "ruins" -> { ruins(c); s.stats["ruinStage"] = 0; s.stats["ruinDay"] = -1 }
            in ModBuildings.KINDS -> ModBuildings.build(c, s, kind)
            else -> restHouse(c, s)
        }
    }

    /**
     * The land round the levelled floor slopes back to its own height by the building's edge (no step cut into the
     * high side, no ledge on the low side). Only natural ground is moved; it keeps its own top (grass, sand, snow…).
     */
    private fun blend(level: ServerLevel, base: BlockPos, half: Int) {
        // (out to the edge of what's kept for it: a big building's further)
        val r = if (half >= 7) half + 4 else Landmarks.RADIUS
        val inner = half + 1
        if (inner >= r) return
        for (dx in -r..r) for (dz in -r..r) {
            val cheb = maxOf(kotlin.math.abs(dx), kotlin.math.abs(dz))
            val d = kotlin.math.sqrt((dx * dx + dz * dz).toDouble())
            if (cheb <= inner || d > r) continue
            val x = base.x + dx
            val z = base.z + dz
            val g = level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, x, z) - 1
            val st = level.getBlockState(BlockPos(x, g, z))
            // (only bare ground: never under a path's paving, a lamp, another building)
            if (!BiomeDresser.isNatural(st) || !st.fluidState.isEmpty || st.`is`(Blocks.DIRT_PATH)) continue
            // (from the floor's height at the floor's edge to the land's own at the circle's)
            val t = BiomeDresser.smoothstep(((maxOf(cheb.toDouble(), d) - inner) / (r - inner)).coerceIn(0.0, 1.0))
            val want = Math.round(base.y + (g - base.y) * t).toInt()
            if (want == g) continue
            val top = st
            val under = level.getBlockState(BlockPos(x, g - 1, z)).let { if (BiomeDresser.isNatural(it) && it.fluidState.isEmpty && !it.`is`(Blocks.GRASS_BLOCK)) it else Blocks.DIRT.defaultBlockState() }
            if (want > g) {
                for (y in g until want) level.setBlock(BlockPos(x, y, z), under, FLAGS)
                level.setBlock(BlockPos(x, want, z), top, FLAGS)
                val above = BlockPos(x, want + 1, z)
                if (!level.getBlockState(above).isAir && level.getBlockState(above).canBeReplaced()) level.setBlock(above, Blocks.AIR.defaultBlockState(), FLAGS)
            } else {
                for (y in want + 1..g + 2) {
                    val q = BlockPos(x, y, z)
                    val cur = level.getBlockState(q)
                    if (y <= g || cur.canBeReplaced() && cur.fluidState.isEmpty) level.setBlock(q, Blocks.AIR.defaultBlockState(), FLAGS)
                }
                level.setBlock(BlockPos(x, want, z), top, FLAGS)
            }
        }
    }

    internal fun sign(c: B, dx: Int, dy: Int, dz: Int, lines: List<String>) {
        c.set(dx, dy, dz, Blocks.OAK_SIGN.defaultBlockState().setValue(StandingSignBlock.ROTATION, 8))
        (c.level.getBlockEntity(c.pos(dx, dy, dz)) as? SignBlockEntity)?.let { be ->
            var text = SignText()
            lines.forEachIndexed { i, l -> text = text.setMessage(i, Component.literal(l)) }
            be.setText(text, true); be.setWaxed(true); be.setChanged()
        }
    }

    internal fun stairs(b: Block, facing: Direction, top: Boolean = false): BlockState = b.defaultBlockState().setValue(StairBlock.FACING, facing)
        .setValue(StairBlock.HALF, if (top) net.minecraft.world.level.block.state.properties.Half.TOP else net.minecraft.world.level.block.state.properties.Half.BOTTOM)
    internal fun hanging(): BlockState = Blocks.LANTERN.defaultBlockState().setValue(LanternBlock.HANGING, true)
    private fun abs(i: Int) = kotlin.math.abs(i)

    /** A square hipped roof: a ring of stairs facing in at each height, filled with [fill], up to a point. */
    private fun hipRoof(c: B, y0: Int, r0: Int, stair: Block, fill: Block, cap: BlockState) {
        var y = y0
        var r = r0
        while (r >= 1) {
            for (x in -r..r) for (z in -r..r) {
                val st = when {
                    abs(x) == r && abs(x) >= abs(z) -> stairs(stair, if (x > 0) Direction.WEST else Direction.EAST)
                    abs(z) == r -> stairs(stair, if (z > 0) Direction.NORTH else Direction.SOUTH)
                    else -> fill.defaultBlockState()
                }
                c.set(x, y, z, st)
            }
            y++; r--
        }
        c.set(0, y, 0, cap)
    }

    /** A gabled roof running along x: stairs on the long sides stepping up to a ridge, the ends filled in. */
    private fun gableRoof(c: B, y0: Int, halfX: Int, halfZ: Int, stair: Block, slab: BlockState, end: Block) {
        for (i in 0..halfZ + 1) {
            val z = halfZ + 1 - i
            for (x in -halfX - 1..halfX + 1) {
                if (z > 0) {
                    c.set(x, y0 + i, -z, stairs(stair, Direction.SOUTH))
                    c.set(x, y0 + i, z, stairs(stair, Direction.NORTH))
                } else c.set(x, y0 + i, 0, slab)
            }
            // the gable ends
            for (x in listOf(-halfX, halfX)) for (zz in -(z - 1)..(z - 1)) if (z - 1 >= 0) c.set(x, y0 + i, zz, end)
        }
    }

    /** The Gathering Post: a little roofed stand with the valley's basket, there from the start. */
    private fun basketPost(c: B, s: Sanctuary) {
        c.fill(-2, 2, 0, 0, -2, 2, Blocks.SPRUCE_PLANKS)
        for (x in listOf(-2, 2)) for (z in listOf(-2, 2)) for (y in 1..3) c.set(x, y, z, Blocks.SPRUCE_LOG)
        hipRoof(c, 4, 3, Blocks.SPRUCE_STAIRS, Blocks.SPRUCE_PLANKS, Blocks.SPRUCE_SLAB.defaultBlockState())
        c.set(0, 3, 0, hanging())
        c.set(0, 1, 1, com.rickygamer28.sanctuary.registry.ModContent.GATHERING_BASKET.get().defaultBlockState())
        c.set(-1, 1, 1, Blocks.HAY_BLOCK); c.set(1, 1, 1, D.st(D.APRICORN_BASKET))
        c.set(-1, 1, -1, D.st(D.POKE_PLANTER)); c.set(1, 1, -1, D.st(D.POKE_PLANTER))
        c.set(-1, 2, 1, D.st(D.APRICORN_BASKET))
        sign(c, 2, 1, -3, listOf("", "Gathering Post", "Residents bring", "their finds here"))
        val pos = c.pos(0, 1, 1)
        if (s.basketPos == null || !c.level.getBlockState(s.basketPos!!).`is`(com.rickygamer28.sanctuary.registry.ModContent.GATHERING_BASKET.get())) s.basketPos = pos
    }

    private val HEARTS = listOf(
        listOf(".#.#.", "#####", ".###.", "..#.."),
        listOf(".##.##.", "#######", "#######", ".#####.", "..###..", "...#..."),
        listOf(".###.###.", "#########", "#########", "#########", ".#######.", "..#####..", "...###...", "....#...."),
    )

    /** The Heart Shrine: a stained-glass heart on a quartz stand that grows with the Valley Heart (5 stages). */
    private fun shrine(c: B, s: Sanctuary) {
        val tier = Requests.shrineTier(s)
        val golden = tier >= 5
        val r = if (tier == 1) 3 else 4
        for (x in -r..r) for (z in -r..r) if (x * x + z * z <= r * r + 1) {
            val edge = x * x + z * z > (r - 1) * (r - 1) + 1
            c.set(x, 0, z, if (golden && edge) Blocks.GOLD_BLOCK else if (edge) Blocks.QUARTZ_BRICKS else Blocks.SMOOTH_QUARTZ)
        }
        c.set(0, 0, 0, Blocks.CHISELED_QUARTZ_BLOCK)
        val stand = if (tier >= 3) 3 else 2
        for (y in 1..stand) c.set(0, y, 0, Blocks.QUARTZ_PILLAR)
        val pattern = HEARTS[if (tier == 1) 0 else if (tier <= 3) 1 else 2]
        val w = pattern[0].length
        val base = stand + 1
        fun filled(row: Int, col: Int) = row in pattern.indices && col in 0 until w && pattern[row][col] == '#'
        for ((row, line) in pattern.withIndex()) for ((col, ch) in line.withIndex()) {
            if (ch != '#') continue
            val y = base + (pattern.size - 1 - row)
            val border = !filled(row - 1, col) || !filled(row + 1, col) || !filled(row, col - 1) || !filled(row, col + 1)
            c.set(col - w / 2, y, 0, if (golden && border) Blocks.GOLD_BLOCK else Blocks.PINK_STAINED_GLASS)
        }
        // a glowing core
        c.set(0, base + pattern.size / 2, 0, Blocks.PEARLESCENT_FROGLIGHT)
        if (tier >= 2) for ((x, z) in listOf(-2 to -2, 2 to -2, -2 to 2, 2 to 2)) c.set(x, 1, z, Blocks.POTTED_PINK_TULIP)
        if (tier >= 3) for ((x, z) in listOf(-3 to 0, 3 to 0)) { c.set(x, 1, z, Blocks.SPRUCE_FENCE); c.set(x, 2, z, Blocks.LANTERN) }
        if (tier >= 4) for ((x, z) in listOf(0 to -2, 0 to 2, -1 to 0, 1 to 0))
            c.set(x, 1, z, Blocks.PINK_CANDLE.defaultBlockState().setValue(net.minecraft.world.level.block.CandleBlock.CANDLES, 3).setValue(net.minecraft.world.level.block.CandleBlock.LIT, true))
        sign(c, 0, 1, -r - 1, listOf("", "The Heart Shrine", "Level ${Requests.level(s)}", ""))
        s.stats["shrineTier"] = tier
    }

    /**
     * Shadowed Hearts: the Relic Shrine. A round floor of pale calcite in a ring of dark deepslate, a real Relic Stone
     * on a chiselled plinth in the middle (where Shadow Pokémon are purified once their hearts are open), four dark
     * pillars crowned with amethyst and soul lanterns, and purple candles. Shadow residents' hearts open twice as fast near it.
     */
    private fun relicShrine(c: B) {
        val r = 4
        for (x in -r..r) for (z in -r..r) if (x * x + z * z <= r * r + 1) {
            val d = x * x + z * z
            c.set(x, 0, z, if (d > (r - 1) * (r - 1) + 1) Blocks.DEEPSLATE_TILES else if (d > 2) Blocks.CALCITE else Blocks.POLISHED_DEEPSLATE)
        }
        c.set(0, 0, 0, Blocks.CHISELED_DEEPSLATE)
        val stone = BuiltInRegistries.BLOCK.get(net.minecraft.resources.ResourceLocation.fromNamespaceAndPath("shadowedhearts", "relic_stone"))
        c.set(0, 1, 0, if (stone == Blocks.AIR) Blocks.LODESTONE else stone)
        for ((x, z) in listOf(-3 to -3, 3 to -3, -3 to 3, 3 to 3)) {
            c.set(x, 0, z, Blocks.POLISHED_DEEPSLATE)
            for (y in 1..3) c.set(x, y, z, Blocks.POLISHED_DEEPSLATE_WALL)
            c.set(x, 4, z, Blocks.AMETHYST_BLOCK)
            c.set(x, 5, z, Blocks.AMETHYST_CLUSTER)
            c.set(x, 3, z + if (z < 0) 1 else -1, Blocks.SOUL_LANTERN.defaultBlockState().setValue(net.minecraft.world.level.block.LanternBlock.HANGING, false))
        }
        // (the lanterns sit on little ledges)
        for ((x, z) in listOf(-3 to -2, 3 to -2, -3 to 2, 3 to 2))
            c.set(x, 2, z, Blocks.POLISHED_DEEPSLATE_SLAB.defaultBlockState().setValue(net.minecraft.world.level.block.SlabBlock.TYPE, net.minecraft.world.level.block.state.properties.SlabType.TOP))
        for ((x, z) in listOf(-2 to 0, 2 to 0, 0 to 2, 0 to -2))
            c.set(x, 1, z, Blocks.PURPLE_CANDLE.defaultBlockState().setValue(net.minecraft.world.level.block.CandleBlock.CANDLES, 2).setValue(net.minecraft.world.level.block.CandleBlock.LIT, true))
        sign(c, 1, 1, -r - 1, listOf("", "The Relic Shrine", "Shadow hearts", "open faster here"))
    }

    /** A stone-and-spruce lookout: a map room below, a ladder up the inside to a railed platform under a peaked roof. */
    private fun tower(c: B) {
        c.fill(-3, 3, 0, 0, -3, 3, Blocks.COBBLESTONE)
        c.fill(-2, 2, 0, 0, -2, 2, Blocks.STONE_BRICKS)
        for (y in 1..9) for (x in -2..2) for (z in -2..2) {
            val corner = abs(x) == 2 && abs(z) == 2
            val wall = abs(x) == 2 || abs(z) == 2
            if (!wall) continue
            val window = (x == 0 || z == 0) && (y == 2 || y == 6 || y == 9)
            c.set(x, y, z, when {
                window -> Blocks.GLASS_PANE
                y <= 3 -> if (corner) Blocks.CHISELED_STONE_BRICKS else if ((x + y + z) % 4 == 0) Blocks.MOSSY_STONE_BRICKS else Blocks.STONE_BRICKS
                corner -> Blocks.SPRUCE_LOG
                else -> Blocks.SPRUCE_PLANKS
            })
        }
        val door = Blocks.SPRUCE_DOOR.defaultBlockState().setValue(DoorBlock.FACING, Direction.NORTH)
        c.set(0, 1, -2, door.setValue(DoorBlock.HALF, DoubleBlockHalf.LOWER)); c.set(0, 2, -2, door.setValue(DoorBlock.HALF, DoubleBlockHalf.UPPER))
        // the map room
        c.set(-1, 1, 1, Blocks.CARTOGRAPHY_TABLE); c.set(-1, 1, -1, Blocks.BARREL); c.set(1, 1, -1, Blocks.LANTERN)
        // (a chair at the map table, with CobbleFurnies)
        furn(c, null, -1, 1, 0, "spruce_chair", Direction.SOUTH)
        for (y in 1..10) c.set(1, y, 1, Blocks.LADDER.defaultBlockState().setValue(LadderBlock.FACING, Direction.NORTH))
        // the platform and its railing
        for (x in -4..4) for (z in -4..4) if (!(x == 1 && z == 1)) c.set(x, 10, z, Blocks.SPRUCE_PLANKS)
        for (x in -4..4) for (z in -4..4) if (abs(x) == 4 || abs(z) == 4) c.set(x, 11, z, Blocks.SPRUCE_FENCE)
        for (x in listOf(-3, 3)) for (z in listOf(-3, 3)) for (y in 11..13) c.set(x, y, z, Blocks.SPRUCE_LOG)
        // brackets under the overhang
        for (i in -1..1) {
            c.set(i, 9, -3, stairs(Blocks.SPRUCE_STAIRS, Direction.SOUTH, true)); c.set(i, 9, 3, stairs(Blocks.SPRUCE_STAIRS, Direction.NORTH, true))
            c.set(-3, 9, i, stairs(Blocks.SPRUCE_STAIRS, Direction.EAST, true)); c.set(3, 9, i, stairs(Blocks.SPRUCE_STAIRS, Direction.WEST, true))
        }
        hipRoof(c, 14, 4, Blocks.SPRUCE_STAIRS, Blocks.SPRUCE_PLANKS, Blocks.SPRUCE_FENCE.defaultBlockState())
        c.set(0, 13, 0, hanging())
        // a flag on top
        for (y in 19..21) c.set(0, y, 0, Blocks.SPRUCE_FENCE)
        c.set(1, 21, 0, Blocks.RED_WOOL); c.set(2, 21, 0, Blocks.RED_WOOL); c.set(1, 20, 0, Blocks.RED_WOOL)
    }

    /** A covered market hall: a striped tent roof on spruce posts, crates of produce, berry planters and a sign. */
    private fun market(c: B) {
        c.fill(-5, 5, 0, 0, -4, 4, Blocks.POLISHED_ANDESITE)
        for (x in -4..4) c.set(x, 0, 0, Blocks.SPRUCE_PLANKS)
        c.set(0, 0, 0, Blocks.POLISHED_ANDESITE)
        for (x in listOf(-5, 0, 5)) for (z in listOf(-4, 4)) for (y in 1..3) c.set(x, y, z, Blocks.SPRUCE_LOG)
        // the striped roof
        for (x in -6..6) for (z in -5..5) {
            val y = 4 + when (abs(z)) { 5, 4 -> 0; 3, 2 -> 1; 1 -> 2; else -> 3 }
            c.set(x, y, z, if (Math.floorMod(x, 2) == 0) Blocks.RED_WOOL else Blocks.WHITE_WOOL)
        }
        // stalls along both sides: barrels with produce on top
        // (crates of berries, apricorn baskets, melons and pumpkins)
        val produce = listOf(D.st(D.BERRY_CRATES.getValue("oran")), D.st(D.BERRY_CRATES.getValue("pecha")), Blocks.MELON.defaultBlockState(),
            D.st(D.BERRY_CRATES.getValue("cheri")), D.st(D.BERRY_CRATES.getValue("sitrus")), Blocks.PUMPKIN.defaultBlockState())
        for ((i, x) in listOf(-4, -3, -2, 2, 3, 4).withIndex()) {
            c.set(x, 1, -2, Blocks.BARREL); c.set(x, 2, -2, produce[i])
            c.set(x, 1, 2, Blocks.BARREL); c.set(x, 2, 2, if (i % 3 == 1) D.st(D.APRICORN_BASKET) else produce[(i + 3) % produce.size])
        }
        // berry planters at the back
        for (x in listOf(-4, -3, 3, 4)) {
            c.set(x, 0, 3, Blocks.DIRT)
            c.set(x, 1, 3, Blocks.SWEET_BERRY_BUSH.defaultBlockState().setValue(net.minecraft.world.level.block.SweetBerryBushBlock.AGE, 3))
        }
        for (x in listOf(-3, 3)) c.set(x, 6, 0, hanging())
        c.set(-1, 1, -3, D.st(D.POKE_PLANTER)); c.set(1, 1, -3, D.st(D.POKE_PLANTER))
        // (with CobbleFurnies: a little table with stools between the back stalls, to sit and taste the berries)
        if (furn(c, null, 0, 1, 2, "white_table")) { furn(c, null, -1, 1, 2, "red_stool", Direction.EAST); furn(c, null, 1, 1, 2, "red_stool", Direction.WEST) }
        sign(c, 0, 1, -5, listOf("", "Berry Market", "Fresh every day!", ""))
    }

    /** A barn where eggs are kept warm: incubators along the back, straw, lanterns and a red gabled roof. */
    private fun hatchery(c: B) {
        for (x in -4..4) for (z in -3..3) c.set(x, 0, z, if (abs(x) == 4 || abs(z) == 3) Blocks.COBBLESTONE else Blocks.OAK_PLANKS)
        for (y in 1..3) for (x in -4..4) for (z in -3..3) {
            val post = abs(x) == 4 && abs(z) == 3 || x == 0 && abs(z) == 3 || abs(x) == 4 && z == 0
            val wall = abs(x) == 4 || abs(z) == 3
            if (post) c.set(x, y, z, Blocks.DARK_OAK_LOG)
            else if (wall) c.set(x, y, z, if (y == 2 && (abs(x) == 2 && abs(z) == 3 || abs(z) == 1 && abs(x) == 4)) Blocks.GLASS_PANE else Blocks.RED_TERRACOTTA)
        }
        for (x in -4..4) c.set(x, 3, -3, Blocks.DARK_OAK_PLANKS)
        for (x in -4..4) c.set(x, 3, 3, Blocks.DARK_OAK_PLANKS)
        val door = Blocks.SPRUCE_DOOR.defaultBlockState().setValue(DoorBlock.FACING, Direction.NORTH)
        c.set(-1, 1, -3, door.setValue(DoorBlock.HALF, DoubleBlockHalf.LOWER)); c.set(-1, 2, -3, door.setValue(DoorBlock.HALF, DoubleBlockHalf.UPPER))
        gableRoof(c, 4, 4, 3, Blocks.DARK_OAK_STAIRS, Blocks.DARK_OAK_SLAB.defaultBlockState(), Blocks.RED_TERRACOTTA)
        // inside: incubators along the back, straw and lanterns
        val incubator = com.rickygamer28.sanctuary.registry.ModContent.INCUBATOR.get()
        for (x in listOf(-3, -1, 1, 3)) c.set(x, 1, 2, incubator.defaultBlockState())
        for ((x, z) in listOf(-3 to -2, 3 to -2, 3 to 0)) c.set(x, 1, z, Blocks.HAY_BLOCK)
        c.set(-3, 2, -2, Blocks.HAY_BLOCK)
        c.set(-3, 3, -2, Blocks.LANTERN); c.set(3, 2, 0, Blocks.LANTERN)
        for (x in -1..1) c.set(x, 1, 0, Blocks.YELLOW_CARPET)
        c.set(0, 0, 0, Blocks.OAK_PLANKS)
        // (with CobbleFurnies: an armchair to watch the eggs from, and a pothos)
        if (furn(c, null, -2, 1, 0, "yellow_armchair", Direction.EAST)) furn(c, null, 2, 1, -2, "potted_pothos")
        sign(c, 1, 1, -4, listOf("", "Hatchery", "Eggs hatch here", "on their own"))
    }

    /** A cottage with a red roof and a chimney: a healing machine, beds residents nap in, a reading corner and a rug. */
    private fun restHouse(c: B, s: Sanctuary) {
        // (inside, a Pokémon Center's tiled floor)
        val tiles = runCatching { D.st(D.POKE_TILES) }.getOrElse { Blocks.OAK_PLANKS.defaultBlockState() }
        for (x in -5..5) for (z in -4..4) if (abs(x) == 5 || abs(z) == 4) c.set(x, 0, z, Blocks.COBBLESTONE) else c.set(x, 0, z, tiles)
        for (y in 1..3) for (x in -5..5) for (z in -4..4) {
            val post = abs(x) == 5 && abs(z) == 4 || x == 0 && abs(z) == 4 || abs(x) == 5 && z == 0
            val wall = abs(x) == 5 || abs(z) == 4
            if (post) c.set(x, y, z, Blocks.STRIPPED_OAK_LOG)
            else if (wall) c.set(x, y, z, when {
                y == 2 && (abs(x) in 2..3 && abs(z) == 4 || abs(z) == 2 && abs(x) == 5) -> Blocks.GLASS_PANE
                y == 1 -> Blocks.OAK_PLANKS
                else -> Blocks.WHITE_TERRACOTTA
            })
        }
        val door = Blocks.OAK_DOOR.defaultBlockState().setValue(DoorBlock.FACING, Direction.NORTH)
        c.set(-2, 1, -4, door.setValue(DoorBlock.HALF, DoubleBlockHalf.LOWER)); c.set(-2, 2, -4, door.setValue(DoorBlock.HALF, DoubleBlockHalf.UPPER))
        // (a Pokémon Center's red-and-white tiled roof)
        gableRoof(c, 4, 5, 4, D.POKE_TILE_STAIRS.get(), D.st(D.POKE_TILE_SLAB), Blocks.WHITE_TERRACOTTA)
        // a chimney with smoke
        for (y in 1..10) c.set(4, y, 3, Blocks.BRICKS)
        c.set(4, 11, 3, Blocks.CAMPFIRE)
        c.set(4, 1, 2, Blocks.FURNACE.defaultBlockState().setValue(net.minecraft.world.level.block.AbstractFurnaceBlock.LIT, true))
        // inside
        BuiltInRegistries.BLOCK.get(ResourceLocation.fromNamespaceAndPath("cobblemon", "healing_machine")).takeIf { it != Blocks.AIR }?.let { c.set(0, 1, 3, it.defaultBlockState()) }
        // the healing counter either side of it, a Poké Ball lamp by the door outside
        for (x in listOf(-1, 1)) c.set(x, 1, 3, D.st(D.HEALING_COUNTER).setValue(net.minecraft.world.level.block.HorizontalDirectionalBlock.FACING, Direction.NORTH))
        c.set(-4, 1, -5, D.lampPost(true)); c.set(-4, 2, -5, D.st(D.POKE_LAMP))
        val bed = com.rickygamer28.sanctuary.registry.ModContent.POKEMON_BED.get()
        for ((x, z) in listOf(-4 to 3, -4 to 1, -2 to 3)) {
            c.set(x, 1, z, bed.defaultBlockState())
            s.props[c.pos(x, 1, z).asLong()] = "player_bed"
        }
        for (y in 1..2) { c.set(4, y, -3, Blocks.BOOKSHELF); c.set(3, y, -3, Blocks.BOOKSHELF) }
        for (x in -1..1) for (z in -1..1) c.set(x, 1, z, Blocks.RED_CARPET)
        c.set(-4, 1, -3, D.st(D.POKE_PLANTER))
        c.set(4, 3, -3, Blocks.LANTERN)
        c.set(0, 1, -2, D.st(D.BALL_CUSHION))
        // with CobbleFurnies: a reading armchair by the shelves under a floor lamp, a sofa, a nightstand between the beds
        // and a pothos; otherwise a lantern on a post
        if (furn(c, s, 3, 1, -1, "red_lamp")) {
            furn(c, s, 3, 1, -2, "red_armchair", Direction.WEST, "furni_chair")
            furn(c, s, 2, 1, 3, "red_sofa", Direction.NORTH, "furni_sofa"); furn(c, s, 3, 1, 3, "red_sofa", Direction.NORTH, "furni_sofa")
            furn(c, s, -3, 1, 3, "oak_nightstand", Direction.NORTH)
            if (!furn(c, s, -4, 1, -1, "potted_pothos")) c.set(-4, 1, -1, Blocks.LANTERN)
        } else {
            c.set(3, 1, -1, Blocks.OAK_FENCE); c.set(3, 2, -1, Blocks.LANTERN); c.set(-4, 1, -1, Blocks.LANTERN)
        }
        sign(c, 1, 1, -5, listOf("", "Rest House", "Heal up inside", ""))
    }


    /** The Berry Garden: a fenced plot of berry bushes and crops with a pond and a scarecrow, tended by Grass types. */
    private fun garden(c: B) {
        for (x in -4..4) for (z in -4..4) if (abs(x) == 4 || abs(z) == 4) c.set(x, 1, z, Blocks.OAK_FENCE)
        c.set(0, 1, -4, Blocks.OAK_FENCE_GATE.defaultBlockState().setValue(net.minecraft.world.level.block.FenceGateBlock.FACING, Direction.NORTH))
        for (x in -3..3) {
            c.set(x, 0, -2, Blocks.DIRT)
            if (x != 0) c.set(x, 1, -2, Blocks.SWEET_BERRY_BUSH.defaultBlockState().setValue(net.minecraft.world.level.block.SweetBerryBushBlock.AGE, 2 + Math.floorMod(x, 2)))
            for (z in listOf(-3, -1, 0)) c.set(x, 0, z, Blocks.DIRT_PATH)
            for ((z, crop) in listOf(1 to Blocks.WHEAT, 2 to Blocks.POTATOES, 3 to Blocks.CARROTS)) {
                if (z == 2 && x == 0) continue
                c.set(x, 0, z, Blocks.FARMLAND.defaultBlockState().setValue(net.minecraft.world.level.block.FarmBlock.MOISTURE, 7))
                c.set(x, 1, z, (crop as net.minecraft.world.level.block.CropBlock).getStateForAge(crop.maxAge))
            }
        }
        c.set(0, 0, 2, Blocks.WATER)
        c.set(0, 0, 0, Blocks.DIRT_PATH)
        c.set(3, 1, -3, Blocks.OAK_FENCE); c.set(3, 2, -3, Blocks.HAY_BLOCK); c.set(3, 3, -3, Blocks.CARVED_PUMPKIN)
        c.set(-3, 1, -3, Blocks.COMPOSTER)
        sign(c, 2, 1, -5, listOf("", "Berry Garden", "Grass types", "tend it"))
    }

    /** The volcano's hot spring: a steaming pool in a basalt rim, with stone lanterns. */
    private fun hotSpring(c: B) {
        for (x in -3..3) for (z in -3..3) {
            val rim = abs(x) == 3 || abs(z) == 3
            if (rim) c.set(x, 0, z, Blocks.POLISHED_BASALT)
            else { c.set(x, -1, z, Blocks.SMOOTH_BASALT); c.set(x, 0, z, Blocks.WATER) }
        }
        for ((x, z) in listOf(-3 to -3, 3 to -3, -3 to 3, 3 to 3)) { c.set(x, 1, z, Blocks.SMOOTH_BASALT); c.set(x, 2, z, Blocks.LANTERN) }
        sign(c, 1, 1, -4, listOf("", "Hot Spring", "Rest and heal", ""))
    }

    /** The desert ruins: a sandstone courtyard with pillars, buried to its brim (the wind uncovers it a layer a day). */
    private fun ruins(c: B) {
        for (x in -4..4) for (z in -4..4) {
            val wall = abs(x) == 4 || abs(z) == 4
            c.set(x, -4, z, if ((x + z) % 3 == 0) Blocks.CHISELED_SANDSTONE else Blocks.CUT_SANDSTONE)
            for (y in -3..0) c.set(x, y, z, when {
                wall && (x + z + y) % 5 != 0 -> Blocks.SANDSTONE
                wall -> Blocks.SAND
                else -> Blocks.SAND
            })
        }
        // pillars standing out of the sand, some broken off
        for ((i, p) in listOf(-2 to -2, 2 to -2, -2 to 2, 2 to 2).withIndex()) {
            val (x, z) = p
            val top = if (i % 2 == 0) 2 else 1
            for (y in -3..top) c.set(x, y, z, if (y == top) Blocks.CHISELED_SANDSTONE else Blocks.SMOOTH_SANDSTONE)
        }
        sign(c, 0, 1, -5, listOf("", "Desert Ruins", "The wind uncovers", "more each day"))
    }
}
