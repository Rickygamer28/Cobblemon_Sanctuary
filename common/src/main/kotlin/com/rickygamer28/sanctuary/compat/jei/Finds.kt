package com.rickygamer28.sanctuary.compat.jei

import net.minecraft.core.registries.BuiltInRegistries
import net.minecraft.core.registries.Registries
import net.minecraft.resources.ResourceLocation
import net.minecraft.tags.TagKey
import net.minecraft.world.item.Item
import net.minecraft.world.item.ItemStack
import net.minecraft.world.item.Items

/** One output of a find: the item (or items it can be), and how likely it is. */
class Out(val stacks: List<ItemStack>, val chance: String)

/** Something the sanctuary gives: where it comes from (an item that stands for it), and what it can be. */
class Finds(val title: String, val source: ItemStack, val outputs: List<Out>, val note: String)

private fun item(ns: String, id: String): Item? = BuiltInRegistries.ITEM.get(ResourceLocation.fromNamespaceAndPath(ns, id)).takeIf { it != Items.AIR }
private fun mc(id: String) = item("minecraft", id)
private fun cob(id: String) = item("cobblemon", id)
private fun one(i: Item?, chance: String, count: Int = 1): Out? = i?.let { Out(listOf(ItemStack(it, count)), chance) }
private fun anyOf(items: List<Item?>, chance: String): Out? = items.filterNotNull().takeIf { it.isNotEmpty() }?.let { Out(it.map { i -> ItemStack(i) }, chance) }
private fun tag(ns: String, path: String): List<Item> =
    BuiltInRegistries.ITEM.getTag(TagKey.create(Registries.ITEM, ResourceLocation.fromNamespaceAndPath(ns, path)))
        .map { set -> set.map { it.value() } }.orElse(emptyList())
private fun pct(weight: Int, total: Int) = "%.1f%%".format(weight * 100.0 / total).replace(".0%", "%")

private val STONES = listOf("fire_stone", "water_stone", "thunder_stone", "leaf_stone", "moon_stone", "sun_stone", "shiny_stone", "dusk_stone", "dawn_stone", "ice_stone")

/** Basket gifts from helped residents, by their first type (Gathering.GIFTS). */
private val GIFTS = linkedMapOf(
    "normal" to listOf("wheat", "egg", "bread"), "fire" to listOf("blaze_powder", "magma_cream", "fire_charge"),
    "water" to listOf("prismarine_shard", "prismarine_crystals", "cod"), "grass" to listOf("sweet_berries", "apple", "moss_block"),
    "electric" to listOf("redstone", "glowstone_dust", "copper_ingot"), "ice" to listOf("snowball", "packed_ice", "blue_ice"),
    "fighting" to listOf("leather", "iron_nugget", "bread"), "poison" to listOf("spider_eye", "slime_ball", "fermented_spider_eye"),
    "ground" to listOf("clay_ball", "gold_nugget", "brick"), "flying" to listOf("feather", "feather", "arrow"),
    "psychic" to listOf("lapis_lazuli", "amethyst_shard", "ender_pearl"), "bug" to listOf("honeycomb", "string", "slime_ball"),
    "rock" to listOf("flint", "iron_nugget", "amethyst_shard"), "ghost" to listOf("bone", "soul_sand", "phantom_membrane"),
    "dragon" to listOf("ender_pearl", "obsidian", "prismarine_crystals"), "dark" to listOf("ink_sac", "coal", "obsidian"),
    "steel" to listOf("iron_nugget", "iron_ingot", "chain"), "fairy" to listOf("glow_berries", "pink_petals", "amethyst_shard"),
)

