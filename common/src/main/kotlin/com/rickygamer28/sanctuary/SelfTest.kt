package com.rickygamer28.sanctuary

import com.rickygamer28.sanctuary.data.Sanctuary
import com.rickygamer28.sanctuary.data.SanctuaryData
import com.rickygamer28.sanctuary.data.SanctuarySize
import com.rickygamer28.sanctuary.data.SanctuaryState
import com.rickygamer28.sanctuary.world.BiomeDresser
import com.rickygamer28.sanctuary.world.Caves
import com.rickygamer28.sanctuary.world.Dens
import com.rickygamer28.sanctuary.world.Landmarks
import com.rickygamer28.sanctuary.world.SanctuaryGenerator
import com.rickygamer28.sanctuary.world.Trace
import com.rickygamer28.sanctuary.world.ZoneLayout
import net.minecraft.core.BlockPos
import net.minecraft.core.Direction
import net.minecraft.server.MinecraftServer
import net.minecraft.server.level.ServerLevel
import net.minecraft.tags.BlockTags
import net.minecraft.world.level.block.Blocks
import net.minecraft.world.level.block.LeavesBlock
import net.minecraft.world.level.levelgen.Heightmap
import java.io.File
import java.util.UUID

/**
 * A test of the whole valley builder, for development only. It runs when the server is started with
 * `-Dsanctuary.selftest=<SIZE>` and does nothing otherwise.
 *
 * It makes a sanctuary with every habitat awake, lets the builder make it (all waves, cleanup, dens, landmarks),
 * scans every column of the result for problems, then reshapes the valley, builds it again and scans again (most
 * problems come from rebuilding over an older valley). The report goes to `selftest-report.txt`, then the server
 * stops.
 */
object SelfTest {
    private val sizeArg: String? = System.getProperty("sanctuary.selftest")
    /** Only the first build, then the report (a timing test of a big valley). */
    private val firstOnly: Boolean = System.getProperty("sanctuary.selftest.first") == "true"
    val active get() = sizeArg != null

    private var s: Sanctuary? = null
    private var stage = 0
    private var stageStart = 0L
    private var idleSince = -1L
    /** Chunks loaded for the Valley Heart's pieces (see where it's used). */
    private val piecesForced = HashSet<net.minecraft.world.level.ChunkPos>()
    private var startedAt = 0L
    private val report = StringBuilder()
    private const val MAX_STAGE_TICKS = 20L * 60 * 12

    fun isTest(sanctuary: Sanctuary) = s?.id == sanctuary.id

    private fun log(line: String) {
        report.appendLine(line)
        CobblemonSanctuary.LOGGER.info("[selftest] {}", line)
    }

    private var announced = false
    private var housePictures = false

    /** The first valley is built without rivers, then they come (as they do to a world made before them). */
    var riversOff = active

    /** The test's valley keeps its older rivers until it's told (as an update would bring the new ones). */
    var holdRivers = false

    /** Called every server tick (while active). */
    fun tick(server: MinecraftServer) {
        if (!active) return
        val level = SanctuaryDimension.level(server)
        Trace.on = true
        Trace.tick = server.tickCount.toLong()
        if (!announced) { Sampler.start(Thread.currentThread()); announced = true; CobblemonSanctuary.LOGGER.info("[selftest] active, size {}, dimension {}", sizeArg, if (level == null) "MISSING" else "ok") }
        if (level == null) return
        if (sizeArg == "SHOWCASE" || sizeArg == "RIVERS") { riversOff = false; Showcase.tick(server, level, sizeArg); return }
        val data = SanctuaryData.get(server)
        val now = level.gameTime
        val sanctuary = s ?: create(server, level, data, now).also { s = it }
        try {
            Perf.time("generator (all)") { SanctuaryGenerator.tick(level, data, sanctuary) }
        } catch (e: Exception) {
            log("EXCEPTION in generator: $e")
            CobblemonSanctuary.LOGGER.error("[selftest] generator failed", e)
        }
        val busy = SanctuaryGenerator.isGrowing(sanctuary) || SanctuaryGenerator.isRepairing(sanctuary)
        if ((now - stageStart) % 600L == 0L) CobblemonSanctuary.LOGGER.info("[selftest] stage {} at {} s: building {}%, repairing {}, tick {} ms, rebuilt because: {} {}",
            stage, (now - stageStart) / 20, SanctuaryGenerator.progress(sanctuary), SanctuaryGenerator.isRepairing(sanctuary), "%.1f".format(server.currentSmoothedTickTime), Trace.reasons, Trace.lastAt)
        if (busy) idleSince = -1L else if (idleSince < 0) idleSince = now
        val timedOut = now - stageStart > MAX_STAGE_TICKS
        // finished: nothing building, cleaned up, and a minute for dens and landmarks to go up
        // (and the Valley Heart's pieces in the habitats up, or a few minutes more for them)
        val settled = idleSince >= 0 && now - idleSince > 20L * 60 &&
            (!com.rickygamer28.sanctuary.world.HabitatUpgrades.busy(sanctuary) || now - idleSince > 20L * 240)
        if (!settled && !timedOut) return
        // (the Valley Heart's pieces in chunks that unloaded can't be mended: a player walking there loads them.
        // So they're loaded now, as by a player, and the pieces get a few more seconds to be seen to)
        if (!timedOut) {
            val away = com.rickygamer28.sanctuary.world.HabitatUpgrades.unloadedChunks(level, sanctuary).filter { piecesForced.add(it) }
            if (away.isNotEmpty()) {
                for (c in away) level.setChunkForced(c.x, c.z, true)
                idleSince = now - 20L * 60 + 200
                return
            }
        }
        val secs = (now - stageStart) / 20.0
        when (stage) {
            0 -> {
                log("== build 1 (fresh valley, no rivers yet) finished in ${"%.0f".format(secs)} s${if (timedOut) " (TIMED OUT)" else ""}")
                scan(level, sanctuary)
                if (firstOnly) {
                    log("total test time ${(now - startedAt) / 20} s")
                    File("selftest-report.txt").writeText(report.toString())
                    CobblemonSanctuary.LOGGER.info("[selftest] done (first build only), report written")
                    server.halt(false)
                    return
                }
                // the rivers come to the finished valley, as an update brings them to an older world: the check at
                // the next server start digs them in
                riversOff = false
                sanctuary.needsCheck = true
                // (the older rivers first, then the update to the newer ones)
                sanctuary.riverStyle = 1
                // (and its volcano's crater from before it could be walked out of: built again once)
                sanctuary.escapeStyle = 1
                holdRivers = true
                stage = 6
                stageStart = now
                idleSince = -1L
            }
            6 -> {
                log("== after the rivers came (as in an updated world), finished in ${"%.0f".format(secs)} s${if (timedOut) " (TIMED OUT)" else ""}")
                scan(level, sanctuary)
                logRivers(sanctuary)
                // then the update to the newer rivers (and the newer landmarks)
                holdRivers = false
                sanctuary.landmarkStyle = 1
                stage = 7
                stageStart = now
                idleSince = -1L
            }
            7 -> {
                log("== after the rivers were planned again (as in a world updated to the newer rivers), finished in ${"%.0f".format(secs)} s${if (timedOut) " (TIMED OUT)" else ""}")
                scan(level, sanctuary)
                logRivers(sanctuary)
                // reshape and build again over it
                sanctuary.reshape()
                plan(sanctuary)
                stage = 1
                stageStart = now
                idleSince = -1L
            }
            1 -> {
                log("== build 2 (after Reshape) finished in ${"%.0f".format(secs)} s${if (timedOut) " (TIMED OUT)" else ""}")
                scan(level, sanctuary)
                // repair an area, as the button does, and check again
                val c = sanctuary.center
                val n = SanctuaryGenerator.repairArea(level, sanctuary, c.x + sanctuary.size.radius / 2, c.z, 40)
                log("repair-here test: $n columns redone")
                stage = 2
                stageStart = now
                idleSince = -1L
            }
            2 -> {
                log("== after Repair here, finished in ${"%.0f".format(secs)} s${if (timedOut) " (TIMED OUT)" else ""}")
                scan(level, sanctuary)
                // as in play: a valley with a few habitats, the rest waking up later
                sanctuary.reshape()
                plan(sanctuary, FIRST + CUSTOM)
                log("few habitats: ${sanctuary.habitats.keys}")
                stage = 3; stageStart = now; idleSince = -1L
            }
            3 -> {
                log("== build 3 (only ${FIRST.size} habitats awake) finished in ${"%.0f".format(secs)} s${if (timedOut) " (TIMED OUT)" else ""}")
                scan(level, sanctuary)
                wakeTheRest(sanctuary)
                log("woke up: ${ZoneLayout.HABITATS - FIRST.toSet()} (no room for: ${ZoneLayout.HABITATS - sanctuary.habitats.keys})")
                stage = 4; stageStart = now; idleSince = -1L
            }
            4 -> {
                log("== after the rest woke up, finished in ${"%.0f".format(secs)} s${if (timedOut) " (TIMED OUT)" else ""}")
                scan(level, sanctuary)
                // the owner picks other looks for two habitats (as the Region tab's Look button does)
                // (and the fourth look for a few, with the Valley Heart full)
                val fourth = listOf("water", "rock", "ground", "fairy", "ghost", "poison")
                for (zone in fourth + com.rickygamer28.sanctuary.world.ZoneLayout.HUB + CUSTOM.filter { it in sanctuary.habitats } + CUSTOM_POCKETS + CUSTOM_SUBS.keys) {
                    val now0 = BiomeDresser.lookOf(sanctuary, zone)
                    // (the town goes to the Old Kanto village, with its koi ponds)
                    // (the town goes to its fourth look, the Winter village)
                    val next = if (zone == com.rickygamer28.sanctuary.world.ZoneLayout.HUB) com.rickygamer28.sanctuary.world.Remix.INDEX else if (zone in fourth) com.rickygamer28.sanctuary.world.Remix.INDEX else (now0 + 1) % 3
                    if (zone == com.rickygamer28.sanctuary.world.ZoneLayout.HUB) com.rickygamer28.sanctuary.world.TownBuildings.rebuildAll(sanctuary)
                    sanctuary.variants[zone] = next
                    sanctuary.rebuildZones += zone
                    sanctuary.landmarks.remove(zone)?.let { if (it != Long.MIN_VALUE) sanctuary.staleLandmarks[zone] = it }
                    log("look of $zone: $now0 -> $next")
                }
                sanctuary.generationDirty = true
                runCatching { placeTestCrystal(level, sanctuary) }.onFailure { log("raid crystal: FAILED ($it)") }
                stage = 5; stageStart = now; idleSince = -1L
            }
            else -> {
                log("== after changing two looks, finished in ${"%.0f".format(secs)} s${if (timedOut) " (TIMED OUT)" else ""}")
                scan(level, sanctuary)
                try { compatChecks(level, sanctuary) } catch (e: Throwable) { log("EXCEPTION in compatibility checks: $e") }
                log("total test time ${(now - startedAt) / 20} s")
                File("selftest-report.txt").writeText(report.toString())
                CobblemonSanctuary.LOGGER.info("[selftest] done, report written")
                server.halt(false)
            }
        }
    }

    /**
     * Pictures of the valley for a look at it: from above (each block's map colour, shaded by slope, water darker
     * where deeper), and each bridge from the side.
     */
    private fun pictures(level: ServerLevel, s: Sanctuary, name: String) {
        // the landmarks, once all the habitats are awake (and after the looks changed)
        if (name == "stage4" || name == "stage5") runCatching {
            for ((zone, packed) in s.landmarks) {
                if (packed == Long.MIN_VALUE) continue
                val p = BlockPos.of(packed)
                val building = com.rickygamer28.sanctuary.world.TownBuildings.isBuilding(zone)
                if (name == "stage5" && !building) continue
                Showcase.render(level, p.x, p.z, if (building) 16 else 14, p.y - 8, p.y + 30, "selftest-show-$name-${zone.replace(':', '_')}.png", "$name ${zone}")
            }
        }.onFailure { log("pictures of landmarks failed: $it") }
        // the springs and the bridges, drawn from two sides
        runCatching {
            var bridges = 0
            for ((key, p) in s.habitatPieces) {
                val isSpring = key.startsWith("r:")
                val feature = key.startsWith("f:") && name == "stage4"
                if (!isSpring && !feature && !(key.startsWith("b:") && bridges++ < 6)) continue
                val cx = if (p.info.size >= 2) p.info[0] else BlockPos.of(p.blocks[0]).x
                val cz = if (p.info.size >= 2) p.info[1] else BlockPos.of(p.blocks[0]).z
                // (a spring's middle: half way up its stream)
                val (mx, mz) = if (isSpring || feature) p.blocks.map { BlockPos.of(it) }.let { bl -> (bl.sumOf { it.x } / bl.size) to (bl.sumOf { it.z } / bl.size) } else (cx to cz)
                val ys = p.blocks.map { BlockPos.of(it).y }
                val y0 = if (feature) ys.min() - 4 else BiomeDresser.WATER_Y - 5
                val y1 = if (feature) ys.max() + 6 else BiomeDresser.WATER_Y + 22
                Showcase.render(level, mx, mz, if (isSpring) 18 else if (feature) 12 else 20, y0, y1,
                    "selftest-show-$name-${key.replace(':', '_')}.png", "$name $key in ${p.zone}")
            }
        }.onFailure { log("pictures of pieces failed: $it") }
        runCatching {
            val r = s.size.radius + 8
            val n = 2 * r + 1
            val img = java.awt.image.BufferedImage(n, n, java.awt.image.BufferedImage.TYPE_INT_RGB)
            for (dx in -r..r) for (dz in -r..r) {
                val x = s.center.x + dx
                val z = s.center.z + dz
                if (!level.hasChunk(x shr 4, z shr 4)) continue
                val top = level.getHeight(Heightmap.Types.WORLD_SURFACE, x, z) - 1
                val pos = BlockPos(x, top, z)
                val st = level.getBlockState(pos)
                val col = st.getMapColor(level, pos).col
                val shade = if (!st.fluidState.isEmpty) {
                    val floor = level.getHeight(Heightmap.Types.OCEAN_FLOOR, x, z) - 1
                    1.0 - minOf(top - floor, 8) * 0.06
                } else {
                    val north = level.getHeight(Heightmap.Types.WORLD_SURFACE, x, z - 1) - 1
                    if (top > north) 1.15 else if (top < north) 0.8 else 1.0
                }
                fun ch(v: Int) = (v * shade).toInt().coerceIn(0, 255)
                img.setRGB(dx + r, dz + r, (ch(col shr 16 and 255) shl 16) or (ch(col shr 8 and 255) shl 8) or ch(col and 255))
            }
            javax.imageio.ImageIO.write(img, "png", File("selftest-map-$name.png"))
            // each bridge from the side (looking across the river at it), 8 pixels a block
            for (c0 in com.rickygamer28.sanctuary.world.Rivers.crossings(s).take(8)) {
                // (the way the bridge was built)
                val built = s.habitatPieces[c0.key]?.info?.getOrNull(4)?.let { net.minecraft.core.Direction.from2DDataValue(it) } ?: c0.axis
                val c = com.rickygamer28.sanctuary.world.Rivers.Crossing(c0.route, c0.index, c0.x, c0.z, built)
                val side = c.axis.clockWise
                val w0 = BiomeDresser.WATER_Y - 6
                val k = 8
                val pic = java.awt.image.BufferedImage(49 * k, 22 * k, java.awt.image.BufferedImage.TYPE_INT_RGB)
                for (a in -24..24) for (yy in 0 until 22) {
                    val y = w0 + 21 - yy
                    var col = 0x9BC3E6 // sky
                    for (w in -2..6) {
                        val p = BlockPos(c.x + c.axis.stepX * a + side.stepX * w, y, c.z + c.axis.stepZ * a + side.stepZ * w)
                        val st = level.getBlockState(p)
                        if (st.isAir) continue
                        col = st.getMapColor(level, p).col
                        if (!st.fluidState.isEmpty && st.`is`(Blocks.WATER)) col = 0x3F76E4
                        break
                    }
                    for (px in 0 until k) for (py in 0 until k) pic.setRGB((a + 24) * k + px, yy * k + py, if (px == 0 || py == 0) (col shr 1) and 0x7F7F7F else col)
                }
                javax.imageio.ImageIO.write(pic, "png", File("selftest-bridge-$name-${c.route}-${c.index}.png"))
                // and from above at a slant (how it meets the path on both banks)
                runCatching { Showcase.render(level, c.x, c.z, 22, BiomeDresser.WATER_Y - 6, BiomeDresser.WATER_Y + 22, "selftest-bridge3d-$name-${c.route}-${c.index}.png", "${c.key} $name") }
            }
            // the Region page's map, as the player sees it
            runCatching {
                val t = com.rickygamer28.sanctuary.ui.RegionMap.build(s)
                val map = t.getByteArray("map")
                val n = kotlin.math.sqrt(map.size.toDouble()).toInt()
                val colorOf = com.rickygamer28.sanctuary.world.ZoneLayout.HABITATS.withIndex().associate { (k, z) -> (k + 2) to com.rickygamer28.sanctuary.ui.typeColor(z) }
                val px = com.rickygamer28.sanctuary.ui.RegionMapPainter.paint(n, map, t.getByteArray("mapH"), t.getByteArray("mapF"), colorOf)
                val side = n * com.rickygamer28.sanctuary.ui.RegionMapPainter.SCALE
                val pic = java.awt.image.BufferedImage(side, side, java.awt.image.BufferedImage.TYPE_INT_RGB)
                for (yy in 0 until side) for (xx in 0 until side) pic.setRGB(xx, yy, if (px[yy * side + xx] == 0) 0x2E2B25 else px[yy * side + xx] and 0xFFFFFF)
                javax.imageio.ImageIO.write(pic, "png", File("selftest-regionmap-$name.png"))
            }.onFailure { log("region map picture failed: $it") }
            // each river where the land beside it is highest (its valley's sides: sloping, never a wall)
            if (name == "stage7" || name == "stage1") for ((i, rv) in com.rickygamer28.sanctuary.world.Rivers.rivers(s).withIndex().take(4)) {
                var best = -1
                var bestH = Int.MIN_VALUE
                for (j in rv.xs.indices step 12) {
                    val x = kotlin.math.floor(rv.xs[j]).toInt()
                    val z = kotlin.math.floor(rv.zs[j]).toInt()
                    if (kotlin.math.hypot(x - s.center.x.toDouble(), z - s.center.z.toDouble()) > s.size.radius - 20) continue
                    val h = (0 until 8).maxOf { k -> BiomeDresser.baseHeight(s, x + (Math.cos(k * 0.785) * 14).toInt(), z + (Math.sin(k * 0.785) * 14).toInt()) }
                    if (h > bestH) { bestH = h; best = j }
                }
                if (best < 0) continue
                runCatching { Showcase.render(level, kotlin.math.floor(rv.xs[best]).toInt(), kotlin.math.floor(rv.zs[best]).toInt(), 22, BiomeDresser.WATER_Y - 6, BiomeDresser.WATER_Y + 44, "selftest-valley-$name-$i.png", "river $i $name (land up to $bestH)") }
            }
            // each route where it passes a cave mouth, from the side along it (its middle line and behind)
            for (zone in s.habitats.keys.filter { it in s.unlocked }) {
                val pts = BiomeDresser.routePoints(s, zone, 1.0)
                val pi = pts.indexOfFirst { Caves.at(s, kotlin.math.floor(it.x).toInt(), kotlin.math.floor(it.z).toInt())?.mouth == true }
                if (pi < 0) continue
                val rp = pts[pi]
                val ax = if (kotlin.math.abs(rp.dx) >= kotlin.math.abs(rp.dz)) (if (rp.dx > 0) Direction.EAST else Direction.WEST) else (if (rp.dz > 0) Direction.SOUTH else Direction.NORTH)
                val side = ax.clockWise
                val cx = kotlin.math.floor(rp.x).toInt()
                val cz = kotlin.math.floor(rp.z).toInt()
                val y0 = BiomeDresser.targetHeight(s, cx, cz, ZoneLayout.HABITATS) - 12
                val k = 8
                val rows = 28
                val pic = java.awt.image.BufferedImage(49 * k, rows * k, java.awt.image.BufferedImage.TYPE_INT_RGB)
                for (a in -24..24) for (yy in 0 until rows) {
                    val y = y0 + rows - 1 - yy
                    var col = 0x9BC3E6
                    for (w in 0..6) {
                        val p = BlockPos(cx + ax.stepX * a + side.stepX * w, y, cz + ax.stepZ * a + side.stepZ * w)
                        val st = level.getBlockState(p)
                        if (st.isAir) continue
                        col = st.getMapColor(level, p).col
                        if (st.`is`(Blocks.DIRT_PATH) || st.`is`(Blocks.GRAVEL) && BiomeDresser.routeDistance(s, p.x, p.z) < 1.3) col = 0xC08040
                        if (w > 0) col = (col shr 1) and 0x7F7F7F
                        break
                    }
                    for (px in 0 until k) for (py in 0 until k) pic.setRGB((a + 24) * k + px, yy * k + py, if (px == 0 || py == 0) (col shr 1) and 0x7F7F7F else col)
                }
                javax.imageio.ImageIO.write(pic, "png", File("selftest-route-$name-$zone.png"))
            }
        }.onFailure { log("pictures $name: $it") }
    }

