package com.rickygamer28.sanctuary.client

import com.mojang.blaze3d.platform.GlStateManager
import com.mojang.blaze3d.platform.NativeImage
import com.mojang.blaze3d.systems.RenderSystem
import com.mojang.blaze3d.vertex.BufferBuilder
import com.mojang.blaze3d.vertex.BufferUploader
import com.mojang.blaze3d.vertex.DefaultVertexFormat
import com.mojang.blaze3d.vertex.Tesselator
import com.mojang.blaze3d.vertex.VertexFormat
import com.rickygamer28.sanctuary.CobblemonSanctuary
import com.rickygamer28.sanctuary.SanctuaryDimension
import net.minecraft.client.Camera
import net.minecraft.client.Minecraft
import net.minecraft.client.renderer.GameRenderer
import net.minecraft.client.renderer.texture.DynamicTexture
import net.minecraft.core.BlockPos
import net.minecraft.nbt.CompoundTag
import net.minecraft.resources.ResourceLocation
import net.minecraft.sounds.SoundEvents
import net.minecraft.sounds.SoundSource
import net.minecraft.util.RandomSource
import org.joml.Quaternionf
import org.joml.Vector3f
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * The look of the valley's big events, drawn by the client: the aurora's curtains of light, meteors' fire and
 * smoke trails, a meteor shower's streaks, an eruption's ash plume, lava fountain and lightning, impacts' flashes
 * and shockwaves. The server says what's happening (see life.Spectacles), this draws it, smoothly, every frame.
 * Nothing here touches the world. If drawing ever fails, it stops drawing (and says so in the log) rather than
 * disturb the game.
 */
object SkyFx {
    // ------------------------------------------------------------------ what's going on

    private class AuroraFx(val cx: Double, val cz: Double, val ext: Double, val angle: Double, val y: Double, val seed: Long, val start: Long, var end: Long)
    private class MeteorFx(val sx: Double, val sy: Double, val sz: Double, val ex: Double, val ey: Double, val ez: Double, val start: Long, val ticks: Int)
    private class ShowerFx(val seed: Long, val start: Long, var end: Long, val dirX: Double, val dirZ: Double)
    private class EruptionFx(val x: Double, val y: Double, val z: Double, val r: Double, val start: Long, var end: Long) { var nextBolt = 0L }
    private class BombFx(var x: Double, var y: Double, var z: Double, var vx: Double, var vy: Double, var vz: Double, val g: Double, val scale: Double) {
        var age = 0
        var px = x; var py = y; var pz = z
        val spin = (x * 13.7 + z * 7.3) % 360
    }

    /** A soft sprite (glow or smoke) moving about for a while. */
    internal class Sprite(
        var x: Double, var y: Double, var z: Double,
        var vx: Double, var vy: Double, var vz: Double,
        val life: Int, val size0: Double, val size1: Double,
        val r0: Float, val g0: Float, val b0: Float, val r1: Float, val g1: Float, val b1: Float,
        val alpha: Float, val glow: Boolean,
        val gravity: Double = 0.0, val drag: Double = 0.98, val lift: Double = 0.0,
        /** A drop of water or a grain of sand: the soft round sprite, but laid over what's behind rather than glowing. */
        val drop: Boolean = false,
        /** Where it may be: blown out of there, it fades away quickly (a sandstorm's sand outside the desert). */
        val bound: Area? = null,
    ) {
        var px = x; var py = y; var pz = z
        var age = 0
        val spin = (x * 31 + z * 17).let { it - kotlin.math.floor(it) } * 6.28
    }

    /** A bright streak across the sky (a shower's meteor, a bolt of lightning): a line of points that fades. */
    internal class Streak(val pts: List<DoubleArray>, val life: Int, val width: Double, val r: Float, val g: Float, val b: Float, val head: Boolean) { var age = 0 }

    /** A flat ring spreading out over the ground (a meteor's shockwave). */
    internal class Ring(val x: Double, val y: Double, val z: Double, val r1: Double, val life: Int) { var age = 0 }

    /** Where a habitat is, as the server sent it: 4-block cells over a square round it. */
    internal class Area(val mask: ByteArray, val mx: Int, val mz: Int, val mn: Int, val mc: Int) {
        constructor(t: CompoundTag) : this(t.getByteArray("mask"), t.getInt("mx"), t.getInt("mz"), t.getInt("mn"), t.getInt("mc"))
        fun has(i: Int, j: Int): Boolean {
            if (i < 0 || j < 0 || i >= mn || j >= mn) return false
            val b = j * mn + i
            return (mask[b shr 3].toInt() shr (b and 7)) and 1 == 1
        }
        /** Is this spot in it? (No map sent: anywhere.) */
        fun contains(x: Double, z: Double): Boolean {
            if (mn <= 0 || mask.isEmpty()) return true
            return has(kotlin.math.floor((x - mx) / mc).toInt(), kotlin.math.floor((z - mz) / mc).toInt())
        }
    }

    internal class SandFx(val cx: Double, val cz: Double, val ext: Double, val dx: Double, val dz: Double, val start: Long, var end: Long, val area: Area) {
        fun desert(x: Double, z: Double) = area.contains(x, z)
    }
    private class GeyserFx(val x: Double, val y: Double, val z: Double, val start: Long, val pre: Long, val dur: Long, val h: Double)
    private class StormFx(val cx: Double, val cz: Double, val ext: Double, val y: Double, val start: Long, var end: Long) { var nextFlash = 0L }
    private class ArcFx(val a: DoubleArray, val b: DoubleArray) { var left = 14 }
    private class FlyFx(val cx: Double, val cz: Double, val ext: Double, val start: Long, var end: Long, val swamp: Boolean, val area: Area, val seed: Long)
    /**
     * A firefly: it hovers round its own spot, along a slow looping path worked out from the time each frame (so it
     * moves smoothly, whatever the tick rate), blinking in its own rhythm.
     */
    private class Firefly(val hx: Double, val hz: Double, val phase: Double, val period: Double, val fx: Double, val fy: Double, val fz: Double, val reach: Double) {
        /** Its height (worked out when it's first near you). */
        var hy = Double.NaN
    }

    private val sands = ArrayList<SandFx>()
    private val geysers = ArrayList<GeyserFx>()
    private val storms = ArrayList<StormFx>()
    private val arcs = ArrayList<ArcFx>()
    private val flies = ArrayList<FlyFx>()
    private val fireflies = ArrayList<Firefly>()
    /** How thick the sand in the air is where you stand (0 to 1), eased in and out. */
    private var haze = 0.0
    private var hazePrev = 0.0
    private var hazeColor = floatArrayOf(0.80f, 0.66f, 0.44f)

    private val auroras = ArrayList<AuroraFx>()
    private val meteors = ArrayList<MeteorFx>()
    private val showers = ArrayList<ShowerFx>()
    private val eruptions = ArrayList<EruptionFx>()
    private val bombs = ArrayList<BombFx>()
    internal val sprites = ArrayList<Sprite>()
    internal val streaks = ArrayList<Streak>()
    internal val rings = ArrayList<Ring>()
    private const val MAX_SPRITES = 4500

    private var broken = false
    private var lastLevel: Any? = null

    /** A message from the server. */
    fun onFx(t: CompoundTag) {
        val level = Minecraft.getInstance().level ?: return
        val now = level.gameTime
        val k = t.getString("k")
        if (k == "news") { PhoneApps.onNews(t); return }
        if (k == "contacts") { NavContacts.onData(t); return }
        if (k == "regions") { ClientRegions.onData(t); return }
        if (k == "moon") { ShowsFx.lunar = t.getString("m").ifEmpty { null }; return }
        if (k != "bomb" && k != "arc" && k != "strike") CobblemonSanctuary.LOGGER.info("Sanctuary: event effect '{}' (starts {}, now {})", k, t.getLong("start"), now)
        when (t.getString("k")) {
            "aurora" -> {
                auroras.clear()
                auroras += AuroraFx(t.getDouble("x"), t.getDouble("z"), t.getDouble("ext"), t.getDouble("a"), t.getDouble("y"), t.getLong("seed"), t.getLong("start"), t.getLong("end"))
            }
            "aurora_end" -> auroras.forEach { it.end = min(it.end, now) }
            "meteor" -> meteors += MeteorFx(t.getDouble("sx"), t.getDouble("sy"), t.getDouble("sz"), t.getDouble("ex"), t.getDouble("ey"), t.getDouble("ez"), t.getLong("start"), t.getInt("ticks"))
            "impact" -> impact(t.getDouble("x"), t.getDouble("y"), t.getDouble("z"))
            "shower" -> { showers.clear(); showers += ShowerFx(t.getLong("seed"), t.getLong("start"), t.getLong("end"), t.getDouble("dx"), t.getDouble("dz")) }
            "shower_end" -> showers.forEach { it.end = min(it.end, now) }
            "eruption" -> {
                eruptions.removeAll { abs(it.x - t.getDouble("x")) < 4 && abs(it.z - t.getDouble("z")) < 4 }
                eruptions += EruptionFx(t.getDouble("x"), t.getDouble("y"), t.getDouble("z"), t.getDouble("r"), t.getLong("start"), t.getLong("end"))
            }
            "eruption_end" -> eruptions.forEach { it.end = min(it.end, now) }
            "bomb" -> bombs += BombFx(t.getDouble("x"), t.getDouble("y"), t.getDouble("z"), t.getDouble("vx"), t.getDouble("vy"), t.getDouble("vz"), t.getDouble("g"), t.getDouble("s"))
            "sandstorm" -> { sands.clear(); sands += SandFx(t.getDouble("x"), t.getDouble("z"), t.getDouble("ext"), t.getDouble("dx"), t.getDouble("dz"), t.getLong("start"), t.getLong("end"),
                Area(t)) }
            "geyser" -> geysers += GeyserFx(t.getDouble("x"), t.getDouble("y"), t.getDouble("z"), t.getLong("start"), t.getLong("pre"), t.getLong("dur"), t.getDouble("h"))
            "storm" -> { storms.clear(); storms += StormFx(t.getDouble("x"), t.getDouble("z"), t.getDouble("ext"), t.getDouble("y"), t.getLong("start"), t.getLong("end")) }
            "strike" -> strike(t.getDouble("x"), t.getDouble("y"), t.getDouble("z"), t.getDouble("cloud"))
            "arc" -> arcs += ArcFx(doubleArrayOf(t.getDouble("ax"), t.getDouble("ay"), t.getDouble("az")), doubleArrayOf(t.getDouble("bx"), t.getDouble("by"), t.getDouble("bz")))
            "fireflies" -> {
                flies.clear()
                val f = FlyFx(t.getDouble("x"), t.getDouble("z"), t.getDouble("ext"), t.getLong("start"), t.getLong("end"), t.getBoolean("swamp"), Area(t), t.getLong("seed"))
                flies += f
                scatterFireflies(f)
            }
            "stop" -> clear()
            else -> ShowsFx.onFx(t, now)
        }
    }

