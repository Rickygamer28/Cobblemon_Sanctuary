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
    ) + (if (com.rickygamer28.sanctuary.compat.TrainerVisits.present) listOf(
        Option("trainers", "Trainers", "Trainers visit the town", { on(C.trainerVisits) }),
    ) else emptyList()) }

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
    }

    /** The owner switches [key] on or off here. Returns what to tell them. */
    fun toggle(s: Sanctuary, key: String): String? {
        val o = ALL.firstOrNull { it.key == key } ?: return null
        if (!o.server()) return "${o.label} is turned off on this server."
        return if (s.ownerOff.remove(key)) "${o.label}: on in this valley." else { s.ownerOff += key; "${o.label}: off in this valley." }
    }
}