    private fun spectacles(level: ServerLevel, s: Sanctuary) {
        val S = com.rickygamer28.sanctuary.life.Spectacles
        log("== events (eruption, meteor, aurora, meteor shower)")
        fun fx() = level.allEntities.count { it.tags.contains(S.TAG) }
        fun lava() = s.tempBlocks.keys.count { !level.getBlockState(BlockPos.of(it)).fluidState.isEmpty }
        val before = s.tempBlocks.size
        val start = level.gameTime
        var t = start
        fun run(ticks: Int) = repeat(ticks) { t++; S.testNow = t; S.tickAt(level, t) }
        S.testNow = t
        try { spectaclesRun(level, s, S, ::run, ::fx, ::lava, before) } finally { S.testNow = null }
    }

    private fun spectaclesRun(level: ServerLevel, s: Sanctuary, S: com.rickygamer28.sanctuary.life.Spectacles, run: (Int) -> Unit, fx: () -> Int, lava: () -> Int, before: Int) {
        log("eruption: ${S.erupt(level, s) ?: "started"}")
        run(140)
        log("eruption after 7 s: ${s.tempBlocks.size - before} blocks changed, ${lava()} of them lava, ${fx()} lava bombs in the air")
        run(500)
        val afterEruption = s.tempBlocks.size
        log("eruption after 32 s: $afterEruption blocks changed, ${lava()} lava, magma ${s.tempBlocks.keys.count { level.getBlockState(BlockPos.of(it)).`is`(Blocks.MAGMA_BLOCK) }}, bombs in the air ${fx()}")
        run(7000)
        log("eruption cooled (6 min later): lava ${lava()}, magma ${s.tempBlocks.keys.count { level.getBlockState(BlockPos.of(it)).`is`(Blocks.MAGMA_BLOCK) }}, basalt ${s.tempBlocks.keys.count { level.getBlockState(BlockPos.of(it)).`is`(Blocks.BASALT) }}, still changed ${s.tempBlocks.size}")
        // a meteor
        val m0 = s.tempBlocks.size
        log("meteor: ${S.meteor(level, s, null) ?: "on its way"}; in the air: ${fx()}")
        run(80)
        val rock = s.meteorites.firstOrNull()?.let { BlockPos.of(it) }
        log("meteor landed: crater ${s.tempBlocks.size - m0} blocks, meteorite ${rock?.let { "${level.getBlockState(it).block} at ${it.toShortString()}" } ?: "MISSING"}, in the air ${fx()}")
        // the aurora (drawn by the clients: here only that it starts and ends)
        log("aurora: ${S.aurora(level, s, 600) ?: "started"}; on: ${S.auroraOn(s)}")
        run(700)
        log("aurora over: on ${S.auroraOn(s)}")
        // the habitats' own events
        val H = com.rickygamer28.sanctuary.life.HabitatShows
        val digs0 = s.digs.size
        log("sandstorm: ${H.sandstorm(level, s) ?: "started"}")
        run(20 * 152)
        log("sandstorm over: ${s.digs.size - digs0} finds uncovered (want 3 to 5, if there's open sand)")
        val g0 = s.tempBlocks.size
        log("geysers: ${H.geysers(level, s) ?: "started"}; vents made of ${s.tempBlocks.size - g0} blocks, ${s.tempBlocks.keys.count { level.getBlockState(BlockPos.of(it)).`is`(Blocks.WATER) }} of them water")
        run(20 * 70)
        log("thunderstorm: ${H.thunderstorm(level, s) ?: "started"}")
        run(20 * 40)
        log("fireflies: ${H.fireflies(level, s) ?: "started"}; on ${H.on(s, "fireflies")}")
        run(20 * 5)
        // the other habitats' events
        val M = com.rickygamer28.sanctuary.life.MoreShows
        log("rain: ${M.rainstorm(level, s) ?: "started"}")
        log("whirlpool: ${M.whirlpool(level, s) ?: "started"}")
        run(20 * 62)
        val f0 = s.finds.size
        log("rockslide: ${M.rockslide(level, s) ?: "started"}")
        run(20 * 40)
        log("rockslide over: ${s.finds.values.count { it == "boulder" }} boulder blocks to mine (${s.finds.size - f0} new)")
        log("crystal bloom: ${M.crystalBloom(level, s) ?: "started"} (${s.crystals.size} crystals)")
        log("dragon flight: ${M.dragonFlight(level, s) ?: "started"}")
        run(20 * 75)
        log("hoard: ${M.hoard(level, s) ?: "started"}; ${s.finds.values.count { it == "hoard" }} pieces")
        log("wisps: ${M.wisps(level, s) ?: "started"}")
        log("fog: ${M.fog(level, s) ?: "started"}")
        log("petals: ${M.petals(level, s) ?: "started"}")
        log("moonlit bloom: ${M.moonBloom(level, s) ?: "started"}; ${s.finds.values.count { it == "moonflower" }} flowers to pick")
        log("fireworks: ${M.fireworks(level, s) ?: "started"}")
        log("lanterns: ${M.lanterns(level, s) ?: "started"}")
        run(20 * 160)
        log("after: fog left ${level.allEntities.count { it is net.minecraft.world.entity.item.ItemEntity && it.isCurrentlyGlowing }} glowing finds on the ground; moonflowers left ${s.finds.values.count { it == "moonflower" }} (want 0)")
        // a shower's streaks (only near players: none in the test, so it only has to run)
        S.shower(level, s, 200, landing = false)
        run(260)
        // saved and loaded again (as at a restart): what's changed is still known
        val saved = s.save(level.registryAccess())
        val back = Sanctuary.load(saved, level.registryAccess())
        log("saved and loaded: ${back.tempBlocks.size} changed blocks (of ${s.tempBlocks.size}), ${back.meteorites.size} meteorites, ${back.finds.size} finds (of ${s.finds.size}); first: ${back.tempBlocks.values.firstOrNull()?.original}")
        // healed: everything back as it was
        val sample = s.tempBlocks.entries.take(40).map { BlockPos.of(it.key) to it.value.original }
        S.healNow(s)
        run(2000)
        val wrong = sample.count { (p, st) -> level.getBlockState(p) != st }
        log("healed: ${s.tempBlocks.size} still changed (want 0), ${s.meteorites.size} meteorites and ${s.finds.size} finds left, $wrong of ${sample.size} sampled blocks not back as they were, ${fx()} effects left")
    }

    /** Cobblemon Project Fusion: fusions as residents (types, home, name), evolving either half, Megas, eggs. */
    private fun fusionChecks(level: ServerLevel, s: Sanctuary) {
        val pf = com.rickygamer28.sanctuary.compat.ProjectFusionBridge
        fun mon(name: String, lv: Int) = com.cobblemon.mod.common.api.pokemon.PokemonProperties.parse("species=$name level=$lv").create()
        fun fused(body: String, head: String, lv: Int) = pf.fuse(mon(body, lv), mon(head, lv))
        fun info(pk: com.cobblemon.mod.common.pokemon.Pokemon) = runCatching {
            val head = pf.head(pk)
            "${pk.getDisplayName(false).string} (species ${pk.species.name}, form ${pk.form.name}, form types ${pk.form.types.map { it.name }}, " +
                "fusion ${pf.isFusion(pk)}, head ${head?.species?.name}, sanctuary types ${com.rickygamer28.sanctuary.world.TypeLogic.finalTypes(pk)} -> " +
                "${com.rickygamer28.sanctuary.world.TypeLogic.homeZone(pk, null, ZoneLayout.HABITATS)})"
        }.getOrElse { "FAILED ($it)" }
        val a = fused("charmander", "pidgey", 40)
        if (a == null) { log("fusion: couldn't fuse (${pf.present})"); return }
        log("fusion: Charmander body + Pidgey head: ${info(a)}")
        log("  its evolutions: Cobblemon's list ${runCatching { a.evolutions.map { "${it.id}->${it.result.species}" } }.getOrElse { "FAILED $it" }}; Project Fusion's ${pf.evolutionNames(a)}")
        // evolving each half three ways: Cobblemon's forceEvolve, Project Fusion's API, and the sanctuary's own evolving
        for (way in listOf("forceEvolve", "Project Fusion", "sanctuary")) for (what in listOf("head", "body")) runCatching {
            val g = fused("charmander", "pidgey", 40)!!
            val e = g.evolutions.firstOrNull { it.id.startsWith("projectfusion_$what") }
            if (e == null) { log("  $way, $what: no such evolution in the list"); return@runCatching }
            val r = when (way) {
                "forceEvolve" -> { e.forceEvolve(g); "done" }
                "Project Fusion" -> pf.evolve(g, e).toString()
                else -> com.rickygamer28.sanctuary.life.Evolving.testEvolve(level, s, g, e)
            }
            log("  $way, $what evolution (${e.id}, ${e.javaClass.superclass.simpleName}): $r -> ${info(g)}")
        }.onFailure { log("  $way, $what: FAILED ($it)") }
        // a Mega with a fusion body (Charizard), and back
        runCatching {
            val m = fused("charizard", "pidgeot", 50)!!
            log("  mega: ${info(m)}; change here ${com.rickygamer28.sanctuary.life.MegaCompat.changeFor(level.server, m)}; " +
                "taken and put back: ${com.rickygamer28.sanctuary.life.MegaCompat.selfTest(m)}; after: ${info(m)}")
        }.onFailure { log("  mega: FAILED ($it)") }
        // its home: the fused types first, then both halves' own (its trainer can pick either's habitat)
        runCatching {
            val f = fused("charmander", "pidgey", 40)!!
            log("  home choices: halves ${com.rickygamer28.sanctuary.world.TypeLogic.halvesTypes(f)}, zones ${com.rickygamer28.sanctuary.world.TypeLogic.zoneTypes(f, s)}, " +
                "home ${com.rickygamer28.sanctuary.world.TypeLogic.homeZone(f, null, ZoneLayout.HABITATS)}, " +
                "chosen normal -> ${com.rickygamer28.sanctuary.world.TypeLogic.homeZone(f, com.rickygamer28.sanctuary.data.ResidentData(homeChoice = "normal"), ZoneLayout.HABITATS)}")
        }.onFailure { log("  home choices: FAILED ($it)") }
        // a fusion egg: both parents' lines, kept through saving (as an egg waits in the Nest)
        runCatching {
            val baby = com.rickygamer28.sanctuary.life.Families.fusionBaby(mon("charmander", 40), mon("pidgeot", 40), level)
            if (baby == null) { log("  fusion egg: none made"); return@runCatching }
            val back = com.cobblemon.mod.common.pokemon.Pokemon().loadFromNBT(level.registryAccess(), baby.saveToNBT(level.registryAccess(), net.minecraft.nbt.CompoundTag()))
            log("  fusion egg: ${info(baby)}, level ${baby.level}; saved and loaded: ${info(back)}")
            val ditto = com.rickygamer28.sanctuary.life.Families.fusionBaby(mon("charmander", 40), mon("ditto", 40), level)
            log("  fusion egg with a Ditto: ${ditto?.let { info(it) } ?: "none (as it should)"}")
        }.onFailure { log("  fusion egg: FAILED ($it)") }
        // the Valley tab's Fusion eggs switch: off until the owner turns it on
        runCatching {
            val before = s.on("fusioneggs")
            val t1 = com.rickygamer28.sanctuary.ui.ValleyOptions.toggle(s, "fusioneggs"); val on1 = s.on("fusioneggs")
            val t2 = com.rickygamer28.sanctuary.ui.ValleyOptions.toggle(s, "fusioneggs"); val on2 = s.on("fusioneggs")
            log("  fusion eggs switch: at first $before; \"$t1\" -> $on1; \"$t2\" -> $on2; on the tab ${com.rickygamer28.sanctuary.ui.ValleyOptions.ALL.any { it.key == "fusioneggs" }}, " +
                "Helix Night on the tab ${com.rickygamer28.sanctuary.ui.ValleyOptions.SHOWS.any { it.key == "helix" }}")
        }.onFailure { log("  fusion eggs switch: FAILED ($it)") }
        // wild fusion visitors follow Project Fusion's own switch; basket finds; the Dex; the lab blocks
        runCatching {
            log("  wild fusions on (Project Fusion's config): ${pf.wildFusionsOn(level.server)}")
            val f = fused("bulbasaur", "squirtle", 30)!!
            val r = net.minecraft.util.RandomSource.create(3)
            val finds = (0 until 300).mapNotNull { com.rickygamer28.sanctuary.life.Gathering.fusionFind(f, r) }.groupingBy { it.item.toString() }.eachCount()
            val plain = (0 until 100).mapNotNull { com.rickygamer28.sanctuary.life.Gathering.fusionFind(mon("bulbasaur", 30), r) }.size
            log("  basket finds from a fusion in 300 tries: $finds; from a plain Pokémon in 100: $plain")
            val had = s.dexFusions.size
            com.rickygamer28.sanctuary.life.Dex.hatched(s, f)
            log("  dex: fusions noted ${had} -> ${s.dexFusions.size} (${s.dexFusions.entries.lastOrNull()})")
            val lab = listOf("fuser", "mutation_chamber", "fluid_pipe", "mutagenic_terrain").associateWith { id ->
                net.minecraft.core.registries.BuiltInRegistries.BLOCK.getOptional(net.minecraft.resources.ResourceLocation.fromNamespaceAndPath("cobblemon_project_fusion", id))
                    .map { b -> com.rickygamer28.sanctuary.world.ValleyBlocks.isMods(b.defaultBlockState()) }.orElse(null)
            }
            log("  lab blocks the valley lets be (null: no such block): $lab")
        }.onFailure { log("  finds/dex/lab: FAILED ($it)") }
        // Helix Night
        runCatching {
            val why = com.rickygamer28.sanctuary.life.MoreShows.helixNight(level, s, forced = true)
            log("  helix night: ${why ?: "started"}, on ${com.rickygamer28.sanctuary.life.MoreShows.on(s, "helix")}, again: ${com.rickygamer28.sanctuary.life.MoreShows.helixNight(level, s, forced = true)}")
            com.rickygamer28.sanctuary.life.MoreShows.stop(s)
            log("  helix night stopped: on ${com.rickygamer28.sanctuary.life.MoreShows.on(s, "helix")}")
        }.onFailure { log("  helix night: FAILED ($it)") }
        // eggs: a fusion mother, and a fusion father
        for ((mom, dad) in listOf(a to mon("charmander", 40), mon("charmander", 40) to a)) runCatching {
            val form = com.rickygamer28.sanctuary.life.Families.babyForm(mom)
            val baby = com.rickygamer28.sanctuary.life.Families.makeBaby(mom, dad, level)
            log("  egg (${if (pf.isFusion(mom)) "fusion mother" else "fusion father"}): baby form ${runCatching { form.species.name + "-" + form.name }.getOrElse { "FAILED $it" }}, " +
                "baby ${info(baby)}, aspects ${baby.aspects}, fusion data left ${baby.persistentData.allKeys.filter { "fusion" in it }}")
        }.onFailure { log("  egg: FAILED ($it)") }
    }

