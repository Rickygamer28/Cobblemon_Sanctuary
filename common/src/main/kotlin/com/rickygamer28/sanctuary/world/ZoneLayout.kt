package com.rickygamer28.sanctuary.world

import com.cobblemon.mod.common.api.types.ElementalTypes
import com.rickygamer28.sanctuary.data.Sanctuary
import net.minecraft.util.RandomSource
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * The map of a sanctuary, laid out like a region from the Pokémon games: a town in the middle, and around it
 * habitats (a forest, a lake and its coast, a cave and mountain, a volcano…) where the types that suit them live.
 * Between and around the habitats lie meadows with routes from the town out to each habitat; the meadows belong to
 * the "hub" zone together with the town, and Normal Pokémon wander them.
 *
 * Each habitat is a rounded area (an ellipse with a wobbly natural border) with a centre and size stored in the
 * sanctuary's plan. The plan is made from how many residents live in each habitat (busy habitats are bigger), and
 * only changes when the owner presses Reshape; a habitat that wakes up later is fitted into a free meadow.
 *
 * Habitats keep the ids of the terrain they're built with ("grass" is the forest, "rock" the cave and mountain…).
 */
object ZoneLayout {
    /** The town and the meadows around the habitats. */
    const val HUB = "normal"

    /** Every terrain the builder knows (some aren't habitats of their own any more, but their builders remain). */
    val BASE_RING = listOf(
        "water", "ground", "rock", "fighting", "fire", "dragon", "dark", "ghost",
        "poison", "bug", "grass", "fairy", "psychic", "steel", "electric", "ice",
    )

    /** The habitats (this order is their id: map colours and route shapes go by it, so it never changes). */
    val HABITATS = listOf("water", "ice", "rock", "ground", "fire", "dragon", "ghost", "poison", "grass", "fairy", "electric")

    /**
     * The order the habitats sit in around the town, so each one's neighbours make sense: the high, rugged side
     * goes from the cold to the hot (the frozen shore, the snowy peak, the mountain and its caves, the dragons'
     * crags, the volcano), then down into the desert, the power plant on the dry flats, the haunted tower beside
     * it, the swamp, the forest, the flower garden, and back to the lake.
     */
    val AROUND = listOf("water", "ice", "rock", "dragon", "fire", "ground", "electric", "ghost", "poison", "grass", "fairy")

    /** The habitats on either side of [zone] around the town. */
    fun neighboursOf(zone: String): List<String> {
        val i = AROUND.indexOf(zone)
        if (i < 0) return emptyList()
        return listOf(AROUND[(i + AROUND.size - 1) % AROUND.size], AROUND[(i + 1) % AROUND.size])
    }

    /** Which habitat each type lives in. */
    private val HOME_OF = mapOf(
        "water" to "water", "ice" to "ice",
        "rock" to "rock", "fighting" to "rock", "steel" to "rock",
        "ground" to "ground", "fire" to "fire", "dragon" to "dragon",
        "ghost" to "ghost", "dark" to "ghost",
        "poison" to "poison",
        "grass" to "grass", "bug" to "grass",
        "fairy" to "fairy", "psychic" to "fairy",
        "electric" to "electric",
        "normal" to HUB,
    )

    /** What each habitat is called. */
    val NAMES = mapOf(
        HUB to "Town & meadows",
        "water" to "Lake & coast", "ice" to "Snowy peak", "rock" to "Cave & mountain", "ground" to "Desert",
        "fire" to "Volcano", "dragon" to "Dragon's den", "ghost" to "Haunted tower", "poison" to "Swamp",
        "grass" to "Forest", "fairy" to "Flower garden", "electric" to "Power plant",
    )

    /** The types living in each habitat, for the Region page. */
    fun typesOf(zone: String): List<String> = HOME_OF.filterValues { it == zone }.keys.toList()

    /** The habitat a type lives in (null for Flying, which roams the skies, and for types other mods add). */
    fun habitatOf(type: String): String? = HOME_OF[type.lowercase()]

    /** Types other mods added (not one of the 18). */
    fun customTypes(): List<String> = runCatching {
        ElementalTypes.all().map { it.name.lowercase() }.filter { it !in BASE_RING && it != HUB && it != TypeLogic.FLYING }
    }.getOrDefault(emptyList())

    /** Every habitat there can be. */
    fun ring(): List<String> = HABITATS

    /** The habitats there can be in [s]: the standard ones, and the custom types' that have a place on its map. */
    fun zonesOf(s: Sanctuary): List<String> = HABITATS + customZones(s)

    /** The custom types' habitats on [s]'s map (in a fixed order: the map's colours go by it). */
    fun customZones(s: Sanctuary): List<String> = s.habitats.keys.filter { CustomTypes.isCustom(it) }.sorted()

    /** The habitats this sanctuary has on its map right now. */
    fun ring(s: Sanctuary): List<String> = zonesOf(s).filter { it in s.habitats }

    // ------------------------------------------------------------------ the plan

