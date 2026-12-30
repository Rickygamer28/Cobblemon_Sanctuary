package com.rickygamer28.sanctuary.compat

import com.cobblemon.mod.common.api.Priority
import com.cobblemon.mod.common.pokemon.Pokemon
import com.rickygamer28.sanctuary.CobblemonSanctuary
import com.rickygamer28.sanctuary.Sanctuaries
import com.rickygamer28.sanctuary.SanctuaryConfig
import com.rickygamer28.sanctuary.data.Sanctuary
import com.rickygamer28.sanctuary.life.Requests
import com.rickygamer28.sanctuary.life.Residents
import com.rickygamer28.sanctuary.life.SanctuaryRuntime
import com.rickygamer28.sanctuary.world.ZoneLayout
import com.rickygamer28.sanctuary.Platform
import net.minecraft.ChatFormatting
import net.minecraft.core.BlockPos
import net.minecraft.core.registries.BuiltInRegistries
import net.minecraft.network.chat.Component
import net.minecraft.resources.ResourceLocation
import net.minecraft.server.level.ServerLevel
import net.minecraft.server.level.ServerPlayer
import net.minecraft.world.level.block.Block
import net.minecraft.world.level.block.Blocks
import net.minecraft.world.level.block.state.BlockState
import net.minecraft.world.level.block.state.properties.Property
import net.minecraft.world.level.levelgen.Heightmap
import java.util.UUID

/**
 * Cobblemon Raid Dens. In the valley:
 *  - a Pokémon won from a raid is a Raid champion (shown on its page, with the raid's stars);
 *  - Pokémon back from a raid (those in the party when it was won) recover in the valley for a day: healed, and fonder
 *    of their trainer faster;
 *  - now and then a raid crystal of a habitat's type comes up in it for a day, its stars by the Valley Heart's level;
 *  - Raid Night: under the crystal's beam, the residents of its type gather round it in rings of its colour.
 * Raid Dens is reached by reflection (its events and its crystal block), so nothing is needed without it.
 */
object RaidDens {
    const val CRYSTAL = "cobblemonraiddens:raid_crystal_block"
    /** In each Pokémon's own data: the raid it was won from (its stars, the boss), and when it last helped win one. */
    private const val TIER = "SanctuaryRaidTier"
    private const val BOSS = "SanctuaryRaidBoss"
    private const val WON_AT = "SanctuaryRaidAt"
    /** How long a Pokémon back from a raid recovers (an in-game day). */
    const val RECOVERY = 24000L

    val present: Boolean by lazy { runCatching { Platform.current.isModLoaded("cobblemonraiddens") }.getOrDefault(false) }

    private val crystalBlock: Block? by lazy {
        BuiltInRegistries.BLOCK.get(ResourceLocation.parse(CRYSTAL)).takeIf { it != Blocks.AIR }
    }

    /** The stars of the last raid each player won (for the Pokémon they're given straight after). */
    private val lastWin = HashMap<UUID, Pair<Int, String>>()
    @Volatile private var hooked = false

    /** Listens to Raid Dens' events (once). */
    fun hook() {
        if (!present || hooked) return
        runCatching {
            val events = Class.forName("com.necro.raid.dens.common.events.RaidEvents")
            subscribe(events.getField("RAID_BATTLE_END").get(null)) { e -> runCatching { battleEnd(e) } }
            subscribe(events.getField("REWARD_POKEMON").get(null)) { e -> runCatching { reward(e) } }
            hooked = true
            CobblemonSanctuary.LOGGER.info("Sanctuary: Raid Dens found, raid champions and raid crystals are on")
        }.onFailure { CobblemonSanctuary.LOGGER.warn("Raid Dens is here, but not a version the sanctuary knows: {}", it.toString()) }
    }

    private fun subscribe(observable: Any, handler: (Any) -> Unit) {
        // (the one taking a Kotlin function: there's a Java-style one too)
        val m = observable.javaClass.methods.first { it.name == "subscribe" && it.parameterCount == 2 && it.parameterTypes[0] == Priority::class.java &&
            it.parameterTypes[1].isAssignableFrom(kotlin.jvm.functions.Function1::class.java) }
        m.invoke(observable, Priority.NORMAL, { e: Any -> handler(e); Unit } as kotlin.jvm.functions.Function1<Any, Unit>)
    }

    private fun call(o: Any, name: String): Any? = o.javaClass.getMethod(name).invoke(o)

