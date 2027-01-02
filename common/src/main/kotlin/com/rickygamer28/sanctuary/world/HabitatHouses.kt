package com.rickygamer28.sanctuary.world

import com.rickygamer28.sanctuary.world.HabitatUpgrades.Build
import com.rickygamer28.sanctuary.world.HabitatUpgrades.Feature
import com.rickygamer28.sanctuary.world.HabitatUpgrades.Frame
import com.rickygamer28.sanctuary.world.HabitatUpgrades.Site
import com.rickygamer28.sanctuary.world.HabitatUpgrades.Where
import com.rickygamer28.sanctuary.world.HabitatUpgrades.bs
import com.rickygamer28.sanctuary.world.HabitatUpgrades.leaves
import com.rickygamer28.sanctuary.world.HabitatUpgrades.lantern
import com.rickygamer28.sanctuary.world.HabitatUpgrades.candle
import net.minecraft.core.BlockPos
import net.minecraft.core.Direction
import net.minecraft.network.chat.Component
import net.minecraft.world.level.block.Block
import net.minecraft.world.level.block.Blocks
import net.minecraft.world.level.block.entity.SignBlockEntity
import net.minecraft.world.level.block.entity.SignText
import net.minecraft.world.level.block.state.BlockState
import net.minecraft.world.level.block.state.properties.AttachFace
import net.minecraft.world.level.block.state.properties.BellAttachType
import net.minecraft.world.level.block.state.properties.BlockStateProperties
import net.minecraft.world.level.block.state.properties.DoorHingeSide
import net.minecraft.world.level.block.state.properties.DoubleBlockHalf
import net.minecraft.world.level.block.state.properties.Half
import net.minecraft.world.level.block.state.properties.RailShape
import net.minecraft.world.level.block.state.properties.SlabType
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sqrt
import kotlin.random.Random

/**
 * The habitats' own buildings (with the Valley Heart's Blooming Valley, as the other features): a fisherman's hut and a
 * lighthouse by the lake, a woodcutter's cabin in the forest, a miners' camp in the mountain, igloos on the peak, a
 * chapel in the haunted woods, wind turbines on the plain's ridge… three or four to each habitat, each in the habitat's
 * own wood and stone, and an arch with a signpost where each habitat's route comes in.
 *
 * They're pieces like the rest ([HabitatUpgrades]): planned first and put up only if all of them fits, every block
 * remembered with what it replaced, checked now and then and taken away cleanly (and built again where it fits) when
 * a rebuild, a new look or a change of the land breaks one. The leftover check leaves their columns alone.
 */
internal object HabitatHouses {
    private const val W = HabitatUpgrades.W

    // ================================================================== what there is

    /** How a building shows on the maps. */
    class Title(val title: String, val icon: String, val color: Int, val tag: String)

    val TITLES: Map<String, Title> = mapOf(
        "fisher_hut" to Title("Fisherman's Hut", "hut", 0x4F8FC0, "FH"), "lighthouse" to Title("Lighthouse", "lighthouse", 0xE04848, "LH"),
        "shipwreck" to Title("Shipwreck", "ship", 0x6B5A3E, "SW"), "tide_pools" to Title("Tide Pools", "pools", 0x3FB5C8, "TP"),
        "woodcutter_cabin" to Title("Woodcutter's Cabin", "cabin", 0x8A5A2B, "WC"), "orchard" to Title("Orchard", "tree", 0x5BAA3A, "O"),
        "rope_bridge" to Title("Rope Bridge", "bridge", 0xA07A48, "RB"), "log_tunnel" to Title("Hollow Log", "log", 0x6E5030, "HL"),
        "miners_camp" to Title("Miners' Camp", "pick", 0x7D7D7D, "MC"), "stone_circle" to Title("Standing Stones", "stones", 0x9A9A9A, "SS"),
        "crystal_cave" to Title("Crystal Cave", "crystal", 0xA070E0, "CC"), "desert_camp" to Title("Desert Camp", "tent", 0xD9A860, "DC"),
        "excavation" to Title("Dig Site", "brush", 0xC8A050, "DS"), "ruined_columns" to Title("Ruined Columns", "column", 0xD8C890, "RC"),
        "dry_well" to Title("Old Well", "well", 0xB89860, "W"), "forge" to Title("Forge", "anvil", 0xE86A2A, "F"),
        "watchtower" to Title("Basalt Tower", "tower", 0x505058, "BT"), "magma_vents" to Title("Magma Vents", "vent", 0xF05A1A, "MV"),
        "igloos" to Title("Igloos", "igloo", 0xCFE8F8, "I"), "ice_fishing" to Title("Ice Fishing Huts", "hut", 0x8CC8E8, "IF"),
        "mountain_lodge" to Title("Mountain Lodge", "cabin", 0x7A5030, "ML"), "dragon_temple" to Title("Dragon Temple", "temple", 0x7050C0, "DT"),
        "dragon_skeleton" to Title("Dragon Skeleton", "skull", 0xE8E0C8, "DS"), "floating_rocks" to Title("Floating Rocks", "rocks", 0x8A70D0, "FR"),
        "chapel" to Title("Old Chapel", "chapel", 0x6A6A7A, "OC"), "witch_cottage" to Title("Witch's Cottage", "hat", 0x7A3FA0, "WC"),
        "crypt" to Title("Crypt", "crypt", 0x4A4A58, "C"), "lantern_trees" to Title("Lantern Trees", "lantern", 0x40C8D0, "LT"),
        "swamp_hut" to Title("Swamp Hut", "hut", 0x6A7A3A, "SH"), "bog_ruins" to Title("Bog Ruins", "column", 0x6A5A48, "BR"),
        "toxic_pools" to Title("Toxic Pools", "bubbles", 0x8AD040, "TP"), "gazebo" to Title("Gazebo", "gazebo", 0xF0A0C8, "G"),
        "mushroom_cottages" to Title("Mushroom Cottages", "mushroom", 0xE04040, "MC"), "fairy_ring" to Title("Fairy Ring", "ring", 0xF070D0, "FR"),
        "power_shed" to Title("Power Station", "bolt", 0xE8C820, "PS"), "wind_turbines" to Title("Wind Turbines", "turbine", 0xE8F0F0, "WT"),
        "lightning_tower" to Title("Lightning Tower", "rod", 0xF0D040, "LT"), "scrapyard" to Title("Scrapyard", "gear", 0xA07050, "SY"),
    )

    /** Each habitat's buildings (its rest spot by the route too). */
    private val BY_ZONE: Map<String, List<Feature>> by lazy {
        fun f(name: String, where: Where, build: (Build, Site, Boolean) -> Boolean) = Feature(name, where, false, build)
        val rest = f("rest_spot", Where.ROUTE, ::restSpot)
        mapOf(
            "water" to listOf(f("fisher_hut", Where.SHORE, ::fisherHut), f("lighthouse", Where.SHORE, ::lighthouse), f("shipwreck", Where.LAKE, ::shipwreck), f("tide_pools", Where.SHORE, ::tidePools)),
            "grass" to listOf(f("woodcutter_cabin", Where.LAND, ::woodcutterCabin), f("orchard", Where.LAND, ::orchard), f("rope_bridge", Where.LAND, ::ropeBridge), f("log_tunnel", Where.LAND, ::logTunnel)),
            "rock" to listOf(f("miners_camp", Where.LAND, ::minersCamp), f("stone_circle", Where.HILL, ::stoneCircle), f("crystal_cave", Where.LAND, ::crystalCave)),
            "ground" to listOf(f("desert_camp", Where.LAND, ::desertCamp), f("excavation", Where.LAND, ::excavation), f("ruined_columns", Where.LAND, ::ruinedColumns), f("dry_well", Where.LAND, ::dryWell)),
            "fire" to listOf(f("forge", Where.LAND, ::forge), f("watchtower", Where.LAND, ::watchtower), f("magma_vents", Where.LAND, ::magmaVents)),
            "ice" to listOf(f("igloos", Where.LAND, ::igloos), f("ice_fishing", Where.LAND, ::iceFishing), f("mountain_lodge", Where.LAND, ::mountainLodge)),
            "dragon" to listOf(f("dragon_temple", Where.LAND, ::dragonTemple), f("dragon_skeleton", Where.LAND, ::dragonSkeleton), f("floating_rocks", Where.LAND, ::floatingRocks)),
            "ghost" to listOf(f("chapel", Where.LAND, ::chapel), f("witch_cottage", Where.LAND, ::witchCottage), f("crypt", Where.LAND, ::crypt), f("lantern_trees", Where.LAND, ::lanternTrees)),
            "poison" to listOf(f("swamp_hut", Where.LAND, ::swampHut), f("bog_ruins", Where.LAND, ::bogRuins), f("toxic_pools", Where.LAND, ::toxicPools)),
            "fairy" to listOf(f("gazebo", Where.LAND, ::gazebo), f("mushroom_cottages", Where.LAND, ::mushroomCottages), f("fairy_ring", Where.LAND, ::fairyRing)),
            "electric" to listOf(f("power_shed", Where.LAND, ::powerShed), f("wind_turbines", Where.HILL, ::windTurbines), f("lightning_tower", Where.LAND, ::lightningTower), f("scrapyard", Where.LAND, ::scrapyard)),
        ).mapValues { it.value + rest }
    }

    fun features(zone: String): List<Feature> = BY_ZONE[zone].orEmpty()

    /** Every one of these buildings' names (the rest spot's too). */
    val NAMES: Set<String> by lazy { BY_ZONE.values.flatten().map { it.name }.toSet() }

    /** Every block these buildings are made of (so the builder's cleanup knows they belong to the valley). */
    val BLOCKS: Set<Block> = setOf(
        // (the pots of flowers on houses' window sills)
        Blocks.POTTED_POPPY, Blocks.POTTED_DANDELION, Blocks.POTTED_AZURE_BLUET, Blocks.POTTED_CORNFLOWER, Blocks.POTTED_FERN,
        Blocks.ACACIA_DOOR, Blocks.ACACIA_FENCE, Blocks.ACACIA_FENCE_GATE, Blocks.ACACIA_LEAVES, Blocks.ACACIA_LOG, Blocks.ACACIA_PLANKS,
        Blocks.ACACIA_SLAB, Blocks.ACACIA_STAIRS, Blocks.ACACIA_TRAPDOOR, Blocks.ACACIA_WALL_SIGN, Blocks.ALLIUM, Blocks.AMETHYST_BLOCK,
        Blocks.AMETHYST_CLUSTER, Blocks.ANDESITE, Blocks.ANVIL, Blocks.AZURE_BLUET, Blocks.BARREL, Blocks.BASALT, Blocks.BELL,
        Blocks.BIRCH_DOOR, Blocks.BIRCH_FENCE, Blocks.BIRCH_FENCE_GATE, Blocks.BIRCH_LEAVES, Blocks.BIRCH_LOG, Blocks.BIRCH_PLANKS,
        Blocks.BIRCH_SLAB, Blocks.BIRCH_STAIRS, Blocks.BIRCH_TRAPDOOR, Blocks.BIRCH_WALL_SIGN, Blocks.BLACKSTONE,
        Blocks.BLACK_STAINED_GLASS_PANE, Blocks.BLAST_FURNACE, Blocks.BLUE_ICE, Blocks.BONE_BLOCK, Blocks.BOOKSHELF, Blocks.BRAIN_CORAL,
        Blocks.BREWING_STAND, Blocks.BRICKS, Blocks.BROWN_CARPET, Blocks.BROWN_MUSHROOM, Blocks.BROWN_MUSHROOM_BLOCK, Blocks.CALCITE,
        Blocks.CAMPFIRE, Blocks.CARTOGRAPHY_TABLE, Blocks.CAULDRON, Blocks.CHAIN, Blocks.CHERRY_DOOR, Blocks.CHERRY_FENCE,
        Blocks.CHERRY_FENCE_GATE, Blocks.CHERRY_LEAVES, Blocks.CHERRY_LOG, Blocks.CHERRY_PLANKS, Blocks.CHERRY_SLAB, Blocks.CHERRY_STAIRS,
        Blocks.CHERRY_TRAPDOOR, Blocks.CHERRY_WALL_SIGN, Blocks.CHISELED_DEEPSLATE, Blocks.CHISELED_POLISHED_BLACKSTONE,
        Blocks.CHISELED_QUARTZ_BLOCK, Blocks.CHISELED_RED_SANDSTONE, Blocks.CHISELED_SANDSTONE, Blocks.CHISELED_STONE_BRICKS,
        Blocks.COAL_ORE, Blocks.COARSE_DIRT, Blocks.COBBLED_DEEPSLATE, Blocks.COBBLESTONE, Blocks.COBBLESTONE_WALL, Blocks.COBWEB,
        Blocks.COPPER_ORE, Blocks.CRACKED_DEEPSLATE_BRICKS, Blocks.CRACKED_POLISHED_BLACKSTONE_BRICKS, Blocks.CRACKED_STONE_BRICKS,
        Blocks.CRAFTING_TABLE, Blocks.CRIMSON_DOOR, Blocks.CRYING_OBSIDIAN, Blocks.CUT_RED_SANDSTONE, Blocks.CUT_RED_SANDSTONE_SLAB,
        Blocks.CUT_SANDSTONE, Blocks.CUT_SANDSTONE_SLAB, Blocks.DAMAGED_ANVIL, Blocks.DANDELION, Blocks.DARK_OAK_DOOR,
        Blocks.DARK_OAK_FENCE, Blocks.DARK_OAK_FENCE_GATE, Blocks.DARK_OAK_LEAVES, Blocks.DARK_OAK_LOG, Blocks.DARK_OAK_PLANKS,
        Blocks.DARK_OAK_SLAB, Blocks.DARK_OAK_STAIRS, Blocks.DARK_OAK_TRAPDOOR, Blocks.DARK_OAK_WALL_SIGN, Blocks.DARK_PRISMARINE,
        Blocks.DEAD_BUSH, Blocks.DEEPSLATE_BRICKS, Blocks.DEEPSLATE_BRICK_SLAB, Blocks.DEEPSLATE_BRICK_STAIRS, Blocks.DEEPSLATE_BRICK_WALL,
        Blocks.DEEPSLATE_TILES, Blocks.DIORITE_WALL, Blocks.DIRT_PATH, Blocks.DRAGON_WALL_HEAD, Blocks.END_ROD, Blocks.END_STONE_BRICKS,
        Blocks.END_STONE_BRICK_SLAB, Blocks.END_STONE_BRICK_STAIRS, Blocks.END_STONE_BRICK_WALL, Blocks.FERN, Blocks.FIRE_CORAL,
        Blocks.FLOWERING_AZALEA_LEAVES, Blocks.FURNACE, Blocks.GLASS, Blocks.GLASS_PANE, Blocks.GRAVEL, Blocks.GRAY_STAINED_GLASS_PANE,
        Blocks.GREEN_CARPET, Blocks.GRINDSTONE, Blocks.HAY_BLOCK, Blocks.HONEYCOMB_BLOCK, Blocks.HORN_CORAL, Blocks.IRON_BARS,
        Blocks.IRON_BLOCK, Blocks.IRON_DOOR, Blocks.IRON_ORE, Blocks.IRON_TRAPDOOR, Blocks.JACK_O_LANTERN, Blocks.JUNGLE_DOOR,
        Blocks.JUNGLE_FENCE, Blocks.JUNGLE_FENCE_GATE, Blocks.JUNGLE_LEAVES, Blocks.JUNGLE_LOG, Blocks.JUNGLE_PLANKS, Blocks.JUNGLE_SLAB,
        Blocks.JUNGLE_STAIRS, Blocks.JUNGLE_TRAPDOOR, Blocks.JUNGLE_WALL_SIGN, Blocks.LADDER, Blocks.LANTERN, Blocks.LAVA_CAULDRON,
        Blocks.LIGHTNING_ROD, Blocks.LIGHT_BLUE_CARPET, Blocks.LILY_PAD, Blocks.MAGMA_BLOCK, Blocks.MANGROVE_DOOR, Blocks.MANGROVE_FENCE,
        Blocks.MANGROVE_FENCE_GATE, Blocks.MANGROVE_LEAVES, Blocks.MANGROVE_LOG, Blocks.MANGROVE_PLANKS, Blocks.MANGROVE_SLAB,
        Blocks.MANGROVE_STAIRS, Blocks.MANGROVE_TRAPDOOR, Blocks.MANGROVE_WALL_SIGN, Blocks.MOSSY_COBBLESTONE, Blocks.MOSSY_STONE_BRICKS,
        Blocks.MOSS_BLOCK, Blocks.MOSS_CARPET, Blocks.MUD, Blocks.MUD_BRICKS, Blocks.MUD_BRICK_WALL, Blocks.MUSHROOM_STEM, Blocks.MYCELIUM,
        Blocks.OAK_DOOR, Blocks.OAK_FENCE, Blocks.OAK_FENCE_GATE, Blocks.OAK_LEAVES, Blocks.OAK_LOG, Blocks.OAK_PLANKS, Blocks.OAK_SLAB,
        Blocks.OAK_STAIRS, Blocks.OAK_TRAPDOOR, Blocks.OAK_WALL_SIGN, Blocks.ORANGE_CARPET, Blocks.ORANGE_WOOL, Blocks.OXEYE_DAISY,
        Blocks.PACKED_ICE, Blocks.PACKED_MUD, Blocks.PEARLESCENT_FROGLIGHT, Blocks.PINK_CARPET, Blocks.PINK_PETALS, Blocks.PINK_TULIP,
        Blocks.PODZOL, Blocks.POLISHED_ANDESITE, Blocks.POLISHED_BASALT, Blocks.POLISHED_BLACKSTONE, Blocks.POLISHED_BLACKSTONE_BRICKS,
        Blocks.POLISHED_BLACKSTONE_BRICK_SLAB, Blocks.POLISHED_BLACKSTONE_BRICK_STAIRS, Blocks.POLISHED_BLACKSTONE_BRICK_WALL,
        Blocks.POLISHED_BLACKSTONE_SLAB, Blocks.POLISHED_DEEPSLATE, Blocks.POLISHED_DEEPSLATE_SLAB, Blocks.POLISHED_DEEPSLATE_WALL,
        Blocks.POLISHED_DIORITE, Blocks.POLISHED_GRANITE, Blocks.POPPY, Blocks.POTTED_CACTUS, Blocks.POTTED_RED_MUSHROOM,
        Blocks.POTTED_RED_TULIP, Blocks.PRISMARINE_BRICKS, Blocks.PUMPKIN, Blocks.PURPLE_CANDLE, Blocks.PURPLE_STAINED_GLASS_PANE,
        Blocks.PURPUR_BLOCK, Blocks.PURPUR_PILLAR, Blocks.QUARTZ_BRICKS, Blocks.QUARTZ_PILLAR, Blocks.RAIL, Blocks.RED_CARPET,
        Blocks.RED_MUSHROOM, Blocks.RED_MUSHROOM_BLOCK, Blocks.RED_NETHER_BRICKS, Blocks.RED_NETHER_BRICK_SLAB, Blocks.RED_SAND,
        Blocks.RED_SANDSTONE, Blocks.RED_SANDSTONE_STAIRS, Blocks.RED_SANDSTONE_WALL, Blocks.RED_TERRACOTTA, Blocks.RED_WOOL, Blocks.SAND,
        Blocks.SANDSTONE, Blocks.SANDSTONE_STAIRS, Blocks.SANDSTONE_WALL, Blocks.SEA_LANTERN, Blocks.SEA_PICKLE, Blocks.SHORT_GRASS,
        Blocks.SMITHING_TABLE, Blocks.SMOOTH_BASALT, Blocks.SMOOTH_QUARTZ, Blocks.SMOOTH_RED_SANDSTONE, Blocks.SMOOTH_SANDSTONE,
        Blocks.SMOOTH_STONE, Blocks.SMOOTH_STONE_SLAB, Blocks.SNOW_BLOCK, Blocks.SOUL_CAMPFIRE, Blocks.SOUL_LANTERN, Blocks.SPRUCE_DOOR,
        Blocks.SPRUCE_FENCE, Blocks.SPRUCE_FENCE_GATE, Blocks.SPRUCE_LEAVES, Blocks.SPRUCE_LOG, Blocks.SPRUCE_PLANKS, Blocks.SPRUCE_SLAB,
        Blocks.SPRUCE_STAIRS, Blocks.SPRUCE_TRAPDOOR, Blocks.SPRUCE_WALL_SIGN, Blocks.STONE, Blocks.STONE_BRICKS, Blocks.STONE_BRICK_SLAB,
        Blocks.STONE_BRICK_STAIRS, Blocks.STONE_BRICK_WALL, Blocks.STRIPPED_ACACIA_LOG, Blocks.STRIPPED_BIRCH_LOG,
        Blocks.STRIPPED_CHERRY_LOG, Blocks.STRIPPED_DARK_OAK_LOG, Blocks.STRIPPED_JUNGLE_LOG, Blocks.STRIPPED_MANGROVE_LOG,
        Blocks.STRIPPED_OAK_LOG, Blocks.STRIPPED_SPRUCE_LOG, Blocks.SUSPICIOUS_GRAVEL, Blocks.SUSPICIOUS_SAND, Blocks.TUBE_CORAL,
        Blocks.TUFF, Blocks.VERDANT_FROGLIGHT, Blocks.WATER, Blocks.WATER_CAULDRON, Blocks.WAXED_CHISELED_COPPER,
        Blocks.WAXED_COPPER_BLOCK, Blocks.WAXED_COPPER_BULB, Blocks.WAXED_COPPER_DOOR, Blocks.WAXED_CUT_COPPER,
        Blocks.WAXED_CUT_COPPER_SLAB, Blocks.WAXED_CUT_COPPER_STAIRS, Blocks.WAXED_EXPOSED_CUT_COPPER, Blocks.WAXED_WEATHERED_COPPER,
        Blocks.WAXED_WEATHERED_CUT_COPPER, Blocks.WHITE_CANDLE, Blocks.WHITE_CARPET, Blocks.WHITE_CONCRETE, Blocks.WHITE_TERRACOTTA,
        Blocks.WHITE_WOOL, Blocks.YELLOW_CARPET,
    )