    /** A habitat on the map: its centre, how far it reaches out from the town (radial) and sideways (along). */
    class Habitat(val x: Int, val z: Int, val radial: Double, val along: Double, val angle: Double) {
        fun size(): Double = sqrt(radial * along)
    }

    private fun inner(s: Sanctuary) = s.size.hubRadius + 4.0
    private fun outer(s: Sanctuary) = s.size.radius - 8.0

    /**
     * How big a custom type's habitat is next to a usual one: by its Pokémon against a typical habitat's (the
     * middle of the busy ones), from 45% up to 80% at most. It shouldn't take land from the busy habitats.
     */
    fun customScale(counts: Map<String, Int>, count: Int): Double {
        val main = HABITATS.mapNotNull { counts[it]?.takeIf { n -> n > 0 } }.sorted()
        val typical = if (main.isEmpty()) count.toDouble() else main[main.size / 2].toDouble()
        return (0.45 + 0.35 * min(1.0, count / typical.coerceAtLeast(1.0))).coerceIn(0.45, 0.8)
    }

    /** How far a habitat reaches from its middle towards (x, z) (its shape is an oval, turned its way). */
    private fun reach(hb: Habitat, x: Double, z: Double): Double {
        val dx = x - hb.x
        val dz = z - hb.z
        val len = sqrt(dx * dx + dz * dz)
        if (len < 1e-6) return min(hb.radial, hb.along)
        val c = (dx * sin(hb.angle) - dz * cos(hb.angle)) / len
        val sn = (dx * -cos(hb.angle) - dz * sin(hb.angle)) / len
        return 1.0 / sqrt((c / hb.radial) * (c / hb.radial) + (sn / hb.along) * (sn / hb.along))
    }

    /**
     * Custom types' habitats that run into a neighbour shrink until there's meadow between them (room for the
     * routes and a clean border): side by side in the ring, a few small slices could overlap. Returns the
     * habitats that shrank.
     */
    fun separateCustom(habitats: MutableMap<String, Habitat>): Set<String> {
        val changed = HashSet<String>()
        val gap = 14.0
        repeat(4) {
            var moved = false
            val keys = habitats.keys.toList()
            for (a in keys.indices) for (b in a + 1 until keys.size) {
                val za = keys[a]
                val zb = keys[b]
                val ca = CustomTypes.isCustom(za)
                val cb = CustomTypes.isCustom(zb)
                if (!ca && !cb) continue
                val ha = habitats[za]!!
                val hb = habitats[zb]!!
                val d = sqrt(((ha.x - hb.x) * (ha.x - hb.x) + (ha.z - hb.z) * (ha.z - hb.z)).toDouble())
                val ra = reach(ha, hb.x.toDouble(), hb.z.toDouble())
                val rb = reach(hb, ha.x.toDouble(), ha.z.toDouble())
                if (ra + rb + gap <= d) continue
                // the custom ones give way (both, when both are)
                val room = (d - gap).coerceAtLeast(30.0)
                val k = when {
                    ca && cb -> room / (ra + rb)
                    ca -> ((room - rb) / ra).coerceAtLeast(0.0)
                    else -> ((room - ra) / rb).coerceAtLeast(0.0)
                }.coerceIn(0.3, 1.0)
                fun shrink(z: String, h: Habitat) {
                    val radial = (h.radial * k).coerceAtLeast(16.0)
                    val along = (h.along * k).coerceAtLeast(16.0)
                    habitats[z] = Habitat(h.x, h.z, radial, along, h.angle)
                    changed += z
                    moved = true
                }
                if (ca) shrink(za, ha)
                if (cb) shrink(zb, hb)
            }
            if (!moved) return changed
        }
        return changed
    }

    /** The size a habitat that's fitted in later gets (before the room around it): busier ones a bit bigger. */
    private fun fittedSize(s: Sanctuary, count: Int): Double {
        val h = inner(s)
        val r = outer(s)
        return sqrt(PI * (r * r - h * h) * 0.74 / HABITATS.size * Math.pow(count.coerceAtLeast(1).toDouble(), 0.3) / PI)
    }

    /** The size a custom type's habitat should have now (to shrink one laid out bigger, by an older version). */
    fun customSize(s: Sanctuary, counts: Map<String, Int>, count: Int): Double = fittedSize(s, count) * customScale(counts, count)

