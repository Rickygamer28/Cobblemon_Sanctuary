package com.rickygamer28.sanctuary.world

import com.rickygamer28.sanctuary.SanctuaryConfig
import com.rickygamer28.sanctuary.SanctuaryDimension
import net.minecraft.core.BlockPos
import net.minecraft.network.protocol.game.ClientboundLevelChunkWithLightPacket
import net.minecraft.server.level.ServerLevel
import net.minecraft.world.level.ChunkPos
import java.util.UUID

/**
 * Building without streaming every block. While the builder works on a valley, the blocks it changes aren't sent to
 * the players one by one (tens of thousands of little updates a second, which their game would redraw chunk after
 * chunk, and in single player on the same computer as the builder); the chunks it touched are remembered instead,
 * and once the valley is done (or a chunk has been left alone for a while, on a long build) each is sent to the
 * players whole, a few a tick. They see the finished valley appear rather than watching it being put together,
 * and the builder gets the time the streaming took. Nothing is ever held back round a player (two chunks every way):
 * whatever happens where someone is (the builder's work, or what they do themselves) goes to them at once, as it
 * always did, so a player's own digging, building and using is never lost on their screen. Off with the
 * "quietBuild" setting.
 */
object QuietBuild {
    /** On for the length of the builder's own work on one valley (the mixin on ServerLevel asks). */
    @JvmField @Volatile var current: UUID? = null

    /** The chunks round the players in the valley's level while the builder works (never held back). */
    private val nearPlayers = HashSet<Long>()

    /** The builder starts its work on valley [id] this tick. */
    fun begin(level: ServerLevel, id: UUID) {
        nearPlayers.clear()
        for (p in level.players()) {
            val cx = p.blockX shr 4; val cz = p.blockZ shr 4
            for (dx in -2..2) for (dz in -2..2) nearPlayers += ChunkPos.asLong(cx + dx, cz + dz)
        }
        current = id
    }

    /** …and is done for this tick. */
    fun end() { current = null; nearPlayers.clear() }

    /** Per valley: each chunk the builder changed, and when it last did. */
    private val dirty = HashMap<UUID, LinkedHashMap<Long, Long>>()

    /** After this long untouched, a chunk is sent even while the valley is still being built (a long build). */
    private const val SETTLED = 20L * 15
    /** Sent at most this many a tick (sending a chunk takes a moment). */
    private const val PER_TICK = 24

    fun enabled(): Boolean = runCatching { SanctuaryConfig.quietBuild.get() }.getOrDefault(true)

    /**
     * From the mixin: a block changed in [level] at [pos]. True: held back (it's the builder's own work, on the
     * server's thread); the chunk is sent whole later.
     */
    @JvmStatic
    fun swallow(level: ServerLevel, pos: BlockPos): Boolean {
        val id = current ?: return false
        if (!SanctuaryDimension.isSanctuary(level) || !level.server.isSameThread) return false
        val chunk = ChunkPos.asLong(pos.x shr 4, pos.z shr 4)
        // (never round a player: that goes to them at once)
        if (chunk in nearPlayers) return false
        dirty.getOrPut(id) { LinkedHashMap() }[chunk] = level.gameTime
        held++
        return true
    }

    /** After the builder's work on [id] this tick: sends what's ready ([building]: the valley's still being built). */
    fun tick(level: ServerLevel, id: UUID, building: Boolean) {
        val map = dirty[id] ?: return
        if (map.isEmpty()) { dirty.remove(id); return }
        val now = level.gameTime
        // (a player who walks towards ground held back gets it before they're there)
        val near = HashSet<Long>()
        for (p in level.players()) {
            val cx = p.blockX shr 4; val cz = p.blockZ shr 4
            for (dx in -3..3) for (dz in -3..3) near += ChunkPos.asLong(cx + dx, cz + dz)
        }
        var sent = 0
        val it = map.entries.iterator()
        while (it.hasNext() && sent < PER_TICK) {
            val (chunk, at) = it.next()
            // (done: everything, once its light has had a second to settle; still building: only what's settled, and
            // what a player's coming up to)
            val wait = if (!building) 20L else if (chunk in near) 10L else SETTLED
            if (now - at < wait) continue
            send(level, chunk)
            it.remove()
            sent++
        }
    }

    /** Sends the chunk whole to the players who have it loaded. */
    private fun send(level: ServerLevel, packed: Long) {
        val cp = ChunkPos(packed)
        val chunk = level.chunkSource.getChunkNow(cp.x, cp.z) ?: return
        val players = level.chunkSource.chunkMap.getPlayers(cp, false)
        if (players.isEmpty()) return
        val packet = ClientboundLevelChunkWithLightPacket(chunk, level.lightEngine, null, null)
        for (p in players) p.connection.send(packet)
    }

    /** The valley went away: nothing left to send for it. */
    fun forget(id: UUID) { dirty.remove(id) }

    /** For the self test: block changes held back so far. */
    @Volatile var held = 0L

    /** For the self test: chunks held back now. */
    fun pending(id: UUID): Int = dirty[id]?.size ?: 0
}
