package com.rickygamer28.sanctuary.life

import com.cobblemon.mod.common.pokemon.Pokemon
import com.rickygamer28.sanctuary.data.Sanctuary

/** The Sanctuary Dex: every species that has ever lived in the sanctuary, and which were born or evolved there. */
object Dex {
    fun id(pk: Pokemon): String = pk.species.resourceIdentifier.toString()

    /** Called every second: once a minute, everyone living here is noted. */
    fun tick(s: Sanctuary, rt: SanctuaryRuntime, now: Long) {
        if ((now / 20L + (s.id.hashCode() and 63)) % 60L != 0L) return
        for (e in rt.roster) { s.dex += id(e.pokemon); fusion(s, e.pokemon); com.rickygamer28.sanctuary.compat.SizeMods.record(s, e.pokemon) }
    }

    fun hatched(s: Sanctuary, pk: Pokemon) { s.dex += id(pk); s.dexHatched += id(pk); fusion(s, pk) }
    fun evolved(s: Sanctuary, pk: Pokemon) { s.dex += id(pk); s.dexEvolved += id(pk); fusion(s, pk) }

    /** A fusion (Project Fusion) is noted too: its body and soul, its name and its look. */
    private fun fusion(s: Sanctuary, pk: Pokemon) {
        val pf = com.rickygamer28.sanctuary.compat.ProjectFusionBridge
        if (!pf.present || !pf.isFusion(pk)) return
        val head = pf.head(pk) ?: return
        val key = "${id(pk)}|${head.species.resourceIdentifier}"
        val name = runCatching { pk.getDisplayName(false).string }.getOrDefault(pk.species.name).replace("|", "")
        val look = "$name|${pk.aspects.sorted().joinToString(",")}"
        if (s.dexFusions[key] != look && s.dexFusions.size < 2000) s.dexFusions[key] = look
    }
}
