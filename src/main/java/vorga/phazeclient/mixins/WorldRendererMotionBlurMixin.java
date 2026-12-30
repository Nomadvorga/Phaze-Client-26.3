package vorga.phazeclient.mixins;

import com.mojang.blaze3d.resource.GraphicsResourceAllocator;
import com.mojang.renderpearl.api.buffers.GpuBufferSlice;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.state.level.CameraRenderState;
import org.joml.Vector4f;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import vorga.phazeclient.implement.features.modules.graphics.MotionBlur;

@Mixin(LevelRenderer.class)
public abstract class WorldRendererMotionBlurMixin {
    @Inject(method = "render", at = @At("HEAD"), require = 1)
    private void phaze$captureMotionBlurFrame(GraphicsResourceAllocator allocator, boolean outline,
            CameraRenderState camera, GpuBufferSlice fogBuffer, Vector4f fogColor,
            boolean renderSky, boolean renderClouds, CallbackInfo ci) {
        MotionBlur module = MotionBlur.getInstance();
        if (module.shader == null) return;
        if (!module.isEnabled() || module.getStrength() == 0) {
            module.shader.resetHistory();
            return;
        }
        Minecraft client = Minecraft.getInstance();
        module.shader.setFrameMotionBlur(client.level, client.gui.screen(), camera.pos,
                camera.viewRotationMatrix, camera.projectionMatrix);
    }
}
