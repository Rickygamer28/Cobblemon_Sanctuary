package com.rickygamer28.sanctuary.compat.maps

import com.rickygamer28.sanctuary.Platform
import com.rickygamer28.sanctuary.Sanctuaries
import com.rickygamer28.sanctuary.SanctuaryDimension
import com.rickygamer28.sanctuary.data.Sanctuary
import com.rickygamer28.sanctuary.life.Residents
import com.rickygamer28.sanctuary.ui.typeColor
import com.rickygamer28.sanctuary.world.ZoneLayout
import net.minecraft.nbt.CompoundTag
import net.minecraft.nbt.ListTag
import net.minecraft.network.codec.ByteBufCodecs
import net.minecraft.network.codec.StreamCodec
import net.minecraft.network.protocol.common.custom.CustomPacketPayload
import net.minecraft.resources.ResourceLocation
import net.minecraft.server.MinecraftServer
import net.minecraft.server.level.ServerLevel
import net.minecraft.world.level.levelgen.Heightmap
import java.util.UUID

/** Server → client: the town and the awake habitats of the sanctuary the player is in, for map mods' waypoints. */
class MarkersPayload(val tag: CompoundTag) : CustomPacketPayload {
    override fun type(): CustomPacketPayload.Type<MarkersPayload> = TYPE

    companion object {
        val TYPE = CustomPacketPayload.Type<MarkersPayload>(ResourceLocation.fromNamespaceAndPath(com.rickygamer28.sanctuary.CobblemonSanctuary.MOD_ID, "markers"))
        val CODEC: StreamCodec<io.netty.buffer.ByteBuf, MarkersPayload> = ByteBufCodecs.COMPOUND_TAG.map({ MarkersPayload(it) }, { it.tag })
    }
}

/**
 * Tells each player in the Sanctuary dimension where the town and the habitats of the valley they're in are, so
 * Xaero's Minimap and JourneyMap can show them as waypoints. Only sent when it changes (a habitat woke up, they
 * walked into another valley, they left).
 */
object MapMarkers {
    private val sent = HashMap<UUID, Int>()
    /** Heights found for each place once its ground was loaded. */
    private val heights = HashMap<String, Int>()

    /** Called every server tick. */
    fun tick(server: MinecraftServer) {
        if (server.tickCount % 40 != 0) return
        val level = SanctuaryDimension.level(server)
        for (p in server.playerList.players) {
            val s = if (level != null && p.level() === level) Sanctuaries.at(level, p.blockPosition()) else null
            val tag = if (s != null && level != null) build(level, s) else CompoundTag()
            val key = tag.hashCode()
            if (sent[p.uuid] == key) continue
            // nothing to take away for someone who never had any
            if (s == null && p.uuid !in sent) continue
            sent[p.uuid] = key
            runCatching { Platform.current.sendToPlayer(p, MarkersPayload(tag)) }
        }
        if (sent.size > server.playerList.playerCount * 2 + 16) sent.keys.retainAll(server.playerList.players.map { it.uuid }.toSet())
    }

    fun forget(player: UUID) { sent.remove(player) }

    fun build(level: ServerLevel, s: Sanctuary): CompoundTag {
        val list = ListTag()
        fun add(name: String, zone: String, x: Int, z: Int) {
            val hk = "${s.id}/$zone"
            val y = heights[hk] ?: if (level.hasChunk(x shr 4, z shr 4)) level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, x, z).also { heights[hk] = it } else SanctuaryDimension.GROUND_Y + 2
            list.add(CompoundTag().also { it.putString("n", name); it.putString("z", zone); it.putInt("x", x); it.putInt("y", y); it.putInt("zz", z); it.putInt("c", typeColor(zone)) })
        }
        add("${s.ownerName}'s Town", ZoneLayout.HUB, s.center.x, s.center.z)
        for (zone in ZoneLayout.zonesOf(s)) {
            if (zone == ZoneLayout.HUB || zone !in s.habitats || zone !in s.unlocked) continue
            val (x, z) = ZoneLayout.anchor(s, zone)
            add(Residents.zoneName(zone).replaceFirstChar { it.uppercase() }, zone, x, z)
        }
        return CompoundTag().also { it.putString("id", s.id.toString()); it.put("p", list) }
    }
}