    /** Lays out the habitats for [counts] (residents per habitat): busier habitats get more room. */
    fun plan(s: Sanctuary, counts: Map<String, Int>): Map<String, Habitat> {
        // custom types with a habitat of their own sit right after the habitat that suits them best (Shadow after
        // the Haunted tower…); ones that would live in the town go last
        val customs = counts.keys.filter { CustomTypes.isCustom(it) && (counts[it] ?: 0) > 0 }.sorted()
        val order = ArrayList(AROUND)
        for (c in customs) {
            val after = order.indexOf(CustomTypes.defaultHome(c))
            if (after < 0) order += c else order.add(after + 1, c)
        }
        val awake = order.filter { (counts[it] ?: 0) > 0 }
        if (awake.isEmpty()) return emptyMap()
        // every habitat gets its place in the order around the town, the ones nobody lives in yet too (they're
        // meadows until their first Pokémon moves in, then wake up right there, between their neighbours);
        // otherwise the first few habitats took the whole valley and later ones found no room
        val zones: List<String> = order
        val random = java.util.Random(s.seed xor (s.layoutSalt * 0x9E3779B97F4A7C15uL.toLong()) xor 0x5A17L)
        val h = inner(s)
        val r = outer(s)
        val band = r - h
        // the habitats fill the land from the town out to the wall, each in its own slice (busier ones get wider
        // slices), leaving meadows with the routes between them
        val awakeWeights = awake.map { Math.pow((counts[it] ?: 1).toDouble(), 0.55) }
        val reserve = awakeWeights.average() * 0.6
        // (a custom type's habitat is smaller: a narrower slice, and not as deep)
        val scales = zones.map { z -> if (CustomTypes.isCustom(z)) customScale(counts, counts[z] ?: 1) else 1.0 }
        val weights = zones.mapIndexed { i, z -> (if ((counts[z] ?: 0) > 0) Math.pow(counts[z]!!.toDouble(), 0.55) else reserve) * (if (scales[i] < 1) scales[i] * 0.7 else 1.0) }
        val total = weights.sum()
        val minShare = min(0.06, 1.0 / zones.size)
        val shares = weights.mapIndexed { i, w -> if (scales[i] < 1) w / total else max(w / total, minShare) }.let { sh -> val t = sh.sum(); sh.map { it / t } }
        var angle = random.nextDouble() * 2 * PI
        val out = LinkedHashMap<String, Habitat>()
        val most = shares.max()
        for ((i, zone) in zones.withIndex()) {
            val slice = shares[i] * 2 * PI
            val theta = angle + slice / 2 + (random.nextDouble() - 0.5) * slice * 0.15
            angle += slice
            val radial = (band / 2 * (0.84 + 0.1 * shares[i] / most) * scales[i]).coerceAtLeast(22.0)
            val d = h + band / 2 + (random.nextDouble() - 0.5) * max(0.0, band - 2 * radial)
            val chord = d * sin(min(slice / 2, PI / 2)) * 1.1 + 6
            val along = chord.coerceIn(radial * 0.6, radial * 1.6)
            out[zone] = Habitat((s.center.x + sin(theta) * d).toInt(), (s.center.z - cos(theta) * d).toInt(), radial, along, theta)
        }
        separateCustom(out)
        return out
    }

    /**
     * Fits a habitat that just woke up into the largest free meadow, without moving the others. Returns null if
     * there's no room left (its Pokémon live in the meadows until the next Reshape).
     */
    fun fitIn(s: Sanctuary, zone: String, count: Int): Habitat? {
        val h = inner(s)
        val r = outer(s)
        var best: Habitat? = null
        var bestRoom = 0.0
        var bestScore = Double.NEGATIVE_INFINITY
        // next to the habitats it belongs beside, when there's room there
        val friends = neighboursOf(zone).mapNotNull { s.habitats[it] }
        for (step in 0 until 96) {
            val theta = 2 * PI * step / 96
            for (k in 1..4) {
                val d = h + (r - h) * k / 5.0
                val x = s.center.x + sin(theta) * d
                val z = s.center.z - cos(theta) * d
                var room = min(d - h, r - d)
                for (o in s.habitats.values) {
                    val dist = sqrt((x - o.x) * (x - o.x) + (z - o.z) * (z - o.z))
                    room = min(room, dist - o.size() * 0.95)
                }
                if (room < 26) continue
                val near = friends.minOfOrNull { o -> sqrt((x - o.x) * (x - o.x) + (z - o.z) * (z - o.z)) - o.size() } ?: 0.0
                val score = room - 0.25 * near
                if (score > bestScore) {
                    bestScore = score
                    bestRoom = room
                    best = Habitat(x.toInt(), z.toInt(), room, room, theta)
                }
            }
        }
        val b = best ?: return null
        val custom = CustomTypes.isCustom(zone)
        val want = fittedSize(s, count) * (if (custom) customScale(s.typeCounts, count) else 1.0)
        val size = min(bestRoom * 0.95, want)
        if (size < (if (custom) 22 else 26)) return null
        return Habitat(b.x, b.z, size, size, b.angle)
    }

    // ------------------------------------------------------------------ where things are

    data class Hit(
        val zone: String,
        val dist: Double,
        /** Distance in blocks to the nearest edge of this zone (towards [neighbour]). */
        val edgeDistance: Double,
        /** The zone on the other side of the nearest edge (null if there is none nearby). */
        val neighbour: String?,
    )

    fun hubRadiusAt(s: Sanctuary, x: Int, z: Int): Double =
        s.size.hubRadius + (Noise.value(s.seed + 303, x / 18.0, z / 18.0) - 0.5) * 9.0

