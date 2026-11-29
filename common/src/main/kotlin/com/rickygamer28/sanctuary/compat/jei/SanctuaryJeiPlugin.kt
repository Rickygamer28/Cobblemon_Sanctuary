package com.rickygamer28.sanctuary.compat.jei

import com.rickygamer28.sanctuary.CobblemonSanctuary
import com.rickygamer28.sanctuary.registry.ModContent
import mezz.jei.api.IModPlugin
import mezz.jei.api.JeiPlugin
import mezz.jei.api.constants.VanillaTypes
import mezz.jei.api.registration.IRecipeCatalystRegistration
import mezz.jei.api.registration.IRecipeCategoryRegistration
import mezz.jei.api.registration.IRecipeRegistration
import net.minecraft.ChatFormatting
import net.minecraft.network.chat.Component
import net.minecraft.resources.ResourceLocation
import net.minecraft.world.item.Item
import net.minecraft.world.item.ItemStack

/**
 * JEI (and EMI, which reads JEI plugins): an info page for each of the mod's items, and a "Sanctuary finds" tab with
 * what the sanctuary's activities give. Only loaded by JEI, so the mod runs the same without it.
 */
@JeiPlugin
class SanctuaryJeiPlugin : IModPlugin {
    override fun getPluginUid(): ResourceLocation = ResourceLocation.fromNamespaceAndPath(CobblemonSanctuary.MOD_ID, "jei")

    // with EMI installed, its own Sanctuary pages are shown (EMI can also show JEI's: they'd be there twice)
    private val emi by lazy { com.rickygamer28.sanctuary.Platform.current.isModLoaded("emi") }

    override fun registerCategories(registration: IRecipeCategoryRegistration) {
        if (emi) return
        registration.addRecipeCategories(FindsCategory(registration.jeiHelpers.guiHelper))
    }

    override fun registerRecipes(registration: IRecipeRegistration) {
        if (emi) return
        registration.addRecipes(FindsCategory.TYPE, allFinds())
        for ((reg, lines) in viewerInfo()) {
            val item = runCatching { reg() }.getOrNull() ?: continue
            registration.addIngredientInfo(ItemStack(item), VanillaTypes.ITEM_STACK, *lines.map { Component.literal(it) }.toTypedArray())
        }
    }

    override fun registerRecipeCatalysts(registration: IRecipeCatalystRegistration) {
        if (emi) return
        registration.addRecipeCatalyst(ItemStack(ModContent.SANCTUARY_CORE_ITEM.get()), FindsCategory.TYPE)
    }
}
