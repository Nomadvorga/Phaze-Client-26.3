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
import vorga.phazeclient.implement.features.modules.other.AspectRatio;
import vorga.phazeclient.implement.features.modules.other.ColorCorrection;
import vorga.phazeclient.implement.features.modules.other.MotionBlur;
import vorga.phazeclient.api.system.render.WorldOverlayRenderer;
import vorga.phazeclient.base.util.render.GlintTextureTint;
import vorga.phazeclient.implement.features.modules.other.ChunkAnimator;

@Mixin(value = GameRenderer.class, priority = 1100)
public abstract class GameRendererMixin {
    private static final String PHAZE_RENDER_LEVEL =
            "Lnet/minecraft/client/renderer/LevelRenderer;render(Lcom/mojang/blaze3d/resource/GraphicsResourceAllocator;Z"
                    + "Lnet/minecraft/client/renderer/state/level/CameraRenderState;Lcom/mojang/renderpearl/api/buffers/GpuBufferSlice;"
                    + "Lorg/joml/Vector4f;ZZ)V";
    private static final String PHAZE_RENDER_HAND =
            "Lnet/minecraft/client/renderer/GameRenderer;renderItemInHand(Lnet/minecraft/client/renderer/state/level/CameraRenderState;"
                    + "Lnet/minecraft/client/renderer/state/level/PlayerRenderState;Lcom/mojang/renderpearl/api/textures/GpuTextureView;)V";

    @Unique private final Matrix4f phaze$prevModelView = new Matrix4f();
    @Unique private final Matrix4f phaze$prevProjection = new Matrix4f();
    @Unique private final Matrix4f phaze$currentProjection = new Matrix4f();
    @Unique private final Vector3f phaze$prevCameraPos = new Vector3f();
    @Unique private final Vector3f phaze$currentCameraPos = new Vector3f();
    @Unique private boolean phaze$motionHistoryValid;
    @Unique private Object phaze$lastScreen;

    @Inject(method = "render", at = @At("HEAD"), require = 1)
    private void phaze$tintGlintTextures(CallbackInfo ci) {
        Module.advanceLockEpoch();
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
        WorldOverlayRenderer.beginRecording();
    }

    @Inject(method = "renderLevel", at = @At(value = "INVOKE", target = PHAZE_RENDER_LEVEL), require = 1)
    private void phaze$beginWorldFrame(CallbackInfo ci, @Local CameraRenderState cameraState, @Local Matrix4f projectionMatrix) {
        Minecraft client = Minecraft.getInstance();
        Matrix4f positionMatrix = cameraState.viewRotationMatrix;
        WorldOverlayRenderer.setFrame(positionMatrix, projectionMatrix, client.gameRenderer.mainCamera(), client.getDeltaTracker());
        Object currentScreen = client.gui.screen();
        if (currentScreen != phaze$lastScreen) {
            phaze$lastScreen = currentScreen;
            phaze$motionHistoryValid = false;
        }
        if (!MotionBlur.getInstance().isEnabled()) {
            phaze$motionHistoryValid = false;
            return;
        }
        phaze$currentProjection.set(cameraState.projectionMatrix);
        Vec3 cameraPosition = cameraState.pos;
        phaze$currentCameraPos.set(
                (float) (cameraPosition.x % 30000f),
                (float) (cameraPosition.y % 30000f),
                (float) (cameraPosition.z % 30000f)
        );
        if (!phaze$motionHistoryValid) {
            phaze$prevModelView.set(positionMatrix);
            phaze$prevProjection.set(phaze$currentProjection);
            phaze$prevCameraPos.set(phaze$currentCameraPos);
            phaze$motionHistoryValid = true;
        }
        MotionBlur.getInstance().shader.setFrameMotionBlur(positionMatrix, phaze$prevModelView,
                phaze$currentProjection,
                phaze$prevProjection,
                phaze$currentCameraPos,
                phaze$prevCameraPos
        );
    }

    @Inject(method = "renderLevel", at = @At(value = "INVOKE", target = PHAZE_RENDER_LEVEL, shift = At.Shift.AFTER))
    private void phaze$endWorldFrame(CallbackInfo ci, @Local CameraRenderState cameraState) {
        if (!MotionBlur.getInstance().isEnabled()) return;
        phaze$prevModelView.set(cameraState.viewRotationMatrix);
        phaze$prevProjection.set(phaze$currentProjection);
        phaze$prevCameraPos.set(phaze$currentCameraPos);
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
    )
    private void phaze$applyMotionBlur(CallbackInfo ci) {
        MotionBlur module = MotionBlur.getInstance();
        if (module == null || !module.isEnabled()) return;
        if (module.shader == null) return;
        module.shader.applyMotionBlurBeforeHands();
    }

    @Inject(
            method = "render3dHud",
            at = @At(value = "INVOKE", target = PHAZE_RENDER_HAND, shift = At.Shift.AFTER)
    )
    private void phaze$applyColorCorrection(CallbackInfo ci) {
        ColorCorrection module = ColorCorrection.getInstance();
        if (module == null || !module.isEnabled()) return;
        if (module.shader == null) return;
        module.shader.apply();
    }
}
