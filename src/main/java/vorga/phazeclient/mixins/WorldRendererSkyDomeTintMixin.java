package vorga.phazeclient.mixins;

import net.minecraft.client.renderer.SkyRenderer;
import org.joml.Vector4f;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyArg;
import vorga.phazeclient.api.system.colorcorrection.WorldColorCorrectionController;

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
        if (!WorldColorCorrectionController.isTargetActive(WorldColorCorrectionController.Target.SKY)) {
            return color;
        }
        int rr = clamp255(Math.round(color.x * 255.0F));
        int gg = clamp255(Math.round(color.y * 255.0F));
        int bb = clamp255(Math.round(color.z * 255.0F));
        int alpha = clamp255(Math.round(color.w * 255.0F));
        int corrected = WorldColorCorrectionController.applyToArgb(
                WorldColorCorrectionController.Target.SKY,
                (alpha << 24) | (rr << 16) | (gg << 8) | bb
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