    /** Where the self test's raid crystal was put up (at the look changes, so its boss has had time to come). */
    private var raidChunk: net.minecraft.world.level.ChunkPos? = null

    /** Raid Dens: a raid crystal in a habitat that keeps its look (with its chunk kept loaded, so it ticks). */
    private fun placeTestCrystal(level: ServerLevel, s: Sanctuary) {
        val rd = com.rickygamer28.sanctuary.compat.RaidDens
        if (!rd.present) return
        val zone = listOf("fire", "electric", "grass", "ice", "dragon").firstOrNull { it in s.habitats } ?: return
        val why = rd.place(level, s, zone, level.gameTime)
        log("raid crystal put up in $zone: ${why ?: "up"}")
        if (why == null) { val p = BlockPos.of(s.raidDen); raidChunk = net.minecraft.world.level.ChunkPos(p).also { level.setChunkForced(it.x, it.z, true) } }
    }

    /**
     * The mods of the "cobble lokopack" the sanctuary works with: Shadowed Hearts, Raid Dens, CobbleDollars, Cobblemon
     * Smartphone, Cobblenav, a size mod, FTB Teams and Chunks, JourneyMap and CobbleFurnies. Each one's part, as far as
     * a server without players can show it.
     */
    /**
     * Cobbleworkers and Cobblebase (residents' jobs and their finds, the job spots), the legends (finds, shrines, a
     * Legend Visit), Enhanced Celestials' moon, Shiny Days and Xaero's World Map.
     */
    private fun workersChecks(level: ServerLevel, s: Sanctuary) {
        fun mon(name: String, lv: Int) = com.cobblemon.mod.common.api.pokemon.PokemonProperties.parse("species=$name level=$lv").create()
        val ids = listOf("cobbleworkers", "cobblebase", "enhancedcelestials", "cobblemonshinydays", "xaeroworldmap", "xaerominimap")
        log("== workers, moons and maps: " + ids.joinToString(", ") { "$it=${Platform.current.isModLoaded(it)}" })
        val W = com.rickygamer28.sanctuary.compat.Workers
        if (W.present) {
            log("workers: active here ${W.active(s)} (${W.mods})")
            val at = s.center.above()
            for (name in listOf("squirtle", "geodude", "sandshrew", "oddish", "meowth", "combee", "pikachu", "bulbasaur", "machop")) runCatching {
                val pk = mon(name, 30)
                val jobs = W.jobs(level, pk)
                log("  $name (${pk.types.joinToString("/") { it.name }}, ${pk.ability.name}): " + if (jobs.isEmpty()) "no job" else jobs.joinToString { j ->
                    val finds = runCatching { j.roll(level, null, at) }.getOrElse { listOf(net.minecraft.world.item.ItemStack(net.minecraft.world.item.Items.BARRIER)) }
                    "${j.name} [${j.kind}, every ${j.cooldown / 20}s] -> ${finds.joinToString { "${it.count} ${net.minecraft.core.registries.BuiltInRegistries.ITEM.getKey(it.item).path}" }.ifEmpty { "nothing this time" }}"
                })
            }.onFailure { log("  $name: FAILED $it") }
            val spots = s.habitatPieces.keys.filter { it.startsWith("w:") }
            log("workers: job spots ${spots.size} ${spots.sorted()}; their spots in the valley's list: ${s.props.values.count { it in setOf("fishing_spot", "dig_site", "harvest_patch", "forage_cache") }}")
        }
        // ---- legends
        val L = com.rickygamer28.sanctuary.life.Legends
        log("legends: mewtwo is one ${L.isLegend(mon("mewtwo", 70))}, pikachu ${L.isLegend(mon("pikachu", 10))}; rare finds by habitat: " +
            com.rickygamer28.sanctuary.world.ZoneLayout.HABITATS.joinToString { z -> "$z=${L.findFor(z, level.random)?.let { net.minecraft.core.registries.BuiltInRegistries.ITEM.getKey(it.item).path } ?: "none"}" })
        val shrines = s.habitatPieces.keys.filter { it.startsWith("m:") }
        log("legends: shrines ${shrines.sorted()}; their spots ${s.props.values.count { it == "legend_shrine" }}")
        val visit = com.rickygamer28.sanctuary.life.MoreShows.legendVisit(level, s, forced = true)
        log("legends: a Legend Visit ${visit ?: "started"}")
        // ---- Enhanced Celestials
        val M = com.rickygamer28.sanctuary.compat.MoonEvents
        if (M.present) log("moons: the moon now ${M.current(level.server) ?: "an ordinary one (or day)"}; shiny boost ${M.shinyBoost(level.server)}")
        // ---- Shiny Days
        val SD = com.rickygamer28.sanctuary.compat.ShinyDays
        if (SD.present) log("shiny days: today (${java.time.LocalDateTime.now().dayOfWeek}) " +
            listOf("pikachu", "squirtle", "charmander", "eevee", "gastly").joinToString { "$it ×${SD.multiplier(mon(it, 10))} (eggs ×${SD.eggBoost(mon(it, 10))})" })
        // ---- Xaero's World Map (its highlights are drawn on the players' side; here only that its classes are there)
        if (Platform.current.isModLoaded("xaeroworldmap")) log("xaero: highlighter registry there ${runCatching { Class.forName("xaero.map.highlight.HighlighterRegistry"); true }.getOrDefault(false)}")
    }

    private fun lokoChecks(level: ServerLevel, s: Sanctuary) {
        fun mon(name: String, lv: Int) = com.cobblemon.mod.common.api.pokemon.PokemonProperties.parse("species=$name level=$lv").create()
        val ids = listOf("shadowedhearts", "cobblemonraiddens", "cobbledollars", "cobblemon_smartphone", "cobblenav", "cobblemon_scale_variants",
            "ftbteams", "ftbchunks", "journeymap", "cobblefurnies")
        log("== lokopack mods: " + ids.joinToString(", ") { "$it=${Platform.current.isModLoaded(it)}" })
        val VO = com.rickygamer28.sanctuary.ui.ValleyOptions
        log("valley tab: ${VO.ALL.size} switches (${VO.ALL.joinToString { it.key }}), ${VO.SHOWS.size} events (${VO.SHOWS.joinToString { it.key }}); settings ${com.rickygamer28.sanctuary.ui.Settings.ALL.size} in groups ${com.rickygamer28.sanctuary.ui.Settings.ALL.map { it.group }.distinct()}")
        // ---- Shadowed Hearts
        val sh = com.rickygamer28.sanctuary.compat.ShadowedHearts
        if (sh.present) runCatching {
            val pk = mon("charmander", 30)
            val made = sh.testSetShadow(pk, true)
            log("shadowed hearts: api ${sh.ready()}; made a shadow $made -> shadow ${sh.isShadow(pk)}, aspects ${pk.aspects}, gauge ${sh.gaugeValue(pk)}, opened ${sh.opened(pk)}%, page \"${sh.status(pk)}\"")
            val before = sh.gaugeValue(pk)
            val opened = sh.testSoothe(pk, 20)
            log("  20 steps of the valley: $opened, gauge $before -> ${sh.gaugeValue(pk)}, opened ${sh.opened(pk)}%")
            val on1 = sh.keepsApart(s, pk)
            val t = VO.toggle(s, "shadows"); val on2 = sh.keepsApart(s, pk); VO.toggle(s, "shadows")
            log("  keeps apart (no play-fights, eggs): $on1; switch \"$t\" -> $on2; back ${sh.keepsApart(s, pk)}; shrine on ${sh.shrineOn(s)}")
            val egg = com.rickygamer28.sanctuary.life.Families.tryEgg(level, s, com.rickygamer28.sanctuary.life.Families.Mate(pk.uuid, pk, s.owner, "test", null, null), mon("charmander", 30).let { m -> com.rickygamer28.sanctuary.life.Families.Mate(m.uuid, m, s.owner, "test", null, null) }, 100.0)
            log("  egg with a shadow parent: $egg (should be false)")
            val purified = sh.testSetShadow(pk, false)
            log("  purified $purified -> shadow ${sh.isShadow(pk)}")
            val had = s.dexPurified.size
            sh.testPurified(s, pk)
            log("  purification noticed: dex purified $had -> ${s.dexPurified.size} ${s.dexPurified}, log \"${s.events.lastOrNull()}\"")
            val stone = net.minecraft.core.registries.BuiltInRegistries.BLOCK.get(net.minecraft.resources.ResourceLocation.parse(com.rickygamer28.sanctuary.compat.ShadowedHearts.RELIC_STONE))
            log("  relic stone ${net.minecraft.core.registries.BuiltInRegistries.BLOCK.getKey(stone)}, the valley lets it be ${com.rickygamer28.sanctuary.world.ValleyBlocks.isMods(stone.defaultBlockState())}; " +
                "heart level 6 text has the shrine: ${"Relic Shrine" in com.rickygamer28.sanctuary.life.Requests.descOf(com.rickygamer28.sanctuary.life.Requests.LEVELS[5])}")
        }.onFailure { log("shadowed hearts: FAILED ($it)") }
        // ---- Raid Dens
        val rd = com.rickygamer28.sanctuary.compat.RaidDens
        if (rd.present) runCatching {
            log("raid dens: events hooked ${rd.ready()}, tier for this valley ${rd.tierFor(s)}; crystal ${rd.testCrystal(level, s)}")
            log("  tiers with bosses: ${rd.testBosses(level)}")
            val pk = mon("pikachu", 40)
            val now = level.server.overworld().gameTime
            rd.testMark(pk, 5, now)
            log("  champion: \"${rd.champion(pk)}\", recovering now ${rd.recovering(pk, now)}, a day later ${rd.recovering(pk, now + rd.RECOVERY + 1)}; plain: ${rd.champion(mon("pikachu", 40))}")
            val why = com.rickygamer28.sanctuary.life.MoreShows.raidNight(level, s, forced = true)
            log("  raid night: ${why ?: "started"}, on ${com.rickygamer28.sanctuary.life.MoreShows.on(s, "raidnight")}")
            com.rickygamer28.sanctuary.life.MoreShows.stop(s)
            rd.testRemove(level, s)
            raidChunk?.let { level.setChunkForced(it.x, it.z, false) }
            log("  crystal taken away: ${rd.testCrystal(level, s)}")
        }.onFailure { log("raid dens: FAILED ($it)") }
        // ---- CobbleDollars
        val cd = com.rickygamer28.sanctuary.compat.CobbleDollars
        if (cd.present) runCatching {
            log("cobbledollars: api ${cd.ready()}; bank prices: " + listOf("minecraft:diamond", "minecraft:emerald", "minecraft:gold_ingot", "cobblemon:relic_coin", "minecraft:dirt")
                .joinToString { id -> "$id=${cd.price(level.server, net.minecraft.world.item.ItemStack(net.minecraft.core.registries.BuiltInRegistries.ITEM.get(net.minecraft.resources.ResourceLocation.parse(id))))}" })
            val box = net.minecraft.world.SimpleContainer(9)
            box.setItem(0, net.minecraft.world.item.ItemStack(net.minecraft.world.item.Items.DIAMOND, 3)); box.setItem(1, net.minecraft.world.item.ItemStack(net.minecraft.world.item.Items.DIRT, 10))
            box.setItem(2, net.minecraft.world.item.ItemStack(net.minecraft.core.registries.BuiltInRegistries.ITEM.get(net.minecraft.resources.ResourceLocation.parse("cobblemon:relic_coin")), 4))
            log("  basket quote (3 diamonds, 10 dirt, 4 relic coins): ${cd.quote(level.server, box)}")
            val nobody = java.util.UUID.randomUUID()
            cd.pay(level.server, s, nobody, 150, "test"); cd.pay(level.server, s, nobody, 50, "test")
            log("  owed to an offline player: ${s.owed[nobody]} (should be 200)"); s.owed.remove(nobody)
            log("  entry fee steps ${cd.feeSteps()}; from 0 -> ${cd.nextFee(s)}")
            log("  merchant: stall ${cd.stall(level, s)?.toShortString()}, put up ${cd.testSpawnMerchant(level, s)}")
            cd.testRemoveMerchant(level, s)
            log("  merchant taken away: there ${cd.testMerchant(level, s)}")
        }.onFailure { log("cobbledollars: FAILED ($it)") }
        // ---- Cobblemon Smartphone
        val ph = com.rickygamer28.sanctuary.compat.Phone
        if (ph.present) runCatching {
            val action = Class.forName("com.nbp.cobblemon_smartphone.api.SmartphoneAction")
            val abstract = action.methods.filter { java.lang.reflect.Modifier.isAbstract(it.modifiers) }.map { it.name }
            val helper = Class.forName("com.nbp.cobblemon_smartphone.util.SmartphoneHelper").methods.any { it.name == "getEquippedRotomPhone" }
            log("smartphone: app methods to answer ${abstract.sorted()}; rotom phone check there $helper; registry ${runCatching { Class.forName("com.nbp.cobblemon_smartphone.api.SmartphoneActionRegistry").getMethod("register", action) != null }.getOrDefault(false)}")
            log("  news kinds: " + listOf("Ember and Ash had an egg in the Volcano!", "A wild Eevee is visiting the Meadow!", "Pidgey evolved into Pidgeotto in the Sky!",
                "Gible spent some time at a mossy log.", "A 4★ raid crystal came up in the Volcano!", "Lucario's heart opened and it was purified!").joinToString { "${ph.kindOf(it)}" })
        }.onFailure { log("smartphone: FAILED ($it)") }
        // ---- Cobblenav
        val nav = com.rickygamer28.sanctuary.compat.NavBridge
        if (nav.present) runCatching { log("cobblenav: ${nav.testEntry(mon("eevee", 20))}") }.onFailure { log("cobblenav: FAILED ($it)") }
        // ---- sizes
        val sz = com.rickygamer28.sanctuary.compat.SizeMods
        runCatching {
            val big = mon("snorlax", 40).also { it.scaleModifier = 1.7f }
            val small = mon("snorlax", 40).also { it.scaleModifier = 0.6f }
            val baby = mon("munchlax", 1)
            sz.inherit(baby, big, small, net.minecraft.util.RandomSource.create(5))
            val rec = com.rickygamer28.sanctuary.data.Sanctuary(java.util.UUID.randomUUID(), java.util.UUID.randomUUID(), "test", s.center, s.size, s.state, 1L)
            sz.record(rec, big); sz.record(rec, small)
            log("sizes: mod here ${sz.present}; big ${sz.label(big)?.first} giant ${sz.giant(big)}, small ${sz.label(small)?.first} giant ${sz.giant(small)}, usual ${sz.label(mon("snorlax", 40))?.first}; " +
                "baby of 1.7 and 0.6: ${"%.2f".format(baby.scaleModifier)}; records: ${sz.recordText(rec, big.species.resourceIdentifier.toString())}")
            if (sz.present) log("  size contest: ${com.rickygamer28.sanctuary.life.Contests.startSize(level, s, emptyList()) ?: "started"}")
        }.onFailure { log("sizes: FAILED ($it)") }
        // ---- FTB
        val ftb = com.rickygamer28.sanctuary.compat.FtbBridge
        if (ftb.teams || ftb.chunks) runCatching {
            val filter = runCatching { Class.forName("dev.ftb.mods.ftbchunks.util.DimensionFilter").getMethod("isDimensionOK", net.minecraft.resources.ResourceKey::class.java) }.getOrNull()
            log("ftb: teams ${ftb.teams} (owner's team ${ftb.testTeam(s)}), chunks ${ftb.chunks}: claims in the sanctuaries ${filter?.invoke(null, SanctuaryDimension.KEY)}, in the overworld ${filter?.invoke(null, net.minecraft.world.level.Level.OVERWORLD)}")
        }.onFailure { log("ftb: FAILED ($it)") }
        // ---- JourneyMap (the region map it's sent, read as the client would)
        runCatching {
            val map = com.rickygamer28.sanctuary.ui.RegionMap.build(s)
            val tag = com.rickygamer28.sanctuary.life.Spectacles.tag("regions") {
                putByteArray("map", map.getByteArray("map")); putInt("n", com.rickygamer28.sanctuary.ui.RegionMap.N)
                putInt("cx", s.center.x); putInt("cz", s.center.z); putInt("r", s.size.radius); putInt("y", s.center.y); putString("owner", s.ownerName)
                put("zones", net.minecraft.nbt.ListTag().also { l -> for ((i, z) in com.rickygamer28.sanctuary.ui.RegionMap.zoneOrder(s).withIndex()) if (z in s.unlocked)
                    l.add(net.minecraft.nbt.CompoundTag().also { it.putInt("i", i + 2); it.putString("n", com.rickygamer28.sanctuary.life.Residents.zoneName(z)); it.putInt("c", com.rickygamer28.sanctuary.ui.typeColor(z)) }) })
            }
            com.rickygamer28.sanctuary.client.ClientRegions.onData(tag)
            val zs = com.rickygamer28.sanctuary.client.ClientRegions.zones
            log("journeymap: here ${com.rickygamer28.sanctuary.compat.MapOverlay.present}; region map read back: ${zs.size} habitats (${zs.joinToString { "${it.name} ${it.rects.size} runs" }})")
        }.onFailure { log("journeymap: FAILED ($it)") }
        // ---- CobbleFurnies (and the plain blocks without it)
        runCatching {
            val f = com.rickygamer28.sanctuary.compat.Furniture
            log("furniture: here ${f.present}, in use ${f.on()}; chair ${f.state("oak_chair", net.minecraft.core.Direction.EAST)}; statue tall ${f.state("statue_pikachu")?.let { f.tall(it) }}; " +
                "kinds ${listOf("bench", "furni_chair", "furni_sofa", "furni_table").map { com.rickygamer28.sanctuary.world.Props.KINDS.containsKey(it) }}")
            // the rest house, the hatchery, the market and the Relic Shrine, built out of the way: what they're furnished with
            val base = BlockPos(s.center.x + 4000, SanctuaryDimension.GROUND_Y + 10, s.center.z + 4000)
            for ((i, kind) in listOf("rest", "hatchery", "market", "relic").withIndex()) {
                val at = base.offset(i * 24, 0, 0)
                level.getChunkAt(at)
                val props = s.props.size
                val keep = s.fixtures.filterKeys { it == kind || it == "decor:$kind" }.mapValues { it.value.toHashSet() }
                com.rickygamer28.sanctuary.world.TownBuildings.showcase(level, s, kind, at)
                for (k in listOf(kind, "decor:$kind")) { val v = keep[k]; if (v == null) s.fixtures.remove(k) else s.fixtures[k] = v }
                val found = HashMap<String, Int>()
                for (dx in -7..7) for (dz in -7..7) for (dy in 0..6) {
                    val id = net.minecraft.core.registries.BuiltInRegistries.BLOCK.getKey(level.getBlockState(at.offset(dx, dy, dz)).block)
                    if (id.namespace == "cobblefurnies" || id.namespace == "shadowedhearts") found.merge(id.path, 1, Int::plus)
                }
                log("  $kind: furniture $found, spots added ${s.props.size - props}")
            }
            s.props.keys.removeIf { BlockPos.of(it).x > s.center.x + 3000 }
        }.onFailure { log("furniture: FAILED ($it)") }
    }

