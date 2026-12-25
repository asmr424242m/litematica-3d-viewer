package com.litematica3d;

import com.litematica3d.gui.Schematic3DViewerScreen;
import com.litematica3d.render.SchematicPreviewRenderer;
import com.mojang.blaze3d.platform.InputConstants;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.keymapping.v1.KeyMappingHelper;
import net.fabricmc.fabric.api.client.rendering.v1.PictureInPictureRendererRegistry;
import net.minecraft.client.KeyMapping;
import net.minecraft.resources.Identifier;

public class Litematica3DClient implements ClientModInitializer {
    public static final String MOD_ID = "litematica3d";
    private static KeyMapping openViewerKey;

    @Override
    public void onInitializeClient() {
        PictureInPictureRendererRegistry.register(ctx -> new SchematicPreviewRenderer());

        KeyMapping.Category category = KeyMapping.Category.register(
                Identifier.fromNamespaceAndPath(MOD_ID, "general")
        );

        openViewerKey = KeyMappingHelper.registerKeyMapping(new KeyMapping(
                "key.litematica3d.open_viewer",
                InputConstants.Type.KEYBOARD,
                InputConstants.KEY_V,
                category
        ));

        ClientTickEvents.END_CLIENT_TICK.register(client -> {
            while (openViewerKey.consumeClick()) {
                if (client.gui.screen() == null) {
                    client.gui.setScreen(new Schematic3DViewerScreen(null));
                }
            }
        });
    }
}
