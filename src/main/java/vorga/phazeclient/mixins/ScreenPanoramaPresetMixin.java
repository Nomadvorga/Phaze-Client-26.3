package vorga.phazeclient.mixins;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.Screen;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import vorga.phazeclient.api.system.gfx.PhazeGraphics;
import vorga.phazeclient.implement.menu.MainMenuScreen;
import vorga.phazeclient.implement.menu.MenuUiSettings;

@Mixin(Screen.class)
public abstract class ScreenPanoramaPresetMixin {
    @Shadow protected int width;
    @Shadow protected int height;

    @Inject(method = "extractPanorama", at = @At("HEAD"), cancellable = true)
    private void phaze$renderCustomPanorama(GuiGraphicsExtractor graphics, float delta, CallbackInfo ci) {
        Minecraft client = Minecraft.getInstance();
        if (client == null || !MainMenuScreen.isCustomMainMenuEnabled()) {
            return;
        }
        MenuUiSettings.getInstance().getSelectedPanoramaPreset().getRenderer().render(PhazeGraphics.of(graphics), this.width, this.height, 1.0F);
        ci.cancel();
    }
}
