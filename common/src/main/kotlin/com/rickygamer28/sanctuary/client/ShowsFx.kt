package com.rickygamer28.sanctuary.client

import com.mojang.blaze3d.vertex.BufferBuilder
import com.rickygamer28.sanctuary.CobblemonSanctuary
import net.minecraft.client.Camera
import net.minecraft.client.Minecraft
import net.minecraft.core.BlockPos
import net.minecraft.nbt.CompoundTag
import net.minecraft.resources.ResourceLocation
import net.minecraft.sounds.SoundEvents
import net.minecraft.sounds.SoundSource
import net.minecraft.util.RandomSource
import net.minecraft.world.level.block.Blocks
import net.minecraft.world.level.block.state.BlockState
import org.joml.Vector3f
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * The look of the habitats' other events (see life.MoreShows): the lake's rain and rainbow and its whirlpool, the
 * rockslide's boulders and the cave crystals' bloom, the dragons' flight and their hoard's glow, the wisps and the fog
 * round the haunted tower, the garden's petal storm and moonlit bloom, and the town's fireworks and lanterns.
 * Drawn with SkyFx's tools, in its passes.
 */
internal object ShowsFx {
    private val PETAL: ResourceLocation = ResourceLocation.fromNamespaceAndPath(CobblemonSanctuary.MOD_ID, "dynamic/fx_petal")
    private val GHOST: ResourceLocation = ResourceLocation.fromNamespaceAndPath(CobblemonSanctuary.MOD_ID, "dynamic/fx_ghost")

    fun makeTextures() {
        // a petal: a soft oval, pointed at one end
        SkyFx.makeTexture(PETAL) { u, v ->
            val w = 0.55 * (1 - ((v + 1) / 2).pow(2.2))
            if (abs(u) > w || abs(v) > 0.95) 0.0 else (1 - (abs(u) / w).pow(3)) * 0.95
        }
        // a ghostly shape: a round head over a body trailing off into wisps
        SkyFx.makeTexture(GHOST) { u, v ->
            val head = exp(-((u * u) / 0.16 + ((v + 0.35) * (v + 0.35)) / 0.16) * 1.4)
            val bodyW = 0.42 * (1 - ((v + 0.2) / 1.2).coerceIn(0.0, 1.0).pow(1.5))
            val tail = if (v > -0.35 && abs(u) < bodyW) (1 - abs(u) / bodyW) * (1 - ((v + 0.35) / 1.3).coerceIn(0.0, 1.0)) * (0.75 + 0.25 * sin(u * 14 + v * 6)) else 0.0
            val eyes = if (((u - 0.13) * (u - 0.13) + (v + 0.42) * (v + 0.42)) < 0.006 || ((u + 0.13) * (u + 0.13) + (v + 0.42) * (v + 0.42)) < 0.006) -0.8 else 0.0
            (max(head, tail) * 0.9 + eyes).coerceIn(0.0, 1.0)
        }
    }

    // ------------------------------------------------------------------ what's going on

    private class RainFx(val area: SkyFx.Area, val cx: Double, val cz: Double, val ext: Double, val cloud: Double, val water: Double, val start: Long, val rainEnd: Long, val end: Long)
    private class Drop(var x: Double, var y: Double, var z: Double, val vy: Double, val floor: Double) { var py = y; var age = 0 }
    private class Ripple(val x: Double, val y: Double, val z: Double, val life: Int) { var age = 0 }
    private class WhirlFx(val x: Double, val y: Double, val z: Double, val r: Double, val start: Long, val end: Long)
    private class SlideFx(val path: List<BlockPos>, val side: DoubleArray, val delay: IntArray, val size: DoubleArray, val start: Long, val lead: Long, val speed: Double)
    private class BloomFx(val at: List<BlockPos>, val bright: Long, val start: Long, val end: Long)
    private class FlightFx(val ids: IntArray, val x: Double, val y: Double, val z: Double, val start: Long, val end: Long)
    private class HoardFx(val x: Double, val y: Double, val z: Double, val start: Long, val end: Long)
    private class WispsFx(val x: Double, val y: Double, val z: Double, val start: Long, val end: Long, val seed: Long) {
        val wisps: List<DoubleArray> = java.util.Random(seed).let { r -> (0 until 64).map { doubleArrayOf(r.nextDouble() * 6.283, 3.5 + r.nextDouble() * 6, 0.004 + r.nextDouble() * 0.006, r.nextDouble(), 0.0016 + r.nextDouble() * 0.0016, r.nextDouble(), r.nextDouble() * 6.283) } }
    }
    private class FogFx(val area: SkyFx.Area, val x: Double, val z: Double, val ext: Double, val start: Long, val end: Long)
    private class Ghost(var x: Double, var y: Double, var z: Double, val vx: Double, val vz: Double, val life: Int, val size: Double) { var px = x; var py = y; var pz = z; var age = 0 }
    private class PetalsFx(val area: SkyFx.Area, val x: Double, val y: Double, val z: Double, val ext: Double, val start: Long, val end: Long, val seed: Long) {
        val petals: List<DoubleArray> = java.util.Random(seed).let { r -> (0 until 1600).map { doubleArrayOf(r.nextDouble() * 6.283, r.nextDouble(), 0.6 + r.nextDouble() * 0.8, r.nextDouble(), r.nextInt(3).toDouble(), r.nextDouble() * 6.283, 0.16 + r.nextDouble() * 0.16) } }
    }
    private class MoonFx(val at: List<BlockPos>, val picks: Set<Long>, val x: Double, val z: Double, val start: Long, val end: Long)
    private class FireworksFx(val x: Double, val y: Double, val z: Double, val start: Long, val end: Long, val seed: Long) { var next = 0L; val r = java.util.Random(seed) }
    private class Rocket(var x: Double, var y: Double, var z: Double, val vx: Double, val vy: Double, val vz: Double, val fuse: Int, val kind: Int, val c0: Int, val c1: Int) { var age = 0 }
    private class Pop(val x: Double, val y: Double, val z: Double, val at: Long, val c: Int)
    private class LanternFx(val x: Double, val y: Double, val z: Double, val r: Double, val start: Long, val end: Long, val seed: Long) {
        val lanterns: List<DoubleArray> = java.util.Random(seed).let { rr -> (0 until 150).map {
            val a = rr.nextDouble() * 6.283; val d = sqrt(rr.nextDouble()) * r
            doubleArrayOf(x + cos(a) * d, z + sin(a) * d, start + 20.0 + rr.nextDouble() * 20 * 75, 0.05 + rr.nextDouble() * 0.04, rr.nextDouble() * 6.283, rr.nextInt(3).toDouble(), Double.NaN)
        } }
    }

    private var rain: RainFx? = null
    private val drops = ArrayList<Drop>()
    private val ripples = ArrayList<Ripple>()
    private var whirl: WhirlFx? = null
    private var slide: SlideFx? = null
    private var bloom: BloomFx? = null
    private var flight: FlightFx? = null
    private var hoard: HoardFx? = null
    private var wisps: WispsFx? = null
    private var fog: FogFx? = null
    private val ghosts = ArrayList<Ghost>()
    private var petals: PetalsFx? = null
    private var moon: MoonFx? = null
    private var fireworks: FireworksFx? = null
    private val rockets = ArrayList<Rocket>()
    private val pops = ArrayList<Pop>()
    private var lanterns: LanternFx? = null
    /** Project Fusion's Helix Night: a great double helix over the town, and a little one round each fusion that came. */
    private class HelixFx(val x: Double, val y: Double, val z: Double, val start: Long, val end: Long, val ids: IntArray)
    private var helix: HelixFx? = null
    /** Shadowed Hearts: a purification (light spiralling up round the Pokémon, a ring opening on the ground, a flash). */
    private class PurifyFx(val id: Int, val x: Double, val y: Double, val z: Double, val h: Double, val start: Long)
    private val purifies = ArrayList<PurifyFx>()
    private const val PURIFY_T = 140.0
    /** Raid Dens' Raid Night: rings of the boss's colour turning round its crystal, columns of light rising from them. */
    private class RaidFx(val x: Double, val y: Double, val z: Double, val color: Int, val start: Long, val end: Long, val ids: IntArray)
    private var raid: RaidFx? = null
    /** A Legend Visit: a legend's aura drifting slowly across its habitat's sky (see life.MoreShows.legendVisit). */
    private class LegendFx(val area: SkyFx.Area, val x0: Double, val z0: Double, val x1: Double, val z1: Double, val y: Double, val ground: Double,
                           val color: Int, val start: Long, val end: Long, val ids: IntArray)
    private var legend: LegendFx? = null
    /**
     * Enhanced Celestials' moon over the valley ("blood", "blue", "harvest", "super", "super_blood"…), as the server
     * last said; kept while you travel (it's told again only when it changes), and drawn while it's up.
     */
    @Volatile var lunar: String? = null
    private fun lunarUp(): Boolean = lunar != null && (Minecraft.getInstance().level?.let { lv -> moonDir(lv, 0f)[1] > -0.1 } ?: false)

    /** Which way the moon is (the vanilla sky's: it turns with the time of day, rising in the east). */
    private fun moonDir(level: net.minecraft.client.multiplayer.ClientLevel, pt: Float): DoubleArray {
        val th = level.getTimeOfDay(pt) * 2 * PI
        return doubleArrayOf(sin(th), -cos(th), 0.0)
    }
    private var nextWhisper = 0L

    fun clear() {
        rain = null; drops.clear(); ripples.clear(); whirl = null; slide = null; bloom = null; flight = null; hoard = null
        wisps = null; fog = null; ghosts.clear(); petals = null; moon = null; fireworks = null; rockets.clear(); pops.clear(); lanterns = null
        helix = null; purifies.clear(); raid = null; legend = null
    }

    fun active() = rain != null || drops.isNotEmpty() || ripples.isNotEmpty() || whirl != null || slide != null || bloom != null || flight != null ||
        hoard != null || wisps != null || fog != null || ghosts.isNotEmpty() || petals != null || moon != null || fireworks != null || rockets.isNotEmpty() || lanterns != null || helix != null ||
        purifies.isNotEmpty() || raid != null || legend != null || lunarUp()

    fun hasRocks() = slide != null

