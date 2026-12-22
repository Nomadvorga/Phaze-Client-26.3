package vorga.phazeclient.mixins;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import vorga.phazeclient.api.system.gfx.PhazeGraphics;
import net.minecraft.client.gui.screens.TitleScreen;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import vorga.phazeclient.base.util.RemoteRulesService;
import vorga.phazeclient.implement.menu.MainMenuScreen;

@Mixin(TitleScreen.class)
public abstract class TitleScreenOnlineCounterMixin {

    private static final int PADDING = 4;

    private static final int TEXT_COLOR = 0xFFFFFFFF;

    @Inject(method = "extractRenderState", at = @At("TAIL"))
    private void phaze$drawOnlineCounter(
            GuiGraphicsExtractor context, int mouseX, int mouseY, float delta, CallbackInfo ci) {
        Minecraft client = Minecraft.getInstance();
        if (client == null || client.font == null) {
            return;
        }

        vorga.phazeclient.implement.menu.AnnouncementOverlay.render(PhazeGraphics.of(context));
        if (client.gui.screen() instanceof MainMenuScreen) {
            return;
        }

        int count = RemoteRulesService.getInstance().getOnlineCount();
        String text = count < 0
                ? "Phaze: connecting\u2026"
                : "Phaze: " + count + " online";
        PhazeGraphics.of(context).drawString(client.font, text, PADDING, PADDING, TEXT_COLOR);
    }
}
