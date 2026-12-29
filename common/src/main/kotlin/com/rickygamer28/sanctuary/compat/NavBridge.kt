package com.rickygamer28.sanctuary.compat

import com.cobblemon.mod.common.api.pokedex.PokedexEntryProgress
import com.cobblemon.mod.common.api.pokemon.PokemonProperties
import com.cobblemon.mod.common.entity.pokemon.PokemonEntity
import com.cobblemon.mod.common.pokemon.Pokemon
import com.rickygamer28.sanctuary.CobblemonSanctuary
import com.rickygamer28.sanctuary.Platform
import com.rickygamer28.sanctuary.Sanctuaries
import com.rickygamer28.sanctuary.SanctuaryDimension
import com.rickygamer28.sanctuary.data.Sanctuary
import com.rickygamer28.sanctuary.life.Residents
import com.rickygamer28.sanctuary.life.Visitors
import com.rickygamer28.sanctuary.world.ZoneLayout
import net.minecraft.resources.ResourceLocation
import net.minecraft.server.level.ServerPlayer
import net.minecraft.world.phys.AABB

/**
 * Cobblenav (the PokéNav), in a sanctuary:
 *  - its Location screen lists the residents of the habitat you're in (and the wild visitors there, marked as
 *    visitors; a shiny one as a shiny visitor), so you can track them with its arrow like wild Pokémon;
 *  - the owners of the sanctuaries you've visited are your Contacts (see the client's NavContacts).
 * The sanctuary has no wild spawns of its own, so without this the PokéNav shows nothing here. Its classes are reached
 * by reflection, from mixins that only apply with it installed.
 */
object NavBridge {
    val present: Boolean by lazy { runCatching { Platform.current.isModLoaded("cobblenav") }.getOrDefault(false) }

    private const val P = "com.metacontent.cobblenav.spawndata."

    /** The sanctuary [player] is standing in, and the habitat there. */
    private fun where(player: ServerPlayer): Pair<Sanctuary, String>? {
        val level = player.serverLevel()
        if (!SanctuaryDimension.isSanctuary(level)) return null
        val s = Sanctuaries.at(level, player.blockPosition()) ?: return null
        val zone = ZoneLayout.locate(s, player.blockX, player.blockZ)?.zone ?: return null
        return s to zone
    }

    /** Who's in the habitat: residents (home there) and wild visitors (there), grouped by species and form. */
    private class Group(val key: String, val members: MutableList<Pokemon>, val kind: String)

    private fun groups(s: Sanctuary, zone: String): List<Group> {
        val rt = Residents.runtimeOrNull(s.id) ?: return emptyList()
        val out = LinkedHashMap<String, Group>()
        for (r in rt.live.values) {
            if (r.entity.isRemoved || r.home != zone) continue
            val pk = r.pokemon
            val key = "resident|${pk.species.resourceIdentifier}|${pk.form.name}"
            out.getOrPut(key) { Group(key, ArrayList(), "resident") }.members += pk
        }
        for (e in Visitors.entities(s)) {
            if (e.isRemoved) continue
            val hit = ZoneLayout.locate(s, e.blockX, e.blockZ)?.zone
            if (hit != zone) continue
            val pk = e.pokemon
            val kind = if (pk.shiny) "shiny_visitor" else "visitor"
            val key = "$kind|${pk.species.resourceIdentifier}|${pk.form.name}"
            out.getOrPut(key) { Group(key, ArrayList(), kind) }.members += pk
        }
        return out.values.toList()
    }

    /** Which of the PokéNav's lists a group goes in (residents common, visitors uncommon, shiny visitors ultra rare). */
    private fun bucketOf(kind: String) = when (kind) { "resident" -> "common"; "visitor" -> "uncommon"; else -> "ultra-rare" }

    /**
     * SpawnDataHelper.checkPlayerSpawns: the residents and visitors of the habitat you're in, as entries of the
     * [bucket] list. Returns the list to show (the original when you're not in a sanctuary).
     */
    fun spawns(player: ServerPlayer, bucket: String, original: kotlin.Pair<*, *>): kotlin.Pair<*, *> {
        if (!present) return original
        val (s, zone) = where(player) ?: return original
        return runCatching {
            val gs = groups(s, zone).filter { bucketOf(it.kind) == bucket }
            if (gs.isEmpty()) return original
            val total = gs.sumOf { it.members.size }.coerceAtLeast(1)
            val extra = gs.mapNotNull { g -> entry(g, bucket, g.members.size * 100f / total) }
            @Suppress("UNCHECKED_CAST")
            kotlin.Pair(original.first, (original.second as? List<Any?> ?: emptyList()) + extra)
        }.onFailure { CobblemonSanctuary.LOGGER.debug("Cobblenav spawns: {}", it.toString()) }.getOrDefault(original)
    }

    private fun entry(g: Group, bucket: String, chance: Float): Any? {
        val pk = g.members.first()
        val result = Class.forName(P + "resultdata.PokemonSpawnResultData")
        val ctor = result.constructors.firstOrNull { it.parameterCount == 7 } ?: return null
        val aspects = pk.aspects.joinToString(" ")
        val props = PokemonProperties.parse("species=${pk.species.resourceIdentifier} $aspects".trim())
        val levels = g.members.minOf { it.level }..g.members.maxOf { it.level }
        val swimmer = runCatching { pk.form.behaviour.moving.swim.canBreatheUnderwater && !pk.form.behaviour.moving.walk.canWalk }.getOrDefault(false)
        val position = if (swimmer) "submerged" else "grounded"
        val data = ctor.newInstance(pk.asRenderablePokemon(), props, levels, null, null, PokedexEntryProgress.CAUGHT, position)
        val blocks = Class.forName(P + "BlockConditions")
        val noBlocks = { blocks.getConstructor(MutableSet::class.java).newInstance(mutableSetOf<ResourceLocation>()) }
        val spawnData = Class.forName(P + "SpawnData").constructors.first { it.parameterCount == 10 }
            .newInstance("sanctuary:${g.kind}", data, position, bucket, 1f, null, emptyList<Any>(), emptyList<Any>(), noBlocks(), noBlocks())
        return Class.forName(P + "CheckedSpawnData").getConstructor(spawnData.javaClass, Float::class.javaPrimitiveType).newInstance(spawnData, chance)
    }