    fun onFx(t: CompoundTag, now: Long) {
        when (t.getString("k")) {
            "rain" -> rain = RainFx(SkyFx.Area(t), t.getDouble("x"), t.getDouble("z"), t.getDouble("ext"), t.getDouble("cloud"), t.getDouble("water"), t.getLong("start"), t.getLong("rainEnd"), t.getLong("end"))
            "whirl" -> whirl = WhirlFx(t.getDouble("x"), t.getDouble("y"), t.getDouble("z"), t.getDouble("r"), t.getLong("start"), t.getLong("end"))
            "slide" -> slide = SlideFx(t.getLongArray("path").map { BlockPos.of(it) }, t.getLongArray("rocks").map { java.lang.Double.longBitsToDouble(it) }.toDoubleArray(),
                t.getIntArray("delay"), t.getIntArray("size").map { it / 100.0 }.toDoubleArray(), t.getLong("start"), t.getLong("lead"), t.getDouble("speed"))
            "bloom" -> bloom = BloomFx(t.getLongArray("at").map { BlockPos.of(it) }, t.getLong("bright"), t.getLong("start"), t.getLong("end"))
            "flight" -> flight = FlightFx(t.getIntArray("ids"), t.getDouble("x"), t.getDouble("y"), t.getDouble("z"), t.getLong("start"), t.getLong("end"))
            "hoard" -> hoard = HoardFx(t.getDouble("x"), t.getDouble("y"), t.getDouble("z"), t.getLong("start"), t.getLong("end"))
            "wisps" -> wisps = WispsFx(t.getDouble("x"), t.getDouble("y"), t.getDouble("z"), t.getLong("start"), t.getLong("end"), t.getLong("seed"))
            "fog" -> fog = FogFx(SkyFx.Area(t), t.getDouble("x"), t.getDouble("z"), t.getDouble("ext"), t.getLong("start"), t.getLong("end"))
            "petals" -> petals = PetalsFx(SkyFx.Area(t), t.getDouble("x"), t.getDouble("y"), t.getDouble("z"), t.getDouble("ext"), t.getLong("start"), t.getLong("end"), t.getLong("seed"))
            "moonbloom" -> moon = MoonFx(t.getLongArray("at").map { BlockPos.of(it) }, t.getLongArray("picks").toSet(), t.getDouble("x"), t.getDouble("z"), t.getLong("start"), t.getLong("end"))
            "fireworks" -> fireworks = FireworksFx(t.getDouble("x"), t.getDouble("y"), t.getDouble("z"), t.getLong("start"), t.getLong("end"), t.getLong("seed")).also { it.next = max(now, it.start) }
            "lanterns" -> lanterns = LanternFx(t.getDouble("x"), t.getDouble("y"), t.getDouble("z"), t.getDouble("r"), t.getLong("start"), t.getLong("end"), t.getLong("seed"))
            "helix" -> helix = HelixFx(t.getDouble("x"), t.getDouble("y"), t.getDouble("z"), t.getLong("start"), t.getLong("end"), t.getIntArray("ids"))
            "purify" -> { if (purifies.size < 8) purifies += PurifyFx(t.getInt("id"), t.getDouble("x"), t.getDouble("y"), t.getDouble("z"), t.getDouble("h"), t.getLong("start")) }
            "raidnight" -> raid = RaidFx(t.getDouble("x"), t.getDouble("y"), t.getDouble("z"), t.getInt("c"), t.getLong("start"), t.getLong("end"), t.getIntArray("ids"))
            "raidnight_end" -> raid?.let { raid = RaidFx(it.x, it.y, it.z, it.color, it.start, min(it.end, now), it.ids) }
            "legend" -> legend = LegendFx(SkyFx.Area(t), t.getDouble("x0"), t.getDouble("z0"), t.getDouble("x1"), t.getDouble("z1"), t.getDouble("y"), t.getDouble("ground"),
                t.getInt("c"), t.getLong("start"), t.getLong("end"), t.getIntArray("ids"))
        }
    }

    /** How thick the fog is where you stand (0 to 1). */
    fun fogHaze(): Double {
        val f = fog ?: return 0.0
        val p = Minecraft.getInstance().player ?: return 0.0
        val now = Minecraft.getInstance().level?.gameTime ?: return 0.0
        if (now !in f.start..f.end || !f.area.contains(p.x, p.z)) return 0.0
        return 0.75
    }

    private fun RandomSource.s(): Double = nextDouble() * 2 - 1

    private fun fade(now: Double, start: Long, end: Long, inT: Double, outT: Double) =
        (((now - start) / inT).coerceIn(0.0, 1.0) * ((end - now) / outT).coerceIn(0.0, 1.0)).let { it * it * (3 - 2 * it) }

    private fun col(c: Int, k: Int) = ((c shr k) and 255) / 255f

    // ------------------------------------------------------------------ every tick

    fun tick(now: Long, r: RandomSource) {
        val mc = Minecraft.getInstance()
        val p = mc.player ?: return
        val rn = rain
        if (rn != null) { if (now > rn.end + 40) rain = null else rainTick(rn, now, r, p.x, p.y, p.z) }
        val di = drops.iterator()
        while (di.hasNext()) {
            val d = di.next()
            d.py = d.y; d.y += d.vy; d.age++
            if (d.y <= d.floor) {
                if (r.nextInt(3) == 0 && ripples.size < 400) ripples += Ripple(d.x, d.floor + 0.05, d.z, 14)
                di.remove()
            } else if (d.age > 120) di.remove()
        }
        val ri = ripples.iterator()
        while (ri.hasNext()) { val rp = ri.next(); rp.age++; if (rp.age >= rp.life) ri.remove() }
        val wh = whirl
        if (wh != null) { if (now > wh.end + 60) whirl = null else whirlTick(wh, now, r) }
        val sl = slide
        if (sl != null) { if (now > sl.start + sl.lead + (sl.delay.maxOrNull() ?: 0) + sl.path.size / sl.speed + 60) slide = null else slideTick(sl, now, r) }
        val bl = bloom
        if (bl != null) { if (now > bl.end + 40) bloom = null else bloomTick(bl, now, r, p.x, p.z) }
        val fl = flight
        if (fl != null) { if (now > fl.end + 80) flight = null else flightTick(fl, now, r) }
        val ho = hoard
        if (ho != null) {
            if (now > ho.end) hoard = null
            else if (r.nextInt(2) == 0) SkyFx.puff(ho.x + r.s() * 1.5, ho.y + r.nextDouble(), ho.z + r.s() * 1.5, r.s() * 0.02, 0.05 + r.nextDouble() * 0.05, r.s() * 0.02, 30 + r.nextInt(30), 0.25, 0.1, 0xFFE070, 0xFF9020, 1f, true)
        }
        val wi = wisps
        if (wi != null) { if (now > wi.end + 200) wisps = null else wispsTick(wi, now, r) }
        val fo = fog
        if (fo != null) { if (now > fo.end + 200) fog = null else fogTick(fo, now, r, p.x, p.y, p.z) }
        val gi = ghosts.iterator()
        while (gi.hasNext()) {
            val g = gi.next()
            g.px = g.x; g.py = g.y; g.pz = g.z
            g.x += g.vx; g.z += g.vz; g.y += sin(g.age * 0.08) * 0.01
            g.age++
            if (g.age >= g.life) gi.remove()
        }
        val pe = petals
        if (pe != null) { if (now > pe.end + 200) petals = null else if (r.nextInt(2) == 0) petalsSparkle(pe, now, r) }
        val mo = moon
        if (mo != null) { if (now > mo.end + 200) moon = null else moonTick(mo, now, r, p.x, p.z) }
        val fw = fireworks
        if (fw != null) { if (now > fw.end + 160 && rockets.isEmpty()) fireworks = null else fireworksTick(fw, now, r) }
        rocketsTick(now, r)
        val la = lanterns
        if (la != null) { if (now > la.end + 20L * 60) lanterns = null else lanternsTick(la, now, r) }
        val hx = helix
        if (hx != null) { if (now > hx.end + 100) helix = null else helixTick(hx, now, r) }
        purifies.removeIf { now > it.start + PURIFY_T + 20 }
        for (pu in purifies) purifyTick(pu, now, r)
        val rd = raid
        if (rd != null) { if (now > rd.end + 100) raid = null else raidTick(rd, now, r) }
        val lg = legend
        if (lg != null) { if (now > lg.end + 60) legend = null else legendTick(lg, now, r) }
    }

    /** Where the legend's aura is at [time]: x, y, z, and how far along its way (0 to 1). */
    private fun legendAt(l: LegendFx, time: Double): DoubleArray {
        val f = ((time - l.start) / (l.end - l.start)).coerceIn(0.0, 1.0)
        // (it slows over the middle of the habitat, as if looking down at it)
        val e = f + 0.08 * sin(f * 2 * PI)
        val x = l.x0 + (l.x1 - l.x0) * e; val z = l.z0 + (l.z1 - l.z0) * e
        return doubleArrayOf(x, l.y + 5 * sin(f * PI) + 1.2 * sin(time * 0.05), z, f)
    }

    // a Legend Visit: sparkles falling under the aura onto its habitat, and motes rising where it passes
    private fun legendTick(l: LegendFx, now: Long, r: RandomSource) {
        val k = fade(now.toDouble(), l.start, l.end, 120.0, 160.0)
        if (k < 0.05) return
        val p = legendAt(l, now.toDouble())
        val c = l.color
        repeat(3) {
            if (r.nextDouble() > k) return@repeat
            val a = r.nextDouble() * 6.283; val d = sqrt(r.nextDouble()) * 16
            SkyFx.puff(p[0] + cos(a) * d, p[1] - 2 - r.nextDouble() * 6, p[2] + sin(a) * d, r.s() * 0.02, -0.12 - r.nextDouble() * 0.1, r.s() * 0.02,
                120 + r.nextInt(80), 0.16, 0.05, c, 0xFFFFFF, 1f, true, drop = true, bound = l.area)
        }
        if (r.nextInt(2) == 0) {
            val a = r.nextDouble() * 6.283; val d = 3 + r.nextDouble() * 10
            SkyFx.puff(p[0] + cos(a) * d, l.ground + 0.4, p[2] + sin(a) * d, 0.0, 0.05 + r.nextDouble() * 0.06, 0.0, 50 + r.nextInt(40), 0.22, 0.05, c, 0xFFFFFF, k.toFloat(), true, bound = l.area)
        }
        // round the legend itself (if it's out): a glow rising off it
        val level = Minecraft.getInstance().level ?: return
        for (id in l.ids) {
            val e = level.getEntity(id) ?: continue
            if (r.nextInt(3) == 0) SkyFx.puff(e.x + r.s() * e.bbWidth * 0.6, e.y + r.nextDouble() * e.bbHeight, e.z + r.s() * e.bbWidth * 0.6, 0.0, 0.04, 0.0, 40, 0.2, 0.04, c, 0xFFFFFF, 1f, true)
        }
    }

