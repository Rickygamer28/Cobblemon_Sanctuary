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

    override fun registerCategories(registration: IRecipeCategoryRegistration) {
        registration.addRecipeCategories(FindsCategory(registration.jeiHelpers.guiHelper))
    }

    override fun registerRecipes(registration: IRecipeRegistration) {
        registration.addRecipes(FindsCategory.TYPE, allFinds())
        for ((reg, lines) in info()) {
            val item = runCatching { reg() }.getOrNull() ?: continue
            registration.addIngredientInfo(ItemStack(item), VanillaTypes.ITEM_STACK, *lines.map { Component.literal(it) }.toTypedArray())
        }
    }

    override fun registerRecipeCatalysts(registration: IRecipeCatalystRegistration) {
        registration.addRecipeCatalyst(ItemStack(ModContent.SANCTUARY_CORE_ITEM.get()), FindsCategory.TYPE)
    }

    private fun info(): List<Pair<() -> Item, List<String>>> = listOf(
        { ModContent.SANCTUARY_CORE_ITEM.get() } to listOf(
            "Place it in an open area and pick a size: a whole valley builds itself, and every Pokémon in your PC moves in.",
            "The Core is the sanctuary's door. The sanctuary grows for free: Medium at 100 Pokémon, Large at 300, Huge at 600.",
        ),
        { ModContent.JOURNAL.get() } to listOf(
            "You get one free when you confirm your sanctuary (or with /sanctuary journal).",
            "Opens the Sanctuary screen anywhere. Right-click a resident with it to pet, play, feed, see its info, change its home or take it with you.",
        ),
        { ModContent.GATHERING_BASKET_ITEM.get() } to listOf(
            "Not crafted: it stands in your sanctuary's town, and residents fill it with what they find.",
            "It grows with the Valley Heart: 27 slots to start, 54 at level 1, 81 at level 4 and 108 at level 6.",
            "See the Sanctuary finds tab for what residents bring.",
        ),
        { ModContent.BASKET_LINK_ITEM.get() } to listOf(
            "Opens your sanctuary's Gathering Basket from anywhere, the overworld included. Hoppers can take items out of it.",
            "It works from Valley Heart level 8.",
        ),
        { ModContent.WHISTLE.get() } to listOf("Calls a resident to you (pick it in the Sanctuary screen)."),
        { ModContent.HUB_BELL_ITEM.get() } to listOf("Ring it and every resident gathers in the town for a while."),
        { ModContent.CAMERA.get() } to listOf("Photo mode: takes a screenshot without the interface in the way."),
        { ModContent.INCUBATOR_ITEM.get() } to listOf("Hatches the eggs that resident families leave in the Nest."),
        { ModContent.POKEMON_BED_ITEM.get() } to listOf("Residents nap in it. Large and huge beds fit bigger Pokémon."),
        { ModContent.LARGE_POKEMON_BED_ITEM.get() } to listOf("A bed for big Pokémon: two Pokémon Beds and 2 wool."),
        { ModContent.HUGE_POKEMON_BED_ITEM.get() } to listOf("A bed for huge Pokémon: two large beds and 2 wool."),
        { ModContent.FEEDING_TROUGH_ITEM.get() } to listOf("A meal spot residents visit."),
        { ModContent.BOUNCY_BALL_ITEM.get() } to listOf("A ball residents play with."),
    )
}
