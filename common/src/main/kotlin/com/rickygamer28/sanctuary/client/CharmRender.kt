package com.rickygamer28.sanctuary.client

import com.mojang.blaze3d.vertex.PoseStack
import com.mojang.math.Axis
import com.rickygamer28.sanctuary.CobblemonSanctuary
import com.rickygamer28.sanctuary.Platform
import com.rickygamer28.sanctuary.registry.ModContent
import io.wispforest.accessories.api.client.AccessoriesRendererRegistry
import io.wispforest.accessories.api.client.AccessoryRenderer
import io.wispforest.accessories.api.slot.SlotReference
import net.minecraft.client.Minecraft
import net.minecraft.client.model.EntityModel
import net.minecraft.client.model.HumanoidModel
import net.minecraft.client.renderer.MultiBufferSource
import net.minecraft.client.renderer.entity.RenderLayerParent
import net.minecraft.client.renderer.texture.OverlayTexture
import net.minecraft.world.entity.EquipmentSlot
import net.minecraft.world.entity.LivingEntity
import net.minecraft.world.item.ItemDisplayContext
import net.minecraft.world.item.ItemStack
import top.theillusivec4.curios.api.SlotContext
import top.theillusivec4.curios.api.client.CuriosRendererRegistry
import top.theillusivec4.curios.api.client.ICurioRenderer

/**
 * The Sanctuary Charm hangs on the player's chest when it's worn in a charm slot (Accessories or Curios), following
 * the body as it moves and crouches. Over a chestplate, it sits on the armour.
 */
object CharmRender {
    /** Called once on the client, after the items are registered. */
    fun register() {
        val p = Platform.current
        if (p.isModLoaded("accessories")) runCatching { AccessoriesCharm.register() }
            .onFailure { CobblemonSanctuary.LOGGER.warn("The Sanctuary Charm won't show with Accessories: {}", it.toString()) }
        if (p.isModLoaded("curios")) runCatching { CuriosCharm.register() }
            .onFailure { CobblemonSanctuary.LOGGER.warn("The Sanctuary Charm won't show with Curios: {}", it.toString()) }
    }

    private var checked = false

    /**
     * Called every client tick: once in a world (the game's models are loaded by then, which other mods' renderers
     * need), makes sure Accessories and Curios have the charm's renderer in their lists.
     */
    fun tick() {
        if (checked || Minecraft.getInstance().level == null) return
        checked = true
        val p = Platform.current
        if (p.isModLoaded("accessories")) runCatching { AccessoriesCharm.ensureLoaded() }
            .onFailure { CobblemonSanctuary.LOGGER.warn("Couldn't add the Sanctuary Charm to Accessories' renderers: {}", it.toString()) }
        if (p.isModLoaded("curios")) runCatching { CuriosCharm.ensureLoaded() }
            .onFailure { CobblemonSanctuary.LOGGER.warn("Couldn't add the Sanctuary Charm to Curios' renderers: {}", it.toString()) }
    }

    /** Draws [stack] on [entity]'s chest; [model] is the entity's model (the pose is the model's own space). */
    fun draw(stack: ItemStack, entity: LivingEntity, model: Any?, pose: PoseStack, buffers: MultiBufferSource, light: Int) {
        val humanoid = model as? HumanoidModel<*> ?: return
        pose.pushPose()
        // to the body: the top middle of the chest, down is +y and the front is -z
        humanoid.body.translateAndRotate(pose)
        // the chain starts at the neck and the heart hangs on the upper chest, just in front of it (or of the chestplate)
        val armour = !entity.getItemBySlot(EquipmentSlot.CHEST).isEmpty
        // (the item is drawn a block wide times the scale: at 0.3 its top row of pixels, where the chain starts, is at the neck)
        pose.translate(0.0, 0.14, if (armour) -0.205 else -0.14)
        // upright (the model's space is upside down), and small
        pose.mulPose(Axis.ZP.rotationDegrees(180f))
        pose.scale(0.3f, 0.3f, 0.3f)
        Minecraft.getInstance().itemRenderer.renderStatic(stack, ItemDisplayContext.FIXED, light, OverlayTexture.NO_OVERLAY, pose, buffers, entity.level(), 0)
        pose.popPose()
    }
}

/** Uses Accessories' own classes (only ever loaded when it's installed). */
private object AccessoriesCharm : AccessoryRenderer {
    fun register() {
        AccessoriesRendererRegistry.registerRenderer(ModContent.SANCTUARY_CHARM.get()) { this }
    }

    /** Accessories only uses the renderers it had when it last loaded its list: if the charm missed it, load it again. */
    fun ensureLoaded() {
        val id = AccessoriesRendererRegistry.getRendererId(ModContent.SANCTUARY_CHARM.get())
        if (AccessoriesRendererRegistry.getRenderer(id) == null) AccessoriesRendererRegistry.onReload()
    }

    override fun <M : LivingEntity> render(
        stack: ItemStack, reference: SlotReference, matrices: PoseStack, model: EntityModel<M>, multiBufferSource: MultiBufferSource,
        light: Int, limbSwing: Float, limbSwingAmount: Float, partialTicks: Float, ageInTicks: Float, netHeadYaw: Float, headPitch: Float,
    ) = CharmRender.draw(stack, reference.entity(), model, matrices, multiBufferSource, light)
}

/** Uses Curios' own classes (only ever loaded when it's installed). */
private object CuriosCharm : ICurioRenderer {
    fun register() {
        CuriosRendererRegistry.register(ModContent.SANCTUARY_CHARM.get()) { this }
    }

    /** Curios only uses the renderers it had when it last loaded its list: if the charm missed it, load it again. */
    fun ensureLoaded() {
        if (CuriosRendererRegistry.getRenderer(ModContent.SANCTUARY_CHARM.get()).isEmpty) CuriosRendererRegistry.load()
    }

    override fun <T : LivingEntity, M : EntityModel<T>> render(
        stack: ItemStack, slotContext: SlotContext, matrixStack: PoseStack, renderLayerParent: RenderLayerParent<T, M>, renderTypeBuffer: MultiBufferSource,
        light: Int, limbSwing: Float, limbSwingAmount: Float, partialTicks: Float, ageInTicks: Float, netHeadYaw: Float, headPitch: Float,
    ) = CharmRender.draw(stack, slotContext.entity(), renderLayerParent.model, matrixStack, renderTypeBuffer, light)
}