    /** Where a purified Pokémon is now (it may walk about while its light plays). */
    private fun purifyAt(p: PurifyFx, pt: Float): DoubleArray {
        val e = Minecraft.getInstance().level?.getEntity(p.id) ?: return doubleArrayOf(p.x, p.y, p.z)
        return doubleArrayOf(e.xOld + (e.x - e.xOld) * pt, e.yOld + (e.y - e.yOld) * pt, e.zOld + (e.z - e.zOld) * pt)
    }

    // A purification: motes of light rising off it, white and soft pink
    private fun purifyTick(p: PurifyFx, now: Long, r: RandomSource) {
        val f = (now - p.start) / PURIFY_T
        if (f !in 0.0..1.0) return
        val at = purifyAt(p, 1f)
        repeat(if (f in 0.3..0.6) 3 else 1) {
            val a = r.nextDouble() * 6.283
            val w = 0.4 + r.nextDouble() * 0.8
            SkyFx.puff(at[0] + cos(a) * w, at[1] + r.nextDouble() * p.h, at[2] + sin(a) * w, cos(a) * 0.015, 0.05 + r.nextDouble() * 0.05, sin(a) * 0.015,
                30 + r.nextInt(25), 0.16, 0.04, if (r.nextInt(3) == 0) 0xFFB0E0 else 0xFFFFF0, 0xFFD890, 1f, true)
        }
    }

    // Raid Night: sparks of the boss's colour drifting up from the rings, and over the residents who came
    private fun raidTick(d: RaidFx, now: Long, r: RandomSource) {
        val k = fade(now.toDouble(), d.start, d.end, 100.0, 100.0)
        if (k < 0.05) return
        if (r.nextInt(2) == 0) {
            val a = r.nextDouble() * 6.283
            val rr = if (r.nextBoolean()) 7.0 else 4.0
            SkyFx.puff(d.x + cos(a) * rr, d.y + 0.3, d.z + sin(a) * rr, 0.0, 0.06 + r.nextDouble() * 0.05, 0.0, 40 + r.nextInt(30), 0.2, 0.05, d.color, 0xFFFFFF, 1f, true)
        }
        val level = Minecraft.getInstance().level ?: return
        for (id in d.ids) {
            if (r.nextInt(8) != 0) continue
            val e = level.getEntity(id) ?: continue
            SkyFx.puff(e.x + r.s() * 0.4, e.y + e.bbHeight + 0.2, e.z + r.s() * 0.4, 0.0, 0.03, 0.0, 30, 0.14, 0.03, d.color, 0xFFFFFF, 1f, true)
        }
    }

    // Helix Night: motes of light drifting up the great helix, and sparks round the fusions
    private val HELIX_TOP = 46.0
    private fun helixTick(h: HelixFx, now: Long, r: RandomSource) {
        val k = fade(now.toDouble(), h.start, h.end, 100.0, 100.0)
        if (k < 0.05) return
        if (r.nextInt(2) == 0) {
            val a = r.nextDouble() * 6.283
            val up = r.nextDouble() * HELIX_TOP * helixBuilt(h, now.toDouble())
            SkyFx.puff(h.x + cos(a) * 4.0, h.y + up, h.z + sin(a) * 4.0, cos(a) * 0.02, 0.04 + r.nextDouble() * 0.04, sin(a) * 0.02, 40 + r.nextInt(30), 0.18, 0.05,
                if (r.nextBoolean()) 0x60FFE0 else 0xFF70E8, 0xA060FF, 1f, true)
        }
        val level = Minecraft.getInstance().level ?: return
        for (id in h.ids) {
            val e = level.getEntity(id) ?: continue
            if (r.nextInt(6) != 0) continue
            val a = r.nextDouble() * 6.283
            val w = e.bbWidth * 0.6 + 0.4
            SkyFx.puff(e.x + cos(a) * w, e.y + r.nextDouble() * e.bbHeight, e.z + sin(a) * w, 0.0, 0.03, 0.0, 30, 0.12, 0.03, 0x80FFF0, 0xFF80F0, 1f, true)
        }
    }

    /** How much of the great helix has risen (it climbs up over the first ten seconds). */
    private fun helixBuilt(h: HelixFx, t: Double) = ((t - h.start) / 200.0).coerceIn(0.0, 1.0)

    // the rain: a dark cloud over the lake, rain streaking down from it, rings spreading on the water
    private fun rainTick(f: RainFx, now: Long, r: RandomSource, px: Double, py: Double, pz: Double) {
        if (now < f.start || now > f.rainEnd) return
        val k = fade(now.toDouble(), f.start, f.rainEnd, 200.0, 200.0)
        // the cloud
        repeat(if (now - f.start < 100) 5 else 2) {
            val a = r.nextDouble() * 6.283; val d = sqrt(r.nextDouble()) * f.ext
            val x = f.cx + cos(a) * d; val z = f.cz + sin(a) * d
            if (f.area.contains(x, z)) SkyFx.puff(x, f.cloud + r.s() * 3, z, r.s() * 0.02, 0.0, r.s() * 0.02, 240 + r.nextInt(120), 12.0, 20.0, 0x50555E, 0x62666F, (0.72 * k).toFloat(), false, drag = 1.0)
        }
        // the rain: thick round you if you're in it, and over all the lake so it's seen from the shore
        val inside = f.area.contains(px, pz) && py < f.cloud
        if (drops.size < 2600) {
            if (inside) repeat((70 * k).toInt()) {
                val x = px + r.s() * 22; val z = pz + r.s() * 22
                if (!f.area.contains(x, z)) return@repeat
                val floor = SkyFx.groundY(x, z)
                drops += Drop(x, min(f.cloud, py + 14 + r.nextDouble() * 10), z, -1.3 - r.nextDouble() * 0.3, floor)
            }
            repeat((26 * k).toInt()) {
                val a = r.nextDouble() * 6.283; val d = sqrt(r.nextDouble()) * f.ext
                val x = f.cx + cos(a) * d; val z = f.cz + sin(a) * d
                if (!f.area.contains(x, z)) return@repeat
                drops += Drop(x, f.cloud - r.nextDouble() * 4, z, -1.5 - r.nextDouble() * 0.3, SkyFx.groundY(x, z))
            }
        }
    }

    // the whirlpool: spray thrown off it and mist hanging over it (the swirling arms are drawn each frame)
    private fun whirlTick(w: WhirlFx, now: Long, r: RandomSource) {
        if (now !in w.start..w.end) return
        val k = fade(now.toDouble(), w.start, w.end, 100.0, 100.0)
        repeat((10 * k).toInt()) {
            val a = r.nextDouble() * 6.283; val d = 1 + r.nextDouble() * w.r * 0.8
            SkyFx.puff(w.x + cos(a) * d, w.y, w.z + sin(a) * d, -sin(a) * 0.25, 0.12 + r.nextDouble() * 0.2, cos(a) * 0.25, 16 + r.nextInt(12), 0.22, 0.12, 0xFFFFFF, 0xB8DCFF, 0.8f, false, gravity = 0.04, drop = true)
        }
        if (r.nextInt(2) == 0) SkyFx.puff(w.x + r.s() * w.r * 0.6, w.y + 0.4, w.z + r.s() * w.r * 0.6, 0.0, 0.03, 0.0, 80 + r.nextInt(40), 2.0, 5.0, 0xF4F8FC, 0xD8E2EA, (0.3 * k).toFloat(), false)
    }

    private fun slidePos(s: SlideFx, dist: Double, side: Double): DoubleArray {
        val i = dist.toInt().coerceIn(0, s.path.size - 2)
        val f = (dist - i).coerceIn(0.0, 1.0)
        val a = s.path[i]; val b = s.path[i + 1]
        val dx = (b.x - a.x).toDouble(); val dz = (b.z - a.z).toDouble()
        val l = sqrt(dx * dx + dz * dz).coerceAtLeast(0.01)
        return doubleArrayOf(a.x + 0.5 + dx * f - dz / l * side, a.y + 1.0 + (b.y - a.y) * f, a.z + 0.5 + dz * f + dx / l * side)
    }

    // the rockslide: dust pouring off the top first, then the boulders bounding down in a cloud of it
    private fun slideTick(s: SlideFx, now: Long, r: RandomSource) {
        val age = now - s.start
        val top = s.path[0]
        if (age < s.lead + 60) repeat(4) {
            SkyFx.puff(top.x + 0.5 + r.s() * 3, top.y + 1.0 + r.nextDouble() * 2, top.z + 0.5 + r.s() * 3, r.s() * 0.05, -0.02, r.s() * 0.05, 60 + r.nextInt(40), 1.5, 5.0, 0x8A7E70, 0xA39888, 0.5f, false)
            SkyFx.puff(top.x + 0.5 + r.s() * 2, top.y + 1.5, top.z + 0.5 + r.s() * 2, r.s() * 0.1, 0.1, r.s() * 0.1, 30, 0.12, 0.1, 0x7A7064, 0x6A6056, 0.9f, false, gravity = 0.05, drop = true)
        }
        for (i in s.side.indices) {
            val dist = (age - s.lead - s.delay[i]) * s.speed
            if (dist < 0 || dist > s.path.size - 1) continue
            val q = slidePos(s, dist, s.side[i])
            repeat(2) { SkyFx.puff(q[0] + r.s() * s.size[i], q[1] + 0.2, q[2] + r.s() * s.size[i], r.s() * 0.04, 0.04, r.s() * 0.04, 70 + r.nextInt(40), 1.2 * s.size[i], 4.5 * s.size[i], 0x8E8274, 0xAA9E8E, 0.5f, false) }
            if (r.nextInt(3) == 0) SkyFx.puff(q[0], q[1], q[2], r.s() * 0.2, 0.2 + r.nextDouble() * 0.2, r.s() * 0.2, 20, 0.12, 0.1, 0x6E665C, 0x5A524A, 0.9f, false, gravity = 0.06, drop = true)
        }
    }

    /** The boulders, rolling (drawn as blocks, through [rock]). */
    fun rocks(time: Double, rock: (Double, Double, Double, Float, Double, BlockState) -> Unit) {
        val s = slide ?: return
        val states = listOf(Blocks.COBBLESTONE, Blocks.ANDESITE, Blocks.STONE, Blocks.TUFF, Blocks.MOSSY_COBBLESTONE)
        for (i in s.side.indices) {
            val dist = (time - s.start - s.lead - s.delay[i]) * s.speed
            if (dist < 0 || dist > s.path.size - 1) continue
            val q = slidePos(s, dist, s.side[i])
            // bouncing a little as it goes
            val bounce = abs(sin(dist * 1.3 + i)) * 0.5 * s.size[i]
            rock(q[0], q[1] + s.size[i] * 0.5 + bounce, q[2], s.size[i].toFloat() * 1.3f, dist * 9 + i * 40, states[i % states.size].defaultBlockState())
        }
    }

