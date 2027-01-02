package com.rickygamer28.sanctuary.world

import com.rickygamer28.sanctuary.Sanctuaries
import com.rickygamer28.sanctuary.data.Sanctuary
import com.rickygamer28.sanctuary.life.Requests
import net.minecraft.core.BlockPos
import net.minecraft.core.Direction
import net.minecraft.core.particles.ParticleTypes
import net.minecraft.core.registries.BuiltInRegistries
import net.minecraft.nbt.CompoundTag
import net.minecraft.nbt.ListTag
import net.minecraft.nbt.StringTag
import net.minecraft.nbt.Tag
import net.minecraft.resources.ResourceLocation
import net.minecraft.server.level.ServerLevel
import net.minecraft.sounds.SoundEvents
import net.minecraft.sounds.SoundSource
import net.minecraft.tags.BlockTags
import net.minecraft.tags.FluidTags
import net.minecraft.util.RandomSource
import net.minecraft.world.level.block.Block
import net.minecraft.world.level.block.Blocks
import net.minecraft.world.level.block.BushBlock
import net.minecraft.world.level.block.DoublePlantBlock
import net.minecraft.world.level.block.FenceBlock
import net.minecraft.world.level.block.IronBarsBlock
import net.minecraft.world.level.block.LiquidBlock
import net.minecraft.world.level.block.SugarCaneBlock
import net.minecraft.world.level.block.WaterlilyBlock
import net.minecraft.world.level.block.SnowLayerBlock
import net.minecraft.world.level.block.StairBlock
import net.minecraft.world.level.block.WallBlock
import net.minecraft.world.level.block.state.properties.Half
import net.minecraft.world.level.block.state.properties.WallSide
import net.minecraft.world.level.block.entity.BrushableBlockEntity
import net.minecraft.world.level.block.state.BlockState
import net.minecraft.world.level.block.state.properties.BlockStateProperties
import net.minecraft.world.level.block.state.properties.DoubleBlockHalf
import net.minecraft.world.level.block.state.properties.RailShape
import net.minecraft.world.level.levelgen.Heightmap
import net.minecraft.world.level.storage.loot.BuiltInLootTables
import kotlin.math.abs
import kotlin.random.Random

/**
 * What the Valley Heart adds to the habitats themselves, in three waves that come with levels it already has:
 *
 *  - Decorated Routes: small details of each habitat's own (reeds and stepping stones by the lake, mushroom rings in
 *    the forest, snow drifts and icicles on the peak, graves and cobwebs by the haunted tower, bones in the dragons'
 *    den, sparking cables at the power plant…).
 *  - Blooming Valley: one or two features per habitat that residents visit (a treehouse in the Great Tree, a pier
 *    and a waterfall on the lake, a mine track and a fossil wall in the mountain, an oasis, a lava field, a frozen
 *    pond and an ice slide, a bone arch over nests, a graveyard, a boardwalk among giant mushrooms, a tea party in a
 *    hedge garden, pylons that Electric types power up).
 *  - Lanterns Everywhere: every habitat lights up its own way, the features too.
 *
 * Everything goes up a few pieces at a time, only on finished ground (dressed, at its proper height, off the routes,
 * away from landmarks, dens, the route decorations and residents' spots), in the materials of the habitat's look.
 * Every block of a piece is remembered with what it replaced, so a piece can be checked: one that a rebuild, a new
 * look or a change of the land broke is taken away cleanly (water and ground put back) and built again where it
 * fits. The leftover check leaves the pieces' columns alone, as it does landmarks and dens.
 */
object HabitatUpgrades {
    private const val FLAGS = Block.UPDATE_CLIENTS
    internal const val W = BiomeDresser.WATER_Y
    private const val AIR_ID = "minecraft:air"
    private const val WATER_ID = "minecraft:water"

    /** The habitats that get them (custom types' habitats keep their own looks). */
    private val ZONES = listOf("water", "grass", "rock", "ground", "fire", "ice", "dragon", "ghost", "poison", "fairy", "electric")

    // ================================================================== what's remembered

    /** One piece: every block it put down (with what was there before), the ground it rests on and its spots. */
    class Piece(
        val zone: String,
        val look: Int,
        val blocks: LongArray,
        val placed: List<String>,
        val orig: List<String>,
        val rests: LongArray,
        val spots: LongArray,
        val spotKinds: List<String>,
        /** Columns water falls through (the waterfall). */
        val flow: LongArray,
        /** Where it was built from: x, z, direction, and 1 for a piece down in the caves. */
        val info: IntArray,
        /** The feature this piece lights up (it goes when that goes). */
        val parent: String?,
    ) {
        val cave get() = info.size > 3 && info[3] == 1

        fun save(): CompoundTag = CompoundTag().also { t ->
            t.putString("Z", zone)
            t.putInt("L", look)
            t.putLongArray("B", blocks)
            t.put("P", strings(placed))
            t.put("O", strings(orig))
            t.putLongArray("R", rests)
            t.putLongArray("S", spots)
            t.put("K", strings(spotKinds))
            t.putLongArray("F", flow)
            t.putIntArray("I", info)
            parent?.let { t.putString("Up", it) }
        }

        companion object {
            private fun strings(l: List<String>) = ListTag().also { tag -> l.forEach { tag.add(StringTag.valueOf(it)) } }
            private fun list(t: CompoundTag, k: String): List<String> = t.getList(k, Tag.TAG_STRING.toInt()).map { it.asString }

            fun load(t: CompoundTag): Piece? {
                val blocks = t.getLongArray("B")
                val placed = list(t, "P")
                val orig = list(t, "O")
                if (blocks.isEmpty() || placed.size != blocks.size || orig.size != blocks.size) return null
                val spots = t.getLongArray("S")
                val kinds = list(t, "K")
                if (kinds.size != spots.size) return null
                return Piece(t.getString("Z"), t.getInt("L"), blocks, placed, orig, t.getLongArray("R"), spots, kinds,
                    t.getLongArray("F"), t.getIntArray("I"), if (t.contains("Up")) t.getString("Up") else null)
            }
        }
    }

    internal fun pack(x: Int, z: Int): Long = (x.toLong() shl 32) or (z.toLong() and 0xFFFFFFFFL)
    private fun id(st: BlockState): String = BuiltInRegistries.BLOCK.getKey(st.block).toString()
    private fun block(id: String): Block = BuiltInRegistries.BLOCK.get(ResourceLocation.parse(id))

    /** Blocks and columns of every piece, worked out again whenever a piece comes or goes. */
    private class Cover(val blocks: HashSet<Long>, val cols: HashSet<Long>, val flow: HashSet<Long>, val above: HashSet<Long>)

    private fun cover(s: Sanctuary): Cover {
        (s.habitatCache as? Cover)?.let { return it }
        val blocks = HashSet<Long>()
        val cols = HashSet<Long>()
        val flow = HashSet<Long>()
        val above = HashSet<Long>()
        for (p in s.habitatPieces.values) {
            for ((i, b) in p.blocks.withIndex()) {
                blocks += b
                val q = BlockPos.of(b)
                cols += pack(q.x, q.z)
                if (p.placed[i] != AIR_ID && (p.orig[i] == AIR_ID || p.orig[i] == WATER_ID)) above += b
            }
            for (f in p.flow) { flow += f; cols += f }
        }
        return Cover(blocks, cols, flow, above).also { s.habitatCache = it }
    }

    private fun changed(s: Sanctuary) { s.habitatCache = null }

    /** Is (x, z) under one of the pieces? The leftover check and the terrain test leave those columns' pieces be. */
    fun covers(s: Sanctuary, x: Int, z: Int): Boolean = s.habitatPieces.isNotEmpty() && pack(x, z) in cover(s).cols

    /** Is [p] a block of one of the pieces? */
    fun isPiece(s: Sanctuary, p: BlockPos): Boolean = s.habitatPieces.isNotEmpty() && p.asLong() in cover(s).blocks

    /** For the self-test: the pieces with blocks in column (x, z), and each of those blocks (its height, what was put there, what's there now). */
    fun describeColumn(level: ServerLevel, s: Sanctuary, x: Int, z: Int): String {
        val out = ArrayList<String>()
        for ((key, p) in s.habitatPieces) {
            val here = p.blocks.indices.filter { val q = BlockPos.of(p.blocks[it]); q.x == x && q.z == z }
            if (here.isEmpty()) continue
            out += "$key: " + here.joinToString { i -> val q = BlockPos.of(p.blocks[i]); "y${q.y} ${p.placed[i].substringAfter(':')}->${id(level.getBlockState(q)).substringAfter(':')} (was ${p.orig[i].substringAfter(':')})" }
        }
        return if (out.isEmpty()) "no piece" else out.joinToString("; ")
    }

    /**
     * Is [p] a block a piece stood up on the land or in the water (a stepping stone, a bone, a pier post…, not
     * ground it was set into)? When the column is wiped it goes too, even if it's natural rock.
     */
    fun standsOnLand(s: Sanctuary, p: BlockPos): Boolean = s.habitatPieces.isNotEmpty() && p.asLong() in cover(s).above

    /** Does a piece's water fall through (x, z) on purpose (the waterfall)? */
    fun flowColumn(s: Sanctuary, x: Int, z: Int): Boolean = s.habitatPieces.isNotEmpty() && pack(x, z) in cover(s).flow

    /** Is there a piece within [r] blocks of (x, z)? (Dens and residents' spots keep away from them.) */
    fun near(s: Sanctuary, x: Int, z: Int, r: Int): Boolean {
        if (s.habitatPieces.isEmpty()) return false
        val cols = cover(s).cols
        for (dx in -r..r) for (dz in -r..r) if (pack(x + dx, z + dz) in cols) return true
        return false
    }

    /** What the bridges are made of. */
    private val BRIDGE_BLOCKS: Set<Block> = setOf(
        Blocks.STRIPPED_SPRUCE_LOG, Blocks.SPRUCE_LOG, Blocks.CHERRY_LOG, Blocks.MANGROVE_LOG, Blocks.DARK_OAK_LOG,
        Blocks.MUD_BRICKS, Blocks.MUD_BRICK_STAIRS, Blocks.SMOOTH_STONE, Blocks.SMOOTH_STONE_SLAB, Blocks.POLISHED_ANDESITE_STAIRS,
        Blocks.CUT_SANDSTONE, Blocks.CUT_SANDSTONE_SLAB, Blocks.CHISELED_SANDSTONE, Blocks.SANDSTONE_STAIRS,
        Blocks.CUT_RED_SANDSTONE, Blocks.CUT_RED_SANDSTONE_SLAB, Blocks.CHISELED_RED_SANDSTONE, Blocks.RED_SANDSTONE_STAIRS,
        Blocks.STONE_BRICK_SLAB, Blocks.STONE_BRICK_WALL, Blocks.STONE_BRICK_STAIRS,
        Blocks.POLISHED_BLACKSTONE_BRICKS, Blocks.POLISHED_BLACKSTONE_BRICK_SLAB, Blocks.POLISHED_BLACKSTONE_BRICK_WALL,
        Blocks.POLISHED_BLACKSTONE_BRICK_STAIRS, Blocks.CHISELED_POLISHED_BLACKSTONE,
    )

    /** Blocks the pieces are made of (so the cleanup knows they belong). */
    val BLOCKS: Set<Block> = setOf(
        Blocks.OAK_PLANKS, Blocks.SPRUCE_PLANKS, Blocks.BIRCH_PLANKS, Blocks.JUNGLE_PLANKS, Blocks.DARK_OAK_PLANKS, Blocks.MANGROVE_PLANKS,
        Blocks.CHERRY_PLANKS, Blocks.ACACIA_PLANKS,
        Blocks.OAK_SLAB, Blocks.SPRUCE_SLAB, Blocks.BIRCH_SLAB, Blocks.JUNGLE_SLAB, Blocks.DARK_OAK_SLAB, Blocks.MANGROVE_SLAB,
        Blocks.CHERRY_SLAB, Blocks.ACACIA_SLAB,
        Blocks.OAK_FENCE, Blocks.SPRUCE_FENCE, Blocks.BIRCH_FENCE, Blocks.JUNGLE_FENCE, Blocks.DARK_OAK_FENCE, Blocks.MANGROVE_FENCE,
        Blocks.CHERRY_FENCE, Blocks.ACACIA_FENCE,
        Blocks.OAK_STAIRS, Blocks.SPRUCE_STAIRS, Blocks.BIRCH_STAIRS, Blocks.JUNGLE_STAIRS, Blocks.DARK_OAK_STAIRS, Blocks.MANGROVE_STAIRS,
        Blocks.CHERRY_STAIRS, Blocks.ACACIA_STAIRS,
        Blocks.LADDER, Blocks.BEEHIVE, Blocks.LANTERN, Blocks.SOUL_LANTERN, Blocks.CHAIN, Blocks.IRON_BARS, Blocks.RAIL,
        Blocks.COAL_ORE, Blocks.IRON_ORE, Blocks.COPPER_ORE, Blocks.DEEPSLATE_COAL_ORE, Blocks.DEEPSLATE_IRON_ORE,
        Blocks.SUSPICIOUS_GRAVEL, Blocks.SUSPICIOUS_SAND, Blocks.HAY_BLOCK, Blocks.CAMPFIRE,
        Blocks.CANDLE, Blocks.WHITE_CANDLE, Blocks.PINK_CANDLE, Blocks.MAGENTA_CANDLE, Blocks.LIGHT_BLUE_CANDLE, Blocks.WHITE_CARPET,
        Blocks.CAVE_VINES, Blocks.END_ROD, Blocks.WAXED_COPPER_BULB, Blocks.LIGHTNING_ROD, Blocks.SEA_LANTERN, Blocks.SEA_PICKLE, Blocks.SKELETON_SKULL,
        Blocks.COBWEB, Blocks.BONE_BLOCK, Blocks.PACKED_ICE, Blocks.BLUE_ICE, Blocks.ICE, Blocks.SNOW, Blocks.SNOW_BLOCK, Blocks.SUGAR_CANE,
        Blocks.LILY_PAD, Blocks.RED_MUSHROOM, Blocks.BROWN_MUSHROOM, Blocks.RED_MUSHROOM_BLOCK, Blocks.BROWN_MUSHROOM_BLOCK,
        Blocks.MUSHROOM_STEM, Blocks.SHROOMLIGHT, Blocks.MOSS_CARPET, Blocks.FERN, Blocks.LARGE_FERN, Blocks.DEAD_BUSH, Blocks.PODZOL,
        Blocks.COARSE_DIRT, Blocks.MYCELIUM, Blocks.BASALT, Blocks.SMOOTH_BASALT, Blocks.BLACKSTONE, Blocks.POLISHED_BLACKSTONE,
        Blocks.SANDSTONE_WALL, Blocks.RED_SANDSTONE_WALL, Blocks.COBBLESTONE_WALL, Blocks.SANDSTONE, Blocks.SMOOTH_SANDSTONE,
        Blocks.RED_SANDSTONE, Blocks.STONE_BRICKS, Blocks.CRACKED_STONE_BRICKS, Blocks.MOSSY_STONE_BRICKS, Blocks.CHISELED_STONE_BRICKS,
        Blocks.COBBLESTONE, Blocks.MOSSY_COBBLESTONE, Blocks.STONE, Blocks.ANDESITE, Blocks.DIORITE, Blocks.CALCITE, Blocks.TUFF,
        Blocks.COBBLED_DEEPSLATE, Blocks.AMETHYST_BLOCK, Blocks.AMETHYST_CLUSTER, Blocks.PEARLESCENT_FROGLIGHT, Blocks.VERDANT_FROGLIGHT,
        Blocks.POLISHED_ANDESITE, Blocks.AZALEA_LEAVES, Blocks.FLOWERING_AZALEA_LEAVES, Blocks.CHERRY_LEAVES, Blocks.OAK_LEAVES,
        Blocks.JUNGLE_LEAVES, Blocks.JUNGLE_LOG, Blocks.OAK_LOG, Blocks.JACK_O_LANTERN, Blocks.WATER, Blocks.LAVA,
        Blocks.MUD, Blocks.CLAY, Blocks.GRAVEL, Blocks.SAND,
    ) + BRIDGE_BLOCKS + HabitatHouses.BLOCKS

    // ================================================================== the waves

    private class Detail(val name: String, val build: (Build, Int, Int, Random) -> Boolean)
    internal class Site(val x: Int, val z: Int, val dir: Direction)
    internal enum class Where { LAND, SHORE, GREAT_TREE, LAKE, HILL, ROUTE }
    internal class Feature(val name: String, val where: Where, val lit: Boolean, val build: (Build, Site, Boolean) -> Boolean)

    private val DETAILS: Map<String, List<Detail>> by lazy {
        mapOf(
            "water" to listOf(Detail("reeds", ::reeds), Detail("stepping_stones", ::steppingStones)),
            "grass" to listOf(Detail("mushroom_ring", ::mushroomRing), Detail("ferns", ::ferns)),
            "ice" to listOf(Detail("snow_drift", ::snowDrift), Detail("icicles", ::icicles)),
            "rock" to listOf(Detail("rubble", ::rubble)),
            "ground" to listOf(Detail("dry_bushes", ::dryBushes)),
            "fire" to listOf(Detail("scorched_rocks", ::scorched)),
            "dragon" to listOf(Detail("bones", ::bones)),
            "ghost" to listOf(Detail("grave", ::grave), Detail("cobwebs", ::cobwebs)),
            "poison" to listOf(Detail("mushroom_clump", ::mushroomClump)),
            "fairy" to listOf(Detail("flower_ring", ::flowerRing)),
            "electric" to listOf(Detail("cable", ::cable)),
        )
    }

    private val FEATURES: Map<String, List<Feature>> by lazy {
        mapOf(
            "grass" to listOf(Feature("treehouse", Where.GREAT_TREE, true, ::treehouse)),
            "water" to listOf(Feature("pier", Where.SHORE, true, ::pier), Feature("waterfall", Where.SHORE, false, ::waterfall)),
            "rock" to listOf(Feature("mine_track", Where.LAND, true, ::mineTrack), Feature("fossil_wall", Where.LAND, false, ::fossilWall)),
            "ground" to listOf(Feature("oasis", Where.LAND, true, ::oasis)),
            "fire" to listOf(Feature("lava_field", Where.LAND, false, ::lavaField)),
            "ice" to listOf(Feature("frozen_pond", Where.LAND, false, ::frozenPond), Feature("ice_slide", Where.LAND, false, ::iceSlide)),
            "dragon" to listOf(Feature("bone_arch", Where.LAND, true, ::boneArch)),
            "ghost" to listOf(Feature("graveyard", Where.LAND, true, ::graveyard)),
            "poison" to listOf(Feature("boardwalk", Where.LAND, true, ::boardwalk)),
            "fairy" to listOf(Feature("tea_party", Where.LAND, true, ::teaParty)),
            "electric" to listOf(Feature("pylons", Where.LAND, true, ::pylons)),
        ).let { m -> ZONES.associateWith { z -> m[z].orEmpty() + HabitatHouses.features(z) } }
    }

    private val POND: Feature by lazy { Feature("pond", Where.LAND, false, ::pond) }
    private val LAVA_CHANNEL: Feature by lazy { Feature("lava_channel", Where.LAND, false, ::lavaChannel) }

    /** The volcano's lava channels (its answer to the other habitats' rivers): by its size. */
    private fun channels(s: Sanctuary): Int = ((s.habitats["fire"]?.size() ?: 0.0) / 30.0).toInt().coerceIn(2, 4)

    private val LIGHTS: Map<String, Detail> by lazy {
        mapOf(
            "grass" to Detail("toadstool", ::toadstool), "water" to Detail("sea_pickles", ::seaPickles),
            "rock" to Detail("crystals", ::crystals), "ground" to Detail("lamp_post", ::sandLamp),
            "fire" to Detail("lava_vent", ::lavaVent), "ice" to Detail("ice_lantern", ::iceLantern),
            "dragon" to Detail("fire_bowl", ::fireBowl), "ghost" to Detail("soul_lantern", ::soulPost),
            "poison" to Detail("shroom_stalk", ::shroomStalk), "fairy" to Detail("candles", ::candles),
            "electric" to Detail("bulb_post", ::bulbPost),
        )
    }

    private fun awake(s: Sanctuary): List<String> = ZONES.filter { it in s.unlocked && s.habitats.containsKey(it) }

    /** Cobbleworkers / Cobblebase: the job spots each habitat gets, where its workers do their work. */
    private val WORK_SPOTS: Map<String, List<String>> = mapOf(
        "water" to listOf("fishing_spot"), "grass" to listOf("harvest_patch", "fishing_spot"), "fairy" to listOf("harvest_patch"),
        "poison" to listOf("fishing_spot", "forage_cache"), "rock" to listOf("dig_site"), "ground" to listOf("dig_site"),
        "electric" to listOf("dig_site"), "dragon" to listOf("dig_site", "forage_cache"), "fire" to listOf("dig_site"),
        "ice" to listOf("forage_cache"), "ghost" to listOf("forage_cache"),
    )
    private val WORK_BUILDERS: Map<String, (Build, Int, Int, Random) -> Boolean> by lazy {
        mapOf("fishing_spot" to ::fishingSpot, "dig_site" to ::digSite, "harvest_patch" to ::harvestPatch, "forage_cache" to ::forageCache)
    }

    private fun details(s: Sanctuary, zone: String): Int = ((s.habitats[zone]?.size() ?: 0.0) / 7.0).toInt().coerceIn(4, 10)
    private fun lights(s: Sanctuary, zone: String): Int = ((s.habitats[zone]?.size() ?: 0.0) / 9.0).toInt().coerceIn(3, 8)

    /** Every piece a habitat gets at this level of the Valley Heart, by key. */
    private fun keys(s: Sanctuary, zone: String, lv: Int): List<String> = buildList {
        // a pond for swim-only residents of this habitat, when it has no water of its own (at any level of the Heart)
        val pond = "p:$zone:pond"
        if (pond in s.habitatPieces || zone in swimmerHomes(s) && hasWater[s.id to zone] == false) add(pond)
        // the volcano's lava channels (at any level of the Heart, as the rivers are)
        if (zone == "fire") for (i in 0 until channels(s)) add("v:fire:$i")
        // a shrine for each legendary resident living here (the first two), at any level of the Heart
        if (runCatching { com.rickygamer28.sanctuary.SanctuaryConfig.legendShrines.get() }.getOrDefault(true))
            for (sp in com.rickygamer28.sanctuary.life.Legends.shrineSpecies(s, System.currentTimeMillis() / 50L).get(zone).orEmpty()) add("m:$zone:$sp")
        // job spots (at any level of the Heart), while workers work in this valley
        if (com.rickygamer28.sanctuary.compat.Workers.active(s)) for (k in WORK_SPOTS[zone].orEmpty()) add("w:$zone:$k")
        // (the features first: they're the big ones, and need the room before the little details take it)
        if (lv >= Requests.BLOOM_LEVEL) {
            val houses = HabitatHouses.on(s)
            for (f in FEATURES[zone].orEmpty()) if (houses || f.name !in HabitatHouses.NAMES) add("f:$zone:${f.name}")
            // the arch (and its signpost) where the habitat's route comes in
            if (houses) add("g:$zone")
        }
        if (lv >= Requests.DECOR_LEVEL) for (i in 0 until details(s, zone)) add("d:$zone:$i")
        if (lv >= Requests.LANTERNS_LEVEL) {
            for (f in FEATURES[zone].orEmpty()) if (f.lit) add("a:$zone:${f.name}")
            for (i in 0 until lights(s, zone)) add("l:$zone:$i")
        }
    }

    // ------------------------------------------------------------------ swimmers' ponds

    /** Habitats (not the lake's) that swim-only residents call home (other types than Water, or Water types whose trainer chose their other type's habitat). */
    fun swimmerHomes(s: Sanctuary): Set<String> {
        val rt = com.rickygamer28.sanctuary.life.Residents.runtime(s)
        val ring = ZoneLayout.ring(s)
        val out = HashSet<String>()
        for (e in rt.roster) {
            val pk = e.pokemon
            if (!TypeLogic.waterOnly(pk)) continue
            val home = TypeLogic.homeZone(pk, s.residents[pk.uuid], ring, s) ?: continue
            if (home != "water" && home in ZONES) out += home
        }
        // (the self-test has no residents: it has ponds made in a few habitats, to see them built)
        if (com.rickygamer28.sanctuary.SelfTest.active) out += listOf("fire", "electric", "rock", "grass").filter { it in s.unlocked }
        return out
    }

    /** Whether a habitat has water of its own (a pond pocket, pools), once found out. */
    private val hasWater = HashMap<Pair<java.util.UUID, String>, Boolean>()

    /** Finds out whether [zone] has water of its own; null while too little of it is loaded to tell. */
    private fun findWater(level: ServerLevel, s: Sanctuary, zone: String): Boolean? {
        if (ZoneLayout.pockets(s).any { it.host == zone && (it.zone == "water" || it.zone == "poison") && it.live(s) }) return true
        if (zone in Rivers.zones(s)) return true
        val rs = RandomSource.create(s.seed + zone.hashCode())
        var loaded = 0
        var wet = 0
        repeat(80) {
            val (x, z) = ZoneLayout.randomPoint(s, zone, rs, front = false) ?: return@repeat
            if (!level.hasChunk(x shr 4, z shr 4)) return@repeat
            loaded++
            if (com.rickygamer28.sanctuary.life.Behaviour.isWater(level, x, z)) wet++
        }
        if (loaded < 30) return null
        // a few drops here and there aren't somewhere to live
        return wet >= 3
    }

    /** The water a pond (or the oasis) put in [zone], where its swimmers can be. */
    fun pondWater(s: Sanctuary, zone: String): List<Long> {
        val out = ArrayList<Long>()
        for ((key, p) in s.habitatPieces) {
            if (p.zone != zone || !(key.startsWith("p:") || key == "f:ground:oasis")) continue
            for (i in p.blocks.indices) if (p.placed[i] == WATER_ID) out += p.blocks[i]
        }
        return out
    }

    /** Keys that didn't work out after a few tries (until the next server start or rebuild), and the tries so far. */
    private val given = HashMap<java.util.UUID, HashSet<String>>()
    private val tries = HashMap<Pair<java.util.UUID, String>, Int>()
    /** How often each piece was mended since the server started (one that keeps breaking is left be). */
    private val mended = HashMap<Pair<java.util.UUID, String>, Int>()
    /** Why a feature found no spot, last time it looked (for the self-test). */
    private val whyNot = HashMap<Pair<java.util.UUID, String>, String>()
    /** Pylon bulbs an Electric type lit, and until when. */
    private val litUntil = HashMap<Long, Long>()
    private var healFrom = 0

    /** A rebuild starts over: everything may be tried again. */
    fun forget(id: java.util.UUID) {
        given.remove(id)
        hasWater.keys.removeIf { it.first == id }
        tries.keys.removeIf { it.first == id }
        mended.keys.removeIf { it.first == id }
    }

    /** Pieces still to come in the awake habitats (that haven't been given up on). */
    fun pending(s: Sanctuary): Int {
        val lv = Requests.level(s)
        val gone = given[s.id].orEmpty()
        return awake(s).sumOf { z ->
            keys(s, z, lv).count { it !in s.habitatPieces && it !in gone && (!it.startsWith("a:") || "f:" + it.removePrefix("a:") in s.habitatPieces) }
        } + Rivers.crossings(s).count { it.key !in s.habitatPieces && it.key !in gone } +
            springKeys(s).count { it !in s.habitatPieces && it !in gone }
    }

