package com.rickygamer28.sanctuary.ui

import com.rickygamer28.sanctuary.SanctuaryConfig as C
import net.minecraft.nbt.CompoundTag
import net.minecraft.nbt.ListTag
import net.minecraft.server.level.ServerPlayer
import net.neoforged.neoforge.common.ModConfigSpec

/** The Settings tab: the server's main options, changeable in game by the host (single-player) or an op. */
object Settings {
    class Setting(val group: String, val label: String, val value: ModConfigSpec.ConfigValue<*>, val min: Double = 0.0, val max: Double = 1.0, val step: Double = 1.0)

    val ALL: List<Setting> by lazy { listOf(
        Setting("Residents", "Out at once (Small)", C.spawnCapSmall, 10.0, 600.0, 10.0),
        Setting("Residents", "Out at once (Medium)", C.spawnCapMedium, 10.0, 600.0, 10.0),
        Setting("Residents", "Out at once (Large)", C.spawnCapLarge, 10.0, 600.0, 10.0),
        Setting("Residents", "Out at once (Huge)", C.spawnCapHuge, 10.0, 600.0, 10.0),
        Setting("Residents", "Personalities", C.personalities),
        Setting("Residents", "Greetings", C.greetings),
        Setting("Residents", "Friendship speed", C.friendshipRate, 0.0, 5.0, 0.25),
        Setting("Residents", "Life while you're away", C.awayLife),
        Setting("Mega & forms", "Mega Evolution", C.megaEnabled),
        Setting("Mega & forms", "Other form changes", C.formsEnabled),
        Setting("Mega & forms", "Megas need their stone held", C.megaNeedsStone),
        Setting("Mega & forms", "Chance in a play-fight", C.megaChance, 0.0, 1.0, 0.05),
        Setting("Mega & forms", "Shortest time in a form (s)", C.megaMinSeconds, 5.0, 600.0, 5.0),
        Setting("Mega & forms", "Longest time in a form (s)", C.megaMaxSeconds, 5.0, 600.0, 5.0),
        Setting("Families", "Eggs", C.eggsEnabled),
        Setting("Families", "Egg chance", C.eggChance, 0.0, 1.0, 0.05),
        Setting("Families", "Closeness for a family", C.familyFriendship, 0.0, 100.0, 5.0),
        Setting("Families", "Most eggs in the Nest", C.maxEggs, 0.0, 200.0, 5.0),
        Setting("Valley Heart", "Requests", C.requestsEnabled),
        Setting("Valley Heart", "Requests open at once", C.requestMax, 1.0, 10.0, 1.0),
        Setting("Valley Heart", "Minutes between requests", C.requestMinutes, 1.0, 120.0, 1.0),
        Setting("Evolution", "Evolve in the sanctuary", C.evolveInSanctuary),
        Setting("Evolution", "Friendship needed", C.evolveFriendship, 0.0, 255.0, 5.0),
        Setting("Visitors", "Wild visitors", C.visitorsEnabled),
        Setting("Visitors", "Visitors a day", C.visitorsPerDay, 0.05, 10.0, 0.25),
        Setting("Basket", "Gathering Basket", C.basketEnabled),
        Setting("Basket", "Minutes between finds", C.basketMinutes, 1.0, 60.0, 1.0),
        Setting("Basket", "Room for each item", C.basketItemCap, 8.0, 1024.0, 8.0),
        Setting("World", "Habitat atmosphere", C.atmosphere),
        Setting("World", "No wild Pokémon spawning", C.blockWildSpawns),
        Setting("World", "No NPC trainers spawning", C.blockTrainerSpawns),
        Setting("World", "Play-fights give XP", C.playFightXp),
        Setting("World", "Quiet building (whole chunks)", C.quietBuild),
    ) + (if (com.rickygamer28.sanctuary.life.Expeditions.present) listOf(
        Setting("Expeditions", "Home habitat bonus (%)", C.expeditionHomeBonus, 0.0, 100.0, 5.0),
        Setting("Expeditions", "Loot goes to the basket", C.expeditionLootToBasket),
    ) else emptyList()) + (if (com.rickygamer28.sanctuary.compat.TrainerVisits.present) listOf(
        Setting("Trainers", "Trainers visit the town", C.trainerVisits),
        Setting("Trainers", "Trainer visits a day", C.trainerVisitsPerDay, 0.1, 10.0, 0.25),
        Setting("Trainers", "Minutes a trainer stays", C.trainerVisitMinutes, 1.0, 60.0, 1.0),
    ) else emptyList()) + (if (com.rickygamer28.sanctuary.compat.CobbreedingBridge.present) listOf(
        Setting("Cobbreeding", "Babies inherit its way", C.familiesCobbreeding),
    ) else emptyList()) + (if (com.rickygamer28.sanctuary.compat.ProjectFusionBridge.present) listOf(
        Setting("Project Fusion", "Fusion egg chance", C.fusionEggChance, 0.0, 1.0, 0.05),
        Setting("Project Fusion", "Fusion visitor chance", C.fusionVisitorChance, 0.0, 1.0, 0.05),
        Setting("Project Fusion", "Basket finds from fusions", C.fusionBasketFinds),
    ) else emptyList()) + (if (com.rickygamer28.sanctuary.compat.ShadowedHearts.present) listOf(
        Setting("Shadowed Hearts", "Hearts open in the valley", C.shadowHearts),
    ) else emptyList()) + (if (com.rickygamer28.sanctuary.compat.RaidDens.present) listOf(
        Setting("Raid Dens", "Raid crystals in habitats", C.raidCrystals),
        Setting("Raid Dens", "Raid crystal chance %", C.raidCrystalChance, 0.0, 100.0, 5.0),
        Setting("Raid Dens", "Recovery after raids", C.raidRecovery),
    ) else emptyList()) + (if (com.rickygamer28.sanctuary.compat.CobbleDollars.present) listOf(
        Setting("CobbleDollars", "Sell from the basket", C.basketSelling),
        Setting("CobbleDollars", "Contest prize", C.contestPrize, 0.0, 100000.0, 50.0),
        Setting("CobbleDollars", "Highest entry fee", C.maxEntryFee, 0.0, 1000000.0, 50.0),
        Setting("CobbleDollars", "Town merchant", C.townMerchant),
    ) else emptyList()) + (if (com.rickygamer28.sanctuary.compat.SizeMods.present) listOf(
        Setting("Size mods", "Size contests", C.sizeContests),
        Setting("Size mods", "Babies take after parents", C.sizeInheritance),
    ) else emptyList()) + (if (com.rickygamer28.sanctuary.compat.FtbBridge.teams) listOf(
        Setting("FTB Teams", "Teams can live in sanctuaries", C.ftbTeamMembers),
    ) else emptyList()) + (if (com.rickygamer28.sanctuary.compat.Furniture.present) listOf(
        Setting("CobbleFurnies", "Furniture in the valley", C.furniture),
    ) else emptyList()) + (if (com.rickygamer28.sanctuary.compat.Workers.present) listOf(
        Setting(com.rickygamer28.sanctuary.compat.Workers.mods, "Residents work", C.workers),
        Setting(com.rickygamer28.sanctuary.compat.Workers.mods, "How often they find things", C.workerRate, 0.0, 10.0, 0.25),
    ) else emptyList()) + (if (com.rickygamer28.sanctuary.compat.MoonEvents.present) listOf(
        Setting("Enhanced Celestials", "Moons over the valley", C.moonEvents),
        Setting("Enhanced Celestials", "Shiny eggs under a Blue Moon", C.moonShinyEggs),
    ) else emptyList()) + (if (com.rickygamer28.sanctuary.compat.ShinyDays.present) listOf(
        Setting("Shiny Days", "Shiny Days in the valley", C.shinyDays),
    ) else emptyList()) + listOf(
        Setting("Legends", "Rare finds from legendaries", C.legendFinds),
        Setting("Legends", "Shrines for legendaries", C.legendShrines),
    ) + (if (com.rickygamer28.sanctuary.compat.PastureLootBridge.present) listOf(
        Setting("Pasture Loot", "Its rules for the basket", C.basketPastureLoot),
    ) else emptyList()) }

