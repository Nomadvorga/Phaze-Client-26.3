package vorga.phazeclient.mixins;

import net.minecraft.client.Camera;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.fog.FogRenderer;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.LivingEntity;
import org.joml.Vector4f;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import vorga.phazeclient.api.system.colorcorrection.WorldColorCorrectionController;
import vorga.phazeclient.implement.features.modules.other.SkyCustomizer;

@Mixin(value = FogRenderer.class, priority = 900)
public abstract class BackgroundRendererSkyCustomizerMixin {

    @Inject(method = "computeFogColor", at = @At("TAIL"))
    private void phaze$tintFogColor(Camera camera, float tickDelta, ClientLevel world,
                                    int viewDistance, float skyDarkness, Vector4f vanilla, CallbackInfo ci) {
        SkyCustomizer module = SkyCustomizer.getInstance();
        boolean customize = module != null && module.isEnabled();
        if (vanilla == null || (!customize && !WorldColorCorrectionController.isTargetActive(
                WorldColorCorrectionController.Target.SKY))) {
            return;
        }
        if (camera != null) {
            switch (camera.getFluidInCamera()) {
                case WATER:
                case LAVA:
                case POWDER_SNOW:
                    return;
                default:
                    break;
            }
            if (camera.entity() instanceof LivingEntity living
                    && (living.hasEffect(MobEffects.BLINDNESS)
                    || living.hasEffect(MobEffects.DARKNESS))) {
                return;
            }
        }

        int r = clamp255(Math.round(vanilla.x * 255.0F));
        int g = clamp255(Math.round(vanilla.y * 255.0F));
        int b = clamp255(Math.round(vanilla.z * 255.0F));
        int incoming = 0xFF000000 | (r << 16) | (g << 8) | b;

        int working = incoming;
        if (customize) {
            float brightness = world != null ? SkyCustomizer.skyBrightness(tickDelta) : 0.5F;
            working = module.applyToSky(incoming, brightness);
        }

        int corrected = WorldColorCorrectionController.applyToArgb(
                WorldColorCorrectionController.Target.SKY,
                ((clamp255(Math.round(vanilla.w * 255.0F)) & 0xFF) << 24) | (working & 0x00FFFFFF)
        );

        vanilla.x = ((corrected >> 16) & 0xFF) / 255.0F;
        vanilla.y = ((corrected >> 8) & 0xFF) / 255.0F;
        vanilla.z = (corrected & 0xFF) / 255.0F;
        vanilla.w = ((corrected >> 24) & 0xFF) / 255.0F;
    }

    private static int clamp255(int v) {
        if (v < 0) return 0;
        if (v > 255) return 255;
        return v;
    }
}
