package com.rickygamer28.sanctuary.compat.emi

import com.rickygamer28.sanctuary.CobblemonSanctuary
import com.rickygamer28.sanctuary.compat.jei.Finds
import com.rickygamer28.sanctuary.compat.jei.allFinds
import com.rickygamer28.sanctuary.compat.jei.viewerInfo
import com.rickygamer28.sanctuary.registry.ModContent
import dev.emi.emi.api.EmiEntrypoint
import dev.emi.emi.api.EmiPlugin
import dev.emi.emi.api.EmiRegistry
import dev.emi.emi.api.recipe.BasicEmiRecipe
import dev.emi.emi.api.recipe.EmiInfoRecipe
import dev.emi.emi.api.recipe.EmiRecipeCategory
import dev.emi.emi.api.stack.EmiIngredient
import dev.emi.emi.api.stack.EmiStack
import dev.emi.emi.api.widget.WidgetHolder
import net.minecraft.client.Minecraft
import net.minecraft.network.chat.Component
import net.minecraft.resources.ResourceLocation
import net.minecraft.world.item.ItemStack

/**
 * EMI: the same "Sanctuary finds" tab and info pages as with JEI (found by its annotation on NeoForge, the "emi"
 * entrypoint on Fabric).
 */
@EmiEntrypoint
class SanctuaryEmiPlugin : EmiPlugin {
    override fun register(registry: EmiRegistry) {
        val core = EmiStack.of(ItemStack(ModContent.SANCTUARY_CORE_ITEM.get()))
        val category = EmiRecipeCategory(ResourceLocation.fromNamespaceAndPath(CobblemonSanctuary.MOD_ID, "finds"), core)
        registry.addCategory(category)
        registry.addWorkstation(category, core)
        allFinds().forEachIndexed { i, f -> registry.addRecipe(FindsRecipe(category, f, i)) }
        for ((reg, lines) in viewerInfo()) {
            val item = runCatching { reg() }.getOrNull() ?: continue
            val id = ResourceLocation.fromNamespaceAndPath(CobblemonSanctuary.MOD_ID, "/info/" + net.minecraft.core.registries.BuiltInRegistries.ITEM.getKey(item).path)
            registry.addRecipe(EmiInfoRecipe(listOf<EmiIngredient>(EmiStack.of(item)), lines.map { Component.literal(it) }, id))
        }
    }
}

private const val W = 162
private const val PER_ROW = 8
private const val TOP = 24

class FindsRecipe(category: EmiRecipeCategory, private val f: Finds, index: Int) :
    BasicEmiRecipe(category, ResourceLocation.fromNamespaceAndPath(CobblemonSanctuary.MOD_ID, "/finds/$index"), W, TOP + 2 * 19 + 3 + 6 * 10) {
    init {
        inputs.add(EmiStack.of(f.source))
        for (o in f.outputs) for (st in o.stacks) outputs.add(EmiStack.of(st))
    }

    override fun addWidgets(widgets: WidgetHolder) {
        widgets.addSlot(EmiStack.of(f.source), 0, 0)
        widgets.addText(Component.literal(f.title), 22, 5, 0xFF404040.toInt(), false)
        f.outputs.take(PER_ROW * 2).forEachIndexed { i, o ->
            val stack: EmiIngredient = if (o.stacks.size == 1) EmiStack.of(o.stacks[0]) else EmiIngredient.of(o.stacks.map { EmiStack.of(it) })
            widgets.addSlot(stack, (i % PER_ROW) * 19, TOP + (i / PER_ROW) * 19)
                .appendTooltip(Component.literal(o.chance).withColor(0xFFD9A23B.toInt()))
                .recipeContext(this)
        }
        val rows = if (f.outputs.size > PER_ROW) 2 else 1
        val font = Minecraft.getInstance().font
        font.split(Component.literal(f.note), W).take(6).forEachIndexed { i, line ->
            widgets.addText(line, 0, TOP + rows * 19 + 3 + i * 10, 0xFF606060.toInt(), false)
        }
    }
}