    /**
     * The other mods' town buildings: which are up in the test's valley, each built again out of the way to see what
     * it's made of (the Fusion Lab's Fuser, chambers and pipes joined up), the town's hold on their machines, and the
     * buildings' map markers.
     */
    private fun buildingsChecks(level: ServerLevel, s: Sanctuary) {
        val W = com.rickygamer28.sanctuary.world.ModBuildings
        val T = com.rickygamer28.sanctuary.world.TownBuildings
        val kinds = W.KINDS.filter { W.modHere(it) }
        log("buildings: mods' buildings here ${kinds.ifEmpty { listOf("none") }}; in the valley: " +
            kinds.joinToString { k -> "$k ${if (!W.wanted(s, k)) "not wanted" else if (T.built(s, k)) "built" else if (s.staleLandmarks.containsKey(T.PREFIX + k)) "being rebuilt" else "not built yet"}" })
        val base = BlockPos(s.center.x + 4600, SanctuaryDimension.GROUND_Y + 10, s.center.z + 4600)
        for ((i, kind) in kinds.withIndex()) {
            val at = base.offset(i * 32, 0, 0)
            for (dx in -1..1) for (dz in -1..1) level.getChunk((at.x shr 4) + dx, (at.z shr 4) + dz)
            val keepFix = s.fixtures[kind]?.toHashSet()
            val keepDecor = s.fixtures["decor:$kind"]?.toHashSet()
            val props = s.props.size
            T.showcase(level, s, kind, at)
            val made = HashMap<String, Int>()
            for (dx in -8..8) for (dz in -8..8) for (dy in 0..11) {
                val st = level.getBlockState(at.offset(dx, dy, dz))
                if (st.isAir) continue
                val id = net.minecraft.core.registries.BuiltInRegistries.BLOCK.getKey(st.block)
                if (id.namespace != "minecraft") made.merge(id.path, 1, Int::plus) else made.merge("vanilla", 1, Int::plus)
            }
            var line = "  $kind: blocks $made, spots added ${s.props.size - props}, the town's machines ${s.fixtures[kind]?.size ?: 0}"
            if (kind == "lab") {
                // the pipe at the Fuser's port joins it, and the chambers see their pipes
                val anchor = at.offset(0, 1, -1)
                val port = runCatching { W.pipePos(anchor, net.minecraft.core.Direction.NORTH) }.getOrNull()
                val pst = port?.let { level.getBlockState(it) }
                val toFuser = port?.let { p -> net.minecraft.core.Direction.entries.firstOrNull { d ->
                    level.getBlockState(p.relative(d)).block.let { net.minecraft.core.registries.BuiltInRegistries.BLOCK.getKey(it).path == "fuser" } } }
                val link = if (pst == null || toFuser == null) "none" else pst.block.stateDefinition.getProperty(toFuser.serializedName)?.let { pst.values[it].toString() } ?: "?"
                val piped = listOf(at.offset(-3, 2, 5), at.offset(3, 2, 5)).map { p ->
                    val st = level.getBlockState(p)
                    st.block.stateDefinition.getProperty("piped")?.let { st.values[it].toString() } ?: "no chamber"
                }
                line += "; pipe at the port ${pst?.block?.let { net.minecraft.core.registries.BuiltInRegistries.BLOCK.getKey(it).path } ?: "-"} (link to the Fuser: $link), chambers piped $piped"
            }
            log(line)
            runCatching { picture(level, at, "selftest-build-$kind.png") }
            if (keepFix == null) s.fixtures.remove(kind) else s.fixtures[kind] = keepFix
            if (keepDecor == null) s.fixtures.remove("decor:$kind") else s.fixtures["decor:$kind"] = keepDecor
        }
        s.props.keys.removeIf { BlockPos.of(it).x > s.center.x + 3000 }
        // the town's machines can't be taken away
        for ((kind, set) in s.fixtures) if (!kind.startsWith("decor:")) set.firstOrNull()?.let { packed ->
            val p = BlockPos.of(packed)
            val st = level.getBlockState(p)
            // (asked of the test's own valley: the test keeps another, unbuilt one at the same spot for its river plans)
            log("  $kind's ${net.minecraft.core.registries.BuiltInRegistries.BLOCK.getKey(st.block).path}: the town's ${com.rickygamer28.sanctuary.world.TownBuildings.fixtureOf(s, p) == kind} (should be true), " +
                "one of the mod's blocks ${com.rickygamer28.sanctuary.world.ValleyBlocks.isMods(st)} (should be true)")
        }
        // and on the maps
        val marks = com.rickygamer28.sanctuary.world.MapMarkers.of(s)
        val region = com.rickygamer28.sanctuary.ui.RegionMap.build(s).getList("mapMarks", 10).let { l -> (0 until l.size).count { l.getCompound(it).getString("k") == "building" } }
        log("buildings on the map: ${marks.size} (${marks.joinToString { it.name }}); on the Region page $region")
    }

    /** A rough picture of a building (each block a little cube in its map colour, seen from the south-east corner). */
    private fun picture(level: ServerLevel, at: BlockPos, file: String, r: Int = 9, high: Int = 13) {
        val u = if (r > 9) 11 else 13 // half a cube's width
        val w = (r * 4 + 6) * u; val h = (r * 2 + high + 6) * u + 80
        val img = java.awt.image.BufferedImage(w, h, java.awt.image.BufferedImage.TYPE_INT_RGB)
        val g = img.createGraphics()
        g.color = java.awt.Color(0x2B3A4A); g.fillRect(0, 0, w, h)
        fun shade(c: Int, f: Double) = java.awt.Color(((c shr 16 and 255) * f).toInt().coerceIn(0, 255), ((c shr 8 and 255) * f).toInt().coerceIn(0, 255), ((c and 255) * f).toInt().coerceIn(0, 255))
        // back to front: far corner first, low before high
        for (sum in -2 * r..2 * r) for (y in -1..high) for (x in -r..r) {
            val z = sum - x
            if (z !in -r..r) continue
            val p = at.offset(x, y, z)
            val st = level.getBlockState(p)
            if (st.isAir) continue
            val col = runCatching { st.getMapColor(level, p).col }.getOrDefault(0x888888).let { if (it == 0) 0x9AA4AE else it }
            // (seen from the south-east: x goes right and down, z goes left and down)
            val sx = w / 2 + (x - z) * u
            val sy = (r + 2) * u + high * u + (x + z) * u / 2 - y * u
            val top = java.awt.Polygon(intArrayOf(sx, sx + u, sx, sx - u), intArrayOf(sy - u, sy - u / 2, sy, sy - u / 2), 4)
            val left = java.awt.Polygon(intArrayOf(sx - u, sx, sx, sx - u), intArrayOf(sy - u / 2, sy, sy + u, sy + u / 2), 4)
            val right = java.awt.Polygon(intArrayOf(sx, sx + u, sx + u, sx), intArrayOf(sy, sy - u / 2, sy + u / 2, sy + u), 4)
            g.color = shade(col, 1.08); g.fillPolygon(top)
            g.color = shade(col, 0.82); g.fillPolygon(left)
            g.color = shade(col, 0.64); g.fillPolygon(right)
        }
        g.dispose()
        javax.imageio.ImageIO.write(img, "png", File(file))
    }

    /** Gravelmon (and Gravel's Extended Battles): its Pokémon, its types and where they live, its forms and Megas. */
    private fun gravelChecks(level: ServerLevel) {
        val all = com.cobblemon.mod.common.api.pokemon.PokemonSpecies.species
        val implemented = com.cobblemon.mod.common.api.pokemon.PokemonSpecies.implemented
        log("gravelmon: ${all.size} species (${implemented.size} implemented), ${all.count { "not_modeled" in it.labels }} labelled not_modeled")
        val standard = setOf("normal", "fire", "water", "grass", "electric", "ice", "fighting", "poison", "ground", "flying", "psychic", "bug", "rock", "ghost", "dragon", "dark", "steel", "fairy")
        val types = com.cobblemon.mod.common.api.types.ElementalTypes.all().map { it.name.lowercase() }
        val forms = all.flatMap { sp -> sp.forms.ifEmpty { listOf(sp.standardForm) }.map { sp to it } }
        log("gravelmon types: ${types.size} (${types.filter { it !in standard }.joinToString()})")
        for (t in types.filter { it !in standard }) {
            val n = forms.count { (_, f) -> f.types.any { it.name.equals(t, true) } }
            log("  type $t: $n forms; lives in ${com.rickygamer28.sanctuary.world.CustomTypes.defaultHome(t)}${if (com.rickygamer28.sanctuary.world.CustomTypes.townOnly(t)) " (town only)" else ""}; own habitat \"${com.rickygamer28.sanctuary.world.CustomTypes.habitatName(t)}\"")
        }
        // Pokémon of a custom type, and fangame forms, as residents would be: their types and the habitat they'd live in
        fun resident(sp: com.cobblemon.mod.common.pokemon.Species, f: com.cobblemon.mod.common.pokemon.FormData): String = runCatching {
            val pk = sp.create(20)
            if (f.name != sp.standardForm.name) { pk.forcedAspects = pk.forcedAspects + f.aspects; pk.updateAspects(); pk.updateForm() }
            "${sp.name}${if (pk.form.name != "Normal") "-" + pk.form.name else ""} ${com.rickygamer28.sanctuary.world.TypeLogic.finalTypes(pk)} -> ${com.rickygamer28.sanctuary.world.TypeLogic.homeZone(pk, null, ZoneLayout.HABITATS)}"
        }.getOrElse { "${sp.name}-${f.name} FAILED ($it)" }
        val custom = forms.filter { (sp, f) -> sp.implemented && f.types.any { it.name.lowercase() !in standard } }.shuffled(java.util.Random(7)).take(10)
        log("gravelmon custom-type residents: " + custom.joinToString(" | ") { (sp, f) -> resident(sp, f) })
        val fangame = forms.filter { (sp, f) -> sp.implemented && f.name != sp.standardForm.name && f.aspects.any { it.lowercase() in setOf("x", "ayreian", "epoch", "seviian", "hoennian", "egho", "delta", "nuclear", "armored") } }
            .shuffled(java.util.Random(7)).take(10)
        log("gravelmon fangame-form residents: " + fangame.joinToString(" | ") { (sp, f) -> resident(sp, f) })
        // forms treated as battle-only (never put in the valley): should be only Megas, Primals, Gigantamax…
        val battle = forms.filter { (_, f) -> com.rickygamer28.sanctuary.life.MegaCompat.battleFormName(f.name) }
        log("forms battle-only by name: ${battle.size} (${battle.map { it.second.name }.distinct().take(20).joinToString()})")
        for (a in listOf("x", "nuclear", "armored")) {
            val with = forms.filter { (_, f) -> f.aspects.any { it.equals(a, true) } }
            log("  forms with aspect $a: ${with.size} (${with.take(6).joinToString { (sp, f) -> sp.name + "-" + f.name }}), battle-only by name: ${with.count { (_, f) -> com.rickygamer28.sanctuary.life.MegaCompat.battleFormName(f.name) }}")
        }
        // Megas: what's found, and one of Gravelmon's taken and put back
        val server = level.server
        log("gravelmon megas: ${com.rickygamer28.sanctuary.life.MegaCompat.summary(server)}")
        val megaSpecies = com.rickygamer28.sanctuary.life.MegaCompat.speciesOf(server, "gravelmon")
        log("  gravelmon mega species: ${megaSpecies.size} (${megaSpecies.take(12).joinToString()})")
        for (name in megaSpecies.take(4)) runCatching {
            val sp = all.firstOrNull { it.name.lowercase().replace(" ", "").replace("-", "") == name } ?: run { log("  $name: no such species"); return@runCatching }
            val pk = sp.create(50)
            log("  ${sp.name}: change here ${com.rickygamer28.sanctuary.life.MegaCompat.changeFor(server, pk)}; taken and put back: ${com.rickygamer28.sanctuary.life.MegaCompat.selfTest(pk)}")
        }.onFailure { log("  $name: FAILED ($it)") }
    }