    /** The springs: one where each river rises (if the land there climbs: a mountain's foot). */
    private fun springKeys(s: Sanctuary): List<String> =
        if (s.riverStyle >= 2) Rivers.rivers(s).indices.map { "r:$it" } else emptyList()

    fun busy(s: Sanctuary): Boolean = pending(s) > 0

    /** For the self-test: the chunks of pieces that aren't loaded (so they can't be checked and mended). */
    fun unloadedChunks(level: ServerLevel, s: Sanctuary): Set<net.minecraft.world.level.ChunkPos> {
        val out = HashSet<net.minecraft.world.level.ChunkPos>()
        for (p in s.habitatPieces.values) for (b in p.blocks) {
            val q = BlockPos.of(b)
            if (!level.hasChunk(q.x shr 4, q.z shr 4)) out += net.minecraft.world.level.ChunkPos(q.x shr 4, q.z shr 4)
        }
        return out
    }

    /** Called every two seconds once the valley is built and checked. */
    fun tick(level: ServerLevel, s: Sanctuary) {
        val lv = Requests.level(s)
        if (lv < Requests.DECOR_LEVEL && s.habitatPieces.isEmpty() && swimmerHomes(s).isEmpty() && Rivers.rivers(s).isEmpty()) return
        BiomeDresser.beginHeights(s)
        try { pass(level, s, lv) } finally { BiomeDresser.endHeights() }
    }

    /** When the valley last settled (this is only called while it's built and checked, every half to two seconds). */
    private val settledAt = HashMap<java.util.UUID, Long>()
    private val lastCall = HashMap<java.util.UUID, Long>()

    private fun pass(level: ServerLevel, s: Sanctuary, lv: Int) {
        // a gap since the last call: the valley was being built in between. Wait ten seconds after it settles
        // (a change of looks or a rebuild comes in several passes: nothing goes up between two of them)
        val now = level.gameTime
        if (now - (lastCall[s.id] ?: Long.MIN_VALUE / 2) > 80L) settledAt[s.id] = now
        lastCall[s.id] = now
        if (now - (settledAt[s.id] ?: now) < 200L) return
        if (heal(level, s, lv)) Sanctuaries.data(level).setDirty()
        bulbs(level, s, lv)
        sparks(level, s)
        // which swimmers' habitats have no water of their own
        for (zone in swimmerHomes(s)) if (!hasWater.containsKey(s.id to zone) && zone in s.unlocked) findWater(level, s, zone)?.let { hasWater[s.id to zone] = it }
        val test = com.rickygamer28.sanctuary.SelfTest.active
        var budget = if (test) 40 else 3
        var searches = if (test) 30 else 4
        val ctx = Ctx(level, s)
        val gone = given.getOrPut(s.id) { HashSet() }
        var placed = 0
        // bridges where the routes cross the rivers (whatever the Valley Heart's level)
        for (c in Rivers.crossings(s)) {
            val key = c.key
            if (key in s.habitatPieces || key in gone) continue
            if (searches-- <= 0) break
            val t = (tries[s.id to key] ?: 0)
            val result = runCatching { attemptBridge(ctx, c) }.getOrElse {
                com.rickygamer28.sanctuary.CobblemonSanctuary.LOGGER.warn("Sanctuary: bridge {} failed: {}", key, it.toString())
                false
            }
            when (result) {
                true -> { tries.remove(s.id to key); placed++; budget-- }
                false -> { if (t + 1 >= maxTries(key)) { gone += key; tries.remove(s.id to key) } else tries[s.id to key] = t + 1 }
                null -> {}
            }
        }
        for (key in springKeys(s)) {
            if (key in s.habitatPieces || key in gone) continue
            if (searches-- <= 0) break
            val t = (tries[s.id to key] ?: 0)
            when (runCatching { attemptSpring(ctx, key) }.getOrElse { false }) {
                true -> { tries.remove(s.id to key); placed++; budget-- }
                false -> { if (t + 1 >= maxTries(key)) { gone += key; tries.remove(s.id to key) } else tries[s.id to key] = t + 1 }
                null -> {}
            }
        }
        outer@ for (zone in awake(s)) {
            for (key in keys(s, zone, lv)) {
                if (key in s.habitatPieces || key in gone) continue
                if (key.startsWith("a:") && "f:" + key.removePrefix("a:") !in s.habitatPieces) continue
                // (the searches for a spot are few each time: the rest wait, but the little pieces still go up)
                if (key[0] == 'f' || key[0] == 'a' || key[0] == 'p' || key[0] == 'v' || key[0] == 'g') { if (searches <= 0) continue; searches-- }
                val t = (tries[s.id to key] ?: 0)
                val result = runCatching { attempt(ctx, zone, key, t) }.getOrElse {
                    com.rickygamer28.sanctuary.CobblemonSanctuary.LOGGER.warn("Sanctuary: habitat piece {} failed: {}", key, it.toString())
                    false
                }
                when (result) {
                    true -> { tries.remove(s.id to key); placed++; if (--budget <= 0) break@outer }
                    false -> { if (t + 1 >= maxTries(key)) { gone += key; tries.remove(s.id to key) } else tries[s.id to key] = t + 1 }
                    null -> {} // not loaded around there: not a try
                }
            }
        }
        if (placed > 0) { changed(s); Sanctuaries.data(level).setDirty() }
    }

    /**
     * While the valley is still being built: a bridge goes up as soon as the land around its crossing is finished
     * (a big valley takes a long while, and till then the path ends at the river).
     */
    fun earlyBridges(level: ServerLevel, s: Sanctuary) {
        if (Rivers.rivers(s).isEmpty()) return
        val gone = given.getOrPut(s.id) { HashSet() }
        BiomeDresser.beginHeights(s)
        try {
            val ctx = Ctx(level, s)
            var placed = 0
            var searches = 2
            for (c in Rivers.crossings(s)) {
                val key = c.key
                if (key in s.habitatPieces || key in gone || !finishedAround(s, c)) continue
                if (searches-- <= 0) break
                val t = (tries[s.id to key] ?: 0)
                val result = runCatching { attemptBridge(ctx, c) }.getOrElse {
                    com.rickygamer28.sanctuary.CobblemonSanctuary.LOGGER.warn("Sanctuary: bridge {} failed: {}", key, it.toString())
                    false
                }
                when (result) {
                    true -> { tries.remove(s.id to key); placed++ }
                    false -> { if (t + 1 >= maxTries(key)) { gone += key; tries.remove(s.id to key) } else tries[s.id to key] = t + 1 }
                    null -> {}
                }
            }
            for ((i, rv) in Rivers.rivers(s).withIndex()) {
                val key = "r:$i"
                if (s.riverStyle < 2 || key in s.habitatPieces || key in gone || !finishedNear(s, kotlin.math.floor(rv.xs[0]).toInt(), kotlin.math.floor(rv.zs[0]).toInt(), 28)) continue
                if (searches-- <= 0) break
                val t = (tries[s.id to key] ?: 0)
                when (runCatching { attemptSpring(ctx, key) }.getOrElse { false }) {
                    true -> { tries.remove(s.id to key); placed++ }
                    false -> { if (t + 1 >= maxTries(key)) { gone += key; tries.remove(s.id to key) } else tries[s.id to key] = t + 1 }
                    null -> {}
                }
            }
            if (placed > 0) { changed(s); Sanctuaries.data(level).setDirty() }
        } finally {
            BiomeDresser.endHeights()
        }
    }

    private fun finishedNear(s: Sanctuary, x: Int, z: Int, r: Int): Boolean {
        for (dx in -r..r step 2) for (dz in -r..r step 2) {
            val idx = ColumnOrder.indexOf(x + dx - s.center.x, z + dz - s.center.z)
            if (idx < 0) continue
            if (!s.dressed.get(idx) || !s.decorated.get(idx) || !s.furnished.get(idx) || s.wipe.get(idx)) return false
        }
        return true
    }

    /** Every column around a crossing (its line, both ways, and a little to the sides) built, with all its waves. */
    private fun finishedAround(s: Sanctuary, c: Rivers.Crossing): Boolean {
        val side = c.axis.clockWise
        for (a in -40..40 step 2) for (w in -6..6 step 2) for (ax in listOf(c.axis, side)) {
            val o = if (ax == c.axis) side else c.axis
            val x = c.x + ax.stepX * a + o.stepX * w
            val z = c.z + ax.stepZ * a + o.stepZ * w
            val idx = ColumnOrder.indexOf(x - s.center.x, z - s.center.z)
            if (idx < 0) continue
            if (!s.dressed.get(idx) || !s.decorated.get(idx) || !s.furnished.get(idx) || s.wipe.get(idx)) return false
        }
        return true
    }

    private fun maxTries(key: String) = if (key[0] == 'f' || key[0] == 'p' || key[0] == 'b' || key[0] == 'v' || key[0] == 'r' || key[0] == 'g') 8 else 5

    /** Tries to build [key]: true if it went up, false if no spot fitted, null if the land there isn't loaded. */
    private fun attempt(ctx: Ctx, zone: String, key: String, t: Int): Boolean? {
        val s = ctx.s
        val kind = key.substringAfterLast(':')
        when (key[0]) {
            'm' -> {
                val rs = RandomSource.create(seed(s, key, t))
                var loaded = 0
                repeat(20) { n ->
                    val (x, z) = ZoneLayout.randomPoint(s, zone, rs, front = false) ?: return@repeat
                    if (!ctx.level.hasChunk(x shr 4, z shr 4)) return@repeat
                    loaded++
                    val b = Build(ctx, zone)
                    if (shrine(b, x, z, Random(seed(s, key, t * 31 + n))) && b.ok && !b.cave) return commit(ctx, key, b, intArrayOf(x, z, 0, 0), null) != null
                }
                return if (loaded == 0) null else false
            }
            'w' -> {
                val build = WORK_BUILDERS[kind] ?: return false
                val rs = RandomSource.create(seed(s, key, t))
                var loaded = 0
                repeat(16) { n ->
                    val (x, z) = ZoneLayout.randomPoint(s, zone, rs, front = false) ?: return@repeat
                    if (!ctx.level.hasChunk(x shr 4, z shr 4)) return@repeat
                    loaded++
                    val b = Build(ctx, zone)
                    if (build(b, x, z, Random(seed(s, key, t * 31 + n))) && b.ok && !b.cave) return commit(ctx, key, b, intArrayOf(x, z, 0, 0), null) != null
                }
                return if (loaded == 0) null else false
            }
            'd', 'l' -> {
                val i = kind.toInt()
                val detail = (if (key[0] == 'd') DETAILS[zone]?.let { it[i % it.size] } else LIGHTS[zone]) ?: return false
                val rs = RandomSource.create(seed(s, key, t))
                var loaded = 0
                repeat(10) { n ->
                    val (x, z) = ZoneLayout.randomPoint(s, zone, rs, front = false) ?: return@repeat
                    if (!ctx.level.hasChunk(x shr 4, z shr 4)) return@repeat
                    loaded++
                    val b = Build(ctx, zone)
                    val rnd = Random(seed(s, key, t * 31 + n))
                    if (detail.build(b, x, z, rnd) && b.ok) {
                        val cave = b.cave
                        return commit(ctx, key, b, intArrayOf(x, z, 0, if (cave) 1 else 0), null) != null
                    }
                }
                return if (loaded == 0) null else false
            }
            'g' -> {
                val sites = HabitatHouses.gateSites(ctx, zone) ?: return null
                val reasons = HashMap<String, Int>()
                for (site in sites) {
                    val b = Build(ctx, zone)
                    if (HabitatHouses.gate(b, site) && b.ok) return commit(ctx, key, b, intArrayOf(site.x, site.z, site.dir.get2DDataValue(), 0), null) != null
                    val why = b.why.ifEmpty { "no room" }
                    reasons[why] = (reasons[why] ?: 0) + 1
                }
                whyNot[s.id to key] = "${sites.size} spots: " + reasons.entries.sortedByDescending { it.value }.take(3).joinToString { "${it.key} ×${it.value}" }
                return false
            }
            'f', 'a', 'p', 'v' -> {
                val feature = (if (key[0] == 'p') POND else if (key[0] == 'v') LAVA_CHANNEL else FEATURES[zone]?.firstOrNull { it.name == kind }) ?: return false
                if (key[0] == 'a') {
                    val base = s.habitatPieces["f:$zone:$kind"] ?: return false
                    if (base.info.size < 3) return false
                    val site = Site(base.info[0], base.info[1], Direction.from2DDataValue(base.info[2]))
                    if (!ctx.level.hasChunk(site.x shr 4, site.z shr 4)) return null
                    val b = Build(ctx, zone, attach = true, allowLandmark = feature.where == Where.GREAT_TREE)
                    if (!feature.build(b, site, true) || !b.ok) return false
                    return commit(ctx, key, b, base.info, "f:$zone:$kind") != null
                }
                val sites = sites(ctx, zone, feature, key, t) ?: return null
                val reasons = HashMap<String, Int>()
                for (site in sites) {
                    val b = Build(ctx, zone, allowLandmark = feature.where == Where.GREAT_TREE)
                    if (feature.build(b, site, false) && b.ok) return commit(ctx, key, b, intArrayOf(site.x, site.z, site.dir.get2DDataValue(), 0), null) != null
                    val why = b.why.ifEmpty { "no room" }
                    reasons[why] = (reasons[why] ?: 0) + 1
                }
                whyNot[s.id to key] = "${sites.size} spots: " + reasons.entries.sortedByDescending { it.value }.take(3).joinToString { "${it.key} ×${it.value}" }
                return false
            }
        }
        return false
    }

    private fun seed(s: Sanctuary, key: String, t: Int): Long = s.seed * 1_000_003L + key.hashCode() * 7_919L + t * 104_729L

    /** Where a feature could go (null if none of it is loaded). */
    private fun sites(ctx: Ctx, zone: String, f: Feature, key: String, t: Int): List<Site>? {
        val s = ctx.s
        val level = ctx.level
        val rs = RandomSource.create(seed(s, key, t))
        val dirs = Direction.Plane.HORIZONTAL.toList()
        return when (f.where) {
            Where.GREAT_TREE -> {
                // (until the Great Tree has gone up, it isn't a try)
                val packed = s.landmarks[zone] ?: return null
                if (packed == Landmarks.NONE || zone in s.staleLandmarks) return null
                val p = BlockPos.of(packed)
                if (!level.hasChunk((p.x - 8) shr 4, (p.z - 8) shr 4) || !level.hasChunk((p.x + 8) shr 4, (p.z + 8) shr 4)) return null
                listOf(Site(p.x, p.z, Direction.NORTH))
            }
            Where.LAND -> {
                val out = ArrayList<Site>()
                var loaded = 0
                // (the habitats' buildings are bigger: more spots looked at)
                repeat(if (f.name in HabitatHouses.NAMES) 110 else 60) {
                    val (x, z) = ZoneLayout.randomPoint(s, zone, rs, front = false) ?: return@repeat
                    if (!level.hasChunk(x shr 4, z shr 4)) return@repeat
                    loaded++
                    val d = dirs[rs.nextInt(4)]
                    out += Site(x, z, d)
                    out += Site(x, z, d.clockWise)
                }
                if (loaded == 0) null else out
            }
            Where.HILL -> {
                // (the highest of the spots a feature on land could have)
                val out = ArrayList<Site>()
                var loaded = 0
                repeat(80) {
                    val (x, z) = ZoneLayout.randomPoint(s, zone, rs, front = false) ?: return@repeat
                    if (!level.hasChunk(x shr 4, z shr 4)) return@repeat
                    loaded++
                    out += Site(x, z, dirs[rs.nextInt(4)])
                }
                if (loaded == 0) null else out.sortedByDescending { ctx.target(it.x, it.z) }.take(40)
            }
            Where.LAKE -> {
                // out on the lake, where it's deep
                val out = ArrayList<Site>()
                var loaded = 0
                repeat(160) {
                    val (x, z) = ZoneLayout.randomPoint(s, zone, rs, front = false) ?: return@repeat
                    if (!level.hasChunk(x shr 4, z shr 4)) return@repeat
                    loaded++
                    if (ctx.target(x, z) <= W - 4) out += Site(x, z, dirs[rs.nextInt(4)])
                }
                if (loaded == 0) null else out
            }
            Where.ROUTE -> {
                // a few blocks off the habitat's route, facing it
                val out = ArrayList<Site>()
                var loaded = 0
                val pts = BiomeDresser.routePoints(s, zone, 5.0).shuffled(java.util.Random(rs.nextLong()))
                for (p in pts) {
                    val x = kotlin.math.floor(p.x).toInt()
                    val z = kotlin.math.floor(p.z).toInt()
                    if (!level.hasChunk(x shr 4, z shr 4)) continue
                    loaded++
                    val hit = ZoneLayout.locate(s, x, z) ?: continue
                    if (hit.zone != zone || hit.edgeDistance < 6) continue
                    for (side in listOf(1, -1)) {
                        val cx = kotlin.math.floor(p.x + p.dz * side * 6.5).toInt()
                        val cz = kotlin.math.floor(p.z - p.dx * side * 6.5).toInt()
                        out += Site(cx, cz, Direction.getNearest(-p.dz * side, 0.0, p.dx * side))
                    }
                    if (out.size >= 40) break
                }
                if (loaded == 0) null else out
            }
            Where.SHORE -> {
                // from a spot out on the lake, walk towards the land to find the shore (the feature faces the water)
                val out = ArrayList<Site>()
                var loaded = 0
                repeat(80) {
                    val (x, z) = ZoneLayout.randomPoint(s, zone, rs, front = false) ?: return@repeat
                    if (!level.hasChunk(x shr 4, z shr 4)) return@repeat
                    loaded++
                    if (ctx.target(x, z) >= W - 1) return@repeat
                    for (d in dirs.shuffled(java.util.Random(rs.nextLong()))) {
                        var cx = x
                        var cz = z
                        for (step in 1..16) {
                            cx += d.stepX; cz += d.stepZ
                            if (!level.hasChunk(cx shr 4, cz shr 4)) break
                            val t2 = ctx.target(cx, cz)
                            if (t2 >= W) { if (t2 <= W + 2) out += Site(cx, cz, d.opposite); break }
                        }
                    }
                }
                if (loaded == 0) null else out
            }
        }
    }

    private fun commit(ctx: Ctx, key: String, b: Build, info: IntArray, parent: String?): Piece? {
        // (water put where a cave runs beside or under it would run off into the cave)
        if (!b.cave) for ((k, st) in b.plan) {
            if (!st.`is`(Blocks.WATER)) continue
            val q = BlockPos.of(k)
            for (d in listOf(Direction.DOWN, Direction.NORTH, Direction.SOUTH, Direction.EAST, Direction.WEST)) {
                val n = q.relative(d)
                if (b.plan.containsKey(n.asLong()) || Caves.at(ctx.s, n.x, n.z) == null) continue
                val ns = ctx.level.getBlockState(n)
                if (ns.isAir || !ns.fluidState.isEmpty) { whyNot[ctx.s.id to key] = "water by a cave"; return null }
            }
        }
        val piece = b.commit(info, parent) ?: return null
        val s = ctx.s
        s.habitatPieces[key] = piece
        for (i in piece.spots.indices) if (!s.props.containsKey(piece.spots[i])) s.props[piece.spots[i]] = piece.spotKinds[i]
        changed(s)
        return piece
    }

    // ================================================================== checking and mending

    /** Why each piece was last found broken (for the self-test). */
    private val brokeWhy = HashMap<Pair<java.util.UUID, String>, String>()
    /** For the self-test: what the last heal made of each piece, and when. */
    private val healSaw = HashMap<Pair<java.util.UUID, String>, String>()

    private fun broke(s: Sanctuary, key: String, why: String): Boolean { brokeWhy[s.id to key] = why; return false }

    /** Is the piece as it was built? null when its land isn't loaded (it can't be told). */
    private fun intact(level: ServerLevel, s: Sanctuary, key: String, p: Piece, lv: Int): Boolean? {
        for (b in p.blocks) { val q = BlockPos.of(b); if (!level.hasChunk(q.x shr 4, q.z shr 4)) return null }
        if (p.parent != null && p.parent !in s.habitatPieces) return broke(s, key, "feature gone")
        // what it's for is no longer here (the Heart lost levels: a reset)
        val need = when (key[0]) { 'p', 'b', 'v', 'r', 'w', 'm' -> 0; 'd' -> Requests.DECOR_LEVEL; 'f', 'g' -> Requests.BLOOM_LEVEL; else -> Requests.LANTERNS_LEVEL }
        if (lv < need) return broke(s, key, "heart level")
        // the habitats' buildings and arches: only while the owner has them on
        if ((key[0] == 'g' || key[0] == 'f' && key.substringAfterLast(':') in HabitatHouses.NAMES) && !HabitatHouses.on(s)) return broke(s, key, "turned off")
        // a job spot: only while workers work in this valley (the mod is there, and they're on)
        if (key[0] == 'w' && !com.rickygamer28.sanctuary.compat.Workers.active(s)) return broke(s, key, "workers off")
        // a legend's shrine: only while that legend lives here (and calls this habitat home)
        if (key[0] == 'm' && (!runCatching { com.rickygamer28.sanctuary.SanctuaryConfig.legendShrines.get() }.getOrDefault(true) ||
                key.substringAfterLast(':') !in com.rickygamer28.sanctuary.life.Legends.shrineSpecies(s, level.gameTime)[p.zone].orEmpty())) return broke(s, key, "legend gone")
        val ax = if (p.info.size >= 2) p.info[0] else BlockPos.of(p.blocks[0]).x
        val az = if (p.info.size >= 2) p.info[1] else BlockPos.of(p.blocks[0]).z
        if (key[0] == 'r') {
            // a spring: its river still rises there
            val rv = Rivers.rivers(s).getOrNull(key.substringAfter(':').toIntOrNull() ?: -1)
            if (rv == null || kotlin.math.floor(rv.xs[0]).toInt() != ax || kotlin.math.floor(rv.zs[0]).toInt() != az) return broke(s, key, "river moved")
        } else if (key[0] == 'b') {
            // a bridge: its river and route still cross there, the same way
            val c = Rivers.crossings(s).firstOrNull { it.key == key }
            if (c == null || p.info.size < 3 || c.x != ax || c.z != az || c.axis.get2DDataValue() != p.info[2]) return broke(s, key, "river moved")
            // (one from before the bridges bent with their routes: built again)
            if (s.riverStyle >= 4 && (p.info.size < 6 || p.info[5] < 2)) return broke(s, key, "new look")
            if (BiomeDresser.lookOf(s, p.zone) != p.look) return broke(s, key, "new look")
        } else {
            // an arch: its route still runs under it
            if (key[0] == 'g' && BiomeDresser.routeDistance(s, ax, az) > 2.0) return broke(s, key, "route moved")
            // the habitat moved, fell asleep or got another look
            if (ZoneLayout.locate(s, ax, az)?.zone != p.zone || p.zone !in s.unlocked) return broke(s, key, "habitat moved")
            if (BiomeDresser.lookOf(s, p.zone) != p.look) return broke(s, key, "new look")
        }
        // its water spills into a cave dug beside or under it since (the water would run on into the cave for ever)
        if (!p.cave) for (i in p.blocks.indices) {
            if (p.placed[i] != WATER_ID) continue
            val q = BlockPos.of(p.blocks[i])
            for (d in listOf(Direction.DOWN, Direction.NORTH, Direction.SOUTH, Direction.EAST, Direction.WEST)) {
                val n = q.relative(d)
                if (n.asLong() in cover(s).blocks || Caves.at(s, n.x, n.z) == null || !level.hasChunk(n.x shr 4, n.z shr 4)) continue
                val ns = level.getBlockState(n)
                if (ns.isAir || ns.`is`(Blocks.WATER) && !ns.fluidState.isSource) return broke(s, key, "leaks into a cave at y${n.y}")
            }
        }
        for (i in p.blocks.indices) {
            val q = BlockPos.of(p.blocks[i])
            val st = level.getBlockState(q)
            // (a spring's water runs down its steps: over its pools, where it was dug out)
            val running = key[0] == 'r' && p.placed[i] == AIR_ID && st.`is`(Blocks.WATER)
            if (!running && !same(st, p.placed[i])) return broke(s, key, "${p.placed[i].removePrefix("minecraft:")} now ${id(st).removePrefix("minecraft:")} at y${q.y}")
            if (p.cave) continue
            // the land under it changed height
            val target = BiomeDresser.targetHeight(s, q.x, q.z, ZoneLayout.HABITATS)
            when (p.orig[i]) {
                AIR_ID -> {
                    if (p.placed[i] != AIR_ID && q.y <= target) return broke(s, key, "land rose to $target")
                    // (a spring's stones were laid on the ground: the ground fell away under them, as when a habitat
                    // falls asleep and its land sinks back)
                    if (key[0] == 'r' && p.placed[i] != AIR_ID && p.placed[i] != WATER_ID && q.y > target + 1) {
                        val under = level.getBlockState(q.below())
                        if (Build.isFree(under) && p.blocks.indexOf(q.below().asLong()).let { j -> j < 0 || p.placed[j] == AIR_ID }) return broke(s, key, "nothing under it at y${q.y}")
                    }
                }
                WATER_ID -> if (q.y > W || q.y <= target) return broke(s, key, "lake bed now $target")
                // (the ground all round still that high: the land's just a little over its planned height there,
                // as where two habitats' land blends; it didn't fall)
                else -> if (q.y > target && !groundAround(level, q)) return broke(s, key, "land fell to $target")
            }
        }
        for (r in p.rests) {
            val st = level.getBlockState(BlockPos.of(r))
            if (st.isAir || !st.fluidState.isEmpty) return broke(s, key, "ground under it gone")
        }
        return true
    }

    /** Is [st] (still) the block a piece put there? */
    private fun same(st: BlockState, placed: String): Boolean {
        if (placed == AIR_ID) return Build.isFree(st)
        val now = id(st)
        if (now == placed) return true
        // a brushed block of the fossil wall is plain gravel (or sand) now: that's how it should be
        // (a pond in the snow freezes over: still the pond)
        if (placed == WATER_ID && now == "minecraft:ice") return true
        // (a bit of path trodden back to dirt, or grown over: still the path's ground)
        if (placed == "minecraft:dirt_path" && (now == "minecraft:dirt" || now == "minecraft:grass_block" || now == "minecraft:coarse_dirt")) return true
        return placed == "minecraft:suspicious_gravel" && now == "minecraft:gravel" || placed == "minecraft:suspicious_sand" && now == "minecraft:sand"
    }