    /** In use in this valley (its owner can turn them off)? */
    fun on(s: com.rickygamer28.sanctuary.data.Sanctuary) = s.on("habitatbuildings")

    // ================================================================== a lot to build on

    /** A building's ground, in its own frame: [a] blocks ahead (towards [Site.dir]), [w] to the right. */
    class Lot(val b: Build, val site: Site) {
        val f = Frame(site.x, site.z, site.dir)
        val fwd: Direction = site.dir
        val back: Direction = fwd.opposite
        val right: Direction = fwd.clockWise
        val left: Direction = fwd.counterClockWise
        private val g = HashMap<Long, Int>()
        var top = Int.MIN_VALUE
        var low = Int.MAX_VALUE
        private fun k(a: Int, w: Int) = (a.toLong() shl 32) or (w.toLong() and 0xFFFFFFFFL)
        fun x(a: Int, w: Int) = f.x(a, w)
        fun z(a: Int, w: Int) = f.z(a, w)
        fun p(a: Int, w: Int, y: Int) = BlockPos(x(a, w), y, z(a, w))
        /** The ground's top at (a, w): as surveyed, or the land's planned height there. */
        fun g(a: Int, w: Int): Int = g[k(a, w)] ?: b.ctx.target(x(a, w), z(a, w))
        fun has(a: Int, w: Int) = g.containsKey(k(a, w))

        /**
         * The top of the finished ground at (x, z), at the land's planned height (under any snow, carpet of moss or
         * plant lying on it), or null: not finished, under water, a tree or a rock there. [low]: the ground may be level
         * with the water too (a beach), not only over it.
         */
        fun land(x: Int, z: Int, low: Boolean = false): Int? {
            if (!b.column(x, z)) return null
            val t = b.ctx.target(x, z)
            var top = b.level.getHeight(net.minecraft.world.level.levelgen.Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, x, z) - 1
            while (top > t) { val st = b.level.getBlockState(BlockPos(x, top, z)); if (st.isAir || !Build.isFree(st)) break; top-- }
            val st = b.level.getBlockState(BlockPos(x, top, z))
            if (!BiomeDresser.isNatural(st) || !st.fluidState.isEmpty) return null
            // (at the planned height, or a block over it where the land's dressed a little higher: never under it,
            // where what's put on it would be in the land's way)
            if (top < t || top > t + 1 || top < (if (low) W else W + 1)) return null
            return top
        }

        /** Why (x, z) is no good to build on (for the self-test's notes). */
        private fun why(x: Int, z: Int, shore: Boolean): String {
            if (!b.level.hasChunk(x shr 4, z shr 4)) return "unloaded"
            if (!b.column(x, z)) {
                val ctx = b.ctx
                val s = b.s
                val k = HabitatUpgrades.pack(x, z)
                val hit = ZoneLayout.locate(s, x, z)
                return "taken: " + when {
                    ctx.route(x, z) < b.minRoute -> "route"
                    hit == null || hit.zone != b.zone || hit.edgeDistance < 3 -> "edge"
                    Landmarks.near(s, x, z) -> "landmark"
                    Dens.covers(s, x, z) -> "den"
                    k in ctx.propCols -> "spot"
                    k in ctx.decorCols -> "decor"
                    k in ctx.berryCols -> "berry"
                    (-1..1).any { dx -> (-1..1).any { dz -> HabitatUpgrades.pack(x + dx, z + dz) in ctx.pieceCols } } -> "piece"
                    else -> "meadow or cave"
                }
            }
            if (shore) return "not shore"
            val t = b.ctx.target(x, z)
            var top = b.level.getHeight(net.minecraft.world.level.levelgen.Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, x, z) - 1
            while (top > t) { val st = b.level.getBlockState(BlockPos(x, top, z)); if (st.isAir || !Build.isFree(st)) break; top-- }
            val st = b.level.getBlockState(BlockPos(x, top, z))
            return when {
                !st.fluidState.isEmpty -> "water"
                !BiomeDresser.isNatural(st) -> "in the way"
                top < t -> "under plan"
                top > t + 1 -> "over plan"
                else -> "low"
            }
        }

        private fun at(x: Int, z: Int, shore: Boolean, low: Boolean) = if (shore) b.shore(x, z) else land(x, z, low)

        /**
         * Finished dry ground all over the rectangle, no more than [spread] blocks between its highest and lowest
         * ([shore]: the water's edge; [beach]: dry ground or a beach).
         */
        fun survey(a: IntRange, w: IntRange, spread: Int = 1, shore: Boolean = false, beach: Boolean = false): Boolean {
            var hi = Int.MIN_VALUE
            var lo = Int.MAX_VALUE
            // (the corners and the middle first: most spots fail there, before the rest is looked at)
            for ((aa, ww) in listOf(a.first to w.first, a.last to w.last, a.first to w.last, a.last to w.first, (a.first + a.last) / 2 to (w.first + w.last) / 2))
                if (at(x(aa, ww), z(aa, ww), shore, beach) == null) return b.no(why(x(aa, ww), z(aa, ww), shore))
            for (aa in a) for (ww in w) {
                val gy = at(x(aa, ww), z(aa, ww), shore, beach) ?: return b.no(why(x(aa, ww), z(aa, ww), shore))
                g[k(aa, ww)] = gy
                hi = max(hi, gy); lo = min(lo, gy)
            }
            top = max(top, hi); low = min(low, lo)
            if (hi - lo > spread) return b.no("uneven")
            return true
        }

        fun put(a: Int, w: Int, y: Int, st: BlockState, opt: Boolean = false) = b.put(p(a, w, y), st, opt)
        fun ground(a: Int, w: Int, y: Int, st: BlockState) = b.ground(p(a, w, y), st)
        fun spot(a: Int, w: Int, y: Int, kind: String) = b.spot(p(a, w, y), kind)
        fun state(a: Int, w: Int, y: Int): BlockState = b.state(p(a, w, y))
        /** Room for a block at (a, w, y)? */
        fun free(a: Int, w: Int, y: Int) = b.canPut(p(a, w, y))

        /** The ground's top block at (a, w) swapped for [st] (a path, a floor flush with the ground). */
        fun surface(a: Int, w: Int, st: BlockState) = ground(a, w, g(a, w), st)

        /**
         * A floor at [y]: flush with the ground where the ground's that high (its top block becomes the floor), on a
         * footing of [footing] where it's lower.
         */
        fun floor(a: IntRange, w: IntRange, y: Int, footing: BlockState?, st: (Int, Int) -> BlockState) {
            for (aa in a) for (ww in w) {
                // (no footing: it stands on something of its own, stilts, a walkway)
                if (footing == null) { put(aa, ww, y, st(aa, ww)); continue }
                val gy = g(aa, ww)
                if (gy > y) { b.no("floor under the ground"); return }
                if (gy == y) ground(aa, ww, y, st(aa, ww))
                else { for (yy in gy + 1 until y) put(aa, ww, yy, footing); put(aa, ww, y, st(aa, ww)) }
            }
        }

        /** A post from the ground up to [y] (a fence, a log): from the top of the ground at (a, w). */
        fun post(a: Int, w: Int, y: Int, st: BlockState, opt: Boolean = false) { for (yy in g(a, w) + 1..y) put(a, w, yy, st, opt) }

        /** Plants, snow and the like cleared out of (a, w, y) (inside a house). */
        fun clear(a: Int, w: Int, y: Int) {
            val p = p(a, w, y)
            if (!b.level.getBlockState(p).isAir && !b.plan.containsKey(p.asLong())) b.put(p, Blocks.AIR.defaultBlockState(), optional = true)
        }

        /** The side of a rectangle (a0..a1, w0..w1) that (a, w) is on, looking out. */
        fun outward(a: Int, w: Int, a0: Int, a1: Int, w0: Int, w1: Int): Direction = when {
            a == a0 -> back; a == a1 -> fwd; w == w0 -> left; else -> right
        }
    }

    // ------------------------------------------------------------------ block helpers

    private fun stairs(block: Block, facing: Direction, top: Boolean = false): BlockState =
        bs(block).setValue(BlockStateProperties.HORIZONTAL_FACING, facing).setValue(BlockStateProperties.HALF, if (top) Half.TOP else Half.BOTTOM)
    private fun slab(block: Block, top: Boolean = false): BlockState = bs(block).setValue(BlockStateProperties.SLAB_TYPE, if (top) SlabType.TOP else SlabType.BOTTOM)
    private fun log(block: Block, axis: Direction.Axis = Direction.Axis.Y): BlockState = bs(block).setValue(BlockStateProperties.AXIS, axis)
    private fun facing(block: Block, d: Direction): BlockState = bs(block).setValue(BlockStateProperties.HORIZONTAL_FACING, d)
    private fun facing6(block: Block, d: Direction): BlockState = bs(block).setValue(BlockStateProperties.FACING, d)
    private fun lit(block: Block, on: Boolean = true): BlockState = bs(block).setValue(BlockStateProperties.LIT, on)
    private fun campfire(soul: Boolean = false): BlockState = bs(if (soul) Blocks.SOUL_CAMPFIRE else Blocks.CAMPFIRE).setValue(BlockStateProperties.LIT, true)
    private fun wet(st: BlockState): BlockState = if (st.hasProperty(BlockStateProperties.WATERLOGGED)) st.setValue(BlockStateProperties.WATERLOGGED, true) else st
    private fun trapdoor(block: Block, facing: Direction, top: Boolean = false, open: Boolean = false): BlockState =
        bs(block).setValue(BlockStateProperties.HORIZONTAL_FACING, facing).setValue(BlockStateProperties.HALF, if (top) Half.TOP else Half.BOTTOM).setValue(BlockStateProperties.OPEN, open)
    /** A glass pane (or bars) joined along [axis], so it fills a window in a wall running that way. */
    private fun pane(block: Block, axis: Direction.Axis): BlockState {
        var st = bs(block)
        st = if (axis == Direction.Axis.X) st.setValue(BlockStateProperties.EAST, true).setValue(BlockStateProperties.WEST, true)
        else st.setValue(BlockStateProperties.NORTH, true).setValue(BlockStateProperties.SOUTH, true)
        return st
    }
    private fun <T> Random.pick(vararg l: T): T = l[nextInt(l.size)]
    private fun Random.chance(p: Double) = nextDouble() < p

    /** A door (both halves) at [p], shut, facing [facing] (into the house). */
    private fun door(b: Build, p: BlockPos, block: Block, facing: Direction, hinge: DoorHingeSide = DoorHingeSide.LEFT) {
        val st = bs(block).setValue(BlockStateProperties.HORIZONTAL_FACING, facing).setValue(BlockStateProperties.DOOR_HINGE, hinge).setValue(BlockStateProperties.OPEN, false)
        b.put(p, st.setValue(BlockStateProperties.DOUBLE_BLOCK_HALF, DoubleBlockHalf.LOWER))
        b.put(p.above(), st.setValue(BlockStateProperties.DOUBLE_BLOCK_HALF, DoubleBlockHalf.UPPER))
    }

    /** A wall sign at [p] facing [facing], its words put on once it's there. */
    private fun sign(b: Build, p: BlockPos, block: Block, facing: Direction, lines: List<String>, color: net.minecraft.world.item.DyeColor = net.minecraft.world.item.DyeColor.BLACK): Boolean {
        if (!b.put(p, facing(block, facing), optional = true)) return false
        b.after += { level ->
            (level.getBlockEntity(p) as? SignBlockEntity)?.let { be ->
                var text = SignText().setColor(color)
                lines.take(4).forEachIndexed { i, l -> text = text.setMessage(i, Component.literal(l)) }
                be.setText(text, true)
                be.setWaxed(true)
                be.setChanged()
                level.sendBlockUpdated(p, level.getBlockState(p), level.getBlockState(p), Block.UPDATE_CLIENTS)
            }
        }
        return true
    }

    // ------------------------------------------------------------------ the valley's own decorations

    private fun dec(r: com.rickygamer28.sanctuary.Reg<out Block>, plain: BlockState): BlockState = runCatching { r.get().defaultBlockState() }.getOrElse { plain }
    private fun decF(r: com.rickygamer28.sanctuary.Reg<out Block>, d: Direction, plain: BlockState): BlockState =
        runCatching { r.get().defaultBlockState().setValue(BlockStateProperties.HORIZONTAL_FACING, d) }.getOrElse { plain }
    private val DC = com.rickygamer28.sanctuary.registry.Decor
    private fun crate(berry: String) = dec(DC.BERRY_CRATES.getValue(berry), facing6(Blocks.BARREL, Direction.UP))
    private fun basket(d: Direction) = decF(DC.APRICORN_BASKET, d, facing6(Blocks.BARREL, Direction.UP))
    private fun planter() = dec(DC.POKE_PLANTER, bs(Blocks.POTTED_RED_TULIP))
    private fun incense() = dec(DC.INCENSE_BURNER, candle(Blocks.WHITE_CANDLE, 3))
    private fun cushion(d: Direction) = decF(DC.BALL_CUSHION, d, bs(Blocks.RED_CARPET))
    /** A piece of the valley's lamp post (its foot, or a length on it), or the timber's fence without it. */
    private fun lampPost(base: Boolean, t: Timber? = null, zone: String? = null): BlockState =
        runCatching { DC.lampPost(base, com.rickygamer28.sanctuary.block.PathStyle.of(zone)) }.getOrElse { bs(t?.fence ?: Blocks.SPRUCE_FENCE) }
    /** The light on a habitat's lamp post: a lantern (a soul lantern in the ghostly ones), as the routes' are there. */
    private fun habitatLamp(zone: String): BlockState = runCatching { DC.lampFor(com.rickygamer28.sanctuary.block.PathStyle.of(zone)) }.getOrElse { lantern() }
    private fun statue(type: String, d: Direction, plain: BlockState) = DC.statue(type)?.let { decF(it, d, plain) } ?: plain
    private fun banner(type: String, d: Direction): BlockState? = DC.banner(type)?.let { r -> runCatching { r.get().defaultBlockState().setValue(BlockStateProperties.HORIZONTAL_FACING, d) }.getOrNull() }
    /** An evolution stone's crystal growing out of a block, pointing [d] (an amethyst cluster if it isn't there). */
    private fun crystal(stone: String, d: Direction): BlockState =
        runCatching { DC.CRYSTALS.getValue(stone).get().defaultBlockState().setValue(BlockStateProperties.FACING, d) }.getOrElse { facing6(Blocks.AMETHYST_CLUSTER, d) }
    /** The habitat's type statue for its zone (the fairy glade's is the fairy type, and so on). */
    private fun zoneType(zone: String) = if (zone in DC.TYPES) zone else "rock"

    /** CobbleFurnies furniture when it's in use ([name], facing [facing]), else [plain]. */
    private fun furni(name: String, facing: Direction?, plain: BlockState): BlockState =
        com.rickygamer28.sanctuary.compat.Furniture.state(name, facing)?.takeIf { !com.rickygamer28.sanctuary.compat.Furniture.tall(it) } ?: plain
    private fun furniOn() = com.rickygamer28.sanctuary.compat.Furniture.on()

    // ------------------------------------------------------------------ woods

    /** Everything made of one wood. */
    class Timber(
        val name: String, val planks: Block, val slab: Block, val stairs: Block, val fence: Block, val gate: Block, val log: Block,
        val stripped: Block, val door: Block, val trapdoor: Block, val sign: Block, val leaves: Block,
    )

    private val TIMBERS: Map<Block, Timber> by lazy {
        listOf(
            Timber("oak", Blocks.OAK_PLANKS, Blocks.OAK_SLAB, Blocks.OAK_STAIRS, Blocks.OAK_FENCE, Blocks.OAK_FENCE_GATE, Blocks.OAK_LOG, Blocks.STRIPPED_OAK_LOG, Blocks.OAK_DOOR, Blocks.OAK_TRAPDOOR, Blocks.OAK_WALL_SIGN, Blocks.OAK_LEAVES),
            Timber("spruce", Blocks.SPRUCE_PLANKS, Blocks.SPRUCE_SLAB, Blocks.SPRUCE_STAIRS, Blocks.SPRUCE_FENCE, Blocks.SPRUCE_FENCE_GATE, Blocks.SPRUCE_LOG, Blocks.STRIPPED_SPRUCE_LOG, Blocks.SPRUCE_DOOR, Blocks.SPRUCE_TRAPDOOR, Blocks.SPRUCE_WALL_SIGN, Blocks.SPRUCE_LEAVES),
            Timber("birch", Blocks.BIRCH_PLANKS, Blocks.BIRCH_SLAB, Blocks.BIRCH_STAIRS, Blocks.BIRCH_FENCE, Blocks.BIRCH_FENCE_GATE, Blocks.BIRCH_LOG, Blocks.STRIPPED_BIRCH_LOG, Blocks.BIRCH_DOOR, Blocks.BIRCH_TRAPDOOR, Blocks.BIRCH_WALL_SIGN, Blocks.BIRCH_LEAVES),
            Timber("jungle", Blocks.JUNGLE_PLANKS, Blocks.JUNGLE_SLAB, Blocks.JUNGLE_STAIRS, Blocks.JUNGLE_FENCE, Blocks.JUNGLE_FENCE_GATE, Blocks.JUNGLE_LOG, Blocks.STRIPPED_JUNGLE_LOG, Blocks.JUNGLE_DOOR, Blocks.JUNGLE_TRAPDOOR, Blocks.JUNGLE_WALL_SIGN, Blocks.JUNGLE_LEAVES),
            Timber("dark_oak", Blocks.DARK_OAK_PLANKS, Blocks.DARK_OAK_SLAB, Blocks.DARK_OAK_STAIRS, Blocks.DARK_OAK_FENCE, Blocks.DARK_OAK_FENCE_GATE, Blocks.DARK_OAK_LOG, Blocks.STRIPPED_DARK_OAK_LOG, Blocks.DARK_OAK_DOOR, Blocks.DARK_OAK_TRAPDOOR, Blocks.DARK_OAK_WALL_SIGN, Blocks.DARK_OAK_LEAVES),
            Timber("mangrove", Blocks.MANGROVE_PLANKS, Blocks.MANGROVE_SLAB, Blocks.MANGROVE_STAIRS, Blocks.MANGROVE_FENCE, Blocks.MANGROVE_FENCE_GATE, Blocks.MANGROVE_LOG, Blocks.STRIPPED_MANGROVE_LOG, Blocks.MANGROVE_DOOR, Blocks.MANGROVE_TRAPDOOR, Blocks.MANGROVE_WALL_SIGN, Blocks.MANGROVE_LEAVES),
            Timber("cherry", Blocks.CHERRY_PLANKS, Blocks.CHERRY_SLAB, Blocks.CHERRY_STAIRS, Blocks.CHERRY_FENCE, Blocks.CHERRY_FENCE_GATE, Blocks.CHERRY_LOG, Blocks.STRIPPED_CHERRY_LOG, Blocks.CHERRY_DOOR, Blocks.CHERRY_TRAPDOOR, Blocks.CHERRY_WALL_SIGN, Blocks.CHERRY_LEAVES),
            Timber("acacia", Blocks.ACACIA_PLANKS, Blocks.ACACIA_SLAB, Blocks.ACACIA_STAIRS, Blocks.ACACIA_FENCE, Blocks.ACACIA_FENCE_GATE, Blocks.ACACIA_LOG, Blocks.STRIPPED_ACACIA_LOG, Blocks.ACACIA_DOOR, Blocks.ACACIA_TRAPDOOR, Blocks.ACACIA_WALL_SIGN, Blocks.ACACIA_LEAVES),
        ).associateBy { it.planks }
    }

