package vorga.phazeclient.mixins;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import net.minecraft.client.Camera;
import net.minecraft.client.DeltaTracker;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import vorga.phazeclient.base.util.animation.Interpolation;
import vorga.phazeclient.base.util.animation.Interpolations;
import vorga.phazeclient.implement.features.modules.camera.Zoom;

@Mixin(Camera.class)
public abstract class CameraZoomMixin {

    @Unique
    private double zoom$lastZoomDivisor = 1;
    @Unique
    private boolean zoom$wasActive = false;
    @Unique
    private boolean zoom$isZoomingIn = false;

    @Unique
    private double zoom$animStart = 1.0;
    @Unique
    private long zoom$animStartedAtMs = 0L;
    @Unique
    private double zoom$lastTarget = 1.0;

    @ModifyReturnValue(method = "calculateHudFov", at = @At("RETURN"))
    private float zoom$handFov(float fov) {
        return ((Camera) (Object) this).isPanoramicMode() ? fov : (float) (fov / zoom$lastZoomDivisor);
    }

    @ModifyExpressionValue(method = "update", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/Camera;calculateFov(F)F"))
    private float injectZoom(float fov, DeltaTracker delta) {
        if (((Camera) (Object) this).isPanoramicMode()) return fov;

        boolean active = Zoom.getInstance().isEnabled() && Zoom.isZoomActive();
        float targetZoom = active ? Zoom.getInstance().getCurrentZoomLevel() : 1;
        if (!Float.isFinite(targetZoom) || targetZoom < 1.0f) {
            targetZoom = 1.0f;
        }
        if (!Double.isFinite(zoom$lastZoomDivisor) || zoom$lastZoomDivisor < 1.0) {
            zoom$lastZoomDivisor = 1.0;
        }
        if (!Double.isFinite(zoom$animStart) || zoom$animStart < 1.0) {
            zoom$animStart = zoom$lastZoomDivisor;
        }
        if (!Double.isFinite(zoom$lastTarget) || zoom$lastTarget < 1.0) {
            zoom$lastTarget = 1.0;
        }

        boolean directionFlipped = false;
        if (active && !zoom$wasActive) {
            zoom$isZoomingIn = true;
            directionFlipped = true;
        } else if (!active && zoom$wasActive) {
            zoom$isZoomingIn = false;
            directionFlipped = true;
        }

        boolean targetChanged = active
                && Math.abs(targetZoom - zoom$lastTarget) > 0.001;

        if (directionFlipped || targetChanged) {
            zoom$animStart = zoom$lastZoomDivisor;
            zoom$animStartedAtMs = System.currentTimeMillis();
        }
        zoom$lastTarget = targetZoom;

        String curve = zoom$isZoomingIn
                ? Zoom.getInstance().getZoomInInterpolation()
                : Zoom.getInstance().getZoomOutInterpolation();

        if (Interpolations.DEFAULT_NAME.equals(curve)) {
            float duration = zoom$isZoomingIn
                    ? Zoom.getInstance().getZoomInDuration()
                    : Zoom.getInstance().getZoomOutDuration();
            float animationSpeed;
            if (zoom$isZoomingIn) {
                animationSpeed = 1.0f / duration;
            } else {
                float currentZoom = (float) zoom$lastZoomDivisor;
                float baseSpeed = 1.0f / duration;
                if (currentZoom > 50.0f) {
                    float multiplier = Math.min(currentZoom / 50.0f, 5.0f);
                    animationSpeed = baseSpeed * multiplier;
                } else {
                    animationSpeed = baseSpeed;
                }
            }
            double step = Math.clamp(0.45 * delta.getGameTimeDeltaTicks() * animationSpeed, 0.0, 1.0);
            zoom$lastZoomDivisor += (targetZoom - zoom$lastZoomDivisor) * step;
        } else {
            float duration = zoom$isZoomingIn
                    ? Zoom.getInstance().getZoomInDuration()
                    : Zoom.getInstance().getZoomOutDuration();
            duration *= 0.35f;
            if (duration < 0.01f) duration = 0.01f;
            long elapsed = System.currentTimeMillis() - zoom$animStartedAtMs;
            float t = elapsed / (duration * 1000.0f);
            if (t < 0.0f) t = 0.0f;
            if (t > 1.0f) t = 1.0f;
            Interpolation interp = Interpolations.getByName(curve);
            float eased = (float) interp.interpolate(t);
            zoom$lastZoomDivisor = zoom$animStart + (targetZoom - zoom$animStart) * eased;
        }
        if (!Double.isFinite(zoom$lastZoomDivisor) || zoom$lastZoomDivisor < 1.0) {
            zoom$lastZoomDivisor = 1.0;
        }

        zoom$wasActive = active;

        return (float) (fov / zoom$lastZoomDivisor);
    }

}
