package com.rickygamer28.sanctuary.client

import com.mojang.blaze3d.vertex.PoseStack
import com.mojang.math.Axis
import com.rickygamer28.sanctuary.block.TextDecorBlock
import com.rickygamer28.sanctuary.block.TextStyle
import com.rickygamer28.sanctuary.block.ValleyTextBlockEntity
import net.minecraft.client.gui.Font
import net.minecraft.client.renderer.MultiBufferSource
import net.minecraft.client.renderer.blockentity.BlockEntityRenderer
import net.minecraft.client.renderer.blockentity.BlockEntityRendererProvider
import net.minecraft.world.level.block.HorizontalDirectionalBlock

/**
 * Draws the writing on the valley's own signs, on the front of each as its model has it: a route sign's four lines,
 * a signpost arm's two, a route stone's "ROUTE", its number (big) and its habitat.
 */
class ValleyTextRenderer(ctx: BlockEntityRendererProvider.Context) : BlockEntityRenderer<ValleyTextBlockEntity> {
    private val font: Font = ctx.font

    /** Where the writing goes, in pixels of the model facing north: its middle (x, y), the front it's on (z), its width. */
    private class Layout(val x: Double, val y: Double, val z: Double, val width: Double, val lineGap: Double, val scale: Float, val colour: Int)
    private val layouts = mapOf(
        TextStyle.SIGN to Layout(8.0, 8.35, 6.6, 14.0, 10.0, 1f / 96f, 0x2B1A0C),
        TextStyle.BOARD to Layout(9.2, 8.0, 14.4, 11.0, 10.0, 1f / 112f, 0x2B1A0C),
        TextStyle.STONE to Layout(8.0, 7.6, 5.0, 9.0, 11.0, 1f / 120f, 0x35322E),
    )

    override fun render(be: ValleyTextBlockEntity, partialTick: Float, pose: PoseStack, buffers: MultiBufferSource, light: Int, overlay: Int) {
        val lines = be.lines
        if (lines.all { it.isBlank() }) return
        val state = be.blockState
        val block = state.block as? TextDecorBlock ?: return
        val facing = state.getValue(HorizontalDirectionalBlock.FACING)
        val l = layouts[block.style] ?: return
        pose.pushPose()
        // to the block's middle, turned so its front (north in the model) faces the way the block does
        pose.translate(0.5, 0.0, 0.5)
        pose.mulPose(Axis.YP.rotationDegrees(-facing.toYRot()))
        // (the model's north is this frame's +z: a point x across is (8 - x) along this frame's x, the front 8 - z out)
        pose.translate((8.0 - l.x) / 16.0, l.y / 16.0, (8.0 - l.z) / 16.0 + 0.006)
        val rows = if (block.style == TextStyle.STONE) stoneRows(lines) else lines.map { it to 1f }
        val total = rows.sumOf { (_, k) -> l.lineGap * k }
        var top = -total / 2.0
        for ((text, k) in rows) {
            val h = l.lineGap * k
            if (text.isNotBlank()) {
                pose.pushPose()
                val w = font.width(text)
                // (shrunk to fit its width, if it's a long name)
                val fit = minOf(1.0, l.width / 16.0 / (w * l.scale * k)).toFloat()
                val s = l.scale * k * fit
                pose.translate(0.0, -(top + h / 2.0) * l.scale, 0.0)
                pose.scale(s, -s, s)
                font.drawInBatch(text, -w / 2f, -4f, l.colour, false, pose.last().pose(), buffers, Font.DisplayMode.POLYGON_OFFSET, 0, light)
                pose.popPose()
            }
            top += h
        }
        pose.popPose()
    }

    /** A route stone's lines: "ROUTE" over its number, twice as big, over the habitat's name. */
    private fun stoneRows(lines: List<String>): List<Pair<String, Float>> =
        lines.take(3).mapIndexed { i, t -> t to if (i == 1) 2.1f else 0.9f }

    override fun shouldRenderOffScreen(be: ValleyTextBlockEntity): Boolean = false
    override fun getViewDistance(): Int = 48
}