    private fun clear() {
        auroras.clear(); meteors.clear(); showers.clear(); eruptions.clear(); bombs.clear(); sprites.clear(); streaks.clear(); rings.clear()
        sands.clear(); geysers.clear(); storms.clear(); arcs.clear(); flies.clear(); fireflies.clear(); haze = 0.0; hazePrev = 0.0
        ShowsFx.clear()
    }

    // ------------------------------------------------------------------ every client tick

    fun tick() {
        val mc = Minecraft.getInstance()
        val level = mc.level
        if (level == null || level !== lastLevel) { clear(); lastLevel = level }
        if (level == null) ShowsFx.lunar = null
        runCatching { XaeroWaypoints.tick() }
        if (level == null || mc.isPaused) return
        if (level.dimension() != SanctuaryDimension.KEY) { clear(); return }
        val now = level.gameTime
        val r = level.random
        runCatching {
            auroras.removeAll { now > it.end + 20L * 12 }
            showers.removeAll { now > it.end }
            eruptions.removeAll { now > it.end + 20L * 20 }
            for (e in eruptions) eruptionTick(e, now, r)
            meteorsTick(now, r)
            bombsTick(r)
            for (s in showers) showerTick(s, now, r)
            sands.removeAll { now > it.end + 20L * 40 }
            geysers.removeAll { now > it.start + it.pre + it.dur + 200 }
            storms.removeAll { now > it.end + 20L * 20 }
            flies.removeAll { now > it.end + 20L * 12 }
            hazePrev = haze
            var hazeWant = 0.0
            for (sd in sands) hazeWant = max(hazeWant, sandTick(sd, now, r))
            ShowsFx.tick(now, r)
            val fog = ShowsFx.fogHaze()
            if (fog > hazeWant) { hazeWant = fog; hazeColor = floatArrayOf(0.42f, 0.40f, 0.50f) } else if (hazeWant > 0) hazeColor = floatArrayOf(0.80f, 0.66f, 0.44f)
            haze += (hazeWant - haze) * 0.04
            for (g in geysers) geyserTick(g, now, r)
            for (st in storms) stormTick(st, now, r)
            arcsTick(r)
            firefliesTick(now, r)
            // sprites move, slow down, rise or fall, and age
            val it = sprites.iterator()
            while (it.hasNext()) {
                val p = it.next()
                p.px = p.x; p.py = p.y; p.pz = p.z
                p.x += p.vx; p.y += p.vy; p.z += p.vz
                p.vx *= p.drag; p.vy = p.vy * p.drag - p.gravity + p.lift; p.vz *= p.drag
                if (p.bound != null && !p.bound.contains(p.x, p.z)) p.age += 4
                if (++p.age >= p.life) it.remove()
            }
            streaks.removeAll { ++it.age >= it.life }
            rings.removeAll { ++it.age >= it.life }
        }.onFailure { CobblemonSanctuary.LOGGER.warn("Sanctuary: event effects failed", it); clear() }
    }

    internal fun room() = sprites.size < MAX_SPRITES

    internal fun puff(x: Double, y: Double, z: Double, vx: Double, vy: Double, vz: Double, life: Int, s0: Double, s1: Double,
                     c0: Int, c1: Int, a: Float, glow: Boolean, gravity: Double = 0.0, drag: Double = 0.96, lift: Double = 0.0, drop: Boolean = false,
                     bound: Area? = null) {
        if (!room()) return
        if (bound != null && !bound.contains(x, z)) return
        sprites += Sprite(x, y, z, vx, vy, vz, life, s0, s1,
            ((c0 shr 16) and 255) / 255f, ((c0 shr 8) and 255) / 255f, (c0 and 255) / 255f,
            ((c1 shr 16) and 255) / 255f, ((c1 shr 8) and 255) / 255f, (c1 and 255) / 255f, a, glow, gravity, drag, lift, drop, bound)
    }

    internal fun RandomSource.s(): Double = nextDouble() * 2 - 1

    // the eruption: an ash plume billowing up, lava thrown out of the crater, glow, lightning in the cloud
    private fun eruptionTick(e: EruptionFx, now: Long, r: RandomSource) {
        val age = now - e.start
        if (age < 0) return
        val strength = when {
            now > e.end -> max(0.0, 1.0 - (now - e.end) / 400.0)
            age < 60 -> age / 60.0
            else -> 1.0
        }
        if (strength <= 0) return
        // ash: big dark puffs rising fast, then spreading out at the top
        repeat((7 * strength).toInt() + 1) {
            val a = r.nextDouble() * 6.283
            val d = r.nextDouble() * e.r * 0.6
            puff(e.x + cos(a) * d, e.y + 1, e.z + sin(a) * d, r.s() * 0.08, 0.55 + r.nextDouble() * 0.45, r.s() * 0.08,
                170 + r.nextInt(90), 3.0 + r.nextDouble() * 2, 16.0 + r.nextDouble() * 10, 0x3A3532, 0x5E5A57, 0.62f, false,
                drag = 0.985, lift = -0.0035)
        }
        // lava flung out of the crater
        repeat((5 * strength).toInt()) {
            val a = r.nextDouble() * 6.283
            val sp = 0.08 + r.nextDouble() * 0.28
            puff(e.x + r.s() * e.r * 0.4, e.y + 0.5, e.z + r.s() * e.r * 0.4, cos(a) * sp, 0.7 + r.nextDouble() * 0.9, sin(a) * sp,
                30 + r.nextInt(25), 0.9 + r.nextDouble() * 0.9, 0.3, 0xFFF0A0, 0xD0300A, 1f, true, gravity = 0.055, drag = 0.995)
        }
        // embers carried up with the ash
        repeat((4 * strength).toInt()) {
            puff(e.x + r.s() * e.r * 0.5, e.y + 2 + r.nextDouble() * 6, e.z + r.s() * e.r * 0.5, r.s() * 0.12, 0.35 + r.nextDouble() * 0.4, r.s() * 0.12,
                60 + r.nextInt(60), 0.35, 0.1, 0xFFB040, 0xA02000, 1f, true, drag = 0.99)
        }
        // the crater's own glow, lighting the ash from below
        if (now % 3L == 0L) puff(e.x, e.y + 1.5, e.z, 0.0, 0.05, 0.0, 12, e.r * 2.6, e.r * 2.9, 0xFF7A20, 0xFF4010, (0.55 * strength).toFloat(), true)
        if (now % 4L == 0L) puff(e.x + r.s() * 3, e.y + 6 + r.nextDouble() * 10, e.z + r.s() * 3, 0.0, 0.2, 0.0, 30, 9.0, 14.0, 0xFF5A18, 0x802008, (0.22 * strength).toFloat(), true)
        // lightning in the cloud, now and then
        if (strength > 0.5 && now >= e.nextBolt) {
            e.nextBolt = now + 40 + r.nextInt(120)
            if (age > 80) bolt(e.x + r.s() * 8, e.y + 22 + r.nextDouble() * 20, e.z + r.s() * 8, r)
        }
    }

