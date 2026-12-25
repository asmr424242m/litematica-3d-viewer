package com.litematica3d.render;

import com.litematica3d.model.SchematicModelCache.CachedSchematic;
import com.litematica3d.model.SchematicModelCache.RenderedBlock;
import com.mojang.blaze3d.platform.Lighting;
import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.render.pip.PictureInPictureRenderer;
import net.minecraft.client.renderer.Sheets;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.rendertype.RenderType;
import net.minecraft.client.renderer.texture.OverlayTexture;
import org.joml.Quaternionf;

import java.util.List;

/**
 * Picture-in-picture renderer that draws a 3D schematic inside any Minecraft GUI screen.
 */
public class SchematicPreviewRenderer extends PictureInPictureRenderer<SchematicPreviewRenderState> {
    private static final int FULL_BRIGHT = 0x00F000F0;

    @Override
    public Class<SchematicPreviewRenderState> getRenderStateClass() {
        return SchematicPreviewRenderState.class;
    }

    @Override
    protected float getTranslateY(int height, int guiScale) {
        return height / 2.0f;
    }

    @Override
    protected String getTextureLabel() {
        return "litematica3d_schematic_preview";
    }

    @Override
    protected void renderToTexture(
            SchematicPreviewRenderState state,
            PoseStack poseStack,
            SubmitNodeCollector collector
    ) {
        CachedSchematic schematic = state.schematic();
        if (schematic == null) {
            return;
        }

        Minecraft.getInstance().gameRenderer.lighting().setupFor(Lighting.Entry.ENTITY_IN_UI);

        poseStack.pushPose();
        // Pan in scaled model-space units
        poseStack.translate(state.panX(), state.panY(), 0.0f);

        // Flip Y-axis via 180-deg X rotation (preserves determinant +1 so face culling stays valid)
        poseStack.rotate(new Quaternionf().rotateX((float) Math.PI));

        // Apply interactive camera pitch and yaw
        poseStack.rotate(new Quaternionf()
                .rotateX((float) Math.toRadians(state.pitch()))
                .rotateY((float) Math.toRadians(state.yaw())));

        // Center schematic around origin
        poseStack.translate(-schematic.centerX(), -schematic.centerY(), -schematic.centerZ());

        int minY = state.minY();
        int maxY = state.maxY();

        renderBlockList(schematic.opaqueBlocks(), Sheets.cutoutBlockItemSheet(), poseStack, collector, minY, maxY);
        renderBlockList(schematic.translucentBlocks(), Sheets.translucentBlockItemSheet(), poseStack, collector, minY, maxY);

        poseStack.popPose();
    }

    private static void renderBlockList(
            List<RenderedBlock> blocks,
            RenderType renderType,
            PoseStack poseStack,
            SubmitNodeCollector collector,
            int minY,
            int maxY
    ) {
        for (int i = 0; i < blocks.size(); i++) {
            RenderedBlock block = blocks.get(i);
            int ry = block.relativeY();
            if (ry < minY || ry > maxY) {
                continue;
            }
            poseStack.pushPose();
            poseStack.translate(block.x(), block.y(), block.z());
            collector.submitBlockModel(
                    poseStack,
                    renderType,
                    block.parts(),
                    block.tints(),
                    FULL_BRIGHT,
                    OverlayTexture.NO_OVERLAY,
                    0
            );
            poseStack.popPose();
        }
    }
}