    /** The habitat's own wood (by its look). */
    private fun timber(b: Build): Timber = TIMBERS[HabitatUpgrades.wood(b).planks] ?: TIMBERS.getValue(Blocks.SPRUCE_PLANKS)
    private fun timber(name: String): Timber = TIMBERS.values.first { it.name == name }

    // ------------------------------------------------------------------ a house

    /**
     * Walls round a0..a1 × w0..w1 (outer wall lines) on a floor at [y], [h] high, logs at the corners, a door at
     * ([da], [dw]) on one of the walls, windows here and there, and a gable roof of [roof] stairs with its ridge along
     * a ([alongA]) or along w. Returns the ridge's height.
     *
     * Dressed as a real house would be: a stone [plinth] along the foot of the walls, a timber frame ([frame]: a beam
     * along the top of each wall, posts in the middle of the long ones), sills under the windows with a pot of flowers
     * on some, a hood over the door and [steps] down from it wherever the ground outside is lower than the floor, and a
     * smoking [chimney] on a gable end.
     */
    private fun house(
        l: Lot, a0: Int, a1: Int, w0: Int, w1: Int, y: Int, h: Int, t: Timber,
        wall: (Int, Int, Int) -> BlockState, corner: BlockState, floor: BlockState, footing: BlockState?,
        roof: Block, gable: BlockState, glass: Block, da: Int, dw: Int, alongA: Boolean, door: Block = t.door, windows: Boolean = true,
        ridgeSlab: Block = t.slab, plinth: BlockState? = bs(Blocks.COBBLESTONE), frame: Boolean = true, steps: Boolean = true, chimney: Boolean = false,
    ): Int {
        l.floor(a0..a1, w0..w1, y, footing) { a, w -> if (plinth != null && (a == a0 || a == a1 || w == w0 || w == w1)) plinth else floor }
        val outDoor = l.outward(da, dw, a0, a1, w0, w1)
        val r = Random(l.x(0, 0) * 53L + l.z(0, 0))
        val flowers = listOf(Blocks.POTTED_POPPY, Blocks.POTTED_DANDELION, Blocks.POTTED_AZURE_BLUET, Blocks.POTTED_RED_TULIP, Blocks.POTTED_CORNFLOWER, Blocks.POTTED_FERN)
        for (a in a0..a1) for (w in w0..w1) {
            val edge = a == a0 || a == a1 || w == w0 || w == w1
            if (!edge) { for (yy in y + 1..y + h + 1) l.clear(a, w, yy); continue }
            val cornerCell = (a == a0 || a == a1) && (w == w0 || w == w1)
            for (yy in y + 1..y + h) {
                if (a == da && w == dw && yy <= y + 2) continue
                if (cornerCell) { l.put(a, w, yy, corner); continue }
                // windows: at the middle height, every other block away from the corners and the door
                val alongWall = if (a == a0 || a == a1) w else a
                val lo = if (a == a0 || a == a1) w0 else a0
                val hi = if (a == a0 || a == a1) w1 else a1
                val win = windows && yy == y + 2 && h >= 3 && alongWall - lo >= 2 && hi - alongWall >= 2 && (alongWall - lo) % 2 == 0 &&
                    !(abs(a - da) + abs(w - dw) <= 1)
                val axis = if (a == a0 || a == a1) l.right.axis else l.fwd.axis
                // (the frame: a beam along the top, a post half way along a long wall)
                val mid = hi - lo >= 6 && alongWall - lo == (hi - lo) / 2 && !(abs(a - da) + abs(w - dw) <= 1)
                if (win && !mid) {
                    l.put(a, w, yy, pane(glass, axis))
                    // a sill under it outside, and now and then a pot of flowers on it
                    val (na, nw) = when (l.outward(a, w, a0, a1, w0, w1)) { l.back -> -1 to 0; l.fwd -> 1 to 0; l.left -> 0 to -1; else -> 0 to 1 }
                    if (l.has(a + na, w + nw) && l.g(a + na, w + nw) < y + 1 && l.free(a + na, w + nw, y + 1)) {
                        l.put(a + na, w + nw, y + 1, trapdoor(t.trapdoor, l.outward(a, w, a0, a1, w0, w1), top = true), opt = true)
                        if (r.nextInt(3) != 0 && l.free(a + na, w + nw, y + 2)) l.put(a + na, w + nw, y + 2, bs(flowers[r.nextInt(flowers.size)]), opt = true)
                    }
                }
                else if (frame && yy == y + h) l.put(a, w, yy, log(t.log, axis))
                else if (frame && mid) l.put(a, w, yy, corner)
                else l.put(a, w, yy, wall(a, w, yy))
            }
        }
        door(l.b, l.p(da, dw, y + 1), door, outDoor.opposite)
        // a worn step outside the door, a lamp on a post beside it, the habitat's banner the other side, a rug inside
        val (oa, ow) = when (outDoor) { l.back -> -1 to 0; l.fwd -> 1 to 0; l.left -> 0 to -1; else -> 0 to 1 }
        val (sa, sw) = if (oa != 0) 0 to 1 else 1 to 0
        if (l.has(da + oa, dw + ow) && l.g(da + oa, dw + ow) == y) l.surface(da + oa, dw + ow, bs(Blocks.DIRT_PATH))
        // steps down from the door where the ground outside is lower than the floor (each on something solid)
        if (steps) {
            var top = y
            for (k in 1..3) {
                val ca = da + oa * k; val cw = dw + ow * k
                if (!l.has(ca, cw)) break
                val gy = l.g(ca, cw)
                if (gy >= top) break
                if (!(gy + 1..top).all { l.free(ca, cw, it) }) break
                for (yy in gy + 1 until top) l.put(ca, cw, yy, plinth ?: bs(t.planks))
                l.put(ca, cw, top, stairs(t.stairs, outDoor.opposite))
                top--
            }
        }
        // a hood over the door
        if (h >= 3 && l.has(da + oa, dw + ow) && l.free(da + oa, dw + ow, y + 3)) l.put(da + oa, dw + ow, y + 3, slab(t.slab, top = true), opt = true)
        val pa = da + oa + sa * 2
        val pw = dw + ow + sw * 2
        if (l.has(pa, pw) && l.g(pa, pw) <= y && (1..3).all { l.free(pa, pw, l.g(pa, pw) + it) }) {
            val gp = l.g(pa, pw)
            l.put(pa, pw, gp + 1, lampPost(true, t, l.b.zone)); l.put(pa, pw, gp + 2, lampPost(false, t, l.b.zone))
            l.put(pa, pw, gp + 3, if (l.b.zone == "ghost" || l.b.zone == "poison") lantern(true) else habitatLamp(l.b.zone))
        }
        if (l.b.zone in DC.TYPES) {
            val ba = da + oa - sa
            val bw = dw + ow - sw
            if (l.has(ba, bw) && l.free(ba, bw, y + 2)) banner(l.b.zone, outDoor)?.let { l.put(ba, bw, y + 2, it, opt = true) }
        }
        val rug = bs(when (t.name) { "spruce", "dark_oak" -> Blocks.RED_CARPET; "cherry" -> Blocks.PINK_CARPET; "mangrove" -> Blocks.GREEN_CARPET; "birch" -> Blocks.LIGHT_BLUE_CARPET; else -> Blocks.BROWN_CARPET })
        val ra = (a0 + a1) / 2
        val rw = (w0 + w1) / 2
        for (a in ra - 1..ra + 1) for (w in rw..rw) if (a in a0 + 1 until a1 && w in w0 + 1 until w1) l.put(a, w, y + 1, rug, opt = true)
        // the roof
        val ridge = gableRoof(l, a0, a1, w0, w1, y + h + 1, roof, ridgeSlab, gable, alongA)
        // a chimney up the far gable end, smoke from it
        if (chimney) {
            val (ca, cw) = if (alongA) (a1 + 1) to ((w0 + w1) / 2 + 1) else ((a0 + a1) / 2 + 1) to (w1 + 1)
            if (l.has(ca, cw) && l.g(ca, cw) <= y) {
                for (yy in l.g(ca, cw) + 1..ridge + 1) l.put(ca, cw, yy, bs(if (yy > ridge - 1) Blocks.STONE_BRICKS else Blocks.COBBLESTONE))
                l.put(ca, cw, ridge + 2, campfire(), opt = true)
            }
        }
        // a lantern hanging in the middle
        val ca = (a0 + a1) / 2
        val cw = (w0 + w1) / 2
        // (right under the ridge, which holds it up)
        if (ridge - 1 > y + 2) l.put(ca, cw, ridge - 1, lantern(hanging = true), opt = true)
        return ridge
    }

    /**
     * A gable roof of [roof] stairs over a0..a1 × w0..w1 (the walls' outer lines), its lowest course at [rt] and
     * overhanging the walls by one; the ridge along a ([alongA]) or along w, the gables at its ends filled with
     * [gable]. Returns the ridge's height.
     */
    private fun gableRoof(l: Lot, a0: Int, a1: Int, w0: Int, w1: Int, rt: Int, roof: Block, ridgeSlab: Block, gable: BlockState, alongA: Boolean): Int {
        var ridge = rt
        if (alongA) {
            var k = 0
            while (true) {
                val lw = w0 - 1 + k
                val rw = w1 + 1 - k
                val yy = rt + k
                if (lw > rw) break
                for (a in a0 - 1..a1 + 1) {
                    if (lw == rw) l.put(a, lw, yy, slab(ridgeSlab))
                    else { l.put(a, lw, yy, stairs(roof, l.right)); l.put(a, rw, yy, stairs(roof, l.left)) }
                }
                // the gables
                for (a in listOf(a0, a1)) for (w in lw + 1 until rw) l.put(a, w, yy, gable)
                ridge = yy
                if (lw == rw || lw + 1 == rw) break
                k++
            }
        } else {
            var k = 0
            while (true) {
                val la = a0 - 1 + k
                val ra = a1 + 1 - k
                val yy = rt + k
                if (la > ra) break
                for (w in w0 - 1..w1 + 1) {
                    if (la == ra) l.put(la, w, yy, slab(ridgeSlab))
                    else { l.put(la, w, yy, stairs(roof, l.fwd)); l.put(ra, w, yy, stairs(roof, l.back)) }
                }
                for (w in listOf(w0, w1)) for (a in la + 1 until ra) l.put(a, w, yy, gable)
                ridge = yy
                if (la == ra || la + 1 == ra) break
                k++
            }
        }
        return ridge
    }

    // ================================================================== the lake

    /** A fisherman's hut on stilts over the water, a walk out to it from the shore and a little deck at the end. */
    private fun fisherHut(b: Build, site: Site, lights: Boolean): Boolean {
        val l = Lot(b, site)
        val t = timber(b)
        // (the floor just over the water: a step up from the shore, the deck a block above the lake)
        val y = W + 1
        // the shore where the walk starts, the lake under the hut and the deck
        if (!l.survey(-2..0, 0..0, spread = 2, shore = true)) return false
        for (a in 2..9) for (w in -2..2) if (b.ctx.target(l.x(a, w), l.z(a, w)) >= W || !b.column(l.x(a, w), l.z(a, w))) return b.no("no lake")
        if (l.top > y) return b.no("high shore")
        // (where the walk leaves the land, the shore no more than a step below it)
        if (l.has(-2, 0) && l.g(-2, 0) < y - 1) return b.no("low shore")
        // the stilts: down to the lake's floor
        for (a in listOf(2, 6)) for (w in listOf(-2, 2)) {
            val fl = lakeFloor(b, l.x(a, w), l.z(a, w)) ?: return b.no("no lake")
            for (yy in fl + 1..W) b.inWater(l.p(a, w, yy), log(t.log))
            for (yy in W + 1 until y) l.put(a, w, yy, log(t.log))
        }
        // the floor, the walk out to it and the deck
        for (a in 2..6) for (w in -2..2) l.put(a, w, y, bs(t.planks))
        // the walk: solid planks all the way from the shore, a step up onto it where the shore is lower, posts under it
        // where the ground dips away, and over the water a plank on the stilts' level
        for (a in -2..1) {
            val gy = l.g(a, 0).takeIf { l.has(a, 0) && b.ctx.target(l.x(a, 0), l.z(a, 0)) >= W }
            when {
                gy == null -> l.put(a, 0, y, bs(t.planks))
                gy > y -> return b.no("high shore")
                gy == y -> l.ground(a, 0, y, bs(t.planks))
                gy == y - 1 && a == -2 -> l.put(a, 0, y, stairs(t.stairs, l.fwd))
                else -> { for (yy in gy + 1 until y) l.put(a, 0, yy, log(t.log)); l.put(a, 0, y, bs(t.planks)) }
            }
        }
        for (a in 7..8) for (w in -1..1) l.put(a, w, y, slab(t.slab, top = true))
        for (w in -1..1) l.put(9, w, y, slab(t.slab, top = true))
        for (w in listOf(-1, 1)) l.put(9, w, y + 1, bs(t.fence))
        for (a in 7..8) for (w in listOf(-1, 1)) if (a == 8) l.put(a, w, y + 1, bs(t.fence))
        // the hut
        house(l, 2, 6, -2, 2, y, 3, t, { _, _, _ -> bs(t.planks) }, log(t.log), bs(t.planks), null,
            t.stairs, bs(t.planks), Blocks.GLASS_PANE, 2, 0, alongA = true, plinth = null, steps = false)
        // a barrel and a stool inside, a fishing rod rack (a fence with a tripwire hook) by the door
        l.put(5, -1, y + 1, crate("oran"), opt = true)
        l.put(5, 1, y + 1, furni("${furniWood(t)}_chair", l.left, stairs(t.stairs, l.right)), opt = true)
        l.put(1, 1, y + 1, bs(t.fence), opt = true)
        l.put(1, -1, y + 1, facing6(Blocks.BARREL, Direction.UP), opt = true)
        if (lights) l.put(9, -1, y + 2, lantern(), opt = true) else l.put(9, 1, y + 2, lantern(), opt = true)
        l.spot(8, 0, y + 1, "pier")
        return b.ok
    }

    /** The lake's floor at (x, z) with water over it up to the surface (whatever floats on it), or null. */
    private fun lakeFloor(b: Build, x: Int, z: Int): Int? {
        if (!b.column(x, z)) return null
        val t = b.ctx.target(x, z)
        if (t >= W) return null
        val st = b.level.getBlockState(BlockPos(x, t, z))
        if (!BiomeDresser.isNatural(st) || !st.fluidState.isEmpty) return null
        for (y in t + 1..W) if (!Build.isWater(b.level.getBlockState(BlockPos(x, y, z)))) return null
        return t
    }

    private fun furniWood(t: Timber): String = com.rickygamer28.sanctuary.compat.Furniture.wood(t.planks)

    /** A lighthouse on the shore: white and red, a gallery round the top and a lamp that's always lit. */
    private fun lighthouse(b: Build, site: Site, @Suppress("UNUSED_PARAMETER") lights: Boolean): Boolean {
        val l = Lot(b, site)
        // (on the land behind the shore, facing the lake)
        if (!l.survey(-7..-1, -3..3, spread = 2, beach = true)) return false
        val y = l.top
        val ca = -4
        fun ring(a: Int, w: Int, r: Double) = ((a - ca) * (a - ca) + w * w).let { it <= r * r && it > (r - 1) * (r - 1) }
        fun disc(a: Int, w: Int, r: Double) = (a - ca) * (a - ca) + w * w <= r * r
        // a base of stone
        l.floor(-7..-1, -3..3, y, bs(Blocks.STONE_BRICKS)) { a, w -> if (disc(a, w, 3.2)) bs(Blocks.STONE_BRICKS) else bs(Blocks.COBBLESTONE) }
        val h = 13
        for (yy in y + 1..y + h) for (a in -7..-1) for (w in -3..3) {
            if (!ring(a, w, 2.3)) { if (disc(a, w, 2.3)) l.clear(a, w, yy); continue }
            // the way in (towards the land)
            if (a == ca - 2 && w == 0 && yy <= y + 2) continue
            val band = ((yy - y - 1) / 3) % 2 == 1
            val window = (yy - y) % 4 == 2 && (a == ca + 2 && w == 0 || w == 2 && a == ca || w == -2 && a == ca) && yy > y + 3
            l.put(a, w, yy, if (window) bs(Blocks.GLASS) else bs(if (band) Blocks.RED_TERRACOTTA else Blocks.WHITE_TERRACOTTA))
        }
        door(b, l.p(ca - 2, 0, y + 1), Blocks.SPRUCE_DOOR, l.fwd)
        // a ladder up the inside, on the lake side
        for (yy in y + 1..y + h) l.put(ca + 1, 0, yy, facing(Blocks.LADDER, l.back))
        // the gallery: a floor round the top with a railing, and the lamp room
        val gy = y + h + 1
        for (a in ca - 3..ca + 3) for (w in -3..3) {
            if (!disc(a, w, 3.3)) continue
            if (a == ca + 1 && w == 0) { l.put(a, w, gy, facing(Blocks.LADDER, l.back)); continue }
            l.put(a, w, gy, slab(Blocks.STONE_BRICK_SLAB, top = true))
            if (!disc(a, w, 2.4)) l.put(a, w, gy + 1, bs(Blocks.IRON_BARS))
        }
        for (a in ca - 1..ca + 1) for (w in -1..1) {
            val mid = a == ca && w == 0
            for (yy in gy + 1..gy + 2) l.put(a, w, yy, if (mid) bs(Blocks.SEA_LANTERN) else if (a == ca + 1 && w == 0 && yy == gy + 1) Blocks.AIR.defaultBlockState() else bs(Blocks.GLASS))
        }
        // (the ladder comes up beside the lamp: a way out onto the gallery there)
        for (a in ca - 1..ca + 1) for (w in -1..1) l.put(a, w, gy + 3, slab(Blocks.RED_NETHER_BRICK_SLAB))
        l.put(ca, 0, gy + 3, bs(Blocks.RED_NETHER_BRICKS))
        l.put(ca, 0, gy + 4, facing6(Blocks.LIGHTNING_ROD, Direction.UP))
        l.spot(ca - 3, 0, y + 1, "lighthouse")
        return b.ok
    }

