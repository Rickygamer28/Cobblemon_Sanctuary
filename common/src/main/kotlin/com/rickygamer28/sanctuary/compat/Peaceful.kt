package com.rickygamer28.sanctuary.compat

import com.cobblemon.mod.common.entity.pokemon.PokemonEntity
import com.rickygamer28.sanctuary.Platform
import com.rickygamer28.sanctuary.SanctuaryDimension
import com.rickygamer28.sanctuary.life.SanctuaryTethering
import com.rickygamer28.sanctuary.life.Visitors
import net.minecraft.server.MinecraftServer
import net.minecraft.world.damagesource.DamageSource
import net.minecraft.world.entity.Entity
import net.minecraft.world.entity.ai.memory.MemoryModuleType

/**
 * Residents and visitors never fight. Mods like Cobblemon: Fight or Flight make wild Pokémon attack players (and
 * owned ones defend their trainer), and visitors are wild: in the valley that's turned off. They can't hurt anyone
 * there, and with Fight or Flight installed whatever they set out to attack is forgotten straight away.
 */
object Peaceful {
    private val fightOrFlight: Boolean by lazy { runCatching { Platform.current.isModLoaded("fightorflight") }.getOrDefault(false) }

    /** A resident or a visitor (they live by the sanctuary's rules, not a trainer's orders). */
    fun isCalm(e: Entity?): Boolean =
        e is PokemonEntity && SanctuaryDimension.isSanctuary(e.level()) && (e.tethering is SanctuaryTethering || Visitors.isVisitor(e))

    /** Damage dealt by a resident or a visitor, directly or with a move's projectile or blast. */
    fun fromCalm(source: DamageSource): Boolean = isCalm(source.entity) || isCalm(source.directEntity)

    /** Called every server tick. */
    fun tick(server: MinecraftServer) {
        if (!fightOrFlight || server.tickCount % 5 != 0) return
        val level = SanctuaryDimension.level(server) ?: return
        for (e in level.allEntities) {
            if (e !is PokemonEntity || !isCalm(e)) continue
            val brain = e.brain
            if (e.target == null && !brain.hasMemoryValue(MemoryModuleType.ATTACK_TARGET) && !brain.hasMemoryValue(MemoryModuleType.ANGRY_AT)) continue
            e.target = null
            brain.eraseMemory(MemoryModuleType.ATTACK_TARGET)
            brain.eraseMemory(MemoryModuleType.ANGRY_AT)
        }
    }
}
