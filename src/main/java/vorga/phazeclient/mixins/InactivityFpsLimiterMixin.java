package vorga.phazeclient.mixins;

import com.mojang.blaze3d.platform.FramerateLimitTracker;
import net.minecraft.client.Minecraft;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;
import vorga.phazeclient.implement.menu.MenuUiSettings;

@Mixin(FramerateLimitTracker.class)
public class InactivityFpsLimiterMixin {
    @Shadow @Final private Minecraft minecraft;

    @Inject(method = "getFramerateLimit", at = @At("RETURN"), cancellable = true)
    private void phaze$applyCustomGuiFpsLimit(CallbackInfoReturnable<Integer> cir) {
        if (this.minecraft == null || this.minecraft.getWindow() == null || this.minecraft.getWindow().isIconified()) {
            return;
        }

        // Apply the menu FPS cap to every out-of-world GUI (main menu,
        // singleplayer, multiplayer, mod menu, etc.) but never while a
        // world is loaded, even if the player opens pause / inventory.
        if (this.minecraft.level != null || this.minecraft.gui.screen() == null) {
            return;
        }

        cir.setReturnValue(MenuUiSettings.getInstance().getGuiFpsLimit());
    }
}
