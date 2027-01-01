package com.rickygamer28.sanctuary.ui

import com.rickygamer28.sanctuary.SanctuaryConfig as C
import com.rickygamer28.sanctuary.data.Sanctuary
import net.minecraft.nbt.CompoundTag
import net.minecraft.nbt.ListTag
import net.neoforged.neoforge.common.ModConfigSpec

/**
 * What a sanctuary's owner can turn off in their own valley, from its Home page: the parts of valley life that are a
 * matter of taste (eggs, megas, visitors…). Numbers, limits and world rules stay the server's (the Settings tab), and
 * so does the last word: what the server has off is off in every valley, whatever its owner chose.
 */
object ValleyOptions {
    class Option(val key: String, val label: String, val what: String, val server: () -> Boolean)

    private fun on(v: ModConfigSpec.ConfigValue<Boolean>) = runCatching { v.get() }.getOrDefault(true)

    val ALL: List<Option> by lazy { listOf(
        Option("eggs", "Eggs", "Partners have eggs in the Nest", { on(C.eggsEnabled) }),
        Option("evolve", "Evolving", "Residents evolve on their own", { on(C.evolveInSanctuary) }),
        Option("mega", "Megas", "Mega Evolution in play-fights", { on(C.megaEnabled) }),
        Option("forms", "Forms", "Other form changes in play-fights", { on(C.formsEnabled) }),
        Option("requests", "Requests", "Residents ask for things", { on(C.requestsEnabled) }),
        Option("visitors", "Visitors", "Wild Pokémon come to visit", { on(C.visitorsEnabled) }),
        Option("greetings", "Greetings", "Residents greet you when you come", { on(C.greetings) }),
        Option("shows", "World events", "Eruptions, auroras, meteor showers and the other events", { true }),
        Option("habitatbuildings", "Habitat buildings", "Cabins, camps, a lighthouse, igloos and more go up in the habitats with Blooming Valley, and an arch where each route comes in", { true }),
    ) + (if (com.rickygamer28.sanctuary.compat.TrainerVisits.present) listOf(
        Option("trainers", "Trainers", "Trainers visit the town", { on(C.trainerVisits) }),
    ) else emptyList()) + (if (com.rickygamer28.sanctuary.compat.ProjectFusionBridge.present) listOf(
        Option("fusioneggs", "Fusion eggs", "Some eggs hatch as a fusion of both parents (off until you turn it on)",
            { on(C.eggsEnabled) && runCatching { C.fusionEggChance.get() > 0.0 }.getOrDefault(false) }),
    ) else emptyList()) + (if (com.rickygamer28.sanctuary.compat.ShadowedHearts.present) listOf(
        Option("shadows", "Shadow hearts", "Shadow residents' hearts open slowly here, they keep to themselves, and the Relic Shrine goes up in the town", { on(C.shadowHearts) }),
    ) else emptyList()) + (if (com.rickygamer28.sanctuary.compat.RaidDens.present) listOf(
        Option("raids", "Raid crystals", "Now and then a raid crystal of a habitat's type comes up in it, for a day", { on(C.raidCrystals) }),
    ) else emptyList()) + (if (com.rickygamer28.sanctuary.compat.Workers.present) listOf(
        Option("workers", "Workers", "Residents with a ${com.rickygamer28.sanctuary.compat.Workers.mods} job work at job spots and bring finds to the basket", { on(C.workers) }),
    ) else emptyList()) + (if (com.rickygamer28.sanctuary.compat.CobbleDollars.present) listOf(
        Option("merchant", "Town merchant", "A Cobble Merchant keeps a stall in the town", { on(C.townMerchant) }),
    ) else emptyList()) + (if (com.rickygamer28.sanctuary.world.ModBuildings.anyMod) listOf(
        Option("modbuildings", "Mod buildings", "Ready-made buildings for your mods go up in the town: " +
            com.rickygamer28.sanctuary.world.ModBuildings.names().joinToString(", "), { true }),
    ) else emptyList()) }

    /** A sky show, and the habitat it happens in (null: anywhere / the town). */
    class Show(val key: String, val label: String, val zone: String?)

