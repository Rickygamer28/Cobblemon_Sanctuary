package com.rickygamer28.sanctuary.compat.rei

import com.rickygamer28.sanctuary.CobblemonSanctuary
import com.rickygamer28.sanctuary.compat.jei.Finds
import com.rickygamer28.sanctuary.compat.jei.allFinds
import com.rickygamer28.sanctuary.compat.jei.viewerInfo
import com.rickygamer28.sanctuary.registry.ModContent
import me.shedaniel.math.Point
import me.shedaniel.math.Rectangle
import me.shedaniel.rei.api.client.gui.Renderer
import me.shedaniel.rei.api.client.gui.widgets.Widget
import me.shedaniel.rei.api.client.gui.widgets.Widgets
import me.shedaniel.rei.api.client.plugins.REIClientPlugin
import me.shedaniel.rei.api.client.registry.category.CategoryRegistry
import me.shedaniel.rei.api.client.registry.display.DisplayCategory
import me.shedaniel.rei.api.client.registry.display.DisplayRegistry
import me.shedaniel.rei.api.client.util.ClientEntryStacks
import me.shedaniel.rei.api.common.category.CategoryIdentifier
import me.shedaniel.rei.api.common.display.Display
import me.shedaniel.rei.api.common.entry.EntryIngredient
import me.shedaniel.rei.api.common.entry.EntryStack
import me.shedaniel.rei.api.common.util.EntryIngredients
import me.shedaniel.rei.api.common.util.EntryStacks
import me.shedaniel.rei.forge.REIPluginClient
import me.shedaniel.rei.plugin.client.BuiltinClientPlugin
import net.minecraft.client.Minecraft
import net.minecraft.network.chat.Component
import net.minecraft.world.item.ItemStack

/**
 * REI: the same "Sanctuary finds" tab and info pages as with JEI (found by its annotation on NeoForge, the
 * "rei_client" entrypoint on Fabric).
 */
@REIPluginClient
class SanctuaryReiPlugin : REIClientPlugin {
    override fun registerCategories(registry: CategoryRegistry) {
        registry.add(FindsCategory)
        registry.addWorkstations(FindsCategory.ID, EntryStacks.of(ItemStack(ModContent.SANCTUARY_CORE_ITEM.get())))
    }

    override fun registerDisplays(registry: DisplayRegistry) {
        for (f in allFinds()) registry.add(FindsDisplay(f))
        val builtin = BuiltinClientPlugin.getInstance()
        for ((reg, lines) in viewerInfo()) {
            val item = runCatching { reg() }.getOrNull() ?: continue
            val stack = ItemStack(item)
            builtin.registerInformation(EntryStacks.of(stack), stack.hoverName) { list -> list.addAll(lines.map { Component.literal(it) }); list }
        }
    }
}

class FindsDisplay(val finds: Finds) : Display {
    override fun getInputEntries(): List<EntryIngredient> = listOf(EntryIngredients.of(finds.source))
    override fun getOutputEntries(): List<EntryIngredient> = finds.outputs.map { EntryIngredients.ofItemStacks(it.stacks) }
    override fun getCategoryIdentifier(): CategoryIdentifier<*> = FindsCategory.ID
}

object FindsCategory : DisplayCategory<FindsDisplay> {
    val ID: CategoryIdentifier<FindsDisplay> = CategoryIdentifier.of(CobblemonSanctuary.MOD_ID, "finds")
    private const val W = 162
    private const val PER_ROW = 8
    private const val TOP = 24

    override fun getCategoryIdentifier(): CategoryIdentifier<out FindsDisplay> = ID
    override fun getTitle(): Component = Component.literal("Sanctuary finds")
    override fun getIcon(): Renderer = EntryStacks.of(ItemStack(ModContent.SANCTUARY_CORE_ITEM.get()))
    override fun getDisplayWidth(display: FindsDisplay): Int = W + 10
    // two rows of outputs, then up to 6 lines of note (nothing is cut off)
    override fun getDisplayHeight(): Int = TOP + 2 * 19 + 3 + 6 * 10 + 10

    override fun setupDisplay(display: FindsDisplay, bounds: Rectangle): List<Widget> {
        val f = display.finds
        val x0 = bounds.x + 5
        val y0 = bounds.y + 5
        val widgets = ArrayList<Widget>()
        widgets += Widgets.createRecipeBase(bounds)
        widgets += Widgets.createSlot(Point(x0 + 1, y0 + 1)).entries(listOf(EntryStacks.of(f.source))).markInput()
        widgets += Widgets.createLabel(Point(x0 + 22, y0 + 6), Component.literal(f.title)).leftAligned().noShadow().color(0xFF404040.toInt(), 0xFFBBBBBB.toInt())
        f.outputs.take(PER_ROW * 2).forEachIndexed { i, o ->
            val entries: List<EntryStack<ItemStack>> = o.stacks.map { st ->
                ClientEntryStacks.setTooltipProcessor(EntryStacks.of(st)) { _, tooltip -> tooltip.add(Component.literal(o.chance).withColor(0xFFD9A23B.toInt())); tooltip }
            }
            widgets += Widgets.createSlot(Point(x0 + 1 + (i % PER_ROW) * 19, y0 + TOP + (i / PER_ROW) * 19)).entries(entries).markOutput()
        }
        val rows = if (f.outputs.size > PER_ROW) 2 else 1
        val font = Minecraft.getInstance().font
        val lines = font.split(Component.literal(f.note), W).take(6)
        val noteY = y0 + TOP + rows * 19 + 3
        widgets += Widgets.createDrawableWidget { g, _, _, _ ->
            lines.forEachIndexed { i, line -> g.drawString(font, line, x0, noteY + i * 10, 0xFF606060.toInt(), false) }
        }
        return widgets
    }
}