    /** The other mods the sanctuary works with: loaded, and doing what they should. */
    private fun compatChecks(level: ServerLevel, s: Sanctuary) {
        log("== compatibility")
        val ids = listOf("jade", "wthit", "pastureloot", "cobbreeding", "fightorflight", "accessories", "curios", "rctmod", "cobblemon_expeditions")
        log("mods: " + ids.joinToString(", ") { "$it=${Platform.current.isModLoaded(it)}" })
        if (com.rickygamer28.sanctuary.compat.ProjectFusionBridge.present) runCatching { fusionChecks(level, s) }
            .onFailure { log("fusion: FAILED ($it)"); CobblemonSanctuary.LOGGER.error("[selftest] fusion", it) }
        if (Platform.current.isModLoaded("gravelmon")) runCatching { gravelChecks(level) }
            .onFailure { log("gravelmon: FAILED ($it)"); CobblemonSanctuary.LOGGER.error("[selftest] gravelmon", it) }
        runCatching { lokoChecks(level, s) }.onFailure { log("lokopack: FAILED ($it)"); CobblemonSanctuary.LOGGER.error("[selftest] lokopack", it) }
        runCatching { workersChecks(level, s) }.onFailure { log("workers: FAILED ($it)"); CobblemonSanctuary.LOGGER.error("[selftest] workers", it) }
        runCatching { buildingsChecks(level, s) }.onFailure { log("buildings: FAILED ($it)"); CobblemonSanctuary.LOGGER.error("[selftest] buildings", it) }
        // the valley's decoration blocks: registered, each dropping itself, each put down and read back, and how many the
        // valley has up (in its habitat pieces, its town's buildings, along its routes)
        runCatching {
            val D = com.rickygamer28.sanctuary.registry.Decor
            val noLoot = D.ALL.filter { r -> level.server.reloadableRegistries().getLootTable(r.get().lootTable) === net.minecraft.world.level.storage.loot.LootTable.EMPTY }.map { it.id }
            val base = BlockPos(s.center.x + 5200, SanctuaryDimension.GROUND_Y + 10, s.center.z + 5200)
            level.getChunkAt(base)
            var back = 0
            for ((i, r) in D.ALL.withIndex()) {
                val p = base.offset(i % 16, 0, i / 16)
                level.setBlock(p.below(), Blocks.STONE.defaultBlockState(), 2)
                level.setBlock(p, r.get().defaultBlockState(), 2)
                if (level.getBlockState(p).`is`(r.get()) && com.rickygamer28.sanctuary.world.ValleyBlocks.isDecor(level.getBlockState(p)) && com.rickygamer28.sanctuary.world.ValleyBlocks.belongs(level.getBlockState(p))) back++
                level.setBlock(p, Blocks.AIR.defaultBlockState(), 2)
            }
            val inPieces = s.habitatPieces.values.sumOf { p -> p.placed.count { it.startsWith(CobblemonSanctuary.MOD_ID + ":") } }
            val inTown = s.fixtures.filterKeys { it.startsWith("decor:") }.values.sumOf { it.size }
            val routeKinds = s.decor.filter { (k, _) -> com.rickygamer28.sanctuary.world.ValleyBlocks.isDecor(level.getBlockState(BlockPos.of(k))) }.values.groupingBy { it }.eachCount()
            val onRoutes = routeKinds.values.sum()
            log("decorations: ${D.ALL.size} registered; loot tables missing: ${noLoot.ifEmpty { listOf("none") }}; put down and read back ${back}/${D.ALL.size}; " +
                "the valley's: $inPieces in habitat pieces, $inTown in the town's buildings, $onRoutes on the routes $routeKinds")
        }.onFailure { log("decorations: FAILED ($it)"); CobblemonSanctuary.LOGGER.error("[selftest] decorations", it) }
        // swim-only Pokémon: who lives in the water (and who of them isn't a Water type, so lives in its own habitat's)
        runCatching {
            val swimmers = com.cobblemon.mod.common.api.pokemon.PokemonSpecies.implemented.flatMap { sp -> sp.forms.ifEmpty { listOf(sp.standardForm) }.map { sp to it } }
                .filter { (_, f) -> com.rickygamer28.sanctuary.world.TypeLogic.waterOnly(f) }
            val other = swimmers.filter { (_, f) -> f.types.none { it.name.equals("water", true) } }
            log("swim-only: ${swimmers.size} forms; not Water type: ${other.map { (sp, f) -> sp.name + (if (f.name != "Normal") "-" + f.name else "") + " " + f.types.joinToString("/") { it.name } }}")
        }.onFailure { log("swim-only: couldn't list (${it.message})") }
        // an alpha whose trainer picked another mark: saved and loaded again (as at a server start), what comes back?
        runCatching {
            val pk = com.cobblemon.mod.common.api.pokemon.PokemonSpecies.getByName("pidgey")!!.create(20)
            pk.isAlpha = true
            val jumbo = com.cobblemon.mod.common.api.mark.Marks.getByIdentifier(com.cobblemon.mod.common.util.cobblemonResource("mark_jumbo"))
                ?: com.cobblemon.mod.common.api.mark.Marks.getByIdentifier(com.cobblemon.mod.common.util.cobblemonResource("mark_mightiest"))
            if (jumbo != null) { pk.exchangeMark(jumbo, true); pk.activeMark = jumbo }
            val before = "alpha ${pk.isAlpha}, mark ${pk.activeMark?.identifier}, aspects ${pk.aspects.filter { "alpha" in it }}"
            val nbt = pk.saveToNBT(level.registryAccess(), net.minecraft.nbt.CompoundTag())
            val back = com.cobblemon.mod.common.pokemon.Pokemon().loadFromNBT(level.registryAccess(), nbt)
            log("alpha mark round trip: before [$before] -> after load [alpha ${back.isAlpha}, mark ${back.activeMark?.identifier}, aspects ${back.aspects.filter { "alpha" in it }}]; nbt keys ${nbt.allKeys.filter { it.contains("lpha", true) || it.contains("ark", true) }}")
            // the sanctuary keeps the choice: seen in one session, then Cobblemon's load puts the Alpha mark back, then a new session
            val entry = com.rickygamer28.sanctuary.life.RosterEntry(pk, s.owner, s.ownerName, UUID.randomUUID())
            com.rickygamer28.sanctuary.life.Residents.keepMarks(Any(), s, listOf(entry))
            pk.activeMark = com.cobblemon.mod.common.api.mark.Marks.getByIdentifier(com.cobblemon.mod.common.util.cobblemonResource("mark_alpha"))
            com.rickygamer28.sanctuary.life.Residents.keepMarks(Any(), s, listOf(entry))
            log("alpha mark after a restart, kept by the sanctuary: ${pk.activeMark?.identifier} (eyes: ${pk.aspects.contains("alpha_eyes")})")
            s.residents.remove(pk.uuid)
        }.onFailure { log("alpha mark round trip: couldn't test (${it})") }
        // a form from a play-fight, found in a party: put back at once
        runCatching {
            val pk = com.cobblemon.mod.common.api.pokemon.PokemonSpecies.getByName("charizard")!!.create(50)
            log("play-fight form found in a party: ${com.rickygamer28.sanctuary.life.MegaCompat.selfTest(pk)}")
        }.onFailure { log("play-fight form found in a party: couldn't test ($it)") }
        // the big events, run ahead of the clock: what they change, what flies, and that it all goes back
        runCatching { spectacles(level, s) }.onFailure { log("events: FAILED ($it)"); CobblemonSanctuary.LOGGER.error("[selftest] events", it) }
        // structures: none in the valley, and the guard did its job
        var starts = 0
        var chunks = 0
        val r = s.size.radius + Sanctuaries.RIM
        for (cx in ((s.center.x - r) shr 4)..((s.center.x + r) shr 4)) for (cz in ((s.center.z - r) shr 4)..((s.center.z + r) shr 4)) {
            if (!level.hasChunk(cx, cz)) continue
            chunks++
            starts += level.getChunk(cx, cz).allStarts.size
        }
        log("structure starts in the valley: $starts (in $chunks loaded chunks); guard kept ${com.rickygamer28.sanctuary.world.StructureGuard.structureChunks.get()} chunks free of structures, ${com.rickygamer28.sanctuary.world.StructureGuard.featureChunks.get()} of features")
        // what Jade / WTHIT show for the basket
        s.basketPos?.let { p ->
            val lines = com.rickygamer28.sanctuary.compat.LookInfo.blockLines(null, level, p, level.getBlockState(p), level.getBlockEntity(p))
            log("look at the basket: " + (lines?.joinToString(" | ") { (it as net.minecraft.nbt.CompoundTag).getString("t") } ?: "nothing"))
        } ?: log("look at the basket: no basket placed")
        // Pasture Loot's rules for the basket: its filter keeps bones out, feathers come in
        if (com.rickygamer28.sanctuary.compat.PastureLootBridge.present) {
            val pk = com.cobblemon.mod.common.api.pokemon.PokemonSpecies.getByName("pidgey")?.create(10)
            if (pk == null) log("pasture loot: no Pidgey to test with")
            else {
                val biome = level.getBiome(s.center)
                fun names(l: List<net.minecraft.world.item.ItemStack>?) = l?.joinToString { "${it.count} ${it.hoverName.string}" } ?: "null (rules not used)"
                log("pasture loot: a bone -> [${names(com.rickygamer28.sanctuary.compat.PastureLootBridge.finds(level, pk, biome, net.minecraft.world.item.ItemStack(net.minecraft.world.item.Items.BONE)))}], " +
                    "a feather -> [${names(com.rickygamer28.sanctuary.compat.PastureLootBridge.finds(level, pk, biome, net.minecraft.world.item.ItemStack(net.minecraft.world.item.Items.FEATHER)))}]")
            }
        }
        // Cobbreeding: a baby with its inheritance, legendaries too; its eggs warm in the Incubator
        if (com.rickygamer28.sanctuary.compat.CobbreedingBridge.present) {
            for ((mom, dad) in listOf("eevee" to "eevee", "mew" to "mew")) {
                val m = com.cobblemon.mod.common.api.pokemon.PokemonSpecies.getByName(mom)?.create(30)
                val d = com.cobblemon.mod.common.api.pokemon.PokemonSpecies.getByName(dad)?.create(30)
                if (m == null || d == null) { log("cobbreeding: no $mom to test with"); continue }
                if (mom == "eevee") { m.gender = com.cobblemon.mod.common.pokemon.Gender.FEMALE; d.gender = com.cobblemon.mod.common.pokemon.Gender.MALE }
                val viaCobbreeding = com.rickygamer28.sanctuary.compat.CobbreedingBridge.baby(m, d, m.form)
                val baby = com.rickygamer28.sanctuary.life.Families.makeBaby(m, d, level)
                log("cobbreeding: $mom + $dad -> ${baby.species.name} lv${baby.level}, nature ${baby.nature.name.path}, ability ${baby.ability.name}, ball ${baby.caughtBall.name.path}, ivs ${baby.ivs.map { it.value }.joinToString("/")}, made with its rules: ${viaCobbreeding != null}")
            }
            val eggItem = net.minecraft.core.registries.BuiltInRegistries.ITEM.get(net.minecraft.resources.ResourceLocation.fromNamespaceAndPath("cobbreeding", "pokemon_egg"))
            val egg = net.minecraft.world.item.ItemStack(eggItem)
            val before = com.rickygamer28.sanctuary.compat.CobbreedingBridge.ticksLeft(egg)
            com.rickygamer28.sanctuary.compat.CobbreedingBridge.warm(egg, 40)
            log("cobbreeding egg: is its egg ${com.rickygamer28.sanctuary.compat.CobbreedingBridge.isEgg(egg)}, timer $before -> ${com.rickygamer28.sanctuary.compat.CobbreedingBridge.ticksLeft(egg)} after one second in the Incubator")
        }
        // the sanctuary's advancements (quest mods use them as tasks): all of them load
        val advIds = listOf("root", "heart_1", "heart_5", "heart_10", "golden_heart", "guardian", "residents_50", "residents_200", "residents_600",
            "first_egg", "hatched_25", "visitor_stayed", "shiny_visitor", "requests_25", "all_awake")
        val missing = advIds.filter { level.server.advancements.get(net.minecraft.resources.ResourceLocation.fromNamespaceAndPath(CobblemonSanctuary.MOD_ID, "sanctuary/$it")) == null }
        log("advancements: ${advIds.size - missing.size}/${advIds.size} loaded" + if (missing.isEmpty()) "" else ", MISSING: $missing")
        // the Sanctuary Charm: its recipe, and the charm slot tags of Accessories and Curios
        val charm = net.minecraft.world.item.ItemStack(com.rickygamer28.sanctuary.registry.ModContent.SANCTUARY_CHARM.get())
        fun inTag(ns: String) = charm.`is`(net.minecraft.tags.TagKey.create(net.minecraft.core.registries.Registries.ITEM, net.minecraft.resources.ResourceLocation.fromNamespaceAndPath(ns, "charm")))
        val recipe = level.server.recipeManager.byKey(net.minecraft.resources.ResourceLocation.fromNamespaceAndPath(CobblemonSanctuary.MOD_ID, "sanctuary_charm")).isPresent
        // loading the crafting menu applies the charm's crafting lock (it would fail loudly here if it didn't fit)
        val craftingLock = runCatching { net.minecraft.world.inventory.CraftingMenu::class.java.declaredMethods.size; "applied" }.getOrElse { "FAILED: $it" }
        log("sanctuary charm: crafting lock $craftingLock (unlocks at Valley Heart level ${com.rickygamer28.sanctuary.life.Requests.CHARM_LEVEL}), recipe $recipe, accessories:charm ${inTag("accessories")}, curios:charm ${inTag("curios")}, worn in a slot here ${com.rickygamer28.sanctuary.compat.Charm.wearable}")
        if (com.rickygamer28.sanctuary.compat.TrainerVisits.present) log("radical cobblemon trainers: " + com.rickygamer28.sanctuary.compat.TrainerVisits.selfCheck())
        try { File("selftest-report.txt").writeText(report.toString()) } catch (_: Exception) {}
    }

    internal val DECOR_ROCK = setOf(Blocks.MOSSY_COBBLESTONE, Blocks.COBBLESTONE, Blocks.PACKED_ICE, Blocks.BASALT, Blocks.POLISHED_ANDESITE,
        Blocks.SMOOTH_STONE, Blocks.BONE_BLOCK, Blocks.CALCITE, Blocks.AMETHYST_BLOCK, Blocks.STONE, Blocks.ANDESITE, Blocks.WEATHERED_COPPER,
        Blocks.EXPOSED_COPPER, Blocks.RAW_IRON_BLOCK, Blocks.SMOOTH_BASALT, Blocks.BLACKSTONE, Blocks.SNOW_BLOCK,
        // (the ruined plateaus' broken pillars)
        Blocks.STONE_BRICKS, Blocks.MOSSY_STONE_BRICKS, Blocks.CRACKED_STONE_BRICKS, Blocks.CHISELED_STONE_BRICKS,
        // (the tuff mountain's dripstone clusters, the dragon outcrops' crags)
        Blocks.DRIPSTONE_BLOCK, Blocks.TERRACOTTA) +
        // (the custom types' outcrops and spires)
        com.rickygamer28.sanctuary.world.CustomTypes.DECOR

    /** Plain rock alone above the ground could be a leftover, so it isn't excused as a decoration. */
    internal val PLAIN_ROCK = setOf(Blocks.STONE, Blocks.ANDESITE, Blocks.SNOW_BLOCK, Blocks.BLACKSTONE)

    private val FIRST = listOf("water", "grass", "fire", "rock")
    /** Two custom types (as Gravelmon's would be), each with a habitat of its own from the start… */
    private val CUSTOM = listOf("blood", "digital")
    /** …and two with only a few Pokémon, each with a pocket in the habitat it lives in (Cosmic in Fairy, Slime in Poison). */
    private val CUSTOM_POCKETS = listOf("cosmic", "slime")
    /** …and two with a sub-biome: Light in the Fairy meadows (just begun), Eldritch in the Ghost woods (fully grown). */
    private val CUSTOM_SUBS = mapOf("light" to 0.0, "eldritch" to 1.0)

    private fun counts(zones: List<String>): LinkedHashMap<String, Int> {
        val counts = linkedMapOf<String, Int>()
        ZoneLayout.HABITATS.forEachIndexed { i, z -> if (z in zones) counts[z] = 40 + (i * 37) % 160 }
        CUSTOM.forEachIndexed { i, z -> if (z in zones) counts[z] = 30 + i * 10 }
        return counts
    }

