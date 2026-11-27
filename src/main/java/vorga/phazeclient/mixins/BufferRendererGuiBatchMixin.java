package vorga.phazeclient.mixins;

import com.mojang.blaze3d.vertex.BufferUploader;
import com.mojang.blaze3d.vertex.MeshData;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import vorga.phazeclient.api.system.shape.batched.BatchedRectangle;
import vorga.phazeclient.api.system.shape.batched.GuiDrawStats;

/**
 * Deferred menu rectangles and MSDF quads were submitted before any foreign draw (vanilla
 * widgets, items, entities), so they must reach the GPU before it.
 */
@Mixin(BufferUploader.class)
public abstract class BufferRendererGuiBatchMixin {
    @Inject(method = "drawWithShader", at = @At("HEAD"))
    private static void phaze$flushBeforeGlobalDraw(MeshData buffer, CallbackInfo ci) {
        GuiDrawStats.bufferDraws++;
        BatchedRectangle.flushForForeignDraw();
    }

    @Inject(method = "draw", at = @At("HEAD"))
    private static void phaze$flushBeforeDraw(MeshData buffer, CallbackInfo ci) {
        GuiDrawStats.bufferDraws++;
        BatchedRectangle.flushForForeignDraw();
    }
}
