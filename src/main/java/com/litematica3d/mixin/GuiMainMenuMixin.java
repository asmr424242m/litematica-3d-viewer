package com.litematica3d.mixin;

import com.litematica3d.gui.Schematic3DViewerScreen;
import fi.dy.masa.litematica.gui.GuiMainMenu;
import fi.dy.masa.malilib.gui.GuiBase;
import fi.dy.masa.malilib.gui.button.ButtonGeneric;
import net.minecraft.client.Minecraft;
import net.minecraft.client.resources.language.I18n;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(value = GuiMainMenu.class, remap = false)
public abstract class GuiMainMenuMixin extends GuiBase {
    @Shadow
    protected abstract int getButtonWidth();

    @Inject(method = "initGui", at = @At("TAIL"))
    private void litematica3d$addViewerButton(CallbackInfo ci) {
        int x = 12;
        int y = 96;
        int width = this.getButtonWidth();
        ButtonGeneric button = new ButtonGeneric(x, y, width, 20, I18n.get("litematica3d.button.open_viewer"));
        this.addButton(button, (btn, mouseButton) -> {
            Minecraft.getInstance().gui.setScreen(new Schematic3DViewerScreen(this));
        });
    }
}
