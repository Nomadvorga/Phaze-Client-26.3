package vorga.phazeclient.mixins;

import com.mojang.renderpearl.api.buffers.GpuBufferSlice;
import net.minecraft.client.Camera;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.renderer.LevelRenderer;
import com.mojang.blaze3d.resource.GraphicsResourceAllocator;
import org.joml.Matrix4f;
import org.joml.Vector4f;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import vorga.phazeclient.implement.features.modules.overlay.TntCountdown;

@Mixin(LevelRenderer.class)
public abstract class TntCountdownWorldRendererMixin {

    @Inject(method = "render", at = @At("TAIL"), require = 1)
    private void phaze$recordTntCountdownLabels(GraphicsResourceAllocator allocator, boolean outline, net.minecraft.client.renderer.state.level.CameraRenderState camera, GpuBufferSlice fog, Vector4f fogColor, boolean sky, boolean translucent, CallbackInfo ci) {
        TntCountdown.renderCapturedTimers(camera.pos, new org.joml.Quaternionf(camera.orientation));
    }
}