    /** A raid battle ended: on a win, the party is back from a raid (and the stars are kept for the reward). */
    private fun battleEnd(e: Any) {
        if (call(e, "isWin") != true) return
        val player = call(e, "player") as? ServerPlayer ?: return
        val boss = call(e, "raidBoss")
        val tier = boss?.let { b -> runCatching { (call(b, "getTier") as Enum<*>).ordinal + 1 }.getOrNull() } ?: 0
        val name = runCatching { bossName(boss) }.getOrDefault("")
        lastWin[player.uuid] = tier to name
        val now = player.server.overworld().gameTime
        runCatching { com.cobblemon.mod.common.Cobblemon.storage.getParty(player).forEach { it.persistentData.putLong(WON_AT, now) } }
    }

    /** The raid boss's species name. */
    private fun bossName(boss: Any?): String {
        if (boss == null) return ""
        runCatching { (call(boss, "getDisplaySpecies") as? com.cobblemon.mod.common.pokemon.Species)?.translatedName?.string }.getOrNull()?.let { return it }
        val species = runCatching { call(boss, "getBoss")?.let { call(it, "getSpecies") as? String } }.getOrNull() ?: return ""
        return species.substringAfter(':').replaceFirstChar { it.uppercase() }
    }

    /** A player was given the raid's Pokémon: it's a Raid champion. */
    private fun reward(e: Any) {
        val player = call(e, "getPlayer") as? ServerPlayer ?: return
        val pk = call(e, "getPokemon") as? Pokemon ?: return
        val (tier, boss) = lastWin[player.uuid] ?: (0 to "")
        pk.persistentData.putInt(TIER, tier.coerceAtLeast(1))
        if (boss.isNotEmpty()) pk.persistentData.putString(BOSS, boss)
        pk.persistentData.putLong(WON_AT, player.server.overworld().gameTime)
    }

    /** For its page: "Raid champion ★★★★" (null: it wasn't won from a raid). */
    fun champion(pk: Pokemon): String? {
        val t = pk.persistentData.getInt(TIER).takeIf { it > 0 } ?: return null
        return "Raid champion " + "★".repeat(t.coerceAtMost(7))
    }

    /** Is it back from a raid and still recovering? */
    fun recovering(pk: Pokemon, now: Long): Boolean {
        if (!present || !SanctuaryConfig.raidRecovery.get()) return false
        val at = pk.persistentData.getLong(WON_AT).takeIf { it > 0 } ?: return false
        return now - at in 0 until RECOVERY
    }

    fun ready() = hooked

    /** For the self test. */
    fun testMark(pk: Pokemon, tier: Int, now: Long) { pk.persistentData.putInt(TIER, tier); pk.persistentData.putLong(WON_AT, now) }

    // ------------------------------------------------------------------ in the valley

    /** Called every second for each sanctuary. */
    fun tick(level: ServerLevel, s: Sanctuary, rt: SanctuaryRuntime, now: Long, players: List<ServerPlayer>) {
        if (!present) return
        if ((now / 20L + (s.id.hashCode() and 31)) % 60L != 0L) return
        val gameNow = level.server.overworld().gameTime
        // back from a raid: healed, and fonder of their trainer a little faster
        if (runCatching { SanctuaryConfig.raidRecovery.get() }.getOrDefault(true)) for (r in rt.live.values) {
            val pk = r.pokemon
            if (!recovering(pk, gameNow)) continue
            if (pk.currentHealth < pk.maxHealth || pk.status != null) runCatching { pk.heal() }
            if (level.random.nextInt(2) == 0) runCatching { pk.incrementFriendship(1) }
            com.rickygamer28.sanctuary.life.Effects.hearts(r.entity)
        }
        crystalTick(level, s, players, now)
    }

    // the raid crystal: up for a day in a habitat, then gone (never in the middle of a raid)
    private fun crystalTick(level: ServerLevel, s: Sanctuary, players: List<ServerPlayer>, now: Long) {
        if (s.raidDenZone.isNotEmpty()) {
            val p = BlockPos.of(s.raidDen)
            if (!level.hasChunk(p.x shr 4, p.z shr 4)) return
            val st = level.getBlockState(p)
            val here = isCrystal(st)
            val off = !on(s)
            val noBoss = here && now - (s.raidDenUntil - RECOVERY) > 20L * 90 && bossId(level, p) == null
            // (and once its raid has been won, Raid Dens puts it out: it goes)
            val spent = here && st.properties.firstOrNull { it.name == "is_active" }?.let { st.getValue(it) == false } == true
            if (!here || ((now >= s.raidDenUntil || off || noBoss || spent) && !inProgress(level, p))) {
                if (here) level.setBlock(p, Blocks.AIR.defaultBlockState(), Block.UPDATE_CLIENTS)
                s.raidDenZone = ""
                Sanctuaries.data(level).setDirty()
            }
            return
        }
        if (!on(s) || players.isEmpty()) return
        val day = (level.dayTime / 24000L).toInt()
        if ((s.stats["raidDay"] ?: -1) == day) return
        s.stats["raidDay"] = day
        val chance = runCatching { SanctuaryConfig.raidCrystalChance.get() }.getOrDefault(25)
        if (level.random.nextInt(100) >= chance) return
        place(level, s, null, now)
    }