    /** For the self test: an entry of the PokéNav's list made for [pk], and whether the classes the mixins use are there. */
    fun testEntry(pk: Pokemon): String {
        val e = runCatching { entry(Group("test", mutableListOf(pk), "resident"), "common", 50f) }.getOrElse { return "entry FAILED ($it)" }
        val checks = listOf(
            "SpawnDataHelper.checkPlayerSpawns" to { Class.forName(P + "SpawnDataHelper").methods.any { it.name == "checkPlayerSpawns" } },
            "SpawnDataHelper.nearbySpecies" to { Class.forName(P + "SpawnDataHelper").methods.any { it.name == "nearbySpecies" } },
            "FindPokemonHandler.handle" to { Class.forName("com.metacontent.cobblenav.networking.handler.server.FindPokemonHandler").methods.any { it.name == "handle" } },
            "BestPokemonFinder.select" to { Class.forName("com.metacontent.cobblenav.finder.BestPokemonFinder").methods.any { it.name == "select" } },
            "FoundPokemonPacket" to { Class.forName("com.metacontent.cobblenav.networking.packet.client.FoundPokemonPacket").constructors.any { it.parameterCount == 1 } },
            "PokenavOS.getCanUseContacts" to { Class.forName("com.metacontent.cobblenav.os.PokenavOS").methods.any { it.name == "getCanUseContacts" } },
        ).joinToString(", ") { (n, f) -> "$n=${runCatching { f() }.getOrDefault(false)}" }
        return "entry ${e?.javaClass?.simpleName} (${e?.toString()?.take(120)}); $checks"
    }

    /** SpawnDataHelper.nearbySpecies: the residents' and visitors' species there too (the tracking buttons). */
    fun nearby(player: ServerPlayer, original: Map<ResourceLocation, Set<String>>): Map<ResourceLocation, Set<String>> {
        if (!present) return original
        val (s, zone) = where(player) ?: return original
        val out = original.mapValues { it.value.toMutableSet() }.toMutableMap()
        for (g in groups(s, zone)) for (pk in g.members) out.getOrPut(pk.species.resourceIdentifier) { mutableSetOf() } += bucketOf(g.kind)
        return out
    }

    /** Is [player] in a sanctuary (where the PokéNav's arrow is answered here)? */
    fun inSanctuary(player: ServerPlayer): Boolean = present && runCatching { SanctuaryDimension.isSanctuary(player.serverLevel()) }.getOrDefault(false)

    /**
     * FindPokemonHandler.handle, in a sanctuary: the PokéNav's arrow also points at residents and visitors (it only
     * looks for wild Pokémon). Always answers (with nothing found, as it would).
     */
    fun find(player: ServerPlayer, packet: Any): Boolean {
        if (!present) return false
        return runCatching {
            val species = packet.javaClass.getMethod("getSpecies").invoke(packet) as String
            @Suppress("UNCHECKED_CAST")
            val aspects = packet.javaClass.getMethod("getAspects").invoke(packet) as Set<String>
            val box = AABB.ofSize(player.position(), 256.0, 128.0, 256.0)
            val found = player.serverLevel().getEntitiesOfClass(PokemonEntity::class.java, box) { e ->
                e.pokemon.species.name == species && e.pokemon.aspects.containsAll(aspects)
            }
            val finder = Class.forName("com.metacontent.cobblenav.finder.BestPokemonFinder")
            val inst = finder.getField("INSTANCE").get(null)
            val select = finder.methods.first { it.name == "select" && it.parameterCount in 2..3 }
            val best = if (select.parameterCount == 3) select.invoke(inst, found, player, player.serverLevel()) else select.invoke(inst, found, player)
            val pkt = Class.forName("com.metacontent.cobblenav.networking.packet.client.FoundPokemonPacket").constructors.first { it.parameterCount == 1 }.newInstance(best)
            pkt.javaClass.getMethod("sendToPlayer", ServerPlayer::class.java).invoke(pkt, player)
            true
        }.onFailure { CobblemonSanctuary.LOGGER.debug("Cobblenav find: {}", it.toString()) }.getOrDefault(false)
    }

    /** Contacts: the owners of the sanctuaries [player] has visited (name, open to visitors, entry fee, online). */
    fun contacts(player: ServerPlayer): net.minecraft.nbt.CompoundTag {
        val list = net.minecraft.nbt.ListTag()
        for ((_, s) in Sanctuaries.all(player.server)) {
            if (player.uuid !in s.guests || s.owner == player.uuid) continue
            list.add(net.minecraft.nbt.CompoundTag().also {
                it.putString("n", s.ownerName)
                it.putBoolean("open", s.openToVisitors)
                it.putBoolean("on", player.server.playerList.getPlayer(s.owner) != null)
                it.putInt("fee", if (CobbleDollars.present) s.entryFee else 0)
                it.putInt("res", Residents.runtimeOrNull(s.id)?.roster?.size ?: 0)
            })
        }
        return com.rickygamer28.sanctuary.life.Spectacles.tag("contacts") { put("l", list) }
    }
}
