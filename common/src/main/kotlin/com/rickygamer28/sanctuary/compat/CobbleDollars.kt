package com.rickygamer28.sanctuary.compat

import com.rickygamer28.sanctuary.CobblemonSanctuary
import com.rickygamer28.sanctuary.Sanctuaries
import com.rickygamer28.sanctuary.SanctuaryConfig
import com.rickygamer28.sanctuary.data.Sanctuary
import com.rickygamer28.sanctuary.world.Landmarks
import com.rickygamer28.sanctuary.world.TownBuildings
import com.rickygamer28.sanctuary.Platform
import net.minecraft.ChatFormatting
import net.minecraft.core.BlockPos
import net.minecraft.core.Registry
import net.minecraft.core.registries.BuiltInRegistries
import net.minecraft.network.chat.Component
import net.minecraft.resources.ResourceKey
import net.minecraft.resources.ResourceLocation
import net.minecraft.server.MinecraftServer
import net.minecraft.server.level.ServerLevel
import net.minecraft.server.level.ServerPlayer
import net.minecraft.world.Container
import net.minecraft.world.entity.EntityType
import net.minecraft.world.entity.Mob
import net.minecraft.world.entity.MobSpawnType
import net.minecraft.world.entity.player.Player
import net.minecraft.world.item.ItemStack
import net.minecraft.world.level.levelgen.Heightmap
import net.minecraft.world.phys.AABB
import java.lang.reflect.Method
import java.math.BigInteger
import java.util.UUID

/**
 * CobbleDollars, the money mod. In the valley:
 *  - the Gathering Basket has a Sell button (what the CobbleDollars bank buys, at its prices);
 *  - contest winners' trainers win a prize;
 *  - an owner can charge visitors an entry fee (it goes to the owner; if they're offline, when they're next on);
 *  - a Cobble Merchant keeps a stall in the town.
 * Reached by reflection, so nothing is needed without it.
 */
object CobbleDollars {
    val present: Boolean by lazy { runCatching { Platform.current.isModLoaded("cobbledollars") }.getOrDefault(false) }
    private const val MERCHANT_TAG = "sanctuary_merchant"

    private class Api {
        val ext: Class<*> = Class.forName("fr.harmex.cobbledollars.common.utils.extensions.PlayerExtensionKt")
        val get: Method = ext.getMethod("getCobbleDollars", Player::class.java)
        val set: Method = ext.getMethod("setCobbleDollars", Player::class.java, BigInteger::class.java)
        @Suppress("UNCHECKED_CAST")
        val bankKey: ResourceKey<Registry<Any>> = Class.forName("fr.harmex.cobbledollars.common.api.registries.CobbleDollarsRegistries")
            .getField("BANK").get(null) as ResourceKey<Registry<Any>>
        val bank: Class<*> = Class.forName("fr.harmex.cobbledollars.common.api.bank.Bank")
        val price: Method = bank.getMethod("getPrice", ItemStack::class.java)
        val contains: Method = bank.getMethod("contains", ItemStack::class.java)
    }

    private val api: Api? by lazy {
        if (!present) null else try { Api() } catch (e: Throwable) {
            CobblemonSanctuary.LOGGER.warn("CobbleDollars is here, but not a version the sanctuary knows: {}", e.toString()); null
        }
    }

    fun ready() = api != null

    fun balance(p: Player): Long? = api?.let { a -> runCatching { (a.get.invoke(null, p) as BigInteger).toLong() }.getOrNull() }

    /** Adds [amount] to [p]'s money (true when it was). */
    fun give(p: Player, amount: Long): Boolean {
        if (amount <= 0) return true
        val a = api ?: return false
        return runCatching {
            val now = a.get.invoke(null, p) as BigInteger
            a.set.invoke(null, p, now.add(BigInteger.valueOf(amount))); true
        }.onFailure { CobblemonSanctuary.LOGGER.warn("Couldn't pay CobbleDollars: {}", it.toString()) }.getOrDefault(false)
    }