    /** An old wreck on the lake's floor, its mast broken off just over the water. */
    private fun shipwreck(b: Build, site: Site, @Suppress("UNUSED_PARAMETER") lights: Boolean): Boolean {
        val l = Lot(b, site)
        var deepest = Int.MAX_VALUE
        var shallowest = Int.MIN_VALUE
        val fl = HashMap<Pair<Int, Int>, Int>()
        for (a in -6..6) for (w in -3..3) {
            val f0 = lakeFloor(b, l.x(a, w), l.z(a, w)) ?: return b.no("no lake")
            fl[a to w] = f0
            deepest = min(deepest, f0); shallowest = max(shallowest, f0)
        }
        if (shallowest - deepest > 2) return b.no("uneven")
        val y = shallowest + 1
        // deep enough that its deck stays under the water
        if (W - y < 3) return b.no("shallow")
        val t = timber("dark_oak")
        val r = Random(site.x * 13L + site.z)
        fun hull(a: Int): Int = when { a >= 5 -> 0; a >= 3 -> 1; a <= -5 -> 1; else -> 2 }
        // sand heaped under it where the floor dips
        for (a in -5..6) for (w in -2..2) { if (abs(w) > hull(a)) continue; for (yy in fl[a to w]!! + 1 until y) b.inWater(l.p(a, w, yy), bs(Blocks.SAND)) }
        for (a in -5..6) {
            val hw = hull(a)
            for (w in -hw..hw) {
                // the keel and the bottom, rotted through here and there
                if (w == 0) b.inWater(l.p(a, w, y), log(t.log, l.fwd.axis))
                else if (!r.chance(0.15)) b.inWater(l.p(a, w, y), bs(t.planks))
            }
            // the sides
            for (w in listOf(-hw - 1, hw + 1)) {
                if (a == 6) continue
                for (yy in y + 1..y + 2) if (!(yy == y + 2 && r.chance(0.3))) b.inWater(l.p(a, w, yy), if (yy == y + 2) wet(slab(t.slab)) else bs(t.planks))
            }
        }
        // the bow and the stern
        b.inWater(l.p(6, 0, y + 1), log(t.log, l.fwd.axis)); b.inWater(l.p(6, 0, y + 2), wet(stairs(t.stairs, l.back)))
        for (w in -2..2) for (yy in y + 1..y + 3) if (!(w == 0 && yy == y + 2)) b.inWater(l.p(-6, w, yy), bs(t.planks))
        b.inWater(l.p(-6, 0, y + 2), wet(trapdoor(t.trapdoor, l.back, open = true)))
        // half a deck left, some barrels in the hold, the broken mast
        for (a in -5..-3) for (w in -2..2) if (abs(w) <= hull(a)) b.inWater(l.p(a, w, y + 3), wet(slab(t.slab, top = true)))
        b.inWater(l.p(-1, -1, y + 1), wet(facing6(Blocks.BARREL, l.back)))
        b.inWater(l.p(0, 1, y + 1), wet(facing6(Blocks.BARREL, Direction.UP)))
        b.inWater(l.p(2, 0, y + 1), bs(Blocks.SAND))
        for (yy in y + 1..W) b.inWater(l.p(1, 0, yy), log(t.log))
        l.put(1, 0, W + 1, log(t.log))
        // sea pickles glowing on it, seagrass round it
        for ((a, w) in listOf(-4 to 1, 3 to -1, 0 to 0)) if (y + (if (a == -4) 4 else 1) <= W) b.inWater(l.p(a, w, y + if (a == -4) 4 else 1), bs(Blocks.SEA_PICKLE).setValue(BlockStateProperties.PICKLES, 2 + r.nextInt(3)).setValue(BlockStateProperties.WATERLOGGED, true))
        l.spot(1, 0, W + 2, "shipwreck")
        return b.ok
    }

    /** Rock pools along the water's edge, with sea pickles and coral in them. */
    private fun tidePools(b: Build, site: Site, @Suppress("UNUSED_PARAMETER") lights: Boolean): Boolean {
        val l = Lot(b, site)
        if (!l.survey(-4..0, -4..4, spread = 2, beach = true)) return false
        val r = Random(site.x * 17L + site.z)
        // three pools, each dug a block into the ground, walled by rocks
        val pools = listOf(Triple(-2, -2, 1), Triple(-1, 2, 0), Triple(-3, 1, 0))
        val cells = HashSet<Pair<Int, Int>>()
        for ((pa, pw, size) in pools) for (a in pa - size..pa) for (w in pw..pw + size) cells += a to w
        for ((a, w) in cells) {
            val gy = l.g(a, w)
            // held in: the ground all round as high, or rocks
            for (d in listOf(0 to 1, 0 to -1, 1 to 0, -1 to 0)) {
                val n = (a + d.first) to (w + d.second)
                if (n in cells) continue
                if (!l.has(n.first, n.second) || l.g(n.first, n.second) < gy) return b.no("pool not held")
            }
            l.ground(a, w, gy, bs(Blocks.WATER))
        }
        for ((a, w) in cells) {
            val gy = l.g(a, w)
            val st = when (r.nextInt(4)) {
                0 -> bs(Blocks.SEA_PICKLE).setValue(BlockStateProperties.PICKLES, 1 + r.nextInt(3)).setValue(BlockStateProperties.WATERLOGGED, true)
                1 -> wet(bs(r.pick(Blocks.TUBE_CORAL, Blocks.BRAIN_CORAL, Blocks.HORN_CORAL, Blocks.FIRE_CORAL)))
                else -> null
            }
            if (st != null) b.plan[l.p(a, w, gy).asLong()] = st
        }
        // rocks round them
        for (a in -4..0) for (w in -4..4) {
            if ((a to w) in cells || !l.has(a, w)) continue
            val near = cells.any { abs(it.first - a) <= 1 && abs(it.second - w) <= 1 }
            if (near && r.chance(0.55)) l.put(a, w, l.g(a, w) + 1, HabitatUpgrades.lakeStone(b, r), opt = true)
        }
        val (sa, sw, _) = pools[0]
        l.spot(sa, sw, l.g(sa, sw), "rock_pool")
        return b.ok
    }

    // ================================================================== the forest

    /** A woodcutter's cabin: a log cabin with a porch, a woodpile and a chopping stump. */
    private fun woodcutterCabin(b: Build, site: Site, @Suppress("UNUSED_PARAMETER") lights: Boolean): Boolean {
        val l = Lot(b, site)
        if (!l.survey(-5..4, -3..6, spread = 2)) return false
        val t = timber(b)
        val y = l.top
        house(l, -2, 4, -3, 3, y, 3, t, { a, w, _ -> if (a == -2 || a == 4) log(t.log, l.right.axis) else log(t.log, l.fwd.axis) },
            log(t.stripped), bs(t.planks), bs(Blocks.COBBLESTONE), t.stairs, bs(t.planks), Blocks.GLASS_PANE, -2, 0, alongA = false, chimney = true)
        // the porch: a floor of slabs in front, two posts, a bench
        for (w in -2..2) { val gy = l.g(-3, w); if (gy < y) l.put(-3, w, y, slab(t.slab, top = true)) else l.ground(-3, w, y, bs(t.planks)) }
        l.put(-3, -2, y + 1, furni("${furniWood(t)}_chair", l.back, stairs(t.stairs, l.fwd)), opt = true)
        // the woodpile along the side, a chopping stump and chips round it
        for (a in -1..2) { l.put(a, 5, l.g(a, 5) + 1, log(t.log, l.fwd.axis)); if (a in 0..1) l.put(a, 5, l.g(a, 5) + 2, log(t.log, l.fwd.axis)) }
        l.put(-4, 5, l.g(-4, 5) + 1, log(t.log))
        for ((a, w) in listOf(-5 to 5, -4 to 4, -4 to 6, -3 to 5)) l.surface(a, w, bs(Blocks.COARSE_DIRT))
        // a fence round a little yard at the back
        for (a in -1..4) l.put(a, 6, l.g(a, 6) + 1, bs(t.fence), opt = true)
        // inside: a table, a chair, a barrel, a crafting table
        l.put(2, -2, y + 1, furni("${furniWood(t)}_table", null, bs(Blocks.CRAFTING_TABLE)), opt = true)
        l.put(1, -2, y + 1, furni("${furniWood(t)}_chair", l.fwd, stairs(t.stairs, l.back)), opt = true)
        l.put(3, 2, y + 1, crate("cheri"), opt = true)
        l.put(3, -2, y + 1, bs(Blocks.CRAFTING_TABLE), opt = true)
        l.put(0, 2, y + 1, cushion(l.left), opt = true)
        l.spot(-4, 5, l.g(-4, 5) + 2, "stump")
        return b.ok
    }

    /** An orchard of little fruit trees round a stone well, with a path between them. */
    private fun orchard(b: Build, site: Site, @Suppress("UNUSED_PARAMETER") lights: Boolean): Boolean {
        val l = Lot(b, site)
        if (!l.survey(-5..5, -5..5, spread = 2)) return false
        val r = Random(site.x * 19L + site.z)
        val t = timber("oak")
        // the well in the middle: a ring of stone round water, posts and a little roof
        val gy0 = l.g(0, 0)
        for (a in -1..1) for (w in -1..1) if (l.g(a, w) != gy0) return b.no("uneven")
        l.ground(0, 0, gy0, bs(Blocks.WATER)); l.ground(0, 0, gy0 - 1, bs(Blocks.WATER))
        for (a in -1..1) for (w in -1..1) if (a != 0 || w != 0) l.put(a, w, gy0 + 1, bs(Blocks.COBBLESTONE_WALL))
        for ((a, w) in listOf(-1 to -1, 1 to 1)) { l.put(a, w, gy0 + 2, bs(t.fence)); l.put(a, w, gy0 + 3, bs(t.fence)) }
        for (a in -1..1) for (w in -1..1) l.put(a, w, gy0 + 4, slab(Blocks.SPRUCE_SLAB))
        l.put(0, 0, gy0 + 3, bs(Blocks.CHAIN))
        l.put(0, 0, gy0 + 2, lantern(hanging = true))
        // paths out from the well
        for (i in 2..5) for ((a, w) in listOf(i to 0, -i to 0, 0 to i, 0 to -i)) l.surface(a, w, bs(Blocks.DIRT_PATH))
        // four fruit trees
        for ((ta, tw) in listOf(-3 to -3, 3 to 3, -3 to 3, 3 to -3)) {
            val gy = l.g(ta, tw)
            for (yy in gy + 1..gy + 3) l.put(ta, tw, yy, log(t.log))
            val crown = if (r.nextBoolean()) Blocks.FLOWERING_AZALEA_LEAVES else Blocks.OAK_LEAVES
            for (a in -2..2) for (w in -2..2) for (dy in 3..5) {
                val d = a * a + w * w + (dy - 4) * (dy - 4) * 2
                if (d > 5 || (a == 0 && w == 0 && dy == 3)) continue
                l.put(ta + a, tw + w, gy + dy, leaves(if (r.chance(0.25)) Blocks.FLOWERING_AZALEA_LEAVES else crown), opt = true)
            }
            // fruit fallen under it
            l.put(ta + 1, tw, l.g(ta + 1, tw) + 1, bs(r.pick(Blocks.POPPY, Blocks.DANDELION, Blocks.OXEYE_DAISY)), opt = true)
        }
        // a bench and a basket of apples (a barrel)
        l.put(-5, 1, l.g(-5, 1) + 1, basket(l.fwd), opt = true)
        l.put(-5, -1, l.g(-5, -1) + 1, crate("sitrus"), opt = true)
        l.put(1, 5, l.g(1, 5) + 1, basket(l.left), opt = true)
        l.put(1, -5, l.g(1, -5) + 1, stairs(t.stairs, l.left), opt = true)
        l.spot(3, 2, l.g(3, 2) + 1, "orchard")
        return b.ok
    }

    /** Two tree platforms with a rope bridge slung between them. */
    private fun ropeBridge(b: Build, site: Site, @Suppress("UNUSED_PARAMETER") lights: Boolean): Boolean {
        val l = Lot(b, site)
        if (!l.survey(-7..7, -2..2, spread = 2)) return false
        val t = timber(b)
        val r = Random(site.x * 23L + site.z)
        val ga = l.g(-5, 0)
        val gb = l.g(5, 0)
        val deck = max(ga, gb) + 5
        for ((ca, g0) in listOf(-5 to ga, 5 to gb)) {
            // the trunk, and a crown over the platform
            for (yy in g0 + 1..deck + 4) l.put(ca, 0, yy, log(t.log))
            for (a in -2..2) for (w in -2..2) for (dy in 3..6) {
                val d = a * a + w * w + (dy - 5) * (dy - 5)
                if (d > 6 || a == 0 && w == 0 && dy <= 4) continue
                l.put(ca + a, w, deck + dy, leaves(t.leaves), opt = true)
            }
            // the platform round it, with a railing, and a ladder up the trunk on the outer side
            val out = if (ca < 0) -1 else 1
            for (a in ca - 1..ca + 1) for (w in -1..1) if ((a != ca || w != 0) && (a != ca + out || w != 0)) l.put(a, w, deck, bs(t.planks))
            for (a in ca - 1..ca + 1) for (w in -1..1) {
                if (a == ca && w == 0) continue
                if (a == ca + out && w == 0) continue // the ladder comes up here
                if (a == ca - out && w == 0) continue // the bridge leaves from here
                l.put(a, w, deck + 1, bs(t.fence))
            }
            for (yy in l.g(ca + out, 0) + 1..deck) l.put(ca + out, 0, yy, facing(Blocks.LADDER, if (out < 0) l.back else l.fwd))
        }
        // the bridge: it sags a little in the middle
        for (a in -3..3) {
            // (a half block's sag in the middle: all at the deck's height, each plank joined to the next)
            val st = when (abs(a)) { 3 -> bs(t.planks); 2 -> slab(t.slab, top = true); else -> slab(t.slab) }
            l.put(a, 0, deck, st)
            // (the rails run level from platform to platform)
            for (w in listOf(-1, 1)) l.put(a, w, deck + 1, bs(t.fence))
        }
        if (r.nextBoolean()) l.put(-5, 1, deck + 1, lantern(), opt = true)
        l.spot(0, 0, deck, "rope_bridge")
        return b.ok
    }

    /** A giant fallen log, hollow right through, moss on its back. */
    private fun logTunnel(b: Build, site: Site, @Suppress("UNUSED_PARAMETER") lights: Boolean): Boolean {
        val l = Lot(b, site)
        if (!l.survey(-5..5, -3..3, spread = 2)) return false
        val t = timber(b)
        val r = Random(site.x * 29L + site.z)
        val y = l.top
        val axis = l.fwd.axis
        val bark = log(t.log, axis)
        for (a in -4..4) {
            // (round: a flat bottom three across, sides two high, a top three across)
            for (w in -1..1) { if (l.g(a, w) < y) l.put(a, w, y, bark) else l.ground(a, w, y, bark) }
            for (w in listOf(-2, 2)) { for (yy in l.g(a, w) + 1..y + 2) l.put(a, w, yy, bark) }
            for (w in -1..1) l.put(a, w, y + 3, bark)
            for (w in -1..1) for (yy in y + 1..y + 2) l.clear(a, w, yy)
            // moss over its back
            for (w in -1..1) if (r.chance(0.6)) l.put(a, w, y + 4, bs(Blocks.MOSS_CARPET), opt = true)
            for (w in listOf(-2, 2)) if (r.chance(0.35)) l.put(a, w, y + 3, bs(Blocks.MOSS_CARPET), opt = true)
        }
        // mushrooms and ferns by its ends
        for ((a, w) in listOf(-5 to -2, -5 to 2, 5 to -1, 5 to 2)) l.put(a, w, l.g(a, w) + 1, bs(r.pick(Blocks.FERN, Blocks.BROWN_MUSHROOM, Blocks.RED_MUSHROOM)), opt = true)
        l.spot(0, 0, y + 1, "log_tunnel")
        return b.ok
    }

    // ================================================================== the mountain

    /** A miners' camp: a timbered mine going into a mound of rock, rails out of it, a campfire and crates. */
    private fun minersCamp(b: Build, site: Site, @Suppress("UNUSED_PARAMETER") lights: Boolean): Boolean {
        val l = Lot(b, site)
        if (!l.survey(-6..6, -4..4, spread = 2)) return false
        val t = timber("spruce")
        val r = Random(site.x * 31L + site.z)
        val y = l.top
        fun height(a: Int, w: Int): Int = 5 - (if (abs(w) >= 3) 2 else if (abs(w) == 2) 1 else 0) - (if (a == 1 || a == 6) 1 else 0)
        fun tunnel(a: Int, w: Int, yy: Int) = a in 1..4 && abs(w) <= 1 && yy in y + 1..y + 3
        // the mound, the mine dug into it
        for (a in 1..6) for (w in -3..3) {
            val hh = height(a, w)
            for (yy in l.g(a, w) + 1..y + hh) {
                if (tunnel(a, w, yy)) continue
                val frame = (a == 1 || a == 3) && (abs(w) == 2 && yy <= y + 3 || abs(w) <= 2 && yy == y + 4)
                val ore = a == 5 && abs(w) <= 1 && yy <= y + 2
                l.put(a, w, yy, when {
                    frame && yy == y + 4 -> log(t.log, l.right.axis)
                    frame -> log(t.log)
                    ore -> if (r.chance(0.25)) dec(DC.fossil(r), bs(Blocks.STONE)) else bs(r.pick(Blocks.COAL_ORE, Blocks.IRON_ORE, Blocks.COPPER_ORE, Blocks.STONE))
                    else -> HabitatUpgrades.mountainStone(b, r)
                })
            }
            if (a in 1..4 && abs(w) <= 1) { if (l.g(a, w) < y) l.put(a, w, y, bs(Blocks.GRAVEL)); for (yy in y + 1..y + 3) l.clear(a, w, yy) }
        }
        l.put(2, 0, y + 3, lantern(hanging = true))
        // evolution stone crystals growing out of the mine's end
        l.put(4, -1, y + 2, crystal(r.pick("fire", "water", "thunder", "leaf"), l.back), opt = true)
        l.put(4, 1, y + 1, crystal(r.pick("fire", "water", "thunder", "leaf"), l.back), opt = true)
        // rails out of the mine (where the ground's level)
        val shape = if (l.fwd.axis == Direction.Axis.Z) RailShape.NORTH_SOUTH else RailShape.EAST_WEST
        for (a in -4..3) if (a >= 1 || l.g(a, 0) == y) l.put(a, 0, y + 1, bs(Blocks.RAIL).setValue(BlockStateProperties.RAIL_SHAPE, shape), opt = true)
        // crates, a campfire with log seats, a lantern post
        for ((a, w) in listOf(-1 to 3, -2 to 3, -1 to 4)) l.put(a, w, l.g(a, w) + 1, facing6(Blocks.BARREL, r.pick(Direction.UP, l.left)), opt = true)
        l.put(-1, 3, l.g(-1, 3) + 2, facing6(Blocks.BARREL, Direction.UP), opt = true)
        l.put(-4, -3, l.g(-4, -3) + 1, campfire())
        l.put(-4, -1, l.g(-4, -1) + 1, log(t.stripped, l.fwd.axis), opt = true)
        l.put(-6, -3, l.g(-6, -3) + 1, log(t.stripped, l.right.axis), opt = true)
        for (yy in 1..2) l.put(-2, -4, l.g(-2, -4) + yy, bs(t.fence))
        l.put(-2, -4, l.g(-2, -4) + 3, lantern())
        l.spot(4, 0, y + 1, "ore_pile")
        return b.ok
    }

    /** A ring of standing stones on a hilltop, lintels over the ones at the four sides, a flat altar stone inside. */
    private fun stoneCircle(b: Build, site: Site, @Suppress("UNUSED_PARAMETER") lights: Boolean): Boolean {
        val l = Lot(b, site)
        if (!l.survey(-5..5, -5..5, spread = 2)) return false
        val r = Random(site.x * 37L + site.z)
        fun stone() = bs(if (r.chance(0.3)) Blocks.MOSSY_COBBLESTONE else r.pick(Blocks.STONE, Blocks.ANDESITE, Blocks.STONE, Blocks.COBBLESTONE))
        // four pairs under lintels, at the sides
        for (d in 0..3) {
            val (a0, w0) = when (d) { 0 -> 4 to 0; 1 -> -4 to 0; 2 -> 0 to 4; else -> 0 to -4 }
            val pair = if (w0 == 0) listOf(a0 to -1, a0 to 1) else listOf(-1 to w0, 1 to w0)
            val tip = pair.maxOf { l.g(it.first, it.second) } + 3
            for ((a, w) in pair) for (yy in l.g(a, w) + 1..tip) l.put(a, w, yy, stone())
            val span = if (w0 == 0) (-1..1).map { a0 to it } else (-1..1).map { it to w0 }
            for ((a, w) in span) l.put(a, w, tip + 1, bs(Blocks.STONE))
        }
        // and a tall stone at each corner
        for ((a, w) in listOf(3 to 3, 3 to -3, -3 to 3, -3 to -3)) {
            val hh = 2 + r.nextInt(2)
            for (yy in l.g(a, w) + 1..l.g(a, w) + hh) l.put(a, w, yy, stone())
        }
        // the altar, and moss and coarse earth worn into the ground
        val g0 = l.g(0, 0)
        l.put(0, 0, g0 + 1, bs(Blocks.POLISHED_ANDESITE))
        l.put(0, 0, g0 + 2, slab(Blocks.SMOOTH_STONE_SLAB))
        for (a in -3..3) for (w in -3..3) if (a * a + w * w <= 9 && (a != 0 || w != 0) && r.chance(0.35)) l.surface(a, w, bs(r.pick(Blocks.MOSS_BLOCK, Blocks.COARSE_DIRT, Blocks.GRAVEL)))
        l.spot(0, 0, g0 + 1, "stone_circle")
        return b.ok
    }