    private fun bolt(x: Double, y: Double, z: Double, r: RandomSource) {
        val pts = ArrayList<DoubleArray>()
        var px = x; var py = y; var pz = z
        val dx = r.s(); val dz = r.s()
        repeat(9) {
            pts += doubleArrayOf(px, py, pz)
            px += dx * 2.5 + r.s() * 2.2
            py -= 1.2 + r.nextDouble() * 2.5 * (if (r.nextBoolean()) 1.0 else -0.3)
            pz += dz * 2.5 + r.s() * 2.2
        }
        streaks += Streak(pts, 7, 0.45, 0.85f, 0.8f, 1f, false)
        puff(x, y - 4, z, 0.0, 0.0, 0.0, 6, 22.0, 26.0, 0xD8D0FF, 0x8070FF, 0.55f, true)
        val mc = Minecraft.getInstance()
        val p = mc.player ?: return
        val d = sqrt(p.distanceToSqr(x, y, z))
        mc.level?.playLocalSound(x, y, z, SoundEvents.LIGHTNING_BOLT_THUNDER, SoundSource.WEATHER, (3.0 - d / 120).coerceIn(0.3, 3.0).toFloat(), 0.8f + r.nextFloat() * 0.3f, true)
    }

    // the big meteor: a fireball with a long tail, smoke and sparks behind it
    private fun meteorPos(m: MeteorFx, t: Double): DoubleArray {
        val f = (t / m.ticks).coerceIn(0.0, 1.0)
        return doubleArrayOf(m.sx + (m.ex - m.sx) * f, m.sy + (m.ey - m.sy) * f, m.sz + (m.ez - m.sz) * f)
    }

    private fun meteorsTick(now: Long, r: RandomSource) {
        meteors.removeAll { now - it.start > it.ticks + 2 }
        for (m in meteors) {
            val t = (now - m.start).toDouble()
            if (t < 0) continue
            val p = meteorPos(m, t)
            val vx = (m.ex - m.sx) / m.ticks; val vy = (m.ey - m.sy) / m.ticks; val vz = (m.ez - m.sz) / m.ticks
            // smoke left hanging in the air behind it
            repeat(4) {
                val k = r.nextDouble()
                puff(p[0] - vx * k + r.s() * 0.6, p[1] - vy * k + r.s() * 0.6, p[2] - vz * k + r.s() * 0.6, r.s() * 0.03, 0.02, r.s() * 0.03,
                    90 + r.nextInt(70), 1.6, 7.0 + r.nextDouble() * 4, 0x4A4440, 0x77726E, 0.55f, false, drag = 0.97)
            }
            // fire shedding off it
            repeat(6) {
                puff(p[0] + r.s() * 0.8, p[1] + r.s() * 0.8, p[2] + r.s() * 0.8, -vx * 0.15 + r.s() * 0.15, -vy * 0.15 + r.s() * 0.15, -vz * 0.15 + r.s() * 0.15,
                    10 + r.nextInt(12), 2.4, 0.6, 0xFFE8A0, 0xE03808, 0.9f, true, drag = 0.9)
            }
            // sparks
            repeat(3) {
                puff(p[0], p[1], p[2], r.s() * 0.45, r.s() * 0.3, r.s() * 0.45, 14 + r.nextInt(14), 0.3, 0.1, 0xFFF4C0, 0xFF6010, 1f, true, gravity = 0.03, drag = 0.95)
            }
        }
    }

    private fun impact(x: Double, y: Double, z: Double) {
        val r = Minecraft.getInstance().level?.random ?: return
        // the flash, and a fireball swelling up and fading
        puff(x, y + 1, z, 0.0, 0.0, 0.0, 7, 30.0, 38.0, 0xFFFFFF, 0xFFE0A0, 1f, true)
        repeat(26) {
            puff(x + r.s() * 1.5, y + 1 + r.nextDouble() * 2, z + r.s() * 1.5, r.s() * 0.25, 0.12 + r.nextDouble() * 0.3, r.s() * 0.25,
                16 + r.nextInt(16), 3.0, 7.0, 0xFFE090, 0xC02808, 0.9f, true, drag = 0.88)
        }
        // debris and sparks thrown out
        repeat(70) {
            val a = r.nextDouble() * 6.283
            val sp = 0.3 + r.nextDouble() * 0.7
            puff(x, y + 1, z, cos(a) * sp, 0.4 + r.nextDouble() * 0.8, sin(a) * sp, 25 + r.nextInt(25), 0.45, 0.15, 0xFFE8B0, 0xFF5010, 1f, true, gravity = 0.05, drag = 0.97)
        }
        // a dust cloud rolling out over the ground, and smoke rising
        repeat(40) {
            val a = r.nextDouble() * 6.283
            val sp = 0.25 + r.nextDouble() * 0.35
            puff(x + cos(a) * 2, y + 0.8, z + sin(a) * 2, cos(a) * sp, 0.03 + r.nextDouble() * 0.05, sin(a) * sp,
                110 + r.nextInt(80), 2.5, 9.0, 0x6E6155, 0x9A8F84, 0.55f, false, drag = 0.95)
        }
        repeat(25) {
            puff(x + r.s() * 2, y + 1, z + r.s() * 2, r.s() * 0.05, 0.25 + r.nextDouble() * 0.2, r.s() * 0.05,
                160 + r.nextInt(100), 2.0, 12.0, 0x3C3836, 0x6A6662, 0.6f, false, drag = 0.98)
        }
        // the shockwave
        rings += Ring(x, y + 0.6, z, 28.0, 16)
        rings += Ring(x, y + 0.8, z, 16.0, 11)
        // the crater glowing for a while after
        puff(x, y + 0.6, z, 0.0, 0.0, 0.0, 20 * 50, 5.0, 2.0, 0xFF7020, 0x801808, 0.6f, true, drag = 1.0)
    }

    // lava bombs: a burning trail behind each one, and a burst where it comes down
    private fun bombsTick(r: RandomSource) {
        val level = Minecraft.getInstance().level ?: return
        val it = bombs.iterator()
        while (it.hasNext()) {
            val b = it.next()
            val nx = b.x + b.vx; val ny = b.y + b.vy; val nz = b.z + b.vz
            val pos = BlockPos.containing(nx, ny, nz)
            val st = level.getBlockState(pos)
            val hit = !st.getCollisionShape(level, pos).isEmpty || !st.fluidState.isEmpty
            if (hit || ++b.age > 200) {
                if (hit) repeat(14) {
                    puff(b.x, b.y, b.z, r.s() * 0.3, 0.2 + r.nextDouble() * 0.4, r.s() * 0.3, 18 + r.nextInt(14), 0.5, 0.15, 0xFFE0A0, 0xE04010, 1f, true, gravity = 0.05)
                }
                if (hit) repeat(6) { puff(b.x, b.y, b.z, r.s() * 0.1, 0.1, r.s() * 0.1, 60 + r.nextInt(40), 1.2, 4.0, 0x3E3A36, 0x666260, 0.5f, false) }
                it.remove(); continue
            }
            b.px = b.x; b.py = b.y; b.pz = b.z
            b.x = nx; b.y = ny; b.z = nz
            b.vy -= b.g
            puff(b.x, b.y, b.z, 0.0, 0.0, 0.0, 9, 1.4 * b.scale + 0.6, 0.3, 0xFFD070, 0xD02808, 0.9f, true)
            if (r.nextBoolean()) puff(b.x, b.y, b.z, r.s() * 0.03, 0.03, r.s() * 0.03, 50 + r.nextInt(40), 0.8, 3.0 + b.scale * 2, 0x3A3633, 0x5E5A57, 0.5f, false)
        }
    }

    // a meteor shower: streaks of light from one part of the sky, now and then a bright fireball that breaks up
    private fun showerTick(s: ShowerFx, now: Long, r: RandomSource) {
        if (now < s.start || now > s.end) return
        val p = Minecraft.getInstance().player ?: return
        if (r.nextInt(3) != 0) return
        val fireball = r.nextInt(14) == 0
        val hx = p.x + r.s() * 130 - s.dirX * 40
        val hy = p.y + 70 + r.nextDouble() * 50
        val hz = p.z + r.s() * 130 - s.dirZ * 40
        val speed = 3.0 + r.nextDouble() * 2.5
        val vx = s.dirX * speed + r.s() * 0.5
        val vy = -0.8 - r.nextDouble() * 0.9
        val vz = s.dirZ * speed + r.s() * 0.5
        val n = 14 + r.nextInt(12)
        val pts = (0..n).map { i -> doubleArrayOf(hx + vx * i, hy + vy * i, hz + vz * i) }
        // mostly white-blue, some green, a few orange
        val tint = r.nextInt(10)
        val (cr, cg, cb) = when { tint < 6 -> Triple(0.85f, 0.92f, 1f); tint < 8 -> Triple(0.6f, 1f, 0.75f); else -> Triple(1f, 0.75f, 0.45f) }
        streaks += Streak(pts, n + 8, if (fireball) 0.9 else 0.35 + r.nextDouble() * 0.2, cr, cg, cb, true)
        if (fireball) {
            // its glowing train hangs in the sky for a moment, and it breaks up at the end
            for (q in pts.indices step 2) puff(pts[q][0], pts[q][1], pts[q][2], 0.0, 0.0, 0.0, 40 + q * 2, 1.4, 2.6, (cr * 255).toInt() shl 16 or ((cg * 255).toInt() shl 8) or (cb * 255).toInt(), 0x4060FF, 0.35f, true, drag = 1.0)
            val e = pts.last()
            repeat(14) { puff(e[0], e[1], e[2], vx * 0.3 + r.s() * 0.4, vy * 0.3 + r.s() * 0.4, vz * 0.3 + r.s() * 0.4, 16 + r.nextInt(10), 0.7, 0.2, 0xFFFFFF, 0xFF9040, 1f, true, drag = 0.93) }
        }
    }