    /** Checks some of the pieces; the broken ones are taken away (to be built again). Returns true if anything changed. */
    private fun heal(level: ServerLevel, s: Sanctuary, lv: Int): Boolean {
        if (s.habitatPieces.isEmpty()) return false
        val keys = s.habitatPieces.keys.toList()
        val n = minOf(keys.size, if (com.rickygamer28.sanctuary.SelfTest.active) keys.size else 60)
        var any = false
        // the lights of a feature first go with it: features are checked before their lights
        val order = (0 until n).map { keys[(healFrom + it) % keys.size] }.sortedBy { if (it.startsWith("f:")) 0 else 1 }
        healFrom = (healFrom + n) % maxOf(1, keys.size)
        for (key in order) {
            val p = s.habitatPieces[key] ?: continue
            val ok = intact(level, s, key, p, lv)
            if (com.rickygamer28.sanctuary.SelfTest.active) healSaw[s.id to key] = "$ok at ${level.gameTime}"
            if (ok != false) {
                // a rebuild forgot the spot (it clears the valley's spots): give it back
                for (i in p.spots.indices) if (!s.props.containsKey(p.spots[i]) && !level.getBlockState(BlockPos.of(p.spots[i])).isAir) s.props[p.spots[i]] = p.spotKinds[i]
                continue
            }
            takeDown(level, s, key, p)
            any = true
            // one that keeps breaking by itself (something keeps undoing it) is left be until the next start; the
            // land changing under it, a new look or the habitat moving just has it built again
            val why = brokeWhy[s.id to key].orEmpty()
            val changedLand = why.startsWith("habitat moved") || why.startsWith("river moved") || why.startsWith("new look") || why.startsWith("land ") ||
                why.startsWith("lake bed") || why.startsWith("ground under") || why.startsWith("feature gone") || why.startsWith("heart level") ||
                why.startsWith("workers off") || why.startsWith("legend gone") || why.startsWith("leaks into")
            val m = (mended[s.id to key] ?: 0) + (if (changedLand) 0 else 1)
            mended[s.id to key] = m
            if (m > 3) given.getOrPut(s.id) { HashSet() } += key
        }
        // lights whose feature went
        for ((key, p) in s.habitatPieces.entries.toList()) if (p.parent != null && p.parent !in s.habitatPieces) { takeDown(level, s, key, p); any = true }
        return any
    }

    /**
     * The ground on at least two of [q]'s four sides reaches up to its height (so a block there is part of the
     * ground: taken away, it would leave a pit).
     */
    private fun groundAround(level: ServerLevel, q: BlockPos): Boolean {
        // (never over air: the land under it is lower now, and it would be left floating)
        val under = level.getBlockState(q.below())
        if (Build.isFree(under) || !under.fluidState.isEmpty) return false
        var high = 0
        for (d in net.minecraft.core.Direction.Plane.HORIZONTAL) {
            val nx = q.x + d.stepX
            val nz = q.z + d.stepZ
            if (!level.hasChunk(nx shr 4, nz shr 4)) continue
            var y = level.getHeight(net.minecraft.world.level.levelgen.Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, nx, nz) - 1
            // (the ground, or a whole block set in it such as another piece's paving: not a post or a lamp on it)
            while (y >= q.y) {
                val np = BlockPos(nx, y, nz)
                val st = level.getBlockState(np)
                if (BiomeDresser.isNatural(st) || st.isCollisionShapeFullBlock(level, np) && !st.`is`(net.minecraft.tags.BlockTags.LOGS)) break
                y--
            }
            if (y >= q.y) high++
        }
        return high >= 2
    }

    /** Takes a piece away: its blocks that are still there go (water first), and what they replaced comes back. */
    private fun takeDown(level: ServerLevel, s: Sanctuary, key: String, p: Piece) {
        // (the ground where it stood is looked at again by the leftover check: holes it leaves are filled)
        run {
            val cols = HashSet<Long>()
            for (b in p.blocks) { val q = BlockPos.of(b); if (cols.add((q.x.toLong() shl 32) or (q.z.toLong() and 0xFFFFFFFFL))) SanctuaryGenerator.touchedAt(s, q.x, q.z) }
        }
        val idx = p.blocks.indices.sortedWith(compareBy<Int>({ if (p.placed[it] == WATER_ID || p.placed[it] == "minecraft:lava") 0 else 1 }, { -BlockPos.of(p.blocks[it]).y }))
        for (i in idx) {
            val q = BlockPos.of(p.blocks[i])
            if (!level.hasChunk(q.x shr 4, q.z shr 4)) continue
            val st = level.getBlockState(q)
            if (p.placed[i] == AIR_ID) {
                // dug out: the ground comes back if the land is still meant to be that high
                if (Build.isFree(st) && p.orig[i] != AIR_ID && p.orig[i] != WATER_ID && (q.y <= BiomeDresser.targetHeight(s, q.x, q.z, ZoneLayout.HABITATS) || groundAround(level, q)))
                    level.setBlock(q, block(p.orig[i]).defaultBlockState(), FLAGS)
                continue
            }
            if (!same(st, p.placed[i])) continue // something else is there now: not ours to touch
            val target = BiomeDresser.targetHeight(s, q.x, q.z, ZoneLayout.HABITATS)
            val back = when {
                p.cave -> if (p.orig[i] == AIR_ID) Blocks.AIR.defaultBlockState() else block(p.orig[i]).defaultBlockState()
                p.orig[i] == WATER_ID -> if (q.y in (target + 1)..W) Blocks.WATER.defaultBlockState() else if (q.y > target) Blocks.AIR.defaultBlockState() else null
                p.orig[i] == AIR_ID -> if (q.y > target) Blocks.AIR.defaultBlockState() else null
                // (ground it was set into comes back while the ground all round is still that high: taken away, it
                // left a hole two blocks deep that nobody could climb out of)
                else -> if (q.y <= target || groundAround(level, q)) block(p.orig[i]).defaultBlockState() else Blocks.AIR.defaultBlockState()
            } ?: continue
            if (back.isAir) (level.getBlockEntity(q) as? net.minecraft.world.Container)?.let { net.minecraft.world.Containers.dropContents(level, q, it) }
            if (back.isAir && !p.cave && p.orig[i] != AIR_ID && p.orig[i] != WATER_ID) Trace.note(q.x, q.z, "$key down: ground at y${q.y} not put back (land $target)")
            level.setBlock(q, back, FLAGS)
        }
        // the water still falling from the spring goes at once (not left to drain over the next seconds)
        for (f in p.flow) {
            val fx = (f shr 32).toInt()
            val fz = f.toInt()
            if (!level.hasChunk(fx shr 4, fz shr 4)) continue
            for (y in W + 1..W + 12) {
                val q = BlockPos(fx, y, fz)
                if (level.getBlockState(q).`is`(Blocks.WATER)) level.setBlock(q, Blocks.AIR.defaultBlockState(), FLAGS)
            }
        }
        for (i in p.spots.indices) if (s.props[p.spots[i]] == p.spotKinds[i]) s.props.remove(p.spots[i])
        s.habitatPieces.remove(key)
        changed(s)
    }

    /**
     * Habitats about to be built again (a new look, a habitat moving in): their pieces come down first, cleanly,
     * while the ground they're set in is still there (a pond's or oasis's water was left behind, to spill, when the
     * ground went first). They go up again on the new ground.
     */
    fun takeDownIn(level: ServerLevel, s: Sanctuary, zones: Set<String>) {
        if (s.habitatPieces.isEmpty() || zones.isEmpty()) return
        var any = false
        for ((key, p) in s.habitatPieces.entries.toList()) {
            val x = if (p.info.size >= 2) p.info[0] else BlockPos.of(p.blocks[0]).x
            val z = if (p.info.size >= 2) p.info[1] else BlockPos.of(p.blocks[0]).z
            val hit = ZoneLayout.locate(s, x, z)
            val touched = p.zone in zones || hit != null && (hit.zone in zones || hit.neighbour in zones && hit.edgeDistance < 30)
            if (!touched) continue
            if (p.blocks.any { b -> val q = BlockPos.of(b); !level.hasChunk(q.x shr 4, q.z shr 4) }) continue
            takeDown(level, s, key, p)
            any = true
        }
        if (any) Sanctuaries.data(level).setDirty()
    }

    // ================================================================== little effects

    /** Sparks fly off the power plant's cables and pylons when someone is near. */
    private fun sparks(level: ServerLevel, s: Sanctuary) {
        if (level.players().isEmpty()) return
        for ((key, p) in s.habitatPieces) {
            if (!key.startsWith("d:electric") && key != "f:electric:pylons") continue
            val chains = p.blocks.indices.filter { p.placed[it] == "minecraft:chain" }
            if (chains.isEmpty()) continue
            val q = BlockPos.of(p.blocks[chains[level.random.nextInt(chains.size)]])
            if (level.players().none { it.blockPosition().distSqr(q) < 40.0 * 40.0 }) continue
            if (level.random.nextInt(3) != 0) continue
            level.sendParticles(ParticleTypes.ELECTRIC_SPARK, q.x + 0.5, q.y + 0.5, q.z + 0.5, 6, 0.3, 0.2, 0.3, 0.05)
        }
    }

    /** An Electric type powered up a pylon: its bulbs light (for a minute, until the lanterns come: then for good). */
    fun powerUp(level: ServerLevel, s: Sanctuary, at: BlockPos) {
        val p = POWERED.mapNotNull { s.habitatPieces[it] }.firstOrNull { at.asLong() in it.spots } ?: return
        val until = level.gameTime + 1200L
        for (i in p.blocks.indices) {
            if (p.placed[i] != "minecraft:waxed_copper_bulb") continue
            val q = BlockPos.of(p.blocks[i])
            val st = level.getBlockState(q)
            if (!st.`is`(Blocks.WAXED_COPPER_BULB)) continue
            if (!st.getValue(BlockStateProperties.LIT)) {
                level.setBlock(q, st.setValue(BlockStateProperties.LIT, true), FLAGS)
                level.playSound(null, q, SoundEvents.COPPER_BULB_TURN_ON, SoundSource.BLOCKS, 1f, 1f)
            }
            litUntil[q.asLong()] = until
            level.sendParticles(ParticleTypes.ELECTRIC_SPARK, q.x + 0.5, q.y + 0.5, q.z + 0.5, 12, 0.4, 0.4, 0.4, 0.1)
        }
    }

    /** The pieces whose copper bulbs an Electric type lights up (the pylons, the lightning tower). */
    private val POWERED = listOf("f:electric:pylons", "f:electric:lightning_tower")

    /** With Lanterns Everywhere the pylons' bulbs stay lit; before it, the ones an Electric type lit go out again. */
    private fun bulbs(level: ServerLevel, s: Sanctuary, lv: Int) {
        val now = level.gameTime
        for (p in POWERED.mapNotNull { s.habitatPieces[it] }) for (i in p.blocks.indices) {
            if (p.placed[i] != "minecraft:waxed_copper_bulb") continue
            val q = BlockPos.of(p.blocks[i])
            if (!level.hasChunk(q.x shr 4, q.z shr 4)) continue
            val st = level.getBlockState(q)
            if (!st.`is`(Blocks.WAXED_COPPER_BULB)) continue
            val on = lv >= Requests.LANTERNS_LEVEL || (litUntil[q.asLong()] ?: 0L) > now
            if (st.getValue(BlockStateProperties.LIT) != on) level.setBlock(q, st.setValue(BlockStateProperties.LIT, on), FLAGS)
            if (!on) litUntil.remove(q.asLong())
        }
    }

    // ================================================================== the self-test

    /**
     * For the self-test: every piece whole, standing on something, its water and lava kept in, off the routes,
     * in its own habitat, and its spots known. Returns a summary line.
     */
    fun check(level: ServerLevel, s: Sanctuary, find: (String, Int, Int, Int, String) -> Unit): String {
        val lv = Requests.level(s)
        val pieces = s.habitatPieces
        val own = HashSet<Long>()
        for (p in pieces.values) for (b in p.blocks) own += b
        var blocks = 0
        for ((key, p) in pieces) {
            blocks += p.blocks.size
            val first = BlockPos.of(p.blocks[0])
            when (intact(level, s, key, p, lv)) {
                false -> find("habitat piece broken", first.x, first.y, first.z, "$key (${brokeWhy[s.id to key] ?: "?"}; mended ${mended[s.id to key] ?: 0}, given up ${key in given[s.id].orEmpty()}, heal saw ${healSaw[s.id to key] ?: "nothing"}, now ${level.gameTime}, settled ${level.gameTime - (settledAt[s.id] ?: level.gameTime)} ticks ago)")
                null -> find("habitat piece not loaded", first.x, first.y, first.z, key)
                true -> {}
            }
            // standing: every block joined (through the piece) to something that isn't the piece
            val set = p.blocks.indices.filter { p.placed[it] != AIR_ID }.map { p.blocks[it] }.toHashSet()
            val held = HashSet<Long>()
            val queue = ArrayDeque<Long>()
            for (b in set) {
                val q = BlockPos.of(b)
                val st = level.getBlockState(q)
                if (Direction.entries.any { d ->
                        val n = q.relative(d)
                        if (n.asLong() in set) return@any false
                        val ns = level.getBlockState(n)
                        !ns.isAir && (ns.fluidState.isEmpty || st.`is`(Blocks.LILY_PAD) && d == Direction.DOWN || !st.fluidState.isEmpty || st.hasProperty(BlockStateProperties.WATERLOGGED))
                    }) { held += b; queue += b }
            }
            while (queue.isNotEmpty()) {
                val q = BlockPos.of(queue.removeFirst())
                for (d in Direction.entries) {
                    val n = q.relative(d).asLong()
                    if (n in set && held.add(n)) queue += n
                }
            }
            for (b in set) if (b !in held) { val q = BlockPos.of(b); find("habitat piece floating", q.x, q.y, q.z, "$key ${id(level.getBlockState(q))}"); break }
            // every door: something to stand on either side of it (ground, a floor, a step or water) no more than a step
            // down, and nothing solid right in front of it
            for (b in set) {
                val q = BlockPos.of(b)
                val st = level.getBlockState(q)
                if (st.block !is net.minecraft.world.level.block.DoorBlock || st.getValue(BlockStateProperties.DOUBLE_BLOCK_HALF) != net.minecraft.world.level.block.state.properties.DoubleBlockHalf.LOWER) continue
                val f = st.getValue(BlockStateProperties.HORIZONTAL_FACING)
                for (d in listOf(f, f.opposite)) {
                    val c = q.relative(d)
                    val stand = (1..2).any { k ->
                        val u = level.getBlockState(c.below(k))
                        Build.isWater(u) || !u.isAir && (u.isFaceSturdy(level, c.below(k), Direction.UP) || u.block is net.minecraft.world.level.block.StairBlock || u.block is net.minecraft.world.level.block.SlabBlock)
                    } || level.getBlockState(c).let { it.block is net.minecraft.world.level.block.StairBlock || it.block is net.minecraft.world.level.block.SlabBlock }
                    if (!stand) { find("habitat door over a drop", c.x, c.y, c.z, key); break }
                    if (level.getBlockState(c).isCollisionShapeFullBlock(level, c)) { find("habitat door blocked", c.x, c.y, c.z, key); break }
                }
            }
            for (i in p.blocks.indices) {
                val q = BlockPos.of(p.blocks[i])
                // water and lava it put down stay where they are
                if (p.placed[i] == WATER_ID || p.placed[i] == "minecraft:lava") {
                    val open = (Direction.Plane.HORIZONTAL.toList() + Direction.DOWN).any { d ->
                        val n = q.relative(d)
                        if (p.flow.isNotEmpty() && d != Direction.DOWN && pack(n.x, n.z) in p.flow.toHashSet()) return@any false
                        val ns = level.getBlockState(n)
                        ns.isAir || ns.canBeReplaced() && ns.fluidState.isEmpty
                    }
                    if (open) find("habitat ${if (p.placed[i] == WATER_ID) "water" else "lava"} not held in", q.x, q.y, q.z, key)
                }
                if (p.placed[i] == "minecraft:lava") {
                    var burnable: String? = null
                    for (dx in -3..3) for (dz in -3..3) for (dy in 0..4) {
                        val n = q.offset(dx, dy, dz)
                        if (n.asLong() in own) continue
                        val ns = level.getBlockState(n)
                        if (ns.ignitedByLava()) burnable = id(ns)
                    }
                    burnable?.let { find("habitat lava by something that burns", q.x, q.y, q.z, "$key $it") }
                }
                // (an arch's paw-print paving is the path itself)
                if (!p.cave && key[0] != 'b' && p.placed[i] != AIR_ID && !p.placed[i].contains("paw_paving") && !p.placed[i].contains("path_tiles") && BiomeDresser.routeDistance(s, q.x, q.z) < 1.3 &&
                    q.y <= BiomeDresser.targetHeight(s, q.x, q.z, ZoneLayout.HABITATS) + 3) find("habitat piece on a route", q.x, q.y, q.z, key)
            }
            for (i in p.spots.indices) if (s.props[p.spots[i]] != p.spotKinds[i]) { val q = BlockPos.of(p.spots[i]); find("habitat spot missing", q.x, q.y, q.z, "$key ${p.spotKinds[i]}") }
            // the waterfall really falls
            if (key[0] == 'f') for (f in p.flow) {
                val fx = (f shr 32).toInt()
                val fz = f.toInt()
                if (!level.getBlockState(BlockPos(fx, W + 1, fz)).`is`(Blocks.WATER)) find("waterfall not falling", fx, W + 1, fz, key)
            }
        }
        val byWave = pieces.keys.groupingBy { it[0] }.eachCount()
        val features = pieces.entries.filter { it.key.startsWith("f:") }.map { "${it.key.removePrefix("f:")}@(${it.value.info[0] - s.center.x}, ${it.value.info[1] - s.center.z})" }
        val mends = mended.entries.filter { it.key.first == s.id && it.value > 0 }.map { "${it.key.second} ×${it.value}: ${brokeWhy[it.key] ?: "?"}" }
        val missing = awake(s).flatMap { z -> keys(s, z, lv).filter { (it.startsWith("f:") || it.startsWith("v:") || it.startsWith("g:")) && it !in pieces } }
        val crossings = Rivers.crossings(s)
        for (c in crossings) if (c.key !in pieces) find("bridge missing", c.x, W, c.z, "${c.key} (${whyNot[s.id to c.key] ?: "-"})")
        val bridges = "bridges ${crossings.count { it.key in pieces }}/${crossings.size} " +
            crossings.filter { it.key in pieces }.map { "${it.key}@(${it.x - s.center.x}, ${it.z - s.center.z}) ${pieces[it.key]!!.zone} ${pieces[it.key]!!.blocks.size} blocks" }
        return "habitat upgrades: ${byWave['d'] ?: 0} details, ${byWave['f'] ?: 0} features, ${byWave['v'] ?: 0} lava channels, ${(byWave['a'] ?: 0) + (byWave['l'] ?: 0)} lights " +
            "($blocks blocks, ${pending(s)} still to come); details by habitat ${pieces.keys.filter { it.startsWith("d:") }.groupingBy { it.split(':')[1] }.eachCount()}; " +
            "features $features; $bridges; springs ${springKeys(s).map { "$it: " + (if (it in pieces) "built (${pieces[it]!!.blocks.size} blocks)" else whyNot[s.id to it] ?: "-") }}; mended $mends; not placed: ${missing.map { "$it (${whyNot[s.id to it] ?: "-"})" }}; lights by habitat ${pieces.keys.filter { it.startsWith("l:") }.groupingBy { it.split(':')[1] }.eachCount()}"
    }

    // ================================================================== springs

    /**
     * Where a river rises at the foot of a mountain: its water comes down from a little way up the slope, in a stream
     * cut into the ground that steps down a block every few, from a spring among rocks. (Nothing where the land
     * doesn't climb there.)
     */
    private fun attemptSpring(ctx: Ctx, key: String): Boolean? {
        val s = ctx.s
        val rv = Rivers.rivers(s).getOrNull(key.substringAfter(':').toIntOrNull() ?: return false) ?: return false
        val sx = rv.xs[0]
        val sz = rv.zs[0]
        val x0 = kotlin.math.floor(sx).toInt()
        val z0 = kotlin.math.floor(sz).toInt()
        for (dx in listOf(-28, 28)) for (dz in listOf(-28, 28)) if (!ctx.level.hasChunk((x0 + dx) shr 4, (z0 + dz) shr 4)) return null
        // up the river's own line, from its start
        val k = rv.along.indexOfFirst { it >= 6.0 }.takeIf { it > 0 } ?: return false
        var ux = sx - rv.xs[k]
        var uz = sz - rv.zs[k]
        val ul = kotlin.math.sqrt(ux * ux + uz * uz).takeIf { it > 1e-6 } ?: return false
        ux /= ul; uz /= ul
        val zone = ZoneLayout.locate(s, x0, z0)?.zone ?: return false
        val b = Build(ctx, zone, bridge = true)
        val r = Random(x0 * 31L + z0)
        // the stream's cells, each with the height of its water: the first few at the river's own level, then a
        // block up every two
        class Cell(val x: Int, val z: Int, val water: Int, val ground: Int)
        class Walk(val cells: ArrayList<Cell>, val seen: HashSet<Long>, val ux: Double, val uz: Double, val why: String)
        fun walk(dx0: Double, dz0: Double): Walk {
            var wx = dx0
            var wz = dz0
            val cells = ArrayList<Cell>()
            var px = sx
            var pz = sz
            var i = 0
            val seen = HashSet<Long>()
            var why = "went the whole way"
            while (i < 26) {
                i++
                // (it bends a little toward the steeper way up)
                val cx0 = kotlin.math.floor(px).toInt()
                val cz0 = kotlin.math.floor(pz).toInt()
                val gx = (ctx.target(cx0 + 2, cz0) - ctx.target(cx0 - 2, cz0)).toDouble()
                val gz = (ctx.target(cx0, cz0 + 2) - ctx.target(cx0, cz0 - 2)).toDouble()
                val gl = kotlin.math.sqrt(gx * gx + gz * gz)
                if (gl > 0.5) { wx += 0.12 * gx / gl; wz += 0.12 * gz / gl; val l = kotlin.math.sqrt(wx * wx + wz * wz); wx /= l; wz /= l }
                px += wx
                pz += wz
                val x = kotlin.math.floor(px).toInt()
                val z = kotlin.math.floor(pz).toInt()
                if (!seen.add(pack(x, z))) continue
                val water = W + maxOf(0, (cells.size - 1) / 2)
                if (water > W + 6) break
                val g = ctx.target(x, z)
                // (it stops short of a route, a cave, another piece, or where the slope gives out)
                val stop = when {
                    ctx.route(x, z) < 4.5 -> "route"
                    Caves.at(s, x, z)?.let { cv -> cv.mouth || cv.ceil >= water - 4 } == true -> "cave"
                    pack(x, z) in ctx.pieceCols -> "piece"
                    !b.column(x, z) -> "column"
                    g < water + 1 && water == W -> "low"
                    g < water + 1 -> "slope ends"
                    !Build.isFree(ctx.level.getBlockState(BlockPos(x, g + 1, z))) -> "in the way: " + BuiltInRegistries.BLOCK.getKey(ctx.level.getBlockState(BlockPos(x, g + 1, z)).block).path
                    ctx.level.getBlockState(BlockPos(x, g, z)).let { !BiomeDresser.isNatural(it) || !it.fluidState.isEmpty } -> "not ground"
                    else -> null
                }
                if (stop == "low") { if (cells.isEmpty()) continue else { why = "stopped at $i: low"; break } }
                if (stop != null) { why = "stopped at $i: $stop"; break }
                cells += Cell(x, z, water, g)
            }
            return Walk(cells, seen, wx, wz, why)
        }
        // straight up the river's line, or turned a little either way (round a route, a rock…): the one that climbs best
        var best: Walk? = null
        for (turn in listOf(0.0, 0.6, -0.6, 1.1, -1.1)) {
            val cs = kotlin.math.cos(turn)
            val sn = kotlin.math.sin(turn)
            val w = walk(ux * cs - uz * sn, ux * sn + uz * cs)
            val top = w.cells.lastOrNull()?.water ?: W - 1
            val bestTop = best?.cells?.lastOrNull()?.water ?: W - 2
            if (top > bestTop || top == bestTop && w.cells.size > (best?.cells?.size ?: -1)) best = w
            if (top >= W + 4) break
        }
        val chosen = best!!
        val cells = chosen.cells
        val seen = chosen.seen
        ux = chosen.ux
        uz = chosen.uz
        whyNot[s.id to key] = chosen.why
        val top = cells.lastOrNull()?.water ?: return b.no("flat").also { whyNot[s.id to key] = "flat (no cells; ${whyNot[s.id to key]})" }
        // worth it only where it comes down a slope (two steps at least)
        if (top < W + 2) return b.no("flat").also { whyNot[s.id to key] = "flat (${cells.size} cells, top ${top - W}; ${whyNot[s.id to key]})" }
        // its last full step (the spring sits at the top of one)
        while (cells.size > 1 && cells[cells.size - 1].water == cells[cells.size - 2].water && cells.size % 2 != 1) cells.removeAt(cells.size - 1)
        val stone = when (zone) {
            "ice" -> listOf(bs(Blocks.STONE), bs(Blocks.PACKED_ICE), bs(Blocks.COBBLESTONE))
            "fire", "dragon" -> listOf(bs(Blocks.BLACKSTONE), bs(Blocks.BASALT), bs(Blocks.STONE))
            "ground" -> listOf(bs(Blocks.SANDSTONE), bs(Blocks.SMOOTH_SANDSTONE), bs(Blocks.STONE))
            else -> listOf(bs(Blocks.STONE), bs(Blocks.MOSSY_COBBLESTONE), bs(Blocks.COBBLESTONE))
        }
        fun rock() = stone[r.nextInt(stone.size)]
        // two wide: the line and the cell beside it
        val wide = ArrayList<Cell>()
        for ((n, c) in cells.withIndex()) {
            wide += c
            val sx2 = c.x + if (kotlin.math.abs(uz) > kotlin.math.abs(ux)) 1 else 0
            val sz2 = c.z + if (kotlin.math.abs(uz) > kotlin.math.abs(ux)) 0 else 1
            if (n < cells.size - 1 && seen.add(pack(sx2, sz2)) && b.column(sx2, sz2) && ctx.route(sx2, sz2) >= 4.5 && Caves.at(s, sx2, sz2)?.let { cv -> cv.mouth || cv.ceil >= c.water - 4 } != true) {
                val g2 = ctx.target(sx2, sz2)
                if (g2 >= c.water + 1 && Build.isFree(ctx.level.getBlockState(BlockPos(sx2, g2 + 1, sz2)))) wide += Cell(sx2, sz2, c.water, g2)
            }
        }
        val inStream = wide.mapTo(HashSet()) { pack(it.x, it.z) }
        for (c in wide) {
            val bed = BlockPos(c.x, c.water - 1, c.z)
            if (!b.ground(bed, if (r.nextInt(3) == 0) bs(Blocks.GRAVEL) else rock())) return b.no("bed: ${b.why}")
            if (!b.ground(BlockPos(c.x, c.water, c.z), bs(Blocks.WATER))) return b.no("water: ${b.why}")
            // dug out above it, to the top of the ground (and whatever grew on it)
            for (y in c.water + 1..c.ground) if (!b.ground(BlockPos(c.x, y, c.z), bs(Blocks.AIR))) return b.no("dig: ${b.why}")
            val above = BlockPos(c.x, c.ground + 1, c.z)
            if (!b.level.getBlockState(above).isAir) b.put(above, bs(Blocks.AIR), optional = true)
            // its banks hold the water running over its pools (a block over its own)
            for (d in Direction.Plane.HORIZONTAL) {
                val nx = c.x + d.stepX
                val nz = c.z + d.stepZ
                if (pack(nx, nz) in inStream) continue
                val ng = ctx.target(nx, nz)
                if (ng < W) continue // the river beside it: it runs in
                for (y in ng + 1..c.water + 1) {
                    val q = BlockPos(nx, y, nz)
                    if (!b.put(q, rock())) return b.no("bank: ${b.why}")
                }
                // a few stones along it
                if (ng >= c.water + 1 && r.nextInt(5) == 0) b.put(BlockPos(nx, ng + 1, nz), if (zone == "ice") bs(Blocks.SNOW_BLOCK) else rock(), optional = true)
            }
            b.flow += pack(c.x, c.z)
        }
        // the spring: rocks round the top of the stream, the water welling up from under them
        val head = cells.last()
        val back = BlockPos(head.x + kotlin.math.round(ux).toInt(), head.ground + 1, head.z + kotlin.math.round(uz).toInt())
        b.put(back, rock(), optional = true)
        b.put(back.above(), rock(), optional = true)
        for (d in Direction.Plane.HORIZONTAL) {
            val q = BlockPos(back.x + d.stepX, ctx.target(back.x + d.stepX, back.z + d.stepZ) + 1, back.z + d.stepZ)
            if (pack(q.x, q.z) !in inStream && r.nextInt(2) == 0) b.put(q, if (zone == "ice") bs(Blocks.SNOW_BLOCK) else rock(), optional = true)
        }
        // (the water running down the steps reaches out over the river's start)
        for (dx in -6..6) for (dz in -6..6) b.flow += pack(x0 + dx, z0 + dz)
        if (!b.ok) { whyNot[s.id to key] = b.why; return false }
        return commit(ctx, key, b, intArrayOf(x0, z0, 0, 0), null) != null
    }

