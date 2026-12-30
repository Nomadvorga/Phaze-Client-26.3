package vorga.phazeclient.mixins;

import net.minecraft.client.KeyboardHandler;
import net.minecraft.client.input.KeyEvent;
import vorga.phazeclient.api.system.logging.FullLogRuntime;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import vorga.phazeclient.api.system.logging.FullLog;

@Mixin(KeyboardHandler.class)
public abstract class FullLoggingInputMixin {
    @Inject(method = "keyPress", at = @At("HEAD"), require = 1)
    private void phaze$fullLogGameplayKey(long window, int action, KeyEvent event, CallbackInfo ci) {
        if (FullLog.isEnabled() && phaze$isGameplayInput(window)) {
            FullLog.event("GAMEPLAY_KEY", "action=" + action);
        }
    }
    @org.spongepowered.asm.mixin.Unique
    private static boolean phaze$isGameplayInput(long window) {
        var client = net.minecraft.client.Minecraft.getInstance();
        return client != null && window == client.getWindow().handle()
                && client.player != null && client.gui.screen() == null;
    }
}
