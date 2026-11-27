package vorga.phazeclient.mixins;

import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.debug.ChunkBorderRenderer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import vorga.phazeclient.implement.features.modules.other.ChunkBorders;

@Mixin(ChunkBorderRenderer.class)
public abstract class ChunkBorderDebugRendererMixin {

    @Inject(
            method = "render(Lcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/MultiBufferSource;DDD)V",
            at = @At("HEAD"),
            cancellable = true
    )
    private void phaze$overrideChunkBorderRenderer(PoseStack matrices, MultiBufferSource vertexConsumers, double cameraX, double cameraY, double cameraZ, CallbackInfo ci) {
        ChunkBorders module = ChunkBorders.getInstance();
        if (module != null && module.isEnabled()) {
            ci.cancel();
            module.renderCustomChunkBorders(matrices, vertexConsumers, cameraX, cameraY, cameraZ);
        }
    }
}