    /** A little dome of rock with a cave inside, lined with amethyst, crystals growing from its walls. */
    private fun crystalCave(b: Build, site: Site, @Suppress("UNUSED_PARAMETER") lights: Boolean): Boolean {
        val l = Lot(b, site)
        if (!l.survey(-5..4, -4..4, spread = 2)) return false
        val r = Random(site.x * 41L + site.z)
        val y = l.top
        fun height(a: Int, w: Int): Int = (5.6 - sqrt((a * a + w * w).toDouble()) * 1.1).roundToInt()
        fun hollow(a: Int, w: Int, yy: Int) = abs(a) <= 1 && abs(w) <= 1 && yy in y + 1..y + 3
        fun way(a: Int, w: Int, yy: Int) = a in -4..-2 && w == 0 && yy in y + 1..y + 2
        fun open(a: Int, w: Int, yy: Int) = hollow(a, w, yy) || way(a, w, yy)
        for (a in -4..4) for (w in -4..4) {
            val hh = height(a, w)
            if (hh < 1) continue
            for (yy in l.g(a, w) + 1..y + hh) {
                if (open(a, w, yy)) continue
                val lining = listOf(0 to 1, 0 to -1, 1 to 0, -1 to 0).any { (da, dw) -> hollow(a + da, w + dw, yy) } || hollow(a, w, yy - 1)
                l.put(a, w, yy, if (lining) bs(if (r.chance(0.85)) Blocks.AMETHYST_BLOCK else Blocks.CALCITE)
                else bs(r.pick(Blocks.TUFF, Blocks.CALCITE, Blocks.STONE, Blocks.SMOOTH_BASALT)))
            }
        }
        // a floor of calcite inside, level with the way in
        for (a in -4..1) for (w in -1..1) {
            if (!(abs(a) <= 1 || w == 0)) continue
            if (l.g(a, w) < y) l.put(a, w, y, bs(Blocks.CALCITE)) else l.ground(a, w, y, bs(Blocks.CALCITE))
            for (yy in y + 1..y + 3) if (open(a, w, yy)) l.clear(a, w, yy)
        }
        // crystals from the ceiling and the back wall
        l.put(1, 1, y + 3, facing6(Blocks.AMETHYST_CLUSTER, Direction.DOWN))
        l.put(-1, -1, y + 3, facing6(Blocks.AMETHYST_CLUSTER, Direction.DOWN))
        l.put(1, -1, y + 1, crystal("thunder", Direction.UP))
        l.put(1, 1, y + 1, crystal("fire", Direction.UP))
        l.put(-1, 1, y + 2, crystal("water", l.left))
        l.put(-1, 1, y + 1, crystal("leaf", Direction.UP), opt = true)
        l.spot(0, 0, y + 1, "crystal")
        return b.ok
    }

    // ================================================================== the desert

    private class Sand(val block: Block, val cut: Block, val chiseled: Block, val smooth: Block, val slab: Block, val wall: Block, val stairs: Block, val loose: Block)

    private fun sand(b: Build): Sand = if (b.look() == 1)
        Sand(Blocks.RED_SANDSTONE, Blocks.CUT_RED_SANDSTONE, Blocks.CHISELED_RED_SANDSTONE, Blocks.SMOOTH_RED_SANDSTONE, Blocks.CUT_RED_SANDSTONE_SLAB, Blocks.RED_SANDSTONE_WALL, Blocks.RED_SANDSTONE_STAIRS, Blocks.RED_SAND)
    else Sand(Blocks.SANDSTONE, Blocks.CUT_SANDSTONE, Blocks.CHISELED_SANDSTONE, Blocks.SMOOTH_SANDSTONE, Blocks.CUT_SANDSTONE_SLAB, Blocks.SANDSTONE_WALL, Blocks.SANDSTONE_STAIRS, Blocks.SAND)

    /** A desert camp: two striped tents, a campfire with log seats and rugs, crates and a hitching post. */
    private fun desertCamp(b: Build, site: Site, @Suppress("UNUSED_PARAMETER") lights: Boolean): Boolean {
        val l = Lot(b, site)
        if (!l.survey(-6..4, -7..7, spread = 2)) return false
        val r = Random(site.x * 43L + site.z)
        val sd = sand(b)
        val y = l.top
        for ((cw, stripe) in listOf(-4 to Blocks.ORANGE_WOOL, 4 to Blocks.RED_WOOL)) {
            // a level floor under the tent
            l.floor(-1..3, cw - 2..cw + 2, y, bs(sd.loose)) { a, w -> l.state(a, w, l.g(a, w)).takeIf { l.g(a, w) == y } ?: bs(sd.loose) }
            for (a in -1..3) {
                val wool = bs(if (a % 2 == 0) Blocks.WHITE_WOOL else stripe)
                for (o in listOf(-2, 2)) l.put(a, cw + o, y + 1, wool)
                for (o in listOf(-1, 1)) l.put(a, cw + o, y + 2, wool)
                l.put(a, cw, y + 3, wool)
                for (o in -1..1) l.clear(a, cw + o, y + 1)
                l.clear(a, cw, y + 2)
                if (a == 3) { for (o in -1..1) l.put(a, cw + o, y + 1, wool); l.put(a, cw, y + 2, wool) }
                else for (o in -1..1) l.put(a, cw + o, y + 1, bs(if (o == 0) Blocks.RED_CARPET else Blocks.YELLOW_CARPET), opt = true)
            }
        }
        // the campfire between them, seats and rugs round it
        val g0 = l.g(-3, 0)
        l.put(-3, 0, g0 + 1, campfire())
        for ((a, w) in listOf(-3 to 2, -3 to -2)) l.put(a, w, l.g(a, w) + 1, log(Blocks.STRIPPED_ACACIA_LOG, l.fwd.axis), opt = true)
        l.put(-5, 0, l.g(-5, 0) + 1, log(Blocks.STRIPPED_ACACIA_LOG, l.right.axis), opt = true)
        for ((a, w) in listOf(-4 to 1, -2 to -1, -4 to -1, -2 to 1)) l.put(a, w, l.g(a, w) + 1, bs(r.pick(Blocks.RED_CARPET, Blocks.ORANGE_CARPET)), opt = true)
        // crates with a cactus on one, a hitching post
        l.put(2, 0, l.g(2, 0) + 1, crate("sitrus"), opt = true)
        l.put(1, 0, l.g(1, 0) + 1, crate("cheri"), opt = true)
        l.put(2, 1, l.g(2, 1) + 1, basket(l.back), opt = true)
        l.put(2, 0, l.g(2, 0) + 2, bs(Blocks.POTTED_CACTUS), opt = true)
        for (yy in 1..2) l.put(-6, 5, l.g(-6, 5) + yy, bs(Blocks.ACACIA_FENCE), opt = true)
        l.put(-6, 6, l.g(-6, 6) + 1, bs(Blocks.HAY_BLOCK), opt = true)
        l.spot(-3, 0, g0 + 1, "campfire")
        return b.ok
    }

    /** A dig site: a shallow pit with a fossil half uncovered, sand to brush, posts round it and the diggers' crates. */
    private fun excavation(b: Build, site: Site, @Suppress("UNUSED_PARAMETER") lights: Boolean): Boolean {
        val l = Lot(b, site)
        if (!l.survey(-5..5, -5..5, spread = 2)) return false
        val r = Random(site.x * 47L + site.z)
        val sd = sand(b)
        for (a in -3..3) for (w in -3..3) {
            val gy = l.g(a, w)
            // the fossil: a spine and ribs of bone in the dig's floor (flush with the ground: nothing dug out)
            val spine = w == 0 && abs(a) <= 2
            val rib = a % 2 == 0 && abs(a) <= 2 && abs(w) in 1..2
            l.ground(a, w, gy, when {
                spine -> log(Blocks.BONE_BLOCK, l.fwd.axis)
                rib -> log(Blocks.BONE_BLOCK, l.right.axis)
                r.chance(0.18) -> dec(DC.fossil(r), bs(Blocks.BONE_BLOCK))
                r.chance(0.04) -> dec(DC.OLD_AMBER, bs(Blocks.HONEYCOMB_BLOCK))
                r.chance(0.3) -> bs(Blocks.SUSPICIOUS_SAND)
                r.chance(0.3) -> bs(Blocks.SUSPICIOUS_GRAVEL)
                else -> bs(if (r.nextBoolean()) sd.loose else Blocks.GRAVEL)
            })
        }
        // a rib or two standing up out of it, a low rim of sandstone round it
        l.put(2, 2, l.g(2, 2) + 1, log(Blocks.BONE_BLOCK))
        l.put(-2, -2, l.g(-2, -2) + 1, log(Blocks.BONE_BLOCK))
        for (a in -4..4) for (w in -4..4) if ((abs(a) == 4 || abs(w) == 4) && !(abs(a) == 4 && abs(w) == 4) && (a + w) % 3 != 0) l.put(a, w, l.g(a, w) + 1, slab(sd.slab), opt = true)
        // posts round the pit
        for ((a, w) in listOf(-4 to -4, -4 to 4, 4 to -4, 4 to 4, -4 to 0, 4 to 0, 0 to -4, 0 to 4)) {
            l.put(a, w, l.g(a, w) + 1, bs(Blocks.SPRUCE_FENCE))
            if (abs(a) == 4 && abs(w) == 4) l.put(a, w, l.g(a, w) + 2, lantern())
        }
        // the diggers' crates and a table
        l.put(5, -2, l.g(5, -2) + 1, facing6(Blocks.BARREL, Direction.UP), opt = true)
        l.put(5, -3, l.g(5, -3) + 1, facing6(Blocks.BARREL, l.back), opt = true)
        l.put(5, 2, l.g(5, 2) + 1, bs(Blocks.CARTOGRAPHY_TABLE), opt = true)
        l.put(-5, 3, l.g(-5, 3) + 1, facing6(Blocks.BARREL, Direction.UP), opt = true)
        l.spot(0, 1, l.g(0, 1) + 1, "excavation")
        return b.ok
    }

    /** Columns of an old temple, some standing under a lintel, some broken, one fallen, on a worn stone floor. */
    private fun ruinedColumns(b: Build, site: Site, @Suppress("UNUSED_PARAMETER") lights: Boolean): Boolean {
        val l = Lot(b, site)
        if (!l.survey(-5..5, -4..4, spread = 2)) return false
        val r = Random(site.x * 53L + site.z)
        val sd = sand(b)
        // the floor, worn through here and there
        for (a in -4..4) for (w in -2..2) if (r.chance(0.7)) l.surface(a, w, bs(if ((a + w) % 2 == 0) sd.smooth else sd.cut))
        // two tall columns at the front under a lintel, broken ones behind
        val tall = l.g(-4, -3).coerceAtLeast(l.g(-4, 3)) + 5
        for (w in listOf(-3, 3)) {
            l.put(-4, w, l.g(-4, w) + 1, bs(sd.chiseled))
            for (yy in l.g(-4, w) + 2 until tall) l.put(-4, w, yy, bs(sd.smooth))
            l.put(-4, w, tall, bs(sd.chiseled))
        }
        for (w in -3..3) l.put(-4, w, tall + 1, if (abs(w) == 3) bs(sd.cut) else slab(sd.slab))
        for ((a, w) in listOf(-1 to -3, -1 to 3, 2 to -3, 2 to 3)) {
            val hh = 1 + r.nextInt(4)
            l.put(a, w, l.g(a, w) + 1, bs(sd.chiseled))
            for (yy in 2..hh) l.put(a, w, l.g(a, w) + yy, bs(sd.smooth))
            // (its broken top beside it)
            if (hh < 4) l.put(a + 1, w, l.g(a + 1, w) + 1, slab(sd.slab), opt = true)
        }
        // a fallen column along the middle
        for (a in 1..4) l.put(a, 0, l.g(a, 0) + 1, if (a == 4) bs(sd.chiseled) else bs(sd.smooth), opt = true)
        for ((a, w) in listOf(-2 to -2, 0 to 2, 3 to 4, -3 to 1)) l.put(a, w, l.g(a, w) + 1, bs(Blocks.DEAD_BUSH), opt = true)
        l.spot(-1, -3, l.g(-1, -3) + 1, "ancient_pillar")
        return b.ok
    }

    /** An old well of sandstone, dry now, under a little roof, crates and a cactus by it. */
    private fun dryWell(b: Build, site: Site, @Suppress("UNUSED_PARAMETER") lights: Boolean): Boolean {
        val l = Lot(b, site)
        if (!l.survey(-3..3, -3..3, spread = 2)) return false
        val sd = sand(b)
        val g0 = l.g(0, 0)
        for (a in -1..1) for (w in -1..1) if (l.g(a, w) != g0) return b.no("uneven")
        l.ground(0, 0, g0, bs(Blocks.MUD))
        for (a in -1..1) for (w in -1..1) {
            if (a == 0 && w == 0) continue
            l.put(a, w, g0 + 1, bs(if (abs(a) == 1 && abs(w) == 1) sd.chiseled else sd.cut))
        }
        for (w in listOf(-1, 1)) for (yy in g0 + 2..g0 + 3) l.put(0, w, yy, bs(Blocks.ACACIA_FENCE))
        for (a in -1..1) for (w in -1..1) l.put(a, w, g0 + 4, slab(sd.slab))
        l.put(0, 0, g0 + 3, bs(Blocks.CHAIN))
        l.put(0, 0, g0 + 2, lantern(hanging = true))
        l.put(2, 2, l.g(2, 2) + 1, facing6(Blocks.BARREL, Direction.UP), opt = true)
        l.put(2, 2, l.g(2, 2) + 2, bs(Blocks.POTTED_CACTUS), opt = true)
        l.put(-2, 2, l.g(-2, 2) + 1, bs(Blocks.DEAD_BUSH), opt = true)
        l.put(2, -2, l.g(2, -2) + 1, bs(Blocks.DEAD_BUSH), opt = true)
        l.spot(0, 0, g0 + 1, "dry_well")
        return b.ok
    }

    // ================================================================== the volcano

    /** An open forge: a blackstone floor under a roof on posts, a blast furnace, a lava basin, an anvil, a chimney. */
    private fun forge(b: Build, site: Site, @Suppress("UNUSED_PARAMETER") lights: Boolean): Boolean {
        val l = Lot(b, site)
        if (!l.survey(-4..4, -3..4, spread = 2)) return false
        val y = l.top
        l.floor(-3..3, -2..2, y, bs(Blocks.BLACKSTONE)) { a, w -> bs(if ((a + w) % 3 == 0) Blocks.POLISHED_BLACKSTONE_BRICKS else Blocks.POLISHED_BLACKSTONE) }
        for (a in -3..3) for (w in -2..2) for (yy in y + 1..y + 3) l.clear(a, w, yy)
        // posts, a back wall, the roof
        for (a in listOf(-3, 3)) for (w in listOf(-2, 2)) for (yy in y + 1..y + 3) l.put(a, w, yy, bs(Blocks.POLISHED_BLACKSTONE_BRICK_WALL))
        for (a in -2..2) for (yy in y + 1..y + 3) l.put(a, 2, yy, bs(if (yy == y + 2 && abs(a) == 1) Blocks.CHISELED_POLISHED_BLACKSTONE else Blocks.POLISHED_BLACKSTONE_BRICKS))
        for (a in -4..4) for (w in -3..3) l.put(a, w, y + 4, slab(Blocks.POLISHED_BLACKSTONE_SLAB))
        // the chimney behind, smoke from it
        for (yy in l.g(1, 3) + 1..y + 6) l.put(1, 3, yy, bs(Blocks.POLISHED_BLACKSTONE_BRICKS))
        l.put(1, 3, y + 7, campfire())
        // the smithy: along the back wall, and an anvil in front
        l.put(-2, 1, y + 1, bs(Blocks.SMITHING_TABLE))
        l.put(-1, 1, y + 1, lit(Blocks.BLAST_FURNACE).setValue(BlockStateProperties.HORIZONTAL_FACING, l.left))
        l.put(0, 1, y + 1, bs(Blocks.LAVA_CAULDRON))
        l.put(1, 1, y + 1, lit(Blocks.FURNACE).setValue(BlockStateProperties.HORIZONTAL_FACING, l.left))
        l.put(2, 1, y + 1, bs(Blocks.GRINDSTONE).setValue(BlockStateProperties.ATTACH_FACE, AttachFace.FLOOR).setValue(BlockStateProperties.HORIZONTAL_FACING, l.fwd))
        l.put(0, -1, y + 1, facing(Blocks.ANVIL, l.fwd))
        l.put(-3, 0, y + 1, facing6(Blocks.BARREL, Direction.UP), opt = true)
        l.put(0, 1, y + 3, lantern(hanging = true), opt = true)
        l.spot(0, -1, y + 1, "forge")
        return b.ok
    }

    /** A watchtower of basalt and blackstone, a ladder up inside, a fire burning on its top. */
    private fun watchtower(b: Build, site: Site, @Suppress("UNUSED_PARAMETER") lights: Boolean): Boolean {
        val l = Lot(b, site)
        if (!l.survey(-3..3, -3..3, spread = 2)) return false
        val r = Random(site.x * 59L + site.z)
        val y = l.top
        l.floor(-2..2, -2..2, y, bs(Blocks.BASALT)) { _, _ -> bs(Blocks.POLISHED_BLACKSTONE) }
        val h = 10
        for (a in -2..2) for (w in -2..2) for (yy in y + 1..y + h) {
            val edge = abs(a) == 2 || abs(w) == 2
            if (!edge) { l.clear(a, w, yy); continue }
            if (a == -2 && w == 0 && yy <= y + 2) continue
            val corner = abs(a) == 2 && abs(w) == 2
            val window = !corner && (a == 0 || w == 0) && (yy == y + 5 || yy == y + 8)
            l.put(a, w, yy, when {
                corner -> log(Blocks.POLISHED_BASALT)
                window -> pane(Blocks.IRON_BARS, if (abs(a) == 2) l.right.axis else l.fwd.axis)
                else -> bs(if (r.chance(0.2)) Blocks.CRACKED_POLISHED_BLACKSTONE_BRICKS else Blocks.POLISHED_BLACKSTONE_BRICKS)
            })
        }
        door(b, l.p(-2, 0, y + 1), Blocks.CRIMSON_DOOR, l.fwd)
        for (yy in y + 1..y + h + 1) l.put(1, 0, yy, facing(Blocks.LADDER, l.back))
        // the top: a floor, battlements, the fire
        for (a in -2..2) for (w in -2..2) if (a != 1 || w != 0) l.put(a, w, y + h + 1, slab(Blocks.POLISHED_BLACKSTONE_SLAB, top = true))
        for (a in -2..2) for (w in -2..2) if ((abs(a) == 2 || abs(w) == 2) && (a + w) % 2 == 0) l.put(a, w, y + h + 2, bs(Blocks.POLISHED_BLACKSTONE_BRICK_WALL))
        l.put(-1, 0, y + h + 2, campfire())
        l.spot(-3, 0, l.g(-3, 0) + 1, "watchtower")
        return b.ok
    }

    /** A field of steaming vents: each a hole with a smouldering fire in it, basalt round it, magma in the ground. */
    private fun magmaVents(b: Build, site: Site, @Suppress("UNUSED_PARAMETER") lights: Boolean): Boolean {
        val l = Lot(b, site)
        if (!l.survey(-5..5, -5..5, spread = 2)) return false
        val r = Random(site.x * 61L + site.z)
        val vents = listOf(0 to 0, 3 to 2, -3 to 3, 2 to -3, -3 to -2)
        // the ground round them: basalt, blackstone and magma
        for (a in -5..5) for (w in -5..5) {
            val d = vents.minOf { (va, vw) -> abs(va - a) + abs(vw - w) }
            if (d == 0 || d > 2 || r.chance(0.35)) continue
            l.surface(a, w, bs(if (d == 1 && r.chance(0.4)) Blocks.MAGMA_BLOCK else r.pick(Blocks.BASALT, Blocks.BLACKSTONE, Blocks.SMOOTH_BASALT)))
        }
        for ((va, vw) in vents) {
            val gy = l.g(va, vw)
            l.ground(va, vw, gy, campfire())
            for ((da, dw) in listOf(0 to 1, 0 to -1, 1 to 0, -1 to 0)) {
                val a = va + da
                val w = vw + dw
                if (!l.has(a, w)) continue
                val hh = if (r.chance(0.3)) 2 else 1
                for (yy in l.g(a, w) + 1..l.g(a, w) + hh) l.put(a, w, yy, log(Blocks.BASALT), opt = true)
            }
        }
        l.spot(0, 0, l.g(0, 0), "steam_vent")
        return b.ok
    }

    // ================================================================== the snowy peak

