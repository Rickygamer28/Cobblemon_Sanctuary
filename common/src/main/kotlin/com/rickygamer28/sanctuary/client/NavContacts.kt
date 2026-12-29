package com.rickygamer28.sanctuary.client

import com.rickygamer28.sanctuary.CobblemonSanctuary
import net.minecraft.client.Minecraft
import net.minecraft.client.gui.GuiGraphics
import net.minecraft.client.gui.components.AbstractWidget
import net.minecraft.client.gui.narration.NarrationElementOutput
import net.minecraft.nbt.CompoundTag
import net.minecraft.nbt.Tag
import net.minecraft.network.chat.Component

/**
 * Cobblenav's Contacts screen (empty on its own): the owners of the sanctuaries you've visited, whether they're on
 * and open to visitors, their entry fee, and a Visit button. Filled from the server (/sanctuary contacts).
 */
object NavContacts {
    class Contact(val name: String, val open: Boolean, val online: Boolean, val fee: Int, val residents: Int)

    @Volatile var contacts: List<Contact>? = null

    fun onData(t: CompoundTag) {
        val l = t.getList("l", Tag.TAG_COMPOUND.toInt())
        contacts = (0 until l.size).map { l.getCompound(it) }.map { Contact(it.getString("n"), it.getBoolean("open"), it.getBoolean("on"), it.getInt("fee"), it.getInt("res")) }
            .sortedWith(compareByDescending<Contact> { it.online && it.open }.thenBy { it.name.lowercase() })
    }

    /** Called when the Contacts screen opens: our list goes in it, and the server is asked for the contacts. */
    fun attach(screen: Any) {
        runCatching {
            val base = Class.forName("com.metacontent.cobblenav.client.gui.pokenav.PokenavScreen")
            val sx = base.getMethod("getScreenX").invoke(screen) as Int
            val sy = base.getMethod("getScreenY").invoke(screen) as Int
            val add = base.getDeclaredMethod("addBlockableWidget", AbstractWidget::class.java).also { it.isAccessible = true }
            // (inside the screen's borders, above its bottom buttons)
            add.invoke(screen, ListWidget(sx + 21 + 8, sy + 16 + 8, 350 - 42 - 16, 250 - 32 - 40))
            contacts = null
            Minecraft.getInstance().player?.connection?.sendCommand("sanctuary contacts")
        }.onFailure { CobblemonSanctuary.LOGGER.warn("Couldn't fill the PokéNav's contacts: {}", it.toString()) }
    }

    private class ListWidget(x: Int, y: Int, w: Int, h: Int) : AbstractWidget(x, y, w, h, Component.literal("Sanctuary contacts")) {
        private var scroll = 0
        private val rowH = 22

        override fun renderWidget(g: GuiGraphics, mouseX: Int, mouseY: Int, delta: Float) {
            val font = Minecraft.getInstance().font
            g.drawString(font, "Sanctuaries you've visited", x, y, 0xFF3B3A33.toInt(), false)
            val list = contacts
            if (list == null) { g.drawString(font, "Looking…", x, y + 16, 0xFF6B685C.toInt(), false); return }
            if (list.isEmpty()) {
                g.drawString(font, "Nobody yet.", x, y + 16, 0xFF6B685C.toInt(), false)
                g.drawString(font, "Visit a friend's sanctuary (/sanctuary visit) and they'll be here.", x, y + 28, 0xFF6B685C.toInt(), false)
                return
            }
            var ly = y + 14
            for ((i, c) in list.withIndex()) {
                if (i < scroll) continue
                if (ly + rowH > y + height) break
                val can = c.online && c.open
                g.fill(x, ly, x + width, ly + rowH - 3, if (can) 0x40FFFFFF else 0x20000000)
                g.fill(x + 4, ly + 6, x + 10, ly + 12, if (c.online) 0xFF3FAE6A.toInt() else 0xFF8A8778.toInt())
                g.drawString(font, "${c.name}'s sanctuary", x + 14, ly + 2, 0xFF2B2A24.toInt(), false)
                val info = listOfNotNull(if (c.online) "online" else "offline", if (c.open) "open to visitors" else "closed",
                    c.fee.takeIf { it > 0 }?.let { "fee ${"%,d".format(it)}" }, "${c.residents} residents").joinToString(" · ")
                g.drawString(font, info, x + 14, ly + 11, 0xFF6B685C.toInt(), false)
                if (can) {
                    val bw = font.width("Visit") + 10
                    val bx = x + width - bw - 3
                    val hover = mouseX in bx until bx + bw && mouseY in (ly + 3) until (ly + 16)
                    g.fill(bx, ly + 3, bx + bw, ly + 16, if (hover) 0xFF4F8F6A.toInt() else 0xFF3E7556.toInt())
                    g.drawString(font, "Visit", bx + 5, ly + 6, 0xFFFFFFFF.toInt(), false)
                }
                ly += rowH
            }
        }

        override fun mouseClicked(mouseX: Double, mouseY: Double, button: Int): Boolean {
            val list = contacts ?: return false
            if (!isMouseOver(mouseX, mouseY)) return false
            val font = Minecraft.getInstance().font
            var ly = y + 14
            for ((i, c) in list.withIndex()) {
                if (i < scroll) continue
                if (ly + rowH > y + height) break
                val bw = font.width("Visit") + 10
                val bx = x + width - bw - 3
                if (c.online && c.open && mouseX >= bx && mouseX < bx + bw && mouseY >= ly + 3 && mouseY < ly + 16) {
                    val mc = Minecraft.getInstance()
                    mc.setScreen(null)
                    mc.player?.connection?.sendCommand("sanctuary visit ${c.name}")
                    return true
                }
                ly += rowH
            }
            return false
        }

        override fun mouseScrolled(mouseX: Double, mouseY: Double, scrollX: Double, scrollY: Double): Boolean {
            val n = contacts?.size ?: 0
            scroll = (scroll - scrollY.toInt()).coerceIn(0, (n - 1).coerceAtLeast(0))
            return true
        }

        override fun updateWidgetNarration(output: NarrationElementOutput) {}
    }
}
