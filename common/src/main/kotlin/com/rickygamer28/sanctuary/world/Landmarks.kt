package com.rickygamer28.sanctuary.world

import com.rickygamer28.sanctuary.SanctuaryDimension
import com.rickygamer28.sanctuary.data.Sanctuary
import net.minecraft.core.BlockPos
import net.minecraft.core.Direction
import net.minecraft.core.registries.Registries
import net.minecraft.data.worldgen.features.TreeFeatures
import net.minecraft.resources.ResourceKey
import net.minecraft.server.level.ServerLevel
import net.minecraft.util.RandomSource
import net.minecraft.world.level.block.Block
import net.minecraft.world.level.block.Blocks
import net.minecraft.world.level.block.ChainBlock
import net.minecraft.world.level.block.LeavesBlock
import net.minecraft.world.level.block.RotatedPillarBlock
import net.minecraft.world.level.block.state.BlockState
import net.minecraft.world.level.levelgen.Heightmap
import net.minecraft.world.level.levelgen.feature.ConfiguredFeature
import kotlin.math.abs
import kotlin.math.sqrt

/**
 * One special landmark in the middle of every biome, built once the biome is awake:
 * a Great Tree, a desert pyramid, an amethyst spire, a haunted tower, a dojo arena…
 * Routes lead to them from the hub (see BiomeDresser).
 */
object Landmarks {
    private const val FLAGS = Block.UPDATE_CLIENTS
    private const val G = SanctuaryDimension.GROUND_Y
    const val RADIUS = 8

    private fun b(block: Block): BlockState = block.defaultBlockState()
    private fun leaves(block: Block): BlockState = block.defaultBlockState().setValue(LeavesBlock.PERSISTENT, true)

    /** Names shown in the Journal. */
    private val NAMES = mapOf(
        "water" to "a palm island", "grass" to "the Great Tree", "bug" to "a giant hollow stump", "fairy" to "a fairy fountain",
        "fire" to "the Eternal Flame", "ground" to "an ancient pyramid", "rock" to "a stone arch", "fighting" to "a dojo arena",
        "dragon" to "the Dragon's Spire", "dark" to "a shadow obelisk", "ghost" to "a haunted tower", "poison" to "a giant mushroom grove",
        "psychic" to "an amethyst spire", "steel" to "an old radio tower", "electric" to "a power line", "ice" to "a frozen spire",
        // the custom types'
        "shadow" to "a shadow gate", "crystal" to "a crystal geode", "cosmic" to "a fallen meteorite", "light" to "a sun pillar",
        "digital" to "a crashed satellite", "nuclear" to "an old reactor", "plastic" to "a toy tower", "slime" to "a slime mound",
        "sound" to "a great bell", "wind" to "a windmill", "blood" to "a crimson altar", "eldritch" to "a sculk portal",
    )

    /** The zones with a landmark: the habitats in the ring, and the custom types' sub-biomes (in their middle). */
    private fun landmarkZones(s: Sanctuary, ring: List<String>): List<String> =
        ring + s.customSubs.keys.filter { it !in ring && ZoneLayout.customPocket(s, it)?.let { p -> p.sub && p.live(s) } == true }

    /** Stored for a biome whose landmark is part of the terrain itself (the volcano): nothing to protect. */
    const val NONE = Long.MIN_VALUE

    /** Is (x, z) on a landmark? The terrain builder leaves those columns alone. */
    fun near(s: Sanctuary, x: Int, z: Int): Boolean = within(s.landmarks, x, z) || within(s.staleLandmarks, x, z)

    private fun within(marks: Map<String, Long>, x: Int, z: Int): Boolean {
        for ((k, v) in marks) {
            if (v == NONE) continue
            val p = BlockPos.of(v)
            val dx = p.x - x
            val dz = p.z - z
            // (a big town building keeps more ground round it)
            val r = TownBuildings.reachOf(k)
            if (dx * dx + dz * dz <= r * r) return true
        }
        return false
    }

    /** Builds at most one missing landmark whose area is loaded. */
    /** Cleans up old landmark spots. Runs even while the valley is being built, so old spots never block it. */
    fun maintain(level: ServerLevel, s: Sanctuary) {
        fixVolcano(s)
        // built before the landmarks were reworked: each is taken down and put up again in its newer form
        if (s.landmarkStyle < 2) {
            s.landmarkStyle = 2
            for ((zone, packed) in s.landmarks.entries.toList()) {
                if (packed == NONE || TownBuildings.isBuilding(zone)) continue
                s.landmarks.remove(zone)
                s.staleLandmarks[zone] = packed
            }
        }
        relocate(level, s, ZoneLayout.ring(s))
    }