    private fun on(s: Sanctuary) = present && runCatching { SanctuaryConfig.raidCrystals.get() }.getOrDefault(true) && s.on("raids")

    private fun isCrystal(st: BlockState) = crystalBlock != null && st.`is`(crystalBlock!!)

    /** How many stars the valley's raids have: more as the Valley Heart grows (1 to 6). */
    fun tierFor(s: Sanctuary) = (1 + Requests.level(s) / 3).coerceIn(1, 6)

    /** The habitats a raid crystal can come up in (awake, and of a type Raid Dens knows). */
    private fun zones(s: Sanctuary): List<String> = s.unlocked.filter { it != ZoneLayout.HUB && it in s.habitats && it in RAID_TYPES }

    private val RAID_TYPES = setOf("normal", "fire", "water", "grass", "electric", "ice", "fighting", "poison", "ground", "flying",
        "psychic", "bug", "rock", "ghost", "dragon", "dark", "steel", "fairy")

    /**
     * Puts a raid crystal up in [zone] (or a habitat picked at random). Returns what happened, for the command; null
     * when it's up.
     */
    fun place(level: ServerLevel, s: Sanctuary, zone: String?, now: Long): String? {
        val block = crystalBlock ?: return "Raid Dens' crystal isn't here."
        if (s.raidDenZone.isNotEmpty()) return "A raid crystal is already up in the ${Residents.zoneName(s.raidDenZone)}."
        val z = zone ?: zones(s).randomOrNull() ?: return "No habitat here can have a raid crystal yet."
        if (z !in RAID_TYPES || z !in s.habitats) return "The ${Residents.zoneName(z)} can't have a raid crystal."
        // (the most stars it can have, among those Raid Dens has a boss of this type for)
        val tier = (tierFor(s) downTo 1).firstOrNull { hasBoss(level, it, z) } ?: return "Raid Dens has no ${z} raid boss."
        val spot = spot(level, s, z) ?: return "Couldn't find open ground in the ${Residents.zoneName(z)} (is it loaded?)."
        var st = block.defaultBlockState()
        st = set(st, "raid_type", z)
        st = set(st, "raid_tier", "tier_" + TIERS[tier - 1])
        st = set(st, "cycle_mode", "lock_both")
        st = set(st, "can_reset", "false")
        st = set(st, "is_natural", "false")
        st = set(st, "is_active", "true")
        level.setBlock(spot, st, Block.UPDATE_ALL)
        s.raidDen = spot.asLong()
        s.raidDenZone = z
        s.raidDenUntil = now + RECOVERY
        val text = "A $tier★ raid crystal came up in the ${Residents.zoneName(z)}!"
        s.logEvent(text)
        Sanctuaries.data(level).setDirty()
        for (p in level.players()) if (s.isMember(p.uuid) && Sanctuaries.at(level, p.blockPosition())?.id == s.id)
            (p as ServerPlayer).displayClientMessage(Component.literal("✦ $text").withStyle(ChatFormatting.LIGHT_PURPLE), false)
        return null
    }

    private val TIERS = listOf("one", "two", "three", "four", "five", "six", "seven")

    /** Has Raid Dens a raid boss of [type] with [tier] stars (for this dimension's weights)? Unknown: yes. */
    private fun hasBoss(level: ServerLevel, tier: Int, type: String): Boolean = runCatching {
        val reg = Class.forName("com.necro.raid.dens.common.registry.CustomRaidRegistries").getField("RAID_REGISTRY").get(null)
        val tierCls = Class.forName("com.necro.raid.dens.common.data.raid.RaidTier")
        val typeCls = Class.forName("com.necro.raid.dens.common.data.raid.RaidType")
        val t = tierCls.getMethod("valueOf", String::class.java).invoke(null, "TIER_" + TIERS[tier - 1].uppercase())
        val ty = typeCls.getMethod("valueOf", String::class.java).invoke(null, type.uppercase())
        val m = reg.javaClass.getMethod("getRandomRaidBoss", net.minecraft.util.RandomSource::class.java, net.minecraft.world.level.Level::class.java, tierCls, typeCls, String::class.java, java.lang.Boolean::class.java)
        m.invoke(reg, level.random, level, t, ty, null, null) != null
    }.getOrDefault(true)