    /** An igloo of [r] round the middle ([ca], [cw]): a dome of snow, a tunnel in, a window of ice, a lantern inside. */
    private fun igloo(l: Lot, ca: Int, cw: Int, r: Int, y: Int): Boolean {
        val b = l.b
        fun d(a: Int, w: Int) = sqrt(((a - ca) * (a - ca) + (w - cw) * (w - cw)).toDouble())
        l.floor(ca - r..ca + r, cw - r..cw + r, y, bs(Blocks.SNOW_BLOCK)) { _, _ -> bs(Blocks.SNOW_BLOCK) }
        for (a in ca - r..ca + r) for (w in cw - r..cw + r) {
            val dd = d(a, w)
            if (dd > r + 0.5) continue
            for (yy in y + 1..y + 4) {
                val shell = when (yy - y) {
                    1, 2 -> dd > r - 0.5
                    3 -> dd > r - 1.5 && dd <= r
                    else -> dd <= r - 1.5
                }
                val inside = when (yy - y) { 1, 2 -> dd <= r - 0.5; 3 -> dd <= r - 1.5; else -> false }
                // the way in (at the back)
                if (a == ca - r && w == cw && yy <= y + 2) continue
                if (shell) l.put(a, w, yy, if (yy == y + 2 && w == cw + r - 0 && a == ca) bs(Blocks.PACKED_ICE) else bs(Blocks.SNOW_BLOCK))
                else if (inside) l.clear(a, w, yy)
            }
        }
        // the tunnel
        for (a in ca - r - 2..ca - r - 1) {
            if (l.g(a, cw) > y) return b.no("tunnel in the ground")
            for (w in cw - 1..cw + 1) {
                for (yy in l.g(a, w) + 1..y) l.put(a, w, yy, bs(Blocks.SNOW_BLOCK))
                for (yy in y + 1..y + 2) if (w != cw) l.put(a, w, yy, bs(Blocks.SNOW_BLOCK)) else l.clear(a, w, yy)
                l.put(a, w, y + 3, bs(Blocks.SNOW_BLOCK))
            }
        }
        // inside: a rug, a lantern, a barrel
        for (a in ca - r + 1..ca + r - 1) for (w in cw - r + 1..cw + r - 1) if (d(a, w) <= r - 1.0) l.put(a, w, y + 1, bs(Blocks.WHITE_CARPET), opt = true)
        l.put(ca + r - 1, cw, y + 1, lantern(), opt = true)
        if (r >= 3) { l.put(ca + 1, cw - r + 1, y + 1, crate("oran"), opt = true); l.put(ca - 1, cw + 1, y + 1, cushion(l.back), opt = true) }
        return b.ok
    }

    /** Two igloos, a big one and a little one. */
    private fun igloos(b: Build, site: Site, @Suppress("UNUSED_PARAMETER") lights: Boolean): Boolean {
        val l = Lot(b, site)
        if (!l.survey(-6..4, -8..7, spread = 2)) return false
        val y = l.top
        if (!igloo(l, 0, -4, 3, y) || !igloo(l, 1, 4, 2, y)) return false
        l.spot(0, -4, y + 1, "igloo")
        return b.ok
    }

    /** Ice fishing: a sheet of packed ice with holes in it, two little shacks over holes, a stool by the open one. */
    private fun iceFishing(b: Build, site: Site, @Suppress("UNUSED_PARAMETER") lights: Boolean): Boolean {
        val l = Lot(b, site)
        if (!l.survey(-5..5, -5..5, spread = 2)) return false
        val r = Random(site.x * 67L + site.z)
        val t = timber("spruce")
        val holes = listOf(-3 to -2, 3 to 2, 0 to 0)
        for (a in -4..4) for (w in -4..4) if (a * a + w * w <= 18) l.surface(a, w, bs(if (r.chance(0.15)) Blocks.BLUE_ICE else Blocks.PACKED_ICE))
        for ((ha, hw) in holes) {
            val gy = l.g(ha, hw)
            for ((da, dw) in listOf(0 to 1, 0 to -1, 1 to 0, -1 to 0)) if (l.g(ha + da, hw + dw) < gy) return b.no("hole not held")
            l.ground(ha, hw, gy, bs(Blocks.WATER))
        }
        // the shacks: over the first two holes, open towards the middle
        for ((ha, hw) in holes.take(2)) {
            val gy = l.g(ha, hw)
            val openA = if (ha < 0) 1 else -1
            for (a in ha - 1..ha + 1) for (w in hw - 1..hw + 1) {
                if (a == ha && w == hw) { for (yy in gy + 1..gy + 2) l.clear(a, w, yy); continue }
                for (yy in l.g(a, w) + 1..gy + 2) {
                    if (a == ha + openA && w == hw) continue
                    l.put(a, w, yy, if (abs(a - ha) == 1 && abs(w - hw) == 1) log(t.log) else bs(t.planks))
                }
                l.put(a, w, gy + 3, slab(t.slab))
            }
            l.put(ha, hw, gy + 3, slab(t.slab))
        }
        // the open hole: a stool and a barrel of the catch
        l.put(0, 1, l.g(0, 1) + 1, stairs(t.stairs, l.right), opt = true)
        l.put(1, 0, l.g(1, 0) + 1, crate("oran"), opt = true)
        l.spot(0, 1, l.g(0, 1) + 1, "fishing_hole")
        return b.ok
    }

    /** A mountain lodge: a log house on a stone footing, a porch with benches, a fireplace and a smoking chimney. */
    private fun mountainLodge(b: Build, site: Site, @Suppress("UNUSED_PARAMETER") lights: Boolean): Boolean {
        val l = Lot(b, site)
        if (!l.survey(-7..4, -4..5, spread = 2)) return false
        val t = timber("spruce")
        val y = l.top
        val ridge = house(l, -4, 3, -3, 3, y, 4, t,
            { a, w, yy -> if (yy == y + 1) bs(Blocks.COBBLESTONE) else if (a == -4 || a == 3) log(t.log, l.right.axis) else log(t.log, l.fwd.axis) },
            log(t.stripped), bs(t.planks), bs(Blocks.COBBLESTONE), t.stairs, bs(t.planks), Blocks.GLASS_PANE, -4, 0, alongA = true, plinth = bs(Blocks.STONE_BRICKS))
        // the chimney on the side, the fire in the wall
        for (yy in l.g(0, 4) + 1..ridge + 1) l.put(0, 4, yy, bs(if (yy % 3 == 0) Blocks.MOSSY_COBBLESTONE else Blocks.COBBLESTONE))
        l.put(0, 4, ridge + 2, campfire())
        l.put(0, 3, y + 1, campfire())
        l.put(0, 3, y + 2, bs(Blocks.COBBLESTONE))
        // the porch: a deck, posts, a roof, benches, lanterns
        for (a in -6..-5) for (w in -3..3) {
            val gy = l.g(a, w)
            if (gy < y) { for (yy in gy + 1 until y) l.put(a, w, yy, bs(Blocks.COBBLESTONE)); l.put(a, w, y, bs(t.planks)) } else l.ground(a, w, y, bs(t.planks))
            l.put(a, w, y + 4, slab(t.slab))
        }
        for (w in listOf(-3, 3)) for (yy in y + 1..y + 3) l.put(-6, w, yy, bs(t.fence))
        l.put(-5, -2, y + 1, stairs(t.stairs, l.fwd)); l.put(-5, 2, y + 1, stairs(t.stairs, l.fwd))
        l.put(-6, 0, y + 3, lantern(hanging = true))
        // inside: a table and chairs by the fire, a barrel
        l.put(0, 1, y + 1, furni("spruce_table", null, bs(t.fence)), opt = true)
        l.put(-1, 1, y + 1, furni("spruce_chair", l.fwd, stairs(t.stairs, l.back)), opt = true)
        l.put(2, -2, y + 1, crate("pecha"), opt = true)
        l.put(1, 2, y + 1, cushion(l.left), opt = true)
        l.spot(-5, -2, y + 1, "lodge")
        return b.ok
    }

    // ================================================================== the dragons' crags

    private class Stone(val main: Block, val cracked: Block, val chiseled: Block, val slab: Block, val stairs: Block, val wall: Block, val accent: Block, val light: BlockState)

    private fun dragonStone(b: Build): Stone = when (b.look().coerceIn(0, 3)) {
        1 -> Stone(Blocks.DEEPSLATE_BRICKS, Blocks.CRACKED_DEEPSLATE_BRICKS, Blocks.CHISELED_DEEPSLATE, Blocks.DEEPSLATE_BRICK_SLAB, Blocks.DEEPSLATE_BRICK_STAIRS, Blocks.DEEPSLATE_BRICK_WALL, Blocks.AMETHYST_BLOCK, lantern())
        2 -> Stone(Blocks.END_STONE_BRICKS, Blocks.END_STONE_BRICKS, Blocks.PURPUR_PILLAR, Blocks.END_STONE_BRICK_SLAB, Blocks.END_STONE_BRICK_STAIRS, Blocks.END_STONE_BRICK_WALL, Blocks.PURPUR_BLOCK, facing6(Blocks.END_ROD, Direction.UP))
        else -> Stone(Blocks.POLISHED_BLACKSTONE_BRICKS, Blocks.CRACKED_POLISHED_BLACKSTONE_BRICKS, Blocks.CHISELED_POLISHED_BLACKSTONE, Blocks.POLISHED_BLACKSTONE_BRICK_SLAB, Blocks.POLISHED_BLACKSTONE_BRICK_STAIRS, Blocks.POLISHED_BLACKSTONE_BRICK_WALL, Blocks.CRYING_OBSIDIAN, lantern(soul = true))
    }

    /** A ruined temple: a raised floor, pillars (two of them broken), a back wall with a dragon's head on it, an altar. */
    private fun dragonTemple(b: Build, site: Site, @Suppress("UNUSED_PARAMETER") lights: Boolean): Boolean {
        val l = Lot(b, site)
        if (!l.survey(-6..5, -5..5, spread = 2)) return false
        val r = Random(site.x * 71L + site.z)
        val st = dragonStone(b)
        val y = l.top
        val f = y + 1
        l.floor(-4..4, -4..4, f, bs(st.main)) { a, w -> bs(if (abs(a) <= 1 && abs(w) <= 1) st.chiseled else if (r.chance(0.2)) st.cracked else st.main) }
        // steps up at the front
        for (w in -1..1) { if (l.g(-5, w) < y) l.put(-5, w, y, bs(st.main)); l.put(-5, w, f, stairs(st.stairs, l.fwd)) }
        // pillars
        for ((a, w) in listOf(-3 to -3, -3 to 3, 3 to -3, 3 to 3)) {
            val broken = (a + w + site.x) % 3 == 0
            val hh = if (broken) 2 + r.nextInt(2) else 5
            for (yy in f + 1..f + hh) l.put(a, w, yy, bs(if (yy == f + hh && !broken) st.chiseled else if (r.chance(0.25)) st.cracked else st.main))
            if (!broken) l.put(a, w, f + hh + 1, st.light, opt = true)
            // (its broken top lying on the floor beside it)
            else l.put(a + (if (a < 0) 1 else -1), w, f + 1, slab(st.slab), opt = true)
        }
        // the back wall, crumbling at its ends, a dragon's head on it
        for (w in -2..2) {
            val hh = if (abs(w) == 2) 2 else 4
            for (yy in f + 1..f + hh) l.put(4, w, yy, bs(if (yy == f + 3 && w == 0) st.accent else if (r.chance(0.2)) st.cracked else st.main))
        }
        l.put(3, 0, f + 3, facing(Blocks.DRAGON_WALL_HEAD, l.back))
        // the altar, candles on it
        l.put(1, 0, f + 1, bs(st.accent))
        l.put(1, 0, f + 2, candle(Blocks.PURPLE_CANDLE, 3))
        for (w in listOf(-1, 1)) { l.put(1, w, f + 1, stairs(st.stairs, if (w < 0) l.right else l.left)); l.put(2, w * 2, f + 1, incense(), opt = true) }
        l.put(3, 0, f + 1, statue("dragon", l.back, bs(st.chiseled)), opt = true)
        l.spot(1, 0, f + 1, "dragon_altar")
        return b.ok
    }

    /** The bones of a great dragon lying in the grass: a winding spine, ribs arching over it, its skull and horns. */
    private fun dragonSkeleton(b: Build, site: Site, @Suppress("UNUSED_PARAMETER") lights: Boolean): Boolean {
        val l = Lot(b, site)
        if (!l.survey(-9..9, -5..5, spread = 2)) return false
        fun wOf(a: Int) = (kotlin.math.sin(a * 0.45) * 1.3).roundToInt()
        val spineA = log(Blocks.BONE_BLOCK, l.fwd.axis)
        val across = log(Blocks.BONE_BLOCK, l.right.axis)
        val up = log(Blocks.BONE_BLOCK)
        val topOf = HashMap<Int, Int>()
        for (a in -8..6) {
            // (the tail thins out: every other block)
            if (a <= -6 && a % 2 != 0) continue
            val w0 = wOf(a)
            val gy = l.g(a, w0)
            val hh = if (abs(a) <= 3) 2 else 1
            for (yy in gy + 1..gy + hh) l.put(a, w0, yy, if (yy == gy + hh) spineA else up)
            topOf[a] = gy + hh
        }
        // ribs: out, over and down to the ground
        for (a in listOf(-3, -1, 1, 3)) {
            val w0 = wOf(a)
            val sTop = topOf[a]!!
            for (s in listOf(-1, 1)) {
                l.put(a, w0 + s, sTop + 1, across)
                l.put(a, w0 + 2 * s, sTop + 1, across)
                for (yy in l.g(a, w0 + 3 * s) + 1..sTop + 1) l.put(a, w0 + 3 * s, yy, up)
            }
            l.put(a, w0, sTop + 1, across)
        }
        // the skull, its jaw, its eyes and horns
        val w7 = wOf(7)
        val g7 = l.g(7, w7)
        for (a in 7..8) for (w in w7 - 1..w7 + 1) {
            l.post(a, w, g7 + 1, bs(Blocks.BONE_BLOCK))
            if (a == 7) l.put(a, w, g7 + 2, if (w != w7) bs(Blocks.POLISHED_BLACKSTONE) else bs(Blocks.BONE_BLOCK))
        }
        l.put(9, w7, l.g(9, w7) + 1, across)
        for (w in listOf(w7 - 1, w7 + 1)) { l.put(6, w, g7 + 3, up); l.put(6, w, g7 + 2, up) }
        l.put(6, w7, g7 + 2, spineA)
        l.spot(0, wOf(0) + 2, l.g(0, wOf(0) + 2) + 1, "old_bones")
        return b.ok
    }

    /** Rocks floating over the crags, chained down to stones in the ground. */
    private fun floatingRocks(b: Build, site: Site, @Suppress("UNUSED_PARAMETER") lights: Boolean): Boolean {
        val l = Lot(b, site)
        if (!l.survey(-6..6, -6..6, spread = 2)) return false
        val r = Random(site.x * 73L + site.z)
        val st = dragonStone(b)
        val y = l.top
        for ((i, rock) in listOf(Triple(0, 0, 2.6), Triple(-4, 3, 1.7), Triple(4, -3, 1.7)).withIndex()) {
            val (ca, cw, rad) = rock
            val hy = y + listOf(9, 7, 11)[i]
            var bottom = hy
            for (a in ca - 3..ca + 3) for (w in cw - 3..cw + 3) {
                val d = sqrt(((a - ca) * (a - ca) + (w - cw) * (w - cw)).toDouble())
                for (k in 0..2) {
                    if (d > rad - k * 0.8) continue
                    val yy = hy - k
                    l.put(a, w, yy, if (k == 0) bs(if (r.chance(0.3)) st.accent else Blocks.MOSS_BLOCK) else HabitatUpgrades.mountainStone(b, r))
                    if (a == ca && w == cw) bottom = min(bottom, yy)
                }
                if (d <= rad - 0.5 && r.chance(0.2)) l.put(a, w, hy + 1, bs(r.pick(Blocks.MOSS_CARPET, Blocks.SHORT_GRASS, Blocks.AZURE_BLUET)), opt = true)
            }
            // chained down to an anchor stone
            val ag = l.g(ca, cw)
            if (bottom - ag < 4) return b.no("too low")
            l.put(ca, cw, ag + 1, bs(st.chiseled))
            for (yy in ag + 2 until bottom) l.put(ca, cw, yy, bs(Blocks.CHAIN))
        }
        l.spot(0, 0, l.g(0, 0) + 1, "floating_rocks")
        return b.ok
    }

    // ================================================================== the haunted woods

    /** An old chapel: cracked stone walls with broken windows, a belfry on its front, pews, an altar with candles. */
    private fun chapel(b: Build, site: Site, @Suppress("UNUSED_PARAMETER") lights: Boolean): Boolean {
        val l = Lot(b, site)
        if (!l.survey(-7..6, -4..4, spread = 2)) return false
        val r = Random(site.x * 79L + site.z)
        val t = timber("dark_oak")
        val y = l.top
        val (a0, a1, w0, w1) = listOf(-5, 4, -3, 3)
        val h = 4
        fun brick() = bs(if (r.chance(0.2)) Blocks.CRACKED_STONE_BRICKS else if (r.chance(0.25)) Blocks.MOSSY_STONE_BRICKS else Blocks.STONE_BRICKS)
        l.floor(a0..a1, w0..w1, y, bs(Blocks.COBBLESTONE)) { _, _ -> brick() }
        for (a in a0..a1) for (w in w0..w1) {
            val edge = a == a0 || a == a1 || w == w0 || w == w1
            if (!edge) { for (yy in y + 1..y + h + 1) l.clear(a, w, yy); continue }
            val corner = (a == a0 || a == a1) && (w == w0 || w == w1)
            for (yy in y + 1..y + h) {
                if (a == a0 && w == 0 && yy <= y + 3) continue // the way in
                val window = (w == w0 || w == w1) && a in listOf(-3, -1, 1, 3) && yy in y + 2..y + 3
                when {
                    corner -> l.put(a, w, yy, bs(Blocks.CHISELED_STONE_BRICKS))
                    window -> if (!r.chance(0.3)) l.put(a, w, yy, pane(r.pick(Blocks.GRAY_STAINED_GLASS_PANE, Blocks.BLACK_STAINED_GLASS_PANE, Blocks.PURPLE_STAINED_GLASS_PANE), l.fwd.axis))
                    else -> l.put(a, w, yy, brick())
                }
            }
        }
        // an arch over the way in
        l.put(a0, 0, y + 3, stairs(Blocks.STONE_BRICK_STAIRS, l.fwd, top = true), opt = true)
        val ridge = gableRoof(l, a0, a1, w0, w1, y + h + 1, t.stairs, t.slab, brick(), alongA = true)
        // the belfry on the front gable, a bell in it
        for (w in listOf(-1, 1)) for (yy in ridge..ridge + 2) l.put(a0, w, yy, bs(Blocks.STONE_BRICK_WALL))
        for (w in -1..1) l.put(a0, w, ridge + 3, slab(Blocks.STONE_BRICK_SLAB))
        l.put(a0, 0, ridge + 2, facing(Blocks.BELL, l.right).setValue(BlockStateProperties.BELL_ATTACHMENT, BellAttachType.CEILING))
        // pews facing the altar, the altar with candles, cobwebs up in the corners
        for (a in listOf(-3, -1, 1)) for (w in listOf(-2, -1, 1, 2)) l.put(a, w, y + 1, stairs(t.stairs, l.back), opt = true)
        l.put(3, 0, y + 1, bs(Blocks.CHISELED_STONE_BRICKS))
        l.put(3, 0, y + 2, candle(Blocks.WHITE_CANDLE, 3))
        for (w in listOf(-1, 1)) { l.put(3, w, y + 1, bs(Blocks.POLISHED_DEEPSLATE)); l.put(3, w, y + 2, incense()) }
        for ((a, w) in listOf(a0 + 1 to w0 + 1, a1 - 1 to w1 - 1, a1 - 1 to w0 + 1)) l.put(a, w, y + h, bs(Blocks.COBWEB), opt = true)
        l.put(0, 0, ridge - 1, lantern(soul = true, hanging = true), opt = true)
        l.spot(2, 0, y + 1, "chapel")
        return b.ok
    }

