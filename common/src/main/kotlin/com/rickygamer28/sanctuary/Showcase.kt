package com.rickygamer28.sanctuary

import com.rickygamer28.sanctuary.world.Landmarks
import net.minecraft.core.BlockPos
import net.minecraft.server.MinecraftServer
import net.minecraft.server.level.ServerLevel
import net.minecraft.world.level.block.Block
import net.minecraft.world.level.block.Blocks
import net.minecraft.world.level.block.state.BlockState
import net.minecraft.world.level.material.MapColor
import java.awt.BasicStroke
import java.awt.Color
import java.awt.Font
import java.awt.RenderingHints
import java.awt.image.BufferedImage
import java.io.File
import javax.imageio.ImageIO
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * Pictures of the sanctuary's structures, for development only: with `-Dsanctuary.selftest=SHOWCASE`, each landmark
 * is built on a plot of uneven ground far from any valley and drawn from two sides (isometric, each block in its
 * map colour), into `selftest-show-*.png`. Then the server stops.
 */
object Showcase {
    private var done = false
    private val report = StringBuilder()

    private fun log(line: String) {
        report.appendLine(line)
        CobblemonSanctuary.LOGGER.info("[selftest] {}", line)
    }

    fun tick(server: MinecraftServer, level: ServerLevel, mode: String) {
        if (done) return
        done = true
        val t0 = System.currentTimeMillis()
        try { if (mode == "RIVERS") rivers() else { landmarks(level); buildings(level) } } catch (e: Throwable) { log("EXCEPTION in showcase: $e"); CobblemonSanctuary.LOGGER.error("[selftest] showcase failed", e) }
        log("showcase took ${(System.currentTimeMillis() - t0) / 1000} s")
        File("selftest-report.txt").writeText(report.toString())
        CobblemonSanctuary.LOGGER.info("[selftest] done, report written")
        server.halt(false)
    }

    // ------------------------------------------------------------------ river plans

    /** Where the rivers go in valleys of each size, for a few seeds (and why one is missing). */
    private fun rivers() {
        var slot = 900
        val seeds = listOf(12345L, 424242L, 987654L, 1L, 2L, 3L, 4L, 5L, 6L, 7L, 8L, 9L)
        for (size in listOf(com.rickygamer28.sanctuary.data.SanctuarySize.HUGE, com.rickygamer28.sanctuary.data.SanctuarySize.LARGE, com.rickygamer28.sanctuary.data.SanctuarySize.MEDIUM))
            for (seed in seeds) {
                val s = SelfTest.planFor(size, seed, slot++)
                val around = s.habitats.entries.sortedBy { Math.floorMod((it.value.angle * 1000).toLong(), (2 * Math.PI * 1000).toLong()) }.joinToString(">") { it.key }
                log("$size seed $seed: around: $around")
                for (style in listOf(5, 6)) {
                    s.riverStyle = style
                    val rv = com.rickygamer28.sanctuary.world.Rivers.rivers(s)
                    val covered = HashSet<String>()
                    for ((i, r) in rv.withIndex()) {
                        val seq = ArrayList<String>()
                        for (z in r.zones) if (seq.lastOrNull() != z) seq += z
                        covered += seq
                        log("   style $style river $i: ${r.along.last().toInt()} long through ${seq.joinToString(">")} (widest ${"%.1f".format(r.half.maxOrNull() ?: 0.0)})")
                    }
                    for ((k, v) in com.rickygamer28.sanctuary.world.Rivers.why) log("   style $style $k: $v")
                    com.rickygamer28.sanctuary.world.Rivers.why.clear()
                    log("   style $style: ${rv.size} rivers, ${covered.size} habitats; none in: ${(s.habitats.keys - covered).sorted()}")
                    if (seed in seeds.take(4) && size != com.rickygamer28.sanctuary.data.SanctuarySize.MEDIUM) walls(s, rv, style)
                }
                if (size == com.rickygamer28.sanctuary.data.SanctuarySize.HUGE && seed in seeds.take(4)) planPicture(s, "selftest-show-rivers-$size-$seed.png")
            }
    }

