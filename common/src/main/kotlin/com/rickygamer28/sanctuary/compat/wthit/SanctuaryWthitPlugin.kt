package com.rickygamer28.sanctuary.compat.wthit

import com.cobblemon.mod.common.entity.pokemon.PokemonEntity
import com.rickygamer28.sanctuary.block.BasketLinkBlockEntity
import com.rickygamer28.sanctuary.block.IncubatorBlockEntity
import com.rickygamer28.sanctuary.compat.LookInfo
import mcp.mobius.waila.api.IBlockAccessor
import mcp.mobius.waila.api.IBlockComponentProvider
import mcp.mobius.waila.api.IClientRegistrar
import mcp.mobius.waila.api.ICommonRegistrar
import mcp.mobius.waila.api.IDataProvider
import mcp.mobius.waila.api.IDataWriter
import mcp.mobius.waila.api.IEntityAccessor
import mcp.mobius.waila.api.IEntityComponentProvider
import mcp.mobius.waila.api.IPluginConfig
import mcp.mobius.waila.api.IServerAccessor
import mcp.mobius.waila.api.ITooltip
import mcp.mobius.waila.api.IWailaClientPlugin
import mcp.mobius.waila.api.IWailaCommonPlugin
import net.minecraft.server.level.ServerLevel
import net.minecraft.world.level.block.entity.BlockEntity

/**
 * WTHIT: the same lines as with Jade (from waila_plugins.json). WTHIT only asks the server about blocks that have a
 * block entity, so here the Incubator and the Basket Link show theirs.
 */
class SanctuaryWthitCommon : IWailaCommonPlugin {
    override fun register(registrar: ICommonRegistrar) {
        registrar.entityData(ResidentData, PokemonEntity::class.java)
        registrar.blockData(BlockData, IncubatorBlockEntity::class.java)
        registrar.blockData(BlockData, BasketLinkBlockEntity::class.java)
    }
}

class SanctuaryWthitClient : IWailaClientPlugin {
    override fun register(registrar: IClientRegistrar) {
        registrar.body(ResidentLines, PokemonEntity::class.java)
        registrar.body(BlockLines, IncubatorBlockEntity::class.java)
        registrar.body(BlockLines, BasketLinkBlockEntity::class.java)
    }
}

object ResidentData : IDataProvider<PokemonEntity> {
    override fun appendData(data: IDataWriter, accessor: IServerAccessor<PokemonEntity>, config: IPluginConfig) {
        runCatching { LookInfo.writeEntity(data.raw(), accessor.player, accessor.target) }
    }
}

object BlockData : IDataProvider<BlockEntity> {
    override fun appendData(data: IDataWriter, accessor: IServerAccessor<BlockEntity>, config: IPluginConfig) {
        val be = accessor.target
        val level = be.level as? ServerLevel ?: return
        runCatching { LookInfo.writeBlock(data.raw(), accessor.player, level, be.blockPos, be.blockState, be) }
    }
}

object ResidentLines : IEntityComponentProvider {
    override fun appendBody(tooltip: ITooltip, accessor: IEntityAccessor, config: IPluginConfig) {
        for (line in LookInfo.read(accessor.data.raw())) tooltip.addLine(line)
    }
}

object BlockLines : IBlockComponentProvider {
    override fun appendBody(tooltip: ITooltip, accessor: IBlockAccessor, config: IPluginConfig) {
        for (line in LookInfo.read(accessor.data.raw())) tooltip.addLine(line)
    }
}
