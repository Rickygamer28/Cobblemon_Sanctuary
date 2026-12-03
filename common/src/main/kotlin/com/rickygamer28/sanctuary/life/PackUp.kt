package com.rickygamer28.sanctuary.life

import com.rickygamer28.sanctuary.Sanctuaries
import com.rickygamer28.sanctuary.data.Sanctuary
import com.rickygamer28.sanctuary.ui.Text
import com.rickygamer28.sanctuary.world.Landmarks
import net.minecraft.core.BlockPos
import net.minecraft.server.MinecraftServer
import net.minecraft.server.level.ServerLevel
import net.minecraft.world.item.ItemStack
import net.minecraft.world.level.block.Blocks

/**
 * Before the valley (or part of it) is built again, the things players put down in it (beds, bouncy balls, feeding
 * troughs…) are picked up and handed back to the owner, so the new land is built clean around nothing and nothing is
 * left buried or floating. Whatever can't be handed over now (the owner's away, their pockets are full) waits for them
 * in [Sanctuary.returns] and is given back the next time they're around.
 */
object PackUp {
    /** Picks up every player's piece within [radius] of (x, z), or all of them when [radius] is null. Returns how many. */
    fun pack(level: ServerLevel, s: Sanctuary, x: Int = 0, z: Int = 0, radius: Int? = null, zone: String? = null): Int {
        var n = 0
        for ((packed, kind) in s.props.entries.toList()) {
            if (!kind.startsWith("player_")) continue
            val p = BlockPos.of(packed)
            if (radius != null && (p.x - x) * (p.x - x) + (p.z - z) * (p.z - z) > radius * radius) continue
            if (zone != null && com.rickygamer28.sanctuary.world.ZoneLayout.locate(s, p.x, p.z)?.zone != zone) continue
            // (the town's own beds, in the rest house, are part of it)
            if (Landmarks.near(s, p.x, p.z)) continue
            val st = level.getBlockState(p)
            val item = st.block.asItem()
            if (st.isAir || item == net.minecraft.world.item.Items.AIR) { s.props.remove(packed); continue }
            level.setBlock(p, Blocks.AIR.defaultBlockState(), 3)
            s.props.remove(packed)
            s.returns += ItemStack(item)
            n++
        }
        if (n > 0) {
            Sanctuaries.data(level).setDirty()
            deliver(level.server, s)
        }
        return n
    }

    /** Hands back what's waiting, if the owner's here. */
    fun deliver(server: MinecraftServer, s: Sanctuary) {
        if (s.returns.isEmpty()) return
        val owner = server.playerList.getPlayer(s.owner) ?: return
        var given = 0
        val it = s.returns.iterator()
        while (it.hasNext()) {
            val stack = it.next()
            val n = stack.count
            if (!owner.inventory.add(stack) && !stack.isEmpty) break
            given += n
            it.remove()
        }
        if (given > 0) {
            owner.displayClientMessage(Text.info("The things placed in your valley were picked up before it was rebuilt: $given given back to you" +
                (if (s.returns.isNotEmpty()) " (more when you have room)." else ".")), false)
            Sanctuaries.data(server).setDirty()
        }
    }

    /** Once a second: anyone with things waiting gets them back. */
    fun serverSecond(server: MinecraftServer) {
        for ((_, s) in Sanctuaries.all(server)) if (s.returns.isNotEmpty()) deliver(server, s)
    }
}