    /** A crooked little witch's cottage with a leaning chimney, a cauldron at the door and a garden of odd plants. */
    private fun witchCottage(b: Build, site: Site, @Suppress("UNUSED_PARAMETER") lights: Boolean): Boolean {
        val l = Lot(b, site)
        if (!l.survey(-5..4, -5..5, spread = 2)) return false
        val r = Random(site.x * 83L + site.z)
        val t = timber("dark_oak")
        val y = l.top
        val ridge = house(l, -2, 2, -2, 2, y, 3, t, { _, _, _ -> bs(if (r.chance(0.3)) t.stripped else t.planks).let { if (it.hasProperty(BlockStateProperties.AXIS)) it.setValue(BlockStateProperties.AXIS, Direction.Axis.Y) else it } },
            log(t.log), bs(t.planks), bs(Blocks.COBBLESTONE), Blocks.DARK_OAK_STAIRS, bs(t.planks), Blocks.PURPLE_STAINED_GLASS_PANE, -2, 0, alongA = true,
            plinth = bs(Blocks.MOSSY_COBBLESTONE))
        // the chimney, leaning out as it goes up
        for (yy in l.g(1, 3) + 1..y + 4) l.put(1, 3, yy, bs(Blocks.COBBLESTONE))
        for (yy in y + 4..ridge + 1) l.put(1, 4, yy, bs(if (r.chance(0.3)) Blocks.MOSSY_COBBLESTONE else Blocks.COBBLESTONE))
        l.put(1, 4, ridge + 2, campfire(soul = true))
        // the cauldron at the door, pumpkins, the garden
        l.put(-3, -2, l.g(-3, -2) + 1, bs(Blocks.WATER_CAULDRON).setValue(BlockStateProperties.LEVEL_CAULDRON, 3))
        l.put(-3, 2, l.g(-3, 2) + 1, facing(Blocks.JACK_O_LANTERN, l.back))
        l.put(3, -3, l.g(3, -3) + 1, bs(Blocks.PUMPKIN), opt = true)
        for (a in -1..3) { l.put(a, -4, l.g(a, -4) + 1, bs(t.fence)); l.put(a, -3, l.g(a, -3) + 1, bs(r.pick(Blocks.FERN, Blocks.ALLIUM, Blocks.DEAD_BUSH, Blocks.FERN)), opt = true) }
        // inside: a brewing stand, a shelf of books, cobwebs
        l.put(1, -1, y + 1, bs(Blocks.BREWING_STAND), opt = true)
        l.put(1, 1, y + 1, bs(Blocks.BOOKSHELF), opt = true)
        l.put(1, 1, y + 3, bs(Blocks.COBWEB), opt = true)
        l.put(0, -1, y + 1, incense(), opt = true)
        l.spot(-3, -2, l.g(-3, -2) + 1, "cauldron")
        return b.ok
    }

    /** A crypt: a stone mausoleum sealed by an iron door, soul lanterns either side, a coffin and candles within. */
    private fun crypt(b: Build, site: Site, @Suppress("UNUSED_PARAMETER") lights: Boolean): Boolean {
        val l = Lot(b, site)
        if (!l.survey(-4..4, -3..3, spread = 2)) return false
        val y = l.top
        val look = b.look()
        val main = if (look == 1) Blocks.STONE_BRICKS else Blocks.POLISHED_DEEPSLATE
        val tiles = if (look == 1) Blocks.CHISELED_STONE_BRICKS else Blocks.DEEPSLATE_TILES
        l.floor(-2..3, -2..2, y, bs(Blocks.COBBLED_DEEPSLATE)) { _, _ -> bs(tiles) }
        for (a in -2..3) for (w in -2..2) {
            val edge = a == -2 || a == 3 || abs(w) == 2
            for (yy in y + 1..y + 4) {
                if (!edge) { l.clear(a, w, yy); continue }
                if (a == -2 && w == 0 && yy <= y + 2) continue
                l.put(a, w, yy, bs(if (abs(w) == 2 && (a == -2 || a == 3)) Blocks.CHISELED_DEEPSLATE else main))
            }
            l.put(a, w, y + 5, slab(Blocks.POLISHED_DEEPSLATE_SLAB))
        }
        for (a in -1..2) for (w in -1..1) l.put(a, w, y + 5, bs(tiles))
        for (a in 0..1) l.put(a, 0, y + 6, bs(Blocks.CHISELED_DEEPSLATE))
        door(b, l.p(-2, 0, y + 1), Blocks.IRON_DOOR, l.fwd)
        // soul lanterns on posts either side of the door
        for (w in listOf(-2, 2)) { for (yy in 1..2) l.put(-3, w, l.g(-3, w) + yy, bs(Blocks.POLISHED_DEEPSLATE_WALL)); l.put(-3, w, l.g(-3, w) + 3, lantern(soul = true)) }
        // the coffin, candles round it
        for (a in 0..1) l.put(a, 0, y + 1, trapdoor(Blocks.DARK_OAK_TRAPDOOR, l.fwd, top = true))
        l.put(2, 0, y + 1, incense())
        l.put(-1, 1, y + 1, candle(Blocks.WHITE_CANDLE, 1))
        l.spot(-3, 0, l.g(-3, 0) + 1, "crypt")
        return b.ok
    }

    /** Dead trees, bare branches hung with soul lanterns on chains. */
    private fun lanternTrees(b: Build, site: Site, @Suppress("UNUSED_PARAMETER") lights: Boolean): Boolean {
        val l = Lot(b, site)
        if (!l.survey(-5..5, -5..5, spread = 2)) return false
        val r = Random(site.x * 89L + site.z)
        val trees = listOf(-2 to -2, 3 to 1, -1 to 3)
        val dirs = listOf(0 to 1, 0 to -1, 1 to 0, -1 to 0)
        for ((ta, tw) in trees) {
            val gy = l.g(ta, tw)
            val hh = 5 + r.nextInt(2)
            for (yy in gy + 1..gy + hh) l.put(ta, tw, yy, log(Blocks.DARK_OAK_LOG))
            for (d in dirs.shuffled(java.util.Random(r.nextLong())).take(3)) {
                val by = gy + 3 + r.nextInt(hh - 3)
                var len = 0
                val axis = if (d.first != 0) l.fwd.axis else l.right.axis
                // (as far as it gets: a branch never goes on past something in its way)
                for (i in 1..2 + r.nextInt(2)) { if (!l.put(ta + d.first * i, tw + d.second * i, by, log(Blocks.DARK_OAK_LOG, axis), opt = true)) break; len = i }
                if (len == 0) continue
                val tipA = ta + d.first * len
                val tipW = tw + d.second * len
                // a lantern on a chain under the branch's tip (high enough to walk under)
                if (by - 2 > l.g(tipA, tipW) + 2 && l.free(tipA, tipW, by - 1) && l.free(tipA, tipW, by - 2)) {
                    l.put(tipA, tipW, by - 1, bs(Blocks.CHAIN))
                    l.put(tipA, tipW, by - 2, lantern(soul = true, hanging = true))
                }
            }
            for ((da, dw) in listOf(1 to 0, 0 to 1, -1 to 0, 0 to -1)) if (r.chance(0.6)) l.surface(ta + da, tw + dw, bs(r.pick(Blocks.PODZOL, Blocks.COARSE_DIRT)))
        }
        l.spot(trees[0].first + 1, trees[0].second, l.g(trees[0].first + 1, trees[0].second) + 1, "soul_lantern")
        return b.ok
    }

    // ================================================================== the poison marsh

    /** A hut on stilts over the marsh: a ladder up to a little porch, cauldrons inside. */
    private fun swampHut(b: Build, site: Site, @Suppress("UNUSED_PARAMETER") lights: Boolean): Boolean {
        val l = Lot(b, site)
        if (!l.survey(-5..4, -4..4, spread = 2)) return false
        val t = timber(b)
        val y = l.top + 3
        // the stilts, and a post the ladder goes up
        for ((a, w) in listOf(-2 to -2, -2 to 2, 2 to -2, 2 to 2)) for (yy in l.g(a, w) + 1 until y) l.put(a, w, yy, log(t.log))
        for (yy in l.g(-3, 0) + 1 until y) l.put(-3, 0, yy, log(t.log))
        for (yy in l.g(-4, 0) + 1..y) l.put(-4, 0, yy, facing(Blocks.LADDER, l.back))
        house(l, -2, 2, -2, 2, y, 3, t, { _, _, _ -> bs(t.planks) }, log(t.log), bs(t.planks), null, t.stairs, bs(t.planks), Blocks.GLASS_PANE, -2, 0, alongA = true,
            plinth = null, steps = false)
        // the porch
        l.put(-3, 0, y, bs(t.planks))
        for (w in listOf(-1, 1)) { l.put(-3, w, y, slab(t.slab, top = true)); l.put(-3, w, y + 1, bs(t.fence)) }
        // inside: a cauldron of brew, a pot of mushrooms, a barrel
        l.put(1, -1, y + 1, bs(Blocks.WATER_CAULDRON).setValue(BlockStateProperties.LEVEL_CAULDRON, 2))
        l.put(1, 1, y + 1, basket(l.left), opt = true)
        l.put(0, 1, y + 1, bs(Blocks.POTTED_RED_MUSHROOM), opt = true)
        // mushrooms and mud under it
        for ((a, w) in listOf(0 to 0, 1 to -1, -1 to 1)) l.surface(a, w, bs(Blocks.MUD))
        l.put(0, -1, l.g(0, -1) + 1, bs(Blocks.BROWN_MUSHROOM), opt = true)
        l.spot(-4, 1, l.g(-4, 1) + 1, "cauldron")
        return b.ok
    }

    /** Ruins sinking into the bog: broken walls of mud brick and mossy stone, puddles, moss over it all. */
    private fun bogRuins(b: Build, site: Site, @Suppress("UNUSED_PARAMETER") lights: Boolean): Boolean {
        val l = Lot(b, site)
        if (!l.survey(-5..5, -5..5, spread = 2)) return false
        val r = Random(site.x * 97L + site.z)
        fun brick() = bs(r.pick(Blocks.MUD_BRICKS, Blocks.MUD_BRICKS, Blocks.MOSSY_STONE_BRICKS, Blocks.CRACKED_STONE_BRICKS, Blocks.PACKED_MUD))
        // two walls at a corner, broken to different heights, a window in one
        for (a in -4..2) {
            val hh = listOf(1, 2, 3, 3, 2, 1, 2)[a + 4]
            for (yy in 1..hh) l.put(a, -3, l.g(a, -3) + yy, brick())
            if (r.chance(0.5)) l.put(a, -3, l.g(a, -3) + hh + 1, bs(Blocks.MOSS_CARPET), opt = true)
        }
        for (w in -2..3) {
            val hh = listOf(4, 3, 4, 2, 1, 2)[w + 2]
            for (yy in 1..hh) if (!(w == 0 && yy == 2)) l.put(3, w, l.g(3, w) + yy, brick())
            if (r.chance(0.5)) l.put(3, w, l.g(3, w) + hh + 1, bs(Blocks.MOSS_CARPET), opt = true)
        }
        // pillar stumps, a soul lantern on one
        for ((a, w) in listOf(-2 to 2, 0 to 3, -4 to 1)) l.put(a, w, l.g(a, w) + 1, bs(Blocks.MUD_BRICK_WALL))
        l.put(-2, 2, l.g(-2, 2) + 2, lantern(soul = true))
        // the bog: mud and puddles
        for (a in -4..4) for (w in -4..4) if (r.chance(0.18) && l.has(a, w)) l.surface(a, w, bs(Blocks.MUD))
        for ((a, w) in listOf(0 to 0, -1 to 1, 1 to -1)) {
            val gy = l.g(a, w)
            if (listOf(0 to 1, 0 to -1, 1 to 0, -1 to 0).any { (da, dw) -> l.g(a + da, w + dw) < gy }) continue
            l.ground(a, w, gy, bs(Blocks.WATER))
        }
        l.put(0, 0, l.g(0, 0) + 1, bs(Blocks.LILY_PAD), opt = true)
        l.spot(1, 1, l.g(1, 1) + 1, "bog_ruins")
        return b.ok
    }

    /** Pools of glowing green water in the marsh, mushrooms growing round them on dark earth. */
    private fun toxicPools(b: Build, site: Site, @Suppress("UNUSED_PARAMETER") lights: Boolean): Boolean {
        val l = Lot(b, site)
        if (!l.survey(-5..5, -5..5, spread = 2)) return false
        val r = Random(site.x * 101L + site.z)
        val cells = HashSet<Pair<Int, Int>>()
        for (a in -3..-1) for (w in -2..0) if (!(abs(a + 2) == 1 && abs(w + 1) == 1)) cells += a to w
        for (a in 1..3) for (w in 1..2) cells += a to w
        cells += 1 to -3; cells += 2 to -3
        for ((a, w) in cells) {
            val gy = l.g(a, w)
            for ((da, dw) in listOf(0 to 1, 0 to -1, 1 to 0, -1 to 0)) {
                val n = (a + da) to (w + dw)
                if (n !in cells && l.g(n.first, n.second) < gy) return b.no("pool not held")
            }
            l.ground(a, w, gy, bs(Blocks.WATER))
            l.ground(a, w, gy - 1, bs(Blocks.VERDANT_FROGLIGHT))
        }
        // dark earth round them, mushrooms on it, lily pads on the water
        for (a in -5..5) for (w in -5..5) {
            if ((a to w) in cells) continue
            if (cells.none { abs(it.first - a) <= 1 && abs(it.second - w) <= 1 }) continue
            l.surface(a, w, bs(Blocks.MYCELIUM))
            if (r.chance(0.3)) l.put(a, w, l.g(a, w) + 1, bs(r.pick(Blocks.BROWN_MUSHROOM, Blocks.RED_MUSHROOM)), opt = true)
        }
        for ((a, w) in cells) if (r.chance(0.2)) l.put(a, w, l.g(a, w) + 1, bs(Blocks.LILY_PAD), opt = true)
        l.spot(-2, -1, l.g(-2, -1), "toxic_pool")
        return b.ok
    }

    // ================================================================== the fairy glade

    /** A gazebo: posts and a low railing round a pale floor, a tiered roof, benches, flowers in the middle. */
    private fun gazebo(b: Build, site: Site, @Suppress("UNUSED_PARAMETER") lights: Boolean): Boolean {
        val l = Lot(b, site)
        if (!l.survey(-4..4, -4..4, spread = 2)) return false
        val t = timber(b)
        val y = l.top
        l.floor(-3..3, -3..3, y, bs(Blocks.SMOOTH_QUARTZ)) { a, w -> bs(if ((a + w) % 2 == 0) Blocks.SMOOTH_QUARTZ else Blocks.QUARTZ_BRICKS) }
        for (a in -3..3) for (w in -3..3) for (yy in y + 1..y + 3) if (abs(a) < 3 && abs(w) < 3) l.clear(a, w, yy)
        // posts at the corners and the middle of the sides, a railing between (open at the front)
        for (a in -3..3) for (w in -3..3) {
            if (abs(a) != 3 && abs(w) != 3) continue
            val post = (abs(a) == 3 && (abs(w) == 3 || w == 0)) || (abs(w) == 3 && a == 0)
            if (post && !(a == -3 && w == 0)) for (yy in y + 1..y + 3) l.put(a, w, yy, bs(Blocks.QUARTZ_PILLAR))
            else if (a != -3 || abs(w) > 1) l.put(a, w, y + 1, bs(t.fence))
        }
        // the roof: tiers of stairs round a ceiling
        for (k in 0..3) {
            val rr = 4 - k
            for (a in -rr..rr) for (w in -rr..rr) {
                val edge = abs(a) == rr || abs(w) == rr
                val yy = y + 4 + k
                if (!edge) { l.put(a, w, yy, bs(t.planks)); continue }
                val face = when { a == -rr -> l.fwd; a == rr -> l.back; w == -rr -> l.right; else -> l.left }
                // (the corners turn: they take their shape once it's up)
                l.put(a, w, yy, stairs(t.stairs, face))
            }
        }
        l.put(0, 0, y + 8, facing6(Blocks.END_ROD, Direction.UP))
        l.put(0, 0, y + 3, lantern(hanging = true))
        // benches along two sides, flowers in the middle
        for (a in -1..1) { l.put(a, -2, y + 1, stairs(t.stairs, l.left)); l.put(a, 2, y + 1, stairs(t.stairs, l.right)) }
        l.put(1, 0, y + 1, bs(Blocks.CHISELED_QUARTZ_BLOCK))
        l.put(1, 0, y + 2, planter())
        l.spot(0, 0, y + 1, "gazebo")
        return b.ok
    }

    /** A cottage in a giant mushroom: walls of stem, a door and windows, a big cap for a roof. */
    private fun mushroomCottage(l: Lot, ca: Int, cw: Int, cap: Block, t: Timber): Boolean {
        val b = l.b
        val y = (ca - 3..ca + 3).maxOf { a -> (cw - 3..cw + 3).maxOf { w -> l.g(a, w) } }
        fun cut(da: Int, dw: Int, r: Int) = abs(da) == r && abs(dw) == r
        l.floor(ca - 2..ca + 2, cw - 2..cw + 2, y, bs(Blocks.MUSHROOM_STEM)) { a, w -> if (cut(a - ca, w - cw, 2)) bs(Blocks.MUSHROOM_STEM) else bs(t.planks) }
        for (da in -2..2) for (dw in -2..2) {
            if (cut(da, dw, 2)) continue
            val edge = abs(da) == 2 || abs(dw) == 2
            for (yy in y + 1..y + 3) {
                if (!edge) { l.clear(ca + da, cw + dw, yy); continue }
                if (da == -2 && dw == 0 && yy <= y + 2) continue
                val window = yy == y + 2 && (da == 0 && abs(dw) == 2 || da == 2 && dw == 0)
                l.put(ca + da, cw + dw, yy, if (window) pane(Blocks.GLASS_PANE, if (abs(dw) == 2) l.fwd.axis else l.right.axis) else bs(Blocks.MUSHROOM_STEM))
            }
        }
        door(b, l.p(ca - 2, cw, y + 1), t.door, l.fwd)
        // steps down from the door to the ground (each on something solid)
        var top = y
        for (k in 3..5) {
            val sa = ca - k
            if (!l.has(sa, cw) || l.g(sa, cw) >= top || !(l.g(sa, cw) + 1..top).all { l.free(sa, cw, it) }) break
            for (yy in l.g(sa, cw) + 1 until top) l.put(sa, cw, yy, bs(Blocks.MUSHROOM_STEM))
            l.put(sa, cw, top, stairs(t.stairs, l.fwd))
            top--
        }
        // the cap: it hangs down over the walls a little
        val red = cap == Blocks.RED_MUSHROOM_BLOCK
        for (da in -3..3) for (dw in -3..3) {
            if (cut(da, dw, 3)) continue
            l.put(ca + da, cw + dw, y + 4, bs(cap))
            if (abs(da) == 3 || abs(dw) == 3) { if (red && !(da == -3 && abs(dw) <= 1)) l.put(ca + da, cw + dw, y + 3, bs(cap)) }
            if (abs(da) <= 2 && abs(dw) <= 2 && !cut(da, dw, 2)) l.put(ca + da, cw + dw, y + 5, bs(cap))
            if (red && abs(da) <= 1 && abs(dw) <= 1) l.put(ca + da, cw + dw, y + 6, bs(cap))
        }
        l.put(ca, cw, y + 3, lantern(hanging = true))
        l.put(ca + 1, cw - 1, y + 1, furni("${furniWood(t)}_table", null, bs(Blocks.CRAFTING_TABLE)), opt = true)
        l.put(ca + 1, cw + 1, y + 1, planter(), opt = true)
        l.put(ca - 1, cw + 1, y + 1, cushion(l.back), opt = true)
        return b.ok
    }

    /** Two mushroom cottages, one under a red cap and one under a brown, a path between their doors. */
    private fun mushroomCottages(b: Build, site: Site, @Suppress("UNUSED_PARAMETER") lights: Boolean): Boolean {
        val l = Lot(b, site)
        if (!l.survey(-6..4, -8..8, spread = 2)) return false
        val t = timber(b)
        if (!mushroomCottage(l, 0, -4, Blocks.RED_MUSHROOM_BLOCK, t) || !mushroomCottage(l, 0, 4, Blocks.BROWN_MUSHROOM_BLOCK, t)) return false
        for (w in -4..4) l.surface(-4, w, bs(Blocks.DIRT_PATH))
        for (a in listOf(-3)) for (w in listOf(-4, 4)) l.surface(a, w, bs(Blocks.DIRT_PATH))
        l.spot(-4, 0, l.g(-4, 0) + 1, "mushroom_cottage")
        return b.ok
    }