    /** How far (x, z) is into a habitat: below 1 inside, 1 on its border; and the habitat's size that way. */
    private fun measure(s: Sanctuary, hb: Habitat, x: Double, z: Double): Pair<Double, Double> {
        val dx = x - hb.x
        val dz = z - hb.z
        val ux = sin(hb.angle)
        val uz = -cos(hb.angle)
        val rad = dx * ux + dz * uz
        val side = dx * uz - dz * ux
        val q = sqrt((rad / hb.radial) * (rad / hb.radial) + (side / hb.along) * (side / hb.along))
        val len = sqrt(dx * dx + dz * dz)
        val scale = if (q > 1e-6) len / q else min(hb.radial, hb.along)
        return q to scale
    }

    /** Where does the column at (x, z) belong? Null if outside the sanctuary's current size. */
    fun locate(s: Sanctuary, x: Int, z: Int, ring: List<String> = HABITATS): Hit? {
        val dx = (x - s.center.x).toDouble()
        val dz = (z - s.center.z).toDouble()
        val dist = sqrt(dx * dx + dz * dz)
        if (dist > s.size.radius) return null
        if (s.habitats.isEmpty() || dist <= hubRadiusAt(s, x, z) - 2) return Hit(HUB, dist, 99.0, null)
        // natural, wobbly borders: bend the point with smooth noise before measuring
        val wx = warpX(s, x, z)
        val wz = warpZ(s, x, z)
        var bestZone: String? = null
        var bestQ = Double.MAX_VALUE
        var bestScale = 1.0
        var nextZone: String? = null
        var nextQ = Double.MAX_VALUE
        var nextScale = 1.0
        for ((zone, hb) in s.habitats) {
            val (q, scale) = measure(s, hb, wx, wz)
            if (q < bestQ) {
                nextZone = bestZone; nextQ = bestQ; nextScale = bestScale
                bestZone = zone; bestQ = q; bestScale = scale
            } else if (q < nextQ) {
                nextZone = zone; nextQ = q; nextScale = scale
            }
        }
        val zone = bestZone ?: return Hit(HUB, dist, 99.0, null)
        // habitats never reach into the town
        val town = dist - hubRadiusAt(s, x, z)
        if (bestQ <= 1.0 && town > 0) {
            val toMeadow = (1.0 - bestQ) * bestScale
            val toNext = if (nextZone != null) (nextQ - bestQ) * (bestScale + nextScale) / 4.0 else Double.MAX_VALUE
            val toTown = town
            return when {
                toNext < toMeadow && toNext <= toTown -> Hit(zone, dist, toNext, nextZone)
                toTown < toMeadow -> Hit(zone, dist, toTown, HUB)
                else -> Hit(zone, dist, toMeadow, HUB)
            }
        }
        // the meadows: the nearest habitat is the neighbour
        return Hit(HUB, dist, max(0.0, (bestQ - 1.0) * bestScale), zone)
    }

    private fun warpX(s: Sanctuary, x: Int, z: Int) =
        x + (Noise.value(s.seed + 101, x / 44.0, z / 44.0) - 0.5) * 30.0 + (Noise.value(s.seed + 202, x / 13.0, z / 13.0) - 0.5) * 7.0
    private fun warpZ(s: Sanctuary, x: Int, z: Int) =
        z + (Noise.value(s.seed + 111, x / 44.0, z / 44.0) - 0.5) * 30.0 + (Noise.value(s.seed + 212, x / 13.0, z / 13.0) - 0.5) * 7.0

    /**
     * Where (x, z) sits in a habitat's own shape, for its terrain: [q] is 0 in the middle and 1 on its (wobbly) border,
     * [dist] the straight distance from its middle, [minR] its smaller radius, [size] its overall size and [angle] the
     * direction from its middle.
     */
    class Local(val q: Double, val dist: Double, val minR: Double, val size: Double, val angle: Double)

    fun local(s: Sanctuary, zone: String, x: Int, z: Int): Local? {
        val hb = s.habitats[zone] ?: return null
        val (q, _) = measure(s, hb, warpX(s, x, z), warpZ(s, x, z))
        val dx = (x - hb.x).toDouble()
        val dz = (z - hb.z).toDouble()
        return Local(q, sqrt(dx * dx + dz * dz), min(hb.radial, hb.along), hb.size(), kotlin.math.atan2(dz, dx))
    }

    // ------------------------------------------------------------------ pockets

    /**
     * A little spot of one habitat inside another area: a pond in the forest, a rocky outcrop out in the meadow, a
     * patch of flowers, a snowy crag on the mountain… Pokémon of the pocket's habitat can live there, so walking
     * through the region you meet more kinds of Pokémon than just the ones of the habitat you're in.
     */
    class Pocket(val x: Int, val z: Int, val r: Int, val zone: String, val host: String, val salt: Int, val sub: Boolean = false) {
        private var levelKey = Int.MIN_VALUE
        private var cached = 0
        /** The ground level the pocket is built at (where the host's ground is at its middle). */
        fun level(s: Sanctuary): Int {
            val key = (s.unlocked.hashCode() * 31L + s.looksKey()).hashCode()
            if (key != levelKey) { cached = BiomeDresser.baseHeight(s, x, z); levelKey = key }
            return cached
        }
        /** Built only while both its habitat and the ground around it are awake. */
        fun live(s: Sanctuary) = zone in s.unlocked && (host == HUB || host in s.unlocked)
    }