    fun tick(level: ServerLevel, s: Sanctuary) {
        val ring = ZoneLayout.ring(s)
        if (s.staleLandmarks.isNotEmpty()) return
        var built = 0
        for (zone in landmarkZones(s, ring)) {
            if (zone !in s.unlocked || s.landmarks.containsKey(zone) || s.staleLandmarks.containsKey(zone)) continue
            val (ax, az) = ZoneLayout.anchor(s, zone, ring)
            if (!loadedAround(level, ax, az, RADIUS + 2)) continue
            val variant = BiomeDresser.variantOf(s, zone)
            val base = BlockPos(ax, level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, ax, az) - 1, az)
            val random = RandomSource.create(s.seed xor zone.hashCode().toLong())
            if (zone == "fire") { s.landmarks[zone] = NONE; continue } // the volcano is the landmark
            runCatching { build(level, s, zone, variant, base, random) }.onFailure { com.rickygamer28.sanctuary.CobblemonSanctuary.LOGGER.warn("Sanctuary: landmark {} failed: {}", zone, it.toString()) }
            s.landmarks[zone] = base.asLong()
            NAMES[zone]?.let { s.logEvent("${it.replaceFirstChar { c -> c.uppercase() }} rose in the ${com.rickygamer28.sanctuary.life.Residents.zoneName(zone)}.") }
            // (a few in one go, so the valley's landmarks don't trickle in one every two seconds)
            if (++built >= 3) return
        }
    }

    /**
     * Older versions saved the volcano's crater as the Fire landmark, so after the valley grew, the old crater
     * was protected and stood there as a pillar. Forget it and let the builder reshape that spot.
     */
    private fun fixVolcano(s: Sanctuary) {
        val pos = s.landmarks["fire"] ?: return
        if (pos == NONE) return
        s.landmarks["fire"] = NONE
        val p = BlockPos.of(pos)
        for (dx in -RADIUS - 2..RADIUS + 2) for (dz in -RADIUS - 2..RADIUS + 2) {
            val idx = ColumnOrder.indexOf(p.x + dx - s.center.x, p.z + dz - s.center.z)
            if (idx >= 0) s.dressed.clear(idx)
        }
        run { Trace.rebuild("volcano fix"); s.generationDirty = true }
    }

    private fun loadedAround(level: ServerLevel, x: Int, z: Int, r: Int) =
        listOf(-r, r).all { dx -> listOf(-r, r).all { dz -> level.hasChunk((x + dx) shr 4, (z + dz) shr 4) } }

    /**
     * When the valley grows, the middle of every biome moves outwards. A landmark left at the old spot would keep
     * its old ground (it's protected from reshaping), so it ends up on a pillar or in a pit: take it down,
     * let the builder reshape the spot, and build it again in the new middle of its biome.
     */
    private fun relocate(level: ServerLevel, s: Sanctuary, ring: List<String>): Boolean {
        val candidates = s.staleLandmarks.entries.map { Triple(it.key, it.value, true) } + s.landmarks.entries.map { Triple(it.key, it.value, false) }
        for ((zone, packed, stale) in candidates) {
            if (packed == NONE) { if (stale) s.staleLandmarks.remove(zone); continue }
            // the town's buildings stay where they are (they're taken down only when the town is rebuilt)
            if (!stale && TownBuildings.isBuilding(zone)) continue
            val p = BlockPos.of(packed)
            val (ax, az) = ZoneLayout.anchor(s, zone, ring)
            val dx = (p.x - ax).toDouble()
            val dz = (p.z - az).toDouble()
            if (!stale && zone in landmarkZones(s, ring) && dx * dx + dz * dz <= 12.0 * 12.0) continue
            val r = maxOf(RADIUS, TownBuildings.reachOf(zone)) + 2
            if (!loadedAround(level, p.x, p.z, r)) continue
            // a town building's machines (the Fusion Lab's Fuser and chambers…) go quietly first: no parts left about
            if (TownBuildings.isBuilding(zone)) {
                ModBuildings.removeMachines(level, s.fixtures.remove(zone.removePrefix(TownBuildings.PREFIX)).orEmpty(), p, r)
                s.fixtures.remove("decor:" + zone.removePrefix(TownBuildings.PREFIX))
            }
            // take down everything built above the landmark's floor, and turn the floor back into plain ground
            // (trees as a whole; the leaves of trees standing outside stay, so they aren't cut in half)
            BiomeDresser.removeTreesIn(level, p, r, p.y + 1, minOf(level.maxBuildHeight - 1, p.y + 120))
            for (ox in -r..r) for (oz in -r..r) {
                if (ox * ox + oz * oz > r * r) continue
                Trace.note(p.x + ox, p.z + oz, "landmark $zone taken down to ${p.y}")
                // all the way up: spires and towers can be tall (their tops used to be left floating)
                for (y in p.y + 1..minOf(level.maxBuildHeight - 1, p.y + 120)) {
                    val pos = BlockPos(p.x + ox, y, p.z + oz)
                    val st = level.getBlockState(pos)
                    if (!st.isAir && !st.`is`(net.minecraft.tags.BlockTags.LEAVES) && !st.`is`(com.rickygamer28.sanctuary.registry.ModContent.EGG_NEST.get()) &&
                        !st.`is`(com.rickygamer28.sanctuary.registry.ModContent.SANCTUARY_CORE.get())) level.setBlock(pos, b(Blocks.AIR), FLAGS)
                }
                val floor = BlockPos(p.x + ox, p.y, p.z + oz)
                if (!BiomeDresser.isNatural(level.getBlockState(floor))) level.setBlock(floor, b(Blocks.STONE), FLAGS)
            }
            BiomeDresser.removeLooseLeaves(level, p, r + 8, p.y, minOf(level.maxBuildHeight - 1, p.y + 60))
            if (stale) s.staleLandmarks.remove(zone) else s.landmarks.remove(zone)
            s.litLandmarks.remove(zone)
            for (ox in -r - 2..r + 2) for (oz in -r - 2..r + 2) {
                val idx = ColumnOrder.indexOf(p.x + ox - s.center.x, p.z + oz - s.center.z)
                if (idx >= 0) { s.dressed.clear(idx); s.meadow.clear(idx) }
            }
            run { Trace.rebuild("landmark moved"); s.generationDirty = true }
            return true
        }
        return false
    }

    /** Every block the landmarks are built of (they belong in the valley: the cleanup leaves them be). */
    val BLOCKS: Set<Block> by lazy { setOf(
        Blocks.AIR, Blocks.ALLIUM, Blocks.AMETHYST_BLOCK, Blocks.AMETHYST_CLUSTER, Blocks.ANDESITE, Blocks.AZURE_BLUET,
        Blocks.BEE_NEST, Blocks.BELL, Blocks.BLACKSTONE, Blocks.BLUE_ICE, Blocks.BONE_BLOCK, Blocks.BROWN_MUSHROOM,
        Blocks.BROWN_MUSHROOM_BLOCK, Blocks.BUDDING_AMETHYST, Blocks.CACTUS, Blocks.CALCITE, Blocks.CHAIN, Blocks.CHERRY_LEAVES,
        Blocks.CHERRY_LOG, Blocks.CHISELED_POLISHED_BLACKSTONE, Blocks.CHISELED_SANDSTONE, Blocks.CHISELED_STONE_BRICKS,
        Blocks.CHISELED_TUFF_BRICKS, Blocks.COARSE_DIRT, Blocks.COBBLED_DEEPSLATE, Blocks.COBBLESTONE, Blocks.COBWEB,
        Blocks.COCOA, Blocks.CORNFLOWER, Blocks.CRACKED_DEEPSLATE_BRICKS, Blocks.CRACKED_DEEPSLATE_TILES,
        Blocks.CRACKED_POLISHED_BLACKSTONE_BRICKS, Blocks.CRACKED_STONE_BRICKS, Blocks.CRIMSON_NYLIUM, Blocks.CRIMSON_ROOTS,
        Blocks.CRYING_OBSIDIAN, Blocks.CUT_SANDSTONE, Blocks.CYAN_TERRACOTTA, Blocks.DANDELION, Blocks.DARK_OAK_LOG,
        Blocks.DARK_OAK_PLANKS, Blocks.DARK_OAK_SLAB, Blocks.DARK_OAK_STAIRS, Blocks.DAYLIGHT_DETECTOR, Blocks.DEAD_BUSH,
        Blocks.DECORATED_POT, Blocks.DEEPSLATE, Blocks.DEEPSLATE_BRICKS, Blocks.DEEPSLATE_TILES, Blocks.DIRT, Blocks.DRAGON_HEAD,
        Blocks.END_ROD, Blocks.END_STONE, Blocks.FERN, Blocks.FLOWERING_AZALEA_LEAVES, Blocks.GILDED_BLACKSTONE,
        Blocks.GLASS_PANE, Blocks.GRASS_BLOCK, Blocks.GRAVEL, Blocks.HAY_BLOCK, Blocks.ICE, Blocks.IRON_BARS, Blocks.IRON_BLOCK,
        Blocks.JUNGLE_LEAVES, Blocks.JUNGLE_LOG, Blocks.LANTERN, Blocks.LIGHTNING_ROD, Blocks.LIGHT_BLUE_CONCRETE,
        Blocks.LILY_OF_THE_VALLEY, Blocks.LIME_CONCRETE, Blocks.LIME_STAINED_GLASS, Blocks.MANGROVE_PLANKS,
        Blocks.MANGROVE_STAIRS, Blocks.MOSSY_COBBLESTONE, Blocks.MOSSY_STONE_BRICKS, Blocks.MOSSY_STONE_BRICK_WALL,
        Blocks.MOSS_BLOCK, Blocks.MOSS_CARPET, Blocks.MUD, Blocks.MUSHROOM_STEM, Blocks.MYCELIUM, Blocks.NETHERRACK,
        Blocks.NETHER_WART_BLOCK, Blocks.OAK_LEAVES, Blocks.OAK_LOG, Blocks.OAK_WOOD, Blocks.OBSIDIAN, Blocks.OCHRE_FROGLIGHT,
        Blocks.OXEYE_DAISY, Blocks.PACKED_ICE, Blocks.PEARLESCENT_FROGLIGHT, Blocks.PINK_PETALS, Blocks.PINK_TERRACOTTA,
        Blocks.PINK_TULIP, Blocks.PODZOL, Blocks.POLISHED_ANDESITE, Blocks.POLISHED_BLACKSTONE,
        Blocks.POLISHED_BLACKSTONE_BRICKS, Blocks.POLISHED_BLACKSTONE_BRICK_SLAB, Blocks.POLISHED_BLACKSTONE_BRICK_STAIRS,
        Blocks.POLISHED_BLACKSTONE_WALL, Blocks.POLISHED_DEEPSLATE, Blocks.POLISHED_DIORITE, Blocks.POLISHED_DIORITE_SLAB,
        Blocks.POLISHED_TUFF, Blocks.POPPY, Blocks.QUARTZ_BLOCK, Blocks.QUARTZ_PILLAR, Blocks.QUARTZ_SLAB, Blocks.QUARTZ_STAIRS,
        Blocks.REDSTONE_LAMP, Blocks.RED_CONCRETE, Blocks.RED_MUSHROOM, Blocks.RED_MUSHROOM_BLOCK, Blocks.RED_NETHER_BRICKS,
        Blocks.RED_NETHER_BRICK_STAIRS, Blocks.ROOTED_DIRT, Blocks.SAND, Blocks.SANDSTONE, Blocks.SANDSTONE_STAIRS, Blocks.SCULK,
        Blocks.SCULK_CATALYST, Blocks.SHORT_GRASS, Blocks.SHROOMLIGHT, Blocks.SLIME_BLOCK, Blocks.SMOOTH_BASALT,
        Blocks.SMOOTH_SANDSTONE, Blocks.SMOOTH_STONE, Blocks.SNOW, Blocks.SNOW_BLOCK, Blocks.SOUL_CAMPFIRE, Blocks.SOUL_LANTERN,
        Blocks.SOUL_SOIL, Blocks.SPRUCE_FENCE, Blocks.SPRUCE_LOG, Blocks.SPRUCE_PLANKS, Blocks.SPRUCE_SLAB, Blocks.STONE,
        Blocks.STONE_BRICKS, Blocks.STONE_BRICK_SLAB, Blocks.STONE_BRICK_STAIRS, Blocks.STRIPPED_JUNGLE_LOG,
        Blocks.STRIPPED_MANGROVE_LOG, Blocks.STRIPPED_OAK_LOG, Blocks.STRIPPED_SPRUCE_LOG, Blocks.SUGAR_CANE, Blocks.TARGET,
        Blocks.TORCH, Blocks.TUFF, Blocks.TUFF_BRICKS, Blocks.TUFF_BRICK_WALL, Blocks.VERDANT_FROGLIGHT, Blocks.WATER,
        Blocks.WAXED_COPPER_BLOCK, Blocks.WAXED_CUT_COPPER, Blocks.WAXED_EXPOSED_COPPER, Blocks.WAXED_EXPOSED_COPPER_GRATE,
        Blocks.WAXED_EXPOSED_CUT_COPPER_SLAB, Blocks.WAXED_WEATHERED_CUT_COPPER, Blocks.WHITE_TERRACOTTA, Blocks.WHITE_TULIP,
        Blocks.WHITE_WOOL, Blocks.WITHER_ROSE, Blocks.YELLOW_CARPET, Blocks.YELLOW_CONCRETE,
    ) }

    /** The zones with a landmark of their own (for the showcase pictures). */
    fun showcaseZones(): List<String> = NAMES.keys.filter { it != "fire" }

    /** Builds [zone]'s landmark at [base] (for the showcase pictures, outside any valley). */
    fun showcase(level: ServerLevel, zone: String, base: BlockPos, seed: Long) =
        build(level, null, zone, 0, base, RandomSource.create(seed xor zone.hashCode().toLong()))

    // ------------------------------------------------------------------ helpers

    private class B(val level: ServerLevel, val base: BlockPos, val random: RandomSource) {
        fun set(dx: Int, dy: Int, dz: Int, st: BlockState) { level.setBlock(base.offset(dx, dy, dz), st, FLAGS) }
        fun get(dx: Int, dy: Int, dz: Int): BlockState = level.getBlockState(base.offset(dx, dy, dz))
        fun soft(dx: Int, dy: Int, dz: Int, st: BlockState) {
            val p = base.offset(dx, dy, dz)
            val cur = level.getBlockState(p)
            if ((cur.isAir || cur.canBeReplaced()) && cur.fluidState.isEmpty) level.setBlock(p, st, FLAGS)
        }
        /** Sets [st] only where there's air or a plant (never over the landmark's own blocks). */
        fun air(dx: Int, dy: Int, dz: Int) = get(dx, dy, dz).let { it.isAir || it.canBeReplaced() && it.fluidState.isEmpty }
        fun rnd(n: Int) = random.nextInt(n)
        fun chance(p: Double) = random.nextDouble() < p
        fun <T> pick(vararg xs: T): T = xs[random.nextInt(xs.size)]

        fun clear(r: Int, h: Int) {
            // trees in the way go as a whole (not sliced); trees outside just reaching in with their leaves stay
            BiomeDresser.removeTreesIn(level, base, r, base.y - 4, base.y + h)
            for (dx in -r..r) for (dz in -r..r) for (dy in -3..h) {
                if (dx * dx + dz * dz > r * r) continue
                val p = base.offset(dx, dy, dz)
                val st = level.getBlockState(p)
                if (!st.isAir && !st.`is`(net.minecraft.tags.BlockTags.LEAVES) && st.fluidState.isEmpty && (st.canBeReplaced() || st.`is`(net.minecraft.tags.BlockTags.FLOWERS)))
                    level.setBlock(p, b(Blocks.AIR), FLAGS)
            }
        }

        /** The top of the natural ground in column (dx, dz), as a height over the base (null: water, or not ground). */
        fun ground(dx: Int, dz: Int): Int? {
            val x = base.x + dx
            val z = base.z + dz
            val y = level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, x, z) - 1
            val st = level.getBlockState(BlockPos(x, y, z))
            // (only bare ground: never under a route's lamp or paving)
            if (!BiomeDresser.isNatural(st) || !st.fluidState.isEmpty) return null
            return y - base.y
        }

        /**
         * Fits the land to the landmark: level at the base's height out to [pad], then sloping back to the land
         * around it by the landmark's edge (no pedestal standing out of a slope, no pit dug into one). The ground
         * keeps its own blocks (grass, sand, snow…).
         */
        fun settle(pad: Double, edge: Double = RADIUS.toDouble()) {
            val ri = edge.toInt()
            for (dx in -ri..ri) for (dz in -ri..ri) {
                val d = sqrt((dx * dx + dz * dz).toDouble())
                if (d > edge) continue
                val g = ground(dx, dz) ?: continue
                val t = if (d <= pad) 0.0 else BiomeDresser.smoothstep((d - pad) / (edge - pad))
                val want = Math.round(g * t).toInt()
                if (want == g) continue
                val top = get(dx, g, dz).let { if (BiomeDresser.isNatural(it) && it.fluidState.isEmpty) it else b(Blocks.GRASS_BLOCK) }
                val under = get(dx, g - 1, dz).let { if (BiomeDresser.isNatural(it) && it.fluidState.isEmpty && !it.`is`(Blocks.GRASS_BLOCK)) it else b(Blocks.DIRT) }
                if (want > g) {
                    for (y in g until want) set(dx, y, dz, under)
                    set(dx, want, dz, top)
                    // (a plant buried by it goes)
                    if (!get(dx, want + 1, dz).isAir && get(dx, want + 1, dz).canBeReplaced()) set(dx, want + 1, dz, b(Blocks.AIR))
                } else {
                    for (y in want + 1..g + 2) {
                        val st = get(dx, y, dz)
                        if (y <= g || st.canBeReplaced() && st.fluidState.isEmpty) set(dx, y, dz, b(Blocks.AIR))
                    }
                    set(dx, want, dz, top)
                }
            }
        }

        /** A paved floor of radius [r] at the base height (on the settled ground: filled down if anything is under it). */
        fun floor(r: Int, top: (Int, Int) -> BlockState, fill: BlockState) {
            for (dx in -r..r) for (dz in -r..r) {
                if (dx * dx + dz * dz > r * r + r) continue
                set(dx, 0, dz, top(dx, dz))
                for (dy in -1 downTo -8) {
                    val p = base.offset(dx, dy, dz)
                    val st = level.getBlockState(p)
                    if (!st.isAir && st.fluidState.isEmpty && !st.canBeReplaced()) break
                    level.setBlock(p, fill, FLAGS)
                }
            }
        }
        /** Down from (dx, dy, dz) to the ground: a post or wall standing where the land falls away. */
        fun down(dx: Int, dy: Int, dz: Int, st: BlockState) {
            var y = dy
            var n = 0
            while (n++ < 12) {
                val cur = get(dx, y, dz)
                if (!(cur.isAir || cur.canBeReplaced() || !cur.fluidState.isEmpty)) break
                set(dx, y, dz, st)
                y--
            }
        }
        fun column(dx: Int, dz: Int, from: Int, h: Int, st: BlockState) { for (dy in from until from + h) set(dx, dy, dz, st) }
        fun blob(cx: Int, cy: Int, cz: Int, r: Double, st: BlockState) {
            val ri = r.toInt() + 1
            for (dx in -ri..ri) for (dy in -ri..ri) for (dz in -ri..ri) {
                if (dx * dx + dy * dy + dz * dz <= r * r) soft(cx + dx, cy + dy, cz + dz, st)
            }
        }
        /** A leafy cluster: round, a little ragged at its edge, flatter than tall. */
        fun crown(cx: Double, cy: Double, cz: Double, r: Double, st: BlockState, flat: Double = 1.35) {
            val ri = r.toInt() + 2
            for (dx in -ri..ri) for (dy in -ri..ri) for (dz in -ri..ri) {
                val x = Math.floor(cx).toInt() + dx
                val y = Math.floor(cy).toInt() + dy
                val z = Math.floor(cz).toInt() + dz
                val ex = x + 0.5 - cx
                val ey = (y + 0.5 - cy) * flat
                val ez = z + 0.5 - cz
                val d = sqrt(ex * ex + ey * ey + ez * ez)
                if (d <= r - random.nextDouble() * 0.9) soft(x, y, z, st)
            }
        }
        /** A line of blocks from one point to another ([r] > 0: that thick). */
        fun line(x0: Double, y0: Double, z0: Double, x1: Double, y1: Double, z1: Double, st: BlockState, r: Double = 0.0, softly: Boolean = false) {
            val n = maxOf(1, (maxOf(abs(x1 - x0), abs(y1 - y0), abs(z1 - z0)) * 2).toInt())
            for (i in 0..n) {
                val f = i.toDouble() / n
                val x = x0 + (x1 - x0) * f
                val y = y0 + (y1 - y0) * f
                val z = z0 + (z1 - z0) * f
                if (r <= 0.0) {
                    val bx = Math.floor(x).toInt(); val by = Math.floor(y).toInt(); val bz = Math.floor(z).toInt()
                    if (softly) soft(bx, by, bz, st) else set(bx, by, bz, st)
                } else {
                    val ri = r.toInt() + 1
                    for (dx in -ri..ri) for (dy in -ri..ri) for (dz in -ri..ri) {
                        val bx = Math.floor(x).toInt() + dx; val by = Math.floor(y).toInt() + dy; val bz = Math.floor(z).toInt() + dz
                        val ex = bx + 0.5 - x; val ey = by + 0.5 - y; val ez = bz + 0.5 - z
                        if (ex * ex + ey * ey + ez * ez <= r * r) { if (softly) soft(bx, by, bz, st) else set(bx, by, bz, st) }
                    }
                }
            }
        }
        fun feature(key: ResourceKey<ConfiguredFeature<*, *>>, dx: Int, dz: Int) {
            runCatching {
                val y = level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, base.x + dx, base.z + dz)
                level.registryAccess().registryOrThrow(Registries.CONFIGURED_FEATURE).getHolder(key).ifPresent {
                    it.value().place(level, level.chunkSource.generator, random, BlockPos(base.x + dx, y, base.z + dz))
                }
            }
        }
        /** A tapered spike, wide at the bottom. */
        fun spike(r0: Double, h: Int, st: (Int) -> BlockState) {
            for (dy in 1..h) {
                val r = r0 * (1 - (dy - 1).toDouble() / h) + 0.4
                val ri = r.toInt() + 1
                for (dx in -ri..ri) for (dz in -ri..ri) if (dx * dx + dz * dz <= r * r) set(dx, dy, dz, st(dy))
            }
        }
        /** A shard leaning out from (x, 1, z): thick at its foot, to a point. */
        fun shard(x: Double, z: Double, lx: Double, lz: Double, h: Int, r0: Double, st: (Int) -> BlockState, from: Int = 1) {
            for (i in 0 until h) {
                val f = i.toDouble() / h
                val r = r0 * (1 - f) + 0.35
                val cx = x + lx * i
                val cz = z + lz * i
                val ri = r.toInt() + 1
                for (dx in -ri..ri) for (dz in -ri..ri) {
                    val bx = Math.floor(cx).toInt() + dx
                    val bz = Math.floor(cz).toInt() + dz
                    val ex = bx + 0.5 - cx
                    val ez = bz + 0.5 - cz
                    if (ex * ex + ez * ez <= r * r) set(bx, from + i, bz, st(i))
                }
            }
        }
        /** Wildflowers (or any plants) scattered over the ground between two distances from the middle. */
        fun scatter(rIn: Double, rOut: Double, n: Int, plants: List<BlockState>) {
            repeat(n) {
                val a = random.nextDouble() * Math.PI * 2
                val r = rIn + random.nextDouble() * (rOut - rIn)
                val dx = Math.round(Math.sin(a) * r).toInt()
                val dz = Math.round(Math.cos(a) * r).toInt()
                val g = ground(dx, dz) ?: return@repeat
                val below = get(dx, g, dz)
                if (plants.first().block is net.minecraft.world.level.block.BushBlock && !below.`is`(net.minecraft.tags.BlockTags.DIRT) && !below.`is`(Blocks.GRASS_BLOCK) && !below.`is`(net.minecraft.tags.BlockTags.SAND)) return@repeat
                soft(dx, g + 1, dz, plants[random.nextInt(plants.size)])
            }
        }
        /** Swaps the top of the ground for [st] in patches between two distances (gravel scree, moss, sand drifts). */
        fun patches(rIn: Double, rOut: Double, n: Int, st: BlockState) {
            repeat(n) {
                val a = random.nextDouble() * Math.PI * 2
                val r = rIn + random.nextDouble() * (rOut - rIn)
                val cx = Math.round(Math.sin(a) * r).toInt()
                val cz = Math.round(Math.cos(a) * r).toInt()
                for (dx in -1..1) for (dz in -1..1) {
                    if (abs(dx) + abs(dz) == 2 && random.nextBoolean()) continue
                    val g = ground(cx + dx, cz + dz) ?: continue
                    set(cx + dx, g, cz + dz, st)
                }
            }
        }
        fun stair(dx: Int, dy: Int, dz: Int, block: Block, facing: Direction, top: Boolean = false) =
            set(dx, dy, dz, b(block).setValue(net.minecraft.world.level.block.StairBlock.FACING, facing)
                .setValue(net.minecraft.world.level.block.StairBlock.HALF, if (top) net.minecraft.world.level.block.state.properties.Half.TOP else net.minecraft.world.level.block.state.properties.Half.BOTTOM))
        fun slab(dx: Int, dy: Int, dz: Int, block: Block, top: Boolean = false) =
            set(dx, dy, dz, b(block).setValue(net.minecraft.world.level.block.SlabBlock.TYPE, if (top) net.minecraft.world.level.block.state.properties.SlabType.TOP else net.minecraft.world.level.block.state.properties.SlabType.BOTTOM))
        fun log(dx: Int, dy: Int, dz: Int, block: Block, axis: Direction.Axis) = set(dx, dy, dz, b(block).setValue(RotatedPillarBlock.AXIS, axis))
        /** A little boulder of mixed stone, sitting in the ground. */
        fun boulder(cx: Int, cz: Int, r: Double, stones: List<BlockState>) {
            val g = ground(cx, cz) ?: return
            val ri = r.toInt() + 1
            for (dx in -ri..ri) for (dy in -1..ri) for (dz in -ri..ri) {
                val d = sqrt((dx * dx + (dy * 1.3) * (dy * 1.3) + dz * dz).toDouble())
                if (d <= r - random.nextDouble() * 0.5) set(cx + dx, g + dy, cz + dz, stones[random.nextInt(stones.size)])
            }
        }
    }

    // ------------------------------------------------------------------ the landmarks

    private fun build(level: ServerLevel, s: Sanctuary?, zone: String, variant: Int, base: BlockPos, random: RandomSource) {
        build0(level, s, zone, variant, base, random)
        // stairs take their corner shapes, fences, walls, panes and bars join up with what's beside them
        runCatching { Shapes.settleBox(level, base.offset(-13, -3, -13), base.offset(13, 44, 13)) }
    }

    private fun build0(level: ServerLevel, @Suppress("UNUSED_PARAMETER") s: Sanctuary?, zone: String, @Suppress("UNUSED_PARAMETER") variant: Int, base: BlockPos, random: RandomSource) {
        val c = B(level, base, random)
        when (zone) {
            "water" -> palmIsland(c)
            "grass" -> greatTree(c)
            "bug" -> hollowStump(c)
            "fairy" -> fairyFountain(c)
            "fire" -> {} // the volcano itself is the landmark
            "ground" -> pyramid(c)
            "rock" -> stoneArch(c)
            "fighting" -> dojoArena(c)
            "dragon" -> dragonSpire(c)
            "dark" -> obelisk(c)
            "ghost" -> hauntedTower(c)
            "poison" -> mushroomGrove(c)
            "psychic" -> amethystSpire(c)
            "steel" -> radioTower(c)
            "electric" -> powerLine(c)
            "ice" -> frozenSpire(c)
            "shadow" -> shadowGate(c)
            "crystal" -> crystalGeode(c)
            "cosmic" -> meteorite(c)
            "light" -> sunPillar(c)
            "digital" -> satellite(c)
            "nuclear" -> reactor(c)
            "plastic" -> toyTower(c)
            "slime" -> slimeMound(c)
            "sound" -> greatBell(c)
            "wind" -> windmill(c)
            "blood" -> crimsonAltar(c)
            "eldritch" -> sculkPortal(c)
            // a type this doesn't know: a crystal spike in its palette's colours
            else -> {
                val p = CustomTypes.palette(zone)
                c.clear(5, 14)
                c.settle(4.0)
                c.floor(3, { _, _ -> b(p.top) }, b(p.filler))
                c.spike(2.5, 9) { dy -> if (dy % 3 == 0) b(p.rock) else b(p.crystal) }
                for (i in 0 until 3) { val a = i * 2.1; c.shard(Math.sin(a) * 3.0, Math.cos(a) * 3.0, Math.sin(a) * 0.25, Math.cos(a) * 0.25, 4, 0.9, { b(p.crystal) }) }
            }
        }
    }

    // ------------------------------------------------------------------ the habitats' landmarks

    private fun palmIsland(c: B) {
        // a sandy island out of the lake (or a dune on land), not quite round
        val r = 6.5
        val wob = DoubleArray(16) { 0.8 + c.random.nextDouble() * 0.45 }
        fun edge(dx: Int, dz: Int): Double {
            val a = (Math.atan2(dz.toDouble(), dx.toDouble()) + Math.PI) / (2 * Math.PI) * 16
            val i = a.toInt() % 16
            val f = a - Math.floor(a)
            return r * (wob[i] * (1 - f) + wob[(i + 1) % 16] * f)
        }
        for (dx in -8..8) for (dz in -8..8) {
            val d = sqrt((dx * dx + dz * dz).toDouble())
            val e = edge(dx, dz)
            if (d > e) continue
            val top = G + if (d < e - 3.0) 1 else 0
            val x = c.base.x + dx
            val z = c.base.z + dz
            // down to the lake bed, however deep it is (so the island never floats)
            var bed = G - 6
            while (bed > c.level.minBuildHeight + 1) {
                val st = c.level.getBlockState(BlockPos(x, bed - 1, z))
                if (!st.isAir && st.fluidState.isEmpty && !st.canBeReplaced()) break
                bed--
            }
            for (y in bed..top) {
                val p = BlockPos(x, y, z)
                val st = c.level.getBlockState(p)
                if (st.isAir || !st.fluidState.isEmpty || st.canBeReplaced() || y == top) c.level.setBlock(p, if (y == top && d < e - 3.5) b(Blocks.GRASS_BLOCK) else b(Blocks.SAND), FLAGS)
            }
            for (y in top + 1..top + 3) { val p = BlockPos(x, y, z); if (!c.level.getBlockState(p).fluidState.isEmpty || c.level.getBlockState(p).canBeReplaced()) c.level.setBlock(p, b(Blocks.AIR), FLAGS) }
        }
        val y0 = G + 1 - c.base.y
        // two curved palms leaning apart, one tall, one shorter
        fun palm(x0: Int, z0: Int, h: Int, lean: Direction) {
            val log = b(Blocks.JUNGLE_LOG)
            var tx = x0
            var tz = z0
            for (i in 1..h) {
                if (i == h / 2 || i == h - 2) { tx += lean.stepX; tz += lean.stepZ }
                c.set(tx, y0 + i, tz, log)
            }
            val top = y0 + h + 1
            val leaf = leaves(Blocks.JUNGLE_LEAVES)
            c.set(tx, top, tz, leaf)
            for (d in Direction.Plane.HORIZONTAL) {
                for (k in 1..3) c.soft(tx + d.stepX * k, top - (if (k == 3) 1 else 0), tz + d.stepZ * k, leaf)
                c.soft(tx + d.stepX * 3, top - 2, tz + d.stepZ * 3, leaf)
                c.soft(tx + d.stepX * 4, top - 2, tz + d.stepZ * 4, leaf)
            }
            for ((dx, dz) in listOf(1 to 1, -1 to 1, 1 to -1, -1 to -1)) { c.soft(tx + dx, top, tz + dz, leaf); c.soft(tx + dx * 2, top - 1, tz + dz * 2, leaf) }
            c.soft(tx + lean.stepX, top - 1, tz + lean.stepZ, b(Blocks.COCOA).setValue(net.minecraft.world.level.block.CocoaBlock.FACING, lean.opposite))
        }
        palm(0, 0, 8, Direction.EAST)
        palm(-2, 1, 6, Direction.NORTH)
        // driftwood, rocks in the shallows, reeds and a beach plant or two
        // (on the sand: only where the island's top is there)
        for (i in 0..3) if (c.get(2 + i, y0 - 1, -3).`is`(Blocks.SAND) && c.air(2 + i, y0, -3)) c.log(2 + i, y0, -3, Blocks.STRIPPED_JUNGLE_LOG, Direction.Axis.X)
        for ((dx, dz) in listOf(-6 to 2, 5 to 4, -3 to -6)) for (k in 0..1) {
            val x = dx + k
            val g = c.ground(x, dz) ?: continue
            if (g < y0 - 1) c.set(x, g + 1, dz, c.pick(b(Blocks.MOSSY_COBBLESTONE), b(Blocks.STONE), b(Blocks.COBBLESTONE)))
        }
        c.scatter(2.0, 4.0, 6, listOf(b(Blocks.SHORT_GRASS), b(Blocks.FERN)))
        c.scatter(4.5, 6.0, 5, listOf(b(Blocks.SUGAR_CANE)))
    }

    private fun greatTree(c: B) {
        c.clear(9, 32)
        c.settle(5.0)
        val wood = b(Blocks.OAK_WOOD)
        val h = 15
        // a thick trunk, flaring at its foot
        for (dx in 0..1) for (dz in 0..1) c.column(dx, dz, 1, h, wood)
        for ((dx, dz) in listOf(-1 to 0, -1 to 1, 2 to 0, 2 to 1, 0 to -1, 1 to -1, 0 to 2, 1 to 2)) c.column(dx, dz, 1, 2 + c.rnd(3), wood)
        // roots: out over the ground and down into it
        for (i in 0 until 7) {
            val a = i * Math.PI * 2 / 7 + c.random.nextDouble() * 0.4
            val len = 3.5 + c.random.nextDouble() * 2.5
            val ex = 0.5 + Math.sin(a) * len
            val ez = 0.5 + Math.cos(a) * len
            c.line(0.5 + Math.sin(a) * 1.4, 1.5, 0.5 + Math.cos(a) * 1.4, ex, 0.5, ez, wood)
            if (c.chance(0.5)) c.soft(Math.floor(ex).toInt(), 1, Math.floor(ez).toInt(), b(Blocks.MOSS_CARPET))
        }
        // limbs climbing out of the trunk, each with its own crown of leaves
        val leaf = leaves(Blocks.OAK_LEAVES)
        val n = 6
        for (i in 0 until n) {
            val a = i * Math.PI * 2 / n + c.random.nextDouble() * 0.5
            val y = 8.0 + (i % 3) * 2 + c.random.nextDouble()
            val len = 5.0 + c.random.nextDouble() * 2.0
            val ex = 0.5 + Math.sin(a) * len
            val ez = 0.5 + Math.cos(a) * len
            val ey = y + 3.0 + c.random.nextDouble() * 2
            c.line(0.5 + Math.sin(a), y, 0.5 + Math.cos(a), ex, ey, ez, wood)
            c.crown(ex, ey + 1.0, ez, 3.4 + c.random.nextDouble() * 0.6, leaf)
            if (i % 2 == 0) c.soft(Math.floor(0.5 + Math.sin(a) * len * 0.5).toInt(), Math.floor(y + 1.5).toInt() - 1, Math.floor(0.5 + Math.cos(a) * len * 0.5).toInt() - 0, b(Blocks.BEE_NEST))
        }
        c.crown(0.5, h + 2.5, 0.5, 5.6, leaf)
        c.crown(0.5, h + 5.5, 0.5, 3.6, leaf)
        // under it: moss among the roots, and a meadow round about
        c.patches(1.5, 3.5, 5, b(Blocks.MOSS_BLOCK))
        c.scatter(2.0, 4.0, 10, listOf(b(Blocks.MOSS_CARPET), b(Blocks.FERN)))
        c.scatter(4.5, 8.0, 22, listOf(b(Blocks.POPPY), b(Blocks.DANDELION), b(Blocks.AZURE_BLUET), b(Blocks.OXEYE_DAISY), b(Blocks.SHORT_GRASS), b(Blocks.SHORT_GRASS)))
    }

    private fun hollowStump(c: B) {
        c.clear(8, 12)
        c.settle(5.5)
        val bark = b(Blocks.OAK_WOOD)
        // its rim: ragged, high on one side, broken low on the other
        val phase = c.random.nextDouble() * Math.PI * 2
        for (dx in -5..5) for (dz in -5..5) {
            val d = sqrt((dx * dx + dz * dz).toDouble())
            if (d > 4.4 || d < 3.0) continue
            val a = Math.atan2(dz.toDouble(), dx.toDouble())
            val h = (4.5 + 2.2 * Math.sin(a + phase) + c.random.nextDouble() * 1.6).toInt().coerceAtLeast(2)
            c.column(dx, dz, 1, h, bark)
            if (c.chance(0.7)) c.soft(dx, 1 + h, dz, b(Blocks.MOSS_CARPET))
            // shelf fungus on the outside
            if (d > 3.9 && h > 3 && c.chance(0.18)) {
                val ox = if (abs(dx) >= abs(dz)) Integer.signum(dx) else 0
                val oz = if (abs(dz) > abs(dx)) Integer.signum(dz) else 0
                c.soft(dx + ox, 2 + c.rnd(h - 2), dz + oz, b(Blocks.BROWN_MUSHROOM_BLOCK))
            }
        }
        // a way in, on the low side
        val da = -phase - Math.PI / 2
        for (k in 3..4) for (h in 1..3) { val x = Math.round(Math.cos(da) * k).toInt(); val z = Math.round(Math.sin(da) * k).toInt(); c.set(x, h, z, b(Blocks.AIR)) }
        // inside: rotten wood, moss and mushrooms
        for (dx in -3..3) for (dz in -3..3) if (dx * dx + dz * dz <= 8) c.set(dx, 0, dz, if (c.chance(0.4)) b(Blocks.ROOTED_DIRT) else b(Blocks.MOSS_BLOCK))
        for ((dx, dz) in listOf(1 to -1, -1 to 1, 0 to 2, -2 to -1)) c.soft(dx, 1, dz, c.pick(b(Blocks.BROWN_MUSHROOM), b(Blocks.RED_MUSHROOM), b(Blocks.MOSS_CARPET)))
        // roots running out into the ground
        for (i in 0 until 6) {
            val a = i * Math.PI / 3 + c.random.nextDouble() * 0.4
            c.line(Math.sin(a) * 4.0, 1.4, Math.cos(a) * 4.0, Math.sin(a) * 6.8, 0.4, Math.cos(a) * 6.8, bark)
        }
        // a fallen log beside it, mossy, with a mushroom or two
        val fz = -6
        for (k in -1..3) {
            val g = c.ground(k + 2, fz) ?: continue
            c.log(k + 2, g + 1, fz, Blocks.OAK_LOG, Direction.Axis.X)
            if (c.chance(0.5)) c.soft(k + 2, g + 2, fz, if (c.chance(0.5)) b(Blocks.MOSS_CARPET) else b(Blocks.RED_MUSHROOM))
        }
        c.soft(5, 4, 0, b(Blocks.BEE_NEST))
        c.scatter(5.5, 8.0, 12, listOf(b(Blocks.FERN), b(Blocks.SHORT_GRASS), b(Blocks.BROWN_MUSHROOM)))
    }

    private fun fairyFountain(c: B) {
        c.clear(8, 8)
        c.settle(6.0)
        c.floor(5, { dx, dz ->
            val d = dx * dx + dz * dz
            when { d <= 12 -> b(Blocks.CALCITE); (dx + dz) % 2 == 0 -> b(Blocks.POLISHED_DIORITE); else -> b(Blocks.MOSS_BLOCK) }
        }, b(Blocks.DIRT))
        // the pool, rimmed with slabs; a stepped spout in its middle, the water running down it
        for (dx in -3..3) for (dz in -3..3) {
            val d = dx * dx + dz * dz
            if (d <= 5) { c.set(dx, -1, dz, b(Blocks.CALCITE)); c.set(dx, 0, dz, b(Blocks.WATER)) }
            else if (d <= 10) c.slab(dx, 1, dz, Blocks.POLISHED_DIORITE_SLAB)
        }
        c.column(0, 0, 0, 3, b(Blocks.CALCITE))
        c.set(0, 3, 0, b(Blocks.WATER))
        // flowering arches over the paths in, and glowing posts between them
        for (d in Direction.Plane.HORIZONTAL) {
            val side = d.clockWise
            for (k in listOf(-2, 2)) {
                val x = d.stepX * 6 + side.stepX * k
                val z = d.stepZ * 6 + side.stepZ * k
                c.column(x, z, 1, 3, b(Blocks.CHERRY_LOG))
            }
            for (k in -2..2) c.soft(d.stepX * 6 + side.stepX * k, 4, d.stepZ * 6 + side.stepZ * k, leaves(Blocks.CHERRY_LEAVES))
            for (k in listOf(-1, 1)) c.soft(d.stepX * 6 + side.stepX * k, 5, d.stepZ * 6 + side.stepZ * k, leaves(Blocks.FLOWERING_AZALEA_LEAVES))
            val px = (d.stepX + side.stepX) * 4
            val pz = (d.stepZ + side.stepZ) * 4
            c.set(px, 1, pz, b(Blocks.CALCITE)); c.set(px, 2, pz, b(Blocks.END_ROD))
        }
        c.scatter(6.5, 8.0, 18, listOf(b(Blocks.PINK_TULIP), b(Blocks.ALLIUM), b(Blocks.LILY_OF_THE_VALLEY), b(Blocks.PINK_PETALS)))
        for ((dx, dz) in listOf(-4 to -1, 4 to 1, 1 to 4, -1 to -4)) c.soft(dx, 1, dz, b(Blocks.PINK_PETALS))
    }

    private fun pyramid(c: B) {
        c.clear(8, 10)
        c.settle(7.0)
        c.floor(7, { _, _ -> b(Blocks.SAND) }, b(Blocks.SANDSTONE))
        // stepped, with smooth edges and a band of carved stone half way up
        for (layer in 0..5) {
            val r = 5 - layer
            for (dx in -r..r) for (dz in -r..r) {
                val edge = abs(dx) == r || abs(dz) == r
                val st = when {
                    layer == 3 && edge && (dx + dz) % 2 == 0 -> b(Blocks.CHISELED_SANDSTONE)
                    edge && c.chance(0.15) -> b(Blocks.SMOOTH_SANDSTONE)
                    edge -> b(Blocks.CUT_SANDSTONE)
                    else -> b(Blocks.SANDSTONE)
                }
                c.set(dx, layer + 1, dz, st)
            }
        }
        c.set(0, 7, 0, b(Blocks.CHISELED_SANDSTONE))
        // steps up the front, and a doorway into a little chamber
        for (k in 0..4) c.stair(0, k + 1, 5 - k + 1, Blocks.SANDSTONE_STAIRS, Direction.NORTH)
        for (k in 0..4) c.set(0, k + 1, 5 - k, b(Blocks.CUT_SANDSTONE))
        for (dz in 2..5) for (dy in 1..2) c.set(-2, dy, dz, b(Blocks.AIR))
        c.set(-2, 3, 5, b(Blocks.CHISELED_SANDSTONE))
        for (dx in -3..-1) for (dz in -1..1) for (dy in 1..2) c.set(dx, dy, dz, b(Blocks.AIR))
        c.set(-2, 1, 0, b(Blocks.DECORATED_POT))
        c.set(-3, 1, -1, b(Blocks.TORCH))
        // sand blown up against its sides
        for (dx in -7..7) for (dz in -7..7) {
            val m = maxOf(abs(dx), abs(dz))
            if (m == 6 && c.chance(0.55)) c.soft(dx, 1, dz, b(Blocks.SAND))
            if (m == 5 && c.chance(0.35) && c.air(dx, 2, dz)) c.soft(dx, 2, dz, b(Blocks.SAND))
        }
        // two worn obelisks out front, and the desert's own plants
        for (dx in listOf(-3, 3)) {
            c.column(dx, 7, 1, 3, b(Blocks.CUT_SANDSTONE))
            c.set(dx, 4, 7, b(Blocks.CHISELED_SANDSTONE))
            c.down(dx, 0, 7, b(Blocks.SANDSTONE))
        }
        c.scatter(6.5, 8.0, 5, listOf(b(Blocks.DEAD_BUSH)))
        for ((dx, dz) in listOf(-7 to -3, 6 to -5)) { val g = c.ground(dx, dz) ?: continue; if (c.get(dx, g, dz).`is`(net.minecraft.tags.BlockTags.SAND)) c.column(dx, dz, g + 1, 1 + c.rnd(2), b(Blocks.CACTUS)) }
    }

    private fun stoneArch(c: B) {
        c.clear(8, 14)
        c.settle(5.5)
        val stones = listOf(b(Blocks.STONE), b(Blocks.STONE), b(Blocks.ANDESITE), b(Blocks.COBBLESTONE), b(Blocks.TUFF))
        fun stone() = stones[c.rnd(stones.size)]
        // two legs, thick at the foot and leaning in
        for (side in listOf(-1, 1)) for (dy in -1..8) {
            val r = 1.9 - dy * 0.09
            val cx = side * (4.6 - dy * 0.18)
            val ri = r.toInt() + 1
            for (dx in -ri..ri) for (dz in -ri..ri) {
                val bx = Math.floor(cx).toInt() + dx
                val ex = bx + 0.5 - cx
                val ez = dz + 0.0
                if (ex * ex + ez * ez * 1.3 <= r * r - c.random.nextDouble() * 0.6) c.set(bx, dy, dz, stone())
            }
        }
        // the span: a curve, thick in the middle of each leg, thinner over the gap
        for (i in -60..60) {
            val x = i / 10.0
            val y = 9.6 - x * x / 14.0
            val r = 1.15 + (abs(x) / 6.0) * 0.5
            val ri = r.toInt() + 1
            for (dy in -ri..ri) for (dz in -ri..ri) {
                val by = Math.floor(y).toInt() + dy
                val ey = by + 0.5 - y
                if (ey * ey + dz * dz * 0.75 <= r * r) c.set(Math.floor(x).toInt(), by, dz, stone())
            }
        }
        // moss over the top, scree at the feet, a few boulders about
        for (dx in -6..6) for (dz in -2..2) for (dy in 12 downTo 2) {
            if (c.get(dx, dy, dz).isAir && !c.get(dx, dy - 1, dz).isAir && c.get(dx, dy - 1, dz).fluidState.isEmpty && c.get(dx, dy - 1, dz).isSolid) {
                if (c.chance(0.55)) c.set(dx, dy, dz, b(Blocks.MOSS_CARPET))
                break
            }
        }
        c.patches(3.0, 6.5, 6, b(Blocks.GRAVEL))
        c.boulder(-2, 6, 1.4, stones)
        c.boulder(6, -4, 1.1, stones)
        c.boulder(-6, -5, 1.6, stones)
        c.scatter(5.5, 8.0, 8, listOf(b(Blocks.SHORT_GRASS), b(Blocks.FERN)))
    }

    private fun dojoArena(c: B) {
        c.clear(9, 8)
        c.settle(7.5)
        c.floor(7, { dx, dz ->
            val d = dx * dx + dz * dz
            when { d <= 2 -> b(Blocks.CHISELED_STONE_BRICKS); d >= 36 -> b(Blocks.STONE_BRICKS); d in 9..12 -> b(Blocks.POLISHED_ANDESITE); (dx + dz) % 2 == 0 -> b(Blocks.SMOOTH_STONE); else -> b(Blocks.POLISHED_ANDESITE) }
        }, b(Blocks.STONE))
        // a low rim of slabs round the ring, broken by the four ways in
        for (dx in -7..7) for (dz in -7..7) {
            val d = dx * dx + dz * dz
            if (d in 44..56 && abs(dx) > 1 && abs(dz) > 1) c.slab(dx, 1, dz, Blocks.STONE_BRICK_SLAB)
        }
        for (i in 0 until 8) {
            val a = i * Math.PI / 4 + Math.PI / 8
            val dx = Math.round(Math.sin(a) * 6.5).toInt()
            val dz = Math.round(Math.cos(a) * 6.5).toInt()
            c.column(dx, dz, 1, 3, b(Blocks.STRIPPED_SPRUCE_LOG))
            c.set(dx, 4, dz, b(Blocks.SPRUCE_SLAB))
            c.set(dx, 3, dz, b(Blocks.STRIPPED_SPRUCE_LOG))
            c.soft(dx, 5, dz, b(Blocks.LANTERN))
        }
        // a torii gate on the side facing the hub
        val z = 7
        for (dx in listOf(-2, 2)) { c.column(dx, z, 1, 4, b(Blocks.STRIPPED_MANGROVE_LOG)); c.down(dx, 0, z, b(Blocks.STONE_BRICKS)) }
        for (dx in -3..3) c.set(dx, 5, z, b(Blocks.MANGROVE_PLANKS))
        c.stair(-4, 5, z, Blocks.MANGROVE_STAIRS, Direction.EAST, top = true)
        c.stair(4, 5, z, Blocks.MANGROVE_STAIRS, Direction.WEST, top = true)
        for (dx in -2..2) c.log(dx, 4, z, Blocks.STRIPPED_MANGROVE_LOG, Direction.Axis.X)
        // training posts and straw targets by the edge
        for ((dx, dz) in listOf(-4 to -4, 4 to -4)) { c.column(dx, dz, 1, 2, b(Blocks.STRIPPED_OAK_LOG)); c.set(dx, 3, dz, b(Blocks.HAY_BLOCK)) }
        c.set(0, 1, -5, b(Blocks.TARGET))
        c.scatter(8.0, 8.5, 6, listOf(b(Blocks.SHORT_GRASS)))
    }

    private fun dragonSpire(c: B) {
        c.clear(8, 28)
        c.settle(5.5)
        c.floor(4, { dx, dz -> if (dx * dx + dz * dz <= 4) b(Blocks.POLISHED_DEEPSLATE) else if (c.chance(0.3)) b(Blocks.CRACKED_DEEPSLATE_TILES) else b(Blocks.DEEPSLATE_TILES) }, b(Blocks.DEEPSLATE))
        // a jagged spire, twisting a little as it climbs
        val h = 21
        for (dy in 1..h) {
            val r = 3.3 * (1 - (dy - 1).toDouble() / h) + 0.45
            val cx = Math.sin(dy / 5.0) * 0.6
            val cz = Math.cos(dy / 6.0) * 0.6 - 0.6
            val ri = r.toInt() + 1
            for (dx in -ri..ri) for (dz in -ri..ri) {
                val ex = dx + 0.5 - cx - 0.5
                val ez = dz + 0.5 - cz - 0.5
                if (ex * ex + ez * ez <= r * r - c.random.nextDouble() * 0.7)
                    c.set(dx, dy, dz, when { dy % 6 == 0 -> b(Blocks.CRYING_OBSIDIAN); c.chance(0.25) -> b(Blocks.DEEPSLATE_TILES); c.chance(0.15) -> b(Blocks.CRACKED_DEEPSLATE_BRICKS); else -> b(Blocks.DEEPSLATE_BRICKS) })
            }
        }
        c.set(0, h + 1, 0, b(Blocks.DRAGON_HEAD))
        // great ribs curving up out of the ground to it
        for (i in 0 until 5) {
            val a = i * Math.PI * 2 / 5 + 0.3
            var px = Math.sin(a) * 6.5
            var pz = Math.cos(a) * 6.5
            var py = 0.5
            for (k in 0 until 9) {
                val nx = Math.sin(a) * (6.5 - k * 0.45)
                val nz = Math.cos(a) * (6.5 - k * 0.45)
                val ny = 0.5 + k * 1.25 - k * k * 0.04
                c.line(px, py, pz, nx, ny, nz, b(Blocks.BONE_BLOCK))
                px = nx; pz = nz; py = ny
            }
        }
        c.patches(4.5, 7.5, 6, b(Blocks.COBBLED_DEEPSLATE))
        c.scatter(5.0, 8.0, 6, listOf(b(Blocks.DEAD_BUSH)))
    }

    private fun obelisk(c: B) {
        c.clear(8, 18)
        c.settle(5.0)
        c.floor(4, { dx, dz -> if ((dx + dz) % 2 == 0) b(Blocks.POLISHED_BLACKSTONE_BRICKS) else b(Blocks.CRACKED_POLISHED_BLACKSTONE_BRICKS) }, b(Blocks.BLACKSTONE))
        // two steps up to it
        for (dx in -2..2) for (dz in -2..2) c.set(dx, 1, dz, b(Blocks.POLISHED_BLACKSTONE))
        for (dx in -1..1) for (dz in -1..1) c.set(dx, 2, dz, b(Blocks.POLISHED_BLACKSTONE_BRICKS))
        // the shaft, with a glowing vein and a gilded band, to a point
        for (dy in 3..12) for (dx in -1..1) for (dz in -1..1) {
            if (abs(dx) + abs(dz) == 2 && dy > 9) continue
            c.set(dx, dy, dz, when { dx == 0 && dz == 0 -> b(Blocks.POLISHED_BLACKSTONE); dy == 7 -> b(Blocks.GILDED_BLACKSTONE); (dx == 0 || dz == 0) && dy % 4 == 1 -> b(Blocks.CRYING_OBSIDIAN); else -> b(Blocks.POLISHED_BLACKSTONE) })
        }
        c.column(0, 0, 13, 2, b(Blocks.POLISHED_BLACKSTONE))
        c.set(0, 15, 0, b(Blocks.POLISHED_BLACKSTONE_WALL))
        // braziers of soul fire at the corners, and broken pillars in a ring
        for ((dx, dz) in listOf(3 to 3, -3 to 3, 3 to -3, -3 to -3)) { c.set(dx, 1, dz, b(Blocks.POLISHED_BLACKSTONE_WALL)); c.set(dx, 2, dz, b(Blocks.SOUL_CAMPFIRE)) }
        for (i in 0 until 7) {
            val a = i * Math.PI * 2 / 7
            val dx = Math.round(Math.sin(a) * 6.5).toInt()
            val dz = Math.round(Math.cos(a) * 6.5).toInt()
            val g = c.ground(dx, dz) ?: continue
            val h = 1 + c.rnd(3)
            c.column(dx, dz, g + 1, h, if (c.chance(0.5)) b(Blocks.CHISELED_POLISHED_BLACKSTONE) else b(Blocks.POLISHED_BLACKSTONE_BRICKS))
            if (c.chance(0.4)) c.soft(dx + 1, g + 1, dz, b(Blocks.POLISHED_BLACKSTONE_BRICK_SLAB))
        }
        c.scatter(5.0, 8.0, 6, listOf(b(Blocks.WITHER_ROSE), b(Blocks.DEAD_BUSH)))
    }

    private fun hauntedTower(c: B) {
        c.clear(8, 18)
        c.settle(5.5)
        c.floor(4, { _, _ -> if (c.chance(0.3)) b(Blocks.MOSSY_COBBLESTONE) else b(Blocks.COBBLED_DEEPSLATE) }, b(Blocks.STONE))
        val bricks = listOf(b(Blocks.STONE_BRICKS), b(Blocks.STONE_BRICKS), b(Blocks.MOSSY_STONE_BRICKS), b(Blocks.CRACKED_STONE_BRICKS))
        // a round tower, its top broken away on one side
        val phase = c.random.nextDouble() * Math.PI * 2
        for (dx in -4..4) for (dz in -4..4) {
            val d = sqrt((dx * dx + dz * dz).toDouble())
            if (d > 3.6 || d < 2.5) continue
            val a = Math.atan2(dz.toDouble(), dx.toDouble())
            val h = (10.0 + 4.0 * Math.sin(a + phase) + c.random.nextDouble() * 2).toInt()
            for (dy in 1..h) {
                if (dy > 3 && c.chance(0.06)) continue
                c.set(dx, dy, dz, bricks[c.rnd(bricks.size)])
            }
        }
        // a door, windows with bars, a lantern hanging inside, webs
        for (dy in 1..3) c.set(0, dy, 3, b(Blocks.AIR))
        c.stair(0, 4, 3, Blocks.STONE_BRICK_STAIRS, Direction.SOUTH, top = true)
        for (d in Direction.Plane.HORIZONTAL) for (wy in listOf(6, 10)) {
            val x = d.stepX * 3
            val z = d.stepZ * 3
            if (!c.get(x, wy, z).isAir) { c.set(x, wy, z, b(Blocks.IRON_BARS)); c.set(x, wy + 1, z, b(Blocks.IRON_BARS)) }
        }
        c.set(0, 7, 0, b(Blocks.SOUL_LANTERN).setValue(net.minecraft.world.level.block.LanternBlock.HANGING, true))
        // (the chain hangs from a beam across the tower)
        for (dx in -2..2) c.log(dx, 9, 0, Blocks.DARK_OAK_LOG, Direction.Axis.X)
        c.set(0, 8, 0, b(Blocks.CHAIN))
        repeat(8) { c.soft(c.rnd(5) - 2, 3 + c.rnd(8), c.rnd(5) - 2, b(Blocks.COBWEB)) }
        // fallen stones at its foot, and a few graves
        c.patches(4.0, 6.0, 4, b(Blocks.COBBLED_DEEPSLATE))
        for ((dx, dz) in listOf(5 to 3, 6 to 0, 5 to -3, -5 to 4, -6 to 1)) {
            val g = c.ground(dx, dz) ?: continue
            c.set(dx, g + 1, dz, b(Blocks.MOSSY_STONE_BRICK_WALL))
            if (c.chance(0.5)) c.soft(dx + 1, g + 1, dz, b(Blocks.DEAD_BUSH))
        }
        for (k in 0..2) { val g = c.ground(-4 + k, -6) ?: continue; c.soft(-4 + k, g + 1, -6, bricks[c.rnd(bricks.size)]) }
    }

    private fun mushroomGrove(c: B) {
        c.clear(8, 14)
        c.settle(6.0)
        for (dx in -6..6) for (dz in -6..6) if (dx * dx + dz * dz <= 40) { val g = c.ground(dx, dz) ?: continue; c.set(dx, g, dz, if (c.chance(0.25)) b(Blocks.PODZOL) else b(Blocks.MYCELIUM)) }
        // three giant mushrooms of its own: a tall red one, a broad brown one, a small red one
        fun red(x: Int, z: Int, h: Int, r: Int) {
            val g = c.ground(x, z) ?: return
            c.column(x, z, g + 1, h, b(Blocks.MUSHROOM_STEM))
            val top = g + h + 1
            for (dx in -r..r) for (dz in -r..r) {
                val e = maxOf(abs(dx), abs(dz))
                if (e <= r - 1) c.set(x + dx, top, z + dz, b(Blocks.RED_MUSHROOM_BLOCK))
                else if (abs(dx) != abs(dz)) for (dy in 1..2) c.set(x + dx, top - dy, z + dz, b(Blocks.RED_MUSHROOM_BLOCK))
            }
            for (dx in -(r - 1)..(r - 1)) for (dz in -(r - 1)..(r - 1)) if (maxOf(abs(dx), abs(dz)) == r - 1 && abs(dx) != abs(dz)) c.set(x + dx, top, z + dz, b(Blocks.RED_MUSHROOM_BLOCK))
        }
        fun brown(x: Int, z: Int, h: Int, r: Int) {
            val g = c.ground(x, z) ?: return
            c.column(x, z, g + 1, h, b(Blocks.MUSHROOM_STEM))
            for (dx in -r..r) for (dz in -r..r) if (dx * dx + dz * dz <= r * r + 1) c.set(x + dx, g + h + 1, z + dz, b(Blocks.BROWN_MUSHROOM_BLOCK))
        }
        red(0, 0, 9, 4)
        brown(5, 3, 6, 3)
        red(-4, -4, 5, 3)
        c.scatter(2.0, 7.5, 16, listOf(b(Blocks.RED_MUSHROOM), b(Blocks.BROWN_MUSHROOM)))
        c.scatter(6.0, 8.0, 6, listOf(b(Blocks.FERN)))
    }

    private fun amethystSpire(c: B) {
        c.clear(8, 22)
        c.settle(5.0)
        c.floor(4, { dx, dz -> if ((dx * dx + dz * dz) % 3 == 0) b(Blocks.CALCITE) else b(Blocks.SMOOTH_BASALT) }, b(Blocks.CALCITE))
        // a ring of calcite and basalt like the shell of a geode, broken open
        for (dx in -5..5) for (dz in -5..5) {
            val d = sqrt((dx * dx + dz * dz).toDouble())
            if (d in 4.5..5.5 && c.chance(0.6)) { c.set(dx, 1, dz, b(Blocks.SMOOTH_BASALT)); if (c.chance(0.4)) c.set(dx, 2, dz, b(Blocks.CALCITE)) }
        }
        // a cluster of crystal shards, the great one in the middle
        c.shard(0.5, 0.5, 0.0, 0.03, 16, 2.4, { i -> if (i % 5 == 4) b(Blocks.CALCITE) else b(Blocks.AMETHYST_BLOCK) })
        c.set(0, 17, 0, b(Blocks.AMETHYST_CLUSTER))
        for (i in 0 until 5) {
            val a = i * Math.PI * 2 / 5 + 0.4
            val h = 6 + c.rnd(5)
            c.shard(0.5 + Math.sin(a) * 2.4, 0.5 + Math.cos(a) * 2.4, Math.sin(a) * 0.22, Math.cos(a) * 0.22, h, 1.0, { b(Blocks.AMETHYST_BLOCK) })
        }
        for (d in Direction.Plane.HORIZONTAL) {
            c.soft(d.stepX * 4 + d.stepZ, 1, d.stepZ * 4 - d.stepX, b(Blocks.AMETHYST_CLUSTER))
            c.set(d.stepX * 3 - d.stepZ * 3, 1, d.stepZ * 3 + d.stepX * 3, b(Blocks.CALCITE))
            c.set(d.stepX * 3 - d.stepZ * 3, 2, d.stepZ * 3 + d.stepX * 3, b(Blocks.END_ROD))
        }
        c.scatter(5.5, 8.0, 6, listOf(b(Blocks.SHORT_GRASS)))
    }

    private fun radioTower(c: B) {
        c.clear(8, 24)
        c.settle(5.0)
        c.floor(4, { dx, dz -> if (abs(dx) <= 2 && abs(dz) <= 2) b(Blocks.SMOOTH_STONE) else b(Blocks.POLISHED_ANDESITE) }, b(Blocks.STONE))
        val h = 20
        // four legs leaning in, braced every few blocks, then a mast to the top
        for ((sx, sz) in listOf(1 to 1, -1 to 1, 1 to -1, -1 to -1)) {
            c.line(sx * 2.5 + 0.5, 1.0, sz * 2.5 + 0.5, sx * 1.0 + 0.5, 12.0, sz * 1.0 + 0.5, b(Blocks.IRON_BARS))
            c.set(Math.floor(sx * 2.5 + 0.5).toInt(), 0, Math.floor(sz * 2.5 + 0.5).toInt(), b(Blocks.POLISHED_ANDESITE))
        }
        for (y in listOf(4, 8, 12)) {
            val e = if (y == 4) 2 else 1
            for (k in -e..e) {
                c.set(k, y, e, b(Blocks.CHAIN).setValue(ChainBlock.AXIS, Direction.Axis.X)); c.set(k, y, -e, b(Blocks.CHAIN).setValue(ChainBlock.AXIS, Direction.Axis.X))
                c.set(e, y, k, b(Blocks.CHAIN).setValue(ChainBlock.AXIS, Direction.Axis.Z)); c.set(-e, y, k, b(Blocks.CHAIN).setValue(ChainBlock.AXIS, Direction.Axis.Z))
            }
        }
        for (dx in -1..1) for (dz in -1..1) c.set(dx, 13, dz, b(Blocks.WAXED_WEATHERED_CUT_COPPER))
        c.column(0, 0, 14, h - 13, b(Blocks.IRON_BARS))
        c.set(0, h + 1, 0, b(Blocks.LIGHTNING_ROD))
        c.set(0, h - 1, 0, b(Blocks.REDSTONE_LAMP))
        // a dish on the platform, and a little hut at its foot
        c.set(1, 14, 0, b(Blocks.WAXED_EXPOSED_COPPER)); c.set(1, 15, 0, b(Blocks.WAXED_EXPOSED_CUT_COPPER_SLAB))
        c.set(2, 14, 0, b(Blocks.WAXED_EXPOSED_CUT_COPPER_SLAB)); c.set(1, 14, 1, b(Blocks.WAXED_EXPOSED_CUT_COPPER_SLAB))
        for (dx in 4..6) for (dz in -1..1) for (dy in 1..3) {
            val wall = dx == 4 || dx == 6 || abs(dz) == 1
            c.set(dx, dy, dz, if (dy == 3) b(Blocks.WAXED_CUT_COPPER) else if (wall) b(Blocks.WAXED_COPPER_BLOCK) else b(Blocks.AIR))
        }
        c.set(4, 1, 0, b(Blocks.AIR)); c.set(4, 2, 0, b(Blocks.AIR))
        c.set(5, 1, 0, b(Blocks.REDSTONE_LAMP))
        for (dz in -1..1) { c.down(4, 0, dz, b(Blocks.STONE)); c.down(6, 0, dz, b(Blocks.STONE)) }
        c.scatter(5.0, 8.0, 6, listOf(b(Blocks.SHORT_GRASS)))
    }

    private fun powerLine(c: B) {
        c.clear(8, 16)
        c.settle(7.0)
        // two pylons, each four legs to a cross-arm, insulators hanging, cables sagging between
        for (side in listOf(-5, 5)) {
            for ((sx, sz) in listOf(1 to 1, -1 to 1, 1 to -1, -1 to -1)) {
                c.line(side + sx * 1.6 + 0.5, 1.0, sz * 1.6 + 0.5, side + sx * 0.6 + 0.5, 9.0, sz * 0.6 + 0.5, b(Blocks.WAXED_EXPOSED_COPPER_GRATE))
                c.down(Math.floor(side + sx * 1.6 + 0.5).toInt(), 0, Math.floor(sz * 1.6 + 0.5).toInt(), b(Blocks.POLISHED_ANDESITE))
            }
            for (dz in -3..3) c.set(side, 10, dz, b(Blocks.WAXED_CUT_COPPER))
            c.set(side, 11, 0, b(Blocks.LIGHTNING_ROD))
            for (dz in listOf(-3, 3)) c.set(side, 9, dz, b(Blocks.LIGHTNING_ROD).setValue(net.minecraft.world.level.block.LightningRodBlock.FACING, Direction.DOWN))
        }
        for (dz in listOf(-3, 3)) for (dx in -4..4) {
            val sag = if (abs(dx) <= 1) 2 else if (abs(dx) <= 3) 1 else 0
            c.set(dx, 8 - sag, dz, b(Blocks.CHAIN).setValue(ChainBlock.AXIS, Direction.Axis.X))
        }
        // a transformer box beside the line, humming
        for (dx in -1..0) for (dz in 4..5) { c.set(dx, 1, dz, b(Blocks.IRON_BLOCK)); c.set(dx, 2, dz, if (dx == 0 && dz == 4) b(Blocks.REDSTONE_LAMP) else b(Blocks.IRON_BLOCK)) }
        c.set(-1, 3, 4, b(Blocks.LIGHTNING_ROD))
        for (dx in -2..1) c.soft(dx, 1, 6, b(Blocks.YELLOW_CARPET))
        c.scatter(3.0, 8.0, 10, listOf(b(Blocks.SHORT_GRASS), b(Blocks.DANDELION)))
    }

    private fun frozenSpire(c: B) {
        c.clear(8, 24)
        c.settle(5.5)
        c.floor(4, { _, _ -> if (c.chance(0.25)) b(Blocks.PACKED_ICE) else b(Blocks.SNOW_BLOCK) }, b(Blocks.PACKED_ICE))
        // the great spike, with veins of blue ice, and smaller ones leaning out around it
        c.shard(0.5, 0.5, 0.02, -0.03, 19, 3.0, { i -> if (i % 4 == 3) b(Blocks.BLUE_ICE) else b(Blocks.PACKED_ICE) })
        for (i in 0 until 6) {
            val a = i * Math.PI / 3 + c.random.nextDouble() * 0.4
            val h = 4 + c.rnd(6)
            c.shard(0.5 + Math.sin(a) * 3.6, 0.5 + Math.cos(a) * 3.6, Math.sin(a) * 0.2, Math.cos(a) * 0.2, h, 1.1, { j -> if (j == h / 2) b(Blocks.BLUE_ICE) else b(Blocks.PACKED_ICE) })
        }
        // drifts and a frozen pool
        for (dx in -7..7) for (dz in -7..7) {
            val d = dx * dx + dz * dz
            if (d in 20..56 && c.chance(0.4)) { val g = c.ground(dx, dz) ?: continue; c.soft(dx, g + 1, dz, b(Blocks.SNOW).setValue(net.minecraft.world.level.block.SnowLayerBlock.LAYERS, 1 + c.rnd(3))) }
        }
        for ((dx, dz) in listOf(5 to -2, 5 to -1, 6 to -2, 4 to -1)) { val g = c.ground(dx, dz) ?: continue; c.set(dx, g, dz, b(Blocks.ICE)) }
    }

    // ------------------------------------------------------------------ the custom types' landmarks

    private fun shadowGate(c: B) {
        c.clear(8, 14)
        c.settle(6.0)
        c.floor(5, { dx, dz -> if ((dx + dz) % 3 == 0) b(Blocks.SOUL_SOIL) else b(Blocks.BLACKSTONE) }, b(Blocks.BLACKSTONE))
        for (side in listOf(-3, 3)) {
            for (dx in 0..1) for (dz in 0..1) c.column(side + dx - (if (side > 0) 1 else 0), dz, 1, 8, b(Blocks.POLISHED_BLACKSTONE_BRICKS))
            c.set(side, 9, 0, b(Blocks.SOUL_LANTERN))
        }
        for (dx in -4..4) for (dz in 0..1) c.set(dx, 8, dz, b(Blocks.POLISHED_BLACKSTONE))
        c.stair(-5, 8, 0, Blocks.POLISHED_BLACKSTONE_BRICK_STAIRS, Direction.EAST, top = true)
        c.stair(5, 8, 0, Blocks.POLISHED_BLACKSTONE_BRICK_STAIRS, Direction.WEST, top = true)
        // the gate: crying obsidian in the gap
        for (dx in -1..1) for (dy in 1..7) c.set(dx, dy, 0, b(Blocks.CRYING_OBSIDIAN))
        for (dx in -1..1) c.set(dx, 7, 1, b(Blocks.POLISHED_BLACKSTONE_BRICKS))
        c.patches(3.0, 6.5, 4, b(Blocks.SOUL_SOIL))
        for ((dx, dz) in listOf(-2 to 3, 2 to 3, -2 to -2, 2 to -2, 0 to 4, 0 to -3)) c.soft(dx, 1, dz, b(Blocks.WITHER_ROSE))
    }

    private fun crystalGeode(c: B) {
        c.clear(8, 12)
        c.settle(6.5)
        c.floor(6, { _, _ -> b(Blocks.CALCITE) }, b(Blocks.SMOOTH_BASALT))
        // a half-buried shell: smooth basalt, calcite, amethyst inside, open on one side
        val r = 5.5
        for (dx in -6..6) for (dy in 0..6) for (dz in -6..6) {
            val d = sqrt((dx * dx + dy * dy * 1.2 + dz * dz).toDouble())
            if (d > r + 0.5) continue
            if (dz <= -3 && abs(dx) <= 2 && dy in 1..3) { c.set(dx, dy, dz, b(Blocks.AIR)); continue }
            when {
                d > r - 0.5 -> c.set(dx, dy, dz, b(Blocks.SMOOTH_BASALT))
                d > r - 1.5 -> c.set(dx, dy, dz, b(Blocks.CALCITE))
                d > r - 2.5 -> c.set(dx, dy, dz, if (c.chance(0.15)) b(Blocks.BUDDING_AMETHYST) else b(Blocks.AMETHYST_BLOCK))
                dy >= 1 -> c.set(dx, dy, dz, b(Blocks.AIR))
            }
        }
        for ((dx, dz) in listOf(1 to 1, -1 to 2, 2 to -1, -2 to 0, 0 to 2)) c.soft(dx, 1, dz, b(Blocks.AMETHYST_CLUSTER))
        c.set(0, 0, 0, b(Blocks.AMETHYST_BLOCK))
    }

    private fun meteorite(c: B) {
        c.clear(8, 12)
        c.settle(6.5)
        // a scorched little crater
        c.floor(6, { dx, dz -> if (dx * dx + dz * dz <= 12) b(Blocks.BLACKSTONE) else b(Blocks.END_STONE) }, b(Blocks.END_STONE))
        for (dx in -6..6) for (dz in -6..6) {
            val d = dx * dx + dz * dz
            if (d in 22..36) c.soft(dx, 1, dz, b(if ((dx + dz) % 2 == 0) Blocks.END_STONE else Blocks.BLACKSTONE))
        }
        // the rock itself, half sunk in
        for (dx in -3..3) for (dy in 0..4) for (dz in -3..3) {
            val d = dx * dx + (dy - 1) * (dy - 1) * 1.3 + dz * dz
            if (d <= 9.5) c.set(dx, dy, dz, b(if (c.rnd(4) == 0) Blocks.CRYING_OBSIDIAN else Blocks.OBSIDIAN))
        }
        for ((dx, dy, dz) in listOf(Triple(3, 2, 1), Triple(-2, 4, 1), Triple(1, 5, -1), Triple(-3, 2, -2), Triple(0, 3, 3))) c.soft(dx, dy, dz, b(Blocks.END_ROD))
        c.patches(6.5, 8.0, 5, b(Blocks.BLACKSTONE))
    }

    private fun sunPillar(c: B) {
        c.clear(8, 15)
        c.settle(5.5)
        c.floor(5, { dx, dz -> if (dx * dx + dz * dz <= 9) b(Blocks.QUARTZ_BLOCK) else b(Blocks.GRASS_BLOCK) }, b(Blocks.DIRT))
        for (dx in -3..3) for (dz in -3..3) { val d = dx * dx + dz * dz; if (d in 5..9) c.slab(dx, 1, dz, Blocks.QUARTZ_SLAB) }
        for (dx in -1..1) for (dz in -1..1) if (dx * dx + dz * dz <= 1) c.column(dx, dz, 1, 2, b(Blocks.QUARTZ_BLOCK))
        c.column(0, 0, 3, 8, b(Blocks.QUARTZ_PILLAR))
        c.set(0, 11, 0, b(Blocks.PEARLESCENT_FROGLIGHT))
        for (d in Direction.Plane.HORIZONTAL) c.set(d.stepX, 10, d.stepZ, b(Blocks.QUARTZ_STAIRS).setValue(net.minecraft.world.level.block.StairBlock.FACING, d.opposite).setValue(net.minecraft.world.level.block.StairBlock.HALF, net.minecraft.world.level.block.state.properties.Half.TOP))
        c.scatter(5.5, 8.0, 14, listOf(b(Blocks.OXEYE_DAISY), b(Blocks.LILY_OF_THE_VALLEY), b(Blocks.WHITE_TULIP)))
    }

    private fun satellite(c: B) {
        c.clear(8, 10)
        c.settle(6.5)
        c.floor(6, { dx, dz -> if ((dx * 7 + dz * 3) % 5 == 0) b(Blocks.COARSE_DIRT) else b(Blocks.CYAN_TERRACOTTA) }, b(Blocks.DIRT))
        // the body, tipped over and half sunk
        for (dx in -1..1) for (dz in -2..2) for (dy in 0..2) if (!(dy == 2 && abs(dz) == 2)) c.set(dx, dy, dz, b(Blocks.IRON_BLOCK))
        c.set(0, 3, 0, b(Blocks.REDSTONE_LAMP))
        // the solar wings
        for (side in listOf(-1, 1)) for (i in 2..5) for (dz in -1..1) {
            c.set(side * i, 1, dz, b(Blocks.DAYLIGHT_DETECTOR))
            if (i == 2) c.set(side * i, 0, dz, b(Blocks.IRON_BLOCK)) else c.set(side * i, 0, dz, b(Blocks.POLISHED_ANDESITE))
        }
        c.column(0, 2, 3, 3, b(Blocks.IRON_BARS)); c.set(0, 6, 2, b(Blocks.LIGHTNING_ROD))
        c.patches(5.0, 7.5, 4, b(Blocks.COARSE_DIRT))
    }

    private fun reactor(c: B) {
        c.clear(8, 11)
        c.settle(5.5)
        c.floor(5, { dx, dz -> if (dx * dx + dz * dz <= 6) b(Blocks.POLISHED_ANDESITE) else b(Blocks.MOSS_BLOCK) }, b(Blocks.STONE))
        for (dx in -3..3) for (dz in -3..3) {
            val d = dx * dx + dz * dz
            if (d in 6..10) for (dy in 1..5) c.set(dx, dy, dz, b(if (dy == 3) Blocks.IRON_BLOCK else Blocks.SMOOTH_STONE))
            if (d in 6..10 && c.rnd(3) == 0) c.soft(dx, 6, dz, b(Blocks.MOSS_CARPET))
        }
        for (dx in -1..1) for (dz in -1..1) for (dy in 1..3) c.set(dx, dy, dz, b(Blocks.VERDANT_FROGLIGHT))
        for (dx in -1..1) for (dz in -1..1) c.set(dx, 4, dz, b(Blocks.LIME_STAINED_GLASS))
        c.scatter(5.5, 8.0, 8, listOf(b(Blocks.FERN), b(Blocks.SHORT_GRASS)))
    }

    private fun toyTower(c: B) {
        c.clear(8, 14)
        c.settle(5.5)
        c.floor(5, { dx, dz -> if ((dx + dz) % 2 == 0) b(Blocks.PINK_TERRACOTTA) else b(Blocks.WHITE_TERRACOTTA) }, b(Blocks.WHITE_TERRACOTTA))
        val colours = listOf(Blocks.RED_CONCRETE, Blocks.YELLOW_CONCRETE, Blocks.LIGHT_BLUE_CONCRETE, Blocks.LIME_CONCRETE)
        // 2×2×2 blocks stacked, each nudged a little: a leaning tower
        var ox = 0
        for (level in 0..4) {
            val col = colours[level % 4]
            for (dx in 0..1) for (dz in 0..1) for (dy in 0..1) c.set(ox + dx - 1, 1 + level * 2 + dy, dz - 1, b(col))
            if (level % 2 == 1) ox++
        }
        // and a few that fell off
        for ((i, p) in listOf(4 to -3, -4 to 2, 3 to 4).withIndex()) for (dx in 0..1) for (dz in 0..1) c.set(p.first + dx, 1, p.second + dz, b(colours[(i + 1) % 4]))
    }

    private fun slimeMound(c: B) {
        c.clear(8, 9)
        c.settle(5.5)
        c.floor(5, { dx, dz -> if ((dx * dx + dz * dz) % 4 == 0) b(Blocks.MOSS_BLOCK) else b(Blocks.MUD) }, b(Blocks.MUD))
        for (dx in -3..3) for (dy in 0..5) for (dz in -3..3) {
            val wob = (c.random.nextDouble() - 0.5) * 1.2
            val d = dx * dx + dy * dy * 0.9 + dz * dz
            if (d <= 11 + wob) c.set(dx, dy + 1, dz, b(Blocks.SLIME_BLOCK))
        }
        c.set(0, 2, 0, b(Blocks.OCHRE_FROGLIGHT)); c.set(1, 1, 0, b(Blocks.OCHRE_FROGLIGHT))
        c.scatter(5.5, 8.0, 8, listOf(b(Blocks.SHORT_GRASS), b(Blocks.FERN)))
    }

    private fun greatBell(c: B) {
        c.clear(8, 12)
        c.settle(5.0)
        c.floor(4, { dx, dz -> if ((dx + dz) % 2 == 0) b(Blocks.POLISHED_TUFF) else b(Blocks.TUFF_BRICKS) }, b(Blocks.TUFF))
        // the frame
        for (side in listOf(-3, 3)) { c.column(side, 0, 1, 9, b(Blocks.TUFF_BRICK_WALL)); c.set(side, 1, 0, b(Blocks.CHISELED_TUFF_BRICKS)) }
        for (dx in -3..3) c.set(dx, 10, 0, b(Blocks.POLISHED_TUFF))
        c.set(0, 9, 0, b(Blocks.CHAIN))
        // a big bell of copper, open at the bottom, with a real bell under it to ring
        for (dy in 0..3) {
            val r = if (dy == 0) 0 else dy
            for (dx in -r..r) for (dz in -r..r) if (abs(dx) == r || abs(dz) == r) c.set(dx, 8 - dy, dz, b(Blocks.WAXED_CUT_COPPER))
            if (dy == 0) c.set(0, 8, 0, b(Blocks.WAXED_CUT_COPPER))
        }
        c.set(0, 1, 0, b(Blocks.BELL))
        for ((dx, dz) in listOf(2 to 2, -2 to 2, 2 to -2, -2 to -2)) c.soft(dx, 1, dz, b(Blocks.AMETHYST_CLUSTER))
    }

    private fun windmill(c: B) {
        c.clear(8, 18)
        c.settle(5.0)
        c.floor(4, { _, _ -> b(Blocks.GRASS_BLOCK) }, b(Blocks.DIRT))
        // a stone foot, a wooden body, a pointed roof
        for (dx in -2..2) for (dz in -2..2) if (abs(dx) == 2 || abs(dz) == 2) {
            c.column(dx, dz, 1, 2, if (c.chance(0.3)) b(Blocks.MOSSY_COBBLESTONE) else b(Blocks.COBBLESTONE))
            c.column(dx, dz, 3, 7, if (abs(dx) == 2 && abs(dz) == 2) b(Blocks.STRIPPED_SPRUCE_LOG) else b(Blocks.SPRUCE_PLANKS))
        }
        for (dx in -2..2) for (dz in -2..2) c.set(dx, 10, dz, b(Blocks.SPRUCE_PLANKS))
        for (d in Direction.Plane.HORIZONTAL) {
            val side = d.clockWise
            for (k in -3..3) c.stair(d.stepX * 3 + side.stepX * k, 10, d.stepZ * 3 + side.stepZ * k, Blocks.DARK_OAK_STAIRS, d.opposite)
            for (k in -2..2) c.stair(d.stepX * 2 + side.stepX * k, 11, d.stepZ * 2 + side.stepZ * k, Blocks.DARK_OAK_STAIRS, d.opposite)
            for (k in -1..1) c.stair(d.stepX * 1 + side.stepX * k, 12, d.stepZ * 1 + side.stepZ * k, Blocks.DARK_OAK_STAIRS, d.opposite)
        }
        c.set(0, 12, 0, b(Blocks.DARK_OAK_PLANKS)); c.set(0, 13, 0, b(Blocks.DARK_OAK_SLAB))
        c.set(0, 1, 2, b(Blocks.AIR)); c.set(0, 2, 2, b(Blocks.AIR))
        c.set(2, 6, 0, b(Blocks.GLASS_PANE)); c.set(-2, 6, 0, b(Blocks.GLASS_PANE))
        // the sails, a cross of white wool on the front, held by a hub
        c.log(0, 8, -3, Blocks.SPRUCE_LOG, Direction.Axis.Z)
        for (i in 1..5) {
            c.set(i, 8, -4, b(Blocks.WHITE_WOOL)); c.set(-i, 8, -4, b(Blocks.WHITE_WOOL))
            c.set(0, 8 + i, -4, b(Blocks.WHITE_WOOL))
            if (8 - i >= 3) c.set(0, 8 - i, -4, b(Blocks.WHITE_WOOL))
            c.set(i, 9, -4, b(Blocks.SPRUCE_FENCE)); c.set(-i, 7, -4, b(Blocks.SPRUCE_FENCE))
        }
        c.log(0, 8, -4, Blocks.SPRUCE_LOG, Direction.Axis.Z)
        c.scatter(5.0, 8.0, 10, listOf(b(Blocks.SHORT_GRASS), b(Blocks.DANDELION), b(Blocks.CORNFLOWER)))
    }

    private fun crimsonAltar(c: B) {
        c.clear(8, 10)
        c.settle(6.0)
        c.floor(5, { _, _ -> b(Blocks.CRIMSON_NYLIUM) }, b(Blocks.NETHERRACK))
        for (dx in -3..3) for (dz in -3..3) c.set(dx, 1, dz, b(Blocks.RED_NETHER_BRICKS))
        for (dx in -2..2) for (dz in -2..2) c.set(dx, 2, dz, b(Blocks.RED_NETHER_BRICKS))
        for ((dx, dz) in listOf(3 to 3, -3 to 3, 3 to -3, -3 to -3)) { c.column(dx, dz, 2, 4, b(Blocks.NETHER_WART_BLOCK)); c.set(dx, 6, dz, b(Blocks.SHROOMLIGHT)) }
        c.set(0, 3, 0, b(Blocks.SHROOMLIGHT))
        for (d in Direction.Plane.HORIZONTAL) c.stair(d.stepX * 4, 1, d.stepZ * 4, Blocks.RED_NETHER_BRICK_STAIRS, d.opposite)
        c.scatter(5.5, 8.0, 12, listOf(b(Blocks.CRIMSON_ROOTS)))
    }

    private fun sculkPortal(c: B) {
        c.clear(8, 12)
        c.settle(6.5)
        c.floor(6, { dx, dz -> if ((dx * dx + dz * dz) < 20 || c.rnd(3) == 0) b(Blocks.SCULK) else b(Blocks.DEEPSLATE_TILES) }, b(Blocks.DEEPSLATE))
        // an ancient-city frame: deepslate tiles (decoration only; no shriekers)
        for (dx in -4..4) for (dy in 1..8) {
            val edge = abs(dx) >= 3 || dy >= 7
            if (edge) c.set(dx, dy, 0, b(if (abs(dx) == 4 || dy == 8) Blocks.DEEPSLATE_TILES else Blocks.POLISHED_DEEPSLATE))
        }
        for (dx in listOf(-4, 4)) c.set(dx, 9, 0, b(Blocks.SOUL_LANTERN))
        for ((dx, dz) in listOf(-3 to 3, 3 to -3, 2 to 3)) c.set(dx, 1, dz, b(Blocks.SCULK_CATALYST))
        c.patches(6.5, 8.0, 4, b(Blocks.SCULK))
    }
}
