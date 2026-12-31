package com.rickygamer28.sanctuary.client

import net.minecraft.nbt.CompoundTag
import net.minecraft.nbt.Tag

/**
 * The region map of the sanctuary you're in (sent by the server for JourneyMap and Xaero's maps): each awake habitat's
 * name, colour and the stretch of ground it covers, as rectangles (runs of the map's cells), in world blocks, and the
 * buildings' markers.
 */
object ClientRegions {
    class Zone(val name: String, val color: Int, val rects: List<IntArray>)
    /** A building on the map: its icon (textures/map/<icon>.png), name, colour, short tag and where it is. */
    class Mark(val icon: String, val name: String, val color: Int, val tag: String, val x: Int, val y: Int, val z: Int)

    var zones: List<Zone> = emptyList()
        private set
    var marks: List<Mark> = emptyList()
        private set
    var owner = ""
        private set
    var y = 64
        private set
    /** Told when a new map came (the JourneyMap plugin redraws). */
    @Volatile var onChange: (() -> Unit)? = null

    fun onData(t: CompoundTag) {
        val map = t.getByteArray("map")
        val n = t.getInt("n")
        if (n <= 0 || map.size < n * n) return
        val cx = t.getInt("cx"); val cz = t.getInt("cz"); val r = t.getInt("r")
        owner = t.getString("owner"); y = t.getInt("y")
        val list = t.getList("zones", Tag.TAG_COMPOUND.toInt())
        fun edge(i: Int) = cx - r + (i * 2.0 * r / n).toInt()
        fun edgeZ(j: Int) = cz - r + (j * 2.0 * r / n).toInt()
        zones = (0 until list.size).map { list.getCompound(it) }.map { z ->
            val id = z.getInt("i").toByte()
            val rects = ArrayList<IntArray>()
            for (j in 0 until n) {
                var i = 0
                while (i < n) {
                    if (map[j * n + i] != id) { i++; continue }
                    val start = i
                    while (i < n && map[j * n + i] == id) i++
                    rects += intArrayOf(edge(start), edgeZ(j), edge(i), edgeZ(j + 1))
                }
            }
            Zone(z.getString("n"), z.getInt("c"), rects)
        }.filter { it.rects.isNotEmpty() }
        val ml = t.getList("marks", Tag.TAG_COMPOUND.toInt())
        marks = (0 until ml.size).map { ml.getCompound(it) }.map { m ->
            Mark(m.getString("i"), m.getString("n"), m.getInt("c"), m.getString("t"), m.getInt("x"), m.getInt("y"), m.getInt("z"))
        }
        runCatching { onChange?.invoke() }
        runCatching { XaeroWaypoints.update() }
    }
}