    // ================================================================== bridges

    /** A bridge's blocks: its deck (and half-block slab for the ramps), rails, piers, the bank built up under it, posts. */
    private class BridgeStyle(val deck: Block, val slab: Block, val stairs: Block, val rail: Block, val pier: Block, val base: Block, val post: Block, val soul: Boolean)

    private fun bridgeStyle(zone: String, variant: Int): BridgeStyle = when (zone) {
        "grass", "bug" -> BridgeStyle(Blocks.SPRUCE_PLANKS, Blocks.SPRUCE_SLAB, Blocks.SPRUCE_STAIRS, Blocks.SPRUCE_FENCE, Blocks.STRIPPED_SPRUCE_LOG, Blocks.MOSSY_COBBLESTONE, Blocks.SPRUCE_LOG, false)
        "fairy", "psychic" -> BridgeStyle(Blocks.CHERRY_PLANKS, Blocks.CHERRY_SLAB, Blocks.CHERRY_STAIRS, Blocks.CHERRY_FENCE, Blocks.CALCITE, Blocks.CALCITE, Blocks.CHERRY_LOG, false)
        "poison" -> BridgeStyle(Blocks.MANGROVE_PLANKS, Blocks.MANGROVE_SLAB, Blocks.MANGROVE_STAIRS, Blocks.MANGROVE_FENCE, Blocks.MANGROVE_LOG, Blocks.MUD_BRICKS, Blocks.MANGROVE_LOG, false)
        "ghost", "dark" -> BridgeStyle(Blocks.DARK_OAK_PLANKS, Blocks.DARK_OAK_SLAB, Blocks.DARK_OAK_STAIRS, Blocks.DARK_OAK_FENCE, Blocks.COBBLED_DEEPSLATE, Blocks.COBBLED_DEEPSLATE, Blocks.DARK_OAK_LOG, true)
        "electric", "steel" -> BridgeStyle(Blocks.SMOOTH_STONE, Blocks.SMOOTH_STONE_SLAB, Blocks.POLISHED_ANDESITE_STAIRS, Blocks.IRON_BARS, Blocks.POLISHED_ANDESITE, Blocks.POLISHED_ANDESITE, Blocks.POLISHED_ANDESITE, false)
        "ground" -> if (variant == 1) BridgeStyle(Blocks.CUT_RED_SANDSTONE, Blocks.CUT_RED_SANDSTONE_SLAB, Blocks.RED_SANDSTONE_STAIRS, Blocks.RED_SANDSTONE_WALL, Blocks.RED_SANDSTONE, Blocks.RED_SANDSTONE, Blocks.CHISELED_RED_SANDSTONE, false)
            else BridgeStyle(Blocks.CUT_SANDSTONE, Blocks.CUT_SANDSTONE_SLAB, Blocks.SANDSTONE_STAIRS, Blocks.SANDSTONE_WALL, Blocks.SANDSTONE, Blocks.SANDSTONE, Blocks.CHISELED_SANDSTONE, false)
        "rock", "fighting" -> BridgeStyle(Blocks.STONE_BRICKS, Blocks.STONE_BRICK_SLAB, Blocks.STONE_BRICK_STAIRS, Blocks.STONE_BRICK_WALL, Blocks.STONE_BRICKS, Blocks.STONE_BRICKS, Blocks.CHISELED_STONE_BRICKS, false)
        "dragon", "fire" -> BridgeStyle(Blocks.POLISHED_BLACKSTONE_BRICKS, Blocks.POLISHED_BLACKSTONE_BRICK_SLAB, Blocks.POLISHED_BLACKSTONE_BRICK_STAIRS,
            Blocks.POLISHED_BLACKSTONE_BRICK_WALL, Blocks.POLISHED_BLACKSTONE_BRICKS, Blocks.POLISHED_BLACKSTONE_BRICKS, Blocks.CHISELED_POLISHED_BLACKSTONE, false)
        "ice" -> BridgeStyle(Blocks.SPRUCE_PLANKS, Blocks.SPRUCE_SLAB, Blocks.SPRUCE_STAIRS, Blocks.SPRUCE_FENCE, Blocks.STONE_BRICKS, Blocks.COBBLESTONE, Blocks.SPRUCE_LOG, false)
        else -> BridgeStyle(Blocks.OAK_PLANKS, Blocks.OAK_SLAB, Blocks.OAK_STAIRS, Blocks.OAK_FENCE, Blocks.STONE_BRICKS, Blocks.STONE_BRICKS, Blocks.OAK_LOG, false)
    }

    /**
     * What may stand where a bridge goes, taken down for it: a route's lamp post or sign, reeds, Cobblemon's plants,
     * a tree's leaves, or a rock or boulder standing on the ground ([above]: it's over the ground's height there).
     */
    private fun clearable(st: BlockState, above: Boolean): Boolean =
        st.`is`(Blocks.SPRUCE_FENCE) || st.`is`(Blocks.LANTERN) || st.`is`(Blocks.SOUL_LANTERN) || st.`is`(Blocks.OAK_SIGN) || st.`is`(Blocks.OAK_WALL_SIGN) ||
            st.`is`(Blocks.SPRUCE_STAIRS) || com.rickygamer28.sanctuary.registry.Decor.isPath(st) || st.`is`(Blocks.SUGAR_CANE) || st.`is`(BlockTags.LEAVES) || BiomeDresser.isCobblemonDecor(st) ||
            above && st.fluidState.isEmpty && (BiomeDresser.isNatural(st) || BiomeDresser.isClutter(st) || BiomeDresser.isModSolid(st))

    /** Builds the bridge at [c] (in the style of the habitat it stands in): true if it went up, null if it isn't all loaded. */
    private fun attemptBridge(ctx: Ctx, c: Rivers.Crossing): Boolean? {
        val s = ctx.s
        // (the land along its line, both ways, must be loaded)
        for (a in -48..48 step 8) for (w in listOf(-3, 3)) {
            val x = c.x + c.axis.stepX * a + c.axis.clockWise.stepX * w
            val z = c.z + c.axis.stepZ * a + c.axis.clockWise.stepZ * w
            if (!ctx.level.hasChunk(x shr 4, z shr 4)) return null
        }
        val zone = ZoneLayout.locate(s, c.x, c.z)?.zone?.takeIf { it != ZoneLayout.HUB && it in s.unlocked } ?: c.route
        // the way its route runs, or (where the route meets the river aslant, and that way is too long) straight across
        val reasons = ArrayList<String>()
        // newer valleys: one that bends with its route
        if (s.riverStyle >= 4) {
            val b = Build(ctx, zone, bridge = true)
            if (bentBridge(b, c) && b.ok) return commit(ctx, c.key, b, intArrayOf(c.x, c.z, c.axis.get2DDataValue(), 0, c.axis.get2DDataValue(), 2), null) != null
            reasons += "bent: " + b.why.ifEmpty { "no room" }
            b.treeAt?.let { t -> BiomeDresser.removeTreesIn(ctx.level, t, 3, t.y - 8, t.y + 24); reasons += "tree taken down"; whyNot[s.id to c.key] = reasons.joinToString(" / "); return false }
        }
        for (axis in listOf(c.axis, c.axis.clockWise)) {
            val b = Build(ctx, zone, bridge = true)
            if (bridge(b, c, axis) && b.ok) return commit(ctx, c.key, b, intArrayOf(c.x, c.z, c.axis.get2DDataValue(), 0, axis.get2DDataValue(), 2), null) != null
            reasons += b.why.ifEmpty { "no room" }
            // a tree standing where it goes: the whole tree comes down (the next try builds it)
            b.treeAt?.let { t -> BiomeDresser.removeTreesIn(ctx.level, t, 3, t.y - 8, t.y + 24); reasons += "tree taken down" }
        }
        whyNot[s.id to c.key] = reasons.joinToString(" / ")
        return false
    }

    /**
     * A bridge carrying a route over a river: a deck five wide (a three-block walk between rails), two blocks clear
     * of the water so swimmers pass under it, ramps of half blocks down to the path on either bank with the bank
     * built up under them, piers in the river every few blocks with corbels under the deck between them, and lamp
     * posts at both ends (and in the middle of a long one).
     */
    private fun bridge(b: Build, c: Rivers.Crossing, d: Direction): Boolean {
        val s = b.s
        val st = bridgeStyle(b.zone, BiomeDresser.variantOf(s, b.zone))
        val side = d.clockWise
        fun cx(a: Int, w: Int) = c.x + d.stepX * a + side.stepX * w
        fun cz(a: Int, w: Int) = c.z + d.stepZ * a + side.stepZ * w
        fun t(a: Int, w: Int) = b.ctx.target(cx(a, w), cz(a, w))
        fun wet(a: Int) = (-2..2).any { w -> t(a, w) < W }
        fun highest(a: Int) = (-2..2).maxOf { w -> t(a, w) }
        // the water along its line
        var a0 = (-3..3).firstOrNull { wet(it) } ?: return b.no("no water")
        var a1 = a0
        while (a0 > -34 && wet(a0 - 1)) a0--
        while (a1 < 34 && wet(a1 + 1)) a1++
        // (a strip of bank too short to come down onto and go up again from, with water past it, as where the river
        // bends back across its line: the bridge carries on over that water too, rather than land in it)
        fun more(from: Int, dir: Int): Int? { for (k in 1..7) if (wet(from + dir * k)) return from + dir * k; return null }
        while (a1 < 34) { val n = more(a1, 1) ?: break; a1 = n; while (a1 < 34 && wet(a1 + 1)) a1++ }
        while (a0 > -34) { val n = more(a0, -1) ?: break; a0 = n; while (a0 > -34 && wet(a0 - 1)) a0-- }
        if (a1 - a0 + 1 > 32) return b.no("too long")
        val span = a1 - a0 + 1
        // how high it walks (in half blocks: the top of a full block at y is 2y+2, of a slab 2y+1): over the water two
        // blocks clear (one on a short one) and over everything under it; ramps on both sides down to the path
        var top = 2 * W + (if (span >= 5) 8 else 6)
        for (a in a0..a1) top = maxOf(top, 2 * highest(a) + 2)
        // and level with the path where it reaches the water on either side (the higher of the two: it ramps down
        // to the lower one), so the path never ends at a drop
        top = maxOf(top, 2 * t(a0 - 1, 0) + 2, 2 * t(a1 + 1, 0) + 2)
        if (top > 2 * W + 24) return b.no("banks too high")
        val plane = HashMap<Int, Int>()
        for (a in a0..a1) plane[a] = top
        fun ramp(dir: Int): Int? {
            var p = top
            var a = if (dir < 0) a0 - 1 else a1 + 1
            var n = 0
            while (true) {
                val floor = 2 * highest(a) + 2
                p = maxOf(p - 1, floor)
                plane[a] = p
                if (p <= floor) return a
                if (++n > 20) return null
                a += dir
            }
        }
        val aStart = ramp(-1) ?: return b.no("no bank for the ramp")
        val aEnd = ramp(1) ?: return b.no("no bank for the ramp")
        // (each end comes down onto dry land)
        for (a in listOf(aStart, aEnd)) if ((-1..1).any { w -> t(a, w) < W }) return b.no("lands in the water")
        fun deckY(p: Int) = if (p % 2 == 0) p / 2 - 1 else (p - 1) / 2
        fun deckBlock(p: Int): BlockState = if (p % 2 == 0) bs(st.deck) else bs(st.slab)
        fun noteTree(p: BlockPos) { if (b.level.getBlockState(p).`is`(BlockTags.LOGS)) b.treeAt = p }
        /** Takes away what's at [p] for the bridge, and whatever stands on it (a post's lamp, a rod: nothing left hanging). */
        fun clearStack(p: BlockPos) {
            b.wipe(p)
            var q = p.above()
            repeat(12) {
                val above = b.level.getBlockState(q)
                if (above.isAir || b.plan.containsKey(q.asLong()) || isPiece(s, q) || !above.fluidState.isEmpty || !clearable(above, true)) return
                b.wipe(q)
                q = q.above()
            }
        }
        /** Sets a block: into open air or water, over a lamp or sign in the way, or into the ground (the path it meets). */
        fun set(p: BlockPos, state: BlockState, optional: Boolean = false): Boolean {
            if (b.plan.containsKey(p.asLong())) { b.plan[p.asLong()] = state; return true }
            val cur = b.level.getBlockState(p)
            return when {
                Build.isWater(cur) -> b.inWater(p, state)
                Build.isFree(cur) -> b.put(p, state, optional)
                clearable(cur, p.y > b.ctx.target(p.x, p.z)) && !isPiece(s, p) && b.column(p.x, p.z) -> { clearStack(p); b.put(p, state, optional) }
                BiomeDresser.isNatural(cur) && cur.fluidState.isEmpty && p.y <= b.ctx.target(p.x, p.z) -> b.ground(p, state)
                optional -> false
                else -> { noteTree(p); b.no("in the way: ${BuiltInRegistries.BLOCK.getKey(cur.block).path}") }
            }
        }
        /** Room to walk: air (or what may be taken down) over the deck. */
        fun room(p: BlockPos): Boolean {
            if (b.plan.containsKey(p.asLong())) return false
            val cur = b.level.getBlockState(p)
            if (Build.isFree(cur)) return true
            if (clearable(cur, p.y > b.ctx.target(p.x, p.z)) && !isPiece(s, p) && b.column(p.x, p.z)) { clearStack(p); return true }
            noteTree(p)
            return false
        }
        val pierEvery = 4
        fun pier(a: Int) = a in (a0 + 1)..(a1 - 1) && (a - a0) % pierEvery == pierEvery / 2
        for (a in aStart..aEnd) {
            val p = plane[a]!!
            val y = deckY(p)
            for (w in -2..2) {
                val x = cx(a, w)
                val z = cz(a, w)
                val g = t(a, w)
                if (!set(BlockPos(x, y, z), deckBlock(p))) return false
                if (g >= W) {
                    // on the bank: built up under the deck
                    for (yy in g + 1 until y) if (!set(BlockPos(x, yy, z), bs(st.base))) return false
                } else if ((w == -2 || w == 2) && pier(a)) {
                    // a pier from the river's bed (left out where something grows there)
                    val ys = (g + 1 until y).toList()
                    if (ys.all { yy -> val cur = b.level.getBlockState(BlockPos(x, yy, z)); Build.isWater(cur) || Build.isFree(cur) })
                        for (yy in ys) set(BlockPos(x, yy, z), if (st.pier.defaultBlockState().hasProperty(BlockStateProperties.AXIS)) axis(st.pier, Direction.Axis.Y) else bs(st.pier), true)
                }
                if (w in -1..1) for (h in 1..2) if (!room(BlockPos(x, y + h, z))) return b.no("no room on the deck")
            }
        }
        // corbels under the deck's edges beside each pier: the arches between them
        for (a in a0..a1) {
            val y = deckY(plane[a]!!)
            if (y - 1 <= W + 1) continue
            for (w in listOf(-2, 2)) {
                val toward = when { pier(a + 1) -> d; pier(a - 1) -> d.opposite; else -> null } ?: continue
                if (pier(a)) continue
                val q = BlockPos(cx(a, w), y - 1, cz(a, w))
                if (b.level.getBlockState(q).isAir && !b.plan.containsKey(q.asLong()))
                    set(q, bs(st.stairs).setValue(StairBlock.FACING, toward).setValue(StairBlock.HALF, Half.TOP), true)
            }
        }
        // rails, with lamp posts where it leaves each bank (and over the middle of a long one)
        val posts = setOf(a0 - 1, a1 + 1) + (if (span >= 10) ((a0 + 5)..(a1 - 5) step 10).toSet().ifEmpty { setOf((a0 + a1) / 2) } else emptySet())
        for (a in aStart..aEnd) {
            val y = deckY(plane[a]!!)
            for (w in listOf(-2, 2)) {
                val q = BlockPos(cx(a, w), y + 1, cz(a, w))
                if (a in posts) {
                    if (!set(q, if (st.post.defaultBlockState().hasProperty(BlockStateProperties.AXIS)) axis(st.post, Direction.Axis.Y) else bs(st.post))) return false
                    bridgeLamp(q, st.soul, b.zone, ::set)
                } else if (!set(q, bs(st.rail))) return false
            }
        }
        // where the path doesn't run straight on from an end (it crosses at a slant): a short stretch of path from
        // the end to it, so the two meet
        for ((end, dir) in listOf(aStart to -1, aEnd to 1)) connect(b, cx(end, 0), cz(end, 0), d, dir, deckY(plane[end]!!))
        return b.ok
    }

    /**
     * A bridge that follows its route over the river, bending as the path bends, so the path runs straight on onto
     * it at both ends whichever way it meets the river: the deck is every column within a few blocks of the route's
     * middle line, a walk three wide with rails along its edges, as high over the water as [bridge]'s, with ramps of
     * half blocks down to the path on both banks, piers in the river and lamp posts at both ends.
     */
    private fun bentBridge(b: Build, c: Rivers.Crossing): Boolean {
        val s = b.s
        val st = bridgeStyle(b.zone, BiomeDresser.variantOf(s, b.zone))
        val route = c.route
        val am = c.along
        // every column near the route's middle line here, by its step along the route from the crossing
        val rows = HashMap<Int, ArrayList<IntArray>>() // step -> (x, z, off*100)
        val offOf = HashMap<Long, Double>()
        run {
            var x0 = Int.MAX_VALUE; var x1 = Int.MIN_VALUE; var z0 = Int.MAX_VALUE; var z1 = Int.MIN_VALUE
            for (k in -44..44) {
                val p = BiomeDresser.routeCentre(s, route, am + k) ?: return b.no("no route")
                x0 = minOf(x0, kotlin.math.floor(p[0]).toInt()); x1 = maxOf(x1, kotlin.math.floor(p[0]).toInt())
                z0 = minOf(z0, kotlin.math.floor(p[1]).toInt()); z1 = maxOf(z1, kotlin.math.floor(p[1]).toInt())
            }
            for (x in x0 - 5..x1 + 5) for (z in z0 - 5..z1 + 5) {
                val rc = BiomeDresser.routeCoords(s, route, x, z) ?: continue
                val k = Math.round(rc[0] - am).toInt()
                if (k < -44 || k > 44) continue
                offOf[pack(x, z)] = rc[1]
                if (kotlin.math.abs(rc[1]) > 2.5) continue
                rows.getOrPut(k) { ArrayList() } += intArrayOf(x, z)
            }
        }
        fun row(k: Int): List<IntArray> = rows[k].orEmpty()
        fun t(x: Int, z: Int) = b.ctx.target(x, z)
        fun wet(k: Int) = row(k).any { t(it[0], it[1]) < W }
        fun highest(k: Int) = row(k).maxOfOrNull { t(it[0], it[1]) } ?: W
        /** The column of a row nearest the route's middle. */
        fun middle(k: Int): IntArray? = row(k).minByOrNull { kotlin.math.abs(offOf[pack(it[0], it[1])] ?: 9.0) }
        // the water along it
        var a0 = (-3..3).firstOrNull { wet(it) } ?: return b.no("no water")
        var a1 = a0
        while (a0 > -34 && wet(a0 - 1)) a0--
        while (a1 < 34 && wet(a1 + 1)) a1++
        // (a strip of bank too short to come down onto with water past it: carried on over that too)
        fun more(from: Int, dir: Int): Int? { for (k in 1..7) if (wet(from + dir * k)) return from + dir * k; return null }
        while (a1 < 34) { val n = more(a1, 1) ?: break; a1 = n; while (a1 < 34 && wet(a1 + 1)) a1++ }
        while (a0 > -34) { val n = more(a0, -1) ?: break; a0 = n; while (a0 > -34 && wet(a0 - 1)) a0-- }
        if (a1 - a0 + 1 > 32) return b.no("too long")
        val span = a1 - a0 + 1
        // how high it walks (half blocks): as [bridge]
        var top = 2 * W + (if (span >= 5) 8 else 6)
        for (a in a0..a1) top = maxOf(top, 2 * highest(a) + 2)
        val m0 = middle(a0 - 1) ?: return b.no("no bank")
        val m1 = middle(a1 + 1) ?: return b.no("no bank")
        top = maxOf(top, 2 * t(m0[0], m0[1]) + 2, 2 * t(m1[0], m1[1]) + 2)
        if (top > 2 * W + 24) return b.no("banks too high")
        val plane = HashMap<Int, Int>()
        for (a in a0..a1) plane[a] = top
        fun ramp(dir: Int): Int? {
            var p = top
            var a = if (dir < 0) a0 - 1 else a1 + 1
            var n = 0
            while (true) {
                if (row(a).isEmpty()) return null
                val floor = 2 * highest(a) + 2
                p = maxOf(p - 1, floor)
                plane[a] = p
                if (p <= floor) return a
                if (++n > 20) return null
                a += dir
            }
        }
        val aStart = ramp(-1) ?: return b.no("no bank for the ramp")
        val aEnd = ramp(1) ?: return b.no("no bank for the ramp")
        for (a in listOf(aStart, aEnd)) if (row(a).any { kotlin.math.abs(offOf[pack(it[0], it[1])] ?: 9.0) < 1.5 && t(it[0], it[1]) < W }) return b.no("lands in the water")
        fun deckY(p: Int) = if (p % 2 == 0) p / 2 - 1 else (p - 1) / 2
        fun deckBlock(p: Int): BlockState = if (p % 2 == 0) bs(st.deck) else bs(st.slab)
        fun noteTree(p: BlockPos) { if (b.level.getBlockState(p).`is`(BlockTags.LOGS)) b.treeAt = p }
        fun clearStack(p: BlockPos) {
            b.wipe(p)
            var q = p.above()
            repeat(12) {
                val above = b.level.getBlockState(q)
                if (above.isAir || b.plan.containsKey(q.asLong()) || isPiece(s, q) || !above.fluidState.isEmpty || !clearable(above, true)) return
                b.wipe(q)
                q = q.above()
            }
        }
        fun set(p: BlockPos, state: BlockState, optional: Boolean = false): Boolean {
            if (b.plan.containsKey(p.asLong())) { b.plan[p.asLong()] = state; return true }
            val cur = b.level.getBlockState(p)
            return when {
                Build.isWater(cur) -> b.inWater(p, state)
                Build.isFree(cur) -> b.put(p, state, optional)
                clearable(cur, p.y > b.ctx.target(p.x, p.z)) && !isPiece(s, p) && b.column(p.x, p.z) -> { clearStack(p); b.put(p, state, optional) }
                BiomeDresser.isNatural(cur) && cur.fluidState.isEmpty && p.y <= b.ctx.target(p.x, p.z) -> b.ground(p, state)
                optional -> false
                else -> { noteTree(p); b.no("in the way: ${BuiltInRegistries.BLOCK.getKey(cur.block).path}") }
            }
        }
        fun room(p: BlockPos): Boolean {
            if (b.plan.containsKey(p.asLong())) return false
            val cur = b.level.getBlockState(p)
            if (Build.isFree(cur)) return true
            if (clearable(cur, p.y > b.ctx.target(p.x, p.z)) && !isPiece(s, p) && b.column(p.x, p.z)) { clearStack(p); return true }
            noteTree(p)
            return false
        }
        // the deck's columns, and which of them are its edges (a column with a neighbour, corners too, off the
        // deck to the side: so the rails along a slanting stretch still join up)
        val deck = HashMap<Long, Int>() // column -> step
        for (a in aStart..aEnd) for (q in row(a)) deck[pack(q[0], q[1])] = a
        // (a column beside it off the deck to the side, not past its ends, where the path goes on)
        fun outside(x: Int, z: Int): Boolean {
            val n = pack(x, z)
            if (n in deck) return false
            val o = offOf[n] ?: return true
            return kotlin.math.abs(o) > 2.5
        }
        // the rails: one row of columns along each side (those with the side right next to them), and where that
        // row steps sideways along a slanting stretch, the one column inside the corner, so the rail joins up
        // without doubling into a thick wall
        val railSet = HashSet<Long>()
        for (col in deck.keys) {
            val x = (col shr 32).toInt()
            val z = col.toInt()
            if (outside(x + 1, z) || outside(x - 1, z) || outside(x, z + 1) || outside(x, z - 1)) railSet += col
        }
        for (col in railSet.toList()) {
            val x = (col shr 32).toInt()
            val z = col.toInt()
            for (dx in intArrayOf(-1, 1)) for (dz in intArrayOf(-1, 1)) {
                val d = pack(x + dx, z + dz)
                if (d !in railSet) continue
                val a = pack(x + dx, z)
                val b2 = pack(x, z + dz)
                if (a in railSet || b2 in railSet) continue
                // (the corner column on the deck, the one nearer the side)
                val pick = listOf(a, b2).filter { it in deck }.maxByOrNull { kotlin.math.abs(offOf[it] ?: 0.0) } ?: continue
                railSet += pick
            }
        }
        fun edge(x: Int, z: Int): Boolean = pack(x, z) in railSet
        val pierEvery = 4
        fun pier(a: Int) = a in (a0 + 1)..(a1 - 1) && (a - a0) % pierEvery == pierEvery / 2
        val rails = ArrayList<IntArray>() // x, z, step, side
        for ((col, a) in deck) {
            val x = (col shr 32).toInt()
            val z = col.toInt()
            val p = plane[a]!!
            val y = deckY(p)
            val g = t(x, z)
            if (!set(BlockPos(x, y, z), deckBlock(p))) return false
            val isEdge = edge(x, z)
            if (g >= W) {
                // (the land under it not up to its height yet, as where a habitat beside just woke: brought up to it,
                // not left as a hole of old river water under the deck)
                var real = y - 1
                while (real > g - 12) {
                    val cur = b.level.getBlockState(BlockPos(x, real, z))
                    if (!cur.isAir && cur.fluidState.isEmpty && !b.plan.containsKey(BlockPos(x, real, z).asLong())) break
                    real--
                }
                if (real < g && real > g - 12 && b.column(x, z)) {
                    val fill = b.level.getBlockState(BlockPos(x, real, z)).takeIf { BiomeDresser.isNatural(it) && it.isSolid } ?: bs(Blocks.DIRT)
                    for (yy in real + 1..g) b.level.setBlock(BlockPos(x, yy, z), fill, 3)
                }
                for (yy in g + 1 until y) if (!set(BlockPos(x, yy, z), bs(st.base))) return false
            } else if (isEdge && pier(a)) {
                val ys = (g + 1 until y).toList()
                if (ys.all { yy -> val cur = b.level.getBlockState(BlockPos(x, yy, z)); Build.isWater(cur) || Build.isFree(cur) })
                    for (yy in ys) set(BlockPos(x, yy, z), if (st.pier.defaultBlockState().hasProperty(BlockStateProperties.AXIS)) axis(st.pier, Direction.Axis.Y) else bs(st.pier), true)
            }
            if (isEdge) rails += intArrayOf(x, z, a, if ((offOf[col] ?: 0.0) >= 0) 1 else -1)
            else for (h in 1..2) if (!room(BlockPos(x, y + h, z))) return b.no("no room on the deck")
        }
        // rails, with a lamp post on each side where it leaves each bank (and over the middle of a long one)
        val postAt = listOf(a0 - 1, a1 + 1) + (if (span >= 10) ((a0 + 5)..(a1 - 5) step 10).toList().ifEmpty { listOf((a0 + a1) / 2) } else emptyList())
        val posts = HashSet<Long>()
        for (pa in postAt) for (side in listOf(-1, 1)) {
            rails.filter { it[3] == side }.minByOrNull { kotlin.math.abs(it[2] - pa) * 10 + kotlin.math.abs(kotlin.math.abs(offOf[pack(it[0], it[1])] ?: 0.0) - 2.0).let { d -> (d * 3).toInt() } }
                ?.let { posts += pack(it[0], it[1]) }
        }
        for (r in rails) {
            val y = deckY(plane[r[2]]!!)
            val q = BlockPos(r[0], y + 1, r[1])
            if (pack(r[0], r[1]) in posts) {
                if (!set(q, if (st.post.defaultBlockState().hasProperty(BlockStateProperties.AXIS)) axis(st.post, Direction.Axis.Y) else bs(st.post))) return false
                bridgeLamp(q, st.soul, b.zone, ::set)
            } else if (!set(q, bs(st.rail))) return false
        }
        return b.ok
    }