    /** Each show the owner can turn off on its own (with "World events" on). */
    val SHOWS = listOf(
        Show("eruption", "Eruptions", "fire"), Show("geysers", "Geysers", "fire"),
        Show("aurora", "Auroras", "ice"), Show("meteors", "Meteor showers", null),
        Show("sandstorm", "Sandstorms", "ground"), Show("storm", "Thunderstorms", "electric"),
        Show("fireflies", "Fireflies", "grass"), Show("rain", "Rainstorms", "water"), Show("whirl", "Whirlpools", "water"),
        Show("slide", "Rockslides", "rock"), Show("bloom", "Crystal blooms", "rock"),
        Show("flight", "Dragon flights", "dragon"), Show("hoard", "Dragon hoards", "dragon"),
        Show("wisps", "Wisps", "ghost"), Show("fog", "Fog", "ghost"),
        Show("petals", "Petal storms", "fairy"), Show("moonbloom", "Moon blooms", "fairy"),
        Show("lanterns", "Lanterns", null), Show("fireworks", "Fireworks", null), Show("legend", "Legend visits", null),
    ) + (if (com.rickygamer28.sanctuary.compat.ProjectFusionBridge.present) listOf(Show("helix", "Helix Night", null)) else emptyList()) +
        (if (com.rickygamer28.sanctuary.compat.RaidDens.present) listOf(Show("raidnight", "Raid Nights", null)) else emptyList())

    /** May the show [key] happen in this valley (its owner hasn't turned it, or all shows, off)? */
    fun showOn(s: Sanctuary, key: String) = s.on("shows") && s.on("show:$key")

    /** What visitors may be allowed to do with the residents. */
    val GUEST = listOf("pet" to "Pet", "feed" to "Feed", "ride" to "Ride")

    /** For the Home page: each option, whether it's on here, and whether the server allows it at all. */
    fun data(s: Sanctuary, t: CompoundTag) {
        t.put("valleyOptions", ListTag().also { l ->
            for (o in ALL) l.add(CompoundTag().also {
                it.putString("k", o.key)
                it.putString("label", o.label)
                it.putString("what", o.what)
                it.putBoolean("on", s.on(o.key))
                it.putBoolean("server", o.server())
            })
        })
        // the shows of the habitats that are awake (with fireflies, the poison marsh's too)
        t.put("shows", ListTag().also { l ->
            for (sh in SHOWS) {
                if (sh.zone != null && sh.zone !in s.unlocked && !(sh.key == "fireflies" && "poison" in s.unlocked)) continue
                l.add(CompoundTag().also { it.putString("k", sh.key); it.putString("label", sh.label); it.putBoolean("on", s.on("show:${sh.key}")) })
            }
        })
        t.put("guests", ListTag().also { l ->
            for ((k, label) in GUEST) l.add(CompoundTag().also { it.putString("k", k); it.putString("label", label); it.putBoolean("on", k in s.guestAllow) })
        })
    }

    /** A show switched on or off here. */
    fun toggleShow(s: Sanctuary, key: String): String? {
        val sh = SHOWS.firstOrNull { it.key == key } ?: return null
        return if (s.ownerOff.remove("show:$key")) "${sh.label}: on in this valley." else { s.ownerOff += "show:$key"; "${sh.label}: off in this valley." }
    }

    /** What visitors may do, switched. */
    fun toggleGuest(s: Sanctuary, key: String): String? {
        val label = GUEST.firstOrNull { it.first == key }?.second ?: return null
        return if (s.guestAllow.remove(key)) "Visitors may no longer ${label.lowercase()} residents." else { s.guestAllow += key; "Visitors may ${label.lowercase()} residents now." }
    }

    /** The owner switches [key] on or off here. Returns what to tell them. */
    fun toggle(s: Sanctuary, key: String): String? {
        val o = ALL.firstOrNull { it.key == key } ?: return null
        if (!o.server()) return "${o.label} is turned off on this server."
        if (key in Sanctuary.DEFAULT_OFF)
            return if (s.ownerOff.remove("+$key")) "${o.label}: off in this valley." else { s.ownerOff += "+$key"; "${o.label}: on in this valley." }
        return if (s.ownerOff.remove(key)) "${o.label}: on in this valley." else { s.ownerOff += key; "${o.label}: off in this valley." }
    }
}
