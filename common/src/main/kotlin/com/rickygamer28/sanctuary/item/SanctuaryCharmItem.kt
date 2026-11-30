package com.rickygamer28.sanctuary.item

import com.rickygamer28.sanctuary.compat.Charm
import net.minecraft.ChatFormatting
import net.minecraft.network.chat.Component
import net.minecraft.world.item.Item
import net.minecraft.world.item.ItemStack
import net.minecraft.world.item.TooltipFlag

/** Visitors trust you faster while you have it: worn as a charm (Accessories, Curios), or anywhere in your inventory without them. */
class SanctuaryCharmItem(properties: Properties) : Item(properties) {
    override fun appendHoverText(stack: ItemStack, context: TooltipContext, lines: MutableList<Component>, flag: TooltipFlag) {
        lines += Component.literal("Wild visitors trust you half as fast again.").withStyle(ChatFormatting.LIGHT_PURPLE)
        lines += Component.literal(if (Charm.wearable) "Wear it in your charm slot." else "Keep it in your inventory.").withStyle(ChatFormatting.GRAY)
        lines += Component.literal("Crafted from Valley Heart level ${com.rickygamer28.sanctuary.life.Requests.CHARM_LEVEL}.").withStyle(ChatFormatting.DARK_GRAY)
    }
}