    /** Takes [amount] from [p] if they have it (true when it was taken). */
    fun take(p: Player, amount: Long): Boolean {
        if (amount <= 0) return true
        val a = api ?: return false
        return runCatching {
            val now = a.get.invoke(null, p) as BigInteger
            if (now < BigInteger.valueOf(amount)) return false
            a.set.invoke(null, p, now.subtract(BigInteger.valueOf(amount))); true
        }.getOrDefault(false)
    }

    fun format(n: Long) = "%,d".format(n)

    /** Pays [who] (now if they're online, otherwise kept for them in [s] until they are). */
    fun pay(server: MinecraftServer, s: Sanctuary, who: UUID, amount: Long, why: String) {
        if (amount <= 0 || api == null) return
        val p = server.playerList.getPlayer(who)
        if (p != null && give(p, amount)) {
            p.sendSystemMessage(Component.literal("+${format(amount)} CobbleDollars: $why").withStyle(ChatFormatting.GOLD))
        } else {
            s.owed[who] = (s.owed[who] ?: 0L) + amount
            Sanctuaries.data(server).setDirty()
        }
    }

    /** Pays what's owed to players who are online now (every half minute). */
    fun payOwed(server: MinecraftServer) {
        if (api == null) return
        for ((_, s) in Sanctuaries.all(server)) {
            if (s.owed.isEmpty()) continue
            for (id in s.owed.keys.toList()) {
                val p = server.playerList.getPlayer(id) ?: continue
                val amount = s.owed.remove(id) ?: continue
                if (give(p, amount)) p.sendSystemMessage(Component.literal("+${format(amount)} CobbleDollars from your time away (${s.ownerName}'s sanctuary).").withStyle(ChatFormatting.GOLD))
                else s.owed[id] = amount
                Sanctuaries.data(server).setDirty()
            }
        }
    }

    // ------------------------------------------------------------------ the bank's prices

    private fun banks(server: MinecraftServer): List<Any> {
        val a = api ?: return emptyList()
        val reg = server.registryAccess().registry(a.bankKey).orElse(null) ?: return emptyList()
        val default = reg.get(ResourceLocation.fromNamespaceAndPath("cobbledollars", "default"))
        return listOfNotNull(default) + reg.filter { it !== default }
    }

    /** What the CobbleDollars bank pays for one of [stack] (0: it doesn't buy it). */
    fun price(server: MinecraftServer, stack: ItemStack): Long {
        val a = api ?: return 0
        if (stack.isEmpty) return 0
        val one = stack.copyWithCount(1)
        for (b in banks(server)) {
            val v = runCatching { if (a.contains.invoke(b, one) == true) (a.price.invoke(b, one) as BigInteger).toLong() else 0L }.getOrDefault(0L)
            if (v > 0) return v
        }
        return 0
    }

    /** What selling everything the bank buys from [box] would bring: (how many items, the total). */
    fun quote(server: MinecraftServer, box: Container): Pair<Int, Long> {
        var n = 0; var total = 0L
        for (i in 0 until box.containerSize) {
            val st = box.getItem(i)
            val v = price(server, st)
            if (v <= 0) continue
            n += st.count; total += v * st.count
        }
        return n to total
    }

    /** Sells everything the bank buys from the basket, paying [player]. Returns what to tell them. */
    fun sellBasket(player: ServerPlayer, box: Container): String {
        if (!present || !SanctuaryConfig.basketSelling.get()) return "Selling from the basket is off on this server."
        if (api == null) return "CobbleDollars isn't a version the sanctuary knows."
        var n = 0; var total = 0L
        val sold = ArrayList<Int>()
        for (i in 0 until box.containerSize) {
            val st = box.getItem(i)
            val v = price(player.server, st)
            if (v <= 0) continue
            n += st.count; total += v * st.count
            sold += i
        }
        if (n == 0) return "The bank doesn't buy anything that's in the basket."
        // (paid first: the items only go once the money is theirs)
        if (!give(player, total)) return "Couldn't pay you, so nothing was sold."
        for (i in sold) box.setItem(i, ItemStack.EMPTY)
        box.setChanged()
        return "Sold $n item${if (n == 1) "" else "s"} from the basket for ${format(total)} CobbleDollars."
    }

    // ------------------------------------------------------------------ the entry fee