    /** Ground heights already looked up (by column), forgotten now and then. */
    private val grounds = HashMap<Long, Int>()
    private var groundsAt = 0L

    /**
     * The ground under a spot, below any tree canopy. (A client only gets the heights that count leaves, so it looks
     * down through leaves and trunks itself: with the others, it would get the bottom of the world.)
     */
    internal fun groundY(x: Double, z: Double): Double {
        val level = Minecraft.getInstance().level ?: return 64.0
        if (level.gameTime - groundsAt > 100) { grounds.clear(); groundsAt = level.gameTime }
        val bx = kotlin.math.floor(x).toInt(); val bz = kotlin.math.floor(z).toInt()
        val key = BlockPos.asLong(bx, 0, bz)
        grounds[key]?.let { return it.toDouble() }
        var y = level.getHeight(net.minecraft.world.level.levelgen.Heightmap.Types.MOTION_BLOCKING, bx, bz)
        val pos = BlockPos.MutableBlockPos(bx, y - 1, bz)
        var steps = 0
        while (steps++ < 48 && y > level.minBuildHeight) {
            pos.setY(y - 1)
            val st = level.getBlockState(pos)
            val through = st.isAir || st.`is`(net.minecraft.tags.BlockTags.LEAVES) || st.`is`(net.minecraft.tags.BlockTags.LOGS) ||
                st.canBeReplaced() && st.fluidState.isEmpty
            if (!through) break
            y--
        }
        // (an unloaded column: the player's own height, rather than the bottom of the world)
        if (y <= level.minBuildHeight + 1) y = Minecraft.getInstance().player?.blockY ?: 64
        grounds[key] = y
        return y.toDouble()
    }

    // the sandstorm: a wall of sand rolling across the desert, dust filling the sky over it, and sand streaming past you
    // inside it. Returns how thick the air is where you stand.
    private fun sandTick(sd: SandFx, now: Long, r: RandomSource): Double {
        val p = Minecraft.getInstance().player ?: return 0.0
        val age = (now - sd.start).toDouble()
        if (age < 0) return 0.0
        val px = -sd.dz; val pz = sd.dx
        // where the front has got to (along the wind, from the centre), and the back once it's over
        val travel = 20.0 * 22
        val front = -sd.ext * 1.15 + (age / travel) * sd.ext * 2.5
        val back = if (now > sd.end) -sd.ext * 1.15 + ((now - sd.end) / travel) * sd.ext * 2.5 else -1e9
        fun covered(x: Double, z: Double): Boolean {
            val u = (x - sd.cx) * sd.dx + (z - sd.cz) * sd.dz
            val v = (x - sd.cx) * px + (z - sd.cz) * pz
            return u < front && u > back && hypot2(u / 1.05, v) < sd.ext * 1.15
        }
        val wind = 0.9
        // the wall, while it crosses
        if (front < sd.ext * 1.3 && now <= sd.end) repeat(7) {
            val v = r.s() * sd.ext * 1.1
            val x = sd.cx + sd.dx * front + px * v
            val z = sd.cz + sd.dz * front + pz * v
            if (hypot2(front / 1.05, v) > sd.ext * 1.2) return@repeat
            val g = groundY(x, z)
            puff(x, g + r.nextDouble() * 18, z, sd.dx * 0.22 + r.s() * 0.04, 0.02 + r.nextDouble() * 0.03, sd.dz * 0.22 + r.s() * 0.04,
                90 + r.nextInt(50), 3.5, 8.0 + r.nextDouble() * 4, 0xD2B07A, 0xB48E58, 0.55f, false, drag = 0.995, bound = sd.area)
        }
        // the dust over all of it (what you see from outside), thickening, and running on ahead of the wall
        if (now <= sd.end) repeat(5) {
            val u = r.s() * sd.ext; val v = r.s() * sd.ext
            val x = sd.cx + sd.dx * u + px * v; val z = sd.cz + sd.dz * u + pz * v
            val uu = (x - sd.cx) * sd.dx + (z - sd.cz) * sd.dz
            if (uu > front + sd.ext * 0.5 || hypot2(uu, v) > sd.ext * 1.1) return@repeat
            val g = groundY(x, z)
            puff(x, g + 2 + r.nextDouble() * 14, z, sd.dx * wind * 0.3, 0.0, sd.dz * wind * 0.3, 110 + r.nextInt(50), 5.5, 11.0, 0xC9A46E, 0xAF8A57, 0.38f, false, drag = 1.0, bound = sd.area)
        }
        val inside = covered(p.x, p.z) && sd.desert(p.x, p.z) && p.y < groundY(p.x, p.z) + 40
        if (!inside) return 0.0
        // around you: billows of sand streaming past, and grains whipping by
        repeat(9) {
            val d = 4 + r.nextDouble() * 22
            val a = r.nextDouble() * 6.283
            val x = p.x + cos(a) * d - sd.dx * 14; val z = p.z + sin(a) * d - sd.dz * 14
            puff(x, p.y - 1.5 + r.nextDouble() * 6, z, sd.dx * (0.7 + r.nextDouble() * 0.4), r.s() * 0.04, sd.dz * (0.7 + r.nextDouble() * 0.4),
                40 + r.nextInt(25), 0.8, 2.4, 0xD8B880, 0xBC9660, 0.3f, false, drag = 1.0, bound = sd.area)
        }
        repeat(26) {
            val x = p.x + r.s() * 14 - sd.dx * 10; val z = p.z + r.s() * 14 - sd.dz * 10
            puff(x, p.y - 1 + r.nextDouble() * 4.5, z, sd.dx * (1.4 + r.nextDouble()), r.s() * 0.06, sd.dz * (1.4 + r.nextDouble()),
                20 + r.nextInt(14), 0.07, 0.06, 0xE2C28C, 0xC9A46E, 0.9f, false, drag = 1.0, drop = true, bound = sd.area)
        }
        // thick for a while once the front has passed you, thinning as the back comes
        return 1.0
    }

    internal fun hypot2(a: Double, b: Double) = sqrt(a * a + b * b)

    // a geyser: the ground bubbles and steams, then a column of water shoots up, falls back as spray, and steam rolls off
    private fun geyserTick(g: GeyserFx, now: Long, r: RandomSource) {
        val a = now - g.start
        if (a < 0) return
        if (a < g.pre) {
            val k = a.toDouble() / g.pre
            repeat(1 + (k * 3).toInt()) {
                puff(g.x + r.s() * 0.8, g.y, g.z + r.s() * 0.8, r.s() * 0.02, 0.06 + r.nextDouble() * 0.06, r.s() * 0.02, 60 + r.nextInt(40), 0.8, 3.5, 0xF2F4F6, 0xD8DCE0, 0.45f, false, drag = 0.97)
            }
            // the pool bubbling up
            repeat((k * 6).toInt()) {
                puff(g.x + r.s() * 0.7, g.y, g.z + r.s() * 0.7, r.s() * 0.05, 0.15 + r.nextDouble() * 0.25 * k, r.s() * 0.05, 12 + r.nextInt(8), 0.18, 0.12, 0xF0FAFF, 0xB8E0FF, 0.85f, false, gravity = 0.05, drop = true)
            }
            return
        }
        val b = a - g.pre
        if (b < g.dur) {
            val strength = min(1.0, b / 10.0) * min(1.0, (g.dur - b) / 35.0)
            val v = sqrt(2 * 0.06 * g.h * strength.coerceAtLeast(0.15))
            // the water: a dense jet, spreading as it rises and raining back down round the vent
            repeat((34 * strength).toInt() + 2) {
                puff(g.x + r.s() * 0.35, g.y + r.nextDouble() * 0.5, g.z + r.s() * 0.35, r.s() * 0.07, v * (0.82 + r.nextDouble() * 0.22), r.s() * 0.07,
                    (2 * v / 0.06).toInt() + 6 + r.nextInt(10), 0.38 + r.nextDouble() * 0.3, 0.2, 0xFFFFFF, 0x9CCBFF, 0.85f, false, gravity = 0.06, drag = 0.995, drop = true)
            }
            // spray blown off the column
            repeat((8 * strength).toInt()) {
                val y = g.y + r.nextDouble() * g.h * strength
                puff(g.x + r.s() * 0.6, y, g.z + r.s() * 0.6, r.s() * 0.25, r.nextDouble() * 0.15, r.s() * 0.25, 25 + r.nextInt(20), 0.25, 0.12, 0xF6FBFF, 0xB0D8FF, 0.7f, false, gravity = 0.03, drop = true)
            }
            // steam: billowing off the top and rolling out at the foot
            repeat((4 * strength).toInt() + 1) {
                puff(g.x + r.s() * 1.5, g.y + g.h * strength * (0.6 + r.nextDouble() * 0.45), g.z + r.s() * 1.5, r.s() * 0.06, 0.05 + r.nextDouble() * 0.08, r.s() * 0.06,
                    90 + r.nextInt(70), 3.0, 11.0, 0xFFFFFF, 0xE2E6EA, 0.5f, false, drag = 0.98)
            }
            repeat(2) {
                val an = r.nextDouble() * 6.283
                puff(g.x + cos(an), g.y + 0.3, g.z + sin(an), cos(an) * 0.12, 0.02, sin(an) * 0.12, 70 + r.nextInt(40), 1.6, 6.0, 0xF4F6F8, 0xD6DADE, 0.45f, false, drag = 0.97)
            }
            return
        }
        // it dies down to a steaming pool
        if (b < g.dur + 180 && r.nextInt(2) == 0) puff(g.x + r.s() * 0.8, g.y, g.z + r.s() * 0.8, 0.0, 0.07, 0.0, 70, 1.0, 4.0, 0xF2F4F6, 0xD8DCE0, 0.4f, false)
    }

