package vorga.phazeclient.fps.mixin;

import net.minecraft.client.Minecraft;
import net.minecraft.client.MouseHandler;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import vorga.phazeclient.fps.FpsTestClient;

@Mixin(MouseHandler.class)
abstract class CameraMixin {
    // MouseHandler.handleAccumulatedMovement still clears the deltas, updates the pointer and dispatches screen input.
    @Inject(method = "turnPlayer(D)V", at = @At("HEAD"), cancellable = true)
    private void phazeFps$fixedView(double delta, CallbackInfo ci) {
        if (FpsTestClient.fixedView(Minecraft.getInstance())) ci.cancel();
    }
}
