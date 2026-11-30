package com.rickygamer28.sanctuary.compat

import com.rickygamer28.sanctuary.CobblemonSanctuary
import com.rickygamer28.sanctuary.Platform
import com.rickygamer28.sanctuary.registry.ModContent
import io.wispforest.accessories.api.AccessoriesCapability
import net.minecraft.world.entity.player.Player
import top.theillusivec4.curios.api.CuriosApi

/**
 * The Sanctuary Charm: worn in a charm slot when Accessories or Curios is installed (it's in their "charm" tag, and
 * Curios gives players a charm slot for it), or kept anywhere in your inventory when neither is.
 */
object Charm {
    private val accessories: Boolean by lazy { runCatching { Platform.current.isModLoaded("accessories") }.getOrDefault(false) }
    private val curios: Boolean by lazy { runCatching { Platform.current.isModLoaded("curios") }.getOrDefault(false) }
    @Volatile private var broken = false

    /** Whether it goes in an accessory slot here (otherwise it works from the inventory). */
    val wearable: Boolean get() = (accessories || curios) && !broken

    /**
     * Whether [result] is the charm and [player] can't craft it yet: it unlocks when one of their sanctuaries reaches
     * Valley Heart level [com.rickygamer28.sanctuary.life.Requests.CHARM_LEVEL] (always in creative). Tells them so.
     */
    @JvmStatic
    fun lockedFor(player: net.minecraft.server.level.ServerPlayer, result: net.minecraft.world.item.ItemStack): Boolean {
        if (!result.`is`(ModContent.SANCTUARY_CHARM.get()) || player.isCreative) return false
        val level = com.rickygamer28.sanctuary.life.Requests.CHARM_LEVEL
        val unlocked = runCatching {
            com.rickygamer28.sanctuary.data.SanctuaryData.get(player.server).forMember(player.uuid).any { com.rickygamer28.sanctuary.life.Requests.level(it) >= level }
        }.getOrDefault(true)
        if (!unlocked) player.displayClientMessage(net.minecraft.network.chat.Component.literal("The Sanctuary Charm can be crafted from Valley Heart level $level.").withStyle(net.minecraft.ChatFormatting.RED), true)
        return !unlocked
    }

    fun has(player: Player): Boolean {
        val item = ModContent.SANCTUARY_CHARM.get()
        if (wearable) {
            try {
                if (accessories && AccessoriesSlots.has(player)) return true
                if (curios && CuriosSlots.has(player)) return true
                return false
            } catch (e: Throwable) {
                // a version of Accessories / Curios this wasn't made for: the inventory counts instead
                broken = true
                CobblemonSanctuary.LOGGER.warn("Couldn't check the Sanctuary Charm's slot: {}", e.toString())
            }
        }
        return player.inventory.contains { it.`is`(item) }
    }
}

/** Uses Accessories' own classes (only ever loaded when it's installed). */
private object AccessoriesSlots {
    fun has(player: Player): Boolean = AccessoriesCapability.get(player)?.isEquipped(ModContent.SANCTUARY_CHARM.get()) == true
}

/** Uses Curios' own classes (only ever loaded when it's installed). */
private object CuriosSlots {
    fun has(player: Player): Boolean = CuriosApi.getCuriosInventory(player).map { it.isEquipped(ModContent.SANCTUARY_CHARM.get()) }.orElse(false)
}
