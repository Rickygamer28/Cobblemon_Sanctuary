package com.rickygamer28.sanctuary

import com.cobblemon.mod.common.entity.pokemon.PokemonEntity
import com.mojang.brigadier.CommandDispatcher
import com.mojang.logging.LogUtils
import com.rickygamer28.sanctuary.data.SanctuaryData
import com.rickygamer28.sanctuary.life.Residents
import com.rickygamer28.sanctuary.life.SanctuaryTethering
import com.rickygamer28.sanctuary.registry.ModContent
import com.rickygamer28.sanctuary.ui.Interactions
import com.rickygamer28.sanctuary.ui.Text
import net.minecraft.commands.CommandSourceStack
import net.minecraft.core.BlockPos
import net.minecraft.server.MinecraftServer
import net.minecraft.server.level.ServerLevel
import net.minecraft.server.level.ServerPlayer
import net.minecraft.world.InteractionResult
import net.minecraft.world.damagesource.DamageSource
import net.minecraft.world.entity.Entity
import net.minecraft.world.entity.LivingEntity
import net.minecraft.world.entity.player.Player
import net.minecraft.world.item.ItemStack
import net.minecraft.world.level.ChunkPos
import net.minecraft.world.level.Level
import net.minecraft.world.level.block.state.BlockState
import org.slf4j.Logger
import java.util.UUID

/**
 * The mod itself, the same on every loader: the loader's entry point sets [Platform.current], registers
 * [ModContent], and calls these hooks from its own events.
 */
object CobblemonSanctuary {
    const val MOD_ID = "cobblemon_sanctuary"
    val LOGGER: Logger = LogUtils.getLogger()

    /** The running server (null when none is running). */
    @Volatile
    var server: MinecraftServer? = null

    fun serverStarting(s: MinecraftServer) {
        server = s; com.rickygamer28.sanctuary.life.MegaCompat.hookBattles(); com.rickygamer28.sanctuary.life.Riding.hook()
        com.rickygamer28.sanctuary.compat.RaidDens.hook()
    }
    // types can change when the game loads its data (Gravelmon retypes some Pokémon) or on /reload: read them again
    fun serverStarted() {
        com.rickygamer28.sanctuary.world.TypeLogic.clearCache()
        // 1.28: families start at 55 (was 70); worlds still on the old default get the new one, once
        runCatching {
            if (!SanctuaryConfig.bondsDefaults.get()) {
                if (SanctuaryConfig.familyFriendship.get() == 70) SanctuaryConfig.familyFriendship.set(55)
                SanctuaryConfig.bondsDefaults.set(true)
                SanctuaryConfig.bondsDefaults.save()
            }
            // the shorter form times, for worlds still on the old ones
            if (!SanctuaryConfig.formDefaults.get()) {
                if (SanctuaryConfig.megaMinSeconds.get() == 30) SanctuaryConfig.megaMinSeconds.set(20)
                if (SanctuaryConfig.megaMaxSeconds.get() == 300) SanctuaryConfig.megaMaxSeconds.set(180)
                SanctuaryConfig.formDefaults.set(true)
                SanctuaryConfig.formDefaults.save()
            }
        }
    }
    fun dataReloaded() = com.rickygamer28.sanctuary.world.TypeLogic.clearCache()
    /** Before Cobblemon saves the PCs, so no Pokémon is saved still linked to the sanctuary. */
    fun serverStopping() {
        server?.let { s -> runCatching { com.rickygamer28.sanctuary.life.Spectacles.shutdown(s) } }
        Residents.shutdownAll()
    }
    fun serverStopped() { server = null; com.rickygamer28.sanctuary.world.StructureGuard.reset() }

    fun registerCommands(dispatcher: CommandDispatcher<CommandSourceStack>) = SanctuaryCommand.register(dispatcher)