    fun allowed(player: ServerPlayer) = player.hasPermissions(2) || player.server.isSingleplayerOwner(player.gameProfile)

    fun data(player: ServerPlayer, t: CompoundTag) {
        t.put("settings", ListTag().also { l ->
            for ((i, st) in ALL.withIndex()) l.add(CompoundTag().also { c ->
                c.putInt("i", i)
                c.putString("group", st.group)
                c.putString("label", st.label)
                when (val v = st.value.get()) {
                    is Boolean -> { c.putString("kind", "bool"); c.putBoolean("on", v) }
                    is Int -> { c.putString("kind", "int"); c.putDouble("v", v.toDouble()) }
                    is Double -> { c.putString("kind", "double"); c.putDouble("v", v) }
                    else -> c.putString("kind", "other")
                }
                c.putDouble("step", st.step)
            })
        })
    }

    /** Changes setting [index]: toggles it, or steps it up or down. */
    @Suppress("UNCHECKED_CAST")
    fun change(player: ServerPlayer, index: Int, up: Boolean) {
        if (!allowed(player)) return
        val st = ALL.getOrNull(index) ?: return
        when (val v = st.value.get()) {
            is Boolean -> (st.value as ModConfigSpec.ConfigValue<Boolean>).set(!v)
            is Int -> (st.value as ModConfigSpec.ConfigValue<Int>).set((v + if (up) st.step.toInt() else -st.step.toInt()).coerceIn(st.min.toInt(), st.max.toInt()))
            is Double -> (st.value as ModConfigSpec.ConfigValue<Double>).set(Math.round(((v + if (up) st.step else -st.step).coerceIn(st.min, st.max)) * 1000) / 1000.0)
        }
        st.value.save()
    }
}