    private fun <T : Comparable<T>> setTyped(st: BlockState, p: Property<T>, value: String): BlockState =
        p.getValue(value).map { st.setValue(p, it) }.orElse(st)

    private fun set(st: BlockState, name: String, value: String): BlockState {
        val p = st.properties.firstOrNull { it.name == name } ?: return st
        return setTyped(st, p, value)
    }

    /** Open, level ground in [zone]: no water, room above, away from the valley's own things. */
    private fun spot(level: ServerLevel, s: Sanctuary, zone: String): BlockPos? {
        val r = level.random
        repeat(30) {
            val (x, z) = ZoneLayout.randomPoint(s, zone, r) ?: return@repeat
            if (!level.hasChunk(x shr 4, z shr 4)) return@repeat
            val hit = ZoneLayout.locate(s, x, z) ?: return@repeat
            if (hit.zone != zone || hit.dist > s.size.radius - 12) return@repeat
            val y = level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, x, z)
            val p = BlockPos(x, y, z)
            val below = level.getBlockState(p.below())
            if (!below.isFaceSturdy(level, p.below(), net.minecraft.core.Direction.UP) || !below.fluidState.isEmpty) return@repeat
            if ((0..3).any { dy -> !level.getBlockState(p.above(dy)).let { it.isAir || it.canBeReplaced() && it.fluidState.isEmpty } }) return@repeat
            // (a little flat round it)
            val flat = listOf(-2 to 0, 2 to 0, 0 to -2, 0 to 2).all { (dx, dz) -> kotlin.math.abs(level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, x + dx, z + dz) - y) <= 1 }
            if (!flat) return@repeat
            return p
        }
        return null
    }

    private fun entity(level: ServerLevel, p: BlockPos): Any? = level.getBlockEntity(p)?.takeIf { it.javaClass.simpleName == "RaidCrystalBlockEntity" }

    private fun inProgress(level: ServerLevel, p: BlockPos): Boolean =
        entity(level, p)?.let { be -> runCatching { call(be, "isInProgress") == true }.getOrDefault(true) } ?: false

    private fun bossOf(level: ServerLevel, p: BlockPos): Any? = entity(level, p)?.let { be -> runCatching { call(be, "getRaidBoss") }.getOrNull() }

    /** The id of the boss its crystal has (set as soon as it's picked, before Raid Dens has loaded the boss itself). */
    private fun bossId(level: ServerLevel, p: BlockPos): Any? = entity(level, p)?.let { be -> runCatching { call(be, "getRaidBossLocation") }.getOrNull() }

    /** The raid crystal that's up in this valley, its habitat (for Raid Night), and its boss's name. */
    fun crystal(level: ServerLevel, s: Sanctuary): Triple<BlockPos, String, String?>? {
        if (s.raidDenZone.isEmpty()) return null
        val p = BlockPos.of(s.raidDen)
        if (!level.hasChunk(p.x shr 4, p.z shr 4) || !isCrystal(level.getBlockState(p))) return null
        val name = bossOf(level, p)?.let { b -> runCatching { bossName(b) }.getOrNull() }
        return Triple(p, s.raidDenZone, name)
    }

    /** For the self test: is the crystal there, with a boss of its type? */
    fun testCrystal(level: ServerLevel, s: Sanctuary): String {
        val c = crystal(level, s) ?: return if (s.raidDenZone.isEmpty()) "none" else BlockPos.of(s.raidDen).let { p ->
            "NOT THERE: ${s.raidDenZone} at ${p.toShortString()} is ${BuiltInRegistries.BLOCK.getKey(level.getBlockState(p).block)} (loaded ${level.hasChunk(p.x shr 4, p.z shr 4)})"
        }
        val st = level.getBlockState(c.first)
        val props = st.properties.joinToString(",") { "${it.name}=${st.getValue(it)}" }
        return "${c.second} at ${c.first.toShortString()} [$props] boss ${bossId(level, c.first)} ${c.third ?: ""}"
    }

    /** For the self test: which star tiers have a boss, for a few types. */
    fun testBosses(level: ServerLevel): String = listOf("fire", "water", "grass", "dragon", "fairy").joinToString("; ") { t -> "$t ${(1..7).filter { hasBoss(level, it, t) }}" }

    /** For the self test: takes the crystal away. */
    fun testRemove(level: ServerLevel, s: Sanctuary) {
        if (s.raidDenZone.isEmpty()) return
        val p = BlockPos.of(s.raidDen)
        if (isCrystal(level.getBlockState(p))) level.setBlock(p, Blocks.AIR.defaultBlockState(), Block.UPDATE_CLIENTS)
        s.raidDenZone = ""
    }
}
