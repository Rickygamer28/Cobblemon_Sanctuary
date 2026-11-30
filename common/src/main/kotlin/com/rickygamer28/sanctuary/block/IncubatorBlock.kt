package com.rickygamer28.sanctuary.block

import com.rickygamer28.sanctuary.SanctuaryConfig
import com.rickygamer28.sanctuary.compat.CobbreedingBridge
import com.rickygamer28.sanctuary.life.Families
import com.rickygamer28.sanctuary.registry.ModContent
import com.rickygamer28.sanctuary.ui.say
import net.minecraft.ChatFormatting
import net.minecraft.core.BlockPos
import net.minecraft.core.HolderLookup
import net.minecraft.core.particles.ParticleTypes
import net.minecraft.nbt.CompoundTag
import net.minecraft.server.level.ServerLevel
import net.minecraft.server.level.ServerPlayer
import net.minecraft.sounds.SoundEvents
import net.minecraft.sounds.SoundSource
import net.minecraft.world.Containers
import net.minecraft.world.InteractionHand
import net.minecraft.world.InteractionResult
import net.minecraft.world.ItemInteractionResult
import net.minecraft.world.entity.player.Player
import net.minecraft.world.item.ItemStack
import net.minecraft.world.level.Level
import net.minecraft.world.level.block.Block
import net.minecraft.world.level.block.EntityBlock
import net.minecraft.world.level.block.entity.BlockEntity
import net.minecraft.world.level.block.entity.BlockEntityTicker
import net.minecraft.world.level.block.entity.BlockEntityType
import net.minecraft.world.level.block.state.BlockState
import net.minecraft.world.level.block.state.StateDefinition
import net.minecraft.world.level.block.state.properties.BooleanProperty
import net.minecraft.world.phys.BlockHitResult
import net.minecraft.world.phys.Vec3
import java.util.UUID

/**
 * Keeps a Pokémon Egg warm until it hatches. Right-click with an egg to put it in, sneak + right-click to take it out.
 * Cobbreeding's eggs go in too: they warm twice as fast as when you carry them, then wait until you take them out.
 */
class IncubatorBlock(properties: Properties) : Block(properties), EntityBlock {
    companion object {
        val HAS_EGG: BooleanProperty = BooleanProperty.create("has_egg")
    }

    init { registerDefaultState(stateDefinition.any().setValue(HAS_EGG, false)) }

    override fun createBlockStateDefinition(builder: StateDefinition.Builder<Block, BlockState>) { builder.add(HAS_EGG) }

    override fun newBlockEntity(pos: BlockPos, state: BlockState): BlockEntity = IncubatorBlockEntity(pos, state)

    override fun <T : BlockEntity> getTicker(level: Level, state: BlockState, type: BlockEntityType<T>): BlockEntityTicker<T>? {
        if (level.isClientSide || type != ModContent.INCUBATOR_ENTITY.get()) return null
        return BlockEntityTicker { l, _, _, be -> (be as? IncubatorBlockEntity)?.serverTick(l as ServerLevel) }
    }

    override fun useItemOn(stack: ItemStack, state: BlockState, level: Level, pos: BlockPos, player: Player, hand: InteractionHand, hitResult: BlockHitResult): ItemInteractionResult {
        if (!stack.`is`(ModContent.POKEMON_EGG.get()) && !CobbreedingBridge.isEgg(stack)) return ItemInteractionResult.PASS_TO_DEFAULT_BLOCK_INTERACTION
        val be = level.getBlockEntity(pos) as? IncubatorBlockEntity ?: return ItemInteractionResult.PASS_TO_DEFAULT_BLOCK_INTERACTION
        if (!be.egg.isEmpty) return ItemInteractionResult.PASS_TO_DEFAULT_BLOCK_INTERACTION
        if (level is ServerLevel && player is ServerPlayer) {
            be.insert(stack.split(1), player.uuid)
            level.playSound(null, pos, SoundEvents.ITEM_FRAME_ADD_ITEM, SoundSource.BLOCKS, 1f, 1f)
            say(player, if (be.isCobbreeding()) "The egg is warm and cosy. It will be ready in about ${be.minutesLeft()} min." else "The egg is warm and cosy. It will hatch in about ${be.minutesLeft()} min.", ChatFormatting.GREEN)
        }
        return ItemInteractionResult.sidedSuccess(level.isClientSide)
    }

    override fun useWithoutItem(state: BlockState, level: Level, pos: BlockPos, player: Player, hitResult: BlockHitResult): InteractionResult {
        val be = level.getBlockEntity(pos) as? IncubatorBlockEntity ?: return InteractionResult.PASS
        if (level is ServerLevel && player is ServerPlayer) {
            when {
                be.egg.isEmpty -> say(player, "Put a Pokémon Egg in to keep it warm.", ChatFormatting.GRAY)
                player.isShiftKeyDown -> {
                    // (asked before it comes out: afterwards the Incubator is empty)
                    val ready = be.isCobbreeding() && be.minutesLeft() == 0
                    val egg = be.takeOut()
                    if (!player.inventory.add(egg)) player.drop(egg, false)
                    say(player, if (ready) "You took the egg out. It's about to hatch!" else "You took the egg out. Its progress is kept.", ChatFormatting.GRAY)
                }
                be.isCobbreeding() && be.minutesLeft() == 0 -> say(player, "This egg is ready! Sneak + right-click to take it out and it hatches in your arms.", ChatFormatting.GOLD)
                be.isCobbreeding() -> say(player, "Warming: about ${be.minutesLeft()} min until it's ready. Sneak + right-click to take it out.", ChatFormatting.GOLD)
                else -> say(player, "Hatching: ${(Families.progress(be.egg) * 100).toInt()}% (about ${be.minutesLeft()} min left). Sneak + right-click to take it out.", ChatFormatting.GOLD)
            }
        }
        return InteractionResult.sidedSuccess(level.isClientSide)
    }

