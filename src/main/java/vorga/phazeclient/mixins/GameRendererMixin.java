package vorga.phazeclient.mixins;

import com.llamalad7.mixinextras.sugar.Local;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.GameRenderer;
import net.minecraft.client.renderer.state.level.CameraRenderState;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4f;
import org.joml.Vector3f;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyArgs;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.invoke.arg.Args;
import vorga.phazeclient.api.feature.module.Module;
import vorga.phazeclient.implement.features.modules.graphics.AspectRatio;
import vorga.phazeclient.implement.features.modules.graphics.ColorCorrection;
import vorga.phazeclient.implement.features.modules.graphics.MotionBlur;
import vorga.phazeclient.api.system.render.WorldOverlayRenderer;
import vorga.phazeclient.base.util.render.GlintTextureTint;
import vorga.phazeclient.implement.features.modules.world.ChunkAnimator;

@Mixin(value = GameRenderer.class, priority = 1100)
public abstract class GameRendererMixin {
    private static final String PHAZE_RENDER_LEVEL =
            "Lnet/minecraft/client/renderer/LevelRenderer;render(Lcom/mojang/blaze3d/resource/GraphicsResourceAllocator;Z"
                    + "Lnet/minecraft/client/renderer/state/level/CameraRenderState;Lcom/mojang/renderpearl/api/buffers/GpuBufferSlice;"
                    + "Lorg/joml/Vector4f;ZZ)V";
    private static final String PHAZE_RENDER_HAND =
            "Lnet/minecraft/client/renderer/GameRenderer;renderItemInHand(Lnet/minecraft/client/renderer/state/level/CameraRenderState;"
                    + "Lnet/minecraft/client/renderer/state/level/PlayerRenderState;Lcom/mojang/renderpearl/api/textures/GpuTextureView;)V";

    @Inject(method = "render", at = @At("HEAD"), require = 1, allow = 1)
    private void phaze$tintGlintTextures(CallbackInfo ci) {
        GlintTextureTint.update();
    }

    @Inject(method = "extract", at = @At("HEAD"), require = 1)
    private void phaze$beginChunkAnimatorFrame(CallbackInfo ci) {
        ChunkAnimator.getInstance().beginFrame();
    }

    @Inject(method = "extract", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/renderer/extract/LevelExtractor;extract(Lnet/minecraft/client/DeltaTracker;Lnet/minecraft/client/Camera;F)V"),
            require = 1)
    private void phaze$beginWorldOverlays(CallbackInfo ci) {
        vorga.phazeclient.implement.features.modules.overlay.TntCountdown.beginOverlayFrame();
        WorldOverlayRenderer.beginRecording();
    }

    @Inject(method = "renderLevel", at = @At(value = "INVOKE", target = PHAZE_RENDER_LEVEL), require = 1)
    private void phaze$beginWorldFrame(CallbackInfo ci, @Local CameraRenderState cameraState, @Local Matrix4f projectionMatrix) {
        Minecraft client = Minecraft.getInstance();
        Matrix4f positionMatrix = cameraState.viewRotationMatrix;
        WorldOverlayRenderer.setFrame(positionMatrix, projectionMatrix, client.gameRenderer.mainCamera(), client.getDeltaTracker());
    }

    @Inject(method = "render3dHud", at = @At("HEAD"), require = 1)
    private void phaze$drawWorldOverlays(CallbackInfo ci) {
        WorldOverlayRenderer.draw();
    }

    @ModifyArgs(method = "render3dHud", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/renderer/Projection;setupPerspective(FFFFF)V"))
    private void phaze$overrideHandAspect(Args args) {
        AspectRatio module = AspectRatio.getInstance();
        if (module == null || !module.isEnabled()) {
            return;
        }
        args.set(3, module.getRatio() * (float) args.get(4));
    }

    @Inject(
            method = "render3dHud",
            at = @At(value = "INVOKE", target = PHAZE_RENDER_HAND, shift = At.Shift.BEFORE)
    , require = 1)
    private void phaze$applyMotionBlur(CallbackInfo ci) {
        MotionBlur module = MotionBlur.getInstance();
        if (module == null || !module.isEnabled()) return;
        if (module.shader == null) return;
        module.shader.applyMotionBlurBeforeHands();
    }

    @Inject(
            method = "render3dHud",
            at = @At(value = "INVOKE", target = PHAZE_RENDER_HAND, shift = At.Shift.AFTER)
    , require = 1)
    private void phaze$applyColorCorrection(CallbackInfo ci) {
        ColorCorrection module = ColorCorrection.getInstance();
        if (module == null || !module.isEnabled()) return;
        if (module.shader == null) return;
        module.shader.apply();
    }
}
