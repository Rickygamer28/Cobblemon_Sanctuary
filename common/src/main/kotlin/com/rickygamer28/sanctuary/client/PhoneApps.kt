package com.rickygamer28.sanctuary.client

import com.rickygamer28.sanctuary.CobblemonSanctuary
import com.rickygamer28.sanctuary.Platform
import net.minecraft.client.Minecraft
import net.minecraft.client.gui.GuiGraphics
import net.minecraft.client.gui.screens.Screen
import net.minecraft.nbt.CompoundTag
import net.minecraft.network.chat.Component
import net.minecraft.resources.ResourceLocation
import java.lang.reflect.Proxy

/**
 * Cobblemon Smartphone: two apps on the phone's home screen.
 *  - Sanctuary: opens the Journal.
 *  - Valley News: the news from your sanctuaries (eggs, visitors, evolutions, events), with a badge for the unread.
 * The phone's API is reached by reflection (the apps are made as stand-ins for its SmartphoneAction), so nothing is
 * needed without it.
 */
object PhoneApps {
    class News(val text: String, val kind: String, val valley: String, val at: Long)

    /** The latest news, newest first (only what came while you were on). */
    val news = ArrayDeque<News>()
    var unread = 0
        private set

    private fun tex(name: String) = ResourceLocation.fromNamespaceAndPath(CobblemonSanctuary.MOD_ID, "textures/gui/phone/$name.png")

    @Volatile private var registered = false

    fun register() {
        if (registered || !runCatching { Platform.current.isModLoaded("cobblemon_smartphone") }.getOrDefault(false)) return
        registered = true
        runCatching {
            val action = Class.forName("com.nbp.cobblemon_smartphone.api.SmartphoneAction")
            val registry = Class.forName("com.nbp.cobblemon_smartphone.api.SmartphoneActionRegistry")
            val inst = registry.getField("INSTANCE").get(null)
            val reg = registry.getMethod("register", action)
            reg.invoke(inst, app(action, "sanctuary", "Sanctuary", "sanctuary", { openJournal() }, { 0 }))
            reg.invoke(inst, app(action, "valley_news", "Valley News", "news", { Minecraft.getInstance().setScreen(NewsScreen()) }, { unread }))
            CobblemonSanctuary.LOGGER.info("Sanctuary: apps added to the Cobblemon Smartphone")
        }.onFailure { CobblemonSanctuary.LOGGER.warn("Couldn't add the Sanctuary apps to the smartphone: {}", it.toString()) }
    }

    /** One app: a stand-in for the phone's SmartphoneAction. */
    private fun app(action: Class<*>, id: String, name: String, icon: String, click: () -> Unit, badge: () -> Int): Any =
        Proxy.newProxyInstance(action.classLoader, arrayOf(action)) { proxy, m, args ->
            when (m.name) {
                "getId" -> "${CobblemonSanctuary.MOD_ID}:$id"
                "getTexture" -> tex(icon)
                "getHoverTexture" -> tex("${icon}_hover")
                "getGlyph" -> tex("${icon}_glyph")
                "getDisplayName" -> Component.literal(name)
                "onClick" -> { runCatching { click() }; null }
                "isEnabled" -> true
                "badgeCount" -> runCatching { badge() }.getOrDefault(0)
                "hashCode" -> System.identityHashCode(proxy)
                "equals" -> proxy === args?.getOrNull(0)
                "toString" -> "Sanctuary app $id"
                else -> if (m.isDefault) java.lang.reflect.InvocationHandler.invokeDefault(proxy, m, *(args ?: emptyArray())) else null
            }
        }

    private fun openJournal() {
        val mc = Minecraft.getInstance()
        val p = mc.player ?: return
        runCatching { p.playSound(net.minecraft.sounds.SoundEvents.UI_BUTTON_CLICK.value(), 0.5f, 1f) }
        mc.setScreen(null)
        p.connection.sendCommand("sanctuary journal")
    }