    /** Which pockets each area can have. */
    private val POCKETS_IN: Map<String, List<String>> = mapOf(
        HUB to listOf("water", "rock", "fairy", "grass", "electric", "ghost", "poison", "ground", "water", "grass"),
        "grass" to listOf("water", "fairy", "poison", "ghost", "rock", "electric"),
        "fairy" to listOf("water", "grass", "electric", "poison"),
        "water" to listOf("grass", "rock", "fairy", "electric"),
        "rock" to listOf("ice", "ground", "fire", "water", "dragon", "electric"),
        "ground" to listOf("water", "rock", "fire", "dragon"),
        "fire" to listOf("rock", "ground", "dragon"),
        "ice" to listOf("rock", "dragon", "water"),
        "dragon" to listOf("rock", "fire", "ice", "water"),
        "ghost" to listOf("poison", "grass", "rock", "water"),
        "poison" to listOf("water", "ghost", "grass", "fairy"),
        "electric" to listOf("rock", "ground", "water", "grass"),
    )

    /** Mountains only get pockets on their lower slopes. */
    private val STEEP = setOf("ice", "fire", "rock", "dragon")

    private class PocketCache(val key: Long, val all: List<Pocket>, val grid: Map<Long, List<Pocket>>)
    private val pocketCache = HashMap<java.util.UUID, PocketCache>()
    private const val POCKET_CELL = 32

    private fun pocketKey(s: Sanctuary): Long {
        var k = s.layoutSalt.toLong() * 1_000_003L + s.size.radius + s.pocketStyle * 7_000_001L
        for ((zone, hb) in s.habitats) k = k * 31 + zone.hashCode() * 7L + hb.x * 131L + hb.z
        for (t in s.customPockets) k = k * 37 + t.hashCode() + CustomTypes.zoneFor(s, t).hashCode() * 3L
        for ((t, g) in s.customSubs) k = k * 41 + t.hashCode() + (g * 100).toLong() + CustomTypes.zoneFor(s, t).hashCode() * 5L
        // (the lie of the land they're placed by depends on the habitats' looks: a new look is worked out at once)
        for (zone in s.habitats.keys.sorted()) k = k * 43 + BiomeDresser.variantOf(s, zone)
        k = k * 43 + BiomeDresser.variantOf(s, HUB)
        return k
    }

    /** All the pockets of the region (worked out from the map, so the same every time). */
    fun pockets(s: Sanctuary): List<Pocket> = pocketCache(s).all

    fun forgetPockets(id: java.util.UUID) { pocketCache.remove(id) }

    /** Why pocket spots were turned down (for the self-test). */
    val why = java.util.TreeMap<String, Int>()

    private fun pocketCache(s: Sanctuary): PocketCache {
        val key = pocketKey(s)
        pocketCache[s.id]?.takeIf { it.key == key }?.let { return it }
        return com.rickygamer28.sanctuary.Perf.time("pockets.build") { buildPockets(s, key) }
    }