    // the crystals' bloom: motes of light drifting up from those near you
    private fun bloomTick(b: BloomFx, now: Long, r: RandomSource, px: Double, pz: Double) {
        if (now !in b.start..b.end) return
        val near = b.at.filter { abs(it.x - px) < 40 && abs(it.z - pz) < 40 }
        repeat(min(6, near.size)) {
            val c = near[r.nextInt(near.size)]
            SkyFx.puff(c.x + 0.5 + r.s() * 1.5, c.y + 0.5, c.z + 0.5 + r.s() * 1.5, r.s() * 0.01, 0.03 + r.nextDouble() * 0.03, r.s() * 0.01, 50 + r.nextInt(40), 0.2, 0.08,
                listOf(0xD890FF, 0x80E8FF, 0xFFB0E0)[r.nextInt(3)], 0x7050FF, 1f, true)
        }
    }

    // the dragons' flight: trails of dragon-fire behind each one, and now and then a breath of it across the sky
    private fun flightTick(f: FlightFx, now: Long, r: RandomSource) {
        if (now > f.end + 60) return
        val level = Minecraft.getInstance().level ?: return
        val heads = ArrayList<DoubleArray>()
        for (id in f.ids) {
            val e = level.getEntity(id) ?: continue
            heads += doubleArrayOf(e.x, e.y + e.bbHeight * 0.5, e.z, e.yRot.toDouble())
        }
        // (no dragon can fly: three dragon spirits circle the spire instead)
        if (heads.isEmpty()) for (i in 0 until 3) {
            val t = (now - f.start).toDouble()
            val a = i * 2.094 + t * 0.04
            heads += doubleArrayOf(f.x + cos(a) * 24, f.y + 5 * sin(t * 0.05 + i), f.z + sin(a) * 24, Math.toDegrees(a) + 180)
        }
        if (now > f.end) return
        for (h in heads) {
            repeat(3) { SkyFx.puff(h[0] + r.s() * 0.6, h[1] + r.s() * 0.6, h[2] + r.s() * 0.6, r.s() * 0.03, r.s() * 0.03, r.s() * 0.03, 26 + r.nextInt(14), 1.4, 0.3, 0xC890FF, 0x5030E0, 0.8f, true) }
            if (r.nextInt(70) == 0) {
                // a breath of dragon-fire, out ahead
                val yaw = Math.toRadians(h[3] + 90)
                val dx = cos(yaw); val dz = sin(yaw)
                repeat(40) {
                    val sp = 0.9 + r.nextDouble() * 0.8
                    SkyFx.puff(h[0] + dx, h[1], h[2] + dz, dx * sp + r.s() * 0.12, r.s() * 0.08, dz * sp + r.s() * 0.12, 18 + r.nextInt(14), 0.8, 2.6, 0xF0C0FF, 0x6040FF, 0.85f, true, drag = 0.95)
                }
                Minecraft.getInstance().level?.playLocalSound(h[0], h[1], h[2], SoundEvents.FIRECHARGE_USE, SoundSource.AMBIENT, 2f, 0.5f, true)
            }
        }
    }

    // the wisps: little embers falling off them
    private fun wispsTick(w: WispsFx, now: Long, r: RandomSource) {
        if (now > w.end) return
        val t = now.toDouble()
        repeat(3) {
            val p = wispAt(w, w.wisps[r.nextInt(w.wisps.size)], t) ?: return@repeat
            SkyFx.puff(p[0], p[1], p[2], r.s() * 0.01, -0.01, r.s() * 0.01, 14 + r.nextInt(10), 0.3, 0.08, 0x90C8FF, 0x6040FF, 0.9f, true)
        }
    }

    /** Where a wisp is: going round the tower and up it, fading out at the top as another fades in below. */
    private fun wispAt(w: WispsFx, d: DoubleArray, t: Double): DoubleArray? {
        val climb = (d[3] + t * d[4]) % 1.0
        val a = d[0] + t * d[2] * (if (d[5] < 0.3) -1 else 1)
        val rad = d[1] * (1 - climb * 0.45)
        return doubleArrayOf(w.x + cos(a) * rad, w.y + 1 + climb * 20 + sin(t * 0.07 + d[6]) * 0.5, w.z + sin(a) * rad, climb)
    }

    // the fog: low drifting mist round you and over the whole habitat, ghostly shapes wandering in it, whispers
    private fun fogTick(f: FogFx, now: Long, r: RandomSource, px: Double, py: Double, pz: Double) {
        if (now !in f.start..f.end) return
        val k = fade(now.toDouble(), f.start, f.end, 200.0, 200.0)
        repeat(3) {
            val a = r.nextDouble() * 6.283; val d = sqrt(r.nextDouble()) * f.ext
            val x = f.x + cos(a) * d; val z = f.z + sin(a) * d
            if (f.area.contains(x, z)) SkyFx.puff(x, SkyFx.groundY(x, z) + r.nextDouble() * 4, z, r.s() * 0.03, 0.0, r.s() * 0.03, 160 + r.nextInt(80), 5.0, 10.0, 0x68647A, 0x55526A, (0.4 * k).toFloat(), false, drag = 1.0, bound = f.area)
        }
        if (!f.area.contains(px, pz)) return
        repeat(6) {
            val x = px + r.s() * 26; val z = pz + r.s() * 26
            SkyFx.puff(x, SkyFx.groundY(x, z) + r.nextDouble() * 3, z, r.s() * 0.03, 0.0, r.s() * 0.03, 100 + r.nextInt(60), 2.5, 6.0, 0x7A768C, 0x5E5A70, (0.32 * k).toFloat(), false, drag = 1.0, bound = f.area)
        }
        if (ghosts.size < 10 && r.nextInt(50) == 0) {
            val a = r.nextDouble() * 6.283; val d = 9 + r.nextDouble() * 16
            val x = px + cos(a) * d; val z = pz + sin(a) * d
            if (f.area.contains(x, z)) ghosts += Ghost(x, SkyFx.groundY(x, z) + 1.2 + r.nextDouble() * 2, z, r.s() * 0.03, r.s() * 0.03, 120 + r.nextInt(80), 0.9 + r.nextDouble() * 0.6)
        }
        if (now >= nextWhisper) {
            nextWhisper = now + 90 + r.nextInt(120)
            val a = r.nextDouble() * 6.283
            Minecraft.getInstance().level?.playLocalSound(px + cos(a) * 8, py + 1, pz + sin(a) * 8,
                if (r.nextBoolean()) SoundEvents.VEX_AMBIENT else SoundEvents.PHANTOM_AMBIENT, SoundSource.AMBIENT, 0.35f, 0.45f + r.nextFloat() * 0.2f, false)
        }
    }

    private fun petalsSparkle(f: PetalsFx, now: Long, r: RandomSource) {
        if (now !in f.start..f.end) return
        val d = f.petals[r.nextInt(f.petals.size)]
        val p = petalAt(f, d, now.toDouble()) ?: return
        SkyFx.puff(p[0], p[1], p[2], 0.0, 0.01, 0.0, 16, 0.3, 0.1, 0xFFF4FF, 0xFFB0E0, 1f, true)
    }

    /** Where a petal is: lifted in a widening spiral over the garden's middle, then let go to drift down. */
    private fun petalAt(f: PetalsFx, d: DoubleArray, t: Double): DoubleArray? {
        val sec = (t - f.start) / 20.0
        if (sec < 0) return null
        val cycle = (d[1] + sec * 0.045 * d[2]) % 1.0
        // (each petal starts on the ground somewhere in the garden's middle, rises round and round, widening, then drifts out)
        val h = cycle * 26
        val rad = 2.5 + cycle * f.ext * 0.38 + d[3] * 3
        val a = d[0] + sec * (1.6 - cycle) * 0.9
        return doubleArrayOf(f.x + cos(a) * rad, f.y + 0.5 + h + sin(sec * 2 + d[5]) * 0.4, f.z + sin(a) * rad, cycle)
    }

    // the moonlit bloom: motes rising from the open flowers near you
    private fun moonTick(m: MoonFx, now: Long, r: RandomSource, px: Double, pz: Double) {
        if (now !in m.start..m.end) return
        repeat(4) {
            val c = m.at[r.nextInt(m.at.size)]
            if (abs(c.x - px) > 50 || abs(c.z - pz) > 50 || !opened(m, c, now.toDouble())) return@repeat
            SkyFx.puff(c.x + 0.5 + r.s() * 0.3, c.y + 0.6, c.z + 0.5 + r.s() * 0.3, r.s() * 0.01, 0.03 + r.nextDouble() * 0.02, r.s() * 0.01, 50 + r.nextInt(40), 0.16, 0.06, 0xE8F0FF, 0xA0B8FF, 1f, true)
        }
    }

    private fun opened(m: MoonFx, c: BlockPos, t: Double): Boolean {
        val d = sqrt((c.x - m.x) * (c.x - m.x) + (c.z - m.z) * (c.z - m.z))
        return t >= m.start + d * 6
    }

    // fireworks: rockets going up from round the plaza, more and more of them towards the end
    private fun fireworksTick(f: FireworksFx, now: Long, r: RandomSource) {
        if (now < f.start || now > f.end) return
        if (now >= f.next) {
            val finale = now > f.end - 20L * 10
            f.next = now + if (finale) 3 + f.r.nextInt(6) else 14 + f.r.nextInt(26)
            val n = if (finale && f.r.nextBoolean()) 2 else 1
            repeat(n) {
                val palette = listOf(0xFF4040 to 0xFFB040, 0x40A0FF to 0xC0E8FF, 0x60FF70 to 0xF0FF80, 0xFF60D0 to 0xFFD0F0, 0xFFD040 to 0xFFF4C0, 0xB070FF to 0x70E0FF)
                val (c0, c1) = palette[f.r.nextInt(palette.size)]
                rockets += Rocket(f.x + (f.r.nextDouble() - 0.5) * 24, f.y + 1, f.z + (f.r.nextDouble() - 0.5) * 24, (f.r.nextDouble() - 0.5) * 0.12, 1.0 + f.r.nextDouble() * 0.3, (f.r.nextDouble() - 0.5) * 0.12,
                    26 + f.r.nextInt(14), f.r.nextInt(4), c0, c1)
                Minecraft.getInstance().level?.playLocalSound(f.x, f.y + 1, f.z, SoundEvents.FIREWORK_ROCKET_LAUNCH, SoundSource.AMBIENT, 3f, 0.9f + f.r.nextFloat() * 0.2f, true)
            }
        }
    }