/** Everything the "Sanctuary finds" tab shows; the numbers are the ones the mod uses (Activities, Digs, Gathering). */
fun allFinds(): List<Finds> {
    val list = ArrayList<Finds>()
    // crystal mining (Activities.onBreak)
    list += Finds("Crystal mining", ItemStack(Items.AMETHYST_CLUSTER), listOfNotNull(
        one(Items.AMETHYST_SHARD, "Always: 2 to 4", 3),
        one(Items.EMERALD, "30%"),
        anyOf(STONES.map { cob(it) }, "15%: one of 10 evolution stones"),
        one(Items.DIAMOND, "3%"),
    ), "Crystals grow in the cave halls (up to 4 at a time); Rock types show you where. Mine them with anything.")
    // fishing with Water types (Activities.onFished)
    list += Finds("Fishing with Water types", ItemStack(Items.FISHING_ROD), listOfNotNull(
        anyOf(listOf("oran_berry", "sitrus_berry", "pecha_berry", "rawst_berry").map { cob(it) }, "50%: a berry"),
        one(Items.PRISMARINE_CRYSTALS, "30%"),
        one(Items.NAUTILUS_SHELL, "15%"),
        one(cob("rare_candy"), "5%"),
    ), "On top of your catch, when you fish in the sanctuary with a Water-type resident within 20 blocks.")
    list += Finds("A fish from a friend", ItemStack(Items.FISHING_ROD), listOfNotNull(
        one(Items.COD, "75%"), one(Items.SALMON, "25%"),
    ), "Now and then a Water type near you at the lake brings you a fish.")
    // digs (loot_table/archaeology/dig_spot.json: weights)
    val total = 10 * 2 + 8 + 4 + 2 + 6 + 8 + 8 + 4 + 6 + 6
    list += Finds("Dig spots", ItemStack(Items.BRUSH), listOfNotNull(
        one(cob("exp_candy_s"), pct(8, total)), one(cob("oran_berry"), pct(8, total)), one(Items.GOLD_NUGGET, pct(8, total)),
        one(cob("sitrus_berry"), pct(6, total)), one(Items.AMETHYST_SHARD, pct(6, total)), one(Items.BONE, pct(6, total)),
        one(cob("exp_candy_m"), pct(4, total)), one(Items.EMERALD, pct(4, total)), one(cob("rare_candy"), pct(2, total)),
        anyOf(STONES.map { cob(it) }, pct(20, total) + ": one of 10 evolution stones"),
    ), "Residents uncover suspicious sand and gravel; brush it within two days.")
    // the desert ruins (a desert pyramid's chest)
    list += Finds("Desert ruins", ItemStack(Items.CHEST), listOfNotNull(
        one(Items.DIAMOND, "Can be in the chest"), one(Items.EMERALD, "Can be in the chest"), one(Items.GOLD_INGOT, "Can be in the chest"),
        one(Items.IRON_INGOT, "Can be in the chest"), one(Items.GOLDEN_APPLE, "Can be in the chest"), one(Items.ENCHANTED_GOLDEN_APPLE, "Can be in the chest"),
        one(Items.SADDLE, "Can be in the chest"), one(Items.ENCHANTED_BOOK, "Can be in the chest"),
    ), "A desert pyramid's loot. The ruins come out of the sand over 4 days; the chest refills a week after you empty it.")
    // the Gathering Basket
    val basket = ItemStack(com.rickygamer28.sanctuary.registry.ModContent.GATHERING_BASKET_ITEM.get())
    list += Finds("Basket: lush habitats", basket, listOfNotNull(
        anyOf(tag("cobblemon", "berries"), "21%: a berry"),
        anyOf(tag("cobblemon", "apricorns"), "9%: an Apricorn"),
    ), "Residents of the town, the lake, the forest, the swamp and the flower garden, each time they bring something. (Every resident also brings what its species drops in the wild.)")
    for ((type, ids) in GIFTS) {
        val outs = ids.distinct().mapNotNull { id -> one(mc(id), "${ids.count { it == id }} in ${ids.size}") }
        if (outs.isEmpty()) continue
        list += Finds("Basket: gifts from ${type.replaceFirstChar { it.uppercase() }} types", basket, outs,
            "Residents you've helped (requests) leave gifts: 1 in 4 baskets, 1 in 2 from Valley Heart level 5.")
    }
    list += Finds("Basket: the Golden Heart", basket, listOfNotNull(
        anyOf(com.rickygamer28.sanctuary.life.Gathering.RARE_GIFTS.filter { BuiltInRegistries.ITEM.containsKey(it) }.map { BuiltInRegistries.ITEM.get(it) }, "1 in 8 gifts"),
    ), "At Valley Heart level 16, now and then a gift is something rare" + (if (BuiltInRegistries.ITEM.containsKey(com.rickygamer28.sanctuary.life.Gathering.MEGA_STONE)) ", even a raw Mega Stone." else "."))
    return list
}