    /**
     * The ground beside each river, out across its banks: the biggest step up from one block to the next (a wall,
     * if it's big), how many steps over 3, and how much of the shore is level with the water (to walk out of it).
     */
    private fun walls(s: com.rickygamer28.sanctuary.data.Sanctuary, rv: List<com.rickygamer28.sanctuary.world.Rivers.River>, style: Int) {
        val W = com.rickygamer28.sanctuary.world.BiomeDresser.WATER_Y
        fun th(x: Int, z: Int) = com.rickygamer28.sanctuary.world.BiomeDresser.targetHeight(s, x, z, com.rickygamer28.sanctuary.world.ZoneLayout.HABITATS)
        for ((i, r) in rv.withIndex()) {
            var maxStep = 0
            var where = ""
            var big = 0
            var flush = 0
            var shores = 0
            var j = 8
            while (j < r.xs.size - 8) {
                val dx = r.xs[j + 4] - r.xs[j - 4]
                val dz = r.zs[j + 4] - r.zs[j - 4]
                val len = kotlin.math.hypot(dx, dz).coerceAtLeast(1e-6)
                val nx = -dz / len
                val nz = dx / len
                for (side in listOf(-1, 1)) {
                    var last = Int.MIN_VALUE
                    var shoreSeen = false
                    for (k in 0..(r.half[j] + 18).toInt()) {
                        val x = kotlin.math.floor(r.xs[j] + nx * side * k).toInt()
                        val z = kotlin.math.floor(r.zs[j] + nz * side * k).toInt()
                        if (kotlin.math.hypot(x - s.center.x.toDouble(), z - s.center.z.toDouble()) > s.size.radius - 6) break
                        if (com.rickygamer28.sanctuary.world.BiomeDresser.routeDistance(s, x, z) < 4.0) { last = Int.MIN_VALUE; shoreSeen = true; continue }
                        val h = th(x, z)
                        if (!shoreSeen && h >= W) { shoreSeen = true; shores++; if (h == W) flush++ }
                        if (last != Int.MIN_VALUE && h - last > maxStep && last >= W - 1) { maxStep = h - last; where = "($x, $z) ${r.zones.getOrNull(j)} [$last->$h, k $k of half ${"%.1f".format(r.half[j])} bank ${com.rickygamer28.sanctuary.world.Rivers.at(s, x, z)?.let { "%.1f".format(it.bank) }} wide ${r.wide?.get(j)} cave ${com.rickygamer28.sanctuary.world.Caves.at(s, x, z)?.let { "${it.floor}..${it.ceil}${if (it.mouth) " mouth" else ""}" }} landmark ${com.rickygamer28.sanctuary.world.Landmarks.near(s, x, z)}]" }
                        if (last != Int.MIN_VALUE && last >= W - 1 && h - last > 3) big++
                        last = h
                    }
                }
                j += 8
            }
            log("   style $style river $i banks: biggest step $maxStep at $where, steps over 3: $big, shore level with the water ${if (shores == 0) "-" else "${flush * 100 / shores}%"}")
        }
    }

    private fun planPicture(s: com.rickygamer28.sanctuary.data.Sanctuary, file: String) {
        val r = s.size.radius
        val n = r // one pixel for every two blocks
        val img = BufferedImage(n, n, BufferedImage.TYPE_INT_RGB)
        for (i in 0 until n) for (j in 0 until n) {
            val x = s.center.x - r + i * 2
            val z = s.center.z - r + j * 2
            val hit = com.rickygamer28.sanctuary.world.ZoneLayout.locate(s, x, z)
            var c = if (hit == null) 0x202020 else (hit.zone.hashCode() and 0x7F7F7F) or 0x404040
            if (com.rickygamer28.sanctuary.world.Caves.at(s, x, z) != null) c = shade(c, 0.6)
            if (com.rickygamer28.sanctuary.world.BiomeDresser.routeDistance(s, x, z) < 2.0) c = 0xE0D0A0
            val h = com.rickygamer28.sanctuary.world.Rivers.at(s, x, z)
            if (h != null && h.water) c = 0x1E5BFF
            else if (hit != null && hit.zone == "water" && com.rickygamer28.sanctuary.world.BiomeDresser.targetHeight(s, x, z, com.rickygamer28.sanctuary.world.ZoneLayout.HABITATS) < com.rickygamer28.sanctuary.world.BiomeDresser.WATER_Y) c = 0x5080D0
            img.setRGB(i, j, c)
        }
        ImageIO.write(img, "png", File(file))
    }

