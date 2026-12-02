package com.rickygamer28.sanctuary.client

import com.mojang.blaze3d.platform.NativeImage
import net.minecraft.client.Minecraft
import net.minecraft.client.renderer.texture.DynamicTexture
import net.minecraft.resources.ResourceLocation
import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sqrt

/**
 * The Region page's map, painted once into a picture (four pixels to each of the server's cells, smoothed between
 * them) whenever the region changes: each habitat in its colour with soft edges and a fine line between habitats,
 * hills lit from the top left with faint height lines, snow on the high tops, the lake and the rivers with a pale
 * shore, the routes as paths, caves faintly stippled and their mouths dark, and the valley's round edge.
 */
object RegionMapTexture {
    private const val SCALE = 4
    private val ID: ResourceLocation = ResourceLocation.fromNamespaceAndPath("cobblemon_sanctuary", "dynamic/region_map")
    private var texture: DynamicTexture? = null
    private var made = 0
    var side = 0
        private set

    /** The picture for this map (made again only when it changed), or null when there's no map. */
    fun get(map: ByteArray, heights: ByteArray, flags: ByteArray, colorOf: Map<Int, Int>): ResourceLocation? {
        val n = sqrt(map.size.toDouble()).toInt()
        if (n < 2 || map.size != n * n) return null
        var key = map.contentHashCode() * 31 + heights.contentHashCode()
        key = key * 31 + flags.contentHashCode()
        key = key * 31 + colorOf.hashCode()
        if (texture != null && key == made) return ID
        val size = n * SCALE
        val img = NativeImage(size, size, true)
        paint(img, n, map, heights, flags, colorOf)
        val tex = texture
        if (tex != null && side == size) {
            tex.setPixels(img)
            tex.upload()
        } else {
            tex?.let { Minecraft.getInstance().textureManager.release(ID) }
            val t = DynamicTexture(img)
            Minecraft.getInstance().textureManager.register(ID, t)
            texture = t
        }
        side = size
        made = key
        return ID
    }

    fun forget() {
        if (texture != null) Minecraft.getInstance().textureManager.release(ID)
        texture = null
        made = 0
    }