    fun serverTick(server: MinecraftServer) {
        if (SelfTest.active) SelfTest.tick(server)
        com.rickygamer28.sanctuary.compat.TrainerVisits.serverTick()
        com.rickygamer28.sanctuary.compat.Peaceful.tick(server)
        com.rickygamer28.sanctuary.life.Advancements.tick(server)
        // (forms the sanctuary gave end on time, and never follow a Pokémon into its trainer's party)
        if (server.tickCount % 20 == 7) runCatching { Perf.time("megas.parties") { com.rickygamer28.sanctuary.life.MegaCompat.serverSecond(server) } }
        if (server.tickCount % 20 == 13) runCatching { Perf.time("packUp") { com.rickygamer28.sanctuary.life.PackUp.serverSecond(server) } }
        // CobbleDollars owed to players who were away; FTB teams living in sanctuaries
        if (server.tickCount % 600 == 41) runCatching { com.rickygamer28.sanctuary.compat.CobbleDollars.payOwed(server) }
        if (server.tickCount % 600 == 83) runCatching { com.rickygamer28.sanctuary.compat.FtbBridge.syncAll(server) }
        // riders of residents get off by holding sneak (Cobblemon's own way off doesn't always reach a resident)
        runCatching { com.rickygamer28.sanctuary.life.Riding.tick(server) }
        // eruptions, meteors, auroras: what flies, flows and cools, a tick at a time
        runCatching { Perf.time("events") { com.rickygamer28.sanctuary.life.Spectacles.tick(server) } }
        // where each player's residents live, for Cobblemon Expeditions' board
        if (server.tickCount % 100 == 0) Perf.time("expeditions.homes") { com.rickygamer28.sanctuary.life.Expeditions.syncHomes(server) }
        val level = SanctuaryDimension.level(server) ?: return
        val data = SanctuaryData.get(server)
        if (data.sanctuaries.isEmpty()) return
        for (s in data.sanctuaries.values.toList()) {
            if (SelfTest.isTest(s)) continue
            try {
                Perf.time("sanctuary (all)") { Residents.tick(level, data, s) }
            } catch (e: Exception) {
                LOGGER.error("Sanctuary tick failed for ${s.id}", e)
            }
        }
    }

    fun playerTick(player: Player) = com.rickygamer28.sanctuary.life.Families.onPlayerTick(player)
    fun playerLoggedOut(id: UUID) {
        com.rickygamer28.sanctuary.life.Families.forgetPlayer(id)
        com.rickygamer28.sanctuary.compat.MapOverlay.forget(id)
        com.rickygamer28.sanctuary.compat.MoonEvents.forget(id)
    }

    /**
     * Right-clicking a resident while holding the Journal opens its menu; a visitor can be fed or petted.
     * Returns the result when it was handled (the normal interaction is then stopped), or null.
     */
    fun entityInteract(player: Player, target: Entity, stack: ItemStack): InteractionResult? {
        if (target !is PokemonEntity) return null
        if (com.rickygamer28.sanctuary.life.Visitors.isVisitor(target)) {
            val sp = player as? ServerPlayer ?: return null
            return if (com.rickygamer28.sanctuary.life.Visitors.interact(sp, target, stack)) InteractionResult.SUCCESS else null
        }
        // sneak and right-click a resident with an empty hand: get on it (when the valley lets you)
        if (player.isShiftKeyDown && stack.isEmpty) com.rickygamer28.sanctuary.life.Riding.interact(player, target)?.let { return it }
        // a visitor: pet it (empty hand) or feed it (a berry), when the owner lets visitors do that
        if (player is ServerPlayer && !player.isShiftKeyDown && target.tethering is SanctuaryTethering) {
            val action = if (stack.isEmpty) "pet" else if (Interactions.isBerry(stack)) "feed" else null
            if (action != null && Interactions.guest(player, target, action)) return InteractionResult.SUCCESS
        }
        if (!stack.`is`(ModContent.JOURNAL.get())) return residentPage(player, target, stack)
        val tethering = target.tethering as? SanctuaryTethering ?: return null
        val sp = player as? ServerPlayer ?: return InteractionResult.SUCCESS
        val found = Sanctuaries.find(sp.server, tethering.sanctuaryId)
        if (found == null || !found.second.isMember(sp.uuid)) {
            sp.sendSystemMessage(Text.info("${target.pokemon.getDisplayName(false).string} lives in someone else's sanctuary."))
            return InteractionResult.SUCCESS
        }
        Interactions.act(sp, target.pokemon.uuid, "menu", null)
        return InteractionResult.SUCCESS
    }

    private val lastPage = HashMap<UUID, Long>()