    private fun buildPockets(s: Sanctuary, key: Long): PocketCache {
        val list = ArrayList<Pocket>()
        // custom types' sub-biomes first (the pockets keep clear of them)
        if (s.planned && s.habitats.isNotEmpty()) list += subBiomes(s)
        if (s.planned && s.habitats.isNotEmpty()) {
            val random = java.util.Random(s.seed xor (s.layoutSalt * 0x2545F4914F6CDD1DL) xor 0x9067L)
            val newer = s.pocketStyle >= 2
            val cell = if (newer) 26 else 44
            val n = s.size.radius / cell + 1
            for (gx in -n..n) for (gz in -n..n) {
                val x = s.center.x + gx * cell + random.nextInt(cell * 3 / 4) - cell * 3 / 8
                val z = s.center.z + gz * cell + random.nextInt(cell * 3 / 4) - cell * 3 / 8
                val pick = random.nextInt(1000)
                val r = 6 + random.nextInt(5)
                val dist = distance(x, z, s.center.x, s.center.z)
                if (dist < s.size.hubRadius + 16 || dist > s.size.radius - 18 - r) { why["ring"] = (why["ring"] ?: 0) + 1; continue }
                val hit = locate(s, x, z) ?: run { why["nohit"] = (why["nohit"] ?: 0) + 1; null } ?: continue
                if (hit.edgeDistance < (if (newer) r - 2 else r + 6)) { why["edge"] = (why["edge"] ?: 0) + 1; continue }
                val host = hit.zone
                if (host != HUB) {
                    val l = local(s, host, x, z) ?: continue
                    if (l.dist < (if (newer) 16 else 22)) { why["middle"] = (why["middle"] ?: 0) + 1; continue }
                }
                // keep the routes clear (they run roughly from the town to each habitat's middle)
                // (a route bends up to ~11 blocks either side of its straight line)
                if (nearRouteLine(s, x, z, if (newer) 13.0 + r else 24.0 + r)) { why["route"] = (why["route"] ?: 0) + 1; continue }
                // not over the caves or in front of their mouths
                if ((host == Caves.ZONE || s.caveStyle >= 2) && (Caves.cover(s, x, z) > 0.5 || Caves.apron(s, x, z, only = if (s.caveStyle >= 2) null else Caves.ZONE) > 0)) { why["cave"] = (why["cave"] ?: 0) + 1; continue }
                // never overlapping another pocket (each spot must belong to one pocket only)
                if (list.any { distance(it.x, it.z, x, z) < it.r + r + 14 }) { why["overlap"] = (why["overlap"] ?: 0) + 1; continue }
                // on fairly level dry land: not in a lake, not on a slope it would have to be cut into
                // (measured as if every habitat were awake, so the pockets don't change when one wakes up)
                val heights = (0 until 8).map { k ->
                    val a = k * PI / 4
                    BiomeDresser.baseHeight(s, (x + cos(a) * (r + 3)).toInt(), (z + sin(a) * (r + 3)).toInt(), asIfAwake = true)
                } + BiomeDresser.baseHeight(s, x, z, asIfAwake = true)
                // (not on a beach either: at least two above the water)
                if (heights.min() < BiomeDresser.WATER_Y + 3 || heights.max() - heights.min() > (if (newer) 9 else 4)) { why["slope"] = (why["slope"] ?: 0) + 1; continue }
                val options = POCKETS_IN[host] ?: run { why["host"] = (why["host"] ?: 0) + 1; null } ?: continue
                val zone = options[pick % options.size]
                list += Pocket(x, z, r, zone, host, pick)
            }
        }
        // a custom type with a pocket of its own takes over one of the pockets of the habitat it lives in (the biggest)
        val taken = HashSet<Int>()
        for (t in s.customPockets.sorted()) {
            val home = CustomTypes.zoneFor(s, t)
            val free = list.indices.filter { it !in taken && !CustomTypes.isCustom(list[it].host) && !CustomTypes.isCustom(list[it].zone) }
            // (if that habitat has no pocket spot, the free pocket nearest to it, out in the meadows or next door)
            val (ax, az) = anchor(s, home)
            val i = free.filter { list[it].host == home }.maxByOrNull { list[it].r * 1000 + (999 - list[it].salt) }
                ?: free.minByOrNull { distance(list[it].x, list[it].z, ax, az) } ?: continue
            taken += i
            val p = list[i]
            list[i] = Pocket(p.x, p.z, p.r, t, p.host, p.salt)
        }
        val grid = HashMap<Long, MutableList<Pocket>>()
        for (p in list) {
            val reach = p.r + 6
            for (cx in Math.floorDiv(p.x - reach, POCKET_CELL)..Math.floorDiv(p.x + reach, POCKET_CELL))
                for (cz in Math.floorDiv(p.z - reach, POCKET_CELL)..Math.floorDiv(p.z + reach, POCKET_CELL))
                    grid.getOrPut(cx.toLong() * 1_000_003L + cz) { ArrayList() } += p
        }
        return PocketCache(key, list, grid).also { pocketCache[s.id] = it }
    }

    private fun nearRouteLine(s: Sanctuary, x: Int, z: Int, within: Double): Boolean {
        val px = (x - s.center.x).toDouble()
        val pz = (z - s.center.z).toDouble()
        for (hb in s.habitats.values) {
            val ax = (hb.x - s.center.x).toDouble()
            val az = (hb.z - s.center.z).toDouble()
            val len2 = ax * ax + az * az
            if (len2 < 1) continue
            val t = ((px * ax + pz * az) / len2).coerceIn(0.0, 1.0)
            val dx = px - ax * t
            val dz = pz - az * t
            if (dx * dx + dz * dz < within * within) return true
        }
        return false
    }

    /**
     * The pocket at (x, z), if any, and how far into it the point is (with a wobbly edge): below [Pocket.r] inside,
     * up to r + 5 in the band where it melts into the ground around it.
     */
    fun pocketAt(s: Sanctuary, x: Int, z: Int): Pair<Pocket, Double>? {
        val list = pocketCache(s).grid[Math.floorDiv(x, POCKET_CELL).toLong() * 1_000_003L + Math.floorDiv(z, POCKET_CELL)] ?: return null
        for (p in list) {
            val d = distance(x, z, p.x, p.z)
            if (d > p.r + 7) continue
            val wobble = 1 + (Noise.value(s.seed + 4040 + p.salt, x / 5.0, z / 5.0) - 0.5) * 0.4
            val dn = d * wobble
            if (dn <= p.r + 5) return p to dn
        }
        return null
    }

    /** The pocket (or sub-biome) a custom type has (null if it has none). */
    fun customPocket(s: Sanctuary, type: String): Pocket? =
        if (type in s.customPockets || type in s.customSubs) pockets(s).firstOrNull { it.zone == type } else null

