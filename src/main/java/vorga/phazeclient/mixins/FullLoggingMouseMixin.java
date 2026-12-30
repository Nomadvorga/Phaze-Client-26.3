package vorga.phazeclient.mixins;

import vorga.phazeclient.api.system.logging.FullLogRuntime;
import net.minecraft.client.MouseHandler;
import net.minecraft.client.input.MouseButtonInfo;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import vorga.phazeclient.api.system.logging.FullLog;

@Mixin(MouseHandler.class)
public abstract class FullLoggingMouseMixin {
    @Inject(method = "onButton", at = @At("HEAD"), require = 1)
    private void phaze$fullLogButton(long window, MouseButtonInfo button, int action, CallbackInfo ci) {
        if (FullLog.isEnabled() && phaze$isGameplayInput(window)) {
            FullLog.event("GAMEPLAY_MOUSE", "button=" + button.button() + " action=" + action);
        }
    }

    @Inject(method = "onScroll", at = @At("HEAD"), require = 1)
    private void phaze$fullLogScroll(long window, double horizontal, double vertical, CallbackInfo ci) {
        if (FullLog.isEnabled() && phaze$isGameplayInput(window)) {
            FullLog.event("GAMEPLAY_SCROLL", "horizontal=" + horizontal + " vertical=" + vertical);
        }
    }
    @org.spongepowered.asm.mixin.Unique
    private static boolean phaze$isGameplayInput(long window) {
        var client = net.minecraft.client.Minecraft.getInstance();
        return client != null && window == client.getWindow().handle()
                && client.player != null && client.gui.screen() == null;
    }
}
