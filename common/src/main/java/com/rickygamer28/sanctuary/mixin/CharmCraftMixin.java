package com.rickygamer28.sanctuary.mixin;

import com.rickygamer28.sanctuary.compat.Charm;
import net.minecraft.network.protocol.game.ClientboundContainerSetSlotPacket;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.CraftingContainer;
import net.minecraft.world.inventory.CraftingMenu;
import net.minecraft.world.inventory.ResultContainer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.CraftingRecipe;
import net.minecraft.world.item.crafting.RecipeHolder;
import net.minecraft.world.level.Level;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** The Sanctuary Charm can only be crafted once one of your sanctuaries reaches its Valley Heart level. */
@Mixin(CraftingMenu.class)
public abstract class CharmCraftMixin {
    @Inject(method = "slotChangedCraftingGrid", at = @At("TAIL"))
    private static void sanctuary$lockCharm(AbstractContainerMenu menu, Level level, Player player, CraftingContainer craftSlots,
                                            ResultContainer resultSlots, RecipeHolder<CraftingRecipe> recipe, CallbackInfo ci) {
        if (level.isClientSide || !(player instanceof ServerPlayer sp)) return;
        if (!Charm.lockedFor(sp, resultSlots.getItem(0))) return;
        resultSlots.setItem(0, ItemStack.EMPTY);
        menu.setRemoteSlot(0, ItemStack.EMPTY);
        sp.connection.send(new ClientboundContainerSetSlotPacket(menu.containerId, menu.incrementStateId(), 0, ItemStack.EMPTY));
    }
}
