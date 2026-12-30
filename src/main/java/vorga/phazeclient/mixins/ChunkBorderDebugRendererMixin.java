package vorga.phazeclient.mixins;

import net.minecraft.client.renderer.culling.Frustum;
import net.minecraft.client.renderer.debug.ChunkBorderRenderer;
import net.minecraft.util.debug.DebugValueAccess;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import vorga.phazeclient.implement.features.modules.world.ChunkBorders;

@Mixin(ChunkBorderRenderer.class)
public abstract class ChunkBorderDebugRendererMixin {

    @Inject(
            method = "emitGizmos(DDDLnet/minecraft/util/debug/DebugValueAccess;Lnet/minecraft/client/renderer/culling/Frustum;F)V",
            at = @At("HEAD"),
            cancellable = true
    , require = 1)
    private void phaze$overrideChunkBorderRenderer(double cameraX, double cameraY, double cameraZ, DebugValueAccess debugValues, Frustum frustum, float partialTicks, CallbackInfo ci) {
        ChunkBorders module = ChunkBorders.getInstance();
        if (vorga.phazeclient.api.system.render.WorldOverlayRenderer.isRecording()
                && module != null && module.isEnabled()
                && module.tryRenderChunkBorders(cameraX, cameraY, cameraZ)) {
            ci.cancel();
        }
    }
}