    /** A bit of path from a bridge's end at (x, z) on to the route's middle line, if that isn't straight ahead. */
    private fun connect(b: Build, x: Int, z: Int, d: Direction, dir: Int, endY: Int) {
        val ctx = b.ctx
        val fx = d.stepX * dir
        val fz = d.stepZ * dir
        // the route's middle nearest ahead (within a few blocks)
        var best: Pair<Int, Int>? = null
        var bestD = Double.MAX_VALUE
        for (k in 1..9) for (w in -9..9) {
            val px = x + fx * k + (if (fx == 0) w else 0)
            val pz = z + fz * k + (if (fz == 0) w else 0)
            if (ctx.route(px, pz) > 0.9) continue
            val dd = (k * k + w * w).toDouble()
            if (dd < bestD) { bestD = dd; best = px to pz }
        }
        val (tx, tz) = best ?: return
        if (kotlin.math.abs((tx - x) * (1 - kotlin.math.abs(fx)) + (tz - z) * (1 - kotlin.math.abs(fz))) <= 1) return // straight on already
        // what the path's made of there
        val ty = ctx.target(tx, tz)
        val pathState = b.level.getBlockState(BlockPos(tx, ty, tz)).takeIf { BiomeDresser.isNatural(it) && !it.`is`(Blocks.GRASS_BLOCK) && !it.`is`(Blocks.DIRT) } ?: bs(Blocks.DIRT_PATH)
        val steps = maxOf(kotlin.math.abs(tx - x), kotlin.math.abs(tz - z))
        var lastY = endY
        for (i in 1..steps) {
            val px = x + Math.round((tx - x) * i.toDouble() / steps).toInt()
            val pz = z + Math.round((tz - z) * i.toDouble() / steps).toInt()
            for ((ox, oz) in listOf(0 to 0, (1 - kotlin.math.abs(fx)) to (1 - kotlin.math.abs(fz)))) {
                val qx = px + ox
                val qz = pz + oz
                val g = ctx.target(qx, qz)
                if (kotlin.math.abs(g - lastY) > 1 || g < W || !b.column(qx, qz) || ctx.route(qx, qz) > 6.0) return
                val top = BlockPos(qx, g, qz)
                val cur = b.level.getBlockState(top)
                if (b.plan.containsKey(top.asLong()) || b.plan.containsKey(top.above().asLong()) || !BiomeDresser.isNatural(cur) || !cur.fluidState.isEmpty || cur == pathState) continue
                if (!b.ground(top, pathState)) return
                val above = top.above()
                if (!b.level.getBlockState(above).isAir && Build.isFree(b.level.getBlockState(above))) b.put(above, bs(Blocks.AIR), optional = true)
            }
            lastY = ctx.target(px, pz)
        }
    }

    // ================================================================== building

    /** What a pass knows about the valley (worked out once per pass). */
    internal class Ctx(val level: ServerLevel, val s: Sanctuary) {
        val decorCols: HashSet<Long> = s.decor.keys.mapTo(HashSet()) { BlockPos.of(it).let { p -> pack(p.x, p.z) } }
        val propCols: HashSet<Long> = s.props.keys.mapTo(HashSet()) { BlockPos.of(it).let { p -> pack(p.x, p.z) } }
        val berryCols: HashSet<Long> = s.berrySpots.mapTo(HashSet()) { BlockPos.of(it).let { p -> pack(p.x, p.z) } }
        val pieceCols: HashSet<Long> get() = cover(s).cols
        private val routes = HashMap<Long, Double>()
        private val targets = HashMap<Long, Int>()
        fun route(x: Int, z: Int): Double = routes.getOrPut(pack(x, z)) { BiomeDresser.routeDistance(s, x, z) }
        fun target(x: Int, z: Int): Int = targets.getOrPut(pack(x, z)) { BiomeDresser.targetHeight(s, x, z, ZoneLayout.HABITATS) }
        /** Far enough from the route lamps and landmark lanterns that snow and ice never melt. */
        fun cold(x: Int, z: Int): Boolean = route(x, z) >= 7.0 && s.landmarks.values.none {
            it != Landmarks.NONE && BlockPos.of(it).let { p -> (p.x - x) * (p.x - x) + (p.z - z) * (p.z - z) < 14 * 14 }
        }
    }

    /**
     * A piece being planned: nothing changes in the world until [commit], so a plan that doesn't fit is just dropped.
     */
    internal class Build(val ctx: Ctx, val zone: String, val attach: Boolean = false, val allowLandmark: Boolean = false, val bridge: Boolean = false) {
        val level get() = ctx.level
        val s get() = ctx.s
        val plan = LinkedHashMap<Long, BlockState>()
        private val clears = LinkedHashSet<Long>()
        /** Blocks taken away first (a route's lamp or sign where a bridge goes). */
        private val wipes = LinkedHashSet<Long>()
        val spots = LinkedHashMap<Long, String>()
        val flow = LinkedHashSet<Long>()
        val after = ArrayList<(ServerLevel) -> Unit>()
        var ok = true
        var why = ""
        var cave = false
        /** A tree's log found where a bridge goes (the tree can be taken down). */
        var treeAt: BlockPos? = null
        /** How far from the routes its blocks keep. */
        var minRoute = 2.5
        private val cols = HashMap<Long, Boolean>()

        fun no(): Boolean { ok = false; return false }
        fun no(reason: String): Boolean { if (why.isEmpty()) why = reason; ok = false; return false }

        fun look(): Int = BiomeDresser.lookOf(s, zone)

        /** Can this piece have blocks in column (x, z)? */
        fun column(x: Int, z: Int): Boolean {
            val base = cols.getOrPut(pack(x, z)) { baseColumn(x, z) }
            return base && (bridge || ctx.route(x, z) >= minRoute)
        }

        private fun baseColumn(x: Int, z: Int): Boolean {
            if (!level.hasChunk(x shr 4, z shr 4)) return false
            val idx = ColumnOrder.indexOf(x - s.center.x, z - s.center.z)
            if (idx < 0 || !s.dressed.get(idx)) return false
            // a bridge goes on its route, in any habitat or meadow (but never on a landmark or a den)
            if (bridge) return !Landmarks.near(s, x, z) && !Dens.covers(s, x, z)
            if (s.meadow.get(idx)) return false
            // never in a cave's mouth or on the level ground in front of it (the way in stays clear)
            if (Caves.at(s, x, z)?.mouth == true || Caves.apron(s, x, z, only = null) > 0.2) return false
            val hit = ZoneLayout.locate(s, x, z) ?: return false
            if (hit.zone != zone || hit.edgeDistance < 3) return false
            if (!allowLandmark && Landmarks.near(s, x, z)) return false
            if (Dens.covers(s, x, z)) return false
            val k = pack(x, z)
            if (k in ctx.decorCols || k in ctx.propCols || k in ctx.berryCols) return false
            // other pieces: a column's gap between them (a feature's lights go on the feature itself)
            if (!attach) for (dx in -1..1) for (dz in -1..1) if (pack(x + dx, z + dz) in ctx.pieceCols) return false
            return true
        }

        fun state(p: BlockPos): BlockState = plan[p.asLong()] ?: if (p.asLong() in wipes) Blocks.AIR.defaultBlockState() else level.getBlockState(p)

        /** Takes [p]'s block away first (it's then free for the piece). */
        fun wipe(p: BlockPos) { wipes += p.asLong() }

        /** Could a block go at [p] (the spot is open, or only has a plant or snow in it)? */
        fun canPut(p: BlockPos): Boolean = column(p.x, p.z) && !plan.containsKey(p.asLong()) && isFree(level.getBlockState(p))

        /** A block standing in the open. [optional]: if it doesn't fit, the rest of the piece still goes. */
        fun put(p: BlockPos, st: BlockState, optional: Boolean = false): Boolean {
            if (!ok) return false
            val k = p.asLong()
            if (plan.containsKey(k)) { plan[k] = st; return true }
            if (!column(p.x, p.z)) return if (optional) false else no("column")
            val cur = level.getBlockState(p)
            if (!isFree(cur) && k !in wipes) return if (optional) false else no("in the way: ${BuiltInRegistries.BLOCK.getKey(cur.block).path}")
            if (cur.block is DoublePlantBlock) {
                val other = if (cur.getValue(BlockStateProperties.DOUBLE_BLOCK_HALF) == DoubleBlockHalf.LOWER) p.above() else p.below()
                if (!plan.containsKey(other.asLong())) clears += other.asLong()
            }
            plan[k] = st
            return true
        }

        /** A block put into the lake's water (a stone, a post). */
        fun inWater(p: BlockPos, st: BlockState): Boolean {
            if (!ok) return false
            if (!column(p.x, p.z)) return no()
            val cur = level.getBlockState(p)
            if (!isWater(cur)) return no("not water")
            plan[p.asLong()] = st
            return true
        }

        /** A block put into the ground itself (air to dig it out). */
        fun ground(p: BlockPos, st: BlockState): Boolean {
            if (!ok) return false
            if (!column(p.x, p.z)) return no()
            val cur = level.getBlockState(p)
            if (!BiomeDresser.isNatural(cur) || !cur.fluidState.isEmpty) return no("not ground")
            plan[p.asLong()] = st
            return true
        }

        /** The top of the finished, dry ground at (x, z), or null (not finished, under water, a tree or a rock there…). */
        fun dry(x: Int, z: Int): Int? {
            if (!column(x, z)) return null
            val top = level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, x, z) - 1
            val st = level.getBlockState(BlockPos(x, top, z))
            if (!BiomeDresser.isNatural(st) || !st.fluidState.isEmpty) return null
            if (top != ctx.target(x, z) || top < W + 1) return null
            return top
        }