    /**
     * The habitats [type]'s sub-biome can go in, best first: the one the owner picked for it (a mountain too), or its
     * home; then (the town, the lake, or no room) the gentle habitats, nearest first.
     */
    private fun subHosts(s: Sanctuary, type: String): List<String> {
        val home = CustomTypes.zoneFor(s, type)
        val picked = CustomTypes.choice(s, type)?.takeIf { it in HABITATS && it != "water" && it in s.habitats }
        val first = picked ?: home.takeIf { it in s.habitats && it in HABITATS && it !in STEEP && it != "water" }
        val hb = s.habitats[first ?: home]
        val gentle = HABITATS.filter { it in s.habitats && it !in STEEP && it != "water" && it != first }
            .sortedBy { z -> if (hb != null) distance(s.habitats[z]!!.x, s.habitats[z]!!.z, hb.x, hb.z) - s.habitats[z]!!.size() * 0.3 else -s.habitats[z]!!.size() }
        return listOfNotNull(first) + gentle
    }

    /**
     * The custom types' sub-biomes: districts on the sides of the habitat they're in, towards the front (near the
     * town and the routes, away from the landmark in the middle and, on a mountain, from the high ground), clear of
     * the caves, growing with their Pokémon. Two can share a habitat, one on each side.
     */
    private fun subBiomes(s: Sanctuary): List<Pocket> {
        val out = ArrayList<Pocket>()
        // (which sides of each habitat are taken)
        val sides = HashMap<String, MutableSet<Int>>()
        for ((n, t) in s.customSubs.keys.sorted().withIndex()) {
            if (t in s.habitats) continue
            val grow = (s.customSubs[t] ?: 0.0).coerceIn(0.0, 1.0)
            var placed: Pocket? = null
            for (host in subHosts(s, t)) {
                val used = sides.getOrPut(host) { HashSet() }
                if (used.size >= 2) continue
                val hb = s.habitats[host] ?: continue
                val ux = sin(hb.angle)
                val uz = -cos(hb.angle)
                val steep = host in STEEP
                // a quarter of the habitat's size to start with, up to two fifths
                val full = min(hb.size() * (0.25 + 0.15 * grow), min(hb.radial, hb.along) * 0.5)
                // inside its habitat all the way round (not spilling into the lake or the next habitat), clear of the cave
                // mouths and (off the mountains, where it may dig a hollow) of the caves, and of the other sub-biomes
                fun clear(x: Double, z: Double, r: Double): Boolean = (0..16).all { k ->
                    val far = k >= 8
                    val a = (k % 8) * PI / 4 + (if (far) PI / 8 else 0.0)
                    val px = (if (k == 16) x else x + cos(a) * r * (if (far) 1.0 else 0.8)).toInt()
                    val pz = (if (k == 16) z else z + sin(a) * r * (if (far) 1.0 else 0.8)).toInt()
                    val hit = locate(s, px, pz)
                    hit != null && hit.zone == host && (!far || hit.edgeDistance > 1) &&
                        (far || (Caves.apron(s, px, pz, only = null) <= 0.0 && (steep || Caves.cover(s, px, pz) < 0.3)))
                } && out.none { distance(it.x, it.z, x.toInt(), z.toInt()) < it.r + r + 10 }
                // every spot in the habitat where it fits, on a grid; the best is on a side, towards the town (and, on a
                // mountain, low on its front), and away from the landmark in the middle
                search@ for (r in listOf(full, full * 0.75, full * 0.55, full * 0.4).map { it.coerceAtLeast(12.0) }.distinct()) {
                    var best: Pair<Double, Double>? = null
                    var bestScore = Double.MAX_VALUE
                    val reachOut = max(hb.radial, hb.along)
                    var gx = -reachOut
                    while (gx <= reachOut) {
                        var gz = -reachOut
                        while (gz <= reachOut) {
                            val x = hb.x + gx
                            val z = hb.z + gz
                            gz += 5.0
                            val radial = gx * ux + gz * uz
                            val lateral = gx * cos(hb.angle) + gz * sin(hb.angle)
                            if (sqrt(gx * gx + gz * gz) < r + 12) continue
                            // (the other side from a sub-biome already here)
                            if (used.isNotEmpty() && (if (lateral >= 0) 1 else -1) in used) continue
                            val score = radial / hb.radial * (if (steep) 2.0 else 1.0) - abs(lateral) / hb.along * 0.6
                            if (score >= bestScore) continue
                            if (!clear(x, z, r)) continue
                            best = x to z
                            bestScore = score
                        }
                        gx += 5.0
                    }
                    val (bx, bz) = best ?: continue
                    val lateralOf = (bx - hb.x) * cos(hb.angle) + (bz - hb.z) * sin(hb.angle)
                    placed = Pocket(bx.toInt(), bz.toInt(), r.toInt(), t, host, 700 + n, sub = true)
                    used += if (lateralOf >= 0) 1 else -1
                    break@search
                }
                if (placed != null) break
            }
            placed?.let { out += it }
        }
        return out
    }

