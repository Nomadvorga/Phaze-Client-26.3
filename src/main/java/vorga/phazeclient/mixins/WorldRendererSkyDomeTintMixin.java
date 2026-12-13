package vorga.phazeclient.mixins;

import net.minecraft.client.renderer.SkyRenderer;
import org.joml.Vector4f;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyArg;
import vorga.phazeclient.api.system.colorcorrection.WorldColorCorrectionController;
import vorga.phazeclient.implement.features.modules.other.SkyCustomizer;

/**
 * Tints the sky-dome by changing the colour {@code SkyRenderer.renderSkyDisc}
 * writes into the draw's transform block, the last place the dome colour
 * passes through.
 *
 * <p>The sister mixin on the sky colour attribute already tints the value
 * upstream, but other mods can return from that path early; this hook
 * controls the dome colour regardless of what happened before it.
 *
 * <p>Priority 1500 places this above BadOpt (1200) and the sister
 * sky-color mixin (1300) so any future mixin-stack reordering still
 * leaves us as the last writer of the dome RGB.
 */
@Mixin(value = SkyRenderer.class, priority = 1500)
public abstract class WorldRendererSkyDomeTintMixin {

    @ModifyArg(
            method = "renderSkyDisc",
            at = @At(
                    value = "INVOKE",
                    target = "Lnet/minecraft/client/renderer/DynamicGpuData;writeTransform(Lorg/joml/Matrix4f;Lorg/joml/Vector4f;)Lcom/mojang/renderpearl/api/buffers/GpuBufferSlice;"
            ),
            index = 1
    )
    private Vector4f phaze$tintSkyDome(Vector4f color) {
        SkyCustomizer module = SkyCustomizer.getInstance();
        boolean customize = module != null && module.isEnabled();
        if (!customize && !WorldColorCorrectionController.isTargetActive(WorldColorCorrectionController.Target.SKY)) {
            return color;
        }
        int rr = clamp255(Math.round(color.x * 255.0F));
        int gg = clamp255(Math.round(color.y * 255.0F));
        int bb = clamp255(Math.round(color.z * 255.0F));
        int working = 0xFF000000 | (rr << 16) | (gg << 8) | bb;

        if (customize) {
            working = module.applyToSky(working, SkyCustomizer.skyBrightness(1.0F));
        }

        int corrected = WorldColorCorrectionController.applyToArgb(
                WorldColorCorrectionController.Target.SKY,
                ((clamp255(Math.round(color.w * 255.0F)) & 0xFF) << 24) | (working & 0x00FFFFFF)
        );

        return color.set(
                ((corrected >> 16) & 0xFF) / 255.0F,
                ((corrected >> 8) & 0xFF) / 255.0F,
                (corrected & 0xFF) / 255.0F,
                ((corrected >> 24) & 0xFF) / 255.0F
        );
    }

    private static int clamp255(int v) {
        if (v < 0) return 0;
        if (v > 255) return 255;
        return v;
    }
}
