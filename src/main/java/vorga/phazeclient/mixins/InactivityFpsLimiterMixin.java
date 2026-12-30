package vorga.phazeclient.mixins;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.mojang.blaze3d.platform.FramerateLimitTracker;
import net.minecraft.client.Minecraft;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import vorga.phazeclient.implement.menu.MenuUiSettings;

@Mixin(FramerateLimitTracker.class)
public class InactivityFpsLimiterMixin {
    @Shadow @Final private Minecraft minecraft;

    @WrapMethod(method = "getFramerateLimit")
    private int phaze$applyCustomGuiFpsLimit(Operation<Integer> original) {
        if (minecraft != null && MenuUiSettings.limitsMenuFps(minecraft)) {
            var window = minecraft.getWindow();
            if (window != null && !window.isIconified() && (window.isFocused() || !window.isExclusiveFullscreen())) {
                return MenuUiSettings.getInstance().getGuiFpsLimit();
            }
        }
        return original.call();
    }
}