    private fun rocketsTick(now: Long, r: RandomSource) {
        val level = Minecraft.getInstance().level ?: return
        val it = rockets.iterator()
        while (it.hasNext()) {
            val k = it.next()
            k.x += k.vx; k.y += k.vy * (1 - k.age.toDouble() / (k.fuse * 1.6)); k.z += k.vz
            SkyFx.puff(k.x, k.y, k.z, r.s() * 0.02, -0.05, r.s() * 0.02, 14, 0.45, 0.1, 0xFFE0A0, 0xFF6020, 0.9f, true)
            if (++k.age < k.fuse) continue
            it.remove()
            burst(k, r)
            level.playLocalSound(k.x, k.y, k.z, if (r.nextBoolean()) SoundEvents.FIREWORK_ROCKET_LARGE_BLAST else SoundEvents.FIREWORK_ROCKET_BLAST, SoundSource.AMBIENT, 6f, 0.9f + r.nextFloat() * 0.2f, true)
        }
        // crackling: little flashes going off a moment after a burst
        val due = pops.filter { it.at <= now }
        if (due.isNotEmpty()) {
            pops.removeAll(due.toSet())
            for (p in due) SkyFx.puff(p.x, p.y, p.z, 0.0, 0.0, 0.0, 4, 1.2, 0.4, p.c, 0xFFFFFF, 1f, true)
            due.firstOrNull()?.let { level.playLocalSound(it.x, it.y, it.z, SoundEvents.FIREWORK_ROCKET_TWINKLE, SoundSource.AMBIENT, 4f, 1f, true) }
        }
    }

    private fun burst(k: Rocket, r: RandomSource) {
        val now = Minecraft.getInstance().level?.gameTime ?: 0L
        // the flash
        SkyFx.puff(k.x, k.y, k.z, 0.0, 0.0, 0.0, 6, 9.0, 12.0, 0xFFFFFF, k.c0, 0.9f, true)
        when (k.kind) {
            // a ring, tilted
            1 -> {
                val tilt = r.nextDouble() * 0.8
                for (i in 0 until 70) {
                    val a = i * 6.283 / 70
                    val sp = 0.5
                    SkyFx.puff(k.x, k.y, k.z, cos(a) * sp, sin(a) * sp * tilt, sin(a) * sp * (1 - tilt * 0.5), 34 + r.nextInt(10), 0.55, 0.2, k.c0, k.c1, 1f, true, gravity = 0.01, drag = 0.93)
                }
            }
            // a willow: gold, hanging and drooping slowly
            2 -> repeat(110) {
                val v = randomDir(r)
                SkyFx.puff(k.x, k.y, k.z, v[0] * 0.38, v[1] * 0.38, v[2] * 0.38, 70 + r.nextInt(30), 0.45, 0.25, 0xFFE8A0, 0xC08020, 1f, true, gravity = 0.006, drag = 0.95)
            }
            // a crackling sphere
            3 -> {
                repeat(90) {
                    val v = randomDir(r)
                    SkyFx.puff(k.x, k.y, k.z, v[0] * 0.5, v[1] * 0.5, v[2] * 0.5, 30 + r.nextInt(12), 0.5, 0.2, k.c0, k.c1, 1f, true, gravity = 0.012, drag = 0.93)
                }
                repeat(18) { val v = randomDir(r); val d = 5 + r.nextDouble() * 6; pops += Pop(k.x + v[0] * d, k.y + v[1] * d - 2, k.z + v[2] * d, now + 22 + r.nextInt(16), 0xFFF4D0) }
            }
            // a sphere, with glitter that hangs and twinkles
            else -> {
                repeat(130) {
                    val v = randomDir(r); val sp = 0.45 + r.nextDouble() * 0.15
                    SkyFx.puff(k.x, k.y, k.z, v[0] * sp, v[1] * sp, v[2] * sp, 34 + r.nextInt(12), 0.6, 0.2, k.c0, k.c1, 1f, true, gravity = 0.012, drag = 0.93)
                }
                repeat(40) {
                    val v = randomDir(r)
                    SkyFx.puff(k.x + v[0] * 5, k.y + v[1] * 5, k.z + v[2] * 5, 0.0, -0.02, 0.0, 50 + r.nextInt(30), 0.22, 0.12, 0xFFFFFF, k.c1, 1f, true, drag = 1.0)
                }
            }
        }
    }

    private fun randomDir(r: RandomSource): DoubleArray {
        while (true) {
            val x = r.s(); val y = r.s(); val z = r.s()
            val l = sqrt(x * x + y * y + z * z)
            if (l in 0.2..1.0) return doubleArrayOf(x / l, y / l, z / l)
        }
    }

    // lanterns: the warm glow of the near ones flickering a little (they rise on their own, each frame)
    private fun lanternsTick(f: LanternFx, now: Long, r: RandomSource) {
        for (d in f.lanterns) if (d[6].isNaN()) d[6] = SkyFx.groundY(d[0], d[1]) + 1.2
    }

    private fun lanternAt(f: LanternFx, d: DoubleArray, t: Double): DoubleArray? {
        if (t < d[2] || d[6].isNaN()) return null
        val age = t - d[2]
        val y = d[6] + age * d[3]
        if (y > d[6] + 140) return null
        // drifting off on the breeze, swaying
        return doubleArrayOf(d[0] + age * 0.025 + sin(age * 0.03 + d[4]) * 1.2, y, d[1] + age * 0.012 + cos(age * 0.025 + d[4]) * 1.2, (age / (140 / d[3])).coerceIn(0.0, 1.0))
    }

    // ------------------------------------------------------------------ drawing: laid over what's behind

    fun drawNormal(camera: Camera, cx: Double, cy: Double, cz: Double, pt: Float, time: Double) {
        // rain streaks
        if (drops.isNotEmpty()) {
            SkyFx.normal()
            val b = SkyFx.texBuffer(SkyFx.GLOW)
            for (d in drops) {
                val y = d.py + (d.y - d.py) * pt
                if (abs(d.x - cx) > 200 || abs(d.z - cz) > 200) continue
                SkyFx.ribbon(b, doubleArrayOf(d.x, y, d.z), doubleArrayOf(d.x, y + 1.6, d.z), cx, cy, cz, 0.05, 0.05, 0.78f, 0.84f, 0.95f, 0.55f, 0.15f)
            }
            SkyFx.draw(b)
        }
        // rings spreading where it lands on the water
        if (ripples.isNotEmpty()) {
            SkyFx.normal()
            val b = SkyFx.texBuffer(SkyFx.RING)
            for (rp in ripples) {
                val f = ((rp.age + pt) / rp.life).coerceIn(0f, 1f)
                flat(b, rp.x - cx, rp.y - cy, rp.z - cz, 0.2 + f * 0.9, 0.85f, 0.92f, 1f, 0.5f * (1 - f))
            }
            SkyFx.draw(b)
        }
        whirl?.let { drawWhirl(it, cx, cy, cz, time) }
        // ghostly shapes in the fog
        if (ghosts.isNotEmpty()) {
            SkyFx.normal()
            val b = SkyFx.texBuffer(GHOST)
            for (g in ghosts) {
                val f = (g.age + pt) / g.life
                val a = (sin(f * PI).toFloat() * (0.22f + 0.08f * sin((time * 0.4 + g.size * 9).toFloat()))).coerceAtLeast(0f)
                SkyFx.billboard(b, camera, (g.px + (g.x - g.px) * pt - cx).toFloat(), (g.py + (g.y - g.py) * pt - cy).toFloat(), (g.pz + (g.z - g.pz) * pt - cz).toFloat(),
                    g.size.toFloat(), 0f, 0.85f, 0.9f, 1f, a)
            }
            SkyFx.draw(b)
        }
        petals?.let { drawPetals(it, camera, cx, cy, cz, time) }
        lanterns?.let { drawLanternBodies(it, camera, cx, cy, cz, time) }
    }

    /** A square lying flat on the ground (a ripple, a ring of foam), [r] from its middle to its sides. */
    private fun flat(b: BufferBuilder, x: Double, y: Double, z: Double, r: Double, red: Float, g: Float, bl: Float, a: Float) {
        val x0 = (x - r).toFloat(); val x1 = (x + r).toFloat(); val z0 = (z - r).toFloat(); val z1 = (z + r).toFloat(); val yy = y.toFloat()
        b.addVertex(x0, yy, z0).setUv(0f, 0f).setColor(red, g, bl, a)
        b.addVertex(x1, yy, z0).setUv(1f, 0f).setColor(red, g, bl, a)
        b.addVertex(x1, yy, z1).setUv(1f, 1f).setColor(red, g, bl, a)
        b.addVertex(x0, yy, z1).setUv(0f, 1f).setColor(red, g, bl, a)
    }

    /** The whirlpool: a dark funnel sinking in the middle, and arms of white foam spiralling into it. */
    private fun drawWhirl(w: WhirlFx, cx: Double, cy: Double, cz: Double, time: Double) {
        val k = fade(time, w.start, w.end, 100.0, 100.0).toFloat()
        if (k <= 0.01f) return
        SkyFx.normal()
        // the funnel: dark rings going down and in
        val b = SkyFx.texBuffer(SkyFx.RING)
        for (i in 0 until 10) {
            val f = i / 10.0
            flat(b, w.x - cx, w.y - 0.05 - f * 1.4 * k - cy, w.z - cz, (1 - f) * w.r * 0.55 + 0.4, 0.04f, 0.16f, 0.24f, 0.55f * k)
        }
        SkyFx.draw(b)
        // the foam arms
        val g = SkyFx.texBuffer(SkyFx.GLOW)
        val arms = 5
        for (arm in 0 until arms) {
            var prev: DoubleArray? = null
            for (j in 0..30) {
                val u = j / 30.0
                val rad = w.r * (1 - u).pow(0.85) + 0.5
                val a = arm * 2 * PI / arms + u * 3.6 + time * 0.09 / (rad / w.r + 0.25)
                val p = doubleArrayOf(w.x + cos(a) * rad, w.y + 0.06 - u * u * 1.2 * k, w.z + sin(a) * rad)
                val q = prev
                if (q != null) flatRibbon(g, q, p, cx, cy, cz, 0.35 * (1 - u * 0.5), 1f, 1f, 1f, 0.6f * k * (1 - u.toFloat() * 0.4f))
                prev = p
            }
        }
        SkyFx.draw(g)
    }