    /** What Residents does when new types move in: wake them, fit new habitats into free meadows, rebuild. */
    private fun wakeTheRest(s: Sanctuary) {
        val counts = counts(ZoneLayout.HABITATS + CUSTOM)
        val newTypes = ZoneLayout.HABITATS.filter { it !in s.unlocked }
        s.typeCounts = counts
        s.unlocked = linkedSetOf(ZoneLayout.HUB) + ZoneLayout.HABITATS + CUSTOM.filter { it in s.habitats } + CUSTOM_POCKETS + CUSTOM_SUBS.keys
        s.unlockedChanged = true
        SanctuaryGenerator.redoCaves(s)
        s.rebuildZones += newTypes.filter { z -> ZoneLayout.pockets(s).any { it.zone == z } }
        s.rebuildZones += newTypes.filter { it in s.habitats }
        for (zone in ZoneLayout.HABITATS) {
            if (zone in s.habitats) continue
            val hb = ZoneLayout.fitIn(s, zone, counts[zone] ?: 1) ?: continue
            s.habitats[zone] = hb
            s.rebuildZones += zone
        }
        s.generationDirty = true
    }

    private fun create(server: MinecraftServer, level: ServerLevel, data: SanctuaryData, now: Long): Sanctuary {
        val size = runCatching { SanctuarySize.valueOf(sizeArg!!.uppercase()) }.getOrDefault(SanctuarySize.MEDIUM)
        val seed = System.getProperty("sanctuary.selftest.seed")?.toLongOrNull() ?: 12345L
        val slot = data.nextSlot++
        val sanctuary = Sanctuary(UUID.randomUUID(), UUID(0, 1), "SelfTest", SanctuaryDimension.centerForSlot(slot), size, SanctuaryState.ACTIVE, seed, slot)
        // (built as an older version would: no rivers, routes straight over the cave mouths; then the update comes)
        sanctuary.routeStyle = 1
        data.sanctuaries[sanctuary.id] = sanctuary
        plan(sanctuary)
        sanctuary.rebuild()
        startedAt = now
        stageStart = now
        log("around the town: " + sanctuary.habitats.entries.sortedBy { Math.floorMod((it.value.angle * 1000).toLong(), (2 * Math.PI * 1000).toLong()) }.joinToString(" > ") { it.key })
        log("selftest: size $size (radius ${size.radius}), seed $seed, habitats ${sanctuary.habitats.keys}")
        return sanctuary
    }

    private fun logRivers(s: Sanctuary) {
        for ((i, r) in com.rickygamer28.sanctuary.world.Rivers.rivers(s).withIndex()) {
            val seq = ArrayList<String>()
            for (z in r.zones) if (seq.lastOrNull() != z) seq += z
            log("river $i (style ${s.riverStyle}): ${r.along.last().toInt()} long through ${seq.joinToString(">")}")
        }
    }

    /** A sanctuary laid out as the test's, not built (for the showcase's river plans). */
    fun planFor(size: SanctuarySize, seed: Long, slot: Int, zones: List<String> = ZoneLayout.HABITATS): Sanctuary {
        val s = Sanctuary(UUID.randomUUID(), UUID(0, 1), "Plan", SanctuaryDimension.centerForSlot(slot), size, SanctuaryState.ACTIVE, seed, slot)
        plan(s, zones)
        return s
    }

    /** The given habitats awake (all by default), with made-up resident numbers, and the region laid out. */
    private fun plan(s: Sanctuary, zones: List<String> = ZoneLayout.HABITATS) {
        val counts = counts(zones)
        s.typeCounts = counts
        s.unlocked = linkedSetOf(ZoneLayout.HUB) + zones
        s.customCounts = counts.filterKeys { it in CUSTOM } + CUSTOM_POCKETS.associateWith { 6 }
        s.habitats.clear()
        s.habitats.putAll(ZoneLayout.plan(s, counts))
        s.planned = true
        s.planRadius = s.size.radius
        s.generationDirty = true
        // (a full Valley Heart, so the routes get their decorations and the landmarks their lanterns)
        s.heart = 1000
        if (zones.any { it in CUSTOM }) {
            s.customPockets.clear()
            s.customPockets += CUSTOM_POCKETS
            s.customSubs.clear()
            s.customSubs.putAll(CUSTOM_SUBS)
            // (the owner sends Eldritch to the Rock mountain: its sub-biome goes there)
            s.customHomes["eldritch"] = "rock"
            s.unlocked = s.unlocked + CUSTOM_POCKETS + CUSTOM_SUBS.keys
            log("sub-biomes: " + CUSTOM_SUBS.keys.joinToString { t -> ZoneLayout.customPocket(s, t)?.let { "$t in ${it.host} r${it.r} at (${it.x - s.center.x}, ${it.z - s.center.z})" } ?: "$t (no room)" })
            log("custom pockets: " + CUSTOM_POCKETS.joinToString { t -> ZoneLayout.customPocket(s, t)?.let { "$t in ${it.host} r${it.r} at (${it.x - s.center.x}, ${it.z - s.center.z})" } ?: "$t (no room)" })
        }
    }

    // ------------------------------------------------------------------ the scan

    private var scanLevel: ServerLevel? = null
    /** What each column's top was at the previous scan ("y block"), to see what a problem column used to be. */
    private var before = HashMap<Long, String>()
    private var now = HashMap<Long, String>()

    /** What the column is made of, from a little under [from] up to its top: "stone x3, packed_ice x5, air…". */
    private fun profile(level: ServerLevel, x: Int, z: Int, from: Int): String {
        val top = level.getHeight(Heightmap.Types.WORLD_SURFACE, x, z)
        val out = ArrayList<String>()
        var last = ""
        var n = 0
        for (y in from..top) {
            val name = net.minecraft.core.registries.BuiltInRegistries.BLOCK.getKey(level.getBlockState(BlockPos(x, y, z)).block).path
            if (name == last) { n++; continue }
            if (n > 0) out += if (n > 1) "$last x$n" else last
            last = name; n = 1
        }
        if (n > 0) out += if (n > 1) "$last x$n" else last
        return "[from y$from: ${out.joinToString(", ")}]"
    }