    // the thunderstorm: a dark, churning cloud over the power plant, lit from inside by flashes
    private fun stormTick(st: StormFx, now: Long, r: RandomSource) {
        val age = now - st.start
        if (age < 0) return
        val building = now <= st.end
        if (building) repeat(if (age < 120) 6 else 3) {
            val a = r.nextDouble() * 6.283
            val d = sqrt(r.nextDouble()) * st.ext * 0.85
            val x = st.cx + cos(a) * d; val z = st.cz + sin(a) * d
            // slowly turning round the middle
            puff(x, st.y + r.s() * 3 + (if (r.nextInt(3) == 0) 6.0 else 0.0), z, -sin(a) * 0.05, 0.0, cos(a) * 0.05,
                260 + r.nextInt(160), 13.0, 22.0 + r.nextDouble() * 8, 0x2B2D35, 0x3A3D47, 0.78f, false, drag = 1.0)
        }
        if (building && now >= st.nextFlash) {
            st.nextFlash = now + 12 + r.nextInt(40)
            val a = r.nextDouble() * 6.283; val d = r.nextDouble() * st.ext * 0.7
            puff(st.cx + cos(a) * d, st.y + 2, st.cz + sin(a) * d, 0.0, 0.0, 0.0, 6, 26.0, 32.0, 0xB8C8FF, 0x7088FF, 0.55f, true)
        }
    }

    /** A jagged line from [a] to [b]: [n] pieces, wandering [amp] at most (least at the ends). */
    internal fun jag(a: DoubleArray, b: DoubleArray, n: Int, amp: Double, r: RandomSource): List<DoubleArray> = (0..n).map { i ->
        val f = i.toDouble() / n
        val w = if (i == 0 || i == n) 0.0 else amp * sin(f * Math.PI).pow(0.6)
        doubleArrayOf(a[0] + (b[0] - a[0]) * f + r.s() * w, a[1] + (b[1] - a[1]) * f + r.s() * w * 0.5, a[2] + (b[2] - a[2]) * f + r.s() * w)
    }

    private fun strike(x: Double, y: Double, z: Double, cloud: Double) {
        val r = Minecraft.getInstance().level?.random ?: return
        val top = doubleArrayOf(x + r.s() * 7, cloud, z + r.s() * 7)
        val main = jag(top, doubleArrayOf(x, y, z), 16, 3.2, r)
        // the bolt: a white core, a blue glow round it, and branches forking off
        streaks += Streak(main, 9, 0.32, 1f, 1f, 1f, false)
        streaks += Streak(main, 9, 1.6, 0.55f, 0.65f, 1f, false)
        repeat(2 + r.nextInt(3)) {
            val from = main[2 + r.nextInt(main.size - 6)]
            val to = doubleArrayOf(from[0] + r.s() * 9, from[1] - 5 - r.nextDouble() * 9, from[2] + r.s() * 9)
            val br = jag(from, to, 7, 1.8, r)
            streaks += Streak(br, 7, 0.18, 0.9f, 0.92f, 1f, false)
            streaks += Streak(br, 7, 0.8, 0.5f, 0.6f, 1f, false)
        }
        // the flash where it hits, sparks off the rod, and the cloud lit up above
        puff(x, y, z, 0.0, 0.0, 0.0, 6, 9.0, 12.0, 0xFFFFFF, 0xC0D0FF, 1f, true)
        puff(top[0], cloud + 2, top[2], 0.0, 0.0, 0.0, 7, 30.0, 34.0, 0xC8D4FF, 0x8090FF, 0.6f, true)
        repeat(28) { puff(x, y, z, r.s() * 0.35, 0.1 + r.nextDouble() * 0.4, r.s() * 0.35, 12 + r.nextInt(14), 0.28, 0.1, 0xFFFFC0, 0x90B0FF, 1f, true, gravity = 0.04, drag = 0.95) }
    }

    // electricity crackling along the cables from one pylon to the next
    private fun arcsTick(r: RandomSource) {
        val it = arcs.iterator()
        while (it.hasNext()) {
            val a = it.next()
            if (--a.left < 0) { it.remove(); continue }
            if (r.nextInt(3) == 0) continue
            val pts = jag(a.a, a.b, 12, 0.9, r)
            streaks += Streak(pts, 2, 0.12, 0.9f, 0.95f, 1f, false)
            streaks += Streak(pts, 2, 0.55, 0.45f, 0.6f, 1f, false)
            val m = pts[r.nextInt(pts.size)]
            puff(m[0], m[1], m[2], r.s() * 0.2, r.s() * 0.2, r.s() * 0.2, 8, 0.2, 0.08, 0xFFFFD0, 0x80A0FF, 1f, true, gravity = 0.03)
        }
    }

    /**
     * Fireflies all over the habitat: in loose little groups spread through it (a few flies to each), so wherever you
     * walk in it there are some.
     */
    private fun scatterFireflies(f: FlyFx) {
        fireflies.clear()
        val r = java.util.Random(f.seed)
        val a = f.area
        val cells = ArrayList<Int>()
        for (j in 0 until a.mn) for (i in 0 until a.mn) if (a.has(i, j)) cells += j * a.mn + i
        if (cells.isEmpty()) return
        // about a group to every 120 square blocks, 3 to 8 flies each, at most 1800 in all
        val groups = (cells.size * a.mc * a.mc / 120).coerceIn(10, 320)
        repeat(groups) {
            if (fireflies.size >= 1800) return@repeat
            val c = cells[r.nextInt(cells.size)]
            val gx = a.mx + (c % a.mn + r.nextDouble()) * a.mc
            val gz = a.mz + (c / a.mn + r.nextDouble()) * a.mc
            repeat(3 + r.nextInt(6)) {
                val x = gx + r.nextGaussian() * 2.5; val z = gz + r.nextGaussian() * 2.5
                if (!a.contains(x, z)) return@repeat
                fireflies += Firefly(x, z, r.nextDouble() * 6.283, 40.0 + r.nextDouble() * 70,
                    0.011 + r.nextDouble() * 0.012, 0.017 + r.nextDouble() * 0.015, 0.009 + r.nextDouble() * 0.012, 1.2 + r.nextDouble() * 2.2)
            }
        }
    }

    /** Works out the heights of fireflies coming near you, a few a tick. */
    private fun firefliesTick(now: Long, r: RandomSource) {
        val p = Minecraft.getInstance().player ?: return
        if (flies.isEmpty()) { fireflies.clear(); return }
        var budget = 60
        for (fl in fireflies) {
            if (!fl.hy.isNaN()) continue
            val dx = fl.hx - p.x; val dz = fl.hz - p.z
            if (dx * dx + dz * dz > 110.0 * 110.0) continue
            fl.hy = groundY(fl.hx, fl.hz) + 1.2 + (fl.phase % 1.0) * 3.2
            if (--budget <= 0) break
        }
    }

    // ------------------------------------------------------------------ drawing

    internal val GLOW: ResourceLocation = ResourceLocation.fromNamespaceAndPath(CobblemonSanctuary.MOD_ID, "dynamic/fx_glow")
    internal val SMOKE: ResourceLocation = ResourceLocation.fromNamespaceAndPath(CobblemonSanctuary.MOD_ID, "dynamic/fx_smoke")
    internal val RING: ResourceLocation = ResourceLocation.fromNamespaceAndPath(CobblemonSanctuary.MOD_ID, "dynamic/fx_ring")
    private var textures = false

    private fun makeTextures() {
        if (textures) return
        textures = true
        fun reg(id: ResourceLocation, f: (Double, Double) -> Double) = makeTexture(id, f)
        // a soft glow: bright in the middle, fading smoothly to nothing
        reg(GLOW) { u, v -> val d = sqrt(u * u + v * v); if (d >= 1) 0.0 else exp(-d * d * 4.5) * (1 - d) * 1.15 }
        // a puff of smoke: soft and lumpy
        val rnd = java.util.Random(7)
        val bumps = (0 until 9).map { doubleArrayOf(rnd.nextGaussian() * 0.35, rnd.nextGaussian() * 0.35, 0.25 + rnd.nextDouble() * 0.3) }
        reg(SMOKE) { u, v ->
            var a = 0.0
            for (b in bumps) { val dx = u - b[0]; val dy = v - b[1]; a += exp(-(dx * dx + dy * dy) / (b[2] * b[2])) * 0.55 }
            val d = sqrt(u * u + v * v)
            a * (1 - d).coerceIn(0.0, 1.0).pow(0.6)
        }
        // a thin bright ring
        reg(RING) { u, v -> val d = sqrt(u * u + v * v); exp(-((d - 0.86) / 0.07).pow(2)) * (if (d < 0.86) 0.6 + 0.4 * d else 1.0) }
        ShowsFx.makeTextures()
    }