    /** Right-click a resident with an empty hand (not sneaking): its page in the Sanctuary screen. */
    private fun residentPage(player: Player, target: PokemonEntity, stack: ItemStack): InteractionResult? {
        if (!stack.isEmpty || player.isShiftKeyDown) return null
        val sp = player as? ServerPlayer ?: return null
        val tethering = target.tethering as? SanctuaryTethering ?: return null
        val found = Sanctuaries.find(sp.server, tethering.sanctuaryId) ?: return null
        if (!found.second.isMember(sp.uuid)) return null
        // once per click (the game asks for each hand)
        val now = sp.serverLevel().gameTime
        if (now - (lastPage[sp.uuid] ?: -100L) < 5) return InteractionResult.SUCCESS
        lastPage[sp.uuid] = now
        com.rickygamer28.sanctuary.ui.SanctuaryGuis.openResident(sp, found.second, target.pokemon.uuid)
        return InteractionResult.SUCCESS
    }

    /** Nothing hurts Pokémon in the Sanctuary: no cactus, magma, falls, drowning or attacks. Only /kill still works. */
    fun allowDamage(entity: LivingEntity, source: DamageSource): Boolean {
        // residents and visitors never hurt anyone (Fight or Flight and the like)
        if (!entity.level().isClientSide && com.rickygamer28.sanctuary.compat.Peaceful.fromCalm(source)) return false
        if (entity !is PokemonEntity) return true
        if (entity.level().isClientSide || !SanctuaryDimension.isSanctuary(entity.level())) return true
        if (source.`is`(net.minecraft.world.damagesource.DamageTypes.FELL_OUT_OF_WORLD) || source.`is`(net.minecraft.world.damagesource.DamageTypes.GENERIC_KILL)) return true
        entity.clearFire()
        return false
    }

    /**
     * May [entity] join [level]? Residents saved with the world come back with a plain tethering: they're dropped and
     * the sanctuary respawns them. Also keeps wild Pokémon out of the sanctuaries.
     */
    /** Is the column at [p] in a valley being built again (cleared, or not yet built back)? */
    private fun rebuilding(level: ServerLevel, p: net.minecraft.core.BlockPos): Boolean {
        val s = Sanctuaries.at(level, p) ?: return false
        val idx = com.rickygamer28.sanctuary.world.ColumnOrder.indexOf(p.x - s.center.x, p.z - s.center.z)
        if (idx < 0 || idx >= com.rickygamer28.sanctuary.world.ColumnOrder.countWithin(s.size.radius + Sanctuaries.RIM)) return false
        return s.wipe.get(idx) || !s.dressed.get(idx)
    }

    fun allowJoin(entity: Entity, level: Level): Boolean {
        if (level !is ServerLevel) return true
        // an event's flying rock or panel of light saved with its chunk (the server stopped during it): not brought back
        if (entity.tags.contains(com.rickygamer28.sanctuary.life.Spectacles.TAG) && !com.rickygamer28.sanctuary.life.Spectacles.isOurs(entity.uuid)) return false
        if (entity !is PokemonEntity) {
            // a block's drop where the valley is being built again (a door, reeds, a torch knocked loose as the old
            // land is cleared): not left lying about (what players throw, or anything where it's finished, stays)
            if (entity is net.minecraft.world.entity.item.ItemEntity && SanctuaryDimension.isSanctuary(level) && entity.owner == null && rebuilding(level, entity.blockPosition())) return false
            if (!isOutsideTrainer(entity) || !SanctuaryDimension.isSanctuary(level)) return true
            // a trainer the sanctuary invited to visit the town comes in
            if (com.rickygamer28.sanctuary.compat.TrainerVisits.placing) return true
            // a visiting trainer loaded again (its chunk was unloaded): still visiting, unless the visit is over (the
            // server stopped during it, say: nothing would send it home)
            if (entity.tags.contains(com.rickygamer28.sanctuary.compat.TrainerVisits.TAG)) {
                if (com.rickygamer28.sanctuary.compat.TrainerVisits.rejoin(entity)) return true
                com.rickygamer28.sanctuary.compat.TrainerVisits.turnedAway(entity)
                return false
            }
            if (!SanctuaryConfig.blockTrainerSpawns.get()) return true
            com.rickygamer28.sanctuary.compat.TrainerVisits.turnedAway(entity)
            return false
        }
        // a visitor saved with its chunk (from before this was handled): the sanctuary brings its visitors out itself
        if (entity.tags.contains(com.rickygamer28.sanctuary.life.Visitors.TAG) && !com.rickygamer28.sanctuary.life.Visitors.spawning) return false
        val tethering = entity.tethering
        if (tethering == null) {
            return !(SanctuaryDimension.isSanctuary(level) && SanctuaryConfig.blockWildSpawns.get() &&
                runCatching { entity.pokemon.isWild() && !entity.isBattleClone() && !entity.tags.contains(com.rickygamer28.sanctuary.life.Visitors.TAG) }.getOrDefault(false))
        }
        if (tethering is SanctuaryTethering) return true
        // outside the sanctuaries, tethered Pokémon belong to pastures (Cobblemon's or other mods'): never touched
        if (!SanctuaryDimension.isSanctuary(level)) return true
        // in a sanctuary nobody can build a pasture: a plain tethering here is a resident saved with the world
        if (entity.pokemon.tetheringId == tethering.tetheringId) entity.pokemon.tetheringId = null
        return false
    }

