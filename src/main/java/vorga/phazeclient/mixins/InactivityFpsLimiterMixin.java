package vorga.phazeclient.mixins;

import com.mojang.blaze3d.platform.FramerateLimitTracker;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.Constant;
import org.spongepowered.asm.mixin.injection.ModifyConstant;
import vorga.phazeclient.implement.menu.MenuUiSettings;

@Mixin(FramerateLimitTracker.class)
public class InactivityFpsLimiterMixin {
    // Only OUT_OF_LEVEL_MENU uses 60. Preserve vanilla AFK and minimized limits.
    @ModifyConstant(method = "getFramerateLimit", constant = @Constant(intValue = 60), require = 1, allow = 1)
    private int phaze$applyCustomGuiFpsLimit(int vanillaMenuLimit) {
        return MenuUiSettings.getInstance().getGuiFpsLimit();
    }
}
