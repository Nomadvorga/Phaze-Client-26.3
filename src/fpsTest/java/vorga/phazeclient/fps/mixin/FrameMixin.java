package vorga.phazeclient.fps.mixin;

import net.minecraft.client.Minecraft;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyArg;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import vorga.phazeclient.fps.FpsTestClient;

@Mixin(Minecraft.class)
abstract class FrameMixin {
    @Inject(method = "renderFrame(Z)V", at = @At(value = "INVOKE",
            target = "Lcom/mojang/renderpearl/api/device/GpuSurface;present()V", shift = At.Shift.AFTER), require = 1)
    private void phazeFps$presented(boolean tick, CallbackInfo ci) {
        if (tick) FpsTestClient.frame();
    }

    // SDL fullscreen events normally save options.txt. Tester display changes are temporary.
    @Inject(method = "fullscreenStateChanged(Z)V", at = @At("HEAD"), cancellable = true, require = 1)
    private void phazeFps$temporaryFullscreen(boolean fullscreen, CallbackInfo ci) {
        if (FpsTestClient.runtimeFullscreen()) ci.cancel();
    }

    // Runtime surface override: leave the persisted options untouched.
    @ModifyArg(method = "renderFrame(Z)V", at = @At(value = "INVOKE",
            target = "Lcom/mojang/renderpearl/api/device/GpuSurface$PresentMode;getSupportedVsyncMode(Ljava/util/Collection;Z)Lcom/mojang/renderpearl/api/device/GpuSurface$PresentMode;"),
            index = 1, require = 1)
    private boolean phazeFps$runtimeVsync(boolean enabled) {
        return FpsTestClient.runtimeOverrides() ? false : enabled;
    }
}
