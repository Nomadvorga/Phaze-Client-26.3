package vorga.phazeclient.mixins;

import net.minecraft.client.input.MouseButtonInfo;
import vorga.phazeclient.base.util.input.KeyCodes;
import net.minecraft.client.Minecraft;
import net.minecraft.client.MouseHandler;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyArg;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import vorga.phazeclient.implement.features.modules.camera.FreeLook;
import vorga.phazeclient.implement.features.modules.camera.Zoom;
import vorga.phazeclient.implement.features.modules.hud.MarkersHud;
import vorga.phazeclient.implement.features.modules.hud.TotemCounterHud;

@Mixin(value = MouseHandler.class, priority = 500)
public class MouseZoomMixin {
    
    @Unique
    private static float cinematic$smoothX = 0;
    @Unique
    private static float cinematic$smoothY = 0;

    @Final
    @Shadow
    private Minecraft minecraft;

    @Shadow
    private double accumulatedDX;

    @Shadow
    private double accumulatedDY;

    @Inject(method = "onButton", at = @At("HEAD"), cancellable = true)
    private void phaze$onMouseButton(long window, MouseButtonInfo rawButtonInfo, int rawAction, CallbackInfo ci) {
        int button = KeyCodes.fromMouseButton(rawButtonInfo.button());
        int action = KeyCodes.fromAction(rawAction);
        if (window == minecraft.getWindow().handle()) {
            MarkersHud.getInstance().onInput(button, action);
            TotemCounterHud.getInstance().onInput(button, action);
            FreeLook freeLook = FreeLook.getInstance();
            if (freeLook != null && freeLook.isEnabled()) {
                freeLook.onBindStateChanged(button, action);
            }
            if (Zoom.getInstance().onInput(minecraft, window, button, action)) ci.cancel();
        }
    }

    @Inject(method = "onScroll", at = @At("HEAD"), cancellable = true)
    private void scrollZoom(long window, double horizontal, double vertical, CallbackInfo ci) {
        if (!Zoom.getInstance().isEnabled() || !Zoom.isZoomActive()) {
            return;
        }

        if (Minecraft.getInstance().gui.screen() != null) {
            return;
        }

        double currentZoom = Zoom.getInstance().getCurrentZoomLevel();
        double multiplier = Zoom.getInstance().getZoomScrollMultiplier();
        double sensitivity = Zoom.getInstance().getZoomScrollSensitivity();
        double newZoom;
        if (multiplier <= 1.0001) {
            newZoom = currentZoom + vertical * (currentZoom / 10) * sensitivity;
        } else {
            double exponent = vertical * sensitivity;
            newZoom = currentZoom * Math.pow(multiplier, exponent);
        }

        if (newZoom < 2.0f) {
            newZoom = 2.0f;
        }

        if (!Double.isFinite(newZoom)) {
            newZoom = Zoom.getInstance().getSafeMaxZoomLevel();
        }

        newZoom = Math.max(2.0f, Math.min(newZoom, Zoom.getInstance().getSafeMaxZoomLevel()));
        Zoom.getInstance().setCurrentZoomLevel((float) newZoom);
        ci.cancel();
    }

    @org.spongepowered.asm.mixin.injection.Redirect(
            method = "turnPlayer",
            at = @At(value = "INVOKE",
                    target = "Lnet/minecraft/client/player/LocalPlayer;turn(DD)V")
    )
    private void phaze$redirectChangeLookDirection(net.minecraft.client.player.LocalPlayer player,
                                                   double cursorDeltaX, double cursorDeltaY) {
        FreeLook freeLook = FreeLook.getInstance();
        if (freeLook != null && freeLook.isEnabled() && freeLook.isActive()) {
            freeLook.onMouseLook(cursorDeltaX, cursorDeltaY);
            return;
        }
        player.turn(cursorDeltaX, cursorDeltaY);
    }

    @ModifyArg(method = "turnPlayer", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/player/LocalPlayer;turn(DD)V"), index = 0)
    private double zoomSensitivityX(double x) {
        if (!Zoom.getInstance().isEnabled() || !Zoom.isZoomActive()) {
            cinematic$smoothX = 0;
            return x;
        }

        if (Minecraft.getInstance().gui.screen() != null) {
            cinematic$smoothX = 0;
            return x;
        }

        float zoomLevel = Zoom.getInstance().getCurrentZoomLevel();
        
        if (Zoom.getInstance().isCinematicCamera()) {
            float dt = Minecraft.getInstance().getDeltaTracker().getGameTimeDeltaTicks() / 20.0F;
            float alpha = 1.0F - (float) Math.pow(1.0F - 0.15F, 60.0F * dt);
            if (alpha < 0.0F) alpha = 0.0F;
            if (alpha > 1.0F) alpha = 1.0F;
            cinematic$smoothX = (float) (cinematic$smoothX + (x - cinematic$smoothX) * alpha);
            return (cinematic$smoothX / zoomLevel);
        }
        
        return x / zoomLevel;
    }

    @ModifyArg(method = "turnPlayer", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/player/LocalPlayer;turn(DD)V"), index = 1)
    private double zoomSensitivityY(double y) {
        if (!Zoom.getInstance().isEnabled() || !Zoom.isZoomActive()) {
            cinematic$smoothY = 0;
            return y;
        }

        if (Minecraft.getInstance().gui.screen() != null) {
            cinematic$smoothY = 0;
            return y;
        }

        float zoomLevel = Zoom.getInstance().getCurrentZoomLevel();
        
        if (Zoom.getInstance().isCinematicCamera()) {
            float dt = Minecraft.getInstance().getDeltaTracker().getGameTimeDeltaTicks() / 20.0F;
            float alpha = 1.0F - (float) Math.pow(1.0F - 0.15F, 60.0F * dt);
            if (alpha < 0.0F) alpha = 0.0F;
            if (alpha > 1.0F) alpha = 1.0F;
            cinematic$smoothY = (float) (cinematic$smoothY + (y - cinematic$smoothY) * alpha);
            return (cinematic$smoothY / zoomLevel);
        }
        
        return y / zoomLevel;
    }
}
