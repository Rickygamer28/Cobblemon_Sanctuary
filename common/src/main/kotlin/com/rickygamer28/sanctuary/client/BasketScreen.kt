package com.rickygamer28.sanctuary.client

import com.rickygamer28.sanctuary.CobblemonSanctuary
import com.rickygamer28.sanctuary.registry.ModContent
import com.rickygamer28.sanctuary.ui.BasketMenu
import net.minecraft.client.gui.GuiGraphics
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen
import net.minecraft.network.chat.Component
import net.minecraft.world.entity.player.Inventory

/** The Gathering Basket's screen: a chest-style panel that grows with the basket (drawn, so it fits any size). */
class BasketScreen(menu: BasketMenu, inv: Inventory, title: Component) : AbstractContainerScreen<BasketMenu>(menu, inv, title) {
    init {
        imageWidth = menu.width
        imageHeight = menu.height
        inventoryLabelX = (menu.width - 9 * 18) / 2 + 1
        inventoryLabelY = menu.playerY - 11
    }

    /** CobbleDollars: sell what the bank buys (asks "Sure?" first). */
    private val selling = runCatching { com.rickygamer28.sanctuary.Platform.current.isModLoaded("cobbledollars") }.getOrDefault(false)
    private var sureUntil = 0L

    private fun sellArea() = intArrayOf(leftPos + imageWidth - 50, topPos + 4, 44, 12)

    override fun render(g: GuiGraphics, mouseX: Int, mouseY: Int, partialTick: Float) {
        super.render(g, mouseX, mouseY, partialTick)
        if (selling) {
            val (bx, by, bw, bh) = sellArea().let { listOf(it[0], it[1], it[2], it[3]) }
            val sure = System.currentTimeMillis() < sureUntil
            val hover = mouseX in bx until bx + bw && mouseY in by until by + bh
            g.fill(bx, by, bx + bw, by + bh, if (sure) 0xFF8A5A10.toInt() else if (hover) 0xFF6B6B6B.toInt() else 0xFF555555.toInt())
            g.fill(bx + 1, by + 1, bx + bw - 1, by + bh - 1, if (sure) 0xFFD9A035.toInt() else if (hover) 0xFFB0B0B0.toInt() else 0xFF9A9A9A.toInt())
            val label = if (sure) "Sure?" else "Sell"
            g.drawString(font, label, bx + (bw - font.width(label)) / 2, by + 2, 0xFFFFFFFF.toInt(), true)
            if (hover) g.renderComponentTooltip(font, listOf(Component.literal("Sell to the CobbleDollars bank"),
                Component.literal("Everything in the basket the bank buys, at its prices").withStyle(net.minecraft.ChatFormatting.GRAY)), mouseX, mouseY)
        }
        renderTooltip(g, mouseX, mouseY)
    }

    override fun mouseClicked(mouseX: Double, mouseY: Double, button: Int): Boolean {
        if (selling && button == 0) {
            val a = sellArea()
            if (mouseX >= a[0] && mouseX < a[0] + a[2] && mouseY >= a[1] && mouseY < a[1] + a[3]) {
                val gm = minecraft?.gameMode ?: return true
                val sure = System.currentTimeMillis() < sureUntil
                gm.handleInventoryButtonClick(menu.containerId, if (sure) 0 else 1)
                sureUntil = if (sure) 0L else System.currentTimeMillis() + 5000L
                minecraft?.soundManager?.play(net.minecraft.client.resources.sounds.SimpleSoundInstance.forUI(net.minecraft.sounds.SoundEvents.UI_BUTTON_CLICK, 1f))
                return true
            }
        }
        return super.mouseClicked(mouseX, mouseY, button)
    }

    override fun renderBg(g: GuiGraphics, partialTick: Float, mouseX: Int, mouseY: Int) {
        val x = leftPos
        val y = topPos
        val w = imageWidth
        val h = imageHeight
        // a raised grey panel like a chest's
        g.fill(x, y, x + w, y + h, 0xFF000000.toInt())
        g.fill(x + 1, y + 1, x + w - 1, y + h - 1, 0xFFFFFFFF.toInt())
        g.fill(x + 3, y + 3, x + w - 1, y + h - 1, 0xFF555555.toInt())
        g.fill(x + 3, y + 3, x + w - 3, y + h - 3, 0xFFC6C6C6.toInt())
        for (slot in menu.slots) {
            val sx = x + slot.x
            val sy = y + slot.y
            g.fill(sx - 1, sy - 1, sx + 17, sy + 17, 0xFF373737.toInt())
            g.fill(sx, sy, sx + 17, sy + 17, 0xFFFFFFFF.toInt())
            g.fill(sx, sy, sx + 16, sy + 16, 0xFF8B8B8B.toInt())
        }
    }

}