    /** A strip from [p] to [q] lying flat (foam on water). */
    private fun flatRibbon(b: BufferBuilder, p: DoubleArray, q: DoubleArray, cx: Double, cy: Double, cz: Double, w: Double, r: Float, g: Float, bl: Float, a: Float) {
        val dx = q[0] - p[0]; val dz = q[2] - p[2]
        val l = sqrt(dx * dx + dz * dz).coerceAtLeast(1e-4)
        val sx = -dz / l * w; val sz = dx / l * w
        b.addVertex((p[0] - sx - cx).toFloat(), (p[1] - cy).toFloat(), (p[2] - sz - cz).toFloat()).setUv(0f, 0.5f).setColor(r, g, bl, a)
        b.addVertex((p[0] + sx - cx).toFloat(), (p[1] - cy).toFloat(), (p[2] + sz - cz).toFloat()).setUv(1f, 0.5f).setColor(r, g, bl, a)
        b.addVertex((q[0] + sx - cx).toFloat(), (q[1] - cy).toFloat(), (q[2] + sz - cz).toFloat()).setUv(1f, 0.5f).setColor(r, g, bl, a)
        b.addVertex((q[0] - sx - cx).toFloat(), (q[1] - cy).toFloat(), (q[2] - sz - cz).toFloat()).setUv(0f, 0.5f).setColor(r, g, bl, a)
    }

    private fun drawPetals(f: PetalsFx, camera: Camera, cx: Double, cy: Double, cz: Double, time: Double) {
        val k = fade(time, f.start, f.end, 200.0, 300.0).toFloat()
        if (k <= 0.01f) return
        SkyFx.normal()
        val b = SkyFx.texBuffer(PETAL)
        val colours = arrayOf(floatArrayOf(1f, 0.72f, 0.84f), floatArrayOf(1f, 0.97f, 0.98f), floatArrayOf(1f, 0.9f, 0.45f))
        for (d in f.petals) {
            val p = petalAt(f, d, time) ?: continue
            if (abs(p[0] - cx) > 120 || abs(p[2] - cz) > 120) continue
            val a = k * (min(1.0, p[3] * 10) * min(1.0, (1 - p[3]) * 5)).toFloat()
            if (a < 0.02f) continue
            val c = colours[d[4].toInt()]
            SkyFx.billboard(b, camera, (p[0] - cx).toFloat(), (p[1] - cy).toFloat(), (p[2] - cz).toFloat(), d[6].toFloat(), (time * 0.15 + d[5]).toFloat(), c[0], c[1], c[2], a * 0.95f)
        }
        SkyFx.draw(b)
    }

    /** The lanterns' paper bodies: little warm boxes, lit from inside. */
    private fun drawLanternBodies(f: LanternFx, camera: Camera, cx: Double, cy: Double, cz: Double, time: Double) {
        SkyFx.normal()
        val b = SkyFx.colorBuffer()
        val tints = arrayOf(floatArrayOf(1f, 0.55f, 0.18f), floatArrayOf(1f, 0.38f, 0.2f), floatArrayOf(1f, 0.78f, 0.3f))
        val endFade = ((f.end + 20 * 60 - time) / (20.0 * 60)).coerceIn(0.0, 1.0).toFloat()
        for (d in f.lanterns) {
            val p = lanternAt(f, d, time) ?: continue
            if (abs(p[0] - cx) > 200 || abs(p[2] - cz) > 200) continue
            val a = (min(1.0, (1 - p[3]) * 4) * min(1.0, (time - d[2]) / 20.0)).toFloat() * endFade
            if (a < 0.02f) continue
            val c = tints[d[5].toInt()]
            box(b, p[0] - cx, p[1] - cy, p[2] - cz, 0.28, 0.42, c[0], c[1], c[2], 0.92f * a)
        }
        SkyFx.draw(b)
    }

    /** A little upright box, brighter in the middle of each side. */
    private fun box(b: BufferBuilder, x: Double, y: Double, z: Double, hw: Double, hh: Double, r: Float, g: Float, bl: Float, a: Float) {
        val x0 = (x - hw).toFloat(); val x1 = (x + hw).toFloat(); val y0 = (y - hh).toFloat(); val y1 = (y + hh).toFloat(); val z0 = (z - hw).toFloat(); val z1 = (z + hw).toFloat()
        val tr = r * 0.6f; val tg = g * 0.5f; val tb = bl * 0.5f
        fun quad(ax: Float, ay: Float, az: Float, bx: Float, by: Float, bz: Float, cx2: Float, cy2: Float, cz2: Float, dx: Float, dy: Float, dz: Float, top: Boolean) {
            val (rr, gg, bb) = if (top) Triple(tr, tg, tb) else Triple(r, g, bl)
            b.addVertex(ax, ay, az).setColor(rr, gg, bb, a); b.addVertex(bx, by, bz).setColor(rr, gg, bb, a)
            b.addVertex(cx2, cy2, cz2).setColor(rr, gg, bb, a); b.addVertex(dx, dy, dz).setColor(rr, gg, bb, a)
        }
        quad(x0, y0, z0, x1, y0, z0, x1, y1, z0, x0, y1, z0, false)
        quad(x0, y0, z1, x1, y0, z1, x1, y1, z1, x0, y1, z1, false)
        quad(x0, y0, z0, x0, y0, z1, x0, y1, z1, x0, y1, z0, false)
        quad(x1, y0, z0, x1, y0, z1, x1, y1, z1, x1, y1, z0, false)
        quad(x0, y1, z0, x1, y1, z0, x1, y1, z1, x0, y1, z1, true)
    }

    // ------------------------------------------------------------------ drawing: glowing

    fun drawAdditive(camera: Camera, cx: Double, cy: Double, cz: Double, pt: Float, time: Double) {
        val needs = rain != null || bloom != null || hoard != null || wisps != null || moon != null || lanterns != null || helix != null ||
            purifies.isNotEmpty() || raid != null || legend != null || lunarUp()
        if (!needs) return
        SkyFx.additive()
        val b = SkyFx.texBuffer(SkyFx.GLOW)
        rain?.let { drawRainbow(b, it, camera, cx, cy, cz, time) }
        bloom?.let { bl ->
            val k = fade(time, bl.start, bl.end, 100.0, 120.0).toFloat()
            val first = bl.at.firstOrNull()
            for (c in bl.at) {
                if (abs(c.x - cx) > 140 || abs(c.z - cz) > 140) continue
                // waves of light running through the caves from one end
                val d = first?.let { sqrt(((c.x - it.x) * (c.x - it.x) + (c.z - it.z) * (c.z - it.z)).toDouble()) } ?: 0.0
                val wave = (0.5 + 0.5 * sin(time * 0.12 - d * 0.18)).toFloat().pow(2f)
                val brightest = c.asLong() == bl.bright
                val x = (c.x + 0.5 - cx).toFloat(); val y = (c.y + 0.5 - cy).toFloat(); val z = (c.z + 0.5 - cz).toFloat()
                val hue = ((c.x * 7 + c.z * 13) and 3)
                val (r, g, bb) = when (hue) { 0 -> Triple(0.85f, 0.5f, 1f); 1 -> Triple(0.5f, 0.9f, 1f); 2 -> Triple(1f, 0.6f, 0.9f); else -> Triple(0.7f, 0.6f, 1f) }
                SkyFx.billboard(b, camera, x, y, z, (if (brightest) 4.5f else 2.6f) * (0.8f + 0.4f * wave), 0f, r, g, bb, k * (0.35f + 0.5f * wave))
                SkyFx.billboard(b, camera, x, y, z, if (brightest) 1.4f else 0.8f, 0f, 1f, 1f, 1f, k * (0.5f + 0.5f * wave))
                if (brightest) {
                    val pulse = (0.6 + 0.4 * sin(time * 0.3)).toFloat()
                    SkyFx.billboard(b, camera, x, y, z, 7f * pulse, 0f, 1f, 0.9f, 0.6f, 0.35f * k)
                    SkyFx.ribbon(b, doubleArrayOf(c.x + 0.5, c.y + 0.5, c.z + 0.5), doubleArrayOf(c.x + 0.5, c.y + 14.0, c.z + 0.5), cx, cy, cz, 0.6, 0.1, 1f, 0.9f, 0.7f, 0.45f * k * pulse, 0f)
                }
            }
        }
        hoard?.let { h ->
            val pulse = (0.75 + 0.25 * sin(time * 0.12)).toFloat()
            val k = fade(time, h.start, h.end, 60.0, 200.0).toFloat()
            val x = (h.x - cx).toFloat(); val y = (h.y - cy).toFloat(); val z = (h.z - cz).toFloat()
            SkyFx.billboard(b, camera, x, y, z, 6f * pulse, 0f, 1f, 0.75f, 0.25f, 0.5f * k)
            SkyFx.billboard(b, camera, x, y, z, 2.2f, 0f, 1f, 0.95f, 0.7f, 0.8f * k)
            // a beam of golden light going up, seen from far off
            SkyFx.ribbon(b, doubleArrayOf(h.x, h.y, h.z), doubleArrayOf(h.x, h.y + 40, h.z), cx, cy, cz, 1.2, 0.2, 1f, 0.8f, 0.35f, 0.4f * k * pulse, 0f)
        }
        wisps?.let { w ->
            val k = fade(time, w.start, w.end, 200.0, 200.0).toFloat()
            for (d in w.wisps) {
                val p = wispAt(w, d, time) ?: continue
                val a = k * (min(1.0, p[3] * 8) * min(1.0, (1 - p[3]) * 4)).toFloat() * (0.75f + 0.25f * sin((time * 0.5 + d[6] * 5).toFloat()))
                if (a < 0.02f) continue
                val x = (p[0] - cx).toFloat(); val y = (p[1] - cy).toFloat(); val z = (p[2] - cz).toFloat()
                val purple = d[5] > 0.6
                SkyFx.billboard(b, camera, x, y, z, 1.3f, 0f, if (purple) 0.6f else 0.35f, if (purple) 0.4f else 0.75f, 1f, 0.55f * a)
                SkyFx.billboard(b, camera, x, y, z, 0.38f, 0f, 0.85f, 0.95f, 1f, a)
            }
        }
        moon?.let { m ->
            val k = fade(time, m.start, m.end, 80.0, 300.0).toFloat()
            for (c in m.at) {
                if (abs(c.x - cx) > 110 || abs(c.z - cz) > 110) continue
                val d = sqrt(((c.x - m.x) * (c.x - m.x) + (c.z - m.z) * (c.z - m.z)))
                val open = ((time - m.start - d * 6) / 60.0).coerceIn(0.0, 1.0).toFloat()
                if (open <= 0f) continue
                val pick = c.asLong() in m.picks
                val pulse = (0.7 + 0.3 * sin(time * 0.1 + c.x * 0.7 + c.z * 0.3)).toFloat()
                val x = (c.x + 0.5 - cx).toFloat(); val y = (c.y + 0.6 - cy).toFloat(); val z = (c.z + 0.5 - cz).toFloat()
                SkyFx.billboard(b, camera, x, y, z, (if (pick) 2.2f else 1.1f) * pulse, 0f, 0.7f, 0.8f, 1f, (if (pick) 0.6f else 0.35f) * k * open)
                SkyFx.billboard(b, camera, x, y, z, if (pick) 0.5f else 0.25f, 0f, 1f, 0.95f, 1f, 0.8f * k * open)
                if (pick) SkyFx.ribbon(b, doubleArrayOf(c.x + 0.5, c.y + 0.6, c.z + 0.5), doubleArrayOf(c.x + 0.5, c.y + 5.0, c.z + 0.5), cx, cy, cz, 0.25, 0.05, 0.8f, 0.85f, 1f, 0.4f * k * open * pulse, 0f)
            }
        }
        lanterns?.let { f ->
            val endFade = ((f.end + 20 * 60 - time) / (20.0 * 60)).coerceIn(0.0, 1.0).toFloat()
            for (d in f.lanterns) {
                val p = lanternAt(f, d, time) ?: continue
                if (abs(p[0] - cx) > 200 || abs(p[2] - cz) > 200) continue
                val a = (min(1.0, (1 - p[3]) * 4) * min(1.0, (time - d[2]) / 20.0)).toFloat() * endFade * (0.85f + 0.15f * sin((time * 0.6 + d[4] * 7).toFloat()))
                if (a < 0.02f) continue
                val x = (p[0] - cx).toFloat(); val y = (p[1] - cy).toFloat(); val z = (p[2] - cz).toFloat()
                SkyFx.billboard(b, camera, x, y, z, 1.6f, 0f, 1f, 0.6f, 0.2f, 0.45f * a)
                SkyFx.billboard(b, camera, x, y, z, 0.45f, 0f, 1f, 0.9f, 0.6f, 0.8f * a)
            }
        }
        helix?.let { drawHelix(b, it, camera, cx, cy, cz, pt, time) }
        for (pu in purifies) drawPurify(b, pu, camera, cx, cy, cz, pt, time)
        raid?.let { drawRaid(b, it, camera, cx, cy, cz, time) }
        legend?.let { drawLegend(b, it, camera, cx, cy, cz, time) }
        if (lunarUp()) drawLunar(b, camera, pt, time)
        SkyFx.draw(b)
    }

