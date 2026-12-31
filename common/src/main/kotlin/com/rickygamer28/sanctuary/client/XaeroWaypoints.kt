package com.rickygamer28.sanctuary.client

import com.rickygamer28.sanctuary.CobblemonSanctuary
import com.rickygamer28.sanctuary.Platform
import com.rickygamer28.sanctuary.SanctuaryDimension
import net.minecraft.client.Minecraft
import net.minecraft.resources.ResourceLocation

/**
 * Xaero's Minimap: a waypoint on each of the sanctuary's buildings, shown on Xaero's World Map (not floating in the
 * world, where a town's worth of them would be in the way). They're Xaero's "third-party" waypoints, which it keeps
 * apart from the player's own and never saves, so they're simply replaced when the map changes. Reached by
 * reflection (nothing is needed without it); if Xaero's classes ever don't fit, it switches itself off.
 */
object XaeroWaypoints {
    private val present: Boolean by lazy {
        runCatching { Platform.current.isModLoaded("xaerominimap") || Platform.current.isModLoaded("xaerominimapfair") }.getOrDefault(false)
    }
    private val ORIGIN: ResourceLocation = ResourceLocation.fromNamespaceAndPath(CobblemonSanctuary.MOD_ID, "buildings")

    /** New markers came, not yet handed to Xaero (its session may not be up yet when they arrive). */
    @Volatile private var pending = false
    @Volatile private var broken = false
    private var ticks = 0

    /** The markers changed (from ClientRegions). */
    fun update() {
        if (!present || broken) return
        pending = true
        val mc = Minecraft.getInstance()
        if (mc.isSameThread) tryNow() else mc.execute { tryNow() }
    }

    /** From the client tick: try again now and then while Xaero wasn't ready. */
    fun tick() {
        if (!pending || broken || ++ticks % 40 != 0) return
        tryNow()
    }

    private fun tryNow() {
        if (!present || broken) { pending = false; return }
        try {
            if (apply()) pending = false
        } catch (e: Throwable) {
            broken = true; pending = false
            CobblemonSanctuary.LOGGER.warn("Couldn't put the sanctuary's buildings on Xaero's maps (its version may not match): {}", e.toString())
        }
    }

    /** A public method of [target] called [name] that takes [args]. */
    private fun call(target: Any, name: String, vararg args: Any?): Any? {
        val m = target.javaClass.methods.firstOrNull { m ->
            m.name == name && m.parameterCount == args.size &&
                m.parameterTypes.withIndex().all { (i, t) -> args[i] == null || box(t).isInstance(args[i]) }
        } ?: throw NoSuchMethodException("${target.javaClass.name}.$name")
        return m.invoke(target, *args)
    }

    private fun box(t: Class<*>): Class<*> = when (t) {
        Integer.TYPE -> Integer::class.java; java.lang.Boolean.TYPE -> java.lang.Boolean::class.java; else -> t
    }

    /** True when done (false: Xaero isn't ready yet). */
    private fun apply(): Boolean {
        val module = Class.forName("xaero.hud.minimap.BuiltInHudModules").getField("MINIMAP").get(null)
        val session = call(module, "getCurrentSession") ?: return false
        val worlds = call(session, "getWorldManager") ?: return false
        val root = call(worlds, "getAutoRootContainer") ?: return false
        val dims = call(session, "getDimensionHelper") ?: return false
        val dir = call(dims, "getDimensionDirectoryName", SanctuaryDimension.KEY) as? String ?: return false
        val path = call(call(root, "getPath") ?: return false, "resolve", dir) ?: return false
        val container = call(root, "addSubContainer", path) ?: return false
        val manager = call(container, "getThirdPartyWaypointManager") ?: return false
        val set = call(manager, "get", ORIGIN) ?: return false
        call(set, "clear")
        val waypoint = Class.forName("xaero.common.minimap.waypoints.Waypoint")
        val colors = Class.forName("xaero.hud.minimap.waypoint.WaypointColor").enumConstants
        val purpose = Class.forName("xaero.hud.minimap.waypoint.WaypointPurpose").enumConstants.first { (it as Enum<*>).name == "NORMAL" }
        val visibility = runCatching {
            Class.forName("xaero.common.minimap.waypoints.WaypointVisibilityType").enumConstants.firstOrNull { (it as Enum<*>).name == "WORLD_MAP_LOCAL" }
        }.getOrNull()
        val make = waypoint.constructors.first { c ->
            c.parameterCount == 7 && c.parameterTypes[5] == colors.first().javaClass && c.parameterTypes[6] == purpose.javaClass
        }
        for (m in ClientRegions.marks) {
            val color = colors.minBy { c -> distance(runCatching { call(c, "getHex") as Int }.getOrDefault(0xFFFFFF), m.color) }
            val wp = make.newInstance(m.x, m.y, m.z, m.name, m.tag.ifEmpty { m.name.take(1) }, color, purpose)
            if (visibility != null) runCatching { call(wp, "setVisibility", visibility) }
            call(set, "add", "${m.icon}:${m.x}:${m.z}", wp)
        }
        return true
    }

    private fun distance(a: Int, b: Int): Int {
        val dr = ((a shr 16) and 255) - ((b shr 16) and 255)
        val dg = ((a shr 8) and 255) - ((b shr 8) and 255)
        val db = (a and 255) - (b and 255)
        return dr * dr * 3 + dg * dg * 4 + db * db * 2
    }
}