    /** A fairy ring: mushrooms and flowers round a ring of dark earth, glowing stones in it, a toadstool to sit on. */
    private fun fairyRing(b: Build, site: Site, @Suppress("UNUSED_PARAMETER") lights: Boolean): Boolean {
        val l = Lot(b, site)
        if (!l.survey(-5..5, -5..5, spread = 2)) return false
        val r = Random(site.x * 103L + site.z)
        for (a in -5..5) for (w in -5..5) {
            val d = sqrt((a * a + w * w).toDouble())
            if (d <= 3.5 || d > 4.6) continue
            l.surface(a, w, bs(Blocks.PODZOL))
            l.put(a, w, l.g(a, w) + 1, bs(if (r.chance(0.6)) r.pick(Blocks.RED_MUSHROOM, Blocks.BROWN_MUSHROOM) else r.pick(Blocks.PINK_TULIP, Blocks.ALLIUM, Blocks.AZURE_BLUET)), opt = true)
        }
        for ((a, w) in listOf(3 to 0, -3 to 0, 0 to 3, 0 to -3)) {
            l.surface(a, w, bs(Blocks.PEARLESCENT_FROGLIGHT))
            l.put(a, w, l.g(a, w) + 1, facing6(Blocks.AMETHYST_CLUSTER, Direction.UP), opt = true)
        }
        // the toadstool in the middle, petals round it
        val g0 = l.g(0, 0)
        l.put(0, 0, g0 + 1, bs(Blocks.MUSHROOM_STEM))
        l.put(0, 0, g0 + 2, bs(Blocks.RED_MUSHROOM_BLOCK))
        for ((a, w) in listOf(1 to 1, -1 to -1, 1 to -1, -1 to 1, 2 to 0, 0 to -2)) if (r.chance(0.7))
            l.put(a, w, l.g(a, w) + 1, bs(Blocks.PINK_PETALS).setValue(BlockStateProperties.HORIZONTAL_FACING, r.pick(l.fwd, l.back, l.left, l.right)).setValue(BlockStateProperties.FLOWER_AMOUNT, 1 + r.nextInt(4)), opt = true)
        l.spot(0, 1, l.g(0, 1) + 1, "fairy_ring")
        return b.ok
    }

    // ================================================================== the power plant

    /** A little power station: a brick shed with a copper roof, a humming generator beside it, a rod on the roof. */
    private fun powerShed(b: Build, site: Site, @Suppress("UNUSED_PARAMETER") lights: Boolean): Boolean {
        val l = Lot(b, site)
        if (!l.survey(-4..5, -4..4, spread = 2)) return false
        val t = timber("spruce")
        val y = l.top
        val ridge = house(l, -2, 2, -2, 2, y, 3, t, { _, _, _ -> bs(Blocks.BRICKS) }, bs(Blocks.WAXED_COPPER_BLOCK), bs(Blocks.SMOOTH_STONE), bs(Blocks.STONE),
            Blocks.WAXED_CUT_COPPER_STAIRS, bs(Blocks.BRICKS), Blocks.IRON_BARS, -2, 0, alongA = true, door = Blocks.WAXED_COPPER_DOOR, ridgeSlab = Blocks.WAXED_CUT_COPPER_SLAB,
            plinth = bs(Blocks.STONE_BRICKS), frame = false)
        l.put(0, 0, ridge + 1, facing6(Blocks.LIGHTNING_ROD, Direction.UP))
        // the generator
        for (w in -1..1) l.floor(3..4, w..w, y, bs(Blocks.STONE)) { _, _ -> bs(Blocks.SMOOTH_STONE) }
        for (w in -1..1) l.put(3, w, y + 1, bs(Blocks.WAXED_CUT_COPPER))
        l.put(3, -1, y + 2, lit(Blocks.WAXED_COPPER_BULB)); l.put(3, 1, y + 2, lit(Blocks.WAXED_COPPER_BULB))
        l.put(3, 0, y + 2, bs(Blocks.WAXED_CHISELED_COPPER))
        l.put(3, 0, y + 3, facing6(Blocks.LIGHTNING_ROD, Direction.UP))
        l.put(4, 0, y + 1, bs(Blocks.IRON_BARS))
        // inside: a bench of tools
        l.put(1, -1, y + 1, bs(Blocks.SMITHING_TABLE), opt = true)
        l.put(1, 1, y + 1, facing6(Blocks.BARREL, Direction.UP), opt = true)
        l.spot(3, 0, y + 1, "power_shed")
        return b.ok
    }

    /** One wind turbine at ([ca], 0): a slim tower, a nacelle, three blades turned to the wind. */
    private fun turbine(l: Lot, ca: Int): Boolean {
        val b = l.b
        val g0 = l.g(ca, 0)
        val top = g0 + 11
        l.put(ca, 0, g0 + 1, bs(Blocks.POLISHED_DIORITE))
        for (yy in g0 + 2..top) l.put(ca, 0, yy, bs(Blocks.DIORITE_WALL))
        l.put(ca, 0, top + 1, bs(Blocks.SMOOTH_QUARTZ))
        l.put(ca, 1, top + 1, bs(Blocks.SMOOTH_QUARTZ))
        l.put(ca, -1, top + 1, bs(Blocks.IRON_BLOCK))
        val blade = bs(Blocks.WHITE_CONCRETE)
        // one blade straight up, two slanting down (in steps, each joined to the one before)
        for (k in 1..4) l.put(ca, -1, top + 1 + k, blade)
        for (side in listOf(-1, 1)) for (k in 1..3) {
            l.put(ca + side * k, -1, top + 1 - k, blade)
            l.put(ca + side * k, -1, top + 2 - k, blade)
        }
        return b.ok
    }

    /** Two wind turbines on a ridge. */
    private fun windTurbines(b: Build, site: Site, @Suppress("UNUSED_PARAMETER") lights: Boolean): Boolean {
        val l = Lot(b, site)
        if (!l.survey(-7..7, -2..2, spread = 2)) return false
        if (!turbine(l, -4) || !turbine(l, 4)) return false
        l.spot(-4, 1, l.g(-4, 1) + 1, "wind_turbine")
        return b.ok
    }

    /** A tall lightning tower of copper and iron, bulbs round it that Electric types light up. */
    private fun lightningTower(b: Build, site: Site, @Suppress("UNUSED_PARAMETER") lights: Boolean): Boolean {
        val l = Lot(b, site)
        if (!l.survey(-3..3, -3..3, spread = 2)) return false
        val y = l.top
        l.floor(-2..2, -2..2, y, bs(Blocks.STONE)) { a, w -> bs(if (abs(a) <= 1 && abs(w) <= 1) Blocks.WAXED_CUT_COPPER else Blocks.POLISHED_ANDESITE) }
        for (a in -1..1) for (w in -1..1) l.put(a, w, y + 1, bs(if (a == 0 && w == 0) Blocks.WAXED_COPPER_BLOCK else Blocks.WAXED_CUT_COPPER))
        for (yy in y + 2..y + 12) l.put(0, 0, yy, if (yy == y + 6 || yy == y + 10) bs(Blocks.WAXED_COPPER_BLOCK) else bs(Blocks.IRON_BARS))
        for (ry in listOf(y + 6, y + 10)) for ((a, w) in listOf(1 to 0, -1 to 0, 0 to 1, 0 to -1)) {
            l.put(a, w, ry, bs(Blocks.WAXED_CUT_COPPER))
            l.put(a * 2, w * 2, ry, lit(Blocks.WAXED_COPPER_BULB, false))
        }
        l.put(0, 0, y + 13, bs(Blocks.WAXED_CHISELED_COPPER))
        l.put(0, 0, y + 14, facing6(Blocks.LIGHTNING_ROD, Direction.UP))
        // little bulbs on posts at the corners
        for ((a, w) in listOf(2 to 2, 2 to -2, -2 to 2, -2 to -2)) { l.put(a, w, y + 1, bs(Blocks.IRON_BARS)); l.put(a, w, y + 2, lit(Blocks.WAXED_COPPER_BULB, false)) }
        l.spot(0, 0, y + 1, "pylon")
        return b.ok
    }

    /** A scrapyard behind bars: heaps of old metal, a broken-down robot with a glowing head. */
    private fun scrapyard(b: Build, site: Site, @Suppress("UNUSED_PARAMETER") lights: Boolean): Boolean {
        val l = Lot(b, site)
        if (!l.survey(-5..5, -5..5, spread = 2)) return false
        val r = Random(site.x * 109L + site.z)
        for (a in -5..5) for (w in -5..5) {
            if (abs(a) != 5 && abs(w) != 5) continue
            if (a == -5 && abs(w) <= 1) continue
            l.put(a, w, l.g(a, w) + 1, bs(Blocks.IRON_BARS))
        }
        for (a in -4..4) for (w in -4..4) if (r.chance(0.3)) l.surface(a, w, bs(r.pick(Blocks.GRAVEL, Blocks.COARSE_DIRT)))
        // the heaps
        fun junk() = r.pick(bs(Blocks.WAXED_WEATHERED_COPPER), bs(Blocks.WAXED_EXPOSED_CUT_COPPER), bs(Blocks.CAULDRON), bs(Blocks.IRON_BARS), trapdoor(Blocks.IRON_TRAPDOOR, l.fwd))
        for ((ha, hw) in listOf(2 to 2, -2 to 3)) {
            for (a in ha - 1..ha + 1) for (w in hw - 1..hw + 1) {
                val hh = if (a == ha && w == hw) 3 else if (r.chance(0.6)) 1 else 0
                for (yy in 1..hh) l.put(a, w, l.g(a, w) + yy, if (yy == hh && hh == 3) facing(Blocks.DAMAGED_ANVIL, l.right) else if (yy < hh) bs(Blocks.WAXED_WEATHERED_CUT_COPPER) else junk(), opt = yy == hh && hh < 3)
            }
        }
        // the robot
        val gr = l.g(1, -2).coerceAtLeast(l.g(1, -3))
        for (w in listOf(-2, -3)) { for (yy in l.g(1, w) + 1..gr + 1) l.put(1, w, yy, bs(Blocks.IRON_BARS)); for (yy in gr + 2..gr + 3) l.put(1, w, yy, bs(Blocks.WAXED_COPPER_BLOCK)) }
        l.put(1, -2, gr + 4, lit(Blocks.WAXED_COPPER_BULB))
        l.put(1, -2, gr + 5, facing6(Blocks.LIGHTNING_ROD, Direction.UP))
        l.put(1, -1, gr + 3, bs(Blocks.IRON_BARS)); l.put(1, -4, gr + 3, bs(Blocks.IRON_BARS))
        l.spot(2, 2, l.g(2, 2) + 1, "scrap_pile")
        return b.ok
    }

    // ================================================================== by the routes

    /** A rest spot a little off the route: a campfire, logs to sit on round it, a lantern on a post. */
    private fun restSpot(b: Build, site: Site, @Suppress("UNUSED_PARAMETER") lights: Boolean): Boolean {
        val l = Lot(b, site)
        if (!l.survey(-3..2, -2..2, spread = 2, beach = true)) return false
        val t = timber(b)
        val soul = b.zone == "ghost" || b.zone == "poison"
        val g0 = l.g(0, 0)
        for (a in -1..1) for (w in -1..1) if ((a != 0 || w != 0) && l.g(a, w) == g0) l.surface(a, w, bs(if ((a + w) % 2 == 0) Blocks.GRAVEL else Blocks.COARSE_DIRT))
        l.put(0, 0, g0 + 1, campfire(soul))
        // a ring of stones round it
        for (a in -1..1) for (w in -1..1) {
            if (a == 0 && w == 0 || l.g(a, w) != g0) continue
            runCatching { DC.fireRing(l.x(a, w) - l.x(0, 0), l.z(a, w) - l.z(0, 0)) }.getOrNull()?.let { l.put(a, w, g0 + 1, it, opt = true) }
        }
        // log seats on three sides (the route's side left open)
        for (w in -1..1) l.put(-2, w, l.g(-2, w) + 1, log(t.stripped, l.right.axis))
        for (ws in listOf(-2, 2)) l.put(0, ws, l.g(0, ws) + 1, log(t.stripped, l.fwd.axis))
        l.put(-3, 2, l.g(-3, 2) + 1, lampPost(true, t, b.zone)); l.put(-3, 2, l.g(-3, 2) + 2, lampPost(false, t, b.zone))
        l.put(-3, 2, l.g(-3, 2) + 3, if (soul) lantern(true) else habitatLamp(b.zone))
        l.put(-3, -2, l.g(-3, -2) + 1, statue(zoneType(b.zone), l.fwd, bs(Blocks.CHISELED_STONE_BRICKS)), opt = true)
        l.spot(0, 0, g0 + 1, "campfire")
        return b.ok
    }

    // ------------------------------------------------------------------ the arch where a route comes into a habitat

    /** Where a habitat's arch could go: on its route, a few blocks into the habitat (null: none of it loaded). */
    fun gateSites(ctx: HabitatUpgrades.Ctx, zone: String): List<Site>? {
        val s = ctx.s
        val pts = BiomeDresser.routePoints(s, zone, 1.0)
        if (pts.size < 10) return emptyList()
        val out = ArrayList<Site>()
        var loaded = false
        for (p in pts) {
            val x = kotlin.math.floor(p.x).toInt()
            val z = kotlin.math.floor(p.z).toInt()
            if (!ctx.level.hasChunk(x shr 4, z shr 4)) continue
            loaded = true
            val hit = ZoneLayout.locate(s, x, z) ?: continue
            if (hit.zone != zone || hit.edgeDistance < 5) continue
            // (not by a river, where a bridge meets the bank)
            if (Rivers.at(s, x, z)?.let { it.dist < it.half + 6 } == true) continue
            out += Site(x, z, Direction.getNearest(p.dx, 0.0, p.dz))
            if (out.size >= 12) break
        }
        return if (!loaded) null else out
    }

    /**
     * An arch over the route: two pillars of the habitat's stone either side of the path, a lintel over it with a
     * lantern hanging from it and a sign welcoming you in, lights on the pillars, and a signpost beside it pointing the
     * way to the habitats nearby.
     */
    fun gate(b: Build, site: Site): Boolean {
        val l = Lot(b, site)
        val s = b.s
        b.minRoute = 0.0
        // the pillars: as close to the path as they can stand off it
        val hw = (3..5).firstOrNull { w -> b.ctx.route(l.x(0, w), l.z(0, w)) >= 2.6 && b.ctx.route(l.x(0, -w), l.z(0, -w)) >= 2.6 } ?: return b.no("path too wide")
        if (!l.survey(0..0, -hw..-hw, spread = 9) || !l.survey(0..0, hw..hw, spread = 9)) return false
        if (abs(l.g(0, -hw) - l.g(0, hw)) > 2) return b.no("uneven")
        val top = (-hw..hw).maxOf { w -> b.ctx.target(l.x(0, w), l.z(0, w)) }.coerceAtLeast(max(l.g(0, -hw), l.g(0, hw))) + 5
        val look = HabitatUpgrades.shrineLook(b.zone)
        val main = look[0]
        val accent = look[1]
        val light = look[3]
        for (w in listOf(-hw, hw)) {
            val gy = l.g(0, w)
            for (yy in gy + 1..top) l.put(0, w, yy, if (yy == gy + 1 || yy == top) accent else main)
            if (!light.isAir) l.put(0, w, top + 2, light, opt = true)
        }
        for (w in -hw..hw) {
            l.put(0, w, top + 1, main)
            // (room under it: nothing of the land or a tree in the way)
            for (yy in top - 1..top) if (abs(w) < hw && !l.free(0, w, yy) && !b.plan.containsKey(l.p(0, w, yy).asLong())) return b.no("something under the arch")
        }
        l.put(0, 0, top + 2, accent)
        l.put(0, 0, top, lantern(soul = b.zone == "ghost" || b.zone == "poison", hanging = true), opt = true)
        // the habitat's banners on the pillars, both ways
        banner(zoneType(b.zone), l.back)?.let { st -> for (w in listOf(-hw, hw)) l.put(-1, w, top - 1, st, opt = true) }
        banner(zoneType(b.zone), l.fwd)?.let { st -> for (w in listOf(-hw, hw)) l.put(1, w, top - 1, st, opt = true) }
        // paw prints worn into the path under it
        val paving = dec(if (b.zone == "ground" || b.zone == "water") DC.PAW_PAVING_SAND else DC.PAW_PAVING, bs(Blocks.COBBLESTONE))
        for (w in -1..1) {
            val x = l.x(0, w); val z = l.z(0, w)
            val gy = b.level.getHeight(net.minecraft.world.level.levelgen.Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, x, z) - 1
            val cur = b.level.getBlockState(BlockPos(x, gy, z))
            if (gy == b.ctx.target(x, z) && BiomeDresser.isNatural(cur) && cur.fluidState.isEmpty && b.column(x, z)) b.ground(BlockPos(x, gy, z), paving)
        }
        // the habitat's own paving worn into the path a few steps past the arch: only on the path's middle, thinning out
        // the further in it goes
        DC.PATH_TILES[b.zone]?.let { r ->
            val tiles = dec(r, paving)
            for (a in 1..4) for (w in -(hw - 1)..(hw - 1)) {
                val x = l.x(a, w); val z = l.z(a, w)
                if (b.ctx.route(x, z) > 1.3) continue
                if (Math.floorMod(x * 73 + z * 31, 10) >= 8 - a * 2) continue
                val gy = b.level.getHeight(net.minecraft.world.level.levelgen.Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, x, z) - 1
                val cur = b.level.getBlockState(BlockPos(x, gy, z))
                if (gy == b.ctx.target(x, z) && BiomeDresser.isNatural(cur) && cur.fluidState.isEmpty && b.column(x, z)) b.ground(BlockPos(x, gy, z), tiles)
            }
        }
        // the welcome, facing the way you come in
        val t = timber(b)
        sign(b, l.p(-1, 0, top + 1), t.sign, l.back, listOf("", "Welcome to", "the ${com.rickygamer28.sanctuary.life.Residents.zoneName(b.zone)}", ""))
        // the habitat's statue beside the left pillar
        val sw = -(hw + 2)
        b.dry(l.x(0, sw), l.z(0, sw))?.let { g -> if (b.ctx.route(l.x(0, sw), l.z(0, sw)) >= 2.6) l.put(0, sw, g + 1, statue(zoneType(b.zone), l.back, accent), opt = true) }
        // the signpost beside the right pillar
        val pw = hw + 2
        val pg = b.dry(l.x(0, pw), l.z(0, pw))
        if (pg != null && b.ctx.route(l.x(0, pw), l.z(0, pw)) >= 2.6 && (1..3).all { l.free(0, pw, pg + it) }) {
            for (yy in pg + 1..pg + 3) l.put(0, pw, yy, log(t.stripped))
            // (a lamp on top of it)
            if (l.free(0, pw, pg + 4)) l.put(0, pw, pg + 4, if (b.zone == "ghost" || b.zone == "poison") lantern(true) else habitatLamp(b.zone), opt = true)
            val post = l.p(0, pw, pg)
            val others = s.habitats.keys.filter { it != b.zone && it in s.unlocked }.mapNotNull { z ->
                val hb = s.habitats[z] ?: return@mapNotNull null
                Triple(z, hb.x, hb.z)
            }.sortedBy { (_, hx, hz) -> (hx - post.x).toLong() * (hx - post.x) + (hz - post.z).toLong() * (hz - post.z) }.take(3)
            val used = HashSet<Pair<Direction, Int>>()
            for ((i, o) in others.withIndex()) {
                val (z, hx, hz) = o
                val d = Direction.getNearest((hx - post.x).toDouble(), 0.0, (hz - post.z).toDouble())
                val face = d.clockWise
                val yy = pg + 3 - i
                if (!used.add(face to yy)) continue
                val dist = sqrt(((hx - post.x) * (hx - post.x) + (hz - post.z) * (hz - post.z)).toDouble()).roundToInt()
                val at = BlockPos(post.x, yy, post.z).relative(face)
                val arm = runCatching { DC.textBlock(DC.DIRECTION_BOARD, face, com.rickygamer28.sanctuary.block.PathStyle.of(b.zone)) }.getOrNull()
                // (an arm of the signpost pointing the way: the habitat, and how far)
                if (arm != null) {
                    val lines = listOf(com.rickygamer28.sanctuary.life.Residents.zoneName(z), "$dist blocks →")
                    if (b.put(at, arm, optional = true)) b.after += { level -> DC.write(level, at, lines) }
                } else sign(b, at, t.sign, face, listOf("", com.rickygamer28.sanctuary.life.Residents.zoneName(z), "$dist blocks →", ""))
            }
        }
        return b.ok
    }
}