    /** News from the server (see compat.Phone). */
    fun onNews(t: CompoundTag) {
        news.addFirst(News(t.getString("t"), t.getString("c"), t.getString("v"), t.getLong("at")))
        while (news.size > 40) news.removeLast()
        unread = (unread + 1).coerceAtMost(99)
    }

    fun readAll() { unread = 0 }

    /** The Valley News app: the latest news, newest first. */
    class NewsScreen : Screen(Component.literal("Valley News")) {
        private val w = 300
        private val h = 210
        private var scroll = 0

        override fun init() { readAll() }

        override fun isPauseScreen() = false

        override fun render(g: GuiGraphics, mouseX: Int, mouseY: Int, partialTick: Float) {
            super.render(g, mouseX, mouseY, partialTick)
            val x = (width - w) / 2
            val y = (height - h) / 2
            g.fill(x - 1, y - 1, x + w + 1, y + h + 1, 0xFF0E1419.toInt())
            g.fill(x, y, x + w, y + h, 0xF0182029.toInt())
            g.fill(x, y, x + w, y + 20, 0xFF7A4FA8.toInt())
            g.drawString(font, "Valley News", x + 8, y + 6, 0xFFFFFFFF.toInt(), true)
            val close = "Close"
            val cw = font.width(close) + 10
            val hover = mouseX in (x + w - cw - 4) until (x + w - 4) && mouseY in (y + 4) until (y + 16)
            g.fill(x + w - cw - 4, y + 4, x + w - 4, y + 16, if (hover) 0xFF9A6FC8.toInt() else 0xFF5E3B84.toInt())
            g.drawString(font, close, x + w - cw + 1, y + 6, 0xFFFFFFFF.toInt(), false)
            if (news.isEmpty()) {
                g.drawCenteredString(font, "No news yet.", x + w / 2, y + 90, 0xFF8A96A3.toInt())
                g.drawCenteredString(font, "Eggs, visitors, evolutions and events show up here.", x + w / 2, y + 104, 0xFF6B7682.toInt())
                return
            }
            var ly = y + 26
            g.enableScissor(x, y + 22, x + w, y + h - 4)
            val now = System.currentTimeMillis()
            for ((i, n) in news.withIndex()) {
                if (i < scroll) continue
                val lines = font.split(Component.literal(n.text), w - 30)
                val rowH = 12 + lines.size * 10
                if (ly + rowH > y + h) break
                val c = when (n.kind) { "egg" -> 0xFFF2C94C; "evolve" -> 0xFF5EC8F0; "visitor" -> 0xFF7CD992; "purify" -> 0xFFE0A8F5; "town" -> 0xFFF07CB4; else -> 0xFFFFA25C }.toInt()
                g.fill(x + 8, ly + 2, x + 13, ly + 7, c)
                val ago = ((now - n.at) / 60000L).let { m -> if (m < 1) "just now" else if (m < 60) "${m}m ago" else "${m / 60}h ago" }
                g.drawString(font, "${n.valley}'s sanctuary · $ago", x + 18, ly, 0xFF8A96A3.toInt(), false)
                var ty = ly + 11
                for (l in lines) { g.drawString(font, l, x + 18, ty, 0xFFE6EDF3.toInt(), false); ty += 10 }
                ly += rowH + 4
            }
            g.disableScissor()
        }

        override fun mouseClicked(mouseX: Double, mouseY: Double, button: Int): Boolean {
            val x = (width - w) / 2
            val y = (height - h) / 2
            val cw = font.width("Close") + 10
            if (mouseX >= x + w - cw - 4 && mouseX < x + w - 4 && mouseY >= y + 4 && mouseY < y + 16) { onClose(); return true }
            return super.mouseClicked(mouseX, mouseY, button)
        }

        override fun mouseScrolled(mouseX: Double, mouseY: Double, scrollX: Double, scrollY: Double): Boolean {
            scroll = (scroll - scrollY.toInt()).coerceIn(0, (news.size - 1).coerceAtLeast(0))
            return true
        }
    }
}