    /** A 64x64 white texture whose see-through-ness is [f] over -1..1 both ways, made and registered as [id]. */
    internal fun makeTexture(id: ResourceLocation, f: (Double, Double) -> Double) {
        val tm = Minecraft.getInstance().textureManager
        run {
            val n = 64
            val img = NativeImage(n, n, true)
            for (y in 0 until n) for (x in 0 until n) {
                val u = (x + 0.5) / n * 2 - 1; val v = (y + 0.5) / n * 2 - 1
                val a = (f(u, v).coerceIn(0.0, 1.0) * 255).toInt()
                img.setPixelRGBA(x, y, (a shl 24) or 0xFFFFFF)
            }
            val t = DynamicTexture(img)
            tm.register(id, t)
            t.setFilter(true, false)
        }
    }

    /** Draws everything going on. [camera] is the game's camera, [pt] the part of a tick since the last. */
    fun render(camera: Camera, pt: Float) {
        if (broken) return
        if (auroras.isEmpty() && sprites.isEmpty() && streaks.isEmpty() && rings.isEmpty() && meteors.isEmpty() && bombs.isEmpty() &&
            fireflies.isEmpty() && geysers.isEmpty() && haze < 0.005 && !ShowsFx.active()) return
        val level = Minecraft.getInstance().level ?: return
        if (level.dimension() != SanctuaryDimension.KEY) return
        try {
            makeTextures()
            val cam = camera.position
            val stack = RenderSystem.getModelViewStack()
            stack.pushMatrix()
            stack.identity()
            stack.rotate(camera.rotation().conjugate(Quaternionf()))
            RenderSystem.applyModelViewMatrix()
            val time = level.gameTime + pt.toDouble()
            // the rocks themselves first (solid blocks), then the light and smoke round them
            try { drawRocks(cam.x, cam.y, cam.z, time, pt) } catch (e: Throwable) { stack.popMatrix(); RenderSystem.applyModelViewMatrix(); throw e }
            RenderSystem.enableBlend()
            RenderSystem.enableDepthTest()
            RenderSystem.depthMask(false)
            RenderSystem.disableCull()
            try {
                drawAuroras(cam.x, cam.y, cam.z, time)
                drawSmoke(camera, cam.x, cam.y, cam.z, pt)
                drawDrops(camera, cam.x, cam.y, cam.z, pt)
                ShowsFx.drawNormal(camera, cam.x, cam.y, cam.z, pt, time)
                drawGlows(camera, cam.x, cam.y, cam.z, pt, time)
                ShowsFx.drawAdditive(camera, cam.x, cam.y, cam.z, pt, time)
                drawStreaks(cam.x, cam.y, cam.z, pt)
                drawRings(cam.x, cam.y, cam.z, pt)
                drawFireflies(camera, cam.x, cam.y, cam.z, pt, time)
                drawHaze(camera, pt)
            } finally {
                RenderSystem.depthMask(true)
                RenderSystem.enableCull()
                RenderSystem.defaultBlendFunc()
                RenderSystem.disableBlend()
                stack.popMatrix()
                RenderSystem.applyModelViewMatrix()
            }
        } catch (e: Throwable) {
            broken = true
            CobblemonSanctuary.LOGGER.error("Sanctuary: couldn't draw the event effects; they're off until the game restarts", e)
        }
    }

    /** The meteor's rock and the lava bombs, tumbling, exactly where their fire is. */
    private fun drawRocks(cx: Double, cy: Double, cz: Double, time: Double, pt: Float) {
        if (meteors.isEmpty() && bombs.isEmpty() && !ShowsFx.hasRocks()) return
        val mc = Minecraft.getInstance()
        val buffers = mc.renderBuffers().bufferSource()
        val pose = com.mojang.blaze3d.vertex.PoseStack()
        val meteorite = com.rickygamer28.sanctuary.registry.ModContent.METEORITE.get().defaultBlockState()
        val magma = net.minecraft.world.level.block.Blocks.MAGMA_BLOCK.defaultBlockState()
        fun rock(x: Double, y: Double, z: Double, size: Float, turn: Double, state: net.minecraft.world.level.block.state.BlockState) {
            pose.pushPose()
            pose.translate(x - cx, y - cy, z - cz)
            pose.mulPose(com.mojang.math.Axis.YP.rotationDegrees((turn * 9).toFloat()))
            pose.mulPose(com.mojang.math.Axis.XP.rotationDegrees((turn * 6).toFloat()))
            pose.scale(size, size, size)
            pose.translate(-0.5, -0.5, -0.5)
            mc.blockRenderer.renderSingleBlock(state, pose, buffers, net.minecraft.client.renderer.LightTexture.FULL_BRIGHT, net.minecraft.client.renderer.texture.OverlayTexture.NO_OVERLAY)
            pose.popPose()
        }
        for (m in meteors) {
            val t = time - m.start
            if (t < 0 || t > m.ticks) continue
            val h = meteorPos(m, t)
            rock(h[0], h[1], h[2], 1.6f, t, meteorite)
        }
        for (b in bombs) {
            rock(b.px + (b.x - b.px) * pt, b.py + (b.y - b.py) * pt, b.pz + (b.z - b.pz) * pt, (0.5 + b.scale * 0.6).toFloat(), b.age + pt + b.spin, magma)
        }
        ShowsFx.rocks(time) { x, y, z, size, turn, state -> rock(x, y, z, size, turn, state) }
        buffers.endBatch()
    }

    internal fun additive() = RenderSystem.blendFunc(GlStateManager.SourceFactor.SRC_ALPHA, GlStateManager.DestFactor.ONE)
    internal fun normal() = RenderSystem.blendFuncSeparate(GlStateManager.SourceFactor.SRC_ALPHA, GlStateManager.DestFactor.ONE_MINUS_SRC_ALPHA, GlStateManager.SourceFactor.ONE, GlStateManager.DestFactor.ONE_MINUS_SRC_ALPHA)

    internal fun colorBuffer(): BufferBuilder {
        RenderSystem.setShader { GameRenderer.getPositionColorShader() }
        return Tesselator.getInstance().begin(VertexFormat.Mode.QUADS, DefaultVertexFormat.POSITION_COLOR)
    }

    internal fun texBuffer(tex: ResourceLocation): BufferBuilder {
        RenderSystem.setShader { GameRenderer.getPositionTexColorShader() }
        RenderSystem.setShaderTexture(0, tex)
        return Tesselator.getInstance().begin(VertexFormat.Mode.QUADS, DefaultVertexFormat.POSITION_TEX_COLOR)
    }

    internal fun draw(b: BufferBuilder) { b.build()?.let { BufferUploader.drawWithShader(it) } }

    // ---- the aurora: tall, folded curtains of light, green at the foot with bright rays, fading to violet above

    private fun hash(i: Long): Double { var x = i * 0x9E3779B97F4A7C15uL.toLong(); x = x xor (x ushr 31); x *= 0xBF58476D1CE4E5B9uL.toLong(); x = x xor (x ushr 29); return (x and 0xFFFFFF) / 16777215.0 }

    private fun drawAuroras(cx: Double, cy: Double, cz: Double, time: Double) {
        if (auroras.isEmpty()) return
        additive()
        val b = colorBuffer()
        var any = false
        val sec = time / 20.0
        for (a in auroras) {
            // fades in over 15 seconds, out over 12
            val fade = (((time - a.start) / 300.0).coerceIn(0.0, 1.0) * ((a.end + 240 - time) / 240.0).coerceIn(0.0, 1.0)).let { it * it * (3 - 2 * it) }
            if (fade <= 0.001) continue
            val ca = cos(a.angle); val sa = sin(a.angle)
            val curtains = 4
            for (c in 0 until curtains) {
                val h0 = hash(a.seed + c * 101)
                val h1 = hash(a.seed + c * 211)
                val h2 = hash(a.seed + c * 307)
                // each curtain runs across the habitat, side by side, at its own height
                val off = ((c + 0.5) / curtains - 0.5) * a.ext * 1.1 + (h0 - 0.5) * a.ext * 0.2
                val len = a.ext * (1.5 + h1 * 0.6)
                val baseY = a.y + h2 * 22 + c * 5
                val height = 34.0 + h1 * 26
                val seg = 140
                var prev: DoubleArray? = null
                for (i in 0..seg) {
                    val u = i.toDouble() / seg
                    val along = (u - 0.5) * len
                    // the curtain folds: slow big waves and quicker small ones, both drifting
                    val fold = sin(u * 6.2 + sec * 0.23 + h0 * 9) * a.ext * 0.16 + sin(u * 17.0 - sec * 0.55 + h2 * 7) * a.ext * 0.045 + sin(u * 41.0 + sec * 1.1) * 1.2
                    val lx = along; val lz = off + fold
                    val x = a.cx + lx * ca - lz * sa
                    val z = a.cz + lx * sa + lz * ca
                    val y = baseY + sin(u * 4.0 + h1 * 5 + sec * 0.1) * 7
                    // bright rays running up the curtain, shimmering
                    val rays = 0.35 + 0.65 * (0.5 + 0.5 * sin(u * 190 + sec * 1.7 + h0 * 50)).pow(3) * (0.6 + 0.4 * sin(u * 57 - sec * 0.9))
                    val ends = sin(u * Math.PI).pow(0.7)
                    val surge = 0.75 + 0.25 * sin(sec * 0.31 + u * 5 + c)
                    val hgt = height * (0.75 + 0.35 * sin(u * 9 + sec * 0.4 + h2 * 4))
                    val cur = doubleArrayOf(x, y, z, (rays * ends * surge * fade), hgt)
                    val p = prev
                    if (p != null) { curtain(b, p, cur, cx, cy, cz); any = true }
                    prev = cur
                }
            }
        }
        if (any) draw(b) else b.build()?.close()
    }