    /** The owner's choices for the entry fee (up to the server's highest). */
    fun feeSteps(): List<Int> {
        val max = runCatching { SanctuaryConfig.maxEntryFee.get() }.getOrDefault(0)
        return (listOf(0, 50, 100, 250, 500, 1000, 2500, 5000).filter { it <= max } + listOf(max)).distinct()
    }

    /** The next entry fee, for the owner's button (round to free again). */
    fun nextFee(s: Sanctuary): Int {
        val steps = feeSteps()
        val i = steps.indexOfFirst { it > s.entryFee }
        return if (i < 0) 0 else steps[i]
    }

    /** A visitor comes in: pays the fee if there is one. False (and told why) if they can't. */
    fun chargeVisitor(visitor: ServerPlayer, s: Sanctuary): Boolean {
        val fee = s.entryFee.coerceAtMost(runCatching { SanctuaryConfig.maxEntryFee.get() }.getOrDefault(0)).toLong()
        if (!present || api == null || fee <= 0 || s.isMember(visitor.uuid)) return true
        if (!take(visitor, fee)) {
            visitor.sendSystemMessage(Component.literal("${s.ownerName}'s sanctuary costs ${format(fee)} CobbleDollars to visit, and you don't have enough.").withStyle(ChatFormatting.RED))
            return false
        }
        visitor.sendSystemMessage(Component.literal("You paid the ${format(fee)} CobbleDollars entry fee.").withStyle(ChatFormatting.GOLD))
        pay(visitor.server, s, s.owner, fee, "${visitor.gameProfile.name}'s entry fee")
        return true
    }

    // ------------------------------------------------------------------ the town merchant

    @Suppress("UNCHECKED_CAST")
    private val merchantType: EntityType<net.minecraft.world.entity.Entity>? by lazy {
        BuiltInRegistries.ENTITY_TYPE.getOptional(ResourceLocation.fromNamespaceAndPath("cobbledollars", "cobble_merchant")).orElse(null) as EntityType<net.minecraft.world.entity.Entity>?
    }

    fun merchantOn(s: Sanctuary) = present && runCatching { SanctuaryConfig.townMerchant.get() }.getOrDefault(true) && s.on("merchant")