        /** The top of the ground at the water's edge (level with the water, or a block or two over it). */
        fun shore(x: Int, z: Int): Int? {
            if (!column(x, z)) return null
            val top = level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, x, z) - 1
            val st = level.getBlockState(BlockPos(x, top, z))
            if (!BiomeDresser.isNatural(st) || !st.fluidState.isEmpty) return null
            if (top != ctx.target(x, z) || top < W || top > W + 2) return null
            return top
        }

        /** The lake's floor at (x, z) with clear water over it up to the surface, or null. */
        fun floor(x: Int, z: Int): Int? {
            if (!column(x, z)) return null
            val t = ctx.target(x, z)
            if (t >= W) return null
            if (!BiomeDresser.isNatural(level.getBlockState(BlockPos(x, t, z))) || !level.getBlockState(BlockPos(x, t, z)).fluidState.isEmpty) return null
            for (y in t + 1..W) { val st = level.getBlockState(BlockPos(x, y, z)); if (!st.`is`(Blocks.WATER) || !st.fluidState.isSource) return null }
            if (!level.getBlockState(BlockPos(x, W + 1, z)).isAir) return null
            return t
        }

        fun spot(p: BlockPos, kind: String) { spots[p.asLong()] = kind }

        /** Fences, bars and walls joined to their neighbours in the plan (they're set without block updates). */
        private fun connect() {
            for ((k, st) in plan.entries.toList()) {
                if (st.block is WallBlock) {
                    val p = BlockPos.of(k)
                    var out = st
                    val joined = HashSet<Direction>()
                    for ((d, prop) in listOf(Direction.NORTH to BlockStateProperties.NORTH_WALL, Direction.EAST to BlockStateProperties.EAST_WALL,
                        Direction.SOUTH to BlockStateProperties.SOUTH_WALL, Direction.WEST to BlockStateProperties.WEST_WALL)) {
                        val n = plan[p.relative(d).asLong()] ?: continue
                        if (n.block is WallBlock || n.isFaceSturdy(level, p.relative(d), d.opposite)) { out = out.setValue(prop, WallSide.LOW); joined += d }
                    }
                    // a post where it doesn't run straight on
                    val straight = joined.size == 2 && (Direction.NORTH in joined && Direction.SOUTH in joined || Direction.EAST in joined && Direction.WEST in joined)
                    plan[k] = out.setValue(BlockStateProperties.UP, !straight)
                    continue
                }
                val fence = st.block is FenceBlock
                if (!fence && st.block !is IronBarsBlock) continue
                val p = BlockPos.of(k)
                var out = st
                for ((d, prop) in listOf(Direction.NORTH to BlockStateProperties.NORTH, Direction.EAST to BlockStateProperties.EAST,
                    Direction.SOUTH to BlockStateProperties.SOUTH, Direction.WEST to BlockStateProperties.WEST)) {
                    val n = plan[p.relative(d).asLong()] ?: continue
                    val joins = (if (fence) n.block is FenceBlock else n.block is IronBarsBlock) || (bridge && n.isFaceSturdy(level, p.relative(d), d.opposite))
                    if (joins && out.hasProperty(prop)) out = out.setValue(prop, true)
                }
                plan[k] = out
            }
        }

        fun commit(info: IntArray, parent: String?): Piece? {
            if (!ok || plan.isEmpty()) return null
            connect()
            for (c in clears) {
                val p = BlockPos.of(c)
                if (level.getBlockState(p).block is DoublePlantBlock) level.setBlock(p, Blocks.AIR.defaultBlockState(), FLAGS)
            }
            for (c in wipes) { val q = BlockPos.of(c); Trace.note(q.x, q.z, "$zone piece wiped y${q.y}"); level.setBlock(q, Blocks.AIR.defaultBlockState(), FLAGS) }
            // solid blocks first, from the bottom up; water and lava next, once what holds them is there; and last the
            // plants that need that water (lily pads on it, reeds beside it), which would pop off before it's there
            val order = plan.entries.sortedWith(compareBy<Map.Entry<Long, BlockState>>({ when (it.value.block) { is LiquidBlock -> 1; is WaterlilyBlock, is SugarCaneBlock -> 2; else -> 0 } }, { BlockPos.of(it.key).y }))
            val pos = ArrayList<Long>(order.size)
            val placed = ArrayList<String>(order.size)
            val orig = ArrayList<String>(order.size)
            for ((k, st) in order) {
                val p = BlockPos.of(k)
                val cur = level.getBlockState(p)
                orig += when {
                    isFree(cur) -> AIR_ID
                    isWater(cur) -> WATER_ID
                    else -> id(cur)
                }
                if (st.isAir && orig.last() != AIR_ID) Trace.note(p.x, p.z, "${zone} piece dug y${p.y} (${orig.last().substringAfter(':')})")
                level.setBlock(p, st, FLAGS)
                pos += k
                placed += if (st.isAir) AIR_ID else id(st)
            }
            for (a in after) runCatching { a(level) }
            // stairs take their corner shapes, fences, walls, panes and bars join up with what's beside them
            runCatching {
                val around = LinkedHashSet<BlockPos>()
                for (k in pos) { val q = BlockPos.of(k); around += q; for (d in HORIZONTAL) around += q.relative(d) }
                Shapes.settle(level, around)
            }
            // a tree's crown cut through for it: what's left of it with no trunk goes (and the vines hanging off it)
            run {
                val cut = ArrayList<BlockPos>()
                for (c in wipes) cut += BlockPos.of(c)
                for (i in pos.indices) if (orig[i].endsWith("leaves") || orig[i].endsWith("_log") || orig[i].endsWith("_wood")) cut += BlockPos.of(pos[i])
                if (cut.isNotEmpty()) BiomeDresser.clearOrphans(level, cut) { p -> plan.containsKey(p.asLong()) || isPiece(ctx.s, p) }
            }
            val rests = LinkedHashSet<Long>()
            for (k in plan.keys) {
                if (plan[k]!!.isAir) continue
                val below = BlockPos.of(k).below()
                if (plan.containsKey(below.asLong())) continue
                val st = level.getBlockState(below)
                if (!st.isAir && st.fluidState.isEmpty && !isFree(st)) rests += below.asLong()
            }
            return Piece(zone, look(), pos.toLongArray(), placed, orig, rests.toLongArray(), spots.keys.toLongArray(), spots.values.toList(),
                flow.toLongArray(), info, parent)
        }

        companion object {
            /** Still water (or a water plant growing in it, which goes with it). */
            fun isWater(st: BlockState): Boolean = st.fluidState.isSource && st.fluidState.`is`(FluidTags.WATER) &&
                (st.`is`(Blocks.WATER) || st.`is`(Blocks.SEAGRASS))

            /** Open air, or something a piece may take the place of (a plant, a flower, snow). */
            fun isFree(st: BlockState): Boolean {
                if (st.isAir) return true
                if (!st.fluidState.isEmpty) return false
                if (BiomeDresser.isCobblemonDecor(st) || st.`is`(Blocks.SWEET_BERRY_BUSH)) return false
                return st.canBeReplaced() || st.block is SnowLayerBlock || st.block is BushBlock || st.`is`(BlockTags.FLOWERS) ||
                    st.`is`(Blocks.MOSS_CARPET) || st.`is`(Blocks.PINK_PETALS)
            }
        }
    }

    // ------------------------------------------------------------------ block helpers

    internal fun bs(block: Block): BlockState = block.defaultBlockState()
    internal fun axis(block: Block, a: Direction.Axis): BlockState = bs(block).setValue(BlockStateProperties.AXIS, a)
    internal fun leaves(block: Block): BlockState = bs(block).setValue(BlockStateProperties.PERSISTENT, true)
    internal fun facing(block: Block, d: Direction): BlockState = bs(block).setValue(BlockStateProperties.HORIZONTAL_FACING, d)
    /**
     * The lamp on a bridge's post at [q]: a length of the valley's lamp post with a Poké Ball lamp on it (a soul
     * lantern on the ghostly ones), or the lamp on the post itself where there's no room for both.
     */
    private fun bridgeLamp(q: BlockPos, soul: Boolean, zone: String, set: (BlockPos, BlockState, Boolean) -> Boolean) {
        val style = com.rickygamer28.sanctuary.block.PathStyle.of(zone)
        val top = if (soul) lantern(true) else valleyLamp(style)
        val post = runCatching { DC.lampPost(true, style) }.getOrNull()
        if (post != null && set(q.above(), post, true)) { if (!set(q.above(2), top, true)) set(q.above(), top, true) }
        else set(q.above(), top, true)
    }

    /** The valley's lamp post, one high (a spruce fence without it), and the Poké Ball lamp for it (a lantern without it). */
    private fun valleyPost(zone: String? = null): BlockState = runCatching { DC.lampPost(true, com.rickygamer28.sanctuary.block.PathStyle.of(zone)) }.getOrElse { bs(Blocks.SPRUCE_FENCE) }
    private fun valleyLamp(style: com.rickygamer28.sanctuary.block.PathStyle = com.rickygamer28.sanctuary.block.PathStyle.TOWN): BlockState =
        runCatching { DC.lampFor(style) }.getOrElse { bs(Blocks.LANTERN) }
    internal fun lantern(soul: Boolean = false, hanging: Boolean = false): BlockState =
        bs(if (soul) Blocks.SOUL_LANTERN else Blocks.LANTERN).setValue(BlockStateProperties.HANGING, hanging)
    internal fun candle(block: Block, n: Int): BlockState = bs(block).setValue(BlockStateProperties.CANDLES, n.coerceIn(1, 4)).setValue(BlockStateProperties.LIT, true)
    private fun <T> Random.pick(vararg l: T): T = l[nextInt(l.size)]

    private val HORIZONTAL = Direction.Plane.HORIZONTAL.toList()

    /** Positions along a direction: [a] blocks ahead, [w] to the right. */
    internal class Frame(val x: Int, val z: Int, val d: Direction) {
        private val side = d.clockWise
        fun x(a: Int, w: Int) = x + d.stepX * a + side.stepX * w
        fun z(a: Int, w: Int) = z + d.stepZ * a + side.stepZ * w
    }

    /** A habitat's wood: planks, slab, fence, stairs, log. */
    internal class Wood(val planks: Block, val slab: Block, val fence: Block, val stairs: Block)

    private val OAK = Wood(Blocks.OAK_PLANKS, Blocks.OAK_SLAB, Blocks.OAK_FENCE, Blocks.OAK_STAIRS)
    private val SPRUCE = Wood(Blocks.SPRUCE_PLANKS, Blocks.SPRUCE_SLAB, Blocks.SPRUCE_FENCE, Blocks.SPRUCE_STAIRS)
    private val BIRCH = Wood(Blocks.BIRCH_PLANKS, Blocks.BIRCH_SLAB, Blocks.BIRCH_FENCE, Blocks.BIRCH_STAIRS)
    private val JUNGLE = Wood(Blocks.JUNGLE_PLANKS, Blocks.JUNGLE_SLAB, Blocks.JUNGLE_FENCE, Blocks.JUNGLE_STAIRS)
    private val DARK_OAK = Wood(Blocks.DARK_OAK_PLANKS, Blocks.DARK_OAK_SLAB, Blocks.DARK_OAK_FENCE, Blocks.DARK_OAK_STAIRS)
    private val MANGROVE = Wood(Blocks.MANGROVE_PLANKS, Blocks.MANGROVE_SLAB, Blocks.MANGROVE_FENCE, Blocks.MANGROVE_STAIRS)
    private val CHERRY = Wood(Blocks.CHERRY_PLANKS, Blocks.CHERRY_SLAB, Blocks.CHERRY_FENCE, Blocks.CHERRY_STAIRS)
    private val ACACIA = Wood(Blocks.ACACIA_PLANKS, Blocks.ACACIA_SLAB, Blocks.ACACIA_FENCE, Blocks.ACACIA_STAIRS)

    /** The wood that goes with each habitat's look (the fourth look last). */
    internal fun wood(b: Build): Wood {
        val l = b.look().coerceIn(0, 3)
        return when (b.zone) {
            "water" -> listOf(OAK, JUNGLE, SPRUCE, BIRCH)[l]
            "grass" -> listOf(JUNGLE, OAK, OAK, BIRCH)[l]
            "poison" -> listOf(OAK, DARK_OAK, SPRUCE, MANGROVE)[l]
            "fairy" -> listOf(CHERRY, OAK, BIRCH, OAK)[l]
            "ghost" -> listOf(DARK_OAK, SPRUCE, DARK_OAK, DARK_OAK)[l]
            "ground" -> listOf(OAK, ACACIA, JUNGLE, ACACIA)[l]
            else -> SPRUCE
        }
    }

    /** The lake's rocks, by its look (clear lake, lagoon, rocky coast, chalk coast). */
    internal fun lakeStone(b: Build, r: Random): BlockState = when (b.look().coerceIn(0, 3)) {
        0 -> bs(r.pick(Blocks.MOSSY_COBBLESTONE, Blocks.STONE, Blocks.COBBLESTONE))
        1 -> bs(r.pick(Blocks.SMOOTH_SANDSTONE, Blocks.SANDSTONE))
        2 -> bs(r.pick(Blocks.STONE, Blocks.ANDESITE, Blocks.COBBLESTONE))
        else -> bs(r.pick(Blocks.CALCITE, Blocks.DIORITE))
    }

    /** The mountain's rock, by its look (rugged, mossy, tuff, amethyst ridge). */
    internal fun mountainStone(b: Build, r: Random): BlockState = when (b.look().coerceIn(0, 3)) {
        0 -> bs(r.pick(Blocks.STONE, Blocks.ANDESITE, Blocks.COBBLESTONE))
        1 -> bs(r.pick(Blocks.MOSSY_COBBLESTONE, Blocks.STONE, Blocks.MOSSY_COBBLESTONE))
        2 -> bs(r.pick(Blocks.TUFF, Blocks.COBBLED_DEEPSLATE))
        else -> bs(r.pick(Blocks.CALCITE, Blocks.CALCITE, Blocks.DIORITE))
    }

    /** One of the valley's decoration blocks (or [plain] where they aren't there). */
    private fun decor(r: com.rickygamer28.sanctuary.Reg<out Block>, plain: BlockState): BlockState = runCatching { r.get().defaultBlockState() }.getOrElse { plain }
    private val DC get() = com.rickygamer28.sanctuary.registry.Decor

    private val RING12 = listOf(2 to 0, 2 to 1, 1 to 2, 0 to 2, -1 to 2, -2 to 1, -2 to 0, -2 to -1, -1 to -2, 0 to -2, 1 to -2, 2 to -1)

    // ================================================================== wave 1: details

    private fun reeds(b: Build, x: Int, z: Int, r: Random): Boolean {
        val level = b.level
        val cells = ArrayList<Pair<BlockPos, Int>>()
        for (dx in -2..2) for (dz in -2..2) {
            if (dx * dx + dz * dz > 5) continue
            val cx = x + dx
            val cz = z + dz
            val g = b.shore(cx, cz) ?: continue
            val ground = level.getBlockState(BlockPos(cx, g, cz))
            if (!ground.`is`(BlockTags.DIRT) && !ground.`is`(BlockTags.SAND)) continue
            if (HORIZONTAL.none { d -> level.getFluidState(BlockPos(cx + d.stepX, g, cz + d.stepZ)).`is`(FluidTags.WATER) }) continue
            val p = BlockPos(cx, g, cz)
            if ((1..3).all { b.canPut(p.above(it)) }) cells += p to g
        }
        if (cells.size < 2) return false
        // full-grown reeds (three high) don't grow any more
        for ((p, _) in cells.shuffled(r).take(2 + r.nextInt(2))) for (h in 1..3) b.put(p.above(h), bs(Blocks.SUGAR_CANE))
        var pads = 0
        for (dx in -3..3) for (dz in -3..3) {
            if (pads >= 2 || r.nextInt(4) != 0) continue
            b.floor(x + dx, z + dz) ?: continue
            if (b.put(BlockPos(x + dx, W + 1, z + dz), bs(Blocks.LILY_PAD), optional = true)) pads++
        }
        return b.ok
    }

    private fun steppingStones(b: Build, x: Int, z: Int, r: Random): Boolean {
        b.shore(x, z) ?: return false
        for (d in HORIZONTAL.shuffled(r)) {
            val stones = ArrayList<Pair<Int, Int>>()
            var k = 1
            while (k <= 9 && stones.size < 5) {
                val cx = x + d.stepX * k
                val cz = z + d.stepZ * k
                val f = b.floor(cx, cz) ?: break
                if (W - f > 2) break
                if (k % 2 == 1) stones += cx to cz
                k++
            }
            if (stones.size < 3) continue
            for ((cx, cz) in stones) {
                val f = b.floor(cx, cz) ?: return false
                for (y in f + 1..W) b.inWater(BlockPos(cx, y, cz), lakeStone(b, r))
            }
            return b.ok
        }
        return false
    }

    private fun mushroomRing(b: Build, x: Int, z: Int, r: Random): Boolean {
        val level = b.level
        val g0 = b.dry(x, z) ?: return false
        var n = 0
        for ((i, o) in RING12.withIndex()) {
            if (i % 2 == 1 && r.nextInt(3) != 0) continue
            val cx = x + o.first
            val cz = z + o.second
            val g = b.dry(cx, cz) ?: continue
            if (abs(g - g0) > 1) continue
            val top = BlockPos(cx, g, cz)
            if (!b.canPut(top.above())) continue
            val gst = level.getBlockState(top)
            // on podzol mushrooms grow in daylight too
            if (!gst.`is`(Blocks.PODZOL) && !gst.`is`(Blocks.MYCELIUM)) { if (!gst.`is`(BlockTags.DIRT)) continue; b.ground(top, bs(Blocks.PODZOL)) }
            b.put(top.above(), bs(if (r.nextInt(3) == 0) Blocks.RED_MUSHROOM else Blocks.BROWN_MUSHROOM))
            n++
        }
        return n >= 5 && b.ok
    }

    private fun ferns(b: Build, x: Int, z: Int, r: Random): Boolean {
        val level = b.level
        b.dry(x, z) ?: return false
        var n = 0
        for (dx in -2..2) for (dz in -2..2) {
            if (dx * dx + dz * dz > 5 || r.nextInt(5) < 2) continue
            val g = b.dry(x + dx, z + dz) ?: continue
            val top = BlockPos(x + dx, g, z + dz)
            if (!level.getBlockState(top).`is`(BlockTags.DIRT)) continue
            when (r.nextInt(4)) {
                0 -> if (b.canPut(top.above()) && b.canPut(top.above(2))) {
                    b.put(top.above(), bs(Blocks.LARGE_FERN).setValue(BlockStateProperties.DOUBLE_BLOCK_HALF, DoubleBlockHalf.LOWER))
                    b.put(top.above(2), bs(Blocks.LARGE_FERN).setValue(BlockStateProperties.DOUBLE_BLOCK_HALF, DoubleBlockHalf.UPPER)); n++
                }
                1 -> if (b.put(top.above(), bs(Blocks.MOSS_CARPET), optional = true)) n++
                else -> if (b.put(top.above(), bs(Blocks.FERN), optional = true)) n++
            }
        }
        return n >= 4 && b.ok
    }

    private fun snowDrift(b: Build, x: Int, z: Int, @Suppress("UNUSED_PARAMETER") r: Random): Boolean {
        val level = b.level
        b.dry(x, z) ?: return false
        if (!b.ctx.cold(x, z)) return false
        var n = 0
        for (dx in -2..2) for (dz in -2..2) {
            val d2 = dx * dx + dz * dz
            if (d2 > 6) continue
            val g = b.dry(x + dx, z + dz) ?: continue
            val top = BlockPos(x + dx, g, z + dz)
            val gst = level.getBlockState(top)
            if (!gst.isFaceSturdy(level, top, Direction.UP) || gst.`is`(Blocks.ICE) || gst.`is`(Blocks.PACKED_ICE) || gst.`is`(Blocks.BLUE_ICE)) continue
            val layers = when { d2 == 0 -> 6; d2 <= 2 -> 4; d2 <= 4 -> 3; else -> 2 }
            if (b.put(top.above(), bs(Blocks.SNOW).setValue(BlockStateProperties.LAYERS, layers), optional = true)) n++
        }
        return n >= 6 && b.ok
    }

    private fun icicles(b: Build, x: Int, z: Int, r: Random): Boolean {
        val g = b.dry(x, z) ?: return false
        val h = 2 + r.nextInt(2)
        val base = BlockPos(x, g, z)
        if (!(1..h).all { b.canPut(base.above(it)) }) return false
        for (y in 1 until h) b.put(base.above(y), bs(Blocks.PACKED_ICE))
        b.put(base.above(h), bs(Blocks.BLUE_ICE))
        var sides = 0
        for (d in HORIZONTAL.shuffled(r)) {
            if (sides >= 2) break
            val cg = b.dry(x + d.stepX, z + d.stepZ) ?: continue
            if (cg != g) continue
            val p = BlockPos(x + d.stepX, g + 1, z + d.stepZ)
            if (!b.canPut(p)) continue
            b.put(p, bs(Blocks.PACKED_ICE))
            if (r.nextBoolean() && b.canPut(p.above())) b.put(p.above(), bs(Blocks.PACKED_ICE))
            sides++
        }
        return sides >= 1 && b.ok
    }

    // ------------------------------------------------------------------ a legend's shrine

    /** Its stone, pedestal, corner posts and light, by habitat. */
    internal fun shrineLook(zone: String): List<BlockState> = when (zone) {
        "water" -> listOf(bs(Blocks.PRISMARINE_BRICKS), bs(Blocks.SEA_LANTERN), bs(Blocks.DARK_PRISMARINE), bs(Blocks.AIR))
        "grass" -> listOf(bs(Blocks.MOSSY_STONE_BRICKS), bs(Blocks.CHISELED_STONE_BRICKS), bs(Blocks.MOSSY_COBBLESTONE), bs(Blocks.LANTERN))
        "rock" -> listOf(bs(Blocks.POLISHED_ANDESITE), bs(Blocks.CHISELED_STONE_BRICKS), bs(Blocks.STONE_BRICKS), bs(Blocks.LANTERN))
        "ground" -> listOf(bs(Blocks.SMOOTH_SANDSTONE), bs(Blocks.CHISELED_SANDSTONE), bs(Blocks.CUT_SANDSTONE), bs(Blocks.LANTERN))
        "fire" -> listOf(bs(Blocks.POLISHED_BLACKSTONE_BRICKS), bs(Blocks.CHISELED_POLISHED_BLACKSTONE), bs(Blocks.POLISHED_BLACKSTONE), bs(Blocks.LANTERN))
        "ice" -> listOf(bs(Blocks.POLISHED_DIORITE), bs(Blocks.PACKED_ICE), bs(Blocks.POLISHED_DIORITE), bs(Blocks.SEA_LANTERN))
        "dragon" -> listOf(bs(Blocks.PURPUR_BLOCK), axis(Blocks.PURPUR_PILLAR, Direction.Axis.Y), bs(Blocks.END_STONE_BRICKS), bs(Blocks.END_ROD))
        "ghost" -> listOf(bs(Blocks.POLISHED_DEEPSLATE), bs(Blocks.CHISELED_DEEPSLATE), bs(Blocks.DEEPSLATE_BRICKS), bs(Blocks.SOUL_LANTERN))
        "poison" -> listOf(bs(Blocks.MUD_BRICKS), bs(Blocks.PACKED_MUD), bs(Blocks.MUD_BRICKS), bs(Blocks.SOUL_LANTERN))
        "fairy" -> listOf(bs(Blocks.QUARTZ_BRICKS), bs(Blocks.CHISELED_QUARTZ_BLOCK), bs(Blocks.SMOOTH_QUARTZ), bs(Blocks.END_ROD))
        "electric" -> listOf(bs(Blocks.WAXED_CUT_COPPER), bs(Blocks.WAXED_CHISELED_COPPER), bs(Blocks.POLISHED_GRANITE), bs(Blocks.END_ROD))
        else -> listOf(bs(Blocks.STONE_BRICKS), bs(Blocks.CHISELED_STONE_BRICKS), bs(Blocks.STONE_BRICKS), bs(Blocks.LANTERN))
    }

    /**
     * A small shrine for a legendary resident: a three-by-three floor of its habitat's stone, a pedestal with a light
     * on it in the middle, and a candle on a block of stone at each corner.
     */
    private fun shrine(b: Build, x: Int, z: Int, r: Random): Boolean {
        val g = b.dry(x, z) ?: return false
        // flat ground all round, and room over it
        for (dx in -2..2) for (dz in -2..2) {
            if (b.dry(x + dx, z + dz) != g) return false
            if (abs(dx) <= 1 && abs(dz) <= 1 && !b.canPut(BlockPos(x + dx, g + 1, z + dz))) return false
        }
        val (floor, pedestal, post, light) = shrineLook(b.zone)
        for (dx in -1..1) for (dz in -1..1) b.ground(BlockPos(x + dx, g, z + dz), floor)
        b.put(BlockPos(x, g + 1, z), pedestal)
        if (!light.isAir) b.put(BlockPos(x, g + 2, z), light, optional = true)
        for ((dx, dz) in listOf(-1 to -1, 1 to -1, -1 to 1, 1 to 1)) {
            val p = BlockPos(x + dx, g + 1, z + dz)
            if (b.put(p, post, optional = true))
                b.put(p.above(), bs(Blocks.WHITE_CANDLE).setValue(net.minecraft.world.level.block.CandleBlock.LIT, true), optional = true)
        }
        b.spot(BlockPos(x, g + 1, z), "legend_shrine")
        return b.ok
    }

    // ------------------------------------------------------------------ job spots (Cobbleworkers / Cobblebase)

    /** A little fishing pond (two by two, a block deep) with a lily pad, and a log beside it to sit on. */
    private fun fishingSpot(b: Build, x: Int, z: Int, r: Random): Boolean {
        val level = b.level
        val g = b.dry(x, z) ?: return false
        if (g > W + 12) return false
        // the pond and a full ring of the same ground around it (so the water stays in)
        for (dx in -1..2) for (dz in -1..2) {
            if (b.dry(x + dx, z + dz) != g) return false
            if (dx in 0..1 && dz in 0..1) {
                val under = level.getBlockState(BlockPos(x + dx, g - 1, z + dz))
                if (under.isAir || !under.fluidState.isEmpty) return false
            } else if (!b.canPut(BlockPos(x + dx, g + 1, z + dz))) return false
        }
        for (dx in 0..1) for (dz in 0..1) b.ground(BlockPos(x + dx, g, z + dz), bs(Blocks.WATER))
        b.put(BlockPos(x + r.nextInt(2), g + 1, z + r.nextInt(2)), bs(Blocks.LILY_PAD), optional = true)
        // the log along one side, and a lantern on a post at a corner
        val side = r.nextInt(4)
        val seat = when (side) { 0 -> listOf(BlockPos(x, g + 1, z - 1), BlockPos(x + 1, g + 1, z - 1)); 1 -> listOf(BlockPos(x + 2, g + 1, z), BlockPos(x + 2, g + 1, z + 1))
            2 -> listOf(BlockPos(x, g + 1, z + 2), BlockPos(x + 1, g + 1, z + 2)); else -> listOf(BlockPos(x - 1, g + 1, z), BlockPos(x - 1, g + 1, z + 1)) }
        val ax = if (side % 2 == 0) Direction.Axis.X else Direction.Axis.Z
        for (p in seat) b.put(p, axis(Blocks.STRIPPED_SPRUCE_LOG, ax))
        val corner = listOf(BlockPos(x - 1, g + 1, z - 1), BlockPos(x + 2, g + 1, z - 1), BlockPos(x + 2, g + 1, z + 2), BlockPos(x - 1, g + 1, z + 2))[(side + 1) % 4]
        if (b.put(corner, valleyPost(b.zone), optional = true)) b.put(corner.above(), valleyLamp(com.rickygamer28.sanctuary.block.PathStyle.of(b.zone)), optional = true)
        b.spot(seat[0], "fishing_spot")
        return b.ok
    }

    /** A dig site: a patch of turned-over ground with a heap of gravel and stones, and a lantern on a post. */
    private fun digSite(b: Build, x: Int, z: Int, r: Random): Boolean {
        val level = b.level
        val g = b.dry(x, z) ?: return false
        if (!b.canPut(BlockPos(x, g + 1, z))) return false
        var turned = 0
        for (dx in -2..2) for (dz in -2..2) {
            if (dx * dx + dz * dz > 5) continue
            val cg = b.dry(x + dx, z + dz) ?: continue
            if (cg != g) continue
            val top = BlockPos(x + dx, g, z + dz)
            if (level.getBlockState(top).`is`(Blocks.WATER)) continue
            if (r.nextInt(4) != 0 && b.ground(top, bs(r.pick(Blocks.COARSE_DIRT, Blocks.GRAVEL, Blocks.COARSE_DIRT, Blocks.ROOTED_DIRT)))) turned++
        }
        if (turned < 5) return false
        b.put(BlockPos(x, g + 1, z), bs(Blocks.GRAVEL))
        for (d in HORIZONTAL.shuffled(r).take(2)) if (b.dry(x + d.stepX, z + d.stepZ) == g)
            b.put(BlockPos(x + d.stepX, g + 1, z + d.stepZ), bs(r.pick(Blocks.COBBLESTONE, Blocks.GRAVEL, Blocks.MOSSY_COBBLESTONE)), optional = true)
        val post = HORIZONTAL[r.nextInt(4)]
        val pp = BlockPos(x + post.stepX * 2, g + 1, z + post.stepZ * 2)
        if (b.dry(pp.x, pp.z) == g && b.put(pp, valleyPost(b.zone), optional = true)) b.put(pp.above(), valleyLamp(com.rickygamer28.sanctuary.block.PathStyle.of(b.zone)), optional = true)
        b.spot(BlockPos(x, g + 1, z), "dig_site")
        return b.ok
    }

    /** A harvest patch: berry bushes on the soil around a bale of hay. */
    private fun harvestPatch(b: Build, x: Int, z: Int, r: Random): Boolean {
        val level = b.level
        val g = b.dry(x, z) ?: return false
        if (!level.getBlockState(BlockPos(x, g, z)).`is`(net.minecraft.tags.BlockTags.DIRT) || !b.canPut(BlockPos(x, g + 1, z))) return false
        b.put(BlockPos(x, g + 1, z), axis(Blocks.HAY_BLOCK, Direction.Axis.Y))
        var bushes = 0
        for (dx in -2..2) for (dz in -2..2) {
            if (dx == 0 && dz == 0 || dx * dx + dz * dz > 5 || r.nextInt(3) == 0) continue
            val cg = b.dry(x + dx, z + dz) ?: continue
            if (abs(cg - g) > 1) continue
            if (!level.getBlockState(BlockPos(x + dx, cg, z + dz)).`is`(net.minecraft.tags.BlockTags.DIRT)) continue
            if (b.put(BlockPos(x + dx, cg + 1, z + dz), bs(Blocks.SWEET_BERRY_BUSH).setValue(net.minecraft.world.level.block.SweetBerryBushBlock.AGE, 2 + r.nextInt(2)), optional = true)) bushes++
        }
        if (bushes < 3) return false
        b.spot(BlockPos(x, g + 1, z), "harvest_patch")
        return b.ok
    }

    /** A forager's cache: a stack of hay and a stone with mushrooms and flowers around it, where finds are sorted. */
    private fun forageCache(b: Build, x: Int, z: Int, r: Random): Boolean {
        val level = b.level
        val g = b.dry(x, z) ?: return false
        val d = HORIZONTAL[r.nextInt(4)]
        if (b.dry(x + d.stepX, z + d.stepZ) != g) return false
        if (!b.canPut(BlockPos(x, g + 1, z)) || !b.canPut(BlockPos(x + d.stepX, g + 1, z + d.stepZ))) return false
        b.put(BlockPos(x, g + 1, z), axis(Blocks.HAY_BLOCK, Direction.Axis.Y))
        b.put(BlockPos(x + d.stepX, g + 1, z + d.stepZ), bs(r.pick(Blocks.MOSSY_COBBLESTONE, Blocks.COBBLESTONE)))
        var n = 0
        for (dd in HORIZONTAL.shuffled(r)) {
            if (n >= 2) break
            val p = BlockPos(x - d.stepX + dd.stepX, 0, z - d.stepZ + dd.stepZ)
            val cg = b.dry(p.x, p.z) ?: continue
            if (abs(cg - g) > 1) continue
            val soil = level.getBlockState(BlockPos(p.x, cg, p.z)).`is`(net.minecraft.tags.BlockTags.DIRT)
            if (b.put(BlockPos(p.x, cg + 1, p.z), bs(if (soil) r.pick(Blocks.BROWN_MUSHROOM, Blocks.RED_MUSHROOM, Blocks.DANDELION) else Blocks.BROWN_MUSHROOM), optional = true)) n++
        }
        b.spot(BlockPos(x, g + 1, z), "forage_cache")
        return b.ok
    }

    private fun rubble(b: Build, x: Int, z: Int, r: Random): Boolean {
        val g = b.dry(x, z) ?: return false
        val base = BlockPos(x, g, z)
        if (!b.canPut(base.above()) || !b.canPut(base.above(2))) return false
        b.put(base.above(), mountainStone(b, r))
        b.put(base.above(2), mountainStone(b, r))
        var n = 0
        for (d in HORIZONTAL.shuffled(r)) {
            if (n >= 3) break
            val cg = b.dry(x + d.stepX, z + d.stepZ) ?: continue
            if (abs(cg - g) > 1) continue
            if (b.put(BlockPos(x + d.stepX, cg + 1, z + d.stepZ), mountainStone(b, r), optional = true)) n++
        }
        return n >= 2 && b.ok
    }

    private fun dryBushes(b: Build, x: Int, z: Int, r: Random): Boolean {
        val level = b.level
        b.dry(x, z) ?: return false
        var bushes = 0
        var rock = false
        for (dx in -2..2) for (dz in -2..2) {
            if (dx * dx + dz * dz > 5 || r.nextInt(3) != 0) continue
            val g = b.dry(x + dx, z + dz) ?: continue
            val top = BlockPos(x + dx, g, z + dz)
            val gst = level.getBlockState(top)
            if (!rock && r.nextInt(3) == 0) {
                val stone = when (b.look()) { 1 -> Blocks.RED_SANDSTONE; 3 -> Blocks.COBBLESTONE; else -> Blocks.SMOOTH_SANDSTONE }
                if (b.put(top.above(), bs(stone), optional = true)) { rock = true; continue }
            }
            if (!gst.`is`(BlockTags.SAND) && !gst.`is`(BlockTags.TERRACOTTA) && !gst.`is`(BlockTags.DIRT)) continue
            if (b.put(top.above(), bs(Blocks.DEAD_BUSH), optional = true)) bushes++
        }
        return bushes >= 2 && b.ok
    }

    private fun scorched(b: Build, x: Int, z: Int, r: Random): Boolean {
        val g = b.dry(x, z) ?: return false
        var n = 0
        for ((dx, dz) in listOf(0 to 0) + HORIZONTAL.shuffled(r).take(3).map { it.stepX to it.stepZ }) {
            val cg = b.dry(x + dx, z + dz) ?: continue
            if (abs(cg - g) > 1) continue
            val h = if (dx == 0 && dz == 0) 2 else 1
            val p = BlockPos(x + dx, cg, z + dz)
            if (!(1..h).all { b.canPut(p.above(it)) }) continue
            for (y in 1..h) b.put(p.above(y), when (r.nextInt(3)) { 0 -> bs(Blocks.BLACKSTONE); 1 -> bs(Blocks.SMOOTH_BASALT); else -> axis(Blocks.BASALT, Direction.Axis.Y) })
            n++
        }
        return n >= 2 && b.ok
    }

    private fun bones(b: Build, x: Int, z: Int, r: Random): Boolean {
        val g = b.dry(x, z) ?: return false
        val d = HORIZONTAL[r.nextInt(4)]
        val g2 = b.dry(x + d.stepX, z + d.stepZ) ?: return false
        if (g2 != g) return false
        val a = BlockPos(x, g + 1, z)
        val c = BlockPos(x + d.stepX, g + 1, z + d.stepZ)
        if (!b.canPut(a) || !b.canPut(c)) return false
        // a long bone lying on the ground, and a skull beside it
        b.put(a, axis(Blocks.BONE_BLOCK, d.axis))
        b.put(c, axis(Blocks.BONE_BLOCK, d.axis))
        val side = d.clockWise
        val sg = b.dry(x + side.stepX, z + side.stepZ)
        if (sg != null && abs(sg - g) <= 1) b.put(BlockPos(x + side.stepX, sg + 1, z + side.stepZ), bs(Blocks.SKELETON_SKULL).setValue(BlockStateProperties.ROTATION_16, r.nextInt(16)), optional = true)
        val og = b.dry(x - side.stepX * 2, z - side.stepZ * 2)
        if (og != null && abs(og - g) <= 1 && r.nextBoolean()) b.put(BlockPos(x - side.stepX * 2, og + 1, z - side.stepZ * 2), axis(Blocks.BONE_BLOCK, Direction.Axis.Y), optional = true)
        return b.ok
    }

    private fun grave(b: Build, x: Int, z: Int, r: Random): Boolean {
        val level = b.level
        val g = b.dry(x, z) ?: return false
        val d = HORIZONTAL[r.nextInt(4)]
        val mg = b.dry(x + d.stepX, z + d.stepZ) ?: return false
        if (mg != g) return false
        val stone = BlockPos(x, g + 1, z)
        val mound = BlockPos(x + d.stepX, g, z + d.stepZ)
        if (!b.canPut(stone) || !b.canPut(mound.above())) return false
        b.put(stone, bs(r.pick(Blocks.CRACKED_STONE_BRICKS, Blocks.MOSSY_STONE_BRICKS, Blocks.CRACKED_STONE_BRICKS, Blocks.STONE_BRICKS)))
        if (!level.getBlockState(mound).`is`(Blocks.COARSE_DIRT)) b.ground(mound, bs(if (b.look() == 3) Blocks.SOUL_SOIL else Blocks.COARSE_DIRT))
        if (r.nextInt(3) == 0) {
            val side = d.clockWise
            val wg = b.dry(x + side.stepX, z + side.stepZ)
            if (wg != null && wg == g) b.put(BlockPos(x + side.stepX, g + 1, z + side.stepZ), bs(Blocks.COBWEB), optional = true)
        }
        return b.ok
    }

    private fun cobwebs(b: Build, x: Int, z: Int, r: Random): Boolean {
        val level = b.level
        b.dry(x, z) ?: return false
        var n = 0
        // in the corners of the trees' trunks
        for (dx in -3..3) for (dz in -3..3) {
            if (n >= 2) break
            val g = b.dry(x + dx, z + dz) ?: continue
            for (dy in 1..3) {
                val p = BlockPos(x + dx, g + dy, z + dz)
                if (!b.canPut(p)) continue
                if (HORIZONTAL.none { level.getBlockState(p.relative(it)).`is`(BlockTags.LOGS) }) continue
                if (r.nextInt(2) == 0 && b.put(p, bs(Blocks.COBWEB), optional = true)) { n++; break }
            }
        }
        return n >= 1 && b.ok
    }

    private fun mushroomClump(b: Build, x: Int, z: Int, r: Random): Boolean {
        val level = b.level
        val g0 = b.dry(x, z) ?: return false
        var shrooms = 0
        for (dx in -1..1) for (dz in -1..1) {
            val g = b.dry(x + dx, z + dz) ?: continue
            if (abs(g - g0) > 1) continue
            val top = BlockPos(x + dx, g, z + dz)
            if (!b.canPut(top.above())) continue
            val gst = level.getBlockState(top)
            if (gst.`is`(BlockTags.SAND)) continue
            if (!gst.`is`(Blocks.MYCELIUM)) b.ground(top, bs(Blocks.MYCELIUM))
            if (r.nextInt(5) < 3) { b.put(top.above(), bs(if (r.nextBoolean()) Blocks.RED_MUSHROOM else Blocks.BROWN_MUSHROOM)); shrooms++ }
        }
        return shrooms >= 3 && b.ok
    }

    private fun flowerRing(b: Build, x: Int, z: Int, r: Random): Boolean {
        val level = b.level
        b.dry(x, z) ?: return false
        val kinds = listOf(Blocks.PINK_TULIP, Blocks.ALLIUM, Blocks.AZURE_BLUET, Blocks.LILY_OF_THE_VALLEY, Blocks.OXEYE_DAISY, Blocks.CORNFLOWER).shuffled(r).take(2)
        var n = 0
        for ((i, o) in RING12.withIndex()) {
            val g = b.dry(x + o.first, z + o.second) ?: continue
            val top = BlockPos(x + o.first, g, z + o.second)
            if (!level.getBlockState(top).`is`(BlockTags.DIRT)) continue
            if (b.put(top.above(), bs(kinds[i % 2]), optional = true)) n++
        }
        return n >= 7 && b.ok
    }

    private fun cable(b: Build, x: Int, z: Int, r: Random): Boolean {
        val d = HORIZONTAL[r.nextInt(4)]
        val g = b.dry(x, z) ?: return false
        val cells = (0..3).map { BlockPos(x + d.stepX * it, g + 1, z + d.stepZ * it) }
        for (c in cells) { if (b.dry(c.x, c.z) != g || !b.canPut(c)) return false }
        // a loose cable lying across the ground, a plug at each end
        b.put(cells[0], bs(Blocks.LIGHTNING_ROD).setValue(BlockStateProperties.FACING, d.opposite))
        b.put(cells[1], axis(Blocks.CHAIN, d.axis))
        b.put(cells[2], axis(Blocks.CHAIN, d.axis))
        b.put(cells[3], bs(Blocks.LIGHTNING_ROD).setValue(BlockStateProperties.FACING, d))
        return b.ok
    }

    // ================================================================== wave 3: lights here and there

    private fun toadstool(b: Build, x: Int, z: Int, @Suppress("UNUSED_PARAMETER") r: Random): Boolean {
        val g = b.dry(x, z) ?: return false
        val base = BlockPos(x, g, z)
        if (!(1..4).all { b.canPut(base.above(it)) }) return false
        b.put(base.above(1), bs(Blocks.MUSHROOM_STEM))
        b.put(base.above(2), bs(Blocks.MUSHROOM_STEM))
        b.put(base.above(3), bs(Blocks.SHROOMLIGHT))
        for (dx in -1..1) for (dz in -1..1) if (dx != 0 || dz != 0) b.put(base.offset(dx, 3, dz), bs(Blocks.BROWN_MUSHROOM_BLOCK))
        b.put(base.above(4), bs(Blocks.BROWN_MUSHROOM_BLOCK))
        return b.ok
    }

    private fun seaPickles(b: Build, x: Int, z: Int, r: Random): Boolean {
        var n = 0
        for (dx in -2..2) for (dz in -2..2) {
            if (n >= 3 || r.nextInt(3) != 0) continue
            val f = b.floor(x + dx, z + dz) ?: continue
            if (W - f > 3) continue
            val p = BlockPos(x + dx, f + 1, z + dz)
            if (!b.level.getBlockState(p.below()).isFaceSturdy(b.level, p.below(), Direction.UP)) continue
            b.inWater(p, bs(Blocks.SEA_PICKLE).setValue(BlockStateProperties.PICKLES, if (n == 0) 4 else 2 + r.nextInt(3)).setValue(BlockStateProperties.WATERLOGGED, true))
            n++
        }
        return n >= 2 && b.ok
    }

    private fun crystals(b: Build, x: Int, z: Int, r: Random): Boolean {
        val level = b.level
        // down in the caves, by the walls (the middle of the passages stays clear)
        val spot = Caves.at(b.s, x, z)
        if (spot != null) {
            val target = b.ctx.target(x, z)
            if (spot.mouth || target - spot.ceil < 4 || spot.centre < 0.6) return false
            b.minRoute = 0.0
            b.cave = true
            val floor = BlockPos(x, spot.floor - 1, z)
            if (!level.getBlockState(floor.above()).isAir || !level.getBlockState(floor.above(2)).isAir) return false
            b.ground(floor, bs(Blocks.PEARLESCENT_FROGLIGHT))
            b.put(floor.above(), bs(Blocks.AMETHYST_CLUSTER).setValue(BlockStateProperties.FACING, Direction.UP))
            for (d in HORIZONTAL.shuffled(r)) {
                val o = Caves.at(b.s, x + d.stepX, z + d.stepZ) ?: continue
                if (o.floor != spot.floor || o.centre < 0.6) continue
                val p = BlockPos(x + d.stepX, spot.floor, z + d.stepZ)
                if (!level.getBlockState(p.below()).isFaceSturdy(level, p.below(), Direction.UP)) continue
                if (b.put(p, bs(Blocks.AMETHYST_CLUSTER).setValue(BlockStateProperties.FACING, Direction.UP), optional = true)) break
            }
            return b.ok
        }
        // out on the mountain: a glowing stone with crystals round it
        val g = b.dry(x, z) ?: return false
        val top = BlockPos(x, g, z)
        if (!b.canPut(top.above())) return false
        b.ground(top, bs(Blocks.PEARLESCENT_FROGLIGHT))
        b.put(top.above(), bs(Blocks.AMETHYST_CLUSTER).setValue(BlockStateProperties.FACING, Direction.UP))
        var n = 0
        for (d in HORIZONTAL.shuffled(r)) {
            if (n >= 2) break
            val cg = b.dry(x + d.stepX, z + d.stepZ) ?: continue
            if (cg != g) continue
            val p = BlockPos(x + d.stepX, g + 1, z + d.stepZ)
            if (!b.canPut(p)) continue
            b.put(p, bs(Blocks.AMETHYST_BLOCK))
            if (b.canPut(p.above())) b.put(p.above(), bs(Blocks.AMETHYST_CLUSTER).setValue(BlockStateProperties.FACING, Direction.UP))
            n++
        }
        return b.ok
    }

    private fun sandLamp(b: Build, x: Int, z: Int, @Suppress("UNUSED_PARAMETER") r: Random): Boolean {
        val g = b.dry(x, z) ?: return false
        val base = BlockPos(x, g, z)
        if (!(1..3).all { b.canPut(base.above(it)) }) return false
        val post = when (b.look()) { 1 -> bs(Blocks.RED_SANDSTONE_WALL); 3 -> bs(Blocks.ACACIA_FENCE); else -> bs(Blocks.SANDSTONE_WALL) }
        b.put(base.above(1), post)
        b.put(base.above(2), post)
        b.put(base.above(3), lantern())
        return b.ok
    }

    private fun lavaVent(b: Build, x: Int, z: Int, r: Random): Boolean {
        val g = b.dry(x, z) ?: return false
        val p = BlockPos(x, g, z)
        if (!lavaHeld(b, listOf(p))) return false
        b.ground(p, bs(Blocks.LAVA))
        // a lip of dark rock on two sides
        for (d in HORIZONTAL.shuffled(r).take(2)) {
            val q = p.relative(d)
            if (b.dry(q.x, q.z) == g) b.put(q.above(), bs(if (r.nextBoolean()) Blocks.BLACKSTONE else Blocks.SMOOTH_BASALT), optional = true)
        }
        return b.ok && lavaSafe(b, listOf(p))
    }

    private fun iceLantern(b: Build, x: Int, z: Int, @Suppress("UNUSED_PARAMETER") r: Random): Boolean {
        val g = b.dry(x, z) ?: return false
        val base = BlockPos(x, g, z)
        if (!(1..3).all { b.canPut(base.above(it)) }) return false
        // soul lanterns: their light is too soft to melt the snow and ice around
        b.put(base.above(1), bs(Blocks.PACKED_ICE))
        b.put(base.above(2), bs(Blocks.PACKED_ICE))
        b.put(base.above(3), lantern(soul = true))
        return b.ok
    }

    private fun fireBowl(b: Build, x: Int, z: Int, @Suppress("UNUSED_PARAMETER") r: Random): Boolean {
        val g = b.dry(x, z) ?: return false
        val base = BlockPos(x, g, z)
        if (!(1..3).all { b.canPut(base.above(it)) }) return false
        b.put(base.above(1), bs(Blocks.POLISHED_BLACKSTONE))
        b.put(base.above(2), bs(Blocks.CAMPFIRE).setValue(BlockStateProperties.LIT, true).setValue(BlockStateProperties.SIGNAL_FIRE, false))
        return b.ok
    }

    private fun soulPost(b: Build, x: Int, z: Int, r: Random): Boolean {
        val g = b.dry(x, z) ?: return false
        val base = BlockPos(x, g, z)
        if (b.look() == 1) {
            // the pumpkin hollow: a glowing jack o'lantern
            if (!b.canPut(base.above())) return false
            b.put(base.above(), facing(Blocks.JACK_O_LANTERN, HORIZONTAL[r.nextInt(4)]))
            return b.ok
        }
        if (!(1..3).all { b.canPut(base.above(it)) }) return false
        b.put(base.above(1), bs(Blocks.DARK_OAK_FENCE))
        b.put(base.above(2), bs(Blocks.DARK_OAK_FENCE))
        b.put(base.above(3), lantern(soul = true))
        return b.ok
    }

    private fun shroomStalk(b: Build, x: Int, z: Int, r: Random): Boolean {
        val g = b.dry(x, z) ?: return false
        val base = BlockPos(x, g, z)
        val h = 1 + r.nextInt(2)
        if (!(1..h + 1).all { b.canPut(base.above(it)) }) return false
        for (y in 1..h) b.put(base.above(y), bs(Blocks.MUSHROOM_STEM))
        b.put(base.above(h + 1), bs(Blocks.SHROOMLIGHT))
        return b.ok
    }

    private fun candles(b: Build, x: Int, z: Int, r: Random): Boolean {
        val level = b.level
        b.dry(x, z) ?: return false
        var n = 0
        for (dx in -1..1) for (dz in -1..1) {
            if (n >= 3 || r.nextInt(2) != 0) continue
            val g = b.dry(x + dx, z + dz) ?: continue
            val top = BlockPos(x + dx, g, z + dz)
            if (!level.getBlockState(top).isFaceSturdy(level, top, Direction.UP)) continue
            if (b.put(top.above(), candle(r.pick(Blocks.PINK_CANDLE, Blocks.MAGENTA_CANDLE, Blocks.WHITE_CANDLE, Blocks.LIGHT_BLUE_CANDLE), 2 + r.nextInt(3)), optional = true)) n++
        }
        return n >= 2 && b.ok
    }

    private fun bulbPost(b: Build, x: Int, z: Int, @Suppress("UNUSED_PARAMETER") r: Random): Boolean {
        val g = b.dry(x, z) ?: return false
        val base = BlockPos(x, g, z)
        if (!(1..3).all { b.canPut(base.above(it)) }) return false
        b.put(base.above(1), bs(Blocks.IRON_BARS))
        b.put(base.above(2), bs(Blocks.IRON_BARS))
        b.put(base.above(3), bs(Blocks.WAXED_COPPER_BULB).setValue(BlockStateProperties.LIT, true))
        return b.ok
    }

    // ------------------------------------------------------------------ lava: kept in, and nothing near it that burns

    /** Every lava cell has ground under it and on every side (or more lava). */
    private fun lavaHeld(b: Build, cells: List<BlockPos>): Boolean {
        val set = cells.map { it.asLong() }.toHashSet()
        for (c in cells) {
            val below = b.level.getBlockState(c.below())
            if (!BiomeDresser.isNatural(below) || !below.fluidState.isEmpty) return false
            for (d in HORIZONTAL) {
                val n = c.relative(d)
                if (n.asLong() in set) continue
                val st = b.state(n)
                if (!BiomeDresser.isNatural(st) || !st.fluidState.isEmpty) return false
            }
            if (!b.canPut(c.above())) return false
        }
        return true
    }

    /** Nothing that lava could set alight near it (plants right by it are cleared first). */
    private fun lavaSafe(b: Build, cells: List<BlockPos>): Boolean {
        // (lava sets fire to the air up to three blocks over and beside it, next to anything that burns)
        for (c in cells) for (dx in -4..4) for (dz in -4..4) for (dy in 0..4) {
            val p = c.offset(dx, dy, dz)
            val st = b.state(p)
            if (!st.ignitedByLava()) continue
            // a plant in the open close by: it goes
            if (dy in 1..2 && Build.isFree(st) && b.put(p, Blocks.AIR.defaultBlockState(), optional = true)) continue
            return false
        }
        return true
    }

    // ================================================================== wave 2: features (and their lights)

    /** The Great Tree: a plank platform round the trunk with a railing and a ladder, beehives on the trunk. */
    private fun treehouse(b: Build, site: Site, lights: Boolean): Boolean {
        val level = b.level
        b.minRoute = 0.0
        val base = BlockPos(site.x, b.s.landmarks["grass"]?.let { BlockPos.of(it).y } ?: return false, site.z)
        // the trunk is 2×2 from the base up
        for (dx in 0..1) for (dz in 0..1) for (dy in 1..7) if (!level.getBlockState(base.offset(dx, dy, dz)).`is`(BlockTags.LOGS)) return b.no("no trunk")
        val y = 6
        val w = wood(b)
        // the ladder: up a side of the trunk with no roots, off the path that leads to the tree
        val (lx, lz, ld) = listOf(Triple(1, -1, Direction.NORTH), Triple(0, 2, Direction.SOUTH), Triple(-1, 1, Direction.WEST), Triple(2, 0, Direction.EAST))
            .firstOrNull { (dx, dz, _) -> b.ctx.route(site.x + dx, site.z + dz) >= 1.5 && (1..y).all { b.canPut(base.offset(dx, it, dz)) } }
            ?: return b.no("ladder")
        val railing = ArrayList<BlockPos>()
        for (dx in -2..3) for (dz in -2..3) {
            if (dx in 0..1 && dz in 0..1) continue
            val p = base.offset(dx, y, dz)
            val edge = dx == -2 || dx == 3 || dz == -2 || dz == 3
            if (dx == lx && dz == lz) continue // the ladder comes up here
            if (edge) railing += p.above()
            if (!lights && !b.canPut(p)) continue
            if (!lights) b.put(p, bs(w.planks))
        }
        if (lights) {
            // lanterns on the railing's corners
            for ((dx, dz) in listOf(-2 to -2, 3 to -2, -2 to 3, 3 to 3)) {
                val p = base.offset(dx, y + 2, dz)
                if (b.state(p.below()).block is FenceBlock) b.put(p, lantern(), optional = true)
            }
            return b.plan.isNotEmpty() && b.ok
        }
        if (b.plan.size < 16) return b.no("platform ${b.plan.size}")
        for (p in railing) if (b.plan.containsKey(p.below().asLong()) && b.canPut(p)) b.put(p, bs(w.fence))
        for (dy in 1..y) b.put(base.offset(lx, dy, lz), facing(Blocks.LADDER, ld))
        // beehives on the trunk, and one on a stump below for residents to visit (off the path)
        b.put(base.offset(2, 4, 1), facing(Blocks.BEEHIVE, Direction.EAST), optional = true)
        b.put(base.offset(-1, 4, 0), facing(Blocks.BEEHIVE, Direction.WEST), optional = true)
        b.minRoute = 2.5
        for ((dx, dz) in listOf(5 to 1, -4 to 1, 1 to 5, 1 to -4, 5 to -3, -4 to 4, 4 to 5, -3 to -4)) {
            val x = site.x + dx
            val z = site.z + dz
            val g = b.dry(x, z) ?: continue
            val p = BlockPos(x, g + 1, z)
            if (!b.canPut(p) || !b.canPut(p.above())) continue
            b.put(p, bs(Blocks.OAK_LOG))
            b.put(p.above(), facing(Blocks.BEEHIVE, HORIZONTAL[Math.floorMod(dx + dz, 4)]))
            b.spot(p.above(), "beehive")
            break
        }
        if (b.spots.isEmpty()) return b.no("no stump spot")
        return b.ok
    }

    /** A wooden pier out over the lake (lights: sea lanterns in the lake bed under it, lanterns at its end). */
    private fun pier(b: Build, site: Site, lights: Boolean): Boolean {
        val f = Frame(site.x, site.z, site.dir)
        val w = wood(b)
        val deck = W + 1
        if (lights) {
            // the pier as it was built: its deck runs out to its railing
            var len = 0
            for (k in 1..8) {
                if (!b.state(BlockPos(f.x(k, 0), deck, f.z(k, 0))).`is`(w.planks) || !b.state(BlockPos(f.x(k, 1), deck, f.z(k, 1))).`is`(w.planks)) break
                len = k
            }
            if (len < 4) return false
            for (k in 1..len step 2) {
                val x = f.x(k, 0)
                val z = f.z(k, 0)
                val t = b.ctx.target(x, z)
                val bed = b.state(BlockPos(x, t, z))
                if (t < W && BiomeDresser.isNatural(bed) && bed.fluidState.isEmpty && b.state(BlockPos(x, t + 1, z)).`is`(Blocks.WATER)) b.ground(BlockPos(x, t, z), bs(Blocks.SEA_LANTERN))
            }
            for (wi in 0..1) {
                val p = BlockPos(f.x(len, wi), deck + 2, f.z(len, wi))
                if (b.state(p.below()).block is FenceBlock) b.put(p, lantern(), optional = true)
            }
            return b.plan.isNotEmpty() && b.ok
        }
        b.shore(site.x, site.z) ?: return false
        if (b.shore(f.x(0, 1), f.z(0, 1)) == null) return false
        // how far out it goes: as long as the water under both rows is clear
        var len = 0
        for (k in 1..8) {
            val a = b.floor(f.x(k, 0), f.z(k, 0))
            val c = b.floor(f.x(k, 1), f.z(k, 1))
            if (a == null || c == null) break
            len = k
        }
        if (len < 4) return false
        for (k in 0..len) for (wi in 0..1) {
            val x = f.x(k, wi)
            val z = f.z(k, wi)
            if (k == 0) {
                // on the shore: a step of deck where the ground is level with the water
                val g = b.shore(x, z) ?: return false
                if (g == W) b.put(BlockPos(x, deck, z), bs(w.planks))
                continue
            }
            b.put(BlockPos(x, deck, z), bs(w.planks))
            // posts down to the lake bed every few blocks
            if (k % 3 == 2 || k == len) {
                val fl = b.floor(x, z) ?: return false
                for (y in fl + 1..W) b.inWater(BlockPos(x, y, z), bs(w.fence).setValue(BlockStateProperties.WATERLOGGED, true))
            }
        }
        // a railing at the end, a crate of the catch by it
        for (wi in 0..1) b.put(BlockPos(f.x(len, wi), deck + 1, f.z(len, wi)), bs(w.fence))
        b.put(BlockPos(f.x(len - 1, 1), deck + 1, f.z(len - 1, 1)), decor(DC.BERRY_CRATES.getValue("oran"), bs(Blocks.BARREL)), optional = true)
        b.spot(BlockPos(f.x(len - 1, 0), deck, f.z(len - 1, 0)), "pier")
        return b.ok
    }

    /** A little waterfall: a rock on the shore with a spring in its top, falling into the lake. */
    private fun waterfall(b: Build, site: Site, lights: Boolean): Boolean {
        if (lights) return false
        val f = Frame(site.x, site.z, site.dir)
        val r = Random(site.x * 31L + site.z)
        // the rock: three wide, two deep, on the shore; the water falls in front of it
        var top = Int.MIN_VALUE
        val cells = ArrayList<Triple<Int, Int, Int>>()
        // (where the shore runs at a slant, the rock rises out of the shallows)
        val wet = HashSet<Pair<Int, Int>>()
        for (a in -1..0) for (wi in -1..1) {
            val x = f.x(a, wi)
            val z = f.z(a, wi)
            val g = b.shore(x, z) ?: b.dry(x, z) ?: b.floor(x, z)?.takeIf { W - it <= 2 }?.also { wet += x to z } ?: return b.no("no shore")
            if (g > W + 3) return b.no("too high")
            cells += Triple(x, z, g)
            top = maxOf(top, g)
        }
        if (wet.size > 3) return b.no("in the lake")
        val peak = maxOf(top, W) + 4
        for ((x, z, g) in cells) for (y in g + 1..peak) {
            val p = BlockPos(x, y, z)
            if ((x to z) in wet && y <= W) b.inWater(p, lakeStone(b, r)) else b.put(p, lakeStone(b, r))
        }
        // in front: open water, clear of anything up to the spring
        val fx = f.x(1, 0)
        val fz = f.z(1, 0)
        val fl = b.floor(fx, fz) ?: return b.no("no water in front")
        if (W - fl < 1) return false
        for (y in W + 1..peak) if (!b.canPut(BlockPos(fx, y, fz))) return b.no("no room to fall")
        // the spring, set into the front of the rock's top (rock behind, beside and under it)
        val spring = BlockPos(f.x(0, 0), peak, f.z(0, 0))
        b.put(spring, bs(Blocks.WATER))
        b.flow += pack(fx, fz)
        // moss and ferns on the other top blocks
        for ((x, z, _) in cells) {
            if (x == spring.x && z == spring.z) continue
            if (r.nextInt(3) == 0) b.put(BlockPos(x, peak + 1, z), bs(Blocks.MOSS_CARPET), optional = true)
        }
        // residents come to the shore beside it
        for (wi in listOf(-2, 2)) {
            val x = f.x(0, wi)
            val z = f.z(0, wi)
            val g = b.shore(x, z) ?: b.dry(x, z) ?: continue
            b.spot(BlockPos(x, g, z), "waterfall")
            break
        }
        return b.spots.isNotEmpty() && b.ok
    }

    /** A mine-cart track coming out of a timber frame, with piles of ore (lights: a lantern under the frame). */
    private fun mineTrack(b: Build, site: Site, lights: Boolean): Boolean {
        val f = Frame(site.x, site.z, site.dir)
        val g = (if (lights) b.ctx.target(site.x, site.z) else b.dry(site.x, site.z)) ?: return false
        val w = SPRUCE
        if (lights) {
            if (!b.state(BlockPos(f.x(0, 0), g + 4, f.z(0, 0))).`is`(w.planks)) return false
            b.put(BlockPos(f.x(0, 0), g + 3, f.z(0, 0)), lantern(hanging = true), optional = true)
            return b.plan.isNotEmpty() && b.ok
        }
        val r = Random(site.x * 17L + site.z)
        for (a in 0..7) for (wi in -1..1) if (b.dry(f.x(a, wi), f.z(a, wi)) != g) return b.no("not level")
        val shape = if (site.dir.axis == Direction.Axis.X) RailShape.EAST_WEST else RailShape.NORTH_SOUTH
        for (a in 0..6) b.put(BlockPos(f.x(a, 0), g + 1, f.z(a, 0)), bs(Blocks.RAIL).setValue(BlockStateProperties.RAIL_SHAPE, shape))
        // the frame over its start
        for (wi in listOf(-1, 1)) for (y in 1..3) b.put(BlockPos(f.x(0, wi), g + y, f.z(0, wi)), bs(w.fence))
        for (wi in -1..1) b.put(BlockPos(f.x(0, wi), g + 4, f.z(0, wi)), bs(w.planks))
        // ore piles: at the end of the track, and one beside it
        val ores = listOf(Blocks.COAL_ORE, Blocks.IRON_ORE, Blocks.COPPER_ORE, Blocks.COBBLESTONE)
        fun ore() = bs(if (b.look() == 2) listOf(Blocks.DEEPSLATE_COAL_ORE, Blocks.DEEPSLATE_IRON_ORE, Blocks.COBBLED_DEEPSLATE)[r.nextInt(3)] else ores[r.nextInt(ores.size)])
        for (wi in -1..1) b.put(BlockPos(f.x(7, wi), g + 1, f.z(7, wi)), ore())
        b.put(BlockPos(f.x(7, 0), g + 2, f.z(7, 0)), ore())
        // an evolution stone's crystal on top of the pile
        b.put(BlockPos(f.x(7, 0), g + 3, f.z(7, 0)), runCatching { DC.CRYSTALS.getValue(listOf("fire", "water", "thunder", "leaf")[r.nextInt(4)]).get().defaultBlockState() }.getOrElse { bs(Blocks.AMETHYST_CLUSTER) }, optional = true)
        b.put(BlockPos(f.x(4, -1), g + 1, f.z(4, -1)), ore(), optional = true)
        b.spot(BlockPos(f.x(7, 0), g + 1, f.z(7, 0)), "ore_pile")
        return b.ok
    }

    /** A rock wall with a skeleton in it, and a couple of blocks to brush. */
    private fun fossilWall(b: Build, site: Site, lights: Boolean): Boolean {
        if (lights) return false
        val f = Frame(site.x, site.z, site.dir)
        val r = Random(site.x * 13L + site.z)
        var top = Int.MIN_VALUE
        val ground = IntArray(5)
        for (wi in 0..4) {
            val g = b.dry(f.x(0, wi), f.z(0, wi)) ?: return false
            ground[wi] = g
            top = maxOf(top, g)
            // room in front to stand
            val front = b.dry(f.x(-1, wi), f.z(-1, wi)) ?: return false
            if (abs(front - g) > 1) return false
        }
        if (ground.min() < top - 1) return false
        val bone = site.dir.clockWise.axis
        for (wi in 0..4) for (y in ground[wi] + 1..top + 3) {
            val h = y - top - 1 // 0, 1, 2 over the highest ground
            val st = when {
                h == 1 && wi in 1..3 -> axis(Blocks.BONE_BLOCK, bone)
                wi == 2 && (h == 0 || h == 2) -> axis(Blocks.BONE_BLOCK, Direction.Axis.Y)
                h == 0 && (wi == 0 || wi == 4) -> bs(Blocks.SUSPICIOUS_GRAVEL)
                h == 2 && (wi == 1 || wi == 3) -> decor(DC.fossil(r), mountainStone(b, r))
                else -> mountainStone(b, r)
            }
            val p = BlockPos(f.x(0, wi), y, f.z(0, wi))
            b.put(p, st)
            if (st.`is`(Blocks.SUSPICIOUS_GRAVEL)) b.after += { level ->
                (level.getBlockEntity(p) as? BrushableBlockEntity)?.setLootTable(BuiltInLootTables.TRAIL_RUINS_ARCHAEOLOGY_COMMON, p.asLong())
            }
        }
        b.spot(BlockPos(f.x(0, 2), top + 1, f.z(0, 2)), "fossil_wall")
        return b.ok
    }

    /** A pond with palms round it (lights: a lantern under each palm's leaves). */
    private fun oasis(b: Build, site: Site, lights: Boolean): Boolean {
        val level = b.level
        val palms = listOf(4 to 0, -2 to 4, -3 to -3)
        if (lights) {
            // a lantern at the foot of each palm (leaves can't hold one up)
            for ((dx, dz) in palms) {
                val x = site.x + dx
                val z = site.z + dz
                if (!level.getBlockState(BlockPos(x, b.ctx.target(x, z) + 1, z)).`is`(Blocks.JUNGLE_LOG)) continue
                for (d in HORIZONTAL) {
                    val g = b.dry(x + d.stepX, z + d.stepZ) ?: continue
                    if (b.put(BlockPos(x + d.stepX, g + 1, z + d.stepZ), lantern(), optional = true)) break
                }
            }
            return b.plan.isNotEmpty() && b.ok
        }
        // the pond: its water level with the lowest ground in it, dug at most a block down
        val pond = ArrayList<Pair<Int, Int>>()
        val rim = ArrayList<Pair<Int, Int>>()
        for (dx in -4..4) for (dz in -4..4) {
            val d2 = dx * dx + dz * dz
            if (d2 <= 6) pond += dx to dz else if (d2 <= 12) rim += dx to dz
        }
        var low = Int.MAX_VALUE
        val tops = HashMap<Pair<Int, Int>, Int>()
        for (c in pond + rim) {
            val g = b.dry(site.x + c.first, site.z + c.second) ?: return false
            tops[c] = g
            if (c in pond) low = minOf(low, g)
        }
        for (c in pond) if (tops[c]!! > low + 1) return false
        for (c in rim) if (tops[c]!! < low || tops[c]!! > low + 2) return false
        for (c in pond) {
            val x = site.x + c.first
            val z = site.z + c.second
            val g = tops[c]!!
            if (!b.canPut(BlockPos(x, g + 1, z))) return false
            for (y in low + 1..g) b.ground(BlockPos(x, y, z), Blocks.AIR.defaultBlockState())
            b.ground(BlockPos(x, low, z), bs(Blocks.WATER))
            // deeper in the middle (only where it wasn't dug, so it's never more than two under the land)
            if (c.first * c.first + c.second * c.second <= 2 && g == low) b.ground(BlockPos(x, low - 1, z), bs(Blocks.WATER))
        }
        // held in: the rim's ground at the water's level, the ground under it
        for (c in pond) {
            val x = site.x + c.first
            val z = site.z + c.second
            val under = level.getBlockState(BlockPos(x, if (c.first * c.first + c.second * c.second <= 2 && tops[c] == low) low - 2 else low - 1, z))
            if (!BiomeDresser.isNatural(under) || !under.fluidState.isEmpty) return false
        }
        // palms: a trunk, and fronds drooping at their tips
        for ((dx, dz) in palms) {
            val x = site.x + dx
            val z = site.z + dz
            val g = b.dry(x, z) ?: return false
            val h = 5
            for (y in 1..h) b.put(BlockPos(x, g + y, z), bs(Blocks.JUNGLE_LOG))
            val crown = BlockPos(x, g + h + 1, z)
            b.put(crown, leaves(Blocks.JUNGLE_LEAVES))
            b.put(crown.above(), leaves(Blocks.JUNGLE_LEAVES))
            for (d in HORIZONTAL) {
                b.put(crown.relative(d), leaves(Blocks.JUNGLE_LEAVES))
                b.put(crown.relative(d, 2), leaves(Blocks.JUNGLE_LEAVES))
                b.put(crown.relative(d, 2).below(), leaves(Blocks.JUNGLE_LEAVES))
            }
            for ((ox, oz) in listOf(1 to 1, 1 to -1, -1 to 1, -1 to -1)) b.put(crown.offset(ox, 0, oz), leaves(Blocks.JUNGLE_LEAVES), optional = true)
        }
        // reeds and lily pads at the water's edge
        var reeds = 0
        for (c in rim) {
            if (reeds >= 3) break
            val x = site.x + c.first
            val z = site.z + c.second
            if (tops[c] != low) continue
            val ground = level.getBlockState(BlockPos(x, low, z))
            if (!ground.`is`(BlockTags.SAND) && !ground.`is`(BlockTags.DIRT)) continue
            if (HORIZONTAL.none { d -> (c.first + d.stepX to c.second + d.stepZ) in pond }) continue
            val p = BlockPos(x, low, z)
            if ((1..3).all { b.canPut(p.above(it)) }) { for (h in 1..3) b.put(p.above(h), bs(Blocks.SUGAR_CANE)); reeds++ }
        }
        b.put(BlockPos(site.x + 1, low + 1, site.z), bs(Blocks.LILY_PAD), optional = true)
        b.spot(BlockPos(site.x + 2, low, site.z), "oasis")
        return b.ok
    }

    /**
     * A pond for the habitat's swim-only residents: dug at most a block into the land, two deep in the middle, its
     * banks in the habitat's own ground, with lily pads and reeds where they grow.
     */
    private fun pond(b: Build, site: Site, lights: Boolean): Boolean {
        if (lights) return false
        val level = b.level
        val pond = ArrayList<Pair<Int, Int>>()
        val rim = ArrayList<Pair<Int, Int>>()
        for (dx in -5..5) for (dz in -5..5) {
            // a little uneven at the edge, so it isn't a perfect circle
            val d2 = dx * dx + dz * dz + (Noise.value(b.s.seed + 77, (site.x + dx) / 2.5, (site.z + dz) / 2.5) * 4).toInt() - 2
            if (d2 <= 11) pond += dx to dz else if (d2 <= 20) rim += dx to dz
        }
        if (pond.size < 20) return false
        val tops = HashMap<Pair<Int, Int>, Int>()
        var low = Int.MAX_VALUE
        for (c in pond + rim) {
            val g = b.dry(site.x + c.first, site.z + c.second) ?: return b.no("not dry")
            tops[c] = g
            if (c in pond) low = minOf(low, g)
        }
        for (c in pond) if (tops[c]!! > low + 1) return b.no("not level")
        for (c in rim) if (tops[c]!! < low || tops[c]!! > low + 2) return b.no("not level")
        val pondSet = pond.toHashSet()
        for (c in pond) {
            val x = site.x + c.first
            val z = site.z + c.second
            val g = tops[c]!!
            if (!b.canPut(BlockPos(x, g + 1, z))) return b.no("in the way")
            for (y in low + 1..g) b.ground(BlockPos(x, y, z), Blocks.AIR.defaultBlockState())
            b.ground(BlockPos(x, low, z), bs(Blocks.WATER))
            // deeper in the middle (only where it wasn't dug, so it's never more than two under the land)
            val deep = c.first * c.first + c.second * c.second <= 5 && g == low
            if (deep) b.ground(BlockPos(x, low - 1, z), bs(Blocks.WATER))
            val under = level.getBlockState(BlockPos(x, if (deep) low - 2 else low - 1, z))
            if (!BiomeDresser.isNatural(under) || !under.fluidState.isEmpty) return b.no("no bed")
        }
        // held in: the rim's ground at the water's level
        for (c in rim) {
            val st = level.getBlockState(BlockPos(site.x + c.first, low, site.z + c.second))
            if (!BiomeDresser.isNatural(st) || !st.fluidState.isEmpty) return b.no("rim")
        }
        // banks of the habitat's own ground by the water
        val bank = when (b.zone) {
            "poison" -> Blocks.MUD; "fire" -> Blocks.SMOOTH_BASALT; "rock", "dragon", "electric" -> Blocks.GRAVEL
            "ground" -> Blocks.SAND; "ice" -> Blocks.SNOW_BLOCK; "ghost" -> Blocks.PODZOL; else -> Blocks.CLAY
        }
        val r = Random(site.x * 31L + site.z)
        val shore = rim.filter { c -> tops[c] == low && HORIZONTAL.any { d -> (c.first + d.stepX to c.second + d.stepZ) in pondSet } }
        for (c in shore) if (r.nextInt(3) != 0) b.ground(BlockPos(site.x + c.first, low, site.z + c.second), bs(bank))
        // lily pads and reeds (not where it's too hot or cold for them)
        if (b.zone != "fire" && b.zone != "ice") {
            var pads = 0
            for (c in pond.shuffled(r)) {
                if (pads >= 3) break
                if (b.put(BlockPos(site.x + c.first, low + 1, site.z + c.second), bs(Blocks.LILY_PAD), optional = true)) pads++
            }
            var reeds = 0
            for (c in shore.shuffled(r)) {
                if (reeds >= 2) break
                val p = BlockPos(site.x + c.first, low, site.z + c.second)
                val gst = b.state(p)
                if (!gst.`is`(BlockTags.DIRT) && !gst.`is`(BlockTags.SAND)) continue // (what reeds grow on: not clay)
                if ((1..3).all { b.canPut(p.above(it)) }) { for (h in 1..3) b.put(p.above(h), bs(Blocks.SUGAR_CANE)); reeds++ }
            }
        }
        return b.ok
    }

    /**
     * A channel of lava winding over the level ground of the volcano's foot: it keeps to one height all the way, so
     * every block of it is held in by the ground on all sides; banks of basalt and blackstone, magma under it.
     */
    private fun lavaChannel(b: Build, site: Site, lights: Boolean): Boolean {
        if (lights) return false
        val g = b.dry(site.x, site.z) ?: return b.no("not dry")
        val rnd = Random(site.x * 31L + site.z * 17L)
        val cells = ArrayList<BlockPos>()
        val seen = HashSet<Long>()
        cells += BlockPos(site.x, g, site.z)
        seen += pack(site.x, site.z)
        var x = site.x
        var z = site.z
        var dir = site.dir
        /** A level cell held in all round (by the ground at its height), touching the channel only where it goes on from. */
        fun fits(nx: Int, nz: Int): Boolean {
            if (pack(nx, nz) in seen || b.dry(nx, nz) != g) return false
            for (d in HORIZONTAL) {
                val ox = nx + d.stepX
                val oz = nz + d.stepZ
                if (ox == x && oz == z) continue
                if (pack(ox, oz) in seen) return false
                val st = b.state(BlockPos(ox, g, oz))
                if (!BiomeDresser.isNatural(st) || !st.fluidState.isEmpty || !b.column(ox, oz)) return false
            }
            return true
        }
        while (cells.size < 22) {
            // on the way it was going, mostly; turning now and then
            val options = (listOf(dir, dir, dir, dir.clockWise, dir.counterClockWise)).shuffled(rnd).distinct()
            val next = options.firstOrNull { d -> fits(x + d.stepX, z + d.stepZ) } ?: break
            x += next.stepX; z += next.stepZ; dir = next
            cells += BlockPos(x, g, z)
            seen += pack(x, z)
        }
        if (cells.size < 10) return b.no("no level ground")
        if (!lavaHeld(b, cells)) return b.no("not held")
        for (c in cells) {
            b.ground(c.below(), bs(Blocks.MAGMA_BLOCK))
            b.ground(c, bs(Blocks.LAVA))
        }
        // its banks
        for (c in cells) for (d in HORIZONTAL) {
            val n = c.relative(d)
            if (pack(n.x, n.z) in seen || b.plan.containsKey(n.asLong())) continue
            b.ground(n, bs(if (rnd.nextInt(3) == 0) Blocks.BLACKSTONE else Blocks.BASALT))
        }
        b.spot(cells[cells.size / 2], "lava_pool")
        return b.ok && lavaSafe(b, cells)
    }

    /** Lava pools in the rock and steam vents (campfires sunk in the ground, smoking high). */
    private fun lavaField(b: Build, site: Site, lights: Boolean): Boolean {
        if (lights) return false
        val f = Frame(site.x, site.z, site.dir)
        val g = b.dry(site.x, site.z) ?: return false
        val pool = ArrayList<BlockPos>()
        for (a in 0..1) for (wi in 0..1) {
            val x = f.x(a, wi)
            val z = f.z(a, wi)
            if (b.dry(x, z) != g) return false
            pool += BlockPos(x, g, z)
        }
        val small = BlockPos(f.x(4, 2), g, f.z(4, 2))
        if (b.dry(small.x, small.z) != g) return false
        if (!lavaHeld(b, pool) || !lavaHeld(b, listOf(small))) return false
        for (p in pool) b.ground(p, bs(Blocks.LAVA))
        b.ground(small, bs(Blocks.LAVA))
        // vents: away from the lava
        var vents = 0
        for ((a, wi) in listOf(-5 to -2, 1 to -6, 9 to -2, -5 to 4)) {
            if (vents >= 2) break
            val x = f.x(a, wi)
            val z = f.z(a, wi)
            val vg = b.dry(x, z) ?: continue
            val p = BlockPos(x, vg, z)
            if (!b.canPut(p.above()) || !b.canPut(p.above(2))) continue
            val under = b.level.getBlockState(p.below())
            if (!BiomeDresser.isNatural(under) || !under.fluidState.isEmpty) continue
            b.ground(p, bs(Blocks.CAMPFIRE).setValue(BlockStateProperties.LIT, true).setValue(BlockStateProperties.SIGNAL_FIRE, true))
            b.ground(p.below(), bs(Blocks.HAY_BLOCK))
            b.spot(p, "steam_vent")
            vents++
        }
        if (vents < 2) return false
        b.spot(pool[0], "lava_pool")
        return b.ok && lavaSafe(b, pool + small)
    }

    /** A small pond frozen over, far from any warm light. */
    private fun frozenPond(b: Build, site: Site, lights: Boolean): Boolean {
        if (lights) return false
        val level = b.level
        val cells = ArrayList<Pair<Int, Int>>()
        val rim = ArrayList<Pair<Int, Int>>()
        for (dx in -3..3) for (dz in -3..3) {
            val d2 = dx * dx + dz * dz
            if (d2 <= 5) cells += dx to dz else if (d2 <= 10) rim += dx to dz
        }
        val tops = HashMap<Pair<Int, Int>, Int>()
        var low = Int.MAX_VALUE
        for (c in cells + rim) {
            val x = site.x + c.first
            val z = site.z + c.second
            val g = b.dry(x, z) ?: return false
            if (!b.ctx.cold(x, z)) return false
            tops[c] = g
            if (c in cells) low = minOf(low, g)
        }
        for (c in cells) if (tops[c]!! > low + 1) return false
        for (c in rim) if (tops[c]!! < low || tops[c]!! > low + 2) return false
        for (c in cells) {
            val x = site.x + c.first
            val z = site.z + c.second
            val g = tops[c]!!
            if (!b.canPut(BlockPos(x, g + 1, z))) return false
            for (y in low + 1..g) b.ground(BlockPos(x, y, z), Blocks.AIR.defaultBlockState())
            b.ground(BlockPos(x, low, z), bs(Blocks.ICE))
            val deep = c.first * c.first + c.second * c.second <= 2 && g == low
            if (deep) b.ground(BlockPos(x, low - 1, z), bs(Blocks.WATER))
            val under = level.getBlockState(BlockPos(x, if (deep) low - 2 else low - 1, z))
            if (!BiomeDresser.isNatural(under) || !under.fluidState.isEmpty) return false
        }
        b.spot(BlockPos(site.x + 1, low, site.z), "frozen_pond")
        return b.ok
    }

    /** A lane of blue ice to slide down, with curbs of packed ice. */
    private fun iceSlide(b: Build, site: Site, lights: Boolean): Boolean {
        if (lights) return false
        val f = Frame(site.x, site.z, site.dir)
        val g = b.dry(site.x, site.z) ?: return false
        for (a in 0..9) for (wi in 0..1) {
            if (b.dry(f.x(a, wi), f.z(a, wi)) != g) return false
            b.ground(BlockPos(f.x(a, wi), g, f.z(a, wi)), bs(Blocks.BLUE_ICE))
            if (!b.canPut(BlockPos(f.x(a, wi), g + 1, f.z(a, wi)))) return false
        }
        for (a in 0..9) for (wi in listOf(-1, 2)) {
            val cg = b.dry(f.x(a, wi), f.z(a, wi)) ?: return false
            if (abs(cg - g) > 1) return false
            b.put(BlockPos(f.x(a, wi), cg + 1, f.z(a, wi)), bs(Blocks.PACKED_ICE))
        }
        // a snowy step to start from
        for (wi in 0..1) {
            val sg = b.dry(f.x(-1, wi), f.z(-1, wi)) ?: return false
            if (sg != g) return false
            b.put(BlockPos(f.x(-1, wi), g + 1, f.z(-1, wi)), bs(Blocks.SNOW_BLOCK))
        }
        b.spot(BlockPos(f.x(1, 0), g, f.z(1, 0)), "ice_slide")
        return b.ok
    }

    /** Two ribs of a giant skeleton arching over a pair of nests (lights: lanterns hanging under the arch). */
    private fun boneArch(b: Build, site: Site, lights: Boolean): Boolean {
        val f = Frame(site.x, site.z, site.dir)
        var top = Int.MIN_VALUE
        var low = Int.MAX_VALUE
        val ground = HashMap<Pair<Int, Int>, Int>()
        for (a in -4..4) for (wi in -2..2) {
            val g = (if (lights) b.ctx.target(f.x(a, wi), f.z(a, wi)) else b.dry(f.x(a, wi), f.z(a, wi))) ?: return false
            ground[a to wi] = g
            top = maxOf(top, g)
            low = minOf(low, g)
        }
        if (top - low > 1) return false
        val y0 = top
        if (lights) {
            for (a in listOf(-1, 1)) for (wi in listOf(-2, 2)) {
                val p = BlockPos(f.x(a, wi), y0 + 5, f.z(a, wi))
                if (b.state(p.above()).`is`(Blocks.BONE_BLOCK)) b.put(p, lantern(hanging = true), optional = true)
            }
            return b.plan.isNotEmpty() && b.ok
        }
        val along = site.dir.axis
        val across = site.dir.clockWise.axis
        for (wi in listOf(-2, 2)) {
            for (a in listOf(-4, 4)) for (y in ground[a to wi]!! + 1..y0 + 5) b.put(BlockPos(f.x(a, wi), y, f.z(a, wi)), axis(Blocks.BONE_BLOCK, Direction.Axis.Y))
            for (a in listOf(-3, 3)) { b.put(BlockPos(f.x(a, wi), y0 + 5, f.z(a, wi)), axis(Blocks.BONE_BLOCK, along)); b.put(BlockPos(f.x(a, wi), y0 + 6, f.z(a, wi)), axis(Blocks.BONE_BLOCK, along)) }
            for (a in -2..2) b.put(BlockPos(f.x(a, wi), y0 + 6, f.z(a, wi)), axis(Blocks.BONE_BLOCK, along))
        }
        // the spine joining the ribs
        for (wi in -1..1) b.put(BlockPos(f.x(0, wi), y0 + 6, f.z(0, wi)), axis(Blocks.BONE_BLOCK, across))
        // nests: rings of hay round a hollow of coarse dirt
        for (c in listOf(-2, 2)) {
            for (a in c - 1..c + 1) for (wi in -1..1) {
                val g = ground[a to wi]!!
                if (a == c && wi == 0) { b.ground(BlockPos(f.x(a, wi), g, f.z(a, wi)), bs(Blocks.COARSE_DIRT)); continue }
                b.put(BlockPos(f.x(a, wi), g + 1, f.z(a, wi)), bs(Blocks.HAY_BLOCK))
            }
            b.spot(BlockPos(f.x(c, 0), ground[c to 0]!!, f.z(c, 0)), "dragon_nest")
        }
        return b.ok
    }

    /** A fenced graveyard: two rows of headstones with candles, mounds before them (lights: soul lanterns on its corners). */
    private fun graveyard(b: Build, site: Site, lights: Boolean): Boolean {
        val f = Frame(site.x, site.z, site.dir)
        val ground = HashMap<Pair<Int, Int>, Int>()
        var top = Int.MIN_VALUE
        var low = Int.MAX_VALUE
        for (a in -4..4) for (wi in -3..3) {
            val g = (if (lights) b.ctx.target(f.x(a, wi), f.z(a, wi)) else b.dry(f.x(a, wi), f.z(a, wi))) ?: return false
            ground[a to wi] = g
            top = maxOf(top, g); low = minOf(low, g)
        }
        if (top - low > 1) return false
        if (lights) {
            for (a in listOf(-4, 4)) for (wi in listOf(-3, 3)) {
                val p = BlockPos(f.x(a, wi), ground[a to wi]!! + 2, f.z(a, wi))
                if (b.state(p.below()).block is FenceBlock) b.put(p, lantern(soul = true), optional = true)
            }
            return b.plan.isNotEmpty() && b.ok
        }
        val r = Random(site.x * 7L + site.z)
        val fence = bs(wood(b).fence)
        for (a in -4..4) for (wi in -3..3) {
            if (abs(a) != 4 && abs(wi) != 3) continue
            if (a == -4 && wi == 0) continue // the way in
            b.put(BlockPos(f.x(a, wi), ground[a to wi]!! + 1, f.z(a, wi)), fence)
        }
        val mound = bs(if (b.look() == 3) Blocks.SOUL_SOIL else Blocks.COARSE_DIRT)
        for (a in listOf(-2, 0, 2)) for ((stone, front) in listOf(2 to 1, -2 to -1)) {
            val sp = BlockPos(f.x(a, stone), ground[a to stone]!! + 1, f.z(a, stone))
            b.put(sp, bs(r.pick(Blocks.CRACKED_STONE_BRICKS, Blocks.MOSSY_STONE_BRICKS, Blocks.STONE_BRICKS, Blocks.CHISELED_STONE_BRICKS)))
            b.put(sp.above(), candle(if (r.nextBoolean()) Blocks.CANDLE else Blocks.WHITE_CANDLE, 1 + r.nextInt(3)))
            b.ground(BlockPos(f.x(a, front), ground[a to front]!!, f.z(a, front)), mound)
        }
        for ((a, wi) in listOf(3 to 2, -3 to -2)) b.put(BlockPos(f.x(a, wi), ground[a to wi]!! + 1, f.z(a, wi)), bs(Blocks.COBWEB), optional = true)
        // incense burning by the way in
        b.put(BlockPos(f.x(-3, 1), ground[-3 to 1]!! + 1, f.z(-3, 1)), decor(DC.INCENSE_BURNER, candle(Blocks.WHITE_CANDLE, 2)), optional = true)
        b.spot(BlockPos(f.x(0, 2), ground[0 to 2]!! + 1, f.z(0, 2)), "graveyard")
        return b.ok
    }

    /** A boardwalk between two giant mushrooms (lights: shroomlights under the caps, lanterns on the posts). */
    private fun boardwalk(b: Build, site: Site, lights: Boolean): Boolean {
        val f = Frame(site.x, site.z, site.dir)
        val ground = HashMap<Pair<Int, Int>, Int>()
        for (a in 0..10) for (wi in -1..2) {
            val g = (if (lights) b.ctx.target(f.x(a, wi), f.z(a, wi)) else b.dry(f.x(a, wi), f.z(a, wi))) ?: return false
            ground[a to wi] = g
        }
        if (ground.values.max() - ground.values.min() > 1) return false
        val red = Triple(3, -4, Blocks.RED_MUSHROOM_BLOCK)
        val brown = Triple(8, 5, Blocks.BROWN_MUSHROOM_BLOCK)
        val posts = (0..10 step 3).flatMap { a -> listOf(a to -1, a to 2) }
        if (lights) {
            for ((a, wi, _) in listOf(red, brown)) {
                val g = b.ctx.target(f.x(a, wi), f.z(a, wi))
                val stem = (1..10).map { BlockPos(f.x(a, wi), g + it, f.z(a, wi)) }.lastOrNull { b.level.getBlockState(it).`is`(Blocks.MUSHROOM_STEM) } ?: continue
                for (d in HORIZONTAL.take(2)) b.put(stem.relative(d), bs(Blocks.SHROOMLIGHT), optional = true)
            }
            for ((a, wi) in posts) {
                val p = BlockPos(f.x(a, wi), ground[a to wi]!! + 2, f.z(a, wi))
                if (b.state(p.below()).block is FenceBlock) b.put(p, lantern(), optional = true)
            }
            return b.plan.isNotEmpty() && b.ok
        }
        val w = wood(b)
        for (a in 0..10) for (wi in 0..1) b.put(BlockPos(f.x(a, wi), ground[a to wi]!! + 1, f.z(a, wi)), bs(w.slab))
        for ((a, wi) in posts) b.put(BlockPos(f.x(a, wi), ground[a to wi]!! + 1, f.z(a, wi)), bs(w.fence))
        // the giant mushrooms (their caps keep off the path)
        b.minRoute = 1.5
        for ((a, wi, cap) in listOf(red, brown)) {
            val x = f.x(a, wi)
            val z = f.z(a, wi)
            val g = b.dry(x, z) ?: return false
            val h = 5
            for (y in 1..h) b.put(BlockPos(x, g + y, z), bs(Blocks.MUSHROOM_STEM))
            if (cap == Blocks.RED_MUSHROOM_BLOCK) {
                for (dx in -2..2) for (dz in -2..2) if (abs(dx) != 2 || abs(dz) != 2) b.put(BlockPos(x + dx, g + h + 1, z + dz), bs(cap))
                for (dx in -2..2) for (dz in -2..2) {
                    if (maxOf(abs(dx), abs(dz)) != 2 || abs(dx) == 2 && abs(dz) == 2) continue
                    b.put(BlockPos(x + dx, g + h, z + dz), bs(cap)); b.put(BlockPos(x + dx, g + h - 1, z + dz), bs(cap))
                }
            } else {
                for (dx in -3..3) for (dz in -3..3) {
                    if (abs(dx) == 3 && abs(dz) == 3) continue
                    b.put(BlockPos(x + dx, g + h + 1, z + dz), bs(cap))
                }
            }
        }
        b.spot(BlockPos(f.x(5, 0), ground[5 to 0]!! + 1, f.z(5, 0)), "boardwalk")
        return b.ok
    }

    /** A hedge garden with a tea table and four chairs (lights: rods of light along the hedge and over the way in). */
    private fun teaParty(b: Build, site: Site, lights: Boolean): Boolean {
        val f = Frame(site.x, site.z, site.dir)
        val ground = HashMap<Pair<Int, Int>, Int>()
        var top = Int.MIN_VALUE
        var low = Int.MAX_VALUE
        for (a in -3..3) for (wi in -3..3) {
            val g = (if (lights) b.ctx.target(f.x(a, wi), f.z(a, wi)) else b.dry(f.x(a, wi), f.z(a, wi))) ?: return false
            ground[a to wi] = g
            top = maxOf(top, g); low = minOf(low, g)
        }
        if (top - low > 1) return false
        val hedge = { r: Random -> if (b.look() == 0) leaves(Blocks.CHERRY_LEAVES) else leaves(if (r.nextInt(3) == 0) Blocks.FLOWERING_AZALEA_LEAVES else Blocks.AZALEA_LEAVES) }
        val r = Random(site.x * 5L + site.z)
        val ring = ArrayList<Pair<Int, Int>>()
        for (a in -3..3) for (wi in -3..3) if (abs(a) == 3 || abs(wi) == 3) ring += a to wi
        if (lights) {
            for ((i, c) in ring.withIndex()) {
                if (i % 3 != 0 || c.first == -3 && abs(c.second) <= 1) continue
                val p = BlockPos(f.x(c.first, c.second), ground[c]!! + 3, f.z(c.first, c.second))
                // little rods of light along the hedge (candles and lanterns can't stand on leaves)
                if (b.state(p.below()).`is`(BlockTags.LEAVES)) b.put(p, bs(Blocks.END_ROD).setValue(BlockStateProperties.FACING, Direction.UP), optional = true)
            }
            // (on top of the arch: hanging under it, it would block the way in at head height)
            val arch = BlockPos(f.x(-3, 0), ground[-3 to 0]!! + 4, f.z(-3, 0))
            if (b.state(arch.below()).`is`(BlockTags.LEAVES)) b.put(arch, bs(Blocks.END_ROD).setValue(BlockStateProperties.FACING, Direction.UP), optional = true)
            return b.plan.isNotEmpty() && b.ok
        }
        for (c in ring) {
            val g = ground[c]!!
            val gate = c.first == -3 && c.second == 0
            for (y in 1..2) if (!gate) b.put(BlockPos(f.x(c.first, c.second), g + y, f.z(c.first, c.second)), hedge(r))
        }
        // an arch of hedge over the way in (on level ground, so it rests on the hedge either side)
        if (ground[-3 to -1] != ground[-3 to 0] || ground[-3 to 1] != ground[-3 to 0]) return false
        for (wi in -1..1) b.put(BlockPos(f.x(-3, wi), ground[-3 to 0]!! + 3, f.z(-3, wi)), hedge(r))
        val w = wood(b)
        val table = BlockPos(f.x(0, 0), ground[0 to 0]!! + 1, f.z(0, 0))
        // with CobbleFurnies: a pink table and white chairs; otherwise a fence-post table with a cloth, and stair seats
        val cf = com.rickygamer28.sanctuary.compat.Furniture
        val cfTable = cf.state("pink_table")
        if (cfTable != null && cf.state("white_chair") != null) b.put(table, cfTable)
        else { b.put(table, bs(w.fence)); b.put(table.above(), bs(Blocks.WHITE_CARPET)) }
        val side = site.dir.clockWise
        for ((da, dw, back) in listOf(Triple(1, 0, site.dir), Triple(-1, 0, site.dir.opposite), Triple(0, 1, side), Triple(0, -1, side.opposite))) {
            val p = BlockPos(f.x(da, dw), ground[da to dw]!! + 1, f.z(da, dw))
            b.put(p, (if (cfTable != null) cf.state("white_chair", back.opposite) else null) ?: facing(w.stairs, back))
        }
        // planters of flowers in two corners of the garden
        for ((da, dw) in listOf(2 to 2, 2 to -2)) b.put(BlockPos(f.x(da, dw), ground[da to dw]!! + 1, f.z(da, dw)), decor(DC.POKE_PLANTER, bs(Blocks.POTTED_RED_TULIP)), optional = true)
        b.spot(table, "tea_party")
        return b.ok
    }

    /** Two pylons with cables between them; Electric types light their bulbs (lights: lanterns under the arms, bulbs for good). */
    private fun pylons(b: Build, site: Site, lights: Boolean): Boolean {
        val f = Frame(site.x, site.z, site.dir)
        val ga = (if (lights) b.ctx.target(f.x(0, 0), f.z(0, 0)) else b.dry(f.x(0, 0), f.z(0, 0))) ?: return false
        val gb = (if (lights) b.ctx.target(f.x(7, 0), f.z(7, 0)) else b.dry(f.x(7, 0), f.z(7, 0))) ?: return false
        if (abs(ga - gb) > 2) return false
        val arm = maxOf(ga, gb) + 7
        if (lights) {
            for (a in listOf(0, 7)) for (wi in listOf(-2, 2)) {
                val p = BlockPos(f.x(a, wi), arm - 1, f.z(a, wi))
                if (b.state(p.above()).`is`(Blocks.IRON_BARS)) b.put(p, lantern(hanging = true), optional = true)
            }
            return b.plan.isNotEmpty() && b.ok
        }
        b.minRoute = 1.5
        for ((a, g) in listOf(0 to ga, 7 to gb)) {
            val x = f.x(a, 0)
            val z = f.z(a, 0)
            b.put(BlockPos(x, g + 1, z), bs(Blocks.POLISHED_ANDESITE))
            for (y in g + 2..arm) b.put(BlockPos(x, y, z), bs(Blocks.IRON_BARS))
            for (wi in listOf(-2, -1, 1, 2)) b.put(BlockPos(f.x(a, wi), arm, f.z(a, wi)), bs(Blocks.IRON_BARS))
            b.put(BlockPos(x, arm + 1, z), bs(Blocks.WAXED_COPPER_BULB).setValue(BlockStateProperties.LIT, false))
            b.put(BlockPos(x, arm + 2, z), bs(Blocks.LIGHTNING_ROD).setValue(BlockStateProperties.FACING, Direction.UP))
            // nothing under the arms but air (room for the lanterns later)
            for (wi in listOf(-2, 2)) if (!b.canPut(BlockPos(f.x(a, wi), arm - 1, f.z(a, wi)))) return false
        }
        // the cables
        for (a in 1..6) for (wi in listOf(-2, 2)) b.put(BlockPos(f.x(a, wi), arm, f.z(a, wi)), axis(Blocks.CHAIN, site.dir.axis))
        b.spot(BlockPos(f.x(0, 0), ga + 1, f.z(0, 0)), "pylon")
        return b.ok
    }
}