    /** A random spot in one of the living pockets of [zone] (null if it has none). */
    fun pocketPoint(s: Sanctuary, zone: String, random: RandomSource, near: Pair<Int, Int>? = null): Pair<Pocket, Pair<Int, Int>>? {
        val live = pockets(s).filter { it.zone == zone && it.live(s) }
        if (live.isEmpty()) return null
        val p = if (near != null) live.minBy { distance(it.x, it.z, near.first, near.second) + random.nextInt(60) } else live[random.nextInt(live.size)]
        val ang = random.nextDouble() * 2 * PI
        val d = sqrt(random.nextDouble()) * (p.r - 1)
        return p to ((p.x + cos(ang) * d).toInt() to (p.z + sin(ang) * d).toInt())
    }

    /** A random spot near the edge of [zone] where it meets another habitat or the meadows (null if none was found). */
    fun borderPoint(s: Sanctuary, zone: String, random: RandomSource): Pair<Int, Int>? {
        var best: Pair<Int, Int>? = null
        var bestEdge = Double.MAX_VALUE
        repeat(8) {
            val pt = randomPoint(s, zone, random) ?: return@repeat
            val hit = locate(s, pt.first, pt.second) ?: return@repeat
            if (hit.zone == zone && hit.edgeDistance < bestEdge) { best = pt; bestEdge = hit.edgeDistance }
        }
        return best
    }

    /** Do two habitats touch? */
    fun areNeighbours(s: Sanctuary, a: String, b: String): Boolean {
        if (a == HUB || b == HUB) return true
        val ha = s.habitats[a] ?: return false
        val hb = s.habitats[b] ?: return false
        val d = sqrt(((ha.x - hb.x) * (ha.x - hb.x) + (ha.z - hb.z) * (ha.z - hb.z)).toDouble())
        return d < (ha.size() + hb.size()) * 1.15
    }

    /** How far out a zone reaches from the centre. */
    fun extent(s: Sanctuary, zone: String): Double {
        if (zone == HUB) return s.size.hubRadius.toDouble()
        val hb = s.habitats[zone] ?: return s.size.hubRadius.toDouble()
        val d = sqrt(((hb.x - s.center.x) * (hb.x - s.center.x) + (hb.z - s.center.z) * (hb.z - s.center.z)).toDouble())
        return d + hb.radial
    }

    /** The middle of a habitat (where its landmark stands). */
    fun anchor(s: Sanctuary, zone: String, ring: List<String> = HABITATS): Pair<Int, Int> {
        val hb = s.habitats[zone] ?: return customPocket(s, zone)?.takeIf { it.sub }?.let { it.x to it.z } ?: (s.center.x to s.center.z)
        return hb.x to hb.z
    }

    /** A random spot inside a zone, spread evenly over its area, or null if none was found. */
    fun randomPoint(s: Sanctuary, zone: String, random: RandomSource, ring: List<String> = HABITATS, front: Boolean = true): Pair<Int, Int>? {
        if (zone == HUB) {
            // half in the town, half out in the meadows along the routes
            if (s.habitats.isEmpty() || random.nextBoolean()) {
                val ang = random.nextDouble() * 2 * PI
                val outerR = (s.size.hubRadius - 6).coerceAtLeast(3).toDouble()
                val d = sqrt(9.0 + random.nextDouble() * (outerR * outerR - 9.0))
                return (s.center.x + sin(ang) * d).toInt() to (s.center.z - cos(ang) * d).toInt()
            }
            repeat(12) {
                val ang = random.nextDouble() * 2 * PI
                val r = outer(s)
                val h = s.size.hubRadius.toDouble()
                val d = sqrt(h * h + random.nextDouble() * (r * r - h * h))
                val x = (s.center.x + sin(ang) * d).toInt()
                val z = (s.center.z - cos(ang) * d).toInt()
                if (locate(s, x, z)?.zone == HUB) return x to z
            }
            return null
        }
        val hb = s.habitats[zone] ?: return null
        // in mountain habitats residents mostly keep to the low ground at the front, where you can see them
        if (front && zone in STEEP && random.nextInt(10) < 7) {
            val a = randomPoint(s, zone, random, ring, front = false) ?: return null
            val b = randomPoint(s, zone, random, ring, front = false) ?: return a
            fun backOf(p: Pair<Int, Int>) = (p.first - hb.x) * sin(hb.angle) - (p.second - hb.z) * cos(hb.angle)
            return if (backOf(a) < backOf(b)) a else b
        }
        repeat(12) {
            val ang = random.nextDouble() * 2 * PI
            val k = sqrt(random.nextDouble()) * 0.95
            val ux = sin(hb.angle)
            val uz = -cos(hb.angle)
            val rad = cos(ang) * hb.radial * k
            val side = sin(ang) * hb.along * k
            val x = (hb.x + rad * ux + side * uz).toInt()
            val z = (hb.z + rad * uz - side * ux).toInt()
            val hit = locate(s, x, z)
            if (hit?.zone == zone && hit.dist < s.size.radius - 4) return x to z
        }
        return null
    }

    /** Distance between two points. */
    fun distance(ax: Int, az: Int, bx: Int, bz: Int): Double = sqrt(((ax - bx) * (ax - bx) + (az - bz) * (az - bz)).toDouble())
}
