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
    private const val SCALE = com.rickygamer28.sanctuary.ui.RegionMapPainter.SCALE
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
        val px = com.rickygamer28.sanctuary.ui.RegionMapPainter.paint(n, map, heights, flags, colorOf)
        for (y in 0 until size) for (x in 0 until size) { val c = px[y * size + x]; img.setPixelRGBA(x, y, if (c == 0) 0 else abgr(c)) }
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

    private fun abgr(rgb: Int): Int = (0xFF shl 24) or ((rgb and 0xFF) shl 16) or (rgb and 0xFF00) or ((rgb shr 16) and 0xFF)

}
