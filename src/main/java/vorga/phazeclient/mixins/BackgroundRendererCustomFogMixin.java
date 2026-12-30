package vorga.phazeclient.mixins;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import net.minecraft.client.Camera;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.fog.FogData;
import net.minecraft.client.renderer.fog.FogRenderer;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.level.material.FogType;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;
import vorga.phazeclient.implement.features.modules.world.CustomFog;

@Mixin(value = FogRenderer.class, priority = 1100)
public class BackgroundRendererCustomFogMixin {

    @Unique
    private static boolean phaze$shouldntApplyCustomFog(Camera camera) {
        CustomFog module = CustomFog.getInstance();
        if (module == null || !module.isEnabled()) {
            return true;
        }
        FogType submersion = camera.getFluidInCamera();
        if (submersion != FogType.NONE) {
            return true;
        }
        Entity entity = camera.entity();
        if (entity instanceof LivingEntity living) {
            if (living.hasEffect(MobEffects.BLINDNESS)
                    || living.hasEffect(MobEffects.DARKNESS)) {
                return true;
            }
        }
        return false;
    }

    @Unique
    private boolean phaze$customWorldFog;

    @ModifyExpressionValue(method = "getBuffer", at = @At(value = "FIELD",
            target = "Lnet/minecraft/client/renderer/fog/FogRenderer;fogEnabled:Z"), require = 1)
    private boolean phaze$useWorldFog(boolean enabled, FogRenderer.FogMode mode) {
        return enabled || (mode == FogRenderer.FogMode.WORLD && phaze$customWorldFog);
    }

    @Inject(method = "setupFog", at = @At("RETURN"), require = 1)
    private void phaze$applyFog(Camera camera,
                                int viewDistance,
                                DeltaTracker deltaTracker,
                                float skyDarkness,
                                ClientLevel world,
                                CallbackInfoReturnable<FogData> cir) {
        phaze$customWorldFog = !phaze$shouldntApplyCustomFog(camera);
        if (!phaze$customWorldFog) {
            CustomFog.setSkyFogActive(false);
            return;
        }
        CustomFog module = CustomFog.getInstance();
        float distance = Math.max(2.0F, module.getDistance());
        float density = clamp01(module.getDensity());

        FogData fog = cir.getReturnValue();
        int rgb = module.getResolvedRgb();
        fog.color.set((rgb >> 16 & 255) / 255F, (rgb >> 8 & 255) / 255F, (rgb & 255) / 255F, 1F);
        fog.environmentalStart = Float.MAX_VALUE;
        fog.environmentalEnd = Float.MAX_VALUE;
        fog.renderDistanceStart = distance * (1.0F - density);
        fog.renderDistanceEnd = distance;
        fog.skyEnd = module.isAffectSky() ? distance : 1.0E6F;
        fog.cloudEnd = fog.skyEnd;
        CustomFog.setSkyFogActive(module.isAffectSky());
    }

    @Unique
    private static float clamp01(float v) {
        if (v < 0.0F) return 0.0F;
        if (v > 1.0F) return 1.0F;
        return v;
    }
}
