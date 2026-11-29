package com.rickygamer28.sanctuary.compat.jei

import com.rickygamer28.sanctuary.CobblemonSanctuary
import com.rickygamer28.sanctuary.registry.ModContent
import mezz.jei.api.gui.builder.IRecipeLayoutBuilder
import mezz.jei.api.gui.drawable.IDrawable
import mezz.jei.api.gui.ingredient.IRecipeSlotsView
import mezz.jei.api.helpers.IGuiHelper
import mezz.jei.api.recipe.IFocusGroup
import mezz.jei.api.recipe.RecipeIngredientRole
import mezz.jei.api.recipe.RecipeType
import mezz.jei.api.recipe.category.IRecipeCategory
import net.minecraft.client.Minecraft
import net.minecraft.client.gui.GuiGraphics
import net.minecraft.network.chat.Component
import net.minecraft.world.item.ItemStack

/** The "Sanctuary finds" tab: where a find comes from (left), what it can give (with the chances in the tooltips). */
class FindsCategory(private val gui: IGuiHelper) : IRecipeCategory<Finds> {
    companion object {
        val TYPE: RecipeType<Finds> = RecipeType.create(CobblemonSanctuary.MOD_ID, "finds", Finds::class.java)
        private const val W = 162
        private const val PER_ROW = 8
        private const val TOP = 24
    }

    private val icon: IDrawable = gui.createDrawableItemStack(ItemStack(ModContent.SANCTUARY_CORE_ITEM.get()))

    override fun getRecipeType(): RecipeType<Finds> = TYPE
    override fun getTitle(): Component = Component.literal("Sanctuary finds")
    override fun getIcon(): IDrawable = icon
    override fun getWidth(): Int = W
    // two rows of outputs, then up to 6 lines of note (nothing is cut off)
    override fun getHeight(): Int = TOP + 2 * 19 + 3 + 6 * 10

    override fun setRecipe(builder: IRecipeLayoutBuilder, recipe: Finds, focuses: IFocusGroup) {
        builder.addSlot(RecipeIngredientRole.INPUT, 1, 1)
            .addItemStack(recipe.source)
            .setBackground(gui.slotDrawable, -1, -1)
        recipe.outputs.take(PER_ROW * 2).forEachIndexed { i, o ->
            val x = 1 + (i % PER_ROW) * 19
            val y = TOP + (i / PER_ROW) * 19
            builder.addSlot(RecipeIngredientRole.OUTPUT, x, y)
                .addItemStacks(o.stacks)
                .setBackground(gui.slotDrawable, -1, -1)
                .addRichTooltipCallback { _, tooltip -> tooltip.add(Component.literal(o.chance).withColor(0xFFD9A23B.toInt())) }
        }
    }

    override fun draw(recipe: Finds, slots: IRecipeSlotsView, g: GuiGraphics, mouseX: Double, mouseY: Double) {
        val font = Minecraft.getInstance().font
        g.drawString(font, font.plainSubstrByWidth(recipe.title, W - 24), 22, 6, 0xFF404040.toInt(), false)
        val rows = if (recipe.outputs.size > PER_ROW) 2 else 1
        var y = TOP + rows * 19 + 3
        for (line in font.split(Component.literal(recipe.note), W).take(6)) {
            g.drawString(font, line, 0, y, 0xFF606060.toInt(), false)
            y += 10
        }
    }
}