    // ------------------------------------------------------------------ plots

    private const val PLOT_X = 40000
    private const val PLOT_Z = 40000
    private const val PLOT_R = 26

    /** Uneven ground: a slope with some swell, as a habitat's middle might be. */
    private fun plotHeight(dx: Int, dz: Int): Int =
        (64 + 2.2 * sin(dx / 7.0) + 1.6 * cos(dz / 6.0) + dx * 0.10 - dz * 0.06).roundToInt()

    private fun plot(level: ServerLevel, cx: Int, cz: Int, grass: Boolean = true) {
        val air = Blocks.AIR.defaultBlockState()
        for (dx in -PLOT_R..PLOT_R) for (dz in -PLOT_R..PLOT_R) {
            val h = plotHeight(dx, dz)
            val x = cx + dx
            val z = cz + dz
            for (y in 40..h) {
                val st = when {
                    y == h -> if (grass) Blocks.GRASS_BLOCK else Blocks.STONE
                    y > h - 4 -> Blocks.DIRT
                    else -> Blocks.STONE
                }.defaultBlockState()
                level.setBlock(BlockPos(x, y, z), st, Block.UPDATE_CLIENTS)
            }
            for (y in h + 1..h + 60) level.setBlock(BlockPos(x, y, z), air, Block.UPDATE_CLIENTS)
        }
    }

    private fun landmarks(level: ServerLevel) {
        val zones = Landmarks.showcaseZones()
        for ((i, zone) in zones.withIndex()) {
            val cx = PLOT_X + (i % 6) * 96
            val cz = PLOT_Z + (i / 6) * 96
            plot(level, cx, cz)
            val base = BlockPos(cx, level.getHeight(net.minecraft.world.level.levelgen.Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, cx, cz) - 1, cz)
            val r = runCatching { Landmarks.showcase(level, zone, base, 12345L) }
            r.exceptionOrNull()?.let { log("landmark $zone failed: $it"); CobblemonSanctuary.LOGGER.error("[selftest] landmark failed", it) }
            render(level, cx, cz, 16, base.y - 8, base.y + 34, "selftest-show-landmark-$zone.png", "landmark: $zone")
            log("landmark $zone drawn")
        }
    }

    private fun buildings(level: ServerLevel) {
        val s = SelfTest.planFor(com.rickygamer28.sanctuary.data.SanctuarySize.MEDIUM, 12345L, 950)
        s.heart = 1000
        for ((i, kind) in com.rickygamer28.sanctuary.world.TownBuildings.showcaseKinds().withIndex()) {
            val cx = PLOT_X + (i % 6) * 96
            val cz = PLOT_Z + 600 + (i / 6) * 96
            plot(level, cx, cz)
            val base = BlockPos(cx, level.getHeight(net.minecraft.world.level.levelgen.Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, cx, cz) - 1, cz)
            runCatching { com.rickygamer28.sanctuary.world.TownBuildings.showcase(level, s, kind, base) }.exceptionOrNull()?.let {
                log("building $kind failed: $it"); CobblemonSanctuary.LOGGER.error("[selftest] building failed", it)
            }
            render(level, cx, cz, 14, base.y - 8, base.y + 26, "selftest-show-building-$kind.png", "building: $kind")
            log("building $kind drawn")
        }
    }

    // ------------------------------------------------------------------ drawing

    private const val A = 7