    @Suppress("OVERRIDE_DEPRECATION")
    override fun onRemove(state: BlockState, level: Level, pos: BlockPos, newState: BlockState, movedByPiston: Boolean) {
        if (!state.`is`(newState.block)) {
            (level.getBlockEntity(pos) as? IncubatorBlockEntity)?.let { if (!it.egg.isEmpty) Containers.dropItemStack(level, pos.x + 0.5, pos.y + 0.5, pos.z + 0.5, it.egg) }
        }
        super.onRemove(state, level, pos, newState, movedByPiston)
    }
}

class IncubatorBlockEntity(pos: BlockPos, state: BlockState) : BlockEntity(ModContent.INCUBATOR_ENTITY.get(), pos, state) {
    var egg: ItemStack = ItemStack.EMPTY
        private set
    private var placer: UUID? = null

    /** Egg steps per second in the Incubator. */
    private fun stepsPerSecond() = SanctuaryConfig.eggStepsPerCycle.get().toDouble() / SanctuaryConfig.incubatorSecondsPerCycle.get()

    /** One of Cobbreeding's eggs (it counts down its own timer; this just makes it go faster). */
    fun isCobbreeding(): Boolean = CobbreedingBridge.isEgg(egg)

    /** Ticks of Cobbreeding's timer the Incubator takes off each second (carrying it takes off 20). */
    private val cobbreedingWarmth = 40

    /** Whether the placer was told their Cobbreeding egg is ready. */
    private var toldReady = false

    fun minutesLeft(): Int {
        if (isCobbreeding()) {
            val ticks = CobbreedingBridge.ticksLeft(egg)
            return if (ticks <= 0) 0 else (ticks / cobbreedingWarmth) / 60 + 1
        }
        val left = (1 - Families.progress(egg)) * (Families.eggTag(egg)?.let { Families.stepsNeeded(it) } ?: 0)
        return ((left / stepsPerSecond()) / 60).toInt() + 1
    }

    fun insert(stack: ItemStack, who: UUID) {
        egg = stack
        placer = who
        toldReady = false
        updateState()
    }

    fun takeOut(): ItemStack {
        val out = egg
        egg = ItemStack.EMPTY
        updateState()
        return out
    }

    private fun updateState() {
        setChanged()
        val lvl = level ?: return
        val st = lvl.getBlockState(worldPosition)
        if (st.hasProperty(IncubatorBlock.HAS_EGG) && st.getValue(IncubatorBlock.HAS_EGG) == egg.isEmpty) {
            lvl.setBlock(worldPosition, st.setValue(IncubatorBlock.HAS_EGG, !egg.isEmpty), 3)
        }
    }

    fun serverTick(level: ServerLevel) {
        if (egg.isEmpty || level.gameTime % 20L != 0L) return
        if (level.random.nextInt(6) == 0) level.sendParticles(ParticleTypes.SMALL_FLAME, worldPosition.x + 0.5, worldPosition.y + 0.9, worldPosition.z + 0.5, 1, 0.15, 0.05, 0.15, 0.0)
        if (isCobbreeding()) {
            // Cobbreeding hatches its eggs in your inventory: once it's ready it waits here for you
            if (CobbreedingBridge.warm(egg, cobbreedingWarmth) && !toldReady) {
                toldReady = true
                level.sendParticles(ParticleTypes.HAPPY_VILLAGER, worldPosition.x + 0.5, worldPosition.y + 1.0, worldPosition.z + 0.5, 8, 0.3, 0.2, 0.3, 0.0)
                placer?.let { level.server.playerList.getPlayer(it) }?.sendSystemMessage(net.minecraft.network.chat.Component.literal("🥚 Your egg in the Incubator is ready to hatch! Take it out and it hatches in your arms.").withStyle(ChatFormatting.LIGHT_PURPLE))
            }
            setChanged()
            return
        }
        if (Families.addSteps(egg, stepsPerSecond())) {
            val receiver = placer?.let { level.server.playerList.getPlayer(it) }
            if (Families.hatchItem(level.server, egg, receiver, level, Vec3.atCenterOf(worldPosition).add(0.0, 0.5, 0.0)) != null) {
                egg = ItemStack.EMPTY
                updateState()
            }
        }
        setChanged()
    }

    override fun saveAdditional(tag: CompoundTag, registries: HolderLookup.Provider) {
        super.saveAdditional(tag, registries)
        if (!egg.isEmpty) tag.put("Egg", egg.save(registries))
        placer?.let { tag.putUUID("Placer", it) }
        if (toldReady) tag.putBoolean("ToldReady", true)
    }

    override fun loadAdditional(tag: CompoundTag, registries: HolderLookup.Provider) {
        super.loadAdditional(tag, registries)
        egg = if (tag.contains("Egg")) ItemStack.parse(registries, tag.getCompound("Egg")).orElse(ItemStack.EMPTY) else ItemStack.EMPTY
        placer = if (tag.hasUUID("Placer")) tag.getUUID("Placer") else null
        toldReady = tag.getBoolean("ToldReady")
    }
}