    /** One slice of a curtain between two columns: rows from the bright foot up to the faint top. */
    private fun curtain(b: BufferBuilder, p: DoubleArray, q: DoubleArray, cx: Double, cy: Double, cz: Double) {
        // (height fraction, red, green, blue, brightness)
        val rows = AURORA_ROWS
        for (k in 0 until rows.size - 1) {
            val r0 = rows[k]; val r1 = rows[k + 1]
            val ax = (p[0] - cx).toFloat(); val az = (p[2] - cz).toFloat()
            val bx = (q[0] - cx).toFloat(); val bz = (q[2] - cz).toFloat()
            val ay0 = (p[1] + p[4] * r0[0] - cy).toFloat(); val ay1 = (p[1] + p[4] * r1[0] - cy).toFloat()
            val by0 = (q[1] + q[4] * r0[0] - cy).toFloat(); val by1 = (q[1] + q[4] * r1[0] - cy).toFloat()
            val ia = p[3].toFloat(); val ib = q[3].toFloat()
            b.addVertex(ax, ay0, az).setColor(r0[1], r0[2], r0[3], (r0[4] * ia).coerceIn(0f, 1f))
            b.addVertex(bx, by0, bz).setColor(r0[1], r0[2], r0[3], (r0[4] * ib).coerceIn(0f, 1f))
            b.addVertex(bx, by1, bz).setColor(r1[1], r1[2], r1[3], (r1[4] * ib).coerceIn(0f, 1f))
            b.addVertex(ax, ay1, az).setColor(r1[1], r1[2], r1[3], (r1[4] * ia).coerceIn(0f, 1f))
        }
    }

    private val AURORA_ROWS = arrayOf(
        floatArrayOf(0.00f, 0.55f, 1.00f, 0.75f, 0.00f),
        floatArrayOf(0.025f, 0.75f, 1.00f, 0.85f, 0.95f),
        floatArrayOf(0.07f, 0.30f, 1.00f, 0.55f, 0.80f),
        floatArrayOf(0.22f, 0.18f, 0.95f, 0.50f, 0.50f),
        floatArrayOf(0.45f, 0.15f, 0.75f, 0.70f, 0.26f),
        floatArrayOf(0.70f, 0.45f, 0.30f, 0.95f, 0.13f),
        floatArrayOf(1.00f, 0.75f, 0.25f, 0.85f, 0.00f),
    )

    // ---- sprites

    internal fun billboard(b: BufferBuilder, camera: Camera, x: Float, y: Float, z: Float, size: Float, spin: Float, r: Float, g: Float, bl: Float, a: Float) {
        val left = Vector3f(camera.leftVector).mul(size)
        val up = Vector3f(camera.upVector).mul(size)
        if (spin != 0f) {
            val c = cos(spin); val s = sin(spin)
            val l2 = Vector3f(left).mul(c).add(Vector3f(up).mul(s))
            val u2 = Vector3f(up).mul(c).sub(Vector3f(left).mul(s))
            left.set(l2); up.set(u2)
        }
        b.addVertex(x - left.x - up.x, y - left.y - up.y, z - left.z - up.z).setUv(0f, 1f).setColor(r, g, bl, a)
        b.addVertex(x + left.x - up.x, y + left.y - up.y, z + left.z - up.z).setUv(1f, 1f).setColor(r, g, bl, a)
        b.addVertex(x + left.x + up.x, y + left.y + up.y, z + left.z + up.z).setUv(1f, 0f).setColor(r, g, bl, a)
        b.addVertex(x - left.x + up.x, y - left.y + up.y, z - left.z + up.z).setUv(0f, 0f).setColor(r, g, bl, a)
    }

    private fun spriteDraw(b: BufferBuilder, camera: Camera, p: Sprite, cx: Double, cy: Double, cz: Double, pt: Float) {
        val f = ((p.age + pt) / p.life).coerceIn(0f, 1f)
        val x = (p.px + (p.x - p.px) * pt - cx).toFloat()
        val y = (p.py + (p.y - p.py) * pt - cy).toFloat()
        val z = (p.pz + (p.z - p.pz) * pt - cz).toFloat()
        if (x * x + y * y + z * z > 600f * 600f) return
        val size = (p.size0 + (p.size1 - p.size0) * f).toFloat()
        // glows fade out; smoke fades in quickly, then out slowly
        val a = if (p.glow) p.alpha * (1 - f) * (1 - f * 0.3f) else if (p.drop) p.alpha * min(1f, f * 10) * (1 - f * f) else p.alpha * min(1f, f * 8) * (1 - f).pow(1.4f)
        if (a <= 0.003f) return
        val r = p.r0 + (p.r1 - p.r0) * f; val g = p.g0 + (p.g1 - p.g0) * f; val bl = p.b0 + (p.b1 - p.b0) * f
        billboard(b, camera, x, y, z, size, if (p.glow || p.drop) 0f else (p.spin + f * 0.8).toFloat(), r, g, bl, a)
    }

    private fun drawSmoke(camera: Camera, cx: Double, cy: Double, cz: Double, pt: Float) {
        if (sprites.none { !it.glow && !it.drop }) return
        normal()
        val b = texBuffer(SMOKE)
        // farthest first, so nearer puffs cover the farther ones
        val list = sprites.filter { !it.glow && !it.drop }.sortedByDescending { (it.x - cx) * (it.x - cx) + (it.y - cy) * (it.y - cy) + (it.z - cz) * (it.z - cz) }
        for (p in list) spriteDraw(b, camera, p, cx, cy, cz, pt)
        draw(b)
    }

    private fun drawDrops(camera: Camera, cx: Double, cy: Double, cz: Double, pt: Float) {
        if (sprites.none { it.drop }) return
        normal()
        val b = texBuffer(GLOW)
        for (p in sprites) if (p.drop) spriteDraw(b, camera, p, cx, cy, cz, pt)
        draw(b)
    }

    private fun drawFireflies(camera: Camera, cx: Double, cy: Double, cz: Double, pt: Float, time: Double) {
        if (fireflies.isEmpty()) return
        val f = flies.firstOrNull() ?: return
        additive()
        val b = texBuffer(GLOW)
        val fade = (((time - f.start) / 200.0).coerceIn(0.0, 1.0) * ((f.end + 200 - time) / 200.0).coerceIn(0.0, 1.0)).toFloat()
        // forest ones warm yellow-green, swamp ones a cool blue-green
        val (hr, hg, hb) = if (f.swamp) Triple(0.35f, 1f, 0.75f) else Triple(0.75f, 1f, 0.3f)
        val level = Minecraft.getInstance().level
        // (how light the sky is: by day a glow alone hardly shows, so they get a solid little body too)
        val day = level?.let { ((it.getSkyDarken(pt) - 0.2f) / 0.8f).coerceIn(0f, 1f) } ?: 0f
        fun on(fl: Firefly): Float {
            val blink = sin(fl.phase + time * 6.283 / fl.period).toFloat()
            return (blink.coerceAtLeast(0f)).pow(2f) * fade
        }
        // where it is right now: looping round its spot, and edging away from you if you come close
        fun at(fl: Firefly): FloatArray {
            var x = fl.hx + sin(time * fl.fx + fl.phase) * fl.reach + sin(time * fl.fx * 2.7 + fl.phase * 2) * 0.4
            var y = fl.hy + sin(time * fl.fy + fl.phase * 1.3) * 0.9
            var z = fl.hz + cos(time * fl.fz + fl.phase * 0.7) * fl.reach + cos(time * fl.fz * 3.1 + fl.phase) * 0.4
            val ox = x - cx; val oy = y - cy + 0.6; val oz = z - cz
            val d = sqrt(ox * ox + oy * oy + oz * oz)
            if (d < 3) { val k = (3 - d) / 3 * 1.6 / d.coerceAtLeast(0.3); x += ox * k; y += oy * k * 0.5; z += oz * k }
            return floatArrayOf((x - cx).toFloat(), (y - cy).toFloat(), (z - cz).toFloat())
        }
        fun near(fl: Firefly): Boolean {
            if (fl.hy.isNaN()) return false
            val dx = fl.hx - cx; val dz = fl.hz - cz
            return dx * dx + dz * dz < 100.0 * 100.0
        }
        for (fl in fireflies) {
            if (!near(fl)) continue
            val on = on(fl)
            if (on < 0.02f) continue
            val q = at(fl)
            billboard(b, camera, q[0], q[1], q[2], 0.8f, 0f, hr, hg, hb, 0.5f * on)
            billboard(b, camera, q[0], q[1], q[2], 0.2f, 0f, 1f, 1f, 0.75f, on)
        }
        draw(b)
        if (day > 0.05f) {
            normal()
            val d = texBuffer(GLOW)
            for (fl in fireflies) {
                if (!near(fl)) continue
                val on = on(fl)
                if (on < 0.02f) continue
                val q = at(fl)
                billboard(d, camera, q[0], q[1], q[2], 0.22f, 0f, 0.95f, 0.9f, 0.25f, on * day)
            }
            draw(d)
        }
    }