    /** Mods whose NPC trainers wander in on their own (their entities are kept out when the setting is on). */
    private val TRAINER_MODS = setOf("rctmod")

    private fun isOutsideTrainer(entity: Entity): Boolean {
        val id = net.minecraft.core.registries.BuiltInRegistries.ENTITY_TYPE.getKey(entity.type)
        return id.namespace in TRAINER_MODS
    }

    /** A player breaking a block: crystal nodes are mined, the valley is kept, and Cores have their own rules. False stops it. */
    fun allowBreak(level: Level, player: Player, pos: BlockPos, state: BlockState): Boolean {
        if (com.rickygamer28.sanctuary.life.Activities.onBreak(level, player, pos)) return false
        if (level is ServerLevel && player is net.minecraft.server.level.ServerPlayer && SanctuaryDimension.isSanctuary(level) &&
            com.rickygamer28.sanctuary.life.Spectacles.onBreak(level, player, pos)) return false
        val ok = NoBuilding.allowBreak(level, player, pos, state) && coreBreak(level, player, pos, state)
        if (!ok) NoBuilding.resync(level, player, pos)
        return ok
    }

    /** The return Core in a sanctuary's hub can't be broken; portal Cores only by their owner. */
    private fun coreBreak(lvl: Level, player: Player, pos: BlockPos, state: BlockState): Boolean {
        val level = lvl as? ServerLevel ?: return true
        if (!state.`is`(ModContent.SANCTUARY_CORE.get())) return true
        if (SanctuaryDimension.isSanctuary(level)) {
            if (SanctuaryData.get(level.server).at(pos) != null && !player.isCreative) {
                (player as? ServerPlayer)?.let { com.rickygamer28.sanctuary.ui.say(it, "This Core leads back home and can't be broken.", net.minecraft.ChatFormatting.RED) }
                return false
            }
            return true
        }
        val s = SanctuaryData.get(level.server).atPortal(level.dimension().location().toString(), pos) ?: return true
        if (player.uuid != s.owner && !player.hasPermissions(2)) {
            (player as? ServerPlayer)?.let { com.rickygamer28.sanctuary.ui.say(it, "Only ${s.ownerName} can remove this Core.", net.minecraft.ChatFormatting.RED) }
            return false
        }
        return true
    }

    fun fished(player: Player, hook: Entity) = com.rickygamer28.sanctuary.life.Activities.onFished(player, hook)

    /** When part of a valley that was skipped (unloaded) loads, the builder comes back to it soon. */
    fun chunkLoaded(lvl: Level, chunk: ChunkPos) {
        val level = lvl as? ServerLevel ?: return
        if (!SanctuaryDimension.isSanctuary(level)) return
        val pos = chunk.getMiddleBlockPosition(SanctuaryDimension.GROUND_Y)
        level.server.execute {
            val s = SanctuaryData.get(level.server).near(pos, Sanctuaries.RIM + 16) ?: return@execute
            com.rickygamer28.sanctuary.world.SanctuaryGenerator.nudge(s, level.gameTime)
        }
    }
}
