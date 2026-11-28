package vorga.phazeclient.mixins;

import net.minecraft.client.renderer.culling.Frustum;
import net.minecraft.client.renderer.debug.ChunkBorderRenderer;
import net.minecraft.util.debug.DebugValueAccess;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import vorga.phazeclient.implement.features.modules.other.ChunkBorders;

@Mixin(ChunkBorderRenderer.class)
public abstract class ChunkBorderDebugRendererMixin {

    @Inject(
            method = "emitGizmos(DDDLnet/minecraft/util/debug/DebugValueAccess;Lnet/minecraft/client/renderer/culling/Frustum;F)V",
            at = @At("HEAD"),
            cancellable = true
    )
    private void phaze$overrideChunkBorderRenderer(double cameraX, double cameraY, double cameraZ, DebugValueAccess debugValues, Frustum frustum, float partialTicks, CallbackInfo ci) {
        ChunkBorders module = ChunkBorders.getInstance();
        if (module != null && module.isEnabled()) {
            ci.cancel();
            module.renderCustomChunkBorders();
        }
    }
}
