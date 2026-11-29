package com.rickygamer28.sanctuary.compat.jade

import com.cobblemon.mod.common.entity.pokemon.PokemonEntity
import com.rickygamer28.sanctuary.CobblemonSanctuary
import com.rickygamer28.sanctuary.SanctuaryDimension
import com.rickygamer28.sanctuary.block.BasketLinkBlock
import com.rickygamer28.sanctuary.block.EggNestBlock
import com.rickygamer28.sanctuary.block.GatheringBasketBlock
import com.rickygamer28.sanctuary.block.IncubatorBlock
import com.rickygamer28.sanctuary.block.SanctuaryCoreBlock
import com.rickygamer28.sanctuary.compat.LookInfo
import net.minecraft.nbt.CompoundTag
import net.minecraft.resources.ResourceLocation
import net.minecraft.server.level.ServerLevel
import net.minecraft.server.level.ServerPlayer
import snownee.jade.api.BlockAccessor
import snownee.jade.api.EntityAccessor
import snownee.jade.api.IBlockComponentProvider
import snownee.jade.api.IEntityComponentProvider
import snownee.jade.api.IServerDataProvider
import snownee.jade.api.ITooltip
import snownee.jade.api.IWailaClientRegistration
import snownee.jade.api.IWailaCommonRegistration
import snownee.jade.api.IWailaPlugin
import snownee.jade.api.WailaPlugin
import snownee.jade.api.config.IPluginConfig

/** Jade: what a resident or visitor is (home, friends, what it's doing) and how the sanctuary's blocks are doing. */
@WailaPlugin
class SanctuaryJadePlugin : IWailaPlugin {
    override fun register(registration: IWailaCommonRegistration) {
        registration.registerEntityDataProvider(Residents, PokemonEntity::class.java)
        for (c in BLOCKS) registration.registerBlockDataProvider(Blocks, c)
    }

    override fun registerClient(registration: IWailaClientRegistration) {
        registration.registerEntityComponent(Residents, PokemonEntity::class.java)
        for (c in BLOCKS) registration.registerBlockComponent(Blocks, c)
    }

    object Residents : IEntityComponentProvider, IServerDataProvider<EntityAccessor> {
        private val UID: ResourceLocation = ResourceLocation.fromNamespaceAndPath(CobblemonSanctuary.MOD_ID, "residents")
        override fun getUid(): ResourceLocation = UID
        override fun appendTooltip(tooltip: ITooltip, accessor: EntityAccessor, config: IPluginConfig) {
            for (line in LookInfo.read(accessor.serverData)) tooltip.add(line)
        }
        override fun appendServerData(data: CompoundTag, accessor: EntityAccessor) {
            runCatching { LookInfo.writeEntity(data, accessor.player as? ServerPlayer, accessor.entity) }
        }
        override fun shouldRequestData(accessor: EntityAccessor): Boolean =
            accessor.entity is PokemonEntity && SanctuaryDimension.isSanctuary(accessor.level)
    }

    object Blocks : IBlockComponentProvider, IServerDataProvider<BlockAccessor> {
        private val UID: ResourceLocation = ResourceLocation.fromNamespaceAndPath(CobblemonSanctuary.MOD_ID, "blocks")
        override fun getUid(): ResourceLocation = UID
        override fun appendTooltip(tooltip: ITooltip, accessor: BlockAccessor, config: IPluginConfig) {
            for (line in LookInfo.read(accessor.serverData)) tooltip.add(line)
        }
        override fun appendServerData(data: CompoundTag, accessor: BlockAccessor) {
            val level = accessor.level as? ServerLevel ?: return
            runCatching { LookInfo.writeBlock(data, accessor.player as? ServerPlayer, level, accessor.position, accessor.blockState, accessor.blockEntity) }
        }
    }

    private companion object {
        val BLOCKS = listOf(GatheringBasketBlock::class.java, BasketLinkBlock::class.java, IncubatorBlock::class.java, EggNestBlock::class.java, SanctuaryCoreBlock::class.java)
    }
}