    /** Draws the box around (cx, cz) from two opposite corners, side by side. */
    fun render(level: ServerLevel, cx: Int, cz: Int, r: Int, y0: Int, y1: Int, file: String, title: String) {
        val views = (0..1).map { view(level, cx, cz, r, y0, y1, it) }
        val w = views.sumOf { it.width } + 12
        val h = views.maxOf { it.height } + 22
        val out = BufferedImage(w, h, BufferedImage.TYPE_INT_RGB)
        val g = out.createGraphics()
        g.color = Color(0xE9EEF2); g.fillRect(0, 0, w, h)
        var x = 0
        for (v in views) { g.drawImage(v, x, 22, null); x += v.width + 12 }
        runCatching {
            g.color = Color(0x303840)
            g.font = Font(Font.SANS_SERIF, Font.BOLD, 14)
            g.drawString(title, 6, 16)
        }
        g.dispose()
        ImageIO.write(out, "png", File(file))
    }

    private fun view(level: ServerLevel, cx: Int, cz: Int, r: Int, y0: Int, y1: Int, v: Int): BufferedImage {
        val w = 2 * r + 1
        val hgt = y1 - y0 + 1
        val imgW = 2 * w * A + 2 * A
        val imgH = w * A + hgt * A + 2 * A
        val img = BufferedImage(imgW, imgH, BufferedImage.TYPE_INT_ARGB)
        val g = img.createGraphics()
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_OFF)
        g.stroke = BasicStroke(1f)
        val ox = w * A + A
        val oy = hgt * A + A
        fun pos(i: Int, j: Int, k: Int) = BlockPos(if (v == 0) cx - r + i else cx + r - i, y0 + j, if (v == 0) cz - r + k else cz + r - k)
        val cache = HashMap<Long, BlockState>()
        fun state(i: Int, j: Int, k: Int): BlockState {
            if (i !in 0 until w || k !in 0 until w || j !in 0 until hgt) return Blocks.AIR.defaultBlockState()
            val p = pos(i, j, k)
            return cache.getOrPut(p.asLong()) { level.getBlockState(p) }
        }
        var minX = imgW; var minY = imgH; var maxX = 0; var maxY = 0
        fun px(x: Double, y: Double, z: Double) = intArrayOf((ox + (x - z) * A).roundToInt(), (oy + (x + z) * A / 2.0 - y * A).roundToInt())
        fun face(pts: List<DoubleArray>, col: Int, f: Double, alpha: Int) {
            val xs = IntArray(4)
            val ys = IntArray(4)
            for ((n, p) in pts.withIndex()) { val q = px(p[0], p[1], p[2]); xs[n] = q[0]; ys[n] = q[1] }
            val c = shade(col, f)
            g.color = Color((c shr 16) and 255, (c shr 8) and 255, c and 255, alpha)
            g.fillPolygon(xs, ys, 4)
            g.color = Color(((c shr 16) and 255) * 4 / 5, ((c shr 8) and 255) * 4 / 5, (c and 255) * 4 / 5, alpha)
            g.drawPolygon(xs, ys, 4)
            for (n in 0 until 4) { minX = minOf(minX, xs[n]); maxX = maxOf(maxX, xs[n]); minY = minOf(minY, ys[n]); maxY = maxOf(maxY, ys[n]) }
        }
        fun box(i: Int, j: Int, k: Int, x0: Double, y0b: Double, z0: Double, x1: Double, y1b: Double, z1: Double, col: Int, alpha: Int, top: Boolean, east: Boolean, south: Boolean) {
            val X0 = i + x0; val X1 = i + x1; val Y0 = j + y0b; val Y1 = j + y1b; val Z0 = k + z0; val Z1 = k + z1
            if (east) face(listOf(doubleArrayOf(X1, Y0, Z0), doubleArrayOf(X1, Y1, Z0), doubleArrayOf(X1, Y1, Z1), doubleArrayOf(X1, Y0, Z1)), col, 0.76, alpha)
            if (south) face(listOf(doubleArrayOf(X0, Y0, Z1), doubleArrayOf(X1, Y0, Z1), doubleArrayOf(X1, Y1, Z1), doubleArrayOf(X0, Y1, Z1)), col, 0.6, alpha)
            if (top) face(listOf(doubleArrayOf(X0, Y1, Z0), doubleArrayOf(X1, Y1, Z0), doubleArrayOf(X1, Y1, Z1), doubleArrayOf(X0, Y1, Z1)), col, 1.0, alpha)
        }
        for (sum in 0..(2 * (w - 1) + hgt - 1)) for (j in 0 until hgt) for (i in 0 until w) {
            val k = sum - i - j
            if (k !in 0 until w) continue
            val st = state(i, j, k)
            if (st.isAir) continue
            val p = pos(i, j, k)
            val fluid = st.fluidState
            if (!fluid.isEmpty) {
                val above = state(i, j + 1, k)
                val col = if (st.`is`(Blocks.LAVA)) 0xE0661A else 0x3F76E4
                val h = if (above.fluidState.isEmpty) 0.875 else 1.0
                box(i, j, k, 0.0, 0.0, 0.0, 1.0, h, 1.0, col, 170, above.fluidState.isEmpty, !state(i + 1, j, k).let { it.isSolidRender(level, p) || !it.fluidState.isEmpty },
                    !state(i, j, k + 1).let { it.isSolidRender(level, p) || !it.fluidState.isEmpty })
                if (fluid.isSource || st.`is`(Blocks.WATER) || st.`is`(Blocks.LAVA)) continue
            }
            val full = st.isSolidRender(level, p)
            val e = state(i + 1, j, k).isSolidRender(level, p)
            val u = state(i, j + 1, k).isSolidRender(level, p)
            val so = state(i, j, k + 1).isSolidRender(level, p)
            if (full && e && u && so) continue
            val col = colour(level, st, p)
            val shape = st.getShape(level, p)
            if (shape.isEmpty) {
                // (a flower, a torch: a little post)
                box(i, j, k, 0.35, 0.0, 0.35, 0.65, 0.6, 0.65, col, 255, true, true, true)
                continue
            }
            for (bb in shape.toAabbs()) {
                val x0 = if (v == 0) bb.minX else 1 - bb.maxX
                val x1 = if (v == 0) bb.maxX else 1 - bb.minX
                val z0 = if (v == 0) bb.minZ else 1 - bb.maxZ
                val z1 = if (v == 0) bb.maxZ else 1 - bb.minZ
                val alpha = if (st.`is`(net.minecraft.tags.BlockTags.IMPERMEABLE) || st.`is`(Blocks.ICE)) 150 else 255
                box(i, j, k, x0, bb.minY, z0, x1, bb.maxY, z1, col, alpha, !(full && u && bb.maxY >= 1.0), !(full && e && x1 >= 1.0), !(full && so && z1 >= 1.0))
            }
        }
        g.dispose()
        if (maxX <= minX || maxY <= minY) return BufferedImage(40, 40, BufferedImage.TYPE_INT_ARGB)
        val m = 4
        val sx = maxOf(0, minX - m)
        val sy = maxOf(0, minY - m)
        return img.getSubimage(sx, sy, minOf(imgW, maxX + m) - sx, minOf(imgH, maxY + m) - sy)
    }

    private fun colour(level: ServerLevel, st: BlockState, p: BlockPos): Int {
        val mc = st.getMapColor(level, p)
        if (mc == MapColor.NONE) return 0xC9DCE6
        // (grass and leaves in the plains' greens, not the map's flat ones)
        if (st.`is`(Blocks.GRASS_BLOCK)) return 0x6FA544
        if (st.`is`(net.minecraft.tags.BlockTags.LEAVES)) return shade(mc.col, 0.9)
        return mc.col
    }

    private fun shade(c: Int, f: Double): Int {
        val r = (((c shr 16) and 255) * f).toInt().coerceIn(0, 255)
        val g = (((c shr 8) and 255) * f).toInt().coerceIn(0, 255)
        val b = ((c and 255) * f).toInt().coerceIn(0, 255)
        return (r shl 16) or (g shl 8) or b
    }
}