    private fun paint(img: NativeImage, n: Int, map: ByteArray, heights: ByteArray, flags: ByteArray, colorOf: Map<Int, Int>) {
        val size = n * SCALE
        fun zone(i: Int, j: Int) = map[j.coerceIn(0, n - 1) * n + i.coerceIn(0, n - 1)].toInt()
        fun flag(i: Int, j: Int) = flags[j.coerceIn(0, n - 1) * n + i.coerceIn(0, n - 1)].toInt() and 0xFF
        fun hgt(i: Int, j: Int) = if (heights.size == n * n) (heights[j.coerceIn(0, n - 1) * n + i.coerceIn(0, n - 1)].toInt() and 0xFF) - 40.0 else 0.0
        // (a cell's value at a point between cells: blended from the four around it)
        fun lerp(u: Double, v: Double, f: (Int, Int) -> Double): Double {
            val i0 = floor(u).toInt()
            val j0 = floor(v).toInt()
            val fu = u - i0
            val fv = v - j0
            return (f(i0, j0) * (1 - fu) + f(i0 + 1, j0) * fu) * (1 - fv) + (f(i0, j0 + 1) * (1 - fu) + f(i0 + 1, j0 + 1) * fu) * fv
        }
        // (and which habitat a point is in: the one with most weight among the four)
        fun zoneAt(u: Double, v: Double): Int {
            val i0 = floor(u).toInt()
            val j0 = floor(v).toInt()
            val fu = u - i0
            val fv = v - j0
            val w = doubleArrayOf((1 - fu) * (1 - fv), fu * (1 - fv), (1 - fu) * fv, fu * fv)
            val z = intArrayOf(zone(i0, j0), zone(i0 + 1, j0), zone(i0, j0 + 1), zone(i0 + 1, j0 + 1))
            var best = z[0]
            var bw = -1.0
            for (a in 0..3) {
                var t = 0.0
                for (b in 0..3) if (z[b] == z[a]) t += w[b]
                if (t > bw) { bw = t; best = z[a] }
            }
            return best
        }
        fun mask(bit: Int) = { i: Int, j: Int -> if (flag(i, j) and bit != 0) 1.0 else 0.0 }
        val water = mask(8)
        val route = mask(1)
        val cave = mask(4)
        val mouth = mask(16)
        val c0 = n / 2.0
        for (py in 0 until size) for (px in 0 until size) {
            val u = (px + 0.5) / SCALE - 0.5
            val v = (py + 0.5) / SCALE - 0.5
            // outside the valley: left clear
            val dc = sqrt((u + 0.5 - c0) * (u + 0.5 - c0) + (v + 0.5 - c0) * (v + 0.5 - c0))
            val z = zoneAt(u, v)
            if (z == 0 || dc > c0) { img.setPixelRGBA(px, py, 0); continue }
            val h = lerp(u, v, ::hgt)
            // the land
            var c = when (z) {
                1 -> 0x8DB86A
                else -> mix(colorOf[z] ?: 0xAAAAAA, 0x6E9A4E, 0.32f)
            }
            // a fine line between habitats
            val e = 0.32
            if (zoneAt(u + e, v) != z || zoneAt(u, v + e) != z || zoneAt(u - e, v) != z || zoneAt(u, v - e) != z) c = mix(c, 0x1E2618, 0.38f)
            // hills: lit from the top left, faint lines every six blocks up, snow on the tops
            val gx = lerp(u + 0.5, v, ::hgt) - lerp(u - 0.5, v, ::hgt)
            val gz = lerp(u, v + 0.5, ::hgt) - lerp(u, v - 0.5, ::hgt)
            val lit = (-(gx + gz) * 0.11).coerceIn(-0.55, 0.45)
            c = if (lit > 0) mix(c, 0xFFFFFF, lit.toFloat()) else mix(c, 0x10140C, (-lit).toFloat())
            if (h > 4) {
                val band = h / 6.0 - floor(h / 6.0)
                if (band < 0.09 && abs(gx) + abs(gz) > 0.25) c = mix(c, 0x23301A, 0.22f)
            }
            if (h > 30 && z != 6) c = mix(c, 0xF4F6FA, ((h - 30) / 14.0).coerceIn(0.0, 0.8).toFloat())
            // caves under it (a faint stipple) and their mouths
            if (lerp(u, v, cave) > 0.5 && (px + py) % 4 == 0) c = mix(c, 0x1A1410, 0.3f)
            if (lerp(u, v, mouth) > 0.45) c = mix(c, 0x2A221C, 0.85f)
            // routes: a sandy path with a darker edge
            val r = lerp(u, v, route)
            if (r > 0.42) c = mix(c, 0xDCC08A, 0.85f) else if (r > 0.27) c = mix(c, 0x6B5638, 0.45f)
            // water: deeper blue where deep, a pale line along the shore
            val w = lerp(u, v, water)
            if (w > 0.5) {
                val deep = ((-h - 1) / 14.0).coerceIn(0.0, 0.65)
                c = mix(0x4A90CF, 0x163E72, deep.toFloat())
                if (w < 0.62) c = mix(c, 0xBFE3F2, 0.45f)
            } else if (w > 0.34) c = mix(c, 0xE6D7A6, 0.6f)
            // the valley's edge: a soft dark rim
            val rim = ((dc - (c0 - 1.4)) / 1.4).coerceIn(0.0, 1.0)
            if (rim > 0) c = mix(c, 0x3A372F, (rim * 0.8).toFloat())
            img.setPixelRGBA(px, py, abgr(c))
        }
    }

    private fun abgr(rgb: Int): Int = (0xFF shl 24) or ((rgb and 0xFF) shl 16) or (rgb and 0xFF00) or ((rgb shr 16) and 0xFF)

    private fun mix(a: Int, b: Int, t: Float): Int {
        val k = t.coerceIn(0f, 1f)
        fun ch(shift: Int) = (((a shr shift) and 255) * (1 - k) + ((b shr shift) and 255) * k).roundToInt().coerceIn(0, 255)
        return (ch(16) shl 16) or (ch(8) shl 8) or ch(0)
    }

    @Suppress("unused") private fun clamp(v: Double) = max(0.0, min(1.0, v))
}