    /**
     * Places a player could never walk out of: players can't break blocks in a sanctuary, so from every spot they can
     * stand on, on the land or on a cave's floor, there must be a way back to the town, climbing a block at a time
     * (or a ladder or vines), dropping any height, through doors and gates, and never through lava. Each place that
     * has none comes back once: a spot in it, and how many columns it covers.
     */
    private fun trapped(level: ServerLevel, s: Sanctuary): List<Pair<BlockPos, String>> {
        val r = s.size.radius - 3
        val side = 2 * r + 1
        val cx = s.center.x
        val cz = s.center.z
        val n = side * side
        fun col(dx: Int, dz: Int) = (dx + r) * side + (dz + r)
        fun inside(dx: Int, dz: Int) = dx >= -r && dx <= r && dz >= -r && dz <= r && dx * dx + dz * dz <= r * r
        val none = Int.MIN_VALUE
        // where one stands: on top (a tree's crown counts), on the ground under the leaves, and on a cave's floor
        val L = 3
        val stand = Array(L) { IntArray(n) { none } }
        val pos = BlockPos.MutableBlockPos()
        fun lava(x: Int, y: Int, z: Int) = level.getFluidState(pos.set(x, y, z)).`is`(net.minecraft.tags.FluidTags.LAVA)
        fun solid(x: Int, y: Int, z: Int): Boolean {
            pos.set(x, y, z)
            val st = level.getBlockState(pos)
            if (st.`is`(BlockTags.DOORS) || st.`is`(BlockTags.FENCE_GATES) || st.`is`(BlockTags.TRAPDOORS)) return false
            return !st.getCollisionShape(level, pos).isEmpty
        }
        fun climbable(x: Int, y: Int, z: Int) = level.getBlockState(pos.set(x, y, z)).`is`(BlockTags.CLIMBABLE)
        for (dx in -r..r) for (dz in -r..r) {
            if (!inside(dx, dz)) continue
            val x = cx + dx
            val z = cz + dz
            val i = col(dx, dz)
            var h = level.getHeight(Heightmap.Types.MOTION_BLOCKING, x, z)
            // (on top of what one bumps into but the height map leaves out: carpets, lily pads, gem clusters…)
            var k = 0
            while (k++ < 3 && solid(x, h, z)) h++
            // (room to stand: two blocks)
            if (!lava(x, h - 1, z) && !solid(x, h + 1, z)) stand[0][i] = h
            // (the ground under a tree's leaves: one walks there, under them)
            var g = level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, x, z)
            k = 0
            while (k++ < 3 && solid(x, g, z)) g++
            if (g < h && !solid(x, g, z) && !solid(x, g + 1, z) && !lava(x, g - 1, z) && !lava(x, g, z)) stand[1][i] = g
            val c = Caves.at(s, x, z) ?: continue
            val low = if (stand[1][i] != none) stand[1][i] else h
            var y = minOf(c.ceil - 1, low - 2)
            if (y < c.floor || solid(x, y, z)) continue
            while (y > c.floor - 6 && !solid(x, y - 1, z) && !lava(x, y - 1, z)) y--
            if (lava(x, y - 1, z) || !solid(x, y - 1, z)) continue
            if (y < low && !solid(x, y + 1, z)) stand[2][i] = y
        }
        /** Can one go from standing at [ya] in column (ax, az) to standing at [yb] in the column beside it (bx, bz)? */
        fun move(ax: Int, az: Int, ya: Int, bx: Int, bz: Int, yb: Int): Boolean {
            val up = yb - ya
            if (up > 1) {
                // only by a ladder or vines
                if ((ya until yb).none { climbable(bx, it, bz) || climbable(ax, it, az) }) return false
            }
            val top = maxOf(ya, yb)
            for (y in ya..top + 1) if (solid(ax, y, az) || lava(ax, y, az)) return false
            for (y in yb..top + 1) if (solid(bx, y, bz) || lava(bx, y, bz)) return false
            return true
        }
        // from the town outwards, backwards: every spot from which the town can be reached
        val reached = Array(L) { java.util.BitSet(n) }
        val queue = ArrayDeque<Int>()
        for (dx in -10..10) for (dz in -10..10) {
            if (!inside(dx, dz) || dx * dx + dz * dz > 100) continue
            val i = col(dx, dz)
            if (stand[0][i] == none) continue
            reached[0].set(i); queue.addLast(i * L)
            if (stand[1][i] != none) { reached[1].set(i); queue.addLast(i * L + 1) }
        }
        val steps = listOf(1 to 0, -1 to 0, 0 to 1, 0 to -1)
        /** Over the column between, to the one past it: no higher, with room all the way for the jump. */
        fun leap(ax: Int, az: Int, ya: Int, mx: Int, mz: Int, bx: Int, bz: Int, yb: Int): Boolean {
            if (yb > ya) return false
            for (y in ya..ya + 2) if (solid(ax, y, az) || solid(mx, y, mz) || lava(mx, y, mz)) return false
            for (y in yb..ya + 2) if (solid(bx, y, bz) || lava(bx, y, bz)) return false
            return true
        }
        while (queue.isNotEmpty()) {
            val node = queue.removeFirst()
            val bi = node / L
            val bl = node % L
            val bdx = bi / side - r
            val bdz = bi % side - r
            val yb = stand[bl][bi]
            for ((ox, oz) in steps) {
                val adx = bdx + ox
                val adz = bdz + oz
                if (!inside(adx, adz)) continue
                val ai = col(adx, adz)
                for (al in 0 until L) {
                    val ya = stand[al][ai]
                    if (ya == none || reached[al].get(ai)) continue
                    if (!move(cx + adx, cz + adz, ya, cx + bdx, cz + bdz, yb)) continue
                    reached[al].set(ai)
                    queue.addLast(ai * L + al)
                }
                // and from two columns away, jumping the one between
                val jdx = bdx + ox * 2
                val jdz = bdz + oz * 2
                if (!inside(jdx, jdz)) continue
                val ji = col(jdx, jdz)
                for (jl in 0 until L) {
                    val ya = stand[jl][ji]
                    if (ya == none || reached[jl].get(ji)) continue
                    if (!leap(cx + jdx, cz + jdz, ya, cx + adx, cz + adz, cx + bdx, cz + bdz, yb)) continue
                    reached[jl].set(ji)
                    queue.addLast(ji * L + jl)
                }
            }
        }
        // where one can get to from the town: only the spots one can get to and not back from are traps (a pocket
        // nobody can get into, say under low branches, is none)
        val got = Array(L) { java.util.BitSet(n) }
        run {
            val q = ArrayDeque<Int>()
            for (dx in -10..10) for (dz in -10..10) {
                if (!inside(dx, dz) || dx * dx + dz * dz > 100) continue
                val i = col(dx, dz)
                for (l in 0 until L) if (stand[l][i] != none) { got[l].set(i); q.addLast(i * L + l) }
            }
            while (q.isNotEmpty()) {
                val node = q.removeFirst()
                val ai = node / L
                val ya = stand[node % L][ai]
                val adx = ai / side - r
                val adz = ai % side - r
                for ((ox, oz) in steps) {
                    val bdx = adx + ox
                    val bdz = adz + oz
                    if (!inside(bdx, bdz)) continue
                    val bi = col(bdx, bdz)
                    for (bl in 0 until L) {
                        val yb = stand[bl][bi]
                        if (yb == none || got[bl].get(bi)) continue
                        if (!move(cx + adx, cz + adz, ya, cx + bdx, cz + bdz, yb)) continue
                        got[bl].set(bi); q.addLast(bi * L + bl)
                    }
                    val jdx = adx + ox * 2
                    val jdz = adz + oz * 2
                    if (!inside(jdx, jdz)) continue
                    val ji = col(jdx, jdz)
                    for (jl in 0 until L) {
                        val yj = stand[jl][ji]
                        if (yj == none || got[jl].get(ji)) continue
                        if (!leap(cx + adx, cz + adz, ya, cx + bdx, cz + bdz, cx + jdx, cz + jdz, yj)) continue
                        got[jl].set(ji); q.addLast(ji * L + jl)
                    }
                }
            }
        }
        for (l in 0 until L) for (i in 0 until n) if (!got[l].get(i)) reached[l].set(i)
        /** The land's planned way out of (x, z), walked with the same rules: the first step that can't be taken. */
        fun wayOut(x: Int, z: Int, y: Int): String {
            val way = com.rickygamer28.sanctuary.world.Escapes.way(s, x, z, ZoneLayout.ring())
            if (way.size < 2) return "no planned way"
            var px = x; var pz = z; var py = y
            for ((i, step) in way.withIndex()) {
                if (i == 0) continue
                val (nx, nz, target) = step
                val ndx = nx - cx; val ndz = nz - cz
                if (!inside(ndx, ndz)) return "planned way leaves the part looked at after $i steps"
                val ni = col(ndx, ndz)
                // (the spot there nearest the planned ground)
                var best = none
                for (l in 0 until L) { val yy = stand[l][ni]; if (yy != none && (best == none || kotlin.math.abs(yy - (target + 1)) < kotlin.math.abs(best - (target + 1)))) best = yy }
                if (best == none) return "step $i at (${ndx}, ${ndz}): nowhere to stand (planned ${target + 1})"
                if (!move(px, pz, py, nx, nz, best)) {
                    pos.set(nx, best, nz)
                    val what = (0..2).mapNotNull { dy -> level.getBlockState(BlockPos(nx, best + dy, nz)).takeIf { !it.getCollisionShape(level, BlockPos(nx, best + dy, nz)).isEmpty }?.let { "${net.minecraft.core.registries.BuiltInRegistries.BLOCK.getKey(it.block).path} at ${best + dy}" } } +
                        (0..2).mapNotNull { dy -> level.getBlockState(BlockPos(px, py + dy, pz)).takeIf { !it.getCollisionShape(level, BlockPos(px, py + dy, pz)).isEmpty }?.let { "over the last step: ${net.minecraft.core.registries.BuiltInRegistries.BLOCK.getKey(it.block).path} at ${py + dy}" } }
                    return "step $i of ${way.size} at (${ndx}, ${ndz}): from $py to $best (planned ${target + 1})" + (if (what.isEmpty()) "" else ": " + what.joinToString(", "))
                }
                px = nx; pz = nz; py = best
            }
            return "planned way out (${way.size} steps) walks fine"
        }
        // the spots left, grouped into the places they make up (the Valley Heart's pieces, landmarks, dens and the
        // route's decorations aren't counted: built things, with their own insides)
        val out = ArrayList<Triple<BlockPos, Int, String>>()
        val seen = java.util.BitSet(n * L)
        for (dx in -r..r) for (dz in -r..r) {
            if (!inside(dx, dz)) continue
            val i0 = col(dx, dz)
            for (l0 in 0 until L) {
                if (stand[l0][i0] == none || reached[l0].get(i0) || seen.get(i0 * L + l0)) continue
                var size = 0
                var first: BlockPos? = null
                var caveCols = 0
                var minX = Int.MAX_VALUE; var maxX = Int.MIN_VALUE; var minZ = Int.MAX_VALUE; var maxZ = Int.MIN_VALUE
                // the smallest climb out: onto a spot from which the town can be reached
                var climb = Int.MAX_VALUE
                var climbAt = ""
                var onApron = false
                val q = ArrayDeque<Int>()
                q.addLast(i0 * L + l0); seen.set(i0 * L + l0)
                while (q.isNotEmpty()) {
                    val node = q.removeFirst()
                    val i = node / L
                    val l = node % L
                    val ddx = i / side - r
                    val ddz = i % side - r
                    val x = cx + ddx
                    val z = cz + ddz
                    if (!(Landmarks.near(s, x, z) || Dens.covers(s, x, z) || com.rickygamer28.sanctuary.world.HabitatUpgrades.covers(s, x, z))) {
                        size++
                        if (first == null) first = BlockPos(x, stand[l][i], z)
                        if (l == 2) caveCols++
                        minX = minOf(minX, ddx); maxX = maxOf(maxX, ddx); minZ = minOf(minZ, ddz); maxZ = maxOf(maxZ, ddz)
                        if (Caves.apron(s, x, z, only = null) > 0.5) onApron = true
                    }
                    for ((ox, oz) in steps) {
                        if (!inside(ddx + ox, ddz + oz)) continue
                        val j = col(ddx + ox, ddz + oz)
                        for (lj in 0 until L) {
                            if (stand[lj][j] == none || !reached[lj].get(j)) continue
                            val up = stand[lj][j] - stand[l][i]
                            if (up < climb) { climb = up; climbAt = "(${ddx + ox}, ${stand[lj][j]}, ${ddz + oz})" }
                        }
                    }
                    for (ox in -1..1) for (oz in -1..1) {
                        if (!inside(ddx + ox, ddz + oz)) continue
                        val j = col(ddx + ox, ddz + oz)
                        for (lj in 0 until L) {
                            if (stand[lj][j] == none || reached[lj].get(j) || seen.get(j * L + lj)) continue
                            // (the same place: beside it, and near it in height)
                            if (kotlin.math.abs(stand[lj][j] - stand[l][i]) > 4) continue
                            seen.set(j * L + lj); q.addLast(j * L + lj)
                        }
                    }
                }
                // (not right by the edge of the part looked at: a step past it is out of sight)
                if (size > 0 && first != null && (first.x - cx) * (first.x - cx) + (first.z - cz) * (first.z - cz) < (r - 4) * (r - 4))
                    out += Triple(first, size, "$size columns${if (caveCols > 0) " ($caveCols in a cave)" else ""}, ${maxX - minX + 1}x${maxZ - minZ + 1}; ${wayOut(first.x, first.z, first.y)}" +
                        (if (climb == Int.MAX_VALUE) ", no way out beside it" else ", way out: a climb of $climb to $climbAt") + (if (onApron) ", at a cave mouth" else ""))
            }
        }
        // (the biggest places first)
        return out.sortedByDescending { it.second }.map { it.first to it.third }
    }

    private class Finding(val name: String) {
        var count = 0
        val samples = ArrayList<String>()
        val kinds = HashMap<String, Int>()
        fun add(s: Sanctuary, x: Int, y: Int, z: Int, note: String = "") {
            count++
            val level = scanLevel
            val zone = ZoneLayout.locate(s, x, z)?.zone ?: "-"
            val pocket = ZoneLayout.pocketAt(s, x, z)?.takeIf { it.first.live(s) && it.second <= it.first.r + 1.5 }?.first?.zone
            val key = zone + (if (pocket != null) "/pocket:$pocket" else "") + (if (level != null) "/" + net.minecraft.core.registries.BuiltInRegistries.BLOCK.getKey(level.getBlockState(BlockPos(x, y, z)).block).path else "")
            kinds[key] = (kinds[key] ?: 0) + 1
            val idx = com.rickygamer28.sanctuary.world.ColumnOrder.indexOf(x - s.center.x, z - s.center.z)
            val bits = if (idx >= 0) " dressed=${s.dressed.get(idx)} nature=${s.decorated.get(idx)} extras=${s.furnished.get(idx)} meadow=${s.meadow.get(idx)}" else ""
            val was = before[BlockPos.asLong(x, 0, z)]?.let { " was: $it" } ?: ""
            // two examples of each kind (zone and block), with what the column is made of
            if (kinds[key]!! <= 2 && samples.size < 16) samples += "[$key] (${x - s.center.x}, ${y}, ${z - s.center.z})${if (note.isNotEmpty()) " $note" else ""}" +
                (if (level != null) " " + profile(level, x, z, y - 6) + bits + was + " trace: " + com.rickygamer28.sanctuary.world.Trace.of(x, z) else "")
        }
    }

    private fun scan(level: ServerLevel, s: Sanctuary) {
        log("passes: ${com.rickygamer28.sanctuary.world.SanctuaryGenerator.timeline(s)}")
        log("plan: ready ${com.rickygamer28.sanctuary.world.HeightPlan.isReady(s)}; its last check put right (pillars, dips) ${com.rickygamer28.sanctuary.world.HeightPlan.lastCheck[s.id]}; patched round moved landmarks ${com.rickygamer28.sanctuary.world.HeightPlan.patches} times so far")
        log("time spent: ${Perf.report()}")
        Perf.reset()
        log("server thread: ${Sampler.report()}")
        log("quiet build: on ${com.rickygamer28.sanctuary.world.QuietBuild.enabled()}; block changes held back so far ${com.rickygamer28.sanctuary.world.QuietBuild.held}, chunks still to send ${com.rickygamer28.sanctuary.world.QuietBuild.pending(s.id)}")
        scanLevel = level
        val f = linkedMapOf<String, Finding>()
        fun find(name: String) = f.getOrPut(name) { Finding(name) }
        // the town's buildings that are due go up now (as they would over the next few minutes), so they're looked at too;
        // a mod's building that finds no room in the town or its meadows is a problem
        runCatching {
            val settled = com.rickygamer28.sanctuary.world.TownBuildings.settle(level, s)
            if (settled.isNotEmpty()) log("town buildings settled: ${settled.joinToString("; ")}")
            for (line in settled) if (" no room" in line && com.rickygamer28.sanctuary.world.ModBuildings.KINDS.any { line.startsWith("$it:") })
                find("mod building with no room").add(s, s.center.x, s.center.y, s.center.z, line.substringBefore(':'))
        }.onFailure { log("town buildings settled: FAILED ($it)") }
        val r = s.size.radius - 3
        var columns = 0
        var unloaded = 0
        val water = BiomeDresser.WATER_Y
        val seenLeaves = HashSet<Long>()
        seenFloating.clear()
        for (dx in -r..r) for (dz in -r..r) {
            if (dx * dx + dz * dz > r * r) continue
            val x = s.center.x + dx
            val z = s.center.z + dz
            // load it (the builder's chunks have unloaded since; a test may wait for the disk)
            if (!level.hasChunk(x shr 4, z shr 4)) { unloaded++; level.getChunk(x shr 4, z shr 4) }
            columns++
            val hit = ZoneLayout.locate(s, x, z) ?: continue
            if (Landmarks.near(s, x, z) || Dens.covers(s, x, z)) continue
            // (a sleeping habitat is a flat meadow at the valley floor, unless a river runs through it)
            val asleep = hit.zone !in s.unlocked && hit.dist <= s.size.radius - 1.6
            val target = BiomeDresser.targetHeight(s, x, z, ZoneLayout.HABITATS).let {
                if (asleep && com.rickygamer28.sanctuary.world.Rivers.at(s, x, z)?.water != true) maxOf(it, com.rickygamer28.sanctuary.SanctuaryDimension.GROUND_Y) else it }
            val top = level.getHeight(Heightmap.Types.WORLD_SURFACE, x, z) - 1
            now[BlockPos.asLong(x, 0, z)] = "$top " + net.minecraft.core.registries.BuiltInRegistries.BLOCK.getKey(level.getBlockState(BlockPos(x, top, z)).block).path +
                "/" + (level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, x, z) - 1)
            // the ground: the highest natural block, not counting plants, leaves, logs and decorations (nor the
            // Valley Heart's pieces: they're checked on their own, and the ground under them is checked here)
            val upgraded = com.rickygamer28.sanctuary.world.HabitatUpgrades.covers(s, x, z)
            fun piece(yy: Int) = upgraded && com.rickygamer28.sanctuary.world.HabitatUpgrades.isPiece(s, BlockPos(x, yy, z))
            var ground = top
            while (ground > level.minBuildHeight) {
                val st = level.getBlockState(BlockPos(x, ground, z))
                // (ice on a river or tarn isn't ground: the water's under it)
                if (BiomeDresser.isNatural(st) && st.fluidState.isEmpty && !piece(ground) && !(st.`is`(Blocks.ICE) && ground == water && target < water)) break
                // (a custom type's spire stone standing in for its ground)
                if (ground <= target && st.block in com.rickygamer28.sanctuary.world.CustomTypes.DECOR) break
                ground--
            }
            val cave = Caves.at(s, x, z)
            // an open cave mouth is dug down to the cave floor (a roofed one keeps its ground)
            val expected = if (cave != null && cave.mouth && target - cave.ceil < 4) cave.floor - 1 else target
            // decorations standing on the ground (boulders, spikes, pylons, basalt columns) aren't ground
            val decorOnly = ground > target && (target + 1..ground).filter { !piece(it) }.map { yy -> level.getBlockState(BlockPos(x, yy, z)) }.filter { !it.isAir && !it.canBeReplaced() }.map { it.block }.let { bl ->
                // (a short column of plain rock on other ground is a decoration too: the blackstone volcano's columns)
                bl.all { it in DECOR_ROCK } && (bl.any { it !in PLAIN_ROCK } || bl.size <= 3) }
            val diff = if (decorOnly) 0 else ground - expected
            // apricorns hanging from nothing (their tree's leaves gone)
            for (yy in ground + 1..top) if (BiomeDresser.isLooseApricorn(level, BlockPos(x, yy, z))) find("apricorn hanging from nothing").add(s, x, yy, z, "zone ${hit.zone}")
            fun why(): String {
                val base = BiomeDresser.baseHeight(s, x, z)
                val cover = Caves.cover(s, x, z)
                Caves.forget(s.id)
                val fresh = BiomeDresser.targetHeight(s, x, z, ZoneLayout.HABITATS)
                val c2 = Caves.at(s, x, z)
                return "target=$target base=$base cover=${"%.1f".format(cover)} fresh=$fresh cave=${cave?.let { "${it.floor}..${it.ceil}${if (it.mouth) " mouth" else ""}" }}/${c2?.let { "${it.floor}..${it.ceil}" }} nb=${hit.neighbour} edge=${"%.0f".format(hit.edgeDistance)}"
            }
            // (a spring's stream is cut into the slope on purpose)
            val stream = com.rickygamer28.sanctuary.world.HabitatUpgrades.flowColumn(s, x, z)
            if (diff > 3 && !stream) find("ground too high (>3 over its height)").add(s, x, ground, z, "zone ${hit.zone} +$diff ${why()}")
            if (diff < -3 && !stream) find("ground too low (>3 under its height)").add(s, x, ground, z, "zone ${hit.zone} $diff ${why()} river=${com.rickygamer28.sanctuary.world.Rivers.at(s, x, z)?.let { "%.1f/%.1f".format(it.dist, it.half) }} pieces=${(ground..ground + 8).filter { piece(it) }} keys=${s.habitatPieces.filter { (_, p) -> p.blocks.any { b -> BlockPos.getX(b) == x && BlockPos.getZ(b) == z } }.keys}")
            // water where the ground is under the water line
            if (target < water && cave == null) {
                val st = level.getBlockState(BlockPos(x, water, z))
                if (!st.`is`(Blocks.WATER) && !st.`is`(Blocks.ICE) && !st.fluidState.isSource && !st.`is`(Blocks.LILY_PAD) && !piece(water)) find("missing water").add(s, x, water, z, "zone ${hit.zone} has ${st.block.name.string}")
            }
            // water standing above the water line with air beside it (it would spill)
            // (but for a waterfall's, on purpose)
            if (!com.rickygamer28.sanctuary.world.HabitatUpgrades.flowColumn(s, x, z)) for (y in water + 1..top) {
                val p = BlockPos(x, y, z)
                if (!level.getBlockState(p).`is`(Blocks.WATER) || piece(y)) continue
                if (Direction.Plane.HORIZONTAL.any { level.getBlockState(p.relative(it)).isAir } || level.getBlockState(p.below()).isAir) { find("spilling water").add(s, x, y, z); break }
            }
            // things in the air: the lowest block of each hanging piece (posts, lanterns and logs too)
            var y = top
            var checks = 0
            while (y > ground && checks < 8) {
                val p = BlockPos(x, y, z)
                y--
                val st = level.getBlockState(p)
                if (st.isAir || !st.fluidState.isEmpty || piece(p.y)) continue
                if (!level.getBlockState(p.below()).isAir) continue
                checks++
                if (st.`is`(BlockTags.LEAVES)) {
                    if (p.asLong() in seenLeaves) continue
                    // (a stray leaf or two of a tree's own crown, joined to it only at a corner, as azaleas grow them,
                    // isn't a crown left without its trunk)
                    val before = seenLeaves.size
                    if (!leavesHaveTrunk(level, p, seenLeaves) && !(seenLeaves.size - before <= 4 && logNear(level, p, 4)))
                        find("leaves with no trunk").add(s, x, p.y, z)
                } else if (p.asLong() !in seenFloating && floating(level, p)) {
                    // (for a mushroom's cap: is there a stem near it, and how big is the piece?)
                    val note = if (st.`is`(Blocks.RED_MUSHROOM_BLOCK) || st.`is`(Blocks.BROWN_MUSHROOM_BLOCK)) {
                        var stems = 0
                        for (ox in -3..3) for (oz in -3..3) for (oy in -8..4) if (level.getBlockState(p.offset(ox, oy, oz)).`is`(Blocks.MUSHROOM_STEM)) stems++
                        val around = ArrayList<String>()
                        for (oy in -1..1) for (ox in -1..1) for (oz in -1..1) { val q = p.offset(ox, oy, oz); val b = level.getBlockState(q); if (!b.isAir && (ox != 0 || oy != 0 || oz != 0)) around += "$ox,$oy,$oz=${net.minecraft.core.registries.BuiltInRegistries.BLOCK.getKey(b.block).path}" }
                        " (stems near: $stems; landmark ${com.rickygamer28.sanctuary.world.Landmarks.near(s, x, z)} upgraded ${com.rickygamer28.sanctuary.world.HabitatUpgrades.covers(s, x, z)} den ${com.rickygamer28.sanctuary.world.Dens.covers(s, x, z)}; around $around)"
                    } else ""
                    find("floating piece").add(s, x, p.y, z, st.block.name.string + note)
                }
            }
            // something standing in a lake that doesn't belong there (a post, a lantern, a log…)
            if (target < water) for (yy in target + 1..water + 3) {
                val st = level.getBlockState(BlockPos(x, yy, z))
                if (piece(yy)) continue
                if (st.isAir || BiomeDresser.isNatural(st) || st.`is`(Blocks.KELP) || st.`is`(Blocks.KELP_PLANT) || st.`is`(Blocks.SEAGRASS) ||
                    st.`is`(Blocks.TALL_SEAGRASS) || st.`is`(Blocks.SEA_PICKLE) || st.`is`(Blocks.LILY_PAD) || st.`is`(BlockTags.CORALS) ||
                    st.`is`(BlockTags.CORAL_BLOCKS) || st.`is`(BlockTags.WALL_CORALS) || st.`is`(Blocks.ICE) || !st.fluidState.isEmpty && st.block == Blocks.WATER) continue
                // (and the swamp's vines hanging down to the water from its trees, as the cleanup leaves them)
                if (st.`is`(BlockTags.LEAVES) || st.`is`(Blocks.VINE) || st.`is`(BlockTags.LOGS) && hit.zone != "water") continue
                find("thing standing in the lake").add(s, x, yy, z, st.block.name.string); break
            }
            // a route running into a cave mouth (it should go round)
            if (BiomeDresser.routeDistance(s, x, z) < 2.0 && cave != null && cave.mouth && s.routeStyle >= 2) find("route into a cave mouth").add(s, x, target, z, "zone ${hit.zone}")
            // a route that climbs in steps (more than a block from one route column to the next)
            if (BiomeDresser.routeDistance(s, x, z) < 1.3 && target >= water + 1) {
                for (d in Direction.Plane.HORIZONTAL) {
                    val nx = x + d.stepX
                    val nz = z + d.stepZ
                    if (BiomeDresser.routeDistance(s, nx, nz) >= 1.3) continue
                    val nt = BiomeDresser.targetHeight(s, nx, nz, ZoneLayout.HABITATS)
                    if (nt - target >= 2) {
                        val pk = ZoneLayout.pocketAt(s, x, z)?.let { "${it.first.zone}${if (it.first.sub) "(sub)" else ""} d=${"%.0f".format(it.second)}/r${it.first.r}" } ?: "-"
                        find("steep route").add(s, x, target, z, "$target->$nt toward ${ZoneLayout.locate(s, nx, nz)?.zone}; pocket $pk")
                        break
                    }
                }
            }
            // a lone pillar of ground
            if (ground >= target + 3 && !decorOnly) {
                var lower = 0
                for (d in Direction.Plane.HORIZONTAL) if (level.getHeight(Heightmap.Types.OCEAN_FLOOR, x + d.stepX, z + d.stepZ) - 1 <= ground - 2) lower++
                if (lower >= 3) find("lone pillar").add(s, x, ground, z, "target $target; beside: " + Direction.Plane.HORIZONTAL.joinToString(" | ") { d ->
                    val nx = x + d.stepX; val nz = z + d.stepZ
                    "${level.getHeight(Heightmap.Types.OCEAN_FLOOR, nx, nz) - 1}/${BiomeDresser.targetHeight(s, nx, nz, ZoneLayout.ring())} ${com.rickygamer28.sanctuary.world.Trace.of(nx, nz)}"
                })
            }
            // the cave must have rock over it (except at its mouths)
            if (cave != null && !cave.mouth) {
                val roof = BlockPos(x, cave.ceil + 1, z)
                if (level.getBlockState(roof).isAir) find("cave open to the sky").add(s, x, roof.y, z)
            }
        }
        caveCheck(level, s, ::find)
        // the Valley Heart's pieces in the habitats: whole, standing, their water and lava kept in, off the routes
        log(com.rickygamer28.sanctuary.world.HabitatUpgrades.check(level, s) { name, x, y, z, note -> find(name).add(s, x, y, z, note) })
        // the habitats' buildings and arches: what's up, every block of them one the valley counts as its own (else the
        // cleanup would take it for a player's), and a picture of each (once)
        runCatching {
            val H = com.rickygamer28.sanctuary.world.HabitatHouses
            val mine = s.habitatPieces.filterKeys { it.startsWith("g:") || it.startsWith("f:") && it.substringAfterLast(':') in H.NAMES }
            for ((key, p) in mine) for (i in p.blocks.indices) {
                if (p.placed[i] == "minecraft:air") continue
                val q = BlockPos.of(p.blocks[i])
                val st = level.getBlockState(q)
                if (!com.rickygamer28.sanctuary.world.ValleyBlocks.belongs(st)) { find("habitat building block not the valley's").add(s, q.x, q.y, q.z, "$key ${net.minecraft.core.registries.BuiltInRegistries.BLOCK.getKey(st.block)}"); break }
            }
            val wanted = ZoneLayout.HABITATS.filter { it in s.unlocked && s.habitats.containsKey(it) }.flatMap { z -> H.features(z).map { "f:$z:${it.name}" } + "g:$z" }
            log("habitat buildings: ${mine.size}/${wanted.size} up (${mine.keys.sorted().joinToString { it.removePrefix("f:") }}); not up: ${wanted.filter { it !in mine }.joinToString()}")
            if (!housePictures) {
                housePictures = true
                for ((key, p) in mine) {
                    val xs = p.blocks.map { BlockPos.of(it).x }; val zs = p.blocks.map { BlockPos.of(it).z }; val ys = p.blocks.map { BlockPos.of(it).y }
                    val at = BlockPos((xs.min() + xs.max()) / 2, ys.min(), (zs.min() + zs.max()) / 2)
                    runCatching { picture(level, at, "selftest-build-${key.replace(':', '-')}.png", r = 11, high = 21) }
                }
            }
        }.onFailure { log("habitat buildings: FAILED ($it)"); CobblemonSanctuary.LOGGER.error("[selftest] habitat buildings", it) }
        // dens: their way in must be open
        // places a player could never get out of (they can't break blocks here)
        for ((at, what) in trapped(level, s)) find("inescapable spot").add(s, at.x, at.y - 1, at.z, "$what; pieces here: ${com.rickygamer28.sanctuary.world.HabitatUpgrades.describeColumn(level, s, at.x, at.z)}; " +
            com.rickygamer28.sanctuary.world.Escapes.explain(s, at.x, at.z, ZoneLayout.ring()) + "; small hole: " + SanctuaryGenerator.holeWhy(level, s, at.x, at.z) + " (quick look: " + SanctuaryGenerator.holeQuick(level, s, at.x, at.z) + "; by a landmark ${com.rickygamer28.sanctuary.world.Landmarks.near(s, at.x, at.z)}, a piece ${com.rickygamer28.sanctuary.world.HabitatUpgrades.covers(s, at.x, at.z)}, a den ${com.rickygamer28.sanctuary.world.Dens.covers(s, at.x, at.z)}; " + SanctuaryGenerator.checkState(s, at.x, at.z) + ")")
        var dens = 0
        for (d in Dens.all(s)) {
            dens++
            level.getChunk(d.mouth)
            val side = d.dir.clockWise
            var blocked = 0
            for (i in 0..3) for (w in -1..1) for (dy in 0..2) {
                val p = d.mouth.relative(d.dir, i).relative(side, w).above(dy)
                val st = level.getBlockState(p)
                if (!st.isAir && !st.canBeReplaced() && st.fluidState.isEmpty) blocked++
            }
            if (blocked > 3) find("den entrance blocked").add(s, d.mouth.x, d.mouth.y, d.mouth.z, "$blocked blocks")
        }
        try { File("selftest-report.txt").writeText(report.toString()) } catch (_: Exception) {}
        ZoneLayout.why.clear(); ZoneLayout.forgetPockets(s.id)
        ZoneLayout.pockets(s)
        log("pocket spots turned down: ${ZoneLayout.why}")
        log("pockets: " + ZoneLayout.pockets(s).joinToString(", ") { "${it.zone} in ${it.host} r${it.r}${if (it.live(s)) "" else " (asleep)"}" })
        for ((why, at) in Trace.lastAt) {
            val (ax, az) = at.split(",").map { it.toInt() }
            if (ax != 0 || az != 0) log("last '$why' at (${ax - s.center.x}, ${az - s.center.z}): ${Trace.of(ax, az)}")
        }
        log("removed as players' blocks so far: ${Trace.removedBlocks}")
        log("scanned $columns columns ($unloaded loaded from disk); ${s.landmarks.count { it.value != Landmarks.NONE }} landmarks, $dens dens, ${ZoneLayout.pockets(s).count { it.live(s) }} pockets, ${s.decor.size} route decorations (${s.decor.values.groupingBy { it }.eachCount()}), ${s.litLandmarks.size} lit landmarks, town buildings ${s.landmarks.keys.filter { it.startsWith("building:") }}")
        val rv = com.rickygamer28.sanctuary.world.Rivers
        log("rivers: " + rv.rivers(s).mapIndexed { i, r -> "#$i ${r.length.toInt()} blocks through ${r.zones.distinct()} (up to ${"%.0f".format(2 * r.half.max())} wide)" } +
            "; crossings: " + rv.crossings(s).map { "${it.key}@(${it.x - s.center.x}, ${it.z - s.center.z}) ${it.axis}" } +
            (if (rv.why.isEmpty()) "" else "; not traced: ${rv.why}"))
        pictures(level, s, "stage$stage")
        if (f.isEmpty()) log("  no problems found")
        for (finding in f.values) {
            log("  ${finding.name}: ${finding.count}")
            log("      by zone/block: " + finding.kinds.entries.sortedByDescending { it.value }.take(10).joinToString(", ") { "${it.key} ${it.value}" })
            for (sample in finding.samples) log("      at $sample")
        }
        try { File("selftest-report.txt").writeText(report.toString()) } catch (_: Exception) {}
        before = now
        now = HashMap()
    }

    /**
     * The caves: every hall and entrance can be walked to from the first hall (through the joining tunnels), nothing
     * blocks the passages, no lava runs anywhere and no water got in.
     */
    private fun caveCheck(level: ServerLevel, s: Sanctuary, find: (String) -> Finding) {
        val halls = Caves.halls(s)
        if (halls.isEmpty()) { log("caves: none"); return }
        val network = Caves.network(s)
        log("caves: " + halls.joinToString(", ") { "${it.zone} hall r${it.hallR.toInt()} at (${(it.hallX - s.center.x).toInt()}, ${(it.hallZ - s.center.z).toInt()})" } +
            "; ${Caves.entrances(s).size} entrances, ${network?.links?.size ?: 0} joining tunnels (${network?.links?.joinToString { "${it.link!!.a}-${it.link.b} ${it.length.toInt()} long" }})")
        fun key(x: Int, z: Int) = (x.toLong() shl 32) or (z.toLong() and 0xFFFFFFFFL)
        fun open(x: Int, z: Int, spot: Caves.Spot): Boolean {
            level.getChunk(x shr 4, z shr 4)
            val a = level.getBlockState(BlockPos(x, spot.floor, z))
            val b = level.getBlockState(BlockPos(x, spot.floor + 1, z))
            return !a.isSolid && !b.isSolid
        }
        // walk the caves from each hall: its own entrances must be reachable, and the hall at the other end of each
        // open joining tunnel
        val comp = HashMap<Long, Int>()
        var blocked = 0
        var lava = 0
        for ((ci, h) in halls.withIndex()) {
            val sx = h.hallX.toInt()
            val sz = h.hallZ.toInt()
            if (key(sx, sz) in comp) continue
            val queue = ArrayDeque<Triple<Int, Int, Caves.Spot>>()
            val first = Caves.at(s, sx, sz)
            if (first == null || !open(sx, sz, first)) { find("cave hall floor blocked").add(s, sx, first?.floor ?: 0, sz, h.zone); continue }
            queue += Triple(sx, sz, first); comp[key(sx, sz)] = ci
            while (queue.isNotEmpty() && comp.size < 400_000) {
                val (x, z, spot) = queue.removeFirst()
                if (level.getBlockState(BlockPos(x, spot.floor - 1, z)).`is`(Blocks.LAVA)) lava++
                for (d in Direction.Plane.HORIZONTAL) {
                    val nx = x + d.stepX
                    val nz = z + d.stepZ
                    if (key(nx, nz) in comp) continue
                    val o = Caves.at(s, nx, nz) ?: continue
                    if (kotlin.math.abs(o.floor - spot.floor) > 1) continue
                    comp[key(nx, nz)] = ci
                    if (!open(nx, nz, o)) {
                        // (decorations stand by the walls: only the middle of the passage must be clear)
                        if (o.centre < 0.5 && !Dens.covers(s, nx, nz) && !Landmarks.near(s, nx, nz)) { blocked++; if (blocked <= 3) find("cave passage blocked").add(s, nx, o.floor, nz, o.zone) }
                        continue
                    }
                    queue += Triple(nx, nz, o)
                }
            }
        }
        val reached = comp.keys
        log("caves: walked over ${comp.size} columns, ${comp.values.toSet().size} separate parts, $lava lava pools, $blocked blocked columns")
        fun compOf(x: Int, z: Int) = (-3..3).firstNotNullOfOrNull { dx -> (-3..3).firstNotNullOfOrNull { dz -> comp[key(x + dx, z + dz)] } }
        for ((zone, ex, ez) in Caves.entrances(s)) {
            val h = halls.indexOfFirst { it.zone == zone }
            val c = compOf(ex.toInt(), ez.toInt())
            if (c == null || c != comp[key(halls[h].hallX.toInt(), halls[h].hallZ.toInt())]) find("cave entrance can't be reached from its hall").add(s, ex.toInt(), 0, ez.toInt(), zone)
        }
        for (t in network?.links ?: emptyList()) {
            val l = t.link!!
            val a = halls.firstOrNull { it.zone == l.a } ?: continue
            val b = halls.firstOrNull { it.zone == l.b } ?: continue
            val ca = comp[key(a.hallX.toInt(), a.hallZ.toInt())]
            val cb = comp[key(b.hallX.toInt(), b.hallZ.toInt())]
            if (ca == null || ca != cb) {
                // where along it the walk from the first hall stopped
                var stop = "-"
                var prev: Caves.Spot? = null
                for ((px, pz) in t.points) {
                    val x = kotlin.math.floor(px).toInt()
                    val z = kotlin.math.floor(pz).toInt()
                    val sp = Caves.at(s, x, z)
                    if (comp[key(x, z)] != ca || sp == null) {
                        stop = "at ($x, $z): ${sp?.let { "floor ${it.floor} ceil ${it.ceil} centre ${"%.2f".format(it.centre)} ${it.zone}" }} (before: floor ${prev?.floor}) blocks ${(sp?.floor ?: 60).let { f -> (f - 1..f + 2).joinToString(",") { yy -> net.minecraft.core.registries.BuiltInRegistries.BLOCK.getKey(level.getBlockState(BlockPos(x, yy, z)).block).path } }}"
                        break
                    }
                    prev = sp
                }
                find("joining tunnel doesn't get through").add(s, a.hallX.toInt(), 0, a.hallZ.toInt(), "${l.a}-${l.b} hall ${ca} vs ${cb}; stopped $stop")
            }
        }
        // lava running loose, or water inside the caves
        for (k in reached) {
            val x = (k shr 32).toInt(); val z = k.toInt()
            val spot = Caves.at(s, x, z) ?: continue
            for (y in spot.floor - 2..spot.ceil + 1) {
                val fs = level.getFluidState(BlockPos(x, y, z))
                if (fs.isEmpty) continue
                if (fs.`is`(net.minecraft.tags.FluidTags.LAVA) && !fs.isSource) { find("lava flowing").add(s, x, y, z); break }
                if (fs.`is`(net.minecraft.tags.FluidTags.WATER)) { find("water in the cave").add(s, x, y, z, spot.zone); break }
            }
        }
    }

    private fun logNear(level: ServerLevel, p: BlockPos, r: Int): Boolean {
        for (ox in -r..r) for (oy in -r..r) for (oz in -r..r) if (level.getBlockState(p.offset(ox, oy, oz)).`is`(BlockTags.LOGS)) return true
        return false
    }

    private fun leavesHaveTrunk(level: ServerLevel, start: BlockPos, seen: HashSet<Long>): Boolean {
        val queue = ArrayDeque<BlockPos>()
        val visited = HashSet<Long>()
        queue += start; visited += start.asLong()
        while (queue.isNotEmpty()) {
            val p = queue.removeFirst()
            seen += p.asLong()
            if (visited.size > 4000) return true
            for (d in Direction.entries) {
                val n = p.relative(d)
                if (!visited.add(n.asLong())) continue
                val st = level.getBlockState(n)
                if (st.`is`(BlockTags.LOGS)) return true
                if (st.`is`(BlockTags.LEAVES)) queue += n
            }
        }
        return false
    }

    private val seenFloating = HashSet<Long>()

    /** Is the piece of blocks joined to [start] small and touching nothing else (hanging in the air)? */
    private fun cornerJoined(st: net.minecraft.world.level.block.state.BlockState) = st.`is`(BlockTags.LOGS) ||
        st.`is`(Blocks.MUSHROOM_STEM) || st.`is`(Blocks.RED_MUSHROOM_BLOCK) || st.`is`(Blocks.BROWN_MUSHROOM_BLOCK)

    private fun floating(level: ServerLevel, start: BlockPos): Boolean {
        val queue = ArrayDeque<BlockPos>()
        val seen = HashSet<Long>()
        queue += start; seen += start.asLong()
        while (queue.isNotEmpty()) {
            val p = queue.removeFirst()
            if (seen.size > 400) return false
            for (d in Direction.entries) {
                val n = p.relative(d)
                if (n.asLong() in seen) continue
                val st = level.getBlockState(n)
                if (st.isAir) continue
                if (!st.fluidState.isEmpty) return false
                seen += n.asLong(); queue += n
            }
            // (a tree's logs may join only at a corner: a bent trunk, a branch; a red mushroom's cap hangs from its top
            // at the edges)
            if (cornerJoined(level.getBlockState(p))) for (ox in -1..1) for (oy in -1..1) for (oz in -1..1) {
                if (kotlin.math.abs(ox) + kotlin.math.abs(oy) + kotlin.math.abs(oz) < 2) continue
                val n = p.offset(ox, oy, oz)
                if (n.asLong() in seen || !cornerJoined(level.getBlockState(n))) continue
                seen += n.asLong(); queue += n
            }
        }
        seenFloating.addAll(seen)
        return true
    }
}