    /** Inside a sandstorm the air itself is thick with sand: a tint over everything. */
    private fun drawHaze(camera: Camera, pt: Float) {
        val h = (hazePrev + (haze - hazePrev) * pt).toFloat()
        if (h < 0.005f) return
        normal()
        RenderSystem.disableDepthTest()
        val b = colorBuffer()
        val look = Vector3f(camera.lookVector).mul(0.3f)
        val left = Vector3f(camera.leftVector).mul(2f)
        val up = Vector3f(camera.upVector).mul(2f)
        val a = 0.4f * h
        val (hr, hg, hb) = Triple(hazeColor[0], hazeColor[1], hazeColor[2])
        b.addVertex(look.x - left.x - up.x, look.y - left.y - up.y, look.z - left.z - up.z).setColor(hr, hg, hb, a)
        b.addVertex(look.x + left.x - up.x, look.y + left.y - up.y, look.z + left.z - up.z).setColor(hr, hg, hb, a)
        b.addVertex(look.x + left.x + up.x, look.y + left.y + up.y, look.z + left.z + up.z).setColor(hr * 1.07f, hg * 1.1f, hb * 1.12f, a * 0.8f)
        b.addVertex(look.x - left.x + up.x, look.y - left.y + up.y, look.z - left.z + up.z).setColor(hr * 1.07f, hg * 1.1f, hb * 1.12f, a * 0.8f)
        draw(b)
        RenderSystem.enableDepthTest()
    }

    private fun drawGlows(camera: Camera, cx: Double, cy: Double, cz: Double, pt: Float, time: Double) {
        if (sprites.none { it.glow } && meteors.isEmpty() && geysers.isEmpty()) return
        additive()
        val b = texBuffer(GLOW)
        for (p in sprites) if (p.glow) spriteDraw(b, camera, p, cx, cy, cz, pt)
        // the big meteor's head: a white-hot core in a flickering orange glow, and its tail of fire
        for (m in meteors) {
            val t = time - m.start
            if (t < 0 || t > m.ticks) continue
            val h = meteorPos(m, t)
            val x = (h[0] - cx).toFloat(); val y = (h[1] - cy).toFloat(); val z = (h[2] - cz).toFloat()
            val flick = (0.85 + 0.15 * sin(t * 2.7)).toFloat()
            billboard(b, camera, x, y, z, 16f * flick, 0f, 1f, 0.45f, 0.1f, 0.55f)
            billboard(b, camera, x, y, z, 7f, 0f, 1f, 0.8f, 0.4f, 0.9f)
            billboard(b, camera, x, y, z, 3f, 0f, 1f, 1f, 0.95f, 1f)
            val dx = (m.ex - m.sx) / m.ticks; val dy = (m.ey - m.sy) / m.ticks; val dz = (m.ez - m.sz) / m.ticks
            for (i in 1..22) {
                val k = i / 22f
                val back = min(t, i * 0.9)
                billboard(b, camera, (x - dx * back).toFloat(), (y - dy * back).toFloat(), (z - dz * back).toFloat(),
                    (5.5f * (1 - k) + 1f) * flick, 0f, 1f, 0.85f - 0.6f * k, 0.5f - 0.45f * k, 0.6f * (1 - k))
            }
        }
        // a geyser's column: bright where the water is thickest, pulsing
        for (g in geysers) {
            val since = time - g.start - g.pre
            if (since < 0 || since > g.dur) continue
            val strength = min(1.0, since / 10.0) * min(1.0, (g.dur - since) / 35.0)
            val top = g.h * strength * (0.92 + 0.08 * sin(time * 0.9))
            val steps = 14
            for (i in 0 until steps) {
                val k = i.toFloat() / steps
                val yy = g.y + top * k
                billboard(b, camera, (g.x - cx).toFloat(), (yy - cy).toFloat(), (g.z - cz).toFloat(), (1.1f - 0.5f * k), 0f, 0.85f, 0.93f, 1f, (0.32f * (1 - k * 0.7f) * strength).toFloat())
            }
        }
        draw(b)
    }

    private fun drawStreaks(cx: Double, cy: Double, cz: Double, pt: Float) {
        if (streaks.isEmpty()) return
        additive()
        val b = texBuffer(GLOW)
        var any = false
        for (s in streaks) {
            val f = ((s.age + pt) / s.life).coerceIn(0f, 1f)
            // a meteor's streak runs on through the sky and fades; lightning flickers out
            val shown = if (s.head) ((s.age + pt) / (s.life - 8).toFloat()).coerceIn(0f, 1f) else 1f
            val a = if (s.head) (1 - f).pow(0.6f) else (1 - f) * (if (s.age % 2 == 0) 1f else 0.55f)
            val last = max(1, (s.pts.size * shown).toInt().coerceAtMost(s.pts.size - 1))
            val tailLen = if (s.head) 9 else s.pts.size
            val first = max(0, last - tailLen)
            for (i in first until last) {
                val p = s.pts[i]; val q = s.pts[i + 1]
                val k0 = if (s.head) (i - first).toFloat() / (last - first) else 1f
                val k1 = if (s.head) (i + 1 - first).toFloat() / (last - first) else 1f
                ribbon(b, p, q, cx, cy, cz, s.width * k0, s.width * k1, s.r, s.g, s.b, a * k0, a * k1)
                any = true
            }
        }
        if (any) draw(b) else b.build()?.close()
    }

    /** A strip from [p] to [q] turned to face the camera, soft at its edges (the glow texture's middle row). */
    internal fun ribbon(b: BufferBuilder, p: DoubleArray, q: DoubleArray, cx: Double, cy: Double, cz: Double, w0: Double, w1: Double, r: Float, g: Float, bl: Float, a0: Float, a1: Float) {
        val px = p[0] - cx; val py = p[1] - cy; val pz = p[2] - cz
        val qx = q[0] - cx; val qy = q[1] - cy; val qz = q[2] - cz
        val dx = qx - px; val dy = qy - py; val dz = qz - pz
        // side = direction x (towards the camera)
        var sx = dy * pz - dz * py; var sy = dz * px - dx * pz; var sz = dx * py - dy * px
        val l = sqrt(sx * sx + sy * sy + sz * sz)
        if (l < 1e-6) return
        sx /= l; sy /= l; sz /= l
        b.addVertex((px - sx * w0).toFloat(), (py - sy * w0).toFloat(), (pz - sz * w0).toFloat()).setUv(0f, 0.5f).setColor(r, g, bl, a0)
        b.addVertex((px + sx * w0).toFloat(), (py + sy * w0).toFloat(), (pz + sz * w0).toFloat()).setUv(1f, 0.5f).setColor(r, g, bl, a0)
        b.addVertex((qx + sx * w1).toFloat(), (qy + sy * w1).toFloat(), (qz + sz * w1).toFloat()).setUv(1f, 0.5f).setColor(r, g, bl, a1)
        b.addVertex((qx - sx * w1).toFloat(), (qy - sy * w1).toFloat(), (qz - sz * w1).toFloat()).setUv(0f, 0.5f).setColor(r, g, bl, a1)
    }

    private fun drawRings(cx: Double, cy: Double, cz: Double, pt: Float) {
        if (rings.isEmpty()) return
        additive()
        val b = texBuffer(RING)
        for (r in rings) {
            val f = ((r.age + pt) / r.life).coerceIn(0f, 1f)
            val rad = (r.r1 * (1 - (1 - f).pow(2))).toFloat()
            val a = (1 - f) * 0.8f
            val x = (r.x - cx).toFloat(); val y = (r.y - cy).toFloat(); val z = (r.z - cz).toFloat()
            b.addVertex(x - rad, y, z - rad).setUv(0f, 0f).setColor(1f, 0.85f, 0.6f, a)
            b.addVertex(x + rad, y, z - rad).setUv(1f, 0f).setColor(1f, 0.85f, 0.6f, a)
            b.addVertex(x + rad, y, z + rad).setUv(1f, 1f).setColor(1f, 0.85f, 0.6f, a)
            b.addVertex(x - rad, y, z + rad).setUv(0f, 1f).setColor(1f, 0.85f, 0.6f, a)
        }
        draw(b)
    }
}