    /**
     * Enhanced Celestials' moon: the moon in its colour (red for a Blood Moon, blue for a Blue Moon, amber for a
     * Harvest Moon), with a glow round it and a faint wash of its colour over that side of the sky. Super Moons are
     * bigger and brighter.
     */
    private fun drawLunar(b: BufferBuilder, camera: Camera, pt: Float, time: Double) {
        val level = Minecraft.getInstance().level ?: return
        val m = lunar ?: return
        val d = moonDir(level, pt)
        val up = ((d[1] + 0.1) / 0.3).coerceIn(0.0, 1.0).toFloat()
        if (up <= 0f) return
        val big = if (m == "super" || m.startsWith("super_")) 1.35f else 1f
        val (r, g, bl) = when (m.removePrefix("super_")) {
            "blood" -> Triple(1f, 0.16f, 0.1f); "blue" -> Triple(0.38f, 0.58f, 1f); "harvest" -> Triple(1f, 0.6f, 0.2f); else -> Triple(1f, 0.97f, 0.88f)
        }
        val dist = 260.0
        val x = (d[0] * dist).toFloat(); val y = (d[1] * dist).toFloat(); val z = (d[2] * dist).toFloat()
        val pulse = (0.92 + 0.08 * sin(time * 0.02)).toFloat()
        SkyFx.billboard(b, camera, x, y, z, 210f * big, 0f, r, g, bl, 0.07f * up)
        SkyFx.billboard(b, camera, x, y, z, 95f * big * pulse, 0f, r, g, bl, 0.28f * up)
        SkyFx.billboard(b, camera, x, y, z, 44f * big, 0f, r, g, bl, 0.55f * up)
        SkyFx.billboard(b, camera, x, y, z, 20f * big, 0f, mixF(r, 1f, 0.55f), mixF(g, 1f, 0.55f), mixF(bl, 1f, 0.55f), 0.8f * up)
    }

    /**
     * A Legend Visit: a great soft glow in the aura's colour with a bright heart, drifting across the sky and leaving a
     * long fading trail; a faint shaft of light under it, and a slow ring of light sweeping the ground beneath.
     */
    private fun drawLegend(b: BufferBuilder, l: LegendFx, camera: Camera, cx: Double, cy: Double, cz: Double, time: Double) {
        val k = fade(time, l.start, l.end, 120.0, 160.0).toFloat()
        if (k <= 0.01f) return
        val p = legendAt(l, time)
        if (abs(p[0] - cx) > 420 || abs(p[2] - cz) > 420) return
        val r = col(l.color, 16); val g = col(l.color, 8); val bl = col(l.color, 0)
        val pulse = (0.85 + 0.15 * sin(time * 0.09)).toFloat()
        // the trail: where it was over the last few seconds, smaller and fainter the further back
        for (i in 1..28) {
            val q = legendAt(l, time - i * 5.0)
            if (q[3] <= 0.0) break
            val f = 1 - i / 29f
            val wob = sin(time * 0.1 + i * 0.7) * 0.8
            SkyFx.billboard(b, camera, (q[0] - cx).toFloat(), (q[1] + wob - cy).toFloat(), (q[2] - cz).toFloat(), 7f * f + 1f, 0f, r, g, bl, 0.22f * k * f * f)
            if (i % 3 == 0) SkyFx.billboard(b, camera, (q[0] - cx).toFloat(), (q[1] + wob - cy).toFloat(), (q[2] - cz).toFloat(), 1.2f * f, 0f, 1f, 1f, 1f, 0.5f * k * f)
        }
        val x = (p[0] - cx).toFloat(); val y = (p[1] - cy).toFloat(); val z = (p[2] - cz).toFloat()
        // the aura: a wide halo, the glow, and its bright heart
        SkyFx.billboard(b, camera, x, y, z, 30f * pulse, 0f, r, g, bl, 0.10f * k)
        SkyFx.billboard(b, camera, x, y, z, 13f * pulse, (time * 0.004).toFloat(), r, g, bl, 0.38f * k)
        SkyFx.billboard(b, camera, x, y, z, 5.5f, 0f, mixF(r, 1f, 0.5f), mixF(g, 1f, 0.5f), mixF(bl, 1f, 0.5f), 0.7f * k)
        SkyFx.billboard(b, camera, x, y, z, 2.2f, 0f, 1f, 1f, 1f, 0.95f * k)
        // motes circling it
        for (i in 0 until 10) {
            val a = i * 6.283 / 10 + time * 0.03
            val rr = 8 + 2 * sin(time * 0.05 + i)
            SkyFx.billboard(b, camera, (p[0] + cos(a) * rr - cx).toFloat(), (p[1] + sin(a * 2 + time * 0.02) * 2 - cy).toFloat(), (p[2] + sin(a) * rr - cz).toFloat(), 0.9f, 0f, r, g, bl, 0.6f * k)
        }
        // the shaft of light down to the ground, and the ring sweeping round under it
        SkyFx.ribbon(b, doubleArrayOf(p[0], p[1] - 2, p[2]), doubleArrayOf(p[0], l.ground, p[2]), cx, cy, cz, 2.5, 7.0, r, g, bl, 0.16f * k, 0.03f * k)
        val gy = (l.ground + 0.3 - cy).toFloat()
        for (i in 0 until 40) {
            val a = i * 6.283 / 40 - time * 0.015
            val rr = 9.0 + 1.2 * sin(time * 0.06 + i * 0.5)
            SkyFx.billboard(b, camera, (p[0] + cos(a) * rr - cx).toFloat(), gy, (p[2] + sin(a) * rr - cz).toFloat(), 0.8f, 0f, r, g, bl, 0.45f * k)
        }
        SkyFx.billboard(b, camera, (p[0] - cx).toFloat(), gy + 0.6f, (p[2] - cz).toFloat(), 16f, 0f, r, g, bl, 0.12f * k)
        // round the legend itself, if it's out
        val level = Minecraft.getInstance().level ?: return
        for (id in l.ids) {
            val e = level.getEntity(id) ?: continue
            if (abs(e.x - cx) > 96 || abs(e.z - cz) > 96) continue
            val w = e.bbWidth * 0.8f + 0.6f
            SkyFx.billboard(b, camera, (e.x - cx).toFloat(), (e.y + e.bbHeight * 0.5 - cy).toFloat(), (e.z - cz).toFloat(), w * 2.4f * pulse, 0f, r, g, bl, 0.3f * k)
            for (i in 0 until 12) {
                val a = i * 6.283 / 12 + time * 0.06
                SkyFx.billboard(b, camera, (e.x + cos(a) * w - cx).toFloat(), (e.y + 0.2 + (i % 4) * e.bbHeight / 4 - cy).toFloat(), (e.z + sin(a) * w - cz).toFloat(), 0.3f, 0f, r, g, bl, 0.7f * k)
            }
        }
    }

    private fun mixF(a: Float, b: Float, t: Float) = a + (b - a) * t

