package com.rickygamer28.sanctuary.compat

import com.cobblemon.mod.common.pokemon.Pokemon
import com.rickygamer28.sanctuary.SanctuaryConfig
import com.rickygamer28.sanctuary.data.Sanctuary
import com.rickygamer28.sanctuary.Platform
import net.minecraft.util.RandomSource
import java.lang.reflect.Method

/**
 * Pokémon of different sizes (Brecher's Size Variations, Cobblemon Scale Variants, or anything else that changes a
 * Pokémon's size, which Cobblemon keeps as its scale). In the valley:
 *  - its page shows its size (with Scale Variants, its own size names and colours);
 *  - some contests are for the biggest and the smallest resident;
 *  - babies take after their parents' size;
 *  - very big residents keep to the open (no tight caves);
 *  - the Dex keeps each kind's biggest and smallest.
 */
object SizeMods {
    /** A size mod is installed (sizes vary; without one every Pokémon is the same size and none of this shows). */
    val present: Boolean by lazy {
        runCatching { listOf("cobblemon_scale_variants", "brecher_size_variations", "cobblemonsizevariation", "size_variations", "cobblemon_size_variation").any { Platform.current.isModLoaded(it) } }
            .getOrDefault(false)
    }

    private class ScaleApi {
        val api: Class<*> = Class.forName("net.epromc.cobblemon.scale.api.CobbleScaleAPI")
        val category: Method = api.getMethod("getScaleCategory", Pokemon::class.java)
        val cat: Class<*> = Class.forName("net.epromc.cobblemon.scale.api.ScaleCategory")
        val name: Method = cat.getMethod("getDisplayName")
        val hex: Method = cat.getMethod("getHexColor")
    }
    private val scale: ScaleApi? by lazy { runCatching { if (Platform.current.isModLoaded("cobblemon_scale_variants")) ScaleApi() else null }.getOrNull() }

    fun scaleOf(pk: Pokemon): Float = runCatching { pk.scaleModifier }.getOrDefault(1f)

    /** Its size, for its page: a name and a colour (null when it's the usual size and no size mod is here). */
    fun label(pk: Pokemon): Pair<String, Int>? {
        val k = scaleOf(pk)
        scale?.let { a ->
            runCatching {
                val c = a.category.invoke(null, pk)
                val hex = (a.hex.invoke(c) as String).removePrefix("#")
                return "${a.name.invoke(c)} (×${"%.2f".format(k)})" to (0xFF000000.toInt() or hex.toInt(16))
            }
        }
        if (!present && kotlin.math.abs(k - 1f) < 0.02f) return null
        val (name, color) = when {
            k < 0.6f -> "Tiny" to 0xFF7CC8F0.toInt()
            k < 0.85f -> "Small" to 0xFF9AD8A0.toInt()
            k <= 1.15f -> "Average" to 0xFFC8D0D8.toInt()
            k <= 1.45f -> "Large" to 0xFFF2C94C.toInt()
            else -> "Huge" to 0xFFF07C5C.toInt()
        }
        return "$name (×${"%.2f".format(k)})" to color
    }

    /** Is it a giant (it keeps to the open: no tight caves)? */
    fun giant(pk: Pokemon): Boolean {
        val k = scaleOf(pk)
        if (k < 1.3f) return false
        val h = runCatching { pk.form.hitbox.height * pk.form.baseScale * k }.getOrDefault(0f)
        return k >= 1.6f || h > 3.0f
    }

    /** A baby takes after its parents' size (somewhere near the two of them), when they aren't the usual size. */
    fun inherit(baby: Pokemon, a: Pokemon, b: Pokemon, random: RandomSource) {
        if (!runCatching { SanctuaryConfig.sizeInheritance.get() }.getOrDefault(true)) return
        val ka = scaleOf(a); val kb = scaleOf(b)
        if (kotlin.math.abs(ka - 1f) < 0.02f && kotlin.math.abs(kb - 1f) < 0.02f) return
        val lo = minOf(ka, kb); val hi = maxOf(ka, kb)
        val mid = (ka + kb) / 2f
        val k = (mid * (0.9f + random.nextFloat() * 0.2f)).coerceIn(lo * 0.85f, hi * 1.15f).coerceIn(0.2f, 4f)
        runCatching { baby.scaleModifier = k }
    }

    /** The Dex's records: its kind's biggest and smallest so far (true when it set one). */
    fun record(s: Sanctuary, pk: Pokemon): Boolean {
        val k = scaleOf(pk)
        if (!present && kotlin.math.abs(k - 1f) < 0.02f) return false
        val id = pk.species.resourceIdentifier.toString()
        val name = pk.getDisplayName(false).string.replace("|", "")
        val old = s.sizeRecords[id]?.split('|')
        val minK = old?.getOrNull(0)?.toFloatOrNull()
        val maxK = old?.getOrNull(2)?.toFloatOrNull()
        var changed = false
        var min = old?.getOrNull(0) to old?.getOrNull(1)
        var max = old?.getOrNull(2) to old?.getOrNull(3)
        if (minK == null || k < minK - 0.001f) { min = "%.3f".format(java.util.Locale.ROOT, k) to name; changed = true }
        if (maxK == null || k > maxK + 0.001f) { max = "%.3f".format(java.util.Locale.ROOT, k) to name; changed = true }
        if (changed) s.sizeRecords[id] = "${min.first}|${min.second}|${max.first}|${max.second}"
        return changed
    }

    /** For the Dex: "Biggest: Snorlax (×1.62) · Smallest: Lax (×0.71)" (null: none yet). */
    fun recordText(s: Sanctuary, id: String): String? {
        val p = s.sizeRecords[id]?.split('|') ?: return null
        if (p.size < 4) return null
        val lo = p[0].toFloatOrNull() ?: return null
        val hi = p[2].toFloatOrNull() ?: return null
        if (kotlin.math.abs(hi - lo) < 0.01f) return "Size: ${p[1]} (×${"%.2f".format(lo)})"
        return "Biggest: ${p[3]} (×${"%.2f".format(hi)})  ·  Smallest: ${p[1]} (×${"%.2f".format(lo)})"
    }
}
