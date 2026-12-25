package com.litematica3d.render;

import com.litematica3d.model.SchematicModelCache.CachedSchematic;
import net.minecraft.client.gui.navigation.ScreenRectangle;
import net.minecraft.client.renderer.state.gui.pip.PictureInPictureRenderState;

/**
 * Render state submitted to {@link net.minecraft.client.renderer.state.gui.GuiRenderState}
 * to draw a 3D schematic preview inside a GUI viewport.
 */
public record SchematicPreviewRenderState(
        CachedSchematic schematic,
        float yaw,
        float pitch,
        float panX,
        float panY,
        int minY,
        int maxY,
        int x0,
        int y0,
        int x1,
        int y1,
        float scale,
        ScreenRectangle scissorArea,
        ScreenRectangle bounds
) implements PictureInPictureRenderState {

    public static SchematicPreviewRenderState create(
            CachedSchematic schematic,
            float yaw,
            float pitch,
            float panX,
            float panY,
            int minY,
            int maxY,
            int x0,
            int y0,
            int x1,
            int y1,
            float scale
    ) {
        ScreenRectangle scissor = new ScreenRectangle(x0, y0, x1 - x0, y1 - y0);
        ScreenRectangle bounds = PictureInPictureRenderState.getBounds(x0, y0, x1, y1, scissor);
        return new SchematicPreviewRenderState(
                schematic, yaw, pitch, panX, panY, minY, maxY,
                x0, y0, x1, y1, scale, scissor, bounds
        );
    }
}