    /**
     * Where the merchant's stall is: behind the Merchant's Stall's counter once it's up; else in front of the berry market
     * once that's up (on its plaza side), otherwise beside the Gathering Post; on open ground with room to stand (a few
     * spots round it are tried).
     */
    fun stall(level: ServerLevel, s: Sanctuary): BlockPos? {
        // (behind the counter of the Merchant's Stall, once it's up)
        com.rickygamer28.sanctuary.world.ModBuildings.stallSpot(level, s)?.let { p ->
            if (level.hasChunk(p.x shr 4, p.z shr 4) && level.getBlockState(p).isAir && level.getBlockState(p.above()).isAir) return p
        }
        val market = s.landmarks[TownBuildings.PREFIX + "market"]?.takeIf { it != Landmarks.NONE }?.let { BlockPos.of(it) }
        val post = s.landmarks[TownBuildings.PREFIX + "basket"]?.takeIf { it != Landmarks.NONE }?.let { BlockPos.of(it) } ?: s.basketPos
        val (from, out) = if (market != null) market to 8.0 else (post ?: return null) to 5.0
        // (towards the plaza's middle; beside it when it is the middle)
        var dx = (s.center.x - from.x).toDouble(); var dz = (s.center.z - from.z).toDouble()
        val d = kotlin.math.sqrt(dx * dx + dz * dz)
        if (d < 1.0) { dx = 1.0; dz = 0.0 } else { dx /= d; dz /= d }
        val bx = from.x + (dx * out).toInt(); val bz = from.z + (dz * out).toInt()
        if (!level.hasChunk(bx shr 4, bz shr 4)) return null
        for ((ox, oz) in listOf(0 to 0, 1 to 0, -1 to 0, 0 to 1, 0 to -1, 2 to 1, -2 to -1, 1 to 2, -1 to -2)) {
            val x = bx + ox; val z = bz + oz
            if (!level.hasChunk(x shr 4, z shr 4)) continue
            val y = level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, x, z)
            val p = BlockPos(x, y, z)
            val below = level.getBlockState(p.below())
            if (!below.fluidState.isEmpty || !below.isFaceSturdy(level, p.below(), net.minecraft.core.Direction.UP)) continue
            if (!level.getBlockState(p).isAir || !level.getBlockState(p.above()).isAir) continue
            return p
        }
        return null
    }

    /** Every half minute with players about: the merchant is at its stall (one of them), or gone when it's off. */
    fun merchantTick(level: ServerLevel, s: Sanctuary, now: Long, players: List<ServerPlayer>) {
        if (!present || (now / 20L + (s.id.hashCode() and 31)) % 30L != 0L) return
        val type = merchantType ?: return
        // (the whole valley: the Merchant's Stall can stand out in the meadows when the town is full)
        val box = AABB(s.center).inflate(s.size.radius + 8.0, 200.0, s.size.radius + 8.0)
        val here = level.getEntities(type) { it.tags.contains(MERCHANT_TAG) && it.tags.contains("$MERCHANT_TAG:${s.id}") }.filter { box.contains(it.position()) }
        if (!merchantOn(s)) { here.forEach { it.discard() }; return }
        if (players.isEmpty()) return
        val spot = stall(level, s) ?: return
        // (only where entities are about: elsewhere the one there can't be seen, and another would be put up)
        if (!level.isPositionEntityTicking(spot)) return
        here.drop(1).forEach { it.discard() }
        val m = here.firstOrNull()
        if (m != null) {
            if (m.distanceToSqr(spot.x + 0.5, spot.y.toDouble(), spot.z + 0.5) > 4.0) {
                val yaw = faceCenter(s, spot)
                m.moveTo(spot.x + 0.5, spot.y.toDouble(), spot.z + 0.5, yaw, 0f)
                m.yHeadRot = yaw
            }
            return
        }
        spawnMerchant(level, s, type, spot)
    }

    /** The way from [spot] to the plaza's middle, as a yaw. */
    private fun faceCenter(s: Sanctuary, spot: BlockPos): Float =
        (Math.toDegrees(kotlin.math.atan2((s.center.z - spot.z).toDouble(), (s.center.x - spot.x).toDouble())) - 90.0).toFloat()

    private fun spawnMerchant(level: ServerLevel, s: Sanctuary, type: EntityType<net.minecraft.world.entity.Entity>, spot: BlockPos): Boolean {
        return runCatching {
            val e = type.create(level) ?: return false
            val yaw = faceCenter(s, spot)
            e.moveTo(spot.x + 0.5, spot.y.toDouble(), spot.z + 0.5, yaw, 0f)
            if (e is Mob) {
                e.finalizeSpawn(level, level.getCurrentDifficultyAt(spot), MobSpawnType.STRUCTURE, null)
                e.setPersistenceRequired()
                e.isNoAi = true
            }
            e.isInvulnerable = true
            e.addTag(MERCHANT_TAG); e.addTag("$MERCHANT_TAG:${s.id}")
            e.yRot = yaw; e.yHeadRot = yaw
            level.addFreshEntity(e)
        }.onFailure { CobblemonSanctuary.LOGGER.warn("Couldn't put the town merchant up: {}", it.toString()) }.getOrDefault(false)
    }

    /** For the self test: is the merchant at its stall? */
    fun testMerchant(level: ServerLevel, s: Sanctuary): Boolean {
        val type = merchantType ?: return false
        return level.getEntities(type) { it.tags.contains("$MERCHANT_TAG:${s.id}") }.isNotEmpty()
    }

    /** For the self test: puts the merchant up now. */
    fun testSpawnMerchant(level: ServerLevel, s: Sanctuary): Boolean {
        val type = merchantType ?: return false
        val spot = stall(level, s) ?: return false
        return spawnMerchant(level, s, type, spot)
    }

    /** For the self test: takes this sanctuary's merchant away. */
    fun testRemoveMerchant(level: ServerLevel, s: Sanctuary) {
        val type = merchantType ?: return
        level.getEntities(type) { it.tags.contains("$MERCHANT_TAG:${s.id}") }.forEach { it.discard() }
    }
}
