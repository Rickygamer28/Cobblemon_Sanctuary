package com.rickygamer28.sanctuary.compat.jei

import com.rickygamer28.sanctuary.registry.ModContent
import net.minecraft.world.item.Item

/** The info pages JEI, REI and EMI show for the sanctuary's items. */
fun viewerInfo(): List<Pair<() -> Item, List<String>>> = listOf(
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
    { ModContent.SANCTUARY_CHARM.get() } to listOf(
        "Wild visitors trust you half as fast again: petting and berries count for more.",
        "It can be crafted once one of your sanctuaries reaches Valley Heart level 5 (Grateful Gifts).",
        "With Accessories or Curios, wear it in your charm slot. Without them, keep it anywhere in your inventory.",
    ),
    { ModContent.HUB_BELL_ITEM.get() } to listOf("Ring it and every resident gathers in the town for a while."),
    { ModContent.CAMERA.get() } to listOf("Photo mode: takes a screenshot without the interface in the way."),
    { ModContent.INCUBATOR_ITEM.get() } to listOf("Hatches the eggs that resident families leave in the Nest."),
    { ModContent.POKEMON_BED_ITEM.get() } to listOf("Residents nap in it. Large and huge beds fit bigger Pokémon."),
    { ModContent.LARGE_POKEMON_BED_ITEM.get() } to listOf("A bed for big Pokémon: two Pokémon Beds and 2 wool."),
    { ModContent.HUGE_POKEMON_BED_ITEM.get() } to listOf("A bed for huge Pokémon: two large beds and 2 wool."),
    { ModContent.FEEDING_TROUGH_ITEM.get() } to listOf("A meal spot residents visit."),
    { ModContent.BOUNCY_BALL_ITEM.get() } to listOf("A ball residents play with."),
)