    /**
     * A purification: three strands of light spiralling up round the Pokémon and gathering above it, a ring of light
     * opening out over the ground, then a white flash and a soft column of light that fades away.
     */
    private fun drawPurify(b: BufferBuilder, p: PurifyFx, camera: Camera, cx: Double, cy: Double, cz: Double, pt: Float, time: Double) {
        val f = (time - p.start) / PURIFY_T
        if (f < 0.0 || f > 1.0) return
        val at = purifyAt(p, pt)
        if (abs(at[0] - cx) > 128 || abs(at[2] - cz) > 128) return
        val out = (1 - ((f - 0.75) / 0.25).coerceIn(0.0, 1.0)).toFloat()
        val w = 0.9 + p.h * 0.25
        // the spiral: climbs over the first half, then draws in to a point above its head
        val climb = (f / 0.45).coerceIn(0.0, 1.0)
        val draw = ((f - 0.45) / 0.15).coerceIn(0.0, 1.0)
        for (strand in 0..2) for (i in 0 until 16) {
            val g = i / 15.0
            if (g > climb) break
            val a = g * 6.283 * 1.6 + strand * 2.094 + time * 0.12
            val rad = w * (1 - g * 0.35) * (1 - draw)
            val yy = at[1] + g * (p.h + 1.2)
            val x = (at[0] + cos(a) * rad - cx).toFloat(); val y = (yy - cy).toFloat(); val z = (at[2] + sin(a) * rad - cz).toFloat()
            val pink = strand == 1
            SkyFx.billboard(b, camera, x, y, z, 0.7f, 0f, 1f, if (pink) 0.6f else 0.92f, if (pink) 0.85f else 0.7f, 0.5f * out)
            SkyFx.billboard(b, camera, x, y, z, 0.2f, 0f, 1f, 1f, 1f, 0.9f * out)
        }
        // the ring opening out over the ground
        val ring = ((f - 0.1) / 0.6).coerceIn(0.0, 1.0)
        if (ring > 0) {
            val rr = 0.6 + ring * 4.5
            val ra = (sin(ring * PI) * out).toFloat()
            for (i in 0 until 28) {
                val a = i * 6.283 / 28 + time * 0.02
                SkyFx.billboard(b, camera, (at[0] + cos(a) * rr - cx).toFloat(), (at[1] + 0.15 - cy).toFloat(), (at[2] + sin(a) * rr - cz).toFloat(), 0.55f, 0f, 1f, 0.85f, 0.95f, 0.6f * ra)
            }
        }
        // the flash, and a column of light
        val flash = (1 - abs(f - 0.6) / 0.12).coerceIn(0.0, 1.0).toFloat()
        val top = (at[1] + p.h + 1.2 - cy).toFloat()
        if (flash > 0) {
            SkyFx.billboard(b, camera, (at[0] - cx).toFloat(), top, (at[2] - cz).toFloat(), 3.5f + p.h.toFloat(), 0f, 1f, 1f, 0.95f, 0.85f * flash)
            SkyFx.billboard(b, camera, (at[0] - cx).toFloat(), (at[1] + p.h / 2 - cy).toFloat(), (at[2] - cz).toFloat(), 2.5f + p.h.toFloat(), 0f, 1f, 0.8f, 0.95f, 0.5f * flash)
        }
        val col = (if (f < 0.55) 0.0 else (1 - (f - 0.55) / 0.45)).coerceIn(0.0, 1.0).toFloat()
        if (col > 0) SkyFx.ribbon(b, doubleArrayOf(at[0], at[1], at[2]), doubleArrayOf(at[0], at[1] + 16, at[2]), cx, cy, cz, 0.9, 0.15, 1f, 0.9f, 0.95f, 0.45f * col, 0f)
    }

    /**
     * Raid Night: two rings of light in the raid boss's colour turning opposite ways round its crystal, six columns of
     * light rising from the outer ring and pulsing in turn, and a glow on the ground under it all.
     */
    private fun drawRaid(b: BufferBuilder, d: RaidFx, camera: Camera, cx: Double, cy: Double, cz: Double, time: Double) {
        val k = fade(time, d.start, d.end, 100.0, 100.0).toFloat()
        if (k <= 0.01f || abs(d.x - cx) > 220 || abs(d.z - cz) > 220) return
        val r = col(d.color, 16); val g = col(d.color, 8); val bl = col(d.color, 0)
        val y = (d.y + 0.25 - cy).toFloat()
        for ((rad, n, dir) in listOf(Triple(7.0, 36, 1.0), Triple(4.0, 22, -1.6))) for (i in 0 until n) {
            val a = i * 6.283 / n + time * 0.01 * dir
            val pulse = (0.7 + 0.3 * sin(time * 0.15 + i * 0.9)).toFloat()
            val x = (d.x + cos(a) * rad - cx).toFloat(); val z = (d.z + sin(a) * rad - cz).toFloat()
            SkyFx.billboard(b, camera, x, y, z, 0.9f * pulse, 0f, r, g, bl, 0.55f * k)
            SkyFx.billboard(b, camera, x, y, z, 0.25f, 0f, 1f, 1f, 1f, 0.8f * k)
        }
        for (i in 0 until 6) {
            val a = i * 6.283 / 6 + time * 0.01
            val beat = (0.5 + 0.5 * sin(time * 0.08 - i * 1.05)).toFloat().pow(2f)
            val px = d.x + cos(a) * 7.0; val pz = d.z + sin(a) * 7.0
            SkyFx.ribbon(b, doubleArrayOf(px, d.y, pz), doubleArrayOf(px, d.y + 10 + 8 * beat, pz), cx, cy, cz, 0.45, 0.08, r, g, bl, (0.2f + 0.35f * beat) * k, 0f)
        }
        SkyFx.billboard(b, camera, (d.x - cx).toFloat(), (d.y + 1.0 - cy).toFloat(), (d.z - cz).toFloat(), 11f, 0f, r, g, bl, 0.18f * k)
    }

    /**
     * Helix Night: two strands of glowing beads (teal and pink) winding up over the plaza and turning slowly, joined by
     * faint rungs, and round each fusion that came a small helix of its own.
     */
    private fun drawHelix(b: BufferBuilder, h: HelixFx, camera: Camera, cx: Double, cy: Double, cz: Double, pt: Float, time: Double) {
        val k = fade(time, h.start, h.end, 100.0, 100.0).toFloat()
        if (k <= 0.01f || abs(h.x - cx) > 260 || abs(h.z - cz) > 260) return
        val built = helixBuilt(h, time)
        val beads = 64
        val turn = time * 0.012
        val radius = 3.6
        for (i in 0 until beads) {
            val f = i / (beads - 1.0)
            if (f > built) break
            val yy = h.y + 2.0 + f * HELIX_TOP
            val a = f * 6.283 * 3.2 + turn
            val pulse = (0.75 + 0.25 * sin(time * 0.15 - f * 12)).toFloat()
            // the newest beads at the top shine brightest while it's rising
            val tip = if (built < 1.0) (1 - ((built - f) * 6).coerceIn(0.0, 1.0)).toFloat() else 0f
            for (strand in 0..1) {
                val aa = a + strand * PI
                val x = (h.x + cos(aa) * radius - cx).toFloat(); val y = (yy - cy).toFloat(); val z = (h.z + sin(aa) * radius - cz).toFloat()
                val (r, g, bl) = if (strand == 0) Triple(0.35f, 1f, 0.85f) else Triple(1f, 0.45f, 0.9f)
                SkyFx.billboard(b, camera, x, y, z, 1.5f * pulse + tip * 1.2f, 0f, r, g, bl, 0.5f * k)
                SkyFx.billboard(b, camera, x, y, z, 0.42f + tip * 0.3f, 0f, 1f, 1f, 1f, 0.85f * k)
            }
            // a rung between the strands every few beads
            if (i % 4 == 0) {
                val p = doubleArrayOf(h.x + cos(a) * radius, yy, h.z + sin(a) * radius)
                val q = doubleArrayOf(h.x + cos(a + PI) * radius, yy, h.z + sin(a + PI) * radius)
                SkyFx.ribbon(b, p, q, cx, cy, cz, 0.16, 0.16, 0.8f, 0.7f, 1f, 0.28f * k * pulse, 0.28f * k * pulse)
            }
        }
        // a soft glow on the plaza at its foot
        SkyFx.billboard(b, camera, (h.x - cx).toFloat(), (h.y + 1.5 - cy).toFloat(), (h.z - cz).toFloat(), 9f, 0f, 0.7f, 0.55f, 1f, 0.22f * k)
        // each fusion's own little helix
        val level = Minecraft.getInstance().level ?: return
        for (id in h.ids) {
            val e = level.getEntity(id) ?: continue
            val ex = e.xOld + (e.x - e.xOld) * pt; val ey = e.yOld + (e.y - e.yOld) * pt; val ez = e.zOld + (e.z - e.zOld) * pt
            if (abs(ex - cx) > 96 || abs(ez - cz) > 96) continue
            val w = e.bbWidth * 0.6 + 0.45
            val tall = e.bbHeight + 0.6
            for (i in 0 until 10) {
                val f = i / 9.0
                val a = f * 6.283 * 1.5 + time * 0.08
                for (strand in 0..1) {
                    val aa = a + strand * PI
                    val (r, g, bl) = if (strand == 0) Triple(0.4f, 1f, 0.9f) else Triple(1f, 0.5f, 0.92f)
                    SkyFx.billboard(b, camera, (ex + cos(aa) * w - cx).toFloat(), (ey + f * tall - cy).toFloat(), (ez + sin(aa) * w - cz).toFloat(), 0.35f, 0f, r, g, bl, 0.75f * k)
                }
            }
        }
    }

    /** The rainbow over the lake after the rain: an arc facing you, seven soft bands. */
    private fun drawRainbow(b: BufferBuilder, f: RainFx, camera: Camera, cx: Double, cy: Double, cz: Double, time: Double) {
        val k = fade(time, f.rainEnd - 100, f.end, 300.0, 400.0).toFloat()
        if (k <= 0.01f) return
        // facing you: its plane is across the line from you to the lake's middle
        val dx = f.cx - cx; val dz = f.cz - cz
        val l = sqrt(dx * dx + dz * dz).coerceAtLeast(1.0)
        val sx = -dz / l; val sz = dx / l
        val rad = f.ext * 0.85
        val bands = arrayOf(floatArrayOf(1f, 0.2f, 0.2f), floatArrayOf(1f, 0.55f, 0.15f), floatArrayOf(1f, 0.95f, 0.25f), floatArrayOf(0.3f, 1f, 0.35f),
            floatArrayOf(0.25f, 0.6f, 1f), floatArrayOf(0.35f, 0.3f, 1f), floatArrayOf(0.65f, 0.3f, 0.95f))
        val width = rad * 0.022
        val segs = 72
        for ((i, c) in bands.withIndex()) {
            val r0 = rad - i * width; val r1 = r0 - width * 1.6
            for (j in 0 until segs) {
                val a0 = PI * j / segs; val a1 = PI * (j + 1) / segs
                // fainter where it meets the water
                val e0 = sin(a0).pow(0.5).toFloat(); val e1 = sin(a1).pow(0.5).toFloat()
                fun pt(a: Double, rr: Double) = floatArrayOf((f.cx + sx * cos(a) * rr - cx).toFloat(), (f.water + sin(a) * rr - cy).toFloat(), (f.cz + sz * cos(a) * rr - cz).toFloat())
                val p0 = pt(a0, r0); val p1 = pt(a1, r0); val q1 = pt(a1, r1); val q0 = pt(a0, r1)
                val al = 0.28f * k
                b.addVertex(p0[0], p0[1], p0[2]).setUv(0.5f, 0.5f).setColor(c[0], c[1], c[2], al * e0)
                b.addVertex(p1[0], p1[1], p1[2]).setUv(0.5f, 0.5f).setColor(c[0], c[1], c[2], al * e1)
                b.addVertex(q1[0], q1[1], q1[2]).setUv(0.5f, 0.5f).setColor(c[0], c[1], c[2], al * e1)
                b.addVertex(q0[0], q0[1], q0[2]).setUv(0.5f, 0.5f).setColor(c[0], c[1], c[2], al * e0)
            }
        }
    }
}
