package com.rickygamer28.sanctuary

import com.rickygamer28.sanctuary.data.Sanctuary
import net.minecraft.core.BlockPos
import net.minecraft.core.registries.Registries
import net.minecraft.resources.ResourceKey
import net.minecraft.resources.ResourceLocation
import net.minecraft.server.MinecraftServer
import net.minecraft.server.level.ServerLevel
import net.minecraft.server.level.ServerPlayer
import net.minecraft.world.level.Level
import net.minecraft.world.level.levelgen.Heightmap

/** The Sanctuary dimension: every sanctuary is its own valley in here, far apart from the others. */
object SanctuaryDimension {
    val KEY: ResourceKey<Level> = ResourceKey.create(Registries.DIMENSION, ResourceLocation.fromNamespaceAndPath(CobblemonSanctuary.MOD_ID, "sanctuary"))

    /** Top of the flat ground the valleys are shaped from. */
    const val GROUND_Y = 63
    private const val SPACING = 2048
    private const val PER_ROW = 64

    fun level(server: MinecraftServer): ServerLevel? = server.getLevel(KEY)

    fun isSanctuary(level: Level) = level.dimension() == KEY

    fun centerForSlot(slot: Int): BlockPos = BlockPos((slot % PER_ROW) * SPACING + SPACING / 2, GROUND_Y + 1, (slot / PER_ROW) * SPACING + SPACING / 2)

    /** Takes a player into their sanctuary's hub, remembering where they came from. */
    fun travel(player: ServerPlayer, s: Sanctuary) {
        val level = level(player.server) ?: return player.sendSystemMessage(com.rickygamer28.sanctuary.ui.Text.error("The Sanctuary dimension isn't loaded. Is the mod installed on the server?"))
        if (!isSanctuary(player.level())) {
            val tag = Platform.current.playerData(player)
            tag.putString("sanctuary_return_dim", player.level().dimension().location().toString())
            tag.putDouble("sanctuary_return_x", player.x)
            tag.putDouble("sanctuary_return_y", player.y)
            tag.putDouble("sanctuary_return_z", player.z)
        }
        val x = s.center.x + 3
        val z = s.center.z + 3
        level.getChunk(x shr 4, z shr 4)
        val y = level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, x, z)
        player.teleportTo(level, x + 0.5, y.toDouble(), z + 0.5, player.yRot, player.xRot)
    }

    private val lastUnstuck = HashMap<java.util.UUID, Long>()

    /**
     * Out of anywhere a player can't get out of (they can't break blocks here): under the ground, straight up onto
     * it; anywhere else, back to the town, where one arrives. Once every 30 seconds.
     */
    fun unstuck(player: ServerPlayer) {
        val level = player.serverLevel()
        if (!isSanctuary(level)) return player.sendSystemMessage(com.rickygamer28.sanctuary.ui.Text.info("You're not in a sanctuary."))
        val s = Sanctuaries.data(player.server).near(player.blockPosition(), Sanctuaries.RIM)
            ?: return player.sendSystemMessage(com.rickygamer28.sanctuary.ui.Text.info("You're not in a sanctuary."))
        val now = level.gameTime
        val last = lastUnstuck[player.uuid]
        if (last != null && now - last < 600) return player.sendSystemMessage(com.rickygamer28.sanctuary.ui.Text.info("Wait a few seconds before using Unstuck again."))
        lastUnstuck[player.uuid] = now
        if (player.isPassenger) player.stopRiding()
        val x = player.blockX
        val z = player.blockZ
        val top = level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, x, z)
        // under the ground (a cave, a hole with a roof): straight up, if the ground there is safe to stand on
        val ground = BlockPos(x, top - 1, z)
        val safe = level.getFluidState(ground).isEmpty && level.getFluidState(ground.above()).isEmpty &&
            !level.getBlockState(ground).getCollisionShape(level, ground).isEmpty &&
            level.getBlockState(ground.above()).getCollisionShape(level, ground.above()).isEmpty &&
            level.getBlockState(ground.above(2)).getCollisionShape(level, ground.above(2)).isEmpty
        player.fallDistance = 0f
        if (top > player.blockY + 2 && safe) {
            player.teleportTo(level, x + 0.5, top.toDouble(), z + 0.5, player.yRot, player.xRot)
            player.sendSystemMessage(com.rickygamer28.sanctuary.ui.Text.info("Up you go."))
            return
        }
        // anywhere else: the town, where one arrives
        travel(player, s)
        player.sendSystemMessage(com.rickygamer28.sanctuary.ui.Text.info("Back to the town."))
    }

    /** Back to where the player came from (or the world spawn). */
    fun returnHome(player: ServerPlayer) {
        val server = player.server
        val tag = Platform.current.playerData(player)
        val dim = ResourceLocation.tryParse(tag.getString("sanctuary_return_dim"))
        val target = dim?.let { server.getLevel(ResourceKey.create(Registries.DIMENSION, it)) }
        if (target != null && tag.contains("sanctuary_return_x")) {
            player.teleportTo(target, tag.getDouble("sanctuary_return_x"), tag.getDouble("sanctuary_return_y"), tag.getDouble("sanctuary_return_z"), player.yRot, player.xRot)
        } else {
            val ow = server.overworld()
            val spawn = ow.sharedSpawnPos
            player.teleportTo(ow, spawn.x + 0.5, spawn.y.toDouble(), spawn.z + 0.5, player.yRot, player.xRot)
        }
    }
}
